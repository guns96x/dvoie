package ua.dvoie.chat.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.ui.stickerSrc
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Збереження виділених повідомлень — у папку «Завантаження/Dvoie/<назва>» (12.12, власник: папка, а не архів) або одним ZIP,
 * щоб поділитися ([ExportSink]). Без шифрування — людина сама вирішує, куди це покласти:
 *  - «Чат і файли»: «Чат.html» — та сама стрічка бульбашок у кольорах застосунку (ChatHtml) + папки з файлами;
 *  - «Лише файли»: файли по папках (Фото, Відео, Кружечки…), а тексти — у «Повідомлення.txt».
 * Одноразове й запечатані капсули сюди не потрапляють ніколи.
 */
object ChatExport {
    /** [skipped] — файли, яких немає на телефоні (не завантажені чи видалені). */
    class Result(val files: Int, val skipped: Int, val page: String?)

    /** Збережений файл. [preview] — зменшене фото просто в HTML: видно навіть там, де сусідні папки не відкриваються
     *  (браузер телефона показує саму сторінку, без доступу до папок); [data] — голосове цілком, із тієї ж причини. */
    class Ref(val path: String, val preview: String? = null, val data: String? = null)

    private const val PREVIEW_SIDE = 1080
    private const val PREVIEW_BUDGET = 24L * 1024 * 1024   // більше — браузер телефона захлинеться; решта фото — з папки

    fun canExport(m: Msg) = !m.once && !m.deleted && m.openAt <= System.currentTimeMillis()

    internal fun dir(ctx: Context) = File(ctx.cacheDir, "export").apply { mkdirs() }

    /** Прибрати готові архіви: це незашифрована копія переписки. [olderThan] — не чіпати свіжі (їх ще може читати інший застосунок). */
    fun cleanup(ctx: Context, olderThan: Long = 0) {
        val edge = System.currentTimeMillis() - olderThan
        File(ctx.cacheDir, "export").listFiles()?.forEach { if (it.lastModified() <= edge) it.deleteRecursively() }
    }

    fun shareUri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    internal fun localFile(m: Msg): File? =
        m.localPath?.takeIf { m.dl == 0 && m.type in setOf("image", "video", "round", "voice", "file", "sticker") }?.let(::File)
            // Перерваний запис може залишити порожній файл. Для документа нуль байтів допустимий.
            ?.takeIf { it.isFile && (m.type == "file" || it.length() > 0L) }

    internal fun expectsFile(m: Msg) = m.type in setOf("image", "video", "round", "voice", "file")

    private fun folder(m: Msg) = when (m.type) {
        "image" -> L("Фото"); "video" -> L("Відео"); "round" -> L("Кружечки")
        "voice" -> L("Голосові"); "sticker" -> L("Стікери"); else -> L("Файли")
    }

    /** Скільки місця треба (для перевірки перед пакуванням). */
    fun sizeOf(msgs: List<Msg>) = msgs.filter(::canExport).sumOf { localFile(it)?.length() ?: 0L }

    fun noSpace(ctx: Context, msgs: List<Msg>) = ctx.cacheDir.usableSpace < sizeOf(msgs) + 50L * 1024 * 1024

    /** Назва папки за замовчуванням: «Оксана 2026-12-12». */
    fun defaultName(chat: Chat?) = safeName(chat?.realName ?: "").ifBlank { L("Чат") } + " " + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** Кожен архів — у своїй теці: попередній ще може читати інший застосунок, а за тією ж адресою він отримав би вже новий. */
    fun zipFile(ctx: Context, name: String): File {
        cleanup(ctx, 3_600_000L)
        return File(File(dir(ctx), System.nanoTime().toString(36)).apply { mkdirs() }, "Dvoie " + safeName(name).ifBlank { L("Чат") } + ".zip")
    }

