"""Folds every game into the Games Night app: copies each game's code and assets under /tmp/gn-merged, keeping each game's assets in its own folder.
Usage: merge.py"""
import os, re, shutil

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = "/tmp/gn-merged"
GAMES = {"monopoly": "monopoly", "decodables": "decodables", "party": "card-party", "guesswho": "guesswho", "fivesec": "five-second", "mousetrap": "mouse-trap",
         "battleships": "battleships", "ludo": "ludo", "snakes": "snakes", "chess": "chess"}
# Every older game's phone page gets the Games Night logo and the "Connected to TV" pill, like the newer games.
SKIN_CSS = """<style>
.gnbar{display:flex;align-items:center;justify-content:center;gap:10px;flex:none;margin-bottom:4px}.gnbar img{height:44px;object-fit:contain}
.gnbar b{color:#7dffa6;font-size:12px;padding:4px 14px;border-radius:30px;border:2px solid #2fd46e;background:linear-gradient(180deg,#0c3a22,#06200f);box-shadow:0 0 12px rgba(47,212,110,.55);white-space:nowrap}.gnbar b::before{content:"\\25CF";margin-right:6px}
.screen:not(#sPlay) .gnbar img,.modal .gnbar img{height:62px}
</style>"""
SKIN_JS = """<script>
(function(){document.querySelectorAll('.screen,.modal').forEach(function(s){var d=document.createElement('div');d.className='gnbar';var g=new Image();g.alt='Games Night';g.onerror=function(){g.remove()};g.src='gn.png';d.appendChild(g);
 if(s.classList.contains('screen')&&s.id!='sJoin'){var b=document.createElement('b');b.setAttribute('data-testid','connected-pill');b.textContent='Connected to TV';d.appendChild(b)}s.insertBefore(d,s.firstChild)})})();
</script>"""
shutil.rmtree(OUT, ignore_errors=True)
for slug, folder in GAMES.items():
    main = os.path.join(ROOT, folder, "app/src/main")
    shutil.copytree(os.path.join(main, "assets"), os.path.join(OUT, "assets", slug))
    n = 0
    for d, _, files in os.walk(os.path.join(main, "java")):
        for f in files:
            if not f.endswith(".kt"): continue
            src = open(os.path.join(d, f)).read()
            out, k = re.subn(r"(?:(\w+)\.)?assets\.open\(", lambda m: 'tv.onnow.kit.Skin.open(%s, "%s/" + ' % (m.group(1) or "this", slug), src); n += k
            out = out.replace('"web/index.html"', '"web/index.html"; uri == "/gn.png" -> "web/gn.png"' if 'uri == "/index.html"' in out else '"web/index.html"; "/gn.png" -> "web/gn.png"', 1) if f == "Hub.kt" else out
            dst = os.path.join(OUT, "java", os.path.relpath(d, os.path.join(main, "java"))); os.makedirs(dst, exist_ok=True)
            open(os.path.join(dst, f), "w").write(out)
    page = os.path.join(OUT, "assets", slug, "web/index.html"); html = open(page).read(); assert "</head>" in html and "</body>" in html, slug
    open(page, "w").write(html.replace("</head>", SKIN_CSS + "</head>", 1).replace("</body>", SKIN_JS + "</body>", 1))
    assert n >= 2, slug
    print(slug, n, "asset paths")
