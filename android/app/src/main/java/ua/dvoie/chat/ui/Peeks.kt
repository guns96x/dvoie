package ua.dvoie.chat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo

// «Притримай і дізнайся» — ідеї Astra, вибрані власником 23.12: хто за що (реакції), скільки минуло (дата), приміряти аватарку.
// Усе видно, лише поки тримають палець; у спокої не малюється й не рахується нічого.

/** Палець на реакції: яка саме. [at] — межі кожної в рядку. */
class WhoHold { var emoji by mutableStateOf<String?>(null); val at = HashMap<String, Rect>()
    fun under(x: Float) = at.entries.minByOrNull { (_, r) -> if (x in r.left..r.right) 0f else minOf(kotlin.math.abs(x - r.left), kotlin.math.abs(x - r.right)) }?.key }

/** Притримали рядок реакцій — список людей; ведуть пальцем до сусідньої — список міняється. Звичайний дотик лишається реакцією. */
fun Modifier.whoHold(w: WhoHold, on: Boolean, view: android.view.View): Modifier = if (!on) this else pointerInput(w) {
    awaitEachGesture {
        val d = awaitFirstDown(pass = PointerEventPass.Initial)
        val early = withTimeoutOrNull(280) { while (true) { val p = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break; if (!p.pressed || (p.position - d.position).getDistance() > viewConfiguration.touchSlop) break } }
        if (early != null) return@awaitEachGesture
        w.emoji = w.under(d.position.x); Haptic.threshold(view)
        try { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() }; val p = e.changes.firstOrNull { it.id == d.id } ?: break; if (!p.pressed) break
            val n = w.under(p.position.x); if (n != w.emoji) { w.emoji = n; Haptic.tick(view) } } } finally { w.emoji = null }
    }
}

/** Хто поставив [emoji]. Імена — лише в реакцій, поставлених із 2.23.2 (рішення власника): раніше авторів не було видно. */
@Composable
fun WhoReacted(m: Msg, emoji: String, people: List<Groups.Member>) {
    if (AppLock.covered) return
    val c = LocalChat.current; val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    val (known, more) = remember(m.rx, m.reactionMine, emoji) { whoReacted(m, emoji) }
    Popup(remember(gap) { object : PopupPositionProvider {
        override fun calculatePosition(a: IntRect, w: IntSize, d: LayoutDirection, p: IntSize) = IntOffset((a.left + a.width / 2 - p.width / 2).coerceIn(gap, maxOf(gap, w.width - p.width - gap)), (a.top - p.height - gap).coerceAtLeast(gap))
    } }, properties = PopupProperties(focusable = false)) {
        Column(Modifier.widthIn(min = 120.dp, max = 260.dp).glass(Rd.m, strong = true, depth = 14.dp, opaque = true).padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(emoji, fontSize = 24.sp)
            known.take(8).forEach { u -> val who = people.firstOrNull { it.uid == u }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (u == Repo.uid) Avatar(L("Ви"), Repo.me.value?.photo, u, 26.dp) else Avatar(memberName(who), who?.photo, u, 26.dp)
                    Spacer(Modifier.width(8.dp)); Text(if (u == Repo.uid) L("Ви") else memberName(who), color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } }
            val rest = more + (known.size - 8).coerceAtLeast(0)
            if (rest > 0) Text(if (known.isEmpty()) L("Без імені: {0}", rest) else L("Ще: {0}", rest), color = c.secondary, fontSize = 13.sp)
        }
    }
}
/** Кого можна назвати і скільки ще без імені. */
internal fun whoReacted(m: Msg, emoji: String, me: String? = Repo.uid): Pair<List<String>, Int> {
    val named = Groups.named(m.rx); val all = Groups.reactions(m.rx).filterValues { it == emoji }.keys
    return (listOfNotNull(me.takeIf { m.reactionMine == emoji }) + all.filter { it in named }) to all.count { it !in named }
}

