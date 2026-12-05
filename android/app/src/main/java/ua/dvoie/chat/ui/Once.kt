package ua.dvoie.chat.ui

import android.content.Intent
import android.media.MediaPlayer
import android.view.WindowManager
import android.widget.Toast
import android.widget.VideoView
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.File

/**
 * Одноразові повідомлення: у чаті — лише «обкладинка» (що це й чи переглянуто), вміст — у вікні на весь екран
 * без скріншотів. Співрозмовник закрив вікно — вміст стирається в нього й у мене (Repo.closedOnce / «oview»).
 */
object Once {
    fun kind(m: Msg): String = when (m.type) {
        "image" -> L("Фото")
        "video" -> L("Відео")
        "voice" -> L("Голосове")
        "round" -> L("Відеоповідомлення")
        "file" -> L("Файл")
        "gif" -> "GIF"
        "sticker" -> L("Стікер")
        "location" -> L("Геопозиція")
        else -> L("Текст")
    }

    /** Чи можна відкрити зараз; null — можна, інакше — що сказати. */
    fun blocked(m: Msg): String? = when {
        m.played -> if (m.fromMe) L("Переглянуто — вміст стерто в обох") else L("Уже переглянуто")
        !m.fromMe && m.dl != 0 && m.type !in setOf("gif", "sticker") -> L("Ще завантажується…")
        else -> null
    }
}

/** Бульбашка одноразового: значок, що це, і стан. */
@Composable
fun OnceContent(m: Msg, out: Boolean, accent: Color, text: Color, meta: Color) {
    val status = when {
        m.played && m.fromMe -> L("Переглянуто")
        m.played -> L("Переглянуто · стерто")
        m.fromMe -> L("Одноразове · ще не відкрито")
        m.dl != 0 && m.type !in setOf("gif", "sticker") -> L("Завантажується…")
        else -> L("Торкніться, щоб відкрити")
    }
    Row(
        Modifier.widthIn(min = 210.dp).padding(start = 10.dp, end = 9.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = if (m.played) 0.08f else 0.18f)),
            contentAlignment = Alignment.Center
        ) { Icon(if (m.played) Lu.EyeOff else Lu.Flame, null, tint = accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(L("Одноразове: {0}", Once.kind(m).lowercase()), color = text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(status, color = meta, fontSize = 12.sp, maxLines = 1)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.align(Alignment.Bottom)) { MetaRow(m, meta) }
    }
}

/**
 * Вікно перегляду на весь екран, скріншоти й запис екрана заборонені (FLAG_SECURE саме на вікні діалогу).
 * Закриття вхідного = переглянуто: стирається в обох.
 */
