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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * «Сяйво», темне: північне сяйво над засніженою долиною. Завіси колишуться, міняють барву й силу, відбиваються в замерзлому озері;
 * падає сніг, у хатині світиться вікно, з комина йде дим.
 */
internal class LightsVista(c: ChatColors) : Vista(c) {
    private val r = Random(12); private val stars = Stars(5, 96, 7)
    private var y0 = 0f; private var shore = 0f
    private lateinit var sky: Brush; private lateinit var ice: Brush; private lateinit var cover: Brush
    private lateinit var far: Sheet; private lateinit var alps: Sheet; private lateinit var bank: Sheet; private lateinit var front: Sheet; private lateinit var hut: Sheet; private lateinit var icy: Sheet
    private lateinit var veils: GraphicsLayer; private lateinit var faint: GraphicsLayer   // сяйво на небі й воно ж у льоду
    private val flakes = List(58) { floatArrayOf(r.nextFloat(), r.nextFloat(), 2.4f + r.nextFloat() * r.nextFloat() * 6.5f, r.nextFloat() * 6.28f, .55f + r.nextFloat() * .8f) }
    /** Барви завіс по черзі: низ і верх. */
    private val hues = listOf(Color(0xFF22FF7E) to Color(0xFF6A5CFF), Color(0xFF36E4DC) to Color(0xFFA45CFF), Color(0xFF7DFF5E) to Color(0xFF12C9A8), Color(0xFFFF66BA) to Color(0xFF6E62FF))

