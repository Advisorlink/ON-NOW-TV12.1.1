"""Builds the 3D chess models (pos+normal triangles) into mesh.bin. Units: base radius = 1."""
import math, struct, sys
import numpy as np

def norm(v):
    l = math.sqrt(sum(c * c for c in v)) or 1.0
    return tuple(c / l for c in v)

def bez(p0, p1, p2, n=6):
    return [((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0], (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]) for t in [i / n for i in range(1, n + 1)]]

def ball(cy, r, a0=-70, a1=90, n=9):
    return [(r * math.cos(math.radians(a0 + (a1 - a0) * i / n)), cy + r * math.sin(math.radians(a0 + (a1 - a0) * i / n))) for i in range(n + 1)]

def lathe(prof, segs=28, crease=42):
    prof = [p for i, p in enumerate(prof) if i == 0 or math.hypot(p[0] - prof[i - 1][0], p[1] - prof[i - 1][1]) > 1e-5]
    sn = []
    for i in range(len(prof) - 1):
        dr, dy = prof[i + 1][0] - prof[i][0], prof[i + 1][1] - prof[i][1]
        l = math.hypot(dr, dy); sn.append((dy / l, -dr / l))
    def vn(i, seg):
        o = seg - 1 if i == seg else seg + 1
        if o < 0 or o >= len(sn): return sn[seg]
        a, b = sn[seg], sn[o]
        if a[0] * b[0] + a[1] * b[1] < math.cos(math.radians(crease)): return a
        l = math.hypot(a[0] + b[0], a[1] + b[1]); return ((a[0] + b[0]) / l, (a[1] + b[1]) / l)
    out = []
    for i in range(len(sn)):
        (r0, y0), (r1, y1) = prof[i], prof[i + 1]; n0, n1 = vn(i, i), vn(i + 1, i)
        for s in range(segs):
            a0, a1 = 2 * math.pi * s / segs, 2 * math.pi * (s + 1) / segs
            def P(r, y, a, n): return (r * math.cos(a), y, r * math.sin(a), n[0] * math.cos(a), n[1], n[0] * math.sin(a))
            p00, p01, p10, p11 = P(r0, y0, a0, n0), P(r0, y0, a1, n0), P(r1, y1, a0, n1), P(r1, y1, a1, n1)
            if r0 > 1e-6: out += [p00, p10, p01]
            if r1 > 1e-6: out += [p01, p10, p11]
    return out

def sphere(c, r, n=10):
    out = []
    for i in range(n):
        for j in range(2 * n):
            def P(u, v):
                t, f = math.pi * u / n, math.pi * v / n
                d = (math.sin(t) * math.cos(f), math.cos(t), math.sin(t) * math.sin(f))
                return (c[0] + r * d[0], c[1] + r * d[1], c[2] + r * d[2]) + d
            out += [P(i, j), P(i + 1, j), P(i, j + 1), P(i, j + 1), P(i + 1, j), P(i + 1, j + 1)]
    return out

def box(c, s, yaw=0.0):
    hx, hy, hz = s[0] / 2, s[1] / 2, s[2] / 2; out = []
    faces = [((1, 0, 0), (0, 1, 0), (0, 0, 1)), ((-1, 0, 0), (0, 0, 1), (0, 1, 0)), ((0, 1, 0), (0, 0, 1), (1, 0, 0)), ((0, -1, 0), (1, 0, 0), (0, 0, 1)), ((0, 0, 1), (1, 0, 0), (0, 1, 0)), ((0, 0, -1), (0, 1, 0), (1, 0, 0))]
    ca, sa = math.cos(yaw), math.sin(yaw)
    def rot(v): return (v[0] * ca + v[2] * sa, v[1], -v[0] * sa + v[2] * ca)
    for n, u, v in faces:
        def P(a, b):
            p = tuple((n[k] + a * u[k] + b * v[k]) * (hx, hy, hz)[k] for k in range(3)); p = rot(p); nn = rot(n)
            return (c[0] + p[0], c[1] + p[1], c[2] + p[2]) + nn
        out += [P(-1, -1), P(1, -1), P(1, 1), P(-1, -1), P(1, 1), P(-1, 1)]
    return out

