#!/usr/bin/env bash
# Наскрізні сценарії двома смугами — удвічі швидше за all.sh (docs/TESTING.md).
#   bash tools/e2e/lanes.sh [порт1 порт2]   — типово 5558 5560
# Кожна смуга — свій емулятор і свої люди (alice/bob/cat та alice2/bob2/cat2) на спільному локальному сервері. Сервер має вже працювати,
# збірка — готова (:app:assembleDebug). Сценарії 97 і 98 (робота у фоні, пуші) — останніми, на щойно ввімкненому емуляторі.
set -u; cd "$(dirname "$0")/../.."; A=${1:-5558}; B=${2:-5560}; T=$(mktemp -d); APK=android/app/build/outputs/apk/debug/app-debug.apk; export MSYS_NO_PATHCONV=1
ONE="${LANE1:-10 20 23 24 25 26 27 28 29 291 30 32 34 345 35 36 37 40 41 43 44}"; TWO="${LANE2:-10 60 65 70 80 85 87 88 90 91 92 93 94 95 96 99}"
[ -f "$APK" ] || { echo "немає збірки: cd android && ./gradlew.bat :app:assembleDebug"; exit 2; }
(echo > /dev/tcp/127.0.0.1/5001) 2>/dev/null || { echo "немає локального сервера: firebase emulators:start --only auth,firestore,storage,functions"; exit 2; }
bash tools/emu.sh free >/dev/null 2>&1   # служби збірки тримають 5–6 ГБ, а емуляторам вони потрібні
for p in $A $B; do bash tools/emu.sh up $p 5400 || exit 1; done
curl -sf -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" || { echo "сервер не очистився"; exit 1; }
lane() {   # lane <номер> <порт> <сценарії>
  export ANDROID_SERIAL=emulator-$2 E2E_KEEP=1 TMPDIR="$T/$1"; [ "$1" != 1 ] && export E2E_LANE=$1; mkdir -p "$TMPDIR"; unset E2E_LOCK
  adb install -r -t "$APK" >/dev/null 2>&1 || { adb uninstall ua.dvoie.chat >/dev/null 2>&1; adb install -t "$APK" >/dev/null || { echo "FAIL збірка не встановилась"; return; }; }
  bash tools/e2e/setup.sh --no-build && bash tools/e2e/all.sh "$3"
}
t0=$SECONDS
(lane 1 $A "$ONE") > "$T/1.log" 2>&1 & (lane 2 $B "$TWO") > "$T/2.log" 2>&1 & wait
# Два емулятори з одного образу для Google — той самий телефон: пуші губляться між ними, і то навіть коли перший уже вимкнено (25.12.2026: двічі 97 і 98 падали тут, а на
# щойно ввімкненому проходили). Тож для них — свіжий емулятор і свої люди.
for p in $A $B; do bash tools/emu.sh down $p >/dev/null 2>&1; done; bash tools/emu.sh up $B 5400 | tail -1
(lane 3 $B "97 98") > "$T/3.log" 2>&1
bad=0; for i in 1 2 3; do echo "— смуга $i"; grep -vE '^### сценарій' "$T/$i.log" | tail -30; n=$(sed -nE 's/^### усього помилок: ([0-9]+).*/\1/p' "$T/$i.log" | tail -1); bad=$((bad + ${n:-1})); grep -q '### СТОП' "$T/$i.log" && bad=$((bad + 1)); done
echo "══ наскрізні сценарії: $(( ($(echo $ONE $TWO | wc -w)) )) + 97 і 98, помилок $bad, $(( (SECONDS - t0) / 60 )) хв; журнали: $T"; [ $bad = 0 ]
