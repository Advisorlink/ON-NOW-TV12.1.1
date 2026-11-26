"""Builds the 3D models for Snakes & Ladders into mesh.bin:
0 pawn, 1 die, 2 pips, 3 tray, 4 plate, 5-10 tiles by colour, 11 ladders, 12-16 snakes, 17 eye whites, 18 pupils, 19 tongues.
Usage: gen_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

pawn = lathe([(1.0, 0), (1.0, 0.12)] + bez((1.0, 0.12), (1.0, 0.3), (0.75, 0.36), 4) + bez((0.75, 0.36), (0.32, 0.8), (0.28, 1.5), 6) + collar(0.28, 1.5, 0.26) + ball(2.1, 0.5, -62), 20)

def face(m, axis, sign):
    out = []
    for x, y, z, nx, ny, nz in m:
        p = [0.0, 0.0, 0.0]; n = [0.0, 0.0, 0.0]; o = [k for k in range(3) if k != axis]
        p[axis] = sign * (0.5 + y); n[axis] = sign * ny; p[o[0]] = x; p[o[1]] = z; n[o[0]] = nx; n[o[1]] = nz
        out.append(tuple(p) + tuple(n))
    return out

dot = lathe([(0.1, -0.002), (0.1, 0.012), (0, 0.012)], 12)
SPOTS = {1: [(0, 0)], 2: [(-.25, -.25), (.25, .25)], 3: [(-.25, -.25), (0, 0), (.25, .25)], 4: [(-.25, -.25), (.25, -.25), (-.25, .25), (.25, .25)],
         5: [(-.25, -.25), (.25, -.25), (0, 0), (-.25, .25), (.25, .25)], 6: [(-.25, -.27), (-.25, 0), (-.25, .27), (.25, -.27), (.25, 0), (.25, .27)]}
FACES = {1: (1, 1), 6: (1, -1), 2: (0, 1), 5: (0, -1), 3: (2, 1), 4: (2, -1)}
pips = []
for v, (axis, sign) in FACES.items():
    for u, w in SPOTS[v]: pips += face([(x + u, y, z + w, nx, ny, nz) for x, y, z, nx, ny, nz in dot], axis, sign)
body = box((0, 0, 0), (1, 1, 1))

# Must match Track and Cam in the app.
HT = 1.17; CELL = 2 * HT / 10; TOP = 0.06
LADDERS = {4: 25, 8: 29, 43: 77, 52: 71}
SNAKES = {98: 60, 93: 74, 66: 27, 39: 3, 49: 11}
def cell(n):
    r = (n - 1) // 10; i = (n - 1) % 10
    return ((i if r % 2 == 0 else 9 - i) + 0.5, r + 0.5)
def WX(cx): return -HT + cx * CELL
def WZ(cy): return HT - cy * CELL
def curve(a, b, t):
    A = cell(a); B = cell(b); dx = B[0] - A[0]; dy = B[1] - A[1]; L = math.hypot(dx, dy)
    w = max(1, math.floor(L / 2.5 + 0.5)); o = 0.45 * math.sin(2 * math.pi * w * t) * math.sin(math.pi * t)
    return (A[0] + dx * t - dy / L * o, A[1] + dy * t + dx / L * o)

def rr(cx, cy, hw, hh, r, segs=4):
    out = []
    for k, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        for i in range(segs + 1):
            a = math.pi / 2 * (k + i / segs); out.append((cx + sx * (hw - r) + r * math.cos(a), cy + sy * (hh - r) + r * math.sin(a)))
    return out
def slab(poly, y0, h, bevel):
    return [(x, z + h / 2 + y0, y, nx, nz, ny) for x, y, z, nx, ny, nz in extrude(poly, h / 2, bevel)]

tiles = [[] for _ in range(6)]
for n in range(1, 101):
    c = cell(n); col = int(c[0]); row = int(c[1])
    tiles[(col + 2 * row) % 6] += slab(rr(WX(c[0]), WZ(c[1]), 0.108, 0.108, 0.028, 2), TOP - 0.03, 0.03, 0.008)

ladders = []
for a, b in LADDERS.items():
    A = cell(a); B = cell(b); ax, az, bx, bz = WX(A[0]), WZ(A[1]), WX(B[0]), WZ(B[1])
    L = math.hypot(bx - ax, bz - az); dx, dz = (bx - ax) / L, (bz - az) / L; px, pz = -dz, dx
    s = 0.07; ax += dx * s; az += dz * s; bx -= dx * s; bz -= dz * s; L -= 2 * s
    yaw = math.atan2(-dz, dx); y = TOP + 0.05; half = 0.075
    for sg in (1, -1):
        ladders += box(((ax + bx) / 2 + px * half * sg, y, (az + bz) / 2 + pz * half * sg), (L, 0.042, 0.032), yaw)
    k = max(2, int(L / 0.12))
    for i in range(k):
        t = (i + 0.5) / k
        ladders += box((ax + (bx - ax) * t, y, az + (bz - az) * t), (0.026, 0.026, 2 * half), yaw)

def tube(pts, radii, sides=8):
    rings = []
    for i, p in enumerate(pts):
        a = pts[max(i - 1, 0)]; b = pts[min(i + 1, len(pts) - 1)]
        t = norm((b[0] - a[0], b[1] - a[1], b[2] - a[2]))
        side = norm((t[2], 0, -t[0])); up = norm((-t[0] * t[1], t[0] * t[0] + t[2] * t[2], -t[2] * t[1]))
        ring = []
        for k in range(sides):
            an = 2 * math.pi * k / sides; ca, sa = math.cos(an), math.sin(an)
            n = (side[0] * ca + up[0] * sa, side[1] * ca + up[1] * sa, side[2] * ca + up[2] * sa)
            ring.append((p[0] + n[0] * radii[i], p[1] + n[1] * radii[i], p[2] + n[2] * radii[i]) + n)
        rings.append(ring)
    out = []
    for i in range(len(rings) - 1):
        for k in range(sides):
            a, b, c, d = rings[i][k], rings[i][(k + 1) % sides], rings[i + 1][k], rings[i + 1][(k + 1) % sides]
            out += [a, b, c, c, b, d]
    return out

UNIT = sphere((0, 0, 0), 1.0, 6)
def blob(c, f, s, scale):
    """An egg: local x is forward (f), y is up, z is sideways (s)."""
    out = []
    for x, y, z, nx, ny, nz in UNIT:
        lx, ly, lz = x * scale[0], y * scale[1], z * scale[2]
        n = norm((nx / scale[0], ny / scale[1], nz / scale[2]))
        out.append((c[0] + f[0] * lx + s[0] * lz, c[1] + ly, c[2] + f[1] * lx + s[1] * lz, f[0] * n[0] + s[0] * n[2], n[1], f[1] * n[0] + s[1] * n[2]))
    return out

snakes = []; whites = []; pupils = []; tongues = []
R = 0.062; RH = 0.098; N = 34
for a, b in SNAKES.items():
    pts = []; rad = []
    for i in range(N + 1):
        t = i / N; c = curve(a, b, t); r = R * (1 - 0.8 * t ** 1.5)
        lift = 0.085 * (1 - t / 0.16) ** 2 if t < 0.16 else 0.0
        pts.append((WX(c[0]), TOP + r * 0.95 + lift, WZ(c[1]))); rad.append(r)
    f = norm((pts[0][0] - pts[2][0], pts[0][2] - pts[2][2])); s = (f[1], -f[0])
    hc = (pts[0][0] + f[0] * RH * 0.45, pts[0][1] + 0.012, pts[0][2] + f[1] * RH * 0.45)
    snakes.append(tube(pts, rad) + blob(hc, f, s, (RH * 1.3, RH * 0.82, RH)))
    for sg in (1, -1):
        e = (hc[0] + f[0] * RH * 0.42 + s[0] * RH * 0.5 * sg, hc[1] + RH * 0.66, hc[2] + f[1] * RH * 0.42 + s[1] * RH * 0.5 * sg)
        whites += blob(e, f, s, (RH * 0.36, RH * 0.4, RH * 0.36))
        q = (e[0] + f[0] * RH * 0.2 + s[0] * RH * 0.06 * sg, e[1] + RH * 0.1, e[2] + f[1] * RH * 0.2 + s[1] * RH * 0.06 * sg)
        pupils += blob(q, f, s, (RH * 0.2, RH * 0.22, RH * 0.2))
    tongues += box((hc[0] + f[0] * RH * 1.5, hc[1] - RH * 0.2, hc[2] + f[1] * RH * 1.5), (0.07, 0.008, 0.022), math.atan2(-f[1], f[0]))

tray = slab(rr(0, 0, 1.29, 1.29, 0.1, 5), -0.14, 0.17, 0.03)
plate = slab(rr(0, 0, 1.195, 1.195, 0.035, 3), 0.02, 0.016, 0.004)
meshes = [pawn, body, pips, tray, plate] + tiles + [ladders] + snakes + [whites, pupils, tongues]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
