"""
"ON NOW TV Direct" — match a Vesper movie against the Xtream VOD
catalogue the same login already pays for, and hand back a direct
`/movie/USER/PASS/ID.ext` link so autoplay uses it first.

  GET /api/vod/match?imdb_id=tt…[&title=&year=]      (Bearer optional)

Catalogue (18k titles, ~23 MB) is pulled from the managed provider
every 6 h, indexed by normalised title, kept in memory and mirrored
to Mongo (`xtream_vod_index`) so a restart doesn't cost a refetch.
"""
from __future__ import annotations

import asyncio
import logging
import os
import re
import time
import unicodedata
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import httpx
import jwt
from fastapi import APIRouter, Header, Query

import instant_bundle as _ib
from auth_router import JWT_ALG, _jwt_secret

log = logging.getLogger("vod_match")
router = APIRouter(prefix="/api/vod", tags=["vod"])

CATALOG_TTL = 6 * 3600
_db = None
_tmdb_get = None
_index: Dict[str, List[Dict[str, Any]]] = {}
_fetched_at: float = 0.0
_lock = asyncio.Lock()
_refreshing = False


def configure_vod(db, tmdb_get) -> None:
    global _db, _tmdb_get
    _db = db
    _tmdb_get = tmdb_get


# ---------------------------------------------------------------------------
# Title normalisation
# ---------------------------------------------------------------------------
_YEAR_RE = re.compile(r"\s*[\(\[]\s*(19|20)\d{2}\s*[\)\]]\s*$")
_ROMAN = {"ii": "2", "iii": "3", "iv": "4", "v": "5", "vi": "6", "vii": "7", "viii": "8", "ix": "9"}


def _norm(title: str) -> str:
    t = unicodedata.normalize("NFKD", title or "").encode("ascii", "ignore").decode()
    t = t.lower().replace("&", " and ")
    t = re.sub(r"[''`]", "", t)
    t = re.sub(r"[^a-z0-9]+", " ", t).strip()
    words = [(_ROMAN.get(w, w)) for w in t.split()]
    if words and words[0] in ("the", "a", "an"):
        words = words[1:]
    return " ".join(words)


def _split_name(name: str):
    title, year = (name or "").strip(), None
    while (m := _YEAR_RE.search(title)):
        year = year or int(re.search(r"(19|20)\d{2}", m.group(0)).group(0))
        title = title[: m.start()].strip()
    return title, year


# ---------------------------------------------------------------------------
# Catalogue refresh
# ---------------------------------------------------------------------------
def _provider() -> Dict[str, Any]:
    return _ib._provider_from_env()


async def _fetch_catalog() -> Dict[str, List[Dict[str, Any]]]:
    p = _provider()
    base = _ib._base_url(p)
    async with httpx.AsyncClient(timeout=90.0, verify=False, headers={"User-Agent": "ONNowTV/1.0"}) as c:
        r = await c.get(
            f"{base}/player_api.php",
            params={"username": p["username"], "password": p["password"], "action": "get_vod_streams"},
        )
        r.raise_for_status()
        rows = r.json()
    if not isinstance(rows, list):
        raise RuntimeError("get_vod_streams did not return a list")
    idx: Dict[str, List[Dict[str, Any]]] = {}
    seen: set = set()
    for row in rows:
        sid = str(row.get("stream_id") or "")
        if not sid or sid in seen:
            continue
        seen.add(sid)
        title, year = _split_name(row.get("name") or "")
        key = _norm(title)
        if not key:
            continue
        try:
            rating = float(row.get("rating") or 0)
        except (TypeError, ValueError):
            rating = 0.0
        idx.setdefault(key, []).append({
            "stream_id": sid,
            "name": row.get("name") or title,
            "title": title,
            "year": year,
            "ext": (row.get("container_extension") or "mkv").strip(".") or "mkv",
            "rating": rating,
            "added": int(row.get("added") or 0),
            "run_secs": int(row.get("episode_run_time") or 0),
        })
    return idx


async def _refresh(force: bool = False) -> None:
    global _index, _fetched_at, _refreshing
    if _refreshing:
        return
    _refreshing = True
    try:
        idx = await _fetch_catalog()
        _index = idx
        _fetched_at = time.time()
        if _db is not None:
            await _db.xtream_vod_index.update_one(
                {"_id": "managed_v2"},
                {"$set": {"index": idx, "fetched_at": _fetched_at, "titles": len(idx)}},
                upsert=True,
            )
        log.info("VOD catalogue refreshed: %d titles", len(idx))
    except Exception as e:  # noqa: BLE001
        log.warning("VOD catalogue refresh failed: %s", e)
    finally:
        _refreshing = False


