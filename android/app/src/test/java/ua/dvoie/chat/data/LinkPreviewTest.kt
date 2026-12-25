package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkPreviewTest {
    private fun t(html: String, type: String? = "text/html") = LinkPreview.title(LinkPreview.text(html.toByteArray(), type))
    @Test fun apostropheInside() = assertEquals("П'ятниця: м'яч і п'ять", t("""<meta property="og:title" content="П'ятниця: м'яч і п'ять">"""))
    @Test fun quotesInside() = assertEquals("Фільм \"Дім\"", t("""<meta content='Фільм "Дім"' name='twitter:title'/>"""))
    @Test fun numericCodes() = assertEquals("Дім – це ’ми’ & 😀", t("<title>Дім &#8211; це &#x2019;ми&#8217; &amp; &#128512;</title>"))
    @Test fun badCodesDoNotBreak() = assertEquals("а  б", t("<title>а &#9999999;&#xD800; б</title>"))
    @Test fun windows1251() {
        val b = """<html><head><meta charset="windows-1251"><title>Новини України</title>""".toByteArray(charset("windows-1251"))
        assertEquals("Новини України", LinkPreview.title(LinkPreview.text(b, "text/html"))); assertEquals("Новини України", LinkPreview.title(LinkPreview.text(b, "text/html; charset=windows-1251")))
        assertEquals("невідоме кодування — не падаємо", "x", LinkPreview.title(LinkPreview.text("<title>x</title>".toByteArray(), "text/html; charset=дивне-1")))
    }
}
