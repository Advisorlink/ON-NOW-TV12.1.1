"""Rough software render of the Connect 4 and Trivial Pursuit tables, mirroring the put() calls in their Scene classes, to check framing without a TV box.
Usage: preview_kit.py <assets dir> <out prefix>"""
import math, struct, sys
import numpy as np
from PIL import Image, ImageDraw

SRC, OUT = sys.argv[1], sys.argv[2]; W, H = 1280, 720
raw = open(SRC + "/kit/mesh.bin", "rb").read(); n = struct.unpack_from("<i", raw, 0)[0]; cnt = struct.unpack_from("<%di" % n, raw, 4)
v = np.frombuffer(raw, dtype="<f4", offset=4 + 4 * n).reshape(-1, 6); first = np.concatenate([[0], np.cumsum(cnt)])
DIE, PIPS, TRAY, SLAB, DISC, PAWN, GRID, ROD, WEDGE, PLATE = range(10)

class Cam:
    def __init__(s, tilt, dist, ly, lz):
        t = math.radians(tilt); s.eye = np.array([0, dist * math.sin(t) + ly, dist * math.cos(t) + lz]); c = np.array([0, ly, lz])
        f = c - s.eye; f /= np.linalg.norm(f); r = np.cross(f, [0, 1, 0]); r /= np.linalg.norm(r); u = np.cross(r, f)
        m = np.eye(4); m[0, :3] = r; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ s.eye
        k = 1 / math.tan(math.radians(34) / 2); zn, zf = 0.1, 50
        s.vp = np.array([[k / (W / H), 0, 0, 0], [0, k, 0, 0], [0, 0, (zf + zn) / (zn - zf), 2 * zf * zn / (zn - zf)], [0, 0, -1, 0]]) @ m; s.tris = []
    def put(s, i, col, x, y, z, sx, sy, sz, yaw=0.0, rx=0.0):
        m = v[first[i]:first[i + 1]]; p = m[:, :3] * np.array([sx, sy, sz]); nn = m[:, 3:] / np.array([sx, sy, sz])
        for ang, ax in ((rx, 0), (yaw, 1)):
            if not ang: continue
            c, sn = math.cos(math.radians(ang)), math.sin(math.radians(ang))
            R = np.array([[1, 0, 0], [0, c, -sn], [0, sn, c]]) if ax == 0 else np.array([[c, 0, sn], [0, 1, 0], [-sn, 0, c]])
            p = p @ R.T; nn = nn @ R.T
        p = p + np.array([x, y, z]); key = np.array([0.25, 0.9, 0.5]); key /= np.linalg.norm(key); rgb = ((col >> 16) & 255, (col >> 8) & 255, col & 255)
        q = np.c_[p, np.ones(len(p))] @ s.vp.T; sc = np.c_[(q[:, 0] / q[:, 3] * 0.5 + 0.5) * W, (1 - (q[:, 1] / q[:, 3] * 0.5 + 0.5)) * H]
        for t in range(0, len(p), 3):
            nr = nn[t:t + 3].mean(0); nr /= (np.linalg.norm(nr) or 1); c = p[t:t + 3].mean(0)
            if np.dot(nr, s.eye - c) < 0: continue
            k = 0.3 + 0.7 * max(0.0, float(np.dot(nr, key))); s.tris.append((-1e9 if i == TRAY else -np.linalg.norm(s.eye - c), [tuple(a) for a in sc[t:t + 3]], tuple(int(min(255, a * k)) for a in rgb)))
    def save(s, name):
        img = Image.open(SRC + "/kit/bg.jpg").convert("RGB").resize((W, H)); d = ImageDraw.Draw(img)
        for _, pts, col in sorted(s.tris, key=lambda t: t[0]): d.polygon(pts, fill=col)
        img.save(name, quality=80); print("saved", name)

c = Cam(13.0, 5.6, 1.22, 0.0); s = 0.37; base = 0.24
c.put(TRAY, 0x101A4A, 0, 0, 0, 1.25, 1, 1.25)
for sx in (-1, 1): c.put(SLAB, 0x0E3CB0, sx * 3.62 * s, 0, 0, 0.14, base + 6.15 * s, 0.62)
c.put(SLAB, 0x0E3CB0, 0, 0, 0, 7.5 * s, 0.1, 0.5)
for i, who in ((0, 0), (1, 1), (2, 0), (3, 1), (8, 0), (10, 1), (17, 0), (3 + 35, 1)):
    c.put(DISC, (0xFF2A3A, 0xFFD21F)[who], (i % 7 - 3) * s, base + (i // 7 + 0.5) * s, -0.09, 0.9 * s, 0.85, 0.9 * s, rx=90)
c.put(GRID, 0x1450E0, 0, base + 3 * s, 0, s, s, 0.8); c.save(OUT + "_c4.jpg")

c = Cam(50.0, 4.75, 0.05, 0.06); R = 1.02; COL = [0x2A8CF0, 0xFF4FA8, 0xFFD21F, 0x9A5CFF, 0x2FC85A, 0xFF8A1E]
cat = lambda i: i // 5 if i % 5 == 0 else (i // 5 + 1 + i % 5) % 6
c.put(TRAY, 0x10143C, 0, 0, 0, 1.08, 1, 1.08)
for i in range(30):
    a = math.pi / 2 + 2 * math.pi * i / 30; hq = i % 5 == 0
    c.put(SLAB, COL[cat(i)], R * math.cos(a), 0, R * math.sin(a), 0.2 if hq else 0.185, 0.07 if hq else 0.03, 0.4 if hq else 0.27, 90 - math.degrees(a))
for k in range(6): c.put(WEDGE, COL[k], 0, 0, 0, 0.52, 0.035, 0.52, k * 60)
for i, (pos, col, wd) in enumerate(((0, 0xFF4A55, [0, 2, 4]), (7, 0xFFD21F, [1]), (18, 0x3C96FF, [0, 1, 2, 3, 4, 5]))):
    a = math.pi / 2 + 2 * math.pi * pos / 30; x, z = R * math.cos(a), R * math.sin(a); y = 0.07 if pos % 5 == 0 else 0.03
    c.put(ROD, 0xF2F2F6, x, y, z, 0.19, 0.05, 0.19); c.put(ROD, col, x, y + 0.05, z, 0.1, 0.05, 0.1)
    for k in wd: c.put(WEDGE, COL[k], x, y + 0.05, z, 0.092, 0.03, 0.092, k * 60)
c.put(DIE, 0xF6F4EE, 0, 0.135, 0, 0.2, 0.2, 0.2, 20); c.save(OUT + "_tp.jpg")
