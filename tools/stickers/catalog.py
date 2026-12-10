r"""
Каталог безкоштовних стікерів для Dvoie (вкладка «Каталог» у панелі стікерів).

Джерело — Noto Emoji Animation від Google, ліцензія CC BY 4.0 (дозволяє поширювати й змінювати із зазначенням
авторства): https://googlefonts.github.io/noto-emoji-animation/ . Беремо векторні анімації Lottie (кілька КБ кожна,
чіткі на будь-якому розмірі) і лише прибираємо з JSON пробіли й службові імена шарів та округлюємо числа до сотих.

  uv run -q --with google-auth python -I tools/stickers/catalog.py curate   # Gemini (Vertex) → tools/stickers/packs.json
  py -I -X utf8 tools/stickers/catalog.py build                            # → hosting/stickers/v1/ (не в git)
  firebase deploy --only hosting                                           # спершу перевірити version.json (AGENTS.md)

packs.json — у git (його можна правити руками: назви, склад наборів, ключові слова для пошуку).
Застосунок читає https://dvoie-chat-1611.web.app/stickers/v1/catalog.json (ui/StickerCatalog.kt).
"""
import io, json, os, re, sys, urllib.request, concurrent.futures as cf

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
PACKS = os.path.join(HERE, "packs.json")
OUT = os.path.join(ROOT, "hosting", "stickers", "v1")
CACHE = os.path.join(HERE, "cache")          # оригінали (не в git)
API = "https://googlefonts.github.io/noto-emoji-animation/data/api.json"
SRC = "https://fonts.gstatic.com/s/e/notoemoji/latest/{cp}/lottie.json"
SKIN = re.compile(r"1f3f[b-f]")

ATTR = {
    "name": "Noto Emoji Animation",
    "author": "Google",
    "license": "CC BY 4.0",
    "license_url": "https://creativecommons.org/licenses/by/4.0/",
    "source": "https://googlefonts.github.io/noto-emoji-animation/",
    "changes": "whitespace and editor names removed, numbers rounded to 0.01",
}


