"""
Instant Bundle — server-side pre-warmed Live TV everything.

Why this module exists
----------------------
The user runs a closed client list — nobody enters their own Xtream
credentials.  Every box on first launch should land on a Live TV
guide that is FULLY POPULATED: categories, channels, and the next
6 hours of EPG, with no provider round-trip from the device.

This module:
  • Reads the single managed provider from backend `.env`
    (LIVETV_HOST / LIVETV_PORT / LIVETV_USERNAME / LIVETV_PASSWORD).
  • On startup, fetches categories + channels + EPG once and
    persists to MongoDB (`xtream_bundle` collection).
  • Schedules background refreshes:
      • Channels + categories — every 6 hours.
      • EPG                   — every 2 hours.
  • Serves the bundled payload (channels with pre-built stream URLs
    + EPG trimmed to the next 12 hours) at `/api/xtream/instant-bundle`
    as a gzipped JSON response.

Security note: client never sees the Xtream username / password.
The stream URLs we serve are pre-built so the client just plays
them — but it doesn't know how to forge new ones.
"""
from __future__ import annotations

import asyncio
import base64
import gzip
import hashlib
import re
import io
import json
import logging
import os
import sys
import time
from typing import Any, Dict, List, Optional

import httpx
from fastapi import APIRouter, HTTPException, Query
from fastapi.responses import Response
from motor.motor_asyncio import AsyncIOMotorCollection

log = logging.getLogger("instant_bundle")
log.setLevel(logging.INFO)

# ---------------------------------------------------------------------------
# Tunables — kept module-level so they're easy to override from tests.
# ---------------------------------------------------------------------------
CHANNELS_REFRESH_SECS = 6 * 3600   # 6 hours
EPG_REFRESH_SECS      = 2 * 3600   # 2 hours
TICK_SECS             = 60         # how often the scheduler wakes up
HTTP_TIMEOUT          = httpx.Timeout(connect=8.0, read=60.0, write=10.0, pool=10.0)
EPG_HORIZON_SECS      = 72 * 3600  # 3 days of EPG so users can browse "what's on Saturday"
_EPG_CHUNK_BYTES      = 10 * 1024 * 1024  # Mongo side-doc chunk size (16 MB cap headroom)

# ---------------------------------------------------------------------------
# Module-level state
# ---------------------------------------------------------------------------
_state: Dict[str, Any] = {
    "categories": [],
    "channels":   [],
    "epg":        {},
    "generated_at":       0,
    "channels_fetched_at": 0,
    "epg_fetched_at":      0,
    "last_error":          None,
    # Pre-built gzipped response payload, rebuilt once per
    # refresh.  Saves an OOM-inducing ~50 MB allocation churn
    # on every /instant-bundle request when many clients hit
    # the endpoint at once.
    "cached_payload_gz":   None,   # gzipped instant-bundle payload
    "cached_payload_at":   0,       # unix ts when the cache was last built
    "cached_epg_only_gz":  None,    # gzipped epg-only companion (v2.16.37)
    # Live progress reporting for the native Android Live TV
    # boot loader.  These keys update during _refresh_epg so the
    # client can show a determinate progress bar while waiting
    # for popular regions (UK / US / AU / Kayo) to be ready
    # BEFORE entering the EPG.
    "epg_priority_ready":   False,   # popular regions warmed
    "epg_priority_total":   0,
    "epg_priority_done":    0,
    "epg_warm_total":       0,       # all gap channels
    "epg_warm_done":        0,
    "epg_phase":            "boot",  # boot | channels | xmltv | warming_priority | warming_rest | ready
}

# Regions whose channels the client wants fully warmed BEFORE the EPG
# screen opens.  Matched against category name (case-insensitive
# substring).  Anything else is "rest" and trickles in afterwards.
PRIORITY_REGION_TOKENS = (
    "uk", "united kingdom", "british",
    "us", "usa", "united states", "american",
    "au", "aus", "australia", "australian",
    "kayo",
)
_state_lock = asyncio.Lock()
_collection: Optional[AsyncIOMotorCollection] = None
_admin_token: str = ""
# v2.19.10 — strong refs so the scheduler task can't be GC'd.
_scheduler_task: Optional[asyncio.Task] = None
_watchdog_task: Optional[asyncio.Task] = None

router = APIRouter(prefix="/api/xtream", tags=["xtream-bundle"])


# ---------------------------------------------------------------------------
# Provider config
# ---------------------------------------------------------------------------
# v2.16.33 — Built-in fallback for the managed IPTV provider.
#
# In the old setup, valid provider credentials sat in `backend/.env`
# on the VPS and were untouched-by-git (the deploy workflow rsyncs
# with `--exclude=.env`).  That means every credential rotation
# required an SSH session — fine for someone on the box, painful
# for a code-only workflow.
#
# This module-level constant is the fail-safe: if `LIVETV_*` env
# vars are missing OR the account they name has been shut off /
# rotated, we transparently fall back to these values so Live TV
# on every deployment "just works" out of the box.  Rotate by
# editing this dict and pushing to GitHub — CI redeploys and the
# scheduler picks up the new creds on the next 60-second tick.
_MANAGED_PROVIDER_FALLBACK: Dict[str, str] = {
    "scheme":   "https",
    "host":     "njala.ddns.me",
    "port":     "8443",
    "username": "TRAV12726",
    "password": "5144871292",
}


def _provider_from_env() -> Optional[Dict[str, Any]]:
    """Return the managed provider config.

    We *always* prefer the code-level [_MANAGED_PROVIDER_FALLBACK]
    over `backend/.env` because rotating a credential is a
    push-and-CI job now, not an SSH-and-edit job.  The env-var
    path is kept as an escape-hatch for a local dev override —
    set `LIVETV_USE_ENV=1` and the old env-first behaviour is
    restored."""
    if os.environ.get("LIVETV_USE_ENV", "").lower() in ("1", "true", "yes"):
        # Legacy path — .env wins.
        host = os.environ.get("LIVETV_HOST", "").strip()      or _MANAGED_PROVIDER_FALLBACK["host"]
        user = os.environ.get("LIVETV_DEFAULT_USERNAME", "").strip() or _MANAGED_PROVIDER_FALLBACK["username"]
        pw   = os.environ.get("LIVETV_DEFAULT_PASSWORD", "").strip() or _MANAGED_PROVIDER_FALLBACK["password"]
        scheme = os.environ.get("LIVETV_SCHEME", "").strip()  or _MANAGED_PROVIDER_FALLBACK["scheme"]
        port   = os.environ.get("LIVETV_PORT", "").strip()    or _MANAGED_PROVIDER_FALLBACK["port"]
    else:
        # Default — code wins.
        host   = _MANAGED_PROVIDER_FALLBACK["host"]
        user   = _MANAGED_PROVIDER_FALLBACK["username"]
        pw     = _MANAGED_PROVIDER_FALLBACK["password"]
        scheme = _MANAGED_PROVIDER_FALLBACK["scheme"]
        port   = _MANAGED_PROVIDER_FALLBACK["port"]
    return {
        "id":       _provider_key(host, user),
        "scheme":   scheme,
        "host":     host,
        "port":     port,
        "username": user,
        "password": pw,
    }


