package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController

/** Теми: колір застосунку, фон чату і свої кольори. Усе накладається на світлу/темну основу. */
object Looks {
    data class Accent(val name: String, val a: Color, val b: Color)
    data class Wall(val name: String, val light: List<Color>, val dark: List<Color>)

    val accents = listOf(
        Accent(L("Фіолет"), Color(0xFF7C5CFF), Color(0xFFB45BF2)),
        Accent(L("Ніч"), Color(0xFF5B3FE0), Color(0xFFE06BC8)),
        Accent(L("Океан"), Color(0xFF2F80ED), Color(0xFF3CC4E8)),
        Accent(L("Смарагд"), Color(0xFF12A97A), Color(0xFF3BC9A4)),
        Accent(L("Захід"), Color(0xFFF2545B), Color(0xFFFF9F43)),
        Accent(L("Рожевий"), Color(0xFFE64980), Color(0xFFFF7EB3)),
        Accent(L("Графіт"), Color(0xFF4A5568), Color(0xFF8B95A5)),
    )

    val walls = listOf(
        Wall(L("Як колір"), emptyList(), emptyList()),
        Wall(L("Море"), listOf(Color(0xFFE3F0FF), Color(0xFFE0F7FA), Color(0xFFEDEBFF)), listOf(Color(0xFF0F1D33), Color(0xFF123049), Color(0xFF1A2240))),
        Wall(L("Ліс"), listOf(Color(0xFFE6F4EA), Color(0xFFF0F7E4), Color(0xFFE0F2EF)), listOf(Color(0xFF0E231B), Color(0xFF16301F), Color(0xFF10292A))),
        Wall(L("Персик"), listOf(Color(0xFFFFF1E3), Color(0xFFFDE6EE), Color(0xFFFFF7E0)), listOf(Color(0xFF2A1A1A), Color(0xFF33202A), Color(0xFF2A2018))),
        Wall(L("Лаванда"), listOf(Color(0xFFF1ECFF), Color(0xFFFBE9F6), Color(0xFFE9EEFF)), listOf(Color(0xFF221F33), Color(0xFF2A2342), Color(0xFF1F2536))),
        Wall(L("Зоряна ніч"), listOf(Color(0xFFDCD6F7), Color(0xFFE8DDF8), Color(0xFFD6E2F7)), listOf(Color(0xFF0D0B1E), Color(0xFF1B1543), Color(0xFF2A1650))),
        Wall(L("Пісок"), listOf(Color(0xFFFAF3E8), Color(0xFFF5EBDD), Color(0xFFFBF6EE)), listOf(Color(0xFF24201A), Color(0xFF2B251C), Color(0xFF1F1C17))),
    )

    /** Палітра для «своїх кольорів». */
    val swatches = listOf(
        0xFF7C5CFF, 0xFF5B3FE0, 0xFFB45BF2, 0xFFE06BC8, 0xFFE64980, 0xFFFF7EB3,
        0xFFF2545B, 0xFFFF6B6B, 0xFFFF9F43, 0xFFF5B83D, 0xFFE3C34A, 0xFF9BCB4A,
        0xFF2BB673, 0xFF12A97A, 0xFF14B8B0, 0xFF3CC4E8, 0xFF2F80ED, 0xFF3A5BD9,
        0xFF6D4C41, 0xFFA1887F, 0xFF4A5568, 0xFF8B95A5, 0xFF2D2D3A, 0xFFF5F5F7,
    ).map { Color(it) }

    private lateinit var sp: android.content.SharedPreferences
    val accent = mutableIntStateOf(0)
    val wall = mutableIntStateOf(0)
    /** Свої кольори (0 — не задано). */
    val myBubble = mutableIntStateOf(0)
    val peerBubble = mutableIntStateOf(0)
    val myAccent = mutableIntStateOf(0)
    val myWall = mutableIntStateOf(0)
    /** Візерунок на фоні чату (1 — є, 0 — без). */
    val pattern = mutableIntStateOf(1)

