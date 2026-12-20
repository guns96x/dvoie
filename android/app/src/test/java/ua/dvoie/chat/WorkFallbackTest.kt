package ua.dvoie.chat

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Test
import ua.dvoie.chat.data.withFallback

class WorkFallbackTest {
    @Test fun codecFailure() {
        assertEquals(false, withFallback(false) { error("codec") })
        assertEquals(true, withFallback(false) { true })
    }

    @Test(expected = CancellationException::class)
    fun stoppedWorker() {
        withFallback(false) { throw CancellationException() }
    }
}
