package ua.dvoie.chat.data

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Якість послуги очима людини (власник, 31.12.2026: «побільше питань стабільності, плавності, якості… як швидко приходять сповіщення»):
 * затримка сповіщень, чи не довелось відкривати застосунок, щоб дізнатись про повідомлення, звук у дзвінку, батарея й нагрів.
 * Як і вся статистика ([Metrics]) — лише кількості й проміжки, без вмісту, людей і місць.
 */
object Quality {
    private val sp get() = Repo.app.getSharedPreferences("quality", Context.MODE_PRIVATE)
    private var skew: Long? = null

    /** Час сервера з відповіді на звістку: годинник телефона може бути зсунутий, і тоді кожне сповіщення здавалось би запізнілим. */
    fun clock(server: Long, now: Long = System.currentTimeMillis()) { if (server > 0) { val s = skewOf(server, now); skew = s; real = server - SystemClock.elapsedRealtime(); sp.edit().putLong("skew", s).putLong("skew_at", server).apply() } }
    /** Година сервера без годинника телефона: людина чи мережа переставили його — старий зсув уже бреше, а лічильник від увімкнення ні. */
    @Volatile private var real: Long? = null
    /** Заголовок має точність до секунди й сам їхав мережею: дрібну різницю за зсув не беремо. */
    internal fun skewOf(server: Long, now: Long) = (now - server).let { if (abs(it) < 2_000) 0L else it }
    /** Скільки минуло від миті на сервері; null — миті не знаємо або годинник такий, що міряти нічого. */
    internal fun lagOf(from: Long, now: Long, skew: Long): Long? = if (from <= 0) null else (now - skew - from).let { if (it < -5_000 || it > 30 * 86_400_000L) null else maxOf(0, it) }
    private fun lag(from: Long): Long? = System.currentTimeMillis().let { now ->
        real?.let { r -> val srv = r + SystemClock.elapsedRealtime(); lagOf(from, if (abs(now - srv) < 2_000) now else srv, 0L) }
            ?: lagOf(from, now, if (abs(now - sp.getLong("skew_at", 0L)) < 3 * 86_400_000L) skew ?: sp.getLong("skew", 0L).also { skew = it } else 0L)
    }

    private fun late(name: String, from: Long) {
        val ms = lag(from) ?: return
        Metrics.time(name, minOf(ms, 3_600_000L))
        if (ms > 3_600_000L) Metrics.tally("${name}_1h") else if (ms > 600_000L) Metrics.tally("${name}_10m") else if (ms > 60_000L) Metrics.tally("${name}_1m")
    }

    /** Пуш дійшов до телефона: [sent] — коли Google його прийняв. Дзвінок окремо: там важить кожна секунда. */
    fun push(type: String?, sent: Long, id: String? = null) { if (id != null && !synchronized(met) { met.add("$type|$id").also { if (met.size > 200) met.remove(met.first()) } }) return; when (type) { "call" -> late("ring_lag", sent); "msg", "gmsg" -> late("push_lag", sent) } }

    private val met = LinkedHashSet<String>()   // Google інколи доносить той самий пуш двічі

    /** Показали сповіщення про повідомлення, яке лягло на сервер о [ts]. [how]: push — розбудив Google, check — знайшла власна перевірка. */
    fun shown(ts: Long?, how: String) { late("note_lag", ts ?: return); Metrics.tally("note_$how") }

    /** Повідомлення знайшлось, щойно відкрили застосунок, а чекало понад дві хвилини: сповіщення не було. Раз на відкриття. */
    fun found(ts: Long?) {
        if (SystemClock.elapsedRealtime() - openedAt > 60_000) return
        val ms = lag(ts ?: return) ?: return
        if (ms > 120_000 && ms < 3 * 86_400_000L && blind.compareAndSet(true, false)) Metrics.tally("note_none")
    }
    private val blind = AtomicBoolean(false)

    // ---------- відкрито: скільки, батарея, нагрів ----------
    @Volatile private var openedAt = 0L
    @Volatile private var level = -1
    private fun battery(): Int = Repo.app.getSystemService(BatteryManager::class.java).let { if (it.isCharging) -1 else it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { p -> p in 1..100 } ?: -1 }

