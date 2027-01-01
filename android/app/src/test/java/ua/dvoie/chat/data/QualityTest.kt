package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Затримка сповіщень не бреше через годинник телефона, а якість дзвінка судить за тим, що справді було чути. */
class QualityTest {
    private val now = 1_800_000_000_000L

    @Test fun wrongClockIsNotLateness() {
        val ahead = Quality.skewOf(now, now + 90_000)                       // телефон поспішає на півтори хвилини
        assertEquals(90_000L, ahead); assertEquals(1_000L, Quality.lagOf(now, now + 91_000, ahead))
        val behind = Quality.skewOf(now, now - 90_000); assertEquals(1_000L, Quality.lagOf(now, now - 89_000, behind))
        assertEquals("секунда в заголовку — не зсув", 0L, Quality.skewOf(now, now + 1_400))
    }

    @Test fun nonsenseIsNotMeasured() {
        assertNull("часу немає", Quality.lagOf(0, now, 0)); assertNull("із майбутнього", Quality.lagOf(now + 60_000, now, 0)); assertNull("рік тому", Quality.lagOf(now - 365 * 86_400_000L, now, 0))
        assertEquals("трохи раніше сервера — це нуль", 0L, Quality.lagOf(now + 900, now, 0)); assertEquals(3_600_000L, Quality.lagOf(now - 3_600_000L, now, 0))
    }

    private fun audio(all: Long, made: Long, quiet: Long = 0) = Triple("a", "inbound-rtp", mapOf<String, Any?>("kind" to "audio", "totalSamplesReceived" to all, "concealedSamples" to made, "silentConcealedSamples" to quiet))

    @Test fun callIsJudgedByWhatWasHeard() {
        fun of(made: Long, quiet: Long = 0) = CallQuality().apply { take(listOf(audio(4_800_000, made, quiet))) }.grade()
        assertEquals("good", of(20_000)); assertEquals("fair", of(200_000)); assertEquals("poor", of(480_000))
        assertEquals("тиша — не втрата", "good", of(480_000, 470_000))
        assertNull("закоротка розмова", CallQuality().apply { take(listOf(audio(48_000, 40_000))) }.grade()); assertNull(CallQuality().grade())
    }

    /** Зв'язок відновився — потік звуку новий, а втрати з попереднього нікуди не ділись. */
    @Test fun lossSurvivesReconnect() {
        fun s(id: String, all: Long, made: Long) = Triple(id, "inbound-rtp", mapOf<String, Any?>("kind" to "audio", "totalSamplesReceived" to all, "concealedSamples" to made, "silentConcealedSamples" to 0L))
        val q = CallQuality(); q.take(listOf(s("a", 480_000, 100_000))); q.take(listOf(s("b", 480_000, 0)))
        assertEquals("poor", q.grade())
    }

    @Test fun heatHasThreeSteps() { assertEquals(listOf("no", "warm", "warm", "hot", "hot"), (0..4).map(Quality::heatOf)) }
}
