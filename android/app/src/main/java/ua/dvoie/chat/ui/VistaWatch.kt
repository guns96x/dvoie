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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** «Ніч»: маяк над морем. Промінь обходить обрій, котяться хвилі, здалеку проходить корабель. Лише тьмяний червоний: у темряві не сліпить. */
internal class WatchVista(c: ChatColors) : Vista(c) {
    private val r = Random(3); private val red = Color(0xFFFF4530); private val stars = Stars(77, 60, 4); private var y0 = 0f; private var lx = 0f; private var ly = 0f
    private lateinit var sky: Brush; private lateinit var sea: Brush; private lateinit var cover: Brush; private lateinit var rock: Sheet; private lateinit var moon: Path
    private val spray = List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat() * 6.28f, .5f + r.nextFloat()) }
    private val gleams = List(70) { floatArrayOf(r.nextFloat(), r.nextFloat() * 2 - 1, .4f + r.nextFloat(), r.nextFloat() * 6.28f) }

    override fun CacheDrawScope.build() {
        y0 = H * .555f; lx = 312f; ly = y0 - 176f; cover = veil(.30f, .04f, .12f, .55f)
        sky = Brush.verticalGradient(0f to Color(0xFF030000), .55f to Color(0xFF0B0202), 1f to Color(0xFF240705), endY = y0 * px); sea = Brush.verticalGradient(0f to Color(0xFF1C0504), .3f to Color(0xFF0D0202), 1f to Color(0xFF040000), startY = y0 * px, endY = H * px)
        moon = Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(96f, H * .235f), 21f)) }, Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(105f, H * .235f - 5f), 18.5f)) })
        rock = sheet(ly - 34f, y0 + 190f, 170f, 424f) {
            val k = Color(0xFF080101); val cliff = Path().apply { moveTo(196f, y0 + 176f); lineTo(214f, y0 + 122f); lineTo(232f, y0 + 104f); lineTo(238f, y0 + 66f); lineTo(262f, y0 + 48f); lineTo(270f, y0 + 26f); lineTo(292f, y0 + 14f); lineTo(338f, y0 + 10f); lineTo(372f, y0 - 4f); lineTo(400f, y0 - 2f); lineTo(424f, y0 - 12f); lineTo(424f, y0 + 190f); lineTo(196f, y0 + 190f); close() }
            drawPath(cliff, Brush.verticalGradient(0f to Color(0xFF1A0504), .5f to k, 1f to Color(0xFF030000), startY = y0 - 10f, endY = y0 + 170f)); for ((a, b) in listOf(Offset(262f, y0 + 48f) to Offset(284f, y0 + 92f), Offset(238f, y0 + 66f) to Offset(256f, y0 + 124f), Offset(292f, y0 + 14f) to Offset(306f, y0 + 58f), Offset(338f, y0 + 10f) to Offset(330f, y0 + 74f), Offset(372f, y0 - 4f) to Offset(380f, y0 + 60f))) drawLine(red, a, b, .8f, StrokeCap.Round, alpha = .16f)
            drawPath(cliff, red, alpha = .20f, style = Stroke(.9f))
            // вежа: смуги, галерея, ліхтарня, баня; поряд хатинка доглядача
            val top = ly + 14f; val low = y0 + 14f; fun half(y: Float) = mix(9.5f, 17f, (y - top) / (low - top))
            drawPath(Path().apply { moveTo(lx - half(top), top); lineTo(lx + half(top), top); lineTo(lx + half(low), low); lineTo(lx - half(low), low); close() }, Brush.horizontalGradient(0f to Color(0xFF3A0D09), .35f to Color(0xFF5A1610), .7f to Color(0xFF2A0806), 1f to Color(0xFF120302), startX = lx - 17f, endX = lx + 17f))
            for (i in 0..2) { val a = mix(top, low, .14f + i * .30f); val b = a + (low - top) * .14f; drawPath(Path().apply { moveTo(lx - half(a), a); lineTo(lx + half(a), a); lineTo(lx + half(b), b); lineTo(lx - half(b), b); close() }, Color(0xFF100202), alpha = .86f) }
            for (f in listOf(.34f, .66f)) drawRoundRect(red, Offset(lx - 2.2f, mix(top, low, f)), Size(4.4f, 8f), CornerRadius(2.2f), alpha = .55f)
            drawRect(k, Offset(lx - 15f, top - 3f), Size(30f, 3.6f)); for (i in -3..3) drawLine(Color(0xFF3A0D09), Offset(lx + i * 4.4f, top - 9f), Offset(lx + i * 4.4f, top - 3f), .7f); drawLine(Color(0xFF3A0D09), Offset(lx - 14f, top - 9f), Offset(lx + 14f, top - 9f), .9f)
            drawRect(Color(0xFF4A120C), Offset(lx - 7f, ly - 9f), Size(14f, 20f)); drawPath(Path().apply { moveTo(lx - 10f, ly - 9f); quadraticTo(lx - 6f, ly - 22f, lx, ly - 23f); quadraticTo(lx + 6f, ly - 22f, lx + 10f, ly - 9f); close() }, Color(0xFF1C0504)); drawLine(Color(0xFF3A0D09), Offset(lx, ly - 23f), Offset(lx, ly - 31f), 1f)
            drawPath(Path().apply { moveTo(346f, y0 + 10f); lineTo(346f, y0 - 14f); lineTo(362f, y0 - 27f); lineTo(380f, y0 - 14f); lineTo(380f, y0 + 6f); close() }, Color(0xFF0B0202)); drawPath(Path().apply { moveTo(343f, y0 - 12f); lineTo(362f, y0 - 28f); lineTo(383f, y0 - 12f) }, red, alpha = .30f, style = Stroke(1.1f)); drawRoundRect(red, Offset(357f, y0 - 9f), Size(8f, 8f), CornerRadius(1f), alpha = .60f)
        }
    }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val dx = side * 8f; val dy = pan * 10f
        drawRect(sky, size = Size(size.width, y0 * u)); stars.draw(this, t, u, y0 * .86f, side * 1.5f, pan * 2f, red, .42f); meteor(t, red, .45f, 23f, y0 * .22f)
        inUnits { withTransform({ translate(side * 2f, pan * 3f) }) { drawPath(moon, red, alpha = .50f) } }; Soft.dot.on(this, u, red).put(98f + side * 2f, H * .235f + pan * 3f, 130f, 130f, .10f)
        // хмари поволі минають місяць
        val cloud = Soft.fume.on(this, u, lerp(red, Color(0xFF3A0B06), .45f)); for (i in 0..3) { val x = fract(i * .31f + t * (.007f + .0025f * (i % 3))) * 720f - 160f + side * 3f; cloud.put(x, H * (.165f + .050f * i) + 4f * sin(t * .17f + i * 2f) + pan * 4f, 270f - 24f * i, 62f - 5f * i, .34f) }
        drawRect(sea, Offset(0f, y0 * u), Size(size.width, size.height - y0 * u))
        // промінь обертається довкола вежі: убік — довгий, на нас — спалах
        val turn = t * .52f; val x = cos(turn); val z = sin(turn); val at = Offset(lx + dx, ly + dy); val lit = max(0f, -x).pow(1.5f) + max(0f, x).pow(1.5f) * .5f
        // імла понад водою: пливе поволі, а промінь, минаючи, її підсвічує
        val haze = Soft.fume.on(this, u, red); for (i in 0..4) { val far = 1f - i * .13f; haze.put(fract(i * .37f + t * (.005f + .002f * (i % 3))) * 660f - 130f + side * 4f, y0 - 34f - 15f * i + 5f * sin(t * .21f + i * 2f) + pan * 4f, 250f * far, 74f * far, (.07f + .15f * lit) * far) }
        for (s in listOf(1f, -1f)) beam(at, x * s, z * s, u); ship(t, u, side, pan); waves(t, u, side, pan, lit)
        put(rock, dx, dy); val face = max(0f, z).pow(26) + max(0f, -z).pow(26); val g = Soft.dot.on(this, u, red, add = true); g.put(at.x, at.y, 46f, 46f, .55f); g.put(at.x, at.y, 60f + 210f * face, 60f + 210f * face, .10f + .46f * face); g.put(at.x, at.y, 13f, 13f, .95f)
        // бризки під скелею
        val s = Soft.dot.on(this, u, red); for (p in spray) { val q = fract(t * .30f * p[3] + p[1]); s.put(188f + 44f * p[0] + dx + 8f * q, y0 + 172f - 46f * p[0] * p[0] + dy - 30f * q * (1 - q) * 2.2f, 3f, 3f, .20f * (1 - q)) }
        drawRect(cover)
    }
    /** Один із двох променів: убік він довгий, на нас чи від нас — коротшає; ближчий ледь опущений до води. */
    private fun DrawScope.beam(at: Offset, x: Float, z: Float, u: Float) { val far = abs(x); if (far < .04f) return; val long = 560f * far; val d = if (x > 0) 1f else -1f
        withTransform({ translate(at.x * u, at.y * u); rotate(-90f * d + 4f * z * d, Offset.Zero) }) { val s = Soft.cone.on(this, u, red, add = true); val a = (.16f + .34f * far) * (.62f + .38f * z); s.put(0f, long / 2, 150f + 50f * z, long, a * .6f); s.put(0f, long * .46f, 62f + 20f * z, long * .92f, a * .7f) } }
    private val crest = Path(); private val dash = Dashes()
    private fun DrawScope.waves(t: Float, u: Float, side: Float, pan: Float, lit: Float) { val deep = H - y0
        inUnits { for (i in 0 until 10) { val q = fract(i / 10f + t * .016f); val z = q.pow(1.7f); val y = y0 + 3f + deep * z + pan * (4f + 16f * z); val h = .8f + 7f * z; val w = 26f + 96f * z; crest.rewind(); var x = -w + fract(t * (.06f + .02f * (i % 3))) * w * 2 - w + side * 14f * z; crest.moveTo(x, y); while (x < 420f) { crest.quadraticTo(x + w * .5f, y - h, x + w, y); crest.quadraticTo(x + w * 1.5f, y + h * .6f, x + w * 2, y); x += w * 2 }; drawPath(crest, red, alpha = sin(3.1416f * q) * (.10f + .12f * lit), style = Stroke(.7f + 1.3f * z)) } }
        dash.on(this, red); for (g in gleams) { val q = fract(g[0] + t * .02f); val z = q.pow(1.6f); dash.dash((lx + side * 6f - 120f * lit + g[1] * (24f + 170f * z)) * u, (y0 + 3f + deep * z + pan * (4f + 16f * z)) * u, (6f + 26f * z) * g[2] * u, (.7f + 1.3f * z) * u, (.05f + .30f * lit) * sin(3.1416f * q) * sq(.5f + .5f * sin(t * 1.6f + g[3]))) } }
    /** Корабель на обрії: два вогні й відблиск; далекий берег відповідає подвійним спалахом. */
    private fun DrawScope.ship(t: Float, u: Float, side: Float, pan: Float) { val q = fract(t / 95f); val x = -30f + 330f * q + side * 3f; val y = y0 - 1f + pan * 4f; val g = Soft.dot.on(this, u, red, add = true); val a = sin(3.1416f * q)
        inUnits { drawPath(Path().apply { moveTo(x - 13f, y - 3f); lineTo(x + 13f, y - 3f); lineTo(x + 9f, y + 1f); lineTo(x - 10f, y + 1f); close(); moveTo(x - 6f, y - 3f); lineTo(x - 6f, y - 8f); lineTo(x + 3f, y - 8f); lineTo(x + 3f, y - 3f); close() }, Color(0xFF060000)) }
        g.put(x + 1f, y - 11f, 11f, 11f, .85f * a); g.put(x - 10f, y - 5f, 7f, 7f, .6f * a); g.put(x, y + 13f, 9f, 28f, .22f * a); val m = fract(t / 9f) * 9f; val f = if (m in .0f.. .22f || m in .5f.. .72f) 1f else 0f; g.put(30f + side * 2f, y0 - 3f + pan * 4f, 20f, 20f, .10f + .75f * f) }
}
