package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Краєвид уступає слабкому телефону: не встигає — малюємо рідше, встигає — повертаємось до звичайного. */
class PaceTest {
    private fun Pace.run(n: Int, calm: Boolean = true, hush: Boolean = false, gap: (Long) -> Float) = repeat(n) { took(gap(wait(calm, hush))) }

    @Test fun quickPhoneKeepsPace() {
        val p = Pace(); p.run(2_000) { it + 9f }; assertEquals(24L, p.rest); assertEquals("гортають — щокадру", 0L, p.wait(false, false)); assertEquals("давно не торкались", 42L, p.wait(true, true))
        // 60 Гц: до наступного кадру чекаємо щонайбільше 17 мс понад прохане — це ще не «не встигає»
        val q = Pace(); q.run(2_000) { it + 17f }; assertEquals(24L, q.rest); val s = Pace(); s.run(600, calm = false) { 16.7f }; assertEquals(24L, s.rest)
    }

    @Test fun oneSlowMomentChangesNothing() {
        val p = Pace(); repeat(20) { p.run(100) { it + 10f }; p.run(4) { it + 120f } }; assertEquals(24L, p.rest)
        p.run(1) { 5_000f }; assertEquals("перерва, а не повільність", 24L, p.rest)
    }

    @Test fun weakPhoneGetsRestAndRecovers() {
        val p = Pace(); p.run(200) { it + 70f }; assertEquals(110L, p.rest); assertTrue("слабкий телефон гортає без краєвиду щокадру", p.wait(false, false) > 0)
        p.run(3_000) { it + 10f }; assertEquals("відпустило", 24L, p.rest)
    }
}
