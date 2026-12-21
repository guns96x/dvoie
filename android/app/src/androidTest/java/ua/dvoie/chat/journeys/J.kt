package ua.dvoie.chat.journeys

import android.content.Intent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import ua.dvoie.chat.DebugDrawerActivity
import ua.dvoie.chat.L

/**
 * Спільне для журні-тестів (docs/TESTING.md → «QA»). Тексти шукаємо через L(), тож тести не залежать від мови емулятора.
 * Дані — тестові (`fake`, як для знімків): чат «Оксана» з кількома повідомленнями, у справжніх екранах застосунку (`real`).
 */
object J {
    const val WAIT = 10_000L

    fun launchFake(vararg extra: Pair<String, Any>): ActivityScenario<DebugDrawerActivity> {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val i = Intent(ctx, DebugDrawerActivity::class.java)
            .putExtra("fake", true).putExtra("real", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extra.forEach { (k, v) -> if (v is Boolean) i.putExtra(k, v) else i.putExtra(k, v.toString()) }
        return ActivityScenario.launch(i)
    }

    /** Дочекатися тексту (підрядок) на екрані й повернути перший такий вузол. */
    fun ComposeTestRule.waitText(s: String, timeout: Long = WAIT): SemanticsNodeInteraction {
        waitUntil(timeout) { onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodesWithText(s, substring = true)[0]
    }

    /** Дочекатися значка/кнопки з підписом (contentDescription). */
    fun ComposeTestRule.waitDesc(s: String, timeout: Long = WAIT): SemanticsNodeInteraction {
        waitUntil(timeout) { onAllNodesWithContentDescription(s).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodesWithContentDescription(s)[0]
    }

    fun ComposeTestRule.hasDesc(s: String) = onAllNodesWithContentDescription(s).fetchSemanticsNodes().isNotEmpty()

    fun t(uk: String) = L(uk)

    /** Знімок екрана, щоб глянути очима: /sdcard/Android/data/ua.dvoie.chat/files/shots/<name>.png. */
    fun shot(name: String) {
        val ins = InstrumentationRegistry.getInstrumentation()
        Thread.sleep(600)   // анімація панелі
        runCatching {
            val f = java.io.File(ins.targetContext.getExternalFilesDir("shots"), "$name.png")
            f.outputStream().use { ins.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
