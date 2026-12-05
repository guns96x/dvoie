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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo

/**
 * «Переслати в…»: вибір чату. Групи, з яких я вийшов, або де писати можуть лише адміни (а я ні), не показуємо — туди не надіслати.
 * [onPick] — chatId вибраного чату.
 */
@Composable
fun ForwardDialog(fromChatId: String, count: Int, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = LocalChat.current
    val rows by Repo.dao.chatRows().collectAsState(initial = emptyList())
    var q by remember { mutableStateOf("") }
    val list = rows.filter { r ->
        ua.dvoie.chat.data.Groups.canSendTo(r.chat) &&
            (q.isBlank() || r.chat.peerName.contains(q.trim(), true) || r.chat.peerUsername.contains(q.trim().removePrefix("@"), true))
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(if (count == 1) L("Переслати в…") else L("Переслати {0} повідомл. в…", count)) },
        text = {
            Column {
                if (rows.size > 6) BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp))
                        .background(c.list).padding(horizontal = 14.dp, vertical = 12.dp),
                    decorationBox = { inner -> if (q.isEmpty()) Text(L("Пошук"), color = c.secondary, fontSize = 16.sp); inner() }
                )
                if (list.isEmpty()) Text(L("Нічого не знайдено"), color = c.secondary)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.chat.chatId }) { r ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp))
                            .clickable { onPick(r.chat.chatId) }.background(c.list).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid.ifEmpty { r.chat.chatId }, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(r.chat.peerName + if (r.chat.chatId == fromChatId) L(" (цей чат)") else "",
                                color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
    )
}

/** Позначка «Переслано» над вмістом (автора не показуємо — його й не передаємо). [onScrim] — для стікера/кружечка без бульбашки. */
@Composable
fun ForwardedLabel(m: ua.dvoie.chat.data.Msg, color: androidx.compose.ui.graphics.Color, onScrim: Boolean = false) {
    if (!m.fwd) return
    val c = LocalChat.current
    Row(
        (if (onScrim) Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(10.dp)).background(c.scrim).padding(horizontal = 8.dp, vertical = 2.dp)
        else Modifier.padding(start = 10.dp, end = 10.dp, top = 7.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.Icon(Lu.Forward, null, tint = color, modifier = Modifier.padding(end = 4.dp).width(13.dp))
        Text(L("Переслано"), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
    }
}
