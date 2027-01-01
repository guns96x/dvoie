package ua.dvoie.chat.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

// Чуттєві дрібниці 2.23.2 (вибір власника 22.12, design/proto/fx2.html): печатка з відблиском, дві фотографії під одним склом,
// світло для одного рядка, олівець, який чути, «в один голос».

// ---------- Печатка ----------

/** Печатка як жетон: нахилили телефон (чи повели пальцем) — по лініях і краю йде вузький відблиск. Датчик — лише поки екран відкрито. */
@Composable
fun MetalSeal(img: ImageBitmap, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val tx = remember { Animatable(0f) }; val ty = remember { Animatable(0f) }   // −1..1
    var touched by remember { mutableStateOf(false) }
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current; val still = Stage.still(LocalView.current)
    // згорнули застосунок чи вимкнули анімації — датчик не працює
    LaunchedEffect(life, still) { if (!still) life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
        val sm = ctx.getSystemService(SensorManager::class.java); val s = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var x0 = Float.NaN; var y0 = 0f; var x = 0f; var y = 0f
        val l = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            override fun onSensorChanged(e: SensorEvent) {
                if (x0.isNaN()) { x0 = e.values[0]; y0 = e.values[1] }
                x0 += (e.values[0] - x0) * .004f; y0 += (e.values[1] - y0) * .004f   // як людина тримає телефон — те й рівно
                x += (((x0 - e.values[0]) / 4.5f).coerceIn(-1f, 1f) - x) * .18f; y += (((e.values[1] - y0) / 4.5f).coerceIn(-1f, 1f) - y) * .18f
                if (!touched && (abs(x - tx.value) > .004f || abs(y - ty.value) > .004f)) scope.launch { tx.snapTo(x); ty.snapTo(y) }
            }
        }
        if (s != null) sm.registerListener(l, s, SensorManager.SENSOR_DELAY_GAME)
        try { kotlinx.coroutines.awaitCancellation() } finally { sm?.unregisterListener(l) }
    } }
    Canvas(modifier.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); touched = true
            fun to(o: Offset) { val a = (o.x / size.width * 2 - 1).coerceIn(-1f, 1f); val b = (o.y / size.height * 2 - 1).coerceIn(-1f, 1f); scope.launch { tx.snapTo(a); ty.snapTo(b) } }
            to(d.position)
            try { while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!e.pressed) break; e.consume(); to(e.position) } }
            finally { touched = false; scope.launch { tx.animateTo(0f, spring(.65f, 143f)) }; scope.launch { ty.animateTo(0f, spring(.65f, 143f)) } }
        }
    }.graphicsLayer { rotationY = tx.value * 16f; rotationX = -ty.value * 13f; cameraDistance = 14f; compositingStrategy = CompositingStrategy.Offscreen }) {
        val dst = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), size.height.roundToInt()); val up = 1.1.dp.toPx()
        fun put(o: Offset, f: ColorFilter?, a: Float = 1f) = drawImage(img, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = dst, colorFilter = f, alpha = a)
        // лінії ледь підняті: темна сторона навпроти світла
        put(Offset(-tx.value * up * 2 + up, -ty.value * up * 2 + up), ColorFilter.tint(Color.Black), .34f)
        put(Offset(tx.value * up - up * .6f, ty.value * up - up * .6f), ColorFilter.tint(Color.White), .5f)
        put(Offset.Zero, null)
        val x = size.width * (.5f + tx.value * .85f + ty.value * .3f); val w = size.width * .26f; val shine = Color(0xFFFFFCEE)
        drawRect(Brush.linearGradient(0f to shine.copy(alpha = 0f), .42f to shine.copy(alpha = .25f), .5f to shine.copy(alpha = .95f), .58f to shine.copy(alpha = .3f), 1f to shine.copy(alpha = 0f),
            start = Offset(x - w, 0f), end = Offset(x + w, size.height * .32f)), blendMode = BlendMode.SrcAtop)
    }
}

// ---------- Дві фотографії під одним склом ----------

