#!/usr/bin/env bash
# bob перевстановив застосунок: доки alice й cat не підтвердять новий ключ, нічого не йде й не губиться; після — доходить усе, по одному разу.
# Потрібен підготовлений емулятор (setup.sh). Використання: tools/e2e/keys_reinstall.sh
cd "$(dirname "$0")"; export MSYS_NO_PATHCONV=1
# Два прогони на одному емуляторі псують один одного (22.12.2026: провалений ще добігав, коли пішов новий)
if [ -z "${E2E_LOCK:-}" ]; then
  export E2E_LOCK="${TMPDIR:-/tmp}/dvoie-e2e-${ANDROID_SERIAL:-one}.lock"
  if [ -f "$E2E_LOCK" ] && kill -0 "$(cat "$E2E_LOCK")" 2>/dev/null; then echo "на ${ANDROID_SERIAL:-емуляторі} вже йде прогін (процес $(cat "$E2E_LOCK"))"; exit 3; fi
  echo $$ > "$E2E_LOCK"; trap 'rm -f "$E2E_LOCK"' EXIT
fi
P=ua.dvoie.chat; T=$(mktemp -d); export E2E_RUN="re$(date +%H%M%S)"; bad=0
go() { local pids=(); for u in alice bob cat; do [ -s "$T/$u" ] && { bash run.sh $u "$T/$u" 240 > "$T/$u.out" 2>&1 & pids+=($!); }; done; wait "${pids[@]}"
  for u in alice bob cat; do [ -s "$T/$u" ] && { echo "— $1 [$u]"; grep -E 'OK|FAIL' "$T/$u.out"; bad=$((bad + $(grep -c FAIL "$T/$u.out"))); }; : > "$T/$u"; done; }
printf 'group Ключі-@R bob,cat\nsend bob До @R\nsend g:Ключі-@R Група до @R\nsleep 5\n' > "$T/alice";
printf 'expect alice До @R\nexpect g:Ключі-@R Група до @R\nsend alice Відповідь @R\nsleep 3\n' > "$T/bob"
printf 'expect g:Ключі-@R Група до @R\nsleep 3\n' > "$T/cat"; go "до перевстановлення"
adb shell pm clear --user 10 $P >/dev/null
for p in POST_NOTIFICATIONS CAMERA RECORD_AUDIO; do adb shell pm grant --user 10 $P android.permission.$p; done
adb shell "run-as $P --user 10 sh -c 'mkdir -p files && echo ${FS_PORT:-8080} > files/emu'"
adb shell am switch-user 10; sleep 8; adb shell am start --user 10 -n $P/.DebugDrawerActivity --es emuuser bob >/dev/null; sleep 14; adb shell am switch-user 0; sleep 4
printf 'expectkeychanged bob\nexpectblocked bob on\nsend bob Чекає @R\nsend g:Ключі-@R Група чекає @R\nexpectstuck bob Чекає @R\nsleep 6\n' > "$T/alice"
printf 'send alice Я з нового @R\nexpectnot alice Чекає @R\n' > "$T/bob"
printf 'expect g:Ключі-@R Група чекає @R\n' > "$T/cat"; go "новий ключ не підтверджено"
printf 'expectnot bob Я з нового @R\naccept bob\nexpect bob Я з нового @R\nstatus bob 1 Чекає @R\nsend bob Далі @R\nexpect bob Чую @R\nsleep 3\n' > "$T/alice"
printf 'expect alice Чекає @R\nexpect alice Далі @R\nsend alice Чую @R\ndumpcount alice Чекає @R\nexpect g:Ключі-@R Група чекає @R\nexpectonly g:Ключі-@R Група чекає @R\nexpectonly alice Чекає @R\nexpectgroup Ключі-@R 3\n' > "$T/bob"; sed -i '/dumpcount/d' "$T/bob"; printf 'sleep 20\nexpectonly g:Ключі-@R Група чекає @R\n' > "$T/cat"; go "після підтвердження"
echo "### перевстановлення: помилок $bad"; [ $bad = 0 ]
