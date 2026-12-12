"""ON NOW Tunes web app (iPhone 'Add to Home Screen') — catalogue proxy, original-recording match, lyrics."""
from __future__ import annotations

import asyncio
import json
import re
import time
import unicodedata
import zlib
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


# ── Spotify playlist import (public playlists and albums; Spotify's embed page shows the first 100 songs) ──
_SP_REF = re.compile(r"(playlist|album)[/:]([A-Za-z0-9]{16,})")
_SP_LINK = re.compile(r"https://(?:spotify\.link|spotify\.app\.link|open\.spotify\.com)/[^\s\"'<>]+")
_SP_DATA = re.compile(r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', re.S)
_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"


def _dz_track(t: dict[str, Any]) -> dict[str, Any]:
    a, al = t.get("artist") or {}, t.get("album") or {}
    return {"id": str(t["id"]), "title": t.get("title") or "", "artist": a.get("name") or "", "album": al.get("title") or "",
            "cover": al.get("cover_xl") or al.get("cover_big") or "", "duration": int(t.get("duration") or 0), "kind": "song",
            "artistId": str(a.get("id") or ""), "albumId": str(al.get("id") or "")}


async def _sp_find(c: httpx.AsyncClient, raw: dict[str, Any], cover: str) -> dict[str, Any]:
    t, a = core(raw["title"]) or norm(raw["title"]), norm(raw["artist"])
    hits: list[dict[str, Any]] = []
    try:
        r = await c.get("https://api.deezer.com/search", params={"q": f'{raw["artist"]} {t}', "limit": 8})
        hits = [h for h in (r.json().get("data") or []) if h.get("id") and h.get("title")]
    except Exception:
        pass
    names = [(h, core(h["title"]), norm((h.get("artist") or {}).get("name") or "")) for h in hits]
    hit = next((h for h, ht, ha in names if ht == t and ha == a), None) or next((h for h, ht, ha in names if ht == t and ha and (a in ha or ha in a)), None)
    if hit:
        return _dz_track(hit)
    return {"id": f"sp:{zlib.crc32((a + '|' + t).encode()):x}", "title": raw["title"], "artist": raw["artist"], "album": "", "cover": cover,
            "duration": raw["secs"], "kind": "song", "artistId": "", "albumId": ""}


@tunes_web.get("/spotify")
async def spotify(link: str = Query(..., min_length=10, max_length=600)):
    bad_link = "That isn't a Spotify playlist link. In Spotify tap Share, then Copy link."
    private = "Couldn't read that playlist. Check it is set to public in Spotify."
    async with httpx.AsyncClient(timeout=15, follow_redirects=True, headers={"User-Agent": _UA}) as c:
        ref = _SP_REF.search(link)
        if not ref:
            url = _SP_LINK.search(link)
            if not url:
                raise HTTPException(400, bad_link)
            try:
                r = await c.get(url.group(0))
                ref = _SP_REF.search(str(r.url)) or _SP_REF.search(r.text)
            except Exception:
                ref = None
            if not ref:
                raise HTTPException(400, bad_link)
        kind, sid = ref.group(1), ref.group(2)
        key = f"sp:{kind}:{sid}"
        hit = _get(key)
        if hit is not None:
            return hit
        try:
            r = await c.get(f"https://open.spotify.com/embed/{kind}/{sid}")
            ent = json.loads(_SP_DATA.search(r.text).group(1))["props"]["pageProps"]["state"]["data"]["entity"]
        except Exception:
            raise HTTPException(404, private)
        raws = []
        for t in ent.get("trackList") or []:
            title = (t.get("title") or "").strip()
            artist = (t.get("subtitle") or "").replace("\u00a0", " ").split(",")[0].strip()
            if title and artist:
                raws.append({"title": title, "artist": artist, "secs": int(t.get("duration") or 0) // 1000})
        if not raws:
            raise HTTPException(404, "No songs found. Check the playlist is set to public in Spotify.")
        covers = ((ent.get("coverArt") or {}).get("sources") or [])
        cover = covers[-1].get("url", "") if covers else ""
        tracks: list[dict[str, Any]] = []
        for i in range(0, len(raws), 10):
            if i:
                await asyncio.sleep(1.1)  # the catalogue allows 50 lookups every 5 seconds
            tracks += await asyncio.gather(*[_sp_find(c, x, cover) for x in raws[i:i + 10]])
    seen: set[str] = set()
    tracks = [t for t in tracks if not (t["id"] in seen or seen.add(t["id"]))]
    return _put(key, {"id": f"sp{sid}", "name": ent.get("name") or ent.get("title") or "Spotify playlist", "cover": cover, "tracks": tracks}, 600)


# ── Podcasts (Apple's public directory; episodes come from each show's own feed) ──
_ITUNES_NS = "{http://www.itunes.com/dtds/podcast-1.0.dtd}"


def _pod(o: dict[str, Any]) -> dict[str, Any]:
    return {"id": str(o.get("collectionId") or ""), "title": o.get("collectionName") or "", "author": o.get("artistName") or "",
            "cover": o.get("artworkUrl600") or o.get("artworkUrl100") or "", "feed": o.get("feedUrl") or ""}


async def _pod_lookup(c: httpx.AsyncClient, ids: list[str]) -> list[dict[str, Any]]:
    r = await c.get("https://itunes.apple.com/lookup", params={"id": ",".join(ids), "entity": "podcast"})
    by = {p["id"]: p for p in (_pod(o) for o in r.json().get("results") or []) if p["feed"]}
    return [by[i] for i in ids if i in by]


@tunes_web.get("/podcasts/top")
async def podcasts_top():
    hit = _get("pod:top")
    if hit is not None:
        return hit
    try:
        async with httpx.AsyncClient(timeout=15) as c:
            feed = (await c.get("https://itunes.apple.com/au/rss/toppodcasts/limit=40/json")).json().get("feed") or {}
            ids = [e["id"]["attributes"]["im:id"] for e in feed.get("entry") or []]
            shows = await _pod_lookup(c, ids) if ids else []
    except Exception:
        raise HTTPException(502, "Podcasts unavailable")
    return _put("pod:top", {"shows": shows}, 6 * 3600)


@tunes_web.get("/podcasts/search")
async def podcasts_search(q: str = Query(..., min_length=2, max_length=100)):
    key = f"pod:q:{norm(q)}"
    hit = _get(key)
    if hit is not None:
        return hit
    try:
        async with httpx.AsyncClient(timeout=12) as c:
            r = await c.get("https://itunes.apple.com/search", params={"media": "podcast", "limit": 30, "term": q})
        shows = [p for p in (_pod(o) for o in r.json().get("results") or []) if p["feed"]]
    except Exception:
        raise HTTPException(502, "Podcasts unavailable")
    return _put(key, {"shows": shows}, 3600)


def _secs(v: str) -> int:
    try:
        parts = [int(float(x)) for x in (v or "").strip().split(":")]
    except ValueError:
        return 0
    return sum(x * 60 ** i for i, x in enumerate(reversed(parts)))


@tunes_web.get("/podcasts/episodes")
async def podcasts_episodes(id: str = Query(..., pattern=r"^\d{1,15}$")):
    key = f"pod:e:{id}"
    hit = _get(key)
    if hit is not None:
        return hit
    from xml.etree import ElementTree as ET
    try:
        async with httpx.AsyncClient(timeout=20, follow_redirects=True, headers={"User-Agent": "ON NOW Tunes"}) as c:
            shows = await _pod_lookup(c, [id])
            if not shows:
                raise HTTPException(404, "Show not found")
            show = shows[0]
            xml = (await c.get(show["feed"])).content
        channel = ET.fromstring(xml).find("channel")
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(502, "Couldn't load that show")
    out: list[dict[str, Any]] = []
    for n, it in enumerate(channel.findall("item") if channel is not None else []):
        enc = it.find("enclosure")
        url = (enc.get("url") if enc is not None else "") or ""
        if url.startswith("http://"):
            url = "https://" + url[7:]
        title = (it.findtext("title") or "").strip()
        if not url.startswith("https://") or not title:
            continue
        img = it.find(f"{_ITUNES_NS}image")
        out.append({"id": f"ep:{id}:{zlib.crc32(url.encode()):x}", "title": title, "artist": show["title"], "album": (it.findtext("pubDate") or "")[5:16].strip(),
                    "cover": (img.get("href") if img is not None else "") or show["cover"], "duration": _secs(it.findtext(f"{_ITUNES_NS}duration") or ""), "kind": "episode", "url": url})
        if len(out) >= 100:
            break
    return _put(key, {"show": show, "episodes": out}, 1800)


def make_guard(get_account):
    """Vesper login required."""
    async def guard(request: Request):
        await get_account(authorization=request.headers.get("authorization"))
    return guard
