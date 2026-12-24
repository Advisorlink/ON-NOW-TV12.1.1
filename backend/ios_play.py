"""Plays ON NOW TV Direct films in a phone browser (iPhone / iPad).

Most films on the line are .mkv, which Safari will not play. The picture is passed through untouched,
the sound is turned into AAC, and the result is handed over as an HLS stream the phone plays natively.
"""
import asyncio
import json
import os
import re
import secrets
import shutil
import signal
import tempfile
import time
from pathlib import Path
from typing import Any, Dict, List, Optional

from fastapi import APIRouter, Header, HTTPException
from fastapi.responses import FileResponse, Response
from pydantic import BaseModel

import httpx

import reborn_cloud
import vod_match

router = APIRouter(prefix="/api/ios", tags=["ios"])

BASE = Path(tempfile.gettempdir()) / "onnow_ios_hls"
for _old in (BASE.iterdir() if BASE.is_dir() else []):   # left behind by an earlier run; another process may be using the newer ones
    if _old.is_dir() and time.time() - _old.stat().st_mtime > 6 * 3600:
        shutil.rmtree(_old, ignore_errors=True)
UA = "Vesper-ExoPlayer/2.7.43"
AHEAD = 20        # segments prepared beyond the one the phone last asked for
KEEP_BEHIND = 40  # segments kept behind it
IDLE = 90         # seconds without a request before a session is closed
_sessions: Dict[str, Dict[str, Any]] = {}


KINDS = [(n, re.compile(p, re.I)) for n, p in (("Blu-ray Remux", r"remux"), ("Blu-ray", r"blu-?ray|bdrip|brrip|\bbd\b"), ("Web", r"web-?dl|web-?rip|\bweb\b|amzn|\bnf\b"),
                                                ("TV recording", r"hdtv|pdtv"), ("Cinema recording", r"\bcam\b|hdcam|telesync|\bts\b|hdts|telecine"), ("DVD", r"dvd"))]
BY = re.compile(r"\u2699\ufe0f?\s*([\w.\-]{2,24})")
UHD = re.compile(r"2160p|\b4k\b|\buhd\b", re.I)


async def _others(sid_in: str) -> list:
    """The other sources the Android app falls back on, best first: ready-to-play, English, 1080p, sensible size."""
    kind = "series" if sid_in.count(":") >= 2 else "movie"
    try:
        async with httpx.AsyncClient(timeout=45) as c:
            rows = (await c.get(f"http://127.0.0.1:8001/api/streams/{kind}/{sid_in}")).json().get("streams") or []
    except Exception:  # noqa: BLE001
        return []
    out = []
    for i, o in enumerate(rows):
        url = str(o.get("url") or "")
        text = f"{o.get('title') or ''} {o.get('name') or ''} {o.get('description') or ''}"
        if not url.startswith("http") or UHD.search(f"{text} {o.get('_quality_label') or ''}") or "3D" in text or o.get("_pm_uncached"):
            continue
        gb = o.get("_size_gb") if isinstance(o.get("_size_gb"), (int, float)) and o.get("_size_gb") > 0 else None
        band = 3 if gb is None else 1 if gb < 1 else 2 if gb > 4 else 0
        fhd = 0 if "1080" in text and not re.search(r"\bav1\b", text, re.I) else 1
        key = (0 if o.get("_pm_cached") else 4) + (0 if o.get("_english_strict") else 2) + (0 if o.get("_is_english", True) else 1)
        label = re.sub(r"\s+", " ", str(o.get("_quality_label") or o.get("name") or "")).strip()[:40]
        out.append(((key >= 4, fhd, band, gb or 1e9, key, i), url, gb, fhd, label, i, text))
    return sorted(out)


def _kbps(info: Dict[str, Any]) -> float:
    return float((info.get("format") or {}).get("bit_rate") or 0) / 1000


def _usable(info: Dict[str, Any]) -> bool:
    """A picture a phone can play, and never 4K: 1080p and 720p only."""
    secs = float((info.get("format") or {}).get("duration") or 0)
    if 0 < secs < 240:   # a short clip standing in for the film ("this file is not available")
        return False
    return any(x.get("codec_type") == "video" and x.get("codec_name") in ("h264", "hevc")
               and int(x.get("width") or 0) <= 1920 and int(x.get("height") or 0) <= 1090 for x in info.get("streams", []))