@Composable
fun OnceViewer(m: Msg, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val close = {
        if (!m.fromMe) Repo.closedOnce(m.id)
        onClose()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn)) {
        // + на саме вікно (LocalView діалогу — і є DialogWindowProvider; .parent тут давав null — 05.12 знімок не блокувався)
        val v = LocalView.current
        val window = ((v as? DialogWindowProvider) ?: (v.parent as? DialogWindowProvider))?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { }
        }
        // вікно зникло не кнопкою (застосунок закрили, екран перебудувався) — це теж «переглянуто»
        DisposableEffect(m.id) { onDispose { if (!m.fromMe) Repo.closedOnce(m.id) } }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 56.dp), contentAlignment = Alignment.Center) {
                when (m.type) {
                    "image" -> m.localPath?.let { p ->
                        coil.compose.AsyncImage(File(p), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                    "gif" -> coil.compose.AsyncImage(m.localPath?.let { File(it) } ?: m.remotePath, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    "sticker" -> StickerImage(m.remotePath, Modifier.size(260.dp))
                    "video", "round" -> m.localPath?.let { OnceVideo(it, round = m.type == "round") }
                    "voice" -> m.localPath?.let { OnceVoice(it, m.durationMs) }
                    "file" -> OnceFile(m)
                    "location" -> Box(Modifier.fillMaxWidth().padding(16.dp)) {
                        ua.dvoie.chat.geo.LocationBubble(m, false) {
                            m.text?.split(",")?.let { p ->
                                val geo = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:${p[0]},${p[1]}?q=${p[0]},${p[1]}"))
                                runCatching { ctx.startActivity(geo) }
                            }
                        }
                    }
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
                        val rich = remember(m.text) { RichText.render(m.text ?: "", Color(0xFF8AB4FF), Color.White.copy(alpha = 0.14f)) }
                        // TextWithMeta міряє два блоки (текст і час) — порожнього блоку часу бути не може
                        TextWithMeta(rich.text, Color.White, rich.spoilers) { Spacer(Modifier.size(0.dp)) }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(close) { Icon(Lu.X, L("Закрити"), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(L("Одноразове: {0}", Once.kind(m).lowercase()), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(
                        if (m.fromMe) L("Ваша копія. Зітреться, щойно співрозмовник перегляне")
                        else L("Після закриття зітреться в обох. Скріншоти заборонено"),
                        color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp
                    )
                }
                Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.padding(end = 12.dp).size(22.dp))
            }
        }
    }
}

@Composable
private fun OnceVideo(path: String, round: Boolean) {
    var progress by remember { mutableFloatStateOf(0f) }
    var vv by remember { mutableStateOf<VideoView?>(null) }
    LaunchedEffect(vv) {
        val v = vv ?: return@LaunchedEffect
        while (true) { if (v.duration > 0) progress = v.currentPosition / v.duration.toFloat(); delay(100) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            factory = { c -> VideoView(c).apply {
                setVideoPath(path)
                setOnPreparedListener { it.isLooping = false; start() }
                setOnClickListener { if (isPlaying) pause() else start() }
                vv = this
            } },
            modifier = if (round) Modifier.size(300.dp).clip(CircleShape) else Modifier.fillMaxWidth().aspectRatio(9f / 16f, matchHeightConstraintsFirst = true),
            onRelease = { it.stopPlayback() }
        )
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator({ progress }, Modifier.width(220.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
    }
}

@Composable
private fun OnceVoice(path: String, durationMs: Long) {
    var progress by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    val player = remember(path) {
        runCatching { MediaPlayer().apply { setDataSource(path); prepare() } }.getOrNull()
    }
    DisposableEffect(player) {
        player?.setOnCompletionListener { playing = false; progress = 1f }
        player?.start(); playing = player != null
        onDispose { runCatching { player?.release() } }
    }
    LaunchedEffect(player, playing) {
        while (playing && player != null) {
            runCatching { if (player.duration > 0) progress = player.currentPosition / player.duration.toFloat() }
            delay(100)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).clickable {
                val p = player ?: return@clickable
                if (p.isPlaying) { p.pause(); playing = false } else { p.start(); playing = true }
            },
            contentAlignment = Alignment.Center
        ) { Icon(if (playing) Lu.PauseFill else Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
        Spacer(Modifier.height(18.dp))
        LinearProgressIndicator({ progress }, Modifier.width(240.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
        Spacer(Modifier.height(8.dp))
        val sec = (durationMs / 1000).toInt()
        Text("%d:%02d".format(sec / 60, sec % 60), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
    }
}

@Composable
private fun OnceFile(m: Msg) {
    val ctx = LocalContext.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
        Icon(Lu.File, null, tint = Color.White, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(m.fileName ?: L("Файл"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(android.text.format.Formatter.formatShortFileSize(ctx, m.fileSize), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
        val path = m.localPath
        if (path != null && File(path).exists()) Box(
            Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f)).clickable {
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, m.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { ctx.startActivity(Intent.createChooser(i, m.fileName ?: L("Відкрити"))) }
                    .onFailure { Toast.makeText(ctx, L("Немає застосунку, щоб відкрити цей файл"), Toast.LENGTH_SHORT).show() }
            }.padding(horizontal = 22.dp, vertical = 12.dp)
        ) { Text(L("Відкрити в іншому застосунку"), color = Color.White, fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))
        Text(L("Інший застосунок може зберегти копію — цього ми не контролюємо"), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
    }
}
