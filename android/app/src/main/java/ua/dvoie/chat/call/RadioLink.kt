package ua.dvoie.chat.call

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpTransceiver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * Живе з'єднання рації з одним телефоном (WebRTC, наскрізно зашифровано, як дзвінок). Мікрофон під'єднаний лише поки тримають
 * кнопку: поза цим доріжки у відправника немає, тож система не записує й не показує зелену крапку. Поруч — канал даних:
 * «говорю», «замовк», заряд. SDP несуть звичайні зашифровані службові повідомлення чату (Radio), сервера рація не потребує.
 */
class RadioLink(
    private val ctx: Context,
    val cid: String,
    private val mic: AudioTrack,
    private val onIce: (JSONObject) -> Unit,
    private val onUp: () -> Unit,
    private val onDown: () -> Unit,
    private val onData: (JSONObject) -> Unit,
    private val onHeard: (Heard) -> Unit = {},
) {
    @Volatile var live = false
        private set
    /** Скільки разів зв'язок переривався: сказане в цю мить могло не дійти. */
    @Volatile var glitches = 0
        private set
    val born = android.os.SystemClock.elapsedRealtime()

    private var pc: PeerConnection? = null
    private var tx: RtpTransceiver? = null
    private var data: DataChannel? = null
    private val gathered = CompletableDeferred<Unit>()
    @Volatile private var sdpSent = false
    @Volatile private var remoteSet = false
    @Volatile private var closed = false
    private val waitingIce = mutableListOf<IceCandidate>()

    @Volatile private var connected = false

    /** «На зв'язку» — лише коли відкрито й канал даних: інакше перше «говорю» (і підтвердження «почув») мовчки губилось. */
    private fun check() {
        if (closed || live || !connected || runCatching { data?.state() }.getOrNull() != DataChannel.State.OPEN) return
        live = true; onUp()
    }

    /**
     * Після кожного очікування: рацію могли вимкнути, і [close] вже знищив з'єднання. Звернення до знищеного PeerConnection — це
     * нативне падіння всього застосунку, runCatching його не ловить.
     */
    private fun alive() = check(!closed) { "closed" }

    private suspend fun create(): PeerConnection {
        val cfg = PeerConnection.RTCConfiguration(Rtc.iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_ONCE
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }
        check(!closed) { "closed" }
        val p = Rtc.factory(ctx).createPeerConnection(cfg, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {
                if (s == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit)
            }
            override fun onIceCandidate(c: IceCandidate) {   // решта вже їде в самому SDP
                if (sdpSent && !closed) onIce(JSONObject().put("mid", c.sdpMid).put("idx", c.sdpMLineIndex).put("c", c.sdp))
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(s: MediaStream?) {}
            override fun onRemoveStream(s: MediaStream?) {}
            override fun onDataChannel(d: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
                if (closed) return
                when (s) {
                    PeerConnection.PeerConnectionState.CONNECTED -> { connected = true; check() }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> { connected = false; live = false; glitches++ }   // за кілька секунд або повернеться, або FAILED
                    PeerConnection.PeerConnectionState.FAILED -> { connected = false; live = false; onDown() }
                    else -> {}
                }
            }
        }) ?: error("PeerConnection")
        pc = p
        // WebRTC вмикає мікрофон щойно з'єднається, навіть без доріжки. Рація слухає мікрофон лише під натиснутою кнопкою.
        if (!(Radio.talking && Radio.liveTalk)) p.setAudioRecording(false)
        // канал узгоджено наперед (id 0) — однаковий в обох, без окремого «onDataChannel»
        data = p.createDataChannel("radio", DataChannel.Init().apply { negotiated = true; id = 0 })?.also { d ->
            d.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(n: Long) {}
                override fun onStateChange() { check() }
                override fun onMessage(b: DataChannel.Buffer) {
                    val a = ByteArray(b.data.remaining().coerceAtMost(2000)); b.data.get(a)
                    runCatching { JSONObject(String(a)) }.getOrNull()?.let(onData)
                }
            })
        }
        return p
    }

    /** SDP разом із адресами: чекаємо на них недовго, запізнілі дошлемо окремо. */
    private suspend fun local(p: PeerConnection): String {
        withTimeoutOrNull(2_000) { gathered.await() }
        alive()
        sdpSent = true
        return p.localDescription?.description ?: error("no local sdp")
    }

    suspend fun offer(): String {
        val p = create()
        tx = p.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("r0")))
        val o = p.awaitSdp { p.createOffer(it, MediaConstraints()) }; alive()
        p.awaitSet { p.setLocalDescription(it, o) }
        return local(p)
    }

    suspend fun answer(sdp: String): String {
        val p = create()
        p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, sdp)) }
        alive(); ready(p)
        tx = p.transceivers.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }
            ?.also { it.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
        val a = p.awaitSdp { p.createAnswer(it, MediaConstraints()) }; alive()
        p.awaitSet { p.setLocalDescription(it, a) }
        return local(p)
    }

    suspend fun accept(sdp: String) {
        val p = pc ?: return
        if (closed || remoteSet) return
        p.awaitSet { p.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, sdp)) }
        if (!closed) ready(p)
    }

    private fun ready(p: PeerConnection) = synchronized(waitingIce) {
        remoteSet = true
        waitingIce.forEach { p.addIceCandidate(it) }; waitingIce.clear()
    }

    fun ice(j: JSONObject) {
        if (closed) return
        val c = IceCandidate(j.optString("mid"), j.optInt("idx"), j.optString("c"))
        synchronized(waitingIce) { if (remoteSet) pc?.addIceCandidate(c) else if (waitingIce.size < 64) waitingIce += c }
    }

    /** [n] — номер сказаного: співрозмовник підтвердить, що почув до кінця. */
    fun talk(on: Boolean, n: String? = null) {
        if (closed) return
        runCatching {
            if (on) pc?.setAudioRecording(true)
            tx?.sender?.setTrack(if (on) mic else null, false)
            if (!on) pc?.setAudioRecording(false)
        }
        send(JSONObject().put("t", if (on) 1 else 0).apply { if (n != null) put("n", n) })
    }

    fun send(j: JSONObject) {
        if (closed) return
        runCatching { data?.takeIf { it.state() == DataChannel.State.OPEN }?.send(DataChannel.Buffer(ByteBuffer.wrap(j.toString().toByteArray()), false)) }
    }

    // Чужа фраза — копія в пам'яті, щоб повторити, якщо не розчули
    private var keep: PcmTake? = null
    @Volatile private var into: PcmTake? = null
    private var ear: AudioTrack? = null
    private val sink = org.webrtc.AudioTrackSink { b, bits, rate, ch, _, _ ->
        val t = into
        if (t != null && bits == 16) { val a = ByteArray(b.remaining()); b.duplicate().get(a); t.add(a, rate, ch) }
    }
    /** Співрозмовник почав ([on]) чи закінчив говорити. */
    fun hear(on: Boolean) {
        if (closed) return
        if (on) {
            if (ear == null) runCatching { ear = (tx?.receiver?.track() as? AudioTrack)?.also { it.addSink(sink) } }
            keep = PcmTake(HEARD).also { into = it }
            since = android.os.SystemClock.elapsedRealtime(); before = Radio.promise { received() }
        } else { into = null; keep?.let { onHeard(it.mono()) }; keep = null }
    }

    // Скільки звуку прийшло за фразу: пакети до неї й мить, коли почалась
    private var before: kotlinx.coroutines.Deferred<Long>? = null
    private var since = 0L
    /** Фраза дійшла: пакетів (по 20 мс) вистачає хоча б на 60 % її тривалості; запас — на те, що ще в дорозі. */
    suspend fun reached(): Boolean {
        val b = before ?: return false; val len = android.os.SystemClock.elapsedRealtime() - since
        return !closed && enough((received() - b.await()), len)
    }

    /** Скільки пакетів звуку надійшло. */
    suspend fun received(): Long {
        val r = CompletableDeferred<Long>()
        (pc ?: return 0).getStats { s -> r.complete(s.statsMap.values.filter { it.type == "inbound-rtp" }.sumOf { (it.members["packetsReceived"] as? Number)?.toLong() ?: 0L }) }
        return withTimeoutOrNull(2_000) { r.await() } ?: 0
    }

    fun close() {
        if (closed) return
        closed = true; live = false; into = null
        runCatching { ear?.removeSink(sink) }; ear = null
        runCatching { tx?.sender?.setTrack(null, false) }
        runCatching { data?.unregisterObserver(); data?.close(); data?.dispose() }
        runCatching { pc?.dispose() }
        pc = null; data = null; tx = null
    }
}

