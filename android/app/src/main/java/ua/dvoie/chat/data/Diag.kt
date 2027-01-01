package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Помилки, падіння й відгуки — розробнику, анонімно (функція `diag` → журнал Cloud Logging, ~30 днів).
 * Без uid (сервер ставить лише коротку мітку-хеш) і без вмісту повідомлень. Читає агент: tools/diag/report.py.
 * Крім цього, як і раніше, копія лишається в приватному розділі акаунта (users/{uid}/private/err_*).
 */
object Diag {
    private val base get() = ua.dvoie.chat.DvoieApp.functions

    /**
     * Текст винятку може містити дані: JSONException — сам розшифрований рядок («Value … of type»), інші — значення в лапках, назву файла, адресу.
     * Розробнику — лише класи, місця в коді й технічний опис (ревю 05.12, 23.12): сумнівне ховаємо, бо місце збою однаково видно зі стека.
     * [own] — опис склав сам застосунок ([Tech]): слова в ньому наші, а не людини.
     */
    fun scrub(s: String, own: Boolean = false): String = s.lines().withIndex().joinToString("\n") { (n, l) -> if (frame.matches(l)) l else clean(l.take(1_500)).let { if (own) it else plain(it, n == 0) } }

    private val frame = Regex("""\s*(at [\w.$<>/-]+\([\x00-\x7F&&[^()]]*\)|- (waiting|locked|sleeping)[\x00-\x7F]*|(native: )?#\d+ pc [\x00-\x7F]*|\.\.\. \d+ more)\s*""")
    private val jsonTok = Regex("\"(message|status|reason|domain)\"(\\s*:\\s*)\"([^\"]+)\"|\"([^\"]+)\"(\\s*:)?")
    /** Так говорять сервери; усе інше в полі message — можливо, чиїсь слова. */
    private val server = Regex("permission|denied|quota|unauthenticated|unauthorized|not found|not exist|exceeded|invalid|expired|unavailable|internal error|deadline|precondition|too large|already exists|forbidden|bad request|credential|rate limit", RegexOption.IGNORE_CASE)
    private val code = Regex("[A-Za-z0-9_.:/-]{1,80}")
    private val longDigits = Regex("\\d{7,}")
    private val quotes = Regex("[«„“‘‹][^»”“’›\\n]*(?:[»”“’›]|$)")             // «ялинки», “лапки”, ‘одинарні’ — і незакриті теж
    private val mail = Regex("[^\\s@<>()\"]+@[^\\s@<>()\"]+\\.[A-Za-z]{2,}")
    private val link = Regex("""(\w+://[^/\s"?#]+)[/?#][^\s"]*""")              // лише сайт: шлях і параметри можуть бути чиїмись
    /** Шлях до файла — до «: » або дужки з причиною: у назві бувають і пробіли, і дужки. */
    private val path = Regex("""(?<![\w.)/])/(?=[^\s/])[^\n]*?(?=: |:?$| \((?:No |Permission|Is a|Not a|Read-only|File |Too many|Operation|Input/output|Invalid|Function|Transport)[^()]*\))""")
    private val ownDir = Regex("""/data/(?:user/\d+|data)/ua\.dvoie\.chat[\w.]*/(?:[\w.-]+/)*""")
    private val idName = Regex("""[0-9a-f-]{4,}(?:_\w)?\.\w{1,5}""")               // так файли називаємо ми самі
    private val ext = Regex("""\.[A-Za-z0-9]{1,5}$""")
    private fun file(p: String): String {
        if (Regex("/(apex|system|vendor|product|data/app|dev|proc)/").matchesAt(p, 0)) return p
        val dir = ownDir.matchAt(p, 0)?.value; val name = if (dir == null) "" else p.substring(dir.length)
        return if (dir != null && (name.isEmpty() || idName.matches(name))) p else (dir ?: "/") + "…" + ext.find(p)?.value.orEmpty()
    }
    /** Слова не латиницею — майже завжди людські: імена, повідомлення, назви. */
    private val words = Regex("""[\p{L}\d'’ʼ]*[\p{L}&&[^\x00-\x7F]](?:[\p{L}\d'’ʼ .,!?-]*[\p{L}\d!?])?""")
    private val uid = Regex("(?<![A-Za-z0-9])(?=[A-Za-z]*\\d)(?=\\d*[A-Za-z])[A-Za-z0-9]{20,}(?![A-Za-z0-9])")      // мітки людей у Firebase
    private val place = Regex("""-?\d{1,3}\.\d{4,}""")                                                            // координати
    private val phone = Regex("""\+?\d[\d ()-]{7,}\d""")
    /**
     * Опис винятку, якого ми не складали: лишаються клас, коди й слова зі словника техніки, решта — «…». Так не проходить і чуже латиницею:
     * «invalid ticket, call Oksana» → «invalid …». Краще загубити слово з опису, ніж винести чиєсь: місце збою видно зі стека.
     */
    private fun plain(l: String, first: Boolean): String {
        val head = (if (first) Regex("""^\s*[A-Za-z_][\w.$]*(?=:|$)""") else Regex("""^\s*(?:Caused by|Suppressed): [A-Za-z_][\w.$]*(?=:|$)""")).find(l)?.value.orEmpty()   // назва класу (стиснена — «bf7»)
        return head + l.substring(head.length).replace(words, "…").replace(token) { m -> if (technical(m.value)) m.value else "…" }.replace(Regex("""…(?:[\s,.;:!?]*…)+"""), "…")
    }
    private val token = Regex("""[A-Za-z][\w.$'’-]*""")
    private fun technical(w: String): Boolean {
        val t = w.trimEnd('.', '-', '\''); if (t.lowercase() in vocabulary) return true
        return Regex("E[A-Z]{3,12}").matches(t) || Regex("[A-Z]+(?:_[A-Z]+)+").matches(t) || Regex("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*\\.[A-Za-z][\\w$]*").matches(t) || Regex("(?:[A-Z][a-z0-9]+){2,}|[A-Z]{2,}[a-z]\\w*").matches(t) && Regex("Exception|Error|Object|Array|String|Service|Activity|Socket|Stream|Buffer|Player|Codec|Manager|State").containsMatchIn(t)
    }
    private val vocabulary = """full access files media cache share emulated tmp dat pdf jpg jpeg png webp gif mp4 m4a ogg opus wav txt zip apk db so lib system apex bionic dispatching responding waited blocked reason restart signals native abort fault addr
        caused suppressed projects databases documents users groups messages private notes a an and any api app argument array as at attempt auth authentication available bad be because been before bitmap body boolean buffer by byte bytes cache call camera cancelled canceled cannot can
        certificate class client close closed code codec column component configure connect connection constraint content context conversion converted corrupt corrupted could count current cursor data database deadline decode decoder default
        deleted denied destroyed detected device did directory disabled disk does doesn't document domain double due during empty encoder end enough error exceeded execute exist existing exists expected expired extractor failed failure
        false field file finished firebase firestore float for forbidden format found frame from function get google grpc handler has have header host http https id illegal in index init initialized input insert instance insufficient int
        integer internal interrupted into invalid io is item java json key kotlin layout length libsignal limit line list loaded location lock locked long lost main match maximum memory message method missing mode more must native network no
        not null number object of offline on only open operation or out output overflow pack package parameter parse path peer permission permissions player pointer position precondition prepare prepared process processing protocol provider
        query quota range rate read reached reason receive received reference refused registered request required reset resolve resource response result retry returned row running schema second seconds security seek server service session set
        signal size socket source space sql sqlite ssl stack start started state status still stop stopped storage stream string surface syntax system table terminated text than that the this thread time timed timeout tls to token too track
        transaction true truncated type unable unavailable unexpected uninitialized unknown unsupported unterminated upload url use used user uses value values version video view wait waiting was while window with without work write
        writing wrong zero ms kb mb fd get post put enospc missingorinsufficient insufficientpermissions uri name lateinit property accessed initialised""".split(Regex("\\s+")).toHashSet()
    private val keyLike = Regex("[A-Za-z_][A-Za-z0-9_.-]{0,39}")

