package ua.dvoie.chat.data

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ua.dvoie.chat.DvoieApp
import ua.dvoie.chat.crypto.Crypto
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Файли через Cloudflare (рішення власника 28.12.2026, docs/CLOUD.md): скачування там безкоштовне, а в Google це найдорожче, що є в Dvoie.
 * Firebase — запас: не взяв, немає місця, не відповідає — той самий зашифрований файл іде туди, як і раніше.
 *
 * Адреса сервера — в маленькому файлі на нашому сайті: перенести чи вимкнути можна без нової версії. Немає файла — усе як було.
 * Кладемо туди лише тому, хто сказав у своєму профілі, що дістається (`cf`): старі версії такої адреси не зрозуміють, а в декого Cloudflare закритий.
 *
 * Адреса файла в повідомленні: `cf/30/<випадкове>/<таємниця>` — особистий чат, таємницею отримувач стирає його, щойно забрав; `cf/14/<випадкове>` — група.
 */
internal object Cloud {
    private const val SITE = "https://dvoie-chat-1611.web.app/cloud.json"
    private const val HOUR = 3_600_000L
    private val ADDRESS = Regex("cf/(30/[A-Za-z0-9_-]{22}/[A-Za-z0-9_-]{22}|14/[A-Za-z0-9_-]{22})")
    private val sp get() = Repo.app.getSharedPreferences("cloud", Context.MODE_PRIVATE)
    private val http by lazy { OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followRedirects(false).build() }

    // ---- адреси ----
    fun mine(path: String?) = path?.startsWith("cf/") == true
    /** Адреса з чужого повідомлення — лише точно такого вигляду й лише свого роду. */
    fun valid(path: String, group: Boolean) = ADDRESS.matches(path) && path.startsWith(if (group) "cf/14/" else "cf/30/")
    fun fresh(group: Boolean) = if (group) "cf/14/${rnd()}" else "cf/30/${rnd()}/${rnd()}"
    private val url64 = Base64.getUrlEncoder().withoutPadding()
    private fun rnd() = url64.encodeToString(Crypto.random(16))
    private fun id(path: String) = path.split('/').let { "${it[1]}/${it[2]}" }
    private fun secret(path: String) = path.split('/').getOrNull(3)
    internal fun proof(path: String) = secret(path)?.let { url64.encodeToString(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }

    // ---- двері ----
    private fun door(by: OkHttpClient = http) = sp.getString("url", null)?.let { CloudDoor(it, by, { Net.online.value }, pass = ::pass) }

    private class Pass(val uid: String, val t: String, val until: Long)
    @Volatile private var held: Pass? = null
    private val passGate = Mutex()
    /** Перепустка на добу від нашої функції в Google. Сам вхід Google на Cloudflare не потрапляє ніколи. */
    private suspend fun pass(fresh: Boolean): String? = passGate.withLock {
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        val soon = System.currentTimeMillis() + 10 * 60_000L
        fun Pass?.fits() = this?.takeIf { it.uid == user.uid && it.until > soon }
        if (!fresh) (held.fits() ?: saved().fits())?.let { held = it; return it.t }
        // збій входу Google — не IOException: без цього він обривав би й надсилання файла, і живий зв'язок, замість піти іншою дорогою
        val token = try { withTimeoutOrNull(10_000) { user.getIdToken(false).await().token } } catch (e: com.google.firebase.FirebaseException) { throw IOException("cloud: sign-in", e) } ?: throw IOException("cloud: no token")
        val r = Request.Builder().url("${DvoieApp.functions}/cloudTicket").header("Authorization", "Bearer $token").build()
        val j = kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) { http.newCall(r).execute().use { if (it.code != 200) throw CloudRefused(it.code, "ticket"); JSONObject(it.body?.string().orEmpty()) } }
        val p = Pass(user.uid, j.getString("t"), j.getLong("exp") * 1000); held = p
        sp.edit().putString("pass", Crypto.ksSeal(JSONObject().put("u", p.uid).put("t", p.t).put("e", p.until).toString().toByteArray())).apply()
        p.t
    }
    private fun saved() = sp.getString("pass", null)?.let { s -> runCatching { JSONObject(String(Crypto.ksOpen(s))).let { Pass(it.getString("u"), it.getString("t"), it.getLong("e")) } }.getOrNull() }