internal fun enough(packets: Long, ms: Long) = packets > 0 && packets * 20 >= ms * 6 / 10 - 400

/**
 * Копія того, що я сказав наживо (лише в пам'яті): якщо хтось не приєднався чи зв'язок обірвався на півслові — він отримає це
 * голосовим. Почули всі — копія зникає.
 */
class PcmTake(private val max: Int = MAX) {
    private val out = java.io.ByteArrayOutputStream()
    private var rate = 48_000
    private var ch = 1
    @Volatile var level = 0f
        private set
    @Volatile var started = 0L
        private set

    fun add(s: JavaAudioDeviceModule.AudioSamples) = add(s.data, s.sampleRate, s.channelCount)
    @Synchronized fun add(d: ByteArray, sampleRate: Int, channels: Int) {
        if (started == 0L) started = System.currentTimeMillis()
        rate = sampleRate; ch = channels.coerceAtLeast(1)
        if (out.size() < max) out.write(d)
        var sum = 0.0; val n = d.size / 2
        for (i in 0 until n) { val v = ((d[i * 2 + 1].toInt() shl 8) or (d[i * 2].toInt() and 0xff)).toDouble(); sum += v * v }
        level = if (n > 0) sqrt(sum / n).toFloat() else 0f
    }

    val ms: Long @Synchronized get() = out.size() / 2L / ch * 1000 / rate

