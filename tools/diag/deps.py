"""Які бібліотеки й плагіни застосунку застаріли: порівнює android/*.gradle.kts з Google Maven, Maven Central і Gradle.
   py -X utf8 tools/diag/deps.py        (лише читає; стабільні версії, без alpha/beta/rc)"""
import concurrent.futures, json, pathlib, re, urllib.request
R = pathlib.Path(__file__).resolve().parents[2] / "android"
src = "\n".join((R / f).read_text(encoding="utf-8") for f in ("build.gradle.kts", "app/build.gradle.kts"))
deps = {(m[0], m[1], m[2].split("@")[0]) for m in re.findall(r'"([\w.\-]+):([\w.\-]+):([\w.\-@]+)"', src)}
deps |= {(i, i + ".gradle.plugin", v) for i, v in re.findall(r'id\("([\w.\-]+)"\) version "([\w.\-]+)"', src)}
BAD = re.compile(r"alpha|beta|rc|-m\d|dev|snapshot|eap|preview", re.I)
key = lambda v: [int(x) if x.isdigit() else -1 for x in re.split(r"[.\-]", v)]
def get(u):
    return urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "gradle"}), timeout=20).read().decode()
def last(d):
    g, a, v = d; found = []
    for b in ("https://dl.google.com/dl/android/maven2/", "https://repo1.maven.org/maven2/", "https://plugins.gradle.org/m2/"):
        try:
            x = get(f"{b}{g.replace('.', '/')}/{a}/maven-metadata.xml")
        except Exception: continue
        vs = [w for w in re.findall(r"<version>([^<]+)</version>", x) if not BAD.search(w)]
        found += [w for w in vs if w.endswith("-android") == v.endswith("-android")] or vs
    return d, max(found, key=key) if found else None
if __name__ == "__main__":
    with concurrent.futures.ThreadPoolExecutor(12) as ex:
        for (g, a, v), n in sorted(ex.map(last, deps)):
            print(("  =  " if n == v else "  ?  " if n is None else "  ↑  ") + f"{g}:{a}  {v}" + ("" if n in (v, None) else f"  →  {n}"))
    now = re.search(r"gradle-([\d.]+)-", (R / "gradle/wrapper/gradle-wrapper.properties").read_text()).group(1)
    print("Gradle", now, "→", json.loads(get("https://services.gradle.org/versions/current"))["version"])
