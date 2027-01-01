package ua.dvoie.chat.journeys

import android.content.pm.ActivityInfo
import android.graphics.Color as Rgb
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.DebugDrawerActivity
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.crisp

/**
 * Краї екрана й старі Android (31.12.2026: перевірка живих краєвидів на Android 8 показала те, чого на новому не видно). Тут — що система домальовує й робить
 * сама: смуга з кнопками, клавіатура, збільшені контури. Дивитись варто й очима: shots/edge_*.
 */
@RunWith(AndroidJUnit4::class)
class EdgeTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun out(cmd: String) = inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString().trim() }
    private fun ActivityScenario<DebugDrawerActivity>.turn(o: Int) { onActivity { it.requestedOrientation = o }; Thread.sleep(2_500); rule.waitForIdle() }

    /** Кнопки системи видно в кожній темі. До Android 10 смугу під ними фарбує застосунок, і в темних темах вона була біла — під білими кнопками. */
    @Test fun systemButtonsAreSeen() {
        for ((theme, dark) in listOf(1 to false, 2 to true)) J.launchFake("skin" to "aurora", "theme" to theme).use { sc -> rule.waitText("Оксана"); J.shot("edge_bar_$theme"); sc.onActivity { a ->
            val w = a.window; assertEquals("кнопки не того кольору", !dark, WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars)
            @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 29) { val v = w.navigationBarColor; val l = Rgb.luminance(Rgb.rgb(Rgb.red(v), Rgb.green(v), Rgb.blue(v))); assertTrue("смуга під кнопками: яскравість $l, а тема ${if (dark) "темна" else "світла"}", if (dark) l < .2f else l > .6f) }
        } }
    }

    /** Телефон боком, три системні кнопки: вони збоку, і наші кнопки від них відступають. */
    @Test fun sideButtonsLeaveRoom() {
        val mode = out("settings get secure navigation_mode"); fun bar(n: String) { J.sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.$n"); Thread.sleep(1_500) }
        try { if (mode == "2") bar("threebutton")
            for ((name, o) in listOf("right" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "left" to ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE)) J.launchFake("skin" to "horizon", "start" to "chat/a_b").use { sc ->
                rule.waitDesc(t("Прикріпити")); sc.turn(o); var l = 0; var r = 0; var w = 0
                sc.onActivity { a -> val v = a.window.decorView; val i = ViewCompat.getRootWindowInsets(v)!!.getInsets(WindowInsetsCompat.Type.navigationBars()); w = v.width; l = i.left; r = w - i.right }
                J.shot("edge_side_$name"); assertTrue("збоку немає системних кнопок ($l..$r з $w) — перевіряти нічого", l > 0 || r < w)
                for (d in listOf("Назад", "Розгорнути", "Прикріпити", "Голосове")) rule.waitDesc(t(d)).fetchSemanticsNode().boundsInWindow.let { b -> assertTrue("«$d» під системними кнопками: ${b.left.toInt()}..${b.right.toInt()}, вільно $l..$r", b.left >= l - 1 && b.right <= r + 1) }
            } } finally { if (mode == "2") bar("gestural") }
    }

    /** Повернули телефон у чаті — клавіатура сама не вискакує (до Android 9 система віддавала фокус полю вводу). */
    @Test fun keyboardStaysHidden() = J.launchFake("start" to "chat/a_b").use { sc ->
        rule.waitDesc(t("Прикріпити")); sc.turn(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE); Thread.sleep(1_000); var up = true
        sc.onActivity { up = ViewCompat.getRootWindowInsets(it.window.decorView)!!.isVisible(WindowInsetsCompat.Type.ime()) }
        J.shot("edge_keyboard"); assertFalse("клавіатура вискочила сама", up)
    }

    /** Контур, збільшений полотном, чіткий на кожному Android: на 8 із нього виходив мутний прямокутник — зірки й повітряні кулі були квадратами. */
    @Test fun shapesStayCrisp() = J.launchFake().use { sc ->
        val z = 160f; val x0 = 300f; val x1 = 760f; val y0 = 900f
        sc.onActivity { it.setContent { Canvas(Modifier.fillMaxSize().background(Color.White)) { with(crisp()) {
            val arrow = Path().apply { moveTo(-1f, -1f); lineTo(0f, -.4f); lineTo(1f, -1f); lineTo(1f, 1f); lineTo(0f, .4f); lineTo(-1f, 1f); close() }   // увігнутий згори й знизу, як стрічка
            for ((x, brush) in listOf<Pair<Float, Brush?>>(x0 to null, x1 to Brush.verticalGradient(listOf(Color.Red, Color.Blue), -1f, 1f))) { withTransform({ translate(x, y0); scale(z, z, Offset.Zero) }) { if (brush == null) drawPath(arrow, Color.Black) else drawPath(arrow, brush) } }
        } } } }
        rule.waitForIdle(); Thread.sleep(800); J.shot("edge_shapes"); val b = inst.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false); fun at(x: Float, dx: Float, dy: Float) = b.getPixel((x + dx * z).toInt(), (y0 + dy * z).toInt())
        fun white(c: Int) = minOf(Rgb.red(c), Rgb.green(c), Rgb.blue(c)) > 245
        fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
        for (x in listOf(x0, x1)) for ((dx, dy) in listOf(0f to -.6f, 0f to .6f, -1.15f to 0f, 1.15f to 0f, 0f to -1.1f)) at(x, dx, dy).let { assertTrue("поза контуром ($dx, $dy) мало бути чисто: ${hex(it)}", white(it)) }
        for ((dx, dy) in listOf(0f to 0f, -.9f to -.7f, .9f to .7f)) at(x0, dx, dy).let { assertTrue("усередині ($dx, $dy) мало бути чорне: ${hex(it)}", maxOf(Rgb.red(it), Rgb.green(it), Rgb.blue(it)) < 12) }
        val top = at(x1, -.9f, -.75f); val low = at(x1, .9f, .75f); assertTrue("перелив не на місці: ${hex(top)} → ${hex(low)}", Rgb.red(top) > 190 && Rgb.blue(top) < 70 && Rgb.blue(low) > 190 && Rgb.red(low) < 70)
    }
}
