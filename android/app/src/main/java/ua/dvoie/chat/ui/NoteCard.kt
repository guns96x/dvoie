package ua.dvoie.chat.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.PhraseTime
import ua.dvoie.chat.data.Repeat
import ua.dvoie.chat.data.Shared
import java.time.LocalDate
import java.time.ZoneId

/** Посилання ловить палець не далі свого рядка: типові 48 dp накрили б і сусідній, і дотик по словах відкривав би сайт замість правки. */
@Composable
private fun LinkArea(content: @Composable () -> Unit) {
    val v = LocalViewConfiguration.current
    androidx.compose.runtime.CompositionLocalProvider(LocalViewConfiguration provides remember(v) {
        object : androidx.compose.ui.platform.ViewConfiguration by v { override val minimumTouchTargetSize = DpSize(48.dp, 34.dp) }
    }, content)
}

/** Картка запису. [chat] — з ким спільна (аватарка праворуч), [author] — хто написав, якщо не я. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteCard(i: Shared.Item, now: Long, modifier: Modifier = Modifier, chat: Chat? = null, author: String? = null, onEdit: () -> Unit, onNew: (NoteDraft) -> Unit,
                      onToggle: (Int, Boolean) -> Unit, onDone: (Boolean) -> Unit, onPin: () -> Unit, onDelete: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    @Suppress("DEPRECATION") val clip = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var remaining by rememberSaveable(i.id) { mutableStateOf(false) }
    val d = i.data
    val at = i.nextAt(now)
    val full = i.full()
    val head = full.substringBefore('\n').ifBlank { if (i.kind == "list") L("Список") else "" }
    val body = full.substringAfter('\n', "")
    // «якщо в нагадуваннях є посилання, треба, щоб воно було посиланням» (власник, 30.12): дотик по ньому відкриває його, по решті картки — правка
    // [struck] — риска й на посиланні: у заголовку її кладе сам текст, а рядки списку викреслює StrikeText
    @Composable fun link(s: String, faded: Boolean = false, struck: Boolean = false) = remember(s, faded, struck, c) { RichText.links(s, if (faded) c.secondary else c.accent, struck) }
    val rows = d.rows
    val got = rows.objects().count { it.optBoolean("d") }
    val leaving = remember(i.id) { androidx.compose.runtime.mutableStateListOf<Int>() }   // щойно закреслене: рядок зникає, коли риска дійшла кінця
    val strike = androidx.compose.runtime.rememberCoroutineScope()
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), strong = true, depth = 8.dp)
        .combinedClickable(onLongClick = { Haptic.long(view); menu = true }) { onEdit() }.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (i.kind == "reminder" && i.repeat == Repeat.NONE) DoneMark(i.done) { onDone(!i.done) }
            else Box(Modifier.size(34.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(when { i.kind == "list" -> Lu.ListChecks; at > 0 -> Lu.RefreshCw; else -> Lu.StickyNote }, null, tint = c.accent, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                LinkArea { Text(link(head, i.done, i.done), color = if (i.done) c.secondary else c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (i.done) TextDecoration.LineThrough else null) }
                if (at > 0) Text(whenLabel(at, i.repeat), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = if (i.done || (i.kind == "list" && at < now)) c.secondary else if (at < now) MaterialTheme.colorScheme.error else c.accent)
            }
            if (d.optBoolean("pin")) Icon(Lu.Pin, L("Закріплено"), tint = c.secondary, modifier = Modifier.padding(horizontal = 4.dp).size(15.dp))
            if (chat != null) Avatar(chat.peerName, chat.peerPhoto, chat.seed(), 24.dp, Modifier.padding(start = 4.dp).semantics { contentDescription = L("Спільне: {0}", chat.peerName) })
            Box {
                IconButton({ menu = true }, Modifier.size(38.dp)) { Icon(Lu.EllipsisVertical, L("Дії"), tint = c.secondary, modifier = Modifier.size(18.dp)) }
                GlassMenu(menu, { menu = false }) {
                    MenuRow(Lu.Pin, if (d.optBoolean("pin")) L("Відкріпити") else L("Закріпити")) { menu = false; onPin() }
                    if (i.kind == "list") MenuRow(Lu.RefreshCw, L("Повторити список")) { menu = false; onNew(freshDraft(i)) }
                    MenuRow(Lu.Copy, L("Копіювати")) {
                        menu = false
                        clip.setText(AnnotatedString((listOf(full) + rows.objects().map { (if (it.optBoolean("d")) "✓ " else "– ") + it.optString("t") }).filter(String::isNotBlank).joinToString("\n")))
                    }
                    MenuRow(Lu.TrashTwo, L("Видалити"), MaterialTheme.colorScheme.error) { menu = false; ask = true }
                }
            }
        }
        if (body.isNotBlank()) LinkArea { Text(link(body), color = c.text, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)) }
        if (rows.length() > 0) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (got == rows.length()) L("Усе готово") else L("Готово {0} із {1}", got, rows.length()), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 2.dp))
                if (got in 1 until rows.length()) TextButton({ Haptic.tick(view); remaining = !remaining }) { Text(if (remaining) L("Показати все") else L("Лише решта")) }
            }
            for (n in 0 until rows.length()) {
                val o = rows.optJSONObject(n) ?: continue
                val on = o.optBoolean("d")
                if (remaining && on && got < rows.length() && n !in leaving) continue
                Row(Modifier.fillMaxWidth().padding(end = 8.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                    .toggleable(on, role = Role.Checkbox) { Haptic.tick(view); onToggle(n, it); if (remaining && it) { leaving.add(n); strike.launch { delay(320); leaving.remove(n) } } }.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (on) Lu.SquareCheck else Lu.Square, null, tint = if (on) c.accent else c.secondary, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(9.dp))
                    LinkArea { StrikeText(link(o.optString("t"), on), on, if (on) c.secondary else c.text, 15.sp) }
                }
            }
        }
        val who = ua.dvoie.chat.data.Care.who(d)
        if (who.isNotEmpty() && i.space != null && at > 0) {
            val did by remember(i.space, i.id) { ua.dvoie.chat.data.Repo.dao.lastDidFlow(i.space, ua.dvoie.chat.data.Care.like(i.id)) }.collectAsState(initial = null); val ch = chat ?: remember(i.space) { ua.dvoie.chat.data.Repo.chatSeen[i.space] }
            val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
            Row(Modifier.fillMaxWidth().padding(start = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lu.CircleCheck, null, tint = if (did != null) Color(0xFF2BB673) else c.secondary, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(7.dp))
                Text(did?.let { L("Зроблено: {0} о {1}", dayLower(dayLabel(it)), timeOf(it)) } ?: L("Підтверджує: {0}", ch?.let { careName(it, who) } ?: "…"), color = c.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (who == ua.dvoie.chat.data.Repo.uid && now - (did ?: 0L) > 2 * 3_600_000L) TextButton({ Haptic.confirm(view); ua.dvoie.chat.data.Repo.scope.launch { ua.dvoie.chat.data.Care.confirm(ctx, i.space, i.id, i.full()) } }) { Text(L("Зроблено")) }
            }
        }
        if (author != null) Text(author + " · " + dayLower(dayLabel(i.ts)), color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, top = 4.dp))
    }
    if (ask) GlassDialog(onDismissRequest = { ask = false },
        title = { Text(if (i.space == null) L("Видалити запис?") else if (Groups.isGroupId(i.space)) L("Видалити для всіх?") else L("Видалити для обох?")) },
        confirmButton = { TextButton({ ask = false; onDelete() }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ ask = false }) { Text(L("Скасувати")) } })
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, tint: Color = LocalChat.current.text, onClick: () -> Unit) =
    DropdownMenuItem({ Text(text, color = tint) }, onClick, leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp)) })

/** Кружечок «зроблено»: спершу пружно заповнюється, а вже тоді запис іде у «Виконані». */
@Composable
private fun DoneMark(done: Boolean, onToggle: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var on by remember(done) { mutableStateOf(done) }
    val s = remember { Animatable(1f) }
    Box(Modifier.size(34.dp).clip(CircleShape).semantics { contentDescription = L("Виконано") }.toggleable(on, enabled = on == done, role = Role.Checkbox) {
        on = it; if (it) Haptic.confirm(view) else Haptic.tick(view)
        scope.launch { s.snapTo(0.6f); s.animateTo(1f, spring(0.38f, 420f)) }
        ua.dvoie.chat.data.Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) { delay(330); onToggle() }   // не в корутині картки: вийшли з екрана за ці 0,3 с — позначка губилась (Astra, 30.12)
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).graphicsLayer { scaleX = s.value; scaleY = scaleX }.clip(CircleShape).background(if (on) c.accent else Color.Transparent).border(2.dp, c.accent, CircleShape), contentAlignment = Alignment.Center) {
            if (on) Icon(Lu.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** Редактор: текст або список, під ним «коли» і «з ким». [onSave] отримує простір, вид і дані. */
@Composable
internal fun NoteEditor(draft: NoteDraft, chats: List<Chat> = emptyList(), fixed: Boolean = false, onNewGroup: () -> Unit = {}, onDismiss: () -> Unit,
                        onSave: (String?, String, JSONObject) -> Unit) {
    val c = LocalChat.current
    val d = draft.data
    val isList = draft.kind == "list"
    val old = draft.original
    val pin = d?.optBoolean("pin") == true
    var title by remember { mutableStateOf(d?.optString("title") ?: "") }
    var text by remember { mutableStateOf(if (isList || d == null) "" else Shared.Item("", "", draft.kind, 0, d, true).full()) }
    val list = remember { mutableStateListOf<Pair<String, Boolean>>().apply { d?.rows?.objects()?.forEach { add(it.optString("t") to it.optBoolean("d")) } } }
    var newItem by remember { mutableStateOf("") }
    var at by remember { mutableLongStateOf(d?.optLong("at")?.takeIf { it > 0 } ?: if (draft.kind == "reminder") nextHour() else 0L) }
    var rep by remember { mutableStateOf(Repeat.of(d?.optString("rep"))) }
    var space by remember { mutableStateOf(draft.space) }; var who by remember { mutableStateOf(d?.optString("who").orEmpty()) }; var pickCare by remember { mutableStateOf(false) }
    val spaceChat = chats.firstOrNull { it.chatId == space }; val asks = !isList && at > 0 && spaceChat != null
    var pickTime by remember { mutableStateOf(false) }
    var pickWho by remember { mutableStateOf(false) }
    val style = TextStyle(color = c.text, fontSize = 16.sp, lineHeight = 22.sp, fontFamily = Onest)
    @Composable fun field(v: String, hint: String, m: Modifier = Modifier, lines: Int = 1, next: (() -> Unit)? = null, set: (String) -> Unit) =
        BasicTextField(v, set, m.clip(RoundedCornerShape(18.dp)).background(c.text.copy(alpha = 0.06f)).padding(horizontal = 14.dp, vertical = 12.dp), textStyle = style,
            singleLine = lines == 1, minLines = lines, cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = if (next != null) ImeAction.Next else ImeAction.Default),
            keyboardActions = if (next != null) KeyboardActions(onNext = { next() }) else KeyboardActions.Default,
            decorationBox = { inner -> Box { if (v.isEmpty()) Text(hint, color = c.secondary, fontSize = 16.sp); inner() } })
    fun addRow() { if (newItem.isNotBlank()) { list.add(newItem.trim() to false); newItem = "" } }
    GlassDialog(
        onDismissRequest = onDismiss, scroll = false,
        title = { Text(when { isList -> L("Список"); at > 0 -> L("Нагадування"); else -> L("Нотатка") }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isList) field(text, if (draft.kind == "reminder") L("Про що нагадати") else L("Текст"), Modifier.fillMaxWidth(), 4) { text = it }
                else {
                    field(title, L("Назва (напр. «На вихідні»)"), Modifier.fillMaxWidth()) { title = it }
                    list.forEachIndexed { n, (t, done) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (done) Lu.SquareCheck else Lu.Square, null, tint = c.accent, modifier = Modifier.size(22.dp).clickable { list[n] = t to !done })
                            BasicTextField(t, { v -> list[n] = v to list[n].second }, Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp), singleLine = true,
                                textStyle = style.copy(textDecoration = if (done) TextDecoration.LineThrough else null), cursorBrush = SolidColor(c.accent))
                            IconButton({ if (n < list.size) list.removeAt(n) }, Modifier.size(36.dp)) { Icon(Lu.X, L("Прибрати"), tint = c.secondary, modifier = Modifier.size(17.dp)) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        field(newItem, L("Додати пункт"), Modifier.weight(1f), next = ::addRow) { newItem = it }
                        IconButton(::addRow) { Icon(Lu.Plus, L("Додати"), tint = c.accent) }
                    }
                    // «Молоко вже є»: лише підказка — додати ще одне можна
                    val twin = Smart.already(list, newItem)
                    if (twin >= 0) SmartBand(if (list[twin].second) L("Уже куплено: {0}", list[twin].first) else L("Уже в списку: {0}", list[twin].first), if (list[twin].second) L("Повернути") else L("Не додавати")) {
                        if (list[twin].second) list[twin] = list[twin].first to false
                        newItem = ""
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    NoteChip(Lu.AlarmClock, if (at > 0) whenLabel(PhraseTime.next(at, rep), rep) else L("Нагадати"), at > 0, onX = if (at > 0) { { at = 0; rep = Repeat.NONE } } else null) { pickTime = true }
                    // чужий запис у свій простір не забираємо
                    if (!fixed && (old?.space == null || old.mine)) SpaceChip(space, chats) { pickWho = true }
                    // спільне й з годиною — можна просити підтвердження («Мамо, ліки»)
                    if (asks) NoteChip(Lu.CircleCheck, if (who.isEmpty()) L("Підтвердження") else L("Підтверджує: {0}", careName(spaceChat!!, who)), who.isNotEmpty(), onX = if (who.isNotEmpty()) { { who = "" } } else null, offLabel = L("Без підтвердження")) { pickCare = true }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = if (isList) newItem.isNotBlank() || title.isNotBlank() || list.any { it.first.isNotBlank() } else text.isNotBlank(), onClick = {
                addRow()
                if (isList) onSave(space, "list", listNote(title, list, at, rep, pin)) else textNote(text, at, rep, pin).let { (k, j) -> onSave(space, k, if (asks && who.isNotEmpty()) j.put("who", who).put("by", d?.optString("by")?.takeIf { it.isNotEmpty() && d.optString("who") == who } ?: ua.dvoie.chat.data.Repo.uid.orEmpty()).put("tz", d?.optString("tz")?.ifEmpty { null } ?: java.time.ZoneId.systemDefault().id) else j) }
            }) { Text(L("Зберегти")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
    )
    if (pickTime) WhenDialog(at, rep, { pickTime = false }) { a, r -> pickTime = false; at = a; rep = r }
    if (pickWho) SpacePicker(space, chats, { pickWho = false }, onNewGroup) { pickWho = false; if (it != space) who = ""; space = it }
    if (pickCare && spaceChat != null) CarePicker(spaceChat, { pickCare = false }) { who = it; pickCare = false }
}

private fun careName(ch: Chat, uid: String) = if (uid == ua.dvoie.chat.data.Repo.uid || uid == "me") L("я") else if (ch.isGroup) memberName(Groups.members(ch).firstOrNull { it.uid == uid }) else ch.peerName

/** Хто має зробити й підтвердити ([ua.dvoie.chat.data.Care]). */
@Composable
private fun CarePicker(ch: Chat, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = LocalChat.current; val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext; val me = ua.dvoie.chat.data.Repo.uid ?: "me"
    val people = remember(ch) { (if (ch.isGroup) Groups.members(ch).filter { it.uid != me && it.role != "left" }.map { it.uid to memberName(it) } else listOf(ch.peerUid to ch.peerName)) + (me to L("Я")) }
    GlassDialog(onDismissRequest = onDismiss, title = { Text(L("Хто має зробити?")) }, text = { Column {
        Text(L("Цій людині прийде нагадування й повториться ще тричі, доки вона не натисне «Зроблено».") + " " + (if (ch.isGroup) L("Якщо за пів години не натисне, дізнаєтесь ви.") else L("Якщо за пів години не натисне, дізнається друга людина.")), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 8.dp))
        people.forEach { (u, name) -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { ua.dvoie.chat.data.Metrics.count("care_set"); onPick(u)
            // у старої версії кнопки «Зроблено» немає: нагадування задзвонить, а підтвердження не прийде
            ua.dvoie.chat.data.Repo.scope.launch { if (ua.dvoie.chat.data.Repo.canConfirm(u) == false) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { android.widget.Toast.makeText(ctx, L("{0}: стара версія Dvoie — підтвердити зможе лише після оновлення", name), android.widget.Toast.LENGTH_LONG).show() } }
        }.heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(name, if (ch.isGroup || u == me) null else ch.peerPhoto, u, 32.dp); Spacer(Modifier.width(12.dp)); Text(name, color = c.text, fontSize = 16.sp) } } } },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } })
}

