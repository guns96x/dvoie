package ua.dvoie.chat.ai

import ua.dvoie.chat.L

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Backup
import ua.dvoie.chat.data.Msg
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Помічник на Gemini з ВЛАСНИМ безкоштовним ключем людини (Google AI Studio). Усі функції ШІ в Dvoie — тут:
 * голос → текст (media/Transcribe.kt), переклад, текст із фото, «коротко про непрочитане», виправлення тексту.
 *
 * Правила: запит іде лише після явного натискання; телефон звертається до Gemini напряму (сервер Dvoie не бере участі
 * й нічого не платить); ліміти — особисті в кожного. Ключ зберігається обгорнутим ключем Android Keystore ([Backup.wrap]).
 * Швидкість: два рівні ([Tier]). FAST (переклад, підказки, виправлення, фото) — Flash-Lite; MAIN (голос, пошук по чату) — Flash.
 * «Роздуми» (thinking) у моделей 2.5 вимикаємо: для таких задач вони лише додають 5–15 секунд.
 * Назви моделей у Google змінюються — пробуємо список по черзі й запам'ятовуємо першу робочу для кожного рівня.
 */
object Gemini {
    enum class Tier(val models: List<String>) {
        FAST(listOf("gemini-2.5-flash-lite", "gemini-2.0-flash-lite", "gemini-2.0-flash", "gemini-flash-lite-latest", "gemini-2.5-flash")),
        MAIN(listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-flash-latest")),
        /** Малювання картинок (печатка). */
        IMAGE(listOf("gemini-2.5-flash-image", "gemini-2.5-flash-image-preview", "gemini-2.0-flash-preview-image-generation")),
    }
    const val KEY_PAGE = "https://aistudio.google.com/apikey"

    /** Змінюється, коли ключ додали/прибрали — щоб екрани перемалювались. */
    val keyVersion = mutableIntStateOf(0)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("transcribe", Context.MODE_PRIVATE)
    fun hasKey(ctx: Context) = sp(ctx).getString("gemini", null) != null
    private fun key(ctx: Context): String? = sp(ctx).getString("gemini", null)?.let { runCatching { String(Backup.unwrap(Crypto.b64d(it))) }.getOrNull() }
    fun keyHint(ctx: Context): String? = key(ctx)?.let { "…" + it.takeLast(4) }

    /** Перевірити ключ коротким запитом і зберегти. Повертає текст помилки або null. */
    suspend fun saveKey(ctx: Context, raw: String): String? = withContext(Dispatchers.IO) {
        val k = raw.trim().filter { !it.isWhitespace() }
        if (k.length < 20) return@withContext L("Це не схоже на ключ — скопіюйте його повністю")
        val err = runCatching { call(null, k, JSONArray().put(JSONObject().put("text", L("Відповідай одним словом: так"))), Tier.FAST) }.exceptionOrNull()
        if (err != null) return@withContext err.message
        sp(ctx).edit().putString("gemini", Crypto.b64e(Backup.wrap(k.toByteArray()))).apply()
        keyVersion.intValue++
        null
    }

    fun removeKey(ctx: Context) {
        sp(ctx).edit().remove("gemini").remove("model").remove("model_FAST").remove("model_MAIN").apply(); keyVersion.intValue++
    }

    /** Запит до Gemini з ключем людини. [parts] — текст і/або вкладення (inline_data). */
    suspend fun generate(ctx: Context, parts: JSONArray, tier: Tier = Tier.FAST): String = withContext(Dispatchers.IO) {
        val k = key(ctx) ?: error(L("Спершу підключіть свій ключ Gemini"))
        call(ctx, k, parts, tier)
    }

    /** Повний запит (кілька реплік, інструменти) — для пошуку по чату. Повертає першого кандидата (content). */
    suspend fun converse(ctx: Context, body: JSONObject, tier: Tier = Tier.MAIN): JSONObject = withContext(Dispatchers.IO) {
        val k = key(ctx) ?: error(L("Спершу підключіть свій ключ Gemini"))
        request(ctx, k, body, tier).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content") ?: JSONObject()
    }

