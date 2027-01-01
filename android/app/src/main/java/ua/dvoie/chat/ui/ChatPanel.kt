package ua.dvoie.chat.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import ua.dvoie.chat.L

/** Що вміє панель чату. Порядок тут — порядок за замовчуванням; перші [PanelPrefs.QUICK] — одразу, решта — другим свайпом. */
enum class PanelFn(val icon: ImageVector) {
    CALL(Lu.Phone), VIDEO(Lu.Video), SEARCH(Lu.Search), MUTE(Lu.Bell), NOTES(Lu.NotebookPen),
    RADIO(Lu.Radio), UNHEARD(Lu.Headphones), INFO(Lu.Lock), WISHES(Lu.Gift), DATE(Lu.CalendarSearch), TTL(Lu.Timer), SECURE(Lu.EyeOff),
    SOUNDS(Lu.BellRing), DUO(Lu.Sparkles), ASK(Lu.Speech), WALL(Lu.Image), MUSIC(Lu.MusicTwo), HOME(Lu.HousePlus), CLEAR(Lu.TrashTwo);

    val title get() = when (this) {
        CALL -> L("Дзвінок"); VIDEO -> L("Відеодзвінок"); SEARCH -> L("Пошук у чаті"); MUTE -> L("Сповіщення чату")
        NOTES -> L("Спільні нотатки"); INFO -> L("Шифрування і код безпеки"); WISHES -> L("Список бажань"); DATE -> L("Перейти до дати")
        TTL -> L("Автовидалення"); SECURE -> L("Заборонити скріншоти"); SOUNDS -> L("Звуки чату"); MUSIC -> L("Попросити ділитися музикою")
        HOME -> L("Додати на робочий стіл"); CLEAR -> L("Очистити історію"); RADIO -> L("Рація: тримай і говори")
        UNHEARD -> L("Непрослухані й непереглянуті"); DUO -> L("Удвох: чотири гри"); ASK -> L("Спитати: відповідь одним дотиком"); WALL -> L("Фон чату: своє фото")
    }
    /** Короткий підпис під кнопкою — в один рядок. */
    val short get() = when (this) {
        CALL -> L("Дзвінок"); VIDEO -> L("Відео"); SEARCH -> L("Пошук"); MUTE -> L("Тихо"); NOTES -> L("Нотатки"); INFO -> L("Безпека")
        WISHES -> L("Бажання"); DATE -> L("Дата"); TTL -> L("Зникання"); SECURE -> L("Скріншоти"); SOUNDS -> L("Звуки"); MUSIC -> L("Музика")
        HOME -> L("Ярлик"); CLEAR -> L("Очистити"); RADIO -> L("Рація"); UNHEARD -> L("Не слухали"); DUO -> L("Удвох"); ASK -> L("Спитати"); WALL -> L("Фон")
    }
}

/** Кнопка панелі в конкретному чаті: [on] — увімкнено чи головна дія (підсвічена). */
class PanelButton(
    val fn: PanelFn, val onClick: () -> Unit, val icon: ImageVector = fn.icon,
    val title: String = fn.title, val short: String = fn.short, val on: Boolean = false, val count: Int = 0,
)

