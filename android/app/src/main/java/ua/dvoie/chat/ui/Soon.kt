package ua.dvoie.chat.ui

import androidx.compose.runtime.mutableStateOf
import kotlin.reflect.KProperty

/**
 * Прохання зі сповіщення («Передзвонити», «Слухати», «Приєднатися»): виконає його екран, щойно відкриється, — але лише одразу.
 * Натиснули, а застосунок під кодом, і його не розблокували: доти прохання чекало скільки завгодно, і за години застосунок сам дзвонив
 * чи вголос вмикав голосове, щойно відкривали чат (31.12.2026). Дві хвилини — удосталь, щоб ввести код.
 */
internal class Soon<T : Any>(private val now: () -> Long = android.os.SystemClock::elapsedRealtime) {
    private val asked = mutableStateOf<Pair<T, Long>?>(null)
    operator fun getValue(o: Any?, p: KProperty<*>): T? = asked.value?.takeIf { now() - it.second < PATIENCE }?.first
    operator fun setValue(o: Any?, p: KProperty<*>, v: T?) { asked.value = v?.let { it to now() } }
    companion object { const val PATIENCE = 120_000L }
}
