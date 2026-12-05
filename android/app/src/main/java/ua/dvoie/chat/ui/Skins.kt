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

    private val bourbon = ChatColors(
        dark = true,
        header = Color(0xFF1F150D), onHeader = Color(0xFFF3E6CF),
        bg = Color(0xFF1A120B), wallpaper = listOf(Color(0xFF1C130C), Color(0xFF24170E), Color(0xFF170F09)),
        bubbleOut = Color(0xFFB8741E), outGradient = listOf(Color(0xFFCC8D31), Color(0xFF9A5A17)),
        bubbleIn = Color(0x2EFFE2B8),
        text = Color(0xFFF3E6CF), textOut = Color(0xFF1C0F03),
        metaOut = Color(0xD91C0F03), metaIn = Color(0xFFC2AC8F),
        accent = Color(0xFFE0A34A), accent2 = Color(0xFFB0661C), accentOut = Color(0xFF3A1F05),
        secondary = Color(0xFFBFA888), divider = Color(0xFF3E2C1D),
        list = Color(0xFF1A120B), card = Color(0xFF2A1D12), inputBar = Color(0xFF2A1D12),
        chip = Color(0x40FFE2B8), online = Color(0xFF9CCC65),
        look = Look(
            base = Color(0xFF1A120B), glassFill = Color(0x1CFFE2B8), glassStrong = Color(0xF02A1C11),
            glassLine = Color(0x40E0A34A), shadow = Color(0xB3000000),
            blobs = listOf(Color(0xFFB8741E), Color(0xFF7A3A12), Color(0xFF8A5A22)), blobAlpha = 0.42f,
            texture = Texture.LEATHER, textureAlpha = 0.5f, corner = 14f,
        ),
    )

    private val iron = ChatColors(
        dark = true,
        header = Color(0xFF17181A), onHeader = Color(0xFFE8EAEC),
        bg = Color(0xFF121314), wallpaper = listOf(Color(0xFF141516), Color(0xFF1B1D1F), Color(0xFF111213)),
        bubbleOut = Color(0xFFFF6A1A), outGradient = listOf(Color(0xFFFF7E2E), Color(0xFFE0520E)),
        bubbleIn = Color(0x24FFFFFF),
        text = Color(0xFFE8EAEC), textOut = Color(0xFF160800),
        metaOut = Color(0xD9160800), metaIn = Color(0xFF9DA2A8),
        accent = Color(0xFFFF7A2A), accent2 = Color(0xFFFFA45C), accentOut = Color(0xFF160800),
        secondary = Color(0xFF9AA0A6), divider = Color(0xFF2C2F33),
        list = Color(0xFF121314), card = Color(0xFF222427), inputBar = Color(0xFF222427),
        chip = Color(0x33FFFFFF), online = Color(0xFF4CD964),
        look = Look(
            base = Color(0xFF121314), glassFill = Color(0x14FFFFFF), glassStrong = Color(0xF0222427),
            glassLine = Color(0x55C8CDD2), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFF6B7178), Color(0xFFFF6A1A), Color(0xFF3A4048)), blobAlpha = 0.32f,
            texture = Texture.BRUSHED, textureAlpha = 0.45f, corner = 8f,
        ),
    )

    private val tactical = ChatColors(
        dark = true,
        header = Color(0xFF1F2417), onHeader = Color(0xFFE3E8C6),
        bg = Color(0xFF1B1F14), wallpaper = listOf(Color(0xFF1D2116), Color(0xFF232818), Color(0xFF191C12)),
        bubbleOut = Color(0xFF7E8A47), outGradient = listOf(Color(0xFF8C9852), Color(0xFF6B763A)),
        bubbleIn = Color(0x29E8EDC8),
        text = Color(0xFFE3E8C6), textOut = Color(0xFF10140A),
        metaOut = Color(0xD910140A), metaIn = Color(0xFFA9B088),
        accent = Color(0xFFB9C77A), accent2 = Color(0xFF8E9A55), accentOut = Color(0xFF10140A),
        secondary = Color(0xFFA4AB86), divider = Color(0xFF343A26),
        list = Color(0xFF1B1F14), card = Color(0xFF282E1E), inputBar = Color(0xFF282E1E),
        chip = Color(0x33E8EDC8), online = Color(0xFF9BCB4A),
        look = Look(
            base = Color(0xFF1B1F14), glassFill = Color(0x14E8EDC8), glassStrong = Color(0xF0282E1E),
            glassLine = Color(0x33B9C77A), shadow = Color(0xB3000000),
            blobs = listOf(Color(0xFF5B6638), Color(0xFF3E4A2A), Color(0xFF6E6A3A)), blobAlpha = 0.4f,
            texture = Texture.CANVAS, textureAlpha = 0.6f, corner = 6f,
        ),
    )

    /** Тьмяний червоний на чорному: не сліпить уночі й не світить екраном. */
    private val night = ChatColors(
        dark = true,
        header = Color(0xFF0A0000), onHeader = Color(0xFFFF4530),
        bg = Color(0xFF050000), wallpaper = listOf(Color(0xFF050000), Color(0xFF080101), Color(0xFF050000)),
        bubbleOut = Color(0xFF2E0604), outGradient = listOf(Color(0xFF340805), Color(0xFF280503)),
        bubbleIn = Color(0xFF140202),
        text = Color(0xFFFF4530), textOut = Color(0xFFFF6A55),
        metaOut = Color(0xFFE0402C), metaIn = Color(0xFFD8341F),
        accent = Color(0xFFFF4530), accent2 = Color(0xFFB82A1C), accentOut = Color(0xFFFF6A55),
        secondary = Color(0xFFE0362A), divider = Color(0xFF2A0606),
        list = Color(0xFF050000), card = Color(0xFF120202), inputBar = Color(0xFF120202),
        chip = Color(0x33C8281E), online = Color(0xFFB0281C),
        look = Look(
            base = Color(0xFF050000), glassFill = Color(0x10C8281E), glassStrong = Color(0xF5120202),
            glassLine = Color(0x26C8281E), shadow = Color(0xFF000000),
            blobs = listOf(Color(0xFF3A0705), Color(0xFF200303), Color(0xFF2A0404)), blobAlpha = 0.3f,
            texture = Texture.NONE, animated = false,
        ),
    )

    private val neon = ChatColors(
        dark = true,
        header = Color(0xFF0F0628), onHeader = Color(0xFFE6F9FF),
        bg = Color(0xFF0B0420), wallpaper = listOf(Color(0xFF0D0526), Color(0xFF160A3A), Color(0xFF0A0420)),
        bubbleOut = Color(0xFFD4177C), outGradient = listOf(Color(0xFFD4177C), Color(0xFF8E1FD0)),
        bubbleIn = Color(0x2600E5FF),
        text = Color(0xFFE6F9FF), textOut = Color.White,
        metaOut = Color(0xE6FFFFFF), metaIn = Color(0xFF8CC6D6),
        accent = Color(0xFF00E5FF), accent2 = Color(0xFFFF2E9A), accentOut = Color.White,
        secondary = Color(0xFF8FA6C8), divider = Color(0xFF2A1A55),
        list = Color(0xFF0B0420), card = Color(0xFF1A0F40), inputBar = Color(0xFF1A0F40),
        chip = Color(0x3300E5FF), online = Color(0xFF00FFA3),
        look = Look(
            base = Color(0xFF0B0420), glassFill = Color(0x1400E5FF), glassStrong = Color(0xF0170C3A),
            glassLine = Color(0x6600E5FF), shadow = Color(0x80FF2E9A),
            blobs = listOf(Color(0xFFFF2E9A), Color(0xFF00E5FF), Color(0xFF6A2BFF)), blobAlpha = 0.4f,
            texture = Texture.GRID,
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
            blobs = listOf(Color(0xFF00C6FF), Color(0xFFFF40AA), Color(0xFF5B2BFF)), blobAlpha = 0.34f,
            texture = Texture.NONE, corner = 20f, aura = true, outline = true,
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
        Skin("glow", L("Сяйво"), L("Справжній чорний і сяйво — для AMOLED"), glow, { null }, "LauncherAurora", false,
            listOf(Color(0xFF06060A), Color(0xFF1A1A22), Color(0xFF6A7BFF), Color(0xFF00C6FF))),
        Skin("bourbon", L("Бурбон"), L("Темна шкіра, бурштин і золото"), bourbon, { SkinFonts.Lora }, "LauncherBourbon", true,
            listOf(Color(0xFF1A120B), Color(0xFF33231A), Color(0xFFB8741E), Color(0xFFE0A34A)), { SkinFonts.Playfair }),
        Skin("iron", L("Залізо"), L("Сталь, хром і помаранчевий"), iron, { null }, "LauncherIron", true,
            listOf(Color(0xFF121314), Color(0xFF2A2D30), Color(0xFFFF6A1A), Color(0xFFC8CDD2)), { SkinFonts.Oswald }),
        Skin("tactical", L("Тактичний"), L("Олива, хакі, стримано"), tactical, { null }, "LauncherTactical", true,
            // моноширинний — лише в заголовках: у довгих повідомленнях його важко читати
            listOf(Color(0xFF1B1F14), Color(0xFF2E3420), Color(0xFF7E8A47), Color(0xFFB9C77A)), { SkinFonts.PlexMono }),
        Skin("night", L("Нічна варта"), L("Червоне на чорному, не сліпить"), night, { null }, "LauncherNight", false,
            listOf(Color(0xFF050000), Color(0xFF160303), Color(0xFF4A0B08), Color(0xFFC8281E))),
        Skin("neon", L("Неон"), L("Блакитний і рожевий неон"), neon, { SkinFonts.Exo }, "LauncherNeon", true,
            listOf(Color(0xFF0B0420), Color(0xFF1A0F40), Color(0xFFFF2E9A), Color(0xFF00E5FF))),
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
