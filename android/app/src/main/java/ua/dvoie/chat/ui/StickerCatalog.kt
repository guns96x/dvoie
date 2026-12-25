package ua.dvoie.chat.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.readUpTo
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Каталог безкоштовних анімованих стікерів (вкладка в панелі стікерів).
 * Набори — анімовані емодзі Noto від Google (CC BY 4.0), зібрані tools/stickers/catalog.py і викладені на наш сайт.
 * «Додати» завантажує набір на телефон як власний (`my:cat-<id>`): далі він працює без інтернету, а стікер іде
 * співрозмовнику наскрізно зашифрованим файлом, як і будь-який свій стікер.
 */
object StickerCatalog {
    const val BASE = "https://dvoie-chat-1611.web.app/stickers/v1/"
    const val CREDIT = "Noto Emoji Animation © Google · CC BY 4.0"

    data class Item(val cp: String, val emoji: String, val kw: List<String>) { val url get() = "$BASE$cp.json" }
    data class Pack(val id: String, val uk: String, val en: String, val tags: List<String>, val cover: String, val bytes: Long, val items: List<Item>) {
        val title get() = if (ua.dvoie.chat.I18n.lang == "uk") uk else en
        val packName get() = "my:cat-$id"
        val coverUrl get() = "$BASE$cover.json"
    }

    private fun cache(ctx: Context) = File(ctx.filesDir, "sticker_catalog.json")

    private fun fetch(url: String, max: Int): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readUpTo(max + 1) }.also { if (it.size > max) error("too big") }
        } finally { c.disconnect() }
    }

    /** Каталог: з кешу (до доби), інакше з сайту; без інтернету — останній збережений. */
    suspend fun load(ctx: Context): List<Pack> = withContext(Dispatchers.IO) {
        val f = cache(ctx)
        val fresh = f.isFile && System.currentTimeMillis() - f.lastModified() < 86_400_000L
        val text = if (fresh) f.readText() else runCatching { fetch(BASE + "catalog.json", 2_000_000).decodeToString().also { f.writeText(it) } }
            .getOrElse { if (f.isFile) f.readText() else throw it }
        parse(text)
    }

    private fun parse(text: String): List<Pack> {
        val arr = JSONObject(text).getJSONArray("packs")
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            val st = p.getJSONArray("stickers")
            val tags = p.optJSONArray("tags")
            Pack(
                p.getString("id").filter { it.isLetterOrDigit() || it == '-' }, p.getJSONObject("title").optString("uk"), p.getJSONObject("title").optString("en"),
                (0 until (tags?.length() ?: 0)).map { tags!!.getString(it) }, p.optString("cover"), p.optLong("bytes"),
                (0 until st.length()).map { k ->
                    val s = st.getJSONObject(k)
                    val kw = s.optJSONArray("kw")
                    Item(s.getString("cp").filter { it.isLetterOrDigit() || it == '_' }, s.optString("e"), (0 until (kw?.length() ?: 0)).map { kw!!.getString(it) })
                }
            )
        }
    }

    /** Увесь набір на телефоні. Перерваний посередині — ще ні: «Додати» докачає решту. */
    fun installed(ctx: Context, p: Pack) = StickerStore.packs(ctx).firstOrNull { it.name == p.packName }?.let { it.stickers.size >= p.items.size } == true

    /** Завантажити набір на телефон. [progress] — скільки стікерів уже є. Повертає назву набору (або null — не вдалося). */
    suspend fun install(ctx: Context, p: Pack, get: (String) -> ByteArray = { fetch(it, 500_000) }, progress: (Int) -> Unit): String? = withContext(Dispatchers.IO) {
        if (installed(ctx, p)) return@withContext p.packName
        val have = StickerStore.packs(ctx).firstOrNull { it.name == p.packName }?.stickers.orEmpty().map { it.id }.toSet()
        val name = if (have.isEmpty()) MyStickers.create(ctx, p.title, fixed = p.packName) else p.packName
        var n = have.size
        for (it in p.items) {
            if (it.cp in have) continue
            val ok = runCatching { MyStickers.addLottie(ctx, name, get(it.url), it.emoji, id = it.cp) }.getOrDefault(false)
            if (ok) { n++; withContext(Dispatchers.Main) { progress(n) } }
        }
        if (n == 0) { MyStickers.delete(ctx, name); null } else name
    }

    /** Пошук: назва й теми набору, слова до кожного стікера, сам емодзі. Набори з більшою кількістю збігів — вище. */
    fun search(packs: List<Pack>, q: String): List<Pair<Pack, List<Item>>> {
        val w = q.trim().lowercase()
        if (w.isEmpty()) return packs.map { it to emptyList() }
        return packs.mapNotNull { p ->
            val hit = p.items.filter { i -> i.emoji == w || i.kw.any { m(it, w) } }
            val packHit = m(p.uk, w) || m(p.en, w) || p.tags.any { m(it, w) }
            if (hit.isEmpty() && !packHit) null else p to hit
        }.sortedByDescending { it.second.size + if (p(it.first, w)) 100 else 0 }
    }
    private fun p(pack: Pack, w: String) = m(pack.uk, w) || m(pack.en, w)
    /** Збіг з початку будь-якого слова («кіт» → «закоханий кіт», «котик»; але «cat» ≠ «communication»). */
    private fun m(text: String, w: String) = text.lowercase().split(' ', '-', '_').any { it.startsWith(w) }
}

