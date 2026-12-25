#!/usr/bin/env bash
# Наскрізний сценарій на локальному сервері (docs/TESTING.md).
# Використання: tools/e2e/run.sh <alice|bob|cat> <файл-сценарій> [тайм-аут, с]
# Користувачі Android на емуляторі: alice = 0, bob = 10, cat = 11.
set -u
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
P=ua.dvoie.chat
case "$1" in alice) U=0 ;; bob) U=10 ;; cat) U=11 ;; *) echo "невідомий користувач $1"; exit 2 ;; esac
U="${E2E_USER:-$U}"   # кожен на своєму емуляторі (upgrade.sh) — усі в користувачі Android 0
T="${3:-180}"
# @R у сценарії — мітка прогону (однакова для всіх сторін: E2E_RUN=... перед запуском), щоб тексти не збігались зі старими
R="${E2E_RUN:-$(date +%H%M%S)}"
# Доставити й звірити: якщо служба adb саме перезапускається, інакше повторився б попередній сценарій із чужим результатом (22.12.2026)
# E2E_LANE=2 — друга смуга (lanes.sh): ті самі сценарії, але інші люди (alice2, bob2, cat2), щоб дві смуги на одному сервері не заважали одна одній
L="${E2E_LANE:-}"; script() { sed -E "s/@R/$R/g; s/\\b(alice|bob|cat|Alice|Bob|Cat)\\b/\\1$L/g" "$1" | tr -d '\r'; }
want=$(script "$2" | md5sum | cut -c1-32); got=""
for i in 1 2 3 4 5; do
  script "$2" | "$ADB" shell "run-as $P --user $U sh -c 'cat > files/e2e.txt; echo > files/e2e.out'" 2>/dev/null
  got=$("$ADB" shell "run-as $P --user $U cat files/e2e.txt" 2>/dev/null | tr -d '\r' | md5sum | cut -c1-32)
  [ "$got" = "$want" ] && break; sleep 2
done
[ "$got" = "$want" ] || { echo "FAIL сценарій не доставлено на емулятор"; exit 1; }
"$ADB" shell am start-foreground-service --user $U -n $P/.E2EService >/dev/null
for i in $(seq 1 "$T"); do
  now=$("$ADB" shell "run-as $P --user $U cat files/e2e.out" 2>/dev/null)
  case "$now" in *"== кінець"*) break;; esac
  # три провали — далі кожен крок лише чекав би свою хвилину (22.12.2026: 17 хв на одному сценарії)
  [ "$(grep -c '^FAIL' <<< "$now")" -ge 3 ] && { "$ADB" shell am force-stop --user $U $P; echo "FAIL зупинено після трьох провалів"; break; }
  sleep 1
done
"$ADB" shell "run-as $P --user $U cat files/e2e.out"
