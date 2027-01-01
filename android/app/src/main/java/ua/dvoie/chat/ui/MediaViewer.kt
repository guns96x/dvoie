package ua.dvoie.chat.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import ua.dvoie.chat.L

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.Media
import java.io.File
import kotlin.math.abs

/** Переглядач: гортання всіх фото й відео чату, збільшення ([Zoom]), свайп угору/вниз — закрити. */
@Composable
fun MediaViewer(nav: NavController, msgId: String) {
    val ctx = LocalContext.current
    val saver = ua.dvoie.chat.media.rememberSaver()
    // Редагувати фото й надіслати в той самий чат
    var editSrc by remember { mutableStateOf<ua.dvoie.chat.data.Msg?>(null) }
    editSrc?.let { em ->
        ImageEditor(java.io.File(em.localPath!!), onCancel = { editSrc = null }) { f ->
            editSrc = null
            ua.dvoie.chat.data.Repo.sendMedia(em.chatId, android.net.Uri.fromFile(f), "image", null)
            android.widget.Toast.makeText(ctx, L("Надіслано в чат"), android.widget.Toast.LENGTH_SHORT).show()
            nav.back()
        }
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val list by produceState<List<Msg>?>(null, msgId) {
        val m = Repo.dao.msg(msgId)
        value = if (m == null) emptyList() else Repo.dao.mediaOf(m.chatId).filter { it.openAt <= System.currentTimeMillis() }.ifEmpty { listOf(m) }
    }
    NightBars()
    val items = list ?: return Box(Modifier.fillMaxSize().background(Color.Black)) {}
    if (items.isEmpty()) { LaunchedEffect(Unit) { nav.back() }; return }
    // «Заборонити скріншоти» в цьому чаті діє й у переглядачі його фото (екран чату тут уже закритий і прапорець знято)
    val secure = ChatSafety.isSecure(items.first().chatId)
    androidx.compose.runtime.DisposableEffect(secure) {
        val act = ctx as? android.app.Activity
        if (secure) act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { act?.let { AppLock.applyWindow(it) } }
    }
    val start = items.indexOfFirst { it.id == msgId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { items.size }
    val chat by produceState<ua.dvoie.chat.data.Chat?>(null, msgId) { value = Repo.dao.chat(items.first().chatId) }
    var showBar by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val drag = remember { Animatable(0f) }
    var past by remember { mutableStateOf(false) }   // відпустити зараз — закриється
    val hv = androidx.compose.ui.platform.LocalView.current
    val closeAt = with(density) { 140.dp.toPx() }
    // за пальцем міняється щокадру — читаємо лише під час малювання
    val fade = { (1f - abs(drag.value) / (closeAt * 2.2f)).coerceIn(0f, 1f) }
    val calm by remember { androidx.compose.runtime.derivedStateOf { fade() > 0.6f } }

    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = fade()) }
            .pointerInput(zoomed) {
                if (zoomed) return@pointerInput
                var at = 0f; var armed = true
                detectVerticalDragGestures(
                    onDragStart = { at = drag.value; armed = abs(at) < closeAt },
                    onDragEnd = {
                        past = false
                        scope.launch {
                            if (abs(at) >= closeAt) nav.back()
                            else drag.animateTo(0f, spring(0.72f, 500f))
                        }
                    },
                    onDragCancel = { past = false; scope.launch { drag.animateTo(0f, spring(0.72f, 500f)) } },
                    onVerticalDrag = { ch, dy ->
                        ch.consume(); at += dy; val v = at; scope.launch { drag.snapTo(v) }
                        // межа, за якою фото закриється: один поштовх і напис; повернули — знову зведено
                        if (abs(at) < closeAt * 0.86f) armed = true
                        if (armed && abs(at) >= closeAt) { armed = false; Haptic.threshold(hv) }
                        past = abs(at) >= closeAt
                    }
                )
            }
    ) {
        HorizontalPager(
            state = pager, userScrollEnabled = !zoomed, beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = drag.value
                val s = 1f - (abs(drag.value) / (closeAt * 8f)).coerceAtMost(0.15f)
                scaleX = s; scaleY = s
            }
        ) { page ->
            val m = items[page]
            val path = m.localPath ?: return@HorizontalPager
            if (m.type == "video") {
                if (pager.currentPage == page) VideoPage(path) { if (!m.fromMe) Repo.markPlayed(m.id) }
                else AsyncImage(File(path), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                val z = rememberZoom(path)
                LaunchedEffect(z) { androidx.compose.runtime.snapshotFlow { z.on to pager.currentPage }.collect { (on, now) -> if (now == page) zoomed = on else z.reset() } }
                ZoomPhoto(File(path), z, L("Фото")) { showBar = !showBar }
            }
        }

        if (past) Text(L("Відпустіть, щоб закрити"), color = Color.White, fontSize = 14.sp, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 18.dp)
            .background(Color(0x99000000), androidx.compose.foundation.shape.CircleShape).padding(horizontal = 14.dp, vertical = 7.dp))
        if (showBar && calm) {
            val cur = items.getOrNull(pager.currentPage)
            Row(
                Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ nav.back() }) { Icon(Lu.ChevronLeft, L("Назад"), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    val group = remember(chat?.members) { chat?.takeIf { it.isGroup }?.let { ua.dvoie.chat.data.Groups.members(it) } }
                    Text(if (cur == null) "" else if (cur.fromMe) L("Ви") else if (chat?.isGroup == true) memberName(group?.firstOrNull { it.uid == cur.sender }) else chat?.peerName.orEmpty(),
                        color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (cur != null) Text("${dayLabel(cur.ts)}, ${timeOf(cur.ts)}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (cur?.type == "image" && cur.localPath != null) IconButton({ editSrc = cur }) { Icon(Lu.Pencil, L("Редагувати"), tint = Color.White) }
                // дотик — показати в чаті, потримати — одразу відповісти на це фото
                if (cur != null) Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).combinedClickable(
                    onClickLabel = L("Показати в чаті"), onLongClickLabel = L("Відповісти"),
                    onLongClick = { if (!cur.once) { Haptic.long(hv); openInChat(nav, cur, reply = true) } }, onClick = { openInChat(nav, cur) }), contentAlignment = Alignment.Center) {
                    Icon(Lu.MessageCircle, L("Показати в чаті"), tint = Color.White)
                }
                IconButton({ cur?.let { saver(listOf(it)) } }) { Icon(Lu.Download, L("Зберегти"), tint = Color.White) }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // підпис: у відео внизу свої кнопки — там він вище за них
                cur?.takeIf { !it.once }?.text?.ifEmpty { null }?.let { said ->
                    Text(RichText.plain(said, true), color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 6, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = if (cur.type == "video") 74.dp else 10.dp).clip(Rd.s).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 9.dp))
                }
                if (items.size > 1) Text(L("{0} з {1}", pager.currentPage + 1, items.size), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            }
        }
    }
}


