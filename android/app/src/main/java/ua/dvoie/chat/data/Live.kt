package ua.dvoie.chat.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * «Онлайн», «друкує» й галочки через Cloudflare (docs/CLOUD.md; власник, 28.12.2026). У Firestore кожна така дрібниця — платний запис і читання.
 * Працює, лише поки Dvoie на екрані, і лише з тими, хто теж зараз тут і назвав нас своїм. Решті — Firestore, як завжди: з'єднання зникло,
 * стара версія, Cloudflare закритий. «Прочитано» не губимо: співрозмовник не підтвердив за 4 с — пишемо у Firestore.
 */
internal object Live {
    /** Позначки, що прийшли чи пішли повз Firestore, — у журналі бази під цією назвою ([Repo.peerSays]). */
    const val KEY = "#live"
    private const val GRACE = 10_000L   // стільки з'єднання може бути відсутнє (тунель, Wi‑Fi → мобільний), і ніхто не «зникає»
    private val people = MutableStateFlow<Set<String>>(emptySet())
    private val here: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Коли людина пішла (годинник сервера) і коли ми про це дізнались. */
    class Left(val at: Long, val heard: Long)
    private val left = ConcurrentHashMap<String, Left>()
    private val waits = ConcurrentHashMap<Long, Pair<String, CompletableDeferred<Boolean>>>()
    private val ids = AtomicLong(System.currentTimeMillis())
    private var job: Job? = null
    private var fade: Job? = null
    @Volatile private var line: LiveLine? = null
    @Volatile private var since = 0L
    @Volatile private var turn = 0
    /** З'єднані, і сервер уже сказав, хто тут. */
    @Volatile var up = false; private set

    /** Людина зараз на зв'язку саме тут. */
    fun on(u: String) = up && u in here
    /** Показувати «онлайн»: коротка перерва в нас самих — не привід гасити. */
    fun seen(u: String) = u in here
    fun left(u: String) = left[u]
    /** Щойно відкрили й от-от з'єднаємось — кілька секунд не поспішаємо писати у Firestore. */
    val soon get() = !up && job?.isActive == true && System.currentTimeMillis() - since < 5_000

    @Synchronized fun start() {
        if (job?.isActive == true || !Cloud.live || !Repo.foreground || !Repo.synced || Repo.inDecoy) return
        // стара лінія ще прощається, а нова вже з'єдналась: слухаємо лише чинну, інакше прощання вимикало б нову (Astra, 30.12)
        val g = ++turn; val l = Cloud.line({ if (g == turn) down() }, { if (g == turn) hear(it) }) ?: return
        line = l; since = System.currentTimeMillis(); job = Repo.scope.launch { l.run(people) }; if (here.isNotEmpty()) fadeLater()   // хто був тут до паузи — чи тут ще?
    }
    /** Застосунок згорнули. [forget] — слухачів теж вимкнено: хто тут, більше не знаємо. */
    @Synchronized fun stop(forget: Boolean = false) {
        turn++; job?.cancel(); job = null; line = null; up = false; waits.values.forEach { it.second.complete(false) }
        if (forget) { fade?.cancel(); here.clear(); left.clear(); people.value = emptySet() }
    }
    fun watch(who: Set<String>) { people.value = who.take(400).toSet() }   // стільки приймає сервер
    fun nudge() { line?.nudge() }

    private fun down() {
        up = false; waits.values.forEach { it.second.complete(false) }
        fadeLater()
    }
    /** Не з'єдналось за [GRACE] — хто тут, більше не знаємо: далі живемо з Firestore. */
    private fun fadeLater() {
        fade?.cancel(); fade = Repo.scope.launch {
            delay(GRACE); if (up || !Repo.foreground) return@launch
            Metrics.tally("live_lost"); val was = here.toSet(); here.clear(); left.clear()
            was.forEach { Repo.showPresence(it) }; Repo.beatAgain()
        }
    }

    private fun hear(j: JSONObject) {
        if (j.optString("t") == "no") { waits[j.optLong("i")]?.second?.complete(false); return }   // його вже немає — одразу у Firestore
        val u = j.optString("u")
        if (j.optString("t") != "hi" && u !in people.value) return
        when (j.optString("t")) {
            "hi" -> {
                val now = System.currentTimeMillis(); val was = here + left.keys; val first = !up
                val on = j.optJSONArray("on").let { a -> List(a?.length() ?: 0) { a!!.optString(it) } }.filter { it in people.value }
                here.retainAll(on.toSet()); here.addAll(on); left.clear()
                j.optJSONObject("off")?.let { o -> for (k in o.keys()) if (k in people.value) left[k] = Left(o.optLong(k), now) }
                fade?.cancel(); up = true; if (first) { Metrics.tally("live_on"); Net.proof() }
                (was + here + left.keys).forEach { Repo.showPresence(it) }
                on.forEach { Repo.cameOnline(it) }; Repo.beatNow()
            }
            "on" -> { here += u; left -= u; Repo.showPresence(u); Repo.cameOnline(u) }
            "off" -> { here -= u; val at = j.optLong("at"); if (at > 0) left[u] = Left(at, System.currentTimeMillis()) else left -= u; Repo.showPresence(u); Repo.beatNow() }
            "a" -> Repo.busyFrom(u, j.optString("k").takeIf { it.isNotEmpty() })
            "m" -> Repo.scope.launch { if (Repo.marksFrom(u, j.optLong("d"), j.optLong("r"), j.optLong("ra"))) line?.say(JSONObject().put("t", "ok").put("to", u).put("i", j.optLong("i"))) }
            "ok" -> waits[j.optLong("i")]?.takeIf { it.first == u }?.second?.complete(true)
        }
    }

    /** «Друкує…» ([kind] = null) чи «записує голосове». */
    fun act(u: String, kind: String?) = line?.say(JSONObject().put("t", "a").put("to", u).put("k", kind.orEmpty())) == true

    /** Отримано й прочитано до … — true, лише якщо телефон співрозмовника це вже записав. */
    suspend fun mark(u: String, dlv: Long, read: Long, readAt: Long): Boolean {
        if (!on(u)) return false
        val id = ids.incrementAndGet(); val w = CompletableDeferred<Boolean>(); waits[id] = u to w
        return try {
            line?.say(JSONObject().put("t", "m").put("to", u).put("i", id).put("d", dlv).put("r", read).put("ra", readAt)) == true && withTimeoutOrNull(4_000) { w.await() } == true
        } finally { waits.remove(id) }
    }
}

/** Докуди співрозмовник отримав і прочитав. Каже це двома дорогами — Firestore і Cloudflare, і старіше може прийти пізніше: назад не йдемо. */
internal data class Heard(val dlv: Long = 0, val read: Long = 0, val at: Long = 0) {
    fun plus(dlv: Long, read: Long, at: Long) = Heard(maxOf(this.dlv, dlv), maxOf(this.read, read), if (read > this.read || read == this.read && at > this.at) at else this.at)
}
