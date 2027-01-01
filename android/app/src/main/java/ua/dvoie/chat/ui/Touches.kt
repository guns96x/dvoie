package ua.dvoie.chat.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import kotlin.math.min

// Фішечки 2.23.2, які власник помацав і вибрав (22.12): рух і числа — з design/proto/fx1.html. Правила ті самі, що в Bounce.kt:
// рух щось каже, значення читаються лише під час малювання, у спокої не працює нічого.

/** Риска цитати виростає знизу, трохи вище за себе, й осідає; слова проявляються слідом. [ink] — видимість слів. */
class QuoteRise { val bar = Animatable(0f); val ink = Animatable(0f) }

@Composable
fun rememberQuoteRise(id: String): QuoteRise {
    val r = remember(id) { QuoteRise() }
    LaunchedEffect(r) { launch { r.bar.animateTo(1f, spring(0.52f, 650f)) }; r.ink.animateTo(1f, tween(110, easing = LinearEasing)) }
    return r
}

@Composable
fun QuoteBar(r: QuoteRise, brush: Brush) = Box(
    Modifier.width(3.dp).height(34.dp).graphicsLayer { scaleY = r.bar.value; transformOrigin = TransformOrigin(0.5f, 1f) }.clip(RoundedCornerShape(2.dp)).background(brush))

/** Рядок, який закреслюється рукою: риска йде від першої літери до останньої (150 мс), назад — швидше. */
@Composable
fun StrikeText(text: androidx.compose.ui.text.AnnotatedString, done: Boolean, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    val p = remember { Animatable(if (done) 1f else 0f) }
    LaunchedEffect(done) { p.animateTo(if (done) 1f else 0f, tween(if (done) 150 else 100, easing = LinearEasing)) }
    var lay by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, color = color, fontSize = size, onTextLayout = { lay = it }, modifier = modifier.drawWithContent {
        drawContent()
        val l = lay ?: return@drawWithContent
        if (p.value <= 0f) return@drawWithContent
        val whole = (0 until l.lineCount).sumOf { (l.getLineRight(it) - l.getLineLeft(it)).toDouble() }.toFloat()
        var left = whole * p.value
        for (i in 0 until l.lineCount) {
            val a = l.getLineLeft(i); val w = l.getLineRight(i) - a
            val y = l.getLineBaseline(i) - size.toPx() * 0.3f
            if (left > 0f && w > 0f) drawLine(color, Offset(a, y), Offset(a + min(w, left), y), 1.4.dp.toPx(), StrokeCap.Round)
            left -= w
        }
    })
}

/** На скільки тягнути вгору, щоб запис закріпився, і вбік, щоб скасувати. У dp: раніше були пікселі, тож на різних екранах — по-різному. */
val REC_LOCK = 64.dp
val REC_CANCEL = 56.dp
/** Коротший запис — випадковий дотик: не надсилаємо, а підказуємо, як записати. */
const val MIN_REC = 700L

/** Скасований системою дотик приходить як «відпустили», але вже спожитим. Раніше це надсилало голосове, яке людина ще говорила. */
internal fun lost(ch: androidx.compose.ui.input.pointer.PointerInputChange?) = ch == null || !ch.pressed && ch.isConsumed

/** Чекає, поки палець [id] відпустять: true — на самій кнопці, false — збоку (передумали) чи дотик забрала система. */
internal suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.releasedOn(id: androidx.compose.ui.input.pointer.PointerId): Boolean {
    while (true) {
        val p = awaitPointerEvent().changes.firstOrNull { it.id == id }
        if (lost(p)) return false
        if (!p!!.pressed) return p.position.x in 0f..size.width.toFloat() && p.position.y in 0f..size.height.toFloat()
    }
}

