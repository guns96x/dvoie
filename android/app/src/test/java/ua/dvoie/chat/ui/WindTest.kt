package ua.dvoie.chat.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class WindTest {
    /** Стояли внизу — їдемо до нових, хоч скільки їх прийшло разом, поки вміщаються; гортали старе — не чіпаємо. */
    @Test fun staysAtBottom() {
        assertTrue(staysDown(0, 0, 8) && staysDown(1, 1, 8) && staysDown(3, 3, 5) && staysDown(5, 4, 8))
        assertTrue("гортали старе", !staysDown(5, 1, 8) && !staysDown(40, 3, 8)); assertTrue("стільки одразу не прочитати", !staysDown(30, 30, 8))
    }

    /** Край плями гладкий: сходинка між клітинками ділиться навпіл, а рівне місце лишається рівним. */
    @Test fun inkEdgeIsSmooth() {
        val d = FloatArray(12); enlarge(floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f), d, 6, 1)
        assertTrue(d.toList().toString(), d[0] == 0f && kotlin.math.abs(d[11] - 1f) < 1e-5f && (1 until 12).all { d[it] >= d[it - 1] - 1e-6f && d[it] - d[it - 1] < .5f })
    }

    /** Порив пришвидшує хмари, але жодного кадру не відкидає їх назад і не перекидає вперед. Раніше порив множився на весь час, і за три хвилини хмара стрибала на пів екрана. */
    @Test fun gustNeverJumps() {
        val k = VistaClock().apply { t = 180f }; var was = k.windy(1.8f); val dt = 1f / 30
        for (i in 0 until 300) {
            k.gust = if (i in 60..90) minOf(1f, (i - 60) / 10f) else maxOf(0f, k.gust - .02f); k.t += dt; k.blow(dt)
            val now = k.windy(1.8f); assertTrue("кадр $i: ${now - was} с", now - was in dt * .99f..dt * 2.85f); was = now
        }
    }
}
