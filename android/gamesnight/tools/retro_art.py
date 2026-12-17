"""Builds the Retro Arcade console tiles, console backdrops and the Games Night Retro tile from real console photos and logos (Wikimedia Commons).
Usage: python3 tools/retro_art.py   (downloads sources to /root/art once)"""
import io, json, os, time, urllib.parse, urllib.request
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SRC = '/root/art'; OUT = os.path.join(os.path.dirname(__file__), '../app/src/main/assets'); ART = OUT + '/retro/tv/art'
H = {'User-Agent': 'ONNOWGamesNightBuild/1.0 (build script)'}
CONS = {  # sys: (photo, logo, top colour, bottom colour, glow, whiten dark logo parts)
    'snes': ('Nintendo-Super-Famicom-Set-FL.png', 'Super Nintendo Entertainment System logo.svg', (86, 60, 214), (20, 10, 70), (190, 150, 255), False),
    'nes': ('NES-Console-Set.png', 'NES logo.svg', (150, 20, 34), (38, 6, 14), (255, 120, 120), True),
    'md': ('Sega-Mega-Drive-EU-Mk1-wController-FL.png', 'en:Megadrive logo.svg', (18, 70, 190), (4, 10, 40), (90, 170, 255), False),
    'gba': ('Nintendo-Game-Boy-Advance-Purple-FL.png', 'Game Boy Advance logo.svg', (60, 40, 170), (14, 8, 60), (150, 140, 255), False),
    'gb': ('Game-Boy-FL.png', 'Gameboy logo.svg', (24, 120, 96), (4, 34, 34), (140, 255, 190), True),
    'sms': ('Sega-Master-System-Set.png', 'Master System Logo.svg', (40, 44, 60), (8, 8, 16), (255, 90, 90), False),
    'n64': ('N64-Console-Set.png', 'en:Nintendo 64 (logo).svg', (20, 110, 60), (6, 20, 40), (120, 230, 150), False),
    'atari': ('Atari-2600-Wood-4Sw-Set.png', 'Atari 2600 logo.svg', (176, 92, 20), (44, 18, 4), (255, 190, 90), False),
}

def get(u):
    for n in range(4):
        try: return urllib.request.urlopen(urllib.request.Request(u, headers=H)).read()
        except Exception:
            if n == 3: raise
            time.sleep(3)

def fetch():
    os.makedirs(SRC, exist_ok=True); want = {}
    for k, c in CONS.items():
        for pre, t in (('p-', c[0]), ('l-', c[1])):
            if not os.path.isfile(f'{SRC}/{pre}{k}.png'): want[t] = f'{SRC}/{pre}{k}.png'
    if not want: return
    for site, pre in (('commons.wikimedia.org', ''), ('en.wikipedia.org', 'en:')):
        ts = [t for t in want if t.startswith('en:') == (pre == 'en:')]
        if not ts: continue
        u = 'https://' + site + '/w/api.php?action=query&format=json&prop=imageinfo&iiprop=url&iiurlwidth=1000&titles=' + urllib.parse.quote('|'.join('File:' + t[len(pre):] for t in ts))
        for p in json.loads(get(u))['query']['pages'].values():
            open(want[pre + p['title'][5:]], 'wb').write(get(p['imageinfo'][0]['thumburl'])); time.sleep(1)

def trim(im):
    a = np.array(im); box = Image.fromarray(a[:, :, 3]).point(lambda v: 255 if v > 12 else 0).getbbox(); return im.crop(box) if box else im

def photo(k):
    im = Image.open(f'{SRC}/p-{k}.png').convert('RGBA'); a = np.array(im)
    if a[:, :, 3].min() > 200:  # no transparency: cut the white studio background away from the edges
        from scipy import ndimage
        lab, _ = ndimage.label(a[:, :, :3].min(axis=2) > 236); edge = np.unique(np.concatenate([lab[0], lab[-1], lab[:, 0], lab[:, -1]])); edge = edge[edge > 0]
        a[:, :, 3] = np.where(np.isin(lab, edge), 0, 255); im = Image.fromarray(a)
        im.putalpha(im.getchannel('A').filter(ImageFilter.GaussianBlur(1.2)).point(lambda v: 0 if v < 150 else min(255, (v - 150) * 3)))
    return trim(im)

def logo(k, white):
    im = trim(Image.open(f'{SRC}/l-{k}.png').convert('RGBA'))
    if white:
        a = np.array(im).astype(int); dark = (a[:, :, :3].max(axis=2) < 90); a[dark, :3] = 255; im = Image.fromarray(a.astype('uint8'))
    return im

def fit(im, w, h):
    s = min(w / im.width, h / im.height); return im.resize((max(1, int(im.width * s)), max(1, int(im.height * s))), Image.LANCZOS)

