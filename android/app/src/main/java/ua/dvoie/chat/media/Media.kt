package ua.dvoie.chat.media

import kotlinx.coroutines.asCoroutineDispatcher
import ua.dvoie.chat.L

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ua.dvoie.chat.crypto.Crypto
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import kotlin.math.max

object Media {
    fun dir(ctx: Context) = File(ctx.filesDir, "media").apply { mkdirs() }

    data class Info(
        val path: String, val mime: String, val w: Int, val h: Int, val dur: Long,
        val name: String?, val size: Long, val thumb: String?,
    )

    /** Розширення файлу з типу. Тип приходить від співрозмовника — лише літери й цифри (без «/» і «..» у шляху). */
    fun ext(mime: String?, type: String): String = extRaw(mime, type).filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }

    private fun extRaw(mime: String?, type: String): String = when {
        type == "voice" -> if (mime?.contains("ogg") == true) "ogg" else "m4a"
        type == "round" -> "mp4"
        mime == null -> "bin"
        mime == "application/json" -> "json"   // анімований стікер Lottie (каталог стікерів)
        mime == "image/jpeg" -> "jpg"
        mime.startsWith("image/") -> mime.substringAfter('/')
        mime.startsWith("video/") -> mime.substringAfter('/').let { if (it == "quicktime") "mov" else it }
        else -> "bin"
    }

    private fun thumbOf(b: Bitmap): String {
        val w = 48
        val h = max(1, w * b.height / max(1, b.width))
        val s = Bitmap.createScaledBitmap(b, w, h, true)
        val out = ByteArrayOutputStream()
        s.compress(Bitmap.CompressFormat.JPEG, 60, out)
        return Crypto.b64e(out.toByteArray())
    }

    fun displayName(ctx: Context, uri: Uri): String? =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    /** Копіює файл у приватну папку застосунку; фото стискає до 1920 px (якість 82%) — швидко надсилається. */
    fun import(ctx: Context, uri: Uri, id: String, type: String): Info {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri) ?: "application/octet-stream"
        when (type) {
            "image" -> {
                if (mime == "image/gif") {
                    val f = File(dir(ctx), "$id.gif")
                    cr.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.path, o)
                    val b = BitmapFactory.decodeFile(f.path)
                    return Info(f.path, mime, o.outWidth, o.outHeight, 0, null, f.length(), b?.let { thumbOf(it) })
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
                // Економія трафіку: 1280 px і якість 70% (утричі легше); інакше 1920 px і 82%
                val low = ua.dvoie.chat.ui.Prefs.lowData.value
                val maxSide = if (low) 1280 else 1920
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
                var bmp = cr.openInputStream(uri)!!.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: error(L("Не вдалося відкрити фото"))
                val rot = runCatching { cr.openInputStream(uri)!!.use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
                if (rot != 0) {
                    bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
                }
                val big = max(bmp.width, bmp.height)
                if (big > maxSide) {
                    val k = maxSide.toFloat() / big
                    bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
                }
                val f = File(dir(ctx), "$id.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, if (low) 70 else 82, it) }
                return Info(f.path, "image/jpeg", bmp.width, bmp.height, 0, null, f.length(), thumbOf(bmp))
            }
            "video" -> {
                val f = File(dir(ctx), "$id.${ext(mime, type)}")
                cr.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(f.path)
                    var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
                    val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    val frame = r.getFrameAtTime(0)
                    return Info(f.path, mime, w, h, dur, null, f.length(), frame?.let { thumbOf(it) })
                } finally {
                    r.release()
                }
            }
            else -> {
                val name = displayName(ctx, uri) ?: "file"
                val f = File(dir(ctx), "$id.bin")
                cr.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
                return Info(f.path, mime, 0, 0, 0, name, f.length(), null)
            }
        }
    }

    /**
     * Перепакувати відео без перестиснення: лише доріжки зображення й звуку. Геомітки (де знято),
     * модель телефона, дата та інші метадані зникають. Якщо формат не підтримується — false (лишаємо як є).
     */
    fun stripVideo(src: File, out: File): Boolean {
        val ex = android.media.MediaExtractor()
        var mux: android.media.MediaMuxer? = null
        return runCatching {
            ex.setDataSource(src.path)
            val m = android.media.MediaMuxer(out.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { mux = it }
            val map = HashMap<Int, Int>()
            var maxSize = 1 shl 20
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                ex.selectTrack(i)
                map[i] = m.addTrack(f)
                if (f.containsKey(android.media.MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = max(maxSize, f.getInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            if (map.isEmpty()) error("no tracks")
            val rot = MediaMetadataRetriever().let { r ->
                try { r.setDataSource(src.path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0 } finally { r.release() }
            }
            m.setOrientationHint(rot)
            m.start()
            val buf = java.nio.ByteBuffer.allocate(maxSize)
            val info = android.media.MediaCodec.BufferInfo()
            while (true) {
                val t = ex.sampleTrackIndex
                if (t < 0) break
                val size = ex.readSampleData(buf, 0)
                if (size < 0) break
                val key = ex.sampleFlags and android.media.MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, ex.sampleTime, if (key) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                map[t]?.let { m.writeSampleData(it, buf, info) }
                ex.advance()
            }
            m.stop()
            out.length() > 0
        }.getOrDefault(false).also {
            runCatching { mux?.release() }
            runCatching { ex.release() }
        }
    }

    /** Розміри, тривалість і мініатюра відео без копіювання. */
    fun videoMeta(f: File): Info {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            return Info(f.path, "video/mp4", w, h, dur, null, f.length(), r.getFrameAtTime(0)?.let { thumbOf(it) })
        } finally {
            r.release()
        }
    }

    /**
     * Стиснення відео як у Telegram: коротка сторона до 720p, H.264 ~2,5 Мбіт/с, апаратний кодек.
     * Повертає false, якщо стиснути не вдалося (тоді надсилаємо оригінал).
     */
    suspend fun compressVideo(ctx: Context, src: File, out: File, w: Int, h: Int, onProgress: (Float) -> Unit,
                              side: Int = 720, bitrate: Int = 1_500_000): Boolean =
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
                val shortSide = minOf(w, h).coerceAtLeast(1)
                val k = side.toFloat() / shortSide
                fun even(v: Float) = (v.toInt() / 2) * 2
                val tw = even(w * minOf(k, 1f))
                val th = even(h * minOf(k, 1f))
                val tr = androidx.media3.transformer.Transformer.Builder(ctx)
                    .setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
                    .setAudioMimeType(androidx.media3.common.MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(
                        androidx.media3.transformer.DefaultEncoderFactory.Builder(ctx)
                            .setRequestedVideoEncoderSettings(androidx.media3.transformer.VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                            .setEnableFallback(true).build()
                    )
                    .addListener(object : androidx.media3.transformer.Transformer.Listener {
                        override fun onCompleted(c: androidx.media3.transformer.Composition, r: androidx.media3.transformer.ExportResult) {
                            if (cont.isActive) cont.resumeWith(Result.success(true))
                        }
                        override fun onError(c: androidx.media3.transformer.Composition, r: androidx.media3.transformer.ExportResult, e: androidx.media3.transformer.ExportException) {
                            if (cont.isActive) cont.resumeWith(Result.success(false))
                        }
                    }).build()
                val effects = androidx.media3.transformer.Effects(
                    emptyList(),
                    if (k < 1f) listOf(androidx.media3.effect.Presentation.createForWidthAndHeight(tw, th, androidx.media3.effect.Presentation.LAYOUT_SCALE_TO_FIT)) else emptyList()
                )
                val item = androidx.media3.transformer.EditedMediaItem.Builder(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(src)))
                    .setEffects(effects).build()
                tr.start(item, out.path)
                val holder = androidx.media3.transformer.ProgressHolder()
                val handler = android.os.Handler(android.os.Looper.getMainLooper())
                val poll = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        if (tr.getProgress(holder) == androidx.media3.transformer.Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                        handler.postDelayed(this, 250)
                    }
                }
                handler.post(poll)
                // Скасування приходить з потоку того, хто скасовує (фоновий робітник), а Transformer приймає виклики лише
                // з головного потоку — інакше виняток в обробнику валить застосунок (diag 18–19.12, 2.18.1)
                cont.invokeOnCancellation {
                    handler.removeCallbacks(poll)
                    handler.post { runCatching { tr.cancel() } }
                }
            }
        }

    /** Зберегти фото/відео в галерею телефона (папка Dvoie). */
    fun saveToGallery(ctx: Context, path: String, mime: String, video: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val name = "Dvoie_${System.currentTimeMillis()}.${File(path).extension}"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Dvoie"
            )
        }
        val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = ctx.contentResolver.insert(coll, values) ?: return false
        ctx.contentResolver.openOutputStream(uri)?.use { o -> FileInputStream(path).use { it.copyTo(o) } }
        return true
    }
}

