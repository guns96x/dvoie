package ua.dvoie.chat.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * Картка посилання (заголовок, опис, картинка).
 * Формує ВІДПРАВНИК і кладе всередину зашифрованого повідомлення (як Signal):
 * отримувач нічого не завантажує, тож сайт не дізнається, що посилання відкрили.
 */
object LinkPreview {
    data class Card(val url: String, val site: String, val title: String, val desc: String, val image: String?) {
        fun toJson(): String = JSONObject().put("u", url).put("s", site).put("t", title).put("d", desc).put("i", image ?: "").toString()
    }

    fun parse(json: String?): Card? = runCatching {
        val j = JSONObject(json ?: return null)
        Card(j.getString("u"), j.optString("s"), j.optString("t"), j.optString("d"), j.optString("i").ifEmpty { null })
    }.getOrNull()

    private val urlRe = Regex("""(https?://[^\s]+|www\.[^\s]+)""")
    fun firstUrl(text: String): String? = urlRe.find(text)?.value?.trimEnd('.', ',', ')', '!', '?')
        ?.let { if (it.startsWith("http")) it else "https://$it" }?.takeIf { it.substringAfter("://").isNotBlank() }   // «https://.» — не адреса

    private val cache = android.util.LruCache<String, Card>(40)   // з картинкою картка — до 30 КБ: без межі кеш ріс би весь сеанс
    private val NONE = Card("", "", "", "", null)

    /**
     * Відкрити адресу, пройшовши всі переходи; null — сторінки немає. HttpURLConnection сам не ходить між http і https, і замість сторінки картка показувала
     * «301 Moved Permanently». Без шифрування Android не з'єднає зовсім, тож http одразу пробуємо як https.
     */
    private fun open(url: String): HttpURLConnection? {
        fun safe(u: URL) = if (u.protocol == "http" && (u.port == -1 || u.port == 80)) URL("https", u.host, u.file) else u
        var u = safe(URL(url))
        for (hop in 0..5) {
            if (u.protocol != "https") return null
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 8000; c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) DvoieLinkPreview")
            c.setRequestProperty("Accept-Language", "uk,en;q=0.8")
            val code = c.responseCode
            if (code == 200) return c
            val to = c.getHeaderField("Location"); c.disconnect()
            if (code !in setOf(301, 302, 303, 307, 308) || to == null) return null
            u = safe(URL(u, to))
        }
        return null
    }

    private fun meta(html: String, vararg keys: String): String? {
        for (k in keys) {
            val re = Regex("""<meta[^>]+(?:property|name)\s*=\s*["']${Regex.escape(k)}["'][^>]*>""", RegexOption.IGNORE_CASE)
            val tag = re.find(html)?.value ?: continue
            // лапка закриває лише таку саму: «П'ятниця» в content="…" обривалась на апострофі (24.12.2026)
            val c = Regex("""content\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.let { it[1] + it[2] }
            if (!c.isNullOrBlank()) return unescape(c)
        }
        return null
    }

    private val code = Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")
    private fun unescape(s0: String) = code.replace(s0) { m -> m.groupValues[1].let { n -> if (n[0] == 'x') n.drop(1).toInt(16) else n.toInt() }.takeIf { it in 32..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: "" }.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()

    /** Кодування — із заголовка чи самої сторінки: старі сайти в windows-1251 давали «кракозябри». */
    internal fun text(b: ByteArray, type: String?): String {
        val rx = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
        val name = rx.find(type.orEmpty())?.groupValues?.get(1) ?: rx.find(String(b, 0, minOf(b.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
        return String(b, name?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8)
    }
    internal fun title(html: String): String? = meta(html, "og:title", "twitter:title")
        ?: Regex("""<title[^>]*>([^<]*)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape)

    suspend fun fetch(url: String): Card? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { c -> return@withContext c.takeIf { it !== NONE } }
        val got = runCatching {
            val c = open(url) ?: return@runCatching null
            if (c.contentType?.contains("html") != true) return@runCatching null
            val bytes = c.inputStream.use { it.readUpTo(300_000) }
            val html = text(bytes, c.contentType)
            val title = title(html) ?: return@runCatching null
            val desc = meta(html, "og:description", "twitter:description", "description") ?: ""
            val site = meta(html, "og:site_name") ?: URL(c.url.toString()).host.removePrefix("www.")
            val imgUrl = meta(html, "og:image", "twitter:image")?.let { URL(c.url, it).toString() }
            Card(url, site, title.take(200), desc.take(300), imgUrl?.let { thumb(it) })
        }
        // зв'язку не було — не запам'ятовуємо: інакше те саме посилання лишалось би без картки, доки застосунок не перезапустять
        got.onSuccess { cache.put(url, it ?: NONE) }
        got.getOrNull()
    }
    internal fun remembers(url: String) = cache.get(url) != null

    /** Мініатюра картинки (до 320 px, JPEG) — щоб вкласти в повідомлення. */
    private fun thumb(url: String): String? = runCatching {
        val bytes = (open(url) ?: return null).inputStream.use { it.readUpTo(4_000_000) }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= 320) s *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val k = 320f / max(b.width, b.height).coerceAtLeast(1)
        val sc = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b
        val out = ByteArrayOutputStream()
        sc.compress(Bitmap.CompressFormat.JPEG, 72, out)
        Crypto.b64e(out.toByteArray())
    }.getOrNull()
}

/** До [max] байтів із потоку. `InputStream.readNBytes` є лише з Android 13 — на 8–12 картки посилань не з'являлися. */
internal fun java.io.InputStream.readUpTo(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(minOf(max, 64 * 1024))
    val buf = ByteArray(16 * 1024)
    var left = max
    while (left > 0) {
        val n = read(buf, 0, minOf(buf.size, left))
        if (n < 0) break
        out.write(buf, 0, n); left -= n
    }
    return out.toByteArray()
}