/** Як людина склала панель чату (Налаштування → «Панель чату»). */
object PanelPrefs {
    const val QUICK = 5
    const val BUTTONS = 0; const val LABELS = 1; const val TEXT = 2
    private lateinit var sp: android.content.SharedPreferences
    val view = mutableIntStateOf(LABELS)
    val quick = mutableStateOf(PanelFn.entries.take(QUICK))
    val more = mutableStateOf(PanelFn.entries.drop(QUICK))
    val hidden get() = PanelFn.entries.filter { it !in quick.value && it !in more.value }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("panel", Context.MODE_PRIVATE)
        view.intValue = sp.getInt("view", LABELS).coerceIn(BUTTONS, TEXT)
        fun read(k: String) = sp.getString(k, null)?.split(',')?.mapNotNull { id -> PanelFn.entries.firstOrNull { it.name == id } }
        val q = read("quick") ?: return
        val m = read("more").orEmpty(); val off = read("off").orEmpty()
        // функція, якої ще не було, коли людина складала панель, — у другий рівень, щоб про неї дізнались
        apply(q, m + PanelFn.entries.filter { it !in q && it !in m && it !in off })
    }

    private fun apply(q: List<PanelFn>, m: List<PanelFn>) {
        quick.value = q.distinct().take(QUICK)
        more.value = (q.distinct().drop(QUICK) + m).distinct().filter { it !in quick.value }
    }

    fun set(q: List<PanelFn>, m: List<PanelFn>) {
        apply(q, m)
        fun s(l: List<PanelFn>) = l.joinToString(",") { it.name }
        sp.edit().putString("quick", s(quick.value)).putString("more", s(more.value)).putString("off", s(hidden)).apply()
    }
    fun setView(v: Int) { view.intValue = v; sp.edit().putInt("view", v).apply() }
    fun reset() { set(PanelFn.entries.take(QUICK), PanelFn.entries.drop(QUICK)); setView(LABELS) }

    /** Розкласти доступні в цьому чаті кнопки на два рівні. Де якоїсь немає (дзвінок у групі), на її місце підсувається наступна. */
    fun split(all: List<PanelButton>): Pair<List<PanelButton>, List<PanelButton>> {
        val by = all.associateBy { it.fn }
        val q = quick.value.mapNotNull(by::get); val m = more.value.mapNotNull(by::get)
        val gap = (quick.value.size - q.size).coerceAtMost(m.size)
        return (q + m.take(gap)) to m.drop(gap)
    }
}

/**
 * Свайпи шторки: униз — перший рівень, ще раз униз (чи той самий свайп далі) — другий; угору — у зворотному порядку.
 * Рівні: 0 закрито, 1, 2.
 */
fun Modifier.panelDrag(p: ChatPull, set: (Int) -> Unit): Modifier = pointerInput(p) {
    var at = 0f; val speed = androidx.compose.ui.input.pointer.util.VelocityTracker()
    fun drop(fling: Boolean) { val l = p.near(at, if (fling) speed.calculateVelocity().y / density else 0f); p.byHand = true; set(l); p.held = false }
    detectVerticalDragGestures(
        onDragStart = { at = p.h.value.coerceAtLeast(0f); speed.resetTracking(); p.held = true },
        onDragEnd = { drop(true) }, onDragCancel = { drop(false) },
    ) { ch, dy ->
        ch.consume(); speed.addPosition(ch.uptimeMillis, ch.position)
        at = (at + dy).coerceIn(0f, if (p.two > 0f) p.two else size.height + 300f * density); p.follow(at)
    }
}

/** Шторка чату в руці: видима висота [h] точно за пальцем; відпустили — сідає на найближчий рівень ([one] — перші кнопки, [two] — усі). */
class ChatPull(private val scope: kotlinx.coroutines.CoroutineScope) {
    val h = androidx.compose.animation.core.Animatable(0f)
    var one by mutableFloatStateOf(0f); var two by mutableFloatStateOf(0f)
    /** Висота ручки на нижньому краї: вище за неї видно кнопки. */
    var grip = 0f
    var held by mutableStateOf(false)
    /** Рівень змінили рукою — у мить, коли шторка сіла, один поштовх. */
    var byHand = false
    val open by androidx.compose.runtime.derivedStateOf { held || h.value > 0.5f }
    /** Наскільки відкрито перший рівень, 0..1: затемнення, стрілка. */
    val k get() = if (one > 0f) (h.value / one).coerceIn(0f, 1f) else 0f
    fun follow(v: Float) { scope.launch { h.snapTo(v) } }
    fun near(v: Float, dpPerSec: Float): Int {
        val far = two > one + 1f
        val l = when { dpPerSec > 900f -> if (v < one) 1 else 2; dpPerSec < -900f -> if (v > one + 1f) 1 else 0; v < one / 2 -> 0; v < (one + two) / 2 -> 1; else -> 2 }
        return if (far) l else l.coerceAtMost(1)
    }
    /** Наскільки готовий стик: до половини шляху 0 — рівне суцільне тіло; далі боки сходяться в талію, і на місці 1 — під шов. */
    val joint get() = if (one > 0f) soft((h.value / one - .45f) / .5f) else 0f
    /** Шов ([SeamInk]): 0 — ще не з'єднано; шторка сіла — біжить до 1, це і є спалах; 1 — охололо. */
    val weld = androidx.compose.animation.core.Animatable(0f)
    private var welded = false
    suspend fun settle(level: Int, onLand: () -> Unit) {
        val goal = when (level) { 0 -> 0f; 1 -> one; else -> two }
        if (level > 0 && goal <= 0f) { h.snapTo(1f); return }   // ще не міряли: показати й дочекатися висоти
        var told = !byHand; byHand = false; val from = h.value
        fun land() {
            if (!told) { told = true; onLand() }
            if (level > 0 && !welded) { welded = true; scope.launch { weld.snapTo(0f); weld.animateTo(1f, androidx.compose.animation.core.tween(620, easing = androidx.compose.animation.core.LinearEasing)) } }
        }
        // «сіла» — щойно дійшла до місця: на швидкому русі кадр легко перескакує саму позначку
        h.animateTo(goal, spring(if (level == 0) 1f else 0.78f, 480f)) { if (if (goal >= from) value >= goal - 3f else value <= goal + 3f) land() }
        land()
        if (level == 0) { welded = false; weld.snapTo(0f) }
    }
}

