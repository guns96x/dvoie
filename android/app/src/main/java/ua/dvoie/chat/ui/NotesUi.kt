package ua.dvoie.chat.ui

import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Notes
import ua.dvoie.chat.data.PhraseTime
import ua.dvoie.chat.data.Reminders
import ua.dvoie.chat.data.Repeat
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Shared
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// =====================================================================
//  Нотатки: спершу свої, поділитися — за бажанням. Картка й редактор — NoteCard.kt
// =====================================================================

internal enum class NoteSection { PINNED, TODAY, TOMORROW, LATER, LISTS, NOTES, PAST }

internal val JSONObject.rows get() = optJSONArray("items") ?: JSONArray()
internal fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

/** Увесь текст запису: у нотаток перший рядок лежить окремо (`title`), у нагадувань — усе в `text`. */
internal fun Shared.Item.full(): String =
    if (kind == "reminder") data.optString("text")
    else listOf(data.optString("title"), data.optString("text")).filter(String::isNotBlank).joinToString("\n")

/** Розкласти записи: закріплене, за днями, списки, нотатки; виконане й давно минуле — в кінець. Порожніх розділів немає. */
internal fun noteSections(items: List<Shared.Item>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<NoteSection, List<Shared.Item>>> {
    fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    val today = day(now)
    fun of(i: Shared.Item): NoteSection {
        val at = i.nextAt(now)
        val plain = if (i.kind == "list") NoteSection.LISTS else NoteSection.NOTES
        return when {
            i.done -> NoteSection.PAST
            i.data.optBoolean("pin") -> NoteSection.PINNED
            at <= 0 -> plain
            // список після свого часу лишається списком: його ще могли не докупити
            i.kind == "list" && at < now -> plain
            day(at) < today -> NoteSection.PAST
            day(at) == today -> NoteSection.TODAY
            day(at) == today.plusDays(1) -> NoteSection.TOMORROW
            else -> NoteSection.LATER
        }
    }
    val by = items.groupBy(::of)
    val timed = setOf(NoteSection.TODAY, NoteSection.TOMORROW, NoteSection.LATER)
    return NoteSection.entries.mapNotNull { s ->
        by[s]?.let { l -> s to if (s in timed) l.sortedBy { it.nextAt(now) } else l.sortedByDescending { it.ts } }
    }
}

/** «молоко, хліб, яйця» → пункти списку; звичайне речення з комою — null. */
internal fun listRows(text: String): List<String>? {
    val rows = text.replace(Regex("^\\s*(?:купити|куплю|список|buy|shopping|list)(?::|\\s+)\\s*", RegexOption.IGNORE_CASE), "")
        .split(',', ';', '\n').map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
    return rows.takeIf { it.size >= 3 && it.all { r -> r.length <= 40 && r.split(' ').size <= 4 } }
        ?.map { r -> r.replaceFirstChar { it.uppercase() } }
}

internal fun whenLabel(at: Long, repeat: Repeat = Repeat.NONE): String {
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    val day = if (d == LocalDate.now().plusDays(1)) L("Завтра") else dayLabel(at)
    return "$day, ${timeOf(at)}" + if (repeat == Repeat.NONE) "" else " · " + repeatLabel(repeat).lowercase()
}

internal fun repeatLabel(r: Repeat) = when (r) {
    Repeat.NONE -> L("Без повтору"); Repeat.DAILY -> L("Щодня"); Repeat.WEEKLY -> L("Щотижня")
    Repeat.MONTHLY -> L("Щомісяця"); Repeat.YEARLY -> L("Щороку")
}

/** Чернетка для редактора. [space] — з ким: null — лише я. */
internal data class NoteDraft(val kind: String, val original: Shared.Item? = null, val data: JSONObject? = original?.data, val space: String? = original?.space)

/** Копія списку: без відміток, часу й ідентифікатора попередньої покупки. */
internal fun freshDraft(source: Shared.Item): NoteDraft {
    val rows = JSONArray()
    source.data.rows.objects().forEach { rows.put(JSONObject().put("t", it.optString("t")).put("d", false)) }
    return NoteDraft("list", data = JSONObject().put("title", source.data.optString("title")).put("items", rows), space = source.space)
}

private fun JSONObject.time(at: Long, repeat: Repeat) = apply { if (at > 0) { put("at", at); if (repeat != Repeat.NONE) put("rep", repeat.code) } }

/** Текст + час → запис. З часом це «нагадування» (його розуміють і старі версії), без — нотатка: перший рядок стає назвою. */
internal fun textNote(text: String, at: Long, repeat: Repeat, pin: Boolean = false): Pair<String, JSONObject> {
    val j = JSONObject(); val t = text.trim()
    if (pin) j.put("pin", true)
    if (at > 0) return "reminder" to j.put("text", t).time(at, repeat)
    return "note" to j.put("title", t.substringBefore('\n').trim()).put("text", t.substringAfter('\n', "").trim())
}

internal fun listNote(title: String, rows: List<Pair<String, Boolean>>, at: Long, repeat: Repeat, pin: Boolean = false): JSONObject =
    JSONObject().put("title", title.trim()).put("items", JSONArray().apply {
        rows.filter { it.first.isNotBlank() }.forEach { (t, d) -> put(JSONObject().put("t", t.trim()).put("d", d)) }
    }).time(at, repeat).apply { if (pin) put("pin", true) }

/**
 * «Нотатки»: мої (на цьому телефоні) й спільні з усіма людьми одним списком за днями; знизу — швидкий запис, що сам розуміє час.
 * [chatArg] — лише простір одного чату чи групи (зі шторки чату або зі сповіщення).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NotesScreen(nav: NavController, chatArg: String? = null, /** Лише для тестів: спільні записи без сервера. */ test: Map<String, List<Shared.Item>>? = null) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val chats = rememberSharedChats(groups = true)
    val own: Flow<List<Shared.Item>?> = remember(chatArg) { if (chatArg == null) Notes.mine() else flowOf(emptyList()) }
    val mine by own.collectAsState(null)
    val shared = remember { mutableStateMapOf<String, List<Shared.Item>>().apply { test?.let(::putAll) } }
    val spaces = remember(chats, chatArg) { if (chatArg != null) listOf(chatArg) else chats?.map { it.chatId } }
    var who by rememberSaveable { mutableStateOf("") }          // "" — усі, "me" — лише мої, інакше чат
    // Слухаємо лише те, що показуємо, і лише поки екран видно: для ста чатів «Лише мої» тримали сто платних підписок
    val live = if (chatArg != null || who.isEmpty()) spaces else if (who == "me") emptyList() else listOf(who)
    androidx.lifecycle.compose.LifecycleStartEffect(live) {
        val regs = if (test != null) emptyList() else live.orEmpty().map { id -> Shared.listenNotes(id) { shared[id] = it } }
        onStopOrDispose { regs.forEach { it.remove() } }
    }
    // Автори в групах — на імена учасників
    val names by produceState(emptyMap<String, String>(), chats) {
        value = chats.orEmpty().filter { it.isGroup && (chatArg == null || it.chatId == chatArg) }
            .flatMap { Groups.membersOf(it.chatId) }.associate { it.uid to it.name.ifEmpty { it.username } }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    // повернулися з налаштувань — перевіряємо знову
    var late by remember { mutableStateOf(!Reminders.exact(ctx)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { late = !Reminders.exact(ctx); onPauseOrDispose { } }

    var find by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var past by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<NoteDraft?>(null) }
    var kinds by remember { mutableStateOf(false) }
    var space by rememberSaveable { mutableStateOf(chatArg) }   // куди пише швидкий запис
    var seed by remember { mutableStateOf<String?>(null) }

    val all = mine.orEmpty() + shared.values.flatten()
    val shown = all.filter { i ->
        (who.isEmpty() || (if (who == "me") i.space == null else i.space == who)) &&
            (q.isBlank() || i.full().contains(q.trim(), true) || i.data.rows.objects().any { it.optString("t").contains(q.trim(), true) })
    }
    val sections = remember(shown, now) { noteSections(shown, now) }
    // вибраний лишається в рядку, навіть коли його записів (ще) не видно: інакше після повороту екрана не було чим повернутись до «Усі» (24.12.2026)
    val withNotes = chats.orEmpty().filter { !shared[it.chatId].isNullOrEmpty() || it.chatId == who }

    // запис не має обірватися, якщо вийти з екрана (без мережі переїзд у спільне чекає сервера)
    fun act(err: String, f: suspend () -> Unit) {
        Repo.scope.launch { runCatching { f() }.onFailure { withContext(Dispatchers.Main) { Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show() } } }
    }
    fun save(to: String?, kind: String, data: JSONObject, from: Shared.Item?) = act(L("Не вдалося зберегти")) { Notes.save(to, kind, data, from) }

    val ime = WindowInsets.isImeVisible
    val density = androidx.compose.ui.platform.LocalDensity.current
    var bar by remember { androidx.compose.runtime.mutableIntStateOf(with(density) { 130.dp.roundToPx() }) }   // поле й нижня панель разом: під ними список тане
    val listPad = remember(density) { object : PaddingValues {   // клавіатура їде щокадру: відступ читає лише розкладка списку
        override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 12.dp
        override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 12.dp
        override fun calculateTopPadding() = 6.dp
        override fun calculateBottomPadding() = with(density) { bar.toDp() } + 24.dp
    } }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        if (c.scenic) Spacer(Modifier.fillMaxWidth().height(210.dp).then(rememberScene(c, .68f)))
        Column(Modifier.fillMaxSize()) {
            val title = chats?.firstOrNull { it.chatId == chatArg }?.peerName
            ScreenHeader(L("Нотатки") + (title?.let { " · $it" } ?: ""), { nav.back() }) {
                IconButton({ Haptic.tick(view); find = !find; q = "" }) {
                    Icon(if (find) Lu.X else Lu.Search, if (find) L("Закрити пошук") else L("Пошук"), tint = c.onHeader)
                }
            }
            if (find) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Box(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) { SearchField(q, L("Знайти в нотатках"), focus) { q = it } }
            }
            // З ким: з’являється, щойно є що розрізняти
            if (chatArg == null && (withNotes.isNotEmpty() || who.isNotEmpty())) LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { WhoPill(L("Усі"), who == "") { who = "" } }
                item {
                    WhoPill(L("Лише мої"), who == "me", { Icon(Lu.Lock, null, tint = if (who == "me") c.onBrand else c.secondary, modifier = Modifier.size(14.dp)) }) {
                        who = "me"; space = null
                    }
                }
                items(withNotes, key = { it.chatId }) { ch ->
                    WhoPill(ch.peerName, who == ch.chatId, { Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 20.dp) }) { who = ch.chatId; space = ch.chatId }
                }
            }
            LazyColumn(Modifier.fillMaxSize().fadeBottom(30.dp) { bar - 10.dp.toPx() }, contentPadding = listPad,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (late && all.any { !it.done && it.nextAt(now) > now }) item(key = "exact") {
                    Row(Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(22.dp)).background(c.accent.copy(alpha = if (c.dark) 0.18f else 0.11f)).clickable {
                        Haptic.tick(view)
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + ctx.packageName))) }
                    }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lu.AlarmClock, null, tint = c.accent, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(L("Нагадування можуть запізнюватися"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(L("Дозвольте Dvoie точний час у налаштуваннях телефона"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                        Icon(Lu.ChevronRight, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    }
                }
                if (mine != null && all.isEmpty()) item { NotesEmpty(chatArg != null) { seed = it } }
                else if (mine != null && shown.isEmpty()) item { Text(L("Нічого не знайдено"), color = c.secondary, modifier = Modifier.padding(24.dp)) }
                sections.forEach { (s, list) ->
                    item(key = s.name) { SectionHead(s, list.size, past) { past = !past } }
                    if (s != NoteSection.PAST || past || q.isNotBlank()) items(list, key = { (it.space ?: "") + it.id }) { i ->
                        val ch = chats?.firstOrNull { it.chatId == i.space }
                        NoteCard(i, now, Modifier.animateItem(), chat = ch.takeIf { chatArg == null },
                            author = if (i.space == null || i.mine) null else if (ch?.isGroup == true) names[i.author] ?: L("Учасник") else ch?.peerName,
                            onEdit = { editing = NoteDraft(i.kind, i) },
                            onNew = { editing = it },
                            onToggle = { n, v -> act(L("Не вдалося позначити")) { Notes.toggle(i, n, v) } },
                            onDone = { v -> act(L("Не вдалося позначити")) { Notes.setDone(i, v) } },
                            onPin = { save(i.space, i.kind, JSONObject(i.data.toString()).apply { if (optBoolean("pin")) remove("pin") else put("pin", true) }, i) },
                            onDelete = { act(L("Не вдалося видалити")) { Notes.delete(i) } })
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { bar = it.height }.imePadding().then(if (ime) Modifier else Modifier.navigationBarsPadding()).padding(bottom = if (ime) 8.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickNote(space, chats.orEmpty(), fixed = chatArg != null, seed = seed, onSeeded = { seed = null }, onSpace = { space = it },
                onKinds = { kinds = true }, onNewGroup = { nav.navigate("newgroup") }) { kind, data -> save(space, kind, data, null) }
            if (chatArg == null && !ime) AppDock(nav, 2)
        }
    }

    if (kinds) GlassSheet({ kinds = false }, scroll = true) {
        AddRow(Lu.StickyNote, L("Нотатка"), L("Записати думку, адресу, розміри"), listOf(Color(0xFFFFB86B), Color(0xFFFF7A59))) { kinds = false; editing = NoteDraft("note", space = space) }
        AddRow(Lu.ListChecks, L("Список"), L("Покупки чи справи: відмічайте зроблене"), listOf(Color(0xFF6EE7A8), Color(0xFF2BB673))) { kinds = false; editing = NoteDraft("list", space = space) }
        AddRow(Lu.AlarmClock, L("Нагадування"), L("Сповіщення у вибраний час, можна з повтором"), listOf(Color(0xFF6FD6FF), Color(0xFF3A8DFF))) { kinds = false; editing = NoteDraft("reminder", space = space) }
        Spacer(Modifier.height(26.dp))
    }
    editing?.let { d ->
        NoteEditor(d, chats.orEmpty(), fixed = chatArg != null, onNewGroup = { editing = null; nav.navigate("newgroup") }, onDismiss = { editing = null }) { to, kind, data ->
            editing = null; save(to, kind, data, d.original)
        }
    }
}

@Composable
private fun WhoPill(text: String, on: Boolean, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val lit = androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, androidx.compose.animation.core.tween(180), label = "who")
    Row(Modifier.clip(CircleShape).background(c.card).drawBehind { drawRect(c.brand, alpha = lit.value) }.clickable(role = Role.Tab) { Haptic.tick(view); onClick() }
        .padding(start = if (icon != null) 8.dp else 14.dp, end = 14.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { icon(); Spacer(Modifier.width(7.dp)) }
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) c.onBrand else c.text, maxLines = 1)
    }
}

@Composable
private fun SectionHead(s: NoteSection, n: Int, open: Boolean, onToggle: () -> Unit) {
    val c = LocalChat.current
    val name = when (s) {
        NoteSection.PINNED -> L("Закріплене"); NoteSection.TODAY -> L("Сьогодні"); NoteSection.TOMORROW -> L("Завтра"); NoteSection.LATER -> L("Далі")
        NoteSection.LISTS -> L("Списки"); NoteSection.NOTES -> L("Нотатки"); NoteSection.PAST -> L("Виконані й минулі")
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (s == NoteSection.PAST) Modifier.clickable(onClick = onToggle) else Modifier)
        .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = if (c.scenic) c.text else c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (s == NoteSection.PAST) {
            Text(" · $n", color = c.secondary, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Icon(if (open) Lu.ChevronDown else Lu.ChevronRight, if (open) L("Згорнути") else L("Розгорнути"), tint = c.secondary, modifier = Modifier.size(18.dp))
        }
    }
}

/** Порожньо: приклади можна торкнутися — фраза стане в поле, а час під нею розпізнається. */
@Composable
private fun NotesEmpty(shared: Boolean, onTry: (String) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    Column(Modifier.fillMaxWidth().padding(top = 26.dp, start = 8.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (shared) L("Спільних записів ще немає") else L("Пишіть як думаєте — час розпізнається сам"), color = c.text, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
        Text(if (shared) L("Те, що запишете тут, бачитимуть усі в цьому чаті.") else L("Записи бачите лише ви. Будь-яким можна поділитися з близькими."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(4.dp))
        listOf(Lu.AlarmClock to L("Завтра о 9 купити квіти"), Lu.RefreshCw to L("Щодня о 20:00 полити вазони"), Lu.ListChecks to L("Молоко, хліб, яйця")).forEach { (i, t) ->
            Row(Modifier.clip(RoundedCornerShape(21.dp)).background(c.card).clickable { Haptic.tick(view); onTry(t) }.heightIn(min = 42.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(i, null, tint = c.accent, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(10.dp))
                Text(t, color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

/** Швидкий запис: «завтра о 9 купити хліб» → над полем «Завтра, 09:00»; дотик змінює час, хрестик лишає просто текст. */
@Composable
internal fun QuickNote(space: String?, chats: List<Chat>, fixed: Boolean, seed: String?, onSeeded: () -> Unit, onSpace: (String?) -> Unit, onKinds: () -> Unit,
                       onNewGroup: () -> Unit, onAdd: (String, JSONObject) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    var text by rememberSaveable { mutableStateOf("") }
    var plain by rememberSaveable { mutableStateOf(false) }      // час у фразі — просто слова
    var picked by remember { mutableStateOf<Pair<Long, Repeat>?>(null) }
    var asText by rememberSaveable { mutableStateOf(false) }     // кома — це речення, а не список
    var pickTime by remember { mutableStateOf(false) }
    var pickWho by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun clear() { plain = false; picked = null; asText = false }
    LaunchedEffect(seed) { if (seed != null) { text = seed; clear(); focus.requestFocus(); onSeeded() } }
    val phrase = remember(text) { if (text.isBlank()) null else PhraseTime.parse(text) }
    val found = phrase?.at != null && !plain
    val at = picked?.first ?: phrase?.at?.takeIf { found } ?: 0L
    val rep = picked?.second ?: phrase?.repeat?.takeIf { found } ?: Repeat.NONE
    val body = if (found) phrase!!.text.ifBlank { text.trim() } else text.trim()
    val rows = remember(body) { listRows(body) }
    fun send() {
        if (body.isBlank()) return
        Haptic.confirm(view)
        if (rows != null && !asText) onAdd("list", listNote("", rows.map { it to false }, at, rep))
        else textNote(body, at, rep).let { (k, d) -> onAdd(k, d) }
        text = ""; clear()
    }
    // обведення й плюс у кружечку: погляд ішов на приклади, а саме поле зливалось із нижньою панеллю
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).glass(RoundedCornerShape(28.dp), strong = true, depth = 14.dp).border(1.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(28.dp)).animateContentSize()) {
        if (text.isNotBlank()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            NoteChip(Lu.AlarmClock, if (at > 0) whenLabel(at, rep) else L("Нагадати"), at > 0, onX = if (at > 0) { { plain = true; picked = null } } else null) { pickTime = true }
            if (rows != null) NoteChip(Lu.ListChecks, L("Списком: {0}", rows.size), !asText) { asText = !asText }
            if (!fixed) SpaceChip(space, chats) { pickWho = true }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable { Haptic.tick(view); onKinds() }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(c.accent.copy(alpha = if (c.dark) 0.2f else 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Lu.Plus, L("Додати"), tint = c.accent, modifier = Modifier.size(21.dp))
                }
            }
            BasicTextField(text, { text = it; if (it.isBlank()) clear() }, maxLines = 4,
                textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Onest), cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 8.dp).focusRequester(focus),
                decorationBox = { inner ->
                    Box { if (text.isEmpty()) Hint(L("Нотатка або «завтра о 9…»"), 16f, c.secondary, if (bigFont()) 2 else 1); inner() }
                })
            AnimatedVisibility(text.isNotBlank()) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(c.brand).clickable { send() }, contentAlignment = Alignment.Center) {
                    Icon(Lu.Check, L("Зберегти"), tint = c.onBrand, modifier = Modifier.size(21.dp))
                }
            }
        }
    }
    if (pickTime) WhenDialog(at, rep, { pickTime = false }) { a, r ->
        pickTime = false
        if (a > 0) picked = a to r else { picked = null; plain = true }
    }
    if (pickWho) SpacePicker(space, chats, { pickWho = false }, onNewGroup) { pickWho = false; onSpace(it) }
}

@Composable
internal fun NoteChip(icon: ImageVector, text: String, on: Boolean, onX: (() -> Unit)? = null, offLabel: String = L("Без нагадування"), onClick: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    Row(Modifier.clip(CircleShape).background(if (on) c.accent.copy(alpha = if (c.dark) 0.22f else 0.13f) else c.text.copy(alpha = 0.06f))
        .clickable { Haptic.tick(view); onClick() }.padding(start = 11.dp, end = if (onX != null) 4.dp else 12.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (on) c.accent else c.secondary, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(6.dp))
        Text(text, color = if (on) c.text else c.secondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (onX != null) Box(Modifier.size(28.dp).clip(CircleShape).clickable { Haptic.tick(view); onX() }, contentAlignment = Alignment.Center) {
            Icon(Lu.X, offLabel, tint = c.secondary, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
internal fun SpaceChip(space: String?, chats: List<Chat>, onClick: () -> Unit) {
    val ch = chats.firstOrNull { it.chatId == space }
    NoteChip(if (ch == null) Lu.Lock else if (ch.isGroup) Lu.Users else Lu.User, ch?.peerName ?: L("Лише я"), ch != null, onClick = onClick)
}

/** З ким поділитися: «Лише я», люди, групи. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpacePicker(space: String?, chats: List<Chat>, onDismiss: () -> Unit, onNewGroup: () -> Unit, onPick: (String?) -> Unit) {
    val c = LocalChat.current
    @Composable fun row(on: Boolean, title: String, sub: String?, lead: @Composable () -> Unit, click: () -> Unit) =
        Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            lead(); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (on) Icon(Lu.Check, null, tint = c.accent, modifier = Modifier.size(20.dp))
        }
    @Composable fun badge(i: ImageVector) = Box(Modifier.size(40.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(i, null, tint = c.onBrand, modifier = Modifier.size(19.dp)) }
    GlassSheet(onDismiss) {
        SheetTitle(L("З ким"), Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            row(space == null, L("Лише я"), L("На цьому телефоні; входить у резервну копію"), { badge(Lu.Lock) }) { onPick(null) }
            chats.forEach { ch -> row(space == ch.chatId, ch.peerName, null, { Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 40.dp) }) { onPick(ch.chatId) } }
            row(false, L("Нова група"), L("Спільне на кількох людей"), { badge(Lu.Users) }) { onDismiss(); onNewGroup() }
        }
        Spacer(Modifier.height(26.dp))
    }
}
