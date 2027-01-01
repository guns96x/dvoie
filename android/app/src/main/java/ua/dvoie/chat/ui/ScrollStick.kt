package ua.dvoie.chat.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Найбільша швидкість маніпулятора, dp/с (~13 екранів за секунду). Змах пальцем обмежено 3600 (rememberCalmFling). */
internal const val TOP_SPEED = 11_000f
/** Від якої швидкості з'являється розмиття і де воно найсильніше: звичайне гортання лишається різким. */
private const val BLUR_FROM = 3_800f
private const val BLUR_FULL = 9_500f

/** Наскільки швидко зараз летить стрічка: [k] 0..1 — сила ефекту, [run] — пройдений шлях (для смуг). Читати лише в малюванні. */
class ScrollSpeed {
    var k by mutableFloatStateOf(0f)
    var run by mutableFloatStateOf(0f)
    /** Швидкість, яку просить маніпулятор (dp/с): слабкий телефон пропускає кадри й «їде» повільніше, а ефект має бути той самий. */
    var asked = 0f
    /** Куди й як швидко зараз їде стрічка, dp/с (униз — додатне): на це відгукується живий краєвид ([Vista]). */
    var v = 0f
    /** Маніпулятор тримають — показуємо, на якому дні й годині стрічка ([ScrollWhen]). */
    var held by mutableStateOf(false)
    /** Тягнуть ручку праворуч (дата — біля неї) або висить велика дата посередині: тоді дати в шапці немає — на межі доби вони показували різні дні. */
    var scrub by mutableStateOf(false)
    var plate by mutableStateOf(false)
    /** Висоти рядків, що вже були на екрані (ключ → px), і ключ рядка за номером: політ донизу знає справжню відстань, а не вгадує ([flyDown]). */
    internal val rows = object : LinkedHashMap<Any, Int>(256, .75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Any, Int>) = size > 400 }
    internal var keyAt: (Int) -> Any? = { null }
    /** Посадка: скільки секунд тому торкнулись низу (−1 — не сідаємо) і з якою швидкістю, px/с ([lift]). */
    internal var landed by mutableFloatStateOf(-1f)
    internal var hit = 0f
}

/** Швидкість рахуємо за тим, як справді зсунулись повідомлення, — однаково для маніпулятора, кнопки «Вниз» і змаху. */
@Composable
fun rememberScrollSpeed(list: LazyListState): ScrollSpeed {
    val s = remember(list) { ScrollSpeed() }
    val density = LocalDensity.current.density
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collectLatest { on ->
            if (!on) {
                s.v = 0f
                while (s.k > 0.01f) { withFrameNanos { }; s.k *= 0.78f }
                s.k = 0f
                return@collectLatest
            }
            fun places() = list.layoutInfo.visibleItemsInfo.associate { s.rows[it.key] = it.size; it.key to it.offset }
            var was = places(); var t0 = withFrameNanos { it }
            while (true) {
                val t = withFrameNanos { it }
                val now = places()
                val same = now.keys.firstOrNull { it in was }
                // жодного спільного повідомлення — за кадр пролетіли більше ніж екран
                val shift = if (same != null) (now.getValue(same) - was.getValue(same)).toFloat() else list.layoutInfo.viewportSize.height.toFloat()
                val dt = ((t - t0) / 1e9f).coerceAtLeast(0.004f)
                val v = maxOf(abs(shift) / density / dt, if (shift != 0f) s.asked else 0f)
                s.v += ((if (shift < 0f) -v else v) - s.v) * .35f
                val target = ((v - BLUR_FROM) / (BLUR_FULL - BLUR_FROM)).coerceIn(0f, 1f)
                val k = s.k + (target - s.k) * (1f - exp(-dt / 0.07f))
                if (k > 0.005f || s.k > 0f) { s.k = if (k < 0.005f) 0f else k; s.run += shift }
                was = now; t0 = t
            }
        }
    }
    return s
}

/**
 * Розмиття руху, як у гонках: посередині екрана читається, до країв витягується вздовж руху й трохи розходиться від центру.
 * Android 13+ — свій шейдер, 12 — просте вертикальне розмиття, старіші — лише смуги ([SpeedLines]).
 * Шейдер тримаємо як Any: до Android 13 класу RuntimeShader немає, і навіть порожнє значення цього типу валило чат при відкритті (31.12.2026) —
 * лише у збірці для Play, звичайна тестова цього не показувала. Сторож — tools/check/newer.py.
 */
