package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QR-код без бібліотеки: відбитки — від зразкової побудови, коди якої 24.12.2026 прочитав справжній зчитувач (OpenCV), зокрема із закритою серединою.
 * Змінили алгоритм — спершу перевірити зчитувачем, тоді міняти відбитки.
 */
class QrTest {
    private val known = mapOf(
        "https://dvoie-chat-1611.web.app/u/bob" to Triple(4, 3, "6de6511a2e9e2ca7"),
        "https://dvoie-chat-1611.web.app/u/oksana_koval" to Triple(4, 2, "457be00fc41ffc69"),
        "https://dvoie-chat-1611.web.app/u/AAAAAAAAAAAAAAAAAAAAAAAA" to Triple(5, 3, "95673846de669f3b"),
        "xxx" to Triple(1, 0, "b10dc13ff215d3ad"),
        "Dvoie ".repeat(14) to Triple(7, 6, "f1622e8834c6f70b"),
        "Dvoie ".repeat(24) to Triple(10, 1, "beacf7cbb1d35fda"),
    )

    @Test fun sameAsVerified() = known.forEach { (text, want) ->
        val q = Qr.of(text)!!; val s = (0 until q.size).joinToString("\n") { y -> (0 until q.size).joinToString("") { x -> if (q.dark(x, y)) "#" else "." } }
        val sum = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        assertEquals(text, want, Triple(q.version, q.mask, sum)); assertEquals(q.version * 4 + 17, q.size)
    }

    @Test fun limits() { assertNull("задовгий", Qr.of("a".repeat(200))); assertTrue(Qr.of("")!!.size == 21) }
}
