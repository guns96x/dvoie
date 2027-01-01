package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.L
import kotlin.math.sin
import kotlin.random.Random

internal val ChatColors.horizon get() = look?.horizon == true
private val night = Color(0xFF12182B)

/** Спільний пейзаж. Зберігаємо контури у кеші розміру, нічого не перемальовуємо за таймером. */
internal fun Modifier.lakeside(dim: Float = 0f, heightFraction: Float = 1f, stage: Stage? = null, c: ChatColors? = null, full: Boolean = false) = drawWithCache {
    val w = size.width
    val frame = size.height * heightFraction
    val h = if (full) size.height else minOf(frame, w * .86f)
    val top = if (full) 0f else frame - h
    val k = w / 400f
    if (h > 0f && w > 0f && c != null) stage?.view?.let { v -> stage.place(Space(400f, h / k, minOf(h, w * .55f) / k, c, LifeFx(v, stage.quiet)), k, top, Lives.of(c)) }
    val fade = Brush.verticalGradient(listOf(night, Color.Transparent), endY = h * .35f)
    val water = h * .73f
    val sun = Offset(w * .723f, h * .568f)
    val radius = minOf(w * .060f, h * .115f)
    val sky = Brush.verticalGradient(
        0f to Color(0xFF131A36), .28f to Color(0xFF343866), .52f to Color(0xFF876EA5),
        .69f to Color(0xFFF4A792), .73f to Color(0xFFFFC099),
        .731f to Color(0xFFA4829E), .84f to Color(0xFF444878), 1f to night, endY = h
    )
    val haze = Brush.radialGradient(
        0f to Color(0xFFFFB68C), .28f to Color(0x77FF9D82), 1f to Color(0x00FF8A81),
        center = sun, radius = radius * 4.6f
    )
    val disk = Brush.verticalGradient(listOf(Color(0xFFFFF3D8), Color(0xFFFFBA90)), sun.y - radius, sun.y + radius)
    val rng = Random(28)
    val stars = List(65) { Offset(w * rng.nextFloat(), h * rng.nextFloat() * .49f) }
    fun ridge(floor: Float, points: List<Pair<Float,Float>>, forest: Float = 0f) = ridgePath(w, h, rng, floor, points, forest)
    val far = ridge(.732f, listOf(0f to .51f,.18f to .49f,.30f to .61f,.43f to .55f,
        .51f to .62f,.60f to .59f,.68f to .655f,.75f to .632f,.82f to .58f,.92f to .61f,1f to .48f))
    val middle = ridge(.736f, listOf(0f to .42f,.13f to .52f,.22f to .49f,.37f to .65f,
        .49f to .61f,.64f to .72f,.73f to .73f,.84f to .66f,.94f to .55f,1f to .53f))
    val shore = ridge(.77f, listOf(0f to .58f,.15f to .61f,.28f to .68f,.36f to .655f,
        .55f to .752f,.6f to .77f,.82f to .77f,.93f to .682f,1f to .63f), .033f)
    val near = ridge(1f, listOf(0f to .62f,.15f to .725f,.28f to .753f,.42f to .86f,
        .55f to .91f,.72f to .97f,.87f to .84f,1f to .716f), .084f)
    val dusk = Brush.verticalGradient(listOf(Color.Transparent, night), h * .78f, h)
    val shade = Brush.horizontalGradient(listOf(Color(0x99202A4D),Color.Transparent), endX = w*.66f)
    val reflection = List(68) {
        val d = rng.nextFloat()
        val x = sun.x + (rng.nextFloat()-.5f) * radius * (1.8f - d)
        val y = water + d * h * .18f
        Offset(x,y) to Offset(x + rng.nextFloat()*radius*.58f,y)
    }
    onDrawBehind {
        val lake = stage?.let { it.tick; it.shown.firstOrNull() as? LakeWater }
        drawRect(night)
        if (h <= 0f || w <= 0f) return@onDrawBehind
        withTransform({ translate(0f, top); clipRect(bottom = h) }) {
            drawRect(sky)
            clipRect(bottom = water) {
                drawRect(haze)
                stars.forEachIndexed { i, p ->
                    drawCircle(Color.White, if (i % 7 == 0) .8.dp.toPx() else .45.dp.toPx(), p, .25f + (i%4)*.12f)
                }
                drawCircle(disk, radius, sun)
                drawPath(far, Color(0xFF977A9D))
                drawPath(middle, Color(0xFF595781))
            }
            reflection.forEachIndexed { i, (a,b) ->
                val o = if (lake == null) Offset.Zero else lake.bend(a.x / k, a.y / k).let { Offset(17f * k * it, 4f * k * it) }
                drawLine(Color(0xFFFFCEA8), a + o, b + o, .65.dp.toPx(), alpha = .18f + i%4*.11f)
            }
            if (lake != null) with(crisp()) { scale(k, k, Offset.Zero) { with(lake) { draw() } } }
            drawPath(shore, Color(0xFF31385F))
            drawPath(near, night)
            drawRect(shade)
            drawRect(dusk)
            if (top > 0f) drawRect(fade)
            if (dim > 0f) drawRect(night.copy(alpha = dim))
        }
    }
}