/**
 * Затемнення за шторкою. Шапка лишається світлою, а тінь народжується під нею з нуля й густішає вздовж шторки, тож межі ніде не видно: рівне починалось лінією
 * посеред шапки — «чорна смуга між шторкою та бровкою» (власник, 30.12.2026). Сила росте так само м'яко: і на початку руху, і коли шторка сідає.
 */
fun Modifier.panelShade(c: ChatColors, p: ChatPull): Modifier = drawWithCache {
    val long = 230.dp.toPx(); fun soft(t: Float) = t * t * (3 - 2 * t)
    // дев'ять точок плавної кривої: у прямої злам на кожному кінці, і око бачить його смугою
    val ramp = Brush.verticalGradient(*Array(9) { val t = it / 8f; t to c.veil.copy(alpha = soft(t)) }, startY = 0f, endY = long)
    onDrawBehind {
        val k = p.k; if (k <= 0f) return@onDrawBehind
        val s = (p.h.value / long).coerceAtLeast(1f)   // шторка довша — і перехід довший
        scale(1f, s, Offset.Zero) { drawRect(ramp, size = Size(size.width, size.height / s), alpha = c.veilPower * soft(k)) }
    }
}

/** Вміст шторки за висотою [p]: перший рівень, під ним решта, ручка завжди на нижньому краї. */
@Composable
fun PullPanel(p: ChatPull, all: List<PanelButton>, deep: Boolean, onDeep: (Boolean) -> Unit, modifier: Modifier = Modifier, head: @Composable () -> Unit) {
    // низьке вікно (телефон боком, розділений екран): два рівні не вмістяться — усе одним списком, що гортається
    val screen = LocalConfiguration.current.screenHeightDp; val low = screen < 480
    val (quick, more) = PanelPrefs.split(all).let { (q, m) -> if (low) (q + m) to emptyList() else q to m }
    val bar = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    // другий рівень існує, лише коли до нього дійшли: інакше його читав би TalkBack і він забирав би дотики
    val deeper by remember(p) { androidx.compose.runtime.derivedStateOf { p.held || p.h.value > p.one + 1f } }
    androidx.compose.ui.layout.Layout(contents = listOf(
        { val sc = rememberScrollState()
            Column(Modifier.melt(p, upTo = { p.one }) { 0f }.verticalScroll(sc, enabled = sc.maxValue in 1 until Int.MAX_VALUE).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) { head(); PanelButtons(quick) } },
        { if (more.isNotEmpty() && (deep || deeper)) {
            val sc = rememberScrollState()
            // гортається лише те, що не влізло: інакше список забирав би свайп угору, яким шторку згортають
            Column(Modifier.heightIn(max = (screen * 0.55f).dp).melt(p, upTo = { p.two }) { p.one - p.grip }.verticalScroll(sc, enabled = deep && sc.maxValue > 0).padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(if (PanelPrefs.view.intValue == PanelPrefs.TEXT) 0.dp else 12.dp)); PanelButtons(more)
            }
        } },
        { if (more.isNotEmpty()) PanelHandle(deep, onDeep, p) else Spacer(Modifier.height(14.dp)) },
    ), modifier = modifier) { (a, b, c), cs ->
        val free = cs.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val grip = c.map { it.measure(free) }; val gh = grip.sumOf { it.height }
        // уся шторка — в межах вікна: спершу перші кнопки (решті лишаємо третину), далі решта — скільки є
        val room = if (cs.hasBoundedHeight) cs.maxHeight - bar - gh else 100_000
        val top = a.map { it.measure(free.copy(maxHeight = (if (more.isEmpty()) room else room - room * 3 / 10).coerceAtLeast(96.dp.roundToPx()))) }; val th = top.sumOf { it.height }
        val rest = b.map { it.measure(free.copy(maxHeight = (room - th).coerceAtLeast(72.dp.roundToPx()))) }; val rh = rest.sumOf { it.height }
        val one = (th + gh).toFloat(); val two = one + rh
        p.grip = gh.toFloat(); if (p.one != one) p.one = one
        if (p.two != two) p.two = two
        val h = p.h.value.roundToInt().coerceAtLeast(0)
        layout(cs.maxWidth, h) {
            val floor = (h - gh).coerceAtLeast(0)   // ручка зверху нічого не перекриває: кнопки видно лише до неї
            top.forEach { it.placeWithLayer(0, 0) { clip = true; shape = CutTo(floor); alpha = soft((h - gh) / (th * .5f)) } }
            if (h > one) rest.forEach { it.placeWithLayer(0, th) { clip = true; shape = CutTo(floor - th); alpha = ((h - one) / rh.coerceAtLeast(1) * 1.8f).coerceIn(0f, 1f) } }
            grip.forEach { it.place(0, h - gh) }
        }
    }
}

