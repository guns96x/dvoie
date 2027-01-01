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
import androidx.compose.ui.graphics.lerp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** «Залізо»: нічна зміна на заводі. З труб валить дим, ківш ллє сталь, розлітаються іскри, рейками тягнуть розпечені ковші, жар піднімається над усім екраном. */
internal class MillVista(c: ChatColors) : Vista(c) {
    private val r = Random(23); private val stars = Stars(11, 40, 0); private var y0 = 0f
    private lateinit var fumes: androidx.compose.ui.graphics.layer.GraphicsLayer; private lateinit var sky: Brush; private lateinit var land: Brush; private lateinit var cover: Brush; private lateinit var far: Sheet; private lateinit var near: Sheet; private lateinit var ladle: Sheet; private lateinit var car: Sheet
    private class Stack(val x: Float, val h: Float, val w: Float, val s: Float)
    private val stacks = listOf(Stack(34f, 236f, 6f, 1f), Stack(64f, 196f, 5f, .8f), Stack(152f, 262f, 6.5f, 1.15f), Stack(338f, 224f, 6f, 1f), Stack(378f, 176f, 5f, .75f))
    private val panes = List(46) { floatArrayOf(r.nextFloat() * 400f, 8f + r.nextFloat() * 42f, r.nextFloat() * 6.28f, r.nextFloat()) }
    private val embers = List(46) { floatArrayOf(r.nextFloat() * 420f - 10f, r.nextFloat(), 1.8f + r.nextFloat() * 3.4f, r.nextFloat() * 6.28f, .05f + r.nextFloat() * .07f) }
    private val sparks = List(54) { floatArrayOf((r.nextFloat() - .5f) * 150f, 60f + r.nextFloat() * 130f, r.nextFloat(), .8f + r.nextFloat() * .7f) }

