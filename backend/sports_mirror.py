"""When this server can't get scores itself, answer the same Sports Hub request from the second deployment."""
import json
import logging
import os
import time

import httpx
from fastapi import HTTPException, Request, Response
from fastapi.routing import APIRoute

log = logging.getLogger("sportshub")
MIRROR = os.environ.get("SPORTS_MIRROR_URL", "https://rebrand-app-5.emergent.host").rstrip("/")
_HEADER = "x-sports-mirror"
_down_until = 0.0


def _blank(path: str, body: bytes) -> bool:
    if path.endswith("/live"):
        return b'"status":"unavailable"' in body
    if path.endswith("/myteams"):
        try:
            d = json.loads(body)
            return not (d.get("live") or d.get("upcoming") or d.get("recent"))
        except ValueError:
            return False
    return False


async def _mirrored(request: Request):
    host = (request.headers.get("host") or "").lower()
    if not MIRROR or request.headers.get(_HEADER) or host in MIRROR.lower():
        return None
    try:
        async with httpx.AsyncClient(timeout=25) as c:
            r = await c.get(MIRROR + request.url.path, params=dict(request.query_params), headers={_HEADER: "1"})
        if r.status_code != 200 or _blank(request.url.path, r.content):
            return None
        return Response(r.content, media_type="application/json", headers={"x-sports-source": "mirror"})
    except Exception as e:  # noqa: BLE001
        log.warning("sports mirror failed for %s: %s", request.url.path, type(e).__name__)
        return None


class MirrorRoute(APIRoute):
    def get_route_handler(self):
        direct = super().get_route_handler()

        async def handler(request: Request):
            global _down_until
            path = request.url.path
            # While this server is known to be cut off, don't make viewers wait for it to fail again.
            if time.time() < _down_until and path.endswith("/live"):
                got = await _mirrored(request)
                if got is not None:
                    return got
            failure = None
            resp = None
            try:
                resp = await direct(request)
                if not _blank(path, getattr(resp, "body", b"")):
                    return resp
            except HTTPException as e:
                if e.status_code != 502:
                    raise
                failure = e
            if path.endswith("/live"):
                _down_until = time.time() + 300
            got = await _mirrored(request)
            if got is not None:
                return got
            if failure is not None:
                raise failure
            return resp

        return handler
