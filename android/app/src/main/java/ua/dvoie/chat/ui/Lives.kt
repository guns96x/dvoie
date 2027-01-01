package ua.dvoie.chat.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import ua.dvoie.chat.L
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

/** Живі деталі стилів, по дві на кожен. Де дві в одній сцені, місце дотику вирішує, котра відгукнеться (порядок важливий). */
internal object Lives {
    fun of(c: ChatColors): List<(Space) -> Life> = when (c.scene) {
        Scene.LIGHTS -> listOf(::Constellation, ::Curtain)
        Scene.DAWN -> listOf(::SunHand, ::FogHand)
        Scene.BAR -> listOf(::Ice, ::LampChain)
        Scene.MILL -> listOf(::HotSteel, ::Sparks)
        Scene.MAP -> listOf(::MapTouch)
        Scene.WATCH -> listOf(::Signals, ::Beam)
        Scene.SYNTH -> listOf(::GridWave, ::City)
        Scene.INK -> listOf(::Birds, ::InkDrop)
        Scene.LAKE -> listOf(::LakeWater)
        Scene.NONE -> if (c.bg == Color.Black) listOf(::InTheDark) else listOf(::ColorDrop, ::SoftSpot)
    }

    /** Підказка в грі з темою ([Bloom]): де торкатися. */
    fun hint(c: ChatColors): String = when (c.scene) {
        Scene.LIGHTS -> L("Проведіть по сяйву — воно потягнеться за пальцем. Почніть із зірки — намалюєте сузір'я")
        Scene.DAWN -> L("Розсуньте туман рукою або потягніть за сонце")
        Scene.BAR -> L("Торкніться склянки або ланцюжка лампи")
        Scene.MILL -> L("Проведіть по заводу — сталь розпечеться. Торкніться неба — посиплються іскри")
        Scene.MAP -> L("Торкніться карти — відстань і азимут. Ведіть пальцем — висота схилу")
        Scene.WATCH -> L("Торкніться темряви — посвітить промінь. Постукайте по вежі — далекий пост відповість")
        Scene.SYNTH -> L("Торкніться сітки — побіжить хвиля. Проведіть над дахами — місто підстрибне")
        Scene.INK -> L("Торкніться гір — злетять птахи. Торкніться паперу — розпливеться туш")
        Scene.LAKE -> L("Торкніться води")
        Scene.NONE -> if (c.bg == Color.Black) L("Відтягніть убік — забринить струна. Затримайте палець — злетяться іскорки") else L("Натисніть — поверхня прогнеться. Потягніть від краю — відірветься крапля")
    }
}

private fun rnd() = Random.nextFloat()

// ================= Аврора · ніч =================

/** Стрічки сяйва: ті самі формули, що в [Scenes] → lights. */
internal class Ribbons(val W: Float, val H: Float, val n: Int = 180) {
    class One(val low: FloatArray, val len: FloatArray, val a: FloatArray) { val y = FloatArray(low.size); val v = FloatArray(low.size) }
    val all = listOf(floatArrayOf(.50f, .085f, 5.2f, .4f, .46f, .50f), floatArrayOf(.62f, .055f, 7.4f, 2.6f, .40f, .62f), floatArrayOf(.40f, .06f, 4.1f, 4.4f, .30f, .28f)).map { r ->
        val o = One(FloatArray(n), FloatArray(n), FloatArray(n))
        for (i in 0 until n) { val x = i / n.toFloat()
            o.low[i] = H * (r[0] + r[1] * sin(x * r[2] + r[3]) + .018f * sin(x * 23f + r[3]))
            val fold = .5f + .5f * sin(x * 31f + 3f * sin(x * 9f + r[3]))
            o.len[i] = H * r[4] * (.55f + .45f * fold); o.a[i] = r[5] * (.45f + .55f * fold) * (min(x, 1f - x) * 7f).coerceIn(.25f, 1f) }
        o
    }
}

/** Завіса за рукою: сяйво тягнеться за пальцем і складками повертається. */
internal class Curtain(s: Space) : Life(s) {
    override val instead = "curtain"
    private val r = Ribbons(W, H); private val n = r.n
    private var fx0 = 0f; private var fy0 = 0f; private var on = false
    private val sheets = r.all.map { o ->
        val teal = Color(0xFF45E3C2); val acc = s.c.accent; val px = IntArray(n * 64)
        // колір у рядка один, міняється лише прозорість: змішувати кольори для кожної з 34 тисяч точок — третина секунди на емуляторі просто під час показу (30.12.2026)
        for (j in 0 until 64) { val v = j / 63f; val t = ((v - .45f) / .41f).coerceIn(0f, 1f); val rgb = lerp(acc, teal, t).toArgb() and 0xFFFFFF
            val f = if (v < .45f) v else if (v < .86f) .45f + .55f * t else 1f - (v - .86f) / .14f
            for (i in 0 until n) px[j * n + i] = ((o.a[i] * f * 255f + .5f).toInt().coerceIn(0, 255) shl 24) or rgb }
        android.graphics.Bitmap.createBitmap(px, n, 64, android.graphics.Bitmap.Config.ARGB_8888)
    }
    private val mesh = FloatArray(n * 4)
    override fun down(x: Float, y: Float) { fx0 = x; fy0 = y; on = true; fx.buzz(6); fx.chord(1.5f, .014f, 196f, 293.66f, 440f) }
    override fun move(x: Float, y: Float) { fx0 = x; fy0 = y }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        var go = on; val h = dt / 2
        repeat(2) { for (o in r.all) { val y = o.y; val v = o.v
            for (i in 0 until n) {
                var a = 900f * (y[max(0, i - 1)] - 2 * y[i] + y[min(n - 1, i + 1)]) - 11f * y[i] - 1.7f * v[i]
                if (on) { val w = exp(-sq(((i + .5f) * W / n - fx0) / 34f)); if (w > .01f) a += w * 95f * ((fy0 - o.low[i]).coerceIn(-95f, 95f) - y[i]) - w * 9f * v[i] }
                v[i] += a * h
            }
            for (i in 0 until n) { y[i] += v[i] * h; if (abs(y[i]) > .35f || abs(v[i]) > 2f) go = true }
        } }
        return go
    }
    override fun DrawScope.draw() = drawIntoCanvas { cv ->
        r.all.forEachIndexed { q, o ->
            for (i in 0 until n) { val x = when (i) { 0 -> 0f; n - 1 -> W; else -> (i + .5f) * W / n }; val l = o.len[i] * (1f + abs(o.y[i]) * .0035f); val b = o.low[i] + o.len[i] * .08f + o.y[i]
                mesh[i * 2] = x; mesh[i * 2 + 1] = b - l * 1.08f; mesh[(n + i) * 2] = x; mesh[(n + i) * 2 + 1] = b }
            cv.nativeCanvas.drawBitmapMesh(sheets[q], n - 1, 1, mesh, 0, null, 0, paint)
        }
    }
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
}

/** Своє сузір'я: від зорі до зорі, відпустили — спалахнуло. Починається лише від зорі. */
internal class Constellation(s: Space) : Life(s) {
    override val over = "curtain"
    private class Star(val x: Float, val y: Float) { var at = 0f }
    private val stars = Random(5).let { r -> List(70) { Star(W * r.nextFloat(), H * r.nextFloat() * .55f) } }
    private val chain = ArrayList<Star>(); private var held = false; private var flash = 0f
    private fun near(x: Float, y: Float, d: Float) = stars.filter { it !in chain }.minByOrNull { hypot(it.x - x, it.y - y) }?.takeIf { hypot(it.x - x, it.y - y) < d }
    override fun wants(x: Float, y: Float): Boolean { if (!held) chain.clear(); return near(x, y, 13f) != null }
    private fun pick(x: Float, y: Float) { val b = near(x, y, 24f) ?: return; val n = chain.size % 12; chain += b; b.at = 0f; fx.buzz(5); fx.tone(LifeFx.PENTA[n] * 2, 1.1f, .03f) }
    override fun down(x: Float, y: Float) { chain.clear(); held = true; flash = 0f; pick(x, y) }
    override fun move(x: Float, y: Float) = pick(x, y)
    override fun up() { held = false; flash = 0f; if (chain.size > 2) { fx.buzz(16); fx.chord(1.4f, .02f, 523.25f, 659.25f, 783.99f) } }
    override fun step(dt: Float): Boolean { for (q in chain) q.at += dt; if (!held && chain.isNotEmpty()) { flash += dt; if (flash > 2.3f) chain.clear() }; return held || chain.isNotEmpty() }
    override fun DrawScope.draw() {
        val k = if (held) 1f else 1f - soft((flash - .7f) / 1.6f); val b = if (held) 0f else exp(-flash * 4f)
        for (i in 1 until chain.size) { val p = chain[i - 1]; val q = chain[i]; val t = soft(q.at / .22f)
            seg(lerp(Color(0xFFCFC4FF), Color.White, b).copy(alpha = k * (.5f + .5f * b)), p.x, p.y, mix(p.x, q.x, t), mix(p.y, q.y, t), 1f + 1.2f * b) }
        for (q in chain) { val r = 2f + 3.5f * exp(-q.at * 5f) + 2.4f * b; halo(q.x, q.y, r * 3.2f, Color(0xFFD8CEFF), k * .55f); disc(q.x, q.y, r * .8f, Color.White.copy(alpha = k)) }
    }
}

