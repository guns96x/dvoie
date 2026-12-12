package ua.dvoie.chat.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlin.random.Random

/**
 * Ефект «розсипання на пил» при видаленні (як у Telegram): бульбашка розпадається на частинки,
 * що хвилею зліва направо розлітаються вгору й тануть. Працює в обох — і в того, хто видалив, і в співрозмовника.
 */
object Dust {
    /** Повідомлення, що зараз «розсипаються». */
    val dying = mutableStateMapOf<String, Long>()
    const val DURATION = 1000
    fun start(id: String) { dying[id] = System.currentTimeMillis() }
    fun done(id: String) { dying.remove(id) }
}

private class Particle(val x: Float, val y: Float, val s: Float, val c: Color, val vx: Float, val vy: Float, val delay: Float)

private fun particles(src: Bitmap, density: Float): List<Particle> {
    val b = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
    var step = (3.5f * density).toInt().coerceAtLeast(3)
    while ((b.width / step) * (b.height / step) > 4500) step++
    val out = ArrayList<Particle>()
    val w = b.width.toFloat().coerceAtLeast(1f)
    var y = 0
    while (y < b.height) {
        var x = 0
        while (x < b.width) {
            val px = b.getPixel(x, y)
            val a = (px ushr 24) and 0xFF
            if (a > 40) {
                out += Particle(
                    x.toFloat(), y.toFloat(), step.toFloat(), Color(px),
                    vx = (Random.nextFloat() * 70f + 15f) * density,
                    vy = -(Random.nextFloat() * 110f + 25f) * density,
                    delay = (x / w) * 0.45f + Random.nextFloat() * 0.08f,
                )
            }
            x += step
        }
        y += step
    }
    return out
}

/**
 * Модифікатор для бульбашки: коли [active] — знімає її вигляд і розсипає на частинки. Поки ні — не коштує нічого: раніше кожна
 * бульбашка (і кожне фото альбому) тримала графічний шар, анімацію й корутину «про запас», і це гальмувало гортання.
 */
fun Modifier.dust(active: Boolean): Modifier = if (!active) this else composed {
    val layer = rememberGraphicsLayer()
    var ps by remember { mutableStateOf<List<Particle>?>(null) }
    val prog = remember { Animatable(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(Unit) {
        withFrameNanos { }            // кадр, щоб вигляд записався у шар
        val bmp = runCatching { layer.toImageBitmap().asAndroidBitmap() }.getOrNull()
        ps = bmp?.let { runCatching { particles(it, density) }.getOrNull() } ?: emptyList()
        prog.animateTo(1f, tween(Dust.DURATION, easing = LinearEasing))
    }
    drawWithContent {
        val list = ps
        if (list == null) {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
            return@drawWithContent
        }
        val t = prog.value
        for (p in list) {
            val lt = ((t - p.delay) / 0.55f).coerceIn(0f, 1f)
            if (lt >= 1f) continue
            val e = lt * lt
            drawRect(
                p.c.copy(alpha = p.c.alpha * (1f - lt)),
                Offset(p.x + p.vx * e, p.y + p.vy * e),
                Size(p.s * (1f - 0.4f * lt), p.s * (1f - 0.4f * lt)),
            )
        }
    }
}
