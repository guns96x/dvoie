# Картинки для сторінки Dvoie в Google Play (design/play):
#   icon-512.png — значок; feature-1024x500.png — банер; screen-*.png — скриншоти 1080×2160 (Play: довша сторона ≤ 2× коротшої).
# Скриншоти знімаються на емуляторі (raw/), тут лише обрізаються від рядка стану й смужки жестів.
$ErrorActionPreference = "Stop"
$dir = $PSScriptRoot
$edge = @("${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
$page = ([Uri](Join-Path $dir "src\art.html")).AbsoluteUri
$tmp = Join-Path $env:TEMP "dvoie-edge"
& $edge --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --user-data-dir=$tmp --window-size=512,512 --screenshot="$dir\icon-512.png" "$page`?icon" 2>$null
& $edge --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --user-data-dir=$tmp --window-size=1024,500 --screenshot="$dir\feature-1024x500.png" "$page" 2>$null
Start-Sleep 2

Add-Type -AssemblyName System.Drawing
Get-ChildItem (Join-Path $dir "raw") -Filter *.png | ForEach-Object {
    $src = [System.Drawing.Image]::FromFile($_.FullName)
    $top = 130; $h = 2160
    $dst = New-Object System.Drawing.Bitmap $src.Width, $h
    $g = [System.Drawing.Graphics]::FromImage($dst)
    $g.DrawImage($src, (New-Object System.Drawing.Rectangle 0, 0, $src.Width, $h), (New-Object System.Drawing.Rectangle 0, $top, $src.Width, $h), [System.Drawing.GraphicsUnit]::Pixel)
    $dst.Save((Join-Path $dir ("screen-" + $_.Name)), [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $dst.Dispose(); $src.Dispose()
}
Get-ChildItem $dir -Filter *.png | Select-Object Name, Length
