"""Генерація картинок: Vertex AI (сервісний акаунт, кредити Cloud) або Gemini API (ключ AI Studio). Див. docs/SECRETS.md.

  uv run --with google-auth python -I tools/genai/gen.py -o design/gen/icon -n 4 "prompt…"
  -m модель: gemini-3-pro-image (типово, Nano Banana Pro), gemini-3.1-flash-image (Nano Banana 2),
             imagen-4.0-ultra-generate-001 / imagen-4.0-generate-001 (Imagen 4)
  -r ref.png — картинка-зразок (лише Gemini-моделі; можна кілька), -a 1:1|16:9|9:16|3:4|4:3, -s 1K|2K|4K
  --studio — через ключ AI Studio замість Vertex.
Результат — PNG у папці -o (design/gen/ не в git) + prompt.txt поруч. Запити йдуть паралельно.
"""
import argparse, base64, concurrent.futures as cf, json, os, pathlib, sys, time, urllib.request, urllib.error

HOME = pathlib.Path(os.path.expandvars(r"%USERPROFILE%\.dvoie"))
PROJECT = "dvoie-chat-1611"
_tok = None


def vertex_token():
    global _tok
    if _tok is None:
        from google.oauth2 import service_account
        import google.auth.transport.requests
        cr = service_account.Credentials.from_service_account_file(str(HOME / "vertex-sa.json"),
                                                                   scopes=["https://www.googleapis.com/auth/cloud-platform"])
        cr.refresh(google.auth.transport.requests.Request())
        _tok = cr.token
    return _tok


def post(url, body, headers):
    req = urllib.request.Request(url, data=json.dumps(body).encode(), headers={"Content-Type": "application/json", **headers})
    for attempt in range(7):  # 429 на Vertex — спільна квота моделі: чекаємо довше (до ~5 хв сумарно)
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                return json.load(r), None
        except urllib.error.HTTPError as e:
            msg = e.read().decode(errors="replace")[:400]
            if e.code in (429, 500, 503) and attempt < 6:
                time.sleep(min(10 * 2 ** attempt, 90)); continue
            return None, f"HTTP {e.code} {msg}"
        except Exception as e:  # таймаут, обрив
            if attempt < 3: time.sleep(5); continue
            return None, str(e)


def images_of(j):
    if "predictions" in j:  # Imagen
        return [p["bytesBase64Encoded"] for p in j["predictions"] if "bytesBase64Encoded" in p]
    out = []
    for c in j.get("candidates", []):
        for p in c.get("content", {}).get("parts", []):
            d = p.get("inlineData") or p.get("inline_data")
            if d: out.append(d["data"])
    return out


def one(a, parts, out: pathlib.Path, i: int):
    if a.model.startswith("imagen"):
        url = f"https://us-central1-aiplatform.googleapis.com/v1/projects/{PROJECT}/locations/us-central1/publishers/google/models/{a.model}:predict"
        body = {"instances": [{"prompt": a.prompt}], "parameters": {"sampleCount": 1, "aspectRatio": a.aspect,
                "sampleImageSize": a.size if a.size in ("1K", "2K") else "2K", "personGeneration": "allow_adult"}}
        j, err = post(url, body, {"Authorization": f"Bearer {vertex_token()}"})
    else:
        body = {"contents": [{"role": "user", "parts": parts}],
                "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": a.aspect, "imageSize": a.size}}}
        if a.studio:
            key = (HOME / "gemini.key").read_text(encoding="utf-8-sig").strip()
            j, err = post(f"https://generativelanguage.googleapis.com/v1beta/models/{a.model}:generateContent", body, {"x-goog-api-key": key})
        else:
            url = f"https://aiplatform.googleapis.com/v1/projects/{PROJECT}/locations/global/publishers/google/models/{a.model}:generateContent"
            j, err = post(url, body, {"Authorization": f"Bearer {vertex_token()}"})
    if err: return f"#{i}: {err}"
    saved = []
    for b in images_of(j):
        f = out / f"{time.strftime('%H%M%S')}_{i}_{len(saved)}.png"
        f.write_bytes(base64.b64decode(b)); saved.append(f.name)
    return f"#{i}: {', '.join(saved) or 'без картинки: ' + json.dumps(j)[:300]}"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("prompt"); ap.add_argument("-o", "--out", required=True)
    ap.add_argument("-n", type=int, default=1); ap.add_argument("-m", "--model", default="gemini-3-pro-image")
    ap.add_argument("-a", "--aspect", default="1:1"); ap.add_argument("-s", "--size", default="1K")
    ap.add_argument("-r", "--ref", action="append", default=[]); ap.add_argument("--studio", action="store_true")
    a = ap.parse_args()
    if a.prompt.startswith("@"): a.prompt = pathlib.Path(a.prompt[1:]).read_text(encoding="utf-8")
    out = pathlib.Path(a.out); out.mkdir(parents=True, exist_ok=True)
    parts = [{"inlineData": {"mimeType": "image/png", "data": base64.b64encode(pathlib.Path(r).read_bytes()).decode()}} for r in a.ref]
    parts.append({"text": a.prompt})
    with open(out / "prompt.txt", "a", encoding="utf-8") as f:
        f.write(f"[{time.strftime('%H:%M:%S')}] {a.model} {a.aspect} {a.size} refs={a.ref}\n{a.prompt}\n\n")
    if not a.studio: vertex_token()  # один раз до потоків
    with cf.ThreadPoolExecutor(min(a.n, 6)) as ex:
        for r in ex.map(lambda i: one(a, parts, out, i), range(a.n)):
            print(r, flush=True)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
