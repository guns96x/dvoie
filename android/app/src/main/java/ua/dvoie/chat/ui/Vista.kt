package ua.dvoie.chat.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Живий краєвид на весь екран чату (власник, 31.12.2026: «теми… одне і те саме, статичне, некрасиве, один раз летять птички… треба весь»).
 * Рухається все й постійно, без звуку й вібрації: небо, світило, хмари, вода, птахи; за кілька хвилин минає ціла доба, тож двічі однаково не буває.
 * Гортання відгукується: ближче зсувається дужче за далеке, вітер свіжішає. Дотики краєвид не чіпають.
 *
 * Ціна: до 30 кадрів на секунду (через хвилину без дотику — до 20); нерухомі частини — окремі текстури, їх лише пересувають і підфарбовують. Стоїть за енергозбереження, «Прибрати анімації»,
 * під час запису й коли екрана три хвилини не торкались.
 */
internal class VistaClock {
    var tick by mutableIntStateOf(0)
    /** Час у краєвиді, с. */
    var t = 0f
    /** Нахил від гортання, −1..1, і вітер від нього, 0..1. */
    var pan = 0f; var gust = 0f
    /** Скільки вітру набігло. Швидкість множити на сам порив не можна: разом із ним стрибав би весь уже пройдений шлях — хмари смикались, щойно гортали. */
    private var blown = 0f
    fun blow(dt: Float) { blown += dt * gust }
    /** Час для того, що несе вітер: порив пришвидшує його на [k], але назад ніколи не відкидає. */
    fun windy(k: Float) = t + blown * k
    /** Камера: сама поволі пливе вбік і йде за нахилом телефона, −1..1. */
    val side get() = (sin(t * .17f) * .55f + tilt).coerceIn(-1f, 1f); var tilt = 0f; var lean = 0f
    /** Краєвид зараз рухається (а не спочиває): інакше й датчик нахилу не потрібен. */
    var live by mutableStateOf(true)
}

/** Час спільний для всіх чатів: перейшли в інший — та сама година, а не все спочатку. */
internal object VistaDay {
    const val LONG = 210f   // скільки секунд триває доба краєвиду
    private var at = -1f
    var fixed: Float? = null   // перевірка й знімки: година доби, 0..1
    var rush = 1f              // перевірка й ролик: у скільки разів швидше минає доба
    var built = 0f             // перевірка: за скільки мілісекунд складено краєвид і записано перший кадр (додається до відкриття чату)
    var tall = 0f              // перевірка: висота сцени в одиницях, на 400 ширини
    var scene = Scene.NONE     // перевірка: який краєвид намальовано
    fun hour(t: Float) = fixed ?: fract(t * rush / LONG)
    fun start(): Float {
        if (at > 40 * LONG) at -= 40 * LONG   // за години перегляду дробовій частині секунд забракло б точності, і рух смикався б
        if (at < 0f) at = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY).let { h -> when (h) { in 5..9 -> .74f; in 10..15 -> .86f; in 16..20 -> .97f; else -> .36f } } * LONG
        return at
    }
    fun keep(t: Float) { at = t }
}

@Composable
internal fun rememberVistaClock(flow: ScrollSpeed?): VistaClock {
    val k = remember { VistaClock().apply { t = VistaDay.start() } }
    val life = LocalLifecycleOwner.current; val view = LocalView.current; val scroll by rememberUpdatedState(flow)
    LaunchedEffect(k, life) {
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withInfiniteAnimationFrameNanos {}   // у тестах інтерфейсу нескінченний рух вимкнено — тут і спиняємось
            var last = 0L; var go = 0f; k.t = max(k.t, VistaDay.start()); val pace = Pace()
            while (true) {
                val want = if (Awake.save.value || Awake.recording.value || Awake.idle > LULL || AppLock.covered || Stage.still(view)) 0f else 1f; k.live = want > 0f
                if (want == 0f && go < .02f) { go = 0f; last = 0L; delay(1_000); continue }
                withFrameNanos { now ->
                    val gap = if (last == 0L) 0f else (now - last) / 1e6f; val dt = (gap / 1e3f).coerceAtMost(.1f); last = now; pace.took(gap)
                    go += (want - go) * min(1f, dt * 1.6f); k.t += dt * go; VistaDay.keep(k.t)
                    val v = scroll?.v ?: 0f
                    k.pan += ((v / 3_200f).coerceIn(-1f, 1f) - k.pan) * min(1f, dt * 5f)
                    k.tilt += (k.lean - k.tilt) * min(1f, dt * 4f)
                    k.gust += (min(1f, abs(v) / 2_600f) - k.gust) * min(1f, dt * if (abs(v) > 200f) 4f else .5f)
                    k.blow(dt * go); k.tick++
                }
                // спокій — до 30 кадрів на секунду, а хвилину ніхто не торкався — до 20; гортають — разом із рухом пальця (якщо телефон на це здатен)
                val rest = pace.wait(abs(scroll?.v ?: 0f) < 1f && abs(k.pan) < .004f, Awake.idle > HUSH); if (rest > 0) delay(rest)
            }
        }
    }
    Tilt(k)
    return k
}
private const val LULL = 180_000L; private const val HUSH = 60_000L

