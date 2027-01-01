#!/usr/bin/env bash
# Двоє на двох пристроях (можна на різних ПК) через СПРАВЖНІЙ Cloudflare; база й вхід — локальні. docs/TESTING.md
# Спершу: node tools/e2e/real.mjs; login.sh <пристрій> alice і … bob. Далі: ALICE=emulator-5558 BOB=127.0.0.1:15561 tools/e2e/two.sh "501 502 48 10"
cd "$(dirname "$0")"; U="${CLOUD:-https://dvoie.dvoie-cloud.workers.dev}"; W=$(mktemp -d); bad=0; export E2E_USER=0
for n in ${1:-501 502 48 10}; do
  export E2E_RUN="$n$(date +%H%M%S)"; echo "### $n ($E2E_RUN)"
  for p in bob alice; do
    sed "s#http://10.0.2.2:8787#$U#" "${n}"_*_$p.txt > "$W/$p.txt"
    [ $p = bob ] && D="$BOB" || D="$ALICE"
    ANDROID_SERIAL="$D" bash run.sh $p "$W/$p.txt" "${MAX:-130}" > "$W/$n.$p.out" 2>&1 &
    [ $p = bob ] && sleep 2
  done; wait
  for p in alice bob; do grep -h FAIL "$W/$n.$p.out" | sed "s/^/  [$p] /"; bad=$((bad + $(grep -c FAIL "$W/$n.$p.out"))); grep -q "== кінець" "$W/$n.$p.out" || { echo "  [$p] без завершення"; bad=$((bad + 1)); }; done
done
echo "### помилок: $bad (журнали: $W)"; [ $bad = 0 ]
