package ua.dvoie.chat.ui

import androidx.compose.ui.draw.drawBehind
import ua.dvoie.chat.L

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.ExperimentalPersistentRecording
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.core.MirrorMode
import androidx.concurrent.futures.await
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import ua.dvoie.chat.media.AudioPlayer
import ua.dvoie.chat.media.Media
import java.io.File
import kotlin.math.max

const val ROUND_MAX_MS = 60_000L

/**
 * Запис відеокружечка: CameraX, перемикання камер прямо під час запису (persistent recording),
 * спалах для задньої камери і "спалах екраном" для фронтальної.
 */
class VideoNoteController(private val ctx: Context) {
    var active by mutableStateOf(false)
    var locked by mutableStateOf(false)
    var front by mutableStateOf(true)
    var flash by mutableStateOf(false)
    var startedAt by mutableLongStateOf(0L)
    /** Гучність голосу під час запису (0..1) — для сяйва навколо кружечка. */
    var level by mutableFloatStateOf(0f)
    var cancelDrag by mutableFloatStateOf(0f)
    var lockDrag by mutableFloatStateOf(0f)
    /** Зум 0..1 (від найширшого до найбільшого наближення камери) і поточна кратність для підпису. */
    var zoom by mutableFloatStateOf(0f)
        private set
    var zoomRatio by mutableFloatStateOf(1f)
        private set

    /** Палець зараз на колі (жест зуму) — поки так, не «виправляємо» зум за камерою. */
    var zoomTouch = false

    fun zoomTo(z: Float) {
        zoom = z.coerceIn(0f, 1f)
        val cam = camera ?: return
        runCatching { cam.cameraControl.setLinearZoom(zoom) }
    }

    /**
     * Деякі фронтальні камери після жесту самі повертають зум на 1× (перезапуск запиту камери).
     * Стежимо за фактичним зумом: якщо камера «з'їхала» з того, що вибрав користувач, — ставимо назад.
     */
    private val zoomWatch = androidx.lifecycle.Observer<androidx.camera.core.ZoomState> { st ->
        zoomRatio = st.zoomRatio
        if (!zoomTouch && kotlin.math.abs(st.linearZoom - zoom) > 0.03f) camera?.let { c -> runCatching { c.cameraControl.setLinearZoom(zoom) } }
    }

