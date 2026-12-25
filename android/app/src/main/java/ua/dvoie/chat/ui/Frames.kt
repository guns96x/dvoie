package ua.dvoie.chat.ui

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import ua.dvoie.chat.data.Metrics

/**
 * Плавність і швидкість на справжніх телефонах: скільки кадрів запізнилось на кожному екрані й за скільки застосунок відкривається.
 * Рахує сама система (FrameMetrics) в окремому потоці; у звістку йдуть лише кількості по екранах ([Metrics]).
 */
object Frames {
    /** Назва екрана без номерів чату чи повідомлення: «chat», «view», «settings». */
    @Volatile private var screen = "start"
    private var on: Pair<Window, Window.OnFrameMetricsAvailableListener>? = null
    private val lane by lazy { Handler(HandlerThread("frames", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }

    fun at(route: String?) {
        val s = (route ?: return).substringBefore('/').filter { it in 'a'..'z' }.ifEmpty { "other" }
        if (s == screen) return
        screen = s; Metrics.tally("scr_$s")
    }

    /** Кадр у мережі вікна запізнився, якщо не встиг до свого терміну; до Android 12 термін невідомий — беремо два кадри. */
    fun watch(a: Activity) {
        if (!Metrics.enabled.value || on?.first === a.window) return
        on?.let { (w, l) -> runCatching { w.removeOnFrameMetricsAvailableListener(l) } }; on = null   // екран перестворено (поворот, тема) — вікно вже інше
        @Suppress("DEPRECATION")
        val budget = 1_000_000_000L / (a.windowManager.defaultDisplay.refreshRate.takeIf { it > 30f } ?: 60f).toLong()
        val l = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener   // перший кадр вікна — це запуск, його міряємо окремо
            val t = m.getMetric(FrameMetrics.TOTAL_DURATION)
            val term = if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 } ?: (budget * 2) else budget * 2
            Metrics.frame(screen, t > term, t > 50_000_000L, t > 700_000_000L)
        }
        runCatching { a.window.addOnFrameMetricsAvailableListener(l, lane); on = a.window to l }
    }
    fun stop(a: Activity) { on?.let { (w, l) -> if (w === a.window) { runCatching { w.removeOnFrameMetricsAvailableListener(l) }; on = null } } }

    // ---------- запуск ----------
    private var born = 0L
    private var cold = false
    private var ready = false
    /** Початок MainActivity.onCreate: процес щойно створено саме заради екрана — «холодний» запуск, інакше застосунок уже жив у фоні. [again] — поворот чи тема, а не запуск. */
    fun opening(again: Boolean) {
        if (again) { ready = true; return }
        val now = SystemClock.elapsedRealtime(); val since = now - Process.getStartElapsedRealtime()
        cold = !ready && since < 4_000; born = if (cold) now - since else now; ready = false
    }
    /** Людина вже бачить свої чати (чи екран входу, коду). */
    fun ready(what: String) {
        if (ready || born == 0L) return
        ready = true; Metrics.time((if (cold) "start_cold" else "start_warm") + what, SystemClock.elapsedRealtime() - born)
    }
}
