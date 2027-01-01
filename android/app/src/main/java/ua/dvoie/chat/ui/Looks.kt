package ua.dvoie.chat.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.addOutline
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController

/** Теми: колір застосунку, фон чату і свої кольори. Усе накладається на світлу/темну основу. */
object Looks {
    data class Accent(val name: String, val a: Color, val b: Color)
    data class Wall(val name: String, val light: List<Color>, val dark: List<Color>)

    private val fixed = listOf(
        Accent(L("Фіолет"), Color(0xFF7C5CFF), Color(0xFFB45BF2)),
        Accent(L("Ніч"), Color(0xFF5B3FE0), Color(0xFFE06BC8)),
        Accent(L("Океан"), Color(0xFF2F80ED), Color(0xFF3CC4E8)),
        Accent(L("Смарагд"), Color(0xFF12A97A), Color(0xFF3BC9A4)),
        Accent(L("Захід"), Color(0xFFF2545B), Color(0xFFFF9F43)),
        Accent(L("Рожевий"), Color(0xFFE64980), Color(0xFFFF7EB3)),
        Accent(L("Графіт"), Color(0xFF4A5568), Color(0xFF8B95A5)),
    )

    private var app: Context? = null
    /**
     * Кольори акценту: свої + «Системний» (Material You, Android 12+) — береться зі шпалер телефона щоразу наново,
     * тож змінили шпалери — змінився й колір. Стоїть останнім, щоб номери збережених варіантів не зсувались.
     */
    val accents: List<Accent> get() {
        val ctx = app ?: return fixed
        if (android.os.Build.VERSION.SDK_INT < 31) return fixed
        return runCatching {
            fixed + Accent(L("Системний"), Color(ctx.getColor(android.R.color.system_accent1_500)),
                Color(ctx.getColor(android.R.color.system_accent3_400)))
        }.getOrDefault(fixed)
    }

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
        app = ctx.applicationContext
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
        val all = accents
        if (accent.intValue in 1 until all.size) {
            val a = all[accent.intValue]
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
        // колір може бути який завгодно, а читатись має завжди: бульбашку відсуваємо від її літер, акцент — від карток, на яких ним пишуть
        c = c.copy(outGradient = c.outGradient.map { Ink.under(it, c.textOut) }, accent = Ink.on(c.accent, listOf(c.card, c.list), Ink.TIME))
        return c.copy(metaOut = c.marks.time)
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
    var opening by remember { mutableStateOf<Opening?>(null) }
    Box(Modifier.fillMaxSize()) {
    // тема на весь екран: нижнього екрана для TalkBack зараз немає
    Column(Modifier.fillMaxSize().then(if (opening != null) Modifier.clearAndSetSemantics { } else Modifier).auroraStatic(c)) {
        ScreenHeader(L("Теми й кольори"), { nav.back() })
        val scroll = rememberScrollState()
        val part = rememberParts(8, atOnce = scroll.value > 0)   // повернулись на те саме місце — потрібне все й одразу
        Column(Modifier.fillMaxSize().fadeNav().verticalScroll(scroll).padding(bottom = 24.dp).navigationBarsPadding()) {
            // Живе прев'ю
            Column(Modifier.padding(14.dp).fillMaxWidth().clip(Rd.l)
                .background(c.wallBrush).then(androidx.compose.runtime.remember(c, Looks.wall.intValue, Looks.myWall.intValue) { if (Looks.wall.intValue == 0 && Looks.myWall.intValue == 0) Modifier.scene(c, .48f) else Modifier }).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChatText { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PreviewBubble(L("Привіт! Як тобі нова тема? 😊"), out = false)
                    PreviewBubble(L("Дуже гарно! ❤️"), out = true)
                    PreviewBubble(L("Тоді лишаємо 🙌"), out = false)
                } }
            }

            Section(L("Розмір тексту в чаті"))
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("А", color = c.secondary, fontSize = spUpTo(14f, 1f), fontWeight = FontWeight.SemiBold)   // guard:hard-text літера-зразок розміру
                androidx.compose.material3.Slider(Prefs.chatScale.floatValue, { v -> (Math.round(v * 20) / 20f).let { if (it != Prefs.chatScale.floatValue) { Haptic.tick(view); Prefs.setChatScale(it) } } },
                    valueRange = Prefs.CHAT_SCALE, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.divider),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = L("Розмір тексту в чаті") })
                Text("А", color = c.text, fontSize = spUpTo(24f, 1f), fontWeight = FontWeight.SemiBold)   // guard:hard-text літера-зразок розміру
                Text("${Math.round(Prefs.chatScale.floatValue * 100)}%", color = c.secondary, fontSize = 13.sp, maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.padding(start = 6.dp).widthIn(min = 44.dp).clearAndSetSemantics { })   // без відступу великим шрифтом виходило «A100%»
            }

