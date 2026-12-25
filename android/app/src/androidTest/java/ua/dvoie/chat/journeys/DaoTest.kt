package ua.dvoie.chat.journeys

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.AppDb
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Note

/** Запити бази, на яких тримається «нічого не губиться» (рев'ю 22.12.2026). База — лише в пам'яті. */
@RunWith(AndroidJUnit4::class)
class DaoTest {
    private val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDb::class.java).build()
    private val d = db.dao()
    @After fun close() = db.close()
    private fun out(id: String, ts: Long, status: Int = 1, sendAt: Long = 0, openAt: Long = 0) = Msg(id, "c", true, "text", "т$id", ts, status, localPath = "/f/$id", sendAt = sendAt, openAt = openAt)
    private fun inc(id: String, ts: Long, type: String = "text") = Msg(id, "c", false, type, "т$id", ts, 1)

    /** Дві короткі черги в «held» (хаос 22.12): не плутаються з утриманим від незнайомців, сигнали йдуть по порядку кожного чату. */
    @Test fun journalAndOutbox() = runBlocking {
        fun h(id: String, q: String, who: String, ts: Long) = ua.dvoie.chat.data.Held(id, q, who, ts, "{}")
        d.hold(h("s1", "g1", "x", 1)); d.journal(h("in1", ua.dvoie.chat.data.Held.IN, "x", 1))
        listOf("a", "b", "c").forEachIndexed { i, s -> d.journal(h(s, ua.dvoie.chat.data.Held.OUT, "c1", 9L - i)) }; d.journal(h("z", ua.dvoie.chat.data.Held.OUT, "c2", 1))
        assertEquals("порядок запису, а не годинника", listOf("a", "b", "c"), d.outOf("c1").map { it.id }); assertEquals(setOf("c1", "c2"), d.outChats().toSet())
        assertEquals(listOf("g1"), d.heldChats()); assertEquals("x", d.journaled("in1")!!.sender); assertNull(d.journaled("s1")); assertNull(d.journaled("a"))
        d.dropHeld("a"); assertEquals("b", d.outOf("c1").first().id)
    }

    /** «Очистити для обох» не чіпає написаного пізніше й ще не надісланого; однаковий час — однаковий порядок в обох. */
    @Test fun clearKeepsNewerAndUnsent() = runBlocking {
        listOf(out("old", 1), inc("in", 2), out("waits", 2, 0), out("new", 9), inc("b", 5), inc("a", 5)).forEach { d.insert(it) }
        assertEquals(9L, d.newestTs("c")); assertEquals(listOf("new", "b", "a"), d.lastIn("c", 3).map { it.id })
        assertEquals("файли — лише тих, кого стираємо", setOf("/f/old"), d.pathsUpTo("c", 5).toSet()); d.clearUpTo("c", 5)
        assertEquals("новіше й ненадіслане лишилось", listOf("new", "waits"), d.lastIn("c", 9).map { it.id }); assertEquals(null, d.msg("old")!!.text); assertTrue(d.msg("in")!!.deleted)
    }

    /** Автовидалення не чіпає того, що ще не дійшло до людини. */
    @Test fun expireKeepsUnsent() = runBlocking {
        listOf(out("sent", 1), out("later", 1, 0, sendAt = 9_999), out("online", 1, 0, sendAt = -1), out("offline", 1, 0), out("failed", 1, -1), out("capsule", 1, 1, openAt = 9_999), inc("in", 1)).forEach { d.insert(it) }
        assertEquals(listOf("/f/sent"), d.expiringPaths("c", 100))
        assertEquals(2, d.expire("c", 100))
        assertNull(d.msg("sent")!!.text); assertTrue(d.msg("in")!!.deleted)
        for (id in listOf("later", "online", "offline", "failed", "capsule")) assertEquals("т$id", d.msg(id)!!.also { assertTrue(id, !it.deleted) }.text)
        assertEquals("later", d.dueScheduled(10_000).single().id); assertEquals("online", d.whenOnline("c").single().id)
    }

    /** Скасоване відкладене не воскресає: надсилаємо лише те, що вдалося перевести. */
    @Test fun cancelledIsNotReleased() = runBlocking {
        d.insert(out("a", 1, 0, sendAt = 5)); d.insert(out("b", 1, 0, sendAt = 5))
        assertEquals(1, d.cancelHeld("b")); d.forget("b")
        assertEquals(1, d.release("a", 10, 5)); assertEquals(0, d.release("b", 11, 5)); assertEquals("двічі — ні", 0, d.release("a", 12, 5))
        assertTrue(d.msg("b")!!.deleted); assertEquals(0L, d.msg("a")!!.sendAt)
        d.setStatus("a", 1); assertEquals("уже пішло", 0, d.cancelHeld("a"))
    }

    /** Реакція, правка й файл не перезаписують одне одного; видалене не оживає. */
    @Test fun fieldsDoNotClobber() = runBlocking {
        d.insert(inc("m", 1, "image").copy(dl = 1, remotePath = "r", mediaKey = "k"))
        d.setText("m", "нове"); assertEquals(1, d.setLocal("m", "/f/m")); d.setReactionMine("m", "❤️"); d.setReactionPeer("m", "👍")
        d.msg("m")!!.let { assertEquals("нове", it.text); assertEquals("/f/m", it.localPath); assertEquals(0, it.dl); assertEquals("❤️", it.reactionMine); assertEquals("👍", it.reactionPeer) }
        d.forget("m"); d.setText("m", "x"); d.setReactionMine("m", "x")
        assertEquals(0, d.setLocal("m", "/f/z")); assertEquals(0, d.setRemote("m", "p", "k")); assertEquals(0, d.setFile("m", "p", "v", 1, 1, 1))
        d.msg("m")!!.let { assertTrue(it.deleted); assertNull(it.text); assertNull(it.localPath) }
    }

    /** Копія: видалили старе посеред читання — решта на місці (зі зсувом №1001 пропадав). */
    @Test fun backupPagesSurviveDeletion() = runBlocking {
        repeat(25) { d.insert(inc("%02d".format(it), (it / 3).toLong())) }
        val got = ArrayList<String>(); var ts = Long.MIN_VALUE; var id = ""
        while (true) {
            val p = d.pageAfter(ts, id, 10).ifEmpty { break }
            got += p.map { it.id }; ts = p.last().ts; id = p.last().id
            d.forget("04")
        }
        assertEquals((0 until 25).map { "%02d".format(it) }, got)
    }

    @Test fun notesBelongToPerson() = runBlocking {
        d.saveNote(Note("old", "note", 1, "{}")); d.adoptNotes("A"); d.saveNote(Note("b", "note", 2, "{}", "B")); d.adoptNotes("B")
        assertEquals(listOf("old"), d.notesFlow("A").first().map { it.id }); assertEquals(listOf("b"), d.notes("B").map { it.id })
    }

    /** Прослухали голосові з пуша — старіший непрочитаний текст лишається непрочитаним. */
    @Test fun textBehindVoicesStaysUnread() = runBlocking {
        d.insert(inc("text", 1)); val v = (2..8).map { "v$it" }; v.forEachIndexed { i, id -> d.insert(inc(id, 2L + i, "voice")) }
        assertEquals(1, d.unseenExcept("c", v))
        d.insert(inc("new", 99)); d.markSeenUpTo("c", 8)
        assertEquals(1, d.unseenCount("c"))
    }

    @Test fun allUnheardInParts() = runBlocking {
        repeat(1001) { d.insert(inc("v$it", it.toLong(), "voice")) }
        var n = 0
        while (true) { val p = d.unheardPage(null, 0, 5_000).ifEmpty { break }; d.markPlayedAll(p.map { it.id }); n += p.size }
        assertEquals(1001, n); assertTrue(d.unheardList(0).isEmpty())
    }

    @Test fun clearWipesContent() = runBlocking {
        d.insert(out("a", 1)); d.insert(inc("b", 2)); assertEquals(listOf("/f/a"), d.pathsOf("c")); d.clearChat("c")
        assertTrue(listOf("a", "b").all { d.msg(it)!!.let { m -> m.deleted && m.text == null && m.localPath == null } }); assertTrue(d.livePaths().isEmpty())
    }
}
