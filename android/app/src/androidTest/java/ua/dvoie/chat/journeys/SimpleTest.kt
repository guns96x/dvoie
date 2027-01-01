package ua.dvoie.chat.journeys

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.Prefs
import ua.dvoie.chat.ui.Simple

/** «Простий вигляд»: великі картки людей, порада в чаті, повернутись — одним дотиком (25.12.2026). */
@RunWith(AndroidJUnit4::class)
class SimpleTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private fun simple(on: Boolean) = ins.runOnMainSync { Prefs.setSimple(on) }
    @Before fun before() { simple(false); ins.runOnMainSync { Prefs.setChatScale(1f) } }
    @After fun after() { simple(false); ins.runOnMainSync { Prefs.setChatScale(1f) }; runBlocking { Repo.dao.msg("SV")?.let { Repo.dao.update(it.copy(deleted = true)) } } }

    @Test fun homeAndChat() {
        simple(true); assertEquals("текст у чаті більший", Simple.TEXT_SCALE, Prefs.chatScale.floatValue, .001f)
        J.launchFake().use {
            rule.waitText(t("Мої люди")); rule.waitDesc(L("Подзвонити: {0}", "Оксана")).assertHeightIsAtLeast(56.dp); rule.waitDesc(L("Відеодзвінок: {0}", "Оксана")); J.shot("simple_home")
            assertTrue("нижньої панелі немає", rule.onAllNodesWithText(t("Нотатки")).fetchSemanticsNodes().isEmpty())
            rule.openOksana(); rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.waitDesc(t("Відеодзвінок")); assertTrue("шторки немає", rule.onAllNodesWithContentDescription(t("Розгорнути")).fetchSemanticsNodes().isEmpty()); J.shot("simple_chat")
        }
        simple(false); assertEquals("розмір вернувся", 1f, Prefs.chatScale.floatValue, .001f)
        // розмір, який людина вибрала сама вже в простому вигляді, лишається
        simple(true); ins.runOnMainSync { Prefs.setChatScale(1.5f) }; simple(false); assertEquals(1.5f, Prefs.chatScale.floatValue, .001f)
    }

    @Test fun settingsAndBack() {
        J.launchFake("start" to "settings").use {
            rule.waitText(t("Простий вигляд")).performScrollTo().performClick(); J.shot("simple_sheet"); rule.waitText(t("Увімкнути на цьому телефоні")).performClick(); rule.waitUntil(J.WAIT) { Prefs.simple.value }
            rule.waitText(t("Простий вигляд")).performScrollTo().performClick(); rule.waitText(t("Повернути звичайний вигляд")).performClick(); rule.waitUntil(J.WAIT) { !Prefs.simple.value }
        }
    }

    /** Дозвіл працювати у фоні питаємо й у простому вигляді: саме там людина сама не здогадається, чому не чує дзвінків. */
    @Test fun batteryIsAskedHereToo() {
        simple(true)
        J.launchFake("askbattery" to true).use { rule.waitText(t("Мої люди")); rule.waitText(t("Миттєві сповіщення")); rule.waitText(t("Пізніше")).performClick(); rule.waitUntil(J.WAIT) { rule.onAllNodesWithText(t("Миттєві сповіщення")).fetchSemanticsNodes().isEmpty() } }
    }

    /** «Що нового»: картка — один раз, рядок веде до самої речі; далі — у налаштуваннях. */
    @Test fun newsOnceAndLeads() {
        val ctx = ins.targetContext; ins.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = true }
        J.launchFake().use {
            rule.waitText(t("Dvoie оновився")).performClick(); rule.waitText(t("Що нового")); J.shot("news"); assertFalse("удруге не показуємо", ua.dvoie.chat.ui.News.fresh.value)
            rule.waitText(t("Торкніться плитки — тема розкриється. Утримайте — заграє.")).performClick(); rule.waitText(t("Теми й кольори"))
        }
        ins.runOnMainSync { ua.dvoie.chat.ui.News.init(ctx) }; assertFalse(ua.dvoie.chat.ui.News.fresh.value)
        J.launchFake("start" to "settings/app").use { rule.waitText(t("Що нового")).performScrollTo().performClick(); rule.waitText(t("«Мамо, ліки о 9:00»"))
            rule.waitText(t("Великі картки людей і кнопки дзвінка — для мами чи дідуся. Можна порадити просто в чаті.")).performScrollTo().performClick(); rule.waitText(t("Увімкнути на цьому телефоні")) }
    }

    /** Картка з'явилась, коли список уже відкрито: її видно, а не десь над списком (30.12.2026 картки стали його першим рядком і гортаються разом із ним). */
    @Test fun lateCardIsSeen() {
        ins.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = false }
        try { J.launchFake("long" to true).use {
            rule.waitText("Мама"); rule.waitForIdle(); ins.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = true }
            rule.waitText(t("Dvoie оновився")); rule.waitForIdle(); rule.waitText(t("Dvoie оновився")).assertIsDisplayed(); rule.waitText("Мама").assertIsDisplayed()
        } } finally { ins.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = false } }
    }

    /** Порада в чаті нічого не вмикає сама — лише після дотику й згоди. */
    @Test fun adviceNeedsConsent() {
        runBlocking { Msg("SV", "a_b", false, "text", Simple.text(), System.currentTimeMillis(), 1, preview = Simple.json).let { if (Repo.dao.insert(it) == -1L) Repo.dao.update(it) } }
        J.launchFake("start" to "chat/a_b").use {
            rule.waitText(t("Спробуйте простий вигляд: великі картки людей, великі кнопки й більший текст.")); rule.waitText(t("Увімкнути")); assertFalse(Prefs.simple.value); J.shot("simple_card")
            rule.onAllNodesWithText(t("Увімкнути")).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); rule.waitText(t("Увімкнути простий вигляд?")); assertFalse("одного дотику мало", Prefs.simple.value)
            rule.onAllNodesWithText(t("Увімкнути")).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick(); rule.waitUntil(J.WAIT) { Prefs.simple.value }
        }
    }
}
