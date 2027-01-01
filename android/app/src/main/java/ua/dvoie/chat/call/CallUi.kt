package ua.dvoie.chat.call

import ua.dvoie.chat.ui.calmFont
import ua.dvoie.chat.ui.Rd

import ua.dvoie.chat.L

import ua.dvoie.chat.ui.nightBackdrop

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import ua.dvoie.chat.ui.zoomGestures
import ua.dvoie.chat.ui.zoomLayer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.Avatar
import ua.dvoie.chat.ui.DvoieTheme
import ua.dvoie.chat.ui.Haptic
import ua.dvoie.chat.ui.durText

/**
 * Звуки дзвінка — синтезовані самі, м'які, а не різкий системний тон:
 *  - [ringback] — «ту-у… ту-у…» поки чекаємо відповіді (425 Гц з м'якою обертоною, плавна поява й згасання, 1 с звук / 3 с тиша);
 *  - [busy] — короткі «зайнято»; [end] — два спадні тони «завершено»; [connected] — короткий висхідний «з'єдналось».
 * Грають як сигнали зв'язку (USAGE_VOICE_COMMUNICATION_SIGNALLING) — тобто туди ж, куди йде розмова: біля вуха,
 * гучний динамік чи навушники.
 */
object CallTones {
    private const val SR = 22050
    private var track: android.media.AudioTrack? = null

    private fun tone(out: ShortArray, from: Int, ms: Int, f1: Double, f2: Double = 0.0, vol: Double = 0.32) {
        val n = SR * ms / 1000
        val fade = (SR * 0.035).toInt()
        for (i in 0 until n) {
            val idx = from + i; if (idx >= out.size) break
            val env = minOf(1.0, i / fade.toDouble(), (n - i) / fade.toDouble())
            val t = i / SR.toDouble()
            var v = Math.sin(2 * Math.PI * f1 * t) + 0.22 * Math.sin(2 * Math.PI * f1 * 2 * t)
            if (f2 > 0) v = 0.6 * v + 0.6 * Math.sin(2 * Math.PI * f2 * t)
            out[idx] = (v * env * vol * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun play(pcm: ShortArray, loop: Boolean) {
        stop()
        val t = runCatching {
            android.media.AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(SR)
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(android.media.AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        }.getOrNull() ?: return
        runCatching {
            t.write(pcm, 0, pcm.size)
            if (loop) t.setLoopPoints(0, pcm.size, -1)
            t.play()
            track = t
        }.onFailure { runCatching { t.release() } }
    }

    fun ringback() {
        val pcm = ShortArray(SR * 4)          // 1 с «ту-у» + 3 с тиші, по колу
        tone(pcm, 0, 1000, 425.0, vol = 0.28)
        play(pcm, loop = true)
    }

    fun busy() {
        val pcm = ShortArray(SR * 3)
        repeat(4) { k -> tone(pcm, SR * 7 * k / 10, 350, 425.0, vol = 0.26) }
        play(pcm, loop = false)
    }

    fun end() {
        val pcm = ShortArray(SR * 6 / 10)
        tone(pcm, 0, 160, 659.0, vol = 0.22); tone(pcm, SR * 18 / 100, 260, 523.0, vol = 0.22)
        play(pcm, loop = false)
    }

    fun connected() {
        val pcm = ShortArray(SR * 4 / 10)
        tone(pcm, 0, 110, 523.0, vol = 0.18); tone(pcm, SR * 12 / 100, 160, 784.0, vol = 0.18)
        play(pcm, loop = false)
    }

    fun stop() { track?.let { runCatching { it.pause(); it.flush() }; runCatching { it.release() } }; track = null }
}

/**
 * Мелодія вхідного, поки застосунок відкритий: сповіщення в цей час система може озвучити тихо чи взагалі не озвучити,
 * тож граємо самі (по колу) і вібруємо. Поважає беззвучний/вібро режим телефону й тихий режим Dvoie.
 */
object Ringer {
    private var player: android.media.MediaPlayer? = null
    private var vib: android.os.Vibrator? = null

    fun start(ctx: Context, chatId: String) {
        stop()
        if (ua.dvoie.chat.ui.Quiet.silenceCalls()) return
        val am = ctx.getSystemService(AudioManager::class.java)
        val mode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            val v = ua.dvoie.chat.ui.Sounds.effective(ctx, ua.dvoie.chat.ui.Sounds.CALL, chatId)
            if (v != ua.dvoie.chat.ui.Sounds.SILENT) {
                val uri = v?.let { android.net.Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                player = runCatching {
                    android.media.MediaPlayer().apply {
                        setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        setDataSource(ctx, uri); isLooping = true; prepare(); start()
                    }
                }.getOrNull()
            }
        }
        if (mode != AudioManager.RINGER_MODE_SILENT) runCatching {
            val vb = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
                else @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
            vb.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 800, 600, 800, 1400), 0))
            vib = vb
        }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }; player = null
        vib?.let { runCatching { it.cancel() } }; vib = null
    }
}

