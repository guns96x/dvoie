package ua.dvoie.chat.call

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.SoundFx

/**
 * Рація з навушника: телефон заблоковано й у кишені, а говорити вмикає дотик до навушника. Самого утримання навушники на кшталт
 * Galaxy Buds телефонові не передають — лише готовий жест, причому як кнопку програвача: одне стискання — «пауза», два — «наступна»,
 * три — «попередня». Тож стиснули — говоримо, стиснули ще раз (чи замовкли) — кінець. Кнопка, що передає й відпускання (дротові
 * гарнітури, тангенти), працює як справжня: тримають — говорять.
 *
 * Android віддає такі кнопки застосункові, який грав останнім, тому коротким беззвучним звуком нагадуємо, що це ми ([claim]).
 */
object RadioKeys {
    enum class Press { TALK, REPEAT, CALL }

    private val app: Context get() = Repo.app
    private val prefs get() = app.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private var enabledState by mutableStateOf<Boolean?>(null)
    /** Кнопка навушника керує рацією (а не музикою), поки рація ввімкнена. */
    var enabled: Boolean
        get() = enabledState ?: prefs.getBoolean("keys", true)
        set(v) { enabledState = v; prefs.edit().putBoolean("keys", v).apply(); if (Radio.chat != null) { if (v) start() else stop() } }
    private var autoState by mutableStateOf<Boolean?>(null)
    /** Замовкли — розмову закінчено, другий дотик не потрібен. */
    var autoEnd: Boolean
        get() = autoState ?: prefs.getBoolean("auto_end", true)
        set(v) { autoState = v; prefs.edit().putBoolean("auto_end", v).apply() }

    /** Відкрито перевірку: жести лише показуємо, говорити вони не вмикають. */
    var testing by mutableStateOf(false)
    /** Останній жест і його номер (два однакові поспіль теж видно). */
    var heard by mutableStateOf<Pair<Int, Press>?>(null)
        private set

    private var session: MediaSession? = null
    private val talk = TalkKey()
    private var claimed = 0L
    private var players = 0

    private val others = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(c: MutableList<AudioPlaybackConfiguration>) {
            val more = c.size > players; players = c.size
            // інший застосунок заграв і забрав кнопку собі — повертаємо; наш власний звук сюди теж потрапляє, тож не частіше ніж раз на 3 с
            if (more && AudioRoutes.outside && SystemClock.elapsedRealtime() - claimed > 3_000) main.postDelayed({ claim() }, 400)
        }
    }

    fun start() {
        if (!enabled || session != null) return
        runCatching {
            session = MediaSession(app, "dvoie-radio").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(i: Intent): Boolean {
                        @Suppress("DEPRECATION") val e = i.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
                        return key(e.keyCode, e.action == KeyEvent.ACTION_DOWN, e.repeatCount)
                    }
                }, main)
                setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS).setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
                isActive = true
            }
            app.getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(others, main)
        }.onFailure { Repo.logError("radio-keys", it) }
        AudioRoutes.hands = true
        claim()
    }

    fun stop() {
        Radio.keyStop()   // говорили кнопкою, а її вимкнули: закінчити більше було б нічим
        AudioRoutes.hands = false
        val s = session ?: return
        session = null; talk.reset()
        runCatching { app.getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(others) }
        runCatching { s.isActive = false; s.release() }
    }

    internal fun key(code: Int, down: Boolean, repeat: Int): Boolean {
        val p = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_STOP -> Press.TALK
            KeyEvent.KEYCODE_MEDIA_NEXT -> Press.REPEAT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Press.CALL
            else -> return false
        }
        if (repeat > 0) return true
        if (testing) { if (down) show(p); return true }
        when (p) {
            Press.TALK -> act(if (down) talk.down(SystemClock.elapsedRealtime(), Radio.keyBusy) else talk.up(SystemClock.elapsedRealtime()))
            Press.REPEAT -> if (down) Radio.replay()
            Press.CALL -> if (down) { if (Radio.ringAgain()) tone(Tone.GO) else tone(Tone.NO) }
        }
        return true
    }

    /** Навушник «поклав слухавку»: його мікрофон був відкритий, і стискання для нього означає кінець дзвінка. */
    fun hungUp() {
        if (testing) { show(Press.TALK); return }
        if (enabled) act(talk.tap(SystemClock.elapsedRealtime(), Radio.keyBusy))
    }

    private fun act(a: TalkKey.Act?) { when (a) { TalkKey.Act.START -> Radio.keyStart(); TalkKey.Act.STOP -> Radio.keyStop(); null -> {} } }
    private fun show(p: Press) { heard = ((heard?.first ?: 0) + 1) to p }

    /** Кнопку Android віддає тому, хто грав останнім. */
    private fun claim() { if (session != null) { claimed = SystemClock.elapsedRealtime(); play(ShortArray(SoundFx.RATE / 10)) } }

    enum class Tone { GO, OVER, NO }
    /** Сигнал у вухо: телефон у кишені, екрана не видно. Іде туди ж, куди й голос, і не залежить від беззвучного режиму, якщо це навушники. */
    fun tone(t: Tone) {
        if (!AudioRoutes.outside && !SoundFx.allowed()) return
        play(when (t) { Tone.GO -> SoundFx.chirp(1047.0, 1397.0); Tone.OVER -> SoundFx.chirp(988.0); Tone.NO -> SoundFx.chirp(440.0, 440.0, 330.0) })
    }

    /** Програти готовий звук туди, куди йде голос рації. */
    internal fun play(pcm: ShortArray, rate: Int = SoundFx.RATE, gain: Float = 0.6f): AudioTrack? = runCatching {
        if (pcm.isEmpty()) return null
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        t.write(pcm, 0, pcm.size); t.setVolume(gain); t.play()
        main.postDelayed({ runCatching { t.release() } }, pcm.size * 1000L / rate + 600)
        t
    }.onFailure { Repo.logError("radio-tone", it) }.getOrNull()
}

