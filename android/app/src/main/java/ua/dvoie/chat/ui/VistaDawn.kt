package ua.dvoie.chat.ui

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** «Сяйво», світле: ранок над пагорбами. Повітряні кулі пливуть і погойдуються, хмари тануть, лаванда хилиться від вітру, поволі міняється світло. */
internal class DawnVista(c: ChatColors) : Vista(c) {
    private val r = Random(41); private var y0 = 0f
    private class Light(val sky: List<Color>, val hills: List<Color>, val sun: Color, val glow: Color, val air: Color)
    private fun hx(vararg v: Long) = v.map { Color(0xFF000000 or it) }
    private val morning = Light(hx(0xC9D8FF, 0xDCD6FB, 0xF6D3E3, 0xFFE3CC), hx(0xCFC3EA, 0xB5A9DE, 0x9A92CE, 0x8379BC), Color(0xFFFFF6DE), Color(0xFFFFC9A2), Color(0xFFFFEFF6))
    private val noon = Light(hx(0xAFD2FF, 0xC9E2FF, 0xE2F0FF, 0xF7FAFF), hx(0xBCD0F0, 0xA2BBE6, 0x89A3D8, 0x7488C6), Color(0xFFFFFFFF), Color(0xFFFFF3C9), Color(0xFFF4FAFF))
    private val evening = Light(hx(0xC7BBF6, 0xDDBFF0, 0xF9C3D6, 0xFFD8B4), hx(0xD6B4DE, 0xB99ACF, 0x9A82C2, 0x7D6CB2), Color(0xFFFFF0CF), Color(0xFFFFB08C), Color(0xFFFFDDE6))
    private val day = listOf(0f to evening, .16f to evening, .34f to noon, .60f to noon, .74f to morning, .90f to morning)
    private lateinit var hills: List<Sheet>; private lateinit var balloons: List<Sheet>; private lateinit var cover: Brush
    private class Fly(val x: Float, val y: Float, val s: Float, val v: Float, val f: Float)
    private val flies = listOf(Fly(292f, .30f, 1f, 3.1f, 0f), Fly(96f, .235f, .58f, 2.2f, 2f), Fly(188f, .40f, .40f, 1.6f, 4f), Fly(352f, .165f, .34f, 1.3f, 1f), Fly(36f, .43f, .27f, 1.1f, 5f))
    private class Cloud(val x: Float, val y: Float, val w: Float, val v: Float, val a: Float)
    private val clouds = List(9) { i -> Cloud(i * 88f + r.nextFloat() * 50f, .11f + r.nextFloat() * .40f, 74f + r.nextFloat() * 90f, 3f + r.nextFloat() * 5f, .60f + r.nextFloat() * .35f) }
    private val flock = Flock(61, 19f, 15f, 4.6f, 7f, .26f, .60f)
    /** Колоски при самому низі: x, зріст, фаза, розмір. */
    private val spikes = List(26) { i -> floatArrayOf(-12f + i * 17f + r.nextFloat() * 10f, 84f + r.nextFloat() * 74f, r.nextFloat() * 6.28f, .85f + r.nextFloat() * .4f) }.sortedByDescending { it[1] }

