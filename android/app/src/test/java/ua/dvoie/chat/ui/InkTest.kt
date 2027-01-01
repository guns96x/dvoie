package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test

/** Час і галочки видно в кожному стилі з кожним кольором акценту (відгук 22.12.2026: «на білій темі папір не дуже видно галочки»). */
class InkTest {
    private val bases = listOf("Аврора світла" to LightChat, "Аврора темна" to DarkChat) + Skins.all.mapNotNull { s -> s.colors?.let { s.id to it } }

    @Test fun ticksReadableEverywhere() {
        val bad = ArrayList<String>(); val low = ArrayList<String>()
        for ((name, base) in bases) for (i in 0 until Looks.accents.size) {
            Looks.accent.intValue = i
            val c = Looks.apply(base); val bg = c.marksBg.map { it.compositeOver(Color.White) }
            val t = Ink.contrast(c.metaOut, bg); val s = Ink.contrast(c.marks.sent, bg); val r = Ink.contrast(c.marks.read, bg)
            val list = Ink.contrast(Ink.on(if (c.look != null) c.accent else Color(0xFF14B8B0), listOf(c.bg, c.list)), listOf(c.bg, c.list))
            println("%-16s %-9s час %.2f доставлено %.2f прочитано %.2f список %.2f".format(name, Looks.accents[i].name, t, s, r, list))
            if (s < 3f || r < s || list < 3f) bad += "$name/$i"
            if (t < Ink.KEEP) low += "$name/$i $t"
        }
        Looks.accent.intValue = 0
        assertTrue("галочки: $bad", bad.isEmpty()); assertTrue("час: $low", low.isEmpty())
    }

    /** Що й так читалось, не чіпаємо: стандартний «Папір» і темні стилі лишають свій відтінок. */
    @Test fun goodColorsStay() {
        val paper = Skins.all.first { it.colors != null && !it.colors!!.dark }.colors!!
        assertTrue(Looks.apply(paper).metaOut == paper.metaOut)
    }

    /**
     * Людина може вибрати будь-який колір застосунку чи бульбашок — а власні повідомлення мають читатись завжди.
     * 30.12.2026: у стилі «Ніч» із синім кольором текст зливався з бульбашкою (контраст 1,0), в «Аврорі» з «Океаном» — 2,0.
     */
    @Test fun ownTextReadableWithAnyColour() {
        val bad = ArrayList<String>()
        try {
            for ((name, base) in bases) for (i in 0 until Looks.accents.size) for (mine in intArrayOf(0, 0xFFFFEB3B.toInt(), 0xFF7FFFD4.toInt(), 0xFFB9B9C8.toInt(), 0xFF101018.toInt())) {
                Looks.accent.intValue = i; Looks.myBubble.intValue = mine
                val c = Looks.apply(base)
                fun need(what: String, fg: Color, bg: List<Color>) { val k = Ink.contrast(fg, bg); if (k < 4.45f) bad += "$name/$i/${"%06X".format(mine and 0xFFFFFF)} $what %.1f".format(k) }
                need("текст", c.textOut, c.outGradient)
                need("посилання", c.accent, listOf(c.card, c.list)); need("на акценті", c.onAccent, listOf(c.accent)); need("кнопка", c.onBrand, c.outGradient)
                need("червоне", c.danger, listOf(c.card, c.list)); need("застереження", c.warn, listOf(c.card, c.list))
                val quote = c.outGradient.map { c.quoteOut.compositeOver(it) }
                need("цитата", c.textOut, quote); need("ім'я в цитаті", c.accentOut, quote)
            }
        } finally { Looks.accent.intValue = 0; Looks.myBubble.intValue = 0 }
        assertTrue("не читається (${bad.size}): " + bad.take(12), bad.isEmpty())
    }
}
