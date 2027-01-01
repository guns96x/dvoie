package ua.dvoie.chat.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Чи є зараз інтернет. Потрібно, щоб у бульбашці писати «чекає мережі» замість безкінечного годинника,
 * а в шапці чату — плашку «Немає мережі». Коли мережа з'являється — одразу дошлемо все, що чекало.
 *
 * Плашка висіла при робочому інтернеті (відгук 06.12): ми вимагали від Android позначку «перевірено» (VALIDATED),
 * а її інколи немає, хоча інтернет є (VPN, заблокована перевірка Google, деякі Wi-Fi), і читали стан синхронно
 * всередині колбека, де Android віддає застаріле. Тепер: стан — з самого колбека; без «перевірено» вважаємо
 * мережу робочою, якщо сервер нещодавно відповідав ([proof] — Firestore, вивантаження, серцебиття).
 */
object Net {
    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()
    /** За трафік платять (мобільний, роздача з телефона): великі файли самі не качаємо ([Repo.autoLimit]). */
    private val _metered = MutableStateFlow(false)
    val metered = _metered.asStateFlow()
    /** Лише для перевірок. */
    internal fun testMetered(on: Boolean) { _metered.value = on }
    internal fun testOnline(on: Boolean) { _online.value = on }

    /** Що каже система про мережу за замовчуванням: є інтернет / Android її перевірив. */
    @Volatile private var hasInternet = true
    @Volatile private var validated = true
    /** Коли сервер востаннє точно відповів. */
    @Volatile private var lastProof = 0L
    private const val PROOF_FRESH = 3 * 60_000L

    /** Мегабайти рахують? VPN Android вважає платним сам по собі, навіть поверх домашнього Wi‑Fi, — тоді дивимось на мережу під ним. */
    private fun costs(cm: ConnectivityManager, caps: NetworkCapabilities): Boolean {
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return false
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true
        @Suppress("DEPRECATION") return runCatching { cm.allNetworks.none { n -> cm.getNetworkCapabilities(n)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } == true } }.getOrDefault(true)
    }

    fun init(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        // поза колбеком синхронний запит коректний
        runCatching {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            _metered.value = caps != null && costs(cm, caps)
        }
        publish()
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                // з Android 8 за onAvailable завжди йде onCapabilitiesChanged — стан беремо звідти
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    _metered.value = costs(cm, caps)
                    val up = caps.linkUpstreamBandwidthKbps; if (up > upKbps * 3 || up * 3 < upKbps) realAt = 0L   // інша мережа — старий вимір не діє
                    upKbps = up
                    publish()
                }
                override fun onAvailable(network: Network) { Live.nudge() }   // Wi‑Fi → мобільний: старе з'єднання ще «живе», але вже нікуди не веде
                override fun onLost(network: Network) {
                    hasInternet = false; validated = false; lastProof = 0L; realAt = 0L
                    publish()
                }
            })
        }
    }

    // ---- швидкість ----
    @Volatile private var upKbps = 0          // що думає система про вивантаження
    @Volatile private var real = 0.0; @Volatile private var realAt = 0L   // що виміряли самі
    /** Лише для перевірок: «дуже повільно» (true) чи «швидко» (false). */
    @Volatile var testSlow: Boolean? = null
    /** Вивантажили [bytes] за [ms]: дрібне нічого не каже про швидкість. */
    fun sent(bytes: Long, ms: Long) { if (bytes > 20_000 && ms > 200) { real = bytes * 8.0 / ms; realAt = System.currentTimeMillis() } }
    /** Швидкість вивантаження, кбіт/с; null — не знаємо. Свій вимір (до 5 хв) важливіший за оцінку системи: та на «E» буває й нульовою, й надто бадьорою. */
    private fun kbps(): Double? = if (realAt > System.currentTimeMillis() - 5 * 60_000) real else if (upKbps in 1..250) upKbps * 0.6 else null
    /** Скільки секунд піде на [bytes]; не знаємо — рахуємо за звичайний мобільний. */
    fun seconds(bytes: Long): Double = testSlow?.let { if (it) 1e6 else 0.1 } ?: (bytes * 8.0 / 1000 / (kbps() ?: 2000.0).coerceAtLeast(0.5))
    /** Саме поганий зв'язок («E», край покриття), а не просто великий файл: на звичайному інтернеті довге відео йде як є. */
    fun poor(bytes: Long): Boolean = testSlow ?: poor(bytes, kbps())
    internal fun poor(bytes: Long, kbps: Double?): Boolean = kbps != null && kbps < POOR && bytes * 8.0 / 1000 / kbps.coerceAtLeast(0.5) > 25
    /** За [ms] вивантажено [gone] із [all]: чи видно, що зв'язок поганий. Google звітує шматками по 256 КБ, тож нуль за 12 с — це менше за 175 кбіт/с. */
    internal fun crawling(gone: Long, all: Long, ms: Long): Boolean = gone * 8.0 / ms < POOR && poor(all - gone, (gone * 8.0 / ms).coerceAtLeast(20.0))
    private const val POOR = 250.0

    /** Сервер щойно відповів — зв'язок точно є, хоч би що казала система. */
    fun proof() {
        lastProof = System.currentTimeMillis()
        if (!_online.value) publish()
    }

    private fun publish() {
        val was = _online.value
        val now = lastProof > System.currentTimeMillis() - PROOF_FRESH || (hasInternet && validated)
        _online.value = now
        // мережа повернулась — дошлемо черговані повідомлення, не чекаючи WorkManager
        if (was != now) Trail.add(if (now) "net on" else "net off")
        if (!was && now) { Repo.onNetworkBack(); Reports.flushSoon() }
    }
}
