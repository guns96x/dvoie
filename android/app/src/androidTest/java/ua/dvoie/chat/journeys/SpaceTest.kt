package ua.dvoie.chat.journeys

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Space
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitText
import java.io.File

/** «Місце на телефоні»: прибирається лише те, що можна, повідомлення лишається, а з копії файл повертається (24.12.2026). */
@RunWith(AndroidJUnit4::class)
class SpaceTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext; private val now = System.currentTimeMillis(); private val old = now - 100 * 86_400_000L
    private val dir = File(ctx.filesDir, "spacetest"); private fun f(n: String) = File(dir, n)
    private fun put(id: String, type: String, ts: Long, kb: Int, chat: String = "sp_1", edit: (Msg) -> Msg = { it }) = runBlocking { f(id).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(kb * 1024)) }
        edit(Msg(id, chat, false, type, "підпис $id", ts, 1, localPath = f(id).path, remotePath = "media/sp_1/$id", mediaKey = "k", thumb = "AA", seen = true)).let { if (Repo.dao.insert(it) == -1L) Repo.dao.update(it) } }
    private fun msg(id: String) = runBlocking { Repo.dao.msg(id) }!!

    @Before fun before() { runBlocking { Repo.dao.upsertChat(Chat("sp_1", "sp", "Важкий Чат", "heavy", null, "AAAA")) }
        put("SV1", "video", old, 3000); put("SV2", "video", now, 2000); put("SP1", "image", old, 500); put("SA1", "voice", old, 300); put("SA2", "voice", old, 200) { it.copy(played = true) }
        put("SO1", "video", old, 400) { it.copy(once = true) }; put("SU1", "video", old, 600) { it.copy(fromMe = true, status = 0) }; put("SL1", "video", old, 700) { it.copy(fromMe = true, lite = true) }; put("SB1", "image", now, 900, chat = "a_b") }   // другий чат: за одним людині вибирати нема з чого
    @After fun after() { runBlocking { listOf("SV1", "SV2", "SP1", "SA1", "SA2", "SO1", "SU1", "SL1", "SB1").forEach { Repo.dao.msg(it)?.let { m -> Repo.dao.update(m.copy(deleted = true, localPath = null)) } }; Repo.dao.deleteChat("sp_1") }; dir.deleteRecursively() }

    @Test fun onlyWhatIsSafe() = runBlocking {
        val l = Space.look(ctx).files.filter { it.chatId == "sp_1" }; assertEquals(8, l.size); assertEquals("не чіпаємо: одноразове, ще не надіслане, винне чітким, не прослухане", setOf("SO1", "SU1", "SL1", "SA1"), l.filter { !it.free }.map { it.id }.toSet())
        fun p(chat: String?, k: Set<Space.Kind>, days: Int) = Space.pick(l, chat, k, if (days == 0) Long.MAX_VALUE else now - days * 86_400_000L).map { it.id }.toSet()
        assertEquals(setOf("SV1"), p("sp_1", setOf(Space.Kind.VIDEO), 90)); assertEquals(setOf("SV1", "SV2"), p(null, setOf(Space.Kind.VIDEO), 0)); assertEquals(emptySet<String>(), p("інший", Space.Kind.entries.toSet(), 0)); assertEquals(setOf("SV1", "SP1", "SA2"), p(null, Space.Kind.entries.toSet(), 30))
        val pick = l.filter { it.id == "SV1" }; assertEquals(3000L * 1024, Space.free(pick)); assertFalse(f("SV1").exists()); assertTrue(f("SV2").exists())
        msg("SV1").let { m -> assertNull(m.localPath); assertEquals(Space.GONE, m.dl); assertEquals("підпис SV1", m.text); assertNotNull(m.thumb) }
        assertTrue("само не качається назад", Repo.dao.wanted().none { it.id == "SV1" }); assertFalse(ua.dvoie.chat.media.PlaySoon.can(msg("SV1"))); assertEquals("удруге — нічого", 0L, Space.free(pick))
        // відновлення з копії ставить файл на місце тим самим записом, що й завантаження
        f("SV1").writeBytes(ByteArray(10)); assertEquals(1, Repo.dao.setLocal("SV1", f("SV1").path)); assertEquals(0, msg("SV1").dl)
    }

    /** Само прибираються лише старі відео й лише коли людина це ввімкнула. */
    @Test fun autoOnlyWhenAsked() = runBlocking {
        val was = ua.dvoie.chat.ui.Prefs.autoClean.intValue; fun days(n: Int) = InstrumentationRegistry.getInstrumentation().runOnMainSync { ua.dvoie.chat.ui.Prefs.setAutoClean(n) }
        try { days(0); Space.auto(ctx); assertTrue(f("SV1").exists()); days(365); Space.auto(ctx); assertTrue("ще не рік", f("SV1").exists())
            days(90); Space.auto(ctx); assertFalse(f("SV1").exists()); assertTrue("фото, свіже й те, що чіпати не можна, — на місці", listOf("SV2", "SP1", "SA1", "SA2", "SO1", "SU1", "SL1").all { f(it).exists() }) } finally { days(was) }
    }

    @Test fun screen() {
        J.launchFake("start" to "space").use {
            rule.waitText(t("Що прибрати")); rule.waitText("Важкий Чат").performClick(); rule.waitText("Важкий Чат"); J.shot("space")
            rule.waitText(t("Звільнити {0}").substringBefore("{")).performClick(); rule.waitText(t("Стерти")).performClick(); rule.waitUntil(J.WAIT) { !f("SV1").exists() }
            assertTrue("свіже лишилось", f("SV2").exists()); rule.waitText(t("Тут нічого прибирати")); assertEquals(Space.GONE, msg("SV1").dl)
        }
        J.launchFake("start" to "chat/sp_1").use { rule.waitText(t("Прибрано з телефона")); rule.waitText("підпис SV1"); J.shot("space_chat") }
    }
}
