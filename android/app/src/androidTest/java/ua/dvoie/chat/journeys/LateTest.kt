package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Late
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo

/** Довге відео, яке обігнав текст: «прочитано» лише тоді, коли його справді забрали й побачили. */
@RunWith(AndroidJUnit4::class)
class LateTest {
    private val pair = "La_Lb"; private val gid = "g" + "7".repeat(32)
    private fun wipe() = runBlocking { Repo.dao.clearMessages(); Repo.dao.clearHeld(); Repo.dao.deleteChat(pair); Repo.dao.deleteChat(gid); Late.clear() }
    @Before fun clean() = wipe()
    @After fun back() = wipe()

    private fun msg(id: String, ts: Long, chat: String = pair) = Msg(id, chat, true, "text", id, ts, 0, seen = true)
    private suspend fun st(id: String) = Repo.dao.msg(id)!!.status
    private suspend fun read(upTo: Long, at: Long) = Repo.peerMarks(pair, upTo, upTo, at, mapOf("Lb" to Late.Peer(upTo, at)))
    private suspend fun sent(id: String, to: List<String> = listOf("Lb")) { val m = Repo.dao.msg(id)!!; Late.sent(m, to); Repo.dao.raiseStatus(id, 1); Late.settle(m.chatId) }

    @Test fun overtakenVideoWaitsForItself() = runBlocking {
        val d = Repo.dao; d.upsertChat(Chat(pair, "Lb", "Оленка", "", null, "")); read(5, 1)
        d.insert(msg("video", 100)); d.insert(msg("text", 200)); Late.sending(pair, "text")
        sent("text"); read(200, 1000); assertEquals("текст прочитано", 3, st("text"))
        // відео вивантажилось лише тепер
        Late.sending(pair, "video"); sent("video"); read(200, 1000); assertEquals("відео ще на сервері", 1, st("video"))
        read(200, 1000); Late.picked(pair, "video", "Lb"); assertEquals("забрали, але не бачили", 2, st("video"))
        read(200, 1000); assertEquals(2, st("video"))
        read(200, 1500); assertEquals("прочитали", 3, st("video")); assertEquals(1500L, d.msg("video")!!.readAt); assertNull(d.lateOne("late_video"))
    }

    /** Слабкий зв'язок: співрозмовник прочитав раніше, ніж до нас дійшла відповідь сервера. */
    @Test fun answerLaterThanRead() = runBlocking {
        val d = Repo.dao; d.upsertChat(Chat(pair, "Lb", "Оленка", "", null, "")); read(5, 1)
        d.insert(msg("a", 100)); d.insert(msg("b", 200)); listOf("a", "b").forEach { Late.sending(pair, it) }
        read(200, 900); d.raiseStatus("b", 1); sent("a"); Late.picked(pair, "a", "Lb"); assertEquals(3, st("a"))
        // нікого не обганяли — усе як завжди, без зайвих записів
        d.insert(msg("c", 300)); Late.sending(pair, "c"); sent("c"); assertNull(d.lateOne("late_c")); read(300, 1200); assertEquals(3, st("c")); assertEquals(3, st("b"))
    }

    @Test fun groupWaitsForEveryone() = runBlocking {
        val d = Repo.dao; d.upsertChat(Chat(gid, "", "Родина", "", null, "", kind = 1, members = "[]", role = "admin"))
        suspend fun marks(b: Long, c: Long) = Repo.peerMarks(gid, 200, 200, 1, mapOf("Lb" to Late.Peer(200, b), "Lc" to Late.Peer(200, c)))
        d.insert(msg("gv", 100, gid)); d.insert(msg("gt", 200, gid)); marks(1, 1); Late.sending(gid, "gv"); d.raiseStatus("gt", 1)
        sent("gv", listOf("Lb", "Lc")); marks(1, 1); assertEquals(3, st("gt")); assertEquals(1, st("gv"))
        Late.picked(gid, "gv", "Lb"); marks(9, 1); assertEquals("один ще не забрав", 1, st("gv")); assertEquals(setOf("Lc"), Late.notYet(gid, "gv"))
        Late.picked(gid, "gv", "Lc"); assertEquals(2, st("gv")); marks(9, 9); assertEquals(3, st("gv")); assertTrue(Late.notYet(gid, "gv").isEmpty())
    }

    /** Довге відео в групу дійшло з фону: процес щойно піднявся й позначок учасників ще не бачив — це не «всі забрали». */
    @Test fun groupMarksUnknownIsNotDelivered() = runBlocking {
        val d = Repo.dao; d.upsertChat(Chat(gid, "", "Родина", "", null, "", kind = 1, members = "[]", role = "admin"))
        d.insert(msg("gv", 100, gid)); d.insert(msg("gt", 200, gid)); d.raiseStatus("gt", 1); Late.clear()
        sent("gv", listOf("Lb", "Lc")); assertEquals("позначок ще не бачили, а вже ✓✓", 1, st("gv"))
        Repo.peerMarks(gid, 200, 200, 1, mapOf("Lb" to Late.Peer(200, 5), "Lc" to Late.Peer(200, 5))); assertEquals(1, st("gv"))
        Late.picked(gid, "gv", "Lb"); Late.picked(gid, "gv", "Lc"); assertEquals(2, st("gv"))
    }
}
