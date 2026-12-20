package ua.dvoie.chat.data.mesh

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.data.Repo.logError
import ua.dvoie.chat.data.safeScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Радіо мережі Dvoie: Nearby Connections (Bluetooth, BLE, Wi‑Fi Direct, спільний Wi‑Fi — що знайдеться), стратегія
 * P2P_CLUSTER (багато до багатьох). Ім'я в ефірі — випадкове на кожен запуск, не ім'я людини.
 *
 * Ощадно: «видно» телефон завжди (слабке оголошення), а шукає сусідів лише той, кому є що передати (свої чи чужі конверти).
 * Обмін: `hi` (що в мене є) → `ack` (що вже доставлено, частинами) → `env` (чого бракує сусідові) → `done`; обидва `done` — розʼєднання.
 */
object MeshLink {
    private const val SERVICE = "ua.dvoie.chat.mesh.v1"
    private val strategy = Strategy.P2P_CLUSTER
    private val scope = safeScope("meshlink", Dispatchers.IO)
    private lateinit var ctx: Context
    private val client: ConnectionsClient get() = Nearby.getConnectionsClient(ctx)
    private val me = "d" + MeshCrypto.enc(MeshCrypto.random(6)).replace("/", "_").replace("+", "-").take(8)
    @Volatile private var running = false
    @Volatile private var discovering = false

    private class Peer(val name: String) { var sentDone = false; var gotDone = false }
    private val connected = ConcurrentHashMap<String, Peer>()
    private val pending = ConcurrentHashMap<String, String>()          // endpointId → name (з'єднуємось)
    /** Ім'я сусіда → коли востаннє обмінялись (щоб не крутити з'єднання з тим самим щохвилини). */
    private val lastSync = ConcurrentHashMap<String, Long>()
    private const val RESYNC = 3 * 60_000L

    fun start(c: Context) {
        ctx = c.applicationContext
        if (running) return
        running = true
        client.startAdvertising(me, SERVICE, lifecycle,
            AdvertisingOptions.Builder().setStrategy(strategy).setLowPower(true).build())
            .addOnFailureListener { logError("mesh_adv", it) }
        kick()
    }

    fun stop() {
        if (!running) return
        running = false; discovering = false
        runCatching { client.stopDiscovery(); client.stopAdvertising(); client.stopAllEndpoints() }
        connected.clear(); pending.clear()
        Mesh.near.intValue = 0
    }

    /**
     * Чи шукати сусідів. Ощадно: свої в дорозі — безперервно; лише чужі — коли немає інтернету (з ним віддаємо шлюзом),
     * по 30 с із кожних 2 хв ([duty] — з таймера служби). Нічого передавати — лише «видно» (слабке оголошення).
     * [fresh] — з'явився новий конверт: з уже відомими сусідами обмінятись заново, не чекаючи RESYNC.
     */
    fun kick(fresh: Boolean = false, duty: Boolean = true) {
        if (!running) return
        if (fresh) lastSync.clear()
        // свої в дорозі — шукаємо й з «інтернетом»: вони тут саме тому, що сервер не відповідав (ледь живий зв'язок)
        val want = Mesh.waiting.intValue > 0 ||
            (!ua.dvoie.chat.data.Net.online.value && Mesh.carrying.intValue > 0 && duty)
        if (!want) { stopDiscovery(); return }
        if (discovering) return
        discovering = true
        client.startDiscovery(SERVICE, discovery, DiscoveryOptions.Builder().setStrategy(strategy).setLowPower(false).build())
            .addOnFailureListener { discovering = false; logError("mesh_disc", it) }
    }

    private fun stopDiscovery() {
        if (!discovering) return
        discovering = false
        runCatching { client.stopDiscovery() }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE || connected.containsKey(id) || pending.containsKey(id)) return
            if (System.currentTimeMillis() - (lastSync[info.endpointName] ?: 0L) < RESYNC) return
            pending[id] = info.endpointName
            // обидва бачать одне одного — просить той, чиє ім'я менше; інший — за 6 с, якщо так і не з'єднались
            scope.launch {
                if (me > info.endpointName) delay(6_000)
                if (connected.containsKey(id) || !running) return@launch
                client.requestConnection(me, id, lifecycle).addOnFailureListener { pending.remove(id) }
            }
        }
        override fun onEndpointLost(id: String) { pending.remove(id) }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            // Довіра — не до радіо, а до шифрування: конверт підробити чи прочитати не можна. Приймаємо всіх своїх (той самий SERVICE).
            pending[id] = info.endpointName
            client.acceptConnection(id, payloads)
        }
        override fun onConnectionResult(id: String, r: ConnectionResolution) {
            val name = pending.remove(id) ?: id
            if (!r.status.isSuccess) return
            connected[id] = Peer(name)
            Mesh.near.intValue = connected.size
            hello(id)
        }
        override fun onDisconnected(id: String) {
            connected.remove(id)?.let { lastSync[it.name] = System.currentTimeMillis() }
            Mesh.near.intValue = connected.size
        }
    }

    private fun send(id: String, j: JSONObject) {
        val b = j.toString().toByteArray()
        if (b.size > ConnectionsClient.MAX_BYTES_DATA_SIZE) return
        client.sendPayload(id, Payload.fromBytes(b))
    }

    private fun hello(id: String) {
        val has = Mesh.inventory().take(600)
        send(id, JSONObject().put("y", "hi").put("has", JSONArray(has)))
        val acks = Mesh.ackList()
        var chunk = JSONArray()
        for (n in 0 until acks.length()) {
            chunk.put(acks.get(n))
            if (chunk.length() == 300) { send(id, JSONObject().put("y", "ack").put("a", chunk)); chunk = JSONArray() }
        }
        if (chunk.length() > 0) send(id, JSONObject().put("y", "ack").put("a", chunk))
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, p: Payload) {
            val bytes = p.asBytes() ?: return
            scope.launch {
                val j = runCatching { JSONObject(String(bytes)) }.getOrNull() ?: return@launch
                when (j.optString("y")) {
                    "hi" -> {
                        val arr = j.optJSONArray("has") ?: JSONArray()
                        val has = (0 until arr.length()).map { arr.optString(it) }.toSet()
                        Mesh.toSend(has).forEach { send(id, JSONObject().put("y", "env").put("e", it)) }
                        send(id, JSONObject().put("y", "done"))
                        connected[id]?.let { it.sentDone = true; maybeClose(id, it) }
                    }
                    "ack" -> j.optJSONArray("a")?.let { Mesh.onAcks(it) }
                    "env" -> j.optJSONObject("e")?.let { Mesh.receive(it) }
                    "done" -> connected[id]?.let { it.gotDone = true; maybeClose(id, it) }
                }
            }
        }
        override fun onPayloadTransferUpdate(id: String, u: PayloadTransferUpdate) {}
    }

    private fun maybeClose(id: String, p: Peer) {
        if (!p.sentDone || !p.gotDone) return
        scope.launch {
            delay(2_000)   // дати дійти останнім конвертам
            runCatching { client.disconnectFromEndpoint(id) }
            connected.remove(id)
            lastSync[p.name] = System.currentTimeMillis()
            Mesh.near.intValue = connected.size
        }
    }
}
