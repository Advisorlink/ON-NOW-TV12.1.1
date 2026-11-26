"""Builds the 3D models for Monopoly into mesh.bin.
Order: hat, car, boot, ship, thimble, dog, die, pips, tray, plate, slab, house, hotel, card deck.
Tokens stand on y = 0 and fit a circle of radius about 1. Usage: gen_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

def move(m, dx=0.0, dy=0.0, dz=0.0, s=1.0): return [(x * s + dx, y * s + dy, z * s + dz, nx, ny, nz) for x, y, z, nx, ny, nz in m]
def circle(cx, cy, r, n=14): return [(cx + r * math.cos(2 * math.pi * i / n), cy + r * math.sin(2 * math.pi * i / n)) for i in range(n)]
def rr(cx, cy, hw, hh, r, segs=4):
    out = []
    for k, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        for i in range(segs + 1):
            a = math.pi / 2 * (k + i / segs); out.append((cx + sx * (hw - r) + r * math.cos(a), cy + sy * (hh - r) + r * math.sin(a)))
    return out
def slab(poly, y0, h, bevel):
    """A flat-lying plate: poly is in x/z, the plate runs from y0 up to y0 + h."""
    return [(x, z + h / 2 + y0, y, nx, nz, ny) for x, y, z, nx, ny, nz in extrude(poly, h / 2, bevel)]
def base(r=0.95): return lathe([(0, 0), (r, 0), (r, 0.07), (r - 0.08, 0.14), (0, 0.14)], 24)

hat = lathe([(0, 0), (1.0, 0), (1.03, 0.05), (1.0, 0.11), (0.66, 0.17), (0.62, 0.3), (0.66, 0.33), (0.66, 0.55), (0.62, 0.58)]
            + bez((0.62, 0.58), (0.62, 1.1), (0.72, 1.5), 5) + [(0.66, 1.56), (0, 1.56)], 28)

thimble = lathe([(0, 0), (0.86, 0), (0.92, 0.07), (0.86, 0.16), (0.78, 0.2), (0.8, 0.34), (0.74, 0.38)]
                + bez((0.74, 0.38), (0.68, 1.1), (0.56, 1.5), 6) + bez((0.56, 1.5), (0.48, 1.84), (0, 1.86), 6), 28)

boot = base() + move(extrude([(-0.72, 0), (-0.36, 0), (-0.3, 0.12), (0.08, 0.12), (0.14, 0), (0.98, 0), (1.05, 0.14), (1.02, 0.38), (0.8, 0.58), (0.36, 0.74),
                              (0.24, 1.0), (0.26, 1.72), (0.16, 1.8), (-0.62, 1.8), (-0.72, 1.72), (-0.74, 1.0), (-0.8, 0.4)], 0.34, 0.06), -0.1, 0.14)

car = base(1.0) + move(extrude([(-1.2, 0.36), (-1.02, 0.26), (1.12, 0.26), (1.26, 0.42), (1.2, 0.62), (0.24, 0.76), (0.14, 0.98), (0.02, 0.98), (-0.02, 0.8),
                                (-0.42, 0.8), (-0.56, 0.96), (-0.8, 0.9), (-1.2, 0.62)], 0.36, 0.07), 0, 0.12)
for wx in (-0.68, 0.72):
    for wz in (-0.47, 0.47): car += move(extrude(circle(wx, 0.3, 0.3), 0.11, 0.04), 0, 0.12, wz)

ship = base(1.0) + move(extrude([(-1.28, 0.46), (-1.12, 0.0), (1.02, 0.0), (1.4, 0.52)], 0.3, 0.06), -0.05, 0.14)
ship += box((-0.15, 0.78, 0), (0.95, 0.34, 0.42)) + box((0.0, 1.1, 0), (0.42, 0.34, 0.32))
ship += move(lathe([(0.13, 0), (0.13, 0.5), (0, 0.5)], 12), -0.42, 0.94) + move(lathe([(0.03, 0), (0.03, 0.5), (0, 0.5)], 6), 0.0, 1.26)
for tx, d in ((0.7, 1), (-0.95, -1)):
    ship += move(lathe([(0.19, 0), (0.19, 0.16), (0, 0.16)], 12), tx, 0.64) + box((tx + d * 0.26, 0.74, 0), (0.42, 0.06, 0.07))

dog = base() + move(extrude([(-0.95, 0), (-0.62, 0), (-0.56, 0.44), (0.24, 0.44), (0.3, 0), (0.62, 0), (0.66, 0.6), (0.8, 0.74), (1.0, 0.7), (1.26, 0.84), (1.2, 1.1),
                             (0.86, 1.22), (0.76, 1.56), (0.56, 1.26), (0.3, 1.1), (-0.7, 1.06), (-0.84, 1.5), (-1.0, 1.46), (-1.0, 0.9)], 0.3, 0.07), -0.12, 0.14)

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
# +y = 1, -y = 6, +x = 2, -x = 5, +z = 3, -z = 4
FACES = {1: (1, 1), 6: (1, -1), 2: (0, 1), 5: (0, -1), 3: (2, 1), 4: (2, -1)}
pips = []
for v, (axis, sign) in FACES.items():
    for u, w in SPOTS[v]: pips += face([(x + u, y, z + w, nx, ny, nz) for x, y, z, nx, ny, nz in dot], axis, sign)
die = move(extrude(rr(0, 0, 0.5, 0.5, 0.12, 3), 0.5, 0.1), 0, 0, 0)

tray = slab(rr(0, 0, 1.36, 1.36, 0.2, 8), -0.16, 0.16, 0.04)
plate = slab(rr(0, 0, 1.215, 1.215, 0.03, 3), -0.006, 0.02, 0.006)
unit = slab(rr(0, 0, 0.5, 0.5, 0.05, 2), 0.0, 1.0, 0.04)
house = extrude([(-0.5, 0), (0.5, 0), (0.5, 0.52), (0.58, 0.52), (0, 1.0), (-0.58, 0.52), (-0.5, 0.52)], 0.5, 0.04)
hotel = extrude([(-1.0, 0), (1.0, 0), (1.0, 0.8), (1.1, 0.8), (0.55, 1.3), (-0.55, 1.3), (-1.1, 0.8), (-1.0, 0.8)], 0.55, 0.05)
deck = slab(rr(0, 0, 0.5, 0.34, 0.05, 3), 0.0, 1.0, 0.03)

meshes = [hat, car, boot, ship, thimble, dog, die, pips, tray, plate, unit, house, hotel, deck]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