/** Два знімки один на одному; межа під пальцем відкриває то один, то інший, посередині ледь фіксується. Двома пальцями — збільшити обидва разом. */
@Composable
fun CompareScreen(a: Msg, b: Msg, secure: Boolean, onClose: () -> Unit) {
    val view = LocalView.current
    var cut by remember { mutableFloatStateOf(.5f) }; val zoom = rememberZoom()
    var wide by remember { mutableFloatStateOf(1f) }
    fun to(x: Float) { val v = x.coerceIn(.02f, .98f); val snap = abs(v - .5f) < .031f; if (snap && cut != .5f) Haptic.tick(view); cut = if (snap) .5f else v }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit)) {
        HideWhenLocked()
        NightBars()
        Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { wide = it.width.toFloat().coerceAtLeast(1f) }
            .zoomGestures(zoom, shared = true)) {
            @Composable fun shot(m: Msg, clip: Modifier) = AsyncImage(File(m.localPath!!), null, contentScale = ContentScale.Fit, onSuccess = { zoom.pic = it.painter.intrinsicSize },
                modifier = Modifier.fillMaxSize().then(clip).zoomLayer(zoom))
            shot(b, Modifier)
            shot(a, Modifier.drawWithContent { clipRect(right = size.width * cut) { drawRect(Color.Black); this@drawWithContent.drawContent() } })
            Box(Modifier.fillMaxHeight().width(48.dp).offset { IntOffset((wide * cut - 24.dp.toPx()).roundToInt(), 0) }
                .semantics { contentDescription = L("Межа між фотографіями"); progressBarRangeInfo = ProgressBarRangeInfo(cut, 0f..1f, 19); setProgress { to(it); true } }   // TalkBack: гучністю чи свайпом
                .pointerInput(Unit) { awaitEachGesture {
                    val d = awaitFirstDown(); d.consume(); var x = wide * cut
                    while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!e.pressed) break; x = wide * cut + e.position.x - d.position.x; e.consume(); to(x / wide) }
                } }, contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxHeight().width(2.dp).background(Color.White.copy(alpha = .9f)))
                Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) { Icon(Lu.ChevronsLeftRight, null, tint = Color.Black, modifier = Modifier.size(20.dp)) }
            }
            Row(Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Lu.X, L("Закрити"), tint = Color.White) }
                Text(dayLabel(a.ts), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 4.dp)); Text(dayLabel(b.ts), color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(end = 14.dp))
            }
        }
    }
}

// ---------- Світло для одного рядка ----------

/** Де зупинились у довгому повідомленні — щоб повернутися саме туди (доки застосунок відкрито). */
private val readAt = HashMap<String, Int>()

