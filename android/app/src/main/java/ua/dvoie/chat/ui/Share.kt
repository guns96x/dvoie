package ua.dvoie.chat.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch
import ua.dvoie.chat.L

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.navigation.NavController
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import ua.dvoie.chat.BuildConfig
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Repo

/** Те, чим поділились з іншого застосунку (Галерея, Файли, браузер…). */
data class ShareData(val uris: List<Uri>, val text: String?, val chatId: String?)

/** Ярлики чатів: довге натискання на іконку, рядок «Поділитися» та ярлик на робочому столі. */
object Shortcuts {
    const val SHARE_CATEGORY = "ua.dvoie.chat.SHARE_TARGET"

    fun id(chatId: String) = "chat_$chatId"

    private fun openIntent(ctx: Context, chatId: String) = Intent(ctx, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW).putExtra("chatId", chatId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private suspend fun icon(ctx: Context, c: Chat): IconCompat {
        val bmp = c.peerPhoto?.let { url ->
            runCatching {
                val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(192).allowHardware(false).build())
                (r as? SuccessResult)?.image?.toBitmap()
            }.getOrNull()
        }
        return bmp?.let { IconCompat.createWithBitmap(circle(it)) } ?: IconCompat.createWithResource(ctx, R.mipmap.ic_launcher)
    }