    /** Намалювати картинку за описом (для печатки). Повертає байти PNG/JPEG. */
    suspend fun image(ctx: Context, prompt: String): ByteArray = withContext(Dispatchers.IO) {
        val k = key(ctx) ?: error(L("Спершу підключіть свій ключ Gemini"))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(text(prompt)))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
        val ps = request(ctx, k, body, Tier.IMAGE).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: error(L("Gemini не намалював картинку — спробуйте інший опис"))
        for (i in 0 until ps.length()) {
            val d = ps.getJSONObject(i).let { it.optJSONObject("inlineData") ?: it.optJSONObject("inline_data") } ?: continue
            d.optString("data").takeIf { it.isNotEmpty() }?.let { return@withContext Crypto.b64d(it) }
        }
        error(L("Gemini не намалював картинку — спробуйте інший опис"))
    }

    fun text(t: String) = JSONObject().put("text", t)
    fun blob(mime: String, data: ByteArray) = JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", Crypto.b64e(data)))

    // ---------------- готові дії ----------------

    /** Мови для перекладу: код → назва (у знахідному відмінку для підказки моделі). */
    val languages = linkedMapOf(
        "uk" to L("Українська"), "en" to L("Англійська"), "pl" to L("Польська"), "de" to L("Німецька"),
        "ru" to L("Російська"), "fr" to L("Французька"), "es" to L("Іспанська"), "it" to L("Італійська"),
    )

    /** Що зараз перекладається (id повідомлення) і де людина попросила показати оригінал. Сам переклад — у Msg.translation. */
    val translating = mutableStateMapOf<String, Boolean>()
    val showOriginal = mutableStateMapOf<String, Boolean>()

    /** Остання мова, на яку людина перекладала свій текст. */
    fun lastLang(ctx: Context) = sp(ctx).getString("lastLang", "en") ?: "en"
    fun setLastLang(ctx: Context, code: String) = sp(ctx).edit().putString("lastLang", code).apply()

    suspend fun translate(ctx: Context, text: String, to: String): String = generate(ctx, JSONArray().put(text(
        L("Переклади повідомлення з месенджера на мову: {0}. Збережи тон, емодзі, імена й форматування. ", languages[to] ?: to) +
            L("Відповідай лише перекладом, без пояснень і лапок.\n\n{0}", text)))).trim()

    /** Переклад вхідного на українську (якщо вже українською — на англійську) і збереження в Msg.translation. */
    suspend fun translateIncoming(ctx: Context, m: Msg): String {
        val src = m.text ?: m.transcript ?: error(L("Немає тексту для перекладу"))
        val out = generate(ctx, JSONArray().put(text(
            L("Переклади повідомлення на українську мову. Якщо воно вже українською — переклади на англійську. Збережи тон, емодзі й імена. ") +
                L("Відповідай лише перекладом, без пояснень і лапок.\n\n{0}", src)))).trim()
        if (out.isNotBlank()) { ua.dvoie.chat.data.Repo.dao.setTranslation(m.id, out); showOriginal.remove(m.id) }
        return out
    }

    /** Три короткі варіанти відповіді на останні повідомлення — у манері самої людини. */
    suspend fun replies(ctx: Context, recent: List<Msg>, peerName: String): List<String> {
        val lines = recent.sortedBy { it.ts }.takeLast(14).mapNotNull { m ->
            val body = m.text ?: m.transcript ?: return@mapNotNull null
            (if (m.fromMe) L("Я") else peerName.ifBlank { L("Співрозмовник") }) + ": " + body.take(400)
        }
        if (lines.isEmpty()) error(L("Немає на що відповідати"))
        val raw = generate(ctx, JSONArray().put(text(
            L("Ось кінець переписки в месенджері. Запропонуй 3 короткі варіанти МОЄЇ наступної відповіді — природно, тією ж мовою й у моїй ") +
                L("манері (якщо пишу просто — просто; емодзі — лише якщо я їх вживаю). Різні за змістом: напр. згода, уточнення, тепла реакція. ") +
                L("Відповідай рівно трьома рядками, кожен — готовий текст повідомлення, без нумерації й лапок.\n\n") + lines.joinToString("\n"))))
        return threeLines(raw)
    }

    /** Відповідь з моделі «трьома рядками» → список; прибираємо лише маркери списку («1.», «2)», «-», «•»), а не цифри в тексті. */
    private fun threeLines(raw: String): List<String> {
        val marker = Regex("""^\s*(?:[-•*]|\d{1,2}[.)])\s+""")
        return raw.lines().map { it.replace(marker, "").trim().trim('"', '«', '»') }.filter { it.isNotBlank() }.take(3)
    }