def ears(poly):
    idx = list(range(len(poly))); tris = []
    def area(a, b, c): return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
    if sum(area((0, 0), poly[i], poly[(i + 1) % len(poly)]) for i in range(len(poly))) < 0: idx.reverse()
    guard = 0
    while len(idx) > 3 and guard < 5000:
        guard += 1
        for k in range(len(idx)):
            i0, i1, i2 = idx[k - 1], idx[k], idx[(k + 1) % len(idx)]; a, b, c = poly[i0], poly[i1], poly[i2]
            if area(a, b, c) <= 1e-9: continue
            if any(area(a, b, poly[j]) > 0 and area(b, c, poly[j]) > 0 and area(c, a, poly[j]) > 0 for j in idx if j not in (i0, i1, i2)): continue
            tris.append((i0, i1, i2)); idx.pop(k); break
    tris.append(tuple(idx)); return tris

def extrude(poly, half, bevel=0.07, crease=50):
    """poly in the x-y plane, thickness along z, with a small bevel on both faces."""
    n = len(poly); out = []
    cx = sum(p[0] for p in poly) / n; cy = sum(p[1] for p in poly) / n
    inner = []
    for i in range(n):
        a, b, c = poly[i - 1], poly[i], poly[(i + 1) % n]
        e0 = norm((b[1] - a[1], -(b[0] - a[0]))); e1 = norm((c[1] - b[1], -(c[0] - b[0])))
        m = norm((e0[0] + e1[0], e0[1] + e1[1])); inner.append((b[0] - m[0] * bevel, b[1] - m[1] * bevel))
    sign = 1.0
    area2 = sum(poly[i][0] * poly[(i + 1) % n][1] - poly[(i + 1) % n][0] * poly[i][1] for i in range(n))
    if area2 > 0:  # CCW: outward edge normal is (dy, -dx)
        pass
    else:
        sign = -1.0; inner = []
        for i in range(n):
            a, b, c = poly[i - 1], poly[i], poly[(i + 1) % n]
            e0 = norm((-(b[1] - a[1]), (b[0] - a[0]))); e1 = norm((-(c[1] - b[1]), (c[0] - b[0])))
            m = norm((e0[0] + e1[0], e0[1] + e1[1])); inner.append((b[0] - m[0] * bevel, b[1] - m[1] * bevel))
    en = []
    for i in range(n):
        a, b = poly[i], poly[(i + 1) % n]; en.append(norm((sign * (b[1] - a[1]), -sign * (b[0] - a[0]))))
    def vnorm(i, e):
        o = (e - 1) % n if i == e else (e + 1) % n
        a, b = en[e], en[o]
        if a[0] * b[0] + a[1] * b[1] < math.cos(math.radians(crease)): return a
        return norm((a[0] + b[0], a[1] + b[1]))
    zi = half - bevel
    for i in range(n):
        j = (i + 1) % n; n0, n1 = vnorm(i, i), vnorm(j, i)
        a0 = (poly[i][0], poly[i][1], -zi, n0[0], n0[1], 0); a1 = (poly[i][0], poly[i][1], zi, n0[0], n0[1], 0)
        b0 = (poly[j][0], poly[j][1], -zi, n1[0], n1[1], 0); b1 = (poly[j][0], poly[j][1], zi, n1[0], n1[1], 0)
        out += [a0, b0, a1, a1, b0, b1]
        for s in (1, -1):
            k0 = norm((n0[0], n0[1], s)); k1 = norm((n1[0], n1[1], s))
            p0 = (poly[i][0], poly[i][1], s * zi) + k0; p1 = (poly[j][0], poly[j][1], s * zi) + k1
            q0 = (inner[i][0], inner[i][1], s * half) + k0; q1 = (inner[j][0], inner[j][1], s * half) + k1
            out += [p0, p1, q0, q0, p1, q1]
    for t in ears(inner):
        for s in (1, -1):
            out += [(inner[k][0], inner[k][1], s * half, 0, 0, s) for k in t]
    return out

BASE = [(0, 0), (1.0, 0), (1.0, 0.1)] + bez((1.0, 0.1), (1.0, 0.3), (0.8, 0.34), 4) + [(0.8, 0.42)] + bez((0.8, 0.42), (0.78, 0.6), (0.56, 0.66), 4)

def stem(r0, y0, r1, y1, n=6):
    return bez((r0, y0), (r1 * 0.9, (y0 + y1) / 2), (r1, y1), n)

def collar(r, y, w=0.2, t=0.14):
    return [(r, y), (r + w, y + t * 0.3), (r + w, y + t * 0.7), (r, y + t)]

def pawn():
    p = BASE + stem(0.56, 0.66, 0.3, 1.55) + collar(0.3, 1.55, 0.26) + ball(2.12, 0.46, -62)
    return lathe(p)

