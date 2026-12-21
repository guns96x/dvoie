package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Блокування й скарги (вимога магазинів для застосунків зі спілкуванням людей; див. docs/LEGAL.md).
 *  - Заблокований: його повідомлення й дзвінки не приходять (конверт видаляємо, нічого не показуємо). Список — на телефоні.
 *  - Скарга: users/{uid}/private/report_<час> — хто, причина, коментар і (лише якщо людина погодилась) останні повідомлення
 *    від нього як доказ. Розробник бачить у консолі Firebase і реагує (блокування акаунта, звернення до поліції — для CSAE).
 */
object Blocks {
    val blocked = mutableStateListOf<String>()
    private var sp: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("blocks", Context.MODE_PRIVATE)
        blocked.clear(); blocked.addAll(sp?.getStringSet("uids", emptySet()).orEmpty())
    }

    fun isBlocked(uid: String?) = uid != null && uid in blocked

    fun set(uid: String, on: Boolean) {
        if (on) { if (uid !in blocked) blocked += uid } else blocked.remove(uid)
        sp?.edit()?.putStringSet("uids", blocked.toSet())?.apply()
        Metrics.count(if (on) "block" else "unblock")
    }

    enum class Reason(val id: String, val title: String) {
        SPAM("spam", L("Спам або реклама")), FRAUD("fraud", L("Шахрайство")), HARASS("harass", L("Погрози, цькування")),
        ABUSE("abuse", L("Неприйнятний вміст")), CHILD("child", L("Вміст щодо дітей")), OTHER("other", L("Інше")),
    }

    suspend fun report(chatId: String, peerUid: String, reason: Reason, comment: String, withMessages: Boolean) {
        val me = Repo.uid ?: error(L("Спершу увійдіть в акаунт"))
        val doc = hashMapOf<String, Any>(
            "peer" to peerUid, "chat" to chatId, "reason" to reason.id, "comment" to comment.take(2000),
            "ts" to System.currentTimeMillis(), "app" to ua.dvoie.chat.BuildConfig.VERSION_NAME,
        )
        if (withMessages) {
            // лише з дозволу того, хто скаржиться: останні повідомлення ВІД порушника (текст і тип), як доказ
            // у групі — лише від того, на кого скарга, а не від усіх учасників
            val group = Groups.isGroupId(chatId)
            val last = Repo.dao.lastIn(chatId, if (group) 300 else 60).filter { !it.fromMe && (!group || it.sender == peerUid) && !it.once && it.openAt <= System.currentTimeMillis() }.take(20).map { m ->
                mapOf("ts" to m.ts, "type" to m.type, "text" to (m.text ?: m.transcript ?: m.fileName ?: "").take(1000))
            }
            doc["evidence"] = last
        }
        FirebaseFirestore.getInstance().collection("users").document(me).collection("private")
            .document("report_" + System.currentTimeMillis()).set(doc).await()
        Metrics.count("report_" + reason.id)
    }

    /**
     * Скарга на згенероване ШІ (відповідь, картинка печатки) — вимога Google Play для застосунків із генеративним ШІ.
     * Іде лише сам фрагмент відповіді чи опис картинки, без листування: users/{uid}/private/report_ai_<час>.
     */
    suspend fun reportAi(kind: String, excerpt: String) {
        val me = Repo.uid ?: error(L("Спершу увійдіть в акаунт"))
        FirebaseFirestore.getInstance().collection("users").document(me).collection("private")
            .document("report_ai_" + System.currentTimeMillis())
            .set(hashMapOf<String, Any>("reason" to "ai_$kind", "comment" to excerpt.take(1500),
                "ts" to System.currentTimeMillis(), "app" to ua.dvoie.chat.BuildConfig.VERSION_NAME))
            .await()
        Metrics.count("report_ai")
    }
}
