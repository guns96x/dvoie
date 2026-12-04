# Публікація нової версії Dvoie однією командою:
#   .\publish.ps1 -Notes "Що нового"   (сайтова збірка; для Google Play — .\gradlew.bat :app:bundlePlay, див. docs/PLAY.md)
# 1) збирає підписаний APK; 2) кладе його на сайт разом з version.json (версія + SHA-256);
# 3) деплоїть хостинг; 4) смикає функцію, яка розсилає пуш "Доступна нова версія".
param([string]$Notes = "", [string]$PlayUrl = "")
$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot"

Push-Location "$root\android"
.\gradlew.bat assembleRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { Pop-Location; throw "Збірка не вдалася" }
Pop-Location

$gradle = Get-Content "$root\android\app\build.gradle.kts" -Raw
$code = [int]([regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value)
$name = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value

$apk = "$root\android\app\build\outputs\apk\release\app-release.apk"
Copy-Item $apk "$root\hosting\Dvoie.apk" -Force
# копія випуску — у releases\ (лише остання; сам APK у git не йде)
New-Item -ItemType Directory -Force "$root\releases" | Out-Null
Get-ChildItem "$root\releases" -Filter "Dvoie-*.apk" | Remove-Item
Copy-Item $apk "$root\releases\Dvoie-$name.apk" -Force
$sha = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLower()

$info = [ordered]@{ versionCode = $code; versionName = $name; url = "Dvoie.apk?v=$code"; sha256 = $sha; notes = $Notes }
# Переїзд у Google Play: сайтова версія покаже банер «Dvoie тепер у Google Play» (data/Updater.kt → playUrl).
# .\publish.ps1 -Notes "…" -PlayUrl "https://play.google.com/store/apps/details?id=ua.dvoie.chat"
if ($PlayUrl) { $info["play"] = $PlayUrl }
$json = $info | ConvertTo-Json
[IO.File]::WriteAllText("$root\hosting\version.json", $json, (New-Object Text.UTF8Encoding $false))

$html = Get-Content "$root\hosting\index.html" -Raw
$html = [regex]::Replace($html, 'Версія [0-9.]+', "Версія $name")
$html = [regex]::Replace($html, 'Version [0-9.]+', "Version $name")   # англійська частина сторінки (lang.js)
[IO.File]::WriteAllText("$root\hosting\index.html", $html, (New-Object Text.UTF8Encoding $false))

Push-Location $root
firebase.cmd deploy --only hosting --project dvoie-chat-1611 | Select-Object -Last 1
Pop-Location

$r = Invoke-RestMethod "https://europe-central2-dvoie-chat-1611.cloudfunctions.net/notifyRelease"
Write-Host "Опубліковано $name (код $code). Пуш про оновлення: $($r.sent)"
