#!/usr/bin/env bash
# Знімки екранів застосунку з емулятора для перевірки вигляду (стилі × екрани) → design/gen/shots_<стиль>.png
#
#   bash tools/shots/shots.sh "people thumb moments" "chats chat/a_b settings notes appearance"
#   KEEP=1 bash tools/shots/shots.sh thumb settings      # не вимикати емулятор після знімків
#
# Стилі — id із ui/Skins.kt (people, thumb, moments, glow, aurora…); екрани — маршрути NavHost у
# DebugDrawerActivity (chats, chat/a_b, settings, settings/<розділ>, notes, appearance, search, security…).
# Дані тестові (--ez fake true), реальний Firestore не чіпається. Потрібні: emulator/adb у PATH, AVD pixel36, uv.
set -e
SKINS=${1:-"people thumb moments"}
ROUTES=${2:-"chats chat/a_b settings notes appearance"}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT="$ROOT/design/gen"; mkdir -p "$OUT"
TMP=$(mktemp -d)
export JAVA_HOME="/c/Program Files/Microsoft/jdk-21.0.13.21-hotspot"

if ! adb devices | grep -q 'emulator-'; then
  (emulator -avd pixel36 -no-snapshot-save -no-boot-anim -no-audio > "$TMP/emu.log" 2>&1 &)
  adb wait-for-device
fi
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 3; done
(cd "$ROOT/android" && ./gradlew.bat -q :app:installDebug 2>&1 | grep -E '^e:|FAIL' | head -5) || true

for s in $SKINS; do
  files=""
  for r in $ROUTES; do
    adb shell am force-stop ua.dvoie.chat
    adb shell am start -n ua.dvoie.chat/.DebugDrawerActivity --ez fake true --ez real true --es skin "$s" --es start "$r" > /dev/null
    sleep 16
    f="$TMP/${s}_$(echo "$r" | tr '/' '_').png"
    adb exec-out screencap -p > "$f"
    files="$files $f"
  done
  uv run -q --with pillow python -I -c "
import sys
from PIL import Image
ims=[Image.open(p).convert('RGB').resize((360,800)) for p in sys.argv[2:]]
o=Image.new('RGB',(370*len(ims),800),'white')
for i,im in enumerate(ims): o.paste(im,(i*370,0))
o.save(sys.argv[1])" "$OUT/shots_$s.png" $files
  echo "→ design/gen/shots_$s.png"
done
[ -n "$KEEP" ] || adb emu kill > /dev/null 2>&1 || true
rm -rf "$TMP"
