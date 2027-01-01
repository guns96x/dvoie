package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.butDone

/** Сервер запис зробив, а відповідь загубилась: повтор він відхиляє, і це не «не вийшло» (31.12.2026). Наскрізно це перевіряє стенд, частина «обрив». */
@RunWith(AndroidJUnit4::class)
class RepeatTest {
    private fun no(c: Code) = FirebaseFirestoreException("ні", c)

    @Test fun deniedButDoneIsSuccess() = runBlocking { assertTrue(no(Code.PERMISSION_DENIED).butDone { true }) }
    @Test fun deniedAndNotDoneIsRefusal() = runBlocking { assertFalse(no(Code.PERMISSION_DENIED).butDone { false }) }
    @Test fun couldNotLookIsRefusal() = runBlocking { assertFalse(no(Code.PERMISSION_DENIED).butDone { throw no(Code.UNAVAILABLE) }) }
    /** Інша біда — не повтор: на сервер не дивимось зовсім. */
    @Test fun otherTroubleIsNotAsked() = runBlocking { var asked = false
        assertFalse(no(Code.UNAVAILABLE).butDone { asked = true; true }); assertFalse(java.io.IOException().butDone { asked = true; true }); assertFalse(asked) }
    /** Людина закрила екран, поки ми дивились: скасування йде нагору, а не стає «не вийшло». */
    @Test fun cancelPassesThrough() = runBlocking { assertNull(withTimeoutOrNull(50) { no(Code.PERMISSION_DENIED).butDone { delay(5_000); true } }) }
}
