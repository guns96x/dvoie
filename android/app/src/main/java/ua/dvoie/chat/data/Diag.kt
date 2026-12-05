package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Помилки, падіння й відгуки — розробнику, анонімно (функція `diag` → журнал Cloud Logging, ~30 днів).
 * Без uid (сервер ставить лише коротку мітку-хеш) і без вмісту повідомлень. Читає агент: tools/diag/report.sh.
 * Крім цього, як і раніше, копія лишається в приватному розділі акаунта (users/{uid}/private/err_*).
 */
object Diag {
    private val base get() = if (ua.dvoie.chat.DvoieApp.emu) "http://10.0.2.2:5001/dvoie-chat-1611/europe-central2"
        else "https://europe-central2-dvoie-chat-1611.cloudfunctions.net"

    fun send(kind: String, where: String, msg: String = "", stack: String = "", text: String = "") {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return
        Repo.scope.launch(Dispatchers.IO) {
            runCatching {
                val token = user.getIdToken(false).await().token ?: return@runCatching
                val body = JSONObject()
                    .put("k", kind).put("where", where).put("msg", msg.take(400)).put("stack", stack.take(4000)).put("text", text.take(2000))
                    .put("app", ua.dvoie.chat.BuildConfig.VERSION_NAME + if (ua.dvoie.chat.BuildConfig.DEBUG) "-debug" else "")
                    .put("vc", ua.dvoie.chat.BuildConfig.VERSION_CODE)
                    .put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}").put("sdk", android.os.Build.VERSION.SDK_INT)
                    .put("t", System.currentTimeMillis())
                val c = URL("$base/diag").openConnection() as HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 5000
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                c.responseCode
                c.disconnect()
            }
        }
    }
}
