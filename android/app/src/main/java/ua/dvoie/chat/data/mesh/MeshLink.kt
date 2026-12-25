package ua.dvoie.chat.data.mesh

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionOptions
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionType
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.BuildConfig
import ua.dvoie.chat.data.Net
import ua.dvoie.chat.data.Repo.logError
import ua.dvoie.chat.data.safeScope
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Радіо мережі Dvoie: Nearby Connections (Bluetooth, BLE, Wi‑Fi Direct, спільний Wi‑Fi — що знайдеться), стратегія
 * P2P_CLUSTER (багато до багатьох). Ім'я в ефірі — випадкове на кожен запуск, не ім'я людини.
 *
 * Мережа не має межі: кожен тримає живий зв'язок з кількома сусідами ([MAX_LINKS] — стільки тягне Bluetooth), ті — зі своїми, і нове
 * йде далі тієї ж миті. Сусідів більше, ніж місць, — найдавніший поступається. Живий зв'язок потрібен, доки хтось із двох без інтернету;
 * обидва в мережі — обмінялись і роз'єднались.
 *
 * «Видно» телефон завжди (слабке оголошення), а шукає сусідів лише той, кому є що передати (свої чи чужі конверти).
 * Обмін: `hi` (що в мене є; `v` — версія, `off` — без інтернету) → `ack` (що вже доставлено, частинами) → `env` (чого бракує сусідові) → `done`.
 * Далі живим зв'язком — `env` і `ack`, щойно з'являться. Версії до 2.23.2 (`v` немає): обидва `done` — роз'єднання.
 */
object MeshLink {
    private const val SERVICE = "ua.dvoie.chat.mesh.v1"
    private const val MAX_LINKS = 4
    private const val RESYNC = 3 * 60_000L
    private const val QUIET = 5 * 60_000L
    /** Не чіпати Wi‑Fi й Bluetooth людини: інакше Google сам вмикає вимкнений Wi‑Fi, щоб «прискорити» (спіймав mesh-radio.sh, 23.12.2026). Конверти до 24 КБ — досить і Bluetooth. */
    private const val CALM = ConnectionType.NON_DISRUPTIVE
    private val strategy = Strategy.P2P_CLUSTER
    private val root = safeScope("meshlink", Dispatchers.IO)
    /** Один сеанс радіо: вимкнули чи перезапустили — усе розпочате в ньому скасовано, а запізнілі відповіді Google ([gen]) не чіпають нового. */
    @Volatile private var scope = session()
    @Volatile private var gen = 0
    private fun session() = kotlinx.coroutines.CoroutineScope(root.coroutineContext + kotlinx.coroutines.SupervisorJob(root.coroutineContext[kotlinx.coroutines.Job]))
    private lateinit var ctx: Context
    private val client: ConnectionsClient get() = Nearby.getConnectionsClient(ctx)
    private val random = "d" + MeshCrypto.enc(MeshCrypto.random(6)).replace("/", "_").replace("+", "-").take(8)
    private var me = random
    /** Лише налагоджувальна збірка (tools/e2e/mesh-radio.sh): кого цей телефон «не чує» — так на одному столі виходить ланцюжок. */
    private var deaf = emptySet<String>()
    @Volatile private var running = false
    @Volatile private var advertising = false
    @Volatile private var discovering = false

