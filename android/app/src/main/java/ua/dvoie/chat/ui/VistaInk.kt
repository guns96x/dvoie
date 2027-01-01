package ua.dvoie.chat.ui

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// ================= Папір: сувій тушшю =================

/** Гори в тумані, що пливе між ними, червоне сонце, двоє в човні під парасолькою, гілка сливи — і пелюстки за вітром по всьому екрану. */
internal class InkVista(c: ChatColors) : Vista(c) {
    private val ink = Color(0xFF17181A); private val red = Color(0xFFC4452F); private val r = Random(77)
    private lateinit var peaks: List<Sheet>; private lateinit var bank: Sheet; private lateinit var twig: Sheet
    private class Peak(val x: Float, val h: Float, val w: Float)
    /** Стрімкі круглі гори, як на старих сувоях: кожна — крутий дзвін, край ледь тремтить, як від пензля. */
    private fun karst(base: Float, seed: Int, rough: Float, list: List<Peak>) = Path().apply {
        val q = Random(seed); moveTo(-EDGE, base); var x = -EDGE; var n = 0f; var m = 0f
        while (x <= 400f + EDGE) { n = n * .86f + (q.nextFloat() - .5f) * rough; m = m * .55f + (q.nextFloat() - .5f) * rough * .7f
            val h = list.maxOf { k -> val d = abs(x - k.x) / k.w; if (d > 2f) 0f else k.h * exp(-d * d * sqrt(d)) }; lineTo(x, base - max(0f, h + (n * 2.2f + m) * min(1f, h / 30f))); x += 1.9f }
        lineTo(400f + EDGE, base); close()
    }
    private class Fog(val x: Float, val y: Float, val w: Float, val h: Float, val v: Float, val a: Float)
    private val fogs = List(4) { lay -> List(4) { i -> Fog(i * 170f + r.nextFloat() * 90f, (r.nextFloat() - .5f) * 34f, 150f + r.nextFloat() * 130f, 22f + r.nextFloat() * 24f, (6f + r.nextFloat() * 6f) * (1f + lay * .28f), .62f + r.nextFloat() * .33f) } }
    private val leaves = List(30) { floatArrayOf(r.nextFloat(), r.nextFloat(), 2.5f + r.nextFloat() * 2.3f, r.nextFloat() * 6.28f, .6f + r.nextFloat() * .9f) }
    private val petal = Path().apply { moveTo(0f, -1f); cubicTo(.95f, -.75f, .8f, .55f, .12f, 1f); lineTo(0f, .78f); lineTo(-.12f, 1f); cubicTo(-.8f, .55f, -.95f, -.75f, 0f, -1f) }
    private val base = floatArrayOf(.47f, .565f, .665f, .765f)

