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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
 * Одноразові повідомлення. Текст і фото приходять розмитими й відкриваються дотиком просто в чаті;
 * решта (відео, голос, кружечок, файл, геопозиція) — у вікні на весь екран. Поки відкрито — скріншоти й запис екрана
 * заборонені, копіювати не можна. Закрили (вийшли з чату, згорнули застосунок, змахнули, прогорнули геть
 * або скінчився таймер відправника) — вхідне стирається в мене й у відправника (Repo.closedOnce / «oview»).
 */
object Once {
    /** Відкриті зараз: id → коли відкрито. Свою копію відправник теж відкриває так само, але в нього нічого не стирається. */
    val open = mutableStateMapOf<String, Long>()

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

    /** Показується на місці (розмите → видно), а не у вікні на весь екран. */
    fun inline(m: Msg) = m.type == "text" || (m.type == "image" && m.localPath != null)

    fun reveal(id: String) { open[id] = System.currentTimeMillis() }
    fun isOpen(id: String) = id in open
    /** Закрити відкрите: вхідне стирається в обох (Repo.closedOnce сам пропускає свої). */
    fun close(id: String) { if (open.remove(id) != null) Repo.closedOnce(id) }
    fun closeAll() { open.keys.toList().forEach { close(it) } }

    /** «5 с», «1 хв» — скільки житиме після відкриття. */
    fun ttl(sec: Int): String = if (sec >= 60 && sec % 60 == 0) L("{0} хв", sec / 60) else L("{0} с", sec)
}

/** Скільки секунд лишилось (оновлюється щосекунди); дійшло до нуля — onEnd. Без таймера — null. */
@Composable
private fun onceLeft(m: Msg, openedAt: Long, onEnd: () -> Unit): Int? {
    if (m.onceSec <= 0) return null
    var left by remember(m.id, openedAt) { mutableStateOf(m.onceSec) }
    LaunchedEffect(m.id, openedAt) {
        while (true) {
            val l = m.onceSec - ((System.currentTimeMillis() - openedAt) / 1000).toInt()
            left = l.coerceAtLeast(0)
            if (l <= 0) { onEnd(); break }
            delay(250)
        }
    }
    return left
}

/** Чип відліку: кільце, що збігає, і секунди; без таймера — «змахніть, щоб закрити». */
@Composable
private fun OnceTimerChip(m: Msg, left: Int?, color: Color, bg: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (left != null) {
            androidx.compose.material3.CircularProgressIndicator(
                progress = { left / m.onceSec.toFloat() }, modifier = Modifier.size(14.dp), color = Color(0xFFFF8A4C),
                trackColor = color.copy(alpha = 0.2f), strokeWidth = 2.dp, gapSize = 0.dp
            )
            Spacer(Modifier.width(6.dp))
            Text("%d:%02d".format(left / 60, left % 60), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(if (m.fromMe) L("ваша копія") else L("змахніть, щоб закрити"), color = color, fontSize = 12.sp)
        }
    }
}

/** Бульбашка одноразового: розмите (текст, фото) чи обкладинка; дотик — показ на місці або вікно на весь екран. */
@Composable
fun OnceContent(m: Msg, out: Boolean, accent: Color, text: Color, meta: Color) {
    val openedAt = Once.open[m.id]
    // прогорнули за межі екрана (чи бульбашка зникла) — відкрите закривається
    DisposableEffect(m.id) { onDispose { Once.close(m.id) } }
    val ready = Once.blocked(m) == null && Once.inline(m)
    if (ready && openedAt != null) { OnceShown(m, openedAt, out, accent, text, meta); return }
    if (ready) { OnceBlurred(m, out, accent, text, meta); return }

    val status = when {
        m.played && m.fromMe -> L("Переглянуто")
        m.played -> L("Переглянуто · стерто")
        m.fromMe -> L("Одноразове · ще не відкрито")
        m.dl != 0 && m.type !in setOf("gif", "sticker") -> L("Завантажується…")
        else -> L("Торкніться, щоб відкрити")
    } + if (!m.played && m.onceSec > 0) " · " + Once.ttl(m.onceSec) else ""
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

/** Розмите: обриси є, прочитати не можна. Для читалок екрана — лише «одноразове», без змісту. */
@Composable
private fun OnceBlurred(m: Msg, out: Boolean, accent: Color, text: Color, meta: Color) {
    val canBlur = android.os.Build.VERSION.SDK_INT >= 31  // нижче blur нічого не робить — тоді лише смужки-заглушки
    val hint = (if (m.fromMe) L("Ще не відкрито") else L("Торкніться, щоб відкрити")) +
        if (m.onceSec > 0) " · " + Once.ttl(m.onceSec) else ""
    val label = L("Одноразове: {0}", Once.kind(m).lowercase()) + ". " + hint
    @Composable fun chip(onImage: Boolean) = Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (onImage) Color.Black.copy(alpha = 0.4f) else accent.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(hint, color = if (onImage) Color.White else text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    if (m.type == "image") {
        val ratio = if (m.width > 0 && m.height > 0) (m.width / m.height.toFloat()).coerceIn(0.6f, 1.8f) else 1f
        Box(Modifier.width(230.dp).aspectRatio(ratio).padding(2.dp).clip(Rd.m).background(accent.copy(alpha = 0.22f))
            .clearAndSetSemantics { contentDescription = label }) {
            if (canBlur) coil3.compose.AsyncImage(File(m.localPath!!), null, Modifier.fillMaxSize().blur(36.dp), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.Center)) { chip(true) }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)) { MetaRow(m, Color.White) }
        }
        return
    }
    // текст: розмиті обриси рядків, під ними — підказка й час
    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max).widthIn(min = 210.dp).padding(start = 10.dp, end = 9.dp, top = 8.dp, bottom = 5.dp)
        .clearAndSetSemantics { contentDescription = label }) {
        if (canBlur) Text(m.text ?: "", color = text.copy(alpha = 0.85f), fontSize = 16.sp, lineHeight = 21.sp, maxLines = 5,
            modifier = Modifier.blur(6.dp, BlurredEdgeTreatment.Unbounded))
        else {
            val n = ((m.text?.length ?: 20) / 28).coerceIn(1, 5)
            repeat(n) { i ->
                Box(Modifier.padding(vertical = 4.dp).width(if (i == n - 1 && n > 1) 120.dp else 190.dp).height(12.dp)
                    .clip(RoundedCornerShape(50)).background(text.copy(alpha = 0.22f)))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            chip(false)
            Spacer(Modifier.weight(1f).widthIn(min = 10.dp))
            MetaRow(m, meta)
        }
    }
}

