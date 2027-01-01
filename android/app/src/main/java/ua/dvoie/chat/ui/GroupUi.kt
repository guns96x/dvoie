package ua.dvoie.chat.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.border
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onEach
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Repo
import kotlin.math.abs

/** Учасники групи для бульбашок (імена авторів, мітки); null — особистий чат. */
val LocalGroup = staticCompositionLocalOf<List<Groups.Member>?> { null }

private val memberPalette = listOf(
    Color(0xFFFF7A59), Color(0xFF4FC3F7), Color(0xFFB388FF), Color(0xFF66BB6A), Color(0xFFFFB74D),
    Color(0xFFF06292), Color(0xFF4DD0E1), Color(0xFFAED581), Color(0xFF9575CD), Color(0xFFFF8A65),
)

/** Сталий колір учасника (ім'я над бульбашкою). */
fun memberColor(uid: String?) = memberPalette[abs((uid ?: "").hashCode()) % memberPalette.size]

fun memberName(m: Groups.Member?) = m?.let { Names.of(it.uid) } ?: m?.name?.ifEmpty { m.username }?.ifEmpty { null } ?: L("Учасник")

/** Як я записав людей: у групах вони під тими самими іменами, що й у своїх чатах. */
internal object Names {
    private val map = androidx.compose.runtime.mutableStateMapOf<String, String>()
    fun of(uid: String): String? = map[uid]
    fun watch() { Repo.scope.launch { Repo.dbGen.collectLatest { Repo.dao.aliases().collect { l -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
        val now = l.associate { it.uid to it.name }; map.keys.filter { it !in now }.forEach { map.remove(it) }; now.forEach { (k, v) -> if (map[k] != v) map[k] = v } } } } } }
}

private fun Repo.Profile.shown() = Names.of(uid) ?: name

/** Для списку учасників групи — його бачать усі, тому ім'я з профілю, а не моє «Мама». */
fun Chat.toProfile() = Repo.Profile(peerUid, realName, peerUsername, peerPhoto, peerKey)