    // ---- чи дістаємось ----
    private val gate = Mutex()
    /** Коли питати знову. Одна невдача на слабкому зв'язку вимикала Cloudflare на цілу годину (31.12.2026): перші два рази питаємо за 5 і 15 хвилин. */
    internal fun again(misses: Int) = when { misses <= 0 -> 12 * HOUR; misses == 1 -> 5 * 60_000L; misses == 2 -> 15 * 60_000L; else -> HOUR }
    /** Де двері, чи відчинені й чи дістаємось до них: раз на пів доби, після невдачі — за 5, 15 хвилин, далі щогодини ([again]). Про це кажемо у профілі: від нього залежить, куди кладуть файли нам. */
    suspend fun check(force: Boolean = false) { gate.withLock {
        val me = Repo.uid ?: return; val now = System.currentTimeMillis(); val misses = sp.getInt("miss", if (sp.getBoolean("shut", false)) 3 else 0)
        if (Repo.inDecoy || !Net.online.value || !force && now - sp.getLong("at", 0L) in 0 until again(misses)) return
        val on = where() ?: run {   // сайт не відповів — лишаємо, як було, але питаємо знову так само: за 5, 15 хвилин
            if (Net.online.value) { sp.edit().putInt("miss", misses + 1).putLong("at", now).apply(); if (misses < 2) Repo.scope.launch { kotlinx.coroutines.delay(again(misses + 1) + 1_000); check() } }
            return
        }
        val ok = on && try { withTimeoutOrNull(15_000) { door()?.open() } == true } catch (_: IOException) { false }
        if (!ok && on && !Net.online.value) return   // зв'язок зник посеред перевірки — це не про Cloudflare
        val miss = if (on && !ok) misses + 1 else 0   // «вимкнено для всіх» — не привід питати щогодини
        sp.edit().putBoolean("ok", ok).putInt("miss", miss).remove("shut").putLong("at", now).apply()
        if (miss in 1..2) Repo.scope.launch { kotlinx.coroutines.delay(again(miss) + 1_000); check() }   // самі, не чекаючи, доки мережа блимне чи застосунок відкриють знову
        if (sp.getString("told", null).let { it != "$me:$ok" && (on || it != null) } && Repo.tellCloud(ok)) sp.edit().putString("told", "$me:$ok").apply()
        if (ok) Repo.scope.launch { sweep() }
        if (live) Live.start() else Live.stop()
    } }
    /** Адреса з сайту. false — вимкнено (стару пам'ятаємо: там ще лежать надіслані файли), null — не дізнались. */
    private suspend fun where(): Boolean? {
        val s = if (DvoieApp.emu) File(Repo.app.filesDir, "cloud").takeIf { it.exists() }?.readText()?.let { """{"url":"${it.trim().substringBefore(' ')}","files":1,"live":${if (it.trim().endsWith(" files")) 0 else 1}}""" } ?: return false
            else try { kotlinx.coroutines.runInterruptible(kotlinx.coroutines.Dispatchers.IO) { http.newCall(Request.Builder().url(SITE).build()).execute().use { if (it.code == 200) it.body?.string().orEmpty().take(2_000) else if (it.code == 404) "" else null } } } catch (_: IOException) { null } ?: return null
        val j = runCatching { JSONObject(s) }.getOrNull() ?: return false
        val u = j.optString("url").trimEnd('/').takeIf { it.startsWith("https://") || DvoieApp.emu } ?: return false
        sp.edit().putString("url", u).putBoolean("files", j.optInt("files") == 1).putBoolean("live", j.optInt("live") == 1).apply()
        return j.optInt("files") == 1 || j.optInt("live") == 1
    }

    /** До цієї миті кладемо у Firebase: місце скінчилось або двері не відчиняються. */
    @Volatile private var rest = 0L
    private fun trouble(e: IOException) {
        val now = System.currentTimeMillis(); val day = 24 * HOUR
        rest = if (e is CloudRefused && e.why in setOf("day", "user")) (now / day + 1) * day else now + if (e is CloudRefused && e.why == "cap") HOUR else 10 * 60_000L
        Metrics.tally("cf_no"); if (e !is CloudRefused || e.code != 507) Repo.logError("cloud", e)
    }

    private val peers = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private suspend fun reaches(u: String): Boolean {
        val now = System.currentTimeMillis()
        peers[u]?.let { (yes, at) -> if (now - at < if (yes) 6 * HOUR else 10 * 60_000L) return yes }
        val yes = withTimeoutOrNull(5_000) { withFallback<Boolean?>(null) { Repo.fetchProfile(u)?.cloud } } ?: return false
        peers[u] = yes to now; return yes
    }
    /** Чи класти файл цього чату на Cloudflare: дістаємось ми й усі, кому він призначений. */
    suspend fun takes(chatId: String): Boolean {
        if (!sp.getBoolean("ok", false) || !sp.getBoolean("files", false) || System.currentTimeMillis() < rest || !Net.online.value) return false
        val others = (if (Groups.isGroupId(chatId)) Groups.membersOf(chatId).map { it.uid } else chatId.split('_')).filter { it != Repo.uid }
        return others.isNotEmpty() && coroutineScope { others.map { async { reaches(it) } }.awaitAll().all { it } }
    }

