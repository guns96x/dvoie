package ua.dvoie.chat.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import ua.dvoie.chat.L

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.PaddingValues
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ua.dvoie.chat.MainActivity
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Repo

@Composable
fun TopBar(
    title: @Composable () -> Unit,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val c = LocalChat.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(Modifier.size(40.dp).glass(CircleShape, depth = 8.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
        } else Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f)) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(
                    fontSize = spUpTo(20f, 1.25f), lineHeight = spUpTo(26f, 1.25f), fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, color = c.text, fontFamily = LocalDisplayFont.current)
            ) { title() }
        }
        actions()
    }
}

/** Шапка з текстовим заголовком — однакова на всіх другорядних екранах. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopBar(title = { FitText(title, 20f, 15f, 1.25f, androidx.compose.material3.LocalTextStyle.current) }, onBack = onBack, actions = actions)
}

@Composable
fun Ticks(status: Int, tint: Color, size: Int = 16) = LiveTicks(status, tint, size)

/** Стани без галочок: помилка, ще надсилається. */
@Composable
internal fun StillTicks(status: Int, tint: Color, size: Int = 16) {
    when (status) {
        -1 -> Icon(Lu.CircleAlert, L("Помилка"), tint = Color(0xFFE53935), modifier = Modifier.size(size.dp))
        else -> Icon(Lu.Clock, L("Надсилається"), tint = tint, modifier = Modifier.size((size - 2).dp))
    }
}

/**
 * Код під примусом чи основний код перемкнули базу — усі екрани заново, від списку чатів. Лише коли вона справді змінилась відтоді, як їх побудовано:
 * раніше дивились, чи змінювалась вона колись за сеанс, і кожен поворот екрана викидав із чату разом із недописаною правкою, а дотик до сповіщення вів
 * на список замість чату (24.12.2026).
 */
@Composable
internal fun FollowBase(nav: NavController) {
    val gen by Repo.dbGen.collectAsState()
    var shown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Repo.base()) }
    androidx.compose.runtime.DisposableEffect(Unit) { AppLock.followers++; onDispose { AppLock.followers-- } }
    LaunchedEffect(gen) {
        if (!Repo.sameBase(shown)) {
            runCatching { nav.navigate("chats") { popUpTo(0) } }; shown = Repo.base()
            // попередній екран ще згасає — замок відкриваємо, коли від нього нічого не лишилось
            // (рахуємо кадри, а не час: поки телефон висить, час іде, а кадрів немає)
            var n = 0; while (n++ < 400 && nav.visibleEntries.value.let { it.size > 1 || it.lastOrNull()?.destination?.route != "chats" }) androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
        }
        AppLock.turning.value = false
    }
}

/**
 * Останній показаний список: після «Назад» він на місці з першого кадру. Раніше на мить з'являлось «Почнімо розмову», ніби всі чати зникли.
 * Лише для тієї самої бази: код під примусом відкриває іншу.
 */
internal object LastRows {
    @Volatile private var of: Any? = null; @Volatile private var rows: List<ChatRow>? = null
    fun get(dao: Any) = rows.takeIf { of === dao }
    fun keep(dao: Any, r: List<ChatRow>) { rows = null; of = dao; rows = r }
    fun clear() { of = null; rows = null }
}