    override fun CacheDrawScope.build() {
        y0 = H * .625f; fumes = fuzz(); cover = veil(.30f, .10f, .18f, .55f)
        sky = Brush.verticalGradient(0f to Color(0xFF090A0C), .42f to Color(0xFF17181B), .72f to Color(0xFF33211A), 1f to Color(0xFF7A3A18), endY = y0 * px)
        land = Brush.verticalGradient(0f to Color(0xFF2A1810), .2f to Color(0xFF17120F), 1f to Color(0xFF0B0B0C), startY = y0 * px, endY = H * px)
        far = sheet(y0 - 272f, y0 + 2f) {   // далекий ряд: цехи, труби, градирні
            val k = Brush.verticalGradient(0f to Color(0xFF17181B), .55f to Color(0xFF1C1816), 1f to Color(0xFF3A2116), startY = y0 - 260f, endY = y0); val q = Random(3); var x = -EDGE
            while (x < 424f) { val w = 22f + q.nextFloat() * 36f; val h = 22f + q.nextFloat() * 38f; drawRect(k, Offset(x, y0 - h), Size(w, h)); if (q.nextFloat() < .5f) for (j in 0 until (w / 9f).toInt()) drawPath(Path().apply { moveTo(x + j * 9f, y0 - h); lineTo(x + j * 9f + 9f, y0 - h - 6f); lineTo(x + j * 9f + 9f, y0 - h); close() }, k); x += w }
            for (x0 in listOf(98f, 226f)) drawPath(Path().apply { val h = 92f; moveTo(x0 - 28f, y0); cubicTo(x0 - 20f, y0 - h * .5f, x0 - 15f, y0 - h * .62f, x0 - 18f, y0 - h); lineTo(x0 + 18f, y0 - h); cubicTo(x0 + 15f, y0 - h * .62f, x0 + 20f, y0 - h * .5f, x0 + 28f, y0); close() }, k)
            for (s in stacks) { drawPath(Path().apply { moveTo(s.x - s.w, y0); lineTo(s.x - s.w * .62f, y0 - s.h); lineTo(s.x + s.w * .62f, y0 - s.h); lineTo(s.x + s.w, y0); close() }, k); for (j in 1..3) drawRect(Color(0xFF4A3024), Offset(s.x - s.w * .72f, y0 - s.h + j * 11f), Size(s.w * 1.44f, 1.5f), alpha = .8f) } }
        near = sheet(y0 - 190f, y0 + 34f) {   // доменна піч, похилий міст, балка крана
            val k = Color(0xFF0C0D0E); val rim = Color(0xFFFF8A3C); val b = y0 + 30f
            drawPath(Path().apply { moveTo(286f, b); lineTo(294f, y0 - 66f); lineTo(304f, y0 - 104f); lineTo(306f, y0 - 138f); lineTo(334f, y0 - 138f); lineTo(336f, y0 - 104f); lineTo(346f, y0 - 66f); lineTo(354f, b); close() }, k); drawRect(k, Offset(312f, y0 - 160f), Size(16f, 24f)); drawRect(k, Offset(300f, y0 - 142f), Size(40f, 5f)); drawRect(k, Offset(292f, y0 - 108f), Size(56f, 4f)); drawRect(k, Offset(286f, y0 - 70f), Size(68f, 4f))
            drawLine(k, Offset(424f, y0 + 4f), Offset(326f, y0 - 152f), 7f); for (j in 0..8) { val x = 424f - j * 11f; val y = y0 + 4f - j * 17.5f; drawLine(k, Offset(x, y), Offset(x, b), 1.6f) }
            drawLine(rim, Offset(294f, y0 - 66f), Offset(304f, y0 - 104f), .9f, alpha = .6f); drawLine(rim, Offset(286.5f, b), Offset(294f, y0 - 66f), .9f, alpha = .5f)
            for (x in listOf(24f, 232f)) { drawRect(k, Offset(x - 4f, y0 - 118f), Size(8f, 150f)); for (j in 0..5) { val y = y0 - 112f + j * 24f; drawLine(k, Offset(x - 4f, y), Offset(x - 16f, y + 24f), 1.4f) } }
            drawRect(k, Offset(4f, y0 - 128f), Size(250f, 11f)); for (j in 0..15) drawLine(k, Offset(6f + j * 16f, y0 - 118f), Offset(14f + j * 16f, y0 - 104f), 1.4f); drawLine(k, Offset(4f, y0 - 104f), Offset(254f, y0 - 104f), 2f); drawLine(rim, Offset(6f, y0 - 104f), Offset(252f, y0 - 104f), .7f, alpha = .55f)
            drawRect(k, Offset(-EDGE, y0 + 18f), Size(448f, 18f)); drawPath(Path().apply { moveTo(96f, b); lineTo(100f, y0 + 6f); lineTo(152f, y0 + 6f); lineTo(156f, b); close() }, k) }
        ladle = sheet(-34f, 34f, -28f, 28f) { val k = Color(0xFF111214); drawPath(Path().apply { moveTo(-20f, -16f); lineTo(20f, -16f); lineTo(15f, 18f); quadraticTo(0f, 25f, -15f, 18f); close() }, k); drawRect(Color(0xFF2B2D30), Offset(-21.5f, -18f), Size(43f, 4f)); drawRect(Color(0xFFFFC46A), Offset(-18f, -19.6f), Size(36f, 2.6f)); drawRect(Color(0xFF3A2015), Offset(-18f, -4f), Size(36f, 2f)); drawCircle(Color(0xFF2B2D30), 3.4f, Offset(0f, -8f)) }
        car = sheet(-26f, 12f, -26f, 26f) { val k = Color(0xFF08090A); drawRect(k, Offset(-23f, 0f), Size(46f, 5f)); for (x in listOf(-15f, -7f, 7f, 15f)) drawCircle(k, 3.6f, Offset(x, 7f)); drawPath(Path().apply { moveTo(-17f, -20f); lineTo(17f, -20f); lineTo(12f, 0f); lineTo(-12f, 0f); close() }, Brush.verticalGradient(0f to Color(0xFF5A2A12), 1f to Color(0xFF141416), startY = -20f, endY = 0f)); drawRoundRect(Color(0xFFFFD27A), Offset(-16f, -22f), Size(32f, 3.4f), CornerRadius(1.7f)) }
    }

