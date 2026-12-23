#!/usr/bin/env bash
# Чиї ANR: anr.sh <пристрій> <журнал logcat>. Друкує справжні (код 1); решту — приміткою:
#   «старт» — debug-збірка без AOT щойно вбита й піднімається на завантаженому ПК (справжній старт міряємо на play-збірці);
#   «тестовий екран» — DebugDrawerActivity сам заповнює базу на головному потоці (і щоразу після повороту), у застосунку його немає;
#   «графіка» — головний потік чекає на канал графіки самого емулятора (qemu_pipe).
export MSYS_NO_PATHCONV=1; P=ua.dvoie.chat; bad=0
start=$(grep -A3 "ActivityManager: ANR in $P" "$2" | grep -cE "Reason: (No response to onStartJob|Process .* failed to complete startup)")
all=$(grep -c "ActivityManager: ANR in $P" "$2"); rest=$((all - start)); [ $start -gt 0 ] && echo "  примітка: ANR на старті debug-збірки — $start"
if [ $rest -gt 0 ]; then
  gfx=0; tst=0
  for f in $(timeout 20 adb -s "$1" shell "su root sh -c 'for f in /data/anr/anr_*; do grep -a -m1 \"Cmd line\" \$f | grep -q $P && echo \$f; done | tail -$rest'" | tr -d '\r'); do
    t=$(timeout 20 adb -s "$1" shell "su root cat $f"); m=$(awk '/^"main" prio/{p=1} p&&/^$/{exit} p' <<< "$t")
    if grep -qE "DebugDrawerActivity.onCreate|handleRelaunchActivity" <<< "$m" && grep -q DebugDrawerActivity "$2"; then tst=$((tst + 1))
    elif awk '/^"RenderThread"/{p=1} p&&/^$/{exit} p' <<< "$t" | grep -q qemu_pipe; then gfx=$((gfx + 1)); fi; done
  [ $tst -gt 0 ] && echo "  примітка: ANR тестового екрана — $tst"; gfx=$((gfx)); rest=$((rest - tst))
  [ $gfx -gt 0 ] && echo "  примітка: ANR через графіку емулятора — $gfx"
  [ $gfx -lt $rest ] && { bad=1; echo "  FAIL ANR застосунку: $((rest - gfx))"; grep -A3 "ActivityManager: ANR in $P" "$2" | grep Reason | cut -c1-200; }
fi
exit $bad
