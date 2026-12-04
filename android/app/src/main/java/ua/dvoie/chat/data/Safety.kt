package ua.dvoie.chat.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Фонові задачі з «подушкою безпеки»: неперехоплена помилка в одній задачі не валить увесь застосунок
 * і не зупиняє сусідні задачі (SupervisorJob) — лише записується в журнал помилок.
 */
fun safeScope(name: String, dispatcher: CoroutineDispatcher): CoroutineScope =
    CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, e ->
        Log.w("Dvoie", "unhandled in $name", e)
        runCatching { Repo.logError("unhandled:$name", e) }
    })

/**
 * Падіння застосунку: записуємо на телефоні одразу (процес от-от завершиться, мережі вже не дочекатися),
 * а в журнал помилок відправляємо під час наступного запуску. Інакше справжні падіння ми не бачимо взагалі.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                File(app.filesDir, FILE).writeText(
                    "${System.currentTimeMillis()}\n${t.name}\n${e}\n${e.stackTraceToString().take(6000)}"
                )
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** Відправити запис про попереднє падіння (якщо був) і прибрати його. */
    fun flush(ctx: Context) {
        val f = File(ctx.applicationContext.filesDir, FILE)
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrNull()
        f.delete()
        if (text.isNullOrBlank()) return
        val lines = text.lines()
        Repo.logError("crash", CrashReport(lines.getOrElse(2) { "crash" }, lines.drop(3).joinToString("\n")))
    }

    private class CrashReport(msg: String, private val st: String) : Exception(msg) {
        override fun toString() = message ?: "crash"
        override fun getStackTrace(): Array<StackTraceElement> = emptyArray()
        override fun printStackTrace(s: java.io.PrintWriter) { s.println(message); s.println(st) }
        override fun printStackTrace(s: java.io.PrintStream) { s.println(message); s.println(st) }
    }
}
