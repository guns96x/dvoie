package ua.dvoie.chat.journeys

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.hasDesc
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.Prefs
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Жести на повідомленні: кожен вид × дотик (меню) / подвійний (реакція) / довге (виділення, далі «⋮» → меню) — і збоку,
 * і по самій бульбашці. Та «Поділитися» через справжнє системне меню в інший застосунок (receiver/ReceiverActivity).
 */
@RunWith(AndroidJUnit4::class)
class GestureTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
    private val dir = File(ctx.filesDir, "media").apply { mkdirs() }

    private fun back() { ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); rule.waitForIdle() }
    private fun shown(s: String) = rule.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
    private fun gone(what: String, s: String) = rule.waitUntil("$what: не зникло «$s»", J.WAIT) { !shown(s) }

    private fun cases(): List<Msg> {
        val jpg = File(dir, "g.jpg").apply { outputStream().use { Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) } }
        val bin = File(dir, "g.bin").apply { writeBytes(ByteArray(9_000) { 7 }) }
        val now = System.currentTimeMillis()
        fun m(id: String, mine: Boolean, type: String, text: String? = null, status: Int = 3) = Msg("GT$id", "a_b", mine, type, text, now, status, seen = true)
        return listOf(
            m("textIn", false, "text", "Вхідний текст"), m("textOut", true, "text", "Мій текст"),
            m("link", false, "text", "https://example.com/dovge-posylannia-na-storinku"), m("spoiler", false, "text", "||Прихований текст||"),
            m("image", false, "image").copy(localPath = jpg.path, mime = "image/jpeg", width = 800, height = 600),
            m("notLoaded", false, "image").copy(dl = 3, width = 800, height = 600),
            m("video", true, "video").copy(localPath = bin.path, mime = "video/mp4", width = 800, height = 600),
            m("file", false, "file").copy(localPath = bin.path, fileName = "a.bin"),
            m("voice", false, "voice").copy(localPath = bin.path, durationMs = 4_000),
            m("round", true, "round").copy(localPath = bin.path, width = 480, height = 480, durationMs = 3_000),
            m("location", false, "location", "50.45,30.52"),
            m("call", false, "call", "ok"),
            m("emoji", false, "text", "😀"),
            m("once", true, "text", "Таємниця").copy(once = true),
            m("scheduled", true, "text", "Заплановане", 0).copy(sendAt = now + 3_600_000),
            m("failed", true, "text", "Не надіслане", -1),
        )
    }

    /** Де меню відкриває й дотик по самій бульбашці (решта видів дотиком відкривається або грає). */
    private val tapOpensMenu = setOf("GTtextIn", "GTtextOut", "GTemoji", "GTscheduled")

    @Test fun everyTypeEveryGesture() {
        val problems = ArrayList<String>()
        J.launchFake().use {
            rule.openOksana()
            rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            ctx.mainExecutor.execute { Prefs.setDoubleTap("🔥") }
            for (c in cases()) {
                val m = c.copy(ts = System.currentTimeMillis())
                fun row() = rule.onNodeWithTag("msg:${m.id}", useUnmergedTree = true)
                fun TouchInjectionScope.side() = Offset(if (m.fromMe) 12f else width - 12f, height / 2f)
                fun TouchInjectionScope.body() = Offset(if (m.fromMe) width - 110f else 110f, height / 2f)
                fun menu(what: String) {
                    rule.waitUntil("$what: меню не відкрилось", J.WAIT) { shown(L("Видалити")) || shown(L("Скасувати відправку")) }
                    back(); gone(what, if (m.status == 0) L("Скасувати відправку") else L("Видалити"))
                }
                fun selected(what: String) {
                    rule.waitUntil("$what: не виділилось", J.WAIT) { rule.hasDesc(L("Меню повідомлення")) }
                    assertTrue("$what: меню зайве", !shown(L("Відповісти")))
                }
                runCatching {
                    runBlocking<Unit> { if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) }
                    rule.waitUntil("${m.id}: не з'явилось", J.WAIT) { rule.onAllNodesWithTag("msg:${m.id}", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                    rule.waitForIdle()
                    row().performTouchInput { click(side()) }; menu("${m.id} дотик збоку")
                    row().performTouchInput { doubleClick(side()) }
                    rule.waitUntil("${m.id}: реакції немає", J.WAIT) { runBlocking { Repo.dao.msg(m.id)?.reactionMine } == "🔥" }
                    row().performTouchInput { longClick(side()) }; selected("${m.id} довге збоку")
                    rule.waitDesc(L("Меню повідомлення")).performClick(); menu("${m.id} меню з виділення")
                    row().performTouchInput { longClick(body()) }; selected("${m.id} довге по бульбашці")
                    rule.waitDesc(L("Скасувати")).performClick()
                    if (m.id in tapOpensMenu) { row().performTouchInput { click(body()) }; menu("${m.id} дотик по бульбашці") }
                }.onFailure { e ->
                    if (e !is AssertionError && e !is androidx.compose.ui.test.ComposeTimeoutException) throw e   // зламався сам екран — далі йшли б уже наслідки
                    android.util.Log.e("GestureTest", m.id, e)   // перша помилка важливіша за падіння, яке вона тягне за собою
                    problems += "${m.id}: ${e.message?.lineSequence()?.firstOrNull()}"
                    repeat(2) { if (shown(L("Видалити")) || rule.hasDesc(L("Меню повідомлення"))) back() }
                }
                runBlocking<Unit> { Repo.dao.msg(m.id)?.let { Repo.dao.update(it.copy(deleted = true)) } }
                rule.waitForIdle()
            }
            ctx.mainExecutor.execute { Prefs.setDoubleTap("❤️") }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /**
     * Рядки з вбудованим View (кружечок) з'являються й зникають, поки фокус у полі вводу. Android шукає, куди подіти фокус, посеред розкладки списку:
     * так у Compose псувалась таблиця рядка («pending composition has not been applied», «moveSlotGapTo», 23.12.2026). -e bypass true — як було.
     */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun rowsWithViewsComeAndGo() {
        if (InstrumentationRegistry.getArguments().getString("bypass") != null) androidx.compose.ui.ComposeUiFlags.isBypassUnfocusableComposeViewEnabled = InstrumentationRegistry.getArguments().getString("bypass") == "true"
        val round = cases().first { it.type == "round" }; val ids = (1..4).map { "GTv$it" }
        J.launchFake().use {
            rule.openOksana(); rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(hasSetTextAction())[0].performClick(); rule.waitForIdle()
            try { repeat(25) { n ->
                runBlocking<Unit> { ids.forEachIndexed { i, id -> val m = round.copy(id = id, fromMe = i % 2 == 0, ts = System.currentTimeMillis() + i); if (Repo.dao.insert(m) == -1L) Repo.dao.update(m) } }
                Thread.sleep(if (n % 3 == 0) 30L else 160L)
                runBlocking<Unit> { ids.shuffled(java.util.Random(n.toLong())).forEach { id -> Repo.dao.msg(id)?.let { Repo.dao.update(it.copy(deleted = true)) }; Thread.sleep(12) } }
                Thread.sleep(if (n % 2 == 0) 20L else 140L)
            }; rule.waitForIdle(); assertTrue(rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()) }
            finally { runBlocking<Unit> { ids.forEach { id -> Repo.dao.msg(id)?.let { Repo.dao.update(it.copy(deleted = true)) } } } }
        }
    }

    private fun find(text: String): AccessibilityNodeInfo? =
        ui.windows.asSequence().mapNotNull { it.root }.plus(listOfNotNull(ui.rootInActiveWindow)).flatMap { it.findAccessibilityNodeInfosByText(text) }.firstOrNull()

    private fun sh(cmd: String) { ui.executeShellCommand(cmd).let { p -> android.os.ParcelFileDescriptor.AutoCloseInputStream(p).use { it.readBytes() } } }

    /** Файл дійшов — екран закриваємо самі: живий чат на повільній графіці Android 12 малює без перерви, і ActivityScenario чекав тиші 4 хв (31.12.2026). */
    private fun done(i: Intent) = i.also { InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val all = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
        listOf(androidx.test.runner.lifecycle.Stage.RESUMED, androidx.test.runner.lifecycle.Stage.PAUSED, androidx.test.runner.lifecycle.Stage.STOPPED).flatMap { all.getActivitiesInStage(it) }.forEach { it.finish() }
    } }

    /** Робить [send] (відкриває системне «Поділитися»), вибирає тестовий застосунок і повертає, що той отримав. */
    private fun received(folderToo: Boolean, send: () -> Unit): Intent {
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        val got = ArrayBlockingQueue<Intent>(1)
        val rc = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { got.offer(i) } }
        ContextCompat.registerReceiver(ctx, rc, IntentFilter("ua.dvoie.chat.test.RECEIVED"), ContextCompat.RECEIVER_EXPORTED)
        try {
            send()
            var folder = !folderToo; var target: AccessibilityNodeInfo? = null
            val end = System.currentTimeMillis() + 20_000; var turn = 0
            while (System.currentTimeMillis() < end && (target == null || !folder)) {
                rule.mainClock.advanceTimeByFrame()   // файли готує корутина екрана: час у ній рухає тест
                Thread.sleep(700)
                folder = folder || find(ctx.getString(ua.dvoie.chat.R.string.save_to_folder)) != null
                target = find("Приймач-тест")?.takeIf { it.isVisibleToUser }   // на Android 12 рядок є в дереві й нижче краю екрана: дотик ішов повз (31.12.2026)
                // меню ще виїжджає: дотик повз нього його закриває (хмара, Android 12, 31.12.2026)
                if (target == null && ++turn > 3) sh("input swipe 540 1900 540 900 250")
            }
            assertTrue("немає «Вибрати папку»", folder)
            assertTrue("тестового застосунку немає в меню «Поділитися»", target != null)
            // Системне меню ще змінює розкладку після появи ярликів. Натискаємо сам вузол приймача.
            ui.waitForIdle(300, 4_000)
            val label = find("Приймач-тест") ?: error("приймач зник із меню")
            val button = generateSequence(label) { it.parent }.firstOrNull { it.isClickable }
            if (button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) != true) {
                val r = Rect().also { label.getBoundsInScreen(it) }
                check(label.isVisibleToUser && !r.isEmpty) { "приймач поза екраном" }
                sh("input tap ${r.centerX()} ${r.centerY()}")
            }
            // Меню Android 12 ще перебудовується: не дійшло — шукаємо наново, за потреби догортуємо й торкаємось місця
            repeat(3) { n ->
                got.poll(5, TimeUnit.SECONDS)?.let { return done(it) }
                val l = find("Приймач-тест"); val r = Rect().also { l?.getBoundsInScreen(it) }
                android.util.Log.i("DvoieShare", "спроба ${n + 2}: ${if (l == null) "у меню немає" else "$r видно=${l.isVisibleToUser}"}, вікна ${ui.windows.map { it.title }}")
                if (l != null && l.isVisibleToUser && !r.isEmpty) sh("input tap ${r.centerX()} ${r.centerY()}") else sh("input swipe 540 1900 540 900 250")
            }
            return done(got.poll(10, TimeUnit.SECONDS) ?: error("інший застосунок нічого не отримав"))
        } finally { ctx.unregisterReceiver(rc) }
    }

    /** Налаштування → «Розповісти про Dvoie»: запрошення з посиланням на сайт справді доходить до іншого застосунку. */
    @Test fun inviteFromSettings() {
        J.launchFake("start" to "settings").use { sc ->
            // не performScrollTo: до рядка треба менше пів шапки, вона доїжджає назад, і той гортав би безкінечно
            val row = rule.waitText(L("Запросити в Dvoie"))
            rule.onRoot().performTouchInput { swipeUp() }
            row.performClick(); rule.waitText(L("Моє посилання"))   // без входу посилання ще немає — саме надсилання перевіряємо окремо
            val i = received(folderToo = false) { sc.onActivity { ua.dvoie.chat.ui.inviteToDvoie(it, null) } }
            assertEquals("text/plain", i.getStringExtra("type"))
            assertTrue("немає посилання: ${i.getStringExtra("text")}", i.getStringExtra("text").orEmpty().endsWith(ua.dvoie.chat.ui.SITE))
        }
    }

    /** Виділити → «Поділитися» → інший застосунок справді отримав файли й тексти; у списку є «Вибрати папку», а Dvoie немає. */
    @Test fun shareToAnotherApp() {
        J.launchFake("exporttest" to "1").use {
            rule.openOksana()
            rule.waitText("Усе отримав").performTouchInput { longClick() }
            rule.onNodeWithTag("msg:EX3", useUnmergedTree = true).performTouchInput { click(Offset(width - 12f, height / 2f)) }
            rule.onNodeWithTag("msg:EX2", useUnmergedTree = true).performTouchInput { click(Offset(width - 12f, height / 2f)) }
            rule.waitText("3")
            val i = received(folderToo = true) { rule.waitDesc(L("Поділитися")).performClick() }
            val items = i.getStringArrayListExtra("items")!!
            assertEquals(items.toString(), 3, items.size)
            assertEquals("*/*", i.getStringExtra("type"))
            assertTrue(items.toString(), items.any { it.startsWith("Договір.pdf|application/pdf|40000") } && items.any { it.contains("|image/jpeg|") } &&
                items.any { it.contains(".txt|text/plain|") } && items.none { it.startsWith("ERR") || it.endsWith("|0") })
        }
    }
}
