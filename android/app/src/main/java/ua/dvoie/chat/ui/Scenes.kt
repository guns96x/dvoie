package ua.dvoie.chat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Сцена стилю — картинка в шапці, під чатом, у профілі, на екранах дзвінка й блокування.
 * Уся намальована кодом: контури рахуються раз на розмір, нічого не рухається за таймером і не розмивається.
 * «Проста» й «Чорна» — без сцени: рівні кольори й справжній чорний — їхня суть.
 */
enum class Scene { NONE, LAKE, LIGHTS, DAWN, BAR, MILL, MAP, WATCH, SYNTH, INK }

internal val ChatColors.scene: Scene get() = look?.scene ?: if (dark) Scene.LIGHTS else Scene.DAWN
internal val ChatColors.scenic get() = scene != Scene.NONE

/** [dim] — наскільки приглушити (під текстом), [heightFraction] — де закінчується картинка; вище й нижче вона тане у фоні стилю. */
internal fun Modifier.scene(c: ChatColors, dim: Float = 0f, heightFraction: Float = 1f, stage: Stage? = null, full: Boolean = false): Modifier = when (c.scene) {
    Scene.NONE -> if (stage == null) this else liveScene(c, stage, 0f, 1f) { _, _, _ -> emptyList() }
    Scene.LAKE -> lakeside(dim, heightFraction, stage, c, full)
    else -> liveScene(c, stage, dim, heightFraction, full) { w, h, px -> parts(c, w, h, px) }
}

/** Нерухомі частини сцени. Те, що [Lives] малює замість них, у спокої має збігатися з ними точка в точку (`LivesTest#restsAsItWas`): інакше тло блимає на початку й наприкінці руху. */
internal fun parts(c: ChatColors, w: Float, h: Float, px: Float): List<Part> = when (c.scene) {
    Scene.LIGHTS -> lights(c, w, h, px)
    Scene.DAWN -> dawn(c, w, h)
    Scene.BAR -> bar(c, w, h, px)
    Scene.MILL -> mill(c, w, h, px)
    Scene.MAP -> map(c, w, h, px)
    Scene.WATCH -> watch(c, w, h, px)
    Scene.SYNTH -> synth(c, w, h, px)
    Scene.INK -> ink(c, w, h, px)
    else -> emptyList()
}

/** Та сама сцена, але одна на всі рекомпозиції: інакше контури рахувались би наново щокадру (пульс аватарки на екрані дзвінка). */
@Composable
internal fun rememberScene(c: ChatColors, dim: Float = 0f, heightFraction: Float = 1f, stage: Stage? = null): Modifier =
    remember(c, dim, heightFraction, stage) { Modifier.scene(c, dim, heightFraction, stage) }

/** Те саме в одиницях сцени (ширина 400) — для частин, спільних із живими деталями ([Lives]). */
private fun DrawScope.inUnits(w: Float, draw: DrawScope.() -> Unit) = with(crisp()) { scale(w / 400f, w / 400f, Offset.Zero) { draw() } }

/** Силует хребта (і сосен на ньому, якщо [forest] > 0). Координати точок — частки від [w] і [h]. */
internal fun ridgePath(w: Float, h: Float, rng: Random, floor: Float, points: List<Pair<Float, Float>>, forest: Float = 0f): Path {
    val path = Path()
    path.moveTo(0f, h * floor)
    for ((a, b) in points.zipWithNext()) {
        val steps = ((b.first - a.first) * 270).toInt().coerceAtLeast(1)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = a.first + (b.first - a.first) * t
            val y = a.second + (b.second - a.second) * t +
                .005f * sin(x * 120f) + .003f * sin(x * 260f) + .006f * rng.nextFloat()
            path.lineTo(w * x, h * y.coerceAtMost(floor))
            if (forest > 0 && y < floor - .025f) {
                val tall = forest * (.08f + rng.nextFloat() * rng.nextFloat()) * h
                path.lineTo(x * w + tall * .12f, y * h - tall)
                path.lineTo(x * w + tall * .24f, y * h)
            }
        }
    }
    path.lineTo(w, floor * h)
    path.close()
    return path
}

