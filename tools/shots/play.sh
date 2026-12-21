#!/usr/bin/env bash
# Знімки екрана для сторінки Play (uk + en) → design/play/raw/<мова>/ ; далі design/play/render.ps1 (docs/PLAY.md, розділ 3).
#   bash tools/shots/play.sh
# Потрібен запущений емулятор pixel36 з debug-збіркою. УВАГА: стирає дані застосунку на емуляторі (там лише тестові).
set -e
export MSYS_NO_PATHCONV=1
ROOT="$(cd "$(dirname "$0")/../.." && pwd -W 2>/dev/null || pwd)"
P=ua.dvoie.chat; HASH=00112233aabbccdd
adb get-serialno | grep -q '^emulator-' || { echo "лише емулятор"; exit 1; }
TMPD=$(mktemp -d); trap 'rm -rf "$TMPD"' EXIT
uv run -q --with pillow python -I -c "
import sys; from PIL import Image
i=Image.open(sys.argv[1]).convert('RGBA'); i.thumbnail((512,512)); i.save(sys.argv[2]+'/s.png'); i.save(sys.argv[2]+'/s.webp')" "$ROOT/design/play/src/seal.png" "$(cygpath -m "$TMPD")"
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
adb shell settings put global sysui_demo_allowed 1
demo enter; demo clock -e hhmm 0941; demo battery -e level 100 -e plugged false; demo notifications -e visible false
demo network -e wifi show -e level 4 -e fully true; demo network -e mobile hide
for L in uk en; do
  O="$ROOT/design/play/raw/$L"; mkdir -p "$O"
  adb shell pm clear $P >/dev/null
  for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb shell pm grant $P android.permission.$p; done
  adb shell "run-as $P mkdir -p shared_prefs files/seals"
  echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"lang\">$L</string></map>" | adb shell "run-as $P sh -c 'cat > shared_prefs/i18n.xml'"
  adb push "$(cygpath -m "$TMPD")/s.png" /data/local/tmp/s.png >/dev/null; adb push "$(cygpath -m "$TMPD")/s.webp" /data/local/tmp/s.webp >/dev/null
  adb shell "chmod 644 /data/local/tmp/s.*; run-as $P cp /data/local/tmp/s.png files/seal.png; run-as $P cp /data/local/tmp/s.webp files/seals/$HASH.webp"
  shot() { # файл стиль тема маршрут [ще прапорці]
    local f=$1 skin=$2 theme=$3 route=$4; shift 4
    local en=false; [ $L = en ] && en=true
    adb shell am start -W -n $P/.DebugDrawerActivity --activity-clear-task --ez fake true --ez real true --ez en $en --es sealhash $HASH \
      --es skin $skin --ei theme $theme --es start "$route" "$@" >/dev/null
    sleep 6; adb exec-out screencap -p > "$O/$f.png"
  }
  shot 1_chats aurora 2 chats; sleep 2; shot 1_chats aurora 2 chats      # другий раз — фото вже завантажені
  shot 2_chat horizon 2 chat/a_b
  shot 3_chat_light aurora 1 chat/a_b
  shot 4_appearance aurora 2 appearance
  shot 5_seal aurora 2 seal
  shot 6_security aurora 2 security
  shot 7_capsule paper 1 chat/a_b --ez capsuletest true
done
demo exit; adb shell rm -f /data/local/tmp/s.png /data/local/tmp/s.webp
echo "готово: design/play/raw/{uk,en}"
