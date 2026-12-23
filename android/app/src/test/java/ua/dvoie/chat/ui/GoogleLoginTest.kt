package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Вхід на телефонах, де система не показує шторку вибору акаунта (Xiaomi, Android 17). */
class GoogleLoginTest {
    @Test fun sheetNeverAppears() {
        val w = GoogleLogin.SheetWatch(0)
        assertFalse(w.hung(5_900, true))
        assertTrue(w.hung(6_100, true))
        assertFalse(w.shown)
    }

    @Test fun openSheetWaitsAsLongAsNeeded() {
        val w = GoogleLogin.SheetWatch(0)
        assertFalse(w.hung(1_000, false))
        assertFalse(w.hung(120_000, false))          // людина дві хвилини обирає акаунт
        assertFalse(w.hung(123_000, true))           // вікно закрилось, відповідь ще в дорозі
        assertTrue(w.hung(124_100, true))            // закрилось без відповіді
        assertTrue(w.shown)
    }

    @Test fun invisibleWindowHasLimit() {
        val w = GoogleLogin.SheetWatch(0)
        assertFalse(w.hung(1_000, false))
        assertFalse(w.hung(180_000, false))
        assertTrue(w.hung(181_100, false))           // фокус не в нас три хвилини — далі не чекаємо
    }

    @Test fun whoClosedTheWindow() {
        assertTrue(GoogleLogin.byHuman(null, 5_000))
        assertTrue(GoogleLogin.byHuman(16, 5_000))
        assertTrue(GoogleLogin.byHuman(12501, 5_000))
        assertFalse(GoogleLogin.byHuman(16, 300))    // миттєво — не людина
        assertFalse(GoogleLogin.byHuman(null, 300))
        for (code in listOf(7, 8, 10, 13, 12500, 12502)) assertFalse("$code", GoogleLogin.byHuman(code, 60_000))
    }

    private val calls = mutableListOf<String>()
    private fun path(name: String, s: GoogleLogin.Step): Pair<String, suspend () -> GoogleLogin.Step> = name to { calls += name; s }
    private val fail = GoogleLogin.Step.Failed(IllegalStateException("x")); private val ok = GoogleLogin.Step.Token("t")
    private fun walk(start: Int, vararg p: Pair<String, suspend () -> GoogleLogin.Step>) = kotlinx.coroutines.runBlocking { calls.clear(); GoogleLogin.walk(p.toList(), start) { _, _ -> } }

    @Test fun failureGoesToNextPath() {
        val (s, _) = walk(0, path("a", fail), path("b", fail), path("c", ok))
        assertTrue(s is GoogleLogin.Step.Token); assertEquals(listOf("a", "b", "c"), calls)
    }

    @Test fun afterCancelNextTapTakesAnotherPath() {
        var next = 0
        val p = arrayOf(path("a", GoogleLogin.Step.Cancelled), path("b", GoogleLogin.Step.Cancelled), path("c", ok))
        for (want in listOf("a", "b", "c")) { val (_, n) = walk(next, *p); assertEquals(listOf(want), calls); next = n }
        assertEquals("спрацював — ним і далі", 2, next)
    }

    @Test fun allFailedStartsElsewhereAndTriesEach() {
        val (s, n) = walk(1, path("a", fail), path("b", fail), path("c", fail))
        assertTrue(s is GoogleLogin.Step.Failed); assertEquals(listOf("b", "c", "a"), calls); assertEquals(2, n)
    }

    @Test fun thrownErrorIsNotTheEnd() {
        val (s, _) = walk(0, "a" to { calls += "a"; throw RuntimeException("boom") }, path("b", ok))
        assertTrue(s is GoogleLogin.Step.Token)
    }

    /** У діагностику — лише клас і код: у тексті винятку може бути пошта. */
    @Test fun briefHidesText() = assertEquals("RuntimeException", GoogleLogin.brief(RuntimeException("me@example.com")))

    @Test fun knownBrokenFirmware() {
        assertTrue(GoogleLogin.systemSheetBroken("Xiaomi", 37))
        assertTrue(GoogleLogin.systemSheetBroken("POCO", 38))
        assertFalse(GoogleLogin.systemSheetBroken("Xiaomi", 36))
        assertFalse(GoogleLogin.systemSheetBroken("samsung", 37))
    }
}
