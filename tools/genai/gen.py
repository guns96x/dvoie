"""Генерація картинок через Gemini API (ключ — %USERPROFILE%\\.dvoie\\gemini.key, див. docs/SECRETS.md).

  py -I tools/genai/gen.py -o design/gen/icon -n 4 "prompt…"            # текст → картинки
  py -I tools/genai/gen.py -o design/gen/icon -r ref.png "змінити …"      # з картинкою-зразком (редагування)
  -m модель (типово gemini-3-pro-image), -a співвідношення (1:1, 16:9, 9:16…), -s розмір (1K/2K/4K).
Результат — PNG у папці -o (design/gen/ не в git) + prompt.txt поруч. Запити йдуть паралельно.
"""
import argparse, base64, concurrent.futures as cf, json, os, pathlib, sys, time, urllib.request, urllib.error

KEY = pathlib.Path(os.path.expandvars(r"%USERPROFILE%\.dvoie\gemini.key")).read_text(encoding="utf-8-sig").strip()


def one(model, parts, aspect, size, out: pathlib.Path, i: int):
    body = {"contents": [{"role": "user", "parts": parts}],
            "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": aspect, "imageSize": size}}}
    req = urllib.request.Request(f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
                                 data=json.dumps(body).encode(), headers={"x-goog-api-key": KEY, "Content-Type": "application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=180) as r:
                j = json.load(r)
            break
        except urllib.error.HTTPError as e:
            msg = e.read().decode(errors="replace")[:300]
            if e.code in (429, 500, 503) and attempt < 2:
                time.sleep(5 * (attempt + 1)); continue
            return f"#{i}: HTTP {e.code} {msg}"
    saved = []
    for c in j.get("candidates", []):
        for p in c.get("content", {}).get("parts", []):
            d = p.get("inlineData") or p.get("inline_data")
            if d:
                f = out / f"{int(time.time())}_{i}_{len(saved)}.png"
                f.write_bytes(base64.b64decode(d["data"])); saved.append(f.name)
    return f"#{i}: {', '.join(saved) or 'без картинки: ' + json.dumps(j)[:200]}"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("prompt"); ap.add_argument("-o", "--out", required=True)
    ap.add_argument("-n", type=int, default=1); ap.add_argument("-m", "--model", default="gemini-3-pro-image")
    ap.add_argument("-a", "--aspect", default="1:1"); ap.add_argument("-s", "--size", default="1K")
    ap.add_argument("-r", "--ref", action="append", default=[])
    a = ap.parse_args()
    out = pathlib.Path(a.out); out.mkdir(parents=True, exist_ok=True)
    parts = [{"inlineData": {"mimeType": "image/png", "data": base64.b64encode(pathlib.Path(r).read_bytes()).decode()}} for r in a.ref]
    parts.append({"text": a.prompt})
    with open(out / "prompt.txt", "a", encoding="utf-8") as f:
        f.write(f"[{time.strftime('%H:%M:%S')}] {a.model} {a.aspect} {a.size} refs={a.ref}\n{a.prompt}\n\n")
    with cf.ThreadPoolExecutor(min(a.n, 6)) as ex:
        for r in ex.map(lambda i: one(a.model, parts, a.aspect, a.size, out, i), range(a.n)):
            print(r)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
