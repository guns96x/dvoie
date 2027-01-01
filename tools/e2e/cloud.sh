#!/usr/bin/env bash
# Файли й живий зв'язок через Cloudflare наскрізь (docs/CLOUD.md): справжній рушій Cloudflare на цьому ПК + локальний Firebase; alice, bob, cat.
# Після setup.sh, сервер Firebase — з функціями (вони видають перепустку). Використання: tools/e2e/cloud.sh [ще сценарії, напр. "35 41 80"]
cd "$(dirname "$0")"; PORT=8787; T=$(mktemp -d); bad=0; export E2E_MAX="${E2E_MAX:-170}"   # тут кожен крок — секунди: завис — не чекаємо десять хвилин
(echo > /dev/tcp/127.0.0.1/$PORT) 2>/dev/null && { echo "порт $PORT зайнятий — не починаю"; exit 2; }
KEY=$(node -e 'const t=require("../../functions/ticket.js");console.log(t.pub(t.seed({FUNCTIONS_EMULATOR:"true"})))')
up() { (cd ../../cloud && WRANGLER_SEND_METRICS=false WRANGLER_HIDE_BANNER=true CI=1 exec npx --no-install wrangler dev -c test/wrangler.jsonc --ip 127.0.0.1 --port $PORT --persist-to "$(cygpath -m "$T")" --var "KEY:$KEY" --show-interactive-dev-session=false --log-level error) >> "$T/worker.log" 2>&1 &
  for _ in $(seq 60); do curl -sf -m 2 "http://127.0.0.1:$PORT/" >/dev/null && return; sleep 0.5; done; echo "Cloudflare не піднявся"; tail -5 "$T/worker.log"; exit 1; }
# лише свої: тека цього прогону є в рядку запуску. Убити саме того, хто слухає порт, замало — wrangler підніме його знову (28.12)
down() { W=$(cygpath -m "$T") powershell.exe -NoProfile -Command 'Get-CimInstance Win32_Process | Where-Object { $_.Name -eq "node.exe" -and $_.CommandLine -like "*$($env:W)*" } | ForEach-Object { taskkill /T /F /PID $_.ProcessId }' >/dev/null 2>&1
  for _ in $(seq 20); do (echo > /dev/tcp/127.0.0.1/$PORT) 2>/dev/null || return; sleep 0.5; done; echo "Cloudflare не зупинився"; exit 1; }
ask() { curl -sG -m 10 "http://127.0.0.1:$PORT/test/ask" --data-urlencode "q=$1"; }
check() { if [ "$2" = "$3" ]; then echo "  OK   $1"; else echo "  FAIL $1: є «$2», має бути «$3»"; bad=$((bad + 1)); fi; }
run() { out=$(bash all.sh "$1"); echo "$out" | grep -vE "усього помилок"; bad=$((bad + $(echo "$out" | sed -n 's/.*усього помилок: \([0-9]*\).*/\1/p'))); }
trap 'down; rm -rf "$T"' EXIT
google() { curl -s -H "Authorization: Bearer owner" "http://127.0.0.1:9199/v0/b/dvoie-chat-1611.firebasestorage.app/o" | grep -oE '"name": ?"g?media/[^"]*"' | wc -l | tr -d ' '; }
# Справжній екран, а не «screen on»: відкрили Dvoie — з'єднання є, згорнули — сервер одразу знає, коли пішла
seen() { ask "SELECT coalesce(max(at), 0) AS n FROM seen" | grep -oE '[0-9]+' | head -1; }
screen() { was=$(seen); MSYS_NO_PATHCONV=1 adb shell am start --user 0 -n ua.dvoie.chat/.MainActivity >/dev/null; sleep 12; adb shell input keyevent KEYCODE_HOME; sleep 4; now=$(seen)
  check "екран відкрили й згорнули — сервер це бачив" "$([ "${now:-0}" -gt "${was:-0}" ] && echo так)" так; }
[ -n "${CLOUD_ONLY:-}" ] && { up; [ "$CLOUD_ONLY" = screen ] || run "$CLOUD_ONLY"; [ "$CLOUD_ONLY" = screen ] && screen; echo "### лише $CLOUD_ONLY: помилок $bad"; [ $bad = 0 ]; exit; }   # напр. CLOUD_ONLY="48 49"
before=$(google); up; run 45; sleep 3
check "особисті файли стерто, щойно забрали" "$(ask "SELECT count(*) AS n FROM files WHERE d IS NOT NULL")" '[{"n":0}]'
check "файл групи лишився один на всіх" "$(ask "SELECT count(*) AS n FROM files WHERE k LIKE '14/%'")" '[{"n":1}]'
check "у Firebase не лягло нічого" "$(google)" "$before"
[ -n "${1:-}" ] && run "$1"   # ті самі сценарії, що й завжди, але файли — через Cloudflare
run "48 49"
screen
down; run 46; up; run "47 471"
echo "### через Cloudflare: помилок $bad"; [ $bad = 0 ]