    private class Peer(val name: String, val off: Boolean) {
        var live = false; var sentDone = false; var gotDone = false
        val since = System.currentTimeMillis()
        @Volatile var used = since
        /** Що сусід уже має: не шлемо двічі. */
        val known: MutableSet<String> = ConcurrentHashMap.newKeySet()
        @Volatile var misses = 0
    }
    private val connected = ConcurrentHashMap<String, Peer>()
    /** Кого радіо зараз бачить: endpointId → ім'я. Не вийшло з'єднатись чи обірвалось — пробуємо ще з [kick], бо вдруге про нього не скажуть. */
    private val found = ConcurrentHashMap<String, String>()
    private val reaching: MutableSet<String> = ConcurrentHashMap.newKeySet()   // до них саме йдемо
    private val names = ConcurrentHashMap<String, String>()                    // endpointId → ім'я (з'єднуємось)
    /** Місця тих, хто саме з'єднується: разом із живими — не більше за [MAX_LINKS]. */
    private val seats = HashMap<String, Any>()   // guard:race-map лише під замком MeshLink
    /** Передаємо: номер передачі → кому й що. «Взяли» рахуємо, коли дійшло, а не коли поклали в чергу радіо. */
    private class Out(val to: String, val name: String, val env: String)
    private val sending = ConcurrentHashMap<Long, Out>()
    /** Ім'я сусіда → коли востаннє обмінялись (щоб не крутити з'єднання з тим самим щохвилини). */
    private val lastSync = ConcurrentHashMap<String, Long>()
    /** До кого не вдається дійти: щоразу чекаємо вдвічі довше (30 с … 10 хв), і новий конверт цього не скидає — інакше радіо їло б батарею марно. */
    private val fails = ConcurrentHashMap<String, Int>()
    private val notBefore = ConcurrentHashMap<String, Long>()
    private fun failed(name: String) { val n = fails.merge(name, 1, Int::plus)!!; notBefore[name] = System.currentTimeMillis() + (30_000L shl (n - 1).coerceAtMost(5)).coerceAtMost(600_000L) }

    // Запуск, зупинка й команди радіо — по одному: інакше «вимкнути» посеред kick() лишало радіо ввімкненим
    @Synchronized fun start(c: Context) {
        ctx = c.applicationContext
        if (running) return
        running = true; gen++; scope = session(); lifecycle = Life(gen)
        if (BuildConfig.DEBUG) {
            fun dbg(n: String) = File(ctx.filesDir, n).takeIf { it.exists() }?.readText()?.trim().orEmpty()
            me = dbg("mesh_name").ifEmpty { random }; deaf = dbg("mesh_deaf").split(',').filter { it.isNotEmpty() }.toSet()
        }
        kick()
    }

    @Synchronized fun stop() {
        if (!::ctx.isInitialized) return
        running = false; discovering = false; advertising = false; gen++; scope.cancel()
        runCatching { client.stopDiscovery(); client.stopAdvertising(); client.stopAllEndpoints() }
        connected.clear(); found.clear(); names.clear(); seats.clear(); sending.clear(); reaching.clear(); fails.clear(); notBefore.clear()
        Mesh.near.intValue = 0
    }

    /** Bluetooth вимкнули й увімкнули — радіо починаємо наново. */
    @Synchronized fun again() { if (running) { stop(); start(ctx) } }

    private fun code(e: Exception) = (e as? ApiException)?.statusCode ?: 0
    /** Радіо не запустилось: людина має це бачити (налаштування), а не «триває пошук». У звіт — раз, а не щопівхвилини. */
    private fun failed(where: String, e: Exception) {
        val was = Mesh.trouble.value; val c = code(e)
        Mesh.trouble.value = if (c in 8029..8039) "perm" else "radio"
        if (was != Mesh.trouble.value) logError(where, e)
    }

    private fun advertise() {
        if (!running || advertising) return
        advertising = true
        client.startAdvertising(me, SERVICE, lifecycle, AdvertisingOptions.Builder().setStrategy(strategy).setLowPower(true).setConnectionType(CALM).build())
            .addOnSuccessListener { if (!discovering) Mesh.trouble.value = null }
            .addOnFailureListener { if (code(it) != ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING) { advertising = false; failed("mesh_adv", it) } }
    }

