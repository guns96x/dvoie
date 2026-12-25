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
  bash tools/emu.sh free   # збірка скінчилась — її пам'ять потрібна емулятору
  # QA_DEVICES="emulator-5554 emulator-5556" — тести діляться між емуляторами й ідуть одночасно
  DEV=(${QA_DEVICES:-$(adb devices | awk '$2=="device"{print $1; exit}')})
  if [ ${#DEV[@]} = 0 ]; then
    echo "немає пристрою adb — пропущено (емулятор: emulator -avd pixel36 -gpu host)"; summary+="  SKIP  журні (немає емулятора)"$'\n'
  else
    O=android/app/build/outputs/apk; TMP=$(mktemp -d)
    shard() {   # shard <пристрій> <номер>
      local d="adb -s $1"
      $d shell input keyevent KEYCODE_WAKEUP >/dev/null; $d shell wm dismiss-keyguard >/dev/null 2>&1
      # Не стала нова збірка — не ганяємо стару: 23.12.2026 так вийшло «зелене» з 36 тестами старої версії (у образі емулятора — застосунок з іншим підписом)
      put() { $d install -r -t "$O/debug/app-debug.apk" >/dev/null 2>&1 && $d install -r -t "$O/androidTest/debug/app-debug-androidTest.apk" >/dev/null 2>&1; }
      put || { case "$1" in emulator-*) $d uninstall ua.dvoie.chat.test >/dev/null 2>&1; $d uninstall ua.dvoie.chat >/dev/null 2>&1; put;; *) false;; esac; } || { echo "FAILURES!!! збірка не встановилась на $1" > "$TMP/$2"; return; }
      # сліди серверних сценаріїв (чужі нотатки, десятки кружечків) ламають і сповільнюють журні; лише емулятор — на телефоні там справжні дані
      case "$1" in emulator-*) $d shell pm clear --user 0 ua.dvoie.chat >/dev/null;; esac
      for perm in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do $d shell pm grant ua.dvoie.chat android.permission.$perm 2>/dev/null; done
      # мова застосунку — як у системи: частину підписів (меню «Поділитися») показує сама система
      $d shell "cmd locale set-app-locales ua.dvoie.chat --locales ''" >/dev/null 2>&1
      $d shell am instrument -w --user 0 -e timeout_msec 300000 -e package ua.dvoie.chat.journeys -e numShards ${#DEV[@]} -e shardIndex $2 \
        ua.dvoie.chat.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tr -d '\r' > "$TMP/$2"
    }
    for n in "${!DEV[@]}"; do shard "${DEV[$n]}" "$n" & done; wait
    ok=0
    for n in "${!DEV[@]}"; do
      echo "— ${DEV[$n]}"; grep -E "^(OK|FAILURES|Tests run|[0-9]+\) |Time:)|AssertionError|Exception:|^\s+at ua\.dvoie\.chat\.journeys\." "$TMP/$n" | head -60
      grep -q "^OK (" "$TMP/$n" || ok=1
    done
    rm -r "$TMP"; res "журні інтерфейсу + тест міграцій бази" $ok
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