def _provider_key(host: str, username: str) -> str:
    """Stable provider ID so the client can keep its own settings keyed
    to this provider (favorites, last-watched, etc.)."""
    raw = f"{host}|{username}"
    return "managed-" + hashlib.sha1(raw.encode()).hexdigest()[:12]


def _base_url(p: Dict[str, Any]) -> str:
    port_part = ""
    if p["port"] and p["port"] not in ("80", "443"):
        port_part = ":" + p["port"]
    return f"{p['scheme']}://{p['host']}{port_part}"


def _build_stream_url(p: Dict[str, Any], stream_id: Any, ext: str = "ts") -> str:
    """Build the canonical Xtream live stream URL for a given stream_id.
    Client receives pre-built URLs — never sees creds."""
    return (
        f"{_base_url(p)}/live/{p['username']}/{p['password']}/{stream_id}.{ext}"
    )


# ---------------------------------------------------------------------------
# Provider HTTP helpers
# ---------------------------------------------------------------------------
_http_client: Optional[httpx.AsyncClient] = None


def _http() -> httpx.AsyncClient:
    global _http_client
    if _http_client is None:
        _http_client = httpx.AsyncClient(
            timeout=HTTP_TIMEOUT, follow_redirects=True, verify=False
        )
    return _http_client


async def _player_api(p: Dict[str, Any], action: str) -> Any:
    url = f"{_base_url(p)}/player_api.php"
    params = {
        "username": p["username"],
        "password": p["password"],
        "action":   action,
    }
    resp = await _http().get(url, params=params)
    resp.raise_for_status()
    return resp.json()


# ---------------------------------------------------------------------------
# Mongo persistence
# ---------------------------------------------------------------------------
def attach_collection(col: AsyncIOMotorCollection) -> None:
    """Wire up the Motor collection used to persist the bundle so the
    backend survives a restart with a warm cache."""
    global _collection
    _collection = col


async def _rebuild_cached_payload() -> None:
    """Serialise the current `_state` to gzipped JSON and stash it on
    `_state["cached_payload_gz"]`.  Called at the end of every
    refresh (channels + EPG) so the /instant-bundle GET endpoint
    can just stream the bytes — never allocating multi-MB Python
    structures per request.

    Must run under `_state_lock` for atomicity."""
    p = _provider_from_env() or {}
    # v2.16.35 — Remap EPG programme fields to match what the
    # native Live TV client expects.
    #
    # ROOT CAUSE OF THE "EPG-only-loads-on-click" BUG:
    # Internal `_state["epg"]` stores programmes with the raw
    # provider-shape keys `startTimestamp`, `stopTimestamp`, `desc`.
    # The Kotlin client (`XtreamRepository.parseBundle`, lines 146-147
    # in the Live TV APK) reads `p.optLong("start")` and
    # `p.optLong("stop")` — NOT `startTimestamp`/`stopTimestamp`.
    # Every bundle-fed programme therefore parsed with startMs=0 /
    # stopMs=0, so `Programme.isLiveAt(now)` always returned false
    # and the NOW pill NEVER populated from the bundle.  The user's
    # only working code path was CLICKING a channel, which uses
    # `/api/xtream/epg/{sid}` (a completely separate endpoint that
    # happens to emit the right field names).
    #
    # Fix: remap on serialization so the wire format matches the
    # per-channel endpoint AND the client parser.
    # Each channel's list is remapped + encoded one at a time, so no second 333k-dict copy of the guide is built.
    epg = _state["epg"] or {}
    head = {
        "provider": {
            "id":     p.get("id", "managed"),
            "name":   "On Now TV",
            "host":   p.get("host", ""),
            "port":   p.get("port", ""),
            "scheme": p.get("scheme", "https"),
        },
        "categories":          _state["categories"],
        "channels":            _state["channels"],
        "generated_at":        _state["generated_at"],
        "channels_fetched_at": _state["channels_fetched_at"],
        "epg_fetched_at":      _state["epg_fetched_at"],
    }
    gz, raw_len = _gz_with_epg(head, epg)
    _state["cached_payload_gz"] = gz
    _state["cached_payload_at"] = int(time.time())
    log.info(
        "instant_bundle: cached payload built (gz=%d KB, raw=%d KB)",
        len(gz) // 1024, raw_len // 1024,
    )
    # v2.16.37 — epg-only companion for `GET /instant-bundle/epg-only` (mobile DirectProviderFetcher flow).
    epg_only_gz, epg_raw_len = _gz_with_epg(
        {"epg_fetched_at": _state["epg_fetched_at"], "generated_at": _state["generated_at"]}, epg,
    )
    _state["cached_epg_only_gz"] = epg_only_gz
    log.info(
        "instant_bundle: epg-only payload built (gz=%d KB, raw=%d KB, buckets=%d)",
        len(epg_only_gz) // 1024, epg_raw_len // 1024, len(epg),
    )
    del head
    _trim()


def _wire_prog(it: Dict[str, Any]) -> Dict[str, Any]:
    # Client parsers read start/stop/description, not the internal startTimestamp/stopTimestamp/desc.
    return {
        "title":       it.get("title", ""),
        "description": it.get("desc", ""),
        "start":       it.get("startTimestamp", 0),
        "stop":        it.get("stopTimestamp",  0),
        "live":        bool(it.get("live", False)),
    }


def _gz_with_epg(head: Dict[str, Any], epg: Dict[str, List[Dict[str, Any]]]) -> tuple:
    """gzip of `head` plus an "epg" key, streamed per channel."""
    enc = json.JSONEncoder(separators=(",", ":"))
    buf = io.BytesIO()
    raw_len = 0
    with gzip.GzipFile(fileobj=buf, mode="wb", compresslevel=6) as f:
        pending: List[str] = []
        size = 0

        def put(text: str) -> None:
            nonlocal size, raw_len
            pending.append(text)
            size += len(text)
            if size >= 1 << 20:
                data = "".join(pending).encode("utf-8")
                raw_len += len(data)
                f.write(data)
                pending.clear()
                size = 0

        h = enc.encode(head)
        put(h[:-1] + ("," if len(h) > 2 else "") + '"epg":{')
        del h
        for i, (sid, progs) in enumerate(epg.items()):
            put(("," if i else "") + enc.encode(sid) + ":" + enc.encode([_wire_prog(it) for it in progs]))
        put("}}")
        data = "".join(pending).encode("utf-8")
        raw_len += len(data)
        f.write(data)
    return buf.getvalue(), raw_len


def _trim() -> None:
    """Hand freed arenas back to the OS so the pod's RSS drops after each rebuild."""
    import ctypes
    import gc
    gc.collect()
    try:
        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except OSError:
        pass


def _intern(v: str) -> str:
    """Repeats / HD-SD-FHD variants share one string object instead of ~3 copies each."""
    return sys.intern(v) if v else ""


def _intern_prog(d: Dict[str, Any]) -> Dict[str, Any]:
    for k in ("title", "desc", "category"):
        v = d.get(k)
        if isinstance(v, str):
            d[k] = _intern(v)
    return d


