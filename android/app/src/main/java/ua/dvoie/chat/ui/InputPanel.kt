package ua.dvoie.chat.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.L
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Куди стане панель, коли палець відпустили: 0 — закрито, 1 — пів екрана, 2 — увесь. [up] — швидкість угору, px/с. */
internal fun panelLevel(h: Float, up: Float, from: Int, half: Float, full: Float, fling: Float): Int = when {
    up > fling -> if (h < half) 1 else 2
    up < -fling -> if (h > half) 1 else 0
    h < half * (if (from == 0) 0.22f else 0.68f) -> 0
    h < half + (full - half) * (if (from == 2) 0.75f else 0.25f) -> 1
    else -> 2
}

/**
 * Панель смайлів, GIF і стікерів під полем вводу. Її тягнуть пальцем просто з поля: угору — відкрити, ще раз — на весь
 * екран, униз — назад. Висота рахується від низу екрана разом із клавіатурою, тож одна змінює іншу без стрибка.
 */
class PanelPull(private val scope: CoroutineScope) {
    val h = Animatable(0f)
    var level by mutableIntStateOf(0); private set
    var searching by mutableStateOf(false)
    var half = 1f; var full = 2f
    val live by derivedStateOf { level > 0 || h.value > 0.5f }
    private var from = 0
    private var job: Job? = null

    private fun px(l: Int) = when (l) { 0 -> 0f; 1 -> half; else -> full }

    fun to(l: Int, up: Float = 0f) {
        if (l == 0) searching = false
        level = l; job?.cancel()
        job = scope.launch { h.animateTo(px(l), spring(if (l == 0) 1f else 0.74f, if (l == 0) 520f else 380f), up) }
    }

    /** Відкрити замість клавіатури заввишки [ime]: панель виростає з її місця. */
    fun open(ime: Int) {
        level = 1; job?.cancel()
        job = scope.launch { if (ime > h.value) h.snapTo(minOf(ime.toFloat(), full)); h.animateTo(half, spring(0.74f, 380f)) }
    }

    fun grab(ime: Int) { from = level; job?.cancel(); scope.launch { h.snapTo(max(h.value, minOf(ime.toFloat(), half))) } }
    fun drag(dy: Float) { scope.launch { h.snapTo((h.value - dy).coerceIn(0f, full)) } }
    fun drop(up: Float, fling: Float) { to(panelLevel(h.value, up, from, half, full, fling), up) }

    /** Дотик до поля вводу: чекаємо клавіатуру на своєму місці й лише тоді зникаємо. */
    fun giveToKeyboard(target: () -> Int, now: () -> Int) {
        level = 0; searching = false; job?.cancel()
        job = scope.launch {
            val t = withTimeoutOrNull(250) { snapshotFlow { target() }.first { it > 0 } } ?: 0
            if (t > 0) {
                h.animateTo(t.toFloat(), spring(1f, 900f))
                withTimeoutOrNull(500) { snapshotFlow { now() }.first { it >= t - 2 } }
                h.snapTo(0f)
            } else h.animateTo(0f, spring(1f, 520f))
        }
    }
}

@Composable
fun rememberPanelPull(key: Any, top: Int): PanelPull {
    val scope = rememberCoroutineScope()
    val d = LocalDensity.current
    val screen = LocalWindowInfo.current.containerSize.height
    val nav = WindowInsets.navigationBars.getBottom(d)
    val p = remember(key) { PanelPull(scope) }
    // на весь екран — під шапкою чату ([top], зі смугами під нею) й полем вводу: видно, що вже набрано
    val full = with(d) { (screen - top - 78.dp.toPx()).coerceAtLeast(200.dp.toPx()) }
    val half = with(d) { minOf(372.dp.toPx() + nav, full * 0.66f) }
    if (p.half != half || p.full != full) { p.half = half; p.full = full }
    LaunchedEffect(half, full) { if (p.level > 0) p.to(p.level) }
    return p
}