/** Запис голосових повідомлень (AAC, як у Telegram). */
class VoiceRecorder(private val ctx: Context) {
    @Volatile private var rec: MediaRecorder? = null
    @Volatile var file: File? = null
        private set
    @Volatile private var started = 0L

    fun start(id: String) { MediaFocus.recording(); open(id) }

    // Увімкнути й зупинити мікрофон — це чекати на систему до 200 мс. У потоці екрана це завмирання, тож чат користується цими трьома:
    // усе йде по черзі в окремому потоці, відповідь — у головному.
    /** Почати запис; [onReady] — мікрофон уже пише (null) або не ввімкнувся. */
    fun begin(id: String, onReady: (Exception?) -> Unit) {
        MediaFocus.recording()
        started = System.currentTimeMillis(); pausedTotal = 0; pausedAt = 0
        lane.execute {
            file = null
            val e = try { open(id); null } catch (e: Exception) { e }
            main.post { if (e != null) MediaFocus.release("rec"); onReady(e) }
        }
    }

    /** Закінчити; [onDone] — тривалість (−1, якщо запис не вдався) і файл. */
    fun finish(onDone: (Long, File?) -> Unit) {
        MediaFocus.release("rec")
        lane.execute { val dur = halt(); val f = file; file = null; main.post { onDone(dur, f) } }
    }

