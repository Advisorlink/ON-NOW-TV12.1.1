"""Guided set-up: single-use provisioning tokens that create one customer account each.
Off unless SETUP_PROVISION_ENABLED=1. Only ever inserts accounts; never edits or deletes one."""
import hashlib
import os
import secrets
import time
import unicodedata
import uuid
from datetime import datetime, timedelta, timezone
from typing import Dict, List, Optional

from fastapi import APIRouter, Depends, Header, HTTPException, Request
from pydantic import BaseModel, Field
from pymongo.errors import DuplicateKeyError

from auth_router import _account_to_public, _admin_key, _constant_time_eq

_hits: Dict[str, List[float]] = {}


def enabled() -> bool:
    return os.environ.get("SETUP_PROVISION_ENABLED") == "1"


def _now() -> datetime:
    return datetime.now(timezone.utc)


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def _err(status: int, code: str, message: str):
    raise HTTPException(status, {"code": code, "message": message})


def _letters(s: str) -> str:
    s = unicodedata.normalize("NFKD", s or "")
    return "".join(c for c in s.lower() if "a" <= c <= "z")


def username_base(first_name: str, last_name: str) -> str:
    first, last = _letters(first_name)[:20], _letters(last_name)
    if not first or not last:
        _err(422, "invalid_name", "First name and last name must each contain at least one letter.")
    return first + last[0]


def _limit(ip: str):
    now = time.time()
    seen = [t for t in _hits.get(ip, []) if now - t < 600]
    if len(seen) >= 10:
        _err(429, "rate_limited", "Too many attempts. Please wait a few minutes and try again.")
    seen.append(now)
    _hits[ip] = seen


async def snapshot(db) -> Optional[dict]:
    """One copy of every account per day. Copies are never removed."""
    day = _now().strftime("%Y-%m-%d")
    if await db.vesper_accounts_backups.find_one({"day": day}, {"_id": 1}):
        return None
    rows = await db.vesper_accounts.find({}, {"_id": 0}).to_list(100000)
    doc = {"day": day, "taken_at": _now().isoformat(), "count": len(rows), "accounts": rows}
    await db.vesper_accounts_backups.insert_one(doc)
    return {"day": day, "count": len(rows)}


class TokenIn(BaseModel):
    label: Optional[str] = Field(default="", max_length=200)
    device_id: Optional[str] = Field(default="", max_length=200)
    expires_in_minutes: int = Field(default=60, ge=5, le=1440)
    membership_days: int = Field(default=365, ge=1, le=3650)


class ProvisionIn(BaseModel):
    token: str = Field(min_length=16, max_length=200)
    first_name: str = Field(min_length=1, max_length=60)
    last_name: str = Field(min_length=1, max_length=60)
    device_id: str = Field(min_length=1, max_length=200)
    idempotency_key: str = Field(min_length=8, max_length=200)


def _token_public(t: dict) -> dict:
    state = "revoked" if t.get("revoked_at") else "used" if t.get("used_at") else \
        "expired" if t["expires_at"] <= _now().isoformat() else "ready"
    return {"id": t["id"], "label": t.get("label", ""), "device_id": t.get("device_id", ""), "state": state,
            "membership_days": t["membership_days"], "created_at": t["created_at"], "expires_at": t["expires_at"],
            "used_at": t.get("used_at"), "username": (t.get("result") or {}).get("username")}


def _result(acc: dict) -> dict:
    return {"ok": True, "account_id": acc["id"], "username": acc["username"], "password": acc["password"],
            "activation_status": acc.get("status", "active"),
            "membership": {"status": acc.get("status", "active"), "expires_at": acc.get("expires_at")},
            "account": _account_to_public(acc)}


