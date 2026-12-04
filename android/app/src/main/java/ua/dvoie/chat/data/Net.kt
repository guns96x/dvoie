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
 */
object Net {
    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()

    fun init(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        _online.value = check(cm)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { update(cm) }
                override fun onLost(network: Network) { update(cm) }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { update(cm) }
            })
        }
    }

    private fun update(cm: ConnectivityManager) {
        val was = _online.value
        val now = check(cm)
        _online.value = now
        // мережа повернулась — дошлемо черговані повідомлення, не чекаючи WorkManager
        if (!was && now) Repo.onNetworkBack()
    }

    private fun check(cm: ConnectivityManager): Boolean = runCatching {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(true)
}