/** Вкладка «Каталог» у панелі стікерів. [onInstalled] — назва щойно доданого набору (панель перемикається на нього). */
@Composable
fun StickerCatalogPanel(onInstalled: (String) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var packs by remember { mutableStateOf<List<StickerCatalog.Pack>?>(null) }
    var err by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<StickerCatalog.Pack?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        err = false
        runCatching { StickerCatalog.load(ctx) }.onSuccess { packs = it }.onFailure { err = true }
    }
    fun add(p: StickerCatalog.Pack) {
        if (busy != null) return
        Haptic.tick(view); busy = p.id; done = 0
        scope.launch {
            val name = StickerCatalog.install(ctx, p) { done = it }
            busy = null; tick++
            if (name != null) { Haptic.confirm(view); onInstalled(name) }
            else android.widget.Toast.makeText(ctx, L("Не вдалося завантажити набір. Перевірте інтернет."), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    val list = packs
    when {
        list == null && !err -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
        list == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Hint(L("Не вдалося завантажити каталог. Перевірте інтернет."))
            Text(L("Спробувати ще"), color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.clip(Rd.s).clickable { attempt++ }.padding(horizontal = 16.dp, vertical = 10.dp))
        }
        open != null -> {
            val p = open!!
            val have = remember(p, tick) { StickerCatalog.installed(ctx, p) }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(Rd.s).clickable { open = null }, contentAlignment = Alignment.Center) {
                        Icon(Lu.ArrowLeft, L("Назад"), tint = c.text, modifier = Modifier.size(20.dp))
                    }
                    Text(p.title, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    AddButton(have, busy == p.id, done, p.items.size) { add(p) }
                }
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(p.items, key = { it.cp }) { i -> StickerImage(i.url, Modifier.padding(6.dp).aspectRatio(1f)) }
                }
            }
        }
        else -> Column(Modifier.fillMaxSize()) {
            SearchField(q, L("Пошук: кохаю, кіт, кава…")) { q = it }
            val found = remember(list, q) { StickerCatalog.search(list!!, q) }
            // новий запит — з початку списку (інакше LazyColumn тримається за попередній верхній набір, і найкращий збіг ховається вгорі)
            val st = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(q) { st.scrollToItem(0) }
            LazyColumn(Modifier.fillMaxSize(), state = st, contentPadding = PaddingValues(bottom = 8.dp)) {
                if (found.isEmpty()) item { Hint(L("Нічого не знайшлося — спробуйте інше слово")) }
                items(found, key = { it.first.id }) { (p, hits) ->
                    val have = remember(p, tick) { StickerCatalog.installed(ctx, p) }
                    Row(Modifier.fillMaxWidth().clickable { open = p }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StickerImage(p.coverUrl, Modifier.size(48.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (hits.isNotEmpty()) Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                hits.take(5).forEach { StickerImage(it.url, Modifier.size(26.dp)) }
                            } else Text(L("{0} стікерів · анімовані", p.items.size), color = c.secondary, fontSize = 12.5.sp)
                        }
                        AddButton(have, busy == p.id, done, p.items.size) { add(p) }
                    }
                }
                item {
                    Text(L("Анімовані емодзі Noto від Google — безкоштовно, ліцензія CC BY 4.0. Набори завантажуються на телефон і працюють без інтернету."),
                        color = c.secondary, fontSize = 11.5.sp, lineHeight = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun AddButton(have: Boolean, busy: Boolean, done: Int, total: Int, onAdd: () -> Unit) {
    val c = LocalChat.current
    when {
        busy -> Text("$done / $total", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
        have -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Lu.Check, null, tint = c.accent, modifier = Modifier.size(16.dp))
            Text(L("Додано"), color = c.accent, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
        }
        else -> Text(L("Додати"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
            modifier = Modifier.clip(Rd.s).background(c.brand).clickable(onClick = onAdd).padding(horizontal = 14.dp, vertical = 7.dp))
    }
}
