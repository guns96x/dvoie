package ua.dvoie.chat.data.mesh

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Net
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.safeScope
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Мережа Dvoie (docs/MESH.md): конверти без інтернету — від телефона до телефона, хто має зв'язок, той вивантажує.
 *
 * Тут — сховище й логіка (без радіо): свої конверти (`own/`), чужі, які несемо (`carry/`), підтвердження доставки,
 * ключі (свій для сервера, ключі пар), шлюз. Радіо — [MeshLink], служба — [MeshService].
 */
object Mesh {
    private const val TTL = 7 * MeshCrypto.DAY
    private const val MAX_CARRY = 500
    private const val MAX_CARRY_BYTES = 8L * 1024 * 1024
    private const val MAX_ENV = 24_576

    /** Мережу ввімкнено (вимикач у налаштуваннях). */
    val on = mutableStateOf(false)
    /** Скільки телефонів із Dvoie зараз поруч. */
    val near = mutableIntStateOf(0)
    /** Скільки чужих конвертів несемо. */
    val carrying = mutableIntStateOf(0)
    /** Скільки своїх чекають (у мережі, ще не підтверджено). */
    val waiting = mutableIntStateOf(0)
    /** Скільки чужих повідомлень уже допомогли доставити. */
    val helped = mutableIntStateOf(0)
    /** Скільки отримано напряму (без сервера) — для перевірок. */
    @Volatile var direct = 0
    /** Лише для наскрізних перевірок (E2E): сервер «недоступний», усе — у мережу. */
    @Volatile var testNoServer = false

    private val scope = safeScope("mesh", Dispatchers.IO)
    private val lock = Mutex()
    private lateinit var ctx: Context
    private lateinit var dir: File
    private val ownDir get() = File(dir, "own").apply { mkdirs() }
    private val carryDir get() = File(dir, "carry").apply { mkdirs() }
    /** Підтвердження: id → (токен, до коли пам'ятати). */
    private val acks = ConcurrentHashMap<String, Pair<String, Long>>()
    private var tagCache: Pair<Long, Map<String, String>> = -1L to emptyMap()

    private fun sp() = ctx.getSharedPreferences("mesh", Context.MODE_PRIVATE)
    private val base get() = if (ua.dvoie.chat.DvoieApp.emu) "http://10.0.2.2:5001/dvoie-chat-1611/europe-central2"
        else "https://europe-central2-dvoie-chat-1611.cloudfunctions.net"

    fun init(c: Context) {
        ctx = c.applicationContext
        dir = File(ctx.filesDir, "mesh").apply { mkdirs() }
        on.value = sp().getBoolean("on", false)
        helped.intValue = sp().getInt("helped", 0)
        loadAcks()
        recount()
        if (on.value) MeshService.start(ctx)
        scope.launch { relayKey() }
    }

    fun setOn(c: Context, v: Boolean) {
        on.value = v
        sp().edit().putBoolean("on", v).apply()
        if (v) MeshService.start(c) else MeshService.stop(c)
    }

    // ---------- ключі ----------

    /** Мій ключ для сервера (kid + relayKey): видає функція meshKey, береже Keystore. Немає й немає мережі — null. */
    suspend fun relayKey(): Pair<String, ByteArray>? {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return null
        val kid = sp().getString("kid", null)
        val k = sp().getString("rk", null)
        val owner = sp().getString("kuid", null)   // чий ключ; до 2.20.0 не записували
        val saved = if (kid != null && k != null && (owner == null || owner == user.uid)) runCatching { kid to Crypto.ksOpen(k) }.getOrNull() else null
        // чужий ключ (на телефоні змінили акаунт) сервер відхиляє — беремо свій
        if (!Net.online.value || (saved != null && owner != null)) return saved
        return runCatching {
            val token = user.getIdToken(false).await().token
            val j = post("meshKey", JSONObject(), token)
            val key = Crypto.b64d(j.getString("key"))
            sp().edit().putString("kid", j.getString("kid")).putString("rk", Crypto.ksSeal(key)).putString("kuid", user.uid).apply()
            j.getString("kid") to key
        }.getOrNull() ?: saved
    }

    /** Екстрене стирання: прибрати свої конверти — у них відкрито видно, у якому чаті писали. Чужі зашифровані, хай доходять. */
    suspend fun forgetOwn() {
        if (!::dir.isInitialized) return
        lock.withLock { ownDir.listFiles().orEmpty().forEach { it.delete() } }
        recount()
    }

