package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import ua.dvoie.chat.L

import android.content.Context
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.BuildConfig
import ua.dvoie.chat.data.Repo
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Гіфки й стікери KLIPY (заміна Tenor, який Google закрив у 2026). Запити йдуть прямо з телефона. */
object Klipy {
    data class Item(val id: String, val preview: String, val url: String, val w: Int, val h: Int, val pack: String? = null)

    val enabled get() = BuildConfig.KLIPY_KEY.isNotBlank()

    /** Картинка з серверів KLIPY. Їхні умови (docs.klipy.com/integration-requirements) забороняють зберігати медіа, тож на диск їх не кладемо. */
    fun media(url: String): Boolean {
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        return listOf("klipy.com", "klipy.co").any { host == it || host.endsWith(".$it") }
    }

    /** Кеш першої сторінки на 15 хв — щоб гортання пакетів не з'їдало ліміт запитів. */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<List<Item>, Boolean>>>()

    private fun pick(file: JSONObject?, size: String): Triple<String, Int, Int>? {
        val s = file?.optJSONObject(size) ?: return null
        val f = s.optJSONObject("webp") ?: s.optJSONObject("gif") ?: return null
        val url = f.optString("url").ifEmpty { return null }
        return Triple(url, f.optInt("width", 1), f.optInt("height", 1))
    }

    suspend fun load(kind: String, q: String, page: Int): Pair<List<Item>, Boolean> = withContext(Dispatchers.IO) {
        val ck = "$kind|${q.trim().lowercase()}|$page"
        cache[ck]?.let { (t, v) -> if (System.currentTimeMillis() - t < 15 * 60_000) return@withContext v }
        val key = BuildConfig.KLIPY_KEY
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val customer = (Repo.uid ?: "anon").hashCode().toUInt().toString()
        val endpoint = if (q.isBlank()) "trending" else "search"
        val url = "https://api.klipy.com/api/v1/$key/$kind/$endpoint?page=$page&per_page=30" +
            "&customer_id=$customer&locale=ua&content_filter=medium&format_filter=webp,gif" +
            (if (q.isBlank()) "" else "&q=" + enc(q))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 10000
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val data = JSONObject(body).getJSONObject("data")
        val arr = data.getJSONArray("data")
        val out = (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val file = o.optJSONObject("file")
            val prev = pick(file, "sm") ?: pick(file, "md") ?: return@mapNotNull null
            val full = pick(file, "md") ?: prev
            Item(o.optString("id"), prev.first, full.first, full.second, full.third)
        }
        val res = out to data.optBoolean("has_next", false)
        cache[ck] = System.currentTimeMillis() to res
        res
    }
}

