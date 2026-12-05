"""Вирізання з хромакею (суцільне зелене тло #00FF00) → PNG/WebP із прозорістю, обрізане по вмісту.

  uv run --with pillow --with numpy --with scipy python -I tools/genai/cutout.py IN.png OUT.webp [--size 480] [--pad 0.04]
Прозорість — за «зеленістю» пікселя (g − max(r, b)); зелений відблиск на краях прибирається (despill).
"""
import argparse
import numpy as np
from PIL import Image
from scipy import ndimage

ap = argparse.ArgumentParser()
ap.add_argument("inp"); ap.add_argument("out")
ap.add_argument("--size", type=int, default=480, help="довша сторона результату")
ap.add_argument("--pad", type=float, default=0.04)
a = ap.parse_args()

rgb = np.asarray(Image.open(a.inp).convert("RGB")).astype(np.float32) / 255
r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
spill = g - np.maximum(r, b)                      # >0 — зеленуватий
alpha = 1 - np.clip((spill - 0.08) / 0.30, 0, 1)  # чисто зелене → 0, без зеленого → 1
# лишаємо лише зв'язні частини об'єкта (дрібні плями на тлі — геть)
solid = alpha > 0.5
lab, n = ndimage.label(solid)
if n:
    sizes = ndimage.sum(solid, lab, range(1, n + 1))
    keep = np.isin(lab, 1 + np.where(sizes > sizes.max() * 0.02)[0])
    keep = ndimage.binary_dilation(keep, iterations=3)
    alpha = alpha * keep
# despill: зелений не більший за середнє червоного й синього
g2 = np.minimum(g, (r + b) / 2 + 0.04)
out = np.dstack([r, g2, b, alpha])
im = Image.fromarray((out * 255).astype(np.uint8), "RGBA")
im = im.crop(im.getbbox())
p = int(max(im.size) * a.pad)
canvas = Image.new("RGBA", (im.width + 2 * p, im.height + 2 * p), (0, 0, 0, 0)); canvas.paste(im, (p, p))
canvas.thumbnail((a.size, a.size), Image.LANCZOS)
canvas.save(a.out, quality=90, method=6) if a.out.endswith(".webp") else canvas.save(a.out)
print("ok", canvas.size)
