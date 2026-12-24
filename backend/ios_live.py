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
    return {"user": account, "total": len(chans), "cats": cats, "first": _ch(first) if first else None, "line": bool(await _line(account))}


@router.get("/channels")
async def channels(cat: str = "", ids: str = "", authorization: Optional[str] = Header(default=None)) -> List[Dict[str, Any]]:
    _need(authorization)
    if ids:
        return [_ch(c) for c in _ids(ids)]
    return [_ch(c) for c in _channels() if str(c.get("category_id") or "") == cat]


_QUALITY = [(4, r"\b(4k|uhd)\b"), (3, r"\bfhd\b"), (2, r"\bhd\b"), (1, r"\bsd\b")]


def _grade(name: str) -> tuple:
    """A channel name split into what it is and how heavy its picture is: 'BBC One FHD' -> ('bbc one', 3)."""
    low = name.lower()
    rank = next((n for n, pat in _QUALITY if re.search(pat, low)), 2)
    base = re.sub(r"\b(4k|uhd|fhd|hd|sd|hevc|h265|50fps|60fps)\b", " ", low)
    return re.sub(r"[^a-z0-9]+", " ", base).strip(), rank


@router.get("/lighter/{cid}")
async def lighter(cid: str, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """The same channel in a lighter picture (FHD -> HD -> SD), for a connection that can't keep up."""
    _need(authorization)
    c = _by_id().get(cid)
    if not c:
        return {}
    base, rank = _grade(str(c.get("name") or ""))
    best = None
    for x in _channels():
        b, r = _grade(str(x.get("name") or ""))
        if b == base and r < rank and (best is None or r > best[0]):
            best = (r, x)
    return {"ch": _ch(best[1])} if best and base else {}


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
    line = await _line(account)
    if not line:
        return {"ok": False, "need": "line"}
    base = instant_bundle._base_url(p)
    state = await _line_state(line)
    if state == "wrong":
        return {"ok": False, "need": "line", "msg": "The Live TV login saved for you was not recognised. Enter it again."}
    if state == "expired":
        return {"ok": False, "msg": EXPIRED}
    own_id = await _line_stream(line, c)
    if not own_id:
        return {"ok": False, "msg": "This channel isn't available on your Live TV line right now."}
    if past:
        src = f"{base}/timeshift/{line['username']}/{line['password']}/{body.mins}/{body.at[:10]}:{body.at[11:13]}-{body.at[14:16]}/{own_id}.m3u8"
        _sessions[sid] = {"account": account, "src": src, "list": "", "segs": {}, "seen": time.time(), "cap": 8000, "steady": ""}
        _keep(sid, _sessions[sid])
        return {"ok": True, "sid": sid, "url": f"/api/ioslive/hls/{sid}/index.m3u8"}
    key = re.sub(r"\W", "_", account)[:60]
    d = OWN / key
    d.mkdir(parents=True, exist_ok=True)
    was = _want(d)
    try:   # a film this customer left playing on the phone lets go of the line
        film = (Path(tempfile.gettempdir()) / "onnow_ios_hls" / f"acct_{key}").read_text().strip()
        if re.fullmatch(r"[\w-]{16,40}", film) and (Path(tempfile.gettempdir()) / "onnow_ios_hls" / film).is_dir():
            (Path(tempfile.gettempdir()) / "onnow_ios_hls" / film / "stop").touch()
            was = was or film
    except OSError:
        pass
    handover = bool(was)
    for f in d.iterdir():
        if not f.name.startswith(sid) and f.name not in ("want.json", "seen"):
            f.unlink(missing_ok=True)
    (d / "want.json").write_text(json.dumps({"token": sid}))
    (d / "seen").write_text("")
    _sessions[sid] = {"account": account, "src": "", "list": "", "segs": {}, "seen": time.time(), "cap": 300, "steady": "", "own": key}
    _keep(sid, _sessions[sid])
    task = asyncio.create_task(_own_feed(d, sid, f"{base}/live/{line['username']}/{line['password']}/{own_id}.ts", line, handover))
    _feeds.add(task)
    task.add_done_callback(_feeds.discard)
    return {"ok": True, "sid": sid, "url": f"/api/ioslive/own/{sid}/index.m3u8"}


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


# ---- Own line: every customer plays on their own Live TV line, exactly as their box does. The server takes the line's
# continuous stream (the provider sends about 13 seconds up front, then real time) and cuts it into parts a phone can play.
OWN = KEPT / "own"
OWN_PART = 2.0   # short parts: the phone hears about new picture every 2 s, not every 4
OWN_KEEP = 48   # about 96 s: a phone whose connection dips catches up from here instead of losing the channel
BUSY = "Sorry, you can only view one programme at a time between your phone and box with Live TV. For additional lines for multi use, contact Jason."
EXPIRED = "Your Live TV line has run out. Contact Jason to renew it."
_feeds: set = set()


async def _line(account: str) -> Optional[Dict[str, str]]:
    """The Live TV login saved on this customer's account."""
    row = await reborn_cloud._db().vesper_accounts.find_one({"id": account}, {"_id": 0, "username": 1, "xtream_username": 1, "xtream_password": 1}) or {}
    pw = (row.get("xtream_password") or "").strip()
    u = (row.get("xtream_username") or row.get("username") or "").strip()
    return {"username": u, "password": pw} if u and pw else None


async def _line_state(line: Dict[str, str]) -> str:
    """ok, wrong, expired, or unknown when the provider did not answer."""
    p = instant_bundle._provider_from_env()
    try:
        r = await _http().get(f"{instant_bundle._base_url(p)}/player_api.php", params={"username": line["username"], "password": line["password"]})
        if r.status_code in (401, 403, 404):
            return "wrong"   # this provider answers an unknown login with a plain "not found" page
        ui = (r.json() or {}).get("user_info") or {}
    except (httpx.HTTPError, ValueError, AttributeError):
        return "unknown"
    if str(ui.get("auth")) != "1":
        return "wrong"
    exp = str(ui.get("exp_date") or "")
    if str(ui.get("status") or "Active") != "Active" or (exp.isdigit() and int(exp) < time.time()):
        return "expired"
    return "ok"


_line_lists: Dict[str, Dict[str, Any]] = {}


async def _line_stream(line: Dict[str, str], c: Dict[str, Any]) -> Optional[str]:
    """This channel's number on the customer's own line. The provider lists the same channels in the same order for
    every line but numbers them differently, so the channel is found by its place in the list, checked by name."""
    key = hashlib.sha1(line["username"].encode()).hexdigest()[:16]
    hit = _line_lists.get(key)
    f = KEPT / f"line_{key}.json"
    if not hit and _age(f) < 6 * 3600:
        try:
            hit = _line_lists[key] = {"at": f.stat().st_mtime, "rows": json.loads(f.read_text())}
        except (OSError, ValueError):
            hit = None
    if not hit or time.time() - hit["at"] > 6 * 3600:
        p = instant_bundle._provider_from_env()
        try:
            r = await _http().get(f"{instant_bundle._base_url(p)}/player_api.php", params={"username": line["username"], "password": line["password"], "action": "get_live_streams"}, timeout=40)
            rows = [[str(x.get("stream_id")), str(x.get("name") or "").strip()] for x in (r.json() if r.status_code == 200 else []) if isinstance(x, dict) and x.get("stream_id") is not None]
        except (httpx.HTTPError, ValueError):
            rows = []
        if len(rows) < 50:
            if not hit:
                return None
        else:
            hit = _line_lists[key] = {"at": time.time(), "rows": rows}
            try:
                KEPT.mkdir(parents=True, exist_ok=True)
                f.write_text(json.dumps(rows))
            except OSError:
                pass
    rows = hit["rows"]
    name = str(c.get("name") or "").strip()
    chans = _channels()
    at = next((i for i, x in enumerate(chans) if x is c), -1)
    if 0 <= at < len(rows) and rows[at][1] == name:
        return rows[at][0]
    same = [r[0] for r in rows if r[1] == name]
    if not same:
        return None
    nth = sum(1 for x in chans[:max(at, 0)] if str(x.get("name") or "").strip() == name)
    return same[min(nth, len(same) - 1)]


def _want(d: Path) -> str:
    try:
        return str(json.loads((d / "want.json").read_text()).get("token") or "")
    except (OSError, ValueError):
        return ""


def _age(f: Path) -> float:
    try:
        return time.time() - f.stat().st_mtime
    except OSError:
        return 1e9


class _Cutter:
    """Cuts a continuous MPEG-TS stream into parts that each start on a key picture."""

    def __init__(self) -> None:
        self.buf = bytearray()
        self.seg = bytearray()
        self.pat = b""
        self.pmt = b""
        self.pmt_pid = -1
        self.vpid = -1
        self.t0: Optional[int] = None
        self.v0: Optional[int] = None
        self.keys = 0

    def feed(self, data: bytes) -> List[tuple]:
        buf = self.buf
        buf += data
        out: List[tuple] = []
        i, n = 0, len(buf)
        while i + 188 <= n:
            if buf[i] != 0x47:
                j = buf.find(b"\x47", i + 1)
                i = j if j >= 0 else n
                continue
            b1 = buf[i + 1]
            pid = ((b1 & 0x1F) << 8) | buf[i + 2]
            start = b1 & 0x40
            if pid == 0:
                self.pat = bytes(buf[i:i + 188])
                if start and buf[i + 3] & 0x10:
                    o = i + 5 + buf[i + 4] + 8
                    while o + 4 <= i + 184:
                        if (buf[o] << 8) | buf[o + 1]:
                            self.pmt_pid = ((buf[o + 2] & 0x1F) << 8) | buf[o + 3]
                            break
                        o += 4
            elif pid == self.pmt_pid:
                if start:
                    self.pmt = bytes(buf[i:i + 188])
            elif start:
                afc = (buf[i + 3] >> 4) & 3
                o = i + 4
                key = False
                if afc & 2:
                    al = buf[i + 4]
                    key = al > 0 and bool(buf[i + 5] & 0x40)
                    o += 1 + al
                if afc & 1 and o + 14 <= i + 188 and buf[o] == 0 and buf[o + 1] == 0 and buf[o + 2] == 1 and 0xE0 <= buf[o + 3] <= 0xEF and buf[o + 7] & 0x80:
                    if self.vpid < 0:
                        self.vpid = pid
                    if pid == self.vpid:
                        pts = ((buf[o + 9] >> 1) & 7) << 30 | buf[o + 10] << 22 | (buf[o + 11] >> 1) << 15 | buf[o + 12] << 7 | buf[o + 13] >> 1
                        if self.v0 is None:
                            self.v0 = pts
                        if key:
                            self.keys += 1
                        elif not self.keys and ((pts - self.v0) & 0x1FFFFFFFF) > 8 * 90000:
                            key = True   # this stream does not mark its key pictures: cut on any picture
                        if key:
                            if self.t0 is None:
                                self.t0 = pts
                                self.seg = bytearray(self.pat + self.pmt)
                            else:
                                secs = ((pts - self.t0) & 0x1FFFFFFFF) / 90000
                                if secs >= OWN_PART or len(self.seg) > 40_000_000:
                                    out.append((bytes(self.seg), secs if secs < 30 else OWN_PART))
                                    self.seg = bytearray(self.pat + self.pmt)
                                    self.t0 = pts
            if self.t0 is not None:
                self.seg += buf[i:i + 188]
            i += 188
        del buf[:i]
        return out


async def _own_feed(d: Path, token: str, url: str, line: Dict[str, str], handover: bool) -> None:
    """Runs while this customer is watching: holds their one connection to the provider and writes the parts to disk."""
    segs: List[tuple] = []
    n, brk, gone, closes, refused = 0, False, 0, [], 0

    def live() -> bool:
        return _want(d) == token and _age(d / "seen") < 25

    async def fail() -> None:
        state = await _line_state(line)
        (d / f"{token}.err").write_text(EXPIRED if state in ("expired", "wrong") else BUSY)

    try:
        if handover:
            await asyncio.sleep(1.5)   # the channel this customer was on lets go of the line first
        while live():
            cut = _Cutter()
            got = 0
            try:
                async with _http().stream("GET", url, timeout=httpx.Timeout(12, connect=8)) as r:
                    if r.status_code != 200:
                        refused += 1
                        if refused >= 2:
                            await fail()
                            return
                        await asyncio.sleep(2)
                        continue
                    checked = time.time()
                    async for chunk in r.aiter_bytes(65536):
                        for data, secs in cut.feed(chunk):
                            tmp = d / f"{token}_{n}.tmp"
                            tmp.write_bytes(data)
                            tmp.replace(d / f"{token}_{n}.ts")
                            segs.append((n, secs, brk))
                            n, brk, got = n + 1, False, got + 1
                            while len(segs) > OWN_KEEP:
                                old = segs.pop(0)
                                gone += 1 if old[2] else 0
                                (d / f"{token}_{old[0]}.ts").unlink(missing_ok=True)
                            text = ["#EXTM3U", "#EXT-X-VERSION:3", f"#EXT-X-TARGETDURATION:{max(int(x[1]) + 1 for x in segs)}", f"#EXT-X-MEDIA-SEQUENCE:{segs[0][0]}", f"#EXT-X-DISCONTINUITY-SEQUENCE:{gone}"]
                            for x in segs:
                                text += (["#EXT-X-DISCONTINUITY"] if x[2] else []) + [f"#EXTINF:{x[1]:.3f},", f"seg/{x[0]}.ts"]
                            tmp = d / f"{token}.m3u8.tmp"
                            tmp.write_text("\n".join(text) + "\n")
                            tmp.replace(d / f"{token}.m3u8")
                        if time.time() - checked > 1:
                            checked = time.time()
                            if not live():
                                return
            except httpx.HTTPError:
                pass
            if not live():
                return
            # The provider ended the stream. Once can be a hiccup; again and again means the line is in use somewhere else.
            closes = [t for t in closes if time.time() - t < 90] + [time.time()]
            if len(closes) >= 3 or (got == 0 and len(closes) >= 2):
                await fail()
                return
            brk = True
            await asyncio.sleep(1)
    finally:
        for f in (d.iterdir() if d.is_dir() else []):
            if f.name.startswith(token) and not f.name.endswith(".err"):
                f.unlink(missing_ok=True)


def _own_dir(sid: str) -> Optional[Path]:
    s = _sess(sid)
    return OWN / s["own"] if s and s.get("own") else None


def _own_problem(d: Path, sid: str) -> str:
    try:
        return (d / f"{sid}.err").read_text()
    except OSError:
        return "" if _want(d) == sid else BUSY


@router.get("/own/{sid}/index.m3u8")
async def own_list(sid: str):
    d = _own_dir(sid)
    if not d:
        raise HTTPException(404, "gone")
    f = d / f"{sid}.m3u8"
    for _ in range(50):   # the first request waits here for the first parts
        why = _own_problem(d, sid)
        if why:
            raise HTTPException(409, why)
        try:
            (d / "seen").write_text("")
            text = f.read_text()
            if text.count("#EXTINF") >= 3:
                return Response(text, media_type="application/vnd.apple.mpegurl", headers={"Cache-Control": "no-store"})
        except OSError:
            pass
        await asyncio.sleep(0.4)
    raise HTTPException(502, "The channel is not answering")


@router.get("/own/{sid}/seg/{n}.ts")
async def own_seg(sid: str, n: int, range: Optional[str] = Header(default=None)):
    d = _own_dir(sid)
    f = d / f"{sid}_{n}.ts" if d else None
    if not f or not f.is_file():
        raise HTTPException(404, "gone")
    m = re.fullmatch(r"bytes=(\d+)-(\d*)", range or "")
    if not m:
        return FileResponse(f, media_type="video/mp2t", headers={"Cache-Control": "no-store", "Accept-Ranges": "bytes"})
    # A slice of the part: the phone asks for several slices at once, which is far quicker over a long distance than one download.
    size = f.stat().st_size
    a = int(m.group(1))
    b = min(size - 1, int(m.group(2)) if m.group(2) else size - 1)
    if a > b:
        raise HTTPException(416, "range")
    with f.open("rb") as fh:
        fh.seek(a)
        data = fh.read(b - a + 1)
    return Response(data, status_code=206, media_type="video/mp2t", headers={"Cache-Control": "no-store", "Accept-Ranges": "bytes", "Content-Range": f"bytes {a}-{b}/{size}"})


@router.get("/own/{sid}/state")
async def own_state(sid: str) -> Dict[str, Any]:
    d = _own_dir(sid)
    why = _own_problem(d, sid) if d else ""
    lag = _age(d / f"{sid}.m3u8") if d else 0   # seconds since the channel last sent this server a part
    return {"ok": not why, "msg": why, "lag": round(min(lag, 999), 1)}


class LineIn(BaseModel):
    username: str
    password: str


@router.post("/line")
async def save_line(body: LineIn, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """A customer whose account has no Live TV login saved enters it once; it is checked with the provider, then kept on their account."""
    account = _need(authorization)
    line = {"username": body.username.strip()[:80], "password": body.password.strip()[:80]}
    if not line["username"] or not line["password"]:
        raise HTTPException(400, "Enter your Live TV username and password")
    state = await _line_state(line)
    if state == "wrong":
        raise HTTPException(400, "That Live TV login was not recognised. Check it and try again.")
    if state == "expired":
        raise HTTPException(400, EXPIRED)
    if state != "ok":
        raise HTTPException(503, "Couldn't check that login right now. Try again in a moment.")
    await reborn_cloud._db().vesper_accounts.update_one({"id": account}, {"$set": {"xtream_username": line["username"], "xtream_password": line["password"]}})
    return {"ok": True}


_SPEED_BLOCK = secrets.token_bytes(4 * 1024 * 1024)


@router.get("/speed")
async def speed(mb: int = 4) -> Response:
    """A plain download of 1 to 4 MB, so the player can time this device's own connection."""
    return Response(_SPEED_BLOCK[: max(1, min(4, mb)) * 1024 * 1024], media_type="application/octet-stream", headers={"Cache-Control": "no-store", "Content-Encoding": "identity"})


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
    d = _own_dir(sid)
    if d and _want(d) == sid:
        (d / "want.json").write_text(json.dumps({"token": ""}))   # lets go of the customer's line straight away
    _sessions.pop(sid, None)
    return {"ok": True}
