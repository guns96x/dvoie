package ua.dvoie.chat.data

import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Повідомлення, яке обігнали пізніші: довге відео вивантажувалось п'ять хвилин, а текст після нього вже прочитали.
 * Співрозмовник каже лише «прочитав усе до 12:01» — а відео з 12:00 ще лежить на сервері, і в нас воно ставало «прочитаним», хоч його ніхто не бачив.
 * Тому таким повідомленням спільна позначка не указ ([Dao.markPeerRead] їх минає):
 * «доставлено» — коли отримувач забрав із сервера саме цей конверт, «прочитано» — коли після надсилання він відмітив прочитане ще раз.
 * Протокол той самий: старі версії нічого не помічають (у них «прочитано» з'явиться з наступним прочитаним повідомленням).
 */
internal object Late {
    const val KEY = "#late"
    private const val MONTH = 29 * 86_400_000L   // за 30 днів сервер прибирає незабране — це не «отримали»
    /** Докуди прочитала людина і коли про це сказала. */
    class Peer(val read: Long, val at: Long)

    private val peers = ConcurrentHashMap<String, Map<String, Peer>>()
    private val before = ConcurrentHashMap<String, Map<String, Long>>()
    private val watching = ConcurrentHashMap<String, ListenerRegistration>()
    private val gate = Mutex()

    fun marks(chatId: String, by: Map<String, Peer>) { peers[chatId] = by }

    /** Конверт от-от піде: що співрозмовник казав досі. Усе новіше — вже після. Повтор того самого конверта початку не зсуває. */
    fun sending(chatId: String, id: String) { peers[chatId]?.let { p -> before.putIfAbsent(id, p.mapValues { it.value.at }) } }

    /** Конверт на сервері ([to] — кому) або вже в адресата ([to] порожнє). Пізніших ніхто ще не отримав — позначки й так правдиві. */
    suspend fun sent(m: Msg, to: List<String>) {
        val base = before.remove(m.id)
        gate.withLock {
            val old = Repo.dao.lateOne("late_" + m.id)
            if (old == null && !Repo.dao.sentAfter(m.chatId, m.ts)) return
            val b = old?.let { JSONObject(it.data).optJSONObject("base") } ?: JSONObject().also { j -> base?.forEach { (u, at) -> j.put(u, at) } }
            Repo.dao.journal(Held("late_" + m.id, KEY, m.chatId, System.currentTimeMillis(), JSONObject().put("base", b).put("left", JSONArray(to)).toString()))
        }
    }

    /** Ще одному (підтвердили його ключ) — чекаємо й на нього. */
    suspend fun again(id: String, uid: String) { gate.withLock {
        val h = Repo.dao.lateOne("late_$id") ?: return
        val j = JSONObject(h.data); val left = left(j); if (uid !in left) Repo.dao.journal(h.copy(data = j.put("left", JSONArray(left + uid)).toString()))
    } }

    private fun left(j: JSONObject) = j.optJSONArray("left").let { a -> List(a?.length() ?: 0) { a!!.optString(it) } }

    /** Прочитали всі: кожен дійшов до [ts] і сказав про це вже після надсилання. */
    fun readByAll(ts: Long, base: JSONObject, by: Map<String, Peer>) = by.isNotEmpty() && by.all { (u, p) -> p.read >= ts && base.has(u) && p.at != base.optLong(u) }

    /** Звірити, що змінилось: викликається з кожною новою позначкою чату і щойно хтось забрав конверт. */
    suspend fun settle(chatId: String) = gate.withLock {
        val dao = Repo.dao
        for (h in dao.lateOf(chatId)) {
            val id = h.id.removePrefix("late_"); val m = dao.msg(id)
            if (m?.status == 0 && !m.deleted) continue   // галочку ставлять цієї ж миті
            if (m == null || m.deleted || m.status !in 1..2) { dao.dropHeld(h.id); forget(id); continue }
            val by = peers[chatId].orEmpty()
            val j = JSONObject(h.data); val base = j.optJSONObject("base") ?: JSONObject()
            // позначок ще не бачили, коли надсилали (щойно відкрили застосунок), — рахуємо від перших побачених
            val unknown = by.filterKeys { !base.has(it) }
            if (unknown.isNotEmpty()) { unknown.forEach { (u, p) -> base.put(u, p.at) }; dao.journal(h.copy(data = j.put("base", base).toString())) }
            val group = Groups.isGroupId(chatId)
            if (group && by.isEmpty()) continue   // процес щойно піднявся у фоні, складу з позначками ще не бачили: «нікого не лишилось» — не «всі забрали»
            val left = left(j).filter { !group || it in by }   // хто вийшов із групи — вже не забере
            if (left.isNotEmpty()) { if (System.currentTimeMillis() - h.ts < MONTH) left.forEach { watch(chatId, id, it, group) }; continue }
            if (group && Trust.owesFor(id)) continue   // комусь ще й не надсилали: ключ не підтверджено
            if (readByAll(m.ts, base, by)) { dao.readOne(id, if (group) System.currentTimeMillis() else by.values.first().at); dao.dropHeld(h.id); forget(id) } else dao.raiseStatus(id, 2)
        }
    }

    /** Хто з групи точно ще не прочитав це повідомлення, хоч і прочитав пізніші. */
    suspend fun notYet(chatId: String, id: String): Set<String> {
        val j = Repo.dao.lateOne("late_$id")?.let { JSONObject(it.data) } ?: return emptySet()
        val base = j.optJSONObject("base") ?: JSONObject(); val left = left(j)
        return peers[chatId].orEmpty().filter { (u, p) -> u in left || !base.has(u) || p.at == base.optLong(u) }.keys
    }

    private fun watch(chatId: String, id: String, uid: String, group: Boolean) {
        val key = "$id.$uid"; if (watching.containsKey(key) || !Repo.syncing) return
        val doc = Repo.chatRef(chatId).collection("messages").document(if (group) key else id)
        val l = doc.addSnapshotListener { d, err ->
            if (err != null) { watching.remove(key)?.remove(); return@addSnapshotListener }   // повернеться з наступною позначкою
            if (d == null || d.exists() || d.metadata.isFromCache || d.metadata.hasPendingWrites()) return@addSnapshotListener
            watching.remove(key)?.remove()
            Repo.scope.launch { picked(chatId, id, uid) }
        }
        watching.put(key, l)?.remove()
        if (!Repo.syncing) watching.remove(key)?.remove()
    }

    /** Конверта на сервері вже немає — [uid] його забрав. */
    suspend fun picked(chatId: String, id: String, uid: String) {
        gate.withLock {
            val h = Repo.dao.lateOne("late_$id") ?: return
            val j = JSONObject(h.data); Repo.dao.journal(h.copy(data = j.put("left", JSONArray(left(j) - uid)).toString()))
        }
        settle(chatId)
    }

    private fun forget(id: String) = watching.keys.filter { it.startsWith("$id.") }.forEach { watching.remove(it)?.remove() }
    /** Застосунок згорнули чи вийшли з акаунта. */
    fun stop() = watching.keys.toList().forEach { watching.remove(it)?.remove() }
    fun clear() { stop(); peers.clear(); before.clear() }
}
