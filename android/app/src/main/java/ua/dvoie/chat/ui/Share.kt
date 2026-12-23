package ua.dvoie.chat.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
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

    private suspend fun info(ctx: Context, c: Chat, rank: Int = 0): ShortcutInfoCompat {
        val ic = icon(ctx, c)
        return ShortcutInfoCompat.Builder(ctx, id(c.chatId))
            .setRank(rank)
            .setShortLabel(c.peerName.ifBlank { L("Чат") })
            .setLongLabel(L("Чат з {0}", c.peerName))
            .setIcon(ic)
            .setIntent(openIntent(ctx, c.chatId))
            .setLongLived(true)
            .setPerson(Person.Builder().setName(c.peerName).setKey(c.peerUid).setIcon(ic).build())
            .setCategories(setOf(SHARE_CATEGORY))
            .build()
    }

    /** Оновити ярлики (викликається, коли завантажився список чатів). */
    suspend fun publish(ctx: Context, chats: List<Chat>) {
        // Перші — найсвіжіші: саме їх система показує в рядку контактів меню «Поділитися»
        // чат перевіряємо щоразу: поки малювали значок, могли ввести код під примусом — справжнього контакта вже не показуємо
        chats.take(5).forEachIndexed { i, c -> runCatching { val s = info(ctx, c, i); if (Repo.dao.chat(c.chatId) != null) ShortcutManagerCompat.pushDynamicShortcut(ctx, s) } }
    }

    /**
     * Прибрати імена й фото контактів із системи (код під примусом, стирання). Закріплене на робочому столі застосунок прибрати не може:
     * [pinned] — зробити його недійсним (лише після стирання; під примусом сірий значок лише привернув би увагу).
     */
    fun forget(ctx: Context, pinned: Boolean) {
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

    /** «Додати на робочий стіл» — система покаже підтвердження. */
    suspend fun pin(ctx: Context, chatId: String) {
        val c = Repo.dao.chat(chatId) ?: return
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
            Toast.makeText(ctx, L("Ваш лаунчер не підтримує ярлики"), Toast.LENGTH_SHORT).show(); return
        }
        ShortcutManagerCompat.requestPinShortcut(ctx, info(ctx, c), null)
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
        used(ctx, chatId)
        // фото й відео — разом (у чаті стануть альбомом), решта — файлами
        val (media, files) = s.uris.partition { u -> ctx.contentResolver.getType(u).orEmpty().let { it.startsWith("image/") || it.startsWith("video/") } }
        if (media.isNotEmpty()) Repo.sendAlbum(chatId, media, null)
        files.forEach { Repo.sendMedia(chatId, it, "file", null) }
        s.text?.let { Repo.sendText(chatId, it, null) }
    }
}

/** Діалог «Надіслати в…» поверх будь-якого екрана, коли з іншого застосунку натиснули «Поділитися» → Dvoie. */
@Composable
fun ShareDialog(nav: NavController) {
    val s = MainActivity.pendingShare.value ?: return
    val ctx = LocalContext.current
    val c = LocalChat.current
    val all by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = emptyList())
    val rows = all.filter { ua.dvoie.chat.data.Groups.canSendTo(it.chat) }
    fun go(chatId: String) {
        MainActivity.pendingShare.value = null
        Shortcuts.send(ctx, chatId, s)
        nav.navigate("chat/$chatId") { popUpTo("chats"); launchSingleTop = true }
    }
    // Прямий вибір контакту з рядка «Поділитися» — одразу надсилаємо.
    val direct = s.chatId?.takeIf { id -> rows.any { it.chat.chatId == id } }
    if (direct != null) {
        androidx.compose.runtime.LaunchedEffect(s) { go(direct) }
        return
    }
    val what = buildList {
        val imgs = s.uris.count { (ctx.contentResolver.getType(it) ?: "").startsWith("image/") }
        val vids = s.uris.count { (ctx.contentResolver.getType(it) ?: "").startsWith("video/") }
        val files = s.uris.size - imgs - vids
        if (imgs > 0) add(L("{0} фото", imgs))
        if (vids > 0) add(L("{0} відео", vids))
        if (files > 0) add(L("{0} файл", files) + if (files in 2..4) L("и") else if (files > 4) L("ів") else "")
        if (s.text != null) add(L("текст"))
    }.joinToString(", ")
    GlassDialog(
        onDismissRequest = { MainActivity.pendingShare.value = null }, containerColor = c.card,
        title = { Text(L("Надіслати: {0}", what)) },
        text = {
            Column {
                s.text?.let { Text(it, color = c.secondary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp)) }
                if (rows.isEmpty()) Text(L("Спершу увійдіть і почніть чат."), color = c.secondary)
                // багато чатів — список гортається, а не вилазить за діалог (нижні раніше було не дістати)
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                rows.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { go(r.chat.chatId) }
                        .background(c.list).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(r.chat.peerName, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                    Spacer(Modifier.padding(3.dp))
                }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton({ MainActivity.pendingShare.value = null }) { Text(L("Скасувати")) } }
    )
}