    // ---- живий зв'язок ----
    val live get() = sp.getBoolean("ok", false) && sp.getBoolean("live", false)
    fun line(down: () -> Unit, hear: (JSONObject) -> Unit) = sp.getString("url", null)?.let { LiveLine(it, http, { Net.online.value }, pass = ::pass, down = down, hear = hear) }

    // ---- файли ----
    @Volatile private var heard = 0L
    /**
     * Коротке «ти тут?» перед файлом, якщо понад хвилину не чули відповіді. Після переходу з Wi‑Fi на мобільний старе з'єднання вже мертве, але байти
     * «приймає»: без цього файл чекав 90 с (наскрізний тест 28.12). Не відповів — старі з'єднання геть і ще одна спроба новим.
     */
    private suspend fun awake(d: CloudDoor) {
        if (System.nanoTime() - heard < 60_000_000_000L && heard != 0L) return
        repeat(2) {
            if (withTimeoutOrNull(5_000) { try { d.open() } catch (_: IOException) { false } } == true) { heard = System.nanoTime(); return }
            http.connectionPool.evictAll()
        }
        throw IOException("cloud: silence")
    }
    /** Окреме, щоразу нове з'єднання: старе могло вмерти, хоч байти ще «приймає». */
    private val probe by lazy { http.newBuilder().connectionPool(okhttp3.ConnectionPool(0, 1, TimeUnit.SECONDS)).build() }
    /**
     * Cloudflare мовчить (адресу закрито, пакети губляться, з'єднання вмерло посеред файла) — не чекаємо хвилинами (28.12, наскрізний тест: 77 і 70 с).
     * Десять секунд без руху — питаємо новим з'єднанням «ти тут?»; двічі поспіль ні — здаємось, а далі вирішує той, хто кликав. Відповідає — чекаємо до хвилини.
     */
    private suspend fun alive(work: suspend (mark: () -> Unit) -> Unit) = coroutineScope {
        val last = java.util.concurrent.atomic.AtomicLong(System.nanoTime()); fun quiet() = (System.nanoTime() - last.get()) / 1_000_000
        val dog = launch {
            var deaf = 0
            while (true) {
                delay(1_000); if (quiet() < 10_000) { deaf = 0; continue }
                deaf = if (withTimeoutOrNull(6_000) { try { door(probe)?.open() } catch (_: IOException) { false } } == true) 0 else deaf + 1
                if (quiet() > 60_000 || deaf >= 2 && quiet() >= 10_000) { http.connectionPool.evictAll(); throw IOException("cloud: silence") }
            }
        }
        work { last.set(System.nanoTime()) }; dog.cancel()
    }

    /** false — не взяв, кладемо у Firebase. Виняток — обірвалось, коли частину вже прийнято: [kept] було, продовжимо звідти, щойно буде зв'язок. */
    suspend fun put(path: String, f: File, sent: (Long) -> Unit, kept: () -> Unit): Boolean {
        var moved = false
        val d = door() ?: return false
        try { awake(d); alive { mark -> d.put(id(path), proof(path), f, { mark(); sent(it) }) { if (it > 0) moved = true; kept() } }; heard = System.nanoTime(); Metrics.tally("up_cf"); return true }
        catch (e: IOException) {
            heard = 0L
            if (moved && e !is CloudRefused && e !is CloudGone) throw e
            trouble(e); drop(path); return false
        }
    }
    suspend fun get(path: String, to: File, got: (Long, Long) -> Unit = { _, _ -> }) {
        if (door() == null) check(force = true)
        val d = door() ?: throw IOException("cloud: no address")
        awake(d); alive { mark -> d.get(id(path), to) { a, b -> mark(); got(a, b) } }; heard = System.nanoTime()
    }

