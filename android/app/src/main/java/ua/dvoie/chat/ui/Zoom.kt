package ua.dvoie.chat.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign

/**
 * Збільшення фото — одне на весь застосунок (25.12.2026, власник: «з зуміруванням фото тяжко то зробити»): щипок, подвійний дотик і один палець
 * (торкнутись двічі й, не відпускаючи, вести вниз — ближче, угору — далі). Збільшене тягнеться пальцем і їде далі саме.
 *
 * Два пальці на екрані — це вже щипок, без жодного порога, і доки не відпустять обидва, ніхто інший цих дотиків не бачить. Раніше він чекав, поки пальці розійдуться,
 * а гортання й «потягни, щоб закрити» встигали спрацювати від першого пальця: замість збільшення відкривалось сусіднє фото. І збільшується те, що між пальцями, а не середина екрана.
 */
class Zoom internal constructor(private val scope: CoroutineScope, private val density: Density) {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    internal var box = Size.Zero
    /** Розмір самої картинки — для меж; ще не відомий — рахуємо, що вона на весь екран. */
    internal var pic = Size.Zero
    val on: Boolean get() = scale > 1.01f
    private var job: Job? = null
    /** Щось їде саме: після розгону чи повернення в межі. */
    internal val moving: Boolean get() = job?.isActive == true

    internal fun stop() { job?.cancel(); job = null }
    fun reset() { stop(); scale = 1f; offset = Offset.Zero }

    /** Далі за край фото не тягнеться: інакше збільшене можна було б викинути за екран і лишитися з чорним. */
    private fun held(o: Offset, s: Float): Offset {
        val fit = if (pic.width > 0 && pic.height > 0 && box.width > 0) minOf(box.width / pic.width, box.height / pic.height) else 0f
        val w = if (fit > 0) pic.width * fit else box.width; val h = if (fit > 0) pic.height * fit else box.height
        val mx = ((w * s - box.width) / 2f).coerceAtLeast(0f); val my = ((h * s - box.height) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
    private val mid get() = Offset(box.width / 2f, box.height / 2f)

    /** Те, що було під [from], опиняється під [to], а масштаб стає [s]. */
    private fun about(from: Offset, to: Offset, s: Float) {
        val o = (to - mid) - ((from - mid) - offset) * (s / scale)
        scale = s; offset = if (s >= 1f) held(o, s) else o
    }
    internal fun pinch(from: Offset, to: Offset, z: Float) {
        val s = scale * z   // за межами йде туго, а щойно відпустять — вертається
        about(from, to, (if (s < 1f && z < 1f) scale * z.pow(.5f) else if (s > MAX && z > 1f) scale * z.pow(.3f) else s).coerceIn(.6f, MAX * 1.5f))
    }
    internal fun quick(at: Offset, s: Float) = about(at, at, s.coerceIn(.8f, MAX * 1.2f))
    internal fun pan(d: Offset) { offset = held(offset + d, scale) }

    /** Плавно до масштабу [s]; те, що під [at], лишається на місці. */
    fun to(s: Float, at: Offset = mid) {
        stop(); val s0 = scale; val o0 = offset; val p = at - mid
        val o1 = if (s <= 1f) Offset.Zero else held(p - (p - o0) * (s / s0), s)
        job = scope.launch { animate(0f, 1f, animationSpec = tween(220)) { k, _ -> scale = s0 + (s - s0) * k; offset = o0 + (o1 - o0) * k } }
    }

    /** Пальці відпустили: замале чи завелике вертається в межі, а розігнане їде далі само. */
    internal fun settle(v: Velocity, at: Offset) {
        if (scale < 1.03f) { if (scale != 1f || offset != Offset.Zero) to(1f); return }
        if (scale > MAX) return to(MAX, at)
        if (abs(v.x) < 80f && abs(v.y) < 80f) return
        job = scope.launch {
            launch { AnimationState(offset.x, v.x).animateDecay(splineBasedDecay(density)) { offset = held(Offset(value, offset.y), scale); if (abs(offset.x - value) > 1f) cancelAnimation() } }
            launch { AnimationState(offset.y, v.y).animateDecay(splineBasedDecay(density)) { offset = held(Offset(offset.x, value), scale); if (abs(offset.y - value) > 1f) cancelAnimation() } }
        }
    }

    companion object {
        const val MAX = 6f
        /** Подвійний дотик — у стільки разів. */
        const val TWICE = 2.5f
        /** Останнє відкрите фото — лише для тестів. */
        @Volatile internal var last: java.lang.ref.WeakReference<Zoom>? = null
    }
}

@Composable
fun rememberZoom(key: Any? = null): Zoom {
    val scope = rememberCoroutineScope(); val density = LocalDensity.current
    return remember(key, density) { Zoom(scope, density) }
}

/**
 * Самі жести: ставити на те, чого торкаються. [onTap] — звичайний дотик (після паузи: раптом це перший із двох).
 * [shared] — поверх картинки є свої ручки (межа між двома знімками): дотик, який уже взяли вони, — не наш.
 */
@Composable
fun Modifier.zoomGestures(z: Zoom, shared: Boolean = false, onTap: () -> Unit = {}): Modifier {
    val tap by rememberUpdatedState(onTap)
    return this.onSizeChanged { z.box = Size(it.width.toFloat(), it.height.toFloat()) }.pointerInput(z, shared) {
        awaitEachGesture {
            val a = awaitFirstDown(requireUnconsumed = shared)
            if (ua.dvoie.chat.BuildConfig.DEBUG) Zoom.last = java.lang.ref.WeakReference(z)   // сусідні сторінки теж побудовано: тестові потрібне те фото, якого торкнулись
            val caught = z.moving; z.stop()   // спинили фото, що їхало, — це не «показати кнопки»
            if (!touch(z, a, again = false) || caught) { if (caught) z.settle(Velocity.Zero, a.position); return@awaitEachGesture }
            val b = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = shared) }
            if (b == null) tap() else if (touch(z, b, again = true)) z.to(if (z.on) 1f else Zoom.TWICE, b.position)
        }
    }
}