/** Доки шторка їде (не дійшла до [upTo]), її вміст унизу тане, а не ріжеться лінією посеред аватара; [from] — де цей вміст починається. Стала — звичайний вигляд, без зайвого полотна. */
private fun Modifier.melt(p: ChatPull, upTo: () -> Float, from: () -> Float): Modifier = graphicsLayer { compositingStrategy = if (p.h.value < upTo() - 1f) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto }
    .drawWithContent {
        drawContent(); if (p.h.value >= upTo() - 1f) return@drawWithContent
        val end = p.h.value - p.grip - from(); drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = end - 34.dp.toPx(), endY = end), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Стрілка шторки: вниз — закрито, угору — відкрито. Посеред руху вирівнюється в риску, а не повертається боком: на півдорозі вона скидалась на криву галочку. */
internal fun Modifier.foldArrow(p: ChatPull, tint: Color): Modifier = drawBehind {
    val u = size.minDimension / 24; val y = 3 * (1 - 2 * soft(p.k))
    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(6 * u, (12 - y) * u); lineTo(12 * u, (12 + y) * u); lineTo(18 * u, (12 - y) * u) }, tint,
        style = androidx.compose.ui.graphics.drawscope.Stroke(1.8f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

private class CutTo(private val h: Int) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, h.coerceAtLeast(0).toFloat()))
}

/** Ручка на нижньому краї. Доки шторка [p] ледь вийшла, місця під неї нема: риска й напис проступають, лише коли під ними вже є тіло, а не поверх імені в шапці (відео власника, 31.12.2026). */
@Composable
private fun PanelHandle(deep: Boolean, onDeep: (Boolean) -> Unit, p: ChatPull? = null) = Box(
    Modifier.fillMaxWidth().height(40.dp).clickable(remember { MutableInteractionSource() }, null) { onDeep(!deep) }
        .semantics { contentDescription = if (deep) L("Менше функцій") else L("Усі функції чату") },
    contentAlignment = Alignment.BottomCenter
) { Column(horizontalAlignment = Alignment.CenterHorizontally) {   // сама риска не казала, що за нею ще тринадцять функцій
    Text(if (deep) L("Менше функцій") else L("Усі функції"), color = LocalChat.current.secondary, fontSize = 12.sp, maxLines = 1,
        modifier = Modifier.graphicsLayer { alpha = if (p == null) 1f else soft((p.h.value - 36.dp.toPx()) / 28.dp.toPx()) })
    Box(Modifier.graphicsLayer { alpha = if (p == null) 1f else soft((p.h.value - 12.dp.toPx()) / 14.dp.toPx()) }.padding(top = 4.dp, bottom = 6.dp).size(width = 38.dp, height = 4.dp).clip(CircleShape).background(LocalChat.current.secondary.copy(alpha = 0.5f)))
} }

