"""ON NOW Tunes web app (iPhone 'Add to Home Screen') — catalogue proxy, original-recording match, lyrics."""
from __future__ import annotations

import asyncio
import re
import time
import unicodedata
from typing import Any

import httpx
from fastapi import APIRouter, HTTPException, Query, Request

tunes_web = APIRouter(prefix="/tunes", tags=["tunes-web"])

_cache: dict[str, tuple[float, Any]] = {}
_DZ_OK = re.compile(r"^(playlist/\d+|album/\d+|artist/\d+(/(top|albums|related|radio))?|chart/0/(artists|tracks)|editorial/0/releases|search(/(album|artist))?)$")


def _get(key: str) -> Any:
    hit = _cache.get(key)
    return hit[1] if hit and hit[0] > time.time() else None


def _put(key: str, value: Any, ttl: int) -> Any:
    if len(_cache) > 5000:
        _cache.clear()
    _cache[key] = (time.time() + ttl, value)
    return value


@tunes_web.get("/dz/{path:path}")
async def deezer(path: str, request: Request):
    if not _DZ_OK.match(path):
        raise HTTPException(404, "Not available")
    qs = str(request.url.query)
    key = f"dz:{path}?{qs}"
    hit = _get(key)
    if hit is not None:
        return hit
    async with httpx.AsyncClient(timeout=15) as c:
        r = await c.get(f"https://api.deezer.com/{path}" + (f"?{qs}" if qs else ""))
    if r.status_code != 200:
        raise HTTPException(502, "Catalogue unavailable")
    return _put(key, r.json(), 600 if path.startswith("search") else 3600)


# ── Original-recording match (port of the Android app's Match.kt) ──
_BAD = ["cover", "karaoke", "tribute", "instrumental", "originally performed", "made famous", "in the style of", "style of",
        "backing track", "lullaby", "piano version", "8d", "nightcore", "sped up", "slowed", "reverb", "mashup", "parody",
        "live", "remix", "acoustic", "re-recorded", "rerecorded", "re-record", "demo", "reaction", "lesson", "tutorial", "guitar tab",
        "bass boosted", "fan made", "kidz bop", "medley", "megamix", "ringtone", "music box", "8-bit", "8 bit", "cover by", "top of the pops",
        "performance", "session", "concert", "tour", "rehearsal", "subtitulado", "traduzione", "traduction", "legendado", "español",
        "choreography", "dance video", "full album", "playlist", "greatest hits"]
_BAD_UP = ["karaoke", "tribute", "cover", "kidz bop", "hit crew", "starlite", "sing king", "karafun", "party tyme", "ameritz", "lullaby"]


