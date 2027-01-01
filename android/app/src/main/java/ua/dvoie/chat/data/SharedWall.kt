package ua.dvoie.chat.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.ui.Backdrop
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Фон чату, спільний для всіх у ньому (власник, 29.12.2026: «щоб фон можна було ставити чату… він всім застосовувався, не лише в мене»).
 *
 * Фото їде всередині звичайного зашифрованого службового повідомлення, як фото групи: сервер його не бачить, а черга [Repo.lasting] доведе й без мережі.
 * Діє останній поставлений: порівнюємо пару (номер, хто) — тож двоє, що змінили фон водночас, побачать у себе одне й те саме.
 * В особистому чаті міняє будь-хто з двох, у групі — адмін (як назву й фото).
 */
internal object SharedWall {
    /** Версії, старші за цю, про спільний фон не знають: шлемо ще раз, коли людина оновиться ([late]). */
    private const val SINCE = 83
    private const val MAX = 160_000        // байтів картинки: конверт на сервері — до 900 тис. знаків, а в стані групи поруч ще й її фото
    private const val TAKE = 300_000
    private val turn = Mutex()

    suspend fun may(chatId: String): Boolean = !Groups.isGroupId(chatId) || Repo.dao.chat(chatId).let { it != null && Groups.active(it) && Groups.isAdmin(chatId, Repo.uid ?: return false) }

    /** Поставити всім. Розмите фото розмитим і їде: що саме під розмиттям, інші не дізнаються. */
    /** false — прав уже немає. */
    suspend fun put(chatId: String, src: Bitmap, blur: Int, dim: Float): Boolean {
        val me = Repo.uid ?: return false; if (!may(chatId)) return false
        turn.withLock {
            Backdrop.set(Repo.app, chatId, src, blur, dim, shared = true)
            Backdrop.stamp(Repo.app, chatId, next(chatId), me)
        }
        Groups.sys(chatId, L("Ви змінили фон чату")); tell(chatId); return true
    }
    /** Прибрати в усіх. */
    suspend fun clear(chatId: String) {
        val me = Repo.uid ?: return; if (!may(chatId)) return
        turn.withLock { Backdrop.drop(Repo.app, chatId); Backdrop.stamp(Repo.app, chatId, next(chatId), me) }
        Groups.sys(chatId, L("Ви прибрали фон чату")); tell(chatId)
    }
    private fun next(chatId: String) = max(System.currentTimeMillis(), Backdrop.stamp(Repo.app, chatId).first + 1)

    /** Те, що зараз спільне в цьому чаті; null — нічого спільного не ставили. */
    suspend fun state(chatId: String): JSONObject? = withContext(Dispatchers.IO) { Backdrop.gate.withLock {
        val (at, by) = Backdrop.stamp(Repo.app, chatId); if (at == 0L) return@withContext null
        val w = JSONObject().put("at", at).put("by", by); val look = Backdrop.own(Repo.app, chatId)
        // поставив собі інше — спільного файла тут уже немає: мовчимо, а не кажемо «прибрано»
        if (look != null && !look.shared) return@withContext null
        if (look != null) { val b = BitmapFactory.decodeFile(look.file.path) ?: return@withContext null; w.put("p", Crypto.b64e(pack(b))).put("d", look.dim.toDouble()) }
        else if (!Backdrop.gone(Repo.app, chatId)) return@withContext null
        w
    } }
    private suspend fun tell(chatId: String) {
        val w = state(chatId) ?: return
        Repo.lasting(chatId, wrap(chatId, w))
        val others = (if (Groups.isGroupId(chatId)) Groups.membersOf(chatId).map { it.uid } else chatId.split('_')).filter { it != Repo.uid }
        val old = others.filter { u -> withFallback<Repo.Profile?>(null) { kotlinx.coroutines.withTimeoutOrNull(5_000) { Repo.fetchProfile(u) } }.let { it == null || it.vc < SINCE } }
        Backdrop.owe(Repo.app, chatId, old)
    }
    private fun wrap(chatId: String, w: JSONObject) = if (Groups.isGroupId(chatId)) JSONObject().put("k", "gmeta").put("wall", w) else JSONObject().put("k", "wall").put("w", w)

