package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import ua.dvoie.chat.R

/**
 * Будова інтерфейсу стилю (06.12.2026, полотно «Dvoie — новий підхід до інтерфейсу»):
 * CLASSIC — звичний список і чат; PEOPLE — «Люди» (живі картки людей, розмова як простір людини);
 * THUMB — «Під пальцем» (усе керування внизу); MOMENTS — «Моменти» (плитки й розмова, зібрана в моменти).
 */
enum class Layout { CLASSIC, PEOPLE, THUMB, MOMENTS, GEMINI }

/** Фактура фону стилю (генерується в коді — без картинок у застосунку). */
enum class Texture { GRAIN, LEATHER, BRUSHED, CANVAS, GRID, PAPER, NONE }

/**
 * «Оздоблення» стилю: основа фону, скло, тіні, плями світла, фактура, заокруглення бульбашок.
 * Для «Аврори» — null (використовуються її власні кольори зі світлою/темною основою).
 */
data class Look(
    val base: Color,
    val glassFill: Color,
    val glassStrong: Color,
    val glassLine: Color,
    val shadow: Color,
    val blobs: List<Color>,
    val blobAlpha: Float,
    val texture: Texture,
    val textureAlpha: Float = 1f,
    val animated: Boolean = true,
    /** Радіус кутів бульбашок, dp. */
    val corner: Float = 17f,
    /** Фон-картинка стилю (res/drawable-nodpi/wall_*.webp, згенеровано у Vertex — tools/genai); null — лише плями й фактура. */
    val art: Int? = null,
    /** «Світло»: справжній чорний (AMOLED), сяйво лише внизу за полем вводу; старші повідомлення згасають угору. */
    val aura: Boolean = false,
    /** Вихідні — темне скло з неоновим градієнтним контуром і світінням (а не суцільна заливка). */
    val outline: Boolean = false,
    /** Будова головної й чату (див. [Layout]). */
    val layout: Layout = Layout.CLASSIC,
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, weights: List<Int>) = FontFamily(weights.map { w ->
    Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
})

/** Шрифти стилів (Google Fonts, OFL; усі з українською кирилицею). */
object SkinFonts {
    val Lora by lazy { variable(R.font.lora, listOf(400, 500, 600, 700)) }
    val Playfair by lazy { variable(R.font.playfair, listOf(400, 500, 600, 700, 800)) }
    val Oswald by lazy { variable(R.font.oswald, listOf(300, 400, 500, 600, 700)) }
    val Exo by lazy { variable(R.font.exo2, listOf(300, 400, 500, 600, 700, 800)) }
    val Geologica by lazy { variable(R.font.geologica, listOf(400, 500, 600, 700)) }
    val Unbounded by lazy { variable(R.font.unbounded, listOf(400, 500, 600, 700)) }
    val Manrope by lazy { variable(R.font.manrope, listOf(400, 500, 600, 700, 800)) }
    val PlexMono by lazy {
        FontFamily(Font(R.font.plexmono_regular, FontWeight.Normal), Font(R.font.plexmono_semibold, FontWeight.SemiBold))
    }
}

/**
 * Стилі застосунку: кожен має свої кольори, фактуру, шрифт і власну іконку на робочому столі.
 * [plus] — стиль із Dvoie Plus (поки підписки немає, доступні всі).
 */
object Skins {
    class Skin(
        val id: String, val name: String, val desc: String,
        /** null — «Аврора»: світла/темна основа + свої кольори користувача. */
        val colors: ChatColors?,
        val font: () -> FontFamily?,
        /** Ім'я activity-alias з іконкою стилю в маніфесті. */
        val alias: String,
        val plus: Boolean,
        /** Кольори для мініатюри у виборі стилю: фон, вхідна, вихідна, акцент. */
        val swatch: List<Color>,
        /** Шрифт заголовків (null — той самий, що й для тексту). Декоративні шрифти — лише великим кеглем. */
        val display: () -> FontFamily? = { null },
    )

