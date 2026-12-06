package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.*
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.indication
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.onSizeChanged
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectTapGestures
import android.Manifest
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Call
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material.icons.filled.Videocam
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import ua.dvoie.chat.media.AudioPlayer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.AddHome
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.Media
import ua.dvoie.chat.media.VoiceRecorder
import ua.dvoie.chat.push.Notifier
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Скільки файлів за раз зі «Скріпка → Файл» (кожен — окреме повідомлення й окреме вивантаження). */
private const val MAX_FILES = 20

private val REACTIONS = listOf(
    "❤️", "👍", "😂", "🥰", "😍", "🔥", "😘", "🤗", "😮", "😢", "😭", "🙏", "👏", "🎉", "😁", "🤔",
    "😡", "🤯", "😴", "🤤", "💋", "💯", "👌", "🥺", "🫶", "😇", "🤣", "👎",
)

/** Фон чату: м'який градієнт із розмитими кольоровими плямами. */
fun Modifier.wallpaper(c: ChatColors): Modifier = this
    .background(c.wallBrush)
    .drawBehind {
        val a = if (c.dark) 0.16f else 0.10f
        drawCircle(
            Brush.radialGradient(listOf(c.accent.copy(alpha = a), Color.Transparent),
                center = Offset(size.width * 0.1f, size.height * 0.25f), radius = size.width * 0.8f),
            radius = size.width * 0.8f, center = Offset(size.width * 0.1f, size.height * 0.25f)
        )
        drawCircle(
            Brush.radialGradient(listOf(c.accent2.copy(alpha = a), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * 0.7f), radius = size.width * 0.9f),
            radius = size.width * 0.9f, center = Offset(size.width * 0.95f, size.height * 0.7f)
        )
    }

/** «Моменти»: підпис картки — частина дня й час, «ВЕЧІР · 20:17». */
private fun momentLabel(ts: Long): String {
    val h = java.util.Calendar.getInstance().apply { timeInMillis = ts }.get(java.util.Calendar.HOUR_OF_DAY)
    val part = when (h) { in 5..10 -> L("Ранок"); in 11..15 -> L("День"); in 16..21 -> L("Вечір"); else -> L("Ніч") }
    return part.uppercase() + " · " + timeOf(ts)
}

/** Кругла кнопка шапки нових розкладок: назад, дзвінки, «ще». */
@Composable
private fun HeadCircle(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, size: androidx.compose.ui.unit.Dp = 44.dp,
                       bg: Color = Color.White.copy(alpha = 0.08f), onClick: () -> Unit) {
    val c = LocalChat.current
    Box(Modifier.size(size).clip(CircleShape).background(bg).dvClickable(pressed = 0.9f) { onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = c.text, modifier = Modifier.size(size * 0.43f))
    }
}

@Composable
fun TypingDots(color: Color, label: String = L("друкує"), size: androidx.compose.ui.unit.TextUnit = 13.sp) {
    val t = rememberInfiniteTransition(label = "dots")
    val p by t.animateFloat(0f, 3f, infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "p")
    Text(label + ".".repeat(p.toInt() + 1), color = color, fontSize = size, maxLines = 1)
}

/** Що саме робить співрозмовник. */
fun activityLabel(kind: String) = when (kind) {
    "voice" -> L("записує голосове")
    "round" -> L("записує відео")
    "photo" -> L("надсилає фото")
    "video" -> L("надсилає відео")
    "file" -> L("надсилає файл")
    else -> L("друкує")
}

/** Бульбашка з трьома крапками, що підстрибують, внизу чату (як у Telegram/iMessage). */
@Composable
private fun TypingBubble(kind: String) {
    val c = LocalChat.current
    val t = rememberInfiniteTransition(label = "tb")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100)), label = "ph")
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(c.bubbleIn).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (kind != "text") {
                Icon(when (kind) { "voice" -> Lu.Mic; "round" -> Lu.Video; "photo" -> Lu.Image; "video" -> Lu.Video; else -> Lu.Paperclip }, null,
                    tint = c.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            repeat(3) { i ->
                val local = ((phase - i * 0.18f) % 1f + 1f) % 1f
                val lift = if (local < 0.35f) kotlin.math.sin(local / 0.35f * Math.PI).toFloat() else 0f
                Box(
                    // у спокої — контрастний другорядний колір (видно в будь-якій темі), у стрибку — акцент
                    Modifier.padding(horizontal = 2.dp).offset(y = (-5 * lift).dp).size(8.dp).clip(CircleShape)
                        .background(androidx.compose.ui.graphics.lerp(c.secondary, c.accent, lift))
                )
            }
        }
    }
}

@Composable
private fun HeaderAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    // Дотик — по всій плитці (кружок + підпис), а відгук лише в самому кружку: хвиля всередині кола
    // й легке «пружне» стискання. Раніше хвиля без меж малювала великий сірий ореол поверх підпису.
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "act")
    Column(Modifier.width(58.dp).clickable(src, null, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(48.dp).graphicsLayer { scaleX = press; scaleY = press }
                .then(if (primary) Modifier.softShadow(CircleShape, 12.dp, c.accent.copy(alpha = 0.5f)).brandFill(CircleShape, c) else Modifier.glass(CircleShape, depth = 6.dp))
                .clip(CircleShape).indication(src, androidx.compose.material3.ripple()),
            contentAlignment = Alignment.Center
        ) { Icon(icon, label, tint = if (primary) Color.White else c.text, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 11.sp, color = c.text.copy(alpha = 0.85f), maxLines = 1)
    }
}

