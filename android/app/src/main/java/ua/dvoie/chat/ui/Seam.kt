package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Шов між шапкою чату й шторкою. Власник, 30.12.2026: «не подобається, як нахльостом і водночас якось окремо… можна зварочним швом, але в стиль» і «шторка відкривається —
 * і такий тюх, спалах із центру, не дуже яскравий». Шторка стала на місце — від середини стику розходиться м'яке світло, і лишається тонкий валик із матеріалу самої теми.
 * Примірка на знімках — у шести темах, числа звідти.
 * Власник, відео 31.12.2026: щойно потягнув — під шапкою вилазила окрема сплюснута «лінза». Тому тіло ОДНЕ від першого міліметра ([SeamInk.body]): низ шапки просто їде
 * вниз за пальцем, кути лишаються круглими, а шапка й шторка малюють кожна свою половину того самого контуру.
 */

/** Висота шапки чату й де під рядком стану вона починається: стик — рівно на її нижньому краї. */
internal val BROW = 54.dp
internal val BROW_TOP = 6.dp
private val BROW_ROUND = 27.dp
private val WAIST = 3.dp    // наскільки боки сходяться біля шва
private val BEVEL = 10.dp   // і звідки починають
private val SOLID = 14.dp   // за стільки перших міліметрів руху скло шапки стає щільним — разом зі шторкою, однаково
private const val ROUND = .5523f   // чверть кола кривою Безьє

/** Матеріал шва в кольорах теми. Плитка валика рахується раз — коли шторку вперше відкрили. */
internal class SeamInk(private val c: ChatColors, density: Float) {
    private val half = 1.75f * density      // півтовщини валика
    private val pitch = (2.67f * density).roundToInt().coerceAtLeast(3)
    private val fill = if (c.horizon) c.card else Aurora.glassStrong(c).copy(alpha = 1f)
    private val rimTop = c.look?.glassLine ?: if (c.dark) Color.White.copy(alpha = .22f) else Color.White
    private val rimLow = if (c.dark) Color.Transparent else Color(0x141B1543)
    private val gleam = if (c.dark) Color.White.copy(alpha = .06f) else Color.White.copy(alpha = .35f)
    /** Чим світиться стик: акцентом теми, а в чорно-білій — теплом розпеченого металу. */
    val heat: Color = c.accent.let { a -> val hi = maxOf(a.red, a.green, a.blue); val lo = minOf(a.red, a.green, a.blue)
        if (hi < .2f || (hi - lo) / hi < .2f) Color(0xFFF08A3C) else lerp(a, Color.White, if (c.dark) .16f else .12f) }
    private val wide by lazy { halo(heat) }
    private val core by lazy { halo(lerp(heat, Color.White, .22f)) }
    private val bead by lazy { ShaderBrush(ImageShader(forge(), TileMode.Repeated, TileMode.Clamp)) }
    private val beadH = ceil(half * 2 + 5).toInt()
    private val path = Path()

    private fun halo(col: Color) = Brush.radialGradient(*Array(9) { val t = it / 8f; t to col.copy(alpha = 1f - soft(t)) }, center = Offset.Zero, radius = 100f)

    /**
     * Шапка заввишки [b] і шторка, що вийшла на [h], — одним контуром: верх шапки, боки, низ шторки. Кути знизу від круглих, як у шапки, переходять до [r].
     * [t] → 1 — шторка сідає, і на стику боки сходяться в неглибоку талію під шов; доки під нею немає місця, боки рівні.
     */
    private fun body(w: Float, b: Float, h: Float, r: Float, t: Float, u: Float): Path {
        val top = (BROW_ROUND.value * u).coerceAtMost(b / 2); val low = mix(top, r, soft(h / (60 * u))).coerceAtMost((b + h) / 2); val end = b + h; val k = 1 - ROUND
        val v = BEVEL.value * u; val a = WAIST.value * u * t * soft((h - low - v) / (16 * u))
        return path.apply {
            rewind(); moveTo(top, 0f); lineTo(w - top, 0f); cubicTo(w - top * k, 0f, w, top * k, w, top)
            if (a > 0f) { lineTo(w, b - v); cubicTo(w, b - v / 2, w - a, b - v / 2, w - a, b); cubicTo(w - a, b + v / 2, w, b + v / 2, w, b + v) }
            lineTo(w, end - low); cubicTo(w, end - low * k, w - low * k, end, w - low, end); lineTo(low, end); cubicTo(low * k, end, 0f, end - low * k, 0f, end - low)
            if (a > 0f) { lineTo(0f, b + v); cubicTo(0f, b + v / 2, a, b + v / 2, a, b); cubicTo(a, b - v / 2, 0f, b - v / 2, 0f, b - v) }
            lineTo(0f, top); cubicTo(0f, top * k, top * k, 0f, top, 0f); close()
        }
    }

