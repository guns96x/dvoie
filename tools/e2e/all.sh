#!/usr/bin/env bash
# Усі наскрізні сценарії по черзі (кожен — alice/bob/cat паралельно). docs/TESTING.md
# Використання: tools/e2e/all.sh [префікси, напр. "10 20"]
cd "$(dirname "$0")"
# Два прогони на одному емуляторі псують один одного (22.12.2026: провалений ще добігав, коли пішов новий)
if [ -z "${E2E_LOCK:-}" ]; then
  export E2E_LOCK="${TMPDIR:-/tmp}/dvoie-e2e-${ANDROID_SERIAL:-one}.lock"
  if [ -f "$E2E_LOCK" ] && kill -0 "$(cat "$E2E_LOCK")" 2>/dev/null; then echo "на ${ANDROID_SERIAL:-емуляторі} вже йде прогін (процес $(cat "$E2E_LOCK"))"; exit 3; fi
  echo $$ > "$E2E_LOCK"; trap 'rm -f "$E2E_LOCK"' EXIT
fi
# Без функцій (порт 5001) пушів і шлюзу мережі немає: 97, 98, 99 падають не через застосунок (22.12.2026)
(echo > /dev/tcp/127.0.0.1/5001) 2>/dev/null || { echo "немає серверних функцій (5001): firebase emulators:start --only auth,firestore,storage,functions"; exit 2; }
M=$(adb shell cat /proc/meminfo | awk '/MemTotal/{print int($2/1024)}'); [ "${M:-0}" -ge 5000 ] || { echo "емулятору замало пам'яті (${M:-?} МБ) на трьох людей: tools/emu.sh up 5558 6144"; exit 2; }
OUT="${TMPDIR:-/tmp}/dvoie-e2e"; mkdir -p "$OUT"
total=0
for pre in ${1:-10 20 23 24 25 26 27 28 29 291 30 32 34 345 35 36 37 40 41 43 44 60 65 70 80 85 87 88 89 90 91 92 93 94 95 96 97 98 99}; do
  export E2E_RUN="$pre$(date +%H%M%S)"
  echo "### сценарій $pre ($E2E_RUN)"
  for u in bob cat alice; do
    f=$(ls ${pre}_*_$u.txt 2>/dev/null | head -1); [ -z "$f" ] && continue
    [ $u = alice ] && sleep 3   # інші вже чекають
    bash run.sh $u "$f" "${E2E_MAX:-600}" > "$OUT/$pre.$u.out" 2>&1 &
  done
  wait
  before=$total
  for u in alice bob cat; do
    [ -f "$OUT/$pre.$u.out" ] || continue
    grep -h "FAIL" "$OUT/$pre.$u.out" | sed "s/^/  [$u] /"
    n=$(grep -c "FAIL" "$OUT/$pre.$u.out"); total=$((total + n))
    # не дійшов до кінця (чи відповів чужим прогоном) — теж провал, а не тиша
    grep -q "== кінець" "$OUT/$pre.$u.out" || { echo "  [$u] FAIL без завершення"; total=$((total + 1)); }
    rm -f "$OUT/$pre.$u.out.prev"; mv "$OUT/$pre.$u.out" "$OUT/$pre.$u.out.prev"
  done
  # 10 — просте листування: не ходить воно — далі лише чекання (22.12.2026 так пішло 17 хв). Зупиняємось одразу
  [ "$pre" = 10 ] && [ $((total - before)) -ge 5 ] && { echo "### СТОП: листування не працює, решту не запускаю — спершу setup.sh і причина"; break; }
done
echo "### усього помилок: $total  (повні журнали: $OUT/*.prev)"
