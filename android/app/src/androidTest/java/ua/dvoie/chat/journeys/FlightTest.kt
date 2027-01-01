package ua.dvoie.chat.journeys

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import kotlin.math.abs

/**
 * Кнопка «Вниз»: один суцільний політ і м'яка пружна посадка (власник, відео 31.12.2026: «зупинилось на секундочку, і знову пішло, і дернулось в кінець»).
 * Унизу чату довгі повідомлення, вище — короткі: середня висота рядка тут завжди бреше, а саме за нею стрічка рахувала, скільки ще їхати.
 */
@RunWith(AndroidJUnit4::class)
class FlightTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val d get() = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
    private val last = 119

    @Before fun fill() = runBlocking {
        clear(); val now = System.currentTimeMillis(); Repo.dao.upsertChat(Chat("F_c", "uf", "Політ", "flight", null, "AAAA"))
        for (i in 0..last) Repo.dao.insert(Msg("F$i", "F_c", i % 3 == 0, "text", "Рядок $i." + if (i > last - 14) " Це довге повідомлення, у кілька рядків.".repeat(4 + i % 5) else "", now - (last - i) * 60_000L - 5_000, 1, seen = true))
    }
    @After fun clear() = runBlocking { ua.dvoie.chat.ui.Spots.clear(); Repo.dao.clearMessages(); Repo.dao.deleteChat("F_c") }

    /** Де зараз кожен видимий рядок, dp. */
    private fun rows(): Map<Int, Float> = rule.onAllNodesWithText("Рядок ", substring = true).fetchSemanticsNodes().filter { it.layoutInfo.isPlaced && it.boundsInRoot.height > 1f }.mapNotNull { n ->   // лише ті, що на екрані: заготовлені наперед рядки теж є в дереві
        n.config.getOrNull(SemanticsProperties.Text)?.firstNotNullOfOrNull { Regex("Рядок (\\d+)\\.").find(it.text) }?.let { it.groupValues[1].toInt() to n.positionInRoot.y / d } }.toMap()

    /** Торкнулись «Вниз» — і дивимось кожен кадр. */
    private fun fly(how: String) {
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription(L("Вниз")).performSemanticsAction(SemanticsActions.OnClick)
        val seen = ArrayList<Map<Int, Float>>().apply { add(rows()) }
        repeat(150) { rule.mainClock.advanceTimeByFrame(); seen += rows() }
        rule.mainClock.autoAdvance = true; rule.waitForIdle(); val end = rows()
        assertTrue("$how: не доїхали донизу — видно ${end.keys}", last in end); val home = end.getValue(last)
        // зсув за кадр за найновішим рядком, який видно в обох; жодного спільного — пролетіли більше за екран
        val step = (1..seen.lastIndex).map { i -> seen[i].keys.filter { it in seen[i - 1] }.maxOrNull()?.let { seen[i].getValue(it) - seen[i - 1].getValue(it) } }
        val go = step.indexOfFirst { it == null || it < -1f }; val land = (go until step.size).first { i -> seen[i + 1][last]?.let { it <= home + 1f } == true }
        val told = step.subList(go, minOf(step.size, land + 26)).joinToString(" ") { it?.let { v -> "%.0f".format(v) } ?: "…" }
        for (i in go + 3 until land) { val v = step[i] ?: continue; assertTrue("$how: на ${(i - go) * 16}-й мс стрічка завмерла (зсув $v dp), а низу ще нема. Кадри: $told", v < -3f) }
        assertTrue("$how: летіла ${(land - go) * 16} мс", land - go < 95)
        val over = (land + 1..seen.lastIndex).minOf { seen[it][last] ?: home } - home; assertTrue("$how: посадка не пружна — перелетіла на ${-over} dp. Кадри: $told", over in -26f..-3f)
        val top = (land + 1..seen.lastIndex).maxOf { seen[it][last] ?: home } - home; assertTrue("$how: після посадки відскочила вниз на $top dp", top < 5f)
        assertTrue("$how: ще рухається через 2,4 с", step.takeLast(8).all { it != null && abs(it) < .3f })
        android.util.Log.i("FLY", "$how: $told")
    }

    /** Його випадок: гортали від низу вгору, потім «Вниз». */
    @Test fun afterScrollingUp() { J.launchFake("start" to "chat/F_c").use {
        rule.waitText("Рядок $last."); repeat(3) { rule.onRoot().performTouchInput { swipeDown(startY = height * .35f, endY = height * .75f) } }; rule.waitDesc(L("Вниз")); rule.mainClock.autoAdvance = false
        val stick = rule.onNodeWithContentDescription(L("Вниз")); stick.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, -40.dp.toPx())); moveBy(androidx.compose.ui.geometry.Offset(0f, -40.dp.toPx())) }
        rule.mainClock.advanceTimeBy(1_500); stick.performTouchInput { up() }; rule.mainClock.advanceTimeBy(1_000); rule.mainClock.autoAdvance = true; rule.waitForIdle()
        assertTrue("не піднялись досить високо: ${rows().keys}", rows().keys.max() < last - 30); fly("після гортання")
    } }

    /** Чат відкрився на старому місці: рядків унизу ще ніхто не бачив, їхньої висоти не знаємо. */
    @Test fun fromKeptPlace() { ua.dvoie.chat.ui.Spots.keep("F_c", "F40", 0, "F$last"); J.launchFake("start" to "chat/F_c").use { rule.waitText("Рядок 40."); rule.waitDesc(L("Вниз")); fly("з місця, де спинились") } }

    /** Зовсім поруч — теж одним рухом, без зайвого розгону. */
    @Test fun fromNearby() { ua.dvoie.chat.ui.Spots.keep("F_c", "F${last - 9}", 0, "F$last"); J.launchFake("start" to "chat/F_c").use { rule.waitText("Рядок ${last - 9}."); rule.waitDesc(L("Вниз")); fly("поруч"); rule.waitText("Рядок $last.").assertIsDisplayed() } }
}
