"""On The Go (phones and tablets) one-month free trial. TV boxes are never affected."""
from __future__ import annotations

import math
import time
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, Optional

import jwt
from fastapi import APIRouter, Depends, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from auth_router import JWT_ALG, _constant_time_eq, _jwt_secret, make_get_current_account

TRIAL_DAYS = 30
ENDED = ("Your one-month free trial of ON NOW On The Go has ended. "
         "Please contact Jason to upgrade and keep it on your phone, tablet and other On The Go devices.")
# Paths only the phone and tablet web apps use. /api/ios/source is asked by TV boxes in Watch Together.
_WEB_ONLY = ("/api/ios/", "/api/ioslive/", "/api/tunes/")
_BOX_OK = ("/api/ios/source/", "/api/ios/party-pick/")
_seen: Dict[str, tuple] = {}


def _when(text: str) -> datetime:
    d = datetime.fromisoformat(text.replace("Z", "+00:00"))
    return d if d.tzinfo else d.replace(tzinfo=timezone.utc)


def summary(row: Dict[str, Any]) -> Dict[str, Any]:
    """Where an account stands, without starting its clock."""
    if row.get("otg_full"):
        return {"ok": True, "full": True, "started_at": row.get("otg_trial_started_at"), "ends_at": None, "days_left": None}
    start = row.get("otg_trial_started_at")
    if not start:
        return {"ok": True, "full": False, "started_at": None, "ends_at": None, "days_left": TRIAL_DAYS}
    ends = _when(start) + timedelta(days=TRIAL_DAYS)
    left = (ends - datetime.now(timezone.utc)).total_seconds()
    return {"ok": left > 0, "full": False, "started_at": start, "ends_at": ends.isoformat(), "days_left": max(0, math.ceil(left / 86400))}


async def check(db, row: Dict[str, Any]) -> Dict[str, Any]:
    """Starts the month the first time an account is seen on On The Go, then says whether it may carry on."""
    if not row.get("otg_full") and not row.get("otg_trial_started_at"):
        now = datetime.now(timezone.utc).isoformat()
        await db.vesper_accounts.update_one({"id": row["id"], "otg_trial_started_at": {"$in": [None, ""]}}, {"$set": {"otg_trial_started_at": now}})
        row = await db.vesper_accounts.find_one({"id": row["id"]}, {"_id": 0}) or {**row, "otg_trial_started_at": now}
    s = summary(row)
    if not s["ok"]:
        s["message"] = ENDED
    return s


async def _line_check(db, username: str) -> Dict[str, Any]:
    """A Live TV line that belongs to no ON NOW account gets its own clock."""
    key = "line:" + username.lower()
    doc = await db.otg_trials.find_one({"key": key}, {"_id": 0})
    if not doc:
        doc = {"key": key, "otg_trial_started_at": datetime.now(timezone.utc).isoformat()}
        await db.otg_trials.insert_one(dict(doc))
    s = summary(doc)
    if not s["ok"]:
        s["message"] = ENDED
    return s


class LineIn(BaseModel):
    username: str = Field(min_length=1, max_length=128)
    password: str = Field(min_length=1, max_length=256)


def install(app, db_provider) -> None:
    router = APIRouter(prefix="/api/otg", tags=["otg"])
    get_account = make_get_current_account(db_provider)

    @router.get("/trial")
    async def trial(account: Dict[str, Any] = Depends(get_account)):
        return await check(db_provider(), account)

    @router.post("/trial/line")
    async def trial_line(req: LineIn):
        """For the Android Live TV phone app, which keeps the Live TV line rather than an ON NOW sign-in."""
        db = db_provider()
        u, p = req.username.strip(), req.password
        rows = await db.vesper_accounts.find({"$or": [{"xtream_username": u}, {"username": u}]}, {"_id": 0}).to_list(20)
        for row in rows:
            if (row.get("xtream_username") == u and _constant_time_eq(p, row.get("xtream_password") or "")) or \
               (row.get("username") == u and (_constant_time_eq(p, row.get("password") or "") or _constant_time_eq(p, row.get("xtream_password") or ""))):
                return await check(db, row)
        if rows:
            raise HTTPException(401, "Invalid username or password")
        return await _line_check(db, u)

    app.include_router(router)

    @app.middleware("http")
    async def otg_gate(request, call_next):
        path = request.url.path
        auth = request.headers.get("authorization") or ""
        gated = (path.startswith(_WEB_ONLY) and not path.startswith(_BOX_OK)) or \
                (request.headers.get("x-otg") == "1" and not path.startswith(("/api/otg/", "/api/auth/")))
        if not gated or request.method == "OPTIONS" or not auth.lower().startswith("bearer "):
            return await call_next(request)
        try:
            account_id = jwt.decode(auth.split(" ", 1)[1].strip(), _jwt_secret(), algorithms=[JWT_ALG]).get("sub") or ""
        except Exception:  # noqa: BLE001
            return await call_next(request)
        hit = _seen.get(account_id)
        if not hit or hit[0] < time.time():
            db = db_provider()
            row = await db.vesper_accounts.find_one({"id": account_id}, {"_id": 0})
            ok = True if not row else (await check(db, row))["ok"]
            if len(_seen) > 5000:
                _seen.clear()
            hit = _seen[account_id] = (time.time() + 60, ok)
        if not hit[1]:
            headers = {"Access-Control-Allow-Origin": request.headers.get("origin") or "*", "Access-Control-Allow-Credentials": "true"}
            return JSONResponse({"detail": ENDED, "trial_ended": True}, status_code=403, headers=headers)
        return await call_next(request)