    /** Вихід з акаунта: ще й ключ для сервера — наступний акаунт на цьому телефоні отримає свій. */
    suspend fun forgetAccount() {
        if (!::dir.isInitialized) return
        forgetOwn()
        sp().edit().remove("kid").remove("rk").remove("kuid").apply()
    }

    /** Співрозмовник перевстановив застосунок: мого ключа пари в нього вже немає — передамо знову, а його старий більше не діє. */
    fun onPeerReinstalled(chatId: String) {
        if (!::ctx.isInitialized) return
        sp().edit().remove("sent_$chatId").remove("peer_$chatId").apply()
        // готові конверти зашифровано старому телефону — новий їх не прочитає; повідомлення підуть наново
        ownDir.listFiles().orEmpty().filter { f -> runCatching { JSONObject(f.readText()).optString("chat") == chatId }.getOrDefault(false) }.forEach { it.delete() }
        tagCache = -1L to emptyMap()
    }

    /** Мій ключ пари для чату (створюється раз; співрозмовник отримує його через Signal — `meshk`). */
    @Synchronized
    fun myPairKey(chatId: String): ByteArray {
        sp().getString("my_$chatId", null)?.let { s -> runCatching { return Crypto.ksOpen(s) } }
        val k = MeshCrypto.random(32)
        sp().edit().putString("my_$chatId", Crypto.ksSeal(k)).remove("sent_$chatId").apply()
        return k
    }

    /** Ключ пари від співрозмовника: його конверти мені я розгорну сам, коли він поруч. */
    fun onPeerKey(chatId: String, b64: String) {
        val k = runCatching { Crypto.b64d(b64) }.getOrNull()?.takeIf { it.size == 32 } ?: return
        sp().edit().putString("peer_$chatId", Crypto.ksSeal(k)).apply()
        tagCache = -1L to emptyMap()
    }

    /** Після звичайної відправки (є мережа): передати співрозмовникові мій ключ пари, якщо ще не передавали. */
    private val sharing = ConcurrentHashMap.newKeySet<String>()
    fun shareKeyIfNeeded(chatId: String) {
        if (sp().getBoolean("sent_$chatId", false) || !sharing.add(chatId)) return
        val k = myPairKey(chatId)
        scope.launch {
            try { if (Repo.sendMeshKey(chatId, Crypto.b64e(k))) sp().edit().putBoolean("sent_$chatId", true).apply() }
            finally { sharing.remove(chatId) }
        }
    }

    /** Мітки на сьогодні й 8 днів назад → чат (перераховується раз на добу або коли прийшов новий ключ). */
    private fun tags(now: Long): Map<String, String> {
        val day = now / MeshCrypto.DAY
        if (tagCache.first == day) return tagCache.second
        val m = HashMap<String, String>()
        sp().all.keys.filter { it.startsWith("peer_") }.forEach { key ->
            val chatId = key.removePrefix("peer_")
            val k = runCatching { Crypto.ksOpen(sp().getString(key, "")!!) }.getOrNull() ?: return@forEach
            MeshCrypto.tagsFor(k, now).forEach { m[it] = chatId }
        }
        tagCache = day to m
        return m
    }

    private fun peerKey(chatId: String): ByteArray? =
        sp().getString("peer_$chatId", null)?.let { runCatching { Crypto.ksOpen(it) }.getOrNull() }

    // ---------- свої ----------

    /** Той самий шифротекст Signal, що вже пішов у мережу: звичайна відправка бере його ж — ключі не розійдуться. */
    fun bodyFor(docId: String): Map<String, Any>? {
        val f = File(ownDir, "$docId.json").takeIf { it.exists() } ?: return null
        return runCatching {
            val b = JSONObject(f.readText()).getJSONObject("body")
            mapOf<String, Any>("v" to b.getInt("v"), "st" to b.getInt("st"), "ct" to b.getString("ct"))
        }.getOrNull()
    }

