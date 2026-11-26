"""Builds the 3D models for Decodables into mesh.bin: 0 picture card, 1 deck (both standing, base at y = 0). Must match Board in the app.
Usage: gen_mesh.py <mesh.bin>"""
# ruff: noqa: F821
import math, struct, sys, os
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

def rr(cx, cy, hw, hh, r, segs=5):
    out = []
    for k, (sx, sy) in enumerate([(1, 1), (-1, 1), (-1, -1), (1, -1)]):
        for i in range(segs + 1):
            a = math.pi / 2 * (k + i / segs); out.append((cx + sx * (hw - r) + r * math.cos(a), cy + sy * (hh - r) + r * math.sin(a)))
    return out

card = extrude(rr(0, 0.7, 1.15, 0.7, 0.16), 0.03, 0.014)
deck = extrude(rr(0, 0.46, 0.33, 0.46, 0.07), 0.09, 0.012)
meshes = [card, deck]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print(len(meshes), "meshes", sum(len(m) for m in meshes) // 3, "triangles")
