package ua.dvoie.chat.media

import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.memberName
import java.io.File

/**
 * Слухати «Непрослухані» підряд, не відкриваючи чатів (власник, 22.12: «нічого не послухати — це головне»): голосові й кружечки впереміш,
 * із різних чатів; ще не завантажене докачується й грає саме, недоступне — пропускається. Екран можна закрити: черга грає далі, а керує нею
 * міні-плеєр. Відкрили чат — далі веде він (ставить свої [AudioPlayer.next] і [RoundPlayer.next]).
 */
object ListenQueue {
    private const val PATIENCE = 45_000L
    private val scope = ua.dvoie.chat.data.safeScope("listen", Dispatchers.Main)
    private var ids = emptyList<String>()
    private var job: Job? = null

    /** Чого чекаємо: файл завантажується й зараз увімкнеться. */
    var waiting by mutableStateOf<String?>(null); private set
    /** «Слухати» в нагадуванні, коли застосунок під кодом: увімкнути, щойно список відкриється. */
    internal var wish by ua.dvoie.chat.ui.Soon<Wish>()
    /** [chat] — чий список (null — усі), [ids] — про що саме нагадували; порожньо — усе непрослухане. */
    internal class Wish(val chat: String?, private val ids: List<String> = emptyList()) { fun of(here: List<String>) = if (ids.isEmpty()) here else ids.filter { it in here } }

    fun ready(m: Msg) = PlaySoon.ready(m) && File(m.localPath!!).exists()
    /** Файл уже не дістати: немає ні на телефоні, ні в хмарі. */
    fun gone(m: Msg, lost: Set<String>) = !ready(m) && (m.dl == ua.dvoie.chat.data.Space.GONE || m.id in lost || m.remotePath == null || m.mediaKey == null)

    /** Грати [list] підряд, починаючи з [from]. */
    fun start(list: List<String>, from: String) { ids = list; run(list.indexOf(from), first = true) }
    fun hasNext(id: String?) = ids.indexOf(id).let { it >= 0 && it + 1 < ids.size }
    fun skip() { val i = ids.indexOf(waiting ?: playing()); if (i >= 0) run(i + 1) }
    /** Передумали чекати на завантаження. */
    fun cancelWait() { if (waiting != null) { job?.cancel(); waiting = null } }

    fun playing(): String? = AudioPlayer.state.value.id ?: RoundPlayer.state.value.id
    fun pauseOrResume() {
        val a = AudioPlayer.state.value
        if (a.id != null) { if (a.playing) AudioPlayer.pause() else AudioPlayer.resume() } else RoundPlayer.toggle()
    }

    private fun run(at: Int, first: Boolean = false) {
        job?.cancel(); waiting = null
        if (at < 0) return
        job = scope.launch {
            if (talking()) { toast(L("Зараз триває розмова")); return@launch }
            var i = at; val base = Repo.base()
            while (i < ids.size) {
                val pickedByHand = first && i == at
                val m = Repo.dao.msg(ids[i])
                // решту черги, прослухану тим часом деінде, не повторюємо
                if (m != null && !m.deleted && !m.once && (pickedByHand || !m.played)) {
                    val r = if (ready(m)) m else fetch(m)
                    if (talking() || !Repo.sameBase(base)) return@launch   // поки качалось, подзвонили чи ввели інший код
                    if (r != null && begin(r)) return@launch
                    if (r == null && pickedByHand) toast(L("Не вдалося завантажити"))
                }
                i++
            }
            // нічого не ввімкнулося — попереднє теж не має грати далі
            AudioPlayer.stop(); RoundPlayer.stop()
        }
    }

    private fun talking() = ua.dvoie.chat.call.CallManager.busy || ua.dvoie.chat.call.Radio.chat != null

    private suspend fun fetch(m: Msg): Msg? {
        if (m.remotePath == null || m.mediaKey == null) return null
        AudioPlayer.stop(); RoundPlayer.stop()
        waiting = m.id; val mine = job
        try {
            Repo.downloadNow(m.id)
            // «помилка» могла лишитись від минулої спроби: рахуємо її, лише якщо нова спроба вже почалась
            var tried = m.dl != 3
            return withTimeoutOrNull(PATIENCE) { Repo.dao.msgFlow(m.id).first { if (it?.dl == 2) tried = true; it == null || ready(it) || it.dl == 3 && tried } }?.takeIf { ready(it) }
        } finally { if (waiting == m.id && job === mine) waiting = null }   // скасували й одразу попросили знову — чекає вже наступна спроба
    }

    private suspend fun begin(m: Msg): Boolean {
        val title = title(m, Repo.dao.chat(m.chatId))
        // наступне вмикаємо самі ([run]): програвачі знають лише свій вид і підпис попереднього
        AudioPlayer.next = { id -> after(id); null }
        RoundPlayer.next = { id -> after(id); null }
        AudioPlayer.onStart = { id -> Repo.markPlayed(id) }
        if (m.type == "voice") { RoundPlayer.stop(); AudioPlayer.stop(); AudioPlayer.toggle(m.id, m.localPath!!, title, m.chatId) }
        else { RoundPlayer.play(m.id, m.localPath!!, m.chatId, title); Repo.markPlayed(m.id) }
        return playing() == m.id
    }

    private fun after(id: String) { val i = ids.indexOf(id); if (i >= 0 && i + 1 < ids.size) run(i + 1) }

    /** Хто говорить: у групі — учасник і назва групи. */
    fun title(m: Msg, c: Chat?): String = when {
        c == null -> ""
        c.isGroup -> memberName(Groups.members(c).firstOrNull { it.uid == m.sender }) + " · " + c.peerName
        else -> c.peerName
    }

    private fun toast(s: String) = Toast.makeText(Repo.app, s, Toast.LENGTH_SHORT).show()
}