/**
 * Скільки спочивати між кадрами краєвиду. Слабкий телефон не встигає — кадр приходить значно пізніше, ніж просили: малюємо дедалі рідше (аж до ~8 на секунду),
 * щоб сил вистачало на дотики й гортання; відпустило — поволі повертаємось. Краєвид при цьому не зникає й не завмирає.
 */
internal class Pace {
    var rest = 24L; private set
    private var asked = 0L; private var late = 0f; private var good = 0
    /** Скільки мілісекунд насправді минуло між кадрами. */
    fun took(gap: Float) {
        if (gap <= 0f || gap > 1_000f) return   // перший кадр після перерви
        val slow = gap > asked + 34f; late += ((if (slow) 1f else 0f) - late) * .1f; good = if (slow) 0 else good + 1
        if (late > .6f && rest < 110) { rest = (rest * 3 / 2).coerceAtMost(110); late = 0f } else if (good > 240 && rest > 24) { rest = (rest * 2 / 3).coerceAtLeast(24); good = 0 }
    }
    /** [calm] — нічого не гортають; [hush] — давно не торкались. 0 — малювати щокадру. */
    fun wait(calm: Boolean, hush: Boolean): Long { asked = if (calm) (if (hush) max(42L, rest) else rest) else if (rest > 24) rest else 0L; return asked }
}

/** Нахил телефона дає краєвидові глибину: ближче зсувається дужче. Рахуємо від того, як його тримають зараз, — звикає за кілька секунд. */
@Composable
private fun Tilt(k: VistaClock) {
    val life = LocalLifecycleOwner.current; val view = LocalView.current
    val live = k.live
    LaunchedEffect(k, live) {
        if (!live || Stage.still(view)) return@LaunchedEffect
        val sm = view.context.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager ?: return@LaunchedEffect
        val sensor = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) ?: return@LaunchedEffect
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var mid = Float.NaN
            val l = object : android.hardware.SensorEventListener {
                override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
                override fun onSensorChanged(e: android.hardware.SensorEvent) { val x = e.values[0] / 9.81f; if (mid.isNaN()) mid = x; mid += (x - mid) * .012f; k.lean = ((x - mid) * 2.4f).coerceIn(-.9f, .9f) }
            }
            try { sm.registerListener(l, sensor, android.hardware.SensorManager.SENSOR_DELAY_UI); kotlinx.coroutines.awaitCancellation() } finally { sm.unregisterListener(l); k.lean = 0f }
        }
    }
}

/** Краєвид теми: одиниці — 400 на ширину екрана, [H] — на висоту. */
internal abstract class Vista(val c: ChatColors) {
    protected var H = 800f; protected var px = 1f
    abstract fun CacheDrawScope.build()
    abstract fun DrawScope.paint(k: VistaClock)
    private var spare = 0f; private var fine = 1f
    /** Телефон боком чи широкий планшет: краєвид не сплющуємо — він лишається високим, а видно його середину. Там і точок більше, тож частини малюємо трохи дрібнішими. */
    fun CacheDrawScope.fit() { px = size.width / 400f; val real = size.height / px; H = max(real, 620f); VistaDay.tall = H; spare = (H - real) * px / 2; fine = min(1f, 3.6f / px); build() }
    fun DrawScope.show(k: VistaClock) { with(crisp()) { if (spare < 1f) paint(k) else clipRect { inset(0f, -spare, 0f, -spare) { paint(k) } } } }

