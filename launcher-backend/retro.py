"""Retro games library: the admin drops game files in, every box reads the list and downloads a game the first time it is played."""
from __future__ import annotations

import asyncio
import difflib
import io
import json
import re
import time
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from threading import RLock

from fastapi import APIRouter, Body, Depends, File, HTTPException, UploadFile
from fastapi.responses import FileResponse

SYSTEMS = {".sfc": "snes", ".smc": "snes", ".nes": "nes"}
THUMBS = {"snes": "Nintendo_-_Super_Nintendo_Entertainment_System", "nes": "Nintendo_-_Nintendo_Entertainment_System"}
REGIONS = {"u": "USA", "usa": "USA", "e": "Europe", "europe": "Europe", "j": "Japan", "japan": "Japan", "ue": "USA, Europe", "w": "World", "world": "World"}
MAX_ROM = 64 * 1024 * 1024
_lock = RLock()
_dir: Path = Path(".")


def _file() -> Path:
    return _dir / "games.json"


def _load() -> list[dict]:
    try:
        return json.loads(_file().read_text())
    except (OSError, ValueError):
        return []


def _save(games: list[dict]) -> None:
    tmp = _file().with_suffix(".tmp")
    tmp.write_text(json.dumps(games, indent=1))
    tmp.replace(_file())


def _public(g: dict) -> dict:
    out = {k: g[k] for k in ("id", "title", "sys", "file", "size", "added") if k in g}
    if g.get("players"):
        out["players"] = g["players"]
    out["rom"] = f"retro/rom/{g['id']}"
    out["cover"] = f"retro/cover/{g['id']}?v={g['cover_at']}" if g.get("cover_at") else None
    return out


def title_of(stem: str) -> str:
    """'Legend of Zelda, The_ A Link to the Past (USA) [!]' -> 'The Legend of Zelda: A Link to the Past'."""
    t = re.sub(r"\s*[\(\[][^\)\]]*[\)\]]", "", stem).strip()
    m = re.match(r"^(.*?), (The|A|An)\b(.*)$", t)
    if m:
        t = f"{m.group(2)} {m.group(1)}{m.group(3)}"
    t = re.sub(r"\s*(_ | - )\s*", ": ", t).replace("_", " ")
    return re.sub(r"\s+", " ", t).strip() or "Untitled"


def _cover_names(stem: str) -> list[str]:
    """The names this game's box art is likely filed under (No-Intro naming)."""
    tags = [x.strip().lower() for x in re.findall(r"\(([^\)]*)\)", stem)]
    base = re.sub(r"\s*[\(\[][^\)\]]*[\)\]]", "", stem).strip().replace("_ ", " - ")
    base = re.sub(r'[&*/:`<>?\\|"]', "_", base)
    first = [REGIONS[x] for x in tags if x in REGIONS]
    order = first + [r for r in ("USA", "USA, Europe", "Europe", "World", "Japan") if r not in first]
    return [f"{base} ({r})" for r in order]


def _get(url: str, timeout: int = 20) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "onnow-launcher"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def _art_index(sys: str) -> list[str]:
    """Every box-art name for a console, kept for a week."""
    f = _dir / f"art-index-{sys}.json"
    if f.is_file() and time.time() - f.stat().st_mtime < 7 * 86400:
        return json.loads(f.read_text())
    tree = json.loads(_get(f"https://api.github.com/repos/libretro-thumbnails/{THUMBS[sys]}/git/trees/master?recursive=1", 40))
    names = [t["path"][len("Named_Boxarts/"):-4] for t in tree.get("tree", []) if t["path"].startswith("Named_Boxarts/") and t["path"].endswith(".png")]
    if names:
        f.write_text(json.dumps(names))
    return names


