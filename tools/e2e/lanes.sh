#!/usr/bin/env bash
# Наскрізні сценарії кількома смугами одночасно (docs/TESTING.md).
#   bash tools/e2e/lanes.sh [порт порт …]   — типово 5558 5560; скільки портів, стільки смуг (кожна — ≈6 ГБ ОЗП, у ній троє людей)
#   ONLY="10 35 89" bash tools/e2e/lanes.sh …  — лише названі
# Кожна смуга — свій емулятор і свої люди (alice/bob/cat, alice2/bob2/cat2…) на спільному локальному сервері. Сервер має вже працювати,
# збірка — готова (:app:assembleDebug). Перелік — самі файли сценаріїв (30.12.2026: у списку, писаному руками, загубився 89), ділимо за часом (times.txt).
set -u; cd "$(dirname "$0")/../.."; P=(${@:-5558 5560}); T=$(mktemp -d); APK=android/app/build/outputs/apk/debug/app-debug.apk; export MSYS_NO_PATHCONV=1
ELSE=" 45 46 47 471 48 49 50 501 502 "   # через Cloudflare — cloud.sh; знімки й справжній Cloudflare — two.sh
CHAIN="23+24 27+28 29+291"                # друге продовжує перше (група, смерть процесу): завжди на одному телефоні й поспіль. Розвели — три хибні провали (30.12.2026)
mapfile -t PART < <(py -X utf8 -I - ${#P[@]} "$ELSE" "$CHAIN" ${ONLY:-$(ls tools/e2e/[0-9]*_*.txt | sed -E 's|.*/([0-9]+)_.*|\1|' | sort -u)} <<'PY' | tr -d '\r'
import sys
n, skip, chain, all = int(sys.argv[1]), sys.argv[2].split() + ['10', '97', '98'], [c.split('+') for c in sys.argv[3].split()], sys.argv[4:]
all = [s for s in all if s not in skip]; units = [c for c in chain if set(c) & set(all)]; units += [[s] for s in all if s not in sum(units, [])]
t = dict((a, int(b)) for a, b in (l.split() for l in open('tools/e2e/times.txt', encoding='utf8') if l.strip()))
bins = [[0, []] for _ in range(n)]
long = lambda u: sum(t.get(s, 30) for s in u)
for u in sorted(units, key=lambda u: -long(u)): b = min(bins, key=lambda b: b[0]); b[0] += long(u); b[1] += u
for b in bins: print(' '.join(['10'] + sorted(b[1])))   # 10 — просте листування: не ходить воно — далі нема чого
PY
)
[ -f "$APK" ] || { echo "немає збірки: cd android && ./gradlew.bat :app:assembleDebug"; exit 2; }
(echo > /dev/tcp/127.0.0.1/5001) 2>/dev/null || { echo "немає локального сервера: firebase emulators:start --only auth,firestore,storage,functions"; exit 2; }
bash tools/emu.sh free >/dev/null 2>&1   # служби збірки тримають 5–6 ГБ, а емуляторам вони потрібні
for p in ${P[@]}; do bash tools/emu.sh up $p 5400 > "$T/up$p" & sleep 1; done; wait; for p in ${P[@]}; do grep -qE 'готовий|уже працює' "$T/up$p" || { cat "$T/up$p"; exit 1; }; done
curl -sf -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" || { echo "сервер не очистився"; exit 1; }
lane() {   # lane <номер> <порт> <сценарії>
  export ANDROID_SERIAL=emulator-$2 E2E_KEEP=1 TMPDIR="$T/$1"; [ "$1" != 1 ] && export E2E_LANE=$1; mkdir -p "$TMPDIR"; unset E2E_LOCK
  adb install -r -t "$APK" >/dev/null 2>&1 || { adb uninstall ua.dvoie.chat >/dev/null 2>&1; adb install -t "$APK" >/dev/null || { echo "FAIL збірка не встановилась"; return; }; }
  bash tools/e2e/setup.sh --no-build && bash tools/e2e/all.sh "$3"
}
t0=$SECONDS; N=${#P[@]}
for i in ${!P[@]}; do (lane $((i + 1)) ${P[$i]} "${PART[$i]}") > "$T/$((i + 1)).log" 2>&1 & done; wait
# Два емулятори з одного образу для Google — той самий телефон: пуші губляться між ними, і то навіть коли перший уже вимкнено (25.12.2026: двічі 97 і 98 падали тут, а на
# щойно ввімкненому проходили). Тож для них — свіжий емулятор і свої люди.
if [ -z "${ONLY:-}" ] || [[ " $ONLY " =~ " 97 "|" 98 " ]]; then
  for p in ${P[@]}; do bash tools/emu.sh down $p >/dev/null 2>&1; done; bash tools/emu.sh up ${P[0]} 5400 | tail -1
  N=$((N + 1)); PART+=("97 98"); (lane $N ${P[0]} "97 98") > "$T/$N.log" 2>&1; fi
bad=0; for i in $(seq $N); do echo "— смуга $i: ${PART[$((i - 1))]}"; grep -vE '^### сценарій' "$T/$i.log" | tail -30; n=$(sed -nE 's/^### усього помилок: ([0-9]+).*/\1/p' "$T/$i.log" | tail -1); bad=$((bad + ${n:-1})); grep -q '### СТОП' "$T/$i.log" && bad=$((bad + 1)); done
echo "══ наскрізні сценарії: $(echo ${PART[@]} | tr ' ' '\n' | sort -u | wc -l), помилок $bad, $(( (SECONDS - t0) / 60 )) хв; журнали: $T"; [ $bad = 0 ]
