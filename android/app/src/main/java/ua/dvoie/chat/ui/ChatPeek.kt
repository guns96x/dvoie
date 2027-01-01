package ua.dvoie.chat.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.File

/** Коротко, що це за повідомлення: у списку чатів, у «підгляданні». null — звичайний текст. */
internal fun typeLabel(type: String?, text: String?, fromMe: Boolean, file: String?): String? = when (type) {
    "once" -> L("🔥 Одноразове повідомлення")
    // з підписом — його й видно в списку чатів: «Фото» нічого не каже про те, що на ньому
    "image" -> if (text.isNullOrEmpty()) L("Фото") else "📷 " + RichText.plain(text)
    "video" -> if (text.isNullOrEmpty()) L("Відео") else "🎬 " + RichText.plain(text)
    "voice" -> L("Голосове")
    "round" -> L("Відеоповідомлення")
    "gif" -> "GIF"
    "sticker" -> L("Стікер")
    "location" -> L("Геопозиція")
    "live" -> L("Геопозиція наживо")
    "call" -> if (text?.endsWith("|1") == true) L("Дзвінок") else if (fromMe) L("Скасований дзвінок") else L("Пропущений дзвінок")
    "file" -> L("Файл · {0}", file ?: "")
    else -> null
}

/**
 * Довгий дотик по чату в списку (власник, 21.12): останні повідомлення — підглянути, не позначаючи прочитаними, — і меню чату під ними.
 * Вміст одноразових і запечатаних капсул не показуємо; у чаті із забороною скріншотів вікно теж захищене.
 */
@Composable
fun ChatPeek(row: ChatRow, nav: NavController, onDismiss: () -> Unit, onMute: () -> Unit, onClear: () -> Unit, onRemove: () -> Unit = {}) {
    val c = LocalChat.current
    val ch = row.chat; val id = ch.chatId
    val ctx = LocalContext.current
    val v = LocalView.current
    val last by produceState<List<Msg>?>(null, id) { value = Repo.dao.lastIn(id, 14).filter { it.type != "sys" } }
    val pop = remember { Animatable(0.92f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(0.72f, 420f)) }
    fun open(route: String) { onDismiss(); nav.navigate(route) }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, securePolicy = if (ChatSafety.isSecure(id)) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)) {
        HideWhenLocked()
        Column(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = L("Закрити")) { onDismiss() }
                .systemBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = ((pop.value - 0.9f) * 12f).coerceIn(0f, 1f) },
            verticalArrangement = Arrangement.Center
        ) {
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().background(c.card, Rd.l).glass(Rd.l, strong = true, depth = 24.dp, opaque = true).clip(Rd.l)
                .clickable(onClickLabel = L("Відкрити чат")) { Repo.chatSeen[id] = ch; open("chat/$id") }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(ch.peerName, ch.peerPhoto, if (ch.isGroup) id else ch.peerUid, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ch.peerName, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (row.unread > 0) L("Перегляд без позначки «прочитано»") else if (ch.isGroup) L("учасників: {0}", Groups.members(ch).size) else "@${ch.peerUsername}",
                            color = c.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val list = last
                if (list != null && list.isEmpty()) Text(L("Немає повідомлень"), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(start = 16.dp, bottom = 18.dp))
                else LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp).fillMaxWidth().background(c.list.copy(alpha = 0.5f)).padding(horizontal = 10.dp),
                    reverseLayout = true, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
                    item { Spacer(Modifier.height(8.dp)) }
                    items(list.orEmpty(), key = { it.id }) { PeekBubble(it, ch) }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            val pinned = id in Prefs.chatPins; val muted = Prefs.isMuted(id)
            Column(Modifier.widthIn(min = 250.dp).background(c.card, Rd.l).glass(Rd.l, strong = true, depth = 24.dp, opaque = true).clip(Rd.l).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                if (row.unread > 0) MenuRow(Lu.CheckCheck, L("Позначити прочитаним")) { Haptic.tick(v); Repo.markRead(id); onDismiss() }
                MenuRow(if (pinned) Lu.PinOff else Lu.Pin, if (pinned) L("Відкріпити чат") else L("Закріпити чат")) { Haptic.confirm(v); Prefs.setChatPin(id, !pinned); onDismiss() }
                MenuRow(if (muted) Lu.Bell else Lu.BellOff, if (muted) L("Увімкнути сповіщення") else L("Вимкнути сповіщення")) {
                    Haptic.tick(v); if (muted) { Prefs.setMute(id, 0); onDismiss() } else onMute()
                }
                MenuRow(if (ch.isGroup) Lu.Users else Lu.User, if (ch.isGroup) L("Про групу") else L("Профіль і медіа")) { open(if (ch.isGroup) "group/$id" else "peer/$id") }
                MenuRow(Lu.HousePlus, L("Додати на робочий стіл")) { onDismiss(); Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) { Shortcuts.pin(ctx, id) } }
                MenuRow(Lu.TrashTwo, L("Очистити історію"), MaterialTheme.colorScheme.error) { Haptic.tick(v); onClear() }
                if (!ch.isGroup) MenuRow(Lu.X, L("Видалити чат"), MaterialTheme.colorScheme.error) { Haptic.tick(v); onRemove() }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, tint: Color = LocalChat.current.text, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.widthIn(min = 250.dp).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == c.text) c.accent else tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, color = tint, fontSize = 15.5.sp, maxLines = 1)
    }
}

