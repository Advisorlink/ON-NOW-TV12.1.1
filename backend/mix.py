"""Join the Mix: a room adds songs to the host's music from any phone.

The server is only a letterbox. Guests drop songs in with the party code; the host's device collects them.
Nobody but the host's device ever receives the list, so what is coming up stays a surprise.
"""
import re
import secrets
import time
from typing import Any, Dict, Optional

import httpx
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

import reborn_cloud

router = APIRouter(prefix="/api/mix", tags=["mix"])

LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
STALE = 6 * 3600      # a mix nobody's device has checked on for this long is over
MAX_WAITING = 40
FAKE = re.compile(r"tribute|karaoke|cover band|hits unlimited|made famous|kidz bop|the hit crew|starlite|studio (band|musicians|allstars)|lullab|ameritz|party tyme", re.I)


def _col():
    return reborn_cloud._db().mix_parties


def _clean(code: str) -> str:
    return re.sub(r"[^A-Z0-9]", "", code.upper())[:8]


async def _party(code: str) -> Dict[str, Any]:
    p = await _col().find_one({"code": _clean(code), "ended": {"$ne": True}, "seen": {"$gt": time.time() - STALE}})
    if not p:
        raise HTTPException(404, "That mix isn't running")
    return p


class Host(BaseModel):
    code: str
    key: str
    now: Optional[Dict[str, Any]] = None


def _song(o: Dict[str, Any]) -> Dict[str, Any]:
    text = lambda k, n=200: str(o.get(k) or "")[:n]  # noqa: E731
    return {"id": text("id", 40), "title": text("title"), "artist": text("artist"), "album": text("album"), "cover": text("cover", 400),
            "duration": int(o.get("duration") or 0), "kind": "song", "url": "", "artistId": text("artistId", 40), "albumId": text("albumId", 40)}


@router.post("/start")
async def start() -> Dict[str, Any]:
    for _ in range(20):
        code = "".join(secrets.choice(LETTERS) for _ in range(5))
        if not await _col().find_one({"code": code, "ended": {"$ne": True}, "seen": {"$gt": time.time() - STALE}}):
            break
    key = secrets.token_urlsafe(24)
    await _col().insert_one({"code": code, "key": key, "seen": time.time(), "waiting": [], "now": None})
    return {"code": code, "key": key}


@router.post("/pull")
async def pull(body: Host) -> Dict[str, Any]:
    """The host's device collects the songs that were added since it last asked, and says what is playing."""
    p = await _col().find_one_and_update({"code": _clean(body.code), "key": body.key, "ended": {"$ne": True}},
                                         {"$set": {"waiting": [], "seen": time.time(), "now": _song(body.now) if body.now else None}})
    if not p:
        raise HTTPException(404, "That mix isn't running")
    return {"songs": p.get("waiting") or []}


@router.post("/end")
async def end(body: Host) -> Dict[str, Any]:
    await _col().update_one({"code": _clean(body.code), "key": body.key}, {"$set": {"ended": True, "waiting": []}})
    return {"ok": True}


@router.get("/{code}")
async def look(code: str) -> Dict[str, Any]:
    p = await _party(code)
    now = p.get("now") or {}
    return {"ok": True, "now": {"title": now.get("title", ""), "artist": now.get("artist", ""), "cover": now.get("cover", "")} if now else None}


@router.get("/{code}/search")
async def search(code: str, q: str) -> Dict[str, Any]:
    await _party(code)
    q = q.strip()[:80]
    if len(q) < 2:
        return {"songs": []}
    try:
        async with httpx.AsyncClient(timeout=12) as c:
            rows = (await c.get("https://api.deezer.com/search", params={"q": q, "limit": 25})).json().get("data") or []
    except (httpx.HTTPError, ValueError):
        raise HTTPException(502, "Song search isn't answering")
    out = []
    for t in rows:
        a, al = t.get("artist") or {}, t.get("album") or {}
        if not t.get("title") or not a.get("name") or FAKE.search(a["name"]):
            continue
        out.append(_song({"id": t.get("id"), "title": t["title"], "artist": a["name"], "album": al.get("title"), "cover": al.get("cover_xl") or al.get("cover_big"),
                          "duration": t.get("duration"), "artistId": a.get("id"), "albumId": al.get("id")}))
    return {"songs": out}


class Add(BaseModel):
    song: Dict[str, Any]


@router.post("/{code}/add")
async def add(code: str, body: Add) -> Dict[str, Any]:
    p = await _party(code)
    s = _song(body.song)
    if not s["title"] or not s["artist"]:
        raise HTTPException(400, "Pick a song first")
    if len(p.get("waiting") or []) >= MAX_WAITING:
        raise HTTPException(429, "The mix is full for the moment. Try again after a song or two")
    await _col().update_one({"_id": p["_id"]}, {"$push": {"waiting": s}})
    return {"ok": True}
