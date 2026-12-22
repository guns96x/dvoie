package ua.dvoie.chat.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Msg
import java.io.File
import kotlin.math.roundToInt

/**
 * Медіа в стрічці: розмиті мініатюри декодуються один раз і живуть у кеші, а фото й кадри відео
 * вантажаться в пам'ять наперед — поки гортаєш, наступні бульбашки вже готові.
 */
object MediaPrefetch {
    private val thumbs = android.util.LruCache<String, ImageBitmap>(300)
    private val queued = java.util.Collections.synchronizedSet(HashSet<String>())

    fun clear() { thumbs.evictAll(); queued.clear() }

    fun thumb(m: Msg): ImageBitmap? {
        thumbs.get(m.id)?.let { return it }
        val t = m.thumb ?: return null
        // Крихітну мініатюру збільшуємо кроками з білінійним згладжуванням — виходить м'яке розмиття,
        // а не «пікселі» (і без дорогого розмиття під час гортання)
        val bmp = runCatching { Crypto.b64d(t) }.getOrNull()?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { src ->
            var b = src
            while (b.width < 160) b = android.graphics.Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
            b
        }?.asImageBitmap()
        if (bmp != null) thumbs.put(m.id, bmp)
        return bmp
    }

    /** Один і той самий запит для показу й передзавантаження — тоді в стрічці кадр береться з пам'яті миттєво. */
    fun request(ctx: Context, m: Msg): ImageRequest? {
        if (m.type !in setOf("image", "video") || m.localPath == null || m.dl != 0) return null
        return ImageRequest.Builder(ctx).data(File(m.localPath)).size(800)
            .memoryCacheKey("mm:" + m.id).crossfade(140).build()
    }

    suspend fun preload(ctx: Context, items: List<Msg>) = withContext(Dispatchers.Default) {
        val loader = ctx.imageLoader
        items.forEach { m ->
            thumb(m)
            if (queued.add(m.id + ":" + m.localPath)) request(ctx, m)?.let { loader.enqueue(it) }
        }
    }
}

/** Розумна межа швидкості змаху: стрічка не «обганяє» завантаження заготовок, а далекі переходи — бігунком. */
@Composable
fun rememberCalmFling(maxDpPerSec: Dp = 3600.dp): FlingBehavior {
    val base = ScrollableDefaults.flingBehavior()
    val maxV = with(LocalDensity.current) { maxDpPerSec.toPx() }
    return remember(base, maxV) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
                with(base) { performFling(initialVelocity.coerceIn(-maxV, maxV)) }
        }
    }
}

/** Передзавантаження медіа навколо видимої частини стрічки (в обидва боки). */
@Composable
fun PrefetchMedia(listState: LazyListState, feed: ua.dvoie.chat.data.Albums.Feed, ctx: Context) {
    LaunchedEffect(listState, feed) {
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex }.distinctUntilChanged().collect { first ->
            if (feed.items.isEmpty()) return@collect
            val from = (first - 8).coerceAtLeast(0)
            val to = (first + 24).coerceAtMost(feed.items.size)
            if (from < to) MediaPrefetch.preload(ctx, feed.members(from, to))
        }
    }
}

/**
 * Бігунок швидкої навігації праворуч: з'являється під час гортання довгого чату; потягни —
 * і стрічка миттєво переходить, а поруч видно дату, на якій опинишся (з легкою вібрацією на кожен день).
 * [itemOffset] — скільки службових елементів стоїть перед повідомленнями (наприклад, «друкує…»).
 */
@Composable
fun BoxScope.DateScrubber(
    listState: LazyListState, msgs: List<Msg>, itemOffset: Int,
    top: Dp, bottom: () -> Int,
) {
    if (msgs.size < 40) return
    val c = LocalChat.current
    val view = LocalView.current
    val dens = LocalDensity.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var areaH by remember { mutableFloatStateOf(1f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) visible = true else { delay(1500); visible = false }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(220), label = "scrub")
    val n = msgs.size
    val handlePx = with(dens) { 46.dp.toPx() }
    // 0 — найновіше (низ), 1 — найстаріше (верх): стрічка перевернута
    val frac = if (dragging) dragFrac else (listState.firstVisibleItemIndex - itemOffset).coerceIn(0, n - 1) / (n - 1f)
    val idx = (frac * (n - 1)).roundToInt().coerceIn(0, n - 1)
    val label = remember(idx, n) { dayLabel(msgs[idx].ts) }
    var lastLabel by remember { mutableStateOf("") }
    LaunchedEffect(label) { if (dragging && lastLabel.isNotEmpty() && label != lastLabel) Haptic.tick(view); lastLabel = label }
    val y = ((1f - frac) * (areaH - handlePx)).roundToInt().coerceAtLeast(0)

    // Дотик ловить лише сама ручка (40×70 dp) і лише поки її видно: смуга на всю висоту забирала дотики праворуч від повідомлень —
    // у довгих чатах там не відкривалось меню й не виділялось
    val from by rememberUpdatedState(frac)
    Box(
        Modifier.align(Alignment.TopEnd).padBottom(bottom, 8.dp).padding(top = top + 8.dp).width(40.dp).fillMaxHeight()
            .onSizeChanged { areaH = it.height.toFloat() }
    ) {
        // біля найновіших ручка не потрібна: нове повідомлення саме зсуває стрічку, і вона накривала б його край
        if (alpha > 0.01f && (dragging || listState.firstVisibleItemIndex > itemOffset + 3)) Box(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, y - 12.dp.roundToPx()) }.size(width = 40.dp, height = 70.dp)
                .graphicsLayer { this.alpha = alpha }
                .pointerInput(n, itemOffset) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFrac = from; dragging = true },
                        onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                    ) { ch, dy ->
                        ch.consume()
                        dragFrac = (dragFrac - dy / (areaH - handlePx).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val i = (dragFrac * (n - 1)).roundToInt().coerceIn(0, n - 1)
                        scope.launch { listState.scrollToItem(i + itemOffset) }
                    }
                }
        ) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                .size(width = if (dragging) 8.dp else 5.dp, height = 46.dp).glass(RoundedCornerShape(4.dp), strong = true, depth = 6.dp))
        }
    }
    // Дата поруч із ручкою, поки тягнеш
    if (dragging) Text(
        label + "  ·  " + timeOf(msgs[idx].ts), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.align(Alignment.TopEnd)
            .padding(top = top + 8.dp, end = 52.dp)
            .offset { IntOffset(0, y + 6.dp.roundToPx()) }
            .glass(Rd.s, strong = true, depth = 10.dp, opaque = true)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    )
}
