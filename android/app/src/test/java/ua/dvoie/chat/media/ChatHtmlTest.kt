package ua.dvoie.chat.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.ui.RichText
import java.io.StringWriter

/** Сторінка чату в архіві: чужий текст не стає розміткою, файли мають правильні посилання, імена не губляться. */
class ChatHtmlTest {
    private val theme = ChatHtml.Theme(true, listOf("#000"), "#111", "#fff", listOf("#70f"), "#fff", "#ccc", "#222", "#fff", "#aaa", "#a5f", "#fff", "#0006", "#0003")

    private fun page(vararg m: Msg, refs: Map<String, ChatExport.Ref> = emptyMap()) = StringWriter().also {
        ChatHtml.write(it, "Оксана <b>", null, false, emptyMap(), m.toList(), m.associateBy { x -> x.id }, refs, theme)
    }.toString()

    @Test fun textIsEscaped() {
        val h = page(Msg("a", "c", false, "text", "<script>alert(1)</script> **жирний** <img onerror=x>", 1_700_000_000_000))
        assertFalse(h.contains("<script>alert"))
        assertFalse(h.contains("<img onerror"))
        assertTrue(h.contains("&lt;script&gt;alert(1)&lt;/script&gt; <b>жирний</b>"))
        assertTrue(h.contains("<title>Оксана &lt;b&gt;"))
    }

    @Test fun fileNamesAndLinks() {
        val h = page(Msg("a", "c", true, "file", null, 1_700_000_000_000, fileName = "звіт \"1\".pdf", fileSize = 2048),
            refs = mapOf("a" to ChatExport.Ref("Файли/звіт 1.pdf")))
        assertTrue(h.contains("href=\"%D0%A4%D0%B0%D0%B9%D0%BB%D0%B8/%D0%B7%D0%B2%D1%96%D1%82%201.pdf\""))
        assertTrue(h.contains("звіт &quot;1&quot;.pdf"))
    }

    @Test fun linksAreSafe() {
        assertTrue(RichText.html("див. https://a.ua/?x=1&y=\"2").contains("href=\"https://a.ua/?x=1&amp;y=&quot;2\""))
        assertFalse(RichText.html("javascript:alert(1)").contains("<a"))
        assertTrue(RichText.html("||таємно||").contains("<span class=sp>таємно</span>"))
    }

    @Test fun replyAndOnceStayPrivate() {
        val once = Msg("o", "c", false, "text", "Секрет", 1_700_000_000_000, once = true)
        val r = Msg("r", "c", true, "text", "ок", 1_700_000_100_000, replyTo = "o")
        val h = StringWriter().also { ChatHtml.write(it, "О", null, false, emptyMap(), listOf(r), mapOf("o" to once, "r" to r), emptyMap(), theme) }.toString()
        assertFalse(h.contains("Секрет"))
        assertFalse(ChatExport.canExport(once))
        assertFalse(ChatExport.canExport(Msg("z", "c", false, "text", "x", 1, openAt = Long.MAX_VALUE)))
    }

    @Test fun uniqueNames() {
        val t = HashSet<String>()
        assertEquals("Файли/а.txt", ChatExport.unique("Файли/а.txt", t))
        assertEquals("Файли/А (2).txt", ChatExport.unique("Файли/А.txt", t))
        assertEquals("Файли/а (3).txt", ChatExport.unique("Файли/а.txt", t))
        assertEquals("a_b_.txt", ChatExport.safeName("a/b?.txt"))
        assertEquals("_.._x", ChatExport.safeName("/../x").removePrefix("."))
    }
}
