package ua.dvoie.chat.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteTest {
    /** Коротке — найчіткішим, довше — гірше, задовге — ніяк. */
    @Test fun rates() {
        assertEquals(7400, Lite.rate(10_000, Lite.MESH)); assertEquals(4750, Lite.rate(36_000, Lite.MESH)); assertNull(Lite.rate(60_000, Lite.MESH))
        assertEquals(7400, Lite.rate(120_000, Lite.SLOW))
        for (ms in 1000L..36_000L step 700) assertTrue("$ms", (ms / 20 + 2) * mapOf(7400 to 20, 6700 to 18, 5900 to 16, 5150 to 14, 4750 to 13)[Lite.rate(ms, Lite.MESH)]!! + 6 <= Lite.MESH)
    }
    @Test fun downsampling() {
        for (rate in listOf(8000, 16000, 44100, 48000)) {
            val d = Lite.Down(); repeat(rate) { d.add(1000, rate) }; val out = d.done()
            assertTrue("$rate: ${out.size}", out.size in 7990..8010); assertTrue("$rate", out.all { it.toInt() == 1000 })
        }
    }
}
