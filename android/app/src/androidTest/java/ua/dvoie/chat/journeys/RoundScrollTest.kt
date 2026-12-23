package ua.dvoie.chat.journeys

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.RoundPlayer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Кружечок грає, а чат гортають — навіть пальцем через сам кружечок: відтворення не відскакує назад; перемотка — лише за крапку.
 * Без правила Compose: воно веде кадри власним годинником, а тут екран має жити сам (дотики — системні).
 */
@RunWith(AndroidJUnit4::class)
class RoundScrollTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val dp = inst.targetContext.resources.displayMetrics.density
    private fun sh(cmd: String) { inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }
    private fun swipe(x: Int, y0: Int, y1: Int) = sh("input swipe $x $y0 $x $y1 150")
    private val st get() = RoundPlayer.state.value

    private fun until(what: String, ms: Long = 20_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { assertTrue("$what: $st", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    /** Елемент на екрані з таким підписом (чи описом) — найвищий із тих, що не під шапкою. Беремо із семантики Compose напряму: дерево доступності під живим відео зависає. */
    private fun find(label: String): Rect? {
        val out = ArrayList<Rect>()
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
                n.boundsInWindow.let { b -> if (b.height > 1f && b.top > 150 * dp) out += Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()) }
            n.children.forEach(::walk)
        }
        fun views(v: View) {
            if (v is RootForTest) walk(v.semanticsOwner.unmergedRootSemanticsNode)
            if (v is ViewGroup) for (k in 0 until v.childCount) views(v.getChildAt(k))
        }
        inst.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).forEach { views(it.window.decorView) }
        }
        return out.minByOrNull { it.top }
    }
    private fun wait(label: String): Rect { var r: Rect? = null; until("немає «$label»") { r = find(label); r != null }; return r!! }

    /** Те саме, але вже стоїть на місці: рядок чату саме переїжджає вгору списку, і дотик на старе місце влучив би в сусідній. */
    private fun still(label: String): Rect { var r = wait(label); while (true) { Thread.sleep(250); val n = wait(label); if (n == r) return r; r = n } }

    /** Відкрити чат із кружечками й запустити верхній; повертає його місце. */
    private fun playing(body: (Rect) -> Unit) { J.launchFake("long" to true, "roundtest" to true).use {
        // кружечки — найновіші: інші тести лишають у чаті свої повідомлення, а «EX4» — узагалі не відео
        fun msg(id: String) = runBlocking { Repo.dao.msg(id) }
        until("немає тестових кружечків") { msg("RT1") != null && msg("RT2") != null }
        val now = System.currentTimeMillis()
        runBlocking { Repo.dao.update(msg("RT1")!!.copy(ts = now)); Repo.dao.update(msg("RT2")!!.copy(ts = now + 1)) }
        still("Оксана").let { sh("input tap ${it.centerX()} ${it.centerY()}") }
        wait(L("Кружечок")); Thread.sleep(1_500)
        val b = wait(L("Кружечок"))
        sh("input tap ${b.centerX()} ${b.centerY()}")
        until("не грає") { st.posMs > 200 }
        try { body(b) } finally { inst.runOnMainSync { RoundPlayer.stop() } }
    } }

    @Test fun keepsPlayingWhileScrolling() = playing { b ->
        val x = b.centerX(); val y = b.centerY()
        var id = st.id; var pos = 0L; var n = 0; var back: String? = null
        val run = AtomicBoolean(true)
        val watch = kotlin.concurrent.thread {
            while (run.get()) {
                val s = st
                if (s.id != null) { if (s.id == id && s.posMs < pos - 60) back = "$pos → ${s.posMs}"; id = s.id; pos = s.posMs; n++ }
                Thread.sleep(20)
            }
        }
        // пальцем через сам кружечок: він виїжджає з екрана й повертається
        swipe(x, y, y + (330 * dp).toInt()); swipe(x, y + (150 * dp).toInt(), y - (330 * dp).toInt())
        Thread.sleep(500)
        run.set(false); watch.join()
        assertTrue("мало замірів: $n", n > 10)
        assertTrue("відскочило назад: $back", back == null)
    }

    @Test fun seekByTheDot() = playing { b ->
        val x = b.centerX(); val y = b.centerY(); val r = b.width() / 2 - 4 * dp
        // пауза на чверті: крапка — праворуч; тягнемо її вниз, до половини
        inst.runOnMainSync { RoundPlayer.toggle(); RoundPlayer.seek(0.25f) }
        until("не став на чверть") { !st.playing && st.progress in 0.2f..0.3f }
        Thread.sleep(800)
        sh("input motionevent DOWN ${(x + r).toInt()} $y")
        for (k in 1..3) { val a = Math.toRadians(k * 30.0); sh("input motionevent MOVE ${(x + r * Math.cos(a)).toInt()} ${(y + r * Math.sin(a)).toInt()}") }
        sh("input motionevent UP $x ${(y + r).toInt()}")
        until("крапка не перемотала") { st.progress in 0.45f..0.55f }
    }

    /** Згорнули застосунок — рухоме (плями тла, беззвучні кружечки) спить і не їсть батарею; повернулись — рухається. */
    @Test fun sleepsInBackground() = J.launchFake().use { s ->
        until("не прокинулось") { ua.dvoie.chat.ui.Awake.on.value }
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        until("не заснуло") { !ua.dvoie.chat.ui.Awake.on.value }
        s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        until("не прокинулось знову") { ua.dvoie.chat.ui.Awake.on.value }
    }

    /** Голосове утриманням: пішло те, що сказали; короткий дотик і рух убік — нічого; два записи поспіль — два різні файли. */
    @Test fun holdToRecord() {
        inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName, android.Manifest.permission.RECORD_AUDIO)
        inst.targetContext.getSharedPreferences("ui", 0).edit().putBoolean("videoMode", false).commit()   // кнопка пам'ятає режим
        val began = System.currentTimeMillis()
        fun mine() = runBlocking { Repo.dao.lastIn("a_b", 30) }.filter { it.fromMe && it.type == "voice" && it.ts >= began }
        J.launchFake().use {
            still("Оксана").let { sh("input tap ${it.centerX()} ${it.centerY()}") }
            wait(L("Прикріпити")); Thread.sleep(1_500)
            val dm = inst.targetContext.resources.displayMetrics
            val y = wait(L("Прикріпити")).centerY(); val x = (dm.widthPixels - 37 * dp).toInt()
            fun hold(ms: Int, dx: Int = 0) { sh("input swipe $x $y ${x + dx} $y $ms"); Thread.sleep(700) }
            try {
                // відлік іде від увімкненого мікрофона, а на емуляторі без звуку він вмикається до секунди — тож утримуємо із запасом
                hold(3_000); until("голосове не пішло") { mine().size == 1 }
                hold(3_000); until("друге голосове не пішло") { mine().size == 2 }
                hold(450)
                hold(3_000, -600)
                val all = mine()
                assertEquals("скасоване надіслано", 2, all.size)
                assertEquals("той самий файл двічі", 2, all.mapNotNull { it.localPath }.toSet().size)
                all.forEach { m ->
                    assertTrue("файл порожній", java.io.File(m.localPath!!).length() > 500)
                    assertTrue("тривалість ${m.durationMs}", (m.durationMs ?: 0) in 900..4_100)
                }
            } finally { runBlocking { mine().forEach { Repo.dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }
}