    /** Частина краєвиду окремою текстурою: [top]..[bottom] — смуга на всю ширину з запасом [EDGE] обабіч, на зсув; або лише [left]..[right]. */
    protected class Sheet(val l: GraphicsLayer, val left: Float, val top: Float) {
        /** [tint] — один колір на всю смугу; [light] — її власні кольори під іншим світлом. */
        fun tint(c: Color) { l.colorFilter = ColorFilter.tint(c) }
        fun light(c: Color) { l.colorFilter = ColorFilter.tint(c, BlendMode.Modulate) }
    }
    protected fun CacheDrawScope.sheet(top: Float, bottom: Float, left: Float = -EDGE, right: Float = 400f + EDGE, draw: DrawScope.() -> Unit): Sheet {
        val l = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen }
        l.record(this, layoutDirection, IntSize(((right - left) * px * fine).toInt().coerceAtLeast(1), ((bottom - top) * px * fine).toInt().coerceAtLeast(1))) { with(crisp()) { scale(px * fine, px * fine, Offset.Zero) { translate(-left, -top) { draw() } } } }
        return Sheet(l, left, top)
    }
    /** Те саме, але слабше, — відбиття у воді. Міняти прозорість самого [s] між двома малюваннями марно: шар бере останнє значення для обох. */
    protected fun CacheDrawScope.ghost(s: Sheet, a: Float): Sheet { val l = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen; alpha = a }; l.record(this, layoutDirection, s.l.size) { drawLayer(s.l) }; return Sheet(l, s.left, s.top) }
    /** Широке й розмите (сяйво, дим) — дрібним шаром, розтягнутим учетверо: чіткість йому ні до чого, а відеокарта малює в 16 разів менше точок. [knit] — записати кадр, [lay] — покласти. */
    protected fun CacheDrawScope.fuzz(add: Boolean = false, a: Float = 1f) = obtainGraphicsLayer().apply { compositingStrategy = CompositingStrategy.Offscreen; alpha = a; if (add) blendMode = BlendMode.Plus }
    protected fun DrawScope.knit(l: GraphicsLayer, low: Float, draw: DrawScope.() -> Unit) = l.record(this, layoutDirection, IntSize((size.width / COARSE).toInt() + 1, (low * px / COARSE).toInt() + 1)) { scale(1 / COARSE, 1 / COARSE, Offset.Zero) { draw() } }
    protected fun DrawScope.lay(l: GraphicsLayer) = scale(COARSE, COARSE, Offset.Zero) { drawLayer(l) }
    protected fun DrawScope.put(s: Sheet, dx: Float = 0f, dy: Float = 0f) = translate((s.left + dx) * px, (s.top + dy) * px) { if (fine < 1f) scale(1 / fine, 1 / fine, Offset.Zero) { drawLayer(s.l) } else drawLayer(s.l) }
    /** Те саме, але повернуте на [turn]° довкола ([x], [y]): човен на хвилі, куля на вітрі. */
    protected fun DrawScope.put(s: Sheet, x: Float, y: Float, turn: Float, size: Float = 1f) = withTransform({ translate(x * px, y * px); rotate(turn, Offset.Zero); scale(size, size, Offset.Zero) }) { put(s) }
    /** Малюнок в одиницях краєвиду. */
    protected inline fun DrawScope.inUnits(draw: DrawScope.() -> Unit) = scale(px, px, Offset.Zero) { draw() }
    /** Вуаль кольору теми: згори, посередині й унизу. Під текстом тло спокійніше. */
    protected fun veil(top: Float, mid: Float, low: Float, end: Float) = Brush.verticalGradient(0f to c.bg.copy(alpha = top), .35f to c.bg.copy(alpha = mid), .75f to c.bg.copy(alpha = low), 1f to c.bg.copy(alpha = end), endY = H * px)

    /** Падаюча зірка: раз на [every] с, щоразу деінде. [low] — до якої висоти неба, одиниці. */
    protected fun DrawScope.meteor(t: Float, tone: Color, power: Float, every: Float, low: Float) {
        val n = floor(t / every); val q = (t - n * every - 2f) / 1.1f; if (q !in 0f..1f || power < .1f) return
        val r = Random(n.toInt() * 7919 + 3); val a = Offset(70f + r.nextFloat() * 300f, 100f + r.nextFloat() * low); val dir = Offset(-1f, .46f + r.nextFloat() * .2f); val glow = sin(PI.toFloat() * q)
        val head = a + dir * (150f * soft(q)); val end = head - dir * (62f * glow); drawLine(Brush.linearGradient(listOf(tone.copy(alpha = 0f), tone), end * px, head * px), end * px, head * px, 1.7f * px, StrokeCap.Round, alpha = power * glow)
    }

    companion object {
        const val EDGE = 24f; const val COARSE = 4f
        fun of(c: ChatColors): Vista? = when (c.scene) {
            Scene.LAKE -> LakeVista(c); Scene.INK -> InkVista(c); Scene.LIGHTS -> LightsVista(c); Scene.DAWN -> DawnVista(c); Scene.BAR -> BarVista(c)
            Scene.MILL -> MillVista(c); Scene.MAP -> MapVista(c); Scene.WATCH -> WatchVista(c); Scene.SYNTH -> SynthVista(c); Scene.NONE -> null
        }
        /** Чи є в теми краєвид. «Простий вигляд» — спокійний: під великими літерами лишається рівне тло. */
        fun shown(c: ChatColors) = c.scene != Scene.NONE && !Prefs.simple.value
        /** Список чатів уже на екрані — готуємо краєвид наперед (не на головному потоці): чат відкриється без ривка. */
        fun warm(c: ChatColors) { if (shown(c)) { Soft.warm(); of(c) } }
    }
}