    fun drop() {
        MediaFocus.release("rec")
        lane.execute { halt(); file?.delete(); file = null }
    }

    private companion object {
        val lane: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "voice-rec").apply { isDaemon = true } }
        val laneCtx = lane.asCoroutineDispatcher()
        val main = android.os.Handler(android.os.Looper.getMainLooper())
    }

    private fun open(id: String) {
        // Opus (як у Telegram): утричі легший за AAC за тієї ж якості голосу.
        val opus = Build.VERSION.SDK_INT >= 29
        val f = File(Media.dir(ctx), if (opus) "$id.ogg" else "$id.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC) // звичайний мікрофон: гучніше, ніж «телефонний» режим
        if (opus) {
            r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            r.setAudioSamplingRate(48000)
            // Opus 24 кбіт/с — для голосу без втрат на слух; в економії трафіку 14 кбіт/с — розбірливо й удвічі легше
            r.setAudioEncodingBitRate(if (ua.dvoie.chat.ui.Prefs.lowData.value) 14000 else 24000)
        } else {
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(48000)
        }
        r.setOutputFile(f.path)
        try {
            r.prepare()
            r.start()
        } catch (e: Exception) {
            runCatching { r.release() }; f.delete()
            throw e
        }
        rec = r
        file = f
        started = System.currentTimeMillis()
        pausedTotal = 0; pausedAt = 0
    }

    @Volatile private var pausedTotal = 0L
    @Volatile private var pausedAt = 0L
    val paused get() = pausedAt > 0

    /** Тривалість без пауз. */
    fun elapsed(): Long = System.currentTimeMillis() - started - pausedTotal - (if (pausedAt > 0) System.currentTimeMillis() - pausedAt else 0)

    fun pause() { val r = rec ?: return; if (pausedAt == 0L) runCatching { r.pause(); pausedAt = System.currentTimeMillis() } }
    fun resume() { val r = rec ?: return; if (pausedAt > 0) runCatching { r.resume(); pausedTotal += System.currentTimeMillis() - pausedAt; pausedAt = 0 } }

    /** Повертає тривалість у мс або -1, якщо запис не вдався. */
    fun stop(): Long { if (rec != null) MediaFocus.release("rec"); return halt() }

    private fun halt(): Long {
        val r = rec ?: return -1
        rec = null
        val dur = elapsed()
        return try {
            if (pausedAt > 0) runCatching { r.resume() }
            r.stop(); r.release()
            dur
        } catch (e: Exception) {
            r.release(); file?.delete(); -1
        }
    }

    fun cancel() {
        stop()
        file?.delete()
        file = null
    }

    /** Гучність зараз. Теж питання до системи (десятки мілісекунд, 12 разів на секунду) — не в потоці екрана. */
    suspend fun level(): Int = kotlinx.coroutines.withContext(laneCtx) { amplitude() }

    fun amplitude(): Int = try { rec?.maxAmplitude ?: 0 } catch (e: Exception) { 0 }
}

/**
 * Один плеєр на весь застосунок для голосових: швидкість, перемотування, автовідтворення наступного,
 * міні-плеєр (грає далі після виходу з чату), біля вуха — розмовний динамік і згасання екрана.
 */
