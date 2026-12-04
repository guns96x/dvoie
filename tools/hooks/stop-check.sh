#!/usr/bin/env bash
# Хук Claude Code (Stop): якщо ШІ закінчує відповідь, а в репозиторії лишились незакомічені зміни, —
# один раз повертає його назад: закомітити роботу й записати зміни застосунку в docs/NEXT.md.
# stop_hook_active=true означає, що нагадування вже було — тоді не заважаємо (без нескінченного циклу).
input=$(cat)
[ "$(printf '%s' "$input" | jq -r '.stop_hook_active // false')" = "true" ] && exit 0
cd "${CLAUDE_PROJECT_DIR:-$(dirname "$0")/../..}" || exit 0

dirty=$(git -c core.quotepath=off status --short 2>/dev/null | head -15)
[ -z "$dirty" ] && exit 0

app=""
printf '%s\n' "$dirty" | grep -q 'android/app/src/main' && ! printf '%s\n' "$dirty" | grep -q 'docs/NEXT.md' &&
  app=" Змінено код застосунку — допиши зміну в docs/NEXT.md («Чекає випуску») і за потреби в примітки android/app/src/main/play/release-notes."

reason="У репозиторії лишились незакомічені зміни:
$dirty
Якщо робота завершена — закоміть її (git add + commit, без секретів: keys.properties, keystore*, play-api.json, functions/.env).$app
Якщо робота навмисно не завершена — одним рядком скажи користувачу, що саме лишилось незакоміченим і чому."

jq -n --arg r "$reason" '{decision:"block",reason:$r}'
