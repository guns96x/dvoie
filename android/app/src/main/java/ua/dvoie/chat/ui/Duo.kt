package ua.dvoie.chat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Ігри «Удвох» (вибір власника 22.12.2026, design/proto/fx2-notes.md): малюнок навпіл, куди ти дивишся, дует, на одній хвилі.
 * Службове `play`: {g — сеанс, t — гра, a — ask/yes/no/move/end, n — хід, at — коли, d — дані}. Усе — лише в пам'яті: ні сповіщень, ні записів у чат,
 * ні рахунку перемог. Запрошення живе три хвилини: те, що прийшло через пів години, вже нічого не варте. Екран — [DuoHost].
 */
object Duo {
    enum class Kind(val id: String) { DRAW("draw"), LOOK("look"), DUET("duet"), WAVE("wave");
        val title get() = when (this) { DRAW -> L("Малюнок навпіл"); LOOK -> L("Куди ти дивишся"); DUET -> L("Дует"); WAVE -> L("На одній хвилі") }
        val about get() = when (this) {
            DRAW -> L("Один малює верх, другий — низ, і бачить лише краєчок ліній")
            LOOK -> L("Торкніться місця на фото, яке помітили першим. Чиє що — видно, коли вибрали обоє")
            DUET -> L("Кожен грає по чотири секунди на струнах, а тоді слухаєте разом")
            WAVE -> L("Кожен пише слово до теми. Різні — шукайте те, що їх єднає")
        }
    }
    const val LIVES = 3 * 60_000L

    /** Один сеанс. [host] — запросив я. Ходи — за номером, щоб повтори й запізнілі пакети нічого не міняли. */
    class Game(val id: String, val chatId: String, val kind: Kind, val host: Boolean, val start: JSONObject) {
        val born = System.currentTimeMillis()
        var on by mutableStateOf(!host)          // обоє в грі
        var over by mutableStateOf<String?>(null) // чому скінчилась
        val mine = mutableStateMapOf<Int, JSONObject>(); val theirs = mutableStateMapOf<Int, JSONObject>()
        var turn by mutableStateOf(0)
        /** Мій малюнок: у грі, а не на екрані — поворот телефона його не стирає. */
        val ink = androidx.compose.runtime.mutableStateListOf<List<Pair<Int, Int>>>()
    }
    val game = mutableStateOf<Game?>(null)
    val invite = mutableStateOf<Game?>(null)

    private fun send(g: Game, a: String, n: Int = 0, d: JSONObject? = null) {
        if (a == "ask") ua.dvoie.chat.data.Metrics.count("duo_" + g.kind.id.lowercase().filter { it in 'a'..'z' })
        Repo.playSignal(g.chatId, JSONObject().put("k", "play").put("g", g.id).put("t", g.kind.id).put("a", a).put("n", n).put("at", System.currentTimeMillis()).also { if (d != null) it.put("d", d) })
    }

    fun start(chatId: String, kind: Kind, d: JSONObject = JSONObject()) { close(); val g = Game(Repo.uuid().take(16), chatId, kind, true, d); game.value = g; send(g, "ask", 0, d) }
    fun accept() { val g = invite.value ?: return; invite.value = null; close(); game.value = g; send(g, "yes") }
    fun decline() { invite.value?.let { send(it, "no") }; invite.value = null }
    fun move(n: Int, d: JSONObject) { val g = game.value ?: return; if (g.over != null || g.mine.containsKey(n)) return; g.mine[n] = d; send(g, "move", n, d) }
    fun close() { val g = game.value ?: return; game.value = null; if (g.over == null) send(g, "end") }

    /** Пакет від співрозмовника — на головному потоці. */
    fun on(chatId: String, j: JSONObject) {
        val id = j.optString("g"); val now = System.currentTimeMillis(); if (id.length !in 8..40) return
        if (j.optString("a") == "ask") {
            val k = Kind.entries.firstOrNull { it.id == j.optString("t") } ?: return
            if (now - j.optLong("at") > LIVES + 60_000) return   // хвилина — на розбіжність годинників
            invite.value = Game(id, chatId, k, false, j.optJSONObject("d") ?: JSONObject()); return
        }
        if (invite.value?.let { it.id == id && it.chatId == chatId } == true && j.optString("a") == "end") { invite.value = null; return }
        val g = game.value?.takeIf { it.id == id && it.chatId == chatId && it.over == null } ?: return
        when (j.optString("a")) {
            "yes" -> if (g.host) g.on = true
            "no" -> g.over = L("Зараз не може. Спробуйте пізніше")
            "end" -> g.over = L("Гру завершено")
            "move" -> { val n = j.optInt("n"); if (n in 0..99 && !g.theirs.containsKey(n)) j.optJSONObject("d")?.let { if (it.toString().length < 40_000) g.theirs[n] = it } }
        }
    }

