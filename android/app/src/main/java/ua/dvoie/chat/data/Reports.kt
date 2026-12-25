package ua.dvoie.chat.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.BuildConfig
import java.io.File
import java.io.RandomAccessFile
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale

/**
 * Автоматичні звіти про збої. Збій спершу лягає у файл на телефоні й іде розробнику, щойно є вхід і мережа (функція `diag`):
 * падіння в тунелі чи до входу не губиться. Однакові збої складаються в один запис із лічильником.
 * У звіті — модель, версії, місце в коді, стан мережі й пам'яті та назви останніх екранів ([Trail]); листування, імен, номерів
 * і назв чатів там немає (Diag.scrub). Людина бачить усе дослівно й може вимкнути: Налаштування → «Звіти про збої» (ui/ReportsUi.kt).
 */
object Reports {
    const val CRASH = "crash"     // виняток Java/Kotlin
    const val NATIVE = "native"   // падіння в бібліотеці (дізнаємось від системи при наступному запуску)
    const val ANR = "anr"         // система закрила завислий застосунок
    const val FREEZE = "freeze"   // головний потік стояв кілька секунд, але відмер
    const val LOWMEM = "lowmem"   // забракло пам'яті, коли застосунок був перед очима
    const val ERR = "err"         // дія не вдалася, застосунок працює далі

    data class Item(
        val t: Long, val kind: String, val where: String, val msg: String, val stack: String, val env: String,
        /** Скільки разів сталося; [told] — про скільки розробник уже знає. */
        val n: Int = 1, val told: Int = 0, val toldAt: Long = 0,
    ) {
        val sent get() = told > 0
        /** Застосунок закрився або завис — людина це помітила. */
        val fatal get() = kind == CRASH || kind == NATIVE || kind == ANR
    }

    // ---------------- Список (чиста логіка — ReportsTest) ----------------

    private const val KEEP = 60
    private const val DAYS = 30
    private const val AGAIN_MS = 6 * 3600_000L