    /** Половина спільного тіла: [under] — шторка, інакше шапка. Заливка, зерно й блик рахуються від цілого, тож на стику нічого не міняється. */
    fun plate(d: DrawScope, b: Float, h: Float, r: Float, t: Float, under: Boolean, alpha: Float) = with(d) {
        if (alpha <= 0f || h <= 0f) return@with
        val from = if (under) b else 0f; val to = if (under) b + h else b
        translate(0f, -from) { clipRect(0f, from, size.width, to) {
            val p = body(size.width, b, h, r, t, density); drawPath(p, fill, alpha)
            if (!c.horizon) {
                if (!under) drawPath(p, Brush.verticalGradient(0f to gleam, .6f to Color.Transparent, startY = 0f, endY = b), alpha)
                drawPath(p, Grain.brush, alpha * if (c.dark) .35f else .2f)
                drawPath(p, Brush.verticalGradient(0f to rimTop, b * .5f / (b + h) to Color.Transparent, (b + h * .5f) / (b + h) to Color.Transparent, 1f to rimLow, startY = 0f, endY = b + h), alpha, Stroke(.8.dp.toPx()))
            }
        } }
    }

    /** Стик на лінії y = 0: доки деталі сходяться — тонка риска, зварено — валик; [weld] 0..1 — спалах, що розходиться від середини й гасне. */
    fun seam(d: DrawScope, t: Float, weld: Float, shown: Float) = with(d) {
        val a = WAIST.value * t * density; val len = size.width - a * 2; if (len <= 0f || shown <= 0f) return@with
        val laid = soft(weld / .3f)
        if (laid < 1f) drawRect(lerp(c.card, c.text, if (c.dark) .16f else .13f), Offset(a, -.4.dp.toPx()), Size(len, .8.dp.toPx()), alpha = shown * (1 - laid) * sq(t))
        if (laid > 0f) translate(a.roundToInt().toFloat(), -(half + 1.5f).roundToInt().toFloat()) { drawRect(bead, size = Size(len.roundToInt().toFloat(), beadH.toFloat()), alpha = laid * shown) }
        if (weld <= 0f || weld >= 1f) return@with
        val reach = (1 - (1 - weld).pow(2.2f)) * size.width / 2; val fade = (1 - weld).pow(1.35f) * (weld / .1f).coerceAtMost(1f) * shown
        fun oval(b: Brush, ry: Float, k: Float) = withTransform({ translate(size.width / 2, 0f); scale(reach / 100f, ry / 100f, Offset.Zero) }) { drawCircle(b, 100f, Offset.Zero, alpha = (k * fade).coerceIn(0f, 1f)) }
        oval(wide, 15.dp.toPx(), if (c.dark) .34f else .30f); oval(core, half * 1.8f, .78f)
    }

