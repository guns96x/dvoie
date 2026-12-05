package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Помилки, падіння й відгуки — розробнику, анонімно (функція `diag` → журнал Cloud Logging, ~30 днів).
 * Без uid (сервер ставить лише коротку мітку-хеш) і без вмісту повідомлень. Читає агент: tools/diag/report.py.
 * Крім цього, як і раніше, копія лишається в приватному розділі акаунта (users/{uid}/private/err_*).
 */
object Diag {
    private val base get() = if (ua.dvoie.chat.DvoieApp.emu) "http://10.0.2.2:5001/dvoie-chat-1611/europe-central2"
        else "https://europe-central2-dvoie-chat-1611.cloudfunctions.net"

    /**
     * Текст винятку може містити дані: JSONException — сам розшифрований рядок («Value … of type»), інші — значення в лапках.
     * Розробнику — лише класи, місця в коді й технічний опис (ревю 05.12).
     */
    fun scrub(s: String): String = s.lines().joinToString("\n") { clean(it) }

    private val jsonTok = Regex("\"(message|status|reason|domain)\"(\\s*:\\s*)\"([^\"]{3,})\"|\"([^\"]{3,})\"(\\s*:)?")
    private val longDigits = Regex("\\d{7,}")
    private val keyLike = Regex("[A-Za-z_][A-Za-z0-9_.-]{0,39}")

    /**
     * Очищення одного рядка. Приховуємо все в лапках («…»), крім: (1) ключів JSON (лапки + `:`), щоб було видно тіло
     * відповіді сервера, напр. `{"error": {"code": 403, "message": "Permission denied."}}`; (2) значень ключів
     * message/status/reason/domain — лише якщо це схоже на службовий текст сервера: ≤ 200 символів, без '@' і без
     * рядів цифр довших за 6 (телефони, id). Решта лишається замаскованою.
     */
    internal fun clean(line: String): String =
        line.replace(Regex("""Value .+? of type"""), "Value … of type")
            .replace(Regex("""(at character \d+ of ).*"""), "$1…")
            .replace(Regex("""(Unterminated|Expected|Unexpected)([^:]*?) (at|near) .*"""), "$1$2 $3 …")
            .replace(jsonTok) { m ->
                val v = m.groupValues[3]
                when {
                    m.groups[1] != null ->
                        if (v.length <= 200 && '@' !in v && !longDigits.containsMatchIn(v)) m.value
                        else "\"${m.groupValues[1]}\"${m.groupValues[2]}\"…\""
                    // ключ JSON — лише схожий на ідентифікатор (латиниця, цифри, до 40): текст людини ключем не пройде
                    m.groupValues[5].isNotEmpty() && keyLike.matches(m.groupValues[4]) -> m.value
                    else -> "\"…\""
                }
            }
            .replace(Regex("'[^']{3,}'"), "'…'")

    fun send(kind: String, where: String, msg: String = "", stack: String = "", text: String = "") {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return
        Repo.scope.launch(Dispatchers.IO) {
            runCatching {
                val token = user.getIdToken(false).await().token ?: return@runCatching
                val body = JSONObject()
                    .put("k", kind).put("where", where).put("msg", scrub(msg).take(400)).put("stack", scrub(stack).take(4000)).put("text", text.take(2000))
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
