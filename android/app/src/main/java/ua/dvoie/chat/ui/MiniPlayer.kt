package ua.dvoie.chat.ui

import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import ua.dvoie.chat.L

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.media.AudioPlayer

/** Міні-плеєр угорі: голосове або кружечок грає далі, навіть коли гортаєш чат чи вийшли з нього (як у Telegram). */
@Composable
fun MiniPlayer(onOpenChat: (String) -> Unit) {
    RoundStrip(onOpenChat)
    VoiceStrip(onOpenChat)
}

/** Смужка кружечка: хто, скільки лишилось, пауза, хрестик. */
@Composable
private fun RoundStrip(onOpenChat: (String) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    // що грає — тут; де саме зараз — лише в смужці прогресу й написі: інакше весь екран під нею перебудовувався 12 разів на секунду
    val st by ua.dvoie.chat.media.RoundPlayer.now.collectAsState()
    AnimatedVisibility(st.id != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp, opaque = true)) {
            Row(
                Modifier.fillMaxWidth().clickable { st.chatId?.let(onOpenChat) }.padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ Haptic.tick(view); ua.dvoie.chat.media.RoundPlayer.toggle() }) {
                    Icon(if (st.playing) Lu.PauseFill else Lu.PlayFill, if (st.playing) L("Пауза") else L("Слухати"), tint = c.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(st.title.ifBlank { L("Кружечок") }, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val pos = ua.dvoie.chat.media.RoundPlayer.state.collectAsState()
                    val said by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { L("відеоповідомлення · ") + durText(pos.value.posMs) + " / " + durText(pos.value.durMs) } }
                    Text(said, color = c.secondary, fontSize = 12.sp)
                }
                IconButton({ Haptic.tick(view); ua.dvoie.chat.media.RoundPlayer.stop() }) { Icon(Lu.X, L("Зупинити"), tint = c.secondary) }
            }
            val bar = ua.dvoie.chat.media.RoundPlayer.state.collectAsState()
            PlayLine { bar.value.progress }
        }
    }
}

/** Тонка лінія прогресу: лише малюється, без перебудови й розкладки. */
@Composable
private fun PlayLine(progress: () -> Float) {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().height(2.dp).background(c.divider).drawBehind { drawRect(c.brand, size = size.copy(width = size.width * progress().coerceIn(0f, 1f))) })
}

@Composable
private fun VoiceStrip(onOpenChat: (String) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val st by AudioPlayer.now.collectAsState()
    val speed by AudioPlayer.speed.collectAsState()
    AnimatedVisibility(st.id != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(ua.dvoie.chat.ui.Rd.m, strong = true, depth = 8.dp, opaque = true)) {
            Row(
                Modifier.fillMaxWidth().clickable { st.chatId?.let(onOpenChat) }.padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({
                    Haptic.tick(view)
                    if (st.playing) AudioPlayer.pause() else AudioPlayer.resume()
                }) {
                    Icon(if (st.playing) Lu.PauseFill else Lu.PlayFill, if (st.playing) L("Пауза") else L("Слухати"), tint = c.accent)
                }
                Nudge(st.id, Modifier.weight(1f)) {
                    Text(st.title.ifBlank { L("Голосове") }, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val pos = AudioPlayer.state.collectAsState()
                    val said by androidx.compose.runtime.remember { androidx.compose.runtime.derivedStateOf { pos.value.let { (if (it.earpiece) L("біля вуха · ") else L("голосове · ")) + durText(it.posMs) + " / " + durText(it.durMs) } } }
                    Text(said, color = c.secondary, fontSize = 12.sp)
                }
                Text(
                    if (speed == 1f) "1×" else if (speed == 1.5f) "1,5×" else "2×",
                    color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Haptic.tick(view); AudioPlayer.cycleSpeed() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                IconButton({ Haptic.tick(view); AudioPlayer.stop() }) { Icon(Lu.X, L("Закрити"), tint = c.secondary) }
            }
            val bar = AudioPlayer.state.collectAsState()
            PlayLine { bar.value.progress }
        }
    }
}

/** Напис голосового можна потягнути: ліворуч — ще раз останні 7 секунд, праворуч — уперед. Повернули палець — нічого не сталося. */
@Composable
private fun Nudge(id: String?, modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; val scope = androidx.compose.runtime.rememberCoroutineScope()
    val x = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }; val gate = with(androidx.compose.ui.platform.LocalDensity.current) { 38.dp.toPx() }
    val now by androidx.compose.runtime.rememberUpdatedState(id)
    fun skip(ms: Long, whose: String? = now) { Haptic.confirm(view); AudioPlayer.nudge(whose, ms) }
    val back = L("Назад на 7 секунд"); val fwd = L("Уперед на 7 секунд")
    Box(modifier.clipToBounds().semantics { customActions = listOf(CustomAccessibilityAction(back) { skip(-7_000); true }, CustomAccessibilityAction(fwd) { skip(7_000); true }) }
        .pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false); var first = 0f; val whose = now
                val go = awaitHorizontalTouchSlopOrCancellation(d.id) { ch, over -> ch.consume(); first = over } ?: return@awaitEachGesture
                var at = 0f; var armed = false
                try {
                    val up = ownDrag(go.id, first) { dx ->
                        at += dx; val v = sign(at) * if (abs(at) <= gate) abs(at) else gate + (abs(at) - gate) * 0.25f
                        if (armed != (abs(at) >= gate)) { armed = !armed; if (armed) Haptic.threshold(view) }
                        scope.launch { x.snapTo(v) }
                    }
                    if (up && abs(at) >= gate) skip(if (at < 0) -7_000 else 7_000, whose)
                } finally { scope.launch { x.animateTo(0f, spring(0.7f, 520f)) } }
            }
        }) {
        for (s in intArrayOf(-1, 1)) Text(if (s < 0) L("−7 с") else L("+7 с"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(if (s < 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 4.dp).clearAndSetSemantics { }.graphicsLayer { alpha = (x.value * s / gate).coerceIn(0f, 1f) })
        Column(Modifier.fillMaxWidth().graphicsLayer { translationX = x.value * 1.25f; alpha = 1f - 0.45f * (abs(x.value) / gate).coerceIn(0f, 1f) }, content = content)
    }
}