    /** Відкрили чат: хто не міг отримати фон на старій версії, а тепер оновився, — отримає. */
    suspend fun late(chatId: String) {
        val owed = Backdrop.owed(Repo.app, chatId); if (owed.isEmpty() || Repo.uid == null || !Net.online.value) return
        val ready = owed.filter { u -> withFallback<Repo.Profile?>(null) { Repo.fetchProfile(u) }.let { it != null && it.vc >= SINCE } }; if (ready.isEmpty()) return
        val w = (if (may(chatId)) state(chatId) else null) ?: return
        // спершу в надійну чергу, тоді «не винні»: навпаки — вбили посередині, і фон не дійшов би ніколи
        if (w.optString("by") == Repo.uid) Repo.lasting(chatId, wrap(chatId, w), to = if (Groups.isGroupId(chatId)) ready else null)
        Backdrop.owe(Repo.app, chatId, owed - ready.toSet())
    }

    /** Прийшло від [from]: своє фото «лише в мене» в цьому чаті теж поступається — спільний фон однаковий у всіх. [quiet] — разом зі станом групи, без рядка в стрічці. */
    suspend fun on(chatId: String, from: String, name: String, w: JSONObject, quiet: Boolean = false) {
        val at = w.optLong("at"); if (at !in 1..Long.MAX_VALUE / 2) return
        val by = if (quiet) w.optString("by").ifEmpty { from }.take(128) else from
        val raw = w.optString("p"); val off = raw.isEmpty(); val dim = w.optDouble("d", 0.0).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, .7f) ?: 0f
        // код під примусом могли ввести, поки фото розпаковується: справжнє має лягти до справжнього
        val decoy = Repo.inDecoy; val b = if (off) null else read(raw) ?: return
        val changed = turn.withLock {
            if (!newer(at, by, Backdrop.stamp(Repo.app, chatId, decoy))) return
            val had = Backdrop.own(Repo.app, chatId, decoy)
            if (b != null) Backdrop.set(Repo.app, chatId, b, 0, dim, shared = true, decoy = decoy) else if (had?.shared == true) Backdrop.drop(Repo.app, chatId, decoy)
            Backdrop.stamp(Repo.app, chatId, at, by, decoy); Backdrop.owe(Repo.app, chatId, emptyList(), decoy)
            b != null || had?.shared == true
        }
        if (changed && !quiet && Repo.inDecoy == decoy) Groups.sys(chatId, if (off) L("{0} прибрав(-ла) фон чату", name) else L("{0} змінив(-ла) фон чату", name))
    }
    internal fun newer(at: Long, by: String, was: Pair<Long, String>) = at > was.first || at == was.first && by > was.second

    /** Чуже фото: спершу розмір, тоді вже розпаковка — «картинка-бомба» не забере пам'ять. */
    internal fun read(b64: String): Bitmap? = runCatching {
        if (b64.length > TAKE * 4 / 3 + 8) return null
        val a = Crypto.b64d(b64); val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(a, 0, a.size, o)
        if (o.outWidth !in 4..4096 || o.outHeight !in 4..4096) return null
        BitmapFactory.decodeByteArray(a, 0, a.size)
    }.getOrNull()

    /** Стиснути так, щоб влізло в одне повідомлення: спершу якість, тоді розмір. */
    internal fun pack(src: Bitmap): ByteArray {
        @Suppress("DEPRECATION") val f = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        var last = ByteArray(0)
        for (side in listOf(2000, 1600, 1280, 960, 640)) {
            val k = side.toFloat() / max(src.width, src.height); if (k >= 1f && side != 640 && max(src.width, src.height) <= side / 2) continue
            val b = if (k >= 1f) src else Bitmap.createScaledBitmap(src, max(4, (src.width * k).toInt()), max(4, (src.height * k).toInt()), true)
            for (q in listOf(82, 68, 55)) { last = ByteArrayOutputStream().also { b.compress(f, q, it) }.toByteArray(); if (last.size <= MAX) return last }
        }
        return last
    }
}