/** Вхідний дзвінок: повноекранне сповіщення з рінгтоном (працює і на заблокованому екрані). */
object IncomingUi {
    const val CH_CALLS = "calls_v1"
    private const val NID = 9001

    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_CALLS, L("Дзвінки"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = L("Вхідні дзвінки")
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 600, 800, 600)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CallService.CH_ONGOING, L("Поточний дзвінок"), NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun show(ctx: Context, inc: CallManager.Incoming) {
        Repo.scope.launch {
            val chat = Repo.dao.chat(inc.chatId)
            val name = chat?.peerName ?: "Dvoie"
            val full = PendingIntent.getActivity(
                ctx, 1, Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val answer = PendingIntent.getActivity(
                ctx, 2, Intent(ctx, CallActivity::class.java).putExtra("accept", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val decline = PendingIntent.getBroadcast(
                ctx, 3, Intent(ctx, CallActionReceiver::class.java).setAction("decline"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // обличчя впізнають швидше за ім'я; з кешу це частки секунди, а без мережі — кружок з літерами
            // …але дзвінок не чекає: фото не взялось за пів секунди — дзвонимо без нього
            val face = chat?.let { kotlinx.coroutines.withTimeoutOrNull(500) { runCatching { ua.dvoie.chat.push.Notifier.avatar(ctx, it) }.getOrNull() } }
            val person = Person.Builder().setName(name).setImportant(true).apply { if (face != null) setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(face)) }.build()
            // Тихий режим (і дзвінкам не дозволено дзвонити): без мелодії, вібрації й повноекранного виклику — лише в шторці
            val quiet = ua.dvoie.chat.ui.Quiet.silenceCalls()
            val fg = Repo.foreground
            val n = NotificationCompat.Builder(ctx, if (quiet) ua.dvoie.chat.ui.Quiet.channel(ctx) else ua.dvoie.chat.ui.Sounds.channel(ctx, ua.dvoie.chat.ui.Sounds.CALL, inc.chatId))
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(0xFF7C5CFF.toInt())
                .setContentTitle(name)   // guard:notif хто дзвонить, має бути видно завжди: інакше не вирішити, чи відповідати
                .setContentText(if (inc.video) L("Вхідний відеодзвінок") else L("Вхідний дзвінок"))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MAX)
                // Вигляд дзвінка Android 12+ приймає лише разом із повноекранним викликом, інакше відкидає сповіщення зовсім: у тихому режимі вхідного не було видно ніде (24.12.2026)
                .apply {
                    if (quiet) { addAction(0, L("Відхилити"), decline); addAction(0, L("Прийняти"), answer) }
                    else setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer).setIsVideo(inc.video)).setFullScreenIntent(full, true)
                }
                .setSilent(quiet || fg)
                .setContentIntent(full)
                .setOngoing(true)
                .setAutoCancel(false)
                .setTimeoutAfter(50_000)
                .build()
            if (!quiet && !fg) n.flags = n.flags or Notification.FLAG_INSISTENT
            // поки малювали, той, хто дзвонив, міг покласти слухавку — інакше телефон дзвонив би ще 50 секунд у порожнечу
            fun gone() = CallManager.incoming.value?.callId != inc.callId
            if (gone()) return@launch
            try { NotificationManagerCompat.from(ctx).notify(NID, n) } catch (_: SecurityException) {} catch (e: Exception) { Repo.logError("call-show", e) }   // не показалось — екран дзвінка однаково відкриваємо
            if (gone()) { cancel(ctx); return@launch }
            // Якщо застосунок відкритий — одразу показуємо екран дзвінка й дзвонимо самі. «Поклав слухавку» приходить у тому ж головному потоці: перевіряємо тут, інакше мелодія,
            // запущена вже після відбою, грала б без кінця
            if (fg) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (gone()) { cancel(ctx); return@withContext }
                Ringer.start(ctx, inc.chatId)
                ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    fun cancel(ctx: Context) { Ringer.stop(); NotificationManagerCompat.from(ctx).cancel(NID) }
}


class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            "decline" -> CallManager.decline(ctx)
            "hangup" -> CallManager.session.value?.hangup("hangup")
            "unshare" -> CallManager.session.value?.stopScreen()
        }
    }
}