    /** Кольори й фон — свої в кожного стилю (у «Аврори» — старі ключі без префікса), візерунок — спільний. */
    private val perSkin = setOf("accent", "wall", "myBubble", "peerBubble", "myAccent", "myWall")
    private fun pk(key: String): String {
        val id = Skins.current.value.id
        return if (key !in perSkin || id == "aurora") key else "$id:$key"
    }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("looks", Context.MODE_PRIVATE)
        pattern.intValue = sp.getInt("pattern", 1)
        reload()
    }

    /** Перечитати кольори поточного стилю (після зміни стилю). */
    fun reload() {
        if (!::sp.isInitialized) return
        accent.intValue = sp.getInt(pk("accent"), 0); wall.intValue = sp.getInt(pk("wall"), 0)
        myBubble.intValue = sp.getInt(pk("myBubble"), 0); peerBubble.intValue = sp.getInt(pk("peerBubble"), 0)
        myAccent.intValue = sp.getInt(pk("myAccent"), 0); myWall.intValue = sp.getInt(pk("myWall"), 0)
    }

    fun set(key: String, v: Int) {
        when (key) {
            "accent" -> accent.intValue = v; "wall" -> wall.intValue = v
            "myBubble" -> myBubble.intValue = v; "peerBubble" -> peerBubble.intValue = v
            "myAccent" -> myAccent.intValue = v; "myWall" -> myWall.intValue = v
            "pattern" -> pattern.intValue = v
        }
        sp.edit().putInt(pk(key), v).apply()
    }

    fun resetCustom() { listOf("myBubble", "peerBubble", "myAccent", "myWall").forEach { set(it, 0) } }

    private fun shift(c: Color) = lerp(c, Color(0xFFFF66CC), 0.22f)

    /** Накласти вибрані теми й свої кольори на основу. */
    fun apply(base: ChatColors): ChatColors {
        var c = base
        val d = base.dark
        if (accent.intValue in 1 until accents.size) {
            val a = accents[accent.intValue]
            c = c.copy(
                accent = if (d) lerp(a.a, Color.White, 0.18f) else a.a, accent2 = a.b,
                bubbleOut = a.a, outGradient = listOf(a.a, a.b),
            )
        }
        if (wall.intValue in 1 until walls.size) c = c.copy(wallpaper = if (d) walls[wall.intValue].dark else walls[wall.intValue].light)
        if (myAccent.intValue != 0) {
            val x = Color(myAccent.intValue)
            c = c.copy(accent = if (d) lerp(x, Color.White, 0.18f) else x, accent2 = shift(x))
        }
        if (myBubble.intValue != 0) {
            // Свої бульбашки з білим текстом: надто світлий колір трохи затемнюємо, щоб читалось.
            var x = Color(myBubble.intValue)
            if (x.luminance() > 0.45f) x = lerp(x, Color.Black, 0.35f)
            c = c.copy(bubbleOut = x, outGradient = listOf(x, shift(x)))
        }
        if (peerBubble.intValue != 0) {
            val x = Color(peerBubble.intValue)
            c = c.copy(bubbleIn = if (d) lerp(x, Color(0xFF1F1E2B), 0.6f) else lerp(x, Color.White, 0.78f))
        }
        if (myWall.intValue != 0) {
            val x = Color(myWall.intValue)
            c = c.copy(wallpaper = if (d) listOf(lerp(x, Color.Black, 0.82f), lerp(x, Color.Black, 0.72f), lerp(x, Color.Black, 0.86f))
                else listOf(lerp(x, Color.White, 0.86f), lerp(x, Color.White, 0.78f), lerp(x, Color.White, 0.9f)))
        }
        return c
    }
}

// =====================================================================
//  Екран «Теми й кольори»
// =====================================================================

