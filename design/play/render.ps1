# Картинки для сторінки Dvoie в Google Play і на сайті (design/play), рендер через Edge headless:
#   icon-512.png — значок: тепер із tools/genai/icon.py (щит, згенерований у Vertex), тут не малюється
#   out/<мова>/feature.png — банер 1024×500; out/<мова>/N.png — рекламні скриншоти 1080×1920 (src/shots.html)
#   out/<мова>/wide-N.png — кадри 1920×1080 для промовідео (video.ps1)
# Знімки екрана — raw/<мова>/*.png (емулятор, DebugDrawerActivity: fake + real + en + sealhash; див. docs/PLAY.md).
param([string[]]$Langs = @("uk", "en"))
$ErrorActionPreference = "Stop"
$dir = $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
$script:n = 0
function Shot([string]$page, [string]$query, [int]$w, [int]$h, [string]$out) {
    # Кожен знімок — свій профіль і чекаємо завершення: інакше Edge віддає наступні виклики вже запущеному
    # примірнику й мовчки нічого не малює (11.12.2026 перемалювався лише перший файл)
    $script:n++; $ud = Join-Path $env:TEMP "dvoie-edge-$($script:n)"
    $url = ([Uri](Join-Path $dir "src\$page")).AbsoluteUri + "?" + $query
    Start-Process -FilePath $edge -Wait -WindowStyle Hidden -ArgumentList @("--headless=new", "--disable-gpu", "--hide-scrollbars",
        "--allow-file-access-from-files", "--virtual-time-budget=3000", "--user-data-dir=$ud", "--window-size=$w,$h", "--screenshot=$out", $url)
    Remove-Item -Recurse -Force $ud -ErrorAction SilentlyContinue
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