/** «8 год 24 хв», «3 дні 2 год». */
internal fun pauseText(ms: Long): String {
    val min = (ms / 60_000).coerceAtLeast(0); val h = min / 60; val d = h / 24
    return when { d > 0 -> if (h % 24 == 0L || d >= 7) L("днів: {0}", d) else L("днів: {0}", d) + " " + L("{0} год", h % 24); h > 0 -> if (min % 60 == 0L) L("{0} год", h) else L("{0} год", h) + " " + L("{0} хв", min % 60); else -> L("{0} хв", min) }
}

/** Дата між повідомленнями. Притримали — скільки минуло між останнім повідомленням попереднього дня й першим цього. */
@Composable
fun DateChip(text: String, was: Long = 0L, now: Long = 0L) {
    val c = LocalChat.current; val view = LocalView.current; val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }; val k = animateFloatAsState(if (open) 1f else 0f, tween(if (open) 180 else 130), label = "gap")
    val say by rememberUpdatedState(if (was in 1 until now) timeOf(was) + " → " + timeOf(now) + " · " + pauseText(now - was) else null)
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).pointerInput(Unit) {
        detectTapGestures(onPress = { if (say == null) return@detectTapGestures
            val j = scope.launch { delay(180); open = true; Haptic.tick(view) }
            try { tryAwaitRelease() } finally { j.cancel(); open = false } })
    }, verticalAlignment = Alignment.CenterVertically) {
        val line = c.secondary.copy(alpha = if (LocalOnPhoto.current) 0f else 0.35f)
        Box(Modifier.weight(1f).height(1.dp).graphicsLayer { scaleX = 1f - .3f * k.value; transformOrigin = TransformOrigin(0f, .5f) }.background(Brush.horizontalGradient(listOf(Color.Transparent, line))))
        Text(if (open) say ?: text else text, color = if (open) c.accent else if (LocalOnPhoto.current) c.text else c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.plate().padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).graphicsLayer { scaleX = 1f - .3f * k.value; transformOrigin = TransformOrigin(1f, .5f) }.background(Brush.horizontalGradient(listOf(line, Color.Transparent))))
    }
}

/** Приміряти аватарку: на фото профілю — круглий кадр і дві копії того розміру, у якому тебе бачать у списку чатів і в шапці розмови. */
@Composable
fun BoxScope.TryAvatar(on: Boolean, name: String, photo: String?, seed: String) {
    val k by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 160 else 120), label = "try")
    if (k <= 0.01f) return
    Canvas(Modifier.matchParentSize().graphicsLayer { alpha = k; compositingStrategy = CompositingStrategy.Offscreen }) {
        val r = size.minDimension / 2 - 2.dp.toPx()
        drawRect(Color(0xCC000000)); drawCircle(Color.Black, r, blendMode = BlendMode.Clear); drawCircle(Color.White.copy(alpha = .8f), r, style = Stroke(1.5.dp.toPx()))
    }
    Row(Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = k; translationY = (1f - k) * 14.dp.toPx() }.padding(bottom = 14.dp).glass(Rd.m, strong = true, depth = 12.dp, opaque = true).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
        val c = LocalChat.current
        for ((s, t) in listOf(52 to L("у списку чатів"), 27 to L("у шапці розмови"))) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { Avatar(name, photo, seed, s.dp); Text(t, color = c.secondary, fontSize = 12.sp) }
    }
}

/** Звели два пальці на полі — чернетка складається в рядок (і видно, на що відповідаєш); розвели — розгортається. Один палець — як завжди. */
fun Modifier.pinches(can: () -> Boolean, onFold: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var from = 0f; var done = false
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial); val two = e.changes.filter { it.pressed }
            if (two.isEmpty()) break
            if (two.size < 2) { if (done) e.changes.forEach { it.consume() }; continue }
            if (!can()) continue
            val gap = (two[0].position - two[1].position).getDistance(); if (from == 0f) from = gap
            e.changes.forEach { if (it.positionChange().getDistance() > 0f) it.consume() }
            if (!done && kotlin.math.abs(gap - from) >= 36.dp.toPx()) { done = true; onFold(gap < from) }
        }
    }
}
