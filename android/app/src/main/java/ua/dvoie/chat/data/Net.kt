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

    /** Що каже система про мережу за замовчуванням: є інтернет / Android її перевірив. */
    @Volatile private var hasInternet = true
    @Volatile private var validated = true
    /** Коли сервер востаннє точно відповів. */
    @Volatile private var lastProof = 0L
    private const val PROOF_FRESH = 3 * 60_000L

    fun init(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        // поза колбеком синхронний запит коректний
        runCatching {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }
        publish()
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                // з Android 8 за onAvailable завжди йде onCapabilitiesChanged — стан беремо звідти
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    publish()
                }
                override fun onLost(network: Network) {
                    hasInternet = false; validated = false; lastProof = 0L
                    publish()
                }
            })
        }
    }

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
        if (!was && now) Repo.onNetworkBack()
    }
}