@Composable
fun ChatListScreen(nav: NavController) {
    val dao = Repo.dao
    val loaded = remember(dao) { dao.chatRows() }.collectAsState(initial = LastRows.get(dao)).value   // null — ще читається
    androidx.compose.runtime.SideEffect { if (loaded != null) { LastRows.keep(dao, loaded); Frames.ready("") } }
    val goneNow = Prefs.gone.size; val all = remember(loaded, goneNow) { loaded.orEmpty().filter(Prefs::shown) }
    LaunchedEffect(loaded) { loaded?.forEach { if (it.lastTs != null && it.chat.chatId in Prefs.gone) Prefs.setGone(it.chat.chatId, false) } }   // написали — чат знову звичайний
    // закріплені — вгорі, решта за часом
    val pins = Prefs.chatPins.toList()
    val rows = remember(all, pins) { if (pins.isEmpty()) all else all.sortedByDescending { it.chat.chatId in pins } }
    var peek by remember { mutableStateOf<String?>(null) }
    var muteFor by remember { mutableStateOf<String?>(null) }
    var clearFor by remember { mutableStateOf<ChatRow?>(null) }; var removeFor by remember { mutableStateOf<ChatRow?>(null) }
    var link by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (link) MyLinkSheet { link = false }
    var restore by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (restore) RestoreSheet { restore = false }
    val c = LocalChat.current

    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Repo.startSync() } }
    LaunchedEffect(c.scene) { kotlinx.coroutines.delay(700); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Vista.warm(c) } }
    val sctx = LocalContext.current
    LaunchedEffect(rows.map { it.chat.chatId to it.chat.peerPhoto }) {
        if (rows.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Shortcuts.publish(sctx, rows.map { it.chat }) } }
    }

    val me = Firebase.auth.currentUser
    val ctx = LocalContext.current
    var askBattery by remember { mutableStateOf(false) }
    // Лише коли вже є з ким листуватись: новачка й так зустрічає запит на сповіщення, два вікна поспіль він закриває не читаючи
    LaunchedEffect(rows.isNotEmpty()) {
        if (rows.isEmpty()) return@LaunchedEffect
        val pm = ctx.getSystemService(PowerManager::class.java)
        val prefs = ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
        // нічого не змінилось — нагадуємо ще раз за три дні, і на цьому все
        val times = prefs.getInt("battery_times", if (prefs.getBoolean("battery_asked", false)) 1 else 0); val last = prefs.getLong("battery_at", 0L)
        if (!pm.isIgnoringBatteryOptimizations(ctx.packageName) && times < 2 && System.currentTimeMillis() - last > 3 * 86_400_000L) {
            delay(1500); askBattery = true
            prefs.edit().putBoolean("battery_asked", true).putInt("battery_times", times + 1).putLong("battery_at", System.currentTimeMillis()).apply()
        }
    }

    // до простого вигляду, а не після: там вікно не показувалось, хоч і рахувалось показаним, — і телефон мами міг тихо приспати Dvoie (25.12.2026)
    if (askBattery) {
        GlassDialog(
            onDismissRequest = { askBattery = false },
            containerColor = c.card,
            title = { Text(L("Миттєві сповіщення")) },
            text = { Text((if (ua.dvoie.chat.BuildConfig.PLAY) L("Відкриється сторінка Dvoie: виберіть «Акумулятор» → «Без обмежень».") + "\n\n" else "") + L("Щоб отримувати повідомлення одразу, навіть коли застосунок закрито, дозвольте Dvoie працювати без обмежень батареї.")) },
            confirmButton = {
                TextButton({
                    askBattery = false
                    runCatching { ctx.startActivity(batteryIntent(ctx)) }
                }) { Text(L("Дозволити")) }
            },
            dismissButton = { TextButton({ askBattery = false }) { Text(L("Пізніше")) } }
        )
    }

    var news by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }; NewsHost(nav, news) { news = false }
    if (Prefs.simple.value) { SimpleHome(nav, rows, loaded != null) { link = true }; return }

    val drawer = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val dscope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = drawer.isOpen) { dscope.launch { drawer.close() } }
    androidx.compose.material3.ModalNavigationDrawer(
        drawerState = drawer,
        scrimColor = LocalChat.current.let { it.veil.copy(alpha = it.veilPower) },
        drawerContent = { AppDrawer(onClose = { dscope.launch { drawer.close() } }) { route ->
            dscope.launch { drawer.snapTo(androidx.compose.material3.DrawerValue.Closed) }
            nav.navigate(route)
        } },
    ) {
    var tab by Home.tab
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(InboxFilter.ALL) }
    var query by androidx.compose.runtime.saveable.rememberSaveable(tab) { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = query != null && !drawer.isOpen) { query = null }
    val activeFilter = if (tab == 0 && query == null) filter else InboxFilter.ALL
    val term = query.orEmpty().trim().removePrefix("@")
    val visibleRows = remember(rows, loaded, activeFilter, term) {
        if (term.isNotEmpty()) loaded.orEmpty().filter {   // і прибраний зі списку чат: шукають саме того, кого не видно
            it.chat.peerName.contains(term, ignoreCase = true) || it.chat.peerUsername.contains(term, ignoreCase = true)
        } else when (activeFilter) {
            InboxFilter.ALL -> rows
            InboxFilter.UNREAD -> rows.filter { it.unread > 0 }
            InboxFilter.GROUPS -> rows.filter { it.chat.isGroup }
        }
    }
    val found = rememberFound(dao, if (tab == 0) term else "")
    val byChat = remember(rows) { rows.associateBy { it.chat.chatId } }
    val rows0 = remember { mutableStateOf<androidx.compose.foundation.lazy.LazyListState?>(null) }   // гортають чати чи відкрите меню — тема на тлі завмирає
    AuroraBackground(Modifier.fillMaxSize(), rest = { rows0.value?.isScrollInProgress == true || drawer.isOpen }) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val meP by Repo.me.collectAsState()
            // Шапка: моя аватарка (меню з функціями), пошук, новий чат; під ними — заголовок на сцені стилю
            // Нижча, ніж була (156 dp): краєвид лишився, а на великому шрифті на екрані чотири розмови, а не три
            val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 550
            Box(Modifier.fillMaxWidth().height(if (compact) 64.dp else if (bigFont(1.5f)) 116.dp else if (c.scenic) 132.dp else 114.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = L("Меню профілю") }
                        .clickable { dscope.launch { drawer.open() } }, contentAlignment = Alignment.Center) {
                        Avatar(meP?.name ?: me?.displayName ?: L("Я"), meP?.photo ?: me?.photoUrl?.toString(), me?.uid ?: "me", 41.dp)
                    }
                    if (compact) Text(if (tab == 0) L("Чати") else L("Дзвінки"), modifier = Modifier.padding(start = 10.dp),
                        color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (tab == 0) IconButton({ query = if (query == null) "" else null }) {
                        Icon(if (query == null) Lu.Search else Lu.X, if (query == null) L("Пошук") else L("Закрити"), tint = c.text)
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.addBrush)
                        .clickable { nav.navigate("search") }, contentAlignment = Alignment.Center) {
                        Icon(Lu.SquarePen, L("Новий чат"), tint = c.onAdd, modifier = Modifier.size(22.dp))
                    }
                }
                if (!compact) Text(if (tab == 0) L("Чати") else L("Дзвінки"),
                    fontFamily = LocalDisplayFont.current, fontWeight = FontWeight.Bold, fontSize = spUpTo(33f, 1.25f), lineHeight = spUpTo(40f, 1.25f), letterSpacing = (-1).sp, color = c.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 8.dp))
            }
            if (query != null) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                BasicTextField(query.orEmpty(), { query = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Onest),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(CircleShape)
                        .background(c.card).focusRequester(focus).padding(horizontal = 20.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        if (query.isNullOrEmpty()) Hint(L("Люди, групи, повідомлення"), 17f, c.secondary)
                        inner()
                    })
            } else if (tab == 0) InboxFilters(filter, rows.count { it.unread > 0 }) { filter = it }
            MiniPlayer { nav.navigate("chat/$it") }
            val calm = remember { !News.fresh.value }   // дві картки разом займали пів екрана: про копію нагадаємо, коли «Що нового» вже переглянуто
            val cards = @Composable {
                CrashCard(nav)
                if (tab == 0 && rows.isNotEmpty() && ua.dvoie.chat.data.Reports.ask.value == null) NewsCard { news = true }
                if (rows.isNotEmpty()) NotifOffCard()
                if (tab == 0) { ComeBackCard { restore = true }; if (calm) NoBackupCard { nav.navigate("settings/backup") } }
            }
            // є розмови — картки їдуть разом із ними (перший рядок списку), а не тримають пів екрана
            val withChats = tab == 0 && rows.isNotEmpty()
            if (query == null && !withChats) cards()
            // Обрані: швидкий доступ до розмов
            if (!c.scenic && query == null && filter == InboxFilter.ALL && tab == 0 && rows.size > 6) {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(rows.take(10), key = { "f" + it.chat.chatId }) { r ->
                        Column(
                            Modifier.animateItem().width(62.dp).springClick(Rd.s, 0.92f) { nav.navigate("chat/${r.chat.chatId}") },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val ring = if (r.unread > 0) c.brand else androidx.compose.ui.graphics.SolidColor(Aurora.glassLine(c))
                            Box(Modifier.size(62.dp).softShadow(CircleShape, 8.dp, Aurora.shadow(c)).clip(CircleShape).background(ring).padding(2.5.dp).clip(CircleShape)
                                .background(Aurora.base(c)).padding(2.dp)) {
                                Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid, 53.dp,
                                    online = Repo.presence.at(r.chat.peerUid)?.online == true)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(r.chat.peerName.substringBefore(' '), fontSize = 12.sp, color = c.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            // Список просто на фоні, без рамки; меню — окрема плаваюча капсула над списком
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().fadeBottom(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 62.dp)) {
                    if (tab == 1) CallsTab(nav)
                    else if (term.isNotEmpty() && visibleRows.isEmpty() && (term.length < 2 || found?.done == true && found.hits.none { it.chatId in byChat })) {
                        // угорі, а не по центру: центр закриває клавіатура
                        Column(Modifier.fillMaxWidth().padding(8.dp)) {
                            Text(L("Нічого не знайдено"), color = c.secondary, modifier = Modifier.padding(12.dp))
                            FindInDvoie(term) { Home.seed = term; nav.navigate("search") }
                        }
                    }
                    else if (activeFilter != InboxFilter.ALL && visibleRows.isEmpty()) {
                        Text(if (activeFilter == InboxFilter.UNREAD) L("Немає непрочитаних чатів") else L("Тут з’являться ваші групи"),
                            color = c.secondary, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                    }
                    else if (loaded == null) Unit   // ще читається — порожньо, а не «чатів немає»
                    else if (rows.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 110.dp),
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.size(88.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) {
                                Icon(Lu.MessageCircle, null, tint = c.onBrand, modifier = Modifier.size(40.dp))
                            }
                            Spacer(Modifier.height(20.dp))
                            Text(L("Почнімо розмову"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                L("Запросіть близьку людину посиланням або знайдіть її за нікнеймом. Листування бачитимуть лише його учасники."),
                                color = c.secondary, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(24.dp))
                            BigAction(Lu.QrCode, L("Запросити посиланням"), main = true) { link = true }
                            Spacer(Modifier.height(10.dp))
                            BigAction(Lu.Search, L("Знайти за нікнеймом"), main = false) { nav.navigate("search") }
                        }
                    } else androidx.compose.runtime.key(activeFilter, term.isEmpty()) {
                        val ls = androidx.compose.foundation.lazy.rememberLazyListState(); androidx.compose.runtime.DisposableEffect(ls) { rows0.value = ls; onDispose { if (rows0.value === ls) rows0.value = null } }
                        // «Чати» ще раз — догори списку
                        val up = remember(ls) { ScrollSpeed() }; val upDensity = androidx.compose.ui.platform.LocalDensity.current.density
                        LaunchedEffect(DockFx.again.intValue) { if (DockFx.fresh(0) && ls.canScrollBackward) ls.flyDown(up, upDensity, this, touch = 60f) }   // теж одним рухом: стрибок до 12-го рядка й розгін із нуля було видно
                        LazyColumn(
                            Modifier.fillMaxSize(), state = ls,
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp,
                                bottom = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                        ) {
                            if (query == null) item(key = "cards") { Column { cards() } }
                            items(visibleRows, key = { it.chat.chatId }) { r ->
                                val isTyping = Repo.typing.at(r.chat.chatId) != null   // гасить сам Repo за 6 с
                                Box(Modifier.animateItem(placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 380f))) {
                                    ChatRowItem(r, isTyping, Repo.presence.at(r.chat.peerUid)?.online == true, onLong = { peek = r.chat.chatId }) { Repo.chatSeen[r.chat.chatId] = r.chat; nav.navigate("chat/${r.chat.chatId}") }
                                }
                            }
                            if (term.isNotEmpty()) item(key = "find") { FindInDvoie(term) { Home.seed = term; nav.navigate("search") } }
                            foundMessages(found, byChat, term) { h ->
                                ChatJump.to(h.chatId, h.id); byChat[h.chatId]?.let { Repo.chatSeen[h.chatId] = it.chat }
                                nav.navigate("chat/${h.chatId}")
                            }
                        }
                    }
                }
                AppDock(nav, tab, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
                    unread = rows.filter { !Prefs.isMuted(it.chat.chatId) }.sumOf { it.unread })
            }
        }
    }
    }

    peek?.let { id -> all.firstOrNull { it.chat.chatId == id } }?.let { r ->
        ChatPeek(r, nav, onDismiss = { peek = null }, onMute = { peek = null; muteFor = r.chat.chatId }, onClear = { peek = null; clearFor = r }, onRemove = { peek = null; removeFor = r })
    }
    muteFor?.let { MuteDialog(it) { muteFor = null } }
    clearFor?.let { ClearDialog(it.chat.chatId, it.chat.peerName) { clearFor = null } }
    removeFor?.let { ClearDialog(it.chat.chatId, it.chat.peerName, remove = true) { removeFor = null } }
}

/**
 * Людина вже користувалась Dvoie, а листування на цьому телефоні немає (новий телефон, перевстановлення). Порожньо — і здається, що все пропало.
 * Кажемо, де воно може бути, і ведемо просто до відновлення ([RestoreSheet]): раніше до нього було чотири екрани.
 */
