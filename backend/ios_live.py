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


# ---------- catch-up: programmes that already went out, on the channels that keep an archive ----------
_past: Dict[str, Any] = {}          # channel id -> {"at": when fetched, "rows": [...]}
_replays: Dict[str, Any] = {"at": 0.0, "v": None, "busy": False, "part": None}
_AT = re.compile(r"^\d{4}-\d{2}-\d{2} \d{2}:\d{2}(:\d{2})?$")


def _archive() -> List[Dict[str, Any]]:
    return [c for c in _channels() if str(c.get("tv_archive")) == "1"]


def _days(c: Dict[str, Any]) -> int:
    try:
        return max(1, min(14, int(c.get("tv_archive_duration") or 1)))
    except (TypeError, ValueError):
        return 1


def _b64(v: Any) -> str:
    import base64
    try:
        return base64.b64decode(str(v or ""), validate=True).decode("utf-8", "replace").strip()
    except Exception:  # noqa: BLE001 - some providers send plain text
        return str(v or "").strip()


_past_lock = asyncio.Lock()
_past_state = {"last": 0.0, "users": 0}
PAST_GAP = 2.3      # the provider answers "429 Too many attempts" when its listings are asked for faster than this


def _past_file(sid: str) -> Path:
    return KEPT / f"past_{sid}.json"


async def _past_fetch(sid: str) -> Optional[list]:
    """One paced request for a channel's past listings; None when the provider would not answer."""
    p = instant_bundle._provider_from_env()
    for attempt in range(2):
        async with _past_lock:
            wait = _past_state["last"] + PAST_GAP - time.time()
            if wait > 0:
                await asyncio.sleep(wait)
            try:
                r = await _http().get(f"{instant_bundle._base_url(p)}/player_api.php", params={"username": p["username"], "password": p["password"], "action": "get_simple_data_table", "stream_id": sid})
                _past_state["last"] = time.time()
                if r.status_code == 200:
                    return (r.json() or {}).get("epg_listings") or []
                if r.status_code == 429:
                    _past_state["last"] = time.time() + 8
            except (httpx.HTTPError, ValueError):
                _past_state["last"] = time.time()
    return None


async def _past_rows(c: Dict[str, Any], user: bool = True) -> List[Dict[str, Any]]:
    """What this channel showed inside its archive window, newest first. Asked from the provider, kept ten minutes."""
    sid = str(c.get("stream_id"))
    hit = _past.get(sid)
    if not hit:
        try:
            hit = json.loads(_past_file(sid).read_text())
            _past[sid] = hit
        except (OSError, ValueError):
            hit = None
    if hit and time.time() - hit["at"] < 1800:
        return hit["rows"]
    rows: List[Dict[str, Any]] = []
    if user:
        _past_state["users"] += 1
    try:
        got = await _past_fetch(sid)
    finally:
        if user:
            _past_state["users"] -= 1
    if got is None:
        if hit:
            return hit["rows"]
        raise HTTPException(503, "The catch-up list is busy. Try again in a moment.")
    t = time.time()
    lo = t - _days(c) * 86400
    for it in got:
        try:
            a, b = int(it.get("start_timestamp") or 0), int(it.get("stop_timestamp") or 0)
        except (TypeError, ValueError):
            continue
        if b > t or a < lo or b <= a or str(it.get("has_archive", "1")) == "0" or not _AT.match(str(it.get("start") or "")):
            continue
        rows.append({"t": _b64(it.get("title")) or "—", "s": a, "e": b, "at": str(it["start"])[:16], "d": _b64(it.get("description"))[:600]})
    rows.sort(key=lambda x: -x["s"])
    _past[sid] = {"at": t, "rows": rows}
    try:
        KEPT.mkdir(parents=True, exist_ok=True)
        _past_file(sid).write_text(json.dumps(_past[sid]))
    except OSError:
        pass
    return rows


@router.get("/catchup")
async def catchup(authorization: Optional[str] = Header(default=None)) -> List[Dict[str, Any]]:
    """The channels that can be watched back, with how many days each keeps."""
    _need(authorization)
    return [dict(_ch(c), d=_days(c)) for c in _archive()]


