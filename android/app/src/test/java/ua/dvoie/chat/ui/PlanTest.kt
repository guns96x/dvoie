package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg

/** «Коли можемо всі», «Хто за що», «Скільки минуло». */
class PlanTest {
    private val s = 1_800_000_000_000L
    private fun bits(vararg r: IntRange): String { var v = java.math.BigInteger.ZERO; r.forEach { x -> x.forEach { v = v.setBit(it) } }; return v.toString(16) }

    @Test fun commonTime() {
        var p: String? = Plan.json(s, 28)
        assertTrue(Plan.parse(p)!!.common().isEmpty())
        p = Plan.answered(p, "a", bits(0..15)); p = Plan.answered(p, "b", bits(10..27)); p = Plan.answered(p, "c", bits(4..12, 14..20))
        assertEquals(listOf(10..12, 14..15), Plan.parse(p)!!.common())
        p = Plan.answered(p, "c", "0"); assertTrue("«не можу» — теж відповідь", Plan.parse(p)!!.common().isEmpty()); assertEquals(3, Plan.parse(p)!!.ans.size)
        p = Plan.answered(p, "c", bits(0..27)); assertEquals(listOf(10..15), Plan.parse(p)!!.common())
    }
    @Test fun strangersCannotAnswerForOthers() {
        val p = Plan.answered(Plan.json(s, 8), "a", "ff")
        assertEquals(Plan.json(s, 8), Plan.bare(p)); assertEquals("звичайне посилання — без змін", "{\"u\":\"https://a.ua\"}", Plan.bare("{\"u\":\"https://a.ua\"}")); assertNull(Plan.bare(null))
        assertEquals("зайві біти відкинуто", 8, Plan.parse(Plan.answered(p, "b", "ffffffff"))!!.ans["b"]!!.bitCount())
        for (bad in listOf("", "xyz", "f".repeat(500), "-1")) assertEquals(bad, 0, Plan.parse(Plan.answered(p, "b", bad))!!.ans["b"]!!.signum())
        for (bad in listOf("{\"plan\":{}}", "{\"plan\":{\"s\":1,\"n\":5000}}", "{\"plan\":3}", "\"plan\"")) assertNull(bad, Plan.parse(bad))
    }
    /** Імена — лише в реакцій, поставлених із версії, де їх видно. */
    @Test fun onlyNewReactionsAreNamed() {
        var rx = Groups.withReaction(null, "old", "❤️"); rx = Groups.withReaction(rx, "new", "❤️", named = true); rx = Groups.withReaction(rx, "x", "👍", named = true)
        assertEquals(mapOf("old" to "❤️", "new" to "❤️", "x" to "👍"), Groups.reactions(rx)); assertEquals(setOf("new", "x"), Groups.named(rx))
        val m = Msg("1", "g", false, "text", "?", s, 1, rx = rx); assertEquals(listOf("new") to 1, whoReacted(m, "❤️", "me")); assertEquals(listOf("me", "x") to 0, whoReacted(m.copy(reactionMine = "👍"), "👍", "me"))
        rx = Groups.withReaction(rx, "x", null); assertEquals(setOf("new"), Groups.named(rx)); rx = Groups.withReaction(rx, "new", "🔥"); assertTrue("зі старої версії переставив — імені вже немає", Groups.named(rx).isEmpty())
        assertNull(Groups.withReaction(Groups.withReaction(null, "a", "❤️", true), "a", null))
    }
    @Test fun pauses() {
        val m = 60_000L; val h = 60 * m
        for ((ms, w) in listOf(5 * m to "5", 8 * h + 24 * m to "8|24", 3 * h to "3", 26 * h to "1|2", 48 * h to "2", 400 * h to "16")) assertEquals(w, Regex("\\d+").findAll(pauseText(ms)).joinToString("|") { it.value })
    }
}