    // Вікно камери, запис і кодувальник — лише коли справді знімаємо: раніше вони створювались на кожне відкриття чату, у мить, коли малюється перший кадр
    private val shown = lazy(LazyThreadSafetyMode.NONE) { PreviewView(ctx).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE // TextureView: можна обрізати колом
        scaleType = PreviewView.ScaleType.FILL_CENTER
        previewStreamState.observeForever(streamObs)
    } }
    val previewView: PreviewView get() = shown.value
    private var owner: LifecycleOwner? = null
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private val capture by lazy(LazyThreadSafetyMode.NONE) {
        val recorder = Recorder.Builder()
            .setTargetVideoEncodingBitRate(650_000) // кружечок легкий: ~650 кбіт/с — швидко відправляється
            .setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
            .build()
        VideoCapture.Builder(recorder).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
    }
    private var recording: Recording? = null
    // CameraX завершує запис асинхронно, іноді вже після початку наступного.
    private var take: RoundTake? = null

    /** Знімок останнього кадру — показуємо, поки нова камера запускається (без чорного кола). */
    var flipShot by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    /** Лічильник перемикань — запускає анімацію перевороту кружечка. */
    var flipSeq by mutableIntStateOf(0)

    // Одне прев'ю на весь час (не створюємо заново при кожному перемиканні) і невелика роздільність —
    // для кружечка 720p більш ніж достатньо, а камера з такою стартує помітно швидше.
    private val preview: Preview by lazy {
        Preview.Builder()
            .setResolutionSelector(
                androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
                    .setResolutionStrategy(androidx.camera.core.resolutionselector.ResolutionStrategy(
                        android.util.Size(720, 720),
                        androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                    .build()
            )
            .build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
    }

    // Коли нова камера почала показувати картинку — прибираємо знімок.
    private val streamObs = androidx.lifecycle.Observer<PreviewView.StreamState> { st ->
        if (st == PreviewView.StreamState.STREAMING) flipShot = null
    }

    /** «Розігріти» систему камер заздалегідь (саму камеру не вмикає — індикатор не загориться). */
    fun prewarm() {
        if (provider != null) return
        val f = ProcessCameraProvider.getInstance(ctx)
        f.addListener({ runCatching { provider = f.get() } }, ContextCompat.getMainExecutor(ctx))
    }

    private fun bind() {
        val p = provider ?: return
        val o = owner ?: return
        camera?.cameraInfo?.zoomState?.removeObserver(zoomWatch)
        p.unbindAll()
        // Немає потрібної камери (планшет лише з однією) — беремо ту, що є, а не падаємо
        val want = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        val sel = when {
            runCatching { p.hasCamera(want) }.getOrDefault(false) -> want
            runCatching { p.hasCamera(other) }.getOrDefault(false) -> { front = !front; other }
            else -> p.availableCameraInfos.firstOrNull()?.cameraSelector ?: want
        }
        // інша камера — зум з нуля
        zoom = 0f; zoomRatio = 1f; zoomTouch = false
        camera = p.bindToLifecycle(o, sel, preview, capture).also { it.cameraInfo.zoomState.observe(o, zoomWatch) }
        applyTorch()
    }

    private fun applyTorch() {
        camera?.cameraControl?.enableTorch(!front && flash)
    }

    /** [live] — камера вже справді пише: до цієї миті «говоріть» казати зарано. */
    suspend fun start(owner: LifecycleOwner, id: String, live: () -> Unit = {}) {
        if (recording != null) return
        val current = RoundTake(File(Media.dir(ctx), "$id.mp4"))
        take = current
        this.owner = owner
        try {
            if (provider == null) provider = ProcessCameraProvider.getInstance(ctx).await()
            if (take !== current || current.stopped) return // відпустили кнопку до готовності камери
            begin(current, live)
        } catch (e: Exception) {
            if (take === current) {
                take = null
                active = false
                ua.dvoie.chat.media.MediaFocus.release("rec")
                unbind()
            }
            throw e
        }
    }

    private fun unbind() {
        camera?.cameraInfo?.zoomState?.removeObserver(zoomWatch)
        provider?.unbindAll()
        camera = null
    }

    @SuppressLint("MissingPermission")
    @OptIn(ExperimentalPersistentRecording::class)
    private fun begin(current: RoundTake, live: () -> Unit) {
        // свій запис — чужий кружечок чи голосове, що грає, зупиняємо
        ua.dvoie.chat.media.MediaFocus.recording()
        active = true; locked = false; cancelDrag = 0f; lockDrag = 0f
        // Кожен новий кружечок — з селфі-камери, без спалаху (останню камеру не запам'ятовуємо)
        front = true; flash = false
        bind()
        val f = current.file
        startedAt = System.currentTimeMillis()
        recording = capture.output.prepareRecording(ctx, FileOutputOptions.Builder(f).build())
            .withAudioEnabled()
            .asPersistentRecording()
            .start(ContextCompat.getMainExecutor(ctx)) { ev ->
                if (ev is VideoRecordEvent.Start && take === current && !current.stopped) { startedAt = System.currentTimeMillis(); live() }
                if (ev is VideoRecordEvent.Status && take === current && !current.stopped) {
                    level = runCatching { (ev.recordingStats.audioStats.audioAmplitude * 4.0).toFloat().coerceIn(0f, 1f) }.getOrDefault(0f)
                }
                if (ev is VideoRecordEvent.Finalize) {
                    if (take === current) {
                        take = null
                        recording = null
                        if (active) ua.dvoie.chat.media.MediaFocus.release("rec")
                        active = false
                        locked = false
                        level = 0f
                        unbind()
                    }
                    val dur = ev.recordingStats.recordedDurationNanos / 1_000_000
                    val ok = !ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    current.complete(ok, dur)
                }
            }
    }

    fun flip() {
        // Спершу миттєвий відгук (знімок + переворот), а камеру перезапускаємо вже наступним кадром —
        // інакше важке перепідключення затримує й саму анімацію.
        flipShot = runCatching { previewView.bitmap?.asImageBitmap() }.getOrNull()
        flipSeq++
        front = !front
        val current = take
        previewView.post { if (active && take === current) runCatching { bind() } }
    }
    fun toggleFlash() { flash = !flash; applyTorch() }

    /** Завершити запис. send=false — скасувати і видалити файл. */
    fun finish(send: Boolean, done: (File?, Long) -> Unit) {
        ua.dvoie.chat.media.MediaFocus.release("rec")
        val r = recording ?: run {
            if (take?.stopped == false) take = null
            active = false; locked = false
            done(null, 0)
            return
        }
        recording = null
        take?.stop(send, done)
        active = false; locked = false
        camera?.cameraControl?.enableTorch(false)
        r.stop()
    }

    fun release() {
        take = null
        if (active) ua.dvoie.chat.media.MediaFocus.release("rec")
        active = false
        recording?.stop()
        recording = null
        unbind()
        if (shown.isInitialized()) previewView.previewStreamState.removeObserver(streamObs)
    }
}

/** Повноекранний оверлей під час запису кружечка. */
@Composable
fun VideoNoteOverlay(vc: VideoNoteController, reply: Boolean, onSend: () -> Unit) {
    if (!vc.active) return
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            if (now - vc.startedAt >= ROUND_MAX_MS) { onSend(); break }
            delay(50)
        }
    }
    val screenFlash = vc.front && vc.flash
    // Спалах екраном: максимальна яскравість дисплея, поки увімкнено.
    DisposableEffect(screenFlash) {
        val w = (ctx as? Activity)?.window
        val old = w?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (screenFlash) w?.let { it.attributes = it.attributes.apply { screenBrightness = 1f } }
        onDispose { w?.let { it.attributes = it.attributes.apply { screenBrightness = old } } }
    }
    val elapsed = (now - vc.startedAt).coerceAtLeast(0)
    val progress = (elapsed / ROUND_MAX_MS.toFloat()).coerceIn(0f, 1f)
    val bg = animateFloatAsState(if (screenFlash) 1f else 0f, label = "flash")
    if (!screenFlash) NightBars()
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(if (screenFlash) Color(0xFFFFF4E0) else Color(0xE6000000).copy(alpha = 0.9f - bg.value * 0.9f)) }
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        // лежачи чи на малому екрані коло менше: інакше кнопки камери й спалаху ховались під нижню панель
        val low = if (reply) 140.dp else 90.dp   // стрічка запису внизу, а над нею — на що відповідаєте
        val size = minOf(290.dp, maxWidth - 40.dp, maxHeight - 140.dp - low).coerceAtLeast(110.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                // Перемикання камери: кружечок перевертається (як монетка), а поки нова камера
                // запускається — розмитий останній кадр; щойно пішла картинка, він плавно зникає.
                val turn = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(vc.flipSeq) {
                    if (vc.flipSeq > 0) {
                        turn.snapTo(0f)
                        turn.animateTo(180f, androidx.compose.animation.core.tween(460, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        turn.snapTo(0f)
                    }
                }
                val dens = androidx.compose.ui.platform.LocalDensity.current.density
                Box(Modifier.size(size).pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        vc.zoomTouch = true
                        var prevSpan = 0f
                        var lastY = Float.NaN
                        do {
                            val ev = awaitPointerEvent()
                            val pts = ev.changes.filter { it.pressed }
                            if (pts.size >= 2) {
                                // щипок: розвели пальці — ближче
                                val span = (pts[0].position - pts[1].position).getDistance()
                                if (prevSpan > 0f) vc.zoomTo(vc.zoom + (span - prevSpan) / (this.size.width * 1.2f))
                                prevSpan = span; lastY = Float.NaN
                                pts.forEach { it.consume() }
                            } else if (pts.size == 1) {
                                // один палець: угору — ближче, вниз — далі
                                val y = pts[0].position.y
                                if (!lastY.isNaN()) vc.zoomTo(vc.zoom + (lastY - y) / (this.size.height * 1.4f))
                                lastY = y; prevSpan = 0f
                                pts[0].consume()
                            }
                        } while (ev.changes.any { it.pressed })
                        // відпустили — фіксуємо вибраний зум (ще раз надсилаємо камері)
                        vc.zoomTouch = false
                        vc.zoomTo(vc.zoom)
                    }
                }.graphicsLayer {
                    val t = turn.value
                    rotationY = if (t <= 90f) t else t - 180f
                    cameraDistance = 16f * dens
                    val k = 1f - 0.06f * kotlin.math.sin(Math.toRadians(t.toDouble())).toFloat()
                    scaleX = k; scaleY = k
                }) {
                    AndroidView({ vc.previewView }, Modifier.size(size).clip(CircleShape))
                    androidx.compose.animation.AnimatedVisibility(vc.flipShot != null,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(260))) {
                        vc.flipShot?.let { shot ->
                            androidx.compose.foundation.Image(shot, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.size(size).clip(CircleShape)
                                    .blur(18.dp)
                                    .graphicsLayer { alpha = 0.95f })
                        }
                    }
                }
                Canvas(Modifier.size(size + 14.dp)) {
                    // доріжка й прогрес до межі тривалості
                    drawCircle(Color.White.copy(alpha = 0.16f), radius = this.size.minDimension / 2 - 2.5.dp.toPx(), style = Stroke(width = 3.dp.toPx()))
                    drawArc(
                        brush = Brush.sweepGradient(listOf(c.accent, c.accent2, c.accent)),
                        startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                        style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                        topLeft = Offset(2.5.dp.toPx(), 2.5.dp.toPx()),
                        size = Size(this.size.width - 5.dp.toPx(), this.size.height - 5.dp.toPx())
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (vc.zoom > 0.01f) "%.1f×".format(vc.zoomRatio) else L("Зум: розведіть пальці або проведіть угору по колу"),
                color = Color.White.copy(alpha = if (vc.zoom > 0.01f) 1f else 0.6f),
                fontSize = if (vc.zoom > 0.01f) 15.sp else 12.sp, lineHeight = 21.sp, fontWeight = if (vc.zoom > 0.01f) FontWeight.SemiBold else FontWeight.Normal,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundBtn(Lu.SwitchCamera, L("Камера")) { Haptic.tick(view); vc.flip() }
                RoundBtn(if (vc.flash) Lu.Zap else Lu.ZapOff, L("Спалах"), active = vc.flash) {
                    Haptic.tick(view); vc.toggleFlash()
                }
            }
            // місце під стрічку запису внизу
            Spacer(Modifier.height(low))
        }
    }
}

