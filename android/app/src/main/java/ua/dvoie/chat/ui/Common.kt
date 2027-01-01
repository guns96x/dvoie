package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Власна палітра Dvoie: м'який фіолетовий градієнт, світла й темна тема. */
data class ChatColors(
    val dark: Boolean,
    val header: Color,       // фон верхніх панелей
    val onHeader: Color,     // текст на них
    val bg: Color,           // базовий фон чату
    val wallpaper: List<Color>,
    val bubbleOut: Color,
    val outGradient: List<Color>,
    val bubbleIn: Color,
    val text: Color,
    val textOut: Color,
    val metaOut: Color,
    val metaIn: Color,
    val accent: Color,
    val accent2: Color,
    val accentOut: Color,    // акцент усередині вихідної бульбашки
    val secondary: Color,
    val divider: Color,
    val list: Color,         // фон екранів
    val card: Color,         // картки, поле вводу
    val inputBar: Color,
    val chip: Color,
    val online: Color,
    /** Оздоблення стилю (null — «Аврора»). */
    val look: Look? = null,
) {
    // кнопки — кольору власних бульбашок: вони темніші за акцент, і [onBrand] на них читається за будь-якого вибраного кольору ([Looks.apply])
    val brand get() = Brush.linearGradient(outGradient)
    /** Напис чи значок на [accent]: біле — поки воно читається; на світлому акценті темних стилів — темне. */
    val onAccent: Color by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (Ink.contrast(Color.White, listOf(accent)) >= Ink.TIME) Color.White
        else if (dark) androidx.compose.ui.graphics.lerp(look?.base ?: Color(0xFF1C1836), Color.Black, 0.25f) else Color.Black
    }
    /** Напис чи значок на [brand]. Не Color.White: у «Бурбоні», «Залізі» й «Тактичному» літери темні, у «Ночі» — тьмяно-червоні. */
    val onBrand get() = textOut
    /** Небезпечне й помилки: читається на картках і світлих, і темних стилів. */
    val danger get() = if (dark) Color(0xFFFF6B5E) else Color(0xFFB3261E)
    /** Застереження: янтарне на темному, коричневе на світлому (янтар на білій картці — контраст 2). */
    val warn get() = if (dark) Color(0xFFFFB13D) else Color(0xFF8F5600)
    /** Підкладка цитати у власній бульбашці: відсуває тло від літер. Біла плівка робила бузкове ще світлішим, і цитата читалась найгірше. */
    val quoteOut get() = Ink.away(textOut).copy(alpha = 0.22f)
    val outBrush get() = Brush.linearGradient(outGradient)
    /** Час і галочки на вихідній бульбашці — за її справжнім кольором ([Ink]). */
    val marks: Ink.Marks by lazy(LazyThreadSafetyMode.PUBLICATION) { Ink.marks(metaOut, marksBg) }
    /** Підписи ліворуч (тривалість, розмір файлу): там градієнт ще темний, тож колір — самого тексту. */
    val subOut get() = textOut.copy(alpha = 0.85f)
    /** Де вони стоять: унизу бульбашки, тобто від середини градієнта до його кінця. */
    val marksBg get() = listOf(androidx.compose.ui.graphics.lerp(outGradient.first(), outGradient.last(), 0.5f), outGradient.last())
    val wallBrush get() = Brush.verticalGradient(wallpaper)
    /** Підкладка під час і кнопки поверх фото, відео й кружечків: глибокий відтінок теми, а не чисто чорна. */
    // у світлій темі — насиченіше й щільніше: на світлому фоні напівпрозоре темне виглядає брудно-сірим
    val scrim get() = if (dark) androidx.compose.ui.graphics.lerp(Color.Black, outGradient.first(), 0.35f).copy(alpha = 0.6f)
        else androidx.compose.ui.graphics.lerp(Color.Black, outGradient.first(), 0.6f).copy(alpha = 0.78f)
    /**
     * Затемнення екрана за шторкою чату, нижньою панеллю й бічним меню: глибока тінь кольору самого тла, непрозора — силу дає [veilPower].
     * Одна холодна на всі теми робила кремовий «Папір» брудно-сірим (власник, 30.12.2026: «додати затемненню плавності та елегантності»).
     */
    val veil: Color by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val b = Aurora.base(this); val top = maxOf(b.red, b.green, b.blue, 0.004f)
        fun tone(v: Float) = Math.pow((v / top).toDouble(), if (dark) 2.0 else 6.0).toFloat() * (if (dark) 0.03f else 0.10f)   // той самий відтінок, лише густіший
        Color(tone(b.red), tone(b.green), tone(b.blue))
    }
    val veilPower get() = if (dark) 0.52f else 0.34f
}

