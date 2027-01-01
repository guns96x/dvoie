package ua.dvoie.chat.looks

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.journeys.J
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Огляд вигляду: кожен стиль × головні екрани в поточних розмірі екрана й шрифті (їх ставить tools/shots/looks.sh).
 * Сама знаходить: текст, обрізаний без «…»; текст, на який лягло інше ([Overlap]); текст, що зливається з фоном; натискне, що стало нульовим. Знімки — для ока.
 * Не в пакеті journeys: у звичайну QA не входить (довго).
 */
@RunWith(AndroidJUnit4::class)
class LookTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val args = InstrumentationRegistry.getArguments()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun look() {
        val cfg = args.getString("cfg", "x")
        val skins = args.getString("skins", "aurora").split(','); val routes = args.getString("routes", "chats,chat/a_b,settings,appearance,security,notes,peer/a_b,search").split(',')
        val dir = File(ctx.getExternalFilesDir("looks"), cfg).apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "report.txt")
        for (s in skins) for (r in routes) {
            val name = "${s}_${r.replace('/', '-')}"
            val extra = if (r.startsWith("@")) arrayOf<Pair<String, Any>>("screen" to r.drop(1), "skin" to s) else arrayOf<Pair<String, Any>>("skin" to s, "start" to r)
            runCatching {
                J.launchFake(*extra).use { sc ->
                    settle(r); if (!drawn(sc)) out.appendText("$cfg $name: ЗБІЙ кадр не намалювався за 15 с\n")
                    // під навантаженням емулятор інколи знімка не віддає (null) — питаємо ще раз, а не губимо екран
                    fun snap() = (1..5).firstNotNullOf { InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: null.also { Thread.sleep(700) } }.copy(Bitmap.Config.ARGB_8888, false)
                    val bmp = snap()
                    File(dir, "$name.jpg").outputStream().use { o -> Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true).compress(Bitmap.CompressFormat.JPEG, 80, o) }
                    audit(::snap).distinct().forEach { x -> out.appendText("$cfg $name: $x\n") }
                }
            }.onFailure { out.appendText("$cfg $name: ЗБІЙ ${it.javaClass.simpleName} ${it.message?.take(120)}\n") }
        }
    }

    /** Екран відкрився й перестав мінятись: у двох знімках поспіль ті самі тексти. */
    private fun settle(route: String) {
        fun seen() = runCatching { rule.onAllNodes(SemanticsMatcher("усе") { true }, useUnmergedTree = true).fetchSemanticsNodes(false).joinToString { "${it.config.getOrNull(SemanticsProperties.Text)}${it.boundsInWindow}" } }.getOrDefault("")
        // годинник Compose у тесті йде лише тоді, коли його просувають: інакше перехід на екран і появи рядків завмирають
        fun tick(ms: Long) { Thread.sleep(ms); runCatching { rule.mainClock.advanceTimeBy(ms * 2) } }
        repeat(if (route == "chats") 2 else 4) { tick(400) }; var was = ""
        repeat(12) { val now = seen(); if (now.isNotEmpty() && now == was) { tick(300); return }; was = now; tick(350) }
    }

    /** Кадр із тим, що вже скомпоновано, справді на дисплеї: вперше «Теми й кольори» малювались на емуляторі секунди, і на знімку лишався попередній екран (30.12.2026). */
    private fun drawn(sc: androidx.test.core.app.ActivityScenario<*>): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 29) { Thread.sleep(1500); return true }
        val done = java.util.concurrent.CountDownLatch(1)
        sc.onActivity { a -> a.window.decorView.let { v -> v.viewTreeObserver.registerFrameCommitCallback { done.countDown() }; v.invalidate() } }
        return done.await(15, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun audit(snap: () -> Bitmap): List<String> {
        val bad = ArrayList<String>()
        val any = SemanticsMatcher("усе") { true }
        // екран ще міг рухатись: рахуємо лише те, що стоїть на місці, і за двома знімками
        val lies = Overlap.find(rule); val a = snap(); val nodes = rule.onAllNodes(any, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false); Thread.sleep(700)
        val z = snap(); val still = rule.onAllNodes(any, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = false).associate { it.id to it.boundsInWindow }
        bad += lies.filter { it in Overlap.find(rule) }; bad += Overlap.torn(rule)
        for (n in nodes) {
            if (still[n.id] != n.boundsInWindow) continue
            val b = n.boundsInWindow
            val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: n.config.getOrNull(SemanticsProperties.EditableText)?.text
            if (n.config.contains(SemanticsActions.OnClick) && (n.size.width == 0 || n.size.height == 0)) bad += "натискне нульового розміру: ${text ?: n.config.getOrNull(SemanticsProperties.ContentDescription)}"
            if (text.isNullOrBlank() || b.width < 4 || b.height < 4) continue
            val res = ArrayList<TextLayoutResult>()
            runCatching { rule.runOnUiThread { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(res) } }
            val l = res.firstOrNull() ?: continue
            val dots = (0 until l.lineCount).any { l.isLineEllipsized(it) }
            val fs = l.layoutInput.density.run { l.layoutInput.style.fontSize.toPx() }
            val cut = l.multiParagraph.height - l.size.height > fs * 0.35f || (0 until l.lineCount).any { l.getLineRight(it) - l.getLineLeft(it) > l.size.width + fs * 0.3f }
            if (cut && !dots) bad += "обрізано без «…»: «${text.take(40)}»"
            if (dots && l.lineCount == 1 && l.getLineEnd(0, visibleEnd = true) < min(4, text.length)) bad += "лишилось кілька літер: «${text.take(40)}»"
            if (l.layoutInput.softWrap && l.lineCount > 2 && text.length > 6 && l.size.width < l.layoutInput.style.fontSize.value * 3) bad += "стовпчик по літері: «${text.take(40)}»"
            val full = b.width >= n.size.width - 2 && b.height >= n.size.height - 2
            if (full) contrast(a, b)?.let { max(it, contrast(z, b) ?: 0.0) }?.let { if (it < 2.0) bad += "зливається з фоном (%.1f): «${text.take(40)}»".format(it) }
        }
        return bad
    }

    private fun contrast(bmp: Bitmap, r: Rect): Double? {
        val x0 = r.left.toInt().coerceIn(0, bmp.width - 1); val y0 = r.top.toInt().coerceIn(0, bmp.height - 1)
        val w = min(r.width.toInt(), bmp.width - x0); val h = min(r.height.toInt(), bmp.height - y0)
        if (w < 6 || h < 6) return null
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, x0, y0, w, h)
        val l = DoubleArray(px.size) { lum(px[it]) }; l.sort()
        val mid = l[l.size / 2]; val k = max(2, l.size / 100)   // літери — крайній 1 % яскравості з одного боку, фон — середина
        fun c(a: Double, b: Double) = (max(a, b) + 0.05) / (min(a, b) + 0.05)
        return max(c(l[k], mid), c(l[l.size - 1 - k], mid))
    }
    private fun lum(c: Int): Double { fun f(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * f(c shr 16 and 255) + 0.7152 * f(c shr 8 and 255) + 0.0722 * f(c and 255) }
}
