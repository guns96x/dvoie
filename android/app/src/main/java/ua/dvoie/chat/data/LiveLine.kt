package ua.dvoie.chat.data

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.random.Random

/**
 * Одне живе з'єднання з Cloudflare (сервер — `cloud/src/hub.js`): тримає, перевіряє й піднімає знову. Що саме ним ходить — справа [Live].
 * Зникло — пробуємо за секунду, дві, чотири… до хвилини, кожен зі своїм розкидом: інакше після збою всі телефони прийшли б разом.
 * [pass] — перепустка; `true` — та, що є, не підійшла. [down] — з'єднання більше немає.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class LiveLine(private val url: String, private val http: OkHttpClient, private val online: () -> Boolean, private val beat: Long = 40_000, private val answer: Long = 8_000, private val pause: Long = 1_000,
                        private val pass: suspend (fresh: Boolean) -> String?, private val down: () -> Unit, private val hear: (JSONObject) -> Unit) {
    private sealed interface Event
    private object Open : Event
    private class Text(val s: String) : Event
    private class End(val code: Int) : Event

    @Volatile private var ws: WebSocket? = null
    private val poke = Channel<Unit>(Channel.CONFLATED)

    /** false — з'єднання немає, далі не пішло. */
    fun say(j: JSONObject) = ws?.send(j.toString()) == true
    /** Мережа змінилась: чекаємо — пробуємо зараз; з'єднані — перевіряємо, чи воно ще живе. */
    fun nudge() { poke.trySend(Unit) }

    /** Тримає з'єднання, доки не скасують. [people] — чий стан хочемо знати. */
    suspend fun run(people: StateFlow<Set<String>>) {
        var fails = 0; var fresh = false
        while (true) {
            while (poke.tryReceive().isSuccess) Unit
            val t = System.nanoTime()
            val code = if (!online()) 0 else try { once(people, fresh) } catch (e: CloudRefused) { e.code } catch (_: IOException) { 0 }
            if ((System.nanoTime() - t) / 1_000_000 > 60 * pause) fails = 0
            val again = fresh; fresh = code == EXPIRED || code == 401
            val wait = when {
                // Той самий акаунт відкрили на іншому телефоні — не відбираємо одне в одного з'єднання; або сервер попросив не сипати
                code == REPLACED || code == FLOOD || fresh && again -> 600 * pause
                fresh -> 0
                else -> (pause * (1L shl minOf(fails++, 6)) * (0.5 + Random.nextDouble())).toLong()
            }
            if (wait > 0) withTimeoutOrNull(wait) { poke.receive() }
        }
    }

    /** Одне з'єднання від початку до кінця; повертає, чому скінчилось. */
    private suspend fun once(people: StateFlow<Set<String>>, fresh: Boolean): Int = coroutineScope {
        val ev = Channel<Event>(Channel.UNLIMITED)
        val r = Request.Builder().url("$url/live").header("Authorization", "Bearer " + (pass(fresh) ?: throw CloudRefused(0, "pass"))).build()
        val s = http.newWebSocket(r, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { ev.trySend(Open) }
            override fun onMessage(webSocket: WebSocket, text: String) { ev.trySend(Text(text)) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); ev.trySend(End(code)) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { ev.trySend(End(response?.code ?: 0)) }
        })
        var deaf = false
        try {
            when (val e = withTimeoutOrNull(10_000) { ev.receive() }) { is Open -> Unit; is End -> return@coroutineScope e.code; else -> { deaf = true; return@coroutineScope 0 } }
            ws = s
            val names = launch { people.collect { s.send(JSONObject().put("t", "hi").put("l", JSONArray(it)).toString()) } }
            var asked = 0L; var next = System.nanoTime() + beat * 1_000_000
            while (true) {
                val left = ((if (asked != 0L) asked + answer * 1_000_000 else next) - System.nanoTime()) / 1_000_000
                val e = select<Event?> { ev.onReceive { it }; poke.onReceive { next = 0; null }; onTimeout(left.coerceAtLeast(0)) { null } }
                val now = System.nanoTime()
                when (e) {
                    is End -> { names.cancel(); return@coroutineScope e.code }
                    is Text -> { asked = 0L; if (e.s != "q") runCatching { JSONObject(e.s) }.getOrNull()?.let(hear) }
                    else -> if (asked != 0L && now - asked >= answer * 1_000_000) { deaf = true; names.cancel(); return@coroutineScope 0 }
                        else if (asked == 0L && (next == 0L || now >= next)) { s.send("p"); asked = now; next = now + beat * 1_000_000 }
                }
            }
            @Suppress("UNREACHABLE_CODE") 0
        } finally {
            if (ws === s) ws = null
            if (deaf || !s.close(1000, null)) s.cancel()   // попрощались — сервер одразу скаже іншим «пішов(ла)»
            down()
        }
    }

    companion object { const val REPLACED = 4001; const val EXPIRED = 4003; const val FLOOD = 4008 }
}
