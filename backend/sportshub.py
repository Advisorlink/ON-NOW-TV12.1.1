"""Sports Hub — ESPN public JSON normalised for the ON NOW TV Live TV app.

    GET /api/sportshub/leagues                 → sports → leagues
    GET /api/sportshub/scoreboard?league=eng.1&sport=soccer[&date=YYYYMMDD]
    GET /api/sportshub/live                    → every live/upcoming-today game across all leagues (+ venue lat/lon)
    GET /api/sportshub/game?sport=&league=&id= → header, situation, linescore, plays (with field coords), win prob, players
    GET /api/sportshub/standings?sport=&league=
"""
from __future__ import annotations

import asyncio
import logging
import re
import time
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
from typing import Any, Dict, List, Optional, Tuple

import httpx
from fastapi import APIRouter, HTTPException, Query

from espn import ESPN_LEAGUES

log = logging.getLogger("sportshub")
import espn_fetch
router = APIRouter(prefix="/api/sportshub")
from sports_official_sources import router as official_sources_router
router.include_router(official_sources_router)
from sports_catchup import router as catchup_router
router.include_router(catchup_router)
from sports_highlights import router as highlights_router
router.include_router(highlights_router)

ESPN = "https://site.api.espn.com/apis/site/v2/sports"
ESPN_V2 = "https://site.api.espn.com/apis/v2/sports"

# Extra leagues on top of espn.py's list → 13 sports / 67 leagues.
EXTRA_LEAGUES: List[Dict[str, Any]] = [
    {"sport": "soccer", "league": "aus.1", "name": "A-League Men", "label": "Soccer", "tier": 2},
    {"sport": "soccer", "league": "sco.1", "name": "Scottish Premiership", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "bel.1", "name": "Belgian Pro League", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "arg.1", "name": "Liga Profesional", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "bra.1", "name": "Brasileirão", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "jpn.1", "name": "J1 League", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "fifa.world", "name": "FIFA World Cup", "label": "Soccer", "tier": 1},
    {"sport": "soccer", "league": "uefa.euro", "name": "UEFA Euro", "label": "Soccer", "tier": 1},
    {"sport": "soccer", "league": "conmebol.libertadores", "name": "Copa Libertadores", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "usa.nwsl", "name": "NWSL", "label": "Soccer", "tier": 3},
    {"sport": "soccer", "league": "eng.w.1", "name": "Women's Super League", "label": "Soccer", "tier": 3},
    {"sport": "basketball", "league": "wnba", "name": "WNBA", "label": "Basketball", "tier": 2},
    {"sport": "basketball", "league": "mens-college-basketball", "name": "NCAA Men's Basketball", "label": "Basketball", "tier": 2},
    {"sport": "basketball", "league": "womens-college-basketball", "name": "NCAA Women's Basketball", "label": "Basketball", "tier": 3},
    {"sport": "basketball", "league": "nbl", "name": "NBL (Australia)", "label": "Basketball", "tier": 3},
    {"sport": "football", "league": "college-football", "name": "NCAA Football", "label": "American Football", "tier": 2},
    {"sport": "baseball", "league": "college-baseball", "name": "NCAA Baseball", "label": "Baseball", "tier": 3},
    {"sport": "hockey", "league": "mens-college-hockey", "name": "NCAA Hockey", "label": "Ice Hockey", "tier": 3},
    {"sport": "cricket", "league": "8039", "name": "Indian Premier League", "label": "Cricket", "tier": 1},
    {"sport": "cricket", "league": "8048", "name": "Big Bash League", "label": "Cricket", "tier": 2},
    {"sport": "cricket", "league": "8676", "name": "The Hundred", "label": "Cricket", "tier": 3},
    {"sport": "cricket", "league": "19430", "name": "ICC Test Championship", "label": "Cricket", "tier": 2},
    {"sport": "rugby-league", "league": "3", "name": "NRL", "label": "Rugby League", "tier": 1},
    {"sport": "rugby-league", "league": "1", "name": "Super League", "label": "Rugby League", "tier": 2},
    {"sport": "rugby-league", "league": "4", "name": "State of Origin", "label": "Rugby League", "tier": 1},
    {"sport": "lacrosse", "league": "pll", "name": "Premier Lacrosse League", "label": "Lacrosse", "tier": 3},
    {"sport": "volleyball", "league": "mens-college-volleyball", "name": "NCAA Volleyball", "label": "Volleyball", "tier": 3},
]


def _all_leagues() -> List[Dict[str, Any]]:
    seen = set()
    out = []
    for l in list(ESPN_LEAGUES) + EXTRA_LEAGUES:
        k = (l["sport"], l["league"])
        if k in seen:
            continue
        seen.add(k)
        out.append(l)
    return out


LEAGUES = _all_leagues()
LEAGUE_BY_KEY = {(l["sport"], l["league"]): l for l in LEAGUES}