    /** Той самий збій: числа й адреси в тексті не рахуються. */
    internal fun same(a: Item, b: Item) = a.kind == b.kind && a.where == b.where && sign(a) == sign(b)
    private val digits = Regex("[0-9a-f]*\\d[0-9a-f]*")
    private fun sign(i: Item): String = i.msg.lineSequence().firstOrNull().orEmpty().take(160).replace(digits, "#") + "|" +
        i.stack.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("at ") }.orEmpty().replace(digits, "#")

    internal fun merged(list: List<Item>, x: Item): List<Item> {
        val old = list.firstOrNull { same(it, x) }
        val next = if (old == null) x else old.copy(t = maxOf(old.t, x.t), env = x.env, n = old.n + 1)
        return (list.filter { it !== old } + next).filter { x.t - it.t < DAYS * 86_400_000L }.sortedBy { it.t }.takeLast(KEEP)
    }

    /** Що надіслати зараз: нове — одразу; повтор відомого — не частіше, ніж раз на 6 годин. */
    internal fun due(list: List<Item>, now: Long) = list.filter { it.told == 0 || it.n > it.told && now - it.toldAt > AGAIN_MS }

    internal fun toJson(list: List<Item>): String = JSONArray().also { a -> list.forEach { i ->
        a.put(JSONObject().put("t", i.t).put("k", i.kind).put("w", i.where).put("m", i.msg).put("s", i.stack).put("e", i.env)
            .put("n", i.n).put("d", i.told).put("da", i.toldAt)) } }.toString()

    internal fun fromJson(s: String): List<Item> = runCatching { JSONArray(s).let { a -> (0 until a.length()).map { k -> a.getJSONObject(k).run {
        Item(getLong("t"), getString("k"), getString("w"), optString("m"), optString("s"), optString("e"), optInt("n", 1), optInt("d"), optLong("da"))
    } } } }.getOrDefault(emptyList())

    // ---------------- Стан ----------------

    /** Надсилати автоматично. */
    val enabled = mutableStateOf(true)
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    /** Збої цього телефона, найновіші першими. */
    val items = _items.asStateFlow()
    /** Застосунок щойно закрився сам — у списку чатів одна картка «що ви робили?». */
    val ask = mutableStateOf<Item?>(null)
    /** Застосунок падає на кожному запуску — RecoveryActivity. */
    @Volatile var looping = false
        private set

    private val scope = safeScope("reports", Dispatchers.IO)
    private val lock = Mutex()
    private var loaded = false
    private lateinit var app: Context
    private val sp get() = app.getSharedPreferences("reports", Context.MODE_PRIVATE)
    private val file get() = File(app.filesDir, "reports.json")

    /** Перший крок у DvoieApp.onCreate: жодної мережі й бази. */
    fun init(ctx: Context) {
        app = ctx.applicationContext
        enabled.value = sp.getBoolean("on", true)
        Trail.init(app)
        app.registerComponentCallbacks(object : android.content.ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) { if (level != android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) Trail.add("trim $level") }
            override fun onConfigurationChanged(c: android.content.res.Configuration) { Trail.add("config ${c.orientation} ${c.screenWidthDp}") }
            @Deprecated("") override fun onLowMemory() { Trail.add("low memory") }
        })
        // падіння в перші 20 с тричі поспіль — застосунок не може стартувати
        val n = if (quickCrash(runCatching { File(app.filesDir, CrashLog.FILE).useLines { it.first() } }.getOrNull())) sp.getInt("boots", 0) + 1 else 0
        if (n != sp.getInt("boots", 0)) sp.edit().putInt("boots", n).commit()
        looping = n >= 3
        scope.launch { lock.withLock { load() }; if (looping) { CrashLog.flush(app); flush() } }
    }
    /** Перший рядок запису про падіння: «час процес на-екрані скільки-с-прожив». */
    internal fun quickCrash(head: String?) = (head?.split(' ')?.getOrNull(3)?.toIntOrNull() ?: Int.MAX_VALUE) < 20
    /** Процес екрана відновлення: лише прочитати налаштування; звіти надсилає головний процес. */
    fun peek(ctx: Context) { app = ctx.applicationContext; enabled.value = sp.getBoolean("on", true) }
    /** Останнє падіння з файла — для листа розробнику: головний процес міг записати його щойно. */
    fun lastFatal(): Item? = fromJson(runCatching { file.readText() }.getOrDefault("[]")).filter { it.fatal }.maxByOrNull { it.t }
    /** Людина сама натиснула «Запустити ще раз»: починаємо рахувати спочатку. */
    fun retryStart() { looping = false; sp.edit().putInt("boots", 0).commit(); File(app.filesDir, CrashLog.FILE).delete() }

    /** Застосунок запустився як слід: підбираємо те, що сталося з минулим процесом. */
    fun collect() { scope.launch {
        runCatching { CrashLog.flush(app) }
        if (Build.VERSION.SDK_INT >= 30) runCatching { exits() }
        delay(4_000); flush()
    } }

    fun setEnabled(on: Boolean) { enabled.value = on; sp.edit().putBoolean("on", on).apply(); if (on) scope.launch { flush() } else again?.cancel() }
    fun clear() { scope.launch { lock.withLock { _items.value = emptyList(); file.delete() } }; ask.value = null }

    private fun load() { if (!loaded) { loaded = true; _items.value = fromJson(runCatching { file.readText() }.getOrDefault("[]")).sortedByDescending { it.t } } }
    /** true — список справді на диску. */
    private fun save(list: List<Item>): Boolean {
        _items.value = list.sortedByDescending { it.t }
        return runCatching { val tmp = File(app.filesDir, "reports.tmp"); tmp.writeText(toJson(list)); tmp.renameTo(file) }.getOrDefault(false)
    }

    fun add(kind: String, where: String, msg: String, stack: String = "", at: Long = System.currentTimeMillis(), env: String = env() + "\n" + Trail.now(), seen: Boolean = false, own: Boolean = false) {
        if (::app.isInitialized) scope.launch { put(kind, where, msg, stack, at, env, seen, own); flush() }
    }

    /** Записати збій у список; true — він уже на диску, і джерело (файл падіння, позначку системи) можна прибирати. */
    internal suspend fun put(kind: String, where: String, msg: String, stack: String, at: Long, env: String, seen: Boolean, own: Boolean = false): Boolean {
        val x = Item(at, kind, where.take(80), Diag.scrub(msg, own).take(400), Diag.scrub(stack, own).take(4000), env.take(1900))
        val kept = lock.withLock { load(); save(merged(_items.value, x)) }
        if (seen && x.fatal && System.currentTimeMillis() - at < 24 * 3600_000L && at - sp.getLong("asked", 0L) > 12 * 3600_000L) {
            sp.edit().putLong("asked", at).apply(); ask.value = x
        }
        return kept
    }

    private var again: Job? = null
    private val box = Outbox(
        next = { if (!enabled.value) null else lock.withLock { load(); due(_items.value, System.currentTimeMillis()).firstOrNull() } },
        send = { x -> if (!enabled.value) Diag.NO_USER else Diag.post(x.kind, x.where, x.msg, x.stack, (if (x.n > 1) "×${x.n} " else "") + x.env, x.t) },
        done = { x -> lock.withLock { save(_items.value.map { if (same(it, x)) it.copy(told = x.n, toldAt = System.currentTimeMillis()) else it }) } },
    )
    /** Надіслати все, що чекає. Немає входу чи мережі — лишається до наступного разу (вхід, поява мережі, запуск) і пробуємо самі, щоразу рідше. */
    suspend fun flush() {
        val code = box.run() ?: return
        if (code == Diag.NO_USER || again?.isActive == true) return
        again = scope.launch { var wait = 15 * 60_000L
            while (true) {
                delay(wait); val c = box.run()
                if (c == Diag.NO_USER || c == null && due(_items.value, System.currentTimeMillis()).isEmpty()) break
                wait = (wait * 2).coerceAtMost(6 * 3600_000L)
            } }
    }
    fun flushSoon() { if (::app.isInitialized) scope.launch { delay(1_500); flush() } }

    // ---------------- Чого виняток не покаже: зависання, нативні падіння, пам'ять ----------------

    /** Причина завершення процесу → вид звіту; null — буденна (змахнули, оновлення, система звільнила фон). */
    internal fun kindOf(reason: Int, importance: Int): String? = when (reason) {
        6 -> ANR; 5 -> NATIVE
        3 -> if (importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) LOWMEM else null
        7, 9 -> "kill"
        else -> null
    }

    /** Стек головного потоку зі знімка, який система робить під час зависання. */
    internal fun mainThread(trace: String): String {
        val l = trace.lines(); val from = l.indexOfFirst { it.startsWith("\"main\"") }
        if (from < 0) return ""
        return l.drop(from).takeWhile { it.isNotBlank() }.map { it.trim() }
            .filter { it.startsWith("\"main\"") || it.startsWith("at ") || it.startsWith("- waiting") || it.startsWith("- locked") || it.startsWith("native:") }
            .take(60).joinToString("\n")
    }

    @RequiresApi(30)
    private suspend fun exits() {
        val now = System.currentTimeMillis()
        val seen = sp.getLong("exits", now - 2 * 86_400_000L)
        val all = app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(app.packageName, 0, 12)
            .filter { it.timestamp > seen && it.processName == app.packageName }
        if (all.isEmpty()) { sp.edit().putLong("exits", seen).apply(); return }
        var kept = true
        for (x in all.sortedBy { it.timestamp }) {
            val kind = kindOf(x.reason, x.importance) ?: continue
            val stack = if (x.reason == ApplicationExitInfo.REASON_ANR) runCatching { x.traceInputStream?.use { s -> mainThread(s.readNBytesCompat(600_000)) } }.getOrNull().orEmpty() else ""
            kept = put(kind, "exit", x.description.orEmpty().ifEmpty { "reason ${x.reason}" }, stack, x.timestamp,
                "pss=${x.pss / 1024}M rss=${x.rss / 1024}M imp=${x.importance}\n" + Trail.of(x.pid),
                seen = x.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) && kept
        }
        if (kept) sp.edit().putLong("exits", all.maxOf { it.timestamp }).apply()   // лише коли все вже на диску
    }
    private fun java.io.InputStream.readNBytesCompat(n: Int): String {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384)
        while (out.size() < n) { val k = read(b); if (k < 0) break; out.write(b, 0, k) }
        return out.toString("UTF-8")
    }

    private var watch: Thread? = null
    /** Вартовий головного потоку: працює, лише поки застосунок на екрані. Стоїть понад 4 с — записуємо, на чому саме. */
    fun watchMain(on: Boolean) {
        Trail.add(if (on) "fg" else "bg")
        if (!on) { watch?.interrupt(); watch = null; return }
        if (watch != null || BuildConfig.DEBUG && android.os.Debug.isDebuggerConnected()) return
        val main = Handler(Looper.getMainLooper())
        watch = Thread({
            var last = -3600_000L   // не 0: щойно ввімкнений телефон — теж телефон, перше зависання записуємо завжди
            try { while (true) {
                val beat = java.util.concurrent.CountDownLatch(1); main.post { beat.countDown() }
                val from = SystemClock.uptimeMillis()
                if (!beat.await(FREEZE_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    val st = Looper.getMainLooper().thread.stackTrace
                    beat.await()
                    val ms = SystemClock.uptimeMillis() - from   // годинник без сну: заснулий телефон — не зависання
                    if (ms >= FREEZE_MS && SystemClock.elapsedRealtime() - last > 30 * 60_000L) {
                        last = SystemClock.elapsedRealtime()
                        add(FREEZE, "main", "main thread blocked for ${ms / 1000} s", st.joinToString("\n") { "at $it" })
                    }
                }
                Thread.sleep(2_000)
            } } catch (_: InterruptedException) {}
        }, "main-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    private const val FREEZE_MS = 4_000L

    /** Стан телефона в мить збою — лише технічні числа. */
    fun env(): String = runCatching {
        val am = app.getSystemService(ActivityManager::class.java); val m = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val rt = Runtime.getRuntime(); val mb = 1024 * 1024
        val disk = StatFs(app.filesDir.path).availableBytes / mb
        val caps = app.getSystemService(ConnectivityManager::class.java).run { getNetworkCapabilities(activeNetwork) }
        val net = when { caps == null -> "none"; caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"; caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"; else -> "other" } +
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) "+vpn" else ""
        val cfg = app.resources.configuration
        "ram=${m.availMem / mb}/${m.totalMem / mb}M heap=${(rt.totalMemory() - rt.freeMemory()) / mb}/${rt.maxMemory() / mb}M disk=${disk}M net=$net " +
            "save=${if (app.getSystemService(PowerManager::class.java).isPowerSaveMode) 1 else 0} fg=${if (Repo.foreground) 1 else 0} " +
            "up=${(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000}s font=${String.format(Locale.US, "%.2f", cfg.fontScale)} w=${cfg.screenWidthDp} " +
            "night=${if (cfg.uiMode and 0x30 == 0x20) 1 else 0} abi=${Build.SUPPORTED_ABIS.firstOrNull()}"
    }.getOrDefault("")
}

/**
 * Слід: останні кроки застосунку — назви екранів і дій, без жодних даних («screen chat/{id}», «send_voice», «net off»).
 * Лежить у файлі, відображеному в пам'ять: переживає й нативне падіння, коли записати вже нічого не можна.
 */
object Trail {
    private const val SIZE = 3_072
    private const val STEPS = 26
    private val ring = ArrayDeque<String>()
    private var buf: MappedByteBuffer? = null
    private var dir: File? = null

    @Synchronized fun init(ctx: Context) {
        runCatching {
            val d = File(ctx.filesDir, "trail").apply { mkdirs() }; dir = d
            val mine = File(d, "${Process.myPid()}.txt"); mine.delete()
            d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
            RandomAccessFile(mine, "rw").use { f -> f.setLength(SIZE.toLong()); buf = f.channel.map(FileChannel.MapMode.READ_WRITE, 0, SIZE.toLong()) }
        }
        add("start ${BuildConfig.VERSION_CODE}")
    }

    @Synchronized fun add(what: String) {
        val t = java.time.LocalTime.now()
        ring.addLast("%02d:%02d:%02d %s".format(Locale.US, t.hour, t.minute, t.second, what.take(60)))
        while (ring.size > STEPS) ring.removeFirst()
        val b = buf ?: return
        val bytes = now().toByteArray().let { if (it.size > SIZE) it.copyOfRange(it.size - SIZE, it.size) else it.copyOf(SIZE) }
        runCatching { b.position(0); b.put(bytes) }
    }

    @Synchronized fun now(): String = ring.joinToString("\n")

    /** Слід іншого процесу — того, що впав. */
    fun of(pid: Int): String = runCatching { String(File(dir, "$pid.txt").readBytes()).trimEnd('\u0000') }.getOrDefault("")
}

/**
 * Надсилання по одному, щоразу за свіжим станом: вимкнули звіти чи очистили список посеред роботи — решта не піде; з'явився новий збій — піде зараз,
 * а не «колись». [next] — що надіслати далі (null — нічого), [send] — код відповіді, [done] — дійшло.
 */
internal class Outbox<T : Any>(private val next: suspend () -> T?, private val send: suspend (T) -> Int, private val done: suspend (T) -> Unit) {
    private val busy = Mutex()
    @Volatile private var more = false
    /** null — усе надіслано (або цим уже зайнятий інший виклик); інакше код, на якому зупинились. */
    suspend fun run(): Int? {
        more = true
        while (more && busy.tryLock()) try {
            more = false
            while (true) { val x = next() ?: break; val code = send(x); if (code !in 200..299) return code; done(x) }
        } finally { busy.unlock() }
        return null
    }
}
