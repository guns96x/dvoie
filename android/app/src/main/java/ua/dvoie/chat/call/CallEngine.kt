package ua.dvoie.chat.call

import ua.dvoie.chat.L

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import ua.dvoie.chat.data.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.firestore
import com.google.firebase.Firebase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.FileVideoCapturer
import org.webrtc.VideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Repo
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "DvoieCall"

/** Спільні об'єкти WebRTC: створюються один раз. */
object Rtc {
    val egl: EglBase by lazy { EglBase.create() }
    @Volatile private var factory: PeerConnectionFactory? = null
    /** Рація: копія того, що записує мікрофон (див. PcmTake). */
    @Volatile var onSamples: ((JavaAudioDeviceModule.AudioSamples) -> Unit)? = null
    /** Запис почався (true) або не вдався чи обірвався (false). Слухає чинний дзвінок ([CallSession.mic]). */
    @Volatile var onMic: ((Boolean) -> Unit)? = null

    fun factory(ctx: Context): PeerConnectionFactory = factory ?: synchronized(this) {
        factory ?: run {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext).createInitializationOptions())
            val adm = JavaAudioDeviceModule.builder(ctx.applicationContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .setSamplesReadyCallback { s -> onSamples?.invoke(s) }
                .setAudioRecordStateCallback(object : JavaAudioDeviceModule.AudioRecordStateCallback {
                    override fun onWebRtcAudioRecordStart() { onMic?.invoke(true) }
                    override fun onWebRtcAudioRecordStop() {}
                })
                .setAudioRecordErrorCallback(object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                    private fun bad(what: String, m: String?) { Repo.logError("mic", ua.dvoie.chat.data.Tech("$what: $m")); onMic?.invoke(false) }
                    override fun onWebRtcAudioRecordInitError(m: String?) = bad("init", m)
                    override fun onWebRtcAudioRecordStartError(c: JavaAudioDeviceModule.AudioRecordStartErrorCode?, m: String?) = bad("start", m)
                    override fun onWebRtcAudioRecordError(m: String?) = bad("read", m)
                })
                .createAudioDeviceModule()
            PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                .createPeerConnectionFactory()
                .also { factory = it }
        }
    }

    private var iceCache: Pair<Long, List<PeerConnection.IceServer>>? = null

    /** STUN + TURN (Cloudflare) з нашого сервера; тимчасові облікові дані кешуються на 12 год. */
    /** Чи є в останньому списку TURN-ретранслятор (для журналу, якщо з'єднання не встановиться). */
    @Volatile var hasTurn = false

    // Перелік на диску (зашифрований: у ньому тимчасовий пароль ретранслятора, чинний добу): перший дзвінок після запуску чекав сервер до 5 секунд
    private val sp get() = Repo.app.getSharedPreferences("ice", Context.MODE_PRIVATE)
    private fun saved(): Pair<Long, List<PeerConnection.IceServer>>? = runCatching {
        val at = sp.getLong("at", 0L); if (System.currentTimeMillis() - at > 12 * 3600_000L) return null
        at to parse(JSONArray(String(Crypto.ksOpen(sp.getString("v", null) ?: return null))))
    }.getOrNull()
    private fun turnIn(l: List<PeerConnection.IceServer>) = l.any { s -> s.urls.any { it.startsWith("turn") } }
    private val fetching = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Оновити перелік наперед (дзвонять нам, або збережений старіший за 3 години) — без очікування. */
    fun freshenIce() {
        val at = iceCache?.first ?: sp.getLong("at", 0L)
        if (System.currentTimeMillis() - at < 3 * 3600_000L && hasTurn || !fetching.compareAndSet(false, true)) return
        Repo.scope.launch { try { fetchIce()?.let { if (turnIn(it)) { hasTurn = true; iceCache = System.currentTimeMillis() to it } } } finally { fetching.set(false) } }
    }

    suspend fun iceServers(): List<PeerConnection.IceServer> = withContext(Dispatchers.IO) {
        // кешуємо ЛИШЕ повний список із TURN: без ретранслятора телефони в мобільних мережах не з'єднуються,
        // тож «порожній» запасний варіант не запам'ятовуємо (раніше він «залипав» на 12 годин)
        iceCache?.let { (t, v) -> if (System.currentTimeMillis() - t < (if (hasTurn) 6 * 3600_000L else 90_000L)) return@withContext v }
        saved()?.takeIf { turnIn(it.second) }?.let { hasTurn = true; iceCache = it; freshenIce(); return@withContext it.second }
        val fallback = listOf(PeerConnection.IceServer.builder(listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")).createIceServer())
        val got = fetchIce()   // одна швидка спроба: дзвінок не має чекати
        val list = got ?: fallback
        hasTurn = turnIn(list)
        iceCache = System.currentTimeMillis() to list   // без TURN — лише на 90 с (див. вище)
        if (!hasTurn) freshenIce()   // дзвінок не чекає, а перелік докачуємо поруч: передзвонять — ретранслятор уже буде (31.12.2026)
        if (!hasTurn) Repo.logError("ice", ua.dvoie.chat.data.Tech(L("немає TURN-ретранслятора: ") + (if (got == null) L("сервер не відповів") else L("сервер віддав лише STUN"))))
        list
    }

    private suspend fun fetchIce(): List<PeerConnection.IceServer>? = run {
        val fallback: List<PeerConnection.IceServer>? = null
        runCatching {
            val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return@runCatching fallback
            val token = user.getIdToken(false).await().token
            val c = URL("${ua.dvoie.chat.DvoieApp.functions}/iceServers").openConnection() as HttpURLConnection
            c.connectTimeout = 4000; c.readTimeout = 5000
            c.setRequestProperty("Authorization", "Bearer $token")
            val arr = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("iceServers")
            parse(arr).also { l -> if (turnIn(l)) sp.edit().putString("v", Crypto.ksSeal(arr.toString().toByteArray())).putLong("at", System.currentTimeMillis()).apply() }
        }.getOrDefault(fallback)
    }
    private fun parse(arr: JSONArray) = (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val urlsJ = o.get("urls")
        val urls = if (urlsJ is JSONArray) (0 until urlsJ.length()).map { urlsJ.getString(it) } else listOf(urlsJ.toString())
        val b = PeerConnection.IceServer.builder(urls)
        if (o.has("username")) b.setUsername(o.getString("username")).setPassword(o.getString("credential"))
        b.createIceServer()
    }
}

internal suspend fun PeerConnection.awaitSdp(create: (SdpObserver) -> Unit): SessionDescription =
    suspendCancellableCoroutine { cont ->
        create(object : SdpObserver {
            override fun onCreateSuccess(s: SessionDescription) { if (cont.isActive) cont.resume(s) }
            override fun onSetSuccess() {}
            override fun onCreateFailure(e: String?) { if (cont.isActive) cont.resumeWithException(IllegalStateException(e)) }
            override fun onSetFailure(e: String?) {}
        })
    }

internal suspend fun PeerConnection.awaitSet(set: (SdpObserver) -> Unit) =
    suspendCancellableCoroutine { cont ->
        set(object : SdpObserver {
            override fun onCreateSuccess(s: SessionDescription?) {}
            override fun onSetSuccess() { if (cont.isActive) cont.resume(Unit) }
            override fun onCreateFailure(e: String?) {}
            override fun onSetFailure(e: String?) { if (cont.isActive) cont.resumeWithException(IllegalStateException(e)) }
        })
    }

/** Одна розмова. */
class CallSession(
    private val ctx: Context,
    val chatId: String,
    val peerUid: String,
    val callId: String,
    val video: Boolean,
    val outgoing: Boolean,
    /** Лише для тестів: куди йдуть сигнали замість бази (два з'єднання в одному застосунку — VideoSwitchTest). */
    private val wire: (suspend (String, JSONObject) -> Unit)? = null,
) {
    private suspend fun signal(kind: String, j: JSONObject) =
        wire?.invoke(kind, j) ?: CallManager.send(chatId, peerUid, kind, callId, video, j)

    enum class Phase { Ringing, Connecting, Active, Ended }

    val phase = MutableStateFlow(if (outgoing) Phase.Ringing else Phase.Connecting)
    /** Від «Прийняти» (у того, хто дзвонив, — від відповіді): стільки людина слухає тишу до першого слова. */
    private var talkFrom = if (outgoing) 0L else android.os.SystemClock.elapsedRealtime()
    val startedAt = MutableStateFlow(0L)
    val remoteVideo = MutableStateFlow<VideoTrack?>(null)
    val muted = MutableStateFlow(false)
    val cameraOn = MutableStateFlow(video)
    val speaker = MutableStateFlow(video)
    /** Назва підключених навушників (Bluetooth / дротові), якщо є — звук іде в них. */
    val headset = MutableStateFlow<String?>(null)
    val frontCamera = MutableStateFlow(true)
    /** Чи показує відео співрозмовник (він сам каже про це сигналом: вимкнена камера інакше лишила б завмерлий кадр). */
    val remoteCamera = MutableStateFlow(video)
    /** Показуємо співрозмовникові свій екран (замість камери: відеоканал один). */
    val sharing = MutableStateFlow(false)
    /** Співрозмовник показує екран, а не камеру: картинку не обрізаємо. */
    val remoteScreen = MutableStateFlow(false)
    /** Коротке пояснення на екрані дзвінка («у співрозмовника стара версія…»). */
    val notice = MutableStateFlow<String?>(null)
    /** Зв'язок урвався посеред розмови, відновлюємо. */
    val weak = MutableStateFlow(false)
    var endReason: String = ""

    private val scope = ua.dvoie.chat.data.safeScope("call", Dispatchers.Main)
    /** Відеоканал: є одразу у відеодзвінку, у голосовому — з'являється після першого «Увімк. відео». */
    @Volatile private var videoTx: RtpTransceiver? = null
    private var videoReady = video
    private var everVideo = video
    private val nego = kotlinx.coroutines.sync.Mutex()
    private var videoWait: Job? = null
    private var camSeq = 0
    private var camSeen = 0
    private var pc: PeerConnection? = null
    private var audioTrack: AudioTrack? = null
    private var micTx: org.webrtc.RtpSender? = null
    private val micEar: (Boolean) -> Unit = { ok -> scope.launch { mic(ok) } }
    private val micGate = Any(); private var micTries = 0; private var micOkAt = 0L
    /** Мікрофон тримає інший застосунок, і нас не чути. Кажемо про це: інакше людина говорила б у порожнечу. */
    val micDead = MutableStateFlow(false)

    /**
     * Android відмовив мікрофону на старті розмови чи забрав його посередині (диктофон, асистент, перезапуск звукової служби). Раніше другої спроби не було, і людину
     * не чули аж до кінця дзвінка (знайшов сценарій 92, 25.12.2026; є і в 2.23.1). Та сама доріжка знімається з передавача й стає назад — запис починається з нуля.
     */
    private fun mic(ok: Boolean) {
        if (ending.get()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (ok) { micOkAt = now; micDead.value = false; return }
        if (micOkAt > 0 && now - micOkAt > 5_000) micTries = 0   // до того добре працював — рахуємо спочатку
        micOkAt = 0L; val n = micTries++; if (n >= 2) micDead.value = true
        scope.launch(Dispatchers.Default) {
            delay(if (n < 4) 300L shl n else 5_000L)
            synchronized(micGate) { if (!ending.get()) runCatching { micTx?.let { it.setTrack(null, false); it.setTrack(audioTrack, false) } }.onFailure { Repo.logError("mic-again", it) } }
        }
    }
    var localVideo: VideoTrack? = null
        private set
    private var videoSource: VideoSource? = null
    private var capturer: VideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private val pendingIce = Collections.synchronizedList(mutableListOf<IceCandidate>())
    @Volatile private var remoteSet = false
    private var ringTimeout: Job? = null
    private var connectTimeout: Job? = null
    /** Діагностика з'єднання: типи кандидатів (host — локальна мережа, srflx — зовнішня адреса, relay — ретранслятор TURN). */
    private val localTypes = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val remoteTypes = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private fun typeOf(sdp: String) = Regex(""" typ (\w+)""").find(sdp)?.groupValues?.get(1) ?: "?"
    fun diagnosis(): String = L("свої: ") + localTypes.entries.joinToString { "${it.key}=${it.value}" }.ifEmpty { L("немає") } +
        L("; співрозмовника: ") + remoteTypes.entries.joinToString { "${it.key}=${it.value}" }.ifEmpty { L("немає") } + L("; TURN у списку: {0}", Rtc.hasTurn)
    /** Чому не з'єдналось — людською мовою (для екрана дзвінка). */
    val failHint: String get() = when {
        !Rtc.hasTurn || localTypes["relay"] == null -> L("немає сервера-ретранслятора")
        remoteTypes.isEmpty() -> L("не дійшли дані від співрозмовника")
        else -> L("мережа блокує з'єднання")
    }

    /** Після «відповіли» даємо 25 с на з'єднання — інакше чесно завершуємо з діагностикою (а не висимо на «З'єднання…»). */
    private fun armConnectTimeout() {
        connectTimeout?.cancel()
        connectTimeout = scope.launch {
            delay(25_000)
            if (phase.value != Phase.Active && phase.value != Phase.Ended) {
                ua.dvoie.chat.data.Metrics.count("call_failed")
                Repo.logError("call-ice", ua.dvoie.chat.data.Tech(L("не з'єдналось за 25 с (") + diagnosis() + L(", вихідний: {0}, відео: {1})", outgoing, video)))
                hangup("failed")
            }
        }
    }
    /** Лише для сценаріїв: на емуляторі мікрофон один на обох співрозмовників, і той, кого не перевіряють, має його відпустити. */
    internal fun quietMic() { synchronized(micGate) { if (!ending.get()) runCatching { pc?.setAudioRecording(false) } } }
    private var disconnectJob: Job? = null
    private val am = ctx.getSystemService(AudioManager::class.java)

    private suspend fun createPc() {
        // Рідна бібліотека WebRTC вантажиться 0,2–0,5 с — не в потоці екрана (дзвінок починався із завмирання) і водночас із переліком серверів
        val (f, ice) = kotlinx.coroutines.coroutineScope {
            val fac = async(Dispatchers.Default) { Rtc.factory(ctx) }; val list = async { Rtc.iceServers() }
            fac.await() to list.await()
        }
        val cfg = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
        if (ending.get()) return // Поки чекали на TURN, могли покласти слухавку.
        pc = f.createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate) {
                localTypes.merge(typeOf(c.sdp), 1, Int::plus)
                scope.launch {
                    if (ending.get()) return@launch
                    signal("ice", JSONObject().put("mid", c.sdpMid).put("idx", c.sdpMLineIndex).put("c", c.sdp))
                }
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(s: MediaStream?) {}
            override fun onRemoveStream(s: MediaStream?) {}
            override fun onDataChannel(d: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onTrack(t: RtpTransceiver) {
                val v = t.receiver.track() as? VideoTrack ?: return
                if (videoTx == null) videoTx = t   // одразу, не через scope: потрібен ще до відповіді на пропозицію
                scope.launch { remoteVideo.value = v }
            }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
                scope.launch {
                    if (ending.get()) return@launch
                    when (s) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            disconnectJob?.cancel(); disconnectJob = null; if (weak.value) ua.dvoie.chat.data.Metrics.tally("call_rescued"); weak.value = false
                            if (phase.value != Phase.Active) {
                                phase.value = Phase.Active
                                startedAt.value = System.currentTimeMillis()
                                CallTones.stop()
                                runCatching { CallTones.connected() }
                                ua.dvoie.chat.data.Metrics.count(if (video) "call_video_ok" else "call_audio_ok"); ua.dvoie.chat.data.Metrics.first("call"); listen()
                                if (talkFrom > 0) ua.dvoie.chat.data.Metrics.time("call_connect", android.os.SystemClock.elapsedRealtime() - talkFrom)
                            }
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED -> rescue(soon = false)
                        PeerConnection.PeerConnectionState.FAILED -> {
                            if (phase.value == Phase.Active) {
                                rescue(soon = true)
                                return@launch
                            }
                            ua.dvoie.chat.data.Metrics.count("call_failed")
                            Repo.logError("call-ice", ua.dvoie.chat.data.Tech(L("з'єднання не встановилось (") + diagnosis() + L(", вихідний: {0}, відео: {1})", outgoing, video)))
                            hangup("failed")
                        }
                        else -> {}
                    }
                }
            }
        }) ?: error(L("PeerConnection не створено"))

        pc!!.setAudioRecording(true)   // рація вимикає запис для всіх з'єднань (RadioLink)
        val audioSrc = f.createAudioSource(MediaConstraints())
        Rtc.onMic = micEar
        audioTrack = f.createAudioTrack("a0", audioSrc).also { micTx = pc!!.addTrack(it, listOf("s0")) }
        // без дозволу на камеру вона й не ввімкнена: інакше кнопка казала «Вимк. відео», а співрозмовник чекав на картинку, якої немає
        if (video) openCamera(f).let { if (it != null) pc!!.addTrack(it, listOf("s0")) else cameraOn.value = false }
        setupAudio()
    }

    /**
     * Зв'язок урвався посеред розмови: ліфт, метро, перехід з Wi‑Fi на мобільний. Раніше за 12 с дзвінок просто закінчувався. Тепер кажемо, що відновлюємо,
     * і шукаємо новий шлях (ICE restart) — тією самою пропозицією, що й для відео, тож її розуміють і старі версії. 40 секунд — і лише тоді «втрачено».
     */
    private fun rescue(soon: Boolean) {
        if (phase.value != Phase.Active) return
        if (disconnectJob?.isActive == true) { if (soon) scope.launch { again() }; return }
        disconnectJob = scope.launch {
            delay(1_500); weak.value = true   // мить тиші — ще не обрив
            ua.dvoie.chat.data.Metrics.count("call_rescue")
            if (!soon) delay(1_500)
            repeat(4) { again(); delay(9_000) }
            hangup("lost")
        }
    }
    private suspend fun again() { if (ending.get() || phase.value != Phase.Active) return; if (outgoing) runCatching { offerVideo(restart = true) }.onFailure { Repo.logError("call-restart", it) } else sendVideo("vagain") }

    private fun openCamera(f: PeerConnectionFactory): VideoTrack? {
        // Debug на локальному сервері: замість камери емулятора — кліп files/cam.y4m (docs/TESTING.md → «Два емулятори»)
        val clip = java.io.File(ctx.filesDir, "cam.y4m").takeIf { ua.dvoie.chat.BuildConfig.DEBUG && ua.dvoie.chat.DvoieApp.emu && it.exists() }
        // на відеодзвінок відповіли без дозволу на камеру — говоримо голосом
        if (clip == null && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val cap: VideoCapturer = if (clip != null) FileVideoCapturer(clip.path) else {
            val en = Camera2Enumerator(ctx)
            val name = en.deviceNames.firstOrNull { en.isFrontFacing(it) } ?: en.deviceNames.firstOrNull() ?: return null
            en.createCapturer(name, null)
        }
        val helper = SurfaceTextureHelper.create("DvoieCapture", Rtc.egl.eglBaseContext)
        val src = f.createVideoSource(false)
        cap.initialize(helper, ctx, src.capturerObserver)
        cap.startCapture(1280, 720, 30)
        capturer = cap; surfaceHelper = helper; videoSource = src
        return f.createVideoTrack("v0", src).also { localVideo = it }
    }

    // ---------------- Відео посеред розмови ----------------
    // Кожен вмикає лише СВОЮ камеру; чужу ввімкнути не можна. Відеоканал узгоджується один раз за дзвінок, і пропозицію
    // («reoffer») завжди робить той, хто дзвонив: другий просить його сигналом «vneed» — так пропозиції не стикаються.
    // Далі камера вмикається й вимикається без переговорів, а «cam» каже співрозмовникові, показувати відео чи аватар.

    /** Увімкнути чи вимкнути свою камеру. Дозвіл на камеру вже має бути. */
    fun setCamera(on: Boolean) {
        if (ending.get() || cameraOn.value == on || (!videoReady && phase.value != Phase.Active)) return
        if (on) stopScreen(cameraBack = false)
        notice.value = null
        if (on) {
            CallService.start(ctx, true)   // служба з типом «камера» — до самої камери
            val ok = runCatching {
                if (localVideo == null) openCamera(Rtc.factory(ctx)) != null else { capturer?.startCapture(1280, 720, 30); true }
            }.onFailure { Repo.logError("call-camera", it) }.getOrDefault(false)
            if (!ok) { CallService.start(ctx, false); notice.value = L("Камера недоступна"); return }
            everVideo = true
            // на відео телефон тримають перед собою, а не біля вуха
            if (!speaker.value && findHeadset() == null) { speaker.value = true; applySpeaker(true) }
        } else {
            runCatching { capturer?.stopCapture() }
            CallService.start(ctx, false)
        }
        localVideo?.setEnabled(on)
        cameraOn.value = on
        if (on) announce() else if (videoReady) sendVideo("cam") else videoWait?.cancel()
    }

    /** Своє відео (камера чи екран) готове — показати співрозмовникові. */
    private fun announce() {
        if (!videoReady) { requestVideo(); return }
        attachVideo()
        // на відеодзвінок відповіли без камери: канал узгоджено лише в один бік, без нових переговорів наше відео не піде
        if (videoTx?.currentDirection.let { it == RtpTransceiver.RtpTransceiverDirection.SEND_RECV || it == RtpTransceiver.RtpTransceiverDirection.SEND_ONLY }) sendVideo("cam")
        else scope.launch { again() }
    }

    // ---------------- Показ екрана ----------------
    // Той самий відеоканал і ті самі сигнали, що й для камери, лише з позначкою «scr»: стара версія Dvoie теж бачить екран, просто обрізаним по краях.

    private var screen: ScreenCapture? = null
    private var consent: Intent? = null
    private var cameraBefore = false

    /** Людина погодилась у системному вікні. Спершу служба дзвінка має дістати тип «показ екрана», тоді [screenGo]. */
    fun shareScreen(ok: Intent) {
        if (ending.get() || phase.value != Phase.Active || sharing.value) return
        consent = ok; notice.value = null
        CallService.start(ctx, cameraOn.value, screen = true)
    }

    /** Служба готова (або ні) — захоплюємо екран. Головний потік. */
    internal fun screenGo(ok: Boolean) {
        val c = consent ?: return; consent = null
        if (ending.get() || sharing.value) return
        val s = if (!ok) null else runCatching { ScreenCapture(ctx, Rtc.factory(ctx), c) { scope.launch { stopScreen() } } }.onFailure { Repo.logError("call-screen", it) }.getOrNull()
        if (s == null) { CallService.retype(cameraOn.value, false); notice.value = L("Не вдалося показати екран"); return }
        cameraBefore = cameraOn.value
        if (cameraBefore) { runCatching { capturer?.stopCapture() }; localVideo?.setEnabled(false); cameraOn.value = false }
        screen = s; sharing.value = true; everVideo = true
        ua.dvoie.chat.data.Metrics.count("call_screen")
        // телефон не біля вуха: людина гортає екран
        if (!speaker.value && findHeadset() == null) { speaker.value = true; applySpeaker(true) }
        announce()
    }

    /** Досить показувати. [cameraBack] — повернути камеру, якщо до показу вона була ввімкнена (лише на видноті: з фону Android камеру не дає, та й людина не чекає). */
    fun stopScreen(cameraBack: Boolean = true) {
        val s = screen ?: return; screen = null
        sharing.value = false
        runCatching { videoTx?.sender?.setTrack(localVideo, false) }
        s.close()
        if (ending.get()) return
        CallService.retype(false, false)
        if (cameraBack && cameraBefore && Repo.foreground) setCamera(true)
        if (cameraOn.value) return   // камера повернулась і вже сказала про себе; не повернулась — кажемо, що показувати нічого
        if (videoReady) sendVideo("cam") else videoWait?.cancel()
    }

    private fun attachVideo() {
        val t = videoTx ?: return
        t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
        t.sender.setStreams(listOf("s0"))
        (screen?.track ?: localVideo)?.let { t.sender.setTrack(it, false) }
    }

    private fun sendVideo(kind: String, sdp: String? = null) {
        val j = JSONObject().put("cam", cameraOn.value || sharing.value).put("scr", sharing.value).put("n", ++camSeq)
        if (sdp != null) j.put("sdp", sdp)
        scope.launch { signal(kind, j) }
    }

    private fun requestVideo() {
        videoWait?.cancel()
        videoWait = scope.launch {
            delay(15_000)
            if (videoReady || ending.get()) return@launch
            // стара версія Dvoie таких сигналів не знає — чесно повертаємось до голосу
            setCamera(false); stopScreen(cameraBack = false)
            notice.value = L("Не вдалося ввімкнути відео: у співрозмовника застаріла версія Dvoie або нестабільний зв'язок")
        }
        if (outgoing) scope.launch { offerVideo() } else sendVideo("vneed")
    }

    /** Лише той, хто дзвонив: додати до розмови відеоканал. */
    private suspend fun offerVideo(restart: Boolean = false) = nego.withLock {
        val p = pc ?: return@withLock
        if (ending.get() || videoReady && !restart || phase.value != Phase.Active) return@withLock
        // Минула пропозиція ще без відповіді — шлемо її ж удруге, а не відкликаємо: нова після відкликання дістає інший номер відеодоріжки, і співрозмовник, який
        // уже відповів на першу, відхиляє всі наступні. Голосова розмова після обриву через це здебільшого не відновлювалась (24.12.2026). Адреси нової мережі
        // додаються до тієї самої пропозиції (GATHER_CONTINUALLY)
        if (p.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) { p.localDescription?.let { attachVideo(); sendVideo("reoffer", it.description) }; return@withLock }
        if (videoTx == null) videoTx = p.transceivers.firstOrNull { it.mediaType == org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO } ?: p.addTransceiver(org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("s0")))
        attachVideo()
        val offer = p.awaitSdp { p.createOffer(it, MediaConstraints().apply { if (restart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }) }
        if (ending.get()) return@withLock
        p.awaitSet { p.setLocalDescription(it, offer) }
        if (!ending.get()) sendVideo("reoffer", offer.description)
    }

    /** Сигнали про відео від співрозмовника. */
    suspend fun onVideoSignal(kind: String, j: JSONObject) {
        if (ending.get() || phase.value != Phase.Active) return
        when (kind) {
            "vneed" -> if (outgoing) offerVideo()
            "vagain" -> { if (outgoing) offerVideo(restart = true); return }   // лише про зв'язок: стан камери тут ні до чого
            "reoffer" -> if (!outgoing) nego.withLock {
                val p = pc ?: return@withLock
                p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, j.getString("sdp"))) }
                if (ending.get()) return@withLock
                attachVideo()
                val answer = p.awaitSdp { p.createAnswer(it, MediaConstraints()) }
                if (ending.get()) return@withLock
                p.awaitSet { p.setLocalDescription(it, answer) }
                if (ending.get()) return@withLock
                videoIsReady()
                sendVideo("reanswer", answer.description)
            }
            "reanswer" -> if (outgoing) nego.withLock {
                val p = pc ?: return@withLock
                if (p.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return@withLock
                p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, j.getString("sdp"))) }
                if (ending.get()) return@withLock
                videoIsReady()
                // поки йшли переговори, камеру могли ввімкнути чи вимкнути
                if (cameraOn.value || sharing.value) attachVideo()
                sendVideo("cam")
            }
        }
        // сигнали можуть прийти не по черзі — старіший за вже побачений не вмикає чужу камеру знову
        val n = j.optInt("n")
        if (!ending.get() && n > camSeen) {
            camSeen = n
            remoteCamera.value = j.optBoolean("cam")
            remoteScreen.value = remoteCamera.value && j.optBoolean("scr")
            if (remoteCamera.value) everVideo = true
        }
    }

    private fun videoIsReady() { videoReady = true; videoWait?.cancel(); notice.value = null }

    /** Навушники в порядку пріоритету: Bluetooth (звичайні й LE), дротові, USB. */
    private val headsetTypes = buildList {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= 31) { add(AudioDeviceInfo.TYPE_BLE_HEADSET); add(AudioDeviceInfo.TYPE_BLE_SPEAKER) }
        add(AudioDeviceInfo.TYPE_WIRED_HEADSET); add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        add(AudioDeviceInfo.TYPE_USB_HEADSET)
    }
    private var scoOn = false

    /** Підключили чи від'єднали навушники посеред дзвінка — одразу перемикаємо звук. */
    private val deviceCb = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { applySpeaker(speaker.value, headsetChanged = true) }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { applySpeaker(speaker.value, headsetChanged = true) }
    }

    private var focus: android.media.AudioFocusRequest? = null
    private fun setupAudio() {
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        // Режим зв'язку чужу музику не спиняє — лише аудіофокус; своє голосове чи кружечок спиняємо самі
        runCatching { ua.dvoie.chat.media.AudioPlayer.pause() }; runCatching { ua.dvoie.chat.media.RoundPlayer.stop() }
        focus = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { }.build().also { runCatching { am.requestAudioFocus(it) } }
        runCatching { am.registerAudioDeviceCallback(deviceCb, android.os.Handler(android.os.Looper.getMainLooper())) }
        // Є навушники — за замовчуванням говоримо в них, навіть у відеодзвінку
        if (findHeadset() != null) speaker.value = false
        applySpeaker(speaker.value)
    }

    private fun findHeadset(): AudioDeviceInfo? {
        val devs = if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices
            else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        return headsetTypes.firstNotNullOfOrNull { t -> devs.firstOrNull { it.type == t } }
    }

    /**
     * Куди йде звук: «Динамік» — гучний динамік; інакше навушники (якщо підключені), а без них — розмовний динамік біля вуха.
     */
    private fun applySpeaker(on: Boolean, headsetChanged: Boolean = false): Unit = runCatching<Unit> {
        val hs = findHeadset()
        headset.value = hs?.let { d -> d.productName?.toString()?.takeIf { it.isNotBlank() } ?: L("Навушники") }
        // щойно підключили навушники — звук у них, навіть якщо був увімкнений гучний динамік
        if (headsetChanged && hs != null && on) { speaker.value = false; applySpeaker(false); return@runCatching }
        if (Build.VERSION.SDK_INT >= 31) {
            val target = when {
                on -> am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                hs != null -> hs
                else -> am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            }
            target?.let { am.setCommunicationDevice(it) }
        } else {
            @Suppress("DEPRECATION")
            run {
                val bt = hs?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                if (!on && bt) {
                    if (!scoOn) { am.startBluetoothSco(); scoOn = true }
                    am.isBluetoothScoOn = true
                } else if (scoOn) {
                    am.isBluetoothScoOn = false; am.stopBluetoothSco(); scoOn = false
                }
                am.isSpeakerphoneOn = on
            }
        }
    }.let { }


    suspend fun startOutgoing() {
        createPc()
        val p = pc ?: return
        val c = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", video.toString()))
        }
        val offer = p.awaitSdp { p.createOffer(it, c) }
        if (ending.get()) return
        p.awaitSet { p.setLocalDescription(it, offer) }
        if (ending.get()) return
        // Навіть запис сигналу може зависнути без мережі. Таймер не має чекати на Firestore.
        ringTimeout = scope.launch { delay(45_000); if (phase.value == Phase.Ringing) hangup("timeout") }
        signal("offer", JSONObject().put("sdp", offer.description))
        if (phase.value != Phase.Ringing || ending.get()) return
        CallTones.ringback()
    }

    suspend fun acceptIncoming(offerSdp: String, earlyIce: List<IceCandidate>) {
        createPc()
        val p = pc ?: return
        armConnectTimeout()
        p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offerSdp)) }
        remoteSet = true
        if (ending.get()) return
        earlyIce.forEach { remoteTypes.merge(typeOf(it.sdp), 1, Int::plus); p.addIceCandidate(it) }
        flushIce()
        val answer = p.awaitSdp { p.createAnswer(it, MediaConstraints()) }
        if (ending.get()) return
        p.awaitSet { p.setLocalDescription(it, answer) }
        if (ending.get()) return
        signal("answer", JSONObject().put("sdp", answer.description))
    }

    suspend fun onAnswer(sdp: String) {
        val p = pc ?: return
        if (ending.get() || !outgoing || phase.value != Phase.Ringing) return
        ringTimeout?.cancel()
        CallTones.stop()
        phase.value = Phase.Connecting; talkFrom = android.os.SystemClock.elapsedRealtime()
        armConnectTimeout()
        try {
            p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, sdp)) }
        } catch (e: Exception) {
            if (!ending.get()) hangup("failed")
            throw e
        }
        if (ending.get()) return
        remoteSet = true
        flushIce()
    }

    fun onIce(c: IceCandidate) {
        remoteTypes.merge(typeOf(c.sdp), 1, Int::plus)
        val p = pc
        if (p != null && remoteSet) p.addIceCandidate(c) else pendingIce.add(c)
    }

    private fun flushIce() {
        val p = pc ?: return
        synchronized(pendingIce) { pendingIce.forEach { p.addIceCandidate(it) }; pendingIce.clear() }
    }

    fun toggleMute() { muted.value = !muted.value; audioTrack?.setEnabled(!muted.value) }
    fun toggleSpeaker() { speaker.value = !speaker.value; applySpeaker(speaker.value) }
    fun switchCamera() { (capturer as? CameraVideoCapturer)?.switchCamera(null); frontCamera.value = !frontCamera.value }

    /** Раз на чотири секунди питаємо WebRTC, як чути (рідше — і кінець розмови, саме коли зв'язок падає, у звіт не потрапляв). Під тим самим замком, що й dispose(): звернення до знищеного з'єднання валить застосунок. */
    private val quality = ua.dvoie.chat.data.CallQuality()
    private fun listen() { if (ua.dvoie.chat.data.Metrics.enabled.value) scope.launch { while (phase.value == Phase.Active) { delay(4_000); synchronized(micGate) {
        if (!ending.get() && ua.dvoie.chat.data.Metrics.enabled.value) runCatching { pc?.getStats { r -> quality.take(r.statsMap.values.map { Triple(it.id, it.type, it.members) }) } } } } } }

    /** Завершити дзвінок (reason: hangup, declined, busy, timeout, lost, failed, remote). */
    private val ending = java.util.concurrent.atomic.AtomicBoolean(false)

    fun hangup(reason: String, notifyPeer: Boolean = reason != "remote" && reason != "declined_remote" && reason != "busy_remote") {
        // Уже завершено — але переконуємось, що менеджер про це знає (інакше «завислий» дзвінок блокує всі наступні)
        if (phase.value == Phase.Ended) { CallManager.onSessionEnded(this); return }
        // Кнопка, сповіщення й сигнал від співрозмовника (інший потік) можуть прийти одночасно — завершуємо рівно раз,
        // інакше подвійне dispose() у WebRTC валить застосунок нативно.
        if (!ending.compareAndSet(false, true)) return
        try {
            endReason = reason
            val wasActive = phase.value == Phase.Active
            val duration = if (startedAt.value > 0) System.currentTimeMillis() - startedAt.value else 0L
            phase.value = Phase.Ended
            if (wasActive) { ua.dvoie.chat.data.Metrics.tally("call_min", duration / 60_000 + 1); if (reason == "lost") ua.dvoie.chat.data.Metrics.tally("call_lost"); quality.report() }
            ringTimeout?.cancel(); disconnectJob?.cancel(); connectTimeout?.cancel(); videoWait?.cancel()
            CallTones.stop()
            // короткий сигнал: «зайнято» або «завершено» (у тому ж пристрої, де йшла розмова)
            runCatching { if (reason == "busy_remote") CallTones.busy() else if ((wasActive || outgoing) && reason != "crossed") CallTones.end() }
            if (notifyPeer) Repo.scope.launch { runCatching { signal("hangup", JSONObject().put("r", reason)) } }
            // Запис у чаті робить той, хто дзвонив.
            if (outgoing && wire == null && reason != "crossed") runCatching { Repo.sendCallLog(chatId, everVideo, duration, answered = wasActive) }
            runCatching { capturer?.stopCapture() }
            // спершу з'єднання (воно тримає доріжки), потім джерела — інакше WebRTC може впасти
            if (Rtc.onMic === micEar) Rtc.onMic = null   // дзвонили одне одному водночас — новий дзвінок уже слухає своє
            synchronized(micGate) { runCatching { pc?.dispose() }; pc = null; micTx = null }
            sharing.value = false; screen?.let { runCatching { it.close() } }; screen = null
            runCatching { capturer?.dispose() }; runCatching { videoSource?.dispose() }; runCatching { surfaceHelper?.dispose() }
            runCatching { am.unregisterAudioDeviceCallback(deviceCb) }
            @Suppress("DEPRECATION")
            if (scoOn) runCatching { am.isBluetoothScoOn = false; am.stopBluetoothSco(); scoOn = false }
            // гудок «завершено» ще звучить — режим зв'язку знімаємо трохи пізніше
            Repo.scope.launch(Dispatchers.Main) {
                kotlinx.coroutines.delay(700)
                focus?.let { runCatching { am.abandonAudioFocusRequest(it) } }; focus = null   // музика грає далі
                if (CallManager.session.value == null && !Radio.live) {
                    runCatching { am.mode = AudioManager.MODE_NORMAL }
                    if (Build.VERSION.SDK_INT >= 31) runCatching { am.clearCommunicationDevice() }
                }
            }
        } catch (e: Exception) {
            Repo.logError("call-hangup", e)
        } finally {
            CallManager.onSessionEnded(this)
        }
    }
}