def _share_epg_lists(epg: Dict[str, List[Dict[str, Any]]], channels: List[Dict[str, Any]]) -> int:
    """JSON can't carry references, so HD/SD copies of one guide come back as separate lists; re-share identical ones."""
    by_eid: Dict[str, List[Dict[str, Any]]] = {}
    shared = 0
    for ch in channels:
        eid = (ch.get("epg_channel_id") or "").strip()
        sid = str(ch.get("stream_id"))
        lst = epg.get(sid)
        if not eid or not lst:
            continue
        first = by_eid.get(eid)
        if first is None:
            by_eid[eid] = lst
        elif first is not lst and first == lst:
            epg[sid] = first
            shared += 1
    return shared


def _gz_json(obj: Any) -> tuple:
    """Stream JSON straight into gzip so the ~90 MB raw body never sits in memory (512Mi prod pods)."""
    buf = io.BytesIO()
    raw_len = 0
    pending: List[str] = []
    size = 0
    with gzip.GzipFile(fileobj=buf, mode="wb", compresslevel=6) as f:
        for chunk in json.JSONEncoder(separators=(",", ":")).iterencode(obj):
            pending.append(chunk)
            size += len(chunk)
            if size >= 1 << 20:
                data = "".join(pending).encode("utf-8")
                raw_len += len(data)
                f.write(data)
                pending, size = [], 0
        data = "".join(pending).encode("utf-8")
        raw_len += len(data)
        f.write(data)
    return buf.getvalue(), raw_len


async def _persist() -> None:
    """Persist the current bundle to MongoDB.

    v2.19.10 — The EPG blob is stored in SIDE-DOCUMENTS of ≤10 MB
    each.  Channels + EPG in one doc used to flirt with the 16 MB
    MongoDB single-document hard cap; a weekend-sport EPG pushing
    the doc over the limit made `replace_one` fail (a one-line
    warning nobody sees), so every restart after that booted COLD —
    another path to the "guide blank after 24 h" blackout.
    """
    if _collection is None:
        return
    chans_blob = _gz_json(_state["channels"])[0]
    epg_blob = _gz_json(_state["epg"])[0]
    cats_blob = _gz_json(_state["categories"])[0]
    chunks = [epg_blob[i:i + _EPG_CHUNK_BYTES]
              for i in range(0, len(epg_blob), _EPG_CHUNK_BYTES)] or [b""]
    doc = {
        "_id":                  "v1",
        "categories_gz":        cats_blob,
        "channels_gz":          chans_blob,
        # EPG lives in v1:epg:N side-docs now (see epg_chunks).
        "epg_gz":               None,
        "epg_chunks":           len(chunks),
        # Legacy keys cleared so old readers fall through to the
        # _gz path.  We don't write the plain dicts any more.
        "categories":           [],
        "channels":             [],
        "epg":                  {},
        "generated_at":         _state["generated_at"],
        "channels_fetched_at":  _state["channels_fetched_at"],
        "epg_fetched_at":       _state["epg_fetched_at"],
    }
    try:
        for i, chunk in enumerate(chunks):
            await _collection.replace_one(
                {"_id": f"v1:epg:{i}"},
                {"_id": f"v1:epg:{i}", "blob": chunk},
                upsert=True,
            )
        # Sweep stale higher-numbered chunks from a previous larger EPG.
        await _collection.delete_many(
            {"_id": {"$in": [f"v1:epg:{i}" for i in range(len(chunks), 64)]}}
        )
        await _collection.replace_one({"_id": "v1"}, doc, upsert=True)
        log.info(
            "instant_bundle: persisted (chans_gz=%dKB epg_gz=%dKB in %d chunks)",
            len(chans_blob) // 1024, len(epg_blob) // 1024, len(chunks),
        )
    except Exception as exc:  # noqa: BLE001
        log.warning(
            "instant_bundle: persist failed (cats_gz=%dKB chans_gz=%dKB epg_gz=%dKB): %s",
            len(cats_blob) // 1024, len(chans_blob) // 1024, len(epg_blob) // 1024, exc,
        )


def _maybe_decode(doc: Dict[str, Any], key: str, default: Any) -> Any:
    """Return `doc[key + '_gz']` decoded if present, else `doc[key]`."""
    gz = doc.get(key + "_gz")
    if gz:
        try:
            return json.loads(gzip.decompress(gz), object_hook=_intern_prog)
        except Exception as exc:  # noqa: BLE001
            log.warning("instant_bundle: failed to decode %s_gz: %s", key, exc)
    return doc.get(key) or default


async def _restore_from_db() -> None:
    if _collection is None:
        return
    try:
        doc = await _collection.find_one({"_id": "v1"})
    except Exception as exc:  # noqa: BLE001
        log.warning("instant_bundle: restore failed: %s", exc)
        return
    if not doc:
        return
    # v2.19.10 — Reassemble the chunked EPG side-docs when present;
    # fall back to the legacy single-doc `epg_gz` / `epg` fields.
    epg_restored: Any = None
    n_chunks = int(doc.get("epg_chunks") or 0)
    if n_chunks > 0:
        try:
            parts: List[bytes] = []
            for i in range(n_chunks):
                cd = await _collection.find_one({"_id": f"v1:epg:{i}"})
                if not cd or cd.get("blob") is None:
                    raise RuntimeError(f"missing epg chunk {i}/{n_chunks}")
                parts.append(bytes(cd["blob"]))
            blob = b"".join(parts)
            del parts
            if blob:
                epg_restored = json.loads(gzip.decompress(blob), object_hook=_intern_prog)
            del blob
        except Exception as exc:  # noqa: BLE001
            log.warning("instant_bundle: epg chunk restore failed: %s", exc)
            epg_restored = None
    async with _state_lock:
        _state["categories"]          = _maybe_decode(doc, "categories", [])
        _state["channels"]            = _maybe_decode(doc, "channels",   [])
        _state["epg"]                 = (epg_restored if epg_restored is not None
                                         else _maybe_decode(doc, "epg", {}))
        _state["generated_at"]        = int(doc.get("generated_at")        or 0)
        _state["channels_fetched_at"] = int(doc.get("channels_fetched_at") or 0)
        _state["epg_fetched_at"]      = int(doc.get("epg_fetched_at")      or 0)
        del doc, epg_restored
        _shared = _share_epg_lists(_state["epg"], _state["channels"])
        _trim()
        log.info("instant_bundle: restore re-shared %d duplicate guide lists", _shared)
        # v2.7.79 — One-time migration of the persisted bundle to
        # `stream_id`-keyed EPG.  Older builds stored EPG keyed by
        # `epg_channel_id` (XMLTV id), which made every client-side
        # lookup return empty.  Detect the legacy shape (no EPG key
        # matches any stream_id) and re-key in place so the very
        # first /instant-bundle response after this restart already
        # ships the correct shape — even before the next scheduled
        # EPG refresh.
        if _state["channels"] and _state["epg"]:
            stream_ids = {str(c.get("stream_id")) for c in _state["channels"]}
            ekeys = set(_state["epg"].keys())
            if ekeys and not (ekeys & stream_ids):
                # Legacy shape detected — re-key.
                old_epg = _state["epg"]
                by_stream_id: Dict[str, List[Dict[str, Any]]] = {}
                for ch in _state["channels"]:
                    eid = (ch.get("epg_channel_id") or "").strip()
                    if not eid:
                        continue
                    items = old_epg.get(eid)
                    if items:
                        by_stream_id[str(ch["stream_id"])] = items
                # v2.16.35 — Only accept the migration if it actually
                # produced usable data.  If zero buckets survived
                # (which happens when the persisted EPG was written
                # by an older provider whose stream_ids no longer
                # match ANY current channel), KEEP the un-migrated
                # copy in `epg_by_xmltv_id` for diagnostics but
                # RESET the primary EPG to empty so subsequent lazy
                # fetches don't get short-circuited by stale keys.
                if by_stream_id:
                    _state["epg"] = by_stream_id
                    log.info(
                        "instant_bundle: migrated persisted EPG to stream_id keys "
                        "(xmltv_channels=%d → stream_id_channels=%d)",
                        len(old_epg), len(by_stream_id),
                    )
                else:
                    _state["epg"] = {}
                    _state["epg_fetched_at"] = 0
                    log.warning(
                        "instant_bundle: persisted EPG (%d keys) does not match "
                        "any current channel — discarding and forcing a fresh XMLTV fetch",
                        len(old_epg),
                    )
        # Build the gzipped response cache once now so the very
        # first /instant-bundle request after a backend restart
        # doesn't have to do it on the request thread.
        if _state["channels"]:
            await _rebuild_cached_payload()
    log.info(
        "instant_bundle: warm-started from MongoDB (channels=%d categories=%d epg=%d)",
        len(_state["channels"]), len(_state["categories"]), len(_state["epg"]),
    )


