package ua.dvoie.chat.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.offset
import ua.dvoie.chat.L
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Маленькі «попригунчики» (власник, 21.12: «фішечки роблять погоду»). Правила: рух завжди щось каже (прийшло нове, доставлено, дійшов
// до потрібного місця), значення читаються лише в graphicsLayer чи Canvas — без перекомпонування, і нічого не затримує людину.

/** Один підскок: угору швидко, вниз із пружиною. Від'ємне значення наприкінці — «присів» від приземлення. */
suspend fun Animatable<Float, AnimationVector1D>.hop(up: Float = 1f) {
    animateTo(up, tween(130, easing = LinearOutSlowInEasing))
    animateTo(0f, spring(dampingRatio = 0.34f, stiffness = 520f))
}

/** Вигляд підскоку: 1 — найвище й трохи витягнуте, менше нуля — сплющене об «підлогу». */
fun Modifier.hopLayer(y: Animatable<Float, AnimationVector1D>, height: Dp) = graphicsLayer {
    val v = y.value
    translationY = -v.coerceAtLeast(0f) * height.toPx()
    scaleY = 1f + (if (v > 0) 0.07f else 0.45f) * v
    scaleX = 1f - (if (v > 0) 0.05f else 0.35f) * v
    transformOrigin = TransformOrigin(0.5f, 1f)
}

/** Підстрибує, коли число побільшало (прийшло ще одне). Перший показ — спокійно. */
fun Modifier.hopOnMore(n: Int, height: Dp = 9.dp) = composed {
    val y = remember { Animatable(0f) }
    val was = remember { intArrayOf(n) }
    LaunchedEffect(n) { val more = n > was[0]; was[0] = n; if (more) y.hop() }
    hopLayer(y, height)
}

/** Лічильник, у якому число перекочується: більше — знизу вгору, менше — навпаки. */
@Composable
fun RollingCount(n: Int, color: Color, size: TextUnit = 12.sp, weight: FontWeight = FontWeight.SemiBold, max: Int = 999) {
    AnimatedContent(n, label = "count", transitionSpec = {
        val dir = if (targetState > initialState) 1 else -1
        (slideInVertically(spring(0.6f, 500f)) { it * dir } + fadeIn(tween(120))) togetherWith (slideOutVertically(tween(150)) { -it * dir } + fadeOut(tween(110))) using SizeTransform(clip = false)
    }) { v -> Text(if (v > max) "$max+" else "$v", color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = weight, maxLines = 1) }
}

/**
 * Живі галочки: ✓ прокреслюється, коли сервер прийняв; друга вискакує з-під першої, коли дійшло на телефон; прочитане — спалахує кольором
 * і підскакує. У вже показаного повідомлення рухається лише зміна, під час гортання — нічого.
 */
@Composable
fun LiveTicks(status: Int, tint: Color, size: Int = 16) {
    // Нерухомі — просто намальовані: у довгому чаті три анімації й корутина на кожне своє повідомлення гальмували гортання.
    // Оживають лише ті, чий стан змінився на очах.
    val born = remember { status }; val was = remember { tint }; val moved = remember { booleanArrayOf(false) }
    if (status != born) moved[0] = true
    if (moved[0]) return MovingTicks(born, was, status, tint, size)
    if (status < 1) return StillTicks(status, tint, size)
    val say = tickSay(status)
    Canvas(Modifier.size(size.dp).semantics { contentDescription = say }) { ticks(status, 1f, if (status >= 2) 1f else 0f, tint) }
}
private fun tickSay(status: Int) = when (status) { 1 -> L("Надіслано"); 2 -> L("Доставлено"); else -> L("Уже прочитано") }   // не «Прочитано»: це кнопка сповіщення, англійською — «Mark as read»

@Composable
private fun MovingTicks(born: Int, from: Color, status: Int, tint: Color, size: Int) {
    val seen = remember { intArrayOf(born) }
    val one = remember { Animatable(if (born >= 1) 1f else 0f) }
    val two = remember { Animatable(if (born >= 2) 1f else 0f) }
    val y = remember { Animatable(0f) }
    val color = remember { androidx.compose.animation.Animatable(from) }
    LaunchedEffect(tint) { color.animateTo(tint, tween(260)) }
    LaunchedEffect(status) {
        val was = seen[0]; seen[0] = status
        if (was == status) return@LaunchedEffect
        if (status < 1) { one.snapTo(0f); two.snapTo(0f); return@LaunchedEffect }
        if (one.value < 1f) one.animateTo(1f, tween(170, easing = LinearOutSlowInEasing))
        if (status >= 2 && two.value < 1f) two.animateTo(1f, spring(0.5f, 380f)) else if (status < 2) two.snapTo(0f)
        if (status == 3) y.hop()
    }
    if (status < 1) return StillTicks(status, tint, size)
    val say = tickSay(status)
    Canvas(Modifier.size(size.dp).semantics { contentDescription = say }.hopLayer(y, 4.dp)) { ticks(status, one.value, two.value, color.value) }
}

/** ✓ прокреслена на частку [one], друга — на [b]. */
private fun DrawScope.ticks(status: Int, one: Float, b: Float, color: Color) {
    val u = size.width / 24f; val w = Stroke((if (status == 3) 2.8f else 2.1f) * u, cap = StrokeCap.Round)   // прочитане — ще й товстіше: сам колір не всім видно
    val dx = -2f * b
    stroke(floatArrayOf(4f + dx, 12f, 9f + dx, 17f, 20f + dx, 6f), one, u, color, w)
    if (b > 0f) stroke(floatArrayOf(13f, 16f, 14.5f, 17.5f, 22f, 10f), b.coerceAtMost(1f), u, color, w, shift = (b - 1f) * 3f)
}

/** Ламана з трьох точок, прокреслена на частку [p]. */
private fun DrawScope.stroke(q: FloatArray, p: Float, u: Float, color: Color, w: Stroke, shift: Float = 0f) {
    val a = Offset((q[0] + shift) * u, q[1] * u); val b = Offset((q[2] + shift) * u, q[3] * u); val c = Offset((q[4] + shift) * u, q[5] * u)
    val l1 = hypot(b.x - a.x, b.y - a.y); val l2 = hypot(c.x - b.x, c.y - b.y); val go = (l1 + l2) * p.coerceIn(0f, 1f)
    if (go <= 0f) return
    val k1 = (go / l1).coerceAtMost(1f)
    drawLine(color, a, Offset(a.x + (b.x - a.x) * k1, a.y + (b.y - a.y) * k1), w.width, w.cap)
    if (go > l1) { val k2 = (go - l1) / l2; drawLine(color, b, Offset(b.x + (c.x - b.x) * k2, b.y + (c.y - b.y) * k2), w.width, w.cap) }
}

/** Значок вкладки внизу: у кожного свій характер — чат підскакує, слухавка дзвонить, олівець пише, шестерня провертається. */
object DockFx {
    private var tab = -1
    private var at = 0L
    val again = mutableIntStateOf(0)
    fun tap(i: Int) { tab = i; at = System.currentTimeMillis(); again.intValue++ }
    /** Нові екрани мають власну панель: рух дограє вже на ній. */
    fun fresh(i: Int) = tab == i && System.currentTimeMillis() - at < 600

    @Composable
    fun Modifier.dockIcon(i: Int): Modifier {
        val a = remember { Animatable(0f) }
        val n = again.intValue
        LaunchedEffect(n) {
            if (!fresh(i)) return@LaunchedEffect
            a.snapTo(0f)
            when (i) { 0 -> a.hop(); 3 -> { a.animateTo(1f, spring(0.5f, 90f)); a.snapTo(0f) }; else -> { a.animateTo(1f, tween(520, easing = LinearEasing)); a.snapTo(0f) } }
        }
        return if (i == 0) hopLayer(a, 7.dp) else graphicsLayer {
            val v = a.value
            when (i) {
                1 -> rotationZ = sin(v * 6 * PI).toFloat() * 16f * (1f - v)
                2 -> { rotationZ = -sin(v * PI).toFloat() * 12f; translationX = sin(v * 4 * PI).toFloat() * 2.5.dp.toPx() * (1f - v) }
                else -> rotationZ = 120f * v
            }
        }
    }
}

// ---------------- Великі емодзі, кубик, монета ----------------

/** Випадок, однаковий в обох: його задає номер повідомлення, а він у відправника й отримувача той самий. Нічого додаткового не надсилаємо. */
internal fun chance(id: String, sides: Int): Int {
    var h = id.hashCode(); h = h xor (h ushr 16); h *= -0x7a143595; h = h xor (h ushr 13); h *= -0x3d4d51cb; h = h xor (h ushr 16)
    return Math.floorMod(h, sides)
}

internal fun isDice(t: String?) = t?.trim() == "🎲"
internal fun isCoin(t: String?) = t?.trim() == "🪙"

/** Велике емодзі: дотик — підстрибує, а довкола розлітаються малі. 🎲 і 🪙 справді кидаються. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BigEmoji(id: String, text: String, fresh: Boolean, enabled: Boolean, onDouble: () -> Unit, onTap: () -> Unit) {
    val v = LocalView.current
    var go by remember(id) { mutableIntStateOf(if (fresh) 1 else 0) }
    val dice = isDice(text); val coin = isCoin(text)
    val touch = if (!enabled) Modifier else Modifier.combinedClickable(remember { MutableInteractionSource() }, null,
        onDoubleClick = if (dice || coin) null else onDouble, onClick = { Haptic.tick(v); go++; onTap() })
    if (dice || coin) {
        val t = remember(id) { Animatable(1f) }
        LaunchedEffect(go) {
            if (go == 0) return@LaunchedEffect
            t.snapTo(0f); t.animateTo(1f, tween(if (dice) 1050 else 1200, easing = LinearOutSlowInEasing))
            Haptic.confirm(v); SoundFx.lock()
        }
        if (dice) Dice(chance(id, 6) + 1, { t.value }, touch) else Coin(chance(id, 2) == 0, { t.value }, touch)
        return
    }
    val y = remember(id) { Animatable(0f) }
    var burst by remember(id) { mutableLongStateOf(0L) }
    // щойно надіслане вже влітає саме (Bubble); тут — лише дотик
    LaunchedEffect(go) { if (go > (if (fresh) 1 else 0)) { burst = System.nanoTime(); y.hop(1.15f) } }
    Box(contentAlignment = Alignment.Center) {
        if (burst != 0L) Box(Modifier.height(0.dp)) { ReactionBurst(firstEmoji(text), burst, Modifier.offset(y = (-20).dp)) }
        Text(text, fontSize = 44.sp, lineHeight = 52.sp, modifier = touch.hopLayer(y, 26.dp))
    }
}

private fun firstEmoji(t: String): String = java.text.BreakIterator.getCharacterInstance().let { it.setText(t.trim()); val e = it.next(); if (e > 0) t.trim().substring(0, e) else t }

/** Підскоки, що згасають: [p] 0..1. */
private fun jump(p: Float) = abs(cos(p * 2.5f * PI.toFloat())) * (1f - p) * (1f - p)

@Composable
private fun Dice(n: Int, p: () -> Float, touch: Modifier) {
    val c = LocalChat.current
    val say = L("Кубик: {0}", n)
    Box(Modifier.padding(top = 46.dp, bottom = 6.dp, start = 10.dp, end = 10.dp).semantics { contentDescription = say }.then(touch).size(72.dp)
        .graphicsLayer { val v = p(); translationY = -jump(v) * 44.dp.toPx(); rotationZ = -(1f - v) * (1f - v) * 620f }) {
        Canvas(Modifier.fillMaxSize()) {
            val v = p(); val s = size.width
            // поки котиться — грані миготять, останню чверть уже видно справжню
            val face = if (v < 0.74f) (n + 1 + (v * 13).toInt() * 5) % 6 + 1 else n
            drawRoundRect(Color(0x33000000), Offset(0f, s * 0.05f), size, CornerRadius(s * 0.24f))
            drawRoundRect(Brush.linearGradient(listOf(Color.White, Color(0xFFE9E6F5))), cornerRadius = CornerRadius(s * 0.24f))
            drawRoundRect(c.accent.copy(alpha = 0.35f), cornerRadius = CornerRadius(s * 0.24f), style = Stroke(s * 0.025f))
            val l = 0.27f; val m = 0.5f; val r = 0.73f
            val at = when (face) {
                1 -> listOf(m to m); 2 -> listOf(l to l, r to r); 3 -> listOf(l to l, m to m, r to r)
                4 -> listOf(l to l, r to l, l to r, r to r); 5 -> listOf(l to l, r to l, m to m, l to r, r to r)
                else -> listOf(l to l, r to l, l to m, r to m, l to r, r to r)
            }
            at.forEach { (x, y) -> drawCircle(if (face == 1) Color(0xFFE5484D) else Color(0xFF2A2340), s * (if (face == 1) 0.12f else 0.085f), Offset(s * x, s * y)) }
        }
    }
}

@Composable
private fun Coin(eagle: Boolean, p: () -> Float, touch: Modifier) {
    val c = LocalChat.current
    val name = if (eagle) L("Орел") else L("Решка")
    Column(Modifier.padding(top = 52.dp, bottom = 4.dp, start = 10.dp, end = 10.dp).semantics(mergeDescendants = true) { contentDescription = name }.then(touch), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).graphicsLayer { val v = p(); translationY = -jump(v) * 50.dp.toPx(); rotationX = (1f - v) * (1f - v) * 1800f; cameraDistance = 14f * density }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.width / 2
                drawCircle(Color(0x33000000), r, center + Offset(0f, r * 0.08f))
                drawCircle(Brush.linearGradient(listOf(Color(0xFFFFE08A), Color(0xFFE7A93B))), r)
                drawCircle(Color(0xFFB87A1C), r * 0.86f, style = Stroke(r * 0.05f))
                drawCircle(Color(0x66FFFFFF), r * 0.94f, style = Stroke(r * 0.04f))
            }
            if (eagle) Icon(Lu.Bird, null, tint = Color(0xFF8A5710), modifier = Modifier.size(38.dp))
            else Text("1", color = Color(0xFF8A5710), fontSize = 34.sp, fontWeight = FontWeight.Black)
        }
        // підпис з'являється, коли монета вляглась: інакше видав би результат завчасно
        Box(Modifier.padding(top = 6.dp).graphicsLayer { alpha = ((p() - 0.85f) / 0.15f).coerceIn(0f, 1f) }) { Text(name, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Відступ знизу, який читають лише під час розкладки: змінюється щокадру (панель, клавіатура), а екран не перебудовується. */
fun Modifier.padBottom(bottom: () -> Int, extra: Dp = 0.dp): Modifier = layout { m, cs ->
    val b = bottom() + extra.roundToPx()
    val p = m.measure(cs.offset(vertical = -b))
    layout(p.width, (p.height + b).coerceIn(cs.minHeight, cs.maxHeight)) { p.place(0, 0) }
}

/** Два значки на одному місці: один відкручується, другий прикручується. */
@Composable
fun SwapIcon(on: Boolean, a: androidx.compose.ui.graphics.vector.ImageVector, b: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color) {
    val k by animateFloatAsState(if (on) 1f else 0f, spring(0.62f, 420f), label = "swap")
    Box {
        Icon(a, label, tint = tint, modifier = Modifier.graphicsLayer { alpha = (1f - k * 1.6f).coerceIn(0f, 1f); rotationZ = 90f * k; scaleX = 1f - 0.5f * k.coerceIn(0f, 1f); scaleY = scaleX })
        Icon(b, null, tint = tint, modifier = Modifier.graphicsLayer { alpha = ((k - 0.38f) * 1.6f).coerceIn(0f, 1f); rotationZ = -90f * (1f - k); scaleX = 0.5f + 0.5f * k; scaleY = scaleX })
    }
}

/** Вибраний у панелі смайл летить дугою просто до курсора в полі вводу. */
object EmojiFly {
    internal class Flight(val emoji: String, val from: Offset, val id: Long)
    internal val list = androidx.compose.runtime.mutableStateListOf<Flight>()
    /** Де зараз курсор (координати вікна); ставить поле вводу. */
    var target: (() -> Offset?)? = null
    private var n = 0L
    fun start(emoji: String, from: Offset) { if (target != null && list.size < 8) list += Flight(emoji, from, n++) }
}

@Composable
fun EmojiFlights() {
    if (EmojiFly.list.isEmpty()) return
    var origin by remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        EmojiFly.list.forEach { f -> androidx.compose.runtime.key(f.id) { Flying(f) { origin } } }
    }
}

@Composable
private fun Flying(f: EmojiFly.Flight, origin: () -> Offset) {
    val t = remember { Animatable(0f) }
    var to by remember { androidx.compose.runtime.mutableStateOf(f.from) }
    LaunchedEffect(Unit) {
        try {
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }   // смайл уже в полі — знаємо, де курсор
            to = EmojiFly.target?.invoke() ?: return@LaunchedEffect
            t.animateTo(1f, tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        } finally { EmojiFly.list.remove(f) }
    }
    Text(f.emoji, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { 27.dp.toSp() }, maxLines = 1, modifier = Modifier.graphicsLayer {
        val k = t.value; val o = origin()
        translationX = f.from.x + (to.x - f.from.x) * k - o.x - size.width / 2
        translationY = f.from.y + (to.y - f.from.y) * k - kotlin.math.sin(k * PI).toFloat() * 34.dp.toPx() - o.y - size.height / 2
        scaleX = 1f - 0.34f * k + 0.25f * kotlin.math.sin(k * PI).toFloat(); scaleY = scaleX
        alpha = if (k == 0f) 0f else ((1f - k) * 6f).coerceIn(0f, 1f)
    })
}

internal fun Modifier.layoutTall(full: Dp, k: () -> Float) = this.layout { m, cs ->
    val h = (full.toPx() * k().coerceAtLeast(0f)).toInt()
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(cs.maxWidth, h)); layout(p.width, h) { p.place(0, 0) }
}