# Venue city → (lat, lon) for the live world map (ESPN rarely ships coords).
CITIES: Dict[str, Tuple[float, float]] = {
    "london": (51.51, -0.13), "manchester": (53.48, -2.24), "liverpool": (53.41, -2.98), "birmingham": (52.49, -1.89),
    "newcastle": (54.98, -1.61), "leeds": (53.80, -1.55), "glasgow": (55.86, -4.25), "madrid": (40.42, -3.70),
    "barcelona": (41.39, 2.17), "sevilla": (37.39, -5.98), "seville": (37.39, -5.98), "valencia": (39.47, -0.38),
    "bilbao": (43.26, -2.93), "milan": (45.46, 9.19), "milano": (45.46, 9.19), "rome": (41.90, 12.50), "roma": (41.90, 12.50),
    "turin": (45.07, 7.69), "torino": (45.07, 7.69), "naples": (40.85, 14.27), "napoli": (40.85, 14.27), "munich": (48.14, 11.58),
    "münchen": (48.14, 11.58), "dortmund": (51.51, 7.47), "berlin": (52.52, 13.41), "leipzig": (51.34, 12.37),
    "paris": (48.86, 2.35), "marseille": (43.30, 5.37), "lyon": (45.76, 4.84), "amsterdam": (52.37, 4.90),
    "lisbon": (38.72, -9.14), "lisboa": (38.72, -9.14), "porto": (41.15, -8.61), "istanbul": (41.01, 28.98),
    "riyadh": (24.71, 46.68), "jeddah": (21.49, 39.19), "doha": (25.29, 51.53), "dubai": (25.20, 55.27),
    "mexico city": (19.43, -99.13), "guadalajara": (20.66, -103.35), "monterrey": (25.69, -100.32),
    "buenos aires": (-34.60, -58.38), "rio de janeiro": (-22.91, -43.17), "são paulo": (-23.55, -46.63), "sao paulo": (-23.55, -46.63),
    "tokyo": (35.68, 139.69), "mumbai": (19.08, 72.88), "delhi": (28.61, 77.21), "new delhi": (28.61, 77.21), "kolkata": (22.57, 88.36),
    "chennai": (13.08, 80.27), "bengaluru": (12.97, 77.59), "bangalore": (12.97, 77.59), "hyderabad": (17.39, 78.49), "ahmedabad": (23.02, 72.57),
    "sydney": (-33.87, 151.21), "melbourne": (-37.81, 144.96), "brisbane": (-27.47, 153.03), "perth": (-31.95, 115.86),
    "adelaide": (-34.93, 138.60), "canberra": (-35.28, 149.13), "gold coast": (-28.02, 153.40), "newcastle, australia": (-32.93, 151.78),
    "townsville": (-19.26, 146.82), "auckland": (-36.85, 174.76), "wellington": (-41.29, 174.78), "christchurch": (-43.53, 172.64),
    "new york": (40.71, -74.01), "bronx": (40.84, -73.87), "brooklyn": (40.68, -73.94), "queens": (40.73, -73.79), "flushing": (40.76, -73.83),
    "boston": (42.36, -71.06), "foxborough": (42.09, -71.26), "philadelphia": (39.95, -75.17), "pittsburgh": (40.44, -80.00),
    "baltimore": (39.29, -76.61), "washington": (38.91, -77.04), "landover": (38.93, -76.86), "charlotte": (35.23, -80.84),
    "atlanta": (33.75, -84.39), "miami": (25.76, -80.19), "miami gardens": (25.94, -80.24), "tampa": (27.95, -82.46), "orlando": (28.54, -81.38),
    "jacksonville": (30.33, -81.66), "nashville": (36.16, -86.78), "memphis": (35.15, -90.05), "new orleans": (29.95, -90.07),
    "houston": (29.76, -95.37), "dallas": (32.78, -96.80), "arlington": (32.74, -97.11), "san antonio": (29.42, -98.49), "austin": (30.27, -97.74),
    "oklahoma city": (35.47, -97.52), "kansas city": (39.10, -94.58), "st. louis": (38.63, -90.20), "chicago": (41.88, -87.63),
    "milwaukee": (43.04, -87.91), "green bay": (44.51, -88.02), "minneapolis": (44.98, -93.27), "detroit": (42.33, -83.05),
    "cleveland": (41.50, -81.69), "cincinnati": (39.10, -84.51), "columbus": (39.96, -83.00), "indianapolis": (39.77, -86.16),
    "denver": (39.74, -104.99), "salt lake city": (40.76, -111.89), "phoenix": (33.45, -112.07), "glendale": (33.54, -112.19),
    "las vegas": (36.17, -115.14), "paradise": (36.10, -115.15), "los angeles": (34.05, -118.24), "inglewood": (33.96, -118.35),
    "anaheim": (33.84, -117.91), "san diego": (32.72, -117.16), "san francisco": (37.77, -122.42), "santa clara": (37.35, -121.95),
    "oakland": (37.80, -122.27), "sacramento": (38.58, -121.49), "san jose": (37.34, -121.89), "seattle": (47.61, -122.33),
    "portland": (45.52, -122.68), "toronto": (43.65, -79.38), "montreal": (45.50, -73.57), "vancouver": (49.28, -123.12),
    "calgary": (51.04, -114.07), "edmonton": (53.55, -113.49), "ottawa": (45.42, -75.70), "winnipeg": (49.90, -97.14),
    "buffalo": (42.89, -78.88), "orchard park": (42.77, -78.74), "raleigh": (35.78, -78.64), "sunrise": (26.16, -80.26),
    "east rutherford": (40.81, -74.07), "cardiff": (51.48, -3.18), "dublin": (53.35, -6.26), "edinburgh": (55.95, -3.19),
    "johannesburg": (-26.20, 28.05), "cape town": (-33.92, 18.42), "karachi": (24.86, 67.01), "lahore": (31.55, 74.34),
    "colombo": (6.93, 79.85), "dhaka": (23.81, 90.41), "abu dhabi": (24.45, 54.38), "monte carlo": (43.74, 7.43), "monaco": (43.74, 7.43),
    "silverstone": (52.07, -1.02), "spa": (50.49, 5.86), "suzuka": (34.84, 136.54), "singapore": (1.35, 103.82), "sakhir": (26.03, 50.51),
    "melbourne park": (-37.82, 144.98), "wimbledon": (51.43, -0.21), "augusta": (33.47, -82.01),
}


def _geo(venue: Dict[str, Any]) -> Optional[Dict[str, float]]:
    addr = (venue or {}).get("address") or {}
    for key in (f"{addr.get('city', '')}, {addr.get('country', '')}".lower(), (addr.get("city") or "").lower()):
        if key in CITIES:
            lat, lon = CITIES[key]
            return {"lat": lat, "lon": lon}
    return None


_cache: Dict[str, Tuple[float, Any]] = {}


def _cget(key: str, ttl: float):
    v = _cache.get(key)
    if v and time.time() - v[0] < ttl:
        return v[1]
    return None


def _cput(key: str, data: Any):
    _cache[key] = (time.time(), data)
    if len(_cache) > 600:
        for k in sorted(_cache, key=lambda k: _cache[k][0])[:200]:
            _cache.pop(k, None)


_inflight: Dict[str, asyncio.Future] = {}
_looked: set = set()
_saved_at: Dict[str, float] = {}
_store = None
STALE_OK = 36 * 3600


def _coll():
    global _store
    if _store is None:
        import os
        from motor.motor_asyncio import AsyncIOMotorClient
        _store = AsyncIOMotorClient(os.environ["MONGO_URL"])[os.environ["DB_NAME"]]["sportshub_cache"]
    return _store


async def _remember(key: str, data: Any):
    """Keep the last good answer on this server so a restart or a refusal doesn't blank the hub."""
    if time.time() - _saved_at.get(key, 0) < 300:
        return
    _saved_at[key] = time.time()
    try:
        await _coll().update_one({"key": key}, {"$set": {"data": data, "at": time.time()}}, upsert=True)
    except Exception as e:  # noqa: BLE001
        log.warning("sports cache save failed: %s", type(e).__name__)


async def _recall(key: str):
    v = _cache.get(key)
    if v and time.time() - v[0] < STALE_OK:
        return v[1]
    try:
        doc = await _coll().find_one({"key": key}, {"_id": 0, "data": 1, "at": 1})
    except Exception:  # noqa: BLE001
        return None
    if doc and time.time() - doc["at"] < STALE_OK:
        _cache[key] = (doc["at"], doc["data"])
        return doc["data"]
    return None