object AudioPlayer {
    data class State(
        val id: String? = null, val playing: Boolean = false, val posMs: Long = 0, val progress: Float = 0f,
        val title: String = "", val chatId: String? = null, val durMs: Long = 0, val earpiece: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val _speed = MutableStateFlow(1f)
    val speed = _speed.asStateFlow()
    private var mp: MediaPlayer? = null
    private var path: String? = null
    private var ticker: Job? = null
    private val scope = ua.dvoie.chat.data.safeScope("audio", Dispatchers.Main)
    private var app: Context? = null
    private var sensor: android.hardware.SensorEventListener? = null
    private var wake: android.os.PowerManager.WakeLock? = null

    /** Повертає наступне голосове (id, шлях) після завершеного — для автовідтворення. */
    var next: (suspend (String) -> Pair<String, String>?)? = null
    var onStart: ((String) -> Unit)? = null

    fun init(ctx: Context) { app = ctx.applicationContext }

    fun cycleSpeed() {
        _speed.value = when (_speed.value) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        mp?.let { p -> if (p.isPlaying) runCatching { p.playbackParams = p.playbackParams.setSpeed(_speed.value) } }
    }

    fun toggle(id: String, path: String, title: String = "", chatId: String? = null) {
        val s = _state.value
        val p = mp
        if (s.id == id && p != null) {
            val ok = runCatching {
                if (p.isPlaying) { p.pause(); _state.value = s.copy(playing = false); stopSensor() }
                else { MediaFocus.take("voice"); p.start(); _state.value = s.copy(playing = true); tick(); startSensor() }
            }.isSuccess
            if (!ok) stop()
            return
        }
        play(id, path, 0f, title, chatId)
    }

    fun resume() {
        val p = mp ?: return
        MediaFocus.take("voice")
        runCatching {
            if (!p.isPlaying) { runCatching { p.playbackParams = p.playbackParams.setSpeed(_speed.value) }; p.start(); _state.value = _state.value.copy(playing = true); tick(); startSensor() }
        }.onFailure { stop() }
    }

    fun pause() {
        val p = mp ?: return
        runCatching { if (p.isPlaying) { p.pause(); _state.value = _state.value.copy(playing = false); stopSensor() } }.onFailure { stop() }
    }

    /** Перемотати (0..1). Якщо грає інше — почати це голосове з цього місця. */
    fun seek(id: String, path: String, fraction: Float, title: String = "", chatId: String? = null) {
        val p = mp
        if (_state.value.id == id && p != null) {
            runCatching {
                p.seekTo((p.duration * fraction).toInt())
                if (!p.isPlaying) { p.start(); _state.value = _state.value.copy(playing = true); startSensor() }
                tick()
            }.onFailure { stop() }
        } else play(id, path, fraction, title, chatId)
    }

    private fun create(path: String, earpiece: Boolean): MediaPlayer {
        val n = MediaPlayer()
        n.setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(if (earpiece) android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION else android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()
        )
        n.setDataSource(path)
        n.prepare()
        // Підсилення голосових (+8 дБ): записи з телефонів часто тихі.
        runCatching { loud?.release(); loud = android.media.audiofx.LoudnessEnhancer(n.audioSessionId).apply { setTargetGain(800); enabled = true } }
        return n
    }
    private var loud: android.media.audiofx.LoudnessEnhancer? = null

    private fun play(id: String, path: String, from: Float, title: String, chatId: String?) {
        stop()
        // Пошкоджений чи недокачаний файл не має валити застосунок — просто кажемо, що не відтворюється
        val n = try { create(path, earpiece = false) } catch (e: Exception) {
            val c = app
            if (c != null) android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(c, L("Не вдалося відтворити голосове"), android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        n.setOnCompletionListener { onDone(id, title, chatId) }
        if (from > 0f) n.seekTo((n.duration * from).toInt())
        runCatching { n.playbackParams = n.playbackParams.setSpeed(_speed.value) }
        n.start()
        mp = n
        this.path = path
        MediaFocus.take("voice")
        _state.value = State(id, true, 0, from, title, chatId, n.duration.toLong())
        onStart?.invoke(id)
        tick()
        startSensor()
    }

    private fun onDone(id: String, title: String, chatId: String?) {
        stop()
        val nx = next ?: return
        scope.launch { nx(id)?.let { (nid, npath) -> play(nid, npath, 0f, title, chatId) } }
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val p = mp ?: break
                val playing = runCatching { p.isPlaying }.getOrDefault(false)
                if (!playing) break
                runCatching {
                    val d = max(1, p.duration)
                    _state.value = _state.value.copy(posMs = p.currentPosition.toLong(), progress = p.currentPosition / d.toFloat())
                }
                delay(80)
            }
        }
    }

    // ---------- Біля вуха: розмовний динамік + згасання екрана ----------

    private fun startSensor() {
        val ctx = app ?: return
        if (sensor != null) return
        val sm = ctx.getSystemService(android.hardware.SensorManager::class.java) ?: return
        val prox = sm.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY) ?: return
        val l = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val near = e.values[0] < minOf(5f, prox.maximumRange)
                if (near != _state.value.earpiece) runCatching { switchRoute(near) }.onFailure { stop() }
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
        }
        sm.registerListener(l, prox, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
        sensor = l
    }

