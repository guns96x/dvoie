package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo

/**
 * «Переслати в…»: вибір чату. Групи, з яких я вийшов, або де писати можуть лише адміни (а я ні), не показуємо — туди не надіслати.
 * [onPick] — chatId вибраного чату.
 */
@Composable
fun ForwardDialog(fromChatId: String, count: Int, onDismiss: () -> Unit, onPick: (List<String>) -> Unit) =
    ChatsDialog(if (count == 1) L("Переслати в…") else L("Переслати {0} повідомл. в…", count), fromChatId, onDismiss = onDismiss, onPick = onPick)

/**
 * Вибір чатів: дотик позначає, надсилає кнопка — одному чи кільком разом. Раніше дотик до рядка надсилав одразу, і приватне фото від промаху пальцем
 * летіло не тому (24.12.2026). [head] — що саме надсилаємо; [many] = false — рівно один чат.
 */
@Composable
internal fun ChatsDialog(title: String, fromChatId: String, many: Boolean = true, head: (@Composable () -> Unit)? = null, onDismiss: () -> Unit, onPick: (List<String>) -> Unit) {
    val c = LocalChat.current; val view = androidx.compose.ui.platform.LocalView.current
    val loaded by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = null)
    val rows = remember(loaded) { loaded.orEmpty().filter { Prefs.shown(it) && ua.dvoie.chat.data.Groups.canSendTo(it.chat) } }
    var q by remember { mutableStateOf("") }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    fun toggle(id: String) { Haptic.tick(view); if (!picked.remove(id)) picked += id }
    val list = rows.filter { r -> q.isBlank() || r.chat.peerName.contains(q.trim(), true) || r.chat.peerUsername.contains(q.trim().removePrefix("@"), true) }
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card, scroll = false,
        title = { Text(title) },
        text = {
            Column {
                head?.invoke()
                if (rows.size > 6) BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(Rd.s)
                        .background(c.list).padding(horizontal = 14.dp, vertical = 12.dp),
                    decorationBox = { inner -> if (q.isEmpty()) Hint(L("Пошук"), 16f, c.secondary); inner() }
                )
                if (loaded != null && list.isEmpty()) Text(if (rows.isEmpty()) L("Спершу увійдіть і почніть чат.") else L("Нічого не знайдено"), color = c.secondary)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.chat.chatId }) { r ->
                        val id = r.chat.chatId; val on = id in picked
                        Row(Modifier.animateItem().fillMaxWidth().padding(vertical = 3.dp).clip(Rd.s)
                            .clickable { if (many) toggle(id) else onPick(listOf(id)) }.background(if (on) c.accent.copy(alpha = 0.18f) else c.list).padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid.ifEmpty { r.chat.chatId }, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(r.chat.peerName + if (id == fromChatId) L(" (цей чат)") else "",
                                color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))   // ім'я — саме те, за чим вибирають
                            if (many) Pick(on, r.chat.peerName) { toggle(id) } else Spacer(Modifier.size(width = 10.dp, height = 44.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { if (picked.isNotEmpty()) TextButton({ Haptic.confirm(view); onPick(picked.toList()) }) { Text(L("Надіслати ({0})", picked.size), fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
    )
}

/** Кружечок вибору: порожній — «сюди теж?», повний — вибрано. */
@Composable
private fun Pick(on: Boolean, name: String, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
        .toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) { onClick() }.semantics { contentDescription = L("Вибрати: {0}", name) }, contentAlignment = Alignment.Center) { PickCircle(on) }
}

/** Вибір кількох людей чи чатів — однаковий скрізь: кружечок, а у вибраному — галочка. Одне з кількох — RadioButton (крапка), «так чи ні» — Checkbox (квадрат). */
@Composable
internal fun PickCircle(on: Boolean) {
    val c = LocalChat.current
    val k by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, androidx.compose.animation.core.spring(0.55f, 520f), label = "pick")
    androidx.compose.foundation.layout.Box(Modifier.size(24.dp).border(1.6.dp, if (on) c.accent else c.secondary.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape)
        .drawBehind { if (k > 0f) drawCircle(c.accent, size.minDimension / 2 * k.coerceAtMost(1.1f)) }, contentAlignment = Alignment.Center) {
        if (on) androidx.compose.material3.Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
    }
}

/** Позначка «Переслано» над вмістом (автора не показуємо — його й не передаємо). [onScrim] — для стікера/кружечка без бульбашки. */
@Composable
fun ForwardedLabel(m: ua.dvoie.chat.data.Msg, color: androidx.compose.ui.graphics.Color, onScrim: Boolean = false) {
    if (!m.fwd) return
    val c = LocalChat.current
    Row(
        (if (onScrim) Modifier.padding(bottom = 4.dp).clip(Rd.s).background(c.scrim).padding(horizontal = 8.dp, vertical = 2.dp)
        else Modifier.padding(start = 10.dp, end = 10.dp, top = 7.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.Icon(Lu.Forward, null, tint = color, modifier = Modifier.padding(end = 4.dp).width(13.dp))
        Text(L("Переслано"), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    }
}
