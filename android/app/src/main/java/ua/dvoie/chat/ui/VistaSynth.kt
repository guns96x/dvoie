package ua.dvoie.chat.ui

import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** «Неон»: дорога до сонця. Сітка біжить назустріч, пропливають пальми й неонові стовпи, миготить місто, попереду двоє в машині. Гортають — машина додає ходу. */
internal class SynthVista(c: ChatColors) : Vista(c) {
    private val r = Random(8); private val stars = Stars(3, 80, 7); private var y0 = 0f; private var way = 0f; private var last = -1f
    private val cyan = Color(0xFF00E5FF); private val pink = Color(0xFFFF2E9A)
    private lateinit var sky: Brush; private lateinit var floor: Brush; private lateinit var cover: Brush; private lateinit var sun: Brush; private lateinit var town: Sheet; private lateinit var peaks: Sheet; private lateinit var lanes: Sheet; private lateinit var car: Sheet
    private val panes = List(54) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat() * 6.28f, r.nextFloat()) }
    private val palm = Path().apply { // висота 1, корінь (0, 0)
        moveTo(-.022f, 0f); cubicTo(-.01f, -.35f, .045f, -.62f, .035f, -.90f); lineTo(.062f, -.90f); cubicTo(.078f, -.60f, .03f, -.35f, .03f, 0f); close()
        val o = Offset(.048f, -.905f); for ((dx, dy, b) in listOf(Triple(-.40f, .10f, -.20f), Triple(-.34f, -.12f, -.20f), Triple(-.16f, -.24f, -.12f), Triple(.10f, -.26f, -.12f), Triple(.32f, -.15f, -.20f), Triple(.42f, .07f, -.20f), Triple(.24f, .22f, -.13f), Triple(-.24f, .23f, -.13f))) { moveTo(o.x, o.y); quadraticTo(o.x + dx * .5f, o.y + dy * .5f + b, o.x + dx, o.y + dy); quadraticTo(o.x + dx * .52f, o.y + dy * .5f + b * .42f, o.x, o.y + .022f); close() } }

    override fun CacheDrawScope.build() {
        y0 = H * .545f; cover = veil(.30f, .08f, .18f, .55f)
        sky = Brush.verticalGradient(0f to Color(0xFF070218), .34f to Color(0xFF1C0A48), .66f to Color(0xFF5A1478), .88f to Color(0xFFC22A8C), 1f to Color(0xFFFF6A9E), endY = y0 * px); floor = Brush.verticalGradient(0f to Color(0xFF3A0F5C), .22f to Color(0xFF18083C), 1f to Color(0xFF080218), startY = y0 * px, endY = H * px)
        sun = Brush.verticalGradient(0f to Color(0xFFFFF08A), .45f to Color(0xFFFF9A6A), 1f to Color(0xFFFF2E8E), startY = -1f, endY = 1f)
        town = sheet(y0 - 96f, y0 + 1f) { val q = Random(5); var x = -EDGE; while (x < 424f) { val w = 9f + q.nextFloat() * 19f; val mid = 1f - min(1f, kotlin.math.abs(x + w / 2 - 200f) / 120f); val h = (18f + q.nextFloat() * 58f) * (1f - .55f * mid); drawRect(Brush.verticalGradient(0f to Color(0xFF1B0A45), 1f to Color(0xFF3B1068), startY = y0 - h, endY = y0), Offset(x, y0 - h), Size(w - 1.2f, h)); drawLine(if (q.nextBoolean()) cyan else pink, Offset(x, y0 - h), Offset(x + w - 1.2f, y0 - h), .8f, alpha = .8f); if (q.nextFloat() < .3f) drawLine(cyan, Offset(x + w / 2, y0 - h), Offset(x + w / 2, y0 - h - 9f), .7f, alpha = .7f); x += w } }
        peaks = sheet(y0 - 128f, y0 + 1f) { // каркасні гори обабіч
            for (s in listOf(-1f, 1f)) { val q = Random(if (s < 0) 6 else 9); val top = List(8) { i -> Offset(200f + s * (120f + i * 18f), y0 - if (i == 0) 0f else (10f + i * 11f) * (.75f + q.nextFloat() * .6f)) }; val low = List(8) { i -> Offset(200f + s * (104f + i * 21f), y0) }; val midd = List(8) { i -> Offset((top[i].x + low[i].x) / 2 + s * 6f, (top[i].y + y0) / 2 + 3f) }
                drawPath(Path().apply { moveTo(low[0].x, y0); top.forEach { lineTo(it.x, it.y) }; lineTo(200f + s * 260f, y0); close() }, Brush.verticalGradient(0f to Color(0xFF2A0E5E), 1f to Color(0xFF12052E), startY = y0 - 110f, endY = y0))
                drawPath(Path().apply { for (row in listOf(top, midd)) { moveTo(row[0].x, row[0].y); for (p in row.drop(1)) lineTo(p.x, p.y) }; for (i in 0 until 8) { moveTo(top[i].x, top[i].y); lineTo(midd[i].x, midd[i].y); lineTo(low[i].x, low[i].y); if (i < 7) { moveTo(midd[i].x, midd[i].y); lineTo(top[i + 1].x, top[i + 1].y); moveTo(low[i].x, low[i].y); lineTo(midd[i + 1].x, midd[i + 1].y) } } }, if (s < 0) cyan else pink, alpha = .62f, style = Stroke(.9f, join = StrokeJoin.Round)) } }
        lanes = sheet(y0, H + 30f) { val end = H + 30f; val fade = Brush.verticalGradient(0f to cyan.copy(alpha = 0f), .10f to cyan.copy(alpha = .40f), 1f to cyan.copy(alpha = .75f), startY = y0, endY = end); for (i in -16..16) { if (i in -1..1) continue; drawLine(fade, Offset(200f + i * 4.5f, y0), Offset(200f + i * 74f, end), .9f) }
            drawPath(Path().apply { moveTo(196f, y0); lineTo(204f, y0); lineTo(318f, end); lineTo(82f, end); close() }, Brush.verticalGradient(0f to Color(0xFF2A0C50), .3f to Color(0xFF10052A), 1f to Color(0xFF090216), startY = y0, endY = end)); for (s in listOf(-1f, 1f)) drawLine(Brush.verticalGradient(0f to pink.copy(alpha = .1f), .15f to pink, 1f to pink, startY = y0, endY = end), Offset(200f + s * 4f, y0), Offset(200f + s * 118f, end), 1.8f) }
        car = sheet(-46f, 16f, -58f, 58f) { coupe() }
    }
    /** Машина ззаду: низька, з суцільною смугою ліхтарів; у склі — двоє. */
    private fun DrawScope.coupe() {
        drawOval(Color.Black, Offset(-52f, 4f), Size(104f, 10f), alpha = .55f); for (s in listOf(-1f, 1f)) drawRoundRect(Color(0xFF05010E), Offset(s * 38f - 9f, -6f), Size(18f, 17f), CornerRadius(3f))
        val cab = Path().apply { moveTo(-33f, -22f); cubicTo(-28f, -34f, -24f, -40f, -16f, -41f); lineTo(16f, -41f); cubicTo(24f, -40f, 28f, -34f, 33f, -22f); close() }; drawPath(cab, Color(0xFF12062C)); clipPath(cab) { drawRect(Brush.verticalGradient(0f to Color(0xFF6A1E8E), 1f to Color(0xFF1B0A40), startY = -40f, endY = -22f), Offset(-29f, -38f), Size(58f, 17f)); for ((x, k) in listOf(-10f to 5.6f, 10.5f to 6.2f)) { drawCircle(Color(0xFF07020F), k, Offset(x, -29f)); drawRoundRect(Color(0xFF07020F), Offset(x - 9f, -24f), Size(18f, 8f), CornerRadius(4f)) } }; drawPath(cab, cyan, alpha = .75f, style = Stroke(.9f))
        val body = Path().apply { moveTo(-49f, 3f); lineTo(-50f, -10f); cubicTo(-48f, -19f, -42f, -23f, -34f, -23f); lineTo(34f, -23f); cubicTo(42f, -23f, 48f, -19f, 50f, -10f); lineTo(49f, 3f); cubicTo(44f, 6f, -44f, 6f, -49f, 3f); close() }; drawPath(body, Brush.verticalGradient(0f to Color(0xFF3B1470), .45f to Color(0xFF1B0A42), 1f to Color(0xFF0A0320), startY = -23f, endY = 5f)); drawPath(body, pink, alpha = .85f, style = Stroke(1f))
        drawRoundRect(Color(0xFF2A0014), Offset(-44f, -15f), Size(88f, 6f), CornerRadius(3f)); drawRoundRect(Color(0xFFFF3A5E), Offset(-43f, -14.4f), Size(86f, 4.6f), CornerRadius(2.3f)); drawRoundRect(Color(0xFFFFD0DA), Offset(-42f, -12.8f), Size(84f, 1.2f), CornerRadius(.6f)); drawRoundRect(Color(0xFFE6F9FF), Offset(-11f, -6f), Size(22f, 6.4f), CornerRadius(1.2f), alpha = .85f); for (s in listOf(-1f, 1f)) drawRoundRect(Color(0xFF6A6A88), Offset(s * 24f - 4f, 1.4f), Size(8f, 3f), CornerRadius(1.5f))
    }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val dt = if (last < 0f) 0f else (t - last).coerceIn(0f, .2f); last = t; way += dt * (.62f + 1.5f * k.gust)
        drawRect(sky, size = Size(size.width, y0 * u)); stars.draw(this, t, u, y0 * .62f, side * 1.5f, pan * 2f, Color.White, .95f); meteor(t, Color(0xFFBDF3FF), .9f, 9f, y0 * .22f)
        // неонові хмари: пливуть небом, а низом їх підсвічує сонце
        for (i in 0..4) { val far = .55f + .11f * i; val x = fract(i * .43f + k.windy(1f) * (.009f + .004f * (i % 3))) * 760f - 180f + side * 3f; val y = H * (.10f + .062f * i) + 4f * sin(t * .19f + i) + pan * 3f; val w = 330f * far
            Soft.fume.on(this, u, lerp(Color(0xFF7A35D8), pink, i / 5f)).put(x, y, w, w * .27f, .20f + .05f * i); Soft.fume.on(this, u, pink, add = true).put(x + 6f, y + w * .05f, w * .82f, w * .13f, .07f + .035f * i) }
        // сонце: смуги спадають донизу
        val sx = 200f + side * 3f; val sy = y0 - 66f + pan * 4f; val R = 92f; val beat = 1f + .03f * sin(t * 1.6f); val halo = Soft.dot.on(this, u, pink, add = true); halo.put(sx, sy, 430f * beat, 400f * beat, .50f); halo.put(sx, sy, 270f * beat, 270f * beat, .28f)
        withTransform({ translate(sx * u, sy * u); scale(R * u, R * u, Offset.Zero) }) { disc.rewind(); disc.addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, 1f)); clipPath(disc) { var y = -1f; for (i in 0 until 8) { val q = (i + fract(t * .16f)) / 8f; val cut = -.12f + 1.12f * q; val h = .012f + .105f * q; drawRect(sun, Offset(-1f, y), Size(2f, max(0f, cut - y))); y = cut + h }; if (y < 1f) drawRect(sun, Offset(-1f, y), Size(2f, 1f - y)) } }
        put(peaks, side * 4f, pan * 5f); put(town, side * 6f, pan * 6f)
        val pane = Dashes(); for (pass in 0..1) { pane.on(this, if (pass == 0) Color(0xFFFFD27A) else cyan); for ((i, w) in panes.withIndex()) if (i % 2 == pass) { val x = w[0] * 400f; pane.dash((x + side * 6f) * u, (y0 - 5f - w[1] * 26f + pan * 6f) * u, 1.9f * u, 1.9f * u, if (sin(t * .5f * (.4f + w[3]) + w[2]) > -.2f) .85f else .12f) } }
        drawRect(floor, Offset(0f, (y0 + pan * 6f) * u), Size(size.width, size.height)); Soft.dot.on(this, u, pink, add = true).put(sx, y0 + 6f + pan * 6f, 460f, 90f, .42f); put(lanes, side * 6f, pan * 6f)
        val deep = H + 30f - y0; val top = y0 + pan * 6f; val line = Dashes()
        fun depth(z: Float) = top + deep / z   // z = 1 — край екрана, далі — до обрію
        inUnits { for (i in 0 until 22) { val z = 1f + (i + 1f - fract(way * 1.6f)) * .42f; val y = depth(z); val a = min(1f, 5.4f / z / z + .05f); for (s in listOf(-1f, 1f)) { val edge = 200f + side * 6f + s * (4f + 114f / z); drawLine(cyan, Offset(edge, y), Offset(if (s < 0) -10f else 410f, y), .5f + 1.3f / z, alpha = .70f * a) } } }
        line.on(this, Color(0xFFFFF3B0)); for (i in 0 until 9) { val z = 1f + (i + 1f - fract(way * .8f)) * .84f; val a = depth(z); val b = depth(z + .30f); if (z > 7f) continue; withTransform({ }) { drawLine(Color(0xFFFFF0A8), Offset((200f + side * 6f) * u, a * u), Offset((200f + side * 6f) * u, b * u), (4.2f / z) * u, alpha = min(1f, 3f / z)) } }
        roadside(t, u, side, top, deep); drive(t, u, side, pan, k.gust); drawRect(cover)
    }
    private val disc = Path()
    /** Пальми й неонові стовпи по обидва боки: з'являються на обрії й пропливають повз. */
    private fun DrawScope.roadside(t: Float, u: Float, side: Float, top: Float, deep: Float) {
        for (i in 11 downTo 0) { val z = .62f + (i + 1f - fract(way * .42f)) * .62f; val y = top + deep / z; val a = min(1f, (8.2f - z) / 2.2f).coerceAtLeast(0f); if (a <= 0f) continue; val odd = (i + kotlin.math.floor(way * .42f).toInt()) % 2 != 0
            for (s in listOf(-1f, 1f)) { val x = 200f + side * 6f + s * (6f + 172f / z); if (x < -120f || x > 520f) continue
                if (odd) { val h = 330f / z; withTransform({ translate(x * u, y * u); rotate(sin(t * .9f + i) * 1.4f, Offset.Zero); scale(-s * h * u, h * u, Offset.Zero) }) { withTransform({ translate(.012f, -.010f) }) { drawPath(palm, if (s < 0) cyan else pink, alpha = .75f * a) }; drawPath(palm, Color(0xFF0C0322), alpha = a) } }
                else { val h = 150f / z; val g = Soft.dot.on(this, u, if (s < 0) pink else cyan, add = true); g.put(x, y - h * .5f, h * .42f, h * 1.5f, .55f * a); inUnits { drawLine(Color.White, Offset(x, y - h), Offset(x, y), 3.2f / z, StrokeCap.Round, alpha = .92f * a) } } } }
    }
    private fun DrawScope.drive(t: Float, u: Float, side: Float, pan: Float, gust: Float) { val x = 200f + side * 10f + 9f * sin(t * .31f); val y = H * .80f + pan * 12f + .6f * sin(t * 13f) * (1f + gust); val g = Soft.dot.on(this, u, Color(0xFFFF2E55), add = true); g.put(x, y - 10f, 190f, 76f, .55f + .2f * gust); put(car, x, y, 1.1f * sin(t * .62f)); g.put(x, y - 11f, 120f, 26f, .50f); g.put(x, y + 26f, 130f, 44f, .32f) }
}