    /** Три різні варіанти моєї відповіді саме на це повідомлення (згода, уточнення, тепла реакція). */
    suspend fun replyOptions(ctx: Context, m: Msg, peerName: String): List<String> = threeLines(onMessage(ctx, m,
        L("Запропонуй 3 різні короткі варіанти моєї відповіді на це повідомлення — природно, тією ж мовою, що й повідомлення ") +
            L("(або українською), різні за змістом: напр. згода, уточнення, тепла реакція. Відповідай рівно трьома рядками, ") +
            L("кожен — готовий текст відповіді, без нумерації й лапок."), peerName))

    /**
     * Довільне прохання щодо одного повідомлення («поясни», «порахуй», «склади відповідь»…). Віддаємо лише це повідомлення:
     * текст / розшифровку, фото або звук (голосове, кружечок, відео — якщо ще немає розшифровки).
     */
    suspend fun onMessage(ctx: Context, m: Msg, ask: String, peerName: String, askAudio: ByteArray? = null): String {
        val who = if (m.fromMe) L("я") else peerName.ifBlank { L("співрозмовник") }
        val parts = JSONArray().put(text(
            L("Ось одне повідомлення з мого особистого месенджера (автор: {0}). Виконай моє прохання щодо нього. ", who) +
                L("Відповідай українською, якщо не прошу іншою мовою, коротко й по суті. Якщо прошу написати відповідь — дай лише готовий текст ") +
                L("відповіді від мого імені, без пояснень і лапок.\n\nМоє прохання: {0}", ask)))
        val body = m.text ?: m.transcript
        if (body != null) parts.put(text(L("Повідомлення:\n{0}", body)))
        val path = m.localPath
        val tier = when {
            m.type == "image" && path != null -> {
                parts.put(blob("image/jpeg", withContext(Dispatchers.IO) { shrinkJpeg(path) })); Tier.FAST
            }
            m.type in setOf("voice", "round", "video") && m.transcript == null && path != null -> {
                parts.put(text(L("Звук повідомлення — у вкладенні."))).put(blob("audio/wav", withContext(Dispatchers.IO) { ua.dvoie.chat.media.Transcribe.wav16k(path) }))
                Tier.MAIN
            }
            else -> Tier.FAST
        }
        if (body == null && parts.length() == 1) error(L("У цьому повідомленні немає з чим працювати"))
        if (askAudio != null) parts.put(text(L("Моє прохання сказане голосом — це ОСТАННЄ аудіо у вкладеннях."))).put(blob("audio/wav", askAudio))
        return generate(ctx, parts, if (askAudio != null) Tier.MAIN else tier).trim()
    }

    /** Як переписати свій текст. */
    enum class Style(val label: String, val prompt: String) {
        FIX(L("Виправити"), L("Виправ орфографічні, пунктуаційні й граматичні помилки. Не змінюй зміст, мову, тон, емодзі й сленг.")),
        WARM(L("Тепліше"), L("Перепиши тепліше й дружніше, тією ж мовою, приблизно тієї ж довжини. Емодзі — доречно й небагато.")),
        POLITE(L("Ввічливіше"), L("Перепиши ввічливо й ділово, тією ж мовою, без зайвої офіційщини.")),
        SHORT(L("Коротше"), L("Скороти, залишивши головне, тією ж мовою.")),
        COMPOSE(L("Написати за описом"), L("Це опис того, що я хочу написати. Напиши саме повідомлення від мого імені — природно, тією ж мовою, ") +
            L("емодзі — якщо доречно або якщо про них просять.")),
    }

    suspend fun rewrite(ctx: Context, t: String, style: Style): String = generate(ctx, JSONArray().put(text(
        style.prompt + L(" Відповідай лише готовим текстом повідомлення, без пояснень і лапок.\n\n{0}", t)))).trim()

    /** Текст із фото (документ, накладна, табличка, скриншот). */
    suspend fun ocr(ctx: Context, path: String): String {
        val jpeg = withContext(Dispatchers.IO) { shrinkJpeg(path) }
        return generate(ctx, tier = Tier.FAST, parts = JSONArray()
            .put(text(L("Випиши весь текст із цього зображення так, як він написаний, зберігаючи рядки й порядок. ") +
                L("Таблиці — рядками через « | ». Нічого не додавай і не пояснюй. Якщо тексту немає — відповідай «Тексту немає».")))
            .put(blob("image/jpeg", jpeg))).trim()
    }