/** Рівна година, до якої лишилося більше години. */
internal fun nextHour(): Long = System.currentTimeMillis().let { it - it % 3_600_000L + 2 * 3_600_000L }

/** «через 2 год 15 хв» — щоб вибраний час було видно без підрахунків. */
internal fun inLabel(ms: Long): String {
    val m = (ms + 30_000) / 60_000
    return when {
        m < 60 -> L("через {0} хв", m)
        m < 24 * 60 -> if (m % 60 == 0L) L("через {0} год", m / 60) else L("через {0} год {1} хв", m / 60, m % 60)
        else -> L("через {0} дн", m / (24 * 60))
    }
}

/** Коли нагадати: швидкі варіанти, барабани «день · година · хвилина», повтор. Віддає 0 — без нагадування. */
@Composable
internal fun WhenDialog(at0: Long, rep0: Repeat, onDismiss: () -> Unit, onPick: (Long, Repeat) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val now = remember { System.currentTimeMillis() }
    var at by remember { mutableLongStateOf(PhraseTime.next(at0, rep0, now).takeIf { it > now } ?: nextHour()) }
    var rep by remember { mutableStateOf(rep0) }
    val quick = remember {
        fun on(days: Long, h: Int) = LocalDate.now().plusDays(days).atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        listOf(L("Через 1 годину") to now + 3_600_000L, L("Сьогодні о 20:00") to on(0, 20), L("Завтра о 9:00") to on(1, 9), L("Завтра о 20:00") to on(1, 20),
            L("Через тиждень") to on(7, 9)).filter { it.second > now }
    }
    @Composable fun pill(t: String, sel: Boolean, click: () -> Unit) = Text(t, color = if (sel) c.onBrand else c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(CircleShape).background(if (sel) c.brand else SolidColor(c.text.copy(alpha = 0.06f))).clickable { Haptic.tick(view); click() }
            .padding(horizontal = 13.dp, vertical = 9.dp))
    GlassDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(whenLabel(at))
                Text(if (at > now) inLabel(at - now) else L("цей час уже минув"), color = if (at > now) c.secondary else MaterialTheme.colorScheme.error, fontSize = 14.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    quick.forEach { (t, v) -> pill(t, at / 60_000 == v / 60_000) { at = v } }
                }
                DateTimeWheels(at) { at = it }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Repeat.entries.forEach { r -> pill(repeatLabel(r), rep == r) { rep = r } }
                }
            }
        },
        // повторюваному минулий час не завада: спрацює наступного разу
        confirmButton = { TextButton({ onPick(at, rep) }, enabled = at > now || rep != Repeat.NONE) { Text(L("Готово")) } },
        dismissButton = { TextButton({ if (at0 > 0) onPick(0, Repeat.NONE) else onDismiss() }) { Text(if (at0 > 0) L("Без нагадування") else L("Скасувати")) } }
    )
}
