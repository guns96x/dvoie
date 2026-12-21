#!/usr/bin/env bash
# Усі наскрізні сценарії по черзі (кожен — alice/bob/cat паралельно). docs/TESTING.md
# Використання: tools/e2e/all.sh [префікси, напр. "10 20"]
cd "$(dirname "$0")"
OUT="${TMPDIR:-/tmp}/dvoie-e2e"; mkdir -p "$OUT"
total=0
for pre in ${1:-10 20 25 30 40 60 65 70 80 85 87 90 91 92 93 94 95 96 97 98 99}; do
  export E2E_RUN="$pre$(date +%H%M%S)"
  echo "### сценарій $pre ($E2E_RUN)"
  for u in bob cat alice; do
    f=$(ls ${pre}_*_$u.txt 2>/dev/null | head -1); [ -z "$f" ] && continue
    [ $u = alice ] && sleep 3   # інші вже чекають
    bash run.sh $u "$f" 600 > "$OUT/$pre.$u.out" 2>&1 &
  done
  wait
  for u in alice bob cat; do
    [ -f "$OUT/$pre.$u.out" ] || continue
    grep -h "FAIL" "$OUT/$pre.$u.out" | sed "s/^/  [$u] /"
    n=$(grep -c "FAIL" "$OUT/$pre.$u.out"); total=$((total + n))
    rm -f "$OUT/$pre.$u.out.prev"; mv "$OUT/$pre.$u.out" "$OUT/$pre.$u.out.prev"
  done
done
echo "### усього помилок: $total  (повні журнали: $OUT/*.prev)"
