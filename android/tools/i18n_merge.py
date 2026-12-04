"""
Зібрати словник із перекладів блоками: tools/i18n_todo.txt (ключі, по рядку JSON) + tools/i18n_<мова>/<NNNN>.txt
(переклади тих самих рядків, починаючи з рядка NNNN) → app/src/main/assets/i18n/<мова>.json (доповнює наявний).
Перевіряє, що в кожному блоці збігаються кількість рядків і підстановки {0}, {1}… — інакше нічого не пише.

  py -I tools\\i18n_merge.py en
"""
import json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
lang = sys.argv[1] if len(sys.argv) > 1 else "en"
todo = [json.loads(l) for l in open(os.path.join(ROOT, "tools", "i18n_todo.txt"), encoding="utf-8").read().splitlines() if l.strip()]
d = os.path.join(ROOT, "tools", "i18n_" + lang)
out_path = os.path.join(ROOT, "app", "src", "main", "assets", "i18n", lang + ".json")
out = json.load(open(out_path, encoding="utf-8")) if os.path.exists(out_path) else {}
ph = lambda s: sorted(re.findall(r"\{\d+\}", s))
errors, added = [], 0
for f in sorted(os.listdir(d)):
    start = int(f.split(".")[0]) - 1
    lines = [json.loads(l) for l in open(os.path.join(d, f), encoding="utf-8").read().splitlines() if l.strip()]
    for i, tr in enumerate(lines):
        k = start + i
        if k >= len(todo): errors.append(f"{f}: зайвий рядок {i + 1}"); break
        src = todo[k]
        if ph(src) != ph(tr): errors.append(f"{f}:{i + 1}: підстановки не збігаються: {src!r} → {tr!r}")
        if tr != src: out[src] = tr; added += 1
missing = [t for t in todo if t not in out]
if errors:
    print("\n".join(errors)); sys.exit(1)
os.makedirs(os.path.dirname(out_path), exist_ok=True)
json.dump(dict(sorted(out.items())), open(out_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(f"{lang}: {len(out)} перекладів (+{added}); без перекладу лишилось {len(missing)}")
