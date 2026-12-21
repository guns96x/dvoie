# Галерея Google Play (21.12.2026): out/<мова>/g1..g8.png 1080×1920 і g-feature.png 1024×500 — із src/gallery/ (docs/PLAY.md)
param([string[]]$Langs = @("uk", "en"))
$ErrorActionPreference = "Stop"; $dir = $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
$jobs = foreach ($l in $Langs) {
    New-Item -ItemType Directory -Force (Join-Path $dir "out\$l") | Out-Null
    foreach ($i in 1..8) { ,@("card.html?lang=$l&i=$i", "1080,1920", "out\$l\g$i.png") }
    ,@("feature.html?lang=$l", "1024,500", "out\$l\g-feature.png")
}
# по чотири одночасно, кожен зі своїм профілем (спільний профіль Edge мовчки нічого не малює)
$jobs | ForEach-Object -ThrottleLimit 4 -Parallel {
    $page, $size, $out = $_; $ud = Join-Path $env:TEMP ("dvoie-gal-" + [guid]::NewGuid().ToString("N"))
    $url = ([Uri](Join-Path $using:dir "src\gallery\")).AbsoluteUri + $page
    Start-Process -FilePath $using:edge -Wait -WindowStyle Hidden -ArgumentList @("--headless=new", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files",
        "--virtual-time-budget=4000", "--user-data-dir=$ud", "--window-size=$size", "--screenshot=$(Join-Path $using:dir $out)", $url)
    Remove-Item -Recurse -Force $ud -ErrorAction SilentlyContinue
}
"OK: $($jobs.Count)"
