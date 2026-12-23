"""Live TV in a phone browser (iPhone / iPad): the guide data the page asks for, and the channel picture.

The page never sees the provider address or its login. A channel is handed over as an HLS stream that is
fetched here and passed on, because browsers refuse the provider's plain-http delivery on a secure page.
"""
import hashlib
import json
import re
import tempfile
from pathlib import Path
import secrets
import time
from typing import Any, Dict, List, Optional
from urllib.parse import urljoin

import httpx
from fastapi import APIRouter, Header, HTTPException
from fastapi.responses import FileResponse, Response, StreamingResponse
from pydantic import BaseModel

import asyncio
import instant_bundle
import reborn_cloud
import ios_live_sport
import vod_match

router = APIRouter(prefix="/api/ioslive", tags=["ioslive"])

UA = "Vesper-ExoPlayer/2.7.43"
IDLE = 120
_sessions: Dict[str, Dict[str, Any]] = {}
_index: Dict[str, Any] = {"at": -1, "by_id": {}}
_client: Optional[httpx.AsyncClient] = None


def _http() -> httpx.AsyncClient:
    global _client
    if _client is None:
        _client = httpx.AsyncClient(timeout=httpx.Timeout(20, connect=8), follow_redirects=True, headers={"User-Agent": UA},
                                    limits=httpx.Limits(max_connections=60, max_keepalive_connections=20))
    return _client


def _need(authorization: Optional[str]) -> str:
    account = vod_match._account_from_bearer(authorization)
    if not account:
        raise HTTPException(401, "Sign in again")
    return account


def _channels() -> List[Dict[str, Any]]:
    return instant_bundle._state.get("channels") or []


def _by_id() -> Dict[str, Dict[str, Any]]:
    at = instant_bundle._state.get("channels_fetched_at") or 0
    if _index["at"] != at or len(_index["by_id"]) != len(_channels()):
        _index["by_id"] = {str(c.get("stream_id")): c for c in _channels()}
        _index["at"] = at
    return _index["by_id"]


def _ch(c: Dict[str, Any]) -> Dict[str, Any]:
    sid = str(c.get("stream_id"))
    lcn = c.get("lcn")
    return {"id": sid, "n": c.get("name") or "", "l": "" if lcn in (None, "", "null") else str(lcn), "g": c.get("logo") or "",
            "c": str(c.get("category_id") or ""), "e": sid, "a": str(c.get("tv_archive")) == "1"}


def _rows(sid: str) -> List[Dict[str, Any]]:
    return (instant_bundle._state.get("epg") or {}).get(str(sid)) or []


def _p(it: Dict[str, Any], desc: bool) -> list:
    out = [it.get("title") or "—", int(it.get("startTimestamp") or 0) * 1000, int(it.get("stopTimestamp") or 0) * 1000]
    if desc:
        out.append((it.get("desc") or "")[:600])
    return out


def _ids(ids: str) -> List[Dict[str, Any]]:
    by = _by_id()
    return [by[i] for i in ids.split(",")[:120] if i in by]