/** Фоновий сервіс на час розмови: тримає мікрофон/камеру, коли екран вимкнено. */
class CallService : Service() {
    companion object {
        const val CH_ONGOING = "call_ongoing"
        private const val NID = 4242
        fun start(ctx: Context, video: Boolean, screen: Boolean = false) {
            val i = Intent(ctx, CallService::class.java).putExtra("video", video).putExtra("screen", screen)
            ContextCompat.startForegroundService(ctx, i)
        }
        @Volatile private var live: CallService? = null
        /** Показ екрана скінчився: інший тип служби й сповіщення. Саму службу не запускаємо наново — з фону (кнопка в шторці) Android не дав би. */
        fun retype(video: Boolean, screen: Boolean) { live?.enter(video, screen) }
        @Volatile private var started = false
        /** Ще не запустилась (дзвінок скінчився миттєво) — не чіпаємо: Android звалив би застосунок «did not then call startForeground»; спиниться сама. */
        fun stop(ctx: Context) { if (started) ctx.stopService(Intent(ctx, CallService::class.java)) }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { started = false; live = null; watch?.cancel(); super.onDestroy() }

    private var watch: kotlinx.coroutines.Job? = null
    /** Сповіщення розмови: з ким, обличчя, скільки триває — Android показує це й у рядку стану. Доки не з'ясували, хто це, — просте [plain]. */
    private fun dress(plain: () -> NotificationCompat.Builder, hang: PendingIntent, unshare: PendingIntent?) {
        watch?.cancel()
        val s = CallManager.session.value ?: return
        watch = Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val chat = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Repo.dao.chat(s.chatId) } ?: return@launch
            val face = if (ua.dvoie.chat.ui.Prefs.notifLevel() > 1) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { ua.dvoie.chat.push.Notifier.avatar(applicationContext, chat) }.getOrNull() }
            val who = Person.Builder().setName(ua.dvoie.chat.ui.Prefs.shown(chat.peerName)).setImportant(true).apply { if (face != null) setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(face)) }.build()
            s.phase.collect { p ->
                if (p == CallSession.Phase.Ended || !started) return@collect
                val b = plain().setStyle(NotificationCompat.CallStyle.forOngoingCall(who, hang)).clearActions()
                if (p == CallSession.Phase.Active) b.setWhen(s.startedAt.value).setShowWhen(true).setUsesChronometer(true)
                    .setContentText(if (unshare != null) L("Ви показуєте екран") else L("Натисніть, щоб повернутися")) else b.setContentText(if (p == CallSession.Phase.Ringing) L("Виклик…") else L("З'єднання…"))
                if (unshare != null) b.addAction(0, L("Зупинити показ"), unshare)
                // такий вигляд система дозволяє лише службі на передньому плані; не дозволила — лишається просте сповіщення
                runCatching { NotificationManagerCompat.from(this@CallService).notify(NID, b.build()) }.onFailure { Repo.logError("call-notif", it) }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val screen = intent?.getBooleanExtra("screen", false) ?: false; live = this
        val ok = enter(intent?.getBooleanExtra("video", false) ?: false, screen)
        CallManager.session.value.let { if (it == null) stopSelf() else if (screen) it.screenGo(ok) }
        return START_NOT_STICKY
    }

    /** Стати на передній план із потрібними типами; false — Android не дозволив. */
    private fun enter(video: Boolean, screen: Boolean): Boolean {
        val open = PendingIntent.getActivity(this, 10, Intent(this, CallActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val hang = PendingIntent.getBroadcast(this, 11, Intent(this, CallActionReceiver::class.java).setAction("hangup"), PendingIntent.FLAG_IMMUTABLE)
        val unshare = if (screen) PendingIntent.getBroadcast(this, 12, Intent(this, CallActionReceiver::class.java).setAction("unshare"), PendingIntent.FLAG_IMMUTABLE) else null
        fun plain() = NotificationCompat.Builder(this, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (video) L("Відеодзвінок Dvoie") else L("Дзвінок Dvoie"))
            .setContentText(if (screen) L("Ви показуєте екран") else L("Натисніть, щоб повернутися"))
            .setContentIntent(open)
            .apply { if (unshare != null) addAction(0, L("Зупинити показ"), unshare) }
            .addAction(0, L("Завершити"), hang)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (video && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        if (screen && Build.VERSION.SDK_INT >= 29) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        val ok = runCatching { ServiceCompat.startForeground(this, NID, plain().build(), type) }
            .onFailure { Repo.logError("call-fgs", it) }.isSuccess
        started = true; dress(::plain, hang, unshare)
        return ok
    }
}

/** Екран дзвінка: вхідний, вихідний, розмова (голос і відео). */
class CallActivity : ComponentActivity() {
    override fun attachBaseContext(base: android.content.Context) { super.attachBaseContext(base); calmFont(base) }
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        // Без мікрофона не відхиляємо мовчки: людина натиснула «Прийняти». Дзвінок дзвонить далі, а ми кажемо, що треба
        if (CallManager.allowed(this)) CallManager.accept(this)
        else {
            android.widget.Toast.makeText(this, L("Щоб відповісти, дозвольте мікрофон"), android.widget.Toast.LENGTH_LONG).show()
            // «не питати знову» — вікна більше не буде, лише налаштування
            if (res.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
            }
        }
    }
    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        CallManager.session.value?.let { if (ok) it.setCamera(true) else it.notice.value = L("Щоб увімкнути відео, дозвольте камеру в налаштуваннях телефона") }
    }
    private val screenAsk = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.takeIf { r.resultCode == RESULT_OK }?.let { CallManager.session.value?.shareScreen(it) }   // відмовились — просто лишаємось у розмові
    }
    private var proximity: PowerManager.WakeLock? = null

    /** Показ екрана: Android щоразу сам питає згоди й каже, що саме буде видно. */
    fun share(s: CallSession, on: Boolean) {
        if (!on) s.stopScreen()
        else runCatching {
            val pm = getSystemService(android.media.projection.MediaProjectionManager::class.java)
            // Android 14+ інакше першим пропонує «один застосунок» і ще й перелік: просили екран — одразу весь екран
            screenAsk.launch(if (Build.VERSION.SDK_INT >= 34) pm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()) else pm.createScreenCaptureIntent())
        }
            .onFailure { Repo.logError("call-screen-ask", it); s.notice.value = L("Не вдалося показати екран") }
    }

    /** Кнопка відео в розмові; дозвіл на камеру просимо лише тоді, коли людина сама її вмикає. */
    fun camera(s: CallSession, on: Boolean) {
        if (!on || ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) s.setCamera(on)
        else camPerm.launch(Manifest.permission.CAMERA)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (intent.getBooleanExtra("accept", false)) acceptWithPermissions()

        setContent {
            DvoieTheme {
                val inc by CallManager.incoming.collectAsState()
                val sess by CallManager.session.collectAsState()
                val ended by CallManager.lastEnded.collectAsState()
                // є що прочитати (не з'єдналось, зайнято, не відповідає, урвалось) — 2–3 с; поклали слухавку самі — одразу
                LaunchedEffect(inc, sess) {
                    if (inc == null && sess == null) {
                        delay(when (ended?.endReason) { "failed" -> 3000L; "busy_remote", "declined_remote", "timeout", "lost" -> 2000L; else -> 600L })
                        if (CallManager.incoming.value == null && CallManager.session.value == null) finish()
                    }
                }
                val shown = sess ?: ended?.takeIf { inc == null }
                val chatId = shown?.chatId ?: inc?.chatId
                val chat by produceState<Chat?>(null, chatId) { value = chatId?.let { Repo.dao.chat(it) } }
                when {
                    shown != null -> InCall(shown, chat)
                    inc != null -> IncomingScreen(inc!!, chat, onAccept = { acceptWithPermissions() }, onDecline = { CallManager.decline(this@CallActivity) })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("accept", false)) acceptWithPermissions()
    }

    private fun acceptWithPermissions() {
        val inc = CallManager.incoming.value ?: return
        val need = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (inc.video) add(Manifest.permission.CAMERA)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) CallManager.accept(this) else perms.launch(need.toTypedArray())   // камери не дали — приймемо голосом
    }

    /** Для голосових дзвінків екран гасне, коли телефон біля вуха. */
    fun proximity(on: Boolean) {
        val pm = getSystemService(PowerManager::class.java)
        if (on && proximity == null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "dvoie:prox").also { it.acquire(3 * 3600_000L) }
        } else if (!on) { proximity?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }; proximity = null }   // біля вуха екран не засвічуємо
    }

    override fun onDestroy() { proximity(false); super.onDestroy() }
}

