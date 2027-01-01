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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** «Бурбон»: вечір біля вікна, надворі дощ. Розмиті вогні міста й машин, краплі збігають склом, гойдається лампа, на стійці дві склянки й свічка. */
internal class BarVista(c: ChatColors) : Vista(c) {
    private val r = Random(19); private var y1 = 0f   // край стійки
    private class Glow(val x: Float, val y: Float, val s: Float, val c: Color, val f: Float, val w: Float, val a: Float)
    private val tones = listOf(0xFFFFB24A, 0xFFFF8A33, 0xFFFFD890, 0xFFE8622E, 0xFFFFC46B, 0xFF6FB7A8).map { Color(it) }
    private val lights = List(60) { i -> val deep = i / 60f; Glow(r.nextFloat() * 440f - 20f, .22f + .39f * (1 - sq(r.nextFloat())), 10f + 34f * deep * r.nextFloat() + 13f * deep, tones[if (r.nextFloat() < .05f) 5 else r.nextInt(5)], r.nextFloat() * 6.28f, .15f + r.nextFloat() * .7f, .22f + r.nextFloat() * .40f * (1.15f - deep * .7f)) }
    private val drops = List(58) { floatArrayOf(r.nextFloat() * 400f, r.nextFloat(), 1.8f + r.nextFloat() * r.nextFloat() * 4f, r.nextFloat(), .02f + r.nextFloat() * .035f) }
    private val runs = List(10) { floatArrayOf(r.nextFloat() * 380f + 10f, r.nextFloat(), 8f + r.nextFloat() * 9f, 2.3f + r.nextFloat() * 1.5f) }
    /** Гірлянда попід рамою: (x, провисання), теплі лампочки. */
    private val bulbs = List(12) { i -> val q = (i + .5f) / 12f; Offset(-14f + 282f * q, 30f * 4f * q * (1 - q)) } + List(6) { i -> val q = (i + .5f) / 6f; Offset(268f + 142f * q, 19f * 4f * q * (1 - q)) }
    private val dust = List(22) { floatArrayOf(r.nextFloat(), r.nextFloat(), .6f + r.nextFloat() * 1.2f, r.nextFloat() * 6.28f) }
    private lateinit var night: Brush; private lateinit var cover: Brush; private lateinit var town: Sheet; private lateinit var frame: Sheet; private lateinit var desk: Sheet; private lateinit var lamp: Sheet

