#!/usr/bin/env bash
# Замір плавності гортання чату на емуляторі (docs/GUIDE.md → «Плавність»).
#   cd android; .\gradlew.bat :app:assembleDebug -Pperf   — debug без налагодження (інакше Compose повільний у рази й цифри брешуть)
#   adb install -r -t app/build/outputs/apk/debug/app-debug.apk; adb shell cmd package compile -m speed -f ua.dvoie.chat
#   bash tools/perf/scroll.sh [стиль] [додаткові --ez/--es для DebugDrawerActivity]
# Довгий тестовий чат (600 повідомлень, фото, кружечки): 12 змахів угору, 6 униз; дивіться «Janky frames» і «Slow UI thread».
# Емулятор — лише порівняння «до/після», не абсолютні цифри телефона. Емулятор запускати з -gpu host (з програмною графікою падає).
SKIN=${1:-aurora}; shift
adb shell am force-stop ua.dvoie.chat
adb shell am start -n ua.dvoie.chat/.DebugDrawerActivity --ez fake true --ez real true --ez long true --es start chat/a_b --es skin "$SKIN" "$@" >/dev/null
sleep 6
adb shell dumpsys gfxinfo ua.dvoie.chat reset >/dev/null
for i in $(seq 1 12); do adb shell input swipe 540 700 540 1900 120; sleep 0.4; done
for i in $(seq 1 6); do adb shell input swipe 540 1900 540 700 120; sleep 0.4; done
adb shell dumpsys gfxinfo ua.dvoie.chat | tr -d '\r' | grep -E "Total frames|Janky frames:|50th|90th|99th|Slow UI thread|Slow issue draw"
