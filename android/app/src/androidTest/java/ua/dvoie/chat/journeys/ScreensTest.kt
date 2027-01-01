package ua.dvoie.chat.journeys

import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.looks.Overlap
import ua.dvoie.chat.ui.*

/** Екрани, яких не відкривав жоден тест (покриття 23.12.2026): кожен — звичайним і дуже великим шрифтом, із гортанням. Не падає й не порожній. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val gid = "g" + "2".repeat(32); private val left = "g" + "3".repeat(32)
    private val hasText = SemanticsMatcher("має текст") { SemanticsProperties.Text in it.config }

    @Test fun everyScreenOpens() = open(1f)
    @Test fun everyScreenOpensBig() = open(1.8f)
    private fun open(big: Float) {
        val people = listOf(Groups.Member("me", "Павло", "pavlo", role = "admin", label = "організатор"), Groups.Member("u1", "Оленка", "olenka", role = "owner"), Groups.Member("u2", "Дуже-Довге Ім'я Прізвище-Подвійне По Батькові", "long"), Groups.Member("u3", "", "only_nick"))
        val nc: (String, @Composable (NavController) -> Unit) -> Pair<String, @Composable (NavController) -> Unit> = { a, b -> a to b }
        val screens = listOf(
            nc("група") { GroupInfoScreen(it, gid) }, nc("група, з якої вийшли") { GroupInfoScreen(it, left) }, nc("нова група") { NewGroupScreen(it) }, nc("чат групи") { ChatScreen(it, gid) }, nc("чат групи, з якої вийшли") { ChatScreen(it, left) },
            nc("профіль співрозмовника") { PeerScreen(it, "a_b") }, nc("коди") { SecurityScreen(it) }, nc("печатка") { SealScreen(it) }, nc("бажання") { WishesScreen(it) }, nc("бажання чату") { WishesScreen(it, "a_b") }, nc("нотатки") { NotesScreen(it) },
            nc("непрослухане") { UnheardScreen(it, null) }, nc("вигляд") { AppearanceScreen(it) }, nc("пошук") { SearchScreen(it) }, nc("налаштування") { SettingsScreen(it) }, nc("код") { LockScreen() },
            nc("копії") { BackupSettings() }, nc("тихі години") { QuietSettings() }, nc("скарга") { ReportDialog("a_b", "peer", "Оксана") {} }, nc("блокування") { BlockAskDialog("peer", "Оксана") {} }, nc("капсула") { CapsuleDialog({}) {} }, nc("хто прочитав") { GroupReadDialog(gid, System.currentTimeMillis(), "none") {} },
            nc("моє посилання") { MyLinkSheet {} }, nc("повернути листування") { RestoreSheet {} }, nc("вибір чатів") { ChatsDialog("Переслати в…", "", onDismiss = {}) {} },
            nc("фон чату") { ua.dvoie.chat.ui.BackdropSheet("a_b") {} }, nc("виділити частину") { ua.dvoie.chat.ui.SelectSheet("Адреса: вулиця Шевченка, 12. Код домофона 4521. Приїжджай о сьомій!", {}) {} }, nc("удвох") { ua.dvoie.chat.ui.DuoSheet("a_b") {} },
            // панелі, яких до 25.12.2026 не відкривав жоден тест: у меню скріпки значок лежав на підписі
            nc("скріпка") { AttachSheet({}, {}, {}, {}, {}, {}, {}) }, nc("спитати") { AskSheet(true, "", {}) { _, _ -> } }, nc("коли зустрінемось") { PlanSheet({}) { _, _ -> } }, nc("простий вигляд") { SimpleSheet {} },
            nc("подвійний дотик") { DoubleTapSheet {} }, nc("що нового") { NewsHost(it, true) {} }, nc("маршрут") { ua.dvoie.chat.geo.RouteSheet(50.4501 to 30.5234, 49.8397 to 24.0297) {} },
        )
        val n = mutableStateOf(0); val bad = ArrayList<String>(); val lies = ArrayList<String>()
        val wall = android.graphics.Bitmap.createBitmap(540, 1170, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 540f, 1170f, 0xFFFFB347.toInt(), 0xFF3A7BD5.toInt(), android.graphics.Shader.TileMode.CLAMP) }) }
        runBlocking { ua.dvoie.chat.ui.Backdrop.set(inst.targetContext, "a_b", wall, 1, .2f) }   // є фото — панель не кидається відкривати галерею
        J.lang("uk"); try { J.screen(big); J.launchFake().use { sc ->
            runBlocking { val j = Groups.toJson(people); Repo.dao.upsertChat(Chat(gid, "", "Родина і друзі з дуже довгою назвою", "", null, "", kind = 1, members = j, role = "admin")); Repo.dao.upsertChat(Chat(left, "", "Колишня", "", null, "", kind = 1, members = j, role = "left")) }
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { key(n.value) { Box(Modifier.fillMaxSize()) { val nav = rememberNavController(); screens[n.value].second(nav) } } } } }) }
            for (i in screens.indices) {
                val name = screens[i].first + if (big > 1) " · великий шрифт" else ""
                inst.runOnMainSync { n.value = i }
                val ok = runCatching { rule.waitUntil(name, 6_000) { rule.onAllNodes(hasText).fetchSemanticsNodes().isNotEmpty() } }.isSuccess
                if (!ok) bad += name else {
                    Thread.sleep(400); rule.waitForIdle(); lies += (Overlap.find(rule) + Overlap.torn(rule)).map { "$name: $it" }
                    J.sh("input swipe 540 1700 540 500 180"); Thread.sleep(350); rule.waitForIdle(); J.shot("scr_${if (big > 1) "b" else "a"}_$i"); lies += (Overlap.find(rule) + Overlap.torn(rule)).map { "$name: $it" }
                }
            }
        } } finally { J.screen(); J.lang(""); runBlocking { Repo.dao.deleteChat(gid); Repo.dao.deleteChat(left) }; ua.dvoie.chat.ui.Backdrop.forget(inst.targetContext) }
        assertTrue("порожні: $bad", bad.isEmpty()); assertTrue("накрито чи розірвано напис: " + lies.distinct().joinToString("; "), lies.isEmpty())
    }

    /** Кнопки відеодзвінка: з великим шрифтом і на вузькому екрані лишались «Вимк…», «Пере…», «Заве…» (30.12.2026). Підписи — одного розміру. */
    @Test fun callLabelsAreWhole() {
        val lies = ArrayList<String>()
        try { for ((lang, font, dpi) in listOf(Triple("uk", 1f, 480), Triple("uk", 2f, 0), Triple("uk", 2f, 480), Triple("en", 2f, 480))) { J.lang(lang); J.screen(font, dpi); J.launchFake().use { sc ->
            val labels = listOf("Вимк. мік", "Вимк. відео", "Перемкнути", "Динамік", "Завершити").map { J.t(it) }
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { ua.dvoie.chat.call.CallBar(false, true, true, true, false, Modifier, {}, {}, {}, {}, {}) } } }) }
            rule.waitUntil("кнопки дзвінка", 8_000) { rule.onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes().size >= labels.size }; rule.waitForIdle(); if (font == 2f) J.shot("callbar_${lang}_$dpi")
            val name = "$lang, шрифт $font${if (dpi > 0) ", вузький екран" else ""}"; lies += (Overlap.cut(rule, labels).map { "обрізано $it" } + Overlap.find(rule)).map { "$name: $it" }
        } } } finally { J.screen(); J.lang("") }
        assertTrue(lies.joinToString("; "), lies.isEmpty())
    }

    /** Меню скріпки: підпис не лежить під значком — за будь-якого шрифту й ширини (25.12.2026, знімок власника з випущеної 2.23.2). */
    @Test fun attachTilesAreReadable() {
        val lies = ArrayList<String>()
        try { for (lang in listOf("uk", "en")) for ((font, dpi) in listOf(1f to 0, 1f to 480, 1.15f to 0, 1.3f to 480, 2f to 480)) { J.lang(lang); J.screen(font, dpi); J.launchFake().use { sc ->
            val labels = listOf("Галерея", "Камера", "Файл", "Геопозиція", "Пізніше", "Коли зустрінемось?", "Контакт").map { J.t(it) }
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { AttachSheet({}, {}, {}, {}, {}, {}, {}) } } }) }
            rule.waitUntil("меню скріпки", 8_000) { rule.onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes().size >= labels.size }; Thread.sleep(900); rule.waitForIdle(); J.shot("attach_${lang}_${font}_$dpi")
            val name = "$lang, шрифт $font${if (dpi > 0) ", вузький екран" else ""}"; lies += Overlap.find(rule).map { "$name: $it" }; lies += Overlap.cut(rule, labels).map { "$name: обрізано $it" }
        } } } finally { J.screen(); J.lang("") }
        assertTrue(lies.joinToString("; "), lies.isEmpty())
    }

    /** Шрифт телефона 200 %: інтерфейс росте щонайбільше в півтора раза, і в нижній панелі (це окреме вікно) — теж (власник, 30.12.2026: «гігантський шрифт, усе забите»). */
    @Test fun hugeFontIsCapped() {
        try { J.screen(2f); J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { Box(Modifier.fillMaxSize()) { androidx.compose.material3.Text("основа"); AttachSheet({}, {}, {}, {}, {}, {}, {}) } } } }) }
            rule.waitUntil("меню скріпки", 8_000) { rule.onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes().size >= 8 }; rule.waitForIdle()
            val seen = rule.onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString { it.text } to n.layoutInfo.density.fontScale }
            assertTrue("екран і панель", seen.any { it.first == "основа" } && seen.size >= 8)
            org.junit.Assert.assertEquals("завеликий шрифт: $seen", setOf(1.5f), seen.map { it.second }.toSet())
        } } finally { J.screen() }
    }

    /** «Коли зустрінемось?»: обидві межі часу тягнуться пальцем, і запитуємо саме про вибране. */
    @Test fun planSpanMoves() {
        var sent = ""
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { Box(Modifier.fillMaxSize()) { PlanSheet({}) { text, _ -> sent = text } } } } }) }
            rule.waitUntil("панель часу", 8_000) { rule.onAllNodesWithContentDescription(J.t("Проміжок часу")).fetchSemanticsNodes().isNotEmpty() }; rule.waitForIdle()
            rule.onAllNodesWithText(J.t("Завтра"))[0].performClick(); rule.onAllNodesWithText("12:00 – 22:00")[0].assertExists()
            val s = rule.onAllNodesWithContentDescription(J.t("Проміжок часу"))[0]
            s.performTouchInput { down(androidx.compose.ui.geometry.Offset(width * .9f, height / 2f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(-width * .02f, 0f), 16) }; up() }; rule.waitForIdle(); J.shot("plan_span")
            s.performTouchInput { down(androidx.compose.ui.geometry.Offset(width * .5f, height / 2f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(-width * .02f, 0f), 16) }; up() }; rule.waitForIdle()
            rule.onAllNodesWithText(J.t("Запитати"))[0].performClick(); rule.waitUntil("запитали", 5_000) { sent.isNotEmpty() }
        }
        val (a, b) = Regex("(\\d\\d):\\d\\d–(\\d\\d):\\d\\d").find(sent)!!.destructured.let { (x, y) -> x.toInt() to y.toInt() }
        assertTrue("межі не зрушились: $sent", a in 4..9 && b in 14..19)
    }
}