    /**
     * Повідомлення не йде (немає інтернету чи він ледь живий) — складаємо конверт для мережі.
     * Лише особисті чати й шифротекст Signal; завелике (фото, довге голосове) — ні.
     */
    suspend fun offerOwn(chatId: String, docId: String, from: String, to: String, body: Map<String, Any>) {
        if (!on.value || (body["v"] as? Number)?.toInt() != 2) return
        val f = File(ownDir, "$docId.json")
        if (f.exists()) return
        val (kid, rk) = relayKey() ?: return
        val now = System.currentTimeMillis()
        val header = JSONObject().put("chat", chatId).put("from", from).put("to", to)
            .put("v", 2).put("st", (body["st"] as Number).toInt()).put("ct", body["ct"] as String)
        // ключ пари — лише якщо співрозмовник його вже отримав, інакше він не впізнає конверт
        val pk = if (sp().getBoolean("sent_$chatId", false)) myPairKey(chatId) else null
        val env = MeshCrypto.build(docId, now + TTL, kid, rk, pk, header, now)
        if (env.toString().length > MAX_ENV) return
        lock.withLock {
            f.writeText(JSONObject().put("env", env).put("body", JSONObject(body)).put("chat", chatId).toString())
        }
        recount()
        MeshLink.kick(fresh = true)
    }

    /** Сервер прийняв звичайну відправку — конверт більше не потрібен, а носіям — «доставлено». */
    fun ownSent(docId: String) {
        val f = File(ownDir, "$docId.json")
        if (!f.exists()) return
        runCatching {
            val env = JSONObject(f.readText()).getJSONObject("env")
            // токен знаю я сам (CK — мій), але не зберігав: розгорнути власний конверт сервер-ключем
            scope.launch {
                val rk = relayKey()?.second ?: return@launch
                val ck = MeshCrypto.open(rk, env.getString("ws"), "dvoie-mesh-ws|$docId")
                addAck(docId, MeshCrypto.ackToken(ck), env.getLong("e"))
            }
        }
        f.delete()
        recount()
    }

    /** Чи це повідомлення зараз іде мережею Dvoie (для значка в бульбашці). */
    fun isOffered(docId: String): Boolean = ::dir.isInitialized && File(ownDir, "$docId.json").exists()

    // ---------- обмін ----------

    /** Що в мене є (свої + чужі) — id. */
    fun inventory(): List<String> =
        (ownDir.list().orEmpty().toList() + carryDir.list().orEmpty().toList()).map { it.removeSuffix(".json") }

    /** Підтвердження для сусіда — найсвіжіші 1000 (решта давно розійшлась). */
    fun ackList(): JSONArray = JSONArray().also { a ->
        acks.entries.sortedByDescending { it.value.second }.take(1000).forEach { (i, p) -> a.put(JSONObject().put("i", i).put("a", p.first)) }
    }