@Composable
private fun ComeBackCard(onRestore: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    val on = Repo.restoreOffer.value && !Repo.inDecoy
    androidx.compose.animation.AnimatedVisibility(on, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp)) {
            Text(L("З поверненням! Повернути листування?"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(L("На сервері його немає — лише у вашій резервній копії: Google Диск, Dropbox або файл."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.align(Alignment.End)) {
                TextButton({ Haptic.tick(view); Repo.offerRestore(false) }) { Text(L("Копії немає"), color = c.secondary) }
                TextButton({ Haptic.tick(view); onRestore() }) { Text(L("Відновити")) }
            }
        }
    }
}

/**
 * Листування за тижні лежить лише тут: телефон загубиться — і його не повернути. Раніше копію застосунок згадував тільки при виході з акаунта. Раз на два місяці й лише
 * тим, у кого справді є що берегти.
 */
@Composable
private fun NoBackupCard(onOpen: () -> Unit) {
    val ctx = LocalContext.current; val v = ua.dvoie.chat.data.Backup.prefsVersion.intValue
    val sp = remember { ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }; val B = ua.dvoie.chat.data.Backup
    fun quiet(key: String, days: Int) = System.currentTimeMillis() - sp.getLong(key, 0L) < days * 86_400_000L
    fun may() = !Repo.inDecoy && !Repo.restoreOffer.value && (B.dest(ctx) == ua.dvoie.chat.data.Backup.Dest.NONE || !B.hasPassword(ctx)) && !quiet("backup_card", 60)
    // Чи є що берегти, порахували минулого разу: рахувати зараз — це запит до бази, і картка виїжджала вже над показаним списком, просто з-під пальця (25.12.2026)
    var on by remember { mutableStateOf(sp.getBoolean("backup_due", false) && may()) }
    // Сховище під'єднано, а копії не йдуть: про це знав лише екран копій, і людина лишалась певна, що все гаразд
    fun broken() = if (Repo.inDecoy || Repo.restoreOffer.value || quiet("stuck_card", 3)) null else B.stuck(ctx)
    var why by remember { mutableStateOf(broken()) }
    LaunchedEffect(v, Repo.dao) {
        if (broken() == null) why = null
        if (Repo.inDecoy) { on = false; return@LaunchedEffect }
        val now = System.currentTimeMillis(); val much = (Repo.dao.firstTs() ?: now) < now - 7 * 86_400_000L && Repo.dao.countAll() >= 100
        sp.edit().putBoolean("backup_due", much).apply(); if (!much || !may()) on = false
    }
    fun later(key: String) { sp.edit().putLong(key, System.currentTimeMillis()).apply(); if (key == "stuck_card") why = null else on = false }
    val said = remember { arrayOf("") }.also { a -> why?.let { a[0] = it } }[0]   // картка ще згортається, а причини вже немає
    CopyCard(why != null, L("Резервна копія не робиться"), said.trimEnd('.') + ". " + (B.lastOk(ctx).takeIf { it > 0 }?.let { L("Остання вдала — {0}.", dayLower(dayLabel(it))) } ?: L("Жодної вдалої ще не було.")),
        L("Відкрити копії"), { later("stuck_card") }) { later("stuck_card"); onOpen() }
    CopyCard(on && why == null, L("Листування є лише на цьому телефоні"), L("Загубиться чи зламається — повернути зможе тільки копія. Увімкніть її раз, далі вона робиться сама."),
        L("Увімкнути копію"), { later("backup_card") }) { later("backup_card"); onOpen() }
}

@Composable
private fun CopyCard(on: Boolean, title: String, text: String, button: String, onLater: () -> Unit, onOpen: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    androidx.compose.animation.AnimatedVisibility(on, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp)) {
            Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 3.dp))
            Row(Modifier.align(Alignment.End)) {
                TextButton({ Haptic.tick(view); onLater() }) { Text(L("Пізніше"), color = c.secondary) }
                TextButton({ Haptic.tick(view); onOpen() }) { Text(button) }
            }
        }
    }
}

/** Сповіщення заборонено — людина не дізнається про жодне повідомлення й думатиме, що застосунок зламаний. Кажемо прямо; «Не нагадувати» — назавжди. */
@Composable
internal fun NotifOffCard() {
    val c = LocalChat.current; val ctx = LocalContext.current; val view = LocalView.current
    val sp = remember { ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
    fun blocked() = !sp.getBoolean("notif_card_off", false) && !androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    var off by remember { mutableStateOf(blocked()) }   // з першого кадру: інакше картка зсувала вже показаний список
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) off = blocked() }
        life.lifecycle.addObserver(o); onDispose { life.lifecycle.removeObserver(o) }
    }
    androidx.compose.animation.AnimatedVisibility(off, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp)) {
            Text(L("Сповіщення вимкнено"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(L("Нові повідомлення й дзвінки ви побачите, лише коли самі відкриєте Dvoie."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 3.dp))
            Row(Modifier.align(Alignment.End)) {
                TextButton({ Haptic.tick(view); off = false; sp.edit().putBoolean("notif_card_off", true).apply() }) { Text(L("Не нагадувати"), color = c.secondary) }
                TextButton({ Haptic.tick(view); runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } }) { Text(L("Увімкнути")) }
            }
        }
    }
}

/** Вкладка головного екрана (Чати / Дзвінки) — спільна для нижньої панелі на всіх екранах. */
object Home {
    val tab = androidx.compose.runtime.mutableIntStateOf(0)
    /** Що шукали у списку чатів — екран «Новий чат» підхоплює, щоб не вводити вдруге. */
    var seed = ""
}