    fun opened() { openedAt = SystemClock.elapsedRealtime(); blind.set(true); level = -1; Repo.scope.launch(Dispatchers.IO) { runCatching { level = battery() } } }
    /** Секунди, а не хвилини: двадцять сеансів по 3 хв 59 с ставали годиною, і батарея здавалась ненажерливішою на третину. Чекаємо на заміри — лист іде вже з ними. */
    suspend fun closed() {
        val from = openedAt; val was = level; if (from == 0L || !Metrics.enabled.value) return
        val sec = (SystemClock.elapsedRealtime() - from) / 1000; if (sec < 5) return
        kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching {
            Metrics.tally("use_s", sec); if (sec < 60) return@runCatching
            if (Build.VERSION.SDK_INT >= 29) Metrics.tally("heat_" + heatOf(Repo.app.getSystemService(PowerManager::class.java).currentThermalStatus))
            val now = battery(); if (sec >= 180 && was > 0 && now in 1..was) { Metrics.tally("batt_s", sec); if (now < was) Metrics.tally("batt_drop", (was - now).toLong()) }
        } }
    }
    /** Android: 0 — ні, 1–2 — теплий і вже ледь сповільнюється, 3 і вище — гарячий. */
    internal fun heatOf(s: Int) = if (s <= 0) "no" else if (s <= 2) "warm" else "hot"

    /** Як Android ставиться до застосунку: що рідше ним користуються, то довше він притримує фонову роботу. */
    fun bucket(ctx: Context): String? = if (Build.VERSION.SDK_INT < 28) null else ctx.getSystemService(UsageStatsManager::class.java).appStandbyBucket.let {
        when { it <= 10 -> "active"; it <= 20 -> "working"; it <= 30 -> "frequent"; it <= 40 -> "rare"; else -> "restricted" } }
}

/** Як було чути співрозмовника. Рахує сам WebRTC: скільки звуку довелося домалювати, бо пакети не дійшли. */
class CallQuality {
    /** Потік → скільки звуку й скільки з нього домальовано: після відновлення зв'язку потік новий, а почуте раніше рахується теж. */
    private val streams = HashMap<String, Pair<Long, Long>>()   // guard:race-map читають і пишуть лише методи під @Synchronized
    private val samples get() = streams.values.sumOf { it.first }; private val made get() = streams.values.sumOf { it.second }; private var trip = 0.0; private var trips = 0; private var relay = false

    /** [all] — звіт WebRTC: вид і поля кожного рядка (id — щоб знайти вибраний шлях). */
    @Synchronized fun take(all: List<Triple<String, String, Map<String, Any?>>>) {
        fun Map<String, Any?>.n(k: String) = (this[k] as? Number)?.toDouble() ?: 0.0
        all.filter { it.second == "inbound-rtp" && it.third["kind"] == "audio" }.forEach { (id, _, m) -> streams[id] = m.n("totalSamplesReceived").toLong() to (m.n("concealedSamples") - m.n("silentConcealedSamples")).toLong() }
        val chosen = all.firstOrNull { it.second == "transport" }?.third?.get("selectedCandidatePairId")
        val path = all.firstOrNull { it.second == "candidate-pair" && it.first == chosen }?.third ?: all.firstOrNull { it.second == "candidate-pair" && it.third["nominated"] == true && it.third["state"] == "succeeded" }?.third ?: return
        path.n("currentRoundTripTime").takeIf { it > 0 }?.let { trip += it * 1000; trips++ }
        if (all.any { (it.first == path["localCandidateId"] || it.first == path["remoteCandidateId"]) && it.third["candidateType"] == "relay" }) relay = true
    }

    /** good — чисто, fair — часом губиться, poor — важко розібрати; null — розмова закоротка, щоб судити. */
    @Synchronized fun grade(): String? { if (samples < 48_000L * 8) return null; val lost = made * 100.0 / samples; return if (lost < 2) "good" else if (lost < 6) "fair" else "poor" }
    @Synchronized fun report() {
        Metrics.tally("call_" + (grade() ?: return)); if (trips > 0) Metrics.time("call_trip", (trip / trips).toLong()); if (relay) Metrics.tally("call_relay")
    }
}
