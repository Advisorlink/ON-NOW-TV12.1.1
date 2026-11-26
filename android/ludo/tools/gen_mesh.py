"""Builds the 3D models for Ludo into mesh.bin: pawn, die body, die pips, board edge, board sides.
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
ch, sd = frame()
meshes = [pawn, body, pips, ch, sd]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print([len(m) // 3 for m in meshes], "triangles")