def glow(im, colour, r, strength=1.0):
    """The picture with a soft coloured light behind it and a drop shadow under it."""
    pad = r * 3; base = Image.new('RGBA', (im.width + pad * 2, im.height + pad * 2), (0, 0, 0, 0)); a = im.getchannel('A')
    halo = Image.new('RGBA', base.size, (0, 0, 0, 0)); halo.paste(Image.new('RGBA', im.size, colour + (int(150 * strength),)), (pad, pad), a); halo = halo.filter(ImageFilter.GaussianBlur(r))
    sh = Image.new('RGBA', base.size, (0, 0, 0, 0)); sh.paste(Image.new('RGBA', im.size, (0, 0, 0, 200)), (pad, pad + r // 2), a); sh = sh.filter(ImageFilter.GaussianBlur(r // 3 + 1))
    base = Image.alpha_composite(base, halo); base = Image.alpha_composite(base, sh); base.paste(im, (pad, pad), im); return base, pad

def backdrop(w, h, top, bot, glowc, cx, cy, seed):
    yy, xx = np.mgrid[0:h, 0:w].astype('float32'); t = (yy / h * .75 + xx / w * .25)[..., None]
    img = np.array(top, 'float32') * (1 - t) + np.array(bot, 'float32') * t
    d = np.sqrt(((xx - cx * w) / (w * .55)) ** 2 + ((yy - cy * h) / (h * .75)) ** 2); img += np.array(glowc, 'float32') * (np.clip(1 - d, 0, 1) ** 2)[..., None] * .55
    grid = ((xx % (h / 14) < 1.2) | (yy % (h / 14) < 1.2)).astype('float32') * np.clip(yy / h - .35, 0, 1) * 26; img += grid[..., None]
    im = Image.fromarray(np.clip(img, 0, 255).astype('uint8')).convert('RGBA'); rng = np.random.RandomState(seed); lay = Image.new('RGBA', (w, h), (0, 0, 0, 0)); d2 = ImageDraw.Draw(lay)
    for _ in range(7):  # neon streaks
        x = rng.randint(-w // 3, w); y = rng.randint(0, h); ln = rng.randint(w // 4, w); th = max(2, h // 90)
        d2.line((x, y, x + ln, y - ln * .35), fill=glowc + (rng.randint(50, 120),), width=th)
    return Image.alpha_composite(im, lay.filter(ImageFilter.GaussianBlur(h / 120)))

def put(base, im, cx, cy, colour, r, strength=1.0):
    g, pad = glow(im, colour, r, strength); base.alpha_composite(g, (int(cx - im.width / 2 - pad), int(cy - im.height / 2 - pad)))

def tile(k, c):
    W, Hh = 864, 540; b = backdrop(W, Hh, c[2], c[3], c[4], .5, .62, len(k) * 7)
    p = fit(photo(k), W * .74, Hh * .56); put(b, p, W / 2, Hh * .64, c[4], 26)
    l = fit(logo(k, c[5]), W * .62, Hh * .2); put(b, l, W / 2, Hh * .16, (0, 0, 0), 10, .0)
    b.convert('RGB').save(f'{ART}/con-{k}.jpg', quality=88)

def scene(k, c):
    W, Hh = 1280, 720; b = backdrop(W, Hh, c[2], c[3], c[4], .64, .42, len(k) * 13)
    p = fit(photo(k), W * .46, Hh * .4); put(b, p, W * .64, Hh * .42, c[4], 40)
    l = fit(logo(k, c[5]), W * .32, Hh * .2); put(b, l, W * .05 + l.width / 2, Hh * .31, (0, 0, 0), 12, .0)
    b.convert('RGB').save(f'{ART}/bg-{k}.jpg', quality=82)

def font(size):
    for f in ('/root/art/PressStart2P.ttf', '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'):
        if os.path.isfile(f): return ImageFont.truetype(f, size)
    return ImageFont.load_default()

def home():
    if not os.path.isfile('/root/art/PressStart2P.ttf'):
        try: open('/root/art/PressStart2P.ttf', 'wb').write(get('https://raw.githubusercontent.com/google/fonts/main/ofl/pressstart2p/PressStart2P-Regular.ttf'))
        except Exception: pass
    W, Hh = 864, 540; b = backdrop(W, Hh, (70, 30, 190), (8, 6, 40), (255, 80, 200), .5, .66, 5)
    for k, cx, cy, w, h in (('atari', .2, .52, .34, .3), ('md', .8, .52, .4, .3), ('gb', .5, .5, .2, .42), ('nes', .27, .78, .46, .36), ('snes', .73, .8, .46, .34)):
        put(b, fit(photo(k), W * w, Hh * h), W * cx, Hh * cy, CONS[k][4], 18, .8)
    d = ImageDraw.Draw(b); f = font(62)
    for txt, y, col in (('RETRO', 26, (255, 194, 31)), ('ARCADE', 100, (255, 255, 255))):
        tw = d.textlength(txt, font=f); x = (W - tw) / 2
        for o in (6, 4): d.text((x + o, y + o), txt, font=f, fill=(20, 0, 60))
        d.text((x, y), txt, font=f, fill=col)
    b.convert('RGB').resize((432, 270), Image.LANCZOS).save(OUT + '/tiles/retro.jpg', quality=90)

if __name__ == '__main__':
    import sys
    only = sys.argv[1:]   # e.g. "n64": build just that console's pictures
    if only: CONS = {k: CONS[k] for k in only}
    fetch()
    for k, c in CONS.items():
        tile(k, c); scene(k, c)
        fit(logo(k, c[5]), 760, 300).save(f'{ART}/logo-{k}.webp', quality=90)
        fit(photo(k), 900, 620).save(f'{ART}/photo-{k}.webp', quality=86)
    if only: sys.exit()
    home()
    sheet = Image.new('RGB', (1300, 1000), 'black')
    for i, k in enumerate(CONS): sheet.paste(Image.open(f'{ART}/con-{k}.jpg').resize((320, 200)), (i % 4 * 325, i // 4 * 205))
    sheet.paste(Image.open(OUT + '/tiles/retro.jpg').resize((320, 200)), (975, 205)); sheet.paste(Image.open(f'{ART}/bg-snes.jpg').resize((640, 360)), (0, 420)); sheet.paste(Image.open(f'{ART}/bg-gb.jpg').resize((640, 360)), (650, 420))
    sheet.save('/root/art/out.jpg', quality=80)
