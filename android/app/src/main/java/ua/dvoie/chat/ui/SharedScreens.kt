package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import ua.dvoie.chat.L

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Shared
import java.io.File
import java.util.Calendar

/**
 * Чати зі спільним простором — свій у кожного чату, не один на всіх. Нотатки — особисті чати й групи, де я учасник;
 * список бажань — лише особисті.
 */
@Composable
private fun rememberSharedChats(groups: Boolean): List<Chat>? {
    val v by produceState<List<Chat>?>(null) { value = Repo.dao.chats().filter { !it.isGroup || (groups && Groups.active(it)) } }
    return v
}

/** Простір групи: підписи «для всіх» замість «для вас обох». */
private val LocalSharedGroup = staticCompositionLocalOf { false }
@Composable private fun both(pair: String, group: String) = if (LocalSharedGroup.current) group else pair
private fun Chat.seed() = if (isGroup) chatId else peerUid

private fun whenShort(at: Long): String {
    val z = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
    return if (z.toLocalDate() == java.time.LocalDate.now()) timeOf(at) else z.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"))
}

/** Підсумок спільного з однією людиною для картки огляду. */
internal fun notesLine(items: List<Shared.Item>?, now: Long): String {
    if (items == null) return "…"
    if (items.isEmpty()) return L("Поки порожньо")
    val parts = mutableListOf<String>()
    items.count { it.kind == "note" }.takeIf { it > 0 }?.let { parts += L("Нотатки: {0}", it) }
    val lists = items.filter { it.kind == "list" }
    if (lists.isNotEmpty()) {
        val left = lists.sumOf { l -> l.data.optJSONArray("items")?.let { a -> (0 until a.length()).count { a.optJSONObject(it)?.optBoolean("d") == false } } ?: 0 }
        parts += if (left > 0) L("Купити: {0}", left) else L("Списки: {0}", lists.size)
    }
    items.filter { it.kind == "reminder" && !it.data.optBoolean("done") }.map { it.data.optLong("at") }.filter { it > now }.minOrNull()
        ?.let { parts += L("Нагадування: {0}", whenShort(it)) }
    return parts.joinToString(" · ").ifEmpty { L("Поки порожньо") }
}

