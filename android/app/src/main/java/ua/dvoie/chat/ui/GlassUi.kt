package ua.dvoie.chat.ui
// guard-file:material тут самі скляні обгортки над Material

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Свої діалоги, меню й нижні панелі замість стандартних Material: те саме скло, рамка, кути й кольори стилю,
 * що й на решті екранів (docs/UI.md). Параметри — як у Material (AlertDialog / DropdownMenu / ModalBottomSheet),
 * тож заміна — одним словом. Новий діалог → GlassDialog, меню → GlassMenu, панель → GlassSheet.
 */

/** Рамка скла для меню й панелей (у стилі — його лінія, інакше ледь помітна). */
@Composable
private fun glassBorder(): BorderStroke {
    val c = LocalChat.current
    return BorderStroke(0.8.dp, c.look?.glassLine ?: if (c.dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f))
}

/**
 * Діалоги й панелі — окремі вікна НАД екраном коду: без цього після автоблокування меню чи підглядання чату лишалось видимим і натискалось.
 * Ховаємо саме вікно, а не вміст: недописане в ньому не губиться й повертається після коду.
 */
@Composable
internal fun HideWhenLocked() {
    val v = androidx.compose.ui.platform.LocalView.current   // у діалозі постачальник вікна — сам LocalView, у нижній панелі — його батько
    val w = (v as? androidx.compose.ui.window.DialogWindowProvider ?: v.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return
    val locked = AppLock.covered
    val dim = androidx.compose.runtime.remember { w.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND }
    androidx.compose.runtime.DisposableEffect(locked) {
        val off = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (locked) { w.addFlags(off); w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND); w.decorView.visibility = android.view.View.INVISIBLE }
        else if (w.decorView.visibility != android.view.View.VISIBLE) { w.clearFlags(off); w.addFlags(dim); w.decorView.visibility = android.view.View.VISIBLE }
        onDispose { }
    }
}

/** Діалог у склі стилю. containerColor лишено для сумісності з викликами AlertDialog — фон завжди скло стилю. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    properties: DialogProperties = DialogProperties(),
    /** Довгий текст, великий шрифт чи малий екран: вміст гортається, а кнопки лишаються на місці. false — усередині вже є свій список, що гортається. */
    scroll: Boolean = true,
) {
    val c = LocalChat.current
    Dialog(onDismissRequest, properties) {
        HideWhenLocked()
        // Діалог — окреме вікно: розмиття Haze з-під нього не дістане, тож скло тут суцільне (opaque)
        CompositionLocalProvider(LocalHaze provides null) {
            Column(
                modifier.widthIn(min = 280.dp, max = 560.dp)
                    .background(c.card, Rd.l)
                    .glass(Rd.l, strong = true, depth = 24.dp, opaque = true)
                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 18.dp)
            ) {
                if (icon != null) {
                    CompositionLocalProvider(LocalContentColor provides c.accent) {
                        Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)) { icon() }
                    }
                }
                if (title != null) {
                    ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)) {
                        Box(Modifier.align(if (icon != null) Alignment.CenterHorizontally else Alignment.Start).padding(bottom = 14.dp)) { title() }
                    }
                }
                if (text != null) {
                    CompositionLocalProvider(LocalContentColor provides c.secondary) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = c.secondary, fontSize = 15.sp, lineHeight = 21.sp)) {
                            Box(Modifier.weight(1f, fill = false).then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(bottom = 18.dp)) { text() }
                        }
                    }
                }
                CompositionLocalProvider(LocalContentColor provides c.accent) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

/** Спливне меню в склі стилю (як «Ще» в шапці чату): заокруглене, з рамкою й м'якою тінню. */
@Composable
fun GlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalChat.current
    DropdownMenu(
        expanded && !AppLock.covered, onDismissRequest, modifier, offset = offset,
        shape = Rd.l, containerColor = c.card, tonalElevation = 0.dp, shadowElevation = 18.dp, border = glassBorder(),
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, color = c.text)) { content() }
    }
}

/** Нижня панель у тонах стилю: заокруглений верх, рамка скла, тонкий «язичок» замість сірої смужки. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    /** Вміст може не вміститись (малий екран, великий шрифт, телефон боком) — тоді він гортається, а не ховає нижні пункти. Не для вмісту з власним списком без висоти. */
    scroll: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalChat.current
    val top = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ModalBottomSheet(
        onDismissRequest, modifier, sheetState = sheetState, shape = top,
        containerColor = c.card, tonalElevation = 0.dp, scrimColor = c.veil.copy(alpha = c.veilPower),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(50))
                .background(c.secondary.copy(alpha = 0.35f)))
        },
    ) {
        HideWhenLocked()
        if (scroll) Column(Modifier.verticalScroll(rememberScrollState())) { content() } else content()
    }
}

/** Заголовок нижньої панелі — однаковий скрізь: 20 sp, ліворуч. (Посередині — лише там, де вся панель стоїть по центру: QR-код, фото.) */
@Composable
internal fun SheetTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, color = LocalChat.current.text, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
