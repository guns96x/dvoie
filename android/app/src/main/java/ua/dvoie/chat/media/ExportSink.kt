package ua.dvoie.chat.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Куди ChatExport складає файли: папка на телефоні або один ZIP (щоб поділитися). */
interface ExportSink {
    /** Записати файл [path] («Фото/а.jpg»); повертає шлях, під яким він справді ліг. */
    fun put(path: String, time: Long, write: (OutputStream) -> Unit): String
    fun finish() {}
    /** Перервали чи не вдалося — прибрати все, що вже записали. */
    fun abort()
}

class ZipSink(private val out: File) : ExportSink {
    private val zip = ZipOutputStream(out.outputStream().buffered(1 shl 16)).apply { setLevel(1) }   // фото й відео вже стиснені
    override fun put(path: String, time: Long, write: (OutputStream) -> Unit): String {
        zip.putNextEntry(ZipEntry(path).also { it.time = time })
        write(object : java.io.FilterOutputStream(zip) {
            override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
            override fun close() = flush()
        })
        zip.closeEntry()
        return path
    }
    override fun finish() = zip.close()
    override fun abort() { runCatching { zip.close() }; out.delete() }
}

/** Завантаження/Dvoie/<назва>/… — звичайна папка, яку бачить «Файли» та будь-який застосунок. */
class FolderSink(private val ctx: Context, name: String) : ExportSink {
    /** Справжня назва: така папка вже є — «… (2)». */
    val name: String
    private val mine = ArrayList<Uri>()
    private var legacy: File? = null

    init {
        var n = name; var i = 2
        while (exists(n)) n = "$name (${i++})"
        this.name = n
        if (Build.VERSION.SDK_INT < 29) legacy = File(root(), n).apply { mkdirs() }
    }

    @Suppress("DEPRECATION")
    private fun root() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Dvoie")

    private fun exists(n: String): Boolean {
        if (File(root(), n).exists()) return true
        if (Build.VERSION.SDK_INT < 29) return false
        return ctx.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR substr(${MediaStore.MediaColumns.RELATIVE_PATH}, 1, ?) = ?",
            arrayOf("Download/Dvoie/$n/", "${"Download/Dvoie/$n/".length}", "Download/Dvoie/$n/"), null)?.use { it.count > 0 } ?: false
    }

    override fun put(path: String, time: Long, write: (OutputStream) -> Unit): String {
        val dir = path.substringBeforeLast('/', ""); val file = path.substringAfterLast('/')
        legacy?.let { base ->
            val f = File(File(base, dir).apply { mkdirs() }, file)
            f.outputStream().use(write); f.setLastModified(time)
            return path
        }
        // тип — за розширенням імені: не збігаються — система дописала б своє розширення, і посилання зі сторінки зламались би
        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Dvoie/$name/" + if (dir.isEmpty()) "" else "$dir/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw java.io.IOException("insert failed")
        mine += uri
        (cr.openOutputStream(uri) ?: throw java.io.IOException("open failed")).use(write)
        cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        val real = cr.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: file
        return if (dir.isEmpty()) real else "$dir/$real"
    }

    override fun abort() {
        mine.forEach { runCatching { ctx.contentResolver.delete(it, null, null) } }
        legacy?.deleteRecursively()
    }

    /** Адреса останнього записаного файлу — сторінки чату. */
    fun lastUri(path: String): Uri? = legacy?.let { runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(it, path)) }.getOrNull() } ?: mine.lastOrNull()

    companion object {
        /** Відкрити папку в «Файлах» телефона; не вміє — показуємо «Завантаження». */
        fun open(ctx: Context, name: String) {
            val doc = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/Dvoie/$name")
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(doc, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }.onFailure {
                runCatching { ctx.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}
