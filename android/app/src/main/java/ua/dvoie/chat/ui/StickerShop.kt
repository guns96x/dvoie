package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Пошук пакетів Telegram у відкритому каталозі FStik. */
object FStik {
    data class Hit(val name: String, val title: String, val type: String, val tags: List<String>)

    suspend fun search(q: String, skip: Int): List<Hit> = withContext(Dispatchers.IO) {
        val c = URL("https://api.fstik.app/searchStickerSet").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("query", q).put("skip", skip).put("limit", 24).put("type", "").put("kind", "regular")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val arr = j.getJSONObject("result").getJSONArray("stickerSets")
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optBoolean("safe", true) && it.optBoolean("public", true) }
            .map { o ->
                val tags = o.optJSONArray("tags")?.let { t -> (0 until t.length()).map { t.getString(it) } } ?: emptyList()
                Hit(o.getString("name"), o.optString("title", o.getString("name")), o.optString("type"), tags)
            }
    }
}

/** Прев'ю пакета з нашого сервера (той бере мініатюри з Telegram і кешує). */
object PackPreviews {
    data class Preview(val title: String, val count: Int, val animated: Boolean, val video: Boolean, val urls: List<String>)

    private val cache = HashMap<String, Preview?>()
    private val gate = Semaphore(4)

    suspend fun get(name: String): Preview? {
        if (cache.containsKey(name)) return cache[name]
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return@runCatching null
                    val token = user.getIdToken(false).await().token
                    val c = URL("https://europe-central2-dvoie-chat-1611.cloudfunctions.net/packPreview?name=" + URLEncoder.encode(name, "UTF-8"))
                        .openConnection() as HttpURLConnection
                    c.connectTimeout = 10000; c.readTimeout = 30000
                    c.setRequestProperty("Authorization", "Bearer $token")
                    if (c.responseCode != 200) return@runCatching null
                    val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    val p = j.optJSONArray("previews")
                    Preview(j.optString("title"), j.optInt("count"), j.optBoolean("animated"), j.optBoolean("video"),
                        (0 until (p?.length() ?: 0)).map { p!!.getString(it) })
                }.getOrNull().also { cache[name] = it }
            }
        }
    }
}

private val CATEGORIES = listOf(
    L("🔥 Популярне") to "",
    L("🐱 Коти") to "cat",
    L("❤️ Любов") to "love",
    L("🇺🇦 Українське") to L("україна"),
    L("😂 Меми") to "meme",
    L("🐻 Милі") to "cute",
    L("🌸 Аніме") to "anime",
    L("🐶 Собаки") to "dog",
    "🐸 Pepe" to "pepe",
    L("🐼 Панди") to "panda",
)

