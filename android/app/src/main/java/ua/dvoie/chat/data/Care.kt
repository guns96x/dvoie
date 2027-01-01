package ua.dvoie.chat.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.R

/**
 * Нагадування з підтвердженням: «Мамо, ліки о 9:00» (24.12.2026). У спільному записі — `who`: хто робить. Йому дзвонить і нагадує ще тричі, доки не натисне «Зроблено»,
 * а решті не дзвонить зовсім — лише якщо за пів години підтвердження так і не прийшло: тоді видно, кому варто подзвонити.
 * Підтвердження — звичайне тихе повідомлення «✅ Ліки — зроблено» з позначкою в `lp` ({"did": запис}); сервер не знає ні про що, а рахує кожен телефон сам.
 */
object Care {
    const val DO = "do"; const val WATCH = "watch"; const val OFF = "off"
    /** Скільки чекаємо, перш ніж турбувати того, хто хвилюється. */
    const val WAIT = 30 * 60_000L
    const val AGAIN = 10 * 60_000L; const val TIMES = 3
    /** Зробили трохи раніше, ніж задзвонило, — теж зроблено. */
    private const val EARLY = 2 * 3_600_000L
    const val MIN_VC = 78

    fun who(d: JSONObject) = d.optString("who")
    /** Що робить цей телефон: дзвонить, наглядає чи мовчить; "" — звичайне нагадування. */
    fun role(i: Shared.Item): String { val w = who(i.data); val me = Repo.uid ?: if (ua.dvoie.chat.BuildConfig.DEBUG) "me" else null   // тести — без входу
        val by = i.data.optString("by").ifEmpty { i.author }   // хто просив: автором запису стає кожен, хто його виправив чи закріпив
        return if (w.isEmpty() || i.space == null) "" else if (w == me) DO else if (by == me || by == w || !Groups.isGroupId(i.space)) WATCH else OFF }
    fun delay(role: String?) = if (role == WATCH) WAIT else 0L

    fun json(id: String): String = JSONObject().put("did", id).toString()
    fun like(id: String) = "%\"did\":\"$id\"%"
    /** Який запис підтверджує повідомлення з такою позначкою. */
    fun of(preview: String?): String? = if (preview == null || "\"did\"" !in preview) null else runCatching { JSONObject(preview).optString("did").ifEmpty { null } }.getOrNull()

    /** «Зроблено»: тихе повідомлення в чат. */
    suspend fun confirm(ctx: Context, space: String, id: String, text: String) {
        Reminders.dropLater(ctx, id); Reminders.did(ctx, id, System.currentTimeMillis()); NotificationManagerCompat.from(ctx).cancel(id.hashCode()); Metrics.count("care_did")
        Repo.sendText(space, "✅ " + text.lineSequence().first().take(120) + " — " + L("зроблено"), null, preview = json(id), silent = true, mode = false).join()
    }
    /** Підтвердження прийшло — тривогу, якщо вона вже на екрані, прибираємо; коли саме — пам'ятаємо окремо: саме повідомлення може стерти автовидалення. */
    fun arrived(ctx: Context, preview: String?, ts: Long = System.currentTimeMillis()) { of(preview)?.let { NotificationManagerCompat.from(ctx).cancel("care", it.hashCode()); Reminders.did(ctx, it, ts) } }

    /** Чи вже підтвердили саме цей раз ([due]); база не відповіла — вважаємо, що ні: зайвий дзвінок кращий за пропущені ліки. */
    suspend fun doneFor(space: String, id: String, due: Long, saved: Long = 0L) = saved >= due - EARLY || runCatching { (Repo.dao.lastDid(space, like(id)) ?: 0L) >= due - EARLY }.getOrDefault(false)

    /** Пів години минуло: чи підтвердили? Ні — кажемо тому, хто хвилюється, й даємо подзвонити. true — потурбували. */
    suspend fun check(ctx: Context, id: String, j: JSONObject, due: Long): Boolean {
        val space = j.optString("space").ifEmpty { return false }; val chat = Repo.dao.chat(space) ?: return false
        if (doneFor(space, id, due, j.optLong("did"))) return false
        // «✅» могло ще лежати на сервері: телефон щойно ввімкнули чи він спав. Спершу забираємо пошту, а без зв'язку — звіряємось ще кілька разів, перш ніж лякати
        val fresh = kotlinx.coroutines.withTimeoutOrNull(6_000) { runCatching { Repo.syncInbox() }.getOrDefault(false) } == true
        if (doneFor(space, id, due, maxOf(j.optLong("did"), Reminders.saved(ctx, id)?.optLong("did") ?: 0L))) return false
        if (!fresh && j.optInt("n") < TIMES) { Reminders.recheck(ctx, id, j, due, j.optInt("n") + 1, AGAIN); return false }
        val name = if (chat.isGroup) ua.dvoie.chat.ui.memberName(Groups.members(chat).firstOrNull { it.uid == j.optString("who") }) else chat.peerName
        val level = ua.dvoie.chat.ui.Prefs.notifLevel(); val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT; val code = ("care$id").hashCode()
        val open = Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", space).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val n = NotificationCompat.Builder(ctx, Reminders.CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt()).setContentTitle(L("Ще не підтверджено"))
            .setContentText(if (level == 0) "$name · ${ua.dvoie.chat.ui.timeOf(due)} · ${j.optString("text")}" else L("Відкрийте Dvoie, щоб побачити"))   // guard:notif ім'я й текст — лише на рівні 0
            .setContentIntent(PendingIntent.getActivity(ctx, code, open, flags)).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            // у групі дзвонимо самій людині — в особистий чат, якщо він є
            .apply { val direct = if (chat.isGroup) runCatching { Repo.chatIdWith(j.optString("who")) }.getOrNull()?.takeIf { d -> Repo.dao.chat(d) != null } else space
                if (direct != null && level == 0) addAction(0, L("Подзвонити"), PendingIntent.getActivity(ctx, code + 1, ua.dvoie.chat.ui.Wishes.own(ctx, Intent(open)).putExtra("chatId", direct).putExtra("call", false), flags)) }.build()
        try { NotificationManagerCompat.from(ctx).notify("care", id.hashCode(), n) } catch (_: SecurityException) {}
        return true
    }
}
