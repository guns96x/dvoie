package ua.dvoie.chat.journeys

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.ui.Zoom

/**
 * Збільшення фото так, як це роблять люди (25.12.2026, власник: «з зуміруванням фото тяжко то зробити»): великий палець стоїть, вказівний рухається.
 * Раніше від цього фото гортались або закривались, а збільшувалась середина екрана, а не те, що між пальцями.
 */
@RunWith(AndroidJUnit4::class)
class ZoomTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val z get() = Zoom.last?.get() ?: error("фото не відкрите")
    private fun count() = Regex("(\\d+) \\S+ (\\d+)").let { r -> rule.onAllNodesWithText(" ", substring = true).fetchSemanticsNodes().mapNotNull { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.firstOrNull()?.text }.first { r.matches(it) } }
    private fun touch(body: TouchInjectionScope.() -> Unit) { rule.onRoot().performTouchInput(body); rule.waitForIdle() }
    /** Відкрити фото посередині чату: поруч є і попереднє, і наступне. */
    private fun photo(body: () -> Unit) = J.launchFake("long" to true, "start" to "view/L305").use { rule.waitDesc(J.t("Зберегти")); rule.waitUntil("немає лічильника", J.WAIT) { runCatching { count() }.isSuccess }; rule.waitForIdle(); body(); rule.waitForIdle() }

    /** Великий палець стоїть, вказівний відходить убік (потім — униз): це збільшення, а не гортання й не «закрити». */
    @Test fun oneFingerStands() = photo {
        val was = count(); val bad = ArrayList<String>()
        // хто рухається: другий палець; перший; перший, що поїхав ще до того, як другий торкнувся екрана (на [early] dp)
        for ((who, early) in listOf(1 to 0, 0 to 0, 0 to 12, 0 to 26)) for (dir in listOf(Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, 1f), Offset(0f, -1f))) {
            touch { val c = center; val near = c + dir * 40.dp.toPx(); down(0, if (who == 0) near else c); advanceEventTime(30)
                repeat(early / 4) { moveBy(0, dir * 4.dp.toPx(), 16) }; down(1, if (who == 0) c else near); repeat(16) { moveBy(who, dir * 9.dp.toPx(), 16) }; up(1); up(0) }
            Thread.sleep(400); rule.waitForIdle()
            if (z.scale <= 1.6f || count() != was) bad += "рухався палець $who (наперед $early dp) у бік (${dir.x.toInt()}, ${dir.y.toInt()}): масштаб ${z.scale}, фото ${count()}"
            rule.runOnIdle { z.reset() }; check(count() == was) { "фото перегорнулось: ${bad.joinToString("; ")}" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Те, що було між пальцями, між ними й лишається (по горизонталі: по вертикалі фото менше за екран і стоїть посередині). */
    @Test fun growsUnderFingers() = photo {
        var w = 0f; var from = 0f; var to = 0f
        touch { w = width.toFloat(); val c = Offset(width * .72f, height * .5f); val d = Offset(24.dp.toPx(), 0f); from = c.x; down(0, c - d); down(1, c + d)
            repeat(20) { moveBy(0, Offset(-7.dp.toPx(), 0f), 8); moveBy(1, Offset(3.dp.toPx(), 0f), 8) }; to = (c.x - d.x - 140.dp.toPx() + c.x + d.x + 60.dp.toPx()) / 2; up(1); up(0) }
        val now = (to - w / 2 - z.offset.x) / z.scale; val was = from - w / 2
        assertTrue("масштаб ${z.scale}", z.scale > 2f); assertEquals("точка між пальцями втекла", was, now, w * .03f)
    }

    /** Однією рукою: торкнулись двічі й, не відпускаючи, ведемо вниз — ближче, угору — далі. Подвійний дотик на місці — туди й назад. */
    @Test fun oneThumbIsEnough() = photo {
        val was = count()
        touch { val c = center; click(c); advanceEventTime(90); down(c); repeat(16) { moveBy(Offset(0f, 10.dp.toPx()), 16) }; up() }
        val big = z.scale; assertTrue("вниз — ближче, а масштаб $big", big > 1.8f)
        touch { val c = center; click(c); advanceEventTime(90); down(c); repeat(10) { moveBy(Offset(0f, -8.dp.toPx()), 16) }; up() }; assertTrue("угору — далі: $big → ${z.scale}", z.scale < big * .8f)
        rule.runOnIdle { z.reset() }; touch { doubleClick(center) }; rule.waitUntil("подвійний дотик", J.WAIT) { z.scale > 2.4f }
        // збільшене тягнеться, а не гортається; далі за край не їде
        val x0 = z.offset.x; touch { val c = center; down(c); repeat(10) { moveBy(Offset(-14.dp.toPx(), 0f), 16) }; advanceEventTime(200); up() }; assertTrue("не потягнулось: $x0 → ${z.offset.x}", z.offset.x < x0 - 50f)
        repeat(6) { touch { swipe(Offset(width * .85f, centerY), Offset(width * .1f, centerY), 120) } }; assertEquals("перегорнулось, хоч збільшене", was, count()); assertTrue("втекло за край: ${z.offset.x}", z.offset.x >= -rule.onRoot().fetchSemanticsNode().size.width * (z.scale - 1f) / 2f - 1f)
        touch { doubleClick(center) }; rule.waitUntil("подвійний дотик повертає", J.WAIT) { z.scale == 1f && z.offset == Offset.Zero }
    }

    /** Звичне лишилось звичним: дотик ховає кнопки, рух убік гортає, рух униз — «відпустіть, щоб закрити». Другий палець посеред гортання все одно збільшує. */
    @Test fun oldHabitsStay() = photo {
        val was = count()
        touch { click(center) }; rule.waitUntil("кнопки не сховались", J.WAIT) { !has(J.t("Зберегти"), true) }; touch { click(center) }; rule.waitDesc(J.t("Зберегти"))
        touch { swipe(Offset(width * .85f, centerY), Offset(width * .15f, centerY), 200) }; rule.waitUntil("не гортається", J.WAIT) { count() != was }; touch { swipe(Offset(width * .15f, centerY), Offset(width * .85f, centerY), 200) }; rule.waitUntil("назад не гортається", J.WAIT) { count() == was }
        touch { down(center); repeat(20) { moveBy(Offset(0f, 9.dp.toPx()), 16) } }; assertTrue("потягли вниз", has(J.t("Відпустіть, щоб закрити"), false)); touch { repeat(20) { moveBy(Offset(0f, -9.dp.toPx()), 16) }; up() }
        rule.waitUntil("повернулось", J.WAIT) { !has(J.t("Відпустіть, щоб закрити"), false) }; assertEquals(was, count())
    }
    /** Порівняння двох знімків: щипок збільшує обидва разом, а межа між ними після цього рухає лише себе. */
    @Test fun handleMovesOnlyItself() {
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext; val now = System.currentTimeMillis()
        fun pic(n: String, c: Int) = java.io.File(ctx.cacheDir, n).also { f -> val b = android.graphics.Bitmap.createBitmap(900, 1200, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(c); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }.path
        val one = ua.dvoie.chat.data.Msg("ZC1", "a_b", true, "image", null, now - 1000, 3, localPath = pic("zc1.jpg", 0xFF22577A.toInt())); val two = ua.dvoie.chat.data.Msg("ZC2", "a_b", true, "image", null, now, 3, localPath = pic("zc2.jpg", 0xFFE64980.toInt()))
        J.launchFake().use { sc -> rule.waitForIdle()
            sc.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { ua.dvoie.chat.ui.CompareScreen(one, two, false) {} } } }) }
            val edge = rule.waitDesc(J.t("Межа між фотографіями")); val all = rule.onNode(androidx.compose.ui.test.isDialog())
            all.performTouchInput { val c = Offset(width * .25f, height * .5f); down(0, c); down(1, c + Offset(30.dp.toPx(), 0f)); repeat(12) { moveBy(0, Offset(-5.dp.toPx(), 0f), 8); moveBy(1, Offset(6.dp.toPx(), 0f), 8) }; up(1); up(0) }; rule.waitForIdle(); assertTrue("масштаб ${z.scale}", z.scale > 1.6f)
            val o = z.offset; edge.performTouchInput { down(center); repeat(8) { moveBy(Offset(-12.dp.toPx(), 0f), 16) }; up() }; rule.waitForIdle(); assertEquals("межа потягла за собою знімки", o, z.offset)
            all.performTouchInput { down(Offset(width * .15f, height * .7f)); repeat(8) { moveBy(Offset(10.dp.toPx(), 0f), 16) }; advanceEventTime(200); up() }; rule.waitForIdle(); assertTrue("а пальцем повз межу — тягнуться: $o → ${z.offset}", z.offset.x > o.x + 20f)
        }
    }
    private fun has(s: String, desc: Boolean) = (if (desc) rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(s)) else rule.onAllNodesWithText(s)).fetchSemanticsNodes().isNotEmpty()
}
