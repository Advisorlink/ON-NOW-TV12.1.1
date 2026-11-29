"""Renders the Tapple unit for the TV: wheel.png (all keys up) and keys.png (each key pressed, plus the button lit red), and prints where each piece goes.
Usage: render_tapple.py <out dir> [width] [supersample]"""
import math, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

OUT = sys.argv[1]; W = int(sys.argv[2]) if len(sys.argv) > 2 else 880; SS = int(sys.argv[3]) if len(sys.argv) > 3 else 3
H = W; F = np.float32
LETTERS = "ABCDEFGHIJKLMNOPRSTW"; N = 20; DA = 2 * math.pi / N; A0 = -math.pi / 2 - DA / 2
UP, DOWN = 0.085, 0.022
lin = lambda r, g, b: np.array([(r / 255) ** 2.2, (g / 255) ** 2.2, (b / 255) ** 2.2], F)
BODY, TAB, GROOVE, WHITE, ICON, KEY, INK, DIM = lin(18, 84, 216), lin(44, 132, 246), lin(14, 20, 46), lin(246, 247, 251), lin(26, 104, 222), lin(26, 27, 31), lin(250, 250, 250), lin(70, 84, 120)

# Textures: letters, the tap-finger icon and the wordmark.
def glyph(ch):
    im = Image.new("L", (256, 256), 0); f = ImageFont.truetype("/usr/share/fonts/opentype/urw-base35/NimbusSans-Bold.otf", 250)
    b = f.getbbox(ch); ImageDraw.Draw(im).text((128 - (b[0] + b[2]) / 2, 128 - (b[1] + b[3]) / 2), ch, 255, f); return np.asarray(im, F) / 255
GLYPH = np.stack([glyph(c) for c in LETTERS])
def icon():
    im = Image.new("L", (512, 512), 0); d = ImageDraw.Draw(im)
    for rad in (62, 108): d.arc((200 - rad, 190 - rad, 200 + rad, 190 + rad), 150, 20, 255, 20)
    hand = Image.new("L", (512, 512), 0); h = ImageDraw.Draw(hand)
    h.rounded_rectangle((176, 160, 226, 360), 25, 255); h.rounded_rectangle((176, 286, 372, 452), 46, 255)
    for x in (226, 272, 318): h.rounded_rectangle((x, 268, x + 54, 360), 25, 255)
    h.line((200, 420, 138, 336), 255, 50); h.ellipse((113, 311, 163, 361), 255)
    edge = np.asarray(hand.filter(ImageFilter.MaxFilter(9)), F) - np.asarray(hand.filter(ImageFilter.MinFilter(13)), F)
    cut = np.asarray(hand.filter(ImageFilter.MaxFilter(21)), F)
    a = np.maximum(np.asarray(im, F) * (cut < 128), edge)
    return np.asarray(Image.fromarray(a.clip(0, 255).astype(np.uint8)).rotate(18, Image.BICUBIC).filter(ImageFilter.GaussianBlur(1.2)), F) / 255
ICONT = icon()
def mark():
    f = ImageFont.truetype("/usr/share/fonts/opentype/urw-base35/NimbusSans-BoldItalic.otf", 150)
    im = Image.new("L", (640, 200), 0); d = ImageDraw.Draw(im); b = f.getbbox("TAPPLE"); xy = (320 - (b[0] + b[2]) / 2, 100 - (b[1] + b[3]) / 2)
    d.text(xy, "TAPPLE", 255, f); fill = np.asarray(im, F) / 255
    d.text(xy, "TAPPLE", 255, f, stroke_width=13); line = np.asarray(im, F) / 255
    return fill, line
MARK, MARKLINE = mark()
def tex(t, u, v):
    h, w = t.shape; ok = (u >= 0) & (u < 1) & (v >= 0) & (v < 1)
    return np.where(ok, t[np.clip((v * h).astype(np.int32), 0, h - 1), np.clip((u * w).astype(np.int32), 0, w - 1)], 0)

def rbox(a, b, rad):
    """Two distances from two faces, rounded where they meet."""
    a = a + rad; b = b + rad
    return np.minimum(np.maximum(a, b), 0) + np.hypot(np.maximum(a, 0), np.maximum(b, 0)) - rad
def wrap(a): return (a + math.pi) % (2 * math.pi) - math.pi

