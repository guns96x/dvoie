package ua.dvoie.chat.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Візерунок фону чату: власні дрібні мотиви «Двоє» — серця, іскри, кільця, два сплетені кола, хвильки, крапки.
 * Тонкий контур кольором теми, тож фон лишається спокійним і в одній палітрі з бульбашками.
 * Контур будується раз на розмір екрана (drawWithCache), гортання його не перемальовує.
 */
fun Modifier.doodles(tint: Color): Modifier = drawWithCache {
    val cell = 76.dp.toPx()
    val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val path = Path()
    val rnd = java.util.Random(11)   // сталий візерунок: не «стрибає» між відкриттями чату
    var row = 0
    var y = -cell * 0.3f
    while (y < size.height + cell) {
        var x = if (row % 2 == 0) -cell * 0.3f else cell * 0.2f
        while (x < size.width + cell) {
            val c = Offset(x + (rnd.nextFloat() - 0.5f) * cell * 0.3f, y + (rnd.nextFloat() - 0.5f) * cell * 0.3f)
            val s = cell * (0.15f + rnd.nextFloat() * 0.07f)
            val a = (rnd.nextFloat() - 0.5f) * 1.1f   // нахил до ±30°
            fun p(dx: Float, dy: Float) = Offset(c.x + dx * cos(a) - dy * sin(a), c.y + dx * sin(a) + dy * cos(a))
            fun move(dx: Float, dy: Float) = p(dx, dy).let { path.moveTo(it.x, it.y) }
            fun line(dx: Float, dy: Float) = p(dx, dy).let { path.lineTo(it.x, it.y) }
            fun quad(cx: Float, cy: Float, dx: Float, dy: Float) {
                val k = p(cx, cy); val e = p(dx, dy); path.quadraticTo(k.x, k.y, e.x, e.y)
            }
            fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, dx: Float, dy: Float) {
                val k1 = p(x1, y1); val k2 = p(x2, y2); val e = p(dx, dy); path.cubicTo(k1.x, k1.y, k2.x, k2.y, e.x, e.y)
            }
            fun ring(dx: Float, dy: Float, r: Float) = p(dx, dy).let { path.addOval(Rect(it, r)) }
            when (rnd.nextInt(6)) {
                0 -> { // серце
                    move(0f, s * 0.55f)
                    cubic(-s * 1.15f, -s * 0.15f, -s * 0.55f, -s * 1.0f, 0f, -s * 0.4f)
                    cubic(s * 0.55f, -s * 1.0f, s * 1.15f, -s * 0.15f, 0f, s * 0.55f)
                }
                1 -> { // іскра
                    move(0f, -s); quad(0f, 0f, s * 0.8f, 0f); quad(0f, 0f, 0f, s); quad(0f, 0f, -s * 0.8f, 0f); quad(0f, 0f, 0f, -s)
                }
                2 -> ring(0f, 0f, s * 0.55f)
                3 -> { ring(-s * 0.3f, 0f, s * 0.45f); ring(s * 0.3f, 0f, s * 0.45f) }   // двоє
                4 -> { move(-s, 0f); quad(-s * 0.5f, -s * 0.55f, 0f, 0f); quad(s * 0.5f, s * 0.55f, s, 0f) }
                else -> { ring(-s * 0.35f, 0f, s * 0.1f); ring(s * 0.35f, 0f, s * 0.1f); move(-s * 0.6f, s * 0.45f); line(s * 0.6f, s * 0.45f) }
            }
            x += cell
        }
        y += cell * 0.82f; row++
    }
    onDrawBehind { drawPath(path, tint, style = stroke) }
}
