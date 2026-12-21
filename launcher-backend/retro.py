"""Retro games library: the admin drops game files in, every box reads the list and downloads a game the first time it is played."""
from __future__ import annotations

import asyncio
import difflib
import io
import json
import os
import threading
import re
import shutil
import subprocess
import time
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from threading import RLock

from fastapi import APIRouter, Body, Depends, File, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse, Response

SYSTEMS = {".sfc": "snes", ".smc": "snes", ".nes": "nes", ".gb": "gb", ".gbc": "gbc", ".gba": "gba", ".md": "md", ".gen": "md", ".smd": "md",
           ".sms": "sms", ".gg": "gg", ".a26": "atari", ".n64": "n64", ".z64": "n64", ".v64": "n64",
           ".nds": "nds", ".cso": "psp", ".cdi": "dc", ".pbp": "ps1"}
UNMARKED = {".bin", ".chd", ".iso", ".img"}  # could be several consoles: read from the file itself where it says, otherwise the admin says which one
BIG = {"ps1", "sat", "dc", "psp", "nds"}  # disc and large-cartridge consoles: never held in memory, moved straight into the library
MAX_BIG = 3 * 1024 * 1024 * 1024
THUMBS = {"snes": "Nintendo_-_Super_Nintendo_Entertainment_System", "nes": "Nintendo_-_Nintendo_Entertainment_System", "gb": "Nintendo_-_Game_Boy",
          "gbc": "Nintendo_-_Game_Boy_Color", "gba": "Nintendo_-_Game_Boy_Advance", "md": "Sega_-_Mega_Drive_-_Genesis", "sms": "Sega_-_Master_System_-_Mark_III",
          "gg": "Sega_-_Game_Gear", "atari": "Atari_-_2600", "n64": "Nintendo_-_Nintendo_64", "ps1": "Sony_-_PlayStation", "sat": "Sega_-_Saturn",
          "dc": "Sega_-_Dreamcast", "psp": "Sony_-_PlayStation_Portable", "nds": "Nintendo_-_Nintendo_DS", "arcade": "FBNeo_-_Arcade_Games"}
MIN_ROM = {"atari": 1024, "gb": 8 * 1024, "gbc": 8 * 1024, "sms": 8 * 1024, "gg": 8 * 1024}
REGIONS = {"u": "USA", "usa": "USA", "e": "Europe", "europe": "Europe", "j": "Japan", "japan": "Japan", "ue": "USA, Europe", "w": "World", "world": "World"}
MAX_ROM = 64 * 1024 * 1024
ART_V = 2  # raise to make every game look its pictures up again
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
    out["snap"] = f"retro/snap/{g['id']}?v={g['snap_at']}" if g.get("snap_at") else None
    for k in ("genre", "year", "maker", "needs", "hidden", "core"):
        if g.get(k):
            out[k] = g[k]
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


def _meta(sys: str, kind: str) -> dict:
    """Genre or release year for every game of a console (libretro database), kept for a month."""
    f = _dir / f"meta-{kind}-{sys}.json"
    if f.is_file() and time.time() - f.stat().st_mtime < 30 * 86400:
        return json.loads(f.read_text())
    raw = _get(f"https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/{kind}/{urllib.parse.quote(THUMBS[sys].replace('_', ' '))}.dat", 40).decode("utf-8", "replace")
    out = dict(re.findall(r'(?:comment|name) "([^"]+)"\s+' + kind + r' "([^"]+)"', raw))
    if out:
        f.write_text(json.dumps(out))
    return out


def _picture(sys: str, folder: str, name: str, size: int) -> bytes | None:
    from PIL import Image
    base = f"https://raw.githubusercontent.com/libretro-thumbnails/{THUMBS[sys]}/master/{folder}/"
    try:
        raw = _get(base + urllib.parse.quote(re.sub(r'[&*/:`<>?\\|"]', "_", name)) + ".png")
        if len(raw) < 400 and raw.endswith(b".png"):  # an alias: the file only holds the name of the real picture
            raw = _get(base + urllib.parse.quote(Path(raw.decode()).name))
        im = Image.open(io.BytesIO(raw)).convert("RGB")
        if im.width < size // 2:
            im = im.resize((im.width * 2, im.height * 2), Image.NEAREST)
        im.thumbnail((size, size))
        out = io.BytesIO()
        im.save(out, "JPEG", quality=88)
        return out.getvalue()
    except Exception:  # noqa: BLE001
        return None


