package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Msg
import java.util.UUID

class BounceTest {
    /** Кубик і монета чесні: усі боки випадають порівну, а той самий номер — завжди той самий бік. */
    @Test fun chanceIsFairAndStable() {
        val r = java.util.Random(7)
        val ids = List(60_000) { UUID(r.nextLong(), r.nextLong()).toString() }
        for (sides in listOf(2, 6)) {
            val n = IntArray(sides); ids.forEach { n[chance(it, sides)]++ }
            val want = ids.size / sides
            assertTrue("$sides: ${n.toList()}", n.all { kotlin.math.abs(it - want) < want * 0.05 })
        }
        ids.take(50).forEach { assertEquals(chance(it, 6), chance(String(it.toCharArray()), 6)) }
    }

    /** Нагадуємо лише про свіже, не з беззвучних чатів і не про те, що просили не нагадувати; запечатане не видаємо. */
    @Test fun reminderPicksOnlyDue() {
        val now = 100 * 86_400_000L; val h = 3_600_000L
        fun m(id: String, chat: String, ts: Long, openAt: Long = 0) = Msg(id, chat, false, "voice", null, ts, 1, openAt = openAt)
        val l = listOf(m("ok", "a", now - h), m("old", "a", now - 8 * 86_400_000L), m("muted", "b", now - h), m("sealed", "a", now - h, now + h), m("hushed", "a", now - 5 * h))
        assertEquals(listOf("ok"), Unheard.due(l, now, now - 4 * h) { it == "b" }.map { it.id })
    }
}
