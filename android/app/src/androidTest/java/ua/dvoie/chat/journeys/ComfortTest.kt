package ua.dvoie.chat.journeys

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Reminders
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.ImageEdit
import java.io.File

/** Практичність (власник, 24.12.2026): місця, де людина губилась — «Назад» посеред пошуку, «нагадай у п'ятницю», логотип на чорному. */
@RunWith(AndroidJUnit4::class)
class ComfortTest {
    /** Тип свого файлу (file://) система не знає: без нього відео, поділене з кількома чатами, вважалось фото й не йшло нікому. */
    @Test fun ownFilesHaveType() {
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        for ((n, t) in listOf("Море 2.MP4" to "video/mp4", "kb_1.gif" to "image/gif", "фото.jpg" to "image/jpeg", "без типу" to null)) org.junit.Assert.assertEquals(n, t, ua.dvoie.chat.media.Media.mimeOf(ctx, android.net.Uri.fromFile(java.io.File(ctx.cacheDir, n))))
        val f = java.io.File(ctx.cacheDir, "kb_t.png"); val b = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).drawCircle(150f, 100f, 80f, android.graphics.Paint().apply { color = 0xFFFF0000.toInt() })
        f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; val cut = ua.dvoie.chat.media.Media.cutout(f)!!; org.junit.Assert.assertEquals("прозоре — стікер", 300 to 200, cut.second to cut.third)
        b.eraseColor(0xFF00FF00.toInt()); f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; org.junit.Assert.assertNull("суцільне — фото", ua.dvoie.chat.media.Media.cutout(f)); f.delete(); cut.first.delete()
    }

    /** Своє фото на фоні: для одного чату, а решті — спільне; під кодом під примусом — жодного; стерли листування — зникло. */
    @Test fun photoBackground() = kotlinx.coroutines.runBlocking {
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext; val W = ua.dvoie.chat.ui.Backdrop
        fun pic(top: Int, bottom: Int) = android.graphics.Bitmap.createBitmap(600, 1300, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, 1300f, top, bottom, android.graphics.Shader.TileMode.CLAMP) }); for (i in 0..12) android.graphics.Canvas(b).drawCircle(i * 50f, i * 100f, 60f, android.graphics.Paint().apply { color = 0xFFFFFFFF.toInt() }) }
        try {
            W.forget(ctx); org.junit.Assert.assertNull(W.of(ctx, "a_b"))
            W.set(ctx, W.ALL, pic(0xFF2266AA.toInt(), 0xFF22AA66.toInt()), 0, .2f); W.set(ctx, "a_b", pic(0xFFE07040.toInt(), 0xFF602080.toInt()), 2, .25f)
            org.junit.Assert.assertEquals("a_b", W.of(ctx, "a_b")!!.key); org.junit.Assert.assertEquals("в іншому чаті — спільне", W.ALL, W.of(ctx, "c_d")!!.key)
            ua.dvoie.chat.data.Repo.enterDecoy(); org.junit.Assert.assertNull("під примусом", W.of(ctx, "a_b")); org.junit.Assert.assertFalse("і в самій панелі", W.raw(ctx, W.ALL).exists())
            W.set(ctx, W.ALL, pic(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0, 0f); org.junit.Assert.assertNotNull("але діє, як завжди", W.of(ctx, "x")); W.drop(ctx, W.ALL)
            ua.dvoie.chat.data.Repo.leaveDecoy(); org.junit.Assert.assertEquals("справжнє на місці", "a_b", W.of(ctx, "a_b")!!.key); org.junit.Assert.assertTrue(W.raw(ctx, W.ALL).exists())
            J.launchFake().use { rule.openOksana(); rule.waitDesc(t("Розгорнути")); Thread.sleep(1_500); J.shot("wall_chat") }
            W.drop(ctx, "a_b"); org.junit.Assert.assertEquals(W.ALL, W.of(ctx, "a_b")!!.key)
            val soft = W.soften(pic(0xFF000000.toInt(), 0xFF000000.toInt()), 4); org.junit.Assert.assertTrue("біле розтеклось", (soft.getPixel(soft.width / 2, soft.height / 2) and 255) in 5..250)
        } finally { if (ua.dvoie.chat.data.Repo.inDecoy) ua.dvoie.chat.data.Repo.leaveDecoy(); W.forget(ctx) }
        org.junit.Assert.assertNull(W.of(ctx, "a_b")); org.junit.Assert.assertFalse(java.io.File(ctx.filesDir, "walls").listFiles()?.isNotEmpty() == true)
    }

    /** «Де вона писала адресу?» — слово шукаємо зі списку чатів, у будь-якому чаті, і приходимо просто до повідомлення. */
    @Test fun searchAcrossChats() {
        val id = "find${System.nanoTime()}"; val word = "Хрещатик${System.nanoTime() % 100_000}"
        J.launchFake().use {
            runBlocking { Repo.dao.insert(ua.dvoie.chat.data.Msg(id, "a_b", false, "text", "Адреса така: $word 7, третій поверх", System.currentTimeMillis() - 40 * 86_400_000L, 1, seen = true)) }
            try {
                rule.waitDesc(J.t("Пошук")).performClick()
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                rule.onAllNodes(hasSetTextAction())[0].performTextInput(word.lowercase())
                rule.waitText("Адреса така").performClick()
                rule.waitText("третій поверх"); rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }   // уже в чаті: є поле вводу
                assertEquals("відкрився не той чат", "a_b", Repo.activeChat)
            } finally { runBlocking { Repo.dao.forget(id) } }
        }
    }

    /** Мобільний інтернет: великий файл не качається мовчки, а питає розмір у розмір; з'явився Wi‑Fi — питати нема про що. */
    @Test fun bigFileWaitsForTap() {
        val id = "big${System.nanoTime()}"; val say = ua.dvoie.chat.L("Завантажити, {0}", ua.dvoie.chat.ui.sizeText(60L * 1_048_576))
        J.launchFake().use {
            runBlocking { Repo.dao.insert(Msg(id, "a_b", false, "file", null, System.currentTimeMillis(), 1, seen = true, fileName = "Відпустка.mp4", fileSize = 60L * 1_048_576, dl = 1, mime = "video/mp4")) }
            try {
                ua.dvoie.chat.data.Net.testMetered(true); assertEquals(20, ua.dvoie.chat.ui.Prefs.bigLimit.intValue); assertEquals(20L * 1_048_576, Repo.autoLimit())
                rule.openOksana(); rule.waitDesc(say)
                ua.dvoie.chat.data.Net.testMetered(false); assertEquals(Long.MAX_VALUE, Repo.autoLimit())
                rule.waitUntil(J.WAIT) { rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(say)).fetchSemanticsNodes().isEmpty() }
            } finally { ua.dvoie.chat.data.Net.testMetered(false); runBlocking { Repo.dao.forget(id) } }
        }
    }

    /** Переслати кільком: кружечок праворуч позначає, кнопка каже, скільком. */
    @Test fun forwardToSeveral() {
        val got = ArrayList<List<String>>()
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { ua.dvoie.chat.ui.ChatsDialog("Переслати в…", "", onDismiss = {}) { got += it } } } }) }
            rule.waitDesc(ua.dvoie.chat.L("Вибрати: {0}", "Оксана")).performClick(); rule.waitText(ua.dvoie.chat.L("Надіслати ({0})", 1))
            rule.waitText("Мама").performClick(); rule.waitText(ua.dvoie.chat.L("Надіслати ({0})", 2)); Thread.sleep(400); assertTrue("дотик до рядка лише позначає, а не надсилає", got.isEmpty())
            rule.waitText(ua.dvoie.chat.L("Надіслати ({0})", 2)).performClick()
            rule.waitUntil(J.WAIT) { got.isNotEmpty() }; assertEquals(1, got.size); assertEquals(2, got[0].toSet().size); assertTrue("a_b" in got[0])
        }
    }

    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun has(s: String) = rule.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** «Назад» закриває пошук, а чат лишається. Раніше викидало в список чатів. */
    @Test fun backClosesSearchFirst() { J.launchFake().use { sc ->
        rule.openOksana(); rule.waitDesc(t("Розгорнути")).performClick(); rule.waitText(t("Пошук")).performClick()
        rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction() and isFocused()).performTextInput("хліба"); rule.waitText("1/1")
        sc.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil("пошук не закрився", J.WAIT) { !has("1/1") }; rule.waitDesc(t("Розгорнути")).assertIsDisplayed()
    } }

    /** Відкритий чат стає прочитаним: саме звідси співрозмовник бачить «прочитано», а лічильник зникає (25.12.2026: прискорення гортання це зламало, і жоден тест не помітив). */
    @Test fun openChatIsBeingRead() { J.launchFake("start" to "chat/a_b", "long" to true).use {
        rule.waitUntil(J.WAIT) { Repo.viewing == "a_b" }
        fun go(up: Boolean) = rule.onRoot().performTouchInput { val a = Offset(width / 2f, height * .32f); val b = Offset(width / 2f, height * .8f); if (up) swipe(a, b, 160) else swipe(b, a, 160) }
        repeat(2) { go(true) }; rule.waitUntil(J.WAIT) { Repo.viewing == null }   // гортає старе — нове внизу ще не прочитане
        repeat(5) { go(false) }; rule.waitUntil(J.WAIT) { Repo.viewing == "a_b" }
        rule.waitForIdle()   // стрічка, яку змах притиснув до краю, має відпуститись: годинник тесту спиниться разом із ним, натягнута вона перемальовується щокадру, і закриття екрана чекало б тиші вічно (25.12.2026)
    }; Thread.sleep(500); org.junit.Assert.assertNull("чат закрили", Repo.viewing) }

    /** Гортали старе, вийшли й повернулись — чат на тому самому місці. А з'явилось нове — унизу, де його видно. */
    @Test fun chatKeepsPlace() { J.launchFake().use { sc ->
        rule.waitText("Оксана"); val kp = "kp" + System.nanoTime() + "_"; val t0 = System.currentTimeMillis(); runBlocking { for (i in 0..59) Repo.dao.insert(Msg("$kp$i", "a_b", i % 2 == 0, "text", "Рядок номер $i", t0 - 60_000 + i * 1000L, 3, seen = true)) }
        try {
            fun open() { rule.openOksana(); rule.waitDesc(t("Розгорнути")) }; fun back() { sc.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitText("Мама") }
            open(); rule.waitText("Рядок номер 59"); repeat(2) { rule.onRoot().performTouchInput { swipe(Offset(centerX, height * .35f), Offset(centerX, height * .75f), 900) }; Thread.sleep(700) }
            rule.waitUntil("прогорнули", J.WAIT) { !has("Рядок номер 59") }; val rows = { (10..59).filter { rule.onAllNodesWithText("Рядок номер $it", substring = true).fetchSemanticsNodes().any { n -> n.boundsInRoot.height > 1f } } }; val seen = rows(); back(); open()
            rule.waitUntil("те саме місце, було $seen", J.WAIT) { rows().let { now -> now.isNotEmpty() && kotlin.math.abs(now.last() - seen.last()) <= 1 } }
            back(); runBlocking { Repo.dao.insert(Msg("${kp}60", "a_b", true, "text", "Щойно переслане", System.currentTimeMillis(), 2, seen = true)) }; open(); rule.waitText("Щойно переслане")
        } finally { runBlocking { for (i in 0..60) Repo.dao.forget("$kp$i") } }
    } }

    /** Повернулись у чат тієї ж миті, поки старий екран ще згасає, а останнє повідомлення — моє: місце те саме, донизу не зриває. */
    @Test fun chatKeepsPlaceAtOnce() { J.launchFake().use { sc ->
        rule.waitText("Оксана"); val kq = "kq" + System.nanoTime() + "_"; val t0 = System.currentTimeMillis(); runBlocking { for (i in 0..59) Repo.dao.insert(Msg("$kq$i", "a_b", i % 2 == 1, "text", "Рядок номер $i", t0 - 60_000 + i * 1000L, 3, seen = true)) }
        try {
            rule.openOksana(); rule.waitDesc(t("Розгорнути")); rule.waitText("Рядок номер 59"); repeat(2) { rule.onRoot().performTouchInput { swipe(Offset(centerX, height * .35f), Offset(centerX, height * .75f), 900) }; Thread.sleep(700) }
            rule.waitUntil("прогорнули", J.WAIT) { !has("Рядок номер 59") }; val rows = { (10..59).filter { rule.onAllNodesWithText("Рядок номер $it", substring = true).fetchSemanticsNodes().any { n -> n.boundsInRoot.height > 1f } } }; val seen = rows()
            val bad = StringBuilder(); fun look(k: String) { rule.waitDesc(t("Розгорнути")); Thread.sleep(1_500); val now = rows(); if (now.isEmpty() || kotlin.math.abs(now.last() - seen.last()) > 1) bad.append("$k: було $seen, стало $now\n") }
            sc.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitText("Мама"); rule.waitForIdle(); Thread.sleep(500); sc.onActivity { it.go("chat/a_b") }; look("зачекали")
            // назад і знову в чат, поки старий екран ще згасає (90 мс): він зникає пізніше, ніж відкрився новий
            for (gap in listOf(0L, 20L, 50L, 80L)) { ua.dvoie.chat.ui.Spots.clear() /* інакше місце з попереднього разу ховає ваду */; sc.onActivity { it.onBackPressedDispatcher.onBackPressed() }; Thread.sleep(gap); sc.onActivity { it.go("chat/a_b") }; look("за $gap мс") }
            assertTrue(bad.toString(), bad.isEmpty())
        } finally { runBlocking { for (i in 0..59) Repo.dao.forget("$kq$i") } }
    } }

    /** Набрали текст, вийшли й тієї ж миті повернулись — він у полі, а чат і далі вважається відкритим. Згорнули застосунок — чернетка вже в базі: закриють його назовсім, а текст лишиться. */
    @Test fun draftSurvivesQuickReturn() { J.launchFake("start" to "chat/a_b").use { sc ->
        rule.waitDesc(t("Розгорнути")); val typed = "чернетка " + System.currentTimeMillis(); fun field() = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text
        try {
            rule.onNode(hasSetTextAction()).performTextInput(typed); rule.waitForIdle(); val bad = StringBuilder()
            for (gap in listOf(0L, 40L)) { sc.onActivity { it.onBackPressedDispatcher.onBackPressed() }; Thread.sleep(gap); sc.onActivity { it.go("chat/a_b") }; rule.waitDesc(t("Розгорнути")); Thread.sleep(1_500); rule.waitForIdle()
                if (field() != typed) bad.append("за $gap мс у полі «${field()}»\n"); if (Repo.activeChat != "a_b" || Repo.viewing != "a_b") bad.append("за $gap мс чат наче закрито: ${Repo.activeChat}, ${Repo.viewing}\n") }
            assertTrue(bad.toString(), bad.isEmpty())
            sc.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); Thread.sleep(700); assertEquals("згорнули, а чернетки в базі немає", typed, runBlocking { Repo.dao.chat("a_b")?.draft }); sc.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        } finally { runBlocking { Repo.dao.setDraft("a_b", null) } }
    } }

    /** Відповідь на частину повідомлення: виділили слово — і в полі вже цитата, а саме повідомлення — у відповіді. */
    @Test fun quotePart() { J.launchFake().use {
        val id = "q" + System.currentTimeMillis(); kotlinx.coroutines.runBlocking { rule.waitText("Оксана"); Repo.dao.insert(ua.dvoie.chat.data.Msg(id, "a_b", false, "text", "Купи хліба й молока, а сир не треба", System.currentTimeMillis(), 3, seen = true)) }
        try { rule.openOksana(); rule.waitText("Купи хліба").performClick(); rule.waitText(t("Виділити частину")).performClick()
        val field = androidx.compose.ui.test.SemanticsMatcher("поле, де виділяють") { androidx.compose.ui.semantics.SemanticsActions.SetSelection in it.config && it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text?.startsWith("Купи") == true }
        rule.waitUntil("панель із текстом", J.WAIT) { rule.onAllNodes(field).fetchSemanticsNodes().isNotEmpty() }; J.shot("quote_sheet"); rule.onNode(field).assertIsDisplayed()
        rule.onNode(field).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetSelection) { it(5, 10, false) }
        rule.waitText(t("Відповісти на виділене")).performClick()
        rule.waitUntil("цитата в полі", J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().any { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text?.contains("«хліба»") == true } }
        J.shot("quote_reply") } finally { kotlinx.coroutines.runBlocking { Repo.dao.forget(id) } }   // інакше «Пошук» знаходив два збіги
    } }

    /** Нагадати можна на будь-який день: барабан, а не лише «сьогодні / завтра». */
    @Test fun remindOnAnyDay() {
        val now = System.currentTimeMillis(); val id = "CMF$now"; runBlocking { Repo.dao.insert(Msg(id, "a_b", false, "text", "Подзвони лікарю", now, 1, seen = true)) }
        try { J.launchFake().use {
            rule.openOksana(); rule.waitText("Подзвони лікарю")
            rule.onNodeWithTag("msg:$id").performTouchInput { click(Offset(width - 12.dp.toPx(), height / 2f)) }   // збоку від бульбашки — меню
            rule.waitText(t("Нагадати")).performScrollTo().performClick(); rule.waitText(t("Інший день і час…")).performClick()
            repeat(2) { rule.onNodeWithContentDescription(t("День")).performTouchInput { down(center); repeat(8) { moveBy(Offset(0f, -18.dp.toPx()), 16) }; advanceEventTime(120); up() }; rule.waitForIdle() }
            J.shot("remind_any"); rule.onAllNodes(hasText(t("Нагадати")))[0].performClick()
            rule.waitUntil("не записано", J.WAIT) { Reminders.saved(ctx, "m_$id") != null }
            val at = Reminders.saved(ctx, "m_$id")!!.getLong("at"); assertTrue("пізніше, ніж завтра: ${(at - now) / 3_600_000} год", at > now + 48 * 3_600_000L)
        } } finally { Reminders.clear(ctx); runBlocking { Repo.dao.dropHeldBefore(0); Repo.dao.forget(id) }; Unit }
    }

    /** Редактор фото: прозоре — на білому, штрих і довгий напис у два рядки — в межах картинки. */
    @Test fun editorKeepsPictureClean() {
        val f = File(ctx.cacheDir, "alpha.png"); Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val b = ImageEdit.load(ctx, f)!!; assertEquals("прозоре стало не білим", android.graphics.Color.WHITE, b.getPixel(7, 7))
        val line = ImageEdit.Stroke(Offset(0.1f, 0.2f), android.graphics.Color.RED, 0.05f, false).apply { for (i in 1..80) to(Offset(0.1f + i / 100f, 0.2f)) }
        val word = ImageEdit.Label("Дуже довгий напис, що ніяк не влазить\nі ще рядок", android.graphics.Color.BLUE, 0.5f, 0.6f, 0.075f)
        val out = ImageEdit.export(ctx, b, listOf(line, word)); val r = android.graphics.BitmapFactory.decodeFile(out.path)
        r.getPixel(200, 60).let { p -> assertTrue("штриха немає: ${Integer.toHexString(p)}", android.graphics.Color.red(p) > 180 && android.graphics.Color.green(p) < 90) }
        fun ink(xs: IntRange, ys: IntRange) = xs.sumOf { x -> ys.count { y -> val p = r.getPixel(x, y); android.graphics.Color.blue(p) - android.graphics.Color.red(p) > 90 } }
        assertTrue("напису немає", ink(20..380, 130..240) > 200); assertEquals("напис вийшов за край", 0, ink(0..4, 100..299) + ink(395..399, 100..299)); assertTrue("другий рядок", ink(20..380, 184..240) > 40)
        listOf(f, out).forEach { it.delete() }
    }

    /** Печатка з файла, якого вже немає чи який зіпсований: «не вдалося», а не падіння. */
    @Test fun brokenPictureIsNotACrash() {
        val f = File(ctx.cacheDir, "junk.jpg").apply { writeText("це не фото") }
        assertEquals(null, ua.dvoie.chat.ui.Seal.decode(ctx, android.net.Uri.fromFile(f))); assertEquals(null, ua.dvoie.chat.ui.Seal.decode(ctx, android.net.Uri.fromFile(File(ctx.cacheDir, "нема.jpg"))))
        assertNotNull(f.delete())
    }
}
