package ua.dvoie.chat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/*
 * Зміна стилю (власник, 29.12): дотик до плитки — вона трохи розкривається й поглинає весь екран, кожна тема — тим, що в ній уже є:
 * птахи тягнуть за собою папір, коло котиться озером, промінь варти обходить екран, сталь пропікається жаром… Далі оживає вся сцена,
 * і людина вже на тому самому екрані в новому стилі. Утримати плитку — погратися з темою на весь екран пальцем.
 * Накладка одна, різна лише межа ([Edge]). Без шейдерів: контур і кілька ліній щокадру, сцена під ним — готовий шар.
 */

/** Межа, якою стиль поглинає екран. [t] 0..1; координати — пікселі екрана, [o] — середина плитки, [r0] — її пів ширини. */
internal abstract class Edge(val w: Float, val h: Float, val o: Offset, val r0: Float, val c: ChatColors, val dp: Float) {
    /** Найдальший кут від плитки: стільки треба пройти. */
    val far = hypot(max(o.x, w - o.x), max(o.y, h - o.y))
    protected val path = Path()
    open val ms = 900
    /** Що вже поглинуто. На t = 1 — напевно весь екран. */
    abstract fun area(t: Float): Path
    /** Що видно на самій межі. */
    abstract fun DrawScope.rim(t: Float)
    protected fun reach(t: Float, over: Float = 1.06f) = mix(r0, far * over, t)
    /** Замкнений контур довкола плитки: радіус від кута. */
    protected inline fun ring(p: Path, n: Int, r: (Float) -> Float): Path { p.rewind()
        for (i in 0 until n) { val a = i * 2 * PI.toFloat() / n; val q = r(a); val x = o.x + cos(a) * q; val y = o.y + sin(a) * q; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
        p.close(); return p }
    protected fun out(t: Float, from: Float = .82f) = 1f - soft((t - from) / (1f - from))   // край згасає під кінець
}

/** Папір: зграя птахів розлітається й тягне його за краї, як простирадло. */
private class BirdEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 900
    private class B(val a: Float, val lead: Float, val s: Float, val f: Float, val sway: Float)
    private val rnd = Random(11); private val z = List(15) { i -> B((i + rnd.nextFloat() * .55f) * 2 * PI.toFloat() / 15, .10f + rnd.nextFloat() * .16f, 9f + rnd.nextFloat() * 8f, 17f + rnd.nextFloat() * 8f, rnd.nextFloat() * 6f) }
    private fun near(a: Float, b: Float): Float { val d = abs(a - b) % (2 * PI.toFloat()); return min(d, 2 * PI.toFloat() - d) }
    private fun r(a: Float, t: Float): Float { var k = 0f; for (b in z) { val d = near(a, b.a); if (d < .5f) k = max(k, b.lead * exp(-d * 13f)) }
        return reach(t, 1.12f) * (1f + k * sin(min(1f, t * 2.4f) * PI.toFloat() / 2) - .05f * sin(a * 6f + t * 5f) * (1f - t)) }
    override fun area(t: Float) = ring(path, 220) { r(it, t) }
    private val wing = Path()
    override fun DrawScope.rim(t: Float) {
        val wet = Color(0xFF14110E); drawPath(path, wet.copy(alpha = .18f * out(t)), style = Line(9f * dp)); drawPath(path, wet.copy(alpha = .85f * out(t)), style = Line(2.2f * dp))   // мокрий край туші
        for (b in z) { val a = b.a + .06f * sin(t * 7f + b.sway); val q = r(b.a, t) + (4f + 60f * t * t) * dp; val x = o.x + cos(a) * q; val y = o.y + sin(a) * q; val s = b.s * dp * (1f + .5f * t)
            val f = .75f * sin(t * b.f * 1.4f + b.sway)
            wing.rewind(); wing.moveTo(x - s, y - s * f * .8f); wing.quadraticTo(x - s * .45f, y - s * (.35f + f * .5f), x, y); wing.quadraticTo(x + s * .45f, y - s * (.35f + f * .5f), x + s, y - s * f * .8f)
            val ink = Color(0xFF1A1A1A)
            drawPath(wing, Color.White.copy(alpha = .5f), style = Line(4.4f * dp, cap = StrokeCap.Round)); drawPath(wing, ink, style = Line(2.3f * dp, cap = StrokeCap.Round)); drawCircle(ink, 1.9f * dp, Offset(x, y)) }
    }
}

