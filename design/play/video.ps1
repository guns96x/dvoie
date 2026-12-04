# Промовідео Dvoie (≈20 с, 1920×1080, без звуку) з кадрів out/<мова>/wide-*.png (спершу render.ps1).
# Кожен кадр — повільне наближення, між кадрами — плавний перехід. Результат: out/<мова>/promo.mp4
param([string[]]$Langs = @("uk", "en"))
$ErrorActionPreference = "Stop"
$dir = $PSScriptRoot
$order = 1, 2, 3, 4, 5, 6, 8          # 7-й (безпека) пропускаємо — відео коротше; 8 — фінальний кадр
$dur = 2.8; $fade = 0.5; $fps = 30
foreach ($l in $Langs) {
    $o = Join-Path $dir "out\$l"
    $in = @(); $f = @(); $k = 0
    foreach ($n in $order) {
        $d = if ($n -eq 8) { 3.6 } else { $dur }
        $frames = [int]($d * $fps)
        $in += "-loop", "1", "-t", "$d", "-i", (Join-Path $o "wide-$n.png")
        # наближення 1.00 → 1.06 по центру (масштаб ×2 спершу, щоб рух був плавним, без «сходинок»)
        $f += "[$k]scale=3840:2160,zoompan=z='1+0.06*on/$frames':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=1:s=1920x1080:fps=$fps,setsar=1,format=yuv420p[v$k]"
        $k++
    }
    $chain = "[v0]"; $t = 0.0
    for ($i = 1; $i -lt $k; $i++) {
        $t += $dur - $fade
        $chain += "[v$i]xfade=transition=fade:duration=$($fade):offset=$([math]::Round($t,2))"
        $chain += if ($i -lt $k - 1) { "[x$i];[x$i]" } else { "[out]" }
    }
    $filter = ($f -join ";") + ";" + $chain
    ffmpeg -v error -y @in -filter_complex $filter -map "[out]" -c:v libx264 -preset slow -crf 20 -pix_fmt yuv420p -movflags +faststart (Join-Path $o "promo.mp4")
    Get-Item (Join-Path $o "promo.mp4") | Select-Object FullName, @{n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } }
}
