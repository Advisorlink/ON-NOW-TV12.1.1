"""Builds the 3D models for 5 Second Rule into mesh.bin and writes the track points to TrackData.kt.
# ruff: noqa: F821
Usage: gen_mesh.py <mesh.bin> <TrackData.kt> [track.json]"""
import math, struct, sys, os, json
import numpy as np

src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../chess/tools/gen_mesh.py")).read()
exec(src.split("ch, sd = frame()")[0])

SPACES = 16; W = 0.34; RIM = 0.05; OFF = (0.0, -0.06)

def centre():
    p = []
    for i in range(0, 121): a = math.radians(150 - 240 * i / 120); p.append((0.1 + 0.55 * math.cos(a), 0.42 + 0.55 * math.sin(a)))
    p.append((-0.3, -0.13))
    for i in range(1, 16): a = math.radians(90 + 90 * i / 15); p.append((-0.3 + 0.2 * math.cos(a), -0.33 + 0.2 * math.sin(a)))
    p.append((-0.5, -0.65))
    for i in range(1, 16): a = math.radians(180 + 90 * i / 15); p.append((-0.3 + 0.2 * math.cos(a), -0.65 + 0.2 * math.sin(a)))
    p.append((0.7, -0.85))
    # resample evenly
    ln = [0.0]
    for i in range(1, len(p)): ln.append(ln[-1] + math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]))
    def at(s):
        s = min(max(s, 0.0), ln[-1]); j = 1
        while j < len(ln) - 1 and ln[j] < s: j += 1
        f = (s - ln[j - 1]) / max(1e-9, ln[j] - ln[j - 1])
        return (p[j - 1][0] + (p[j][0] - p[j - 1][0]) * f + OFF[0], p[j - 1][1] + (p[j][1] - p[j - 1][1]) * f + OFF[1])
    return at, ln[-1]

AT, LEN = centre()
STEP = LEN / (SPACES - 1)

def frame_at(s):
    a, b = AT(s - 0.004), AT(s + 0.004); t = norm((b[0] - a[0], b[1] - a[1])); c = AT(s)
    return c, (-t[1], t[0])

def strip(s0, s1, half, y, walls=False):
    out = []; n = max(2, int((s1 - s0) / 0.03)); up = (0, 1, 0)
    for i in range(n):
        (c0, n0), (c1, n1) = frame_at(s0 + (s1 - s0) * i / n), frame_at(s0 + (s1 - s0) * (i + 1) / n)
        def P(c, nn, k, yy, nor): return (c[0] + nn[0] * half * k, yy, c[1] + nn[1] * half * k) + nor
        a, b, cc, d = P(c0, n0, -1, y, up), P(c0, n0, 1, y, up), P(c1, n1, 1, y, up), P(c1, n1, -1, y, up)
        out += [a, b, cc, a, cc, d]
        if walls:
            for k in (-1, 1):
                w0 = (n0[0] * k, 0, n0[1] * k); w1 = (n1[0] * k, 0, n1[1] * k)
                out += [P(c0, n0, k, y, w0), P(c1, n1, k, y, w1), P(c0, n0, k, 0, w0), P(c0, n0, k, 0, w0), P(c1, n1, k, y, w1), P(c1, n1, k, 0, w1)]
    return out

def move(m, dx, dy, dz): return [(v[0] + dx, v[1] + dy, v[2] + dz, v[3], v[4], v[5]) for v in m]

def tube(path, r, segs=8):
    out = []; rings = []
    for i, c in enumerate(path):
        a, b = path[max(0, i - 1)], path[min(len(path) - 1, i + 1)]; t = norm((b[0] - a[0], b[1] - a[1], b[2] - a[2]))
        u = norm((t[2], 0, -t[0])); v = (t[1] * u[2] - t[2] * u[1], t[2] * u[0] - t[0] * u[2], t[0] * u[1] - t[1] * u[0])
        ring = []
        for k in range(segs + 1):
            ang = 2 * math.pi * k / segs; n = tuple(u[j] * math.cos(ang) + v[j] * math.sin(ang) for j in range(3))
            ring.append((c[0] + n[0] * r, c[1] + n[1] * r, c[2] + n[2] * r) + n)
        rings.append(ring)
    for i in range(len(rings) - 1):
        for k in range(segs):
            a, b, c, d = rings[i][k], rings[i][k + 1], rings[i + 1][k + 1], rings[i + 1][k]
            out += [a, b, c, a, c, d]
    return out

DANGER = (5, 13)
def tiles(which):
    out = []
    for i in range(1, SPACES - 1):
        if (i in DANGER) == which: out += strip(i * STEP - STEP / 2 + 0.012, i * STEP + STEP / 2 - 0.012, W / 2, 0.075, True)
    return out

disc = lathe([(0.25, 0), (0.25, 0.085), (0.21, 0.105), (0, 0.105)], 28)
s0, s1 = AT(0), AT(LEN)
base = strip(0, LEN, W / 2 + RIM, 0.055, True) + move(disc, s0[0], 0, s0[1]) + move(disc, s1[0], 0, s1[1])

pawn_m = lathe([(1.0, 0), (1.0, 0.12)] + bez((1.0, 0.12), (1.0, 0.3), (0.75, 0.36), 4) + bez((0.75, 0.36), (0.32, 0.8), (0.28, 1.5), 6) + collar(0.28, 1.5, 0.26) + ball(2.1, 0.5, -62), 20)

cap = lathe([(0.27, 0), (0.27, 0.06), (0.23, 0.09), (0, 0.09)], 24)
caps = cap + move(lathe([(0, 0), (0.23, 0), (0.27, 0.03), (0.27, 0.09), (0.12, 0.1), (0.1, 0.13), (0, 0.13)], 24), 0, 0.68, 0)
helix = tube([(0.1 * math.cos(f * 8 * math.pi), 0.63 - 0.5 * f, 0.1 * math.sin(f * 8 * math.pi)) for f in [i / 96 for i in range(97)]], 0.04)
glass = lathe([(0.2, 0.09), (0.2, 0.68)], 24)
marble = sphere((0, 0, 0), 1.0, 8)
deck = box((0, 0.07, 0), (0.5, 0.14, 0.7))

meshes = [pawn_m, tiles(False), tiles(True), base, caps, helix, glass, marble, deck]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
pts = [AT(i * STEP) for i in range(SPACES)]
with open(sys.argv[2], "w") as f:
    f.write("package tv.onnow.fivesecond\n\n/** Written by tools/gen_mesh.py: the centre of each space on the 5-shaped track, in board units. */\nobject TrackData {\n")
    f.write("    val X = floatArrayOf(" + ", ".join("%.4ff" % p[0] for p in pts) + ")\n    val Z = floatArrayOf(" + ", ".join("%.4ff" % p[1] for p in pts) + ")\n}\n")
if len(sys.argv) > 3: json.dump(pts, open(sys.argv[3], "w"))
print([len(m) // 3 for m in meshes], "triangles; spacing %.3f" % STEP)