val LightChat = ChatColors(
    dark = false,
    header = Color(0xFFF6F5FB), onHeader = Color(0xFF17162B),
    bg = Color(0xFFF1EFFA),
    wallpaper = listOf(Color(0xFFF3F0FF), Color(0xFFF7EEFB), Color(0xFFEAF2FF)),
    bubbleOut = Color(0xFF7B5CFF), outGradient = listOf(Color(0xFF7657F2), Color(0xFF9350E2)),   // білий текст — від 4,6 : 1
    bubbleIn = Color.White,
    text = Color(0xFF17162B), textOut = Color.White,
    metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFF615E80),
    accent = Color(0xFF6A47F5), accent2 = Color(0xFFB45BF2), accentOut = Color.White,
    secondary = Color(0xFF57547B), divider = Color(0xFFECEAF5),
    list = Color(0xFFF6F5FB), card = Color.White, inputBar = Color.White,
    chip = Color(0x261F1A4A), online = Color(0xFF2ECC71),
)

/** Темна тема — м'яка («сутінки»), а не чорна: приглушений графіт із фіолетовим відтінком. */
val DarkChat = ChatColors(
    dark = true,
    header = Color(0xFF221D41), onHeader = Color(0xFFF2F1FA),
    bg = Color(0xFF1C1836),
    wallpaper = listOf(Color(0xFF1F1A3D), Color(0xFF2A2250), Color(0xFF1B2140)),
    bubbleOut = Color(0xFF7A62F2), outGradient = listOf(Color(0xFF735AF0), Color(0xFF9054DC)),
    bubbleIn = Color(0x30FFFFFF),   // скляна вхідна бульбашка поверх «Аврори»
    text = Color(0xFFF2F1FA), textOut = Color.White,
    metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFFC0BED8),
    accent = Color(0xFF9D88FF), accent2 = Color(0xFFCB7CF7), accentOut = Color.White,
    secondary = Color(0xFFC3BFDD), divider = Color(0xFF3A3363),
    list = Color(0xFF1C1836), card = Color(0xFF29234D), inputBar = Color(0xFF29234D),
    chip = Color(0x40FFFFFF), online = Color(0xFF3DDC84),
)
val LocalChat = staticCompositionLocalOf { LightChat }

/** Onest — сучасний гротеск, створений із прицілом на кирилицю (Google Fonts, OFL). Змінна вага. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Onest = androidx.compose.ui.text.font.FontFamily(
    listOf(300, 400, 500, 600, 700, 800).map { w ->
        androidx.compose.ui.text.font.Font(
            ua.dvoie.chat.R.font.onest, FontWeight(w),
            variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w))
        )
    }
)

private fun androidx.compose.material3.Typography.withFont(f: androidx.compose.ui.text.font.FontFamily) = androidx.compose.material3.Typography(
    displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f), displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f), headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f), titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f, letterSpacing = 0.sp), bodyMedium = bodyMedium.copy(fontFamily = f, letterSpacing = 0.sp), bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f), labelSmall = labelSmall.copy(fontFamily = f),
)
private val DvoieType = androidx.compose.material3.Typography().withFont(Onest)
private val skinTypes = HashMap<Pair<androidx.compose.ui.text.font.FontFamily, androidx.compose.ui.text.font.FontFamily>, androidx.compose.material3.Typography>()

/** Шрифт великих заголовків стилю (назви екранів, ім'я в профілі). */
val LocalDisplayFont = staticCompositionLocalOf<androidx.compose.ui.text.font.FontFamily> { Onest }

