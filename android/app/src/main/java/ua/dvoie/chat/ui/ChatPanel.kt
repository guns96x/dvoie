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
import androidx.compose.ui.graphics.Color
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
import ua.dvoie.chat.L
import kotlin.math.roundToInt

/** Що вміє панель чату. Порядок тут — порядок за замовчуванням; перші [PanelPrefs.QUICK] — одразу, решта — другим свайпом. */
enum class PanelFn(val icon: ImageVector) {
    CALL(Lu.Phone), VIDEO(Lu.Video), SEARCH(Lu.Search), MUTE(Lu.Bell), NOTES(Lu.NotebookPen),
    RADIO(Lu.Radio), UNHEARD(Lu.Headphones), INFO(Lu.Lock), WISHES(Lu.Gift), DATE(Lu.CalendarSearch), TTL(Lu.Timer), SECURE(Lu.EyeOff),
    SOUNDS(Lu.BellRing), MUSIC(Lu.MusicTwo), HOME(Lu.HousePlus), CLEAR(Lu.TrashTwo);

    val title get() = when (this) {
        CALL -> L("Дзвінок"); VIDEO -> L("Відеодзвінок"); SEARCH -> L("Пошук у чаті"); MUTE -> L("Сповіщення чату")
        NOTES -> L("Спільні нотатки"); INFO -> L("Шифрування і код безпеки"); WISHES -> L("Список бажань"); DATE -> L("Перейти до дати")
        TTL -> L("Автовидалення"); SECURE -> L("Заборонити скріншоти"); SOUNDS -> L("Звуки чату"); MUSIC -> L("Попросити ділитися музикою")
        HOME -> L("Додати на робочий стіл"); CLEAR -> L("Очистити історію"); RADIO -> L("Рація: тримай і говори")
        UNHEARD -> L("Непрослухані й непереглянуті")
    }
    /** Короткий підпис під кнопкою — в один рядок. */
    val short get() = when (this) {
        CALL -> L("Дзвінок"); VIDEO -> L("Відео"); SEARCH -> L("Пошук"); MUTE -> L("Тихо"); NOTES -> L("Нотатки"); INFO -> L("Безпека")
        WISHES -> L("Бажання"); DATE -> L("Дата"); TTL -> L("Зникання"); SECURE -> L("Скріншоти"); SOUNDS -> L("Звуки"); MUSIC -> L("Музика")
        HOME -> L("Ярлик"); CLEAR -> L("Очистити"); RADIO -> L("Рація"); UNHEARD -> L("Не слухали")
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
 * [level] — 0 закрито, 1, 2.
 */
fun Modifier.panelDrag(level: () -> Int, set: (Int) -> Unit): Modifier = pointerInput(Unit) {
    var acc = 0f; var stepped = false
    detectVerticalDragGestures(onDragStart = { acc = 0f; stepped = false }) { ch, dy ->
        ch.consume(); acc += dy
        val l = level()
        // другий крок тим самим рухом — лише якщо справді тягнуть далі
        val need = if (stepped) 110.dp.toPx() else 18.dp.toPx()
        if (acc > need && l < 2) { set(l + 1); acc = 0f; stepped = true }
        else if (acc < -need && l > 0) { set(l - 1); acc = 0f; stepped = true }
    }
}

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
    if (more.isNotEmpty()) Box(
        Modifier.fillMaxWidth().height(30.dp).clickable(remember { MutableInteractionSource() }, null) { onDeep(!deep) }
            .semantics { contentDescription = if (deep) L("Менше функцій") else L("Усі функції чату") },
        contentAlignment = Alignment.BottomCenter
    ) { Box(Modifier.padding(bottom = 6.dp).size(width = 38.dp, height = 4.dp).clip(CircleShape).background(c.secondary.copy(alpha = 0.5f))) }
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
            Text(b.short, fontSize = 11.sp, color = if (danger) MaterialTheme.colorScheme.error else c.text.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center)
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
                                onDragStart = { held = r; dy = 0f; Haptic.confirm(hv) }, onDragEnd = { drop() }, onDragCancel = { drop() },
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
    Text(L("Потягніть заголовок чату вниз, щоб відкрити основні кнопки, і ще раз — щоб побачити всі."), color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
    SettingsGroup(null) {
        Text(L("Повернути як було"), color = c.accent, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable { Haptic.tick(hv); PanelPrefs.reset() }.padding(vertical = 14.dp))
    }
}