/** Розмір предметів: у низькій шапці й у високому чаті вони однакові, не розтягуються. */
private fun unit(w: Float, h: Float) = minOf(h, w * .55f)

private fun glow(center: Offset, radius: Float, color: Color, a: Float) = Brush.radialGradient(
    0f to color.copy(alpha = a), .4f to color.copy(alpha = a * .42f), 1f to color.copy(alpha = 0f), center = center, radius = radius)

/** Аврора: північне сяйво над лісом. */
private fun lights(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(5)
    val base = Aurora.base(c)
    val teal = Color(0xFF45E3C2)
    val sky = Brush.verticalGradient(0f to lerp(base, Color.Black, .35f), .55f to lerp(base, c.accent, .12f),
        .82f to lerp(base, teal, .20f), 1f to base, endY = h)
    val stars = List(70) { Offset(w * rng.nextFloat(), h * rng.nextFloat() * .55f) }
    class Strip(val x: Float, val top: Float, val size: Size, val brush: Brush)
    val n = 180
    val strips = listOf(floatArrayOf(.50f, .085f, 5.2f, .4f, .46f, .50f), floatArrayOf(.62f, .055f, 7.4f, 2.6f, .40f, .62f),
        floatArrayOf(.40f, .06f, 4.1f, 4.4f, .30f, .28f)).flatMap { r ->
        List(n) { i ->
            val x = i / n.toFloat()
            val x0 = kotlin.math.floor(x * w); val x1 = kotlin.math.floor((i + 1) / n.toFloat() * w)
            val low = h * (r[0] + r[1] * sin(x * r[2] + r[3]) + .018f * sin(x * 23f + r[3]))
            // «складки» завіси: яскравість і довжина променів хвилюються вздовж стрічки
            val fold = .5f + .5f * sin(x * 31f + 3f * sin(x * 9f + r[3]))
            val ends = (minOf(x, 1f - x) * 7f).coerceIn(.25f, 1f)
            val len = h * r[4] * (.55f + .45f * fold)
            val a = r[5] * (.45f + .55f * fold) * ends
            Strip(x0, low - len, Size(x1 - x0, len * 1.08f), Brush.verticalGradient(
                0f to c.accent.copy(alpha = 0f), .45f to c.accent.copy(alpha = a * .45f), .86f to teal.copy(alpha = a), 1f to teal.copy(alpha = 0f),
                startY = low - len, endY = low + len * .08f))
        }
    }
    val far = ridgePath(w, h, rng, 1f, listOf(0f to .66f, .16f to .60f, .33f to .72f, .5f to .67f, .68f to .735f, .85f to .62f, 1f to .68f))
    val near = ridgePath(w, h, rng, 1f, listOf(0f to .74f, .2f to .80f, .42f to .86f, .62f to .85f, .82f to .77f, 1f to .73f), .085f)
    val farC = lerp(base, lerp(c.accent, teal, .5f), .20f)
    val nearC = lerp(base, Color.Black, .30f)
    return listOf(Part("sky") {
        drawRect(sky, size = Size(w, h))
        stars.forEachIndexed { i, p -> drawCircle(Color.White, (if (i % 8 == 0) .85f else .5f) * px, p, .2f + i % 4 * .12f) }
    }, Part("curtain") {
        strips.forEach { drawRect(it.brush, Offset(it.x, it.top), it.size) }
    }, Part("hills") {
        drawPath(far, farC)
        drawPath(near, nearC)
    })
}

/** Аврора вдень: світанок над пагорбами, у долині — туман, а в ньому хатинка (малює [Morning] і [Fog]). */
private fun dawn(c: ChatColors, w: Float, h: Float): List<Part> {
    val k = w / 400f
    val m = Morning(400f, h / k, unit(w, h) / k, Aurora.base(c), c.accent)
    val fog = Fog(400f, h / k)
    return listOf(Part("land") { inUnits(w) { m.draw(this, m.rest.x, m.rest.y, 0f) } }, Part("hut") { inUnits(w) { m.hut(this) } }, Part("fog") { inUnits(w) { with(fog.f) { paint() } } })
}