async def _get(url: str, params: Optional[Dict[str, Any]] = None, ttl: Any = 20) -> Dict[str, Any]:
    """ttl is seconds, or a function of the last answer (so quiet leagues are asked for far less often)."""
    key = url + "?" + "&".join(f"{k}={v}" for k, v in sorted((params or {}).items()))
    v = _cache.get(key)
    if v is None and key not in _looked:
        # First ask since this server started: pick up what it had saved before the restart.
        _looked.add(key)
        await _recall(key)
        v = _cache.get(key)
    if v and time.time() - v[0] < (ttl(v[1]) if callable(ttl) else ttl):
        return v[1]
    running = _inflight.get(key)
    if running is None:
        running = _inflight[key] = asyncio.ensure_future(_refresh(key, url, params))
        running.add_done_callback(lambda _f: _inflight.pop(key, None))
    return await asyncio.shield(running)


async def _refresh(key: str, url: str, params: Optional[Dict[str, Any]]) -> Dict[str, Any]:
    try:
        data = await espn_fetch.fetch_json(url, params)
    except Exception as e:  # noqa: BLE001
        if isinstance(e, espn_fetch.Refused) and e.status in (400, 404):
            raise
        old = await _recall(key)
        if old is None:
            raise
        return old
    _cput(key, data)
    await _remember(key, data)
    return data


def _board_ttl(data: Dict[str, Any]) -> float:
    """Ask again in 20 s while a game is on, a minute when one is about to start, otherwise every 10 minutes."""
    now = time.time() * 1000
    soon = False
    for ev in data.get("events") or []:
        state = ((ev.get("status") or {}).get("type") or {}).get("state")
        if state == "in":
            return 20
        if state == "pre" and -3600_000 <= _ms(ev.get("date") or "") - now <= 1800_000:
            soon = True
    if soon:
        return 60
    waiting = any(((ev.get("status") or {}).get("type") or {}).get("state") == "pre" for ev in data.get("events") or [])
    return 600 if waiting else 3600


def _ms(iso: str) -> int:
    try:
        return int(datetime.fromisoformat(iso.replace("Z", "+00:00")).timestamp() * 1000)
    except Exception:
        return 0


def _team(c: Dict[str, Any]) -> Dict[str, Any]:
    t = c.get("team") or c.get("athlete") or {}
    recs = c.get("records") or []
    return {
        "id": str(t.get("id") or c.get("id") or ""),
        "name": t.get("displayName") or t.get("name") or t.get("shortDisplayName") or "",
        "short": t.get("shortDisplayName") or t.get("abbreviation") or t.get("name") or "",
        "abbr": t.get("abbreviation") or (t.get("shortDisplayName") or "")[:3].upper(),
        "logo": t.get("logo") or ((t.get("logos") or [{}])[0].get("href") if t.get("logos") else None),
        "color": t.get("color"),
        "altColor": t.get("alternateColor"),
        "score": c.get("score") if not isinstance(c.get("score"), dict) else (c.get("score") or {}).get("displayValue"),
        "record": recs[0].get("summary") if recs else None,
        "winner": bool(c.get("winner")),
        "home": c.get("homeAway") == "home",
    }


def _broadcasts(comp: Dict[str, Any]) -> List[str]:
    """Scoreboard names[] and summary media.shortName; never treat market/type as channels."""
    found: List[str] = []
    seen = set()

    def add(value) -> bool:
        if isinstance(value, str):
            name = " ".join(value.split())
            key = name.casefold()
            if not name or key in {"null", "none", "undefined", "unknown", "n/a", "na", "n-a", "tbd", "not available", "-", "--"}:
                return False
            if key not in seen:
                seen.add(key)
                found.append(name)
            return True
        return False

    for key in ("broadcasts", "geoBroadcasts"):
        rows = comp.get(key) or []
        if not isinstance(rows, list):
            continue
        for row in rows:
            if isinstance(row, str):
                add(row)
                continue
            if not isinstance(row, dict):
                continue
            names = row.get("names") or []
            for name in names if isinstance(names, list) else [names]:
                add(name)
            media = row.get("media") or {}
            for outlet in media if isinstance(media, list) else [media]:
                if isinstance(outlet, dict):
                    for field in ("shortName", "name", "displayName"):
                        if add(outlet.get(field)):
                            break
                else:
                    add(outlet)
    return sorted(found, key=str.casefold)


def _event(ev: Dict[str, Any], meta: Dict[str, Any]) -> Optional[Dict[str, Any]]:
    comps = ev.get("competitions") or []
    if not comps:
        return None
    comp = comps[0]
    cs = comp.get("competitors") or []
    if len(cs) < 2:
        return None
    home = next((c for c in cs if c.get("homeAway") == "home"), cs[0])
    away = next((c for c in cs if c.get("homeAway") == "away"), cs[1] if cs[1] is not home else cs[0])
    st = (ev.get("status") or comp.get("status") or {})
    stt = st.get("type") or {}
    state = stt.get("state") or "pre"
    venue = comp.get("venue") or {}
    return {
        "id": str(ev.get("id")),
        "sport": meta["sport"],
        "league": meta["league"],
        "leagueName": meta["name"],
        "sportLabel": meta["label"],
        "name": ev.get("name") or "",
        "shortName": ev.get("shortName") or "",
        "startMs": _ms(ev.get("date") or comp.get("date") or ""),
        "state": state,
        "completed": bool(stt.get("completed")),
        "statusDetail": stt.get("shortDetail") or stt.get("detail") or "",
        "clock": st.get("displayClock") or "",
        "period": st.get("period") or 0,
        "home": _team(home),
        "away": _team(away),
        "venue": {"name": venue.get("fullName") or "", "city": ((venue.get("address") or {}).get("city") or ""), "geo": _geo(venue)},
        "broadcasts": _broadcasts(comp),
    }


@router.get("/leagues")
async def leagues():
    sports: Dict[str, Dict[str, Any]] = {}
    for l in LEAGUES:
        s = sports.setdefault(l["label"], {"sport": l["label"], "espnSport": l["sport"], "leagues": []})
        s["leagues"].append({"sport": l["sport"], "league": l["league"], "name": l["name"], "tier": l.get("tier", 3)})
    for s in sports.values():
        s["leagues"].sort(key=lambda x: (x["tier"], x["name"]))
    order = ["Soccer", "American Football", "Basketball", "Baseball", "Ice Hockey", "Cricket", "Rugby League", "Rugby Union",
             "Australian Football", "Tennis", "Golf", "Motorsport", "MMA", "Boxing", "Lacrosse", "Volleyball"]
    out = sorted(sports.values(), key=lambda s: order.index(s["sport"]) if s["sport"] in order else 99)
    return {"sports": out, "sportCount": len(out), "leagueCount": len(LEAGUES)}