/**
 * Огляд «Спільного» чи «Списку бажань», коли особистих чатів кілька: картка на кожну людину, тап — її простір.
 * Нове з огляду спершу питає, з ким ділитися.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedHub(nav: NavController, chats: List<Chat>, wishes: Boolean) {
    val c = LocalChat.current
    val view = LocalView.current
    val notes = remember { mutableStateMapOf<String, List<Shared.Item>>() }
    val wl = remember { mutableStateMapOf<String, List<Shared.Wish>>() }
    var pick by remember { mutableStateOf(false) }
    DisposableEffect(chats, wishes) {
        val regs = chats.map { ch ->
            if (wishes) Shared.listenWishes(ch.chatId) { wl[ch.chatId] = it } else Shared.listenNotes(ch.chatId) { notes[ch.chatId] = it }
        }
        onDispose { regs.forEach { it.remove() } }
    }
    val route = if (wishes) "wishes" else "notes"
    val now = System.currentTimeMillis()
    // Угорі — з ким спільне оновлювалось останнім
    val sorted = chats.sortedByDescending { ch ->
        (if (wishes) wl[ch.chatId]?.maxOfOrNull { it.ts } else notes[ch.chatId]?.maxOfOrNull { it.ts }) ?: 0L
    }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        if (c.scenic) Spacer(Modifier.fillMaxWidth().height(210.dp).then(rememberScene(c, .68f)))
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(if (wishes) L("Список бажань") else L("Спільне")) { nav.back() }
            Text(if (wishes) L("З кожною людиною — свій список бажань.") else L("З кожною людиною й групою — свій спільний простір: нотатки, покупки, нагадування."),
                color = if (c.scenic) c.text else c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            LazyColumn(Modifier.fillMaxSize().fadeBottom(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 62.dp),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sorted, key = { it.chatId }) { ch ->
                    val sub = if (wishes) wl[ch.chatId]?.let { w ->
                        L("Мої: {0} · {1}: {2}", w.count { it.mine }, ch.peerName, w.count { !it.mine })
                    } ?: "…" else notesLine(notes[ch.chatId], now)
                    Row(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp)
                        .clickable { Haptic.tick(view); nav.navigate("$route/${ch.chatId}") }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ch.peerName, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!c.horizon || sub != "…") {
                                Text(sub, color = c.secondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            } else if (!ch.isGroup && ch.peerUsername.isNotBlank()) {
                                Text("@${ch.peerUsername}", color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(Lu.ChevronRight, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (!wishes) {
            Box(
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = 96.dp).size(56.dp).clip(Rd.m)
                    .background(c.addBrush).clickable { Haptic.tick(view); pick = true },
                contentAlignment = Alignment.Center
            ) { Icon(Lu.Plus, L("Додати"), tint = c.onAdd) }
            AppDock(nav, 2, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
        }
    }
    if (pick) GlassSheet(onDismissRequest = { pick = false }, containerColor = c.card) {
        Text(L("З ким поділитися?"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) { chats.forEach { ch ->
            Row(Modifier.fillMaxWidth().clickable { pick = false; nav.navigate("notes/${ch.chatId}") }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 40.dp)
                Spacer(Modifier.width(12.dp))
                Text(ch.peerName, color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
            // Спільне на кількох — через групу
            Row(Modifier.fillMaxWidth().clickable { pick = false; nav.navigate("newgroup") }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) {
                    Icon(Lu.Users, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(L("Нова група"), color = c.text, fontSize = 16.sp)
                    Text(L("Спільне на кількох людей"), color = c.secondary, fontSize = 13.sp)
                }
            }
        }
        Spacer(Modifier.height(26.dp))
    }
}

@Composable
private fun SharedTopBar(title: String, onBack: () -> Unit) {
    val c = LocalChat.current
    ScreenHeader(title, onBack)
}

private fun money(v: Double) = if (v % 1.0 == 0.0) String.format("%,.0f", v).replace(',', ' ') else String.format("%,.2f", v).replace(',', ' ')

// =====================================================================
//  Спільне: нотатки, покупки, нагадування
// =====================================================================

/**
 * «Спільне». [chatArg] — простір конкретного чату (з меню чату чи з огляду). Без нього — вкладка: один особистий чат →
 * одразу його простір, кілька → огляд по людях.
 */
