"""Контактний аркуш: усі PNG із папок → одна картинка з номерами (щоб показати власнику й вибрати).

  uv run --with pillow python -I tools/genai/sheet.py out.png design/gen/icon/a design/gen/icon/b [-c 4] [-t 300]
Номери на аркуші відповідають рядкам, які скрипт друкує (номер → файл).
"""
import argparse, pathlib, sys
from PIL import Image, ImageDraw, ImageFont

ap = argparse.ArgumentParser()
ap.add_argument("out"); ap.add_argument("dirs", nargs="+")
ap.add_argument("-c", "--cols", type=int, default=4); ap.add_argument("-t", "--thumb", type=int, default=300)
a = ap.parse_args()
files = [f for d in a.dirs for f in sorted(pathlib.Path(d).glob("*.png"))] if all(pathlib.Path(d).is_dir() for d in a.dirs) \
    else [pathlib.Path(f) for f in a.dirs]
t, pad, lab = a.thumb, 10, 28
rows = (len(files) + a.cols - 1) // a.cols
sheet = Image.new("RGB", (a.cols * (t + pad) + pad, rows * (t + pad + lab) + pad), (236, 234, 243))
d = ImageDraw.Draw(sheet)
try: font = ImageFont.truetype("arial.ttf", 20)
except OSError: font = ImageFont.load_default()
sys.stdout.reconfigure(encoding="utf-8")
for i, f in enumerate(files):
    im = Image.open(f).convert("RGB"); im.thumbnail((t, t))
    x, y = pad + (i % a.cols) * (t + pad), pad + (i // a.cols) * (t + pad + lab)
    sheet.paste(im, (x + (t - im.width) // 2, y + (t - im.height) // 2))
    d.text((x + 4, y + t + 3), f"{i + 1}  {f.parent.name[:22]}", fill=(30, 30, 40), font=font)
    print(i + 1, f)
sheet.save(a.out)
