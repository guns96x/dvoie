package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Space

private fun Space.Kind.label() = when (this) { Space.Kind.VIDEO -> L("Відео"); Space.Kind.PHOTO -> L("Фото"); Space.Kind.VOICE -> L("Голосові й кружечки"); Space.Kind.FILE -> L("Файли") }
private fun Space.Kind.color() = when (this) { Space.Kind.VIDEO -> Color(0xFF7C5CFF); Space.Kind.PHOTO -> Color(0xFF3A8DFF); Space.Kind.VOICE -> Color(0xFF2BB673); Space.Kind.FILE -> Color(0xFFF2A33D) }
private val AGES = listOf(30, 90, 365, 0)

/** «Місце на телефоні» ([Space]): скільки займає, що саме, у яких чатах — і одна кнопка, на якій написано, скільки звільниться. */
@Composable
fun SpaceScreen(nav: NavController) {
    val c = LocalChat.current; val ctx = LocalContext.current.applicationContext; val view = LocalView.current; val scope = rememberCoroutineScope()
    var look by remember { mutableStateOf<Space.Look?>(null) }; var turn by remember { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }; var ask by remember { mutableStateOf(false) }; var auto by remember { mutableStateOf<Int?>(null) }
    var chat by rememberSaveable { mutableStateOf<String?>(null) }; var age by rememberSaveable { mutableIntStateOf(90) }; var kinds by rememberSaveable { mutableStateOf(listOf(Space.Kind.VIDEO.name)) }
    LaunchedEffect(turn, Repo.dao) { look = Space.look(ctx) }
    val rows by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = LastRows.get(Repo.dao).orEmpty()); val names = remember(rows) { rows.associate { it.chat.chatId to it.chat } }
    val now = remember { System.currentTimeMillis() }; val l = look; val chosen = kinds.map { Space.Kind.valueOf(it) }.toSet()
    val mine = remember(l, chat) { l?.files.orEmpty().filter { chat == null || it.chatId == chat } }
    val pick = remember(l, chat, kinds, age) { Space.pick(l?.files.orEmpty(), chat, chosen, if (age == 0) Long.MAX_VALUE else now - age * 86_400_000L) }; val gain = pick.sumOf { it.size }
    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        ScreenHeader(L("Місце на телефоні"), onBack = { nav.back() })
        if (l == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }; return@Column }
        LazyColumn(Modifier.fillMaxSize().fadeNav(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp + androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val all = l.files.sumOf { it.size } + l.cache
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    Text(sizeText(all), color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(L("Файли з чатів і кеш · на телефоні вільно {0}", sizeText(l.left)), color = if (l.left < 1L shl 30) MaterialTheme.colorScheme.error else c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                    Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(14.dp).clip(CircleShape).background(c.text.copy(alpha = .08f)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (k in Space.Kind.entries) { val w = l.files.filter { it.kind == k }.sumOf { it.size }; if (all > 0 && w > all / 200) { val a by animateFloatAsState(w.toFloat() / all, spring(.9f, 300f), label = "w"); Box(Modifier.weight(a.coerceAtLeast(.001f)).fillMaxHeight().background(k.color())) } }
                        if (all > 0 && l.cache > all / 200) Box(Modifier.weight(l.cache.toFloat() / all).fillMaxHeight().background(c.secondary.copy(alpha = .5f)))
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp).padding(14.dp).animateContentSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(L("Що прибрати"), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        chat?.let { id -> NoteChip(Lu.User, names[id]?.peerName ?: "…", true, onX = { chat = null }, offLabel = L("Усі чати")) { chat = null } }
                    }
                    for (k in Space.Kind.entries) { val w = mine.filter { it.kind == k }.sumOf { it.size }; if (w > 0) { val on = k.name in kinds
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Rd.s).toggleable(on, role = Role.Checkbox) { Haptic.tick(view); kinds = if (it) kinds + k.name else kinds - k.name }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (on) Lu.SquareCheck else Lu.Square, null, tint = if (on) c.accent else c.secondary, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(11.dp))
                            Box(Modifier.size(9.dp).clip(CircleShape).background(k.color())); Spacer(Modifier.width(9.dp)); Text(k.label(), color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f)); Text(sizeText(w), color = c.secondary, fontSize = 15.sp) } } }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        for (a in AGES) { val on = age == a
                            Text(when (a) { 30 -> L("старше місяця"); 90 -> L("старше 3 місяців"); 365 -> L("старше року"); else -> L("усе") }, color = if (on) c.onBrand else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(CircleShape).then(if (on) Modifier.background(c.brand) else Modifier.background(c.text.copy(alpha = .07f))).selectable(on, role = Role.RadioButton) { Haptic.tick(view); age = a }.padding(horizontal = 14.dp, vertical = 10.dp)) }
                    }
                    Spacer(Modifier.height(12.dp))
                    BigAction(Lu.TrashTwo, if (busy) L("Прибираємо…") else if (gain > 0) L("Звільнити {0}", sizeText(gain)) else L("Тут нічого прибирати"), main = true, enabled = gain > 0 && !busy) { ask = true }
                }
            }
            item { Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                Text(L("Старі відео прибирати само"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (d in listOf(0, 90, 365)) { val on = Prefs.autoClean.intValue == d
                        Text(when (d) { 0 -> L("ніколи"); 90 -> L("за 3 місяці"); else -> L("за рік") }, color = if (on) c.onBrand else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(CircleShape).then(if (on) Modifier.background(c.brand) else Modifier.background(c.text.copy(alpha = .07f))).selectable(on, role = Role.RadioButton) { Haptic.tick(view); if (d == 0) Prefs.setAutoClean(0) else if (!on) auto = d }.padding(horizontal = 16.dp, vertical = 12.dp)) }
                }
                if (Prefs.autoClean.intValue > 0) Text(L("Відео зникатимуть лише з цього телефона; повідомлення й мініатюри лишаться."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 7.dp))
            } }
            val by = l.files.groupBy { it.chatId }.mapValues { (_, f) -> f.sumOf { it.size } }.entries.sortedByDescending { it.value }.filter { it.value > 100_000 }
            if (by.size > 1) item { Text(L("За чатами"), color = if (c.scenic) c.text else c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 4.dp)) }
            if (by.size > 1) items(by, key = { it.key }) { (id, w) -> val ch = names[id]; val on = chat == id
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(Rd.m).background(if (on) c.accent.copy(alpha = .16f) else c.text.copy(alpha = .05f)).clickable(role = Role.Button) { Haptic.tick(view); chat = if (on) null else id }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ch != null) Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 38.dp); Spacer(Modifier.width(12.dp))
                    Text(ch?.peerName ?: L("Чат"), color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Text(sizeText(w), color = c.secondary, fontSize = 15.sp) } }
            if (l.cache > 500_000) item { Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(L("Кеш картинок: {0}", sizeText(l.cache)), color = c.text, fontSize = 15.sp); Text(L("Стирати безпечно: що знадобиться, завантажиться знову"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp) }
                TextButton({ Haptic.tick(view); scope.launch { Space.clearCache(ctx); turn++ } }) { Text(L("Очистити")) } } }
        }
    }
    auto?.let { d -> val n = Space.pick(l?.files.orEmpty(), null, setOf(Space.Kind.VIDEO), now - d * 86_400_000L).sumOf { it.size }
        GlassDialog(onDismissRequest = { auto = null }, title = { Text(L("Прибирати старі відео само?")) },
            text = { Text((if (d == 90) L("Відео, старші за 3 місяці, стиратимуться з цього телефона назавжди.") else L("Відео, старші за рік, стиратимуться з цього телефона назавжди.")) + (if (n > 0) " " + L("Зараз це {0}.", sizeText(n)) else "")) },
            confirmButton = { TextButton({ Haptic.confirm(view); Prefs.setAutoClean(d); auto = null }) { Text(L("Увімкнути")) } }, dismissButton = { TextButton({ auto = null }) { Text(L("Скасувати")) } }) }
    if (ask) GlassDialog(onDismissRequest = { ask = false }, title = { Text(L("Звільнити {0}?", sizeText(gain))) },
        text = { Text(L("Файлів: {0}. Вони зітруться з цього телефона назавжди — повернути можна лише з резервної копії. Самі повідомлення, підписи й мініатюри лишаться, а в співрозмовників нічого не зміниться.", pick.size)) },
        confirmButton = { TextButton({ ask = false; busy = true; Haptic.confirm(view); Repo.scope.launch { val n = Space.free(pick); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { busy = false; turn++; android.widget.Toast.makeText(ctx, L("Звільнено {0}", sizeText(n)), android.widget.Toast.LENGTH_SHORT).show() } } }) { Text(L("Стерти"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ ask = false }) { Text(L("Скасувати")) } })
}

/** Замість кнопки «завантажити» на прибраному файлі: мініатюра лишилась, самого файла вже немає. */
@Composable
internal fun GoneMark() = Row(Modifier.clip(Rd.s).background(LocalChat.current.scrim).padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Lu.Archive, null, tint = Color.White, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(6.dp)); Text(L("Прибрано з телефона"), color = Color.White, fontSize = 12.sp, maxLines = 1) }