    /**
     * Чи шукати сусідів. Ощадно: свої в дорозі — безперервно; лише чужі — коли немає інтернету (з ним віддаємо шлюзом),
     * по 30 с із кожних 2 хв ([duty] — з таймера служби). Нічого передавати — лише «видно» (слабке оголошення).
     * [fresh] — з'явився новий конверт: з уже відомими сусідами обмінятись заново, не чекаючи RESYNC.
     */
    @Synchronized fun kick(fresh: Boolean = false, duty: Boolean = true) {
        if (!running) return
        advertise(); rest()
        if (fresh) lastSync.clear()
        // свої в дорозі — шукаємо й з «інтернетом»: вони тут саме тому, що сервер не відповідав (ледь живий зв'язок)
        val want = Mesh.waiting.intValue > 0 || (!Net.online.value && Mesh.carrying.intValue > 0 && duty)
        if (!want) { stopDiscovery(); return }
        if (discovering) { found.forEach { (id, name) -> reach(id, name) }; return }
        discovering = true
        // повна потужність шукає ще й через Wi‑Fi і сама його вмикає; вимкнений — шукаємо лише Bluetooth LE (оголошуємось усі саме ним)
        val wifi = runCatching { (ctx.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).isWifiEnabled }.getOrDefault(false)
        client.startDiscovery(SERVICE, discovery, DiscoveryOptions.Builder().setStrategy(strategy).setLowPower(!wifi).build())
            .addOnSuccessListener { Mesh.trouble.value = null }
            .addOnFailureListener { if (code(it) != ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) { discovering = false; failed("mesh_disc", it) } }
    }

    private fun stopDiscovery() {
        if (!discovering) return
        discovering = false; found.clear()
        runCatching { client.stopDiscovery() }
    }

    /** Живий зв'язок, яким давно нічого не йшло, а в мене є інтернет і нічого не чекає, — відпускаємо: радіо теж їсть батарею. */
    private fun rest() {
        if (!Net.online.value || Mesh.waiting.intValue > 0 || Mesh.carrying.intValue > 0) return
        val now = System.currentTimeMillis()
        connected.filter { it.value.live && now - it.value.used > QUIET }.forEach { drop(it.key) }
    }

    /** Місць немає: поступається той, з ким зв'язок найдовше мовчить (але щойно з'єднаних не чіпаємо). */
    private fun makeRoom(): Boolean {
        val now = System.currentTimeMillis()
        val old = connected.filter { now - it.value.since > 20_000 }.minByOrNull { it.value.used } ?: return false
        drop(old.key); return true
    }

    /** Зайняти місце під зв'язок (вхідний чи вихідний). false — усі зайняті, і поступитись нікому. [push] — чи можна потіснити живого: заради того, до кого досі не дійшли, — ні. */
    @Synchronized private fun seat(id: String, push: Boolean = true): Boolean {
        if (id in seats || connected.containsKey(id)) return true
        if (connected.size + seats.size >= MAX_LINKS && !(push && makeRoom())) return false
        val mine = Any(); seats[id] = mine
        // відповіді так і не було — місце не тримаємо вічно (але лише це: за 40 с його міг зайняти наступний раз)
        scope.launch { delay(40_000); synchronized(this@MeshLink) { if (seats.remove(id, mine)) { (names.remove(id) ?: found[id])?.let { failed(it) }; runCatching { client.disconnectFromEndpoint(id) } } } }
        return true
    }
    @Synchronized private fun unseat(id: String) { seats.remove(id) }

    private fun drop(id: String) { runCatching { client.disconnectFromEndpoint(id) }; gone(id, soon = false) }
    /** [soon] — обірвалось само: живий зв'язок скоро пробуємо знову. */
    private fun gone(id: String, soon: Boolean) {
        val p = connected.remove(id); unseat(id); sending.values.removeIf { it.to == id }
        Mesh.near.intValue = connected.size
        if (p == null) return
        lastSync[p.name] = System.currentTimeMillis() - if (soon && p.live) RESYNC - 15_000 else 0
        found[id]?.let { reach(id, it) }
    }

