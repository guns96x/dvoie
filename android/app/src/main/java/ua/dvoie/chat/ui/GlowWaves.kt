package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.nativeCanvas
import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Кольори «живого сяйва»: бірюза, фіолет, рожевий, синій, бузок. */
val GlowColors = listOf(Color(0xFF5FF3EC), Color(0xFF7B5CFF), Color(0xFFE06BC8), Color(0xFF3A8DFF), Color(0xFFB45BF2))

/**
 * Світна лінія: кілька прозорих шарів (широкий і ледь видимий → вузький і яскравий) + нитка поверх.
 * Без BlurMaskFilter: той на кожному кадрі заново розмиває форму на процесорі, і хвиля, що весь час
 * змінюється, губить кадри й блимає. Шари малює відеокарта — стабільно й плавно.
 */
/** Хвиля, що згасає до країв: кольоровий градієнт уздовж [x0]..[x1] — кінці не злипаються в білу смугу. */
private fun DrawScope.glowStrokeFaded(path: Path, color: Color, width: Float, x0: Float, x1: Float) {
    fun b(a: Float) = Brush.horizontalGradient(0f to Color.Transparent, 0.22f to color.copy(alpha = a), 0.78f to color.copy(alpha = a), 1f to Color.Transparent, startX = x0, endX = x1)
    drawPath(path, b(0.05f), style = Stroke(width * 7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, b(0.10f), style = Stroke(width * 3.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, b(0.22f), style = Stroke(width * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, b(0.85f), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Suppress("UNUSED_PARAMETER")
private fun DrawScope.glowStroke(path: Path, color: Color, width: Float, blur: Float) {
    drawPath(path, color.copy(alpha = 0.06f), style = Stroke(width * 8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = 0.11f), style = Stroke(width * 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color.copy(alpha = 0.24f), style = Stroke(width * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun Path.asAndroid(): android.graphics.Path = (this as androidx.compose.ui.graphics.AndroidPath).internalPath

/**
 * Обвідна хвилі: 0 на краях, 1 посередині. УВАГА: sin(π·1) у float — крихітне ВІД'ЄМНЕ число,
 * а від'ємне в дробовому степені = NaN; контур із NaN Skia мовчки не малює — хвилі зникали
 * щоразу, коли ширина області ділилась на 3 (а вона «стрибала» разом із цифрами таймера).
 */
internal fun waveEnvelope(tt: Float): Float = sin(PI.toFloat() * tt.coerceIn(0f, 1f)).coerceAtLeast(0f).pow(2.2f)

/** Висота точки хвилі [k] у позиції [x] (вся математика — тут, щоб її можна було перевірити тестом). */
internal fun waveY(x: Float, cx: Float, half: Float, cy: Float, w: Float, amp: Float, k: Int, phase: Float): Float {
    val f = (1.5f + k * 0.45f) * 2f * PI.toFloat() / w
    val a = amp * (1f - k * 0.12f)
    val tt = (x - (cx - half)) / (2 * half)
    val env = waveEnvelope(tt)
    return cy + sin(x * f + phase * (1f + k * 0.35f) + k * 1.3f) * a * env +
        sin(x * f * 2.3f - phase * 1.4f + k * 2f) * a * 0.22f * env
}

/**
 * Кілька світних хвиль, що переплітаються й «дихають» у такт голосу.
 * [level] 0..1 — гучність; [reveal] 0..1 — наскільки хвилі розкрились від центру в сторони.
 */
@Composable
fun GlowWaves(level: Float, reveal: Float, modifier: Modifier = Modifier, gain: Float = 0.34f) {
    val t = rememberInfiniteTransition(label = "glow")
    // Довгий цикл, кратний усім частотам (1+0.35k, 1.4, 2) — без «стрибка» хвиль на межі циклу
    val phase by t.animateFloat(0f, (2 * PI * 20).toFloat(), infiniteRepeatable(tween(34_000, easing = LinearEasing)), label = "ph")
    val lvl by animateFloatAsState(level, spring(dampingRatio = 0.8f, stiffness = 180f), label = "lvl")
    val paths = remember { List(GlowColors.size) { Path() } }
    Canvas(modifier) {
        val w = size.width; val cy = size.height / 2; val cx = w / 2
        val half = w / 2 * reveal.coerceIn(0f, 1f)
        if (half < 2f) return@Canvas
        // У тиші хвилі не сходяться в одну білу лінію: лишається помітний «подих» (≈30%), голос здіймає їх до максимуму
        val breath = 0.85f + 0.15f * sin(phase * 2f)
        val amp = size.height * gain * (0.3f + 0.7f * lvl) * breath
        // м'яке сяйво в центрі
        drawCircle(Brush.radialGradient(listOf(Color(0x557B5CFF), Color.Transparent), center = Offset(cx, cy), radius = half * 0.9f),
            radius = half * 0.9f, center = Offset(cx, cy))
        GlowColors.forEachIndexed { k, col ->
            val p = paths[k]; p.reset()
            var x = cx - half
            var first = true
            while (x <= cx + half) {
                val y = waveY(x, cx, half, cy, w, amp, k, phase).let { if (it.isFinite()) it else cy }
                if (first) { p.moveTo(x, y); first = false } else p.lineTo(x, y)
                x += 3f
            }
            glowStrokeFaded(p, col, 1.7f * density, cx - half, cx + half)
        }
    }
}

/** Сяйво хвилями навколо кола (для кружечка): радіус кола [radiusPx] від центру полотна. */
@Composable
fun GlowRing(level: Float, radiusPx: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "ring")
    val phase by t.animateFloat(0f, (2 * PI * 10).toFloat(), infiniteRepeatable(tween(22_000, easing = LinearEasing)), label = "ph")
    val lvl by animateFloatAsState(level, spring(dampingRatio = 0.8f, stiffness = 180f), label = "lvl")
    val paths = remember { List(GlowColors.size) { Path() } }
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val amp = (4f + 18f * lvl) * density
        drawCircle(Brush.radialGradient(listOf(Color(0x447B5CFF), Color.Transparent), center = c, radius = radiusPx + 60 * density),
            radius = radiusPx + 60 * density, center = c)
        GlowColors.forEachIndexed { k, col ->
            val p = paths[k]; p.reset()
            for (i in 0..180) {
                val a = i * 2f * PI.toFloat() / 180f
                val r = radiusPx + 6 * density + sin(a * (4 + k) + phase * (1f + k * 0.3f) + k * 1.7f) * amp * (1f - k * 0.12f) +
                    sin(a * 9 - phase + k) * amp * 0.25f
                val x = c.x + cos(a) * r; val y = c.y + sin(a) * r
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            glowStroke(p, col, 2f * density, 9f * density)
        }
    }
}