/** Рядок під результатами пошуку: такого чату ще немає — пошукати людину серед усіх. */
@Composable
private fun FindInDvoie(term: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clip(Rd.m).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(c.card), contentAlignment = Alignment.Center) {
            Icon(Lu.UserPlus, null, tint = c.accent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(L("Знайти «{0}» у Dvoie", term), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(L("Нова людина — за нікнеймом або поштою"), color = c.secondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Нижня панель Чати · Дзвінки · Нотатки · Налаштування; підпис — лише в активної вкладки.
 */
@Composable
fun AppDock(nav: NavController, current: Int, modifier: Modifier = Modifier, unread: Int = 0) {
    fun go(i: Int) {
        DockFx.tap(i)
        if (i == current) return
        when (i) {
            0, 1 -> {
                Home.tab.intValue = i
                if (current >= 2 && !nav.popBackStack("chats", false)) nav.navigate("chats")
            }
            2 -> nav.navigate("notes") { popUpTo("chats"); launchSingleTop = true }
            3 -> nav.navigate("settings") { popUpTo("chats"); launchSingleTop = true }
        }
    }
    BottomDock(current, modifier, unread, ::go)
}

/** Вкладка «Дзвінки»: журнал усіх дзвінків, тап по рядку — у чат, по іконці — передзвонити. */
@Composable
private fun CallsTab(nav: NavController) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val read = remember(Repo.dao) { Repo.dao.calls() }.collectAsState(initial = null).value   // null — ще читається: «дзвінків ще не було» казати зарано
    val calls = read.orEmpty()
    val rows by remember(Repo.dao) { Repo.dao.chatRows() }.collectAsState(initial = LastRows.get(Repo.dao).orEmpty())
    val chats = remember(rows) { rows.associateBy { it.chat.chatId } }
    var pending by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val perms = rememberAsk(L("Для дзвінка потрібен доступ до мікрофона, а для відео — й до камери")) {
        val p = pending
        if (p != null && ua.dvoie.chat.call.CallManager.allowed(ctx, p.second)) chats[p.first]?.let { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, p.first, it.chat.peerUid, p.second) }
    }
    fun call(chatId: String, video: Boolean) {
        val peer = chats[chatId]?.chat?.peerUid ?: return
        val need = buildList { add(android.Manifest.permission.RECORD_AUDIO); if (video) add(android.Manifest.permission.CAMERA) }
            .filter { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        pending = chatId to video
        if (need.isEmpty()) ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, peer, video) else perms(need)
    }
    if (read == null) return
    if (calls.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Lu.Phone, null, tint = c.secondary, modifier = Modifier.size(44.dp))
            Spacer(Modifier.height(14.dp))
            Text(L("Дзвінків ще не було"), color = c.secondary, fontSize = 16.sp)
            Text(L("Відкрийте чат і натисніть слухавку"), color = c.secondary, fontSize = 13.5.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp,
        bottom = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        items(calls, key = { it.id }) { m ->
            val ch = chats[m.chatId]?.chat ?: return@items
            val p = (m.text ?: "").split("|")
            val video = p.getOrNull(0) == "v"
            val answered = p.getOrNull(2) == "1"
            val missed = !answered && !m.fromMe
            val secs = p.getOrNull(1)?.toLongOrNull() ?: 0L
            Row(
                Modifier.animateItem().fillMaxWidth().springClick(Rd.m) { nav.navigate("chat/${m.chatId}") }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(ch.peerName, ch.peerPhoto, ch.peerUid, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(ch.peerName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = if (missed) Color(0xFFFF5C74) else c.text, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (missed) Lu.PhoneMissed else if (m.fromMe) Lu.PhoneOutgoing else Lu.PhoneIncoming, null,
                            tint = if (missed) Color(0xFFFF5C74) else c.secondary, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            listTime(m.ts) + (if (answered && secs > 0) " · " + durText(secs * 1000) else "") + (if (video) L(" · відео") else ""),
                            color = c.secondary, fontSize = 13.sp
                        )
                    }
                }
                Box(Modifier.size(40.dp).glass(CircleShape, depth = 6.dp).clickable { call(m.chatId, video) }, contentAlignment = Alignment.Center) {
                    Icon(if (video) Lu.Video else Lu.Phone, L("Передзвонити"), tint = c.accent, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun ChatRowItem(r: ChatRow, typing: Boolean, online: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val c = LocalChat.current
    val lv = LocalView.current
    val draft = r.chat.draft?.takeIf { it.isNotBlank() && !typing }
    val preview = when {
        typing -> L("друкує…")
        (r.lastOpenAt ?: 0L) > System.currentTimeMillis() -> L("📦 Капсула часу")
        draft != null -> draft
        r.lastType == null -> if (r.chat.draft != null) L("Чернетка: {0}", r.chat.draft) else L("Немає повідомлень")
        else -> typeLabel(r.lastType, r.lastText, r.lastFromMe == true, r.lastFile) ?: r.lastText?.let { RichText.plain(it) } ?: ""
    }
    // група: «Оксана: текст»; хто друкує — на ім'я
    val group = r.chat.isGroup
    val gMembers = remember(r.chat.members) { if (group) ua.dvoie.chat.data.Groups.members(r.chat) else emptyList() }
    val author = if (group && r.lastFromMe != true && r.lastType != "sys" && r.lastSender != null && draft == null && !typing)
        memberName(gMembers.firstOrNull { it.uid == r.lastSender }) else null
    Row(
        // Рядок просто на фоні — без плашок і рамок; підсвічується лише під пальцем
        Modifier.fillMaxWidth()
            .springClick(Rd.m, onLongClick = { Haptic.long(lv); onLong() }, onClick = onClick)
            .padding(horizontal = if (c.horizon) 12.dp else 10.dp, vertical = if (c.horizon) 13.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (group) Box(Modifier.size(52.dp)) {
            Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.chatId, 52.dp)
            Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(c.card), contentAlignment = Alignment.Center) {
                Icon(Lu.Users, null, tint = c.accent, modifier = Modifier.size(12.dp))
            }
        } else Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid, 52.dp, online = online)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        r.chat.peerName, fontWeight = FontWeight.SemiBold, fontSize = if (c.horizon) 17.sp else 16.5.sp, color = c.text, letterSpacing = (-0.1).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (r.chat.chatId in Prefs.chatPins) Icon(Lu.Pin, L("Закріплений чат"), tint = c.secondary, modifier = Modifier.padding(start = 5.dp).size(13.dp))
                    if (Prefs.isMuted(r.chat.chatId)) Icon(Lu.BellOff, L("Без звуку"), tint = c.secondary, modifier = Modifier.padding(start = 5.dp).size(13.dp))
                }
                Spacer(Modifier.width(8.dp))
                if (r.lastFromMe == true && r.lastStatus != null) {
                    Ticks(r.lastStatus, Ink.on(if (r.lastStatus == 3) (if (c.look != null) c.accent else Color(0xFF14B8B0)) else c.secondary, listOf(c.bg, c.list)), 17)
                    Spacer(Modifier.width(4.dp))
                }
                r.lastTs?.let {
                    Text(listTime(it), color = if (r.unread > 0) c.accent else c.secondary, fontSize = 12.5.sp,
                        fontWeight = if (r.unread > 0) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PeekLine(
                    androidx.compose.ui.text.buildAnnotatedString {
                        if (draft != null) {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = c.danger)); append(L("Чернетка: ")); pop()
                        } else if (r.lastFromMe == true && !typing && r.lastType != "sys") append(L("Ви: "))
                        else if (author != null) { pushStyle(androidx.compose.ui.text.SpanStyle(color = c.text.copy(alpha = 0.85f))); append("$author: "); pop() }
                        append(preview.replace('\n', ' '))
                    },
                    if (typing) c.accent else if (r.unread > 0) c.text.copy(alpha = 0.92f) else c.secondary, 14.5.sp, Modifier.weight(1f)
                )
                if (r.unread > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.hopOnMore(r.unread).clip(CircleShape).background(if (Prefs.isMuted(r.chat.chatId)) androidx.compose.ui.graphics.SolidColor(c.secondary)
                            else androidx.compose.ui.graphics.SolidColor(c.accent)).padding(horizontal = 8.dp, vertical = 3.dp)
                            .widthIn(min = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        RollingCount(r.unread, if (Prefs.isMuted(r.chat.chatId)) c.list else c.onAccent, spUpTo(12f, 1.4f))   // кружечок, а не високий стовпчик
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(nav: NavController) {
    val c = LocalChat.current
    var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Home.seed.also { Home.seed = "" }) }   // поворот, інша тема чи шрифт набраного не гублять
    var results by remember { mutableStateOf<List<Repo.Profile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val ctx = LocalContext.current
    var myNick by remember { mutableStateOf<String?>(null) }   // для запрошення: щоб без мережі дотик не чекав
    var link by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(Unit) { myNick = runCatching { Repo.myProfile() }.getOrNull()?.username }
    LaunchedEffect(q) {
        error = null; results = results.filter { fits(it, q) }
        if (q.trim().length < 3) { results = emptyList(); busy = false; return@LaunchedEffect }
        busy = true   // ще до паузи: інакше між літерами блимало «Нікого не знайдено»
        delay(350)
        // скасування (людина друкує далі) — не помилка: інакше під полем лишався текст «…was cancelled»
        results = try { Repo.search(q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = L("Немає зв'язку — спробуйте ще раз"); emptyList() }
        busy = false
    }

    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        TopBar(
            onBack = { nav.back() },
            title = {
                BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Onest),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp).focusRequester(focus),
                    decorationBox = { inner ->   // капсула поля, як у виборі людей для групи: сам текст на тлі читався як заголовок
                        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).glass(CircleShape, strong = true, depth = 6.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                            Box(Modifier.weight(1f)) { if (q.isEmpty()) Hint(L("Нікнейм або пошта"), 16f, c.secondary); inner() }
                        }
                    }
                )
            }
        )
        if (q.isBlank()) Row(
            Modifier.fillMaxWidth().clickable { nav.navigate("newgroup") }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) {
                Icon(Lu.Users, null, tint = c.onBrand, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(L("Нова група"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, color = c.text)
                Text(L("Родина, друзі — до {0} людей", ua.dvoie.chat.data.Groups.MAX), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (q.isBlank()) Row(
            Modifier.fillMaxWidth().clickable { link = true }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(Lu.QrCode, null, tint = c.onBrand, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(L("Моє посилання й QR-код"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, color = c.text)
                Text(L("Хай напишуть вам — без пошуку нікнейма"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (link) MyLinkSheet { link = false }
        if (busy) Searching(Modifier.fillMaxWidth().padding(24.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        if (!busy && q.trim().length >= 3 && results.isEmpty() && error == null) {
            Text(L("Нікого не знайдено"), color = c.secondary, modifier = Modifier.padding(16.dp))
            // Людини ще немає в Dvoie — покликати звідси ж
            Row(Modifier.fillMaxWidth().clickable { inviteToDvoie(ctx, myNick) }
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) {
                    Icon(Lu.UserPlus, null, tint = c.onBrand, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(L("Запросити в Dvoie"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, color = c.text)
                    Text(L("Надіслати посилання будь-яким застосунком"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
        LazyColumn {
            items(results, key = { it.uid }) { p ->
                Row(
                    Modifier.animateItem().fillMaxWidth().clickable {
                        scope.launch {
                            try {
                                val id = Repo.openChatWith(p)
                                // подвійний тап не відкриває той самий чат двічі (інакше «Назад» веде в його ж копію)
                                nav.navigate("chat/$id") { popUpTo("chats"); launchSingleTop = true }
                            } catch (e: Exception) { error = ua.dvoie.chat.data.human(e, "open-chat") }
                        }
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(p.name, p.photo, p.uid, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(p.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("@${p.username}", color = c.accent, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(nav: NavController, section: String? = null) {
    val c = LocalChat.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<Repo.Profile?>(null) }
    var editing by remember { mutableStateOf(false) }
    var confirmOut by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }   // вихід триває
    var deleteAsk by remember { mutableStateOf(false) }
    var checkNotif by remember { mutableStateOf(false) }
    var contentDlg by remember { mutableStateOf(false) }
    var showLang by remember { mutableStateOf(false) }
    var link by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (link) MyLinkSheet { link = false }
    var simple by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (simple) SimpleSheet { simple = false }
    var news by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }; NewsHost(nav, news) { news = false }
    var bigDlg by remember { mutableStateOf(false) }
    if (bigDlg) GlassDialog(onDismissRequest = { bigDlg = false }, title = { Text(L("Автозавантаження на мобільному інтернеті")) }, text = {
        Column {
            Text(L("Більші файли чекатимуть на ваш дотик або Wi‑Fi."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 8.dp))
            listOf(5, 20, 50, 0).forEach { mb ->
                Row(Modifier.fillMaxWidth().clip(Rd.s).selectable(Prefs.bigLimit.intValue == mb, role = androidx.compose.ui.semantics.Role.RadioButton) {
                    Prefs.setBigLimit(mb); bigDlg = false; Repo.scheduleDownloads(); Repo.scope.launch { Repo.downloadPending() }
                }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(Prefs.bigLimit.intValue == mb, null, colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.secondary))
                    Text(if (mb > 0) L("До {0} МБ", mb) else L("Без обмежень"), color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }, confirmButton = { TextButton({ bigDlg = false }) { Text(L("Готово")) } })
    LaunchedEffect(editing) { if (!editing) { profile = runCatching { Repo.myProfile() }.getOrNull(); Repo.refreshMe() } }

    val ctx = LocalContext.current
    if (editing) {
        SetupScreen(first = false) { editing = false }
        return
    }
    val user = Firebase.auth.currentUser
    val view = LocalView.current
    val meP by Repo.me.collectAsState()
    val themeSub = if (Skins.current.value.colors != null) L("Стиль «{0}»", Skins.current.value.name) +
        (if (Looks.accent.intValue > 0) " · " + Looks.accents[Looks.accent.intValue.coerceIn(0, Looks.accents.size - 1)].name else "") +
        (if (Looks.wall.intValue > 0) " · " + Looks.walls[Looks.wall.intValue].name else "") else
        L("Аврора · ") + listOf(L("Авто"), L("Світла"), L("Темна"))[Prefs.theme.intValue.coerceIn(0, 2)] + " · " +
        Looks.accents[Looks.accent.intValue.coerceIn(0, Looks.accents.size - 1)].name +
        (if (Looks.wall.intValue > 0) " · " + Looks.walls[Looks.wall.intValue].name else "")
    val footer: @Composable () -> Unit = {
        Text(
            L("Dvoie {0} · повідомлення зберігаються лише на ваших телефонах", ua.dvoie.chat.BuildConfig.VERSION_NAME),
            color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 18.dp)
                .padding(bottom = if (section == null) 84.dp else 0.dp)
        )
    }
    val scroll = rememberScrollState()
    val range = with(androidx.compose.ui.platform.LocalDensity.current) { 170.dp.toPx() }
    val progress = { collapseOf(scroll.value, range) }
    // Шапка не зависає напівзгорнутою: вміст щонайменше на висоту згортання довший за екран, а відпущена посередині — м'яко доїжджає.
    var viewH by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(scroll.isScrollInProgress) {
        val v = scroll.value
        if (!scroll.isScrollInProgress && section == null && v in 1 until range.toInt())
            scroll.animateScrollTo(if (v > range / 2) range.toInt() else 0, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 300f))
    }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(Modifier.fillMaxSize().then(Modifier.onSizeChanged { viewH = it.height })
        .then(if (section == null) Modifier.fadeBottom(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 62.dp) else Modifier.fadeNav())
        .verticalScroll(scroll)
        .then(if (section == null && viewH > 0) Modifier.heightIn(min = with(density) { (viewH + range).toDp() }) else Modifier)) {
        if (section == null) {
            // ---- Головна: профіль і категорії (як у Telegram) ----
            ProfileHeader(meP?.name ?: profile?.name ?: "", if (profile != null) "@${profile!!.username}" else "", meP?.photos.orEmpty(), user?.uid ?: "",
                editable = true, progress = progress, showBack = Prefs.simple.value) { nav.back() }
            // головна функція — нагорі (docs/MESH.md)
            MeshSettingsGroup()
            SettingsGroup(null) {
                SettingsItem(Lu.User, L("Акаунт"), L("Профіль, шифрування, вихід"), Color(0xFF7C5CFF)) { nav.navigate("settings/account") }
                SettingsItem(Lu.BellRing, L("Сповіщення і звуки"), L("Мелодії, звуки в чаті, вібрація"), Color(0xFFF2B33D)) { nav.navigate("settings/notif") }
                SettingsItem(Lu.Palette, L("Теми й кольори"), themeSub + " · " + L("розмір тексту, фон"), Color(0xFF5B6CFF)) { nav.navigate("appearance") }
                SettingsItem(Lu.Smile, L("Простий вигляд"), if (Prefs.simple.value) L("Увімкнено: великі картки й кнопки") else L("Великі картки й кнопки — для мами чи дідуся"), Color(0xFF2BB673)) { Haptic.tick(view); simple = true }
                SettingsItem(Lu.LayoutGrid, L("Панель чату"), L("Кнопки під шапкою чату: які, де і як"), Color(0xFFE5508C)) { nav.navigate("settings/panel") }
                SettingsItem(Lu.Shield, L("Конфіденційність і безпека"), if (AppLock.enabled.value) L("Код-пароль увімкнено") else L("Код-пароль, відбиток, скріншоти"), Color(0xFF3A8DFF), divider = false) { nav.navigate("security") }
            }
            SettingsGroup(null) {
                ToggleItem(Lu.Gauge, L("Економія трафіку"), L("Менші фото й відео, легші голосові"),
                    Prefs.lowData.value, Color(0xFF12A97A)) { Prefs.setLowData(it); Haptic.tick(view) }
                RowDivider()
                SettingsItem(Lu.Download, L("Автозавантаження"), Prefs.bigLimit.intValue.let { if (it > 0) L("Мобільний інтернет — до {0} МБ, Wi‑Fi — усе", it) else L("Усе й завжди") }, Color(0xFF3A8DFF)) { bigDlg = true }
                SettingsItem(Lu.HardDrive, L("Місце на телефоні"), L("Що скільки займає і як звільнити"), Color(0xFF3AA6B9)) { nav.navigate("space") }
                SettingsItem(Lu.Moon, L("Тихий режим"), Quiet.label(), Color(0xFF6C5CE7)) { nav.navigate("settings/quiet") }
                SettingsItem(Lu.CloudUpload, L("Резервна копія"), ua.dvoie.chat.data.Backup.summary(), Color(0xFF3A8DFF), divider = false) { nav.navigate("settings/backup") }
            }
            SettingsGroup(null) {
                SettingsItem(Lu.AudioLines, L("Зараз грає"), L("Ділитися музикою та іграми"), Color(0xFFE5508C)) { nav.navigate("settings/activity") }
                SettingsItem(Lu.Lightbulb, L("Ідеї та помилки"), L("Пропозиції та повідомлення про помилки"), Color(0xFFF2B33D)) { nav.navigate("settings/feedback") }
                SettingsItem(Lu.QrCode, L("Запросити в Dvoie"), L("Ваше посилання й QR-код"), Color(0xFF3A8DFF)) { Haptic.tick(view); link = true }
                if (ua.dvoie.chat.BuildConfig.PLAY) SettingsItem(Lu.Star, L("Оцінити в Google Play"), L("Достатньо короткого опису"), Color(0xFFFF8A3D)) { Haptic.tick(view); rateInPlay(ctx) }
                SettingsItem(Lu.Info, L("Застосунок"), L("Мова · версія {0}", ua.dvoie.chat.BuildConfig.VERSION_NAME), Color(0xFF14B8A6), divider = false) { nav.navigate("settings/app") }
            }
            footer()
        } else {
            // ---- Сторінка категорії ----
            Spacer(Modifier.statusBarsPadding().height(62.dp))   // місце під закріплену шапку
            when (section) {
                "account" -> {
                    SettingsGroup(L("Профіль")) {
                        SettingsItem(Lu.UserCog, L("Редагувати профіль"), user?.email ?: "", Color(0xFF7C5CFF)) { editing = true }
                        val fp = remember { Crypto.publicKeyB64().take(16).chunked(4).joinToString(" ") }
                        SettingsItem(Lu.LockKeyhole, L("Наскрізне шифрування"), L("Відбиток ключа: {0}", fp), Color(0xFF2BB673), chevron = false, divider = false) {}
                    }
                    SettingsGroup(null) {
                        Text(L("Вийти з акаунта"), color = MaterialTheme.colorScheme.error, fontSize = 16.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable { confirmOut = true }.padding(vertical = 14.dp))
                        RowDivider()
                        Text(L("Видалити акаунт"), color = c.secondary, fontSize = 15.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable { deleteAsk = true }.padding(vertical = 13.dp))
                    }
                    if (deleteAsk) DeleteAccountDialog(onDismiss = { deleteAsk = false }) { deleteAsk = false; nav.navigate("signin") { popUpTo(0) } }
                }
                "notif" -> {
                    SettingsGroup(L("Звуки")) {
                        SoundPickRow(Sounds.MSG, null, L("Звук повідомлень"), Color(0xFFF2B33D))
                        RowDivider()
                        SoundPickRow(Sounds.CALL, null, L("Мелодія дзвінків"), Color(0xFF2BB673))
                    }
                    SettingsGroup(L("У чаті")) {
                        ToggleItem(Lu.MusicTwo, L("Звуки в чаті"), L("М'який звук при надсиланні й отриманні"), Prefs.sounds.value, Color(0xFFFF8A3D)) {
                            Prefs.setSounds(it); Haptic.tick(view); if (it) SoundFx.receive()
                        }
                        RowDivider()
                        ToggleItem(Lu.Vibrate, L("Вібровідгук"), L("Легкі тактильні відгуки на дії"), Prefs.haptics.value, Color(0xFFE5508C)) {
                            Prefs.setHaptics(it); Haptic.tick(view)
                        }
                        RowDivider()
                        var pickDouble by remember { mutableStateOf(false) }
                        SettingsItem(Lu.Heart, L("Реакція подвійним дотиком"), L("Двічі торкніться повідомлення — поставиться {0}", Prefs.doubleTap.value), Color(0xFFFF4D67), divider = false) { pickDouble = true }
                        if (pickDouble) DoubleTapSheet { pickDouble = false }
                    }
                    SettingsGroup(L("Близькі")) {
                        ToggleItem(Lu.Signal, L("Сповіщати, що я знову на зв'язку"), L("Після 10+ год без інтернету"),
                            ua.dvoie.chat.data.BackOnline.share.value, Color(0xFF2BB673)) { ua.dvoie.chat.data.BackOnline.setShare(ctx, it); Haptic.tick(view) }
                        RowDivider()
                        ToggleItem(Lu.BellRing, L("Коли близькі повертаються"), L("Сповіщати після їхньої перерви"),
                            ua.dvoie.chat.data.BackOnline.notify.value, Color(0xFF14B8A6)) { ua.dvoie.chat.data.BackOnline.setNotify(ctx, it); Haptic.tick(view) }
                        RowDivider()
                        var often by remember { mutableStateOf(false) }
                        SettingsItem(Lu.Headphones, L("Нагадувати про непрослухані"), unheardEvery(Unheard.every.intValue), Color(0xFF7C5CFF)) { often = true }
                        if (often) UnheardDialog { often = false }
                        ToggleItem(Lu.Images, L("Спогади"), L("Що було цього дня рік тому — о 10:00"),
                            Memories.on.value, Color(0xFFE0A84A)) { Memories.set(ctx, it); Haptic.tick(view) }
                    }
                    SettingsGroup(L("Приватність")) {
                        val lvl = Prefs.notifChoice()
                        SettingsItem(Lu.EyeOff, L("Вміст сповіщень"), notifLevelLabel(lvl), Color(0xFF7C5CFF), divider = false) { contentDlg = true }
                    }
                    if (contentDlg) NotifContentDialog { contentDlg = false }
                    SettingsGroup(null) {
                        SettingsItem(Lu.Wrench, L("Перевірити сповіщення"), L("Діагностика й усунення проблем зі сповіщеннями"), Color(0xFFF2B33D), divider = false) { checkNotif = true }
                    }
                }
                "activity" -> SettingsGroup(L("Музика й ігри")) { ua.dvoie.chat.music.MusicSettingsRows() }
                "quiet" -> QuietSettings()
                "panel" -> PanelSettings()
                "feedback" -> FeedbackSettings()
                "reports" -> ReportsSettings(nav)
                "licenses" -> LicensesSettings()
                "backup" -> BackupSettings()
                else -> {
                    SettingsGroup(null) {
                        // Назва пункту двома мовами — щоб знайти, навіть якщо інтерфейс незнайомою мовою
                        SettingsItem(Lu.Globe, "Мова · Language",
                            ua.dvoie.chat.I18n.choice.value.let { ch -> if (ch.isEmpty()) L("Як у системі") + " · " + (ua.dvoie.chat.I18n.names[ua.dvoie.chat.I18n.lang] ?: ua.dvoie.chat.I18n.lang) else ua.dvoie.chat.I18n.names[ch] ?: ch },
                            Color(0xFF3A8DFF)) { showLang = true }
                        RowDivider()
                        val rep by ua.dvoie.chat.data.Reports.items.collectAsState()
                        SettingsItem(Lu.Sparkles, L("Що нового"), L("Найпомітніше в цій версії"), Color(0xFF7C5CFF)) { Haptic.tick(view); news = true }
                        SettingsItem(Lu.Bug, L("Звіти про збої"), when {
                            !ua.dvoie.chat.data.Reports.enabled.value -> L("Не надсилаються")
                            rep.isEmpty() -> L("Збоїв не було")
                            else -> L("Надсилаються автоматично")
                        }, Color(0xFF8E8BA6)) { nav.navigate("settings/reports") }
                        ToggleItem(Lu.TrendingUp, L("Анонімна статистика"), L("Без вмісту листування"),
                            ua.dvoie.chat.data.Metrics.enabled.value, Color(0xFF14B8A6)) { ua.dvoie.chat.data.Metrics.setEnabled(it) }
                        RowDivider()
                        SettingsItem(Lu.Gavel, L("Угода й конфіденційність"), L("Правила користування й обробка даних"), Color(0xFF7C5CFF)) {
                            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$SITE/terms.html"))) }
                        }
                        SettingsItem(Lu.FileText, L("Ліцензії відкритого ПЗ"), L("Компоненти, з яких зроблено Dvoie"), Color(0xFF8E8BA6), divider = false) { nav.navigate("settings/licenses") }
                    }
                    footer()
                }
            }
            // на головній знизу — нижня панель (AppDock): відступ як у списку чатів, щоб останній пункт не ховався під нею
            Spacer(Modifier.navigationBarsPadding().height(if (section == null) 96.dp else 16.dp))
        }
    }
    if (section != null) PinnedBackBar(when (section) { "account" -> L("Акаунт"); "notif" -> L("Сповіщення і звуки"); "activity" -> L("Зараз грає"); "quiet" -> L("Тихий режим"); "panel" -> L("Панель чату"); "feedback" -> L("Ідеї та помилки"); "reports" -> L("Звіти про збої"); "licenses" -> L("Ліцензії"); "backup" -> L("Резервна копія"); else -> L("Застосунок") },
        { 1f }, { nav.back() }, Modifier.align(Alignment.TopCenter))
    if (section == null) {
        PinnedBackBar(meP?.name ?: profile?.name ?: L("Налаштування"), progress, null, Modifier.align(Alignment.TopCenter))
        if (!Prefs.simple.value) AppDock(nav, 3, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }
    }
    if (checkNotif) NotifCheckDialog { checkNotif = false }
    if (showLang) LanguageDialog { showLang = false }
    if (leaving) GlassDialog(
        onDismissRequest = {},
        title = { Text(L("Виходимо…")) },
        text = { Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = c.accent, strokeWidth = 2.5.dp); Spacer(Modifier.width(14.dp))
            Text(L("Прибираємо листування з цього телефона. Кілька секунд."))
        } },
        confirmButton = {},
    )
    if (confirmOut) {
        GlassDialog(
            onDismissRequest = { confirmOut = false },
            title = { Text(L("Вийти з акаунта?")) },
            text = {
                // єдине, що поверне листування, — копія: кажемо, чи вона є, до того, як усе зникне
                val last = remember { ua.dvoie.chat.data.Backup.lastOk(ctx) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(L("Усі повідомлення й медіа на цьому телефоні буде видалено без можливості відновлення."))
                    if (last > 0) Text(L("Остання резервна копія: {0}. Новіше за неї не повернеться.", dayLower(dayLabel(last)) + ", " + timeOf(last) + (ua.dvoie.chat.data.Backup.lastPlace(ctx)?.let { ", " + L("«{0}»", it.title) } ?: "")))
                    else Text(L("Резервної копії немає."), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    Text(L("Спершу зробити копію"), color = c.accent, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(Rd.s).clickable { confirmOut = false; nav.navigate("settings/backup") }.padding(vertical = 6.dp))
                }
            },
            confirmButton = {
                TextButton({
                    confirmOut = false; leaving = true
                    // не в межах екрана: повернули телефон чи натиснули «Назад» — вихід однаково доведеться до кінця (далі поведе MainActivity за Repo.outs)
                    Repo.scope.launch { try { Repo.signOut() } finally { leaving = false } }
                }) { Text(L("Вийти"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ confirmOut = false }) { Text(L("Скасувати")) } }
        )
    }
}

@Composable
private fun NotifCheckDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    var tick by remember { mutableStateOf(0) }
    val h = remember(tick) { ua.dvoie.chat.push.Notifier.health(ctx) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val brand = android.os.Build.MANUFACTURER.lowercase()
    val aggressive = listOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "vivo", "realme", "oneplus", "samsung", "meizu").any { it in brand }
    GlassDialog(
        onDismissRequest = onClose, scroll = false,
        containerColor = c.card,
        title = { Text(L("Перевірка сповіщень")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CheckRow(h.permission, L("Сповіщення дозволені"), L("Відкрити")) {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }
                CheckRow(h.channel, L("Канал «Повідомлення» не вимкнено"), L("Відкрити")) {
                    ctx.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, h.blocked))
                }
                CheckRow(h.calls, L("Дзвінки зі звуком і вгорі екрана"), L("Відкрити")) {
                    ctx.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, h.callsId))
                }
                // Android 14+ дає цей дозвіл не всім: без нього дзвінок на заблокованому телефоні — лише рядок у шторці
                if (android.os.Build.VERSION.SDK_INT >= 34) CheckRow(h.full, L("Дзвінок на весь екран, коли телефон заблоковано"), L("Дозволити")) {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName)))
                }
                if (android.os.Build.VERSION.SDK_INT >= 31) CheckRow(h.exact, L("Нагадування хвилина в хвилину"), L("Дозволити")) {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName)))
                }
                // Тиша в самому Dvoie — часта причина «сповіщення не працюють»
                val quiet = remember(tick) { Quiet.active() }
                CheckRow(!quiet, if (quiet) L("Увімкнено тихий режим: сповіщення без звуку") else L("Тихий режим вимкнено"), L("Вимкнути")) {
                    if (Quiet.active()) Quiet.toggle(ctx); tick++
                }
                CheckRow(h.battery, L("Без обмежень батареї"), L("Дозволити")) {
                    runCatching { ctx.startActivity(batteryIntent(ctx)) }
                }
                if (aggressive) {
                    Text(
                        L("На телефонах {0} також увімкніть для Dvoie «Автозапуск» і режим батареї «Без обмежень». Інакше система блокує сповіщення, коли застосунок закрито.", android.os.Build.MANUFACTURER),
                        color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp
                    )
                    TextButton({
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                    }) { Text(L("Відкрити налаштування застосунку")) }
                }
            }
        },
        confirmButton = { TextButton({ ua.dvoie.chat.push.Notifier.test(ctx) }) { Text(L("Тестове сповіщення")) } },
        dismissButton = { TextButton(onClose) { Text(L("Готово")) } }
    )
}

@Composable
private fun CheckRow(ok: Boolean, text: String, action: String, onFix: () -> Unit) {
    val c = LocalChat.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Lu.CircleCheck else Lu.CircleAlert, null, tint = if (ok) c.online else Color(0xFFFF5C74), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = c.text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
        if (!ok) TextButton({ runCatching(onFix) }) { Text(action) }
    }
}

@Composable
internal fun SettingsGroup(title: String?, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalChat.current
    if (title != null) Text(title.uppercase(), color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 30.dp, top = 12.dp, bottom = 5.dp))
    else Spacer(Modifier.height(8.dp))
    Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 12.dp), content = content)
}

@Composable
internal fun IconTile(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    // Сучасна плитка: заповнений гліф на «сквірклі» з глибоким діагональним градієнтом,
    // м'яким відблиском згори і легкою кольоровою тінню (як в iOS / One UI)
    val shape = RoundedCornerShape(9.dp)
    val c = LocalChat.current
    if (c.horizon) {
        val ink = androidx.compose.ui.graphics.lerp(tint, Color.White, .43f)
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = .13f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(19.dp))
        }
        return
    }
    val look = c.look
    if (look != null) {
        // У стилях плитки — у тонах стилю (кольір вихідних бульбашок з ледь помітним відтінком пункту), а не яскраві
        // «як в iOS», що випадали з «Бурбону» чи «Нічної варти» (аудит 07.12); у «Простій» — рівні, без відблисків
        val t = androidx.compose.ui.graphics.lerp(c.bubbleOut, tint, 0.18f)
        Box(Modifier.size(30.dp).clip(shape)
            .then(if (look.flat) Modifier.background(t) else Modifier.background(Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(t, Color.White, 0.18f), t))))
            , contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.textOut, modifier = Modifier.size(17.dp))
        }
        return
    }
    Box(Modifier.size(30.dp).softShadow(shape, 6.dp, tint.copy(alpha = 0.35f)).clip(shape)
        .background(Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(tint, Color.White, 0.28f), tint, androidx.compose.ui.graphics.lerp(tint, Color.Black, 0.22f))))
        .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.45f to Color.Transparent))
        .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent)), shape),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(17.dp))
    }
}