/** Тягнути панель. [enabled] — чи можна зараз (напр. довгий текст у полі гортається сам); [ime] — висота клавіатури. */
@Composable
fun Modifier.pullsPanel(p: PanelPull, enabled: () -> Boolean = { true }, onGrab: () -> Unit = {}): Modifier {
    val view = LocalView.current
    val ime = WindowInsets.ime
    return pointerInput(p) {
        val slop = viewConfiguration.touchSlop
        val fling = 700.dp.toPx()
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!enabled()) return@awaitEachGesture
            val v = VelocityTracker()
            var dx = 0f; var dy = 0f; var on = false
            while (true) {
                val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break
                if (!ch.pressed) { if (on) ch.consume(); break }
                val m = ch.positionChange()
                dx += m.x; dy += m.y
                // поле їде разом із панеллю, тож швидкість рахуємо зі зсувів, а не з місця дотику в полі
                v.addPosition(ch.uptimeMillis, Offset(dx, dy))
                if (!on) {
                    if (ch.uptimeMillis - d.uptimeMillis > viewConfiguration.longPressTimeoutMillis) break   // виділення тексту
                    if (abs(dx) > slop && abs(dx) > abs(dy)) break
                    if (dy > slop && p.level == 0) break
                    if (abs(dy) > slop) { on = true; p.grab(ime.getBottom(this)); onGrab() }
                    if (!on) continue
                }
                ch.consume()
                val was = panelLevel(p.h.value, 0f, p.level, p.half, p.full, fling)
                p.drag(m.y)
                if (panelLevel(p.h.value - m.y, 0f, p.level, p.half, p.full, fling) != was) Haptic.tick(view)
            }
            if (on) p.drop(-v.calculateVelocity().y, fling)
        }
    }
}

/** Поле пошуку всередині панелі каже їй, що почали шукати: панель розгортається над клавіатурою. */
val LocalPanelSearch = compositionLocalOf<((Boolean) -> Unit)?> { null }

