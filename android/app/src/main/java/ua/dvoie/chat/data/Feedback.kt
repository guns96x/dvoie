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

    suspend fun send(kind: Kind, text: String, withTech: Boolean) {
        val me = Repo.uid ?: error(L("Спершу увійдіть в акаунт"))
        val t = text.trim()
        require(t.length >= 3) { L("Напишіть хоча б кілька слів") }
        val doc = hashMapOf<String, Any>(
            "kind" to kind.id, "text" to t.take(4000), "ts" to System.currentTimeMillis(), "app" to ua.dvoie.chat.BuildConfig.VERSION_NAME,
        )
        if (withTech) {
            doc["device"] = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
            doc["sdk"] = android.os.Build.VERSION.SDK_INT
            doc["lastCrash"] = runCatching { java.io.File(Repo.app.filesDir, "last_crash.txt").takeIf { it.isFile }?.readText()?.take(3000) }.getOrNull() ?: ""
        }
        FirebaseFirestore.getInstance().collection("users").document(me).collection("private")
            .document("fb_" + System.currentTimeMillis()).set(doc).await()
        // копія розробнику (журнал діагностики) — людина сама пише це розробникам
        Diag.send("fb", kind.id, stack = if (withTech) doc["lastCrash"] as? String ?: "" else "", text = t)
        Metrics.count("feedback_" + kind.id)
    }
}
