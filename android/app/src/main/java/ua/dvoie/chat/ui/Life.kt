package ua.dvoie.chat.ui

import android.media.AudioAttributes
import android.media.SoundPool
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Repo
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor

/*
 * Живі сцени стилів (власник, 22.12: «на всі теми якісь унікальні фішечки типу озера», узято всі 20) — design/proto/fx3-styles.html.
 * На тлі чату й списку вони грають самі, по черзі й без звуку ([SelfPlay]); дотиком і зі звуком — лише в меню тем (власник, 30.12.2026: випадкові
 * натиски в чаті заважали). Рушили — йдуть кадри; усе заспокоїлось — знову одна готова текстура.
 * Координати — «одиниці»: ширина сцени завжди 400, як у прототипі, тож числа руху ті самі на будь-якому екрані.
 */

/** Частина сцени: картинка складається з них по черзі, а жива деталь стає на місце однієї ([Life.instead]) або над нею ([Life.over]). */
internal class Part(val id: String, val draw: DrawScope.() -> Unit)

/** Розміри сцени в одиницях і відгук. */
internal class Space(val W: Float, val H: Float, val U: Float, val c: ChatColors, val fx: LifeFx)

internal abstract class Life(val s: Space) {
    val W = s.W; val H = s.H; val U = s.U; val fx = s.fx
    open val instead: String? = null
    open val over: String? = null
    /** Чи це місце для цієї деталі. */
    open fun wants(x: Float, y: Float) = true
    abstract fun down(x: Float, y: Float)
    open fun move(x: Float, y: Float) {}
    open fun up() {}
    /** Крок руху; false — усе стало на місце. */
    abstract fun step(dt: Float): Boolean
    /** Спинилась, але вигляд уже не звичайний (приглушена лампа): лишаємо на екрані без кадрів. */
    open val changed get() = false
    abstract fun DrawScope.draw()
}

/** Хто живе в цій сцені й що зараз рухається. */
internal class Stage(/** Рухається сама (плитки стилів): без звуку й вібрації. */ val quiet: Boolean = false) {
    var tick by mutableIntStateOf(0)
    var running by mutableStateOf(false)
    var view: View? = null
    private var makers: List<(Space) -> Life> = emptyList()
    private var space: Space? = null
    private val born = HashMap<Int, Life>()
    val shown = ArrayList<Life>()        // малюються
    private val moving = LinkedHashSet<Life>()
    private var held: Life? = null
    private var k = 1f; private var top = 0f
    /** Розгін вистави 0..1: перші пів секунди час у сцені тече повільно — сяйво, жар, вода рушають м'яко, а не стрибком (власник, 29.12). Під пальцем — одразу. */
    private var warm = 0f
    /** Скільки живої сцени видно, 0..1: на початку проступає з нерухомої — іскри й птахи не вискакують пачкою, — а заспокоївшись, розчиняється в ній (30.12: кінець руху було видно одним блимком). */
    var intro = 1f; private set
    val tall get() = space?.H ?: 300f

