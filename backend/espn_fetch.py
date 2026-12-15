"""Fetches score data from this server, trying several routes until one answers, and remembering the one that works."""
import asyncio
import logging
import time
from typing import Any, Dict, List, Optional

import httpx

try:
    from curl_cffi.requests import AsyncSession as _Browser
except Exception:  # noqa: BLE001
    _Browser = None

log = logging.getLogger("sportshub")
_HOST = "https://site.api.espn.com"
_ALT = "https://site.web.api.espn.com"
_PLAIN = {"User-Agent": "Mozilla/5.0 ONNOWTV"}
_CHROME = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
    "Accept": "application/json, text/plain, */*", "Accept-Language": "en-US,en;q=0.9",
    "Origin": "https://www.espn.com", "Referer": "https://www.espn.com/",
}
# (name, alternate host, browser headers, forced IPv4, real-browser connection)
ROUTES = [
    ("direct", False, False, False, False),
    ("browser", False, False, False, True),
    ("browser-alt-host", True, False, False, True),
    ("headers", False, True, False, False),
    ("alt-host", True, True, False, False),
    ("ipv4", False, True, True, False),
    ("ipv4-alt-host", True, True, True, False),
]
_best = 0
_checked = 0.0
last_error = ""
# The score service blocks an address that asks too fast, so every request queues here.
_gate = asyncio.Semaphore(3)
# A short burst is fine; after that about 90 requests a minute.
_BURST = 40.0
_RATE = 1.5
_tokens = _BURST
_stamp = time.time()
_blocked_until = 0.0
_backoff = 60.0


class Refused(Exception):
    def __init__(self, status: int):
        super().__init__(f"HTTP {status}")
        self.status = status


async def _try(route, url: str, params: Optional[Dict[str, Any]]):
    name, alt, chrome, ipv4, browser = route
    target = url.replace(_HOST, _ALT) if alt else url
    if browser:
        if _Browser is None:
            raise RuntimeError("browser route not installed")
        async with _Browser(impersonate="chrome", timeout=12) as s:
            r = await s.get(target, params=params, headers={"Origin": "https://www.espn.com", "Referer": "https://www.espn.com/"})
    else:
        transport = httpx.AsyncHTTPTransport(local_address="0.0.0.0") if ipv4 else None
        async with httpx.AsyncClient(timeout=12, transport=transport) as c:
            r = await c.get(target, params=params, headers=_CHROME if chrome else _PLAIN)
    if r.status_code != 200:
        raise Refused(r.status_code)
    return r.json()


def _why(e: Exception) -> str:
    return str(e) if isinstance(e, Refused) else type(e).__name__


def blocked_for() -> int:
    """Seconds left before this server asks the score service again after being refused."""
    return max(0, int(_blocked_until - time.time()))


async def fetch_json(url: str, params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    """One score-service request, paced. While the service is refusing this server, nothing is sent at all."""
    global _tokens, _stamp, _blocked_until, _backoff
    if time.time() < _blocked_until:
        raise Refused(403)
    async with _gate:
        while True:
            now = time.time()
            _tokens = min(_BURST, _tokens + (now - _stamp) * _RATE)
            _stamp = now
            if _tokens >= 1:
                _tokens -= 1
                break
            await asyncio.sleep((1 - _tokens) / _RATE)
        if time.time() < _blocked_until:
            raise Refused(403)
        try:
            data = await _fetch(url, params)
        except Refused as e:
            if e.status in (401, 403, 429) and time.time() >= _blocked_until:
                _blocked_until = time.time() + _backoff
                log.warning("score service refused this server (%s): resting %ss", e, int(_backoff))
                _backoff = min(_backoff * 2, 900.0)
            raise
        _backoff = 60.0
        return data


async def _fetch(url: str, params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    """A 400/404 is a real answer (league not carried) and is raised straight away."""
    global _best, _checked, last_error
    try:
        return await _try(ROUTES[_best], url, params)
    except Refused as e:
        if e.status in (400, 404):
            raise
        first: Exception = e
    except Exception as e:  # noqa: BLE001
        first = e
    last_error = f"{ROUTES[_best][0]}: {_why(first)}"
    # The usual route is failing: look for another one, at most once every 20 seconds across all requests.
    if time.time() - _checked < 20:
        raise first
    _checked = time.time()
    for i, route in enumerate(ROUTES):
        if i == _best:
            continue
        try:
            data = await _try(route, url, params)
        except Refused as e:
            if e.status in (400, 404):
                raise
            continue
        except Exception:  # noqa: BLE001
            continue
        log.warning("score service: switched route %s -> %s", ROUTES[_best][0], route[0])
        _best = i
        _checked = 0.0
        return data
    raise first


async def diagnose() -> Dict[str, Any]:
    """Which routes to the score service work from this server right now."""
    url = f"{_HOST}/apis/site/v2/sports/basketball/nba/scoreboard"

    async def one(route) -> Dict[str, Any]:
        t = time.time()
        try:
            d = await _try(route, url, None)
            return {"route": route[0], "ok": True, "games": len(d.get("events") or []), "ms": int((time.time() - t) * 1000)}
        except Exception as e:  # noqa: BLE001
            return {"route": route[0], "ok": False, "error": _why(e), "ms": int((time.time() - t) * 1000)}

    rows: List[Dict[str, Any]] = await asyncio.gather(*[one(r) for r in ROUTES])
    return {"using": ROUTES[_best][0], "lastError": last_error, "restingSeconds": blocked_for(), "routes": rows}