def scene(p, hs):
    """Distance to the unit and what was hit: 0 body, 2 tab, 3 button, 10+i key i."""
    x, y, z = p[:, 0], p[:, 1], p[:, 2]; r = np.hypot(x, z); th = np.arctan2(z, x)
    d = rbox(r - 1.035, np.abs(y - 0.02) - 0.02, 0.018)
    d = np.minimum(d, rbox(r - 0.99, np.abs(y - 0.035) - 0.035, 0.022))
    d = np.minimum(d, rbox(np.abs(r - 0.978) - 0.012, np.abs(y - 0.045) - 0.045, 0.011))
    deck = rbox(r - 0.64, np.abs(y - 0.06) - 0.06, 0.018)
    off = np.abs(wrap(th - math.pi / 2))
    groove = np.maximum(rbox(np.abs(r - 0.43) - 0.05, np.abs(y - 0.12) - 0.028, 0.012), (0.95 - off) * 0.43)
    d = np.minimum(d, np.maximum(deck, -groove)); m = np.zeros(len(x), np.int32)
    for deg in (28, 152, 211, 270, 329):
        a = wrap(th - math.radians(deg)); u = r * np.cos(a); v = r * np.sin(a)
        t = rbox(rbox(np.abs(u - 0.47) - 0.145, (np.abs(v) - (0.078 + 0.2 * (u - 0.325))) * 0.98, 0.028), np.abs(y - 0.115) - 0.045, 0.02)
        m = np.where(t < d, 2, m); d = np.minimum(d, t)
    b = rbox(r - 0.285, np.abs(y - 0.19) - 0.085, 0.05) - 0.012 * np.maximum(1 - (r / 0.285) ** 2, 0) * (y > 0.2)
    m = np.where(b < d, 3, m); d = np.minimum(d, b)
    s0 = np.round(wrap(th - A0) / DA).astype(np.int32)
    for k in (-1, 0, 1):
        s = s0 + k; a = wrap(th - (A0 + s * DA)); u = r * np.cos(a); v = r * np.sin(a); i = s % N; top = 0.06 + hs[i]
        kd = rbox(rbox(np.abs(u - 0.81) - 0.143, (np.abs(v) - (0.103 + 0.07 * (u - 0.667))) * 0.997, 0.035), np.abs(y - (top + 0.02) / 2) - (top - 0.02) / 2, 0.03)
        m = np.where(kd < d, 10 + i, m); d = np.minimum(d, kd)
    return d.astype(F), m

def env(R, P):
    # A soft light panel hanging behind and above the unit, so flat tops pick up a sheen that fades towards the viewer.
    t = (3.0 - P[:, 1]) / np.maximum(R[:, 1], 0.05); qx = P[:, 0] + R[:, 0] * t; qz = P[:, 2] + R[:, 2] * t
    a = np.clip(1 - (np.abs(qx + 0.7) - 1.3) / 1.6, 0, 1) * np.clip(1 - (np.abs(qz + 4.0) - 0.5) / 1.5, 0, 1) * (R[:, 1] > 0.05); a = a * a * (3 - 2 * a)
    b = np.clip((R @ np.array([0.72, 0.45, -0.52], F) - 0.86) / 0.1, 0, 1)
    c = np.clip((R @ np.array([-0.75, 0.5, 0.42], F) - 0.9) / 0.08, 0, 1)
    return 0.04 + 0.08 * np.clip(R[:, 1], 0, 1) + 1.25 * a + 0.6 * b + 0.4 * c