    /** Одна доріжка — щоб програти одразу. */
    @Synchronized fun mono(): Heard {
        val b = ByteBuffer.wrap(out.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return Heard(ShortArray(b.remaining() / ch) { b.get(it * ch) }, rate)
    }

    /** AAC у m4a — програвач голосових читає його на всіх версіях Android. */
    suspend fun save(f: File): Boolean = withContext(Dispatchers.IO) {
        val (pcm, r, c) = synchronized(this@PcmTake) { Triple(out.toByteArray(), rate, ch) }
        if (pcm.isEmpty()) return@withContext false
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, r, c).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 32_000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; var pos = 0; var fed = false; val info = MediaCodec.BufferInfo()
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
            while (true) {
                if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                    val b = codec.getInputBuffer(i)!!; val n = minOf(b.capacity(), pcm.size - pos)
                    b.clear(); b.put(pcm, pos, n)
                    val us = pos / 2L / c * 1_000_000 / r
                    pos += n; fed = pos >= pcm.size
                    codec.queueInputBuffer(i, 0, n, us, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(codec.outputFormat); mux.start() }
                else if (o >= 0) {
                    if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            true
        } finally {
            runCatching { codec.stop() }; codec.release()
            runCatching { if (track >= 0) mux.stop() }; runCatching { mux.release() }
        }
    }

    private companion object { const val MAX = 48_000 * 2 * 62 }
}

/** Почута фраза, готова прозвучати ще раз. */
class Heard(val pcm: ShortArray, val rate: Int) { val ms: Long get() = if (rate > 0) pcm.size * 1000L / rate else 0 }

/** Повторюємо не більше ніж 30 с. */
private const val HEARD = 48_000 * 2 * 30
