package ua.dvoie.chat.media

import android.net.Uri
import android.view.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Відтворення кружечка зі звуком — один на весь застосунок (як у Telegram).
 * Не прив'язане до бульбашки: гортаєш чат — звук іде далі, а картинка показується там,
 * де бульбашка зараз на екрані ([attach]/[detach] поверхні). Угорі — смужка з хрестиком.
 *
 * ExoPlayer, а не MediaPlayer: той при кожній зміні поверхні перемотує й звук до попереднього ключового кадру —
 * кружечок «відскакував» назад, щойно бульбашка виїжджала з екрана чи поверталась.
 */
object RoundPlayer {
    data class State(
        val id: String? = null, val chatId: String? = null, val title: String = "",
        val playing: Boolean = false, val posMs: Long = 0, val durMs: Long = 0,
        val videoW: Int = 0, val videoH: Int = 0,   // розмір кадру (для обрізання по колу); 0 — ще невідомий
    ) {
        val progress get() = if (durMs > 0) (posMs / durMs.toFloat()).coerceIn(0f, 1f) else 0f
    }

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    /** Що грає — без позиції (вона міняється 12 разів на секунду): для екранів. */
    data class Now(val id: String? = null, val playing: Boolean = false, val chatId: String? = null, val title: String = "")
    val now by lazy { state.map { Now(it.id, it.playing, it.chatId, it.title) }.stateIn(scope, SharingStarted.Eagerly, Now()) }
    private var mp: ExoPlayer? = null
    private var surfaceOf: Surface? = null
    private val scope = ua.dvoie.chat.data.safeScope("round", Dispatchers.Main)
    private var ticker: Job? = null
    private var focusWatch: Job? = null

    /** Кадр, на якому бульбашка виїхала з екрана: повернулась — показуємо його, а не перший, поки відео підхоплюється. */
    var lastFrame: Pair<String, ImageBitmap>? = null
        private set

    fun isActive(id: String) = _state.value.id == id

    /** Що грати після цього кружечка (ставить відкритий чат): id → (id, шлях, підпис). Немає — зупиняємось. */
    var next: (suspend (String) -> Triple<String, String, String>?)? = null

    /** Почати кружечок зі звуком з початку; картинку підхопить його бульбашка ([attach]). */
    fun play(id: String, path: String, chatId: String?, title: String, onStarted: () -> Unit = {}) {
        stop()
        AudioPlayer.stop()
        val n = runCatching {
            ExoPlayer.Builder(ua.dvoie.chat.data.Repo.app).build().apply {
                setMediaItem(MediaItem.fromUri(if (path.startsWith("/")) Uri.fromFile(File(path)) else Uri.parse(path)))
                playWhenReady = true
                prepare()
            }
        }.getOrNull() ?: return
        mp = n
        n.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(v: VideoSize) {
                if (mp === n && v.width > 0) _state.update { it.copy(videoW = v.width, videoH = v.height) }
            }
            override fun onPlaybackStateChanged(st: Int) { if (st == Player.STATE_ENDED) scope.launch { if (mp === n) ended(id) } }
            override fun onPlayerError(e: PlaybackException) { ua.dvoie.chat.data.Metrics.tally("play_fail"); scope.launch { if (mp === n) stop() } }
        })
        MediaFocus.take("round:$id")
        _state.value = State(id, chatId, title, true)
        onStarted()
        ticker = scope.launch {
            while (isActive) {
                mp?.let { p -> _state.update { it.copy(posMs = p.currentPosition, durMs = p.duration.coerceAtLeast(0L), playing = p.playWhenReady) } }
                delay(80)
            }
        }
        // Інше джерело звуку (голосове, дзвінок, інший кружечок) — зупиняємось
        focusWatch = scope.launch {
            // …а дзвінок, інший застосунок чи висмикнуті навушники — лише пауза ([pause]): кружечок лишається на місці й грає далі за дотиком
            MediaFocus.owner.collect { o -> if (o != null && o != "external" && o != "round:$id" && _state.value.id == id) stop() }
        }
    }

    /** Дограв — наступний кружечок цього чату (як голосові). */
    private suspend fun ended(id: String) {
        val chatId = _state.value.chatId
        stop()
        runCatching { next?.invoke(id) }.getOrNull()?.let { (nid, npath, ntitle) -> play(nid, npath, chatId, ntitle) }
    }

    /** Бульбашка з'явилась на екрані — показуємо в ній картинку. */
    fun attach(id: String, surface: Surface) {
        if (_state.value.id != id) return
        mp?.setVideoSurface(surface); surfaceOf = surface
    }

    /** Бульбашка зникла з екрана — звук грає далі без картинки. [surface] — чия: нова бульбашка могла вже під'єднатися. */
    fun detach(surface: Surface?) {
        if (surface == null || surfaceOf !== surface) return
        mp?.clearVideoSurface(surface); surfaceOf = null
    }

    fun keepFrame(id: String, frame: ImageBitmap?) { if (frame != null && _state.value.id == id) lastFrame = id to frame }

    fun toggle() {
        val p = mp ?: return
        if (p.playWhenReady) p.pause() else { MediaFocus.take("round:${_state.value.id}"); p.play() }
        _state.update { it.copy(playing = p.playWhenReady) }
    }

    /** Звук забрав хтось інший (дзвінок, музика) — пауза, як у голосових. */
    fun pause() {
        val p = mp ?: return
        p.pause()
        _state.update { it.copy(playing = false) }
    }

    fun seek(fraction: Float) {
        val p = mp ?: return
        if (p.duration <= 0) return
        p.seekTo((p.duration * fraction.coerceIn(0f, 1f)).toLong())
        _state.update { it.copy(posMs = p.currentPosition) }
    }

    fun stop() {
        ticker?.cancel(); ticker = null
        focusWatch?.cancel(); focusWatch = null
        val id = _state.value.id
        val p = mp
        mp = null; surfaceOf = null; lastFrame = null
        p?.let { runCatching { it.release() } }
        if (id != null) MediaFocus.release("round:$id")
        _state.value = State()
    }
}
