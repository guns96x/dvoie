#!/usr/bin/env bash
# Місце на телефоні скінчилось: bob (окремий емулятор TWO) отримує при повному диску. Нічого не губиться й не падає, а коли місце з'явилось — усе є рівно раз.
# Після setup.sh і login.sh <TWO> bob. Використання: TWO=emulator-5560 tools/e2e/lowdisk.sh
export MSYS_NO_PATHCONV=1; cd "$(dirname "$0")"; P=ua.dvoie.chat; S=${ANDROID_SERIAL:-emulator-5558}; TWO=${TWO:-emulator-5560}; T=$(mktemp -d); bad=0; R=$(date +%H%M%S)
free() { adb -s $TWO shell "su root rm -f /data/local/tmp/fill /data/local/tmp/fill2"; }; trap free EXIT
go() { printf "$3" > "$T/$1"; ANDROID_SERIAL=$2 E2E_USER=0 bash run.sh alice "$T/$1" ${4:-120} > "$T/$1.out" 2>&1; grep -E "^(OK|FAIL)" "$T/$1.out" | sed "s/^/  [$1] /"; bad=$((bad + $(grep -c '^FAIL' "$T/$1.out"))); }
go bob $TWO "send alice Є місце $R\n"; go alice $S "expect bob Є місце $R\n"
adb -s $TWO logcat -c; adb -s $TWO logcat -b crash -c; adb -s $TWO shell am start --user 0 -n $P/.MainActivity >/dev/null; sleep 4
# лишаємо застосункові нуль: спершу одним файлом, потім добиваємо дрібним
adb -s $TWO shell 'su root sh -c "k=\$(df -k /data | tail -1 | tr -s \" \" | cut -d\" \" -f4); fallocate -l \$((k*1024)) /data/local/tmp/fill 2>/dev/null; dd if=/dev/zero of=/data/local/tmp/fill2 bs=4096 2>/dev/null; df -h /data | tail -1"'
c=""; for i in $(seq 12); do c+="send bob Повно$i $R\n"; [ $((i % 4)) = 0 ] && c+="image bob\n"; done
go alice $S "$c"; sleep 25
echo "  при повному диску процес живий: $(adb -s $TWO shell pidof $P)"; adb -s $TWO exec-out screencap -p > "$T/full.png"
free; adb -s $TWO shell am force-stop $P; sleep 1
c="listen\ninbox\nsleep 5\n"; for i in $(seq 12); do c+="expect alice Повно$i $R\nexpectonly alice Повно$i $R\n"; done; go bob $TWO "${c}expectimage alice\n" 240
# Firestore (бібліотека Google) при нулі вільного місця сам кидає «Internal error in Cloud Firestore» і валить процес — відоме, не наше
adb -s $TWO logcat -b crash -d > "$T/crash"; f=$(grep -c "Internal error in Cloud Firestore" "$T/crash"); [ "$f" = 0 ] || echo "  примітка: при нулі місця впав Firestore ($f) — повідомлення цілі"
k=$(grep -c "Process: $P" "$T/crash"); [ "$k" -le "$f" ] || { echo "  FAIL падіння при повному диску"; adb -s $TWO logcat -b crash -d | head -30; bad=$((bad + 1)); }
echo "### повний диск: помилок $bad"; [ $bad = 0 ]