def find_cover(sys: str, stem: str) -> bytes | None:
    """Original box art for a game, as JPEG bytes, or None."""
    from PIL import Image

    def grab(name: str) -> bytes | None:
        try:
            raw = _get(f"https://raw.githubusercontent.com/libretro-thumbnails/{THUMBS[sys]}/master/Named_Boxarts/{urllib.parse.quote(name)}.png")
            if len(raw) < 400 and raw.endswith(b".png"):  # an alias: the file only holds the name of the real picture
                raw = _get(f"https://raw.githubusercontent.com/libretro-thumbnails/{THUMBS[sys]}/master/Named_Boxarts/{urllib.parse.quote(Path(raw.decode()).name)}")
            im = Image.open(io.BytesIO(raw)).convert("RGB")
            im.thumbnail((640, 640))
            out = io.BytesIO()
            im.save(out, "JPEG", quality=88)
            return out.getvalue()
        except Exception:  # noqa: BLE001
            return None

    names = _cover_names(stem)
    try:
        index = _art_index(sys)
    except Exception:  # noqa: BLE001
        index = []
    if not index:
        return next((got for got in (grab(n) for n in names[:3]) if got), None)
    known = set(index)
    hit = next((n for n in names if n in known), None)
    if not hit:
        norm = lambda s: re.sub(r"[^a-z0-9]+", " ", re.sub(r"\s*\([^\)]*\)", "", s).lower()).strip()  # noqa: E731
        want = norm(names[0])
        by: dict[str, list[str]] = {}
        for n in index:
            by.setdefault(norm(n), []).append(n)
        same = by.get(want) or next((by[c] for c in difflib.get_close_matches(want, list(by), n=1, cutoff=0.88)), [])
        same.sort(key=lambda n: (0 if "(USA" in n else 1 if "(Europe" in n or "(World" in n else 2, len(n)))
        return next((got for got in (grab(n) for n in same[:3]) if got), None)
    return grab(hit)


def _roms_in(z: zipfile.ZipFile, depth: int = 0):
    """Every game file in a zip, looking inside zips within it too. Yields (name, bytes)."""
    for info in z.infolist():
        if info.is_dir() or info.file_size > MAX_ROM * 4:
            continue
        ext = Path(info.filename).suffix.lower()
        if ext in SYSTEMS and info.file_size <= MAX_ROM:
            yield Path(info.filename).name, z.read(info)
        elif ext == ".zip" and depth < 2:
            try:
                with zipfile.ZipFile(io.BytesIO(z.read(info))) as inner:
                    yield from _roms_in(inner, depth + 1)
            except zipfile.BadZipFile:
                yield Path(info.filename).name, None
        else:
            yield Path(info.filename).name, None