/** Обрій: коло на воді розходиться від плитки, за ним — ще два. */
private class WaterEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 780
    private val echo = Path()
    // перша мить — уже коло навколо плитки: дотик видно одразу, а далі воно котиться
    private fun r(a: Float, t: Float) = reach(t, 1.08f) + r0 * .75f * soft(t * 12f) * (1f - t) + (5f * sin(a * 5f + t * 9f) + 3f * sin(a * 9f - t * 13f)) * dp * (1f - t * .5f)
    override fun area(t: Float) = ring(path, 120) { r(it, t) }
    override fun DrawScope.rim(t: Float) {
        val v = out(t); drawPath(path, Color(0xFFFFCEA8).copy(alpha = .35f * v), style = Line(12f * dp)); drawPath(path, Color(0xFFFFEBD6).copy(alpha = .95f * v), style = Line(2f * dp))
        for (i in 1..3) { val q = t - i * .11f; if (q > 0f) { ring(echo, 90) { r(it, q) }; drawPath(echo, Color(0xFFFFD9BE).copy(alpha = .5f * v / i), style = Line((3.4f - i * .7f) * dp)) } }
    }
}

/** Аврора вночі: завіса сяйва розгортається в боки, складки падають угору й униз. */
private class CurtainEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 820
    private val n = 60; private val up = FloatArray(n + 1); private val low = FloatArray(n + 1); private val xs = FloatArray(n + 1); private val lineUp = Path(); private val lineLow = Path()
    private val hh = 70f * dp; private val clear = Color(0xFF45E3C2)
    private val glowLow = Brush.verticalGradient(listOf(clear.copy(alpha = 0f), clear, c.accent.copy(alpha = 0f)), 0f, hh * 1.5f); private val glowUp = Brush.verticalGradient(listOf(c.accent.copy(alpha = 0f), c.accent, clear.copy(alpha = 0f)), 0f, hh * 1.5f)
    override fun area(t: Float): Path {
        val s = soft(t / .55f); val v = soft((t - .06f) / .94f); val l = mix(o.x - r0, -8f, s); val r = mix(o.x + r0, w + 8f, s)
        for (i in 0..n) { val x = mix(l, r, i / n.toFloat()); val u = x / w; xs[i] = x
            val late = .5f + .5f * sin(u * 11f + 1.3f * sin(u * 5f)); val k = soft(((v - .22f * late) / .78f)); val fold = (sin(u * 31f + t * 9f) + .6f * sin(u * 17f - t * 6f)) * 13f * dp * (1f - k)
            up[i] = mix(o.y - r0 * 1.2f, -30f * dp, k) + fold; low[i] = mix(o.y + r0 * 1.2f, h + 30f * dp, k) - fold * .8f }
        lineUp.rewind(); lineLow.rewind(); path.rewind()
        for (i in 0..n) { if (i == 0) { path.moveTo(xs[i], up[i]); lineUp.moveTo(xs[i], up[i]); lineLow.moveTo(xs[i], low[i]) } else { path.lineTo(xs[i], up[i]); lineUp.lineTo(xs[i], up[i]); lineLow.lineTo(xs[i], low[i]) } }
        for (i in n downTo 0) path.lineTo(xs[i], low[i]); path.close(); return path
    }
    override fun DrawScope.rim(t: Float) { val v = out(t, .9f); val teal = Color(0xFF45E3C2)
        val ww = (xs[n] - xs[0]) / n + 1f
        for (i in 0..n) { val a = (v * (.35f + .3f * sin(i * 1.7f + t * 8f))).coerceIn(0f, 1f); val x = xs[i] - ww / 2
            translate(x, low[i] - hh) { drawRect(glowLow, Offset.Zero, Size(ww, hh * 1.5f), alpha = a) }; translate(x, up[i] - hh * .5f) { drawRect(glowUp, Offset.Zero, Size(ww, hh * 1.5f), alpha = a) } }
        drawPath(lineLow, teal.copy(alpha = v), style = Line(2f * dp)); drawPath(lineUp, lerp(c.accent, Color.White, .35f).copy(alpha = v), style = Line(2f * dp)) }
}