async def _ensure_catalog() -> None:
    global _index, _fetched_at
    if _index and time.time() - _fetched_at < CATALOG_TTL:
        return
    async with _lock:
        if not _index and _db is not None:
            doc = await _db.xtream_vod_index.find_one({"_id": "managed_v2"})
            if doc and doc.get("index"):
                _index = doc["index"]
                _fetched_at = float(doc.get("fetched_at") or 0)
        if not _index:
            await _refresh()
        elif time.time() - _fetched_at >= CATALOG_TTL:
            asyncio.create_task(_refresh())


# ---------------------------------------------------------------------------
# Title lookup (IMDb → TMDB find, cached 7 d in memory)
# ---------------------------------------------------------------------------
_find_cache: Dict[str, Any] = {}
_tmdb_ids: Dict[str, tuple] = {}
_alt_cache: Dict[str, List[str]] = {}


async def _other_names(imdb_id: str) -> List[str]:
    """Names the same title goes by elsewhere ("Sorcerer's Stone" / "Philosopher's Stone"); asked for only when the usual name finds nothing."""
    if imdb_id in _alt_cache:
        return _alt_cache[imdb_id]
    kind, tmdb_id = _tmdb_ids.get(imdb_id) or (None, None)
    if not tmdb_id or _tmdb_get is None:
        return []
    try:
        data = await _tmdb_get(f"/{kind}/{tmdb_id}/alternative_titles")
    except Exception:  # noqa: BLE001
        return []
    rows = data.get("titles") or data.get("results") or []
    names = [r.get("title") for r in rows if r.get("title") and r.get("iso_3166_1") in ("US", "GB", "AU", "CA", "NZ", "IE")]
    if len(_alt_cache) > 2000:
        _alt_cache.clear()
    _alt_cache[imdb_id] = names[:12]
    return _alt_cache[imdb_id]


async def _saved_names(imdb_id: str) -> Optional[Dict[str, Any]]:
    """Title names already looked up once are kept in the database, so a slow or failing TMDB never costs Direct twice."""
    if _db is None:
        return None
    try:
        return await _db.vod_title_names.find_one({"_id": imdb_id})
    except Exception:  # noqa: BLE001
        return None


async def _save_names(imdb_id: str, kind: str, titles: List[str], year: Optional[int], tmdb: Any) -> None:
    if _db is None or not titles:
        return
    try:
        await _db.vod_title_names.update_one({"_id": imdb_id}, {"$set": {"kind": kind, "titles": titles, "year": year, "tmdb": tmdb}}, upsert=True)
    except Exception:  # noqa: BLE001
        pass


async def _titles_for(imdb_id: str, title: str, year: Optional[int]):
    titles = [t for t in [title] if t]
    if imdb_id and _tmdb_get is not None:
        hit = _find_cache.get(imdb_id)
        if hit is None:
            row = await _saved_names(imdb_id)
            if row and row.get("titles"):
                hit = _find_cache[imdb_id] = {"at": time.time(), "titles": row["titles"], "year": row.get("year"), "tmdb": row.get("tmdb")}
                _tmdb_ids[imdb_id] = ("movie", row.get("tmdb"))
        if hit is None or time.time() - hit["at"] > 7 * 86400:
            try:
                data = await asyncio.wait_for(_tmdb_get(f"/find/{imdb_id}", {"external_source": "imdb_id"}), 4.0)
                mv = (data.get("movie_results") or [None])[0] or {}
                names = [t for t in [mv.get("title"), mv.get("original_title")] if t]
                hit = {
                    "at": time.time() if names else time.time() - 7 * 86400 + 600,
                    "titles": names, "tmdb": mv.get("id"),
                    "year": int(mv["release_date"][:4]) if mv.get("release_date") else None,
                }
                await _save_names(imdb_id, "movie", names, hit["year"], hit["tmdb"])
            except Exception:  # noqa: BLE001
                hit = {"at": 0, "titles": [], "year": None, "failed": True}   # look-up failed: ask again next time
            _find_cache[imdb_id] = hit
            _tmdb_ids[imdb_id] = ("movie", hit.get("tmdb"))
        titles = hit["titles"] + [t for t in titles if t not in hit["titles"]]
        year = year or hit["year"]
        if hit.get("failed") and not titles:
            return None, year
    return titles, year


