#!/usr/bin/env bash
# Хук Claude Code (SessionStart): на початку кожної сесії показує ШІ, що не закомічено, що не запушено
# і що з застосунку чекає наступного випуску (docs/NEXT.md) — щоб новий чат нічого не загубив.
cd "${CLAUDE_PROJECT_DIR:-$(dirname "$0")/../..}" || exit 0
g() { git -c core.quotepath=off "$@" 2>/dev/null; }

dirty=$(g status --short | head -20)
ahead=$(g rev-list --count '@{u}..HEAD')
next=$(awk '/^## Чекає випуску/{f=1;next} /^## /{f=0} f' docs/NEXT.md 2>/dev/null | sed '/^[[:space:]]*$/d' | head -30)
todo=$(awk '/^## Далі/{f=1;next} /^## /{f=0} f' docs/NEXT.md 2>/dev/null | sed '/^[[:space:]]*$/d' | head -20)

ctx="Стан репозиторію Dvoie на початку сесії:"
if [ -n "$dirty" ]; then ctx="$ctx
- Незакомічені зміни (можливо, з минулого чату — розберись, що це, і закоміть):
$dirty"; else ctx="$ctx
- Незакомічених змін немає."; fi
[ -n "$ahead" ] && [ "$ahead" != "0" ] && ctx="$ctx
- Комітів не запушено на GitHub: $ahead (пуш — лише на «запуш»)."
if [ -n "$next" ]; then ctx="$ctx
- Чекає наступного випуску застосунку (docs/NEXT.md):
$next"; fi
if [ -n "$todo" ]; then ctx="$ctx
- Звідки продовжити (docs/NEXT.md → «Далі»):
$todo"; fi

# --text — звичайний текст для людей та інших ШІ (Codex, Gemini…); без нього — JSON для хука Claude Code
if [ "$1" = "--text" ]; then printf '%s\n' "$ctx"; exit 0; fi
jq -n --arg c "$ctx" '{hookSpecificOutput:{hookEventName:"SessionStart",additionalContext:$c}}'
