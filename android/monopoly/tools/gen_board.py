"""Paints the Monopoly board face, the logo, the launcher icon and banner. The top of board.jpg is the far side of the table.
Usage: gen_board.py <app/src/main dir>"""
import math, sys, os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

OUT = sys.argv[1]
S = 320; U = 12.8; M = 0.3; C = 1.6; N = int(U * S)
BOLD = "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"
if not os.path.exists(BOLD): BOLD = "/usr/share/fonts/truetype/freefont/FreeSansBold.ttf"
def font(px): return ImageFont.truetype(BOLD, px)
GROUPS = ["#8B4A32", "#A9E0FA", "#D93A96", "#F7941D", "#ED1B24", "#FEF200", "#1FB25A", "#0072BB"]
PAPER = "#CFE8D2"; INK = "#111111"
# kind: s street, r station, u utility, c chance, k community chest, t tax, x corner
B = [("x", "GO"), ("s", "OLD KENT|ROAD", 60, 0), ("k",), ("s", "WHITECHAPEL|ROAD", 60, 0), ("t", "INCOME|TAX", 200), ("r", "KINGS CROSS|STATION"),
     ("s", "THE ANGEL|ISLINGTON", 100, 1), ("c",), ("s", "EUSTON|ROAD", 100, 1), ("s", "PENTONVILLE|ROAD", 120, 1), ("x", "JAIL"),
     ("s", "PALL|MALL", 140, 2), ("u", "ELECTRIC|COMPANY", 0), ("s", "WHITEHALL", 140, 2), ("s", "NORTHUMB'D|AVENUE", 160, 2), ("r", "MARYLEBONE|STATION"),
     ("s", "BOW|STREET", 180, 3), ("k",), ("s", "MARLBOROUGH|STREET", 180, 3), ("s", "VINE|STREET", 200, 3), ("x", "PARK"),
     ("s", "STRAND", 220, 4), ("c",), ("s", "FLEET|STREET", 220, 4), ("s", "TRAFALGAR|SQUARE", 240, 4), ("r", "FENCHURCH ST|STATION"),
     ("s", "LEICESTER|SQUARE", 260, 5), ("s", "COVENTRY|STREET", 260, 5), ("u", "WATER|WORKS", 1), ("s", "PICCADILLY", 280, 5), ("x", "GOJAIL"),
     ("s", "REGENT|STREET", 300, 6), ("s", "OXFORD|STREET", 300, 6), ("k",), ("s", "BOND|STREET", 320, 6), ("r", "LIVERPOOL ST|STATION"),
     ("c",), ("s", "PARK|LANE", 350, 7), ("t", "SUPER|TAX", 100), ("s", "MAYFAIR", 400, 7)]

def lines(d, text, cx, y, px, fill=INK, gap=1.12, maxw=None):
    for ln in text.split("|"):
        f = font(px)
        while maxw and d.textlength(ln, font=f) > maxw and f.size > 12: f = font(f.size - 2)
        d.text((cx, y), ln, font=f, fill=fill, anchor="ma"); y += int(px * gap)
    return y

def loco(d, cx, cy, k=1.0, col=INK):
    d.rounded_rectangle([cx - 80 * k, cy - 20 * k, cx + 70 * k, cy + 40 * k], 10 * k, fill=col); d.rectangle([cx + 10 * k, cy - 70 * k, cx + 70 * k, cy - 20 * k], fill=col)
    d.rectangle([cx - 62 * k, cy - 55 * k, cx - 38 * k, cy - 20 * k], fill=col); d.rectangle([cx - 72 * k, cy - 68 * k, cx - 28 * k, cy - 52 * k], fill=col)
    for x in (-50, 0, 50): d.ellipse([cx + (x - 22) * k, cy + 24 * k, cx + (x + 22) * k, cy + 68 * k], fill=col, outline=PAPER, width=int(5 * k))
    d.rectangle([cx + 24 * k, cy - 56 * k, cx + 56 * k, cy - 32 * k], fill=PAPER)