/** «Магазин стікерів»: пошук і категорії, прев'ю кожного пакета, додавання одним тапом. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerShop(onDismiss: () -> Unit, onLink: () -> Unit, onInstalled: (StickerStore.TgPack) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var cat by remember { mutableIntStateOf(0) }
    val hits = remember { mutableStateListOf<FStik.Hit>() }
    var loading by remember { mutableStateOf(false) }
    var end by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val installing = remember { mutableStateListOf<String>() }
    var installed by remember { mutableStateOf(StickerStore.packs(ctx).map { it.name.lowercase() }.toSet()) }
    val list = rememberLazyListState()
    val query = q.ifBlank { CATEGORIES[cat].second }

    LaunchedEffect(query) {
        if (q.isNotBlank()) delay(450)
        hits.clear(); end = false; error = null; loading = true
        runCatching { FStik.search(query, 0) }
            .onSuccess { hits.addAll(it); end = it.isEmpty() }
            .onFailure { error = L("Не вдалося завантажити каталог. Перевірте інтернет.") }
        loading = false
        list.scrollToItem(0)
    }
    val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > hits.size - 5 } }
    LaunchedEffect(nearEnd, hits.size) {
        if (nearEnd && !loading && !end && hits.isNotEmpty()) {
            loading = true
            runCatching { FStik.search(query, hits.size) }.onSuccess { more ->
                val known = hits.map { it.name }.toSet()
                val fresh = more.filter { it.name !in known }
                hits.addAll(fresh); end = fresh.isEmpty()
            }
            loading = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Стікери"), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = c.text, modifier = Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable { onLink() }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Lu.Link, null, tint = c.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(L("За посиланням"), color = c.accent, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.padding(horizontal = 4.dp)) { ShopSearch(q) { q = it } }
            if (q.isBlank()) {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CATEGORIES.size) { i ->
                        val sel = cat == i
                        Text(
                            CATEGORIES[i].first, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = if (sel) Color.White else c.text,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (sel) c.brand else SolidColor(c.list))
                                .clickable { Haptic.tick(view); cat = i }.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            } else Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f)) {
                LazyColumn(state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(hits, key = { it.name }) { h ->
                        PackCard(
                            h, installed = h.name.lowercase() in installed, busy = h.name in installing,
                            onAdd = {
                                Haptic.tick(view)
                                installing.add(h.name)
                                scope.launch {
                                    runCatching { StickerStore.fetchPack(h.name) }
                                        .onSuccess { p ->
                                            StickerStore.install(ctx, p)
                                            installed = installed + p.name.lowercase()
                                            Haptic.confirm(view)
                                            onInstalled(p)
                                        }
                                        .onFailure {
                                            Haptic.reject(view)
                                            android.widget.Toast.makeText(ctx, it.message ?: L("Не вдалося додати"), android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    installing.remove(h.name)
                                }
                            }
                        )
                    }
                    if (loading && hits.isNotEmpty()) item {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), color = c.accent, strokeWidth = 2.dp)
                        }
                    }
                }
                if (loading && hits.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
                if (!loading && hits.isEmpty()) Text(error ?: L("Нічого не знайдено"), color = c.secondary, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp))
            }
            Text(L("Каталог: FStik"), color = c.secondary, fontSize = 10.sp, modifier = Modifier.align(Alignment.End).padding(end = 14.dp, bottom = 6.dp))
        }
    }
}

@Composable
private fun ShopSearch(q: String, onQ: (String) -> Unit) {
    val c = LocalChat.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp)).background(c.list)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        androidx.compose.foundation.text.BasicTextField(
            q, onQ, singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Onest),
            cursorBrush = SolidColor(c.accent), modifier = Modifier.weight(1f),
            decorationBox = { inner -> if (q.isEmpty()) Text(L("Пошук пакетів: коти, love, мем…"), color = c.secondary, fontSize = 16.sp); inner() }
        )
    }
}

@Composable
private fun PackCard(h: FStik.Hit, installed: Boolean, busy: Boolean, onAdd: () -> Unit) {
    val c = LocalChat.current
    var prev by remember(h.name) { mutableStateOf<PackPreviews.Preview?>(null) }
    var tried by remember(h.name) { mutableStateOf(false) }
    LaunchedEffect(h.name) { prev = PackPreviews.get(h.name); tried = true }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.list).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(prev?.title?.ifBlank { null } ?: h.title, fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val kind = when { prev?.animated == true || h.type == "animated" || prev?.video == true || h.type == "video" -> L("✨ анімовані"); prev != null || h.type == "image" || h.type == "regular" -> L("статичні"); else -> "" }
                Text(
                    listOfNotNull(prev?.count?.let { L("{0} стікерів", it) }, kind.ifBlank { null }).joinToString(" · ").ifBlank { " " },
                    color = c.secondary, fontSize = 12.sp
                )
            }
            when {
                installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lu.Check, null, tint = c.online, modifier = Modifier.size(18.dp))
                    Text(L(" Додано"), color = c.online, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                busy -> CircularProgressIndicator(Modifier.size(22.dp), color = c.accent, strokeWidth = 2.dp)
                else -> Text(
                    L("Додати"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(c.brand).clickable(onClick = onAdd)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val urls = prev?.urls.orEmpty()
            if (urls.isEmpty()) repeat(5) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(if (tried) Color.Transparent else c.card))
            } else urls.forEach { u ->
                AsyncImage(u, null, contentScale = ContentScale.Fit, modifier = Modifier.size(56.dp))
            }
        }
    }
}

/** Пакет стікерів, відкритий тапом по стікеру в чаті: переглянути, надіслати, додати або прибрати. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackSheet(name: String, onDismiss: () -> Unit, onSend: (Klipy.Item) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pack by remember(name) { mutableStateOf(StickerStore.packs(ctx).firstOrNull { it.name.equals(name, true) }) }
    var installed by remember(name) { mutableStateOf(StickerStore.isInstalled(ctx, name)) }
    var error by remember(name) { mutableStateOf<String?>(null) }
    var busy by remember(name) { mutableStateOf(false) }
    LaunchedEffect(name) {
        if (pack == null) runCatching { StickerStore.fetchPack(name) }.onSuccess { pack = it }.onFailure { error = it.message ?: L("Не вдалося завантажити пакет") }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.75f)) {
            Text(pack?.title ?: L("Пакет стікерів"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text,
                modifier = Modifier.padding(horizontal = 20.dp))
            Text(pack?.let { L("{0} стікерів", it.stickers.size) } ?: " ", color = c.secondary, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            Box(Modifier.weight(1f)) {
                val p = pack
                when {
                    p != null -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(p.stickers.size) { i ->
                            val s = p.stickers[i]
                            StickerImage(s.url, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable {
                                Haptic.confirm(view)
                                onSend(Klipy.Item(s.id, s.url, s.url, s.w, s.h, p.name)); onDismiss()
                            })
                        }
                    }
                    error != null -> Text(error!!, color = c.secondary, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                    else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
                }
            }
            val p = pack
            if (p != null) Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                if (installed) Text(L("Прибрати пакет"), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable {
                        StickerStore.uninstall(ctx, p.name); installed = false; Haptic.tick(view)
                    }.padding(horizontal = 20.dp, vertical = 12.dp))
                else Text(if (busy) L("Додаю…") else L("Додати {0} стікерів", p.stickers.size), color = Color.White, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.brand).clickable(enabled = !busy) {
                        busy = true
                        scope.launch {
                            runCatching { if (p.v < StickerStore.PACK_VERSION) StickerStore.fetchPack(p.name) else p }
                                .onSuccess { StickerStore.install(ctx, it); installed = true; Haptic.confirm(view) }
                            busy = false
                        }
                    }.padding(vertical = 14.dp))
            }
        }
    }
}