@Composable
internal fun RowDivider() {
    Box(Modifier.padding(start = 56.dp).fillMaxWidth().height(0.6.dp).background(LocalChat.current.divider))
}

/** Пояснення в налаштуваннях: звичайно до двох рядків; на вузькому екрані й з великим шрифтом — скільки треба, щоб дочитати. */
@Composable
private fun subLines() = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 6 else if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 350) 4 else 2

@Composable
internal fun ToggleItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, value: Boolean, tint: Color, beta: Boolean = false, onChange: (Boolean) -> Unit) {
    val c = LocalChat.current
    // щільно: перемикач без обов'язкової «зони дотику» 48 dp (дотик і так ловить увесь рядок), підпис — до двох рядків
    // назва й стан — одним рядком і для TalkBack: «Без звуку, перемикач, увімкнено»
    val big = bigFont() && sub.isNotEmpty()
    val about = @Composable { if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = subLines(), overflow = TextOverflow.Ellipsis) }
    Column(Modifier.fillMaxWidth().toggleable(value, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f, fill = false), fontSize = 15.5.sp, lineHeight = 20.sp, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (beta) BetaBadge()
                }
                if (!big) about()
            }
            Spacer(Modifier.width(8.dp))
            OnOff(value)
        }
        // великий шрифт: вузький стовпчик пояснення поруч із перемикачем розтягував одну картку на пів екрана
        if (big) Box(Modifier.padding(top = 6.dp, end = 4.dp)) { about() }
    }
}