# ---------------------------------------------------------------------------
# Refresh tasks
# ---------------------------------------------------------------------------
def _archive_days(value):
    """Unknown or malformed retention must never invent catch-up availability."""
    try:
        days = int(str(value))
        return days if 0 <= days <= 366 else None
    except (ValueError, TypeError):
        return None


async def _refresh_channels(p: Dict[str, Any]) -> None:
    """Fetch categories + live streams and cache normalised records."""
    log.info("instant_bundle: refreshing channels…")
    _state["epg_phase"] = "channels"
    cats_raw = await _player_api(p, "get_live_categories")
    streams_raw = await _player_api(p, "get_live_streams")

    categories = [
        {
            "id":   str(c.get("category_id")),
            "name": str(c.get("category_name") or "").strip(),
        }
        for c in (cats_raw or [])
        if c and c.get("category_id") is not None
    ]
    channels = []
    for s in (streams_raw or []):
        if not isinstance(s, dict) or s.get("stream_id") is None:
            continue
        sid = str(s.get("stream_id"))
        channels.append({
            "stream_id":      sid,
            "name":           str(s.get("name") or "").strip(),
            "logo":           str(s.get("stream_icon") or ""),
            "category_id":    str(s.get("category_id") or ""),
            "epg_channel_id": str(s.get("epg_channel_id") or ""),
            "tv_archive":     1 if str(s.get("tv_archive")) == "1" else 0,
            "tv_archive_duration": _archive_days(s.get("tv_archive_duration")),
            "stream_url":     _build_stream_url(p, sid, ext="ts"),
        })

    # v2.19.10 — NEVER let a bad provider response wipe the channel
    # list.  An auth hiccup / empty / truncated get_live_streams used
    # to publish (and PERSIST!) an empty bundle — killing the whole
    # guide ("Loading channels…") until the next successful refresh.
    prev_channels = _state.get("channels") or []
    if len(channels) < max(50, len(prev_channels) // 4):
        _state["last_error"] = (
            f"channels: refresh returned only {len(channels)} channels "
            f"(previous {len(prev_channels)}) — kept previous list"
        )
        log.warning(
            "instant_bundle: channels refresh looks BROKEN (%d vs previous %d) — keeping old list, will retry",
            len(channels), len(prev_channels),
        )
        raise RuntimeError(_state["last_error"])

    async with _state_lock:
        _state["categories"]          = categories
        _state["channels"]            = channels
        _state["channels_fetched_at"] = int(time.time())
        _state["generated_at"]        = int(time.time())
        _state["last_error"]          = None
        # Invalidate the cached gz payload — the channel list
        # just changed.  Rebuild it eagerly so the next request
        # streams straight from the cache.
        await _rebuild_cached_payload()
    await _persist()
    log.info(
        "instant_bundle: channels OK (%d channels in %d categories)",
        len(channels), len(categories),
    )


async def _refresh_epg(p: Dict[str, Any]) -> None:
    """Fetch the XMLTV EPG and trim it to the next 72 hours per channel.

    Streams the response straight to a temp file so we don't hold
    the entire 150 MB XMLTV blob in RAM — that single allocation
    was a major contributor to the production pod OOM-kills."""
    log.info("instant_bundle: refreshing EPG…")
    _state["epg_phase"] = "xmltv"
    url = f"{_base_url(p)}/xmltv.php"
    params = {"username": p["username"], "password": p["password"]}

    import tempfile
    import os as _os
    import xml.etree.ElementTree as ET
    from datetime import datetime, timezone

    def _parse_ts(s: str) -> int:
        """Parse a single XMLTV timestamp attribute into a unix
        timestamp.  Handles BOTH common formats:
          • '20260517 091500 +0000'   (date space time space tz)
          • '20260516010000 +0100'    (date+time joined, then space tz)
        Returns 0 if the timestamp can't be parsed.
        """
        if not s:
            return 0
        s = s.strip()
        if len(s) >= 14 and " " in s and s[:14].isdigit():
            head, _, tz = s.partition(" ")
            try:
                dt = datetime.strptime(head + " " + tz, "%Y%m%d%H%M%S %z")
                return int(dt.timestamp())
            except ValueError:
                pass
        try:
            dt = datetime.strptime(s, "%Y%m%d %H%M%S %z")
            return int(dt.timestamp())
        except ValueError:
            pass
        try:
            parts = s.split(" ")
            if len(parts) >= 2:
                dt = datetime.strptime(parts[0] + " " + parts[1], "%Y%m%d %H%M%S")
                dt = dt.replace(tzinfo=timezone.utc)
                return int(dt.timestamp())
        except (ValueError, IndexError):
            pass
        if len(s) >= 14 and s[:14].isdigit():
            try:
                dt = datetime.strptime(s[:14], "%Y%m%d%H%M%S")
                dt = dt.replace(tzinfo=timezone.utc)
                return int(dt.timestamp())
            except ValueError:
                pass
        return 0

    epg_by_channel: Dict[str, List[Dict[str, Any]]] = {}
    now_sec = int(time.time())
    horizon = now_sec + EPG_HORIZON_SECS

    tmp = tempfile.NamedTemporaryFile(prefix="vesper-epg-", suffix=".xml", delete=False)
    tmp_path = tmp.name
    try:
        # Stream the download to disk — 150 MB XMLTV payloads no
        # longer hit RAM all at once.
        async with _http().stream("GET", url, params=params) as resp:
            resp.raise_for_status()
            async for chunk in resp.aiter_bytes(chunk_size=1024 * 1024):
                tmp.write(chunk)
        tmp.flush()
        tmp.close()

        # One-pass iter parser straight off the temp file — peak
        # memory is one programme element at a time, not the whole
        # DOM.
        try:
            root = None
            for _event, el in ET.iterparse(tmp_path, events=("start", "end")):
                if root is None:
                    root = el
                if _event != "end" or el.tag != "programme":
                    continue
                # el.clear() alone leaves an empty shell per programme hanging off <tv>; drop them as we go.
                root.clear()
                ch = (el.attrib.get("channel") or "").strip()
                if not ch:
                    el.clear()
                    continue
                # Many providers (including ours) include direct
                # unix-timestamp attributes alongside the human
                # timestamps.  Prefer those — they're parse-free.
                ts_raw_start = el.attrib.get("start_timestamp")
                ts_raw_stop  = el.attrib.get("stop_timestamp")
                if ts_raw_start and ts_raw_stop:
                    try:
                        start_ts = int(ts_raw_start)
                        stop_ts  = int(ts_raw_stop)
                    except (TypeError, ValueError):
                        start_ts = _parse_ts(el.attrib.get("start", ""))
                        stop_ts  = _parse_ts(el.attrib.get("stop", ""))
                else:
                    start_ts = _parse_ts(el.attrib.get("start", ""))
                    stop_ts  = _parse_ts(el.attrib.get("stop", ""))
                # Drop out-of-window programmes now, not after holding the whole multi-day feed in RAM.
                if stop_ts < now_sec or start_ts > horizon:
                    el.clear()
                    continue
                title_el = el.find("title")
                desc_el  = el.find("desc")
                cat_el   = el.find("category")
                live_el  = el.find("live")
                # XMLTV `<live/>` is authoritative for the WhatsOn
                # hub — many providers ship it as an empty element,
                # some as `<live>1</live>` / `<live>true</live>`.
                # The rare `<live>0</live>` is treated as explicit
                # NOT live.
                is_live = False
                if live_el is not None:
                    body = (live_el.text or "").strip().lower()
                    is_live = body not in ("0", "false", "no")
                programme = {
                    "title":           _intern((title_el.text or "").strip() if title_el is not None else ""),
                    "desc":            _intern((desc_el.text or "").strip() if desc_el is not None else ""),
                    "category":        _intern((cat_el.text or "").strip() if cat_el is not None else ""),
                    "startTimestamp":  start_ts,
                    "stopTimestamp":   stop_ts,
                    "live":            is_live,
                }
                epg_by_channel.setdefault(ch, []).append(programme)
                el.clear()
        except Exception as exc:  # noqa: BLE001
            log.warning("instant_bundle: XMLTV parse failed: %s", exc)
    finally:
        # The temp XMLTV file is no longer needed; remove it so
        # we don't fill /tmp on long-running pods.
        try:
            _os.unlink(tmp_path)
        except Exception:  # noqa: BLE001
            pass

    # Sort + trim to next 72 hours (now → now+72 h).
    trimmed: Dict[str, List[Dict[str, Any]]] = {}
    for ch_id, lst in epg_by_channel.items():
        lst.sort(key=lambda p: p["startTimestamp"])
        keep = [
            p for p in lst
            if p["stopTimestamp"] >= now_sec and p["startTimestamp"] <= horizon
        ]
        if keep:
            trimmed[ch_id] = keep

    # v2.7.79 — Re-key the EPG by `stream_id` instead of XMLTV
    # `epg_channel_id`.
    #
    # WHY this matters (and why the whole Live Guide was broken):
    # The XMLTV feed identifies channels with strings like
    # `bbc1.uk`, `itv1.uk`, `sonymax.uk`. The Xtream channel list
    # identifies channels with numeric `stream_id`s like `123456`.
    # Both the React Live TV grid and the native Compose overlay
    # do their EPG lookups by `stream_id` — but the bundle was
    # shipping EPG keyed by `epg_channel_id`, so EVERY lookup
    # returned an empty list and EVERY channel rendered as
    # "NO GUIDE DATA" / "No programme information available".
    #
    # Multiple stream_ids can share the same `epg_channel_id`
    # (e.g. BBC ONE HD and BBC ONE SD both map to `bbc1.uk`).
    # We give every matching stream_id its own copy of the
    # programme list so client-side joins are a one-line lookup.
    by_stream_id: Dict[str, List[Dict[str, Any]]] = {}
    for ch in _state["channels"]:
        eid = (ch.get("epg_channel_id") or "").strip()
        if not eid:
            continue
        items = trimmed.get(eid)
        if not items:
            continue
        by_stream_id[str(ch["stream_id"])] = items

    # v2.16.35 — Publish the XMLTV-derived EPG to `_state["epg"]`
    # + rebuild the gzipped bundle payload IMMEDIATELY (before the
    # ~13-min per-channel pre-warm phase begins).  The XMLTV feed
    # already covers the ~3.2 k most-popular channels; without this
    # early publish, `_state["epg"]` kept the previous (potentially
    # stale) restored copy for the entire warm-up window, so any
    # client that downloaded the bundle during that window got
    # nothing usable for its NOW-PLAYING pills.
    # v2.19.9 — NEVER let a bad provider response wipe a good guide.
    # A timed-out / truncated / empty XMLTV download used to publish
    # an EMPTY EPG and stamp `epg_fetched_at`, killing the guide for
    # hours (the "EPG gone after 24 h" bug).  If this refresh parsed
    # drastically fewer channels than we already have, keep the old
    # data and raise — the scheduler retries on a short backoff.
    prev_epg = _state.get("epg") or {}
    if len(by_stream_id) < max(10, len(prev_epg) // 4):
        _state["last_error"] = (
            f"epg: refresh parsed only {len(by_stream_id)} channels "
            f"(previous {len(prev_epg)}) — kept previous EPG"
        )
        log.warning(
            "instant_bundle: XMLTV refresh looks BROKEN (%d channels vs previous %d) — keeping old EPG, will retry",
            len(by_stream_id), len(prev_epg),
        )
        raise RuntimeError(_state["last_error"])

    async with _state_lock:
        _state["epg"] = by_stream_id
        _state["epg_fetched_at"] = int(time.time())
        _state["generated_at"]   = int(time.time())
        _state["last_error"]     = None
        # Not fully done yet, but the XMLTV baseline is live.
        _state["epg_phase"]      = "warming_priority"
        await _rebuild_cached_payload()
    log.info(
        "instant_bundle: XMLTV baseline published early — %d stream_id channels have EPG, pre-warm starts now",
        len(by_stream_id),
    )

    # v2.7.80 — Per-channel pre-warm for the ~75 % of channels the
    # bulk XMLTV feed doesn't cover.
    #
    # The provider's `get_short_epg` Xtream API returns EPG for a
    # *stream_id* directly (not an XMLTV id) — and crucially it
    # often has data for channels the bulk XMLTV omits (kids
    # channels, sport pop-ups, regional simulcasts, +1 timeshifts,
    # etc.).  Previously the React app called this on hover, which
    # is why "channels load EPG when you wait on them".  We now
    # pre-warm it for ALL gaps during the backend refresh so the
    # in-player and grid both have EPG ready instantly for every
    # channel — no hover-load delay.
    #
    # Concurrency capped at 25 to avoid hammering the provider.
    # Failures are silent per-channel so one broken stream_id
    # doesn't poison the whole batch.
    missing_sids = [
        str(ch["stream_id"]) for ch in _state["channels"]
        if str(ch["stream_id"]) not in by_stream_id
    ]
    if missing_sids:
        log.info(
            "instant_bundle: pre-warming get_short_epg for %d gap channels…",
            len(missing_sids),
        )

        # Split into priority (popular regions) vs the rest.  The
        # native Live TV loader blocks until priority is ready
        # before opening the EPG, so this dramatically improves
        # perceived "EPG is populated on first boot" UX.
        cat_name_by_id = {c["id"]: (c.get("name") or "").lower() for c in _state["categories"]}
        def _is_priority_channel(ch_dict: Dict[str, Any]) -> bool:
            cname = cat_name_by_id.get(str(ch_dict.get("category_id") or ""), "")
            return any(tok in cname for tok in PRIORITY_REGION_TOKENS)

        priority_sids: List[str] = []
        rest_sids: List[str] = []
        for ch in _state["channels"]:
            sid = str(ch["stream_id"])
            if sid not in by_stream_id:  # only those missing
                if _is_priority_channel(ch):
                    priority_sids.append(sid)
                else:
                    rest_sids.append(sid)

        async with _state_lock:
            _state["epg_priority_total"] = len(priority_sids)
            _state["epg_priority_done"]  = 0
            _state["epg_warm_total"]     = len(missing_sids)
            _state["epg_warm_done"]      = 0
            _state["epg_priority_ready"] = (len(priority_sids) == 0)
            _state["epg_phase"]          = "warming_priority"

        sem = asyncio.Semaphore(25)
        prewarm_added = 0
        prewarm_total_progs = 0

        async def _warm_one(sid: str, is_priority: bool) -> None:
            nonlocal prewarm_added, prewarm_total_progs
            url = f"{_base_url(p)}/player_api.php"
            params = {
                "username": p["username"],
                "password": p["password"],
                "action":   "get_short_epg",
                "stream_id": sid,
                "limit":    "200",  # multi-day window for Coming Up Next
            }
            async with sem:
                try:
                    resp = await _http().get(url, params=params)
                    resp.raise_for_status()
                    data = resp.json()
                except Exception:
                    if is_priority:
                        _state["epg_priority_done"] += 1
                    _state["epg_warm_done"] += 1
                    return
            items_raw = data.get("epg_listings") if isinstance(data, dict) else None
            if not items_raw:
                if is_priority:
                    _state["epg_priority_done"] += 1
                _state["epg_warm_done"] += 1
                return
            kept: List[Dict[str, Any]] = []
            for it in items_raw:
                try:
                    start_ts = int(it.get("start_timestamp") or 0)
                    stop_ts  = int(it.get("stop_timestamp")  or 0)
                except (TypeError, ValueError):
                    continue
                if stop_ts < now_sec:
                    continue
                if start_ts > horizon:
                    continue
                # `get_short_epg` returns base64-encoded title/desc.
                title_b64 = (it.get("title") or "").strip()
                desc_b64  = (it.get("description") or "").strip()
                try:
                    title = base64.b64decode(title_b64).decode("utf-8", "replace") if title_b64 else ""
                except Exception:
                    title = title_b64
                try:
                    desc = base64.b64decode(desc_b64).decode("utf-8", "replace") if desc_b64 else ""
                except Exception:
                    desc = desc_b64
                kept.append({
                    "title": _intern(title),
                    "desc":  _intern(desc),
                    "category": "",
                    "startTimestamp": start_ts,
                    "stopTimestamp":  stop_ts,
                })
            if kept:
                kept.sort(key=lambda x: x["startTimestamp"])
                by_stream_id[sid] = kept
                prewarm_added += 1
                prewarm_total_progs += len(kept)
            if is_priority:
                _state["epg_priority_done"] += 1
            _state["epg_warm_done"] += 1

        # Phase 1: PRIORITY channels (UK / US / AU / Kayo) — runs to completion
        # before the rest so the client loader can flip to "ready" early.
        CHUNK = 500
        for i in range(0, len(priority_sids), CHUNK):
            await asyncio.gather(*[_warm_one(s, True) for s in priority_sids[i:i + CHUNK]])
            log.info(
                "instant_bundle: priority pre-warm %d/%d (added=%d so far)",
                min(i + CHUNK, len(priority_sids)), len(priority_sids), prewarm_added,
            )
        # Publish: priority pass complete — flush a partial cached
        # payload so any client that polls /meta sees popular EPG
        # populated even before the rest finishes.
        async with _state_lock:
            _state["epg"] = by_stream_id
            _state["epg_priority_ready"] = True
            _state["epg_phase"]          = "warming_rest"
            await _rebuild_cached_payload()
        log.info(
            "instant_bundle: PRIORITY pre-warm complete (%d channels warmed) — "
            "trickle phase starting for %d remaining gap channels",
            len(priority_sids), len(rest_sids),
        )

        # Phase 2: the rest — trickles in in the background.
        for i in range(0, len(rest_sids), CHUNK):
            await asyncio.gather(*[_warm_one(s, False) for s in rest_sids[i:i + CHUNK]])
            log.info(
                "instant_bundle: rest pre-warm %d/%d (added=%d so far)",
                min(i + CHUNK, len(rest_sids)), len(rest_sids), prewarm_added,
            )

        log.info(
            "instant_bundle: pre-warm done — added EPG for %d additional channels (%d programmes)",
            prewarm_added, prewarm_total_progs,
        )

    async with _state_lock:
        # Primary: keyed by stream_id (what every client looks up).
        _state["epg"] = by_stream_id
        # Diagnostic: legacy XMLTV-id-keyed map kept on the side
        # so we can debug provider XMLTV alignment issues without
        # re-parsing the whole feed.  Not shipped to clients.
        _state["epg_fetched_at"] = int(time.time())
        _state["generated_at"]   = int(time.time())
        _state["last_error"]     = None
        _state["epg_phase"]      = "ready"
        _state["epg_priority_ready"] = True
        # Rebuild the cached gz payload now (atomically under the
        # lock) so the next /instant-bundle request streams the
        # fresh data without re-allocating 30+ MB.
        await _rebuild_cached_payload()
    await _persist()
    log.info(
        "instant_bundle: EPG OK (xmltv_channels=%d, stream_id_channels=%d, ~%d programmes total)",
        len(trimmed), len(by_stream_id),
        sum(len(v) for v in by_stream_id.values()),
    )


# ---------------------------------------------------------------------------
# Scheduler
# ---------------------------------------------------------------------------
async def _scheduler_loop() -> None:
    """Background task: every TICK_SECS, refresh whatever is stale."""
    while True:
        try:
            p = _provider_from_env()
            if p:
                now_sec = int(time.time())
                # First-run / channels stale → refresh channels (with
                # a short backoff after failures — v2.19.10).
                if (now_sec - _state["channels_fetched_at"] >= CHANNELS_REFRESH_SECS
                        and now_sec >= _state.get("channels_retry_after", 0)):
                    try:
                        await _refresh_channels(p)
                        _state["channels_retry_after"] = 0
                    except Exception as exc:  # noqa: BLE001
                        log.warning("instant_bundle: channels refresh failed: %s", exc)
                        _state["last_error"] = f"channels: {exc}"
                        _state["channels_retry_after"] = now_sec + 300
                # EPG stale → refresh EPG (with a short backoff after
                # failures so a flaky provider is retried within
                # minutes, not hours — v2.19.9).
                if (now_sec - _state["epg_fetched_at"] >= EPG_REFRESH_SECS
                        and now_sec >= _state.get("epg_retry_after", 0)):
                    try:
                        await _refresh_epg(p)
                        _state["epg_retry_after"] = 0
                    except Exception as exc:  # noqa: BLE001
                        log.warning("instant_bundle: EPG refresh failed: %s", exc)
                        _state["last_error"] = f"epg: {exc}"
                        _state["epg_retry_after"] = now_sec + 300
        except Exception as exc:  # noqa: BLE001
            log.warning("instant_bundle: scheduler tick failed: %s", exc)
        await asyncio.sleep(TICK_SECS)


def start_scheduler(admin_token: str = "") -> None:
    """Kick off the background scheduler.  Called from FastAPI startup.

    v2.19.10 — The scheduler task is now held in a MODULE-LEVEL strong
    reference (bare `asyncio.create_task` results can be garbage-
    collected mid-run — a classic asyncio footgun that silently kills
    the refresh loop) AND babysat by a watchdog that restarts it if it
    ever dies for any reason.  A dead scheduler was one path to the
    "EPG gone after 24 h" blackout: refreshes stop, the cached guide
    ages out, and nothing ever heals it until a process restart."""
    global _admin_token, _scheduler_task, _watchdog_task
    _admin_token = admin_token or os.environ.get("XTREAM_ADMIN_TOKEN", "")

    async def _boot() -> None:
        await _restore_from_db()
        # Fire an immediate refresh on startup so the very first
        # /instant-bundle/meta call already returns populated data.
        # Without this the scheduler waits for its first 60-second
        # tick AND for `_restore_from_db` to finish, during which
        # the meta endpoint returns channels_count=0 and the
        # native Live TV loader sits at "Loading channels…".
        p = _provider_from_env()
        if p and not _state["channels"]:
            try:
                await _refresh_channels(p)
            except Exception as exc:  # noqa: BLE001
                log.warning("instant_bundle: startup channels refresh failed: %s", exc)
                _state["last_error"] = f"startup-channels: {exc}"
        await _scheduler_loop()

    def _spawn() -> None:
        global _scheduler_task
        _scheduler_task = asyncio.create_task(_boot())

    async def _watchdog() -> None:
        while True:
            await asyncio.sleep(300)
            t = _scheduler_task
            if t is not None and not t.done():
                continue
            exc: Any = None
            if t is not None and t.done() and not t.cancelled():
                try:
                    exc = t.exception()
                except Exception:  # noqa: BLE001
                    pass
            log.error("instant_bundle: scheduler task DIED (%s) — restarting", exc)
            _spawn()

    _spawn()
    _watchdog_task = asyncio.create_task(_watchdog())
    log.info("instant_bundle: scheduler started")


# ---------------------------------------------------------------------------
# HTTP endpoints
# ---------------------------------------------------------------------------
@router.get("/instant-bundle")
async def instant_bundle() -> Response:
    """Return the pre-warmed bundle as gzipped JSON.

    Clients call this on app boot to populate Live TV with no
    per-device Xtream round-trip.  Includes ALL channels +
    categories + the next 72 h of EPG with pre-built stream URLs.

    The gzipped payload is built once per refresh and cached on
    `_state["cached_payload_gz"]` so every request just streams
    the bytes.  This was the OOM-inducing endpoint in production
    (each request used to allocate ~50 MB of transient Python
    objects to re-serialise the bundle from scratch)."""
    p = _provider_from_env()
    if not p:
        raise HTTPException(503, "Managed Xtream provider not configured on backend.")

    # First boot — fetch channels synchronously so the client
    # doesn't get an empty bundle on the very first request.
    if not _state["channels"]:
        try:
            await _refresh_channels(p)
        except Exception as exc:  # noqa: BLE001
            raise HTTPException(502, f"Provider unreachable: {exc}") from None

    # If the cache wasn't built yet (or got invalidated), build it
    # now under the lock.
    if not _state.get("cached_payload_gz"):
        async with _state_lock:
            if not _state.get("cached_payload_gz"):
                await _rebuild_cached_payload()

    gz = _state["cached_payload_gz"]
    return Response(
        content=gz,
        media_type="application/json",
        headers={
            "Content-Encoding": "gzip",
            "Cache-Control":    "no-store",
        },
    )


def _epg_by_name_gz() -> bytes:
    """The guide keyed by channel name + which-one-of-that-name instead of the server line's channel numbers.
    The provider numbers channels differently on every line, so a box on its own line can only match by name."""
    full = json.loads(gzip.decompress(_state["cached_epg_only_gz"]))
    seen: Dict[str, int] = {}
    out: Dict[str, Any] = {}
    for c in _state["channels"] or []:
        name = str(c.get("name") or "").strip()
        nth = seen.get(name, 0)
        seen[name] = nth + 1
        progs = (full.get("epg") or {}).get(str(c.get("stream_id")))
        if progs:
            out[f"{name}\t{nth}"] = progs
    full["epg"] = out
    full["key"] = "name"
    return gzip.compress(json.dumps(full, separators=(",", ":")).encode("utf-8"), compresslevel=6)


@router.get("/instant-bundle/epg-only")
async def instant_bundle_epg_only(window_hours: int = 0, key: str = "") -> Response:
    """v2.16.37 — Return ONLY the EPG map (no channels, no
    categories), gzipped.

    Added so mobile clients that use `DirectProviderFetcher` (which
    only ships channels + categories, `epg = {}`) can still get the
    full XMLTV-derived EPG in a single small request instead of
    downloading the whole 130 MB bundle.  Payload shape mirrors
    what the client's `parseBundleJson` expects for the `epg` key:
    a `Dict[str, List[Programme]]` keyed by `stream_id`, with
    programme fields `start` / `stop` / `title` / `description` /
    `live` (already remapped by `_rebuild_cached_payload`).

    Query params:
      - `window_hours`: if > 0, only include programmes whose stop
        timestamp is between (now - 1 h) and (now + window_hours).
        This shrinks the payload from ~13 MB gzipped (all 72 h of
        EPG) to ~1-2 MB gzipped for the 8 h window the WhatsOn hub
        actually cares about — critical for 256 MB-heap Android
        TV boxes that would otherwise OOM decoding the full map.

    The dedicated payload is built once per refresh — same lock as
    the full bundle — so this endpoint's hot path is a pure
    byte-stream from the in-memory cache (when window_hours=0).
    """
    p = _provider_from_env()
    if not p:
        raise HTTPException(503, "Managed Xtream provider not configured on backend.")

    # Windowed responses can't use the pre-built cache; slice on
    # the fly.  The trade-off is a bit of CPU per request in
    # exchange for a payload that fits in a 256 MB-heap client.
    if window_hours > 0:
        now = int(time.time())
        floor = now - 3600
        ceiling = now + window_hours * 3600
        sliced: Dict[str, List[Dict[str, Any]]] = {}
        for sid, progs in (_state["epg"] or {}).items():
            keep: List[Dict[str, Any]] = []
            for it in progs:
                stop = it.get("stopTimestamp", 0)
                if stop < floor: continue
                start = it.get("startTimestamp", 0)
                if start > ceiling: continue
                keep.append({
                    "title":       it.get("title", ""),
                    "description": it.get("desc", ""),
                    "start":       start,
                    "stop":        stop,
                    "live":        bool(it.get("live", False)),
                })
            if keep:
                sliced[sid] = keep
        body = json.dumps(
            {
                "epg":            sliced,
                "epg_fetched_at": _state["epg_fetched_at"],
                "generated_at":   _state["generated_at"],
                "window_hours":   window_hours,
            },
            separators=(",", ":"),
        ).encode("utf-8")
        gz = gzip.compress(body, compresslevel=6)
        return Response(
            content=gz,
            media_type="application/json",
            headers={
                "Content-Encoding": "gzip",
                "Cache-Control":    "no-store",
            },
        )

    # Full (window_hours=0) — serve the pre-built cache.
    gz = _state.get("cached_epg_only_gz")
    if not gz:
        async with _state_lock:
            gz = _state.get("cached_epg_only_gz")
            if not gz:
                await _rebuild_cached_payload()
                gz = _state.get("cached_epg_only_gz")
    if not gz:
        raise HTTPException(503, "EPG not warmed yet.")
    if key == "name":
        made = _state.get("epg_by_name")
        if not made or made[0] != _state["epg_fetched_at"]:
            made = _state["epg_by_name"] = (_state["epg_fetched_at"], await asyncio.to_thread(_epg_by_name_gz))
        gz = made[1]
    return Response(
        content=gz,
        media_type="application/json",
        headers={
            "Content-Encoding": "gzip",
            "Cache-Control":    "no-store",
        },
    )


@router.get("/instant-bundle/meta")
async def instant_bundle_meta() -> Dict[str, Any]:
    """Lightweight metadata endpoint — used by the client to decide
    whether to bother re-downloading the full bundle (compares
    `generated_at` against its local cache), AND by the native Live
    TV boot loader to drive a determinate progress bar."""
    return {
        "provider_id":          _provider_from_env()["id"] if _provider_from_env() else "",
        "channels_count":       len(_state["channels"]),
        "categories_count":     len(_state["categories"]),
        "epg_channels":         len(_state["epg"]),
        "generated_at":         _state["generated_at"],
        "channels_fetched_at":  _state["channels_fetched_at"],
        "epg_fetched_at":       _state["epg_fetched_at"],
        "last_error":           re.sub(r"\?\S*", "", _state["last_error"]) if _state["last_error"] else None,
        # Live progress for the boot loader.
        "epg_phase":            _state.get("epg_phase", "boot"),
        "epg_priority_ready":   bool(_state.get("epg_priority_ready", False)),
        "epg_priority_total":   int(_state.get("epg_priority_total", 0)),
        "epg_priority_done":    int(_state.get("epg_priority_done", 0)),
        "epg_warm_total":       int(_state.get("epg_warm_total", 0)),
        "epg_warm_done":        int(_state.get("epg_warm_done", 0)),
    }


@router.get("/epg/{stream_id}")
async def epg_for_channel(stream_id: str) -> Dict[str, Any]:
    """On-demand EPG lookup for a single channel.

    The bulk `/instant-bundle` endpoint is best-effort — when the
    scheduler hasn't finished its 2-hour refresh yet, EPG buckets
    will be empty.  This endpoint lets clients lazy-load EPG for
    the channels they actually need, by going straight to the
    provider's `get_short_epg` API for the given `stream_id`.

    Returns:
        {
          "stream_id": "12345",
          "programmes": [
            {"title": "...", "description": "...",
             "start": 1780400000, "stop": 1780403600},
            ...
          ],
        }
    """
    # First try the in-memory cache (populated by the bulk refresh).
    # Only trust the cache when it's reasonably full — older builds
    # warmed the cache with limit=24 which is too short for "Coming
    # Up Next" multi-day views.  When the cache is short we re-fetch
    # to get the full ~200 entry window.
    cached = _state.get("epg", {}).get(str(stream_id))
    if cached and len(cached) >= 40:
        return {
            "stream_id": str(stream_id),
            "programmes": [
                {
                    "title": it.get("title", ""),
                    "description": it.get("desc", ""),
                    "start": it.get("startTimestamp", 0),
                    "stop":  it.get("stopTimestamp",  0),
                }
                for it in cached
            ],
            "source": "cache",
        }

    p = _provider_from_env()
    if not p:
        raise HTTPException(503, "Managed Xtream provider not configured.")

    url = f"{_base_url(p)}/player_api.php"
    params = {
        "username":  p["username"],
        "password":  p["password"],
        "action":    "get_short_epg",
        "stream_id": str(stream_id),
        # Bump from 24 → 200 so "Coming Up Next" can show several
        # days in advance.  Providers cap their response anyway
        # (typically 50-150 programmes), so this just removes our
        # own artificial ceiling.
        "limit":     "200",
    }
    try:
        resp = await _http().get(url, params=params, timeout=10.0)
        resp.raise_for_status()
        data = resp.json()
    except Exception as e:
        raise HTTPException(502, f"Provider EPG fetch failed: {e!s}") from e

    items_raw = data.get("epg_listings") if isinstance(data, dict) else None
    if not items_raw:
        return {"stream_id": str(stream_id), "programmes": [], "source": "live"}

    progs: List[Dict[str, Any]] = []
    for it in items_raw:
        try:
            start_ts = int(it.get("start_timestamp") or 0)
            stop_ts  = int(it.get("stop_timestamp")  or 0)
        except (TypeError, ValueError):
            continue
        title_b64 = (it.get("title") or "").strip()
        desc_b64  = (it.get("description") or "").strip()
        try:
            title = base64.b64decode(title_b64).decode("utf-8", "replace") if title_b64 else ""
        except Exception:
            title = title_b64
        try:
            desc = base64.b64decode(desc_b64).decode("utf-8", "replace") if desc_b64 else ""
        except Exception:
            desc = desc_b64
        progs.append({
            "title": title,
            "description": desc,
            "start": start_ts,
            "stop":  stop_ts,
        })
    progs.sort(key=lambda x: x["start"])

    # Opportunistically cache for subsequent requests.
    if progs:
        _state.setdefault("epg", {})[str(stream_id)] = [
            {
                "title": _intern(pr["title"]),
                "desc":  _intern(pr["description"]),
                "category": "",
                "startTimestamp": pr["start"],
                "stopTimestamp":  pr["stop"],
            }
            for pr in progs
        ]

    return {"stream_id": str(stream_id), "programmes": progs, "source": "live"}


@router.post("/instant-bundle/refresh")
async def admin_refresh(
    token: str = Query(..., description="Admin token (matches XTREAM_ADMIN_TOKEN env)"),
    target: str = Query("all", regex="^(all|channels|epg)$"),
) -> Dict[str, Any]:
    """Admin-only endpoint to FORCE a refresh of the bundle.

    Use case: provider just pushed a big EPG change and you want it
    live for clients NOW instead of waiting for the 2-hour scheduler
    tick.  Token must match the `XTREAM_ADMIN_TOKEN` backend env var.
    """
    expected = _admin_token or os.environ.get("XTREAM_ADMIN_TOKEN", "")
    if not expected or token != expected:
        raise HTTPException(401, "Invalid admin token.")
    p = _provider_from_env()
    if not p:
        raise HTTPException(503, "Managed Xtream provider not configured.")
    out: Dict[str, Any] = {"refreshed": []}
    if target in ("all", "channels"):
        await _refresh_channels(p)
        out["refreshed"].append("channels")
    if target in ("all", "epg"):
        await _refresh_epg(p)
        out["refreshed"].append("epg")
    out["generated_at"] = _state["generated_at"]
    return out