/** Місце панелі під полем вводу; закрита — лише відступ системної смуги. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PanelHost(p: PanelPull, content: @Composable () -> Unit) {
    val ime = WindowInsets.ime; val nav = WindowInsets.navigationBars
    if (p.level > 0) BackHandler { if (p.searching) p.searching = false; p.to(p.level - 1) }
    Box(Modifier.fillMaxWidth().clipToBounds().layout { m, cs ->
        val i = ime.getBottom(this)
        val shown = max(p.h.value.roundToInt() - i, nav.getBottom(this) - i).coerceIn(0, cs.maxHeight)
        // поки панель виїжджає, вміст уже має свою висоту — сітка не перебудовується щокадру
        val inner = if (p.searching) shown else max(shown, p.half.roundToInt())
        val pl = m.measure(cs.copy(minHeight = inner, maxHeight = inner))
        layout(pl.width, shown) { pl.place(0, 0) }
    }) { if (p.live) content() }
}

/** Ручка: рівна риска, що під пальцем вигинається туди, куди тягнуть. */
@Composable
fun PullHandle(p: PanelPull, modifier: Modifier = Modifier) {
    val color = LocalChat.current.secondary.copy(alpha = 0.45f)
    Canvas(modifier.size(36.dp, 10.dp)) {
        val rest = when (p.level) { 0 -> 0f; 1 -> p.half; else -> p.full }
        val bend = ((p.h.value - rest) / 90.dp.toPx()).coerceIn(-1f, 1f) * 3.dp.toPx()
        val y = size.height / 2; val w = 4.dp.toPx(); val x = w / 2
        val line = Path().apply { moveTo(x, y + bend); lineTo(size.width / 2, y - bend); lineTo(size.width - x, y + bend) }
        drawPath(line, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Смайли · GIF · Стікери. */
@Composable
fun MediaPanel(p: PanelPull, onEmoji: (String) -> Unit, onBackspace: () -> Unit, onGif: (Klipy.Item, Boolean) -> Unit,
               onSharePack: ((java.io.File, String) -> Unit)? = null) {
    val c = LocalChat.current
    val view = LocalView.current
    val ctx = LocalContext.current
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    // Відкриваємо ту вкладку, якою користувались останньою.
    val prefs = remember { ctx.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var tab by remember { mutableIntStateOf(prefs.getInt("panelTab", 0)) }
    var find by remember { mutableStateOf(false) }      // пошук смайлів
    var q by remember { mutableStateOf("") }
    val recents = remember { EmojiRecents.load(ctx) }   // поки панель відкрита, порядок не стрибає
    val pick: (Klipy.Item, Boolean) -> Unit = { item, sticker ->
        StickerStore.addRecent(ctx, if (sticker) "stickers" else "gifs", item)
        onGif(item, sticker)
    }
    val emoji: (String) -> Unit = { e -> Haptic.tick(view); EmojiRecents.used(ctx, e); onEmoji(e) }
    // дотягнули сітку до верху й тягнуть далі — опускається вся панель
    val pullDown = remember(p) {
        object : NestedScrollConnection {
            var held = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!held || available.y >= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                p.drag(available.y); return Offset(0f, available.y)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f || p.searching) return Offset.Zero
                if (!held) { held = true; p.grab(0) }
                p.drag(available.y); return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!held) return Velocity.Zero
                held = false; p.drop(-available.y, 700f * view.resources.displayMetrics.density); return available
            }
        }
    }
    CompositionLocalProvider(LocalPanelSearch provides { on -> p.searching = on; if (on && p.level > 0) p.to(2) }) {
        Column(Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(c.card)) {
            Column(Modifier.fillMaxWidth().pullsPanel(p) { if (p.searching) fm.clearFocus() }, horizontalAlignment = Alignment.CenterHorizontally) {
                PullHandle(p, Modifier.padding(top = 5.dp))
                Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (find && tab == 0) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        Box(Modifier.weight(1f)) { SearchField(q, L("Знайти смайл"), focus) { q = it } }
                        PanelIcon(Lu.X, L("Закрити пошук")) { find = false; q = "" }
                    } else {
                        if (tab == 0) PanelIcon(Lu.Search, L("Знайти смайл")) { find = true } else Box(Modifier.size(40.dp))
                        PanelTabs(tab, Modifier.weight(1f).padding(horizontal = 8.dp)) { i ->
                            Haptic.tick(view); tab = i; prefs.edit().putInt("panelTab", i).apply()
                        }
                        if (tab == 0) PanelIcon(Lu.Delete, L("Стерти")) { onBackspace() } else Box(Modifier.size(40.dp))
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().nestedScroll(pullDown).navigationBarsPadding()) {
                when (tab) {
                    0 -> if (find && q.isNotBlank()) EmojiFound(q, Modifier.padding(horizontal = 8.dp), emoji)
                        else EmojiGrid(null, Modifier.padding(horizontal = 8.dp), recents, emoji)
                    1 -> GifTab { pick(it, false) }
                    else -> StickerTab(onSharePack) { pick(it, true) }
                }
            }
        }
    }
}

@Composable
private fun PanelIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    Box(Modifier.size(40.dp).clip(CircleShape).clickable { Haptic.tick(view); onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = c.secondary, modifier = Modifier.size(20.dp))
    }
}

/** Три вкладки з рухомою підкладкою: вона пружно переїжджає до вибраної. */
@Composable
private fun PanelTabs(tab: Int, modifier: Modifier, onTab: (Int) -> Unit) {
    val c = LocalChat.current
    val at by androidx.compose.animation.core.animateFloatAsState(tab.toFloat(), spring(0.7f, 420f), label = "tab")
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.height(36.dp).clip(shape).background(c.text.copy(alpha = 0.06f))) {
        Box(Modifier.layout { m, cs ->
            val w = cs.maxWidth / 3
            val pl = m.measure(cs.copy(minWidth = w, maxWidth = w, minHeight = cs.maxHeight))
            layout(cs.maxWidth, cs.maxHeight) { pl.place((at * w).roundToInt(), 0) }
        }.padding(3.dp).clip(RoundedCornerShape(15.dp)).background(c.accent.copy(alpha = if (c.dark) 0.30f else 0.18f)))
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center) {
            listOf(L("Смайли"), "GIF", L("Стікери")).forEachIndexed { i, t ->
                Box(Modifier.weight(1f).fillMaxSize().selectable(tab == i, remember { MutableInteractionSource() }, null, role = Role.Tab) { onTab(i) },
                    contentAlignment = Alignment.Center) {
                    Text(t, fontSize = 13.sp, maxLines = 1, textAlign = TextAlign.Center, color = if (tab == i) c.text else c.secondary,
                        fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}
