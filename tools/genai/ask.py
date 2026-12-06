"""Текстовий запит до Gemini через Vertex AI (сервісний акаунт, кредити Cloud) — напр., попросити модель Google спроєктувати інтерфейс.

  uv run --with google-auth python -I tools/genai/ask.py -o design/gen/ui_gemini -m gemini-3.1-pro-preview -f brief.md [-r ref.png ...]
Відповідь — answer.md у папці -o; кожен блок ```html``` / ```kotlin``` ще й окремим файлом block_N.html / block_N.kt.
"""
import argparse, base64, json, pathlib, re, sys
sys.stdout.reconfigure(encoding="utf-8")
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from gen import vertex_token, post, PROJECT  # noqa: E402

ap = argparse.ArgumentParser()
ap.add_argument("-o", "--out", required=True)
ap.add_argument("-m", "--model", default="gemini-3.1-pro-preview")
ap.add_argument("-f", "--file", required=True, help="файл із завданням (brief)")
ap.add_argument("-r", "--ref", action="append", default=[], help="картинка-зразок (можна кілька)")
ap.add_argument("--loc", default="global")
a = ap.parse_args()

out = pathlib.Path(a.out); out.mkdir(parents=True, exist_ok=True)
parts = [{"text": pathlib.Path(a.file).read_text(encoding="utf-8")}]
for r in a.ref:
    parts.append({"inlineData": {"mimeType": "image/png", "data": base64.b64encode(pathlib.Path(r).read_bytes()).decode()}})
host = "aiplatform.googleapis.com" if a.loc == "global" else f"{a.loc}-aiplatform.googleapis.com"
url = f"https://{host}/v1/projects/{PROJECT}/locations/{a.loc}/publishers/google/models/{a.model}:generateContent"
body = {"contents": [{"role": "user", "parts": parts}], "generationConfig": {"maxOutputTokens": 65000, "temperature": 1.0}}
j, err = post(url, body, {"Authorization": "Bearer " + vertex_token()})
if err:
    print("помилка:", err); sys.exit(1)
text = "".join(p.get("text", "") for c in j.get("candidates", []) for p in c.get("content", {}).get("parts", []) if not p.get("thought"))
(out / "answer.md").write_text(text, encoding="utf-8")
for i, (lang, h) in enumerate(re.findall(r"```(html|kotlin)\s*(.*?)```", text, re.S), 1):
    (out / f"block_{i}.{'html' if lang == 'html' else 'kt'}").write_text(h, encoding="utf-8")
    print("→", out / f"block_{i}.{'html' if lang == 'html' else 'kt'}")
print("відповідь:", out / "answer.md", "·", len(text), "символів")
