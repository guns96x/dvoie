#!/usr/bin/env bash
# Збір Baseline Profile → android/app/src/main/baseline-prof.txt (docs/GUIDE.md → «Плавність»).
# Те саме, що робить BaselineProfileRule: застосунок проходить звичні сценарії «холодним» (без AOT), ART пише профіль
# гарячих класів і методів, ми його вивантажуємо. AGP вбудовує профіль у release/play (R8 переписує назви),
# profileinstaller встановлює його і для APK із сайту. Перезбирати після великих змін інтерфейсу.
#   cd android; $env:JAVA_HOME=...; .\gradlew.bat :app:installDebug -Pperf      (debug без налагодження, profileable)
#   bash ../tools/perf/profile.sh
# Емулятор pixel36 (1080×2400) — координати дотиків під нього.
set -e
export MSYS_NO_PATHCONV=1
P=ua.dvoie.chat
OUT="$(cd "$(dirname "$0")/../.." && pwd)/android/app/src/main/baseline-prof.txt"
D="$P/.DebugDrawerActivity"
tap() { adb shell input tap "$1" "$2"; sleep "${3:-1.2}"; }
swipe() { adb shell input swipe "$@" 250; sleep 0.5; }

adb shell cmd package compile --reset $P >/dev/null          # прибрати AOT, щоб усе пішло через профіль
for i in 1 2 3; do
  # справжній холодний старт (DvoieApp, MainActivity, перший екран)
  adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3
  # список чатів → чат → гортання → панель «вкласти» → назад; вкладки
  adb shell am force-stop $P
  adb shell am start -W -n $D --ez fake true --ez real true --es skin aurora >/dev/null; sleep 4
  swipe 540 1600 540 900; swipe 540 900 540 1600
  tap 500 760 3                                               # перший чат
  for k in 1 2 3; do swipe 540 700 540 1900; done
  for k in 1 2 3; do swipe 540 1900 540 700; done
  swipe 500 200 500 1100; adb shell input keyevent BACK; sleep 1   # шторка чату, обидва рівні
  tap 716 2248 1.5; adb shell input keyevent BACK; sleep 1   # «вкласти»
  adb shell input keyevent BACK; sleep 1.5
  tap 525 2240; tap 725 2240; tap 929 2240; tap 150 2240     # «Дзвінки», «Нотатки», «Налаштування», «Чати»
  # довгий чат із фото й кружечками
  adb shell am force-stop $P
  adb shell am start -W -n $D --ez fake true --ez real true --ez long true --es skin horizon --es start chat/a_b >/dev/null; sleep 5
  for k in 1 2 3 4 5 6; do swipe 540 700 540 1900; done
  for k in 1 2 3; do swipe 540 1900 540 700; done
  # альбоми фото
  adb shell am force-stop $P
  adb shell am start -W -n $D --ez fake true --ez real true --es albumtest 1 --es start chat/a_b >/dev/null; sleep 4
  for k in 1 2 3; do swipe 540 700 540 1900; swipe 540 1900 540 700; done
done

# вивантажити профіль (SAVE_PROFILE — приймач profileinstaller, SIGUSR1 у власний процес)
adb shell am broadcast -a androidx.profileinstaller.action.SAVE_PROFILE $P/androidx.profileinstaller.ProfileInstallReceiver >/dev/null
sleep 2
adb shell pm dump-profiles --dump-classes-and-methods $P >/dev/null
adb shell cat /data/misc/profman/$P-primary.prof.txt | tr -d '\r' \
  | grep -vE '^\[|^(H?S?P?)?Lua/dvoie/chat/(DebugDrawerActivity|E2E|DebugTools)' > "$OUT.tmp"   # без масивів
mv "$OUT.tmp" "$OUT"
echo "baseline-prof.txt: $(wc -l < "$OUT") правил ($(grep -c 'Lua/dvoie/chat/' "$OUT") — код Dvoie)"
adb shell cmd package compile -m speed -f $P >/dev/null          # назад до звичного для замірів стану
