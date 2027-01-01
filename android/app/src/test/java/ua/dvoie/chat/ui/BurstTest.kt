package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** П'ять повідомлень поспіль — не п'ять однакових звуків. */
class BurstTest {
    @Test fun seriesSoundsOnce() {
        val b = SoundFx.Burst()
        assertEquals(listOf(.6f, null, null, null, .32f), listOf(0L, 100L, 200L, 300L, 500L).map(b::next))
        assertEquals("тиша — знову звичайний", .6f, b.next(1_800)); assertEquals("два окремі — обидва чути", .6f, b.next(3_100))
    }
}
