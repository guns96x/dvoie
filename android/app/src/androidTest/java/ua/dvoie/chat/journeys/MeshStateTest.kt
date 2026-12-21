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
