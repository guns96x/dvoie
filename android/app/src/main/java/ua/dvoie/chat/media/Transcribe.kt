package ua.dvoie.chat.media

import ua.dvoie.chat.L

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import ua.dvoie.chat.ai.Gemini
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Голосове / кружечок / відео → текст через Gemini (ai/Gemini.kt, ключ людини). Звукову доріжку декодуємо у WAV 16 кГц моно —
 * так Gemini приймає будь-що (Opus, AAC, звук відео). Текст зберігається лише локально — Msg.transcript.
 */
object Transcribe {
    /** Що зараз розпізнається: id повідомлення -> підпис стану. */
    val busy = mutableStateMapOf<String, String>()

    /** Розпізнати й зберегти (згоду й ключ уже перевірив вартовий [ua.dvoie.chat.ui.rememberAiGuard]). */
    fun run(ctx: Context, m: Msg, onError: (String) -> Unit) {
        val path = m.localPath ?: return onError(L("Файл ще не завантажився"))
        if (busy.containsKey(m.id)) return
        busy[m.id] = L("Розшифровую…")
        val app = ctx.applicationContext
        Repo.scope.launch {
            val r = runCatching {
                if (m.durationMs > 10 * 60_000L) error(L("Розшифровую до 10 хвилин"))
                val wav = withContext(Dispatchers.IO) { wav16k(path) }
                Gemini.generate(app, JSONArray()
                    .put(Gemini.text(L("Перепиши дослівно все мовлення з цього аудіо. Мова переважно українська; російські чи англійські слова ") +
                        L("пиши так, як їх сказано. Розстав розділові знаки. Відповідай лише текстом розшифровки, без пояснень і лапок. ") +
                        L("Якщо мовлення немає — відповідай порожнім рядком.")))
                    .put(Gemini.blob("audio/wav", wav)), Gemini.Tier.MAIN)
            }
            busy.remove(m.id)
            r.onSuccess { t ->
                if (t.isBlank()) withContext(Dispatchers.Main) { onError(L("Мовлення не знайдено")) }
                else Repo.dao.setTranscript(m.id, t.trim())
            }.onFailure { e -> withContext(Dispatchers.Main) { onError(e.message ?: L("Не вдалося розшифрувати")) } }
        }
    }

    /** Звукова доріжка будь-якого файлу (голосове Opus/AAC, кружечок, відео) → WAV, 16 кГц, моно, 16 біт. */
    internal fun wav16k(path: String): ByteArray {
        if (!File(path).isFile) error(L("Файл не знайдено"))
        val ex = MediaExtractor(); ex.setDataSource(path)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: run { ex.release(); error(L("У файлі немає звуку")) }
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val mono = ShortArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inDone = false
        try {
            while (true) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    codec.outputFormat.let { f -> rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                } else if (o >= 0) {
                    val buf: ByteBuffer = codec.getOutputBuffer(o)!!
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    val sh = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val frames = sh.remaining() / ch
                    for (f in 0 until frames) { var s = 0; for (k in 0 until ch) s += sh.get(f * ch + k); mono.add((s / ch).toShort()) }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally { runCatching { codec.stop() }; codec.release(); ex.release() }
        val src = mono.toArray()
        if (src.isEmpty()) error(L("У файлі немає звуку"))
        // перетворення частоти лінійною інтерполяцією → 16 кГц
        val outN = (src.size.toLong() * 16000 / rate).toInt()
        val pcm = ByteBuffer.allocate(outN * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outN) {
            val pos = i.toDouble() * rate / 16000
            val a = pos.toInt().coerceAtMost(src.size - 1); val b = (a + 1).coerceAtMost(src.size - 1)
            val t = pos - a
            pcm.putShort((src[a] * (1 - t) + src[b] * t).toInt().toShort())
        }
        val data = pcm.array()
        // заголовок WAV
        val out = ByteArrayOutputStream(44 + data.size)
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + data.size); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1); h.putInt(16000); h.putInt(32000); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(data.size)
        out.write(h.array()); out.write(data)
        return out.toByteArray()
    }

    /** Простий зростаючий масив short без упаковки в об'єкти. */
    private class ShortArrayBuilder {
        private var a = ShortArray(1 shl 16); private var n = 0
        fun add(v: Short) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = v }
        fun toArray() = a.copyOf(n)
    }
}
