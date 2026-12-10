r"""Незалежний огляд коду Dvoie моделлю Gemini на Vertex AI (docs/AUDIT.md).

Доступ — сервісний акаунт dvoie-genai (%USERPROFILE%\.dvoie\vertex-sa.json, поза git; docs/SECRETS.md), як у tools/genai.
Запуск: uv run -q --with google-auth python -I tools/audit/gemini_review.py …
  py -I tools/audit/gemini_review.py code [група ...]   # огляд коду по групах файлів → tools/audit/out/<група>.json
  py -I tools/audit/gemini_review.py shots <тека>       # огляд знімків екрана (png) → tools/audit/out/shots.json
  py -I tools/audit/gemini_review.py ping               # перевірити ключ і модель
Потрібен google-auth (uv --with google-auth).
"""
import base64, glob, json, os, sys, time, urllib.error, urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
OUT = os.path.join(ROOT, "tools", "audit", "out")
SRC = os.path.join(ROOT, "android", "app", "src", "main", "java", "ua", "dvoie", "chat")
MODELS = [os.environ.get("AUDIT_MODEL", "gemini-3.1-pro-preview"), "gemini-2.5-pro"]
sys.path.insert(0, os.path.join(ROOT, "tools", "genai"))
# орієнтовні ціни $/1M токенів (вхід ≤200k, вихід) — лише для підрахунку витрат
PRICE = {"gemini-3.1-pro-preview": (2.0, 12.0), "gemini-2.5-pro": (1.25, 10.0)}

def url(model):
    from gen import PROJECT
    return f"https://aiplatform.googleapis.com/v1/projects/{PROJECT}/locations/global/publishers/google/models/{model}:generateContent"

def auth():
    from gen import vertex_token
    return {"Authorization": "Bearer " + vertex_token()}

SPENT = os.path.join(OUT, "spent.json")
os.makedirs(OUT, exist_ok=True)

def add_cost(model, usage):
    pin, pout = PRICE.get(model, (2.0, 12.0))
    i = usage.get("promptTokenCount", 0); o = usage.get("candidatesTokenCount", 0) + usage.get("thoughtsTokenCount", 0)
    if i > 200_000: pin *= 2; pout *= 1.5
    c = i / 1e6 * pin + o / 1e6 * pout
    s = json.load(open(SPENT)) if os.path.exists(SPENT) else {"usd": 0.0, "calls": 0}
    s["usd"] += c; s["calls"] += 1
    json.dump(s, open(SPENT, "w"))
    return c, s["usd"], i, o

def call(parts, schema_hint=True, max_out=32768):
    body = {"contents": [{"role": "user", "parts": parts}],
            "generationConfig": {"temperature": 0.2, "maxOutputTokens": max_out,
                                 **({"responseMimeType": "application/json"} if schema_hint else {})}}
    data = json.dumps(body).encode()
    last = None
    for model in MODELS:
        for attempt in range(4):
            try:
                req = urllib.request.Request(url(model), data=data, headers={"Content-Type": "application/json", **auth()})
                r = json.load(urllib.request.urlopen(req, timeout=900))
                c, tot, i, o = add_cost(model, r.get("usageMetadata", {}))
                print(f"  {model}: вхід {i}, вихід {o} токенів, ${c:.2f} (усього ${tot:.2f})", flush=True)
                txt = "".join(p.get("text", "") for p in r["candidates"][0]["content"]["parts"] if not p.get("thought"))
                return model, txt
            except urllib.error.HTTPError as e:
                last = f"{e.code} {e.read().decode(errors='replace')[:400]}"
                if e.code in (404, 400, 403): break
                if e.code == 429: time.sleep(30)          # модель недоступна / інша помилка — наступна модель
                time.sleep(10 * (attempt + 1))
            except Exception as e:
                last = repr(e); time.sleep(10 * (attempt + 1))
        print(f"  {model}: {last}", flush=True)
    raise SystemExit(f"Vertex не відповів: {last}")

def numbered(path):
    rel = os.path.relpath(path, ROOT).replace("\\", "/")
    lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
    return f"\n===== FILE {rel} =====\n" + "\n".join(f"{n+1:5d}| {l}" for n, l in enumerate(lines))

def g(*pats):
    out = []
    for p in pats:
        out += sorted(glob.glob(os.path.join(SRC, p), recursive=True))
    return out

def _ui():
    return [f for f in g("ui/*.kt") if os.path.basename(f) not in
            {"ChatScreen.kt", "Bubbles.kt", "Once.kt", "Gifs.kt", "MyStickers.kt", "Attach.kt", "MediaViewer.kt", "Lucide.kt"}]

GROUPS = {
    "data": lambda: g("data/*.kt"),
    "core": lambda: g("crypto/*.kt", "signal/*.kt", "push/*.kt", "call/*.kt", "*.kt") +
            [os.path.join(ROOT, "functions", "index.js"), os.path.join(ROOT, "firestore.rules"), os.path.join(ROOT, "storage.rules"),
             os.path.join(ROOT, "android", "app", "src", "main", "AndroidManifest.xml")],
    "chat": lambda: g("ui/ChatScreen.kt", "ui/Bubbles.kt", "ui/Once.kt", "ui/Gifs.kt", "ui/MyStickers.kt", "ui/Attach.kt", "ui/MediaViewer.kt"),
    "ui1": lambda: [f for f in _ui() if os.path.basename(f)[0].upper() <= "L"],
    "ui2": lambda: [f for f in _ui() if os.path.basename(f)[0].upper() > "L"],
    "other": lambda: [f for f in g("**/*.kt") if os.path.relpath(f, SRC).split(os.sep)[0] not in {"data", "crypto", "signal", "push", "call", "ui"}
                      and os.sep in os.path.relpath(f, SRC)],
}