/** Бурбон: полиця з пляшками, тепла лампа й склянка на стійці. */
private fun bar(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(17)
    val base = Aurora.base(c)
    val u = unit(w, h)
    val amber = Color(0xFFF0A63C)
    val lamp = Offset(w * .47f, h * .60f - u * .27f)
    val shelf = h * .60f; val desk = h * .73f
    val wall = Brush.verticalGradient(0f to Color(0xFF120B06), .5f to Color(0xFF2E1B0E), .73f to Color(0xFF24150B), 1f to base, endY = h)
    val light = glow(lamp, u * .95f, amber, .62f)
    class Bottle(val path: Path, val fill: Brush, val shine: Pair<Offset, Offset>, val lit: Float)
    val bottles = buildList {
        var x = -u * .02f
        while (x < w) {
            val bw = u * (.075f + rng.nextFloat() * .045f); val bh = u * (.19f + rng.nextFloat() * .09f)
            val mid = x + bw / 2; val neck = bw * (.13f + rng.nextFloat() * .05f); val body = shelf - bh * (.56f + rng.nextFloat() * .1f)
            val top = shelf - bh
            val p = Path().apply {
                moveTo(x, shelf); lineTo(x, body)
                cubicTo(x, body - bh * .10f, mid - neck, body - bh * .06f, mid - neck, body - bh * .16f)
                lineTo(mid - neck, top); lineTo(mid + neck, top); lineTo(mid + neck, body - bh * .16f)
                cubicTo(mid + neck, body - bh * .06f, x + bw, body - bh * .10f, x + bw, body)
                lineTo(x + bw, shelf); close()
            }
            val lit = exp(-abs(mid - lamp.x) / (u * .55f))
            val glass = listOf(Color(0xFF8A4A14), Color(0xFF6B3A16), Color(0xFF4F5A2A), Color(0xFF7A2E16))[rng.nextInt(4)]
            add(Bottle(p, Brush.verticalGradient(listOf(lerp(Color(0xFF1B100A), glass, .25f + .5f * lit), lerp(Color(0xFF2A180C), lerp(glass, amber, .45f), .3f + .7f * lit)), top, shelf),
                (if (mid < lamp.x) x + bw * .80f else x + bw * .20f).let { Offset(it, body + bh * .05f) to Offset(it, shelf - bh * .10f) }, lit))
            x += bw + u * (.018f + rng.nextFloat() * .03f)
        }
    }
    val board = Brush.radialGradient(listOf(Color(0xFFB9772B), Color(0xFF3B2413)), Offset(lamp.x, shelf), w * .55f)
    val top = Brush.radialGradient(listOf(Color(0xFFE2A552), Color(0x00D99A45)), Offset(w * .72f, desk), w * .36f)   // не доходить до заголовка ліворуч
    val wood = Brush.verticalGradient(listOf(Color(0xFF3A2313), base), desk, h)
    val gx = w * .78f; val gb = desk + u * .085f
    val k = w / 400f; val cup = Tumbler(400f, h / k, u / k); val ice = cup.cubes()
    val spill = glow(Offset(gx, gb), u * .30f, amber, .40f)
    val shade = Path().apply { moveTo(lamp.x - u * .035f, lamp.y - u * .115f); lineTo(lamp.x + u * .035f, lamp.y - u * .115f)
        lineTo(lamp.x + u * .125f, lamp.y - u * .02f); lineTo(lamp.x - u * .125f, lamp.y - u * .02f); close() }
    return listOf(Part("room") {
        drawRect(wall, size = Size(w, h))
        drawRect(light, size = Size(w, h))
        bottles.forEach { b ->
            drawPath(b.path, b.fill)
            drawLine(Color(0xFFFFE1A8), b.shine.first, b.shine.second, 1.1f * px, StrokeCap.Round, alpha = .05f + .62f * b.lit * b.lit)
        }
        drawRect(board, Offset(0f, shelf), Size(w, u * .016f))
        drawRect(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent), shelf + u * .016f, desk), Offset(0f, shelf + u * .016f), Size(w, desk - shelf))
        drawRect(wood, Offset(0f, desk), Size(w, h - desk))
        drawRect(top, Offset(0f, desk), Size(w, u * .010f))
        // лампа
        drawLine(Color(0xFF0C0704), Offset(lamp.x, 0f), Offset(lamp.x, lamp.y - u * .11f), 1.4f * px)
        drawPath(shade, Color(0xFF0E0805))
        drawLine(Color(0xFFFFD58A), Offset(lamp.x - u * .118f, lamp.y - u * .02f), Offset(lamp.x + u * .118f, lamp.y - u * .02f), 1.8f * px, StrokeCap.Round)
        drawCircle(spill, u * .30f, Offset(gx, gb))
    }, Part("glass") { inUnits(w) { cup.draw(this, ice, 0f, 0f) } },
    Part("chain") { inUnits(w) { val o = LampChain.top(lamp.x / k, lamp.y / k); LampChain.links(this, lamp.x / k, lamp.y / k, u / k, 1f) { Offset(o.x, o.y + it * LampChain.STEP) } } })
}

