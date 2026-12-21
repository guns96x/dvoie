#!/usr/bin/env bash
# Один тестовий акаунт на одному емуляторі: чистий застосунок, локальний сервер, вхід (docs/TESTING.md → «Два емулятори»).
# Використання: FS_PORT=8080 tools/e2e/login.sh <serial> <ім'я латиницею>
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"; P=ua.dvoie.chat
cd "$(dirname "$0")/../../android"
a() { "$ADB" -s "$SER" "$@"; }
SER=$1
until [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
a install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
a shell svc power stayon true; a shell input keyevent KEYCODE_WAKEUP; a shell wm dismiss-keyguard; a shell dumpsys deviceidle disable >/dev/null
a shell pm clear $P >/dev/null
for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do a shell pm grant $P android.permission.$p 2>/dev/null; done
a shell "run-as $P sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"
a logcat -c
for t in 1 2 3; do
  a shell am start -n $P/.DebugDrawerActivity --es emuuser "$2" >/dev/null
  for i in $(seq 1 15); do sleep 1; a logcat -d -s EMU | grep -q "emuuser $2: OK" && { echo "готово: $2 на $SER"; exit 0; }; done
done
echo "вхід $2 не вдався"; exit 1