/** Аврора вдень: туман розходиться клубами. */
private class FogEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 800
    private val puffs = Random(4).let { r -> List(26) { floatArrayOf(it * 2 * PI.toFloat() / 26 + r.nextFloat() * .12f, .8f + r.nextFloat() * .7f, r.nextFloat() * 6f) } }
    // спершу стелиться вшир, тоді підіймається: туман, а не хмара вибуху
    private fun r(a: Float, t: Float): Float { val flat = .5f + .5f * soft(t * 1.15f); val sn = sin(a); val cs = cos(a); return reach(t, 1.16f) * (1f + .06f * abs(sin(a * 6.5f + t * 2f)) - .04f * sin(a * 3f - t * 3f)) / kotlin.math.sqrt(cs * cs + sn * sn / (flat * flat)) }
    override fun area(t: Float) = ring(path, 160) { r(it, t) }
    override fun DrawScope.rim(t: Float) { val v = out(t, .8f)
        for (p in puffs) { val a = p[0] + .1f * sin(t * 4f + p[2]); val q = r(a, t); halo(o.x + cos(a) * q, o.y + sin(a) * q, (26f + 95f * t) * dp * p[1], Color(0xFFFFFAF6), .95f * v) } }
}

/** Бурбон: із плитки ллється бурштин, стікає вниз і підіймається, хлюпаючи. */
private class PourEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 950
    private val top = Path(); private val bubbles = Random(8).let { r -> List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), 1.4f + r.nextFloat() * 3f) } }
    private var lvl = 0f; private val s = Path(); private val l = Path()
    override fun area(t: Float): Path {
        val fall = soft(t / .22f); val rise = ((t - .16f) / .84f).coerceIn(0f, 1f).let { it * it * (2.2f - 1.2f * it) }; lvl = mix(h + 24f * dp, -34f * dp, rise)
        val slosh = 16f * dp * (1f - rise) + 5f * dp; val n = 40; top.rewind()
        path.rewind(); path.addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(o.x - r0, o.y - r0 * 1.2f, o.x + r0, o.y + r0 * 1.2f), 16f * dp, 16f * dp))
        s.rewind(); l.rewind(); val foot = mix(o.y + r0, h + 4f, fall); val thin = r0 * mix(.62f, .34f, fall)   // струмінь
        s.moveTo(o.x - r0 * .8f, o.y + r0 * .9f); s.quadraticTo(o.x - thin, o.y + r0 * 1.3f, o.x - thin * .8f, foot); s.lineTo(o.x + thin * .8f, foot); s.quadraticTo(o.x + thin, o.y + r0 * 1.3f, o.x + r0 * .8f, o.y + r0 * .9f); s.close()
        for (i in 0..n) { val x = w * i / n; val y = lvl + slosh * (sin(x / w * 6.6f + t * 15f) + .45f * sin(x / w * 14f - t * 21f)) - 26f * dp * exp(-sq((x - o.x) / (46f * dp))) * (1f - rise); if (i == 0) { l.moveTo(x, y); top.moveTo(x, y) } else { l.lineTo(x, y); top.lineTo(x, y) } }
        l.lineTo(w, h + 40f * dp); l.lineTo(0f, h + 40f * dp); l.close()
        path.op(path, s, androidx.compose.ui.graphics.PathOperation.Union); path.op(path, l, androidx.compose.ui.graphics.PathOperation.Union)
        return path
    }
    override fun DrawScope.rim(t: Float) { val v = out(t, .9f); val gold = Color(0xFFFFC766)
        drawPath(path, Color(0xFFB8741E).copy(alpha = .28f * (1f - soft((t - .55f) / .45f))))   // поки ллється — видно, що це напій
        drawPath(top, Color(0xFFE0A34A).copy(alpha = .4f * v), style = Line(11f * dp)); drawPath(top, gold.copy(alpha = v), style = Line(2.4f * dp))
        for (b in bubbles) { val y = lvl + (h - lvl) * ((b[1] - t * 1.1f + 2f) % 1f); if (y < h) drawCircle(gold.copy(alpha = .55f * v), b[2] * dp, Offset(w * b[0] + 5f * dp * sin(t * 14f + b[1] * 9f), y), style = Line(1f * dp)) } }
}

