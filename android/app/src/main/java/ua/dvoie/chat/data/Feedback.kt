package ua.dvoie.chat.data

import ua.dvoie.chat.L

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * Пропозиції й повідомлення про помилки від людей (Налаштування → «Ідеї та помилки»).
 * Лягають у приватний розділ автора: users/{uid}/private/fb_<час> — правила бази вже дозволяють туди писати лише власнику,
 * а розробник бачить їх у консолі Firebase. Технічні дані (модель телефону, версія, останні помилки) — лише якщо людина погодилась.
 */
object Feedback {
    enum class Kind(val id: String, val title: String) { IDEA("idea", L("💡 Ідея")), BUG("bug", L("🐞 Помилка")), OTHER("other", L("💬 Інше")) }

    /** Яке звернення відкрити (картка після збою веде одразу до «Помилка»). */
    @Volatile var open: Kind? = null

    /** Є що читати: слова людини або опис падіння — тоді вистачить і крапки. */
    internal fun enough(text: String, crash: String) = text.trim().length >= 3 || text.isNotBlank() && crash.isNotEmpty()

    /** true — дійшло; false — немає зв'язку, збережено на телефоні й піде саме. */
    suspend fun send(kind: Kind, text: String, withTech: Boolean): Boolean {
        var saved = false
        val me = Repo.uid ?: say(L("Спершу увійдіть в акаунт"))
        val t = text.trim()
        val crash = if (withTech) Reports.items.value.firstOrNull { it.fatal }?.let { "${it.msg}\n${it.stack}".take(3000) }.orEmpty() else ""
        if (!enough(t, crash)) say(L("Додайте короткий опис"))
        val doc = hashMapOf<String, Any>(
            "kind" to kind.id, "text" to t.take(4000), "ts" to System.currentTimeMillis(), "app" to ua.dvoie.chat.BuildConfig.VERSION_NAME,
        )
        if (withTech) {
            doc["device"] = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
            doc["sdk"] = android.os.Build.VERSION.SDK_INT
            doc["lastCrash"] = crash
        }
        FirebaseFirestore.getInstance().collection("users").document(me).collection("private")
            .document("fb_" + System.currentTimeMillis()).set(doc).let { w -> saved = kotlinx.coroutines.withTimeoutOrNull(8_000) { w.await(); true } == null }
        // копія розробнику (журнал діагностики) — людина сама пише це розробникам
        Diag.send("fb", kind.id, stack = if (withTech) doc["lastCrash"] as? String ?: "" else "", text = t)
        Metrics.count("feedback_" + kind.id)
        return !saved
    }
}