async def _scoreboard(sport: str, league: str, date: Optional[str]) -> List[Dict[str, Any]]:
    meta = LEAGUE_BY_KEY.get((sport, league))
    if not meta:
        raise HTTPException(404, "unknown league")
    params = {"dates": date} if date else None
    try:
        data = await _get(f"{ESPN}/{sport}/{league}/scoreboard", params, ttl=_board_ttl)
    except espn_fetch.Refused as e:
        if e.status in (400, 404):  # the score service doesn't carry this league right now
            return []
        log.warning("scoreboard %s/%s failed: %s", sport, league, e)
        raise HTTPException(502, "Scores are temporarily unavailable for this league") from e
    except Exception as e:  # noqa: BLE001
        log.warning("scoreboard %s/%s failed: %s", sport, league, e)
        raise HTTPException(502, "Scores are temporarily unavailable for this league") from e
    out = []
    for ev in data.get("events") or []:
        n = _event(ev, meta)
        if n:
            out.append(n)
    return out


_ET = ZoneInfo("America/New_York")
_RANK = {"in": 0, "pre": 1, "post": 2}


def _order(g: Dict[str, Any]):
    """Live first, then what's next (soonest first), then results (latest first)."""
    return (_RANK.get(g["state"], 3), -g["startMs"] if g["state"] == "post" else g["startMs"])


_PT = ZoneInfo("America/Los_Angeles")


def _days(from_ms: int, to_ms: int) -> List[str]:
    """The score service files games under a US day; list every such day the window touches."""
    out = set()
    for tz in (_ET, _PT):
        d = datetime.fromtimestamp(from_ms / 1000, tz).date()
        end = datetime.fromtimestamp(to_ms / 1000, tz).date()
        while d <= end:
            out.add(d.strftime("%Y%m%d"))
            d += timedelta(days=1)
    return sorted(out)


def _local_day(date: str, tz: int) -> Tuple[int, int]:
    start = datetime.strptime(date, "%Y%m%d").replace(tzinfo=timezone(timedelta(minutes=tz)))
    ms = int(start.timestamp() * 1000)
    return ms, ms + 24 * 3600_000


def _check_date(date: Optional[str], tz: Optional[int] = None):
    if tz is not None and not -840 <= tz <= 840:
        raise HTTPException(422, "tz is minutes east of UTC, between -840 and 840")
    if not date:
        return
    try:
        if len(date) != 8 or not date.isdigit():
            raise ValueError()
        datetime.strptime(date, "%Y%m%d")
    except ValueError:
        raise HTTPException(422, "Date must be a valid YYYYMMDD calendar date")


async def _calendar(sport: str, league: str) -> Tuple[str, Optional[set]]:
    """The day the league's own board is showing, and the days it has games on (None when it isn't organised by day)."""
    data = await _get(f"{ESPN}/{sport}/{league}/scoreboard", None, ttl=_board_ttl)
    cal = ((data.get("leagues") or [{}])[0]).get("calendar") or []
    days = {datetime.fromtimestamp(_ms(c) / 1000, _PT).strftime("%Y%m%d") for c in cal if isinstance(c, str) and _ms(c)}
    return ((data.get("day") or {}).get("date") or "").replace("-", ""), (days or None)


async def _window(sport: str, league: str, from_ms: int, to_ms: int) -> List[Dict[str, Any]]:
    """Every game of one league that starts inside a time window (or is in play), whatever day it is filed under."""
    games = await _scoreboard(sport, league, None)
    try:
        shown, has = await _calendar(sport, league)
    except Exception:  # noqa: BLE001
        shown, has = "", None
    extra = [d for d in _days(from_ms, to_ms) if has and d in has and d != shown]
    res = await asyncio.gather(*[_scoreboard(sport, league, d) for d in extra], return_exceptions=True)
    seen = {g["id"]: g for g in games}
    for r in res:
        if isinstance(r, BaseException):
            raise r
        for g in r:
            seen[g["id"]] = g
    return [g for g in seen.values() if g["state"] == "in" or from_ms <= g["startMs"] < to_ms]


async def _next_day(sport: str, league: str, after: str) -> Optional[str]:
    """The next day this league has games on, from the league's own calendar."""
    try:
        _shown, has = await _calendar(sport, league)
    except Exception:  # noqa: BLE001
        return None
    return next((d for d in sorted(has or ()) if d > after), None)


@router.get("/health")
async def health():
    """Whether this server can reach the score service, and by which route."""
    return await espn_fetch.diagnose()


@router.get("/scoreboard")
async def scoreboard(sport: str, league: str, date: Optional[str] = None, tz: Optional[int] = None):
    """One league. With no date: the latest results, anything in play, and the next games coming up."""
    _check_date(date, tz)
    if (sport, league) not in LEAGUE_BY_KEY:
        raise HTTPException(404, "unknown league")
    if date and tz is not None:
        games = await _window(sport, league, *_local_day(date, tz))
    elif date:
        games = await _scoreboard(sport, league, date)
    else:
        now = int(time.time() * 1000)
        both = await asyncio.gather(_scoreboard(sport, league, None), _window(sport, league, now - 16 * 3600_000, now + 36 * 3600_000), return_exceptions=True)
        ok = [r for r in both if not isinstance(r, BaseException)]
        if not ok:
            raise both[0]
        games = list({g["id"]: g for r in ok for g in r}.values())
        if not any(g["state"] in ("in", "pre") for g in games):
            nxt = await _next_day(sport, league, _days(now, now + 24 * 3600_000)[-1])
            if nxt:
                try:
                    games += [g for g in await _scoreboard(sport, league, nxt) if g["id"] not in {x["id"] for x in games}]
                except HTTPException:
                    pass
    games.sort(key=_order)
    return {"games": games, "league": LEAGUE_BY_KEY[(sport, league)]["name"], "status": "ok" if games else "empty"}


def _quiet(task: asyncio.Task):
    if not task.cancelled():
        task.exception()


