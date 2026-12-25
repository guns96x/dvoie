package ua.dvoie.chat.data

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.mesh.MeshCrypto

class MeshCryptoTest {
    private val now = 1_766_000_000_000L
    private val relay = MeshCrypto.random(32)
    private val pair = MeshCrypto.random(32)
    private val header = JSONObject().put("chat", "a_b").put("from", "a").put("to", "b").put("v", 2).put("st", 1).put("ct", "Y3Q=")

    @Test fun nodeVector() {
        // згенеровано functions/mesh.js-сумісним кодом (Node crypto): формати мають збігатися з сервером
        val rk = MeshCrypto.dec("AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=")
        val ck = MeshCrypto.open(rk, "BwcHBwcHBwcHBwcHj/Hopg2ss6MbmAYypMJlyKWrg9tmaQ1bCSAxv+QWUK9bS5ttyJi8R97M/dGTtp4n", "dvoie-mesh-ws|vec-00000001")
        assertArrayEquals(ByteArray(32) { 2 }, ck)
        assertEquals("{\"chat\":\"a_b\"}", String(MeshCrypto.open(ck, "BwcHBwcHBwcHBwcH+nG+eAQwxt4VRYZzdkBxPg6yzt82GGEVhDg1hTbZ", "dvoie-mesh-c|vec-00000001")))
        assertEquals("VqBe8G/RPzs=", MeshCrypto.tag(ByteArray(32) { 3 }, 20000))
    }

    @Test fun directRoundTrip() {
        val env = MeshCrypto.build("msg-123456789", now + MeshCrypto.DAY, "kid-abcdefgh", relay, pair, header, now)
        assertTrue(MeshCrypto.sane(env, now))
        val o = MeshCrypto.openDirect(env, pair)!!
        assertEquals(header.toString(), o.header.toString())
        assertTrue("адресат підтверджує справжнім токеном", MeshCrypto.ackValid(env.getString("a"), o.ack))
        assertFalse("підроблене підтвердження", MeshCrypto.ackValid(env.getString("a"), MeshCrypto.enc(MeshCrypto.random(16))))
        assertNull("чужий ключ", MeshCrypto.openDirect(env, MeshCrypto.random(32)))
        assertTrue(env.getString("t") in MeshCrypto.tagsFor(pair, now + 3 * MeshCrypto.DAY))
        assertFalse(env.toString().contains("\"a_b\""))   // заголовок не видно носієві
    }

    @Test fun tamperAndTransplant() {
        val env = MeshCrypto.build("msg-123456789", now + MeshCrypto.DAY, "kid-abcdefgh", relay, pair, header, now)
        val bad = JSONObject(env.toString()).put("c", env.getString("c").dropLast(4) + "AAA=")
        assertNull(MeshCrypto.openDirect(bad, pair))
        // той самий шифротекст під іншим id не відкривається (id — у AAD)
        val moved = JSONObject(env.toString()).put("i", "msg-999999999")
        assertNull(MeshCrypto.openDirect(moved, pair))
        // без ключа пари — немає мітки й wp, лише сервер
        val srv = MeshCrypto.build("msg-123456789", now + MeshCrypto.DAY, "kid-abcdefgh", relay, null, header, now)
        assertFalse(srv.has("t") || srv.has("wp"))
        val ck = MeshCrypto.open(relay, srv.getString("ws"), "dvoie-mesh-ws|msg-123456789")
        assertEquals(header.toString(), String(MeshCrypto.open(ck, srv.getString("c"), "dvoie-mesh-c|msg-123456789")))
    }

    @Test fun sanity() {
        val env = MeshCrypto.build("msg-123456789", now + MeshCrypto.DAY, "kid-abcdefgh", relay, pair, header, now)
        assertFalse("прострочене", MeshCrypto.sane(env, now + 2 * MeshCrypto.DAY))
        assertFalse("забагато стрибків", MeshCrypto.sane(JSONObject(env.toString()).put("h", MeshCrypto.MAX_HOPS + 1), now))
        assertFalse("поганий id", MeshCrypto.sane(JSONObject(env.toString()).put("i", "../x"), now))
        assertNotEquals(MeshCrypto.tag(pair, 1), MeshCrypto.tag(pair, 2))
    }

    /** «Дійшло до інтернету» й «адресат отримав» — різні токени: сервер другого не видасть, а носій не сплутає одне з іншим. */
    @org.junit.Test fun twoKindsOfReceipts() {
        val ck = MeshCrypto.random(32); val a = MeshCrypto.ackToken(ck); val g = MeshCrypto.gotToken(ck)
        org.junit.Assert.assertNotEquals(a, g); org.junit.Assert.assertTrue(MeshCrypto.ackValid(MeshCrypto.commit(g), g)); org.junit.Assert.assertFalse(MeshCrypto.ackValid(MeshCrypto.commit(g), a))
        val pk = MeshCrypto.random(32); val now = 1_800_000_000_000L
        val e = MeshCrypto.build("0123456789abcdef", now + MeshCrypto.DAY, "kid_kid_kid", MeshCrypto.random(32), pk, org.json.JSONObject().put("chat", "a_b"), now)
        val o = MeshCrypto.openDirect(e, pk)!!
        org.junit.Assert.assertTrue(MeshCrypto.ackValid(e.getString("g"), o.got) && MeshCrypto.ackValid(e.getString("a"), o.ack) && !MeshCrypto.ackValid(e.getString("g"), o.ack))
        org.junit.Assert.assertTrue("старий конверт без g — теж придатний", MeshCrypto.sane(org.json.JSONObject(e.toString()).apply { remove("g") }, now))
        org.junit.Assert.assertTrue("довгий ланцюжок", MeshCrypto.sane(e.put("h", 60), now))
    }
}