/** Керування дзвінками: вхідні, вихідні, сигналізація (зашифрована, як і повідомлення). */
object CallManager {
    data class Incoming(
        val chatId: String, val callId: String, val peerUid: String, val video: Boolean, val sdp: String,
        val receivedAt: Long = System.currentTimeMillis(),
    )

    private val _incoming = MutableStateFlow<Incoming?>(null)
    val incoming = _incoming.asStateFlow()
    private val _session = MutableStateFlow<CallSession?>(null)
    val session = _session.asStateFlow()
    /** Зараз показуємо співрозмовникові свій екран. */
    val sharing: Boolean get() = _session.value?.sharing?.value == true
    /** Іде дзвінок або хтось дзвонить. */
    val busy: Boolean get() = _session.value != null || _incoming.value != null
    // Кандидати можуть прийти раніше за пропозицію або вже після відбою.
    private val earlyIce = LinkedHashMap<String, MutableList<IceCandidate>>()
    private val handled = Collections.synchronizedSet(mutableSetOf<String>())
    private val listeners = mutableMapOf<String, ListenerRegistration>()   // guard:race-map лише під synchronized(listeners)
    private lateinit var app: Context

    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun aad(chatId: String, from: String, to: String, id: String) = "$chatId|sig|$from|$to|$id".toByteArray()