@router.get("/catchup/{cid}")
async def catchup_channel(cid: str, authorization: Optional[str] = Header(default=None)) -> list:
    _need(authorization)
    c = _by_id().get(cid)
    if not c or str(c.get("tv_archive")) != "1":
        return []
    return [[x["t"], x["s"] * 1000, x["e"] * 1000, x["at"], x["d"]] for x in await _past_rows(c)]


def _sporty(name: str) -> bool:
    return any(w in name.lower() for w in ("sport", "espn", "bein", "dazn", "tsn ", "eurosport", "tnt", "racing", "golf", "cricket"))


async def _scan_replays() -> None:
    """Goes round the catch-up channels one at a time (sport channels first), publishing what it has found as it goes."""
    try:
        out: List[Dict[str, Any]] = []
        for c in sorted(_archive(), key=lambda c: not _sporty(str(c.get("name") or ""))):
            while _past_state["users"] > 0:
                await asyncio.sleep(0.5)
            try:
                rows = await _past_rows(c, user=False)
            except HTTPException:
                continue
            name = str(c.get("name") or "")
            sporty = _sporty(name)
            for x in rows:
                if x["e"] - x["s"] < 1500:
                    continue
                b = ios_live_sport._title_bucket(x["t"]) or ios_live_sport._rules(" " + x["t"].lower() + " " + name.lower() + " ") or ("other" if sporty else None)
                if b:
                    out.append({"ch": _ch(c), "t": x["t"], "s": x["s"] * 1000, "e": x["e"] * 1000, "at": x["at"], "b": b,
                                "sport": ios_live_sport.LABEL.get(b, "Other Sport"), "col": ios_live_sport.COLOUR.get(b, "#8FA1BF")})
            _replays["part"] = sorted(out, key=lambda x: -x["s"])[:600]
        _replays.update(at=time.time(), v=_replays["part"] or [])
    finally:
        _replays["busy"] = False


@router.get("/replays")
async def replays(authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """Sport that already went out and can still be watched back. The first call starts the look-up and says so."""
    _need(authorization)
    if (_replays["v"] is None or time.time() - _replays["at"] > 900) and not _replays["busy"]:
        _replays["busy"] = True
        _replays["part"] = None
        asyncio.create_task(_scan_replays())
    v = _replays["part"] if _replays["busy"] and _replays["part"] is not None and (_replays["v"] is None or len(_replays["part"]) > len(_replays["v"])) else _replays["v"]
    return {"ready": v is not None, "more": bool(_replays["busy"]), "l": v or []}


class PlayIn(BaseModel):
    id: str
    mode: str = ""
    at: str = ""      # catch-up: the programme's start as the provider wrote it
    mins: int = 0     # catch-up: how long it ran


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
    past = bool(body.at)
    if past and (not _AT.match(body.at) or str(c.get("tv_archive")) != "1" or not 1 <= body.mins <= 600):
        raise HTTPException(404, "That programme can't be watched back")
    steady = body.mode == "steady" and not past
    src = instant_bundle._build_stream_url(p, c["stream_id"], ext="m3u8")
    if past:
        src = f"{instant_bundle._base_url(p)}/timeshift/{p['username']}/{p['password']}/{body.mins}/{body.at[:10]}:{body.at[11:13]}-{body.at[14:16]}/{c['stream_id']}.m3u8"
    _sessions[sid] = {"account": account, "src": src, "list": "", "segs": {}, "seen": time.time(), "cap": 8000 if past else 300,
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
        while len(s["segs"]) > s.get("cap", 300):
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


_SPEED_BLOCK = secrets.token_bytes(4 * 1024 * 1024)


@router.get("/speed")
async def speed() -> Response:
    """A plain 4 MB download, so the player can time this device's own connection."""
    return Response(_SPEED_BLOCK, media_type="application/octet-stream", headers={"Cache-Control": "no-store", "Content-Encoding": "identity"})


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