    /** Сцена має новий розмір чи кольори: усе спочатку. */
    fun place(sp: Space, k: Float, top: Float, makers: List<(Space) -> Life>) {
        space = sp; this.k = k; this.top = top; this.makers = makers
        born.clear(); shown.clear(); moving.clear(); held = null; running = false
    }
    fun down(px: Float, py: Float): Boolean {
        val sp = space ?: return false; if (still(view)) return false
        val x = px / k; val y = (py - top) / k
        if (y < 0f || y > sp.H) return false
        for (i in makers.indices) {
            val l = born.getOrPut(i) { makers[i](sp) }
            if (!l.wants(x, y)) continue
            l.down(x, y); held = l
            if (l !in shown) shown.add(l)
            moving.add(l); running = true
            return true
        }
        return false
    }
    fun move(px: Float, py: Float) { val sp = space ?: return; held?.let { it.move((px / k).coerceIn(0f, sp.W), ((py - top) / k).coerceIn(0f, sp.H)); wake(it) } }
    fun up() { held?.let { it.up(); wake(it) }; held = null }
    /** Торкнутися деталі [n] самому: у частках сцени ([fx], [fy]), а якщо вона не там — де вона є. Повертає місце в одиницях. */
    fun poke(n: Int, fx: Float, fy: Float): Offset? {
        val sp = space ?: return null; if (still(view)) return null
        val l = born.getOrPut(n) { makers.getOrNull(n)?.invoke(sp) ?: return null }
        val x = sp.W * fx; val y = sp.H * fy
        val at = if (l.wants(x, y)) Offset(x, y) else (0 until 40 * 40).map { Offset(sp.W * (it % 40 + .5f) / 40, sp.H * (it / 40 + .5f) / 40) }
            .filter { l.wants(it.x, it.y) }.minByOrNull { sq(it.x - x) + sq(it.y - y) } ?: return null
        if (!running) { warm = 0f; if (quiet && shown.isEmpty()) intro = 0f }
        l.down(at.x, at.y); held = l; if (l !in shown) shown.add(l); wake(l)
        return at
    }
    /** Вести далі, в одиницях сцени. */
    fun drag(x: Float, y: Float) { val sp = space ?: return; held?.let { it.move(x.coerceIn(0f, sp.W), y.coerceIn(0f, sp.H)); wake(it) } }
    private fun wake(l: Life) { moving.add(l); running = true }
    fun step(real: Float) {
        val dt = if (quiet) { warm = (warm + real / WARM).coerceAtMost(1f); real * (.12f + .88f * soft(warm)) } else real
        val it = moving.iterator()
        while (it.hasNext()) if (!it.next().step(dt)) it.remove()   // під нерухомим пальцем теж спить: рушить — [wake]
        if (moving.isNotEmpty()) intro = (intro + real / .22f).coerceAtMost(1f)
        else if (held != null || shown.any { it.changed }) { shown.removeAll { !it.changed && it !== held }; intro = 1f; running = false }
        else { intro -= real / OUTRO; if (intro <= 0f) { shown.clear(); intro = 1f; running = false } }
        tick++
    }
    companion object {
        const val WARM = .65f
        const val OUTRO = .5f
        /** «Прибрати анімації» в налаштуваннях телефона — сцени нерухомі. */
        fun still(v: View?) = v != null && android.provider.Settings.Global.getFloat(v.context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
internal fun rememberStage(c: ChatColors, quiet: Boolean = false, /** Завмерти посеред руху: гортають стрічку, відкрита шторка. */ rest: () -> Boolean = { false }): Stage {
    val st = remember(c, quiet) { Stage(quiet) }
    st.view = LocalView.current
    val resting by androidx.compose.runtime.rememberUpdatedState(rest)
    LaunchedEffect(st, st.running) {
        if (!st.running) return@LaunchedEffect
        var last = 0L
        while (st.running) {
            if (resting()) { last = 0L; androidx.compose.runtime.snapshotFlow { resting() }.first { !it } }
            withFrameNanos { t ->
                // сама собою — до 60 кадрів на секунду: на екрані 120 Гц повільному руху тла їх досить, а роботи вдвічі менше
                if (last != 0L && quiet && t - last < 10_000_000L) return@withFrameNanos
                val dt = if (last == 0L) .008f else ((t - last) / 1e9f).coerceIn(.001f, .034f); last = t; st.step(dt)
            }
        }
    }
    return st
}

/**
 * Дотики до сцени. Спершу — все, що над нею (кнопки, повідомлення, гортання): зайнятого дотику не чіпаємо, а якщо список поїхав — відпускаємо.
 */
internal fun Modifier.touches(st: Stage): Modifier = pointerInput(st) {
    awaitEachGesture {
        val d = awaitFirstDown()
        val edge = 20f * density
        if (d.isConsumed || d.position.x < edge || d.position.x > size.width - edge) return@awaitEachGesture   // край — системне «Назад»
        if (!st.down(d.position.x, d.position.y)) return@awaitEachGesture
        try {
            while (true) {
                val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                if (!e.pressed || e.isConsumed) break
                st.move(e.position.x, e.position.y)
                if (abs(e.position.x - d.position.x) > abs(e.position.y - d.position.y) + 6f * density) e.consume()
            }
        } finally { st.up() }
    }
}

/** Сцена з частин: у спокої — одна текстура, у русі — нерухомі частини окремими текстурами, а жива малюється щокадру. */
internal fun Modifier.liveScene(c: ChatColors, st: Stage?, dim: Float, heightFraction: Float, /** На весь екран: без межі висоти й без розтавання країв. */ full: Boolean = false, parts: (w: Float, h: Float, px: Float) -> List<Part>): Modifier = drawWithCache {
    val w = size.width; val frame = size.height * heightFraction
    val bare = c.scene == Scene.NONE
    val h = if (bare || full) size.height else minOf(frame, w * .86f)
    if (w <= 0f || h <= 0f) return@drawWithCache onDrawBehind {}
    val top = if (bare || full) 0f else frame - h
    val all = parts(w, h, density)
    val k = w / 400f
    st?.view?.let { v -> st.place(Space(400f, h / k, minOf(h, w * .55f) / k, c, LifeFx(v, st.quiet)), k, top, Lives.of(c)) }
    val mask = if (top < 1f) Brush.verticalGradient(0f to Color.Black, .66f to Color.Black, 1f to Color.Transparent, endY = h)
        else Brush.verticalGradient(0f to Color.Transparent, .34f to Color.Black, .74f to Color.Black, 1f to Color.Transparent, endY = h)
    val box = IntSize(w.toInt(), h.toInt())
    fun GraphicsLayer.art(draw: DrawScope.() -> Unit) = record(this@drawWithCache, layoutDirection, box) { clipRect(0f, 0f, w, h) { draw() } }
    fun finish(d: DrawScope) { if (!bare && !full) d.drawRect(mask, size = Size(w, h), blendMode = BlendMode.DstIn) }
    val flat = if (all.isEmpty()) null else obtainGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen; alpha = 1f - dim
        art { all.forEach { it.draw(this) }; finish(this) }
    }
    val live = if (st == null) null else obtainGraphicsLayer().apply { if (!bare) compositingStrategy = CompositingStrategy.Offscreen; alpha = 1f - dim }
    val cut = if (st == null) emptyList() else all.map { obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen } }
    val ready = BooleanArray(all.size)
    val blend = if (st == null || flat == null) null else obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
    onDrawBehind {
        if (st != null) st.tick
        if (st == null || live == null || st.shown.isEmpty()) {
            if (ready.any { it }) { cut.forEachIndexed { i, l -> if (ready[i]) l.art0() }; ready.fill(false); blend?.art0() }   // заспокоїлось — пам'ять відеочипа вільна
            if (flat != null) { flat.alpha = 1f - dim; translate(0f, top) { drawLayer(flat) } }
        } else {
            live.art {
                fun one(l: Life) = with(crisp()) { scale(k, k, Offset.Zero) { with(l) { draw() } } }
                all.forEachIndexed { i, p ->
                    val swap = st.shown.firstOrNull { it.instead == p.id }
                    if (swap != null) one(swap) else { if (!ready[i]) { cut[i].art(p.draw); ready[i] = true }; drawLayer(cut[i]) }
                    st.shown.forEach { if (it.over == p.id) one(it) }
                }
                st.shown.forEach { if (it.instead == null && it.over == null) one(it) }
                finish(this)
            }
            val a = soft(st.intro)
            translate(0f, top) {
                if (a < 1f && flat != null && blend != null) {   // чесна суміш двох картинок: одна поверх іншої на напівпрозорих краях сцени на мить додалась би
                    flat.alpha = 1f - a; live.alpha = a; live.blendMode = BlendMode.Plus; blend.alpha = 1f - dim
                    blend.art { drawLayer(flat); drawLayer(live) }; drawLayer(blend)
                } else { live.alpha = (1f - dim) * a; live.blendMode = BlendMode.SrcOver; drawLayer(live) }
            }
        }
    }
}

private fun GraphicsLayer.art0() = record(androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, IntSize(1, 1)) {}

// ---------- Малювання ----------
internal fun DrawScope.disc(x: Float, y: Float, r: Float, c: Color) = drawCircle(c, r, Offset(x, y))
internal fun DrawScope.halo(x: Float, y: Float, r: Float, c: Color, a: Float) { if (a > .004f && r > .5f) drawCircle(Brush.radialGradient(0f to c.copy(alpha = a.coerceAtMost(1f)), .4f to c.copy(alpha = (a * .42f).coerceAtMost(1f)), 1f to c.copy(alpha = 0f), center = Offset(x, y), radius = r), r, Offset(x, y)) }
internal fun DrawScope.seg(c: Color, x: Float, y: Float, x1: Float, y1: Float, w: Float) = drawLine(c, Offset(x, y), Offset(x1, y1), w, StrokeCap.Round)
internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun soft(t: Float): Float { val v = t.coerceIn(0f, 1f); return v * v * (3 - 2 * v) }
internal fun sq(v: Float) = v * v

/** Поле значень на рідкій сітці — туман, жар, туш. Згладжує його сам відеочип, коли розтягує. */
internal class Field(val nx: Int, val ny: Int, private val W: Float, private val H: Float, /** Удвічі дрібніша картинка: де край різкий (туш), клітинки сітки видно драбинкою. */ private val fine: Boolean = false) {
    private val mx = if (fine) nx * 2 else nx; private val my = if (fine) ny * 2 else ny
    var a = FloatArray(nx * ny); var b = FloatArray(nx * ny)
    private val px = IntArray(mx * my); private val wide = if (fine) FloatArray(mx * ny) else FloatArray(0)
    private val bmp = Array(2) { android.graphics.Bitmap.createBitmap(mx, my, android.graphics.Bitmap.Config.ARGB_8888) }   // дві: попередню ще може читати відеочип
    private val img = Array(2) { bmp[it].asImageBitmap() }
    private var n = 0
    fun swap() { val t = a; a = b; b = t }
    inline fun each(x: Float, y: Float, r: Float, f: (Int, Float) -> Unit) {
        val cx = x / w0 * nx - .5f; val cy = y / h0 * ny - .5f; val q = r / w0 * nx
        for (j in floor(cy - q * 2).toInt().coerceAtLeast(0)..ceil(cy + q * 2).toInt().coerceAtMost(ny - 1))
            for (i in floor(cx - q * 2).toInt().coerceAtLeast(0)..ceil(cx + q * 2).toInt().coerceAtMost(nx - 1)) f(j * nx + i, exp(-(sq(i - cx) + sq(j - cy)) / (q * q)))
    }
    @PublishedApi internal val w0 get() = W
    @PublishedApi internal val h0 get() = H
    /** Перерахувати картинку за таблицею кольорів. */
    fun bake(lut: IntArray) {
        if (fine) {   // згладжуємо самі значення, а вже тоді фарбуємо: навпаки край лишався б клітинками
            enlarge(a, wide, nx, ny)
            for (j in 0 until ny) { val up = (j - 1).coerceAtLeast(0) * mx; val dn = (j + 1).coerceAtMost(ny - 1) * mx; val at = j * mx; val o = j * 2 * mx
                for (i in 0 until mx) { val m = wide[at + i] * C1; val u = wide[up + i]; val d = wide[dn + i]
                    px[o + i] = lut[((m + u * C2 + d * C0) * 255f).toInt().coerceIn(0, 255)]; px[o + mx + i] = lut[((m + u * C0 + d * C2) * 255f).toInt().coerceIn(0, 255)] } }
        } else for (i in px.indices) px[i] = lut[(a[i] * 255f).toInt().coerceIn(0, 255)]
        n = 1 - n; bmp[n].setPixels(px, 0, mx, 0, 0, mx, my)
    }
    fun DrawScope.paint(alpha: Float = 1f, mode: BlendMode = BlendMode.SrcOver) =
        drawImage(img[n], IntOffset.Zero, IntSize(mx, my), IntOffset.Zero, IntSize(ceil(W).toInt(), ceil(H).toInt()), alpha = alpha.coerceIn(0f, 1f), filterQuality = FilterQuality.Low, blendMode = mode)
}

// Гладка крива через три сусідні клітинки, у чверті клітинки від середини (частки разом — 1)
private const val C0 = .03125f; private const val C1 = .6875f; private const val C2 = .28125f
/** Рядки [src] (nx × ny) — удвічі ширші й без сходинок. */
internal fun enlarge(src: FloatArray, dst: FloatArray, nx: Int, ny: Int) {
    for (j in 0 until ny) { val r = j * nx; val o = j * nx * 2
        for (i in 0 until nx) { val m = src[r + i] * C1; val l = src[r + (i - 1).coerceAtLeast(0)]; val g = src[r + (i + 1).coerceAtMost(nx - 1)]
            dst[o + i * 2] = m + l * C2 + g * C0; dst[o + i * 2 + 1] = m + l * C0 + g * C2 } }
}

/** Таблиця кольорів: частка → колір із прозорістю. */
internal fun table(vararg stops: Pair<Float, Color>) = IntArray(256) { i ->
    val v = i / 255f; var k = 1
    while (k < stops.size - 1 && v > stops[k].first) k++
    val (a, ca) = stops[k - 1]; val (b, cb) = stops[k]
    lerp(ca, cb, ((v - a) / (b - a)).coerceIn(0f, 1f)).toArgb()
}

/** Відгук сцен: дуже тихі тони, шурхіт і легкі поштовхи. Поважає вимикачі звуку, вібрації й тихий режим. */
internal class LifeFx(private val view: View, private val mute: Boolean = false) {
    private var felt = 0L
    fun buzz(ms: Int) {
        if (mute) return
        val now = android.os.SystemClock.uptimeMillis(); if (now - felt < 28) return; felt = now
        when { ms < 7 -> Haptic.tick(view); ms < 11 -> Haptic.threshold(view); else -> Haptic.confirm(view) }
    }
    fun tone(hz: Float, dur: Float, vol: Float, after: Float = 0f) { if (!mute) LifeSound.play(hz, dur, vol, after) }
    fun chord(dur: Float, vol: Float, vararg hz: Float) = hz.forEachIndexed { i, f -> tone(f, dur, vol, i * .03f) }
    fun hiss(hz: Float, dur: Float, vol: Float, after: Float = 0f) { if (!mute) LifeSound.noise(hz, dur, vol, after) }
    companion object { val PENTA = floatArrayOf(261.63f, 293.66f, 329.63f, 392f, 440f, 523.25f, 587.33f, 659.25f, 783.99f, 880f, 1046.5f, 1174.66f) }
}

/** Кілька власних семплів (синус із трьома згасаннями, шум), висоту дає швидкість відтворення. Готуються у фоні з першим дотиком. */
internal object LifeSound {
    private const val RATE = 44_100
    private val bases = floatArrayOf(185f, 740f, 2960f)
    private val tails = floatArrayOf(.035f, .15f, .5f)
    private var pool: SoundPool? = null
    private val ids = IntArray(9); private var hiss = 0
    @Volatile private var ready = false

