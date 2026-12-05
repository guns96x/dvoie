# Картинки для сторінки Dvoie в Google Play і на сайті (design/play), рендер через Edge headless:
#   icon-512.png — значок: тепер із tools/genai/icon.py (щит, згенерований у Vertex), тут не малюється
#   out/<мова>/feature.png — банер 1024×500; out/<мова>/N.png — рекламні скриншоти 1080×1920 (src/shots.html)
#   out/<мова>/wide-N.png — кадри 1920×1080 для промовідео (video.ps1)
# Знімки екрана — raw/<мова>/*.png (емулятор, DebugDrawerActivity: fake + real + en + sealhash; див. docs/PLAY.md).
param([string[]]$Langs = @("uk", "en"))
$ErrorActionPreference = "Stop"
$dir = $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
$tmp = Join-Path $env:TEMP "dvoie-edge"
function Shot([string]$page, [string]$query, [int]$w, [int]$h, [string]$out) {
    $url = ([Uri](Join-Path $dir "src\$page")).AbsoluteUri + "?" + $query
    & $edge --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --virtual-time-budget=3000 `
        --user-data-dir=$tmp --window-size="$w,$h" --screenshot="$out" $url 2>$null | Out-Null
}
# (значок — tools/genai/icon.py)
foreach ($l in $Langs) {
    $o = Join-Path $dir "out\$l"; New-Item -ItemType Directory -Force $o | Out-Null
    Shot "shots.html" "lang=$l&feature" 1024 500 (Join-Path $o "feature.png")
    foreach ($i in 1..7) {
        Shot "shots.html" "lang=$l&i=$i" 1080 1920 (Join-Path $o "$i.png")
        Shot "shots.html" "lang=$l&wide=$i" 1920 1080 (Join-Path $o "wide-$i.png")
    }
    Shot "shots.html" "lang=$l&outro" 1920 1080 (Join-Path $o "wide-8.png")
}
Get-ChildItem (Join-Path $dir "out") -Recurse -File | Measure-Object | ForEach-Object { "готово: $($_.Count) файлів" }
