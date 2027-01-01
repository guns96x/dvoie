package ua.dvoie.chat.journeys

import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.AppIcon
import ua.dvoie.chat.ui.Shortcuts
import ua.dvoie.chat.ui.Skins

/** Ярлик людини на робочому столі (власник, 31.12.2026: після зміни теми він переставав працювати, а повторне додавання роняло застосунок). */
class ShortcutTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val key = Shortcuts.id("a_b")
    private fun mine() = ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED).firstOrNull { it.id == key }

    private fun waitFor(what: String, ms: Long = 12_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError(what); Thread.sleep(250) }
    }

    /** Вікно лаунчера «Додати на головний екран?» — натискаємо згоду. */
    private fun agree(): Boolean {
        val yes = Regex("(?i)^(add( to home screen| automatically)?|додати.*)$")
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? { n ?: return null
            if (yes.matches(n.text ?: "") && n.isClickable) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null }
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) { walk(ins.uiAutomation.rootInActiveWindow)?.let { return it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }; Thread.sleep(300) }
        return false
    }

    private fun skin(id: String) { ins.runOnMainSync { Skins.set(id) }; AppIcon.sync(ctx); Thread.sleep(3_000) }   // система переглядає ярлики трохи згодом

    @Test fun worksAfterThemeChange() {
        val was = Skins.current.value.id
        J.launchFake().use {
            try {
                skin("aurora")
                runBlocking { Shortcuts.publish(ctx, listOf(Repo.dao.chat("a_b")!!)) }
                if (mine() == null) { runBlocking { withContext(Dispatchers.Main) { Shortcuts.pin(ctx, "a_b") } }; assumeTrue("лаунчер не показав вікна", agree()); waitFor("ярлик не додався") { mine() != null } }
                for (s in listOf("paper", "iron", "aurora")) { skin(s); assertTrue("після теми $s ярлик вимкнено", mine()!!.isEnabled) }
                // зламане старою версією: лагодиться само, коли відкрили список чатів
                ShortcutManagerCompat.disableShortcuts(ctx, listOf(key), null)
                assertTrue(!mine()!!.isEnabled)
                runBlocking { Shortcuts.publish(ctx, listOf(Repo.dao.chat("a_b")!!)) }
                assertTrue("зламаний ярлик не ожив", mine()!!.isEnabled)
                // і додати вимкнений ще раз — не падіння
                ShortcutManagerCompat.disableShortcuts(ctx, listOf(key), null)
                runBlocking { withContext(Dispatchers.Main) { Shortcuts.pin(ctx, "a_b") } }
                assertTrue(mine()!!.isEnabled)
            } finally { ins.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); skin(was) }
        }
    }
}
