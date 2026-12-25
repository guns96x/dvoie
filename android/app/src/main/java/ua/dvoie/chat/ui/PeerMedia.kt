package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import ua.dvoie.chat.data.Msg
import java.io.File

private val urlRx = Regex("""(https?://[^\s]+|www\.[^\s]+)""", RegexOption.IGNORE_CASE)

/** Вміст вкладок «Спільне з …» у профілі: медіа, файли, посилання, голосові. */
data class PeerMediaData(val media: List<Msg>, val files: List<Msg>, val links: List<Pair<String, Msg>>, val voices: List<Msg>) {
    companion object {
        // одноразові й ще запечатані капсули — не тут: їх відкривають лише з чату (інакше — без розмиття й без «переглянуто»)
        fun from(list: List<Msg>) = list.filter { !it.once && it.openAt <= System.currentTimeMillis() }.let { all -> PeerMediaData(
            media = all.filter { it.type in setOf("image", "video", "round") && it.localPath != null },
            files = all.filter { it.type == "file" },
            links = all.filter { it.type == "text" && it.text != null }.flatMap { m -> urlRx.findAll(m.text!!).map { it.value.trimEnd('.', ',', ')', '!') to m }.toList() },
            voices = all.filter { it.type == "voice" },
        ) }
    }
}

/** Довгий дотик — вибрати, далі дотики додають і знімають; дії — [PickBar] (перейти в чат, переслати, зберегти, поділитися). */
fun LazyListScope.peerMediaTab(tab: Int, d: PeerMediaData, nav: NavController, ctx: android.content.Context, /** Чиє це: у парі — співрозмовник, у групі — сам автор. */ who: (Msg) -> String, pick: MsgPick) {
    val empty = when (tab) { 0 -> d.media.isEmpty(); 1 -> d.files.isEmpty(); 2 -> d.links.isEmpty(); else -> d.voices.isEmpty() }
    if (empty) {
        item {
            Text(when (tab) { 0 -> L("Фото й відео з'являться тут"); 1 -> L("Тут будуть документи й файли"); 2 -> L("Тут будуть посилання з листування"); else -> L("Тут будуть голосові") },
                color = LocalChat.current.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
        }
        return
    }
    when (tab) {
        0 -> {
            val rows = d.media.chunked(3)
            items(rows.size) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    rows[r].forEach { m ->
                        Box(Modifier.weight(1f).aspectRatio(1f).testTag("media").padding(vertical = 1.dp).clip(RoundedCornerShape(4.dp))
                            .background(LocalChat.current.card).pickable(pick, m) { if (m.type == "round") openInChat(nav, m) else openMedia(ctx, nav, m) }) {
                            AsyncImage(File(m.localPath!!), (if (m.fromMe) L("Ви") else who(m)) + ": " + ua.dvoie.chat.push.Notifier.preview(m) + ", " + dayLower(dayLabel(m.ts)), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                .then(if (m.type == "round") Modifier.clip(CircleShape) else Modifier))
                            if (m.type != "image") Row(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(6.dp))
                                .background(LocalChat.current.scrim).padding(horizontal = 4.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Lu.Video, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                Text(" " + durText(m.durationMs), color = Color.White, fontSize = 10.sp)
                            }
                            if (pick.on) PickMark(pick.has(m), Modifier.align(Alignment.TopEnd).padding(6.dp))
                        }
                    }
                    repeat(3 - rows[r].size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        1 -> items(d.files.size) { i ->
            val m = d.files[i]
            RowItem(Lu.File, m.fileName ?: L("Файл"), sizeText(m.fileSize) + " · " + dayLower(dayLabel(m.ts)) + " · " + (if (m.fromMe) L("ви") else who(m)), pick = pick, m = m) {
                openMedia(ctx, nav, m)
            }
        }
        2 -> items(d.links.size) { i ->
            val (url, m) = d.links[i]
            RowItem(Lu.Link, url.removePrefix("https://").removePrefix("http://").removePrefix("www."),   // guard:http лише прибираємо початок адреси з напису
                dayLower(dayLabel(m.ts)) + " · " + (if (m.fromMe) L("ви") else who(m)), pick = pick, m = m) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (url.startsWith("http")) url else "https://$url")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        else -> items(d.voices.size) { i ->
            val m = d.voices[i]
            val now by ua.dvoie.chat.media.AudioPlayer.now.collectAsState()
            val playing = now.id == m.id && now.playing
            RowItem(if (playing) Lu.PauseFill else Lu.PlayFill, (if (m.fromMe) L("Ви") else who(m)) + " · " + durText(m.durationMs),
                dayLower(dayLabel(m.ts)) + L(" о ") + timeOf(m.ts), round = true, pick = pick, m = m) {
                if (!m.fromMe) ua.dvoie.chat.data.Repo.markPlayed(m.id)
                m.localPath?.let { ua.dvoie.chat.media.AudioPlayer.toggle(m.id, it, if (m.fromMe) L("Ви") else who(m), m.chatId) }
            }
        }
    }
}

/** Звичайний дотик відкриває, довгий — вибирає; коли щось уже вибрано, кожен дотик додає чи знімає. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.pickable(pick: MsgPick, m: Msg, open: () -> Unit) = composed {
    val v = androidx.compose.ui.platform.LocalView.current
    combinedClickable(onLongClickLabel = L("Вибрати"), onLongClick = { Haptic.long(v); pick.toggle(m) }) { if (pick.on) { Haptic.tick(v); pick.toggle(m) } else open() }
}

@Composable
private fun RowItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, round: Boolean = false, pick: MsgPick, m: Msg, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().then(if (pick.has(m)) Modifier.background(c.accent.copy(alpha = 0.14f)) else Modifier).pickable(pick, m, onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(if (round) CircleShape else Rd.s).background(c.brand), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1)
        }
        if (pick.on) PickMark(pick.has(m))
    }
}