    override fun CacheDrawScope.build() {
        y0 = H * .565f; shore = H * .70f
        sky = Brush.verticalGradient(0f to Color(0xFF070719), .30f to Color(0xFF120E36), .68f to Color(0xFF251B5C), 1f to Color(0xFF344486), endY = y0 * px)
        ice = Brush.verticalGradient(0f to Color(0xFF3B4C90), .5f to Color(0xFF252764), 1f to Color(0xFF191540), startY = y0 * px, endY = shore * px)
        cover = veil(.30f, .10f, .20f, .52f)
        far = sheet(y0 - 96f, y0) { drawPath(ridge(y0, 4, listOf(-.1f to 34f, .10f to 60f, .22f to 40f, .38f to 74f, .52f to 50f, .66f to 82f, .80f to 52f, .94f to 70f, 1.1f to 40f), rough = 1.6f), Brush.verticalGradient(0f to Color(0xFF3C4688), 1f to Color(0xFF42549A), startY = y0 - 84f, endY = y0)) }
        alps = sheet(y0 - 176f, y0 + 2f) {
            val q = Random(3); val list = listOf(floatArrayOf(-14f, 104f, 60f, 84f), floatArrayOf(330f, 168f, 104f, 96f), floatArrayOf(66f, 142f, 82f, 92f), floatArrayOf(414f, 122f, 74f, 60f), floatArrayOf(178f, 88f, 74f, 80f), floatArrayOf(256f, 74f, 60f, 66f))
            for (a in list) { val body = Path(); val lit = Path(); alp(a[0], y0 + 2f, a[1], a[2], a[3], q, body, lit)
                drawPath(body, Brush.verticalGradient(0f to Color(0xFF4A549C), .45f to Color(0xFF2B2A66), 1f to Color(0xFF232152), startY = y0 - a[1], endY = y0))
                drawPath(lit, Brush.verticalGradient(0f to Color(0xFFDCE6FF).copy(alpha = .86f), .5f to Color(0xFF9FB2F2).copy(alpha = .42f), 1f to Color(0xFF6F80CC).copy(alpha = 0f), startY = y0 - a[1], endY = y0 - a[1] * .1f)) }
        }
        icy = ghost(alps, .62f); veils = fuzz(add = true); faint = fuzz(add = true, a = .55f)
        bank = sheet(shore - 70f, H + 30f) {   // засніжений берег із ялинами
            val q = Random(6)
            val hill = Path().apply { moveTo(-EDGE, shore + 6f); cubicTo(60f, shore - 26f, 120f, shore + 4f, 196f, shore + 8f); cubicTo(270f, shore + 12f, 330f, shore - 22f, 400f + EDGE, shore - 14f); lineTo(400f + EDGE, H + 30f); lineTo(-EDGE, H + 30f); close() }
            drawPath(hill, Brush.verticalGradient(0f to Color(0xFF6C7CC6), .25f to Color(0xFF434891), 1f to Color(0xFF1D1946), startY = shore - 24f, endY = shore + 150f))
            for ((x, t) in listOf(366f to 58f, 384f to 72f, 402f to 60f, 148f to 34f, 162f to 26f, 226f to 24f)) snowy(x, shore + (if (x > 300f) -8f else 7f), t, q)
        }
        front = sheet(shore - 60f, H + 30f) {   // ближчий схил: великі ялини ліворуч
            val q = Random(9); val y = shore + 74f
            val hill = Path().apply { moveTo(-EDGE, y - 22f); cubicTo(70f, y - 30f, 130f, y + 26f, 230f, y + 34f); cubicTo(300f, y + 40f, 350f, y + 18f, 400f + EDGE, y + 14f); lineTo(400f + EDGE, H + 30f); lineTo(-EDGE, H + 30f); close() }
            for ((x, t) in listOf(-4f to 128f, 26f to 98f, 52f to 74f, 78f to 50f)) snowy(x, y - 12f + x * .12f, t, q)
            drawPath(hill, Brush.verticalGradient(0f to Color(0xFF55609F), .22f to Color(0xFF302E6C), 1f to Color(0xFF151232), startY = y - 26f, endY = y + 110f))
        }
        hut = sheet(shore - 40f, shore + 36f, 236f, 346f) { cabin(290f, shore + 18f) }
    }
    /** Ялина в снігу: темний силует, на гілках — світлі смужки. */
    private fun DrawScope.snowy(x: Float, y: Float, tall: Float, q: Random) {
        drawPath(Path().apply { spruce(x, y, tall, q) }, Color(0xFF14113A)); val n = (tall / 9f).toInt()
        for (i in 1..n) { val f = i / (n + 1f); val w = tall * .155f * f; val at = y - tall * (1 - f * .92f); for (s in listOf(-1f, 1f)) drawPath(Path().apply { moveTo(x + s * w * .16f, at - tall * .035f); quadraticTo(x + s * w * .62f, at - tall * .028f, x + s * w * (.86f + q.nextFloat() * .2f), at) }, Color(0xFFC6D2FF), alpha = if (s > 0) .62f else .34f, style = Stroke(max(.8f, tall * .016f), cap = StrokeCap.Round)) }
    }
    private fun DrawScope.cabin(x: Float, y: Float) {
        val wall = Color(0xFF1C163C); drawRoundRect(wall, Offset(x - 20f, y - 20f), Size(40f, 22f), CornerRadius(1f)); for (i in 0..3) drawLine(Color(0xFF2E2558), Offset(x - 20f, y - 16f + i * 5f), Offset(x + 20f, y - 16f + i * 5f), .7f)
        drawRect(Color(0xFF241C49), Offset(x + 9f, y - 45f), Size(6f, 14f)); drawRoundRect(Color(0xFFDDE5FF), Offset(x + 8f, y - 47f), Size(8f, 3.2f), CornerRadius(1.6f))
        drawPath(Path().apply { moveTo(x - 28f, y - 17f); lineTo(x, y - 41f); lineTo(x + 28f, y - 17f); lineTo(x + 24f, y - 14.5f); lineTo(x, y - 34f); lineTo(x - 24f, y - 14.5f); close() }, Color(0xFF120E2C))
        drawPath(Path().apply { moveTo(x - 29f, y - 18.5f); quadraticTo(x - 12f, y - 34f, x, y - 44.5f); quadraticTo(x + 12f, y - 34f, x + 29f, y - 18.5f); quadraticTo(x + 25f, y - 17f, x + 22f, y - 20f); lineTo(x, y - 38f); lineTo(x - 22f, y - 20f); quadraticTo(x - 25f, y - 17f, x - 29f, y - 18.5f); close() }, Brush.verticalGradient(listOf(Color(0xFFEAF0FF), Color(0xFF9FAEE6)), y - 44f, y - 16f))
        drawRect(Color(0xFFFFCF7E), Offset(x - 13f, y - 14f), Size(11f, 9f)); drawLine(wall, Offset(x - 7.5f, y - 14f), Offset(x - 7.5f, y - 5f), .9f); drawLine(wall, Offset(x - 13f, y - 9.5f), Offset(x - 2f, y - 9.5f), .9f); drawRect(Color(0xFF3A2A4E), Offset(x + 6f, y - 14f), Size(8f, 16f)); drawCircle(Color(0xFFFFCF7E), .8f, Offset(x + 12f, y - 6f))
        drawPath(Path().apply { moveTo(x - 32f, y + 4f); quadraticTo(x, y - 3f, x + 34f, y + 4f); lineTo(x + 30f, y + 10f); lineTo(x - 28f, y + 10f); close() }, Color(0xFF6A78C0))
    }

