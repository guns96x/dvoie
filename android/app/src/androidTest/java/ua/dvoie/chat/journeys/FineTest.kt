package ua.dvoie.chat.journeys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText as allText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.centerRight
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Reports
import ua.dvoie.chat.journeys.J.hasDesc
import ua.dvoie.chat.journeys.J.still
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.Skins
import ua.dvoie.chat.ui.TryAvatar

/** Нове у 2.23.2: звіти про збої, розумні дрібниці, шторка в руці, живі стилі — короткими шляхами, як руками. */
@RunWith(AndroidJUnit4::class)
class FineTest {
    /** Кілька повідомлень однією миттю, а людина внизу — чат їде до найновішого, а не лишає їх під полем вводу чи панеллю рації. */
    @Test fun severalAtOnceKeepBottom() {
        val run = "SO" + System.currentTimeMillis(); val inst = InstrumentationRegistry.getInstrumentation(); val dao = ua.dvoie.chat.data.Repo.dao
        fun three(k: String) = kotlinx.coroutines.runBlocking { val t = System.currentTimeMillis(); dao.insertAll((1..3).map { ua.dvoie.chat.data.Msg("$run$k$it", "a_b", false, "text", "разом $k$it", t + it, 1, seen = true) }) }
        try { J.launchFake("start" to "chat/a_b").use {
            rule.waitDesc(t("Розгорнути")); rule.waitForIdle(); Thread.sleep(500)
            three("А"); rule.waitUntil("чат не доїхав донизу", J.WAIT) { rule.onAllNodesWithText("разом А3").fetchSemanticsNodes().isNotEmpty() }
            rule.waitForIdle(); rule.onNodeWithText("разом А3").assertIsDisplayed(); assertTrue("лишився «Вниз»", rule.onAllNodesWithContentDescription(t("Вниз")).fetchSemanticsNodes().isEmpty())
            inst.runOnMainSync { ua.dvoie.chat.call.Radio.set("a_b", true) }; rule.waitDesc(t("Утримуйте, щоб говорити")); rule.waitForIdle(); three("Б"); rule.waitForIdle(); Thread.sleep(700); rule.waitForIdle()
            val row = rule.onNodeWithText("разом Б3").fetchSemanticsNode().boundsInRoot; val panel = rule.onNodeWithContentDescription(t("Вимкнути рацію")).fetchSemanticsNode().boundsInRoot
            assertTrue("повідомлення під панеллю рації: $row і $panel", row.bottom <= panel.top + 1f); J.shot("radio_three")
            rule.onRoot().performTouchInput { swipeDown(startY = height * .35f, endY = height * .5f) }; rule.waitForIdle(); J.shot("radio_scrolled")
        } } finally { inst.runOnMainSync { ua.dvoie.chat.call.Radio.set("a_b", false); ua.dvoie.chat.call.Radio.forget() }
            kotlinx.coroutines.runBlocking { for (k in listOf("А", "Б")) for (i in 1..3) dao.msg("$run$k$i")?.let { dao.update(it.copy(deleted = true, ts = 1)) } } }
    }

