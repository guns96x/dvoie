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

    /** Рев'ю 23.12: латинські назви, слова в полі message, параметри адреси, короткі лапки, мітки людей, координати й телефони. */
    @Test fun nothingPersonalPasses() {
        val cases = listOf("open failed: /sdcard/Download/Oksana_Dogovir.pdf: ENOENT" to "Oksana", "java.io.FileNotFoundException: /storage/emulated/0/My docs/Oksana (copy) 2.pdf (No such file or directory)" to "Oksana",
            "{\"message\":\"Зустрінемось біля школи\"}" to "школи", "{\"message\":\"Meet me at the old bridge\"}" to "bridge", "GET https://example.org?token=abc123" to "abc123", "GET https://example.org#abc123" to "abc123",
            "bad \"Я\"" to "Я", "content://com.android.providers/document/primary%3AOksana.pdf" to "Oksana", "Помилка: чекаю біля входу" to "входу", "java.lang.X: чекаю Oksana at school" to "Oksana",
            "NOT_FOUND: No document to update: projects/dvoie/documents/users/Ab3dEfGhIjKlMnOpQrStUvWxYz12/private/x" to "Ab3dEf", "bad point 50.45012,30.52345" to "50.45", "call +380 67 123-45-67 failed" to "123-45",
            "java.lang.IllegalArgumentException: Meet Oksana near school" to "Oksana", "java.lang.IllegalArgumentException: Meet Oksana near school" to "school", "{\"message\":\"My ticket is invalid, call Oksana\"}" to "ticket", "java.lang.X: OKSANA is here" to "OKSANA",
            "/data/user/0/ua.dvoie.chat/cache/share/Oksana_Dogovir.pdf: open failed" to "Oksana", "at home with Oksana (вдома)" to "вдома")
        for ((m, bad) in cases) { val s = Diag.scrub(m); assertFalse("$m → $s", bad in s) }
        val s = Diag.scrub("open failed: /data/user/0/ua.dvoie.chat/files/media/Oksana.pdf: ENOENT"); assertTrue(s, "/files/media/" in s && ".pdf" in s && "ENOENT" in s)
        val own = "ua.dvoie.chat.data.Tech: не з'єдналось за 25 с (relay: ні)"; assertTrue(Diag.scrub(own, own = true) == own); assertFalse("з'єдналось" in Diag.scrub(own))
        for (m in listOf("java.lang.IllegalStateException: Invalid thread access", "bf7: User does not have permission to access this object.", "java.net.UnknownHostException: Unable to resolve host", "kotlin.UninitializedPropertyAccessException: lateinit property app has not been initialized",
            "java.io.IOException: upload truncated: 2097152 із 3615122 Б", "android.database.sqlite.SQLiteFullException: database or disk is full (code 13 SQLITE_FULL)", "lt2: Failed to get document because the client is offline.")) { val r = Diag.scrub(m); assertTrue(r, r.count { it == '…' } <= 2 && r.startsWith(m.substringBefore(':'))) }
        val native = "native: #00 pc 00000000000d4c5c  /apex/com.android.runtime/lib64/bionic/libc.so (syscall+28)"; assertTrue(Diag.scrub(native) == native)
    }
    /** Дуже довгий рядок без жодної підказки — теж за мить: звіт складається і під час падіння. */
    @Test(timeout = 3_000) fun longLinesAreFast() { for (c in listOf("a", "7", "/", "«", "я", "a1")) Diag.scrub("java.lang.X: " + c.repeat(200_000)) }

    /** Знайдено тестом картки збою 22.12: «ялинки» не чистились. Назви файлів, пошта й адреси — теж слова людини. */
    @org.junit.Test fun everyKindOfQuoteAndName() {
        val w = "таємне слово"
        for (m in listOf("bad «$w»", "bad “$w”", "bad „$w“", "bad ‘$w’", "bad «$w", "Пакет «$w» не знайдено", "open failed: /storage/emulated/0/Download/$w.pdf: ENOENT (No such file or directory)",
            "java.io.FileNotFoundException: /sdcard/Мої фото/$w 1.jpg (Permission denied)")) assertFalse(m, "таємне" in Diag.scrub(m) || "слово" in Diag.scrub(m))
        assertFalse("oksana" in Diag.scrub("no user oksana.k@gmail.com here")); val u = Diag.scrub("GET https://dim.example/karpaty/12?who=oksana failed"); assertFalse(u, "karpaty" in u || "oksana" in u); assertTrue(u, "dim.example" in u && "failed" in u)
        assertTrue("ENOENT" in Diag.scrub("open failed: /data/user/0/Фото.jpg: ENOENT"))
        val own = "at ua.dvoie.chat.data.Repo.apply(Repo.kt:812)"; assertTrue(Diag.scrub(own) == own); val f = "/data/user/0/ua.dvoie.chat/files/media/ab12.jpg: open failed"; assertTrue(Diag.scrub(f) == f)
    }
}