/** Кнопки обох рівнів у вибраному вигляді й ручка внизу. */
@Composable
fun PanelBody(all: List<PanelButton>, deep: Boolean, onDeep: (Boolean) -> Unit) {
    val c = LocalChat.current
    val (quick, more) = PanelPrefs.split(all)
    PanelButtons(quick)
    AnimatedVisibility(deep && more.isNotEmpty(),
        enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = 380f), expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) {
        val sc = rememberScrollState()
        // гортається лише те, що не влізло: інакше список забирав би свайп угору, яким шторку згортають
        Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp).verticalScroll(sc, enabled = sc.maxValue > 0)) {
            Spacer(Modifier.height(if (PanelPrefs.view.intValue == PanelPrefs.TEXT) 0.dp else 12.dp))
            PanelButtons(more)
        }
    }
    if (more.isNotEmpty()) PanelHandle(deep, onDeep)
}

@Composable
private fun PanelButtons(list: List<PanelButton>) {
    val c = LocalChat.current
    if (PanelPrefs.view.intValue == PanelPrefs.TEXT) Column {
        list.forEach { b ->
            val tint = if (b.fn == PanelFn.CLEAR) MaterialTheme.colorScheme.error else c.text
            Row(Modifier.fillMaxWidth().clip(Rd.s).clickable(onClick = b.onClick).padding(horizontal = 6.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(b.icon, null, tint = if (b.fn == PanelFn.CLEAR) tint else c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Text(b.title, color = tint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (b.count > 0) RollingCount(b.count, c.accent, 14.sp, max = 99)
            }
        }
    } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        list.chunked(PanelPrefs.QUICK).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { b -> Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { PanelTile(b, PanelPrefs.view.intValue == PanelPrefs.LABELS) } }
                // короткий другий ряд стоїть під першим, а не розтягується
                repeat(PanelPrefs.QUICK - row.size) { if (list.size > PanelPrefs.QUICK) Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PanelTile(b: PanelButton, label: Boolean) {
    val c = LocalChat.current
    // Дотик — по всій плитці (кружок + підпис), а відгук лише в самому кружку: хвиля всередині кола
    // й легке «пружне» стискання. Раніше хвиля без меж малювала великий сірий ореол поверх підпису.
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "act")
    val danger = b.fn == PanelFn.CLEAR
    Column(Modifier.clickable(src, null, onClickLabel = b.title, onClick = b.onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
        Box(
            Modifier.size(48.dp).graphicsLayer { scaleX = press; scaleY = press }
                .then(if (b.on) Modifier.softShadow(CircleShape, 12.dp, Aurora.glow(c, 0.5f)).clip(CircleShape).background(c.brand) else Modifier.glass(CircleShape, depth = 6.dp))
                .clip(CircleShape).indication(src, ripple()),
            contentAlignment = Alignment.Center
        ) {
            Icon(b.icon, if (label) null else b.title, modifier = Modifier.size(20.dp),
                tint = if (b.on) c.onBrand else if (danger) MaterialTheme.colorScheme.error else c.text)
        }
        if (b.count > 0) Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(4.dp.roundToPx(), -3.dp.roundToPx()) }.hopOnMore(b.count).clip(CircleShape).background(c.accent).padding(horizontal = 6.dp, vertical = 1.dp)) {
            RollingCount(b.count, c.onAccent, 11.sp, max = 99)
        }
        }
        if (label) {
            Spacer(Modifier.height(5.dp))
            FitText(b.short, 11f, 8.5f, 1.25f, androidx.compose.material3.LocalTextStyle.current.copy(color = if (danger) MaterialTheme.colorScheme.error else c.text.copy(alpha = 0.85f), textAlign = TextAlign.Center))
        }
    }
}

/** Налаштування → «Панель чату»: вигляд кнопок і три списки, між якими функції перетягують за ручку. */
@Composable
fun PanelSettings() {
    val c = LocalChat.current
    val hv = LocalView.current
    val view = PanelPrefs.view.intValue
    SettingsGroup(L("Вигляд")) {
        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(L("Кнопки"), L("З підписами"), L("Текстом")).forEachIndexed { i, t ->
                val sel = view == i
                Text(t, color = if (sel) c.onAccent else c.text, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).clip(Rd.s).background(if (sel) c.accent else c.accent.copy(alpha = 0.12f))
                        .clickable { Haptic.tick(hv); PanelPrefs.setView(i) }.padding(vertical = 10.dp))
            }
        }
        // так виглядатиме
        var deep by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
            PanelBody(PanelFn.entries.map { PanelButton(it, onClick = {}, on = it == PanelFn.CALL) }, deep) { deep = it }
        }
    }

    // Один список із трьома заголовками «#…»: перетягнули рядок за заголовок — він в іншій частині
    val quick = PanelPrefs.quick.value; val more = PanelPrefs.more.value
    val rows = remember(quick, more) {
        mutableStateListOf<Any>().apply { add("#quick"); addAll(quick); add("#more"); addAll(more); add("#off"); addAll(PanelPrefs.hidden) }
    }
    fun save() {
        val m = rows.indexOf("#more"); val o = rows.indexOf("#off")
        PanelPrefs.set(rows.subList(1, m).filterIsInstance<PanelFn>(), rows.subList(m + 1, o).filterIsInstance<PanelFn>())
    }
    fun move(fn: PanelFn, by: Int) { val i = rows.indexOf(fn); val j = i + by; if (j in 1 until rows.size) { rows[i] = rows[j]; rows[j] = fn } }
    val rowH = 48.dp
    val h = with(LocalDensity.current) { rowH.toPx() }
    var held by remember { mutableStateOf<PanelFn?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    SettingsGroup(null) {
        Box(Modifier.fillMaxWidth().height(rowH * rows.size)) {
            rows.forEachIndexed { i, r -> key(r) {
                val up = held != null && r == held
                val place by animateIntAsState((i * h).roundToInt(), spring(dampingRatio = 0.85f, stiffness = 500f), label = "row")
                val base = Modifier.fillMaxWidth().height(rowH).offset { IntOffset(0, if (up) (i * h + dy).roundToInt() else place) }
                if (r !is PanelFn) Row(base.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (r) { "#quick" -> L("Перші кнопки"); "#more" -> L("Після другого свайпу"); else -> L("Прибрано") },
                        color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (r == "#quick") Text(L("до {0}", PanelPrefs.QUICK), color = c.secondary, fontSize = 13.sp)
                } else {
                    val off = i > rows.indexOf("#off")
                    Row(
                        base.zIndex(if (up) 1f else 0f).then(if (up) Modifier.padding(horizontal = 6.dp).glass(Rd.s, strong = true, depth = 10.dp, opaque = true) else Modifier.padding(horizontal = 6.dp))
                            .semantics {
                                customActions = listOf(CustomAccessibilityAction(L("Вище")) { move(r, -1); save(); true }, CustomAccessibilityAction(L("Нижче")) { move(r, 1); save(); true })
                            }.padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(r.icon, null, tint = if (off) c.secondary else c.accent, modifier = Modifier.size(20.dp))
                        Text(r.title, color = if (off) c.secondary else c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
                        Box(Modifier.size(44.dp).clip(CircleShape).clickable {
                            Haptic.tick(hv); rows.remove(r)
                            if (off) rows.add(rows.indexOf("#off"), r) else rows.add(rows.indexOf("#off") + 1, r)
                            save()
                        }, contentAlignment = Alignment.Center) {
                            Icon(if (off) Lu.Plus else Lu.X, (if (off) L("Додати") else L("Прибрати")) + ": " + r.title, tint = c.secondary, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.size(44.dp).semantics { contentDescription = L("Перетягнути") + ": " + r.title }.pointerInput(r) {
                            fun drop() { held = null; dy = 0f; save() }
                            detectVerticalDragGestures(
                                onDragStart = { held = r; dy = 0f; Haptic.tick(hv) }, onDragEnd = { drop() }, onDragCancel = { drop() },
                            ) { ch, d ->
                                ch.consume(); dy += d
                                while (dy > h / 2 && rows.indexOf(r) < rows.size - 1) { move(r, 1); dy -= h; Haptic.tick(hv) }
                                while (dy < -h / 2 && rows.indexOf(r) > 1) { move(r, -1); dy += h; Haptic.tick(hv) }
                            }
                        }, contentAlignment = Alignment.Center) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { repeat(2) { Box(Modifier.size(width = 18.dp, height = 2.dp).background(c.secondary)) } }
                        }
                    }
                }
            } }
        }
    }
    Text(L("Потягніть заголовок чату вниз, щоб відкрити основні кнопки, і ще раз — щоб побачити всі."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
    SettingsGroup(null) {
        Text(L("Повернути як було"), color = c.accent, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable { Haptic.tick(hv); PanelPrefs.reset() }.padding(vertical = 14.dp))
    }
}
