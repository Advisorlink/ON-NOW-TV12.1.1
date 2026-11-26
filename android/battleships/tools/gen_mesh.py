"""Builds the 3D models for Battleships into mesh.bin: 0 tray, 1 peg, 2-5 ships by length (lying along x, centred, keel at y = 0).
Usage: gen_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

def rr(cx, cy, hw, hh, r, segs=4):
    out = []
    for k, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        for i in range(segs + 1):
            a = math.pi / 2 * (k + i / segs); out.append((cx + sx * (hw - r) + r * math.cos(a), cy + sy * (hh - r) + r * math.sin(a)))
    return out
def slab(poly, y0, h, bevel):
    return [(x, z + h / 2 + y0, y, nx, nz, ny) for x, y, z, nx, ny, nz in extrude(poly, h / 2, bevel)]
def mv(m, dx, dy, dz): return [(x + dx, y + dy, z + dz, nx, ny, nz) for x, y, z, nx, ny, nz in m]

CELL = 0.18
def ship(n):
    L = n * CELL - 0.04; w = 0.058; h = 0.045
    hull = [(-L / 2 + 0.02, -w), (L / 2 - 0.11, -w), (L / 2 - 0.045, -w * 0.62), (L / 2, 0), (L / 2 - 0.045, w * 0.62), (L / 2 - 0.11, w), (-L / 2 + 0.02, w), (-L / 2, w * 0.6), (-L / 2, -w * 0.6)]
    m = slab(hull, 0, h, 0.008)
    m += box((-0.01, h + 0.02, 0), (min(0.2, L * 0.3), 0.04, w * 1.2))
    m += box((0.0, h + 0.055, 0), (0.07, 0.035, w * 0.8)) + box((-0.005, h + 0.1, 0), (0.014, 0.06, 0.014))
    turret = lathe([(0.03, 0), (0.03, 0.022), (0, 0.022)], 10)
    for x in ([L * 0.3] if n == 2 else [L * 0.31, -L * 0.33] if n < 5 else [L * 0.33, L * 0.2, -L * 0.34]):
        d = 1 if x > 0 else -1
        m += mv(turret, x, h, 0) + box((x + d * 0.04, h + 0.013, 0), (0.06, 0.009, 0.012))
    if n >= 4: m += box((-L * 0.18, h + 0.014, 0), (0.05, 0.028, w * 0.9))
    return m

peg = lathe([(0.034, 0), (0.034, 0.014), (0.013, 0.024), (0.013, 0.06), (0, 0.06)], 10) + sphere((0, 0.078, 0), 0.03, 6)
tray = slab(rr(0, 0, 1.08, 1.08, 0.1, 5), -0.14, 0.14, 0.03)
meshes = [tray, peg, ship(2), ship(3), ship(4), ship(5)]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