def _right_length(info: Dict[str, Any], mins: float) -> bool:
    secs = float((info.get("format") or {}).get("duration") or 0)
    return not mins or not secs or 0.6 * mins * 60 <= secs <= 1.6 * mins * 60


class PlayIn(BaseModel):
    id: str
    title: str = ""
    year: Optional[int] = None
    t: float = 0
    max_kbps: Optional[float] = None   # what the phone's connection can carry
    pick: Optional[str] = None         # a source the person chose: "direct" or a row number from /sources
    audio: Optional[int] = None        # a sound track the person chose
    skip_direct: bool = False          # the customer's line would not open: go straight to the other sources
    avoid: List[str] = []              # sources that would not play on this device
    h264: bool = False                 # Watch Together: a picture every phone, browser and box can play
    url: Optional[str] = None          # Watch Together: the exact file a box hosting the party is playing
    mins: float = 0                    # how long the film or episode runs, to tell the real thing from a stand-in


def _seg_no(name: str) -> int:
    m = re.match(r"s(\d+)\.m4s$", name)
    return int(m.group(1)) if m else -1


def _close(sid: str) -> None:
    s = _sessions.pop(sid, None)
    if not s:
        return
    p = s["proc"]
    if p.returncode is None:
        try:
            p.send_signal(signal.SIGCONT)
            p.kill()
        except ProcessLookupError:
            pass
    shutil.rmtree(s["dir"], ignore_errors=True)


async def _mind(sid: str) -> None:
    """Keeps the converter a little ahead of the phone, clears what has been watched, closes idle sessions."""
    while sid in _sessions:
        await asyncio.sleep(1)
        s = _sessions.get(sid)
        if not s:
            return
        try:
            note = s["dir"] / "seen"
            s["seen"] = max(s["seen"], note.stat().st_mtime)
            n = int(note.read_text() or -1)
            if n >= 0:
                s["last"] = max(s["last"], n) if n - s["last"] < 200 else n
        except (OSError, ValueError):
            pass
        if (s["dir"] / "stop").exists() or time.time() - s["seen"] > IDLE:
            _close(sid)
            return
        try:
            made = [_seg_no(n) for n in os.listdir(s["dir"])]
        except FileNotFoundError:
            return
        newest = max(made, default=-1)
        p = s["proc"]
        if p.returncode is None:
            want_stop = newest - s["last"] > AHEAD
            if want_stop != s["stopped"]:
                try:
                    p.send_signal(signal.SIGSTOP if want_stop else signal.SIGCONT)
                    s["stopped"] = want_stop
                except ProcessLookupError:
                    pass
        for n in made:
            if 0 <= n < s["last"] - KEEP_BEHIND:
                (s["dir"] / f"s{n:05d}.m4s").unlink(missing_ok=True)