/** Спрощена бульбашка: без жестів, без завантажень і без позначки «прочитано». */
@Composable
private fun PeekBubble(m: Msg, ch: Chat) {
    val c = LocalChat.current
    val sealed = m.openAt > System.currentTimeMillis()
    val out = m.fromMe
    val fg = if (out) c.textOut else c.text
    val author = if (ch.isGroup && !out) remember(m.sender, ch.members) { memberName(Groups.members(ch).firstOrNull { it.uid == m.sender }) } else null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (out) Alignment.End else Alignment.Start) {
        Column(Modifier.widthIn(max = 250.dp).clip(RoundedCornerShape(15.dp)).then(if (out) Modifier.background(c.outBrush) else Modifier.background(c.bubbleIn)).padding(3.dp)) {
            if (author != null) Text(author, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 8.dp, top = 3.dp, end = 8.dp))
            val pic = !m.once && !sealed && m.type in setOf("image", "video", "round")
            if (pic) {
                val shape = if (m.type == "round") CircleShape else RoundedCornerShape(12.dp)
                val th = remember(m.thumb) { m.thumb?.let { runCatching { Crypto.b64d(it).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.asImageBitmap() }.getOrNull() } }
                Box(Modifier.size(if (m.type == "round") 96.dp else 150.dp, 96.dp).clip(shape).background(c.list), contentAlignment = Alignment.Center) {
                    if (th != null) androidx.compose.foundation.Image(th, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (m.localPath != null && m.dl == 0) AsyncImage(File(m.localPath), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (m.type != "image") Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
            val label = if (sealed) L("📦 Капсула часу") else typeLabel(if (m.once) "once" else m.type, m.text, out, m.fileName)
            val body = when {
                pic -> m.text?.let { RichText.plain(it) }.orEmpty()
                m.type == "voice" && label != null -> "$label · ${durText(m.durationMs)}"
                else -> label ?: m.text?.let { RichText.plain(it) }.orEmpty()
            }
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
                if (body.isNotEmpty()) Text(body, color = fg, fontSize = 14.5.sp, lineHeight = 19.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(timeOf(m.ts), color = fg.copy(alpha = 0.65f), fontSize = 11.sp, modifier = Modifier.padding(start = if (body.isEmpty()) 0.dp else 8.dp))
            }
        }
    }
}

/** «Вимкнути сповіщення» чату: зовсім чи лише звук — і на скільки. */
@Composable
fun MuteDialog(chatId: String, onDone: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current; val v = LocalView.current
    var off by remember { mutableStateOf(true) }
    GlassDialog(
        onDismissRequest = onDone, containerColor = c.card,
        title = { Text(L("Вимкнути сповіщення")) },
        text = {
            Column {
                listOf(Triple(true, L("Не показувати зовсім"), L("Доходять лише дзвінки й «Потрібна допомога»")), Triple(false, L("Лише без звуку"), L("Сповіщення видно в шторці"))).forEach { (o, name, about) ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).selectable(off == o, role = androidx.compose.ui.semantics.Role.RadioButton) { Haptic.tick(v); off = o }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(off == o, null, Modifier.padding(horizontal = 4.dp)); Spacer(Modifier.width(10.dp))
                        Column { Text(name, color = c.text, fontSize = 16.sp); Text(about, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp) }
                    }
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp), color = c.secondary.copy(alpha = 0.25f))
                listOf(L("На 1 годину") to 3_600_000L, L("На 8 годин") to 8 * 3_600_000L, L("На 2 дні") to 2 * 86_400_000L, L("Назавжди") to -1L).forEach { (l, d) ->
                    Text(l, color = c.text, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clip(Rd.s).clickable {
                        Prefs.setMute(chatId, if (d < 0) Long.MAX_VALUE else System.currentTimeMillis() + d, off); onDone()
                        Toast.makeText(ctx, (if (off) L("Сповіщення вимкнено ") else L("Без звуку") + " ") + l.lowercase(), Toast.LENGTH_SHORT).show()
                    }.padding(vertical = 12.dp, horizontal = 4.dp))
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDone) { Text(L("Скасувати")) } }
    )
}

/** «Очистити історію?» — у себе чи в обох. */
@Composable
fun ClearDialog(chatId: String, peerName: String?, remove: Boolean = false, onDone: () -> Unit) {
    val c = LocalChat.current
    var both by remember { mutableStateOf(false) }
    GlassDialog(
        onDismissRequest = onDone, containerColor = c.card,
        title = { Text(if (remove) L("Видалити чат?") else L("Очистити історію?")) },
        text = {
            Column {
                Text(L("Усі повідомлення й медіа цього чату буде видалено з телефона.") + if (remove) " " + L("Чат зникне зі списку, а щойно вам напишуть — з'явиться знову.") else "", color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it }); Text(L("Стерти й у співрозмовника"))
                }
            }
        },
        confirmButton = { TextButton({ Repo.clearHistory(chatId, both) { if (remove) { Repo.saveDraft(chatId, ""); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Prefs.setChatPin(chatId, false); Prefs.setGone(chatId, true) } } }; onDone() }) { Text(if (remove) L("Видалити") else L("Очистити"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDone) { Text(L("Скасувати")) } }
    )
}