/** Залізо: жар пропікає екран наскрізь, із краю летять іскри. */
private class BurnEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 800
    private val n = 260; private val rag = Random(21).let { r -> FloatArray(n) { r.nextFloat() } }; private val sp = Random(5).let { r -> List(70) { floatArrayOf(r.nextFloat() * 6.283f, r.nextFloat() * .85f, .5f + r.nextFloat(), r.nextFloat() - .5f) } }
    private fun r(a: Float, t: Float): Float { val i = (a / 6.2832f * n).toInt().coerceIn(0, n - 1); return reach(t, 1.2f) * (1f + .07f * sin(a * 4f + 1f) + .05f * sin(a * 11f + 2f) + .045f * (rag[i] - .5f)) }
    override fun area(t: Float) = ring(path, n) { r(it, t) }
    override fun DrawScope.rim(t: Float) { val v = out(t)
        drawPath(path, Color(0xFFFF4A00).copy(alpha = .22f * v), style = Line(34f * dp)); drawPath(path, Color(0xFFFF6A1A).copy(alpha = .55f * v), style = Line(13f * dp)); drawPath(path, Color(0xFFFFC14A).copy(alpha = v), style = Line(5f * dp)); drawPath(path, Color(0xFFFFF6DC).copy(alpha = v), style = Line(1.8f * dp))
        for (s in sp) { val q = (t - s[1]) / .22f; if (q <= 0f || q >= 1f) continue; val r = r(s[0], s[1]) + 130f * dp * s[2] * q; val x = o.x + cos(s[0] + s[3] * q * .3f) * r; val y = o.y + sin(s[0] + s[3] * q * .3f) * r + 90f * dp * q * q; val k = 1f - q
            drawLine(lerp(Color(0xFFD0350A), Color(0xFFFFF0C0), k).copy(alpha = k), Offset(x, y), Offset(x - cos(s[0]) * 11f * dp * k, y - sin(s[0]) * 11f * dp * k - 6f * dp * q), 2f * dp, StrokeCap.Round) } }
}

/** Тактичний: місцевість розгортається горизонталями, попереду біжать іще не заповнені. */
private class ReliefEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 760
    private val line = Path()
    private fun r(a: Float, k: Float) = k * (1f + .13f * sin(a * 2f + .7f) + .08f * sin(a * 3f + 2.1f) + .04f * sin(a * 7f + k / far * 4f))
    override fun area(t: Float) = ring(path, 140) { r(it, reach(t, 1.36f)) }
    override fun DrawScope.rim(t: Float) { val v = out(t, .85f); val olive = Color(0xFFB9C77A); val k = reach(t, 1.36f)
        drawPath(path, olive.copy(alpha = v), style = Line(2.6f * dp))
        for (i in 1..5) { ring(line, 100) { r(it, k + i * 24f * dp * (.5f + t)) }; drawPath(line, olive.copy(alpha = .75f * v * (1f - i / 6f)), style = Line((if (i % 5 == 0) 2f else 1.1f) * dp)) }
        val m = 13f * dp; val q = Color(0xFFFFA23C).copy(alpha = v); drawCircle(q, m, o, style = Line(1.6f * dp)); for (a in 0..3) { val x = cos(a * PI.toFloat() / 2); val y = sin(a * PI.toFloat() / 2); drawLine(q, o + Offset(x, y) * (m * .6f), o + Offset(x, y) * (m * 1.6f), 1.6f * dp) } }
}