@Composable
fun Modifier.speedBlur(s: ScrollSpeed): Modifier {
    val shader = remember<Any?> { if (Build.VERSION.SDK_INT >= 33) Race.shader() else null }
    return graphicsLayer {
        val k = s.k
        renderEffect = when {
            k < 0.02f || size.minDimension < 1f -> null
            Build.VERSION.SDK_INT >= 33 && shader != null -> Race.effect(shader, size.width, size.height, k)
            Build.VERSION.SDK_INT >= 31 -> BlurEffect(0f, k * 22.dp.toPx(), TileMode.Clamp)
            else -> null
        }
    }
}

@RequiresApi(33)
private object Race {
    fun shader(): Any? = try { RuntimeShader(
        """
        uniform shader content;
        uniform float2 size;
        uniform float k;
        half4 main(float2 p) {
            float2 c = size * 0.5;
            float d = abs(p.y - c.y) / c.y;
            float len = k * size.y * 0.075 * (0.18 + 0.82 * d * d);
            float side = (p.x - c.x) / c.x * sign(p.y - c.y) * len * 0.35;
            // випадковий зсув на піксель ховає «сходинки» між пробами
            float j = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
            half4 sum = half4(0.0);
            float w = 0.0;
            for (int i = 0; i < 13; i++) {
                float t = (float(i) - 6.0 + j) / 6.0;
                float g = 1.0 - 0.65 * t * t;
                float2 q = clamp(p + float2(side, len) * t, float2(0.5), size - 0.5);
                sum += content.eval(q) * g;
                w += g;
            }
            return sum / w;
        }
        """.trimIndent()
    ) } catch (e: Exception) { null }

    fun effect(shader: Any, w: Float, h: Float, k: Float): RenderEffect { val sh = shader as RuntimeShader
        sh.setFloatUniform("size", w, h); sh.setFloatUniform("k", k)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(sh, "content").asComposeRenderEffect()
    }
}

/**
 * Де зараз стрічка: дата й час повідомлення посередині екрана — великим написом під шапкою, поки тримають маніпулятор
 * чи стрічка летить так, що самих повідомлень не прочитати. Напис поза розмиттям. [timeAt] — час рядка за його номером у списку.
 */
@Composable
fun BoxScope.ScrollWhen(list: LazyListState, s: ScrollSpeed, top: Dp, timeAt: (Int) -> Long?) {
    val c = LocalChat.current
    val at by rememberUpdatedState(timeAt)
    var ts by remember { mutableLongStateOf(0L) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(list) {
        snapshotFlow { if (s.scrub) 0 else if (s.held || s.k > 0.15f) 2 else 1 }.collectLatest { go ->
            if (go < 2) { if (go == 1) delay(900); on = false; s.plate = false; return@collectLatest }
            while (true) {
                val vis = list.layoutInfo.visibleItemsInfo
                // найближчий до середини рядок, що є повідомленням (не «друкує…»)
                vis.getOrNull(vis.size / 2)?.let { at(it.index) }?.let { ts = it; on = true; s.plate = true }
                delay(60)   // частіше цифри миготять, а не читаються
            }
        }
    }
    val a by animateFloatAsState(if (on) 1f else 0f, label = "when")
    if (a < 0.01f || ts == 0L) return
    Row(
        Modifier.align(Alignment.TopCenter).padding(top = top + 12.dp).graphicsLayer { alpha = a; translationY = (a - 1f) * 12.dp.toPx() }
            .glass(Rd.m, strong = true, depth = 12.dp, opaque = true).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(dayLabel(ts), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        // цифри однакової ширини — напис не смикається
        Text(timeOf(ts), color = c.secondary, fontSize = 17.sp, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.padding(start = 10.dp))
    }
}

/** Смуги швидкості біля країв екрана. Нерухомий чат — нічого не малює. */
@Composable
fun BoxScope.SpeedLines(s: ScrollSpeed) {
    val c = LocalChat.current
    val ink = if (c.dark) lerp(c.accent, Color.White, 0.55f) else c.accent
    // місце смуги (0 — край, 1 — чверть екрана), початок, довжина, вага — сталі, щоб не блимало
    val lines = remember { val r = java.util.Random(7); List(22) { floatArrayOf(r.nextFloat().pow(1.6f), r.nextFloat(), 0.10f + 0.22f * r.nextFloat(), 0.35f + 0.65f * r.nextFloat()) } }
    Canvas(Modifier.matchParentSize()) {
        val k = s.k
        if (k < 0.05f) return@Canvas
        lines.forEachIndexed { i, l ->
            val x = l[0] * size.width * 0.24f
            val len = l[2] * size.height * (0.4f + k)
            val span = size.height + len
            val y = (((l[1] * span + s.run * (0.6f + 0.5f * l[3])) % span) + span) % span - len
            val px = if (i % 2 == 0) x else size.width - x
            drawLine(
                Brush.verticalGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = 0.42f * k * l[3] * (1f - 0.6f * l[0])), ink.copy(alpha = 0f)), y, y + len),
                Offset(px, y), Offset(px, y + len), (0.8f + 1.4f * l[3]).dp.toPx(), StrokeCap.Round,
            )
        }
    }
}

