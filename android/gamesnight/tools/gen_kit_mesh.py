"""Builds kit/mesh.bin for the shared games: die, pips, tray, unit slab, disc, pawn, Connect 4 grid, rod, wedge, plate.
Usage: gen_kit_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

here = os.path.dirname(os.path.abspath(__file__))
mono = open(os.path.join(here, "../../monopoly/tools/gen_mesh.py")).read()
exec(mono.split("hat = lathe")[0].replace("os.path.dirname(os.path.abspath(__file__))", "os.path.join(here, '../../monopoly/tools')"))
exec("def face" + mono.split("def face")[1].split("tray =")[0])

tray = slab(rr(0, 0, 1.36, 1.36, 0.2, 8), -0.16, 0.16, 0.04)
unit = slab(rr(0, 0, 0.5, 0.5, 0.05, 2), 0.0, 1.0, 0.04)
disc = lathe([(0, 0), (0.46, 0), (0.5, 0.04), (0.5, 0.18), (0.46, 0.22), (0.4, 0.22), (0.36, 0.18), (0.2, 0.18), (0.16, 0.2), (0, 0.2)], 28)
pawn = lathe([(0, 0), (0.5, 0), (0.52, 0.06), (0.46, 0.14), (0.3, 0.24)] + bez((0.3, 0.24), (0.14, 0.6), (0.16, 0.92), 5) + [(0.26, 0.96), (0.16, 1.02)]
             + bez((0.16, 1.02), (0.34, 1.1), (0.3, 1.3), 4) + bez((0.3, 1.3), (0.24, 1.52), (0, 1.54), 5), 24)
rod = lathe([(0, 0), (0.5, 0), (0.5, 1), (0, 1)], 20)
wedge = slab([(0.04, 0.02)] + [(math.cos(math.radians(a)), math.sin(math.radians(a))) for a in range(2, 59, 8)] + [(0.04 * math.cos(math.radians(60)) + 0.02, 0.06)], 0.0, 1.0, 0.03)
plate = slab(rr(0, 0, 1.215, 1.215, 0.03, 3), -0.006, 0.02, 0.006)

grid = []; SEG = 24; R = 0.4; Z = 0.16
def edge(a):
    c, s = math.cos(a), math.sin(a); k = 0.5 / max(abs(c), abs(s)); return c * k, s * k
for col in range(7):
    for row in range(6):
        cx, cy = col - 3.0, row - 2.5
        for i in range(SEG):
            a0, a1 = 2 * math.pi * i / SEG, 2 * math.pi * (i + 1) / SEG
            i0, i1 = (R * math.cos(a0), R * math.sin(a0)), (R * math.cos(a1), R * math.sin(a1)); o0, o1 = edge(a0), edge(a1)
            for z, nz in ((Z, 1.0), (-Z, -1.0)):
                for q in (i0, o0, o1, i0, o1, i1): grid.append((cx + q[0], cy + q[1], z, 0.0, 0.0, nz))
            n0, n1 = (-math.cos(a0), -math.sin(a0)), (-math.cos(a1), -math.sin(a1))
            for q, n, z in ((i0, n0, Z), (i0, n0, -Z), (i1, n1, -Z), (i0, n0, Z), (i1, n1, -Z), (i1, n1, Z)): grid.append((cx + q[0], cy + q[1], z, n[0], n[1], 0.0))
for x0, x1, y0, y1 in ((-3.5, 3.5, 3.0, 3.0), (-3.5, 3.5, -3.0, -3.0), (-3.5, -3.5, -3.0, 3.0), (3.5, 3.5, -3.0, 3.0)):
    n = (0.0, 1.0 if y0 > 0 else -1.0, 0.0) if y0 == y1 else (1.0 if x0 > 0 else -1.0, 0.0, 0.0)
    a, b, c, d = (x0, y0, Z), (x1, y1, Z), (x1, y1, -Z), (x0, y0, -Z)
    for q in (a, b, c, a, c, d): grid.append(q + n)

ball = lathe([(0.5 * math.sin(math.pi * i / 12), 0.5 - 0.5 * math.cos(math.pi * i / 12)) for i in range(13)], 20)
meshes = [die, pips, tray, unit, disc, pawn, grid, rod, wedge, plate, ball]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
