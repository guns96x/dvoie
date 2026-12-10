package ua.dvoie.chat.music

import ua.dvoie.chat.L

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.R
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Repo
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * «Зараз грає»: що слухає партнер (YouTube Music, Spotify, будь-який плеєр) і в яку гру грає.
 * Лише за згодою: кожен сам вмикає «Ділитися музикою» / «Ділитися іграми». Усе шифрується ключем
 * партнера — сервер бачить тільки шифротекст. Пауза/вихід із гри — запис прибирається.
 */
object Music {
    /** Трек або гра. Для гри: title = назва гри, artist = "". */
    data class Track(
        val title: String, val artist: String, val pkg: String, val appName: String,
        val art: String?, val ts: Long, val mediaId: String? = null,
    ) {
        fun json(): JSONObject = JSONObject().put("t", title).put("a", artist).put("p", pkg).put("n", appName)
            .put("ts", ts).apply { art?.let { put("art", it) }; mediaId?.let { put("id", it) } }

        val artBitmap: Bitmap? by lazy {
            art?.let { runCatching { Crypto.b64d(it).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) } }.getOrNull() }
        }

        companion object {
            fun from(j: JSONObject) = Track(j.optString("t"), j.optString("a"), j.optString("p"), j.optString("n"),
                j.optString("art").ifEmpty { null }, j.optLong("ts"), j.optString("id").ifEmpty { null })
        }
    }

    /** Чи ділюся я своєю музикою / іграми. */
    val sharing = mutableStateOf(false)
    val sharingGames = mutableStateOf(false)
    /** Що грає / в що грає партнер (по чатах). */
    val peerTrack = mutableStateMapOf<String, Track>()
    val peerGame = mutableStateMapOf<String, Track>()
    /** Чи партнер увімкнув «Ділитися музикою». */
    val peerSharing = mutableStateMapOf<String, Boolean>()
    /** Партнер попросив мене ділитися (чати з непрочитаним запитом). */
    val requests = mutableStateMapOf<String, Boolean>()

    private const val CH = "music"
    private lateinit var app: Context
    private fun prefs() = app.getSharedPreferences("music", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        app = ctx.applicationContext
        sharing.value = prefs().getBoolean("share", false)
        sharingGames.value = prefs().getBoolean("games", false)
        openIn.value = prefs().getString("openIn", "auto") ?: "auto"
        prefs().all.keys.filter { it.startsWith("req_") }.forEach { requests[it.removePrefix("req_")] = true }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, L("Зараз грає"), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun component(ctx: Context) = ComponentName(ctx, NowPlayingService::class.java)

    fun hasAccess(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun hasUsageAccess(ctx: Context): Boolean {
        if (ua.dvoie.chat.BuildConfig.PLAY) return false   // у Play «Ділитися іграми» вимкнено (без доступу до використання)
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        if (mode == AppOpsManager.MODE_ALLOWED) return true
        if (mode == AppOpsManager.MODE_DEFAULT &&
            ctx.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true
        // Остання перевірка — чи система реально віддає статистику (деякі прошивки «брешуть» у AppOps).
        return runCatching {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now).isNotEmpty()
        }.getOrDefault(false)
    }

    /** Відкрити системний перемикач доступу до сповіщень саме для Dvoie. */
    fun openAccess(ctx: Context) {
        val i = if (Build.VERSION.SDK_INT >= 30)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(ctx).flattenToString())
        else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    fun openUsageAccess(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    /** Сторінка застосунку — там на Android 13+ «⋮ → Дозволити обмежені налаштування». */
    fun openAppInfo(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun setSharing(on: Boolean) {
        sharing.value = on
        prefs().edit().putBoolean("share", on).apply()
        if (!on) last = null
        Repo.scope.launch {
            Repo.dao.chats().forEach { c ->
                runCatching { Repo.setActivityFlag(c.chatId, "npOn", on) }
                if (on) dismissRequest(c.chatId)
                else runCatching { Repo.pushActivity(c.chatId, "np", null) }
            }
            if (on) NowPlayingService.instance?.evaluate()
        }
    }

    fun setSharingGames(on: Boolean) {
        sharingGames.value = on
        prefs().edit().putBoolean("games", on).apply()
        if (!on) lastGame = null
        Repo.scope.launch {
            Repo.dao.chats().forEach { c ->
                runCatching { Repo.setActivityFlag(c.chatId, "gmOn", on) }
                if (!on) runCatching { Repo.pushActivity(c.chatId, "gm", null) }
            }
        }
        NowPlayingService.instance?.startGameWatch()
    }

    fun requestFromPeer(chatId: String) = Repo.scope.launch { Repo.requestMusic(chatId) }

    /** Прийшов запит від партнера. */
    fun onRequest(ctx: Context, chatId: String, peerName: String) {
        if (sharing.value) return
        requests[chatId] = true
        prefs().edit().putBoolean("req_$chatId", true).apply()
        val open = PendingIntent.getActivity(ctx, 78, Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", chatId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(L("🎵 {0} хоче бачити, що ви слухаєте", peerName))
            .setContentText(L("Відкрийте чат, щоб дозволити або відмовити"))
            .setContentIntent(open).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(ctx).notify(("np$chatId").hashCode(), n) } catch (_: SecurityException) {}
    }

    fun dismissRequest(chatId: String) {
        requests.remove(chatId)
        prefs().edit().remove("req_$chatId").apply()
    }

    // ---------- Публікація мого треку / гри (із сервісу) ----------
    @Volatile private var last: String? = null
    @Volatile private var lastGame: String? = null
    private var clearJob: Job? = null

    internal fun publish(t: Track?) {
        if (!sharing.value) return
        val key = t?.let { it.title + "|" + it.artist + "|" + it.pkg }
        if (t == null) {
            if (last == null) return
            // Невелика затримка: пауза на кілька секунд чи перемикання треку не «блимає» в партнера.
            clearJob?.cancel()
            clearJob = Repo.scope.launch {
                delay(20_000)
                last = null
                Repo.dao.chats().forEach { c -> runCatching { Repo.pushActivity(c.chatId, "np", null) } }
            }
            return
        }
        clearJob?.cancel()
        if (key == last) return
        last = key
        Repo.scope.launch { Repo.dao.chats().forEach { c -> runCatching { Repo.pushActivity(c.chatId, "np", t.json()) } } }
    }

    internal fun publishGame(g: Track?) {
        if (!sharingGames.value) return
        val key = g?.pkg
        if (key == lastGame) return
        lastGame = key
        Repo.scope.launch { Repo.dao.chats().forEach { c -> runCatching { Repo.pushActivity(c.chatId, "gm", g?.json()) } } }
    }

    /**
     * Назви з YouTube «брудні»: «Артист - Пісня (Official Video)», канал «АртистVEVO» / «Артист - Topic».
     * Повертає чисті (назва, виконавець) — для смужки, пошуку уривка й відкриття треку.
     */
    fun normalize(title: String, artist: String): Pair<String, String> {
        var a = artist.replace(Regex("(?i)\\s*-\\s*topic$"), "").replace(Regex("(?i)vevo$"), "")
            .replace(Regex("(?i)\\s*(official|офіційний|official channel)$"), "").trim()
        var t = title
            .replace(Regex("(?i)\\s*[(\\[][^)\\]]*(official|video|audio|lyric|clip|кліп|клип|прем'єра|премьера|visuali[sz]er|\\bhd\\b|4k|\\bmv\\b|remaster)[^)\\]]*[)\\]]"), "")
            .replace(Regex("\\s*[|｜].*$"), "")
            .replace(Regex("(?i)\\s*#\\w+"), "")
            .trim()
        val parts = t.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) { a = parts[0].trim(); t = parts[1].trim() }
        t = t.trim('"', '«', '»', ' ')
        return (t.ifBlank { title }) to a
    }

    // ---------- Слухати ----------

    // ---------- Де відкривати пісні ----------
    /** Варіанти налаштування «Відкривати пісні в». */
    val openOptions = listOf(
        "auto" to L("Автоматично"), "ytmusic" to "YouTube Music", "youtube" to "YouTube",
        "spotify" to "Spotify", "apple" to "Apple Music", "ask" to L("Вибирати щоразу"),
    )
    val openIn = mutableStateOf("auto")
    fun setOpenIn(v: String) { openIn.value = v; prefs().edit().putString("openIn", v).apply() }

    private const val PKG_YTM = "com.google.android.apps.youtube.music"
    private const val PKG_YT = "com.google.android.youtube"
    private const val PKG_SPOT = "com.spotify.music"
    private const val PKG_APPLE = "com.apple.android.music"

    private fun open(ctx: Context, uri: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Посилання на пісню в Apple Music через відкритий каталог iTunes (точна пісня). */
    private suspend fun appleUrl(t: Track): String? = withContext(Dispatchers.IO) {
        runCatching {
            val q = Uri.encode("${t.artist} ${t.title}".trim())
            val c = URL("https://itunes.apple.com/search?term=$q&entity=song&limit=1").openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("results")?.optJSONObject(0)
                ?.optString("trackViewUrl")?.ifEmpty { null }
        }.getOrNull()
    }

    /**
     * «Слухати повністю»: та сама пісня там, де зручно.
     * Точний трек — якщо плеєр співрозмовника назвав його id (YouTube, YouTube Music, Spotify);
     * Apple Music — точна пісня через iTunes; інакше — пошук цієї пісні у вибраному сервісі;
     * «Вибирати щоразу» — сторінка song.link з кнопками всіх сервісів.
     */
    fun listen(ctx: Context, t: Track) {
        val q = Uri.encode("${t.artist} ${t.title}".trim())
        val id = t.mediaId.orEmpty()
        val videoId = id.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }
        val spotifyId = id.takeIf { it.startsWith("spotify:") }
        val src = when {
            t.pkg == PKG_YTM -> "ytmusic"; t.pkg == PKG_YT -> "youtube"
            t.pkg.contains("spotify") -> "spotify"; t.pkg.contains("apple") -> "apple"; else -> null
        }
        fun has(pkg: String) = installed(ctx, pkg)
        val target = when (val pref = openIn.value) {
            "auto" -> when {
                src == "ytmusic" && has(PKG_YTM) -> "ytmusic"; src == "youtube" && has(PKG_YT) -> "youtube"
                src == "spotify" && has(PKG_SPOT) -> "spotify"; src == "apple" && has(PKG_APPLE) -> "apple"
                has(PKG_YTM) -> "ytmusic"; has(PKG_SPOT) -> "spotify"; has(PKG_YT) -> "youtube"
                else -> "ytmusic"
            }
            else -> pref
        }
        // Точний трек — якщо джерело збігається з цільовим сервісом і плеєр дав id
        when {
            target == "ytmusic" && videoId != null && src in setOf("ytmusic", "youtube") -> return open(ctx, "https://music.youtube.com/watch?v=$videoId")
            target == "youtube" && videoId != null && src in setOf("ytmusic", "youtube") -> return open(ctx, "https://www.youtube.com/watch?v=$videoId")
            target == "spotify" && spotifyId != null -> return open(ctx, spotifyId)
        }
        when (target) {
            "apple", "ask" -> Repo.scope.launch {
                val apple = appleUrl(t)
                withContext(Dispatchers.Main) {
                    when {
                        apple != null && target == "apple" -> open(ctx, apple)
                        apple != null -> open(ctx, "https://song.link/$apple")
                        target == "apple" -> open(ctx, "https://music.apple.com/search?term=$q")
                        else -> open(ctx, "https://music.youtube.com/search?q=$q")
                    }
                }
            }
            "youtube" -> open(ctx, "https://www.youtube.com/results?search_query=$q")
            "spotify" -> open(ctx, if (has(PKG_SPOT)) "spotify:search:$q" else "https://open.spotify.com/search/$q")
            else -> open(ctx, "https://music.youtube.com/search?q=$q")
        }
    }

    /** Гра: сторінка в Play Маркеті (встановити й пограти разом). */
    fun openGame(ctx: Context, g: Track) {
        val launch = ctx.packageManager.getLaunchIntentForPackage(g.pkg)
        val i = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${g.pkg}"))
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${g.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    private fun installed(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    // ---------- Уривок (30 с) прямо в Dvoie ----------
    val previewPlaying = mutableStateOf<String?>(null) // ключ треку, що зараз грає
    val previewLoading = mutableStateOf(false)
    private var player: MediaPlayer? = null

    fun key(t: Track) = t.title + "|" + t.artist

    /** Знаходимо 30-секундний уривок у відкритому каталозі iTunes і граємо його. */
    suspend fun togglePreview(t: Track): Boolean {
        if (previewPlaying.value == key(t)) { stopPreview(); return true }
        stopPreview()
        // номер запиту: подвійний тап чи «стоп» під час пошуку уривка — застарілий запит не створює другого плеєра
        val gen = previewGen
        previewLoading.value = true
        val url = withContext(Dispatchers.IO) {
            runCatching {
                val q = Uri.encode("${t.artist} ${t.title}".trim())
                val c = URL("https://itunes.apple.com/search?term=$q&entity=song&limit=1").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                j.optJSONArray("results")?.optJSONObject(0)?.optString("previewUrl")?.ifEmpty { null }
            }.getOrNull()
        }
        if (gen != previewGen) return true
        if (url == null) { previewLoading.value = false; return false }
        ua.dvoie.chat.media.AudioPlayer.stop()
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setDataSource(url)
            setOnPreparedListener { previewLoading.value = false; previewPlaying.value = key(t); it.start() }
            setOnCompletionListener { stopPreview() }
            setOnErrorListener { _, _, _ -> stopPreview(); true }
            prepareAsync()
        }
        return true
    }

    @Volatile private var previewGen = 0

    fun stopPreview() {
        previewGen++
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        previewPlaying.value = null
        previewLoading.value = false
    }
}

/**
 * Системний «слухач сповіщень» — єдиний спосіб у Android бачити плеєри інших застосунків.
 * Самі сповіщення ми не читаємо й нікуди не передаємо: лише назву треку з медіасесії, коли ввімкнено «Ділитися музикою».
 * Він же (якщо дозволено «Доступ до використання») раз на пів хвилини дивиться, чи відкрита гра.
 */
class NowPlayingService : NotificationListenerService() {
    companion object {
        @Volatile var instance: NowPlayingService? = null

        /** Ділимося лише музикою: відомі музичні застосунки + будь-який, що сам назвався аудіозастосунком (категорія Audio).
         *  Браузери, YouTube, месенджери й відеоплеєри сюди не потрапляють — що людина там дивиться, співрозмовнику не показуємо. */
        val MUSIC_APPS = setOf(
            "com.google.android.apps.youtube.music", "app.revanced.android.apps.youtube.music",
            "com.spotify.music", "com.spotify.lite", "com.apple.android.music", "deezer.android.app", "com.soundcloud.android",
            "com.amazon.mp3", "com.aspiro.tidal", "com.qobuz.music", "com.pandora.android", "com.audiomack",
            "com.sec.android.app.music", "com.miui.player", "com.maxmpz.audioplayer", "com.aimp.player", "in.krosbits.musicolet",
            "code.name.monkey.retromusic", "com.kabouzeid.gramophone", "it.vfsfitvnm.vimusic", "com.metrolist.music", "com.zionhuang.music"
        )
        private val MUSIC_HINTS = listOf("music", "audio", "radio", "podcast")
    }

    private var msm: MediaSessionManager? = null
    private val controllers = mutableMapOf<MediaSession.Token, MediaController>()
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = evaluate()
        override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
        override fun onSessionDestroyed() = refresh()
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { refresh(it) }
    private var scope: CoroutineScope? = null
    private var gameJob: Job? = null

    override fun onListenerConnected() {
        instance = this
        scope = ua.dvoie.chat.data.safeScope("music", Dispatchers.Default)
        runCatching {
            msm = getSystemService(MediaSessionManager::class.java)
            msm?.addOnActiveSessionsChangedListener(sessionsListener, Music.component(this))
            refresh()
        }
        startGameWatch()
    }

    override fun onListenerDisconnected() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controllers.values.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers.clear()
        scope?.cancel(); scope = null
        instance = null
    }

    private fun refresh(list: List<MediaController>? = null) {
        val now = list ?: runCatching { msm?.getActiveSessions(Music.component(this)) }.getOrNull() ?: emptyList()
        controllers.values.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers.clear()
        now.filter { it.packageName != packageName && isMusicApp(it.packageName) }.forEach { c ->
            controllers[c.sessionToken] = c
            runCatching { c.registerCallback(callback) }
        }
        evaluate()
    }

    fun evaluate() {
        if (!Music.sharing.value) return
        val playing = controllers.values.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING && it.metadata != null }
        val md = playing?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (playing == null || md == null || title.isNullOrBlank()) { Music.publish(null); return }
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val (cleanTitle, cleanArtist) = Music.normalize(title, artist)
        Music.publish(Music.Track(cleanTitle, cleanArtist, playing.packageName, label(playing.packageName), bmp?.let(::thumb),
            System.currentTimeMillis(), md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)))
    }

    // ---------- Ігри ----------

    fun startGameWatch() {
        gameJob?.cancel()
        val sc = scope ?: return
        if (!Music.sharingGames.value) return
        gameJob = sc.launch {
            var fg: String? = null
            var since = System.currentTimeMillis() - 10 * 60_000L
            while (isActive && Music.sharingGames.value) {
                if (Music.hasUsageAccess(this@NowPlayingService)) {
                    val usm = getSystemService(UsageStatsManager::class.java)
                    val now = System.currentTimeMillis()
                    val ev = usm.queryEvents(since, now)
                    val e = UsageEvents.Event()
                    while (ev.hasNextEvent()) {
                        ev.getNextEvent(e)
                        when (e.eventType) {
                            UsageEvents.Event.ACTIVITY_RESUMED -> fg = e.packageName
                            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> if (fg == e.packageName) fg = null
                            UsageEvents.Event.SCREEN_NON_INTERACTIVE -> fg = null
                        }
                    }
                    since = now
                    val g = fg?.takeIf { isGame(it) }
                    Music.publishGame(g?.let {
                        val icon = runCatching { packageManager.getApplicationIcon(it) }.getOrNull()
                        Music.Track(label(it), "", it, label(it), icon?.let { d ->
                            val b = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
                            val cv = Canvas(b); cv.drawColor(android.graphics.Color.WHITE); d.setBounds(0, 0, 160, 160); d.draw(cv); thumb(b)
                        }, now)
                    })
                }
                delay(30_000)
            }
        }
    }

    private val gameHints = listOf(
        "game", "supercell", "king.", "mihoyo", "hoyoverse", "roblox", "tencent.ig", "pubg", "activision", "ea.gp", "ea.game",
        "gameloft", "rovio", "playrix", "moonactive", "zynga", "mojang", "innersloth", "garena", "netease", "miniclip", "voodoo",
        "kiloo", "outfit7", "playtika", "scopely", "nianticlabs", "ubisoft", "square_enix", "nintendo", "epicgames", "riotgames",
    )

    private fun isMusicApp(pkg: String): Boolean {
        if (pkg in MUSIC_APPS) return true
        val ai = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        if (ai?.category == ApplicationInfo.CATEGORY_AUDIO) return true
        return MUSIC_HINTS.any { pkg.contains(it, ignoreCase = true) }
    }

    private fun isGame(pkg: String): Boolean {
        if (pkg == packageName) return false
        val ai = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return false
        @Suppress("DEPRECATION")
        if (ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0) return true
        return gameHints.any { pkg.contains(it, ignoreCase = true) }
    }

    private fun label(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Маленька обкладинка (~5 КБ), щоб не роздувати документ. */
    private fun thumb(b: Bitmap): String? = runCatching {
        val side = 160
        val s = minOf(b.width, b.height)
        val crop = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s)
        val small = Bitmap.createScaledBitmap(crop, side, side, true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 72, out)
        Crypto.b64e(out.toByteArray())
    }.getOrNull()
}