@Composable
internal fun IncomingScreen(inc: CallManager.Incoming, chat: Chat?, onAccept: () -> Unit, onDecline: () -> Unit) {
    val t = rememberInfiniteTransition(label = "ring")
    val pulse = t.animateFloat(1f, 1.12f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
    Box(Modifier.fillMaxSize().nightBackdrop().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxWidth().padding(top = 90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(chat?.peerName ?: "", chat?.peerPhoto, inc.peerUid, 130.dp, Modifier.graphicsLayer { scaleX = pulse.value; scaleY = scaleX })
            Spacer(Modifier.height(24.dp))
            Text(chat?.peerName ?: "", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(if (inc.video) L("Вхідний відеодзвінок…") else L("Вхідний дзвінок…"), color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 70.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CallButton(ua.dvoie.chat.ui.Lu.PhoneOff, L("Відхилити"), Color(0xFFFF4D67), big = true, onClick = onDecline)
            CallButton(if (inc.video) ua.dvoie.chat.ui.Lu.Video else ua.dvoie.chat.ui.Lu.Phone, L("Прийняти"), Color(0xFF2ECC71), big = true, onClick = onAccept)
        }
    }
}

@Composable
private fun InCall(s: CallSession, chat: Chat?) {
    val activity = androidx.compose.ui.platform.LocalContext.current as CallActivity
    val view = androidx.compose.ui.platform.LocalView.current
    val phase by s.phase.collectAsState()
    val started by s.startedAt.collectAsState()
    val remote by s.remoteVideo.collectAsState()
    val muted by s.muted.collectAsState()
    val camOn by s.cameraOn.collectAsState()
    val speaker by s.speaker.collectAsState()
    val headset by s.headset.collectAsState()
    val front by s.frontCamera.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val remoteCam by s.remoteCamera.collectAsState()
    val sharing by s.sharing.collectAsState(); val remoteScreen by s.remoteScreen.collectAsState()
    val notice by s.notice.collectAsState(); val micDead by s.micDead.collectAsState()
    val weak by s.weak.collectAsState()
    LaunchedEffect(weak) { if (weak) Haptic.threshold(view) }
    LaunchedEffect(micDead) { if (micDead) Haptic.threshold(view) }
    DisposableEffect(camOn, sharing, remoteCam, speaker, headset) { activity.proximity(!camOn && !sharing && !remoteCam && !speaker && headset == null); onDispose { } }
    LaunchedEffect(remoteCam) { if (remoteCam && !s.video) Haptic.confirm(view) }
    LaunchedEffect(notice) { if (notice != null) { delay(6000); s.notice.value = null } }
    LaunchedEffect(phase) { if (phase == CallSession.Phase.Active && (remoteCam && remote != null)) Haptic.confirm(view) }   // без відео — у мить, коли дуги зійшлись

    val status = when (phase) {
        CallSession.Phase.Ringing -> L("Виклик…")
        CallSession.Phase.Connecting -> L("З'єднання…")
        CallSession.Phase.Active -> if (weak) L("Зв'язок урвався, відновлюємо…") else durText(now - started)
        CallSession.Phase.Ended -> when (s.endReason) {
            "busy_remote" -> L("Зайнято")
            "declined_remote" -> L("Дзвінок відхилено")
            "timeout" -> L("Не відповідає")
            "failed" -> if (started == 0L) L("Не вдалося з'єднатися: {0}", s.failHint) else L("З'єднання втрачено")
            "lost" -> L("З'єднання втрачено")
            else -> L("Дзвінок завершено")
        }
    }
    val showRemote = remoteCam && remote != null && phase == CallSession.Phase.Active
    val canVideo = s.video || phase == CallSession.Phase.Active   // у голосовому — щойно з'єдналось

    // Чужий екран: кнопки не мають закривати те, що показують, — за кілька секунд ховаються, дотик повертає. З TalkBack лишаються завжди
    val watching = showRemote && remoteScreen
    var bars by remember { mutableStateOf(true) }
    val reader = remember { activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(watching, bars) { if (watching && bars && !reader) { delay(4000); bars = false } else if (!watching) bars = true }
    val shownBars = bars || !watching
    val zoom = ua.dvoie.chat.ui.rememberZoom(watching)

    Box(Modifier.fillMaxSize().nightBackdrop()
        .then(if (!watching) Modifier else Modifier.background(Color.Black).zoomGestures(zoom) { bars = !bars })) {
        if (showRemote) key(remote, remoteScreen) {
            if (remoteScreen) Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {   // свій рядок стану не лягає на чужий (сховати його під час дзвінка Android не дає)
                VideoView(remote!!, mirror = false, whole = true, modifier = Modifier.zoomLayer(zoom))
            }
            else VideoView(remote!!, mirror = false, modifier = Modifier.fillMaxSize())
        }
        // кнопки сховались, а сказати є що: «вас не чути» чи обрив людина мовчки пропускала (Astra, 30.12)
        if (!shownBars) (if (micDead) micBusy() else if (weak) L("Зв'язок урвався, відновлюємо…") else notice)?.let {
            CallNote(it, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp)) }
        if (shownBars) {
        // на світлому відео білі кнопки й напис губились би
        if (showRemote) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to Color(0x99000000), 0.22f to Color.Transparent, 0.68f to Color.Transparent, 1f to Color(0xB3000000))))
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (showRemote) 16.dp else 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!showRemote) {
                Box(contentAlignment = Alignment.Center) {
                    Avatar(chat?.peerName ?: "", chat?.peerPhoto, s.peerUid, 120.dp)
                    ua.dvoie.chat.ui.CallArcs(phase == CallSession.Phase.Active, 120.dp) { Haptic.confirm(view) }
                }
                Spacer(Modifier.height(22.dp))
            }
            Text(chat?.peerName ?: "", color = Color.White, fontSize = if (showRemote) 18.sp else 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(status, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
            if (watching) { Spacer(Modifier.height(4.dp)); Text(L("Показує свій екран"), color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(Rd.m).background(Color(0x66000000)).padding(horizontal = 12.dp, vertical = 6.dp)) }
            val hint = if (micDead) micBusy() else notice ?: if (sharing) L("Співрозмовник бачить ваш екран. Можна відкривати інші застосунки — розмова триває") else if (showRemote && !camOn && !remoteScreen) L("Вас не видно — ваша камера вимкнена") else null
            if (hint != null) {
                Spacer(Modifier.height(10.dp))
                CallNote(hint)
            }
        }
        // Своє відео — у віконці.
        val local = s.localVideo
        if (local != null && camOn) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(110.dp, 160.dp)
                    .clip(Rd.m).background(Color.Black)
            ) { VideoView(local, mirror = front, modifier = Modifier.fillMaxSize(), overlay = true) }
        }
        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
        if (phase == CallSession.Phase.Active) SharePill(sharing, showRemote) { Haptic.tick(view); activity.share(s, !sharing) }
        CallBar(muted, canVideo, camOn, speaker, headset != null, Modifier,
            onMute = { if (muted) Haptic.tick(view) else Haptic.confirm(view); s.toggleMute() }, onCamera = { Haptic.tick(view); activity.camera(s, !camOn) }, onSwitch = { Haptic.tick(view); s.switchCamera() },
            onSpeaker = { Haptic.tick(view); s.toggleSpeaker() }, onEnd = { Haptic.tick(view); s.hangup("hangup") })
        }
        }
    }
}

