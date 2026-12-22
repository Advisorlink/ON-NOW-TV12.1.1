"""Sign a TV box in from a phone: the box shows a QR code, the phone opens /signin.html and signs in, the box collects the session."""
from __future__ import annotations

import secrets
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, Optional

from fastapi import APIRouter, Header, HTTPException, Request
from pydantic import BaseModel, Field

from auth_router import LoginRequest, _check_usable, login_account, make_get_current_account, session_for

TTL_SECONDS = 600
APPS = {"movies": "Movies & TV Shows", "music": "Music", "live": "Live TV & Sports"}
GONE = "This code has run out. Scan the code on your TV again."


class StartBody(BaseModel):
    app: str = Field(pattern="^(movies|music|live)$")


class PollBody(BaseModel):
    secret: str = Field(max_length=128)


class ApproveBody(BaseModel):
    username: Optional[str] = Field(default=None, max_length=128)
    password: Optional[str] = Field(default=None, max_length=256)
    remember: bool = False


def build_tv_signin_router(db_provider) -> APIRouter:
    router = APIRouter(prefix="/api/tv-signin")
    current_account = make_get_current_account(db_provider)
    indexed = False

    async def fresh(code: str) -> Optional[Dict[str, Any]]:
        row = await db_provider().tv_signin.find_one({"code": code}, {"_id": 0})
        if not row or row["created_at"].replace(tzinfo=timezone.utc) < datetime.now(timezone.utc) - timedelta(seconds=TTL_SECONDS):
            return None
        return row

    @router.post("/start")
    async def start(body: StartBody):
        nonlocal indexed
        db = db_provider()
        if not indexed:
            await db.tv_signin.create_index("created_at", expireAfterSeconds=TTL_SECONDS)
            await db.tv_signin.create_index("code", unique=True)
            indexed = True
        code, secret = secrets.token_urlsafe(9), secrets.token_urlsafe(24)
        await db.tv_signin.insert_one({"code": code, "secret": secret, "app": body.app, "status": "waiting", "created_at": datetime.now(timezone.utc)})
        return {"code": code, "secret": secret, "path": f"/signin.html?c={code}", "expires_in": TTL_SECONDS}

    @router.post("/poll/{code}")
    async def poll(code: str, body: PollBody):
        """The box asks every couple of seconds. The session is handed over once, then the code is gone."""
        row = await fresh(code)
        if not row or not secrets.compare_digest(row["secret"], body.secret):
            return {"status": "expired"}
        if row["status"] != "done":
            return {"status": row["status"]}
        await db_provider().tv_signin.delete_one({"code": code})
        return {"status": "done", **row["result"]}

    @router.get("/info/{code}")
    async def info(code: str):
        """The phone page asks which app it is signing in; the TV then shows that a phone has connected."""
        row = await fresh(code)
        if not row or row["status"] == "done":
            raise HTTPException(404, GONE)
        if row["status"] == "waiting":
            await db_provider().tv_signin.update_one({"code": code, "status": "waiting"}, {"$set": {"status": "opened"}})
        return {"app": row["app"], "name": APPS[row["app"]]}

    @router.post("/approve/{code}")
    async def approve(code: str, body: ApproveBody, request: Request, authorization: Optional[str] = Header(default=None)):
        """Phone signs in with a username and password, or with the token it kept from last time."""
        db = db_provider()
        row = await fresh(code)
        if not row or row["status"] == "done":
            raise HTTPException(404, GONE)
        if body.username and body.password:
            result = await login_account(db, LoginRequest(username=body.username, password=body.password, client_id="tv-signin"), request)
            account = await db.vesper_accounts.find_one({"id": result["account"]["id"]}, {"_id": 0})
        else:
            account = await current_account(authorization)
            _check_usable(account)
            result = session_for(account)
        if row["app"] == "live":
            # Live TV signs in to the provider itself: the mapped login when there is one, otherwise the account's own.
            mapped = result["iptv"]["xtream_username"] and result["iptv"]["xtream_password"]
            result["live_login"] = {
                "username": result["iptv"]["xtream_username"] if mapped else account["username"],
                "password": result["iptv"]["xtream_password"] if mapped else account.get("password", ""),
            }
        done = await db.tv_signin.update_one({"code": code, "status": {"$ne": "done"}}, {"$set": {"status": "done", "result": result}})
        if not done.modified_count:
            raise HTTPException(404, GONE)
        return {"ok": True, "username": account["username"], "name": APPS[row["app"]],
                "phone_token": session_for(account)["access_token"] if body.remember else None}

    return router
