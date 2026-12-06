package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.NotificationsActive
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
    val lay = c.layout
    if (lay != Layout.CLASSIC) { LayoutTopBar(lay, title, onBack, actions); return }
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
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, color = c.text, fontFamily = LocalDisplayFont.current)
            ) { title() }
        }
        actions()
    }
}

/** Шапка з текстовим заголовком — однакова на всіх другорядних екранах. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onBack = onBack, actions = actions)
}

@Composable
fun Ticks(status: Int, tint: Color, size: Int = 16) {
    when (status) {
        -1 -> Icon(Lu.CircleAlert, L("Помилка"), tint = Color(0xFFE53935), modifier = Modifier.size(size.dp))
        0 -> Icon(Lu.Clock, L("Надсилається"), tint = tint, modifier = Modifier.size((size - 2).dp))
        2 -> Icon(Lu.CheckCheck, L("Доставлено"), tint = tint, modifier = Modifier.size(size.dp))
        3 -> Icon(Lu.CheckCheck, L("Прочитано"), tint = tint, modifier = Modifier.size(size.dp))
        else -> Icon(Lu.Check, L("Надіслано"), tint = tint, modifier = Modifier.size(size.dp))
    }
}

@Composable
fun ChatListScreen(nav: NavController) {
    val rows by Repo.dao.chatRows().collectAsState(initial = emptyList())
    val typing by Repo.typing.collectAsState()
    val c = LocalChat.current

    LaunchedEffect(Unit) { Repo.startSync() }
    val sctx = LocalContext.current
    LaunchedEffect(rows.map { it.chat.chatId to it.chat.peerPhoto }) {
        if (rows.isNotEmpty()) runCatching { Shortcuts.publish(sctx, rows.map { it.chat }) }
    }

    val presence by Repo.presence.collectAsState()
    val me = Firebase.auth.currentUser
    val ctx = LocalContext.current
    var askBattery by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val prefs = ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
        if (!pm.isIgnoringBatteryOptimizations(ctx.packageName) && !prefs.getBoolean("battery_asked", false)) {
            delay(1500); askBattery = true
            prefs.edit().putBoolean("battery_asked", true).apply()
        }
    }

    val drawer = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val dscope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = drawer.isOpen) { dscope.launch { drawer.close() } }
    androidx.compose.material3.ModalNavigationDrawer(
        drawerState = drawer,
        scrimColor = Color(0x66000000),
        drawerContent = { AppDrawer(onClose = { dscope.launch { drawer.close() } }) { route ->
            dscope.launch { drawer.snapTo(androidx.compose.material3.DrawerValue.Closed) }
            nav.navigate(route)
        } },
    ) {
    var tab by Home.tab
    var aiAll by remember { mutableStateOf(false) }
    if (aiAll) AssistantSheet(null, "", onJump = { id ->
        dscope.launch {
            Repo.dao.msg(id)?.let { m -> AiJump.pending = id; nav.navigate("chat/${m.chatId}") }
        }
    }, onInsert = null) { aiAll = false }
    AuroraBackground(Modifier.fillMaxSize()) {
        // Стилі з власною будовою («Люди», «Під пальцем», «Моменти») — своя головна; «Дзвінки» — звичні
        if (c.layout != Layout.CLASSIC && tab == 0) {
            val now = System.currentTimeMillis()
            LayoutHome(nav, rows, isTyping = { now - (typing[it] ?: 0) < 6000 }, isOnline = { presence[it]?.online == true },
                onMe = { dscope.launch { drawer.open() } }, onAi = { aiAll = true })
        } else if (c.layout != Layout.CLASSIC) {
            // нові розкладки: дзвінки — окремий екран мовою стилю, «назад» — до головної
            androidx.activity.compose.BackHandler { tab = 0 }
            Column(Modifier.fillMaxSize()) {
                TopBar(title = { Text(L("Дзвінки")) }, onBack = { tab = 0 })
                Box(Modifier.weight(1f).fillMaxWidth()) { CallsTab(nav) }
            }
        } else
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            val meP by Repo.me.collectAsState()
            // Шапка: моя аватарка (меню з функціями), заголовок, новий чат
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.clip(CircleShape).clickable { dscope.launch { drawer.open() } }) {
                    Avatar(meP?.name ?: me?.displayName ?: L("Я"), meP?.photo ?: me?.photoUrl?.toString(), me?.uid ?: "me", 36.dp)
                }
                Spacer(Modifier.width(12.dp))
                androidx.compose.animation.AnimatedContent(tab, label = "title", modifier = Modifier.weight(1f),
                    transitionSpec = { androidx.compose.animation.fadeIn() togetherWith androidx.compose.animation.fadeOut() }) { t ->
                    Text(if (t == 0) L("Чати") else L("Дзвінки"), fontFamily = LocalDisplayFont.current, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = c.text, letterSpacing = (-0.6).sp)
                }
                // ✨ Помічник по всіх чатах — під рукою, поруч із «новий чат»
                Box(Modifier.size(42.dp).glass(CircleShape, depth = 10.dp).border(1.dp, Brush.linearGradient(listOf(c.accent, c.accent2)), CircleShape)
                    .clickable { aiAll = true }, contentAlignment = Alignment.Center) {
                    AiSpark(Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(42.dp).glass(CircleShape, depth = 10.dp).clickable { nav.navigate("search") }, contentAlignment = Alignment.Center) {
                    Icon(Lu.SquarePen, L("Новий чат"), tint = c.text, modifier = Modifier.size(20.dp))
                }
            }
            // Скляний пошук
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(42.dp)
                    .glass(RoundedCornerShape(21.dp))
                    .then(if (c.neon) Modifier.border(1.dp, Brush.horizontalGradient(c.outGradient.map { it.copy(alpha = 0.45f) }), RoundedCornerShape(21.dp)) else Modifier)
                    .dvClickable(pressed = 0.98f) { nav.navigate("search") }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(L("Пошук"), color = c.secondary, fontSize = 15.sp)
            }
            UpdateBanner()
            MiniPlayer { nav.navigate("chat/$it") }
            // Обрані: швидкий доступ до розмов
            if (tab == 0 && rows.size > 6) {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(rows.take(10), key = { "f" + it.chat.chatId }) { r ->
                        Column(
                            Modifier.width(62.dp).clip(RoundedCornerShape(14.dp)).clickable { nav.navigate("chat/${r.chat.chatId}") },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val ring = if (r.unread > 0) c.brand else androidx.compose.ui.graphics.SolidColor(Aurora.glassLine(c))
                            Box(Modifier.size(62.dp).softShadow(CircleShape, 8.dp, Aurora.shadow(c)).clip(CircleShape).background(ring).padding(2.5.dp).clip(CircleShape)
                                .background(Aurora.base(c)).padding(2.dp)) {
                                Avatar(r.chat.peerName, r.chat.peerPhoto, r.chat.peerUid, 53.dp,
                                    online = presence[r.chat.peerUid]?.online == true)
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
                Box(Modifier.fillMaxSize()) {
                    if (tab == 1) CallsTab(nav)
                    else if (rows.isEmpty()) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                            EmptyArt(Lu.MessageCircle, L("Почнімо розмову"),
                                L("Знайдіть людину за нікнеймом або поштою Google — і пишіть: ваші повідомлення прочитають лише ті, кому ви пишете."))
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp,
                                bottom = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                        ) {
                            items(rows, key = { it.chat.chatId }) { r ->
                                val isTyping = System.currentTimeMillis() - (typing[r.chat.chatId] ?: 0) < 6000
                                Box(Modifier.animateItem(placementSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 380f))) {
                                    ChatRowItem(r, isTyping, presence[r.chat.peerUid]?.online == true) { nav.navigate("chat/${r.chat.chatId}") }
                                }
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

    if (askBattery) {
        DvAlertDialog(
            onDismissRequest = { askBattery = false },
            containerColor = c.card,
            title = { Text(L("Миттєві сповіщення")) },
            text = { Text(L("Щоб повідомлення приходили одразу, навіть коли застосунок закритий, дозвольте Dvoie працювати без обмежень батареї.")) },
            confirmButton = {
                DvTextButton({
                    askBattery = false
                    runCatching { ctx.startActivity(batteryIntent(ctx)) }
                }) { Text(L("Дозволити")) }
            },
            dismissButton = { DvTextButton({ askBattery = false }) { Text(L("Пізніше")) } }
        )
    }
}

/** Вкладка головного екрана (Чати / Дзвінки) — спільна для нижньої панелі на всіх екранах. */
object Home { val tab = androidx.compose.runtime.mutableIntStateOf(0) }

