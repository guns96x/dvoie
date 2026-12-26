package ua.dvoie.chat.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo

/** Куди йде звук рації: динамік, навушники (Bluetooth чи дротові), біля вуха. Вибір можна зробити ще до приєднання. */
object AudioRoutes {
    enum class Kind { SPEAKER, BLUETOOTH, WIRED, EAR }
    /** [ble] — новіший Bluetooth LE Audio: мікрофон і звук там працюють разом, перемикати нічого. */
    data class Route(val kind: Kind, val id: Int, val name: String, val ble: Boolean = false)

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

    /**
     * Кнопка навушника керує рацією ([RadioKeys]). Поки слухаємо, звичайні Bluetooth-навушники лишаються в режимі музики: звук чистіший, батарея
     * живе довше, а стискання приходить кнопкою. Їхній мікрофон відкриваємо лише на час розмови ([openMic]) — на це йде до секунди.
     */
    var hands = false
        set(v) { if (field == v) return; field = v; if (active) apply() }
    /** Звук іде в навушники. */
    val outside: Boolean get() = pick?.kind.let { it == Kind.BLUETOOTH || it == Kind.WIRED }
    private var micOn = false
    /** Канал мікрофона Bluetooth (SCO) справді відкрито. */
    private var scoUp = false

    private val scoRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val up = if (i.action == AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) when (i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1)) {
                AudioManager.SCO_AUDIO_STATE_CONNECTED -> true; AudioManager.SCO_AUDIO_STATE_DISCONNECTED -> false; else -> return
            } else when (i.getIntExtra("android.bluetooth.profile.extra.STATE", -1)) { 12 -> true; 10 -> false; else -> return }
            if (up == scoUp) return
            scoUp = up
            if (up || !hands || !wantsSco()) return
            // закрили не ми — це стиснули навушник (для нього це «кінець дзвінка») або він зник
            if (micOn) RadioKeys.hungUp()
            else Handler(Looper.getMainLooper()).postDelayed({ if (hands && !scoUp && wantsSco()) RadioKeys.hungUp() }, 400)
        }
    }
    private fun wantsSco() = (active || micOn) && pick?.let { it.kind == Kind.BLUETOOTH && !it.ble && (micOn || !music(it)) } == true
    /** Ці навушники вміють грати музику, тож чекати можна й без відкритого мікрофона. */
    private fun music(r: Route) = hands && r.kind == Kind.BLUETOOTH && !r.ble &&
        runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP } }.getOrDefault(false)

    /** Відкрити мікрофон навушників перед розмовою кнопкою; false — не вдалося. */
    suspend fun openMic(): Boolean {
        val r = pick ?: return true
        if (r.kind != Kind.BLUETOOTH) return true
        micOn = true
        if (r.ble) { apply(); delay(300); return micOn }
        if (!scoUp) { @Suppress("DEPRECATION") runCatching { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else { am.stopBluetoothSco(); sco = false } }; apply() }
        repeat(80) { if (!micOn) return false; if (scoUp) return true; delay(50) }
        // частина телефонів про відкритий канал не повідомляє: віримо вибраному пристроєві
        if (Build.VERSION.SDK_INT >= 31 && am.communicationDevice?.id == r.id) return true
        closeMic()
        return false
    }
    fun closeMic() { if (!micOn) return; micOn = false; if (active) apply() else quit() }
    /** Мікрофон навушників для запису голосового, поки він відкритий. */
    fun headMic(): AudioDeviceInfo? = if (!micOn) null else am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        .firstOrNull { kindOf(it.type) == Kind.BLUETOOTH }

    private val cb = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = refresh()
    }

    /** Список пристроїв потрібен екрану чи ввімкненій рації; кожному виклику — свій [release]. */
    fun acquire() {
        if (users++ == 0) { list = emptyList(); pick = null; refresh(); runCatching { am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper())) }
            // обидва надсилає лише система; другий приходить, коли є дозвіл «Пристрої поблизу»
            runCatching { ContextCompat.registerReceiver(app, scoRx, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED).apply {
                addAction("android.bluetooth.headset.profile.action.AUDIO_STATE_CHANGED") }, ContextCompat.RECEIVER_EXPORTED) } }
    }
    fun release() { if (users > 0 && --users == 0) { runCatching { am.unregisterAudioDeviceCallback(cb) }; runCatching { app.unregisterReceiver(scoRx) }; scoUp = false } }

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
            }, ble = Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }.distinctBy { if (it.kind == Kind.BLUETOOTH) it.name else it.kind.name }.sortedBy { it.kind.ordinal }
        val external = { r: Route -> r.kind == Kind.BLUETOOTH || r.kind == Kind.WIRED }
        // щойно під'єднали навушники — звук туди; вибраний пристрій зник — на динамік
        val fresh = if (before.isEmpty()) null else list.firstOrNull { external(it) && before.none { b -> b.name == it.name } }
        val old = pick
        pick = fresh ?: old?.let { o -> list.firstOrNull { it.kind == o.kind && it.name == o.name } }
            ?: (if (old == null) saved() ?: list.firstOrNull(external) else null)
            ?: list.firstOrNull { it.kind == Kind.SPEAKER } ?: list.firstOrNull()
        if (active || micOn) apply()
    }

    private fun saved(): Route? = prefs.getString("route", null)?.let { k -> list.firstOrNull { it.kind.name == k } }

    fun choose(r: Route) {
        pick = r
        prefs.edit().putString("route", r.kind.name).apply()
        if (active) apply()
    }

    /** Є жива розмова — вмикаємо режим зв'язку й вибраний пристрій. */
    fun on() { if (active) return; active = true; apply() }

    fun off() {
        if (!active && !micOn) return
        active = false; micOn = false
        quit()
    }
    private fun quit() {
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
        if (!micOn && music(r)) { quit(); return }
        runCatching { am.mode = AudioManager.MODE_IN_COMMUNICATION }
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
