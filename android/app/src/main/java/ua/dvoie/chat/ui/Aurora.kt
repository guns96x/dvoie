package ua.dvoie.chat.ui

import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.cos
import kotlin.math.sin

/**
 * «Аврора»: глибокий фон із м'якими плямами світла, що повільно пливуть, тонка плівкова
 * зернистість, і скло поверх — без рамок, лише блик по верхньому краю.
 */
object Aurora {
    /** Лише для налагодження: вимкнути розмиття. */
    @JvmField var noHaze = false
    /**
     * Чи розмивати під склом. Android 8–11 цього не вміє, і крізь майже прозору шапку чату було видно повідомлення під нею. На Android 12 (31) бібліотека перемальовує скло
     * перед кожним кадром: поки чат живий, процесор був зайнятий на 45 % замість 32 (емулятор, 25.12.2026). Тож там скло просто щільне: на око те саме.
     */
    val blurs = android.os.Build.VERSION.SDK_INT >= 32
    /** Лише для налагодження: без м'яких тіней (вимір плавності). */
    @JvmField var noShadow = false
    /** Лише для налагодження: імітувати абсолютну тишу під час запису. */
    @JvmField var debugSilent = false
    fun base(c: ChatColors) = c.look?.base ?: if (c.dark) Color(0xFF1C1836) else Color(0xFFF4F1FB)
    fun glassFill(c: ChatColors) = c.look?.glassFill ?: if (c.dark) Color(0x17FFFFFF) else Color(0x8CFFFFFF)
    fun glassStrong(c: ChatColors) = c.look?.glassStrong ?: if (c.dark) Color(0xF0282249) else Color(0xF5FFFFFF)
    fun glassLine(c: ChatColors) = c.look?.glassLine ?: if (c.dark) Color(0x24FFFFFF) else Color(0xB3FFFFFF)
    /** Колір тіні під склом: глибока ніч у темній темі, приглушений фіолет у світлій. */
    fun shadow(c: ChatColors) = c.look?.shadow ?: if (c.dark) Color(0x99050311) else Color(0x402A1F6B)
    /**
     * Тінь під кольоровим елементом (своя бульбашка, кнопка надсилання): у темних темах — м'яке сяйво акценту,
     * у світлих — звичайна нейтральна тінь (кольорове «сяйво» на світлому тлі виглядало брудною плямою), у рівних — жодної.
     */
    fun glow(c: ChatColors, a: Float): Color = when {
        c.look?.flat == true -> Color.Transparent
        c.dark -> c.accent.copy(alpha = a)
        else -> shadow(c).let { it.copy(alpha = it.alpha * 0.85f) }
    }
    /** Кольори плям: фіолет теми, трояндовий, бірюзовий — три різні «температури» дають глибину. */
    fun blobs(c: ChatColors): List<Color> = c.look?.blobs ?:
        if (c.dark) listOf(lerp(c.accent, Color(0xFF5A35F0), 0.5f), lerp(c.accent2, Color(0xFFD45AC4), 0.45f), Color(0xFF1FA3C2))
        else listOf(c.accent.copy(alpha = 0.5f), c.accent2.copy(alpha = 0.4f), Color(0xFF5FC8E0).copy(alpha = 0.4f))
}

