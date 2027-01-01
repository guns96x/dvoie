package ua.dvoie.chat.journeys

import android.app.NotificationManager
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Care
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Reminders
import ua.dvoie.chat.data.ReminderReceiver
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Shared
import ua.dvoie.chat.journeys.J.t

/** «Мамо, ліки о 9:00»: одному дзвонить, доки не підтвердить, а другому — лише якщо не підтвердили (24.12.2026). */
@RunWith(AndroidJUnit4::class)
class CareTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext; private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val now get() = System.currentTimeMillis(); private val id = "care_test"
    private fun until(what: String, ok: () -> Boolean) { val end = now + 8_000; while (!ok()) { assertTrue(what, now < end); Thread.sleep(30) } }
    private fun item(at: Long, who: String, rep: String = "d", author: String = "me", space: String = "a_b", kind: String = "reminder") = Shared.Item(id, author, kind, now, JSONObject().put("text", "Ліки від тиску").put("at", at).put("rep", rep).put("who", who), author == "me", space)
    private fun ring(i: String) = ctx.sendBroadcast(Intent(ctx, ReminderReceiver::class.java).putExtra("id", i).putExtra("text", "Ліки від тиску"))
    private fun note(tag: String?) = nm.activeNotifications.firstOrNull { it.tag == tag && it.id == id.hashCode() }?.notification
    private fun did() = runBlocking { Repo.dao.allIn("a_b").filter { Care.of(it.preview) == id } }

    @Before fun before() { nm.cancelAll(); Reminders.channel(ctx); runBlocking { Repo.dao.upsertChat(Chat("a_b", "peer", "Мама", "mama", null, "AAAA")) } }
    @After fun after() { nm.cancelAll(); Reminders.cancel(ctx, id); runBlocking { did().forEach { Repo.dao.update(it.copy(deleted = true)) }; Repo.dao.upsertChat(Chat("a_b", "peer", "Оксана", "oksana", null, "AAAA")) } }

    @Test fun roles() {
        assertEquals("", Care.role(item(now, ""))); assertEquals(Care.DO, Care.role(item(now, "me"))); assertEquals(Care.WATCH, Care.role(item(now, "peer")))
        val g = "gcare"; assertEquals("автор групового запису наглядає", Care.WATCH, Care.role(item(now, "p1", space = g))); assertEquals("решті в групі не дзвонить", Care.OFF, Care.role(item(now, "p1", author = "p2", space = g)))
        val due = now + 3_600_000; Reminders.schedule(ctx, item(due, "peer")); assertEquals("година — та, що в записі, а не пів години по тому", due, Reminders.saved(ctx, id)!!.optLong("at"))
        // година минула 10 хв тому: той, хто наглядає, ще чекає — оновлення списку цього не збиває
        val past = now - 10 * 60_000; Reminders.schedule(ctx, item(past, "peer")); assertEquals(past, Reminders.saved(ctx, id)!!.optLong("at")); Reminders.schedule(ctx, item(past, "peer", rep = "")); assertEquals(past, Reminders.saved(ctx, id)!!.optLong("at"))
        Reminders.schedule(ctx, item(past, "me")); assertTrue("а тому, хто робить, — уже завтрашнє", Reminders.saved(ctx, id)!!.optLong("at") > now + 20 * 3_600_000L); Reminders.schedule(ctx, item(now, "p1", author = "p2", space = g)); assertNull(Reminders.saved(ctx, id))
    }

    /** Дзвонить, нагадує ще й перестає, щойно натиснули «Зроблено»; у чат іде тихе підтвердження. */
    @Test fun doer() {
        Reminders.schedule(ctx, item(now + 60_000, "me")); ring(id); until("дзвінок") { note(null) != null }
        assertEquals(listOf(t("Зроблено"), t("+10 хв"), t("+1 год")), note(null)!!.actions.map { it.title.toString() }); until("нагадає ще") { Reminders.saved(ctx, "$id~s")?.optInt("n") == 1 }
        val at = Reminders.saved(ctx, "$id~s")!!.optLong("at") - now; assertTrue("за 10 хв, а не $at", at in 9 * 60_000L..10 * 60_000L)
        ring("$id~s"); until("вдруге") { Reminders.saved(ctx, "$id~s")?.optInt("n") == 2 }; ring("$id~s"); until("втретє") { Reminders.saved(ctx, "$id~s")?.optInt("n") == 3 }; ring("$id~s"); until("востаннє") { Reminders.saved(ctx, "$id~s") == null }
        ring(id); until("наступного дня") { Reminders.saved(ctx, "$id~s")?.optInt("n") == 1 && note(null) != null }; note(null)!!.actions[0].actionIntent.send()
        until("підтвердження в чаті") { did().size == 1 }; did()[0].let { assertTrue(it.text!!, it.fromMe && it.silent && "Ліки від тиску" in it.text!!) }; until("більше не нагадує") { Reminders.saved(ctx, "$id~s") == null }; assertNull(note(null))
        assertTrue("завтра — знову", Reminders.saved(ctx, id)!!.optLong("at") > now)
    }

    /** Телефон був вимкнений понад добу: година в записі — вже найближча, інакше давнє «зроблено» зійшло б за сьогоднішнє (25.12.2026). */
    @Test fun rebootMovesDue() {
        Reminders.schedule(ctx, item(now + 3_600_000, "peer")); val sp = ctx.getSharedPreferences("reminders", 0); val j = Reminders.saved(ctx, id)!!; val old = now - 50 * 3_600_000L
        sp.edit().putString(id, j.put("at", old).put("from", old).toString()).commit(); Reminders.restore(ctx); until("нова година") { (Reminders.saved(ctx, id)?.optLong("at") ?: 0L) > now - 30 * 60_000L }
    }

    /** Прийняли ліки за годину до дзвінка й відмітили в застосунку — не дзвонить; а вчорашнє «зроблено» сьогоднішнього дзвінка не скасовує. */
    @Test fun earlyDoneMeansSilence() {
        Reminders.schedule(ctx, item(now + 60_000, "me")); runBlocking { Care.confirm(ctx, "a_b", id, "Ліки від тиску") }; ring(id); Thread.sleep(1_500); assertNull(note(null)); assertNull(Reminders.saved(ctx, "$id~s"))
        runBlocking { did().forEach { Repo.dao.update(it.copy(ts = now - 20 * 3_600_000L)) } }; Reminders.cancel(ctx, id); Reminders.schedule(ctx, item(now + 60_000, "me")); ring(id); until("дзвінок") { note(null) != null }
    }

    /** Наглядач: підтвердили — тиша; ні — хто саме, о котрій і кнопка дзвінка; прийшло пізніше — сповіщення зникає. */
    @Test fun watcher() {
        val due = now - 31 * 60_000; Reminders.schedule(ctx, item(now - 5 * 60_000, "peer")); val j = JSONObject(Reminders.saved(ctx, id)!!.toString()).put("at", due)
        assertTrue(runBlocking { Care.check(ctx, id, j, due) }); until("сповіщення") { nm.activeNotifications.any { it.tag == "care" } }   // Android показує його не тієї ж миті
        val n = nm.activeNotifications.first { it.tag == "care" }.notification
        assertTrue(n.extras.getCharSequence("android.text").toString(), "Мама" in n.extras.getCharSequence("android.text")!! && "Ліки від тиску" in n.extras.getCharSequence("android.text")!!); assertEquals(listOf(t("Подзвонити")), n.actions.map { it.title.toString() })
        Care.arrived(ctx, """{"did":"інше"}"""); Thread.sleep(200); assertTrue("чуже підтвердження не рахується", nm.activeNotifications.any { it.tag == "care" }); Care.arrived(ctx, Care.json(id)); until("прибрано") { nm.activeNotifications.none { it.tag == "care" } }
        assertFalse("підтвердження пам'ятаємо, навіть якщо саме повідомлення зітре автовидалення", runBlocking { Care.check(ctx, id, j, due) }); Reminders.cancel(ctx, id); Reminders.schedule(ctx, item(now - 5 * 60_000, "peer"))
        runBlocking { Repo.dao.insert(Msg("CD1", "a_b", false, "text", "✅", due - 3 * 3_600_000L, 1, preview = Care.json(id))) }; assertTrue("учорашнє чи надто раннє — не рахується", runBlocking { Care.check(ctx, id, j, due) })
        runBlocking { Repo.dao.insert(Msg("CD2", "a_b", false, "text", "✅", due + 60_000L, 1, preview = Care.json(id))) }; assertFalse(runBlocking { Care.check(ctx, id, j, due) })
        // справжній будильник: година минула, підтвердження є — тиша, а запис уже чекає наступного разу
        nm.cancelAll(); ring(id); until("на завтра") { (Reminders.saved(ctx, id)?.optLong("at") ?: 0L) > now }; Thread.sleep(500); assertTrue("дзвонити тому, хто наглядає, не треба", nm.activeNotifications.isEmpty())
    }
}