/** Окремий шар: щокадру перемальовуємо лише краєвид, а не записуємо наново весь екран. */
internal fun Modifier.vista(c: ChatColors, k: VistaClock): Modifier = graphicsLayer().drawWithCache {
    val v = Vista.of(c) ?: return@drawWithCache onDrawBehind {}
    if (size.minDimension < 1f) return@drawWithCache onDrawBehind {}
    VistaDay.scene = c.scene; val t0 = System.nanoTime(); with(v) { fit() }; VistaDay.built = (System.nanoTime() - t0) / 1_000_000f; var first = true
    onDrawBehind { k.tick; val t1 = if (first) System.nanoTime() else 0L; with(v) { show(k) }; if (first) { first = false; VistaDay.built += (System.nanoTime() - t1) / 1_000_000f } }
}

// ---------- спільні цеглинки ----------

/** Риски на воді: заокруглені прямокутники відеокарта малює однією пачкою, лінії з круглими кінцями — кожну окремо. */
internal class Dashes {
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); private var cv: android.graphics.Canvas? = null
    fun on(d: DrawScope, c: Color) { cv = d.drawContext.canvas.nativeCanvas; p.color = android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()) }
    fun dash(x: Float, y: Float, long: Float, thick: Float, a: Float) { val v = (255 * a).toInt().coerceIn(0, 255); if (v < 3) return; p.alpha = v; cv!!.drawRoundRect(x - long / 2, y - thick / 2, x + long / 2, y + thick / 2, thick / 2, thick / 2, p) }
}

/**
 * М'яка пляма: вогник, дим, туман, промінь сяйва. Одна крихітна текстура на всіх, колір — від пензля: відеокарта накладає їх десятками за один захід,
 * а градієнт на кожну — окрема робота. Користується лише головна нитка.
 */