def cell(i):
    b = B[i]; im = Image.new("RGB", (S, int(C * S)), PAPER); d = ImageDraw.Draw(im); w, h = im.size; k = b[0]
    if k == "s":
        d.rectangle([0, 0, w, 116], fill=GROUPS[b[3]]); d.line([0, 116, w, 116], fill=INK, width=8)
        lines(d, b[1], w // 2, 150, 38, maxw=w - 30); d.text((w // 2, h - 26), "£%d" % b[2], font=font(40), fill=INK, anchor="ms")
    elif k == "r":
        lines(d, b[1], w // 2, 36, 36, maxw=w - 30); loco(d, w // 2, 258); d.text((w // 2, h - 26), "£200", font=font(40), fill=INK, anchor="ms")
    elif k == "u":
        lines(d, b[1], w // 2, 36, 38, maxw=w - 30); cx, cy = w // 2, 262
        if b[2] == 0:
            d.ellipse([cx - 62, cy - 86, cx + 62, cy + 38], fill="#FFD21F", outline=INK, width=7); d.rectangle([cx - 30, cy + 34, cx + 30, cy + 80], fill="#666", outline=INK, width=6)
            d.line([cx - 18, cy + 30, cx - 8, cy - 26, cx + 8, cy - 26, cx + 18, cy + 30], fill=INK, width=6)
        else:
            d.polygon([(cx, cy - 96), (cx + 66, cy + 16), (cx - 66, cy + 16)], fill="#2A8CF0"); d.ellipse([cx - 68, cy - 46, cx + 68, cy + 84], fill="#2A8CF0")
            d.arc([cx - 44, cy - 20, cx + 40, cy + 62], 100, 170, fill="white", width=10)
        d.text((w // 2, h - 26), "£150", font=font(40), fill=INK, anchor="ms")
    elif k == "c":
        col = ["#F7941D", "#ED1B24", "#0072BB"][[7, 22, 36].index(i)]
        lines(d, "CHANCE", w // 2, 40, 44); d.text((w // 2, 300), "?", font=font(300), fill=col, anchor="mm", stroke_width=6, stroke_fill=INK)
    elif k == "k":
        lines(d, "COMMUNITY|CHEST", w // 2, 36, 38); cx, cy = w // 2, 300
        d.rounded_rectangle([cx - 100, cy - 50, cx + 100, cy + 80], 12, fill="#2A8CF0", outline=INK, width=7); d.pieslice([cx - 100, cy - 120, cx + 100, cy + 20], 180, 360, fill="#1B5FB0", outline=INK, width=7)
        d.rectangle([cx - 20, cy - 66, cx + 20, cy - 8], fill="#FFD21F", outline=INK, width=6)
    elif k == "t":
        lines(d, b[1], w // 2, 40, 42); cx, cy = w // 2, 280
        if b[2] == 200: d.polygon([(cx, cy - 70), (cx + 60, cy), (cx, cy + 70), (cx - 60, cy)], fill=INK); d.polygon([(cx, cy - 42), (cx + 36, cy), (cx, cy + 42), (cx - 36, cy)], fill=PAPER)
        else: d.ellipse([cx - 62, cy - 30, cx + 62, cy + 70], outline="#C9A227", width=22); d.polygon([(cx, cy - 86), (cx + 34, cy - 30), (cx - 34, cy - 30)], fill="#59C7F2", outline=INK)
        d.text((w // 2, h - 26), "PAY £%d" % b[2], font=font(40), fill=INK, anchor="ms")
    d.rectangle([0, 0, w - 1, h - 1], outline=INK, width=5)
    return im

def spin(im, deg):
    big = Image.new("RGBA", im.size, (0, 0, 0, 0)); big.paste(im, (0, 0)); return big.rotate(deg, expand=True, resample=Image.BICUBIC)

def corner(i):
    n = int(C * S); im = Image.new("RGB", (n, n), PAPER); d = ImageDraw.Draw(im); name = B[i][1]
    def tilted(draw, deg=45):
        layer = Image.new("RGBA", (n, n), (0, 0, 0, 0)); draw(ImageDraw.Draw(layer)); r = layer.rotate(deg, resample=Image.BICUBIC); im.paste(r, (0, 0), r)
    if name == "GO":
        def g(q):
            lines(q, "COLLECT|£200 SALARY|AS YOU PASS", n // 2, 70, 34); q.text((n // 2, 300), "GO", font=font(210), fill="#ED1B24", anchor="mm", stroke_width=7, stroke_fill=INK)
            q.polygon([(90, 420), (150, 380), (150, 406), (420, 406), (420, 434), (150, 434), (150, 460)], fill="#ED1B24", outline=INK)
        tilted(g)
    elif name == "JAIL":
        d.rectangle([150, 0, n, n - 150], fill="#F7941D", outline=INK, width=6)
        def g(q):
            q.rectangle([190, 150, 330, 300], fill=PAPER, outline=INK, width=7)
            for x in (225, 260, 295): q.line([x, 150, x, 300], fill=INK, width=9)
            q.text((260, 120), "IN", font=font(52), fill=INK, anchor="mm"); q.text((260, 336), "JAIL", font=font(52), fill=INK, anchor="mm")
        layer = Image.new("RGBA", (n - 150, n - 150), (0, 0, 0, 0)); q = ImageDraw.Draw(layer)
        q.rectangle([110, 110, 250, 250], fill=PAPER, outline=INK, width=7)
        for x in (145, 180, 215): q.line([x, 110, x, 250], fill=INK, width=9)
        q.text((180, 72), "IN", font=font(54), fill=INK, anchor="mm"); q.text((180, 292), "JAIL", font=font(54), fill=INK, anchor="mm")
        r = layer.rotate(45, resample=Image.BICUBIC); im.paste(r, (150, 0), r)
        d.text((n // 2 + 70, n - 74), "VISITING", font=font(48), fill=INK, anchor="mm")
        t = Image.new("RGBA", (n, 150), (0, 0, 0, 0)); ImageDraw.Draw(t).text((n // 2 - 70, 75), "JUST", font=font(48), fill=INK, anchor="mm"); t = t.rotate(-90, expand=True); im.paste(t, (0, 0), t)
    elif name == "PARK":
        def g(q):
            q.text((n // 2, 110), "FREE", font=font(84), fill=INK, anchor="mm"); q.text((n // 2, 420), "PARKING", font=font(72), fill=INK, anchor="mm")
            cx, cy = n // 2, 262; q.rounded_rectangle([cx - 120, cy - 10, cx + 120, cy + 50], 22, fill="#ED1B24", outline=INK, width=6)
            q.polygon([(cx - 70, cy - 10), (cx - 40, cy - 66), (cx + 46, cy - 66), (cx + 80, cy - 10)], fill="#ED1B24", outline=INK)
            for x in (-66, 66): q.ellipse([cx + x - 30, cy + 22, cx + x + 30, cy + 82], fill=INK, outline=PAPER, width=6)
        tilted(g)
    else:
        def g(q):
            q.text((n // 2, 96), "GO TO", font=font(84), fill=INK, anchor="mm"); q.text((n // 2, 424), "JAIL", font=font(96), fill=INK, anchor="mm")
            cx, cy = n // 2, 260; q.ellipse([cx - 70, cy - 70, cx + 70, cy + 70], fill="#0072BB", outline=INK, width=7)
            q.polygon([(cx - 20, cy - 34), (cx + 44, cy), (cx - 20, cy + 34)], fill="white")
        tilted(g)
    d.rectangle([0, 0, n - 1, n - 1], outline=INK, width=5)
    return im

def logo(w, glow=True):
    h = int(w * 0.3); pad = int(w * 0.09) if glow else 0
    im = Image.new("RGBA", (w + 2 * pad, h + 2 * pad), (0, 0, 0, 0))
    if glow:
        g = Image.new("RGBA", im.size, (0, 0, 0, 0)); ImageDraw.Draw(g).rounded_rectangle([pad, pad, pad + w, pad + h], h // 6, fill=(255, 40, 60, 235))
        im = g.filter(ImageFilter.GaussianBlur(pad * 0.42))
    d = ImageDraw.Draw(im); r = h // 7
    d.rounded_rectangle([pad, pad, pad + w, pad + h], r, fill="#B30F16"); d.rounded_rectangle([pad, pad, pad + w, pad + int(h * 0.94)], r, fill="#ED1B24")
    d.rounded_rectangle([pad + h // 12, pad + h // 12, pad + w - h // 12, pad + h - h // 9], r - h // 14, outline="white", width=max(3, h // 34))
    f = font(int(h * 0.62))
    while d.textlength("MONOPOLY", font=f) > w * 0.86: f = font(f.size - 2)
    d.text((pad + w // 2, pad + int(h * 0.47)), "MONOPOLY", font=f, fill="white", anchor="mm", stroke_width=max(2, h // 38), stroke_fill=INK)
    return im

board = Image.new("RGB", (N, N), "#F3F0E4")
inner = [int(M * S), int(M * S), N - int(M * S), N - int(M * S)]
ImageDraw.Draw(board).rectangle(inner, fill=PAPER)
for i in range(40):
    side, k = divmod(i, 10); off = 1.1 if k == 0 else 1.4 + k
    cx, cy = [(U - off, U - 1.1), (1.1, U - off), (off, 1.1), (U - 1.1, off)][side]
    t = spin(corner(i) if k == 0 else cell(i), 0 if i == 10 else -90 * side)
    board.paste(t, (int(round(cx * S - t.size[0] / 2)), int(round(cy * S - t.size[1] / 2))), t)
d = ImageDraw.Draw(board)
d.rectangle(inner, outline=INK, width=14)
big = logo(2300, False).rotate(45, expand=True, resample=Image.BICUBIC); board.paste(big, ((N - big.size[0]) // 2, (N - big.size[1]) // 2), big)
for name, col, cx, cy in (("CHANCE", "#F7941D", 0.29, 0.29), ("COMMUNITY|CHEST", "#2A8CF0", 0.71, 0.71)):
    t = Image.new("RGBA", (900, 620), (0, 0, 0, 0)); q = ImageDraw.Draw(t)
    q.rounded_rectangle([10, 10, 890, 610], 50, fill=col, outline=INK, width=12); q.rounded_rectangle([50, 50, 850, 570], 30, outline="white", width=8)
    lines(q, name, 450, 310 - 60 * len(name.split("|")), 110, fill="white")
    t = t.rotate(45, expand=True, resample=Image.BICUBIC); board.paste(t, (int(cx * N - t.size[0] / 2), int(cy * N - t.size[1] / 2)), t)
board = board.resize((2048, 2048), Image.LANCZOS)
board.save(os.path.join(OUT, "assets/board.jpg"), quality=90)

for k, (name, col) in enumerate((("CHANCE", "#F7941D"), ("COMMUNITY|CHEST", "#2A8CF0"))):
    t = Image.new("RGB", (512, 348), col); q = ImageDraw.Draw(t); q.rounded_rectangle([22, 22, 490, 326], 22, outline="white", width=6)
    lines(q, name, 256, 176 - 36 * len(name.split("|")), 64, fill="white"); t.save(os.path.join(OUT, "assets/deck%d.jpg" % k), quality=88)
lg = logo(620); lg.save(os.path.join(OUT, "assets/web/logo.png"), optimize=True)
def badge(w, h):
    im = Image.new("RGB", (w, h), "#070A24"); d = ImageDraw.Draw(im)
    for r in range(max(w, h), 0, -6):
        k = r / max(w, h); d.ellipse([w / 2 - r, h * 0.45 - r, w / 2 + r, h * 0.45 + r], fill=(int(8 + 26 * (1 - k)), int(10 + 30 * (1 - k)), int(36 + 90 * (1 - k))))
    l = logo(int(w * 0.8)); im.paste(l, ((w - l.size[0]) // 2, (h - l.size[1]) // 2), l); return im
badge(256, 256).save(os.path.join(OUT, "res/drawable/icon.png"), optimize=True)
badge(320, 180).save(os.path.join(OUT, "res/drawable/banner.png"), optimize=True)
print("board", board.size, "logo", lg.size)
