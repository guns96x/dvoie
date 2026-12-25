package ua.dvoie.chat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ua.dvoie.chat.L
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Finder
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.MsgDao

/** Що знайшлось у повідомленнях; null — ще не шукали. Чекаємо, доки пальці спиняться: кожна літера — це читання історії. */
@Composable
internal fun rememberFound(dao: MsgDao, term: String): Finder.Found? {
    val found by produceState<Finder.Found?>(null, dao, term) {
        value = null
        if (term.length < 2) return@produceState
        delay(220); val from = System.currentTimeMillis()
        Finder.search(dao, term).collect { f -> value = f; if (f.done) { Metrics.count("search_all"); Metrics.time("search_all", System.currentTimeMillis() - from) } }
    }
    return found
}

/** Розділ «Повідомлення» під знайденими чатами. */
internal fun LazyListScope.foundMessages(found: Finder.Found?, chats: Map<String, ChatRow>, term: String, open: (Finder.Hit) -> Unit) {
    if (term.length < 2) return
    val hits = found?.hits.orEmpty().filter { it.chatId in chats }
    if (found == null || hits.isNotEmpty() || !found.done) item(key = "msgs") {
        val c = LocalChat.current
        Row(Modifier.animateItem().fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Повідомлення"), color = c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (found == null || !found.done) CircularProgressIndicator(Modifier.size(16.dp), color = c.accent, strokeWidth = 2.dp)
            else if (hits.size >= Finder.MAX) Text(L("Найновіші {0}", hits.size), color = c.secondary, fontSize = 13.sp)
        }
    }
    items(hits, key = { "m" + it.id }) { h -> chats[h.chatId]?.let { r -> HitRow(h, r, Modifier.animateItem()) { open(h) } } }
}

@Composable
private fun HitRow(h: Finder.Hit, r: ChatRow, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(modifier.fillMaxWidth().clip(Rd.m).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid.ifEmpty { r.chat.chatId }, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.chat.peerName, color = c.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(listTime(h.ts), color = c.secondary, fontSize = 12.5.sp, modifier = Modifier.padding(start = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (h.type) { "voice" -> Lu.Mic; "round" -> Lu.Video; "file" -> Lu.Paperclip; "image", "video" -> Lu.Image; else -> null }
                    ?.let { Icon(it, null, tint = c.secondary, modifier = Modifier.padding(end = 5.dp).size(14.dp)) }
                val line = remember(h, c.accent) { buildAnnotatedString {
                    if (h.fromMe) append(L("Ви: "))
                    append(h.line.substring(0, h.at.first))
                    withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.SemiBold)) { append(h.line.substring(h.at.first, h.at.last + 1)) }
                    append(h.line.substring(h.at.last + 1))
                } }
                Text(line, color = c.secondary, fontSize = 14.5.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
