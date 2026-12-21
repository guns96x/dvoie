package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputPanelTest {
    private fun lvl(h: Float, up: Float = 0f, from: Int = 0) = panelLevel(h, up, from, half = 400f, full = 1000f, fling = 700f)

    @Test fun `швидкий рух веде на сусідній рівень`() {
        assertEquals(1, lvl(60f, up = 1500f))
        assertEquals(2, lvl(450f, up = 1500f, from = 1))
        assertEquals(1, lvl(900f, up = -1500f, from = 2))
        assertEquals(0, lvl(350f, up = -1500f, from = 1))
    }

    @Test fun `повільний рух - найближчий рівень, але випадковий зсув нічого не міняє`() {
        assertEquals(0, lvl(50f)); assertEquals(1, lvl(120f))
        assertEquals(1, lvl(340f, from = 1)); assertEquals(0, lvl(200f, from = 1))
        assertEquals(1, lvl(500f, from = 1)); assertEquals(2, lvl(600f, from = 1))
        assertEquals(2, lvl(900f, from = 2)); assertEquals(1, lvl(800f, from = 2))
    }

    @Test fun `пошук смайлів - початок слова, обидві мови, повний збіг першим`() {
        val w = EmojiWords.parse(sequenceOf("😺\tусміхнений кіт морда|grinning cat", "🐈\tкіт домашній|cat pet", "❤\tчервоне серце любов|red heart love"))
        val all = listOf("😺", "🐈", "❤️")
        assertEquals(listOf("🐈", "😺"), EmojiWords.find(all, w, "Кіт"))
        assertEquals(listOf("❤️"), EmojiWords.find(all, w, "серц"))
        assertEquals(listOf("❤️"), EmojiWords.find(all, w, "red love"))
        assertEquals(listOf("❤️"), EmojiWords.find(all, w, "❤"))
        assertTrue(EmojiWords.find(all, w, "ат").isEmpty()); assertTrue(EmojiWords.find(all, w, " ").isEmpty())
    }
}