/** Текст — читабельним шрифтом, заголовки — шрифтом стилю. */
private fun typeOf(body: androidx.compose.ui.text.font.FontFamily, display: androidx.compose.ui.text.font.FontFamily) =
    androidx.compose.material3.Typography().withFont(body).let { t ->
        t.copy(
            displayLarge = t.displayLarge.copy(fontFamily = display), displayMedium = t.displayMedium.copy(fontFamily = display),
            displaySmall = t.displaySmall.copy(fontFamily = display), headlineLarge = t.headlineLarge.copy(fontFamily = display),
            headlineMedium = t.headlineMedium.copy(fontFamily = display), headlineSmall = t.headlineSmall.copy(fontFamily = display),
            titleLarge = t.titleLarge.copy(fontFamily = display),
        )
    }

@Composable
fun DvoieTheme(content: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val skin = Skins.current.value
    val dark = skin.colors?.dark ?: when (Prefs.theme.intValue) { 1 -> false; 2 -> true; else -> sys }
    val base = skin.colors ?: if (dark) DarkChat else LightChat
    // Вибраний колір, фон і свої кольори — поверх будь-якого стилю (у кожного стилю вони свої, див. Looks.pk)
    val c = Looks.apply(base)
    val font = skin.font() ?: Onest
    val display = skin.display() ?: font
    val type = if (font == Onest && display == Onest) DvoieType else skinTypes.getOrPut(font to display) { typeOf(font, display) }
    val scheme = if (c.look != null) skinScheme(c) else if (dark) darkColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.list, surface = c.card,
        surfaceVariant = Color(0xFF332C5C), onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = c.onAccent,
        secondaryContainer = Color(0xFF3B3270), onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = Color(0xFFF2F1FA), inverseOnSurface = Color(0xFF17162B), error = c.danger,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.list, surface = c.card,
        surfaceVariant = Color(0xFFF0EEF8), onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = c.onAccent,
        secondaryContainer = Color(0xFFEDE8FF), onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = Color(0xFF2B2A3B), inverseOnSurface = Color(0xFFF2F1FA), error = c.danger,
    )
    // Значки статус-бару й навігації — за темою застосунку, а не системи (інакше білі значки на світлому фоні)
    val view = androidx.compose.ui.platform.LocalView.current
    val nights = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val darkIcons = !dark && nights.intValue == 0
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        var ctx = view.context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
        (ctx as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = darkIcons
                isAppearanceLightNavigationBars = darkIcons
            }
            // До Android 10 смугу з кнопками фарбує застосунок, а бібліотека бере для неї тему системи: у темних темах білі кнопки лежали на білому (31.12.2026)
            @Suppress("DEPRECATION") if (android.os.Build.VERSION.SDK_INT < 29) w.navigationBarColor = (if (nights.intValue > 0) Color.Black else c.list).copy(alpha = .86f).toArgb()
        }
        // До Android 9 система сама віддає фокус першому ж полю: повернули телефон у чаті — і вискакує клавіатура. Хай його бере порожня рамка довкола екрана
        if (android.os.Build.VERSION.SDK_INT < 28) (view.parent as? android.view.ViewGroup)?.run {
            isFocusableInTouchMode = true; descendantFocusability = android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS; importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    CompositionLocalProvider(LocalChat provides c, LocalChatBase provides base, LocalDisplayFont provides display, LocalNights provides nights) {
        // Текст без явного кольору завжди береться з палітри — більше ніякого «то білий, то чорний».
        // Кути діалогів, меню, панелей і полів — з тієї ж шкали, що й решта (Rd): усе «з одного тіста»
        val shapes = androidx.compose.material3.Shapes(extraSmall = Rd.s, small = Rd.s, medium = Rd.m, large = Rd.l, extraLarge = Rd.l)
        MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides c.text) { BesideBar({ if (nights.intValue > 0) Color.Black else c.list }, content) }
        }
    }
}

