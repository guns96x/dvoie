package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Відмови хмар: людині — слова, які їй допоможуть, нам — звіт, коли вада наша. 25.12.2026: Google Drive API в проєкті не було ввімкнено, копія на Диск не йшла ні в кого, і не прийшло жодного звіту. */
class BackupRefusalTest {
    private fun google(reason: String, say: String = "x") = """{"error":{"errors":[{"domain":"global","reason":"$reason","message":"$say"}],"code":403,"message":"$say"}}"""

    @Test fun ourFaultIsReported() {
        val (e, tell) = refusal(403, google("accessNotConfigured", "Google Drive API has not been used in project 123 before or it is disabled."))
        assertTrue("нам: $tell", tell != null && "accessNotConfigured" in tell && "403" in tell)
        assertFalse("людині — не про API й проєкт: ${e.message}", Regex("API|проєкт|посібник").containsMatchIn(e.message!!)); assertTrue("що робити", "Папка" in e.message!!)
        assertTrue("новіший вигляд тієї самої відмови", refusal(403, """{"error":{"code":403,"status":"PERMISSION_DENIED","details":[{"reason":"SERVICE_DISABLED"}]}}""").second != null)
    }

    @Test fun whatThePersonCanFixIsNotReported() {
        for ((code, body, word) in listOf(Triple(403, google("storageQuotaExceeded"), "місце"), Triple(409, """{"error_summary":"path/insufficient_space/..","error":{".tag":"path"}}""", "місце"), Triple(401, google("authError"), "заново"))) {
            val (e, tell) = refusal(code, body); assertTrue("$code: ${e.message}", word in e.message!!); assertNull("$code — не наша вада", tell); assertFalse(e is Busy)
        }
    }

    @Test fun busyMeansWaitAndRetry() = listOf(429 to "", 503 to "", 403 to google("userRateLimitExceeded")).forEach { (c, b) -> assertTrue("$c", refusal(c, b).first is Busy) }

    /** Невідома відмова: у звіт іде лише кодове слово хмари, а не її речення — там бувають адреси. */
    @Test fun unknownIsNamedWithoutPersonalWords() {
        val (e, tell) = refusal(403, google("insufficientFilePermissions", "The user oksana@example.com has not granted the app access to the file Листи.dvb"))
        assertEquals("HTTP 403 insufficientFilePermissions", tell); assertFalse("oksana" in e.message!!)
    }
}