def find_art(sys: str, stem: str) -> dict:
    """Original box art, a gameplay picture, genre and year for a game; whatever can be found."""
    names = _cover_names(stem)
    if sys == "arcade":   # arcade pictures are filed under the game's full title
        names = [re.sub(r'[&*/:`<>?\\|"]', "_", stem)] + names
    try:
        index = _art_index(sys)
    except Exception:  # noqa: BLE001
        index = []
    known = set(index)
    tries = [n for n in names if n in known] if index else names[:3]
    if index and not tries:
        norm = lambda s: re.sub(r"[^a-z0-9]+", " ", re.sub(r"\s*\([^\)]*\)", "", s).lower()).strip()  # noqa: E731
        want = norm(names[0])
        by: dict[str, list[str]] = {}
        for n in index:
            by.setdefault(norm(n), []).append(n)
        tries = by.get(want) or next((by[c] for c in difflib.get_close_matches(want, list(by), n=1, cutoff=0.88)), [])
        tries.sort(key=lambda n: (0 if "(USA" in n else 1 if "(Europe" in n or "(World" in n else 2, len(n)))
    out: dict = {}
    for n in tries[:3]:
        cover = _picture(sys, "Named_Boxarts", n, 640)
        if cover:
            out = {"cover": cover, "name": n}
            break
    for n in ([out["name"]] if out else []) + tries[:3] + names[:2]:
        if "snap" not in out:
            snap = _picture(sys, "Named_Snaps", n, 512)
            if snap:
                out["snap"] = snap
        for kind, key in (("genre", "genre"), ("releaseyear", "year")):
            if key not in out:
                try:
                    v = _meta(sys, kind).get(n)
                except Exception:  # noqa: BLE001
                    v = None
                if v:
                    out[key] = v.split("/")[0].strip() if key == "genre" else v[:4]
    return out


def _apply_art(gid: str, art: dict) -> None:
    for folder, key in (("covers", "cover"), ("snaps", "snap")):
        if art.get(key):
            (_dir / folder).mkdir(parents=True, exist_ok=True)
            (_dir / folder / f"{gid}.jpg").write_bytes(art[key])
    with _lock:
        games = _load()
        for g in games:
            if g["id"] == gid:
                now = int(time.time())
                if art.get("cover"):
                    g["cover_at"] = now
                if art.get("snap"):
                    g["snap_at"] = now
                for k in ("genre", "year"):
                    if art.get(k):
                        g[k] = art[k]
                g["art_v"] = ART_V
        _save(games)


def _sniff(src, ext: str) -> str:
    """Which console a file is for, read from the disc or cartridge header. Empty when the file does not say."""
    if isinstance(src, Path):
        with src.open("rb") as f:
            head = f.read(1 << 20)
            if ext == ".chd":
                # A compressed disc: only a Dreamcast GD-ROM is marked as such. A plain CD could be PlayStation or Saturn.
                if head[:8] != b"MComprHD" or int.from_bytes(head[12:16], "big") != 5:
                    return ""
                off = int.from_bytes(head[48:56], "big")
                for _ in range(64):
                    if not off:
                        break
                    f.seek(off)
                    entry = f.read(16)
                    if len(entry) < 16:
                        break
                    if entry[:4] == b"CHGD":
                        return "dc"
                    off = int.from_bytes(entry[8:16], "big")
                return ""
    else:
        head = src[: 1 << 20]
    if b"SEGA SEGAKATANA" in head:
        return "dc"
    if b"SEGA SEGASATURN" in head:
        return "sat"
    if b"PSP GAME" in head:
        return "psp"
    if b"PLAYSTATION" in head:
        return "ps1"
    if ext == ".bin" and b"SEGA" in head[0x100:0x110] and b"32X" not in head[0x100:0x110]:
        return "md"
    return ""


def _sys_of(name: str, src, loose: str) -> str:
    ext = Path(name).suffix.lower()
    return SYSTEMS.get(ext) or (ext in UNMARKED and (_sniff(src, ext) or loose)) or ""