/**
 * Телефон боком і три системні кнопки: вони стоять збоку, і під ними лишались мікрофон, «Надіслати все», перемикачі (31.12.2026).
 * Від них відступає весь застосунок одразу, а смугу під кнопками зафарбовуємо. Жести чи телефон сторч — відступ нульовий.
 */
@Composable
private fun BesideBar(color: () -> Color, content: @Composable () -> Unit) {
    val bar = WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)
    Box(Modifier.fillMaxSize().drawBehind {
        val l = bar.getLeft(this, layoutDirection).toFloat(); val r = bar.getRight(this, layoutDirection).toFloat()
        if (l > 0f) drawRect(color(), size = Size(l, size.height)); if (r > 0f) drawRect(color(), Offset(size.width - r, 0f), Size(r, size.height))
    }.windowInsetsPadding(bar), propagateMinConstraints = true) { content() }
}

/** Схема Material для стилю: усе виводиться з його палітри (діалоги, меню, календар — у тон стилю). */
private fun skinScheme(c: ChatColors): androidx.compose.material3.ColorScheme {
    val onAcc = c.onAccent
    val variant = androidx.compose.ui.graphics.lerp(c.card, c.text, 0.08f)
    val secCont = androidx.compose.ui.graphics.lerp(c.card, c.accent, 0.3f)
    return if (c.dark) darkColorScheme(
        primary = c.accent, onPrimary = onAcc, background = c.list, surface = c.card,
        surfaceVariant = variant, onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, onPrimaryContainer = onAcc, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = onAcc,
        secondaryContainer = secCont, onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = c.text, inverseOnSurface = c.list, error = c.danger,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = onAcc, background = c.list, surface = c.card,
        surfaceVariant = variant, onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, onPrimaryContainer = onAcc, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = onAcc,
        secondaryContainer = secCont, onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = c.text, inverseOnSurface = c.list, error = c.danger,
    )
}

/** Скільки темних екранів зараз поверх світлої теми: поки є хоч один, годинник і значки системи — світлі. */
private val LocalNights = staticCompositionLocalOf<androidx.compose.runtime.MutableIntState?> { null }

/** Темний екран поверх світлої теми (вхід, код, дзвінок, перегляд фото): без цього годинник і заряд темні на темному. */
@Composable
internal fun NightBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    val own = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window   // вікно поверх екрана — значки там свої
    if (own != null) androidx.compose.runtime.SideEffect {
        androidx.core.view.WindowCompat.getInsetsController(own, view).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
    } else {
        val n = LocalNights.current
        androidx.compose.runtime.DisposableEffect(n) { n?.let { it.intValue++ }; onDispose { n?.let { it.intValue-- } } }
    }
}

private val avatarGradients = listOf(
    listOf(Color(0xFFFF8A80), Color(0xFFFF5E9C)),
    listOf(Color(0xFFFFB86B), Color(0xFFFF7A59)),
    listOf(Color(0xFF9D8BFF), Color(0xFF6C5CE7)),
    listOf(Color(0xFF6EE7A8), Color(0xFF2BB673)),
    listOf(Color(0xFF6FD6FF), Color(0xFF3A8DFF)),
    listOf(Color(0xFFF59BFF), Color(0xFFB45BF2)),
    listOf(Color(0xFFFFD86B), Color(0xFFFFA63D)),
)

/**
 * Розмір напису в рамці сталого розміру (шапка, нижня панель, вкладка, літери на обличчі): росте разом зі шрифтом телефона, але не більш як у [max] разів.
 * Без межі на шрифті 200 % напис обрізався рамкою — саме в тих, кому великі літери найпотрібніші.
 */