def _account_from_bearer(authorization: Optional[str]) -> Optional[str]:
    if not authorization or not authorization.lower().startswith("bearer "):
        return None
    try:
        payload = jwt.decode(authorization.split(" ", 1)[1].strip(), _jwt_secret(), algorithms=[JWT_ALG])
        return payload.get("sub") or None
    except Exception:  # noqa: BLE001
        return None


def _fmt_run(secs: int) -> str:
    if not secs:
        return ""
    h, m = divmod(secs // 60, 60)
    return f"{h}h {m:02d}m" if h else f"{m}m"


# ---------------------------------------------------------------------------
# Per-line catalogues.  Each ON NOW TV line has its own package, and the same
# film has a DIFFERENT stream id on each one — so a direct link only works
# when its id comes from the catalogue of the line that will play it.
# ---------------------------------------------------------------------------
MAX_LINES = 6
_lines: Dict[str, Dict[str, Any]] = {}    # line username -> {"movies": (at, idx), "series": (at, idx), "info": {...}}
_line_tasks: Dict[tuple, asyncio.Task] = {}
_tv_find: Dict[str, tuple] = {}


async def _line_api(line, timeout: float = 90.0, **params) -> Any:
    async with httpx.AsyncClient(timeout=timeout, verify=False, headers={"User-Agent": "ONNowTV/1.0"}) as c:
        r = await c.get(f"{_ib._base_url(_provider())}/player_api.php", params={"username": line[0], "password": line[1], **params})
        r.raise_for_status()
        return r.json()


def _row_year(row: Dict[str, Any], fallback: Optional[int]) -> Optional[int]:
    y = str(row.get("year") or row.get("releaseDate") or row.get("release_date") or "")[:4]
    return int(y) if y.isdigit() else fallback


async def _load_line(line, kind: str) -> None:
    try:
        rows = await _line_api(line, action="get_vod_streams" if kind == "movies" else "get_series")
    except Exception as e:  # noqa: BLE001
        log.warning("line %s catalogue failed: %s", kind, type(e).__name__)
        return
    idx: Dict[str, List[tuple]] = {}
    for row in rows if isinstance(rows, list) else []:
        name = row.get("name") or ""
        title, year = _split_name(name)
        if kind == "movies":
            sid = str(row.get("stream_id") or "")
            try:
                rating = float(row.get("rating") or 0)
            except (TypeError, ValueError):
                rating = 0.0
            entry = (sid, year, (row.get("container_extension") or "mkv").strip(".") or "mkv", name, rating, int(row.get("added") or 0))
        else:
            sid = str(row.get("series_id") or "")
            title = re.sub(r"\s*[\(\[][A-Za-z]{2,3}[\)\]]\s*$", "", title)
            entry = (sid, _row_year(row, year), name)
        key = _norm(title)
        if sid and key:
            idx.setdefault(key, []).append(entry)
    if not idx:
        return
    while len(_lines) >= MAX_LINES and line[0] not in _lines:
        _lines.pop(next(iter(_lines)))
    _lines.setdefault(line[0], {"info": {}})[kind] = (time.time(), idx)
    log.info("line %s catalogue loaded: %d titles", kind, len(idx))


async def _line_index(line, kind: str, wait: float = 6.5) -> Optional[Dict[str, List[tuple]]]:
    hit = (_lines.get(line[0]) or {}).get(kind)
    if hit and time.time() - hit[0] < CATALOG_TTL:
        return hit[1]
    key = (line[0], kind)
    task = _line_tasks.get(key)
    if task is None or task.done():
        task = _line_tasks[key] = asyncio.create_task(_load_line(line, kind))
    if hit:
        return hit[1]
    try:
        await asyncio.wait_for(asyncio.shield(task), wait)
    except Exception:  # noqa: BLE001
        return None
    return ((_lines.get(line[0]) or {}).get(kind) or (0, None))[1]


async def _tv_titles(imdb_id: str):
    hit = _tv_find.get(imdb_id)
    if hit and time.time() - hit[0] < 7 * 86400:
        return hit[1], hit[2]
    if hit is None:
        row = await _saved_names(imdb_id)
        if row and row.get("titles"):
            _tv_find[imdb_id] = (time.time(), row["titles"], row.get("year"))
            _tmdb_ids[imdb_id] = ("tv", row.get("tmdb"))
            return row["titles"], row.get("year")
    titles, year = [], None
    tv: Dict[str, Any] = {}
    if _tmdb_get is not None:
        try:
            data = await asyncio.wait_for(_tmdb_get(f"/find/{imdb_id}", {"external_source": "imdb_id"}), 4.0)
            tv = (data.get("tv_results") or [None])[0] or {}
            titles = [t for t in [tv.get("name"), tv.get("original_name")] if t]
            year = int(tv["first_air_date"][:4]) if tv.get("first_air_date") else None
        except Exception:  # noqa: BLE001
            return None, None   # look-up failed: not remembered, ask again next time
    _tv_find[imdb_id] = (time.time() if titles else time.time() - 7 * 86400 + 600, titles, year)
    _tmdb_ids[imdb_id] = ("tv", tv.get("id"))
    await _save_names(imdb_id, "tv", titles, year, tv.get("id"))
    return titles, year


async def _own_line(authorization: Optional[str]):
    acct_id = _account_from_bearer(authorization)
    row = None
    if acct_id and _db is not None:
        row = await _db.vesper_accounts.find_one({"id": acct_id}, {"_id": 0, "xtream_username": 1, "xtream_password": 1})
    user, pwd = ((row or {}).get("xtream_username") or "").strip(), ((row or {}).get("xtream_password") or "").strip()
    return (user, pwd) if user and pwd else None


def _direct_stream(i: int, url: str, detail: str) -> Dict[str, Any]:
    label = "ON NOW TV Direct" if i == 0 else f"ON NOW TV Direct · Alt {i + 1}"
    meta = ("Recommended · " if i == 0 else "") + "Direct from your ON NOW TV subscription"
    return {
        "name": label, "title": f"{label}\n{meta}\n{detail}", "url": url,
        "_onnow_direct": True, "_addon_id": "onnowtv-direct", "_addon_name": "ON NOW TV Direct", "_addon_source": "ON NOW TV",
        "_recommended": i == 0, "_quality_label": "HD", "_is_english": True, "_english_strict": True,
        "behaviorHints": {"notWebReady": False},
    }


_info_gate = asyncio.Lock()
_info_next = 0.0


async def _series_info(line, series_id: str) -> Optional[Dict[str, Any]]:
    """One show's episode list. The provider answers "429 Too Many Requests" to bursts, so these are spaced out
    and a refusal is waited out (up to ~9 s) instead of silently dropping ON NOW Direct for that play."""
    global _info_next
    for wait in (0.0, 1.5, 3.0, 4.5):
        if wait:
            await asyncio.sleep(wait)
        async with _info_gate:
            gap = _info_next - time.time()
            if gap > 0:
                await asyncio.sleep(gap)
            _info_next = time.time() + 0.25
            try:
                return await _line_api(line, timeout=10.0, action="get_series_info", series_id=series_id) or {}
            except httpx.HTTPStatusError as e:
                log.warning("series info %s refused: HTTP %s", series_id, e.response.status_code)
                if e.response.status_code not in (429, 500, 502, 503, 504):
                    return None
            except Exception as e:  # noqa: BLE001
                log.warning("series info %s failed: %s", series_id, type(e).__name__)
    return None


def _wordy_suffix(a: str, b: str) -> bool:
    """One title is the tail of the other ("Christmas Vacation" / "National Lampoon's Christmas Vacation")."""
    short, long = (a, b) if len(a) <= len(b) else (b, a)
    return short != long and len(short.split()) >= 2 and long.endswith(" " + short)


def _candidates(idx: Dict[str, List[tuple]], titles: List[str], year: Optional[int], series: bool) -> List[tuple]:
    keys = [k for k in dict.fromkeys(_norm(t) for t in titles) if k]
    named = [e for k in keys for e in idx.get(k, [])]
    out = [e for e in named if not (year and e[1] and abs(e[1] - year) > 1)]
    if not out and series and year:
        # Shows are often dated by a different season or premiere; a remake is never this close.
        out = [e for e in named if e[1] and abs(e[1] - year) <= 3]
    if not out and year:
        # Same year, and one name is the tail of the other.
        out = [e for k2, rows in idx.items() if any(_wordy_suffix(k, k2) for k in keys) for e in rows if e[1] == year]
    seen: set = set()
    return [e for e in out if not (e[0] in seen or seen.add(e[0]))]


@router.get("/match-episode")
async def vod_match_episode(
    id: str = Query(default=""),
    title: str = Query(default=""),
    year: Optional[int] = Query(default=None),
    authorization: Optional[str] = Header(default=None),
) -> Dict[str, Any]:
    """ON NOW TV Direct for one episode: id = tt…:season:episode."""
    parts = id.strip().split(":")
    if len(parts) < 3 or not parts[0].startswith("tt") or not (parts[1].isdigit() and parts[2].isdigit()):
        return {"streams": []}
    line = await _own_line(authorization)
    if not line:
        return {"streams": [], "reason": "no_own_line"}
    season, episode = str(int(parts[1])), int(parts[2])
    idx = await _line_index(line, "series")
    if idx is None:
        return {"streams": [], "reason": "warming"}
    titles, found_year = await _tv_titles(parts[0])
    if not titles and title.strip():
        titles = [title.strip()]   # the app's own name for the show, when the look-up is down
    year = found_year or year
    if titles is None:
        return {"streams": [], "reason": "retry"}
    cands = _candidates(idx, titles, year, series=True)
    if not cands:
        cands = _candidates(idx, await _other_names(parts[0]), year, series=True)
    cands.sort(key=lambda e: 0 if (year and e[1] == year) else 1)
    base = _ib._base_url(_provider())
    infos = _lines[line[0]].setdefault("info", {})
    out: List[Dict[str, Any]] = []
    failed = False
    for series_id, _y, name in cands[:3]:
        cached = infos.get(series_id)
        if cached and time.time() - cached[0] < 6 * 3600:
            eps_by_season = cached[1]
        else:
            info = await _series_info(line, series_id)
            if info is None:
                failed = True
                continue
            eps_by_season = info.get("episodes") or {}
            if isinstance(eps_by_season, list):
                eps_by_season = {str(i): v for i, v in enumerate(eps_by_season)}
            if len(infos) > 300:
                infos.pop(next(iter(infos)))
            infos[series_id] = (time.time(), eps_by_season)
        for ep in eps_by_season.get(season) or []:
            try:
                num = int(ep.get("episode_num") or 0)
            except (TypeError, ValueError):
                continue
            if num == episode and ep.get("id"):
                ext = (ep.get("container_extension") or "mkv").strip(".") or "mkv"
                out.append(_direct_stream(len(out), f"{base}/series/{line[0]}/{line[1]}/{ep.get('id')}.{ext}",
                                          f"{name} S{int(season):02d}E{episode:02d} · {ext.upper()}"))
                break
    if not out and failed:
        return {"streams": [], "reason": "retry"}
    return {"streams": out}


# ---------------------------------------------------------------------------
# Endpoint
# ---------------------------------------------------------------------------
@router.get("/match")
async def vod_match(
    imdb_id: str = Query(default=""),
    title: str = Query(default=""),
    year: Optional[int] = Query(default=None),
    authorization: Optional[str] = Header(default=None),
) -> Dict[str, Any]:
    titles, year = await _titles_for(imdb_id.strip(), title.strip(), year)
    if titles is None:
        return {"matches": [], "streams": [], "reason": "retry"}
    if not titles:
        return {"matches": [], "streams": []}
    # 2026-10-20 — operator spec: Direct is offered ONLY to accounts with
    # their own ON NOW TV line (the managed line allows 1 connection).
    line = await _own_line(authorization)
    if not line:
        return {"matches": [], "streams": [], "reason": "no_own_line"}
    idx = await _line_index(line, "movies")
    if idx is None:
        return {"matches": [], "streams": [], "reason": "warming"}

    cands = _candidates(idx, titles, year, series=False)
    if not cands and imdb_id.strip():
        cands = _candidates(idx, await _other_names(imdb_id.strip()), year, series=False)
    if not cands:
        return {"matches": [], "streams": []}
    cands.sort(key=lambda e: (0 if (year and e[1] == year) else 1, -e[4], -e[5]))
    cands = cands[:3]
    base = _ib._base_url(_provider())
    streams = [
        _direct_stream(i, f"{base}/movie/{line[0]}/{line[1]}/{sid}.{ext}",
                       f"{name} · HD · {ext.upper()}" + (f" · ★ {rating:.1f}" if rating else ""))
        for i, (sid, _y, ext, name, rating, _added) in enumerate(cands)
    ]
    return {
        "matches": [{"stream_id": e[0], "name": e[3], "year": e[1]} for e in cands],
        "streams": streams,
    }


@router.get("/status")
async def vod_status() -> Dict[str, Any]:
    return {
        "titles": len(_index),
        "fetched_at": datetime.fromtimestamp(_fetched_at, tz=timezone.utc).isoformat() if _fetched_at else None,
        "ttl_secs": CATALOG_TTL,
        "provider_host": os.environ.get("LIVETV_HOST", ""),
    }