/** Замок над мікрофоном: дужка піднімається за пальцем, на межі зачиняється з пружиною й за мить зникає. [pull] — 0..1. */
@Composable
fun RecLock(pull: () -> Float, locked: Boolean, onShut: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val shut = remember { Animatable(0f) }   // 0 — за пальцем, далі пружина від піднятої дужки до замкненої
    val done by rememberUpdatedState(onShut)
    LaunchedEffect(locked) { if (locked) { shut.snapTo(1f); launch { shut.animateTo(0f, spring(0.48f, 900f)) }; delay(420); done() } }
    Column(modifier.glass(Rd.m, strong = true, depth = 8.dp).padding(vertical = 8.dp, horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(25.dp)) {
            val k = size.width / 24f; val ink = if (locked) c.accent else c.secondary
            val st = Stroke(2f * k, cap = StrokeCap.Round)
            val up = 7f * k * if (locked) shut.value else pull().coerceIn(0f, 1f)
            translate(0f, -up * 0.55f) {
                val hasp = Path().apply { moveTo(7f * k, 12f * k); lineTo(7f * k, 8f * k); cubicTo(7f * k, 1.4f * k, 17f * k, 1.4f * k, 17f * k, 8f * k); lineTo(17f * k, 12f * k) }
                drawPath(hasp, ink, style = st)
            }
            drawRoundRect(if (locked) c.accent else c.card.copy(alpha = 1f), Offset(4f * k, 11f * k), Size(16f * k, 11f * k), CornerRadius(2.4f * k))
            drawRoundRect(ink, Offset(4f * k, 11f * k), Size(16f * k, 11f * k), CornerRadius(2.4f * k), st)
            drawLine(if (locked) c.onAccent else ink, Offset(12f * k, 15f * k), Offset(12f * k, 18f * k), 2f * k, StrokeCap.Round)
        }
        Icon(Lu.ChevronUp, null, tint = c.secondary.copy(alpha = if (locked) 0f else 1f), modifier = Modifier.size(17.dp))
    }
}

/** Скісна риска поверх значка (мікрофон вимкнено): прокреслюється за 110 мс. */
@Composable
fun Slash(on: Boolean, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val p = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) { p.animateTo(if (on) 1f else 0f, tween(110)) }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        if (p.value > 0.01f) drawLine(color, Offset(2f * k, 2f * k), Offset((2f + 20f * p.value) * k, (2f + 20f * p.value) * k), 2.5f * k, StrokeCap.Round)
    }
}

/**
 * «Лінія зійшлася»: поки з'єднуємось, навколо фото дві незамкнені дуги; відповіли — сходяться в коло (240 мс), коло ледь стискається й тане.
 * [onRing] — мить замикання (вібрація). Дзвінок, що вже триває (повернулись у вікно), дуг не має.
 */