@Composable
internal fun spUpTo(size: Float, max: Float): androidx.compose.ui.unit.TextUnit = with(androidx.compose.ui.platform.LocalDensity.current) {
    val most = (size * max).dp
    if (size.sp.toDp() > most) most.toSp() else size.sp
}
/** Повідомлення — з вибраним розміром тексту ([Prefs.chatScale]); значки, поля й фото лишаються, які були. */
@Composable
internal fun ChatText(content: @Composable () -> Unit) {
    val k = Prefs.chatScale.floatValue; val d = androidx.compose.ui.platform.LocalDensity.current
    if (k == 1f) content() else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides remember(d.density, d.fontScale, k) { androidx.compose.ui.unit.Density(d.density, d.fontScale * k) }, content = content)
}
/** Підказка в однорядковому полі: довга — з «…», а не на два рядки, з яких видно півтора. [lines] — полю, що росте: там підказку видно цілою. */
@Composable
internal fun Hint(text: String, size: Float, color: Color, lines: Int = 1) = Text(text, color = color, fontSize = size.sp, lineHeight = (size * 1.35f).sp, maxLines = lines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
/** Найбільше збільшення інтерфейсу. Зі шрифтом телефона 180–200 % усе було забите: шапка й три чати на екран (власник, 30.12.2026: «гігантський шрифт, усе забите»). Текст розмов збільшують ще й окремо — [Prefs.chatScale]. */
internal const val FONT_MAX = 1.5f
/** Викликати в attachBaseContext кожного екрана: діалоги, меню й нижні панелі — окремі вікна, і розмір вони беруть саме звідти. Решту налаштувань телефона не чіпаємо. */
internal fun android.view.ContextThemeWrapper.calmFont(base: android.content.Context) {
    if (base.resources.configuration.fontScale > FONT_MAX) applyOverrideConfiguration(android.content.res.Configuration().apply { fontScale = FONT_MAX })
}
/** Шрифт телефона великий (від 140 %): рядки з кількох частин розкладаємо вниз, а не стискаємо. */
@Composable
internal fun bigFont(from: Float = 1.4f) = androidx.compose.ui.platform.LocalDensity.current.fontScale >= from

/** Перемикач — один на весь застосунок. [onChange] = null — дотик ловить увесь рядок ([androidx.compose.foundation.selection.toggleable]), тоді й місця довкола не треба. */
@Composable
internal fun OnOff(value: Boolean, onChange: ((Boolean) -> Unit)? = null) {
    val c = LocalChat.current
    val sw = @Composable {
        androidx.compose.material3.Switch(value, onChange, Modifier.graphicsLayer { scaleX = 0.82f; scaleY = 0.82f }, colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = c.onAccent, checkedTrackColor = c.accent, checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = c.secondary.copy(alpha = 0.32f), uncheckedBorderColor = c.secondary.copy(alpha = 0.5f)))
    }
    if (onChange != null) sw() else CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) { sw() }
}

/** Рядок веде далі або розкривається ([open] — уже розкрито). */
@Composable
internal fun More(open: Boolean? = null) {
    val turn = androidx.compose.animation.core.animateFloatAsState(if (open == true) 90f else 0f, label = "more")
    androidx.compose.material3.Icon(Lu.ChevronRight, null, tint = LocalChat.current.secondary.copy(alpha = 0.8f), modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = turn.value })
}
/** Одним рядком і цілком: не вміщується — дрібнішає від [size] до [least], і лише далі «…». */
@Composable
internal fun FitText(text: String, size: Float, least: Float, max: Float, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) = androidx.compose.foundation.text.BasicText(
    // рядок росте лише разом із літерами: інакше на шрифті 200 % підпис від'їжджав від свого значка
    text, modifier, style = if (style.lineHeight.isSp) style.copy(lineHeight = spUpTo(style.lineHeight.value, max)) else style, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = spUpTo(least, 1f), maxFontSize = spUpTo(size, max), stepSize = 0.5.sp))

/** Дві перші літери імені. Емодзі — це два знаки поспіль, і «перший» із них — пів значка: слова без літер пропускаємо, а саме емодзі показуємо цілим. */
fun initials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val first = { w: String -> String(Character.toChars(w.codePointAt(0))).uppercase() }
    return words.filter { it.first().isLetterOrDigit() }.take(2).ifEmpty { words.take(1) }.joinToString("", transform = first).ifEmpty { "?" }
}

