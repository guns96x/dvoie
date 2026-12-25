package ua.dvoie.chat.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.L
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Свої набори стікерів: людина робить їх із власних фото й картинок (каталог чужих пакетів прибрано — авторські права,
 * docs/LEGAL.md). Набір — той самий [StickerStore.TgPack] у спільному списку, ім'я з префіксом `my:`, а `url` кожного
 * стікера — шлях до файлу на телефоні (`files/mypacks/<id>/`). Надісланий стікер іде наскрізно зашифрованим файлом
 * (`Repo.sendGif` з локальним шляхом). Поділитися набором — файл `.dvstk` (ZIP: `pack.json` + WebP) звичайним
 * зашифрованим повідомленням; отримувач додає його собі дотиком.
 */
object MyStickers {
    const val EXT = "dvstk"
    const val MIME = "application/x-dvoie-stickers"
    /** Межі: стікер — до 512 px; у наборі — до 120 штук; файл стікера в `.dvstk` — до 1 МБ. */
    const val SIDE = 512
    const val MAX_IN_PACK = 120
    private const val MAX_ENTRY = 1_000_000L

    fun isOwn(name: String?) = name?.startsWith("my:") == true
    private fun root(ctx: Context) = File(ctx.filesDir, "mypacks").apply { mkdirs() }
    private fun dirOf(ctx: Context, name: String) = File(root(ctx), name.removePrefix("my:").filter { it.isLetterOrDigit() || it == '-' })

    fun own(ctx: Context) = StickerStore.packs(ctx).filter { isOwn(it.name) }

    /** Новий порожній набір; повертає його ім'я (`my:<id>`). */
    fun create(ctx: Context, title: String, fixed: String? = null): String {
        val name = fixed ?: ("my:" + UUID.randomUUID().toString())
        dirOf(ctx, name).mkdirs()
        StickerStore.install(ctx, StickerStore.TgPack(name, title.trim().ifEmpty { L("Мої стікери") }, emptyList(), StickerStore.PACK_VERSION))
        return name
    }

    fun rename(ctx: Context, name: String, title: String) {
        val p = StickerStore.packs(ctx).firstOrNull { it.name == name } ?: return
        StickerStore.install(ctx, p.copy(title = title.trim().ifEmpty { p.title }))
    }

    /** Видалити набір разом із файлами (уже надіслані стікери лишаються — у чатах свої копії). */
    fun delete(ctx: Context, name: String) {
        StickerStore.uninstall(ctx, name)
        if (isOwn(name)) dirOf(ctx, name).deleteRecursively()
    }

    fun removeSticker(ctx: Context, name: String, id: String) {
        val p = StickerStore.packs(ctx).firstOrNull { it.name == name } ?: return
        p.stickers.firstOrNull { it.id == id }?.let { File(it.url).delete() }
        StickerStore.install(ctx, p.copy(stickers = p.stickers.filter { it.id != id }))
    }

    /** Додати в набір картинки (фото з галереї, файли). Повертає, скільки додано. */
    suspend fun addUris(ctx: Context, name: String, uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        // спершу файли, тоді один запис у перелік: раніше на кожне фото переписувались усі набори
        append(ctx, name, uris.take(MAX_IN_PACK).mapNotNull { u -> runCatching { decode(ctx, u)?.let { write(ctx, name, it) } }.onFailure { ua.dvoie.chat.data.Log.w("MyStickers", "addUris", it) }.getOrNull() })
    }

    /** Додати готовий файл (отриманий стікер чи фото з чату). */
    suspend fun addFile(ctx: Context, name: String, file: File): Boolean = withContext(Dispatchers.IO) {
        // анімований стікер Lottie — як є (перекодувати в картинку = втратити анімацію)
        if (file.extension == "json") return@withContext runCatching { addLottie(ctx, name, file.readBytes()) }.getOrDefault(false)
        runCatching { decode(ctx, Uri.fromFile(file))?.let { addBitmap(ctx, name, it) } ?: false }
            .onFailure { ua.dvoie.chat.data.Log.w("MyStickers", "addFile", it) }.getOrDefault(false)
    }

    private fun addBitmap(ctx: Context, name: String, src: Bitmap, emoji: String = ""): Boolean = append(ctx, name, listOf(write(ctx, name, src, emoji))) == 1

    /** Записати картинку файлом набору (у перелік — [append]). */
    private fun write(ctx: Context, name: String, src: Bitmap, emoji: String = ""): StickerStore.TgSticker {
        val b = fit(src)
        val id = UUID.randomUUID().toString().take(12)
        val f = File(dirOf(ctx, name).apply { mkdirs() }, "$id.webp")
        f.outputStream().use { b.compress(webp(), 82, it) }
        return StickerStore.TgSticker(id, f.path, "image", emoji, b.width, b.height)
    }