/**
 * Нижня панель Чати · Дзвінки · Нотатки · Налаштування — окремий вузький блок.
 * [inPanel]: усередині скляного вікна списку (темніша вставка), інакше — самостійна скляна капсула.
 */
@Composable
fun AppDock(nav: NavController, current: Int, modifier: Modifier = Modifier, unread: Int = 0, inPanel: Boolean = false) {
    val c = LocalChat.current
    // нові розкладки мають власну навігацію (головна, пульт) — класичної панелі вкладок там немає
    if (c.layout != Layout.CLASSIC) return
    fun go(i: Int) {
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
    val shape = RoundedCornerShape(19.dp)
    Row(
        modifier.then(
            if (inPanel) Modifier.clip(shape).background(if (c.dark) Color(0x33000000) else Color(0x0F1B1543))
            else Modifier.glass(shape, strong = true, depth = 20.dp, opaque = true)
                .then(if (c.neon) Modifier.border(1.dp, Brush.horizontalGradient(c.outGradient.map { it.copy(alpha = 0.4f) }), shape) else Modifier)
        ).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        DockItem(Lu.MessageCircle, L("Чати"), current == 0, unread) { go(0) }
        DockItem(Lu.Phone, L("Дзвінки"), current == 1) { go(1) }
        DockItem(Lu.NotebookPen, L("Нотатки"), current == 2) { go(2) }
        DockItem(Lu.Settings, L("Налаштування"), current == 3) { go(3) }
    }
}

@Composable
private fun DockItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, badge: Int = 0, onClick: () -> Unit) {
    val c = LocalChat.current
    val bg by androidx.compose.animation.animateColorAsState(if (on) c.accent.copy(alpha = if (c.neon) 0.13f else if (c.dark) 0.28f else 0.16f) else Color.Transparent, label = "dk")
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(16.dp)).background(bg).dvClickable(pressed = 0.92f, onClick = onClick).padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Icon(icon, label, tint = if (on) (if (c.neon) c.accent else c.text) else c.secondary, modifier = Modifier.size(20.dp))
            if (badge > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 13.dp, y = (-7).dp)
                    .border(1.5.dp, Aurora.base(c), CircleShape).padding(1.5.dp)
                    .brandFill(CircleShape, c).defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                    .padding(horizontal = 4.dp), contentAlignment = Alignment.Center
            ) { Text(if (badge > 99) "99+" else badge.toString(), color = Color.White, fontSize = 9.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(1.dp))
        Text(label, fontSize = 10.sp, lineHeight = 11.sp, color = if (on) (if (c.neon) c.accent else c.text) else c.secondary, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Вкладка «Дзвінки»: журнал усіх дзвінків, тап по рядку — у чат, по іконці — передзвонити. */
@Composable
private fun CallsTab(nav: NavController) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val calls by Repo.dao.calls().collectAsState(initial = emptyList())
    val rows by Repo.dao.chatRows().collectAsState(initial = emptyList())
    val chats = remember(rows) { rows.associateBy { it.chat.chatId } }
    var pending by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val perms = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val p = pending
        if (p != null && res.values.all { it }) chats[p.first]?.let { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, p.first, it.chat.peerUid, p.second) }
    }
    fun call(chatId: String, video: Boolean) {
        val peer = chats[chatId]?.chat?.peerUid ?: return
        val need = buildList { add(android.Manifest.permission.RECORD_AUDIO); if (video) add(android.Manifest.permission.CAMERA) }
            .filter { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        pending = chatId to video
        if (need.isEmpty()) ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, peer, video) else perms.launch(need.toTypedArray())
    }
    if (calls.isEmpty()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            EmptyArt(Lu.Phone, L("Дзвінків ще не було"), L("Аудіо- й відеодзвінки теж наскрізно зашифровані."))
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
                Modifier.fillMaxWidth().then(if (c.layout != Layout.CLASSIC) Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(24.dp)).background(c.card) else Modifier.clip(RoundedCornerShape(20.dp)))
                    .clickable { nav.navigate("chat/${m.chatId}") }
                    .padding(horizontal = 12.dp, vertical = if (c.layout != Layout.CLASSIC) 12.dp else 9.dp),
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
private fun ChatRowItem(r: ChatRow, typing: Boolean, online: Boolean, onClick: () -> Unit) {
    val c = LocalChat.current
    val draft = r.chat.draft?.takeIf { it.isNotBlank() && !typing }
    val preview = rowPreview(r, typing)
    ChatRowBody(r, typing, online, draft, preview, onClick)
}