    // Бурбон у мові «Сяйва» (06.12.2026): чорна кава, сяйво бурштину внизу, вихідні — залиті бурштином зі світінням, ледь помітна шкіра
    private val bourbon = ChatColors(
        dark = true,
        header = Color(0xFF0C0806), onHeader = Color(0xFFF3E6CF),
        bg = Color(0xFF0C0806), wallpaper = listOf(Color(0xFF0C0806), Color(0xFF0C0806), Color(0xFF0C0806)),
        bubbleOut = Color(0xFFC98A34), outGradient = listOf(Color(0xFFE6AE55), Color(0xFFC07A2A), Color(0xFF9A4E18)),
        bubbleIn = Color(0x14FFE2B8),
        text = Color(0xFFF3E6CF), textOut = Color(0xFF1C0F03),
        metaOut = Color(0xD91C0F03), metaIn = Color(0xFFAE977A),
        accent = Color(0xFFE6AE55), accent2 = Color(0xFFD0662A), accentOut = Color(0xFF3A1F05),
        secondary = Color(0xFFB09878), divider = Color(0xFF241A12),
        list = Color(0xFF0C0806), card = Color(0xFF18110C), inputBar = Color(0xFF140E09),
        chip = Color(0x1CFFE2B8), online = Color(0xFFA6D36B),
        look = Look(
            base = Color(0xFF0C0806), glassFill = Color(0x10FFE2B8), glassStrong = Color(0xF2160F0A),
            glassLine = Color(0x33E6AE55), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFFE6AE55), Color(0xFFC0541E), Color(0xFF7A3A12)), blobAlpha = 0.34f,
            texture = Texture.LEATHER, textureAlpha = 0.22f, corner = 18f, aura = true,
        ),
    )

    // Залізо в мові «Сяйва»: графіт, вихідні — темне скло з розпеченим помаранчевим краєм, холодне сталеве сяйво
    private val iron = ChatColors(
        dark = true,
        header = Color(0xFF08090B), onHeader = Color(0xFFE8EAEC),
        bg = Color(0xFF08090B), wallpaper = listOf(Color(0xFF08090B), Color(0xFF08090B), Color(0xFF08090B)),
        bubbleOut = Color(0xFFFF6A1A), outGradient = listOf(Color(0xFFFFB067), Color(0xFFFF6A1A), Color(0xFFD9400C)),
        bubbleIn = Color(0x12FFFFFF),
        text = Color(0xFFE8EAEC), textOut = Color.White,
        metaOut = Color(0xD9FFFFFF), metaIn = Color(0xFF8E949B),
        accent = Color(0xFFFF8A3D), accent2 = Color(0xFF7FA7C8), accentOut = Color.White,
        secondary = Color(0xFF959BA2), divider = Color(0xFF1C1F23),
        list = Color(0xFF08090B), card = Color(0xFF141619), inputBar = Color(0xFF101215),
        chip = Color(0x17FFFFFF), online = Color(0xFF4CD964),
        look = Look(
            base = Color(0xFF08090B), glassFill = Color(0x0FFFFFFF), glassStrong = Color(0xF2121418),
            glassLine = Color(0x2EC8CDD2), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFFFF6A1A), Color(0xFF4A7AA8), Color(0xFF2A3038)), blobAlpha = 0.30f,
            texture = Texture.BRUSHED, textureAlpha = 0.22f, corner = 12f, aura = true, outline = true,
        ),
    )

    // Тактичний у мові «Сяйва»: олива в темряві, вихідні — залиті приглушеною оливою, стримане світіння
    private val tactical = ChatColors(
        dark = true,
        header = Color(0xFF070906), onHeader = Color(0xFFE3E8C6),
        bg = Color(0xFF070906), wallpaper = listOf(Color(0xFF070906), Color(0xFF070906), Color(0xFF070906)),
        bubbleOut = Color(0xFF7E8A47), outGradient = listOf(Color(0xFFA2AE62), Color(0xFF7E8A47), Color(0xFF5E6934)),
        bubbleIn = Color(0x14E8EDC8),
        text = Color(0xFFE3E8C6), textOut = Color(0xFF10140A),
        metaOut = Color(0xD910140A), metaIn = Color(0xFF9AA17C),
        accent = Color(0xFFB9C77A), accent2 = Color(0xFF8E9A55), accentOut = Color(0xFF10140A),
        secondary = Color(0xFF9DA47F), divider = Color(0xFF1E2318),
        list = Color(0xFF070906), card = Color(0xFF13170F), inputBar = Color(0xFF10130C),
        chip = Color(0x17E8EDC8), online = Color(0xFF9BCB4A),
        look = Look(
            base = Color(0xFF070906), glassFill = Color(0x10E8EDC8), glassStrong = Color(0xF2111410),
            glassLine = Color(0x2EB9C77A), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFF7E8A47), Color(0xFF4A5A2A), Color(0xFF9A8A4A)), blobAlpha = 0.28f,
            texture = Texture.CANVAS, textureAlpha = 0.28f, corner = 10f, aura = true,
        ),
    )

    /** Тьмяний червоний на чорному: не сліпить уночі й не світить екраном. У мові «Сяйва» — тонкий червоний обідок, ледь жевріє внизу. */
    private val night = ChatColors(
        dark = true,
        header = Color(0xFF000000), onHeader = Color(0xFFE0402C),
        bg = Color(0xFF000000), wallpaper = listOf(Color(0xFF000000), Color(0xFF000000), Color(0xFF000000)),
        bubbleOut = Color(0xFF8A1A10), outGradient = listOf(Color(0xFF9A2014), Color(0xFFC8281E), Color(0xFF7A140C)),
        bubbleIn = Color(0xFF0E0101),
        text = Color(0xFFE0402C), textOut = Color(0xFFFF5A45),
        metaOut = Color(0xFFC0301F), metaIn = Color(0xFFB02A1A),
        accent = Color(0xFFE0402C), accent2 = Color(0xFF9A2014), accentOut = Color(0xFFFF5A45),
        secondary = Color(0xFFB8301F), divider = Color(0xFF1E0303),
        list = Color(0xFF000000), card = Color(0xFF0C0101), inputBar = Color(0xFF0A0101),
        chip = Color(0x26C8281E), online = Color(0xFFB0281C),
        look = Look(
            base = Color(0xFF000000), glassFill = Color(0x0CC8281E), glassStrong = Color(0xF50A0101),
            glassLine = Color(0x26C8281E), shadow = Color(0xFF000000),
            blobs = listOf(Color(0xFF5A0A06), Color(0xFF3A0604), Color(0xFF2A0404)), blobAlpha = 0.22f,
            texture = Texture.NONE, animated = false, corner = 18f, aura = true, outline = true,
        ),
    )

    // Неон у мові «Сяйва»: фіолетова ніч, вихідні — темне скло з пурпурово-рожевим неоновим краєм, блакитні акценти, ледь видна сітка
    private val neon = ChatColors(
        dark = true,
        header = Color(0xFF07031A), onHeader = Color(0xFFE6F9FF),
        bg = Color(0xFF07031A), wallpaper = listOf(Color(0xFF07031A), Color(0xFF07031A), Color(0xFF07031A)),
        bubbleOut = Color(0xFFD4177C), outGradient = listOf(Color(0xFFFF2E9A), Color(0xFFB02BFF), Color(0xFF6A2BFF)),
        bubbleIn = Color(0x1200E5FF),
        text = Color(0xFFE6F9FF), textOut = Color.White,
        metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFF85A9C4),
        accent = Color(0xFF00E5FF), accent2 = Color(0xFFFF2E9A), accentOut = Color.White,
        secondary = Color(0xFF8C9BC4), divider = Color(0xFF1C1240),
        list = Color(0xFF07031A), card = Color(0xFF120A2E), inputBar = Color(0xFF0E0826),
        chip = Color(0x1A00E5FF), online = Color(0xFF00FFA3),
        look = Look(
            base = Color(0xFF07031A), glassFill = Color(0x1000E5FF), glassStrong = Color(0xF2100828),
            glassLine = Color(0x4400E5FF), shadow = Color(0x80FF2E9A),
            blobs = listOf(Color(0xFFFF2E9A), Color(0xFF00E5FF), Color(0xFF6A2BFF)), blobAlpha = 0.34f,
            texture = Texture.GRID, textureAlpha = 0.35f, corner = 20f, aura = true, outline = true,
        ),
    )

    // «Світло» (концепт B, 05.12.2026): чорний для AMOLED, вихідні світяться градієнтом блакитний → індиго → рожевий,
    // вхідні — темне скло з тонким краєм; сяйво внизу за полем вводу
    private val glow = ChatColors(
        dark = true,
        header = Color(0xFF06060A), onHeader = Color(0xFFEEF1F8),
        bg = Color(0xFF06060A), wallpaper = listOf(Color(0xFF06060A), Color(0xFF06060A), Color(0xFF06060A)),
        bubbleOut = Color(0xFF6A7BFF), outGradient = listOf(Color(0xFF00B4F0), Color(0xFF6A7BFF), Color(0xFFF0479F)),
        bubbleIn = Color(0x10FFFFFF),
        text = Color(0xFFEEF1F8), textOut = Color.White,
        metaOut = Color(0xD9FFFFFF), metaIn = Color(0xFF8D93A8),
        accent = Color(0xFF5FD4FF), accent2 = Color(0xFFFF4FB0), accentOut = Color.White,
        secondary = Color(0xFF8D93A8), divider = Color(0xFF1C1C26),
        list = Color(0xFF06060A), card = Color(0xFF121219), inputBar = Color(0xFF0E0E16),
        chip = Color(0x14FFFFFF), online = Color(0xFF7FE3C2),
        look = Look(
            base = Color(0xFF06060A), glassFill = Color(0x0FFFFFFF), glassStrong = Color(0xF2101018),
            glassLine = Color(0x24FFFFFF), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFF00C6FF), Color(0xFFFF40AA), Color(0xFF5B2BFF)), blobAlpha = 0.42f,
            texture = Texture.NONE, corner = 20f, aura = true,
        ),
    )

    // «Люди» (06.12.2026): теплий чорний, кораловий акцент; її слова — текстом без бульбашок, мої — коралові пігулки
    // «Нитка» — стиль, придуманий і написаний Gemini 4 Carbon (tools/genai/ask.py, design/briefs/ui_carbon_code.md); вигляд — ui/GeminiUi.kt
    private val gemini = ChatColors(
        dark = false,
        header = Color(0xFFF5EFE6), onHeader = Color(0xFF1F1916),
        bg = Color(0xFFF5EFE6), wallpaper = listOf(Color(0xFFF5EFE6), Color(0xFFEDE4D7), Color(0xFFF5EFE6)),
        bubbleOut = Color(0xFFB84A2E), outGradient = listOf(Color(0xFFC25336), Color(0xFFA63E24)),
        bubbleIn = Color(0xFFFFFCF7),
        text = Color(0xFF1F1916), textOut = Color(0xFFFFFBF7),
        metaOut = Color(0xCCFFFBF7), metaIn = Color(0xFF786B61),
        accent = Color(0xFFB84A2E), accent2 = Color(0xFF3E6B52), accentOut = Color(0xFFFFFBF7),
        secondary = Color(0xFF75685E), divider = Color(0xFFE2D8C9),
        list = Color(0xFFF5EFE6), card = Color(0xFFFFFCF7), inputBar = Color(0xFFFFFCF7),
        chip = Color(0x141F1916), online = Color(0xFF3E6B52),
        look = Look(
            base = Color(0xFFF5EFE6), glassFill = Color(0xCCFFFCF7), glassStrong = Color(0xF5FFFCF7),
            glassLine = Color(0xFFE2D8C9), shadow = Color(0x1A1F1916),
            blobs = listOf(Color(0xFFE8D5C4), Color(0xFFD9E2D8), Color(0xFFF2DFCE)), blobAlpha = 0f,
            texture = Texture.NONE, animated = false, corner = 20f, layout = Layout.GEMINI,
        ),
    )

    private val people = ChatColors(
        dark = true,
        header = Color(0xFF050506), onHeader = Color(0xFFF4F1EE),
        bg = Color(0xFF050506), wallpaper = listOf(Color(0xFF050506), Color(0xFF050506), Color(0xFF050506)),
        bubbleOut = Color(0xFFFF7A5C), outGradient = listOf(Color(0xFFFF7A5C), Color(0xFFFF7A5C)),
        bubbleIn = Color(0xFF141416),
        text = Color(0xFFF4F1EE), textOut = Color(0xFF1A0B06),
        metaOut = Color(0xB31A0B06), metaIn = Color(0xFFA39C97),
        accent = Color(0xFFFF8A70), accent2 = Color(0xFFFFB199), accentOut = Color(0xFF1A0B06),
        secondary = Color(0xFFA39C97), divider = Color(0xFF1C1C1F),
        list = Color(0xFF050506), card = Color(0xFF121214), inputBar = Color(0xFF18181B),
        chip = Color(0x14FFFFFF), online = Color(0xFF7FE3B0),
        look = Look(
            base = Color(0xFF050506), glassFill = Color(0x12FFFFFF), glassStrong = Color(0xF2141416),
            glassLine = Color(0x14FFFFFF), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFF7A3A4A), Color(0xFF3A1822), Color(0xFFFF7A5C)), blobAlpha = 0f,
            texture = Texture.NONE, animated = false, corner = 22f, layout = Layout.PEOPLE,
        ),
    )

    // «Під пальцем»: чистий чорний і лайм; шапка розмови — у пульті внизу разом із полем вводу
    private val thumb = ChatColors(
        dark = true,
        header = Color(0xFF000000), onHeader = Color(0xFFF2F2F0),
        bg = Color(0xFF000000), wallpaper = listOf(Color(0xFF000000), Color(0xFF000000), Color(0xFF000000)),
        bubbleOut = Color(0xFFC6F432), outGradient = listOf(Color(0xFFC6F432), Color(0xFFC6F432)),
        bubbleIn = Color(0xFF161615),
        text = Color(0xFFF2F2F0), textOut = Color(0xFF0A0A00),
        metaOut = Color(0xB30A0A00), metaIn = Color(0xFF8E8E89),
        accent = Color(0xFFC6F432), accent2 = Color(0xFF9BD11E), accentOut = Color(0xFF000000),
        secondary = Color(0xFF8E8E89), divider = Color(0xFF1A1A19),
        list = Color(0xFF000000), card = Color(0xFF121211), inputBar = Color(0xFF1C1C1A),
        chip = Color(0x14FFFFFF), online = Color(0xFFC6F432),
        look = Look(
            base = Color(0xFF000000), glassFill = Color(0x10FFFFFF), glassStrong = Color(0xF2121211),
            glassLine = Color(0x1FFFFFFF), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFFC6F432), Color(0xFF9BD11E), Color(0xFF3A4A10)), blobAlpha = 0f,
            texture = Texture.NONE, animated = false, corner = 20f, layout = Layout.THUMB,
        ),
    )

    // «Моменти»: графіт і пастельні плитки (лаванда, персик, м'ята); розмова — картками-моментами
    private val moments = ChatColors(
        dark = true,
        header = Color(0xFF0C0C10), onHeader = Color(0xFFF1F0F5),
        bg = Color(0xFF0C0C10), wallpaper = listOf(Color(0xFF0C0C10), Color(0xFF0C0C10), Color(0xFF0C0C10)),
        bubbleOut = Color(0xFFC9BDFF), outGradient = listOf(Color(0xFFC9BDFF), Color(0xFFC9BDFF)),
        bubbleIn = Color(0xFF16161C),
        text = Color(0xFFF1F0F5), textOut = Color(0xFF17122E),
        metaOut = Color(0xB317122E), metaIn = Color(0xFF8F8D9A),
        accent = Color(0xFFC9BDFF), accent2 = Color(0xFFA8EBCF), accentOut = Color(0xFF17122E),
        secondary = Color(0xFF8F8D9A), divider = Color(0xFF1F1F27),
        list = Color(0xFF0C0C10), card = Color(0xFF16161C), inputBar = Color(0xFF1A1A21),
        chip = Color(0x14FFFFFF), online = Color(0xFFA8EBCF),
        look = Look(
            base = Color(0xFF0C0C10), glassFill = Color(0x12FFFFFF), glassStrong = Color(0xF21A1A21),
            glassLine = Color(0x1FFFFFFF), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFFC9BDFF), Color(0xFFFFC9A8), Color(0xFFA8EBCF)), blobAlpha = 0f,
            texture = Texture.NONE, animated = false, corner = 18f, layout = Layout.MOMENTS,
        ),
    )

    private val paper = ChatColors(
        dark = false,
        header = Color(0xFFF3EFE6), onHeader = Color(0xFF141414),
        bg = Color(0xFFF3EFE6), wallpaper = listOf(Color(0xFFF5F1E8), Color(0xFFEFEAE0), Color(0xFFF7F4EC)),
        bubbleOut = Color(0xFF1A1A1A), outGradient = listOf(Color(0xFF262626), Color(0xFF111111)),
        bubbleIn = Color.White,
        text = Color(0xFF141414), textOut = Color(0xFFF5F1E8),
        metaOut = Color(0xD9F5F1E8), metaIn = Color(0xFF6E695F),
        accent = Color(0xFF1A1A1A), accent2 = Color(0xFF55514A), accentOut = Color(0xFFF5F1E8),
        secondary = Color(0xFF615C53), divider = Color(0xFFE2DCCF),
        list = Color(0xFFF3EFE6), card = Color.White, inputBar = Color.White,
        chip = Color(0x1F000000), online = Color(0xFF2E9E5B),
        look = Look(
            base = Color(0xFFF3EFE6), glassFill = Color(0x99FFFFFF), glassStrong = Color(0xF7FFFFFF),
            glassLine = Color(0xB3FFFFFF), shadow = Color(0x33000000),
            blobs = listOf(Color(0xFFE6DCC6), Color(0xFFDCD2BC), Color(0xFFEDE5D3)), blobAlpha = 0.6f,
            texture = Texture.PAPER, animated = false,
        ),
    )

    val all = listOf(
        Skin("aurora", L("Аврора"), L("Бузкове сяйво й скло"), null, { null }, "LauncherAurora", false,
            listOf(Color(0xFF1C1836), Color(0xFF2E2850), Color(0xFF7C5CFF), Color(0xFF9D88FF))),
        Skin("people", L("Люди"), L("Живі картки людей замість списку"), people, { null }, "LauncherAurora", false,
            listOf(Color(0xFF050506), Color(0xFF141416), Color(0xFFFF7A5C), Color(0xFFFFB199)), { SkinFonts.Geologica }),
        Skin("thumb", L("Під пальцем"), L("Усе керування внизу, під пальцем"), thumb, { null }, "LauncherAurora", false,
            listOf(Color(0xFF000000), Color(0xFF161615), Color(0xFFC6F432), Color(0xFF9BD11E)), { SkinFonts.Unbounded }),
        Skin("moments", L("Моменти"), L("Плитки й розмова моментами"), moments, { SkinFonts.Manrope }, "LauncherAurora", false,
            listOf(Color(0xFF0C0C10), Color(0xFF16161C), Color(0xFFC9BDFF), Color(0xFFFFC9A8)), { SkinFonts.Manrope }),
        Skin("gemini", L("Нитка"), L("Теплий папір, нитка часу й живі цитати близьких"), gemini, { SkinFonts.Geologica }, "LauncherAurora", false,
            listOf(Color(0xFFF5EFE6), Color(0xFFFFFCF7), Color(0xFFB84A2E), Color(0xFF3E6B52)), { SkinFonts.Geologica }),
        Skin("glow", L("Сяйво"), L("Справжній чорний і сяйво — для AMOLED"), glow, { null }, "LauncherAurora", false,
            listOf(Color(0xFF06060A), Color(0xFF1A1A22), Color(0xFF6A7BFF), Color(0xFF00C6FF))),
        Skin("bourbon", L("Бурбон"), L("Темна шкіра, бурштин і золото"), bourbon, { SkinFonts.Lora }, "LauncherBourbon", true,
            listOf(Color(0xFF0C0806), Color(0xFF241A12), Color(0xFFC98A34), Color(0xFFE6AE55)), { SkinFonts.Playfair }),
        Skin("iron", L("Залізо"), L("Сталь, хром і помаранчевий"), iron, { null }, "LauncherIron", true,
            listOf(Color(0xFF08090B), Color(0xFF1C1F23), Color(0xFFFF6A1A), Color(0xFF7FA7C8)), { SkinFonts.Oswald }),
        Skin("tactical", L("Тактичний"), L("Олива, хакі, стримано"), tactical, { null }, "LauncherTactical", true,
            // моноширинний — лише в заголовках: у довгих повідомленнях його важко читати
            listOf(Color(0xFF070906), Color(0xFF1E2318), Color(0xFF7E8A47), Color(0xFFB9C77A)), { SkinFonts.PlexMono }),
        Skin("night", L("Нічна варта"), L("Червоне на чорному, не сліпить"), night, { null }, "LauncherNight", false,
            listOf(Color(0xFF000000), Color(0xFF140202), Color(0xFF8A1A10), Color(0xFFC8281E))),
        Skin("neon", L("Неон"), L("Блакитний і рожевий неон"), neon, { SkinFonts.Exo }, "LauncherNeon", true,
            listOf(Color(0xFF07031A), Color(0xFF1C1240), Color(0xFFB02BFF), Color(0xFF00E5FF))),
        Skin("paper", L("Папір"), L("Чорне на теплому білому"), paper, { null }, "LauncherPaper", true,
            listOf(Color(0xFFF3EFE6), Color(0xFFFFFFFF), Color(0xFF1A1A1A), Color(0xFF55514A))),
    )

    private lateinit var sp: android.content.SharedPreferences
    val current = mutableStateOf(all[0])
    /** Маскування: іконка й назва «Калькулятор» замість іконки стилю. */
    val disguise = mutableStateOf(false)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("looks", Context.MODE_PRIVATE)
        current.value = all.firstOrNull { it.id == sp.getString("skin", "aurora") } ?: all[0]
        disguise.value = sp.getBoolean("disguise", false)
        Mix.init(ctx)
        Looks.reload()
    }

    fun set(id: String) {
        current.value = all.firstOrNull { it.id == id } ?: all[0]
        sp.edit().putString("skin", current.value.id).apply()
        Looks.reload()   // у кожного стилю свої кольори й фон
        Mix.reload()     // і своя збірка елементів
    }

    fun setDisguise(v: Boolean) { disguise.value = v; sp.edit().putBoolean("disguise", v).apply() }
}