    private fun circle(src: Bitmap): Bitmap {
        val s = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-(src.width - s) / 2f, -(src.height - s) / 2f) })
            }
        }
        Canvas(out).drawCircle(s / 2f, s / 2f, s / 2f, p)
        return out
    }

    private suspend fun info(ctx: Context, c: Chat, rank: Int = 0): ShortcutInfoCompat = build(ctx, c, icon(ctx, c), rank)

    /**
     * Сповіщення-«розмова» (Android 11+): система показує його окремо вгорі, з обличчям, і дозволяє позначити важливим, — але лише якщо в чату є ярлик.
     * Немає — ставимо з готовим обличчям [face] (мережі тут не чекаємо).
     */
    fun ensure(ctx: Context, c: Chat, face: Bitmap) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching { if (ShortcutManagerCompat.getDynamicShortcuts(ctx).none { it.id == id(c.chatId) }) ShortcutManagerCompat.pushDynamicShortcut(ctx, build(ctx, c, IconCompat.createWithBitmap(face), 4)) }
    }

    private fun build(ctx: Context, c: Chat, ic: IconCompat, rank: Int): ShortcutInfoCompat {
        return ShortcutInfoCompat.Builder(ctx, id(c.chatId))
            .setRank(rank)
            .setShortLabel(c.peerName.ifBlank { L("Чат") })
            .setLongLabel(L("Чат: {0}", c.peerName))
            .setIcon(ic)
            .setIntent(openIntent(ctx, c.chatId))
            .setLongLived(true)
            .setPerson(Person.Builder().setName(c.peerName).setKey(c.peerUid).setIcon(ic).build())
            .setCategories(setOf(SHARE_CATEGORY))
            .build()
    }

    /** Що вже віддано системі: п'ять чатів по три її виклики на кожне повернення до списку — а міняється там щось раз на тиждень. */
    private val published = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Оновити ярлики (викликається, коли завантажився список чатів). */
    suspend fun publish(ctx: Context, chats: List<Chat>) {
        runCatching { val off = known(ctx).filter { !it.isEnabled }.map { it.id }.toSet()
            if (off.isNotEmpty()) revive(ctx, chats.filter { id(it.chatId) in off && Repo.dao.chat(it.chatId) != null }.map { info(ctx, it) }) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Repo.logError("shortcuts", it) }
        // Перші — найсвіжіші: саме їх система показує в рядку контактів меню «Поділитися»
        // чат перевіряємо щоразу: поки малювали значок, могли ввести код під примусом — справжнього контакта вже не показуємо
        chats.take(5).forEachIndexed { i, c -> val sig = "$i|${c.peerName}|${c.peerPhoto}"; if (published[c.chatId] != sig) runCatching { val s = info(ctx, c, i); if (Repo.dao.chat(c.chatId) != null) { ShortcutManagerCompat.pushDynamicShortcut(ctx, s); published[c.chatId] = sig } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }
    }

    /**
     * Прибрати імена й фото контактів із системи (код під примусом, стирання). Закріплене на робочому столі застосунок прибрати не може:
     * [pinned] — зробити його недійсним (лише після стирання; під примусом сірий значок лише привернув би увагу).
     */
    fun forget(ctx: Context, pinned: Boolean) {
        published.clear()
        val all = ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED or ShortcutManagerCompat.FLAG_MATCH_PINNED).map { it.id }
        runCatching { ShortcutManagerCompat.removeAllDynamicShortcuts(ctx) }
        if (all.isEmpty()) return
        runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(ctx, all) }
        if (pinned) runCatching { ShortcutManagerCompat.disableShortcuts(ctx, all, L("Чат")) }
    }

    /**
     * Людина написала в чат: повідомляємо системі. Меню «Поділитися» (зокрема на Samsung) ставить вище ті контакти
     * й застосунки, якими справді користуються — без цього Dvoie лишається в другому, «додатковому» списку.
     */
    fun used(ctx: Context, chatId: String) {
        runCatching { ShortcutManagerCompat.reportShortcutUsed(ctx, id(chatId)) }
    }

    private fun known(ctx: Context) = ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED or ShortcutManagerCompat.FLAG_MATCH_PINNED)

    /** Знову ввімкнути вимкнені ярлики (зміна теми у версіях до 2.26, повторний вхід в акаунт): інакше вони лишаються сірими на робочому столі. */
    internal fun revive(ctx: Context, list: List<ShortcutInfoCompat>) {
        val off = known(ctx).filter { !it.isEnabled }.map { it.id }
        val back = list.filter { it.id in off }
        if (back.isNotEmpty()) { ShortcutManagerCompat.enableShortcuts(ctx, back); ShortcutManagerCompat.updateShortcuts(ctx, back) }
    }

    /**
     * Ярлики прив'язані до значка застосунку, а значок у кожної теми свій. Вимкнули старий — система вимикає й ярлики людей («Disabled: app changed»).
     * Тому, щойно новий значок увімкнено й доки старий ще працює, переносимо їх на новий. Обличчя, ім'я й решта лишаються, які були.
     */
    internal fun moveTo(ctx: Context, icon: android.content.ComponentName): Boolean {
        val live = known(ctx).filter { it.isEnabled && it.activity != icon && !it.intents.isNullOrEmpty() }.distinctBy { it.id }
        return live.isEmpty() || ShortcutManagerCompat.updateShortcuts(ctx, live.map { s ->
            ShortcutInfoCompat.Builder(ctx, s.id).setActivity(icon).setRank(s.rank).setShortLabel(s.shortLabel).setIntents(s.intents).setLongLived(true).build() })
    }

    /** «Додати на робочий стіл» — система покаже підтвердження. */
    suspend fun pin(ctx: Context, chatId: String) {
        val c = Repo.dao.chat(chatId) ?: return
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
            Toast.makeText(ctx, L("Ваш лаунчер не підтримує ярлики"), Toast.LENGTH_SHORT).show(); return
        }
        val s = info(ctx, c)
        // ярлик цього чату вже є, але вимкнений (зміна теми, повторний вхід): такий система закріпити не дає — кидає виняток (падіння 31.12.2026)
        val ok = runCatching { revive(ctx, listOf(s)); ShortcutManagerCompat.requestPinShortcut(ctx, s, null) }.onFailure { Repo.logError("pin", it) }.getOrDefault(false)
        if (!ok) { Toast.makeText(ctx, L("Не вдалося додати ярлик"), Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT < 26) Toast.makeText(ctx, L("Ярлик додано"), Toast.LENGTH_SHORT).show()
    }

    /**
     * Приймаємо лише чужі файли (content:// іншого застосунку). Інакше шкідливий застосунок міг би «поділитися» з Dvoie
     * посиланням на наші ж приватні файли (база, ключі, фото) — і ми самі надіслали б їх у вказаний ним чат.
     */
    internal fun foreign(scheme: String?, authority: String?) = scheme == "content" && !authority.isNullOrEmpty() &&
        authority.substringAfter('@').let { it != BuildConfig.APPLICATION_ID && !it.startsWith(BuildConfig.APPLICATION_ID + ".") }
    private fun foreign(u: Uri) = foreign(u.scheme, u.authority)

    /** Розібрати інтент «Поділитися». */
    fun parse(i: Intent?): ShareData? {
        if (i == null || (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE)) return null
        val uris = buildList {
            @Suppress("DEPRECATION")
            if (i.action == Intent.ACTION_SEND) (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { add(it) }
            else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { addAll(it) }
        }.filter(::foreign)
        val text = i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
        if (uris.isEmpty() && text == null) return null
        val chatId = i.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)?.removePrefix("chat_")
        return ShareData(uris, text, chatId)
    }

    /** Надіслати поділене в чат. */
    fun send(ctx: Context, chatId: String, s: ShareData) {
        ua.dvoie.chat.data.Metrics.count("share_in")
        used(ctx, chatId)
        // фото й відео — разом (у чаті стануть альбомом), решта — файлами
        val (media, files) = s.uris.partition { u -> ua.dvoie.chat.media.Media.mimeOf(ctx, u).orEmpty().let { it.startsWith("image/") || it.startsWith("video/") } }
        if (media.isNotEmpty()) Repo.sendAlbum(chatId, media, null)
        files.forEach { Repo.sendMedia(chatId, it, "file", null) }
        s.text?.let { Repo.sendText(chatId, it, null) }
    }
}