/** Недавні гіфки й стікери та власні пакети — зберігаються лише на телефоні. */
object StickerStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("stickers", Context.MODE_PRIVATE)

    fun recents(ctx: Context, kind: String): List<Klipy.Item> {
        val a = runCatching { JSONArray(sp(ctx).getString("recent_$kind", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Klipy.Item(o.getString("id"), o.getString("p"), o.getString("u"), o.optInt("w", 1), o.optInt("h", 1), o.optString("pk").ifEmpty { null })
        }.filter { alive(it) }
    }

    /** Свій стікер (файл на телефоні) лишається в недавніх/обраних, лише поки файл є (набір могли видалити). */
    private fun alive(i: Klipy.Item) = !i.url.startsWith("/") || java.io.File(i.url).exists()

    fun addRecent(ctx: Context, kind: String, item: Klipy.Item) {
        val list = (listOf(item) + recents(ctx, kind).filter { it.id != item.id }).take(40)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("p", it.preview).put("u", it.url).put("w", it.w).put("h", it.h).put("pk", it.pack ?: "")) }
        sp(ctx).edit().putString("recent_$kind", a.toString()).apply()
    }

    fun favorites(ctx: Context, kind: String): List<Klipy.Item> = readList(ctx, "fav_$kind").filter { alive(it) }
    fun isFav(ctx: Context, kind: String, id: String) = favorites(ctx, kind).any { it.id == id }

    /** Додати/прибрати з обраних. Повертає true, якщо тепер в обраних. */
    fun toggleFav(ctx: Context, kind: String, item: Klipy.Item): Boolean {
        val cur = favorites(ctx, kind)
        val now = if (cur.any { it.id == item.id }) cur.filter { it.id != item.id } else listOf(item) + cur
        writeList(ctx, "fav_$kind", now.take(200))
        return now.any { it.id == item.id }
    }

    /** Уже розібране: перелік читають з екрана на кожну перебудову (підказки стікерів — на кожне емодзі в полі), а розбирати JSON щоразу — мілісекунди. */
    private val parsed = java.util.concurrent.ConcurrentHashMap<String, Pair<String, List<Klipy.Item>>>()
    private fun readList(ctx: Context, key: String): List<Klipy.Item> {
        val raw = sp(ctx).getString(key, "[]") ?: "[]"
        parsed[key]?.let { if (it.first == raw) return it.second }
        return readItems(raw).also { parsed[key] = raw to it }
    }
    private fun readItems(raw: String): List<Klipy.Item> {
        val a = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Klipy.Item(o.getString("id"), o.getString("p"), o.getString("u"), o.optInt("w", 1), o.optInt("h", 1), o.optString("pk").ifEmpty { null })
        }
    }

    private fun writeList(ctx: Context, key: String, list: List<Klipy.Item>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("p", it.preview).put("u", it.url).put("w", it.w).put("h", it.h).put("pk", it.pack ?: "")) }
        sp(ctx).edit().putString(key, a.toString()).apply()
    }

    // ---------- Пакети стікерів Telegram (встановлені на цьому телефоні) ----------

    data class TgSticker(val id: String, val url: String, val kind: String, val emoji: String, val w: Int, val h: Int)
    data class TgPack(val name: String, val title: String, val stickers: List<TgSticker>, val v: Int = 1)
    const val PACK_VERSION = 2

    @Volatile private var packsSeen: Pair<String, List<TgPack>>? = null
    fun packs(ctx: Context): List<TgPack> {
        val raw = sp(ctx).getString("tg_packs", "[]") ?: "[]"
        packsSeen?.let { if (it.first == raw) return it.second }
        val a = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map { parsePack(a.getJSONObject(it)) }.also { packsSeen = raw to it }
    }

    fun isInstalled(ctx: Context, name: String) = packs(ctx).any { it.name.equals(name, true) }

    @Synchronized fun install(ctx: Context, p: TgPack) {
        StickerCache.prefetch(p.stickers.map { it.url })
        val cur = packs(ctx)
        val list = if (cur.any { it.name == p.name }) cur.map { if (it.name == p.name) p else it } else cur + p
        savePacks(ctx, list)
    }

    @Synchronized fun uninstall(ctx: Context, name: String) = savePacks(ctx, packs(ctx).filter { it.name != name })

    @Synchronized fun move(ctx: Context, name: String, toFront: Boolean) {
        val list = packs(ctx).toMutableList()
        val p = list.firstOrNull { it.name == name } ?: return
        list.remove(p)
        if (toFront) list.add(0, p) else list.add(p)
        savePacks(ctx, list)
    }

    fun parsePack(o: JSONObject): TgPack {
        val arr = o.optJSONArray("stickers") ?: JSONArray()
        return TgPack(
            o.getString("name"), o.optString("title", o.getString("name")), v = o.optInt("v", 1), stickers =
            (0 until arr.length()).map {
                val s = arr.getJSONObject(it)
                TgSticker(s.getString("id"), s.getString("url"), s.optString("kind", "image"), s.optString("emoji"), s.optInt("w", 512), s.optInt("h", 512))
            }
        )
    }

    private fun savePacks(ctx: Context, list: List<TgPack>) {
        val a = JSONArray()
        list.forEach { p ->
            val st = JSONArray()
            p.stickers.forEach { s ->
                st.put(JSONObject().put("id", s.id).put("url", s.url).put("kind", s.kind).put("emoji", s.emoji).put("w", s.w).put("h", s.h))
            }
            a.put(JSONObject().put("name", p.name).put("title", p.title).put("stickers", st).put("v", p.v))
        }
        sp(ctx).edit().putString("tg_packs", a.toString()).apply()
    }

    /** Завантажити пакет через наш сервер (той забирає його з Telegram і кладе в наше сховище). */
    suspend fun fetchPack(linkOrName: String): TgPack = withContext(Dispatchers.IO) {
        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: ua.dvoie.chat.data.say(L("Ви не увійшли"))
        val token = user.getIdToken(false).await().token
        val name = Regex("addstickers/([A-Za-z0-9_]+)").find(linkOrName)?.groupValues?.get(1) ?: linkOrName.trim()
        val c = URL("${ua.dvoie.chat.DvoieApp.functions}/stickerPack?name=" + URLEncoder.encode(name, "UTF-8"))
            .openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 300000
        c.setRequestProperty("Authorization", "Bearer $token")
        val code = c.responseCode
        if (code == 404) ua.dvoie.chat.data.say(L("Пакет «{0}» не знайдено. Перевірте посилання.", name))
        if (code != 200) ua.dvoie.chat.data.say(L("Не вдалося завантажити пакет (код {0})", code))
        parsePack(JSONObject(c.inputStream.bufferedReader().use { it.readText() }))
    }
}

