package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import ua.dvoie.chat.data.Msg
import java.io.File

private val urlRx = Regex("""(https?://[^\s]+|www\.[^\s]+)""", RegexOption.IGNORE_CASE)

/** Вміст вкладок «Спільне з …» у профілі: медіа, файли, посилання, голосові. */
data class PeerMediaData(val media: List<Msg>, val files: List<Msg>, val links: List<Pair<String, Msg>>, val voices: List<Msg>) {
    companion object {
        fun from(all: List<Msg>) = PeerMediaData(
            media = all.filter { it.type in setOf("image", "video", "round") && it.localPath != null },
            files = all.filter { it.type == "file" },
            links = all.filter { it.type == "text" && it.text != null }.flatMap { m -> urlRx.findAll(m.text!!).map { it.value.trimEnd('.', ',', ')', '!') to m }.toList() },
            voices = all.filter { it.type == "voice" },
        )
    }
}

fun LazyListScope.peerMediaTab(tab: Int, d: PeerMediaData, nav: NavController, ctx: android.content.Context, peerName: String) {
    val empty = when (tab) { 0 -> d.media.isEmpty(); 1 -> d.files.isEmpty(); 2 -> d.links.isEmpty(); else -> d.voices.isEmpty() }
    if (empty) {
        item {
            EmptyArt(when (tab) { 0 -> ua.dvoie.chat.R.drawable.empty_media; 1 -> ua.dvoie.chat.R.drawable.empty_files; 2 -> ua.dvoie.chat.R.drawable.empty_links; else -> ua.dvoie.chat.R.drawable.empty_voice },
                null, when (tab) { 0 -> L("Фото й відео з'являться тут"); 1 -> L("Тут будуть документи й файли"); 2 -> L("Тут будуть посилання з переписки"); else -> L("Тут будуть голосові") }, size = 120.dp)
        }
        return
    }
    when (tab) {
        0 -> {
            val rows = d.media.chunked(3)
            items(rows.size) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    rows[r].forEach { m ->
                        Box(Modifier.weight(1f).aspectRatio(1f).padding(vertical = 1.dp).clip(RoundedCornerShape(4.dp))
                            .background(LocalChat.current.card).clickable { if (m.type == "round") openInChat(nav, m) else openMedia(ctx, nav, m) }) {
                            AsyncImage(File(m.localPath!!), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                .then(if (m.type == "round") Modifier.clip(CircleShape) else Modifier))
                            if (m.type != "image") Row(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(6.dp))
                                .background(LocalChat.current.scrim).padding(horizontal = 4.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Lu.Video, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                Text(" " + durText(m.durationMs), color = Color.White, fontSize = 10.sp)
                            }
                        }
                    }
                    repeat(3 - rows[r].size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        1 -> items(d.files.size) { i ->
            val m = d.files[i]
            RowItem(Lu.File, m.fileName ?: L("Файл"), sizeText(m.fileSize) + " · " + dayLabel(m.ts).lowercase() + " · " + (if (m.fromMe) L("ви") else peerName)) {
                openMedia(ctx, nav, m)
            }
        }
        2 -> items(d.links.size) { i ->
            val (url, m) = d.links[i]
            RowItem(Lu.Link, url.removePrefix("https://").removePrefix("http://").removePrefix("www."),
                dayLabel(m.ts).lowercase() + " · " + (if (m.fromMe) L("ви") else peerName)) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (url.startsWith("http")) url else "https://$url")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        else -> items(d.voices.size) { i ->
            val m = d.voices[i]
            val st = ua.dvoie.chat.media.AudioPlayer.state.value
            val playing = st.id == m.id && st.playing
            RowItem(if (playing) Lu.PauseFill else Lu.PlayFill, (if (m.fromMe) L("Ви") else peerName) + " · " + durText(m.durationMs),
                dayLabel(m.ts).lowercase() + L(" о ") + timeOf(m.ts), round = true) {
                m.localPath?.let { ua.dvoie.chat.media.AudioPlayer.toggle(m.id, it, if (m.fromMe) L("Ви") else peerName, m.chatId) }
            }
        }
    }
}

/** Відкрити чат саме на цьому повідомленні: повертаємось у вже відкритий чат, а не кладемо поверх ще один. */
private fun openInChat(nav: NavController, m: Msg) {
    AiJump.pending = m.id
    val prev = nav.previousBackStackEntry
    if (prev?.destination?.route == "chat/{id}" && prev.arguments?.getString("id") == m.chatId) nav.popBackStack()
    else nav.navigate("chat/${m.chatId}")
}

@Composable
private fun RowItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, round: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(if (round) CircleShape else RoundedCornerShape(12.dp)).background(c.brand), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1)
        }
    }
}
