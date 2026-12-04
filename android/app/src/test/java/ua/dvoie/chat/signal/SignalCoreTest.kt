package ua.dvoie.chat.signal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Два «телефони» розмовляють через протокол Signal. */
class SignalCoreTest {
    private class Phone(val uid: String, var data: StoreData = StoreData.create()) {
        var saves = 0
        var engine = SignalEngine(Store(data) { saves++ })
        /** Як після перезапуску застосунку: зберегли на диск і завантажили. */
        fun reload() { data = StoreData.decode(data.encode()); engine = SignalEngine(Store(data) { saves++ }) }
        /** Як після перевстановлення: усе нове. */
        fun reinstall() { data = StoreData.create(); engine = SignalEngine(Store(data) { saves++ }) }
        fun publish(): Map<String, Any> = engine.bundle().toMap()
    }

    private fun send(from: Phone, to: Phone, text: String): Pair<Int, ByteArray> {
        val b = if (from.engine.hasSession(to.uid)) null else Bundle.fromMap(to.publish())
        return from.engine.encrypt(to.uid, text.toByteArray(), b)
    }

    private fun recv(at: Phone, from: Phone, m: Pair<Int, ByteArray>) = String(at.engine.decrypt(from.uid, m.first, m.second))

    @Test fun firstMessageAndReply() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        val m1 = send(a, b, "Привіт ❤️")
        assertEquals(3, m1.first) // PREKEY_TYPE — перше повідомлення несе ключі
        assertEquals("Привіт ❤️", recv(b, a, m1))
        val r1 = send(b, a, "Привіт!")
        assertEquals("Привіт!", recv(a, b, r1))
        val m2 = send(a, b, "Як ти?")
        assertEquals(2, m2.first) // далі — звичайні повідомлення Double Ratchet
        assertEquals("Як ти?", recv(b, a, m2))
    }

    @Test fun keysChangeEveryMessage() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "1")); recv(a, b, send(b, a, "2"))
        val x = send(a, b, "однаковий текст"); val y = send(a, b, "однаковий текст")
        assertNotEquals(x.second.toList(), y.second.toList())
        assertEquals("однаковий текст", recv(b, a, x)); assertEquals("однаковий текст", recv(b, a, y))
    }

    @Test fun outOfOrderDelivery() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "старт"))
        val ms = (1..6).map { send(a, b, "m$it") }
        listOf(3, 0, 5, 1, 4, 2).forEach { i -> assertEquals("m${i + 1}", recv(b, a, ms[i])) }
    }

    @Test fun survivesRestartBothSides() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "раз")); recv(a, b, send(b, a, "два"))
        a.reload(); b.reload()
        assertEquals("три", recv(b, a, send(a, b, "три")))
        assertEquals("чотири", recv(a, b, send(b, a, "чотири")))
        assertTrue(a.saves > 0)
    }

    @Test fun bothStartAtTheSameTime() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        val ma = send(a, b, "від Павла"); val mb = send(b, a, "від Оксани")
        assertEquals("від Павла", recv(b, a, ma)); assertEquals("від Оксани", recv(a, b, mb))
        // і далі розмова продовжується в обидва боки
        assertEquals("далі 1", recv(b, a, send(a, b, "далі 1")))
        assertEquals("далі 2", recv(a, b, send(b, a, "далі 2")))
        assertEquals("далі 3", recv(b, a, send(a, b, "далі 3")))
    }

    @Test fun reinstallRecoversAfterReset() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "до")); recv(a, b, send(b, a, "до-відповідь"))
        val oldId = a.engine.peerIdentity("oksana")
        b.reinstall()
        // Стара сесія Павла вже не підходить — Оксана не розшифрує.
        try { recv(b, a, send(a, b, "у порожнечу")); fail("не мало розшифруватись") } catch (_: Exception) { }
        // Застосунок бачить новий ключ у профілі → скидає сесію й будує нову.
        a.engine.reset("oksana")
        assertEquals("після перевстановлення", recv(b, a, send(a, b, "після перевстановлення")))
        assertEquals("працює", recv(a, b, send(b, a, "працює")))
        assertNotNull(oldId)
        assertTrue(!oldId!!.contentEquals(a.engine.peerIdentity("oksana")!!))
    }

    @Test fun peerResetsAndInitiates() {
        // Оксана не змогла розшифрувати → скидає сесію й сама пише першою: у Павла нова сесія приймається.
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "1")); recv(a, b, send(b, a, "2"))
        b.engine.reset("pavlo")
        val m = send(b, a, "скидання")
        assertEquals(3, m.first)
        assertEquals("скидання", recv(a, b, m))
        assertEquals("знову разом", recv(b, a, send(a, b, "знову разом")))
    }

    @Test fun safetyNumberMatchesOnBothPhones() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "x")); recv(a, b, send(b, a, "y"))
        val na = a.engine.safetyNumber("pavlo", "oksana"); val nb = b.engine.safetyNumber("oksana", "pavlo")
        assertNotNull(na); assertEquals(na, nb); assertEquals(60, na!!.length)
    }

    @Test fun bundleRoundTripAndRotation() {
        val a = Phone("pavlo")
        val b1 = Bundle.fromMap(a.publish())!!
        assertArrayEquals(a.engine.myIdentity(), b1.identity)
        val b = Phone("oksana")
        recv(a, b, send(b, a, "до ротації"))
        a.data.rotate(); a.reload()
        // Старі повідомлення сесії продовжують працювати, а нові набори — з новими ключами.
        assertEquals("після ротації", recv(a, b, send(b, a, "після ротації")))
        assertNotEquals(b1.spkId, Bundle.fromMap(a.publish())!!.spkId)
    }
}