    /** Що передати сусідові, у якого вже є [has]: спершу свої, потім чужі від найсвіжіших. */
    fun toSend(has: Set<String>): List<JSONObject> {
        val own = ownDir.listFiles().orEmpty().filter { it.name.removeSuffix(".json") !in has }
            .mapNotNull { runCatching { JSONObject(it.readText()).getJSONObject("env") }.getOrNull() }
        val carry = carryDir.listFiles().orEmpty().filter { it.name.removeSuffix(".json") !in has }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }
            .filter { it.optInt("h", 0) < MeshCrypto.MAX_HOPS }
        return own + carry
    }

    /** Сусід розповів, що доставлено: перевіряємо токен і прибираємо копії. */
    fun onAcks(a: JSONArray) {
        for (n in 0 until minOf(a.length(), 2000)) {
            val o = a.optJSONObject(n) ?: continue
            val i = o.optString("i"); val tok = o.optString("a")
            if (i.isEmpty() || acks.containsKey(i)) continue
            val f = File(carryDir, "$i.json").takeIf { it.exists() } ?: File(ownDir, "$i.json").takeIf { it.exists() }
            val env = f?.let { runCatching { JSONObject(it.readText()).let { j -> j.optJSONObject("env") ?: j } }.getOrNull() } ?: continue
            if (MeshCrypto.ackValid(env.optString("a"), tok)) addAck(i, tok, env.optLong("e"))
        }
    }

    /** Конверт від сусіда. Мій — показати; чужий — понести далі. */
    suspend fun receive(env: JSONObject) {
        val now = System.currentTimeMillis()
        if (!MeshCrypto.sane(env, now, MAX_ENV)) return
        val id = env.getString("i")
        if (acks.containsKey(id) || File(ownDir, "$id.json").exists() || File(carryDir, "$id.json").exists()) return
        val chatId = env.optString("t").takeIf { it.isNotEmpty() }?.let { tags(now)[it] }
        if (chatId != null) {
            val pk = peerKey(chatId)
            val o = pk?.let { MeshCrypto.openDirect(env, it) }
            val had = o != null && Repo.dao.msg(id) != null   // уже прийшло сервером — лише підтвердити
            if (o != null && Repo.receiveMesh(chatId, id, o.header)) {
                if (!had) direct++
                addAck(id, o.ack, env.getLong("e"))
                return
            }
        }
        lock.withLock {
            File(carryDir, "$id.json").writeText(env.put("h", env.optInt("h", 0) + 1).toString())
            trim()
        }
        recount()
        if (Net.online.value) scope.launch { flush() } else MeshLink.kick(fresh = true)
    }

    // ---------- шлюз ----------

    private val flushing = Mutex()

    /** Є інтернет — віддати серверу все чуже, що несемо (по 50). */
    suspend fun flush() {
        if (!Net.online.value || carryDir.list().isNullOrEmpty()) return
        if (!flushing.tryLock()) return
        try {
            val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return
            val token = runCatching { user.getIdToken(false).await().token }.getOrNull() ?: return
            val files = carryDir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
            for (batch in files.chunked(50)) {
                val envs = batch.mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }
                val r = runCatching { post("meshRelay", JSONObject().put("env", JSONArray(envs)), token) }.getOrNull() ?: return
                val ok = r.optJSONArray("ok") ?: JSONArray()
                for (n in 0 until ok.length()) ok.optJSONObject(n)?.let { o ->
                    val i = o.optString("i")
                    val env = envs.firstOrNull { it.optString("i") == i } ?: return@let
                    if (MeshCrypto.ackValid(env.optString("a"), o.optString("a"))) {
                        addAck(i, o.optString("a"), env.optLong("e"))
                        helped.intValue += 1
                    }
                }
                val bad = r.optJSONArray("bad") ?: JSONArray()
                for (n in 0 until bad.length()) File(carryDir, bad.optString(n) + ".json").delete()
            }
            sp().edit().putInt("helped", helped.intValue).apply()
        } finally {
            flushing.unlock()
            recount()
        }
    }

    // ---------- службове ----------

    private fun addAck(id: String, token: String, exp: Long) {
        acks[id] = token to maxOf(exp, System.currentTimeMillis() + MeshCrypto.DAY)
        File(carryDir, "$id.json").delete()
        File(ownDir, "$id.json").delete()
        saveAcks()
        recount()
    }

    private fun loadAcks() {
        val now = System.currentTimeMillis()
        runCatching {
            val a = JSONArray(File(dir, "acks.json").readText())
            for (n in 0 until a.length()) a.getJSONObject(n).let {
                if (it.getLong("x") > now) acks[it.getString("i")] = it.getString("a") to it.getLong("x")
            }
        }
        // прострочені конверти — геть
        (carryDir.listFiles().orEmpty().toList() + ownDir.listFiles().orEmpty().toList()).forEach { f: File ->
            val e = runCatching { JSONObject(f.readText()).let { j -> (j.optJSONObject("env") ?: j).getLong("e") } }.getOrDefault(0L)
            if (e < now) f.delete()
        }
    }

    private fun saveAcks() {
        val now = System.currentTimeMillis()
        acks.entries.removeIf { it.value.second < now }
        val a = JSONArray()
        acks.forEach { (i, p) -> a.put(JSONObject().put("i", i).put("a", p.first).put("x", p.second)) }
        runCatching { File(dir, "acks.json").writeText(a.toString()) }
    }

    /** Межі сховища чужих: найстаріші й найдальші (більше стрибків) — першими геть. */
    private fun trim() {
        val fs = carryDir.listFiles().orEmpty().sortedBy { it.lastModified() }.toMutableList()
        var bytes = fs.sumOf { it.length() }
        while (fs.size > MAX_CARRY || bytes > MAX_CARRY_BYTES) {
            val f = fs.removeAt(0); bytes -= f.length(); f.delete()
        }
    }

    private fun recount() {
        if (!::dir.isInitialized) return
        carrying.intValue = carryDir.list()?.size ?: 0
        waiting.intValue = ownDir.list()?.size ?: 0
    }

    private suspend fun post(fn: String, body: JSONObject, token: String?): JSONObject = withContext(Dispatchers.IO) {
        val c = URL("$base/$fn").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 15_000; c.readTimeout = 20_000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw java.io.IOException("$fn ${c.responseCode}")
            JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }
}