/** Контури заводу: ближній і далекий плани — ними ж міряють жар та іскри ([Plant]). */
internal fun millPaths(w: Float, h: Float, u: Float): Pair<Path, Path> {
    val rng = Random(23); val ground = h * .72f
    fun Path.box(x: Float, y: Float, bw: Float) { addRect(Rect(x, y, x + bw, ground)) }
    fun Path.stack(x: Float, tall: Float, r: Float) { moveTo(x - r, ground); lineTo(x - r * .62f, ground - tall); lineTo(x + r * .62f, ground - tall); lineTo(x + r, ground); close() }
    val farP = Path().apply {
        var x = 0f
        while (x < w) { val bw = u * (.06f + rng.nextFloat() * .12f); box(x, ground - u * (.05f + rng.nextFloat() * .10f), bw); x += bw * .92f }
        listOf(.10f to .27f, .30f to .22f, .385f to .24f, .93f to .25f).forEach { (p, t) -> stack(w * p, u * t, u * .016f) }
    }
    val chimneys = listOf(.225f to .36f, .515f to .33f, .565f to .30f)
    val nearP = Path().apply {
        chimneys.forEach { (p, t) -> stack(w * p, u * t, u * .021f) }
        // градирня
        val tx = w * .80f; val r = u * .115f; val t = u * .25f
        moveTo(tx - r, ground); cubicTo(tx - r * .55f, ground - t * .45f, tx - r * .52f, ground - t * .7f, tx - r * .66f, ground - t)
        lineTo(tx + r * .66f, ground - t); cubicTo(tx + r * .52f, ground - t * .7f, tx + r * .55f, ground - t * .45f, tx + r, ground); close()
        // цех із пилчастим дахом
        var sx = w * .27f; val sw = u * .075f
        repeat(5) { moveTo(sx, ground); lineTo(sx, ground - u * .15f); lineTo(sx + sw, ground - u * .095f); lineTo(sx + sw, ground); close(); sx += sw }
        box(w * .005f, ground - u * .10f, u * .17f); box(w * .12f, ground - u * .065f, u * .16f); box(w * .60f, ground - u * .085f, u * .15f); box(w * .90f, ground - u * .12f, u * .22f)
    }
    return nearP to farP
}

