package ua.dvoie.chat.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenFitTest {
    @Test fun keepsShapeAndSixteens() {
        for ((w, h) in listOf(1080 to 2340, 1440 to 3120, 2340 to 1080, 720 to 1600, 2208 to 1840)) {
            val (a, b) = ScreenCapture.fit(w, h)
            assertTrue("$a×$b", a % 16 == 0 && b % 16 == 0 && maxOf(a, b) <= 1920)
            assertEquals("пропорції $w×$h", w.toFloat() / h, a.toFloat() / b, 0.03f * w / h)
        }
        assertEquals(16 to 16, ScreenCapture.fit(1, 1))
    }
}
