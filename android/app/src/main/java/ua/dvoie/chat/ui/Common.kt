package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
    /** «Збери свій стиль» ([Mix]): null — як у стилю. Неонові бульбашки / неонові кнопки й рамки / радіус бульбашок, dp. */
    val neonOutOverride: Boolean? = null,
    val neonUiOverride: Boolean? = null,
    val cornerOverride: Float? = null,
) {
    // у стилях кнопки — кольору вихідних бульбашок (вони темніші за акцент, білий текст на них читається)
    val brand get() = Brush.linearGradient(if (look != null) outGradient else listOf(accent, accent2))
    val outBrush get() = Brush.linearGradient(outGradient)
    val wallBrush get() = Brush.verticalGradient(wallpaper)
    /** Підкладка під час і кнопки поверх фото, відео й кружечків: глибокий відтінок теми, а не чисто чорна. */
    // у світлій темі — насиченіше й щільніше: на світлому фоні напівпрозоре темне виглядає брудно-сірим
    val scrim get() = if (dark) androidx.compose.ui.graphics.lerp(Color.Black, outGradient.first(), 0.35f).copy(alpha = 0.6f)
        else androidx.compose.ui.graphics.lerp(Color.Black, outGradient.first(), 0.6f).copy(alpha = 0.78f)
}

val LightChat = ChatColors(
    dark = false,
    header = Color(0xFFF6F5FB), onHeader = Color(0xFF17162B),
    bg = Color(0xFFF1EFFA),
    wallpaper = listOf(Color(0xFFF3F0FF), Color(0xFFF7EEFB), Color(0xFFEAF2FF)),
    bubbleOut = Color(0xFF7B5CFF), outGradient = listOf(Color(0xFF7C5CFF), Color(0xFFA25BF7)),
    bubbleIn = Color.White,
    text = Color(0xFF17162B), textOut = Color.White,
    metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFF6F6C8C),
    accent = Color(0xFF6A47F5), accent2 = Color(0xFFB45BF2), accentOut = Color.White,
    secondary = Color(0xFF66638A), divider = Color(0xFFECEAF5),
    list = Color(0xFFF6F5FB), card = Color.White, inputBar = Color.White,
    chip = Color(0x261F1A4A), online = Color(0xFF2ECC71),
)

/** Темна тема — м'яка («сутінки»), а не чорна: приглушений графіт із фіолетовим відтінком. */
val DarkChat = ChatColors(
    dark = true,
    header = Color(0xFF221D41), onHeader = Color(0xFFF2F1FA),
    bg = Color(0xFF1C1836),
    wallpaper = listOf(Color(0xFF1F1A3D), Color(0xFF2A2250), Color(0xFF1B2140)),
    bubbleOut = Color(0xFF7A62F2), outGradient = listOf(Color(0xFF735AF0), Color(0xFF9B5CEB)),
    bubbleIn = Color(0x30FFFFFF),   // скляна вхідна бульбашка поверх «Аврори»
    text = Color(0xFFF2F1FA), textOut = Color.White,
    metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFFB0AECB),
    accent = Color(0xFF9D88FF), accent2 = Color(0xFFCB7CF7), accentOut = Color.White,
    secondary = Color(0xFFAEA9CC), divider = Color(0xFF3A3363),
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
    // «Збери свій стиль»: бульбашки, кнопки, шрифт — з інших стилів (основа — фон і панелі вибраного)
    val mixed = Mix.apply(base)
    val c = Looks.apply(mixed)
    NeonFill.color = c.neonFill
    val font = Mix.font(skin) ?: Onest
    val display = Mix.display(skin) ?: font
    val type = if (font == Onest && display == Onest) DvoieType else skinTypes.getOrPut(font to display) { typeOf(font, display) }
    val scheme = if (c.look != null) skinScheme(c) else if (dark) darkColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.list, surface = c.card,
        surfaceVariant = Color(0xFF332C5C), onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = Color.White,
        secondaryContainer = Color(0xFF3B3270), onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = Color(0xFFF2F1FA), inverseOnSurface = Color(0xFF17162B),
    ) else lightColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.list, surface = c.card,
        surfaceVariant = Color(0xFFF0EEF8), onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = Color.White,
        secondaryContainer = Color(0xFFEDE8FF), onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = Color(0xFF2B2A3B), inverseOnSurface = Color(0xFFF2F1FA),
    )
    // Значки статус-бару й навігації — за темою застосунку, а не системи (інакше білі значки на світлому фоні)
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        var ctx = view.context
        while (ctx is android.content.ContextWrapper && ctx !is android.app.Activity) ctx = ctx.baseContext
        (ctx as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalChat provides c, LocalChatBase provides mixed, LocalDisplayFont provides display) {
        // Текст без явного кольору завжди береться з палітри — більше ніякого «то білий, то чорний».
        MaterialTheme(colorScheme = scheme, typography = type) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides c.text, content = content)
        }
    }
}

