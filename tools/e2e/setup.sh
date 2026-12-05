#!/usr/bin/env bash
# Підготовка емулятора до наскрізних тестів (docs/TESTING.md, кроки 2–5): свіжа debug-збірка в користувачів
# Android 0/10/11, дозволи, перемикач на локальний сервер, вхід alice/bob/cat. Сервер (Emulator Suite) має вже працювати.
# Використання: tools/e2e/setup.sh [--no-build]
set -e
export MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/../../android"
PKG=ua.dvoie.chat
if [ "$1" != "--no-build" ]; then
  export JAVA_HOME="${JAVA_HOME_21:-C:/Program Files/Microsoft/jdk-21.0.13.21-hotspot}"
  ./gradlew.bat :app:installDebug -q
fi
declare -A NAME=([0]=alice [10]=bob [11]=cat)
for u in 0 10 11; do
  [ $u != 0 ] && { adb shell pm install-existing --user $u $PKG >/dev/null; adb shell am start-user $u >/dev/null || true; }
  adb shell pm clear --user $u $PKG >/dev/null
  for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION READ_CONTACTS; do
    adb shell pm grant --user $u $PKG android.permission.$p 2>/dev/null || true
  done
  adb shell run-as $PKG --user $u sh -c "'mkdir -p files && touch files/emu'"
done
for u in 10 11 0; do   # вхід — лише для поточного користувача Android
  adb shell am switch-user $u; sleep 6
  adb shell am start --user $u -n $PKG/.DebugDrawerActivity --es emuuser ${NAME[$u]} >/dev/null
  sleep 12
  adb shell am force-stop --user $u $PKG
done
adb shell am switch-user 0
echo "готово: alice(0), bob(10), cat(11) на локальному сервері"
