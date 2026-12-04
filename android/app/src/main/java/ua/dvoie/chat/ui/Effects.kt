package ua.dvoie.chat.ui

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Повноекранні ефекти: надіслали одне емодзі 🎉 ❤️ 🎆 🔥 — і воно «вибухає» на весь екран в обох. */
object Effects {
    data class Effect(val id: Long, val kind: String, val emoji: String)

    private val hearts = setOf("❤", "💖", "💕", "😍", "🥰", "😘", "💗", "💓", "💞", "💘", "😻", "💝")
    private val confetti = setOf("🎉", "🎊", "🥳")
    private val fireworks = setOf("🎆", "🎇", "✨")
    private val rain = setOf("🔥", "😂", "🤣", "💩", "🌹", "⭐", "🌸", "💸", "🍾", "👍", "💯", "🍕", "❄", "☃", "🎈", "💔", "😭", "🤡")

    fun kindFor(text: String?): String? {
        val t = text?.trim()?.replace("️", "") ?: return null
        if (t.isEmpty() || t.codePointCount(0, t.length) > 2) return null
        return when (t) {
            in hearts -> "hearts"
            in confetti -> "confetti"
            in fireworks -> "fireworks"
            in rain -> "rain"
            else -> null
        }
    }
}

private class P(
    val x0: Float, val y0: Float, val vx: Float, val vy: Float, val g: Float,
    val rot: Float, val vr: Float, val size: Float, val color: Color, val delay: Float, val life: Float, val wobble: Float,
)

private val party = listOf(
    Color(0xFF7C5CFF), Color(0xFFB45BF2), Color(0xFFFF5E9C), Color(0xFFFFC94D), Color(0xFF2ECC71), Color(0xFF3A8DFF), Color(0xFFFF8A3D),
)

@Composable
fun EffectOverlay(effect: Effects.Effect?, onDone: () -> Unit) {
    if (effect == null) return
    val view = LocalView.current
    val duration = 3.4f
    var t by remember(effect.id) { mutableFloatStateOf(0f) }
    val parts = remember(effect.id) { arrayOfNulls<List<P>>(1) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }

    LaunchedEffect(effect.id) {
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            t = (now - start) / 1e9f
            if (t > duration) break
        }
        onDone()
    }
    // Тактильний супровід: серцебиття для сердечок, «бахи» для феєрверку.
    LaunchedEffect(effect.id) {
        when (effect.kind) {
            "hearts" -> repeat(3) { Haptic.long(view); delay(140); Haptic.tick(view); delay(560) }
            "fireworks" -> repeat(3) { Haptic.threshold(view); delay(420) }
            "confetti" -> { Haptic.confirm(view) }
            else -> Haptic.tick(view)
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val list = parts[0] ?: generate(effect.kind, w, h).also { parts[0] = it }
        for (p in list) {
            val lt = t - p.delay
            if (lt < 0 || lt > p.life) continue
            val x = p.x0 + p.vx * lt + p.wobble * sin(lt * 5f + p.rot)
            val y = p.y0 + p.vy * lt + 0.5f * p.g * lt * lt
            val a = ((p.life - lt) / 0.6f).coerceIn(0f, 1f) * (lt / 0.12f).coerceIn(0f, 1f)
            when (effect.kind) {
                "confetti" -> rotate(p.rot + p.vr * lt, Offset(x, y)) {
                    drawRect(p.color.copy(alpha = a), Offset(x - p.size / 2, y - p.size / 4), Size(p.size, p.size / 2))
                }
                "fireworks" -> {
                    drawCircle(p.color.copy(alpha = a), radius = p.size, center = Offset(x, y))
                    drawCircle(p.color.copy(alpha = a * 0.35f), radius = p.size * 2.4f, center = Offset(x, y))
                }
                else -> emoji(effect.emoji.takeIf { effect.kind == "rain" } ?: listOf("❤️", "💖", "💕", "💗")[(p.rot * 10).toInt().mod(4)],
                    x, y, p.size, a, p.rot + p.vr * lt, paint)
            }
        }
    }
}

private fun DrawScope.emoji(e: String, x: Float, y: Float, size: Float, alpha: Float, rot: Float, paint: Paint) {
    paint.textSize = size
    paint.alpha = (alpha * 255).toInt()
    drawContext.canvas.nativeCanvas.apply {
        save(); rotate(rot * 0.2f, x, y); drawText(e, x, y, paint); restore()
    }
}

private fun generate(kind: String, w: Float, h: Float): List<P> {
    val r = Random(System.nanoTime())
    fun f(a: Float, b: Float) = a + r.nextFloat() * (b - a)
    return when (kind) {
        "confetti" -> List(140) {
            P(f(0f, w), f(-h * 0.15f, -20f), f(-120f, 120f), f(150f, 420f), 260f, f(0f, 360f), f(-400f, 400f),
                f(14f, 26f), party.random(r), f(0f, 0.9f), 3.0f, f(10f, 40f))
        }
        "hearts" -> List(46) {
            P(f(0f, w), h + f(20f, 160f), f(-40f, 40f), f(-520f, -300f), 0f, f(0f, 10f), f(-20f, 20f),
                f(56f, 120f), Color.Red, f(0f, 1.3f), 2.6f, f(20f, 60f))
        }
        "fireworks" -> (0 until 4).flatMap { b ->
            val cx = f(w * 0.2f, w * 0.8f); val cy = f(h * 0.18f, h * 0.55f); val col = party.random(r); val d = b * 0.45f
            List(48) { i ->
                val ang = (i / 48f) * 6.283f + f(-0.05f, 0.05f); val sp = f(220f, 460f)
                P(cx, cy, cos(ang) * sp, sin(ang) * sp, 260f, 0f, 0f, f(3f, 6f), if (i % 5 == 0) Color.White else col, d, 1.5f, 0f)
            }
        }
        else -> List(34) {
            P(f(0f, w), f(-h * 0.3f, -60f), f(-30f, 30f), f(160f, 360f), 420f, f(0f, 10f), f(-40f, 40f),
                f(56f, 104f), Color.White, f(0f, 1.2f), 2.8f, f(5f, 25f))
        }
    }
}

/** Вибух реакції: емодзі «вистрибує» з пружинкою і розкидає іскри. */
@Composable
fun ReactionBurst(emoji: String, key: Any, modifier: Modifier = Modifier) {
    val p = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { p.animateTo(1f, tween(700)) }
    val v = p.value
    if (v >= 1f) return
    val c = LocalChat.current
    Box(modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2; val cy = size.height / 2
            repeat(10) { i ->
                val ang = i / 10f * 6.283f
                val d = 18.dp.toPx() + v * 40.dp.toPx()
                drawCircle((if (i % 2 == 0) c.accent else c.accent2).copy(alpha = (1f - v)), radius = (1f - v) * 4.dp.toPx() + 1f,
                    center = Offset(cx + cos(ang) * d, cy + sin(ang) * d))
            }
        }
        val s = if (v < 0.35f) v / 0.35f * 1.7f else 1.7f - (v - 0.35f) / 0.65f * 0.7f
        Text(emoji, fontSize = 30.sp, modifier = Modifier.graphicsLayer {
            scaleX = s; scaleY = s; alpha = if (v > 0.8f) (1f - v) / 0.2f else 1f; translationY = -v * 30.dp.toPx()
        })
    }
}