    /** Там він більше не потрібен (забрали, передумали). Не вийшло зараз — зітремо згодом: місця обмаль, а чекати строку — місяць. */
    fun drop(path: String) {
        synchronized(this) { sp.edit().putStringSet("rm", (sp.getStringSet("rm", null).orEmpty().toList() + path).takeLast(500).toSet()).apply() }
        Repo.scope.launch { sweep() }
    }
    private val sweeping = Mutex()
    private suspend fun sweep() { sweeping.withLock {
        for (p in sp.getStringSet("rm", null).orEmpty().toList()) {
            // стерто чи відмовлено назавжди; збій сервера, забагато запитів чи адреси ще немає — спробуємо згодом
            val done = try { (door() ?: return).delete(id(p), secret(p)); true } catch (e: CloudRefused) { e.code in 400..499 && e.code != 401 && e.code != 429 && e.why != "ticket" } catch (_: IOException) { false }
            if (!done) return
            synchronized(this) { sp.edit().putStringSet("rm", sp.getStringSet("rm", null).orEmpty() - p).apply() }
        }
    } }

    // ---- інтернет є, а Cloudflare мовчить ----
    private fun once(what: String, every: Long): Boolean {
        val now = System.currentTimeMillis(); if (now - sp.getLong(what, 0L) in 0 until every) return false
        sp.edit().apply { sp.all.forEach { (k, v) -> if ((k.startsWith("w_") || k.startsWith("a_")) && v is Long && now - v > 48 * HOUR) remove(k) }; putLong(what, now) }.apply(); return true
    }
    /** Файл чекає там, куди ми не дістаємось: кажемо про це у профілі й просимо покласти саме його у Firebase. */
    /** [clear] — не дійшла чітка копія, стиснута вже є. У групі не просимо: стиснуте лишається. */
    suspend fun lost(m: Msg, clear: Boolean = false) {
        if (m.once || !Net.online.value || clear && Groups.isGroupId(m.chatId)) return
        check(force = true); val n = misses.merge(m.id, 1, Int::plus)!!
        // двері відповідають, а сам файл двічі не віддали — теж просимо Firebase: інакше ходили б по колу
        if (sp.getBoolean("ok", false) && n < 2 || !Net.online.value || !once("w_${m.id}", 6 * HOUR)) return
        misses.remove(m.id)
        if (Groups.isGroupId(m.chatId)) Passing.ask(m, google = true) else Repo.control(m.chatId, JSONObject().put("k", "want").put("target", m.id).apply { if (clear) put("hq", 1) })
    }
    private val misses = ConcurrentHashMap<String, Int>()
    private val again = Mutex()
    /** Співрозмовник до Cloudflare не дістається: доки не дізнаємось іншого — усе йому через Firebase. */
    private fun away(chat: String) = chat.split('_').forEach { peers.remove(it) }
    /** Просять ще раз саме чітку копію: true — кладемо (не частіше ніж раз на годину, хоч би скільки просили). */
    fun clearAgain(m: Msg): Boolean { away(m.chatId); return m.localPath?.let { File(it).isFile } == true && once("a_${m.id}", HOUR) }
    /** Співрозмовник не дістається до Cloudflare — кладемо цей файл у Firebase ще раз. Прохання записуємо: конверт уже списано, і вдруге про нього не нагадають. */
    suspend fun again(m: Msg) {
        away(m.chatId)
        synchronized(this) { sp.edit().putStringSet("re", sp.getStringSet("re", null).orEmpty() + m.id).commit() }
        payAgain()
    }
    /** Те, що просили покласти ще раз, а не вийшло: після появи мережі й на старті. */
    suspend fun payAgain() { if (Repo.inDecoy) return; for (id in sp.getStringSet("re", null).orEmpty().toList()) {
        val m = Repo.dao.msg(id); if (m != null && !m.deleted && !giveAgain(m)) continue
        synchronized(this) { sp.edit().putStringSet("re", sp.getStringSet("re", null).orEmpty() - id).apply() }
    } }
    /** false — не вийшло саме зараз. */
    private suspend fun giveAgain(m: Msg): Boolean { again.withLock {
        val now = System.currentTimeMillis()
        if (m.once || m.localPath?.let { File(it).isFile } != true || now - sp.getLong("a_${m.id}", 0L) in 0 until HOUR) return true
        val u = Repo.reupload(m, google = true) ?: return false
        once("a_${m.id}", HOUR)
        Repo.control(m.chatId, JSONObject().put("k", "have").put("target", m.id).put("p", u.first).put("key", u.second).put("hs", u.third)); return true
    } }

    /** Вийшли з акаунта: у пам'яті — нічого про попередню людину. Налаштування прибирає [Keepsake]. */
    fun leave() { rest = 0L; heard = 0L; peers.clear(); misses.clear(); held = null }
    /** Що в «cloud» стосується саме акаунта; адреса сервера й вимикачі — спільні. */
    internal fun personal(k: String) = k !in setOf("url", "files", "live")
    /** Лише для перевірок. */
    internal fun forget() { rest = 0L; heard = 0L; peers.clear(); held = null; sp.edit().clear().commit() }
}
