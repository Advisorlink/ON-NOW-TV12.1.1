# Rebuilds an arcade set list for the launcher library: python3 fbneo_build.py <dat.xml> <out.json>
# fbneo.json: FBNeo "Arcade only" ClrMame XML dat (libretro/FBNeo dats/). mame2003.json: libretro/mame2003-libretro metadata/mame2003.xml (MAME 0.78).
import json, sys, xml.etree.ElementTree as ET
games = {}
for g in ET.parse(sys.argv[1]).getroot().iter("game"):
    own, merged = [], []
    for r in g.iter("rom"):
        if r.get("crc") and r.get("status") != "nodump":
            (merged if r.get("merge") else own).append(r.get("crc").lower())
    games[g.get("name")] = dict(title=g.findtext("description") or g.get("name"), year=(g.findtext("year") or ""), maker=g.findtext("manufacturer") or "",
                                romof=g.get("romof") or "", clone=1 if g.get("cloneof") else 0, bios=1 if g.get("isbios") == "yes" or g.get("runnable") == "no" else 0, own=own, merged=merged, bad=1 if any(d.get("status") == "preliminary" for d in g.iter("driver")) else 0)
out = {}
for n, g in games.items():
    needs, p = [], g["romof"]
    while p and p in games and p not in needs:
        needs.append(p); p = games[p]["romof"]
    out[n] = [g["title"], g["year"], g["maker"], needs, g["bios"], g["clone"], " ".join(g["own"]), " ".join(g["merged"]), g["bad"]]
json.dump(out, open(sys.argv[2], "w"), separators=(",", ":"))
print(len(out), "sets")
