"""Folds every game into the Games Night app: copies each game's code and assets under /tmp/gn-merged, keeping each game's assets in its own folder.
Usage: merge.py"""
import os, re, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = "/tmp/gn-merged"
GAMES = {"monopoly": "monopoly", "decodables": "decodables", "party": "card-party", "guesswho": "guesswho", "fivesec": "five-second", "mousetrap": "mouse-trap",
         "battleships": "battleships", "ludo": "ludo", "snakes": "snakes", "chess": "chess"}
shutil.rmtree(OUT, ignore_errors=True)
for slug, folder in GAMES.items():
    main = os.path.join(ROOT, folder, "app/src/main")
    shutil.copytree(os.path.join(main, "assets"), os.path.join(OUT, "assets", slug))
    n = 0
    for d, _, files in os.walk(os.path.join(main, "java")):
        for f in files:
            if not f.endswith(".kt"): continue
            src = open(os.path.join(d, f)).read(); out, k = re.subn(r"assets\.open\(", 'assets.open("%s/" + ' % slug, src); n += k
            dst = os.path.join(OUT, "java", os.path.relpath(d, os.path.join(main, "java"))); os.makedirs(dst, exist_ok=True)
            open(os.path.join(dst, f), "w").write(out)
    assert n >= 2, slug
    print(slug, n, "asset paths")