// ================= Аврора · день =================

/** Світанок, намальований для будь-якого положення сонця. [e]: 0 — світанок, 1 — день, менше нуля — захід. Координати — одиниці. */
internal class Morning(val W: Float, val H: Float, val U: Float, val base: Color, accent: Color) {
    private val r = Random(9)
    private val far = ridgePath(W, H, r, 1f, listOf(0f to .56f, .17f to .50f, .34f to .63f, .52f to .665f, .7f to .64f, .86f to .52f, 1f to .57f))
    private val mid = ridgePath(W, H, r, 1f, listOf(0f to .63f, .22f to .70f, .44f to .675f, .66f to .74f, .84f to .68f, 1f to .62f))
    private val near = ridgePath(W, H, r, 1f, listOf(0f to .76f, .26f to .81f, .5f to .86f, .74f to .82f, 1f to .73f), .05f)
    private val a0 = lerp(base, accent, .20f); private val b0 = lerp(base, Color(0xFFFFC9D6), .55f); private val t0 = lerp(Color(0xFF9C8BE0), accent, .3f)
    val rest = Offset(W * .60f, H * .57f)
    fun draw(d: DrawScope, x: Float, y: Float, e: Float) = with(d) {
        val day = e.coerceIn(0f, 1f); val dusk = (-e * 2.2f).coerceIn(0f, 1f)
        fun tone(a: Color, b: Long, c: Long) = lerp(lerp(a, Color(b), day), Color(c), dusk)
        val low = tone(Color(0xFFFFE6CF), 0xFFF3F6FF, 0xFFFFB48A)
        drawRect(Brush.verticalGradient(0f to tone(a0, 0xFF8FB6FF, 0xFF6F63B8), .42f to tone(b0, 0xFFC9DEFC, 0xFFE58FAE), .70f to low, 1f to base, endY = H), size = Size(W, H))
        halo(x, y, U * .62f * (1f + .25f * day), tone(Color(0xFFFFF6DE), 0xFFFFFFFF, 0xFFFFC58A), 1f)
        disc(x, y, U * .085f, tone(Color(0xFFFFFCF2), 0xFFFFFFFF, 0xFFFFDFB0))
        val tint = tone(t0, 0xFF7F9FD6, 0xFF6D55A8)
        fun hill(p: Path, t: Float, k: Float) { val c = lerp(base, tint, k + .12f * dusk); drawPath(p, Brush.verticalGradient(listOf(c, lerp(c, base, .75f - .25f * dusk)), H * t, H * (t + .26f))) }
        hill(far, .50f, .42f); hill(mid, .62f, .58f); hill(near, .72f, .48f + .12f * day)
    }
    /** Хатинка в тумані: видно, лише коли його розсунеш. У низькій шапці — правіше, щоб її не накривав заголовок. */
    fun hut(d: DrawScope) = with(d) {
        val x = W * if (H < 250f) .53f else .36f; val y = H * .826f; val wall = Color(0xFF5D4C9C)
        drawRect(wall, Offset(x - 13, y - 13), Size(26f, 15f))
        drawPath(Path().apply { moveTo(x - 18, y - 12); lineTo(x, y - 26); lineTo(x + 18, y - 12); close() }, wall); drawRect(wall, Offset(x + 7, y - 26), Size(4f, 9f))
        drawRect(Color(0xFFFFD27A), Offset(x - 7, y - 8), Size(6f, 6f)); drawRect(Color(0xFFFFD27A), Offset(x + 3, y - 8), Size(5f, 6f)); halo(x - 4, y - 5, 13f, Color(0xFFFFCF80), .5f)
        drawPath(Path().apply { moveTo(x + 9, y - 28); cubicTo(x + 4, y - 36, x + 15, y - 41, x + 10, y - 51) }, Color(0xFF8474BD), style = Stroke(1.6f, cap = StrokeCap.Round))
        for ((a, b, h) in listOf(Triple(-32f, 2f, 26f), Triple(-43f, 4f, 19f), Triple(30f, 4f, 22f)))
            drawPath(Path().apply { moveTo(x + a, y + b - h); lineTo(x + a + h * .27f, y + b); lineTo(x + a - h * .27f, y + b); close() }, Color(0xFF6A59AB))
    }
}

/** Туман над долиною: сітка густини, що сама повертається до спокою. */
internal class Fog(val W: Float, val H: Float) {
    val nx = 66; val ny = (57 * H / 344f).roundToInt().coerceIn(20, 80)
    val f = Field(nx, ny, W, H); val rest = FloatArray(nx * ny); /** Скільки сам спокій розпливався б за крок: віднімаємо, щоб туман повертався точно до нього, а не до розмитого. */ val drift = FloatArray(nx * ny)
    init {
        val r = Random(3)
        for (j in 0 until ny) for (i in 0 until nx) { val x = i / nx.toFloat(); val y = j / ny.toFloat()
            val v = exp(-sq((y - .67f - .03f * sin(x * 7f + 1f)) / .12f)) * .95f + exp(-sq((y - .83f) / .095f)) * 1.25f
            rest[j * nx + i] = (v * (.8f + .2f * sin(x * 13f + y * 21f) + .12f * (r.nextFloat() - .5f))).coerceIn(0f, 1f) }
        for (j in 0 until ny) for (i in 0 until nx) drift[j * nx + i] = spread(rest, i, j)
        rest.copyInto(f.a); f.bake(LUT)
    }
    fun spread(a: FloatArray, i: Int, j: Int): Float { val q = j * nx + i; return a[if (i > 0) q - 1 else q] + a[if (i < nx - 1) q + 1 else q] + a[if (j > 0) q - nx else q] + a[if (j < ny - 1) q + nx else q] - 4 * a[q] }
    companion object { val LUT = table(0f to Color(0x00FFF8F3), 1f to Color(0xEDFFFAF6)) }
}

internal class FogHand(s: Space) : Life(s) {
    override val instead = "fog"
    private val g = Fog(W, H); private var px = 0f; private var py = 0f; private var on = false; private var hush = 0f
    private fun sweep(x: Float, y: Float) {
        val dx = x - px; val dy = y - py; val l = hypot(dx, dy); val n = max(1, ceil(l / 9f).toInt()); val a = g.f.a
        for (k in 1..n) { val X = mix(px, x, k / n.toFloat()); val Y = mix(py, y, k / n.toFloat()); var gone = 0f
            g.f.each(X, Y, 27f) { i, w -> val q = a[i] * w * .6f; a[i] -= q; gone += q }
            if (l > 1f) { var sum = 0f; val ox = X + dx / l * 34f; val oy = Y + dy / l * 34f - 5f
                g.f.each(ox, oy, 22f) { _, w -> sum += w }; if (sum > 0f) g.f.each(ox, oy, 22f) { i, w -> a[i] = min(1f, a[i] + gone * .7f * w / sum) } } }
        px = x; py = y; if (l > 5f && hush <= 0f) { fx.hiss(700f, .5f, .02f); hush = .22f }
    }
    override fun down(x: Float, y: Float) { px = x; py = y; on = true; sweep(x, y); fx.buzz(6) }
    override fun move(x: Float, y: Float) = sweep(x, y)
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        hush -= dt; var go = on; val a = g.f.a; val b = g.f.b; val nx = g.nx; val ny = g.ny; val m = min(.2f, 2.2f * dt)
        for (j in 0 until ny) for (i in 0 until nx) { val q = j * nx + i; val v = a[q]
            b[q] = v + (g.spread(a, i, j) - g.drift[q]) * m + (g.rest[q] - v) * .48f * dt; if (abs(b[q] - v) > .022f * dt) go = true }
        g.f.swap(); g.f.bake(Fog.LUT); return go
    }
    override fun DrawScope.draw() = with(g.f) { paint() }
}

/** Сонце за пальцем: ліворуч — день, праворуч — захід. */
internal class SunHand(s: Space) : Life(s) {
    override val instead = "land"
    private val m = Morning(W, H, U, Aurora.base(s.c), s.c.accent); private val R = m.rest.x
    private var x = R; private var v = 0f; private var t = 0f; private var on = false; private var dx = 0f
    private fun e(x: Float) = if (x <= R) sin(((R - x) / 200f).coerceIn(0f, 1f) * PI.toFloat() / 2) else -((x - R) / 150f).coerceIn(0f, 1f) * .62f
    private fun y(e: Float) = m.rest.y - e * H * if (e > 0) .384f else .267f
    override fun wants(x: Float, y: Float) = hypot(x - this.x, y - y(e(this.x))) < 38f
    override fun down(x: Float, y: Float) { on = true; dx = this.x - x; t = this.x; fx.buzz(6); fx.chord(1.7f, .013f, 261.63f, 392f, 523.25f) }
    override fun move(x: Float, y: Float) { dx *= .97f; t = (x + dx).coerceIn(28f, 392f) }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean { val to = if (on) t else R; v += ((to - x) * (if (on) 60f else 7f) - v * (if (on) 13f else 4.6f)) * dt; x += v * dt; return on || abs(x - R) > .3f || abs(v) > 1f }
    override fun DrawScope.draw() { val h = e(x); m.draw(this, x, y(h), h) }
}

// ================= Бурбон =================