/** Збільшена картинка: на саме зображення, всередині того, що ловить жести. */
fun Modifier.zoomLayer(z: Zoom): Modifier = graphicsLayer { scaleX = z.scale; scaleY = z.scale; translationX = z.offset.x; translationY = z.offset.y }

/** Від натискання до останнього відпущеного пальця. true — це був дотик на місці. [again] — другий поспіль: вести вгору-вниз одним пальцем теж збільшує. */
private suspend fun AwaitPointerEventScope.touch(z: Zoom, first: PointerInputChange, again: Boolean): Boolean {
    val slop = viewConfiguration.touchSlop; val speed = VelocityTracker(); val s0 = z.scale; val far = 170.dp.toPx()
    var way = Offset.Zero; var moved = false; var two = false; var at = first.position; var end = first.uptimeMillis
    if (again) first.consume()
    while (true) {
        val e = awaitPointerEvent(); end = e.changes.maxOf { it.uptimeMillis }
        if (!two && e.changes.count { it.pressed } >= 2) { two = true; moved = true }
        if (two) {
            // лишився один палець — він тягне фото далі: масштаб між кадрами тоді рівно 1
            val from = e.calculateCentroid(useCurrent = false); val to = e.calculateCentroid(useCurrent = true)
            if (from.isSpecified && to.isSpecified) { z.pinch(from, to, e.calculateZoom()); at = to }
            e.changes.forEach { it.consume() }
        } else {
            val c = e.changes.first(); val step = c.positionChange(); way += step; at = c.position
            if (way.getDistance() > slop) moved = true
            if (again) {
                val dy = c.position.y - first.position.y; if (moved && abs(dy) > slop) z.quick(first.position, s0 * exp((dy - sign(dy) * slop) / far))
                c.consume()
            } else if (z.on) { speed.addPosition(c.uptimeMillis, c.position); if (moved) { z.pan(step); c.consume() } }
        }
        if (e.changes.none { it.pressed }) break
    }
    if (moved) z.settle(if (two || again) Velocity.Zero else speed.calculateVelocity(), at)
    return !moved && end - first.uptimeMillis < viewConfiguration.longPressTimeoutMillis
}

/** Фото, яке можна збільшити. Спершу — під розмір екрана (швидко), а збільшили — повне: інакше дрібний напис на знімку так і лишався б розмитим. */
@Composable
fun ZoomPhoto(src: Any, z: Zoom, what: String?, modifier: Modifier = Modifier, onTap: () -> Unit = {}) {
    val ctx = LocalContext.current; var full by remember(src) { mutableStateOf(false) }
    val key = remember(src) { arrayOfNulls<coil3.memory.MemoryCache.Key>(1) }
    var can by remember(src) { mutableStateOf(true) }   // повне не влізло в пам'ять — лишаємось на тому, що є
    LaunchedEffect(z, src, can) { if (can) { snapshotFlow { z.scale > 1.2f }.first { it }; full = true } }
    val req = remember(src, full) { ImageRequest.Builder(ctx).data(src).apply { if (full) { size(3072); placeholderMemoryCacheKey(key[0]) } }.build() }
    AsyncImage(req, what, contentScale = ContentScale.Fit, onSuccess = { z.pic = it.painter.intrinsicSize; key[0] = it.result.memoryCacheKey }, onError = { if (full) { can = false; full = false } },
        modifier = modifier.fillMaxSize().zoomGestures(z, onTap = onTap).zoomLayer(z))
}
