#!/usr/bin/env bash
# «Ніч хаосу»: люди безладно пишуть (текст, реакції, правки, видалення, фото, відкладене), а процес тим часом убивають, мережа зникає,
# застосунок іде у фон, екран повертається. Наприкінці в усіх має бути однаково (chaos_cmp.py). docs/TESTING.md → «Хаос».
#   tools/e2e/chaos.sh [--fast] [--group] [--seed N] [--n N] [--kill %] [--net %] [--slow edge|gprs] [--two emulator-5560] [--no-ui]
# --fast — по 60 дій замість 150 (до 5 хв). --group — утрьох, третій посередині виходить і повертається.
# --two — bob на другому емуляторі (там він має бути ввійшовший: login.sh <serial> bob); годинник і зону на ньому крутить --skew ±годин.
# Після setup.sh. Зерно друкується: з тим самим зерном дії ті самі (розклад потоків — ні).
export MSYS_NO_PATHCONV=1; cd "$(dirname "$0")"; P=ua.dvoie.chat
N=150; SEED=$((RANDOM * 32768 + RANDOM)); KILL=4; NET=4; GROUP=; SLOW=; TWO=; UI=1; SKEW=0; S=${ANDROID_SERIAL:-emulator-5558}
while [ $# -gt 0 ]; do case "$1" in
  --fast) N=60;; --group) GROUP=1;; --seed) SEED=$2; shift;; --n) N=$2; shift;; --kill) KILL=$2; shift;; --net) NET=$2; shift;;
  --slow) SLOW=$2; shift;; --two) TWO=$2; shift;; --skew) SKEW=$2; shift;; --no-ui) UI=;; *) sed -n 2,9p "$0"; exit 2;; esac; shift; done
if [ -z "${E2E_LOCK:-}" ]; then
  export E2E_LOCK="${TMPDIR:-/tmp}/dvoie-e2e-$S.lock"
  if [ -f "$E2E_LOCK" ] && kill -0 "$(cat "$E2E_LOCK")" 2>/dev/null; then echo "на $S вже йде прогін"; exit 3; fi
  echo $$ > "$E2E_LOCK"
fi
RUN=$(date +1%d%H%M%S); OUT="${TMPDIR:-/tmp}/dvoie-chaos/$SEED"; mkdir -p "$OUT"; RANDOM=$((SEED % 32768))
WHO="alice bob${GROUP:+ cat}"; declare -A U=([alice]=0 [bob]=10 [cat]=11) D=([alice]=$S [bob]=$S [cat]=$S) ROLE=([alice]=0 [bob]=1 [cat]=2)
[ -n "$TWO" ] && { D[bob]=$TWO; U[bob]=0; }
DEV=$(printf '%s\n' "$S" $TWO)
as() { local w=$1; shift; adb -s "${D[$w]}" shell "run-as $P --user ${U[$w]} sh -c '$*'" 2>/dev/null; }
wake() { adb -s "${D[$1]}" shell am start-foreground-service --user "${U[$1]}" -n $P/.E2EService >/dev/null 2>&1; }
air() { for d in $DEV; do adb -s $d shell cmd connectivity airplane-mode "$1" >/dev/null; done; }
tidy() {
  air disable; for d in $DEV; do adb -s $d shell "settings put system accelerometer_rotation 0; settings put system user_rotation 0" >/dev/null; [ -n "$SLOW" ] && { adb -s $d emu network speed full; adb -s $d emu network delay none; } >/dev/null; done
  [ "$SKEW" != 0 ] && adb -s "${TWO:-$S}" shell "cmd alarm set-timezone Europe/Kyiv; cmd alarm set-time $(date +%s)000; settings put global auto_time 1" >/dev/null
  for w in $WHO; do adb -s "${D[$w]}" shell am force-stop --user "${U[$w]}" $P; done; [ "$(cat "$E2E_LOCK" 2>/dev/null)" = $$ ] && rm -f "$E2E_LOCK"; }
trap tidy EXIT
echo "### хаос: зерно $SEED, дій $N, вбивств $KILL %, обривів $NET %${GROUP:+, група}${SLOW:+, мережа $SLOW}${TWO:+, два емулятори}$([ "$SKEW" != 0 ] && echo ", годинник $SKEW год")"
# обірваний попередній прогін міг лишитись у застосунку — з чистого процесу
air disable; for w in $WHO; do adb -s "${D[$w]}" shell am force-stop --user "${U[$w]}" $P; done
T="${GROUP:+g:Хаос$RUN}"
if [ -n "$GROUP" ]; then
  echo "group Хаос$RUN bob,cat" > "$OUT/g"; bash run.sh alice "$OUT/g" 60 | grep FAIL; for w in bob cat; do echo "expectgroup Хаос$RUN 3" > "$OUT/g"; bash run.sh $w "$OUT/g" 90 | grep FAIL; done
