package ua.dvoie.chat.journeys

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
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
import ua.dvoie.chat.ui.*

/** Екрани, яких не відкривав жоден тест (покриття 23.12.2026): кожен — звичайним і дуже великим шрифтом, із гортанням. Не падає й не порожній. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val gid = "g" + "2".repeat(32); private val left = "g" + "3".repeat(32)
    private val hasText = SemanticsMatcher("має текст") { SemanticsProperties.Text in it.config }

    @Test fun everyScreenOpens() {
        val people = listOf(Groups.Member("me", "Павло", "pavlo", role = "admin", label = "організатор"), Groups.Member("u1", "Оленка", "olenka", role = "owner"), Groups.Member("u2", "Дуже-Довге Ім'я Прізвище-Подвійне По Батькові", "long"), Groups.Member("u3", "", "only_nick"))
        val nc: (String, @Composable (NavController) -> Unit) -> Pair<String, @Composable (NavController) -> Unit> = { a, b -> a to b }
        val screens = listOf(
            nc("група") { GroupInfoScreen(it, gid) }, nc("група, з якої вийшли") { GroupInfoScreen(it, left) }, nc("нова група") { NewGroupScreen(it) }, nc("чат групи") { ChatScreen(it, gid) }, nc("чат групи, з якої вийшли") { ChatScreen(it, left) },
            nc("профіль співрозмовника") { PeerScreen(it, "a_b") }, nc("коди") { SecurityScreen(it) }, nc("печатка") { SealScreen(it) }, nc("бажання") { WishesScreen(it) }, nc("бажання чату") { WishesScreen(it, "a_b") }, nc("нотатки") { NotesScreen(it) },
            nc("непрослухане") { UnheardScreen(it, null) }, nc("вигляд") { AppearanceScreen(it) }, nc("пошук") { SearchScreen(it) }, nc("налаштування") { SettingsScreen(it) }, nc("код") { LockScreen() },
            nc("копії") { BackupSettings() }, nc("тихі години") { QuietSettings() }, nc("скарга") { ReportDialog("a_b", "peer", "Оксана") {} }, nc("блокування") { BlockAskDialog("peer", "Оксана") {} }, nc("капсула") { CapsuleDialog({}) {} }, nc("хто прочитав") { GroupReadDialog(gid, System.currentTimeMillis(), "none") {} },
            nc("моє посилання") { MyLinkSheet {} }, nc("повернути листування") { RestoreSheet {} }, nc("вибір чатів") { ChatsDialog("Переслати в…", "", onDismiss = {}) {} },
            nc("фон чату") { ua.dvoie.chat.ui.BackdropSheet("a_b") {} }, nc("виділити частину") { ua.dvoie.chat.ui.SelectSheet("Адреса: вулиця Шевченка, 12. Код домофона 4521. Приїжджай о сьомій!", {}) {} }, nc("удвох") { ua.dvoie.chat.ui.DuoSheet("a_b") {} },
        )
        val n = mutableStateOf(0); val scale = mutableStateOf(1f); val bad = ArrayList<String>()
        val wall = android.graphics.Bitmap.createBitmap(540, 1170, android.graphics.Bitmap.Config.ARGB_8888).also { b -> android.graphics.Canvas(b).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 540f, 1170f, 0xFFFFB347.toInt(), 0xFF3A7BD5.toInt(), android.graphics.Shader.TileMode.CLAMP) }) }
        runBlocking { ua.dvoie.chat.ui.Backdrop.set(inst.targetContext, "a_b", wall, 1, .2f) }   // є фото — панель не кидається відкривати галерею
        J.launchFake().use { sc ->
            runBlocking { val j = Groups.toJson(people); Repo.dao.upsertChat(Chat(gid, "", "Родина і друзі з дуже довгою назвою", "", null, "", kind = 1, members = j, role = "admin")); Repo.dao.upsertChat(Chat(left, "", "Колишня", "", null, "", kind = 1, members = j, role = "left")) }
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale.value)) { key(n.value, scale.value) { Box(Modifier.fillMaxSize()) { val nav = rememberNavController(); screens[n.value].second(nav) } } } } } }) }
            try { for (big in listOf(1f, 1.8f)) for (i in screens.indices) {
                val name = screens[i].first + if (big > 1) " · великий шрифт" else ""
                inst.runOnMainSync { n.value = i; scale.value = big }
                val ok = runCatching { rule.waitUntil(name, 6_000) { rule.onAllNodes(hasText).fetchSemanticsNodes().isNotEmpty() } }.isSuccess
                if (!ok) bad += name else { J.sh("input swipe 540 1700 540 500 180"); Thread.sleep(350); rule.waitForIdle(); J.shot("scr_${if (big > 1) "b" else "a"}_$i") }
            } } finally { runBlocking { Repo.dao.deleteChat(gid); Repo.dao.deleteChat(left) }; ua.dvoie.chat.ui.Backdrop.forget(inst.targetContext) }
        }
        assertTrue("порожні: $bad", bad.isEmpty())
    }
}
