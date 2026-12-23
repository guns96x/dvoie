#!/usr/bin/env bash
# Безладні дотики: 20 тисяч подій по застосунку без коду й із кодом. Мірило — жодного падіння й ANR.
# Використання: [ANDROID_SERIAL=…] tools/e2e/monkey.sh [зерно] [подій на прогін]   (дані — тестові, `fake`)
export MSYS_NO_PATHCONV=1; HERE=$(cd "$(dirname "$0")" && pwd); P=ua.dvoie.chat; S=${1:-$RANDOM}; N=${2:-20000}; OUT="${TMPDIR:-/tmp}/dvoie-monkey"; mkdir -p "$OUT"; bad=0
adb shell "settings put global hide_error_dialogs 1; svc power stayon true" >/dev/null
run() {   # run <назва> <додаткові параметри екрана>
  adb shell am force-stop $P; adb logcat -G 16M; adb logcat -c; adb logcat -b crash -c
  adb shell am start -S -n $P/.DebugDrawerActivity --ez fake true --ez real true $2 >/dev/null; sleep 6
  # без системних клавіш і зміни режимів: інакше monkey «виходить» з застосунку й тисне порожнечу
  adb shell monkey -p $P -s $S --throttle 25 --pct-syskeys 0 --pct-appswitch 1 --pct-anyevent 0 --pct-rotation 2 --pct-touch 55 --pct-motion 20 --pct-nav 8 --pct-majornav 4 --pct-trackball 0 --pct-flip 0 --ignore-timeouts --ignore-crashes --ignore-security-exceptions -v $N > "$OUT/$1.txt" 2>&1
  local done=$(grep -oE "Events injected: [0-9]+" "$OUT/$1.txt" | grep -oE "[0-9]+$"); adb logcat -b crash -d > "$OUT/$1.crash"; local c=$(grep -c "Process: $P" "$OUT/$1.crash"); adb logcat -d > "$OUT/$1.log"; local a=0; bash "$HERE/anr.sh" "${ANDROID_SERIAL:-$(adb devices | awk '$2=="device"{print $1; exit}')}" "$OUT/$1.log" || a=1
  echo "  $1 (зерно $S): подій ${done:-0} із $N, падінь $c, ANR $a"; [ "$c" = 0 ] && [ "$a" = 0 ] && [ "${done:-0}" -ge "$N" ] || { bad=1; grep -m1 -A14 "FATAL" "$OUT/$1.crash" | cut -c1-200; }
}
ONLY=" ${3:-список чат код} "   # третім параметром — лише деякі
[[ $ONLY == *" список "* ]] && run список ""; [[ $ONLY == *" чат "* ]] && run чат "--es start chat/a_b"; [[ $ONLY == *" код "* ]] && run код "--ez duresstest true"
echo "### monkey: $([ $bad = 0 ] && echo OK || echo "FAIL ($OUT)")"; [ $bad = 0 ]