/** Схема Material для стилю: усе виводиться з його палітри (діалоги, меню, календар — у тон стилю). */
private fun skinScheme(c: ChatColors): androidx.compose.material3.ColorScheme {
    val onAcc = if (c.accent.luminance() > 0.5f) Color.Black else Color.White
    val variant = androidx.compose.ui.graphics.lerp(c.card, c.text, 0.08f)
    val secCont = androidx.compose.ui.graphics.lerp(c.card, c.accent, 0.3f)
    return if (c.dark) darkColorScheme(
        primary = c.accent, onPrimary = onAcc, background = c.list, surface = c.card,
        surfaceVariant = variant, onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, onPrimaryContainer = onAcc, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = onAcc,
        secondaryContainer = secCont, onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = c.text, inverseOnSurface = c.list, error = Color(0xFFFF6B5E),
    ) else lightColorScheme(
        primary = c.accent, onPrimary = onAcc, background = c.list, surface = c.card,
        surfaceVariant = variant, onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, onPrimaryContainer = onAcc, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = onAcc,
        secondaryContainer = secCont, onSecondaryContainer = c.text, surfaceTint = Color.Transparent,
        inverseSurface = c.text, inverseOnSurface = c.list,
    )
}

internal fun avatarGradient(seed: String): List<Color> = avatarGradients[abs(seed.hashCode()) % avatarGradients.size]

private val avatarGradients = listOf(
    listOf(Color(0xFFFF8A80), Color(0xFFFF5E9C)),
    listOf(Color(0xFFFFB86B), Color(0xFFFF7A59)),
    listOf(Color(0xFF9D8BFF), Color(0xFF6C5CE7)),
    listOf(Color(0xFF6EE7A8), Color(0xFF2BB673)),
    listOf(Color(0xFF6FD6FF), Color(0xFF3A8DFF)),
    listOf(Color(0xFFF59BFF), Color(0xFFB45BF2)),
    listOf(Color(0xFFFFD86B), Color(0xFFFFA63D)),
)

fun initials(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

@Composable
fun Avatar(name: String, photo: String?, seed: String, size: Dp, modifier: Modifier = Modifier, online: Boolean = false) {
    val g = avatarGradients[abs(seed.hashCode()) % avatarGradients.size]
    val c = LocalChat.current
    Box(modifier.size(size)) {
        // «Сяйво»: без фото — темне скло з кільцем кольорів людини і світлою літерою того ж кольору (суцільні кольорові кола на чорному «кричать»)
        val neon = c.neon && photo.isNullOrEmpty()
        Box(Modifier.size(size).clip(CircleShape).then(
            if (neon) Modifier.background(Color(0xFF10111A)).background(Brush.linearGradient(g.map { it.copy(alpha = 0.22f) }))
                .border((size.value / 28f).coerceIn(1.2f, 2.5f).dp, Brush.linearGradient(g), CircleShape)
            else Modifier.background(Brush.linearGradient(g))), contentAlignment = Alignment.Center) {
            // нові розкладки — як у макетах: одна літера шрифтом стилю, темна на теплому кольорі людини
            if (c.layout != Layout.CLASSIC) Text(initials(name).take(1), color = androidx.compose.ui.graphics.lerp(g.last(), Color.Black, 0.8f),
                fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.42f).sp, fontFamily = LocalDisplayFont.current)
            else Text(initials(name), color = if (neon) androidx.compose.ui.graphics.lerp(g.first(), Color.White, 0.45f) else Color.White,
                fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.36f).sp)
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

private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
private val dm = SimpleDateFormat("d MMM", Locale("uk"))
private val dmy = SimpleDateFormat("d MMMM yyyy", Locale("uk"))
private val dmFull = SimpleDateFormat("d MMMM", Locale("uk"))

fun timeOf(ts: Long): String = hm.format(Date(ts))

fun sameDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

fun listTime(ts: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(ts, now) -> timeOf(ts)
        now - ts < 6 * 86_400_000L -> SimpleDateFormat("EE", Locale("uk")).format(Date(ts))
        else -> dm.format(Date(ts))
    }
}

fun dayLabel(ts: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(ts, now) -> L("Сьогодні")
        sameDay(ts, now - 86_400_000L) -> L("Вчора")
        Calendar.getInstance().apply { timeInMillis = ts }.get(Calendar.YEAR) ==
            Calendar.getInstance().get(Calendar.YEAR) -> dmFull.format(Date(ts))
        else -> dmy.format(Date(ts))
    }
}

fun lastSeenText(online: Boolean, lastSeen: Long): String = when {
    online -> L("у мережі")
    lastSeen == 0L -> L("був(ла) давно")
    sameDay(lastSeen, System.currentTimeMillis()) -> L("був(ла) о {0}", timeOf(lastSeen))
    sameDay(lastSeen, System.currentTimeMillis() - 86_400_000L) -> L("був(ла) вчора о {0}", timeOf(lastSeen))
    else -> L("був(ла) {0}", dm.format(Date(lastSeen)))
}

fun durText(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

fun sizeText(b: Long): String = when {
    b < 1024 -> L("{0} Б", b)
    b < 1024 * 1024 -> L("%.1f КБ").format(b / 1024f)
    else -> L("%.1f МБ").format(b / 1048576f)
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
