package ua.dvoie.chat.ui

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.L
import androidx.emoji2.emojipicker.R as EmojiR

/**
 * Швидкі реакції — вузька смужка вгорі меню повідомлення (рішення власника 12.12.2026).
 * Новий смайлик стає в кінець; що частіше ним користуються, то ближче він до початку. Хто в кінці й давно не потрібен —
 * поступається місцем наступному новому й зникає зі смужки (його лічильник пам'ятаємо: повернеться — стане на своє місце).
 */
object QuickReactions {
    /** Стільки вміщається в один рядок навіть на вузькому телефоні — без гортання. */
    const val SLOTS = 7
    private const val MAX_COUNT = 40
    private const val REMEMBER = 60
    private val DEFAULT = listOf("❤️", "👍", "😂", "🥰", "😍", "🔥", "😘")

    /** [order] — смужка зліва направо; [counts] — скільки разів ставили (і тих, що вже випали). */
    data class State(val order: List<String>, val counts: Map<String, Int>)

    /** Початкова смужка: нещодавні зі старої версії, далі звичні. Стартові лічильники — щоб новий не стрибнув одразу на початок. */
    fun start(recent: List<String> = emptyList()): State {
        val order = (recent + DEFAULT).distinct().take(SLOTS)
        return State(order, order.withIndex().associate { (i, e) -> e to SLOTS - i })
    }

    fun use(s: State, e: String): State {
        var counts = s.counts + (e to (s.counts[e] ?: 0) + 1)
        val order = (if (e in s.order) s.order else s.order.take(SLOTS - 1) + e).toMutableList()
        var i = order.indexOf(e)
        while (i > 0 && (counts[order[i - 1]] ?: 0) <= counts.getValue(e)) { order[i] = order[i - 1]; order[i - 1] = e; i-- }
        // старі улюблені не тримають місце вічно: час від часу лічильники меншають удвічі, порядок лишається
        if (counts.getValue(e) >= MAX_COUNT) counts = counts.mapValues { it.value / 2 }
        if (counts.size > REMEMBER) counts = counts.entries.sortedByDescending { if (it.key in order) Int.MAX_VALUE else it.value }.take(REMEMBER / 2).associate { it.toPair() }
        return State(order, counts)
    }

    fun encode(s: State): String = (s.order + (s.counts.keys - s.order.toSet())).joinToString(" ") { "$it=${s.counts[it] ?: 0}" }

    fun decode(t: String?): State? {
        val all = t?.split(" ")?.mapNotNull { p -> p.substringAfterLast('=', "").toIntOrNull()?.let { p.substringBeforeLast('=') to it } } ?: return null
        if (all.size < SLOTS) return null
        return State(all.take(SLOTS).map { it.first }, all.toMap())
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun load(ctx: Context): State = decode(sp(ctx).getString("quickReactions", null))
        ?: start(sp(ctx).getString("recentReactions", "")!!.split(" ").filter { it.isNotBlank() })

    fun used(ctx: Context, e: String) = sp(ctx).edit().putString("quickReactions", encode(use(load(ctx), e))).remove("recentReactions").apply()
}

/** Смайлики за типами — з даних бібліотеки emoji2-emojipicker (Apache-2.0); чого немає у шрифті телефона, не показуємо. */
object EmojiData {
    class Item(val emoji: String, val variants: List<String>)
    class Category(val name: String, val icon: Int, val start: Int, val items: List<Item>)

    @Volatile private var cache: List<Category>? = null
    val ready: List<Category>? get() = cache

    suspend fun load(ctx: Context): List<Category> = cache ?: withContext(Dispatchers.Default) {
        val paint = Paint()
        var start = 0
        files().map { (name, icon, raw) ->
            val items = ctx.resources.openRawResource(raw).bufferedReader().useLines { lines ->
                lines.mapNotNull { l ->
                    val row = l.split(',').filter { it.isNotBlank() }
                    val base = row.firstOrNull { shown(paint, it) } ?: return@mapNotNull null
                    Item(base, if (row.size > 1) row.drop(1) else emptyList())
                }.toList()
            }
            Category(name, icon, start, items).also { start += items.size }
        }.also { cache = it }
    }

    fun supported(list: List<String>): List<String> { val p = Paint(); return list.filter { shown(p, it) } }

    private fun shown(p: Paint, e: String): Boolean = p.hasGlyph(e)

