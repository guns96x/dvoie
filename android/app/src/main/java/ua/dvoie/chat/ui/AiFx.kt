package ua.dvoie.chat.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Стан «дихання» ШІ: спокій, слухаю (з рівнем голосу), думаю. */
enum class AiPhase { IDLE, LISTEN, THINK }

/**
 * «Дихання» ШІ довкола капсули поля вводу: переливна градієнтна рамка в кольорах стилю (accent → accent2 → accent),
 * м'яке світіння, що пульсує; «слухаю» — світіння в такт голосу ([level] 0..1); «думаю» — градієнт біжить швидше
 * й по полю проходить відблиск. Малюється за вмістом (drawBehind), розмітку не змінює.
 */
fun Modifier.aiGlow(on: Boolean, phase: AiPhase, level: Float = 0f, radius: Dp = 26.dp): Modifier = composed {
    val c = LocalChat.current
    val show by animateFloatAsState(if (on) 1f else 0f, tween(380), label = "aiShow")
    if (show < 0.01f) return@composed this
    val t = rememberInfiniteTransition(label = "ai")
    val angle by t.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(if (phase == AiPhase.THINK) 1400 else 5200, easing = LinearEasing)), label = "ang")
    val breathe by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(if (phase == AiPhase.THINK) 700 else 1900), RepeatMode.Reverse), label = "br")
    val sweep by t.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "sw")
    val lvl by animateFloatAsState(level, tween(90), label = "lvl")
    val colors = listOf(c.accent, c.accent2, Color(0xFF6EE7F0), c.accent)
    this.drawBehind {
        val r = radius.toPx()
        val cx = size.width / 2; val cy = size.height / 2
        val d = maxOf(size.width, size.height)
        // градієнт обертається довкола центру
        val brush = Brush.linearGradient(colors,
            start = Offset(cx + cos(angle) * d / 2, cy + sin(angle) * d / 2),
            end = Offset(cx - cos(angle) * d / 2, cy - sin(angle) * d / 2))
        val power = when (phase) {
            AiPhase.IDLE -> 0.45f + 0.35f * breathe
            AiPhase.LISTEN -> 0.55f + 0.45f * lvl.coerceIn(0f, 1f)
            AiPhase.THINK -> 0.6f + 0.4f * breathe
        } * show
        // м'яке світіння: кілька розширених контурів зі спадною прозорістю
        for (i in 4 downTo 1) {
            val grow = i * (if (phase == AiPhase.LISTEN) 2.6f + 3.5f * lvl else 2.6f).dp.toPx()
            drawRoundRect(brush, topLeft = Offset(-grow, -grow), size = Size(size.width + grow * 2, size.height + grow * 2),
                cornerRadius = CornerRadius(r + grow), alpha = (0.30f / i) * power, style = Stroke(width = 2.5.dp.toPx() + grow * 0.7f))
        }
        // легкий кольоровий фон усередині
        drawRoundRect(brush, cornerRadius = CornerRadius(r), alpha = 0.10f * power)
        // «думаю» — відблиск біжить по полю
        if (phase == AiPhase.THINK) {
            val x = size.width * sweep
            drawRoundRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.22f * show), Color.Transparent),
                startX = x - size.width * 0.25f, endX = x + size.width * 0.25f), cornerRadius = CornerRadius(r))
        }
        // сама рамка
        drawRoundRect(brush, cornerRadius = CornerRadius(r), alpha = (0.75f + 0.25f * breathe) * show, style = Stroke(width = 2.dp.toPx()))
    }
}