    private var tone = hues[0]
    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val p = VistaDay.hour(t)
        val at = p * hues.size; val i = at.toInt() % hues.size; val f = soft((at - at.toInt() - .55f) / .45f); val n = hues[(i + 1) % hues.size]; tone = lerp(hues[i].first, n.first, f) to lerp(hues[i].second, n.second, f)
        val power = .74f + .26f * sin(t * .13f); drawRect(sky, size = Size(size.width, y0 * u))
        stars.draw(this, t, u, y0 * .8f, side * 1.5f, pan * 2f, Color(0xFFE6E9FF), .95f); meteor(t, Color(0xFFE6E9FF), .9f, 11f, y0 * .25f)
        knit(veils, y0) { curtains(t, u, side, pan, power) }; lay(veils); put(far, side * 3f, pan * 4f); put(alps, side * 5f, pan * 7f)
        // лід: сяйво й гори догори дном, зверху тонкі смуги снігу
        drawRect(ice, Offset(0f, y0 * u), Size(size.width, (shore + 20f - y0) * u))
        clipRect(0f, y0 * u, size.width, (shore + 20f) * u) { withTransform({ scale(1f, -.62f, Offset(0f, y0 * u)) }) { faint.record(this, layoutDirection, veils.size) { drawLayer(veils) }; lay(faint); put(icy, side * 5f, 0f) } }
        val dot = Soft.dot.on(this, u, Color(0xFFDCE6FF)); for (j in 0 until 9) { val q = fract(j * .618f); val y = mix(y0 + 5f, shore - 14f, j / 8f); dot.put(400f * q + side * 6f + 14f * sin(t * .12f + j), y, 120f + 60f * q, 2.2f + j * .35f, .22f) }
        put(bank, side * 9f, pan * 11f); smoke(t, u, side * 9f, pan * 11f, 1f + k.gust * 2f); put(hut, side * 9f, pan * 11f)
        val fire = .72f + .18f * sin(t * 7.3f) * sin(t * 2.9f) + .10f * sin(t * 1.3f); val x = 282f + side * 9f; val y = shore + 9f + pan * 11f
        val warm = Soft.dot.on(this, u, Color(0xFFFFB95E), add = true); warm.put(x, y, 74f, 60f, .55f * fire); warm.put(x - 4f, y + 22f, 90f, 22f, .42f * fire)
        put(front, side * 16f, pan * 18f)
        // сніг: далекий дрібний, ближній великий і м'який
        val snow = Soft.dot.on(this, u, Color.White); val tw = k.windy(2.2f)
        for (s in flakes) { val near = s[2] / 9f; val fy = fract(s[1] + t * (.014f + .030f * near) * s[4]) * (H + 30f) - 15f; val fx = fract(s[0] + tw * .007f * s[4]) * 440f - 20f + sin(t * .8f * s[4] + s[3]) * (6f + 10f * near) + side * 20f * near; snow.put(fx, fy + pan * 26f * near, s[2], s[2], .85f - .45f * near) }
        drawRect(cover)
    }
    private fun DrawScope.curtains(t: Float, u: Float, side: Float, pan: Float, power: Float) {
        curtain(t * .8f, u, y0 * .50f + pan * 2f, y0 * .42f, 4.1f, power * .42f, tone.second, tone.first, side * 1f)
        curtain(t, u, y0 * .78f + pan * 3f, y0 * .56f, 0f, power * .80f, tone.first, tone.second, side * 2f)
        curtain(t * 1.15f, u, y0 * .64f + pan * 3f, y0 * .50f, 8.3f, power * .50f, lerp(tone.first, tone.second, .35f), tone.second, side * 2.5f)
    }
    /** Завіса: промені вздовж хвилястого краю; де вона згинається, промені густішають — від того й складки. */
    private fun DrawScope.curtain(t: Float, u: Float, base: Float, tall: Float, seed: Float, a: Float, low: Color, high: Color, dx: Float) {
        for (pass in 0..1) { val s = Soft.ray.on(this, u, if (pass == 0) high else low, add = true); val n = 54
            for (i in 0..n) { val q = i / n.toFloat(); val x = -50f + 500f * q + 34f * sin(q * 9f + t * .21f + seed) + 13f * sin(q * 23f - t * .33f + seed * 2f) + dx
                val y = base + 34f * sin(q * 4.3f + t * .13f + seed) + 11f * sin(q * 12f - t * .24f + seed); val h = tall * (.62f + .38f * sin(q * 7f + t * .27f + seed * 3f)) * if (pass == 0) 1.28f else .72f
                val v = a * (.18f + .82f * sq(.5f + .5f * sin(q * 10f - t * .42f + seed * 1.7f))) * (.72f + .28f * sin(q * 61f + t * 1.7f)) * if (pass == 0) .34f else .64f
                s.put(x, y - h * .44f, 30f, h, v) } }
    }
    private fun DrawScope.smoke(t: Float, u: Float, dx: Float, dy: Float, wind: Float) { val s = Soft.fume.on(this, u, Color(0xFFC3CBF6))
        for (i in 0 until 18) { val q = fract(i / 18f + t * .055f); s.put(302f + dx + q * q * 46f * min(wind, 2f) + 5f * sin(q * 7f - t * .6f), shore - 29f + dy - q * 82f, 9f + 36f * q, 13f + 30f * q, .34f * (1 - q) * min(1f, q * 7f)) } }
}
