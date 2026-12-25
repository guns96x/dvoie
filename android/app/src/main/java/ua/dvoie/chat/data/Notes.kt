package ua.dvoie.chat.data

import kotlinx.coroutines.sync.withLock
import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * Нотатки, списки й нагадування одним списком: спершу лише мої (`space == null`, база телефона, входять у резервну копію),
 * а поділитись можна будь-коли — запис переїжджає в спільний простір чату чи групи ([Shared]).
 */
object Notes {
    private fun item(n: Note) = Shared.Item(n.id, Repo.uid ?: "", n.kind, n.ts, runCatching { JSONObject(n.data) }.getOrDefault(JSONObject()), true, null)

    fun mine(): Flow<List<Shared.Item>> = Repo.dao.notesFlow(Repo.uid.orEmpty()).map { l -> l.map(::item) }

    /** Мої нотатки знову нагадують (вхід у цей акаунт). Чужі, що лежать на цьому телефоні, — ні. */
    suspend fun rearm(ctx: Context) { Repo.uid?.let { me -> Repo.dao.notes(me).forEach { Reminders.schedule(ctx, item(it)) } } }

    suspend fun put(n0: Note) { val n = n0.copy(owner = Repo.uid ?: n0.owner); Repo.dao.saveNote(n); Reminders.schedule(Repo.app, item(n)) }

    /** Зберегти в [space]; [from] — запис, який правимо. Інший простір — переїзд: новий запис там, старий прибираємо. */
    suspend fun save(space: String?, kind: String, data: JSONObject, from: Shared.Item? = null) {
        if (from == null) Metrics.count(if (space == null) "note_own" else "note_shared")
        val same = from != null && from.space == space
        val ts = from?.ts ?: System.currentTimeMillis()
        if (space == null) put(Note(if (same) from!!.id else java.util.UUID.randomUUID().toString(), kind, ts, data.toString()))
        else Shared.saveNote(space, kind, data, if (same) from!!.id else null, ts)
        // старе — лише після успішного запису нового
        if (from != null && !same) delete(from)
    }

    /** Прочитати-змінити-записати — по одному: дві швидкі позначки в списку затирали одна одну (24.12.2026). */
    private val turn = kotlinx.coroutines.sync.Mutex()

    suspend fun toggle(i: Shared.Item, index: Int, done: Boolean) {
        if (done) Metrics.tally("list_tick")
        val o = i.data.optJSONArray("items")?.optJSONObject(index) ?: return
        if (i.space != null) { Shared.toggleItem(i.space, i.id, index, o.optString("t"), done); return }
        turn.withLock {
            val n = Repo.dao.note(i.id) ?: return
            val j = JSONObject(n.data)
            j.optJSONArray("items")?.optJSONObject(index)?.put("d", done)
            put(n.copy(data = j.toString()))
        }
    }

    suspend fun setDone(i: Shared.Item, done: Boolean) {
        if (i.space != null) { save(i.space, i.kind, JSONObject(i.data.toString()).put("done", done), i); return }
        turn.withLock { val n = Repo.dao.note(i.id) ?: return; put(n.copy(data = JSONObject(n.data).put("done", done).toString())) }   // свіжий запис: інакше губилась щойно поставлена галочка
    }

    /** «Готово» зі сповіщення; повторюване лишається на наступний раз. */
    suspend fun done(ctx: Context, space: String?, id: String) {
        if (Reminders.saved(ctx, id)?.optString("rep").orEmpty().isNotEmpty()) return
        Reminders.cancel(ctx, id)
        if (space != null) { Shared.done(space, id); return }
        turn.withLock { val n = Repo.dao.note(id) ?: return; put(n.copy(data = JSONObject(n.data).put("done", true).toString())) }
    }

    suspend fun delete(i: Shared.Item) {
        Reminders.cancel(Repo.app, i.id)
        if (i.space == null) Repo.dao.deleteNote(i.id) else Shared.deleteNote(i.space, i.id)
    }
}