/** Короткий підпис останнього повідомлення для списку й карток головної. */
internal fun rowPreview(r: ChatRow, typing: Boolean): String {
    val draft = r.chat.draft?.takeIf { it.isNotBlank() && !typing }
    return when {
        typing -> L("друкує…")
        (r.lastOpenAt ?: 0L) > System.currentTimeMillis() -> L("📦 Капсула часу")
        draft != null -> draft
        r.lastType == null -> if (r.chat.draft != null) L("Чернетка: {0}", r.chat.draft) else L("Немає повідомлень")
        r.lastType == "once" -> L("🔥 Одноразове повідомлення")
        r.lastType == "image" -> L("Фото")
        r.lastType == "video" -> L("Відео")
        r.lastType == "voice" -> L("Голосове")
        r.lastType == "round" -> L("Відеоповідомлення")
        r.lastType == "gif" -> "GIF"
        r.lastType == "sticker" -> L("Стікер")
        r.lastType == "location" -> L("Геопозиція")
        r.lastType == "live" -> L("Геопозиція наживо")
        r.lastType == "call" -> if (r.lastText?.endsWith("|1") == true) L("Дзвінок") else if (r.lastFromMe == true) L("Скасований дзвінок") else L("Пропущений дзвінок")
        r.lastType == "file" -> L("Файл · {0}", r.lastFile ?: "")
        else -> r.lastText?.let { shortLink(RichText.plain(it)) } ?: ""
    }
}

/** Повідомлення — саме посилання: у прев'ю лише сайт («🔗 youtube.com»), а не довгий хвіст адреси. */
internal fun shortLink(t: String): String {
    val m = Regex("""^\s*https?://(?:www\.|m\.)?([^/\s?#]+)\S*\s*$""").find(t) ?: return t
    return "🔗 " + m.groupValues[1]
}