/** Скопіювати не все повідомлення, а частину: код, адресу, одне речення. У самій стрічці довгий дотик зайнятий виділенням повідомлень. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SelectSheet(text: String, onDismiss: () -> Unit, onQuote: ((String) -> Unit)? = null) {
    val c = LocalChat.current; var v by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text)) }
    GlassSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 36.dp)) {
            Text(L("Потримайте слово й тягніть за краї"), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.text.selection.LocalTextSelectionColors provides androidx.compose.foundation.text.selection.TextSelectionColors(c.accent, c.accent.copy(alpha = .35f))) {
                // поле лише для читання, а не SelectionContainer: той не каже, що саме виділено
                androidx.compose.foundation.text.BasicTextField(v, { v = it }, readOnly = true, textStyle = androidx.compose.material3.LocalTextStyle.current.copy(color = c.text, fontSize = 18.sp, lineHeight = 27.sp), modifier = Modifier.fillMaxWidth())
            }
            val part = v.text.substring(v.selection.min.coerceAtMost(v.text.length), v.selection.max.coerceAtMost(v.text.length)).trim()
            if (onQuote != null) BigAction(Lu.Reply, L("Відповісти на виділене"), main = true, modifier = Modifier.padding(top = 20.dp), enabled = part.isNotEmpty()) { onQuote(part) }
        }
    }
}

/** Довге повідомлення на весь екран: смуга світла йде за пальцем біля правого краю й лишається на рядку. */
@Composable
fun ReadScreen(id: String, text: AnnotatedString, secure: Boolean, onClose: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; val dens = LocalDensity.current
    var lay by remember { mutableStateOf<TextLayoutResult?>(null) }
    var line by remember { mutableStateOf(readAt[id] ?: 0) }
    val y = remember { Animatable(0f) }; val sc = rememberScrollState(); var tall by remember { mutableFloatStateOf(0f) }
    fun set(n: Int, l: TextLayoutResult) { val v = n.coerceIn(0, l.lineCount - 1); if (v != line) { line = v; readAt[id] = v; Haptic.tick(view) } }
    LaunchedEffect(line, lay) { val l = lay ?: return@LaunchedEffect; val i = line.coerceIn(0, l.lineCount - 1); val mid = (l.getLineTop(i) + l.getLineBottom(i)) / 2
        launch { if (y.value == 0f) y.snapTo(mid) else y.animateTo(mid, spring(.85f, 420f)) }
        val pad = with(dens) { 90.dp.toPx() }; val at = mid + pad; val see = sc.value + tall
        if (tall > 0f && (at > see - tall * .28f || at < sc.value + tall * .22f)) sc.animateScrollTo((at - tall * .45f).toInt().coerceAtLeast(0), spring(1f, 200f)) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit)) {
        HideWhenLocked()
        Box(Modifier.fillMaxSize().background(c.bg).systemBarsPadding().onSizeChanged { tall = it.height.toFloat() }) {
            Box(Modifier.fillMaxSize().verticalScroll(sc).padding(vertical = 90.dp)) {
                Text(text, color = c.text, fontSize = 20.sp, lineHeight = 31.sp, onTextLayout = { lay = it }, modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 58.dp).drawWithContent {
                    drawContent()
                    val half = 30.dp.toPx(); val soft = 26.dp.toPx(); val dim = c.bg.copy(alpha = .70f); val none = c.bg.copy(alpha = 0f); val m = y.value; val e = 24.dp.toPx(); val w = Size(size.width + e * 2, 0f)
                    drawRect(dim, Offset(-e, 0f), w.copy(height = (m - half - soft).coerceAtLeast(0f))); drawRect(Brush.verticalGradient(listOf(dim, none), m - half - soft, m - half), Offset(-e, m - half - soft), w.copy(height = soft))
                    drawRect(Brush.verticalGradient(listOf(none, dim), m + half, m + half + soft), Offset(-e, m + half), w.copy(height = soft)); drawRect(dim, Offset(-e, m + half + soft), w.copy(height = (size.height - m - half - soft).coerceAtLeast(0f)))
                })
                // смуга для пальця праворуч: сам текст гортається як звичайно
                Box(Modifier.align(Alignment.TopEnd).width(52.dp).then(lay?.let { Modifier.height(with(dens) { it.size.height.toDp() }) } ?: Modifier).semantics { contentDescription = L("Ведіть пальцем, щоб підсвітити рядок") }
                    .pointerInput(lay) { val l = lay ?: return@pointerInput; awaitEachGesture {
                        val d = awaitFirstDown(); d.consume(); set(l.getLineForVerticalPosition(d.position.y), l)
                        while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!e.pressed) break; e.consume(); set(l.getLineForVerticalPosition(e.position.y), l) }
                    } }) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxHeight().width(3.dp).clip(CircleShape).background(c.secondary.copy(alpha = .22f)))
                    Box(Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (y.value - 15.dp.toPx()).roundToInt()) }.size(width = 9.dp, height = 30.dp).clip(CircleShape).background(c.accent))
                }
            }
            Row(Modifier.fillMaxWidth().background(c.bg.copy(alpha = .92f)).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Lu.X, L("Закрити"), tint = c.text) }
                Text(L("Читання"), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 4.dp))
                IconButton({ lay?.let { set(line - 1, it) } }) { Icon(Lu.ChevronUp, L("Попередній рядок"), tint = c.text) }
                IconButton({ lay?.let { set(line + 1, it) } }) { Icon(Lu.ChevronDown, L("Наступний рядок"), tint = c.text) }
            }
        }
    }
}

// ---------- Олівець, який чути ----------

