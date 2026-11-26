"""Builds the 3D models for Ludo into mesh.bin: pawn, die, pips, tray, plate, white tiles, 4 x colour tiles, yard bases, yard pads, yard spots, centre wedges.
Usage: gen_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

pawn = lathe([(1.0, 0), (1.0, 0.12)] + bez((1.0, 0.12), (1.0, 0.3), (0.75, 0.36), 4) + bez((0.75, 0.36), (0.32, 0.8), (0.28, 1.5), 6) + collar(0.28, 1.5, 0.26) + ball(2.1, 0.5, -62), 20)

def face(m, axis, sign):
    """Maps a model built on the +y face of the unit cube onto another face."""
    out = []
    for x, y, z, nx, ny, nz in m:
        p = [0.0, 0.0, 0.0]; n = [0.0, 0.0, 0.0]; o = [k for k in range(3) if k != axis]
        p[axis] = sign * (0.5 + y); n[axis] = sign * ny; p[o[0]] = x; p[o[1]] = z; n[o[0]] = nx; n[o[1]] = nz
        out.append(tuple(p) + tuple(n))
    return out

dot = lathe([(0.1, -0.002), (0.1, 0.012), (0, 0.012)], 12)
SPOTS = {1: [(0, 0)], 2: [(-.25, -.25), (.25, .25)], 3: [(-.25, -.25), (0, 0), (.25, .25)], 4: [(-.25, -.25), (.25, -.25), (-.25, .25), (.25, .25)],
         5: [(-.25, -.25), (.25, -.25), (0, 0), (-.25, .25), (.25, .25)], 6: [(-.25, -.27), (-.25, 0), (-.25, .27), (.25, -.27), (.25, 0), (.25, .27)]}
# +y = 1, -y = 6, +x = 2, -x = 5, +z = 3, -z = 4
FACES = {1: (1, 1), 6: (1, -1), 2: (0, 1), 5: (0, -1), 3: (2, 1), 4: (2, -1)}
pips = []
for v, (axis, sign) in FACES.items():
    for u, w in SPOTS[v]: pips += face([(x + u, y, z + w, nx, ny, nz) for x, y, z, nx, ny, nz in dot], axis, sign)
body = box((0, 0, 0), (1, 1, 1))

HT = 1.17; CELL = 2 * HT / 15
def W(c): return -HT + c * CELL
def turn(p, times):
    x, y = p
    for _ in range(times): x, y = 15 - y, x
    return (x, y)
RED = [(x, 6) for x in range(1, 6)] + [(6, y) for y in range(5, -1, -1)] + [(7, 0)] + [(8, y) for y in range(0, 6)] + [(x, 6) for x in range(9, 15)] + [(14, 7)] \
    + [(x, 8) for x in range(14, 8, -1)] + [(8, y) for y in range(9, 15)] + [(7, 14)] + [(6, y) for y in range(14, 8, -1)] + [(x, 8) for x in range(5, -1, -1)] + [(0, 7), (0, 6)]
RED = [(x + 0.5, y + 0.5) for x, y in RED]
assert len(RED) == 52

def rr(cx, cy, hw, hh, r, segs=4):
    out = []
    for k, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        for i in range(segs + 1):
            a = math.pi / 2 * (k + i / segs); out.append((cx + sx * (hw - r) + r * math.cos(a), cy + sy * (hh - r) + r * math.sin(a)))
    return out
def slab(poly, y0, h, bevel):
    """A flat-lying plate: poly is in x/z, the plate runs from y0 up to y0 + h."""
    return [(x, z + h / 2 + y0, y, nx, nz, ny) for x, y, z, nx, ny, nz in extrude(poly, h / 2, bevel)]
def tile(c): return slab(rr(W(c[0]), W(c[1]), 0.072, 0.072, 0.022, 3), 0.0, 0.04, 0.01)

white = []; col = [[], [], [], []]
for i, c in enumerate(RED):
    if i % 13 == 0: col[i // 13] += tile(c)
    else: white += tile(c)
base = []; pad = []; spots = []; tri = []
disc = lathe([(0.064, 0.0), (0.064, 0.004), (0, 0.004)], 16)
for c in range(4):
    for k in range(51, 56): col[c] += tile(turn((k - 50 + 0.5, 7.5), c))
    yc = turn((3, 3), c)
    base.append(slab(rr(W(yc[0]), W(yc[1]), 2.9 * CELL, 2.9 * CELL, 0.09, 5), 0.0, 0.05, 0.015))
    pad.append(slab(rr(W(yc[0]), W(yc[1]), 2.05 * CELL, 2.05 * CELL, 0.15, 6), 0.04, 0.026, 0.01))
    sp = []
    for q in [(2, 2), (4, 2), (2, 4), (4, 4)]:
        y = turn(q, c); sp += [(x + W(y[0]), yy + 0.066, z + W(y[1]), nx, ny, nz) for x, yy, z, nx, ny, nz in disc]
    spots.append(sp)
    t = [turn(q, c) for q in [(6.06, 6.12), (6.06, 8.88), (7.44, 7.5)]]
    tri.append(slab([(W(x), W(y)) for x, y in t], 0.0, 0.046, 0.008))
tray = slab(rr(0, 0, 1.33, 1.33, 0.24, 8), -0.14, 0.14, 0.035)
plate = slab(rr(0, 0, 1.2, 1.2, 0.07, 5), -0.004, 0.018, 0.006)
meshes = [pawn, body, pips, tray, plate, white] + col + base + pad + spots + tri
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