    private fun files() = listOf(
        Triple(L("Усмішки й емоції"), EmojiR.drawable.gm_filled_emoji_emotions_vd_theme_24, EmojiR.raw.emoji_category_emotions),
        Triple(L("Люди"), EmojiR.drawable.gm_filled_emoji_people_vd_theme_24, EmojiR.raw.emoji_category_people_gender_inclusive),
        Triple(L("Тварини й природа"), EmojiR.drawable.gm_filled_emoji_nature_vd_theme_24, EmojiR.raw.emoji_category_animals_nature),
        Triple(L("Їжа й напої"), EmojiR.drawable.gm_filled_emoji_food_beverage_vd_theme_24, EmojiR.raw.emoji_category_food_drink),
        Triple(L("Подорожі й місця"), EmojiR.drawable.gm_filled_emoji_transportation_vd_theme_24, EmojiR.raw.emoji_category_travel_places),
        Triple(L("Розваги"), EmojiR.drawable.gm_filled_emoji_events_vd_theme_24, EmojiR.raw.emoji_category_activity),
        Triple(L("Предмети"), EmojiR.drawable.gm_filled_emoji_objects_vd_theme_24, EmojiR.raw.emoji_category_objects),
        Triple(L("Символи"), EmojiR.drawable.gm_filled_emoji_symbols_vd_theme_24, EmojiR.raw.emoji_category_symbols),
        Triple(L("Прапори"), EmojiR.drawable.gm_filled_flag_vd_theme_24, EmojiR.raw.emoji_category_flags),
    )
}

private const val COLUMNS = 8

/**
 * Усі смайлики одним суцільним списком — без «нещодавніх» і заголовків. Угорі значки типів: під час гортання
 * підсвічується той, чиї смайлики на екрані, а дотик переносить до свого типу. Довге натискання — відтінки й варіанти.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EmojiGrid(height: Dp, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val cats by produceState(EmojiData.ready ?: emptyList()) { value = EmojiData.load(ctx) }
    val grid = rememberLazyGridState()
    // Списки типів ідуть упритул, тож у рядку можуть бути кінець одного й початок іншого — дивимось на останній у рядку
    val current by remember {
        derivedStateOf { cats.indexOfLast { it.start <= grid.firstVisibleItemIndex + COLUMNS - 1 }.coerceAtLeast(0) }
    }
    val all = remember(cats) { cats.flatMap { it.items } }
    val size = with(LocalDensity.current) { 27.dp.toSp() }   // від розміру шрифту телефона не залежить — інакше не влізе в клітинку

    Column(modifier.fillMaxWidth().height(height)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            cats.forEachIndexed { i, cat ->
                val on = i == current
                Box(
                    Modifier.weight(1f).height(44.dp).clickable(
                        interactionSource = null, indication = null,
                    ) { Haptic.tick(view); scope.launch { grid.scrollToItem(cat.start) } }.semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(if (on) c.accent.copy(alpha = 0.18f) else Color.Transparent), contentAlignment = Alignment.Center) {
                        Icon(painterResource(cat.icon), cat.name, tint = if (on) c.accent else c.secondary, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        LazyVerticalGrid(GridCells.Fixed(COLUMNS), Modifier.fillMaxSize(), grid) {
            items(all.size, contentType = { 0 }) { i ->
                val it = all[i]
                var tones by remember(it) { mutableStateOf<List<String>?>(null) }
                val mark = c.secondary.copy(alpha = 0.5f)
                Box(
                    // чутлива вся клітинка (без clip): з колом дотик у кут між смайликами пропадав
                    Modifier.aspectRatio(1f).combinedClickable(
                        interactionSource = null, indication = ripple(bounded = false, radius = 22.dp),
                        onClick = { onPick(it.emoji) },
                        onLongClick = if (it.variants.isEmpty()) null else ({ Haptic.long(view); tones = EmojiData.supported(it.variants) }),
                    ).then(if (it.variants.isEmpty()) Modifier else Modifier.drawBehind {
                        // крапка — є відтінки
                        drawCircle(mark, 1.5.dp.toPx(), Offset(this.size.width - 8.dp.toPx(), this.size.height - 8.dp.toPx()))
                    }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(it.emoji, fontSize = size, maxLines = 1)
                    tones?.let { list ->
                        GlassMenu(true, { tones = null }) {
                            list.chunked(6).forEach { row ->
                                Row(Modifier.padding(horizontal = 6.dp)) {
                                    row.forEach { v -> Text(v, fontSize = size, modifier = Modifier.clip(CircleShape).clickable { tones = null; onPick(v) }.padding(6.dp)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Смужка швидких реакцій: усі [QuickReactions.SLOTS] видно одразу. Довге натискання — зробити реакцією на подвійний дотик. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowScope.QuickReactionRow(mine: String?, onPick: (String) -> Unit, onSetDouble: (String) -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val order = remember { QuickReactions.load(ctx).order }   // поки меню відкрите, порядок не стрибає
    val size = with(LocalDensity.current) { 27.dp.toSp() }
    order.forEach { e ->
        Box(
            Modifier.weight(1f).height(42.dp)
                .background(if (mine == e) c.accent.copy(alpha = 0.25f) else Color.Transparent, CircleShape)
                .combinedClickable(interactionSource = null, indication = ripple(bounded = false, radius = 21.dp), onClick = { onPick(e) }, onLongClick = { onSetDouble(e) }),
            contentAlignment = Alignment.Center,
        ) { Text(e, fontSize = size, maxLines = 1, softWrap = false) }
    }
}

/** Налаштування → яку реакцію ставить подвійний дотик по повідомленню. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun DoubleTapSheet(onClose: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    GlassSheet(onDismissRequest = onClose) {
        Text(L("Подвійний дотик по повідомленню ставить {0}", Prefs.doubleTap.value), color = c.text, fontSize = 16.sp,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
        EmojiGrid(380.dp, Modifier.padding(horizontal = 8.dp)) { Haptic.confirm(view); Prefs.setDoubleTap(it); onClose() }
    }
}