/** Склянка на стійці: форма спільна для спокою й руху. */
internal class Tumbler(W: Float, H: Float, val U: Float) {
    val gx = W * .78f; val gb = H * .73f + U * .085f; val gt = gb - U * .20f; val g1 = U * .088f; val g0 = U * .074f; val level = gb - U * .115f
    fun cup(y0: Float, i: Float): Path { val r = g0 + (g1 - g0) * (gb - y0) / (gb - gt) - i; return Path().apply { moveTo(gx - r, y0); lineTo(gx - g0 + i, gb - i); lineTo(gx + g0 - i, gb - i); lineTo(gx + r, y0); close() } }
    private val inner = cup(gt, U * .0073f); private val glass = cup(gt, 0f)
    class Cube(var x: Float, val r: Float, val w: Float) { val home = x; var v = 0f }
    fun cubes() = listOf(Cube(-U * .029f, 14f, U * .0645f), Cube(U * .0345f, -5f, U * .0564f))
    private val whisky = Brush.verticalGradient(listOf(Color(0xFFF7BE5A), Color(0xFFB35E12)), level - 4, gb)
    private val top = Path()
    /** [a] — нахил рідини, [b] — хлюпання. */
    fun draw(d: DrawScope, ice: List<Cube>, a: Float, b: Float) = with(d) {
        val t = tan(a.coerceIn(-.6f, .6f)); fun y(x: Float) = level + (x - gx) * t + b * 5f * (sq((x - gx) / g1) - .4f)
        drawPath(glass, Color(0x1FFFE9C4))
        clipPath(inner) {
            top.reset(); top.moveTo(gx - g1, y(gx - g1)); for (i in 1..12) { val x = gx - g1 + i * g1 / 6; top.lineTo(x, y(x)) }
            drawPath(top, Color(0xFFFFE6A8), style = Stroke(1.6f))
            top.lineTo(gx + g1, gb + 2); top.lineTo(gx - g1, gb + 2); top.close(); drawPath(top, whisky)
            for (q in ice) translate(gx + q.x, y(gx + q.x) + q.w * .22f) { rotate(a * 51.6f + q.r + q.v * .23f, Offset.Zero) { val h = q.w / 2
                drawRoundRect(Color(0x73FFF3D6), Offset(-h, -h), Size(q.w, q.w), CornerRadius(2f)); drawRoundRect(Color(0xB8FFFAF0), Offset(-h, -h), Size(q.w, q.w), CornerRadius(2f), Stroke(.7f)); seg(Color(0x99FFFFFF), -h + 2.5f, -h + 3, h - 4, -h + 3, .7f) } }
        }
        drawPath(glass, Color(0xB3FFE9C4), style = Stroke(1.1f)); seg(Color(0x8CFFFFFF), gx + g1 * .72f, gt + U * .03f, gx + g0 * .74f, gb - U * .03f, 1.3f)
    }
}

/** Лід дзенькає: хитнули склянку — рідина хлюпає, кубики стукаються. */
internal class Ice(s: Space) : Life(s) {
    override val instead = "glass"
    private val t = Tumbler(W, H, U); private val ice = t.cubes(); private val z = U / 220f
    private var a = 0f; private var av = 0f; private var b = 0f; private var bv = 0f; private var px = 0f; private var on = false; private var cool = 0f
    override fun wants(x: Float, y: Float) = abs(x - t.gx) < U * .19f && y > t.gt - U * .12f && y < t.gb + U * .12f
    private fun clink(v: Float) { if (cool > 0f) return; cool = .07f; val q = (v / 70f / z).coerceIn(.15f, 1f); fx.tone(2489f + rnd() * 260f, .34f, .035f * q); fx.tone(3951f + rnd() * 300f, .2f, .02f * q); fx.buzz(4) }
    private fun push(v: Float) { av += v; bv += v * 1.5f; for (q in ice) q.v += v * z * (16f + rnd() * 10f) }
    override fun down(x: Float, y: Float) { px = x; on = true; push(if (x < t.gx) 2.6f else -2.6f); fx.tone(1760f, .5f, .02f); fx.tone(3520f, .24f, .014f); fx.buzz(8) }
    override fun move(x: Float, y: Float) { push(((x - px) * -.16f).coerceIn(-1.4f, 1.4f)); px = x }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        cool -= dt; val h = dt / 3; val (l, r) = ice; val need = (l.w + r.w) / 2 - 1; val wall = t.g0 + 1.2f
        repeat(3) {
            av += (-104f * a - 1.7f * av) * h; a += av * h; bv += (-390f * b - 3.4f * bv) * h; b += bv * h
            for (q in ice) { q.v += (-34f * (q.x - q.home) - 430f * z * sin(a) - 2.1f * q.v) * h; q.x += q.v * h }
            if (r.x - l.x < need) { val q = (need - (r.x - l.x)) / 2; val rel = l.v - r.v; l.x -= q; r.x += q; if (rel > 0f) { val w = l.v; l.v = r.v * .72f; r.v = w * .72f; if (rel > 9f * z) clink(rel) } }
            if (l.x - l.w / 2 < -wall) { l.x = l.w / 2 - wall; if (l.v < -11f * z) clink(-l.v); l.v = abs(l.v) * .5f }
            if (r.x + r.w / 2 > wall) { r.x = wall - r.w / 2; if (r.v > 11f * z) clink(r.v); r.v = -abs(r.v) * .5f }
        }
        val go = on || abs(a) > .002f || abs(av) > .03f || abs(b) > .004f || abs(bv) > .05f || ice.any { abs(it.v) > .4f || abs(it.x - it.home) > .12f }
        if (!go) { a = 0f; av = 0f; b = 0f; bv = 0f; for (q in ice) { q.x = q.home; q.v = 0f } }   // рівно на місце: далі малює нерухома картинка, і чверть пікселя було видно
        return go
    }
    override fun DrawScope.draw() = t.draw(this, ice, a, b)
}

/** Ланцюжок лампи: торкнулись — яскравіше, ще раз — зовсім тихо, ще — як було. */
internal class LampChain(s: Space) : Life(s) {
    override val instead = "chain"
    companion object { const val N = 9
        fun links(d: DrawScope, lx: Float, ly: Float, U: Float, lum: Float, at: (Int) -> Offset) = with(d) {
            drawOval(lerp(Color(0xFFA86A2A), Color(0xFFFFF6DF), (lum * .72f).coerceIn(0f, 1f)), Offset(lx - U * .035f, ly - U * .022f), Size(U * .07f, U * .035f))
            for (i in 1 until N) { val p = at(i); disc(p.x, p.y, if (i == N - 1) 3.1f else 1.05f, lerp(Color(0xFF6B4A22), Color(0xFFFFE0A0), (.25f + lum * .4f).coerceIn(0f, 1f))) }
        }
        fun top(lx: Float, ly: Float) = Offset(lx + 15f, ly - 3f)
        const val STEP = 6.2f
    }
    private val lx = W * .47f; private val ly = H * .60f - U * .27f; private val o = top(lx, ly)
    private val x = FloatArray(N) { o.x }; private val y = FloatArray(N) { o.y + it * STEP }; private val ox = x.copyOf(); private val oy = y.copyOf()
    private val levels = floatArrayOf(1f, 1.75f, .22f); private var li = 0; private var lum = 1f; private var from = 1f; private var t = 9f; private var on = false; private var px = 0f; private var tug = 0f
    override val changed get() = li != 0
    override fun wants(x: Float, y: Float) = abs(x - lx) < U * .2f && y > ly - U * .15f && y < ly + U * .36f
    override fun down(x: Float, y: Float) { px = x; on = true; from = lum; li = (li + 1) % 3; t = 0f; tug = 1f; fx.buzz(9); fx.tone(1900f, .03f, .05f); fx.tone(950f, .05f, .04f, .045f)
        for (i in 1 until N) ox[i] -= (if (x > o.x) .5f else -.5f) * i / N }
    override fun move(x: Float, y: Float) { val d = (x - px).coerceIn(-14f, 14f); px = x; for (i in 1 until N) this.x[i] += d * .35f * i / N }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        t += dt; tug = max(0f, tug - dt * 5f); lum = mix(from, levels[li], soft(t / .35f)) + if (t < .3f) .16f * sin(t * 95f) * (1f - t / .3f) else 0f
        var e = 0f; val h = dt / 2; val rub = .992f.pow(dt * 60f)
        repeat(2) {
            for (i in 1 until N) { val vx = (x[i] - ox[i]) * rub; val vy = (y[i] - oy[i]) * rub; ox[i] = x[i]; oy[i] = y[i]; x[i] += vx; y[i] += vy + 900f * h * h; e = max(e, abs(vx)) }
            y[N - 1] += tug * 2.2f
            repeat(9) { x[0] = o.x; y[0] = o.y + tug * 5f; for (i in 1 until N) { val dx = x[i] - x[i - 1]; val dy = y[i] - y[i - 1]; val d = hypot(dx, dy).coerceAtLeast(.001f); val f = (d - STEP) / d / if (i == 1) 1f else 2f
                if (i > 1) { x[i - 1] += dx * f; y[i - 1] += dy * f }; x[i] -= dx * f; y[i] -= dy * f } }
        }
        return on || t < .7f || e > .012f && t < 12f
    }
    private val shine = Brush.radialGradient(0f to Color(0xFFFFB347), .4f to Color(0x6BFFB347), 1f to Color(0x00FFB347), center = Offset(lx, ly), radius = U * 1.35f)
    override fun DrawScope.draw() {
        if (lum < 1f) { drawRect(Color(0xFF090502).copy(alpha = ((1f - lum) * .8f).coerceIn(0f, 1f)), size = Size(W, H)); halo(lx, ly, U * .42f, Color(0xFFF0A63C), lum * .55f) }
        else if (lum > 1f) drawRect(shine, size = Size(W, H), alpha = ((lum - 1f) * .62f).coerceIn(0f, 1f), blendMode = BlendMode.Plus)
        links(this, lx, ly, U, lum) { Offset(x[it], y[it]) }
    }
}

