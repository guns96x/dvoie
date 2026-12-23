package ua.dvoie.chat.signal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.InvalidMessageException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.UntrustedIdentityException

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
        var now = 1_000_000L
        recv(b, a, send(a, b, "до")); recv(a, b, send(b, a, "до-відповідь"))
        val oldId = a.engine.peerIdentity("oksana")
        b.reinstall()
        // Стара сесія Павла вже не підходить — Оксана не розшифрує.
        try { recv(b, a, send(a, b, "у порожнечу")); fail("не мало розшифруватись") } catch (_: Exception) { }
        // Застосунок бачить новий ключ у профілі → скидає сесію й будує нову.
        val newId = Bundle.fromMap(b.publish())!!.identity
        a.engine.refresh("oksana")
        // Новий ключ без згоди людини не приймається — ні для надсилання, ні для читання (інакше його міг би підставити сервер).
        try { send(a, b, "секрет чужому"); fail("зашифровано новому ключу без згоди") } catch (_: UntrustedIdentityException) { }
        try { recv(a, b, send(b, a, "від незнайомого ключа")); fail("прийнято від нового ключа без згоди") } catch (_: UntrustedIdentityException) { }
        assertArrayEquals(oldId, a.engine.peerIdentity("oksana"))
        assertArrayEquals(newId, a.engine.pending("oksana"))
        a.reload(); a.engine = SignalEngine(Store(a.data) { }, clock = { now })   // рішення не минає з перезапуском
        assertArrayEquals(newId, a.engine.pending("oksana"))
        assertTrue(!a.engine.accept("oksana", oldId!!))   // підтвердити можна лише той ключ, який показали
        assertTrue(a.engine.accept("oksana", newId))
        assertTrue(!a.engine.see("oksana", oldId)); assertTrue(a.engine.pending("oksana") == null)   // запізнілий старий профіль — не нова тривога
        now += 700_000; assertTrue(!a.engine.see("oksana", oldId)); assertArrayEquals(oldId, a.engine.pending("oksana"))   // повернулась на старий телефон — питаємо
        assertTrue(a.engine.see("oksana", newId)); assertTrue(a.engine.pending("oksana") == null)
        assertEquals("після перевстановлення", recv(b, a, send(a, b, "після перевстановлення")))
        assertEquals("працює", recv(a, b, send(b, a, "працює")))
        assertNotNull(oldId)
        assertTrue(!oldId!!.contentEquals(a.engine.peerIdentity("oksana")!!))
    }

    @Test fun peerResetsAndInitiates() {
        // Оксана не змогла розшифрувати → скидає сесію й сама пише першою: у Павла нова сесія приймається.
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "1")); recv(a, b, send(b, a, "2"))
        b.engine.refresh("pavlo")
        val m = send(b, a, "скидання")
        assertEquals(3, m.first)
        assertEquals("скидання", recv(a, b, m))
        assertEquals("знову разом", recv(b, a, send(a, b, "знову разом")))
    }

    @Test fun replayedFirstMessageIsRejected() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        val m = send(a, b, "секрет")
        assertEquals("секрет", recv(b, a, m))
        fun rejected(what: String, vararg why: Class<*>) {
            val e = runCatching { recv(b, a, m) }.exceptionOrNull()
            assertTrue("$what: $e", e != null && why.any { it.isInstance(e) })
        }
        val dup = DuplicateMessageException::class.java; val used = ReusedBaseKeyException::class.java
        rejected("одразу", dup)
        b.engine.refresh("pavlo"); rejected("після оновлення сесії", dup)
        b.data.sessions.clear(); rejected("сесію стерто", used, InvalidMessageException::class.java)
        b.reload(); rejected("після перезапуску", used, InvalidMessageException::class.java)
        b.data.rotate(); b.reload(); rejected("після зміни ключів", used, InvalidMessageException::class.java)
        assertEquals("нове після повтору", recv(b, a, Phone("pavlo", a.data).let { a.engine.refresh("oksana"); send(a, b, "нове після повтору") }))
        repeat(6) { b.data.rotate() }; rejected("ключі вже стерто", InvalidKeyIdException::class.java, InvalidMessageException::class.java)
        assertTrue(b.data.usedBase.isEmpty())   // пам'ять про використане не росте безмежно
    }

    @Test fun refreshKeepsMessagesInFlight() {
        val a = Phone("pavlo"); val b = Phone("oksana")
        recv(b, a, send(a, b, "1")); recv(a, b, send(b, a, "2"))
        val late = send(a, b, "у дорозі")
        b.engine.refresh("pavlo")
        val fresh = send(b, a, "нова сесія")
        assertEquals(3, fresh.first)
        assertEquals("у дорозі", recv(b, a, late))
        assertEquals("нова сесія", recv(a, b, fresh))
        assertEquals("далі", recv(b, a, send(a, b, "далі")))
    }

    @Test fun boxKeyIsBoundToIdentity() {
        val a = Phone("pavlo"); val b = Phone("oksana"); val evil = Phone("server")
        recv(b, a, send(a, b, "x"))
        val box = ByteArray(32) { it.toByte() }; val other = ByteArray(32) { 7 }
        val sig = b.engine.signBox("oksana", box)
        assertTrue(!a.engine.boxSigned("oksana"))
        assertTrue(!a.engine.checkBox("oksana", other, sig))                                    // підмінили ключ
        assertTrue(!a.engine.checkBox("oksana", other, evil.engine.signBox("oksana", other)))   // підписав не той
        assertTrue(!a.engine.checkBox("oksana", box, b.engine.signBox("cat", box)))             // чужий uid
        assertTrue(!a.engine.checkBox("oksana", box, ByteArray(0)))
        assertTrue(a.engine.checkBox("oksana", box, sig))
        a.reload(); assertTrue(a.engine.boxSigned("oksana"))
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