@Composable
fun CallArcs(active: Boolean, avatar: Dp, onRing: () -> Unit) {
    var over by rememberSaveable { mutableStateOf(active) }
    if (over) return
    val close = remember { Animatable(0f) }; val shrink = remember { Animatable(1f) }; val fade = remember { Animatable(1f) }
    val ring by rememberUpdatedState(onRing)
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        close.animateTo(1f, tween(240)); ring()
        launch { shrink.animateTo(0.96f, spring(0.7f, 650f)) }
        fade.animateTo(0f, tween(310)); over = true
    }
    val d = avatar + 24.dp
    Canvas(Modifier.requiredSize(d).graphicsLayer { scaleX = shrink.value; scaleY = scaleX; alpha = fade.value }) {
        val w = 3.dp.toPx(); val sweep = 110f + 70f * close.value
        for (from in floatArrayOf(-68f, 112f)) drawArc(Color.White.copy(alpha = 0.85f), from, sweep, false,
            Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/**
 * «Розмова почалася»: перша відповідь у чаті. Між двома першими бульбашками на мить розступається місце, від них назустріч ідуть лінії,
 * сходяться в іскру й тануть. Один раз за чат. [mineAbove], [mine] — чиї попереднє й нове повідомлення (мої — праворуч).
 */
@Composable
fun FirstReply(mineAbove: Boolean, mine: Boolean, onEnd: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    val t = remember { Animatable(0f) }; val room = remember { Animatable(0f) }
    val end by rememberUpdatedState(onEnd)
    LaunchedEffect(Unit) {
        delay(260)   // спершу сама відповідь стає на місце
        room.animateTo(1f, spring(0.8f, 500f))
        launch { delay(230); Haptic.tick(view) }
        t.animateTo(700f, tween(700, easing = LinearEasing))
        room.animateTo(0f, spring(1f, 500f)); end()
    }
    fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    val path = remember { Path() }; val part = remember { Path() }; val pm = remember { PathMeasure() }
    Canvas(Modifier.fillMaxWidth().tall(44.dp) { room.value }) {
        if (t.value <= 0f || size.height < 8.dp.toPx()) return@Canvas
        val ms = t.value; val p = smooth(ms / 230f); val a = 1f - smooth((ms - 340f) / 360f)
        val cx = size.width / 2; val cy = size.height / 2; val g = 29.dp.toPx(); val e = 10.dp.toPx()
        val st = Stroke(1.9.dp.toPx(), cap = StrokeCap.Round)
        fun line(right: Boolean, top: Boolean) {
            val x = size.width * if (right) 0.8f else 0.2f; val s = if (right) 1 else -1; val v = if (top) -1 else 1
            path.reset(); path.moveTo(x, if (top) 0f else size.height); path.cubicTo(x, cy, cx + g * s, cy + e * v, cx, cy)
            pm.setPath(path, false); part.reset(); pm.getSegment(0f, pm.length * p, part, true)
            drawPath(part, c.accent, alpha = a, style = st)
        }
        line(right = mineAbove, top = true); line(right = mine, top = false)
        val k = smooth((ms - 203f) / 137f)
        if (k > 0f) translate(cx, cy) { scale(k, Offset.Zero) {
            val r = e; path.reset(); path.moveTo(-r, 0f)
            path.quadraticTo(0f, 0f, 0f, -r); path.quadraticTo(0f, 0f, r, 0f); path.quadraticTo(0f, 0f, 0f, r); path.quadraticTo(0f, 0f, -r, 0f); path.close()
            drawPath(path, c.accent, alpha = a); drawPath(path, c.accent, alpha = a, style = Stroke(1.2.dp.toPx()))
        } }
    }
}

/** Висота [full] × частка, яку читаємо лише під час розкладки. */
fun Modifier.tall(full: Dp, k: () -> Float) = this.then(Modifier.layoutTall(full, k))

/** Спогад «Той самий день»: дві дати й лінія часу між ними, за пів секунди — вже там. */
@Composable
fun SameDay(then: Long, now: Long, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val run = remember { Animatable(0f) }; val fade = remember { Animatable(1f) }
    val end by rememberUpdatedState(onEnd)
    LaunchedEffect(Unit) { run.animateTo(1f, tween(450)); delay(120); fade.animateTo(0f, tween(135)); end() }
    Column(modifier.graphicsLayer { alpha = fade.value }.widthIn(max = 340.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 14.dp, opaque = true).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (t in longArrayOf(then, now)) Text(if (t == now) L("Сьогодні") else dayLabel(t), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Canvas(Modifier.padding(top = 6.dp).fillMaxWidth().height(28.dp)) {
            val y = size.height / 2; val a = 4.dp.toPx(); val b = size.width - a; val x = a + (b - a) * run.value
            drawLine(c.accent.copy(alpha = 0.24f), Offset(a, y), Offset(b, y), 2.dp.toPx(), StrokeCap.Round)
            for (i in 1..11) { val mx = a + (b - a) * i / 12f   // місяці
                drawLine(c.accent.copy(alpha = if (mx <= x) 0.9f else 0.22f), Offset(mx, y - 5.dp.toPx()), Offset(mx, y + 5.dp.toPx()), 1.2.dp.toPx(), StrokeCap.Round) }
            drawLine(c.accent, Offset(a, y), Offset(x, y), 2.5.dp.toPx(), StrokeCap.Round)
            drawCircle(c.accent, 4.dp.toPx(), Offset(a, y)); drawCircle(c.accent, 5.dp.toPx(), Offset(x, y))
        }
    }
}

/** Кнопка «До сьогодні» після спогаду. */
@Composable
fun BackToToday(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    Row(modifier.glass(CircleShape, strong = true, depth = 10.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lu.ChevronDown, null, tint = c.accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(L("До сьогодні"), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Точне гортання: палець убік від маніпулятора — стрічка йде вчетверо повільніше. */
class FineDrive {
    var k by mutableFloatStateOf(0f)
    private var armed = false
    /** [aside] — на скільки dp палець лівіше за місце дотику; true — щойно ввійшли в точний режим. */
    fun move(aside: Float): Boolean {
        k = ((aside - 24f) / 48f).coerceIn(0f, 1f)
        if (k < 0.88f) armed = false
        return (k == 1f && !armed).also { if (it) armed = true }
    }
    val speed get() = 1f - 0.75f * k
    suspend fun release() { armed = false; animate(k, 0f, animationSpec = spring(0.65f, 700f)) { v, _ -> k = v } }
}

/**
 * «Потягни за три крапки»: рядок, що не вліз, ведеться пальцем ліворуч, як смужка паперу в прорізі, — видно решту. Відпустили — повернувся.
 * Повний текст міряємо лише під пальцем; рядок без трьох крапок — звичайний напис. Праворуч і вгору-вниз дотик не наш (меню, гортання).
 */
@Composable
fun PeekLine(text: AnnotatedString, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    val view = LocalView.current; val scope = rememberCoroutineScope()
    var cut by remember { mutableStateOf(false) }; var held by remember { mutableStateOf(false) }
    val x = remember { Animatable(0f) }; val open by remember { derivedStateOf { held || x.value != 0f } }
    var wide by remember { mutableIntStateOf(0) }; var full by remember { mutableIntStateOf(0) }
    val part = remember(text) { if (text.length <= PEEK) text else buildAnnotatedString { append(text.subSequence(0, PEEK)); append("…") } }
    Box(modifier.clipToBounds().onSizeChanged { wide = it.width }.then(if (!cut) Modifier else Modifier.pointerInput(Unit) {
        val spare = 8.dp.toPx()
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            var first = 0f
            val go = awaitHorizontalTouchSlopOrCancellation(d.id) { ch, over -> if (over < 0f) { ch.consume(); first = over } } ?: return@awaitEachGesture
            var at = 0f; var told = false; held = true
            try {
                ownDrag(go.id, first) { dx ->
                    at = (at + dx).coerceAtMost(0f)
                    val room = (full - wide).coerceAtLeast(0).toFloat()
                    val gear = (room / (wide * 0.7f).coerceAtLeast(1f)).coerceIn(1f, 3.5f)   // довге — трохи швидше за палець: до кінця за один рух
                    val v = at * gear; val end = v <= -room
                    if (end && !told && room > 0f) Haptic.tick(view); told = end
                    val to = if (end) -room - spare * (1f - 1f / (1f + (-v - room) / (spare * 6f))) else v
                    scope.launch { x.snapTo(to) }
                }
            } finally { scope.launch { x.animateTo(0f, spring(0.78f, 480f)); }; held = false }
        }
    })) {
        Text(if (open) part else text, color = color, fontSize = size, maxLines = 1, softWrap = !open, overflow = if (open) TextOverflow.Visible else TextOverflow.Ellipsis,
            onTextLayout = { if (!open) cut = it.hasVisualOverflow },
            modifier = if (!open) Modifier else Modifier.wrapContentWidth(Alignment.Start, unbounded = true).onSizeChanged { full = it.width }.graphicsLayer { translationX = x.value })
    }
}
private const val PEEK = 180

/**
 * Веде палець, коли рух уже наш, і забирає кожну подію — нерухому теж: інакше бокове меню списку чатів підхоплює дотик, щойно палець завмер.
 * true — палець відпустили самі, false — дотик забрала система.
 */
internal suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.ownDrag(id: androidx.compose.ui.input.pointer.PointerId, first: Float = 0f, onMove: (Float) -> Unit): Boolean {
    if (first != 0f) onMove(first)   // швидкий змах: увесь шлях міг уміститись в одну подію
    while (true) {
        val p = awaitPointerEvent().changes.firstOrNull { it.id == id } ?: return false
        if (!p.pressed) return (!p.isConsumed).also { p.consume() }
        val dx = p.positionChange().x; p.consume(); if (dx != 0f) onMove(dx)
    }
}