    /** Додати готові стікери в набір; зайве (набір повний, набору вже немає) — файли прибираємо. Повертає, скільки додано. */
    private fun append(ctx: Context, name: String, new: List<StickerStore.TgSticker>): Int = synchronized(StickerStore) {
        val cur = StickerStore.packs(ctx).firstOrNull { it.name == name }
        val fit = if (cur == null) emptyList() else new.take((MAX_IN_PACK - cur.stickers.size).coerceAtLeast(0))
        (new - fit.toSet()).forEach { File(it.url).delete() }
        if (cur != null && fit.isNotEmpty()) StickerStore.install(ctx, cur.copy(stickers = cur.stickers + fit))
        fit.size
    }

    /**
     * Анімований стікер Lottie (каталог, отриманий у чаті, файл набору). JSON від іншої людини перевіряємо й записуємо
     * наново через org.json: лише справжня анімація Lottie (є шари), до 500 КБ.
     */
    fun addLottie(ctx: Context, name: String, bytes: ByteArray, emoji: String = "", id: String = UUID.randomUUID().toString().take(12)): Boolean {
        if (bytes.size > 500_000) return false
        val j = runCatching { JSONObject(bytes.decodeToString()) }.getOrNull() ?: return false
        if (j.optJSONArray("layers") == null || j.optInt("w") <= 0) return false
        val p = StickerStore.packs(ctx).firstOrNull { it.name == name } ?: return false
        if (p.stickers.size >= MAX_IN_PACK) return false
        val f = File(dirOf(ctx, name).apply { mkdirs() }, "$id.json")
        f.writeText(j.toString())
        val cur = StickerStore.packs(ctx).firstOrNull { it.name == name } ?: return false.also { f.delete() }
        StickerStore.install(ctx, cur.copy(stickers = cur.stickers + StickerStore.TgSticker(id, f.path, "lottie", emoji, SIDE, SIDE)))
        return true
    }

    @Suppress("DEPRECATION")
    private fun webp() = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    /** Зменшити до [SIDE] (зі збереженням пропорцій і прозорості) і повернути за EXIF. */
    private fun decode(ctx: Context, uri: Uri): Bitmap? {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // з inJustDecodeBounds decodeStream завжди повертає null — дивимось лише на розміри
        (cr.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= SIDE) s *= 2
        var b = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return null
        val rot = runCatching { cr.openInputStream(uri)!!.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        if (rot != 0) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true)
        return b
    }