/** «Показати екран» — окремо над кнопками: у ряд із великим шрифтом шоста вже не влазить. */
@Composable
internal fun SharePill(on: Boolean, overVideo: Boolean, onClick: () -> Unit) {
    val ink = if (on) Color(0xFF2A1B5E) else Color.White
    Row(Modifier.padding(bottom = 20.dp).clip(CircleShape).background(if (on) Color.White else if (overVideo) Color(0x99000000) else Color(0x33FFFFFF)).clickable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button)
        .heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) ua.dvoie.chat.ui.Lu.ScreenShareOff else ua.dvoie.chat.ui.Lu.ScreenShare, null, tint = ink, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
        Text(if (on) L("Зупинити показ") else L("Показати екран"), color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Розмова триває, а людина вийшла з її екрана (дивиться чат, шукає адресу): смужка вгорі — з ким, скільки, і дотик повертає назад.
 * Раніше повернутись можна було лише через сповіщення. true — смужку видно.
 */
@Composable
fun CallStrip(): Boolean {
    val s by CallManager.session.collectAsState()
    val phase = s?.phase?.collectAsState()?.value
    val on = s != null && phase != CallSession.Phase.Ended && !ua.dvoie.chat.ui.AppLock.covered
    val ctx = androidx.compose.ui.platform.LocalContext.current; val view = androidx.compose.ui.platform.LocalView.current
    val last = remember { arrayOfNulls<CallSession>(1) }; if (on) last[0] = s
    androidx.compose.animation.AnimatedVisibility(on, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
        val x = last[0] ?: return@AnimatedVisibility
        val chat by produceState<Chat?>(null, x.chatId) { value = Repo.dao.chat(x.chatId) }
        val from by x.startedAt.collectAsState(); val weak by x.weak.collectAsState()
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        Row(Modifier.fillMaxWidth().background(if (weak) Color(0xFFC77A12) else Color(0xFF1E9E5A)).clickable(onClickLabel = L("Повернутися до розмови")) { Haptic.tick(view); ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .statusBarsPadding().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ua.dvoie.chat.ui.Lu.Phone, null, tint = Color.White, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(10.dp))
            Text(chat?.peerName ?: "", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(if (weak) L("Відновлюємо…") else if (from > 0) durText(now - from) else if (phase == CallSession.Phase.Ringing) L("Виклик…") else L("З'єднання…"), color = Color.White, fontSize = 14.sp, maxLines = 1)
            Spacer(Modifier.width(10.dp)); Text(L("Повернутися"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    return on
}

/** Кнопки розмови. Місце ділиться порівну: інакше з великим шрифтом останній — «Завершити» — його не лишалось. */
@Composable
internal fun CallBar(muted: Boolean, canVideo: Boolean, camOn: Boolean, speaker: Boolean, headset: Boolean, modifier: Modifier = Modifier,
                     onMute: () -> Unit, onCamera: () -> Unit, onSwitch: () -> Unit, onSpeaker: () -> Unit, onEnd: () -> Unit) {
    val off = Color(0x33FFFFFF); val dark = Color(0xFF2A1B5E)
    val mic = if (muted) L("Увімк. мік") else L("Вимк. мік"); val cam = if (camOn) L("Вимк. відео") else L("Увімк. відео"); val flip = L("Перемкнути"); val end = L("Завершити")
    val out = if (!speaker && headset) L("Навушники") else L("Динамік")   // назва кнопки не міняється, увімкнено — видно з підсвічування
    val font = labelFont(listOfNotNull(mic, cam.takeIf { canVideo }, flip.takeIf { canVideo && camOn }, out, end))
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 40.dp, start = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
    ) {
        CallButton(ua.dvoie.chat.ui.Lu.Mic, slash = muted, label = mic, font = font,
            bg = if (muted) Color.White else off, iconTint = if (muted) dark else Color.White, modifier = Modifier.weight(1f), onClick = onMute)
        if (canVideo) {
            CallButton(if (camOn) ua.dvoie.chat.ui.Lu.VideoOff else ua.dvoie.chat.ui.Lu.Video, cam, font = font,
                bg = if (camOn) Color.White else off, iconTint = if (camOn) dark else Color.White, modifier = Modifier.weight(1f), onClick = onCamera)
            if (camOn) CallButton(ua.dvoie.chat.ui.Lu.SwitchCamera, flip, off, font = font, modifier = Modifier.weight(1f), onClick = onSwitch)
        }
        CallButton(if (speaker) ua.dvoie.chat.ui.Lu.VolumeTwo else ua.dvoie.chat.ui.Lu.PhoneCall,
            out, if (speaker) Color.White else off, font = font, iconTint = if (speaker) dark else Color.White, modifier = Modifier.weight(1f), onClick = onSpeaker)
        CallButton(ua.dvoie.chat.ui.Lu.PhoneOff, end, Color(0xFFFF4D67), font = font, modifier = Modifier.weight(1f), onClick = onEnd)
    }
}

/** Один розмір на всі підписи, і кожен — цілком («Перемкнути», а не «Пере…»): скільки дозволяє найдовший у своїй частці ширини. */
@Composable
private fun labelFont(names: List<String>): androidx.compose.ui.unit.TextUnit {
    val ruler = androidx.compose.ui.text.rememberTextMeasurer(); val most = ua.dvoie.chat.ui.spUpTo(12f, 1.4f); val style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = most)
    val cell = with(androidx.compose.ui.platform.LocalDensity.current) { ((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 24.dp) / names.size - 6.dp).toPx() }
    return remember(names, most, cell) { val wide = names.maxOf { ruler.measure(it, style, maxLines = 1).size.width }; if (wide <= cell) most else most * (cell / wide) }
}

private fun micBusy() = L("Мікрофон зайнятий іншим застосунком — вас не чути")

@Composable
private fun CallNote(text: String, modifier: Modifier = Modifier) = Text(text, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    modifier = modifier.padding(horizontal = 40.dp).clip(Rd.m).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp))

@Composable
private fun VideoView(track: VideoTrack, mirror: Boolean, modifier: Modifier, overlay: Boolean = false, whole: Boolean = false) {
    val holder = remember { arrayOfNulls<SurfaceViewRenderer>(1) }
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(Rtc.egl.eglBaseContext, null)
                setScalingType(if (whole) RendererCommon.ScalingType.SCALE_ASPECT_FIT else RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                if (overlay) setZOrderMediaOverlay(true)
                holder[0] = this
                track.addSink(this)
            }
        },
        update = { it.setMirror(mirror) },
        modifier = modifier
    )
    DisposableEffect(track) {
        onDispose { holder[0]?.let { r -> runCatching { track.removeSink(r) }; r.release() } }
    }
}

@Composable
private fun CallButton(
    icon: ImageVector, label: String, bg: Color, big: Boolean = false, iconTint: Color = Color.White, modifier: Modifier = Modifier, slash: Boolean? = null, font: androidx.compose.ui.unit.TextUnit = 12.sp, onClick: () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(if (big) 76.dp else 60.dp).clip(CircleShape).background(bg).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = iconTint, modifier = Modifier.size(if (big) 34.dp else 26.dp))
            if (slash != null) ua.dvoie.chat.ui.Slash(slash, iconTint, 26.dp)
        }
        Spacer(Modifier.height(6.dp))
        // один рядок: з великим шрифтом підписи відбирали місце в сусідів, і «Завершити» зникала
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = font, lineHeight = font * 2f, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
