package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/**
 * Форматування в тексті повідомлення (зберігається як розмітка, тож шифрується разом із текстом):
 *   **жирний**  __курсив__  ~~закреслений~~  `моно`  ||спойлер||
 */
object RichText {
    enum class Kind(val mark: String) { Bold("**"), Italic("__"), Strike("~~"), Mono("`"), Spoiler("||") }

    data class Result(val text: AnnotatedString, val spoilers: List<IntRange>)

    /**
     * Посилання, пошта й номери телефонів (українські: 067 123 45 67, (067) 123-45-67, +38 067…, +380…) —
     * тап по номеру відкриває набір (не дзвонить сам), по пошті — лист.
     */
    private val linkRegex = Regex(
        """(https?://\S+|www\.\S+)""" +
            """|([\w.+-]+@[\w-]+(?:\.[\w-]+)+)""" +
            """|((?<![\w+])(?:\+?38[\s-]?)?\(?0\d{2}\)?[\s-]?\d{3}[\s-]?\d{2}[\s-]?\d{2}(?!\d))"""
    )

    private fun hrefFor(m: MatchResult, shown: String): String = when {
        m.groups[1] != null -> if (shown.startsWith("http")) shown else "https://$shown"
        m.groups[2] != null -> "mailto:$shown"
        else -> {
            val d = shown.filter { it.isDigit() }
            "tel:" + if (d.startsWith("38")) "+$d" else "+38$d"
        }
    }

    private class Seg(val text: String, val styles: Set<Kind>)

    /** Розрізати текст на шматки з однаковим стилем. */
    private fun segments(src: String): List<Seg> {
        val segs = mutableListOf<Seg>()
        val active = linkedSetOf<Kind>()
        val buf = StringBuilder()
        var i = 0
        fun flush() { if (buf.isNotEmpty()) { segs += Seg(buf.toString(), active.toSet()); buf.clear() } }
        while (i < src.length) {
            val k = Kind.entries.firstOrNull { src.startsWith(it.mark, i) }
            // Позначка діє, лише якщо має пару (інакше це просто символи).
            if (k != null && (k in active || src.indexOf(k.mark, i + k.mark.length) > i + k.mark.length)) {
                flush()
                if (k in active) active.remove(k) else active.add(k)
                i += k.mark.length
            } else { buf.append(src[i]); i++ }
        }
        flush()
        return segs
    }

    /** Те саме, що [render], але в HTML (архів чату). Текст людини завжди екранований; посилання — лише http(s), mailto, tel. */
    fun html(src: String): String = buildString {
        val esc = ua.dvoie.chat.media.ChatHtml::esc
        val tags = mapOf(Kind.Bold to "b", Kind.Italic to "i", Kind.Strike to "s", Kind.Mono to "code")
        for (s in segments(src)) {
            val on = s.styles.toList()
            on.forEach { append(if (it == Kind.Spoiler) "<span class=sp>" else "<${tags[it]}>") }
            if (Kind.Mono in s.styles || Kind.Spoiler in s.styles) append(esc(s.text))
            else {
                var last = 0
                for (m in linkRegex.findAll(s.text)) {
                    append(esc(s.text.substring(last, m.range.first)))
                    val url = if (m.groups[3] != null) m.value else m.value.trimEnd('.', ',', ')', '!', '?')
                    append("<a href=\"").append(esc(hrefFor(m, url))).append("\" target=_blank rel=noopener>").append(esc(url)).append("</a>")
                    last = m.range.first + url.length
                }
                append(esc(s.text.substring(last)))
            }
            on.asReversed().forEach { append(if (it == Kind.Spoiler) "</span>" else "</${tags[it]}>") }
        }
    }

    /** Розібрати розмітку → текст зі стилями + діапазони спойлерів. */
    fun render(src: String, linkColor: Color, monoBg: Color): Result {
        val segs = segments(src)
        val spoilers = mutableListOf<IntRange>()
        val out = buildAnnotatedString {
            for (s in segs) {
                val start = length
                val style = SpanStyle(
                    fontWeight = if (Kind.Bold in s.styles) FontWeight.SemiBold else null,
                    fontStyle = if (Kind.Italic in s.styles) FontStyle.Italic else null,
                    textDecoration = if (Kind.Strike in s.styles) TextDecoration.LineThrough else null,
                    fontFamily = if (Kind.Mono in s.styles) FontFamily.Monospace else null,
                    background = if (Kind.Mono in s.styles) monoBg else Color.Unspecified,
                )
                withStyle(style) {
                    if (Kind.Mono in s.styles || Kind.Spoiler in s.styles) append(s.text)
                    else {
                        var last = 0
                        for (m in linkRegex.findAll(s.text)) {
                            append(s.text.substring(last, m.range.first))
                            // кінцеві розділові — не частина посилання чи пошти (у номера дужки — частина)
                            val url = if (m.groups[3] != null) m.value else m.value.trimEnd('.', ',', ')', '!', '?')
                            val href = hrefFor(m, url)
                            withLink(LinkAnnotation.Url(href, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(url) }
                            last = m.range.first + url.length
                        }
                        append(s.text.substring(last))
                    }
                }
                if (Kind.Spoiler in s.styles && length > start) spoilers += start until length
            }
        }
        // Згадки «@нікнейм» — виділені кольором посилань
        val ms = Mentions.regex.findAll(out.text).toList()
        if (ms.isEmpty()) return Result(out, spoilers)
        val withMentions = buildAnnotatedString {
            append(out)
            ms.forEach { addStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1) }
        }
        return Result(withMentions, spoilers)
    }

    /** Текст без розмітки (для сповіщень, списку чатів, копіювання). Спойлери ховаються. */
    fun plain(src: String, hideSpoilers: Boolean = true): String {
        var s = src
        if (hideSpoilers) s = Regex("""\|\|(.+?)\|\|""").replace(s) { "▒".repeat(it.groupValues[1].length.coerceAtMost(8)) }
        for (k in Kind.entries) s = s.replace(k.mark, "")
        return s
    }

    /** Обгорнути виділений фрагмент позначкою (або зняти, якщо вже обгорнутий). */
    fun toggle(text: String, start: Int, end: Int, k: Kind): Triple<String, Int, Int> {
        val m = k.mark
        val a = start.coerceIn(0, text.length); val b = end.coerceIn(a, text.length)
        if (a >= m.length && b + m.length <= text.length && text.substring(a - m.length, a) == m && text.substring(b, b + m.length) == m) {
            val t = text.substring(0, a - m.length) + text.substring(a, b) + text.substring(b + m.length)
            return Triple(t, a - m.length, b - m.length)
        }
        val t = text.substring(0, a) + m + text.substring(a, b) + m + text.substring(b)
        return Triple(t, a + m.length, b + m.length)
    }
}
