package ua.dvoie.chat.ui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Passing

class DuoTest {
    @Test fun sameWord() { assertTrue(Duo.same("Море", " море.")); assertTrue(Duo.same("п'ять", "п’ять")); assertFalse(Duo.same("море", "моря")); assertFalse(Duo.same("!", "?")) }
    @Test fun strokesSurviveTheTrip() {
        val s = listOf(listOf(0 to 0, 100 to 500, 200 to 950, 210 to 999), listOf(500 to 910, 600 to 930, 700 to 100))
        assertEquals(s, Duo.unpack(Duo.pack(s))); assertEquals(listOf(listOf(200 to 950, 210 to 999), listOf(500 to 910, 600 to 930)), Duo.edge(s))
        assertTrue(Duo.unpack("сміття|1|,,|5,6|99999,-4 7,8").all { st -> st.all { (x, y) -> x in 0..999 && y in 0..999 } })
        assertTrue("завеликий малюнок обмежено", Duo.unpack(Duo.pack(List(9) { List(900) { i -> (i * 37 % 999) to (i * 53 % 999) } })).sumOf { it.size } <= 1500)
    }
    @Test fun duetMixes() {
        assertEquals(listOf(0 to 0, 3 to 4000), Duo.notes("0:0 9:5 3:4000 1:9000 x")); val a = Duo.mix(listOf(0 to 0), emptyList()); val b = Duo.mix(List(40) { 1 to 0 }, List(40) { 2 to 0 })
        assertTrue(a.any { it > 3000 }); assertTrue("не зривається", b.all { it in -30_000..30_000 }); assertTrue("наприкінці тихо", a.takeLast(2000).all { it in -200..200 })
    }
    /** Файл без відбитка беремо лише від автора. */
    @Test fun onlyAuthorWithoutHash() { val m = Msg("1", "g", false, "image", null, 1L, sender = "a"); assertTrue(Passing.trusted(m, "a")); assertFalse(Passing.trusted(m, "b")); assertTrue(Passing.trusted(m.copy(fileHash = "h"), "b")) }
}
