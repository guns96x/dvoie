#!/usr/bin/env bash
# Наскрізний сценарій на локальному сервері (docs/TESTING.md).
# Використання: tools/e2e/run.sh <alice|bob|cat> <файл-сценарій> [тайм-аут, с]
# Користувачі Android на емуляторі: alice = 0, bob = 10, cat = 11.
set -u
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
P=ua.dvoie.chat
case "$1" in alice) U=0 ;; bob) U=10 ;; cat) U=11 ;; *) echo "невідомий користувач $1"; exit 2 ;; esac
T="${3:-180}"
# @R у сценарії — мітка прогону (однакова для всіх сторін: E2E_RUN=... перед запуском), щоб тексти не збігались зі старими
R="${E2E_RUN:-$(date +%H%M%S)}"
sed "s/@R/$R/g" "$2" | "$ADB" shell "run-as $P --user $U sh -c 'cat > files/e2e.txt; echo > files/e2e.out'"
"$ADB" shell am start-foreground-service --user $U -n $P/.E2EService >/dev/null
for i in $(seq 1 "$T"); do
  if "$ADB" shell "run-as $P --user $U cat files/e2e.out" 2>/dev/null | grep -q "== кінець"; then break; fi
  sleep 1
done
"$ADB" shell "run-as $P --user $U cat files/e2e.out"