@Composable
fun Avatar(name: String, photo: String?, seed: String, size: Dp, modifier: Modifier = Modifier, online: Boolean = false) {
    val c = LocalChat.current
    // У стилях (Бурбон, Папір, Тактичний…) яскраві «цукеркові» кольори випадали з палітри — приглушуємо їх
    // до тону стилю (колір своїх бульбашок), лишаючи відтінок, щоб люди відрізнялись. В «Аврорі» — як були.
    val g = remember(seed, c.look, c.bubbleOut) {
        val g0 = avatarGradients[Math.floorMod(seed.hashCode(), avatarGradients.size)]
        if (c.look == null) g0 else g0.map { androidx.compose.ui.graphics.lerp(c.bubbleOut, it, 0.38f) }
    }
    val letters = remember(name) { initials(name) }
    Box(modifier.size(size)) {
        Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) {
            if (name.isBlank()) androidx.compose.material3.Icon(Lu.User, null, tint = Color.White, modifier = Modifier.size(size * 0.5f))   // «?» читалось як помилка чи незнайомець
            else spUpTo(size.value * 0.36f, 1f).let { Text(letters, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = it, lineHeight = it, maxLines = 1, softWrap = false) }   // кружечок сталий — і літери теж
            if (!photo.isNullOrEmpty()) {
                AsyncImage(photo, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
            }
        }
        if (online) {
            val d = size * 0.28f
            Box(
                Modifier.align(Alignment.BottomEnd).size(d).clip(CircleShape).background(Aurora.base(c))
                    .padding(d * 0.16f).clip(CircleShape).background(c.online)
            )
        }
    }
}

// DateTimeFormatter — безпечний для кількох потоків (час рахують і UI, і сповіщення у фоні; SimpleDateFormat інколи плутав цифри)
private val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
/** Дати — мовою застосунку (раніше завжди українською: англомовний бачив «5 грудня», «сб»). */
private val fmts = HashMap<String, SimpleDateFormat>()
internal fun fmtDate(pattern: String, ts: Long): String = synchronized(fmts) {
    val lang = ua.dvoie.chat.I18n.lang
    fmts.getOrPut("$lang|$pattern") { SimpleDateFormat(pattern, Locale(lang)) }.format(Date(ts))
}

/** День посеред речення: «сьогодні», «5 грудня»; англійською назви місяців лишаються з великої («5 December»). */
fun dayLower(s: String): String = if (ua.dvoie.chat.I18n.lang == "uk") s.lowercase() else s.replaceFirstChar { it.lowercase() }

fun timeOf(ts: Long): String = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).format(hm)

/** Номер місцевої доби. Без календарів: про «той самий день» кожен рядок чату питає кілька разів, а календар — це десяток об'єктів щоразу. */
internal fun dayNo(ts: Long): Long = Math.floorDiv(ts + java.util.TimeZone.getDefault().getOffset(ts), 86_400_000L)
fun sameDay(a: Long, b: Long): Boolean = dayNo(a) == dayNo(b)

/**
 * Значення одного ключа зі спільної мапи (хто в мережі, хід завантаження…). Екран перебудовується, лише коли змінилось саме воно:
 * підписані на цілу мапу, усі бульбашки перемальовувались на кожен відсоток чужого файла.
 */
/** Екран не гасне, поки [on]: запис, рація, перегляд відео. Лічильник — причин буває кілька водночас, і перша, що скінчилась, не гасить екран решті. */
@Composable
internal fun KeepScreen(on: Boolean) {
    val v = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(v, on) {
        if (on) { keepers[v] = (keepers[v] ?: 0) + 1; v.keepScreenOn = true }
        onDispose { if (on) { val n = (keepers[v] ?: 1) - 1; if (n > 0) keepers[v] = n else { keepers.remove(v); v.keepScreenOn = false } } }
    }
}
private val keepers = java.util.WeakHashMap<android.view.View, Int>()

/**
 * Попросити дозвіл і не мовчати, якщо відмовили: [why] — навіщо він. Система вже не питає (відмовили двічі: відповідь приходить миттєво) —
 * відкриваємо налаштування застосунку. Раніше кнопка камери чи мікрофона після відмови просто нічого не робила.
 */