    /** Одна ланка валика: лусочка застиглого металу зі світлом згори ліворуч, відблиском і тінню під нею. Рахуємо вчетверо дрібніше й усереднюємо. */
    private fun forge(): androidx.compose.ui.graphics.ImageBitmap {
        val k = 4; val w = pitch * k; val h = beadH * k; val z = FloatArray(w * h)
        val lo = if (c.dark) lerp(Color.Black, c.card, .62f) else lerp(c.card, c.text, .27f); val mid = lerp(c.card, c.text, if (c.dark) .20f else .095f); val hi = lerp(mid, Color.White, if (c.dark) .30f else .90f)
        fun yAt(j: Int) = (j + .5f) / k - half - 1.5f
        for (j in 0 until h) { val v = yAt(j) / half; if (abs(v) < 1f) for (i in 0 until w) {
            val ph = (((i + .5f) / k + .95f * pitch * v * v) / pitch) % 1f; val scale = if (ph < .82f) soft(ph / .82f) else 1 - soft((ph - .82f) / .18f)
            z[j * w + i] = sqrt(1 - v * v) * half * .60f * (.84f + .16f * scale) } }
        val ll = sqrt(.38f * .38f + .72f * .72f + .58f * .58f); val lx = -.38f / ll; val ly = -.72f / ll; val lz = .58f / ll
        val hl = sqrt(lx * lx + ly * ly + (lz + 1) * (lz + 1)); val sum = FloatArray(pitch * beadH * 4)
        for (j in 0 until h) for (i in 0 until w) {
            val gx = (z[j * w + (i + 1) % w] - z[j * w + (i + w - 1) % w]) * k / 2; val gy = (z[(j + 1).coerceAtMost(h - 1) * w + i] - z[(j - 1).coerceAtLeast(0) * w + i]) * k / 2
            val n = 1 / sqrt(gx * gx + gy * gy + 1); val dif = ((-gx * lx - gy * ly + lz) * n).coerceIn(0f, 1f); val sp = ((-gx * lx - gy * ly + lz + 1) * n / hl).coerceIn(0f, 1f).pow(26) * if (c.dark) .22f else .25f
            val col = if (dif < .62f) lerp(lo, mid, soft(dif / .62f)) else lerp(mid, hi, soft((dif - .62f) / .38f) * .75f)
            val y = yAt(j); val a = ((1 - abs(y / half)) * half / .9f).coerceIn(0f, 1f); val sh = exp(-sq((y - 1.6f) / (half * .95f))) * (if (c.dark) .34f else .11f) * (1 - a)
            val o = (j / k * pitch + i / k) * 4; sum[o] += (col.red + sp).coerceAtMost(1f) * a; sum[o + 1] += (col.green + sp).coerceAtMost(1f) * a; sum[o + 2] += (col.blue + sp).coerceAtMost(1f) * a; sum[o + 3] += a + sh
        }
        val px = IntArray(pitch * beadH)
        for (o in px.indices) {
            val a = sum[o * 4 + 3]; if (a <= 0f) continue
            fun ch(n: Int): Int = (sum[o * 4 + n] / a * 255).roundToInt().coerceIn(0, 255)
            px[o] = android.graphics.Color.argb((a / (k * k) * 255).roundToInt().coerceIn(0, 255), ch(0), ch(1), ch(2))
        }
        return android.graphics.Bitmap.createBitmap(px, pitch, beadH, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

@Composable
internal fun rememberSeam(c: ChatColors): SeamInk { val d = LocalDensity.current.density; return remember(c, d) { SeamInk(c, d) } }

/** Наскільки скло шапки вже стало щільним спільним тілом зі шторкою, 0..1 — за пальцем, на перших міліметрах. */
internal fun ChatPull.solid(density: Float) = soft(h.value / (SOLID.value * density))

/** Верхня половина тіла — під вмістом шапки. Закрито — не малює нічого. */
internal fun Modifier.browPlate(p: ChatPull, ink: SeamInk): Modifier = drawBehind {
    if (p.h.value > .5f) ink.plate(this, size.height, p.h.value, Rd.l.bottomStart.toPx(size, this), p.joint, under = false, alpha = p.solid(density))
}

/** Нижня половина: тіло, вміст, а поверх — стик зі світлом. */
internal fun Modifier.shadePlate(p: ChatPull, ink: SeamInk): Modifier = drawWithContent {
    ink.plate(this, BROW.roundToPx().toFloat(), size.height, Rd.l.bottomStart.toPx(size, this), p.joint, under = true, alpha = p.solid(density))
    drawContent()
    ink.seam(this, p.joint, p.weld.value, shown = soft(p.k * 1.6f))
}

/** Власна тінь скляної шапки: щойно шторка пішла, її заступає спільна тінь тіла ([SeamShadow]) — інакше крізь тонку смужку було б видно тінь старого краю. */
@Composable
internal fun BrowShadow(p: ChatPull, modifier: Modifier = Modifier) {
    val c = LocalChat.current; if (c.horizon) return
    Spacer(modifier.graphicsLayer { alpha = 1 - p.solid(density); compositingStrategy = CompositingStrategy.ModulateAlpha }.softShadow(RoundedCornerShape(BROW_ROUND), 14.dp, Aurora.shadow(c)))
}

/** Тінь одна на шапку й шторку разом; усередині контуру її немає, тож на саму шапку вона не лягає («чорна смуга між шторкою та бровкою»). */
@Composable
internal fun SeamShadow(p: ChatPull, modifier: Modifier = Modifier) {
    val c = LocalChat.current; if (c.horizon) return
    val low = Rd.l
    Spacer(modifier.fillMaxWidth(.95f).layout { m, cs ->
        val h = BROW.roundToPx() + p.h.value.roundToInt().coerceAtLeast(0); val pl = m.measure(cs.copy(minHeight = h, maxHeight = h))
        layout(pl.width, h) { pl.placeWithLayer(0, 0) { alpha = p.solid(density) * (.45f + .55f * soft(p.h.value / 90.dp.toPx())); compositingStrategy = CompositingStrategy.ModulateAlpha } }   // не окремим полотном: воно обрізало б тінь по краю
    }.softShadow(RoundedCornerShape(androidx.compose.foundation.shape.CornerSize(BROW_ROUND), androidx.compose.foundation.shape.CornerSize(BROW_ROUND), low.bottomEnd, low.bottomStart), 28.dp, Aurora.shadow(c)))
}
