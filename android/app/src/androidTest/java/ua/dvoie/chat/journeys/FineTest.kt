package ua.dvoie.chat.journeys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.centerRight
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.Skins
import ua.dvoie.chat.ui.TryAvatar

/** Нове у 2.23.2: звіти про збої, розумні дрібниці, шторка в руці, живі стилі — короткими шляхами, як руками. */
@RunWith(AndroidJUnit4::class)
class FineTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun has(s: String) = rule.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun put(vararg m: Msg) = runBlocking { m.forEach { if (Repo.dao.insert(it) == -1L) Repo.dao.update(it) } }
    private fun drop(vararg id: String) = runBlocking { id.forEach { i -> Repo.dao.msg(i)?.let { Repo.dao.update(it.copy(deleted = true)) } } }
    /** Кружечки інших тестів самі грають у цьому чаті: емулятор малює їх так повільно, що віртуальний час тесту майже стоїть і меню «не відкривається». */
    @org.junit.Before fun noRounds() = drop("RT1", "RT2")
    private fun field() = rule.onNode(hasSetTextAction())
    private fun openOksana() { rule.waitText("Оксана").performClick(); rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() && !has("Я спекла пиріг") } }   // список уже зник: інакше дотик ішов у його рядок із тим самим текстом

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

    /** Жива картинка в налаштуваннях вигляду: у кожному стилі водимо пальцем усюди — не падає, і врешті все стоїть. */
    @Test fun livePictures() {
        val before = Skins.current.value.id
        try { J.launchFake("start" to "appearance").use {
            for (s in Skins.all) {
                inst.runOnMainSync { Skins.set(s.id) }
                val pic = rule.waitDesc(t("Картинка стилю: торкніться, щоб вона ожила")).performScrollTo()
                rule.mainClock.autoAdvance = false
                for ((x, y) in listOf(.5f to .3f, .78f to .74f, .5f to .6f, .3f to .86f, .1f to .5f)) {
                    pic.performTouchInput { down(Offset(width * x, height * y)); repeat(6) { moveBy(Offset(width * .02f, height * -.008f), 16) } }
                    rule.mainClock.advanceTimeBy(260); if (x == .5f && y == .6f) J.shot("live_${s.id}")
                    pic.performTouchInput { up() }; rule.mainClock.advanceTimeBy(200)
                }
                J.shot("live2_${s.id}"); rule.mainClock.autoAdvance = true
                rule.waitForIdle()   // не заспокоїлось би — тест не дочекався б
            }
        } } finally { rule.mainClock.autoAdvance = true; inst.runOnMainSync { Skins.set(before) } }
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
            rule.waitText(t("Відповідь: {0}").substringBefore("{")).assertIsDisplayed(); J.shot("photo_reply")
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
        openOksana(); val text = (1..5).joinToString("\n") { "Рядок $it" }; field().performTextInput(text); rule.waitForIdle()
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
