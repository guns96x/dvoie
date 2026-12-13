#!/usr/bin/env bash
# Окремі тести інтерфейсу без повного qa.sh: збірка → встановлення → запуск. Емулятор pixel36 має бути запущений.
# Використання: tools/test-one.sh Journeys#photoAlbum [GestureTest#inviteFromSettings ...]
# Явно лише емулятор: до adb буває під'єднано й справжній пристрій власника.
set -e
export ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}" JAVA_HOME="${JAVA_HOME_21:-C:/Program Files/Microsoft/jdk-21.0.13.21-hotspot}" MSYS_NO_PATHCONV=1
cd "$(dirname "$0")/../android"
P=ua.dvoie.chat.journeys; list=""
for t in "$@"; do list="$list,$P.$t"; done
[ -n "$list" ] || { echo "вкажіть тест, напр. Journeys#photoAlbum"; exit 2; }
./gradlew.bat :app:installDebug :app:installDebugAndroidTest -q
out=$(adb shell am instrument -w --user 0 -e class "${list#,}" ua.dvoie.chat.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r')
printf '%s\n' "$out" | grep -vE '^\s+at (androidx|android|java|org|kotlin|com)' | cut -c1-260 | head -60
printf '%s\n' "$out" | grep -q '^OK ('