@Composable
fun notifLevelLabel(l: Int) = when (l) { 0 -> L("Ім'я й текст"); 1 -> L("Лише хто написав"); else -> L("Без деталей: лише «Нове повідомлення»") }

/** Своє ім'я для людини — видно лише мені. */
@Composable
private fun RenameDialog(now: String, own: Boolean, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var v by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(now) }
    GlassDialog(onDismissRequest = onDismiss, title = { Text(L("Як записати?")) },
        text = { Column { androidx.compose.material3.OutlinedTextField(v, { v = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words))
            Text(L("Це ім'я бачите лише ви: у списку, сповіщеннях і дзвінках."), color = LocalChat.current.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 8.dp)) } },
        confirmButton = { TextButton({ onSave(v) }, enabled = v.isNotBlank()) { Text(L("Зберегти")) } },
        dismissButton = { TextButton({ if (own) onSave(null) else onDismiss() }) { Text(if (own) L("Як у профілі") else L("Скасувати")) } })
}

/** Дії вгорі профілю: значок і назва в чверть ширини; великим шрифтом — двома рядами, щоб підписи росли разом із рештою тексту. */
@Composable
private fun PeerActions(list: List<Triple<androidx.compose.ui.graphics.vector.ImageVector, String, () -> Unit>>) {
    val c = LocalChat.current; val big = bigFont(1.5f)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.chunked(if (big) 2 else 4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (icon, text, act) ->
                    Column(Modifier.weight(1f).glass(Rd.m, strong = true, depth = 8.dp).clickable(onClick = act).padding(vertical = 11.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, null, tint = c.accent, modifier = Modifier.size(if (big) 26.dp else 22.dp)); Spacer(Modifier.height(5.dp))
                        FitText(text, 13f, 10f, if (big) 1.6f else 1.25f, androidx.compose.material3.LocalTextStyle.current.copy(color = c.text, textAlign = TextAlign.Center))
                    }
                }
                if (big && row.size < 2) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** «Вміст сповіщень»: що видно на екрані блокування й у шторці. */
@Composable
private fun NotifContentDialog(onDismiss: () -> Unit) {
    val c = LocalChat.current
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(L("Вміст сповіщень")) },
        text = {
            Column {
                Text(L("Що показувати в сповіщенні про нове повідомлення. Корисно, якщо екран телефона можуть бачити інші."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(8.dp))
                listOf(0, 1, 2).forEach { l ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { Prefs.setNotifContent(l); onDismiss() }
                        .padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(Prefs.notifChoice() == l, null)
                        Text(notifLevelLabel(l), color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
                if (AppLock.enabled.value) Text(L("Код-пароль увімкнено, тому відповідь зі сповіщення вимкнено: так ніхто інший не зможе написати від вашого імені."),
                    color = c.secondary, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(L("Закрити")) } },
    )
}

@Composable
internal fun SettingsItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, tint: Color,
    chevron: Boolean = true, divider: Boolean = true, onClick: () -> Unit,
) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, lineHeight = 19.sp, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = subLines(), overflow = TextOverflow.Ellipsis)
        }
        if (chevron) More()
    }
    if (divider) RowDivider()
}

