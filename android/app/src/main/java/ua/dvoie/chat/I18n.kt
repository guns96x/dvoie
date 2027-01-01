package ua.dvoie.chat

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.util.Locale

/**
 * Мови інтерфейсу. Вихідна мова — українська: сам рядок у коді й є ключем (`L("Налаштування")`).
 * Переклади — словники app/src/main/assets/i18n/<код>.json { "український рядок": "переклад" }.
 * Нова мова = новий файл словника (див. tools/i18n.py missing) + назва в [names]; у меню вона з'явиться сама.
 * Підстановки: L("Чат: {0}", name) — ім'я лише в називному («Чат з Оксана» — ні). Немає перекладу — показуємо український рядок.
 * Один український рядок у різних значеннях: L("Повідомлення@@поле вводу") — підказка після «@@» не показується.
 */
object I18n {
    const val BASE = "uk"

    /** Назви мов рідною мовою (для меню). */
    val names = linkedMapOf(
        "uk" to "Українська", "en" to "English", "pl" to "Polski", "de" to "Deutsch", "es" to "Español",
        "fr" to "Français", "it" to "Italiano", "pt" to "Português", "cs" to "Čeština", "ro" to "Română",
    )

    /** Мова, якою зараз показуємо інтерфейс. */
    @Volatile var lang = BASE
        private set

    /** Вибір людини: "" — як у системі. */
    val choice = mutableStateOf("")

    @Volatile private var dict: Map<String, String>? = emptyMap()
    @Volatile private var reading: java.util.concurrent.FutureTask<Map<String, String>>? = null
    private fun words(): Map<String, String> = dict ?: runCatching { reading!!.get() }.getOrDefault(emptyMap()).also { dict = it }

    /** Мови, для яких є словник (і вихідна українська). */
    fun available(ctx: Context): List<String> =
        listOf(BASE) + ctx.assets.list("i18n").orEmpty().filter { it.endsWith(".json") }.map { it.removeSuffix(".json") }.sorted()

    fun init(ctx: Context) {
        val sp = ctx.getSharedPreferences("i18n", Context.MODE_PRIVATE)
        choice.value = sp.getString("lang", "") ?: ""
        val avail = available(ctx)
        val sys = Locale.getDefault().language
        lang = when {
            choice.value in avail -> choice.value
            sys in setOf("uk", "ru", "be") -> BASE          // наша аудиторія: українська й для російськомовних систем
            sys in avail -> sys
            "en" in avail -> "en"                           // решта світу — англійська
            else -> BASE
        }
        // дві тисячі рядків розбираються довше, ніж решта запуску встигає про них спитати: читаємо окремим потоком, перший же [tr] дочекається
        if (lang == BASE) dict = emptyMap() else { val t = java.util.concurrent.FutureTask { runCatching { load(ctx, lang) }.getOrDefault(emptyMap()) }
            reading = t; dict = null; kotlin.concurrent.thread(name = "i18n") { t.run() } }
    }

    private fun load(ctx: Context, code: String): Map<String, String> {
        val j = JSONObject(ctx.assets.open("i18n/$code.json").bufferedReader().use { it.readText() })
        return j.keys().asSequence().associateWith { j.getString(it) }
    }

    /** Змінити мову ("" — як у системі) і перезапустити застосунок: частина рядків обчислюється один раз при запуску. */
    fun set(ctx: Context, code: String) {
        ctx.getSharedPreferences("i18n", Context.MODE_PRIVATE).edit().putString("lang", code).commit()
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        Runtime.getRuntime().exit(0)
    }

    /** Ключ може мати підказку контексту після «@@» (той самий український рядок, різний переклад) — її не показуємо. */
    fun tr(s: String): String = words()[s] ?: s.substringBefore("@@")
}

/** Рядок інтерфейсу мовою людини. */
fun L(s: String): String = I18n.tr(s)

/** Рядок із підстановками {0}, {1}… */
fun L(s: String, vararg a: Any?): String {
    var r = I18n.tr(s)
    a.forEachIndexed { i, v -> r = r.replace("{$i}", v.toString()) }
    return r
}
