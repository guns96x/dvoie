package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.ChatJump
import ua.dvoie.chat.ui.history

/** Довгий чат відкривається з найновіших 400, але ніколи не ціною місця, куди людину чекають (data — ui/ChatScreen.kt, history). */
@RunWith(AndroidJUnit4::class)
class HistoryTest {
    private val all = 1200
    private fun m(i: Int, seen: Boolean = true) = Msg("H$i", "H_c", false, "text", "№$i", 1_700_000_000_000L + i, 1, seen = seen)
    @Before fun fill() = runBlocking { clear(); Repo.dao.upsertChat(Chat("H_c", "uh", "Довгий", "long", null, "AAAA")); repeat(all) { Repo.dao.insert(m(it)) } }
    @After fun clear() = runBlocking { ChatJump.pending = null; Repo.dao.clearMessages(); Repo.dao.deleteChat("H_c") }
    private fun first(at: Int = 0) = runBlocking { history("H_c", at).first() }

    @Test fun newestFirstThenAll() = runBlocking {
        val (head, full) = history("H_c", 0).take(2).toList()
        assertEquals(400, head.size); assertEquals(all, full.size)
        assertEquals("початок списку той самий — нічого не стрибне", full.map { it.id }.filter { id -> head.any { it.id == id } }, head.map { it.id })
        assertEquals(setOf("H${all - 1}", "H${all - 400}"), setOf(head.first().id, head.last().id))
    }
    @Test fun allAtOnceWhenDeeper() {
        assertEquals("повернення на місце", all, first(at = 700).size)
        ChatJump.pending = "H10"; assertEquals("перехід до давнього", all, first().size); ChatJump.pending = "H1190"; assertEquals(400, first().size); ChatJump.pending = null
        runBlocking { Repo.dao.update(m(1100, seen = false)) }; assertEquals("непрочитане близько", 400, first().size)
        runBlocking { Repo.dao.update(m(5, seen = false)) }; assertEquals("непрочитане глибоко", all, first().size)
    }
    /** Нове, правка, видалення й зміни в давньому: екран щоразу сходиться до того, що справді в базі, а нове видно за мить. */
    @Test fun followsEveryChange() = runBlocking {
        val seen = java.util.concurrent.atomic.AtomicReference<List<Msg>>(emptyList()); val r = java.util.Random(7); val d = Repo.dao
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) { history("H_c", 0).collect { l ->
            org.junit.Assert.assertEquals("порядок", l.sortedWith(compareByDescending<Msg> { it.ts }.thenByDescending { it.id }).map { it.id }, l.map { it.id }); org.junit.Assert.assertEquals("двічі те саме", l.size, l.distinctBy { it.id }.size); seen.set(l) } }
        suspend fun until(what: String, ms: Long, ok: () -> Boolean): Long { val t = System.nanoTime(); while (!ok()) { if (System.nanoTime() - t > ms * 1_000_000) org.junit.Assert.fail(what); kotlinx.coroutines.delay(2) }; return (System.nanoTime() - t) / 1_000_000 }
        until("уся історія", 5_000) { seen.get().size == all }
        var slow = 0L
        for (n in 0 until 40) {
            when (r.nextInt(5)) {
                4 -> r.nextInt(all).let { i -> d.update(m(i).copy(ts = 1_700_000_000_000L + all + 100 + n)) }   // капсула відкрилась: із давніх — у нові
                0, 1 -> { val id = "N$n"; d.insert(m(all + n).copy(id = id)); slow = maxOf(slow, until("нове $id", 1_500) { seen.get().take(80).any { it.id == id } }) }
                2 -> d.update(m(r.nextInt(all)).copy(text = "правка $n"))
                else -> d.update(m(r.nextInt(all)).copy(deleted = true))
            }
            if (r.nextInt(3) == 0) kotlinx.coroutines.delay(r.nextInt(400).toLong())
        }
        until("зійшлось із базою", 6_000) { runBlocking { d.allIn("H_c") } == seen.get() }
        android.util.Log.i("DBSPEED", "нове на екрані щонайдовше за $slow мс"); job.cancel(); assertEquals(true, slow < 400)
    }
    /** Чужі чати й новини внизу не перечитують усю історію, а зміна в давньому — так (одним читанням). */
    @Test fun deepReadsOnlyWhenNeeded() = runBlocking {
        val d = Repo.dao; val seen = java.util.concurrent.atomic.AtomicReference<List<Msg>>(emptyList())
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) { history("H_c", 0).collect { seen.set(it) } }
        suspend fun until(what: String, ok: () -> Boolean) { val t = System.nanoTime(); while (!ok()) { if (System.nanoTime() - t > 5_000_000_000) org.junit.Assert.fail(what); kotlinx.coroutines.delay(5) } }
        try {
            until("уся історія") { seen.get().size == all }; kotlinx.coroutines.delay(900); val was = ua.dvoie.chat.ui.fullReads.get()
            repeat(6) { d.insert(Msg("O$it", "H_other", false, "text", "чуже", 1_700_000_100_000L + it, 1)); d.insert(m(all + it)); d.update(m(all + it).copy(status = 3)); kotlinx.coroutines.delay(150) }
            until("нове на місці") { seen.get().firstOrNull()?.let { it.id == "H${all + 5}" && it.status == 3 } == true }; kotlinx.coroutines.delay(900)
            assertEquals("зайві повні читання", was, ua.dvoie.chat.ui.fullReads.get())
            d.update(m(10).copy(text = "правка в давньому")); until("правка в давньому") { seen.get().any { it.id == "H10" && it.text == "правка в давньому" } }
            d.update(m(20).copy(deleted = true)); until("видалене в давньому") { seen.get().none { it.id == "H20" } }
            d.insert(m(30).copy(id = "X", ts = 1_700_000_000_000L + 30)); until("дослане в давнє") { seen.get().any { it.id == "X" } }
            d.update(m(780).copy(text = "під самою межею")); until("під самою межею") { seen.get().any { it.id == "H780" && it.text == "під самою межею" } }
            // понад двісті нових за раз: межа позаду, і зміна поміж старою межею й найновішими теж не губиться
            repeat(450) { d.insert(m(all + 100 + it)) }; d.update(m(all + 3).copy(text = "між межею й новими")); until("між межею й новими") { seen.get().any { it.id == "H${all + 3}" && it.text == "між межею й новими" } }
            until("зійшлось") { runBlocking { d.allIn("H_c") } == seen.get() }
        } finally { job.cancel() }
        val end = System.nanoTime() + 3_000_000_000; while (d.deepN("H_c") != null && System.nanoTime() < end) kotlinx.coroutines.delay(20)
        assertEquals("чат закрили — нагляд знято", null, d.deepN("H_c"))
    }
    /** Чат очистили, поки читалась уся історія, — старе не вертається на екран. */
    @Test fun clearedStaysCleared() = runBlocking {
        for (wait in listOf(0L, 3, 8, 15, 25, 40, 60, 90)) {
            fill(); val seen = java.util.concurrent.atomic.AtomicReference<List<Msg>?>(null)
            val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Default) { history("H_c", 0).collect { seen.set(it) } }
            while (seen.get() == null) kotlinx.coroutines.delay(1); kotlinx.coroutines.delay(wait); Repo.dao.clearMessages(); kotlinx.coroutines.delay(900)
            assertEquals("пауза $wait", 0, seen.get()!!.size); job.cancel()
        }
    }
    @Test fun shortChatOnce() = runBlocking { repeat(all - 50) { Repo.dao.update(m(it).copy(deleted = true)) }; assertEquals(50, first().size) }
}