def norm(s: str) -> str:
    s = "".join(ch for ch in unicodedata.normalize("NFD", s.lower()) if unicodedata.category(ch) != "Mn")
    s = s.replace("&", " and ")
    s = re.sub(r"[^a-z0-9 ]", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def core(title: str) -> str:
    t = title.lower()
    t = re.sub(r"[(\[][^)\]]*(feat|ft\.|with |remaster|version|edit|mix|mono|stereo|bonus|deluxe|from |single|explicit|album)[^)\]]*[)\]]", " ", t)
    t = re.sub(r" - .*(remaster|version|edit|mix|mono|stereo|single|bonus|from ).*$", " ", t)
    t = re.sub(r"\b(feat\.?|ft\.?|featuring)\b.*$", " ", t)
    return norm(t)


def score(artist: str, title: str, seconds: int, c: dict[str, Any]) -> int:
    want, want_raw, got = core(title), norm(title), norm(c.get("title") or "")
    up = norm(c.get("uploader") or c.get("channel") or "")
    if not want:
        return -100
    gw = got.split(" ")
    if not all(w in gw for w in want.split(" ")):
        return -100
    for b in _BAD:
        rx = re.compile(r"\b" + re.escape(b) + r"\b")
        if rx.search(got) and not rx.search(want_raw):
            return -100
    if any(b in up for b in _BAD_UP):
        return -100
    main = norm(re.split(r",| feat| ft\.| & | x | and ", artist, flags=re.IGNORECASE)[0])
    if not main:
        return -100
    cu, cm = up.replace(" ", ""), main.replace(" ", "")
    verified = bool(c.get("channel_is_verified"))
    own = cu in (cm, cm + "vevo", cm + "topic", cm + "official", "the" + cm) or (verified and len(cm) > 3 and cm in cu)
    dur = int(c.get("duration") or 0)
    d = abs(dur - seconds) if seconds > 0 and dur > 0 else -1
    if own:
        s = 100 + (0 if d < 0 else 40 if d <= 3 else 30 if d <= 8 else 10 if d <= 30 else 0 if d <= 100 else -70)
        s += 12 if "audio" in got else 8 if "official" in got else 4 if "lyric" in got else 0
        return s
    if not (main in got or cm in cu) or d > 4:
        return -100
    s = 50 + (15 if 0 <= d <= 2 else 0) + (10 if "audio" in got else 0) - (5 if "lyric" in got else 0) + (5 if verified else 0)
    return s


def _search(q: str) -> list[dict[str, Any]]:
    import yt_dlp
    with yt_dlp.YoutubeDL({"quiet": True, "no_warnings": True, "extract_flat": True, "skip_download": True, "socket_timeout": 8}) as y:
        info = y.extract_info(f"ytsearch12:{q}", download=False) or {}
    return [e for e in (info.get("entries") or []) if e and e.get("id")]


def _match(artist: str, title: str, seconds: int) -> dict[str, Any] | None:
    q = f"{artist} {core(title) or title}"
    ranked = sorted(((score(artist, title, seconds, c), c) for c in _search(q)), key=lambda x: -x[0])
    if not ranked or ranked[0][0] < 100:
        ranked = sorted(ranked + [(score(artist, title, seconds, c), c) for c in _search(q + " official audio")], key=lambda x: -x[0])
    seen, ids = set(), []
    for sc, c in ranked:
        if sc >= 40 and c["id"] not in seen:
            seen.add(c["id"])
            ids.append(c["id"])
    if not ids:
        return None
    return {"ids": ids[:3], "how": "official" if ranked[0][0] >= 100 else "same recording"}


@tunes_web.get("/match")
async def match(artist: str = Query(..., min_length=1, max_length=200), title: str = Query(..., min_length=1, max_length=200), seconds: int = 0):
    key = f"m:{norm(artist)}|{norm(title)}"
    hit = _get(key)
    if hit is not None:
        return hit
    try:
        found = await asyncio.to_thread(_match, artist, title, seconds)
    except Exception:
        raise HTTPException(502, "Search failed")
    if not found:
        raise HTTPException(404, "Original recording not found")
    return _put(key, found, 86400)


@tunes_web.get("/lyrics")
async def lyrics(artist: str = Query(..., max_length=200), title: str = Query(..., max_length=200), duration: int = 0):
    key = f"l:{norm(artist)}|{norm(title)}"
    hit = _get(key)
    if hit is not None:
        return hit
    name = core(title) or title
    async with httpx.AsyncClient(timeout=12, headers={"User-Agent": "ON NOW Tunes"}) as c:
        o = None
        p = {"artist_name": artist, "track_name": name}
        if duration:
            p["duration"] = duration
        r = await c.get("https://lrclib.net/api/get", params=p)
        if r.status_code == 200:
            o = r.json()
        else:
            r = await c.get("https://lrclib.net/api/search", params={"artist_name": artist, "track_name": name})
            lst = r.json() if r.status_code == 200 else []
            o = next((x for x in lst if len(x.get("syncedLyrics") or "") > 10), lst[0] if lst else None)
    out = {"synced": (o or {}).get("syncedLyrics") or "", "plain": (o or {}).get("plainLyrics") or ""}
    return _put(key, out, 86400)


def make_guard(get_account):
    """Vesper login required."""
    async def guard(request: Request):
        await get_account(authorization=request.headers.get("authorization"))
    return guard
