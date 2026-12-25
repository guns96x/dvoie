package ua.dvoie.chat.call

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo

/** Куди йде звук рації: динамік, навушники (Bluetooth чи дротові), біля вуха. Вибір можна зробити ще до приєднання. */
object AudioRoutes {
    enum class Kind { SPEAKER, BLUETOOTH, WIRED, EAR }
    data class Route(val kind: Kind, val id: Int, val name: String)

    var list by mutableStateOf<List<Route>>(emptyList())
        private set
    var pick by mutableStateOf<Route?>(null)
        private set

    private val app: Context get() = Repo.app
    private val am get() = app.getSystemService(AudioManager::class.java)
    private val prefs get() = app.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private var users = 0
    private var active = false
    private var sco = false

    private val cb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = refresh()
    }

    /** Список пристроїв потрібен екрану чи ввімкненій рації; кожному виклику — свій [release]. */
    fun acquire() {
        if (users++ == 0) { list = emptyList(); pick = null; refresh(); runCatching { am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) } }
    }
    fun release() { if (users > 0 && --users == 0) runCatching { am.unregisterAudioDeviceCallback(cb) } }

    private fun kindOf(type: Int): Kind? = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Kind.SPEAKER
        type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Kind.EAR
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> Kind.BLUETOOTH
        Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) -> Kind.BLUETOOTH
        type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_USB_HEADSET -> Kind.WIRED
        else -> null
    }

    private fun devices(): List<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    private fun refresh() {
        val before = list
        list = runCatching { devices() }.getOrDefault(emptyList()).mapNotNull { d ->
            val k = kindOf(d.type) ?: return@mapNotNull null
            Route(k, d.id, when (k) {
                Kind.SPEAKER -> L("Динамік")
                Kind.EAR -> L("Біля вуха")
                Kind.WIRED -> L("Навушники")
                Kind.BLUETOOTH -> d.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
            })
        }.distinctBy { if (it.kind == Kind.BLUETOOTH) it.name else it.kind.name }.sortedBy { it.kind.ordinal }
        val external = { r: Route -> r.kind == Kind.BLUETOOTH || r.kind == Kind.WIRED }
        // щойно під'єднали навушники — звук туди; вибраний пристрій зник — на динамік
        val fresh = if (before.isEmpty()) null else list.firstOrNull { external(it) && before.none { b -> b.name == it.name } }
        val old = pick
        pick = fresh ?: old?.let { o -> list.firstOrNull { it.kind == o.kind && it.name == o.name } }
            ?: (if (old == null) saved() ?: list.firstOrNull(external) else null)
            ?: list.firstOrNull { it.kind == Kind.SPEAKER } ?: list.firstOrNull()
        if (active) apply()
    }

    private fun saved(): Route? = prefs.getString("route", null)?.let { k -> list.firstOrNull { it.kind.name == k } }

    fun choose(r: Route) {
        pick = r
        prefs.edit().putString("route", r.kind.name).apply()
        if (active) apply()
    }

    /** Є жива розмова — вмикаємо режим зв'язку й вибраний пристрій. */
    fun on() { if (active) return; active = true; runCatching { am.mode = AudioManager.MODE_IN_COMMUNICATION }; apply() }

    fun off() {
        if (!active) return
        active = false
        if (CallManager.session.value != null) { sco = false; return }   // далі звуком керує дзвінок (і гарнітуру вимкне він): наступного разу вмикаємо її наново
        @Suppress("DEPRECATION")
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
            else { if (sco) { am.isBluetoothScoOn = false; am.stopBluetoothSco(); sco = false }; am.isSpeakerphoneOn = false }
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun apply() {
        val r = pick ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices.firstOrNull { it.id == r.id }?.let { am.setCommunicationDevice(it) }
            else @Suppress("DEPRECATION") {
                if (r.kind == Kind.BLUETOOTH) { if (!sco) { am.startBluetoothSco(); sco = true }; am.isBluetoothScoOn = true }
                else if (sco) { am.isBluetoothScoOn = false; am.stopBluetoothSco(); sco = false }
                am.isSpeakerphoneOn = r.kind == Kind.SPEAKER
            }
        }.onFailure { Repo.logError("radio-route", it) }
    }
}