@Composable
private fun ChatRowBody(r: ChatRow, typing: Boolean, online: Boolean, draft: String?, preview: String, onClick: () -> Unit) {
    val c = LocalChat.current
    // група: «Оксана: текст»; хто друкує — на ім'я
    val group = r.chat.isGroup
    val gMembers = remember(r.chat.members) { if (group) ua.dvoie.chat.data.Groups.members(r.chat) else emptyList() }
    val author = if (group && r.lastFromMe != true && r.lastType != "sys" && r.lastSender != null && draft == null && !typing)
        memberName(gMembers.firstOrNull { it.uid == r.lastSender }) else null
    Row(
        // Рядок просто на фоні — без плашок і рамок; підсвічується лише під пальцем
        Modifier.fillMaxWidth()
            .springClick(RoundedCornerShape(20.dp), onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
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
                        r.chat.peerName, fontWeight = FontWeight.SemiBold, fontSize = 16.5.sp, color = c.text, letterSpacing = (-0.1).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (Prefs.isMuted(r.chat.chatId)) Icon(Lu.BellOff, L("Без звуку"), tint = c.secondary, modifier = Modifier.padding(start = 5.dp).size(13.dp))
                }
                Spacer(Modifier.width(8.dp))
                if (r.lastFromMe == true && r.lastStatus != null) {
                    Ticks(r.lastStatus, if (r.lastStatus == 3) (if (c.look != null) c.accent else Color(0xFF14B8B0)) else c.secondary, 17)
                    Spacer(Modifier.width(4.dp))
                }
                r.lastTs?.let {
                    Text(listTime(it), color = if (r.unread > 0) c.accent else c.secondary, fontSize = 12.5.sp,
                        fontWeight = if (r.unread > 0) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        if (draft != null) {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFE5484D))); append(L("Чернетка: ")); pop()
                        } else if (r.lastFromMe == true && !typing && r.lastType != "sys") append(L("Ви: "))
                        else if (author != null) { pushStyle(androidx.compose.ui.text.SpanStyle(color = c.text.copy(alpha = 0.85f))); append("$author: "); pop() }
                        append(preview)
                    },
                    color = if (typing) c.accent else if (r.unread > 0) c.text.copy(alpha = 0.92f) else c.secondary, fontSize = 14.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                if (r.unread > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.then(if (c.neon && !Prefs.isMuted(r.chat.chatId)) Modifier.neonSurface(CircleShape, c.outGradient, 6.dp, 1.2.dp, inner = 0.3f)
                            else Modifier.clip(CircleShape).background(if (Prefs.isMuted(r.chat.chatId)) androidx.compose.ui.graphics.SolidColor(c.secondary) else c.brand)).padding(horizontal = 8.dp, vertical = 2.dp)
                            .widthIn(min = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(r.unread.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(nav: NavController) {
    val c = LocalChat.current
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Repo.Profile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(q) {
        error = null
        if (q.trim().length < 3) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        busy = true
        results = try { Repo.search(q) } catch (e: Exception) { error = e.message; emptyList() }
        busy = false
    }

    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        TopBar(
            onBack = { nav.back() },
            title = {
                BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 18.sp, fontFamily = Onest),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    decorationBox = { inner ->
                        if (q.isEmpty()) Text(L("Нікнейм або пошта"), color = c.onHeader.copy(alpha = 0.6f), fontSize = 18.sp)
                        inner()
                    }
                )
            }
        )
        if (q.isBlank()) Row(
            Modifier.fillMaxWidth().clickable { nav.navigate("newgroup") }.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).brandFill(CircleShape, c), contentAlignment = Alignment.Center) {
                Icon(Lu.Users, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(L("Нова група"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text)
                Text(L("Родина, друзі — до {0} людей", ua.dvoie.chat.data.Groups.MAX), color = c.secondary, fontSize = 13.sp)
            }
        }
        if (busy) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        if (!busy && q.trim().length >= 3 && results.isEmpty() && error == null) {
            Text(L("Нікого не знайдено"), color = c.secondary, modifier = Modifier.padding(16.dp))
        }
        LazyColumn {
            items(results, key = { it.uid }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            try {
                                val id = Repo.openChatWith(p)
                                nav.navigate("chat/$id") { popUpTo("chats") }
                            } catch (e: Exception) { error = e.message }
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
    var deleteAsk by remember { mutableStateOf(false) }
    var checkNotif by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }
    var showLang by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (!editing) { profile = runCatching { Repo.myProfile() }.getOrNull(); Repo.refreshMe() } }

    val ctx = LocalContext.current
    if (editing) {
        SetupScreen(first = false) { editing = false }
        return
    }
    val user = Firebase.auth.currentUser
    val view = LocalView.current
    val ust by ua.dvoie.chat.data.Updater.state.collectAsState()
    val uscope = rememberCoroutineScope()
    val meP by Repo.me.collectAsState()
    val themeSub = if (Skins.current.value.colors != null) L("Стиль «{0}»", Skins.current.value.name) +
        (if (Looks.accent.intValue > 0) " · " + Looks.accents[Looks.accent.intValue.coerceIn(0, Looks.accents.size - 1)].name else "") +
        (if (Looks.wall.intValue > 0) " · " + Looks.walls[Looks.wall.intValue].name else "") else
        L("Аврора · ") + listOf(L("Авто"), L("Світла"), L("Темна"))[Prefs.theme.intValue.coerceIn(0, 2)] + " · " +
        Looks.accents[Looks.accent.intValue.coerceIn(0, Looks.accents.size - 1)].name +
        (if (Looks.wall.intValue > 0) " · " + Looks.walls[Looks.wall.intValue].name else "")
    val footer: @Composable () -> Unit = {
        Text(
            L("Dvoie {0} · повідомлення зберігаються лише на ваших телефонах", ua.dvoie.chat.data.Updater.currentName),
            color = c.secondary, fontSize = 12.sp, textAlign = TextAlign.Center,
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
    Box(Modifier.fillMaxSize()) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    Column(Modifier.fillMaxSize().then(Modifier.onSizeChanged { viewH = it.height }).auroraStatic(c).verticalScroll(scroll)
        .then(if (section == null && viewH > 0) Modifier.heightIn(min = with(density) { (viewH + range).toDp() }) else Modifier)) {
        if (section == null) {
            // ---- Головна: профіль і категорії (як у Telegram) ----
            ProfileHeader(meP?.name ?: profile?.name ?: "", if (profile != null) "@${profile!!.username}" else "", meP?.photos.orEmpty(), user?.uid ?: "",
                editable = true, progress = progress, showBack = false) { nav.back() }
            SettingsGroup(null, cards = true) {
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Person, L("Акаунт"), L("Профіль, шифрування, вихід"), Color(0xFF7C5CFF)) { nav.navigate("settings/account") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.NotificationsActive, L("Сповіщення і звуки"), L("Мелодії, звуки в чаті, вібрація"), Color(0xFFF2B33D)) { nav.navigate("settings/notif") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Palette, L("Теми й кольори"), themeSub, Color(0xFF5B6CFF)) { nav.navigate("appearance") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Shield, L("Конфіденційність і безпека"), if (AppLock.enabled.value) L("Код-пароль увімкнено") else L("Код-пароль, відбиток, скріншоти"), Color(0xFF3A8DFF), divider = false) { nav.navigate("security") }
            }
            SettingsGroup(null, cards = true) {
                ToggleItem(androidx.compose.material.icons.Icons.Rounded.DataSaverOn, L("Економія трафіку"), L("Менші фото й відео, легші голосові"),
                    Prefs.lowData.value, Color(0xFF12A97A)) { Prefs.setLowData(it); Haptic.tick(view) }
                RowDivider()
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, L("Помічник ШІ"),
                    if (ua.dvoie.chat.ai.Gemini.hasKey(LocalContext.current)) L("Gemini підключено") else L("Переклад, пошук, голос у текст"), Color(0xFF14B8A6)) { nav.navigate("settings/voice") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Bedtime, L("Тихий режим"), Quiet.label(), Color(0xFF6C5CE7)) { nav.navigate("settings/quiet") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Backup, L("Резервна копія"), ua.dvoie.chat.data.Backup.summary(), Color(0xFF3A8DFF), divider = false) { nav.navigate("settings/backup") }
            }
            SettingsGroup(null, cards = true) {
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.GraphicEq, L("Зараз грає"), L("Ділитися музикою та іграми"), Color(0xFFE5508C)) { nav.navigate("settings/activity") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.Lightbulb, L("Ідеї та помилки"), L("Що покращити, чого бракує, що зламалось"), Color(0xFFF2B33D)) { nav.navigate("settings/feedback") }
                SettingsItem(androidx.compose.material.icons.Icons.Rounded.SystemUpdate, L("Застосунок"), L("Версія {0} · оновлення, журнал помилок", ua.dvoie.chat.data.Updater.currentName), Color(0xFF14B8A6), divider = false) { nav.navigate("settings/app") }
            }
            footer()
        } else {
            // ---- Сторінка категорії ----
            Spacer(Modifier.statusBarsPadding().height(62.dp))   // місце під закріплену шапку
            when (section) {
                "account" -> {
                    SettingsGroup(L("Профіль")) {
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.ManageAccounts, L("Редагувати профіль"), user?.email ?: "", Color(0xFF7C5CFF)) { editing = true }
                        val fp = remember { Crypto.publicKeyB64().take(16).chunked(4).joinToString(" ") }
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.EnhancedEncryption, L("Наскрізне шифрування"), L("Відбиток ключа: {0}", fp), Color(0xFF2BB673), chevron = false, divider = false) {}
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
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.MusicNote, L("Звуки в чаті"), L("М'який звук при надсиланні й отриманні"), Prefs.sounds.value, Color(0xFFFF8A3D)) {
                            Prefs.setSounds(it); Haptic.tick(view); if (it) SoundFx.receive()
                        }
                        RowDivider()
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.Vibration, L("Вібровідгук"), L("Легкі тактильні відгуки на дії"), Prefs.haptics.value, Color(0xFFE5508C)) {
                            Prefs.setHaptics(it); Haptic.tick(view)
                        }
                    }
                    SettingsGroup(L("Близькі")) {
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.SignalCellularAlt, L("Казати, що я знову на зв'язку"), L("Після 10+ год без інтернету"),
                            ua.dvoie.chat.data.BackOnline.share.value, Color(0xFF2BB673)) { ua.dvoie.chat.data.BackOnline.setShare(ctx, it); Haptic.tick(view) }
                        RowDivider()
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.NotificationsActive, L("Коли близькі повертаються"), L("Сповіщати після їхньої перерви"),
                            ua.dvoie.chat.data.BackOnline.notify.value, Color(0xFF14B8A6)) { ua.dvoie.chat.data.BackOnline.setNotify(ctx, it); Haptic.tick(view) }
                        RowDivider()
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.PhotoLibrary, L("Спогади"), L("Що було цього дня рік тому — о 10:00"),
                            Memories.on.value, Color(0xFFE0A84A)) { Memories.set(ctx, it); Haptic.tick(view) }
                    }
                    SettingsGroup(null) {
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.Build, L("Перевірити сповіщення"), L("Знайти й виправити, чому не приходять"), Color(0xFFF2B33D), divider = false) { checkNotif = true }
                    }
                }
                "activity" -> SettingsGroup(L("Музика й ігри")) { ua.dvoie.chat.music.MusicSettingsRows() }
                "quiet" -> QuietSettings()
                "feedback" -> FeedbackSettings()
                "licenses" -> LicensesSettings()
                "voice" -> VoiceTextSettings()
                "backup" -> BackupSettings()
                else -> {
                    SettingsGroup(null) {
                        // Назва пункту двома мовами — щоб знайти, навіть якщо інтерфейс незнайомою мовою
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.Language, "Мова · Language",
                            ua.dvoie.chat.I18n.choice.value.let { ch -> if (ch.isEmpty()) L("Як у системі") + " · " + (ua.dvoie.chat.I18n.names[ua.dvoie.chat.I18n.lang] ?: ua.dvoie.chat.I18n.lang) else ua.dvoie.chat.I18n.names[ch] ?: ch },
                            Color(0xFF3A8DFF)) { showLang = true }
                        RowDivider()
                        // У Google Play оновлює сам Play
                        if (!ua.dvoie.chat.BuildConfig.PLAY) SettingsItem(
                            androidx.compose.material.icons.Icons.Rounded.SystemUpdate, L("Оновлення"),
                            L("Версія {0} · ", ua.dvoie.chat.data.Updater.currentName) + when (val s = ust) {
                                is ua.dvoie.chat.data.Updater.State.Checking -> L("перевіряю…")
                                is ua.dvoie.chat.data.Updater.State.UpToDate -> L("найновіша")
                                is ua.dvoie.chat.data.Updater.State.Available -> L("доступна {0} — натисніть", s.info.name)
                                is ua.dvoie.chat.data.Updater.State.Downloading -> L("завантаження {0}%", (s.progress * 100).toInt())
                                is ua.dvoie.chat.data.Updater.State.Ready -> L("готово, натисніть щоб встановити")
                                is ua.dvoie.chat.data.Updater.State.Failed -> s.message
                                else -> L("натисніть, щоб перевірити")
                            }, Color(0xFF14B8A6)
                        ) { updateAction(ctx, uscope, ust) }
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.BugReport, L("Журнал помилок"), L("Що пішло не так — скріньте розробнику"), Color(0xFF8E8BA6)) { showErrors = true }
                        ToggleItem(androidx.compose.material.icons.Icons.Rounded.Insights, L("Анонімна статистика"), L("Без вмісту переписки"),
                            ua.dvoie.chat.data.Metrics.enabled.value, Color(0xFF14B8A6)) { ua.dvoie.chat.data.Metrics.setEnabled(it) }
                        RowDivider()
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.Gavel, L("Угода й конфіденційність"), L("Правила користування й обробка даних"), Color(0xFF7C5CFF)) {
                            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$SITE/terms.html"))) }
                        }
                        SettingsItem(androidx.compose.material.icons.Icons.Rounded.Description, L("Ліцензії відкритого ПЗ"), L("Компоненти, з яких зроблено Dvoie"), Color(0xFF8E8BA6), divider = false) { nav.navigate("settings/licenses") }
                    }
                    footer()
                }
            }
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        }
    }
    if (section != null) PinnedBackBar(when (section) { "account" -> L("Акаунт"); "notif" -> L("Сповіщення і звуки"); "activity" -> L("Зараз грає"); "quiet" -> L("Тихий режим"); "feedback" -> L("Ідеї та помилки"); "licenses" -> L("Ліцензії"); "voice" -> L("Помічник ШІ"); "backup" -> L("Резервна копія"); else -> L("Застосунок") },
        { 1f }, { nav.back() }, Modifier.align(Alignment.TopCenter))
    if (section == null) {
        PinnedBackBar(meP?.name ?: profile?.name ?: L("Налаштування"), progress, { nav.back() }, Modifier.align(Alignment.TopCenter))
        AppDock(nav, 3, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp))
    }
    }
    if (checkNotif) NotifCheckDialog { checkNotif = false }
    if (showErrors) ErrorsDialog { showErrors = false }
    if (showLang) LanguageDialog { showLang = false }
    if (confirmOut) {        DvAlertDialog(
            onDismissRequest = { confirmOut = false },
            title = { Text(L("Вийти з акаунта?")) },
            text = { Text(L("Усі повідомлення й медіа на цьому телефоні буде видалено. Відновити їх не вийде.")) },
            confirmButton = {
                DvTextButton({
                    confirmOut = false
                    scope.launch { Repo.signOut(); nav.navigate("signin") { popUpTo(0) } }
                }) { Text(L("Вийти"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { DvTextButton({ confirmOut = false }) { Text(L("Скасувати")) } }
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
    DvAlertDialog(
        onDismissRequest = onClose,
        containerColor = c.card,
        title = { Text(L("Перевірка сповіщень")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CheckRow(h.permission, L("Сповіщення дозволені"), L("Відкрити")) {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }
                CheckRow(h.channel, L("Канал «Повідомлення» не вимкнено"), L("Відкрити")) {
                    ctx.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, ua.dvoie.chat.push.Notifier.CH_MSG))
                }
                CheckRow(h.battery, L("Без обмежень батареї"), L("Дозволити")) {
                    runCatching { ctx.startActivity(batteryIntent(ctx)) }
                }
                if (aggressive) {
                    Text(
                        L("На телефонах {0} також увімкніть для Dvoie «Автозапуск» і поставте батарею в режим «Без обмежень» — інакше система блокує пуші, коли застосунок закритий.", android.os.Build.MANUFACTURER),
                        color = c.secondary, fontSize = 13.sp
                    )
                    DvTextButton({
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
                    }) { Text(L("Відкрити налаштування застосунку")) }
                }
            }
        },
        confirmButton = { DvTextButton({ ua.dvoie.chat.push.Notifier.test(ctx) }) { Text(L("Тестове сповіщення")) } },
        dismissButton = { DvTextButton(onClose) { Text(L("Готово")) } }
    )
}

@Composable
private fun CheckRow(ok: Boolean, text: String, action: String, onFix: () -> Unit) {
    val c = LocalChat.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Lu.CircleCheck else Lu.CircleAlert, null, tint = if (ok) c.online else Color(0xFFFF5C74), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = c.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (!ok) DvTextButton({ runCatching(onFix) }) { Text(action) }
    }
}

/** Пункти групи — окремими картками (головна налаштувань у «Сяйві», як у концепті B). */
internal val LocalItemCards = androidx.compose.runtime.staticCompositionLocalOf { false }

/** [cards] — у стилях із розкладкою «Сяйва» кожен пункт стає окремою скляною карткою (лише для груп із самих SettingsItem/ToggleItem). */
@Composable
internal fun SettingsGroup(title: String?, cards: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalChat.current
    val lay = c.layout
    if (lay != Layout.CLASSIC) {
        // нові розкладки: пласка щільна картка; підпис — мовою стилю
        if (title != null) when (lay) {
            Layout.PEOPLE -> Text(title, color = c.text, fontFamily = LocalDisplayFont.current, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 8.dp))
            Layout.THUMB -> Text(title.uppercase(), color = c.secondary, fontFamily = LocalDisplayFont.current, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.6.sp, modifier = Modifier.padding(start = 24.dp, top = 18.dp, bottom = 8.dp))
            else -> Text(title, color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 7.dp))
        } else Spacer(Modifier.height(8.dp))
        val r = if (lay == Layout.MOMENTS) 26.dp else 24.dp
        Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(r)).background(c.card).padding(vertical = 4.dp), content = content)
        return
    }
    if (title != null) Text(title.uppercase(), color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
        modifier = Modifier.padding(start = 30.dp, top = 12.dp, bottom = 5.dp))
    else Spacer(Modifier.height(8.dp))
    if (cards && c.look?.aura == true) androidx.compose.runtime.CompositionLocalProvider(LocalItemCards provides true) {
        Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    } else Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp), strong = true, depth = 12.dp)
        .then(if (c.neon) Modifier.border(1.dp, Brush.linearGradient(c.outGradient.map { it.copy(alpha = 0.32f) }), RoundedCornerShape(20.dp)) else Modifier), content = content)
}