    /** Крізь перехід між екранами видно тло вікна: у світлій темі воно світле, а не колір заставки. */
    @Test fun windowMatchesTheme() {
        val was = Skins.current.value.id
        try { J.launchFake("skin" to "paper").use { sc -> rule.waitText("Оксана"); rule.waitForIdle(); var c = 0
            sc.onActivity { c = (it.window.decorView.background as? android.graphics.drawable.ColorDrawable)?.color ?: 0 }
            assertTrue("тло вікна темне: ${Integer.toHexString(c)}", android.graphics.Color.luminance(c) > .6f && android.graphics.Color.alpha(c) == 255) }
        } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(was) } }
    }

    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun has(s: String) = rule.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun put(vararg m: Msg) = runBlocking { m.forEach { if (Repo.dao.insert(it) == -1L) Repo.dao.update(it) } }
    private fun drop(vararg id: String) = runBlocking { id.forEach { i -> Repo.dao.msg(i)?.let { Repo.dao.update(it.copy(deleted = true)) } } }
    /** Кружечки інших тестів самі грають у цьому чаті: емулятор малює їх так повільно, що віртуальний час тесту майже стоїть і меню «не відкривається». */
    @org.junit.Before fun noRounds() = drop("RT1", "RT2")
    private fun field() = rule.onNode(hasSetTextAction())
    private fun openOksana() = rule.openOksana()

    /** Впав → наступного разу картка в списку чатів і запис у «Звітах»; закрили — не вертається. */
    @Test fun crashCard() {
        Reports.clear(); Thread.sleep(500)
        Reports.add(Reports.CRASH, "main", "java.lang.IllegalStateException: тест «таємне слово»", "java.lang.IllegalStateException\n\tat ua.dvoie.chat.X.y(X.kt:1)")
        for (i in 1..50) { if (Reports.items.value.isNotEmpty()) break; Thread.sleep(100) }
        inst.runOnMainSync { Reports.ask.value = Reports.items.value.first() }
        try {
            J.launchFake().use {
                rule.waitText(t("Минулого разу Dvoie закрився сам")).assertIsDisplayed(); J.shot("crash_card")
                rule.waitText(t("Розповісти")).performClick()
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }   // відкрився відгук
            }
            J.launchFake("start" to "settings/reports").use {
                rule.waitText(t("Надсилати автоматично")).assertIsDisplayed()
                rule.waitText(t("Застосунок неочікувано закрився")).assertIsDisplayed()
                assertFalse("текст людини потрапив у звіт", Reports.items.value.any { "таємне" in it.msg + it.stack + it.env }); J.shot("reports")
            }
        } finally { Reports.clear() }
    }

    /** Номер з повідомлення — окремо й великими цифрами. */
    @Test fun onlyDigits() {
        val text = "Забери посилку 0042 8107 3296, код 0358"
        put(Msg("DIG", "a_b", false, "text", text, System.currentTimeMillis(), 1, seen = true))
        try { J.launchFake().use {
            openOksana(); rule.waitText(text).performClick()
            rule.waitText(t("Показати цифри")).performClick()
            rule.waitText(t("Який номер показати?")); rule.onAllNodesWithText("0042 8107 3296")[0].performClick()   // точний збіг: лише номер, а не саме повідомлення
            rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("8107").fetchSemanticsNodes().isNotEmpty() }; assertFalse("видно другий номер", rule.onAllNodesWithText("0358").fetchSemanticsNodes().isNotEmpty()); J.shot("digits")
        } } finally { drop("DIG") }
    }

    /** Посилання вже було — рядок із датою веде до старого; рекламний хвіст не заважає упізнати. */
    @Test fun sameLink() {
        put(Msg("LNK", "a_b", true, "text", "Глянь https://dim.example/karpaty/12", System.currentTimeMillis() - 5 * 86_400_000L, 3, seen = true))
        try { J.launchFake().use {
            openOksana(); field().performTextInput("https://dim.example/karpaty/12?utm_source=x ")
            rule.waitText(t("Ви вже надсилали це посилання")).assertIsDisplayed(); J.shot("same_link")
            rule.waitText(t("Показати")).performClick(); rule.waitText("Глянь https://dim.example").assertIsDisplayed()
        } } finally { drop("LNK") }
    }

    /** Поки відповідаєш, повідомлення змінили — цитата показує нове; видалили — цитата зникла, чернетка лишилась. */
    @Test fun quoteChanges() {
        val m = Msg("QTE", "a_b", false, "text", "Зустрічаємось о 18:00", System.currentTimeMillis(), 1, seen = true)
        put(m)
        try { J.launchFake().use {
            openOksana(); rule.waitText("Зустрічаємось о 18:00").performClick(); rule.waitText(t("Відповісти")).performClick()
            field().performTextInput("Добре, буду")
            put(m.copy(text = "Зустрічаємось о 19:00", edited = true))
            rule.waitText(t("Повідомлення змінилося")).assertIsDisplayed(); J.shot("quote_changed")
            drop("QTE"); rule.waitUntil(J.WAIT) { !has(t("Повідомлення змінилося")) && !has(t("Відповідь: {0}").substringBefore("{")) }
            rule.waitText("Добре, буду").assertIsDisplayed()
        } } finally { drop("QTE") }
    }

    /** Довге повідомлення — «Читати»: смуга світла йде рядками. */
    @Test fun readLong() {
        val text = (1..14).joinToString(" ") { "Речення номер $it про старий двір і синю лавку." }
        put(Msg("LONG1", "a_b", false, "text", text, System.currentTimeMillis(), 1, seen = true))
        try { J.launchFake().use {
            openOksana(); rule.waitText("Речення номер 1 ").performTouchInput { down(Offset(width * .5f, 12.dp.toPx())); up() }
            rule.waitText(t("Читати")).performClick()
            rule.waitText(t("Читання")).assertIsDisplayed(); repeat(3) { rule.waitDesc(t("Наступний рядок")).performClick() }; J.shot("reading")
            rule.waitDesc(t("Закрити")).performClick(); rule.waitUntil(J.WAIT) { !has(t("Читання")) }
        } } finally { drop("LONG1") }
    }

    /** Шторка точно за пальцем: трохи потягнули й відпустили — закрилась; до середини — перший рівень; далі — другий; угору — закрилась. */
    @Test fun panelInHand() { J.launchFake().use {
        inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset() }
        openOksana()
        fun pull(dy: Float) { rule.onRoot().performTouchInput { val x = width * .5f; val y = 60.dp.toPx(); down(Offset(x, if (dy < 0) y + 170.dp.toPx() else y)); repeat(12) { moveBy(Offset(0f, dy.dp.toPx() / 12), 32) }; advanceEventTime(200); move(); up() }; rule.waitForIdle() }
        pull(24f); assertFalse("ледь потягнули, а шторка відкрилась", has(t("Нотатки")))
        pull(150f); rule.waitText(t("Нотатки")).assertIsDisplayed(); assertTrue(rule.hasDesc(t("Усі функції чату"))); J.shot("panel_1")
        pull(330f); rule.waitDesc(t("Менше функцій")); J.shot("panel_2")
        rule.waitDesc(t("Згорнути")).performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, -40.dp.toPx()), 16) }; up() }
        rule.waitUntil(J.WAIT) { rule.hasDesc(t("Розгорнути")) && !has(t("Нотатки")) }
    } }

    /**
     * Затемнення за шторкою — без жодної видимої лінії, і шапка світла (власник, 30.12: «чорна смуга між шторкою та бровкою»).
     * Смужка біля самого краю екрана, де немає ні шапки, ні повідомлень: наскільки кожен її рядок потемнів проти закритої шторки.
     */
    @Test fun shadeHasNoEdge() {
        val before = Skins.current.value.id; val d = inst.targetContext.resources.displayMetrics.density
        fun edge(): FloatArray { rule.waitForIdle(); Thread.sleep(700); val b = inst.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false); val w = (3 * d).toInt(); val px = IntArray(w)
            return FloatArray(b.height) { y -> b.getPixels(px, 0, w, 1, y, w, 1); px.sumOf { android.graphics.Color.red(it) + android.graphics.Color.green(it) + android.graphics.Color.blue(it) } / (3f * w) } }
        // фон чату — «Пісок»: рівний і нерухомий. На живому краєвиді різниця двох знімків показувала б сніжинки й гори, а не затемнення
        val wall = ua.dvoie.chat.ui.Looks.wall; val had = wall.intValue
        try { for (skin in listOf("paper", "aurora")) J.launchFake("skin" to skin).use {
            inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset(); wall.intValue = 6 }; openOksana(); val closed = edge()
            fun look(what: String) { var now = edge(); val mid = (now.size * .62f).toInt(); val till = System.currentTimeMillis() + 4_000
                while (closed[mid] - now[mid] < 1f && System.currentTimeMillis() < till) now = edge()   // під тестом кадр зі шторкою часом з'являється лише за секунду після «спокою» — однаково в старій збірці й новій
                J.shot("shade_${skin}_${if (what == "посеред руху") 0 else 1}"); val dark = FloatArray(now.size) { closed[it] - now[it] }; val step = (2 * d).toInt(); val from = (30 * d).toInt(); val to = now.size - (60 * d).toInt()   // рядок стану й смуга жестів — не наші
                val worst = (from until to - step).maxBy { kotlin.math.abs(dark[it + step] - dark[it]) }; val jump = kotlin.math.abs(dark[worst + step] - dark[worst])
                assertTrue("$skin, $what: на висоті ${(worst / d).toInt()} dp видно лінію — різниця $jump із 255", jump < 7f)
                val head = rule.waitDesc(t("Назад")).fetchSemanticsNode().boundsInRoot.center.y.toInt(); assertTrue("$skin, $what: обабіч шапки потемніло на ${dark[head]}", dark[head] < 16f)   // там лише м'яка тінь самого тіла, спільна зі шторкою
                assertTrue("$skin, $what: затемнення немає зовсім — було ${closed[mid]}, стало ${now[mid]}", dark[mid] > if (what == "посеред руху") 4f else 12f) }
            val x = inst.targetContext.resources.displayMetrics.widthPixels * .5f
            rule.onRoot().performTouchInput { down(Offset(x, 60.dp.toPx())); repeat(12) { moveBy(Offset(0f, 10.dp.toPx()), 32) } }; look("посеред руху")
            rule.onRoot().performTouchInput { repeat(6) { moveBy(Offset(0f, 12.dp.toPx()), 32) }; advanceEventTime(200); move(); up() }; rule.waitText(t("Нотатки")).assertIsDisplayed(); look("відкрито")
        } } finally { inst.runOnMainSync { Skins.set(before); wall.intValue = had } }
    }

    /** Знімок екрана рядками пікселів: [px] — середній колір віконця 5×5 dp з центром у ([x], [y]) dp. */
    private class Look(private val b: android.graphics.Bitmap, private val d: Float) {
        fun px(x: Float, y: Float, half: Float = 2.5f): FloatArray { val r = (half * d).toInt().coerceAtLeast(1); val n = r * 2; val a = IntArray(n * n); b.getPixels(a, 0, n, (x * d).toInt() - r, (y * d).toInt() - r, n, n)
            return floatArrayOf(a.sumOf { android.graphics.Color.red(it) } / a.size.toFloat(), a.sumOf { android.graphics.Color.green(it) } / a.size.toFloat(), a.sumOf { android.graphics.Color.blue(it) } / a.size.toFloat()) }
        /** Де зліва починається тіло кольору [c] на висоті [y], у пікселях. */
        fun left(y: Float, c: FloatArray): Int { val yy = (y * d).toInt(); for (x in 0 until b.width / 2) { val p = b.getPixel(x, yy); if (abs3(floatArrayOf(android.graphics.Color.red(p).toFloat(), android.graphics.Color.green(p).toFloat(), android.graphics.Color.blue(p).toFloat()), c) < 9f) return x }; return -1 }
        val wide = b.width / d
        /** Докуди вниз від [y] тягнеться колір [c], у dp. */
        fun low(x: Float, y: Float, c: FloatArray): Float { val xx = (x * d).toInt(); var yy = (y * d).toInt(); while (yy < b.height - 1) { val p = b.getPixel(xx, yy + 1); if (abs3(floatArrayOf(android.graphics.Color.red(p).toFloat(), android.graphics.Color.green(p).toFloat(), android.graphics.Color.blue(p).toFloat()), c) > 9f) break; yy++ }; return yy / d }
        companion object { fun abs3(a: FloatArray, b: FloatArray) = maxOf(kotlin.math.abs(a[0] - b[0]), kotlin.math.abs(a[1] - b[1]), kotlin.math.abs(a[2] - b[2])) }
    }
    /** Система часом не віддає знімка з першого разу (Android 14 у хмарі, 31.12.2026). */
    private fun screen() = (1..10).firstNotNullOf { inst.uiAutomation.takeScreenshot() ?: null.also { Thread.sleep(300) } }
    private fun look() = Look(screen().copy(android.graphics.Bitmap.Config.ARGB_8888, false), inst.targetContext.resources.displayMetrics.density)

    /**
     * Шапка й шторка — одне тіло зі швом (власник, 30.12: «не подобається, як нахльостом і водночас якось окремо»): одна ширина, один колір обабіч стику, а посередині — валик.
     * Шторка сіла — від центру спалахує м'яке світло й гасне зовсім.
     */
    @Test fun seamIsOneBody() {
        val before = Skins.current.value.id; val d = inst.targetContext.resources.displayMetrics.density
        try { for (skin in listOf("paper", "aurora", "iron")) J.launchFake("skin" to skin).use {
            inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset() }; openOksana()
            val at = rule.waitDesc(t("Назад")).fetchSemanticsNode().boundsInRoot.center.y / d + 27f   // нижній край шапки
            rule.waitDesc(t("Розгорнути")); rule.mainClock.autoAdvance = false; rule.waitDesc(t("Розгорнути")).performClick()
            // шторка летить угору-вниз кадрами тесту: ловимо найяскравішу мить світла посередині стику
            val glow = (1..40).map { rule.mainClock.advanceTimeBy(32); Thread.sleep(60); look().px(look().wide / 2, at, .8f) }
            rule.mainClock.autoAdvance = true; rule.waitText(t("Нотатки")).assertIsDisplayed(); rule.waitForIdle(); Thread.sleep(500); val l = look(); J.shot("seam_$skin")
            val up = l.px(l.wide * .7f, at - 8); val low = l.px(l.wide * .7f, at + 8)
            assertTrue("$skin: шапка й шторка різного кольору: ${up.toList()} і ${low.toList()}", Look.abs3(up, low) < 5f)
            val a = l.left(at - 20, up); val b = l.left(at + 20, low); assertTrue("$skin: різна ширина — ліві краї $a і $b", a > 0 && kotlin.math.abs(a - b) <= 2)
            val seam = l.px(l.wide * .7f, at, .8f); assertTrue("$skin: шва не видно — ${seam.toList()} на ${up.toList()}", Look.abs3(seam, up) > 4f)
            val calm = l.px(l.wide / 2, at, .8f); val flash = glow.maxOf { Look.abs3(it, calm) }; assertTrue("$skin: спалаху не було — $flash", flash > 12f)
            assertTrue("$skin: світло не згасло", Look.abs3(l.px(l.wide / 2, at + 6), l.px(l.wide * .8f, at + 6)) < 4f)
        } } finally { rule.mainClock.autoAdvance = true; inst.runOnMainSync { Skins.set(before) } }
    }

    /**
     * Ледь потягнули — тягнеться сама шапка (власник, відео 31.12.2026: під шапкою вилазила окрема сплюснута «лінза», а «Усі функції» налазило на ім'я).
     * На кожній висоті, тримаючи палець: боки рівні аж до нижнього кута (виїмки посередині немає), колір один, на самій шапці нічого зайвого.
     */
    @Test fun bodyGrowsFromHeader() {
        val before = Skins.current.value.id; val d = inst.targetContext.resources.displayMetrics.density
        try { for (skin in listOf("paper", "aurora", "iron", "horizon")) J.launchFake("skin" to skin).use {
            inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset() }; openOksana(); rule.waitForIdle()
            val at = rule.waitDesc(t("Назад")).fetchSemanticsNode().boundsInRoot.center.y / d + 27f; val x = inst.targetContext.resources.displayMetrics.widthPixels * .5f
            rule.onRoot().performTouchInput { down(Offset(x, 60.dp.toPx())); moveBy(Offset(0f, 9.dp.toPx()), 32) }
            for ((n, step) in listOf(12, 8, 10, 16, 30).withIndex()) {
                rule.onRoot().performTouchInput { moveBy(Offset(0f, step.dp.toPx()), 32) }; rule.waitForIdle(); Thread.sleep(250); val l = look(); J.shot("grow_${skin}_$n")
                val up = l.px(l.wide * .72f, at - 9, 1.5f); val low = l.low(l.wide * .72f, at - 9, up); val h = low - at   // докуди вниз тягнеться той самий колір
                assertTrue("$skin, крок $n: під шапкою не її колір — тіло скінчилось на $h dp", h > 5f)
                // боки рівні від середини шапки аж до нижнього кута: на 1,6 dp углиб від краю всюди колір самого тіла (біля стику високо піднятої шторки — навмисна неглибока талія під шов)
                var y = at - 27f; while (y < at + h - 28f) { if (h < 45f || kotlin.math.abs(y - at) > 11f) { val side = l.px(l.wide * .025f + 1.6f, y, .4f); val mid = l.px(l.wide * .72f, y, .4f)
                    assertTrue("$skin, крок $n: на ${y - at} dp від стику тіло вужче за шапку — ${side.toList()} замість ${mid.toList()} (висота $h dp)", Look.abs3(side, mid) < 12f) }; y += .5f }
                // напис і ручка — на самій шторці, не на шапці
                val spread = (0..12).map { i -> l.px(l.wide / 2 + i * 3f, at - 6, 1f) }.maxOf { Look.abs3(it, l.px(l.wide / 2 + 60f, at - 6, 1f)) }
                assertTrue("$skin, крок $n: на шапці над стиком щось написано — різниця $spread", spread < 14f)
            }
            rule.onRoot().performTouchInput { up() }; rule.waitForIdle()
        } } finally { inst.runOnMainSync { Skins.set(before) } }
    }

    /** Співрозмовник почав друкувати, а ми внизу чату: бульбашка з крапками стає НАД полем вводу, і повідомлення поступаються їй місцем (відео власника, 31.12.2026: вона ховалась за полем). */
    @Test fun typingIsSeen() {
        val m = Msg("TYP", "a_b", true, "text", "Останнє слово за мною", System.currentTimeMillis(), 1); put(m)
        try { J.launchFake().use {
            openOksana(); rule.waitText("Останнє слово за мною"); rule.waitForIdle()
            fun low() = rule.onAllNodesWithText("Останнє слово за мною", substring = true)[0].fetchSemanticsNode().boundsInRoot.bottom / inst.targetContext.resources.displayMetrics.density
            val calm = low(); Repo._typing.value = mapOf("a_b" to System.currentTimeMillis()); rule.waitForIdle(); Thread.sleep(500); J.shot("typing_seen"); val busy = low()
            assertTrue("бульбашка «друкує…» лишилась за полем вводу: повідомлення зрушило на ${calm - busy} dp", calm - busy > 30f)
            Repo._typing.value = emptyMap(); rule.waitForIdle(); Thread.sleep(500); val after = low(); assertTrue("дописав, а порожнє місце лишилось: $calm і $after", kotlin.math.abs(calm - after) < 2f)
            // читають старе — нічого не смикається
            rule.onRoot().performTouchInput { val c = Offset(width * .5f, height * .5f); down(c); repeat(10) { moveBy(Offset(0f, 14.dp.toPx()), 16) }; advanceEventTime(200); move(); up() }; rule.waitForIdle(); val far = low()
            Repo._typing.value = mapOf("a_b" to System.currentTimeMillis()); rule.waitForIdle(); assertTrue("гортаємо вище, а «друкує…» посунуло стрічку", kotlin.math.abs(low() - far) < 2f)
        } } finally { Repo._typing.value = emptyMap(); drop("TYP") }
    }

    /** Посилання в нагадуванні — справжнє: дотик по ньому відкриває його, а по решті картки — правку (власник, 30.12). І в списку покупок теж: рядок при цьому не викреслюється. */
    @Test fun noteLinkOpens() {
        val now = System.currentTimeMillis(); val ids = listOf("LNK1", "LNK2")
        val opened = inst.addMonitor(android.content.IntentFilter(android.content.Intent.ACTION_VIEW).apply { addDataScheme("https") }, null, true)
        fun tapOn(part: String) { val n = rule.onAllNodesWithText(part, substring = true, useUnmergedTree = true)[0].performScrollTo(); val r = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
            n.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(r); val l = r[0]; val box = l.getBoundingBox(l.layoutInput.text.text.indexOf(part) + part.length / 2); n.performTouchInput { down(box.center); up() } }
        runBlocking {
            ua.dvoie.chat.data.Notes.put(ua.dvoie.chat.data.Note(ids[0], "reminder", now, org.json.JSONObject().put("text", "Сплатити за світло https://example.com/pay.").put("at", now + 3_600_000).toString()))
            ua.dvoie.chat.data.Notes.put(ua.dvoie.chat.data.Note(ids[1], "list", now + 1, org.json.JSONObject().put("title", "Подарунки").put("items", org.json.JSONArray().put(org.json.JSONObject().put("t", "Книга www.example.org/book").put("d", false))).toString()))
        }
        try { J.launchFake("start" to "notes").use {
            rule.waitText("example.com/pay"); J.shot("note_link"); tapOn("example.com/pay"); rule.waitUntil("посилання з нагадування не відкрилось", J.WAIT) { opened.hits == 1 }
            assertFalse("замість посилання відкрилась правка", rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().any { "Сплатити" in it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.EditableText) { androidx.compose.ui.text.AnnotatedString("") }.text })
            tapOn("example.org/book"); rule.waitUntil("посилання зі списку не відкрилось", J.WAIT) { opened.hits == 2 }; rule.waitText(t("Готово {0} із {1}").replace("{0}", "0").replace("{1}", "1")).assertIsDisplayed()
            // слово стоїть рядком вище за посилання: його дотик — правка, а не сайт
            tapOn("Сплатити"); rule.waitUntil("правка не відкрилась", J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().any { "Сплатити" in it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.EditableText) { androidx.compose.ui.text.AnnotatedString("") }.text } }; assertEquals(2, opened.hits)
        } } finally { inst.removeMonitor(opened); runBlocking { ids.forEach { Repo.dao.deleteNote(it) } }; ids.forEach { ua.dvoie.chat.data.Reminders.cancel(inst.targetContext, it) } }
    }

    /** У сповіщенні нагадування з посиланням є кнопка, що його відкриває; сховано текст рівнем сповіщень — немає й кнопки. */
    @Test fun reminderLinkButton() {
        val ctx = inst.targetContext; val nm = ctx.getSystemService(android.app.NotificationManager::class.java); ua.dvoie.chat.data.Reminders.channel(ctx)
        if (android.os.Build.VERSION.SDK_INT >= 33) inst.uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        fun names(text: String, body: String): List<String> { nm.cancel(4242); ua.dvoie.chat.data.Reminders.notify(ctx, 4242, "Нагадування", text, actions = "LNK3", body = body); var n: android.app.Notification? = null
            for (i in 1..40) { n = nm.activeNotifications.firstOrNull { it.id == 4242 }?.notification; if (n != null) break; Thread.sleep(100) }; return n!!.actions.map { it.title.toString() } }
        try {
            assertEquals(listOf(t("Готово"), t("+10 хв"), t("Відкрити посилання")), names("Сплатити https://example.com/pay", "Сплатити https://example.com/pay"))
            assertEquals(listOf(t("Готово"), t("+10 хв"), t("+1 год")), names("Сплатити за світло", "Сплатити за світло"))
            assertEquals("текст сховано, а посилання видно", listOf(t("Готово"), t("+10 хв"), t("+1 год")), names(t("Відкрийте Dvoie, щоб побачити"), "Сплатити https://example.com/pay"))
        } finally { nm.cancel(4242) }
    }

    /** Перемотка голосового: час, на якому відпустимо, видно над пальцем; відпустили — зникає (Astra, 30.12). */
    @Test fun timeOverFinger() {
        put(Msg("WAVE", "a_b", false, "voice", null, System.currentTimeMillis(), 1, durationMs = 84_000, waveform = "3k5p9zq2h7m4t8w1".repeat(3), seen = true, played = true))
        try { J.launchFake().use {
            openOksana(); val b = rule.onNodeWithTag("msg:WAVE").performScrollTo()
            b.performTouchInput { down(center); repeat(12) { moveBy(Offset(5f, 0f), 16) } }; rule.waitText(" / 1:24").assertIsDisplayed(); J.shot("over_finger")
            b.performTouchInput { up() }; rule.waitUntil(J.WAIT) { rule.onAllNodesWithText(" / 1:24", substring = true).fetchSemanticsNodes().isEmpty() }
        } } finally { drop("WAVE") }
    }

    /** Накладка розкриття закрилась: до того вона забирає дотики собі. */
    private fun bloomGone() = rule.waitUntil(SLOW) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("bloom")).fetchSemanticsNodes().isEmpty() }

    /** Тема стала. Ні — кажемо, що на екрані: «дотик не дійшов», «відкрилась гра замість вибору» чи «ще розкривається» — різні вади (30.12, Android 12 під навантаженням: 10 с і жодної підказки). */
    private fun became(id: String) = try { rule.waitUntil(SLOW) { Skins.current.value.id == id } } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        val seen = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("bloom")).fetchSemanticsNodes().size; val play = rule.allText(t("Готово")).fetchSemanticsNodes().size
        throw AssertionError("$id: тема не стала за ${SLOW / 1000} с; зараз ${Skins.current.value.id}, накладок $seen, кнопок «Готово» $play", e) }
    private val SLOW = 3 * J.WAIT   // розкриття — десятки кадрів, а на перевантаженому емуляторі кадр триває чверть секунди

    /** Вибір теми: одразу плитки стилів, без великої живої картинки над ними (власник, 29.12: заважає); стилі перемикаються. */
    @Test fun stylesWithoutPicture() {
        val before = Skins.current.value.id
        try { J.launchFake("start" to "appearance").use {
            val head = rule.waitText(t("Стиль").uppercase()).performScrollTo().fetchSemanticsNode().boundsInRoot
            val tile = rule.allText(Skins.all[0].name)[0].fetchSemanticsNode().boundsInRoot
            val dp = inst.targetContext.resources.displayMetrics.density; val w = inst.targetContext.resources.displayMetrics.widthPixels
            assertTrue("між заголовком «Стиль» і плитками щось велике: ${(tile.top - head.bottom) / dp} dp", tile.top - head.bottom < w * .5f)
            for (s in Skins.all) { rule.waitText(s.name).performScrollTo().performClick(); became(s.id); bloomGone() }
            J.shot("styles")
        } } finally { inst.runOnMainSync { Skins.set(before) } }
    }

    /** Дотик до плитки — тема поглинає екран і вже стоїть (власник, 29.12); кадри посеред розкриття — подивитись очима: shots/bloom_*. */
    @Test fun tapBloomsAndApplies() {
        val before = Skins.current.value.id
        try { J.launchFake("start" to "appearance").use {
            for (s in Skins.all.sortedBy { it.id == before }) {   // з іншої теми: вибрана плитка вистави не починає
                val tile = rule.waitText(s.name).performScrollTo(); rule.mainClock.autoAdvance = false
                tile.performClick(); rule.mainClock.advanceTimeBy(300); assertFalse("${s.id}: тема змінилась ще до того, як поглинула екран", Skins.current.value.id == s.id); J.shot("bloom_${s.id}_1")
                rule.mainClock.advanceTimeBy(260); J.shot("bloom_${s.id}_2"); rule.mainClock.advanceTimeBy(260); J.shot("bloom_${s.id}_3")
                rule.mainClock.autoAdvance = true; became(s.id); bloomGone()
                rule.waitText(t("Теми й кольори")).assertIsDisplayed()
            }
        } } finally { rule.mainClock.autoAdvance = true; inst.runOnMainSync { Skins.set(before) } }
    }

    /** Телефон повернули саме посеред розкриття: тема, яку вибрали, однаково стоїть, і екран цілий. */
    @Test fun bloomSurvivesRotation() {
        val before = Skins.current.value.id; val other = Skins.all.first { it.id != before }
        try { J.launchFake("start" to "appearance").use { sc ->
            val tile = rule.waitText(other.name).performScrollTo(); rule.mainClock.autoAdvance = false
            tile.performClick(); rule.mainClock.advanceTimeBy(300); sc.recreate(); rule.mainClock.autoAdvance = true
            became(other.id); bloomGone(); rule.waitText(t("Теми й кольори")).assertIsDisplayed()
        } } finally { rule.mainClock.autoAdvance = true; inst.runOnMainSync { Skins.set(before) } }
    }

    /** Утримали плитку — гра на весь екран: сама вона теми не міняє, вийти — «Готово», лишити — «Увімкнути цю тему». */
    @Test fun holdPlaysWithoutApplying() {
        val before = Skins.current.value.id; val other = Skins.all.first { it.id != before }
        try { J.launchFake("start" to "appearance").use {
            fun hold() { rule.waitText(other.name).performScrollTo().performTouchInput { down(center); advanceEventTime(900); up() } }
            // палець ще лежить: рамка обводиться навколо плитки (подивитись очима: shots/bloom_hold); забрали — нічого не сталося
            rule.waitText(other.name).performScrollTo(); rule.mainClock.autoAdvance = false; rule.waitText(other.name).performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(330); J.shot("bloom_hold")
            rule.waitText(other.name).performTouchInput { cancel() }; rule.mainClock.autoAdvance = true; rule.waitForIdle(); assertEquals(before, Skins.current.value.id)
            hold(); rule.waitText(t("Увімкнути цю тему")).assertIsDisplayed(); J.shot("bloom_play"); assertEquals(before, Skins.current.value.id)
            rule.waitText(t("Готово")).performClick(); rule.waitUntil(J.WAIT) { rule.allText(t("Увімкнути цю тему")).fetchSemanticsNodes().isEmpty() }; assertEquals("гра змінила тему", before, Skins.current.value.id)
            hold(); rule.waitText(t("Увімкнути цю тему")).performClick(); rule.waitUntil(J.WAIT) { Skins.current.value.id == other.id }
        } } finally { inst.runOnMainSync { Skins.set(before) } }
    }

    /** Те саме слово за мить від обох: зійшлись і розійшлись, нічого не поламавши. */
    @Test fun unison() { J.launchFake().use {
        openOksana(); val now = System.currentTimeMillis()
        put(Msg("UN1", "a_b", true, "text", "Ходімо!", now, 1)); put(Msg("UN2", "a_b", false, "text", "ходімо", now + 900, 1, seen = true))
        try { rule.waitText("Ходімо!"); rule.waitText("ходімо"); J.shot("unison"); rule.waitForIdle(); rule.waitText("Ходімо!").assertIsDisplayed() } finally { drop("UN1", "UN2") }
    } }

    /** Те, що тестом не перевіриш словами: малюється, рухається й спиняється; знімки — для очей. */
    @Test fun gallery() {
        fun pic(name: String, from: Int, to: Int): String { val f = java.io.File(inst.targetContext.cacheDir, name); val b = android.graphics.Bitmap.createBitmap(900, 1200, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(b).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 900f, 1200f, from, to, android.graphics.Shader.TileMode.CLAMP) }); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }; return f.path }
        val now = System.currentTimeMillis()
        val one = Msg("CMP1", "a_b", true, "image", null, now - 365 * 86_400_000L, 3, localPath = pic("cmp1.jpg", 0xFF22577A.toInt(), 0xFF80ED99.toInt())); val two = Msg("CMP2", "a_b", true, "image", null, now, 3, localPath = pic("cmp2.jpg", 0xFFE64980.toInt(), 0xFFFFC14A.toInt()))
        val seal = android.graphics.Bitmap.createBitmap(420, 420, android.graphics.Bitmap.Config.ARGB_8888).also { b -> val c = android.graphics.Canvas(b); val q = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 16f; color = 0xFFB3412E.toInt(); strokeCap = android.graphics.Paint.Cap.ROUND }
            c.drawCircle(210f, 210f, 190f, q); c.drawPath(android.graphics.Path().apply { moveTo(110f, 280f); cubicTo(150f, 60f, 230f, 90f, 200f, 260f); cubicTo(190f, 330f, 300f, 240f, 320f, 170f) }, q) }
        val step = androidx.compose.runtime.mutableIntStateOf(0); val active = androidx.compose.runtime.mutableStateOf(false); var rang = 0; var ended = 0
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContent2 { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSizeDark(), contentAlignment = androidx.compose.ui.Alignment.Center) { when (step.intValue) {
                0 -> ua.dvoie.chat.ui.MetalSeal(seal.asImage(), androidx.compose.ui.Modifier.sizeDp(260).tagged("seal"))
                1 -> ua.dvoie.chat.ui.CompareScreen(one, two, false) { ended++ }
                2 -> { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.sizeDp(120)); ua.dvoie.chat.ui.CallArcs(active.value, 120.dp) { rang++ } }
                3 -> ua.dvoie.chat.ui.SameDay(now - 365 * 86_400_000L, now, { ended++ })
                4 -> ua.dvoie.chat.ui.FirstReply(true, false) { ended++ }
            } } } }
            rule.waitForIdle(); rule.onNodeWithTag2("seal").performTouchInput { down(center); moveBy(Offset(width * .22f, -height * .1f)) }; rule.waitForIdle(); J.shot("g_seal"); rule.onNodeWithTag2("seal").performTouchInput { up() }; rule.waitForIdle()
            step.intValue = 1; rule.waitDesc(t("Межа між фотографіями")).performTouchInput { down(center); moveBy(Offset(-60.dp.toPx(), 0f)); moveBy(Offset(-40.dp.toPx(), 0f)); up() }; J.shot("g_compare"); rule.waitDesc(t("Закрити")).performClick(); rule.waitUntil(J.WAIT) { ended == 1 }
            step.intValue = 2; rule.waitForIdle(); J.shot("g_arcs"); assertEquals(0, rang); active.value = true; rule.waitUntil(J.WAIT) { rang == 1 }; rule.waitForIdle()
            rule.mainClock.autoAdvance = false; step.intValue = 3; rule.mainClock.advanceTimeBy(330); J.shot("g_day"); rule.mainClock.autoAdvance = true; rule.waitUntil(J.WAIT) { ended == 2 }
            rule.mainClock.autoAdvance = false; step.intValue = 4; rule.mainClock.advanceTimeBy(1_000); J.shot("g_first"); rule.mainClock.autoAdvance = true; rule.waitUntil(J.WAIT) { ended == 3 }
        }
    }

    /** Вікна «Читати» й «Показати цифри» — окремі, над екраном коду: заблокувалось — їх не видно, розблокували — на місці. */
    @Test fun windowsHideUnderLock() {
        val lock = ua.dvoie.chat.ui.AppLock.locked; val step = androidx.compose.runtime.mutableIntStateOf(0)
        try { J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContent2 { when (step.intValue) {
                0 -> ua.dvoie.chat.ui.ReadScreen("LCK", androidx.compose.ui.text.AnnotatedString("Довгий текст для читання"), false) {}
                else -> ua.dvoie.chat.ui.DigitsScreen(listOf("0671234567"), false) {}
            } } }
            for ((s, name) in listOf("Довгий текст для читання", "067").withIndex()) {
                step.intValue = s; rule.waitText(name).assertIsDisplayed()
                inst.runOnMainSync { lock.value = true }; rule.waitForIdle(); rule.onAllNodesWithText(name, substring = true)[0].assertIsNotDisplayed()
                inst.runOnMainSync { lock.value = false }; rule.waitForIdle(); rule.waitText(name).assertIsDisplayed()
            }
        } } finally { inst.runOnMainSync { lock.value = false } }
    }

    /** Телефон боком і панель рядками: шторка не довша за вікно, до останньої кнопки можна догортати. */
    @Test fun panelFitsSideways() {
        try { J.launchFake().use { sc ->
            inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset(); ua.dvoie.chat.ui.PanelPrefs.setView(ua.dvoie.chat.ui.PanelPrefs.TEXT) }
            openOksana(); sc.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            // поворот триває: доти «Розгорнути» ще від старого, стоячого екрана, і дотик пропадав разом із ним
            rule.waitUntil(J.WAIT) { var wide = false; sc.onActivity { a -> wide = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && a.window.decorView.let { v -> v.width > v.height } }; wide }
            rule.waitForIdle(); rule.waitDesc(t("Розгорнути")).performClick(); rule.waitText(t("Очистити історію")).performScrollTo().assertIsDisplayed(); J.shot("panel_low")
            val end = rule.onAllNodesWithText(t("Очистити історію"), substring = true)[0].fetchSemanticsNode().boundsInWindow; val h = inst.targetContext.resources.displayMetrics.let { minOf(it.heightPixels, it.widthPixels) }
            assertTrue("кнопка за краєм: $end з $h", end.bottom <= h && end.height > 0)
        } } finally { inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset() } }
    }

    /** «Потягни за три крапки»: обрізане повідомлення їде за пальцем, чат від цього не відкривається; звичайний дотик — відкриває. */
    @Test fun peekLongLine() {
        val text = "Я вже купив квитки, зустрічаємось біля центрального входу о 18:40, не забудь теплі рукавиці й термос"
        put(Msg("PEEK", "a_b", false, "text", text, System.currentTimeMillis(), 1, seen = true))
        try { J.launchFake().use {
            val row = rule.waitText("Я вже купив квитки")
            row.performTouchInput { down(centerRight - Offset(30.dp.toPx(), 0f)); repeat(14) { moveBy(Offset(-14.dp.toPx(), 0f), 16) } }; J.shot("peek")
            row.performTouchInput { up() }; rule.waitForIdle(); assertTrue("чат відкрився від потягу", rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
            rule.waitText("Я вже купив квитки").performClick(); rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        } } finally { drop("PEEK") }
    }

    /** Своє — вправо: на порозі правка; трохи — нічого; чуже вправо не йде; ліворуч, як і було, — відповідь. */
    @Test fun swipeToEdit() {
        val now = System.currentTimeMillis()
        put(Msg("FIX1", "a_b", false, "text", "Котра година?", now - 2_000, 1, seen = true), Msg("FIX2", "a_b", true, "text", "Зараз пята", now - 1_000, 2))
        fun pull(id: String, dx: Float) { rule.onNodeWithTag("msg:$id").performTouchInput { down(center); repeat(12) { moveBy(Offset(dx.dp.toPx() / 12, 0f), 16) }; up() }; rule.waitForIdle() }
        try { J.launchFake().use {
            openOksana(); rule.waitText("Зараз пята"); pull("FIX2", 40f); assertFalse("рано", has(t("Редагування")))
            pull("FIX1", 120f); assertFalse("чуже", has(t("Редагування")))
            pull("FIX2", 120f); rule.waitText(t("Редагування")).assertIsDisplayed(); J.shot("swipe_edit"); field().assertTextContains("Зараз пята")
            pull("FIX1", -120f); rule.waitText(t("Відповідь: {0}").substringBefore("{")).assertIsDisplayed()
        } } finally { drop("FIX1", "FIX2") }
    }

    /** Міні-плеєр: потягли ліворуч — на 7 секунд назад, праворуч — уперед; трохи — нічого; на паузі лишається пауза. */
    @Test fun nudgeSevenSeconds() {
        val p = ua.dvoie.chat.media.AudioPlayer; val f = java.io.File(inst.targetContext.cacheDir, "nudge.wav")
        ua.dvoie.chat.ui.SoundFx.writeWav(f, ShortArray(44_100 * 30)); fun pos() = p.state.value.posMs
        try { J.launchFake().use {
            rule.waitText("Оксана"); inst.runOnMainSync { p.seek("NDG", f.path, 0.5f, "Голосове від Оксани", "a_b") }
            rule.waitUntil(J.WAIT) { pos() > 14_000 }; inst.runOnMainSync { p.pause() }; val from = pos()
            fun pull(dx: Float) { rule.waitText("Голосове від Оксани").performTouchInput { down(center); repeat(10) { moveBy(Offset(dx.dp.toPx() / 10, 0f), 16) } }; if (dx < -40) J.shot("nudge"); rule.waitText("Голосове від Оксани").performTouchInput { up() }; rule.waitForIdle() }
            pull(-25f); assertEquals(from, pos()); pull(-70f); assertEquals(from - 7_000, pos(), 400); pull(70f); assertEquals(from, pos(), 500); assertFalse("саме заграло", p.state.value.playing)
        } } finally { inst.runOnMainSync { p.stop() }; f.delete() }
    }
    private fun assertEquals(a: Long, b: Long, d: Long) = assertTrue("$a ≠ $b", kotlin.math.abs(a - b) <= d)

    /** Фото на весь екран: потримали значок чату — чат на цьому фото, і цитата вже в полі. */
    @Test fun replyFromPhoto() {
        J.launchFake("albumtest" to "1", "start" to "peer/a_b").use {
            rule.waitUntil("немає медіа", J.WAIT) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("media")).fetchSemanticsNodes().size >= 2 }
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag("media"))[0].performScrollTo().performClick()
            rule.waitDesc(t("Показати в чаті")).performTouchInput { longClick() }
            // найновіше фото може бути й моїм, і Оксани — залежить, що лишили попередні тести
            val his = t("Відповідь: {0}").substringBefore("{"); val own = t("Відповідь собі")
            rule.waitUntil("немає рядка відповіді", J.WAIT) { rule.allText(his, substring = true).fetchSemanticsNodes().isNotEmpty() || rule.allText(own).fetchSemanticsNodes().isNotEmpty() }; J.shot("photo_reply")
        }
    }

    /** Один швидкий змах — однією подією — теж рух: і плеєр, і рядок його бачать. */
    @Test fun oneBigMove() {
        val p = ua.dvoie.chat.media.AudioPlayer; val f = java.io.File(inst.targetContext.cacheDir, "big.wav"); ua.dvoie.chat.ui.SoundFx.writeWav(f, ShortArray(44_100 * 30))
        try { J.launchFake().use {
            rule.waitText("Оксана"); inst.runOnMainSync { p.seek("BIG", f.path, 0.5f, "Голосове від Оксани", "a_b") }; rule.waitUntil(J.WAIT) { p.state.value.posMs > 14_000 }; inst.runOnMainSync { p.pause() }; val from = p.state.value.posMs
            rule.waitText("Голосове від Оксани").performTouchInput { down(center); moveBy(Offset(-90.dp.toPx(), 0f), 16); up() }; rule.waitForIdle(); assertEquals(from - 7_000, p.state.value.posMs, 400)
            inst.runOnMainSync { p.nudge("інше", -7_000) }; assertEquals(from - 7_000, p.state.value.posMs, 400)
        } } finally { inst.runOnMainSync { p.stop() }; f.delete() }
    }

    /** «Скільки минуло»: притримали дату — пауза між днями; відпустили — знову дата. */
    @Test fun pauseBetweenDays() { J.launchFake().use { sc ->
        val now = System.currentTimeMillis()
        sc.onActivity { a -> a.setContent2 { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSizeDark(), contentAlignment = androidx.compose.ui.Alignment.Center) { ua.dvoie.chat.ui.DateChip("Вівторок", now - 30_240_000L, now) } } }
        val chip = rule.waitText("Вівторок"); chip.performTouchInput { down(center) }; rule.waitText(ua.dvoie.chat.ui.pauseText(30_240_000L)).assertIsDisplayed(); J.shot("gap")
        rule.onAllNodesWithText("·", substring = true)[0].performTouchInput { up() }; rule.waitText("Вівторок").assertIsDisplayed()
    } }

    /** «Чернетка-гармошка»: звели пальці — один рядок і скільки їх; торкнулись — розгорнулась, текст цілий. */
    @Test fun draftFolds() { J.launchFake().use {
        openOksana(); val text = (1..5).joinToString("\n") { "Рядок $it" }; field().performTextInput(text); rule.still { field() }
        field().performTouchInput { val y = centerY; down(0, Offset(width * .2f, y)); down(1, Offset(width * .8f, y)); repeat(12) { moveBy(0, Offset(width * .02f, 0f)); moveBy(1, Offset(width * -.02f, 0f), 16) }; up(0); up(1) }
        rule.waitText(L("рядків: {0}", 5)).assertIsDisplayed(); J.shot("fold"); rule.waitText(L("рядків: {0}", 5)).performClick()
        rule.waitUntil(J.WAIT) { !has(L("рядків: {0}", 5)) }; field().assertTextContains(text)
    } }

    /** «Приміряти аватарку»: притримали фото — круглий кадр і дві копії; відпустили — фото лишилось розгорнутим. */
    @Test fun tryAvatar() { J.launchFake().use { sc ->
        val on = androidx.compose.runtime.mutableStateOf(false)
        sc.onActivity { a -> a.setContent2 { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSizeDark()) { TryAvatarBox(on.value) } } }
        rule.waitForIdle(); assertFalse(has(t("у шапці розмови"))); on.value = true; rule.waitText(t("у шапці розмови")).assertIsDisplayed(); J.shot("try_avatar"); on.value = false; rule.waitUntil(J.WAIT) { !has(t("у шапці розмови")) }
    } }

    /** «Хто за що»: притримали реакцію в групі — імена, але лише в тих, хто ставив із версії, де їх видно; звичайний дотик — реакція, як і була. */
    @Test fun whoReacted() {
        val g = ua.dvoie.chat.data.Groups; val people = listOf("u1" to "Оленка", "u2" to "Тарас", "u3" to "Ірина").map { ua.dvoie.chat.data.Groups.Member(it.first, it.second) }
        val rx = g.withReaction(g.withReaction(g.withReaction(null, "u1", "🍕", true), "u2", "🍕"), "u3", "🍣", true)
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContent2 { androidx.compose.runtime.CompositionLocalProvider(ua.dvoie.chat.ui.LocalGroup provides people) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSizeDark(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                ua.dvoie.chat.ui.Bubble(Msg("WHO", "g_test", false, "text", "На вечерю піца чи суші?", System.currentTimeMillis(), 1, sender = "u3", rx = rx), null, "Ірина", true, onMenu = {}, onLong = { throw AssertionError("виділило замість показати") }, onOpen = {}, onRetry = {}, onSwipeReply = {}) } } } }
            val chip = rule.waitText("🍕 2"); chip.performTouchInput { down(center) }; Thread.sleep(500); rule.waitText("Оленка").assertIsDisplayed(); assertFalse("назвали того, хто про імена не знав", has("Тарас")); rule.waitText(L("Ще: {0}", 1)).assertIsDisplayed(); J.shot("who")
            chip.performTouchInput { moveBy(Offset(60.dp.toPx(), 0f), 60) }; rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("Ірина", substring = true).fetchSemanticsNodes().size >= 2 && !has("Оленка") }
            chip.performTouchInput { up() }; rule.waitUntil(J.WAIT) { !has(L("Ще: {0}", 1)) }
        }
    }

    /** «Коли можемо всі»: запитали з меню 📎, повели пальцем — збереглося; відповідь іншого — спільний час. */
    @Test fun planTogether() {
        runBlocking { Repo.dao.clearMessages() }   // чужі альбоми виштовхували картку з екрана
        try { J.launchFake().use {
            openOksana(); rule.waitDesc(t("Прикріпити")).performClick(); rule.waitText(t("Коли зустрінемось?")).performClick(); rule.waitText(t("Запитати")); J.shot("plan_sheet"); rule.waitText(t("Завтра")).performClick(); rule.waitText(t("Запитати")).performClick()
            val strip = rule.waitDesc(t("Проведіть по смужці, коли вам зручно")); val id = runBlocking { Repo.dao.lastIn("a_b", 5) }.first { ua.dvoie.chat.ui.Plan.parse(it.preview) != null }.id
            // гортання чату через смужку — не відповідь
            strip.performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, 14.dp.toPx()), 16) }; up() }; rule.waitForIdle(); Thread.sleep(400)
            assertTrue("гортання записалось як відповідь", ua.dvoie.chat.ui.Plan.parse(runBlocking { Repo.dao.msg(id) }!!.preview)!!.ans.isEmpty())
            rule.waitText("Супер, буду о 19:00").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, -30.dp.toPx()), 16) }; up() }; rule.waitForIdle(); Thread.sleep(600)   // чат прогорнувся — вертаємось до низу
            strip.performTouchInput { down(Offset(width * .10f, height * .25f)); repeat(20) { moveBy(Offset(width * .02f, 0f), 16) }; up() }; J.shot("plan_drag")
            fun plan() = ua.dvoie.chat.ui.Plan.parse(runBlocking { Repo.dao.msg(id) }!!.preview)!!
            rule.waitUntil(J.WAIT) { plan().ans.size == 1 }; val mine = plan().ans.values.first(); assertTrue("палець пройшов 40 % смужки, а вибрано ${mine.bitCount()} з ${plan().n}", mine.bitCount() in (plan().n * 3 / 10)..(plan().n / 2 + 1))
            runBlocking { Repo.dao.setPreview(id, ua.dvoie.chat.ui.Plan.answered(Repo.dao.msg(id)!!.preview, "b", "f".repeat(plan().n / 4))) }
            rule.waitUntil(J.WAIT) { has(L("Відповіли: {0} з {1}", 2, 2)) }; assertTrue(has(L("Усім зручно: {0}", "").trim())); J.shot("plan"); assertEquals(1, plan().common().size)
        } } finally { runBlocking { Repo.dao.lastIn("a_b", 5) }.filter { ua.dvoie.chat.ui.Plan.parse(it.preview) != null }.forEach { drop(it.id) } }
    }

    /** «Удвох»: малюнок, слова й дует до кінця (фото для «Куди ти дивишся» тут немає); хід другого підставляємо, як він прийшов би з мережі. */
    @Test fun duoGames() {
        val duo = ua.dvoie.chat.ui.Duo; fun ui(f: () -> Unit) = inst.runOnMainSync(f)
        fun got(a: String, n: Int = 0, d: String = "{}") = ui { val g = duo.game.value!!; duo.on(g.chatId, org.json.JSONObject().put("g", g.id).put("t", g.kind.id).put("a", a).put("n", n).put("at", System.currentTimeMillis()).put("d", org.json.JSONObject(d))) }
        try { J.launchFake().use {
            openOksana()
            ui { duo.start("a_b", ua.dvoie.chat.ui.Duo.Kind.DRAW) }; rule.waitText(L("Чекаємо, поки {0} погодиться…", "Оксана")); got("yes")
            rule.waitDesc(L("Полотно")).performTouchInput { down(Offset(width * .3f, height * .3f)); repeat(20) { moveBy(Offset(width * .01f, height * .034f), 16) }; up() }; J.shot("duo_draw")
            rule.waitText(L("Готово")).performClick(); rule.waitText(L("Тепер {0} домальовує низ", "Оксана")); assertTrue(duo.unpack(duo.game.value!!.mine[0]!!.getString("e")).isNotEmpty())
            got("move", 0, "{\"s\":\"500,0 520,300 400,600 700,900\"}"); rule.waitText(L("Ось що вийшло")); rule.waitUntil(J.WAIT) { duo.game.value!!.mine[1] != null }; J.shot("duo_draw2")
            ui { duo.start("a_b", ua.dvoie.chat.ui.Duo.Kind.WAVE, org.json.JSONObject().put("w", "Наше літо")) }; got("yes"); rule.waitText("Наше літо")
            rule.onAllNodes(hasSetTextAction()).let { n -> n[n.fetchSemanticsNodes().lastIndex] }.performTextInput("море"); rule.waitText(L("Готово")).performClick(); rule.waitText(L("Чекаємо, що напише {0}", "Оксана"))
            got("move", 0, "{\"w\":\" Море\"}"); rule.waitText(L("На одній хвилі!")).assertIsDisplayed(); J.shot("duo_wave")
            ui { duo.start("a_b", ua.dvoie.chat.ui.Duo.Kind.DUET) }; got("yes"); rule.waitDesc(L("Струни")).performTouchInput { down(Offset(width * .05f, height * .5f)); repeat(30) { moveBy(Offset(width * .03f, 0f), 16) }; up() }; J.shot("duo_duet")
            rule.waitUntil(12_000) { rule.onAllNodesWithText(L("Надіслати")).fetchSemanticsNodes().isNotEmpty() }; rule.onAllNodesWithText(L("Надіслати"))[0].performClick(); rule.waitUntil(J.WAIT) { duo.game.value!!.mine[0] != null }; assertTrue(duo.notes(duo.game.value!!.mine[0]!!.getString("s")).size >= 4); got("move", 0, "{\"s\":\"0:0 1:500\"}"); rule.waitText(L("Послухати разом")).performClick()
            got("end"); rule.waitText(L("Гру завершено")); ui { duo.close() }
        } } finally { ui { duo.game.value = null } }
    }

    /** «Дует»: палець уже йде по струнах, а звуки щойно довантажились — жест не обривається, зіграні ноти всі в записі. */
    @Test fun duetKeepsStroke() {
        val duo = ua.dvoie.chat.ui.Duo; fun ui(f: () -> Unit) = inst.runOnMainSync(f)
        try { J.launchFake().use {
            openOksana(); duo.testSlow = 2_500
            ui { duo.start("a_b", ua.dvoie.chat.ui.Duo.Kind.DUET) }
            ui { val g = duo.game.value!!; duo.on(g.chatId, org.json.JSONObject().put("g", g.id).put("t", g.kind.id).put("a", "yes").put("n", 0).put("at", System.currentTimeMillis()).put("d", org.json.JSONObject())) }
            val strings = rule.waitDesc(L("Струни"))
            rule.mainClock.autoAdvance = false
            strings.performTouchInput { down(Offset(width * .05f, height * .5f)); repeat(10) { moveBy(Offset(width * .03f, 0f), 16) } }
            // годинник тесту спиняємо: waitForIdle перемотав би 8 с запису, і гра скінчилась би сама
            Thread.sleep(4_000); rule.mainClock.advanceTimeBy(3_000); Thread.sleep(1_500); rule.mainClock.advanceTimeBy(100)   // звуки довантажились посеред жесту
            strings.performTouchInput { repeat(20) { moveBy(Offset(width * .03f, 0f), 16) }; up() }; rule.mainClock.autoAdvance = true
            rule.waitUntil(15_000) { rule.onAllNodesWithText(L("Надіслати")).fetchSemanticsNodes().isNotEmpty() }; rule.onAllNodesWithText(L("Надіслати"))[0].performClick()
            rule.waitUntil(J.WAIT) { duo.game.value!!.mine[0] != null }; val got = duo.notes(duo.game.value!!.mine[0]!!.getString("s")); assertEquals("струни загубились: $got", listOf(0, 1, 2, 3), got.map { it.first })
        } } finally { duo.testSlow = 0L; ui { duo.game.value = null } }
    }

    /** Код під примусом: автокопія не створює порожньої й не витісняє нею справжні. */
    @Test fun noBackupUnderDuress() {
        val ctx = inst.targetContext; val sp = ctx.getSharedPreferences("app", 0); val b = ua.dvoie.chat.data.Backup; val was = b.dest(ctx); val dir = java.io.File(ctx.cacheDir, "dest").apply { mkdirs() }
        try { sp.edit().putBoolean("decoy", true).commit(); assertEquals(L("Листування ще немає, зберігати нічого"), runBlocking { b.runNow(ctx) }) }
        finally { sp.edit().putBoolean("decoy", false).commit(); b.clearState(); dir.delete(); if (b.dest(ctx) != was) b.setDest(ctx, was) }
        put(Msg("DUR1", "a_b", false, "text", "є що зберігати", System.currentTimeMillis(), 1, seen = true))
        assertFalse("звичайний режим копіює далі", runBlocking { b.runNow(ctx) } == L("Листування ще немає, зберігати нічого")); b.clearState()
    }

    /** «Свій ритм»: настукали довгий і короткий — саме так і вібруватиме сповіщення цього чату; скинули — звичайний канал. */
    @Test fun rhythm() {
        val ctx = inst.targetContext; val nm = ctx.getSystemService(android.app.NotificationManager::class.java); val id = "0123456789abcdef_rhythm"
        val sounds = ua.dvoie.chat.ui.Sounds; val usual = sounds.channel(ctx, sounds.MSG, id)
        try {
            J.launchFake().use { sc ->
                sc.onActivity { a -> a.setContent2 { ua.dvoie.chat.ui.ChatSoundsDialog(id, "Оксана") {} } }
                rule.waitText(t("Свій ритм")).performClick(); val pad = rule.waitDesc(t("Стукайте тут"))
                for (hold in longArrayOf(420, 90)) { pad.performTouchInput { down(center) }; Thread.sleep(hold); pad.performTouchInput { up() }; Thread.sleep(200) }
                rule.waitDesc(L("Ударів: {0} із {1}", 2, 12)); J.shot("rhythm"); rule.waitText(t("Програти")).performClick()
                rule.onAllNodesWithText(t("Готово")).let { n -> n[n.fetchSemanticsNodes().size - 1] }.performClick(); rule.waitText(t("Вібрує так, як ви настукали")).assertIsDisplayed()
            }
            val r = ua.dvoie.chat.ui.Rhythm.get(ctx, id); assertEquals(3, r.size); assertTrue("довгий удар коротший за короткий: $r", r[0] > r[2] + 150 && r[1] >= 150)
            val ch = nm.getNotificationChannel(sounds.channel(ctx, sounds.MSG, id)); assertTrue(ch.id != usual && ch.sound != null && ch.shouldVibrate())
            assertEquals(listOf(0L) + r, ch.vibrationPattern.toList())
        } finally {
            ua.dvoie.chat.ui.Rhythm.set(ctx, id, emptyList()); nm.notificationChannels.filter { id in it.id }.forEach { nm.deleteNotificationChannel(it.id) }
        }
        assertEquals(usual, sounds.channel(ctx, sounds.MSG, id))
    }

    /** «Молоко вже є»: підказка в редакторі списку; куплене — повертає. */
    @Test fun milkIsThere() {
        val d = ua.dvoie.chat.ui.NoteDraft("list", null, org.json.JSONObject("""{"title":"Купити","items":[{"t":"Молоко","d":false},{"t":"Хліб","d":true}]}"""))
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContent2 { ua.dvoie.chat.ui.NoteEditor(d, onDismiss = {}) { _, _, _ -> } } }
            rule.waitText(t("Додати пункт")); val add = rule.onAllNodes(hasSetTextAction()).let { n -> n[n.fetchSemanticsNodes().size - 1] }
            add.performTextInput(" молоко"); rule.waitText(L("Уже в списку: {0}", "Молоко")).assertIsDisplayed(); J.shot("milk")
            rule.waitText(t("Не додавати")).performClick(); rule.waitUntil(J.WAIT) { !has(t("Не додавати")) }
            rule.onAllNodes(hasSetTextAction()).let { n -> n[n.fetchSemanticsNodes().size - 1] }.performTextInput("хліб"); rule.waitText(t("Повернути")).performClick()
            rule.waitUntil(J.WAIT) { !has(t("Повернути")) }
        }
    }
}

@androidx.compose.runtime.Composable private fun TryAvatarBox(on: Boolean) = androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.sizeDp(380)) { TryAvatar(on, "Павло", null, "u1") }
private fun androidx.activity.ComponentActivity.setContent2(c: @androidx.compose.runtime.Composable () -> Unit) =
    setContentView(androidx.compose.ui.platform.ComposeView(this).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { c() } } })
private fun androidx.compose.ui.Modifier.fillMaxSizeDark() = this.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF1C1836))
private fun androidx.compose.ui.Modifier.sizeDp(v: Int) = this.size(v.dp)
private fun androidx.compose.ui.Modifier.tagged(s: String) = this.testTag(s)
private fun android.graphics.Bitmap.asImage() = this.asImageBitmap()
private fun androidx.compose.ui.test.junit4.ComposeTestRule.onNodeWithTag2(s: String) = this.onNodeWithTag(s)
