package ua.dvoie.chat.journeys

import android.content.Intent
import android.os.Bundle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.app.RemoteInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.hasDesc
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.push.NotifActionReceiver
import ua.dvoie.chat.push.Notifier
import ua.dvoie.chat.ui.ChatJump
import ua.dvoie.chat.ui.Once
import java.io.File

/** Що показано й на що натиснули — те й буває (рев'ю Astra 30.12.2026): чернетка, одноразове, правка, цитата, відео, пошук. */
@RunWith(AndroidJUnit4::class)
class TouchTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun has(s: String, part: Boolean = false) = rule.onAllNodesWithText(s, substring = part).fetchSemanticsNodes().isNotEmpty()
    private fun SemanticsNodeInteraction.left(dp: Int) = performTouchInput { val a = Offset(width * .9f, height / 2f); down(a); for (i in 1..12) { moveTo(Offset(a.x - dp.dp.toPx() * i / 12, a.y)); advanceEventTime(16) }; up() }

    /** Довгий недописаний текст у чаті, а відповіли коротко зі шторки: недописане лишається. Надіслане з самого поля — стирає. */
    @Test fun replyFromShadeKeepsDraft() { J.launchFake().use {
        rule.waitText("Оксана"); val d = Repo.dao
        fun draft() = runBlocking { d.chat("a_b")!!.draft }
        fun got(s: String) = runBlocking { d.lastIn("a_b", 10).any { it.fromMe && it.text == s } }
        runBlocking { d.setDraft("a_b", "довгий недописаний лист") }
        val i = Intent(ctx, NotifActionReceiver::class.java).setAction(Notifier.ACTION_REPLY).putExtra("chatId", "a_b")
        RemoteInput.addResultsToIntent(arrayOf(RemoteInput.Builder(Notifier.KEY_REPLY).build()), i, Bundle().apply { putCharSequence(Notifier.KEY_REPLY, "Так зі шторки") }); ctx.sendBroadcast(i)
        rule.waitUntil("відповідь не лягла в чат", J.WAIT) { got("Так зі шторки") }; Thread.sleep(400); assertEquals("довгий недописаний лист", draft())
        runBlocking { Repo.sendText("a_b", "Набране в полі", null, fromField = true).join() }; assertEquals("надіслане з поля чернеткою більше не є", null, draft())
    } }

    /** Закрите одноразове змах не чіпає; відкрите короткий рух не закриває, а повний — закриває. Раніше вистачало 56 dp, та ще й під стрілкою «відповісти». */
    @Test fun onceClosesOnlyOnPurpose() { J.launchFake("oncetest" to "1").use {
        rule.openOksana(); val cover = t("Одноразове: {0}").replace("{0}", t("Текст").lowercase()) + ". " + t("Торкніться, щоб відкрити")
        rule.waitDesc(cover).left(110); rule.waitForIdle(); assertTrue("закрите зникло від змаху", rule.hasDesc(cover)); assertTrue(Once.open.isEmpty())
        rule.waitDesc(cover).performClick(); rule.waitText("Секрет лише для тебе").left(72); rule.waitForIdle(); Thread.sleep(300)
        assertTrue("неповний змах стер одноразове", has("Секрет лише", true) && Once.open.isNotEmpty())
        rule.waitText("Секрет лише для тебе").left(120); rule.waitText(t("Переглянуто · стерто")); assertTrue(Once.open.isEmpty())
    } }

    /** Правимо й стерли все: «Зберегти» каже, чому ні, а правка триває. Раніше палець відчував «готово», а не ставалось нічого. */
    @Test fun emptyEditIsRefused() {
        runBlocking { Repo.dao.insert(Msg("TT1", "a_b", true, "text", "Правлю це", System.currentTimeMillis(), 3, seen = true)) }
        try { J.launchFake("start" to "chat/a_b").use {
            rule.waitDesc(t("Розгорнути"))   // спершу чат: у списку чатів той самий текст, і дотик, швидший за перехід, діставався йому (31.12.2026)
            rule.waitText("Правлю це").performClick(); rule.waitText(t("Редагувати")).performClick(); rule.waitDesc(t("Зберегти"))
            rule.onNode(hasSetTextAction()).performTextClearance(); rule.waitDesc(t("Зберегти")).performClick()
            rule.waitText(t("Порожнє не зберегти. Напишіть щось або видаліть повідомлення")); assertTrue(rule.hasDesc(t("Зберегти"))); assertEquals("Правлю це", runBlocking { Repo.dao.msg("TT1")!!.text })
        } } finally { runBlocking { Repo.dao.update(Repo.dao.msg("TT1")!!.copy(deleted = true, ts = 1)) } }
    }

    /** Пошук у чаті починається з двох літер: на одній «0» означало б «нічого немає». */
    @Test fun oneLetterIsNotZeroFound() { J.launchFake().use {
        rule.openOksana(); rule.waitDesc(t("Розгорнути")).performClick(); rule.waitText(t("Пошук")).performClick()
        rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction() and isFocused()).performTextInput("х"); rule.waitForIdle(); Thread.sleep(500); rule.mainClock.advanceTimeBy(500); assertFalse("одна літера — ще не «нічого»", has("0"))
        rule.onNode(hasSetTextAction() and isFocused()).performTextInput("ліба"); rule.waitText("1/1")
    } }

    /** Відео, яке не відкрилось, лишається непереглянутим, і людина бачить, що сталося. */
    @Test fun brokenVideoIsNotSeen() {
        val f = File(ctx.filesDir, "media/TV1.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(9_000) { 7 }) }
        runBlocking { Repo.dao.insert(Msg("TV1", "a_b", false, "video", null, System.currentTimeMillis(), 1, seen = true, localPath = f.path, mime = "video/mp4", width = 640, height = 360, durationMs = 4_000)) }
        try { J.launchFake("start" to "view/TV1").use {
            rule.waitText(t("Не вдалося відтворити")); rule.waitText(t("Спробувати ще")); Thread.sleep(300); assertFalse("зіпсоване відео стало переглянутим", runBlocking { Repo.dao.msg("TV1")!!.played })
        } } finally { runBlocking { Repo.dao.update(Repo.dao.msg("TV1")!!.copy(deleted = true, ts = 1)) }; f.delete() }
    }

    /** Відповідаємо на давнє, а екран перестворили (поворот): цитата й чернетка на місці. Раніше «Повідомлення видалено», бо його немає серед останніх 400. */
    @Test fun oldQuoteSurvivesRotation() {
        // щоразу новий чат: «очистити» лишає надгробки, і той самий id удруге не вставиться
        val d = Repo.dao; val now = System.currentTimeMillis(); val id = "TQ$now"; val old = "$id-5"
        runBlocking { d.upsertChat(Chat(id, "uq", "Давній", "old", null, "AAAA")); repeat(900) { d.insert(Msg("$id-$it", id, false, "text", "№$it", now - 9_000_000 + it, 1, seen = true)) } }
        try { J.launchFake().use { sc ->   // зі списку: «start» після повороту відкрив би чат удруге, вже без цитати
            rule.waitText("Давній").performClick(); rule.waitText("№899"); sc.onActivity { ChatJump.to(id, old, reply = true) }; val bar = t("Відповідь: {0}").replace("{0}", "Давній"); rule.waitText(bar)   // одразу, поки завантажено лише останні 400
            // повернулись униз: після повороту чат відкривається з останніх 400, а давнього, на яке відповідаємо, серед них немає
            rule.waitDesc(t("Вниз")).performClick(); rule.waitText("№899"); Thread.sleep(700); rule.waitForIdle()
            repeat(3) { n -> sc.recreate(); rule.waitText(bar); Thread.sleep(900); rule.waitForIdle(); assertTrue("цитата зникла після повороту ${n + 1}", has(bar)) }
        } } finally { ChatJump.done(); runBlocking { d.clearChat(id); d.deleteChat(id) } }
    }

    /**
     * Набране в пошуку не зникає, коли система перестворює екран: поворот, інша тема чи розмір шрифту (знайшов стенд, 31.12.2026: у коді був звичайний `remember`).
     */
    @Test fun typedSurvivesRotation() {
        val lost = ArrayList<String>(); val input = hasSetTextAction()
        fun keeps(where: String, start: String? = null, open: () -> Unit) = (if (start == null) J.launchFake() else J.launchFake("start" to start)).use { sc ->
            if (start == null) rule.waitText("Оксана"); open(); rule.waitUntil("$where: немає поля", J.WAIT) { rule.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }; rule.waitForIdle()
            val focused = rule.onAllNodes(input and isFocused()); (if (focused.fetchSemanticsNodes().isNotEmpty()) focused[0] else rule.onAllNodes(input)[0]).performTextInput("Окс"); rule.waitForIdle()
            fun left() = rule.onAllNodes(input).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text }
            assertTrue("$where: не набралось: ${left()}", "Окс" in left()); sc.recreate(); val till = System.currentTimeMillis() + 5_000   // екран після повороту складається не вмить
            while ("Окс" !in left() && System.currentTimeMillis() < till) { Thread.sleep(100); rule.waitForIdle() }
            if ("Окс" !in left()) lost += "$where: лишилось ${left()}"
        }
        keeps("пошук людини") { rule.waitDesc(t("Новий чат")).performClick() }
        keeps("«Нова група»") { rule.waitDesc(t("Новий чат")).performClick(); rule.waitText(t("Нова група")).performClick(); rule.waitText(t("Далі")) }
        keeps("список чатів") { rule.waitDesc(t("Пошук")).performClick() }
        keeps("пошук у чаті") { rule.openOksana(); rule.waitDesc(t("Розгорнути")).performClick(); rule.waitText(t("Пошук")).performClick() }
        keeps("пошук у нотатках", "notes") { rule.waitDesc(t("Назад")); rule.waitDesc(t("Пошук")).performClick(); rule.waitDesc(t("Закрити пошук")) }
        keeps("нове бажання", "wishes/a_b") { rule.waitDesc(t("Додати бажання")).performClick(); rule.waitText(t("Нове бажання")) }
        // вибрані люди в «Додати учасників»: кнопка пам'ятає, скільки їх
        J.launchFake("grouptest" to true, "start" to "group/g" + "0".repeat(32)).use { sc ->
            rule.waitText(t("Учасники")); rule.onAllNodesWithText(t("Додати"))[0].performClick(); rule.waitText("Андрій").performClick()
            val one = ua.dvoie.chat.L("Додати ({0})", 1); rule.waitText(one); sc.recreate(); val till = System.currentTimeMillis() + 5_000
            while (rule.onAllNodesWithText(one).fetchSemanticsNodes().isEmpty() && System.currentTimeMillis() < till) { Thread.sleep(100); rule.waitForIdle() }
            if (rule.onAllNodesWithText(one).fetchSemanticsNodes().isEmpty()) lost += "«Додати учасників»: вибрана людина зникла"
        }
        assertEquals("набране зникло після повороту", emptyList<String>(), lost)
    }
}