// ================= Залізо =================

/** Силует заводу для жару й для відскоку іскор. */
internal class Plant(val W: Float, val H: Float, U: Float, near: Path, far: Path) {
    val G = H * .72f; private val K = 2
    val bmp: android.graphics.Bitmap = android.graphics.Bitmap.createBitmap((W * K).toInt(), ceil(H * K).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
    private val solid: BooleanArray; private val sw = W.toInt(); private val sh = ceil(H).toInt()
    init {
        val cv = android.graphics.Canvas(bmp); cv.scale(K.toFloat(), K.toFloat()); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        cv.drawPath(near.asAndroidPath(), p); cv.drawRect(0f, G, W, H, p)
        val row = IntArray(bmp.width); solid = BooleanArray(sw * sh)
        for (y in 0 until sh) { val yy = y * K; if (yy >= bmp.height) break; bmp.getPixels(row, 0, bmp.width, 0, yy, bmp.width, 1); for (x in 0 until sw) solid[y * sw + x] = (row[x * K] ushr 24) > 99 }
        bmp.eraseColor(0); cv.drawPath(near.asAndroidPath(), p); p.alpha = 0xB0; cv.drawPath(far.asAndroidPath(), p); cv.drawRect(0f, G, W, H, p)
        p.alpha = 255; p.style = android.graphics.Paint.Style.STROKE; val cr = W * .685f; val arm = G - U * .235f
        for (l in arrayOf(floatArrayOf(cr, G, cr, arm - U * .04f, .01f), floatArrayOf(cr - U * .2f, arm, cr + U * .075f, arm, .009f), floatArrayOf(cr, arm - U * .04f, cr - U * .19f, arm, .003f), floatArrayOf(cr, arm - U * .04f, cr + U * .07f, arm, .003f), floatArrayOf(cr - U * .15f, arm, cr - U * .15f, arm + U * .07f, .003f))) { p.strokeWidth = U * l[4]; cv.drawLine(l[0], l[1], l[2], l[3], p) }
    }
    val img = bmp.asImageBitmap()
    fun hit(x: Float, y: Float): Boolean { if (y >= G) return true; val i = x.toInt(); val j = y.toInt(); return i in 0 until sw && j in 0 until sh && solid[j * sw + i] }
}
private fun Space.plant() = millPaths(W, H, U).let { (near, far) -> Plant(W, H, U, near, far) }

/** Розпечена сталь: провели по заводу — біліє від жару й вистигає. */
internal class HotSteel(s: Space) : Life(s) {
    override val over = "plant"
    private val p = s.plant(); private val f = Field(134, (115 * H / 344f).roundToInt().coerceIn(40, 150), W, H)
    private val lut = table(0f to Color(0x00300500), .1f to Color(0x525A0A00), .3f to Color(0xD1C81E00), .52f to Color(0xF2FF6A10), .74f to Color(0xFFFFC14A), .9f to Color(0xFFFFF1C0), 1f to Color.White)
    private var px = 0f; private var py = 0f; private var on = false; private var hush = 0f
    override fun wants(x: Float, y: Float) = y > p.G - U * .06f && y < p.G + U * .16f || (-2..2).any { p.hit(x + it * 5f, y) }
    private fun heat(x: Float, y: Float) { val n = max(1, ceil(hypot(x - px, y - py) / 6f).toInt()); for (k in 1..n) f.each(mix(px, x, k / n.toFloat()), mix(py, y, k / n.toFloat()), 13f) { i, w -> f.a[i] = min(1.15f, f.a[i] + w * .42f) }
        px = x; py = y; if (hush <= 0f) { fx.hiss(2600f, .4f, .012f); hush = .2f } }
    override fun down(x: Float, y: Float) { px = x; py = y; on = true; heat(x, y); fx.buzz(8) }
    override fun move(x: Float, y: Float) = heat(x, y)
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        hush -= dt; if (on) f.each(px, py, 13f) { i, w -> f.a[i] = min(1.15f, f.a[i] + w * 3.4f * dt) }
        var go = on; val a = f.a; val b = f.b; val nx = f.nx; val ny = f.ny; val k = min(.22f, 5f * dt)
        for (j in 0 until ny) for (i in 0 until nx) { val n = j * nx + i; val v = a[n]
            val m = a[if (i > 0) n - 1 else n] + a[if (i < nx - 1) n + 1 else n] + a[if (j > 0) n - nx else n] + a[if (j < ny - 1) n + nx else n] - 4 * v
            if (v == 0f && m == 0f) { b[n] = 0f; continue }
            val t = v + m * k; b[n] = max(0f, t - dt * (.055f + .32f * t + 1.5f * t * t * t * t)); if (b[n] > .02f) go = true }
        f.swap(); f.bake(lut); return go
    }
    override fun DrawScope.draw() {
        with(f) { paint(.35f, BlendMode.Plus) }
        drawIntoCanvas { cv -> cv.saveLayer(Rect(0f, 0f, W, H), androidx.compose.ui.graphics.Paint()); with(f) { paint() }
            drawImage(p.img, IntOffset.Zero, IntSize(p.img.width, p.img.height), IntOffset.Zero, IntSize(W.toInt(), ceil(H).toInt()), blendMode = BlendMode.DstIn); cv.restore() }
    }
}

/** Іскри: летять, падають і відскакують від дахів. */
internal class Sparks(s: Space) : Life(s) {
    override val over = "plant"
    private val p = s.plant()
    private class S(var x: Float, var y: Float, var vx: Float, var vy: Float, val k: Float) { var l = 1f; var b = 0 }
    private val z = ArrayList<S>(); private var px = 0f; private var py = 0f; private var on = false; private var hush = 0f
    private fun spray(x: Float, y: Float, n: Int, vx: Float, vy: Float, w: Float) {
        repeat(n) { if (z.size < 150) { val a = rnd() * PI.toFloat() * 2; val v = (.25f + rnd()) * w; z += S(x, y, vx + cos(a) * v, vy + sin(a) * v - w * .45f, .55f + rnd() * .75f) } }
        if (hush <= 0f) { fx.hiss(2800f, .25f, .016f); hush = .09f }
    }
    override fun down(x: Float, y: Float) { px = x; py = y; on = true; spray(x, y, 34, 0f, 0f, 120f); fx.buzz(9) }
    override fun move(x: Float, y: Float) { val dx = x - px; val dy = y - py; if (hypot(dx, dy) < 5f) return; spray(x, y, 5, (dx * 9f).coerceIn(-240f, 240f), (dy * 9f).coerceIn(-240f, 240f), 60f); px = x; py = y }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        hush -= dt
        for (q in z) { q.vy += 430f * dt; q.vx *= 1f - .6f * dt; val nx = q.x + q.vx * dt; val ny = q.y + q.vy * dt
            if (p.hit(nx, ny)) { if (!p.hit(q.x, ny)) q.vx *= -.45f else q.vy *= if (q.vy > 0) -.38f else -.2f; q.vx = q.vx * .75f + (rnd() - .5f) * 40f; q.l -= .12f; q.b++; if (p.hit(q.x, q.y)) q.l -= .2f } else { q.x = nx; q.y = ny }
            q.l -= dt * q.k }
        z.removeAll { it.l <= 0f || it.x < -20f || it.x > W + 20f || it.b > 9 }
        return on || z.isNotEmpty()
    }
    override fun DrawScope.draw() { for (q in z) { val c = if (q.l > .7f) lerp(Color(0xFFFFC14A), Color(0xFFFFF6DC), (q.l - .7f) / .3f) else lerp(Color(0xFFD0350A), Color(0xFFFFC14A), q.l / .7f)
        seg(c.copy(alpha = min(1f, q.l * 2f)), q.x, q.y, q.x - q.vx * .02f, q.y - q.vy * .02f, 1.5f) } }
}

// ================= Тактичний =================