/** Розмиття вмісту під склом (шапка й поле вводу в чаті); null — скло без розмиття. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** Плівкова зернистість: крихітна плитка шуму, повторена на весь екран (дає «дорогу» фактуру замість пластику). */
object Grain {
    val tile: ImageBitmap by lazy {
        val n = 128
        val r = java.util.Random(7)
        val px = IntArray(n * n) {
            val v = r.nextInt(256)
            val a = 6 + r.nextInt(14)
            android.graphics.Color.argb(a, v, v, v)
        }
        android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val brush: ShaderBrush by lazy { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
}

/**
 * Фон «Аврора». [variant] зсуває плями, щоб різні екрани не виглядали однаково. [hidden] — його все одно закриває своє фото чи шпалера: не малюємо й не рухаємо.
 * Сцена теми час від часу оживає сама ([SelfPlay]); [rest] — зараз не час: гортають, відкрита шторка.
 */
@Composable
internal fun AuroraBackground(modifier: Modifier = Modifier, variant: Int = 0, hidden: Boolean = false, rest: () -> Boolean = { false }, flow: ScrollSpeed? = null, content: @Composable BoxScope.() -> Unit = {}) {
    val c = LocalChat.current
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 550
    val vista = variant == 1 && !hidden && Vista.shown(c)   // у чаті — живий краєвид на весь екран (ui/Vista.kt)
    val stage = rememberStage(c, quiet = true, rest = rest)   // живі деталі стилю (ui/Life.kt)
    SelfPlay(stage, c, on = !hidden && !vista && !Prefs.simple.value, rest = rest)   // «Простий вигляд» — спокійний: там нічого саме не рухається
    // сцена стилю: у списку — в шапці, у чаті — приглушено внизу; окремим шаром, щоб не перемальовувати
    val scene: @Composable BoxScope.() -> Unit = {
        if (hidden) Unit else if (vista) { val k = rememberVistaClock(flow); Spacer(Modifier.matchParentSize().then(remember(c, k) { Modifier.vista(c, k) })) }
        else if (c.scenic) Spacer(if (variant == 0) Modifier.fillMaxWidth().height(if (compact) 100.dp else 216.dp).then(rememberScene(c, if (compact) .55f else 0f, stage = stage))
            else Modifier.matchParentSize().then(rememberScene(c, if (c.horizon) .57f else .62f, .82f, stage)))
        else Spacer(Modifier.matchParentSize().then(rememberScene(c, stage = stage)))
    }
    if (c.horizon) {
        Box(modifier.background(c.bg).wakes()) { scene(); content() }
        return
    }
    val cols = Aurora.blobs(c)
    val look = c.look
    val alpha = look?.blobAlpha ?: if (c.dark) 0.44f else 0.38f   // 10.12: спокійніше (було 0.62 / 0.5) — менше ряботи під текстом
    val still = hidden || vista || look != null && !look.animated
    // Плями пливуть повільно (оберт — 30 с, до ~16 px/с): ~15 оновлень на секунду оку не відрізнити від 60,
    // а перемальовувати три великі градієнти на весь екран щокадру — зайва робота відеочипа й батарея.
    // Ніхто не торкався 20 с або енергозбереження — плями плавно спиняються ([Awake]) і екран не перемальовується зовсім.
    val phase = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        fun go() = Awake.on.value && !Awake.save.value
        var speed = 0f; var last = 0L
        while (true) {
            if (speed < .02f && !go()) { speed = 0f; last = 0L; androidx.compose.runtime.snapshotFlow { go() }.first { it } }
            androidx.compose.runtime.withFrameMillis { ms ->
                val dt = if (last == 0L) 0f else (ms - last).coerceAtMost(100L).toFloat(); last = ms
                speed += ((if (go()) 1f else 0f) - speed) * dt / 800f
                phase.floatValue = (phase.floatValue + dt / 30_000f * 6.2832f * speed) % 6.2832f
            }
            kotlinx.coroutines.delay(60)
        }
    }
    Box(modifier.background(Aurora.base(c)).wakes()) {
        // Плями — в окремому шарі: щокадрово перемальовується лише він, а не весь екран зі склом і тінями
        if (!hidden && !vista) Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind {
            val ph = if (still) 1f else phase.value
            val w = size.width; val h = size.height
            val spots = if (variant == 0) listOf(
                Triple(0.0f to 0.02f, 1.0f, 0),
                Triple(1.05f to 0.45f, 0.8f, 1),
                Triple(0.15f to 1.0f, 0.85f, 2),
            ) else listOf(
                Triple(1.05f to 0.08f, 0.95f, 0),
                Triple(-0.05f to 0.6f, 0.8f, 1),
                Triple(0.85f to 1.05f, 0.75f, 2),
            )
            spots.forEachIndexed { i, (p, r, ci) ->
                val dx = cos(ph + i * 2.1f) * w * 0.07f
                val dy = sin(ph + i * 1.3f) * h * 0.04f
                val center = Offset(p.first * w + dx, p.second * h + dy)
                val rad = w * r
                drawCircle(
                    Brush.radialGradient(
                        0f to cols[ci].copy(alpha = alpha), 0.45f to cols[ci].copy(alpha = alpha * 0.4f), 1f to Color.Transparent,
                        center = center, radius = rad
                    ),
                    radius = rad, center = center
                )
            }
            // м'яка віньєтка: краї глибші, центр «світиться»
            drawRect(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (c.dark) 0.35f else 0.06f),
                center = Offset(w / 2, h * 0.45f), radius = h * 0.75f))
        })
        // Фактура стилю (зерно, шкіра, сталь…) — нерухома, окремим шаром
        if (!hidden && !vista) Textures.brush(c)?.let { b ->
            Spacer(Modifier.matchParentSize().graphicsLayer(alpha = Textures.alpha(c)).background(b))
        }
        scene()   // над фактурою: на картинці вона лише каламутить
        content()
    }
}

