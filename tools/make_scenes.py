#!/usr/bin/env python3
"""Draws photos of paper on tables with known corners, to test the page finder.

usage: make_scenes.py OUT_DIR [COUNT] [SEED]
Writes NNN_kind.png plus corners.csv (name,x0,y0 .. x3,y3 clockwise from top-left).
Rows with a name only are bare tables with no page on them.
"""
import csv, glob, math, os, random, sys
from multiprocessing import Pool
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1200, 1600
SEED = int(sys.argv[3]) if len(sys.argv) > 3 else 1000
BN = """নমুনা সমবায় সমিতি লিমিটেড, প্রধান কার্যালয়, ঢাকা
বিষয়: ২০২৬-২৭ অর্থবছরের বাজেট প্রস্তাব প্রসঙ্গে।
উপর্যুক্ত বিষয়ের প্রতি আপনার সদয় দৃষ্টি আকর্ষণ করা যাচ্ছে।
আগামী অর্থবছরের জন্য প্রয়োজনীয় যন্ত্রপাতি ক্রয় ও রক্ষণাবেক্ষণ
বাবদ মোট ৩,৫০,০০০ টাকা বরাদ্দ রাখার অনুরোধ করা হলো।""".split("\n")
EN = """Contract Agreement No. 2026/114 dated 12 December 2026
The meeting will be held at the head office at 10:30 AM on Sunday.
All department heads are requested to attend with the monthly report.
Please keep the attached schedule for your records and reply soon.""".split("\n")


def font(pattern, size):
    hit = sorted(glob.glob("/usr/share/fonts/**/" + pattern, recursive=True))
    return ImageFont.truetype(hit[0], size)