/** Ширина / висота кадру з урахуванням повороту; 0 — не вдалося дізнатись. */
internal fun videoRatio(path: String): Float = runCatching {
    val r = android.media.MediaMetadataRetriever()
    try {
        r.setDataSource(path)
        fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
        val w = n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val h = n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val side = n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
        if (w <= 0 || h <= 0) 0f else if (side) h.toFloat() / w else w.toFloat() / h
    } finally { r.release() }
}.getOrDefault(0f)

/**
 * Відео з власними елементами керування (як у Telegram): смужка перемотки з часом,
 * велика ▶/⏸, подвійний тап зліва/справа — ±10 с. Системний MediaController губився під жестами перегляду.
 */
@androidx.compose.runtime.Composable
private fun VideoPage(path: String, onSeen: () -> Unit) {
    var vv by remember { mutableStateOf<VideoView?>(null) }
    var pos by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var dur by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var controls by remember { mutableStateOf(true) }
    var hint by remember { mutableStateOf<String?>(null) }
    var rendering by remember { mutableStateOf(false) }; var failed by remember { mutableStateOf(false) }; var again by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val view = androidx.compose.ui.platform.LocalView.current
    // «переглянуто» — коли людина справді побачила кадр: гортання повз чи зіпсований файл не рахуються (Astra, 30.12)
    val seen = rendering || pos > 300; LaunchedEffect(seen) { if (seen) onSeen() }
    var slow by remember { mutableStateOf(false) }; LaunchedEffect(seen, again) { slow = false; if (!seen) { kotlinx.coroutines.delay(500); slow = true } }
    var opened by remember { mutableStateOf(false) }
    val waiting = slow && !seen && !failed && (playing || !opened)
    // Пропорції — до створення програвача: інакше вікно відео спершу на весь екран і перші кадри сплющені
    val ratio by androidx.compose.runtime.produceState<Float?>(null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { videoRatio(path) }
    }
    LaunchedEffect(vv) {
        while (true) {
            vv?.let { v -> if (drag == null) pos = v.currentPosition; if (v.duration > 0) dur = v.duration; playing = v.isPlaying }
            kotlinx.coroutines.delay(200)
        }
    }
    LaunchedEffect(controls, playing, drag) { if (controls && playing && drag == null) { kotlinx.coroutines.delay(3000); controls = false } }
    LaunchedEffect(hint) { if (hint != null) { kotlinx.coroutines.delay(700); hint = null } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { runCatching { vv?.stopPlayback() } } }
    // Дзвінок, музика чи висмикнуті навушники забрали звук — пауза. Раніше відео грало далі поверх розмови
    LaunchedEffect(vv) { ua.dvoie.chat.media.MediaFocus.owner.collect { if (it == "external") vv?.let { v -> if (v.isPlaying) { v.pause(); playing = false; controls = true } } } }
    // Згорнули й повернулись: VideoView відкриває файл наново — раніше відео починалось спочатку й одразу зі звуком
    KeepScreen(playing)

    fun toggle() { vv?.let { v -> if (v.isPlaying) v.pause() else { ua.dvoie.chat.media.MediaFocus.take("viewer"); v.start() }; playing = v.isPlaying }; controls = true }
    fun fmt(ms: Int): String = durText(ms.toLong())

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        ratio?.let { r -> androidx.compose.runtime.key(again) {
        AndroidView(
            factory = { c ->
                VideoView(c).apply {
                    setVideoURI(Uri.fromFile(File(path)))
                    setOnPreparedListener { mp ->
                        dur = mp.duration
                        if (!opened) { opened = true; ua.dvoie.chat.media.AudioPlayer.pause(); ua.dvoie.chat.media.MediaFocus.take("viewer"); start(); playing = true }
                        else { seekTo(pos.coerceIn(0, dur.coerceAtLeast(0))); playing = false; controls = true }
                        mp.setOnInfoListener { _, what, _ ->
                            if (what == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendering = true
                            false
                        }
                    }
                    setOnCompletionListener { playing = false; controls = true }
                    setOnErrorListener { _, _, _ -> ua.dvoie.chat.data.Metrics.tally("play_fail"); failed = true; playing = false; true }   // інакше система показує своє вікно англійською
                    vv = this
                }
            },
            modifier = Modifier.align(androidx.compose.ui.Alignment.Center).padding(vertical = 56.dp)
                .then(if (r > 0f) Modifier.aspectRatio(r) else Modifier.fillMaxSize())
        ) }
        }
        // Поки програвач готується — перший кадр замість чорного екрана
        if (!rendering) AsyncImage(File(path), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(vertical = 56.dp))
        // Жести: тап — показати/сховати керування, подвійний тап зліва/справа — ±10 с
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controls = !controls },
                    onDoubleTap = { o ->
                        vv?.let { v ->
                            val back = o.x < size.width / 2; Haptic.tick(view)
                            v.seekTo((v.currentPosition + if (back) -10_000 else 10_000).coerceIn(0, v.duration.coerceAtLeast(0)))
                            pos = v.currentPosition; hint = if (back) L("« 10 с") else L("10 с »")
                        }
                    }
                )
            }
        )
        if (failed) androidx.compose.foundation.layout.Column(Modifier.align(androidx.compose.ui.Alignment.Center).clip(ua.dvoie.chat.ui.Rd.m).background(androidx.compose.ui.graphics.Color(0xB3000000)).padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(L("Не вдалося відтворити"), color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp)
            androidx.compose.material3.TextButton({ Haptic.tick(view); failed = false; opened = false; vv = null; again++ }) { androidx.compose.material3.Text(L("Спробувати ще"), color = androidx.compose.ui.graphics.Color.White) }
        }
        else if (waiting) androidx.compose.material3.CircularProgressIndicator(Modifier.align(androidx.compose.ui.Alignment.Center).size(28.dp), color = androidx.compose.ui.graphics.Color.White, strokeWidth = 2.dp)
        hint?.let {
            androidx.compose.material3.Text(it, color = androidx.compose.ui.graphics.Color.White, fontSize = 18.sp,
                modifier = Modifier.align(androidx.compose.ui.Alignment.Center).clip(ua.dvoie.chat.ui.Rd.s)
                    .background(androidx.compose.ui.graphics.Color(0x88000000)).padding(horizontal = 16.dp, vertical = 8.dp))
        }
        androidx.compose.animation.AnimatedVisibility(
            controls && hint == null && !failed && !waiting, modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(72.dp).clip(androidx.compose.foundation.shape.CircleShape).background(androidx.compose.ui.graphics.Color(0x88000000))
                    .clickable { toggle() },
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                androidx.compose.material3.Icon(
                    if (playing) Lu.PauseFill else Lu.PlayFill,
                    if (playing) L("Пауза") else L("Грати"), tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(40.dp))
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            controls, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color(0xAA000000))))
                    .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 64.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                val frac = drag ?: if (dur > 0) pos / dur.toFloat() else 0f
                androidx.compose.material3.Text(fmt(((drag ?: 0f) * dur).toInt().takeIf { drag != null } ?: pos), color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp)
                androidx.compose.material3.Slider(
                    value = frac.coerceIn(0f, 1f),
                    onValueChange = { drag = it; controls = true },
                    onValueChangeFinished = { drag?.let { f -> vv?.seekTo((f * dur).toInt()); pos = (f * dur).toInt() }; drag = null },
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = androidx.compose.ui.graphics.Color.White, activeTrackColor = androidx.compose.ui.graphics.Color.White,
                        inactiveTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.3f)),
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                )
                androidx.compose.material3.Text(fmt(dur), color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp)
            }
        }
    }
}