/** Нічна варта: промінь обходить екран по колу, і тема лишається там, де він посвітив. */
private class BeamEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 900
    private val disk = Path().apply { addOval(Rect(o, r0)) }; private val from = if (o.x < w / 2) -1.9f else -1.25f; private val dir = if (o.x < w / 2) 1f else -1f; private var at = from
    override fun area(t: Float): Path { val s = (t / .97f).coerceAtMost(1f) * 2 * PI.toFloat(); at = from + dir * s; val R = far * 1.5f; path.rewind()
        if (s >= 6.28f) { path.addRect(Rect(0f, 0f, w, h)); return path }
        val n = (s / .06f).toInt() + 1; path.moveTo(o.x, o.y); for (i in 0..n) { val a = from + dir * s * i / n; path.lineTo(o.x + cos(a) * R, o.y + sin(a) * R) }; path.close()
        path.op(path, disk, androidx.compose.ui.graphics.PathOperation.Union); return path }
    private val ray = Path()
    override fun DrawScope.rim(t: Float) { val v = out(t, .9f); val R = far * 1.5f; val red = Color(0xFFFF4A35)
        for (i in 0..6) { val hw = .035f + i * .028f; ray.rewind(); ray.moveTo(o.x, o.y); ray.lineTo(o.x + cos(at - hw) * R, o.y + sin(at - hw) * R); ray.lineTo(o.x + cos(at + hw) * R, o.y + sin(at + hw) * R); ray.close()
            drawPath(ray, Brush.radialGradient(0f to red.copy(alpha = .30f * v), 1f to red.copy(alpha = .05f * v), center = o, radius = far * 1.1f)) }
        halo(o.x, o.y, 44f * dp, Color(0xFFFFB3A0), .95f * v) }
}

/** Неон: екран складається з клітин сітки, хвилею від плитки. */
private class GridEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 740
    private val cell = max(w / 9f, 30f * dp); private val nx = (w / cell).toInt() + 1; private val ny = (h / cell).toInt() + 1
    private val away = FloatArray(nx * ny) { hypot((it % nx + .5f) * cell - o.x, (it / nx + .5f) * cell - o.y) / far }
    private fun k(i: Int, j: Int, t: Float): Float { val d = away[j * nx + i]; return ((t * 1.34f - d * .98f) / .3f).coerceIn(0f, 1f) }
    override fun area(t: Float): Path { path.rewind(); if (t >= .999f) { path.addRect(Rect(0f, 0f, w, h)); return path }
        for (j in 0 until ny) for (i in 0 until nx) { val q = k(i, j, t); if (q <= 0f) continue; val s = cell * soft(q) / 2 + if (q >= 1f) .7f else 0f; val x = (i + .5f) * cell; val y = (j + .5f) * cell; path.addRect(Rect(x - s, y - s, x + s, y + s)) }
        return path }
    override fun DrawScope.rim(t: Float) { val pink = Color(0xFFFF2E9A); val cyan = Color(0xFF00E5FF)
        for (j in 0 until ny) for (i in 0 until nx) { val q = k(i, j, t); if (q <= 0f || q >= 1f) continue; val s = cell * soft(q); val a = sin(q * PI.toFloat()); val p = Offset((i + .5f) * cell - s / 2, (j + .5f) * cell - s / 2 - 12f * dp * a)
            val col = if ((i + j) % 2 == 0) pink else cyan; drawRect(col.copy(alpha = .35f * a), p, Size(s, s)); drawRect(col.copy(alpha = a), p, Size(s, s), style = Line(2f * dp)) } }
}

/** Проста: м'яка крапля, що розтікається й пружно хитається. */
private class DropEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 640
    private fun r(a: Float, t: Float): Float { val k = exp(-t * 2.6f); return reach(t, 1.12f) * (1f + .16f * k * sin(t * 19f) * cos(2 * a) + .07f * k * cos(3 * a + t * 9f)) }
    override fun area(t: Float) = ring(path, 120) { r(it, t) }
    override fun DrawScope.rim(t: Float) { val v = out(t); drawPath(path, c.accent.copy(alpha = .28f * v), style = Line(9f * dp)); drawPath(path, lerp(c.accent, Color.White, .3f).copy(alpha = v), style = Line(2.6f * dp)) }
}

