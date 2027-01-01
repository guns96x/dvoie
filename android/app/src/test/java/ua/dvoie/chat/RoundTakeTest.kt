package ua.dvoie.chat

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ua.dvoie.chat.ui.RoundTake

class RoundTakeTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun lateCancellationOnlyDeletesItsOwnFile() {
        val first = RoundTake(dir.newFile())
        val next = RoundTake(dir.newFile())
        var sent = ""
        first.stop(false) { file, _ -> assertNull(file) }
        next.stop(true) { file, _ -> sent = file!!.name }
        first.complete(true, 1500)
        assertFalse(first.file.exists())
        assertTrue(next.file.exists())
        assertTrue(sent.isEmpty())
        next.complete(true, 1500)
        assertEquals(next.file.name, sent)
    }

    @Test fun failedOrShortClipNeverSent() {
        for ((ok, duration) in listOf(false to 2000L, true to 700L)) {
            val take = RoundTake(dir.newFile())
            var why = 0L; take.stop(true) { file, ms -> assertNull(file); why = ms }
            take.complete(ok, duration); assertEquals("невдалий — −1, короткий — скільки було", if (ok) duration else -1L, why)
            assertFalse(take.file.exists())
        }
    }
}
