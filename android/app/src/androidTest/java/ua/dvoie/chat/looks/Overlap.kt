package ua.dvoie.chat.looks

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.max
import kotlin.math.min

/**
 * Що лягло на текст: значок (разом зі своїм кружком) або інший напис поверх підпису в тій самій плитці чи рядку.
 * 25.12.2026 власник прислав знімок випущеної 2.23.2: «Коли зустрінемось?» лежало під власним значком — у кожного й за будь-якого шрифту,
 * а огляд вигляду шукав лише обрізане й бліде. Значків без опису в семантиці немає, тож ходимо самим деревом розкладки.
 */
object Overlap {
    private class Leaf(val name: String, val node: LayoutInfo, val r: Rect) { val up = generateSequence(node.parentInfo) { it.parentInfo }.toList() }
    private val dp = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
    private const val SMALL = 64f    // більше — це вже фото чи обкладинка: напис на них навмисний
    private const val TILE = 220f    // спільний предок вищий — різні шари екрана: список їде під шапкою, і це задумано

    fun find(rule: ComposeTestRule): List<String> {
        val all = rule.onAllNodes(SemanticsMatcher("усе") { true }, useUnmergedTree = true).fetchSemanticsNodes(false)
        val low = floor(); val texts = all.mapNotNull { text(rule, it) }.filter { it.r.center.y < low }; val icons = ArrayList<Leaf>()
        fun walk(n: LayoutInfo) { if (icon(n)) box(n)?.let { r -> icons += Leaf("значок", n, r) }; kids(n).forEach(::walk) }
        rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes(false).forEach { walk(it.layoutInfo) }
        return texts.flatMapIndexed { i, t -> (icons + texts.drop(i + 1)).mapNotNull { hit(t, it) } }.distinct()
    }

    /** Котрі з [labels] видно не цілком: «…» замість кінця слова або рядків більше, ніж вмістилося. */
    fun cut(rule: ComposeTestRule, labels: List<String>): List<String> = rule.onAllNodes(SemanticsMatcher("усе") { true }, useUnmergedTree = true).fetchSemanticsNodes(false).mapNotNull { n ->
        val t = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.takeIf { it in labels } ?: return@mapNotNull null; val res = ArrayList<TextLayoutResult>()
        runCatching { rule.runOnUiThread { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(res) } }
        t.takeIf { res.firstOrNull()?.let { l -> l.multiParagraph.didExceedMaxLines || (0 until l.lineCount).any { l.isLineEllipsized(it) } } == true }
    }

    /** Нижче — системні кнопки: під ними на старих Android ховається край згорнутої панелі смайлів, і цього ніхто не бачить. */
    private fun floor(): Float { var y = Float.MAX_VALUE; val ins = InstrumentationRegistry.getInstrumentation()
        ins.runOnMainSync { androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull()?.window?.decorView?.let { v ->
            y = v.height - (androidx.core.view.ViewCompat.getRootWindowInsets(v)?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0).toFloat() } }
        return y
    }

    @Suppress("UNCHECKED_CAST")
    private fun kids(n: LayoutInfo) = (kidsOf ?: n.javaClass.methods.first { it.name.startsWith("getChildren$") && it.parameterCount == 0 }.also { kidsOf = it }).invoke(n) as List<LayoutInfo>
    private var kidsOf: java.lang.reflect.Method? = null   // пошук методу на кожному вузлі дерева подвоював час тесту
    private fun has(n: LayoutInfo, what: String) = n.getModifierInfo().any { it.modifier.javaClass.simpleName == what }
    /** Сам малюнок або невеликий кружок чи плашка з малюнком усередині. */
    private fun icon(n: LayoutInfo) = max(n.width, n.height) <= SMALL * dp && (has(n, "PainterElement") || has(n, "BackgroundElement") && kids(n).any { has(it, "PainterElement") })
    private fun box(n: LayoutInfo) = n.takeIf { it.isAttached && it.isPlaced }?.coordinates?.boundsInWindow()?.takeIf { it.width > 2 && it.height > 2 }?.let { val e = min(it.width, it.height) * .06f; Rect(it.left + e, it.top + e, it.right - e, it.bottom - e) }

    /** Місце самих літер, а не всієї смуги, яку напис міг би зайняти. */
    private fun text(rule: ComposeTestRule, n: SemanticsNode): Leaf? {
        val t = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }?.takeIf { it.isNotBlank() } ?: return null
        val shown = n.boundsInWindow.takeIf { it.width > 2 && it.height > 2 } ?: return null; val res = ArrayList<TextLayoutResult>()
        runCatching { rule.runOnUiThread { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(res) } }
        val l = res.firstOrNull()?.takeIf { it.lineCount > 0 } ?: return null; val at = n.layoutInfo.coordinates.positionInWindow()
        val fs = l.layoutInput.density.run { l.layoutInput.style.fontSize.toPx() }.takeIf { it > 0 } ?: return null; val ls = 0 until l.lineCount
        // над і під літерами в рядка є запас: торкнутися ним — ще не накрити
        val ink = Rect(at.x + ls.minOf { l.getLineLeft(it) }, at.y + l.getLineTop(0) + fs * .22f, at.x + ls.maxOf { l.getLineRight(it) }, at.y + l.getLineBottom(l.lineCount - 1) - fs * .22f)
        return ink.intersect(shown).takeIf { it.width > 2 && it.height > 2 }?.let { Leaf("«${t.take(40)}»", n.layoutInfo, it) }
    }

    private fun hit(a: Leaf, b: Leaf): String? {
        val x = a.r.intersect(b.r); if (x.width <= 1 || x.height <= 1 || a.node === b.node || a.node in b.up || b.node in a.up) return null
        val home = a.up.firstOrNull { it in b.up } ?: return null; if (home.height > TILE * dp) return null
        val part = x.width * x.height / min(a.r.width * a.r.height, b.r.width * b.r.height)
        return if (part < .06f) null else "на напис ${a.name} ліг ${b.name} (${(part * 100).toInt()} %)"
    }
}