    // ---- На одній хвилі ----
    /** Те саме слово: без різниці в регістрі, пробілах, апострофах і крапці наприкінці. */
    fun same(a: String, b: String): Boolean { val n = { s: String -> s.lowercase().filter { it.isLetterOrDigit() } }; return n(a).isNotEmpty() && n(a) == n(b) }

    // ---- Малюнок навпіл ----
    /** Штрихи ↔ рядок: точки 0..999 у межах своєї половини. */
    fun pack(s: List<List<Pair<Int, Int>>>): String {
        var left = 1500
        return s.mapNotNull { st -> val o = ArrayList<Pair<Int, Int>>(); for (p in st) { val l = o.lastOrNull(); if (l == null || kotlin.math.abs(l.first - p.first) + kotlin.math.abs(l.second - p.second) >= 7) o += p }
            val t = o.take(left); left -= t.size; t.takeIf { it.size > 1 }?.joinToString(" ") { "${it.first.coerceIn(0, 999)},${it.second.coerceIn(0, 999)}" } }.joinToString("|")
    }
    fun unpack(s: String?): List<List<Pair<Int, Int>>> {
        var left = 1500
        return s.orEmpty().split('|').mapNotNull { st -> st.split(' ').mapNotNull { p -> val i = p.indexOf(','); if (i < 1 || left <= 0) null else { left--; val x = p.take(i).toIntOrNull(); val y = p.drop(i + 1).toIntOrNull(); if (x == null || y == null) null else x.coerceIn(0, 999) to y.coerceIn(0, 999) } }.takeIf { it.size > 1 } }
    }
    /** Що бачить другий: лише кінці ліній біля межі. */
    fun edge(s: List<List<Pair<Int, Int>>>, from: Int = 900): List<List<Pair<Int, Int>>> {
        val out = ArrayList<List<Pair<Int, Int>>>()
        for (st in s) { var cur = ArrayList<Pair<Int, Int>>(); for (p in st) if (p.second >= from) cur += p else { if (cur.size > 1) out += cur; cur = ArrayList() }; if (cur.size > 1) out += cur }
        return out
    }

    // ---- Дует ----
    const val RATE = 22_050
    const val LONG = 4000   // мс на партію
    /** Спільна пентатоніка: що не зіграй — разом звучить добре. Перший — нижче, другий — вище. */
    val LOW = doubleArrayOf(130.81, 146.83, 196.0, 220.0); val HIGH = doubleArrayOf(261.63, 329.63, 392.0, 440.0)
    fun pluck(f: Double): FloatArray = FloatArray((RATE * .95).toInt()) { i -> val t = i / RATE.toDouble(); val a = (t / .004).coerceAtMost(1.0) * exp(-t * 4.2)
        (a * (sin(2 * PI * f * t) + .42 * exp(-t * 3) * sin(4 * PI * f * t) + .18 * exp(-t * 7) * sin(6 * PI * f * t)) * .5).toFloat() }
    /** Лише для перевірок: звуки струн вантажаться довше на стільки мс. */
    @Volatile internal var testSlow = 0L
    fun notes(s: String?): List<Pair<Int, Int>> = s.orEmpty().split(' ').mapNotNull { p -> val i = p.indexOf(':'); if (i < 1) null else { val n = p.take(i).toIntOrNull(); val t = p.drop(i + 1).toIntOrNull(); if (n in 0..3 && t in 0..LONG) n!! to t!! else null } }.take(80)
    /** Обидві партії — один уривок. Гучність м'яко стискається, а не ріжеться. */
    fun mix(low: List<Pair<Int, Int>>, high: List<Pair<Int, Int>>): ShortArray {
        val out = FloatArray(RATE * (LONG + 1000) / 1000)
        for ((part, hz) in listOf(low to LOW, high to HIGH)) { val s = hz.map { pluck(it) }
            for ((n, ms) in part) { val at = (ms.toLong() * RATE / 1000).toInt(); val w = s[n]; for (i in w.indices) { if (at + i >= out.size) break; out[at + i] += w[i] } } }
        return ShortArray(out.size) { (tanh(out[it].toDouble()) * 30_000).toInt().toShort() }
    }
}