@Composable
fun AppearanceScreen(nav: NavController) {
    val c = LocalChat.current
    val view = LocalView.current
    var pick by remember { mutableStateOf<Pair<String, String>?>(null) }
    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        ScreenHeader(L("Теми й кольори"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            // Живе прев'ю
            Column(Modifier.padding(14.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.wallBrush).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PreviewBubble(L("Привіт! Як тобі нова тема? 😊"), out = false)
                PreviewBubble(L("Дуже гарно! ❤️"), out = true)
                PreviewBubble(L("Тоді лишаємо 🙌"), out = false)
            }

            Section(L("Стиль"))
            SkinPicker()
            Text(
                if (Skins.current.value.colors == null) L("Іконка на робочому столі теж зміниться — коли вийдете із застосунку.")
                else L("Стиль задає шрифт, фактуру та іконку; кольори й фон нижче можна змінити під себе — окремо для кожного стилю. Іконка зміниться, коли вийдете із застосунку."),
                color = c.secondary, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )

            Section(L("Збери свій стиль"))
            MixSection()

            if (Skins.current.value.colors == null) {
            Section(L("Тема"))
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), strong = true, depth = 8.dp).padding(3.dp)) {
                listOf(L("Авто"), L("Світла"), L("Темна")).forEachIndexed { i, l ->
                    val sel = Prefs.theme.intValue == i
                    Text(l, color = if (sel) Color.White else c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f).selFill(sel, RoundedCornerShape(11.dp), c, SolidColor(Color.Transparent))
                            .clickable { Haptic.tick(view); Prefs.setTheme(i) }.padding(vertical = 9.dp))
                }
            }
            }

            Section(L("Колір застосунку"))
            androidx.compose.foundation.lazy.LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(Looks.accents.size) { i ->
                    // перший варіант в інших стилях — власні кольори стилю
                    val ownSkin = i == 0 && Skins.current.value.colors != null
                    val a = if (ownSkin) LocalChatBase.current.let { Looks.Accent(L("Стилю"), it.outGradient.first(), it.outGradient.last()) } else Looks.accents[i]
                    val sel = Looks.accent.intValue == i && Looks.myAccent.intValue == 0 && Looks.myBubble.intValue == 0
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                        Haptic.tick(view); Looks.set("accent", i); Looks.set("myAccent", 0); Looks.set("myBubble", 0)
                    }) {
                        Box(Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(listOf(a.a, a.b)))
                            .then(if (sel) Modifier.border(3.dp, c.text, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                            if (sel) Icon(Lu.Check, null, tint = Color.White)
                        }
                        Text(a.name, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            Section(L("Фон чату"))
            val rows = Looks.walls.indices.chunked(3)
            Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        r.forEach { i ->
                            val w = Looks.walls[i]
                            val cols = if (i == 0) LocalChatBase.current.wallpaper else if (c.dark) w.dark else w.light
                            val sel = Looks.wall.intValue == i && Looks.myWall.intValue == 0
                            Column(Modifier.weight(1f).clickable { Haptic.tick(view); Looks.set("wall", i); Looks.set("myWall", 0) },
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(16.dp)).background(Brush.verticalGradient(cols))
                                    .then(if (sel) Modifier.border(3.dp, c.accent, RoundedCornerShape(16.dp)) else Modifier).padding(8.dp)) {
                                    Box(Modifier.align(Alignment.TopStart).width(46.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.bubbleIn))
                                    Box(Modifier.align(Alignment.CenterEnd).width(52.dp).height(14.dp).then(if (c.neonOut) Modifier.neonSurface(RoundedCornerShape(7.dp), c.outGradient, 0.dp, 1.2.dp) else Modifier.clip(RoundedCornerShape(7.dp)).background(c.outBrush)))
                                    Box(Modifier.align(Alignment.BottomStart).width(36.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.bubbleIn))
                                }
                                Text(w.name, color = if (sel) c.accent else c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        repeat(3 - r.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .clickable { Haptic.tick(view); Looks.set("pattern", 1 - Looks.pattern.intValue) }
                    .padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("Візерунок"), color = c.text, fontSize = 15.sp)
                        Text(L("Серця й іскри в кольорі теми"), color = c.secondary, fontSize = 12.sp)
                    }
                    androidx.compose.material3.Switch(Looks.pattern.intValue == 1, { Haptic.tick(view); Looks.set("pattern", if (it) 1 else 0) },
                        colors = dvSwitchColors())
                }
            }

            Section(L("Свої кольори"))
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp)) {
                CustomRow(L("Мої повідомлення"), Looks.myBubble.intValue) { pick = "myBubble" to L("Мої повідомлення") }
                CustomRow(L("Повідомлення співрозмовника"), Looks.peerBubble.intValue) { pick = "peerBubble" to L("Повідомлення співрозмовника") }
                CustomRow(L("Акцент (кнопки, посилання)"), Looks.myAccent.intValue) { pick = "myAccent" to L("Акцент") }
                CustomRow(L("Фон чату"), Looks.myWall.intValue) { pick = "myWall" to L("Фон чату") }
            }
            Text(L("Скинути свої кольори"), color = c.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 24.dp, top = 14.dp).clickable { Haptic.tick(view); Looks.resetCustom() }.padding(4.dp))

            Section(L("Печатка"))
            val sctx = androidx.compose.ui.platform.LocalContext.current
            val sealImg = remember(Seal.version.intValue) { Seal.preview(sctx) }
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp)
                .clickable { Haptic.tick(view); nav.navigate("seal") }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L("Моя печатка"), color = c.text, fontSize = 16.sp)
                    Text(if (sealImg == null) L("Намалюйте, візьміть фото або згенеруйте") else L("Ставиться на повідомлення одним дотиком"),
                        color = c.secondary, fontSize = 12.sp)
                }
                if (sealImg != null) androidx.compose.foundation.Image(sealImg, null, Modifier.size(40.dp))
                else Icon(Lu.ChevronRight, null, tint = c.secondary)
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
    pick?.let { (key, title) -> ColorPickDialog(title, key) { pick = null } }
}