    /**
     * Очищення одного рядка. Приховуємо все в лапках, крім ключів JSON (лапки + `:`), щоб було видно будову відповіді сервера, і значень ключів
     * message/status/reason/domain — лише якщо це справді службовий текст: код або відома фраза сервера латиницею, без пошти й довгих чисел.
     */
    internal fun clean(line: String): String =
        line.replace(quotes, "«…»").replace(mail, "…@…").replace(link, "$1/…").replace(path) { file(it.value) }
            .replace(Regex("""Value .+? of type"""), "Value … of type")
            .replace(Regex("""(at character \d+ of ).*"""), "$1…")
            .replace(Regex("""(Unterminated|Expected|Unexpected)([^:]*?) (at|near) .*"""), "$1$2 $3 …")
            .replace(jsonTok) { m ->
                val key = m.groupValues[1]; val v = m.groupValues[3]
                when {
                    key.isNotEmpty() -> if (!longDigits.containsMatchIn(v) && (if (key == "message") v.length <= 200 && v.all { it.code in 32..126 } && '@' !in v && server.containsMatchIn(v) else code.matches(v))) m.value
                        else "\"$key\"${m.groupValues[2]}\"…\""
                    // ключ JSON — лише схожий на ідентифікатор (латиниця, цифри, до 40): текст людини ключем не пройде
                    m.groupValues[5].isNotEmpty() && keyLike.matches(m.groupValues[4]) -> m.value
                    else -> "\"…\""
                }
            }
            .replace(Regex("'[^']+'"), "'…'").replace(uid, "#id").replace(place, "#.#").replace(phone, "#")

