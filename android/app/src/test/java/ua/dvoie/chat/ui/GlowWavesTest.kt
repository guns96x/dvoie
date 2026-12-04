package ua.dvoie.chat.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/** Хвилі запису голосового: жодна точка не може бути NaN/∞ — інакше Skia не малює всю хвилю. */
class GlowWavesTest {
    @Test fun envelopeIsFiniteAndNonNegative() {
        for (i in 0..10_000) {
            val e = waveEnvelope(i / 10_000f)
            assertTrue("t=${i / 10_000f}: $e", e.isFinite() && e >= 0f)
        }
        assertTrue(waveEnvelope(1f) == 0f || waveEnvelope(1f).isFinite())
        assertTrue(waveEnvelope(1.0000001f).isFinite())
        assertTrue(waveEnvelope(-0.0000001f).isFinite())
    }

    @Test fun everyWidthGivesFinitePoints() {
        for (w in 100..1600) {
            val width = w.toFloat()
            val cx = width / 2; val cy = 60f
            for (reveal in listOf(0.37f, 0.5f, 0.999f, 1f)) {
                val half = width / 2 * reveal
                for (k in 0 until 5) {
                    var x = cx - half
                    while (x <= cx + half) {
                        val y = waveY(x, cx, half, cy, width, 40f, k, 1.7f)
                        assertTrue("w=$w reveal=$reveal k=$k x=$x y=$y", y.isFinite())
                        x += 3f
                    }
                }
            }
        }
    }
}