/**
 * Іконка на робочому столі: у маніфесті кілька activity-alias з різними іконками, увімкнений лише один.
 * Перемикаємо, коли застосунок іде у фон — інакше деякі лаунчери закривають його просто під час вибору.
 */
object AppIcon {
    private const val CALC = "LauncherCalc"
    private val aliases get() = Skins.all.map { it.alias } + CALC

    // Маскування під калькулятор прибрано (правила магазинів про «видавання себе за інший застосунок»).
    // Псевдонім LauncherCalc у маніфесті лишається вимкненим, щоб у кого він був — іконка повернулась до звичайної, а не зникла.
    fun wanted() = Mix.donor(Mix.Part.ICON)?.alias ?: Skins.current.value.alias

    fun sync(ctx: Context) {
        val pm = ctx.packageManager
        val want = wanted()
        fun cn(a: String) = ComponentName(ctx.packageName, "ua.dvoie.chat.$a")
        // стан «за замовчуванням» = як у маніфесті (увімкнена лише «Аврора»)
        fun enabledNow(a: String) = when (pm.getComponentEnabledSetting(cn(a))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> a == "LauncherAurora"
        }
        if (enabledNow(want) && aliases.none { it != want && enabledNow(it) }) return
        runCatching {
            // спершу вмикаємо потрібну, потім гасимо решту — щоб жодної миті застосунок не лишився без іконки
            pm.setComponentEnabledSetting(cn(want), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            aliases.filter { it != want }.forEach {
                pm.setComponentEnabledSetting(cn(it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

/**
 * Заставка запуску під стиль: у «Сяйві» — чорна, без фіолетового спалаху на AMOLED.
 * Android 13+ запам'ятовує тему заставки для наступних запусків; фон вікна до першого кадру — одразу чорний.
 */
object Splash {
    fun apply(a: android.app.Activity) {
        val black = Skins.current.value.colors?.look?.aura == true
        if (black) a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        if (android.os.Build.VERSION.SDK_INT >= 33) runCatching {
            a.splashScreen.setSplashScreenTheme(if (black) ua.dvoie.chat.R.style.Theme_Dvoie_Black else android.content.res.Resources.ID_NULL)
        }
    }
}

/**
 * «Збери свій стиль»: вибраний стиль — основа (фон, панелі, фактура), а окремі елементи можна взяти з інших стилів:
 * бульбашки (кольори, форма, неон), кнопки й рамки (заливка чи неон — лише на темному фоні), шрифт, значок на робочому столі.
 * Для кожної основи своя збірка (ключі `mix:<стиль>:<елемент>` у "looks"). Застосовується в [DvoieTheme] до [Looks.apply].
 */
object Mix {
    enum class Part(val key: String) { BUBBLES("bubbles"), UI("ui"), FONT("font"), ICON("icon") }
    /** Для кнопок і рамок: значення замість id стилю. */
    const val FILL = "fill"
    const val NEON = "neon"

    private var sp: android.content.SharedPreferences? = null
    /** Елемент → id стилю-донора (для [Part.UI] — [FILL]/[NEON]); немає — як у основи. */
    val parts = androidx.compose.runtime.mutableStateMapOf<Part, String>()

    fun init(ctx: Context) { sp = ctx.getSharedPreferences("looks", Context.MODE_PRIVATE); reload() }

    private fun key(p: Part) = "mix:${Skins.current.value.id}:${p.key}"

    fun reload() {
        val sp = sp ?: return
        parts.clear()
        Part.entries.forEach { p -> sp.getString(key(p), null)?.let { parts[p] = it } }
    }

    fun set(p: Part, v: String?) {
        if (v == null) parts.remove(p) else parts[p] = v
        sp?.edit()?.apply { if (v == null) remove(key(p)) else putString(key(p), v) }?.apply()
    }

    fun reset() = Part.entries.forEach { set(it, null) }

    fun donor(p: Part): Skins.Skin? = parts[p]?.let { id -> Skins.all.firstOrNull { it.id == id } }

    private fun colorsOf(s: Skins.Skin, dark: Boolean) = s.colors ?: if (dark) DarkChat else LightChat

    fun apply(base: ChatColors): ChatColors {
        var c = base
        donor(Part.BUBBLES)?.let { s ->
            val d = colorsOf(s, base.dark)
            // вхідні беремо, лише якщо донор тієї ж яскравості: напівпрозора темна бульбашка на світлому фоні не читається
            val same = d.dark == base.dark
            c = c.copy(
                bubbleOut = d.bubbleOut, outGradient = d.outGradient, textOut = d.textOut, metaOut = d.metaOut, accentOut = d.accentOut,
                bubbleIn = if (same) d.bubbleIn else c.bubbleIn, metaIn = if (same) d.metaIn else c.metaIn,
                // неонові бульбашки — темне скло: лише на темному фоні, на світлому — заливка градієнтом донора
                neonOutOverride = d.look?.outline == true && base.dark,
                cornerOverride = d.look?.corner ?: 17f,
            )
        }
        parts[Part.UI]?.let { v -> c = c.copy(neonUiOverride = v == NEON && base.dark) }
        return c
    }

    /** Шрифт тексту: донора (null у донора — звичайний Onest), інакше — основи. */
    fun font(skin: Skins.Skin): FontFamily? = donor(Part.FONT)?.let { it.font() } ?: if (parts[Part.FONT] != null) null else skin.font()
    fun display(skin: Skins.Skin): FontFamily? = donor(Part.FONT)?.let { it.display() ?: it.font() } ?: if (parts[Part.FONT] != null) null else skin.display()
}
