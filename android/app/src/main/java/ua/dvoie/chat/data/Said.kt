package ua.dvoie.chat.data

import ua.dvoie.chat.L

/** Помилка, текст якої написано для людини: показати можна дослівно. */
open class Said(message: String) : IllegalStateException(message)
/** Те саме, але тимчасове: зачекати й спробувати ще раз має сенс. */
class Busy(message: String) : Said(message)

/** Технічний опис, який склав сам застосунок: слів людини тут немає, тож у звіті він лишається цілим ([Diag.scrub]). */
class Tech(message: String) : IllegalStateException(message)

fun say(message: String): Nothing = throw Said(message)

/**
 * Виняток → фраза для людини: що сталося й що робити. Технічний текст («PERMISSION_DENIED: Missing or insufficient…») людині не показуємо —
 * він іде у звіт розробнику. [where] — місце для звіту; без нього лише переклад.
 */
fun human(e: Throwable, where: String? = null): String {
    if (e is Said) return e.message!!
    val chain = generateSequence(e) { it.cause }.take(6).toList()
    val text = chain.joinToString(" ") { "${it.javaClass.simpleName} ${it.message}" }
    return when (kindOf(text)) {
        "net" -> L("Немає зв'язку. Перевірте інтернет і спробуйте ще раз.")
        "space" -> L("На телефоні закінчилося місце. Звільніть трохи й спробуйте ще раз.")
        "limit" -> L("Забагато спроб поспіль. Зачекайте кілька хвилин.")
        "memory" -> L("Телефону забракло пам'яті. Закрийте інші застосунки й спробуйте ще раз.")
        "denied" -> { where?.let { Repo.logError(it, e) }; L("Сервер відхилив запит. Перевірте, чи оновлено Dvoie, і спробуйте ще раз.") }
        "gone" -> L("Файла вже немає. Попросіть надіслати його ще раз.")
        else -> { where?.let { Repo.logError(it, e) }
            if (where != null && Reports.enabled.value) L("Щось пішло не так. Розробник отримає опис збою.") else L("Щось пішло не так. Спробуйте ще раз.") }
    }
}

/** Вид помилки за класом і текстом усього ланцюжка причин. */
internal fun kindOf(t: String): String? = when {
    Regex("ENOSPC|No space left").containsMatchIn(t) -> "space"
    Regex("OutOfMemory").containsMatchIn(t) -> "memory"
    Regex("RESOURCE_EXHAUSTED|too many|TooManyRequests|quota|\\b429\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "limit"
    Regex("UnknownHost|SocketTimeout|ConnectException|SocketException|SSLException|SSLHandshake|FirebaseNetwork|UNAVAILABLE|client is offline|retry limit|Unable to resolve|network error|TimeoutCancellation",
        RegexOption.IGNORE_CASE).containsMatchIn(t) -> "net"
    Regex("PERMISSION_DENIED|insufficient permissions|does not have permission|\\b403\\b", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "denied"
    Regex("Object does not exist|FileNotFound|ENOENT", RegexOption.IGNORE_CASE).containsMatchIn(t) -> "gone"
    else -> null
}
