package ua.dvoie.chat.media

import ua.dvoie.chat.L

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.data.Msg
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Збереження вкладень на телефон — кожне у «свою» стандартну папку, де його знайде будь-який застосунок:
 *  фото → Зображення/Dvoie, відео й кружечки → Фільми/Dvoie, голосові → Записи (Музика)/Dvoie, документи → Завантаження/Dvoie.
 */
object SaveToPhone {
    /** Що з повідомлення можна зберегти (файл уже на телефоні). */
    fun canSave(m: Msg) = m.localPath != null && m.dl == 0 && !m.deleted && !m.once &&
        m.type in setOf("image", "video", "round", "voice", "file") && File(m.localPath).exists()

    private enum class Kind(val dir: String) {
        IMAGE(Environment.DIRECTORY_PICTURES), VIDEO(Environment.DIRECTORY_MOVIES),
        AUDIO(if (Build.VERSION.SDK_INT >= 31) Environment.DIRECTORY_RECORDINGS else Environment.DIRECTORY_MUSIC),
        DOC(Environment.DIRECTORY_DOWNLOADS),
    }

    /** Готовий файл (архів чату) → Завантаження/Dvoie. Не з головного потоку. */
    fun saveDoc(ctx: Context, f: File, mime: String): Boolean =
        save(ctx, Msg("export", "", true, "file", ts = System.currentTimeMillis(), localPath = f.path, mime = mime, fileName = f.name))

    private fun kindOf(m: Msg) = when (m.type) {
        "image" -> Kind.IMAGE
        "video", "round" -> Kind.VIDEO
        "voice" -> Kind.AUDIO
        else -> Kind.DOC
    }

    private fun mimeOf(m: Msg, f: File): String = m.mime ?: when (m.type) {
        "image" -> "image/jpeg"
        "video", "round" -> "video/mp4"
        "voice" -> if (f.extension == "ogg") "audio/ogg" else "audio/mp4"
        else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream"
    }

    internal fun nameOf(m: Msg, f: File): String {
        if (m.type == "file" && !m.fileName.isNullOrBlank()) return m.fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(m.ts))
        val what = when (m.type) { "image" -> L("Фото"); "video" -> L("Відео"); "round" -> L("Кружечок"); "voice" -> L("Голосове"); else -> L("Файл") }
        return "Dvoie_${what}_$stamp.${f.extension.ifEmpty { "bin" }}"
    }

    /** До Android 10 запис у спільні папки потребує дозволу. */
    fun needsPermission(ctx: Context) = Build.VERSION.SDK_INT < 29 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    /** Зберегти одне вкладення. Повертає true, якщо вдалося. Викликати не з головного потоку. */
    fun save(ctx: Context, m: Msg): Boolean = runCatching {
        val src = File(m.localPath ?: return false)
        if (!src.exists()) return false
        val kind = kindOf(m)
        val mime = mimeOf(m, src)
        val name = nameOf(m, src)
        if (Build.VERSION.SDK_INT >= 29) {
            val coll = when (kind) {
                Kind.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                Kind.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                Kind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                Kind.DOC -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, kind.dir + "/Dvoie")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val cr = ctx.contentResolver
            val uri = cr.insert(coll, values) ?: return false
            try {
                cr.openOutputStream(uri)!!.use { o -> src.inputStream().use { it.copyTo(o) } }
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                cr.delete(uri, null, null); throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(kind.dir), "Dvoie").apply { mkdirs() }
            var out = File(dir, name)
            var i = 1
            while (out.exists()) out = File(dir, "${name.substringBeforeLast('.')} ($i).${name.substringAfterLast('.', "bin")}").also { i++ }
            src.copyTo(out)
            MediaScannerConnection.scanFile(ctx, arrayOf(out.path), arrayOf(mime), null)
        }
        true
    }.getOrDefault(false)

    fun where(m: Msg) = when (kindOf(m)) {
        Kind.IMAGE -> L("Зображення")
        Kind.VIDEO -> L("Відео")
        Kind.AUDIO -> if (Build.VERSION.SDK_INT >= 31) L("Записи") else L("Музика")
        Kind.DOC -> L("Завантаження")
    }
}

/**
 * Зберігач для екранів: сам просить дозвіл на старих Android, зберігає у фоні й показує, куди збережено.
 * Повертає функцію, яку можна викликати з одним або кількома повідомленнями.
 */
@Composable
fun rememberSaver(): (List<Msg>) -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { arrayOfNulls<List<Msg>>(1) }
    fun run(items: List<Msg>) {
        val list = items.filter { SaveToPhone.canSave(it) }
        if (list.isEmpty()) { Toast.makeText(ctx, L("Немає чого зберегти: файл ще не завантажено"), Toast.LENGTH_SHORT).show(); return }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { list.count { SaveToPhone.save(ctx, it) } }
            val msg = when {
                ok == 0 -> L("Не вдалося зберегти")
                list.size == 1 -> L("Збережено в «{0}» → Dvoie", SaveToPhone.where(list[0]))
                ok == list.size -> L("Збережено: {0} (папки Dvoie на телефоні)", ok)
                else -> L("Збережено {0} з {1}", ok, list.size)
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val p = pending[0]; pending[0] = null
        if (granted && p != null) run(p) else if (!granted) Toast.makeText(ctx, L("Без дозволу не вийде зберегти"), Toast.LENGTH_SHORT).show()
    }
    return { items ->
        if (SaveToPhone.needsPermission(ctx)) { pending[0] = items; perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
        else run(items)
    }
}
