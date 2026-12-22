#!/usr/bin/env bash
# Які потоки застосунку працюють протягом N секунд (точний лічильник ядра; `top -H` на короткоживучих потоках бреше).
#   bash tools/perf/threads.sh 5
export MSYS_NO_PATHCONV=1
PID=$(adb shell pidof ua.dvoie.chat | tr -d '\r'); N=${1:-5}
snap() { adb shell "for t in /proc/$PID/task/*; do [ -r \$t/stat ] && cat \$t/stat 2>/dev/null; done"; }
{ snap; sleep "$N"; echo ===; snap; } | tr -d '\r' | awk -v n="$N" '/^===/ { s=1; next }
  { i=index($0,"("); j=match($0,/\) [A-Z] /); if (!j) next; id=$1; name=substr($0,i+1,j-i-1); split(substr($0,j+2),f," "); c=f[12]+f[13]
    if (!s) a[id]=c; else { d=c-a[id]; t+=d; u[name]+=d } }
  END { for (k in u) if (u[k]/n>=0.4) printf "%5.1f%%  %s\n",u[k]/n,k; printf "%5.1f%%  разом\n",t/n }' | sort -rn
