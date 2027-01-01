package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Поділки на повзунку затемнення: тік — коли до поділки дійшли чи її перескочили, і не частіше, хоч як тремтить палець. */
class NotchTest {
    private fun ticks(vararg v: Float): List<Boolean> { val n = Notches(.02f, 0f, .2f, .4f, .6f, .7f); return v.map { n.move(it) }.drop(1) }
    private val y = true; private val n = false

    @Test fun reachesAndCrosses() {
        assertEquals("дійшли до 40 %", listOf(n, n, y), ticks(.2f, .3f, .38f, .4f))
        assertEquals("перескочили 40 % в обидва боки", listOf(y, y), ticks(.35f, .45f, .35f))
        assertEquals("краї теж поділки", listOf(y, y), ticks(.65f, .7f, 0f))
        assertEquals("рушили з самої поділки — не тік", listOf(n), ticks(.2f, .21f))
    }

    @Test fun tremblingFingerIsQuiet() {
        assertEquals("тремтить біля 40 %", listOf(y, n, n, n, n), ticks(.37f, .401f, .399f, .402f, .398f, .4f))
        assertEquals("відійшли й повернулись — знову тік", listOf(y, n, y), ticks(.37f, .4f, .45f, .39f))
    }
}