/** Копія чужого файлу з його справжньою назвою: за нею потім упізнаємо й тип. */
private fun copyIn(ctx: Context, u: Uri, dir: java.io.File): Uri {
    val cr = ctx.contentResolver; dir.mkdirs()
    val name = runCatching { cr.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()?.replace('/', '_')?.take(120).orEmpty()
    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(cr.getType(u).orEmpty())
    val f = java.io.File(dir, name.ifEmpty { "file" }.let { if (it.contains('.') || ext == null) it else "$it.$ext" })
    try { cr.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } } } catch (e: Exception) { f.delete(); throw e }   // забракло місця — недописане не лишаємо
    return Uri.fromFile(f)
}

/** Діалог «Надіслати в…» поверх будь-якого екрана, коли з іншого застосунку натиснули «Поділитися» → Dvoie. */
@Composable
fun ShareDialog(nav: NavController) {
    val s = MainActivity.pendingShare.value ?: return
    val ctx = LocalContext.current
    val c = LocalChat.current
    val loaded by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = null)
    val all = loaded.orEmpty()
    val rows = remember(all) { all.filter { ua.dvoie.chat.data.Groups.canSendTo(it.chat) } }
    fun go(to: List<String>) {
        MainActivity.pendingShare.value = null
        // Кільком: читати чужі файли Android дозволяє, лише поки відкрито цей екран, а черга йде довше — людина повертається в галерею, і решті «не вдалося відкрити фото».
        // Тож спершу одна копія до себе, тоді розсилаємо
        if (to.size == 1) Shortcuts.send(ctx, to[0], s) else Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val app = ctx.applicationContext; val dir = java.io.File(app.cacheDir, "shared/${System.nanoTime()}").apply { mkdirs() }
            val own = s.copy(uris = s.uris.mapIndexed { i, u -> ua.dvoie.chat.data.withFallback(u) { copyIn(app, u, java.io.File(dir, "$i")) } })
            to.forEach { Shortcuts.send(app, it, own) }
        }
        if (to.size == 1) nav.navigate("chat/${to[0]}") { popUpTo("chats"); launchSingleTop = true }
        else android.widget.Toast.makeText(ctx, L("Надсилаю в чати: {0}", to.size), android.widget.Toast.LENGTH_SHORT).show()
    }
    // Прямий вибір контакту з рядка «Поділитися» — одразу надсилаємо.
    val direct = s.chatId?.takeIf { id -> rows.any { it.chat.chatId == id } }
    if (direct != null) {
        androidx.compose.runtime.LaunchedEffect(s) { go(listOf(direct)) }
        return
    }
    // Тип кожного файла питаємо в іншого застосунку — раз і не в потоці екрана: сто фото з галереї — це триста запитів на кожну перебудову
    val types by androidx.compose.runtime.produceState<List<String>?>(null, s) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { s.uris.map { u -> runCatching { ctx.contentResolver.getType(u) }.getOrNull().orEmpty() } }
    }
    val what = if (types == null) "…" else buildList {
        val imgs = types.orEmpty().count { it.startsWith("image/") }
        val vids = types.orEmpty().count { it.startsWith("video/") }
        val files = s.uris.size - imgs - vids
        if (imgs > 0) add(L("{0} фото", imgs))
        if (vids > 0) add(L("{0} відео", vids))
        if (files > 0) add(L("{0} файл", files) + if (files in 2..4) L("и") else if (files > 4) L("ів") else "")
        if (s.text != null) add(L("текст"))
    }.joinToString(", ")
    ChatsDialog(L("Надіслати: {0}", what), "", head = {
        s.text?.let { Text(it, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 10.dp)) }
    }, onDismiss = { MainActivity.pendingShare.value = null }) { go(it) }
}
