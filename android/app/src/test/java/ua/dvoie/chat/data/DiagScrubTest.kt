package ua.dvoie.chat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Діагностика розробнику не має нести вміст повідомлень, навіть якщо він потрапив у текст винятку. */
class DiagScrubTest {
    private val secret = "таємниця123"

    @Test fun storage403BodyKeepsKeysAndMessage() {
        val s = Diag.clean("""java.io.IOException: {  "error": {    "code": 403,    "message": "Permission denied."  }}""")
        assertTrue(s, "\"error\"" in s && "\"code\": 403" in s && "\"message\":" in s && "\"Permission denied.\"" in s)
    }

    @Test fun userStringsStayMasked() {
        assertFalse(Diag.clean("Value \"привіт мама\" of type java.lang.String").contains("привіт"))
        val s = Diag.clean("""bad "привіт мама" here, "note": "привіт мама", "message": "a@b.com" """)
        assertFalse(s, "привіт" in s)
        assertFalse(s, "a@b.com" in s)
        assertTrue(s, "\"note\":" in s)
    }

    @Test fun jsonValueIsRemoved() {
        val s = Diag.scrub("org.json.JSONException: Value $secret of type java.lang.String cannot be converted to JSONObject")
        assertFalse(s, secret in s)
        assertTrue(s, s.startsWith("org.json.JSONException: Value"))
        assertTrue(s, "cannot be converted to JSONObject" in s)
    }

    @Test fun tokenizerInputIsRemoved() {
        val s = Diag.scrub("org.json.JSONException: Unterminated string at character 12 of {\"t\":\"$secret")
        assertFalse(s, secret in s)
        assertTrue(s, "Unterminated string" in s)
    }

    @Test fun quotedValuesAreRemoved() {
        assertFalse(secret in Diag.scrub("java.lang.IllegalStateException: bad \"$secret\""))
        assertFalse(secret in Diag.scrub("java.lang.IllegalArgumentException: bad '$secret'"))
    }

    @Test fun stackFramesStay() {
        val stack = """
            org.json.JSONException: Value $secret of type java.lang.String cannot be converted to JSONObject
            	at org.json.JSON.typeMismatch(JSON.java:112)
            	at ua.dvoie.chat.data.Repo.apply(Repo.kt:812)
            Caused by: java.lang.RuntimeException: wrap "$secret"
            	at ua.dvoie.chat.data.Groups.onControl(Groups.kt:501)
        """.trimIndent()
        val s = Diag.scrub(stack)
        assertFalse(s, secret in s)
        assertTrue(s, "at ua.dvoie.chat.data.Repo.apply(Repo.kt:812)" in s)
        assertTrue(s, "at ua.dvoie.chat.data.Groups.onControl(Groups.kt:501)" in s)
        assertTrue(s, "Caused by: java.lang.RuntimeException" in s)
        assertTrue(s, s.lines().size == stack.lines().size)
    }

    @Test fun technicalMessagesUnchanged() {
        val m = "com.google.firebase.firestore.FirebaseFirestoreException: PERMISSION_DENIED: Missing or insufficient permissions."
        assertTrue(Diag.scrub(m) == m)
    }

    @org.junit.Test fun userTextBeforeColonStaysMasked() {
        val out = Diag.clean("""bad "Мама, привіт":""")
        org.junit.Assert.assertFalse(out.contains("Мама"))
    }
}
