package ua.dvoie.chat.ui

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// ================= Обрій: озеро, доба за п'ять хвилин =================

private class Hour(val sky: List<Color>, val water: List<Color>, val hills: List<Color>, val disc: List<Color>, val halo: Color, val spark: Color, val stars: Float, val glow: Float)
private fun hx(vararg v: Long) = v.map { Color(0xFF000000 or it) }
/** Кольори заходу — з банера Google Play, решта годин — до нього. */
private val SUNSET = Hour(hx(0x101531, 0x303477, 0x7358AB, 0xE782A4, 0xFFC393), hx(0xFB94A2, 0x9768A8, 0x564E99, 0x252C61, 0x101836), hx(0xAD729B, 0x73588C, 0x453E78, 0x2B2A60, 0x12173A), hx(0xFFFADD, 0xFFC598), Color(0xFFFF9C78), Color(0xFFFFE2C0), .55f, .95f)
private val NIGHT = Hour(hx(0x060919, 0x0C1230, 0x182250, 0x2A3874, 0x43538F), hx(0x44549A, 0x28346E, 0x182251, 0x0E1639, 0x070B20), hx(0x37427C, 0x28325F, 0x1B2448, 0x131A38, 0x090D22), hx(0xFAFBFF, 0xCBD6FF), Color(0xFF7F93EA), Color(0xFFD3DCFF), 1f, .62f)
private val DAWN = Hour(hx(0x171E45, 0x39478A, 0x8488C8, 0xF2AFBD, 0xFFDDB4), hx(0xF8BEBB, 0xA595C8, 0x5F6DAE, 0x2C3B74, 0x131C42), hx(0xAC91BA, 0x7F7AAE, 0x535C95, 0x343F72, 0x161E42), hx(0xFFF9E4, 0xFFDDAE), Color(0xFFFFB99A), Color(0xFFFFE9D2), .22f, .85f)
private val NOON = Hour(hx(0x142650, 0x24488A, 0x4A7ABD, 0x8DB3DA, 0xDCE6E8), hx(0xACCADF, 0x5F90C2, 0x35619C, 0x1C3B6E, 0x10254A), hx(0x8DA8CB, 0x617FAA, 0x42628F, 0x2B4770, 0x142849), hx(0xFFFFFF, 0xFFF3D0), Color(0xFFE6F2FF), Color(0xFFFFFFFF), 0f, .6f)
private val DAY = listOf(0f to SUNSET, .20f to SUNSET, .32f to NIGHT, .66f to NIGHT, .76f to DAWN, .82f to DAWN, .88f to NOON, .93f to NOON)
/** Висота світила над обрієм, одиниці. */
private val SUN_Y = floatArrayOf(0f, 128f, .10f, 82f, .24f, -52f, .69f, -52f, .78f, 96f, .90f, 330f)
private val MOON_Y = floatArrayOf(.25f, -40f, .36f, 210f, .50f, 318f, .62f, 220f, .71f, -44f)

