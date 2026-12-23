package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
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
    // у стилях кнопки — кольору вихідних бульбашок (вони темніші за акцент, білий текст на них читається)
    val brand get() = Brush.linearGradient(if (look != null) outGradient else listOf(accent, accent2))
    /** Напис чи значок на [accent]: у темних стилях акцент світлий, біле на ньому не читається. */
    val onAccent get() = if (accent.luminance() > 0.24f) androidx.compose.ui.graphics.lerp(look?.base ?: Color(0xFF1C1836), Color.Black, 0.25f).let { if (dark) it else Color.Black } else Color.White
    /** Напис чи значок на [brand]. */
    val onBrand get() = if (look != null) textOut else onAccent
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
}

val LightChat = ChatColors(
    dark = false,
    header = Color(0xFFF6F5FB), onHeader = Color(0xFF17162B),
    bg = Color(0xFFF1EFFA),
    wallpaper = listOf(Color(0xFFF3F0FF), Color(0xFFF7EEFB), Color(0xFFEAF2FF)),
    bubbleOut = Color(0xFF7B5CFF), outGradient = listOf(Color(0xFF7C5CFF), Color(0xFFA25BF7)),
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
    bubbleOut = Color(0xFF7A62F2), outGradient = listOf(Color(0xFF735AF0), Color(0xFF9B5CEB)),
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
        inverseSurface = Color(0xFFF2F1FA), inverseOnSurface = Color(0xFF17162B),
    ) else lightColorScheme(
        primary = c.accent, onPrimary = c.onAccent, background = c.list, surface = c.card,
        surfaceVariant = Color(0xFFF0EEF8), onSurface = c.text, onBackground = c.text,
        secondary = c.secondary, primaryContainer = c.accent, surfaceContainerLow = c.card,
        surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card, surfaceContainerLowest = c.list,
        onSurfaceVariant = c.secondary, outline = c.secondary, outlineVariant = c.divider, onSecondary = c.onAccent,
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
    CompositionLocalProvider(LocalChat provides c, LocalChatBase provides base, LocalDisplayFont provides display) {
        // Текст без явного кольору завжди береться з палітри — більше ніякого «то білий, то чорний».
        // Кути діалогів, меню, панелей і полів — з тієї ж шкали, що й решта (Rd): усе «з одного тіста»
        val shapes = androidx.compose.material3.Shapes(extraSmall = Rd.s, small = Rd.s, medium = Rd.m, large = Rd.l, extraLarge = Rd.l)
        MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides c.text, content = content)
        }
    }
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
    val c = LocalChat.current
    // У стилях (Бурбон, Папір, Тактичний…) яскраві «цукеркові» кольори випадали з палітри — приглушуємо їх
    // до тону стилю (колір своїх бульбашок), лишаючи відтінок, щоб люди відрізнялись. В «Аврорі» — як були.
    val g0 = avatarGradients[Math.floorMod(seed.hashCode(), avatarGradients.size)]
    val g = if (c.look == null) g0 else g0.map { androidx.compose.ui.graphics.lerp(c.bubbleOut, it, 0.38f) }
    Box(modifier.size(size)) {
        Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) {
            Text(initials(name), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.36f).sp)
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

fun sameDay(a: Long, b: Long): Boolean {
    val ca = Calendar.getInstance().apply { timeInMillis = a }
    val cb = Calendar.getInstance().apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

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
        sameDay(ts, now - 86_400_000L) -> L("Вчора")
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