def _roms_in(z: zipfile.ZipFile, depth: int = 0, loose: str = ""):
    """Every game file in a zip, looking inside zips within it too. Yields (name, bytes), or (name, Path) for a game too big to hold in memory."""
    for info in z.infolist():
        if info.is_dir():
            continue
        ext, base = Path(info.filename).suffix.lower(), Path(info.filename).name
        if (ext in SYSTEMS or ext in UNMARKED) and info.file_size <= MAX_ROM:
            yield base, z.read(info)
        elif (SYSTEMS.get(ext) in BIG or ext in UNMARKED) and info.file_size <= MAX_BIG:
            (_dir / "tmp").mkdir(parents=True, exist_ok=True)
            out = _dir / "tmp" / f"{time.time_ns()}{ext}"
            with z.open(info) as i, out.open("wb") as o:
                shutil.copyfileobj(i, o, 1 << 20)
            yield base, out
        elif ext == ".zip" and depth < 2 and info.file_size <= MAX_ROM * 4:
            try:
                with zipfile.ZipFile(io.BytesIO(z.read(info))) as inner:
                    yield from _roms_in(inner, depth + 1, loose)
            except zipfile.BadZipFile:
                yield base, None
        else:
            yield base, None


def _unpack(path: Path, name: str, why: str):
    """Opens an archive with 7-Zip. Gives (game files as (name, Path), how many other files were skipped)."""
    tool = shutil.which("7z") or shutil.which("7za") or shutil.which("7zz")
    head = path.open("rb").read(8)
    kind = "a 7z file" if head[:2] == b"7z" else "a rar file" if head[:4] == b"Rar!" else "a zip file" if head[:2] == b"PK" else "not an archive this library can open"
    if not tool:
        raise HTTPException(400, f"{name}: could not be opened ({why or kind}). This server has no 7-Zip to try it another way: unpack it on your computer and add the game file itself, or zip it again with the normal zip method")
    out = _dir / "tmp" / f"x{time.time_ns()}"
    out.mkdir(parents=True, exist_ok=True)
    r = subprocess.run([tool, "x", "-y", "-bd", f"-o{out}", str(path)], capture_output=True, text=True, timeout=1800)
    found, ignored = [], 0
    if r.returncode > 1:   # 7-Zip hit an error: whatever it wrote may be cut short, so none of it is kept
        shutil.rmtree(out, ignore_errors=True)
        last = [x for x in (r.stderr or r.stdout).splitlines() if x.strip() and "ERROR" in x.upper()][:1] or [""]
        raise HTTPException(400, f"{name}: could not be opened. It is {kind}, {path.stat().st_size / 1048576:.1f} MB as received here. Reason given: {'; '.join(x for x in (why, last[0][:160]) if x) or 'the archive is incomplete'}. If the size is smaller than the file on your computer, the upload was cut short: add it again")
    for p in sorted(out.rglob("*")):
        if not p.is_file():
            continue
        ext = p.suffix.lower()
        if (ext in SYSTEMS or ext in UNMARKED) and p.stat().st_size <= (MAX_BIG if (SYSTEMS.get(ext) in BIG or ext in UNMARKED) else MAX_ROM):
            keep = _dir / "tmp" / f"{time.time_ns()}{ext}"
            shutil.move(str(p), str(keep))
            found.append((p.name, keep))
        else:
            ignored += 1
    shutil.rmtree(out, ignore_errors=True)
    return found, ignored


# The box has two arcade players. "mame2003" plays the classic MAME 0.78 collection (the one most arcade packs are); "fbneo" plays
# FinalBurn Neo's own, newer sets. The same game is often a different zip in each, so every zip is matched to the player it fits.
ARCADE_CORES = ("mame2003", "fbneo")
_arc_sets: dict[str, dict] = {}
_arc_crc: dict[str, dict] = {}
DAT_V = 4   # raised when the arcade lists or the way zips are matched to them change: games already in the library are then checked again


def _sets(core: str) -> dict:
    """Every set one arcade player knows: name -> [full title, year, maker, sets it also needs, is a system file, is a variant, its own chips, chips shared with its parent]."""
    if core not in _arc_sets:
        try:
            _arc_sets[core] = json.loads(Path(__file__).with_name(f"{core}.json").read_text())
        except (OSError, ValueError):
            _arc_sets[core] = {}
    return _arc_sets[core]