def get(url, timeout=60):
    req = urllib.request.Request(url, headers={"User-Agent": "dvoie-catalog-build"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def char(cp):
    return "".join(chr(int(x, 16)) for x in cp.split("_"))


def icons():
    d = json.loads(get(API))
    return [i for i in d["icons"] if not SKIN.search(i["codepoint"]) and i["categories"] and i["categories"][0] != "Flags"]


def curate():
    sys.path.insert(0, os.path.join(ROOT, "tools", "genai"))
    from gen import vertex_token, PROJECT
    ic = icons()
    lines = "\n".join(f'{i["codepoint"]}|{char(i["codepoint"])}|{" ".join(i["tags"])}|{i["categories"][0]}' for i in ic)
    prompt = f"""Ти куратор стікерів для приватного месенджера Dvoie — для пар, родини й близьких друзів в Україні.
Нижче — анімовані емодзі Noto (codepoint|емодзі|теги|категорія). Склади з них 12 тематичних наборів стікерів,
у кожному 24–40 штук, найживіші й найуживаніші в листуванні близьких людей — спершу найкорисніші.
Теми, наприклад: емоції, любов і серця, обійми й поцілунки, жести, сміх, сум і підтримка, тварини, природа й погода,
їжа й напої, свята й подарунки, дім і побут, символи. Набори майже не повторюють один одного.
Для КОЖНОГО вибраного емодзі дай 2–5 українських слів для пошуку (малими літерами, як людина шукала б: «кохаю», «сміх», «кіт»).
Відповідай лише JSON:
{{"packs":[{{"id":"латиницею-через-дефіс","uk":"Назва","en":"Title","tags_uk":["слово",...],"tags_en":["word",...],"items":["codepoint",...]}}],
 "kw":{{"codepoint":["слово",...]}}}}
Використовуй лише codepoint із переліку, без вигаданих.

{lines}"""
    url = f"https://aiplatform.googleapis.com/v1/projects/{PROJECT}/locations/global/publishers/google/models/gemini-3.1-pro-preview:generateContent"
    body = {"contents": [{"role": "user", "parts": [{"text": prompt}]}],
            "generationConfig": {"temperature": 0.4, "maxOutputTokens": 65536, "responseMimeType": "application/json"}}
    req = urllib.request.Request(url, json.dumps(body).encode(), {"Authorization": "Bearer " + vertex_token(), "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=600) as r:
        j = json.loads(r.read())
    u = j.get("usageMetadata", {})
    print("токени:", u.get("promptTokenCount"), "→", u.get("candidatesTokenCount"))
    text = "".join(p.get("text", "") for p in j["candidates"][0]["content"]["parts"])
    data = json.loads(text)
    have = {i["codepoint"] for i in ic}
    tags = {i["codepoint"]: [t.strip(":") for t in i["tags"]] for i in ic}
    packs, seen_ids = [], set()
    for p in data["packs"]:
        items = [cp for cp in dict.fromkeys(p.get("items", [])) if cp in have]
        pid = re.sub(r"[^a-z0-9-]", "", p.get("id", "").lower()) or f"pack{len(packs)}"
        if len(items) < 8 or pid in seen_ids:
            continue
        seen_ids.add(pid)
        packs.append({"id": pid, "uk": p["uk"], "en": p["en"], "tags_uk": p.get("tags_uk", []), "tags_en": p.get("tags_en", []),
                      "items": [{"cp": cp, "kw_uk": data.get("kw", {}).get(cp, [])[:6], "kw_en": tags.get(cp, [])} for cp in items[:40]]})
    json.dump({"source": ATTR, "packs": packs}, open(PACKS, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("наборів:", len(packs), "емодзі:", sum(len(p["items"]) for p in packs))


def one(cp):
    os.makedirs(CACHE, exist_ok=True)
    src = os.path.join(CACHE, cp + ".json")
    if not os.path.exists(src):
        open(src, "wb").write(get(SRC.format(cp=cp)))
    j = json.loads(open(src, "rb").read())
    assert j.get("layers") and j.get("w"), cp
    return cp, json.dumps(rnd(j), separators=(",", ":"), ensure_ascii=False).encode()


def rnd(v):
    """Числа — до сотих: полотно 512 px, сота пікселя оку непомітна, а файл (і надісланий стікер) удвічі менший."""
    if isinstance(v, float):
        r = round(v, 2)
        return int(r) if r == int(r) else r
    if isinstance(v, list):
        return [rnd(x) for x in v]
    if isinstance(v, dict):
        # службові поля редактора, які програвачу не потрібні: імена «mn»/«nm», «hd»: false і «bm»: 0 — за замовчуванням
        return {k: rnd(x) for k, x in v.items()
                if k not in ("mn", "nm") and not (k == "hd" and x is False) and not (k == "bm" and x == 0)}
    return v


def build():
    cat = json.load(open(PACKS, encoding="utf-8"))
    cps = sorted({it["cp"] for p in cat["packs"] for it in p["items"]})
    os.makedirs(OUT, exist_ok=True)
    sizes = {}
    with cf.ThreadPoolExecutor(8) as ex:
        for cp, data in ex.map(one, cps):
            open(os.path.join(OUT, cp + ".json"), "wb").write(data)
            sizes[cp] = len(data)
    packs = []
    for p in cat["packs"]:
        items = [{"cp": it["cp"], "e": char(it["cp"]), "kw": it["kw_uk"] + it["kw_en"], "size": sizes[it["cp"]]} for it in p["items"]]
        packs.append({"id": p["id"], "title": {"uk": p["uk"], "en": p["en"]}, "tags": p["tags_uk"] + p["tags_en"],
                      "cover": items[0]["cp"], "bytes": sum(i["size"] for i in items), "stickers": items})
    out = {"version": 1, "base": "", "source": cat["source"], "packs": packs}
    json.dump(out, open(os.path.join(OUT, "catalog.json"), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    total = sum(sizes.values())
    print(f"файлів: {len(sizes)}, разом {total/1e6:.1f} МБ; наборів: {len(packs)}")


if __name__ == "__main__":
    {"curate": curate, "build": build}[sys.argv[1] if len(sys.argv) > 1 else "build"]()
