package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import ua.dvoie.chat.ui.RichText

/**
 * Пошук слова в усіх чатах («де ж вона писала адресу?»). Раніше шукали лише всередині відкритого чату.
 *
 * Без окремого покажчика: базу зашифровано, покажчик подвоїв би її, а SQLite до того ж не знає великих і малих літер кирилиці. Читаємо від найновіших
 * порціями й показуємо знайдене одразу: перші збіги з'являються за мить, хоч би якою довгою була історія (заміри — DbSpeedTest).
 */
object Finder {
    /** Рядок бази без мініатюр і ключів: лише те, серед чого шукати й що показати. */
    data class Row(val id: String, val chatId: String, val fromMe: Boolean, val type: String, val text: String?, val transcript: String?, val fileName: String?, val ts: Long, val openAt: Long, val sender: String?)
    /** [line] — шматок навколо слова, [at] — де воно в ньому. */
    data class Hit(val id: String, val chatId: String, val fromMe: Boolean, val type: String, val ts: Long, val sender: String?, val line: String, val at: IntRange)
    data class Found(val hits: List<Hit>, val done: Boolean)

    const val PAGE = 1_500
    const val MAX = 80

    fun search(dao: MsgDao, query: String): Flow<Found> = flow {
        val q = query.trim(); val out = ArrayList<Hit>()
        if (q.length < 2) { emit(Found(emptyList(), true)); return@flow }
        var ts = Long.MAX_VALUE; var id = ""; val now = System.currentTimeMillis()
        while (true) {
            val page = dao.searchPage(ts, id, PAGE); val had = out.size
            for (r in page) { hit(r, q, now)?.let { out += it }; if (out.size >= MAX) break }
            currentCoroutineContext().ensureActive()
            val end = page.size < PAGE || out.size >= MAX
            if (end || out.size > had) emit(Found(out.toList(), end))
            if (end) return@flow
            page.last().let { ts = it.ts; id = it.id }   // час і номер разом: на межі порцій бувають повідомлення тієї самої мілісекунди
        }
    }.flowOn(Dispatchers.IO)

    /** null — слова немає або його не можна показувати (капсула, що ще не відкрилась). */
    fun hit(r: Row, q: String, now: Long): Hit? {
        if (r.openAt > now) return null
        val s = when (r.type) {
            "text", "image", "video" -> r.text?.let { if (it.any { c -> c in "*_~`|" }) RichText.plain(it, false) else it }
            "voice", "round" -> r.transcript
            "file" -> listOfNotNull(r.fileName, r.text).joinToString(" · ")
            else -> null
        } ?: return null
        val at = s.indexOf(q, ignoreCase = true); if (at < 0) return null
        // шматок у рядок списку: слово має бути видно, навіть якщо воно наприкінці довгого повідомлення
        val from = if (at <= 24) 0 else s.lastIndexOf(' ', at - 16).let { if (it < at - 40) at - 20 else it + 1 }
        val cut = s.substring(from, minOf(s.length, from + 160)).replace('\n', ' '); val lead = if (from > 0) "…" else ""
        val a = at - from + lead.length
        return Hit(r.id, r.chatId, r.fromMe, r.type, r.ts, r.sender, lead + cut, a until minOf(a + q.length, lead.length + cut.length))
    }
}