internal class Soft private constructor(w: Int, h: Int, shape: (Float, Float) -> Float) {
    private val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ALPHA_8).apply {
        val row = rowBytes; val b = ByteArray(row * h); for (y in 0 until h) for (x in 0 until w) b[y * row + x] = (shape((x + .5f) / w * 2 - 1, (y + .5f) / h * 2 - 1).coerceIn(0f, 1f) * 255).toInt().toByte()
        copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(b)) }
    private val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG); private val r = android.graphics.RectF(); private var cv: android.graphics.Canvas? = null; private var u = 1f
    /** Далі — кольором [c]; [add] — світло додається до того, що під ним. */
    fun on(d: DrawScope, u: Float, c: Color, add: Boolean = false): Soft { cv = d.drawContext.canvas.nativeCanvas; this.u = u; p.color = android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()); p.xfermode = if (add) ADD else null; return this }
    /** Центр, розміри й сила. */
    fun put(x: Float, y: Float, w: Float, h: Float, a: Float) { val v = (a * 255).toInt().coerceIn(0, 255); if (v < 2) return; p.alpha = v; r.set((x - w / 2) * u, (y - h / 2) * u, (x + w / 2) * u, (y + h / 2) * u); cv!!.drawBitmap(bmp, null, r, p) }
    companion object {
        private val ADD = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)
        /** Порахувати всі плями наперед, у фоні: інакше це робить перший кадр краєвиду, просто під час відкриття чату. */
        fun warm() = listOf(dot, ray, cone, smoke, fume, bokeh).size
        val dot by lazy { Soft(64, 64) { x, y -> (exp(-4.4f * (x * x + y * y)) - .013f) / .987f } }
        /** Промінь сяйва: низ чіткий, вгору тане. */
        val ray by lazy { Soft(32, 128) { x, y -> val v = (y + 1) / 2; exp(-5.2f * x * x) * (1 - x * x) * if (v < .88f) (v / .88f).pow(2.1f) else ((1 - v) / .12f).pow(1.2f) } }
        /** Конус світла: вершина вгорі посередині, вниз ширшає й тане, краї м'які. */
        val cone by lazy { Soft(96, 128) { x, y -> val v = (y + 1) / 2; (1 - soft((abs(x) / (.05f + .95f * v) - .35f) / .65f)) * (1 - v).pow(1.25f) * soft(v * 14f) } }
        /** Клуб хмари: грудкуватий, з нерівним краєм; [fume] — він же для диму, краї тануть. */
        val smoke by lazy { puff(1.7f, 1f) }
        val fume by lazy { puff(1f, 1.5f) }
        private fun puff(edge: Float, fade: Float): Soft { val q = Random(8); val b = List(17) { val a = q.nextFloat() * 6.28f; val d = q.nextFloat() * .58f; floatArrayOf(cos(a) * d, sin(a) * d, 5f + q.nextFloat() * 16f, .34f + q.nextFloat() * .4f) }
            return Soft(96, 96) { x, y -> var v = 0f; for (g in b) v += g[3] * exp(-g[2] * (sq(x - g[0]) + sq(y - g[1]))); val r = x * x + y * y; (1 - exp(-v * .95f)) * soft((1 - r) * edge).pow(fade) } }
        /** Розмитий вогник, мов в об'єктиві: рівний кружок із ледь яснішим краєм. */
        val bokeh by lazy { Soft(96, 96) { x, y -> val r = sqrt(x * x + y * y); (.62f + .38f * (r / .9f).coerceAtMost(1f).pow(5)) * soft((1 - r) / .12f) } }
    }
}

/** Багато однакового одним викликом: овали одного розміру або рисочки одної товщини. Додали точки — намалювали — порожньо, можна наступний ряд. */
internal class Many {
    private var at = FloatArray(128); private var n = 0; private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND }
    fun add(x: Float, y: Float) { if (n + 2 > at.size) at = at.copyOf(n * 2); at[n++] = x; at[n++] = y }
    /** Овали [w] × [h] з центрами в точках: кругла крапка на стиснутому полотні. */
    fun ovals(cv: android.graphics.Canvas, w: Float, h: Float, c: Color, a: Float) { val k = h / w; for (i in 1 until n step 2) at[i] /= k; paint(w, c, a); cv.save(); cv.scale(1f, k); cv.drawPoints(at, 0, n, p); cv.restore(); n = 0 }
    /** Рисочки: точки йдуть парами, початок і кінець. */
    fun lines(cv: android.graphics.Canvas, w: Float, c: Color, a: Float) { paint(w, c, a); cv.drawLines(at, 0, n, p); n = 0 }
    private fun paint(w: Float, c: Color, a: Float) { p.color = android.graphics.Color.argb((a * 255).toInt(), (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()); p.strokeWidth = w }
}

