package ua.dvoie.chat.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo.logError
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Найлегша копія голосового, відео чи фото: щоб дійшла навіть на «E» або мережею Dvoie без інтернету (ідея власника, 22.12.2026).
 * Оригінал лишається у відправника й досилається, коли зв'язок покращиться ([ua.dvoie.chat.data.Repo.sendClear]).
 */
object Lite {
    /** Мережею Dvoie: сам файл; у конверті він росте в 2,4 раза. */
    const val MESH = 24_000L
    /** Поганим інтернетом: одним повідомленням, без сховища. */
    const val SLOW = 160_000L
    private const val AMR = "audio/3gpp"

    class Copy(val file: File, val mime: String, val w: Int, val h: Int)

    fun can(type: String) = type in setOf("voice", "video", "round", "image")

    /** Копія не більша за [max] байтів або null: легше вже не зробити чи й так мала. */
    suspend fun make(ctx: Context, m: Msg, max: Long): Copy? = withContext(Dispatchers.IO) {
        val src = m.localPath?.let { File(it) }?.takeIf { it.length() > max / 4 } ?: return@withContext null
        val dir = File(ctx.cacheDir, "lite").apply { mkdirs() }
        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }?.forEach { it.delete() }
        try {
            when (m.type) {
                // задовге й найтихішою швидкістю не вміститься — не розгортаємо: година голосу в пам'яті — понад 100 МБ, застосунок падав би
                "voice" -> File(dir, "${m.id}.amr").let { f -> if (rate(m.durationMs, max) != null && voice(src, f, max)) Copy(f, "audio/amr", 0, 0) else null }
                "image" -> photo(src, File(dir, "${m.id}.webp"), max)
                else -> video(ctx, m, src, File(dir, "${m.id}.mp4"), max)
            }?.takeIf { it.file.length() in 1..max && it.file.length() < src.length() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { logError("lite:${m.type}", e); null }
    }

    /** Байтів на 20 мс (разом із заголовком) для кожної швидкості AMR — від найчіткішої, яку ще є сенс слати. */
    private val RATES = listOf(7400 to 20, 6700 to 18, 5900 to 16, 5150 to 14, 4750 to 13)
    /** Найкраща швидкість, за якої [ms] голосу вміщаються в [max] байтів; null — задовге. */
    internal fun rate(ms: Long, max: Long): Int? = RATES.firstOrNull { (_, b) -> (ms / 20 + 2) * b + 6 <= max }?.first

    private fun voice(src: File, out: File, max: Long): Boolean {
        val pcm = pcm8k(src, max * 160 / RATES.last().second) ?: return false
        val bps = rate(pcm.size / 8L, max) ?: return false
        val enc = MediaCodec.createEncoderByType(AMR)
        try {
            enc.configure(MediaFormat.createAudioFormat(AMR, 8000, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, bps) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val info = MediaCodec.BufferInfo(); var at = 0; var fed = false; val until = System.currentTimeMillis() + 60_000
            out.outputStream().buffered().use { o ->
                o.write("#!AMR\n".toByteArray())
                while (System.currentTimeMillis() < until) {
                    if (!fed) enc.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                        val b = enc.getInputBuffer(i)!!; val n = minOf(b.remaining() / 2, pcm.size - at); val t = at * 1_000_000L / 8000
                        for (k in 0 until n) { val s = pcm[at + k].toInt(); b.put((s and 0xff).toByte()); b.put((s shr 8).toByte()) }
                        at += n; fed = at >= pcm.size
                        enc.queueInputBuffer(i, 0, n * 2, t, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    }
                    val i = enc.dequeueOutputBuffer(info, 10_000)
                    if (i >= 0) {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val a = ByteArray(info.size); enc.getOutputBuffer(i)!!.apply { position(info.offset); get(a) }; o.write(a) }
                        enc.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    }
                }
            }
            return false
        } finally { runCatching { enc.stop() }; enc.release() }
    }

    /** Звук файла — моно 8 кГц (саме такий бере AMR). Довший за [most] відліків — null: тривалість у повідомленні могла бути хибна. */
    private fun pcm8k(src: File, most: Long): ShortArray? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src.path)
            val t = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(t); val f = ex.getTrackFormat(t)
            val dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            try {
                dec.configure(f, null, null, 0); dec.start()
                val down = Down(); var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val info = MediaCodec.BufferInfo(); var fed = false; val until = System.currentTimeMillis() + 60_000
                while (System.currentTimeMillis() < until) {
                    if (!fed) dec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) { fed = true; dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                        else { dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                    val i = dec.dequeueOutputBuffer(info, 10_000)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = dec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                    if (i >= 0) {
                        val s = dec.getOutputBuffer(i)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        while (s.remaining() >= ch) { var v = 0; repeat(ch) { v += s.get() }; down.add(v / ch, rate) }
                        dec.releaseOutputBuffer(i, false); if (down.size > most) return null
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return down.done()
                    }
                }
                return null
            } finally { runCatching { dec.stop() }; dec.release() }
        } finally { ex.release() }
    }

    /** Зменшення частоти до 8 кГц усередненням сусідніх відліків — заразом і прибирає свист вищих частот. */
    internal class Down {
        private var out = ShortArray(16_000); private var n = 0; private var sum = 0L; private var cnt = 0; private var phase = 0L
        fun add(v: Int, rate: Int) {
            sum += v; cnt++; phase += 8000
            while (phase >= rate) { phase -= rate; if (n == out.size) out = out.copyOf(n * 2); out[n++] = (if (cnt > 0) sum / cnt else 0L).toInt().coerceIn(-32768, 32767).toShort(); if (phase < rate) { sum = 0; cnt = 0 } }
        }
        val size get() = n
        fun done(): ShortArray = out.copyOf(n)
    }

    private fun photo(src: File, out: File, max: Long): Copy? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(src.path, o)
        val big = maxOf(o.outWidth, o.outHeight); if (big <= 0) return null
        val b = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((big / 960).coerceAtLeast(1)) }) ?: return null
        @Suppress("DEPRECATION") val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        for (side in listOf(960, 720, 540, 400, 300)) {
            val k = minOf(1f, side.toFloat() / maxOf(b.width, b.height)); val s = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
            for (q in listOf(45, 28)) { val a = ByteArrayOutputStream().also { s.compress(fmt, q, it) }.toByteArray(); if (a.size <= max) { out.writeBytes(a); return Copy(out, "image/webp", s.width, s.height) } }
        }
        return null
    }

    private suspend fun video(ctx: Context, m: Msg, src: File, out: File, max: Long): Copy? {
        val sec = m.durationMs / 1000f; if (sec < 0.5f || m.width <= 0 || m.height <= 0) return null
        // звук 12 кбіт/с, решта — картинці; менше за 24 — самі плями, такого не шлемо
        val total = max * 8 * 0.85f / sec; val pic = (total - 12_000).toInt().coerceAtMost(110_000); if (pic < 24_000) return null
        out.delete()
        if (!Media.compressVideo(ctx, src, out, m.width, m.height, {}, side = if (pic < 50_000) 144 else 192, bitrate = pic, audio = 12_000, fps = if (pic < 50_000) 8f else 12f)) return null
        val i = Media.videoMeta(out); return Copy(out, "video/mp4", i.w, i.h)
    }
}