/** Залізо: завод уночі, заграва плавки. */
private fun mill(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(23)
    val base = Aurora.base(c)
    val u = unit(w, h)
    val ground = h * .72f
    val fire = Offset(w * .60f, ground)
    val hot = Color(0xFFFF6A1A)
    val sky = Brush.verticalGradient(0f to Color(0xFF0E1013), .40f to Color(0xFF23272C), .60f to Color(0xFF4A342A), .72f to Color(0xFFB4531E),
        .721f to Color(0xFF1C1512), 1f to base, endY = h)
    val haze = glow(fire, u * 1.05f, hot, .75f)
    val (nearP, farP) = millPaths(w, h, u)
    repeat(200) { rng.nextFloat() }   // вікна й відблиски не залежать від контурів
    val chimneys = listOf(.225f to .36f, .515f to .33f, .565f to .30f)
    val crane = w * .685f; val arm = ground - u * .235f
    val smoke = chimneys.flatMap { (p, t) -> List(11) { i ->
        val k = i / 10f
        val o = Offset(w * p + u * (.02f + k * .42f), ground - u * t - u * (.015f + k * .16f) + u * .012f * sin(i * 1.9f))
        Triple(o, u * (.018f + k * .075f), .20f * (1f - k) + .02f)
    } }
    val windows = List(46) { Offset(rng.nextFloat() * w, ground - u * (.018f + .024f * rng.nextInt(3))) }
    val glints = List(60) { val d = rng.nextFloat(); val x = fire.x + (rng.nextFloat() - .5f) * u * (1.1f - .5f * d); Triple(Offset(x, ground + d * h * .16f), u * (.02f + .07f * rng.nextFloat()), .5f * (1f - d)) }
    return listOf(Part("plant") {
        drawRect(sky, size = Size(w, h))
        clipRect(0f, 0f, w, ground) { drawRect(haze, size = Size(w, h)) }
        smoke.forEach { (o, r, a) -> drawCircle(Brush.radialGradient(listOf(Color(0xFFB9A79C).copy(alpha = a), Color.Transparent), o, r), r, o) }
        drawPath(farP, Color(0xFF4A2D20))
        drawPath(nearP, Color(0xFF131416))
        // кран
        drawLine(Color(0xFF131416), Offset(crane, ground), Offset(crane, arm - u * .04f), u * .010f)
        drawLine(Color(0xFF131416), Offset(crane - u * .20f, arm), Offset(crane + u * .075f, arm), u * .009f)
        drawLine(Color(0xFF131416), Offset(crane, arm - u * .04f), Offset(crane - u * .19f, arm), u * .003f)
        drawLine(Color(0xFF131416), Offset(crane, arm - u * .04f), Offset(crane + u * .07f, arm), u * .003f)
        drawLine(Color(0xFF131416), Offset(crane - u * .15f, arm), Offset(crane - u * .15f, arm + u * .07f), u * .003f)
        windows.forEachIndexed { i, o -> drawRect(Color(0xFFFFB46B), o, Size(1.7f * px, 1.5f * px), alpha = .25f + i % 4 * .18f) }
        chimneys.forEach { (p, t) -> drawCircle(Color(0xFFFF4A2A), 1.3f * px, Offset(w * p, ground - u * t - 1.5f * px)) }
        glints.forEach { (o, l, a) -> drawLine(Color(0xFFFF9A55), o, o.copy(x = o.x + l), .8f * px, alpha = a) }
    })
}

/** Висоти місцевості на сітці — для карти й для пальця ([MapTouch]). */
internal fun heights(w: Float, h: Float, u: Float, nx: Int, ny: Int): Array<FloatArray> {
    val hills = listOf(floatArrayOf(.60f, .52f, .30f, 1f), floatArrayOf(.98f, .12f, .26f, .75f), floatArrayOf(.10f, .30f, .30f, .62f), floatArrayOf(.30f, 1.0f, .30f, .55f))
    return Array(nx + 1) { i -> FloatArray(ny + 1) { j ->
        val x = i / nx.toFloat(); val y = j / ny.toFloat(); var v = 0f
        for (q in hills) { val dx = (x - q[0]) * w / u * .55f; val dy = (y - q[1]) * h / u * .72f; v += q[3] * exp(-(dx * dx + dy * dy) / (q[2] * q[2])) }
        v + .045f * sin(x * 17f + 2f * sin(y * 9f)) + .035f * sin(y * 21f + x * 8f)
    } }
}

