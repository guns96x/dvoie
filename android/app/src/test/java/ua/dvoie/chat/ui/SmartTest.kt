package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Msg

/** Розумні дрібниці: підказка має бути або правильною, або мовчати. */
class SmartTest {
    @Test fun numbersForThePostOffice() {
        assertEquals(listOf("0042 8107 3296", "0358"), Smart.numbers("Забери, будь ласка, посилку 0042 8107 3296. Код видачі 0358. Подарунок поки сховай."))
        assertEquals(listOf("+380 67 123-45-67"), Smart.numbers("Мій: +380 67 123-45-67, дзвони"))
        assertEquals(listOf("20450912345678"), Smart.numbers("ТТН 20450912345678"))
    }
    @Test fun ordinaryNumbersAreNotOffered() {
        for (t in listOf("Зустрічаємось о 18:00", "12.12.2026", "2026-12-22", "У 2026 році", "коштує 1200,50", "3 яблука і 25 груш", "https://a.ua/item/123456789", "")) assertEquals(t, emptyList<String>(), Smart.numbers(t))
    }
    /** Обрізаний номер гірший за жодного: людина продиктує не той. */
    @Test fun numberIsWholeOrAbsent() {
        for (t in listOf("15000грн", "250000грн.", "код 123456abc", "A12345", "12345.67", "12345,5", "о 18:00", "1".repeat(50_000) + "a", "1".repeat(50_000))) assertEquals(t.take(20), emptyList<String>(), Smart.numbers(t))
        for (t in listOf("AB123-4567", "123456-78А", "Код 1234-5678-90А", "ТТН 2045 0000 123456А")) assertEquals(t, emptyList<String>(), Smart.numbers(t))
        assertEquals(listOf("0671234567"), Smart.numbers("паспорт АВ123456, тел. 0671234567")); assertEquals(listOf("0671234567"), Smart.numbers("22.12.2026 0671234567"))
        assertEquals(listOf("0671234567"), Smart.numbers("0671234567 5а під'їзд")); assertEquals(listOf("20450000123456"), Smart.numbers("20450000123456 22.12.2026 о 10:30"))
        assertEquals(listOf("12345"), Smart.numbers("о 18:00 12345")); assertEquals(listOf("123456"), Smart.numbers("код:123456, нікому"))
        assertEquals(listOf("0671234567"), Smart.numbers("(мій 0671234567)")); assertEquals(listOf("0671234567"), Smart.numbers("(0671234567, мій)")); assertEquals(listOf("(067) 123-45-67"), Smart.numbers("(067) 123-45-67")); assertEquals(listOf("+38(067)1234567"), Smart.numbers("тел. +38(067)1234567."))
        assertEquals(listOf("12345", "67890"), Smart.numbers("12345  67890 і 12345"))
    }
    @Test fun digitsKeepEveryCharacter() {
        for (n in listOf("0042 8107 3296", "+380671234567", "0671234567", "20450912345678", "123456", "0358", "1234567"))
            assertEquals(n.filter { it.isDigit() || it == '+' }, Smart.blocks(n).joinToString(""))
        assertEquals(listOf("+380", "67", "123", "45", "67"), Smart.blocks("+380671234567"))
    }
    @Test fun sameLinkIgnoresOnlyAds() {
        assertEquals(Smart.linkKey("https://dim.example/karpaty/12"), Smart.linkKey("http://www.dim.example/karpaty/12/?utm_source=chat&fbclid=1"))
        assertFalse(Smart.linkKey("https://shop.ua/p?id=1") == Smart.linkKey("https://shop.ua/p?id=2"))
        assertEquals(Smart.linkKey("https://youtu.be/abc?si=zzz"), Smart.linkKey("https://youtu.be/abc")); assertFalse(Smart.linkKey("https://youtu.be/abc?t=30") == Smart.linkKey("https://youtu.be/abc"))
        assertFalse("регістр у шляху має значення", Smart.linkKey("https://youtu.be/ABC") == Smart.linkKey("https://youtu.be/abc"))
    }
    @Test fun sameLinkHidesSecrets() {
        fun m(id: String, t: String, once: Boolean = false, openAt: Long = 0, st: Int = 1) = Msg(id, "c", true, "text", t, 1, st, once = once, openAt = openAt)
        val u = "https://dim.example/karpaty/12"
        assertEquals("b", Smart.sameLink(listOf(m("a", "привіт"), m("b", "глянь $u.")), "$u?utm_source=x")?.id)
        assertNull(Smart.sameLink(listOf(m("a", u, once = true), m("b", u, openAt = 9), m("c", u, st = 0)), u))
        assertNull("лише сайт — не те саме", Smart.sameLink(listOf(m("a", "https://google.com")), "https://google.com"))
    }
    @Test fun milk() {
        val l = listOf("Молоко" to false, "Хліб" to true, "М’ясо" to false, "Вода 1 л" to false)
        assertEquals(0, Smart.already(l, " молоко ")); assertEquals(1, Smart.already(l, "хліб")); assertEquals(2, Smart.already(l, "м'ясо"))
        assertEquals("інша кількість — інша річ", -1, Smart.already(l, "вода 2 л")); assertEquals(-1, Smart.already(l, "")); assertEquals(-1, Smart.already(l, "мол"))
        assertEquals("некуплене важливіше", 1, Smart.already(listOf("Сир" to true, "сир" to false), "Сир"))
    }
    @Test fun quietVoice() {
        assertTrue(Smart.tooQuiet(List(60) { 0.002f }, 5000)); assertFalse("коротке", Smart.tooQuiet(List(20) { 0.002f }, 1600))
        assertFalse("шепіт", Smart.tooQuiet(List(60) { if (it % 6 == 0) 0.03f else 0.004f }, 5000))
        assertTrue("клацання кнопки не рахується", Smart.tooQuiet(listOf(0.9f, 0.5f, 0.2f) + List(60) { 0.002f }, 5000))
        assertFalse("одне слово наприкінці", Smart.tooQuiet(List(60) { if (it > 56) 0.3f else 0.002f }, 5000))
    }
}
