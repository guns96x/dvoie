package ua.dvoie.chat.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val st by ua.dvoie.chat.media.RoundPlayer.state.collectAsState()
    AnimatedVisibility(st.id != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp, opaque = true)) {
            Row(
                Modifier.fillMaxWidth().clickable { st.chatId?.let(onOpenChat) }.padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ Haptic.tick(view); ua.dvoie.chat.media.RoundPlayer.toggle() }) {
                    Icon(if (st.playing) Lu.PauseFill else Lu.PlayFill, null, tint = c.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(st.title.ifBlank { L("Кружечок") }, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(L("відеоповідомлення · ") + durText(st.posMs) + " / " + durText(st.durMs), color = c.secondary, fontSize = 12.sp)
                }
                IconButton({ Haptic.tick(view); ua.dvoie.chat.media.RoundPlayer.stop() }) { Icon(Lu.X, L("Зупинити"), tint = c.secondary) }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(c.divider)) {
                Box(Modifier.fillMaxWidth(st.progress.coerceIn(0f, 1f)).height(2.dp).background(c.brand))
            }
        }
    }
}

@Composable
private fun VoiceStrip(onOpenChat: (String) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val st by AudioPlayer.state.collectAsState()
    val speed by AudioPlayer.speed.collectAsState()
    AnimatedVisibility(st.id != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(18.dp), strong = true, depth = 8.dp, opaque = true)) {
            Row(
                Modifier.fillMaxWidth().clickable { st.chatId?.let(onOpenChat) }.padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({
                    Haptic.tick(view)
                    if (st.playing) AudioPlayer.pause() else AudioPlayer.resume()
                }) {
                    Icon(if (st.playing) Lu.PauseFill else Lu.PlayFill, null, tint = c.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(st.title.ifBlank { L("Голосове") }, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (st.earpiece) L("біля вуха · ") else L("голосове · ")) + durText(st.posMs) + " / " + durText(st.durMs),
                        color = c.secondary, fontSize = 12.sp
                    )
                }
                Text(
                    if (speed == 1f) "1×" else if (speed == 1.5f) "1,5×" else "2×",
                    color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Haptic.tick(view); AudioPlayer.cycleSpeed() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                IconButton({ Haptic.tick(view); AudioPlayer.stop() }) { Icon(Lu.X, L("Закрити"), tint = c.secondary) }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(c.divider)) {
                Box(Modifier.fillMaxWidth(st.progress.coerceIn(0f, 1f)).height(2.dp).background(c.brand))
            }
        }
    }
}
