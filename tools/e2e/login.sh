#!/usr/bin/env bash
# Один тестовий акаунт на одному емуляторі: чистий застосунок, локальний сервер, вхід (docs/TESTING.md → «Два емулятори»).
# Використання: FS_PORT=8080 [APP_LANG=uk] [SKIN=horizon] [CAM=кліп.y4m] tools/e2e/login.sh <serial> <нікнейм латиницею> [ім'я в профілі]
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"; P=ua.dvoie.chat
[ -n "${CAM:-}" ] && CAM=$(realpath "$CAM")
cd "$(dirname "$0")/../../android"
a() { "$ADB" -s "$SER" "$@"; }
SER=$1
until [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
a install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
a shell svc power stayon true; a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard; a shell dumpsys deviceidle disable >/dev/null
a shell pm clear $P >/dev/null
for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do a shell pm grant $P android.permission.$p 2>/dev/null; done
a shell "run-as $P sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"
[ -n "${APP_LANG:-}" ] && echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"lang\">$APP_LANG</string></map>" |
  a shell "run-as $P sh -c 'mkdir -p shared_prefs && cat > shared_prefs/i18n.xml'"
[ -n "${SKIN:-}" ] && echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"skin\">$SKIN</string></map>" |
  a shell "run-as $P sh -c 'mkdir -p shared_prefs && cat > shared_prefs/looks.xml'"
# замість камери емулятора — кліп (720×1280, y4m), щоб у дзвінку була людина, а не кубики
[ -n "${CAM:-}" ] && { a push "$(cygpath -m "$CAM")" /data/local/tmp/cam.y4m >/dev/null; a shell "chmod 644 /data/local/tmp/cam.y4m; run-as $P cp /data/local/tmp/cam.y4m files/cam.y4m"; }
a logcat -c
for t in 1 2 3; do
  a shell am start -n $P/.DebugDrawerActivity --es emuuser "$2" ${3:+--es emuname "$3"} >/dev/null
  for i in $(seq 1 15); do sleep 1; a logcat -d -s EMU | grep -q "emuuser $2: OK" && { echo "готово: $2 на $SER"; exit 0; }; done
done
echo "вхід $2 не вдався"; exit 1