@router.get("/live")
async def live(tier: int = Query(3, ge=1, le=3), date: Optional[str] = None, tz: Optional[int] = None):
    """Every league at once. No date: in play now, the last few hours' results and the next 24 hours.
    date + tz (minutes east of UTC): that whole day on the viewer's own clock."""
    _check_date(date, tz)
    cache_key = f"live:{tier}:{date or ''}:{tz if date and tz is not None else ''}"
    hit = _cget(cache_key, 25)
    if hit is not None:
        return hit
    now = int(time.time() * 1000)
    span = _local_day(date, tz) if date and tz is not None else (None if date else (now - 16 * 3600_000, now + 36 * 3600_000))
    metas = [l for l in LEAGUES if l.get("tier", 3) <= tier and l["league"]]
    sem = asyncio.Semaphore(6)

    async def one(m):
        async with sem:
            if span:
                return await _window(m["sport"], m["league"], *span)
            return await _scoreboard(m["sport"], m["league"], date)

    tasks = {asyncio.create_task(one(m)): m for m in metas}
    # A few slow leagues must not hold the whole TV hub; they carry on in the background and are there on the next ask.
    done, pending = await asyncio.wait(tasks, timeout=14)
    games = []
    failed = []
    for task in done:
        meta = tasks[task]
        try:
            games.extend(task.result())
        except Exception:
            failed.append({"sport": meta["sport"], "league": meta["league"]})
    for task in pending:
        task.add_done_callback(_quiet)
        meta = tasks[task]
        failed.append({"sport": meta["sport"], "league": meta["league"]})
    games.sort(key=_order)
    status = "unavailable" if len(failed) == len(metas) else ("partial" if failed else ("ok" if games else "empty"))
    out = {"games": games, "liveCount": sum(1 for g in games if g["state"] == "in"), "generatedMs": now,
           "status": status, "failedLeagues": failed}
    if status == "unavailable":
        out["reason"] = espn_fetch.last_error or "timeout"
        out["retryInSeconds"] = espn_fetch.blocked_for()
    if not pending:
        _cput(cache_key, out)
    return out


def _coord(p: Dict[str, Any]) -> Dict[str, Any]:
    c = p.get("coordinate") or {}
    out: Dict[str, Any] = {}
    if isinstance(c, dict) and ("x" in c or "y" in c):
        out["x"], out["y"] = c.get("x"), c.get("y")
    hc = p.get("hitCoordinate") or {}
    if isinstance(hc, dict) and "x" in hc:
        out["hx"], out["hy"] = hc.get("x"), hc.get("y")
    pc = p.get("pitchCoordinate") or {}
    if isinstance(pc, dict) and "x" in pc:
        out["px"], out["py"] = pc.get("x"), pc.get("y")
    if "fieldPositionX" in p:
        out["fx"], out["fy"] = p.get("fieldPositionX"), p.get("fieldPositionY")
    return out


_OUTCOME = [
    (re.compile(r"home ?run", re.I), "homerun"), (re.compile(r"\b(single|double|triple)\b|hit by|reached on", re.I), "hit"),
    (re.compile(r"\b(out|strikeout|struck out|flied|grounded|lined|popped|forceout|double play)\b", re.I), "out"),
    (re.compile(r"\bgoal\b|scores!|scored", re.I), "goal"), (re.compile(r"\b(saved|blocked|missed|off target|wide|post|bar)\b", re.I), "miss"),
    (re.compile(r"\bshot\b|attempt", re.I), "shot"), (re.compile(r"\bmakes?\b|good\b|dunk|layup", re.I), "made"),
    (re.compile(r"\bmiss", re.I), "miss"), (re.compile(r"touchdown", re.I), "touchdown"), (re.compile(r"field goal|try\b", re.I), "score"),
]


def _outcome(p: Dict[str, Any]) -> str:
    if p.get("scoringPlay"):
        t = (p.get("type") or {}).get("text", "")
        if re.search(r"home ?run", (p.get("text") or "") + t, re.I):
            return "homerun"
        return "score"
    if p.get("shootingPlay") is True and p.get("scoreValue", 0) > 0:
        return "made"
    txt = f"{(p.get('type') or {}).get('text', '')} {p.get('text') or ''}"
    for rx, name in _OUTCOME:
        if rx.search(txt):
            return name
    return "play"


def _players(box: Dict[str, Any], side_id: str) -> List[Dict[str, Any]]:
    out: List[Dict[str, Any]] = []
    for grp in box.get("players") or []:
        if str((grp.get("team") or {}).get("id")) != side_id:
            continue
        for stats in grp.get("statistics") or []:
            keys = stats.get("keys") or stats.get("names") or []
            labels = stats.get("labels") or stats.get("names") or keys
            for a in stats.get("athletes") or []:
                ath = a.get("athlete") or {}
                vals = a.get("stats") or []
                if not vals or all(v in ("", "0", "-", "--") for v in vals):
                    continue
                line = " · ".join(f"{labels[i]} {vals[i]}" for i in range(min(len(labels), len(vals), 4)) if vals[i] not in ("", "-"))
                out.append({
                    "id": str(ath.get("id") or ""), "teamId": side_id, "name": ath.get("shortName") or ath.get("displayName") or "",
                    "pos": (ath.get("position") or {}).get("abbreviation") or "", "headshot": (ath.get("headshot") or {}).get("href") if isinstance(ath.get("headshot"), dict) else ath.get("headshot"),
                    "line": line, "group": stats.get("name") or stats.get("type") or "",
                    "active": bool(a.get("active", True)) and not a.get("didNotPlay"),
                })
    return out[:40]


def _active_player(situation, role, player_rows):
    """Join portraits by ESPN athlete ID only, never by a guessed name."""
    entry = situation.get(role) or {}
    if not isinstance(entry, dict):
        return None
    athlete = entry.get("athlete") or {}
    identity = str(athlete.get("id") or "")
    if not identity:
        return None
    known = next((p for p in player_rows if p.get("id") == identity), {})
    shot = athlete.get("headshot")
    if isinstance(shot, dict):
        shot = shot.get("href")
    return {"id": identity, "name": athlete.get("shortName") or athlete.get("displayName") or known.get("name"),
            "headshot": shot or known.get("headshot"), "line": entry.get("summary") or known.get("line"),
            "teamId": str((athlete.get("team") or {}).get("id") or known.get("teamId") or "")}