/** Чорна: струна бринить, розходиться надвоє — і між половинами чорнота з іскорками. */
private class StringEdge(w: Float, h: Float, o: Offset, r0: Float, c: ChatColors, dp: Float) : Edge(w, h, o, r0, c, dp) {
    override val ms = 760
    private val n = 70; private val hums = FloatArray(n + 1); private val l = Path(); private val r = Path(); private val lit = Random(6).let { q -> List(18) { floatArrayOf(q.nextFloat(), q.nextFloat(), 1f + q.nextFloat() * 1.8f, q.nextFloat()) } }; private var gap = 0f
    override fun area(t: Float): Path { val s = soft(t / .25f); val e = ((t - .2f) / .8f).coerceIn(0f, 1f).let { it * it * (2.4f - 1.4f * it) }; gap = 1.5f * dp + e * max(o.x, w - o.x) * 1.12f; val y0 = mix(o.y - r0, -4f, s); val y1 = mix(o.y + r0, h + 4f, s)
        path.rewind(); l.rewind(); r.rewind()
        for (i in 0..n) { val v = i / n.toFloat(); val y = mix(y0, y1, v); val hum = (sin(v * PI.toFloat()) * sin(t * 34f) + .5f * sin(v * 3 * PI.toFloat()) * sin(t * 57f)) * 24f * dp * exp(-t * 2f); val a = o.x - gap + hum; val b = o.x + gap + hum; hums[i] = hum
            if (i == 0) { path.moveTo(a, y); l.moveTo(a, y); r.moveTo(b, y) } else { path.lineTo(a, y); l.lineTo(a, y); r.lineTo(b, y) } }
        for (i in n downTo 0) path.lineTo(o.x + gap + hums[i], mix(y0, y1, i / n.toFloat()))
        path.close(); return path }
    override fun DrawScope.rim(t: Float) { val v = out(t, .85f); val lilac = Color(0xFFA896FF)
        for (p in listOf(l, r)) { drawPath(p, lilac.copy(alpha = .25f * v), style = Line(11f * dp)); drawPath(p, lerp(lilac, Color.White, .4f).copy(alpha = v), style = Line(2f * dp)) }
        for (q in lit) { val x = o.x + (q[0] * 2 - 1) * gap * .96f; val a = v * soft(t * 3f - q[3]) * (.4f + .6f * abs(sin(t * 9f + q[3] * 8f))); halo(x, h * q[1], q[2] * 4f * dp, lilac, a); drawCircle(Color.White.copy(alpha = a.coerceIn(0f, 1f)), q[2] * .6f * dp, Offset(x, h * q[1])) } }
}

internal fun edgeOf(c: ChatColors, w: Float, h: Float, o: Offset, r0: Float, dp: Float): Edge = when (c.scene) {
    Scene.LIGHTS -> CurtainEdge(w, h, o, r0, c, dp); Scene.DAWN -> FogEdge(w, h, o, r0, c, dp); Scene.BAR -> PourEdge(w, h, o, r0, c, dp); Scene.MILL -> BurnEdge(w, h, o, r0, c, dp)
    Scene.MAP -> ReliefEdge(w, h, o, r0, c, dp); Scene.WATCH -> BeamEdge(w, h, o, r0, c, dp); Scene.SYNTH -> GridEdge(w, h, o, r0, c, dp); Scene.INK -> BirdEdge(w, h, o, r0, c, dp)
    Scene.LAKE -> WaterEdge(w, h, o, r0, c, dp); Scene.NONE -> if (c.bg == Color.Black) StringEdge(w, h, o, r0, c, dp) else DropEdge(w, h, o, r0, c, dp)
}

/** Що зараз розкривається: стиль, звідки (плитка в координатах вікна) і чи це гра. */
internal class Opening(val skin: Skins.Skin, val c: ChatColors, val from: Rect, val play: Boolean)

