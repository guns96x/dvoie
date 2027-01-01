package ua.dvoie.chat.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.push.Notifier
import ua.dvoie.chat.ui.AppLock
import ua.dvoie.chat.ui.Prefs
import java.io.File

/**
 * Дивитися й слухати просто в шторці, не виходячи з гри (власник, 21.12): «Дивитися» / «Слухати» в сповіщенні відкриває системну картку програвача —
 * ту саму, що в музики: смужка з перемотуванням, пауза, вибір навушників. Обкладинка — живі кадри кружечка або аватар із хвилею голосового.
 * Кнопки: ❤ (реакція), попереднє й наступне з непрослуханих, закрити. Дотик по картці — у чат, на це повідомлення.
 * Служба — shortService: окремого дозволу й декларації в Play не потребує, але Android дає їй до трьох хвилин ([onTimeout]).
 */
class NotifPlayer : Service() {
    companion object {
        private const val CH = "clip_v1"
        private const val NOTIF = 4251
        private const val LIKE = "like"; private const val CLOSE = "close"
        /** Як часто оновлювати обкладинку кружечка: шторка плавно переходить між кадрами; частіше — блимало б. */
        private const val COVER = 1_500L
        /** Дограло — картка ще трохи лишається: можна повторити або поставити ❤. */
        private const val REST = 12_000L

        /** Кнопка в сповіщенні. З кодом на застосунок — через сам застосунок: там спитають код, і чат увімкне потрібне ([PlaySoon]). */
        fun action(ctx: Context, code: Int, chatId: String, clips: List<Msg>): PendingIntent {
            val f = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            if (AppLock.enabled.value || Prefs.notifLevel() > 0)
                return PendingIntent.getActivity(ctx, code, ua.dvoie.chat.ui.Wishes.own(ctx, open(ctx, chatId, clips.first().id)).putExtra("ask", true), f)
            return service(ctx, code, chatId, clips, false)
        }
        /** «Слухати» в нагадуванні про непрослухані: підряд, хоч би з різних чатів. */
        fun reminder(ctx: Context, code: Int, clips: List<Msg>) = service(ctx, code, clips.first().chatId, clips, true)
        private fun service(ctx: Context, code: Int, chatId: String, clips: List<Msg>, reminder: Boolean): PendingIntent =
            PendingIntent.getForegroundService(ctx, code, Intent(ctx, NotifPlayer::class.java).putExtra("chatId", chatId).putExtra("ids", clips.map { it.id }.toTypedArray()).putExtra("reminder", reminder),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun open(ctx: Context, chatId: String, id: String?) = Intent(ctx, MainActivity::class.java).putExtra("chatId", chatId).putExtra("play", id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private val scope = CoroutineScope(ua.dvoie.chat.data.safeScope("notif-player", Dispatchers.Main).coroutineContext)
    private var job: Job? = null
    private lateinit var session: MediaSession
    private var chatId = ""; private var ids = emptyList<String>()
    private var at = 0
    /** Куди перейти, коли поточне скінчиться чи людина натиснула «далі» / «назад»: номер у [ids], −1 — просто далі. */
    private var jump = -1
    private var msg: Msg? = null
    private var mineLast: Msg? = null
    private var title = ""; private var kind = ""; private var dur = 0L
    private var cover: Bitmap? = null
    private var loading = true
    /** Усе дограло: смужка — в кінці, «грати» — спочатку. */
    private var ended = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "dvoie-clip").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { msg?.let { m -> if (playingId(m) != m.id) go(at) else if (!playing(m)) toggle(m) } }
                override fun onPause() { msg?.let { m -> if (playing(m)) toggle(m) } }
                override fun onSeekTo(pos: Long) { msg?.let { m -> seek(m, pos) } }
                override fun onSkipToNext() { if (at + 1 < ids.size) go(at + 1) }
                override fun onSkipToPrevious() { val m = msg ?: return; if (at > 0 && pos(m) < 3_000) go(at - 1) else if (playingId(m) == m.id) seek(m, 0) else go(at) }
                override fun onStop() { job?.cancel() ?: stopSelf() }
                override fun onCustomAction(a: String, e: Bundle?) { when (a) { CLOSE -> onStop(); LIKE -> like() } }
            })
            isActive = true
        }
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val was = job
        chatId = i?.getStringExtra("chatId") ?: ""; ids = i?.getStringArrayExtra("ids")?.toList().orEmpty(); at = 0; jump = -1; ended = false
        msg = null; cover = null; loading = true; title = ""; kind = L("Завантаження…")
        publish()
        runCatching { ServiceCompat.startForeground(this, NOTIF, card(), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0) }
            .onFailure { Repo.logError("notif-player", it); stopSelf(); return START_NOT_STICKY }
        if (i?.getBooleanExtra("reminder", false) == true) ua.dvoie.chat.ui.Unheard.cancel(this)
        val my = ++turn
        job = scope.launch { was?.cancel(); was?.join(); run(my) }
        return START_NOT_STICKY
    }

    /** Натиснули «Дивитися» в іншому чаті, поки грає цей: старе завершується, а служба й картка лишаються новому. */
    private var turn = 0

    private suspend fun run(my: Int) {
        // чергу веду сам: «наступне» відкритого раніше чату тут не до речі
        val an = AudioPlayer.next; val rn = RoundPlayer.next
        AudioPlayer.next = null; RoundPlayer.next = null
        var inChat = false
        try {
            if (ua.dvoie.chat.call.CallManager.busy || ua.dvoie.chat.call.Radio.chat != null) { Toast.makeText(this, L("Зараз триває розмова"), Toast.LENGTH_SHORT).show(); return }
            if (Repo.inDecoy) return
            while (at < ids.size) {
                val end = one(ids[at])
                if (end == End.IN_CHAT) { inChat = true; return }
                if (end == End.STOPPED) return
                if (jump >= 0) { at = jump; jump = -1; continue }
                if (at + 1 < ids.size) { at++; continue }
                // додивились усе, що було непрочитане, — чат прочитано й сповіщення прибираємо; є ще текст — лишаємо
                ids.mapNotNull { Repo.dao.msg(it)?.chatId }.distinct().forEach { c ->
                    // unseen() віддає лише сім останніх: старіший непрочитаний текст за ними не видно, а він ставав «прочитаним»
                    if (Repo.dao.unseenExcept(c, ids) == 0) Repo.markRead(c, upTo = ids.mapNotNull { Repo.dao.msg(it) }.filter { it.chatId == c }.maxOf { it.ts }) }
                ended = true; refresh()
                withTimeoutOrNull(REST) { while (jump < 0) delay(100) } ?: return
                at = jump; jump = -1; ended = false
            }
        } finally {
            if (AudioPlayer.next == null) AudioPlayer.next = an
            if (RoundPlayer.next == null) RoundPlayer.next = rn
            // чат відкрили — грає далі вже в ньому, картку просто прибираємо
            if (!inChat) (if (my == turn) msg else mineLast)?.let { halt(it) }
            if (my == turn) { job = null; stopSelf() }
        }
    }

    private enum class End { DONE, STOPPED, IN_CHAT }

    private suspend fun one(id: String): End {
        var m = Repo.dao.msg(id) ?: return End.DONE
        if (m.deleted || m.once) return End.DONE
        val c = Repo.dao.chat(m.chatId) ?: return End.STOPPED
        chatId = m.chatId
        msg = m; mineLast = m; loading = !PlaySoon.ready(m); dur = m.durationMs
        title = ListenQueue.title(m, c)
        kind = if (m.type == "voice") L("Голосове") else L("Відеоповідомлення")
        cover = withContext(Dispatchers.Default) { voiceCover(Notifier.avatar(this@NotifPlayer, c), m.waveform) }
        refresh()
        if (loading) {
            Repo.dao.setDl(id, 1)   // давня невдача (dl = 3) не має виглядати як нова, ще до самої спроби
            Repo.downloadNow(id)
            m = withTimeoutOrNull(60_000) { Repo.dao.msgFlow(id).first { it == null || PlaySoon.ready(it) || it.dl == 3 } }?.takeIf { PlaySoon.ready(it) }
                ?: run { Toast.makeText(this, L("Не вдалося завантажити"), Toast.LENGTH_SHORT).show(); return End.STOPPED }
            msg = m; loading = false
        }
        val path = m.localPath!!
        val video = m.type == "round"
        val shots = if (video) runCatching { MediaMetadataRetriever().apply { setDataSource(path) } }.getOrNull() else null
        var shot: Deferred<Bitmap?>? = null
        try {
            shots?.let { s -> withContext(Dispatchers.IO) { frame(s, 0) }?.let { cover = it } }
            if (m.type == "voice") { AudioPlayer.stop(); AudioPlayer.toggle(m.id, path, title, m.chatId) } else RoundPlayer.play(m.id, path, m.chatId, title)
            Repo.markPlayed(m.id)
            withTimeoutOrNull(3_000) { while (playingId(m) != m.id) delay(20) } ?: return End.DONE
            refresh()
            var on = true; var last = SystemClock.elapsedRealtime()
            while (playingId(m) == m.id) {
                if (jump >= 0) { halt(m); return End.DONE }
                if (Repo.foreground && Repo.activeChat == chatId) return End.IN_CHAT
                if (dur <= 0) { dur = if (video) RoundPlayer.state.value.durMs else AudioPlayer.state.value.durMs; if (dur > 0) refresh() }
                if (playing(m) != on) { on = !on; refresh() }
                // жива обкладинка: кадр трохи наперед, щоб збігався з голосом
                if (shots != null && on) {
                    if (shot == null && SystemClock.elapsedRealtime() - last > COVER) { last = SystemClock.elapsedRealtime(); val t = pos(m) + 150; shot = scope.async(Dispatchers.IO) { frame(shots, t) } }
                    if (shot?.isCompleted == true) { shot.await()?.let { cover = it; refresh() }; shot = null }
                }
                delay(50)
            }
        } finally { withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { runCatching { shot?.await() }; runCatching { shots?.release() } } }
        // у застосунку ввімкнули щось інше — черга шторки його не перебиває
        if (ListenQueue.playing().let { it != null && it != m.id }) return End.STOPPED
        // інший звук (дзвінок, запис) забрав динамік — далі не граємо
        return if (MediaFocus.owner.value.let { it != null && it != "voice" }) End.STOPPED else End.DONE
    }

    private fun go(i: Int) { jump = i }
    private fun halt(m: Msg) { if (playingId(m) == m.id) { if (m.type == "voice") AudioPlayer.stop() else RoundPlayer.stop() } }
    private fun playingId(m: Msg) = if (m.type == "voice") AudioPlayer.state.value.id else RoundPlayer.state.value.id
    private fun playing(m: Msg) = playingId(m) == m.id && if (m.type == "voice") AudioPlayer.state.value.playing else RoundPlayer.state.value.playing
    private fun pos(m: Msg) = if (playingId(m) != m.id) 0L else if (m.type == "voice") AudioPlayer.state.value.posMs else RoundPlayer.state.value.posMs
    private fun toggle(m: Msg) { if (loading || playingId(m) != m.id) return; if (m.type == "voice") AudioPlayer.toggle(m.id, m.localPath ?: return, title, m.chatId) else RoundPlayer.toggle(); refresh() }
    private fun seek(m: Msg, to: Long) {
        if (loading || dur <= 0) return
        if (playingId(m) != m.id) { go(at); return }
        val f = (to / dur.toFloat()).coerceIn(0f, 1f)
        if (m.type == "voice") AudioPlayer.seek(m.id, m.localPath ?: return, f, title, m.chatId) else RoundPlayer.seek(f)
        publish(to)
    }
    private fun like() = scope.launch {
        val m = msg?.let { Repo.dao.msg(it.id) } ?: return@launch
        Repo.react(m, Prefs.doubleTap.value).join()
        msg = Repo.dao.msg(m.id) ?: return@launch
        refresh()
    }

    /** Android дав свої три хвилини й просить службу спинитись: ставимо на паузу, решту дослухають у чаті. */
    override fun onTimeout(startId: Int) { job?.cancel() ?: stopSelf() }
    override fun onDestroy() { scope.cancel(); session.isActive = false; session.release(); super.onDestroy() }

    // ---------------- Картка ----------------

    private fun refresh() { publish(); runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF, card()) } }

    /** Що показує система: назва, обкладинка, де ми зараз і які кнопки. Смужка між оновленнями рухається сама. */
    private fun publish(now: Long? = null) {
        val m = msg
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title.ifEmpty { "Dvoie" }).putString(MediaMetadata.METADATA_KEY_ARTIST, kind)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, if (dur > 0) dur else -1L).apply { cover?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }.build())
        val on = m != null && playing(m)
        var can = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (at + 1 < ids.size) can = can or PlaybackState.ACTION_SKIP_TO_NEXT
        val liked = m?.reactionMine != null
        session.setPlaybackState(PlaybackState.Builder().setActions(can)
            .setState(if (loading) PlaybackState.STATE_BUFFERING else if (on) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, now ?: if (ended) dur else m?.let { pos(it) } ?: 0L,
                if (on) (if (m.type == "voice") AudioPlayer.speed.value else 1f) else 0f)
            .addCustomAction(LIKE, if (liked) L("Прибрати реакцію") else L("Подобається"), if (liked) R.drawable.ic_clip_heart_on else R.drawable.ic_clip_heart)
            .addCustomAction(CLOSE, L("Закрити"), R.drawable.ic_clip_close).build())
    }

    private fun card(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, L("Відтворення в сповіщенні"), NotificationManager.IMPORTANCE_LOW))
        val m = msg; val on = m != null && playing(m)
        val b = Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt()).setContentTitle(if (title.isEmpty()) "Dvoie" else Prefs.shown(title)).setContentText(kind).setLargeIcon(cover)
            .setShowWhen(false).setOngoing(on).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(this, NOTIF, open(this, chatId, m?.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
        // до Android 13 кнопки беруть зі сповіщення, далі — зі стану програвача
        if (Build.VERSION.SDK_INT < 33) b.addAction(Notification.Action.Builder(Icon.createWithResource(this, if (on) R.drawable.ic_clip_pause else R.drawable.ic_clip_play), if (on) L("Пауза") else L("Продовжити"), key(if (on) android.view.KeyEvent.KEYCODE_MEDIA_PAUSE else android.view.KeyEvent.KEYCODE_MEDIA_PLAY)).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_clip_close), L("Закрити"), key(android.view.KeyEvent.KEYCODE_MEDIA_STOP)).build())
        return b.build()
    }
    /** Кнопка старої картки: та сама служба, але як натискання медіаклавіші. */
    private fun key(code: Int) = PendingIntent.getService(this, code, Intent(this, ClipKey::class.java).putExtra("key", code).putExtra("token", session.sessionToken), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ---------------- Обкладинка ----------------

    private fun frame(r: MediaMetadataRetriever, ms: Long): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 480, 480) else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    }.getOrNull()

    /** Голосове (і кружечок, поки качається): аватар на кольорі стилю, обабіч — справжня хвиля. */
    private fun voiceCover(avatar: Bitmap, wave: String?): Bitmap {
        val n = 480f; val b = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val a = ua.dvoie.chat.ui.Skins.current.value.colors?.accent?.toArgb() ?: 0xFF7C5CFF.toInt()
        fun mix(k: Float) = Color.rgb((Color.red(a) * k).toInt(), (Color.green(a) * k).toInt(), (Color.blue(a) * k).toInt())
        p.shader = LinearGradient(0f, 0f, n, n, mix(0.85f), mix(0.3f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, n, n, p); p.shader = null
        p.color = Color.argb(150, 255, 255, 255)
        repeat(22) { i ->
            val v = (wave?.getOrNull(i * wave.length / 22)?.digitToIntOrNull(36) ?: (8 + (i * 7) % 20)) / 35f
            val x = if (i < 11) 18f + i * 13f else n / 2 + 90f + (i - 11) * 13f; val h = 14f + 90f * v
            c.drawRoundRect(x, n / 2 - h / 2, x + 7f, n / 2 + h / 2, 4f, 4f, p)
        }
        p.color = Color.WHITE; c.drawCircle(n / 2, n / 2, 78f, p)
        val s = BitmapShader(avatar, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); val k = 144f / avatar.width
        s.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate(n / 2 - 72, n / 2 - 72) }); p.shader = s; c.drawCircle(n / 2, n / 2, 72f, p)
        return b
    }
}

/** Android 12 і старші: кнопки картки передаємо сеансу програвача. */
class ClipKey : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION") val t = i?.getParcelableExtra<MediaSession.Token>("token")
        if (t != null) runCatching {
            val c = android.media.session.MediaController(this, t).transportControls
            when (i.getIntExtra("key", 0)) { android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> c.play(); android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> c.pause(); else -> c.stop() }
        }
        stopSelf(startId); return START_NOT_STICKY
    }
}
