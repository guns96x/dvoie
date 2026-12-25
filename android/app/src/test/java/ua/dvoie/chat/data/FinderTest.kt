package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Пошук по всіх чатах: що знаходить, що не має права показати, і що слово видно в рядку списку. */
class FinderTest {
    private fun row(type: String, text: String? = null, transcript: String? = null, file: String? = null, openAt: Long = 0) = Finder.Row("m", "c", false, type, text, transcript, file, 1, openAt, null)
    private fun hit(r: Finder.Row, q: String) = Finder.hit(r, q, 1_000)
    private fun word(h: Finder.Hit?) = h!!.line.substring(h.at.first, h.at.last + 1)

    @Test fun anyCase() {
        assertEquals("Адреса", word(hit(row("text", "Адреса: Київ, Хрещатик 1"), "адреса"))); assertEquals("хрещатик", word(hit(row("text", "київ, хрещатик 1"), "ХРЕЩАТИК")))
        assertNull(hit(row("text", "нічого такого"), "адреса")); assertNull(hit(row("text", null), "адреса"))
    }

    @Test fun kinds() {
        assertNotNull(hit(row("image", "підпис до фото"), "підпис")); assertNotNull(hit(row("voice", transcript = "сказане вголос"), "вголос")); assertNull("текст голосового — лише розшифровка", hit(row("voice", text = "вголос"), "вголос"))
        assertEquals("договір.pdf", word(hit(row("file", "підпис", file = "Договір.pdf"), "договір.pdf")).lowercase()); assertNotNull(hit(row("file", "підпис", file = "a.pdf"), "підпис"))
        assertNull("службові й дзвінки", hit(row("sys", "Оксана додала вас"), "оксана"))
    }

    /** Розмітка не заважає і не показується; капсула, що ще не відкрилась, — таємниця навіть для її автора в списку. */
    @Test fun marksAndCapsules() {
        assertEquals("важливе слово тут", hit(row("text", "**важливе** слово тут"), "важливе слово")!!.line)
        assertNull(hit(row("text", "сюрприз", openAt = 2_000), "сюрприз")); assertNotNull(hit(row("text", "сюрприз", openAt = 500), "сюрприз"))
    }

    /** Слово наприкінці довгого повідомлення має бути видно в рядку: шматок починається незадовго до нього. */
    @Test fun lineAroundTheWord() {
        val long = "слово ".repeat(80) + "ключик далі"; val h = hit(row("text", long), "ключик")!!
        assertEquals("ключик", word(h)); assertTrue(h.line, h.line.startsWith("…") && h.at.first in 1..45 && h.line.length <= 162)
        val one = "я".repeat(500) + "ключик"; assertEquals("ключик", word(hit(row("text", one), "ключик")))
        assertEquals("рядок перший другий", hit(row("text", "рядок перший\nдругий"), "другий")!!.line)
        assertEquals("слово в самому кінці", "кінці", word(hit(row("text", "а ".repeat(300) + "кінці"), "кінці")))
    }
}
