"""
Локалізація Dvoie: українські рядки в Kotlin → L("…") + словник app/src/main/assets/i18n/en.json.

  py -I tools\\i18n.py scan    — знайти рядки з кирилицею, ще не обгорнуті в L(); пише tools\\i18n_keys.json
  py -I tools\\i18n.py apply   — обгорнути їх: "Текст" → L("Текст"), "Чат з $name" → L("Чат з {0}", name)
  py -I tools\\i18n.py missing — ключі з коду, яких ще немає в en.json (для перекладу)
  py -I tools\\i18n.py check   — те саме без запису файла; код виходу 1, якщо бракує (tools/qa.sh)

Ключ словника — сам український рядок (як він є під час виконання). Коментарі, сирі рядки \"\"\"…\"\"\", const val,
анотації й рядки всередині ${…} не чіпаємо.
"""
import json, os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java")
DICT = os.path.join(ROOT, "app", "src", "main", "assets", "i18n", "en.json")
KEYS = os.path.join(ROOT, "tools", "i18n_keys.json")
SKIP_FILES = {"I18n.kt"}
CYR = re.compile(r"[А-Яа-яІіЇїЄєҐґ]")
IDENT = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")


def parse_string(t, i):
    """t[i] == '"' (не сирий). Повертає (кінець_включно+1, [частини]), частина: ('s', текст_як_у_коді) або ('e', вираз)."""
    j = i + 1
    parts, buf = [], []
    while j < len(t):
        ch = t[j]
        if ch == "\\":
            buf.append(t[j:j + 2]); j += 2; continue
        if ch == '"':
            if buf: parts.append(("s", "".join(buf)))
            return j + 1, parts
        if ch == "$" and j + 1 < len(t) and t[j + 1] == "{":
            k = j + 2; depth = 1
            while k < len(t) and depth:
                c = t[k]
                if c == '"':
                    k, _ = parse_string(t, k) if not t.startswith('"""', k) else (skip_raw(t, k), None); continue
                if c == "'":
                    k = skip_char(t, k); continue
                if c == "{": depth += 1
                elif c == "}": depth -= 1
                k += 1
            if buf: parts.append(("s", "".join(buf))); buf = []
            parts.append(("e", t[j + 2:k - 1])); j = k; continue
        if ch == "$":
            m = IDENT.match(t, j + 1)
            if m:
                if buf: parts.append(("s", "".join(buf))); buf = []
                parts.append(("e", m.group(0))); j = m.end(); continue
        if ch == "\n":  # незакритий рядок — щось не так, не чіпаємо
            return j, None
        buf.append(ch); j += 1
    return j, None


def skip_raw(t, i):
    e = t.find('"""', i + 3)
    if e < 0: return len(t)
    e += 3
    while e < len(t) and t[e] == '"': e += 1
    return e


def skip_char(t, i):
    if t.startswith("'\\", i):
        e = t.find("'", i + 2)
        return e + 1 if e > 0 else i + 1
    if i + 2 < len(t) and t[i + 2] == "'":
        return i + 3
    return i + 1  # не символ (напр., апостроф у чомусь дивному)


def literals(t):
    """Усі звичайні рядки поза коментарями: (початок, кінець, частини)."""
    i, n = 0, len(t)
    while i < n:
        if t.startswith("//", i):
            e = t.find("\n", i); i = n if e < 0 else e; continue
        if t.startswith("/*", i):
            depth, k = 1, i + 2
            while k < n and depth:
                if t.startswith("/*", k): depth += 1; k += 2
                elif t.startswith("*/", k): depth -= 1; k += 2
                else: k += 1
            i = k; continue
        if t.startswith('"""', i):
            i = skip_raw(t, i); continue
        if t[i] == '"':
            e, parts = parse_string(t, i)
            if parts is not None: yield i, e, parts
            i = max(e, i + 1); continue
        if t[i] == "'":
            i = skip_char(t, i); continue
        i += 1


ESC = {"n": "\n", "t": "\t", "r": "\r", "b": "\b", "\"": "\"", "'": "'", "\\": "\\", "$": "$"}