/** Відкрите на місці: видно, але не виділити й не скопіювати; таймер відправника — у чипі. */
@Composable
private fun OnceShown(m: Msg, openedAt: Long, out: Boolean, accent: Color, text: Color, meta: Color) {
    val left = onceLeft(m, openedAt) { Once.close(m.id) }
    if (m.type == "image") {
        val ratio = if (m.width > 0 && m.height > 0) (m.width / m.height.toFloat()).coerceIn(0.5f, 2f) else 1f
        Box(Modifier.width(260.dp).aspectRatio(ratio).padding(2.dp).clip(Rd.m)) {
            coil3.compose.AsyncImage(File(m.localPath!!), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { OnceTimerChip(m, left, Color.White, Color.Black.copy(alpha = 0.45f)) }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)) { MetaRow(m, Color.White) }
        }
    } else Column(Modifier.widthIn(min = 210.dp).padding(start = 10.dp, end = 9.dp, top = 6.dp, bottom = 5.dp)) {
        OnceTimerChip(m, left, text, accent.copy(alpha = 0.14f))
        Spacer(Modifier.height(6.dp))
        val rich = remember(m.text, out) { RichText.render(m.text ?: "", accent, accent.copy(alpha = 0.14f)) }
        TextWithMeta(rich.text, text, rich.spoilers) { MetaRow(m, meta) }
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
        HideWhenLocked()
        // + на саме вікно (LocalView діалогу — і є DialogWindowProvider; .parent тут давав null — 05.12 знімок не блокувався)
        val v = LocalView.current
        val window = ((v as? DialogWindowProvider) ?: (v.parent as? DialogWindowProvider))?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { }
        }
        // вікно зникло не кнопкою (застосунок закрили, екран перебудувався) — це теж «переглянуто»
        DisposableEffect(m.id) { onDispose { if (!m.fromMe) Repo.closedOnce(m.id) } }
        val openedAt = remember(m.id) { System.currentTimeMillis() }
        val left = onceLeft(m, openedAt) { close() }
        NightBars()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 56.dp), contentAlignment = Alignment.Center) {
                when (m.type) {
                    "image" -> m.localPath?.let { p ->
                        ZoomPhoto(File(p), rememberZoom(p), L("Фото"))
                    }
                    "gif" -> coil3.compose.AsyncImage(m.localPath?.let { File(it) } ?: m.remotePath, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    "sticker" -> StickerImage(m.stickerSrc(), Modifier.size(260.dp))
                    "video", "round" -> m.localPath?.let { OnceVideo(it, round = m.type == "round") }
                    "voice" -> m.localPath?.let { OnceVoice(it, m.durationMs) }
                    "file" -> OnceFile(m)
                    "location" -> Box(Modifier.fillMaxWidth().padding(16.dp)) {
                        ua.dvoie.chat.geo.LocationBubble(m, false) {
                            m.text?.split(",")?.takeIf { it.size >= 2 }?.let { p ->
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
                        if (m.fromMe) L("Ваша копія. Буде видалена після перегляду співрозмовником")
                        else L("Після закриття буде видалено в обох. Скріншоти заборонено"),
                        color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, lineHeight = 16.sp
                    )
                }
                if (left != null) Box(Modifier.padding(end = 8.dp)) { OnceTimerChip(m, left, Color.White, Color.White.copy(alpha = 0.14f)) }
                else Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.padding(end = 12.dp).size(22.dp))
            }
        }
    }
}

@Composable
private fun OnceVideo(path: String, round: Boolean) {
    var progress by remember { mutableFloatStateOf(0f) }
    var vv by remember { mutableStateOf<VideoView?>(null) }
    // Пропорції — до створення програвача, інакше перші кадри сплющені (як у MediaViewer)
    val ratio by androidx.compose.runtime.produceState<Float?>(null, path) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { videoRatio(path) } }
    LaunchedEffect(vv) {
        val v = vv ?: return@LaunchedEffect
        while (true) { if (v.duration > 0) progress = v.currentPosition / v.duration.toFloat(); delay(100) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ratio?.let { r -> AndroidView(
            factory = { c -> VideoView(c).apply {
                setVideoPath(path)
                setOnPreparedListener { it.isLooping = false; start() }
                setOnClickListener { if (isPlaying) pause() else start() }
                vv = this
            } },
            modifier = if (round) Modifier.size(300.dp).clip(CircleShape) 
                else (if (r > 0f) r else 9f / 16f).let { Modifier.weight(1f, fill = false).aspectRatio(it, matchHeightConstraintsFirst = it < 1f) },
            onRelease = { it.stopPlayback() }
        ) }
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
        Text(L("Інший застосунок може зберегти копію файлу. Dvoie цього не контролює"), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, lineHeight = 16.sp)
    }
}