@Composable
private fun UnreadDivider() {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 8.dp).glass(RoundedCornerShape(14.dp)).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(L("Непрочитані повідомлення"), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ChatScreen(nav: NavController, chatId: String) {
    val chat by Repo.dao.chatFlow(chatId).collectAsState(initial = null)
    val members = remember(chat?.members, chat?.kind) { if (chat?.isGroup == true || ua.dvoie.chat.data.Groups.isGroupId(chatId)) ua.dvoie.chat.data.Groups.members(chat) else null }
    androidx.compose.runtime.CompositionLocalProvider(LocalGroup provides members) { ChatScreenInner(nav, chatId) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreenInner(nav: NavController, chatId: String) {
    val isGroup = ua.dvoie.chat.data.Groups.isGroupId(chatId)
    val gMembers = LocalGroup.current.orEmpty()
    val typingWho by ua.dvoie.chat.data.Groups.typingWho.collectAsState()
    var readInfo by remember { mutableStateOf<Msg?>(null) }
    val ctx = LocalContext.current
    val c = LocalChat.current
    val chat by Repo.dao.chatFlow(chatId).collectAsState(initial = null)
    // null — ще вантажиться (інакше на мить видно картку «Привітайтесь першими» у чаті з перепискою)
    val rawMsgsOrNull by Repo.dao.messages(chatId).collectAsState(initial = null)
    val rawMsgs = rawMsgsOrNull.orEmpty()
    // Капсули часу: поки не настала дата, вхідна капсула — без вмісту; щойно відкрилась — перерахунок
    var capTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val msgs = remember(rawMsgs, capTick) { rawMsgs.map { Capsules.sealedView(it, capTick) } }
    LaunchedEffect(rawMsgs, capTick) {
        val next = rawMsgs.filter { it.openAt > capTick }.minOfOrNull { it.openAt } ?: return@LaunchedEffect
        kotlinx.coroutines.delay((next - System.currentTimeMillis()).coerceIn(500, 3_600_000L))
        capTick = System.currentTimeMillis()
        // капсула відкрилась просто зараз — переносимо її в кінець чату
        runCatching { Capsules.release(ctx) }
    }
    val typingMap by Repo.typing.collectAsState()
    val presence by Repo.presence.collectAsState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var input by rememberSaveable { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<Msg?>(null) }
    var editing by remember { mutableStateOf<Msg?>(null) }
    // Що було в полі до «Редагувати»: після правки чи скасування повертаємо, а не губимо недописане
    var preEdit by remember { mutableStateOf<String?>(null) }
    // «Пізніше» (📎): наступне повідомлення будь-якого типу піде в цей час (>0) або коли співрозмовник буде в мережі (-1)
    var armedAt by remember(chatId) { androidx.compose.runtime.mutableLongStateOf(0L) }
    var laterOpen by remember { mutableStateOf(false) }
    var laterMedia by remember { mutableStateOf<List<android.net.Uri>?>(null) }   // вибрані фото, які відкладаємо
    fun laterToast(at: Long) {
        Toast.makeText(ctx, if (at == -1L) L("Надішлеться, щойно {0} буде в мережі", chat?.peerName ?: L("співрозмовник"))
            else L("Заплановано на {0} о {1}", dayLabel(at).lowercase(), timeOf(at)), Toast.LENGTH_SHORT).show()
    }
    /** Час для медіа, що надсилається зараз: якщо «Пізніше» взведено — забираємо його (діє на одне повідомлення). */
    fun takeArmed(): Long = armedAt.also { if (it != 0L) { armedAt = 0L; laterToast(it) } }
    var menuFor by remember { mutableStateOf<Msg?>(null) }
    var deleteFor by remember { mutableStateOf<Msg?>(null) }
    var onceView by remember { mutableStateOf<Msg?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val byId = remember(msgs) { msgs.associateBy { it.id } }

    LaunchedEffect(chat?.chatId) { chat?.draft?.let { if (input.isEmpty()) input = it } }
    DisposableEffect(chatId) {
        AudioPlayer.onStart = { id -> Repo.markPlayed(id) }
        AudioPlayer.next = { id -> Repo.dao.msg(id)?.let { cur -> Repo.dao.nextVoice(chatId, cur.ts) }?.let { it.id to it.localPath!! } }
        ua.dvoie.chat.media.RoundPlayer.next = { id ->
            Repo.dao.msg(id)?.let { cur -> Repo.dao.nextRound(chatId, cur.ts) }?.let { n ->
                if (!n.fromMe) Repo.markPlayed(n.id)
                Triple(n.id, n.localPath!!, if (n.fromMe) L("Ви") else (chat?.peerName ?: L("Кружечок")))
            }
        }
        Repo.activeChat = chatId
        Notifier.cancel(ctx, chatId)
        onDispose {
            if (Repo.activeChat == chatId) Repo.activeChat = null
            // посеред редагування в полі — текст старого повідомлення; чернетка — те, що було до нього
            val draft = if (editing != null) preEdit ?: "" else input
            Repo.scope.launch { Repo.saveDraft(chatId, draft) }
        }
    }
    // Перше непрочитане: чат відкривається саме на ньому, з розділювачем «Непрочитані повідомлення».
    var unreadAnchor by remember { mutableStateOf<String?>(null) }
    var anchorReady by remember { mutableStateOf(false) }
    var initialDone by remember { mutableStateOf(false) }
    var newWhileAway by remember { mutableIntStateOf(0) }
    var highlightId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        unreadAnchor = Repo.dao.firstUnseen(chatId)?.id
        anchorReady = true
    }
    val activityMap by Repo.activity.collectAsState()
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    val ch = chat
    val peerTyping = now - (typingMap[chatId] ?: 0) < 6000
    val peerBusy = activityMap[chatId]?.takeIf { now - it.second < 6000 }?.first ?: if (peerTyping) "text" else null
    val typingOffset = if (peerBusy != null) 1 else 0
    val pr = ch?.let { presence[it.peerUid] }
    val showDown by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }

    LaunchedEffect(anchorReady, msgs.isNotEmpty()) {
        if (!anchorReady || initialDone || msgs.isEmpty()) return@LaunchedEffect
        val idx = unreadAnchor?.let { a -> msgs.indexOfFirst { it.id == a } } ?: -1
        if (idx > 2) listState.scrollToItem(idx + typingOffset)
        initialDone = true
    }
    // «Прочитано» — лише коли чат справді перед очима: екран увімкнено (RESUMED), немає блокування кодом,
    // і чат прогорнутий донизу, де нові повідомлення. Інакше (заблокований телефон, гортає старе) — не позначаємо.
    val lc = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lc.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(lc) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed = true
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lc.addObserver(obs)
        onDispose { lc.removeObserver(obs); if (Repo.viewing == chatId) Repo.viewing = null }
    }
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 2 } }
    val viewingNow = resumed && atBottom && anchorReady && !ua.dvoie.chat.ui.AppLock.locked.value
    LaunchedEffect(viewingNow) {
        Repo.viewing = if (viewingNow) chatId else if (Repo.viewing == chatId) null else Repo.viewing
        if (viewingNow) Repo.markRead(chatId)
    }
    LaunchedEffect(msgs.firstOrNull()?.id, anchorReady) {
        if (!anchorReady) return@LaunchedEffect
        if (Repo.viewing == chatId) Repo.markRead(chatId)
        val top = msgs.firstOrNull() ?: return@LaunchedEffect
        if (!initialDone) return@LaunchedEffect
        if (listState.firstVisibleItemIndex < 3 || top.fromMe) listState.animateScrollToItem(0)
        else newWhileAway++
    }
    LaunchedEffect(showDown) { if (!showDown) newWhileAway = 0 }

    // Плаваюча дата: з'являється під час прокрутки й ховається, коли зупинились.
    val latestById by rememberUpdatedState(byId)
    // Швидші тапи в чаті: довге натискання ~0,28 с (системне на OnePlus ~0,5 с), подвійний тап чекаємо менше.
    val baseCfg = androidx.compose.ui.platform.LocalViewConfiguration.current
    val fastTaps = remember(baseCfg) {
        object : androidx.compose.ui.platform.ViewConfiguration by baseCfg {
            override val longPressTimeoutMillis: Long get() = 280L
            override val doubleTapTimeoutMillis: Long get() = 220L
        }
    }
    // Лише назва дня (міняється рідко) — інакше весь чат перемальовувався на кожне повідомлення під час гортання.
    val floatingDay by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.maxByOrNull { it.index }?.key?.let { k -> latestById[k as? String]?.ts }?.let { dayLabel(it) }
        }
    }
    var showFloat by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) showFloat = true else { delay(1200); showFloat = false }
    }

    // Наступний кружечок почав грати сам — прокручуємо до нього, якщо його не видно
    val roundNow by ua.dvoie.chat.media.RoundPlayer.state.collectAsState()
    var lastRound by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(roundNow.id) {
        val id = roundNow.id ?: return@LaunchedEffect   // між кружечками стан на мить порожній — не скидаємо попередній
        val prev = lastRound
        lastRound = id
        if (prev == null || id == prev) return@LaunchedEffect
        val idx = msgs.indexOfFirst { it.id == id }
        if (idx < 0) return@LaunchedEffect
        val target = idx + typingOffset
        val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == target }
        if (!visible) listState.animateScrollToItem(target)
    }

    fun jumpTo(id: String) {
        val idx = msgs.indexOfFirst { it.id == id }
        if (idx < 0) { Toast.makeText(ctx, L("Повідомлення недоступне"), Toast.LENGTH_SHORT).show(); return }
        scope.launch {
            // далекий перехід — миттєво (анімація через тисячі повідомлень повільна й вантажить усе підряд)
            if (kotlin.math.abs(idx + typingOffset - listState.firstVisibleItemIndex) > 40) listState.scrollToItem(idx + typingOffset)
            else listState.animateScrollToItem(idx + typingOffset)
            highlightId = id
            delay(1600)
            if (highlightId == id) highlightId = null
        }
    }

    // Попросили відкрити саме це повідомлення (помічник, список медіа).
    // Чекаємо початкового позиціювання, інакше воно відкине чат назад до останнього повідомлення.
    LaunchedEffect(msgs.isNotEmpty(), initialDone, AiJump.pending) {
        val target = AiJump.pending
        if (initialDone && target != null && msgs.any { it.id == target }) { AiJump.pending = null; delay(250); jumpTo(target) }
    }

    var datePick by remember { mutableStateOf(false) }
    val saver = ua.dvoie.chat.media.rememberSaver()
    // Редактор зображення: File (з чату) або Uri (з галереї) — результат надсилається в цей чат
    var editImage by remember { mutableStateOf<Any?>(null) }
    // ✨ помічник ШІ (ai/): панель, текст із фото, коротко про непрочитане — усе через вартового rememberAiGuard
    var ocrFor by remember { mutableStateOf<Msg?>(null) }
    var aiFor by remember { mutableStateOf<Msg?>(null) }
    var remindFor by remember { mutableStateOf<Msg?>(null) }
    remindFor?.let { rm ->
        ScheduleDialog(onDismiss = { remindFor = null }, title = L("Коли нагадати?"), confirm = L("Нагадати")) { at ->
            val who = if (rm.fromMe) L("Ви") else ch?.peerName ?: L("Співрозмовник")
            val body = (rm.text ?: rm.transcript)?.takeIf { rm.type == "text" || rm.transcript != null } ?: ua.dvoie.chat.push.Notifier.preview(rm)
            ua.dvoie.chat.data.Reminders.remindMsg(ctx, chatId, rm.id, at, "$who: ${body.take(300)}")
            Toast.makeText(ctx, L("Нагадаю {0} о {1}", dayLabel(at).lowercase(), timeOf(at)), Toast.LENGTH_SHORT).show()
            remindFor = null
        }
    }
    var summary by remember { mutableStateOf<String?>(null) }
    val aiGuard = rememberAiGuard(chatId)
    fun aiErr(e: Throwable) = Toast.makeText(ctx, e.message ?: L("Помилка ШІ"), Toast.LENGTH_LONG).show()
    ocrFor?.let { pm -> OcrDialog(pm) { ocrFor = null } }
    readInfo?.let { rm -> GroupReadDialog(chatId, rm.ts) { readInfo = null } }
    aiFor?.let { am -> AiMessageSheet(am, ch?.peerName ?: "", onReply = { t -> replyTo = am; editing = null; input = t }) { aiFor = null } }
    summary?.let { s ->
        DvAlertDialog(onDismissRequest = { summary = null }, containerColor = c.card,
            title = { Text(L("✨ Коротко про непрочитане")) },
            text = {
                if (s == "…") Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(L("Читаю…"))
                } else Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Text(s, color = c.text, fontSize = 15.sp, lineHeight = 21.sp) }
            },
            confirmButton = { DvTextButton({ summary = null }) { Text(L("Зрозуміло")) } })
    }

    editImage?.let { src ->
        ImageEditor(src, onCancel = { editImage = null }) { f ->
            editImage = null
            Repo.sendMedia(chatId, android.net.Uri.fromFile(f), "image", replyTo?.id, sendAt = takeArmed()); replyTo = null
        }
    }
    var ttlDlg by remember { mutableStateOf(false) }
    // Заборона скріншотів саме в цьому чаті (поки він відкритий)
    val secureChat = ChatSafety.isSecure(chatId)
    val onceMode = Repo.onceOn.collectAsState().value.contains(chatId)
    androidx.compose.runtime.DisposableEffect(secureChat) {
        val act = ctx as? android.app.Activity
        if (secureChat) act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { act?.let { AppLock.applyWindow(it) } }
    }
    if (ttlDlg) DvAlertDialog(
        onDismissRequest = { ttlDlg = false },
        title = { Text(L("Автовидалення")) },
        text = {
            Column {
                Text(L("Повідомлення зникатимуть в обох через вибраний час після надсилання."), color = c.secondary, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                ChatSafety.ttlOptions.forEach { (ms, label) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        ttlDlg = false; Repo.setChatTtl(chatId, ms)
                    }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(ChatSafety.ttlOf(chatId) == ms, null)
                        Text(label, color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
        },
        confirmButton = { DvTextButton({ ttlDlg = false }) { Text(L("Закрити")) } },
        containerColor = c.card,
    )
    if (datePick) {
        val st = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            })
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { datePick = false },
            confirmButton = {
                DvTextButton({
                    datePick = false
                    val sel = st.selectedDateMillis ?: return@DvTextButton
                    // день у місцевому часі: дата з календаря приходить як північ UTC
                    val cal = java.util.Calendar.getInstance().apply {
                        val u = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                        clear(); set(u.get(java.util.Calendar.YEAR), u.get(java.util.Calendar.MONTH), u.get(java.util.Calendar.DAY_OF_MONTH))
                    }
                    val dayStart = cal.timeInMillis
                    // найстаріше повідомлення цього дня; якщо в той день не писали — найближче пізніше
                    val target = msgs.lastOrNull { it.ts >= dayStart && it.ts < dayStart + 86_400_000L } ?: msgs.lastOrNull { it.ts >= dayStart }
                    if (target != null) jumpTo(target.id)
                    else android.widget.Toast.makeText(ctx, L("Того дня повідомлень не було"), android.widget.Toast.LENGTH_SHORT).show()
                }) { Text(L("Перейти")) }
            },
            dismissButton = { DvTextButton({ datePick = false }) { Text(L("Скасувати")) } },
            colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = c.card),
        ) { androidx.compose.material3.DatePicker(st, showModeToggle = false,
            colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = c.card)) }
    }

    // Картка посилання: підтягуємо, коли в тексті з'являється посилання (можна прибрати хрестиком).
    var linkCard by remember { mutableStateOf<ua.dvoie.chat.data.LinkPreview.Card?>(null) }
    var dismissedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(input) {
        val url = ua.dvoie.chat.data.LinkPreview.firstUrl(input)
        if (url == null || Prefs.lowData.value) { linkCard = null; dismissedUrl = null; return@LaunchedEffect }
        if (url == dismissedUrl || linkCard?.url == url) return@LaunchedEffect
        delay(600)
        linkCard = ua.dvoie.chat.data.LinkPreview.fetch(url)
    }

    fun startEdit(m: Msg) { if (editing == null) preEdit = input; editing = m; replyTo = null; input = m.text ?: "" }
    fun endEdit() { if (editing != null) { input = preEdit ?: ""; preEdit = null; editing = null } }

    fun sendCurrent(silent: Boolean, at0: Long, openAt: Long = 0L, urgent: Boolean = false) {
        val t = input.trim()
        if (t.isEmpty()) return
        val e = editing
        // звичайне «Надіслати» при взведеному «Пізніше» — теж у той час (тост покаже гілка нижче)
        val at = if (at0 == 0L && openAt == 0L && !urgent && e == null && armedAt != 0L) armedAt.also { armedAt = 0L } else at0
        if (e != null) {
            // нічого не змінили — не ставимо «ред.» і не шлемо співрозмовнику зайвий сигнал
            if (t != e.text?.trim()) Repo.edit(e, t)
            endEdit(); linkCard = null; dismissedUrl = null
            return
        } else {
            val card = linkCard?.takeIf { it.url == ua.dvoie.chat.data.LinkPreview.firstUrl(t) }
            AuraPulse.fire(true)
            Repo.sendText(chatId, t, replyTo?.id, preview = card?.toJson(), silent = silent, sendAt = at, openAt = openAt, urgent = urgent)
            if (openAt > 0) Toast.makeText(ctx, L("Капсулу запечатано — відкриється {0}", Capsules.dateLabel(openAt)), Toast.LENGTH_LONG).show()
            else if (at != 0L) laterToast(at)
        }
        input = ""; replyTo = null; editing = null; linkCard = null; dismissedUrl = null
    }

    // Меню чату, вимкнення сповіщень, пошук, очищення.
    var chatMenu by remember { mutableStateOf(false) }
    var soundsDlg by remember { mutableStateOf(false) }
    var locSheet by remember { mutableStateOf(false) }
    var packSheet by remember { mutableStateOf<String?>(null) }
    var muteMenu by remember { mutableStateOf(false) }
    var clearAsk by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var searchQ by remember { mutableStateOf("") }
    var matchIdx by remember { mutableIntStateOf(0) }
    // ✨ Розумний пошук: питання своїми словами (текстом чи голосом) → коротка відповідь + знайдені повідомлення (↑↓ між ними)
    var aiSearch by remember { mutableStateOf(false) }
    val matches = remember(searchQ, msgs, aiSearch) {
        if (aiSearch) return@remember emptyList<String>()
        val q = searchQ.trim().lowercase()
        if (q.length < 2) emptyList() else msgs.filter { it.type == "text" && RichText.plain(it.text ?: "", false).lowercase().contains(q) }.map { it.id }
    }
    LaunchedEffect(matches) { matches.firstOrNull()?.let { jumpTo(it) } }
    var aiAnswer by remember { mutableStateOf<ua.dvoie.chat.ai.Assistant.Turn?>(null) }
    var aiStep by remember { mutableStateOf<String?>(null) }
    var aiOpenAnswer by remember { mutableStateOf(false) }
    val hits = if (aiSearch) aiAnswer?.refs.orEmpty() else matches

    // Дзвінки: спершу дозволи (мікрофон, для відео — камера).
    var pendingVideo by remember { mutableStateOf(false) }
    val callPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) chat?.let { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, it.peerUid, pendingVideo) }
        else Toast.makeText(ctx, L("Для дзвінка потрібен доступ до мікрофона") + if (pendingVideo) L(" і камери") else "", Toast.LENGTH_LONG).show()
    }
    fun startCall(video: Boolean) {
        val peer = chat?.peerUid ?: return
        pendingVideo = video
        val need = buildList { add(Manifest.permission.RECORD_AUDIO); if (video) add(Manifest.permission.CAMERA) }
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, peer, video) else callPerms.launch(need.toTypedArray())
    }

    // Режим виділення кількох повідомлень.
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    var deleteSelected by remember { mutableStateOf(false) }
    // «Переслати»: що саме (одне з меню чи кілька виділених) — показує вибір чату
    var forwardMsgs by remember { mutableStateOf<List<Msg>?>(null) }
    androidx.activity.compose.BackHandler(selecting) { selected.clear() }

    // Повноекранні ефекти для окремих емодзі 🎉 ❤️ 🎆 🔥.
    var effect by remember { mutableStateOf<Effects.Effect?>(null) }
    val playedFx = remember { mutableSetOf<String>() }
    LaunchedEffect(msgs.firstOrNull()?.id) {
        val top = msgs.firstOrNull() ?: return@LaunchedEffect
        if (!playedFx.add(top.id)) return@LaunchedEffect
        // одноразове не видає себе навіть ефектом («з днем народження» → конфеті)
        if (top.type == "text" && !top.once && System.currentTimeMillis() - top.ts < 15_000) {
            Effects.kindFor(top.text)?.let { effect = Effects.Effect(System.nanoTime(), it, top.text!!.trim()) }
        }
    }

    val vc = remember { VideoNoteController(ctx) }
    // Розігріваємо камери заздалегідь — кружечок стартує без затримки
    LaunchedEffect(Unit) { runCatching { vc.prewarm() } }
    DisposableEffect(Unit) { onDispose { vc.release() } }
    LaunchedEffect(vc.active) { while (vc.active) { Repo.activity(chatId, "round"); delay(4000) } }
    // Розгорнута панель шапки: відкривається тапом/свайпом униз по смужці, закривається тапом поза нею
    var expanded by remember(chatId) { mutableStateOf(false) }
    AuroraBackground(Modifier.fillMaxSize(), variant = 1) {
    Box(Modifier.fillMaxSize().then(if (Looks.wall.intValue == 0 && Looks.myWall.intValue == 0) Modifier else Modifier.wallpaper(c))
        // візерунок — у будь-якому стилі, кольором його акценту
        .then(if (Looks.pattern.intValue == 1 && c.look?.aura != true && c.layout == Layout.CLASSIC) Modifier.doodles(c.accent.copy(alpha = if (c.dark) 0.11f else 0.09f)) else Modifier)
        .imePadding()) {
        // Повідомлення прокручуються ПІД шапкою й полем вводу, а ті розмивають їх — справжнє матове скло
        val hz = remember { HazeState() }
        val dens = androidx.compose.ui.platform.LocalDensity.current
        var topH by remember { mutableIntStateOf(0) }
        var botH by remember { mutableIntStateOf(0) }
        val topPad = with(dens) { topH.toDp() }
        val botPad = with(dens) { botH.toDp() }
        // ---- Повідомлення ----
        // «Сяйво»: старші повідомлення (вгорі) згасають у темряву — час як глибина; свіжі внизу — найяскравіші
        val fadeOld = c.look?.aura == true
        Box(Modifier.fillMaxSize().then(if (fadeOld) Modifier.graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.22f), 0.55f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            } else Modifier).hazeSource(hz)) {
            LazyColumn(
                state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                flingBehavior = rememberCalmFling(),
                contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = topPad + 14.dp, bottom = botPad + 8.dp),
            ) {
                if (peerBusy != null) item(key = "typing") {
                    Box(Modifier.animateItem()) { TypingBubble(peerBusy) }
                }
                val lastOutId = msgs.firstOrNull { it.fromMe }?.id
                itemsIndexed(msgs, key = { _, m -> m.id }, contentType = { _, m -> m.type }) { i, m ->
                    val older = msgs.getOrNull(i + 1)
                    val newer = msgs.getOrNull(i - 1)
                    Column(Modifier.animateItem(fadeInSpec = spring(stiffness = 300f), placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f))) {
                        if (older == null) EncryptionNotice()
                        if (older == null || !sameDay(older.ts, m.ts)) DateChip(dayLabel(m.ts))
                        if (m.id == unreadAnchor) UnreadDivider()
                        val tail = newer == null || newer.fromMe != m.fromMe || !sameDay(newer.ts, m.ts) ||
                            newer.ts - m.ts > 5 * 60_000 || newer.sender != m.sender || newer.type == "sys"
                        // «Сяйво»: час — лише перед паузою (≥ 15 хв), у кінці розмови й під моїм останнім (там галочки)
                        val stamp = newer == null || !sameDay(newer.ts, m.ts) || newer.ts - m.ts >= 15 * 60_000 || m.id == lastOutId
                        // «Моменти»: розмова — картки; новий момент після паузи ≥ 30 хв (чи нового дня), угорі — «ВЕЧІР · 20:17»
                        val moments = c.layout == Layout.MOMENTS
                        val momTop = older == null || !sameDay(older.ts, m.ts) || m.ts - older.ts >= 30 * 60_000 || older.type == "sys"
                        val momEnd = newer == null || !sameDay(newer.ts, m.ts) || newer.ts - m.ts >= 30 * 60_000 || newer.type == "sys"
                        val momShape = RoundedCornerShape(if (momTop) 26.dp else 0.dp, if (momTop) 26.dp else 0.dp, if (momEnd) 26.dp else 0.dp, if (momEnd) 26.dp else 0.dp)
                        Column(if (!moments || m.type == "sys") Modifier else Modifier.padding(start = 6.dp, end = 6.dp, bottom = if (momEnd) 10.dp else 0.dp)
                            .clip(momShape).background(c.card)
                            .padding(start = 6.dp, end = 6.dp, top = if (momTop) 12.dp else 0.dp, bottom = if (momEnd) 8.dp else 0.dp)) {
                        if (moments && m.type != "sys" && momTop) Text(momentLabel(m.ts), color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            letterSpacing = 0.3.sp, modifier = Modifier.padding(start = 10.dp, bottom = 2.dp))
                        if (m.type == "sys") SysLine(m.text ?: "") else
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides fastTaps) { Bubble(
                            m = m, reply = m.replyTo?.let { byId[it] },
                            peerName = if (isGroup) memberName(gMembers.firstOrNull { it.uid == m.sender }) else ch?.peerName ?: "", tail = tail, stamp = stamp,
                            groupTop = older == null || older.fromMe != m.fromMe || !sameDay(older.ts, m.ts) || m.ts - older.ts > 5 * 60_000 ||
                                older.sender != m.sender || older.type == "sys",
                            onLong = { menuFor = m },
                            onOpen = {
                                val k = if (it.type == "text" && !it.once) Effects.kindFor(it.text) else null
                                if (it.once) onceView = it
                                else if (k != null) effect = Effects.Effect(System.nanoTime(), k, it.text!!.trim())
                                else if (it.type == "sticker" && it.fileName != null) packSheet = it.fileName
                                else if (it.type == "location" || it.type == "live") nav.navigate("map/${it.id}")
                                else openMedia(ctx, nav, it)
                            },
                            onRetry = { Repo.retry(it) },
                            onSwipeReply = { if (!it.once) { endEdit(); replyTo = it } },
                            onReplyClick = { r -> jumpTo(r) },
                            highlight = highlightId == m.id,
                            selecting = selecting,
                            selected = m.id in selected,
                            onToggleSelect = { if (m.id in selected) selected.remove(m.id) else selected.add(m.id) },
                        ) }
                        }
                    }
                }
            }
            // Плаваюча дата
            if (rawMsgsOrNull != null && msgs.isEmpty() && ch != null) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp).glass(RoundedCornerShape(26.dp), strong = true, depth = 16.dp).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(64.dp).brandFill(CircleShape, c), contentAlignment = Alignment.Center) {
                        Icon(Lu.MessageCircle, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    // без імені: «із Марта» — неправильний відмінок, а ім'я й так у шапці
                    Text(L("Привітайтесь першими"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text)
                    Spacer(Modifier.height(4.dp))
                    Text(if (isGroup) L("Усе, що ви напишете, бачать лише учасники групи.") else L("Усе, що ви напишете, бачите лише ви двоє."), color = c.secondary, fontSize = 13.sp)
                    // Перше слово найважче — один дотик, і розмова почалась
                    val wv = LocalView.current
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(c.accent.copy(alpha = 0.14f))
                            .clickable { Haptic.confirm(wv); Repo.sendText(chatId, "👋", null) }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("👋", fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(L("Помахати"), color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
            // Швидка навігація датами й передзавантаження медіа навколо видимої частини
            DateScrubber(listState, msgs, if (peerBusy != null) 1 else 0, topPad, botPad)
            PrefetchMedia(listState, msgs, ctx)
            val downScale by animateFloatAsState(if (showDown) 1f else 0f, label = "down")
            if (downScale > 0.01f) {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = botPad + 10.dp).scale(downScale)) {
                    Box(
                        Modifier.padding(top = 10.dp).size(44.dp).glass(CircleShape, strong = true, depth = 10.dp)
                            .clickable { scope.launch { listState.animateScrollToItem(0) } },
                        contentAlignment = Alignment.Center
                    ) { Icon(Lu.ChevronDown, L("Вниз"), tint = c.text, modifier = Modifier.size(22.dp)) }
                    if (newWhileAway > 0) {
                        Text(
                            if (newWhileAway > 99) "99+" else newWhileAway.toString(),
                            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopCenter).brandFill(RoundedCornerShape(10.dp), c)
                                .padding(horizontal = 7.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        val edge = Aurora.base(c)
        androidx.compose.runtime.CompositionLocalProvider(LocalHaze provides (if (Aurora.noHaze) null else hz)) {
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { topH = it.height }
                // м'яке згасання стрічки під шапкою
                .then(if (c.look?.aura == true) Modifier.drawBehind {
                    // «Сяйво» (концепт B): чорне затемнення сягає нижче шапки — стрічка не просвічує біля капсули
                    val h = size.height + 64.dp.toPx(); val k = size.height / h
                    drawRect(Brush.verticalGradient(0f to edge, k * 0.8f to edge, k to edge.copy(alpha = 0.8f), 1f to edge.copy(alpha = 0f), endY = h),
                        size = androidx.compose.ui.geometry.Size(size.width, h))
                } else Modifier.background(Brush.verticalGradient(0f to edge, 0.66f to edge.copy(alpha = 0.95f), 0.84f to edge.copy(alpha = 0.6f), 1f to edge.copy(alpha = 0f))))
        ) {
        // ---- Верхня панель ----
        if (selecting) {
            val view = LocalView.current
            Row(
                Modifier.fillMaxWidth().background(c.header).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ selected.clear() }) { Icon(Lu.X, L("Скасувати"), tint = c.onHeader) }
                Text("${selected.size}", color = c.onHeader, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton({
                    val picked = msgs.reversed().filter { it.id in selected && !it.text.isNullOrEmpty() && it.type == "text" && !it.once }
                    // Обидві сторони розмови — підписуємо, хто й коли, інакше вставлене не розібрати
                    val both = picked.any { it.fromMe } && picked.any { !it.fromMe }
                    val text = picked.joinToString("\n\n") { pm ->
                        val body = RichText.plain(pm.text!!, hideSpoilers = false)
                        if (!both) body else "${if (pm.fromMe) "Я" else (ch?.peerName ?: "Співрозмовник")}, ${timeOf(pm.ts)}:\n$body"
                    }
                    if (text.isNotEmpty()) {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", text))
                        Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
                    }
                    Haptic.confirm(view); selected.clear()
                }) { Icon(Lu.Copy, L("Копіювати"), tint = c.onHeader) }
                val savable = msgs.filter { it.id in selected && ua.dvoie.chat.media.SaveToPhone.canSave(it) }
                if (savable.isNotEmpty()) IconButton({ saver(savable); Haptic.confirm(view); selected.clear() }) {
                    Icon(Lu.Download, L("Зберегти на телефон"), tint = c.onHeader)
                }
                val fwdable = msgs.filter { it.id in selected && Repo.canForward(it) }
                if (fwdable.isNotEmpty()) IconButton({ forwardMsgs = fwdable }) { Icon(Lu.Forward, L("Переслати"), tint = c.onHeader) }
                IconButton({ deleteSelected = true }) { Icon(Lu.TrashTwo, L("Видалити"), tint = Color(0xFFFF4D67)) }
            }
        } else if (searching) {
            // Пошук у чаті: ↑↓ між збігами, кожен підсвічується. ✨ — розумний пошук (питання своїми словами).
            fun aiAsk(q: String?, wav: ByteArray?) = aiGuard(AiUse.ASSIST, true) {
                aiStep = L("Шукаю…"); aiAnswer = null; aiOpenAnswer = false
                scope.launch {
                    runCatching { ua.dvoie.chat.ai.Assistant.ask(ctx.applicationContext, chatId, ch?.peerName ?: "", emptyList(), q, wav) { st -> aiStep = st } }
                        .onSuccess { r -> aiAnswer = r; matchIdx = 0; r.refs.firstOrNull()?.let { jumpTo(it) } }
                        .onFailure { aiErr(it) }
                    aiStep = null
                }
            }
            Column(Modifier.fillMaxWidth().background(c.header)) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ searching = false; searchQ = ""; aiSearch = false; aiAnswer = null }) { Icon(Lu.ChevronLeft, L("Закрити пошук"), tint = c.onHeader) }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                BasicTextField(
                    searchQ, { searchQ = it; matchIdx = 0 }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Onest), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (aiSearch && searchQ.isNotBlank()) aiAsk(searchQ.trim(), null) }),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner -> if (searchQ.isEmpty()) Text(if (aiSearch) L("Спитайте: що, де, скільки…") else L("Пошук у чаті"), color = c.secondary, fontSize = 17.sp); inner() }
                )
                if (aiSearch && searchQ.isBlank()) AiMicButton(c.onHeader) { wav -> aiAsk(null, wav) }
                if (hits.isNotEmpty() || (!aiSearch && searchQ.isNotBlank())) Text(if (hits.isEmpty()) "0" else "${matchIdx + 1}/${hits.size}", color = c.secondary, fontSize = 13.sp)
                if (!aiSearch || hits.isNotEmpty()) {
                    IconButton({ if (hits.isNotEmpty()) { matchIdx = (matchIdx + 1) % hits.size; jumpTo(hits[matchIdx]) } }) {
                        Icon(Lu.ChevronUp, L("Раніше"), tint = c.onHeader)
                    }
                    IconButton({ if (hits.isNotEmpty()) { matchIdx = (matchIdx - 1 + hits.size) % hits.size; jumpTo(hits[matchIdx]) } }) {
                        Icon(Lu.ChevronDown, L("Пізніше"), tint = c.onHeader)
                    }
                }
                // перемикач розумного пошуку
                Box(Modifier.size(40.dp).clip(CircleShape).background(if (aiSearch) c.accent.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { aiSearch = !aiSearch; aiAnswer = null; matchIdx = 0 }, contentAlignment = Alignment.Center) {
                    AiSpark(Modifier.size(20.dp))
                }
            }
            if (aiSearch && (aiStep != null || aiAnswer != null)) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                aiStep?.let { st ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = c.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp)); Text(st, color = c.secondary, fontSize = 14.sp)
                    }
                }
                aiAnswer?.let { r ->
                    AiLabel(L("Відповідь"), c.secondary)
                    Text(r.text, color = c.text, fontSize = 15.sp, lineHeight = 20.sp, maxLines = if (aiOpenAnswer) 30 else 4,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { aiOpenAnswer = !aiOpenAnswer })
                    if (r.refs.isNotEmpty()) Text(L("Знайдено: {0} · гортайте ↑↓", r.refs.size), color = c.accent, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
                    if (aiOpenAnswer) AiReportLink("chat", r.text, c.secondary)
                }
            }
            }
        } else {
            // ---- Шапка «Аврора»: вузька скляна смужка; тап по шалочці — панель плавно випадає ----
            androidx.activity.compose.BackHandler(expanded) { expanded = false }
            var hearts by remember { mutableIntStateOf(0) }
            val bscope = rememberCoroutineScope()
            val hv = LocalView.current
            val tapper = remember(chatId) {
                BuzzTapper(onOpen = { Haptic.tick(hv); expanded = !expanded },
                    onSend = { g -> Repo.sendBuzz(chatId, g) },
                    onFeel = { hearts++; Haptic.tick(hv) }, instant = true)
            }
            val got = Buzz.incoming[chatId]
            LaunchedEffect(got) { if (got != null) repeat(6) { hearts++; delay(140) } }
            val online = pr?.online == true
            val fd = floatingDay
            // «Сяйво»: окрема кругла «назад» зліва, по центру — компактна капсула: аватар у неоновому кільці, ім'я, статус під ним
            val auraHead = c.look?.aura == true
            val lay = c.layout
            val stFs = if (auraHead) 11.5.sp else 13.sp
            @Composable fun Status(k: String) {
                when {
                    k.startsWith("d:") -> Text(k.drop(2).lowercase(), color = c.text.copy(alpha = 0.8f), fontSize = stFs, maxLines = 1)
                    k.startsWith("b:") -> TypingDots(if (auraHead || lay != Layout.CLASSIC) c.online else if (c.look == null && c.dark) Color(0xFF5FF3EC) else c.accent,
                        (if (isGroup) memberName(gMembers.firstOrNull { it.uid == typingWho[chatId] }) + " " else "") + activityLabel(k.drop(2)), stFs)
                    k == "g" -> Text(L("учасників: {0}", gMembers.size), color = c.secondary, fontSize = stFs, maxLines = 1)
                    pr != null -> Text(lastSeenText(online, pr.lastSeen),
                        color = if (online) c.online else c.secondary, fontSize = stFs, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else -> Spacer(Modifier.width(1.dp))
                }
            }
            val stKey = when { showFloat && fd != null -> "d:" + fd; peerBusy != null -> "b:" + peerBusy; isGroup -> "g"; pr != null -> "s"; else -> "" }
            val tapHead = Modifier.pointerInput(chatId) { detectTapGestures(onTap = {
                if (isGroup) { Haptic.tick(hv); expanded = !expanded } else bscope.launch { tapper.tap() }
            }) }
            if (lay == Layout.THUMB) Spacer(Modifier.fillMaxWidth().background(c.bg).statusBarsPadding().height(4.dp))   // шапка — у пульті внизу
            else if (lay == Layout.PEOPLE) {
                // «Люди»: розмова — простір людини: велике ім'я, сяйво її кольору, дзвінки під рукою
                val ag = avatarGradient(if (isGroup) chatId else ch?.peerUid ?: chatId)
                val display = LocalDisplayFont.current
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0.75f to c.bg, 1f to c.bg.copy(alpha = 0f))).drawBehind {
                    drawRect(Brush.radialGradient(listOf(ag.last().copy(alpha = 0.42f), ag.first().copy(alpha = 0.14f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.8f, 0f), radius = size.width * 0.95f))
                }.statusBarsPadding().padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HeadCircle(Lu.ChevronLeft, L("Назад")) { nav.back() }
                        Spacer(Modifier.weight(1f))
                        if (!isGroup) {
                            HeadCircle(Lu.Video, L("Відеодзвінок")) { startCall(true) }
                            Spacer(Modifier.width(8.dp))
                            HeadCircle(Lu.Phone, L("Дзвінок")) { startCall(false) }
                            Spacer(Modifier.width(8.dp))
                        }
                        HeadCircle(Lu.EllipsisVertical, L("Ще")) { Haptic.tick(hv); expanded = !expanded }
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(tapHead) {
                        Column {
                            Text(ch?.peerName ?: "", color = c.text, fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 38.sp, lineHeight = 42.sp,
                                letterSpacing = (-1).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (stKey.isNotEmpty()) androidx.compose.animation.AnimatedContent(stKey,
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "st") { Status(it) }
                        }
                        BuzzHearts(hearts)
                    }
                }
            } else if (lay == Layout.GEMINI) {
                // «Нитка» (Gemini 4 Carbon): шапка з ui/GeminiUi.kt
                Box {
                    GeminiChatHead(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: chatId, isGroup,
                        status = { if (stKey.isNotEmpty()) Status(stKey) }, onBack = { nav.back() }, onCall = { startCall(it) },
                        onMore = { Haptic.tick(hv); expanded = !expanded },
                        onTitleTap = { if (isGroup) { Haptic.tick(hv); expanded = !expanded } else bscope.launch { tapper.tap() } })
                    BuzzHearts(hearts)
                }
            } else if (lay == Layout.MOMENTS) {
                // «Моменти»: тихий рядок — назад, людина, дзвінок
                Row(Modifier.fillMaxWidth().background(c.bg).statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeadCircle(Lu.ChevronLeft, L("Назад"), bg = c.inputBar) { nav.back() }
                    Spacer(Modifier.width(10.dp))
                    Row(Modifier.weight(1f).then(tapHead), verticalAlignment = Alignment.CenterVertically) {
                        Box { Avatar(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: "", 40.dp); BuzzHearts(hearts) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ch?.peerName ?: "", color = c.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (stKey.isNotEmpty()) androidx.compose.animation.AnimatedContent(stKey,
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "st") { Status(it) }
                        }
                    }
                    if (!isGroup) { HeadCircle(Lu.Phone, L("Дзвінок"), bg = c.inputBar) { startCall(false) }; Spacer(Modifier.width(8.dp)) }
                    HeadCircle(Lu.EllipsisVertical, L("Ще"), bg = c.inputBar) { Haptic.tick(hv); expanded = !expanded }
                }
            } else
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().padding(horizontal = if (auraHead) 12.dp else 0.dp), contentAlignment = Alignment.Center) {
                if (auraHead) Box(Modifier.align(Alignment.CenterStart).size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.05f))
                    .border(1.dp, Color.White.copy(alpha = 0.09f), CircleShape).dvClickable(pressed = 0.9f) { nav.back() },
                    contentAlignment = Alignment.Center) {
                    Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(21.dp))
                }
                Row(
                    // як у макеті B: пласка напівпрозора капсула з тонким краєм, без скляного об'єму
                    (if (auraHead) Modifier.widthIn(max = 260.dp).height(48.dp).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(24.dp))
                    else Modifier.fillMaxWidth(0.9f).height(42.dp).glass(RoundedCornerShape(21.dp), depth = 14.dp))
                        .pointerInput(Unit) {
                            var acc = 0f
                            detectVerticalDragGestures(onDragStart = { acc = 0f }) { ch, dy ->
                                ch.consume(); acc += dy
                                if (acc > 16.dp.toPx() && !expanded) { expanded = true; Haptic.tick(hv) }
                                else if (acc < -16.dp.toPx() && expanded) expanded = false
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!auraHead) Box(Modifier.size(42.dp).clip(CircleShape).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                        Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(21.dp))
                    }
                    Row(
                        (if (auraHead) Modifier.padding(start = 6.dp, end = 18.dp) else Modifier.weight(1f)).fillMaxHeight()
                            .pointerInput(chatId) { detectTapGestures(onTap = {
                                if (isGroup) { Haptic.tick(hv); expanded = !expanded } else bscope.launch { tapper.tap() }
                            }) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            val av = if (auraHead) 37.dp else 32.dp
                            Box(Modifier.size(av).clip(CircleShape)
                                .then(if (c.neon || auraHead) Modifier.border(2.dp, Brush.sweepGradient(c.outGradient + c.outGradient.first()), CircleShape)
                                    else Modifier.border(2.dp, if (online) c.online else Color.Transparent, CircleShape)).padding(2.5.dp)) {
                                Avatar(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: "", av - 5.dp)
                            }
                            BuzzHearts(hearts)
                        }
                        Spacer(Modifier.width(9.dp))
                        if (auraHead) Column(Modifier.widthIn(max = 170.dp), verticalArrangement = Arrangement.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ch?.peerName ?: "", color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.5.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                val ttlMs = ChatSafety.ttlOf(chatId)
                                if (ttlMs > 0) Icon(Lu.Timer, L("Автовидалення"), tint = c.accent, modifier = Modifier.padding(start = 5.dp).size(12.dp))
                                if (ChatSafety.isSecure(chatId)) Icon(Lu.EyeOff, L("Скріншоти заборонено"), tint = c.accent, modifier = Modifier.padding(start = 5.dp).size(12.dp))
                                if (Prefs.isMuted(chatId)) Icon(Lu.BellOff, L("Без звуку"), tint = c.secondary, modifier = Modifier.padding(start = 5.dp).size(12.dp))
                            }
                            if (stKey.isNotEmpty()) androidx.compose.animation.AnimatedContent(stKey,
                                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "st") { Status(it) }
                        } else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(ch?.peerName ?: "", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // значки безпеки чату: автовидалення й заборона скріншотів
                        val ttlMs = ChatSafety.ttlOf(chatId)
                        if (ttlMs > 0) Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lu.Timer, L("Автовидалення"), tint = c.accent, modifier = Modifier.size(13.dp))
                            Text(ChatSafety.short(ttlMs), color = c.accent, fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp))
                        }
                        if (ChatSafety.isSecure(chatId)) Icon(Lu.EyeOff, L("Скріншоти заборонено"), tint = c.accent,
                            modifier = Modifier.padding(start = 6.dp).size(13.dp))
                        if (stKey.isNotEmpty()) Text("  ·  ", color = c.secondary.copy(alpha = 0.6f), fontSize = 12.sp)
                        androidx.compose.animation.AnimatedContent(
                            stKey,
                            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "st",
                            modifier = Modifier.widthIn(max = 170.dp)
                        ) { k -> Status(k) }
                        if (Prefs.isMuted(chatId)) Icon(Lu.BellOff, L("Без звуку"), tint = c.secondary, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                        }
                        // тонкий індикатор «розгорнути» — всередині смужки, щоб не зіштовхувався зі стрічкою
                        if (!auraHead) {
                        Spacer(Modifier.width(8.dp))
                        val rot by animateFloatAsState(if (expanded) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "chev")
                        Icon(Lu.ChevronDown, if (expanded) L("Згорнути") else L("Розгорнути"), tint = c.text.copy(alpha = 0.45f),
                            modifier = Modifier.padding(end = 14.dp).size(16.dp).rotate(rot))
                        }
                    }
                }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        // Заблокований співрозмовник — плашка з «Розблокувати»
        if (ua.dvoie.chat.data.Blocks.isBlocked(ch?.peerUid)) Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), depth = 8.dp)
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Ви заблокували цю людину — її повідомлення й дзвінки не приходять"), color = c.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            DvTextButton({ ch?.peerUid?.let { ua.dvoie.chat.data.Blocks.set(it, false) } }) { Text(L("Розблокувати")) }
        }
        // Немає інтернету — тонка плашка: писати можна, усе надішлеться само, щойно з'явиться зв'язок
        val netOn by ua.dvoie.chat.data.Net.online.collectAsState()
        androidx.compose.animation.AnimatedVisibility(!netOn,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), depth = 8.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.WifiOff, null, tint = c.secondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(L("Немає мережі — пишіть, надішлемо самі, щойно з'явиться зв'язок"), color = c.secondary, fontSize = 13.sp, lineHeight = 16.sp)
            }
        }
        // Є ненадіслані («!») — одна плашка на весь чат: видно, навіть якщо вони вже прокрутились угору.
        // Без мережі не показуємо: там уже плашка «Немає мережі», а повтор усе одно не пройде.
        val failed = remember(msgs) { msgs.filter { it.fromMe && it.status == -1 && !it.deleted } }
        // одне й видно на екрані — під ним уже є «Повторити», плашка лише дублювала б
        val failedVisible by remember(failed) {
            androidx.compose.runtime.derivedStateOf {
                failed.size == 1 && listState.layoutInfo.visibleItemsInfo.any { it.key == failed[0].id }
            }
        }
        androidx.compose.animation.AnimatedVisibility(failed.isNotEmpty() && !failedVisible && netOn && !selecting,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            val fv = LocalView.current
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), depth = 8.dp)
                    .clickable { failed.firstOrNull()?.let { jumpTo(it.id) } }
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.CircleAlert, null, tint = Color(0xFFE53935), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (failed.size == 1) L("Одне повідомлення не надіслано") else L("Не надіслано: {0}", failed.size),
                    color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                DvTextButton({ Haptic.tick(fv); Repo.retryAll(chatId) }) {
                    Text(if (failed.size == 1) L("Повторити") else L("Надіслати всі"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // 🎵 / 🎮 Що слухає чи в що грає партнер
        if (!selecting && !isGroup) ua.dvoie.chat.music.ActivityBar(chatId, ch?.peerName ?: "")
        if (!isGroup) ua.dvoie.chat.music.MusicRequestDialog(chatId, ch?.peerName ?: "")
        if (soundsDlg) ChatSoundsDialog(chatId, ch?.peerName ?: "") { soundsDlg = false }
        // 📌 Закріплені: тап — перейти й перемкнути на попереднє, довго або значок — список усіх.
        // Хрестика на панелі немає навмисно: відкріплення діє в обох, тому лише зі списку й з підтвердженням.
        val pinIds = Prefs.pinList(chatId).filter { byId[it] != null }
        var pinIdx by remember(chatId) { androidx.compose.runtime.mutableIntStateOf(Int.MAX_VALUE) }
        var pinSheet by remember { mutableStateOf(false) }
        AnimatedVisibility(pinIds.isNotEmpty() && !selecting,
            enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f), expandFrom = Alignment.Top) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) + fadeOut(tween(120))) {
            if (pinIds.isEmpty()) return@AnimatedVisibility
            val pi = pinIdx.coerceIn(0, pinIds.size - 1)
            val pinned = byId[pinIds[pi]] ?: return@AnimatedVisibility
            val pv = LocalView.current
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp), depth = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .combinedClickable(
                        onClick = { Haptic.tick(pv); jumpTo(pinned.id); pinIdx = if (pi == 0) pinIds.size - 1 else pi - 1 },
                        onLongClick = { Haptic.long(pv); pinSheet = true },
                    )
                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val segs = pinIds.size.coerceAtMost(4)
                val cur = if (pinIds.size <= 4) pi else (pi * segs / pinIds.size)
                Column(Modifier.width(3.dp).height(34.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(segs) { k ->
                        val on by animateFloatAsState(if (k == cur) 1f else 0.25f, tween(200), label = "seg")
                        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(c.accent.copy(alpha = on)))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (pinIds.size > 1) L("Закріплене {0} з {1}", pi + 1, pinIds.size) else L("Закріплене повідомлення"),
                        color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    androidx.compose.animation.AnimatedContent(pinned, label = "pinTxt",
                        contentKey = { it.id },
                        transitionSpec = {
                            (androidx.compose.animation.slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(220))) togetherWith
                                (androidx.compose.animation.slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(150)))
                        }) { m ->
                        Text(Notifier.preview(m), color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton({ Haptic.tick(pv); pinSheet = true }, Modifier.size(40.dp)) {
                    Icon(Lu.Pin, L("Усі закріплені"), tint = c.secondary, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (pinSheet) PinnedSheet(pinIds.reversed().mapNotNull { byId[it] }, onDismiss = { pinSheet = false },
            onOpen = { id -> pinSheet = false; jumpTo(id); pinIdx = pinIds.indexOf(id) },
            onUnpin = { id -> Repo.pin(chatId, id, false); if (pinIds.size <= 1) pinSheet = false },
            onUnpinAll = { pinSheet = false; Repo.pin(chatId, null) })
        MiniPlayer { if (it != chatId) nav.navigate("chat/$it") }
        if (ch?.keyChanged == true) {
            Row(
                Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF1CC))
                    .clickable { nav.navigate("peer/$chatId") }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.TriangleAlert, null, tint = Color(0xFF9A6B00))
                Spacer(Modifier.width(10.dp))
                Text(L("Ключ шифрування співрозмовника змінився. Натисніть, щоб звірити код безпеки."),
                    color = Color(0xFF5C4300), fontSize = 13.sp)
            }
        }

        }
        VideoNoteOverlay(vc, onSend = {
            SoundFx.recStop()
            vc.finish(true) { f, dur -> if (f != null) { Repo.sendRound(chatId, f.nameWithoutExtension, f, dur, replyTo?.id, sendAt = takeArmed()); replyTo = null } }
        })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { botH = it.height }
                .background(Brush.verticalGradient(listOf(edge.copy(alpha = 0f), edge.copy(alpha = 0.6f), edge.copy(alpha = 0.92f))))
        ) {
        // ---- Картка посилання перед відправкою ----
        val card = linkCard
        if (card != null && editing == null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp)
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Link, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.site, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(card.title, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ dismissedUrl = card.url; linkCard = null }) { Icon(Lu.X, L("Без картки"), tint = c.secondary) }
            }
        }

        // ---- Одноразовий режим: усе, що надсилаю, відкривається один раз і стирається в обох ----
        androidx.compose.animation.AnimatedVisibility(onceMode && !selecting,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp)
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("Одноразовий режим"), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(L("Усе, що надішлете, відкриється один раз і зітреться в обох"), color = c.secondary, fontSize = 12.sp, maxLines = 2)
                }
                IconButton({ Repo.setOnce(chatId, false) }) { Icon(Lu.X, L("Вимкнути одноразові"), tint = c.secondary) }
            }
        }
        // ---- «Пізніше» взведено: видно, коли піде наступне, і можна передумати ----
        androidx.compose.animation.AnimatedVisibility(armedAt != 0L && !selecting,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            val shownAt = armedAt
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp)
                    .clickable { laterMedia = null; laterOpen = true }   // тап — змінити час
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Clock, null, tint = c.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        L("Наступне піде ") + if (shownAt == -1L) L("коли {0} буде в мережі", ch?.peerName ?: L("співрозмовник"))
                            else L("{0} о {1}", dayLabel(shownAt).lowercase(), timeOf(shownAt)),
                        color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(L("Текст, голосове, кружечок, фото чи файл"), color = c.secondary, fontSize = 12.sp, maxLines = 1)
                }
                IconButton({ armedAt = 0L }) { Icon(Lu.X, L("Скасувати «пізніше»"), tint = c.secondary) }
            }
        }
        val laterView = LocalView.current
        if (laterOpen) LaterSheet(ch?.peerName ?: "", onDismiss = { laterOpen = false; laterMedia = null }) { at ->
            laterOpen = false
            Haptic.confirm(laterView)
            val media = laterMedia
            laterMedia = null
            if (media != null) {
                media.forEach { u ->
                    val mime = ctx.contentResolver.getType(u) ?: ""
                    Repo.sendMedia(chatId, u, if (mime.startsWith("video/")) "video" else "image", replyTo?.id, sendAt = at)
                }
                replyTo = null
                laterToast(at)
            } else armedAt = at
        }

        // ---- Поле вводу ----
        val unreadCount = remember(unreadAnchor, msgs.size) { unreadAnchor?.let { a -> msgs.indexOfFirst { it.id == a } + 1 } ?: 0 }
        fun askSummary() = aiGuard(AiUse.SUMMARY, true) {
            summary = "…"
            scope.launch {
                runCatching { ua.dvoie.chat.ai.Gemini.summarize(ctx, msgs.take(unreadCount.coerceAtLeast(20)).filter { !it.once && it.openAt <= System.currentTimeMillis() }, ch?.peerName ?: "") }
                    .onSuccess { summary = it }.onFailure { summary = null; aiErr(it) }
            }
        }

        if (isGroup) ch?.let { GroupBanners(nav, it) }
        // Згадки: набрали «@…» у кінці — підказки з учасників
        if (isGroup && ch != null && ua.dvoie.chat.data.Groups.active(ch)) {
            val q = remember(input) { Mentions.query(input) }
            if (q != null) MentionBar(remember(q, ch.members) { Mentions.candidates(ua.dvoie.chat.data.Groups.members(ch), Repo.uid, q) }) { p ->
                input = Mentions.insert(input, p.username)
            }
        }
        if (isGroup && ch != null && !ua.dvoie.chat.data.Groups.active(ch)) GroupClosedBar(ch) else
        if (isGroup && ch != null && !ua.dvoie.chat.data.Groups.canWrite(ch, Repo.uid)) GroupReadOnlyBar() else
        InputBar(
            chatId = chatId,
            aiRecent = { msgs.take(20) },
            aiUnread = unreadCount,
            onSmartSearch = { searching = true; aiSearch = true },
            onSummary = { askSummary() },
            onAiJump = { id -> jumpTo(id) },
            text = input,
            onText = { input = it; if (it.isNotEmpty()) Repo.typing(chatId) },
            context = editing ?: replyTo,
            editing = editing != null,
            peerName = ch?.peerName ?: "",
            onCloseContext = { endEdit(); replyTo = null },
            onSend = { sendCurrent(false, 0L) },
            onSendWith = { silent, at, openAt -> sendCurrent(silent, at, openAt) },
            onSendUrgent = { sendCurrent(false, 0L, urgent = true) },
            onPickMedia = { uris ->
                val at = takeArmed()   // кілька фото разом — усі в один час
                uris.forEach { u ->
                    val mime = ctx.contentResolver.getType(u) ?: ""
                    Repo.sendMedia(chatId, u, if (mime.startsWith("video/")) "video" else "image", replyTo?.id, sendAt = at)
                }
                replyTo = null
            },
            onPickFile = { uris ->
                // кілька файлів разом — усі в один час (як фото); забагато за раз — лише перші MAX_FILES
                val at = takeArmed()
                uris.take(MAX_FILES).forEach { u -> Repo.sendMedia(chatId, u, "file", replyTo?.id, sendAt = at) }
                if (uris.size > MAX_FILES) Toast.makeText(ctx, L("Надіслано перші {0} файлів — більше за раз не можна", MAX_FILES), Toast.LENGTH_LONG).show()
                replyTo = null
            },
            onVoice = { id, f, dur, wf -> Repo.sendVoice(chatId, id, f, dur, wf, replyTo?.id, sendAt = takeArmed()); replyTo = null },
            vc = vc,
            onRound = { f, dur -> Repo.sendRound(chatId, f.nameWithoutExtension, f, dur, replyTo?.id, sendAt = takeArmed()); replyTo = null },
            onGif = { g, sticker -> Repo.sendGif(chatId, g.url, g.w, g.h, sticker, replyTo?.id, g.pack, sendAt = takeArmed()); replyTo = null },
            onLater = { laterMedia = null; laterOpen = true },
            onMediaLater = { uris -> laterMedia = uris; laterOpen = true },
            onActivity = { Repo.activity(chatId, it) },
            onLocation = { locSheet = true },
            onEditImage = { editImage = it },
            // «Під пальцем»: шапка розмови — у пульті, над полем вводу
            pultHead = if (c.layout != Layout.THUMB) null else ({
                val display = LocalDisplayFont.current
                val online = pr?.online == true
                Row(Modifier.fillMaxWidth().padding(start = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeadCircle(Lu.ChevronLeft, L("До чатів"), 40.dp, c.inputBar) { nav.back() }
                    Spacer(Modifier.width(10.dp))
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
                        Avatar(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: "", 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ch?.peerName ?: "", color = c.text, fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            when {
                                peerBusy != null -> TypingDots(c.accent, activityLabel(peerBusy), 12.5.sp)
                                isGroup -> Text(L("учасників: {0}", gMembers.size), color = c.secondary, fontSize = 12.5.sp, maxLines = 1)
                                pr != null -> Text(lastSeenText(online, pr.lastSeen), color = if (online) c.accent else c.secondary, fontSize = 12.5.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (!isGroup) { Spacer(Modifier.width(8.dp)); HeadCircle(Lu.Phone, L("Дзвінок"), 40.dp, c.inputBar) { startCall(false) } }
                    Spacer(Modifier.width(8.dp))
                    HeadCircle(Lu.Ellipsis, L("Ще"), 40.dp, c.inputBar) { expanded = !expanded }
                }
            }),
        )
        }
        }
    }

    // ---- Розгорнута шапка — поверх усього чату: рівне затемнення всього екрана, панель випадає згори ----
    run {
        val hv = LocalView.current
        val online = pr?.online == true
        val scrimA by animateFloatAsState(if (expanded) 1f else 0f, tween(180), label = "hscrim")
        if (scrimA > 0.01f) Box(
            // смужка лишається над затемненням: тап по ній — закрити, 3+ тапи — «дотик»
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 50.dp).background(Color(0xFF0B0820).copy(alpha = 0.36f * scrimA))
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); expanded = false } }
        )
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 54.dp)) {
                AnimatedVisibility(
                    expanded,
                    enter = expandVertically(spring(dampingRatio = 0.78f, stiffness = 380f), expandFrom = Alignment.Top) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(200), shrinkTowards = Alignment.Top) + fadeOut(tween(140)),
                ) {
                    Column(
                        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp).fillMaxWidth()
                            .pointerInput(Unit) {
                                var acc = 0f
                                detectVerticalDragGestures(onDragStart = { acc = 0f }) { ch, dy ->
                                    acc += dy
                                    if (acc < -24.dp.toPx() && expanded) { ch.consume(); expanded = false }
                                }
                            }
                            .glass(RoundedCornerShape(28.dp), strong = true, depth = 28.dp, opaque = true)
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp)).clickable { expanded = false; nav.navigate(if (isGroup) "group/$chatId" else "peer/$chatId") }) {
                            Box(Modifier.size(64.dp).clip(CircleShape).border(2.dp, if (online) c.online else Aurora.glassLine(c), CircleShape).padding(3.dp)) {
                                Avatar(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: "", 58.dp)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ch?.peerName ?: "", color = c.text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                when {
                                    isGroup && peerBusy == null -> Text(L("учасників: {0}", gMembers.size), color = c.secondary, fontSize = 13.sp)
                                    peerBusy != null -> TypingDots(c.accent, activityLabel(peerBusy))
                                    pr != null -> Text(lastSeenText(pr.online, pr.lastSeen),
                                        color = if (online) c.online else c.secondary, fontSize = 13.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val muted = Prefs.isMuted(chatId)
                            if (isGroup) {
                                HeaderAction(Lu.Users, L("Учасники"), primary = true) { expanded = false; nav.navigate("group/$chatId") }
                            } else {
                                HeaderAction(Lu.Phone, L("Дзвінок"), primary = true) { expanded = false; startCall(false) }
                                HeaderAction(Lu.Video, L("Відео")) { expanded = false; startCall(true) }
                            }
                            HeaderAction(Lu.Search, L("Пошук")) { expanded = false; searching = true }
                            HeaderAction(Lu.BellOff, if (muted) L("Увімкнути") else L("Тихо"), primary = muted) {
                                if (muted) Prefs.setMute(chatId, 0) else muteMenu = true
                            }
                            Box {
                                HeaderAction(Lu.Ellipsis, L("Ще")) { chatMenu = true }
                        DropdownMenu(chatMenu, { chatMenu = false }, containerColor = c.card) {
                            DropdownMenuItem(text = { Text(if (onceMode) L("Вимкнути одноразові") else L("Одноразові повідомлення")) },
                                leadingIcon = { Icon(Lu.Flame, null, tint = c.accent) },
                                onClick = {
                                    chatMenu = false; expanded = false
                                    if (onceMode) Repo.setOnce(chatId, false)
                                    // старі версії показали б одноразове як звичайне — вмикаємо, лише якщо всі вже вміють
                                    else scope.launch {
                                        val old = Repo.onceBlockers(chatId)
                                        when {
                                            old == null -> Toast.makeText(ctx, L("Немає зв'язку — спробуйте ще раз"), Toast.LENGTH_SHORT).show()
                                            old.isEmpty() -> Repo.setOnce(chatId, true)
                                            else -> Toast.makeText(ctx, L("{0}: стара версія Dvoie, одноразові там не відкриються. Попросіть оновитися", old.joinToString(", ")), Toast.LENGTH_LONG).show()
                                        }
                                    }
                                })
                            if (!isGroup) DropdownMenuItem(text = { Text(L("Автовидалення") + ChatSafety.ttlOf(chatId).let { if (it > 0) ": " + ChatSafety.label(it) else "" }) },
                                leadingIcon = { Icon(Lu.Timer, null, tint = c.accent) },
                                onClick = { chatMenu = false; expanded = false; ttlDlg = true })
                            if (!isGroup) DropdownMenuItem(text = { Text(if (secureChat) L("Дозволити скріншоти") else L("Заборонити скріншоти")) },
                                leadingIcon = { Icon(Lu.EyeOff, null, tint = c.accent) },
                                onClick = {
                                    chatMenu = false; expanded = false
                                    Repo.setChatSecure(chatId, !secureChat)
                                    android.widget.Toast.makeText(ctx, if (secureChat) L("Скріншоти в чаті дозволено") else L("Скріншоти в чаті заборонено для обох"), android.widget.Toast.LENGTH_SHORT).show()
                                })
                            if (!isGroup) DropdownMenuItem(text = { Text(if (ChatSafety.noAiMine[chatId] == true) L("Дозволити ШІ для моїх повідомлень") else L("Заборонити ШІ для моїх повідомлень")) },
                                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, null, tint = c.accent) },
                                onClick = {
                                    chatMenu = false; expanded = false
                                    val on = ChatSafety.noAiMine[chatId] != true
                                    Repo.setNoAi(chatId, on)
                                    Toast.makeText(ctx, if (on) L("{0} не зможе обробляти ваші повідомлення через ШІ", ch?.peerName ?: L("Співрозмовник")) else L("ШІ для ваших повідомлень дозволено"), Toast.LENGTH_LONG).show()
                                })
                            DropdownMenuItem(text = { Text(L("Перейти до дати")) }, leadingIcon = { Icon(Lu.CalendarSearch, null, tint = c.accent) },
                                onClick = { chatMenu = false; expanded = false; datePick = true })
                            if (!isGroup) DropdownMenuItem(text = { Text(L("Спільні нотатки")) }, leadingIcon = { Icon(Lu.NotebookPen, null, tint = c.accent) },
                                onClick = { chatMenu = false; expanded = false; nav.navigate("notes") })
                            if (!isGroup && ua.dvoie.chat.music.Music.peerSharing[chatId] != true) DropdownMenuItem(
                                text = { Text(L("Попросити ділитися музикою")) },
                                leadingIcon = { Icon(Lu.MusicTwo, null, tint = c.accent) },
                                onClick = {
                                    chatMenu = false; expanded = false
                                    ua.dvoie.chat.music.Music.requestFromPeer(chatId)
                                    android.widget.Toast.makeText(ctx, L("Запит надіслано"), android.widget.Toast.LENGTH_SHORT).show()
                                })
                            DropdownMenuItem(text = { Text(L("Звуки для {0}", ch?.peerName ?: L("чату"))) },
                                leadingIcon = { Icon(Lu.BellRing, null, tint = c.accent) },
                                onClick = { chatMenu = false; expanded = false; soundsDlg = true })
                            DropdownMenuItem(text = { Text(L("Додати на робочий стіл")) },
                                leadingIcon = { Icon(Lu.HousePlus, null, tint = c.accent) },
                                onClick = { chatMenu = false; expanded = false; scope.launch { Shortcuts.pin(ctx, chatId) } })
                            DropdownMenuItem(text = { Text(if (isGroup) L("Про групу") else L("Шифрування і код безпеки")) }, leadingIcon = { Icon(if (isGroup) Lu.Users else Lu.Lock, null, tint = if (ch?.verified == true) c.online else c.accent) },
                                onClick = { chatMenu = false; expanded = false; nav.navigate(if (isGroup) "group/$chatId" else "peer/$chatId") })
                            DropdownMenuItem(text = { Text(L("Очистити історію"), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Lu.TrashTwo, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { chatMenu = false; expanded = false; clearAsk = true })
                        }

                            }
                        }
                    }
                }
        }
    }

    EffectOverlay(effect) { effect = null }
    }

    if (locSheet) ua.dvoie.chat.geo.LocationSheet(chatId) { locSheet = false }
    packSheet?.let { name ->
        PackSheet(name, onDismiss = { packSheet = null }) { g -> Repo.sendGif(chatId, g.url, g.w, g.h, true, replyTo?.id, g.pack, sendAt = takeArmed()); replyTo = null }
    }
    if (muteMenu) {
        DvAlertDialog(
            onDismissRequest = { muteMenu = false }, containerColor = c.card,
            title = { Text(L("Вимкнути сповіщення")) },
            text = {
                Column {
                    listOf(L("На 1 годину") to 3_600_000L, L("На 8 годин") to 8 * 3_600_000L, L("На 2 дні") to 2 * 86_400_000L, L("Назавжди") to -1L).forEach { (l, d) ->
                        Text(l, color = c.text, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            Prefs.setMute(chatId, if (d < 0) Long.MAX_VALUE else System.currentTimeMillis() + d); muteMenu = false
                            Toast.makeText(ctx, L("Сповіщення вимкнено ") + l.lowercase(), Toast.LENGTH_SHORT).show()
                        }.padding(vertical = 12.dp, horizontal = 4.dp))
                    }
                }
            },
            confirmButton = {}, dismissButton = { DvTextButton({ muteMenu = false }) { Text(L("Скасувати")) } }
        )
    }
    if (clearAsk) {
        var both by remember { mutableStateOf(false) }
        DvAlertDialog(
            onDismissRequest = { clearAsk = false }, containerColor = c.card,
            title = { Text(L("Очистити історію?")) },
            text = {
                Column {
                    Text(L("Усі повідомлення й медіа цього чату буде видалено з телефона."), color = c.secondary, fontSize = 14.sp)
                    Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(both, { both = it }); Text(L("Також для {0}", ch?.peerName ?: L("співрозмовника")))
                    }
                }
            },
            confirmButton = { DvTextButton({ Repo.clearHistory(chatId, both); clearAsk = false }) { Text(L("Очистити"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { DvTextButton({ clearAsk = false }) { Text(L("Скасувати")) } }
        )
    }

    forwardMsgs?.let { list ->
        ForwardDialog(chatId, list.size, onDismiss = { forwardMsgs = null }) { target ->
            Repo.forward(list, listOf(target))
            forwardMsgs = null; selected.clear()
            if (target == chatId) Toast.makeText(ctx, L("Переслано"), Toast.LENGTH_SHORT).show()
            else nav.navigate("chat/$target") { popUpTo("chats"); launchSingleTop = true }
        }
    }
    if (deleteSelected) {
        var both by remember { mutableStateOf(true) }
        DvAlertDialog(
            onDismissRequest = { deleteSelected = false },
            containerColor = c.card,
            title = { Text(L("Видалити {0} повідомл.?", selected.size)) },
            text = {
                Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it })
                    Text(L("Також видалити для {0}", ch?.peerName ?: L("співрозмовника")))
                }
            },
            confirmButton = {
                DvTextButton({
                    msgs.filter { it.id in selected }.forEach { Repo.delete(it, both) }
                    selected.clear(); deleteSelected = false
                }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { DvTextButton({ deleteSelected = false }) { Text(L("Скасувати")) } }
        )
    }

    menuFor?.let { m ->
        DvSheet(onDismissRequest = { menuFor = null }, containerColor = c.card) {
            MenuPreview(m)
            if (m.fromMe && m.status >= 1) {
                val readLine = if (m.status == 3 && m.readAt > 0) L("✓✓  Прочитано ") + (if (sameDay(m.readAt, System.currentTimeMillis())) L("о ") + timeOf(m.readAt) else dayLabel(m.readAt).lowercase() + L(" о ") + timeOf(m.readAt))
                    else if (m.status == 3) L("✓✓  Прочитано") else if (m.status == 2) L("✓✓  Доставлено, ще не прочитано") else L("✓  Надіслано о ") + timeOf(m.ts)
                Text(readLine, color = if (m.status == 3) c.accent else c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp))
            }
            // Реакції: недавні першими, стрічка гортається, ➕ — будь-який емодзі
            val rctx = LocalContext.current
            val rPrefs = remember { rctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
            val recent = remember { rPrefs.getString("recentReactions", "")!!.split(" ").filter { it.isNotBlank() } }
            val list = remember { (recent + REACTIONS).distinct() }
            var allEmoji by remember { mutableStateOf(false) }
            fun pick(e: String) {
                rPrefs.edit().putString("recentReactions", (listOf(e) + recent.filter { it != e }).take(8).joinToString(" ")).apply()
                Repo.react(m, e); menuFor = null
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .then(if (c.neon) Modifier.clip(RoundedCornerShape(30.dp)).background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Brush.horizontalGradient(c.outGradient.map { it.copy(alpha = 0.45f) }), RoundedCornerShape(30.dp))
                    else Modifier.clip(RoundedCornerShape(30.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    .padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Своя печатка — першою: один дотик ставить (або знімає) її на повідомлення
                val sealView = LocalView.current
                val sealImg = remember(Seal.version.intValue) { Seal.preview(rctx) }
                if (sealImg != null) androidx.compose.foundation.Image(sealImg, L("Поставити печатку"),
                    Modifier.padding(end = 2.dp).size(42.dp).clip(CircleShape)
                        .background(if (m.sealMine != null) c.accent.copy(alpha = 0.25f) else Color.Transparent)
                        .clickable { Haptic.long(sealView); Repo.seal(m); menuFor = null }.padding(4.dp))
                androidx.compose.foundation.lazy.LazyRow(Modifier.weight(1f)) {
                    items(list.size) { k ->
                        val e = list[k]
                        Text(
                            e, fontSize = 28.sp,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (m.reactionMine == e) c.accent.copy(alpha = 0.25f) else Color.Transparent)
                                .clickable { pick(e) }.padding(5.dp)
                        )
                    }
                }
                Box(Modifier.size(40.dp).glass(CircleShape, strong = true, depth = 8.dp).clickable { allEmoji = !allEmoji }, contentAlignment = Alignment.Center) {
                    Icon(if (allEmoji) Lu.X else Lu.Plus, L("Усі емодзі"), tint = c.accent)
                }
            }
            if (allEmoji) AndroidView(
                factory = { vc -> EmojiPickerView(vc).apply { emojiGridColumns = 8; setOnEmojiPickedListener { pick(it.emoji) } } },
                modifier = Modifier.fillMaxWidth().height(320.dp).padding(horizontal = 8.dp, vertical = 6.dp)
            )
            Spacer(Modifier.height(10.dp))
            if (m.fromMe && m.status == 0 && m.sendAt != 0L) {
                Text(
                    if (m.sendAt == -1L) L("⏰  Надішлеться, коли {0} буде в мережі", ch?.peerName ?: L("співрозмовник"))
                    else L("⏰  Заплановано на {0} о {1}", dayLabel(m.sendAt).lowercase(), timeOf(m.sendAt)),
                    color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp)
                )
                MenuItem(Lu.SendHorizontal, L("Надіслати зараз")) { Repo.sendNow(m); menuFor = null }
                MenuItem(Lu.TrashTwo, L("Скасувати відправку"), danger = true) { Repo.cancelScheduled(m); menuFor = null }
                Spacer(Modifier.height(28.dp))
                return@DvSheet
            }
            // Одноразове: ні копіювати, ні пересилати, ні зберігати — лише відкрити (дотиком) або видалити
            if (m.once) {
                if (m.fromMe && m.status == -1) MenuItem(Lu.RefreshCw, L("Надіслати ще раз")) { Repo.retry(m); menuFor = null }
                MenuItem(Lu.TrashTwo, L("Видалити"), danger = true) { deleteFor = m; menuFor = null }
                Spacer(Modifier.height(28.dp))
                return@DvSheet
            }
            // Не надіслалось («!»): тап по кружечку/відео керує плеєром, тож повтор має бути й тут
            if (m.fromMe && m.status == -1) MenuItem(Lu.RefreshCw, L("Надіслати ще раз")) { Repo.retry(m); menuFor = null }
            MenuItem(Lu.Reply, L("Відповісти")) { endEdit(); replyTo = m; menuFor = null }
            if (Repo.canForward(m)) MenuItem(Lu.Forward, L("Переслати")) { forwardMsgs = listOf(m); menuFor = null }
            if (isGroup && m.fromMe && m.status >= 1) MenuItem(Lu.CheckCheck, L("Хто прочитав")) { readInfo = m; menuFor = null }
            MenuItem(Lu.CircleCheck, L("Виділити")) { selected.add(m.id); menuFor = null }
            if (m.id in Prefs.pinList(chatId)) MenuItem(Lu.Pin, L("Відкріпити")) { Repo.pin(chatId, m.id, false); menuFor = null }
            else MenuItem(Lu.Pin, L("Закріпити")) { Repo.pin(chatId, m.id); menuFor = null; Toast.makeText(ctx, L("Повідомлення закріплено"), Toast.LENGTH_SHORT).show() }
            if (!m.text.isNullOrEmpty()) MenuItem(Lu.Copy, L("Копіювати")) {
                // без службових ** __ || — вставиться чистий текст (спойлер розкриваємо: копіюю ж я)
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", RichText.plain(m.text!!, hideSpoilers = false)))
                // Android 13+ сам показує вставлене; на старіших — інакше не видно, що спрацювало
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
                menuFor = null
            }
            // ✨ ШІ для цього повідомлення: готові дії за типом + «що зробити» своїми словами
            val aiAble = m.openAt <= System.currentTimeMillis() && m.type !in setOf("call", "sticker", "gif", "location", "live") &&
                (!(m.text ?: m.transcript).isNullOrBlank() || (m.localPath != null && m.dl == 0 && m.type in setOf("image", "voice", "round", "video")))
            if (aiAble) MenuItem(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, L("ШІ…")) { aiFor = m; menuFor = null }
            if (m.type != "call" && m.openAt <= System.currentTimeMillis()) MenuItem(Lu.AlarmClock, L("Нагадати")) { remindFor = m; menuFor = null }
            if (m.fromMe && m.type == "text" && m.status >= 1) MenuItem(Lu.Pencil, L("Редагувати")) {
                startEdit(m); menuFor = null
            }
            if (m.type == "image" && m.localPath != null && m.dl == 0) MenuItem(Lu.Pencil, L("Редагувати й надіслати")) {
                editImage = java.io.File(m.localPath); menuFor = null
            }
            if (ua.dvoie.chat.media.SaveToPhone.canSave(m)) MenuItem(Lu.Download, when (m.type) {
                "image", "video", "round" -> L("Зберегти в галерею")
                "file" -> L("Зберегти в «Завантаження»")
                else -> L("Зберегти на телефон")
            }) { saver(listOf(m)); menuFor = null }
            if ((m.type == "gif" || m.type == "sticker") && m.remotePath != null) {
                val kind = if (m.type == "gif") "gifs" else "stickers"
                val item = Klipy.Item(m.remotePath, m.remotePath, m.remotePath, m.width, m.height)
                val isFav = remember(m.id) { StickerStore.isFav(ctx, kind, item.id) }
                MenuItem(Lu.Star, if (isFav) L("Прибрати з обраних") else L("В обрані")) {
                    val now = StickerStore.toggleFav(ctx, kind, item)
                    Toast.makeText(ctx, if (now) L("Додано в обрані") else L("Прибрано з обраних"), Toast.LENGTH_SHORT).show()
                    menuFor = null
                }
            }
            if (m.type == "sticker" && m.fileName != null && !StickerStore.isInstalled(ctx, m.fileName)) {
                MenuItem(Lu.Plus, L("Додати пакет стікерів")) {
                    val name = m.fileName
                    menuFor = null
                    Toast.makeText(ctx, L("Додаю пакет…"), Toast.LENGTH_SHORT).show()
                    scope.launch {
                        runCatching { StickerStore.fetchPack(name) }
                            .onSuccess { StickerStore.install(ctx, it); Toast.makeText(ctx, L("Пакет «{0}» додано", it.title), Toast.LENGTH_SHORT).show() }
                            .onFailure { Toast.makeText(ctx, it.message ?: L("Не вдалося"), Toast.LENGTH_LONG).show() }
                    }
                }
            }
            MenuItem(Lu.TrashTwo, L("Видалити"), danger = true) { deleteFor = m; menuFor = null }
            Spacer(Modifier.height(28.dp))
        }
    }

    onceView?.let { m ->
        val why = Once.blocked(m)
        if (why != null) { LaunchedEffect(m.id) { Toast.makeText(ctx, why, Toast.LENGTH_SHORT).show(); onceView = null } }
        else OnceViewer(m) { onceView = null }
    }
    deleteFor?.let { m ->
        var both by remember { mutableStateOf(true) }
        // У групі для всіх — своє, а чуже — лише адмін (інші телефони приймають «del» тільки від автора чи адміна)
        val group = ch?.isGroup == true
        val canAll = !group || m.fromMe || ch?.role == "owner" || ch?.role == "admin"
        DvAlertDialog(
            onDismissRequest = { deleteFor = null },
            containerColor = c.card,
            title = { Text(L("Видалити повідомлення?")) },
            text = {
                if (canAll) Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it })
                    Text(if (group) L("Також видалити для всіх") else L("Також видалити для {0}", ch?.peerName ?: L("співрозмовника")))
                }
            },
            confirmButton = {
                DvTextButton({ Repo.delete(m, both && canAll); deleteFor = null }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { DvTextButton({ deleteFor = null }) { Text(L("Скасувати")) } }
        )
    }
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().dvClickable(pressed = 0.985f, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (danger) color else LocalChat.current.accent)
        Spacer(Modifier.width(20.dp))
        Text(text, color = color, fontSize = 16.sp)
    }
}