/**
 * Маніпулятор гортання замість кнопки «Вниз». Торкнутись — до найновішого. Потягнути — бульбашка їде за пальцем:
 * угору — до старіших, вниз — до новіших; далі від середини — швидше. Відпустити — м'яко зупиняється.
 */
@Composable
fun BoxScope.ScrollStick(list: LazyListState, flow: ScrollSpeed, show: Boolean, unread: Int, bottom: () -> Int) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    var held by remember { mutableStateOf(false) }
    var pull by remember { mutableFloatStateOf(0f) }   // −1 (вниз) … 1 (угору)
    var drive by remember { mutableStateOf<Job?>(null) }

    // Рух кнопки читаємо лише в розкладці й малюванні: гортання щокадру не має перебудовувати її вміст
    val appear = animateFloatAsState(if (show || held) 1f else 0f, label = "stick")
    val open = animateFloatAsState(if (held) 1f else 0f, spring(0.7f, Spring.StiffnessMediumLow), label = "well")
    val lean = animateFloatAsState(pull, if (held) spring(1f, 2500f) else spring(0.45f, 500f), label = "bubble")

    val fine = remember { FineDrive() }
    fun speed(p: Float) = sign(p) * (0.06f * abs(p) + 0.94f * abs(p).pow(2.4f)) * TOP_SPEED * density

    fun toBottom() { drive?.cancel(); drive = scope.launch { list.flyDown(flow, density, scope) { Haptic.tick(view) } } }

    fun startDrive() {
        fine.k = 0f
        drive?.cancel()
        drive = scope.launch {
            list.scroll(MutatePriority.UserInput) {
                var t0 = withFrameNanos { it }; var v = 0f
                while (isActive) {
                    val t = withFrameNanos { it }; val dt = ((t - t0) / 1e9f).coerceIn(0f, 0.05f); t0 = t
                    // тримають — швидкість іде за бульбашкою; відпустили — згасає за чверть секунди
                    v = if (held) v + (speed(pull) * fine.speed - v) * (1f - exp(-dt / 0.05f)) else v * exp(-dt / 0.11f)
                    if (!held && abs(v) < 40f * density) break
                    flow.asked = abs(v) / density
                    if (v != 0f) scrollBy(v * dt)
                }
            }
        }.also { j -> j.invokeOnCompletion { flow.asked = 0f } }
    }

    val slow by remember { derivedStateOf { fine.k == 1f } }
    val seen by remember { derivedStateOf { appear.value >= 0.01f } }
    val well by remember { derivedStateOf { open.value > 0.02f } }
    val step by remember { derivedStateOf { (lean.value * 8).roundToInt() / 8f } }   // колір і кількість стрілок — сходинками
    if (!seen) return

    // Перші два рази — коротка підказка, що це не просто кнопка
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val p = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE); val n = p.getInt("stickHint", 0)
        if (n < 3) { delay(700); p.edit().putInt("stickHint", n + 1).apply(); hint = true; delay(4500); hint = false }
    }
    if (hint && !held) Text(
        L("Торкніться, щоб перейти донизу. Потягніть угору або вниз, щоб гортати: чим далі, тим швидше. Відведіть палець ліворуч — точніше"), color = c.text, fontSize = 13.sp, lineHeight = 18.sp,
        modifier = Modifier.align(Alignment.BottomEnd).padBottom(bottom, 8.dp).padding(end = 68.dp).widthIn(max = 220.dp)
            .glass(Rd.m, strong = true, depth = 10.dp, opaque = true).padding(horizontal = 12.dp, vertical = 8.dp)
    )

    Box(
        Modifier.align(Alignment.BottomEnd).padBottom(bottom, 10.dp).padding(end = 14.dp).size(44.dp)
            .graphicsLayer { scaleX = appear.value; scaleY = scaleX }
            .hopOnMore(unread, 12.dp)   // прийшло ще одне — кнопка підстрибує: є що почитати внизу
            .semantics { contentDescription = L("Вниз"); role = Role.Button; onClick { toBottom(); true } }
            .pointerInput(list) {
                val dead = 6.dp.toPx(); val up = 110.dp.toPx(); val down = 72.dp.toPx()   // вниз місця менше: там поле вводу
                awaitEachGesture {
                    val d = awaitFirstDown(); d.consume()
                    drive?.cancel()
                    var y = 0f; var finger = true; var cancelled = false
                    fun side(e: androidx.compose.ui.input.pointer.PointerInputChange) { if (fine.move((d.position.x - e.position.x) / density)) Haptic.threshold(view) }
                    fun grab() { held = true; flow.held = true; hint = false; Haptic.long(view); startDrive() }
                    // коротке торкання — «Вниз»; потягнули чи притримали — маніпулятор
                    val early = withTimeoutOrNullCompat(220) {
                        while (true) {
                            val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id }
                            if (e == null || e.isConsumed) { cancelled = true; return@withTimeoutOrNullCompat }
                            if (!e.pressed) { finger = false; e.consume(); return@withTimeoutOrNullCompat }
                            y = d.position.y - e.position.y
                            if (abs(y) > dead) return@withTimeoutOrNullCompat
                        }
                    }
                    if (early != null && (!finger || cancelled)) { if (!cancelled) { Haptic.tick(view); toBottom() }; return@awaitEachGesture }
                    grab()
                    try {
                        while (true) {
                            val was = pull
                            val far = (abs(y) - dead).coerceAtLeast(0f) / ((if (y > 0) up else down) - dead)
                            pull = sign(y) * far.coerceAtMost(1f)
                            if (was != 0f && sign(was) != sign(pull) || abs(was) < 1f && abs(pull) == 1f) Haptic.tick(view)   // напрямок чи упор
                            val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                            e.consume()
                            if (!e.pressed) break
                            y = d.position.y - e.position.y; side(e)
                        }
                    } finally { held = false; flow.held = false; pull = 0f; scope.launch { fine.release() } }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // жолоб, у якому ходить бульбашка
        if (well) Box(
            Modifier.layout { m, _ ->
                val w = 44.dp.roundToPx(); val tall = (44.dp + 96.dp * open.value).roundToPx()
                val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(w, tall))
                layout(w, w) { p.place(0, (w - tall) / 2) }
            }.graphicsLayer { alpha = open.value.coerceIn(0f, 1f) }
                .glass(CircleShape, depth = 12.dp), contentAlignment = Alignment.Center
        ) { Box(Modifier.size(width = 16.dp, height = 1.5.dp).background(c.secondary.copy(alpha = 0.5f))) }
        val a = abs(step).coerceAtMost(1f)
        val live = { abs(lean.value).coerceAtMost(1f) }
        Box(
            Modifier.offset { IntOffset(0, (-sign(lean.value) * abs(lean.value).pow(0.7f) * 48.dp.toPx()).roundToInt()) }.size(44.dp)
                // бульбашка пружно витягується в бік руху
                .graphicsLayer { scaleX = 1f - 0.16f * live() - 0.13f * fine.k; scaleY = 1f + 0.18f * live() }
                .glass(CircleShape, strong = true, depth = 10.dp)
                .drawBehind { drawRect(c.accent.copy(alpha = 0.75f * live())) },
            contentAlignment = Alignment.Center
        ) {
            val tint = lerp(c.text, c.onAccent, a)
            val icon = if (step > 0.04f) Lu.ChevronUp else Lu.ChevronDown
            val n = when { a > 0.66f -> 3; a > 0.3f -> 2; else -> 1 }   // більше стрілок — швидше
            repeat(n) { i -> Icon(icon, null, tint = tint, modifier = Modifier.offset(y = ((i - (n - 1) / 2f) * 8).dp).size(22.dp)) }
        }
        if (held && slow) Text("¼×", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.offset(x = (-46).dp).glass(Rd.s, strong = true, opaque = true).padding(horizontal = 7.dp, vertical = 2.dp))
        if (unread > 0 && !held) Box(Modifier.align(Alignment.TopCenter).offset(y = (-10).dp).clip(Rd.s).background(c.brand).padding(horizontal = 7.dp, vertical = 1.dp)) {
            RollingCount(unread, c.onBrand, max = 99)
        }
    }
}

/** Як withTimeoutOrNull, але всередині жесту (там звичайний не працює): null — час вийшов. */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.withTimeoutOrNullCompat(
    ms: Long, block: suspend androidx.compose.ui.input.pointer.AwaitPointerEventScope.() -> Unit,
): Unit? = withTimeoutOrNull(ms, block)
