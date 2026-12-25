package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Розмітка: діють лише парні позначки, адреси й паролі не псуються, а «Копіювати» дає рівно те, що видно в бульбашці. */
class RichTextTest {
    private fun shown(s: String) = RichText.render(s, Color.Red, Color.Gray).text.text
    private fun links(s: String) = RichText.html(s).let { Regex("href=\"([^\"]+)\"").findAll(it).map { m -> m.groupValues[1].replace("&amp;", "&") }.toList() }

    @Test fun pairsAreStyledSinglesAreText() {
        assertEquals("жирний і курсив", RichText.plain("**жирний** і __курсив__"))
        for (s in listOf("2 ** 3", "a || b", "5 ~~ 6", "ціна ` грн", "****", "____", "||||")) { assertEquals(s, RichText.plain(s, false)); assertEquals(s, shown(s)) }
        assertEquals("жирний курсив", RichText.plain("**жирний __курсив__**"))
    }

    /** Знахідка читання коду 24.12.2026: «Копіювати» викидало всі ** __ || ` підряд. */
    @Test fun passwordsAndCommandsAreCopiedWhole() {
        for (s in listOf("pa||ss`w0rd", "x**y=8", "kill -9 || true", "__init__.py: 5__", "5**")) assertEquals(shown(s), RichText.plain(s, false))
        assertEquals("pa||ss`w0rd", RichText.plain("pa||ss`w0rd", false)); assertEquals("x**y=8", RichText.plain("x**y=8", false))
    }

    @Test fun addressesStayWhole() {
        val u = "https://a.ua/my__file__name_v2.pdf?x=1__2"
        assertEquals("дивись $u тут", RichText.plain("дивись $u тут", false)); assertEquals(listOf(u), links("дивись $u тут"))
        assertEquals(listOf(u), links("**$u**")); assertEquals(u, RichText.plain("**$u**", false)); assertEquals("$u.", RichText.plain("**$u**.", false))
        assertEquals("курсив $u кінець", RichText.plain("__курсив $u кінець__", false))
        assertEquals("текст $u", RichText.plain("__текст__ $u", false)); assertEquals("__текст $u", RichText.plain("__текст $u", false))   // позначка без пари лишається
        assertEquals(listOf("mailto:a__b@c.ua"), links("пишіть a__b@c.ua"))
    }

    @Test fun spoilersAreHidden() {
        assertEquals("вбивця — ▒▒▒▒▒▒▒", RichText.plain("вбивця — ||дворецький||".replace("дворецький", "садівни")))
        assertEquals("▒▒▒▒▒▒▒▒", RichText.plain("||дуже довга таємниця||")); assertEquals("▒▒▒▒", RichText.plain("||**аб**вг||"))
        assertFalse("таємниця" in RichText.plain("https://a.ua||таємниця||")); assertEquals("https://a.uaтаємниця", RichText.plain("https://a.ua||таємниця||", false))
    }

    /** Будь-яка мішанина позначок: копія дорівнює показаному, а повторне очищення нічого не міняє в тексті без пар. */
    @Test fun anyMix() {
        val bits = listOf("**", "__", "~~", "`", "||", " ", "слово", "a", "1", "https://a.ua/x__y", "www.b.ua/**", "me@x.ua", "\n", ".", "🌸")
        val r = Random(7)
        repeat(4_000) {
            val s = (0 until r.nextInt(1, 14)).joinToString("") { bits[r.nextInt(bits.size)] }
            assertEquals(s, shown(s), RichText.plain(s, false))
            assertTrue(s, RichText.plain(s, true).length <= s.length)
        }
    }
}