    /** [msgs] — від старого до нового; [all] — уся стрічка (щоб показати, на що відповідали). [progress] — 0..1. */
    suspend fun build(ctx: Context, sink: ExportSink, chat: Chat?, msgs: List<Msg>, all: Map<String, Msg>, theme: ChatHtml.Theme, html: Boolean,
                      progress: (Float) -> Unit): Result = withContext(Dispatchers.IO) {
        val list = msgs.filter(::canExport)
        val refs = HashMap<String, Ref>()
        val taken = HashSet<String>()
        var budget = PREVIEW_BUDGET
        var files = 0; var skipped = 0
        var page: String? = null
        val total = sizeOf(list).coerceAtLeast(1L)
        var done = 0L
        try {
            for (m in list) {
                coroutineContext.ensureActive()
                val f = localFile(m)
                if (f == null) { if (expectsFile(m)) skipped++; continue }
                val job = coroutineContext
                val path = sink.put(unique(folder(m) + "/" + safeName(SaveToPhone.nameOf(m, f)), taken), m.ts) { o ->
                    f.inputStream().use { i ->
                        val b = ByteArray(1 shl 16)
                        while (true) {
                            job.ensureActive()
                            val n = i.read(b); if (n < 0) break
                            o.write(b, 0, n); done += n; progress((done.toFloat() / total).coerceAtMost(0.98f))
                        }
                    }
                }
                files++
                val pv = if (html && m.type == "image" && budget > 0) preview(f)?.also { budget -= it.length } else null
                val data = if (html && m.type == "voice" && f.length() in 1..1_500_000 && budget > 0)
                    "data:${if (f.extension == "ogg") "audio/ogg" else "audio/mp4"};base64,${Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)}".also { budget -= it.length } else null
                refs[m.id] = Ref(path, pv, data)
            }
            if (html) {
                val photo = chat?.peerPhoto?.let { avatar(ctx, it) }
                val names = if (chat?.isGroup == true) Groups.members(chat).associate { it.uid to it.name.ifEmpty { it.username } } else emptyMap()
                page = sink.put(unique(L("Чат") + ".html", taken), System.currentTimeMillis()) { o ->
                    val w = o.writer(Charsets.UTF_8)
                    ChatHtml.write(w, chat?.realName ?: L("Чат"), photo, chat?.isGroup == true, names, list, all, refs, theme)
                    w.flush()
                }
            } else {
                val txt = plainText(chat, list)
                // позначка UTF-8: інакше старий «Блокнот» показує кирилицю «кракозябрами»
                if (txt.isNotEmpty()) sink.put(unique(L("Повідомлення") + ".txt", taken), System.currentTimeMillis()) { it.write(("\uFEFF" + txt).toByteArray()) }
            }
            sink.finish()
        } catch (e: Throwable) { sink.abort(); throw e }
        progress(1f)
        Result(files, skipped, page)
    }

    /** Чи потрапить текст повідомлення у «Повідомлення.txt». */
    internal fun hasText(m: Msg) = !m.text.isNullOrEmpty() && m.type !in setOf("call", "live", "sys", "sticker", "gif")

    internal fun plainText(chat: Chat?, list: List<Msg>): String {
        val names = if (chat?.isGroup == true) Groups.members(chat).associate { it.uid to it.name.ifEmpty { it.username } } else emptyMap()
        val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US)
        return list.filter(::hasText).joinToString("\r\n\r\n") { m ->
            val who = if (m.fromMe) L("Я") else names[m.sender] ?: chat?.realName ?: L("Співрозмовник")   // «Мама» бачу лише я, а файл може піти далі
            val body = if (m.type == "location") ChatHtml.mapUrl(m.text) ?: "" else ua.dvoie.chat.ui.RichText.plain(m.text!!, hideSpoilers = false)
            "${fmt.format(Date(m.ts))}  $who\r\n${body.replace("\n", "\r\n")}"
        }
    }

    internal fun safeName(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').let { n ->
            if (n.length <= 120) n else n.take(100) + n.substringAfterLast('.', "").take(10).let { if (it.isEmpty()) "" else ".$it" }
        }

    /** Однакові імена — «(2)», «(3)»; без огляду на регістр (Windows їх не розрізняє). */
    internal fun unique(path: String, taken: MutableSet<String>): String {
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.').takeIf { it > slash + 1 } ?: path.length
        var p = path; var i = 2
        while (!taken.add(p.lowercase(Locale.ROOT))) p = "${path.substring(0, dot)} (${i++})${path.substring(dot)}"
        return p
    }

    private fun jpeg(b: Bitmap, q: Int) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
        .let { "data:image/jpeg;base64," + Base64.encodeToString(it, Base64.NO_WRAP) }

    private fun preview(f: File): String? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= PREVIEW_SIDE) s *= 2
        val raw = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        // BitmapFactory не зважає на поворот з EXIF — без цього вертикальні фото лежали б на боці
        val deg = androidx.exifinterface.media.ExifInterface(f).rotationDegrees
        val k = (PREVIEW_SIDE.toFloat() / maxOf(raw.width, raw.height)).coerceAtMost(1f)
        val mx = android.graphics.Matrix().apply { postScale(k, k); postRotate(deg.toFloat()) }
        jpeg(Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, mx, true), 80)
    }.getOrNull()

    private suspend fun avatar(ctx: Context, url: String): String? = withTimeoutOrNull(2_000) {
        runCatching {
            ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(128).allowHardware(false).build()).image?.toBitmap(128, 128)?.let { jpeg(it, 85) }
        }.getOrNull()
    }
}
