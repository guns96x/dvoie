package ua.dvoie.chat.data

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Статистика: нічого не губиться між диском і звісткою, а звістка завжди влазить у те, що приймає сервер. */
class MetricsTest {
    @Test fun bucketsHoldEveryMeasure() {
        val b = Metrics.Box(); listOf(0L, 50L, 51L, 400L, 60_000L, 60_001L, 999_999L).forEach { b.time("x", it) }
        val a = b.times["x"]!!; assertEquals(7L, a[0]); assertEquals(0L + 50 + 51 + 400 + 60_000 + 60_001 + 999_999, a[1]); assertEquals(7L, a.drop(2).sum())
        assertEquals("рівно межа — ще в цьому кошику", 2L, a[2]); assertEquals("понад усі межі", 2L, a.last())
    }

    @Test fun partsAreShortAndWhole() {
        val b = Metrics.Box(); for (i in 0 until 300) { b.add("name_number_$i", i + 1L); b.time("time_$i", i * 37L); b.frame("scr$i", i % 2 == 0, i % 5 == 0, false) }
        val parts = b.parts(); assertTrue("" + parts.size, parts.size > 3)
        parts.forEach { p -> assertTrue("" + p.toString().length, p.put("e", JSONObject().put("notif", "111111").put("lang", "uk").put("skin", "aurora")).toString().length < 4_000) }
        val back = Metrics.Box(); b.parts().forEach { back.take(it) }
        assertEquals(b.counts, back.counts); for (k in b.times.keys) assertArrayEquals(k, b.times[k], back.times[k]); for (k in b.frames.keys) assertArrayEquals(k, b.frames[k], back.frames[k])
        val disk = Metrics.Box.of(b.json()); assertEquals(b.counts, disk.counts); assertEquals(b.times.size, disk.times.size); assertTrue(Metrics.Box.of("{oops").empty)
    }

    @Test fun twoBoxesAdd() {
        val a = Metrics.Box().apply { add("x", 2); time("t", 100) }; Metrics.Box().apply { add("x", 3); time("t", 5_000) }.parts().forEach { a.take(it) }
        assertEquals(5L, a.counts["x"]); assertEquals(2L, a.times["t"]!![0]); assertEquals(5_100L, a.times["t"]!![1])
    }
}