/** Торкнулись — відстань і азимут від точки маршруту; повели пальцем — світиться горизонталь цієї висоти. Починаючи від самої точки, тягнемо лінійку. */
internal class MapTouch(s: Space) : Life(s) {
    override val over = "chart"
    private val P = Offset(W * .60f, H * .52f); private val mark = Color(0xFFE9A24A)
    private val nx = 96; private val ny = (nx * H / W).toInt().coerceIn(12, 110); private val z = heights(W, H, U, nx, ny)
    private var x = 0f; private var y = 0f; private var qx = 0f; private var qy = 0f; private var sx = 0f; private var sy = 0f
    private var ruler = true; private var fixed = false; private var on = false; private var k = 0f; private var left = 0f; private var grow = 0f; private var gv = 0f
    private var h = 0f; private var at = -1f; private var last = 0; private var line: Path? = null
    private fun az() = (atan2(qx - P.x, P.y - qy) * 180f / PI.toFloat() + 360f) % 360f
    private fun top(): Float { val i = (x / W * nx).coerceIn(0f, nx - .001f); val j = (y / H * ny).coerceIn(0f, ny - .001f); val a = i.toInt(); val b = j.toInt()
        return mix(mix(z[a][b], z[a + 1][b], i - a), mix(z[a][b + 1], z[a + 1][b + 1], i - a), j - b).coerceIn(.03f, 1.08f) }
    override fun down(x: Float, y: Float) { if (k < .05f) { qx = x; qy = y }; this.x = x; this.y = y; sx = x; sy = y; on = true; ruler = true; fixed = hypot(x - P.x, y - P.y) < 34f; left = 2.4f; grow = .2f; gv = 0f; line = null; at = -1f; fx.buzz(9); fx.tone(1320f, .05f, .035f) }
    override fun move(x: Float, y: Float) { this.x = x; this.y = y; if (ruler && !fixed && hypot(x - sx, y - sy) > 16f) { ruler = false; h = top(); last = (h / .068f).toInt(); fx.buzz(6) } }
    override fun up() { on = false; left = if (ruler) 2.4f else 1.6f }
    override fun step(dt: Float): Boolean {
        if (ruler) {
            qx += (x - qx) * min(1f, 22f * dt); qy += (y - qy) * min(1f, 22f * dt); gv += ((1f - grow) * 240f - gv * 19f) * dt; grow += gv * dt
            val n = (az() / 10f).toInt(); if (n != last && on) { last = n; fx.buzz(3); fx.tone(2100f, .018f, .022f) }
        } else {
            h += (top() - h) * min(1f, 34f * dt); if (abs(h - at) > .0012f || line == null) { line = Path().also { contour(z, nx, ny, W / nx, H / ny, h, it) }; at = h }
            val n = (h / .068f).toInt(); if (n != last) { last = n; val big = n % 5 == 0; fx.buzz(if (big) 9 else 3); fx.tone(if (big) 900f else 1500f, .03f, if (big) .035f else .018f) }
        }
        if (!on) left -= dt; val t = if (on || left > 0f) 1f else 0f; k += (t - k) * min(1f, (if (t > 0f) 14f else 4.5f) * dt)
        return t > 0f || k > .01f
    }
    private fun DrawScope.tag(x: Float, y: Float, s: String) {
        val p = text; p.alpha = 255; val w = p.measureText(s) + 16f; val X = (x - w / 2).coerceIn(6f, max(6f, W - w - 6f)); val Y = if (y < 58f) y + 22f else y - 46f
        drawRoundRect(Color(0xE610140A), Offset(X, Y), Size(w, 25f), CornerRadius(4f), alpha = k); drawRoundRect(mark.copy(alpha = .7f), Offset(X, Y), Size(w, 25f), CornerRadius(4f), Stroke(1f), alpha = k)
        p.alpha = (k * 255).toInt().coerceIn(0, 255); drawIntoCanvas { it.nativeCanvas.drawText(s, X + 8f, Y + 17f, p) }
    }
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG).apply { color = 0xFFF3E3BD.toInt(); textSize = 13f; typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD) }
    override fun DrawScope.draw() {
        if (ruler) {
            val d = hypot(qx - P.x, qy - P.y); val A = atan2(qy - P.y, qx - P.x); val r = max(0f, d * grow)
            drawCircle(mark.copy(alpha = .09f), r, P, alpha = k); drawCircle(mark.copy(alpha = .9f), r, P, alpha = k, style = Stroke(1.3f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 5f))))
            if (d > 18f) { seg(mark.copy(alpha = .55f * k), P.x, P.y, P.x, P.y - min(d, 44f), 1f); val q = min(d * .8f, 34f); val end = (if (A < -PI / 2) A + 2 * PI.toFloat() else A) + PI.toFloat() / 2
                drawArc(mark.copy(alpha = .2f), -90f, end * 180f / PI.toFloat(), true, Offset(P.x - q, P.y - q), Size(q * 2, q * 2), alpha = k) }
            seg(mark.copy(alpha = k), P.x, P.y, mix(P.x, qx, grow), mix(P.y, qy, grow), 1.8f)
            drawCircle(mark, 9f, Offset(qx, qy), alpha = k, style = Stroke(1.8f)); for (i in 0..3) { val t = (i * 90f + 45f) * PI.toFloat() / 180f; seg(mark.copy(alpha = k), qx + cos(t) * 6, qy + sin(t) * 6, qx + cos(t) * 13, qy + sin(t) * 13, 1.8f) }
            tag(qx, qy, L("{0} км", decimal(d / (U * .27f))) + " · " + (az().roundToInt() % 360).toString().padStart(3, '0') + "°")
        } else line?.let { l ->
            for ((w, a, c) in listOf(Triple(8f, .16f, 0xFFF4FFB0), Triple(4f, .3f, 0xFFF4FFB0), Triple(1.7f, 1f, 0xFFFBFFDC))) drawPath(l, Color(c), alpha = a * k, style = Stroke(w, cap = StrokeCap.Round))
            disc(x, y, 3.2f, mark.copy(alpha = k)); tag(x, y, L("{0} м", (120 + at * 420).roundToInt()))
        }
    }
}

// ================= Нічна варта =================

private class Tower(val W: Float, H: Float, U: Float) { val x = W * .72f; val y = H * .77f - U * .215f - U * .034f; val far = Offset(W * .15f, H * .565f) }

/** Промінь із вежі: вартовий світить туди, де палець. */
internal class Beam(s: Space) : Life(s) {
    override val over = "night"
    private val t = Tower(W, H, U); private var px = 0f; private var py = 0f; private var on = false; private var a = -2.6f; private var v = 0f; private var d = 150f; private var k = 0f
    override fun down(x: Float, y: Float) { px = x; py = y; on = true; fx.buzz(10); fx.tone(110f, .34f, .03f); fx.tone(1400f, .03f, .02f) }
    override fun move(x: Float, y: Float) { px = x; py = y }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        k += ((if (on) 1f else 0f) - k) * min(1f, (if (on) 9f else 2.6f) * dt)
        if (on) { val q = atan2(py - t.y, px - t.x) - a; v += (atan2(sin(q), cos(q)) * 70f - v * 11f) * dt; d += (max(30f, hypot(px - t.x, py - t.y)) - d) * min(1f, 8f * dt) } else v *= 1f - min(1f, 5f * dt)
        a += v * dt; return on || k > .01f
    }
    override fun DrawScope.draw() {
        val h = .085f; val l = d + 46f; val x = t.x + cos(a) * d; val y = t.y + sin(a) * d; val r = max(16f, d * .17f); val c = Color(0xFFFF4530); val o = Offset(t.x, t.y)
        val q = Brush.radialGradient(0f to c.copy(alpha = .5f * k), .75f to c.copy(alpha = .17f * k), 1f to c.copy(alpha = 0f), center = o, radius = l)
        for (w in floatArrayOf(h * 1.35f, h * .7f)) drawArc(q, (a - w) * 180f / PI.toFloat(), w * 360f / PI.toFloat(), true, Offset(t.x - l, t.y - l), Size(l * 2, l * 2))
        halo(x, y, r * 2, Color(0xFFFF5A40), .42f * k); halo(x, y, r * 1.2f, Color(0xFFC23322), .3f * k); halo(t.x, t.y, 9f, Color(0xFFFF8A70), k)
    }
}

/** Перегук вогнів: постукайте по вежі — далекий пост повторить ваш ритм. */
internal class Signals(s: Space) : Life(s) {
    override val over = "post"
    private val w = Tower(W, H, U); private val taps = ArrayList<Pair<Float, Float>>(); private var t = 0f; private var since = -1f; private var quiet = 0f
    private var play: List<Pair<Float, Float>>? = null; private var pt = 0f; private var said = -1; private var a = 0f; private var b = 0f
    override fun wants(x: Float, y: Float) = abs(x - w.x) < U * .17f && y > w.y - U * .2f && y < w.y + U * .3f
    override fun down(x: Float, y: Float) { if (play != null) return; since = t; quiet = 0f; fx.tone(196f, .16f, .045f); fx.buzz(9) }
    override fun up() { if (since < 0f) return; if (taps.size < 24) taps += since to (t - since).coerceIn(.09f, 1.2f); since = -1f; quiet = 0f }
    override fun step(dt: Float): Boolean {
        t += dt; quiet = if (since >= 0f) 0f else quiet + dt
        if (play == null && taps.isNotEmpty() && quiet > .85f) { val z = taps[0].first; play = taps.map { it.first - z to it.second }; taps.clear(); said = -1; pt = 0f }
        var lit = false
        play?.let { l -> pt += dt; l.forEachIndexed { i, (s, d) -> if (pt >= s && pt < s + d) { lit = true; if (i > said) { said = i; fx.tone(147f, d + .12f, .04f); fx.buzz(8) } } }; val e = l.last(); if (pt > e.first + e.second + .5f) play = null }
        a += ((if (since >= 0f) 1f else 0f) - a) * min(1f, (if (since >= 0f) 40f else 12f) * dt); b += ((if (lit) 1f else 0f) - b) * min(1f, (if (lit) 40f else 12f) * dt)
        return since >= 0f || taps.isNotEmpty() || play != null || a > .01f || b > .01f
    }
    private fun DrawScope.shine(x: Float, y: Float, k: Float, r: Float) { if (k < .01f) return; halo(x, y, r, Color(0xFFFF5038), .6f * k); disc(x, y, 2.4f, Color(0xFFFF9A82).copy(alpha = k)); seg(Color(0xFFFF7A60).copy(alpha = .5f * k), x - r * .42f * k, y, x + r * .42f * k, y, 1f) }
    override fun DrawScope.draw() { shine(w.x, w.y - 1, a, 62f); shine(w.far.x, w.far.y - 1, b, 40f) }
}