def page(kind, rng):
    w, h = {"card": (1012, 638), "receipt": (620, 1500), "land": (1414, 1000)}.get(kind, (1000, 1414))
    tint = rng.choice([(252, 252, 250), (246, 244, 238), (255, 255, 255), (240, 243, 248)])
    if kind == "card":
        tint = rng.choice([(196, 222, 214), (222, 228, 240), (238, 232, 214)])
    im = Image.new("RGB", (w, h), tint)
    d = ImageDraw.Draw(im)
    bn, en = font("NotoSansBengali-Regular.ttf", 26), font("NotoSans-Regular.ttf", 25)
    ink = (38, 38, 44)
    if kind == "card":
        d.rectangle((0, 0, w, 110), fill=(22, 98, 74))
        d.rectangle((50, 170, 300, 480), fill=(120, 110, 104))
        for i in range(6):
            d.text((350, 180 + i * 55), EN[i % 4][:30], font=en, fill=ink)
        return im
    if kind in ("table", "land"):
        d.text((w // 2 - 160, 50), "STOCK REGISTER FOR 2026", font=en, fill=ink)
        m = rng.choice([40, 60, 90])
        rows, cols = rng.randint(12, 24), rng.randint(5, 9)
        t, b = 130, h - rng.choice([60, 200])
        for r in range(rows + 1):
            y = t + (b - t) * r / rows
            d.line((m, y, w - m, y), fill=ink, width=3)
        for c in range(cols + 1):
            x = m + (w - 2 * m) * c / cols
            d.line((x, t, x, b), fill=ink, width=3)
        for r in range(rows):
            for c in range(cols):
                d.text((m + 8 + (w - 2 * m) * c / cols, t + 6 + (b - t) * r / rows), str(rng.randint(10, 9999)), font=en, fill=ink)
        return im
    if kind == "photo":
        d.rectangle((90, 120, w - 90, 720), fill=(52, 88, 130))
        d.ellipse((300, 220, 640, 620), fill=(214, 170, 90))
        y = 780
    elif kind == "header":
        d.rectangle((0, 0, w, 190), fill=(20, 60, 120))
        y = 240
    else:
        y = 90
    left = 70 if kind != "receipt" else 36
    while y < h - 110:
        bank, f = rng.choice([(BN, bn), (EN, en)])
        for t in bank:
            if y > h - 100:
                break
            d.text((left, y), t if kind != "receipt" else t[:32], font=f, fill=ink)
            y += 44
        y += 34
    if kind == "text" and rng.random() < 0.5:
        d.line([(700 + 12 * i, h - 90 + 24 * math.sin(i * 1.3)) for i in range(18)], fill=(30, 50, 160), width=5)
    return im


def noise_map(rs, w, h, cells):
    g = (rs.rand(cells, cells) * 255).astype("uint8")
    return np.asarray(Image.fromarray(g).resize((w, h), Image.BICUBIC)).astype(float) / 255


def background(kind, rng, rs):
    yy, xx = np.mgrid[0:H, 0:W].astype(float)
    if kind == "wood":
        base = np.array(rng.choice([(120, 78, 48), (92, 60, 40), (158, 112, 72)]), float)
        g = np.sin((yy * 0.055 + 9 * noise_map(rs, W, H, 9)) * 2.2) * 9 + (noise_map(rs, W, H, 60) - .5) * 22
        plank = ((yy // 270) % 2) * 12 - 34 * ((yy % 270) < 4)
        a = base + (g + plank)[..., None]
    elif kind == "lightwood":
        g = np.sin((xx * 0.04 + 7 * noise_map(rs, W, H, 7)) * 2) * 6 + (noise_map(rs, W, H, 80) - .5) * 14
        a = np.array((206, 180, 146), float) + g[..., None]
    elif kind == "white":
        a = np.array((214, 212, 208), float) + ((noise_map(rs, W, H, 5) - .5) * 18)[..., None]
    elif kind == "tile":
        a = np.array((176, 170, 160), float) + ((noise_map(rs, W, H, 30) - .5) * 26)[..., None]
        a[((xx % 420) < 7) | ((yy % 420) < 7)] = (118, 112, 106)
    elif kind == "cloth":
        s = (np.sin(xx * .5) * np.sin(yy * .5)) * 12 + 26 * (((xx // 60) + (yy // 60)) % 2)
        a = np.array(rng.choice([(70, 86, 120), (128, 58, 62)]), float) + s[..., None]
    elif kind == "clutter":
        a = np.array((104, 98, 94), float) + ((noise_map(rs, W, H, 40) - .5) * 20)[..., None]
        im = Image.fromarray(a.clip(0, 255).astype("uint8"))
        d = ImageDraw.Draw(im)
        for _ in range(5):
            x, y = rng.randint(-200, W), rng.choice([rng.randint(-250, 60), rng.randint(H - 200, H)])
            s = rng.randint(140, 420)
            t = rng.random() * 1.2
            pts = [(x + s * math.cos(t + k * math.pi / 2), y + s * math.sin(t + k * math.pi / 2)) for k in range(4)]
            d.polygon(pts, fill=tuple(rng.randint(30, 230) for _ in range(3)))
        a = np.asarray(im).astype(float)
    else:
        a = np.zeros((H, W, 3)) + np.array(rng.choice([(44, 46, 50), (70, 74, 70), (30, 40, 62)]), float)
        a += ((noise_map(rs, W, H, 12) - .5) * 12)[..., None]
    return a


def solve(src, dst):
    m, v = [], []
    for (x, y), (u, w) in zip(src, dst):
        m += [[x, y, 1, 0, 0, 0, -u * x, -u * y], [0, 0, 0, x, y, 1, -w * x, -w * y]]
        v += [u, w]
    return np.linalg.solve(np.array(m, float), np.array(v, float))


def corners(pw, ph, rng, tilt):
    """Projects the page through a pinhole camera so the perspective is physically right."""
    for _ in range(400):
        f = 1.15 * H
        ax, ay = math.radians(rng.uniform(-tilt, tilt)), math.radians(rng.uniform(-tilt * .7, tilt * .7))
        az = math.radians(rng.uniform(-22, 22) + (90 if rng.random() < .08 else 0))
        s = rng.uniform(.62, .95) * min(W / pw, H / ph)
        z0 = f
        pts = []
        for x, y in ((-pw / 2, -ph / 2), (pw / 2, -ph / 2), (pw / 2, ph / 2), (-pw / 2, ph / 2)):
            x, y = x * s, y * s
            x, y = x * math.cos(az) - y * math.sin(az), x * math.sin(az) + y * math.cos(az)
            y, z = y * math.cos(ax), y * math.sin(ax)
            x, z = x * math.cos(ay) + z * math.sin(ay), -x * math.sin(ay) + z * math.cos(ay)
            k = f / (z0 + z)
            pts.append((x * k + W / 2 + 0, y * k + H / 2 + 0))
        ox, oy = rng.uniform(-60, 60), rng.uniform(-70, 70)
        pts = [(x + ox, y + oy) for x, y in pts]
        if all(14 < x < W - 14 and 14 < y < H - 14 for x, y in pts):
            return pts
    raise RuntimeError("no fit")


PAGES = ["text", "table", "photo", "header", "card", "receipt", "land"]
BACKS = ["plain", "wood", "lightwood", "white", "tile", "cloth", "clutter"]


def empty(job):
    i, out = job
    rng, rs = random.Random(SEED + 4000 + i), np.random.RandomState(SEED + 4000 + i)
    kind = BACKS[i % 7]
    arr = background(kind, rng, rs) * rng.uniform(.75, 1.02) + rs.normal(0, rng.uniform(2, 8), (H, W, 3))
    name = f"e{i:02d}_empty_{kind}.png"
    Image.fromarray(arr.clip(0, 255).astype("uint8")).filter(ImageFilter.GaussianBlur(1)).save(os.path.join(out, name), compress_level=1)
    return [name]


def scene(job):
    i, out = job
    rng, rs = random.Random(SEED + i), np.random.RandomState(SEED + i)
    pk, bk = PAGES[i % 7], BACKS[(i // 7) % 7]
    p = page(pk, rng)
    pts = corners(*p.size, rng, 38 if i % 3 == 0 else 22)
    bg = background(bk, rng, rs)
    src = [(0, 0), (p.size[0], 0), p.size, (0, p.size[1])]
    co = solve(pts, src)
    warped = np.asarray(p.transform((W, H), Image.PERSPECTIVE, tuple(co), Image.BICUBIC)).astype(float)
    mask = Image.new("L", (W * 2, H * 2), 0)
    ImageDraw.Draw(mask).polygon([(x * 2, y * 2) for x, y in pts], fill=255)
    m = np.asarray(mask.resize((W, H), Image.BOX)).astype(float)[..., None] / 255
    shade = Image.new("L", (W, H), 0)
    ImageDraw.Draw(shade).polygon([(x + 10, y + 14) for x, y in pts], fill=120 if bk != "white" else 70)
    shade = np.asarray(shade.filter(ImageFilter.GaussianBlur(11))).astype(float)[..., None] / 255
    img = bg * (1 - .55 * shade) * (1 - m) + warped * m
    yy, xx = np.mgrid[0:H, 0:W].astype(float)
    a = rng.uniform(0, 6.28)
    light = 1 - .30 * ((np.cos(a) * (xx / W - .5) + np.sin(a) * (yy / H - .5)) + .5)
    if i % 4 == 1:  # the phone's own shadow falling across the page
        x0 = rng.uniform(.2, .8) * W
        light *= 1 - .38 / (1 + np.exp(-(xx - x0 + .4 * (yy - H / 2)) / 26))
    warm = np.array(rng.choice([(1, 1, 1), (1.04, .99, .90), (.95, 1, 1.05)]))
    img = img * light[..., None] * warm * rng.uniform(.75, 1.02)
    im = Image.fromarray(img.clip(0, 255).astype("uint8")).filter(ImageFilter.GaussianBlur(rng.uniform(.5, 1.6)))
    if i % 9 == 4:  # a thumb holding one side
        d = ImageDraw.Draw(im)
        (x0, y0), (x1, y1) = pts[1], pts[2]
        x, y = x0 + .6 * (x1 - x0), y0 + .6 * (y1 - y0)
        d.ellipse((x - 70, y - 48, x + 150, y + 48), fill=(198, 150, 122))
    grain = rng.uniform(2, 8)  # phones clean up colour noise far better than brightness noise
    arr = np.asarray(im).astype(float) + rs.normal(0, grain, (H, W, 1)) + rs.normal(0, grain * .4, (H, W, 3))
    name = f"{i:03d}_{pk}_{bk}.png"
    Image.fromarray(arr.clip(0, 255).astype("uint8")).save(os.path.join(out, name), compress_level=1)
    s = min(range(4), key=lambda k: pts[k][0] + pts[k][1])
    pts = pts[s:] + pts[:s]
    return [name] + [round(v, 2) for q in pts for v in q]


if __name__ == "__main__":
    out, n = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 98
    os.makedirs(out, exist_ok=True)
    with Pool() as pool:
        rows = pool.map(scene, [(i, out) for i in range(n)]) + pool.map(empty, [(i, out) for i in range(n // 7)])
    with open(os.path.join(out, "corners.csv"), "w", newline="") as fh:
        csv.writer(fh).writerows(rows)
    print(len(rows), "scenes")
