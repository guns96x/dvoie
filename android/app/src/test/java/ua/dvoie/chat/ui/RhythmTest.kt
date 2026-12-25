package ua.dvoie.chat.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** «Свій ритм»: що настукали — те й вібрує; зіпсований запис не має лишити без сповіщення. */
class RhythmTest {
    @Test fun beatsAndPauses() {
        val r = Rhythm.add(Rhythm.add(Rhythm.add(emptyList(), 99_999, 10), 300, 500), 9_000, 4_000)
        assertEquals("перша пауза не рахується, крайнощі обрізано", listOf(60L, 300L, 500L, 1_600L, 1_000L), r)
        assertArrayEquals(longArrayOf(0, 60, 300, 500, 1_600, 1_000), Rhythm.pattern(r))
        assertEquals(r, Rhythm.parse(r.joinToString(",")))
    }
    @Test fun twelveBeatsAtMost() {
        var r = emptyList<Long>(); repeat(40) { r = Rhythm.add(r, 100, 100) }
        assertEquals(Rhythm.BEATS * 2 - 1, r.size); assertEquals(r, Rhythm.parse(r.joinToString(",")))
    }
    @Test fun brokenIsNothing() {
        for (s in listOf(null, "", "abc", "100,", "100,200", "100,-5,100", "100,200,999999", List(101) { 100 }.joinToString(","))) assertEquals("$s", emptyList<Long>(), Rhythm.parse(s))
    }
}