/**
 * Скло: напівпрозора заливка (або справжнє розмиття того, що під ним, якщо задано [LocalHaze]),
 * ледь помітна зернистість, світловий блик по верхньому краю — без рамки по периметру.
 * [depth] — м'яка тінь лише зовні форми.
 */
@Composable
fun Modifier.glass(shape: Shape = Rd.l, strong: Boolean = false, depth: Dp = 0.dp, opaque: Boolean = false): Modifier {
    val c = LocalChat.current
    if (c.horizon) return this.clip(shape).background(if (strong || opaque) c.card else c.inputBar)
    val hz = LocalHaze.current
    val fill = (if (strong) Aurora.glassStrong(c) else Aurora.glassFill(c)).let { if (opaque) it.copy(alpha = 1f) else it }
    val rim = Brush.verticalGradient(
        0f to (c.look?.glassLine ?: if (c.dark) Color.White.copy(alpha = 0.22f) else Color.White),
        0.5f to Color.Transparent, 1f to (if (c.dark) Color.Transparent else Color(0x141B1543))
    )
    val sheen = Brush.verticalGradient(
        0f to (if (c.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.35f)), 0.6f to Color.Transparent
    )
    val base = this.softShadow(shape, depth, Aurora.shadow(c)).clip(shape)
    // майже непрозоре скло розмиття однаково ховає — тоді не розмиваємо взагалі: під час гортання це половина поверхонь
    // під склом рухаються повідомлення, а розмити їх нічим: крізь майже прозоре скло їх було б видно поверх напису
    val filled = if (hz != null && !Aurora.blurs && fill.alpha < .9f) base.background(Aurora.base(c).copy(alpha = .95f)).background(fill)
    else if (hz != null && fill.alpha < .9f)
        base.hazeEffect(hz, HazeStyle(
            backgroundColor = Aurora.base(c),
            tints = if (strong) listOf(HazeTint(fill))
                else listOf(HazeTint(Aurora.base(c).copy(alpha = if (c.dark) 0.62f else 0.55f)), HazeTint(fill)),
            blurRadius = 24.dp, noiseFactor = 0.05f,
        )) {
            // розмиваємо зменшену втричі картинку — на око те саме (радіус 24 dp), а роботи вчетверо менше: гортання плавне
            @OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)
            inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.33f)
        }
    else base.background(fill)
    return filled.background(sheen).background(Grain.brush, alpha = if (c.dark) 0.35f else 0.2f).border(0.8.dp, rim, shape)
}

/** Нерухомий фон «Аврора» для другорядних екранів (налаштування, нотатки, профіль). */
fun Modifier.auroraStatic(c: ChatColors): Modifier = if (c.horizon) this.background(c.bg)
else this.background(Aurora.base(c)).drawBehind {
    val cols = Aurora.blobs(c)
    val a = if (c.dark) 0.4f else 0.3f
    listOf(Triple(Offset(size.width * 1.0f, size.height * 0.05f), size.width * 0.9f, 0),
        Triple(Offset(0f, size.height * 0.72f), size.width * 0.8f, 1)).forEach { (o, r, i) ->
        drawCircle(Brush.radialGradient(0f to cols[i].copy(alpha = a), 0.45f to cols[i].copy(alpha = a * 0.4f), 1f to Color.Transparent,
            center = o, radius = r), r, o)
    }
    Textures.brush(c)?.let { drawRect(it, alpha = Textures.alpha(c)) }
}

