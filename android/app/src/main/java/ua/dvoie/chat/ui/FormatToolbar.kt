package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.graphics.Rect as ARect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

/**
 * Системне меню виділення тексту (Копіювати / Вирізати / Вставити) + пункти форматування,
 * як у Telegram: одне меню, нічого не перекривається.
 */
class FormatToolbar(private val view: View, private val onFormat: (RichText.Kind) -> Unit) : TextToolbar {
    private var mode: ActionMode? = null
    private var rect = Rect.Zero
    private var onCopy: (() -> Unit)? = null
    private var onPaste: (() -> Unit)? = null
    private var onCut: (() -> Unit)? = null
    private var onSelectAll: (() -> Unit)? = null

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    private val formats = listOf(
        RichText.Kind.Spoiler to L("Спойлер"),
        RichText.Kind.Bold to L("Жирний"),
        RichText.Kind.Italic to L("Курсив"),
        RichText.Kind.Strike to L("Закреслений"),
        RichText.Kind.Mono to L("Моноширинний"),
    )

    private val callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean { fill(menu); return true }
        override fun onPrepareActionMode(m: ActionMode, menu: Menu): Boolean { menu.clear(); fill(menu); return true }
        override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                1 -> onCopy?.invoke()
                2 -> onPaste?.invoke()
                3 -> onCut?.invoke()
                4 -> onSelectAll?.invoke()
                else -> formats.getOrNull(item.itemId - 100)?.let { (k, _) -> Haptic.tick(view); onFormat(k) }
            }
            m.finish()
            return true
        }
        override fun onDestroyActionMode(m: ActionMode) { mode = null; status = TextToolbarStatus.Hidden }
        override fun onGetContentRect(m: ActionMode, v: View, out: ARect) {
            out.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    private fun fill(menu: Menu) {
        onCut?.let { menu.add(0, 3, 0, android.R.string.cut) }
        onCopy?.let { menu.add(0, 1, 1, android.R.string.copy) }
        onPaste?.let { menu.add(0, 2, 2, android.R.string.paste) }
        onSelectAll?.let { menu.add(0, 4, 3, android.R.string.selectAll) }
        // Форматування — лише коли є виділений текст.
        if (onCopy != null) formats.forEachIndexed { i, (_, title) -> menu.add(1, 100 + i, 10 + i, title) }
    }

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        this.rect = rect
        onCopy = onCopyRequested; onPaste = onPasteRequested; onCut = onCutRequested; onSelectAll = onSelectAllRequested
        val m = mode
        if (m == null) {
            status = TextToolbarStatus.Shown
            mode = view.startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            m.invalidate()
            m.invalidateContentRect()
        }
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        mode?.finish()
        mode = null
    }
}
