package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.media.ShareOut

class ReactionsTest {
    private val s0 = QuickReactions.start()
    private fun times(s: QuickReactions.State, e: String, n: Int) = (1..n).fold(s) { a, _ -> QuickReactions.use(a, e) }

    @Test fun newOneEntersAtTheEnd() {
        val s = QuickReactions.use(s0, "🍇")
        assertEquals(QuickReactions.SLOTS, s.order.size)
        assertEquals("🍇", s.order.last())
        assertEquals(s0.order.dropLast(1), s.order.dropLast(1))
    }

    @Test fun frequentMovesToTheStart() {
        val places = (1..10).map { times(s0, "🍇", it).order.indexOf("🍇") }
        assertEquals(places.sortedDescending(), places)   // лише вперед
        assertEquals(0, places.last())
    }

    @Test fun rareIsPushedOut() {
        val s = QuickReactions.use(QuickReactions.use(s0, "🍇"), "🍋")
        assertFalse("🍇" in s.order)
        assertEquals("🍋", s.order.last())
        // лічильник пам'ятаємо: повернувся — стає вище за кінець
        assertTrue(QuickReactions.use(s, "🍇").order.indexOf("🍇") < QuickReactions.SLOTS - 1)
    }

    @Test fun staysBoundedAndSurvivesStorage() {
        var s = s0
        repeat(500) { s = QuickReactions.use(s, "e${it % 90}") }
        s = times(s, "🔥", 100)
        assertEquals(QuickReactions.SLOTS, s.order.distinct().size)
        assertEquals("🔥", s.order[0])
        assertTrue(s.counts.size <= 61)
        assertEquals(s, QuickReactions.decode(QuickReactions.encode(s)))
        assertEquals(null, QuickReactions.decode(""))
        assertEquals(null, QuickReactions.decode(null))
    }

    @Test fun oldRecentsCarriedOver() = assertEquals(listOf("👀", "❤️", "👍"), QuickReactions.start(listOf("👀", "❤️")).order.take(3))

    @Test fun shareType() {
        assertEquals("image/jpeg", ShareOut.commonMime(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", ShareOut.commonMime(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", ShareOut.commonMime(listOf("image/jpeg", "text/plain")))
    }
}