/** Лінія однієї висоти [lv] — «марширувальні квадрати»: у кожній клітинці відрізок. */
internal fun contour(z: Array<FloatArray>, nx: Int, ny: Int, sx: Float, sy: Float, lv: Float, out: Path) {
    for (i in 0 until nx) for (j in 0 until ny) {
        val a = z[i][j]; val b = z[i + 1][j]; val d = z[i + 1][j + 1]; val e = z[i][j + 1]
        var n = 0; var ax = 0f; var ay = 0f
        fun hit(x: Float, y: Float) { if (n % 2 == 0) { ax = x; ay = y } else { out.moveTo(ax * sx, ay * sy); out.lineTo(x * sx, y * sy) }; n++ }
        if ((a > lv) != (b > lv)) hit(i + (lv - a) / (b - a), j.toFloat())
        if ((b > lv) != (d > lv)) hit(i + 1f, j + (lv - b) / (d - b))
        if ((e > lv) != (d > lv)) hit(i + (lv - e) / (d - e), j + 1f)
        if ((a > lv) != (e > lv)) hit(i.toFloat(), j + (lv - a) / (e - a))
    }
}

/** Тактичний: топографічна карта — горизонталі, сітка, маршрут до точки. */
private fun map(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val u = unit(w, h)
    val nx = 96; val ny = (nx * h / w).toInt().coerceIn(12, 110)
    val z = heights(w, h, u, nx, ny)
    val thin = Path(); val bold = Path()
    for (l in 1..15) contour(z, nx, ny, w / nx, h / ny, l * .068f, if (l % 5 == 0) bold else thin)
    val peak = Offset(w * .60f, h * .52f)
    val relief = listOf(glow(peak, u * .62f, c.accent2, .42f), glow(Offset(w * .98f, h * .12f), u * .5f, c.accent2, .30f))
    val step = u * .27f
    val route = Path().apply { moveTo(w * .16f, h * .60f); cubicTo(w * .26f, h * .44f, w * .36f, h * .74f, w * .46f, h * .60f); lineTo(peak.x, peak.y) }
    val dash = Stroke(1.7f * px, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * px, 5f * px)))
    val ground = Brush.verticalGradient(listOf(Color(0xFF232916), Aurora.base(c)), endY = h)
    return listOf(Part("chart") {
        drawRect(ground, size = Size(w, h))
        relief.forEach { drawRect(it, size = Size(w, h)) }
        var x = step * .5f
        while (x < w) { drawLine(c.accent, Offset(x, 0f), Offset(x, h), .6f * px, alpha = .13f); x += step }
        var y = step * .5f
        while (y < h) { drawLine(c.accent, Offset(0f, y), Offset(w, y), .6f * px, alpha = .13f); y += step }
        drawPath(thin, c.accent, style = Stroke(.8f * px), alpha = .30f)
        drawPath(bold, c.accent, style = Stroke(1.4f * px), alpha = .52f)
        drawPath(route, Color(0xFFE9A24A), style = dash)
        drawCircle(Color(0xFFE9A24A), 3f * px, Offset(w * .16f, h * .60f))
        drawCircle(Color(0xFFE9A24A), 7f * px, peak, style = Stroke(1.6f * px))
        drawCircle(Color(0xFFE9A24A), 2.2f * px, peak)
        listOf(Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, 1f), Offset(0f, -1f)).forEach { d -> drawLine(Color(0xFFE9A24A), peak + d * (9f * px), peak + d * (13f * px), 1.6f * px) }
    })
}

