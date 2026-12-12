package ua.dvoie.chat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.BuildConfig

class HardeningTest {
    /** «Поділитися» не приймає наших власних приватних файлів (їх міг би підсунути інший застосунок). */
    @Test fun shareTakesOnlyForeignFiles() {
        val me = BuildConfig.APPLICATION_ID
        assertTrue(Shortcuts.foreign("content", "media"))
        assertTrue(Shortcuts.foreign("content", "com.android.providers.media.documents"))
        listOf("content" to "$me.files", "content" to "0@$me.files", "content" to me, "content" to null, "content" to "",
            "file" to "", "file" to null, null to null, "http" to "a.ua").forEach { (s, a) -> assertFalse("$s $a", Shortcuts.foreign(s, a)) }
    }

    /** Пауза після невдалих спроб коду росте й не скидається після неї. */
    @Test fun pinPauses() {
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L, 30_000L, 0L), (0..6).map { AppLock.pauseFor(it) })
        assertEquals(listOf(300_000L, 1_800_000L, 3_600_000L, 3_600_000L), listOf(10, 15, 20, 45).map { AppLock.pauseFor(it) })
    }
}