@Composable
internal fun rememberAsk(why: String, onOk: () -> Unit = {}): (List<String>) -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val at = remember { longArrayOf(0L) }
    val ok by androidx.compose.runtime.rememberUpdatedState(onOk); val say by androidx.compose.runtime.rememberUpdatedState(why)
    val l = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.isEmpty()) return@rememberLauncherForActivityResult   // запит перервали — це не відмова
        if (res.values.all { it }) { ok(); return@rememberLauncherForActivityResult }
        android.widget.Toast.makeText(ctx, say, android.widget.Toast.LENGTH_LONG).show()
        // система більше не питає — лише тоді в налаштування: швидке «ні» людини туди вести не має
        val never = (ctx as? android.app.Activity)?.let { a -> res.filterValues { !it }.keys.none { p -> androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(a, p) } } ?: true
        if (never && android.os.SystemClock.elapsedRealtime() - at[0] < 400) runCatching {
            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    return remember(l) { { p: List<String> -> at[0] = android.os.SystemClock.elapsedRealtime(); l.launch(p.toTypedArray()) } }
}

@Composable
internal fun <K, V> kotlinx.coroutines.flow.StateFlow<Map<K, V>>.at(key: K): V? =
    remember(this, key) { map { it[key] }.distinctUntilChanged() }.collectAsState(initial = value[key]).value

fun listTime(ts: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(ts, now) -> timeOf(ts)
        now - ts < 6 * 86_400_000L -> fmtDate("EE", ts)
        else -> fmtDate("d MMM", ts)
    }
}

fun dayLabel(ts: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(ts, now) -> L("Сьогодні")
        dayNo(ts) == dayNo(now) - 1 -> L("Вчора")   // не «24 години тому»: у добу переведення годинника це різне
        Calendar.getInstance().apply { timeInMillis = ts }.get(Calendar.YEAR) ==
            Calendar.getInstance().get(Calendar.YEAR) -> fmtDate("d MMMM", ts)
        else -> fmtDate("d MMMM yyyy", ts)
    }
}

fun lastSeenText(online: Boolean, lastSeen: Long): String = when {
    online -> L("у мережі")
    // без «був(ла)»: нейтрально щодо роду й коротше в шапці чату
    lastSeen == 0L -> L("давно не в мережі")
    sameDay(lastSeen, System.currentTimeMillis()) -> L("востаннє о {0}", timeOf(lastSeen))
    sameDay(lastSeen, System.currentTimeMillis() - 86_400_000L) -> L("востаннє вчора о {0}", timeOf(lastSeen))
    else -> L("востаннє {0}", fmtDate("d MMM", lastSeen))
}

fun durText(ms: Long): String {
    val s = ms / 1000
    return if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}

/** «1 повідомлення», «2 повідомлення», «5 повідомлень». */
internal fun plural(n: Long, one: String, few: String, many: String): String { val a = n % 10; val b = n % 100
    return "$n " + when { a == 1L && b != 11L -> one; a in 2..4 && b !in 12..14 -> few; else -> many } }

/** Десятковий дріб мовою застосунку: «2,37» українською, «2.37» англійською. */
internal fun decimal(v: Float, digits: Int = 2): String = String.format(Locale(ua.dvoie.chat.I18n.lang), "%.${digits}f", v)

fun sizeText(b: Long): String = when {
    b < 1024 -> L("{0} Б", b)
    b < 1024 * 1024 -> L("%.1f КБ").format(b / 1024f)
    b < 1L shl 30 -> L("%.1f МБ").format(b / 1048576f)
    else -> L("%.1f ГБ").format(b / 1073741824f)
}

/**
 * Безпечне «назад»: не прибирає останній екран (інакше — порожній фіолетовий екран)
 * і ігнорує повторне натискання, поки попередній екран ще анімується.
 */
fun androidx.navigation.NavController.back(): Boolean {
    val cur = currentBackStackEntry ?: return false
    if (previousBackStackEntry == null) return false
    if (cur.lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED) return false
    return popBackStack()
}
