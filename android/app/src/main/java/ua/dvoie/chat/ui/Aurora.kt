package ua.dvoie.chat.ui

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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.graphics.drawscope.DrawScope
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
    /** Фон-картинка стилю (поки жоден стиль не має — лише плями й фактура). */
    fun art(c: ChatColors): Int? = c.look?.art
    /** Кольори плям: фіолет теми, трояндовий, бірюзовий — три різні «температури» дають глибину. */
    fun blobs(c: ChatColors): List<Color> = c.look?.blobs ?:
        if (c.dark) listOf(lerp(c.accent, Color(0xFF5A35F0), 0.5f), lerp(c.accent2, Color(0xFFD45AC4), 0.45f), Color(0xFF1FA3C2))
        else listOf(c.accent.copy(alpha = 0.5f), c.accent2.copy(alpha = 0.4f), Color(0xFF5FC8E0).copy(alpha = 0.4f))
}

/** Розмиття вмісту під склом (шапка й поле вводу в чаті); null — скло без розмиття. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/**
 * Фони-картинки стилів: декодуємо один раз під розмір екрана (inSampleSize) і тримаємо лише поточний — ~8 МБ пам'яті.
 * Малюємо «на весь екран з обрізанням» (як ContentScale.Crop), зверху лягають плями й скло.
 */
object Wallpapers {
    private var key = 0
    private var bmp: ImageBitmap? = null
    fun get(res: Int): ImageBitmap? {
        if (res == key) return bmp
        val r = ua.dvoie.chat.data.Repo.app.resources
        val dm = r.displayMetrics
        bmp = runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeResource(r, res, o)
            var s = 1
            while (o.outWidth / (s * 2) >= dm.widthPixels && o.outHeight / (s * 2) >= dm.heightPixels) s *= 2
            android.graphics.BitmapFactory.decodeResource(r, res, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
        }.getOrNull()
        key = res
        return bmp
    }

    fun DrawScope.drawCover(img: ImageBitmap) {
        val sc = maxOf(size.width / img.width, size.height / img.height)
        val sw = (size.width / sc).toInt().coerceAtMost(img.width); val sh = (size.height / sc).toInt().coerceAtMost(img.height)
        drawImage(img, srcOffset = androidx.compose.ui.unit.IntOffset((img.width - sw) / 2, (img.height - sh) / 2),
            srcSize = androidx.compose.ui.unit.IntSize(sw, sh), dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium)
    }
}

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
 * «Сяйво» відповідає розмові: надіслали — спалахує рожева пляма, отримали — блакитна, і за ~1,5 с згасає.
 * Лише в стилях з [Look.aura]; анімується тільки шар плям.
 */
object AuraPulse {
    val tick = androidx.compose.runtime.mutableIntStateOf(0)
    @Volatile var mine = true
    fun fire(mine: Boolean) { this.mine = mine; tick.intValue++ }
}