// ================= Неон =================

/** Підлога-сітка; [lift] — висота хвилі в точці. */
internal class Grid(val W: Float, val H: Float, val c: ChatColors) {
    val hz = H * .70f; val sx = W * .5f
    fun near(p: Float) = .147f + .853f * p
    private val rows = 16; private val N = 129; private val M = 45
    private val line = Path()
    fun draw(d: DrawScope, lift: ((Float, Float) -> Float)?) = with(d) {
        clipRect(0f, if (lift == null) hz else hz - 34f, W, H) {
            fun one(col: Color, a: Float, w: Float, n: Int, x: (Int) -> Float, p: (Int) -> Float) {
                line.reset(); var hot = 0f
                for (i in 0 until n) { val q = p(i); val X = x(i); val k = near(q); val h = lift?.invoke(X, 3f / k) ?: 0f; hot = max(hot, abs(h)); val px = sx + X * W * (.028f + .162f * q); val py = hz + (H - hz) * q - h * k; if (i == 0) line.moveTo(px, py) else line.lineTo(px, py) }
                drawPath(line, col, alpha = min(1f, a + hot * .028f), style = Stroke(w + hot * .05f))
            }
            val full = lift != null
            for (j in 0 until rows) { val p = sq(j / 15f); one(c.accent2, .55f, 1f, if (full) N else 2, { if (full) -16f + it * .25f else -16f + it * 32f }, { p }) }
            for (i in -16..16) one(c.accent, .42f, .9f, if (full) M else 2, { i.toFloat() }, { if (full) sq(it / 44f) else it.toFloat() })
        }
        seg(c.accent, 0f, hz, W, hz, 1.5f)
    }
}

/** Хвиля сіткою: торкнулись підлоги — кола біжать до обрію. */
internal class GridWave(s: Space) : Life(s) {
    override val instead = "floor"
    private val g = Grid(W, H, s.c); private class Q(val x: Float, val z: Float, val a: Float) { var t = 0f }
    private val w = ArrayList<Q>(); private var px = 0f
    private val floor = Brush.verticalGradient(listOf(Color(0xFF3A0F6B), Aurora.base(s.c)), g.hz, H)
    private val shade = Brush.horizontalGradient(listOf(Aurora.base(s.c).copy(alpha = .72f), Color.Transparent), endX = W * .42f)   // те саме затемнення ліворуч, що в нерухомої підлоги
    override fun wants(x: Float, y: Float) = y > g.hz + 4f
    private fun hit(x: Float, y: Float, a: Float) { val p = ((y - g.hz) / (H - g.hz)).coerceIn(.02f, 1f); if (w.size >= 5) w.removeAt(0); w += Q((x - g.sx) / (W * (.028f + .162f * p)), 3f / g.near(p), a); px = x
        val f = LifeFx.PENTA[(x / W * 8).toInt().coerceIn(0, 7)] / 2; fx.tone(f, .7f, .05f); fx.tone(f * 2, .3f, .014f) }
    override fun down(x: Float, y: Float) { hit(x, y, 25f); fx.buzz(12) }
    override fun move(x: Float, y: Float) { if (abs(x - px) > 34f && y > g.hz) hit(x, y, 14f) }
    override fun step(dt: Float): Boolean { for (q in w) q.t += dt; w.removeAll { it.t >= 3f }; return w.isNotEmpty() }
    override fun DrawScope.draw() { drawRect(floor, Offset(0f, g.hz), Size(W, H - g.hz))
        g.draw(this) { X, Z -> var h = 0f; for (q in w) { val e = hypot(X - q.x, (Z - q.z) * 1.15f) - q.t * 10.5f; if (abs(e) < 5f) h += q.a * exp(-q.t * 1.15f - e * e * .32f) * cos(e * 1.5f) }; h }
        drawRect(shade, Offset(0f, g.hz + 2f), Size(W, H - g.hz)) }
}

/** Передні будинки: у спокої й у русі малює те саме. */
internal class Houses(val W: Float, H: Float, val U: Float, val c: ChatColors) {
    val hz = H * .70f
    class Win(val p: Float, val k: Float, val pink: Boolean) { var l = 0f }
    class House(val x: Float, val w: Float, val h: Float, r: Random) { var e = 0f; var v = 0f; val win = List(26) { Win(r.nextFloat(), .5f + r.nextFloat() * 1.6f, r.nextFloat() < .33f) } }
    val all = buildList { val q = Random(8); val r = Random(4); var x = 0f
        while (x < W) { val bw = U * (.035f + q.nextFloat() * .055f); val side = (abs(x + bw / 2 - W * .5f) / (W * .5f)).coerceIn(0f, 1f); add(House(x, bw, U * .17f * (.25f + .75f * q.nextFloat()) * (.35f + .75f * side) * 1.1f, r)); x += bw } }
    fun draw(d: DrawScope) = with(d) {
        for (b in all) { val h = max(3f, b.h + b.e); val y = hz - h; drawRect(Color(0xFF14062F), Offset(b.x, y), Size(b.w + .5f, h))
            val f = (abs(b.e) / 50f).coerceIn(0f, 1f); if (f > .04f) drawRect(c.accent.copy(alpha = .9f * f), Offset(b.x + .6f, y), Size(b.w - 1.2f, 1.4f))
            val cols = max(1, ((b.w - 3f) / 4.2f).toInt()); var n = 0
            for (r in 0 until 14) { val wy = hz - 6f - r * 7f; if (wy < y + 4f) break
                for (q in 0 until cols) { val w = b.win[n % 26]; val l = max(w.l, if ((n * 7 + b.x.toInt()) % 5 == 0) .4f else 0f); n++; if (l > .02f) drawRect((if (w.pink) c.accent2 else c.accent).copy(alpha = l * .95f), Offset(b.x + 2.2f + q * 4.2f, wy), Size(2.1f, 2.8f)) } } }
    }
}

/** Місто підстрибує: дахи тягнуться до пальця, як еквалайзер, і світять вікнами. */
internal class City(s: Space) : Life(s) {
    override val instead = "front"
    private val z = Houses(W, H, U, s.c); private var px = 0f; private var py = 0f; private var on = false; private var last = -1
    override fun down(x: Float, y: Float) { on = true; last = -1; move(x, y); fx.buzz(8) }
    override fun move(x: Float, y: Float) { px = x; py = y; val i = z.all.indexOfFirst { x >= it.x && x < it.x + it.w }; if (i >= 0 && i != last) { last = i; val f = LifeFx.PENTA[i % 10] * if (i % 3 == 0) .5f else 1f; fx.tone(f, .32f, .035f); fx.tone(f * 2, .14f, .012f); fx.buzz(4) } }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        var go = on
        for (b in z.all) { val g = if (on) exp(-sq((b.x + b.w / 2 - px) / 26f)) else 0f; val to = if (on) g * (z.hz - b.h - py + 14f).coerceIn(-b.h * .6f, 96f) else 0f
            repeat(2) { b.v += ((to - b.e) * 210f - b.v * 8.5f) * dt / 2; b.e += b.v * dt / 2 }; if (abs(b.e) > .3f || abs(b.v) > 4f) go = true
            for (w in b.win) if (g > .3f && w.p < g) { if (w.l < .6f) w.l = 1f } else if (w.l > 0f) { w.l = max(0f, w.l - dt * w.k * .55f); go = true } }
        return go
    }
    override fun DrawScope.draw() = z.draw(this)
}

// ================= Папір =================

