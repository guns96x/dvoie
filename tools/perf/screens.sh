#!/usr/bin/env bash
# Плавність найчастіших рухів (docs/GUIDE.md → «Плавність»): скільки часу на кадр бере наш потік — межа 8,3 мс для 120 Гц. Потрібна збірка -Pperf, як у panel.sh.
#   ANDROID_SERIAL=emulator-5556 bash tools/perf/screens.sh      — близько хвилини
export MSYS_NO_PATHCONV=1
P=ua.dvoie.chat
go() { adb shell am force-stop $P; adb shell am start -W -n $P/.DebugDrawerActivity --ez fake true --ez real true --ez long true --es start "$1" >/dev/null; sleep 5; }
# рахуємо лише роботу нашого потоку (від початку обробки кадру до передачі на малювання), без очікування відеокарти емулятора; найдовший кадр — по частинах
stat() { adb shell dumpsys gfxinfo $P framestats | tr -d '\r' | awk -F, '/^Flags,/ { for (i=1;i<=NF;i++) c[$i]=i; next }
  c["FrameCompleted"] && NF>10 { s=$c["IntendedVsync"]; if (s in seen) next; seen[s]=1; h=$c["HandleInputStart"]; a=$c["AnimationStart"]; l=$c["PerformTraversalsStart"]; d=$c["DrawStart"]; q=$c["SyncQueued"]
    u=(q-h)/1e6; if (u>0 && u<5000) printf "%.2f %.0f %.0f %.0f %.0f\n", u,(a-h)/1e6,(l-a)/1e6,(d-l)/1e6,(q-d)/1e6 }' | sort -n |
  awk -v n="$1" '{ a[NR]=$1; w=$2"+"$3"+"$4"+"$5; if ($1>8.3) k++ } END { printf "кадрів %3d · довших за 8,3 мс %3d · середній %.1f · 90%% %.1f · найдовший %.0f (дотик+анімації+розкладка+малювання %s) | %s\n", NR,k,a[int(NR/2)+1],a[int(NR*.9)],a[NR],w,n }'; }
try() { adb shell dumpsys gfxinfo $P reset >/dev/null; adb shell "$2"; stat "$1"; }
go chat/a_b
try "чат: гортання" "input swipe 540 700 540 1700 120; sleep 0.7; input swipe 540 1700 540 700 120; sleep 0.7"
try "чат: шапка" "input tap 400 225; sleep 0.8; input keyevent 4; sleep 0.6"
adb shell "input swipe 540 1700 540 700 100; input swipe 540 1700 540 700 100; sleep 1"
try "чат: клавіатура" "input tap 480 2230; sleep 1.2; input keyevent 4; sleep 0.8"
adb shell "input tap 480 2230; sleep 1.2"
try "чат: набір тексту" "for i in a b c d e f g h; do input text \$i; sleep 0.1; done; sleep 0.4"
adb shell "for i in 1 2 3 4 5 6 7 8; do input keyevent 67; done; input keyevent 4; sleep 0.8"
try "чат: запис голосового" "input swipe 990 2230 990 2230 1500; sleep 0.8"
go chats
try "чати: гортання" "input swipe 540 1700 540 700 120; sleep 0.7; input swipe 540 700 540 1700 120; sleep 0.7"
go notes
try "нотатки: клавіатура" "input tap 480 2010; sleep 1.2; input keyevent 4; sleep 0.8"