/** Нічна варта: вежа й серп місяця. Лише тьмяний червоний — екран не світить у темряві. */
private fun watch(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(31)
    val base = Aurora.base(c)
    val u = unit(w, h)
    val moon = Offset(w * .46f, h * .40f); val r = u * .062f
    val crescent = Path.combine(PathOperation.Difference, Path().apply { addOval(Rect(moon, r)) }, Path().apply { addOval(Rect(moon + Offset(r * .52f, -r * .26f), r * .92f)) })
    val dusk = Brush.verticalGradient(0f to base, .45f to Color(0xFF110202), .74f to Color(0xFF3A0906), 1f to base, endY = h)
    val far = ridgePath(w, h, rng, 1f, listOf(0f to .62f, .18f to .55f, .36f to .66f, .55f to .62f, .74f to .69f, .9f to .60f, 1f to .63f))
    val near = ridgePath(w, h, rng, 1f, listOf(0f to .72f, .22f to .77f, .46f to .80f, .66f to .76f, .84f to .745f, 1f to .79f), .075f)
    val stars = List(34) { Offset(w * rng.nextFloat(), h * rng.nextFloat() * .5f) }
    val tx = w * .72f; val foot = h * .77f; val deck = foot - u * .215f
    val ink = Color(0xFF0B0101)
    val room = Path().apply {
        addRect(Rect(tx - u * .045f, deck - u * .062f, tx + u * .045f, deck))
        moveTo(tx - u * .064f, deck - u * .060f); lineTo(tx, deck - u * .108f); lineTo(tx + u * .064f, deck - u * .060f); close()
        addRect(Rect(tx - u * .062f, deck, tx + u * .062f, deck + u * .010f))
    }
    val lamp = Offset(tx, deck - u * .034f)
    val shine = glow(lamp, u * .22f, Color(0xFFFF4530), .34f)
    return listOf(Part("night") {
        drawRect(dusk, size = Size(w, h))
        stars.forEachIndexed { i, p -> drawCircle(Color(0xFFC8281E), .6f * px, p, .25f + i % 3 * .15f) }
        drawPath(crescent, Color(0xFFB52A1D))
        drawPath(far, Color(0xFF220504))
        drawCircle(Color(0xFF7A1A10), 1.3f * w / 400f, Offset(w * .15f, h * .565f - w / 400f))   // далекий пост
    }, Part("post") {
        drawCircle(shine, u * .22f, lamp)
        for (s in listOf(-1f, 1f)) drawLine(ink, Offset(tx + s * u * .034f, deck), Offset(tx + s * u * .060f, foot), u * .008f)
        for (k in 0..2) { val a = deck + (foot - deck) * k / 3f; val b = deck + (foot - deck) * (k + 1) / 3f; val ra = u * (.034f + .0087f * k); val rb = ra + u * .0087f
            drawLine(ink, Offset(tx - ra, a), Offset(tx + rb, b), u * .004f); drawLine(ink, Offset(tx + ra, a), Offset(tx - rb, b), u * .004f) }
        drawPath(room, ink)
        drawRect(Color(0xFFE23A26), Offset(tx - u * .026f, deck - u * .045f), Size(u * .052f, u * .020f))
        drawPath(near, ink)
    })
}