internal class LakeVista(c: ChatColors) : Vista(c) {
    private var y0 = 0f; private lateinit var hills: List<Sheet>; private lateinit var wet: List<Sheet>; private lateinit var near: Sheet; private lateinit var two: Sheet; private lateinit var trees: Sheet
    private class Dash(val s: Float, val u: Float, val l: Float, val f: Float, val w: Float)
    private val r = Random(31)
    private val glints = List(190) { Dash(r.nextFloat(), (r.nextFloat() + r.nextFloat() - 1f), .4f + r.nextFloat(), r.nextFloat() * 6.28f, .7f + r.nextFloat() * 1.9f) }
    private val waves = List(64) { Dash(r.nextFloat(), r.nextFloat() * 2 - 1, .5f + r.nextFloat(), r.nextFloat() * 6.28f, .15f + r.nextFloat() * .5f) }
    private val stars = Stars(31, 86, 6)
    private class Cloud(val x: Float, val y: Float, val s: Float, val v: Float, val a: Float)
    private val clouds = List(17) { i -> Cloud(r.nextFloat() * 700f, .20f + .74f * r.nextFloat(), 1f + r.nextFloat() * 2.1f, 5f + r.nextFloat() * 8f, .14f + r.nextFloat() * .18f) }
    private val motes = List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), .7f + r.nextFloat() * 1.5f, r.nextFloat() * 6.28f, .5f + r.nextFloat()) }
    private val strip = Path().apply { moveTo(0f, 0f); quadraticTo(35f, -4.4f, 122f, 0f); quadraticTo(22f, 3.2f, 0f, 0f) }
    private val line = Dashes()

    override fun CacheDrawScope.build() {
        y0 = H * .585f; val b = Color.White
        // підніжжя трохи тане — крізь нього світить обрій, і кожен наступний хребет відступає в імлу
        fun fog(p: Path, tall: Float, low: Float): DrawScope.() -> Unit = { drawPath(p, Brush.verticalGradient(0f to b, .35f to b, 1f to b.copy(alpha = low), startY = y0 - tall, endY = y0)) }
        hills = listOf(
            sheet(y0 - 130f, y0) { fog(ridge(y0, 11, listOf(-.1f to 64f, .08f to 82f, .20f to 58f, .33f to 78f, .46f to 46f, .57f to 66f, .70f to 42f, .82f to 74f, .93f to 104f, 1.1f to 112f)), 120f, .52f)() },
            sheet(y0 - 100f, y0) { fog(ridge(y0, 12, listOf(-.1f to 66f, .10f to 48f, .20f to 62f, .33f to 36f, .45f to 24f, .57f to 44f, .69f to 32f, .80f to 18f, .90f to 38f, 1.1f to 74f)), 90f, .7f)() },
            sheet(y0 - 90f, y0 + 6f) { drawPath(ridge(y0 + 3f, 13, listOf(-.1f to 62f, .06f to 50f, .18f to 30f, .30f to 14f, .42f to 0f, .74f to 0f, .84f to 12f, .93f to 28f, 1.1f to 44f), wood = 13f, floor = y0 + 3f), b) },
            sheet(y0 - 80f, y0 + 34f) { drawPath(ridge(y0 + 30f, 14, listOf(-.1f to 66f, .05f to 47f, .16f to 24f, .27f to 7f, .33f to 0f, .87f to 0f, .93f to 12f, 1.1f to 38f), wood = 24f, floor = y0 + 30f), b) },
        )
        wet = hills.map { ghost(it, .58f) }   // відбиття у воді
        val shore = Path().apply {   // берег, на ньому ліс
            moveTo(-24f, y0 + 168f); quadraticTo(70f, y0 + 176f, 168f, y0 + 214f); quadraticTo(236f, y0 + 240f, 300f, y0 + 268f); lineTo(300f, H + 30f); lineTo(-24f, H + 30f); close()
        }; val across = Path().apply {
            moveTo(424f, y0 + 150f); quadraticTo(366f, y0 + 178f, 330f, y0 + 214f); quadraticTo(296f, y0 + 248f, 256f, y0 + 268f); lineTo(256f, H + 30f); lineTo(424f, H + 30f); close()
        }
        val q = Random(5); val wood = Path().apply {
            listOf(-8f to 152f, 14f to 118f, 33f to 138f, 52f to 92f, 70f to 74f, 88f to 60f, 105f to 46f, 124f to 38f, 143f to 30f, 162f to 24f).forEach { (x, t) -> spruce(x, y0 + 178f + max(0f, x) * .2f, t * (.92f + q.nextFloat() * .16f), q) }
            listOf(412f to 128f, 394f to 96f, 377f to 72f, 360f to 48f).forEach { (x, t) -> spruce(x, y0 + 166f + (424f - x) * .5f, t, q) }
        }
        near = sheet(y0 + 140f, H + 30f) { drawPath(shore, b); drawPath(across, b) }
        trees = sheet(y0 + 10f, y0 + 236f) { drawPath(wood, b) }
        two = sheet(y0 + 92f, y0 + 270f, 170f) {   // місток і двоє — з банера
            translate(182f, y0 + 96f) { scale(.86f, .86f, Offset.Zero) { translate(-603f, -318f) {
                drawRect(Color(0xFF0F132E), Offset(603f, 412f), Size(421f, 10f)); drawRect(Color(0xFFEF9F9A), Offset(603f, 410f), Size(421f, 2f), alpha = .8f)
                for (x in listOf(617f, 692f, 809f)) drawRect(Color(0xFF101431), Offset(x, 420f), Size(9f, 62f))
                fun p(d: String) = PathParser().parsePathString(d).toPath()
                drawPath(p("M729 412 Q718 410 719 403L724 377Q724 358 737 355L739 347Q734 341 735 333Q737 322 748 322Q759 322 760 336Q760 345 754 349L755 354Q766 356 768 374L777 405L768 412Z"), Color(0xFF191935))
                drawPath(p("M738 345C729 336 735 322 745 322Q752 321 758 328Q746 322 740 330T738 345 M734 355Q721 359 723 382L726 367Z"), Color(0xFFFFB091))
                drawPath(p("M682 412Q676 408 684 400Q691 395 693 379Q695 367 704 363Q704 356 706 347Q710 335 720 337Q730 339 731 350Q730 362 736 366L748 403L743 411Z"), Color(0xFF17162F))
                drawPath(p("M704 365C699 355 710 332 722 338C704 334 709 358 704 365 M695 373L688 396L696 380Z"), Color(0xFFF8A788))
                drawPath(p("M725 365Q735 355 752 371L765 402L797 409L797 413H662Q674 408 687 402L711 379Z"), Color(0xFF10132D))
            } } }
        }
    }

    // кольори години: міняються поволі, тож перераховуємо їх раз на кілька кадрів
    private var painted = -1; private lateinit var sky: Brush; private lateinit var sea: Brush; private lateinit var disc: Brush; private var tint = emptyList<Color>()
    private var aura = Color.White; private var spark = Color.White; private var starry = 0f; private var glow = 0f; private var veil: Brush? = null; private lateinit var swell: Brush
    private fun hour(p: Float) {
        val i = DAY.indexOfLast { it.first <= p }.coerceAtLeast(0); val a = DAY[i]; val b = DAY.getOrNull(i + 1) ?: (1f to DAY[0].second); val f = soft((p - a.first) / (b.first - a.first)); val x = a.second; val y = b.second
        fun mixed(m: List<Color>, n: List<Color>) = m.indices.map { lerp(m[it], n[it], f) }
        val s = mixed(x.sky, y.sky); val w = mixed(x.water, y.water)
        sky = Brush.verticalGradient(0f to s[0], .25f to s[1], .52f to s[2], .80f to s[3], 1f to s[4], startY = 0f, endY = y0 * px)
        sea = Brush.verticalGradient(0f to w[0], .16f to w[1], .38f to w[2], .70f to w[3], 1f to w[4], startY = y0 * px, endY = H * px)
        disc = Brush.verticalGradient(mixed(x.disc, y.disc), startY = -1f, endY = 1f); tint = mixed(x.hills, y.hills)
        aura = lerp(x.halo, y.halo, f); spark = lerp(x.spark, y.spark, f); swell = Brush.verticalGradient(0f to spark.copy(alpha = 0f), .62f to spark, .70f to spark.copy(alpha = .35f), 1f to spark.copy(alpha = 0f), startY = 0f, endY = 1f); starry = mix(x.stars, y.stars, f); glow = mix(x.glow, y.glow, f)
        hills.forEachIndexed { n, h -> h.l.colorFilter = ColorFilter.tint(tint[n]) }; near.l.colorFilter = ColorFilter.tint(tint[4]); trees.l.colorFilter = ColorFilter.tint(lerp(tint[4], Color.Black, .12f))
        if (veil == null) veil = veil(.34f, .16f, .24f, .56f)
    }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val p = VistaDay.hour(t); if (painted < 0 || ++painted > 9) { painted = 0; hour(p) }
        val u = px; val pan = k.pan; val side = k.side; val wind = 1f + k.gust * 1.6f
        drawRect(sky, size = Size(size.width, y0 * u))
        // зорі миготять кожна по-своєму
        if (starry > .02f) {
            stars.draw(this, t, u, y0 * .72f, side * 1.5f, pan * 2f, spark, starry)
            meteor(t, spark, if (starry > .3f) starry else 0f, 8f, y0 * .28f)
        }
        // світило: уночі місяць, решту доби сонце; сяйво дихає
        val sunY = keyed(p, SUN_Y); val moonY = keyed(p, MOON_Y); val breath = 1f + .09f * sin(t * .8f)
        clipRect(0f, 0f, size.width, y0 * u) {
            fun orb(x: Float, up: Float, r: Float, rays: Float) { if (up < -r) return; val at = Offset((x + side * 2f) * u, (y0 - up + pan * 4f) * u); val seen = soft((up + r) / (r * 2)); val big = r * 5.6f * breath * u
                drawCircle(Brush.radialGradient(0f to aura.copy(alpha = .66f * glow * seen), .32f to aura.copy(alpha = .32f * glow * seen), 1f to aura.copy(alpha = 0f), center = at, radius = big), big, at)
                if (rays > .01f) withTransform({ translate(at.x, at.y); rotate(t * 1.5f, Offset.Zero) }) { beams.rewind(); for (i in 0 until 11) { val a0 = i * 32.7f + 7f * sin(t * .23f + i * 2f); val w = 4.5f + 2.6f * sin(t * .37f + i); beams.moveTo(0f, 0f); for (g in floatArrayOf(a0 - w, a0 + w)) { val f = g * PI.toFloat() / 180f; beams.lineTo(cos(f) * 460f * u, sin(f) * 460f * u) }; beams.close() }
                    drawPath(beams, Brush.radialGradient(0f to spark.copy(alpha = .20f * rays * seen), .5f to spark.copy(alpha = .07f * rays * seen), 1f to spark.copy(alpha = 0f), center = Offset.Zero, radius = 460f * u)) }
                withTransform({ translate(at.x, at.y); scale(r * u, r * u, Offset.Zero) }) { drawCircle(disc, 1f, Offset.Zero) } }
            orb(262f, sunY, 47f, glow); orb(132f, moonY, 30f, 0f)
            // хмари пливуть; гортають — вітер свіжішає
            for (s in clouds) { val x = fract((s.x + t * s.v) / 700f) * 700f - 200f; withTransform({ translate((x + side * 4f) * u, (s.y * y0 + pan * 3f) * u); scale(s.s * u, s.s * u, Offset.Zero) }) { drawPath(strip, spark, alpha = s.a * (.55f + .45f * glow)) } }
        }
        flock.draw(this, t, u, y0, pan, lerp(tint[2], Color.Black, .2f), .85f * (1f - starry.pow(2f)), 1.1f)
        val dy = floatArrayOf(4f, 6f, 9f, 13f)
        clipRect(0f, 0f, size.width, (y0 + 1f) * u) { put(hills[0], side * 4f, pan * dy[0]); put(hills[1], side * 7f, pan * dy[1]) }
        // вода: віддзеркалення гір, сонячна доріжка, брижі назустріч
        drawRect(sea, Offset(0f, y0 * u), Size(size.width, (H - y0) * u))
        clipRect(0f, y0 * u, size.width, size.height) {
            withTransform({ scale(1f, -.42f, Offset(0f, y0 * u)) }) { for (i in 0..1) put(wet[i], side * (4f + i * 3f) + sin(t * 1.1f + i) * 1.4f, pan * dy[i]) }
            val sun = sunY > -47f; val x0 = (if (sun) 262f else 132f) + side * 2f; val up = if (sun) sunY else moonY; val r0 = if (sun) 47f else 30f; val bright = soft((up + r0 * 1.3f) / (r0 * 2f)) * (.55f + .45f * glow)
            // хвилі котяться від обрію до берега: далеко тонкі, близько широкі
            for (i in 0 until 8) { val q = fract(i / 8f + t * .042f); val z = q.pow(1.7f); val tall = 3f + 34f * z; val y = y0 + (H * .94f - y0) * z + pan * (2f + 12f * z); withTransform({ translate(0f, y * u); scale(1f, tall * u, Offset.Zero) }) { drawRect(swell, size = Size(size.width, 1f), alpha = .20f * sin(PI.toFloat() * q) * (.45f + .55f * glow)) } }
            shimmer(k.windy(1.6f), u, x0, r0, bright, pan)
        }
        put(hills[2], side * 10f, pan * dy[2]); boat(t, u, pan, side); put(hills[3], side * 13f, pan * dy[3])
        put(near, side * 18f, pan * 20f)
        // ліс на вітрі: легкий нахил від землі
        val lean = (sin(t * .9f) * .011f + sin(t * 2.1f) * .005f) * wind; withTransform({ transform(Matrix().apply { values[4] = lean; values[12] = -lean * (y0 + 200f) * u }) }) { put(trees, side * 18f, pan * 20f) }
        put(two, side * 20f, pan * 22f + sin(t * .9f) * .6f)
        flies(t, u, pan); drift(k.windy(1.6f), u)
        drawRect(veil!!)
    }

    /** Доріжка під світилом і брижі по всьому озеру: рисочки пливуть до нас, дрібні далеко, довгі близько, і кожна спалахує сама. */
    private fun DrawScope.shimmer(t: Float, u: Float, x0: Float, r0: Float, bright: Float, pan: Float) {
        val deep = H * .97f - y0; line.on(this, spark)
        fun row(d: Dash, speed: Float) = fract(d.s + t * speed)
        for (d in waves) { val s = row(d, .021f); val z = s.pow(1.6f); val y = y0 + 4f + deep * z + pan * (2f + 12f * z); val l = (16f + 74f * z) * d.l; val x = 200f + d.u * 230f + sin(t * .5f + d.f) * 12f
            line.dash(x * u, y * u, l * u, (.6f + 1.5f * z) * u, .30f * sin(PI.toFloat() * s) * (.5f + .5f * sin(t * d.w * 2.6f + d.f))) }
        if (bright > .01f) for (d in glints) { val s = row(d, .026f); val z = s.pow(1.55f); val y = y0 + 2f + deep * z + pan * (2f + 12f * z); val wide = r0 * .82f + deep * z * .30f; val l = (5f + 34f * z) * d.l; val x = x0 + d.u * wide + sin(t * .5f + d.f) * (1f + 5f * z)
            val a = .95f * bright * (1f - sq(d.u)) * sin(PI.toFloat() * s.pow(.55f)).coerceAtLeast(0f) * sq(.5f + .5f * sin(t * d.w * 1.9f + d.f)); if (a < .02f) continue
            line.dash(x * u, y * u, l * u, (1f + 2.3f * z) * u, a) }
    }

    private val beams = Path()
    private val flock = Flock(17, 17f, 14f, 5.4f, 7.6f, .30f, .62f)

    /** Човен із ліхтарем пливе вздовж далекого берега: туди й назад. */
    private val hull = Path().apply { moveTo(-11f, -2.6f); quadraticTo(0f, 0f, 11f, -2.6f); quadraticTo(8f, 2.6f, 5f, 2.8f); lineTo(-5f, 2.8f); quadraticTo(-8f, 2.6f, -11f, -2.6f); moveTo(-3.4f, -1f); lineTo(-2.6f, -7f); quadraticTo(-1.4f, -9.6f, -.2f, -7f); lineTo(1f, -1f); close() }
    private fun DrawScope.boat(t: Float, u: Float, pan: Float, side: Float) {
        val leg = fract(t / 120f + .1f); val x = if (leg < .5f) mix(430f, -30f, soft(leg * 2f)) else mix(-30f, 430f, soft(leg * 2f - 1f)); val y = y0 + 46f + sin(t * 1.1f) * .7f + pan * 11f; val lamp = Color(0xFFFFD48A); val f = .8f + .2f * sin(t * 5.3f) * sin(t * 2.1f)
        withTransform({ translate((x + side * 11f) * u, y * u); scale(1.25f * u, 1.25f * u, Offset.Zero) }) {
            drawPath(hull, lerp(tint[3], Color.Black, .25f)); val l = Offset(if (leg < .5f) -9f else 9f, -8f); drawLine(lerp(tint[3], Color.Black, .25f), l + Offset(0f, 6f), l, .7f)
            drawCircle(Brush.radialGradient(0f to lamp.copy(alpha = .75f * f), 1f to lamp.copy(alpha = 0f), center = l, radius = 11f), 11f, l); drawCircle(lamp, 1.2f, l)
            for (i in 0..5) drawLine(lamp, Offset(l.x - 2.4f + i * .3f + sin(t * 3f + i) * 1.1f, 5f + i * 3.4f), Offset(l.x + 2.4f - i * .3f + sin(t * 3f + i) * 1.1f, 5f + i * 3.4f), 1f, StrokeCap.Round, alpha = (.55f - i * .085f) * f * (.6f + .4f * sin(t * 4f + i * 2f)))
        }
    }

    /** Світлячки між ялинами, коли смеркне. */
    private val bugs = List(13) { floatArrayOf(r.nextFloat() * 170f, 150f + r.nextFloat() * 90f, r.nextFloat() * 6.28f, .25f + r.nextFloat() * .4f) }
    private fun DrawScope.flies(t: Float, u: Float, pan: Float) { val dark = soft((starry - .4f) / .5f); if (dark < .02f) return
        for (b in bugs) { val at = Offset((b[0] + sin(t * b[3] + b[2]) * 17f + sin(t * b[3] * 2.3f) * 6f) * u, (y0 + b[1] + sin(t * b[3] * 1.4f + b[2] * 2f) * 11f + pan * 20f) * u); val a = dark * sq(max(0f, sin(t * b[3] * 2.6f + b[2]))); if (a > .02f) halo(at.x, at.y, 6.5f * u, Color(0xFFE9FF9A), .8f * a) } }

    /** Пушинки в повітрі: пливуть за вітром по всьому екрану й спалахують, коли ловлять світло. */
    private fun DrawScope.drift(t: Float, u: Float) { for (m in motes) { val x = fract(m[0] + t * .011f * m[4]) * 440f - 20f + sin(t * .6f + m[3]) * 14f; val y = fract(m[1] - t * .008f * m[4]) * (H + 40f) - 20f + sin(t * .8f + m[3] * 2f) * 9f
        val a = .10f + .55f * sq(.5f + .5f * sin(t * 1.1f * m[4] + m[3])); drawCircle(spark, m[2] * 2.6f * u, Offset(x * u, y * u), alpha = a * .16f); drawCircle(spark, m[2] * u, Offset(x * u, y * u), alpha = a) } }
}
