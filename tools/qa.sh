#!/usr/bin/env bash
# QA перед випуском (docs/TESTING.md → «QA»). Без фанатизму: те, що ловить реальні поломки, за ~5 хв.
#   bash tools/qa.sh          — юніт-тести + збірка + переклади + журні інтерфейсу (якщо підключено емулятор)
#   bash tools/qa.sh --fast   — без журні (лише юніт, збірка, переклади)
#   bash tools/qa.sh --e2e    — ще й серверні сценарії tools/e2e/all.sh (потрібен локальний сервер, docs/TESTING.md)
# Код виходу 0 — усе зелене. Журні йдуть на користувачі Android 0 (дані застосунку там — тестові, як для знімків).
set -u
cd "$(dirname "$0")/.."
ROOT=$(pwd)
FAST=0; E2E=0
for a in "$@"; do case $a in --fast) FAST=1;; --e2e) E2E=1;; esac; done
export JAVA_HOME="C:/Program Files/Microsoft/jdk-21.0.13.21-hotspot"
export PYTHONUTF8=1
fail=0; summary=""
step() { echo; echo "### $1"; }
res() { if [ "$2" = 0 ]; then summary+="  OK    $1"$'\n'; else summary+="  FAIL  $1"$'\n'; fail=1; fi; }

step "Юніт-тести і збірка debug"
GRADLE_TASKS=":app:testDebugUnitTest :app:assembleDebug"
[ $FAST = 0 ] && GRADLE_TASKS+=" :app:assembleDebugAndroidTest"
(cd android && ./gradlew.bat $GRADLE_TASKS --quiet --console=plain); rc=$?
res "юніт-тести + збірка (звіт: android/app/build/reports/tests/testDebugUnitTest/index.html)" $rc

step "Переклади (усі L(\"…\") є в en.json)"
(cd android && py -X utf8 -I tools/i18n.py check); res "переклади" $?

if [ $FAST = 0 ] && [ $rc = 0 ]; then
  step "Журні інтерфейсу (емулятор)"
  if [ "$(adb get-state 2>/dev/null)" != "device" ]; then
    echo "немає пристрою adb — пропущено (емулятор: emulator -avd pixel36 -gpu host)"; summary+="  SKIP  журні (немає емулятора)"$'\n'
  else
    adb shell input keyevent KEYCODE_WAKEUP >/dev/null; adb shell wm dismiss-keyguard >/dev/null 2>&1
    O=android/app/build/outputs/apk
    adb install -r -t "$O/debug/app-debug.apk" >/dev/null && adb install -r -t "$O/androidTest/debug/app-debug-androidTest.apk" >/dev/null
    for perm in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb shell pm grant ua.dvoie.chat android.permission.$perm 2>/dev/null; done
    out=$(adb shell am instrument -w --user 0 -e package ua.dvoie.chat.journeys \
      ua.dvoie.chat.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tr -d '\r')
    echo "$out" | grep -E "^(OK|FAILURES|Tests run|[0-9]+\) |Time:)|AssertionError|Exception:" | head -40
    echo "$out" | grep -q "^OK (" ; res "журні інтерфейсу + тест міграцій бази" $?
  fi
fi

if [ $E2E = 1 ]; then
  step "Серверні сценарії (tools/e2e/all.sh)"
  out=$(cd tools/e2e && bash all.sh 2>&1); echo "$out" | tail -15
  echo "$out" | grep -q "усього помилок: 0" ; res "серверні e2e" $?
fi

echo; echo "### Підсумок"; printf "%s" "$summary"
[ $fail = 0 ] && echo "QA: зелене" || echo "QA: є провали"
exit $fail
