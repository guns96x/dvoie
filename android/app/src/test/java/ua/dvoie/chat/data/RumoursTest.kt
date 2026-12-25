package ua.dvoie.chat.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.mesh.Rumours

class RumoursTest {
    private fun o(i: Int, a: String = "t$i", g: String = "", n: Int = 0) = JSONObject().put("i", "id$i").put("a", a).also { if (g.isNotEmpty()) it.put("g", g); if (n > 0) it.put("n", n) }

    /** Троє з'єднані між собою, четвертий приносить [count] чужих підтверджень: скільки разів щось передали. */
    private fun triangle(count: Int, memory: Int = 20_000): Int {
        val phones = List(3) { Rumours(memory = memory) }; var sent = 0
        var air = List(count) { o(it) }.chunked(300).map { Triple(-1, 0, it) }
        while (air.isNotEmpty() && sent < 100_000) air = air.flatMap { (from, to, pack) ->
            val fresh = pack.mapNotNull { phones[to].hear(it) }
            if (fresh.isEmpty()) emptyList() else (0..2).filter { it != to && it != from }.map { sent += fresh.size; Triple(to, it, fresh) }
        }
        return sent
    }
    @Test fun rumoursDoNotCircle() { for (n in listOf(10, 1000, 1001, 1200, 5000)) assertTrue("$n: ${triangle(n)}", triangle(n) <= n * 6) }
    /** Навіть якщо пам'яті забракло — лічильник передач усе одно спиняє. */
    @Test fun hopsStopThem() { assertTrue(triangle(300, memory = 50) < 300 * Rumours.HOPS * 4); assertNull(Rumours().hear(o(1, n = Rumours.HOPS))); assertTrue(Rumours().also { it.hear(o(1, n = Rumours.HOPS)) }.list().isEmpty()) }
    @Test fun gotAfterRelayedIsNews() {
        val r = Rumours(); assertNotNull(r.hear(o(1))); assertNull(r.hear(o(1))); assertEquals("G", r.hear(o(1, g = "G"))!!.getString("g")); assertNull(r.hear(o(1, g = "G"))); assertNull(r.hear(o(1)))
        assertEquals(1, r.list().size); assertEquals("G", r.take("id1")!!.getString("g")); assertNull(r.take("id1"))
    }
    @Test fun restartIsNotAHop() { val r = Rumours(); r.restore(o(1, n = 59)); assertEquals(59, r.list().single().getInt("n")); assertNull("уже казали до перезапуску", r.hear(o(1))) }
    @Test fun keepsOnlyLatest() { val r = Rumours(keep = 5); repeat(9) { r.hear(o(it)) }; assertEquals((4..8).map { "id$it" }, r.list().map { it.getString("i") }); assertNull(r.hear(o(2, a = "x".repeat(41)))) }
}