def bishop():
    p = BASE + stem(0.56, 0.66, 0.27, 2.2) + collar(0.27, 2.2, 0.26) + collar(0.27, 2.36, 0.14, 0.1)
    p += bez((0.27, 2.46), (0.5, 2.7), (0.44, 3.0), 5) + bez((0.44, 3.0), (0.36, 3.4), (0.1, 3.62), 5) + ball(3.72, 0.13, -50)
    m = lathe(p)
    return m + box((0.26, 3.2, 0.0), (0.5, 0.07, 1.0), 0.0)[:0]

def rook():
    p = BASE + stem(0.56, 0.66, 0.5, 2.0, 4) + bez((0.5, 2.0), (0.52, 2.25), (0.74, 2.32), 4) + [(0.74, 2.78), (0.52, 2.78), (0.52, 2.6), (0, 2.6)]
    m = lathe(p)
    for k in range(6):
        a = 2 * math.pi * k / 6
        m += box((0.63 * math.cos(a), 2.88, 0.63 * math.sin(a)), (0.22, 0.2, 0.36), -a)
    return m

def queen():
    p = BASE + stem(0.56, 0.66, 0.25, 2.85) + collar(0.25, 2.85, 0.3) + collar(0.25, 3.03, 0.16, 0.1)
    p += bez((0.25, 3.13), (0.3, 3.45), (0.62, 3.72), 5) + [(0.5, 3.72)] + bez((0.5, 3.72), (0.4, 3.95), (0, 3.98), 5)
    m = lathe(p)
    for k in range(8):
        a = 2 * math.pi * k / 8
        m += sphere((0.56 * math.cos(a), 3.78, 0.56 * math.sin(a)), 0.12, 6)
    return m + sphere((0, 4.1, 0), 0.16, 8)

def king():
    p = BASE + stem(0.56, 0.66, 0.27, 3.05) + collar(0.27, 3.05, 0.3) + collar(0.27, 3.23, 0.16, 0.1)
    p += bez((0.27, 3.33), (0.3, 3.7), (0.6, 4.0), 5) + [(0.6, 4.08)] + bez((0.6, 4.08), (0.5, 4.3), (0, 4.32), 5)
    m = lathe(p)
    return m + box((0, 4.62, 0), (0.17, 0.66, 0.17)) + box((0, 4.7, 0), (0.52, 0.17, 0.17))

def knight():
    p = BASE + [(0.56, 0.66), (0.62, 0.74), (0.62, 0.86), (0, 0.86)]
    m = lathe(p)
    horse = [(0.52, 0.8), (0.6, 1.3), (0.62, 1.9), (0.56, 2.5), (0.42, 2.98), (0.24, 3.3), (0.1, 3.72), (-0.04, 3.36), (-0.3, 3.2), (-0.56, 2.9), (-0.8, 2.55),
             (-0.9, 2.3), (-0.82, 2.1), (-0.58, 2.12), (-0.36, 2.22), (-0.2, 2.1), (-0.26, 1.75), (-0.42, 1.35), (-0.52, 0.8)]
    m += extrude(horse, 0.36, 0.1)
    m += sphere((-0.36, 2.86, 0.36), 0.07, 5) + sphere((-0.36, 2.86, -0.36), 0.07, 5)
    return m

def frame():
    """Bevelled edge and sides of the board slab; the playing surface is a separate textured quad."""
    H = 1.2; ch, sd = [], []
    prof_ch = [(H - 0.03, 0.0), (H, -0.03)]; prof_sd = [(H, -0.03), (H, -0.15)]
    for k in range(4):
        a = math.pi / 2 * k; ca, sa = math.cos(a), math.sin(a)
        def R(x, y, z, nx, ny, nz): return (x * ca + z * sa, y, -x * sa + z * ca, nx * ca + nz * sa, ny, -nx * sa + nz * ca)
        for prof, dst, n in ((prof_ch, ch, norm((0, 1, 1))), (prof_sd, sd, (0, 0, 1))):
            (d0, y0), (d1, y1) = prof
            q = [R(-d0, y0, d0, *n), R(d0, y0, d0, *n), R(d1, y1, d1, *n), R(-d1, y1, d1, *n)]
            dst += [q[0], q[1], q[2], q[0], q[2], q[3]]
    return ch, sd

ch, sd = frame()
meshes = [pawn(), knight(), bishop(), rook(), queen(), king(), ch, sd]
with open(sys.argv[1], "wb") as f:
    f.write(struct.pack("<i", len(meshes)))
    for m in meshes: f.write(struct.pack("<i", len(m)))
    for m in meshes: f.write(np.asarray(m, dtype="<f4").tobytes())
print([len(m) // 3 for m in meshes], "triangles")
