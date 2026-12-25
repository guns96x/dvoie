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

    private var mapReady = false
    /** MapLibre Native (BSD-2-Clause), векторна мапа: вмикаємо перед першою MapView, а не на старті — раніше її бібліотека вантажилась щоразу, навіть заради одного сповіщення. */
    fun mapInit(ctx: Context) {
        if (mapReady) return; mapReady = true
        runCatching {
            org.maplibre.android.MapLibre.getInstance(ctx)
            // без докладного журналу запитів (у ньому — адреси плиток із ключем)
            org.maplibre.android.log.Logger.setVerbosity(org.maplibre.android.log.Logger.WARN)
        }
    }

    fun hasPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Чи ввімкнено геопозицію на самому телефоні (перемикач у шторці, а не дозвіл застосунку). Вимкнено — місця не дочекатись ніколи. */
    fun enabled(ctx: Context): Boolean = runCatching { androidx.core.location.LocationManagerCompat.isLocationEnabled(ctx.getSystemService(android.location.LocationManager::class.java)) }.getOrDefault(true)
    /** Скільки тому виміряно. Запасне «останнє відоме» місце може бути вчорашнім — надсилати його мовчки як «де я» не можна. */
    fun age(l: Location): Long = ((android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L).coerceAtLeast(0L)
    const val STALE = 3 * 60_000L

    /** Останнє відоме місце — без увімкнення GPS (може бути null або давнє). */
    @SuppressLint("MissingPermission")
    suspend fun last(ctx: Context): Location? = runCatching { LocationServices.getFusedLocationProviderClient(ctx).lastLocation.await() }.getOrNull()

    @SuppressLint("MissingPermission")
    suspend fun current(ctx: Context): Location? = runCatching {
        val c = LocationServices.getFusedLocationProviderClient(ctx)
        // у приміщенні GPS може не відповідати хвилину — чекаємо 15 с, далі останнє відоме місце
        val cts = com.google.android.gms.tasks.CancellationTokenSource()
        val fresh = try {
            kotlinx.coroutines.withTimeoutOrNull(15_000) { c.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await() }
        } finally { cts.cancel() }
        fresh ?: c.lastLocation.await()
    }.getOrNull()

    /** Відкрити маршрут у навігаторі (Google Maps / будь-який). */
    /** Застосунок мап чи навігатор, у якому можна відкрити точку; [route] — одразу з маршрутом. */
    class RouteApp(val pkg: String, val label: String, val icon: android.graphics.drawable.Drawable?, val intent: Intent, val route: Boolean)

    /** Порядок відомих навігаторів; решта — за назвою. */
    private val NAV_ORDER = listOf("com.google.android.apps.maps", "com.waze", "app.organicmaps", "net.osmand.plus", "net.osmand",
        "com.here.app.maps", "com.sygic.aura", "com.mapswithme.maps.pro")

    /**
     * Усі встановлені мапи й навігатори (ті, що відкривають `geo:`; видимість — `<queries>` у маніфесті).
     * Google Карти й Waze — одразу з маршрутом (їхні задокументовані посилання), інші — точкою, де є своя кнопка «Маршрут».
     */
    fun routeApps(ctx: Context, lat: Double, lng: Double): List<RouteApp> {
        val pm = ctx.packageManager
        val geo = Uri.parse("geo:$lat,$lng?q=$lat,$lng")
        val pkgs = LinkedHashSet<String>()
        runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, geo), PackageManager.MATCH_DEFAULT_ONLY) }
            .getOrDefault(emptyList()).forEach { pkgs += it.activityInfo.packageName }
        if (runCatching { pm.getApplicationInfo("com.waze", 0) }.isSuccess) pkgs += "com.waze"
        pkgs.remove(ctx.packageName)
        return pkgs.mapNotNull { p ->
            val ai = runCatching { pm.getApplicationInfo(p, 0) }.getOrNull() ?: return@mapNotNull null
            val (uri, route) = when (p) {
                "com.google.android.apps.maps" -> Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lng") to true
                "com.waze" -> Uri.parse("https://waze.com/ul?ll=$lat,$lng&navigate=yes") to true
                else -> geo to false
            }
            RouteApp(p, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(ai) }.getOrNull(),
                Intent(Intent.ACTION_VIEW, uri).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), route)
        }.sortedWith(compareBy({ NAV_ORDER.indexOf(it.pkg).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.label.lowercase() }))
    }

    /** Відкрити в застосунку; якщо не вийшло — системний вибір для `geo:`, далі — мапа в браузері. */
    fun open(ctx: Context, app: RouteApp?, lat: Double, lng: Double) {
        if (app != null && runCatching { ctx.startActivity(app.intent) }.isSuccess) return
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lng?q=$lat,$lng")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(geo) }.isSuccess) return
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webLink(lat, lng))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Посилання на точку, яке відкриється в мапах на будь-якому телефоні (Android, iPhone) чи в браузері. */
    fun webLink(lat: Double, lng: Double) = "https://www.google.com/maps/search/?api=1&query=${coords(lat, lng)}"

    fun coords(lat: Double, lng: Double) = String.format(java.util.Locale.ROOT, "%.6f,%.6f", lat, lng)

    fun meters(a: Pair<Double, Double>, b: Pair<Double, Double>): Float {
        val r = FloatArray(1); Location.distanceBetween(a.first, a.second, b.first, b.second, r); return r[0]
    }

    /** «Ви поруч» (до 50 м — це похибка GPS) / «350 м від вас» / «1,2 км від вас». */
    fun fromYou(me: Pair<Double, Double>, p: Pair<Double, Double>): String =
        if (meters(me, p) < 50) L("Ви поруч") else L("{0} від вас", distance(me, p))

    /** «350 м» / «1,2 км» / «24 км» — відстань між точками. */
    fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>): String {
        val m = meters(a, b)
        return when {
            m < 1000 -> L("{0} м", ((m / 10).toInt() * 10).coerceAtLeast(10))
            m < 10_000 -> L("{0} км", String.format(java.util.Locale.getDefault(), "%.1f", m / 1000))
            else -> L("{0} км", (m / 1000).toInt())
        }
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
        /** [until] — найпізніший кінець серед чатів (для сповіщення); самі чати — `Repo.myLive`. */
        fun start(ctx: Context, until: Long) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, LiveLocationService::class.java).putExtra("until", until))
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, LiveLocationService::class.java)) }
    }

    private var until = 0L
    private var cb: LocationCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        val stopPi = android.app.PendingIntent.getService(this, 31, Intent(this, LiveLocationService::class.java).setAction("stop"),
            android.app.PendingIntent.FLAG_IMMUTABLE)
        // «Зупинити» в сповіщенні — у всіх чатах
        if (intent.action == "stop") { Repo.myLive.value.keys.forEach { Repo.stopLive(it) }; stopSelf(); return START_NOT_STICKY }
        // будильник «час вийшов»: нерухомому телефону нові координати не приходять, і служба жила б до ранку
        if (intent.action == "tick") { expire(); return START_NOT_STICKY }
        until = intent.getLongExtra("until", 0L)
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
                val live = expire()
                live.forEach { (id, end) -> Repo.scope.launch { Repo.pushLive(id, l.latitude, l.longitude, l.accuracy, end) } }
            }
        }
        cb = c
        client.requestLocationUpdates(
            // кожне оновлення — запис у документ чату (і читання в обох): раз на 15–20 с і лише якщо зсув 15+ м
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 20_000).setMinUpdateIntervalMillis(15_000).setMinUpdateDistanceMeters(15f).build(),
            c, Looper.getMainLooper()
        )
        armEnd()
        return START_NOT_STICKY
    }

    /** Чати, де час вийшов, — закриваємо (позицію з документа чату прибрано); нікого не лишилось — служба не потрібна. Повертає чинні. */
    private fun expire(): List<Map.Entry<String, Long>> {
        val now = System.currentTimeMillis()
        val (live, over) = Repo.myLive.value.entries.partition { it.value > now }
        over.forEach { Repo.stopLive(it.key) }
        if (live.isEmpty()) stopSelf() else if (over.isNotEmpty()) armEnd()
        return live
    }

    private fun tick() = android.app.PendingIntent.getService(this, 32, Intent(this, LiveLocationService::class.java).setAction("tick"), android.app.PendingIntent.FLAG_IMMUTABLE)
    private fun armEnd() {
        val end = Repo.myLive.value.values.filter { it > System.currentTimeMillis() }.minOrNull() ?: until
        getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, end + 500, tick())
    }

    override fun onDestroy() {
        getSystemService(android.app.AlarmManager::class.java).cancel(tick())
        cb?.let { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(it) }
        cb = null
        super.onDestroy()
    }
}
