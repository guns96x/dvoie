package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ua.dvoie.chat.data.Trust.Box

/** Сервер роздає ключі, але підмінити їх непомітно не може. */
class TrustTest {
    private fun d(offered: String = "new", known: String? = "old", blocked: Boolean = false, hasSig: Boolean = false, good: Boolean = false, was: Boolean = false) =
        Trust.decide(offered, known, blocked, hasSig, good, was)

    @Test fun unsignedChangeIsRejected() = assertEquals(Box.REJECT, d())
    @Test fun forgedSignatureIsRejected() {
        assertEquals(Box.REJECT, d(hasSig = true))
        assertEquals(Box.REJECT, d(offered = "old", hasSig = true))   // і для того самого ключа: підпис підроблено
        assertEquals(Box.REJECT, d(known = null, hasSig = true))      // і при першій зустрічі
    }
    @Test fun strippedSignatureIsRejected() = assertEquals(Box.REJECT, d(offered = "old", was = true))
    @Test fun nothingIsAcceptedWhileIdentityIsPending() = assertEquals(Box.REJECT, d(blocked = true, hasSig = true, good = true))
    @Test fun signedChangeIsAccepted() = assertEquals(Box.USE, d(hasSig = true, good = true, was = true))
    @Test fun oldVersionStillWorks() {
        assertEquals(Box.USE, d(known = null)); assertEquals(Box.USE, d(offered = "old"))
        assertEquals(Box.KEEP, d(offered = ""))
    }

    /** Сховище ключів ще не відкрилось (збій Keystore на старті): це не «ключ змінився», навіть із підписаним профілем. */
    @Test fun closedKeyStoreIsNotAnAlarm() {
        val p = Repo.Profile("u", "", "", null, "new", sig = mapOf("id" to "AAAA"), keySig = "AAAA")
        assertEquals("old" to true, Trust.check(p, "old")); assertEquals(null to true, Trust.check(p, null))
    }

    private val b = "dvoie-chat-1611.firebasestorage.app"
    @Test fun imagesOnlyFromKnownPlaces() {
        listOf("https://static.klipy.com/ii/a.webp", "https://klipy.co/x.gif", "https://lh3.googleusercontent.com/a/x",
            "https://firebasestorage.googleapis.com/v0/b/$b/o/avatars%2Fu.jpg?alt=media&token=t").forEach { assertNotNull(it, Trust.safeImage(it, b)) }
        listOf("https://evil.com/a.gif", "http://static.klipy.com/a.gif", "https://klipy.com.evil.com/a.gif", "https://evilklipy.com/a.gif",
            "https://klipy.com@evil.com/a.gif", "https://klipy.com:80@evil.com/a.gif", "https://evil.com\\.klipy.com/a.gif", "https://evil.com#.klipy.com",
            "https://klipy.com:8443/a.gif", "https://firebasestorage.googleapis.com/v0/b/evil/o/a", "file:///data/data/ua.dvoie.chat/files/signal.store",
            "content://x/y", "", null).forEach { assertNull(it, Trust.safeImage(it, b)) }
    }
}
