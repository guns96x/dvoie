package ua.dvoie.chat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import ua.dvoie.chat.L

/** «Тактична»: жива карта. Двоє йдуть назустріч своїми стежками, відстань між ними меншає, поки не зійдуться; далі — нова зустріч. Крутиться промінь, тече річка, тінями пливуть хмари. */
internal class MapVista(c: ChatColors) : Vista(c) {
    private lateinit var ground: Brush; private lateinit var cover: Brush; private lateinit var sweep: Brush; private lateinit var river: Path; private val amber = Color(0xFFF0AC52)
    private var chart: Sheet? = null; private var build: (() -> Sheet)? = null
    private val tops = listOf(floatArrayOf(84f, .24f, 86f, 1f), floatArrayOf(318f, .36f, 96f, 1.1f), floatArrayOf(150f, .55f, 74f, .8f), floatArrayOf(350f, .68f, 80f, .9f), floatArrayOf(40f, .78f, 78f, .85f), floatArrayOf(230f, .92f, 90f, .8f), floatArrayOf(236f, .10f, 70f, .7f))
    /** Стежки двох до спільної точки: частки ширини й висоти. */
    private class Way(val a: Path, val b: Path) { val ma = PathMeasure().apply { setPath(a, false) }; val mb = PathMeasure().apply { setPath(b, false) } }
    private lateinit var ways: List<Way>
    private val shade = List(4) { i -> floatArrayOf(i * 150f, .18f + .22f * i, 250f + 60f * (i % 2), 6f + 2.5f * i) }
    private val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = android.graphics.Typeface.MONOSPACE }

    override fun CacheDrawScope.build() {
        ground = Brush.verticalGradient(0f to Color(0xFF20261A), .5f to Color(0xFF283020), 1f to Color(0xFF1D2217), endY = H * px); cover = veil(.26f, .06f, .14f, .50f)
        sweep = Brush.sweepGradient(0f to Color.Transparent, .80f to Color.Transparent, .995f to c.accent.copy(alpha = .34f), 1f to Color.Transparent, center = Offset.Zero)
        river = Path().apply { moveTo(-40f, H * .40f); cubicTo(60f, H * .43f, 90f, H * .36f, 160f, H * .41f); cubicTo(236f, H * .465f, 210f, H * .56f, 280f, H * .60f); cubicTo(340f, H * .635f, 380f, H * .58f, 450f, H * .62f) }
        fun way(vararg v: Float) = Path().apply { moveTo(v[0] * 400f, v[1] * H); var i = 2; while (i < v.size) { cubicTo(v[i] * 400f, v[i + 1] * H, v[i + 2] * 400f, v[i + 3] * H, v[i + 4] * 400f, v[i + 5] * H); i += 6 } }
        ways = listOf(
            Way(way(.08f, .90f, .20f, .80f, .06f, .72f, .24f, .66f, .36f, .62f, .34f, .54f, .50f, .50f), way(.92f, .16f, .78f, .20f, .88f, .30f, .70f, .34f, .56f, .37f, .66f, .46f, .50f, .50f)),
            Way(way(.06f, .20f, .22f, .22f, .16f, .32f, .30f, .34f, .44f, .36f, .40f, .44f, .56f, .45f), way(.94f, .84f, .80f, .78f, .92f, .66f, .74f, .62f, .60f, .59f, .72f, .50f, .56f, .45f)),
            Way(way(.94f, .26f, .80f, .30f, .84f, .40f, .66f, .42f, .54f, .43f, .56f, .52f, .42f, .56f), way(.10f, .88f, .30f, .84f, .20f, .74f, .36f, .70f, .50f, .67f, .32f, .60f, .42f, .56f)),
        )
        // горизонталі рахуються довго — збоку від головної нитки, карта проступить, щойно готові
        val got = Relief.of(H, tops); chart = null; val scope = this
        build = { val (thin, bold) = got.lines!!; with(scope) { sheet(-40f, H + 40f, -44f, 444f) { translateBy(-44f, -40f) { drawPath(thin, c.accent, alpha = .24f, style = Stroke(.8f)); drawPath(bold, c.accent, alpha = .46f, style = Stroke(1.3f)) } } } }
        if (got.lines != null) { chart = build!!(); build = null }
        relief = got
    }
    private var relief: Relief? = null
    private inline fun DrawScope.translateBy(x: Float, y: Float, draw: DrawScope.() -> Unit) = withTransform({ translate(x, y) }) { draw() }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; drawRect(ground)
        val dx = side * 13f + 9f * sin(t * .05f); val dy = pan * 16f + 8f * cos(t * .043f)
        val hill = Soft.dot.on(this, u, Color(0xFF7C8A4C)); for (m in tops) hill.put(m[0] + dx, m[1] * H + dy, m[2] * 3.3f, m[2] * 2.9f, .34f * m[3])
        inUnits { translateBy(dx, dy) {
            var x = -50f; while (x < 460f) { drawLine(c.accent, Offset(x, -20f), Offset(x, H + 20f), .6f, alpha = .11f); x += 50f }; var y = -50f; while (y < H + 50f) { drawLine(c.accent, Offset(-20f, y), Offset(420f, y), .6f, alpha = .11f); y += 50f }
            drawPath(river, Color(0xFF47696B), alpha = .55f, style = Stroke(9f, cap = StrokeCap.Round)); drawPath(river, Color(0xFF7FB0AC), alpha = .20f, style = Stroke(5f, cap = StrokeCap.Round))
            drawPath(river, Color(0xFFCBE8DF), alpha = .42f, style = Stroke(1.1f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 17f, 4f, 22f), -t * 13f)))
        } }
        relief?.lines; chart?.let { put(it, dx, dy) }
        meet(t, u, dx, dy)
        val dark = Soft.smoke.on(this, u, Color(0xFF0B0E07)); for (s in shade) { val x = fract((s[0] + t * s[3]) / 760f) * 760f - 180f; dark.put(x + side * 24f, s[1] * H + pan * 26f + 14f * sin(t * .06f + s[0]), s[2], s[2] * .62f, .36f) }
        compass(t, k, u); drawRect(cover)
    }
    /** Дві позначки сходяться: пройдене — суцільною лінією, попереду — пунктир, що біжить; посередині відстань. */
    private val done = Path(); private var told = -1; private var said = ""
    private fun DrawScope.meet(t: Float, u: Float, dx: Float, dy: Float) {
        val long = 64f; val n = floor(t / long); val q = (t - n * long) / long; val w = ways[Math.floorMod(n.toInt(), ways.size)]; val go = soft(q / .78f) * .5f + (q / .78f).coerceIn(0f, 1f) * .5f; val a = soft(q / .05f) * (1 - soft((q - .94f) / .06f)); val won = soft((q - .77f) / .04f)
        val la = w.ma.length; val lb = w.mb.length; val pa = w.ma.getPosition(la * go.coerceAtMost(.999f)); val pb = w.mb.getPosition(lb * go.coerceAtMost(.999f))
        withTransform({ translate((pa.x + dx) * u, (pa.y + dy) * u); rotate(t * 42f, Offset.Zero); scale(108f * u, 108f * u, Offset.Zero) }) { drawCircle(sweep, 1f, Offset.Zero, alpha = a) }
        inUnits { translateBy(dx, dy) {
            drawCircle(c.accent, 108f, pa, alpha = .16f * a, style = Stroke(.8f)); drawCircle(c.accent, 54f, pa, alpha = .12f * a, style = Stroke(.7f))
            val ahead = Stroke(1.7f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f), -t * 7f)); drawPath(w.a, amber, alpha = .50f * a, style = ahead); drawPath(w.b, amber, alpha = .50f * a, style = ahead)
            for ((m, l) in listOf(w.ma to la, w.mb to lb)) { done.rewind(); m.getSegment(0f, l * go, done, true); drawPath(done, amber, alpha = .85f * a, style = Stroke(2f, cap = StrokeCap.Round)) }
            for ((i, at) in listOf(pa, pb).withIndex()) { val beat = fract(t * .55f + i * .5f); drawCircle(amber, 6f + 17f * beat, at, alpha = .55f * (1 - beat) * a, style = Stroke(1.2f)); drawCircle(Color(0xFF1B1F14), 7.4f, at, alpha = a); drawCircle(amber, 5.8f, at, alpha = a); drawCircle(Color(0xFF1B1F14), 2.2f, at, alpha = a) }
            if (won > 0f) for (i in 0..2) { val g = fract(t * .5f + i / 3f); drawCircle(amber, 10f + 74f * g, pa, alpha = .8f * (1 - g) * won * a, style = Stroke(2.2f * (1 - g) + .3f)) }
        }
            // відстань напряму: 100 одиниць карти — кілометр
            val km = (pa - pb).getDistance() / 100f * (1 - won); val mid = (pa + pb) / 2f; val whole = (km * 100).roundToInt(); if (whole != told) { told = whole; said = L("{0} км", decimal(whole / 100f)) }; val s = said; label.textSize = 11.5f; label.color = 0xFFF3E3BD.toInt()
            val wide = label.measureText(s); val at = Offset((mid.x + dx + 16f).coerceIn(12f, 388f - wide), mid.y + dy - 14f); drawRoundRect(Color(0xFF14180E), Offset(at.x - 7f, at.y - 12f), Size(wide + 14f, 17f), androidx.compose.ui.geometry.CornerRadius(3f), alpha = .72f * a); label.alpha = (255 * a).toInt().coerceIn(0, 255); drawContext.canvas.nativeCanvas.drawText(s, at.x, at.y + .5f, label)
        }
    }
    /** Компас угорі: стрілка йде за нахилом телефона й сама ледь тремтить. */
    private fun DrawScope.compass(t: Float, k: VistaClock, u: Float) = withTransform({ translate((354f + k.side * 5f) * u, (152f + k.pan * 7f) * u); scale(u, u, Offset.Zero) }) {
        drawCircle(Color(0xFF14180E), 24f, Offset.Zero, alpha = .45f); drawCircle(c.accent, 24f, Offset.Zero, alpha = .55f, style = Stroke(1f)); for (i in 0 until 24) { val a = i * 15f * PI.toFloat() / 180f; val d = Offset(sin(a), -cos(a)); drawLine(c.accent, d * (if (i % 6 == 0) 17f else 20f), d * 22.4f, if (i % 6 == 0) 1.3f else .7f, alpha = .7f) }
        withTransform({ rotate(-22f + 26f * k.side + 2.4f * sin(t * 1.9f) + 1.2f * sin(t * 4.3f), Offset.Zero) }) { drawPath(NEEDLE, amber); drawPath(NEEDLE_S, c.accent, alpha = .6f) }; drawCircle(Color(0xFF14180E), 2f, Offset.Zero)
    }
    /** Горизонталі карти: рахуються один раз на висоту екрана, у фоновій нитці. */
    private class Relief { var lines by mutableStateOf<Pair<Path, Path>?>(null)
        companion object { private var last: Pair<Int, Relief>? = null
            fun of(h: Float, tops: List<FloatArray>): Relief { last?.takeIf { it.first == h.toInt() }?.let { return it.second }; val r = Relief(); last = h.toInt() to r
                kotlin.concurrent.thread(isDaemon = true, name = "relief") { val step = 5f; val nx = (488f / step).toInt(); val ny = ((h + 80f) / step).toInt()
                    val z = Array(nx + 1) { i -> FloatArray(ny + 1) { j -> val x = i * step - 44f; val y = j * step - 40f; var v = 0f; for (m in tops) { val ax = (x - m[0]) / m[2]; val ay = (y - m[1] * h) / (m[2] * .9f); v += m[3] * exp(-(ax * ax + ay * ay) * .8f) }; v + .075f * sin(x * .031f + 2f * sin(y * .017f)) + .06f * sin(y * .036f + x * .014f) + .02f * sin(x * .11f) * sin(y * .09f) } }
                    val thin = Path(); val bold = Path(); for (l in -2..18) contour(z, nx, ny, step, step, l * .067f, if (Math.floorMod(l, 5) == 0) bold else thin)
                    android.os.Handler(android.os.Looper.getMainLooper()).post { r.lines = thin to bold } }
                return r } } }
    private companion object { val NEEDLE = Path().apply { moveTo(0f, -18f); lineTo(3.6f, 0f); lineTo(-3.6f, 0f); close() }; val NEEDLE_S = Path().apply { moveTo(0f, 18f); lineTo(3.6f, 0f); lineTo(-3.6f, 0f); close() } }
}
