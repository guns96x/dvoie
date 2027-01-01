package ua.dvoie.chat.media

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.ChatJump

/**
 * «Хочу зараз»: торкнулися кружечка, голосового, фото чи відео, яке ще завантажується, або сповіщення про нього (власник, 21.12:
 * «натискаю, щоб програти, а відкривається меню»). Файл стає першим у черзі, а щойно готовий — чат сам його вмикає ([take]).
 */
object PlaySoon {
    /** Довше не чекаємо: людина вже зайнята іншим, раптовий звук налякав би. */
    private const val PATIENCE = 90_000L
    private val KINDS = setOf("voice", "round", "image", "video")

    var wanted by mutableStateOf<String?>(null); private set   // guard:old-wish строк — [PATIENCE], нижче
    private var at = 0L

    fun can(m: Msg) = m.type in KINDS && !m.once && m.openAt <= System.currentTimeMillis() && !ready(m) && m.dl != ua.dvoie.chat.data.Space.GONE && m.remotePath != null && m.mediaKey != null
    fun ready(m: Msg) = m.localPath != null && m.dl == 0

    /** Дотик по ще не завантаженому; вдруге — передумали. */
    fun tap(m: Msg) { if (wanted == m.id) wanted = null else want(m.id) }

    private fun want(id: String) { wanted = id; at = SystemClock.elapsedRealtime(); Repo.downloadNow(id) }

    /** Зі сповіщення: чат відкриється саме на цьому. Вмикаємо, лише якщо натиснули «Дивитися» / «Слухати» ([ask]); інакше — тільки качаємо наперед. */
    fun fromNotification(chatId: String?, id: String, ask: Boolean) { ChatJump.to(chatId, id); if (ask) want(id) else Repo.downloadNow(id) }

    /** Бажане вже готове — забрати й увімкнути (лише один раз). null — ще чекаємо або вже не треба. */
    fun take(list: List<Msg>): Msg? {
        val id = wanted ?: return null
        val m = list.firstOrNull { it.id == id } ?: return null
        if (SystemClock.elapsedRealtime() - at > PATIENCE) { wanted = null; return null }
        if (!ready(m)) return null
        wanted = null
        return m
    }

    fun drop() { wanted = null }
    /** Вийшли з чату, не дочекавшись. */
    fun leave(list: List<Msg>) { if (list.any { it.id == wanted }) wanted = null }
}