/** Неон: смугасте сонце, місто й сітка в перспективі. */
private fun synth(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(41)
    val base = Aurora.base(c)
    val u = unit(w, h)
    val hz = h * .70f
    val r = u * .185f; val sun = Offset(w * .50f, hz - r * .74f)
    val sky = Brush.verticalGradient(0f to Color(0xFF0B0420), .40f to Color(0xFF2A0D5C), .62f to Color(0xFF7A1C8C), .70f to Color(0xFFE0358F),
        .701f to Color(0xFF1B0840), 1f to base, endY = h)
    val haze = glow(sun, r * 3.1f, c.accent2, .60f)
    val disk = Brush.verticalGradient(0f to Color(0xFFFFE08A), .5f to Color(0xFFFF8A5C), 1f to Color(0xFFFF2E9A), startY = sun.y - r, endY = hz)
    // смуги прорізаємо: сонце — кілька скибок, що тоншають донизу
    val slices = buildList { var y = sun.y - r * .02f; add(sun.y - r to y); var gap = .045f; while (y < hz) { val a = y + r * gap; val b = a + r * (.17f - gap); add(a to b); y = b; gap += .017f } }
    val full = Path().apply { addOval(Rect(sun, r)) }
    fun city(tall: Float, seed: Int): Path { val q = Random(seed); return Path().apply { var x = 0f
        while (x < w) { val bw = u * (.035f + q.nextFloat() * .055f); val side = (abs(x + bw / 2 - sun.x) / (w * .5f)).coerceIn(0f, 1f)
            addRect(Rect(x, hz - u * tall * (.25f + .75f * q.nextFloat()) * (.35f + .75f * side), x + bw, hz)); x += bw } } }
    val back = city(.27f, 3)
    val k = w / 400f; val houses = Houses(400f, h / k, u / k, c); val grid = Grid(400f, h / k, c)
    val stars = List(60) { Offset(w * rng.nextFloat(), h * rng.nextFloat() * .45f) }
    val floor = Brush.verticalGradient(listOf(Color(0xFF3A0F6B), base), hz, h)
    val left = Brush.horizontalGradient(listOf(base.copy(alpha = .72f), Color.Transparent), endX = w * .42f)
    return listOf(Part("sky") {
        drawRect(sky, size = Size(w, h))
        stars.forEachIndexed { i, p -> drawCircle(if (i % 5 == 0) c.accent else Color.White, .6f * px, p, .25f + i % 4 * .14f) }
        clipRect(0f, 0f, w, hz) {
            drawRect(haze, size = Size(w, h))
            slices.forEach { (a, b) -> clipRect(0f, a, w, b) { drawPath(full, disk) } }
        }
        drawPath(back, Color(0xFF3B1470))
    }, Part("front") { inUnits(w) { houses.draw(this) } }, Part("floor") {
        drawRect(floor, Offset(0f, hz), Size(w, h - hz))
        inUnits(w) { grid.draw(this, null) }
        drawRect(left, Offset(0f, hz + 2f * px), Size(w, h - hz))
    })
}

/** Папір: гори тушшю — кожен хребет темніший угорі й тане в тумані. */
private fun ink(c: ChatColors, w: Float, h: Float, px: Float): List<Part> {
    val rng = Random(53)
    val u = unit(w, h)
    val black = Color(0xFF1A1A1A)
    fun wash(top: Float, a: Float, deep: Float = .22f) = Brush.verticalGradient(listOf(black.copy(alpha = a), black.copy(alpha = a * .30f), black.copy(alpha = 0f)), h * top, h * (top + deep))
    val layers = listOf(
        ridgePath(w, h, rng, 1f, listOf(0f to .52f, .12f to .44f, .24f to .50f, .38f to .40f, .50f to .54f, .66f to .50f, .82f to .60f, 1f to .52f)) to wash(.40f, .20f),
        ridgePath(w, h, rng, 1f, listOf(0f to .64f, .16f to .58f, .34f to .67f, .52f to .62f, .68f to .55f, .80f to .50f, .92f to .60f, 1f to .56f)) to wash(.50f, .40f),
        ridgePath(w, h, rng, 1f, listOf(0f to .82f, .2f to .84f, .42f to .80f, .60f to .72f, .76f to .66f, .90f to .72f, 1f to .67f), .06f) to wash(.60f, .78f, .28f),
    )
    val sun = Offset(w * .53f, h * .33f)
    return listOf(Part("paper") {
        drawCircle(black, u * .075f, sun, alpha = .10f)
        drawCircle(black, u * .075f, sun, alpha = .30f, style = Stroke(1.1f * px))
        layers.forEach { (p, b) -> drawPath(p, b) }
    }, Part("birds") { inUnits(w) { INK_BIRDS.forEach { (x, y) -> bird(400f * x, h * 400f / w * y, u * 400f / w * .020f, -.35f, .7f) } } })
}
