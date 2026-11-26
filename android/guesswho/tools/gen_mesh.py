"""Builds the 3D models for Guess Who into mesh.bin: 0 card (base at y = 0), 1 stepped tray. Must match Cam in the app.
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

W, H, T = 0.27, 0.34, 0.03
card = extrude(rr(0, H / 2, W / 2, H / 2, 0.035, 3), T / 2, 0.006)

ROW, RISE, Z0, HW, BACK = 0.36, 0.13, 0.55, 0.99, -0.74
tray = slab(rr(0, 0.02, HW + 0.08, 0.8, 0.09, 5), -0.14, 0.14, 0.03)
for r in range(4):
    z = Z0 - r * ROW; front = z + 0.05
    if r: tray += box((0, r * RISE / 2, (front + BACK) / 2), (2 * HW, r * RISE, front - BACK))
    tray += box((0, r * RISE + 0.012, z + 0.035), (2 * HW, 0.024, 0.022))

meshes = [card, tray]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