    override fun CacheDrawScope.build() {
        y0 = H * .62f; cover = veil(.30f, .12f, .22f, .55f); val b = Color.White
        fun hill(y: Float, tall: Float, p: Path, low: Float) = sheet(y - tall, y + 60f) { drawPath(p, Brush.verticalGradient(0f to b, .55f to b, 1f to b.copy(alpha = low), startY = y - tall, endY = y + 58f)) }
        hills = listOf(
            hill(y0 - 30f, 96f, ridge(y0 - 30f, 21, listOf(-.1f to 40f, .12f to 66f, .30f to 34f, .48f to 58f, .66f to 82f, .82f to 48f, 1.1f to 70f), .7f, floor = y0 + 28f), .15f),
            hill(y0 + 6f, 92f, ridge(y0 + 6f, 22, listOf(-.1f to 74f, .14f to 52f, .34f to 66f, .52f to 30f, .72f to 46f, .90f to 72f, 1.1f to 58f), .5f, floor = y0 + 64f), .2f),
            hill(y0 + 48f, 90f, ridge(y0 + 48f, 23, listOf(-.1f to 34f, .16f to 60f, .40f to 40f, .62f to 62f, .84f to 36f, 1.1f to 60f), .4f, 11f, floor = y0 + 106f), .55f),
            sheet(y0 + 40f, H + 30f) { field() },
        )
        balloons = listOf(listOf(0xFFFF8A7A, 0xFFFFD9A0, 0xFFFFF4E2), listOf(0xFF7C6BF0, 0xFFB9A8FF, 0xFFF0EBFF), listOf(0xFF46BFA6, 0xFFA8E6D0, 0xFFF1FFF8), listOf(0xFFFFB648, 0xFFFFE09A, 0xFFFFF8E4), listOf(0xFFF06FA8, 0xFFFFC0DC, 0xFFFFF0F7)).map { q -> sheet(-64f, 72f, -48f, 48f) { balloon(q.map { Color(it) }) } }
    }
    /** Лавандове поле: ряди кущиків сходяться до обрію, ближчі більші й із колосками. Малюється раз. Кущики в ряду однакові завбільшки, тож ряд лягає вісьмома командами ([Many]), а не кожен кущик десятьма: через них чат відкривався з ривком (31.12.2026). */
    private fun DrawScope.field() { val q = Random(17); val vx = 226f; val vy = y0 + 54f; val low = H + 34f
        val ground = Path().apply { moveTo(-EDGE, y0 + 92f); cubicTo(90f, y0 + 54f, 200f, y0 + 74f, 280f, y0 + 92f); cubicTo(340f, y0 + 104f, 380f, y0 + 88f, 400f + EDGE, y0 + 78f); lineTo(400f + EDGE, H + 30f); lineTo(-EDGE, H + 30f); close() }
        clipPath(ground) { drawRect(Brush.verticalGradient(0f to Color(0xFFA79FDB), .30f to Color(0xFF7F78BE), 1f to Color(0xFF4F4A8C), startY = y0 + 54f, endY = H), Offset(-EDGE, y0 + 40f), Size(400f + EDGE * 2, H))
            val cv = drawContext.canvas.nativeCanvas; val shade = Many(); val bush = List(3) { Many() }; val top = List(2) { Many() }; val buds = List(3) { Many() }
            var y = y0 + 60f
            while (y < low) { val s = (y - vy) / (low - vy); val rad = 1.6f + 21f * s; val n = if (s < .16f) 0 else if (s < .4f) 4 else 7
                val far = lerp(Color(0xFF6A4FC4), Color(0xFF9C8FDC), soft(1f - s * 2.6f)); val lit = lerp(Color(0xFFB08CFF), Color(0xFFC4B8F2), soft(1f - s * 2.6f))
                for (i in -26..26) { val x = vx + i * 66f * s + (q.nextFloat() - .5f) * rad * .5f; val dy = (q.nextFloat() - .5f) * rad * .4f; if (x < -EDGE - rad || x > 400f + EDGE + rad) continue
                    val g = q.nextFloat(); shade.add(x + rad * .05f, y + dy + rad * .2f); bush[(g * 3f).toInt().coerceAtMost(2)].add(x, y + dy - rad * .2f); top[if (g < .5f) 0 else 1].add(x - rad * .115f, y + dy - rad * .56f)
                    for (j in 0 until n) { val e = (j + .5f) / n * 2 - 1; val h = rad * (.62f + .45f * q.nextFloat()) * (1.1f - .45f * e * e); val x0 = x + e * rad * .82f; val yb = y + dy - rad * (.78f - .42f * e * e); buds[if ((j + i) % 3 == 0) 0 else if (j % 2 == 0) 1 else 2].run { add(x0, yb); add(x0 + e * rad * .20f, yb - h) } } }
                shade.ovals(cv, rad * 2.3f, rad * 1.1f, Color(0xFF2E2468), .34f); for ((k, b) in bush.withIndex()) b.ovals(cv, rad * 2f, rad * 1.5f, lerp(far, lit, .04f + .07f * k), 1f); for ((k, b) in top.withIndex()) b.ovals(cv, rad * 1.25f, rad * .72f, lit, .34f + .08f * k)
                buds[0].lines(cv, rad * .17f, Color(0xFFD3BEFF), .85f); buds[1].lines(cv, rad * .17f, lit, .85f); buds[2].lines(cv, rad * .17f, Color(0xFF8A66E8), .85f)
                y += 1.8f + 12.5f * s }
        } }
    /** Куля: клини, тінь праворуч, стропи й кошик із двома. */
    private fun DrawScope.balloon(q: List<Color>) = scale(44f, 44f, Offset.Zero) {
        fun skin(w: Float) = Path().apply { moveTo(0f, -1.36f); cubicTo(.72f * w, -1.36f, w, -.82f, w, -.42f); cubicTo(w, .08f, .46f * w, .50f, .22f * w, .82f); lineTo(-.22f * w, .82f); cubicTo(-.46f * w, .50f, -w, .08f, -w, -.42f); cubicTo(-w, -.82f, -.72f * w, -1.36f, 0f, -1.36f); close() }
        for ((i, w) in listOf(1f, .74f, .46f, .16f).withIndex()) drawPath(skin(w), q[if (i % 2 == 0) 0 else 1])
        clipPath(skin(1f)) { drawRect(q[2], Offset(-1f, -.50f), Size(2f, .13f), alpha = .85f); drawRect(q[2], Offset(-1f, -.30f), Size(2f, .05f), alpha = .7f)
            drawRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = .34f), .38f to Color.White.copy(alpha = .06f), .62f to Color.Transparent, 1f to Color(0xFF3B2A78).copy(alpha = .30f), startX = -1f, endX = 1f), Offset(-1f, -1.4f), Size(2f, 2.3f)) }
        for (x in listOf(-1f, -.35f, .35f, 1f)) drawLine(Color(0xFF5A4A86), Offset(x * .21f, .82f), Offset(x * .15f, 1.16f), .016f)
        drawRoundRect(Color(0xFF9A6A48), Offset(-.17f, 1.15f), Size(.34f, .24f), CornerRadius(.05f)); drawRoundRect(Color(0xFF7A4F33), Offset(-.19f, 1.13f), Size(.38f, .055f), CornerRadius(.03f))
        for ((x, k) in listOf(-.075f to Color(0xFF3D2F63), .075f to Color(0xFF54407F))) { drawCircle(k, .052f, Offset(x, 1.03f)); drawRoundRect(k, Offset(x - .055f, 1.075f), Size(.11f, .07f), CornerRadius(.03f)) }
    }

    private var painted = -1; private lateinit var sky: Brush; private var tint = emptyList<Color>(); private var sun = Color.White; private var glow = Color.White; private var mist = Color.White
    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val p = VistaDay.hour(t); val wind = 1f + k.gust * 1.8f; val tw = k.windy(1.8f)
        if (painted < 0 || ++painted > 9) { painted = 0; val i = day.indexOfLast { it.first <= p }.coerceAtLeast(0); val a = day[i]; val b = day.getOrNull(i + 1) ?: (1f to day[0].second); val f = soft((p - a.first) / (b.first - a.first)); val x = a.second; val y = b.second
            val s = x.sky.indices.map { lerp(x.sky[it], y.sky[it], f) }; sky = Brush.verticalGradient(0f to s[0], .35f to s[1], .70f to s[2], 1f to s[3], endY = (y0 + 20f) * u); tint = x.hills.indices.map { lerp(x.hills[it], y.hills[it], f) }; sun = lerp(x.sun, y.sun, f); glow = lerp(x.glow, y.glow, f); mist = lerp(s[3], Color.White, .55f); hills.forEachIndexed { n, h -> if (n < 3) h.tint(tint[n]) else h.light(lerp(x.air, y.air, f)) } }
        drawRect(sky)
        val up = keyed(p, floatArrayOf(0f, 96f, .14f, 22f, .30f, 250f, .52f, 330f, .66f, 16f, .86f, 104f)); val sx = keyed(p, floatArrayOf(0f, 104f, .14f, 88f, .30f, 210f, .52f, 236f, .66f, 300f, .86f, 270f)) + side * 2f; val sy = y0 - 40f - up + pan * 3f; val beat = 1f + .05f * sin(t * .8f)
        Soft.dot.on(this, u, glow).apply { put(sx, sy, 330f * beat, 330f * beat, .62f); put(sx, sy, 150f * beat, 150f * beat, .55f) }; drawCircle(sun, 25f * u, Offset(sx * u, sy * u))
        // хмари: кілька клубів укупі, знизу тінь
        for ((i, s) in clouds.withIndex()) { val x = fract((s.x + tw * s.v) / 800f) * 800f - 200f + side * (3f + i % 3); val y = s.y * H + pan * (4f + i % 3) + 3f * sin(t * .22f + i); val shade = Soft.smoke.on(this, u, lerp(tint[0], Color.White, .35f)); shade.put(x + 4f, y + s.w * .07f, s.w * 1.15f, s.w * .36f, s.a * .55f); val puff = Soft.smoke.on(this, u, Color.White); puff.put(x, y, s.w * 1.1f, s.w * .40f, s.a); puff.put(x - s.w * .22f, y - s.w * .05f, s.w * .6f, s.w * .36f, s.a * .9f); puff.put(x + s.w * .20f, y - s.w * .08f, s.w * .7f, s.w * .42f, s.a * .9f) }
        flock.draw(this, t, u, H, pan, lerp(tint[3], Color.Black, .15f), .55f, 1.1f)
        put(hills[0], side * 3f, pan * 5f); cast(tw, u, y0 - 34f, side * 3f, pan * 5f, 0); fog(t, u, y0 - 24f, side * 4f, pan * 6f, 0); put(hills[1], side * 6f, pan * 8f); cast(tw, u, y0 - 4f, side * 6f, pan * 8f, 1); fog(t, u, y0 + 22f, side * 7f, pan * 9f, 1)
        for (i in flies.indices.reversed()) { val b = flies[i]; val x = fract((b.x + 70f + tw * b.v) / 540f) * 540f - 70f + side * (5f + 14f * b.s); val y = b.y * H + 15f * b.s * sin(t * .23f + b.f) + 6f * sin(t * .09f + b.f * 2f) + pan * (6f + 18f * b.s)
            val fire = max(0f, sin(t * .55f + b.f * 3f) - .72f) / .28f; if (fire > .02f) Soft.dot.on(this, u, Color(0xFFFFC46A)).put(x, y + 36f * b.s, 52f * b.s, 60f * b.s, .8f * fire); put(balloons[i], x * 1f, y, 3.4f * sin(t * .5f + b.f) + 5f * k.pan, b.s) }
        put(hills[2], side * 10f, pan * 12f); fog(t, u, y0 + 72f, side * 11f, pan * 13f, 2); put(hills[3], side * 15f, pan * 17f); lavender(t, tw, u, side, pan, wind)
        drawRect(cover)
    }
    /** Тіні хмар біжать пагорбами: середина краєвиду теж жива. */
    private fun DrawScope.cast(t: Float, u: Float, y: Float, dx: Float, dy: Float, n: Int) { val s = Soft.dot.on(this, u, lerp(tint[2], Color(0xFF2C2360), .45f)); for (i in 0..1) { val x = fract(i * .52f + n * .23f + t * (.022f + .007f * n)) * 700f - 150f + dx; s.put(x, y + dy + 6f * i, 176f, 40f, .40f) } }
    /** Туман у долинах: рівна пелена, а нею тягнуться пасма — видно, що він пливе. */
    private fun DrawScope.fog(t: Float, u: Float, y: Float, dx: Float, dy: Float, n: Int) { val s = Soft.dot.on(this, u, mist); for (i in 0..2) s.put(fract(i * .36f + n * .13f + t * (.008f + .003f * n)) * 660f - 130f + dx, y + dy + 5f * sin(t * .3f + i + n), 290f, 44f, .50f)
        val f = Soft.fume.on(this, u, mist); for (i in 0..3) { val z = .7f + .15f * ((i * 3 + n) % 4); f.put(fract(i * .26f + n * .11f + t * (.020f + .005f * ((i + n) % 3))) * 620f - 110f + dx, y - 7f + dy + 6f * sin(t * .34f + i * 2f + n), 190f * z, 46f * z, .85f) } }
    /** Вітер над полем: смуги світла біжать рядами, а при самому низі хитаються великі колоски. */
    private val stem = Path(); private val dark = Path(); private val pale = Path()
    private fun DrawScope.lavender(t: Float, tw: Float, u: Float, side: Float, pan: Float, wind: Float) {
        val s = Soft.dot.on(this, u, Color(0xFFE9DCFF), add = true); for (i in 0..4) { val z = .12f + .19f * i; val x = fract(i * .37f + tw * (.020f + .014f * z)) * 760f - 180f; s.put(x + side * 15f, y0 + 88f + (H - y0 - 96f) * z + 6f * sin(t * .5f + i) + pan * 17f, 170f + 150f * z, 26f + 40f * z, .22f) }
        inUnits { stem.rewind(); dark.rewind(); pale.rewind(); val y1 = H + 8f + pan * 24f
            for (q in spikes) { val h = q[1]; val x = q[0] + side * 22f; val d = h * .13f * wind * (sin(t * 1.15f - x * .018f + q[2] * .2f) + .35f * sin(t * 2.6f + q[2])); val z = q[3]
                stem.moveTo(x, y1); stem.quadraticTo(x + d * .15f, y1 - h * .55f, x + d, y1 - h)
                for (j in 0..7) { val v = 1f - j * 7.2f * z / h; val cx = x + d * v * v; val cy = y1 - h * v; val w = (1.5f + 1.05f * j - .11f * j * j) * z * 1.5f; dark.moveTo(cx, cy); dark.lineTo(cx - w, cy - 3.6f * z); pale.moveTo(cx, cy); pale.lineTo(cx + w, cy - 3.6f * z) } }
            drawPath(stem, Color(0xFF55808A), style = Stroke(1.5f, cap = StrokeCap.Round)); drawPath(dark, Color(0xFF6D47CF), style = Stroke(4.6f, cap = StrokeCap.Round)); drawPath(pale, Color(0xFFA37CF5), style = Stroke(4.4f, cap = StrokeCap.Round)) }
    }
}
