package ua.dvoie.chat.ui

import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import ua.dvoie.chat.L
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private const val LOOPS = 1000
private const val VISIBLE = 5
private const val MAX_DAYS = 730
private val ITEM = 40.dp

/** Барабан (з «Нагадайки»). [loop] — крутиться по колу: після 59 знову 00. */
@Composable
private fun Wheel(count: Int, value: Int, desc: String, modifier: Modifier, loop: Boolean = true, size: TextUnit = 23.sp,
                  label: (Int) -> String = { "%02d".format(it) }, onChange: (Int) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val total = if (loop) count * LOOPS else count
    val base = if (loop) total / 2 - (total / 2) % count else 0
    val state = rememberLazyListState(base + value.coerceIn(0, count - 1))
    val center by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - mid) }?.index ?: state.firstVisibleItemIndex
        }
    }
    val change by rememberUpdatedState(onChange)
    var auto by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { center % count }.distinctUntilChanged().drop(1).collect { if (!auto) { Haptic.tick(view); change(it) } }
    }
    // час змінили швидкою кнопкою — докручуємо найкоротшим шляхом
    LaunchedEffect(value) {
        val cur = center % count
        if (cur == value || state.isScrollInProgress) return@LaunchedEffect
        var diff = value - cur
        if (loop) { diff = (diff + count) % count; if (diff > count / 2) diff -= count }
        auto = true
        try { state.animateScrollToItem((center + diff).coerceIn(0, total - 1)) } finally { auto = false }
    }
    LazyColumn(modifier.height(ITEM * VISIBLE).semantics { contentDescription = desc }, state, flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
        horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(vertical = ITEM * (VISIBLE / 2))) {
        items(total) { i ->
            val far = abs(i - center)
            Box(Modifier.fillMaxWidth().height(ITEM), contentAlignment = Alignment.Center) {
                Text(label(i % count), fontSize = size, color = c.text, maxLines = 1, fontWeight = if (far == 0) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.alpha(when (far) { 0 -> 1f; 1 -> 0.42f; else -> 0.16f }))
            }
        }
    }
}

/** День · година · хвилина на спільній смузі вибору. */
@Composable
internal fun DateTimeWheels(at: Long, onChange: (Long) -> Unit) {
    val c = LocalChat.current
    val zone = remember { java.time.ZoneId.systemDefault() }
    val today = remember { LocalDate.now() }
    val t = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()
    val now by rememberUpdatedState(t)
    fun set(v: java.time.LocalDateTime) = onChange(v.withSecond(0).withNano(0).atZone(zone).toInstant().toEpochMilli())
    Row(Modifier.fillMaxWidth().drawBehind {
        val h = ITEM.toPx()
        drawRoundRect(c.accent.copy(alpha = if (c.dark) 0.20f else 0.13f), Offset(0f, (size.height - h) / 2), Size(size.width, h), CornerRadius(h / 2.6f))
    }, verticalAlignment = Alignment.CenterVertically) {
        Wheel(MAX_DAYS, ChronoUnit.DAYS.between(today, t.toLocalDate()).toInt().coerceIn(0, MAX_DAYS - 1), L("День"), Modifier.weight(2f), loop = false, size = 17.sp,
            label = { dayWheel(today, it) }) { set(today.plusDays(it.toLong()).atTime(now.toLocalTime())) }
        Wheel(24, t.hour, L("Година"), Modifier.weight(1f)) { set(now.withHour(it)) }
        Wheel(60, t.minute, L("Хвилина"), Modifier.weight(1f)) { set(now.withMinute(it)) }
    }
}

private fun dayWheel(today: LocalDate, i: Int): String = when (i) {
    0 -> L("Сьогодні")
    1 -> L("Завтра")
    else -> fmtDate("EE, d MMM", today.plusDays(i.toLong()).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
}