def unescape(s):
    out, i = [], 0
    while i < len(s):
        if s[i] == "\\" and i + 1 < len(s):
            c = s[i + 1]
            if c == "u":
                out.append(chr(int(s[i + 2:i + 6], 16))); i += 6; continue
            out.append(ESC.get(c, c)); i += 2; continue
        out.append(s[i]); i += 1
    return "".join(out)


def candidate(t, s, e, parts):
    text = "".join(p[1] for p in parts if p[0] == "s")
    if not CYR.search(text): return None
    before = t[max(0, s - 40):s]
    if re.search(r"\bL\(\s*$", before): return None                        # уже обгорнуто
    line_start = t.rfind("\n", 0, s) + 1
    line = t[line_start:t.find("\n", s) if t.find("\n", s) >= 0 else len(t)]
    if re.search(r"\bconst\s+val\b", line): return None
    if re.search(r"@\w+\(\s*$", before): return None                       # анотація
    src_key, args = [], []
    for kind, v in parts:
        if kind == "s": src_key.append(v)
        else: src_key.append("{%d}" % len(args)); args.append(v)
    return "".join(src_key), args


def files():
    for d, _, fs in os.walk(SRC):
        for f in fs:
            if f.endswith(".kt") and f not in SKIP_FILES:
                yield os.path.join(d, f)


def scan():
    keys = {}
    for p in files():
        t = open(p, encoding="utf-8").read()
        for s, e, parts in literals(t):
            c = candidate(t, s, e, parts)
            if c: keys.setdefault(unescape(c[0]), os.path.relpath(p, SRC))
    return keys


def apply():
    total = 0
    for p in files():
        t = open(p, encoding="utf-8").read()
        reps = []
        for s, e, parts in literals(t):
            c = candidate(t, s, e, parts)
            if not c: continue
            key, args = c
            new = 'L("%s"%s)' % (key, "".join(", " + a for a in args))
            reps.append((s, e, new))
        if not reps: continue
        for s, e, new in reversed(reps):
            t = t[:s] + new + t[e:]
        pkg = re.search(r"^package\s+([\w.]+)", t, re.M)
        if pkg and pkg.group(1) != "ua.dvoie.chat" and not re.search(r"^import ua\.dvoie\.chat\.L$", t, re.M):
            t = t[:pkg.end()] + "\n\nimport ua.dvoie.chat.L" + t[pkg.end():]
        open(p, "w", encoding="utf-8", newline="").write(t)
        total += len(reps)
        print(f"{os.path.relpath(p, SRC)}: {len(reps)}")
    print("усього обгорнуто:", total)


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "scan"
    if mode == "scan":
        k = scan()
        json.dump(k, open(KEYS, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
        print("рядків:", len(k))
    elif mode == "apply":
        apply()
    elif mode == "check":
        # те саме, що missing, але без запису файла; код виходу 1, якщо чогось бракує (tools/qa.sh)
        have = json.load(open(DICT, encoding="utf-8")) if os.path.exists(DICT) else {}
        miss = {}
        for p in files():
            t = open(p, encoding="utf-8").read()
            for m in re.finditer(r'\bL\("((?:[^"\\\n]|\\.)*)"', t):
                key = unescape(m.group(1))
                if CYR.search(key) and key not in have: miss.setdefault(key, os.path.relpath(p, SRC))
        for key, f in miss.items(): print(f"{f}: {key}")
        print("без перекладу:", len(miss))
        sys.exit(1 if miss else 0)
    elif mode == "missing":
        have = json.load(open(DICT, encoding="utf-8")) if os.path.exists(DICT) else {}
        k = scan_all = {}
        for p in files():
            t = open(p, encoding="utf-8").read()
            for m in re.finditer(r'\bL\("((?:[^"\\\n]|\\.)*)"', t):
                key = unescape(m.group(1))
                if CYR.search(key) and key not in have: scan_all.setdefault(key, os.path.relpath(p, SRC))
        json.dump(k, open(KEYS, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
        print("без перекладу:", len(k))