@Composable
private fun RoundBtn(icon: ImageVector, desc: String, active: Boolean = false, big: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    val c = LocalChat.current
    val s: Dp = if (big) 64.dp else 52.dp
    Box(
        Modifier.size(s).clip(CircleShape)
            .background(if (big) c.brand else Brush.linearGradient(listOf(if (active) Color(0xCCFFC94D) else Color(0x55FFFFFF), if (active) Color(0xCCFFB020) else Color(0x55FFFFFF))))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = if (active) Color(0xFF3A2A00) else tint ?: if (big) c.onBrand else Color.White, modifier = Modifier.size(if (big) 30.dp else 24.dp)) }
}

/**
 * Кружечок у чаті: без звуку крутиться по колу; тап — відтворення зі звуком від початку
 * з кільцем прогресу; ще тап — пауза. Відтворення зі звуком веде [ua.dvoie.chat.media.RoundPlayer]:
 * гортаєш чат — звук іде далі, а вгорі смужка з хрестиком.
 */
@Composable
fun RoundVideo(
    id: String, chatId: String?, title: String,
    path: String?, sizeDp: Dp, accent: Color, thumb: androidx.compose.ui.graphics.ImageBitmap?,
    pending: (@Composable () -> Unit)? = null,   // що показати, поки файла ще немає (прогрес або «повторити»)
    /** Торкнулися, а файла ще немає: увімкнути, щойно завантажиться. */
    onWant: () -> Unit = {},
    onPlay: () -> Unit = {},
) {
    val player = ua.dvoie.chat.media.RoundPlayer.state.collectAsState()
    val rs by player   // стан міняється 12 разів на секунду: читати лише там, де малюємо, решта — через похідні
    val active by remember(id) { androidx.compose.runtime.derivedStateOf { player.value.id == id } }
    val playing by remember { androidx.compose.runtime.derivedStateOf { player.value.playing } }
    KeepScreen(active && playing)   // хвилина кружечка довша за «гасити екран через 30 секунд»

    // Під час швидкого гортання не створюємо плеєр для кожного кружечка, що пролітає повз.
    // І не запускаємо новий, поки список ще гортається: прев'ю стартує, щойно стрічка зупинилась (плавність, GUIDE).
    var settled by remember(path) { mutableStateOf(false) }
    val scrolling = LocalListScrolling.current
    LaunchedEffect(path) {
        delay(400)
        androidx.compose.runtime.snapshotFlow { scrolling.value }.first { !it }
        settled = true
    }
    // Заготовка — чіткий перший кадр (з кешу, витягується один раз у фоні), а не розмита мініатюра:
    // поки запускається відео, видно вже саме відео, без «мила» і чорного блимання
    var frame by remember(id) { mutableStateOf(RoundFrames.peek(id)) }
    LaunchedEffect(id, path) { if (path != null && frame == null) frame = RoundFrames.load(id, path) }
    // грає зі звуком і бульбашка повернулась на екран — кадр, на якому вона зникла, а не початок
    val still = ua.dvoie.chat.media.RoundPlayer.lastFrame?.takeIf { active && it.first == id }?.second ?: frame ?: thumb
    Box(Modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        if (path == null || (!settled && !active)) {
            val hv = LocalView.current
            // Дотик ловимо й тут: раніше він провалювався крізь заготовку, і бульбашка відкривала меню замість відтворення
            Box(Modifier.matchParentSize().clip(CircleShape).semantics { contentDescription = L("Кружечок") }.clickable {
                Haptic.tick(hv)
                if (path == null) onWant() else ua.dvoie.chat.media.RoundPlayer.play(id, path, chatId, title, onPlay)
            })
            if (still != null) androidx.compose.foundation.Image(still, null, Modifier.size(sizeDp).clip(CircleShape),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Box(Modifier.size(sizeDp).clip(CircleShape).background(Color(0x33000000)))
            if (path == null) { if (pending != null) pending() else androidx.compose.material3.CircularProgressIndicator(color = Color.White) }
        } else {
            // Окрема поверхня для «живого» відтворення і для беззвучного прев'ю — перемикаємо цілим вікном
            androidx.compose.runtime.key(active) {
                // роль саме цього вікна: [active] під час прибирання вже каже про наступне, і поверхню звільняли б за чужим правилом
                val live = active
                val preview = remember { arrayOfNulls<RoundPreview>(1) }
                val surf = remember { arrayOfNulls<Surface>(1) }
                val view = remember { arrayOfNulls<TextureView>(1) }
                // Беззвучні грають, лише поки є кому дивитися й ніщо важливіше не потребує сил
                val call by ua.dvoie.chat.call.CallManager.session.collectAsState()
                val run by remember { androidx.compose.runtime.derivedStateOf {
                    Awake.on.value && !Awake.save.value && !Awake.recording.value && !player.value.playing && call == null } }
                if (!live) LaunchedEffect(run) { preview[0]?.run(run) }
                var shown by remember { mutableStateOf(false) }   // перший кадр відео вже на екрані
                if (live) LaunchedEffect(Unit) {
                    androidx.compose.runtime.snapshotFlow { player.value.videoW to player.value.videoH }.collect { (w, h) -> view[0]?.let { centerCrop(it, w, h) } }
                }
                DisposableEffect(Unit) {
                    onDispose {
                        preview[0]?.release(null)
                        if (live) {
                            if (shown) runCatching { view[0]?.takeIf { it.isAvailable }?.let { it.getBitmap(it.width / 2, it.height / 2) } }.getOrNull()
                                ?.let { ua.dvoie.chat.media.RoundPlayer.keepFrame(id, it.asImageBitmap()) }
                            ua.dvoie.chat.media.RoundPlayer.detach(surf[0])
                        }
                    }
                }
                // жести й підпис — на обгортці: у вбудованого вікна TalkBack їх не бачить
                Box(
                    Modifier.size(sizeDp).clip(CircleShape)
                        // Перемотати — потягнути за крапку на кільці. Лише за неї: палець, що гортає стрічку через кружечок,
                        // раніше перемотував його.
                        .pointerInput(live) {
                            if (!live) return@pointerInput
                            awaitEachGesture {
                                val d = awaitFirstDown(requireUnconsumed = false)
                                var at = ua.dvoie.chat.media.RoundPlayer.state.value.progress
                                val mid = Offset(size.width / 2f, size.height / 2f)
                                if ((d.position - mid - roundHead(at, size.width / 2f - 4.dp.toPx())).getDistance() > 30.dp.toPx()) return@awaitEachGesture
                                val start = awaitTouchSlopOrCancellation(d.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                                drag(start.id) { ch ->
                                    ch.consume()
                                    val v = ch.position - mid
                                    val f = ((kotlin.math.atan2(v.x, -v.y) / (2 * Math.PI) + 1.0) % 1.0).toFloat()
                                    if (kotlin.math.abs(f - at) < 0.5f) { at = f; ua.dvoie.chat.media.RoundPlayer.seek(f) }   // через верх (кінець ↔ початок) не перескакуємо
                                }
                            }
                        }
                        .semantics { contentDescription = L("Кружечок") }
                        .clickable {
                            if (live) ua.dvoie.chat.media.RoundPlayer.toggle()
                            else {
                                preview[0]?.release(null)
                                ua.dvoie.chat.media.RoundPlayer.play(id, path, chatId, title, onPlay)  // картинку підхопить нове вікно (attach)
                            }
                        }
                ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            view[0] = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    val sf = Surface(st); surf[0] = sf
                                    if (live) {
                                        ua.dvoie.chat.media.RoundPlayer.attach(id, sf)
                                        ua.dvoie.chat.media.RoundPlayer.state.value.let { s -> post { centerCrop(this@apply, s.videoW, s.videoH) } }
                                        return
                                    }
                                    preview[0] = RoundPreview(this@apply, path, sf).also { it.run(run) }
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    if (live) { ua.dvoie.chat.media.RoundPlayer.detach(surf[0]); surf[0]?.release(); surf[0] = null; return true }
                                    // поверхню звільняємо після плеєра (у його фоновому потоці), щоб декодер не писав у знищену
                                    val p = preview[0]
                                    if (p == null) return true
                                    p.release(st); return false
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                    if (shown) return
                                    // перший кадр показуємо, лише коли він уже обрізаний під коло, — інакше на мить сплющений
                                    val (w, h) = if (live) ua.dvoie.chat.media.RoundPlayer.state.value.let { it.videoW to it.videoH } else preview[0]?.size ?: (0 to 0)
                                    if (w == 0 || h == 0) return
                                    centerCrop(this@apply, w, h); post { shown = true }
                                }
                            }
                        }
                    },
                    modifier = Modifier.size(sizeDp)
                ) }
                if (!shown && still != null) androidx.compose.foundation.Image(still, null, Modifier.size(sizeDp).clip(CircleShape),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else if (!shown) Box(Modifier.size(sizeDp).clip(CircleShape).background(Color(0x33000000)))   // відео не читається — коло, а не порожнє місце
            }
            if (active) {
                Canvas(Modifier.size(sizeDp)) {
                    drawArc(
                        color = Color.White.copy(alpha = 0.9f), startAngle = -90f, sweepAngle = 360f * rs.progress, useCenter = false,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        topLeft = Offset(4.dp.toPx(), 4.dp.toPx()),
                        size = Size(this.size.width - 8.dp.toPx(), this.size.height - 8.dp.toPx())
                    )
                    drawCircle(Color.White, 7.dp.toPx(), center + roundHead(rs.progress, this.size.width / 2 - 4.dp.toPx()))
                }
                if (!playing) Box(Modifier.clip(CircleShape).background(LocalChat.current.scrim).padding(10.dp)) {
                    Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            } else {
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).clip(CircleShape).background(LocalChat.current.scrim).padding(5.dp)
                ) { Icon(Lu.VolumeX, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }
    }
}