            Section(L("Стиль"))
            SkinPicker(rows = part, busy = opening != null, moving = { scroll.isScrollInProgress }) { opening = it }
            if (part < 6) return@Column
            Text(L("Дотик — увімкнути. Утримайте плитку — пограти з темою на весь екран."), color = c.secondary, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
            Text(
                if (c.horizon) L("Кольори й фон «Обрію» можна змінювати окремо. Іконка стандартна.")
                else if (Skins.current.value.colors == null) L("Іконка на робочому столі також зміниться після виходу із застосунку.")
                else L("Стиль визначає шрифт, фактуру та іконку. Кольори й фон нижче налаштовуються окремо для кожного стилю. Іконка зміниться після виходу із застосунку."),
                color = c.secondary, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )

            if (Skins.current.value.colors == null) {
            Section(L("Тема"))
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(Rd.s, strong = true, depth = 8.dp).padding(3.dp)) {
                listOf(L("Авто"), L("Світла"), L("Темна")).forEachIndexed { i, l ->
                    val sel = Prefs.theme.intValue == i
                    Text(l, color = if (sel) c.onBrand else c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (sel) c.brand else SolidColor(Color.Transparent))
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

            if (part < 7) return@Column
            Section(L("Фон чату"))
            val LkCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
            var ownWall by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            val rows = Looks.walls.indices.chunked(3)
            Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        r.forEach { i ->
                            val w = Looks.walls[i]
                            val cols = if (i == 0) LocalChatBase.current.wallpaper else if (c.dark) w.dark else w.light
                            val sel = Looks.wall.intValue == i && Looks.myWall.intValue == 0
                            Column(Modifier.weight(1f).clickable { Haptic.tick(view); Looks.set("wall", i); Looks.set("myWall", 0); Backdrop.drop(LkCtx, Backdrop.ALL) },   // вибрали інший фон — своє фото на всіх чатах йому поступається
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().aspectRatio(0.8f).clip(Rd.m).background(Brush.verticalGradient(cols))
                                    .then(if (sel) Modifier.border(3.dp, c.accent, Rd.m) else Modifier).padding(8.dp)) {
                                    Box(Modifier.align(Alignment.TopStart).width(46.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.bubbleIn))
                                    Box(Modifier.align(Alignment.CenterEnd).width(52.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.outBrush))
                                    Box(Modifier.align(Alignment.BottomStart).width(36.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c.bubbleIn))
                                }
                                Text(w.name, color = if (sel) c.accent else c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        repeat(3 - r.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(Rd.m).clickable { Haptic.tick(view); ownWall = true }.padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("Своє фото"), color = c.text, fontSize = 15.sp)
                        Text(L("На всіх чатах. Для одного — у самому чаті: шторка вгорі → «Фон»"), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Icon(Lu.Image, null, tint = c.accent)
                }
                if (ownWall) BackdropSheet(Backdrop.ALL) { ownWall = false }
                Row(Modifier.fillMaxWidth().clip(Rd.m)
                    .clickable { Haptic.tick(view); Looks.set("pattern", 1 - Looks.pattern.intValue) }
                    .padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(L("Візерунок"), color = c.text, fontSize = 15.sp)
                        Text(L("Серця й іскри в кольорі теми"), color = c.secondary, fontSize = 12.sp)
                    }
                    OnOff(Looks.pattern.intValue == 1, { Haptic.tick(view); Looks.set("pattern", if (it) 1 else 0) })
                }
            }

            if (part < 8) return@Column
            Section(L("Свої кольори"))
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp)) {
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
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp)
                .clickable { Haptic.tick(view); nav.navigate("seal") }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L("Моя печатка"), color = c.text, fontSize = 16.sp)
                    Text(if (sealImg == null) L("Намалюйте або візьміть фото") else L("Ставиться на повідомлення одним дотиком"),
                        color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                }
                if (sealImg != null) androidx.compose.foundation.Image(sealImg, null, Modifier.size(40.dp))
                else Icon(Lu.ChevronRight, null, tint = c.secondary)
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }
    opening?.let { o -> androidx.compose.runtime.key(o) { BloomLayer(o) { opening = null } } }
    }
    pick?.let { (key, title) -> ColorPickDialog(title, key) { pick = null } }
}

