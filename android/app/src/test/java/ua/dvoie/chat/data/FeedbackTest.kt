package ua.dvoie.chat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «..» разом із падінням — уже звіт: 31.12.2026 власник так і написав, а застосунок відповів «Не вдалося надіслати». */
class FeedbackTest {
    @Test fun dotsAreEnoughWithCrash() {
        assertTrue(Feedback.enough("..", "java.lang.IllegalStateException"))
        assertFalse(Feedback.enough("..", "")); assertFalse(Feedback.enough("   ", "java.lang.IllegalStateException"))
        assertTrue(Feedback.enough("Не грає", ""))
    }
}