/** Де на кільці крапка програвання (від центру кружечка): 0 — угорі, далі за годинниковою стрілкою. */
private fun roundHead(progress: Float, r: Float): Offset {
    val a = progress * 2 * Math.PI
    return Offset((kotlin.math.sin(a) * r).toFloat(), (-kotlin.math.cos(a) * r).toFloat())
}

private fun centerCrop(tv: TextureView, vw: Int, vh: Int) {
    if (vw == 0 || vh == 0 || tv.width == 0) return
    val viewW = tv.width.toFloat()
    val viewH = tv.height.toFloat()
    val scale = max(viewW / vw, viewH / vh)
    val sx = vw * scale / viewW
    val sy = vh * scale / viewH
    val m = Matrix()
    m.setScale(sx, sy, viewW / 2, viewH / 2)
    tv.setTransform(m)
}


/**
 * Перші кадри кружечків: пам'ять (LRU) + файл у кеші. Витягуємо один раз у фоні (MediaMetadataRetriever),
 * далі показуємо миттєво — і під час гортання, і поки стартує відео.
 */
/** Чи гортається зараз список (кружечки не запускають нових прев'ю, поки стрічка рухається). */
val LocalListScrolling = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Boolean>> { mutableStateOf(false) }

/**
 * Беззвучне прев'ю кружечка на Media3 ExoPlayer із пулу [PreviewPool]: декодери й буфери переживають гортання
 * (плеєр повертається в пул, а не створюється заново на кожен кружечок). Усе — у власному фоновому потоці плеєрів:
 * готування й звільнення на головному давали ривки під час гортання чату з кружечками.
 */
