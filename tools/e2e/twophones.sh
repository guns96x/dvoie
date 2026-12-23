#!/usr/bin/env bash
# Старий телефон того ж акаунта лишився ввімкненим: у фоні він не має переписувати ключі й забирати чужі конверти (рев'ю 22.12.2026, 1.1).
# OLD=emulator-5560 — старий телефон alice (один користувач Android); ANDROID_SERIAL=emulator-5558 — новий телефон alice (0) і контакт bob (10), як після setup.sh.
# Запускати після setup.sh; наприкінці вхід в обох лишається. Використання: tools/e2e/twophones.sh <debug.apk>
APK=$(realpath "$1"); cd "$(dirname "$0")"; export MSYS_NO_PATHCONV=1; P=ua.dvoie.chat; O=${OLD:-emulator-5560}; N=${ANDROID_SERIAL:-emulator-5558}; T=$(mktemp -d); bad=0; export E2E_RUN="tp$(date +%H%M%S)"
old() { printf "$1" > "$T/o"; ANDROID_SERIAL=$O E2E_USER=0 bash run.sh alice "$T/o" 90 > "$T/o.out" 2>&1; show старий "$T/o.out"; }
new() { printf "$1" > "$T/n"; ANDROID_SERIAL=$N bash run.sh alice "$T/n" 90 > "$T/n.out" 2>&1; show новий "$T/n.out"; }
bob() { printf "$1" > "$T/b"; ANDROID_SERIAL=$N bash run.sh bob "$T/b" 90 > "$T/b.out" 2>&1; show bob "$T/b.out"; }
show() { grep -E '^(OK|FAIL)' "$2" | sed "s/^/  [$1] /"; bad=$((bad + $(grep -c '^FAIL' "$2"))); grep -q '== кінець' "$2" || bad=$((bad + 1)); }
login() { adb -s $1 shell pm clear --user 0 $P >/dev/null; for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb -s $1 shell pm grant --user 0 $P android.permission.$p; done
  adb -s $1 shell "run-as $P sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"; adb -s $1 logcat -c; adb -s $1 shell am start --user 0 -n $P/.DebugDrawerActivity --es emuuser alice >/dev/null
  for i in $(seq 30); do sleep 1; adb -s $1 logcat -d -s EMU | grep -q "emuuser alice: OK" && { sleep 5; return; }; done; echo "вхід на $1 не вдався"; bad=$((bad+1)); }
adb -s $O install -r -t "$(cygpath -m "$APK")" | tail -1
curl -sf -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" >/dev/null
echo "### старий телефон входить першим, потім новий; bob знайомиться вже з новим"
login $O; adb -s $O shell input keyevent HOME; login $N; adb -s $N shell am switch-user 10; sleep 6; adb -s $N shell pm clear --user 10 $P >/dev/null; for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb -s $N shell pm grant --user 10 $P android.permission.$p; done
adb -s $N shell "run-as $P --user 10 sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"; adb -s $N shell am start --user 10 -n $P/.DebugDrawerActivity --es emuuser bob >/dev/null; sleep 14; adb -s $N shell am switch-user 0; sleep 4
bob 'send alice Перше @R\nsleep 2\n'; new 'expect bob Перше @R\nsend bob Відповідь @R\n'; bob 'expect alice Відповідь @R\nexpectunblocked alice\n'
echo "### новий вимкнено, старий прокидається у фоні й перевіряє скриньку"
adb -s $N shell am force-stop --user 0 $P
bob 'send alice Для нового @R\nsleep 2\n'; old 'inbox\nsleep 6\nbgstart\nexpectdisplaced on\ninbox\nsleep 5\n'
bob 'expectunblocked alice\nsleep 5\nexpectunblocked alice\n'
new 'expect bob Для нового @R\nexpectonly bob Для нового @R\nsend bob Дійшло @R\n'; bob 'expect alice Дійшло @R\n'
echo "### Dvoie знову відкрили на старому — чинний він, і bob про це знає"
old 'listen\nsleep 6\nexpectdisplaced off\n'; bob 'expectkeychanged alice\n'
echo "### два телефони: помилок $bad"; rm -r "$T"; [ $bad = 0 ]