    override fun CacheDrawScope.build() {
        fun wash(y: Float, tall: Float, a: Float, p: Path): Sheet = sheet(y - tall, y) { drawPath(p, Brush.verticalGradient(0f to ink.copy(alpha = a), .45f to ink.copy(alpha = a * .62f), 1f to ink.copy(alpha = 0f), startY = y - tall * .92f, endY = y)) }
        val y = base.map { it * H }
        peaks = listOf(
            wash(y[0], 190f, .17f, karst(y[0], 1, 1.1f, listOf(Peak(8f, 96f, 30f), Peak(62f, 138f, 24f), Peak(104f, 88f, 26f), Peak(168f, 118f, 22f), Peak(212f, 70f, 34f), Peak(286f, 150f, 26f), Peak(330f, 108f, 24f), Peak(392f, 172f, 34f)))),
            wash(y[1], 226f, .27f, karst(y[1], 2, 1.4f, listOf(Peak(-6f, 176f, 36f), Peak(48f, 112f, 26f), Peak(120f, 62f, 34f), Peak(196f, 44f, 30f), Peak(258f, 84f, 28f), Peak(318f, 136f, 25f), Peak(372f, 206f, 31f), Peak(420f, 150f, 30f)))),
            wash(y[2], 190f, .42f, karst(y[2], 3, 1.7f, listOf(Peak(-14f, 158f, 44f), Peak(44f, 86f, 25f), Peak(92f, 40f, 30f), Peak(312f, 34f, 32f), Peak(362f, 98f, 27f), Peak(416f, 166f, 36f)))),
        )
        bank = sheet(y[3] - 74f, y[3] + 24f, right = 190f) {   // близький берег: камінь, сосни й очерет
            val q = Random(9); val b = y[3] + 16f
            val rock = Path().apply { moveTo(-EDGE, b - 40f); cubicTo(18f, b - 52f, 40f, b - 30f, 66f, b - 22f); cubicTo(92f, b - 14f, 106f, b - 4f, 132f, b + 2f); lineTo(-EDGE, b + 2f); close() }
            drawPath(rock, Brush.verticalGradient(0f to ink.copy(alpha = .74f), .55f to ink.copy(alpha = .46f), 1f to ink.copy(alpha = 0f), startY = b - 48f, endY = b + 2f))
            for ((x, t) in listOf(6f to 58f, 24f to 44f, 41f to 50f)) pine(x, b - 38f + x * .28f, t, q)
            for (i in 0 until 15) { val x = 78f + i * 4.2f; val t = 13f + q.nextFloat() * 15f; val d = (q.nextFloat() - .3f) * 8f; drawPath(Path().apply { moveTo(x, b + 1f); quadraticTo(x + d * .2f, b - t * .6f, x + d, b - t) }, ink, alpha = .5f, style = Stroke(.9f, cap = StrokeCap.Round)) }
        }
        twig = sheet(70f, 330f, 170f, 440f) { plum() }
    }
    /** Сосна пензлем: зігнутий стовбур і пласкі шапки хвої. */
    private fun DrawScope.pine(x: Float, y: Float, t: Float, q: Random) {
        val bend = (q.nextFloat() - .35f) * 12f; drawPath(Path().apply { moveTo(x, y + 6f); cubicTo(x + 2f, y - t * .3f, x + bend - 4f, y - t * .6f, x + bend, y - t) }, ink, alpha = .82f, style = Stroke(1.7f, cap = StrokeCap.Round))
        for (i in 0..5) { val f = i / 5f; val w = (17f - 9.5f * f) * (t / 52f) * (.8f + q.nextFloat() * .4f); val at = Offset(x + bend * f + (if (i % 2 == 0) -1 else 1) * w * .42f, y - t * (.42f + .6f * f))
            drawPath(Path().apply { moveTo(at.x - w, at.y + 1.6f); quadraticTo(at.x - w * .5f, at.y - w * .42f, at.x, at.y - w * .30f); quadraticTo(at.x + w * .6f, at.y - w * .36f, at.x + w, at.y + 1.4f); quadraticTo(at.x, at.y + w * .16f, at.x - w, at.y + 1.6f); close() }, ink, alpha = .66f) }
    }
    /** Гілка сливи з правого краю: кілька довгих пагонів, на них квіт і пуп'янки. */
    private class Bloom(val at: Offset, val s: Float, val bud: Boolean)
    private fun DrawScope.plum() {
        val q = Random(21); val blooms = ArrayList<Bloom>()
        fun limb(a: Offset, deg: Float, turn: Float, len: Float, w: Float, d: Int) {
            var at = a; var g = deg; val n = (len / 5f).toInt().coerceAtLeast(3); var since = 0
            for (i in 0 until n) { val f = g * PI.toFloat() / 180f; val q0 = i / n.toFloat(); val to = at + Offset(cos(f), sin(f)) * (len / n); drawLine(ink, at, to, max(.55f, w * (1 - q0 * .82f)), StrokeCap.Round, alpha = .80f); at = to; g += turn / n + (q.nextFloat() - .5f) * 15f; since++
                if (d > 0 && q0 > .16f && since > 3 && q.nextFloat() < .42f) { since = 0; val up = if (q.nextFloat() < .6f) 1 else -1; limb(at, g + up * (28f + q.nextFloat() * 22f), -up * (18f + q.nextFloat() * 26f), len * (1 - q0) * (.42f + q.nextFloat() * .30f), w * (1 - q0) * .6f, d - 1) }
                else if (q0 > .34f && q.nextFloat() < (if (d == 0) .30f else .16f)) blooms += Bloom(at + Offset((q.nextFloat() - .5f) * 4f, (q.nextFloat() - .5f) * 4f), 2.3f + q.nextFloat() * 1.5f, q.nextFloat() < .36f) }
            blooms += Bloom(at, 1.8f + q.nextFloat(), true)
        }
        limb(Offset(425f, 126f), 164f, -34f, 214f, 4.6f, 2); limb(Offset(425f, 160f), 142f, 40f, 132f, 3f, 1)
        for ((i, b) in blooms.withIndex()) { val tone = lerp(red, Color.White, .12f + q.nextFloat() * .34f)
            if (b.bud) { drawCircle(tone, b.s * .72f, b.at); continue }
            for (k in 0 until 5) { val f = (k * 72f + i * 29f) * PI.toFloat() / 180f; drawCircle(tone, b.s * .92f, b.at + Offset(cos(f), sin(f)) * b.s, alpha = .82f) }
            for (k in 0 until 5) { val f = (k * 72f + 36f + i * 29f) * PI.toFloat() / 180f; drawLine(Color(0xFF7A1F14), b.at, b.at + Offset(cos(f), sin(f)) * b.s * .95f, .35f, alpha = .7f) }; drawCircle(Color(0xFF7A1F14), b.s * .26f, b.at) }
    }