/**
 * Фактури стилів: маленькі плитки, згенеровані один раз у коді й повторені на весь екран.
 * Без картинок у застосунку і без навантаження під час гортання.
 */
object Textures {
    /** Намалювати фактуру стилю наперед і не в потоці екрана: шкіра «Бурбона» рахується десятки мілісекунд, і саме на першому кадрі. */
    fun warm(c: ChatColors?) { kotlin.concurrent.thread(name = "texture", priority = Thread.NORM_PRIORITY - 1) { runCatching { brush(c ?: LightChat) } } }
    fun brush(c: ChatColors): ShaderBrush? = when (c.look?.texture ?: Texture.GRAIN) {
        Texture.GRAIN -> Grain.brush
        Texture.LEATHER -> leather
        Texture.BRUSHED -> brushed
        Texture.CANVAS -> canvas
        Texture.GRID -> grid
        Texture.PAPER -> paper
        Texture.NONE -> null
    }

    fun alpha(c: ChatColors): Float = (if (c.look == null) (if (c.dark) 0.55f else 0.35f) else 1f) * (c.look?.textureAlpha ?: 1f)

    private fun tile(n: Int, px: IntArray) = ShaderBrush(ImageShader(
        android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap(),
        TileMode.Repeated, TileMode.Repeated))

    /** Світлий (v > 0) або темний (v < 0) напівпрозорий піксель. */
    private fun shade(v: Float, light: Int, dark: Int): Int =
        if (v >= 0) android.graphics.Color.argb((v * light).toInt().coerceIn(0, 255), 255, 255, 255)
        else android.graphics.Color.argb((-v * dark).toInt().coerceIn(0, 255), 0, 0, 0)

    /** Шкіра: «горбики» (клітини Вороного) зі світлою серединою й темними складками між ними. */
    private val leather by lazy {
        val n = 256; val cell = 16; val g = n / cell
        val r = java.util.Random(11)
        val pts = Array(g * g) { floatArrayOf(r.nextFloat() * cell, r.nextFloat() * cell) }
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val cx = x / cell; val cy = y / cell
            var d1 = 1e9f; var d2 = 1e9f
            for (oy in -1..1) for (ox in -1..1) {
                val gx = cx + ox; val gy = cy + oy
                val p = pts[((gy + g) % g) * g + (gx + g) % g]
                val dx = gx * cell + p[0] - x; val dy = gy * cell + p[1] - y
                val d = kotlin.math.sqrt(dx * dx + dy * dy)
                if (d < d1) { d2 = d1; d1 = d } else if (d < d2) d2 = d
            }
            val edge = d2 - d1
            val noise = (r.nextFloat() - 0.5f) * 0.25f
            val v = if (edge < 1.6f) -(1f - edge / 1.6f) * 0.9f + noise else (1f - (d1 / 11f).coerceAtMost(1f)) * 0.55f + noise
            px[y * n + x] = shade(v, 34, 120)
        }
        tile(n, px)
    }

    /** Шліфована сталь: тонкі горизонтальні риски різної яскравості. */
    private val brushed by lazy {
        val n = 256
        val r = java.util.Random(5)
        val px = IntArray(n * n)
        for (y in 0 until n) {
            val row = r.nextGaussian().toFloat() * 0.45f
            // повільна хвиля вздовж рядка — риска то яскравіша, то тьмяніша
            val knots = FloatArray(9) { r.nextGaussian().toFloat() * 0.5f }.also { it[8] = it[0] }
            for (x in 0 until n) {
                val t = x / 32f; val i = t.toInt(); val f = t - i
                val wave = knots[i] * (1 - f) + knots[i + 1] * f
                val v = (row + wave * 0.6f + (r.nextFloat() - 0.5f) * 0.3f).coerceIn(-1f, 1f)
                px[y * n + x] = shade(v, 30, 46)
            }
        }
        tile(n, px)
    }

    /** Тканина (як польова форма): переплетення ниток по 4 пікселі. */
    private val canvas by lazy {
        val n = 128
        val r = java.util.Random(3)
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val over = ((x / 4) + (y / 4)) % 2 == 0
            val t = if (over) kotlin.math.sin(Math.PI * ((y % 4) + 0.5) / 4).toFloat() else kotlin.math.sin(Math.PI * ((x % 4) + 0.5) / 4).toFloat()
            val v = (t - 0.55f) * 0.9f + (r.nextFloat() - 0.5f) * 0.3f
            px[y * n + x] = shade(v, 26, 70)
        }
        tile(n, px)
    }

    /** Неонова сітка: тонкі блакитні лінії з яскравішими вузлами. */
    private val grid by lazy {
        val n = 96
        val px = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val onX = x == 0; val onY = y == 0
            val a = when { onX && onY -> 70; onX || onY -> 20; else -> 0 }
            px[y * n + x] = android.graphics.Color.argb(a, 0, 229, 255)
        }
        tile(n, px)
    }

    /** Папір: дрібне зерно й рідкі волокна. */
    private val paper by lazy {
        val n = 256
        val r = java.util.Random(9)
        val v = FloatArray(n * n) { (r.nextFloat() - 0.5f) * 0.5f }
        repeat(160) {
            var x = r.nextFloat() * n; var y = r.nextFloat() * n
            val ang = r.nextFloat() * 6.283f; val len = 6 + r.nextInt(18)
            repeat(len) {
                val i = ((y.toInt() % n + n) % n) * n + ((x.toInt() % n + n) % n)
                v[i] -= 0.8f
                x += kotlin.math.cos(ang); y += kotlin.math.sin(ang)
            }
        }
        tile(n, IntArray(n * n) { shade(v[it].coerceIn(-1f, 1f), 40, 22) })
    }
}

