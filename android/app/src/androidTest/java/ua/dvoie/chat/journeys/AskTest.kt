package ua.dvoie.chat.journeys

import android.app.NotificationManager
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.push.Notifier
import ua.dvoie.chat.ui.Ask

/** «Спитати»: питання, на яке відповідають одним дотиком — у чаті й просто зі сповіщення (24.12.2026). */
@RunWith(AndroidJUnit4::class)
class AskTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val g = "gasktest"; private val now get() = System.currentTimeMillis()
    private val people = """[{"u":"me","r":"owner","n":"Я"},{"u":"p1","r":"member","n":"Леся","un":"lesia"},{"u":"p2","r":"member","n":"Марко","un":"marko"}]"""
    private fun msg(id: String) = runBlocking { Repo.dao.msg(id) }
    private fun until(what: String, ms: Long = 8_000, ok: () -> Boolean) { val end = now + ms; while (!ok()) { assertTrue(what, now < end); Thread.sleep(30) } }
    private fun ask(id: String, chat: String, a: Ask, mine: Boolean, group: Boolean = false, own: String = "", ts: Long = now) = runBlocking {
        Msg(id, chat, mine, "text", a.text(group, own), ts, if (mine) 1 else 0, seen = mine, preview = a.json, sender = if (group && !mine) "p1" else null).let { m -> if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) } }
    private fun shown(tag: String?) = nm.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun drop(vararg ids: String) = runBlocking { ids.forEach { Repo.dao.msg(it)?.let { m -> Repo.dao.update(m.copy(deleted = true)) } } }

    @Before fun before() { nm.cancelAll(); runBlocking { Repo.dao.upsertChat(Chat("a_b", "peer", "Оксана", "oksana", null, "AAAA")); Repo.dao.upsertChat(Chat(g, "", "Родина", "", null, "", kind = 1, members = people, role = "owner")) } }
    @After fun after() { nm.cancelAll(); drop("Q1", "Q2", "Q3", "Q4", "Q5"); runBlocking { Repo.dao.allIn("a_b").filter { it.text?.contains("🆘") == true }.forEach { drop(it.id) }; Repo.dao.deleteChat(g) } }

    @Test fun wordsAndMarks() {
        for (a in Ask.entries) { assertEquals(a, Ask.parse(a.json)); assertEquals("рядків", 2, a.text(false, "Купити хліба?").lines().size); a.emoji.forEach { assertTrue(it in a.text(true, "x") && a.says(it).isNotBlank() && a.brief(it).isNotBlank()) } }
        assertNull("невідоме — просто текст", Ask.parse("""{"ask":"later"}""")); assertNull(Ask.parse("""{"u":"https://a"}""")); assertNull(Ask.parse(null))
        ask("Q1", "a_b", Ask.YES, false, own = "Купити хліба?\nІ молока?"); assertEquals("Купити хліба?\nІ молока?", Ask.question(msg("Q1")!!, Ask.YES, false))
        assertFalse("у сповіщенні — без підказки для старих версій", "👍" in Notifier.preview(msg("Q1")!!))
    }

    /** Чат вимкнено зовсім: у шторці порожньо, а «потрібна допомога» доходить; «лише без звуку» — видно; увімкнули — знову показує. */
    @Test fun chatOff() {
        fun mute(until: Long, off: Boolean = false) = ins.runOnMainSync { ua.dvoie.chat.ui.Prefs.setMute("a_b", until, off) }
        fun show(id: String) = runBlocking { Notifier.showChat(ctx, "a_b"); Notifier.answered(ctx, id, null, "👍") }
        try {
            ask("Q1", "a_b", Ask.TALK, false); ask("Q2", "a_b", Ask.TALK, true); show("Q2"); until("до вимкнення видно") { shown(null) != null && shown("ask") != null }
            mute(Long.MAX_VALUE, true); until("показане прибрано") { shown(null) == null && shown("ask") == null }
            show("Q2"); Thread.sleep(600); assertTrue("вимкнено — нічого", nm.activeNotifications.none { it.id == "a_b".hashCode() })
            runBlocking { Msg("Q3", "a_b", false, "text", Ask.SOS + " допоможіть", now + 5, 0, urgent = true).let { m -> if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) } }
            show("Q2"); until("допомога доходить") { shown(null) != null }; nm.cancelAll(); drop("Q3")
            mute(Long.MAX_VALUE); show("Q2"); until("без звуку — видно") { shown(null)?.groupAlertBehavior == android.app.Notification.GROUP_ALERT_SUMMARY }; nm.cancelAll()
            mute(now + 1_500, true); Thread.sleep(1_700); show("Q2"); until("час минув — видно") { shown(null) != null }
        } finally { mute(0) }
    }

    /** Вікно «Вимкнути сповіщення» з меню чату: «зовсім» обрано одразу, «без звуку» — за вибором. */
    @Test fun muteDialog() {
        J.launchFake().use { sc ->
            val open = androidx.compose.runtime.mutableStateOf(true)
            sc.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { if (open.value) ua.dvoie.chat.ui.MuteDialog("a_b") { open.value = false } } } }) }
            try {
                rule.waitText(t("Назавжди")).performClick(); rule.waitForIdle(); assertTrue(ua.dvoie.chat.ui.Prefs.isOff("a_b"))
                ins.runOnMainSync { open.value = true }; rule.waitText(t("Лише без звуку")).performClick(); rule.waitText(t("Назавжди")).performClick(); rule.waitForIdle()
                assertTrue(ua.dvoie.chat.ui.Prefs.isMuted("a_b") && !ua.dvoie.chat.ui.Prefs.isOff("a_b"))
            } finally { ins.runOnMainSync { ua.dvoie.chat.ui.Prefs.setMute("a_b", 0) } }
        }
    }

    /** Мережа без інтернету — «бета» біля вимикача (вимкненого й увімкненого), у вікні ввімкнення (сповіщення тут не перевіряється). */
    @Test fun meshBeta() {
        val on = ua.dvoie.chat.data.mesh.Mesh.on; val was = on.value; J.lang("uk")
        J.launchFake().use { sc ->
            try {
                ins.runOnMainSync { on.value = false }
                sc.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { androidx.compose.foundation.layout.Column { ua.dvoie.chat.ui.MeshSettingsGroup() } } } }) }
                rule.waitText(t("бета")); J.shot("mesh-off")
                rule.waitText(t("Мережа Dvoie")).performClick()
                rule.waitText(t("Це бета-версія: ми ще випробовуємо цю функцію. Повідомлення може затриматися або не дійти, тому не покладайтеся лише на неї.")); J.shot("mesh-ask")
                rule.waitText(t("Не зараз")).performClick(); rule.waitForIdle(); assertTrue("без згоди не ввімкнулась", !on.value)
                ins.runOnMainSync { on.value = true }; rule.waitForIdle(); rule.waitText(t("бета")); J.shot("mesh-on")
            } finally { ins.runOnMainSync { on.value = was }; J.lang("") }
        }
    }

    /** Кнопки просто в сповіщенні; натиснули — відповідь пішла, сповіщення зникло, питання прочитане. */
    @Test fun answerFromNotification() {
        ask("Q1", "a_b", Ask.TALK, false); runBlocking { Notifier.showChat(ctx, "a_b") }; until("сповіщення") { shown(null) != null }
        val n = shown(null)!!; assertEquals(listOf("👍 " + t("Так"), "⏰ " + t("Згодом"), "🙏 " + t("Ні")), n.actions.map { it.title.toString() })
        n.actions[0].actionIntent.send(); until("відповідь") { msg("Q1")!!.reactionMine == "👍" }; until("сповіщення прибрано") { shown(null) == null }
        drop("Q1")
        // відповіли — кнопок більше немає; «Усе гаразд?» має дві відповіді й «Відповісти»
        ask("Q2", "a_b", Ask.OK, false); runBlocking { Notifier.showChat(ctx, "a_b") }; until("друге") { shown(null) != null }
        assertEquals(listOf("✅ " + t("Гаразд"), "🆘 " + t("Допомога"), t("Відповісти")), shown(null)!!.actions.map { it.title.toString() }); assertTrue("«допомога» відкриває застосунок", shown(null)!!.actions[1].actionIntent.isActivity)
    }

    /** Після питання вже щось написали («Гукнути» так і робить) — кнопки відповіді лишаються й стосуються саме питання. */
    @Test fun answerAfterMoreMessages() {
        ask("Q1", "a_b", Ask.TALK, false, ts = now - 1000); runBlocking { Msg("Q5", "a_b", false, "text", "ну що?", now, 0, seen = false).let { m -> if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) }; Notifier.showChat(ctx, "a_b") }
        until("сповіщення") { shown(null)?.actions?.size == 3 }; shown(null)!!.actions[1].actionIntent.send(); until("відповідь на питання") { msg("Q1")!!.reactionMine == "⏰" }; assertNull(msg("Q5")!!.reactionMine); drop("Q5")
    }

    /** Відповіли словами — теж відповіли: у «ще не відповіли» їх немає; подвійний дотик не стирає відповіді. */
    @Test fun wordsCountToo() = runBlocking {
        ask("Q4", g, Ask.OK, true, group = true); val people = ua.dvoie.chat.data.Groups.members(Repo.dao.chat(g)); assertEquals(setOf("p1", "p2"), Ask.silent(msg("Q4")!!, Ask.OK, people).map { it.uid }.toSet())
        Msg("Q5", g, false, "text", "та все ок", now, 1, replyTo = "Q4", sender = "p1").let { m -> if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) }
        val wrote = Repo.dao.repliers(g, "Q4").first()
        assertEquals(listOf("p1"), wrote); assertEquals(listOf("p2"), Ask.silent(msg("Q4")!!, Ask.OK, people, wrote).map { it.uid }); drop("Q5")
    }

    /** На моє питання відповіли: видно хто й що; «так» на «зручно говорити?» — з кнопкою дзвінка. На чуже — мовчимо. */
    @Test fun askerSeesAnswer() = runBlocking {
        ask("Q3", "a_b", Ask.TALK, true); Notifier.answered(ctx, "Q3", null, "👍"); until("сповіщення") { shown("ask") != null }
        shown("ask")!!.let { n -> assertEquals("Оксана", n.extras.getString("android.title")); assertTrue(t("Так, чекаю дзвінка") in n.extras.getCharSequence("android.text")!!); assertEquals(listOf(t("Подзвонити")), n.actions.map { it.title.toString() }) }
        Notifier.showChat(ctx, "a_b"); Thread.sleep(300); assertTrue("нових повідомлень немає, а відповідь лишається", shown("ask") != null); Notifier.cancel(ctx, "a_b"); until("чат відкрили") { shown("ask") == null }
        ask("Q4", g, Ask.OK, true, group = true); Repo.dao.setRx("Q4", ua.dvoie.chat.data.Groups.withReaction(null, "p2", "✅", named = true)); Notifier.answered(ctx, "Q4", "p2", "✅"); until("у групі") { shown("ask") != null }
        shown("ask")!!.extras.getCharSequence("android.text")!!.toString().let { assertTrue(it, "Марко" in it && ua.dvoie.chat.L("ще не відповіли: {0}", 1) in it) }; nm.cancelAll()
        // 🆘 — окремим сповіщенням: чуже «усе гаразд» його не закриває; відкрили чат — зникають обидва
        ask("Q4", g, Ask.OK, true, group = true); Notifier.answered(ctx, "Q4", "p1", "🆘"); Notifier.answered(ctx, "Q4", "p2", "✅"); until("обидва") { shown("sos:p1") != null && shown("ask") != null }
        assertTrue("Леся" in shown("sos:p1")!!.extras.getCharSequence("android.text")!!); Notifier.cancel(ctx, g); until("чат відкрили") { shown("sos:p1") == null && shown("ask") == null }
        ask("Q1", g, Ask.OK, false, group = true); Notifier.answered(ctx, "Q1", "p2", "✅"); Notifier.answered(ctx, "Q4", "p2", "🎉"); Thread.sleep(400); assertNull("не моє питання чи не відповідь", shown("ask"))
    }

    /** У чаті: відповідь кнопкою; «потрібна допомога» — лише після підтвердження, терміновим повідомленням. */
    @Test fun answerInChat() {
        ask("Q2", "a_b", Ask.OK, false)
        J.launchFake("start" to "chat/a_b").use {
            rule.waitText(t("Потрібна допомога")).performClick(); rule.waitText(t("Покликати на допомогу?")); assertNull("ще нічого не пішло", msg("Q2")!!.reactionMine)
            rule.waitText(t("Лише покликати")).performClick(); until("термінове") { runBlocking { Repo.dao.allIn("a_b") }.any { it.fromMe && it.urgent && it.replyTo == "Q2" } }; until("реакція") { msg("Q2")!!.reactionMine == "🆘" }
            J.shot("ask_pair"); rule.onAllNodesWithText(t("Усе гаразд"))[0].performScrollTo().performClick(); until("передумали") { msg("Q2")!!.reactionMine == "✅" }
        }
    }

    /** Група: хто що відповів, хто мовчить — і їх можна гукнути. */
    @Test fun groupSeesSilent() {
        ask("Q4", g, Ask.OK, true, group = true); runBlocking { Repo.dao.setRx("Q4", ua.dvoie.chat.data.Groups.withReaction(null, "p1", "✅", named = true)) }
        assertEquals(listOf("p2"), Ask.silent(msg("Q4")!!, Ask.OK, ua.dvoie.chat.data.Groups.members(runBlocking { Repo.dao.chat(g) })).map { it.uid })
        J.launchFake("start" to "chat/$g").use {
            rule.waitText("✅ Леся"); rule.waitText("Марко"); J.shot("ask_group"); rule.waitText(t("Гукнути тих, хто мовчить")).performClick()
            until("гукнули") { runBlocking { Repo.dao.allIn(g) }.any { it.fromMe && "@marko" in it.text.orEmpty() && it.replyTo == "Q4" } }
        }
        runBlocking { Repo.dao.allIn(g).forEach { drop(it.id) } }
    }
}