@Composable
fun NotesScreen(nav: NavController, chatArg: String? = null) {
    val chats = rememberSharedChats(groups = true)
    when {
        chatArg != null -> NotesSpace(nav, chatArg, chats?.firstOrNull { it.chatId == chatArg }?.peerName, tab = false)
        chats == null -> Box(Modifier.fillMaxSize().auroraStatic(LocalChat.current)) {
            AppDock(nav, 2, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
        }
        chats.size <= 1 -> NotesSpace(nav, chats.firstOrNull()?.chatId, chats.firstOrNull()?.peerName, tab = true)
        else -> SharedHub(nav, chats, wishes = false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesSpace(nav: NavController, chatId: String?, peerName: String?, tab: Boolean) {
    CompositionLocalProvider(LocalSharedGroup provides Groups.isGroupId(chatId)) { NotesSpaceBody(nav, chatId, peerName, tab) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesSpaceBody(nav: NavController, chatId: String?, peerName: String?, tab: Boolean) {
    val group = LocalSharedGroup.current
    // Автори в групі — на імена учасників
    val names by produceState(emptyMap<String, String>(), chatId) {
        if (group && chatId != null) value = Groups.membersOf(chatId).associate { it.uid to it.name.ifEmpty { it.username } }
    }
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Shared.Item>>(emptyList()) }
    var filter by remember { mutableIntStateOf(0) }
    var addMenu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<NoteDraft?>(null) }

    DisposableEffect(chatId) {
        val reg = chatId?.let { id -> Shared.listenNotes(id) { items = it } }
        onDispose { reg?.remove() }
    }

    val kinds = listOf(null to L("Усе"), "note" to L("Нотатки"), "list" to L("Покупки"), "reminder" to L("Нагадування"))
    val shown = items.filter { kinds[filter].first == null || it.kind == kinds[filter].first }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Спільне") + (peerName?.let { " · $it" } ?: "")) { nav.back() }
            if (chatId == null) {
                Text(L("Спершу почніть чат — спільний простір з'явиться для вас обох."), color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column
            }
            LazyColumn(Modifier.fillMaxSize().fadeBottom(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 62.dp), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(kinds.size) { i ->
                            val sel = filter == i
                            Text(kinds[i].second, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else c.text,
                                modifier = Modifier.clip(Rd.s).background(if (sel) c.brand else SolidColor(c.card))
                                    .clickable { Haptic.tick(view); filter = i }.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
                if (group) item {
                    Text(L("Бачать усі учасники групи. Хто приєднався пізніше, побачить запис, щойно його хтось змінить."),
                        color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
                }
                if (shown.isEmpty()) item {
                    Text(when (kinds[filter].first) {
                        "list" -> both(L("Додайте покупки через ＋. Позначати куплене зможете обоє."), L("Додайте покупки через ＋. Позначати куплене зможе кожен у групі."))
                        "note" -> both(L("Натисніть ＋, щоб залишити записку для вас обох."), L("Натисніть ＋, щоб залишити записку для всієї групи."))
                        "reminder" -> both(L("Додайте нагадування через ＋. Воно прийде вам обом."), L("Додайте нагадування через ＋. Воно прийде всім у групі."))
                        else -> L("Тут поки порожньо. Натисніть ＋, щоб додати нотатку, список покупок чи нагадування.")
                    }, color = c.secondary,
                        modifier = Modifier.padding(vertical = 30.dp, horizontal = 12.dp))
                }
                items(shown, key = { it.id }) { it2 ->
                    NoteCard(it2, if (group) names[it2.author] ?: L("Учасник") else peerName ?: "",
                        onEdit = { editing = NoteDraft(it2.kind, it2) },
                        onNew = { editing = it },
                        onToggle = { idx ->
                            val o = it2.data.optJSONArray("items")?.optJSONObject(idx)
                            if (o != null) {
                                Haptic.tick(view)
                                scope.launch {
                                    runCatching { Shared.toggleItem(chatId, it2.id, idx, o.optString("t"), !o.optBoolean("d")) }
                                        .onFailure { Toast.makeText(ctx, L("Не вдалося позначити"), Toast.LENGTH_SHORT).show() }
                                }
                            }
                        },
                        onDelete = { scope.launch { runCatching { Shared.deleteNote(chatId, it2.id) } } })
                }
            }
        }
        // Без співрозмовника немає куди зберігати.
        if (chatId != null) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = if (tab) 96.dp else 28.dp).size(56.dp).clip(Rd.m)
                .background(c.addBrush).clickable {
                    Haptic.tick(view)
                    val kind = kinds[filter].first
                    if (kind == null) addMenu = true else editing = NoteDraft(kind)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(Lu.Plus, L("Додати"), tint = c.onAdd)
        }
        if (tab) AppDock(nav, 2, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }

    if (addMenu && chatId != null) GlassSheet(onDismissRequest = { addMenu = false }, containerColor = c.card) {
        AddRow(Lu.StickyNote, L("Нотатка"), both(L("Текст для вас обох"), L("Текст для всієї групи")), listOf(Color(0xFFFFB86B), Color(0xFFFF7A59))) { addMenu = false; editing = NoteDraft("note") }
        AddRow(Lu.ShoppingCart, L("Список покупок"), both(L("Відмічайте куплене — бачать обоє"), L("Відмічайте куплене — бачать усі")), listOf(Color(0xFF6EE7A8), Color(0xFF2BB673))) { addMenu = false; editing = NoteDraft("list") }
        AddRow(Lu.AlarmClock, L("Нагадування"), both(L("Сповіщення прийде вам обом у вказаний час"), L("Сповіщення прийде всім у вказаний час")), listOf(Color(0xFF6FD6FF), Color(0xFF3A8DFF))) { addMenu = false; editing = NoteDraft("reminder") }
        Spacer(Modifier.height(26.dp))
    }

    editing?.let { draft ->
        val (kind, item) = draft
        if (chatId != null) NoteEditor(draft, onDismiss = { editing = null }) { data ->
            editing = null
            if (kinds[filter].first != null && kinds[filter].first != kind) filter = 0
            scope.launch { runCatching { Shared.saveNote(chatId, kind, data, item?.id, item?.ts) }.onFailure { Toast.makeText(ctx, L("Не вдалося зберегти"), Toast.LENGTH_SHORT).show() } }
        }
    }

}

@Composable
private fun AddRow(icon: ImageVector, title: String, sub: String, g: List<Color>, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, color = c.text, fontSize = 16.sp); Text(sub, color = c.secondary, fontSize = 13.sp) }
    }
}

@Composable
internal fun NoteCard(it: Shared.Item, peerName: String, onEdit: () -> Unit, onNew: (NoteDraft) -> Unit, onToggle: (Int) -> Unit, onDelete: () -> Unit) {
    val c = LocalChat.current
    var ask by remember { mutableStateOf(false) }
    val d = it.data
    val view = LocalView.current
    var remaining by rememberSaveable(it.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).clickable { onEdit() }
        .padding(14.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(Rd.s).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(when (it.kind) { "list" -> Lu.ShoppingCart; "reminder" -> Lu.AlarmClock; else -> Lu.StickyNote }, null, tint = c.accent, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                when (it.kind) {
                    "reminder" -> d.optString("text")
                    else -> d.optString("title").ifBlank { if (it.kind == "list") L("Покупки") else d.optString("text").take(40) }
                },
                color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            IconButton(onEdit, Modifier.size(32.dp)) { Icon(Lu.Pencil, L("Редагувати"), tint = c.secondary, modifier = Modifier.size(18.dp)) }
            IconButton({ ask = true }, Modifier.size(32.dp)) { Icon(Lu.TrashTwo, L("Видалити"), tint = c.secondary, modifier = Modifier.size(18.dp)) }
        }
        when (it.kind) {
            "note" -> if (d.optString("title").isNotBlank()) Text(d.optString("text"), color = c.text, fontSize = 15.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
            "list" -> {
                val arr = d.optJSONArray("items") ?: JSONArray()
                val done = (0 until arr.length()).count { arr.optJSONObject(it)?.optBoolean("d") == true }
                if (arr.length() > 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (done == arr.length()) L("Усе куплено") else L("Куплено {0} із {1}", done, arr.length()),
                        color = c.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton({ Haptic.tick(view); remaining = !remaining }) {
                        Text(if (remaining) L("Показати все") else L("Лише решта"))
                    }
                }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (remaining && o.optBoolean("d")) continue
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                        .toggleable(o.optBoolean("d"), role = Role.Checkbox) { onToggle(i) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (o.optBoolean("d")) Lu.SquareCheck else Lu.Square, null, tint = if (o.optBoolean("d")) c.accent else c.secondary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(o.optString("t"), color = if (o.optBoolean("d")) c.secondary else c.text, fontSize = 15.sp,
                            textDecoration = if (o.optBoolean("d")) TextDecoration.LineThrough else null)
                    }
                }
                val at = d.optLong("at")
                if (at > 0) Text("⏰ " + (if (at < System.currentTimeMillis()) L("Було ") else L("Нагадаю ")) + dayLower(dayLabel(at)) + L(" о ") + timeOf(at),
                    color = if (at < System.currentTimeMillis()) c.secondary else c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp))
            }
            "reminder" -> {
                val at = d.optLong("at")
                Text((if (at < System.currentTimeMillis()) L("Було ") else "") + dayLabel(at) + L(" о ") + timeOf(at), color = if (at < System.currentTimeMillis()) c.secondary else c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (it.kind == "list" || it.kind == "note") {
            val source = it
            TextButton({
                Haptic.tick(view)
                onNew(freshDraft(source))
            }) {
                Icon(if (it.kind == "list") Lu.Copy else Lu.Bell, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (it.kind == "list") L("Повторити список") else both(L("Нагадати обом"), L("Нагадати всім")))
            }
        }
        Text((if (it.mine) L("Ви") else peerName) + " · " + dayLower(dayLabel(it.ts)), color = c.secondary, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (ask) GlassDialog(onDismissRequest = { ask = false }, containerColor = c.card, title = { Text(both(L("Видалити для обох?"), L("Видалити для всіх?"))) },
        confirmButton = { TextButton({ ask = false; onDelete() }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ ask = false }) { Text(L("Скасувати")) } })
}

internal data class NoteDraft(val kind: String, val original: Shared.Item? = null, val data: JSONObject? = original?.data)

/** Копія не успадковує ані ідентифікатор, ані час чи відмітки попередньої покупки. */
internal fun freshDraft(source: Shared.Item): NoteDraft {
    val d = source.data
    if (source.kind == "note") {
        val text = listOf(d.optString("title"), d.optString("text")).filter(String::isNotBlank).joinToString("\n")
        return NoteDraft("reminder", data = JSONObject().put("text", text))
    }
    val items = JSONArray()
    d.optJSONArray("items")?.let { arr ->
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            items.put(JSONObject().put("t", row.optString("t")).put("d", false))
        }
    }
    return NoteDraft("list", data = JSONObject().put("title", d.optString("title")).put("items", items))
}

/** Редактор нотатки / списку / нагадування. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteEditor(draft: NoteDraft, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val c = LocalChat.current
    val kind = draft.kind
    val d = draft.data
    var title by remember { mutableStateOf(d?.optString("title") ?: "") }
    var text by remember { mutableStateOf(d?.optString("text") ?: "") }
    val list = remember {
        androidx.compose.runtime.mutableStateListOf<Pair<String, Boolean>>().apply {
            d?.optJSONArray("items")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { add(it.optString("t") to it.optBoolean("d")) } }
        }
    }
    var newItem by remember { mutableStateOf("") }
    var at by remember { mutableStateOf(d?.optLong("at")?.takeIf { it > 0 } ?: (System.currentTimeMillis() + 3600_000L)) }
    var pickTime by remember { mutableStateOf(false) }
    var listRemind by remember { mutableStateOf(kind == "list" && (d?.optLong("at") ?: 0L) > 0) }
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(when (kind) { "list" -> L("Список покупок"); "reminder" -> L("Нагадування"); else -> L("Нотатка") }) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (kind) {
                    "note" -> {
                        OutlinedTextField(title, { title = it }, placeholder = { Text(L("Заголовок")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(text, { text = it }, placeholder = { Text(L("Текст")) }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    }
                    "list" -> {
                        OutlinedTextField(title, { title = it }, placeholder = { Text(L("Назва (напр. «На вихідні»)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        list.forEachIndexed { i, (t, done) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (done) Lu.SquareCheck else Lu.Square, null, tint = c.accent,
                                    modifier = Modifier.size(22.dp).clickable { list[i] = list[i].first to !done })
                                // Пункт можна виправити прямо тут
                                androidx.compose.foundation.text.BasicTextField(
                                    t, { v -> list[i] = v to list[i].second }, singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = c.text, fontSize = 15.sp, fontFamily = Onest,
                                        textDecoration = if (done) TextDecoration.LineThrough else null),
                                    cursorBrush = SolidColor(c.accent),
                                    modifier = Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp)
                                )
                                Icon(Lu.X, L("Прибрати"), tint = c.secondary, modifier = Modifier.size(18.dp).clickable { if (i < list.size) list.removeAt(i) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(newItem, { newItem = it }, placeholder = { Text(L("Додати пункт")) }, singleLine = true, modifier = Modifier.weight(1f),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                                    if (newItem.isNotBlank()) { list.add(newItem.trim() to false); newItem = "" }
                                }))
                            IconButton({ if (newItem.isNotBlank()) { list.add(newItem.trim() to false); newItem = "" } }) { Icon(Lu.Plus, L("Додати"), tint = c.accent) }
                        }
                        // ⏰ Нагадати обом, коли йти в магазин
                        Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { listRemind = !listRemind }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lu.AlarmClock, null, tint = if (listRemind) c.accent else c.secondary, modifier = Modifier.size(22.dp))
                            Text(both(L("Нагадати обом"), L("Нагадати всім")), color = c.text, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            androidx.compose.material3.Switch(listRemind, { listRemind = it },
                                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = c.accent))
                        }
                        if (listRemind) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(L("1 год") to 3600_000L, L("3 год") to 3 * 3600_000L, L("Завтра 9:00") to -1L).forEach { (l, dl) ->
                                    Text(l, color = c.text, fontSize = 13.sp, modifier = Modifier.clip(Rd.s).background(c.list).clickable {
                                        at = if (dl > 0) System.currentTimeMillis() + dl else Calendar.getInstance().apply {
                                            add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                                        }.timeInMillis
                                    }.padding(horizontal = 10.dp, vertical = 6.dp))
                                }
                            }
                            Text(L("Коли: ") + dayLower(dayLabel(at)) + L(" о ") + timeOf(at) + "  ✎", color = c.accent, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { pickTime = true }.padding(vertical = 6.dp))
                        }
                    }
                    "reminder" -> {
                        OutlinedTextField(text, { text = it }, placeholder = { Text(L("Про що нагадати")) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(L("1 год") to 3600_000L, L("3 год") to 3 * 3600_000L, L("Завтра 9:00") to -1L).forEach { (l, dl) ->
                                Text(l, color = c.text, fontSize = 13.sp, modifier = Modifier.clip(Rd.s).background(c.list).clickable {
                                    at = if (dl > 0) System.currentTimeMillis() + dl else Calendar.getInstance().apply {
                                        add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                                    }.timeInMillis
                                }.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                        Text(L("Коли: ") + dayLower(dayLabel(at)) + L(" о ") + timeOf(at), color = c.accent, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { pickTime = true }.padding(vertical = 6.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = when (kind) {
                "list" -> newItem.isNotBlank() || list.any { it.first.isNotBlank() } || title.isNotBlank()
                "note" -> title.isNotBlank() || text.isNotBlank()
                else -> text.isNotBlank()
            }, onClick = {
                val j = JSONObject()
                when (kind) {
                    "note" -> j.put("title", title.trim()).put("text", text.trim())
                    "list" -> {
                        if (newItem.isNotBlank()) list.add(newItem.trim() to false)
                        j.put("title", title.trim()).put("items", JSONArray().apply { list.filter { it.first.isNotBlank() }.forEach { (t, dn) -> put(JSONObject().put("t", t.trim()).put("d", dn)) } })
                        if (listRemind) j.put("at", at)
                    }
                    "reminder" -> j.put("text", text.trim()).put("at", at)
                }
                if (j.optString("text").isNotBlank() || j.optString("title").isNotBlank() || (j.optJSONArray("items")?.length() ?: 0) > 0) onSave(j)
            }) { Text(L("Зберегти")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
    )
    if (pickTime) {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        val tp = androidx.compose.material3.rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), is24Hour = true)
        // день — з уже вибраного часу (раніше завжди «Сьогодні»: правка хвилин переносила завтрашнє нагадування на сьогодні)
        var dayOff by remember { mutableIntStateOf(run {
            val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            Math.floorDiv(at - today, 86_400_000L).toInt().coerceIn(0, 2)
        }) }
        GlassDialog(
            onDismissRequest = { pickTime = false }, containerColor = c.card, title = { Text(L("Час нагадування")) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row { listOf(0 to L("Сьогодні"), 1 to L("Завтра"), 2 to L("Післязавтра")).forEach { (v, l) ->
                        Text(l, color = if (dayOff == v) Color.White else c.text, fontSize = 13.sp, modifier = Modifier.padding(3.dp).clip(Rd.s)
                            .background(if (dayOff == v) c.brand else SolidColor(c.list)).clickable { dayOff = v }.padding(horizontal = 10.dp, vertical = 6.dp))
                    } }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.TimePicker(tp)
                }
            },
            confirmButton = {
                TextButton({
                    at = Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, dayOff); set(Calendar.HOUR_OF_DAY, tp.hour); set(Calendar.MINUTE, tp.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    pickTime = false
                }) { Text(L("Готово")) }
            },
            dismissButton = { TextButton({ pickTime = false }) { Text(L("Скасувати")) } }
        )
    }
}

// =====================================================================
//  Список бажань
// =====================================================================

/** «Список бажань»: свій із кожною людиною. Без [chatArg]: один особистий чат — одразу його список, кілька — огляд. */
@Composable
fun WishesScreen(nav: NavController, chatArg: String? = null) {
    val chats = rememberSharedChats(groups = false)
    when {
        chatArg != null -> WishesSpace(nav, chatArg, chats?.firstOrNull { it.chatId == chatArg }?.peerName)
        chats == null -> Box(Modifier.fillMaxSize().auroraStatic(LocalChat.current))
        chats.size <= 1 -> WishesSpace(nav, chats.firstOrNull()?.chatId, chats.firstOrNull()?.peerName)
        else -> SharedHub(nav, chats, wishes = true)
    }
}

@Composable
private fun WishesSpace(nav: NavController, chatId: String?, peerName: String?) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var wishes by remember { mutableStateOf<List<Shared.Wish>>(emptyList()) }
    var tab by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<Pair<Boolean, Shared.Wish?>?>(null) }
    val name = peerName ?: ""
    DisposableEffect(chatId) {
        val reg = chatId?.let { id -> Shared.listenWishes(id) { wishes = it } }
        onDispose { reg?.remove() }
    }
    val shown = wishes.filter { if (tab == 0) it.mine else !it.mine }

    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Список бажань") + (peerName?.let { " · $it" } ?: "")) { nav.back() }
            if (chatId == null) { Text(L("Спершу почніть чат."), color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column }
            Row(Modifier.padding(12.dp).glass(Rd.m, strong = true, depth = 8.dp).padding(3.dp)) {
                listOf(L("Мої бажання"), L("Бажання {0}", name)).forEachIndexed { i, l ->
                    val sel = tab == i
                    Text(l, color = if (sel) Color.White else c.secondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(if (sel) c.brand else SolidColor(Color.Transparent))
                            .clickable { Haptic.tick(view); tab = i }.padding(vertical = 9.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Text(
                if (tab == 0) L("Запишіть, що хотіли б отримати в подарунок. {0} бачить цей список.", name)
                else L("Натисніть «Я подарую», щоб тихо забронювати бажання — {0} цього не побачить.", name),
                color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)
            )
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown.isEmpty()) item { Text(if (tab == 0) L("Ваш список порожній. Натисніть ＋.") else L("Тут поки порожньо."), color = c.secondary, modifier = Modifier.padding(20.dp)) }
                items(shown, key = { it.id }) { w ->
                    val d = w.data
                    Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).clickable(enabled = w.mine) { edit = true to w }.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background((if (d.optBoolean("star")) Color(0xFFFF5C9C) else c.accent).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                Icon(if (d.optBoolean("star")) Lu.Heart else Lu.Gift, null, tint = if (d.optBoolean("star")) Color(0xFFFF5C9C) else c.accent, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(d.optString("t"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            if (d.optString("pr").isNotBlank()) Text(d.optString("pr"), color = c.accent, fontWeight = FontWeight.SemiBold)
                        }
                        if (d.optString("n").isNotBlank()) Text(d.optString("n"), color = c.text, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                        if (d.optString("l").isNotBlank()) Text(L("Відкрити посилання"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp).clickable { runCatching { uri.openUri(d.optString("l").let { if (it.startsWith("http")) it else "https://$it" }) } })
                        if (!w.mine) {
                            Spacer(Modifier.height(8.dp))
                            Text(if (w.reservedByMe) L("✓ Ви подаруєте (таємно)") else L("Я подарую"),
                                color = if (w.reservedByMe) c.online else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                modifier = Modifier.clip(Rd.s).background(if (w.reservedByMe) SolidColor(c.list) else c.brand)
                                    .clickable { Haptic.confirm(view); scope.launch { runCatching { Shared.reserve(chatId, w.id, !w.reservedByMe) } } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        if (tab == 0 && chatId != null) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp).size(60.dp).clip(Rd.m).background(c.addBrush)
                .clickable { edit = true to null }, contentAlignment = Alignment.Center
        ) { Icon(Lu.Plus, L("Додати бажання"), tint = c.onAdd) }
    }

    edit?.let { (_, w) ->
        val d = w?.data
        var t by remember { mutableStateOf(d?.optString("t") ?: "") }
        var n by remember { mutableStateOf(d?.optString("n") ?: "") }
        var l by remember { mutableStateOf(d?.optString("l") ?: "") }
        var pr by remember { mutableStateOf(d?.optString("pr") ?: "") }
        var star by remember { mutableStateOf(d?.optBoolean("star") ?: false) }
        GlassDialog(
            onDismissRequest = { edit = null }, containerColor = c.card,
            title = { Text(if (w == null) L("Нове бажання") else L("Бажання")) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(t, { t = it }, placeholder = { Text(L("Що хочеться")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(n, { n = it }, placeholder = { Text(L("Деталі: колір, розмір…")) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(l, { l = it }, placeholder = { Text(L("Посилання")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(pr, { pr = it }, placeholder = { Text(L("Орієнтовна ціна")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.clickable { star = !star }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lu.Heart, null, tint = if (star) Color(0xFFFF5C9C) else c.secondary, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(8.dp)); Text(L("Дуже хочу"), color = c.text)
                    }
                }
            },
            confirmButton = {
                TextButton({
                    if (t.isNotBlank() && chatId != null) {
                        val j = JSONObject().put("t", t.trim()).put("n", n.trim()).put("l", l.trim()).put("pr", pr.trim()).put("star", star)
                        scope.launch { runCatching { Shared.saveWish(chatId, j, w?.id) }.onFailure { Toast.makeText(ctx, L("Не вдалося зберегти"), Toast.LENGTH_SHORT).show() } }
                    }
                    edit = null
                }) { Text(L("Зберегти")) }
            },
            dismissButton = {
                Row {
                    if (w != null && chatId != null) TextButton({ scope.launch { runCatching { Shared.deleteWish(chatId, w.id) } }; edit = null }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
                    TextButton({ edit = null }) { Text(L("Скасувати")) }
                }
            }
        )
    }
}