/**
 * Обідок по краю форми, яку вже обрізано ([clip]): зовнішню половину лінії зріже сам обріз. Звичайний border для довільної форми (бульбашка з хвостиком) заводить
 * картинку на всю бульбашку й малює її процесором на кожне перемальовування — на повний екран розмови це десяток таких за кадр (24.12.2026).
 */
internal fun Modifier.rim(shape: Shape, w: Dp, b: Brush): Modifier = drawWithCache {
    val o = shape.createOutline(size, layoutDirection, this); val s = androidx.compose.ui.graphics.drawscope.Stroke(w.toPx() * 2)
    onDrawWithContent { drawContent(); drawOutline(o, b, style = s) }
}

/**
 * М'яка тінь лише ЗОВНІ форми. Системна тінь (elevation) під напівпрозорим склом просвічує
 * прямокутними плямами — тому для скла малюємо власну: розмита копія форми трохи нижче,
 * а внутрішня частина вирізана.
 */
fun Modifier.softShadow(shape: Shape, depth: Dp, color: Color): Modifier =
    if (depth <= 0.dp || color.alpha == 0f || android.os.Build.VERSION.SDK_INT < 28 || Aurora.noShadow) this   // до Android 9 розмиття на GPU не працює
    else this.drawWithCache {
        // Розмиття — дорога операція (рахує процесор), тому маска спільна на всі однакові кути: розмиваємо найменший зразок ОДИН раз,
        // а під потрібний розмір лише розтягуємо його середину. Раніше кожна бульбашка мала власну, а поле, шапка чи стрічка запису
        // розмивались наново на кожному кадрі, поки міняли розмір, — звідси йшли ривки.
        val d = depth.toPx(); val dy = d * 0.4f; val even = { v: Float -> (kotlin.math.ceil(v / 2f) * 2f).toInt() }
        val pad = even(d * 2.5f + dy)
        val outline = shape.createOutline(size, layoutDirection, this@drawWithCache)
        val rr = when (outline) {
            is androidx.compose.ui.graphics.Outline.Rounded -> outline.roundRect
            is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.geometry.RoundRect(outline.rect, androidx.compose.ui.geometry.CornerRadius.Zero)
            else -> null
        }
        // далі від краю, ніж кут і розмиття, тінь уже рівна — там її можна тягти
        // бульбашка з хвостиком: не заокруглений прямокутник, але теж рівна посередині — маска й для неї спільна
        val tail = if (rr == null && shape is BubbleShape) maxOf(shape.radius, 16f).dp.toPx() + TAIL.toPx() else 0f
        val reach = if (rr == null) (if (tail > 0f) even(tail + d * 2f + dy) else 0) else even(maxOf(rr.topLeftCornerRadius.x, rr.topRightCornerRadius.x, maxOf(rr.bottomLeftCornerRadius.x, rr.bottomRightCornerRadius.x)) + d * 2f + dy)
        val sx = reach > 0 && size.width > reach * 2 + 8; val sy = reach > 0 && size.height > reach * 2 + 8
        val tw = if (sx) reach * 2f + 8 else size.width; val th = if (sy) reach * 2f + 8 else size.height
        val key = rr?.let { ShadeKey(it.topLeftCornerRadius.x, it.topRightCornerRadius.x, it.bottomRightCornerRadius.x, it.bottomLeftCornerRadius.x, d, tw, th) } ?: if (tail > 0f) ShadeKey(0f, 0f, 0f, 0f, d, tw, th, shape) else null
        val mask = key?.let { shades.get(it) } ?: run {
            val p = androidx.compose.ui.graphics.Path()
            if (rr != null) p.addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, tw, th, rr.topLeftCornerRadius, rr.topRightCornerRadius, rr.bottomRightCornerRadius, rr.bottomLeftCornerRadius))
            else p.addOutline(if (tail > 0f) shape.createOutline(Size(tw, th), layoutDirection, this@drawWithCache) else outline)
            shade(p.asAndroidPath(), tw, th, d, dy, pad).also { if (key != null) shades.put(key, it) }
        }
        val tint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { this.color = color.toArgb() }
        fun cuts(stretch: Boolean, len: Float, px: Int): Pair<IntArray, FloatArray> { val e = ((pad + reach) * SHADE_K).toInt()
            return if (stretch) intArrayOf(0, e, px - e, px) to floatArrayOf(-pad.toFloat(), reach.toFloat(), len - reach, len + pad) else intArrayOf(0, px) to floatArrayOf(-pad.toFloat(), len + pad) }
        val (ax, bx) = cuts(sx, size.width, mask.width); val (ay, by) = cuts(sy, size.height, mask.height)
        val cells = buildList { for (x in 0 until ax.size - 1) for (y in 0 until ay.size - 1) if (!(sx && sy && x == 1 && y == 1))   // посередині форми тіні немає
            add(android.graphics.Rect(ax[x], ay[y], ax[x + 1], ay[y + 1]) to android.graphics.RectF(bx[x], by[y], bx[x + 1], by[y + 1])) }
        onDrawBehind { drawIntoCanvas { cv -> cells.forEach { (s, r) -> cv.nativeCanvas.drawBitmap(mask, s, r, tint) } } }
    }

