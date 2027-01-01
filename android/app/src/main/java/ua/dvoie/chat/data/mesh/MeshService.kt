package ua.dvoie.chat.data.mesh

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Net
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.safeScope

/**
 * Служба мережі Dvoie, поки мережу ввімкнено: тримає радіо ([MeshLink]) у фоні й раз на 30 с — шлюз (є інтернет →
 * віддати чужі конверти) і стан у сповіщенні («поруч», «несу»). Тип `connectedDevice`.
 */
class MeshService : Service() {
    companion object {
        private const val CH = "mesh_v1"
        private const val ID = 5252

        fun start(ctx: Context) {
            if (!MeshPerms.granted(ctx)) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MeshService::class.java)) }
                .onFailure {   // з фону Android 12+ не дає — запустимо, коли відкриють застосунок (це не помилка)
                    if (it.javaClass.simpleName != "ForegroundServiceStartNotAllowedException") Repo.logError("mesh-start", it)
                }
        }

        fun stop(ctx: Context) {
            MeshLink.stop()
            ctx.stopService(Intent(ctx, MeshService::class.java))
        }
    }

    private val scope = safeScope("meshsvc", Dispatchers.IO)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "off") { Mesh.setOn(this, false); stopSelf(); return START_NOT_STICKY }
        if (!Mesh.on.value) { stopSelf(); return START_NOT_STICKY }
        runCatching { ServiceCompat.startForeground(this, ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            .onFailure { Repo.logError("mesh-fgs", it); stopSelf(); return START_NOT_STICKY }
        runCatching { MeshLink.start(this) }.onFailure { Repo.logError("mesh-link", it) }
        if (!watching) {
            watching = true
            // Bluetooth увімкнули пізніше за мережу — радіо треба почати наново
            ContextCompat.registerReceiver(this, bt, android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            // інтернет з'явився — чуже одразу на сервер, а не через пів хвилини; зник — шукаємо сусідів
            scope.launch { Net.online.collect { if (it) { runCatching { Mesh.flush(fresh = true) }; runCatching { Mesh.shareAll() } }; MeshLink.kick() } }
        }
        if (loop?.isActive != true) loop = scope.launch {
            var tick = 0
            while (isActive) {
                // ключ для сервера — заздалегідь, поки є інтернет: без нього конверт не скласти
                if (Net.online.value) { if (Mesh.needsKey()) runCatching { Mesh.relayKey() }; runCatching { Mesh.flush() } }
                if (tick % 480 == 479) runCatching { Mesh.sweep() }   // раз на 4 години
                MeshLink.kick(duty = tick++ % 4 == 0)   // чужі — 30 с пошуку з кожних 2 хв
                // сповіщення оновлюємо, лише коли в ньому щось нове: раніше — кожні 30 с, увесь час
                val s = state(); if (s != said) { said = s; runCatching { getSystemService(NotificationManager::class.java).notify(ID, note()) } }
                delay(30_000)
            }
        }
        return START_STICKY
    }

    private var said = ""
    private fun state() = "${Mesh.waiting.intValue}|${Mesh.carrying.intValue}|${Mesh.near.intValue}"
    private var watching = false
    private val bt = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, 0) == android.bluetooth.BluetoothAdapter.STATE_ON) MeshLink.again() }
    }

    override fun onDestroy() {
        if (watching) { watching = false; runCatching { unregisterReceiver(bt) } }
        loop?.cancel(); scope.coroutineContext[Job]?.cancelChildren()
        MeshLink.stop()
        super.onDestroy()
    }

    private fun note(): android.app.Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, L("Мережа Dvoie"), NotificationManager.IMPORTANCE_MIN).apply {
            description = L("Доставка повідомлень без інтернету через пристрої поблизу")
            setShowBadge(false)
        })
        val open = PendingIntent.getActivity(this, 5252, Intent(this, ua.dvoie.chat.MainActivity::class.java)
            .putExtra("open", "mesh").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val off = PendingIntent.getService(this, 5253, Intent(this, MeshService::class.java).setAction("off"),
            PendingIntent.FLAG_IMMUTABLE)
        val w = Mesh.waiting.intValue; val c = Mesh.carrying.intValue
        val text = buildList {
            if (w > 0) add(L("очікують доставки: {0}", w))
            if (c > 0) add(L("передається для інших: {0}", c))
            if (Mesh.near.intValue > 0) add(L("пристроїв поблизу: {0}", Mesh.near.intValue))
        }.joinToString(" · ").ifEmpty { L("Передає повідомлення між пристроями без інтернету") }
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF2BB673.toInt())
            .setContentTitle(L("Мережа Dvoie (бета) увімкнена"))
            .setContentText(text)
            .setOngoing(true).setSilent(true).setShowWhen(false)
            .setContentIntent(open)
            .addAction(0, L("Вимкнути"), off)
            .build()
    }
}

/** Дозволи радіо для мережі (Android 12+ — Bluetooth, 13+ — пристрої Wi‑Fi поруч; до 12 — геопозиція). */
object MeshPerms {
    fun list(): Array<String> {
        val v = android.os.Build.VERSION.SDK_INT
        val l = mutableListOf<String>()
        if (v >= 31) l += listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_ADVERTISE,
            android.Manifest.permission.BLUETOOTH_CONNECT)
        if (v >= 33) l += android.Manifest.permission.NEARBY_WIFI_DEVICES
        // точну питаємо разом із приблизною: саму точну Android 12 мовчки пропускає
        if (v <= 32) l += listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        return l.toTypedArray()
    }

    /** До Android 13 Google шукає сусідів лише з точною геопозицією — кажемо саме про неї. */
    fun needsPlace(ctx: Context) = android.os.Build.VERSION.SDK_INT <= 32 &&
        ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED

    fun granted(ctx: Context) = list().filter { it != android.Manifest.permission.ACCESS_COARSE_LOCATION }.all {
        ContextCompat.checkSelfPermission(ctx, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
