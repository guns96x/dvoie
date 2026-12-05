package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Groups

/** Згадки «@нікнейм» у групах: хто згаданий (пробиває «Без звуку»), підказки й вставка. */
class MentionsTest {
    @Test fun mentionsFindsUsernameCaseInsensitive() {
        assertTrue(Mentions.mentions("Привіт, @Oksana!", "oksana"))
        assertTrue(Mentions.mentions("@oksana", "oksana"))
        assertTrue(Mentions.mentions("дивись @oksana.", "oksana")) // крапка в кінці речення — не частина ніка
        assertTrue(Mentions.mentions("@ivan_88 і @oksana", "oksana"))
    }

    @Test fun mentionsIgnoresEmailsAndPrefixes() {
        assertFalse(Mentions.mentions("пиши на oksana@mail.com", "mail"))
        assertFalse(Mentions.mentions("пиши на oksana@mail.com", "mail.com"))
        assertFalse(Mentions.mentions("@oksanka", "oksana"))
        assertFalse(Mentions.mentions("oksana", "oksana"))
        assertFalse(Mentions.mentions(null, "oksana"))
        assertFalse(Mentions.mentions("@oksana", null))
        assertFalse(Mentions.mentions("@oksana", ""))
    }

    @Test fun queryOnlyAtEndOfField() {
        assertEquals("", Mentions.query("Привіт @"))
        assertEquals("ok", Mentions.query("Привіт @ok"))
        assertEquals("ok", Mentions.query("@ok"))
        assertNull(Mentions.query("Привіт @ok "))
        assertNull(Mentions.query("Привіт"))
        assertNull(Mentions.query("mail@ok")) // пошта, не згадка
    }

    @Test fun insertReplacesTypedPart() {
        assertEquals("Привіт @oksana ", Mentions.insert("Привіт @ok", "oksana"))
        assertEquals("@oksana ", Mentions.insert("@", "oksana"))
        assertEquals("без згадки", Mentions.insert("без згадки", "oksana"))
    }

    @Test fun candidatesSkipMeAndNoUsername() {
        val ms = listOf(
            Groups.Member("me", "Я", "me_user"),
            Groups.Member("a", "Оксана", "oksana"),
            Groups.Member("b", "Іван", "ivan"),
            Groups.Member("c", "Без ніка", ""),
        )
        assertEquals(listOf("a", "b"), Mentions.candidates(ms, "me", "").map { it.uid })
        assertEquals(listOf("a"), Mentions.candidates(ms, "me", "OKS").map { it.uid })
        assertEquals(listOf("b"), Mentions.candidates(ms, "me", "Іва").map { it.uid }) // і за ім'ям
        val many = (1..20).map { Groups.Member("u$it", "N$it", "user$it") }
        assertEquals(8, Mentions.candidates(many, null, "").size)
    }

    @Test fun regexRangesForHighlight() {
        val t = "Ей @oksana, а пошта ivan@mail.com"
        val found = Mentions.regex.findAll(t).map { t.substring(it.range) }.toList()
        assertEquals(listOf("@oksana"), found)
    }
}