/** Зоряне небо: кожна миготить по-своєму, кілька більших — хрестиком. */
internal class Stars(seed: Int, many: Int, big: Int) {
    private class Star(val x: Float, val y: Float, val r: Float, val f: Float, val w: Float)
    private val q = Random(seed)
    private val all = List(many) { Star(q.nextFloat() * 400f, q.nextFloat().pow(1.3f), .35f + q.nextFloat() * q.nextFloat() * .95f, q.nextFloat() * 6.28f, .5f + q.nextFloat() * 1.8f) }
    private val few = List(big) { Star(26f + q.nextFloat() * 348f, .10f + q.nextFloat() * .55f, 3.4f + q.nextFloat() * 4f, q.nextFloat() * 6.28f, .35f + q.nextFloat() * .5f) }
    fun draw(d: DrawScope, t: Float, u: Float, tall: Float, dx: Float, dy: Float, c: Color, a: Float) { if (a < .02f) return; with(d) {
        for (s in all) drawCircle(c, s.r * u, Offset((s.x + dx) * u, (s.y * tall + dy) * u), alpha = a * (.30f + .62f * sq(.5f + .5f * sin(t * s.w + s.f))) * (1f - s.y * .5f))
        for (s in few) { val g = sq(.5f + .5f * sin(t * s.w + s.f)); val z = s.r * u * (.55f + .6f * g); withTransform({ translate((s.x + dx) * u, (s.y * tall + dy) * u); scale(z, z, Offset.Zero) }) { drawPath(STAR4, c, alpha = a * (.15f + .8f * g)) } }
    } }
    private companion object { val STAR4 = Path().apply { moveTo(0f, -1f); quadraticTo(.1f, 0f, .7f, 0f); quadraticTo(.1f, 0f, 0f, 1f); quadraticTo(-.1f, 0f, -.7f, 0f); quadraticTo(-.1f, 0f, 0f, -1f) } }
}

/** Зграя: раз на [every] с перелітає екран за [fly] с, щоразу з іншого боку, на іншій висоті ([from]..[to] — частки неба) і в іншому складі. */
internal class Flock(private val seed: Int, private val every: Float, private val fly: Float, private val small: Float, private val big: Float, private val from: Float, private val to: Float) {
    private val path = Path()
    fun draw(d: DrawScope, t: Float, u: Float, tall: Float, pan: Float, c: Color, a: Float, w: Float) {
        val n = floor(t / every); val q = (t - n * every) / fly; if (a < .05f || q > 1f) return
        val r = Random(n.toInt() * 131 + seed); val right = r.nextBoolean(); val high = tall * mix(from, to, r.nextFloat()); val many = 5 + r.nextInt(6); val s0 = mix(small, big, r.nextFloat()); path.rewind()
        for (i in 0 until many) { val row = (i + 1) / 2; val x = -50f + 510f * q - row * s0 * 1.9f - r.nextFloat() * 4f; val y = high + row * (if (i % 2 == 0) 1 else -1) * s0 * .85f - 48f * sin(q * 2.8f) + sin(t * .9f + i) * 2.3f
            path.gull(if (right) x else 400f - x, y + pan * 6f, s0 * (1f - row * .06f), mix(sin(t * (5.4f + r.nextFloat()) + i * 1.2f), .3f, soft(sin(t * .55f + i * .25f) * 2f))) }
        with(d) { scale(u, u, Offset.Zero) { drawPath(path, c, alpha = a, style = Stroke(w, cap = StrokeCap.Round)) } }
    }
}

internal fun fract(x: Float) = x - floor(x)
/** Значення за ключами (час 0..1 по колу), між ними м'яко. */
internal fun keyed(p: Float, keys: FloatArray): Float {
    val n = keys.size / 2
    for (i in 0 until n) { val a = keys[i * 2]; val last = i == n - 1; val b = if (last) keys[0] + 1f else keys[i * 2 + 2]; val q = if (last && p < keys[0]) p + 1f else p
        if (q >= a && q < b) return mix(keys[i * 2 + 1], if (last) keys[1] else keys[i * 2 + 3], soft((q - a) / (b - a))) }
    return keys[1]
}