def _import(path: Path, name: str) -> dict:
    found: list[tuple[str, bytes]] = []
    ignored = 0
    if Path(name).suffix.lower() == ".zip":
        try:
            with zipfile.ZipFile(path) as z:
                for n, data in _roms_in(z):
                    if data is None:
                        ignored += 1
                    else:
                        found.append((n, data))
        except zipfile.BadZipFile:
            raise HTTPException(400, f"{name}: this zip file is damaged")
        if not found:
            raise HTTPException(400, f"{name}: no Super Nintendo or NES games inside this zip")
    elif Path(name).suffix.lower() in SYSTEMS:
        found.append((name, path.read_bytes()))
    else:
        raise HTTPException(400, f"{name}: only Super Nintendo (.sfc .smc) and NES (.nes) games, or zips of them, can be added for now")
    # The same game in several regions: keep one, American first.
    found.sort(key=lambda f: (0 if re.search(r"\((U|USA)[\),]", f[0]) else 1 if re.search(r"\((E|Europe|W|World|UE)[\),]", f[0]) else 2, f[0].lower()))
    (_dir / "roms").mkdir(parents=True, exist_ok=True)
    added, seen = [], set()
    with _lock:
        games = {g["id"]: g for g in _load()}
        for n, data in found:
            stem, ext = Path(n).stem, Path(n).suffix.lower()
            sys, title = SYSTEMS[ext], title_of(stem)
            gid = f"{sys}-" + (re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")[:50] or "game")
            if gid in seen or len(data) < 16 * 1024:
                ignored += 1
                continue
            seen.add(gid)
            old = games.get(gid) or {}
            fname = f"{gid}{ext}"
            if old.get("file") and old["file"] != fname:
                (_dir / "roms" / old["file"]).unlink(missing_ok=True)
            (_dir / "roms" / fname).write_bytes(data)
            games[gid] = {**old, "id": gid, "title": old.get("title") or title, "sys": sys, "file": fname, "size": len(data), "added": int(time.time()), "source": stem}
            added.append(games[gid])
        _save(list(games.values()))
    return {"games": added, "ignored": ignored}


_filling = False


async def fill_covers() -> None:
    """Looks up box art for every game still without it, one at a time, in the background."""
    global _filling
    if _filling:
        return
    _filling = True
    try:
        while True:
            g = next((g for g in _load() if not g.get("cover_at") and not g.get("cover_tried")), None)
            if not g:
                return
            art = await asyncio.to_thread(find_cover, g["sys"], g.get("source") or g["title"])
            if art:
                _set_cover(g["id"], art)
            else:
                with _lock:
                    games = _load()
                    for x in games:
                        if x["id"] == g["id"]:
                            x["cover_tried"] = int(time.time())
                    _save(games)
    finally:
        _filling = False


async def add_file(path: Path, name: str) -> dict:
    """Take one uploaded file (a game file, or a zip holding any number of them) into the library; box art follows in the background."""
    out = await asyncio.to_thread(_import, path, name)
    asyncio.get_running_loop().create_task(fill_covers())
    return out


def _set_cover(gid: str, jpeg: bytes) -> None:
    (_dir / "covers" / f"{gid}.jpg").write_bytes(jpeg)
    with _lock:
        games = _load()
        for g in games:
            if g["id"] == gid:
                g["cover_at"] = int(time.time())
        _save(games)


def make_router(data_dir: Path, require_admin) -> APIRouter:
    global _dir
    _dir = data_dir / "retro"
    (_dir / "roms").mkdir(parents=True, exist_ok=True)
    (_dir / "covers").mkdir(parents=True, exist_ok=True)
    r = APIRouter()
    admin = [Depends(require_admin)]

    def find(gid: str) -> dict:
        g = next((g for g in _load() if g["id"] == gid), None)
        if not g:
            raise HTTPException(404, "No such game")
        return g

    @r.get("/api/launcher/retro/games")
    def games() -> dict:
        return {"games": [_public(g) for g in sorted(_load(), key=lambda g: g["title"].lower())]}

    @r.get("/api/launcher/retro/rom/{gid}")
    def rom(gid: str):
        g = find(gid)
        f = _dir / "roms" / g["file"]
        if not f.is_file():
            raise HTTPException(404, "Game file missing")
        return FileResponse(f, media_type="application/octet-stream", filename=g["file"])

    @r.get("/api/launcher/retro/cover/{gid}")
    def cover(gid: str):
        f = _dir / "covers" / f"{find(gid)['id']}.jpg"
        if not f.is_file():
            raise HTTPException(404, "No cover")
        return FileResponse(f, media_type="image/jpeg", headers={"Cache-Control": "public, max-age=86400"})

    @r.get("/api/admin/retro/games", dependencies=admin)
    def admin_games() -> dict:
        games = sorted(_load(), key=lambda g: (g["sys"], g["title"].lower()))
        waiting = sum(1 for g in games if not g.get("cover_at") and not g.get("cover_tried"))
        return {"games": games, "total_bytes": sum(g.get("size", 0) for g in games), "finding_art": waiting}

    @r.post("/api/admin/retro/games/{gid}", dependencies=admin)
    def edit(gid: str, body: dict = Body(...)) -> dict:
        find(gid)
        with _lock:
            games = _load()
            for g in games:
                if g["id"] == gid:
                    if str(body.get("title") or "").strip():
                        g["title"] = str(body["title"]).strip()[:80]
                    if "players" in body:
                        g["players"] = max(1, min(4, int(body["players"] or 1)))
            _save(games)
        return find(gid)

    @r.post("/api/admin/retro/games/{gid}/cover", dependencies=admin)
    async def upload_cover(gid: str, file: UploadFile = File(...)) -> dict:
        from PIL import Image
        find(gid)
        raw = await file.read()
        if len(raw) > 12 * 1024 * 1024:
            raise HTTPException(400, "That picture is too big (12 MB at most)")
        try:
            im = Image.open(io.BytesIO(raw)).convert("RGB")
        except Exception:  # noqa: BLE001
            raise HTTPException(400, "That file is not a picture")
        im.thumbnail((640, 640))
        out = io.BytesIO()
        im.save(out, "JPEG", quality=88)
        _set_cover(gid, out.getvalue())
        return find(gid)

    @r.post("/api/admin/retro/games/{gid}/find-cover", dependencies=admin)
    async def refind(gid: str) -> dict:
        g = find(gid)
        art = await asyncio.to_thread(find_cover, g["sys"], g.get("source") or g["title"])
        if not art:
            raise HTTPException(404, "No box art found for this game. Upload a picture instead.")
        _set_cover(gid, art)
        return find(gid)

    @r.delete("/api/admin/retro/games/{gid}", dependencies=admin)
    def delete(gid: str) -> dict:
        g = find(gid)
        with _lock:
            _save([x for x in _load() if x["id"] != gid])
        (_dir / "roms" / g["file"]).unlink(missing_ok=True)
        (_dir / "covers" / f"{gid}.jpg").unlink(missing_ok=True)
        return {"ok": True}

    return r