@router.get("/game")
async def game(sport: str, league: str, id: str):
    meta = LEAGUE_BY_KEY.get((sport, league))
    if not meta:
        raise HTTPException(404, "unknown league")
    try:
        data = await _get(f"{ESPN}/{sport}/{league}/summary", {"event": id}, ttl=10)
    except Exception as e:  # noqa: BLE001
        raise HTTPException(502, f"espn summary failed: {e}")
    header = data.get("header") or {}
    comp = (header.get("competitions") or [{}])[0]
    ev_like = {"id": header.get("id") or id, "name": "", "shortName": "", "date": comp.get("date"), "status": comp.get("status"), "competitions": [comp]}
    hdr = _event(ev_like, meta) or {}
    if not hdr:
        raise HTTPException(502, "Game details are temporarily unavailable")
    if not hdr.get("name"):
        hdr["name"] = f'{hdr["away"]["name"]} at {hdr["home"]["name"]}'
        hdr["shortName"] = f'{hdr["away"]["abbr"]} @ {hdr["home"]["abbr"]}'
    gi = data.get("gameInfo") or {}
    if gi.get("venue"):
        hdr["venue"] = {"name": (gi["venue"].get("fullName") or ""), "city": ((gi["venue"].get("address") or {}).get("city") or ""), "geo": _geo(gi["venue"])}
    home_id, away_id = hdr.get("home", {}).get("id", ""), hdr.get("away", {}).get("id", "")

    raw_plays: List[Dict[str, Any]] = list(data.get("plays") or data.get("commentary") or [])
    drives = data.get("drives") or {}
    if not raw_plays and drives:  # NFL / college football nest plays inside drives
        for d in (drives.get("previous") or []) + ([drives["current"]] if drives.get("current") else []):
            for pl in d.get("plays") or []:
                pl.setdefault("team", (pl.get("start") or {}).get("team") or d.get("team"))
                raw_plays.append(pl)
    plays = []
    at_bat_text: Dict[str, Dict[str, Any]] = {}
    for p in raw_plays[-400:]:
        if not isinstance(p, dict):
            continue
        # MLB: the hit/pitch coordinates ride on the empty "End Batter/Pitcher"
        # marker; borrow the result text from the same at-bat so it plots.
        ab = p.get("atBatId")
        if ab and (p.get("text") or "").strip():
            at_bat_text[ab] = p
        elif ab and not (p.get("text") or "").strip() and ab in at_bat_text:
            src = at_bat_text[ab]
            p = {**p, "text": src.get("text"), "scoringPlay": src.get("scoringPlay"), "type": src.get("type"), "team": p.get("team") or src.get("team")}
        team_id = str((p.get("team") or {}).get("id") or "")
        yl = (p.get("end") or {}).get("yardsToEndzone")
        plays.append({
            "id": str(p.get("id") or p.get("sequenceNumber") or len(plays)),
            "text": p.get("text") or p.get("shortText") or (p.get("play") or {}).get("text") or "",
            "period": (p.get("period") or {}).get("number") if isinstance(p.get("period"), dict) else p.get("period"),
            "clock": (p.get("clock") or {}).get("displayValue") if isinstance(p.get("clock"), dict) else (p.get("clock") or ""),
            "side": "home" if team_id and team_id == home_id else ("away" if team_id and team_id == away_id else ""),
            "type": (p.get("type") or {}).get("text") or "",
            "scoring": bool(p.get("scoringPlay")),
            "outcome": _outcome(p),
            "homeScore": p.get("homeScore"), "awayScore": p.get("awayScore"),
            "yardsToGo": yl, "downDistance": (p.get("start") or {}).get("shortDownDistanceText"),
            **_coord(p),
        })

    wp = []
    for w in data.get("winprobability") or []:
        hp = w.get("homeWinPercentage")
        if hp is None:
            continue
        wp.append({"playId": str(w.get("playId") or ""), "home": round(float(hp) * 100, 1)})

    box = data.get("boxscore") or {}
    sit = data.get("situation") or (comp.get("situation") if isinstance(comp.get("situation"), dict) else {}) or {}
    if not sit and drives.get("current"):
        last = ((drives["current"].get("plays") or [{}])[-1]).get("end") or {}
        sit = {"downDistanceText": last.get("downDistanceText"), "possessionText": last.get("possessionText")}
    player_rows = {"home": _players(box, home_id), "away": _players(box, away_id)}
    all_players = player_rows["home"] + player_rows["away"]
    situation = {
        "pitcherPlayer": _active_player(sit, "pitcher", all_players),
        "batterPlayer": _active_player(sit, "batter", all_players),
        "balls": sit.get("balls"), "strikes": sit.get("strikes"), "outs": sit.get("outs"),
        "onFirst": bool(sit.get("onFirst")), "onSecond": bool(sit.get("onSecond")), "onThird": bool(sit.get("onThird")),
        "pitcher": ((sit.get("pitcher") or {}).get("athlete") or {}).get("shortName") if isinstance(sit.get("pitcher"), dict) else None,
        "pitcherLine": (sit.get("pitcher") or {}).get("summary") if isinstance(sit.get("pitcher"), dict) else None,
        "batter": ((sit.get("batter") or {}).get("athlete") or {}).get("shortName") if isinstance(sit.get("batter"), dict) else None,
        "batterLine": (sit.get("batter") or {}).get("summary") if isinstance(sit.get("batter"), dict) else None,
        "downDistance": sit.get("downDistanceText") or sit.get("shortDownDistanceText"),
        "possession": sit.get("possessionText"),
        "lastPlay": (sit.get("lastPlay") or {}).get("text") if isinstance(sit.get("lastPlay"), dict) else None,
    }
    linescore = []
    for side in ("home", "away"):
        c = next((x for x in comp.get("competitors") or [] if x.get("homeAway") == side), {})
        linescore.append({"side": side, "periods": [str(ls.get("displayValue") or ls.get("value") or "") for ls in c.get("linescores") or []]})
    leaders = []
    for lg in data.get("leaders") or []:
        tid = str((lg.get("team") or {}).get("id") or "")
        for cat in lg.get("leaders") or []:
            for a in (cat.get("leaders") or [])[:1]:
                ath = a.get("athlete") or {}
                leaders.append({"side": "home" if tid == home_id else "away", "cat": cat.get("displayName") or cat.get("name"),
                                "name": ath.get("shortName") or ath.get("displayName"), "value": a.get("displayValue"),
                                "headshot": (ath.get("headshot") or {}).get("href") if isinstance(ath.get("headshot"), dict) else None})
    return {
        **hdr,
        "situation": situation,
        "linescore": linescore,
        "plays": plays,
        "winProbability": wp,
        "players": player_rows,
        "leaders": leaders[:12],
        "lastPlayId": plays[-1]["id"] if plays else None,
    }


# Compact rows only (raw ESPN team payloads are ~2 MB each; 69 leagues of them would sink a 512Mi pod).
_TEAMS: Dict[Tuple[str, str], Tuple[float, List[Dict[str, Any]]]] = {}
_TEAMS_SEM = asyncio.Semaphore(6)


async def _league_teams(sport: str, league: str) -> List[Dict[str, Any]]:
    hit = _TEAMS.get((sport, league))
    if hit and hit[0] > time.time():
        return hit[1]
    async with _TEAMS_SEM:
        data = await espn_fetch.fetch_json(f"{ESPN}/{sport}/{league}/teams", {"limit": 1000})
    rows = []
    for row in ((data.get("sports") or [{}])[0].get("leagues") or [{}])[0].get("teams") or []:
        t = row.get("team") or {}
        if not t.get("id"):
            continue
        rows.append({"id": str(t["id"]), "name": t.get("displayName") or t.get("name"), "abbr": t.get("abbreviation"),
                     "logo": ((t.get("logos") or [{}])[0].get("href")), "color": t.get("color"),
                     "location": t.get("location") or ""})
    del data
    rows.sort(key=lambda r: (r["name"] or "").lower())
    _TEAMS[(sport, league)] = (time.time() + 86400, rows)
    return rows