/** Вибір стилю: плитки-мініатюри з фоном, бульбашками, акцентом і назвою шрифтом стилю. */
@Composable
private fun SkinPicker(/** Скільки рядів плиток уже будувати ([rememberParts]). */ rows: Int, /** Тема саме розкривається: плитки спочивають, дотики чекають. */ busy: Boolean, moving: () -> Boolean, open: (Opening) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val show = rememberTileShow(rest = busy, moving = moving)
    val cols = if (bigFont()) 2 else 3   // великим шрифтом описи не вміщались у третину екрана
    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Skins.all.chunked(cols).take(rows).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { s ->
                    val sel = Skins.current.value.id == s.id
                    val (bg, inB, outB, acc) = s.swatch
                    val pal = s.colors ?: when (Prefs.theme.intValue) { 1 -> LightChat; 2 -> DarkChat; else -> if (androidx.compose.foundation.isSystemInDarkTheme()) DarkChat else LightChat }   // як у DvoieTheme
                    val stage = rememberStage(pal, quiet = true)
                    val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
                    fun from() = at[0]?.takeIf { it.isAttached }?.boundsInRoot()
                    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                    Column(Modifier.weight(1f).combinedClickable(interactionSource = touch, indication = androidx.compose.foundation.LocalIndication.current, enabled = !busy, onClickLabel = L("Увімкнути цю тему"), onLongClickLabel = L("Пограти з темою"),
                        onLongClick = { from()?.let { Haptic.long(view); open(Opening(s, pal, it, play = true)) } }) {
                        Haptic.tick(view); val f = from()
                        // «Прибрати анімації» чи тема вже ця — без вистави
                        if (sel) Unit else if (f == null || Stage.still(view)) Skins.set(s.id) else open(Opening(s, pal, f, play = false)) }.semantics { selected = sel },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(0.82f).onGloballyPositioned { at[0] = it }.clip(Rd.m).background(bg)
                            .then(show.tile(s.id, pal, stage)).then(rememberScene(pal, heightFraction = .62f, stage = stage))
                            .border(if (sel) 3.dp else 1.dp, if (sel) c.accent else acc.copy(alpha = 0.35f), Rd.m).holdFrame(touch, acc)
                            .padding(9.dp)) {
                            // міні-іконка стилю
                            if (!pal.scenic) Box(Modifier.align(Alignment.TopStart).size(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(Brush.linearGradient(listOf(outB, acc))))
                            Box(Modifier.align(Alignment.CenterStart).padding(top = 6.dp).width(44.dp).height(13.dp).clip(RoundedCornerShape(7.dp)).background(inB))
                            Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 4.dp).width(50.dp).height(13.dp).clip(RoundedCornerShape(7.dp)).background(outB))
                            if (sel) Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                                Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(13.dp))
                            }
                        }
                        Text(s.name, color = if (sel) c.accent else c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            fontFamily = s.display() ?: s.font(), maxLines = 1, modifier = Modifier.padding(top = 5.dp))
                        Text(s.desc, color = c.secondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Плитку тримають — рамка обводиться навколо неї й замикається саме тоді, коли відкриється гра: видно, що далі щось буде, і скільки ще тримати.
 * Сама плитка не рухається (власник, 29.12.2026). Відпустили раніше — рамка тане.
 */
@Composable
private fun Modifier.holdFrame(touch: androidx.compose.foundation.interaction.InteractionSource, color: Color): Modifier {
    val view = LocalView.current; val whole = androidx.compose.ui.platform.LocalViewConfiguration.current.longPressTimeoutMillis
    val round = remember { androidx.compose.animation.core.Animatable(0f) }; val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(touch) {
        touch.interactions.collectLatest { i ->
            if (i is androidx.compose.foundation.interaction.PressInteraction.Press) {
                if (Stage.still(view)) return@collectLatest
                round.snapTo(0f); shown.snapTo(0f); delay(60)   // короткий дотик рамки не вмикає; ще ~100 мс система чекала, чи це не гортання
                shown.snapTo(1f); round.animateTo(1f, androidx.compose.animation.core.tween((whole - 160L).toInt().coerceAtLeast(120), easing = androidx.compose.animation.core.LinearEasing))
            } else shown.animateTo(0f, androidx.compose.animation.core.tween(180))
        }
    }
    return drawWithCache {
        val w = 3.dp.toPx(); val m = androidx.compose.ui.graphics.PathMeasure(); val part = androidx.compose.ui.graphics.Path()
        val o = Rd.m.createOutline(androidx.compose.ui.geometry.Size(size.width - w, size.height - w), layoutDirection, this)
        m.setPath(androidx.compose.ui.graphics.Path().apply { addOutline(o); translate(Offset(w / 2, w / 2)) }, false)
        val line = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        onDrawWithContent {
            drawContent(); val a = shown.value; if (a <= 0f) return@onDrawWithContent
            part.rewind(); m.getSegment(0f, m.length * round.value, part, true); drawPath(part, color, alpha = a, style = line)
        }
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
        Row(Modifier.widthIn(max = 260.dp).clip(Rd.m).background(if (out) c.outBrush else SolidColor(c.bubbleIn))
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(t, color = if (out) c.textOut else c.text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text("21:30", color = if (out) c.metaOut else c.metaIn, fontSize = 11.sp, maxLines = 1, softWrap = false)
            if (out) Icon(Lu.CheckCheck, null, tint = c.metaOut.copy(alpha = 1f), modifier = Modifier.padding(start = 2.dp).size(15.dp))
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
    GlassDialog(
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
                Text(L("Відтінок добирається автоматично, щоб текст залишався розбірливим."), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        },
        confirmButton = { TextButton({ Looks.set(key, 0); onClose() }) { Text(L("Як у темі")) } },
        dismissButton = { TextButton(onClose) { Text(L("Скасувати")) } }
    )
}