/** Кнопка «говорити»: короткий дотик вмикає й вимикає, справжнє утримання — говорити, поки тримають. */
class TalkKey {
    enum class Act { START, STOP }
    private var downAt = 0L
    private var began = false
    private var last = -GAP

    fun down(now: Long, busy: Boolean): Act? {
        val a = tap(now, busy) ?: return null   // той самий жест удруге: утримання, що вже почалось, не забуваємо — інакше відпустили б, а мікрофон писав далі
        downAt = now; began = a == Act.START
        return a
    }
    fun up(now: Long): Act? {
        if (!began) return null
        began = false
        return if (now - downAt >= HOLD) Act.STOP.also { last = now } else null
    }
    /** Той самий жест інколи приходить двома шляхами (кнопка програвача й «кінець дзвінка») — другий пропускаємо. */
    fun tap(now: Long, busy: Boolean): Act? {
        if (now - last < GAP) return null
        last = now
        return if (busy) Act.STOP else Act.START
    }
    fun reset() { began = false; last = -GAP }

    companion object { const val HOLD = 600L; const val GAP = 350L }
}

/**
 * Чи замовкла людина. Поріг — від тиші довкола, а не сталий: шепіт у тихому місці — теж мова, а гул машини — ні.
 * Рівень — 0..1; [add] повертає true, коли час закінчувати.
 */
class Hush(private val pause: Long = 3_000, private val never: Long = 7_000) {
    private var floor = -1f
    private var smooth = 0f
    private var voice = -1L
    fun add(level: Float, ms: Long): Boolean {
        // Перше запитання про гучність завжди дає 0, а далі мікрофон ще «прокидається»: за рівень тиші цього не беремо (31.12.2026)
        if (level <= 0f || ms < 300) { smooth *= .5f; return if (voice < 0) ms >= never else ms - voice >= pause }
        smooth = if (floor < 0) level else smooth * 0.5f + level * 0.5f
        // тиша — найтихіше з почутого; шум став гучнішим — поріг поволі піднімається за ним
        floor = if (floor < 0 || smooth < floor) smooth else minOf(floor * 1.012f + 0.00002f, smooth)
        if (smooth > maxOf(floor * 2.2f, floor + 0.0025f)) voice = ms
        return if (voice < 0) ms >= never else ms - voice >= pause
    }
}
