package ua.dvoie.chat.ui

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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Shared
import java.io.File
import java.util.Calendar

/** Перший (і єдиний) чат пари — спільний простір прив'язаний до нього. */
@Composable
private fun rememberPairChat(): Pair<String, String>? {
    val v by produceState<Pair<String, String>?>(null) {
        value = Repo.dao.chats().firstOrNull { !it.isGroup }?.let { it.chatId to it.peerName }
    }
    return v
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pair = rememberPairChat()
    var items by remember { mutableStateOf<List<Shared.Item>>(emptyList()) }
    var filter by remember { mutableIntStateOf(0) }
    var addMenu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<String, Shared.Item?>?>(null) }

    val chatId = pair?.first
    DisposableEffect(chatId) {
        val reg = chatId?.let { id -> Shared.listenNotes(id) { items = it } }
        onDispose { reg?.remove() }
    }

    val kinds = listOf(null to L("Усе"), "note" to L("Нотатки"), "list" to L("Покупки"), "reminder" to L("Нагадування"))
    val shown = items.filter { kinds[filter].first == null || it.kind == kinds[filter].first }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Спільне") + (pair?.second?.let { " · $it" } ?: "")) { nav.back() }
            if (chatId == null) {
                Text(L("Спершу почніть чат — спільний простір з'явиться для вас обох."), color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(kinds.size) { i ->
                            val sel = filter == i
                            Text(kinds[i].second, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.White else c.text,
                                modifier = Modifier.selFill(sel, RoundedCornerShape(14.dp), c, SolidColor(c.card))
                                    .dvClickable(pressed = 0.94f) { filter = i }.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
                if (shown.isEmpty()) item {
                    EmptyArt(Lu.NotebookPen, null, L("Тут поки порожньо. Натисніть ＋, щоб додати нотатку, список покупок чи нагадування."))
                }
                items(shown, key = { it.id }) { it2 ->
                    NoteCard(it2, pair.second,
                        onEdit = { editing = it2.kind to it2 },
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
        // ＋
        Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 22.dp, bottom = 96.dp).size(58.dp)
                .then(if (c.neon) Modifier.brandFill(RoundedCornerShape(20.dp), c, 14.dp)
                else Modifier.softShadow(RoundedCornerShape(20.dp), 14.dp, c.accent.copy(alpha = 0.45f)).clip(RoundedCornerShape(20.dp))
                .background(c.brand).background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.18f), 0.5f to Color.Transparent)))
                .dvClickable(pressed = 0.9f) { addMenu = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(Lu.Plus, L("Додати"), tint = Color.White, modifier = Modifier.size(26.dp))
        }
        AppDock(nav, 2, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }

    if (addMenu) DvSheet(onDismissRequest = { addMenu = false }, containerColor = c.card) {
        AddRow(Lu.StickyNote, L("Нотатка"), L("Текст для вас обох"), listOf(Color(0xFFFFB86B), Color(0xFFFF7A59))) { addMenu = false; editing = "note" to null }
        AddRow(Lu.ShoppingCart, L("Список покупок"), L("Відмічайте куплене — бачать обоє"), listOf(Color(0xFF6EE7A8), Color(0xFF2BB673))) { addMenu = false; editing = "list" to null }
        AddRow(Lu.AlarmClock, L("Нагадування"), L("Сповіщення прийде вам обом у вказаний час"), listOf(Color(0xFF6FD6FF), Color(0xFF3A8DFF))) { addMenu = false; editing = "reminder" to null }
        Spacer(Modifier.height(26.dp))
    }

    editing?.let { (kind, item) ->
        if (chatId != null) NoteEditor(kind, item, onDismiss = { editing = null }) { data ->
            editing = null
            scope.launch { runCatching { Shared.saveNote(chatId, kind, data, item?.id, item?.ts) }.onFailure { Toast.makeText(ctx, L("Не вдалося зберегти"), Toast.LENGTH_SHORT).show() } }
        }
    }

}

@Composable
private fun AddRow(icon: ImageVector, title: String, sub: String, g: List<Color>, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().dvClickable(pressed = 0.98f, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, color = c.text, fontSize = 16.sp); Text(sub, color = c.secondary, fontSize = 13.sp) }
    }
}