else   # чат той самий, що в попередніх прогонах, — з чистого аркуша в обох
  echo "clear bob" > "$OUT/g"; bash run.sh alice "$OUT/g" 60 | grep FAIL; echo "clear alice" > "$OUT/g"; ANDROID_SERIAL=${D[bob]} E2E_USER=${U[bob]} bash run.sh bob "$OUT/g" 60 | grep FAIL; sleep 4
fi
[ "$SKEW" != 0 ] && adb -s "${TWO:-$S}" shell "settings put global auto_time 0; cmd alarm set-timezone Asia/Tokyo; cmd alarm set-time $(( $(date +%s) + SKEW * 3600 ))000" >/dev/null
[ -n "$SLOW" ] && for d in $DEV; do adb -s $d emu network speed $SLOW >/dev/null; adb -s $d emu network delay $SLOW >/dev/null; done
for d in $DEV; do adb -s $d logcat -G 16M; adb -s $d logcat -c; adb -s $d logcat -b crash -c; done
for w in $WHO; do
  to=bob; [ $w = bob ] && to=alice
  echo "chaos $SEED $N ${T:-$to} ${ROLE[$w]} run=$RUN kill=$KILL net=$NET${GROUP:+ leave=1}" | adb -s "${D[$w]}" shell "run-as $P --user ${U[$w]} sh -c 'cat > files/e2e.txt; rm -f files/chaos.json files/chaos.stop; echo > files/e2e.out'"
done
t0=$SECONDS; dark=0; settle=0; ok=1
while :; do
  # на довгих прогонах падає й сама система емулятора (22.12.2026: 20 хв чекали мертвого) — тоді одразу виходимо
  for d in $DEV; do timeout 20 adb -s $d shell service check activity 2>/dev/null | grep -q ": found" || { echo "### хаос $SEED: емулятор $d упав — перезапустіть (tools/emu.sh) і повторіть"; exit 4; }; done
  for w in $WHO; do wake $w; done
  now=$((SECONDS - t0)); ready=1
  for w in $WHO; do as $w "cat files/chaos.json" > "$OUT/$w.json"; [ -s "$OUT/$w.json" ] || ready=0; done
  if [ $ready = 0 ]; then
    settle=0
    if [ $dark -gt 0 ] && [ $now -ge $dark ]; then air disable; dark=0
    elif [ $dark = 0 ] && [ $NET -gt 0 ] && [ $((RANDOM % 100)) -lt 12 ]; then air enable; dark=$((now + 1 + RANDOM % 20)); fi
    if [ -n "$UI" ]; then case $((RANDOM % 7)) in
      0|1) adb -s $S shell am start --user 0 -n $P/.MainActivity >/dev/null 2>&1;;
      2) adb -s $S shell input keyevent HOME;; 3|4) adb -s $S shell "settings put system accelerometer_rotation 0; settings put system user_rotation $((RANDOM % 2))";; esac; fi
    [ $now -gt $((N * 6 + 240)) ] && { echo "  FAIL дії не скінчились за $now с"; ok=0; break; }
  else
    [ $dark -gt 0 ] && { air disable; dark=0; }
    [ $settle = 0 ] && settle=$SECONDS
    for w in $WHO; do as $w "cat files/chaos.ledger" > "$OUT/$w.ledger"; done
    py -X utf8 -I chaos_cmp.py "$(cygpath -m "$OUT")" $WHO ${GROUP:+--leave cat} > "$OUT/cmp" 2>&1 && break
    [ $((SECONDS - settle)) -gt ${SETTLE:-240} ] && { ok=0; break; }
  fi
  sleep 2
done
cat "$OUT/cmp" 2>/dev/null
for d in $DEV; do adb -s $d logcat -d > "$OUT/$d.log"; adb -s $d logcat -b crash -d | grep -A12 "FATAL" | grep -B1 -A11 "Process: $P" > "$OUT/$d.crash";
  bash anr.sh $d "$OUT/$d.log" || ok=0
  [ -s "$OUT/$d.crash" ] && { ok=0; echo "  FAIL падіння ($d):"; head -20 "$OUT/$d.crash" | cut -c1-200; }; k=$(grep -c "хаос: вбивство" "$OUT/$d.log"); echo "  $d: процес убито разів: $k"; done
for w in $WHO; do as $w "touch files/chaos.stop"; done
[ $ok = 1 ] && echo "### хаос $SEED: OK за $((SECONDS - t0)) с (зійшлось через $((SECONDS - settle)) с після останньої дії)" || echo "### хаос $SEED: FAIL ($OUT)"
[ $ok = 1 ]
