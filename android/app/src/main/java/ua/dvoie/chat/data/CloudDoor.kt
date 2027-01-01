package ua.dvoie.chat.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Cloudflare відмовив (немає місця, не той дозвіл) чи відповів не те: повторювати марно, цей файл — через Firebase. */
internal class CloudRefused(val code: Int, val why: String) : IOException("cloud $code $why")
/** Файла там немає: стерли, минув строк або його й не клали. */
internal class CloudGone : IOException("cloud 404")

/**
 * Розмова з файловим сервером на Cloudflare (сервер — `cloud/`, опис — docs/CLOUD.md). Файли — вже зашифровані.
 * Будь-яку дію можна повторити: загубилась відповідь — сервер упізнає той самий файл і вдруге місця не займе.
 * [pass] — перепустка на добу; `true` — та, що є, не підійшла, потрібна нова.
 */
internal class CloudDoor(private val url: String, private val http: OkHttpClient, private val online: () -> Boolean,
                         private val whole: Long = 8L * 1024 * 1024, private val pause: Long = 1_000, private val pass: suspend (fresh: Boolean) -> String?) {

    /** Шматок файла. [sent] — скільки вже пішло саме цього шматка. */
    private class Slice(private val f: File, private val from: Long, private val len: Long, private val sent: (Long) -> Unit) : RequestBody() {
        override fun contentType() = null
        override fun contentLength() = len
        override fun writeTo(sink: BufferedSink) = RandomAccessFile(f, "r").use { r ->
            r.seek(from); val buf = ByteArray(64 * 1024); var gone = 0L
            while (gone < len) {
                val n = r.read(buf, 0, minOf(len - gone, buf.size.toLong()).toInt()); if (n < 0) throw EOFException()
                sink.write(buf, 0, n); gone += n; sent(gone)
            }
        }
    }

    /** Скасували нас — обриваємо й передачу, а не чекаємо її кінця. */
    private suspend fun <T> run(r: Request, read: (Response) -> T): T = suspendCancellableCoroutine { c ->
        val call = http.newCall(r)
        c.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { c.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) { val v = try { response.use(read) } catch (e: Throwable) { c.resumeWithException(e); return }; c.resume(v) }
        })
    }
    private suspend fun request(path: String, fresh: Boolean) = Request.Builder().url(url + path).header("Authorization", "Bearer " + (pass(fresh) ?: throw CloudRefused(401, "pass")))

    private suspend fun ask(how: String, path: String, body: RequestBody? = null, vararg head: Pair<String, String>): String {
        var fresh = false; var tries = 0
        while (true) {
            val r = request(path, fresh).method(how, body ?: if (how == "POST") ByteArray(0).toRequestBody() else null).apply { head.forEach { header(it.first, it.second) } }.build()
            val (code, text) = try { run(r) { it.code to it.body?.string().orEmpty().take(4_000) } }
                catch (e: IOException) { if (++tries > 2 || !online()) throw e; delay(pause * tries); continue }
            when {
                code in 200..299 -> return text
                code == 401 && !fresh -> fresh = true
                code == 404 -> throw CloudGone()
                code in 500..506 && ++tries <= 2 -> delay(pause * tries)   // одиничний збій; 507 — немає місця, чекати марно
                else -> throw CloudRefused(code, runCatching { JSONObject(text).optString("e") }.getOrDefault("").take(20))
            }
        }
    }

    /** Чи відчинено: відповідає саме наш сервер, а не сторінка входу чужого Wi‑Fi. */
    suspend fun open(): Boolean = run(Request.Builder().url("$url/").build()) { it.code == 200 && runCatching { JSONObject(it.body?.string().orEmpty().take(1_000)).optInt("ok") == 1 }.getOrDefault(false) }

    /**
     * Покласти файл [f] під адресою [id]. [proof] — відбиток таємниці, якою отримувач його зітре (у групі — null).
     * Великий іде частинами: [kept] — місце вже за нами й стільки частин там уже є (і з минулих спроб), тож обрив не означає «спочатку».
     */
    suspend fun put(id: String, proof: String?, f: File, sent: (Long) -> Unit, kept: (Int) -> Unit) {
        var took = 0
        val n = f.length(); val del = if (proof == null) emptyArray() else arrayOf("x-del-hash" to proof)
        if (n <= whole) { ask("PUT", "/f/$id", Slice(f, 0, n, sent), *del); return }
        for (round in 1..2) {
            val b = answer(ask("POST", "/f/$id", null, "x-size" to "$n", *del)); val size = b.optLong("part").takeIf { it > 0 } ?: throw CloudRefused(200, "part")
            val have = (b.optJSONArray("done") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }
            val all = ((n + size - 1) / size).toInt(); fun len(i: Int) = if (i < all) size else n - size * (all - 1)
            var gone = have.sumOf { len(it) }; took = have.size; kept(took); if (gone > 0) sent(gone)
            for (i in 1..all) if (i !in have) { ask("PUT", "/f/$id/$i", Slice(f, size * (i - 1), len(i)) { sent(gone + it) }); gone += len(i); kept(++took) }
            // якоїсь частини сервер не записав — дізнаємось якої й дошлемо
            try { ask("POST", "/f/$id/done"); return } catch (e: CloudRefused) { if (e.code != 409 || round == 2) throw e }
        }
    }
    private fun answer(s: String) = runCatching { JSONObject(s) }.getOrElse { throw CloudRefused(200, "answer") }

    /** Забрати файл у [to]. Обірвалось — докачуємо з того самого місця; доки щось приходить, не здаємось. */
    suspend fun get(id: String, to: File, got: (Long, Long) -> Unit) {
        var fresh = false; var tries = 0
        while (true) {
            val have = to.length()
            val r = request("/f/$id", fresh).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
            val code = try { run(r) { res -> if (res.code == 200 || res.code == 206) save(res, to, got); res.code } }
                catch (e: IOException) {
                    if (to.length() > have) tries = 0
                    if (++tries > 3 || !online()) throw e
                    delay(pause * tries); continue
                }
            when {
                code == 200 || code == 206 -> return
                code == 401 && !fresh -> fresh = true
                code == 404 -> throw CloudGone()
                code == 416 && ++tries <= 3 -> to.delete()   // такого місця у файлі немає — спочатку
                code in 500..506 && ++tries <= 3 -> delay(pause * tries)
                else -> throw CloudRefused(code, "get")
            }
        }
    }
    private fun save(res: Response, to: File, got: (Long, Long) -> Unit) {
        val body = res.body ?: throw IOException("no body")
        val more = res.code == 206; var sum = if (more) to.length() else 0L; val all = sum + body.contentLength()
        FileOutputStream(to, more).use { out ->
            val src = body.byteStream(); val buf = ByteArray(64 * 1024)
            while (true) { val n = src.read(buf); if (n < 0) break; out.write(buf, 0, n); sum += n; got(sum, all) }
        }
    }

    /** Стерти: своє — без таємниці, отримане — з таємницею з повідомлення. Уже немає — теж добре. */
    suspend fun delete(id: String, secret: String?) { try { ask("DELETE", "/f/$id", null, *(if (secret == null) emptyArray() else arrayOf("x-del" to secret))) } catch (_: CloudGone) {} }
}
