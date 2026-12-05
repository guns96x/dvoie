package ua.dvoie.chat.ai

import ua.dvoie.chat.L

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Помічник у чаті: людина питає текстом або голосом («знайди…», «підрахуй…», «скільки я сьогодні витратив за чеками»).
 *
 * Конфіденційність: переписку цілком НЕ відправляємо. Gemini отримує лише запитання й «інструменти» і сам просить потрібне
 * (function calling): пошук по чату, повідомлення за дати, список фото, «роздивитись» вибрані фото. Застосунок виконує це
 * НА ТЕЛЕФОНІ й віддає тільки знайдене. Запечатані капсули часу не віддаються ніколи.
 * Посилання на повідомлення модель ставить як [[id]] — екран робить із них кнопки «Перейти».
 */
object Assistant {
    data class Turn(val user: Boolean, val text: String, val refs: List<String> = emptyList())

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val showFmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US)

    private val tools = JSONArray().put(JSONObject().put("functionDeclarations", JSONArray()
        .put(fn("search_messages", L("Пошук повідомлень у цьому чаті за словом чи фразою (без урахування регістру). Повертає найновіші збіги."),
            JSONObject().put("query", str(L("слово чи коротка фраза для пошуку"))).put("limit", int(L("скільки результатів, до 50"))), "query"))
        .put(fn("messages_between", L("Усі повідомлення чату за період (включно). Дати у форматі YYYY-MM-DD."),
            JSONObject().put("from_date", str(L("початок, YYYY-MM-DD"))).put("to_date", str(L("кінець, YYYY-MM-DD"))), "from_date", "to_date"))
        .put(fn("list_photos", L("Список фото в чаті за період: id, дата, хто надіслав. Самі фото не повертає."),
            JSONObject().put("from_date", str(L("початок, YYYY-MM-DD"))).put("to_date", str(L("кінець, YYYY-MM-DD"))), "from_date", "to_date"))
        .put(fn("look_at_photos", L("Роздивитись вибрані фото (до 8) і відповісти на питання про них — напр. прочитати суми з чеків."),
            JSONObject().put("ids", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                .put("question", str(L("що саме треба дізнатися з фото"))), "ids", "question"))
    ))

    private fun str(d: String) = JSONObject().put("type", "string").put("description", d)
    private fun int(d: String) = JSONObject().put("type", "integer").put("description", d)
    private fun fn(name: String, d: String, props: JSONObject, vararg req: String) = JSONObject().put("name", name).put("description", d)
        .put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(req.toList())))

    /**
     * Одне запитання. [history] — попередні репліки цієї розмови (щоб можна було уточнювати). [audioWav] — голосове запитання.
     * [onStep] — що зараз робить помічник (для підпису «Шукаю в чаті…»).
     */
    suspend fun ask(ctx: Context, chatId: String?, peerName: String, history: List<Turn>, question: String?, audioWav: ByteArray?,
                    onStep: (String) -> Unit): Turn {
        val now = System.currentTimeMillis()
        val scope = if (chatId != null) L("про свою переписку з «{0}»", peerName.ifBlank { L("співрозмовник") })
            else L("про свою переписку в УСІХ чатах (у результатах поле chat — з ким чат)")
        val system = L("Ти — помічник у приватному месенджері Dvoie. Користувач («я») питає {0}. ", scope) +
            L("Сьогодні {0}. ", SimpleDateFormat("EEEE, dd.MM.yyyy HH:mm", Locale("uk")).format(Date(now))) +
            L("Щоб відповісти, користуйся інструментами: шукай у чаті, бери повідомлення за дати, роздивляйся фото (чеки, документи). ") +
            L("Не вигадуй того, чого немає в результатах. Відповідай українською, коротко й по суті; для підрахунків — коротко покажи, з чого склалась сума. ") +
            L("Коли посилаєшся на конкретне повідомлення чи фото, додай після речення маркер [[id]] з його id. ") +
            L("Якщо просять написати повідомлення (привітання, відповідь, щось зі смайликів) — відповідай лише готовим текстом повідомлення, без пояснень: ") +
            L("його одразу вставлять у поле вводу.")
        val contents = JSONArray()
        history.takeLast(10).forEach { t ->
            contents.put(JSONObject().put("role", if (t.user) "user" else "model").put("parts", JSONArray().put(Gemini.text(t.text))))
        }
        val first = JSONArray()
        if (audioWav != null) first.put(Gemini.text(L("Голосове запитання користувача — у вкладенні."))).put(Gemini.blob("audio/wav", audioWav))
        if (!question.isNullOrBlank()) first.put(Gemini.text(question))
        contents.put(JSONObject().put("role", "user").put("parts", first))

        repeat(8) {
            onStep(L("Думаю…"))
            val body = JSONObject().put("contents", contents).put("tools", tools)
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(Gemini.text(system))))
                .put("generationConfig", JSONObject().put("temperature", 0.2))
            val content = Gemini.converse(ctx, body)
            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
            if (calls.isEmpty()) {
                val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
                val refs = Regex("\\[\\[([^\\]]+)]]").findAll(text).map { it.groupValues[1].trim() }.distinct().toList()
                val clean = text.replace(Regex("\\s*\\[\\[[^\\]]+]]"), "").trim()
                return Turn(false, clean.ifBlank { L("Не знайшов відповіді.") }, refs)
            }
            contents.put(JSONObject().put("role", "model").put("parts", parts))
            val responses = JSONArray()
            calls.forEach { c ->
                val name = c.optString("name"); val args = c.optJSONObject("args") ?: JSONObject()
                val result = runCatching { runTool(ctx, chatId, peerName, name, args, onStep, names()) }
                    .getOrElse { JSONObject().put("error", it.message ?: L("помилка")) }
                responses.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", result)))
            }
            contents.put(JSONObject().put("role", "user").put("parts", responses))
        }
        return Turn(false, L("Не встиг знайти відповідь — спробуйте уточнити запитання."))
    }

    /** Що показати після команди: готовий текст у поле, кілька варіантів на вибір або відповідь із посиланнями. */
    sealed interface Cmd {
        data class Draft(val text: String) : Cmd
        data class Options(val list: List<String>) : Cmd
        data class Answer(val text: String, val refs: List<String>) : Cmd
    }

    private val finals = setOf("write_message", "suggest_messages", "answer")

    private val cmdTools = JSONArray().put(JSONObject().put("functionDeclarations", tools.getJSONObject(0).getJSONArray("functionDeclarations").let { base ->
        val a = JSONArray(); for (i in 0 until base.length()) a.put(base.get(i))
        a.put(fn("recent_messages", L("Останні повідомлення цього чату (найновіші), до 40."), JSONObject().put("count", int(L("скільки, до 40"))), "count"))
        a.put(fn("write_message", L("ФІНАЛ: готовий текст повідомлення від мого імені — його вставлять у поле вводу, я перевірю й надішлю сам."),
            JSONObject().put("text", str(L("готовий текст повідомлення"))), "text"))
        a.put(fn("suggest_messages", L("ФІНАЛ: 2–3 різні варіанти повідомлення на вибір (напр. варіанти відповіді)."),
            JSONObject().put("options", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))), "options"))
        a.put(fn("answer", L("ФІНАЛ: відповідь на питання (пошук, підрахунок, пояснення) і id знайдених повідомлень, якщо є."),
            JSONObject().put("text", str(L("коротка відповідь українською")))
                .put("ids", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))), "text"))
        a
    }))

    /**
     * Команда в чаті голосом або текстом: «напиши, що запізнюсь», «переклади мій текст англійською», «підкажи відповідь»,
     * «скільки я витратив за чеками». Модель сама вирішує, ЩО показати, і завершує одним із фінальних інструментів.
     * [draft] — те, що зараз у полі вводу (на нього посилаються «мій текст», «це»).
     */
    suspend fun command(ctx: Context, chatId: String, peerName: String, draft: String, cmdText: String?, cmdAudio: ByteArray?,
                        onStep: (String) -> Unit): Cmd {
        val now = System.currentTimeMillis()
        val peer = peerName.ifBlank { L("співрозмовник") }
        val system = L("Ти — помічник у приватному месенджері Dvoie, чат користувача («я») з «{0}». ", peer) +
            L("Сьогодні {0}. ", SimpleDateFormat("EEEE, dd.MM.yyyy HH:mm", Locale("uk")).format(Date(now))) +
            L("Користувач дає команду голосом або текстом. Виконай її й ЗАВЕРШИ рівно одним фінальним інструментом: ") +
            L("write_message — якщо треба написати, переписати, виправити чи перекласти повідомлення для надсилання (сам нічого не надсилай); ") +
            L("suggest_messages — якщо доречно дати кілька варіантів (напр. «що відповісти»); ") +
            L("answer — якщо це питання, пошук, підрахунок чи пояснення (додай id знайдених повідомлень). ") +
            L("Дані бери інструментами: recent_messages, search_messages, messages_between, list_photos, look_at_photos. ") +
            L("Пиши повідомлення природно, у манері користувача, мовою, яку просять (за замовчуванням — мовою чату). Не вигадуй фактів. ") +
            (if (draft.isNotBlank()) L("Зараз у полі вводу мій текст (чернетка): «{0}». Якщо команда про «мій текст», «це», «переклади», «виправ» — працюй з ним. ", draft)
             else L("Поле вводу зараз порожнє. "))
        val first = JSONArray()
        if (cmdAudio != null) first.put(Gemini.text(L("Моя команда — у голосовому вкладенні."))).put(Gemini.blob("audio/wav", cmdAudio))
        if (!cmdText.isNullOrBlank()) first.put(Gemini.text(L("Моя команда: {0}", cmdText)))
        val contents = JSONArray().put(JSONObject().put("role", "user").put("parts", first))
        repeat(8) {
            onStep(L("Думаю…"))
            val body = JSONObject().put("contents", contents).put("tools", cmdTools)
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(Gemini.text(system))))
                .put("generationConfig", JSONObject().put("temperature", 0.3))
            val content = Gemini.converse(ctx, body)
            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
            calls.firstOrNull { it.optString("name") in finals }?.let { f ->
                val a = f.optJSONObject("args") ?: JSONObject()
                fun arr(k: String) = a.optJSONArray(k)?.let { x -> (0 until x.length()).map { x.optString(it) } }.orEmpty().filter { it.isNotBlank() }
                return when (f.optString("name")) {
                    "write_message" -> Cmd.Draft(a.optString("text").trim())
                    "suggest_messages" -> Cmd.Options(arr("options").take(3))
                    else -> Cmd.Answer(a.optString("text").trim().ifBlank { L("Не знайшов відповіді.") }, arr("ids"))
                }
            }
            if (calls.isEmpty()) {
                val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
                return Cmd.Answer(text.ifBlank { L("Не зрозумів команду — скажіть інакше.") }, emptyList())
            }
            contents.put(JSONObject().put("role", "model").put("parts", parts))
            val responses = JSONArray()
            calls.forEach { c ->
                val name = c.optString("name"); val args = c.optJSONObject("args") ?: JSONObject()
                val result = runCatching { runTool(ctx, chatId, peerName, name, args, onStep, names()) }
                    .getOrElse { JSONObject().put("error", it.message ?: L("помилка")) }
                responses.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", result)))
            }
            contents.put(JSONObject().put("role", "user").put("parts", responses))
        }
        return Cmd.Answer(L("Не встиг — спробуйте сказати коротше."), emptyList())
    }

    private fun range(args: JSONObject): Pair<Long, Long> {
        fun d(k: String) = runCatching { dayFmt.parse(args.optString(k))!!.time }.getOrNull()
        val from = d("from_date") ?: Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
        val to = (d("to_date") ?: from) + 86_400_000L - 1
        return from to to
    }

    private fun Msg.sealed() = once || (!fromMe && openAt > System.currentTimeMillis())

    /** Що НЕ можна віддавати ШІ: запечатані капсули, захищені чати, повідомлення людей, що заборонили ШІ. */
    private fun Msg.allowed() = !sealed() && ua.dvoie.chat.ui.ChatSafety.aiBlocked(chatId, !fromMe) == null

    private suspend fun names(): Map<String, String> = Repo.dao.chats().associate { it.chatId to it.peerName }

    private fun row(m: Msg, peer: String, names: Map<String, String>, all: Boolean) = JSONObject().put("id", m.id).put("date", showFmt.format(Date(m.ts)))
        .put("from", if (m.fromMe) L("я") else (if (all) names[m.chatId] ?: L("співрозмовник") else peer)).put("type", m.type)
        .also { if (all) it.put("chat", names[m.chatId] ?: "") }
        .put("text", (m.text ?: m.transcript ?: m.fileName ?: "").take(400))

    private suspend fun runTool(ctx: Context, chatId: String?, peer: String, name: String, a: JSONObject, onStep: (String) -> Unit,
                                names: Map<String, String>): JSONObject {
        val dao = Repo.dao
        val all = chatId == null
        return when (name) {
            "recent_messages" -> {
                onStep(L("Читаю останні повідомлення…"))
                val list = dao.lastIn(chatId ?: return JSONObject().put("error", L("немає чату")), a.optInt("count", 20).coerceIn(1, 40))
                    .filter { it.allowed() && it.type != "call" }.reversed()
                JSONObject().put("messages", JSONArray(list.map { row(it, peer, names, all) }))
            }
            "search_messages" -> {
                onStep(L("Шукаю «{0}»…", a.optString("query")))
                val q = "%" + a.optString("query").trim() + "%"
                val lim = a.optInt("limit", 30).coerceIn(1, 50)
                val list = (if (all) dao.searchAll(q, lim) else dao.searchIn(chatId!!, q, lim)).filter { it.allowed() }
                JSONObject().put("results", JSONArray(list.map { row(it, peer, names, all) }))
            }
            "messages_between" -> {
                onStep(L("Читаю повідомлення за період…"))
                val (f, t) = range(a)
                val list = (if (all) dao.betweenAll(f, t, 400) else dao.between(chatId!!, f, t, 300)).filter { it.allowed() && it.type != "call" }
                JSONObject().put("messages", JSONArray(list.map { row(it, peer, names, all) })).put("count", list.size)
            }
            "list_photos" -> {
                onStep(L("Дивлюсь, які є фото…"))
                val (f, t) = range(a)
                val list = (if (all) dao.photosAll(f, t, 40) else dao.photosBetween(chatId!!, f, t, 40)).filter { it.allowed() }
                JSONObject().put("photos", JSONArray(list.map {
                    JSONObject().put("id", it.id).put("date", showFmt.format(Date(it.ts))).put("from", if (it.fromMe) L("я") else (if (all) names[it.chatId] ?: "" else peer))
                }))
            }
            "look_at_photos" -> {
                val ids = a.optJSONArray("ids")?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }.orEmpty().take(8)
                onStep(L("Роздивляюсь {0} фото…", ids.size))
                val photos = ids.mapNotNull { dao.msg(it) }.filter { (all || it.chatId == chatId) && it.type == "image" && it.localPath != null && it.allowed() }
                if (photos.isEmpty()) return JSONObject().put("error", L("фото не знайдено"))
                val parts = JSONArray().put(Gemini.text(a.optString("question") + L("\nДля кожного фото вкажи його id з підпису.")))
                withContext(Dispatchers.IO) {
                    photos.forEach { p ->
                        parts.put(Gemini.text(L("Фото id={0}, {1}:", p.id, showFmt.format(Date(p.ts)))))
                        parts.put(Gemini.blob("image/jpeg", Gemini.shrinkJpeg(p.localPath!!)))
                    }
                }
                JSONObject().put("answer", Gemini.generate(ctx, parts, Gemini.Tier.MAIN))
            }
            else -> JSONObject().put("error", L("невідомий інструмент"))
        }
    }
}
