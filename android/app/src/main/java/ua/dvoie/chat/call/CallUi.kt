package ua.dvoie.chat.call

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
            val person = Person.Builder().setName(name).setImportant(true).build()
            // Тихий режим (і дзвінкам не дозволено дзвонити): без мелодії, вібрації й повноекранного виклику — лише в шторці
            val quiet = ua.dvoie.chat.ui.Quiet.silenceCalls()
            val fg = Repo.foreground
            val n = NotificationCompat.Builder(ctx, if (quiet) ua.dvoie.chat.ui.Quiet.channel(ctx) else ua.dvoie.chat.ui.Sounds.channel(ctx, ua.dvoie.chat.ui.Sounds.CALL, inc.chatId))
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(0xFF7C5CFF.toInt())
                .setContentTitle(name)
                .setContentText(if (inc.video) L("Вхідний відеодзвінок") else L("Вхідний дзвінок"))
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer).setIsVideo(inc.video))
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MAX)
                .apply { if (!quiet) setFullScreenIntent(full, true) }
                .setSilent(quiet || fg)
                .setContentIntent(full)
                .setOngoing(true)
                .setAutoCancel(false)
                .setTimeoutAfter(50_000)
                .build()
            if (!quiet && !fg) n.flags = n.flags or Notification.FLAG_INSISTENT
            try { NotificationManagerCompat.from(ctx).notify(NID, n) } catch (_: SecurityException) {}
            // Якщо застосунок відкритий — одразу показуємо екран дзвінка й дзвонимо самі
            if (fg) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Ringer.start(ctx, inc.chatId) }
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
        }
    }
}