/** Крапля туші розпливається волокнами й висихає. */
internal class InkDrop(s: Space) : Life(s) {
    override val over = "paper"
    private val f = Field(150, (129 * H / 344f).roundToInt().coerceIn(48, 170), W, H, fine = true); private val perm = FloatArray(f.nx * f.ny)
    private val lut = table(0f to Color(0x002A2620), .035f to Color(0x002A2620), .07f to Color(0x801D1A16), .13f to Color(0x4D2A2620), .34f to Color(0x801A1814), .75f to Color(0xD1121110), 1f to Color(0xED0C0B0A))
    private var px = 0f; private var py = 0f; private var on = false; private var age = 9f; private var fade = 0f; private var wet = false
    init { val r = Random(12); for (i in perm.indices) perm[i] = .18f + .82f * r.nextFloat().pow(1.7f)
        for (k in 0 until 5) { val y = r.nextInt(f.ny); for (i in 0 until 900) perm[(y + i * 7) % f.ny * f.nx + (i * 37 + k * 13) % f.nx] *= .55f + .6f * r.nextFloat() } }
    private fun drop(x: Float, y: Float, a: Float, r: Float) = f.each(x, y, r) { i, w -> f.a[i] = min(1.3f, f.a[i] + w * a * (.75f + .5f * perm[i])) }
    override fun down(x: Float, y: Float) { if (fade > 0f || !wet) { f.a.fill(0f); fade = 0f }; wet = true; on = true; age = 0f; px = x; py = y; drop(x, y, 1.25f, 7.5f)
        repeat(9) { val a = rnd() * 7f; val d = 16f + rnd() * 30f; drop(x + cos(a) * d, y + sin(a) * d, .35f + rnd() * .6f, .9f + rnd() * 1.6f) }; fx.buzz(7); fx.tone(340f, .09f, .05f); fx.tone(210f, .16f, .04f, .03f); fx.hiss(700f, .22f, .02f) }
    override fun move(x: Float, y: Float) { val d = hypot(x - px, y - py); val k = max(1, ceil(d / 3f).toInt()); val r = (6.4f - d * .22f).coerceIn(2f, 6.4f); for (i in 1..k) drop(mix(px, x, i / k.toFloat()), mix(py, y, i / k.toFloat()), .32f, r); px = x; py = y }
    override fun up() { on = false; age = 0f }
    override fun step(dt: Float): Boolean {
        if (!wet) return false
        age = if (on) 0f else age + dt; val speed = exp(-age * .55f) * .23f; val nx = f.nx; val ny = f.ny
        if (speed > .01f) { repeat(2) { val a = f.a; val b = f.b
            for (j in 0 until ny) for (i in 0 until nx) { val c = j * nx + i; val v = a[c]; val p = perm[c]; var m = 0f
                if (i > 0) m += (a[c - 1] - v) * min(p, perm[c - 1]); if (i < nx - 1) m += (a[c + 1] - v) * min(p, perm[c + 1]); if (j > 0) m += (a[c - nx] - v) * min(p, perm[c - nx]); if (j < ny - 1) m += (a[c + nx] - v) * min(p, perm[c + nx])
                b[c] = v + m * speed }
            f.swap() }; f.bake(lut) }
        fade = soft((age - 3.4f) / 2.6f); if (fade >= 1f) { wet = false; fade = 0f; return false }
        return true
    }
    override fun DrawScope.draw() { if (wet) with(f) { paint(1f - fade) } }
}

internal val INK_BIRDS = listOf(.30f to .30f, .345f to .265f, .39f to .315f)
internal fun DrawScope.bird(x: Float, y: Float, s: Float, f: Float, a: Float) = drawPath(Path().apply { moveTo(x - s, y + s * f); quadraticTo(x - s * .45f, y + s * (f - .42f), x, y); quadraticTo(x + s * .45f, y + s * (f - .42f), x + s, y + s * f) },
    Color(0xFF1A1A1A), alpha = a.coerceIn(0f, 1f), style = Stroke(max(.8f, s * .27f), cap = StrokeCap.Round))

/** Сполохані птахи: торкнулись гір — зграя знялась і полетіла повз сонце; за мить три птахи повертаються. */
internal class Birds(s: Space) : Life(s) {
    override val instead = "birds"
    private class B(var x: Float, var y: Float, var vx: Float, var vy: Float, val s: Float, var f: Float, var t: Float, val ox: Float, val oy: Float, val d: Float) { var w = 0f }
    private val z = ArrayList<B>(); private val home = floatArrayOf(1f, 1f, 1f); private var gone = 0f; private val sun = Offset(W * .53f, H * .33f); private val q = H / 344f
    override fun wants(x: Float, y: Float) = y > H * .5f
    override fun down(x: Float, y: Float) {
        val first = z.isEmpty()
        repeat(if (first) 11 else 5) { if (z.size < 34) z += B(x + (rnd() - .5f) * 34f, y + (rnd() - .5f) * 16f, (rnd() - .5f) * 80f, -30f - rnd() * 60f, 3.6f + rnd() * 3.4f, rnd() * 6f, -rnd() * .32f, (rnd() - .5f) * 120f, (rnd() - .5f) * 54f * q, if (rnd() < .72f) 1f else -1f) }
        if (first && home.all { it >= 1f }) { INK_BIRDS.forEachIndexed { i, (a, b) -> z += B(W * a, H * b, 20f, -40f, U * .02f, 0f, -.12f - .07f * i, 60f + i * 22f, -30f * q, 1f) }; gone = .13f }
        fx.buzz(9); repeat(6) { fx.hiss(900f + rnd() * 700f, .07f, .03f, it * .065f + rnd() * .03f) }
    }
    override fun step(dt: Float): Boolean {
        for (b in z) { b.t += dt; if (b.t < 0f) continue; val tx = sun.x + b.ox; val ty = sun.y - 46f * q + b.oy; val k = (b.t / 1.1f).coerceIn(0f, 1f)
            b.vx += (((tx - b.x) * .9f).coerceIn(-70f, 70f) + b.w - b.vx) * dt * 1.5f; b.vy += (((ty - b.y) * .8f).coerceIn(-64f, 40f) - b.vy) * dt * (1.2f + k)
            if (b.t > 1.6f) { b.vx += b.d * 34f * dt; b.w += b.d * 42f * dt }; b.x += b.vx * dt; b.y += b.vy * dt; b.f += dt * if (b.t < .8f) 21f else 12f + 3f * sin(b.t * 2 + b.ox) }
        z.removeAll { it.x < -30f || it.x > W + 30f || it.y < -30f || it.t > 9f }
        if (gone > 0f) { gone -= dt; if (gone <= 0f) home.fill(0f) } else if (z.isEmpty()) for (i in 0..2) home[i] = min(1f, home[i] + dt * (.7f - .12f * i))
        return z.isNotEmpty() || gone > 0f || home.any { it < 1f }
    }
    override fun DrawScope.draw() {
        INK_BIRDS.forEachIndexed { i, (a, b) -> val k = home[i]; if (gone <= 0f && k > 0f) bird(W * a - 40f * (1 - soft(k)), H * b - 26f * (1 - soft(k)), U * .02f, if (k < 1f) .5f * sin(k * 26f) else -.35f, .7f * k) }
        for (b in z) if (b.t > 0f) bird(b.x, b.y, b.s, .62f * sin(b.f), .86f * (b.t * 6f).coerceAtMost(1f))
    }
}

// ================= Чорна =================

/** Струна (відтягнули вбік) і рій іскорок (затримали палець). Решта екрана лишається чорною. */
internal class InTheDark(s: Space) : Life(s) {
    private class S(val x: Float, val q: Float) { var d = 0f; var t = 0f; var held = true; val m = FloatArray(7) }
    private class G(var a: Float, val far: Float, val w: Float, var x: Float, var y: Float, val f: Float, val white: Boolean) { var r = 3f; var vx = 0f; var vy = 0f; var k = .01f }
    private val z = ArrayList<S>(); private var g = emptyList<G>(); private var h: S? = null; private var swarm = false; private var on = false; private var hold = 0f
    private var px = 0f; private var py = 0f; private var qx = 0f; private var qy = 0f; private var x0 = 0f; private var y0 = 0f
    override fun down(x: Float, y: Float) { px = x; py = y; x0 = x; y0 = y; qx = x; qy = y; on = true; swarm = false; h = null; hold = 0f; fx.buzz(4) }
    override fun move(x: Float, y: Float) { px = x; py = y; if (!swarm && h == null && abs(x - x0) > 6f) { h = S(x0, (y0 / H).coerceIn(.08f, .92f)).also { z += it; if (z.size > 5) z.removeAt(0) } }; h?.let { it.d = (x - it.x).coerceIn(-78f, 78f) } }
    private fun gather() { swarm = true; g = List(14) { i -> G(rnd() * 6.28f, 18f + rnd() * 34f, (2.4f + rnd() * 3.4f) * if (i % 5 > 0) 1f else -1f, px, py, .55f + rnd() * .9f, i % 4 == 0) }; fx.buzz(5); fx.tone(1318f, .5f, .014f); fx.tone(1975f, .7f, .01f, .05f) }
    override fun up() {
        on = false
        if (!swarm && h == null) h = S(x0, (y0 / H).coerceIn(.08f, .92f)).also { z += it; it.d = 16f }   // просто торкнулись — теж бринить
        val s = h ?: return; h = null; s.held = false; if (abs(s.d) < 4f) s.d = 16f
        for (n in 1..6) s.m[n] = 2 * s.d * sin(n * PI.toFloat() * s.q) / (n * n * PI.toFloat() * PI.toFloat() * s.q * (1 - s.q))
        val f = LifeFx.PENTA[(s.x / W * 9).toInt().coerceIn(0, 8)] / 2; val v = .03f + abs(s.d) / 78f * .05f; for (n in 1..4) fx.tone(f * n, 1.9f / n, v / n.toFloat().pow(1.35f)); fx.buzz(11)
    }
    override fun step(dt: Float): Boolean {
        if (on && h == null && !swarm) { hold += dt; if (hold > .22f) gather() }
        for (s in z) if (!s.held) s.t += dt; z.removeAll { !it.held && it.t > 3.4f }
        if (g.isNotEmpty()) { qx += (px - qx) * min(1f, 9f * dt); qy += (py - qy) * min(1f, 9f * dt); val lead = on && swarm
            for (s in g) if (lead) { s.a += s.w * dt; s.r += (s.far - s.r) * min(1f, 5f * dt); val x = qx + cos(s.a) * s.r; val y = qy + sin(s.a) * s.r * .72f; s.vx = (x - s.x) / dt; s.vy = (y - s.y) / dt; s.x = x; s.y = y; s.k = min(1f, s.k + dt * 4f) }
                else { s.vx *= 1f - 1.5f * dt; s.vy = s.vy * (1f - 1.5f * dt) + 16f * dt; s.x += s.vx * dt; s.y += s.vy * dt; s.k -= dt * s.f }
            g = g.filter { it.k > 0f } }
        return on || z.isNotEmpty() || g.isNotEmpty()
    }
    private val line = Path()
    override fun DrawScope.draw() {
        val c = Color(0xFFA896FF)
        for (s in z) { val k = if (s.held) .55f + min(.45f, abs(s.d) / 70f) else exp(-s.t * 1.15f); line.reset()
            for (i in 0..48) { val q = i / 48f; var v = 0f; if (s.held) v = s.d * if (q < s.q) q / s.q else (1 - q) / (1 - s.q) else for (n in 1..6) v += s.m[n] * sin(n * PI.toFloat() * q) * cos(34f * n * s.t) * exp(-s.t * (1.1f + n * .75f))
                if (i == 0) line.moveTo(s.x + v, 0f) else line.lineTo(s.x + v, q * H) }
            drawPath(line, c, alpha = k.coerceIn(0f, 1f), style = Stroke(1.1f, cap = StrokeCap.Round)) }
        for (s in g) seg((if (s.white) Color(0xFFF2F2F5) else c).copy(alpha = (s.k * .8f).coerceIn(0f, 1f)), s.x, s.y, s.x - s.vx * .022f, s.y - s.vy * .022f, 1.5f)
    }
}

