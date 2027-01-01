package ua.dvoie.chat.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import android.content.Context
import android.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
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

/** Смайликів у ряду: великим шрифтом — менше й більших (на решті екрана все виросло, а вони лишались дрібними). */
@Composable
private fun columns() = if (bigFont(1.5f)) 6 else 8

/** Останні вставлені смайлики: свої, а на перший раз — ті, що назбирала попередня панель. */
object EmojiRecents {
    private const val MAX = 24
    private fun sp(ctx: Context) = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
    fun load(ctx: Context): List<String> = (sp(ctx).getString("recentEmoji", null)
        ?: ctx.getSharedPreferences("androidx.emoji2.emojipicker.preferences", Context.MODE_PRIVATE).getString("pref_key_recent_emoji", "")!!.replace(",", " "))
        .split(" ").filter { it.isNotBlank() }.take(MAX)

    fun used(ctx: Context, e: String) = sp(ctx).edit().putString("recentEmoji", (listOf(e) + (load(ctx) - e)).take(MAX).joinToString(" ")).apply()
}

/** Слова до смайликів українською й англійською (assets/emoji_words.txt, tools/emoji_words.py). */
object EmojiWords {
    @Volatile private var cache: Map<String, List<String>>? = null

    suspend fun load(ctx: Context): Map<String, List<String>> = cache ?: withContext(Dispatchers.IO) {
        ctx.assets.open("emoji_words.txt").bufferedReader().useLines { parse(it) }.also { cache = it }
    }

    fun parse(lines: Sequence<String>): Map<String, List<String>> = lines.filter { '\t' in it }.associate { l ->
        l.substringBefore('\t') to l.substringAfter('\t').split(' ', '|').filter { it.isNotEmpty() }
    }

    fun bare(e: String) = e.replace("\uFE0F", "")

    /** Кожне слово запиту — початок якогось слова смайлика; повні збіги й збіги в назві — першими. */
    fun find(all: List<String>, words: Map<String, List<String>>, q: String): List<String> {
        val need = q.lowercase().replace('\'', 'ʼ').replace('’', 'ʼ').split(' ', ',').filter { it.isNotBlank() }
        if (need.isEmpty()) return emptyList()
        return all.mapNotNull { e ->
            if (bare(e) == bare(q.trim())) return@mapNotNull e to -1
            val w = words[bare(e)] ?: return@mapNotNull null
            var score = 0
            for (n in need) {
                val exact = w.indexOf(n)
                val i = if (exact >= 0) exact else w.indexOfFirst { it.startsWith(n) }
                if (i < 0) return@mapNotNull null
                score += minOf(i, 12) + if (exact >= 0) 0 else 6
            }
            e to score
        }.sortedBy { it.second }.map { it.first }
    }
}

/** Знайдені смайлики замість повної сітки. */
@Composable
fun EmojiFound(q: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val found by produceState<List<EmojiData.Item>?>(null, q) {
        val all = EmojiData.load(ctx).flatMap { it.items }.associateBy { it.emoji }
        val words = EmojiWords.load(ctx)
        value = withContext(Dispatchers.Default) { EmojiWords.find(all.keys.toList(), words, q).take(120).mapNotNull(all::get) }
    }
    val list = found ?: return
    if (list.isEmpty()) { Hint(L("Нічого не знайдено")); return }
    LazyVerticalGrid(GridCells.Fixed(columns()), modifier.fillMaxSize()) { items(list.size, key = { list[it].emoji }) { EmojiCell(list[it], fly = true, onPick = onPick) } }
}

/** Клітинка смайлика: на дотик він «підстрибує»; довге натискання — відтінки шкіри, якщо є. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiCell(it: EmojiData.Item, modifier: Modifier = Modifier, fly: Boolean = false, onPick: (String) -> Unit) {
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val size = with(LocalDensity.current) { (216f / columns()).dp.toSp() }   // за клітинкою, а не за шрифтом телефона — інакше не влізе в неї
    var tones by remember(it) { mutableStateOf<List<String>?>(null) }
    var pop by remember(it) { mutableStateOf<Animatable<Float, *>?>(null) }
    val mark = c.secondary.copy(alpha = 0.5f)
    Box(
        // чутлива вся клітинка (без clip): з колом дотик у кут між смайликами пропадав
        modifier.aspectRatio(1f).then(if (fly) Modifier.onPlaced { p -> at[0] = p } else Modifier).combinedClickable(
            interactionSource = null, indication = ripple(bounded = false, radius = 22.dp),
            onClick = {
                onPick(it.emoji)
                if (fly) at[0]?.takeIf { p -> p.isAttached }?.let { p -> EmojiFly.start(it.emoji, p.localToWindow(Offset(p.size.width / 2f, p.size.height / 2f))) }
                val a = Animatable(0.72f); pop = a
                scope.launch { a.animateTo(1f, spring(0.32f, 620f)) }
            },
            onLongClick = if (it.variants.isEmpty()) null else ({ Haptic.long(view); tones = EmojiData.supported(it.variants) }),
        ).then(if (it.variants.isEmpty()) Modifier else Modifier.drawBehind {
            // крапка — є відтінки
            drawCircle(mark, 1.5.dp.toPx(), Offset(this.size.width - 8.dp.toPx(), this.size.height - 8.dp.toPx()))
        }),
        contentAlignment = Alignment.Center,
    ) {
        Text(it.emoji, fontSize = size, maxLines = 1, modifier = pop?.let { a -> Modifier.graphicsLayer { scaleX = a.value; scaleY = a.value } } ?: Modifier)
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

/**
 * Усі смайлики одним суцільним списком, без заголовків. Угорі значки типів: під час гортання
 * підсвічується той, чиї смайлики на екрані, а дотик переносить до свого типу. [recents] — перші ряди «Недавні».
 * [height] == null — на всю доступну висоту.
 */