def install(app, db_provider):
    router = APIRouter(prefix="/api")

    async def require_admin(x_admin_key: Optional[str] = Header(default=None)):
        if not x_admin_key or not _constant_time_eq(x_admin_key, _admin_key()):
            raise HTTPException(403, "Admin key required")

    @router.get("/setup/status")
    async def status():
        return {"enabled": enabled()}

    @router.post("/admin/setup/tokens", dependencies=[Depends(require_admin)])
    async def issue(req: TokenIn):
        if not enabled():
            _err(503, "setup_disabled", "Guided set-up is switched off on this server.")
        token = secrets.token_urlsafe(32)
        doc = {"id": f"st_{uuid.uuid4().hex[:16]}", "token_hash": _hash(token), "label": (req.label or "").strip(),
               "device_id": (req.device_id or "").strip(), "membership_days": req.membership_days,
               "created_at": _now().isoformat(),
               "expires_at": (_now() + timedelta(minutes=req.expires_in_minutes)).isoformat(),
               "revoked_at": None, "used_at": None, "idempotency_key": None, "result": None}
        await db_provider().setup_tokens.insert_one(doc)
        return {"ok": True, "token": token, **_token_public(doc)}

    @router.get("/admin/setup/tokens", dependencies=[Depends(require_admin)])
    async def tokens():
        rows = await db_provider().setup_tokens.find({}, {"_id": 0}).sort("created_at", -1).to_list(500)
        return {"tokens": [_token_public(t) for t in rows]}

    @router.delete("/admin/setup/tokens/{token_id}", dependencies=[Depends(require_admin)])
    async def revoke(token_id: str):
        r = await db_provider().setup_tokens.update_one(
            {"id": token_id, "used_at": None, "revoked_at": None}, {"$set": {"revoked_at": _now().isoformat()}})
        if not r.modified_count:
            _err(404, "not_revocable", "Token not found, already used or already revoked.")
        return {"ok": True}

    @router.get("/admin/accounts/backups", dependencies=[Depends(require_admin)])
    async def backups():
        rows = await db_provider().vesper_accounts_backups.find({}, {"_id": 0, "accounts": 0}).sort("day", -1).to_list(100)
        return {"backups": rows}

    @router.post("/setup/provision")
    async def provision(req: ProvisionIn, request: Request):
        if not enabled():
            _err(503, "setup_disabled", "Guided set-up is switched off on this server.")
        _limit((request.headers.get("x-forwarded-for") or (request.client.host if request.client else "")).split(",")[0].strip())
        db = db_provider()
        base = username_base(req.first_name, req.last_name)
        h, now = _hash(req.token), _now().isoformat()
        t = await db.setup_tokens.find_one({"token_hash": h}, {"_id": 0})
        if not t:
            _err(401, "invalid_token", "This set-up code is not recognised.")
        if t.get("device_id") and t["device_id"] != req.device_id:
            _err(403, "device_mismatch", "This set-up code belongs to a different device.")
        if t.get("revoked_at"):
            _err(410, "token_revoked", "This set-up code has been cancelled.")
        if t.get("used_at"):
            if t.get("idempotency_key") != req.idempotency_key:
                _err(409, "token_used", "This set-up code has already been used.")
            acc = await db.vesper_accounts.find_one({"setup_token_id": t["id"]}, {"_id": 0})
            if acc:
                return {**_result(acc), "repeated": True}
            _err(409, "in_progress", "This account is still being created. Try again in a moment.")
        if t["expires_at"] <= now:
            _err(410, "token_expired", "This set-up code has expired.")
        claimed = await db.setup_tokens.find_one_and_update(
            {"token_hash": h, "used_at": None, "revoked_at": None},
            {"$set": {"used_at": now, "idempotency_key": req.idempotency_key, "device_id_used": req.device_id}})
        if not claimed:
            _err(409, "token_used", "This set-up code has already been used.")
        try:
            await snapshot(db)
            label = f"{req.first_name.strip()} {req.last_name.strip()}"[:120]
            acc = None
            for n in range(123, 1123):
                name = f"{base}{n}"
                if await db.vesper_accounts.find_one({"username": {"$regex": f"^{name}$", "$options": "i"}}, {"_id": 1}):
                    continue
                acc = {"id": f"va_{uuid.uuid4().hex[:16]}", "username": name, "password": name, "label": label,
                       "status": "active",
                       "expires_at": (_now() + timedelta(days=t["membership_days"])).strftime("%Y-%m-%dT23:59:59"),
                       "notes": "Created by guided set-up", "created_at": now, "xtream_username": "",
                       "xtream_password": "", "setup_token_id": t["id"], "setup_device_id": req.device_id}
                try:
                    await db.vesper_accounts.insert_one(acc)
                    break
                except DuplicateKeyError:
                    acc = None
            if not acc:
                _err(409, "no_username", "Could not find a free username for that name.")
        except Exception:
            await db.setup_tokens.update_one({"id": t["id"]}, {"$set": {"used_at": None, "idempotency_key": None}})
            raise
        acc.pop("_id", None)
        await db.setup_tokens.update_one({"id": t["id"]}, {"$set": {"result": {"account_id": acc["id"], "username": acc["username"]}}})
        return _result(acc)

    app.include_router(router)

    @app.on_event("startup")
    async def _daily_backup():
        try:
            await snapshot(db_provider())
        except Exception:
            pass
