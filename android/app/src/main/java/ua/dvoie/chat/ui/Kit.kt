package ua.dvoie.chat.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/*
 * Набір елементів Dvoie (05.12.2026): діалоги, кнопки, поля, нижні панелі — в одному стилі зі склом тем.
 * Замінює стандартні AlertDialog / TextButton / Button / OutlinedTextField / ModalBottomSheet по всьому застосунку:
 * пружні появи й натискання, вібровідгук, кольорове світіння, розмиття під діалогом (Android 12+).
 */

/** Стискання при натисканні (пружина) — для карток, рядків і кнопок. */
fun Modifier.pressScale(source: MutableInteractionSource, pressed: Float = 0.96f): Modifier = composed {
    val p by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (p) pressed else 1f, spring(dampingRatio = 0.55f, stiffness = 650f), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
}

/** Клік із пружним стисканням, вібровідгуком і хвилею кольору теми. */
fun Modifier.dvClickable(enabled: Boolean = true, pressed: Float = 0.97f, haptic: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val c = LocalChat.current
    this.pressScale(src, pressed).clickable(src, ripple(color = c.accent), enabled = enabled) {
        if (haptic) Haptic.tick(view)
        onClick()
    }
}

/** Текстова кнопка діалогів і рядків: пігулка, колір теми, підсвітка й стискання при натисканні. */
@Composable
fun DvTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = LocalChat.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val view = LocalView.current
    val tint = if (enabled) c.accent else c.secondary.copy(alpha = 0.45f)
    Row(
        modifier.pressScale(src, 0.93f).clip(CircleShape)
            .background(if (pressed) tint.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(src, ripple(color = tint), enabled = enabled) { Haptic.tick(view); onClick() }
            .defaultMinSize(minWidth = 64.dp, minHeight = 40.dp).padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            ProvideTextStyle(TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.2.sp)) { content() }
        }
    }
}

/**
 * Головна кнопка: градієнт акценту теми, блик по верхньому краю, кольорове світіння під кнопкою,
 * пружне стискання й вібровідгук. [danger] — червона (видалити, вийти).
 */
@Composable
fun DvButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false,
    shape: Shape = RoundedCornerShape(18.dp), content: @Composable RowScope.() -> Unit,
) {
    val c = LocalChat.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val base = if (danger) Color(0xFFE5484D) else c.accent
    val second = if (danger) Color(0xFFB4232A) else c.accent2
    val flat = c.layout != Layout.CLASSIC
    val on = if (danger) Color.White else if (flat) c.textOut else c.accentOut.takeIf { it != Color.Unspecified } ?: Color.White
    val glow = if (enabled) 14.dp else 0.dp
    val shape = if (flat) RoundedCornerShape(50) else shape
    Row(
        modifier.pressScale(src, 0.965f).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            // нові розкладки — суцільна пігулка кольору вихідних, без бліків і світіння
            .then(if (flat) Modifier.clip(shape).background(if (danger) androidx.compose.ui.graphics.SolidColor(base) else c.outBrush)
            else if (c.neon && !danger) Modifier.neonSurface(shape, c.outGradient, glow, 1.8.dp, inner = 0.22f)
            else Modifier.softShadow(shape, glow, base.copy(alpha = 0.45f)).clip(shape)
            .background(Brush.linearGradient(listOf(lerp(base, Color.White, 0.12f), base, second)))
            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.5f to Color.Transparent))
            .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent)), shape))
            .clickable(src, ripple(color = Color.White), enabled = enabled) { Haptic.tick(view); onClick() }
            .defaultMinSize(minHeight = 50.dp).padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides on) {
            ProvideTextStyle(TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.2.sp)) { content() }
        }
    }
}

/** Другорядна кнопка: скло з обідком, текст кольором теми. */
@Composable
fun DvGlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = LocalChat.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val flat = c.layout != Layout.CLASSIC
    val shape = if (flat) RoundedCornerShape(50) else RoundedCornerShape(18.dp)
    Row(
        modifier.pressScale(src, 0.965f).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .then(if (flat) Modifier.clip(shape).background(c.inputBar) else Modifier.glass(shape, strong = true, depth = 8.dp))
            .clickable(src, ripple(color = c.accent), enabled = enabled) { Haptic.tick(view); onClick() }
            .defaultMinSize(minHeight = 50.dp).padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (flat) c.text else c.accent) {
            ProvideTextStyle(TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp)) { content() }
        }
    }
}

/** Стиль із неоновими контурами («Сяйво»): кнопки, плитки, лічильники — темне скло з градієнтним обідком, що світиться. */
val ChatColors.neon: Boolean get() = neonUiOverride ?: (look?.outline == true)
/** Будова інтерфейсу стилю: «Люди», «Під пальцем», «Моменти» чи звична. */
val ChatColors.layout: Layout get() = look?.layout ?: Layout.CLASSIC
/** Вихідні бульбашки — неонові (темне скло з градієнтним обідком), а не заливка. */
val ChatColors.neonOut: Boolean get() = neonOutOverride ?: (look?.outline == true)
/** Радіус кутів бульбашок, dp. */
val ChatColors.bubbleCorner: Float get() = cornerOverride ?: look?.corner ?: 17f