/** Фон «Аврора». [variant] зсуває плями, щоб різні екрани не виглядали однаково. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, variant: Int = 0, content: @Composable BoxScope.() -> Unit = {}) {
    val c = LocalChat.current
    val t = rememberInfiniteTransition(label = "aurora")
    val phase = t.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(30000, easing = LinearEasing), RepeatMode.Restart), label = "ph")
    val cols = Aurora.blobs(c)
    val look = c.look
    val alpha = look?.blobAlpha ?: if (c.dark) 0.62f else 0.5f
    val still = look != null && !look.animated
    val art = Aurora.art(c)?.let { Wallpapers.get(it) }
    val pulse = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    if (look?.aura == true) androidx.compose.runtime.LaunchedEffect(AuraPulse.tick.intValue) {
        if (AuraPulse.tick.intValue > 0) { pulse.animateTo(1f, tween(180)); pulse.animateTo(0f, tween(1400, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    }
    Box(modifier.background(Aurora.base(c))) {
        // Фон-картинка стилю — нерухомий шар під плямами
        if (art != null) Spacer(Modifier.matchParentSize().drawBehind { with(Wallpapers) { drawCover(art) } })
        // Плями — в окремому шарі: щокадрово перемальовується лише він, а не весь екран зі склом і тінями
        Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind {
            val ph = if (still) 1f else phase.value
            val w = size.width; val h = size.height
            val spots = if (look?.aura == true) listOf(          // «Світло»: сяйво лише внизу
                Triple(0.26f to 0.99f, 0.78f, 0),           // як у макеті B: блакитне зліва й рожеве справа — за полем вводу
                Triple(0.78f to 0.98f, 0.72f, 1),
                Triple(0.5f to 1.18f, 0.6f, 2),
            ) else if (variant == 0) listOf(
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
                // спалах «Сяйва»: свою пляму (рожеву — моє, блакитну — вхідне) — яскравіше й ширше
                val boost = if (look?.aura == true && ci == (if (AuraPulse.mine) 1 else 0)) pulse.value else 0f
                val rad = w * r * (1f + 0.3f * boost)
                val a = (if (art != null) alpha * 0.3f else alpha) * (1f + 2.2f * boost)   // на картинці плями — лише легке «дихання» світла
                drawCircle(
                    Brush.radialGradient(
                        0f to cols[ci].copy(alpha = a), 0.45f to cols[ci].copy(alpha = a * 0.4f), 1f to Color.Transparent,
                        center = center, radius = rad
                    ),
                    radius = rad, center = center
                )
            }
            // м'яка віньєтка: краї глибші, центр «світиться» («Світло» — без неї: верх і так чорний)
            if (look?.aura != true) drawRect(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (c.dark) 0.35f else 0.06f),
                center = Offset(w / 2, h * 0.45f), radius = h * 0.75f))
        })
        // Фактура стилю (зерно, шкіра, сталь…) — нерухома, окремим шаром; на картинці фактура вже є
        if (art == null) Textures.brush(c)?.let { b ->
            Spacer(Modifier.matchParentSize().graphicsLayer(alpha = Textures.alpha(c)).background(b))
        }
        content()
    }
}

/**
 * Скло: напівпрозора заливка (або справжнє розмиття того, що під ним, якщо задано [LocalHaze]),
 * ледь помітна зернистість, світловий блик по верхньому краю — без рамки по периметру.
 * [depth] — м'яка тінь лише зовні форми.
 */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(24.dp), strong: Boolean = false, depth: Dp = 0.dp, opaque: Boolean = false): Modifier {
    val c = LocalChat.current
    val hz = LocalHaze.current
    // нові розкладки («Люди», «Під пальцем», «Моменти»): не скло, а пласка щільна картка з ледь видимим краєм, без тіней
    if (c.layout != Layout.CLASSIC)
        return this.clip(shape).background(if (strong || opaque) c.card else c.card.copy(alpha = 0.94f)).border(1.dp, Color.White.copy(alpha = 0.06f), shape)
    val fill = (if (strong) Aurora.glassStrong(c) else Aurora.glassFill(c)).let { if (opaque) it.copy(alpha = 1f) else it }
    // «Сяйво»: замість білого блику — ледь світна неонова нитка по всьому периметру (як у налаштуваннях)
    val rim = if (c.neon) Brush.linearGradient(c.outGradient.map { it.copy(alpha = 0.30f) })
    else Brush.verticalGradient(
        0f to (c.look?.glassLine ?: if (c.dark) Color.White.copy(alpha = 0.22f) else Color.White),
        0.5f to Color.Transparent, 1f to (if (c.dark) Color.Transparent else Color(0x141B1543))
    )
    val sheen = Brush.verticalGradient(
        0f to (if (c.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.35f)), 0.6f to Color.Transparent
    )
    val base = this.softShadow(shape, depth, Aurora.shadow(c)).clip(shape)
    val filled = if (hz != null && android.os.Build.VERSION.SDK_INT >= 31)
        base.hazeEffect(hz, HazeStyle(
            backgroundColor = Aurora.base(c),
            tints = if (strong) listOf(HazeTint(fill))
                else listOf(HazeTint(Aurora.base(c).copy(alpha = if (c.dark) 0.62f else 0.55f)), HazeTint(fill)),
            blurRadius = 24.dp, noiseFactor = 0.05f,
        )) {
            // розмиваємо зменшену вдвічі картинку — на око те саме (радіус 24 dp), а роботи вчетверо менше: гортання плавне
            @OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)
            inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.5f)
        }
    else base.background(fill)
    return filled.background(sheen).background(Grain.brush, alpha = if (c.dark) 0.35f else 0.2f).border(0.8.dp, rim, shape)
}

