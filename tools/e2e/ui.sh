#!/usr/bin/env bash
# Натискання за підписом на вибраному емуляторі — для перевірки наживо на двох емуляторах (docs/TESTING.md → «Два емулятори»).
# Використання: tools/e2e/ui.sh <serial> dump | tap <підпис> | xy <підпис>   (підпис із «*» наприкінці — початок тексту)
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
S=$1
dump() { "$ADB" -s "$S" shell "uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml"; }
xy() { dump | py -X utf8 -I -c '
import re, sys
q = sys.argv[1]
for n in re.findall(r"<node [^>]*>", sys.stdin.buffer.read().decode("utf8", "replace")):
    names = re.findall(r" (?:text|content-desc)=\"([^\"]*)\"", n)
    if q in names or (q.endswith("*") and any(x.startswith(q[:-1]) for x in names)):
        b = list(map(int, re.findall(r"\d+", re.search(r"bounds=\"([^\"]*)\"", n).group(1))))
        print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2); break
' "$1"; }
case "$2" in
  dump) dump | py -X utf8 -I -c '
import re, sys
print(" | ".join(re.findall(r" (?:text|content-desc)=\"([^\"]+)\"", sys.stdin.buffer.read().decode("utf8", "replace"))))' ;;
  tap) p=$(xy "$3"); [ -n "$p" ] || { echo "немає: $3"; exit 1; }; "$ADB" -s "$S" shell input tap $p; echo "тап: $3 ($p)" ;;
  xy) xy "$3" ;;
esac
