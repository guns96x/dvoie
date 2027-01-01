package ua.dvoie.chat.journeys

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.journeys.J.whileMoving
import ua.dvoie.chat.media.RoundPlayer
import java.io.File

/** Відповідь завжди каже, на що вона (25.12.2026, власник: «перейти на відео і відповісти на нього… не видно, що я на нього відповідаю»). */
@RunWith(AndroidJUnit4::class)
class ReplyTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val now = System.currentTimeMillis()
    private val ids = listOf("RP0", "RP1", "RP2", "RP3", "RP4", "RPV")
    private fun put(vararg m: Msg) = runBlocking { m.forEach { if (Repo.dao.insert(it) == -1L) Repo.dao.update(it) } }
    private val clip by lazy { File(ctx.filesDir, "rp_round.mp4").also { f -> ctx.assets.open("round.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } }.path }
    private fun count(s: String) = rule.onAllNodesWithText(s, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    @Before fun before() { runBlocking { Repo.dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { Repo.dao.markPlayed(it.id) } } }
    @After fun after() { ins.runOnMainSync { RoundPlayer.stop() }; runBlocking { ids.forEach { id -> Repo.dao.msg(id)?.let { Repo.dao.update(it.copy(deleted = true, ts = 1, localPath = null)) } } } }

    /** Кружечок і стікер у відповідь показують цитату, як і звичайна бульбашка; дотик по цитаті веде до повідомлення, а не вмикає кружечок. */
    @Test fun roundAndStickerSayWhatTheyAnswer() {
        val pic = File(ctx.filesDir, "rp_st.png").also { f -> val b = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(0xFF4A9BE8.toInt()); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }.path
        put(Msg("RP0", "a_b", false, "text", "Коли ти приїдеш?", now - 9_000, 1, seen = true),
            Msg("RP1", "a_b", true, "round", null, now - 8_000, 3, replyTo = "RP0", localPath = clip, mime = "video/mp4", width = 480, height = 480, durationMs = 6000, seen = true),
            Msg("RP2", "a_b", true, "sticker", null, now - 7_000, 3, replyTo = "RP0", localPath = pic, width = 200, height = 200, seen = true))
        J.launchFake("start" to "chat/a_b").use {
            rule.waitText("Коли ти приїдеш?"); rule.waitUntil("цитата в кружечку й у стікері: ${count("Коли ти приїдеш?")} замість 3", J.WAIT) { count("Коли ти приїдеш?") == 3 }; J.shot("reply_round")
            rule.onAllNodesWithText("Коли ти приїдеш?", useUnmergedTree = true)[1].performClick(); rule.waitForIdle(); assertEquals("замість переходу ввімкнувся кружечок", null, RoundPlayer.state.value.id)
        }
    }

    /** «Непрослухані» → «Відповісти»: у чаті над полем одразу видно, на що відповідаєш, — і для кружечка, і для відео. */
    @Test fun fromUnheard() {
        put(Msg("RP3", "a_b", false, "round", null, now - 5_000, 1, localPath = clip, mime = "video/mp4", width = 480, height = 480, durationMs = 6000, seen = true, played = false))
        J.launchFake("start" to "unheard/a_b").use {
            rule.waitDesc(t("Дивитися")); rule.whileMoving { rule.waitDesc(t("Дивитися")).performClick(); rule.waitDesc(t("Відповісти")); rule.mainClock.advanceTimeBy(600); rule.waitDesc(t("Відповісти")).performClick() }   // рядок саме розкривається: дотик — коли кнопка стала на місце
            rule.waitText(ua.dvoie.chat.L("Відповідь: {0}", "Оксана")); J.shot("reply_unheard"); rule.waitDesc(t("Скасувати")).performClick(); rule.waitUntil("не скасувалось", J.WAIT) { count(ua.dvoie.chat.L("Відповідь: {0}", "Оксана")) == 0 }
        }
    }
}
