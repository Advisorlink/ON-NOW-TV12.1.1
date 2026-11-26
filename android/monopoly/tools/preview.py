"""Rough software render of the TV table, to check the camera, the board face and the token models without a TV box.
Usage: preview.py <app/src/main dir> <out.jpg>"""
import math, struct, sys
import numpy as np
from PIL import Image, ImageDraw

SRC, OUT = sys.argv[1], sys.argv[2]
W, H = 1920, 1080; HB = 1.2; U = 12.8
raw = open(SRC + "/assets/mesh.bin", "rb").read(); n = struct.unpack_from("<i", raw, 0)[0]; cnt = struct.unpack_from("<%di" % n, raw, 4)
v = np.frombuffer(raw, dtype="<f4", offset=4 + 4 * n).reshape(-1, 6); first = np.concatenate([[0], np.cumsum(cnt)])

def persp(fov, asp, zn, zf):
    f = 1 / math.tan(math.radians(fov) / 2); return np.array([[f / asp, 0, 0, 0], [0, f, 0, 0], [0, 0, (zf + zn) / (zn - zf), 2 * zf * zn / (zn - zf)], [0, 0, -1, 0]])
def look(e, c):
    f = c - e; f /= np.linalg.norm(f); s = np.cross(f, [0, 1, 0]); s /= np.linalg.norm(s); u = np.cross(s, f)
    m = np.eye(4); m[0, :3] = s; m[1, :3] = u; m[2, :3] = -f; m[:3, 3] = -m[:3, :3] @ e; return m
T = math.radians(float(sys.argv[3]) if len(sys.argv) > 3 else 50); D = float(sys.argv[4]) if len(sys.argv) > 4 else 4.75
eye = np.array([0, D * math.sin(T) + 0.05, D * math.cos(T) + 0.06]); VP = persp(34, W / H, 0.1, 50) @ look(eye, np.array([0, 0.05, 0.06]))
def proj(p):
    q = VP @ np.append(p, 1.0); return ((q[0] / q[3] * 0.5 + 0.5) * W, (1 - (q[1] / q[3] * 0.5 + 0.5)) * H)

img = Image.open(SRC + "/assets/bg.jpg").convert("RGB").resize((W, H)); tris = []
def add(i, col, pos=(0, 0, 0), s=(1, 1, 1), yaw=0.0):
    m = v[first[i]:first[i + 1]]; ca, sa = math.cos(yaw), math.sin(yaw)
    p = m[:, :3] * np.array(s); nn = m[:, 3:]
    p = np.stack([p[:, 0] * ca + p[:, 2] * sa, p[:, 1], -p[:, 0] * sa + p[:, 2] * ca], 1) + np.array(pos)
    nn = np.stack([nn[:, 0] * ca + nn[:, 2] * sa, nn[:, 1], -nn[:, 0] * sa + nn[:, 2] * ca], 1)
    key = np.array([0.25, 0.9, 0.5]); key /= np.linalg.norm(key)
    for t in range(0, len(p), 3):
        nrm = nn[t:t + 3].mean(0); nrm /= (np.linalg.norm(nrm) or 1); c = p[t:t + 3].mean(0)
        if np.dot(nrm, eye - c) < 0: continue
        k = 0.3 + 0.7 * max(0.0, float(np.dot(nrm, key)))
        tris.append((-np.linalg.norm(eye - c), [proj(q) for q in p[t:t + 3]], tuple(int(min(255, x * k)) for x in col)))
def flush():
    d = ImageDraw.Draw(img)
    for _, pts, col in sorted(tris, key=lambda t: t[0]): d.polygon(pts, fill=col)
    tris.clear()

def spot(i, lx=0.0, ly=0.0):
    side, k = divmod(i, 10); off = 1.1 if k == 0 else 1.4 + k
    cx, cy = [(U - off, U - 1.1), (1.1, U - off), (off, 1.1), (U - 1.1, off)][side]
    rx, ry = [(lx, ly), (-ly, lx), (-lx, -ly), (ly, -lx)][side]
    return ((cx + rx) / U - 0.5) * 2 * HB, ((cy + ry) / U - 0.5) * 2 * HB

add(8, (120, 14, 26)); add(9, (20, 10, 14)); flush()
tex = Image.open(SRC + "/assets/board.jpg").convert("RGB")
dst = [proj(np.array(p)) for p in ((-HB, 0.016, -HB), (HB, 0.016, -HB), (HB, 0.016, HB), (-HB, 0.016, HB))]; srcq = [(0, 0), (2048, 0), (2048, 2048), (0, 2048)]
A = []; Bv = []
for (x, y), (u, w) in zip(dst, srcq): A += [[x, y, 1, 0, 0, 0, -u * x, -u * y], [0, 0, 0, x, y, 1, -w * x, -w * y]]; Bv += [u, w]
co = np.linalg.solve(np.array(A), np.array(Bv))
warp = tex.transform((W, H), Image.PERSPECTIVE, tuple(co), Image.BICUBIC)
mask = Image.new("L", (W, H), 0); ImageDraw.Draw(mask).polygon(dst, fill=255); img.paste(warp, (0, 0), mask)

G = [(139, 74, 50), (169, 224, 250), (217, 58, 150), (247, 148, 29), (237, 27, 36), (254, 242, 0), (31, 178, 90), (0, 114, 187)]
STREETS = {1: 0, 3: 0, 6: 1, 8: 1, 9: 1, 11: 2, 13: 2, 14: 2, 16: 3, 18: 3, 19: 3, 21: 4, 23: 4, 24: 4, 26: 5, 27: 5, 29: 5, 31: 6, 32: 6, 34: 6, 37: 7, 39: 7}
un = 2 * HB / U
for i, g in STREETS.items():
    x, z = spot(i, 0, -0.62); side = i // 10; sx, sz = (0.96, 0.34) if side % 2 == 0 else (0.34, 0.96)
    add(10, G[g], (x, 0.016, z), (sx * un, 0.014, sz * un))
for j, i in enumerate((6, 8)):
    for hx in (-0.36, -0.12, 0.12, 0.36): x, z = spot(i, hx, -0.62); add(11, (40, 190, 80), (x, 0.03, z), (0.036,) * 3)
x, z = spot(39, 0, -0.62); add(12, (230, 30, 40), (x, 0.03, z), (0.036,) * 3, -math.pi / 2 * 3)
COL = [(255, 200, 40), (240, 60, 70), (60, 150, 255), (60, 210, 110), (200, 110, 255), (255, 140, 40)]
for t, i in enumerate((0, 5, 12, 24, 30, 37)):
    x, z = spot(i, 0, 0.25); add(t, COL[t], (x, 0.016, z), (0.085,) * 3, -math.pi / 2 * (i // 10) + (math.pi if t in (1, 2, 3, 5) else 0) * 0)
for cx, cz, c in ((-0.42 * HB, -0.42 * HB, (247, 148, 29)), (0.42 * HB, 0.42 * HB, (42, 140, 240))): add(13, c, (cx, 0.016, cz), (0.5, 0.05, 0.5), math.pi / 4)
add(6, (246, 244, 238), (-0.2, 0.11, 0.3), (0.2,) * 3, 0.4); add(6, (246, 244, 238), (0.15, 0.11, 0.42), (0.2,) * 3, -0.3)
flush(); img.save(OUT, quality=85); print("saved", OUT)
