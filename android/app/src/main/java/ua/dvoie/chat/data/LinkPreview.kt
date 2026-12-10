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
        ?.let { if (it.startsWith("http")) it else "https://$it" }

    private val cache = HashMap<String, Card?>()

    private fun meta(html: String, vararg keys: String): String? {
        for (k in keys) {
            val re = Regex("""<meta[^>]+(?:property|name)\s*=\s*["']${Regex.escape(k)}["'][^>]*>""", RegexOption.IGNORE_CASE)
            val tag = re.find(html)?.value ?: continue
            val c = Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            if (!c.isNullOrBlank()) return unescape(c)
        }
        return null
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()

    suspend fun fetch(url: String): Card? = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        val card = runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 6000; c.readTimeout = 8000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) DvoieLinkPreview")
            c.setRequestProperty("Accept-Language", "uk,en;q=0.8")
            if (c.contentType?.contains("html") != true) return@runCatching null
            val bytes = c.inputStream.use { it.readUpTo(300_000) }
            val html = String(bytes, Charsets.UTF_8)
            val title = meta(html, "og:title", "twitter:title")
                ?: Regex("""<title[^>]*>([^<]*)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape)
                ?: return@runCatching null
            val desc = meta(html, "og:description", "twitter:description", "description") ?: ""
            val site = meta(html, "og:site_name") ?: URL(c.url.toString()).host.removePrefix("www.")
            val imgUrl = meta(html, "og:image", "twitter:image")?.let { URL(c.url, it).toString() }
            Card(url, site, title.take(200), desc.take(300), imgUrl?.let { thumb(it) })
        }.getOrNull()
        cache[url] = card
        card
    }

    /** Мініатюра картинки (до 320 px, JPEG) — щоб вкласти в повідомлення. */
    private fun thumb(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 8000
        val bytes = c.inputStream.use { it.readUpTo(4_000_000) }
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