/** Стікер: звичайний (webp) або анімований (Lottie з Telegram .tgs). */
@Composable
fun StickerImage(url: String?, modifier: Modifier) {
    if (url == null) { Box(modifier); return }   // ще вантажиться — місце лишається, чат не «стрибає»
    // свій стікер (з набору людини чи отриманий) — файл на телефоні
    if (url.startsWith("/")) {
        // анімований стікер з каталогу (Lottie, вектор) — до 600 КБ, більше не розбираємо
        if (url.endsWith(".json")) {
            val ok = remember(url) { java.io.File(url).let { it.isFile && it.length() < 600_000 } }
            if (!ok) { Box(modifier); return }
            val comp by com.airbnb.lottie.compose.rememberLottieComposition(com.airbnb.lottie.compose.LottieCompositionSpec.File(url))
            LiveLottie(comp, modifier)
            return
        }
        AsyncImage(java.io.File(url), null, modifier = modifier, contentScale = ContentScale.Fit); return
    }
    if (!ua.dvoie.chat.data.Trust.mayLoad(url)) return   // адреса не з довірених місць (стара історія, копія)
    // Спершу — локальна копія (миттєво й без інтернету); якщо її немає — вантажимо й кладемо в кеш.
    val local = remember(url) { if (StickerCache.cacheable(url)) StickerCache.fileFor(url) else null }
    var ready by remember(url) { mutableStateOf(local?.exists() == true) }
    LaunchedEffect(url) { if (local != null && !ready) ready = StickerCache.ensure(url) != null }
    val useLocal = ready && local != null
    if (url.contains(".json")) {
        val spec = if (useLocal) com.airbnb.lottie.compose.LottieCompositionSpec.File(local!!.path) else com.airbnb.lottie.compose.LottieCompositionSpec.Url(url)
        val comp by com.airbnb.lottie.compose.rememberLottieComposition(spec)
        LiveLottie(comp, modifier)
    } else {
        AsyncImage(if (useLocal) local else url, null, modifier = modifier, contentScale = ContentScale.Fit)
    }
}

@Composable
private fun NoKey() {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(L("Гіфки ще не підключено: потрібен ключ KLIPY."), color = LocalChat.current.secondary, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SearchField(q: String, hint: String, focus: androidx.compose.ui.focus.FocusRequester? = null, onQ: (String) -> Unit) {
    val c = LocalChat.current
    val panel by androidx.compose.runtime.rememberUpdatedState(LocalPanelSearch.current)
    // поле зникло разом із вкладкою — пошук закінчився
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { panel?.invoke(false) } }
    var had by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(38.dp).clip(RoundedCornerShape(19.dp)).background(c.text.copy(alpha = 0.06f))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            q, onQ, singleLine = true,
            textStyle = TextStyle(color = c.text, fontSize = 15.sp, fontFamily = Onest),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.weight(1f).then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { if (it.isFocused != had) { had = it.isFocused; panel?.invoke(had) } },
            decorationBox = { inner -> if (q.isEmpty()) Text(hint, color = c.secondary, fontSize = 15.sp, maxLines = 1); inner() }
        )
        if (q.isNotEmpty()) Box(Modifier.size(30.dp).clip(CircleShape).clickable { onQ("") }, contentAlignment = Alignment.Center) {
            Icon(Lu.X, L("Очистити"), tint = c.secondary, modifier = Modifier.size(16.dp))
        }
    }
}

