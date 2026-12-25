#!/usr/bin/env bash
# Мережа Dvoie справжнім радіо: три емулятори (віртуальний Bluetooth між ними — netsim), інтернет вимкнено, ланцюжок alice — cat — bob:
# alice і bob одне одного «не чують» (files/mesh_deaf, лише debug). docs/TESTING.md → «Мережа».
#   tools/e2e/mesh-radio.sh [--no-login]     сервер — з functions; емулятори: ALICE BOB CAT (типово 5564 5566 5568, tools/emu.sh up <порт> 2560)
cd "$(dirname "$0")"; export MSYS_NO_PATHCONV=1 E2E_USER=0; P=ua.dvoie.chat; T=$(mktemp -d); bad=0
declare -A DEV=([alice]=${ALICE:-emulator-5564} [bob]=${BOB:-emulator-5566} [cat]=${CAT:-emulator-5568}); ALL="alice bob cat"
a() { local u=$1; shift; adb -s "${DEV[$u]}" "$@"; }
net() { for u in ${2:-$ALL}; do a $u shell "svc wifi $1; svc data $1" >/dev/null 2>&1; done; }
# справді без інтернету: Wi‑Fi згасає кілька секунд, і перше повідомлення встигало піти сервером (23.12.2026)
dark() { for u in $ALL; do for _ in $(seq 20); do a $u shell "ping -c1 -W1 10.0.2.2" >/dev/null 2>&1 || break; sleep 1; done; a $u shell "ping -c1 -W1 10.0.2.2" >/dev/null 2>&1 && { echo "інтернет у $u не вимкнувся"; exit 2; }; done; sleep 2; }
put() { a $1 shell "run-as $P sh -c 'printf %s \"$3\" > files/$2'"; }
step() {   # step <назва> <с> — усі, для кого є сценарій, одночасно
  for u in $ALL; do [ -f "$T/$u" ] && ANDROID_SERIAL=${DEV[$u]} bash run.sh $u "$T/$u" "$2" > "$T/$u.out" 2>&1 & done; wait
  echo "### $1"; for u in $ALL; do [ -f "$T/$u" ] || continue; grep -E '^(OK|FAIL)|біда' "$T/$u.out" | sed "s/^/  [$u] /"; bad=$((bad + $(grep -c '^FAIL' "$T/$u.out"))); grep -q '== кінець' "$T/$u.out" || { echo "  [$u] FAIL без завершення"; bad=$((bad + 1)); }; rm -f "$T/$u"; done; }
trap 'net enable; for u in $ALL; do a $u shell "run-as $P rm -f files/mesh_name files/mesh_deaf" >/dev/null 2>&1; done' EXIT
export E2E_RUN="mr$(date +%H%M%S)"; net enable
if [ "$1" != "--no-login" ]; then
  curl -sf -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" || { echo "локальний сервер не відповідає"; exit 2; }
  for u in $ALL; do bash login.sh "${DEV[$u]}" $u > "$T/login.$u" 2>&1 & done; wait; tail -qn1 "$T"/login.*
fi
# після входу: він чистить застосунок разом із дозволами
for u in $ALL; do for x in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES; do a $u shell pm grant $P android.permission.$x; done; done
put alice mesh_name alice; put bob mesh_name bob; put cat mesh_name cat; put alice mesh_deaf bob; put bob mesh_deaf alice
for u in $ALL; do a $u shell am force-stop $P; done; sleep 1
printf 'meshradio on\nsend bob Є зв`язок @R\nexpect bob І в мене @R\nsleep 12\n' > "$T/alice"; printf 'meshradio on\nexpect alice Є зв`язок @R\nsend alice І в мене @R\nsleep 12\n' > "$T/bob"; printf 'meshradio on\nsleep 5\n' > "$T/cat"
step "інтернет є: знайомство й ключі" 90
net disable; dark; echo "--- інтернету немає ні в кого"
printf 'send bob Ланцюжком туди @R\nmeshtook bob 1 Ланцюжком туди @R\nstatus bob 2 Ланцюжком туди @R\nexpect bob Ланцюжком назад @R\n' > "$T/alice"
printf 'expect alice Ланцюжком туди @R\nsend alice Ланцюжком назад @R\nstatus alice 2 Ланцюжком назад @R\n' > "$T/bob"; printf 'sleep 100\n' > "$T/cat"
step "alice → cat → bob і назад, ✓✓ без інтернету" 300
# радіо не має вмикати людині Wi‑Fi — та й перевірка з інтернетом нічого не варта
for u in $ALL; do [ "$(a $u shell settings get global wifi_on | tr -d '\r')" = 0 ] || { echo "  [$u] FAIL Wi‑Fi увімкнувся сам"; bad=$((bad + 1)); }; done
net enable "bob cat"; sleep 6; echo "--- інтернет з'явився в cat і bob, alice без нього"
printf 'send bob Через чужий інтернет @R\nstatus bob 1 Через чужий інтернет @R\n' > "$T/alice"; printf 'expect alice Через чужий інтернет @R\n' > "$T/bob"; printf 'sleep 60\n' > "$T/cat"
step "cat віддає серверу" 300
echo "### усього помилок: $bad"; rm -rf "$T"; [ $bad = 0 ]