@Composable
private fun NoteCard(it: Shared.Item, peerName: String, onEdit: () -> Unit, onToggle: (Int) -> Unit, onDelete: () -> Unit) {
    val c = LocalChat.current
    var ask by remember { mutableStateOf(false) }
    val d = it.data
    // свій колір для кожного типу (як у меню «＋»): нотатка — бурштин, покупки — зелений, нагадування — блакитний
    val tint = when (it.kind) { "list" -> Color(0xFF2BB673); "reminder" -> Color(0xFF3A8DFF); else -> Color(0xFFFF9F43) }
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), strong = true, depth = 10.dp)
        .then(if (c.neon) Modifier.border(1.dp, Brush.linearGradient(listOf(tint.copy(alpha = 0.55f), c.accent2.copy(alpha = 0.25f))), RoundedCornerShape(20.dp)) else Modifier)
        .dvClickable(pressed = 0.985f) { onEdit() }
        .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(when (it.kind) { "list" -> Lu.ShoppingCart; "reminder" -> Lu.AlarmClock; else -> Lu.StickyNote }, tint)
            Spacer(Modifier.width(10.dp))
            Text(
                when (it.kind) {
                    "reminder" -> d.optString("text")
                    else -> d.optString("title").ifBlank { if (it.kind == "list") L("Покупки") else d.optString("text").take(40) }
                },
                color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            IconButton({ ask = true }, Modifier.size(36.dp)) { Icon(Lu.TrashTwo, L("Видалити"), tint = c.secondary, modifier = Modifier.size(18.dp)) }
        }
        when (it.kind) {
            "note" -> if (d.optString("title").isNotBlank()) Text(d.optString("text"), color = c.text, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 8, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, end = 8.dp))
            "list" -> {
                val arr = d.optJSONArray("items") ?: JSONArray()
                // прогрес: скільки вже куплено
                val total = arr.length(); val done = (0 until total).count { k -> arr.optJSONObject(k)?.optBoolean("d") == true }
                if (total > 0) Row(Modifier.padding(top = 8.dp, bottom = 2.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val prog by androidx.compose.animation.core.animateFloatAsState(done / total.toFloat(), label = "prog")
                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(c.divider)) {
                        Box(Modifier.fillMaxWidth(prog).fillMaxHeight().clip(CircleShape).background(tint))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(L("{0} з {1}", done.toString(), total.toString()), color = if (done == total) tint else c.secondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    Row(Modifier.fillMaxWidth().padding(end = 8.dp).clip(RoundedCornerShape(10.dp)).dvClickable(pressed = 0.98f) { onToggle(i) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (o.optBoolean("d")) Lu.SquareCheck else Lu.Square, null, tint = if (o.optBoolean("d")) tint else c.secondary, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(o.optString("t"), color = if (o.optBoolean("d")) c.secondary else c.text, fontSize = 15.sp,
                            textDecoration = if (o.optBoolean("d")) TextDecoration.LineThrough else null)
                    }
                }
                val at = d.optLong("at")
                if (at > 0) Text("⏰ " + (if (at < System.currentTimeMillis()) L("Було ") else L("Нагадаю ")) + dayLabel(at).lowercase() + L(" о ") + timeOf(at),
                    color = if (at < System.currentTimeMillis()) c.secondary else c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp))
            }
            "reminder" -> {
                val at = d.optLong("at")
                Text((if (at < System.currentTimeMillis()) L("Було ") else "") + dayLabel(at) + L(" о ") + timeOf(at), color = if (at < System.currentTimeMillis()) c.secondary else tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            }
        }
        Text((if (it.mine) L("Ви") else peerName) + " · " + dayLabel(it.ts).lowercase(), color = c.secondary, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (ask) DvAlertDialog(onDismissRequest = { ask = false }, containerColor = c.card, title = { Text(L("Видалити для обох?")) },
        confirmButton = { DvTextButton({ ask = false; onDelete() }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { DvTextButton({ ask = false }) { Text(L("Скасувати")) } })
}

/** Редактор нотатки / списку / нагадування. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteEditor(kind: String, item: Shared.Item?, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val c = LocalChat.current
    val d = item?.data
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
    DvAlertDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(when (kind) { "list" -> L("Список покупок"); "reminder" -> L("Нагадування"); else -> L("Нотатка") }) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (kind) {
                    "note" -> {
                        DvField(title, { title = it }, placeholder = { Text(L("Заголовок")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        DvField(text, { text = it }, placeholder = { Text(L("Текст")) }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    }
                    "list" -> {
                        DvField(title, { title = it }, placeholder = { Text(L("Назва (напр. «На вихідні»)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                                Icon(Lu.X, L("Прибрати"), tint = c.secondary, modifier = Modifier.size(18.dp).clickable { list.removeAt(i) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DvField(newItem, { newItem = it }, placeholder = { Text(L("Додати пункт")) }, singleLine = true, modifier = Modifier.weight(1f),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                                    if (newItem.isNotBlank()) { list.add(newItem.trim() to false); newItem = "" }
                                }))
                            IconButton({ if (newItem.isNotBlank()) { list.add(newItem.trim() to false); newItem = "" } }) { Icon(Lu.Plus, L("Додати"), tint = c.accent) }
                        }
                        // ⏰ Нагадати обом, коли йти в магазин
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { listRemind = !listRemind }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lu.AlarmClock, null, tint = if (listRemind) c.accent else c.secondary, modifier = Modifier.size(22.dp))
                            Text(L("Нагадати обом"), color = c.text, modifier = Modifier.weight(1f).padding(start = 8.dp))
                            androidx.compose.material3.Switch(listRemind, { listRemind = it },
                                colors = dvSwitchColors())
                        }
                        if (listRemind) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(L("1 год") to 3600_000L, L("3 год") to 3 * 3600_000L, L("Завтра 9:00") to -1L).forEach { (l, dl) ->
                                    Text(l, color = c.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.list).clickable {
                                        at = if (dl > 0) System.currentTimeMillis() + dl else Calendar.getInstance().apply {
                                            add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                                        }.timeInMillis
                                    }.padding(horizontal = 10.dp, vertical = 6.dp))
                                }
                            }
                            Text(L("Коли: ") + dayLabel(at).lowercase() + L(" о ") + timeOf(at) + "  ✎", color = c.accent, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { pickTime = true }.padding(vertical = 6.dp))
                        }
                    }
                    "reminder" -> {
                        DvField(text, { text = it }, placeholder = { Text(L("Про що нагадати")) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(L("1 год") to 3600_000L, L("3 год") to 3 * 3600_000L, L("Завтра 9:00") to -1L).forEach { (l, dl) ->
                                Text(l, color = c.text, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.list).clickable {
                                    at = if (dl > 0) System.currentTimeMillis() + dl else Calendar.getInstance().apply {
                                        add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                                    }.timeInMillis
                                }.padding(horizontal = 10.dp, vertical = 6.dp))
                            }
                        }
                        Text(L("Коли: ") + dayLabel(at).lowercase() + L(" о ") + timeOf(at), color = c.accent, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { pickTime = true }.padding(vertical = 6.dp))
                    }
                }
            }
        },
        confirmButton = {
            DvTextButton({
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
        dismissButton = { DvTextButton(onDismiss) { Text(L("Скасувати")) } }
    )
    if (pickTime) {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        val tp = androidx.compose.material3.rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), is24Hour = true)
        var dayOff by remember { mutableIntStateOf(0) }
        DvAlertDialog(
            onDismissRequest = { pickTime = false }, containerColor = c.card, title = { Text(L("Час нагадування")) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row { listOf(0 to L("Сьогодні"), 1 to L("Завтра"), 2 to L("Післязавтра")).forEach { (v, l) ->
                        Text(l, color = if (dayOff == v) Color.White else c.text, fontSize = 13.sp, modifier = Modifier.padding(3.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (dayOff == v) c.brand else SolidColor(c.list)).clickable { dayOff = v }.padding(horizontal = 10.dp, vertical = 6.dp))
                    } }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.TimePicker(tp)
                }
            },
            confirmButton = {
                DvTextButton({
                    at = Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, dayOff); set(Calendar.HOUR_OF_DAY, tp.hour); set(Calendar.MINUTE, tp.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    pickTime = false
                }) { Text(L("Готово")) }
            },
            dismissButton = { DvTextButton({ pickTime = false }) { Text(L("Скасувати")) } }
        )
    }
}

// =====================================================================
//  Список бажань
// =====================================================================

@Composable
fun WishesScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val pair = rememberPairChat()
    var wishes by remember { mutableStateOf<List<Shared.Wish>>(emptyList()) }
    var tab by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<Pair<Boolean, Shared.Wish?>?>(null) }
    val chatId = pair?.first
    DisposableEffect(chatId) {
        val reg = chatId?.let { id -> Shared.listenWishes(id) { wishes = it } }
        onDispose { reg?.remove() }
    }
    val shown = wishes.filter { if (tab == 0) it.mine else !it.mine }

    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Список бажань")) { nav.back() }
            if (chatId == null) { Text(L("Спершу почніть чат."), color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column }
            Row(Modifier.padding(12.dp).glass(RoundedCornerShape(16.dp), strong = true, depth = 8.dp).padding(3.dp)) {
                listOf(L("Мої бажання"), L("Бажання {0}", pair.second)).forEachIndexed { i, l ->
                    val sel = tab == i
                    Text(l, color = if (sel) Color.White else c.secondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.weight(1f).selFill(sel, RoundedCornerShape(13.dp), c, SolidColor(Color.Transparent))
                            .clickable { Haptic.tick(view); tab = i }.padding(vertical = 9.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Text(
                if (tab == 0) L("Запишіть, що хотіли б отримати в подарунок. {0} бачить цей список.", pair.second)
                else L("Натисніть «Я подарую», щоб тихо забронювати бажання — {0} цього не побачить.", pair.second),
                color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)
            )
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shown.isEmpty()) item { EmptyArt(Lu.Gift, null, if (tab == 0) L("Ваш список порожній. Натисніть ＋.") else L("Тут поки порожньо.")) }
                items(shown, key = { it.id }) { w ->
                    val d = w.data
                    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), strong = true, depth = 10.dp).clickable(enabled = w.mine) { edit = true to w }.padding(14.dp)) {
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
                                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (w.reservedByMe) SolidColor(c.list) else c.brand)
                                    .clickable { Haptic.confirm(view); scope.launch { runCatching { Shared.reserve(chatId, w.id, !w.reservedByMe) } } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        if (tab == 0 && chatId != null) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp).size(60.dp).brandFill(RoundedCornerShape(20.dp), c)
                .clickable { edit = true to null }, contentAlignment = Alignment.Center
        ) { Icon(Lu.Plus, L("Додати бажання"), tint = Color.White) }
    }

    edit?.let { (_, w) ->
        val d = w?.data
        var t by remember { mutableStateOf(d?.optString("t") ?: "") }
        var n by remember { mutableStateOf(d?.optString("n") ?: "") }
        var l by remember { mutableStateOf(d?.optString("l") ?: "") }
        var pr by remember { mutableStateOf(d?.optString("pr") ?: "") }
        var star by remember { mutableStateOf(d?.optBoolean("star") ?: false) }
        DvAlertDialog(
            onDismissRequest = { edit = null }, containerColor = c.card,
            title = { Text(if (w == null) L("Нове бажання") else L("Бажання")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DvField(t, { t = it }, placeholder = { Text(L("Що хочеться")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    DvField(n, { n = it }, placeholder = { Text(L("Деталі: колір, розмір…")) }, modifier = Modifier.fillMaxWidth())
                    DvField(l, { l = it }, placeholder = { Text(L("Посилання")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    DvField(pr, { pr = it }, placeholder = { Text(L("Орієнтовна ціна")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.clickable { star = !star }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lu.Heart, null, tint = if (star) Color(0xFFFF5C9C) else c.secondary, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(8.dp)); Text(L("Дуже хочу"), color = c.text)
                    }
                }
            },
            confirmButton = {
                DvTextButton({
                    if (t.isNotBlank() && chatId != null) {
                        val j = JSONObject().put("t", t.trim()).put("n", n.trim()).put("l", l.trim()).put("pr", pr.trim()).put("star", star)
                        scope.launch { runCatching { Shared.saveWish(chatId, j, w?.id) }.onFailure { Toast.makeText(ctx, L("Не вдалося зберегти"), Toast.LENGTH_SHORT).show() } }
                    }
                    edit = null
                }) { Text(L("Зберегти")) }
            },
            dismissButton = {
                Row {
                    if (w != null && chatId != null) DvTextButton({ scope.launch { runCatching { Shared.deleteWish(chatId, w.id) } }; edit = null }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
                    DvTextButton({ edit = null }) { Text(L("Скасувати")) }
                }
            }
        )
    }
}
