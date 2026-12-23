#!/usr/bin/env bash
# Шлях людини під час оновлення: два телефони (емулятори), стара версія → переписка → один оновився → другий оновився → перезапуски.
# Нового входу немає ніде. Ключі не мають «змінитися», жодне повідомлення — не загубитися й не подвоїтися.
# Обидві збірки — debug, підписані ОДНИМ ключем. Використання: tools/e2e/upgrade.sh <старий.apk> <новий.apk> [перший, хто оновлюється: alice|bob]
# Емулятори: ALICE=emulator-5558 BOB=emulator-5560 (tools/emu.sh up 5558 3072; … up 5560 3072); сервер — з functions.
cd "$(dirname "$0")"; export MSYS_NO_PATHCONV=1 E2E_USER=0; P=ua.dvoie.chat
OLD=$1; NEW=$2; FIRST=${3:-alice}; SECOND=$([ "$FIRST" = alice ] && echo bob || echo alice)
declare -A DEV=([alice]=${ALICE:-emulator-5558} [bob]=${BOB:-emulator-5560}); T=$(mktemp -d); bad=0; export E2E_RUN="up$(date +%H%M%S)"
a() { local u=$1; shift; adb -s "${DEV[$u]}" "$@"; }
ver() { a $1 shell dumpsys package $P | grep -m1 -o 'versionName=[0-9.]*' | cut -d= -f2; }
step() {   # step <назва> — обидві сторони паралельно, сценарії вже в $T
  for u in alice bob; do ANDROID_SERIAL=${DEV[$u]} bash run.sh $u "$T/$u" 100 > "$T/$u.out" 2>&1 & done; wait
  echo "### $1 (alice $(ver alice), bob $(ver bob))"
  for u in alice bob; do
    echo "  $u: OK $(grep -c '^OK' "$T/$u.out"), FAIL $(grep -c '^FAIL' "$T/$u.out")"; grep '^FAIL' "$T/$u.out" | sed 's/^/    /'
    bad=$((bad + $(grep -c '^FAIL' "$T/$u.out"))); grep -q '== кінець' "$T/$u.out" || { echo "    FAIL без завершення"; bad=$((bad + 1)); }
  done; }
restart() { for u in alice bob; do a $u shell am force-stop $P; done; sleep 2; }
talk() {   # talk <мітка> — по повідомленню й фото в обидва боки
  printf 'send bob A-%s @R\nimage bob\nexpect bob B-%s @R\nstatus bob 1 A-%s @R\nsleep 2\n' $1 $1 $1 > "$T/alice"
  printf 'expect alice A-%s @R\nexpectimage alice\nsend alice B-%s @R\nstatus alice 1 B-%s @R\nsleep 2\n' $1 $1 $1 > "$T/bob"; }
whole() { for m in "$@"; do printf 'expectonly bob B-%s @R\n' $m >> "$T/alice"; printf 'expectonly alice A-%s @R\n' $m >> "$T/bob"; done; }
trust() { [ "$(ver $1)" = "$(ver $2)" ] || return 0; printf 'expectunblocked %s\nexpectcovered %s\n' $2 $2 >> "$T/$1"; }

curl -sf -X DELETE "http://127.0.0.1:${FS_PORT:-8080}/emulator/v1/projects/dvoie-chat-1611/databases/(default)/documents" || { echo "локальний сервер не відповідає"; exit 2; }
login() {
  a $1 uninstall $P >/dev/null; a $1 install -t "$OLD" | tail -1; a $1 shell svc power stayon true; a $1 shell wm dismiss-keyguard; a $1 shell dumpsys deviceidle disable >/dev/null
  for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do a $1 shell pm grant $P android.permission.$p; done
  a $1 shell "run-as $P sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"; a $1 logcat -c
  for t in 1 2 3; do a $1 shell am start -n $P/.DebugDrawerActivity --es emuuser $1 >/dev/null
    for i in $(seq 15); do sleep 1; a $1 logcat -d -s EMU | grep -q "emuuser $1: OK" && { sleep 4; echo "$1: увійшов"; return; }; done; done; echo "$1: вхід не вдався"; }
login alice & login bob & wait
talk 1; step "обидва на старій"
talk 2; step "обидва на старій, ще раз"
a $FIRST install -r -t "$NEW" | tail -1; restart; talk 3; step "оновився лише $FIRST, обидва перезапущено"
a $SECOND install -r -t "$NEW" | tail -1; restart; talk 4; trust alice bob; trust bob alice; whole 1 2 3 4; step "оновились обидва, перезапущено"
restart; talk 5; trust alice bob; trust bob alice; whole 5; step "ще один перезапуск"
echo "### оновлення (першим $FIRST): помилок $bad"; rm -r "$T"; [ $bad = 0 ]
