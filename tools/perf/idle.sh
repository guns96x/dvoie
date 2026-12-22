#!/usr/bin/env bash
# Що робить застосунок, коли екрана ніхто не торкається (docs/GUIDE.md → «Плавність»): кадри й процесор — це батарея й нагрів.
#   ANDROID_SERIAL=emulator-5556 bash tools/perf/idle.sh      — близько хвилини
export MSYS_NO_PATHCONV=1
P=ua.dvoie.chat
cpu() { adb shell 'p=$(pidof '$P'); a=$(cut -d" " -f14,15 /proc/$p/stat | tr " " "+"); m=0
  for q in $(pgrep -f "media.*codec|codec2|mediaserver"); do s=$(cut -d" " -f14,15 /proc/$q/stat 2>/dev/null | tr " " "+"); [ -n "$s" ] && m=$((m+s)); done; echo $((a)) $m' | tr -d '\r'; }
idle() { # назва, прапорці
  adb shell am force-stop $P; adb shell am start -W -n $P/.DebugDrawerActivity --ez fake true --ez real true $2 >/dev/null; sleep 9
  adb shell dumpsys gfxinfo $P reset >/dev/null; read a0 m0 <<<"$(cpu)"; sleep 5; read a1 m1 <<<"$(cpu)"
  f=$(adb shell dumpsys gfxinfo $P | tr -d '\r' | awk '/Total frames rendered/ { print $4; exit }')
  printf "%-26s кадрів за с %4d · процесор: застосунок %3d%%, відеодекодери %3d%%\n" "$1" $((f/5)) $(((a1-a0)/5)) $(((m1-m0)/5)); }
# заснуло чи ні: без дотиків 20 с усе має стояти
idle "чати" "--es start chats"
idle "чат без кружечків" "--es start chat/c_empty --ez failtest true"
idle "чат з кружечками" "--es start chat/a_b --ez roundtest true"
idle "нотатки" "--es start notes"
idle "налаштування" "--es start settings"
sleeping() { sleep 14; adb shell dumpsys gfxinfo $P reset >/dev/null; read a0 m0 <<<"$(cpu)"; sleep 4; read a1 m1 <<<"$(cpu)"; echo "$1: кадрів за с $(($(adb shell dumpsys gfxinfo $P | tr -d '\r' | awk '/Total frames rendered/ { print $4; exit }')/4)), процесор $(((a1-a0)/4))%"; }
idle "ще раз чат із кружечками" "--es start chat/a_b --ez roundtest true"; sleeping "  за 25 с без дотиків"
adb shell input tap 540 60; adb shell input keyevent 3; sleep 4; read a0 m0 <<<"$(cpu)"; sleep 4; read a1 m1 <<<"$(cpu)"; echo "  згорнутий: процесор $(((a1-a0)/4))%"
