package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Що стирає розклад копій: зайве — так, останню повну переписку — ніколи. */
class BackupKeepTest {
    private fun c(day: Int, size: Long) = RemoteCopy("id$day", "dvoie-2026-12-%02d-0300.dvb".format(day), size, 0L)
    private fun gone(l: List<RemoteCopy>, size: Long, keep: Int) = Backup.extra(l, size, keep).map { it.id }.toSet()

    @Test fun keepsNewest() = assertEquals(setOf("id1", "id2"), gone((1..5).map { c(it, 1000L + it) }, 1005, 3))
    @Test fun fullCopySurvivesSmallOnes() = assertEquals("повна лишається", setOf("id2"), gone(listOf(c(1, 90_000)) + (2..5).map { c(it, 300) }, 300, 3))
    @Test fun growsAgain() = assertEquals("знову повні — стара вже зайва", setOf("id1", "id2"), gone(listOf(c(1, 90_000)) + (2..5).map { c(it, 60_000) }, 60_000, 3))
    /** Осіння копія з фото, далі щодня малі, потім застосунок перевстановили й не відновили: порожні копії не мають стерти листування до вчора. */
    @Test fun lastTalkSurvivesToo() {
        val l = listOf(c(1, 5_000_000_000)) + (2..6).map { c(it, 50_000_000) } + (7..11).map { c(it, 90_000) }
        val left = l.map { it.id }.toSet() - gone(l, 90_000, 5); assertEquals("з фото й найсвіжіша повна", setOf("id1", "id6"), left - (7..11).map { "id$it" }.toSet())
    }
    /** «О котрій»: наступна копія — о вибраній годині, хоч би коли зробили попередню; і не двічі на добу. */
    @Test fun nextCopyIsAtChosenHour() {
        fun at(d: Int, h: Int, m: Int = 0) = java.util.Calendar.getInstance().apply { set(2026, 11, d, h, m, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        assertEquals("ще не робили", at(10, 22), Backup.nextAt(at(10, 12), 0, 1320, false)); assertEquals("година вже минула", at(11, 3), Backup.nextAt(at(10, 12), 0, 180, false))
        assertEquals("зроблено вночі, перенесли на вечір", at(10, 22), Backup.nextAt(at(10, 12), at(10, 3, 5), 1320, false))
        assertEquals("щойно зроблена — наступна завтра", at(11, 3), Backup.nextAt(at(10, 3, 40), at(10, 3, 2), 180, false))
        assertEquals("щотижня", at(17, 3), Backup.nextAt(at(10, 3, 40), at(10, 3, 2), 180, true)); assertEquals("хвилини теж рахуються", at(10, 21, 37), Backup.nextAt(at(10, 12), 0, 21 * 60 + 37, false)); assertEquals("годинник перевели назад", at(10, 22), Backup.nextAt(at(10, 12), at(20, 3), 1320, false))
    }
    @Test fun foreignFilesUntouched() = assertEquals(emptySet<String>(), gone(listOf(RemoteCopy("x", "фото.jpg", 5, 0L), c(1, 10)), 10, 1))
}
