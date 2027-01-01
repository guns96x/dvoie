package ua.dvoie.chat.journeys

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Backup
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitText

/** Резервні копії не мовчать, коли не робляться (25.12.2026, знімок власника: «Google Drive API не ввімкнено в проєкті», а поруч — «Остання копія: сьогодні»). */
@RunWith(AndroidJUnit4::class)
class CopiesTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val now = System.currentTimeMillis(); private val day = 86_400_000L
    private val sp = ctx.getSharedPreferences("backup", 0); private val app = ctx.getSharedPreferences("app", 0); private val was = HashMap<String, Any?>()
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + J.WAIT; while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) } }
    private fun has(s: String) = rule.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Before fun before() { was.putAll(sp.all); sp.edit().clear().commit(); app.edit().remove("stuck_card").putLong("backup_card", now).commit()
        ins.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = false } }   // поки висить «Що нового», картка про копії чекає
    @After fun after() { ins.runOnMainSync { Backup.setDest(ctx, Backup.Dest.NONE) }
        sp.edit().clear().apply { was.forEach { (k, v) -> when (v) { is String -> putString(k, v); is Int -> putInt(k, v); is Long -> putLong(k, v); is Boolean -> putBoolean(k, v) } } }.commit() }

    /** Під'єднали сховище, яке нас не пускає: кажемо одразу, а не після нічної копії, що не вдалась. */
    @Test fun refusalIsSeenAtOnce() {
        Backup.setFolder(ctx, "content://ua.dvoie.nosuch/tree/y", "Папка"); ins.runOnMainSync { Backup.connected(ctx, Backup.Dest.FOLDER) }
        until("сховище відмовило, а застосунок мовчить") { Backup.lastError(ctx) != null }
        assertTrue(Backup.summary(), t("остання спроба не вдалась") in Backup.summary() || !Backup.hasPassword(ctx))
        J.launchFake("start" to "settings/backup").use { rule.waitText(t("Остання спроба не вдалась: {0}").substringBefore("{")).performScrollTo(); J.shot("copy_refused") }
    }

    /** Остання копія лежить у попередньому сховищі — так і написано; і скільки місця займуть усі разом. */
    @Test fun lastCopySaysWhere() {
        ins.runOnMainSync { Backup.setDest(ctx, Backup.Dest.FOLDER) }; sp.edit().putString("key", "x").putLong("last", now - 3_600_000).putLong("lastSize", 1_200_000_000L).putInt("keep", 10).commit()
        ins.runOnMainSync { Backup.setDest(ctx, Backup.Dest.GDRIVE) }; assertEquals(Backup.Dest.FOLDER, Backup.lastPlace(ctx))
        assertFalse("у новому сховищі копій ще немає: ${Backup.summary()}", t(" · остання {0}").substringBefore("{").trim() in Backup.summary())
        J.launchFake("start" to "settings/backup").use {
            rule.waitText(ua.dvoie.chat.L("«{0}»", Backup.Dest.FOLDER.title)); rule.waitText(t("Разом займуть близько {0}").substringBefore("{")).performScrollTo(); J.shot("copy_where")
        }
    }

    /** Копії не йдуть кілька днів — про це каже список чатів, а не лише екран копій; «Пізніше» — на три дні. */
    @Test fun stuckIsSaidInTheList() {
        sp.edit().putString("dest", "gdrive").putString("key", "x").putInt("schedule", 1).putLong("last", now - 5 * day).putString("lastErr", "Сховище відмовило в доступі").commit()
        assertEquals("Сховище відмовило в доступі", Backup.stuck(ctx)); assertNull("учорашня невдача — ще не привід лякати", Backup.stuck(ctx, now - 3 * day))
        J.launchFake().use {
            rule.waitText(t("Резервна копія не робиться")); assertTrue("чому", has("Сховище відмовило в доступі")); J.shot("copy_stuck")
            rule.waitText(t("Відкрити копії")).performClick(); rule.waitText(t("Створити копію зараз"))
        }
        J.launchFake().use { rule.waitText("Оксана"); rule.waitForIdle(); assertFalse("щойно бачили — і знову", has(t("Резервна копія не робиться"))) }
    }
}
