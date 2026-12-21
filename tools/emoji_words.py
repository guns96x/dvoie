"""Слова для пошуку смайлів (assets/emoji_words.txt): смайл <Tab> українські слова | англійські слова.
Дані — emojibase-data (MIT, © Miles Johnson; назви — Unicode CLDR).
Запуск: npm pack emojibase-data && tar xzf emojibase-data-*.tgz; py -I tools/emoji_words.py <тека package>"""
import json, pathlib, re, sys
src = pathlib.Path(sys.argv[1]); out = pathlib.Path(__file__).resolve().parents[1] / "android/app/src/main/assets/emoji_words.txt"

def words(lang):
    r = {}
    for x in json.loads((src / lang / "data.json").read_text(encoding="utf8")):
        if "group" not in x: continue                     # літери-складники прапорів
        w = [x["label"], *x.get("tags", [])]
        seen = dict.fromkeys(t for s in w for t in re.split(r"[\s,.:;()«»\"“”!?/-]+", s.lower().replace("’", "ʼ").replace("'", "ʼ")) if len(t) > 1)
        r[x["emoji"].replace("\ufe0f", "")] = " ".join(seen)
    return r
uk, en = words("uk"), words("en")
out.write_text("".join(f"{e}\t{uk.get(e, '')}|{en[e]}\n" for e in en), encoding="utf8", newline="\n")
print(len(en), "смайлів,", out.stat().st_size // 1024, "КБ; без українських слів:", sum(1 for e in en if not uk.get(e)))