def render(hs, red=False):
    hs = np.asarray(hs, F); w, h = W * SS, H * SS
    el = math.radians(47); dist = 6.0; tgt = np.array([0, 0.05, 0.02], F); eye = tgt + dist * np.array([0, math.sin(el), math.cos(el)], F)
    fw = (tgt - eye) / dist; rt = np.array([1, 0, 0], F); up = np.cross(rt, fw); k = 1.035 / dist / 0.95
    px, py = np.meshgrid((np.arange(w, dtype=F) + 0.5) / w * 2 - 1, (np.arange(h, dtype=F) + 0.5) / h * 2 - 1)
    D = fw[None] + px.reshape(-1, 1) * k * rt[None] - py.reshape(-1, 1) * k * (h / w) * up[None]; D = (D / np.linalg.norm(D, axis=1, keepdims=True)).astype(F)
    t = ((0.32 - eye[1]) / D[:, 1]).astype(F); live = np.arange(w * h); hit = np.zeros(w * h, bool); mat = np.zeros(w * h, np.int32)
    for _ in range(110):
        p = eye[None] + D[live] * t[live, None]; d, m = scene(p, hs)
        done = d < 0.0006; hit[live[done]] = True; mat[live[done]] = m[done]
        t[live] += d * 0.85; keep = ~done & (p[:, 1] > -0.02) & (np.hypot(p[:, 0], p[:, 2]) < 1.6); live = live[keep]
        if len(live) == 0: break
    idx = np.nonzero(hit)[0]; P = eye[None] + D[idx] * t[idx, None]; V = -D[idx]; M = mat[idx]; e = 0.0012
    n = np.zeros_like(P)
    for s in ((1, -1, -1), (-1, -1, 1), (-1, 1, -1), (1, 1, 1)):
        s = np.array(s, F); n += s[None] * scene(P + e * s[None], hs)[0][:, None]
    n /= np.linalg.norm(n, axis=1, keepdims=True) + 1e-9
    x, y, z = P[:, 0], P[:, 1], P[:, 2]; r = np.hypot(x, z); flat = n[:, 1] > 0.55
    alb = np.tile(BODY, (len(P), 1)); gloss = np.full(len(P), 0.035, F)
    g = (M == 0) & (np.abs(r - 0.43) < 0.052) & (y < 0.112) & (y > 0.06) & (np.abs(wrap(np.arctan2(z, x) - math.pi / 2)) > 0.9); alb[g] = GROOVE
    # The wordmark printed on the deck below the button.
    dk = (M == 0) & flat & (y > 0.1); mu = (x + 0.235) / 0.47; mv = (z - 0.425) / 0.15
    ln = tex(MARKLINE, mu, mv) * dk; fl = tex(MARK, mu, mv) * dk
    alb = alb * (1 - ln[:, None]) + lin(8, 16, 60)[None] * ln[:, None]; alb = alb * (1 - fl[:, None]) + WHITE[None] * fl[:, None]
    alb[M == 2] = TAB
    bt = M == 3; alb[bt] = lin(255, 96, 110) if red else WHITE
    ic = tex(ICONT, (x + 0.19) / 0.38, (z + 0.19) / 0.38) * (bt & flat); alb = alb * (1 - ic[:, None]) + (WHITE if red else ICON)[None] * ic[:, None]
    ky = M >= 10; ki = np.clip(M - 10, 0, N - 1); alb[ky] = KEY; gloss[ky] = 0.05
    ca = A0 + ki * DA; lu = (x - 0.81 * np.cos(ca)) / 0.2 + 0.5; lv = (z - 0.81 * np.sin(ca)) / 0.2 + 0.5
    gl = np.where((lu >= 0) & (lu < 1) & (lv >= 0) & (lv < 1), GLYPH[ki, np.clip((lv * 256).astype(np.int32), 0, 255), np.clip((lu * 256).astype(np.int32), 0, 255)], 0) * (ky & flat)
    down = hs[ki] < (UP + DOWN) / 2; ink = np.where(down[:, None], DIM[None], INK[None]); alb = alb * (1 - gl[:, None]) + ink * gl[:, None]
    L = np.array([-0.42, 0.8, 0.42], F); L /= np.linalg.norm(L); sh = np.ones(len(P), F); ts = np.full(len(P), 0.012, F)
    for _ in range(26):
        d = scene(P + n * 0.002 + L[None] * ts[:, None], hs)[0]; sh = np.minimum(sh, np.clip(9 * d / ts, 0, 1)); ts += np.clip(d, 0.008, 0.05)
    ao = np.ones(len(P), F)
    for hh in (0.015, 0.04, 0.08, 0.13): ao -= 0.9 * np.clip(hh - scene(P + n * hh, hs)[0], 0, 1) / hh * 0.25
    ao = np.clip(ao, 0.15, 1)
    nl = np.clip(n @ L, 0, 1); nv = np.clip(np.sum(n * V, axis=1), 0, 1); R = 2 * nv[:, None] * n - V
    fres = 0.04 + 0.96 * (1 - nv) ** 5
    col = alb * (0.3 * ao + 0.95 * nl * (0.2 + 0.8 * sh))[:, None] + (env(R, P) * (fres * 0.9 + gloss) * (0.4 + 0.6 * ao))[:, None]
    img = np.zeros((w * h, 4), F); img[idx, :3] = np.clip(col, 0, 1) ** (1 / 2.2); img[idx, 3] = 1
    ids = np.full(w * h, -1, np.int32); ids[idx] = M
    return img.reshape(h, w, 4), ids.reshape(h, w)

def shrink(a): return a.reshape(H, SS, W, SS, -1).mean(axis=(1, 3))
def save(a, name): Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8), "RGBA").save(f"{OUT}/{name}", optimize=True)

up, idu = render([UP] * N)
base = shrink(up * up[:, :, 3:]); base[:, :, :3] /= np.maximum(base[:, :, 3:], 1e-6)
ys, xs = np.nonzero(base[:, :, 3] > 0); x0, x1, y0, y1 = xs.min(), xs.max() + 1, ys.min(), ys.max() + 1
save(base[y0:y1, x0:x1], "wheel.png"); print("wheel", x1 - x0, y1 - y0)
if len(sys.argv) > 4: sys.exit()
cells = []
def cell(src, mask):
    m = shrink(mask[:, :, None].astype(F)); c = shrink(src * mask[:, :, None]); c[:, :, :3] /= np.maximum(m, 1e-6); c[:, :, 3:] = m
    ys, xs = np.nonzero(m[:, :, 0] > 0); cells.append((c, xs.min(), xs.max() + 1, ys.min(), ys.max() + 1))
half = {}
for par in (0, 1): half[par] = render([DOWN if i % 2 == par else UP for i in range(N)])
for i in range(N):
    img, ids = half[i % 2]; cell(img, (ids == 10 + i) | (idu == 10 + i))
redimg, _ = render([UP] * N, True); cell(redimg, idu == 3)
cw = max(c[2] - c[1] for c in cells); ch = max(c[4] - c[3] for c in cells); atlas = np.zeros((3 * ch, 7 * cw, 4), F); pos = []
for j, (c, a, b, t, u) in enumerate(cells):
    ox, oy = (j % 7) * cw, (j // 7) * ch; atlas[oy:oy + u - t, ox:ox + b - a] = c[t:u, a:b]; pos += [a - x0, t - y0]
save(atlas, "keys.png"); print("cell", cw, ch); print("pos", ", ".join(str(int(v)) for v in pos))