@router.get("/teams")
async def teams(sport: str, league: str):
    """Every club in a league (for My Teams → Add Team)."""
    if (sport, league) not in LEAGUE_BY_KEY:
        raise HTTPException(404, "unknown league")
    try:
        rows = await _league_teams(sport, league)
    except Exception as e:  # noqa: BLE001
        raise HTTPException(502, f"espn teams failed: {e}")
    return {"league": LEAGUE_BY_KEY[(sport, league)]["name"], "sport": sport, "leagueKey": league, "teams": rows}


_FILLER = re.compile(r"\b(university|univ|of|the|college|fc|cf|sc)\b")


def _norm(text: str) -> str:
    return " ".join(_FILLER.sub(" ", re.sub(r"[^a-z0-9 ]", " ", (text or "").lower())).split())


def _search_label(l: Dict[str, Any]) -> str:
    name, sport = l["name"], l.get("label") or l["sport"]
    return name if any(w in name.lower() for w in sport.lower().split()) else f"{name} · {sport}"


@router.get("/teams/search")
async def teams_search(q: str, limit: int = 60):
    """One box, every league: "University of Houston" → Houston Cougars in NCAA basketball, football, baseball…"""
    womens = bool(re.search(r"\b(women'?s?|womens|girls?|ladies|lady|female|w)\b", q.lower()))
    mens = bool(re.search(r"\b(men'?s?|mens|boys?|male)\b", q.lower()))
    needle = _norm(re.sub(r"\b(women'?s?|womens|girls?|ladies|lady|female|men'?s?|mens|boys?|male|w)\b", " ", q.lower()))
    if len(needle) < 2:
        return {"query": q, "results": []}

    async def one(l: Dict[str, Any]):
        try:
            return l, await _league_teams(l["sport"], l["league"])
        except Exception:  # noqa: BLE001
            _TEAMS[(l["sport"], l["league"])] = (time.time() + 3600, [])
            return l, []

    collegey = bool(re.search(r"\b(university|univ|college|state)\b", q.lower()))
    hits = []
    for l, rows in await asyncio.gather(*(one(l) for l in LEAGUES)):
        is_w = "women" in l["league"] or ".w." in l["league"] or l["league"] in ("wnba", "usa.nwsl")
        college_boost = (-1 if collegey and "college" in l["league"] else 0) + (-2 if womens and is_w else 0) + (2 if (womens and not is_w) or (mens and is_w) else 0)
        for t in rows:
            name, loc = _norm(t["name"]), _norm(t.get("location"))
            abbr = (t.get("abbr") or "").lower()
            if loc == needle or abbr == needle or name == needle:
                score = 0
            elif name.startswith(needle):
                score = 1
            elif any(w.startswith(needle) for w in name.split()) or loc.startswith(needle):
                score = 2
            elif needle in name:
                score = 3
            else:
                continue
            hits.append((score + college_boost, l.get("tier", 3), t["name"] or "", {**t, "sport": l["sport"], "leagueKey": l["league"],
                                                                     "league": _search_label(l), "label": l.get("label") or l["sport"]}))
    hits.sort(key=lambda h: (h[0], h[1], h[2].lower()))
    return {"query": q, "results": [h[3] for h in hits[:max(1, min(limit, 120))]]}


@router.get("/standings")
async def standings(sport: str, league: str):
    if (sport, league) not in LEAGUE_BY_KEY:
        raise HTTPException(404, "unknown league")
    try:
        data = await _get(f"{ESPN_V2}/{sport}/{league}/standings", None, ttl=600)
    except Exception as e:  # noqa: BLE001
        raise HTTPException(502, f"espn standings failed: {e}")
    groups = []

    def walk(node: Dict[str, Any], title: str):
        st = node.get("standings") or {}
        entries = st.get("entries") or []
        if entries:
            rows = []
            for e in entries:
                t = e.get("team") or {}
                stats = {s.get("name") or s.get("type"): (s.get("displayValue") or s.get("value")) for s in e.get("stats") or []}
                rows.append({
                    "team": t.get("displayName") or t.get("name"), "abbr": t.get("abbreviation"), "logo": ((t.get("logos") or [{}])[0].get("href")),
                    "id": str(t.get("id") or ""),
                    "played": stats.get("gamesPlayed"), "wins": stats.get("wins"), "losses": stats.get("losses"), "ties": stats.get("ties"),
                    "points": stats.get("points"), "gd": stats.get("pointDifferential"), "pct": stats.get("winPercent"), "gb": stats.get("gamesBehind"),
                    "streak": stats.get("streak"), "rank": stats.get("rank") or e.get("rank"),
                })
            groups.append({"title": title or node.get("name") or "", "rows": rows})
        for ch in node.get("children") or []:
            walk(ch, ch.get("name") or ch.get("abbreviation") or title)

    walk(data, data.get("name") or LEAGUE_BY_KEY[(sport, league)]["name"])
    return {"league": LEAGUE_BY_KEY[(sport, league)]["name"], "groups": groups}


_TEAM_STATS = [("gamesPlayed", "Played"), ("wins", "Wins"), ("losses", "Losses"), ("ties", "Draws"), ("winPercent", "Win %"),
               ("points", "Points"), ("pointsFor", "Scored"), ("pointsAgainst", "Conceded"), ("pointDifferential", "Difference"),
               ("avgPointsFor", "Avg scored"), ("avgPointsAgainst", "Avg conceded"), ("streak", "Streak")]


async def _safe(coro):
    try:
        return await coro
    except Exception as e:  # noqa: BLE001
        log.info("team fetch failed: %s", e)
        return {}


def _str(v) -> str:
    return v if isinstance(v, str) else ""


async def _team_games(sport: str, league: str, id: str) -> List[Dict[str, Any]]:
    meta = LEAGUE_BY_KEY[(sport, league)]
    base = f"{ESPN}/{sport}/{league}/teams/{id}/schedule"
    past, fix = await asyncio.gather(_safe(_get(base, None, ttl=120)), _safe(_get(base, {"fixture": "true"}, ttl=120)))
    events = (past.get("events") or []) + (fix.get("events") or [])
    if not events:
        sb = await _safe(_get(f"{ESPN}/{sport}/{league}/scoreboard", {"dates": str(datetime.now(timezone.utc).year), "limit": 500}, ttl=300))
        events = [e for e in sb.get("events") or []
                  if any(str(c.get("id")) == id or str((c.get("team") or {}).get("id")) == id for c in ((e.get("competitions") or [{}])[0].get("competitors") or []))]
    seen, games = set(), []
    for ev in events:
        g = _event(ev, meta)
        if not g or g["id"] in seen:
            continue
        seen.add(g["id"])
        g["statusDetail"] = _str(g.get("statusDetail"))
        games.append(g)
    games.sort(key=lambda g: g["startMs"])
    return games


