package ua.dvoie.chat.geo

import ua.dvoie.chat.L

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.net.Uri
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Repo

/** Геолокація: разова позиція та «маячок» наживо (як у Telegram). Координати йдуть зашифрованими. */
object Geo {
    data class Live(val lat: Double, val lng: Double, val acc: Float, val ts: Long, val until: Long)

    fun init(ctx: Context) {
        // MapLibre Native (BSD-2-Clause): векторна мапа; ініціалізація — до першої MapView
        runCatching {
            org.maplibre.android.MapLibre.getInstance(ctx)
            // без докладного журналу запитів (у ньому — адреси плиток із ключем)
            org.maplibre.android.log.Logger.setVerbosity(org.maplibre.android.log.Logger.WARN)
        }
    }

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context): Location? = runCatching {
        val c = LocationServices.getFusedLocationProviderClient(ctx)
        c.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await() ?: c.lastLocation.await()
    }.getOrNull()

    /** Відкрити маршрут у навігаторі (Google Maps / будь-який). */
    fun route(ctx: Context, lat: Double, lng: Double) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }

    /**
     * Мапи — MapTiler Cloud (безкоштовний тариф, ключ MAPTILER_KEY у keys.properties): векторний стиль для MapLibre
     * і растрові плитки для мініатюр у бульбашках, світлі й темні під тему. Сервер OpenStreetMap забороняє інтенсивне
     * використання застосунками, тож OSM — лише запасний варіант без ключа (збірки розробника).
     * Умови MapTiler Free: на кожній мапі — підпис «© MapTiler © учасники OpenStreetMap» і логотип MapTiler з посиланням
     * (ліворуч унизу) — див. [GeoAttribution]; тариф Free — лише для некомерційного використання (docs/LEGAL.md).
     */
    private val key get() = ua.dvoie.chat.BuildConfig.MAPTILER_KEY
    val maptiler get() = key.isNotBlank()

    /** Стиль векторної мапи (URL або JSON для запасного растрового OSM). */
    fun style(dark: Boolean): org.maplibre.android.maps.Style.Builder =
        if (maptiler) org.maplibre.android.maps.Style.Builder()
            .fromUri("https://api.maptiler.com/maps/${if (dark) "streets-v2-dark" else "streets-v2"}/style.json?key=$key")
        else org.maplibre.android.maps.Style.Builder().fromJson(
            """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"maxzoom":19,"attribution":"© OpenStreetMap contributors"}},"layers":[{"id":"osm","type":"raster","source":"osm"}]}"""
        )

    /** Растрова плитка 256 px для мініатюри мапи. */
    fun tile(z: Int, x: Int, y: Int, dark: Boolean): String =
        if (maptiler) "https://api.maptiler.com/maps/${if (dark) "streets-v2-dark" else "streets-v2"}/256/$z/$x/$y.png?key=$key"
        else "https://tile.openstreetmap.org/$z/$x/$y.png"
}

/** Фоновий сервіс «маячка»: поки активний, раз на ~10 с надсилає зашифровану позицію співрозмовнику. */
class LiveLocationService : Service() {
    companion object {
        fun start(ctx: Context, chatId: String, until: Long) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, LiveLocationService::class.java)
                .putExtra("chatId", chatId).putExtra("until", until))
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, LiveLocationService::class.java)) }
    }

    private var chatId: String? = null
    private var until = 0L
    private var cb: LocationCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("chatId") ?: run { stopSelf(); return START_NOT_STICKY }
        chatId = id
        until = intent.getLongExtra("until", 0L)
        val stopPi = android.app.PendingIntent.getService(this, 31, Intent(this, LiveLocationService::class.java).setAction("stop"),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        if (intent.action == "stop") { finishSharing(); return START_NOT_STICKY }
        val n = NotificationCompat.Builder(this, ua.dvoie.chat.call.CallService.CH_ONGOING)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(L("Ви ділитеся геопозицією наживо"))
            .setContentText(L("До ") + ua.dvoie.chat.ui.timeOf(until))
            .setOngoing(true)
            .addAction(0, L("Зупинити"), stopPi)
            .build()
        runCatching { ServiceCompat.startForeground(this, 5151, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) }
            .onFailure { Repo.logError("live-fgs", it); stopSelf(); return START_NOT_STICKY }
        val client = LocationServices.getFusedLocationProviderClient(this)
        cb?.let { client.removeLocationUpdates(it) }
        val c = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) {
                val l = r.lastLocation ?: return
                if (System.currentTimeMillis() > until) { finishSharing(); return }
                Repo.scope.launch { Repo.pushLive(id, l.latitude, l.longitude, l.accuracy, until) }
            }
        }
        cb = c
        client.requestLocationUpdates(
            // кожне оновлення — запис у документ чату (і читання в обох): раз на 15–20 с і лише якщо зсув 15+ м
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 20_000).setMinUpdateIntervalMillis(15_000).setMinUpdateDistanceMeters(15f).build(),
            c, Looper.getMainLooper()
        )
        return START_NOT_STICKY
    }

    private fun finishSharing() {
        chatId?.let { id -> Repo.scope.launch { Repo.stopLive(id) } }
        stopSelf()
    }

    override fun onDestroy() {
        cb?.let { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(it) }
        cb = null
        super.onDestroy()
    }
}