    override fun CacheDrawScope.build() {
        y1 = H * .775f; cover = veil(.34f, .14f, .20f, .55f)
        night = Brush.verticalGradient(0f to Color(0xFF0D0805), .45f to Color(0xFF20130B), .78f to Color(0xFF3A2113), 1f to Color(0xFF24150C), endY = y1 * px)
        town = sheet(H * .18f, y1) { val q = Random(4); var x = -EDGE   // будинки за склом, мов у тумані
            while (x < 424f) { val w = 26f + q.nextFloat() * 44f; val h = H * (.14f + q.nextFloat() * .26f); drawRect(Brush.verticalGradient(0f to Color(0xFF1A0F08), 1f to Color(0xFF1A0F08).copy(alpha = .15f), startY = H * .62f - h, endY = H * .64f), Offset(x, H * .62f - h), Size(w - 3f, h)); x += w } }
        frame = sheet(0f, y1 + 6f) {   // рама: перемички з теплим краєм
            val wood = Color(0xFF120A05); for (x in listOf(-6f, 268f, 406f)) { drawRect(wood, Offset(x - 6f, 0f), Size(12f, y1 + 6f)); drawRect(Color(0xFFB87333), Offset(x + 5.2f, 0f), Size(.9f, y1), alpha = .38f) }
            drawRect(wood, Offset(-EDGE, H * .345f), Size(448f, 9f)); drawRect(Color(0xFFB87333), Offset(-EDGE, H * .345f + 8.4f), Size(448f, .8f), alpha = .30f) }
        desk = sheet(y1, H + 30f) { drawRect(Brush.verticalGradient(0f to Color(0xFF5A3419), .06f to Color(0xFF3E2412), 1f to Color(0xFF1B0F08), startY = y1, endY = H), Offset(-EDGE, y1), Size(448f, H + 30f - y1)); drawRect(Color(0xFFE0A050), Offset(-EDGE, y1), Size(448f, 1.1f), alpha = .55f)
            val q = Random(2); for (i in 0 until 26) { val y = y1 + 5f + sq(i / 26f) * (H - y1); val x = q.nextFloat() * 400f - 20f; drawLine(Color(0xFF120904), Offset(x, y), Offset(x + 40f + q.nextFloat() * 160f, y + q.nextFloat() * 1.4f - .7f), .5f + i * .03f, StrokeCap.Round, alpha = .34f) } }
        lamp = sheet(-4f, 196f, -42f, 42f) {   // точка підвісу — (0, 0)
            drawLine(Color(0xFF0B0603), Offset(0f, -4f), Offset(0f, 150f), 1.5f); drawRoundRect(Color(0xFF6B431C), Offset(-4.5f, 146f), Size(9f, 9f), CornerRadius(2f))
            val shade = Path().apply { moveTo(-7f, 154f); cubicTo(-12f, 160f, -31f, 166f, -36f, 186f); lineTo(36f, 186f); cubicTo(31f, 166f, 12f, 160f, 7f, 154f); close() }
            drawPath(shade, Brush.horizontalGradient(0f to Color(0xFF2A1608), .32f to Color(0xFF9C6426), .5f to Color(0xFFC98A3C), .72f to Color(0xFF6B4119), 1f to Color(0xFF1E0F05), startX = -36f, endX = 36f)); drawRect(Color(0xFFFFDC9A), Offset(-35f, 184.6f), Size(70f, 1.9f)); drawOval(Color(0xFFFFF0C8), Offset(-9f, 180f), Size(18f, 11f)) }
    }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val p = VistaDay.hour(t); val rain = keyed(p, floatArrayOf(0f, .55f, .18f, 1f, .42f, 1f, .60f, .35f, .85f, .75f))
        drawRect(night, size = Size(size.width, y1 * u)); put(town, side * 3f, pan * 4f)
        val haze = Soft.dot.on(this, u, Color(0xFFFF9A45)); haze.put(130f + side * 3f, H * .56f, 420f, 230f, .30f + .05f * sin(t * .3f)); haze.put(330f, H * .50f, 260f, 200f, .18f)
        // вогні міста: далекі дрібні, ближні великі; кожен поволі дихає й пливе
        for (g in lights) { val b = Soft.bokeh.on(this, u, g.c, add = true); val z = g.s / 40f; val x = fract((g.x + 20f + t * (.35f + z)) / 440f) * 440f - 20f + side * (4f + 12f * z); b.put(x, g.y * H + pan * (5f + 9f * z) + 3f * sin(t * .3f + g.f), g.s, g.s, g.a * (.55f + .45f * sin(t * g.w + g.f))) }
        cars(t, u, side, pan)
        // дощ надворі: косі тонкі сліди
        val fall = Soft.ray.on(this, u, Color(0xFFFFE2B5)); for (i in 0 until 26) { val q = fract(i * .381f + t * (.9f + .3f * fract(i * .7f))); if (fract(i * .618f) > rain) continue; fall.put(fract(i * .237f + floor(i * .381f + t * .9f) * .137f) * 420f - 10f - q * 14f, q * y1, 1.5f, 46f, .22f) }
        glass(t, u, rain, pan)
        put(frame, side * 9f, 0f); garland(t, u, side * 9f, 1f + k.gust * 2f)
        // лампа над стійкою
        val sway = (sin(t * .85f) * 2.3f + sin(t * 1.9f) * .5f) * (1f + k.gust) + side * 2.4f; val on = .92f + .05f * sin(t * 11f) * sin(t * 3.1f)
        withTransform({ translate((206f + side * 12f) * u, (84f + pan * 6f) * u); rotate(sway, Offset.Zero) }) { val s = Soft.cone.on(this, u, Color(0xFFFFC46B), add = true); s.put(0f, 150f + H * .29f, 400f, H * .58f, .46f * on) }
        put(lamp, 206f + side * 12f, 84f + pan * 6f, sway); val a = sway * 3.1416f / 180f; val lx = 206f + side * 12f - sin(a) * 186f; Soft.dot.on(this, u, Color(0xFFFFC777), add = true).put(lx, 84f + 186f + pan * 6f, 170f, 130f, .55f * on)
        val mote = Soft.dot.on(this, u, Color(0xFFFFE3AE)); for (m in dust) { val q = fract(m[1] - t * .012f * m[2]); val y = 275f + q * (y1 - 290f); mote.put(206f + (m[0] - .5f) * (70f + q * 240f) + 12f * sin(t * .4f + m[3]), y, 3.2f * m[2], 3.2f * m[2], .55f * (.4f + .6f * sin(t * .9f + m[3])).coerceAtLeast(0f)) }
        put(desk, side * 14f, pan * 16f); table(t, u, side * 14f, pan * 16f, sway, on)
        drawRect(cover)
    }
    /** Машини: білі фари туди, червоні вогні сюди; мокра дорога їх повторює. */
    private fun DrawScope.cars(t: Float, u: Float, side: Float, pan: Float) { val road = H * .635f + pan * 8f
        for (i in 0 until 7) { val white = i % 2 == 0; val q = fract(i * .29f + t * (.030f + .010f * fract(i * .57f))); val x = (if (white) 460f - 520f * q else -60f + 520f * q) + side * 8f; val b = Soft.bokeh.on(this, u, if (white) Color(0xFFFFEBC4) else Color(0xFFF0482C), add = true); val y = road + (if (white) 9f else 0f) + i % 3 * 4f; val s = if (white) 19f else 15f
            for (d in listOf(-10f, 10f)) b.put(x + d, y, s, s, .60f); val wet = Soft.dot.on(this, u, if (white) Color(0xFFFFD9A0) else Color(0xFFE0402A), add = true); wet.put(x, y + 46f, 54f, 120f, .30f) } }
    private val wire = Path()
    private fun DrawScope.garland(t: Float, u: Float, dx: Float, wind: Float) { val y = H * .345f + 8f; fun sway(o: Offset) = Offset(o.x + dx, y + o.y + .10f * o.y * sin(t * .9f + o.x * .02f) * wind)
        inUnits { wire.rewind(); wire.moveTo(-20f + dx, y); for ((i, b) in bulbs.withIndex()) { val o = sway(b); if (i == 12) { wire.lineTo(268f + dx, y) }; wire.lineTo(o.x, o.y) }; wire.lineTo(412f + dx, y); drawPath(wire, Color(0xFF0B0603), style = Stroke(1f)) }
        val halo = Soft.dot.on(this, u, Color(0xFFFFB24E), add = true); for ((i, b) in bulbs.withIndex()) { val o = sway(b); val g = .66f + .34f * sin(t * (.8f + .23f * (i % 5)) + i * 1.9f); halo.put(o.x, o.y + 4f, 34f, 34f, .55f * g); halo.put(o.x, o.y + 4f, 12f, 13f, .8f * g) }
        val core = Soft.dot.on(this, u, Color(0xFFFFF0C4)); for (b in bulbs) { val o = sway(b); core.put(o.x, o.y + 4f, 6.4f, 7.4f, 1f) } }
    /** Краплі на склі: стоять, потроху важчають, а деякі зриваються й збігають, лишаючи слід. */
    private fun DrawScope.glass(t: Float, u: Float, rain: Float, pan: Float) {
        // крапля: ледь помітний кружок, у ньому знизу світиться перевернуте місто, зверху відблиск
        fun bead(pass: Int, x: Float, y: Float, w: Float, h: Float, a: Float) { when (pass) { 0 -> Soft.bokeh.on(this, u, Color(0xFFFFD79A)).put(x, y, w, h, .20f * a); 1 -> Soft.dot.on(this, u, Color(0xFFFFB755)).put(x, y + h * .20f, w * 1.1f, h * .80f, .62f * a); else -> Soft.dot.on(this, u, Color(0xFFFFFAF0)).put(x - w * .17f, y - h * .22f, w * .42f, h * .36f, .85f * a) } }
        for (pass in 0..2) for ((i, m) in drops.withIndex()) { if (i / 58f > .35f + .65f * rain) break; val q = fract(m[3] + t * m[4]); val z = m[2] * (.8f + 1.1f * q); bead(pass, m[0], m[1] * y1 * .98f, z * 1.7f, z * 1.9f, min(1f, q * 9f) * min(1f, (1 - q) * 14f)) }
        for ((i, m) in runs.withIndex()) { if (i / 10f > .25f + .75f * rain) break; val n = floor(t / m[2] + m[1]); val q = t / m[2] + m[1] - n; val v = q * 7f; val g = (floor(v) + soft(fract(v) * 1.5f)) / 7f; val y = -20f + g * (y1 + 40f); val x0 = fract(m[0] / 400f + n * .377f) * 380f + 10f; val z = m[3]
            Soft.ray.on(this, u, Color(0xFFFFDDA6)).put(x0 + 2f * sin(y * .045f + i), y - 62f, z * 2.6f, 140f, .20f)
            for (pass in 0..2) { for (j in 1..5) { val by = y - j * 21f - 5f * fract(j * .37f + n * .21f); bead(pass, x0 + 3f * sin(by * .045f + i), by, z * (1.15f - j * .12f), z * (1.3f - j * .13f), (1 - j / 6f) * .9f) }; bead(pass, x0 + 3f * sin(y * .045f + i), y, z * 2.1f, z * 2.9f, 1f) } }
    }
    /** Дві склянки з кригою й свічка: рідина ледь хитається, світло грає на дереві. */
    private fun DrawScope.table(t: Float, u: Float, dx: Float, dy: Float, sway: Float, on: Float) {
        val fire = .80f + .14f * sin(t * 8.1f) * sin(t * 3.7f) + .06f * sin(t * 1.9f); val warm = Soft.dot.on(this, u, Color(0xFFFFA63F), add = true); val y = y1 + 40f + dy
        warm.put(92f + dx + sway * 2f, y + 3f, 96f, 22f, .55f * on); warm.put(150f + dx + sway * 2f, y + 9f, 100f, 22f, .55f * on); warm.put(330f + dx, y - 6f, 150f, 130f, .55f * fire); warm.put(330f + dx, y + 4f, 130f, 26f, .60f * fire)
        inUnits { tumbler(92f + dx, y, t, 0f, sway); tumbler(152f + dx, y + 6f, t, 1.7f, sway); candle(330f + dx, y + 2f, t, fire) }
    }
    private val body = Path(); private val wine = Path()
    private fun DrawScope.tumbler(x: Float, y: Float, t: Float, f: Float, sway: Float) {
        val w = 23f; val h = 46f; body.rewind(); body.moveTo(x - w, y - h); body.lineTo(x - w + 3.4f, y - 4f); body.quadraticTo(x - w + 4f, y, x - w + 8f, y); body.lineTo(x + w - 8f, y); body.quadraticTo(x + w - 4f, y, x + w - 3.4f, y - 4f); body.lineTo(x + w, y - h); body.close()
        drawPath(body, Color(0xFFFFE9C4), alpha = .09f); val lv = y - 25f; val tilt = 1.5f * sin(t * 1.15f + f) + sway * .35f
        wine.rewind(); wine.moveTo(x - w, lv + tilt); wine.quadraticTo(x, lv - tilt * .4f + .8f * sin(t * 2.1f + f), x + w, lv - tilt); wine.lineTo(x + w, y - 4.5f); wine.lineTo(x - w, y - 4.5f); wine.close()
        clipPath(body) { drawPath(wine, Brush.verticalGradient(0f to Color(0xFFFFB748), .5f to Color(0xFFD97A1E), 1f to Color(0xFF8A430F), startY = lv - 2f, endY = y - 4f), alpha = .94f)
            for (j in 0..1) { val a = f * 40f + j * 47f + 5f * sin(t * .7f + j + f); val ix = x - 7f + j * 14f + .8f * sin(t * .9f + f); val iy = lv - 1f + j * 4f + .9f * sin(t * 1.15f + j * 2f + f); rotate(a, Offset(ix, iy)) { drawRoundRect(Color.White, Offset(ix - 7f, iy - 7f), Size(14f, 14f), CornerRadius(3f), alpha = .22f); drawRoundRect(Color.White, Offset(ix - 7f, iy - 7f), Size(14f, 14f), CornerRadius(3f), alpha = .50f, style = Stroke(.8f)); drawLine(Color.White, Offset(ix - 4f, iy - 4f), Offset(ix + 1f, iy - 4.6f), 1f, StrokeCap.Round, alpha = .7f) } }
            drawOval(Color(0xFFFFE0A0), Offset(x - w, lv - 2.4f), Size(w * 2, 4.8f), alpha = .35f) }
        drawPath(body, Color(0xFFFFF1D8), alpha = .42f, style = Stroke(.9f)); drawOval(Color(0xFFFFF1D8), Offset(x - w, y - h - 2.6f), Size(w * 2, 5.2f), alpha = .50f, style = Stroke(.8f))
        drawLine(Color.White, Offset(x - w + 4.4f, y - h + 6f), Offset(x - w + 6.6f, y - 9f), 1.6f, StrokeCap.Round, alpha = .50f); drawLine(Color.White, Offset(x + w - 5f, y - h + 8f), Offset(x + w - 6.2f, y - 20f), .8f, StrokeCap.Round, alpha = .32f)
    }
    private fun DrawScope.candle(x: Float, y: Float, t: Float, fire: Float) {
        drawRoundRect(Color(0xFF3A1D0A), Offset(x - 12f, y - 24f), Size(24f, 24f), CornerRadius(4f), alpha = .85f); drawRoundRect(Brush.verticalGradient(0f to Color(0xFFFFB04A), 1f to Color(0xFF7A3710), startY = y - 20f, endY = y), Offset(x - 10f, y - 17f), Size(20f, 16f), CornerRadius(3f), alpha = .55f + .35f * fire); drawRoundRect(Color(0xFFFFE2B0), Offset(x - 12f, y - 24f), Size(24f, 24f), CornerRadius(4f), alpha = .35f, style = Stroke(.8f))
        val bend = 1.8f * sin(t * 3.3f) + 1.1f * sin(t * 7.9f); val h = 13f + 2.5f * fire + 1.5f * sin(t * 9.1f); val b = y - 16f
        fun flame(w: Float, k: Float, c: Color, a: Float) = drawPath(Path().apply { moveTo(x + bend * k, b - h * k); cubicTo(x + w * .5f + bend * .4f, b - h * k * .55f, x + w, b - h * .22f, x, b); cubicTo(x - w, b - h * .22f, x - w * .5f + bend * .4f, b - h * k * .55f, x + bend * k, b - h * k); close() }, c, alpha = a)
        flame(5.6f, 1.15f, Color(0xFFFF9A2E), .75f); flame(4f, .9f, Color(0xFFFFD070), .95f); flame(2.2f, .55f, Color(0xFFFFF8E0), 1f)
    }
}