/**
 * Неонова поверхня: світіння назовні, темне скло, ледь підсвічене зсередини кольорами обідка, і сам обідок-градієнт.
 * [glow] = 0 — без світіння (дрібні елементи в списках, щоб не «шуміло»).
 */
/** Темне скло під неоновим обідком — відтінку поточної теми (ставить [DvoieTheme]). */
object NeonFill { @Volatile var color = Color(0xF00C0F1C) }

/** Скло неонових поверхонь для палітри: основа теми, ледь світліша й підфарбована серединою градієнта. */
val ChatColors.neonFill: Color get() = look?.base?.let {
    androidx.compose.ui.graphics.lerp(androidx.compose.ui.graphics.lerp(it, Color.White, 0.03f), outGradient[outGradient.size / 2], 0.07f).copy(alpha = 0.94f)
} ?: Color(0xF00C0F1C)

fun Modifier.neonSurface(shape: Shape, colors: List<Color>, glow: Dp = 10.dp, stroke: Dp = 1.5.dp, fill: Color = NeonFill.color, inner: Float = 0.16f): Modifier =
    (if (glow > 0.dp) this.softShadow(shape, glow, colors[colors.size / 2].copy(alpha = 0.5f)) else this)
        .clip(shape).background(fill)
        .background(Brush.horizontalGradient(colors.map { it.copy(alpha = inner) }))
        .border(stroke, Brush.horizontalGradient(colors), shape)

/** Кольори перемикачів: увімкнений — колір теми; вимкнений має видиму доріжку й обідок навіть на чорному («Сяйво»). */
@Composable
fun dvSwitchColors(): androidx.compose.material3.SwitchColors {
    val c = LocalChat.current
    return androidx.compose.material3.SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = c.accent, checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = if (c.neon) Color(0xFFB9BECD) else Color.White,
        uncheckedTrackColor = if (c.neon) Color.White.copy(alpha = 0.08f) else c.divider,
        uncheckedBorderColor = if (c.neon) Color.White.copy(alpha = 0.22f) else Color.Transparent)
}

/** Заливка кольором бренду (кнопки, вибрані вкладки, значки); у «Сяйві» — неонова поверхня з обідком замість суцільного кольору. */
fun Modifier.brandFill(shape: Shape, c: ChatColors, glow: Dp = 0.dp): Modifier =
    if (c.neon) neonSurface(shape, c.outGradient, glow, 1.4.dp, inner = 0.24f) else clip(shape).background(c.brand)

/** Вибраний — [brandFill], інакше — [off]. */
fun Modifier.selFill(sel: Boolean, shape: Shape, c: ChatColors, off: Brush): Modifier =
    if (sel) brandFill(shape, c) else clip(shape).background(off)

/** Розмиття вікна під діалогом (Android 12+) і м'якше затемнення. */
@Composable
private fun DialogBlur() {
    val view = LocalView.current
    LaunchedEffect(Unit) {
        val w = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        w.setDimAmount(0.45f)
        if (Build.VERSION.SDK_INT >= 31) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.attributes = w.attributes.apply { blurBehindRadius = 40 }
        }
    }
}

/**
 * Діалог: скляна картка з обідком і глибокою тінню, пружна поява, розмиття під ним.
 * Ті самі параметри, що в AlertDialog (containerColor/shape — для сумісності; колір береться зі скла теми).
 */
@Composable
fun DvAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    shape: Shape = RoundedCornerShape(28.dp),
    properties: DialogProperties = DialogProperties(),
) {
    val c = LocalChat.current
    Dialog(onDismissRequest, DialogProperties(properties.dismissOnBackPress, properties.dismissOnClickOutside, usePlatformDefaultWidth = false)) {
        DialogBlur()
        val a = remember { Animatable(0f) }
        LaunchedEffect(Unit) { a.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
        CompositionLocalProvider(LocalHaze provides null) {
            Column(
                modifier.padding(horizontal = 26.dp).widthIn(max = 440.dp).fillMaxWidth()
                    .graphicsLayer {
                        val p = a.value
                        alpha = p.coerceIn(0f, 1f); scaleX = 0.9f + 0.1f * p; scaleY = 0.9f + 0.1f * p; translationY = (1f - p) * 24.dp.toPx()
                    }
                    .glass(shape, strong = true, depth = 28.dp, opaque = true)
                    // «Сяйво»: по верхньому краю — тонкий неоновий обідок, що тане донизу
                    .then(if (c.neon) Modifier.border(1.dp, Brush.verticalGradient(0f to c.accent.copy(alpha = 0.55f), 0.5f to Color.Transparent), shape) else Modifier)
                    .padding(start = 24.dp, end = 14.dp, top = 22.dp, bottom = 12.dp)
            ) {
                if (icon != null) Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp)) {
                    CompositionLocalProvider(LocalContentColor provides c.accent) { icon() }
                }
                if (title != null) Box(Modifier.padding(end = 10.dp, bottom = 10.dp)) {
                    CompositionLocalProvider(LocalContentColor provides c.text) {
                        ProvideTextStyle(TextStyle(fontSize = if (c.layout != Layout.CLASSIC) 23.sp else 21.sp, lineHeight = 27.sp, fontWeight = if (c.layout != Layout.CLASSIC) FontWeight.Bold else FontWeight.SemiBold,
                            color = c.text, fontFamily = if (c.layout != Layout.CLASSIC) LocalDisplayFont.current else null)) { title() }
                    }
                }
                if (text != null) Box(Modifier.weight(1f, fill = false).padding(end = 10.dp)) {
                    CompositionLocalProvider(LocalContentColor provides c.text) {
                        ProvideTextStyle(TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = c.secondary)) { text() }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    dismissButton?.invoke()
                    if (dismissButton != null) Spacer(Modifier.width(4.dp))
                    confirmButton()
                }
            }
        }
    }
}

