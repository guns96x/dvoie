package ua.dvoie.chat.ui

import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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

/** Переглядач: гортання всіх фото й відео чату, щипок і подвійний тап для збільшення, свайп угору/вниз — закрити. */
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
    var showBar by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val drag = remember { Animatable(0f) }
    val closeAt = with(density) { 140.dp.toPx() }
    // за пальцем міняється щокадру — читаємо лише під час малювання
    val fade = { (1f - abs(drag.value) / (closeAt * 2.2f)).coerceIn(0f, 1f) }
    val calm by remember { androidx.compose.runtime.derivedStateOf { fade() > 0.6f } }

    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = fade()) }
            .pointerInput(zoomed) {
                if (zoomed) return@pointerInput
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(drag.value) > closeAt) nav.back()
                            else drag.animateTo(0f, spring(dampingRatio = 0.7f))
                        }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                    onVerticalDrag = { ch, dy -> ch.consume(); scope.launch { drag.snapTo(drag.value + dy) } }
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
                if (pager.currentPage == page) { LaunchedEffect(m.id) { if (!m.fromMe) Repo.markPlayed(m.id) }; VideoPage(path) }
                else AsyncImage(File(path), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                LaunchedEffect(pager.currentPage) { if (pager.currentPage != page) { scale = 1f; offset = Offset.Zero } }
                LaunchedEffect(scale) { if (pager.currentPage == page) zoomed = scale > 1.01f }
                val state = rememberTransformableState { z, pan, _ ->
                    scale = (scale * z).coerceIn(1f, 6f)
                    offset = if (scale > 1f) offset + pan else Offset.Zero
                }
                AsyncImage(
                    File(path), null, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { showBar = !showBar },
                                onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f }
                            )
                        }
                        .transformable(state, canPan = { scale > 1.01f })
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                )
            }
        }

        if (showBar && calm) {
            val cur = items.getOrNull(pager.currentPage)
            Row(
                Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ nav.back() }) { Icon(Lu.ChevronLeft, L("Назад"), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(if (cur?.fromMe == true) L("Ви") else "", color = Color.White, fontSize = 16.sp)
                    if (cur != null) Text("${dayLabel(cur.ts)}, ${timeOf(cur.ts)}", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                }
                if (cur?.type == "image" && cur.localPath != null) IconButton({ editSrc = cur }) { Icon(Lu.Pencil, L("Редагувати"), tint = Color.White) }
                if (cur != null) IconButton({ openInChat(nav, cur) }) { Icon(Lu.MessageCircle, L("Показати в чаті"), tint = Color.White) }
                IconButton({ cur?.let { saver(listOf(it)) } }) { Icon(Lu.Download, L("Зберегти"), tint = Color.White) }
            }
            if (items.size > 1) {
                Text(
                    L("{0} з {1}", pager.currentPage + 1, items.size), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp)
                )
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
private fun VideoPage(path: String) {
    var vv by remember { mutableStateOf<VideoView?>(null) }
    var pos by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var dur by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var controls by remember { mutableStateOf(true) }
    var hint by remember { mutableStateOf<String?>(null) }
    var rendering by remember { mutableStateOf(false) }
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

    fun toggle() { vv?.let { v -> if (v.isPlaying) v.pause() else v.start(); playing = v.isPlaying }; controls = true }
    fun fmt(ms: Int): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        ratio?.let { r ->
        AndroidView(
            factory = { c ->
                VideoView(c).apply {
                    setVideoURI(Uri.fromFile(File(path)))
                    setOnPreparedListener { mp ->
                        ua.dvoie.chat.media.AudioPlayer.pause(); ua.dvoie.chat.media.MediaFocus.take("viewer")
                        dur = mp.duration; start(); playing = true
                        mp.setOnInfoListener { _, what, _ ->
                            if (what == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendering = true
                            false
                        }
                    }
                    setOnCompletionListener { playing = false; controls = true }
                    vv = this
                }
            },
            modifier = Modifier.align(androidx.compose.ui.Alignment.Center).padding(vertical = 56.dp)
                .then(if (r > 0f) Modifier.aspectRatio(r) else Modifier.fillMaxSize())
        )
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
                            val back = o.x < size.width / 2
                            v.seekTo((v.currentPosition + if (back) -10_000 else 10_000).coerceIn(0, v.duration.coerceAtLeast(0)))
                            pos = v.currentPosition; hint = if (back) L("« 10 с") else L("10 с »")
                        }
                    }
                )
            }
        )
        hint?.let {
            androidx.compose.material3.Text(it, color = androidx.compose.ui.graphics.Color.White, fontSize = 18.sp,
                modifier = Modifier.align(androidx.compose.ui.Alignment.Center).clip(ua.dvoie.chat.ui.Rd.s)
                    .background(androidx.compose.ui.graphics.Color(0x88000000)).padding(horizontal = 16.dp, vertical = 8.dp))
        }
        androidx.compose.animation.AnimatedVisibility(
            controls && hint == null, modifier = Modifier.align(androidx.compose.ui.Alignment.Center),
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
