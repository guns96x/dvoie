package ua.dvoie.chat.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Стиснута копія — лише на справді поганому зв'язку. Знайдено 23.12.2026: велике відео на звичайному Wi‑Fi теж вважалось «повільним». */
class NetSpeedTest {
    private val mb = 1_000_000L
    @Test fun bigFileIsNotSlowInternet() {
        for (k in listOf(null, 400.0, 2000.0, 50_000.0)) assertFalse("$k", Net.poor(150 * mb, k))
        assertTrue(Net.poor(mb, 60.0)); assertFalse("дрібне й на «E» дійде саме", Net.poor(20_000, 60.0)); assertTrue(Net.poor(2 * mb, 0.0))
    }
    @Test fun healthyUploadIsNotCut() {
        assertFalse("5 Мбіт/с, 100 МБ", Net.crawling(7 * mb, 100 * mb, 12_000)); assertFalse("400 кбіт/с", Net.crawling(600_000, 60 * mb, 12_000))
        assertTrue("за 12 с нічого", Net.crawling(0, 5 * mb, 12_000)); assertTrue("один шматок", Net.crawling(262_144, 5 * mb, 12_000)); assertFalse("лишився хвостик", Net.crawling(262_144, 300_000, 12_000))
    }
}
