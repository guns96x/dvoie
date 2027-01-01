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
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.safeScope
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

    /** Файла тут ще нема, але його можна докачати. Прибране з телефона ([Space.GONE]) не повертаємо: людина сама звільняла місце. */
    internal fun canFetch(m: Msg) = !canSave(m) && !m.deleted && !m.once && m.dl != ua.dvoie.chat.data.Space.GONE &&
        m.type in setOf("image", "video", "round", "voice", "file") && m.remotePath != null && m.mediaKey != null

    /** У базі файл є, а на телефоні його прибрали (очищення сховища): качаємо наново. */
    private fun gone(m: Msg) = m.dl == 0 && m.localPath?.let { !File(it).exists() } == true

    /** Докачати й повернути свіже повідомлення; null — не вийшло за [ms]. Файл уже качає черга — чекаємо на неї. */
    private suspend fun fetch(m: Msg, ms: Long = 180_000): Msg? = withTimeoutOrNull(ms) {
        while (true) {
            Repo.downloadNow(m.id).join()
            val now = Repo.dao.msg(m.id) ?: return@withTimeoutOrNull null
            if (canSave(now)) return@withTimeoutOrNull now
            if (now.dl != 1 && now.dl != 2 && !gone(now)) return@withTimeoutOrNull null
            delay(700)
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    /** Зберегти кілька: що є — одразу, чого ще нема — докачавши ([get]). Повертає, скільки збережено. */
    internal suspend fun saveAll(items: List<Msg>, get: suspend (Msg) -> Msg? = { fetch(it) }, go: () -> Boolean = { true }, put: (Msg) -> Boolean): Int {
        val (here, later) = items.partition { canSave(it) }
        // [go] — чи ще та сама база: ввели код під примусом, і справжні фото не мають далі сипатись у галерею (рев'ю Astra, 31.12.2026)
        return here.count { go() && put(it) } + later.filter { canFetch(it) }.count { m -> go() && get(m)?.let { go() && put(it) } ?: false }
    }

    /** Що зберігається просто зараз: другий дотик не робить копій. */
    internal val busy: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Довше альбом не чекаємо: людина вже забула, що просила. */
    internal const val LIMIT = 300_000L

    private enum class Kind(val dir: String) {
        IMAGE(Environment.DIRECTORY_PICTURES), VIDEO(Environment.DIRECTORY_MOVIES),
        AUDIO(if (Build.VERSION.SDK_INT >= 31) Environment.DIRECTORY_RECORDINGS else Environment.DIRECTORY_MUSIC),
        DOC(Environment.DIRECTORY_DOWNLOADS),
    }

    private fun kindOf(m: Msg) = when (m.type) {
        "image" -> Kind.IMAGE
        "video", "round" -> Kind.VIDEO
        "voice" -> Kind.AUDIO
        else -> Kind.DOC
    }

    internal fun mimeOf(m: Msg, f: File): String = m.mime ?: when (m.type) {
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

/** Збереження триває й тоді, коли з чату вже вийшли: альбом може ще докачуватись. */
private val saving = safeScope("save", Dispatchers.Main)

/**
 * Зберігач для екранів: сам просить дозвіл на старих Android, зберігає у фоні й показує, куди збережено.
 * Повертає функцію, яку можна викликати з одним або кількома повідомленнями.
 */
@Composable
fun rememberSaver(): (List<Msg>) -> Unit {
    val ctx = LocalContext.current
    val pending = remember { arrayOfNulls<List<Msg>>(1) }
    fun run(items: List<Msg>) {
        val all = items.filter { !it.deleted && !it.once }; val list = all.filter { it.id !in SaveToPhone.busy }
        if (list.isEmpty() && all.isNotEmpty()) return   // це вже зберігається
        val wait = list.count { SaveToPhone.canFetch(it) }
        if (wait == 0 && list.none { SaveToPhone.canSave(it) }) { Toast.makeText(ctx, L("Немає чого зберегти: файл ще не завантажено"), Toast.LENGTH_SHORT).show(); return }
        val app = ctx.applicationContext
        if (wait > 0) Toast.makeText(app, L("Завантажуємо й збережемо: ще {0}", wait), Toast.LENGTH_SHORT).show()
        val base = Repo.base(); val same = { Repo.sameBase(base) }; SaveToPhone.busy += list.map { it.id }
        saving.launch {
            var ok = 0
            try { withContext(Dispatchers.IO) { withTimeoutOrNull(SaveToPhone.LIMIT) { SaveToPhone.saveAll(list, go = same) { m -> SaveToPhone.save(app, m).also { if (it) ok++ } } } } } finally { SaveToPhone.busy -= list.map { it.id }.toSet() }
            if (!same()) return@launch
            val msg = when {
                ok == 0 -> L("Не вдалося зберегти")
                list.size == 1 -> L("Збережено в «{0}» → Dvoie", SaveToPhone.where(list[0]))
                ok == list.size -> L("Збережено: {0} (папки Dvoie на телефоні)", ok)
                else -> L("Збережено {0} з {1}", ok, list.size)
            }
            Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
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
