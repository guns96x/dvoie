package ua.dvoie.chat.geo

import ua.dvoie.chat.L

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.GradientDrawable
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
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Repo

/** Геолокація: разова позиція та «маячок» наживо (як у Telegram). Координати йдуть зашифрованими. */
object Geo {
    data class Live(val lat: Double, val lng: Double, val acc: Float, val ts: Long, val until: Long)

    fun init(ctx: Context) {
        Configuration.getInstance().apply {
            // сервер плиток OSM вимагає чесний ідентифікатор застосунку (політика використання tile.openstreetmap.org)
            userAgentValue = ctx.packageName + "/" + ua.dvoie.chat.BuildConfig.VERSION_NAME
            osmdroidBasePath = ctx.cacheDir.resolve("osm")
            osmdroidTileCache = ctx.cacheDir.resolve("osm/tiles")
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
     * Плитки карти. Сервер OpenStreetMap забороняє інтенсивне використання застосунками, тож для Play — MapTiler
     * (безкоштовний тариф): ключ MAPTILER_KEY у keys.properties. Без ключа — як раніше, OSM.
     */
    private val tiles by lazy {
        val k = ua.dvoie.chat.BuildConfig.MAPTILER_KEY
        if (k.isBlank()) TileSourceFactory.MAPNIK
        else object : org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase(
            "MapTiler", 0, 20, 256, ".png", arrayOf("https://api.maptiler.com/maps/streets-v2/256/"),
            L("© MapTiler © учасники OpenStreetMap")
        ) {
            override fun getTileURLString(index: Long): String {
                val z = org.osmdroid.util.MapTileIndex.getZoom(index)
                val x = org.osmdroid.util.MapTileIndex.getX(index)
                val y = org.osmdroid.util.MapTileIndex.getY(index)
                return "${baseUrl}$z/$x/$y.png?key=$k"
            }
        }
    }

    /** MapView з маркерами. */
    fun mapView(ctx: Context, interactive: Boolean): MapView = MapView(ctx).apply {
        setTileSource(tiles)
        setMultiTouchControls(interactive)
        zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
        isClickable = interactive
        if (!interactive) setOnTouchListener { _, _ -> true }
        controller.setZoom(16.0)
        // обов'язковий підпис даних карт (ліцензія ODbL OpenStreetMap)
        overlays.add(org.osmdroid.views.overlay.CopyrightOverlay(ctx).apply { setTextSize(9) })
    }

    fun dot(color: Int, ringColor: Int, sizePx: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke((sizePx / 6f).toInt().coerceAtLeast(3), ringColor)
        setSize(sizePx, sizePx)
    }

    /** Поставити/оновити маркер на мапі. */
    fun mark(map: MapView, key: String, lat: Double, lng: Double, color: Int, title: String?): Marker {
        val existing = map.overlays.filterIsInstance<Marker>().firstOrNull { it.id == key }
        val m = existing ?: Marker(map).also {
            it.id = key
            it.icon = dot(color, 0xFFFFFFFF.toInt(), (22 * map.resources.displayMetrics.density).toInt())
            it.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            it.title = title
            map.overlays.add(it)
        }
        m.position = GeoPoint(lat, lng)
        map.invalidate()
        return m
    }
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