    /** Ще не ввійшли: надіслати нікому. */
    const val NO_USER = -2

    /** Відгук людини чи разовий запис: без черги (збої йдуть через [Reports]). */
    fun send(kind: String, where: String, msg: String = "", stack: String = "", text: String = "") {
        Repo.scope.launch(Dispatchers.IO) { post(kind, where, scrub(msg).take(400), scrub(stack).take(4000), text.take(2000)) }
    }

    /**
     * Не вдається ввійти. Входу немає — немає й токена, і звичайний [post] такого не прийме: про людину, яка так і не ввійшла, ми не дізналися б ніколи.
     * Йде лише код невдачі з нашого переліку, модель телефона й версія — без жодної мітки людини. Сервер ще не має цієї функції — просто нічого не станеться.
     */
    fun trouble(why: String, n: Int) {
        if (!Metrics.enabled.value) return
        val code = why.filter { it.code in 32..126 }.take(80)
        Repo.scope.launch(Dispatchers.IO) { runCatching {
            val c = URL("$base/signinTrouble").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5000; c.readTimeout = 5000; c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(JSONObject().put("why", code).put("n", n).put("app", ua.dvoie.chat.BuildConfig.VERSION_NAME).put("vc", ua.dvoie.chat.BuildConfig.VERSION_CODE)
                    .put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}").put("sdk", android.os.Build.VERSION.SDK_INT).toString().toByteArray()) }
                c.responseCode
            } finally { c.disconnect() }
        } }
    }

    /** Код відповіді сервера; -1 — не дійшло, [NO_USER] — немає входу. Тексти вже мають бути очищені ([scrub]). */
    suspend fun post(kind: String, where: String, msg: String, stack: String, text: String, at: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        runCatching {
            val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return@withContext NO_USER
            val token = user.getIdToken(false).await().token ?: return@withContext NO_USER
            val body = JSONObject().put("w", Metrics.tag(if (kind == "fb") "tag_fb" else "tag"))
                .put("k", kind).put("where", where).put("msg", msg).put("stack", stack).put("text", text)
                .put("app", ua.dvoie.chat.BuildConfig.VERSION_NAME + if (ua.dvoie.chat.BuildConfig.DEBUG) "-debug" else "")
                .put("vc", ua.dvoie.chat.BuildConfig.VERSION_CODE)
                .put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}").put("sdk", android.os.Build.VERSION.SDK_INT)
                .put("t", if (kind == "use") at / 3_600_000L * 3_600_000L else at)   // статистиці досить години
            val c = URL("$base/diag").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5000; c.readTimeout = 5000
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                c.responseCode.also { Quality.clock(c.date) }   // за годинником сервера міряємо затримку сповіщень
            } finally { c.disconnect() }
        }.getOrDefault(-1)
    }
}