@router.get("/boot")
async def boot(authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    account = _need(authorization)
    chans = _channels()
    counts: Dict[str, int] = {}
    for c in chans:
        k = str(c.get("category_id") or "")
        counts[k] = counts.get(k, 0) + 1
    cats = [{"id": str(c.get("id")), "name": c.get("name") or "", "n": counts.get(str(c.get("id")), 0)}
            for c in instant_bundle._state.get("categories") or [] if counts.get(str(c.get("id")))]
    first = next((c for c in chans if not str(c.get("name") or "").lstrip().startswith(("#", "="))), chans[0] if chans else None)
    return {"user": account, "total": len(chans), "cats": cats, "first": _ch(first) if first else None}


@router.get("/channels")
async def channels(cat: str = "", ids: str = "", authorization: Optional[str] = Header(default=None)) -> List[Dict[str, Any]]:
    _need(authorization)
    if ids:
        return [_ch(c) for c in _ids(ids)]
    return [_ch(c) for c in _channels() if str(c.get("category_id") or "") == cat]


@router.get("/now")
async def now(ids: str, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    _need(authorization)
    t = time.time()
    out: Dict[str, Any] = {}
    for c in _ids(ids):
        r = _rows(c["stream_id"])
        i = next((k for k, it in enumerate(r) if (it.get("stopTimestamp") or 0) > t), -1)
        if i < 0:
            continue
        nxt = r[i + 1] if i + 1 < len(r) else None
        if (r[i].get("startTimestamp") or 0) <= t:
            out[str(c["stream_id"])] = [_p(r[i], True)] + ([_p(nxt, False)] if nxt else [])
        else:
            out[str(c["stream_id"])] = [None, _p(r[i], False)]
    return out


_live_now: Dict[str, Any] = {"at": 0.0, "v": None}


@router.get("/livenow")
async def livenow(authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """Live sport on the channels right now, one entry per game; same rule as the TV guide's What's On."""
    _need(authorization)
    if _live_now["v"] is None or time.time() - _live_now["at"] > 60:
        d = await asyncio.to_thread(ios_live_sport.events, _channels(), instant_bundle._state.get("epg") or {})
        d["l"] = [{"ch": _ch(x["c"]), "b": x["b"], "src": [_ch(c) for c in x["src"]], "t": x["t"], "sport": ios_live_sport.LABEL.get(x["b"], "Other Sport"), "col": ios_live_sport.COLOUR.get(x["b"], "#8FA1BF"),
                   "s": x["s"], "e": x["e"], "n": x["n"]} for x in d.pop("events")]
        _live_now.update(at=time.time(), v=d)
    return _live_now["v"]


@router.get("/grid")
async def grid(ids: str, hours: int = 24, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    _need(authorization)
    t = time.time()
    lo, hi = t - 3600, t + min(48, max(1, hours)) * 3600
    return {str(c["stream_id"]): [_p(it, False) for it in _rows(c["stream_id"]) if (it.get("stopTimestamp") or 0) > lo and (it.get("startTimestamp") or 0) < hi]
            for c in _ids(ids)}


@router.get("/epg/{cid}")
async def epg(cid: str, authorization: Optional[str] = Header(default=None)) -> list:
    _need(authorization)
    if cid not in _by_id():
        return []
    t = time.time()
    r = _rows(cid)
    if not any((it.get("stopTimestamp") or 0) > t for it in r):
        try:   # nothing held for this channel: ask the provider once
            got = (await instant_bundle.epg_for_channel(cid)).get("programmes") or []
            r = [{"title": g.get("title"), "desc": g.get("description"), "startTimestamp": g.get("start"), "stopTimestamp": g.get("stop")} for g in got]
        except Exception:  # noqa: BLE001
            r = []
    return [_p(it, True) for it in r if (it.get("stopTimestamp") or 0) > t - 6 * 3600]


@router.get("/search")
async def search(q: str, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    _need(authorization)
    q = q.strip().lower()
    if len(q) < 2:
        return {"ch": [], "pr": []}
    t = time.time()
    soon = t + 36 * 3600
    chs, hits = [], []
    for c in _channels():
        if len(chs) < 40 and q in str(c.get("name") or "").lower():
            chs.append(_ch(c))
        if len(hits) < 400:
            for it in _rows(c["stream_id"]):
                if (it.get("stopTimestamp") or 0) > t and (it.get("startTimestamp") or 0) < soon and q in str(it.get("title") or "").lower():
                    hits.append((c, it))
                    if len(hits) >= 400:
                        break
    hits.sort(key=lambda x: x[1].get("startTimestamp") or 0)
    return {"ch": chs, "pr": [{"c": _ch(c), "p": _p(it, False)} for c, it in hits[:60]]}


class PlayIn(BaseModel):
    id: str
    mode: str = ""


KEPT = Path(tempfile.gettempdir()) / "onnow_ios_live"


def _keep(sid: str, s: Dict[str, Any]) -> None:
    """The backend runs as more than one process: each session is also kept on disk so any of them can serve it."""
    try:
        KEPT.mkdir(exist_ok=True)
        tmp = KEPT / f"{sid}.{secrets.token_hex(4)}.tmp"
        tmp.write_text(json.dumps(s))
        tmp.replace(KEPT / f"{sid}.json")
    except OSError:
        pass


def _sess(sid: str, key: str = "") -> Optional[Dict[str, Any]]:
    s = _sessions.get(sid)
    if (s is None or (key and key not in s["segs"])) and re.fullmatch(r"[\w-]{16,40}", sid):
        try:
            s = _sessions[sid] = json.loads((KEPT / f"{sid}.json").read_text())
        except (OSError, ValueError):
            pass
    return s


def _sweep() -> None:
    t = time.time()
    for k in [k for k, v in _sessions.items() if t - v["seen"] > IDLE]:
        _sessions.pop(k, None)
    for f in (KEPT.iterdir() if KEPT.is_dir() else []):
        try:
            if t - f.stat().st_mtime > 3600:
                f.unlink()
        except OSError:
            pass


@router.post("/play")
async def play(body: PlayIn, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    account = _need(authorization)
    c = _by_id().get(body.id.strip())
    p = instant_bundle._provider_from_env()
    if not c or not p:
        raise HTTPException(404, "That channel is not on the list any more")
    _sweep()
    sid = secrets.token_urlsafe(18)
    steady = body.mode == "steady"
    _sessions[sid] = {"account": account, "src": instant_bundle._build_stream_url(p, c["stream_id"], ext="m3u8"), "list": "", "segs": {}, "seen": time.time(),
                      "steady": re.sub(r"\W", "_", str(c["stream_id"])) if steady else ""}
    _keep(sid, _sessions[sid])
    return {"ok": True, "sid": sid, "url": f"/api/ioslive/{'steady' if steady else 'hls'}/{sid}/index.m3u8"}


async def _playlist(s: Dict[str, Any]) -> str:
    """The provider's current playlist, with every part pointed back through here."""
    for attempt in range(3):
        url = s["list"] or s["src"]
        try:
            r = await _http().get(url)
        except httpx.HTTPError:
            s["list"] = ""
            continue
        text = r.text if r.status_code == 200 else ""
        if "#EXTM3U" not in text:
            s["list"] = ""   # the delivery link ran out: start again from the channel address
            continue
        base = str(r.url)
        lines = text.splitlines()
        if any(x.startswith("#EXT-X-STREAM-INF") for x in lines):   # a list of qualities: take the first
            first = next((x.strip() for x in lines if x.strip() and not x.startswith("#")), "")
            if not first:
                return ""
            s["list"] = urljoin(base, first)
            continue
        s["list"] = base
        out = []
        for x in lines:
            x = x.strip()
            if x and not x.startswith("#"):
                full = urljoin(base, x)
                key = hashlib.sha1(full.encode()).hexdigest()[:20]
                s["segs"][key] = full
                x = f"seg/{key}.ts"
            out.append(x)
        while len(s["segs"]) > 300:
            s["segs"].pop(next(iter(s["segs"])))
        return "\n".join(out) + "\n"
    return ""


@router.get("/hls/{sid}/index.m3u8")
async def hls_list(sid: str):
    s = _sess(sid)
    if not s:
        raise HTTPException(404, "gone")
    s["seen"] = time.time()
    text = await _playlist(s)
    _keep(sid, s)
    if not text:
        raise HTTPException(502, "The channel is not answering")
    return Response(text, media_type="application/vnd.apple.mpegurl", headers={"Cache-Control": "no-store"})


@router.get("/hls/{sid}/seg/{key}.ts")
async def hls_seg(sid: str, key: str):
    s = _sess(sid, key)
    url = s and s["segs"].get(key)
    if not url:
        raise HTTPException(404, "gone")
    s["seen"] = time.time()
    req = _http().build_request("GET", url)
    try:
        r = await _http().send(req, stream=True)
    except httpx.HTTPError:
        raise HTTPException(502, "The channel is not answering")
    if r.status_code != 200:
        await r.aclose()
        raise HTTPException(502, "The channel is not answering")

    async def body():
        try:
            async for chunk in r.aiter_bytes(65536):
                yield chunk
        finally:
            await r.aclose()

    head = {"Cache-Control": "no-store"}
    if r.headers.get("content-length"):
        head["Content-Length"] = r.headers["content-length"]
    return StreamingResponse(body(), media_type="video/mp2t", headers=head)


# ---- Smooth player: the server keeps a reserve of each watched channel and hands it out in longer parts,
# so the phone plays about 20 seconds behind live with a real buffer instead of 6 seconds.
STEADY = KEPT / "steady"
PART_SECONDS = 6.0     # provider parts (about 2 s each) are joined until this long
KEEP_PARTS = 8         # about 48 s of the channel on disk
_reserves: Dict[str, Dict[str, Any]] = {}


async def _provider_parts(s: Dict[str, Any]) -> List[tuple]:
    """(address, seconds) for every part in the provider's current playlist."""
    for attempt in range(3):
        try:
            r = await _http().get(s["list"] or s["src"])
        except httpx.HTTPError:
            s["list"] = ""
            continue
        text = r.text if r.status_code == 200 else ""
        if "#EXTM3U" not in text:
            s["list"] = ""
            continue
        base, lines = str(r.url), [x.strip() for x in text.splitlines()]
        if any(x.startswith("#EXT-X-STREAM-INF") for x in lines):
            first = next((x for x in lines if x and not x.startswith("#")), "")
            if not first:
                return []
            s["list"] = urljoin(base, first)
            continue
        s["list"] = base
        out, dur = [], 2.0
        for x in lines:
            if x.startswith("#EXTINF:"):
                try:
                    dur = float(x[8:].split(",")[0])
                except ValueError:
                    dur = 2.0
            elif x and not x.startswith("#"):
                out.append((urljoin(base, x), dur))
        return out
    return []


def _write_list(rv: Dict[str, Any]) -> None:
    segs = rv["segs"]
    out = ["#EXTM3U", "#EXT-X-VERSION:3", f"#EXT-X-TARGETDURATION:{max(int(PART_SECONDS) + 1, *(int(d) + 1 for _, d, _ in segs))}", f"#EXT-X-MEDIA-SEQUENCE:{segs[0][0]}",
           f"#EXT-X-DISCONTINUITY-SEQUENCE:{rv['gone_breaks']}"]
    for n, d, brk in segs:
        if brk:
            out.append("#EXT-X-DISCONTINUITY")
        out += [f"#EXTINF:{d:.3f},", f"seg/{n}.ts"]
    rv["text"] = "\n".join(out) + "\n"


async def _fill(cid: str, rv: Dict[str, Any]) -> None:
    """Runs while someone is watching: collects the channel's new parts and joins them into longer ones on disk."""
    d = STEADY / cid
    seen: List[str] = []
    buf, secs, brk, fails = [], 0.0, False, 0
    try:
        d.mkdir(parents=True, exist_ok=True)
        while time.time() - rv["seen"] < 25:
            parts = await _provider_parts(rv)
            fresh = [(u, t) for u, t in parts if u not in seen]
            fails = 0 if parts else fails + 1
            if fails > 20:
                break
            if seen and fresh and len(fresh) == len(parts):
                brk = True   # nothing in common with what came before: the channel jumped
            for u, t in fresh:
                seen.append(u)
                try:
                    r = await _http().get(u)
                    data = r.content if r.status_code == 200 else b""
                except httpx.HTTPError:
                    data = b""
                if not data:
                    brk = True
                    continue
                buf.append(data)
                secs += t
                if secs >= PART_SECONDS:
                    n = rv["n"]
                    rv["n"] += 1
                    tmp = d / f"{n}.tmp"
                    tmp.write_bytes(b"".join(buf))
                    tmp.replace(d / f"{n}.ts")
                    rv["segs"].append((n, secs, brk))
                    buf, secs, brk = [], 0.0, False
                    while len(rv["segs"]) > KEEP_PARTS:
                        old = rv["segs"].pop(0)
                        rv["gone_breaks"] += 1 if old[2] else 0
                        (d / f"{old[0]}.ts").unlink(missing_ok=True)
                    _write_list(rv)
            del seen[:-300]
            await asyncio.sleep(1.0)
    finally:
        if _reserves.get(cid) is rv:
            _reserves.pop(cid, None)
        for f in (d.iterdir() if d.is_dir() else []):
            f.unlink(missing_ok=True)


@router.get("/steady/{sid}/index.m3u8")
async def steady_list(sid: str):
    s = _sess(sid)
    cid = s and s.get("steady")
    if not cid:
        raise HTTPException(404, "gone")
    s["seen"] = time.time()
    rv = _reserves.get(cid)
    if rv is None:
        rv = _reserves[cid] = {"src": s["src"], "list": "", "segs": [], "n": int(time.time()), "gone_breaks": 0, "text": "", "seen": time.time()}
        rv["task"] = asyncio.create_task(_fill(cid, rv))
    for _ in range(40):   # the first viewer waits here while the reserve fills
        rv["seen"] = time.time()
        if len(rv["segs"]) >= 2 or rv["task"].done():
            break
        await asyncio.sleep(0.5)
    if len(rv["segs"]) < 2:
        raise HTTPException(502, "The channel is not answering")
    return Response(rv["text"], media_type="application/vnd.apple.mpegurl", headers={"Cache-Control": "no-store"})


@router.get("/steady/{sid}/seg/{n}.ts")
async def steady_seg(sid: str, n: int):
    s = _sess(sid)
    cid = s and s.get("steady")
    f = STEADY / cid / f"{n}.ts" if cid else None
    if not f or not f.is_file():
        raise HTTPException(404, "gone")
    s["seen"] = time.time()
    return FileResponse(f, media_type="video/mp2t", headers={"Cache-Control": "no-store"})


@router.post("/note")
async def note(body: dict, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """Keeps what a phone reports about a channel that kept stopping, so the cause can be found."""
    account = _need(authorization)
    doc = {k: (v if isinstance(v, (int, float, bool)) else str(v)[:300]) for k, v in list(body.items())[:20]}
    doc.update({"ts": time.time(), "app": "otg-live", "account": account})
    await reborn_cloud._db().reborn_diag.insert_one(doc)
    return {"ok": True}


@router.post("/stop/{sid}")
async def stop(sid: str) -> Dict[str, Any]:
    _sessions.pop(sid, None)
    return {"ok": True}
