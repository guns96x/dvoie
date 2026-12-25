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
    private const val MAX_CARRY = 1000
    private const val MAX_CARRY_BYTES = 48L * 1024 * 1024
    private const val MAX_ENV = 65_536   // голосове чи фото, стиснуте (Lite.MESH); телефони до 2.23.2 таких не несуть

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
    /** Скільки телефонів зустріли, відколи мережу ввімкнено. */
    val metCount = mutableIntStateOf(0)
    /** Чому радіо не працює: "perm" — дозвіл, "radio" — збій; null — усе гаразд. */
    val trouble = mutableStateOf<String?>(null)
    /** Змінилось щось у дорозі (узяли, доставлено) — рядкам у чаті перечитати [took]. */
    val tick = mutableIntStateOf(0)
    /** Скільки отримано напряму (без сервера) — для перевірок. */
    @Volatile var direct = 0
    /** Лише для наскрізних перевірок (E2E): сервер «недоступний», усе — у мережу. */
    @Volatile var testNoServer = false

    private val scope = safeScope("mesh", Dispatchers.IO)
    /** Шлях конверта — лише в налагоджувальній збірці. */
    private inline fun dbg(t: () -> String) { if (ua.dvoie.chat.BuildConfig.DEBUG) ua.dvoie.chat.data.Log.i("MESH", t()) }
    private val lock = Mutex()
    private lateinit var ctx: Context
    private lateinit var dir: File
    private val ownDir get() = File(dir, "own").apply { mkdirs() }
    private val carryDir get() = File(dir, "carry").apply { mkdirs() }
    /** Підтвердження: [a] — далі нести не треба; [g] — отримав сам адресат (порожнє — ще не знаємо), [gc] — чим це перевірити. */
    private class Ack(val a: String, val until: Long, val gc: String, @Volatile var g: String) {
        fun json(i: String): JSONObject = JSONObject().put("i", i).put("a", a).also { if (g.isNotEmpty()) it.put("g", g) }
    }
    private val acks = ConcurrentHashMap<String, Ack>()
    private val heard = Rumours()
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
        // конверти (до 48 МБ чужих) читаємо не в головному потоці: раніше на це чекав увесь запуск застосунку
        scope.launch { sweep(); relayKey() }
    }

    fun setOn(c: Context, v: Boolean) {
        ua.dvoie.chat.data.Metrics.count(if (v) "mesh_on" else "mesh_off")
        on.value = v
        sp().edit().putBoolean("on", v).apply()
        if (v) MeshService.start(c) else MeshService.stop(c)
    }

    // ---------- ключі ----------

    /** Уже відкритий ключ і чий він: на групу з 30 людей апаратне сховище відкривали 30 разів поспіль. */
    @Volatile private var relay: Pair<String, Pair<String, ByteArray>>? = null

    /** Мій ключ для сервера (kid + relayKey): видає функція meshKey, береже Keystore. Немає й немає мережі — null. */
    suspend fun relayKey(): Pair<String, ByteArray>? {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return null
        relay?.let { (whose, k) -> if (whose == user.uid) return k }
        val kid = sp().getString("kid", null)
        val k = sp().getString("rk", null)
        val owner = sp().getString("kuid", null)   // чий ключ; до 2.20.0 не записували
        val saved = if (kid != null && k != null && (owner == null || owner == user.uid)) runCatching { kid to Crypto.ksOpen(k) }.getOrNull() else null
        // чужий ключ (на телефоні змінили акаунт) сервер відхиляє — беремо свій
        if (saved != null && owner != null) { relay = user.uid to saved; return saved }
        if (!Net.online.value) return saved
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
        forgetOwn(); relay = null
        sp().edit().remove("kid").remove("rk").remove("kuid").apply()
    }

    /** Співрозмовник перевстановив застосунок: мого ключа пари в нього вже немає — передамо знову, а його старий більше не діє. */
    fun onPeerReinstalled(chatId: String) {
        if (!::ctx.isInitialized) return
        sp().edit().remove("sent_$chatId").remove("peer_$chatId").apply()
        // готові конверти зашифровано старому телефону — новий їх не прочитає; повідомлення підуть наново
        ownDir.listFiles().orEmpty().filter { f -> runCatching { JSONObject(f.readText()).let { it.optString("pair").ifEmpty { it.optString("chat") } } == chatId }.getOrDefault(false) }.forEach { it.delete() }
        recount()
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
    fun onPeerKey(chatId: String, b64: String, group: String? = null, from: String? = null) {
        val k = runCatching { Crypto.b64d(b64) }.getOrNull()?.takeIf { it.size == 32 } ?: return
        sp().edit().putString("peer_$chatId", Crypto.ksSeal(k)).apply()
        tagCache = -1L to emptyMap()
        shareKeyIfNeeded(chatId, group, from)   // відповідаємо своїм, навіть якщо в мене мережа вимкнена: увімкну без інтернету — і мої конверти вже впізнають
    }

    /** Мережу ввімкнено й інтернет ще є: роздати ключі всім особистим чатам заздалегідь. Без ключа конверт дійде лише через чийсь інтернет, а не напряму. */
    suspend fun shareAll() {
        if (!on.value || !Net.online.value) return
        for (c in Repo.dao.chats()) if (!c.isGroup && c.peerUid.isNotEmpty() && !sp().getBoolean("sent_${c.chatId}", false) && !ua.dvoie.chat.data.Blocks.isBlocked(c.peerUid)) {
            shareKeyIfNeeded(c.chatId); kotlinx.coroutines.delay(500)
        }
        // люди з моїх груп, з якими окремо не листуємось: ключ — через саму групу, лише цій людині
        val me = Repo.uid ?: return
        for (c in Repo.dao.chats()) if (c.isGroup && ua.dvoie.chat.data.Groups.active(c)) for (u in ua.dvoie.chat.data.Groups.members(c).map { it.uid }.takeIf { it.size <= 31 }.orEmpty()) {   // більшим групам меш конвертів не носить
            if (u == me || sp().getBoolean("sent_${pair(me, u)}", false) || ua.dvoie.chat.data.Blocks.isBlocked(u)) continue
            shareKeyIfNeeded(pair(me, u), c.chatId, u); kotlinx.coroutines.delay(500)
        }
    }

    /** Після звичайної відправки (є мережа): передати співрозмовникові мій ключ пари, якщо ще не передавали. */
    private val sharing = ConcurrentHashMap.newKeySet<String>()
    fun shareKeyIfNeeded(chatId: String, group: String? = null, to: String? = null) {
        if (sp().getBoolean("sent_$chatId", false) || !sharing.add(chatId)) return
        val k = myPairKey(chatId)
        scope.launch {
            try { if (Repo.sendMeshKey(chatId, Crypto.b64e(k), group, to)) sp().edit().putBoolean("sent_$chatId", true).apply() }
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

    /** Ключ пари — на двох людей, а не на чат: ним користуються і в особистому, і в спільних групах. */
    fun pair(a: String, b: String) = listOf(a, b).sorted().joinToString("_")
    /** Конверт групового повідомлення — окремий кожному: «<id повідомлення>_<uid отримувача>». */
    fun groupId(docId: String, to: String) = "${docId}_$to"
    /** Мої конверти цього повідомлення: в особистому один, у групі — по одному на людину. */
    private fun ownOf(docId: String): List<File> = File(ownDir, "$docId.json").takeIf { it.exists() }?.let { listOf(it) }
        ?: ownDir.list().orEmpty().filter { it.startsWith("${docId}_") }.map { File(ownDir, it) }
    /** Комусь іще не дійшло. */
    fun left(docId: String): Boolean = ownOf(docId).isNotEmpty()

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
    suspend fun offerOwn(chatId: String, docId: String, from: String, to: String, body: Map<String, Any>, pair: String = chatId): Boolean {
        if (!on.value || (body["v"] as? Number)?.toInt() != 2) return false
        val f = File(ownDir, "$docId.json")
        // вже доставлено (✓ чи ✓✓ прийшло, поки звичайна відправка чекала сервера) — другого конверта не робимо
        if (f.exists() || acks.containsKey(docId)) return true
        val (kid, rk) = relayKey() ?: return false
        val now = System.currentTimeMillis()
        val header = JSONObject().put("chat", chatId).put("from", from).put("to", to)
            .put("v", 2).put("st", (body["st"] as Number).toInt()).put("ct", body["ct"] as String)
        // ключ пари — лише якщо співрозмовник його вже отримав, інакше він не впізнає конверт
        val pk = if (sp().getBoolean("sent_$pair", false)) myPairKey(pair) else null
        val env = MeshCrypto.build(docId, now + TTL, kid, rk, pk, header, now)
        if (env.toString().length > MAX_ENV) return false
        if (!lock.withLock { keep(f, docId, JSONObject().put("env", env).put("body", JSONObject(body)).put("chat", chatId).put("pair", pair).toString()) }) return true
        recount()
        MeshLink.spread(env); MeshLink.kick(fresh = true)
        return true
    }

    /**
     * Групове повідомлення: конверт склали КОЖНОМУ, кому звичайною дорогою ще не дійшло. Лише тоді «усі конверти підтверджено» означає «дійшло всім»:
     * без цієї позначки 11-й учасник, якому конверта й не складали, вважався таким, що отримав (знахідка Astra, 24.12.2026).
     */
    fun whole(docId: String) = sp().edit().putLong("all_$docId", System.currentTimeMillis()).apply()
    fun isWhole(docId: String) = sp().contains("all_$docId")

    /**
     * Записати конверт. false — його тим часом підтвердили: [addAck] спершу записує підтвердження, а тоді прибирає файл, тож перевірка після запису
     * ловить будь-який порядок. Без неї доставлене оживало й ходило в ефірі до кінця строку (знахідка Astra, 23.12.2026).
     */
    private fun keep(f: File, id: String, text: String): Boolean {
        // спершу поруч, тоді на місце: хто читає саме зараз, бачить або старе, або нове, а не половину
        val t = File(dir, "$id.tmp"); t.writeText(text)
        if (!t.renameTo(f)) { f.writeText(text); t.delete() }
        if (!acks.containsKey(id)) return true
        f.delete(); recount(); return false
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
                addAck(docId, MeshCrypto.ackToken(ck), env.getLong("e"), env.optString("g"))
            }
        }
        f.delete()
        recount()
    }

    /** Чи це повідомлення зараз іде мережею Dvoie (для значка в бульбашці). */
    fun isOffered(docId: String): Boolean = docId in offered
    /** Мої повідомлення, що мають конверти, — у пам'яті: про це питає кожна бульбашка під час малювання, а раніше щоразу читалась тека на диску. */
    @Volatile private var offered: Set<String> = emptySet()

    private val tookCache = ConcurrentHashMap<String, Int>()
    /** Скільки телефонів узяли моє повідомлення просто від мене. Ще не знаємо — 0, а число дорахуємо у фоні. */
    fun took(docId: String): Int = tookCache[docId] ?: 0.also { if (tookCache.putIfAbsent(docId, 0) == null) scope.launch { countTook(docId) } }
    private fun countTook(docId: String) {
        val n = ownOf(docId).maxOfOrNull { f -> runCatching { JSONObject(f.readText()).optJSONArray("who")?.length() }.getOrNull() ?: 0 } ?: 0
        if (tookCache.put(docId, n) != n) tick.intValue++
    }
    /** Сусід [who] забрав конверт: для свого — рахуємо. */
    internal fun handed(id: String, who: String) {
        val f = File(ownDir, "$id.json"); if (!f.exists()) return
        scope.launch { lock.withLock { runCatching {
            val j = JSONObject(f.readText()); val w = j.optJSONArray("who") ?: JSONArray()
            if ((0 until w.length()).none { w.optString(it) == who } && keep(f, id, j.put("who", w.put(who)).toString())) countTook(id.substringBefore('_'))
        } } }
    }
    /** Конверт за id (свій чи чужий) — надіслати ще раз, якщо передача обірвалась. */
    internal fun envOf(id: String): JSONObject? = listOf(File(ownDir, "$id.json"), File(carryDir, "$id.json")).firstOrNull { it.exists() }
        ?.let { f -> runCatching { JSONObject(f.readText()).let { it.optJSONObject("env") ?: it } }.getOrNull() }
    internal fun met() { metCount.intValue++ }

    // ---------- обмін ----------

    /** Що в мене є (свої + чужі) — id. */
    fun inventory(): List<String> =
        (ownDir.list().orEmpty().toList() + carryDir.list().orEmpty().toList()).map { it.removeSuffix(".json") }

    /** Підтвердження для сусіда — найсвіжіші 1000 (решта давно розійшлась) і чутки. */
    fun ackList(): JSONArray = JSONArray().also { a ->
        acks.entries.sortedByDescending { it.value.until }.take(1000).forEach { (i, p) -> a.put(p.json(i)) }
        heard.list().forEach { a.put(it) }
    }

    /** Що передати сусідові, у якого вже є [has]: спершу свої, потім чужі від найсвіжіших. Читаємо по одному — разом це десятки мегабайтів пам'яті. */
    fun toSend(has: Set<String>): Sequence<JSONObject> {
        val own = ownDir.listFiles().orEmpty().asSequence().filter { it.name.removeSuffix(".json") !in has }
            .mapNotNull { runCatching { JSONObject(it.readText()).getJSONObject("env") }.getOrNull() }
        val carry = carryDir.listFiles().orEmpty().filter { it.name.removeSuffix(".json") !in has }
            .sortedByDescending { it.lastModified() }.asSequence()
            .mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }
            .filter { it.optInt("h", 0) < MeshCrypto.MAX_HOPS }
        return own + carry
    }

    /** Сусід розповів, що доставлено: перевіряємо токени, прибираємо копії й кажемо далі. */
    fun onAcks(a: JSONArray, from: String? = null) {
        val fresh = JSONArray()
        for (n in 0 until minOf(a.length(), 2000)) {
            val o = a.optJSONObject(n) ?: continue
            val i = o.optString("i"); val tok = o.optString("a"); val g = o.optString("g")
            if (!i.matches(ID)) continue
            val had = acks[i]
            if (had != null) {
                if (g.isEmpty() || had.g.isNotEmpty() || !MeshCrypto.ackValid(had.gc, g)) continue
                had.g = g; saveSoon(); mine(i, true); fresh.put(had.json(i)); continue
            }
            val f = File(carryDir, "$i.json").takeIf { it.exists() } ?: File(ownDir, "$i.json").takeIf { it.exists() }
            val env = f?.let { runCatching { JSONObject(it.readText()).let { j -> j.optJSONObject("env") ?: j } }.getOrNull() }
            if (env == null) {
                heard.hear(o)?.let { fresh.put(it) }; continue
            }
            if (MeshCrypto.ackValid(env.optString("a"), tok))
                addAck(i, tok, env.optLong("e"), env.optString("g"), if (MeshCrypto.ackValid(env.optString("g"), g)) g else "", tell = false)?.let { fresh.put(it) }
        }
        MeshLink.spreadAcks(fresh, from)
    }
    private val ID = Regex("[A-Za-z0-9_-]{8,64}")

    /** Підтвердження мого повідомлення — у чат: ✓ дійшло до інтернету чи ✓✓ отримав адресат. */
    private fun mine(id: String, got: Boolean) { scope.launch { Repo.meshState(id, got) } }

    /** Конверт від сусіда. Мій — показати; чужий — понести далі. */
    suspend fun receive(env: JSONObject, from: String? = null) {
        val now = System.currentTimeMillis()
        if (!MeshCrypto.sane(env, now, MAX_ENV)) return
        val id = env.getString("i")
        // «доставлено» прийшло раніше за сам конверт: нести його вже нікуди
        heard.take(id)?.let { h -> if (!acks.containsKey(id) && MeshCrypto.ackValid(env.optString("a"), h.optString("a"))) {
            addAck(id, h.optString("a"), env.getLong("e"), env.optString("g"), h.optString("g").takeIf { MeshCrypto.ackValid(env.optString("g"), it) }.orEmpty()); return } }
        if (acks.containsKey(id) || File(ownDir, "$id.json").exists() || File(carryDir, "$id.json").exists()) { dbg { "уже знаю ${id.take(8)}: підтверджено ${acks.containsKey(id)}" }; return }
        val chatId = env.optString("t").takeIf { it.isNotEmpty() }?.let { tags(now)[it] }
        if (chatId != null) {
            val pk = peerKey(chatId)
            val o = pk?.let { MeshCrypto.openDirect(env, it) }
            val had = o != null && Repo.dao.msg(id) != null   // уже прийшло сервером — лише підтвердити
            if (o != null && Repo.receiveMesh(chatId, id, o.header)) {
                if (!had) direct++
                addAck(id, o.ack, env.getLong("e"), env.optString("g"), o.got)
                return
            }
        }
        env.put("h", env.optInt("h", 0) + 1)
        if (!lock.withLock { keep(File(carryDir, "$id.json"), id, env.toString()).also { trim() } }) return
        recount(); dbg { "несу ${id.take(8)}, інтернет ${Net.online.value}" }
        MeshLink.spread(env, from)   // далі — тієї ж миті, а не з наступною зустріччю
        if (Net.online.value) scope.launch { flush() } else MeshLink.kick(fresh = true)
    }

    // ---------- шлюз ----------

    private val flushing = Mutex()
    /** Сервер не прийняв (зайнятий, денна межа, ледь живий зв'язок) — щоразу чекаємо вдвічі довше, до пів години: інакше та сама пачка йшла б кожні 30 с і їла трафік. */
    @Volatile private var flushAfter = 0L
    @Volatile private var refused = 0
    /** Конверти, про які сервер нічого не сказав (межа їхнього відправника): до них вертаємось за годину. */
    private val later = ConcurrentHashMap<String, Long>()
    private const val BATCH = 300_000L   // байтів за раз: на слабкому зв'язку мегабайт не встигав піти, і не йшло нічого

    /** Є інтернет — віддати серверу все чуже, що несемо. [fresh] — зв'язок щойно з'явився: старі відмови не рахуються. */
    suspend fun flush(fresh: Boolean = false) {
        if (fresh) { flushAfter = 0L; refused = 0 }
        if (!Net.online.value || carryDir.list().isNullOrEmpty() || System.currentTimeMillis() < flushAfter) return
        if (!flushing.tryLock()) return
        val now = System.currentTimeMillis(); later.entries.removeIf { it.value < now }
        val tried = HashSet<String>(later.keys); var whole = false
        try {
            val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return
            val token = runCatching { user.getIdToken(false).await().token }.getOrNull() ?: return
            // поки віддавали, могли прийти нові — віддаємо й їх зараз, а не за пів хвилини; кожен — раз за захід
            while (true) {
                val batch = carryDir.listFiles().orEmpty().filter { it.name !in tried }.sortedByDescending { it.lastModified() }.take(20).ifEmpty { break }
                    .let { l -> var sum = 0L; l.takeWhile { f -> (sum == 0L || sum + f.length() <= BATCH).also { sum += f.length() } } }
                batch.forEach { tried += it.name }
                val envs = batch.mapNotNull { runCatching { JSONObject(it.readText()) }.getOrNull() }
                val r = runCatching { post("meshRelay", JSONObject().put("env", JSONArray(envs)), token) }.onFailure { dbg { "шлюз: $it" } }.getOrNull()
                    ?: run { flushAfter = System.currentTimeMillis() + (30_000L shl refused.coerceAtMost(6)).coerceAtMost(1_800_000L); refused++; return }
                refused = 0
                dbg { "шлюз: дав ${envs.map { it.optString("i").take(8) }} → $r".take(400) }
                val ok = r.optJSONArray("ok") ?: JSONArray()
                for (n in 0 until ok.length()) ok.optJSONObject(n)?.let { o ->
                    val i = o.optString("i")
                    val env = envs.firstOrNull { it.optString("i") == i } ?: return@let
                    if (MeshCrypto.ackValid(env.optString("a"), o.optString("a"))) {
                        addAck(i, o.optString("a"), env.optLong("e"), env.optString("g"))
                        helped.intValue += 1
                    }
                }
                val bad = r.optJSONArray("bad") ?: JSONArray()
                for (n in 0 until bad.length()) bad.optString(n).takeIf { it.matches(ID) }?.let { File(carryDir, "$it.json").delete() }
                batch.forEach { if (it.exists()) later[it.name] = System.currentTimeMillis() + 3_600_000L }
            }
            sp().edit().putInt("helped", helped.intValue).apply(); whole = true
        } finally {
            flushing.unlock()
            recount()
            // прийшло між останнім поглядом і відмиканням
            if (whole && Net.online.value && carryDir.list().orEmpty().any { it !in tried }) scope.launch { flush() }
        }
    }

    // ---------- службове ----------

    /** Нове підтвердження: копії геть, моє — у чат, сусідам — одразу. null — уже знали. */
    private fun addAck(id: String, token: String, exp: Long, gc: String = "", g: String = "", tell: Boolean = true): JSONObject? {
        val my = File(ownDir, "$id.json").exists()
        val a = Ack(token, maxOf(exp, System.currentTimeMillis() + MeshCrypto.DAY), gc, g)
        if (acks.putIfAbsent(id, a) != null) return null
        dbg { "підтверджено ${id.take(8)}, мій $my, отримав ${g.isNotEmpty()}" }
        File(carryDir, "$id.json").delete()
        if (my) saveAcks() else saveSoon()   // своє — на диск, доки конверт ще є: інакше після перезапуску «отримано» не було б до чого прикласти
        File(ownDir, "$id.json").delete(); tookCache.remove(id.substringBefore('_'))
        recount(); tick.intValue++
        if (my) mine(id, g.isNotEmpty())
        val j = a.json(id)
        if (tell) MeshLink.spreadAcks(JSONArray().put(j))
        return j
    }

    private fun loadAcks() {
        val now = System.currentTimeMillis()
        runCatching {
            val a = JSONArray(File(dir, "acks.json").readText())
            for (n in 0 until a.length()) a.getJSONObject(n).let {
                if (it.getLong("x") > now) acks[it.getString("i")] = Ack(it.getString("a"), it.getLong("x"), it.optString("gc"), it.optString("g"))
            }
        }
        runCatching {
            val a = JSONArray(File(dir, "heard.json").readText()); val fresh = File(dir, "heard.json").lastModified() > now - 3 * MeshCrypto.DAY
            if (fresh) for (n in 0 until a.length()) heard.restore(a.getJSONObject(n))
        }
    }

    /** Прострочені й уже підтверджені конверти — геть: на старті й раз на кілька годин. Прострочений свій інакше тримав пошук сусідів увімкненим, а нового конверта не давав скласти. */
    internal suspend fun sweep() = lock.withLock {
        val now = System.currentTimeMillis()
        dir.listFiles().orEmpty().forEach { if (it.name.endsWith(".tmp")) it.delete() }
        (carryDir.listFiles().orEmpty().toList() + ownDir.listFiles().orEmpty().toList()).forEach { f: File ->
            val e = runCatching { JSONObject(f.readText()).let { j -> (j.optJSONObject("env") ?: j).getLong("e") } }.getOrDefault(0L)
            val id = f.name.removeSuffix(".json"); val a = acks[id]
            if (a != null && f.parentFile == ownDir) mine(id, a.g.isNotEmpty())   // підтвердили, а позначити повідомлення не встигли
            if (e < now || a != null) f.delete()
        }
        sp().all.filter { (k, v) -> k.startsWith("all_") && (v as? Long ?: 0L) < now - TTL - MeshCrypto.DAY }.keys.takeIf { it.isNotEmpty() }?.let { old -> sp().edit().apply { old.forEach { remove(it) } }.apply() }
        recount()
    }

    /** Ключа для сервера ще немає чи він від іншого акаунта. */
    internal fun needsKey() = sp().getString("rk", null) == null || sp().getString("kuid", null) != Repo.uid
    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Файл підтверджень — цілий щоразу, тож пишемо раз на секунду, а не на кожне: у людному місці вони приходять сотнями. Не встигли — сусід скаже ще раз. */
    private fun saveSoon() { if (saving.compareAndSet(false, true)) scope.launch { kotlinx.coroutines.delay(1_000); saving.set(false); saveAcks() } }

    @Synchronized
    internal fun saveAcks() {
        val now = System.currentTimeMillis()
        acks.entries.removeIf { it.value.until < now }
        val a = JSONArray()
        acks.forEach { (i, p) -> a.put(p.json(i).put("x", p.until).put("gc", p.gc)) }
        runCatching { File(dir, "acks.json").writeText(a.toString()); File(dir, "heard.json").writeText(JSONArray(heard.list()).toString()) }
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
        val own = ownDir.list().orEmpty()
        offered = own.mapTo(HashSet()) { it.removeSuffix(".json").substringBefore('_') }
        waiting.intValue = own.size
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
