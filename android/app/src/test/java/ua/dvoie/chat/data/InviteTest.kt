package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Запрошення посиланням: наше — впізнаємо в будь-якому вигляді, чуже й зіпсоване — ні (його може надіслати будь-хто). */
class InviteTest {
    @Test fun ourLinks() {
        for (s in listOf("https://dvoie-chat-1611.web.app/u/oksana_koval", "https://dvoie-chat-1611.web.app/u/oksana_koval/", "HTTPS://DVOIE-CHAT-1611.WEB.APP/U/oksana_koval", "https://dvoie-chat-1611.firebaseapp.com/u/oksana_koval",
            "https://dvoie-chat-1611.web.app/u/@oksana_koval", "https://dvoie-chat-1611.web.app/u/oksana_koval?lang=en", "https://dvoie-chat-1611.web.app/u/oksana_koval#x", "dvoie://u/oksana_koval"))
            assertEquals(s, "oksana_koval", Invite.nickOf(s))
        assertEquals("Bob", Invite.nickOf(Invite.link("Bob")))
    }

    @Test fun strangers() {
        for (s in listOf(null, "", "https://dvoie-chat-1611.web.app/", "https://dvoie-chat-1611.web.app/u/", "https://dvoie-chat-1611.web.app/u/ab", "https://dvoie-chat-1611.web.app/u/" + "a".repeat(25), "http://dvoie-chat-1611.web.app/u/oksana",
            "https://dvoie-chat-1611.web.app.evil.com/u/oksana", "https://evil.com/https://dvoie-chat-1611.web.app/u/oksana", "https://dvoie-chat-1611.web.app/u/оксана", "https://dvoie-chat-1611.web.app/u/a/b/c", "https://dvoie-chat-1611.web.app/u/ok%2Fsana",
            "dvoie://x/oksana", "javascript:alert(1)", "https://dvoie-chat-1611.web.app/u/oksana?" + "x".repeat(400)))
            assertNull(s, Invite.nickOf(s))
    }

    @Test fun fromStore() {
        assertEquals("oksana", Invite.nickOfStore("u=oksana")); assertEquals("oksana", Invite.nickOfStore("utm_source=x&u=oksana&utm_medium=y"))
        for (s in listOf(null, "", "utm_source=google-play&utm_medium=organic", "u=", "u=ab", "u=о ксана", "xu=oksana", "u=oksana%20", "u=" + "a".repeat(600))) assertNull(s, Invite.nickOfStore(s))
    }
}
