package ua.dvoie.chat.data

import android.content.Context
import coil3.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Місце на телефоні: що скільки займає і як звільнити (24.12.2026). На дешевому телефоні з 32–64 ГБ відео з чатів за пів року забивають усе, а єдиною радою досі було «видаліть чат».
 * Прибирається лише файл: повідомлення, підпис і мініатюра лишаються ([GONE]). Не чіпаємо того, що ще не надіслано, чітку копію, яку ми комусь винні, й одноразове.
 */
object Space {
    /** Файл прибрала сама людина: не «загубився», тож не качаємо й не просимо в інших. */
    const val GONE = 4
    enum class Kind(val types: Set<String>) { VIDEO(setOf("video")), PHOTO(setOf("image")), VOICE(setOf("voice", "round")), FILE(setOf("file")) }
    data class One(val id: String, val chatId: String, val kind: Kind, val ts: Long, val path: String, val size: Long, val free: Boolean)
    data class Look(val files: List<One>, val cache: Long, val left: Long)

    suspend fun look(ctx: Context): Look = withContext(Dispatchers.IO) {
        val seen = HashSet<String>()
        val l = Repo.dao.filed().mapNotNull { f -> val k = Kind.entries.firstOrNull { f.type in it.types } ?: return@mapNotNull null; val n = File(f.localPath).length()
            if (n <= 0 || !seen.add(f.localPath)) null else One(f.id, f.chatId, k, f.ts, f.localPath, n, f.free) }
        Look(l, caches(ctx).sumOf { d -> d.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }, ctx.filesDir.usableSpace)
    }

    fun pick(l: List<One>, chat: String?, kinds: Set<Kind>, before: Long) = l.filter { it.free && (chat == null || it.chatId == chat) && it.kind in kinds && it.ts < before }

    /** Спершу запис, потім файл: вимкнеться телефон посередині — лишиться зайвий файл, а не повідомлення, що показує в порожнечу. Повертає звільнені байти. */
    suspend fun free(l: List<One>): Long = withContext(Dispatchers.IO) { val d = Repo.dao; var n = 0L
        val uses = HashMap<String, Int>(); d.livePaths().forEach { uses.merge(it, 1, Int::plus) }   // один раз: покажчика на шлях у базі немає, а файлів буває тисяча
        for (o in l) if (d.cleaned(o.id, o.path) > 0 && uses.merge(o.path, -1, Int::plus) == 0 && runCatching { File(o.path).delete() }.getOrDefault(false)) n += o.size
        Metrics.count("space_freed"); n }

    /** Раз на запуск, якщо людина сама це ввімкнула: відео, старші за вибране. Під кодом під примусом — ні: там інша база, а вибір — справжнього власника. */
    suspend fun auto(ctx: Context) { val days = ua.dvoie.chat.ui.Prefs.autoClean.intValue; if (days < 90 || Repo.inDecoy) return
        val old = pick(look(ctx).files, null, setOf(Kind.VIDEO), System.currentTimeMillis() - days * 86_400_000L); if (old.isNotEmpty() && !Repo.inDecoy) free(old) }

    // картинки з мережі й перші кадри кружечків: зітремо — завантажаться чи намалюються знову
    private fun caches(ctx: Context) = listOfNotNull(ctx.imageLoader.diskCache?.directory?.toFile(), ctx.cacheDir.resolve("rframes")).filter { it.isDirectory }
    suspend fun clearCache(ctx: Context) = withContext(Dispatchers.IO) { runCatching { ctx.imageLoader.diskCache?.clear() }; ctx.imageLoader.memoryCache?.clear(); ctx.cacheDir.resolve("rframes").listFiles()?.forEach { it.delete() }; Unit }
}