private val Swallow = CubicBezierEasing(.45f, .02f, .35f, 1f)

/** Накладка поверх екрана «Теми й кольори». Зміна стилю стається під нею, коли екран уже поглинуто, — людина не бачить, як перемальовується все решта. */
@Composable
internal fun BloomLayer(op: Opening, done: () -> Unit) {
    val c = op.c
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val stage = rememberStage(c, quiet = !op.play)
    val grow = remember(op) { Animatable(0f) }; val fade = remember(op) { Animatable(0f) }
    var whole by remember(op) { mutableStateOf(false) }
    var leaving by remember(op) { mutableStateOf(false) }
    var hinted by remember(op) { mutableStateOf(true) }
    var origin by remember { mutableStateOf(Offset.Zero) }   // екран «Теми» починається не з кутка вікна, коли згори смуга розмови чи збоку системні кнопки
    val was = remember(op) { Skins.current.value.id }
    /** Один раз і лише поки людина не вибрала вже чогось іншого. */
    fun commit() { if (!op.play && Skins.current.value.id == was && was != op.skin.id) Skins.set(op.skin.id) }
    // екран закрили чи повернули посеред показу — вибране однаково має стати
    DisposableEffect(op) { onDispose { commit() } }
    fun leave() { if (leaving) return; leaving = true; scope.launch { fade.animateTo(0f, tween(220)); done() } }
    LaunchedEffect(op, leaving) {
        if (leaving) return@LaunchedEffect
        launch { fade.animateTo(1f, tween(90)) }
        val ms = edgeOf(c, 100f, 200f, Offset(50f, 100f), 10f, 1f).ms
        if (!op.play) launch { delay(ms * 45L / 100); for (m in strokes(c)) stage.play(m) }   // по черзі: рука одна
        grow.animateTo(1f, tween(ms, easing = Swallow)); whole = true; Haptic.confirm(view)
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }   // екран уже закрито цілком — тепер перемальовування решти не видно
        if (op.play) { delay(5000); hinted = false; return@LaunchedEffect }
        commit(); delay(700); leave()
    }
    BackHandler { leave() }
    Box(Modifier.fillMaxSize().testTag("bloom").semantics { paneTitle = op.skin.name }.onGloballyPositioned { origin = it.positionInRoot() }.graphicsLayer { alpha = fade.value }
        .drawWithCache { val e = edgeOf(c, size.width, size.height, op.from.center - origin, op.from.width / 2, density)
            onDrawWithContent { val t = grow.value; if (whole) drawContent() else { val p = e.area(t); clipPath(p) { this@onDrawWithContent.drawContent() }; with(e) { rim(t) } } } }
        .then(if (op.play) Modifier.touches(stage) else Modifier.pointerInput(op) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); e.changes.forEach { it.consume() }; if (whole) leave() } } })) {   // не чекаємо того, хто поспішає
        Spacer(Modifier.matchParentSize().graphicsLayer().background(c.bg).then(remember(c, stage) { Modifier.scene(c, stage = stage, full = true) }))
        if (op.play) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { alpha = ((grow.value - .8f) * 5f).coerceIn(0f, 1f) }.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.animation.AnimatedVisibility(hinted, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(tween(700))) {
                Text(Lives.hint(c), color = c.text, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.clip(Rd.m).background(c.bg.copy(alpha = .72f)).padding(horizontal = 14.dp, vertical = 9.dp))
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {   // великий шрифт — кнопки одна під одною
                PlayButton(L("Готово"), c, false) { leave() }
                if (Skins.current.value.id != op.skin.id) PlayButton(L("Увімкнути цю тему"), c, true) { Haptic.confirm(view); Skins.set(op.skin.id); leave() }
            }
        }
    }
}

@Composable
private fun PlayButton(t: String, c: ChatColors, main: Boolean, go: () -> Unit) {
    Text(t, color = if (main) c.onAccent else c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center,
        modifier = Modifier.clip(CircleShape).background(if (main) c.accent else c.bg.copy(alpha = .8f)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = go).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 14.dp))
}