class RoundPreview(private val tv: TextureView, private val path: String, private val sf: Surface) {
    private var p: androidx.media3.exoplayer.ExoPlayer? = null
    private var lis: androidx.media3.common.Player.Listener? = null
    @Volatile private var dead = false
    /** Розмір кадру; 0 — ще не відомий. */
    @Volatile var size = 0 to 0
        private set

    /** Грати чи стояти на кадрі. Плеєр беремо, лише коли справді треба грати. */
    fun run(v: Boolean) { PreviewPool.h.post {
        if (dead) return@post
        val pl = p
        if (pl != null) pl.playWhenReady = v
        else if (v) PreviewPool.take()?.let(::begin) ?: PreviewPool.wait(this)          // усі плеєри зайняті — перший кадр, поки не звільниться
        else PreviewPool.forget(this)
    } }

    internal fun begin(pl: androidx.media3.exoplayer.ExoPlayer) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                val w = v.width; val hh = v.height; size = w to hh; tv.post { centerCrop(tv, w, hh) }
            }
            // декодер забрала система (дзвінок, камера, довго згорнутий застосунок) — віддаємо плеєр, наступний [run] візьме новий
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { drop() }
        }
        runCatching {
            pl.addListener(l)
            pl.setVideoSurface(sf)
            val uri = if (path.startsWith("/")) android.net.Uri.fromFile(java.io.File(path)) else android.net.Uri.parse(path)
            pl.setMediaItem(androidx.media3.common.MediaItem.fromUri(uri))
            pl.prepare(); pl.playWhenReady = true
        }.onFailure { pl.removeListener(l); PreviewPool.give(pl); return }
        p = pl; lis = l
    }

    private fun drop() {
        val pl = p ?: return
        lis?.let(pl::removeListener); p = null; lis = null
        PreviewPool.give(pl)
    }

    /** Зупинити й повернути плеєр у пул (повторний виклик безпечний); st — поверхня, яку звільнити вже після плеєра. */
    fun release(st: SurfaceTexture?) {
        dead = true
        PreviewPool.h.post {
            PreviewPool.forget(this); drop(); runCatching { sf.release() }
            st?.let { runCatching { it.release() } }
        }
    }
}