    private fun fit(b: Bitmap): Bitmap {
        val k = SIDE.toFloat() / maxOf(b.width, b.height)
        return if (k >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }

    // ---------- Поділитися набором: файл .dvstk ----------

    /** Зібрати набір у файл `.dvstk` (у кеші) — щоб надіслати співрозмовнику. */
    suspend fun export(ctx: Context, name: String): File? = withContext(Dispatchers.IO) {
        val p = StickerStore.packs(ctx).firstOrNull { it.name == name } ?: return@withContext null
        val files = p.stickers.mapNotNull { s -> File(s.url).takeIf { it.isFile }?.let { s to it } }
        if (files.isEmpty()) return@withContext null
        val out = File(ctx.cacheDir, "pack_${System.currentTimeMillis()}.$EXT")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            val arr = JSONArray()
            files.forEachIndexed { i, (s, f) ->
                val fn = "$i." + if (f.extension == "json") "json" else "webp"
                arr.put(JSONObject().put("f", fn).put("e", s.emoji).put("w", s.w).put("h", s.h))
                z.putNextEntry(ZipEntry(fn)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
            z.putNextEntry(ZipEntry("pack.json"))
            z.write(JSONObject().put("format", 1).put("title", p.title).put("stickers", arr).toString().toByteArray())
            z.closeEntry()
        }
        out
    }

    /** Чи це файл набору (за назвою чи типом). */
    fun isPackFile(fileName: String?, mime: String?) = mime == MIME || fileName?.endsWith(".$EXT", true) == true

    /**
     * Додати набір із файлу `.dvstk`. Файл приходить від іншої людини, тож кожну картинку декодуємо й кодуємо наново
     * (ніяких «сирих» файлів і чужих шляхів у ZIP), з межами на розмір і кількість. Повертає назву набору.
     */
    suspend fun import(ctx: Context, file: File): String = withContext(Dispatchers.IO) {
        val blobs = HashMap<String, ByteArray>()
        var meta: JSONObject? = null
        ZipInputStream(file.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name
                if (e.isDirectory || n.contains('/') || n.contains('\\') || n.contains("..")) continue
                val bytes = readLimited(z, if (n == "pack.json") 200_000L else MAX_ENTRY) ?: continue
                if (n == "pack.json") meta = runCatching { JSONObject(bytes.decodeToString()) }.getOrNull()
                else if (blobs.size < MAX_IN_PACK) blobs[n] = bytes
            }
        }
        val m = meta ?: ua.dvoie.chat.data.say(L("Це не набір стікерів Dvoie"))
        val title = m.optString("title").take(64).ifBlank { L("Набір стікерів") }
        val arr = m.optJSONArray("stickers") ?: JSONArray()
        val name = create(ctx, title)
        var added = 0
        for (i in 0 until minOf(arr.length(), MAX_IN_PACK)) {
            val o = arr.optJSONObject(i) ?: continue
            val bytes = blobs[o.optString("f")] ?: continue
            if (o.optString("f").endsWith(".json")) { if (addLottie(ctx, name, bytes, o.optString("e").take(8))) added++; continue }
            val b = runCatching { decodeBytes(bytes) }.getOrNull() ?: continue
            if (addBitmap(ctx, name, b, o.optString("e").take(8))) added++
        }
        if (added == 0) { delete(ctx, name); ua.dvoie.chat.data.say(L("У наборі немає стікерів")) }
        title
    }

    private fun readLimited(z: ZipInputStream, max: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = z.read(buf); if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeBytes(bytes: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= SIDE) s *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    // ---------- Резервна копія ----------

    /** Для копії: опис наборів (назви файлів замість шляхів) і самі файли. */
    fun backupJson(ctx: Context): Pair<JSONArray, List<File>> {
        val files = ArrayList<File>()
        val arr = JSONArray()
        own(ctx).forEach { p ->
            val st = JSONArray()
            p.stickers.forEach { s ->
                val f = File(s.url)
                if (f.isFile) { files += f; st.put(JSONObject().put("f", p.name.removePrefix("my:") + "_" + f.name).put("e", s.emoji).put("w", s.w).put("h", s.h)) }
            }
            arr.put(JSONObject().put("name", p.name).put("title", p.title).put("stickers", st))
        }
        return arr to files
    }

    fun backupEntryName(packName: String, f: File) = "stickers/" + packName.removePrefix("my:") + "_" + f.name

    /** Відновити набори, яких на телефоні ще немає. [file] — вміст запису копії за іменем (без «stickers/»). */
    fun restore(ctx: Context, arr: JSONArray, file: (String) -> ByteArray?): Int {
        val have = StickerStore.packs(ctx).map { it.name }.toSet()
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name")
            if (!isOwn(name) || name in have) continue
            val dir = dirOf(ctx, name).apply { mkdirs() }
            val st = o.optJSONArray("stickers") ?: JSONArray()
            val list = (0 until st.length()).mapNotNull { k ->
                val s = st.getJSONObject(k)
                val fname = s.optString("f").takeIf { it.isNotBlank() && !it.contains('/') && !it.contains("..") } ?: return@mapNotNull null
                val bytes = file(fname) ?: return@mapNotNull null
                val lottie = fname.endsWith(".json")
                val id = fname.substringAfterLast('_').removeSuffix(".webp").removeSuffix(".json")
                val f = File(dir, "$id." + if (lottie) "json" else "webp").apply { writeBytes(bytes) }
                StickerStore.TgSticker(id, f.path, if (lottie) "lottie" else "image", s.optString("e"), s.optInt("w", SIDE), s.optInt("h", SIDE))
            }
            if (list.isEmpty() && st.length() > 0) { dir.deleteRecursively(); continue }   // файлів у копії немає: порожній набір заступив би справжній наступного разу
            StickerStore.install(ctx, StickerStore.TgPack(name, o.optString("title", L("Мої стікери")), list, StickerStore.PACK_VERSION))
            n++
        }
        return n
    }
}

/**
 * Що показувати для стікера в чаті: свій (зашифрований файл) — локальна копія, щойно завантажилась;
 * KLIPY / старі пакети — посилання. Поки свій ще вантажиться — нічого (місце під стікер лишається).
 */
fun ua.dvoie.chat.data.Msg.stickerSrc(): String? = when {
    localPath != null -> localPath.takeIf { dl == 0 }
    mediaKey != null -> null
    else -> remotePath
}