CODE_PROMPT = """Ти — досвідчений рецензент Android (Kotlin, Jetpack Compose, Room, Firebase, корутини) і безпеки месенджерів.
Перед тобою частина коду месенджера Dvoie (приватний E2E-месенджер «на двох», Signal-протокол, Firebase). Рядки пронумеровано.
Знайди РЕАЛЬНІ вади, які проявляться в людей: падіння, ANR, гонки й проблеми потоків, витоки пам'яті/ресурсів, неправильна
робота корутин і життєвого циклу, втрата чи псування даних, помилки шифрування й приватності, дірки в правилах доступу,
крайні випадки (порожньо, null, нема мережі, поворот екрана, процес убито, дуже довгий текст, RTL, великі файли),
помилки інтерфейсу (стан не оновлюється, подвійне натискання, клавіатура, доступність), проблеми швидкодії, батареї.
Також — дрібниці, які людина помітить: тексти, вирівнювання, неочевидна поведінка.
НЕ пиши про стиль коду, назви змінних, «варто додати тести», «варто рознести файл» — лише те, що впливає на людину чи дані.
Кожну ваду перевір по коду: не вигадуй API, яких нема; якщо не певен — став confidence "low".
Відповідь — СТРОГО JSON-масив об'єктів:
{"file": "шлях", "line": число, "severity": "critical|high|medium|low", "confidence": "high|medium|low",
 "category": "crash|race|leak|data-loss|security|privacy|ui|ux|perf|battery|i18n|a11y|logic",
 "title": "коротко українською", "scenario": "як саме відтворити / коли станеться", "fix": "як виправити"}
Не більше 40 найважливіших, спершу найсерйозніші. Пиши українською."""

def review_code(names):
    os.makedirs(OUT, exist_ok=True)
    for name in names:
        files = GROUPS[name]()
        text = "".join(numbered(f) for f in files)
        print(f"== {name}: {len(files)} файлів, {len(text)//1024} КБ", flush=True)
        model, out = call([{"text": CODE_PROMPT}, {"text": text}])
        try:
            items = json.loads(out)
        except Exception:
            s = out[out.find("["): out.rfind("]") + 1]
            items = json.loads(s) if s else [{"raw": out}]
        json.dump({"model": model, "items": items}, open(os.path.join(OUT, f"{name}.{model}.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
        print(f"   знайдено: {len(items)}", flush=True)

SHOT_PROMPT = """Ти — провідний дизайнер мобільних інтерфейсів (Material 3, iOS HIG), рецензуєш месенджер Dvoie (Android).
Кожен знімок підписано назвою екрана. Для кожного екрана знайди конкретні вади й дрібниці: обрізаний чи наїжджений текст,
вирівнювання, відступи, контраст (WCAG), розміри цілей дотику (<48dp), ієрархія, зайві чи незрозумілі елементи, неузгодженість
між екранами, переклад (змішані мови, невдалі формулювання), порожні стани, що виглядає «дешево» порівняно з Telegram/WhatsApp/Signal,
і що зробити, щоб виглядало дорожче й приємніше. Будь конкретним (який елемент, де, що змінити).
Відповідь — СТРОГО JSON-масив: {"screen": "назва", "severity": "high|medium|low", "title": "коротко", "detail": "що не так", "fix": "як краще"}.
Пиши українською."""

def review_shots(folder):
    os.makedirs(OUT, exist_ok=True)
    shots = sorted(glob.glob(os.path.join(folder, "*.png")) + glob.glob(os.path.join(folder, "*.jpg")))
    allitems = []
    for i in range(0, len(shots), 12):
        parts = [{"text": SHOT_PROMPT}]
        for f in shots[i:i + 12]:
            parts.append({"text": "Екран: " + os.path.splitext(os.path.basename(f))[0]})
            mime = "image/png" if f.endswith(".png") else "image/jpeg"
            parts.append({"inlineData": {"mimeType": mime, "data": base64.b64encode(open(f, "rb").read()).decode()}})
        print(f"== знімки {i + 1}–{min(i + 12, len(shots))} з {len(shots)}", flush=True)
        _, out = call(parts)
        try:
            allitems += json.loads(out)
        except Exception:
            s = out[out.find("["): out.rfind("]") + 1]
            allitems += json.loads(s) if s else [{"raw": out}]
    json.dump(allitems, open(os.path.join(OUT, "shots.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(f"   зауважень: {len(allitems)}")

if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    cmd = sys.argv[1] if len(sys.argv) > 1 else "ping"
    if cmd == "ping":
        m, t = call([{"text": "Скажи одним словом: працює"}], schema_hint=False, max_out=2048); print(m, t.strip())
    elif cmd == "code":
        review_code(sys.argv[2:] or list(GROUPS))
    elif cmd == "shots":
        review_shots(sys.argv[2])
