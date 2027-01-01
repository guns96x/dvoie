package ua.dvoie.chat.data

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.io.File

/**
 * Фонові задачі з «подушкою безпеки»: неперехоплена помилка в одній задачі не валить увесь застосунок
 * і не зупиняє сусідні задачі (SupervisorJob) — лише записується в журнал помилок.
 */
fun safeScope(name: String, dispatcher: CoroutineDispatcher): CoroutineScope =
    CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, e ->   // guard:scope це і є safeScope
        Log.w("Dvoie", "unhandled in $name", e)
        runCatching { Repo.logError("unhandled:$name", e) }
    })

/**
 * Дочекатись запису на сервері, але недовго. Зв'язку немає — запис лишається в черзі Firestore й дійде сам, тож людину не тримаємо: false.
 * Відмова сервера (правила) — виняток, як у `await()`. Усе, на що людина дивиться й чекає, — лише так (сторож `forever`): голий `await()` без мережі
 * не повертається ніколи, і колесо крутилось би вічно.
 */
suspend fun com.google.android.gms.tasks.Task<*>.orLater(ms: Long = 6_000): Boolean =
    kotlinx.coroutines.withTimeoutOrNull(ms) { this@orLater.await(); true } ?: false

/** Сервер відмовив за правилами. */
internal fun denied(e: Throwable) = e is com.google.firebase.firestore.FirebaseFirestoreException && e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED

/**
 * Відмова, за якою запис насправді вже зроблено. Відповідь сервера губиться дорогою (ліфт, метро), Firestore сам шле той самий запис удруге, а правила повтор
 * відхиляють: удруге не створиш і не видалиш. Людина бачила помилку про те, що вийшло, а нова група в неї зникала (стенд, частина «обрив», 31.12.2026).
 * [look] — глянути на сервері, чи там уже так, як ми хотіли; не дізналися — відмова лишається відмовою. Перелік таких правил тримає `AgainTest`.
 */
internal suspend fun Throwable.butDone(look: suspend () -> Boolean): Boolean = denied(this) && (kotlinx.coroutines.withTimeoutOrNull(10_000) {
    try { look() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
} ?: false)

/**
 * Знімки одного документа приходять один за одним, а обробляються у фоні: старіший міг закінчитись пізніше й лягти поверх новішого — склад групи,
 * «прочитано», місце наживо. Тут для кожного ключа робота йде строго по черзі, а якщо поки що прийшло кілька — береться лише останнє.
 */
class Latest(private val scope: CoroutineScope, private val onError: (Throwable) -> Unit = { Repo.logError("latest", it) }) {
    private val next = HashMap<String, suspend () -> Unit>()
    private val busy = HashSet<String>()
    fun post(key: String, work: suspend () -> Unit) {
        synchronized(next) { next[key] = work; if (!busy.add(key)) return }
        scope.launch {
            while (true) {
                val w = synchronized(next) { next.remove(key) ?: run { busy -= key; null } } ?: break
                try { w() } catch (e: Throwable) { if (e !is kotlinx.coroutines.CancellationException) onError(e) }
            }
        }
    }
}

/**
 * Падіння застосунку: записуємо на телефоні одразу (процес от-от завершиться, мережі вже не дочекатися),
 * а в журнал помилок відправляємо під час наступного запуску. Інакше справжні падіння ми не бачимо взагалі.
 */
object CrashLog {
    internal const val FILE = "last_crash.txt"

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                File(app.filesDir, FILE).writeText(
                    "${System.currentTimeMillis()} ${android.os.Process.myPid()} ${if (Repo.foreground) 1 else 0} ${(android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000}\n${t.name}\n${Diag.scrub(e.toString(), e is Tech)}\n${Diag.scrub(e.stackTraceToString(), e is Tech).take(6000)}"   // очищене одразу: файл лежить на диску до наступного запуску
                )
                File(app.filesDir, FILE).appendText(ENV + Reports.env())
            }
            prev?.uncaughtException(t, e)
        }
    }

    private const val ENV = "\n\u0001env\n"
    private val gate = kotlinx.coroutines.sync.Mutex()

    /**
     * Перенести записи про попередні падіння у звіти. Файл зникає лише тоді, коли звіт уже на диску: застосунок міг знову впасти чи скінчилося місце.
     * Спершу запис дістає власну назву — нове падіння не ляже поверх старого. Перший рядок: час, процес, чи був застосунок на екрані.
     */
    suspend fun flush(ctx: Context) = gate.withLock {
        val dir = ctx.applicationContext.filesDir
        File(dir, FILE).let { if (it.exists()) it.renameTo(File(dir, "crash_${it.lastModified()}.txt")) }
        val all = dir.listFiles { _, n -> n.startsWith("crash_") && n.endsWith(".txt") }.orEmpty().sortedBy { it.name }
        all.dropLast(5).forEach { it.delete() }
        all.takeLast(5).forEach { f -> if (runCatching { take(f.readText()) }.getOrDefault(false)) f.delete() }
    }

    private suspend fun take(all: String): Boolean {
        val text = all.substringBefore(ENV); if (text.isBlank()) return true
        val lines = text.lines(); val head = lines[0].split(' ')
        return Reports.put(Reports.CRASH, "crash", lines.getOrElse(2) { "crash" }, lines.drop(3).joinToString("\n"), head[0].toLongOrNull() ?: System.currentTimeMillis(),
            all.substringAfter(ENV, "") + "\n" + (head.getOrNull(1)?.toIntOrNull()?.let(Trail::of) ?: ""), seen = head.getOrNull(2) != "0")
    }
}
