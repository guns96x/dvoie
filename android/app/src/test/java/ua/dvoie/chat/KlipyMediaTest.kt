package ua.dvoie.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.ui.Klipy

/** Що не можна класти в кеш на диску (умови KLIPY), а що можна. */
class KlipyMediaTest {
    @Test fun klipyIsNeverStored() {
        assertTrue(Klipy.media("https://static.klipy.com/ii/abc/x.webp"))
        assertTrue(Klipy.media("https://KLIPY.com/x.gif?q=1"))
    }
    @Test fun othersStayCached() {
        assertFalse(Klipy.media("https://api.maptiler.com/maps/streets-v2/256/1/1/1.png?key=klipy.com"))
        assertFalse(Klipy.media("https://notklipy.com/x.gif"))
        assertFalse(Klipy.media("/data/user/0/ua.dvoie.chat/files/a.webp"))
        assertFalse(Klipy.media(""))
    }
}
