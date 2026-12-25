#!/usr/bin/env bash
# Підготовка емулятора до наскрізних тестів (docs/TESTING.md, кроки 2–5): свіжа debug-збірка в користувачів
# Android 0/10/11, дозволи, перемикач на локальний сервер, вхід alice/bob/cat. Сервер (Emulator Suite) має вже працювати.
# Використання: tools/e2e/setup.sh [--no-build]
set -e
export MSYS_NO_PATHCONV=1
# Два прогони на одному емуляторі псують один одного (22.12.2026: провалений ще добігав, коли пішов новий)
if [ -z "${E2E_LOCK:-}" ]; then
  export E2E_LOCK="${TMPDIR:-/tmp}/dvoie-e2e-${ANDROID_SERIAL:-one}.lock"
  if [ -f "$E2E_LOCK" ] && kill -0 "$(cat "$E2E_LOCK")" 2>/dev/null; then echo "на ${ANDROID_SERIAL:-емуляторі} вже йде прогін (процес $(cat "$E2E_LOCK"))"; exit 3; fi
  echo $$ > "$E2E_LOCK"; trap 'rm -f "$E2E_LOCK"' EXIT
fi
[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || { echo "емулятор ще не завантажився"; exit 1; }
cd "$(dirname "$0")/../../android"
PKG=ua.dvoie.chat
if [ "$1" != "--no-build" ]; then
  export JAVA_HOME="${JAVA_HOME_21:-C:/Program Files/Microsoft/jdk-21.0.13.21-hotspot}"
  ./gradlew.bat :app:installDebug -q
fi
# Сервер — з чистого аркуша: старий профіль на ньому + новий вхід = для решти «людина перевстановила застосунок»,
# захист чекає на згоду, і листування стоїть (22.12.2026 так пішло 17 хв)
[ -n "${E2E_KEEP:-}" ] || curl -sf --retry 4 --retry-delay 2 --retry-all-errors -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" || { echo "локальний сервер не відповідає"; exit 1; }
L="${E2E_LANE:-}"; declare -A NAME=([0]=alice$L [10]=bob$L [11]=cat$L)   # друга смуга (lanes.sh) — інші люди
# Заснулий емулятор (екран вимкнено) — Doze блокує мережу застосункам: «Failed to connect to /10.0.2.2:9099»
adb shell svc power stayon true; adb shell input keyevent KEYCODE_WAKEUP; adb shell dumpsys deviceidle disable >/dev/null
for u in 0 10 11; do
  [ $u != 0 ] && { adb shell pm install-existing --user $u $PKG >/dev/null; adb shell am start-user $u >/dev/null || true; }
  adb shell pm clear --user $u $PKG >/dev/null
  for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION READ_CONTACTS; do
    adb shell pm grant --user $u $PKG android.permission.$p 2>/dev/null || true
  done
  adb shell run-as $PKG --user $u sh -c "'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"
done
# увійшов: є сесія Firebase Auth і ключі Signal
logged() { [ "$(adb shell "run-as $PKG --user $1 sh -c 'ls shared_prefs'" 2>/dev/null | tr -d '\r' | grep -cE 'auth\.api\.Store|^keys\.xml$')" = 2 ]; }
for u in 10 11 0; do   # вхід — лише для поточного користувача Android (перемикання триває кілька секунд)
  adb shell am switch-user $u
  for i in $(seq 1 30); do [ "$(adb shell am get-current-user | tr -d '\r')" = "$u" ] && break; sleep 1; done
  sleep 4
  for try in 1 2 3; do
    adb shell am start --user $u -n $PKG/.DebugDrawerActivity --es emuuser ${NAME[$u]} >/dev/null
    for i in $(seq 1 40); do logged $u && break; sleep 1; done
    logged $u && break
    echo "  ${NAME[$u]}: вхід не вдався, ще раз"
  done
  logged $u || { echo "вхід ${NAME[$u]} не вдався"; exit 1; }
  sleep 5   # профіль і ключі — на сервер
  adb shell am force-stop --user $u $PKG
done
adb shell am switch-user 0
echo "готово: alice$L(0), bob$L(10), cat$L(11) на локальному сервері"