/** Персиковий — лише для головної дії екрана: «новий чат», «додати». Решта акцентів — бузкові. */
internal val HorizonPeach = Color(0xFFFFBEA6)
internal val HorizonInk = Color(0xFF302536)
internal val ChatColors.addBrush: Brush get() = if (horizon) androidx.compose.ui.graphics.SolidColor(HorizonPeach) else brand
internal val ChatColors.onAdd: Color get() = if (horizon) HorizonInk else onBrand

internal enum class InboxFilter { ALL, UNREAD, GROUPS }

@Composable
internal fun InboxFilters(current: InboxFilter, unread: Int, choose: (InboxFilter) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val side = if (bigFont()) 12.dp else 17.dp   // великим шрифтом третій фільтр не вміщався
    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (bigFont()) 6.dp else 8.dp),
        contentPadding = PaddingValues(horizontal = if (bigFont()) 14.dp else 20.dp, vertical = 4.dp)) {
        InboxFilter.entries.forEach { item ->
            item(key = item.name) {
                val selected = current == item
                val name = when (item) {
                    InboxFilter.ALL -> L("Усі")
                    InboxFilter.UNREAD -> L("Непрочитані")
                    InboxFilter.GROUPS -> L("Групи")
                }
                Row(Modifier.clip(CircleShape).background(if (!selected) c.card.copy(alpha = if (c.dark) 1f else .8f) else if (c.horizon) Color(0xFFD5D1FF) else c.accent)
                    .selectable(selected, role = Role.Tab) {
                        if (!selected) { Haptic.tick(view); choose(item) }
                    }.heightIn(min = 40.dp).padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = if (selected) c.onAccent else c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (item == InboxFilter.UNREAD && unread > 0) {
                        Spacer(Modifier.width(7.dp))
                        RollingCount(unread, if (selected) c.onAccent else if (c.horizon) c.accent2 else c.accent, 14.sp, FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun BottomDock(current: Int, modifier: Modifier, unread: Int, go: (Int) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val destinations = listOf(Lu.MessageCircle to L("Чати"), Lu.Phone to L("Дзвінки"),
        Lu.NotebookPen to L("Нотатки"), Lu.Settings to L("Налаштування"))
    // Вибрана вкладка — не вужча, ніж треба її назві («Налаштування» на вузькому екрані лишалось «Нал…»), а решті — не менш як по 48 dp на палець
    val room = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 38.dp
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp)
        .glass(RoundedCornerShape(30.dp), strong = true, depth = 20.dp).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
        destinations.forEachIndexed { i, (icon, label) ->
            val on = i == current
            Row(Modifier.then(if (on) Modifier.widthIn(min = room * 0.38f, max = room - 144.dp) else Modifier.weight(1f)).clip(CircleShape)
                .background(if (!on) Color.Transparent else if (c.horizon) Color(0xFF393F68) else c.accent.copy(alpha = if (c.dark) .24f else .12f))
                .selectable(on, role = Role.Tab) { Haptic.tick(view); go(i) }
                .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Box {
                    Icon(icon, label, tint = if (!on) c.secondary else if (c.horizon) Color(0xFFDBD8FF) else if (c.dark) c.accent else c.text, modifier = with(DockFx) { Modifier.dockIcon(i) }.size(22.dp))
                    if (i == 0 && unread > 0 && !on) Box(Modifier.align(Alignment.TopEnd).hopOnMore(unread, 6.dp).size(8.dp)
                        .background(if (c.horizon) Color(0xFFFFB39E) else c.accent, CircleShape))
                }
                if (on) FitText(label, 13f, 10.5f, 1.25f, androidx.compose.material3.LocalTextStyle.current.copy(color = c.text, fontWeight = FontWeight.SemiBold), Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
internal fun Modifier.nightBackdrop(): Modifier {
    NightBars()
    val c = LocalChat.current.let { if (it.dark) it else DarkChat }
    return then(androidx.compose.runtime.remember(c) { Modifier.auroraStatic(c).scene(c, dim = .36f) })
}