/** Нерухомий фон «Аврора» для другорядних екранів (налаштування, нотатки, профіль). */
fun Modifier.auroraStatic(c: ChatColors): Modifier = if (c.layout != Layout.CLASSIC) this.background(Aurora.base(c))   // нові розкладки — рівне тло, без плям
else this.background(Aurora.base(c)).drawBehind {
    val art = Aurora.art(c)?.let { Wallpapers.get(it) }
    if (art != null) with(Wallpapers) { drawCover(art) }
    val cols = Aurora.blobs(c)
    val a = (if (c.dark) 0.55f else 0.4f) * (if (art != null) 0.3f else 1f)
    (if (c.look?.aura == true) listOf(Triple(Offset(size.width * 0.2f, size.height * 1.05f), size.width * 0.8f, 0),
        Triple(Offset(size.width * 0.85f, size.height * 1.02f), size.width * 0.7f, 1))
    else listOf(Triple(Offset(size.width * 1.0f, size.height * 0.05f), size.width * 0.9f, 0),
        Triple(Offset(0f, size.height * 0.72f), size.width * 0.8f, 1))).forEach { (o, r, i) ->
        drawCircle(Brush.radialGradient(0f to cols[i].copy(alpha = a), 0.45f to cols[i].copy(alpha = a * 0.4f), 1f to Color.Transparent,
            center = o, radius = r), r, o)
    }
    if (art == null) Textures.brush(c)?.let { drawRect(it, alpha = Textures.alpha(c)) }
}

/**
 * Фактури стилів: маленькі плитки, згенеровані один раз у коді й повторені на весь екран.
 * Без картинок у застосунку і без навантаження під час гортання.
 */
object Textures {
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
 * М'яка тінь лише ЗОВНІ форми. Системна тінь (elevation) під напівпрозорим склом просвічує
 * прямокутними плямами — тому для скла малюємо власну: розмита копія форми трохи нижче,
 * а внутрішня частина вирізана.
 */
fun Modifier.softShadow(shape: Shape, depth: Dp, color: Color): Modifier =
    if (depth <= 0.dp || android.os.Build.VERSION.SDK_INT < 28 || Aurora.noShadow) this   // до Android 9 розмиття на GPU не працює
    else this.drawWithCache {
        val ap = androidx.compose.ui.graphics.Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }.asAndroidPath()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            maskFilter = android.graphics.BlurMaskFilter(depth.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        val dy = depth.toPx() * 0.4f
        // Розмиття — дорога операція. Рахуємо тінь ОДИН раз (коли бульбашка з'явилась чи змінила розмір) у маску
        // в половинній роздільності (1 байт на піксель), а на кожному кадрі лише малюємо її потрібним кольором.
        // Раніше розмиття перераховувалось на кожному кадрі гортання — стрічка йшла ривками.
        val pad = kotlin.math.ceil(depth.toPx() * 2.5f + dy).toInt()
        val k = 0.5f
        val mask = android.graphics.Bitmap.createBitmap(
            ((size.width + pad * 2) * k).toInt().coerceAtLeast(1), ((size.height + pad * 2) * k).toInt().coerceAtLeast(1),
            android.graphics.Bitmap.Config.ALPHA_8)
        android.graphics.Canvas(mask).apply {
            scale(k, k); translate(pad.toFloat(), pad.toFloat())
            paint.color = android.graphics.Color.BLACK   // маска — лише форма; колір і прозорість дає tint нижче
            save(); translate(0f, dy); drawPath(ap, paint); restore()
            // усередині форми тіні немає (скло напівпрозоре — інакше просвічує)
            drawPath(ap, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            })
        }
        val tint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { this.color = color.toArgb() }
        val dst = android.graphics.RectF(-pad.toFloat(), -pad.toFloat(), size.width + pad, size.height + pad)
        onDrawBehind { drawIntoCanvas { it.nativeCanvas.drawBitmap(mask, null, dst, tint) } }
    }
