package ua.dvoie.chat.data

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Анонімна статистика (власник, 24.12.2026): чим користуються, як швидко й плавно це працює, де не виходить — від входу до кожної функції.
 * НІКОЛИ не містить вмісту, імен, контактів, місць чи адрес: лише назви дій, записані в цьому коді, їх кількість, тривалість і модель телефона.
 *
 * Накопичується на телефоні (files/usage.json) і зрідка йде однією короткою звісткою туди ж, куди й звіти про збої (функція `diag` → журнал, ~30 днів).
 * Раніше писалась у приватний розділ Firestore: платний запис на кожне згортання, а прочитати чужий приватний розділ розробник не має права.
 * Збирається, лише поки ввімкнено: Налаштування → Застосунок → «Анонімна статистика». Читає розробник: tools/diag/usage.py, опис — docs/ANALYTICS.md.
 */
object Metrics {
    val enabled = mutableStateOf(true)
    private lateinit var app: Context
    private val sp get() = app.getSharedPreferences("metrics", Context.MODE_PRIVATE)
    private val file get() = File(app.filesDir, "usage.json")
    /** Уже зібране в звістки, але ще не дійшло. */
    private val out get() = File(app.filesDir, "usage_out.json")

    /** Межі кошиків тривалості, мс: за ними читач рахує медіану й «найгірші 10 %», не знаючи жодного окремого заміру. */
    internal val EDGES = longArrayOf(50, 100, 200, 400, 800, 1_500, 3_000, 6_000, 12_000, 30_000, 60_000)

    /** Накопичене. Не потокобезпечне: лише під [lock]. */
    internal class Box {
        val counts = HashMap<String, Long>()
        /** Назва → скільки разів, сума мс, далі кошики [EDGES] (останній — понад усі). */
        val times = HashMap<String, LongArray>()
        /** Екран → кадрів усього, запізнілих, помітних (> 50 мс), завмирань (> 700 мс). */
        val frames = HashMap<String, LongArray>()
        val empty get() = counts.isEmpty() && times.isEmpty() && frames.isEmpty()

        fun add(name: String, n: Long) { counts[name] = (counts[name] ?: 0L) + n }
        fun time(name: String, ms: Long) {
            val a = times.getOrPut(name) { LongArray(2 + EDGES.size + 1) }
            a[0]++; a[1] += ms; a[2 + EDGES.indexOfFirst { ms <= it }.let { if (it < 0) EDGES.size else it }]++
        }
        fun frame(screen: String, late: Boolean, slow: Boolean, frozen: Boolean) {
            val a = frames.getOrPut(screen) { LongArray(4) }
            a[0]++; if (late) a[1]++; if (slow) a[2]++; if (frozen) a[3]++
        }

        /** Звістки, кожна не довша за [max] знаків: сервер обрізав би довшу, і вона стала б нечитною. */
        fun parts(max: Int = 3_400): List<JSONObject> {
            val all = counts.map { Triple("c", it.key, it.value as Any) } + times.map { Triple("t", it.key, trim(it.value)) } + frames.map { Triple("f", it.key, trim(it.value)) }
            val res = ArrayList<JSONObject>(); var cur = JSONObject(); var len = 40
            for ((sec, k, v) in all) {
                val add = k.length + v.toString().length + 6
                if (len + add > max && cur.length() > 0) { res += cur; cur = JSONObject(); len = 40 }
                (cur.optJSONObject(sec) ?: JSONObject().also { cur.put(sec, it) }).put(k, v); len += add
            }
            if (cur.length() > 0) res += cur
            return res
        }
        private fun trim(a: LongArray): JSONArray { val end = a.indexOfLast { it != 0L } + 1; return JSONArray().apply { for (i in 0 until end) put(a[i]) } }

        fun take(j: JSONObject) {
            j.optJSONObject("c")?.let { o -> o.keys().forEach { add(it, o.optLong(it)) } }
            fun arr(sec: String, to: HashMap<String, LongArray>, size: Int) = j.optJSONObject(sec)?.let { o -> o.keys().forEach { k ->
                val a = o.optJSONArray(k) ?: return@forEach; val b = to.getOrPut(k) { LongArray(size) }
                for (i in 0 until minOf(a.length(), size)) b[i] += a.optLong(i)
            } }
            arr("t", times, 2 + EDGES.size + 1); arr("f", frames, 4)
        }
        fun json() = JSONArray().apply { parts(Int.MAX_VALUE).forEach { put(it) } }.toString()
        companion object { fun of(s: String) = Box().apply { runCatching { JSONArray(s).let { a -> for (i in 0 until a.length()) take(a.getJSONObject(i)) } } } }
    }