async def _probe(url: str) -> Dict[str, Any]:
    p = await asyncio.create_subprocess_exec(
        "ffprobe", "-v", "error", "-user_agent", UA, "-show_entries",
        "format=duration,bit_rate:stream=index,codec_type,codec_name,width,height,channels:stream_tags=language,title", "-of", "json", url,
        stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
    try:
        out, _ = await asyncio.wait_for(p.communicate(), 30)
        return json.loads(out or b"{}")
    except (asyncio.TimeoutError, ValueError):
        if p.returncode is None:
            p.kill()
        return {}


@router.post("/play")
async def play(body: PlayIn, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    account = vod_match._account_from_bearer(authorization)
    if not account:
        raise HTTPException(401, "Sign in again")
    sid_in = body.id.strip()
    if sid_in.count(":") >= 2:
        found = await vod_match.vod_match_episode(id=sid_in, title=body.title, year=body.year, authorization=authorization)
    else:
        found = await vod_match.vod_match(imdb_id=sid_in, title=body.title, year=body.year, authorization=authorization)
    streams = found.get("streams") or []

    together = body.h264   # Watch Together: the same customer may be on two screens, and neither uses their line
    for old in [] if together else [k for k, v in _sessions.items() if v["account"] == account]:
        _close(old)
    # One film at a time per customer, whichever process started the last one, and their line is taken back from Live TV on the phone.
    mark = BASE / ("acct_" + re.sub(r"\W", "_", account)[:60])
    waited = False
    try:
        prev = "" if together else mark.read_text().strip()
        if re.fullmatch(r"[\w-]{16,40}", prev) and (BASE / prev).is_dir():
            (BASE / prev / "stop").touch()
            waited = True
    except OSError:
        pass
    try:
        if together:
            raise OSError
        want = Path(tempfile.gettempdir()) / "onnow_ios_live" / "own" / re.sub(r"\W", "_", account)[:60] / "want.json"
        if json.loads(want.read_text()).get("token"):
            want.write_text(json.dumps({"token": ""}))
            waited = True
    except (OSError, ValueError):
        pass
    if waited:
        await asyncio.sleep(1.5)

    url, info, source = "", {}, "direct"
    using = "direct"
    if body.skip_direct:
        streams = []
    if streams:
        url = streams[0]["url"]
        info = await _probe(url)
        if not info.get("streams"):   # the line may still be letting go of the last film
            await asyncio.sleep(2)
            info = await _probe(url)
        if not info.get("streams") and not body.pick:
            # The film is on the customer's line but the line will not open: most likely Live TV is using it on another screen.
            # The phone says so, then asks again for the next best source.
            return {"ok": False, "reason": "line busy"}
    cap = min(40000.0, max(700.0, float(body.max_kbps or 8000)))
    shared = (body.url or "").strip()
    got = await _probe(shared) if re.match(r"https?://(?!localhost|127\.|10\.|192\.168\.|169\.254\.)[\w.-]+", shared) else {}
    if _usable(got):
        url, info, source, using = shared, got, "other", "host"
    elif body.pick and body.pick.isdigit():
        row = next((r for r in await _others(sid_in) if r[5] == int(body.pick)), None)
        got = await _probe(row[1]) if row else {}
        if not _usable(got):
            return {"ok": False, "reason": "format"}
        url, info, source = row[1], got, "other"
        using = str(row[5])
    elif body.pick == "direct":
        if not _usable(info):
            return {"ok": False, "reason": "format" if info.get("streams") else found.get("reason") or "not found"}
    elif not _usable(info) or _kbps(info) > cap * 1.15:
        # Not on ON NOW Direct, its file can't be read, or it is too heavy for this phone's connection
        # (many Direct films are 4K at 20 Mbps): use the other sources, like the Android app does.
        best = await _best_other(sid_in, info, cap, body.h264, body.avoid, body.mins)
        if best and (not _usable(info) or _kbps(best[1]) < _kbps(info)):
            url, info, source = best[0], best[1], "other"
            using = str(best[2])
        elif not streams:
            return {"ok": False, "reason": found.get("reason") or "not found"}
    vids = [x for x in info.get("streams", []) if x.get("codec_type") == "video" and x.get("codec_name") not in ("mjpeg", "png")]
    auds = [x for x in info.get("streams", []) if x.get("codec_type") == "audio"]
    if not vids:
        return {"ok": False, "reason": "unreadable"}
    codec = vids[0].get("codec_name")
    if codec not in ("h264", "hevc"):
        return {"ok": False, "reason": "format"}
    duration = float((info.get("format") or {}).get("duration") or 0)
    start = max(0.0, min(float(body.t or 0), max(0.0, duration - 20)))
    audio = next((a for a in auds if a.get("index") == body.audio), None) or next((a for a in auds if (a.get("tags") or {}).get("language", "").lower() in ("eng", "en")), auds[0] if auds else None)
    tracks = [{"index": a.get("index"), "lang": (a.get("tags") or {}).get("language", ""), "name": (a.get("tags") or {}).get("title", ""), "codec": a.get("codec_name", ""), "channels": a.get("channels") or 0} for a in auds]

    sid = secrets.token_urlsafe(18)
    d = BASE / sid
    d.mkdir(parents=True)
    cmd = ["ffmpeg", "-nostdin", "-loglevel", "error", "-user_agent", UA,
           "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "10"]
    if start > 0:
        # Start sound and picture together at the nearest earlier cut point; an exact seek starts the sound seconds after the picture and players drift.
        cmd += ["-noaccurate_seek", "-ss", f"{start:.2f}"]
    cmd += ["-i", url, "-map", f"0:{vids[0]['index']}"]
    if audio:
        cmd += ["-map", f"0:{audio['index']}", "-c:a", "aac", "-ac", "2", "-b:a", "160k"]
    cmd += ["-c:v", "copy"] + (["-tag:v", "hvc1"] if codec == "hevc" else [])
    cmd += ["-sn", "-dn", "-f", "hls", "-hls_time", "4", "-hls_list_size", "0", "-hls_playlist_type", "event",
            "-hls_segment_type", "fmp4", "-hls_fmp4_init_filename", "init.mp4", "-hls_flags", "independent_segments+temp_file",
            "-hls_segment_filename", str(d / "s%05d.m4s"), str(d / "index.m3u8")]
    proc = await asyncio.create_subprocess_exec(*cmd, stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.PIPE)
    _sessions[sid] = {"proc": proc, "dir": d, "account": account, "seen": time.time(), "last": 0, "stopped": False}
    try:
        mark.write_text(sid)
    except OSError:
        pass

    for _ in range(100):
        if (d / "index.m3u8").exists() and (d / "s00000.m4s").exists():
            break
        if proc.returncode is not None:
            err = (await proc.stderr.read()).decode("utf-8", "replace")[-300:]
            _close(sid)
            return {"ok": False, "reason": "could not open", "detail": err}
        await asyncio.sleep(0.25)
    else:
        _close(sid)
        return {"ok": False, "reason": "too slow"}
    asyncio.create_task(_mind(sid))
    return {"ok": True, "sid": sid, "url": f"/api/ios/hls/{sid}/index.m3u8", "start": start, "duration": duration, "video": codec, "source": source, "pick": using, "kbps": round(_kbps(info)),
            "width": vids[0].get("width") or 0, "height": vids[0].get("height") or 0, "audios": tracks, "audio": audio.get("index") if audio else None}


@router.get("/hls/{sid}/{name}")
async def hls(sid: str, name: str):
    # The backend runs as more than one process: the files are shared on disk, the list of sessions is not.
    d = BASE / sid
    if not re.fullmatch(r"[\w-]{16,40}", sid) or not re.fullmatch(r"index\.m3u8|init\.mp4|s\d{5}\.m4s", name) or not d.is_dir():
        raise HTTPException(404, "gone")
    try:
        (d / "seen").write_text(str(_seg_no(name)))
    except OSError:
        pass
    f = d / name
    if name == "index.m3u8":
        text = f.read_text()
        # Without this a phone starts at the newest part instead of the beginning.
        text = text.replace("#EXTM3U\n", "#EXTM3U\n#EXT-X-START:TIME-OFFSET=0,PRECISE=YES\n", 1)
        return Response(text, media_type="application/vnd.apple.mpegurl", headers={"Cache-Control": "no-store"})
    if not f.exists():
        raise HTTPException(404, "gone")
    return FileResponse(f, media_type="video/mp4", headers={"Cache-Control": "no-store"})


def _fits(rows: list, fit_gb: float) -> list:
    """The ready-to-play copies this connection can carry, in the order they are tried. The first three are the ones marked Recommended:
    English, 1080p, not filmed in a cinema, smallest first; then the rest, best picture first."""
    fits = [r for r in rows if r[2] and r[2] <= fit_gb and not r[0][0]]
    first = [r for r in fits if r[0][1] == 0 and r[0][4] == 0 and not KINDS[4][1].search(r[6])]
    return first + sorted([r for r in fits if r not in first], key=lambda r: (r[3], r[0][4], -r[2]))


async def _best_other(sid_in: str, info: Dict[str, Any], cap: float, h264: bool, avoid: List[str], mins: float):
    """The copy from the other sources that suits this connection: (url, probe, pick number), or None."""
    secs = float((info.get("format") or {}).get("duration") or 0) or (2700 if sid_in.count(":") >= 2 else 6600)
    fit_gb = cap * secs / 8 / 1024 / 1024
    rows = await _others(sid_in)
    fits = _fits(rows, fit_gb)
    rest = [r for r in rows if r not in fits]
    if _usable(info):   # a lighter copy is wanted: smallest first when nothing fits
        rest = sorted([r for r in rest if r[2] and not r[0][0]], key=lambda r: r[2])
    best = None
    tries = [r for r in fits[:5] + rest[:5] if str(r[5]) not in avoid][:8 if h264 or avoid else 5]
    odd = None
    for r in tries:
        got = await _probe(r[1])
        if not _usable(got) or not _right_length(got, mins):
            continue
        if h264 and not any(x.get("codec_name") == "h264" for x in got.get("streams", [])):
            odd = odd or (r[1], got, r[5])   # kept only in case nothing plainer turns up
            continue
        if best is None or _kbps(got) < _kbps(best[1]):
            best = (r[1], got, r[5])
        if _kbps(got) <= cap * 1.15:
            break
    return best or odd


@router.get("/party-pick/{item}")
async def party_pick(item: str, mins: float = 0, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """A box hosting Watch Together asks for the copy every screen in the room can carry, phones included."""
    if not vod_match._account_from_bearer(authorization):
        raise HTTPException(401, "Sign in again")
    best = await _best_other(item.strip(), {}, 2500.0, True, [], mins)
    if not best:
        return {"ok": False}
    return {"ok": True, "url": best[0], "pick": best[2], "kbps": round(_kbps(best[1]))}


@router.get("/source/{item}")
async def source(item: str, pick: int, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """Watch Together: the file a phone hosting the party chose, so a box in the party plays that same one."""
    if not vod_match._account_from_bearer(authorization):
        raise HTTPException(401, "Sign in again")
    row = next((r for r in await _others(item.strip()) if r[5] == pick), None)
    return {"url": row[1] if row else ""}


@router.get("/sources/{item}")
async def sources(item: str, kbps: float = 2000, secs: float = 0, using: str = "", authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """What the Swap stream list shows: ON NOW Direct first, then the ready-to-play copies from the other sources."""
    if not vod_match._account_from_bearer(authorization):
        raise HTTPException(401, "Sign in again")
    every = await _others(item.strip())
    rows = [r for r in every if not r[0][0]][:30]
    rows += [r for r in every if str(r[5]) == using and r not in rows]   # the copy in use is always in the list
    out, top = [{"pick": "direct", "label": "ON NOW Direct", "gb": None, "kind": "", "by": "", "rec": False}], [r[5] for r in _fits(rows, min(40000.0, max(700.0, kbps)) * (secs or (2700 if item.count(":") >= 2 else 6600)) / 8 / 1024 / 1024)[:3]]
    for r in rows:
        kind = next((n for n, rx in KINDS if rx.search(r[6])), "")
        by = BY.search(r[6])
        rec = r[5] in top
        out.append({"pick": str(r[5]), "label": r[4] or "Stream", "gb": r[2], "kind": kind, "by": by.group(1) if by else "", "rec": bool(rec)})
    return {"sources": out[:1] + [o for o in out[1:] if o["rec"]] + [o for o in out[1:] if not o["rec"]]}


@router.get("/subs/{item}")
async def subs(item: str, n: Optional[int] = None, authorization: Optional[str] = Header(default=None)):
    """The subtitle list for a film or episode, or with n the words of one of them."""
    if not vod_match._account_from_bearer(authorization):
        raise HTTPException(401, "Sign in again")
    item = item.strip()
    kind = "series" if item.count(":") >= 2 else "movie"
    try:
        async with httpx.AsyncClient(timeout=30, follow_redirects=True) as c:
            rows = (await c.get(f"http://127.0.0.1:8001/api/subtitles/{kind}/{item}")).json().get("subtitles") or []
            if n is None:
                return {"subs": [{"n": i, "lang": str(o.get("lang") or ""), "name": str(o.get("subtitleFileName") or o.get("movieReleaseName") or "")[:60]} for i, o in enumerate(rows)][:200]}
            if not 0 <= n < len(rows):
                raise HTTPException(404, "gone")
            r = await c.get(str(rows[n]["url"]))
            return Response(r.content.decode("utf-8", "replace")[:2_000_000], media_type="text/plain; charset=utf-8")
    except httpx.HTTPError:
        raise HTTPException(502, "Subtitles are not answering")


@router.get("/version")
async def version() -> Dict[str, Any]:
    """Which build of the iPhone player this server is running, so a release can be checked from outside."""
    return {"build": "2026-12-20d", "pid": os.getpid()}


@router.post("/stop/{sid}")
async def stop(sid: str) -> Dict[str, Any]:
    if sid not in _sessions and re.fullmatch(r"[\w-]{16,40}", sid) and (BASE / sid).is_dir():
        (BASE / sid / "stop").touch()   # started by another process: it closes it within a second
    _close(sid)
    return {"ok": True}


@router.post("/note")
async def note(body: dict, authorization: Optional[str] = Header(default=None)) -> Dict[str, Any]:
    """Keeps what a phone reports about a film that kept stopping, so the cause can be found."""
    account = vod_match._account_from_bearer(authorization)
    if account:
        doc = {k: (v if isinstance(v, (int, float, bool)) else str(v)[:300]) for k, v in list(body.items())[:20]}
        doc.update({"ts": time.time(), "app": "otg-web", "account": account})
        await reborn_cloud._db().reborn_diag.insert_one(doc)
    return {"ok": True}
