"""Функції, які Android не компілює (понад 10 000 інструкцій) і тому щоразу виконує повільно інтерпретатором.
   py -X utf8 tools/perf/huge.py <apk|aab> [mapping.txt] [поріг]     (на екранах, що часто перемальовуються, таких бути не має)"""
import io, os, re, subprocess, sys, tempfile, zipfile, glob
apk = sys.argv[1]; mp = next((a for a in sys.argv[2:] if a.endswith(".txt")), None); lim = next((int(a) for a in sys.argv[2:] if a.isdigit()), 10000)
bt = sorted(glob.glob(os.path.join(os.environ["LOCALAPPDATA"], "Android/Sdk/build-tools/*/dexdump.exe")))[-1]
cls, meth = {}, {}
if mp:
    cur = None
    for l in open(mp, encoding="utf-8", errors="replace"):
        if l.startswith("#"): continue
        if not l.startswith(" "):
            m = re.match(r"(\S+) -> (\S+):", l); cur = m and m.group(2); 
            if m: cls[m.group(2)] = m.group(1)
        else:
            m = re.match(r"\s+(?:\d+:\d+:)?\S+ ([\w.$<>-]+)\(.*\)(?::\d+)*(?::\d+)? -> (\S+)", l)
            if m and cur: meth[(cur, m.group(2))] = m.group(1)   # остання назва — сама функція, перед нею вбудовані в неї
out = []
z = zipfile.ZipFile(apk)
for n in z.namelist():
    if not n.endswith(".dex"): continue
    with tempfile.TemporaryDirectory() as d:
        f = os.path.join(d, "c.dex"); open(f, "wb").write(z.read(n))
        p = subprocess.Popen([bt, f], stdout=subprocess.PIPE)
        c = name = None
        for l in io.TextIOWrapper(p.stdout, "utf-8", errors="replace"):
            if "Class descriptor" in l: c = l.split("'")[1][1:-1].replace("/", ".")
            elif l.startswith("      name          :"): name = l.split("'")[1]
            elif "insns size" in l:
                s = int(l.split(":")[1].split()[0])
                if s > lim: out.append((s, cls.get(c, c), meth.get((c, name), name)))
for s, c, n in sorted(out, reverse=True): print(f"{s:6}  {c}.{n}")
print("разом:", len(out))