/**
 * Пул беззвучних ExoPlayer для прев'ю кружечків: не більше [MAX] одночасно (на екрані рідко більше двох кружечків),
 * без звукової доріжки й аудіофокусу, по колу. Усі виклики — лише в потоці [h]; простоюючі звільняються за хвилину.
 */
object PreviewPool {
    private const val MAX = 2
    private val thread = android.os.HandlerThread("round-preview").apply { start() }
    val h = android.os.Handler(thread.looper)
    private val idle = ArrayDeque<androidx.media3.exoplayer.ExoPlayer>()
    private var made = 0
    private val waiting = ArrayDeque<RoundPreview>()
    fun wait(p: RoundPreview) { if (p !in waiting) waiting.addLast(p) }
    fun forget(p: RoundPreview) { waiting.remove(p) }
    private val trim = Runnable { while (idle.isNotEmpty()) { runCatching { idle.removeFirst().release() }; made-- } }

    fun take(): androidx.media3.exoplayer.ExoPlayer? {
        h.removeCallbacks(trim)
        idle.removeFirstOrNull()?.let { return it }
        if (made >= MAX) return null
        made++
        return androidx.media3.exoplayer.ExoPlayer.Builder(ua.dvoie.chat.data.Repo.app)
            .setLooper(thread.looper)
            .build().apply {
                volume = 0f
                repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build()
            }
    }