    suspend fun send(chatId: String, peer: String, kind: String, callId: String, video: Boolean, payload: JSONObject) {
        val me = Repo.uid ?: return
        val chat = Repo.dao.chat(chatId) ?: return
        if (ua.dvoie.chat.data.Trust.blocked(peer)) return   // новий ключ ще не підтверджено
        val ref = Firebase.firestore.collection("chats").document(chatId).collection("signals").document()
        val s = Crypto.seal(payload.toString().toByteArray(), Crypto.b64d(chat.peerKey), aad(chatId, me, peer, ref.id))
        runCatching {
            ref.set(
                mapOf(
                    "from" to me, "to" to peer, "kind" to kind, "callId" to callId, "video" to video,
                    "ts" to FieldValue.serverTimestamp(), "eph" to s.eph, "iv" to s.iv, "ct" to s.ct,
                )
            ).await()
        }.onFailure { Log.w(TAG, "send $kind", it) }
    }

    /** Слухаємо сигнали в кожному чаті, поки застосунок на екрані; у фоні про дзвінок каже пуш — і слухаємо лише той чат. */
    private val listenRetries = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var listenGen = 0   // після stopListening відкладені повтори вже не вмикають слухачів

    fun listen(chatId: String) {
        val me = Repo.uid ?: return
        synchronized(listeners) {
            if (chatId in listeners) return
            listeners[chatId] = Firebase.firestore.collection("chats").document(chatId).collection("signals")
                .whereEqualTo("to", me)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        // Щойно створений чат: його документ ще в дорозі на сервер, правило не бачить складу — Firestore
                        // закриває слухача назавжди, і дзвінки наживо в цьому чаті не ловились до перезапуску. Пробуємо ще раз.
                        synchronized(listeners) { listeners.remove(chatId) }
                        val n = (listenRetries[chatId] ?: 0) + 1
                        listenRetries[chatId] = n
                        Log.d("CallManager", "signals $chatId: повтор $n")
                        val gen = listenGen
                        if (n <= 5) Repo.scope.launch { delay(3000L * n); if (gen == listenGen && !Repo.inDecoy) listen(chatId) }
                        else Repo.logError("signals-listen", err)
                        return@addSnapshotListener
                    }
                    if (listenRetries.remove(chatId) != null) Log.d("CallManager", "signals $chatId: слухаємо")
                    snap?.documents?.forEach { d -> Repo.scope.launch { handle(chatId, d) } }
                }
        }
    }

    /** Чат поточної розмови слухаємо й далі: згорнутий дзвінок має почути «поклав слухавку» й «увімкнув відео». */
    fun stopListening() = synchronized(listeners) {
        listenGen++; listenRetries.clear()
        val keep = _session.value?.takeIf { it.phase.value != CallSession.Phase.Ended }?.chatId
        listeners.keys.filter { it != keep }.forEach { listeners.remove(it)?.remove() }
    }

    suspend fun fetchAndHandle(chatId: String, sigId: String) {
        val d = Firebase.firestore.collection("chats").document(chatId).collection("signals").document(sigId).get().await()
        if (d.exists()) handle(chatId, d)
    }

    suspend fun handle(chatId: String, d: DocumentSnapshot) {
        val me = Repo.uid ?: return
        if (!handled.add(d.id)) return
        try {
            val from = d.getString("from") ?: return
            if (ua.dvoie.chat.data.Trust.blocked(from)) return   // відповісти однаково не можна; про новий ключ уже сказано
            val kind = d.getString("kind") ?: return
            val callId = d.getString("callId") ?: return
            val video = d.getBoolean("video") ?: false
            val ts = d.getTimestamp("ts")?.toDate()?.time ?: System.currentTimeMillis()
            val chat = Repo.dao.chat(chatId) ?: return
            val j = JSONObject(String(Crypto.open(d.getString("eph")!!, d.getString("iv")!!, d.getString("ct")!!,
                Crypto.b64d(chat.peerKey), aad(chatId, from, me, d.id))))
            withContext(Dispatchers.Main) { dispatch(chatId, from, kind, callId, video, ts, j) }
        } catch (e: Exception) {
            Repo.logError("signal", e)
            // не відкрилось — можливо, людина перевстановила застосунок: звіряємо ключ із профілем і кажемо про зміну
            d.getString("from")?.let { u -> runCatching { Repo.fetchProfile(u)?.let { Repo.onPeerProfile(chatId, it) } } }
        } finally {
            runCatching { d.reference.delete() }
        }
    }

    /** Дзвінки, про які вже сказано «кінець». */
    private val over: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet<String>())

    /** Чи є дозволи для розмови — за системою, а не за відповіддю вікна: перерваний запит повертає порожню відповідь. */
    fun allowed(ctx: Context, video: Boolean = false) = (listOf(android.Manifest.permission.RECORD_AUDIO) + if (video) listOf(android.Manifest.permission.CAMERA) else emptyList())
        .all { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

    internal suspend fun dispatch(chatId: String, from: String, kind: String, callId: String, video: Boolean, ts: Long, j: JSONObject) {
        val s = _session.value
        when (kind) {
            "offer" -> {
                if (System.currentTimeMillis() - ts > 50_000) return // застарілий дзвінок
                if (callId in over) return   // «поклав слухавку» обігнало сам дзвінок (зв'язок повернувся, усе прийшло разом)
                if (ua.dvoie.chat.data.Blocks.isBlocked(from)) return   // заблокований — не дзвонить
                if (s != null && s.peerUid == from && s.callId != callId) when (s.phase.value) {
                    // Та сама людина набирає знову, а ми ще рятуємо стару розмову: у неї вона вже скінчилась (застосунок упав, сигнал загубився). Раніше чула «Зайнято»
                    CallSession.Phase.Active -> s.hangup("remote")
                    // Дзвоните одне одному тієї самої миті — обоє бачили «Зайнято». Розмова одна: лишається дзвінок того, чий uid менший, другий його просто приймає
                    CallSession.Phase.Ringing -> if (s.outgoing) {
                        val his = Incoming(chatId, callId, from, video, j.getString("sdp"))
                        if ((Repo.uid ?: "") < from) crossed = his else take(s, his)
                        return
                    }
                    else -> {}
                }
                // «завислі» стани з минулих дзвінків не мають блокувати новий
                if (s != null && s.phase.value == CallSession.Phase.Ended) _session.value = null
                _incoming.value?.let { old -> if (System.currentTimeMillis() - old.receivedAt > 60_000) { _incoming.value = null; IncomingUi.cancel(app) } }
                if (_session.value != null || _incoming.value != null) {
                    Repo.diag("callBusy", mapOf("session" to (_session.value != null), "incoming" to (_incoming.value != null)))
                    send(chatId, from, "busy", callId, video, JSONObject()); return
                }
                val inc = Incoming(chatId, callId, from, video, j.getString("sdp"))
                _incoming.value = inc
                Rtc.freshenIce(); Repo.scope.launch(Dispatchers.Default) { runCatching { Rtc.factory(app) } }   // поки дзвонить — готуємось: після «Прийняти» чути одразу
                IncomingUi.show(app, inc)
                listen(chatId)   // з фону: «поклав слухавку» й дані з'єднання — наживо, не лише пушем
                // ніхто не відповів і сигнал «поклав слухавку» загубився — прибираємо самі
                Repo.scope.launch(Dispatchers.Main) {
                    kotlinx.coroutines.delay(55_000)
                    if (_incoming.value?.callId == callId) { _incoming.value = null; IncomingUi.cancel(app) }
                    if (!busy && !Repo.synced) stopListening()
                }
            }
            "answer" -> if (s?.callId == callId) s.onAnswer(j.getString("sdp"))
            "vneed", "vagain", "reoffer", "reanswer", "cam" -> if (s?.callId == callId && s.peerUid == from) s.onVideoSignal(kind, j)
            "ice" -> {
                val c = IceCandidate(j.optString("mid"), j.optInt("idx"), j.getString("c"))
                if (s?.callId == callId) s.onIce(c)
                else if (System.currentTimeMillis() - ts <= 60_000) synchronized(earlyIce) {
                    val candidates = earlyIce.getOrPut(callId) { mutableListOf() }
                    if (candidates.size < 64) candidates.add(c)
                    if (earlyIce.size > 16) earlyIce.remove(earlyIce.keys.first())
                }
            }
            "hangup", "decline", "busy" -> {
                synchronized(over) { over += callId; if (over.size > 50) over.remove(over.first()) }
                synchronized(earlyIce) { earlyIce.remove(callId) }
                if (crossed?.callId == callId) crossed = null
                // стара версія на наш зустрічний дзвінок каже «зайнято», а сама ще дзвонить нам — приймаємо її дзвінок
                if (kind == "busy" && s?.callId == callId) crossed?.takeIf { it.peerUid == from && System.currentTimeMillis() - it.receivedAt < 40_000 }?.let { take(s, it); return }
                if (s?.callId == callId) s.hangup(if (kind == "busy") "busy_remote" else if (kind == "decline") "declined_remote" else "remote")
                if (_incoming.value?.callId == callId) {
                    _incoming.value = null
                    IncomingUi.cancel(app)
                }

            }
        }
    }

    /**
     * «Прийнято» й дані з'єднання (ICE) сервер не «штовхає» — їх ловить живе прослуховування бази. Якщо воно з якоїсь
     * причини не працює, дзвінок висів би на гудках. Тож поки дзвінок не з'єднався — самі перепитуємо базу кожні 1,5 с.
     */
    private var pollJob: kotlinx.coroutines.Job? = null
    private fun pollSignals(sess: CallSession) {
        pollJob?.cancel()
        pollJob = Repo.scope.launch {
            val me = Repo.uid ?: return@launch
            repeat(70) {
                val ph = sess.phase.value
                if (_session.value !== sess || ph == CallSession.Phase.Active || ph == CallSession.Phase.Ended) return@launch
                runCatching {
                    Firebase.firestore.collection("chats").document(sess.chatId).collection("signals")
                        .whereEqualTo("to", me).get().await().documents.forEach { d -> handle(sess.chatId, d) }
                }.onFailure { if (it.message?.contains("PERMISSION") == true) Repo.logError("signals-poll", it) }
                kotlinx.coroutines.delay(1500)
            }
        }
    }

    /** Коли почалась розмова, що триває (0 — ще з'єднуємось), і з ким; null — дзвінка немає. */
    val live get() = _session.value?.takeIf { it.phase.value != CallSession.Phase.Ended }

    fun startOutgoing(ctx: Context, chatId: String, peerUid: String, video: Boolean) {
        _session.value?.let { old -> if (old.phase.value == CallSession.Phase.Ended) _session.value = null else return }
        if (ua.dvoie.chat.data.Trust.blocked(peerUid)) {
            android.widget.Toast.makeText(ctx, L("Спершу підтвердьте новий ключ безпеки співрозмовника"), android.widget.Toast.LENGTH_LONG).show(); return
        }
        if (!allowed(ctx)) { android.widget.Toast.makeText(ctx, L("Для дзвінка потрібен доступ до мікрофона"), android.widget.Toast.LENGTH_LONG).show(); return }
        Radio.stop()   // мікрофон і звук — дзвінку
        val sess = CallSession(ctx.applicationContext, chatId, peerUid, Repo.uuid(), video, outgoing = true)
        _session.value = sess; ua.dvoie.chat.data.Trail.add("call out")
        CallService.start(ctx, video)
        Repo.scope.launch(Dispatchers.Main) {
            try { sess.startOutgoing() } catch (e: Exception) { Repo.logError("call-out", e); sess.hangup("failed") }
        }
        pollSignals(sess)
        ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun accept(ctx: Context) {
        val inc = _incoming.value ?: return
        if (!allowed(ctx)) return   // дзвінок ще дзвонить: людина може дати дозвіл і прийняти
        _incoming.value = null
        IncomingUi.cancel(ctx)
        Radio.stop()
        val sess = CallSession(ctx.applicationContext, inc.chatId, inc.peerUid, inc.callId, inc.video, outgoing = false)
        _session.value = sess; ua.dvoie.chat.data.Trail.add("call in")
        CallService.start(ctx, inc.video)
        val ice = synchronized(earlyIce) { earlyIce.remove(inc.callId) ?: mutableListOf() }
        Repo.scope.launch(Dispatchers.Main) {
            try { sess.acceptIncoming(inc.sdp, ice) } catch (e: Exception) { Repo.logError("call-in", e); sess.hangup("failed") }
        }
        pollSignals(sess)
    }

    /** Дзвінок людини, якій саме дзвонимо ми: чекає, чи прийме вона наш. */
    @Volatile private var crossed: Incoming? = null
    private fun take(mine: CallSession, his: Incoming) {
        crossed = null; mine.hangup("crossed"); ua.dvoie.chat.data.Metrics.count("call_crossed")
        _incoming.value = his; accept(app)
    }

    /** Код під примусом: сповіщення, смужка й екран розмови показують справжнє ім'я й обличчя — кладемо слухавку, як і рацію, а виклик, що дзвонить, прибираємо. */
    fun hide() {
        _session.value?.hangup("hangup")
        if (_incoming.value != null) { _incoming.value = null; IncomingUi.cancel(app) }
    }

    fun decline(ctx: Context) {
        val inc = _incoming.value ?: return
        _incoming.value = null
        IncomingUi.cancel(ctx)
        Repo.scope.launch { send(inc.chatId, inc.peerUid, "decline", inc.callId, inc.video, JSONObject()) }
    }

    /** Щойно завершений дзвінок — екран ще 3 с показує причину («Не вдалося з'єднатися: …»). */
    val lastEnded = MutableStateFlow<CallSession?>(null)

    fun onSessionEnded(s: CallSession) {
        // Запізнілий відбій не має зупинити службу вже наступного дзвінка.
        if (_session.value !== s) return
        if (s.endReason != "crossed") lastEnded.value = s
        ua.dvoie.chat.data.Trail.add("call end ${s.endReason}")
        _session.value = null; crossed = null
        pollJob?.cancel()
        CallService.stop(app)
        if (!Repo.synced) stopListening()
    }
}