/** Рядок групи посередині чату: «Оксана додала Олега», «Ви створили групу». */
@Composable
fun SysLine(text: String) {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 24.dp), contentAlignment = Alignment.Center) {
        val photo = LocalOnPhoto.current
        Text(text, color = if (photo) c.text else c.secondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
            modifier = Modifier.clip(Rd.s).background(if (photo) c.bg.copy(alpha = .72f) else c.card.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** Ім'я автора над вхідною бульбашкою в групі (+ мітка «Мама»). */
@Composable
fun SenderName(uid: String?) {
    val g = LocalGroup.current ?: return
    val m = g.firstOrNull { it.uid == uid }
    Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(memberName(m), color = memberColor(uid), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        m?.label?.let { Text(" · $it", color = LocalChat.current.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Чи підходить людина під уже нове слово пошуку: знахідка попереднього слова під пальцем відкрила б (чи додала до групи) не того. */
internal fun fits(p: Repo.Profile, q: String): Boolean {
    val t = q.trim().removePrefix("@"); if (t.isEmpty()) return false
    val nick = Nick.clean(t)
    return p.shown().contains(t, true) || p.name.contains(t, true) || p.username.contains(t, true) || nick.isNotEmpty() && p.username.contains(nick, true)
}

/** «Шукаємо»: коротке очікування не блимає колесом, довге — пояснюється. */
@Composable
internal fun Searching(modifier: Modifier) {
    val c = LocalChat.current
    var step by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(Unit) { delay(500); step = 1; delay(3_500); step = 2 }
    Column(modifier.heightIn(min = 46.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (step > 0) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = c.accent)
        if (step > 1) Text(L("Ще шукаю…"), color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Вибрані люди: поворот екрана їх не губить. */
@Composable
private fun rememberPicked() = androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<SnapshotStateList<Repo.Profile>, String>(
    save = { l -> l.flatMap { listOf(it.uid, it.name, it.username, it.photo.orEmpty(), it.key) } },
    restore = { s -> mutableStateListOf<Repo.Profile>().apply { s.chunked(5).forEach { add(Repo.Profile(it[0], it[1], it[2], it[3].ifEmpty { null }, it[4])) } } },
)) { mutableStateListOf<Repo.Profile>() }

/** Вибір людей: з особистих чатів і пошук за нікнеймом. */
@Composable
private fun PeoplePicker(exclude: Set<String>, picked: SnapshotStateList<Repo.Profile>, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val rows by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = emptyList())
    val me = Repo.uid
    val contacts = remember(rows, exclude) { rows.map { it.chat }.filter { !it.isGroup && it.peerUid.isNotEmpty() && it.peerUid != me && it.peerUid !in exclude }.map { it.toProfile() } }
    var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Repo.Profile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }; var offline by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        offline = false; found = found.filter { fits(it, q) }
        if (q.trim().length < 3) { found = emptyList(); busy = false; return@LaunchedEffect }
        busy = true
        delay(350)
        // немає мережі — так і кажемо: «Нікого не знайдено» змушувало думати, що людини немає в Dvoie
        found = try { Repo.search(q).filter { it.uid != me && it.uid !in exclude } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { offline = true; emptyList() }
        busy = false
    }
    val full = L("У групі може бути до {0} учасників", Groups.MAX); val pctx = LocalContext.current
    val local = contacts.filter { q.isBlank() || fits(it, q) }; val pv = androidx.compose.ui.platform.LocalView.current
    val list = (local + found.filter { f -> local.none { it.uid == f.uid } })
    Column(modifier) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(44.dp).glass(Rd.l).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Onest),
                cursorBrush = SolidColor(c.accent), modifier = Modifier.weight(1f),
                decorationBox = { inner -> if (q.isEmpty()) Hint(L("Ім'я або нікнейм"), 16f, c.secondary); inner() })
        }
        if (picked.isNotEmpty()) Text(L("Вибрано: {0}", picked.size), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            if (busy) item { Searching(Modifier.fillMaxWidth().padding(12.dp)) }
            if (offline) item { Text(L("Немає зв'язку — спробуйте ще раз"), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(20.dp)) }
            if (list.isEmpty() && !busy && !offline) item {
                Text(if (q.trim().length >= 3) L("Нікого не знайдено") else L("Почніть вводити нікнейм — або виберіть зі своїх чатів"),
                    color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(20.dp))
            }
            items(list, key = { it.uid }) { p ->
                val on = picked.any { it.uid == p.uid }
                Row(Modifier.animateItem().fillMaxWidth().toggleable(on, role = androidx.compose.ui.semantics.Role.Checkbox) {
                    if (on) { Haptic.tick(pv); picked.removeAll { it.uid == p.uid } }
                    else if (picked.size + exclude.size < Groups.MAX) { Haptic.tick(pv); picked.add(p) }
                    else { Haptic.reject(pv); Toast.makeText(pctx, full, Toast.LENGTH_SHORT).show() }
                }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.shown(), p.photo, p.uid, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.shown(), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("@" + p.username, color = c.secondary, fontSize = 13.sp, maxLines = 1)
                    }
                    PickCircle(on)
                }
            }
        }
    }
}

/** Група, яку саме створюємо: переживає поворот. Раніше після нього екран лишався з назвою й людьми, ніби нічого не сталось, — і людина створювала другу таку саму. */
private object Making { val busy = mutableStateOf(false); val made = mutableStateOf<String?>(null); @Volatile var left = false }

@Composable
fun NewGroupScreen(nav: NavController) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val picked = rememberPicked()
    var step by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var title by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var busy by Making.busy
    androidx.compose.runtime.DisposableEffect(Unit) { Making.left = false; onDispose { if (ctx.findActivity()?.isChangingConfigurations != true) { Making.left = true; Making.made.value = null } } }
    val made = Making.made.value
    androidx.compose.runtime.LaunchedEffect(made) { if (made != null) { Making.made.value = null; nav.navigate("chat/$made") { popUpTo("chats") } } }
    androidx.activity.compose.BackHandler(step == 1) { step = 0 }
    Column(Modifier.fillMaxSize().auroraStatic(c).navigationBarsPadding().imePadding()) {
        ScreenHeader(if (step == 0) L("Нова група") else L("Назва групи"), onBack = { if (step == 1) step = 0 else nav.back() })
        if (step == 0) {
            PeoplePicker(emptySet(), picked, Modifier.weight(1f))
            Button({ step = 1 }, enabled = picked.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp)) {
                Text(L("Далі"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Column(Modifier.weight(1f).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(title.ifBlank { "?" }, null, title, 64.dp)
                    Spacer(Modifier.width(14.dp))
                    OutlinedTextField(title, { if (it.length <= 60) title = it }, singleLine = true, label = { Text(L("Назва")) },
                        placeholder = { Text(L("Наприклад, «Родина»")) }, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(18.dp))
                Text(L("Учасники: {0}", picked.size + 1), color = c.secondary, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Text(picked.joinToString { it.name }, color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(18.dp))
                Text(L("Повідомлення шифруються наскрізно для кожного учасника окремо. Нові учасники не бачать попереднього листування."),
                    color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Button({
                busy = true
                val app = ctx.applicationContext; val people = picked.toList(); val name = title
                // не в межах екрана: вийшли посеред створення — група була на сервері, а в людей без назви й запрошень
                Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                    try {
                        val id = Groups.create(name, people)
                        if (!Making.left) Making.made.value = id
                    } catch (e: Exception) {
                        Repo.logError("group-create-ui", e)
                        Toast.makeText(app, L("Не вдалося створити групу: {0}", ua.dvoie.chat.data.human(e, "group-create")), Toast.LENGTH_LONG).show()
                    } finally { busy = false }
                }
            }, enabled = title.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = c.onAccent) else Text(L("Створити групу"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun GroupInfoScreen(nav: NavController, chatId: String) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Групи вже немає (вийшли, видалили, старе посилання) — не лишаємо порожній екран без «назад», а повертаємось
    var loaded by remember { mutableStateOf(false) }
    val chat by remember(chatId) { Repo.dao.chatFlow(chatId).onEach { loaded = true } }.collectAsState(initial = null)
    val ch = chat ?: run { if (loaded) LaunchedEffect(Unit) { nav.back() }; return }
    val me = Repo.uid ?: ""
    val members = remember(ch.members) { Groups.members(ch).sortedWith(compareBy({ it.uid != me }, { when (it.role) { "owner" -> 0; "admin" -> 1; else -> 2 } }, { it.name })) }
    val mine = members.firstOrNull { it.uid == me }
    val admin = mine?.isAdmin == true && Groups.active(ch)
    val canAdd = Groups.active(ch) && (admin || Groups.addAll(chatId))
    var renameDlg by remember { mutableStateOf(false) }
    var labelDlg by remember { mutableStateOf(false) }
    var addSheet by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var leaveAsk by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    var memberMenu by remember { mutableStateOf<Groups.Member?>(null) }
    var reportFor by remember { mutableStateOf<Groups.Member?>(null) }
    var blockAsk by remember { mutableStateOf<Groups.Member?>(null) }
    var removeAsk by remember { mutableStateOf<Groups.Member?>(null) }
    var addAll by remember(chatId) { mutableStateOf(Groups.addAll(chatId)) }
    var ttlDlg by remember { mutableStateOf(false) }
    var photoMenu by remember { mutableStateOf(false) }
    var doing by remember { mutableIntStateOf(0) }   // скільки дій ще триває — видно смужкою вгорі
    var eraseAsk by remember { mutableStateOf(false) }
    val app = ctx.applicationContext
    // Дію доводимо до кінця, навіть якщо людина вийшла з екрана: «Вилучити» → «Назад» обривало посередині — людям сказано «вилучено», а на сервері ні
    fun act(undo: () -> Unit = {}, block: suspend () -> Unit) {
        doing++
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try { block() } catch (e: Exception) {
                undo(); Repo.logError("group-ui", e)
                Toast.makeText(app, ua.dvoie.chat.data.human(e, "group"), Toast.LENGTH_LONG).show()
            } finally { doing-- }
        }
    }
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) act { Groups.setPhoto(chatId, uri) } }

    val (all, media) = rememberMedia(chatId); var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }; val pick = remember { MsgPick() }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        ScreenHeader(L("Група"), onBack = { nav.back() }) {
            if (admin) IconButton({ renameDlg = true }) { Icon(Lu.SquarePen, L("Змінити назву"), tint = c.text) }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) { if (doing > 0) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = Color.Transparent) }
        LazyColumn(Modifier.fillMaxSize().fadeNav(), contentPadding = PaddingValues(bottom = (if (pick.on) 110.dp else 24.dp) + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Avatar(ch.peerName, ch.peerPhoto, ch.chatId, 96.dp,
                            if (admin) Modifier.clip(CircleShape).clickable { photoMenu = true } else Modifier)
                        if (admin) Box(Modifier.align(Alignment.BottomEnd).size(30.dp).clip(CircleShape).background(c.accent)
                            .clickable { photoMenu = true }, contentAlignment = Alignment.Center) {
                            Icon(Lu.Camera, L("Фото групи"), tint = c.onAccent, modifier = Modifier.size(16.dp))
                        }
                        GlassMenu(photoMenu, { photoMenu = false }, containerColor = c.card) {
                            DropdownMenuItem({ Text(L("Вибрати фото"), color = c.text) }, {
                                photoMenu = false
                                pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            if (ch.peerPhoto != null) DropdownMenuItem({ Text(L("Прибрати фото"), color = MaterialTheme.colorScheme.error) }, {
                                photoMenu = false; act { Groups.setPhoto(chatId, null) }
                            })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(ch.peerName, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp))
                    Text(when (ch.role) {
                        "left" -> L("Ви вийшли з групи")
                        "removed" -> L("Ви більше не учасник")
                        else -> L("Учасників: {0}", members.size)
                    }, color = c.secondary, fontSize = 14.sp)
                }
            }
            item {
                SettingsGroup(null) {
                    val muted = Prefs.isMuted(chatId)
                    var ask by remember { mutableStateOf(false) }
                    ToggleItem(Lu.BellOff, L("Вимкнути сповіщення"), if (Prefs.isOff(chatId)) L("Не показуються зовсім") else if (muted) L("Приходять без звуку") else L("Зовсім чи лише без звуку"), muted, c.accent) { on ->
                        if (on) ask = true else Prefs.setMute(chatId, 0)
                    }
                    if (ask) MuteDialog(chatId) { ask = false }
                    if (Groups.active(ch)) {
                        RowDivider()
                        SettingsItem(Lu.Tag, L("Моя мітка в групі"), mine?.label ?: L("Наприклад, «Мама» чи «Тато Ані»"), c.accent) { labelDlg = true }
                    }
                    val ttlNow = ChatSafety.ttlOf(chatId)
                    if (ttlNow > 0 || admin) {
                        RowDivider()
                        SettingsItem(Lu.Timer, L("Автовидалення"), if (ttlNow > 0) ChatSafety.label(ttlNow) else L("Вимкнено"), c.accent) { if (admin) ttlDlg = true }
                    }
                    if (admin) {
                        ToggleItem(Lu.UserPlus, L("Учасники можуть додавати"), L("Інакше — лише адміни"), addAll, c.accent) { on ->
                            addAll = on; act({ addAll = !on }) { Groups.setAddAll(chatId, on) }
                        }
                        ToggleItem(Lu.Lock, L("Писати можуть лише адміни"), L("Решта учасників лише читають"), ch.adminsOnly, c.accent) { on ->
                            act { Groups.setAdminsOnly(chatId, on) }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(L("Учасники"), color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (canAdd) TextButton({ addSheet = true }) {
                        Icon(Lu.UserPlus, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(L("Додати"))
                    }
                }
            }
            items(members, key = { it.uid }) { m ->
                val pr = Repo.presence.at(m.uid)
                // на сервері його в складі вже немає (вийшов, а звістка загубилась): повідомлення він не отримує, і це має бути видно
                val absent = m.uid != me && Groups.active(ch) && !Groups.present(chatId, m.uid)
                Box(Modifier.animateItem()) {
                    Row(Modifier.fillMaxWidth().clickable(enabled = m.uid != me) { memberMenu = m }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Avatar(memberName(m), m.photo, m.uid, 44.dp, online = pr?.online == true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (m.uid == me) L("Ви") else memberName(m), color = c.text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val sub = listOfNotNull(m.label, m.username.takeIf { it.isNotEmpty() }?.let { "@$it" }).joinToString(" · ")
                            if (absent) Text(L("Уже не в групі"), color = MaterialTheme.colorScheme.error, fontSize = 13.sp, maxLines = 1)
                            else if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (m.role == "owner" || m.role == "admin") Spacer(Modifier.width(8.dp))
                        when (m.role) {
                            "owner" -> Icon(Lu.Crown, L("Власник"), tint = Color(0xFFFFB300), modifier = Modifier.size(18.dp))
                            "admin" -> Text(L("адмін"), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    GlassMenu(memberMenu?.uid == m.uid, { memberMenu = null }, containerColor = c.card) {
                        DropdownMenuItem(text = { Text(L("Написати")) }, leadingIcon = { Icon(Lu.MessageCircle, null) }, onClick = {
                            memberMenu = null
                            scope.launch {   // тут навпаки: вийшли з екрана — нікуди не ведемо
                                try {
                                    val p = Repo.fetchProfile(m.uid)
                                    if (p == null) Toast.makeText(app, L("Немає зв'язку — спробуйте ще раз"), Toast.LENGTH_SHORT).show() else nav.navigate("chat/" + Repo.openChatWith(p))
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Toast.makeText(app, ua.dvoie.chat.data.human(e, "group"), Toast.LENGTH_LONG).show() }
                            }
                        })
                        val newKey = ua.dvoie.chat.signal.Sig.rev.intValue.let { ua.dvoie.chat.signal.Sig.pending(m.uid) }
                        if (newKey != null) DropdownMenuItem(text = { Text(L("Підтвердити новий ключ")) }, leadingIcon = { Icon(Lu.ShieldCheck, null) },
                            onClick = { memberMenu = null; act { ua.dvoie.chat.data.Trust.accept(m.uid, newKey) } })
                        if (admin && m.role != "owner") {
                            DropdownMenuItem(text = { Text(if (m.role == "admin") L("Зняти адміна") else L("Зробити адміном")) },
                                leadingIcon = { Icon(Lu.ShieldCheck, null) },
                                onClick = { memberMenu = null; act { Groups.setAdmin(chatId, m.uid, m.role != "admin") } })
                            if (m.role != "admin" || mine?.role == "owner")
                                DropdownMenuItem(text = { Text(L("Вилучити з групи"), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Lu.UserMinus, null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { memberMenu = null; removeAsk = m })
                        }
                        // Скарга й блокування прямо з групи — вимога Google Play для вмісту від користувачів
                        val blockedNow = ua.dvoie.chat.data.Blocks.isBlocked(m.uid)
                        DropdownMenuItem(text = { Text(if (blockedNow) L("Розблокувати") else L("Заблокувати")) },
                            leadingIcon = { Icon(Lu.EyeOff, null) },
                            onClick = { memberMenu = null; if (blockedNow) ua.dvoie.chat.data.Blocks.set(m.uid, false) else blockAsk = m })
                        DropdownMenuItem(text = { Text(L("Поскаржитися"), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Lu.TriangleAlert, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { memberMenu = null; reportFor = m })
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                SettingsGroup(null) {
                    if (Groups.active(ch)) SettingsItem(Lu.LogOut, L("Вийти з групи"), "", MaterialTheme.colorScheme.error) { leaveAsk = true }
                    if (Groups.active(ch) && mine?.role == "owner") {
                        SettingsItem(Lu.TrashTwo, L("Видалити групу для всіх"), "", MaterialTheme.colorScheme.error) { deleteAsk = true }
                    }
                    if (!Groups.active(ch)) SettingsItem(Lu.TrashTwo, L("Прибрати групу з телефона"), "", MaterialTheme.colorScheme.error) { eraseAsk = true }
                }
            }
            // фото, файли й посилання групи — як у профілі людини
            item { Spacer(Modifier.height(18.dp)); MediaTabs(media, tab) { tab = it } }
            peerMediaTab(tab, media, nav, ctx, { m -> memberName(members.firstOrNull { it.uid == m.sender }) }, pick)
        }
    }
    PickBar(pick, all, ch, nav, Modifier.align(Alignment.BottomCenter))
    }

    if (ttlDlg) GlassDialog(
        onDismissRequest = { ttlDlg = false },
        title = { Text(L("Автовидалення")) },
        text = {
            Column {
                Text(L("Повідомлення зникатимуть у всіх учасників через вибраний час після надсилання."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(8.dp))
                ChatSafety.ttlOptions.forEach { (ms, label) ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable {
                        ttlDlg = false; act { Groups.setTtl(chatId, ms) }
                    }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(ChatSafety.ttlOf(chatId) == ms, null)
                        Text(label, color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton({ ttlDlg = false }) { Text(L("Закрити")) } },
        containerColor = c.card,
    )
    if (renameDlg) TextAskDialog(L("Назва групи"), ch.peerName, 60, onDismiss = { renameDlg = false }) { t -> renameDlg = false; act { Groups.rename(chatId, t) } }
    if (labelDlg) TextAskDialog(L("Моя мітка в групі"), mine?.label ?: "", 30, hint = L("Інші бачитимуть її біля вашого імені"),
        onDismiss = { labelDlg = false }) { t -> labelDlg = false; act { Groups.setLabel(chatId, t) } }
    if (leaveAsk) ConfirmDialog(L("Вийти з групи?"), L("Листування залишиться на телефоні, але нові повідомлення не надходитимуть."), L("Вийти з групи"),
        onDismiss = { leaveAsk = false }) { leaveAsk = false; act { Groups.leave(chatId) } }
    if (eraseAsk) ConfirmDialog(L("Прибрати групу з телефона?"), L("Усе листування цієї групи й файли з нього буде видалено з цього телефона без можливості відновлення."), L("Прибрати"),
        onDismiss = { eraseAsk = false }) {
        eraseAsk = false
        nav.navigate("chats") { popUpTo("chats") { inclusive = true } }
        act { Repo.eraseHistory(chatId); Repo.dao.deleteChat(chatId) }
    }
    if (deleteAsk) ConfirmDialog(L("Видалити групу для всіх?"), L("Групу буде закрито для всіх учасників. Листування залишиться на їхніх телефонах."), L("Видалити"),
        onDismiss = { deleteAsk = false }) { deleteAsk = false; act { Groups.deleteForAll(chatId) } }
    removeAsk?.let { m ->
        ConfirmDialog(L("Вилучити: {0}?", memberName(m)), L("Людина більше не отримуватиме повідомлень групи."), L("Вилучити"),
            onDismiss = { removeAsk = null }) { removeAsk = null; act { Groups.remove(chatId, m.uid) } }
    }
    blockAsk?.let { m -> BlockAskDialog(m.uid, memberName(m)) { blockAsk = null } }
    reportFor?.let { m -> ReportDialog(chatId, m.uid, memberName(m)) { reportFor = null } }
    if (addSheet) AddMembersSheet(members.map { it.uid }.toSet(), onDismiss = { addSheet = false }) { list ->
        addSheet = false; act { Groups.add(chatId, list) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMembersSheet(exclude: Set<String>, onDismiss: () -> Unit, onAdd: (List<Repo.Profile>) -> Unit) {
    val c = LocalChat.current
    val picked = rememberPicked()
    GlassSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        SheetTitle(L("Додати учасників"), Modifier.padding(horizontal = 20.dp))
        PeoplePicker(exclude, picked, Modifier.fillMaxWidth().weight(1f, fill = false).height(440.dp))   // телефон боком: список поступається, кнопка лишається на екрані
        Button({ onAdd(picked.toList()) }, enabled = picked.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 52.dp)) {
            Text(if (picked.isEmpty()) L("Додати") else L("Додати ({0})", picked.size), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun TextAskDialog(title: String, initial: String, max: Int, hint: String? = null, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    val c = LocalChat.current
    var t by remember { mutableStateOf(initial) }
    GlassDialog(onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(title) },
        text = {
            Column {
                hint?.let { Text(it, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp); Spacer(Modifier.height(8.dp)) }
                OutlinedTextField(t, { if (it.length <= max) t = it }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onOk(t) }) { Text(L("Зберегти")) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } })
}

@Composable
private fun ConfirmDialog(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = LocalChat.current
    GlassDialog(onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(title) }, text = { Text(text, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp) },
        confirmButton = { TextButton(onOk) { Text(ok, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } })
}

/** Плашки над полем вводу в групі: додав незнайомий / ви не учасник / невідомий учасник. */
@Composable
fun GroupBanners(nav: NavController, ch: Chat) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val ghosts by Groups.ghosts.collectAsState()
    val g = ghosts[ch.chatId]
    if (!g.isNullOrEmpty()) BannerRow(L("У групі є невідомий учасник — йому повідомлення не надсилаються"), c.secondary)
    if (ch.addedBy != null && Groups.active(ch)) {
        val by = memberName(Groups.members(ch).firstOrNull { it.uid == ch.addedBy })
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp).padding(14.dp)) {
            Text(L("{0} додав(-ла) вас до групи. Ви не листувалися раніше.", by), color = c.text, fontSize = 14.sp, lineHeight = 19.sp)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                // помилка сервера не має валити застосунок (ревю 05.12); блокуємо незалежно від виходу
                val app = ctx.applicationContext
                fun act(block: suspend () -> Unit) = Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {   // вийшли з чату — дія однаково доведеться до кінця
                    try { block() } catch (e: Exception) {
                        Repo.logError("group-banner", e)
                        Toast.makeText(app, ua.dvoie.chat.data.human(e, "group"), Toast.LENGTH_LONG).show()
                    }
                }
                TextButton({ act { ch.addedBy?.let { ua.dvoie.chat.data.Blocks.set(it, true) }; Groups.leave(ch.chatId) } }) {
                    Text(L("Вийти й заблокувати"), color = MaterialTheme.colorScheme.error)
                }
                TextButton({ act { Groups.leave(ch.chatId) } }) { Text(L("Вийти з групи")) }
                Button({ act { Groups.accept(ch.chatId) } }) { Text(L("Залишитися")) }
            }
        }
    }
}

@Composable
private fun BannerRow(text: String, color: Color) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lu.Info, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** Замість поля вводу, коли ви вже не в групі. */
@Composable
fun GroupClosedBar(ch: Chat) {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).glass(Rd.l).padding(16.dp), contentAlignment = Alignment.Center) {
        Text(if (ch.role == "left") L("Ви вийшли з цієї групи") else L("Ви більше не учасник цієї групи"), color = c.secondary, fontSize = 14.sp)
    }
}

/** Замість поля вводу, коли в групі писати можуть лише адміни, а я не адмін. */
@Composable
fun GroupReadOnlyBar() {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).glass(Rd.l).padding(16.dp), contentAlignment = Alignment.Center) {
        Text(L("Писати можуть лише адміни"), color = c.secondary, fontSize = 14.sp)
    }
}

/** Хто прочитав моє повідомлення в групі. */
@Composable
fun GroupReadDialog(chatId: String, ts: Long, id: String, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val chat by remember(Repo.dao, chatId) { Repo.dao.chatFlow(chatId) }.collectAsState(initial = null)
    val reads by Groups.reads.collectAsState()
    val me = Repo.uid
    val members = Groups.members(chat).filter { it.uid != me }
    val r = reads[chatId].orEmpty()
    val late by androidx.compose.runtime.produceState(emptySet<String>(), id, reads) { value = ua.dvoie.chat.data.Late.notYet(chatId, id) }
    val (read, not) = members.partition { (r[it.uid] ?: 0L) >= ts && it.uid !in late }
    GlassDialog(onDismissRequest = onDismiss, containerColor = c.card, scroll = false,
        title = { Text(L("Прочитали {0} з {1}", read.size, members.size)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScrollCompat()) {
                read.forEach { MemberLine(it, true) }
                not.forEach { MemberLine(it, false) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(L("Закрити")) } })
}

@Composable
private fun MemberLine(m: Groups.Member, read: Boolean) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(memberName(m), m.photo, m.uid, 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(memberName(m), color = c.text, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        // галочка в того, хто не читав, суперечила заголовку «Прочитали 0 з 4»: порожнє коло — ще ні
        if (read) Icon(Lu.CheckCheck, L("Уже прочитано"), tint = c.accent, modifier = Modifier.size(18.dp))
        else Box(Modifier.padding(1.dp).size(16.dp).border(1.5.dp, c.secondary.copy(alpha = 0.6f), CircleShape).semantics { contentDescription = L("Ще не читали") })
    }
}

@Composable
private fun Modifier.verticalScrollCompat() = this.verticalScroll(androidx.compose.foundation.rememberScrollState())