// ================= Проста =================

/** М'яка поверхня: рівне тло прогинається під пальцем і випростується. */
internal class SoftSpot(s: Space) : Life(s) {
    private var px = 0f; private var py = 0f; private var x = 0f; private var y = 0f; private var d = 0f; private var v = 0f; private var on = false; private val R = 86f
    private val dark = lerp(s.c.bg, Color.Black, .62f); private val lite = lerp(s.c.bg, Color.White, if (s.c.dark) .22f else .85f)
    override fun down(x: Float, y: Float) { px = x; py = y; if (abs(d) < .05f) { this.x = x; this.y = y }; on = true; fx.buzz(8); fx.tone(130f, .12f, .07f); fx.tone(98f, .2f, .05f, .02f) }
    override fun move(x: Float, y: Float) { px = x; py = y }
    override fun up() { on = false; fx.buzz(5); fx.tone(196f, .09f, .04f) }
    override fun step(dt: Float): Boolean { if (on) { x += (px - x) * min(1f, 14f * dt); y += (py - y) * min(1f, 14f * dt) }
        repeat(2) { v += (((if (on) 1f else 0f) - d) * (if (on) 300f else 240f) - v * (if (on) 24f else 8.5f)) * dt / 2; d += v * dt / 2 }; return on || abs(d) > .004f || abs(v) > .02f }
    override fun DrawScope.draw() {
        val a = abs(d).coerceAtMost(1.2f); if (a < .004f) return; val up = if (d > 0) dark else lite; val dn = if (d > 0) lite else dark; val o = Offset(x, y)
        // тінь згори ліворуч, світло знизу праворуч — вм'ятина; край м'який, тому дві півкулі зі зсувом
        fun rim(dx: Float, c: Color, k: Float) = drawCircle(Brush.radialGradient(0f to c.copy(alpha = 0f), .45f to c.copy(alpha = (k * .35f * a).coerceIn(0f, 1f)), .78f to c.copy(alpha = (k * a).coerceIn(0f, 1f)), 1f to c.copy(alpha = 0f), center = o + Offset(dx, dx * 1.15f), radius = R), R, o + Offset(dx, dx * 1.15f))
        rim(-9f, up, .30f); rim(9f, dn, .26f); halo(x, y, R * .8f, up, .16f * a)
    }
}

/** Крапля кольору: тягнеться від краю, відривається й повертається. */
internal class ColorDrop(s: Space) : Life(s) {
    private val C = s.c.accent; private var px = 0f; private var py = 0f; private var on = false; private var x = -18f; private var y = 170f; private var vx = 0f; private var vy = 0f
    private var side = -1; private var free = false; private var base = 0f; private var bv = 0f; private var by = 170f
    private val rest get() = if (side < 0) x < 4f else x > W - 4f
    override fun wants(x: Float, y: Float) = !rest && hypot(x - this.x, y - this.y) < 40f || x < 62f || x > W - 62f
    override fun down(x: Float, y: Float) { if (!free && rest) { side = if (x < W / 2) -1 else 1; this.x = if (side < 0) -18f else W + 18f; this.y = y; by = y; vx = 0f; vy = 0f }; px = x; py = y; on = true; fx.buzz(6); fx.tone(262f, .12f, .045f) }
    override fun move(x: Float, y: Float) { px = x; py = y }
    override fun up() { on = false }
    override fun step(dt: Float): Boolean {
        val edge = if (side < 0) 0f else W; val home = if (side < 0) -18f else W + 18f
        if (on && !free && abs(x - edge) > 176f) { free = true; fx.buzz(12); fx.tone(523f, .1f, .04f); fx.tone(784f, .14f, .03f, .05f); bv = -9f }
        val tx = if (on) px else home; val ty = if (on) py else y; val k = if (on) (if (free) 210f else 120f) else if (free) 70f else 190f; val c = if (on) (if (free) 19f else 15f) else if (free) 7f else 11f
        vx += ((tx - x) * k - vx * c) * dt; vy += ((ty - y) * k - vy * c) * dt; x += vx * dt; y += vy * dt; if (!free) by += (y - by) * min(1f, 9f * dt)
        bv += (-base * 210f - bv * 7.5f) * dt; base += bv * dt
        if (!on && free && (if (side < 0) x < 12f else x > W - 12f)) { free = false; by = y; bv = 12f; vx *= .3f; fx.buzz(10); fx.tone(196f, .16f, .06f); fx.tone(147f, .2f, .04f, .03f) }
        return on || abs(x - home) > .3f || abs(vx) > 2f || abs(base) > .02f || abs(bv) > .1f
    }
    private val p = Path()
    override fun DrawScope.draw() {
        val edge = if (side < 0) 0f else W; val s = -side.toFloat(); val d = (x - edge) * s; val r = 21f * if (free) 1f else (1.06f - d / 700f).coerceIn(.8f, 1.06f); val wob = base * 9f; p.reset()
        if (!free && d > -17f) { val h = (62f - d * .2f).coerceIn(17f, 62f) + wob; val n = (r * (1 - d / 205f)).coerceIn(2.2f, r); val m = mix(by, y, .5f)
            p.moveTo(edge - s * 2, by - h); p.cubicTo(edge + s * d * .2f, by - h * .45f, edge + s * d * .52f, m - n, x - s * r * .3f, y - r * .95f); p.lineTo(x - s * r * .3f, y + r * .95f)
            p.cubicTo(edge + s * d * .52f, m + n, edge + s * d * .2f, by + h * .45f, edge - s * 2, by + h); p.close(); drawPath(p, C) }
        else if (abs(wob) > .4f) { p.moveTo(edge - s * 2, by - 52); p.quadraticTo(edge + s * abs(wob) * 2.2f, by, edge - s * 2, by + 52); p.close(); drawPath(p, C) }
        if (d > -20f) { val q = (hypot(vx, vy) / 1500f).coerceIn(0f, .28f); translate(x, y) { rotate(atan2(vy, vx) * 180f / PI.toFloat(), Offset.Zero) { scale(1 + q, 1 - q * .7f, Offset.Zero) { drawCircle(C, r, Offset.Zero) } } } }
    }
}

// ================= Обрій =================

/** Озеро, якого можна торкнутися: кола на воді, сонячна доріжка ламається й збирається (design/proto/fx2.html). */
internal class LakeWater(s: Space) : Life(s) {
    private class R(val x: Float, val y: Float) { var t = 0f }
    private val z = ArrayList<R>(); private var since = 9f; val water = H * .73f
    override fun wants(x: Float, y: Float) = y > water + 3f
    private fun drop(x: Float, y: Float, strong: Boolean) { if (!strong && since < .092f || y < water) return; since = 0f; if (z.size >= 3) z.removeAt(0); z += R(x, y); if (strong) { fx.buzz(7); fx.tone(494f, .29f, .03f); fx.tone(740f, .34f, .02f, .06f) } }
    override fun down(x: Float, y: Float) = drop(x, y, true)
    override fun move(x: Float, y: Float) = drop(x, y, false)
    override fun step(dt: Float): Boolean { since += dt; for (q in z) q.t += dt / 1.5f; z.removeAll { it.t >= 1f }; return z.isNotEmpty() }
    /** На скільки зсунуто відблиск у точці. */
    fun bend(x: Float, y: Float): Float { var d = 0f; for (q in z) { val k = hypot(x - q.x, (y - q.y) * 2.65f) - q.t * 285f; d += cos(k * .21f) * exp(-abs(k) / 47f) * (1 - q.t) }; return d }
    override fun DrawScope.draw() = clipRect(0f, water, W, H) {
        for (q in z) for (i in 0..2) { val f = q.t - i * .086f; if (f <= 0f) continue; val r = 285f * f
            drawOval(Color(0xFFFFEBD3).copy(alpha = (sq(max(0f, 1 - f - i * .086f)) * .86f).coerceIn(0f, 1f)), Offset(q.x - r, q.y - r * .38f), Size(r * 2, r * .76f), style = Stroke(1.65f - i * .35f)) }
    }
}
