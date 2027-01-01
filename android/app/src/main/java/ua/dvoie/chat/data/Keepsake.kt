package ua.dvoie.chat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import java.io.File

/**
 * Налаштування, прив'язані до контактів (беззвучні й закріплені чати, самознищення, заборона знімків, заблоковані, звуки й ритми, підтверджені ключі),
 * лежать відкрито за номерами чатів. Вийшли з акаунта — на телефоні не має лишатись, з ким людина спілкувалась, і наступна людина не має їх успадкувати
 * (знайдено 24.12.2026 тестом SecurityTest). Але й губити їх не можна: повернувся той самий — блокування й самознищення мають діяти далі.
 * Тому при виході вони складаються в один зашифрований пакунок свого власника ([away]), а при вході він забирає їх ([back]).
 */
internal object Keepsake {
    /** Файл налаштувань → які ключі стосуються контактів. Нове сховище з номерами чатів чи людей — рядок сюди (пропустили — червоніє SecurityTest). */
    private val KEEP: Map<String, (String) -> Boolean> = mapOf(
        "feel" to { k -> k in setOf("mutes", "offs", "chatPins", "pins", "gone", "aliases") }, "safety" to { _ -> true }, "blocks" to { _ -> true }, "trust" to { _ -> true },
        "cloud" to { k -> k == "rm" },   // недостерте в хмарі: таємниці — лише власникові й зашифровано
        "sounds" to { k -> '_' in k }, "mesh" to { k -> k.startsWith("my_") || k.startsWith("peer_") || k.startsWith("sent_") },
    )
    /** Стосується стертого листування — просто прибрати. */
    private val DROP: Map<String, (String) -> Boolean> = mapOf(
        "cloud" to Cloud::personal, "hopeless" to { _ -> true }, "halves" to { _ -> true }, "window" to { _ -> true }, "invite" to { k -> k == "nick" }, "lost_media" to { _ -> true }, "dying" to { _ -> true }, "passing" to { _ -> true }, "music" to { k -> k.startsWith("req_") }, "radio" to { k -> k == "invites" }, "app" to { k -> k == "voice_previews" },
    )
    private fun file(ctx: Context, me: String) = File(ctx.filesDir, "keep_" + java.security.MessageDigest.getInstance("SHA-256").digest(me.toByteArray()).joinToString("") { "%02x".format(it) }.take(24))

    /** Лише для перевірок: стільки наступних звернень до Keystore «не вдадуться». */
    @Volatile internal var testMiss = 0
    /** Keystore інколи на мить не відповідає, а тут від нього залежить, чи лишаться заблоковані заблокованими: пробуємо кілька разів. */
    private fun <T> again(f: () -> T): T {
        var n = 0
        while (true) try { if (testMiss > 0) { testMiss--; throw java.security.ProviderException("test") }; return f() }
            catch (e: javax.crypto.AEADBadTagException) { throw e } catch (e: Exception) { if (++n > 3) throw e; Thread.sleep(150L * n) }
    }
    /** Два записи про те саме: перелік (заблоковані, закріплені) — разом, решта — новіший. */
    private fun both(new: JSONArray, old: JSONArray): JSONArray {
        if (new.optString(0) != "set" || old.optString(0) != "set") return new
        fun all(a: JSONArray) = a.getJSONArray(1).let { s -> List(s.length()) { s.getString(it) } }
        return JSONArray().put("set").put(JSONArray((all(new) + all(old)).distinct()))
    }

    /** Вихід: сховати своє й прибрати з очей. [me] == null або акаунт видаляють ([forever]) — не зберігаємо. */
    @Synchronized fun away(ctx: Context, me: String?, forever: Boolean = false) {
        val all = JSONObject()
        KEEP.forEach { (name, mine) -> val o = JSONObject(); ctx.getSharedPreferences(name, 0).all.forEach { (k, v) -> if (mine(k)) pack(v)?.let { o.put(k, it) } }; if (o.length() > 0) all.put(name, o) }
        if (me != null) {
            val f = file(ctx, me)
            if (forever) f.delete() else {
                // попередній пакунок так і не розкрився (Keystore не відповів при вході) — доповнюємо, а не затираємо
                if (f.exists()) runCatching { val old = JSONObject(String(again { Crypto.ksOpen(f.readText()) }))
                    old.keys().forEach { n -> val o = old.getJSONObject(n); val now = all.optJSONObject(n) ?: JSONObject().also { all.put(n, it) }; o.keys().forEach { k -> now.put(k, if (now.has(k)) both(now.getJSONArray(k), o.getJSONArray(k)) else o.get(k)) } } }.onFailure { Repo.logError("keepsake", it) }
                // спершу поруч, тоді на місце: обірваний запис не псує попереднього
                if (all.length() > 0) runCatching { val s = again { Crypto.ksSeal(all.toString().toByteArray()) }; val t = File(f.path + ".tmp") /* guard:same-part away і back — лише по одному (@Synchronized) */; t.writeText(s); if (!t.renameTo(f)) throw java.io.IOException("rename") }.onFailure { Repo.logError("keepsake", it) }
            }
        }
        (KEEP.entries + DROP.entries).forEach { (name, mine) -> val sp = ctx.getSharedPreferences(name, 0); val e = sp.edit(); sp.all.keys.filter(mine).forEach { e.remove(it) }; e.commit() }
        fresh(ctx)
    }

    /** Увійшов [me]: повернути його налаштування. */
    @Synchronized fun back(ctx: Context, me: String) {
        val f = file(ctx, me); if (!f.exists()) return
        val all = runCatching { JSONObject(String(again { Crypto.ksOpen(f.readText()) })) }.getOrElse { Repo.logError("keepsake", it); if (it is javax.crypto.AEADBadTagException) f.delete(); return }   // Keystore на мить не відповів — спробуємо наступного разу; ключа вже немає — не відкрити ніколи
        all.keys().forEach { name -> val o = all.getJSONObject(name); val sp = ctx.getSharedPreferences(name, 0); val e = sp.edit(); o.keys().forEach { k -> val was = if (sp.contains(k)) sp.all[k]?.let(::pack) else null; unpack(e, k, if (was == null) o.getJSONArray(k) else both(was, o.getJSONArray(k))) }; e.commit() }
        f.delete(); fresh(ctx)
    }

    /** Те, що вже прочитано в пам'ять, — перечитати. */
    private fun fresh(ctx: Context) {
        Cloud.leave(); ua.dvoie.chat.ui.Prefs.loadChats(); ua.dvoie.chat.ui.ChatSafety.init(ctx); Blocks.init(ctx)
        ua.dvoie.chat.music.Music.run { requests.clear(); peerTrack.clear(); peerGame.clear(); peerSharing.clear() }
    }

    private fun pack(v: Any?): JSONArray? = when (v) {
        is String -> JSONArray().put("s").put(v); is Boolean -> JSONArray().put("b").put(v); is Long -> JSONArray().put("l").put(v.toString()); is Int -> JSONArray().put("i").put(v)
        is Set<*> -> JSONArray().put("set").put(JSONArray(v.map { it.toString() })); else -> null
    }
    private fun unpack(e: android.content.SharedPreferences.Editor, k: String, a: JSONArray) { when (a.getString(0)) {
        "s" -> e.putString(k, a.getString(1)); "b" -> e.putBoolean(k, a.getBoolean(1)); "l" -> e.putLong(k, a.getString(1).toLong()); "i" -> e.putInt(k, a.getInt(1))
        "set" -> a.getJSONArray(1).let { s -> e.putStringSet(k, HashSet(List(s.length()) { s.getString(it) })) }
    } }
}