/** Порожній екран: лінійний значок у м'якому колі кольору теми, заголовок і пояснення — охайно й однаково в усіх темах. */
@Composable
internal fun EmptyArt(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String?, text: String, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.10f))
            .border(1.dp, c.accent.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        if (title != null) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
        }
        Text(text, color = c.secondary, textAlign = TextAlign.Center, fontSize = 14.5.sp, lineHeight = 20.sp)
    }
}

@Composable
internal fun IconTile(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    // Сучасна плитка: заповнений гліф на «сквірклі» з глибоким діагональним градієнтом,
    // м'яким відблиском згори і легкою кольоровою тінню (як в iOS / One UI)
    val shape = RoundedCornerShape(9.dp)
    val c = LocalChat.current
    when (c.layout) {
        // «Люди»: м'яке коло кольору пункту; «Під пальцем»: однотонне — значок кольору стилю; «Моменти»: пастельна плитка з темним значком
        Layout.PEOPLE -> { Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = androidx.compose.ui.graphics.lerp(tint, Color.White, 0.2f), modifier = Modifier.size(17.dp)) }; return }
        Layout.THUMB -> { Box(Modifier.size(34.dp).clip(CircleShape).background(c.inputBar), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(17.dp)) }; return }
        Layout.MOMENTS -> { Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(androidx.compose.ui.graphics.lerp(tint, Color.White, 0.55f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = androidx.compose.ui.graphics.lerp(tint, Color.Black, 0.72f), modifier = Modifier.size(17.dp)) }; return }
        else -> {}
    }
    // «Сяйво»: плитка — темне скло з обідком кольору значка, гліф світиться тим самим кольором
    if (c.neon) {
        Box(Modifier.size(30.dp).neonSurface(shape, listOf(tint, androidx.compose.ui.graphics.lerp(tint, Color.White, 0.35f)), 0.dp, 1.2.dp, inner = 0.18f),
            contentAlignment = Alignment.Center) { Icon(icon, null, tint = androidx.compose.ui.graphics.lerp(tint, Color.White, 0.25f), modifier = Modifier.size(16.dp)) }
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
    if (LocalItemCards.current) return
    val c = LocalChat.current
    Box(Modifier.padding(start = if (c.layout != Layout.CLASSIC) 62.dp else 56.dp).fillMaxWidth().height(0.6.dp)
        .background(if (c.layout != Layout.CLASSIC) Color.White.copy(alpha = 0.05f) else c.divider))
}