    private var painted = -1; private var paper = Color.White; private lateinit var sheetPaint: Brush; private lateinit var puff: Brush
    private val soot = Brush.radialGradient(0f to ink, .5f to ink.copy(alpha = .55f), 1f to ink.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val wind = 1f + k.gust * 1.8f; val p = VistaDay.hour(t)
        if (painted < 0 || ++painted > 9) { painted = 0
            // папір теплішає надвечір і холоднішає вночі — ледь-ледь: літери мають читатися завжди
            val warm = keyed(p, floatArrayOf(.02f, 1f, .30f, 0f, .66f, 0f, .78f, .8f, .90f, .25f)); val cool = keyed(p, floatArrayOf(.10f, 0f, .38f, 1f, .60f, 1f, .74f, 0f))
            paper = lerp(lerp(c.bg, Color(0xFFF6DEC6), .55f * warm), Color(0xFFD9DEE8), .60f * cool); sheetPaint = Brush.verticalGradient(0f to lerp(paper, Color.White, .35f), .5f to paper, 1f to lerp(paper, ink, .05f), endY = size.height)
            puff = Brush.radialGradient(0f to paper, .45f to paper.copy(alpha = .72f), 1f to paper.copy(alpha = 0f), center = Offset.Zero, radius = 1f) }
        drawRect(sheetPaint)
        // сонце сходить і сідає за горами; туман тече просто перед ним
        val up = keyed(p, floatArrayOf(0f, 150f, .16f, 60f, .28f, -60f, .68f, -60f, .80f, 110f, .92f, 250f)); val at = Offset((248f + side * 3f) * u, (base[0] * H - up + pan * 4f) * u); val beat = 1f + .035f * sin(t * .8f)
        if (up > -46f) { drawCircle(Brush.radialGradient(0f to red.copy(alpha = .34f), .38f to red.copy(alpha = .13f), 1f to red.copy(alpha = 0f), center = at, radius = 128f * beat * u), 128f * beat * u, at); drawCircle(Brush.verticalGradient(0f to lerp(red, Color.White, .10f), 1f to lerp(red, paper, .42f), startY = at.y - 40f * u, endY = at.y + 40f * u), 40f * u, at, alpha = .86f) }
        val moon = keyed(p, floatArrayOf(.26f, -40f, .38f, 190f, .56f, 240f, .70f, -40f)); if (moon > -32f) { val m = Offset((140f + side * 3f) * u, (base[0] * H - moon) * u); drawCircle(Color.White, 27f * u, m, alpha = .9f); drawCircle(ink, 27f * u, m, alpha = .30f, style = Stroke(1.1f * u)); drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = .55f), 1f to Color.White.copy(alpha = 0f), center = m, radius = 92f * beat * u), 92f * beat * u, m) }
        clouds(t, u, side, pan)
        put(peaks[0], side * 4f, pan * 4f); mist(0, t, u, side, pan, wind)
        for (f in flocks) f.draw(this, t, u, H, pan, ink, .72f, 1.25f)
        put(peaks[1], side * 7f, pan * 7f); mist(1, t, u, side, pan, wind)
        put(peaks[2], side * 11f, pan * 11f); mist(2, t, u, side, pan, wind)
        water(t, u, side, pan); mist(3, t, u, side, pan, wind)
        put(bank, side * 16f, pan * 16f)
        withTransform({ rotate((sin(t * .9f) * 1.1f + sin(t * 2.3f) * .45f) * wind, Offset(424f * u, 150f * u)) }) { put(twig, side * 20f, pan * 20f) }
        fall(k.windy(.4f), u)
    }
    private fun DrawScope.mist(n: Int, t: Float, u: Float, side: Float, pan: Float, wind: Float) { val y0 = base[n] * H - 4f
        for (f in fogs[n]) { val x = fract((f.x + t * f.v) / 720f) * 720f - 160f + side * (5f + n * 3f); val y = y0 + f.y + sin(t * .35f + f.x) * 5f + pan * (5f + n * 3.5f); withTransform({ translate(x * u, y * u); scale(f.w * u, f.h * u, Offset.Zero) }) { drawCircle(puff, 1f, Offset.Zero, alpha = f.a) } } }
    /** Легкі хмари розведеною тушшю: довгі, ледь помітні, пливуть поволі. */
    private val wisps = List(5) { i -> Fog(i * 150f + r.nextFloat() * 60f, .13f + r.nextFloat() * .20f, 120f + r.nextFloat() * 100f, 17f + r.nextFloat() * 15f, 4f + r.nextFloat() * 5f, .045f + r.nextFloat() * .035f) }
    private fun DrawScope.clouds(t: Float, u: Float, side: Float, pan: Float) { for (f in wisps) { val x = fract((f.x + t * f.v) / 760f) * 760f - 180f + side * 3f; withTransform({ translate(x * u, (f.y * H + pan * 3f) * u); scale(f.w * u, f.h * u, Offset.Zero) }) { drawCircle(soot, 1f, Offset.Zero, alpha = f.a) } } }
    private val flocks = listOf(Flock(2, 17f, 15f, 5f, 10f, .20f, .42f), Flock(33, 21f, 17f, 4f, 7f, .18f, .36f))
    private val lines = List(34) { floatArrayOf(r.nextFloat(), r.nextFloat(), .4f + r.nextFloat(), r.nextFloat() * 6.28f) }
    private val line = Dashes()
    private fun DrawScope.water(t: Float, u: Float, side: Float, pan: Float) { val y0 = base[2] * H + 6f; val deep = H - y0; line.on(this, ink)
        for (l in lines) { val q = fract(l[0] + t * .018f); val z = q.pow(1.5f); val w = (18f + 62f * z) * l[2]; val x = l[1] * 420f - 10f + sin(t * .5f + l[3]) * 10f; val y = y0 + deep * z + pan * (10f + 8f * z); val a = .26f * sin(PI.toFloat() * q) * (.45f + .55f * sin(t * 1.3f + l[3])).coerceAtLeast(0f)
            line.dash(x * u, y * u, w * u, (.6f + .9f * z) * u, a) }
        boat(t, u, side, pan) }
    /** Двоє в човні під червоною парасолькою. */
    private fun DrawScope.boat(t: Float, u: Float, side: Float, pan: Float) {
        val leg = fract(t / 130f + .30f); val x = if (leg < .5f) mix(440f, -40f, soft(leg * 2f)) else mix(-40f, 440f, soft(leg * 2f - 1f)); val y = base[2] * H + 44f + sin(t * 1.2f) * .9f + pan * 13f; val dir = if (leg < .5f) -1f else 1f
        withTransform({ translate((x + side * 13f) * u, y * u); rotate(sin(t * 1.1f) * 1.3f, Offset.Zero); scale(1.55f * u * dir, 1.55f * u, Offset.Zero) }) {
            drawPath(HULL, ink, alpha = .84f); drawPath(FOLK, ink, alpha = .9f); drawLine(ink, Offset(-1.4f, -4f), Offset(.6f, -17.5f), .55f, alpha = .85f)
            drawPath(CANOPY, red, alpha = .92f); drawPath(CANOPY, ink, alpha = .35f, style = Stroke(.4f))
            for (i in 0..4) drawLine(ink, Offset(-13f + i * 1.7f + sin(t * 2.4f + i) * 1.4f, 5.4f + i * 2.5f), Offset(13f - i * 1.7f + sin(t * 2.4f + i) * 1.4f, 5.4f + i * 2.5f), .8f, StrokeCap.Round, alpha = .34f - i * .06f)
        }
    }
    /** Пелюстки: летять згори за вітром, гойдаються й крутяться. */
    private fun DrawScope.fall(t: Float, u: Float) { for (l in leaves) { val y = fract(l[1] + t * .023f * l[4]) * (H + 60f) - 30f; val x = fract(l[0] - t * .014f * l[4]) * 460f - 30f + sin(t * 1.1f * l[4] + l[3]) * 16f; val spin = t * 46f * l[4] + l[3] * 57f; val flip = .35f + .65f * abs(sin(t * 1.4f * l[4] + l[3]))
        withTransform({ translate(x * u, y * u); rotate(spin, Offset.Zero); scale(l[2] * u * flip, l[2] * u * 1.25f, Offset.Zero) }) { drawPath(petal, lerp(red, Color.White, .22f), alpha = .74f) } } }
    private companion object {
        val HULL = Path().apply { moveTo(-15f, -3.4f); cubicTo(-9f, .4f, 9f, .4f, 15.5f, -4.4f); cubicTo(12f, 2.6f, 8f, 3.6f, 4f, 3.7f); lineTo(-5f, 3.7f); cubicTo(-9f, 3.5f, -12.5f, 1.4f, -15f, -3.4f); close() }
        val FOLK = Path().apply { moveTo(-6f, -.4f); cubicTo(-6f, -5f, -5.2f, -7.2f, -3.6f, -7.6f); cubicTo(-2f, -7.2f, -1.2f, -4.6f, -.8f, -.2f); close(); addOval(Rect(Offset(-3.6f, -9.6f), 1.9f)); moveTo(-.6f, -.2f); cubicTo(-.4f, -5.6f, .4f, -8f, 2.2f, -8.4f); cubicTo(4f, -8f, 5f, -4.8f, 5.2f, -.4f); close(); addOval(Rect(Offset(1.9f, -10.6f), 2.05f)) }
        val CANOPY = Path().apply { moveTo(-10.5f, -13.6f); cubicTo(-8f, -20.4f, 8.4f, -21.6f, 11.6f, -14.8f); quadraticTo(8.6f, -15.8f, 6.2f, -14.2f); quadraticTo(3.4f, -15.6f, .6f, -14f); quadraticTo(-2.2f, -15.2f, -5f, -13.4f); quadraticTo(-7.8f, -14.8f, -10.5f, -13.6f); close() }
    }
}