def _by_chip(core: str) -> dict:
    """Which of a player's sets each chip (by its checksum) belongs to."""
    if core not in _arc_crc:
        idx: dict[str, list[str]] = {}
        for n, v in _sets(core).items():
            for c in v[6].split():
                idx.setdefault(c, []).append(n)
        _arc_crc[core] = idx
    return _arc_crc[core]


def _identify(path: Path, stem: str) -> tuple[str, str, bool, bool]:
    """Which arcade set a zip really is and which player it fits, judged by the chips inside it rather than its file name alone.
    Returns (player, set name, all of the set's own chips are there, the parent's chips are in the zip too); player is "" when neither has anything like it."""
    try:
        with zipfile.ZipFile(path) as z:
            have = {f"{i.CRC:08x}" for i in z.infolist() if not i.is_dir()}
    except (zipfile.BadZipFile, OSError):
        return "", "", False, False
    best, key = ("", ""), None
    for rank, core in enumerate(ARCADE_CORES):
        sets = _sets(core)
        cand = {n for c in have for n in _by_chip(core).get(c, ())}
        if stem in sets:
            cand.add(stem)
        for n in cand:
            own, merged = sets[n][6].split(), sets[n][7].split()
            hit, shared = sum(1 for c in own if c in have), sum(1 for c in merged if c in have)
            whole = hit == len(own) and hit + shared > 0
            cover = (hit + shared) / max(1, len(own) + len(merged))
            k = (whole, cover >= 1.0, n == stem, cover, -rank, not sets[n][5], n)
            if key is None or k > key:
                best, key = (core, n), k
    if key is None:
        return "", "", False, False
    if key[0]:
        return best[0], best[1], True, key[1]
    # Nothing fits exactly. Trust the file's own name if a player knows it (system files differ a lot between versions), else take a near match.
    for core in ARCADE_CORES:
        if stem in _sets(core):
            return core, stem, bool(_sets(core)[stem][4]), False
    return (best[0], best[1], False, False) if key[3] >= 0.8 else ("", "", False, False)


def _arcade_entry(stem: str, core: str = "", whole: bool = True) -> dict:
    """What the library says about an arcade set: its real title and year, what else it needs, which player runs it, and whether boxes can play it."""
    info = _sets(core).get(stem) if core else None
    if not info:
        return {"title": f"{stem} (not supported by the arcade player)", "source": stem, "unsupported": True, "art_v": ART_V, "dat_v": DAT_V}
    full, year, maker, needs, bios, clone = info[:6]
    out = {"title": (full if clone else re.sub(r"\s*\([^\)]*\)\s*$", "", full) or full)[:80], "source": full, "needs": needs, "core": core, "dat_v": DAT_V}
    if year.isdigit():
        out["year"] = year
    if maker:
        out["maker"] = maker
    if not whole:
        out["odd"] = True   # some of its chips differ from what the player expects: it may not start
    if len(info) > 8 and info[8]:
        out["rough"] = True   # the player itself lists this game as not working properly
    if bios:
        out.update(hidden=True, art_v=ART_V)   # a system file other games need: fetched by boxes, never listed
    return out


def _arcade_stem(name: str) -> str:
    """The set name a zip was given, without what a browser or file manager adds to a second copy ("pacman (1).zip", "pacman - Copy.zip")."""
    stem = re.sub(r"(\s*\(\d+\)|\s*-\s*copy(\s*\(\d+\))?)+$", "", Path(name).stem.strip(), flags=re.I)
    return re.sub(r"[^a-z0-9_]+", "", stem.lower())[:40]


def _file_arcade(games: dict, src: Path, name: str, move: bool) -> dict | None:
    """Files one arcade zip under the set it really is. Call with the lock held."""
    given = _arcade_stem(name)
    if not given or not zipfile.is_zipfile(src):
        return None
    core, stem, whole, alone = _identify(src, given)
    stem = stem or given
    gid, fname = f"arcade-{stem}", f"{stem}.zip"
    dest = _dir / "roms" / fname
    if src != dest:
        (shutil.move if move else shutil.copyfile)(str(src), str(dest))
    old = games.get(gid) or {}
    keep = {k: old[k] for k in ("cover_at", "snap_at", "art_v", "players") if k in old}
    games[gid] = {**keep, "id": gid, "sys": "arcade", "file": fname, "size": dest.stat().st_size, "added": int(time.time()), **_arcade_entry(stem, core, whole)}
    if alone:   # the zip carries its parent's chips itself, so no other zip has to sit beside it
        games[gid]["needs"] = []
    if stem != given:
        games[gid]["was"] = given
    return games[gid]