    private fun stopSensor() {
        val ctx = app ?: return
        sensor?.let { ctx.getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(it) }
        sensor = null
        releaseWake()
    }

    private fun switchRoute(ear: Boolean) {
        val ctx = app ?: return
        val p = mp ?: return
        val pth = path ?: return
        val s = _state.value
        val pos = p.currentPosition
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        if (ear) {
            // Підніс до вуха: тихий розмовний динамік, екран гасне.
            p.release()
            am.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION") am.isSpeakerphoneOn = false
            val n = create(pth, earpiece = true)
            n.setOnCompletionListener { onDone(s.id ?: "", s.title, s.chatId) }
            n.seekTo(pos)
            runCatching { n.playbackParams = n.playbackParams.setSpeed(_speed.value) }
            n.start()
            mp = n
            val pm = ctx.getSystemService(android.os.PowerManager::class.java)
            if (pm.isWakeLockLevelSupported(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) && wake == null) {
                wake = pm.newWakeLock(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "dvoie:ear").also { it.acquire(30 * 60_000L) }
            }
            _state.value = s.copy(earpiece = true, playing = true)
            tick()
        } else {
            // Відвів від вуха — пауза (щоб не загриміло на всю кімнату).
            p.pause()
            am.mode = android.media.AudioManager.MODE_NORMAL
            releaseWake()
            _state.value = s.copy(earpiece = false, playing = false)
            mp?.release()
            val n = create(pth, earpiece = false)
            n.setOnCompletionListener { onDone(s.id ?: "", s.title, s.chatId) }
            n.seekTo(pos)
            mp = n
            stopSensor()
        }
    }

    private fun releaseWake() { wake?.let { if (it.isHeld) it.release() }; wake = null }

    fun stop() {
        ticker?.cancel()
        stopSensor()
        runCatching { loud?.release() }; loud = null
        MediaFocus.release("voice")
        mp?.release()
        mp = null
        path = null
        app?.getSystemService(android.media.AudioManager::class.java)?.let { if (it.mode == android.media.AudioManager.MODE_IN_COMMUNICATION && _state.value.earpiece) it.mode = android.media.AudioManager.MODE_NORMAL }
        _state.value = State()
    }
}
/**
 * Спільний «фокус звуку»: щойно щось починає грати (голосове, кружечок зі звуком, відео),
 * усе інше в застосунку стає на паузу; заодно просимо Android пригасити інші застосунки (музику, YouTube).
 */
object MediaFocus {
    private val _owner = MutableStateFlow<String?>(null)
    val owner = _owner.asStateFlow()
    private var app: Context? = null
    private var req: android.media.AudioFocusRequest? = null

    fun init(ctx: Context) { app = ctx.applicationContext }

    fun take(who: String) {
        _owner.value = who
        val am = app?.getSystemService(android.media.AudioManager::class.java) ?: return
        if (req == null) {
            req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener { ch -> if (ch == android.media.AudioManager.AUDIOFOCUS_LOSS || ch == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) { AudioPlayer.pause(); runCatching { RoundPlayer.pause() }; _owner.value = "external" } }
                .build()
        }
        runCatching { am.requestAudioFocus(req!!) }
    }

    /** Починаємо запис (голосове чи кружечок) — усе, що грає, змовкає: і голосові, і кружечки. */
    fun recording() {
        runCatching { AudioPlayer.pause() }
        runCatching { RoundPlayer.stop() }
        take("rec")
    }

    fun release(who: String) {
        if (_owner.value != who) return
        _owner.value = null
        val am = app?.getSystemService(android.media.AudioManager::class.java) ?: return
        req?.let { runCatching { am.abandonAudioFocusRequest(it) } }
    }
}