/** Меню довгого натискання: зверху — саме повідомлення, «підняте» над чатом (у «Сяйві» — з неоновим обідком і сяйвом). */
@Composable
private fun MenuPreview(m: Msg) {
    val c = LocalChat.current
    val out = m.fromMe
    val shape = RoundedCornerShape(20.dp)
    val text = if (m.type == "text" && !m.once && m.openAt <= System.currentTimeMillis()) m.text.orEmpty() else Notifier.preview(m)
    if (text.isBlank()) return
    val lift = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(m.id) { lift.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f)) }
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), contentAlignment = if (out) Alignment.CenterEnd else Alignment.CenterStart) {
        val base = Modifier.widthIn(max = 300.dp).graphicsLayer {
            val s = 0.92f + 0.08f * lift.value
            scaleX = s; scaleY = s; alpha = lift.value.coerceIn(0f, 1f)
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (out) 1f else 0f, 1f)
        }
        val look = when {
            out && c.neonOut -> base.softShadow(shape, 14.dp, c.outGradient.first().copy(alpha = 0.55f)).neonSurface(shape, c.outGradient, 0.dp, 1.6.dp)
            out -> base.softShadow(shape, 10.dp, c.bubbleOut.copy(alpha = 0.35f)).clip(shape).background(c.outBrush)
            c.neonOut -> base.clip(shape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))), shape)
            else -> base.softShadow(shape, 8.dp, Color.Black.copy(alpha = 0.12f)).clip(shape).background(c.bubbleIn)
        }
        Text(text, color = if (out) c.textOut else c.text, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
            modifier = look.padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

@Composable
private fun EncryptionNotice() {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.glass(RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Lu.Lock, null, tint = c.accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(L("Наскрізне шифрування. Ключі лише на ваших телефонах."), color = c.secondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DateChip(text: String) {
    val c = LocalChat.current
    // Дата — тонка лінія-розділювач, що згасає до країв
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val line = c.secondary.copy(alpha = 0.35f)
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, line))))
        Text(text, color = c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(line, Color.Transparent))))
    }
}