def _looks_arcade(path: Path, name: str) -> bool:
    """A zip added without choosing a console is still filed as arcade when its chips say so: an arcade set, or a pack whose first few zips are arcade sets."""
    try:
        if _identify(path, _arcade_stem(name))[2] and _identify(path, "")[0]:
            return True
        with zipfile.ZipFile(path) as z:
            inner = [i for i in z.infolist() if not i.is_dir() and i.filename.lower().endswith(".zip") and i.file_size <= MAX_ROM * 4][:6]
            if len(inner) < 2:
                return False
            hits = 0
            for i in inner:
                with zipfile.ZipFile(io.BytesIO(z.read(i))) as zz:
                    have = {f"{x.CRC:08x}" for x in zz.infolist() if not x.is_dir()}
                hits += 1 if any(c in _by_chip(core) for core in ARCADE_CORES for c in have) else 0
            return hits * 2 > len(inner)
    except (zipfile.BadZipFile, OSError, NotImplementedError):
        return False


def _import_arcade(path: Path, name: str) -> dict:
    """An arcade game is a zip of chip files that only works whole: it is kept exactly as it came, filed under the set its chips say it is.
    A zip that holds other zips is a pack of games: each inner zip is one game, and each shows in the library as soon as it is filed."""
    if Path(name).suffix.lower() != ".zip" or not zipfile.is_zipfile(path):
        raise HTTPException(400, f"{name}: an arcade game must be a zip file, added exactly as it is (not unpacked)")
    (_dir / "roms").mkdir(parents=True, exist_ok=True)
    added, ignored = [], 0
    with zipfile.ZipFile(path) as z:
        inner = [i for i in z.infolist() if not i.is_dir() and i.filename.lower().endswith(".zip")]
        if not inner:
            with _lock:
                games = {g["id"]: g for g in _load()}
                g = _file_arcade(games, path, name, False)
                _save(list(games.values()))
            if g:
                added.append(g)
        # Games go into the library a few at a time, so the first ones can be tried while a big pack is still being worked through.
        batch: list[tuple[Path, str]] = []
        last = time.time()

        def flush() -> None:
            nonlocal ignored, last
            with _lock:
                games = {g["id"]: g for g in _load()}
                for tmp, n in batch:
                    g = _file_arcade(games, tmp, n, True)
                    tmp.unlink(missing_ok=True)
                    if g:
                        added.append(g)
                    else:
                        ignored += 1
                _save(list(games.values()))
            batch.clear()
            last = time.time()

        for n, i in enumerate(inner):
            if i.file_size > MAX_ROM * 4:
                ignored += 1
                continue
            tmp = _dir / "roms" / f".incoming-{os.getpid()}-{threading.get_ident()}-{n}.zip"
            try:
                with z.open(i) as src, open(tmp, "wb") as out:
                    shutil.copyfileobj(src, out, 1 << 20)
            except (zipfile.BadZipFile, OSError, NotImplementedError):
                tmp.unlink(missing_ok=True)
                ignored += 1
                continue
            batch.append((tmp, Path(i.filename).name))
            if len(batch) >= 25 or time.time() - last > 2:
                flush()
        if batch:
            flush()
    if not added:
        raise HTTPException(400, f"{name}: no arcade games found inside")
    return {"games": added, "ignored": ignored}


def recheck_arcade() -> int:
    """Arcade zips filed before the library could tell a set by its chips are looked at again, once."""
    changed = 0
    with _lock:
        games = {g["id"]: g for g in _load()}
        for g in [g for g in games.values() if g["sys"] == "arcade" and g.get("dat_v") != DAT_V]:
            f = _dir / "roms" / g["file"]
            if not f.is_file():
                continue
            games.pop(g["id"])
            new = _file_arcade(games, f, g["file"], True)
            if new is None:
                games[g["id"]] = {**g, "dat_v": DAT_V}
            elif new["id"] != g["id"]:
                for d in ("covers", "snaps"):
                    (_dir / d / f"{g['id']}.jpg").unlink(missing_ok=True)
            if new is not None:
                new["added"] = g.get("added", new["added"])
            changed += 1
        if changed:
            _save(list(games.values()))
    return changed