@Composable
fun PeerScreen(nav: NavController, chatId: String) {
    val c = LocalChat.current
    val chat by remember(Repo.dao, chatId) { Repo.dao.chatFlow(chatId) }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val ch = chat ?: return
    val pr = Repo.presence.at(ch.peerUid)
    // Код безпеки: з ключів Signal (номер безпеки Signal, 60 цифр), а поки сесії Signal ще немає — зі старих ключів.
    val rev = ua.dvoie.chat.signal.Sig.rev.intValue
    val sigPeer = remember(ch.peerKey, ch.keyChanged, rev) { ua.dvoie.chat.signal.Sig.peerIdentity(ch.peerUid) }
    val myUid = Firebase.auth.currentUser?.uid ?: ""
    // новий ключ, який чекає рішення: на екрані — саме його код, і підтвердити можна лише його
    val newKey = remember(ch.peerUid, rev) { ua.dvoie.chat.signal.Sig.pending(ch.peerUid) }
    val covered = remember(ch.peerUid, rev) { ua.dvoie.chat.signal.Sig.boxSigned(ch.peerUid) }
    val code = remember(ch.peerKey, sigPeer, newKey, rev) {
        if (sigPeer != null) ua.dvoie.chat.signal.Sig.safetyNumber(myUid, ch.peerUid)?.chunked(5).orEmpty()
        else runCatching { Crypto.safetyCode(Crypto.publicKey(), Crypto.b64d(ch.peerKey)) }.getOrDefault(emptyList())
    }
    var showCode by remember { mutableStateOf(ch.keyChanged) }   // шістдесят цифр — лише коли є що вирішувати; решті досить рядка «Код безпеки»
    var tab by remember { mutableStateOf(0) }
    val pick = remember { MsgPick() }
    val ctx = LocalContext.current
    val (all, media) = rememberMedia(chatId)
    val peerP by androidx.compose.runtime.produceState<Repo.Profile?>(null, ch.peerUid) { value = runCatching { Repo.fetchProfile(ch.peerUid) }.getOrNull() }
    val ls = androidx.compose.foundation.lazy.rememberLazyListState()
    val range = with(androidx.compose.ui.platform.LocalDensity.current) { 170.dp.toPx() }
    val progress = { if (ls.firstVisibleItemIndex > 0) 1f else collapseOf(ls.firstVisibleItemScrollOffset, range) }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().auroraStatic(c).fadeNav(), state = ls) {
        item {
            ProfileHeader(ch.peerName, lastSeenText(pr?.online == true, pr?.lastSeen ?: 0), peerP?.photos ?: listOfNotNull(ch.peerPhoto), ch.peerUid,
                editable = false, progress = progress, showBack = false) { nav.back() }
        }
        item {
            Column(Modifier.padding(horizontal = 14.dp)) {
                // профіль відкривають, щоб зв'язатися: дії — одразу під ім'ям
                val mute = Prefs.isMuted(chatId); val hv = LocalView.current; var hushing by remember { mutableStateOf(false) }
                fun chat(call: Boolean?) { Haptic.tick(hv); if (call != null) CallSoon.wanted = chatId to call; nav.navigate("chat/$chatId") { popUpTo("chats"); launchSingleTop = true } }
                PeerActions(buildList {
                    add(Triple(Lu.MessageCircle, L("Написати")) { chat(null) })
                    if (!ua.dvoie.chat.data.Blocks.isBlocked(ch.peerUid)) { add(Triple(Lu.Phone, L("Дзвінок")) { chat(false) }); add(Triple(Lu.Video, L("Відео")) { chat(true) }) }
                    add(Triple(if (mute) Lu.BellOff else Lu.Bell, if (Prefs.isOff(chatId)) L("Вимкнено") else if (mute) L("Без звуку") else L("Звук")) { Haptic.tick(hv); if (mute) Prefs.setMute(chatId, 0) else hushing = true })
                })
                if (hushing) MuteDialog(chatId) { hushing = false }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp).padding(14.dp)) {
                    Text("@${ch.peerUsername}", color = c.accent, fontSize = 16.sp)
                    Text(L("Нікнейм"), color = c.secondary, fontSize = 13.sp)
                    var naming by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(Rd.s).clickable { naming = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (ch.alias != null) L("У профілі: {0}", ch.realName) else L("Записати по-своєму: «Мама», «Оля з роботи»…"), color = c.text, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                        Icon(Lu.Pencil, L("Змінити ім'я"), tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                    if (naming) RenameDialog(ch.alias ?: ch.peerName, ch.alias != null, { naming = false }) { naming = false; Repo.rename(chatId, it) }
                }
                Spacer(Modifier.height(10.dp))
                // Шифрування — компактно; розгортається тапом
                Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp).clickable { showCode = !showCode }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ch.verified) Lu.ShieldCheck else Lu.Lock, null,
                            tint = if (ch.verified) Color(0xFF4CAF50) else c.accent)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (ch.verified) L("Код безпеки перевірено") else L("Код безпеки"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            if (!showCode) Text(code.take(3).joinToString(" ") + " …", color = c.secondary, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                        }
                        More(open = showCode)
                    }
                    if (ch.keyChanged) {
                        Spacer(Modifier.height(8.dp))
                        Text(L("Ключ змінився. Так буває після перевстановлення чи нового телефона, але так само виглядає й перехоплення. Спитайте людину іншим способом і звірте код."), color = c.warn, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                    if (showCode) {
                        Spacer(Modifier.height(12.dp))
                        SafetyDigits(code)
                        Text(L("Відкрийте цей екран на обох телефонах. Якщо всі цифри однакові, розмову захищено від перехоплення."),
                            color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                        if (!covered) Text(L("У людини стара версія Dvoie: дзвінки, геопозицію й спільні нотатки цей код ще не охоплює. Попросіть оновити застосунок."),
                            color = c.warn, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp))
                        fun decide(f: suspend () -> Boolean) = scope.launch {
                            if (!f()) android.widget.Toast.makeText(ctx, L("Не вдалося підтвердити: немає зв'язку або ключ знову змінився. Звірте код ще раз."), android.widget.Toast.LENGTH_LONG).show()
                        }
                        if (!ch.verified) {
                            Spacer(Modifier.height(10.dp))
                            Button({ decide { Repo.setVerified(chatId, newKey) } }, modifier = Modifier.fillMaxWidth()) { Text(L("Коди збігаються")) }
                        }
                        if (ch.keyChanged) androidx.compose.material3.TextButton({ decide { ua.dvoie.chat.data.Trust.accept(ch.peerUid, newKey) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(L("Довіряю новому ключу без звірки"))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp).clickable { pinWindow(ctx, chatId) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lu.Image, null, tint = c.accent); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L("«Вікно» на головний екран"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(L("Останнє фото від цієї людини — просто на екрані телефона"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                    More()
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        // Вкладки, як у Telegram
        item { MediaTabs(media, tab) { tab = it } }
        peerMediaTab(tab, media, nav, ctx, { ch.peerName }, pick)
        item { BlockReportRows(chatId, ch.peerUid, ch.peerName) }
        item { Spacer(Modifier.navigationBarsPadding().height(if (pick.on) 96.dp else 24.dp)) }
    }
    PinnedBackBar(ch.peerName, progress, { nav.back() }, Modifier.align(Alignment.TopCenter))
    PickBar(pick, all, ch, nav, Modifier.align(Alignment.BottomCenter))
    }
}

/** Уся історія чату й розкладене з неї: фото, файли, посилання, голосові. Розбір — у фоні: на великій історії це десята секунди. */
@Composable
internal fun rememberMedia(chatId: String): Pair<List<ua.dvoie.chat.data.Msg>, PeerMediaData> = remember(Repo.dao, chatId) {
    Repo.dao.messages(chatId).distinctUntilChanged().map { it to PeerMediaData.from(it) }.flowOn(kotlinx.coroutines.Dispatchers.Default) }.collectAsState(initial = remember { emptyList<ua.dvoie.chat.data.Msg>().let { it to PeerMediaData.from(it) } }).value

@Composable
internal fun MediaTabs(media: PeerMediaData, tab: Int, onTab: (Int) -> Unit) {
            val c = LocalChat.current
            val tabs = listOf(L("Медіа") to media.media.size, L("Файли") to media.files.size, L("Посилання") to media.links.size, L("Голосові") to media.voices.size)
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(Rd.s, strong = true, depth = 8.dp).padding(3.dp)) {
                tabs.forEachIndexed { i, (l, n) ->
                    val sel = tab == i
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (sel) c.brand else SolidColor(Color.Transparent))
                        .clickable { onTab(i) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // чверть екрана на назву: довша («Voice messages») дрібнішає, а не обривається на півслові
                        FitText(l, 13f, 9.5f, 1.2f, androidx.compose.material3.LocalTextStyle.current.copy(color = if (sel) c.onBrand else c.text, fontWeight = FontWeight.SemiBold), Modifier.padding(horizontal = 3.dp))
                        Text("$n", color = if (sel) c.onBrand.copy(alpha = 0.8f) else c.secondary, fontSize = spUpTo(11f, 1.2f), lineHeight = spUpTo(14f, 1.2f))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
}


/** Зняти обмеження батареї: на сайті — прямий системний запит; у Google Play — сторінка налаштувань (прямий запит Play не пропускає). */
internal fun batteryIntent(ctx: android.content.Context): Intent =
    if (ua.dvoie.chat.BuildConfig.PLAY) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))   // загальний список змушував шукати там Dvoie
    else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))

/** Вибір мови інтерфейсу: «Як у системі» + мови, для яких є словник (assets/i18n). Після вибору застосунок перезапускається. */
@Composable
private fun LanguageDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val langs = remember { ua.dvoie.chat.I18n.available(ctx) }
    val cur = ua.dvoie.chat.I18n.choice.value
    GlassDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text("Мова · Language") },   // guard:hard-text назва двома мовами навмисно: її шукає той, хто не читає українською
        text = {
            Column {
                (listOf("") + langs).forEach { code ->
                    val name = if (code.isEmpty()) L("Як у системі") else ua.dvoie.chat.I18n.names[code] ?: code
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable {
                        onClose(); if (code != cur) ua.dvoie.chat.I18n.set(ctx, code)
                    }.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, color = if (code == cur) c.accent else c.text, fontSize = 16.sp,
                            fontWeight = if (code == cur) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        if (code == cur) Icon(Lu.Check, null, tint = c.accent)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(L("Скасувати")) } },
    )
}

/** Код безпеки рівними стовпцями: по 4, 3 чи 2 групи — скільки вміщається. Рваний перенос заважав звіряти (вузький екран, великий шрифт). */
@Composable
private fun SafetyDigits(code: List<String>) {
    val c = LocalChat.current
    val m = androidx.compose.ui.text.rememberTextMeasurer()
    val st = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp, lineHeight = 30.sp, textAlign = TextAlign.Center))
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().clip(Rd.s).background(c.list).padding(16.dp)) {
        val n = listOf(4, 3, 2).firstOrNull { k -> m.measure(code.take(k).joinToString("   "), st, softWrap = false).size.width <= constraints.maxWidth } ?: 1
        Text(code.chunked(n).joinToString("\n") { it.joinToString("   ") }, style = st, modifier = Modifier.fillMaxWidth())
    }
}