@Composable
fun EmojiGrid(height: Dp?, modifier: Modifier = Modifier, recents: List<String> = emptyList(), pull: PanelPull? = null, onPick: (String) -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val cats by produceState(EmojiData.ready ?: emptyList()) { value = EmojiData.load(ctx) }
    val grid = rememberLazyGridState()
    val cols = columns()
    val last = remember(recents, cols) { recents.take(cols * 2).map { EmojiData.Item(it, emptyList()) } }
    val shift = (last.size + cols - 1) / cols * cols   // «Недавні» займають цілі ряди
    // Списки типів ідуть упритул, тож у рядку можуть бути кінець одного й початок іншого — дивимось на кінець першого видимого рядка
    val current by remember(shift) {
        derivedStateOf {
            val i = grid.firstVisibleItemIndex + cols - 1 - shift
            if (i < 0) -1 else cats.indexOfLast { it.start <= i }.coerceAtLeast(0)
        }
    }
    val all = remember(cats) { cats.flatMap { it.items } }
    // панель під полем вводу сховали — наступного разу знову від початку
    if (pull != null) { val live = pull.live; LaunchedEffect(live) { if (!live) grid.scrollToItem(0) } }
    val first = if (shift > 0) -1 else 0
    val lit by animateFloatAsState((current - first).toFloat(), spring(0.72f, 460f), label = "cat")

    Column(modifier.fillMaxWidth().then(if (height != null) Modifier.height(height) else Modifier.fillMaxSize())) {
        // підкладка вибраного типу переїжджає, а не блимає з місця на місце
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).drawBehind {
            if (cats.isNotEmpty()) { val w = size.width / (cats.size - first); drawCircle(c.accent.copy(alpha = 0.18f), 18.dp.toPx(), Offset((lit + 0.5f) * w, size.height / 2)) }
        }, verticalAlignment = Alignment.CenterVertically) {
            for (i in first..cats.lastIndex) {
                val on = i == current
                Box(
                    Modifier.weight(1f).height(44.dp).clickable(
                        interactionSource = null, indication = null,
                    ) { Haptic.tick(view); scope.launch { grid.scrollToItem(if (i < 0) 0 else cats[i].start + shift) } }.semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        val tint = if (on) c.accent else c.secondary
                        if (i < 0) Icon(Lu.History, L("Недавні"), tint = tint, modifier = Modifier.size(20.dp))
                        else Icon(painterResource(cats[i].icon), cats[i].name, tint = tint, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), grid) {
            if (cats.isNotEmpty()) items(shift, contentType = { 0 }) { i -> last.getOrNull(i)?.let { EmojiCell(it, Modifier.rises(pull, grid, i, cols), pull != null, onPick) } }
            items(all.size, contentType = { 0 }) { EmojiCell(all[it], Modifier.rises(pull, grid, it + shift, cols), pull != null, onPick) }
        }
    }
}

/** Ряди виринають один за одним слідом за пальцем, що тягне панель; лише шар малювання — розкладка стоїть на місці. */
private fun Modifier.rises(p: PanelPull?, grid: LazyGridState, index: Int, cols: Int): Modifier = if (p == null) this else graphicsLayer {
    val f = p.h / p.half
    if (f < 1f) {
        val row = ((index - grid.firstVisibleItemIndex) / cols).coerceIn(0, 6)
        val k = ((f - 0.12f - row * 0.09f) / 0.34f).coerceIn(0f, 1f); val e = 1f - (1f - k) * (1f - k)
        alpha = e; translationY = (1f - e) * 30.dp.toPx(); scaleX = 0.6f + 0.4f * e; scaleY = scaleX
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
        Text(L("Подвійний дотик по повідомленню ставить {0}", Prefs.doubleTap.value), color = c.text, fontSize = 16.sp, lineHeight = 22.sp,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp))
        EmojiGrid(380.dp, Modifier.padding(horizontal = 8.dp)) { Haptic.confirm(view); Prefs.setDoubleTap(it); onClose() }
    }
}