/** Вибір стилю: плитки-мініатюри з фоном, бульбашками, акцентом і назвою шрифтом стилю. */
@Composable
private fun SkinPicker() {
    val c = LocalChat.current
    val view = LocalView.current
    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Skins.all.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { s ->
                    val sel = Skins.current.value.id == s.id
                    val (bg, inB, outB, acc) = s.swatch
                    Column(Modifier.weight(1f).clickable { Haptic.tick(view); Skins.set(s.id) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(16.dp)).background(bg)
                            .border(if (sel) 3.dp else 1.dp, if (sel) c.accent else acc.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(9.dp)) {
                            // міні-іконка стилю
                            Box(Modifier.align(Alignment.TopStart).size(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(Brush.linearGradient(listOf(outB, acc))))
                            Box(Modifier.align(Alignment.CenterStart).padding(top = 6.dp).width(44.dp).height(13.dp).clip(RoundedCornerShape(7.dp)).background(inB))
                            Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 4.dp).width(50.dp).height(13.dp).clip(RoundedCornerShape(7.dp)).background(outB))
                            if (sel) Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                                Icon(Lu.Check, null, tint = if (c.accent.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(13.dp))
                            }
                        }
                        Text(s.name, color = if (sel) c.accent else c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            fontFamily = s.display() ?: s.font(), maxLines = 1, modifier = Modifier.padding(top = 5.dp))
                        Text(s.desc, color = c.secondary, fontSize = 10.5.sp, lineHeight = 13.sp, maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * «Збери свій стиль» ([Mix]): основа — вибраний стиль, а бульбашки, кнопки, шрифт і значок — з будь-якого іншого.
 * Кожен рядок — стрічка варіантів; перший — «Як у стилі».
 */
@Composable
private fun MixSection() {
    val c = LocalChat.current
    val view = LocalView.current
    val base = Skins.current.value
    val dark = LocalChatBase.current.dark
    val others = Skins.all.filter { it.id != base.id }
    @Composable
    fun MixRow(title: String, part: Mix.Part, options: List<Pair<String, String>>, note: String? = null) {
        Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
        androidx.compose.foundation.lazy.LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options.size + 1) { i ->
                val v = if (i == 0) null else options[i - 1].first
                val label = if (i == 0) L("Як у стилі") else options[i - 1].second
                val sel = Mix.parts[part] == v
                val skin = if (part == Mix.Part.UI) null else v?.let { id -> Skins.all.firstOrNull { it.id == id } }
                Row(Modifier.selFill(sel, RoundedCornerShape(50), c, SolidColor(c.chip))
                    .dvClickable(pressed = 0.94f) { Haptic.tick(view); Mix.set(part, v) }
                    .padding(start = if (skin != null) 6.dp else 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    // мініатюра стилю: вихідна бульбашка на його фоні
                    if (skin != null) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(skin.swatch[0]).border(1.dp, skin.swatch[3].copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Brush.linearGradient(listOf(skin.swatch[2], skin.swatch[3]))))
                        }
                        Spacer(Modifier.width(7.dp))
                    }
                    Text(label, color = if (sel) Color.White else c.text, fontSize = 13.5.sp, maxLines = 1,
                        fontFamily = if (part == Mix.Part.FONT && skin != null) (skin.display() ?: skin.font()) else null)
                }
            }
        }
        if (note != null) Text(note, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
    }
    Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true).padding(bottom = 14.dp)) {
        Text(L("Основа — «{0}»: фон і панелі. Решту можна взяти з інших стилів — для кожної основи своя збірка.", base.name),
            color = c.secondary, fontSize = 12.5.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        val skins = others.map { it.id to it.name }
        MixRow(L("Бульбашки"), Mix.Part.BUBBLES, skins)
        if (dark) MixRow(L("Кнопки й рамки"), Mix.Part.UI, listOf(Mix.FILL to L("Заливка"), Mix.NEON to L("Неон")))
        MixRow(L("Шрифт"), Mix.Part.FONT, skins)
        MixRow(L("Значок"), Mix.Part.ICON, skins, L("Значок на робочому столі зміниться, коли вийдете із застосунку."))
        if (Mix.parts.isNotEmpty()) Text(L("Скинути збірку"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 6.dp, top = 8.dp).clip(RoundedCornerShape(10.dp))
                .dvClickable { Haptic.tick(view); Mix.reset() }.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** Основа без тем — щоб плитка «Як колір» показувала базовий фон. */
val LocalChatBase = androidx.compose.runtime.staticCompositionLocalOf { LightChat }

@Composable
private fun Section(t: String) {
    Text(t.uppercase(), color = LocalChat.current.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 28.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
private fun PreviewBubble(t: String, out: Boolean) {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth(), contentAlignment = if (out) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(Modifier.widthIn(max = 260.dp).then(if (out && c.neonOut) Modifier.neonSurface(RoundedCornerShape(18.dp), c.outGradient, 8.dp, 1.6.dp) else Modifier.clip(RoundedCornerShape(18.dp)).background(if (out) c.outBrush else SolidColor(c.bubbleIn)))
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(t, color = if (out) c.textOut else c.text, fontSize = 15.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text("21:30", color = if (out) c.metaOut else c.metaIn, fontSize = 11.sp, maxLines = 1, softWrap = false)
            if (out) Icon(Lu.CheckCheck, null, tint = Color(0xFF5FF3EC), modifier = Modifier.padding(start = 2.dp).size(15.dp))
        }
    }
}

@Composable
private fun CustomRow(title: String, value: Int, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (value == 0) Text(L("як у темі"), color = c.secondary, fontSize = 13.sp)
        else Box(Modifier.size(26.dp).clip(CircleShape).background(Color(value)).border(1.dp, c.divider, CircleShape))
    }
}

@Composable
private fun ColorPickDialog(title: String, key: String, onClose: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    DvAlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Looks.swatches.chunked(6).forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        r.forEach { col ->
                            Box(Modifier.size(36.dp).clip(CircleShape).background(col).border(1.dp, c.divider, CircleShape)
                                .clickable { Haptic.tick(view); Looks.set(key, col.toArgb()); onClose() })
                        }
                    }
                }
                Text(L("Відтінок підбирається автоматично, щоб текст лишався читабельним."), color = c.secondary, fontSize = 12.sp)
            }
        },
        confirmButton = { DvTextButton({ Looks.set(key, 0); onClose() }) { Text(L("Як у темі")) } },
        dismissButton = { DvTextButton(onClose) { Text(L("Скасувати")) } }
    )
}