/** Хребет: круглі вершини за точками ([pts] — частка ширини до висоти над [base]), дрібний нерівний край, ліс — [wood] (висота дерев). */
internal fun ridge(base: Float, seed: Int, pts: List<Pair<Float, Float>>, rough: Float = 1f, wood: Float = 0f, floor: Float = base, from: Float = -24f, to: Float = 424f): Path = Path().apply {
    val r = Random(seed); moveTo(from, floor); var x = from; var n = 0f; var next = from
    fun top(x: Float): Float { val q = (x / 400f); val i = pts.indexOfLast { it.first <= q }.coerceIn(0, pts.size - 2); val a = pts[i]; val b = pts[i + 1]; val f = ((q - a.first) / (b.first - a.first)).coerceIn(0f, 1f); return mix(a.second, b.second, (f + soft(f)) / 2) }
    while (x <= to) {
        n += (r.nextFloat() - .5f) * 1.5f * rough; n *= .82f; val y = base - max(0f, top(x) + n * min(1f, top(x) / 10f)); lineTo(x, y)
        if (wood > 0f && x >= next && base - y > 2f) { val t = wood * (.35f + r.nextFloat() * .65f) * min(1f, .45f + (base - y) / 40f); val w = t * .2f; lineTo(x + w * .5f, y - t); lineTo(x + w, y); next = x + w * (.7f + r.nextFloat() * 1.6f) }
        x += 1.3f
    }
    lineTo(to, floor); close()
}

/** Ялина: стовбур по центру, гілки східцями вниз, трохи нерівні. */
internal fun Path.spruce(x: Float, base: Float, tall: Float, r: Random) {
    val n = (tall / 5f).toInt().coerceIn(7, 26); val half = tall * .17f; moveTo(x, base - tall)
    for (i in 1..n) { val q = i / n.toFloat(); val w = half * q.pow(.9f) * (.82f + r.nextFloat() * .36f); val y = base - tall * (1 - q * .94f); lineTo(x + w, y); if (i < n) lineTo(x + w * .42f, y - tall * .012f) }
    lineTo(x + half * .1f, base - tall * .05f); lineTo(x + half * .1f, base + 3f); lineTo(x - half * .1f, base + 3f); lineTo(x - half * .1f, base - tall * .05f)
    for (i in n downTo 1) { val q = i / n.toFloat(); val w = half * q.pow(.9f) * (.82f + r.nextFloat() * .36f); val y = base - tall * (1 - q * .94f); if (i < n) lineTo(x - w * .42f, y - tall * .012f); lineTo(x - w, y) }
    close()
}

/** Птах здалеку: два помахи крил; [f] −1..1 — де зараз крила. */
internal fun Path.gull(x: Float, y: Float, s: Float, f: Float) { moveTo(x - s, y - s * .32f * f); quadraticTo(x - s * .5f, y - s * (.42f * f + .16f), x, y); quadraticTo(x + s * .5f, y - s * (.42f * f + .16f), x + s, y - s * .32f * f) }

/** Гостра засніжена гора: [body] — силует, [lit] — освітлений схил із ламаним краєм. */
internal fun alp(x: Float, base: Float, h: Float, wl: Float, wr: Float, r: Random, body: Path, lit: Path) {
    val n = 11; fun j(k: Float) = (r.nextFloat() - .5f) * k
    body.moveTo(x - wl, base); for (i in 1 until n) { val q = i / n.toFloat(); body.lineTo(x - wl * (1 - q) + j(wl * .06f), base - h * q.pow(1.15f) + j(h * .035f)) }; body.lineTo(x, base - h); lit.moveTo(x, base - h)
    for (i in n - 1 downTo 1) { val q = i / n.toFloat(); val px = x + wr * (1 - q) + j(wr * .06f); val py = base - h * q.pow(1.15f) + j(h * .035f); body.lineTo(px, py); lit.lineTo(px, py) }
    body.lineTo(x + wr, base); body.close(); lit.lineTo(x + wr, base)
    var side = 1f; for (i in 0..8) { val q = i / 9f; lit.lineTo(x + wr * (1 - q) * (.20f + .15f * side + j(.12f)), base - h * q); side = -side }; lit.close()
}