/** Фоновий сервіс на час розмови: тримає мікрофон/камеру, коли екран вимкнено. */
class CallService : Service() {
    companion object {
        const val CH_ONGOING = "call_ongoing"
        fun start(ctx: Context, video: Boolean) {
            val i = Intent(ctx, CallService::class.java).putExtra("video", video)
            ContextCompat.startForegroundService(ctx, i)
        }
        @Volatile private var started = false
        /** Ще не запустилась (дзвінок скінчився миттєво) — не чіпаємо: Android звалив би застосунок «did not then call startForeground»; спиниться сама. */
        fun stop(ctx: Context) { if (started) ctx.stopService(Intent(ctx, CallService::class.java)) }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { started = false; super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val video = intent?.getBooleanExtra("video", false) ?: false
        val open = PendingIntent.getActivity(this, 10, Intent(this, CallActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val hang = PendingIntent.getBroadcast(this, 11, Intent(this, CallActionReceiver::class.java).setAction("hangup"), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CH_ONGOING)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (video) L("Відеодзвінок Dvoie") else L("Дзвінок Dvoie"))
            .setContentText(L("Натисніть, щоб повернутися"))
            .setContentIntent(open)
            .addAction(0, L("Завершити"), hang)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (video && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        runCatching { ServiceCompat.startForeground(this, 4242, n, type) }
            .onFailure { Repo.logError("call-fgs", it) }
        started = true
        if (CallManager.session.value == null) stopSelf()
        return START_NOT_STICKY
    }
}

/** Екран дзвінка: вхідний, вихідний, розмова (голос і відео). */
class CallActivity : ComponentActivity() {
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
    private var proximity: PowerManager.WakeLock? = null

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
                // невдалий дзвінок — 3 с, щоб людина встигла прочитати причину; звичайне завершення — одразу
                LaunchedEffect(inc, sess) {
                    if (inc == null && sess == null) {
                        delay(if (ended?.endReason == "failed") 3000 else 600)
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
    val notice by s.notice.collectAsState()
    DisposableEffect(camOn, remoteCam, speaker, headset) { activity.proximity(!camOn && !remoteCam && !speaker && headset == null); onDispose { } }
    LaunchedEffect(remoteCam) { if (remoteCam && !s.video) Haptic.confirm(view) }
    LaunchedEffect(notice) { if (notice != null) { delay(6000); s.notice.value = null } }
    LaunchedEffect(phase) { if (phase == CallSession.Phase.Active) Haptic.confirm(view) }

    val status = when (phase) {
        CallSession.Phase.Ringing -> L("Виклик…")
        CallSession.Phase.Connecting -> L("З'єднання…")
        CallSession.Phase.Active -> durText(now - started)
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

    Box(Modifier.fillMaxSize().nightBackdrop()) {
        if (showRemote) key(remote) { VideoView(remote!!, mirror = false, modifier = Modifier.fillMaxSize()) }
        // на світлому відео білі кнопки й напис губились би
        if (showRemote) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to Color(0x99000000), 0.22f to Color.Transparent, 0.68f to Color.Transparent, 1f to Color(0xB3000000))))
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (showRemote) 16.dp else 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!showRemote) {
                Avatar(chat?.peerName ?: "", chat?.peerPhoto, s.peerUid, 120.dp)
                Spacer(Modifier.height(22.dp))
            }
            Text(chat?.peerName ?: "", color = Color.White, fontSize = if (showRemote) 18.sp else 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(status, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
            val hint = notice ?: if (showRemote && !camOn) L("Вас не видно — ваша камера вимкнена") else null
            if (hint != null) {
                Spacer(Modifier.height(10.dp))
                Text(hint, color = Color.White, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 40.dp).clip(Rd.m).background(Color(0x66000000)).padding(horizontal = 12.dp, vertical = 6.dp))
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
        CallBar(muted, canVideo, camOn, speaker, headset != null, Modifier.align(Alignment.BottomCenter),
            onMute = { Haptic.tick(view); s.toggleMute() }, onCamera = { Haptic.tick(view); activity.camera(s, !camOn) }, onSwitch = { Haptic.tick(view); s.switchCamera() },
            onSpeaker = { Haptic.tick(view); s.toggleSpeaker() }, onEnd = { Haptic.reject(view); s.hangup("hangup") })
    }
}

/** Кнопки розмови. Місце ділиться порівну: інакше з великим шрифтом останній — «Завершити» — його не лишалось. */
@Composable
internal fun CallBar(muted: Boolean, canVideo: Boolean, camOn: Boolean, speaker: Boolean, headset: Boolean, modifier: Modifier = Modifier,
                     onMute: () -> Unit, onCamera: () -> Unit, onSwitch: () -> Unit, onSpeaker: () -> Unit, onEnd: () -> Unit) {
    val off = Color(0x33FFFFFF); val dark = Color(0xFF2A1B5E)
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 40.dp, start = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
    ) {
        CallButton(if (muted) ua.dvoie.chat.ui.Lu.MicOff else ua.dvoie.chat.ui.Lu.Mic, if (muted) L("Увімк. мік") else L("Вимк. мік"),
            if (muted) Color.White else off, iconTint = if (muted) dark else Color.White, modifier = Modifier.weight(1f), onClick = onMute)
        if (canVideo) {
            CallButton(if (camOn) ua.dvoie.chat.ui.Lu.VideoOff else ua.dvoie.chat.ui.Lu.Video, if (camOn) L("Вимк. відео") else L("Увімк. відео"),
                if (camOn) Color.White else off, iconTint = if (camOn) dark else Color.White, modifier = Modifier.weight(1f), onClick = onCamera)
            if (camOn) CallButton(ua.dvoie.chat.ui.Lu.SwitchCamera, L("Перемкнути"), off, modifier = Modifier.weight(1f), onClick = onSwitch)
        }
        CallButton(if (speaker) ua.dvoie.chat.ui.Lu.VolumeTwo else ua.dvoie.chat.ui.Lu.PhoneCall,
            if (speaker) L("Динамік") else if (headset) L("Навушники") else L("Телефон"),
            if (speaker) Color.White else off, iconTint = if (speaker) dark else Color.White, modifier = Modifier.weight(1f), onClick = onSpeaker)
        CallButton(ua.dvoie.chat.ui.Lu.PhoneOff, L("Завершити"), Color(0xFFFF4D67), modifier = Modifier.weight(1f), onClick = onEnd)
    }
}

@Composable
private fun VideoView(track: VideoTrack, mirror: Boolean, modifier: Modifier, overlay: Boolean = false) {
    val holder = remember { arrayOfNulls<SurfaceViewRenderer>(1) }
    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(Rtc.egl.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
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
    icon: ImageVector, label: String, bg: Color, big: Boolean = false, iconTint: Color = Color.White, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(if (big) 76.dp else 60.dp).clip(CircleShape).background(bg).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = iconTint, modifier = Modifier.size(if (big) 34.dp else 26.dp)) }
        Spacer(Modifier.height(6.dp))
        // один рядок: з великим шрифтом підписи відбирали місце в сусідів, і «Завершити» зникала
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