private const val SHADE_K = 0.5f   // маска в половинній роздільності, 1 байт на піксель: м'якій тіні досить

private data class ShadeKey(val lt: Float, val rt: Float, val rb: Float, val lb: Float, val depth: Float, val w: Float, val h: Float, val shape: Shape? = null)

private val shades = object : android.util.LruCache<ShadeKey, android.graphics.Bitmap>(4 shl 20) {
    override fun sizeOf(key: ShadeKey, value: android.graphics.Bitmap) = value.allocationByteCount
}

/** Маска тіні: лише форма, колір і прозорість — під час малювання. Усередині самої форми тіні немає (скло напівпрозоре — інакше просвічує). */
private fun shade(path: android.graphics.Path, w: Float, h: Float, depth: Float, dy: Float, pad: Int): android.graphics.Bitmap {
    val mask = android.graphics.Bitmap.createBitmap(((w + pad * 2) * SHADE_K).toInt().coerceAtLeast(1), ((h + pad * 2) * SHADE_K).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ALPHA_8)
    android.graphics.Canvas(mask).apply {
        scale(SHADE_K, SHADE_K); translate(pad.toFloat(), pad.toFloat())
        save(); translate(0f, dy)
        drawPath(path, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { maskFilter = android.graphics.BlurMaskFilter(depth, android.graphics.BlurMaskFilter.Blur.NORMAL) })
        restore()
        drawPath(path, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) })
    }
    return mask
}
