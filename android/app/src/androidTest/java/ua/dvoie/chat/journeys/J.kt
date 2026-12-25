package ua.dvoie.chat.journeys

import android.content.Intent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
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
        // у тестах Compose відкладене в LaunchedEffect інколи виконує потік тесту, а не головний, — і Toast там падав би («Can't toast on a thread…», 25.12.2026)
        if (android.os.Looper.myLooper() == null) android.os.Looper.prepare()
        val i = Intent(ctx, DebugDrawerActivity::class.java)
            .putExtra("fake", true).putExtra("real", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // «Миттєві сповіщення» вискакує за півтори секунди після найпершого запуску й накриває те, у що тест цілить (25.12.2026). Хто перевіряє саме вікно, каже "askbattery"
        ctx.getSharedPreferences("app", 0).edit().apply { if (extra.any { it.first == "askbattery" }) remove("battery_at").remove("battery_times").remove("battery_asked") else putLong("battery_at", System.currentTimeMillis()) }.commit()
        extra.forEach { (k, v) -> if (v is Boolean) i.putExtra(k, v) else i.putExtra(k, v.toString()) }
        return ActivityScenario.launch(i)
    }

    /** Команда оболонки, і саме до кінця: з `.close()` тест ішов далі, а система її ще не виконала (25.12.2026: дозвіл на віджет прийшов через 0,9 с). */
    fun sh(cmd: String) { InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }

    /** Шрифт і щільність усього телефона, як у його налаштуваннях: нижні панелі й діалоги живуть в окремих вікнах, і LocalDensity тесту до них не доходить —
     *  «великим шрифтом» їх не відкривав жоден тест (25.12.2026). Ставити до запуску екрана, наприкінці — без нічого. */
    fun screen(font: Float = 1f, dpi: Int = 0) { sh("settings put system font_scale $font"); sh(if (dpi == 0) "wm density reset" else "wm density $dpi"); Thread.sleep(700) }

    /** Мова застосунку на час тесту: емулятор англійський, а люди здебільшого читають українською, і слова там довші. "" — як у системі. */
    fun lang(code: String) { val c = InstrumentationRegistry.getInstrumentation().targetContext; c.getSharedPreferences("i18n", 0).edit().putString("lang", code).commit(); ua.dvoie.chat.I18n.init(c) }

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

    /** Натиснути, коли вже стоїть на місці: після набору клавіатура підкидає поле (на Android 8 — стрибком), і дотик влучав туди, де кнопка щойно була (25.12.2026). */
    fun ComposeTestRule.tapStill(desc: String) {
        fun at() = waitDesc(desc).fetchSemanticsNode().boundsInRoot
        Thread.sleep(700); var was = at(); for (i in 1..20) { Thread.sleep(250); waitForIdle(); val now = at(); if (now == was) break; was = now }
        waitDesc(desc).performClick()
    }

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
