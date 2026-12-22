#!/usr/bin/env bash
# Замір плавності панелі смайлів: тягнемо її пальцем із поля вводу й назад (docs/GUIDE.md → «Плавність»). Емулятор на 120 Гц — див. GUIDE.
#   cd android; .\gradlew.bat :app:assembleDebug -Pperf; adb install -r -t …; adb shell cmd package compile -m speed -f ua.dvoie.chat
#   bash tools/perf/panel.sh [стиль]
# «перший» — щойно відкрили чат і потягнули; «далі» — ще 5 разів. Дивитися на «довших за 8,3 / 16,7 мс» і найдовший кадр.
export MSYS_NO_PATHCONV=1
P=ua.dvoie.chat; SKIN=${1:-aurora}
open() { adb shell am force-stop $P; adb shell am start -W -n $P/.DebugDrawerActivity --ez fake true --ez real true --ez long true --es start chat/a_b --es skin "$SKIN" >/dev/null; sleep "$1"; }
# панель відкривається на останній вкладці — ставимо «Смайли» (TAB=1 — GIF, 2 — стікери)
open 4; adb shell "input swipe 480 2230 480 1500 350; sleep 1.2; input tap $((280 + 260 * ${TAB:-0})) 1462; sleep 0.6"; open 6
stat() { adb shell dumpsys gfxinfo $P framestats | tr -d '\r' | awk -F, -v n="$1" '
  /^Flags,/ { for (i=1;i<=NF;i++) c[$i]=i; next }
  c["FrameCompleted"] && $1==0 && NF>10 { s=$c["IntendedVsync"]; if (s in seen) next; seen[s]=1; d=($c["FrameCompleted"]-s)/1e6; u=($c["SyncQueued"]-s)/1e6; if (d>0 && d<5000) { k++; a[k]=d; b[k]=u; if (d>8.3) j++; if (d>16.7) h++; if (u>8.3) q++ } }
  END { asort2(a,k); asort2(b,k); printf "%-7s кадрів %3d · довших за 8,3 мс: %3d · за 16,7: %3d · середній %.1f · 90%% %.1f · найдовший %.1f | наш потік: середній %.1f · 90%% %.1f · найдовший %.1f\n", n,k,j,h,a[int(k/2)+1],a[int(k*.9)],a[k],b[int(k/2)+1],b[int(k*.9)],b[k] }
  function asort2(x,m, i,t,z) { for (i=2;i<=m;i++) { t=x[i]; for (z=i-1; z>0 && x[z]>t; z--) x[z+1]=x[z]; x[z+1]=t } }'; }
pull() { adb shell "input swipe 480 2230 480 1500 350; sleep 0.7"; }
push() { adb shell "input swipe 480 1390 480 2250 350; sleep 0.7"; }
adb shell dumpsys gfxinfo $P reset >/dev/null; pull; stat "перший"
[ -n "$SHOT" ] && adb exec-out screencap -p > "$SHOT"
push
for i in 1 2 3; do adb shell dumpsys gfxinfo $P reset >/dev/null; pull; stat "угору"; adb shell dumpsys gfxinfo $P reset >/dev/null; push; stat "униз"; done