def _split(games: List[Dict[str, Any]], recent: int = 8, upcoming: int = 8) -> Dict[str, List[Dict[str, Any]]]:
    now = time.time() * 1000
    return {
        "live": [g for g in games if g["state"] == "in"],
        "upcoming": [g for g in games if g["state"] == "pre" and g["startMs"] >= now - 3 * 3600_000][:upcoming],
        "recent": [g for g in games if g["state"] == "post"][-recent:][::-1],
    }


def _athletes(raw: List[Any]) -> List[Dict[str, Any]]:
    out = []
    for a in raw:
        if isinstance(a, dict) and "items" in a and "id" not in a:
            out += _athletes(a.get("items") or [])
            continue
        if not isinstance(a, dict) or not a.get("id"):
            continue
        out.append({"id": str(a["id"]), "name": a.get("displayName") or a.get("fullName"), "jersey": a.get("jersey"),
                    "position": ((a.get("position") or {}).get("displayName") if isinstance(a.get("position"), dict) else None),
                    "age": a.get("age"), "height": a.get("displayHeight"),
                    "headshot": (a.get("headshot") or {}).get("href") if isinstance(a.get("headshot"), dict) else None})
    return out


@router.get("/team")
async def team(sport: str, league: str, id: str):
    """Everything for one club: profile, season stats + ladder, live/upcoming/recent games, news and players."""
    if (sport, league) not in LEAGUE_BY_KEY:
        raise HTTPException(404, "unknown league")
    base = f"{ESPN}/{sport}/{league}/teams/{id}"
    info, games, roster, news, table = await asyncio.gather(
        _safe(_get(base, None, ttl=600)), _team_games(sport, league, id), _safe(_get(base + "/roster", None, ttl=3600)),
        _safe(_get(f"{ESPN}/{sport}/{league}/news", {"team": id, "limit": 12}, ttl=600)), _safe(standings(sport, league)))
    t = info.get("team") or {}
    if not t and not games:
        raise HTTPException(404, "team not found")
    items = (t.get("record") or {}).get("items") or []
    raw = {s.get("name"): s.get("displayValue") or s.get("value") for s in (items[0].get("stats") if items else []) or []}
    stats = []
    for k, label in _TEAM_STATS:
        v = raw.get(k)
        if v is None:
            continue
        if k == "winPercent" and isinstance(v, (int, float)):
            v = f"{v * 100:.0f}%"
        elif k == "streak" and isinstance(v, (int, float)):
            v = f"{'W' if v > 0 else 'L'}{abs(int(v))}" if v else "–"
        elif isinstance(v, float):
            v = f"{v:.1f}".rstrip("0").rstrip(".")
        stats.append({"label": label, "value": str(v)})
    ladder = None
    for g in (table or {}).get("groups") or []:
        rows = g.get("rows") or []
        idx = next((i for i, r in enumerate(rows) if r.get("id") == id), None)
        if idx is not None:
            lo = max(0, min(idx - 2, len(rows) - 5))
            ladder = {"title": g.get("title"), "position": idx + 1, "of": len(rows), "start": lo, "rows": rows[lo:lo + 5]}
            if not stats:
                me_row = rows[idx]
                stats = [{"label": label, "value": str(me_row[k])} for k, label in
                         [("played", "Played"), ("wins", "Wins"), ("losses", "Losses"), ("ties", "Draws"), ("points", "Points"),
                          ("gd", "Difference"), ("pct", "Win %"), ("streak", "Streak")] if me_row.get(k) not in (None, "")]
            break
    venue = (t.get("franchise") or {}).get("venue") or {}
    logo = ((t.get("logos") or [{}])[0].get("href")) if t.get("logos") else None
    articles = []
    raw_articles = news.get("articles") or []
    tagged = [a for a in raw_articles if any(str(c.get("teamId") or (c.get("team") or {}).get("id") or "") == id for c in a.get("categories") or [] if isinstance(c, dict))]
    for a in (tagged if len(tagged) >= 3 else raw_articles):
        img = next((i.get("url") for i in a.get("images") or [] if i.get("url")), None)
        articles.append({"id": str(a.get("id")), "headline": a.get("headline"), "description": a.get("description"),
                         "image": img, "published": a.get("published"), "type": a.get("type")})
    g0 = next((g for g in games if g["home"]["id"] == id or g["away"]["id"] == id), None)
    me = (g0["home"] if g0["home"]["id"] == id else g0["away"]) if g0 else {}
    return {
        "team": {"id": id, "sport": sport, "league": league, "leagueName": LEAGUE_BY_KEY[(sport, league)]["name"],
                 "name": t.get("displayName") or me.get("name"), "abbr": t.get("abbreviation") or me.get("abbr"),
                 "logo": logo or me.get("logo"), "color": t.get("color") or me.get("color"), "altColor": t.get("alternateColor"),
                 "record": items[0].get("summary") if items else me.get("record"), "standing": t.get("standingSummary"),
                 "venue": {"name": venue.get("fullName"), "city": (venue.get("address") or {}).get("city"),
                           "image": next((i.get("href") for i in venue.get("images") or [] if i.get("href")), None)}},
        "stats": stats, "ladder": ladder, **_split(games),
        "news": articles, "players": _athletes(roster.get("athletes") or [])[:60],
    }


@router.get("/myteams")
async def my_teams(teams: str = Query(..., description="sport:league:id,sport:league:id")):
    """Feed for every followed team: live now, coming up and latest results, de-duplicated across teams."""
    keys = []
    for k in teams.split(","):
        p = k.strip().split(":")
        if len(p) == 3 and (p[0], p[1]) in LEAGUE_BY_KEY:
            keys.append(p)
    lists = await asyncio.gather(*[_safe(_team_games(*p)) for p in keys[:30]])
    feed: Dict[str, List[Dict[str, Any]]] = {"live": [], "upcoming": [], "recent": []}
    seen = set()
    for (sport, league, id), games in zip(keys, lists):
        for part, rows in _split(games or [], recent=3, upcoming=3).items():
            for g in rows:
                if g["id"] in seen:
                    continue
                seen.add(g["id"])
                g["followedTeamId"] = id
                feed[part].append(g)
    feed["live"].sort(key=lambda g: g["startMs"])
    feed["upcoming"].sort(key=lambda g: g["startMs"])
    feed["recent"].sort(key=lambda g: -g["startMs"])
    return feed