internal fun openMedia(ctx: Context, nav: NavController, m: Msg) {
    val path = m.localPath ?: return
    when (m.type) {
        "image", "video" -> nav.navigate("view/${m.id}")
        "file" -> {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, m.mime ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(Intent.createChooser(i, m.fileName ?: L("Відкрити"))) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun InputBar(
    chatId: String,
    text: String,
    onText: (String) -> Unit,
    context: Msg?,
    editing: Boolean,
    peerName: String,
    onCloseContext: () -> Unit,
    onSend: () -> Unit,
    onSendWith: (silent: Boolean, sendAt: Long, openAt: Long) -> Unit = { _, _, _ -> },
    onSendUrgent: () -> Unit = {},
    onPickMedia: (List<android.net.Uri>) -> Unit,
    onPickFile: (List<android.net.Uri>) -> Unit,
    onVoice: (String, File, Long, String?) -> Unit,
    vc: VideoNoteController,
    onRound: (File, Long) -> Unit,
    onGif: (Klipy.Item, Boolean) -> Unit,
    onActivity: (String) -> Unit = {},
    onLocation: () -> Unit = {},
    onEditImage: (android.net.Uri) -> Unit = {},
    aiRecent: () -> List<Msg> = { emptyList() },
    aiUnread: Int = 0,
    onSmartSearch: () -> Unit = {},
    onSummary: () -> Unit = {},
    onAiJump: (String) -> Unit = {},
    onLater: () -> Unit = {},
    onMediaLater: (List<android.net.Uri>) -> Unit = {},
    /** «Під пальцем»: шапка розмови (назад, людина, дзвінок) — у пульті над полем вводу. */
    pultHead: (@Composable () -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val gscope = rememberCoroutineScope()
    // Пам'ятаємо, що використовували останнім: мікрофон чи кружечок (і після перезапуску).
    val uiPrefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    var videoMode by remember { mutableStateOf(uiPrefs.getBoolean("videoMode", false)) }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    // Кнопка «камера» у полі вводу: фото одразу, без шторки вкладень
    var shotUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val shot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = shotUri; if (ok && u != null) onPickMedia(listOf(u)) }
    val shotPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) shotUri?.let { shot.launch(it) } }
    fun shootPhoto() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(dir, "photo_${System.currentTimeMillis()}.jpg"))
        shotUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shot.launch(u)
        else shotPerm.launch(Manifest.permission.CAMERA)
    }
    val c = LocalChat.current
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var attachSheet by remember { mutableStateOf(false) }
    var emojiOpen by remember { mutableStateOf(false) }
    val recording = remember { mutableStateOf(false) }
    val locked = remember { mutableStateOf(false) }
    var recStart by remember { mutableLongStateOf(0L) }
    var recNow by remember { mutableLongStateOf(0L) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var amp by remember { mutableFloatStateOf(0f) }
    val samples = remember { mutableListOf<Float>() }
    var hint by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(ctx) }
    val recId = remember { mutableStateOf("") }
    val hasText = text.isNotBlank() || editing
    var sendMenu by remember { mutableStateOf(false) }
    var schedule by remember { mutableStateOf(false) }
    var capsule by remember { mutableStateOf(false) }
    // ✨ Режим ШІ просто в полі вводу (як голосове/кружечок): поле стає командою, велика кнопка — «затисніть і скажіть»
    var aiMode by remember { mutableStateOf(false) }
    var aiStash by remember { mutableStateOf("") }                 // чернетка, поки поле зайняте командою
    var aiBusy by remember { mutableStateOf<String?>(null) }
    var aiRes by remember { mutableStateOf<ua.dvoie.chat.ai.Assistant.Cmd?>(null) }
    var aiUndo by remember { mutableStateOf<Pair<String, String>?>(null) }   // (було, стало) — для «↩»
    var aiRec by remember { mutableStateOf(false) }
    var aiLevel by remember { mutableFloatStateOf(0f) }
    var aiResOpen by remember { mutableStateOf(false) }
    val aiRecorder = remember { VoiceRecorder(ctx) }
    val aiGuardIn = rememberAiGuard(chatId)
    fun aiEnter() { aiStash = text; aiRes = null; aiMode = true; onText("") }
    fun aiExit() { aiMode = false; onText(aiStash) }
    fun aiRun(cmd: String?, wav: ByteArray?) {
        if (aiBusy != null) return
        val draft = aiStash
        aiGuardIn(AiUse.ASSIST, true) {
            aiBusy = L("Думаю…"); aiRes = null; aiResOpen = false
            gscope.launch {
                runCatching { ua.dvoie.chat.ai.Assistant.command(ctx.applicationContext, chatId, peerName, draft, cmd, wav) { st -> aiBusy = st } }
                    .onSuccess { r ->
                        aiMode = false
                        if (r is ua.dvoie.chat.ai.Assistant.Cmd.Draft && r.text.isNotBlank()) { onText(r.text); aiUndo = draft to r.text }
                        else { onText(draft); aiRes = r }
                    }
                    .onFailure { e -> Toast.makeText(ctx, e.message ?: L("Помилка ШІ"), Toast.LENGTH_LONG).show() }
                aiBusy = null
            }
        }
    }
    // «↩» живе, поки текст той, що написав ШІ
    LaunchedEffect(text) { aiUndo?.let { (_, now) -> if (text != now) aiUndo = null } }
    LaunchedEffect(aiRec) { while (aiRec) { aiLevel = (aiRecorder.amplitude() / 12000f).coerceIn(0f, 1f); delay(70) } ; aiLevel = 0f }

    // Стан поля вводу синхронізується з батьківським текстом (чернетка, редагування, очищення після відправки).
    val field = rememberTextFieldState(text)
    // Меню виділення з форматуванням (замість окремої панелі, яку перекривало системне меню).
    val formatToolbar = remember(view) {
        FormatToolbar(view) { k ->
            val sel = field.selection
            val (nt, ns, ne) = RichText.toggle(field.text.toString(), sel.min, sel.max, k)
            field.edit { replace(0, length, nt); selection = androidx.compose.ui.text.TextRange(ns, ne) }
        }
    }
    LaunchedEffect(text) { if (field.text.toString() != text) field.setTextAndPlaceCursorAtEnd(text) }
    val latestText by rememberUpdatedState(text)
    val latestOnText by rememberUpdatedState(onText)
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect { if (it != latestText) latestOnText(it) } }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) onPickMedia(it)
    }
    // кілька файлів одразу (довгий тап у системному виборі — позначити ще)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onPickFile(it) }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    data class VoicePreview(val id: String, val file: File, val dur: Long, val wf: String?)
    var preview by remember { mutableStateOf<VoicePreview?>(null) }
    var recPaused by remember { mutableStateOf(false) }

    /** Зупинити запис і показати прослуховування перед відправкою. */
    fun stopToPreview() {
        val wf = encodeWaveform(samples.toList())
        recording.value = false; locked.value = false; recPaused = false
        val dur = recorder.stop()
        val f = recorder.file
        if (dur > 700 && f != null) { preview = VoicePreview(recId.value, f, dur, wf); SoundFx.recStop() }
        else { f?.delete(); Haptic.reject(view) }
    }

    fun sendPreview() {
        val p = preview ?: return
        if (AudioPlayer.state.value.id == "pv_" + p.id) AudioPlayer.stop()
        preview = null
        Haptic.confirm(view)
        onVoice(p.id, p.file, p.dur, p.wf)
    }

    fun dropPreview() {
        val p = preview ?: return
        if (AudioPlayer.state.value.id == "pv_" + p.id) AudioPlayer.stop()
        p.file.delete(); preview = null
        Haptic.reject(view); SoundFx.trash()
    }

    fun finishRecording(send: Boolean) {
        recPaused = false
        recording.value = false
        locked.value = false
        val elapsed = System.currentTimeMillis() - recStart
        if (!send || elapsed < 700) {
            recorder.cancel()
            Haptic.reject(view)
            if (send) hint = true else SoundFx.trash()
        } else {
            val dur = recorder.stop()
            val f = recorder.file
            if (dur > 0 && f != null) {
                Haptic.confirm(view)
                SoundFx.recStop()
                onVoice(recId.value, f, dur, encodeWaveform(samples.toList()))
            }
        }
        dragX = 0f; dragY = 0f
    }

    LaunchedEffect(recording.value) {
        if (recording.value) samples.clear()
        while (recording.value) {
            recNow = recStart + recorder.elapsed()
            if (!recorder.paused) {
                val raw = if (Aurora.debugSilent) 0f else (recorder.amplitude() / 12000f).coerceIn(0f, 1f)
                amp = max(raw, amp * 0.82f)
                samples.add(raw)
                onActivity("voice")
            } else amp = 0f
            delay(80)
        }
        amp = 0f
    }
    LaunchedEffect(hint) { if (hint) { delay(2200); hint = false } }
    // Запис кружечка — та сама стрічка внизу, що й для голосового
    val videoRec = vc.active
    LaunchedEffect(videoRec) { while (vc.active) { recNow = System.currentTimeMillis(); delay(100) } }
    val btnScale by animateFloatAsState(
        if (recording.value && !locked.value) 1.06f + amp * 0.16f else 1f,
        spring(dampingRatio = 0.55f, stiffness = 400f), label = "btn"
    )

    // Гіфки й стікери з клавіатури (Gboard тощо): копіюємо одразу, поки є дозвіл.
    val receiver = remember {
        object : ReceiveContentListener {
            override fun onReceive(transferableContent: TransferableContent): TransferableContent? {
                if (!transferableContent.hasMediaType(MediaType.Image)) return transferableContent
                return transferableContent.consume { item ->
                    val uri = item.uri ?: return@consume false
                    runCatching {
                        val mime = ctx.contentResolver.getType(uri) ?: "image/gif"
                        val ext = if (mime.contains("gif")) "gif" else if (mime.contains("png")) "png" else if (mime.contains("webp")) "webp" else "jpg"
                        val tmp = File(ctx.cacheDir, "kb_${System.currentTimeMillis()}.$ext")
                        ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
                        onPickMedia(listOf(android.net.Uri.fromFile(tmp)))
                    }.isSuccess
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().then(if (emojiOpen) Modifier else Modifier.navigationBarsPadding())) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 4.dp)
            .then(if (pultHead != null) Modifier.clip(RoundedCornerShape(34.dp)).background(c.card)
                .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(34.dp)).padding(10.dp) else Modifier)) {
            pultHead?.invoke()
            AnimatedVisibility(hint) {
                Text(
                    L("Утримуйте мікрофон, щоб записати. Потягніть угору — запис без рук."),
                    color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC1F1A3A)).padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            // ✨ результат ШІ — компактно над полем: варіанти рядком або коротка відповідь
            val res = aiRes
            AnimatedVisibility(res != null && !aiMode) {
                when (res) {
                    is ua.dvoie.chat.ai.Assistant.Cmd.Options -> Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AiSpark(Modifier.padding(start = 4.dp).size(16.dp))
                        res.list.forEach { o ->
                            Text(o, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 260.dp).glass(RoundedCornerShape(18.dp), depth = 6.dp)
                                    .clickable { Haptic.confirm(view); onText(o); aiRes = null }.padding(horizontal = 14.dp, vertical = 9.dp))
                        }
                        Icon(Lu.X, L("Закрити"), tint = c.secondary, modifier = Modifier.size(32.dp).clip(CircleShape).clickable { aiRes = null }.padding(7.dp))
                    }
                    is ua.dvoie.chat.ai.Assistant.Cmd.Answer -> Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        .glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            AiSpark(Modifier.padding(top = 3.dp).size(15.dp)); Spacer(Modifier.width(8.dp))
                            Text(res.text, color = c.text, fontSize = 14.5.sp, lineHeight = 19.sp, maxLines = if (aiResOpen) 20 else 3,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { aiResOpen = !aiResOpen })
                            Icon(Lu.X, L("Закрити"), tint = c.secondary, modifier = Modifier.size(30.dp).clip(CircleShape).clickable { aiRes = null }.padding(7.dp))
                        }
                        if (res.refs.isNotEmpty()) Row(Modifier.padding(start = 23.dp, top = 6.dp).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            res.refs.take(6).forEachIndexed { i, id ->
                                Text(if (res.refs.size > 1) L("Перейти {0}", i + 1) else L("Перейти"), color = if (i == 0) Color.White else c.accent,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (i == 0) c.brand else SolidColor(c.list))
                                        .clickable { onAiJump(id) }.padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                    }
                    else -> {}
                }
            }
            // Підказки стікерів: ввели одне емодзі — показуємо стікери з цим емодзі з ваших пакетів.
            val emojiQuery = text.trim().replace("\uFE0F", "")
            val suggestions = remember(emojiQuery) {
                if (emojiQuery.isEmpty() || !isEmojiOnly(emojiQuery) || emojiQuery.codePointCount(0, emojiQuery.length) > 2) emptyList()
                else StickerStore.packs(ctx).flatMap { p ->
                    p.stickers.filter { it.emoji.replace("\uFE0F", "").contains(emojiQuery) }
                        .map { Klipy.Item(it.id, it.url, it.url, it.w, it.h, p.name) }
                }.take(30)
            }
            if (suggestions.isNotEmpty() && !recording.value && !editing) {
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.padding(bottom = 6.dp).glass(RoundedCornerShape(18.dp), strong = true, depth = 8.dp),
                    contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(suggestions.size) { i ->
                        val s = suggestions[i]
                        StickerImage(s.url, Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            Haptic.confirm(view)
                            StickerStore.addRecent(ctx, "stickers", s)
                            onGif(s, true)
                            field.edit { replace(0, length, "") }
                        })
                    }
                }
            }
            val recOpen by animateFloatAsState(if (recording.value || videoRec) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 320f), label = "recOpen")
            val recLocked = if (videoRec) vc.locked else locked.value
            val recLevel = if (videoRec) vc.level else amp
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fullW = maxWidth
                // «Сяйво»: одна капсула — «＋» зліва, поле, кнопка надсилання/мікрофона всередині капсули праворуч
                // нові розкладки («Люди», «Під пальцем», «Моменти») — та сама одна капсула, але пласка й без світіння
                val flatIn = c.layout != Layout.CLASSIC
                val auraIn = c.look?.aura == true || flatIn
                val btn = if (auraIn) 44.dp else 56.dp
                val inset = if (auraIn) 4.dp else 0.dp
                var fieldFocused by remember { mutableStateOf(false) }
                // «Сяйво» (макет B): у спокої в капсулі лише «＋», поле й кнопка; смайли й ✨ — коли пишете
                val auraQuiet = auraIn && !fieldFocused && !hasText && !emojiOpen && !editing
                // Пігулка з полем вводу: під час запису згасає, поки кнопка розтягується поверх неї
                Column(
                    Modifier.align(Alignment.BottomStart).padding(end = if (auraIn) 0.dp else 66.dp).fillMaxWidth()
                        .graphicsLayer { alpha = (1f - recOpen * 2.2f).coerceIn(0f, 1f) }
                        .aiGlow(aiMode || aiBusy != null, when { aiRec -> AiPhase.LISTEN; aiBusy != null -> AiPhase.THINK; else -> AiPhase.IDLE }, aiLevel)
                        .then(if (flatIn) Modifier.clip(RoundedCornerShape(26.dp)).background(c.inputBar)
                            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(26.dp))
                        else if (auraIn) Modifier.clip(RoundedCornerShape(26.dp)).background(Color(0xD90E0E16))
                            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f), 0.5f to Color.Transparent))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(26.dp))
                        else Modifier.glass(RoundedCornerShape(26.dp), strong = !c.dark, depth = 12.dp))
                        .animateContentSize(spring(dampingRatio = 0.72f, stiffness = 340f))
                ) {
                    if (context != null && !recording.value) {
                        Row(Modifier.padding(start = 14.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(c.brand))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (editing) L("Редагування") else L("Відповідь ") + (if (context.fromMe) L("собі") else peerName),
                                    color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                                )
                                Text(Notifier.preview(context), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = c.text)
                            }
                            IconButton(onCloseContext, Modifier.size(36.dp)) { Icon(Lu.X, L("Скасувати"), tint = c.secondary) }
                        }
                    }
                    Row(Modifier.heightIn(min = 52.dp).padding(end = if (auraIn) btn + inset * 2 else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        val pv = preview
                        if (pv != null && !recording.value) {
                            val pst by AudioPlayer.state.collectAsState()
                            val mine = pst.id == "pv_" + pv.id
                            IconButton({ dropPreview() }) { Icon(Lu.TrashTwo, L("Видалити запис"), tint = Color(0xFFFF4D67), modifier = Modifier.size(21.dp)) }
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(c.accent)
                                    .clickable { Haptic.tick(view); AudioPlayer.toggle("pv_" + pv.id, pv.file.path, L("Ваш запис"), null) },
                                contentAlignment = Alignment.Center
                            ) { Icon(if (mine && pst.playing) Lu.PauseFill else Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                            Spacer(Modifier.width(10.dp))
                            LinearProgressIndicator(
                                progress = { if (mine) pst.progress else 0f }, color = c.accent, trackColor = c.accent.copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(durText(if (mine && pst.posMs > 0) pst.posMs else pv.dur), color = c.secondary, fontSize = 14.sp)
                            Spacer(Modifier.width(14.dp))
                        } else {
                            if (aiMode || aiBusy != null) IconButton({ Haptic.tick(view); if (aiBusy == null) aiExit() }) { AiSpark(Modifier.size(22.dp)) }
                            else if (auraIn) Box(Modifier.padding(start = 6.dp).size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f))
                                .dvClickable(pressed = 0.9f) { attachSheet = true }, contentAlignment = Alignment.Center) {
                                Icon(Lu.Plus, L("Прикріпити"), tint = c.text.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                            }
                            else IconButton({
                                Haptic.tick(view)
                                if (emojiOpen) { emojiOpen = false; focus.requestFocus(); keyboard?.show() }
                                else { keyboard?.hide(); emojiOpen = true }
                            }) {
                                Icon(
                                    if (emojiOpen) Lu.Keyboard else Lu.Smile,
                                    L("Смайли"), tint = if (emojiOpen) c.accent else c.secondary
                                )
                            }
                            val rowScope = this
                            val busyNow = aiBusy
                            if (aiRec) Row(Modifier.weight(1f).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlowWaves(kotlin.math.sqrt(aiLevel), 1f, Modifier.weight(1f).fillMaxHeight().padding(vertical = 6.dp), gain = 0.47f)
                                Text(L("Слухаю…"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp))
                            } else if (busyNow != null) Row(Modifier.weight(1f).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(busyNow, color = c.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides formatToolbar) { with(rowScope) {
                            BasicTextField(
                                state = field,
                                textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Onest),
                                cursorBrush = SolidColor(c.accent),
                                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                modifier = Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focus)
                                    .onFocusChanged { fieldFocused = it.isFocused; if (it.isFocused) emojiOpen = false }
                                    .contentReceiver(receiver),
                                decorator = { inner ->
                                    if (field.text.isEmpty()) Text(if (aiMode) L("Що зробити?") else L("Повідомлення@@одне"),
                                        color = if (aiMode) c.accent.copy(alpha = 0.8f) else c.secondary, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    inner()
                                }
                            )
                            } }
                            if (aiMode || aiBusy != null) {
                                if (aiBusy == null) IconButton({ Haptic.tick(view); aiExit() }, Modifier.size(40.dp)) { Icon(Lu.X, L("Вийти з режиму ШІ"), tint = c.secondary, modifier = Modifier.size(20.dp)) }
                            } else {
                                aiUndo?.let { (before, _) ->
                                    IconButton({ Haptic.tick(view); onText(before); aiUndo = null }, Modifier.size(40.dp)) { Icon(Lu.UndoTwo, L("Повернути як було"), tint = c.accent, modifier = Modifier.size(20.dp)) }
                                }
                                if (auraQuiet) Unit
                                else if (auraIn) IconButton({
                                    Haptic.tick(view)
                                    if (emojiOpen) { emojiOpen = false; focus.requestFocus(); keyboard?.show() }
                                    else { keyboard?.hide(); emojiOpen = true }
                                }, Modifier.size(40.dp)) { Icon(if (emojiOpen) Lu.Keyboard else Lu.Smile, L("Смайли"), tint = if (emojiOpen) c.accent else c.secondary, modifier = Modifier.size(21.dp)) }
                                else {
                                IconButton({ attachSheet = true }, Modifier.size(40.dp)) { Icon(Lu.Paperclip, L("Прикріпити"), tint = c.secondary, modifier = Modifier.size(21.dp)) }
                                if (!hasText) IconButton({ shootPhoto() }, Modifier.size(40.dp)) { Icon(Lu.Camera, L("Камера"), tint = c.secondary, modifier = Modifier.size(21.dp)) }
                                }
                                // ✨ помічник: поле стає командою (як голосове чи кружечок — окремий режим)
                                if (!editing && !auraQuiet) IconButton({ Haptic.tick(view); aiEnter(); focus.requestFocus(); keyboard?.show() }, Modifier.size(40.dp)) { AiSpark(Modifier.size(22.dp)) }
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                // ---- Запис: кнопка мікрофона розтягується вліво на всю ширину, всередині — світні хвилі ----
                if (recOpen > 0.01f) {
                    val o = recOpen.coerceIn(0f, 1f)
                    val rv = remember { androidx.compose.animation.core.Animatable(0f) }
                    LaunchedEffect(recording.value || videoRec) {
                        if (recording.value || videoRec) { rv.snapTo(0f); delay(120); rv.animateTo(1f, tween(700, easing = androidx.compose.animation.core.CubicBezierEasing(0.16f, 0.9f, 0.25f, 1f))) }
                        else rv.animateTo(0f, tween(260))
                    }
                    val tr = rememberInfiniteTransition(label = "rec")
                    val blink by tr.animateFloat(1f, 0.25f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a")
                    val spin = tr.animateFloat(0f, 360f, infiniteRepeatable(tween(3600, easing = androidx.compose.animation.core.LinearEasing)), label = "spin")
                    val neonLvl = animateFloatAsState(if ((recording.value && !recPaused) || videoRec) kotlin.math.sqrt(recLevel) else 0f, spring(dampingRatio = 0.8f, stiffness = 200f), label = "neon")
                    val inner = ((o - 0.45f) * 2.2f).coerceIn(0f, 1f)
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(inset).width(btn + (fullW - btn - inset * 2) * o).height(btn)
                            // Неон навколо смужки: кольорове сяйво, що обертається й дихає в такт голосу
                            .drawWithCache {
                                val r = size.height / 2
                                val cols = GlowColors.map { it.toArgb() }
                                val sh = android.graphics.SweepGradient(size.width / 2, size.height / 2, (cols + cols.first()).toIntArray(), null)
                                val m = android.graphics.Matrix()
                                val brush = androidx.compose.ui.graphics.ShaderBrush(sh)
                                val cr = androidx.compose.ui.geometry.CornerRadius(r, r)
                                // Неон кількома прозорими шарами (без розмиття на процесорі — нічого не блимає)
                                onDrawBehind {
                                    if (o > 0.05f) {
                                        val lv = neonLvl.value
                                        m.setRotate(spin.value, size.width / 2, size.height / 2); sh.setLocalMatrix(m)
                                        val k = (0.55f + 0.45f * lv) * o
                                        val grow = 1f + 0.8f * lv
                                        listOf(16f to 0.07f, 9f to 0.13f, 4.5f to 0.26f).forEach { (w, a) ->
                                            drawRoundRect(brush, cornerRadius = cr, alpha = (a * k).coerceIn(0f, 1f),
                                                style = androidx.compose.ui.graphics.drawscope.Stroke(w * grow * density))
                                        }
                                        drawRoundRect(brush, cornerRadius = cr, alpha = (0.92f * o).coerceIn(0f, 1f),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f * density))
                                    }
                                }
                            }
                            .softShadow(RoundedCornerShape(btn / 2), 10.dp, c.accent.copy(alpha = 0.45f))
                            .brandFill(RoundedCornerShape(btn / 2), c)
                            .clickable(interactionSource = null, indication = null) {}
                    ) {
                        // кнопка «темніє» зсередини, щоб сяйво було видно
                        Box(Modifier.matchParentSize().background(Color(0xFF110C2A).copy(alpha = 0.62f * o)))
                        Row(Modifier.fillMaxSize().graphicsLayer { alpha = inner }, verticalAlignment = Alignment.CenterVertically) {
                            if (recLocked) {
                                IconButton({ if (videoRec) { SoundFx.trash(); vc.finish(false) { _, _ -> } } else finishRecording(false) }, Modifier.size(44.dp)) {
                                    Icon(Lu.TrashTwo, L("Скасувати"), tint = Color(0xFFFF7A8C), modifier = Modifier.size(21.dp)) }
                            } else Spacer(Modifier.width(16.dp))
                            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFF4D67).copy(alpha = if (recPaused) 0.4f else blink)))
                            Spacer(Modifier.width(7.dp))
                            // цифри однакової ширини в рамці фіксованої ширини: таймер не «штовхає» хвилі щосекунди
                            Text(durText(max(0L, recNow - (if (videoRec) vc.startedAt else recStart))), fontSize = 15.sp, color = Color.White,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.widthIn(min = 44.dp),
                                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                            Box(Modifier.weight(1f).fillMaxHeight().then(if (videoRec) Modifier.clipToBounds() else Modifier), contentAlignment = Alignment.CenterStart) {
                                if (videoRec) {
                                    // Кружечок: картинка вже є вгорі, тож тут лише підказка
                                    val cancelling = !vc.locked && vc.cancelDrag < -160f
                                    Text(
                                        when { vc.locked -> L("Запис кружечка"); cancelling -> L("Відпустіть — скасувати"); else -> L("‹  Проведіть, щоб скасувати") },
                                        color = if (cancelling) Color(0xFFFF7A8C) else Color.White.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 1,
                                        modifier = Modifier.padding(start = 12.dp)
                                            .offset { IntOffset(if (vc.locked) 0 else (vc.cancelDrag.coerceIn(-160f, 0f) * 0.35f).toInt(), 0) }
                                    )
                                } else GlowWaves(if (recPaused || !recording.value) 0f else kotlin.math.sqrt(amp), rv.value,
                                    Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), gain = 0.47f)
                                // Потягнули вліво за межу — червоний кошик: відпустіть, і запис скасується
                                if (!videoRec && !locked.value && dragX < -160f) Icon(Lu.TrashTwo, L("Скасувати"), tint = Color(0xFFFF7A8C),
                                    modifier = Modifier.padding(start = 10.dp).size(20.dp))
                            }
                            if (!videoRec && locked.value) {
                                IconButton({ Haptic.tick(view); if (recPaused) { recorder.resume(); recPaused = false } else { recorder.pause(); recPaused = true } },
                                    Modifier.size(40.dp)) {
                                    Icon(if (recPaused) Lu.Mic else Lu.Pause, if (recPaused) L("Продовжити") else L("Пауза"), tint = Color.White, modifier = Modifier.size(21.dp)) }
                                IconButton({ Haptic.tick(view); stopToPreview() }, Modifier.size(40.dp)) {
                                    Icon(Lu.Square, L("Прослухати"), tint = Color.White, modifier = Modifier.size(19.dp)) }
                            }
                            Spacer(Modifier.width(60.dp))
                        }
                    }
                }
                // Кругла кнопка: надіслати / мікрофон (лишається на правому краю розтягнутої капсули)
                Box(Modifier.align(Alignment.BottomEnd).padding(inset), contentAlignment = Alignment.Center) {
                    if ((recording.value && !locked.value) || (videoRec && !vc.locked)) {
                        Column(
                            Modifier.offset(y = (-96).dp).glass(RoundedCornerShape(20.dp), strong = true, depth = 8.dp).padding(vertical = 8.dp, horizontal = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Lu.Lock, null, tint = if ((if (videoRec) vc.lockDrag else dragY) < -120f) c.accent else c.secondary, modifier = Modifier.size(18.dp))
                            Icon(Lu.ChevronUp, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Box(
                        Modifier.size(btn).scale(btnScale)
                            .drawBehind { if (recOpen < 0.05f && !auraIn) drawCircle(c.accent.copy(alpha = 0.16f), radius = size.minDimension / 2 + 6.dp.toPx()) }
                            // «Сяйво»: головна дія — єдине залите градієнтом місце з рожевим світінням (як у концепті)
                            .then(if (flatIn) Modifier.clip(CircleShape).background(c.outBrush)
                            else if (auraIn) Modifier.softShadow(CircleShape, 14.dp, c.accent2.copy(alpha = 0.6f)).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(c.outGradient.first(), c.outGradient.last())))
                            else Modifier.softShadow(CircleShape, 14.dp, c.accent.copy(alpha = 0.55f)).brandFill(CircleShape, c))
                            .then(
                                if (aiMode) Modifier.pointerInput(aiMode, text) {
                                    detectTapGestures(onPress = {
                                        if (text.isNotBlank()) { if (tryAwaitRelease()) { Haptic.confirm(view); aiRun(text.trim(), null) }; return@detectTapGestures }
                                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            micPerm.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures
                                        }
                                        Haptic.long(view)
                                        if (runCatching { aiRecorder.start("ai_" + System.currentTimeMillis()) }.isFailure) return@detectTapGestures
                                        aiRec = true
                                        val released = tryAwaitRelease()
                                        aiRec = false
                                        val dur = aiRecorder.stop(); val f = aiRecorder.file
                                        if (!released || f == null || dur < 700) {
                                            f?.delete(); if (released) Toast.makeText(ctx, L("Затисніть і скажіть, що зробити"), Toast.LENGTH_SHORT).show()
                                            return@detectTapGestures
                                        }
                                        gscope.launch {
                                            val wav = runCatching { withContext(Dispatchers.IO) { ua.dvoie.chat.media.Transcribe.wav16k(f.path) } }.getOrNull()
                                            f.delete()
                                            if (wav != null) aiRun(null, wav) else Toast.makeText(ctx, L("Не вдалося записати"), Toast.LENGTH_SHORT).show()
                                        }
                                    })
                                }
                                else if (preview != null && !hasText) Modifier.clickable { sendPreview() }
                                else if (hasText) Modifier.combinedClickable(
                                    onClick = { Haptic.confirm(view); onSend() },
                                    onLongClick = { if (!editing) { Haptic.long(view); sendMenu = true } },
                                )
                                else Modifier.pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown()
                                        if (vc.active && vc.locked) {
                                            SoundFx.recStop()
                                            vc.finish(true) { f, dur -> if (f != null) { Haptic.confirm(view); onRound(f, dur) } }
                                            return@awaitEachGesture
                                        }
                                        if (locked.value) { finishRecording(true); return@awaitEachGesture }
                                        // Короткий тап — перемкнути голосове / кружечок (як у Telegram).
                                        val quickUp = withTimeoutOrNull(220) { waitForUpOrCancellation() }
                                        if (quickUp != null) {
                                            videoMode = !videoMode
                                            uiPrefs.edit().putBoolean("videoMode", videoMode).apply()
                                            Haptic.tick(view)
                                            return@awaitEachGesture
                                        }
                                        if (videoMode) {
                                            val need = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                                .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
                                            if (need.isNotEmpty()) { camPerm.launch(need.toTypedArray()); return@awaitEachGesture }
                                            val rid = Repo.uuid()
                                            Haptic.start(view)
                                            SoundFx.recStart()
                                            AudioPlayer.stop()
                                            gscope.launch {
                                                try { vc.start(lifecycle, rid) } catch (e: Exception) {
                                                    Repo.logError("camera", e)
                                                    Toast.makeText(ctx, L("Не вдалося увімкнути камеру"), Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                            var crossed = false
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                val p = ev.changes.firstOrNull() ?: break
                                                val dx = p.position.x - size.width / 2f
                                                val dy = p.position.y - size.height / 2f
                                                vc.cancelDrag = dx; vc.lockDrag = dy
                                                if (!crossed && dx < -160f) { crossed = true; Haptic.threshold(view) }
                                                if (crossed && dx >= -160f) crossed = false
                                                if (dy < -120f && dx > -160f) { vc.locked = true; Haptic.threshold(view); SoundFx.lock(); return@awaitEachGesture }
                                                if (!p.pressed) break
                                            }
                                            val send = vc.cancelDrag >= -160f
                                            if (!send) Haptic.reject(view)
                                            if (send) SoundFx.recStop() else SoundFx.trash()
                                            vc.finish(send) { f, dur -> if (f != null) { Haptic.confirm(view); onRound(f, dur) } }
                                            return@awaitEachGesture
                                        }
                                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            micPerm.launch(Manifest.permission.RECORD_AUDIO)
                                            return@awaitEachGesture
                                        }
                                        val id = Repo.uuid()
                                        recId.value = id
                                        val started = try { recorder.start(id); true } catch (e: Exception) {
                                            Repo.logError("recorder", e)
                                            Toast.makeText(ctx, L("Не вдалося увімкнути мікрофон"), Toast.LENGTH_SHORT).show()
                                            false
                                        }
                                        if (!started) return@awaitEachGesture
                                        Haptic.start(view)
                                        SoundFx.recStart()
                                        AudioPlayer.stop()
                                        recording.value = true; recStart = System.currentTimeMillis(); dragX = 0f; dragY = 0f
                                        var crossedCancel = false
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val p = ev.changes.firstOrNull() ?: break
                                            dragX = p.position.x - size.width / 2f
                                            dragY = p.position.y - size.height / 2f
                                            if (!crossedCancel && dragX < -160f) { crossedCancel = true; Haptic.threshold(view) }
                                            if (crossedCancel && dragX >= -160f) crossedCancel = false
                                            if (dragY < -120f && dragX > -160f) {
                                                locked.value = true
                                                Haptic.threshold(view)
                                                SoundFx.lock()
                                                dragX = 0f; dragY = 0f
                                                return@awaitEachGesture
                                            }
                                            if (!p.pressed) break
                                        }
                                        finishRecording(send = dragX >= -160f)
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = when { aiMode && text.isNotBlank() -> 5; aiMode -> 4; editing && hasText -> 2; hasText || locked.value || preview != null || (videoRec && vc.locked) -> 1; videoMode -> 3; else -> 0 },
                            transitionSpec = { (scaleIn(spring(0.6f, 500f)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
                            label = "btn"
                        ) { s ->
                            val onBtn = if (flatIn) c.textOut else Color.White
                            when (s) {
                                2 -> Icon(Lu.Check, L("Зберегти"), tint = onBtn)
                                4 -> Box(Modifier.size(30.dp)) {
                                    Icon(Lu.Mic, L("Затисніть і скажіть, що зробити"), tint = onBtn, modifier = Modifier.size(24.dp).align(Alignment.Center))
                                    Icon(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, null, tint = onBtn, modifier = Modifier.size(12.dp).align(Alignment.TopEnd))
                                }
                                5 -> Icon(androidx.compose.material.icons.Icons.Rounded.AutoAwesome, L("Виконати"), tint = onBtn, modifier = Modifier.size(24.dp))
                                1 -> Icon(Lu.SendHorizontal, L("Надіслати"), tint = onBtn, modifier = Modifier.size(24.dp).offset(x = 1.dp))
                                else -> Icon(if (videoMode) Lu.Video else Lu.Mic, if (videoMode) L("Кружечок") else L("Голосове"), tint = onBtn, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
        // Панель смайлів замість клавіатури
        if (emojiOpen) {
            BackHandler { emojiOpen = false }
            Box(Modifier.background(c.card).navigationBarsPadding()) {
                MediaPanel(
                    onEmoji = { e -> field.edit { replace(selection.min, selection.max, e) } },
                    // панель лишається відкритою — можна надіслати кілька стікерів чи GIF поспіль; закривається кнопкою, «назад» або полем вводу
                    onGif = { item, sticker -> onGif(item, sticker) }
                )
            }
        }
    }

    if (sendMenu) {
        DvSheet(onDismissRequest = { sendMenu = false }, containerColor = c.card) {
            SendOption(Lu.Siren, L("Терміново"), L("Пробʼє тихий режим і беззвучний чат")) { sendMenu = false; onSendUrgent() }
            SendOption(Lu.BellOff, L("Надіслати без звуку"), L("Сповіщення прийде тихо")) { sendMenu = false; onSendWith(true, 0L, 0L) }
            SendOption(Lu.Clock, L("Відкласти"), L("Надіслати пізніше в обраний час")) { sendMenu = false; schedule = true }
            if (LocalGroup.current == null) SendOption(Lu.Radio, L("Надіслати, коли {0} буде в мережі", peerName.ifBlank { L("співрозмовник") }), L("Повідомлення чекатиме, доки {0} з'явиться в мережі", peerName.ifBlank { L("співрозмовник") })) { sendMenu = false; onSendWith(false, -1L, 0L) }
            SendOption(Lu.Gift, L("Капсула часу"), L("Відкриється в обрану дату — хоч через рік")) { sendMenu = false; capsule = true }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (schedule) ScheduleDialog(onDismiss = { schedule = false }) { at -> schedule = false; onSendWith(false, at, 0L) }
    if (capsule) CapsuleDialog(onDismiss = { capsule = false }) { at -> capsule = false; onSendWith(false, 0L, at) }


    if (attachSheet) AttachSheet(
        onDismiss = { attachSheet = false },
        onMedia = { onPickMedia(it) },
        onFile = { filePicker.launch(arrayOf("*/*")) },
        onLocation = onLocation,
        onEdit = onEditImage,
        onLater = onLater,
        onMediaLater = onMediaLater,
    )
}

/** «Пізніше»: у свій час або коли співрозмовник буде в мережі — для будь-якого повідомлення, не лише тексту. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaterSheet(peerName: String, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val c = LocalChat.current
    var schedule by remember { mutableStateOf(false) }
    val who = peerName.ifBlank { L("співрозмовник") }
    if (!schedule) DvSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        SendOption(Lu.Clock, L("У свій час"), L("Сьогодні ввечері, завтра зранку чи коли скажете")) { schedule = true }
        SendOption(Lu.Radio, L("Коли {0} буде в мережі", who), L("Чекатиме, доки {0} з'явиться — і одразу піде", who)) { onPick(-1L) }
        Spacer(Modifier.height(28.dp))
    }
    else ScheduleDialog(onDismiss = onDismiss) { at -> onPick(at) }
}

@Composable
private fun AttachTile(icon: ImageVector, label: String, g: List<Color>, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(12.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 14.sp, color = LocalChat.current.text)
    }
}

@Composable
private fun SendOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).glass(CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp)
        }
    }
}

/** Вибір часу для відкладеного повідомлення: швидкі варіанти + свій час. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDialog(onDismiss: () -> Unit, title: String = L("Коли надіслати?"), confirm: String = L("Запланувати"), onPick: (Long) -> Unit) {
    val c = LocalChat.current
    var custom by remember { mutableStateOf(false) }
    var tomorrow by remember { mutableStateOf(false) }
    val now = java.util.Calendar.getInstance()
    fun at(dayOffset: Int, h: Int, m: Int): Long = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, dayOffset); set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    if (!custom) {
        DvAlertDialog(
            onDismissRequest = onDismiss, containerColor = c.card,
            title = { Text(title) },
            text = {
                Column {
                    val opts = buildList {
                        add(L("Через 1 годину") to System.currentTimeMillis() + 3600_000L)
                        if (now.get(java.util.Calendar.HOUR_OF_DAY) < 21) add(L("Сьогодні о 21:00") to at(0, 21, 0))
                        add(L("Завтра о 9:00") to at(1, 9, 0))
                        add(L("Завтра о 20:00") to at(1, 20, 0))
                    }
                    opts.forEach { (label, ts) ->
                        Text(label, color = c.text, fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(ts) }.padding(vertical = 12.dp, horizontal = 4.dp))
                    }
                    Text(L("Свій час…"), color = c.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { custom = true }.padding(vertical = 12.dp, horizontal = 4.dp))
                }
            },
            confirmButton = {}, dismissButton = { DvTextButton(onDismiss) { Text(L("Скасувати")) } }
        )
    } else {
        val tp = androidx.compose.material3.rememberTimePickerState(now.get(java.util.Calendar.HOUR_OF_DAY), (now.get(java.util.Calendar.MINUTE) / 5 + 1) * 5 % 60, is24Hour = true)
        DvAlertDialog(
            onDismissRequest = onDismiss, containerColor = c.card,
            title = { Text(L("Свій час")) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row {
                        listOf(false to L("Сьогодні"), true to L("Завтра")).forEach { (v, l) ->
                            Text(l, color = if (tomorrow == v) Color.White else c.text, fontSize = 14.sp,
                                modifier = Modifier.padding(4.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (tomorrow == v) c.brand else SolidColor(c.list)).clickable { tomorrow = v }
                                    .padding(horizontal = 14.dp, vertical = 7.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.TimePicker(tp)
                }
            },
            confirmButton = {
                DvTextButton({
                    var ts = at(if (tomorrow) 1 else 0, tp.hour, tp.minute)
                    if (ts <= System.currentTimeMillis()) ts += 86_400_000L
                    onPick(ts)
                }) { Text(confirm) }
            },
            dismissButton = { DvTextButton(onDismiss) { Text(L("Скасувати")) } }
        )
    }
}

/** Список усіх закріплених: прогорнути, вибрати, відкріпити (з підтвердженням — відкріплення діє в обох). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PinnedSheet(items: List<Msg>, onDismiss: () -> Unit, onOpen: (String) -> Unit, onUnpin: (String) -> Unit, onUnpinAll: () -> Unit) {
    val c = LocalChat.current
    var ask by remember { mutableStateOf<String?>(null) } // id або "*" — усі
    DvSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lu.Pin, null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(L("Закріплені · {0}", items.size), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (items.size > 1) DvTextButton({ ask = "*" }) { Text(L("Відкріпити всі"), color = c.secondary, fontSize = 14.sp) }
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp),
            contentPadding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items.size, key = { items[it].id }) { k ->
                val m = items[k]
                Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.text.copy(alpha = 0.05f))
                    .clickable { onOpen(m.id) }.padding(start = 12.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(32.dp).clip(RoundedCornerShape(2.dp)).background(c.accent.copy(alpha = 0.6f)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Notifier.preview(m), color = c.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(dayLabel(m.ts) + " · " + timeOf(m.ts), color = c.secondary, fontSize = 12.sp)
                    }
                    IconButton({ ask = m.id }) { Icon(Lu.PinOff, L("Відкріпити"), tint = c.secondary, modifier = Modifier.size(20.dp)) }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
    ask?.let { id ->
        DvAlertDialog(
            onDismissRequest = { ask = null }, containerColor = c.card,
            title = { Text(if (id == "*") L("Відкріпити всі ({0})?", items.size) else L("Відкріпити повідомлення?")) },
            text = { Text(L("Його буде відкріплено і в співрозмовника."), color = c.secondary, fontSize = 14.sp) },
            confirmButton = {
                DvTextButton({ ask = null; if (id == "*") onUnpinAll() else onUnpin(id) }) {
                    Text(L("Відкріпити"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { DvTextButton({ ask = null }) { Text(L("Скасувати")) } },
        )
    }
}


/** Плаваюча дата під час гортання — у власній області перемальовування, щоб не чіпати весь чат. */
@Composable
private fun FloatingDate(day: () -> String?, show: () -> Boolean, modifier: Modifier) {
    val c = LocalChat.current
    val d = day()
    val fa by animateFloatAsState(if (show() && d != null) 1f else 0f, tween(220), label = "fd")
    if (fa > 0.01f && d != null) {
        Text(
            d, color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = modifier.padding(top = 8.dp).alpha(fa)
                .glass(RoundedCornerShape(12.dp), strong = true, depth = 8.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}