    /** З'єднатись із тим, кого бачимо. Нещодавно обмінялись — не зараз ([kick] спитає знову). */
    private fun reach(id: String, name: String) {
        val wait = (lastSync[name] ?: 0L) + RESYNC - System.currentTimeMillis()
        if (!running || wait > 20_000 || System.currentTimeMillis() < (notBefore[name] ?: 0L) || linked(id, name) || synchronized(this) { id in seats } || !reaching.add(id)) return
        // обидва бачать одне одного — просить той, чиє ім'я менше; інший — за 6 с, якщо так і не з'єднались. Не вийшло — ще двічі
        scope.launch {
            try {
                delay(wait)
                if (me > name) delay(6_000)
                for (n in 1..3) {
                    if (!running || !found.containsKey(id) || linked(id, name) || !seat(id, push = !fails.containsKey(name))) return@launch
                    val done = kotlinx.coroutines.CompletableDeferred<Boolean>()
                    client.requestConnection(me, id, lifecycle, ConnectionOptions.Builder().setConnectionType(CALM).build()).addOnSuccessListener { done.complete(true) }.addOnFailureListener { done.complete(false) }.addOnCanceledListener { done.complete(false) }
                    if (kotlinx.coroutines.withTimeoutOrNull(20_000) { done.await() } == true) return@launch
                    if (!names.containsKey(id)) unseat(id)   // зустрічний запит саме приймається — місце його
                    if (n == 3) failed(name) else delay(5_000L * n)
                }
            } finally { reaching.remove(id) }
        }
    }
    private fun linked(id: String, name: String) = connected.containsKey(id) || connected.values.any { it.name == name }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE || info.endpointName in deaf) return
            found[id] = info.endpointName; reach(id, info.endpointName)
        }
        override fun onEndpointLost(id: String) { found.remove(id) }
    }

    private var lifecycle = Life(0)
    private class Life(private val g: Int) : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            if (g != gen) { client.rejectConnection(id); return }
            // Довіра — не до радіо, а до шифрування: конверт підробити чи прочитати не можна. Приймаємо всіх своїх (той самий SERVICE), доки є місце.
            if (!running || info.endpointName in deaf || !seat(id)) { client.rejectConnection(id); return }
            names[id] = info.endpointName
            client.acceptConnection(id, payloads)
        }
        override fun onConnectionResult(id: String, r: ConnectionResolution) {
            val good = r.status.isSuccess; var ok = false; var name = id
            synchronized(MeshLink) {
                if (g == gen && running) {
                    name = names.remove(id) ?: found[id] ?: id
                    // місце протермінувалось, і його вже зайняв інший — запізнілому відмовляємо, а не стаємо п'ятим
                    val mine = seats.remove(id) != null
                    ok = good && (mine || connected.size + seats.size < MAX_LINKS)
                    if (ok) { connected[id] = Peer(name, off = !Net.online.value); fails.remove(name); notBefore.remove(name) } else failed(name)   // збій чи в сусіда немає місця — прийдемо пізніше
                }
            }
            if (!ok) { if (good) runCatching { client.disconnectFromEndpoint(id) }; return }
            // той самий телефон під новим номером: старий зв'язок уже мертвий
            connected.filter { it.key != id && it.value.name == name }.keys.forEach { drop(it) }
            Mesh.near.intValue = connected.size; Mesh.met()
            hello(id)
        }
        override fun onDisconnected(id: String) { if (g == gen) gone(id, soon = true) }
    }

    private fun send(id: String, j: JSONObject, out: Out? = null): Boolean {
        val b = j.toString().toByteArray()
        if (b.size > ConnectionsClient.MAX_BYTES_DATA_SIZE) return false
        val p = Payload.fromBytes(b); if (out != null) sending[p.id] = out
        client.sendPayload(id, p).addOnFailureListener { missed(p.id) }; return true
    }
    /** Не дійшло: сусід цього конверта не має. Зв'язок ще живий — повторюємо; раз у раз не виходить — він лише здається живим. */
    private fun missed(payload: Long) {
        val o = sending.remove(payload) ?: return; val p = connected[o.to] ?: return
        p.known.remove(o.env)
        if (++p.misses > 4) { drop(o.to); return }
        scope.launch { delay(3_000L * p.misses); if (connected[o.to] === p) Mesh.envOf(o.env)?.let { give(o.to, p, it) } }
    }

    private fun hello(id: String) {
        val p = connected[id] ?: return
        send(id, JSONObject().put("y", "hi").put("v", 2).put("off", p.off).put("has", JSONArray(Mesh.inventory().take(1000))))
        sayAcks(id, Mesh.ackList())
    }
    private fun sayAcks(id: String, acks: JSONArray) {
        for (from in 0 until acks.length() step 300) {
            val chunk = JSONArray(); for (n in from until minOf(from + 300, acks.length())) chunk.put(acks.get(n))
            send(id, JSONObject().put("y", "ack").put("a", chunk))
        }
    }

    private fun give(id: String, p: Peer, env: JSONObject) {
        val i = env.optString("i")
        if (!p.known.add(i)) return
        if (send(id, JSONObject().put("y", "env").put("e", env), Out(id, p.name, i))) p.used = System.currentTimeMillis() else p.known.remove(i)
    }

    /** Новий конверт — одразу всім, з ким є живий зв'язок (крім того, від кого прийшов). */
    fun spread(env: JSONObject, except: String? = null) = connected.forEach { (id, p) -> if (p.live && id != except) give(id, p, env) }
    /** Нове підтвердження — так само: воно біжить назад до відправника. */
    fun spreadAcks(acks: JSONArray, except: String? = null) { if (acks.length() > 0) connected.forEach { (id, p) -> if (p.live && id != except) sayAcks(id, acks) } }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, p: Payload) {
            val bytes = p.asBytes() ?: return
            scope.launch {
                val j = runCatching { JSONObject(String(bytes)) }.getOrNull() ?: return@launch
                val peer = connected[id] ?: return@launch
                peer.used = System.currentTimeMillis()
                when (j.optString("y")) {
                    "hi" -> {
                        val arr = j.optJSONArray("has") ?: JSONArray()
                        for (n in 0 until arr.length()) peer.known.add(arr.optString(n))
                        peer.live = j.optInt("v", 1) >= 2 && (peer.off || j.optBoolean("off"))
                        for (e in Mesh.toSend(peer.known)) {
                            // не все в чергу радіо одразу: сусід може піти, а тисяча конвертів — це десятки мегабайтів
                            for (n in 1..150) { if (sending.values.count { it.to == id } < 16) break; delay(200) }
                            if (connected[id] !== peer) return@launch
                            give(id, peer, e)
                        }
                        send(id, JSONObject().put("y", "done"))
                        peer.sentDone = true; maybeClose(id, peer)
                    }
                    "ack" -> j.optJSONArray("a")?.let { Mesh.onAcks(it, id) }
                    "env" -> j.optJSONObject("e")?.let { peer.known.add(it.optString("i")); Mesh.receive(it, id) }
                    "done" -> { peer.gotDone = true; maybeClose(id, peer) }
                }
            }
        }
        override fun onPayloadTransferUpdate(id: String, u: PayloadTransferUpdate) { when (u.status) {
            PayloadTransferUpdate.Status.SUCCESS -> sending.remove(u.payloadId)?.let { connected[id]?.misses = 0; Mesh.handed(it.env, it.name) }
            PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> missed(u.payloadId)
        } }
    }

    private fun maybeClose(id: String, p: Peer) {
        if (p.live || !p.sentDone || !p.gotDone) return
        scope.launch {
            delay(2_000)   // дати дійти останнім конвертам
            if (connected[id] === p) drop(id)
        }
    }
}