    fun give(p: androidx.media3.exoplayer.ExoPlayer) {
        runCatching { p.stop(); p.clearMediaItems(); p.clearVideoSurface() }
            .onFailure { runCatching { p.release() }; made--; return }
        idle.addLast(p)
        // звільнився — наступному, хто чекає (після поточної роботи: той, хто віддав, ще прибирає за собою)
        h.post { waiting.removeFirstOrNull()?.let { w -> take()?.let(w::begin) ?: waiting.addFirst(w) } }
        h.removeCallbacks(trim); h.postDelayed(trim, 60_000)
    }
}

object RoundFrames {
    private val mem = object : android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(8 shl 20) { override fun sizeOf(key: String, value: androidx.compose.ui.graphics.ImageBitmap) = value.width * value.height * 4 }
    fun peek(id: String) = mem.get(id)
    fun clear() = mem.evictAll()

    suspend fun load(id: String, path: String): androidx.compose.ui.graphics.ImageBitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        mem.get(id)?.let { return@withContext it }
        val dir = java.io.File(ua.dvoie.chat.data.Repo.app.cacheDir, "rframes").apply { mkdirs() }
        val f = java.io.File(dir, "$id.jpg")
        val bmp = if (f.isFile) android.graphics.BitmapFactory.decodeFile(f.path) else runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(path)
                val raw = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching null
                val side = minOf(raw.width, raw.height)
                // квадрат по центру, 360 px — для кола 230 dp більш ніж досить
                val sq = android.graphics.Bitmap.createBitmap(raw, (raw.width - side) / 2, (raw.height - side) / 2, side, side)
                val out = android.graphics.Bitmap.createScaledBitmap(sq, 360, 360, true)
                f.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }
                out
            } finally { runCatching { r.release() } }
        }.getOrNull()
        bmp?.asImageBitmap()?.also { mem.put(id, it) }
    }
}