    override fun DrawScope.paint(k: VistaClock) {
        val t = k.t; val u = px; val pan = k.pan; val side = k.side; val wind = 1f + k.gust * 1.5f
        // плавка: ківш двадцять секунд їде, тоді нахиляється й ллє
        val melt = fract(t / 21f); val pour = soft((melt - .42f) / .06f) * (1 - soft((melt - .80f) / .06f)); val heat = .62f + .10f * sin(t * .7f) + .28f * pour
        drawRect(sky, size = Size(size.width, y0 * u)); stars.draw(this, t, u, y0 * .6f, side * 1.5f, pan * 2f, Color(0xFFD5DAE0), .55f)
        val fire = Soft.dot.on(this, u, Color(0xFFFF6A1E), add = true); fire.put(130f + side * 4f, y0 - 6f, 560f, 330f, .34f * heat); fire.put(322f + side * 4f, y0 - 40f, 300f, 260f, .24f * heat)
        knit(fumes, y0) { smoke(t, u, side * 3f, pan * 4f, wind, heat) }; lay(fumes); put(far, side * 3f, pan * 4f)
        val pane = Soft.dot.on(this, u, Color(0xFFFFB45E)); for (w in panes) { val on = if (sin(t * .11f + w[2]) > -.55f) .55f + .25f * sin(t * (2f + 5f * w[3]) + w[2]) else .06f; pane.put(w[0] + side * 3f, y0 - w[1] + pan * 4f, 5f, 6.4f, on) }
        val lamp = Soft.dot.on(this, u, Color(0xFFFF3A28), add = true); for ((i, s) in stacks.withIndex()) { val b = max(0f, sin(t * 2.1f + i * .35f)).let { it * it }; lamp.put(s.x + side * 3f, y0 - s.h - 1f + pan * 4f, 15f, 15f, .25f + .75f * b) }
        drawRect(land, Offset(0f, y0 * u), Size(size.width, size.height - y0 * u))
        val dx = side * 9f; val dy = pan * 11f; put(near, dx, dy)
        // ківш на крані: гойдається, над формою нахиляється; сталь падає струменем
        val cx = 34f + (126f - 34f) * (soft(melt / .36f) - soft((melt - .88f) / .12f)) + dx; val cy = y0 - 62f + dy; val swing = 2.2f * sin(t * 1.3f) * (1 - pour)
        inUnits { drawLine(Color(0xFF0C0D0E), Offset(cx - 9f, y0 - 104f + dy), Offset(cx - 14f, cy - 14f), 1.3f); drawLine(Color(0xFF0C0D0E), Offset(cx + 9f, y0 - 104f + dy), Offset(cx + 14f, cy - 14f), 1.3f); drawRect(Color(0xFF0C0D0E), Offset(cx - 14f, y0 - 110f + dy), Size(28f, 8f)) }
        if (pour > .01f) steel(t, u, cx + 17f, cy - 6f, y0 + 6f + dy, pour)
        put(ladle, cx, cy, swing + 26f * pour); Soft.dot.on(this, u, Color(0xFFFF9A3E), add = true).put(cx, cy - 20f, 74f, 40f, .55f + .3f * pour)
        val hot = Soft.dot.on(this, u, Color(0xFFFF7A26), add = true); hot.put(320f + dx, y0 + 10f + dy, 96f + 10f * sin(t * 1.7f), 60f, .60f * heat); hot.put(126f + dx, y0 + 4f + dy, 110f, 40f, .30f + .60f * pour)
        // мокрий двір: відсвіти тягнуться до нас
        for (i in 0 until 7) { val x = 40f + i * 54f + dx * 1.3f; val q = .5f + .5f * sin(t * .9f + i * 1.7f); hot.put(x, y0 + 74f + dy * 1.3f + i % 3 * 16f, 30f + 24f * q, 100f, (.10f + .16f * q) * heat) }
        train(t, u, side * 14f, pan * 16f, heat); rise(t, u, wind, side, pan)
        drawRect(cover)
    }
    private fun DrawScope.smoke(t: Float, u: Float, dx: Float, dy: Float, wind: Float, heat: Float) { for (pass in 0..1) { val s = Soft.fume.on(this, u, if (pass == 0) Color(0xFF62666C) else Color(0xFFFF8A44))
        for ((j, k) in stacks.withIndex()) for (i in 0 until 20) { val q = fract(i / 20f + t * .034f + j * .17f); if (pass == 1 && q > .42f) continue; val x = k.x + dx + (q * 34f + q * q * 96f) * wind * k.s + 7f * sin(q * 9f + j - t * .3f); val y = y0 - k.h - 4f + dy - q * 150f * k.s; val z = (17f + 104f * q) * k.s; s.put(x, y + if (pass == 1) z * .16f else 0f, z * 1.1f, z * (1.35f - .3f * q), if (pass == 0) .36f * (1 - q) * min(1f, q * 9f) else .20f * (1 - q / .42f) * heat * min(1f, q * 9f)) } } }
    /** Струмінь сталі й бризки: іскри летять дугами й гаснуть. */
    private fun DrawScope.steel(t: Float, u: Float, x: Float, top: Float, low: Float, a: Float) {
        val s = Soft.dot.on(this, u, Color(0xFFFFA040), add = true); s.put(x, (top + low) / 2, 46f, (low - top) * 1.5f, .75f * a); s.put(x, low, 190f, 90f, .80f * a)
        inUnits { val w = (3.4f + .5f * sin(t * 17f)) * a; drawLine(Brush.verticalGradient(listOf(Color(0xFFFFF3C8), Color(0xFFFFC04E)), top, low), Offset(x, top), Offset(x + .8f * sin(t * 5f), low), w, StrokeCap.Round) }
        val b = Soft.dot.on(this, u, Color(0xFFFFE09A), add = true); for (p in sparks) { val q = fract(t * p[3] + p[2]); val sx = x + p[0] * q; val sy = low - p[1] * q + 210f * q * q; if (sy > low + 34f) continue; b.put(sx, sy, 4.4f * (1.1f - q), 4.4f * (1.1f - q), a * (1 - q * q)) }
    }
    /** Потяг із ковшами: раз на пів хвилини. */
    private fun DrawScope.train(t: Float, u: Float, dx: Float, dy: Float, heat: Float) { val y = y0 + 84f + dy
        inUnits { drawLine(Color(0xFF070708), Offset(0f, y + 11f), Offset(400f, y + 11f), 2.4f); drawLine(Color(0xFFFF8A3C), Offset(0f, y + 10f), Offset(400f, y + 10f), .5f, alpha = .25f + .25f * heat) }
        val n = floor(t / 34f); val q = (t - n * 34f) / 24f; if (q > 1f) return; val dir = if (n.toInt() % 2 == 0) 1f else -1f; val hot = Soft.dot.on(this, u, Color(0xFFFF8A2E), add = true)
        for (i in 0..3) { val run = -90f + 760f * q - i * 54f; val x = (if (dir > 0) run else 400f - run) + dx; if (x < -60f || x > 460f) continue; put(car, x, y + .5f * sin(t * 9f + i)); hot.put(x, y - 24f, 78f, 46f, .75f); hot.put(x, y + 34f, 46f, 70f, .28f) } }
    /** Жар: іскри з двору пливуть угору через увесь екран. */
    private fun DrawScope.rise(t: Float, u: Float, wind: Float, side: Float, pan: Float) { val s = Soft.dot.on(this, u, Color(0xFFFF9C48), add = true)
        for (e in embers) { val q = fract(e[1] + t * e[4]); val y = H * .98f - q * H * .92f; val x = e[0] + (18f * sin(q * 7f + e[3]) + 40f * q * q) * wind + side * 12f; val a = sin(3.1416f * q).coerceAtLeast(0f) * (.55f + .45f * sin(t * 6f + e[3] * 3f)); s.put(x, y + pan * 14f, e[2] * 3.4f, e[2] * 3.4f, .28f * a); s.put(x, y + pan * 14f, e[2] * 1.3f, e[2] * 1.3f, a) } }
}