def _import(path: Path, name: str, loose: str = "") -> dict:
    loose = loose if loose in THUMBS else ""
    found: list[tuple[str, object]] = []
    ignored, unsure = 0, 0
    ext0 = Path(name).suffix.lower()
    if loose == "arcade" or (not loose and ext0 == ".zip" and _looks_arcade(path, name)):
        return _import_arcade(path, name)
    if ext0 == ".zip":
        try:
            with zipfile.ZipFile(path) as z:
                for n, data in _roms_in(z, 0, loose):
                    if data is None:
                        ignored += 1
                    else:
                        found.append((n, data))
        except (zipfile.BadZipFile, NotImplementedError, OSError) as e:
            # Python's own unzipper refuses some good archives (newer packing methods, odd file names): let 7-Zip try before calling it damaged.
            found, ignored = _unpack(path, name, str(e))
        if not found:
            raise HTTPException(400, f"{name}: no game files found inside this zip")
    elif ext0 in (".7z", ".rar"):
        found, ignored = _unpack(path, name, "")
        if not found:
            raise HTTPException(400, f"{name}: no game files found inside this archive")
    elif ext0 in SYSTEMS or ext0 in UNMARKED:
        found.append((name, path))
    else:
        raise HTTPException(400, f"{name}: not a game file this library knows ({' '.join(sorted(set(SYSTEMS) | UNMARKED))}, or a zip, 7z or rar of them)")
    # The same game in several regions: keep one, American first.
    found.sort(key=lambda f: (0 if re.search(r"\((U|USA)[\),]", f[0]) else 1 if re.search(r"\((E|Europe|W|World|UE)[\),]", f[0]) else 2, f[0].lower()))
    (_dir / "roms").mkdir(parents=True, exist_ok=True)
    added, seen = [], set()
    with _lock:
        games = {g["id"]: g for g in _load()}
        for n, data in found:
            stem, ext = Path(n).stem, Path(n).suffix.lower()
            sys, title = _sys_of(n, data, loose), title_of(stem)
            size = data.stat().st_size if isinstance(data, Path) else len(data)
            gid = f"{sys}-" + (re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")[:50] or "game")
            if not sys or gid in seen or size < MIN_ROM.get(sys, 16 * 1024) or size > (MAX_BIG if sys in BIG else MAX_ROM):
                ignored += 1
                unsure += 0 if sys else 1
                if isinstance(data, Path) and data != path:
                    data.unlink(missing_ok=True)
                continue
            seen.add(gid)
            old = games.get(gid) or {}
            fname = f"{gid}{ext}"
            if old.get("file") and old["file"] != fname:
                (_dir / "roms" / old["file"]).unlink(missing_ok=True)
            if isinstance(data, Path):
                shutil.move(str(data), str(_dir / "roms" / fname))
            else:
                (_dir / "roms" / fname).write_bytes(data)
            games[gid] = {**old, "id": gid, "title": old.get("title") or title, "sys": sys, "file": fname, "size": size, "added": int(time.time()), "source": stem}
            added.append(games[gid])
        _save(list(games.values()))
    if not added and unsure:
        raise HTTPException(400, f"{name}: this file doesn't say which console it is for. Pick the console in the list above the drop area, then add it again")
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
            g = next((g for g in _load() if g.get("art_v") != ART_V), None)
            if not g:
                return
            _apply_art(g["id"], await asyncio.to_thread(find_art, g["sys"], g.get("source") or g["title"]))
    finally:
        _filling = False


async def add_file(path: Path, name: str, loose: str = "") -> dict:
    """Take one uploaded file (a game file, or a zip holding any number of them) into the library; box art follows in the background."""
    out = await asyncio.to_thread(_import, path, name, loose)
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
    def recheck() -> None:
        try:
            recheck_arcade()
        except Exception as e:  # noqa: BLE001
            print(f"[retro] arcade recheck failed: {e!r}", flush=True)
    threading.Thread(target=recheck, daemon=True).start()

    def find(gid: str) -> dict:
        g = next((g for g in _load() if g["id"] == gid), None)
        if not g:
            raise HTTPException(404, "No such game")
        return g

    @r.get("/api/launcher/retro/games")
    def games() -> dict:
        return {"games": [_public(g) for g in sorted(_load(), key=lambda g: g["title"].lower()) if not g.get("unsupported")]}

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

    @r.get("/api/launcher/retro/thumbs")
    def thumbs(request: Request):
        """Every game's box art, small, in one file: a box fetches this once instead of hundreds of pictures."""
        import hashlib
        from PIL import Image
        have = [(g["id"], g.get("cover_at")) for g in sorted(_load(), key=lambda g: g["id"]) if g.get("cover_at") and (_dir / "covers" / f"{g['id']}.jpg").is_file()]
        tag = hashlib.sha1(json.dumps(have).encode()).hexdigest()[:16]
        head = {"ETag": f'"{tag}"', "Cache-Control": "no-cache"}
        if request.headers.get("if-none-match", "").strip('"') == tag:
            return Response(status_code=304, headers=head)
        pack = _dir / f"thumbs-{tag}.zip"
        with _lock:
            if not pack.is_file():
                for old in _dir.glob("thumbs-*.zip"):
                    old.unlink(missing_ok=True)
                tmp = _dir / "thumbs.tmp"
                with zipfile.ZipFile(tmp, "w", zipfile.ZIP_STORED) as z:
                    for gid, _at in have:
                        try:
                            im = Image.open(_dir / "covers" / f"{gid}.jpg").convert("RGB")
                            im.thumbnail((220, 220))
                            out = io.BytesIO()
                            im.save(out, "JPEG", quality=76)
                            z.writestr(f"{gid}.jpg", out.getvalue())
                        except Exception:  # noqa: BLE001
                            continue
                tmp.replace(pack)
        return FileResponse(pack, media_type="application/zip", headers=head)

    @r.get("/api/launcher/retro/snap/{gid}")
    def snap(gid: str):
        f = _dir / "snaps" / f"{find(gid)['id']}.jpg"
        if not f.is_file():
            raise HTTPException(404, "No picture")
        return FileResponse(f, media_type="image/jpeg", headers={"Cache-Control": "public, max-age=86400"})

    @r.on_event("startup")
    async def _catch_up() -> None:
        asyncio.get_running_loop().create_task(fill_covers())

    @r.get("/api/admin/retro/games", dependencies=admin)
    def admin_games() -> dict:
        games = sorted(_load(), key=lambda g: (g["sys"], g["title"].lower()))
        waiting = sum(1 for g in games if g.get("art_v") != ART_V)
        have = {g["file"] for g in games if g["sys"] == "arcade"}
        for g in games:
            if g["sys"] == "arcade" and not g.get("hidden"):
                g["lacks"] = [n for n in g.get("needs") or [] if f"{n}.zip" not in have]   # zips this game is still waiting for
        return {"games": games, "total_bytes": sum(g.get("size", 0) for g in games), "finding_art": waiting, "free_bytes": shutil.disk_usage(_dir).free}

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
        art = await asyncio.to_thread(find_art, g["sys"], g["title"])
        _apply_art(gid, art)
        if not art.get("cover"):
            raise HTTPException(404, "No box art found for this game. Upload a picture instead.")
        return find(gid)

    @r.delete("/api/admin/retro/console/{sys}", dependencies=admin)
    def delete_console(sys: str) -> dict:
        """Removes every game filed under one console."""
        with _lock:
            games = _load()
            gone = [g for g in games if g["sys"] == sys]
            _save([g for g in games if g["sys"] != sys])
        for g in gone:
            (_dir / "roms" / g["file"]).unlink(missing_ok=True)
            (_dir / "covers" / f"{g['id']}.jpg").unlink(missing_ok=True)
            (_dir / "snaps" / f"{g['id']}.jpg").unlink(missing_ok=True)
        return {"ok": True, "removed": len(gone)}

    @r.delete("/api/admin/retro/games/{gid}", dependencies=admin)
    def delete(gid: str) -> dict:
        g = find(gid)
        with _lock:
            _save([x for x in _load() if x["id"] != gid])
        (_dir / "roms" / g["file"]).unlink(missing_ok=True)
        (_dir / "covers" / f"{gid}.jpg").unlink(missing_ok=True)
        (_dir / "snaps" / f"{gid}.jpg").unlink(missing_ok=True)
        return {"ok": True}

    return r