    private fun prepare() {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        pool = p
        Repo.scope.launch(Dispatchers.IO) {
            runCatching {
                val dir = java.io.File(Repo.app.cacheDir, "sfx").apply { mkdirs() }
                fun gen(name: String, make: () -> ShortArray): Int { val f = java.io.File(dir, name); if (!f.exists()) SoundFx.writeWav(f, make()); return p.load(f.path, 1) }
                for (b in 0..2) for (t in 0..2) ids[b * 3 + t] = gen("life_v1_$b$t.wav") {
                    val tau = tails[t]; ShortArray((RATE * tau * 4.5f).toInt()) { i -> val s = i / RATE.toFloat()
                        (kotlin.math.sin(2 * Math.PI * bases[b] * s) * minOf(1f, s / .003f) * exp(-s / tau) * .8f * Short.MAX_VALUE).toInt().toShort() } }
                hiss = gen("life_v1_n.wav") { val r = java.util.Random(5); var lo = 0f; var hi = 0f; val n = (RATE * .4f).toInt()
                    ShortArray(n) { i -> val v = r.nextFloat() * 2 - 1; lo += .10f * (v - lo); hi += .22f * (v - hi); val e = i / n.toFloat(); ((hi - lo) * minOf(1f, e / .12f) * sq(1 - e) * 1.6f * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() } }
                delay(120); ready = true
            }.onFailure { Repo.logError("lifesound", it) }
        }
    }
    private fun later(after: Float, act: () -> Unit) { if (after < .02f) act() else Repo.scope.launch(Dispatchers.Main) { delay((after * 1000).toLong()); act() } }
    fun play(hz: Float, dur: Float, vol: Float, after: Float) {
        if (!SoundFx.allowed()) return
        prepare(); if (!ready) return
        val b = when { hz < 370f -> 0; hz < 1480f -> 1; else -> 2 }; val t = when { dur < .12f -> 0; dur < .6f -> 1; else -> 2 }
        val v = (vol * 2.4f).coerceIn(0f, .5f); later(after) { pool?.play(ids[b * 3 + t], v, v, 0, 0, (hz / bases[b]).coerceIn(.5f, 2f)) }
    }
    fun noise(hz: Float, dur: Float, vol: Float, after: Float) {
        if (!SoundFx.allowed()) return
        prepare(); if (!ready) return
        val v = (vol * 3f).coerceIn(0f, .4f); later(after) { pool?.play(hiss, v, v, 0, 0, (hz / 1400f).coerceIn(.5f, 2f)) }
    }
}
