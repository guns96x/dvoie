package ua.dvoie.chat.data.mesh

import org.json.JSONObject

/**
 * Чужі підтвердження, яких перевірити не можу: конверта я не бачив. Несемо далі як чутку — інакше «доставлено» верталося б лише тими самими
 * телефонами. Самі ми їм не віримо: спрацює тільки в того, хто має конверт.
 *
 * Кажемо кожну рівно раз. Пам'ять про вже сказане ([told]) — окрема й значно більша за сховок: поки вона була одна на двох, понад тисячу чуток
 * у трьох з'єднаних телефонів ходили по колу без кінця (знахідка Astra, 23.12.2026). Лічильник передач `n` — друга межа, якщо й цієї забракне.
 */
class Rumours(private val keep: Int = 1000, private val memory: Int = 20_000) {
    companion object { const val HOPS = 60 }
    private val kept = LinkedHashMap<String, JSONObject>()
    private val told = object : LinkedHashMap<Long, Unit>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Unit>?) = size > memory }

    private fun key(i: String, a: String, g: String): Long { var h = -3750763034362895579L; for (ch in "$i|$a|$g") h = (h xor ch.code.toLong()) * 1099511628211L; return h }

    /** Почули. Вертає, що сказати далі, або null — уже казали чи зайшло задалеко. */
    @Synchronized fun hear(o: JSONObject): JSONObject? {
        val i = o.optString("i"); val a = o.optString("a"); val g = o.optString("g"); val n = o.optInt("n").coerceIn(0, HOPS) + 1
        if (a.length > 40 || g.length > 40 || told.put(key(i, a, g), Unit) != null) return null
        val was = kept[i]
        if (was != null && g.isEmpty() && was.has("g")) return null   // повніше вже маємо
        val r = JSONObject().put("i", i).put("a", a).put("n", n).also { if (g.isNotEmpty()) it.put("g", g) }
        kept.remove(i); kept[i] = r
        if (kept.size > keep) kept.remove(kept.keys.first())
        return r.takeIf { n < HOPS }
    }
    /** Після перезапуску: це не нова передача, лічильник не росте. */
    @Synchronized fun restore(o: JSONObject) { val i = o.optString("i"); if (i.isEmpty() || kept.size >= keep) return; kept[i] = o; told[key(i, o.optString("a"), o.optString("g"))] = Unit }
    /** З'явився сам конверт — чутку забираємо: тепер її можна перевірити. */
    @Synchronized fun take(i: String): JSONObject? = kept.remove(i)
    @Synchronized fun list(): List<JSONObject> = kept.values.filter { it.optInt("n") < HOPS }
}
