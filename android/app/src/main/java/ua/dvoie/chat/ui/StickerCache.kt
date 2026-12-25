package ua.dvoie.chat.ui

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Кеш стікерів на телефоні: кожен стікер завантажується один раз і далі показується миттєво, навіть без інтернету.
 * Кешуємо лише наші пакети (з нашого сховища Firebase); медіа KLIPY за їхніми умовами не зберігаємо.
 */
object StickerCache {
    private lateinit var dir: File
    private val scope = ua.dvoie.chat.data.safeScope("stickers", Dispatchers.IO)
    private val gate = Semaphore(4)
    private val inFlight = mutableSetOf<String>()   // guard:race-map лише під synchronized(inFlight)

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "stickers_v2").apply { mkdirs() }
        // Одноразово: прибрати старі статичні копії з кешу картинок (до конвертації відеостікерів).
        val sp = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
        if (!sp.getBoolean("img_cache_v2", false)) {
            runCatching { File(ctx.cacheDir, "image_cache").deleteRecursively() }
            runCatching { File(ctx.cacheDir, "lottie_network_cache").deleteRecursively() }
            File(ctx.filesDir, "stickers").deleteRecursively()
            sp.edit().putBoolean("img_cache_v2", true).apply()
        }
        // Одноразово: до 2.23.1 у спільний кеш картинок потрапляли й GIF KLIPY — їхні умови цього не дозволяють.
        if (!sp.getBoolean("img_cache_v3", false)) {
            // до 150 МБ — не на старті: перейменувати миттєво, стерти у фоні
            val old = File(ctx.cacheDir, "image_cache.old")
            if (!File(ctx.cacheDir, "image_cache").renameTo(old)) File(ctx.cacheDir, "image_cache").deleteRecursively()
            sp.edit().putBoolean("img_cache_v3", true).apply()
            scope.launch { old.deleteRecursively() }
        }
    }

    fun cacheable(url: String) = ua.dvoie.chat.data.Trust.mayLoad(url) && url.contains("firebasestorage.googleapis.com") && url.contains("packs%2F")

    fun fileFor(url: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(url.substringBefore("&token=").toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        return File(dir, h + if (url.contains(".json")) ".json" else ".webp")
    }

    /** Локальний файл стікера (завантажує, якщо ще немає). */
    suspend fun ensure(url: String): File? = withContext(Dispatchers.IO) {
        if (!cacheable(url)) return@withContext null
        val f = fileFor(url)
        if (f.exists() && f.length() > 0) return@withContext f
        gate.withPermit {
            if (f.exists() && f.length() > 0) return@withPermit f
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 20000
                val tmp = File(dir, f.name + "." + System.nanoTime() + ".part")   // свій на кожну спробу: той самий стікер одночасно просять чат і панель
                c.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                tmp.renameTo(f)
                f
            }.getOrNull()
        }
    }

    /** Завантажити весь пакет наперед (після встановлення). */
    fun prefetch(urls: List<String>) {
        val todo = synchronized(inFlight) { urls.filter { cacheable(it) && inFlight.add(it) } }
        if (todo.isEmpty()) return
        scope.launch {
            todo.forEach { u -> runCatching { ensure(u) }; synchronized(inFlight) { inFlight.remove(u) } }
        }
    }
}