/** Саме такий напис, будь-якою мовою застосунку, — обов'язкова умова KLIPY (docs.klipy.com/attribution). */
private const val KLIPY_HINT = "Search KLIPY"

/** GIF: пошук; без запиту — "Недавні" стрічкою зверху і тренди нижче. */
@Composable
internal fun GifTab(onPick: (Klipy.Item) -> Unit) {
    if (!Klipy.enabled) { NoKey(); return }
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val recents = remember { StickerStore.recents(ctx, "gifs") }
    val favs = remember { StickerStore.favorites(ctx, "gifs") }
    Column(Modifier.fillMaxSize()) {
        SearchField(q, KLIPY_HINT) { q = it }
        KlipyGrid("gifs", q, columns = 2, header = if (q.isBlank() && recents.isNotEmpty()) recents else null, favs = if (q.isBlank()) favs else null, onPick = onPick)
    }
}

/**
 * Стікери: стрічка внизу — ⭐ обрані, 🕘 недавні, 🔍 пошук KLIPY, набори, ＋ новий свій набір.
 * Свої набори (`MyStickers`) — з власних фото й картинок; чужі пакети (каталог Telegram) більше не додаються —
 * малюнки належать їхнім авторам (docs/LEGAL.md). Колись установлені лишаються.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerTab(onSharePack: ((java.io.File, String) -> Unit)?, onPick: (Klipy.Item) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var packs by remember { mutableStateOf(StickerStore.packs(ctx)) }
    val recents = remember { StickerStore.recents(ctx, "stickers") }
    var favs by remember { mutableStateOf(StickerStore.favorites(ctx, "stickers")) }
    // -3 обрані, -1 недавні, -2 пошук, -4 порожньо (підказка), >=0 індекс набору
    var sel by remember {
        mutableIntStateOf(if (favs.isNotEmpty()) -3 else if (recents.isNotEmpty()) -1 else if (packs.isNotEmpty()) 0 else -4)
    }
    var q by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // у який набір додаємо вибрані картинки
    var target by remember { mutableStateOf<String?>(null) }
    fun reload(select: String? = null) {
        packs = StickerStore.packs(ctx)
        if (select != null) sel = packs.indexOfFirst { it.name == select }.takeIf { it >= 0 } ?: sel
        else if (sel >= packs.size) sel = if (packs.isEmpty()) -4 else 0
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        val name = target ?: return@rememberLauncherForActivityResult
        if (uris.isEmpty()) { reload(name); return@rememberLauncherForActivityResult }
        busy = true
        scope.launch {
            val n = MyStickers.addUris(ctx, name, uris)
            busy = false
            reload(name)
            if (n < uris.size) android.widget.Toast.makeText(ctx,
                if (n == 0) L("Не вдалося додати: це не картинки або в наборі вже {0}", MyStickers.MAX_IN_PACK)
                else L("Додано {0} з {1}", n, uris.size), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    fun addTo(name: String) {
        target = name
        picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    // Пакети, встановлені до підтримки відеостікерів, тихо перезавантажуємо в анімованому вигляді (свої не чіпаємо).
    LaunchedEffect(Unit) {
        StickerStore.packs(ctx).forEach { p -> StickerCache.prefetch(p.stickers.map { it.url }) }
        StickerStore.packs(ctx).filter { !MyStickers.isOwn(it.name) && it.v < StickerStore.PACK_VERSION }.forEach { old ->
            runCatching { StickerStore.fetchPack(old.name) }.onSuccess { StickerStore.install(ctx, it); packs = StickerStore.packs(ctx) }
        }
    }
    var removing by remember { mutableStateOf<StickerStore.TgPack?>(null) }
    var stickerMenu by remember { mutableStateOf<Pair<String, Klipy.Item>?>(null) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when {
                sel == -3 -> if (favs.isEmpty()) Hint(L("Утримуйте палець на стікері, щоб додати його в обрані"))
                    else LocalGrid(favs, 4, "stickers", onPick) { favs = StickerStore.favorites(ctx, "stickers") }
                sel == -1 -> if (recents.isEmpty()) Hint(L("Тут з'являться стікери, які ви надсилали"))
                    else LocalGrid(recents, 4, "stickers", onPick) { favs = StickerStore.favorites(ctx, "stickers") }
                sel == -2 -> if (!Klipy.enabled) NoKey() else Column {
                    SearchField(q, KLIPY_HINT) { q = it }
                    KlipyGrid("stickers", q, columns = 4, onPick = onPick)
                }
                sel == -4 -> Hint(L("Зробіть свій набір стікерів із власних фото й картинок: натисніть ＋ унизу"))
                sel == -5 -> StickerCatalogPanel { name -> reload(name) }
                else -> packs.getOrNull(sel)?.let { p ->
                    val own = MyStickers.isOwn(p.name)
                    val items = remember(p) { p.stickers.map { Klipy.Item(it.id, it.url, it.url, it.w, it.h, p.name) } }
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.title, fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            if (own) {
                                if (onSharePack != null && p.stickers.isNotEmpty()) PackChip(false, onClick = {
                                    Haptic.tick(view)
                                    scope.launch { MyStickers.export(ctx, p.name)?.let { onSharePack(it, p.title) } }
                                }) { Icon(Lu.Forward, L("Надіслати набір у цей чат"), tint = c.accent, modifier = Modifier.size(20.dp)) }
                                PackChip(false, onClick = { Haptic.tick(view); addTo(p.name) }) {
                                    Icon(Lu.ImagePlus, L("Додати стікери"), tint = c.accent, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                        when {
                            busy -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
                            own && items.isEmpty() -> Hint(L("Набір порожній. Додайте фото чи картинки — кнопка вгорі праворуч"))
                            own -> OwnGrid(items, onPick) { g -> Haptic.long(view); stickerMenu = p.name to g }
                            else -> LocalGrid(items, 4, "stickers", onPick) { favs = StickerStore.favorites(ctx, "stickers") }
                        }
                    }
                }
            }
        }
        LazyRow(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                PackChip(sel == -3, onClick = { Haptic.tick(view); favs = StickerStore.favorites(ctx, "stickers"); sel = -3 }) {
                    Icon(Lu.Star, L("Обрані"), tint = Color(0xFFF2B33D), modifier = Modifier.size(22.dp))
                }
            }
            item {
                PackChip(sel == -1, onClick = { Haptic.tick(view); sel = -1 }) {
                    Icon(Lu.History, L("Недавні"), tint = if (sel == -1) c.accent else c.secondary)
                }
            }
            item {
                PackChip(sel == -2, onClick = { Haptic.tick(view); sel = -2 }) {
                    Icon(Lu.Search, L("Пошук"), tint = if (sel == -2) c.accent else c.secondary)
                }
            }
            // Каталог безкоштовних анімованих наборів (ui/StickerCatalog.kt)
            item {
                PackChip(sel == -5, onClick = { Haptic.tick(view); sel = -5 }) {
                    Icon(Lu.LayoutGrid, L("Каталог стікерів"), tint = if (sel == -5) c.accent else c.secondary, modifier = Modifier.size(21.dp))
                }
            }
            items(packs.size) { i ->
                val p = packs[i]
                PackChip(sel == i, onClick = { Haptic.tick(view); sel = i }, onLong = { Haptic.long(view); removing = p }) {
                    val first = p.stickers.firstOrNull()?.url
                    if (first != null) StickerImage(first, Modifier.size(32.dp).semantics { contentDescription = p.title })
                    else Icon(Lu.Smile, p.title, tint = c.secondary, modifier = Modifier.size(22.dp))
                }
            }
            item {
                PackChip(false, onClick = { Haptic.tick(view); creating = true }) {
                    Icon(Lu.Plus, L("Новий набір стікерів"), tint = c.accent)
                }
            }
        }
    }

    if (creating) {
        var title by remember { mutableStateOf("") }
        GlassDialog(
            onDismissRequest = { creating = false },
            containerColor = c.card,
            title = { Text(L("Новий набір стікерів")) },
            text = {
                Column {
                    Text(L("Далі виберіть фото чи картинки — вони стануть стікерами. Найкраще — PNG з прозорим фоном."),
                        color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(title, { title = it.take(40) }, singleLine = true, placeholder = { Text(L("Назва, наприклад «Наші»")) })
                }
            },
            confirmButton = {
                TextButton({
                    creating = false
                    val name = MyStickers.create(ctx, title)
                    reload(name)
                    addTo(name)
                }) { Text(L("Вибрати картинки")) }
            },
            dismissButton = { TextButton({ creating = false }) { Text(L("Скасувати")) } }
        )
    }
    stickerMenu?.let { (pack, g) ->
        val isFav = remember(g.id) { StickerStore.isFav(ctx, "stickers", g.id) }
        GlassDialog(
            onDismissRequest = { stickerMenu = null },
            containerColor = c.card,
            title = { Text(L("Стікер")) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { StickerImage(g.url, Modifier.size(120.dp)) } },
            confirmButton = {
                TextButton({
                    MyStickers.removeSticker(ctx, pack, g.id)
                    if (isFav) StickerStore.toggleFav(ctx, "stickers", g)
                    favs = StickerStore.favorites(ctx, "stickers"); reload(pack); stickerMenu = null
                }) { Text(L("Прибрати з набору"), color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton({
                    StickerStore.toggleFav(ctx, "stickers", g); favs = StickerStore.favorites(ctx, "stickers"); stickerMenu = null
                }) { Text(if (isFav) L("Прибрати з обраних") else L("В обрані")) }
            }
        )
    }
    removing?.let { p ->
        val own = MyStickers.isOwn(p.name)
        GlassDialog(
            onDismissRequest = { removing = null },
            containerColor = c.card,
            title = { Text(if (own) L("Набір «{0}»", p.title) else L("Пакет «{0}»", p.title)) },
            text = {
                Text(L("{0} стікерів", p.stickers.size) +
                    if (own) "\n" + L("Уже надіслані стікери в чатах лишаться.") else "", color = c.secondary)
            },
            confirmButton = {
                TextButton({
                    MyStickers.delete(ctx, p.name); reload(); removing = null
                }) { Text(if (own) L("Видалити набір") else L("Видалити пакет"), color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton({ StickerStore.move(ctx, p.name, true); reload(); sel = 0; removing = null }) {
                    Text(L("Перемістити на початок"))
                }
            }
        )
    }
}

/** Сітка свого набору: тап — надіслати, довгий — меню (прибрати з набору, обрані). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OwnGrid(items: List<Klipy.Item>, onPick: (Klipy.Item) -> Unit, onLong: (Klipy.Item) -> Unit) {
    val view = LocalView.current
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(4),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.id }) { g ->
            StickerImage(
                g.preview,
                modifier = Modifier.fillMaxWidth().aspectRatio((g.w.toFloat() / g.h.coerceAtLeast(1)).coerceIn(0.5f, 2.5f))
                    .springClick(Rd.s, 0.86f, onLongClick = { onLong(g) }) { Haptic.confirm(view); onPick(g) }
            )
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = LocalChat.current.secondary, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PackChip(selected: Boolean, onClick: () -> Unit, onLong: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val c = LocalChat.current
    val lit = androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, androidx.compose.animation.core.spring(0.6f, 500f), label = "pack")
    Box(
        Modifier.size(42.dp).springClick(CircleShape, 0.86f, onLongClick = onLong, onClick = onClick)
            .drawBehind { drawCircle(c.accent, size.minDimension / 2 * (0.6f + 0.4f * lit.value), alpha = 0.18f * lit.value.coerceIn(0f, 1f)) },
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun LocalGrid(items: List<Klipy.Item>, columns: Int, kind: String, onPick: (Klipy.Item) -> Unit, onChanged: () -> Unit = {}) {
    val view = LocalView.current
    val ctx = LocalContext.current
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(columns),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 4.dp,
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.id + it.preview }) { g ->
            StickerImage(
                g.preview,
                modifier = Modifier.fillMaxWidth().aspectRatio((g.w.toFloat() / g.h.coerceAtLeast(1)).coerceIn(0.5f, 2.5f))
                    .clip(Rd.s).favClick(ctx, kind, g, view, onChanged) { Haptic.confirm(view); onPick(g) }
            )
        }
    }
}

@Composable
private fun KlipyGrid(kind: String, q: String, columns: Int, header: List<Klipy.Item>? = null, favs: List<Klipy.Item>? = null, onPick: (Klipy.Item) -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val items = remember(kind) { mutableStateListOf<Klipy.Item>() }
    var page by remember(kind) { mutableIntStateOf(1) }
    var hasNext by remember(kind) { mutableStateOf(true) }
    var loading by remember(kind) { mutableStateOf(false) }
    var error by remember(kind) { mutableStateOf<String?>(null) }
    var got by remember(kind) { mutableStateOf<String?>(null) }   // для якого слова показано
    var stuck by remember(kind) { mutableStateOf(false) }         // наступна сторінка не завантажилась
    val stale = got != null && got != q                           // слово вже інше: старі картинки тьмяні й під пальцем не надсилаються
    val grid = rememberLazyStaggeredGridState()

    LaunchedEffect(kind, q) {
        delay(if (q.isBlank()) 0 else 350)
        items.clear(); page = 1; hasNext = true; error = null; stuck = false
        loading = true
        try { val (l, n) = Klipy.load(kind, q, 1); items.addAll(l); hasNext = n; page = 2 }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }   // друкують далі — це не помилка
        catch (e: Exception) { error = if (e.message?.contains("429") == true) L("Ліміт запитів KLIPY на годину вичерпано") else L("Не вдалося завантажити. Перевірте інтернет.") }
        got = q; loading = false
        grid.scrollToItem(0)
    }
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > items.size - 8 } }
    LaunchedEffect(nearEnd, items.size, stuck) {
        if (nearEnd && hasNext && !loading && !stuck && !stale && items.isNotEmpty()) {
            loading = true
            try { val (l, n) = Klipy.load(kind, q, page); items.addAll(l); hasNext = n; page++ }
            catch (e: kotlinx.coroutines.CancellationException) { loading = false; throw e }
            catch (e: Exception) { stuck = true }
            loading = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns), state = grid,
                contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalItemSpacing = 4.dp,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (stale) 0.4f else 1f }
            ) {
                if (!favs.isNullOrEmpty()) {
                    item(span = StaggeredGridItemSpan.FullLine, key = "favs") {
                        Column {
                            Text(L("Обрані"), fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(favs, key = { "f" + it.id }) { g ->
                                    AsyncImage(
                                        g.preview, null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.height(90.dp).aspectRatio((g.w.toFloat() / g.h.coerceAtLeast(1)).coerceIn(0.5f, 2.5f))
                                            .clip(Rd.s).favClick(ctx, kind, g, view) { Haptic.confirm(view); onPick(g) }
                                    )
                                }
                            }
                        }
                    }
                }
                if (header != null) {
                    item(span = StaggeredGridItemSpan.FullLine, key = "recent") {
                        Column {
                            Text(L("Недавні"), fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(header, key = { "r" + it.id }) { g ->
                                    AsyncImage(
                                        g.preview, null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.height(90.dp).aspectRatio((g.w.toFloat() / g.h.coerceAtLeast(1)).coerceIn(0.5f, 2.5f))
                                            .clip(Rd.s).favClick(ctx, kind, g, view) { Haptic.confirm(view); onPick(g) }
                                    )
                                }
                            }
                            Text(L("Тренди"), fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
                        }
                    }
                }
                items(items, key = { it.id + it.preview }) { g ->
                    AsyncImage(
                        g.preview, null, contentScale = if (kind == "gifs") ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().aspectRatio((g.w.toFloat() / g.h.coerceAtLeast(1)).coerceIn(0.5f, 2.5f))
                            .clip(Rd.s)
                            .background(if (kind == "gifs") c.list else Color.Transparent)
                            .favClick(ctx, kind, g, view) { if (!stale) { Haptic.confirm(view); onPick(g) } }
                    )
                }
                if (stuck) item(span = StaggeredGridItemSpan.FullLine, key = "more") {
                    Box(Modifier.fillMaxWidth().clip(Rd.s).clickable { Haptic.tick(view); stuck = false }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) { Text(L("Завантажити ще"), color = c.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (!loading && !stale && error == null && got != null && items.isEmpty()) Text(L("Нічого не знайдено"), color = c.secondary, modifier = Modifier.align(Alignment.Center).padding(16.dp))
            if (loading && items.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
            error?.let { Text(it, color = c.secondary, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(16.dp)) }
        }
        Text("Powered by KLIPY", color = c.secondary, fontSize = 10.sp, modifier = Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 2.dp))
    }
}


/** Тап — надіслати, довгий тап — додати/прибрати з обраних. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.favClick(
    ctx: Context, kind: String, g: Klipy.Item, view: android.view.View,
    onChanged: () -> Unit = {}, onClick: () -> Unit,
): Modifier = springClick(Rd.s, 0.86f,   // під пальцем стискається й пружинить — як смайлик
    onClick = onClick,
    onLongClick = {
        val now = StickerStore.toggleFav(ctx, kind, g)
        Haptic.long(view)
        android.widget.Toast.makeText(ctx, if (now) L("Додано в обрані") else L("Прибрано з обраних"), android.widget.Toast.LENGTH_SHORT).show()
        onChanged()
    }
)
/**
 * Набір, відкритий тапом по стікеру в чаті: переглянути й надіслати, прибрати. Лише вже встановлений у людини —
 * чужі пакети (Telegram) більше не додаються (docs/LEGAL.md).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PackSheet(name: String, onDismiss: () -> Unit, onSend: (Klipy.Item) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val pack = remember(name) { StickerStore.packs(ctx).firstOrNull { it.name.equals(name, true) } }
    if (pack == null) { LaunchedEffect(name) { onDismiss() }; return }
    GlassSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.75f)) {
            Text(pack.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.padding(horizontal = 20.dp))
            Text(L("{0} стікерів", pack.stickers.size), color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                contentPadding = PaddingValues(10.dp), modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(pack.stickers.size) { i ->
                    val s = pack.stickers[i]
                    StickerImage(s.url, Modifier.fillMaxWidth().aspectRatio(1f).springClick(Rd.s, 0.86f) {
                        Haptic.confirm(view)
                        onSend(Klipy.Item(s.id, s.url, s.url, s.w, s.h, if (MyStickers.isOwn(pack.name)) null else pack.name)); onDismiss()
                    })
                }
            }
            Text(L("Прибрати пакет"), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(12.dp).clip(Rd.s).clickable {
                    MyStickers.delete(ctx, pack.name); Haptic.tick(view); onDismiss()
                }.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}

/** Живий стікер грає, поки на екран дивляться: за 20 с без дотику, в енергозбереженні й під час гортання завмирає на місці (раніше тримав повну частоту кадрів, доки чат відкрито). */
@Composable
private fun LiveLottie(comp: com.airbnb.lottie.LottieComposition?, modifier: Modifier) {
    val go = Awake.on.value && !Awake.save.value && !LocalListScrolling.current.value
    val p by com.airbnb.lottie.compose.animateLottieCompositionAsState(comp, isPlaying = go, restartOnPlay = false, iterations = com.airbnb.lottie.compose.LottieConstants.IterateForever, useCompositionFrameRate = true)
    com.airbnb.lottie.compose.LottieAnimation(comp, { p }, modifier)
}