/** Кольори полів: скляна підкладка, тонка рамка, при фокусі — рамка кольором теми. */
@Composable
private fun fieldColors(): androidx.compose.material3.TextFieldColors {
    val c = LocalChat.current
    val flat = c.layout != Layout.CLASSIC
    val fill = if (flat) c.inputBar else if (c.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.7f)
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.accent, unfocusedBorderColor = if (flat) Color.Transparent else c.divider, disabledBorderColor = c.divider.copy(alpha = 0.5f),
        errorBorderColor = Color(0xFFE5484D),
        focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill,
        cursorColor = c.accent, focusedTextColor = c.text, unfocusedTextColor = c.text,
        focusedLabelColor = c.accent, unfocusedLabelColor = c.secondary,
        focusedPlaceholderColor = c.secondary.copy(alpha = 0.75f), unfocusedPlaceholderColor = c.secondary.copy(alpha = 0.75f),
        focusedPrefixColor = c.secondary, unfocusedPrefixColor = c.secondary,
        focusedTrailingIconColor = c.secondary, unfocusedTrailingIconColor = c.secondary,
        selectionColors = androidx.compose.foundation.text.selection.TextSelectionColors(c.accent, c.accent.copy(alpha = 0.3f)),
    )
}

/** Світіння навколо поля у фокусі. */
private fun Modifier.focusGlow(source: MutableInteractionSource, shape: Shape): Modifier = composed {
    val c = LocalChat.current
    val f by source.collectIsFocusedAsState()
    val g by animateFloatAsState(if (f) 1f else 0f, spring(stiffness = 400f), label = "glow")
    this.softShadow(shape, 12.dp * g, c.accent.copy(alpha = 0.35f * g))
}

/** Поле вводу в стилі Dvoie (замість OutlinedTextField; ті самі параметри, що використовуються в застосунку). */
@Composable
fun DvField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null, isError: Boolean = false, visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val src = remember { MutableInteractionSource() }
    OutlinedTextField(value, onValueChange, modifier.focusGlow(src, shape), enabled = enabled, label = label, placeholder = placeholder,
        trailingIcon = trailingIcon, prefix = prefix, isError = isError, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines, minLines = minLines,
        interactionSource = src, shape = shape, colors = fieldColors(), textStyle = TextStyle(fontSize = 16.sp))
}

@Composable
fun DvField(
    value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null, isError: Boolean = false, visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false, maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val src = remember { MutableInteractionSource() }
    OutlinedTextField(value, onValueChange, modifier.focusGlow(src, shape), enabled = enabled, label = label, placeholder = placeholder,
        trailingIcon = trailingIcon, prefix = prefix, isError = isError, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine, maxLines = maxLines, minLines = minLines,
        interactionSource = src, shape = shape, colors = fieldColors(), textStyle = TextStyle(fontSize = 16.sp))
}

/** Нижня панель: скляна картка з великими кутами, сучасна ручка, м'яке затемнення. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DvSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalChat.current
    val flat = c.layout != Layout.CLASSIC
    val sheetShape = RoundedCornerShape(topStart = if (flat) 34.dp else 30.dp, topEnd = if (flat) 34.dp else 30.dp)
    ModalBottomSheet(
        onDismissRequest, sheetState = sheetState,
        // «Сяйво»: тонкий неоновий обідок по верхньому краю, що тане донизу
        modifier = if (c.neon) Modifier.border(1.dp, Brush.verticalGradient(0f to c.accent.copy(alpha = 0.85f), 1f to Color.Transparent, startY = 0f, endY = 220f), sheetShape) else Modifier,
        shape = sheetShape,
        containerColor = if (flat) c.card else Aurora.glassStrong(c).copy(alpha = 1f),
        scrimColor = Color.Black.copy(alpha = 0.42f),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 40.dp, height = 5.dp).clip(CircleShape)
                .background(if (c.neon) Brush.horizontalGradient(c.outGradient) else androidx.compose.ui.graphics.SolidColor(c.secondary.copy(alpha = 0.35f))))
        },
    ) {
        CompositionLocalProvider(LocalHaze provides null) {
            Column(Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}