    /** Коротко про купу непрочитаних. */
    suspend fun summarize(ctx: Context, msgs: List<Msg>, peerName: String): String {
        val lines = msgs.sortedBy { it.ts }.mapNotNull { m ->
            val who = if (m.fromMe) L("Я") else peerName.ifBlank { L("Співрозмовник") }
            val body = m.text ?: m.transcript ?: when (m.type) {
                "image" -> L("[фото]"); "video" -> L("[відео]"); "voice" -> L("[голосове]"); "round" -> L("[кружечок]")
                "file" -> L("[файл {0}]", m.fileName ?: ""); "location", "live" -> L("[геопозиція]"); "sticker", "gif" -> null; else -> null
            } ?: return@mapNotNull null
            "$who: $body"
        }
        if (lines.isEmpty()) error(L("Немає що підсумовувати"))
        return generate(ctx, JSONArray().put(text(
            L("Ось непрочитані повідомлення з особистого чату. Коротко, 2–5 пунктами українською, перекажи головне: що питають, ") +
                L("про що домовились, що треба зробити (дати й час — обов'язково). Без вступу.\n\n") + lines.joinToString("\n").take(24_000)))).trim()
    }

    // ---------------- нутрощі ----------------

    internal fun shrinkJpeg(path: String): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 2400) s *= 2
        var b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: error(L("Не вдалося відкрити фото"))
        // фото з камери часто лежить «боком» із позначкою повороту в EXIF — без неї ШІ читав чек чи документ перевернутим
        val rot = runCatching { androidx.exifinterface.media.ExifInterface(path).rotationDegrees }.getOrDefault(0)
        if (rot != 0) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true)
        val k = 1800f / maxOf(b.width, b.height)
        val sc = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
        return ByteArrayOutputStream().also { sc.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private fun call(ctx: Context?, key: String, parts: JSONArray, tier: Tier): String {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0.3))
        val ps = request(ctx, key, body, tier).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return (0 until ps.length()).joinToString("") { ps.getJSONObject(it).optString("text") }
    }

    private fun request(ctx: Context?, key: String, body: JSONObject, tier: Tier): JSONObject {
        val remembered = ctx?.let { sp(it).getString("model_${tier.name}", null) }?.takeIf { it in tier.models }
        val order = listOfNotNull(remembered) + tier.models.filter { it != remembered }
        var last: Exception? = null
        for (model in order) {
            // «роздуми» вимикаємо там, де вони є (2.5); старші моделі такого параметра не знають
            val gc = body.optJSONObject("generationConfig") ?: JSONObject().also { body.put("generationConfig", it) }
            if (model.startsWith("gemini-2.5") && !model.contains("image")) gc.put("thinkingConfig", JSONObject().put("thinkingBudget", 0)) else gc.remove("thinkingConfig")
            val c = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = if (tier == Tier.FAST) 45_000 else 150_000
                setRequestProperty("Content-Type", "application/json"); setRequestProperty("x-goog-api-key", key)
            }
            try {
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            } catch (e: java.io.IOException) { throw IllegalStateException(L("Немає зв'язку — спробуйте пізніше")) }
            val code = c.responseCode
            if (code == 404) { last = IllegalStateException(L("Модель {0} недоступна", model)); continue }
            if (code != 200) {
                val err = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
                throw IllegalStateException(when {
                    code == 400 && err.contains("API_KEY_INVALID") -> L("Ключ Gemini недійсний — підключіть заново в налаштуваннях")
                    code == 400 && err.contains("location", true) -> L("Gemini недоступний у вашому регіоні")
                    code == 403 -> L("Ключ не має доступу до Gemini")
                    code == 429 -> L("Безкоштовний ліміт Gemini на зараз вичерпано — спробуйте пізніше")
                    else -> L("Gemini не відповів ({0})", code)
                })
            }
            ctx?.let { sp(it).edit().putString("model_${tier.name}", model).apply() }
            return JSONObject(c.inputStream.bufferedReader().readText())
        }
        throw last ?: IllegalStateException(L("Gemini не відповів"))
    }
}
