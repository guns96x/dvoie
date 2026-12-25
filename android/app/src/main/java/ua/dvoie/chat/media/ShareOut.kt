package ua.dvoie.chat.media

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LabeledIntent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.safeScope
import java.io.File

/**
 * «Поділитися» виділеним з будь-яким застосунком — без збереження на телефон (12.12.2026, власник). Файли йдуть як є,
 * просто з пам'яті Dvoie (без копії, тож і довге відео — миттєво), тексти всіх виділених — одним «.txt».
 * У списку застосунків першою — «Вибрати папку» ([SaveToTreeActivity]): файлових провідників, що самі приймають
 * «Поділитися», мало, а системний вибір папки є завжди (пам'ять, SD-карта, хмари). Сам Dvoie прибрано — для нього «Переслати»
 * (а власні файли він і не прийняв би, див. Shortcuts.foreign).
 */
object ShareOut {
    class Item(val uri: Uri, val name: String, val mime: String)

    fun canShare(m: Msg) = ChatExport.canExport(m) && (ChatExport.localFile(m) != null || ChatExport.hasText(m))

    /** Спільний тип: самі фото — «image/…» (більше застосунків у списку), суміш — будь-що. */
    internal fun commonMime(all: List<String>): String {
        val kinds = all.distinct()
        if (kinds.size == 1) return kinds[0]
        val major = kinds.map { it.substringBefore('/') }.distinct()
        return if (major.size == 1) major[0] + "/*" else "*/*"
    }

    /** [msgs] — від старого до нового. */
    suspend fun share(ctx: Context, chat: Chat?, msgs: List<Msg>): Boolean {
        ua.dvoie.chat.data.Metrics.count("share_out")
        val items = withContext(Dispatchers.IO) { runCatching { collect(ctx, chat, msgs) }.onFailure { Repo.logError("shareOut", it) }.getOrDefault(emptyList()) }
        if (items.isEmpty()) { Toast.makeText(ctx, L("Немає чим поділитися: файл ще не завантажено"), Toast.LENGTH_SHORT).show(); return false }
        val lost = msgs.count { ChatExport.canExport(it) && ChatExport.expectsFile(it) && ChatExport.localFile(it) == null }
        if (lost > 0) Toast.makeText(ctx, L("Ще не завантажено, тому не додано: {0}", lost), Toast.LENGTH_SHORT).show()
        val uris = ArrayList(items.map { it.uri })
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(commonMime(items.map { it.mime }))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        SaveToTreeActivity.pending = items
        val chooser = Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(
                LabeledIntent(Intent(ctx, SaveToTreeActivity::class.java), ctx.packageName, R.string.save_to_folder, R.drawable.ic_folder_save)))
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(ctx, MainActivity::class.java)))
        return runCatching { ctx.startActivity(chooser) }.onFailure { Repo.logError("shareOut", it) }.isSuccess
    }

    internal fun collect(ctx: Context, chat: Chat?, msgs: List<Msg>): List<Item> {
        ChatExport.cleanup(ctx, 3_600_000L)   // свіжі ще може читати інший застосунок
        val taken = HashSet<String>()
        val list = msgs.filter(ChatExport::canExport)
        val files = list.mapNotNull { m ->
            val f = ChatExport.localFile(m) ?: return@mapNotNull null
            val name = ChatExport.unique(ChatExport.safeName(SaveToPhone.nameOf(m, f)), taken)
            Item(uriOf(ctx, f, name), name, SaveToPhone.mimeOf(m, f))
        }
        val txt = ChatExport.plainText(chat, list)
        if (txt.isEmpty()) return files
        val name = ChatExport.unique(ChatExport.defaultName(chat) + ".txt", taken)
        val f = File(ChatExport.dir(ctx), "${System.currentTimeMillis()}.txt").apply { writeBytes(("﻿" + txt).toByteArray()) }
        return files + Item(uriOf(ctx, f, name), name, "text/plain")
    }

    /** Віддати назовні дозволено лише теку вкладень (file_paths.xml); файл звідкись інде (стікер зі свого набору) — тимчасовою копією. */
    private fun uriOf(ctx: Context, f: File, name: String): Uri = try {
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f, name)
    } catch (_: IllegalArgumentException) {
        val copy = File(ChatExport.dir(ctx), "${System.nanoTime()}.${f.extension.ifEmpty { "bin" }}")
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f.copyTo(copy, overwrite = true), name)
    }
}

/** Пункт «Вибрати папку» в меню «Поділитися»: системний вибір папки → копіюємо туди все, чим ділились. */
class SaveToTreeActivity : ComponentActivity() {
    companion object {
        /** Лише з пам'яті, не з інтенту — щоб ззовні сюди не підсунули посилання на наші приватні файли. */
        @Volatile var pending: List<ShareOut.Item> = emptyList()
        private val scope by lazy { safeScope("saveTree", Dispatchers.IO) }
    }

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val items = pending
        if (tree != null && items.isNotEmpty()) copy(tree, items)
        finish()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b != null) return
        if (pending.isEmpty() || runCatching { pick.launch(null) }.isFailure) finish()
    }

    private fun copy(tree: Uri, items: List<ShareOut.Item>) {
        val app = applicationContext
        // Доступ до папки живе, поки живе це вікно, а воно зараз закриється — довгий файл обірвався б. Беремо доступ на час
        // копіювання; якщо він уже був (та сама папка для резервних копій) — не відбираємо.
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val had = app.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
        if (!had) runCatching { app.contentResolver.takePersistableUriPermission(tree, rw) }.onFailure { Repo.logError("saveTree", it) }
        scope.launch {
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val ok = items.count { i ->
                var made: Uri? = null
                runCatching {
                    made = DocumentsContract.createDocument(app.contentResolver, dir, i.mime, i.name) ?: error("createDocument")
                    app.contentResolver.openOutputStream(made!!)!!.use { o -> app.contentResolver.openInputStream(i.uri)!!.use { it.copyTo(o, 1 shl 16) } }
                }.onFailure { e ->
                    Repo.logError("saveTree", e)
                    made?.let { runCatching { DocumentsContract.deleteDocument(app.contentResolver, it) } }   // недописаного не лишаємо
                }.isSuccess
            }
            if (!had) runCatching { app.contentResolver.releasePersistableUriPermission(tree, rw) }
            withContext(Dispatchers.Main) {
                Toast.makeText(app, if (ok == 0) L("Не вдалося зберегти") else L("Збережено {0} з {1}", ok, items.size), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
