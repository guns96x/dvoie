package ua.dvoie.chat.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Файли групи після 14 днів (рішення власника 22.12.2026): на сервері їх уже немає, але вони лишились на телефонах учасників.
 * `gwant` — питаємо всіх, у кого є; `gcan` — «є в мене», тихо лише тому, хто питає; `gsend` — просимо одного; `ghave` — він вивантажив, ось адреса й ключ.
 * Просимо одного за раз, щоб п'ятдесят телефонів не вивантажували те саме.
 *
 * Підмінити файл не можна: у повідомленні з 2.23.2 є його відбиток ([Msg.fileHash]). У старіших відбитка немає — там віримо лише авторові.
 */
object Passing {
    private const val DAY = 86_400_000L
    private const val TRIES = 5
    private const val BIG = 20_000_000L
    private val sp get() = Repo.app.getSharedPreferences("passing", Context.MODE_PRIVATE)
    private val gate = Mutex()
    /** Кого вже попросили вивантажити: id файла → (хто, коли). */
    private val chosen = ConcurrentHashMap<String, Pair<String, Long>>()
    /** Змінилось, що саме питаємо, — підписам під файлами. */
    val tick = mutableStateOf(0)

    private fun state(id: String): JSONObject? = sp.getString("w_$id", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    fun asking(id: String): Boolean = tick.value.let { state(id) != null }
    private fun put(id: String, j: JSONObject?) { sp.edit().apply { if (j == null) remove("w_$id") else putString("w_$id", j.toString()) }.apply(); tick.value++ }   // guard:prefs-text лише лічильник і час; прибирає Keepsake

    /** Чи можна цей файл комусь віддати чи попросити. */
    private fun fit(m: Msg) = Groups.isGroupId(m.chatId) && !m.deleted && !m.once && m.type in setOf("image", "video", "voice", "file", "round", "sticker")
    /** Кому віримо: відбиток звіримо на місці, без нього — лише автор. */
    internal fun trusted(m: Msg, from: String) = m.fileHash != null || m.sender == from

    /** Файла на сервері немає — питаємо в групі. [again] — людина натиснула сама: не чекаємо доби. */
    suspend fun ask(m: Msg, again: Boolean = false, /** До Cloudflare не дістаємось — лише у Firebase. */ google: Boolean = false) = gate.withLock {
        if (Repo.inDecoy || m.fromMe || !fit(m) || !Groups.active(Repo.dao.chat(m.chatId))) return@withLock
        val now = System.currentTimeMillis(); val s = state(m.id) ?: JSONObject()
        val n = s.optInt("n")
        if (!again && (now - s.optLong("t") < DAY || n >= TRIES) || again && now - s.optLong("t") < 60_000) return@withLock
        put(m.id, s.put("n", if (again) 1 else n + 1).put("t", now).also { if (google) it.put("g", 1) }); chosen.remove(m.id)
        // відбитка немає — решту питати марно: приймемо лише від автора
        send(m.chatId, JSONObject().put("k", "gwant").put("target", m.id), if (m.fileHash == null) listOfNotNull(m.sender) else null)
    }

    /** Раз на добу питаємо ще раз: у когось телефон був вимкнений. */
    suspend fun remind() {
        if (Repo.inDecoy) return   // у «порожньому» застосунку цих повідомлень немає — прохання стерлися б
        for (id in sp.all.keys.filter { it.startsWith("w_") }.map { it.removePrefix("w_") }) {
            val m = Repo.dao.msg(id)
            if (m == null || m.deleted || m.localPath != null) put(id, null) else ask(m)
        }
    }

    private suspend fun send(gid: String, j: JSONObject, to: Collection<String>?) { runCatching { Groups.fanout(gid, Repo.uuid(), j, to) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }

    /** Службове від учасника [from]. */
    suspend fun on(gid: String, from: String, k: String, j: JSONObject) {
        if (Repo.inDecoy) return
        val m = Repo.dao.msg(j.optString("target"))?.takeIf { it.chatId == gid && fit(it) } ?: return
        if (Groups.membersOf(gid).none { it.uid == from }) return
        when (k) {
            "gwant" -> if (mine(m)) send(gid, JSONObject().put("k", "gcan").put("target", m.id), listOf(from))
            "gcan" -> {
                if (state(m.id) == null || !trusted(m, from)) return
                val now = System.currentTimeMillis()
                // хтось уже вивантажує; за 10 хв не вийшло — просимо наступного, хто відгукнувся
                val was = chosen.compute(m.id) { _, c -> if (c != null && now - c.second < 10 * 60_000) c else from to now }!!
                if (was.first == from && was.second == now) send(gid, JSONObject().put("k", "gsend").put("target", m.id).also { if (state(m.id)?.optInt("g") == 1) it.put("g", 1) }, listOf(from))
            }
            "gsend" -> if (mine(m)) give(m, from, j.optInt("g") == 1)
            "ghave" -> {
                if (state(m.id) == null || !trusted(m, from)) return
                val p = j.optString("p"); val key = j.optString("key"); if (!Repo.fileAt(p, gid, true) || key.isEmpty()) return
                if (m.fileHash != null && j.optString("hs") != m.fileHash) return
                Repo.found(m, p, key)
            }
        }
    }

    /** Чи віддам: файл цілий, не стиснута копія, і його приймуть (автор або є відбиток). */
    private fun mine(m: Msg) = !m.lite && (m.fromMe || m.fileHash != null) && m.localPath?.let { File(it) }?.let { it.isFile && it.length() > 0 } == true

    /** Відкритий запис (до 24.12.2026) нечинний: ключ файла лежав повз зашифровану базу — прибере [sweep], вивантажимо наново. */
    private fun open(s: String): JSONObject? = runCatching { JSONObject(String(ua.dvoie.chat.crypto.Crypto.ksOpen(s))) }.getOrNull()
    private val giving = Mutex()
    private suspend fun give(m: Msg, to: String, google: Boolean = false) = giving.withLock {
        val now = System.currentTimeMillis(); val f = File(m.localPath!!)
        // уже вивантажували комусь — та сама адреса ще жива (на сервері 14 днів)
        val old = sp.getString("g_${m.id}", null)?.let { open(it) }?.takeIf { now - it.optLong("t") < 10 * DAY && !(google && Cloud.mine(it.optString("p"))) }
        val j = old ?: run {
            val day = now / DAY; val used = if (sp.getLong("day", 0) == day) sp.getInt("used", 0) else 0
            // чужі прохання не мають з'їсти чийсь мобільний інтернет: великі — лише через Wi‑Fi, і не більше 40 файлів на добу
            val metered = Repo.app.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false
            if (used >= 40 || metered && f.length() > BIG || Net.seconds(f.length()) > 600) return@withLock
            val u = Repo.reupload(m, google) ?: return@withLock
            sp.edit().putLong("day", day).putInt("used", used + 1).apply()
            JSONObject().put("p", u.first).put("key", u.second).put("hs", u.third).put("t", now).also { sp.edit().putString("g_${m.id}", ua.dvoie.chat.crypto.Crypto.ksSeal(it.toString().toByteArray())).apply() }   // тут ключ файла: лише зашифровано
        }
        send(m.chatId, JSONObject().put("k", "ghave").put("target", m.id).put("p", j.getString("p")).put("key", j.getString("key")).put("hs", j.getString("hs")), listOf(to))
    }

    fun done(id: String) { if (state(id) != null) put(id, null); chosen.remove(id) }
    /** Старі записи про вивантажене — геть. */
    fun sweep() {
        // кожен запис відкриває ключ телефона — раз на 6 годин, а не на кожне надсилання
        val now = System.currentTimeMillis(); if (now - sp.getLong("swept", 0L) < 6 * 3_600_000L) return
        sp.edit().putLong("swept", now).apply()
        val old = System.currentTimeMillis() - 10 * DAY; sp.edit().apply { sp.all.forEach { (k, v) -> if (k.startsWith("g_") && (open(v as String)?.optLong("t") ?: 0L) < old) remove(k) } }.apply()
    }
}
