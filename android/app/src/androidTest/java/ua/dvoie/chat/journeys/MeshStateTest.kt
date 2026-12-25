package ua.dvoie.chat.journeys

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.mesh.Mesh
import java.io.File

/** Мережа Dvoie: що лишається на телефоні після стирання, виходу з акаунта й перевстановлення у співрозмовника. */
@RunWith(AndroidJUnit4::class)
class MeshStateTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val sp = ctx.getSharedPreferences("mesh", Context.MODE_PRIVATE)
    private val own = File(ctx.filesDir, "mesh/own/test-own-0001.json")
    private val carry = File(ctx.filesDir, "mesh/carry/test-carry-01.json")

    private fun files() { listOf(own, carry).forEach { it.parentFile!!.mkdirs(); it.writeText("{}") } }

    @Test fun wipeRemovesOwnEnvelopes(): Unit = runBlocking {
        files()
        try {
            Mesh.forgetOwn()
            assertFalse("свій конверт (видно, у якому чаті) стерто", own.exists())
            assertTrue("чужий — зашифрований, хай дійде", carry.exists())
        } finally { own.delete(); carry.delete() }
    }

    /** Прострочене й недописане — геть; живе лишається. Прострочений свій конверт тримав пошук сусідів увімкненим до перезапуску. */
    @Test fun sweepKeepsOnlyLiving(): Unit = runBlocking {
        files(); val alive = File(ctx.filesDir, "mesh/carry/test-alive-01.json"); val tmp = File(ctx.filesDir, "mesh/test-half-01.tmp"); val now = System.currentTimeMillis()
        try {
            own.writeText("""{"env":{"e":${now - 1000}}}"""); carry.writeText("""{"e":${now - 1000}}"""); alive.writeText("""{"i":"test-alive-01","e":${now + 1_000_000}}"""); tmp.writeText("{")
            Mesh.sweep()
            assertFalse(own.exists()); assertFalse(carry.exists()); assertFalse(tmp.exists()); assertTrue(alive.exists())
            assertEquals(listOf("test-alive-01"), Mesh.toSend(emptySet()).map { it.optString("i") }.filter { it.startsWith("test-") }.toList())
        } finally { listOf(own, carry, alive, tmp).forEach { it.delete() } }
    }

    /** Група: «усі мої конверти підтверджено» — ще не «дійшло всім», якщо комусь конверта й не складали. */
    @Test fun groupTickNeedsEveryone(): Unit = runBlocking {
        val g = "g" + "4".repeat(32); val id = ua.dvoie.chat.data.Repo.uuid(); val d = ua.dvoie.chat.data.Repo.dao
        try {
            d.insert(ua.dvoie.chat.data.Msg(id, g, true, "text", "всім", System.currentTimeMillis(), 0))
            ua.dvoie.chat.data.Repo.meshState(Mesh.groupId(id, "u1"), true); assertEquals("одинадцятий ще не отримав", 0, d.msg(id)!!.status)
            Mesh.whole(id); ua.dvoie.chat.data.Repo.meshState(Mesh.groupId(id, "u1"), true); assertEquals(2, d.msg(id)!!.status)
        } finally { d.clearChat(g); sp.edit().remove("all_$id").commit() }
    }

    @Test fun signOutForgetsServerKey(): Unit = runBlocking {
        val was = sp.all.filterKeys { it in setOf("kid", "rk", "kuid") }
        files()
        try {
            sp.edit().putString("kid", "old-account").putString("rk", "x").putString("kuid", "old").commit()
            Mesh.forgetAccount()
            assertFalse(own.exists())
            listOf("kid", "rk", "kuid").forEach { assertFalse("$it стерто", sp.contains(it)) }
        } finally {
            own.delete(); carry.delete()
            sp.edit().apply { was.forEach { (k, v) -> putString(k, v as String) } }.commit()
        }
    }

    @Test fun peerReinstallSendsPairKeyAgain() {
        try {
            sp.edit().putBoolean("sent_t_1", true).putString("peer_t_1", "x").putString("my_t_1", "mine").putBoolean("sent_t_2", true).commit()
            Mesh.onPeerReinstalled("t_1")
            assertFalse("передамо ключ знову", sp.getBoolean("sent_t_1", false))
            assertFalse("старий ключ співрозмовника не діє", sp.contains("peer_t_1"))
            assertEquals("mine", sp.getString("my_t_1", null))
            assertTrue("інші чати не зачеплено", sp.getBoolean("sent_t_2", false))
        } finally { sp.edit().remove("sent_t_1").remove("peer_t_1").remove("my_t_1").remove("sent_t_2").commit() }
    }
}