    private val lock = Any()
    private var box = Box()
    /** Вийшли чи вимкнули статистику посеред надсилання або запису: те, що почалось раніше, вже нічого не шле й не пише. */
    @Volatile private var era = 0
    private val saving = java.util.concurrent.atomic.AtomicBoolean(false)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        enabled.value = sp.getBoolean("on", true)
        Repo.scope.launch(Dispatchers.IO) {
            val old = Box.of(runCatching { file.readText() }.getOrDefault("[]"))
            synchronized(lock) { box.parts(Int.MAX_VALUE).forEach { old.take(it) }; box = old }   // поки читали з диска, вже щось порахували
            if (sp.getLong("since", 0L) == 0L) sp.edit().putLong("since", System.currentTimeMillis()).apply()
            delay(12_000); flush()   // те, що не встигло піти, коли застосунок закрили
        }
    }

    /**
     * Випадкова мітка цього телефона — щоб бачити, скількох зачепила вада, а не кого. Раніше сервер брав відбиток номера акаунта, а за ним, знаючи номер,
     * людину можна було знайти; «анонімна» має бути справді такою (24.12.2026). Відгук має окрему мітку (tag_fb): людина може його підписати,
     * і за спільною міткою підпис стояв би й під статистикою.
     */
    fun tag(what: String = "tag"): String = synchronized(lock) { sp.getString(what, null) ?: java.util.UUID.randomUUID().toString().take(8).also { sp.edit().putString(what, it).apply() } }
    /** Вийшли з акаунта: наступна людина на цьому телефоні — інша людина. */
    fun leave() { if (!::app.isInitialized) return; synchronized(lock) { box = Box(); era++ }; file.delete(); out.delete(); val on = sp.getBoolean("on", true); sp.edit().clear().putBoolean("on", on).putLong("since", System.currentTimeMillis()).apply() }

    fun setEnabled(on: Boolean) {
        enabled.value = on; sp.edit().putBoolean("on", on).apply()
        if (!on) { synchronized(lock) { box = Box(); era++ }; file.delete(); out.delete() }
    }

    /** Назва — лише з коду: латиниця, цифри й «_». Усе інше не береться: так сюди не потрапить нічиє слово, хоч би звідки покликали. */
    private val ok = Regex("[a-z0-9_]{1,32}")
    private fun put(name: String, f: Box.() -> Unit) { if (ok.matches(name)) change(f) }
    private fun change(f: Box.() -> Unit) {
        if (!enabled.value || hidden()) return
        synchronized(lock) { box.f() }
        // раз на хвилину: кадри рахуються щомиті, а писати на диск частіше — марна батарея; згортання однаково записує ([flush])
        if (::app.isInitialized && saving.compareAndSet(false, true)) Repo.scope.launch(Dispatchers.IO) { delay(60_000); saving.set(false); save() }
    }

    /** Код під примусом: не лише не надсилаємо, а й не рахуємо — інакше воно пішло б потім разом зі справжнім. */
    private fun hidden() = ::app.isInitialized && Repo.inDecoy

    /** Людина скористалась функцією (видно й у «що було перед збоєм»). */
    fun count(name: String) { Trail.add(name); tally(name) }
    /** Те саме, але часте чи не про дії людини — без сліду для звітів. */
    fun tally(name: String, n: Long = 1) = put(name) { add(name, n) }
    /** Скільки тривав крок. */
    fun time(name: String, ms: Long) { if (ms in 0..3_600_000L) put(name) { time(name, ms) } }
    /** Перший раз за весь час на цьому телефоні: з цього складається «скільки людей дійшло до першого повідомлення». */
    fun first(name: String) { if (::app.isInitialized && enabled.value && !hidden() && !sp.getBoolean("1_$name", false)) { sp.edit().putBoolean("1_$name", true).apply(); tally("first_$name") } }
    /** Крок із розміром: тривалість і яка це була мережа. */
    fun timing(name: String, ms: Long, extra: Map<String, Any?> = emptyMap()) {
        Trail.add(name); time(name, ms)
        val bytes = (extra["bytes"] as? Number)?.toLong() ?: return
        val net = ms - ((extra["encMs"] as? Number)?.toLong() ?: 0L); if (bytes < 50_000 || net <= 0) return
        val kbps = bytes * 8 / net
        tally(when { kbps < 100 -> "net_crawl"; kbps < 1_000 -> "net_slow"; kbps < 10_000 -> "net_ok"; else -> "net_fast" })
    }
    /** Кожен кадр: назву екрана вже очищено ([ua.dvoie.chat.ui.Frames.at]) — без зайвого розбору. */
    internal fun frame(screen: String, late: Boolean, slow: Boolean, frozen: Boolean) = change { frame(screen, late, slow, frozen) }

    private fun save() { if (enabled.value) runCatching { val mine = era; val s = synchronized(lock) { box.json() }; val t = File(file.path + ".new"); t.writeText(s); t.renameTo(file); if (mine != era) file.delete() } }

    /** Згорнули застосунок (чи щойно відкрили): записати й, коли пора, надіслати. Перші три дні — частіше: хто спробував і видалив, інакше лишився б невидимим. */
    fun flush() {
        if (!::app.isInitialized || !enabled.value) return
        Repo.scope.launch(Dispatchers.IO) {
            save()
            val now = System.currentTimeMillis()
            val gap = if (now - sp.getLong("since", now) < 3 * 86_400_000L) 10 * 60_000L else 4 * 3_600_000L
            if (now - sp.getLong("sent", 0L) !in 0 until gap) send()   // годинник перевели назад — не чекати, доки він наздожене
        }
    }

    private val sending = Mutex()
    private fun letter(p: JSONObject, env: JSONObject) = JSONObject(p.toString()).put("v", 1).put("e", env).toString()
    /** Для тестів: що пішло б просто зараз. Нічого не надсилає й не стирає. */
    internal suspend fun look(): List<String> { val e = env(); return synchronized(lock) { box.parts() }.map { letter(it, e) } }
    /** [post] — для тестів. Повертає, скільки звісток дійшло. */
    internal suspend fun send(post: suspend (String) -> Int = { Diag.post("use", "use", "", it, "") }): Int = sending.withLock {
        if (!enabled.value || Repo.uid == null || !Net.online.value || Repo.inDecoy) return 0   // під кодом під примусом — мовчимо: «чатів 30 → 0 → 30» видавало б його
        val mine = era
        // спершу те, що не дійшло минулого разу; нове тим часом лежить окремо
        if (!out.exists()) {
            val b = synchronized(lock) { if (box.empty) return 0; box.also { box = Box() } }
            out.writeText(JSONArray().apply { b.parts().forEach { put(it) } }.toString()); file.delete()
        }
        val list = runCatching { JSONArray(out.readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }.getOrNull() ?: run { out.delete(); return 0 }
        val env = env()
        for ((i, p) in list.withIndex()) {
            if (mine != era) { out.delete(); return i }
            val code = post(letter(p, env)); if (mine != era) { out.delete(); return i }
            if (code !in 200..299) { out.writeText(JSONArray(list.drop(i)).toString()); return i }   // решта — наступного разу
        }
        out.delete(); sp.edit().putLong("sent", System.currentTimeMillis()).apply()
        return list.size
    }

    /** За яких умов це працювало: без цього «повільно» нічого не каже. Числа — заокруглені: телефон не впізнати. */
    private suspend fun env(): JSONObject = withContext(Dispatchers.IO) {
        val j = JSONObject()
        fun put(k: String, f: () -> Any?) = runCatching { f() }.getOrNull()?.let { j.put(k, it) }
        put("d") { ((System.currentTimeMillis() - sp.getLong("since", System.currentTimeMillis())) / 86_400_000L).let { if (it > 30) it / 30 * 30 else it } }   // скільки днів користується
        put("ram") { ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem.let { Math.round(it / 1_073_741_824.0) } }
        put("cpu") { Runtime.getRuntime().availableProcessors() }
        put("hz") { Math.round(app.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY).refreshRate) }
        put("net") {
            val cm = app.getSystemService(ConnectivityManager::class.java); val c = cm.getNetworkCapabilities(cm.activeNetwork)
            when { c == null -> "no"; c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"; c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"; else -> "other" }
        }
        put("lang") { ua.dvoie.chat.I18n.lang }
        put("skin") { ua.dvoie.chat.ui.Skins.current.value.id }
        put("font") { Math.round(app.resources.configuration.fontScale * 10) / 10.0 }
        put("lock") { if (ua.dvoie.chat.ui.AppLock.enabled.value) 1 else 0 }
        // чи можуть до людини дійти сповіщення: перша причина «застосунок не працює»
        put("notif") { ua.dvoie.chat.push.Notifier.health(app).let { h -> listOf(h.permission, h.channel, h.battery, h.calls, h.full, h.exact).joinToString("") { if (it) "1" else "0" } } }
        put("bkt") { Quality.bucket(app) }   // чи притримує Android фонову роботу застосунку
        runCatching { Repo.dao.chats() }.getOrNull()?.let { l -> j.put("ch", step(l.count { !it.isGroup })); j.put("gr", step(l.count { it.isGroup })) }
        j
    }
    private fun step(n: Int) = when { n <= 3 -> n; n <= 10 -> 10; n <= 30 -> 30; else -> 99 }
}