@Composable
internal fun ToggleItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, value: Boolean, tint: Color, onChange: (Boolean) -> Unit) {
    val c = LocalChat.current
    // щільно: перемикач без обов'язкової «зони дотику» 48 dp (дотик і так ловить увесь рядок), підпис — один рядок
    val card = LocalItemCards.current
    Row(Modifier.fillMaxWidth().then(if (card) Modifier.glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp) else Modifier)
        .dvClickable(pressed = 0.985f) { onChange(!value) }.padding(start = 14.dp, end = 10.dp, top = if (card) 12.dp else 8.dp, bottom = if (card) 12.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, lineHeight = 19.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) {
        Switch(value, onChange, modifier = Modifier.graphicsLayer { scaleX = 0.82f; scaleY = 0.82f }, colors = dvSwitchColors())
        }
    }
}

@Composable
internal fun SettingsItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, tint: Color,
    chevron: Boolean = true, divider: Boolean = true, onClick: () -> Unit,
) {
    val c = LocalChat.current
    val card = LocalItemCards.current
    Row(Modifier.fillMaxWidth().then(if (card) Modifier.glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp) else Modifier)
        .dvClickable(pressed = 0.985f, onClick = onClick).padding(horizontal = 14.dp, vertical = if (card) 12.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.5.sp, lineHeight = 19.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Icon(Lu.ChevronRight, null, tint = c.secondary.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
    }
    if (divider && !card) RowDivider()
}

@Composable
fun PeerScreen(nav: NavController, chatId: String) {
    val c = LocalChat.current
    val chat by Repo.dao.chatFlow(chatId).collectAsState(initial = null)
    val presence by Repo.presence.collectAsState()
    val scope = rememberCoroutineScope()
    val ch = chat ?: return
    val pr = presence[ch.peerUid]
    // Код безпеки: з ключів Signal (номер безпеки Signal, 60 цифр), а поки сесії Signal ще немає — зі старих ключів.
    val sigPeer = remember(ch.peerKey, ch.keyChanged) { ua.dvoie.chat.signal.Sig.peerIdentity(ch.peerUid) }
    val sigMine = remember { ua.dvoie.chat.signal.Sig.myIdentity() }
    val myUid = Firebase.auth.currentUser?.uid ?: ""
    val code = remember(ch.peerKey, sigPeer) {
        if (sigPeer != null) ua.dvoie.chat.signal.Sig.safetyNumber(myUid, ch.peerUid)?.chunked(5).orEmpty()
        else runCatching { Crypto.safetyCode(Crypto.publicKey(), Crypto.b64d(ch.peerKey)) }.getOrDefault(emptyList())
    }
    val emoji = remember(ch.peerKey, sigPeer) {
        if (sigPeer != null && sigMine != null) Crypto.safetyEmoji(sigMine, sigPeer)
        else runCatching { Crypto.safetyEmoji(Crypto.publicKey(), Crypto.b64d(ch.peerKey)) }.getOrDefault(emptyList())
    }
    var showDigits by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(!ch.verified || ch.keyChanged) }
    var tab by remember { mutableStateOf(0) }
    val ctx = LocalContext.current
    val all by Repo.dao.messages(chatId).collectAsState(initial = emptyList())
    val media = remember(all) { PeerMediaData.from(all) }
    val peerP by androidx.compose.runtime.produceState<Repo.Profile?>(null, ch.peerUid) { value = runCatching { Repo.fetchProfile(ch.peerUid) }.getOrNull() }
    val ls = androidx.compose.foundation.lazy.rememberLazyListState()
    val range = with(androidx.compose.ui.platform.LocalDensity.current) { 170.dp.toPx() }
    val progress = { if (ls.firstVisibleItemIndex > 0) 1f else collapseOf(ls.firstVisibleItemScrollOffset, range) }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().auroraStatic(c), state = ls) {
        item {
            ProfileHeader(ch.peerName, lastSeenText(pr?.online == true, pr?.lastSeen ?: 0), peerP?.photos ?: listOfNotNull(ch.peerPhoto), ch.peerUid,
                editable = false, progress = progress, showBack = false) { nav.back() }
        }
        item {
            Column(Modifier.padding(horizontal = 14.dp)) {
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp).padding(14.dp)) {
                    Text("@${ch.peerUsername}", color = c.accent, fontSize = 16.sp)
                    Text(L("Нікнейм"), color = c.secondary, fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                // Шифрування — компактно; розгортається тапом
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp).clickable { showCode = !showCode }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ch.verified) Lu.ShieldCheck else Lu.Lock, null,
                            tint = if (ch.verified) Color(0xFF4CAF50) else c.accent)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (ch.verified) L("Код безпеки перевірено") else L("Код безпеки"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            if (!showCode) Text(emoji.joinToString(" "), fontSize = 16.sp)
                        }
                    }
                    if (ch.keyChanged) {
                        Spacer(Modifier.height(8.dp))
                        Text(L("Ключ співрозмовника змінився (перевстановлення або новий телефон). Звірте код ще раз."), color = Color(0xFFFFA000), fontSize = 13.sp)
                    }
                    if (showCode) {
                        Spacer(Modifier.height(12.dp))
                        Text(emoji.joinToString("  "), fontSize = 40.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.list).padding(vertical = 12.dp))
                        Text(if (showDigits) L("Сховати цифровий код") else L("Показати цифровий код"), color = c.accent, fontSize = 13.sp,
                            modifier = Modifier.clickable { showDigits = !showDigits }.padding(vertical = 8.dp))
                        if (showDigits) Text(code.chunked(4).joinToString("\n") { it.joinToString("   ") },
                            fontFamily = FontFamily.Monospace, fontSize = 18.sp, lineHeight = 30.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.list).padding(16.dp))
                        Text(L("Відкрийте цей екран на обох телефонах. Якщо емодзі однакові — ніхто не може підслухати вашу розмову."),
                            color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                        if (!ch.verified) {
                            Spacer(Modifier.height(10.dp))
                            DvButton({ scope.launch { Repo.setVerified(chatId) } }, modifier = Modifier.fillMaxWidth()) { Text(L("Емодзі збігаються")) }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        // Вкладки, як у Telegram
        item {
            val tabs = listOf(L("Медіа") to media.media.size, L("Файли") to media.files.size, L("Посилання") to media.links.size, L("Голосові") to media.voices.size)
            Row(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), strong = true, depth = 8.dp).padding(3.dp)) {
                tabs.forEachIndexed { i, (l, n) ->
                    val sel = tab == i
                    Column(Modifier.weight(1f).selFill(sel, RoundedCornerShape(11.dp), c, SolidColor(Color.Transparent))
                        .clickable { tab = i }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(l, color = if (sel) Color.White else c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("$n", color = if (sel) Color.White.copy(alpha = 0.8f) else c.secondary, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        peerMediaTab(tab, media, nav, ctx, ch.peerName)
        item { BlockReportRows(chatId, ch.peerUid, ch.peerName) }
        item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
    }
    PinnedBackBar(ch.peerName, progress, { nav.back() }, Modifier.align(Alignment.TopCenter))
    }
}


@Composable
private fun ErrorsDialog(onClose: () -> Unit) {
    val c = LocalChat.current
    val errs by androidx.compose.runtime.produceState<List<Triple<Long, String, String>>?>(null) {
        value = runCatching { Repo.recentErrors() }.getOrDefault(emptyList())
    }
    DvAlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text(L("Журнал помилок")) },
        text = {
            val l = errs
            when {
                l == null -> Text(L("Завантажую…"), color = c.secondary)
                l.isEmpty() -> Text(L("Помилок немає"), color = c.secondary)
                else -> LazyColumn(Modifier.heightIn(max = 420.dp).fillMaxWidth()) {
                    items(l.size) { i ->
                        val (ts, where, msg) = l[i]
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(dayLabel(ts) + L(" о ") + timeOf(ts) + " · " + where, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(msg.take(300), color = c.text, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { DvTextButton(onClose) { Text(L("Закрити")) } }
    )
}

/** Зняти обмеження батареї: на сайті — прямий системний запит; у Google Play — сторінка налаштувань (прямий запит Play не пропускає). */
internal fun batteryIntent(ctx: android.content.Context): Intent =
    if (ua.dvoie.chat.BuildConfig.PLAY) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))

/** Вибір мови інтерфейсу: «Як у системі» + мови, для яких є словник (assets/i18n). Після вибору застосунок перезапускається. */
@Composable
private fun LanguageDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val langs = remember { ua.dvoie.chat.I18n.available(ctx) }
    val cur = ua.dvoie.chat.I18n.choice.value
    DvAlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text("Мова · Language") },
        text = {
            Column {
                (listOf("") + langs).forEach { code ->
                    val name = if (code.isEmpty()) L("Як у системі") else ua.dvoie.chat.I18n.names[code] ?: code
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                        onClose(); if (code != cur) ua.dvoie.chat.I18n.set(ctx, code)
                    }.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, color = if (code == cur) c.accent else c.text, fontSize = 16.sp,
                            fontWeight = if (code == cur) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        if (code == cur) Icon(Lu.Check, null, tint = c.accent)
                    }
                }
            }
        },
        confirmButton = { DvTextButton(onClose) { Text(L("Скасувати")) } },
    )
}
