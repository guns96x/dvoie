"""Значок із згенерованого майстра (щит на темному тлі) → прозорий щит і всі потрібні файли.

  uv run --with pillow --with numpy --with scipy python -I tools/genai/icon.py MASTER.png OUT_DIR [--bg1 #1B1543 --bg2 #3A1C6B --glow #9D6BFF]
Пише в OUT_DIR:
  shield.png   — щит із прозорим тлом, обрізаний по краю (для логотипа на екрані входу, банера, сайту)
  fg_432.png   — передній шар адаптивного значка 432×432 (xxxhdpi, 108dp): щит у безпечній зоні (≈60% від 72dp-кола)
  play_512.png — значок для Google Play 512×512 (тло-градієнт на весь квадрат, світіння, щит)
  preview.png  — як виглядатиме на телефоні (кругла й заокруглена маски)
Маска: світлий металевий обідок → найбільша зв'язна область → заповнення дірок; край згладжено.
"""
import argparse, pathlib
import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy import ndimage

ap = argparse.ArgumentParser()
ap.add_argument("master"); ap.add_argument("out")
ap.add_argument("--bg1", default="#1B1543"); ap.add_argument("--bg2", default="#3A1C6B"); ap.add_argument("--glow", default="#9D6BFF")
ap.add_argument("--thr", type=float, default=0.55, help="поріг яскравості обідка (0..1)")
ap.add_argument("--diff", type=float, default=0, help="вирізати за різницею з тлом (0.1–0.2) замість яскравості")
ap.add_argument("--fg", type=float, default=0.50, help="висота щита в передньому шарі, частка від 108dp")
a = ap.parse_args()
out = pathlib.Path(a.out); out.mkdir(parents=True, exist_ok=True)

im = Image.open(a.master).convert("RGB")
rgb = np.asarray(im).astype(np.float32) / 255
lum = rgb @ np.array([0.299, 0.587, 0.114], dtype=np.float32)
bright = lum > a.thr
if a.diff:  # темні теми: обідок не світліший за поріг — беремо все, що помітно відрізняється від кольору тла (кути)
    edge = np.concatenate([rgb[:8].reshape(-1, 3), rgb[-8:].reshape(-1, 3), rgb[:, :8].reshape(-1, 3), rgb[:, -8:].reshape(-1, 3)])
    bright = np.linalg.norm(rgb - np.median(edge, 0), axis=2) > a.diff
lab, n = ndimage.label(bright)
sizes = ndimage.sum(bright, lab, range(1, n + 1))
rim = lab == (1 + int(np.argmax(sizes)))
rim = ndimage.binary_closing(rim, iterations=3)
mask = ndimage.binary_fill_holes(rim)
# іскра на обідку: дрібні яскраві плями поруч зі щитом теж лишаємо
near = ndimage.binary_dilation(mask, iterations=int(im.width * 0.04))
mask = mask | (bright & near)
m = Image.fromarray((mask * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.2))
shield = im.convert("RGBA"); shield.putalpha(m)
shield = shield.crop(shield.getbbox())
shield.save(out / "shield.png")


def hexc(h): return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def background(size):
    c1, c2 = np.array(hexc(a.bg1), np.float32), np.array(hexc(a.bg2), np.float32)
    y, x = np.mgrid[0:size, 0:size].astype(np.float32) / (size - 1)
    t = ((x + y) / 2)[..., None]
    g = c1 * (1 - t) + c2 * t
    bg = Image.fromarray(g.astype(np.uint8)).convert("RGBA")
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    r = size * 0.36
    ImageDraw.Draw(glow).ellipse([size / 2 - r, size / 2 - r * 0.95, size / 2 + r, size / 2 + r * 1.05], fill=hexc(a.glow) + (120,))
    return Image.alpha_composite(bg, glow.filter(ImageFilter.GaussianBlur(size * 0.09)))


def place(canvas, frac_h, dy=0.0):
    s = shield.copy()
    h = int(canvas.height * frac_h); w = int(s.width * h / s.height)
    s = s.resize((w, h), Image.LANCZOS)
    # м'яка тінь
    sh = Image.new("RGBA", s.size, (8, 4, 24, 0)); sh.putalpha(s.getchannel("A").point(lambda v: v * 0.55))
    sh = sh.filter(ImageFilter.GaussianBlur(canvas.height * 0.012))
    x, y = (canvas.width - w) // 2, int((canvas.height - h) / 2 + dy * canvas.height)
    canvas.alpha_composite(sh, (x, y + int(canvas.height * 0.012)))
    canvas.alpha_composite(s, (x, y))
    return canvas


place(background(512), 0.74).convert("RGB").save(out / "play_512.png")
# адаптивний: 108dp, видно коло 72dp; щит ≈ 0.50 від 108 (кути щита якраз у колі 72dp) — не обріжеться
place(Image.new("RGBA", (432, 432), (0, 0, 0, 0)), a.fg).save(out / "fg_432.png")

# прев'ю масок
full = place(background(432), a.fg)
pv = Image.new("RGBA", (3 * 230 + 40, 250), (236, 234, 243, 255))
crop = full.crop((72, 72, 360, 360)).resize((200, 200), Image.LANCZOS)
for i, shape in enumerate(("circle", "squircle", "small")):
    sz = 200 if shape != "small" else 64
    c = crop.resize((sz, sz), Image.LANCZOS)
    mk = Image.new("L", (sz, sz), 0); d = ImageDraw.Draw(mk)
    if shape == "squircle": d.rounded_rectangle([0, 0, sz - 1, sz - 1], radius=sz * 0.3, fill=255)
    else: d.ellipse([0, 0, sz - 1, sz - 1], fill=255)
    pv.paste(c, (20 + i * 230 + (200 - sz) // 2, 25 + (200 - sz) // 2), mk)
pv.convert("RGB").save(out / "preview.png")
print("ok", shield.size)
