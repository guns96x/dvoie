package ua.dvoie.chat.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioKeysTest {
    /** Навушники шлють натискання й відпускання разом: перше вмикає, друге вимикає. */
    @Test fun tapTogglesTalk() {
        val k = TalkKey()
        assertEquals(TalkKey.Act.START, k.down(1000, false)); assertEquals(null, k.up(1020))
        assertEquals(TalkKey.Act.STOP, k.down(5000, true)); assertEquals(null, k.up(5020))
        assertEquals(TalkKey.Act.START, k.down(9000, false))
    }

    /** Гарнітура, що передає й відпускання: говоримо, поки тримають. */
    @Test fun holdTalksWhileHeld() {
        val k = TalkKey()
        assertEquals(TalkKey.Act.START, k.down(1000, false)); assertEquals(TalkKey.Act.STOP, k.up(4000))
        assertEquals("довге утримання під час розмови вимкнуло її двічі", TalkKey.Act.STOP, k.down(9000, true)); assertEquals(null, k.up(11000))
    }

    /** Один жест двома шляхами (кнопка й «кінець дзвінка») не вмикає розмову наново. */
    @Test fun sameGestureTwiceIsOne() {
        val k = TalkKey()
        assertEquals(TalkKey.Act.STOP, k.tap(1000, true)); assertEquals(null, k.down(1100, false)); assertEquals(null, k.up(1120))
    }

    /** Натискання прийшло двічі, поки кнопку тримають: відпустили — кінець. Раніше утримання забувалось, і мікрофон писав далі. */
    @Test fun doubleDownStillEnds() {
        val k = TalkKey()
        assertEquals(TalkKey.Act.START, k.down(1000, false)); assertEquals(null, k.down(1100, true)); assertEquals(TalkKey.Act.STOP, k.up(2000))
    }

    /** «Почув» — лише коли звук дійшов: канал команд живий, а пакетів голосу немає. */
    @Test fun heardMeansSound() {
        assertFalse("нічого не прийшло", enough(0, 500)); assertFalse("з десяти секунд дійшла одна", enough(50, 10_000))
        assertTrue(enough(500, 10_000)); assertTrue("коротка фраза, кінець ще в дорозі", enough(10, 600)); assertTrue("трохи загубилось", enough(380, 10_000))
    }

    private fun run(h: Hush, from: Long, to: Long, level: (Long) -> Float): Long? { var t = from; while (t < to) { if (h.add(level(t), t)) return t; t += 80 }; return null }
    private fun noise(t: Long, base: Float) = base * (1f + 0.25f * kotlin.math.sin(t / 37.0).toFloat())
    private fun words(t: Long, base: Float, loud: Float) = if (t / 400 % 3 != 2L) loud else noise(t, base)

    @Test fun endsAfterPause() {
        val h = Hush()
        assertEquals(null, run(h, 0, 400) { noise(it, .01f) })
        assertEquals("обірвало посеред мови", null, run(h, 400, 8000) { words(it, .01f, .3f) })
        val end = run(h, 8000, 14000) { noise(it, .01f) }
        assertTrue("не закінчило після паузи: $end", end != null && end in 10_000..12_500)
    }

    @Test fun whisperIsSpeech() {
        val h = Hush(); run(h, 0, 400) { noise(it, .002f) }
        assertEquals("шепіт прийнято за тишу", null, run(h, 400, 12_000) { words(it, .002f, .012f) })
    }

    @Test fun engineIsNotSpeech() {
        val end = run(Hush(), 0, 20_000) { noise(it, .15f) }
        assertTrue("гул машини прийнято за мову: $end", end != null && end <= 11_000)
    }

    /** Паузу між словами до трьох секунд не вважаємо кінцем. */
    @Test fun shortPauseGoesOn() {
        val h = Hush(); run(h, 0, 400) { noise(it, .01f) }; run(h, 400, 3000) { words(it, .01f, .2f) }
        assertEquals(null, run(h, 3000, 5000) { noise(it, .01f) })
        assertFalse(h.add(.2f, 5080))
    }

    /**
     * Справжній мікрофон: перша відповідь про гучність — завжди 0, далі він ще «прокидається», а кімната шумить.
     * Нуль ставав «тишею», і шум здавався голосом: розмова не кінчалась сама на Galaxy A35, Pixel 11 і Moto G20 (Test Lab, 31.12.2026).
     */
    @Test fun firstZeroIsNotSilence() {
        for (room in listOf(.005f, .02f, .06f)) {
            fun mic(t: Long) = if (t < 80) 0f else if (t < 240) room * .1f else noise(t, room)
            val h = Hush(); assertEquals("$room: обірвало мову", null, run(h, 0, 3_000) { if (it < 500) mic(it) else words(it, room, .35f) })
            val end = run(h, 3_000, 12_000) { noise(it, room) }; assertTrue("$room: мовчать, а розмова триває: $end", end != null && end <= 7_000)
            val idle = run(Hush(), 0, 20_000) { mic(it) }; assertTrue("$room: ніхто не заговорив: $idle", idle != null && idle <= 8_000)
        }
    }
}