/** Сухий шурхіт графіту під пальцем: гучність і висота — за швидкістю лінії; палець став — тиша. */
class PencilSound {
    private var t: AudioTrack? = null; private var v = 0f; private var at = 0L; private var x = 0f; private var y = 0f
    private val main = android.os.Handler(android.os.Looper.getMainLooper()); private val hush = Runnable { t?.setVolume(0f); v = 0f }
    fun start(px: Float, py: Float) {
        x = px; y = py; at = android.os.SystemClock.uptimeMillis(); v = 0f
        if (!SoundFx.allowed()) return
        t = runCatching {
            AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(grain.size * 2).build().apply { write(grain, 0, grain.size); setLoopPoints(0, grain.size, -1); setVolume(0f); play() }
        }.getOrNull()
    }
    /** Палець перейшов у точку; [dens] — щоб швидкість рахувалась у dp. */
    fun move(px: Float, py: Float, dens: Float) {
        val tr = t ?: return; val now = android.os.SystemClock.uptimeMillis(); if (now - at < 24) return
        val s = hypot(px - x, py - y) / dens / (now - at); x = px; y = py; at = now; v = .67f * v + .33f * (s / 1.75f).coerceIn(0f, 1f)
        tr.setVolume(((.027f + .095f * v) * 1.6f).coerceAtMost(.25f)); runCatching { tr.playbackRate = (RATE * (.56f + .92f * v)).toInt() }
        main.removeCallbacks(hush); main.postDelayed(hush, 70)
    }
    fun stop() { main.removeCallbacks(hush); t?.let { runCatching { it.pause(); it.flush() }; it.release() }; t = null }
    companion object {
        private const val RATE = 32_000
        private val grain by lazy {
            val r = java.util.Random(9); val n = RATE; val fade = RATE / 16; var lo = 0f; var hi = 0f
            val a = FloatArray(n + fade) { i -> val q = r.nextFloat() * 2 - 1; lo += .075f * (q - lo); hi += .51f * (q - hi); (hi - lo) * (.58f + r.nextFloat() * .42f) * (.85f + .15f * kotlin.math.sin(i * .033f)) }
            for (i in 0 until fade) { val k = i / fade.toFloat(); a[i] = a[i] * k + a[n + i] * (1 - k) }   // кінець плавно переходить у початок — стику не чути
            ShortArray(n) { (a[it] * 24_000).toInt().coerceIn(-32767, 32767).toShort() }
        }
    }
}

// ---------- В один голос ----------

/** Двоє написали те саме коротке слово майже одночасно. */
object Unison {
    const val WITHIN = 4_000L
    fun same(a: Msg, b: Msg): Boolean = a.fromMe != b.fromMe && a.type == "text" && b.type == "text" && !a.once && !b.once && a.openAt == 0L && b.openAt == 0L && a.replyTo == null && b.replyTo == null &&
        abs(a.ts - b.ts) <= WITHIN && norm(a.text).let { it.isNotEmpty() && it.length <= 24 && it == norm(b.text) }
    private fun norm(s: String?) = s.orEmpty().trim().lowercase().trimEnd('.', '!', '?', '…', ')').replace(Regex("\\s+"), " ")
}

/** Рух двох бульбашок назустріч і коло між ними. [t] — 0 на місці, 1 — зустрілись; [ring] — 0..1 хвиля. */
class UnisonMove { val t = Animatable(0f); val ring = Animatable(1f)
    suspend fun play(view: android.view.View) {
        t.animateTo(1f, tween(365)); Haptic.confirm(view); LifeSound.play(440f, .48f, .03f, 0f); LifeSound.play(659.25f, .58f, .024f, 0f)
        ring.snapTo(0f); kotlinx.coroutines.coroutineScope { launch { ring.animateTo(1f, tween(550, easing = LinearEasing)) }; kotlinx.coroutines.delay(470); t.animateTo(0f, spring(.63f, 157f)) }
    }
}

fun Modifier.unison(u: UnisonMove, mine: Boolean, last: Boolean, color: Color): Modifier = this
    .then(if (!last) Modifier else Modifier.drawBehind { val k = u.ring.value; if (k < 1f) drawCircle(color.copy(alpha = kotlin.math.sin(k * Math.PI).toFloat() * .72f), 46.dp.toPx() * (.55f + k * 1.05f), Offset(size.width / 2, 0f), style = Stroke(2.dp.toPx())) })
    .graphicsLayer { translationX = (if (mine) -1 else 1) * size.width * .2f * u.t.value; val s = 1f + .04f * u.t.value; scaleX = s; scaleY = s }
