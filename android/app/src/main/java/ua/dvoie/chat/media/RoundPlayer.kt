package ua.dvoie.chat.media

import android.media.MediaPlayer
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Відтворення кружечка зі звуком — один на весь застосунок (як у Telegram).
 * Не прив'язане до бульбашки: гортаєш чат — звук іде далі, а картинка показується там,
 * де бульбашка зараз на екрані ([attach]/[detach] поверхні). Угорі — смужка з хрестиком.
 */
object RoundPlayer {
    data class State(
        val id: String? = null, val chatId: String? = null, val title: String = "",
        val playing: Boolean = false, val posMs: Long = 0, val durMs: Long = 0,
    ) {
        val progress get() = if (durMs > 0) posMs / durMs.toFloat() else 0f
    }

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var mp: MediaPlayer? = null
    private var surfaceOf: String? = null
    private val scope = ua.dvoie.chat.data.safeScope("round", Dispatchers.Main)
    private var ticker: Job? = null
    private var focusWatch: Job? = null

    fun isActive(id: String) = _state.value.id == id

    /** Що грати після цього кружечка (ставить відкритий чат): id → (id, шлях, підпис). Немає — зупиняємось. */
    var next: (suspend (String) -> Triple<String, String, String>?)? = null

    /** Розмір кадру поточного кружечка (для обрізання по колу). */
    fun videoSize(): Pair<Int, Int> = mp?.let { it.videoWidth to it.videoHeight } ?: (0 to 0)

    /** Почати кружечок зі звуком з початку. [surface] — куди малювати (може бути null — лише звук). */
    fun play(id: String, path: String, chatId: String?, title: String, surface: Surface?, onStarted: () -> Unit = {},
             onSize: ((Int, Int) -> Unit)? = null) {
        stop()
        AudioPlayer.stop()
        val n = MediaPlayer()
        val ok = runCatching {
            n.setDataSource(path)
            n.setSurface(surface)
            n.prepare()
            onSize?.invoke(n.videoWidth, n.videoHeight)
        }.isSuccess
        if (!ok) { runCatching { n.release() }; return }
        mp = n
        surfaceOf = if (surface != null) id else null
        // дограв — наступний кружечок цього чату (як голосові); картинку підхопить його бульбашка через attach
        n.setOnCompletionListener {
            val cur = _state.value
            stop()
            val nx = next ?: return@setOnCompletionListener
            scope.launch {
                runCatching { nx(id) }.getOrNull()?.let { (nid, npath, ntitle) -> play(nid, npath, cur.chatId, ntitle, null) }
            }
        }
        n.start()
        MediaFocus.take("round:$id")
        _state.value = State(id, chatId, title, true, 0, n.duration.toLong())
        onStarted()
        ticker = scope.launch {
            while (isActive) {
                mp?.let { p -> runCatching { _state.value = _state.value.copy(posMs = p.currentPosition.toLong(), playing = p.isPlaying) } }
                delay(80)
            }
        }
        // Інше джерело звуку (голосове, дзвінок, інший кружечок) — зупиняємось
        focusWatch = scope.launch {
            MediaFocus.owner.collect { o -> if (o != null && o != "round:$id" && _state.value.id == id) stop() }
        }
    }

    /** Бульбашка з'явилась на екрані — показуємо в ній картинку. */
    fun attach(id: String, surface: Surface) {
        if (_state.value.id != id) return
        runCatching { mp?.setSurface(surface) }; surfaceOf = id
    }

    /** Бульбашка зникла з екрана — звук грає далі без картинки. */
    fun detach(id: String) {
        if (_state.value.id != id || surfaceOf != id) return
        runCatching { mp?.setSurface(null) }; surfaceOf = null
    }

    fun toggle() {
        val p = mp ?: return
        if (p.isPlaying) p.pause() else { MediaFocus.take("round:${_state.value.id}"); p.start() }
        _state.value = _state.value.copy(playing = p.isPlaying)
    }

    /** Звук забрав хтось інший (дзвінок, музика) — пауза, як у голосових. */
    fun pause() {
        val p = mp ?: return
        runCatching { if (p.isPlaying) p.pause() }
        _state.value = _state.value.copy(playing = false)
    }

    fun seek(fraction: Float) {
        val p = mp ?: return
        runCatching { p.seekTo((p.duration * fraction.coerceIn(0f, 1f)).toInt()) }
    }

    fun stop() {
        ticker?.cancel(); ticker = null
        focusWatch?.cancel(); focusWatch = null
        val id = _state.value.id
        mp?.let { runCatching { it.stop() }; runCatching { it.release() } }
        mp = null; surfaceOf = null
        if (id != null) MediaFocus.release("round:$id")
        _state.value = State()
    }
}
