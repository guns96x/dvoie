package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import java.util.Calendar

/**
 * Тихий режим: жодного звуку, вібрації й підсвічування екрана від Dvoie — сповіщення лише тихо лягають у шторку.
 * Вмикається вручну (на годину, на 8 годин, доки не вимкну), за розкладом (напр. 22:00–07:00 у вибрані дні)
 * або плиткою в шторці швидких налаштувань ([QuietTile]).
 *
 * Де діє: сповіщення повідомлень і «дотиків» (Push.kt, Buzz.kt) — окремий канал з низькою важливістю;
 * звуки й вібровідгук у самому застосунку (SoundFx, Haptic у Feel.kt); вхідні дзвінки (CallUi.kt) —
 * якщо не дозволено «Дзвінки дзвонять», то без мелодії й без повноекранного виклику.
 */
object Quiet {
    const val CH = "quiet_v1"
    private lateinit var sp: android.content.SharedPreferences

    /** Ручне ввімкнення: до якого часу (0 — вимкнено, Long.MAX_VALUE — доки не вимкну). */
    val manualUntil = mutableLongStateOf(0L)
    /** Розклад. Хвилини від півночі; [from] > [to] — через північ (22:00–07:00). */
    val scheduleOn = mutableStateOf(false)
    val from = mutableIntStateOf(22 * 60)
    val to = mutableIntStateOf(7 * 60)
    /** Дні тижня розкладу: біт 0 — понеділок … біт 6 — неділя. */
    val days = mutableIntStateOf(0b1111111)
    /** Дзвінки все одно дзвонять (для тих, кому важливо не пропустити дзвінок). */
    val callsRing = mutableStateOf(false)
    /** «Терміново» від співрозмовника пробиває тишу й беззвучний чат. */
    val urgentPass = mutableStateOf(true)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("quiet", Context.MODE_PRIVATE)
        manualUntil.longValue = sp.getLong("until", 0L)
        scheduleOn.value = sp.getBoolean("sched", false)
        from.intValue = sp.getInt("from", 22 * 60)
        to.intValue = sp.getInt("to", 7 * 60)
        days.intValue = sp.getInt("days", 0b1111111)
        callsRing.value = sp.getBoolean("calls", false)
        urgentPass.value = sp.getBoolean("urgent", true)
    }

    private fun save(ctx: Context) {
        if (!::sp.isInitialized) return
        sp.edit().putLong("until", manualUntil.longValue).putBoolean("sched", scheduleOn.value)
            .putInt("from", from.intValue).putInt("to", to.intValue).putInt("days", days.intValue)
            .putBoolean("calls", callsRing.value).putBoolean("urgent", urgentPass.value).apply()
        refreshTile(ctx)
    }

    /** Чи тиша зараз. */
    fun active(now: Long = System.currentTimeMillis()): Boolean =
        manualUntil.longValue > now || (scheduleOn.value && inSchedule(now) && !skipped(now))

    /** Дзвінок — тихо (без мелодії й повноекранного виклику)? */
    fun silenceCalls() = active() && !callsRing.value

    fun inSchedule(now: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val d = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7          // понеділок = 0
        fun day(i: Int) = days.intValue and (1 shl ((i + 7) % 7)) != 0
        val f = from.intValue; val t = to.intValue
        return when {
            f == t -> false
            f < t -> m in f until t && day(d)
            else -> (m >= f && day(d)) || (m < t && day(d - 1))   // ніч: ранок належить учорашньому дню
        }
    }

    fun setManual(ctx: Context, until: Long) { manualUntil.longValue = until; save(ctx) }
    fun setSchedule(ctx: Context, on: Boolean = scheduleOn.value, f: Int = from.intValue, t: Int = to.intValue, d: Int = days.intValue) {
        scheduleOn.value = on; from.intValue = f; to.intValue = t; days.intValue = d; save(ctx)
    }
    fun setCallsRing(ctx: Context, on: Boolean) { callsRing.value = on; save(ctx) }
    fun setUrgentPass(ctx: Context, on: Boolean) { urgentPass.value = on; save(ctx) }

    /** Перемикач (плитка, шторка): увімкнути «доки не вимкну» або вимкнути зовсім (і на сьогоднішній розклад теж). */
    fun toggle(ctx: Context) {
        if (active()) {
            manualUntil.longValue = 0L
            // вимкнули посеред розкладу — не вмикаємо одразу знову: пропускаємо поточний інтервал
            if (scheduleOn.value && inSchedule(System.currentTimeMillis()) && ::sp.isInitialized) sp.edit().putLong("skipUntil", nextScheduleEnd()).apply()
        } else { manualUntil.longValue = Long.MAX_VALUE; if (::sp.isInitialized) sp.edit().remove("skipUntil").apply() }
        save(ctx)
    }

    private fun nextScheduleEnd(): Long {
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        cal.set(Calendar.HOUR_OF_DAY, to.intValue / 60); cal.set(Calendar.MINUTE, to.intValue % 60); cal.set(Calendar.SECOND, 0)
        if (to.intValue <= m) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    /** Розклад, але користувач вручну вимкнув тишу на цей інтервал. */
    private fun skipped(now: Long) = ::sp.isInitialized && sp.getLong("skipUntil", 0L) > now

    /** Канал для тихих сповіщень: низька важливість — без звуку, вібрації, спливання й підсвічування. */
    fun channel(ctx: Context): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(NotificationChannel(CH, L("Тихий режим"), NotificationManager.IMPORTANCE_LOW).apply {
                description = L("Сповіщення, поки ввімкнено тихий режим: без звуку, вібрації й підсвічування")
                setSound(null, null); enableVibration(false); enableLights(false); setShowBadge(true)
            })
        }
        return CH
    }

    fun refreshTile(ctx: Context) {
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, QuietTile::class.java)) }
    }

    fun label(): String {
        val n = System.currentTimeMillis()
        return when {
            manualUntil.longValue == Long.MAX_VALUE -> L("Увімкнено, доки не вимкнете")
            manualUntil.longValue > n -> L("Увімкнено до {0}", timeOf(manualUntil.longValue))
            scheduleOn.value && inSchedule(n) && !skipped(n) -> L("За розкладом до {0}", hm(to.intValue))
            scheduleOn.value -> L("За розкладом {0}–{1}", hm(from.intValue), hm(to.intValue))
            else -> L("Вимкнено")
        }
    }

    fun hm(min: Int) = "%02d:%02d".format(min / 60, min % 60)
}

/** Плитка «Тихий режим» у шторці швидких налаштувань. */
class QuietTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (Quiet.active()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = L("Тихий режим")
            if (android.os.Build.VERSION.SDK_INT >= 29) subtitle = if (Quiet.active()) L("Dvoie мовчить") else L("Вимкнено")
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        Quiet.toggle(applicationContext)
        onStartListening()
    }
}
