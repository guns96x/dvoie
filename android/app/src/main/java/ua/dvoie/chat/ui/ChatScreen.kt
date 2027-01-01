package ua.dvoie.chat.ui

import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import ua.dvoie.chat.L

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.indication
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.onSizeChanged
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectTapGestures
import android.Manifest
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.viewinterop.AndroidView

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
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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

@Composable
fun TypingDots(color: Color, label: String = L("друкує"), size: androidx.compose.ui.unit.TextUnit = 13.sp) {
    val t = rememberInfiniteTransition(label = "dots")
    val p = t.animateFloat(0f, 3f, infiniteRepeatable(tween(1200), RepeatMode.Restart), label = "p")
    val n by remember { androidx.compose.runtime.derivedStateOf { p.value.toInt().coerceIn(0, 2) + 1 } }   // напис міняється тричі на коло, а не щокадру
    // висота — як у решти рядка стану, щоб шапка не смикалась; TalkBack чує саме слово, а не крапки щомиті
    Text(label + ".".repeat(n), color = color, fontSize = size, lineHeight = size * 1.2f, maxLines = 1, modifier = Modifier.clearAndSetSemantics { text = androidx.compose.ui.text.AnnotatedString(label) })
}

/**
 * Текст повідомлення — у двох місцях: у самому полі й у чаті, який про нього дізнається корутиною, трохи згодом. Тут — хто кому що вже сказав.
 * Без цього на повільному телефоні чат повертав у поле свою застарілу копію (губилась щойно набрана літера, а курсор стрибав у кінець), «Надіслати» одразу
 * після набору бачило не весь текст, а поворот екрана відкидав останнє слово.
 */
internal class FieldLink(text: String) {
    private var up = text   // останнє, про що чат і поле домовились
    /** У полі тепер [now]: true — чат цього ще не знає. */
    fun typed(now: String): Boolean = (now != up).also { if (it) up = now }
    /** Чат показує [text]: це його власна зміна (надіслали, правка, чернетка), а не луна набраного. */
    fun foreign(text: String): Boolean = text != up
    fun set(text: String) { up = text }
}

/**
 * Чернетка дочитується з бази, коли чат уже на екрані, і в цю мить людина могла встигнути все. Написала й надіслала — стара чернетка не має вернутись
 * у порожнє поле. Глянула й вийшла — не має стертись: порожнє поле ще не означає, що чернетки немає.
 */
internal class DraftGate {
    private var known = false; private var sent = false
    /** Прочитали [saved]: що покласти в поле; null — нічого. */
    fun read(saved: String?, input: String): String? { known = true; return saved?.takeIf { !sent && input.isEmpty() } }
    fun sent() { sent = true }
    /** Виходять із чату: що записати; null — не чіпати. */
    fun leave(input: String): String? = input.takeIf { known || sent || it.isNotEmpty() }
}

/** Чий екран чату зараз головний: старий, догораючи, не має казати «чат закрито», коли той самий чат уже відкрили знову. */
private object OpenChat { var by: Any? = null }

/** Що зараз робить співрозмовник у цьому чаті: «text» — друкує; null — нічого. */
internal fun busyIn(chatId: String, typing: Map<String, Long>, act: Map<String, Pair<String, Long>>): String? = act[chatId]?.first ?: if (chatId in typing) "text" else null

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
private fun TypingBubble(kind: String, both: Boolean = false) {
    val c = LocalChat.current
    val meet = animateFloatAsState(if (both) 1f else 0f, spring(0.64f, 225f), label = "both")   // «обоє пишуть»: мої крапки підходять до їхніх
    val t = rememberInfiniteTransition(label = "tb")
    val phase = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1100)), label = "ph")
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(Rd.m).background(c.bubbleIn).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (kind != "text") {
                Icon(when (kind) { "voice" -> Lu.Mic; "round" -> Lu.Video; "photo" -> Lu.Image; "video" -> Lu.Video; else -> Lu.Paperclip }, null,
                    tint = c.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
            }
            repeat(3) { i ->
                val lift = { val local = ((phase.value - i * 0.18f) % 1f + 1f) % 1f; if (local < 0.35f) kotlin.math.sin(local / 0.35f * Math.PI).toFloat() else 0f }
                Box(
                    // у спокої — контрастний другорядний колір (видно в будь-якій темі), у стрибку — акцент
                    Modifier.padding(horizontal = 2.dp).size(8.dp).graphicsLayer { translationY = -5.dp.toPx() * lift() }
                        .drawBehind { drawCircle(androidx.compose.ui.graphics.lerp(c.secondary, c.accent, lift())) }
                )
            }
        }
        val near by remember { androidx.compose.runtime.derivedStateOf { meet.value > 0.01f } }
        if (near) Row(Modifier.padding(start = 4.dp).graphicsLayer { translationX = (1f - meet.value) * 90.dp.toPx(); alpha = meet.value.coerceIn(0f, 1f) }
            .clip(Rd.m).background(c.outBrush).padding(horizontal = 14.dp, vertical = 12.dp).semantics { contentDescription = L("Ви теж пишете") }) {
            repeat(3) { i -> Box(Modifier.padding(horizontal = 2.dp).size(8.dp).graphicsLayer { val q = ((phase.value - (2 - i) * 0.18f) % 1f + 1f) % 1f; translationY = if (q < 0.35f) -5.dp.toPx() * kotlin.math.sin(q / 0.35f * Math.PI).toFloat() else 0f }
                .clip(CircleShape).background(c.textOut.copy(alpha = 0.8f))) }
        }
    }
}

@Composable
private fun UnreadDivider() {
    val c = LocalChat.current
    // Тонка лінія кольором акценту, як роздільник дати — капсула з рамкою виглядала як кнопка (аудит 07.12)
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val line = c.accent.copy(alpha = 0.45f)
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, line))))
        Text(L("Непрочитані повідомлення"), color = c.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.plate().padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(line, Color.Transparent))))
    }
}

@Composable
fun ChatScreen(nav: NavController, chatId: String) {
    val chat by remember(Repo.dao, chatId) { Repo.dao.chatFlow(chatId) }.collectAsState(initial = Repo.chatSeen[chatId])
    // Чату вже немає (видалили, вийшли з групи, старе сповіщення чи ярлик) — не показуємо порожню шапку з «?»
    val ctx = LocalContext.current
    LaunchedEffect(chatId) {
        if (Repo.dao.chat(chatId) == null) {
            delay(400)
            if (Repo.dao.chat(chatId) == null) {
                Toast.makeText(ctx, L("Цього чату вже немає"), Toast.LENGTH_SHORT).show()
                nav.back()
            }
        }
    }
    val members = remember(chat?.members, chat?.kind) { if (chat?.isGroup == true || ua.dvoie.chat.data.Groups.isGroupId(chatId)) ua.dvoie.chat.data.Groups.members(chat) else null }
    androidx.compose.runtime.CompositionLocalProvider(LocalGroup provides members) { ChatScreenInner(nav, chatId) }
}

private const val HEAD = 400
/**
 * Історія чату: спершу найновіші [HEAD], одразу за ними — вся. На 10 тисячах повідомлень повне читання — пів секунди порожнього екрана, перші 400 — мить.
 * Одразу вся — коли людину чекають глибше: найстаріше непрочитане, перехід до давнього, повернення на місце [at] у старій переписці.
 *
 * Далі так само: кожна зміна (надіслали, галочка, реакція) спершу перечитує лише найновіші й стає на екран за мить, а вся історія
 * наздоганяє слідом і не частіше, ніж раз на [REST] мс. Раніше в довгому чаті своє ж повідомлення з'являлось за пів секунди після «Надіслати».
 *
 * І лише коли в давньому справді щось змінилось: це каже сама база ([ua.dvoie.chat.data.Deep]). Межа — середина найновіших, тож доки їхній хвіст її торкається,
 * кожен рядок або в найновіших, або під наглядом; перейшли межу (двісті нових) — читаємо все й ставимо нову.
 */
internal fun history(chatId: String, at: Int): kotlinx.coroutines.flow.Flow<List<Msg>> = kotlinx.coroutines.flow.channelFlow {
    val d = Repo.dao; val lock = kotlinx.coroutines.sync.Mutex()
    var head = emptyList<Msg>(); var all: List<Msg>? = null; var first = true; var floor = Long.MIN_VALUE; var seen: Long? = null
    val again = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    launch { try { for (x in again) {
        // лічильник беремо до читання: що зміниться, поки читаємо, — буде прочитане ще раз
        val f = lock.withLock { head.getOrNull(HEAD / 2)?.ts } ?: Long.MAX_VALUE; val n = d.deepFrom(chatId, f)
        val fresh = d.allIn(chatId); fullReads.incrementAndGet()
        lock.withLock { all = fresh; floor = f; seen = n; send(joined(head, fresh)) }   // поки читали, найновіші могли змінитись — вони важливіші
        delay(REST)
    } } finally { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { d.deepOff(chatId) } } } }
    d.headOf(chatId, HEAD).collect { h ->
        val rest = lock.withLock {
            head = h; val old = all
            when {
                h.size < HEAD -> { all = h; seen = null; send(h); false }   // увесь чат і є
                // з'єднане лишаємо собі: що вийшло з найновіших, збереже свій останній вигляд
                old != null -> { val j = joined(h, old); all = j; send(j); seen == null || h.last().ts > floor || d.deepN(chatId) != seen }
                first && at < HEAD - 100 && listOfNotNull(d.firstUnseen(chatId)?.id, ChatJump.id(chatId), Spots.of(chatId, h.firstOrNull()?.id)?.first).all { id -> h.any { it.id == id } } -> { send(h); true }
                else -> true
            }
        }
        first = false
        if (rest) again.trySend(Unit)
    }
}
private const val REST = 700L
/** Скільки разів історію прочитано цілком (для тесту швидкодії). */
internal val fullReads = java.util.concurrent.atomic.AtomicInteger()

/**
 * Усе, що екран чату рахує з історії, — уже готове. Раніше це рахувалось у потоці екрана на кожну галочку: у чаті на 10 тисяч повідомлень — десятки
 * мілісекунд посеред гортання. [anchor] — перше непрочитане: чат відкривається на ньому. Вхідна капсула, доки не настала дата, — без вмісту.
 */
@androidx.compose.runtime.Immutable
internal class ChatView(val raw: List<Msg>, val anchor: String?, tick: Long) {
    val msgs: List<Msg> = if (raw.none { it.openAt > tick }) raw else raw.map { Capsules.sealedView(it, tick) }
    val byId: Map<String, Msg> = HashMap<String, Msg>(msgs.size * 2).also { m -> msgs.forEach { x -> m[x.id] = x } }
    val feed = ua.dvoie.chat.data.Albums.Feed(msgs, anchor)
    /** Не надіслались («!»). */
    val failed = msgs.filter { it.fromMe && it.status == -1 && !it.deleted }
    val unheard = Unheard.ready(msgs.filter { !it.fromMe && !it.played && !it.once && (it.type == "voice" || it.type == "round" || it.type == "video" && it.ts > Unheard.videoSince) }).size
    /** Коли відкриється найближча капсула. */
    val nextOpen: Long? = raw.filter { it.openAt > tick }.minOfOrNull { it.openAt }
}
private val NO_VIEW = ChatView(emptyList(), null, 0L)

/** Де в повідомленні шукати слова: текст, підпис під фото, розшифровка голосового, назва файла. Без одноразових і запечатаних капсул: лічильник збігів видав би, що в них. */
internal fun searchable(m: Msg): String? = if (m.once || Capsules.sealed(m)) null else when (m.type) {
    "text" -> m.text
    "image", "video" -> m.text
    "voice", "round" -> m.transcript
    "file" -> listOfNotNull(m.fileName, m.text).joinToString("\n")
    else -> null
}
internal fun findIn(msgs: List<Msg>, q: String): List<String> = msgs.filter { m -> searchable(m)?.let { RichText.plain(it, false).contains(q, ignoreCase = true) } == true }.map { it.id }

/** Найновіші [head] і все, що давніше за них, із [all]. */
private fun joined(head: List<Msg>, all: List<Msg>): List<Msg> {
    if (head.size < HEAD) return head   // коротка (зокрема порожня: чат щойно очистили) — це вже все; [all] міг бути прочитаний раніше
    val last = head.last(); val ids = head.mapTo(HashSet()) { it.id }   // капсула чи відкладене переїжджають із давніх у нові — вдруге не показуємо
    return head + all.filter { (it.ts < last.ts || it.ts == last.ts && it.id < last.id) && it.id !in ids }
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
    // перший кадр — з того, що вже показав список чатів (інакше шапка порожня й аватар «перелітає» знаком питання)
    val chat by remember(Repo.dao, chatId) { Repo.dao.chatFlow(chatId) }.collectAsState(initial = Repo.chatSeen[chatId])
    // null — ще вантажиться (інакше на мить видно картку «Привітайтесь першими» у чаті з перепискою)
    // Запит — один на чат: без remember кожне перемальовування (і кожна літера в полі) читало всю історію наново. Однаковий результат
    // (змінилось щось в іншому чаті) далі не пускаємо, а порівнюємо не в потоці екрана.
    val listState = rememberLazyListState(); val speed = rememberScrollSpeed(listState); val listDensity = androidx.compose.ui.platform.LocalDensity.current.density
    // Капсули часу: щойно якась відкрилась — перерахунок
    var capTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val viewOrNull by remember(Repo.dao, chatId) {
        val at = listState.firstVisibleItemIndex
        kotlinx.coroutines.flow.flow {
            val anchor = Repo.dao.firstUnseen(chatId)?.id
            emitAll(combine(history(chatId, at).distinctUntilChanged(), androidx.compose.runtime.snapshotFlow { capTick }) { raw, t -> ChatView(raw, anchor, t) })
        }.conflate().flowOn(kotlinx.coroutines.Dispatchers.Default)
    }.collectAsState(initial = null)
    val view = viewOrNull ?: NO_VIEW
    val rawMsgsOrNull = viewOrNull?.raw
    val msgs = view.msgs
    val asked = remember(chatId) { android.os.SystemClock.uptimeMillis() }
    LaunchedEffect(viewOrNull != null) { if (viewOrNull != null) ua.dvoie.chat.data.Metrics.time(if (msgs.size > 2_000) "chat_open_big" else "chat_open", android.os.SystemClock.uptimeMillis() - asked) }   // скільки людина чекає на переписку
    LaunchedEffect(view.nextOpen, capTick) {
        val next = view.nextOpen ?: return@LaunchedEffect
        kotlinx.coroutines.delay((next - System.currentTimeMillis()).coerceIn(500, 3_600_000L))
        capTick = System.currentTimeMillis()
        // капсула відкрилась просто зараз — переносимо її в кінець чату
        runCatching { Capsules.release(ctx) }
    }
    // Лише про цей чат: раніше весь екран перебудовувався, коли хтось «друкував» чи з'являвся в мережі деінде. Гасить «друкує…» сам Repo (6 с)
    val peerBusy = remember(chatId) { combine(Repo.typing, Repo.activity) { t, a -> busyIn(chatId, t, a) }.distinctUntilChanged() }
        .collectAsState(initial = busyIn(chatId, Repo.typing.value, Repo.activity.value)).value
    val scope = rememberCoroutineScope()

    var input by rememberSaveable { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<Msg?>(null) }
    var editing by remember { mutableStateOf<Msg?>(null) }
    // Що було в полі до «Редагувати»: після правки чи скасування повертаємо, а не губимо недописане
    var preEdit by rememberSaveable { mutableStateOf<String?>(null) }
    // Поворот екрана перестворює його: текст у полі зберігався, а те, ЩО з ним робили (правка, відповідь), — ні, і правка йшла новим повідомленням
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var replyId by rememberSaveable { mutableStateOf<String?>(null) }
    var restored by remember { mutableStateOf(editingId == null && replyId == null) }   // нема чого повертати — «Надіслати» працює з першої ж миті
    LaunchedEffect(Unit) {
        replyId?.let { id -> replyTo = Repo.dao.msg(id)?.takeIf { !it.deleted } }
        editingId?.let { id ->
            editing = Repo.dao.msg(id)?.takeIf { !it.deleted }
            if (editing == null) Toast.makeText(ctx, L("Повідомлення, яке ви правили, вже видалено"), Toast.LENGTH_LONG).show()
        }
        restored = true
    }
    androidx.compose.runtime.SideEffect { if (restored) { editingId = editing?.id; replyId = replyTo?.id } }
    // «Пізніше» (📎): наступне повідомлення будь-якого типу піде в цей час (>0) або коли співрозмовник буде в мережі (-1)
    var armedAt by rememberSaveable(chatId) { androidx.compose.runtime.mutableLongStateOf(0L) }
    var laterOpen by remember { mutableStateOf(false) }
    fun laterToast(at: Long) {
        Toast.makeText(ctx, if (at == -1L) L("Буде надіслано, щойно {0} з'явиться в мережі", chat?.peerName ?: L("співрозмовник"))
            else L("Заплановано на {0} о {1}", dayLower(dayLabel(at)), timeOf(at)), Toast.LENGTH_SHORT).show()
    }
    /** Час для медіа, що надсилається зараз: якщо «Пізніше» взведено — забираємо його (діє на одне повідомлення). */
    fun takeArmed(): Long = armedAt.also { if (it != 0L) { armedAt = 0L; laterToast(it) } }
    var menuFor by remember { mutableStateOf<Msg?>(null) }
    var deleteFor by remember { mutableStateOf<Msg?>(null) }
    var onceView by remember { mutableStateOf<Msg?>(null) }
    val byId = view.byId

    // чернетка — з бази, а не з першого кадру: він буває зі старого списку, і вже надіслане поверталося в поле
    val gate = remember(chatId) { DraftGate() }
    LaunchedEffect(chatId) { gate.read(Repo.draftOf(chatId), input)?.let { input = it } }
    // посеред редагування в полі — текст старого повідомлення; чернетка — те, що було до нього
    val keepDraft by androidx.compose.runtime.rememberUpdatedState { gate.leave(if (editing != null) preEdit ?: "" else input)?.let { d -> Repo.keepDraft(chatId, d) }; Unit }
    val left = remember(chatId) { booleanArrayOf(false) }   // уже записали, коли екран перестав бути головним
    DisposableEffect(chatId) {
        AudioPlayer.onStart = { id -> Repo.markPlayed(id) }
        // рація сама грає лише те, що щойно сказали: інакше після чужого заговорило б моє власне
        AudioPlayer.next = { id -> if (ChatJump.stopsAfter(id)) null
            // наступне — з того чату, де почали слухати, навіть якщо відкрили інший
            else Repo.dao.msg(id)?.takeIf { !ua.dvoie.chat.call.Radio.on(it.chatId) }?.let { cur -> Repo.dao.nextVoice(cur.chatId, cur.ts) }?.let { it.id to it.localPath!! } }
        ua.dvoie.chat.media.RoundPlayer.next = { id ->
            if (ChatJump.stopsAfter(id)) null else Repo.dao.msg(id)?.let { cur -> Repo.dao.nextRound(cur.chatId, cur.ts) }?.let { n ->
                if (!n.fromMe) Repo.markPlayed(n.id)
                Triple(n.id, n.localPath!!, if (n.fromMe) L("Ви") else ((if (n.chatId == chatId) chat else Repo.dao.chat(n.chatId))?.peerName ?: L("Кружечок")))
            }
        }
        Repo.activeChat = chatId; OpenChat.by = gate
        Notifier.cancel(ctx, chatId)
        onDispose {
            if (OpenChat.by === gate) { OpenChat.by = null; if (Repo.activeChat == chatId) Repo.activeChat = null }
            if (!left[0]) keepDraft()
        }
    }
    // Торкнулися ще не завантаженого або сповіщення про кружечок — вмикаємо, щойно файл готовий (і код уже введено)
    val soon by androidx.compose.runtime.rememberUpdatedState(msgs)
    DisposableEffect(chatId) { onDispose { ua.dvoie.chat.media.PlaySoon.leave(soon) } }
    LaunchedEffect(ua.dvoie.chat.media.PlaySoon.wanted, msgs, AppLock.covered) {
        if (AppLock.covered) return@LaunchedEffect
        val m = ua.dvoie.chat.media.PlaySoon.take(msgs) ?: return@LaunchedEffect
        val cur = chat
        val who = if (m.fromMe) L("Ви") else if (cur?.isGroup == true) memberName(ua.dvoie.chat.data.Groups.members(cur).firstOrNull { it.uid == m.sender }) else cur?.peerName ?: L("Кружечок")
        when (m.type) {
            "voice" -> if (AudioPlayer.state.value.let { it.id != m.id || !it.playing }) AudioPlayer.toggle(m.id, m.localPath!!, who, m.chatId)
            "round" -> ua.dvoie.chat.media.RoundPlayer.play(m.id, m.localPath!!, m.chatId, who) { if (!m.fromMe) Repo.markPlayed(m.id) }
            else -> openMedia(ctx, nav, m)
        }
    }
    // Перше непрочитане: чат відкривається саме на ньому, з розділювачем «Непрочитані повідомлення».
    val unreadAnchor = view.anchor
    val anchorReady = viewOrNull != null
    var initialDone by remember { mutableStateOf(false) }
    var newWhileAway by remember { mutableIntStateOf(0) }
    var highlightId by remember { mutableStateOf<String?>(null) }
    // рядки стрічки: кілька фото поспіль — один рядок-альбом; усі переходи до повідомлення — за індексами feed, а не msgs
    val feed = view.feed
    val ch = chat
    val typingOffset = if (peerBusy != null) 1 else 0
    // Бульбашка «друкує…» стає під останнім повідомленням. Стрічка тримається за нього, тож нова опинялась нижче — за полем вводу, видно було самий верх (відео власника, 31.12.2026).
    // Ми внизу — просимо показати низ у тій самій розкладці: повідомлення м'яко поступаються місцем ([animateItem]). Гортають вище — нічого не чіпаємо.
    val busyNow = peerBusy != null; val wasBusy = remember(chatId) { booleanArrayOf(busyNow) }
    if (busyNow != wasBusy[0]) {
        wasBusy[0] = busyNow
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { if (busyNow && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 24 && !listState.isScrollInProgress) listState.requestScrollToItem(0) }
    }
    val peerId = ch?.peerUid.orEmpty()
    val pr = Repo.presence.at(peerId)
    val showDown by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }

    LaunchedEffect(anchorReady) { if (anchorReady) Frames.ready("_chat") }   // відкрили зі сповіщення: інакше «запуск» рахувався б аж до повернення в список
    LaunchedEffect(anchorReady, msgs.isNotEmpty()) {
        if (!anchorReady || initialDone || msgs.isEmpty()) return@LaunchedEffect
        // Просили конкретне повідомлення («Показати в чаті», сповіщення) — чат відразу відкривається на ньому, а не гортає з кінця
        val asked = ChatJump.id(chatId)?.takeIf { id -> msgs.any { it.id == id } }
        if (asked != null) listState.showRow(feed.indexOf(asked) + typingOffset)
        else if (unreadAnchor != null) feed.indexOf(unreadAnchor).let { if (it > 2) listState.scrollToItem(it + typingOffset) }
        else Spots.of(chatId, msgs.firstOrNull()?.id)?.let { (id, off) -> feed.indexOf(id).let { if (it > 2) listState.scrollToItem(it + typingOffset, off) } }
        initialDone = true
    }
    val rowNow by androidx.compose.runtime.rememberUpdatedState { if (!initialDone || listState.firstVisibleItemIndex <= 2) null else feed.items.getOrNull(listState.firstVisibleItemIndex - typingOffset)?.id }
    val newestNow by androidx.compose.runtime.rememberUpdatedState(msgs.firstOrNull()?.id)
    val keepSpot by androidx.compose.runtime.rememberUpdatedState { if (initialDone) Spots.keep(chatId, rowNow(), listState.firstVisibleItemScrollOffset, newestNow) }
    DisposableEffect(chatId) { onDispose { if (!left[0]) keepSpot() } }
    // «Прочитано» — лише коли чат справді перед очима: екран увімкнено (RESUMED), немає блокування кодом,
    // і чат прогорнутий донизу, де нові повідомлення. Інакше (заблокований телефон, гортає старе) — не позначаємо.
    val lc = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lc.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(lc) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resumed = true; left[0] = false }
            // місце — одразу, а не коли екран догорить: повернулися в чат швидше — і його ще не було записано (01.01.2027)
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { resumed = false; keepSpot(); keepDraft(); left[0] = true }
        }
        lc.addObserver(obs)
        onDispose { lc.removeObserver(obs); if (OpenChat.by === gate && Repo.viewing == chatId) Repo.viewing = null }
    }
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 2 } }
    // почали чи спинили гортати, відійшли від низу — стежимо збоку: читання тут перебудовувало весь екран посеред руху
    LaunchedEffect(chatId) { androidx.compose.runtime.snapshotFlow { resumed && atBottom && viewOrNull != null /* сам стан, а не anchorReady: той — значення на мить запуску */ && !AppLock.covered }.collectLatest { now ->
        Repo.viewing = if (now) chatId else if (OpenChat.by === gate && Repo.viewing == chatId) null else Repo.viewing
        if (now) Repo.markRead(chatId)
    } }
    val lastTop = remember(chatId) { arrayOfNulls<String>(1) }
    LaunchedEffect(msgs.firstOrNull()?.id, anchorReady) {
        if (!anchorReady) return@LaunchedEffect
        val before = lastTop[0]; lastTop[0] = msgs.firstOrNull()?.id
        if (Repo.viewing == chatId) Repo.markRead(chatId)
        val top = msgs.firstOrNull() ?: return@LaunchedEffect
        if (!initialDone) return@LaunchedEffect
        // Чат щойно відкрили: нового ще не було, місце вже обрано вище. Своє останнє повідомлення тут зривало донизу того, хто повернувся дочитати (01.01.2027)
        if (before == null) return@LaunchedEffect
        // Де людина стояла ДО нових рядків: кілька повідомлень однією миттю відсували її від низу, і чат уважав, що гортають старе (Galaxy A35, 31.12.2026)
        val info = listState.layoutInfo.visibleItemsInfo; val first = listState.firstVisibleItemIndex
        val at = (info.firstOrNull { it.index == first }?.key as? String)?.let { feed.indexOf(it) }?.takeIf { it >= 0 } ?: first
        if (staysDown(at, before?.let { feed.indexOf(it) } ?: 0, info.size)) listState.animateScrollToItem(0) else if (top.fromMe) listState.flyDown(speed, listDensity, scope)   // своє надіслане — видно, хоч би де в чаті були
        else newWhileAway++
    }
    LaunchedEffect(chatId) { androidx.compose.runtime.snapshotFlow { showDown }.collect { if (!it) newWhileAway = 0 } }
    // «Розмова почалася»: у нас на очах у чаті стало двоє співрозмовників — один раз за чат (ui/Touches.kt → FirstReply)
    var bridge by remember(chatId) { mutableStateOf<String?>(null) }
    val voices = remember(chatId) { intArrayOf(-1) }
    LaunchedEffect(rawMsgsOrNull) {
        val all = rawMsgsOrNull ?: return@LaunchedEffect
        val n = if (all.size > 40) 9 else all.filter { it.type != "sys" && it.type != "call" }.distinctBy { if (it.fromMe) "" else it.sender ?: "?" }.size
        val sp = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (voices[0] == 1 && n == 2 && !sp.getBoolean("met_$chatId", false)) { sp.edit().putBoolean("met_$chatId", true).apply(); bridge = all.first().id }
        voices[0] = n
    }
    // «В один голос»: двоє написали те саме слово за кілька секунд — бульбашки на мить зустрічаються
    var chorus by remember(chatId) { mutableStateOf<Pair<String, String>?>(null) }
    val chorusMove = remember(chatId) { UnisonMove() }; val chorusView = LocalView.current
    LaunchedEffect(msgs.firstOrNull()?.id) {
        val a = msgs.getOrNull(0) ?: return@LaunchedEffect; val b = msgs.getOrNull(1) ?: return@LaunchedEffect
        if (!initialDone || System.currentTimeMillis() - a.ts > 6_000 || !Unison.same(a, b)) return@LaunchedEffect
        chorus = a.id to b.id; delay(320)   // обидві бульбашки вже стали на місце
        try { chorusMove.play(chorusView) } finally { chorus = null }
    }
    var thatDay by remember(chatId) { mutableLongStateOf(0L) }      // відкрили спогад: показуємо «той самий день»
    var backToday by remember(chatId) { mutableStateOf(false) }     // і кнопку «До сьогодні», поки не повернулись
    LaunchedEffect(chatId) { androidx.compose.runtime.snapshotFlow { atBottom && thatDay == 0L }.collect { if (it) backToday = false } }

    // Плаваюча дата: з'являється під час прокрутки й ховається, коли зупинились.
    val latestById by rememberUpdatedState(byId)
    // Швидші тапи в чаті: довге натискання ~0,28 с (системне на OnePlus ~0,5 с), подвійний тап чекаємо менше.
    val baseCfg = androidx.compose.ui.platform.LocalViewConfiguration.current
    val fastTaps = remember(baseCfg) {
        object : androidx.compose.ui.platform.ViewConfiguration by baseCfg {
            // хто в налаштуваннях телефона просив довшу затримку (тремтять руки) — тому її й лишаємо
            override val longPressTimeoutMillis: Long get() = if (baseCfg.longPressTimeoutMillis > 500L) baseCfg.longPressTimeoutMillis else 330L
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
    LaunchedEffect(listState) { androidx.compose.runtime.snapshotFlow { listState.isScrollInProgress }.collectLatest { if (it) showFloat = true else { delay(1200); showFloat = false } } }

    // Наступний кружечок почав грати сам — прокручуємо до нього, якщо його не видно
    // лише номер: повний стан міняється 12 разів на секунду, і стільки ж разів перебудовувався весь екран
    val roundNow by remember { ua.dvoie.chat.media.RoundPlayer.state.map { it.id }.distinctUntilChanged() }.collectAsState(initial = ua.dvoie.chat.media.RoundPlayer.state.value.id)
    var lastRound by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(roundNow) {
        val id = roundNow ?: return@LaunchedEffect   // між кружечками стан на мить порожній — не скидаємо попередній
        val prev = lastRound
        lastRound = id
        if (prev == null || id == prev) return@LaunchedEffect
        val idx = feed.indexOf(id)
        if (idx < 0) return@LaunchedEffect
        val target = idx + typingOffset
        val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == target }
        if (!visible) listState.animateScrollToItem(target)
    }

    fun jumpTo(id: String) {
        val idx = feed.indexOf(id)
        if (idx < 0) { Toast.makeText(ctx, L("Повідомлення недоступне"), Toast.LENGTH_SHORT).show(); return }
        scope.launch {
            listState.showRow(idx + typingOffset)
            highlightId = id
            delay(1600)
            if (highlightId == id) highlightId = null
        }
    }

    // Попросили відкрити саме це повідомлення (помічник, список медіа).
    // Чекаємо початкового позиціювання, інакше воно відкине чат назад до останнього повідомлення.
    LaunchedEffect(msgs.isNotEmpty(), initialDone, ChatJump.id(chatId), ChatJump.id(chatId)?.let { it in byId }) {   // останнє: попросили давнє, а поки завантажено лише найновіші 400
        val target = ChatJump.id(chatId); val memory = ChatJump.memory(chatId); val answer = ChatJump.reply(chatId)
        if (initialDone && target != null && msgs.any { it.id == target }) { ChatJump.done(); if (memory > 0L) { thatDay = memory; backToday = true }; ChatJump.landed = target.takeIf { it == AudioPlayer.state.value.id || it == ua.dvoie.chat.media.RoundPlayer.state.value.id }; if (answer) { if (editing != null) { input = preEdit ?: ""; preEdit = null; editing = null }; replyTo = msgs.firstOrNull { it.id == target } }; jumpTo(target) }
    }

    var datePick by remember { mutableStateOf(false) }
    val saver = ua.dvoie.chat.media.rememberSaver()
    // Редактор зображення: File (з чату) або Uri (з галереї) — результат надсилається в цей чат
    var editImage by remember { mutableStateOf<Any?>(null) }
    var remindFor by remember { mutableStateOf<Msg?>(null) }
    remindFor?.let { rm ->
        var tell by rememberSaveable(rm.id) { mutableStateOf(false) }   // щоразу наново: приватне «нагадати» не має написати комусь через давній вибір в іншому чаті
        val can = !rm.fromMe && ch?.let { ua.dvoie.chat.data.Groups.canSendTo(it) } == true
        ScheduleDialog(onDismiss = { remindFor = null }, title = L("Коли нагадати?"), confirm = L("Нагадати"), extra = if (!can) null else ({
            Row(Modifier.fillMaxWidth().clip(Rd.s).toggleable(tell, role = androidx.compose.ui.semantics.Role.Switch) { tell = it }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Написати, що відповім у цей час"), color = c.text, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
                OnOff(tell) }
        })) { at ->
            if (can && tell) { Repo.sendText(chatId, "👀 " + L("Бачу, відповім {0} о {1}", dayLower(dayLabel(at)), timeOf(at)), rm.id, mode = false); ua.dvoie.chat.data.Metrics.count("promise") }
            val who = if (rm.fromMe) L("Ви") else ch?.peerName ?: L("Співрозмовник")
            val body = (rm.text ?: rm.transcript)?.takeIf { rm.type == "text" || rm.transcript != null } ?: ua.dvoie.chat.push.Notifier.preview(rm)
            ua.dvoie.chat.data.Reminders.remindMsg(ctx, chatId, rm.id, at, "$who: ${RichText.plain(body).take(300)}")
            Toast.makeText(ctx, L("Нагадаю {0} о {1}", dayLower(dayLabel(at)), timeOf(at)), Toast.LENGTH_SHORT).show()
            remindFor = null
        }
    }
    readInfo?.let { rm -> GroupReadDialog(chatId, rm.ts, rm.id) { readInfo = null } }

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
    // поки відкрите одноразове — теж без скріншотів і запису екрана
    val onceOpen = Once.open.isNotEmpty()
    androidx.compose.runtime.DisposableEffect(secureChat, onceOpen) {
        val act = ctx as? android.app.Activity
        if (secureChat || onceOpen) act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { act?.let { AppLock.applyWindow(it) } }
    }
    // вийшли з чату чи згорнули застосунок — відкриті одноразові зникають (вхідні стираються в обох)
    androidx.compose.runtime.DisposableEffect(chatId) { onDispose { Once.closeAll() } }
    val onceLife = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(onceLife) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) Once.closeAll() }
        onceLife.lifecycle.addObserver(obs)
        onDispose { onceLife.lifecycle.removeObserver(obs) }
    }
    if (ttlDlg) GlassDialog(
        onDismissRequest = { ttlDlg = false },
        title = { Text(L("Автовидалення")) },
        text = {
            Column {
                Text(L("Повідомлення зникатимуть в обох через вибраний час після надсилання."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(8.dp))
                ChatSafety.ttlOptions.forEach { (ms, label) ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable {
                        ttlDlg = false; Repo.setChatTtl(chatId, ms)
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
    if (datePick) {
        val st = androidx.compose.material3.rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            })
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = { datePick = false },
            confirmButton = {
                TextButton({
                    datePick = false
                    val sel = st.selectedDateMillis ?: return@TextButton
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
            dismissButton = { TextButton({ datePick = false }) { Text(L("Скасувати")) } },
            colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = c.card),
        ) { HideWhenLocked(); androidx.compose.material3.DatePicker(st, showModeToggle = false,
            colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = c.card)) }
    }

    // Картка посилання: підтягуємо, коли в тексті з'являється посилання (можна прибрати хрестиком).
    var linkCard by remember { mutableStateOf<ua.dvoie.chat.data.LinkPreview.Card?>(null) }
    var dismissedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(input) {
        val url = ua.dvoie.chat.data.LinkPreview.firstUrl(input)
        if (url == null || Prefs.lowData.value) { linkCard = null; dismissedUrl = null; return@LaunchedEffect }
        if (linkCard?.url != url) linkCard = null   // адресу змінили — стара картка до неї не стосується
        if (url == dismissedUrl || linkCard?.url == url) return@LaunchedEffect
        delay(600)
        linkCard = ua.dvoie.chat.data.LinkPreview.fetch(url)
    }

    // Поки відповідали, повідомлення змінили — цитата показує нове; видалили — цитати вже немає, а чернетка лишається
    // питаємо саму базу, а не завантажене вікно (перші 400): після повороту екрана відповідь на давнє «видалялась» сама (Astra, 30.12)
    val quoteLive by androidx.compose.runtime.produceState<Pair<String, Msg?>?>(null, replyTo?.id) {
        replyTo?.id?.let { id -> Repo.dao.msgFlow(id).collect { m -> value = id to m?.takeIf { !it.deleted } } } }
    val quoted = replyTo?.let { r -> quoteLive.let { if (it?.first == r.id) it.second else byId[r.id] } }
    val quoteChanged = replyTo != null && quoted != null && quoted.type == "text" && quoted.text != replyTo?.text
    val quoteGone = replyTo != null && quoteLive?.first == replyTo?.id && quoted == null
    val quoteView = LocalView.current
    LaunchedEffect(quoted?.text, quoteGone) {
        if (quoteChanged) Haptic.threshold(quoteView)
        if (quoteGone) { replyTo = null; Toast.makeText(ctx, L("Повідомлення, на яке ви відповідали, видалено. Чернетка на місці"), Toast.LENGTH_LONG).show() }
    }
    var iType by remember { mutableStateOf(false) }   // я зараз набираю — для «обоє пишуть»
    LaunchedEffect(input) { if (input.isEmpty()) iType = false else { iType = true; delay(1_600); iType = false } }
    // Те саме посилання вже було в цьому чаті
    var oldLink by remember { mutableStateOf<Msg?>(null) }; var oldFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(input) {
        val url = ua.dvoie.chat.data.LinkPreview.firstUrl(input)
        if (url != oldFor) { oldLink = null; oldFor = url }
        if (url == null || editing != null) { oldLink = null; return@LaunchedEffect }
        delay(300)
        val all = msgs; oldLink = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Smart.sameLink(all, url) }
    }
    var cutFrom by remember { mutableStateOf<Msg?>(null) }
    cutFrom?.let { m -> SelectSheet(remember(m.id) { RichText.plain(m.text!!, hideSpoilers = true) }, { cutFrom = null },
        // «у третьому реченні не зрозумів»: відповідь із самим уривком. Звичайний текст, тож і стара версія його покаже
        if (editing != null || (chat?.let { ua.dvoie.chat.data.Groups.canSendTo(it) } != true)) null else { part -> cutFrom = null; replyTo = m; input = "«$part»\n$input" }) }
    var reading by remember { mutableStateOf<Msg?>(null) }
    reading?.let { ReadScreen(it.id, androidx.compose.ui.text.AnnotatedString(RichText.plain(it.text ?: "", true)), secureChat) { reading = null } }
    var digitsOf by remember { mutableStateOf<List<String>?>(null) }
    digitsOf?.let { DigitsScreen(it, secureChat) { digitsOf = null } }

    var planOpen by rememberSaveable { mutableStateOf(false) }; var askOpen by rememberSaveable { mutableStateOf(false) }
    if (askOpen) AskSheet(isGroup, if (editing == null) input.trim() else "", { askOpen = false }) { t, p -> val typed = editing == null && input.isNotBlank() && t.startsWith(input.trim())
        Repo.sendText(chatId, t, null, preview = p, mode = false, fromField = typed)
        if (typed) { gate.sent(); input = ""; linkCard = null; dismissedUrl = null } }   // набране стало питанням
    CallSoon.sos?.takeIf { it.first == chatId && !AppLock.covered }?.let { (_, id) -> chat?.let { SosDialog(it, id) { CallSoon.sos = null } } }
    var duoOpen by rememberSaveable { mutableStateOf(false) }
    if (duoOpen) DuoSheet(chatId) { duoOpen = false }
    var toSend by rememberSaveable { mutableStateOf(emptyList<String>()) }
    if (toSend.isNotEmpty() && restored) {
        val canSay = editing == null && !onceMode
        SendPreview(remember(toSend) { toSend.map { android.net.Uri.parse(it) } }, if (canSay) input.trim() else "", canSay, ch?.peerName ?: "",
            note = if (armedAt == -1L) L("коли {0} буде в мережі", ch?.peerName ?: L("співрозмовник")) else if (armedAt != 0L) L("{0} о {1}", dayLower(dayLabel(armedAt)), timeOf(armedAt)) else if (onceMode) L("Одноразове") else null, onCancel = { typed -> toSend = emptyList(); if (canSay && typed != input.trim()) input = typed }) { uris, said ->
            toSend = emptyList(); val at = takeArmed()   // кілька фото разом — усі в один час
            Repo.sendAlbum(chatId, uris, replyTo?.id, sendAt = at, caption = said.ifEmpty { null })
            // підпис стерли — фото йде без тексту, а набране лишається в полі
            if (canSay && said.isNotEmpty()) { gate.sent(); input = ""; linkCard = null; dismissedUrl = null }
            replyTo = null
        }
    }
    var wallOpen by rememberSaveable { mutableStateOf(false) }   // фото вибирають в іншому застосунку: панель має пережити перестворення екрана
    if (wallOpen) BackdropSheet(chatId) { wallOpen = false }
    LaunchedEffect(chatId) { ua.dvoie.chat.data.withFallback(Unit) { ua.dvoie.chat.data.SharedWall.late(chatId) } }
    if (ch?.isGroup == false) DuoHost(chatId, ch!!.peerName)
    if (planOpen) PlanSheet({ planOpen = false }) { t, p -> if (!Repo.onceFor(chatId)) Repo.sendText(chatId, t, null, preview = p, mode = false) }
    val recBusy = remember { mutableStateOf(false) }   // пишемо голосове чи кружечок або слухаємо перед надсиланням
    fun startEdit(m: Msg) {
        if (recBusy.value) { Toast.makeText(ctx, L("Спершу надішліть або видаліть запис"), Toast.LENGTH_SHORT).show(); return }
        if (editing == null) preEdit = input; editing = m; replyTo = null; input = m.text ?: "" }
    fun endEdit() { if (editing != null) { input = preEdit ?: ""; preEdit = null; editing = null } }

    var onceCheck by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }   // «одноразове»: перевіряємо версії співрозмовників
    fun sendCurrent(silent: Boolean, at0: Long, openAt: Long = 0L, urgent: Boolean = false, once: Boolean = false, onceSec: Int = 0) {
        val t = input.trim()
        if (t.isEmpty() || !restored) return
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
            Repo.sendText(chatId, t, replyTo?.id, preview = card?.toJson(), silent = silent, sendAt = at, openAt = openAt, urgent = urgent, once = once, onceSec = onceSec,
                onLost = { if (input.isBlank()) input = t }, fromField = true)
            if (openAt > 0) Toast.makeText(ctx, L("Капсулу запечатано — відкриється {0}", Capsules.dateLabel(openAt)), Toast.LENGTH_LONG).show()
            else if (at != 0L) laterToast(at)
        }
        gate.sent(); input = ""; replyTo = null; editing = null; linkCard = null; dismissedUrl = null
    }

    // Меню чату, вимкнення сповіщень, пошук, очищення.
    var soundsDlg by remember { mutableStateOf(false) }
    var locSheet by remember { mutableStateOf(false) }
    var packSheet by remember { mutableStateOf<String?>(null) }
    // отриманий набір стікерів (.dvstk) — питаємо, чи додати
    var packImport by remember { mutableStateOf<Msg?>(null) }
    // стікер чи фото з чату — у свій набір
    var toMyPack by remember { mutableStateOf<Msg?>(null) }
    var routeTo by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var muteMenu by remember { mutableStateOf(false) }
    var clearAsk by remember { mutableStateOf(false) }
    var searching by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var searchQ by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var matchIdx by remember { mutableIntStateOf(0) }
    var matchId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }   // на якому збігу стоїмо: після повороту — той самий, а не перший
    val matchLean = remember { Animatable(0f) }   // пошук пішов по колу: лічильник хитнувся
    // Шукаємо у фоні й коли пальці спинились: раніше кожна літера читала всю історію в потоці екрана. [matchesOf] — для якого слова вже знайдено
    var matches by remember { mutableStateOf(emptyList<String>()) }
    var matchesOf by remember { mutableStateOf("") }
    LaunchedEffect(searchQ, view) {
        val q = searchQ.trim()
        val found = if (q.length < 2) emptyList() else { if (q != matchesOf) delay(120); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { findIn(msgs, q) } }
        if (q.length >= 2 && matchesOf.length < 2) ua.dvoie.chat.data.Metrics.count("search_chat")
        matches = found; matchesOf = q
    }
    LaunchedEffect(matchesOf) { if (matches.isNotEmpty()) { matchIdx = matches.indexOf(matchId).coerceAtLeast(0); matchId = matches[matchIdx]; jumpTo(matchId) } }
    // «Назад» закриває пошук, а не чат
    androidx.activity.compose.BackHandler(searching) { searching = false; searchQ = "" }

    // Дзвінки: спершу дозволи (мікрофон, для відео — камера).
    var pendingVideo by remember { mutableStateOf(false) }
    val callPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        // порожня відповідь (запит перервали) — теж «усі дозволені», тож питаємо систему, а не відповідь
        if (ua.dvoie.chat.call.CallManager.allowed(ctx, pendingVideo)) chat?.let { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, it.peerUid, pendingVideo) }
        else Toast.makeText(ctx, L("Для дзвінка потрібен доступ до мікрофона") + if (pendingVideo) L(" і камери") else "", Toast.LENGTH_LONG).show()
    }
    val joinRadio = rememberRadioJoin(chatId)
    val callView = LocalView.current
    fun startCall(video: Boolean) {
        val peer = chat?.peerUid ?: return
        Haptic.tick(callView)
        pendingVideo = video
        val need = buildList { add(Manifest.permission.RECORD_AUDIO); if (video) add(Manifest.permission.CAMERA) }
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, peer, video) else callPerms.launch(need.toTypedArray())
    }

    LaunchedEffect(CallSoon.wanted, chat != null, AppLock.covered) { CallSoon.wanted?.takeIf { it.first == chatId && chat != null && !AppLock.covered }?.let { CallSoon.wanted = null; startCall(it.second) } }

    // Режим виділення кількох повідомлень.
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    // Вибрані повідомлення, від найновішого. Раніше на кожен дотик уся історія перебиралась п'ять разів
    val picks = if (!selecting) emptyList() else remember(selected.toList(), byId) { selected.mapNotNull { byId[it] }.sortedWith(compareByDescending<Msg> { it.ts }.thenByDescending { it.id }) }
    var deleteSelected by remember { mutableStateOf(false) }
    var exportMsgs by remember { mutableStateOf<List<Msg>?>(null) }   // «Зберегти в папку»
    fun startSelect(id: String) {
        selected.add(id); menuFor = null
        // підказка про проміжок — перші два рази
        val p = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE); val n = p.getInt("selectHint", 0)
        if (n < 2) { p.edit().putInt("selectHint", n + 1).apply(); Toast.makeText(ctx, L("Торкайтеся інших повідомлень; довге натискання вибирає всі між ними"), Toast.LENGTH_LONG).show() }
    }
    // «Поділитися» з іншим застосунком: від старого до нового; виділення знімаємо, коли меню відкрилось
    fun shareOut(list: List<Msg>) { scope.launch { if (ua.dvoie.chat.media.ShareOut.share(ctx, ch, list)) selected.clear() } }
    // «Переслати»: що саме (одне з меню чи кілька виділених) — показує вибір чату
    var forwardMsgs by remember { mutableStateOf<List<Msg>?>(null) }
    androidx.activity.compose.BackHandler(selecting) { selected.clear() }
    fun toggle(id: String) { if (id in selected) selected.remove(id) else selected.add(id) }
    /** Вибрати все від попереднього вибраного до цього; натиснуте лишається останнім — від нього рахується наступний проміжок. */
    fun selectRange(id: String) {
        val a = msgs.indexOfFirst { it.id == selected.lastOrNull() }; val b = msgs.indexOfFirst { it.id == id }
        if (a < 0 || b < 0 || a == b) { toggle(id); return }
        val range = msgs.subList(minOf(a, b), maxOf(a, b) + 1).filter { it.type != "sys" }.map { it.id }
        selected.removeAll(range.toSet()); selected.addAll(range - id); selected.add(id)
    }

    // Повноекранні ефекти для окремих емодзі 🎉 ❤️ 🎆 🔥.
    var effect by remember { mutableStateOf<Effects.Effect?>(null) }
    val playedFx = remember { mutableSetOf<String>() }
    LaunchedEffect(msgs.firstOrNull()?.id) {
        val top = msgs.firstOrNull() ?: return@LaunchedEffect
        if (!playedFx.add(top.id)) return@LaunchedEffect
        // одноразове не видає себе навіть ефектом («з днем народження» → конфеті)
        if (top.type == "text" && !top.once && System.currentTimeMillis() - top.ts < 15_000) {
            if (!Stage.still(callView)) Effects.kindFor(top.text)?.let { effect = Effects.Effect(System.nanoTime(), it, top.text!!.trim()) }
        }
    }

    val vc = remember { VideoNoteController(ctx) }
    // Розігріваємо камери заздалегідь — кружечок стартує без затримки. Але не в ту мить, коли чат саме відкривається й малює перші кадри
    LaunchedEffect(Unit) { delay(1_500); runCatching { vc.prewarm() } }
    DisposableEffect(Unit) { onDispose { vc.release() } }
    LaunchedEffect(vc.active) { while (vc.active) { Repo.activity(chatId, "round"); delay(4000) } }
    // Розгорнута панель шапки: відкривається тапом/свайпом униз по смужці, закривається тапом поза нею
    var expanded by remember(chatId) { mutableStateOf(false) }
    var deep by remember(chatId) { mutableStateOf(false) }   // другий рівень шторки — усі функції
    LaunchedEffect(expanded) { if (!expanded) deep = false }
    val pull = remember(chatId) { ChatPull(scope) }; val seam = rememberSeam(c)
    val pullView = LocalView.current; val todayView = pullView
    LaunchedEffect(pull, expanded, deep, pull.held, pull.one, pull.two) { if (!pull.held) pull.settle(if (!expanded) 0 else if (deep) 2 else 1) { Haptic.tick(pullView) } }
    val photo = Backdrop.picture(chatId)
    val vista = photo == null && Looks.wall.intValue == 0 && Looks.myWall.intValue == 0 && Vista.shown(c)   // живий краєвид теми — ui/Vista.kt
    AuroraBackground(Modifier.fillMaxSize(), variant = 1, hidden = photo != null || Looks.wall.intValue != 0 || Looks.myWall.intValue != 0, rest = { listState.isScrollInProgress || pull.open }, flow = speed) {
    Box(Modifier.fillMaxSize().then(if (photo != null) Modifier.backdrop(photo.first, photo.second, c.dark) else if (Looks.wall.intValue == 0 && Looks.myWall.intValue == 0) Modifier else Modifier.wallpaper(c))
        // візерунок — у будь-якому стилі, кольором його акценту
        .then(if (Looks.pattern.intValue == 1 && photo == null && !vista) Modifier.doodles(c.accent.copy(alpha = if (c.horizon) .035f else if (c.dark) 0.075f else 0.065f)) else Modifier)
        .imePadding()) {
        // Повідомлення прокручуються ПІД шапкою й полем вводу, а ті розмивають їх — справжнє матове скло
        val hz = remember { HazeState() }
        val dens = androidx.compose.ui.platform.LocalDensity.current
        var topH by remember { mutableIntStateOf(0) }
        var botH by remember { mutableIntStateOf(0) }
        // Низ (поле вводу, панель смайлів, клавіатура) змінюється щокадру: читаємо його лише в розкладці, інакше перебудовувався б увесь екран
        val bottomPx = remember { { botH } }
        val listPad = remember(dens) { object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 6.dp
            override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 6.dp
            override fun calculateTopPadding() = with(dens) { topH.toDp() } + 14.dp
            override fun calculateBottomPadding() = with(dens) { botH.toDp() } + 8.dp
        } }
        // ---- Повідомлення ----
        speed.keyAt = { i -> if (typingOffset == 1 && i == 0) "typing" else feed.items.getOrNull(i - typingOffset)?.id }
        val listScrolling = remember { androidx.compose.runtime.derivedStateOf { listState.isScrollInProgress } }
        OwnIn {
        Box(Modifier.fillMaxSize().then(if (c.horizon || !Aurora.blurs) Modifier else Modifier.hazeSource(hz))) {
        val topPad = with(dens) { topH.toDp() }
          androidx.compose.runtime.CompositionLocalProvider(LocalListScrolling provides listScrolling, LocalOnPhoto provides (photo != null || vista), LocalChat provides if (photo != null || vista) remember(c) { c.overPhoto() } else c) { ChatText {
            LazyColumn(
                state = listState, reverseLayout = true, modifier = Modifier.fillMaxSize()
                    // панель рації без скла: повідомлення тануть над нею, а не проступають крізь її написи
                    .then(if (ua.dvoie.chat.call.Radio.on(chatId) && !ua.dvoie.chat.call.Radio.folded && !selecting) Modifier.fadeBottom(20.dp) { botH.toFloat() } else Modifier).speedBlur(speed),
                flingBehavior = rememberCalmFling(),
                contentPadding = listPad,
            ) {
                if (peerBusy != null) item(key = "typing") {
                    Box(Modifier.animateItem()) { TypingBubble(peerBusy, both = iType && peerBusy == "text") }
                }
                itemsIndexed(feed.items, key = { _, m -> m.id }, contentType = { _, m -> if (feed.album(m) != null) "album" else m.type }) { i, m ->
                    val album = feed.album(m)
                    val older = feed.items.getOrNull(i + 1)?.let { feed.album(it)?.last() ?: it }
                    val newer = feed.items.getOrNull(i - 1)
                    Column(Modifier.animateItem(fadeInSpec = spring(stiffness = 300f), placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f))
                        .lands(speed, i).riseIn(i == 0 && (!m.fromMe || album != null || m.type == "sys") && System.currentTimeMillis() - m.ts < 3_000)
                        .then(chorus?.takeIf { m.id == it.first || m.id == it.second }?.let { Modifier.unison(chorusMove, m.fromMe, m.id == it.first, c.accent) } ?: Modifier)) {
                        if (older == null) EncryptionNotice()
                        if (older == null || !sameDay(older.ts, m.ts)) DateChip(dayLabel(m.ts), was = older?.ts ?: 0L, now = (album?.first() ?: m).ts)
                        if (m.id == unreadAnchor) UnreadDivider()
                        if (m.id == bridge && older != null) FirstReply(older.fromMe, m.fromMe) { bridge = null }
                        val tail = newer == null || newer.fromMe != m.fromMe || !sameDay(newer.ts, m.ts) ||
                            newer.ts - (album?.last() ?: m).ts > 5 * 60_000 || newer.sender != m.sender || newer.type == "sys"
                        val who = if (isGroup) memberName(gMembers.firstOrNull { it.uid == m.sender }) else ch?.peerName ?: ""
                        val top = older == null || older.fromMe != m.fromMe || !sameDay(older.ts, m.ts) || m.ts - older.ts > 5 * 60_000 ||
                            older.sender != m.sender || older.type == "sys"
                        val hv0 = LocalView.current
                        val open: (Msg) -> Unit = {
                            val k = if (it.type == "text" && !it.once) Effects.kindFor(it.text) else null
                            if (it.once) {
                                val why = Once.blocked(it)
                                // велике на мобільному інтернеті саме не завантажиться: дотик і є «завантажити»
                                if (why != null) { if (!it.fromMe && !it.played && it.dl != 0) Repo.downloadNow(it.id); Toast.makeText(ctx, why, Toast.LENGTH_SHORT).show() }
                                else if (Once.inline(it)) {
                                    // спершу заборона знімків, потім показ — щоб не встигли зняти
                                    (ctx as? android.app.Activity)?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                                    Once.reveal(it.id)
                                } else onceView = it
                            }
                            else if (k != null) effect = Effects.Effect(System.nanoTime(), k, it.text!!.trim())
                            else if (it.type == "sticker" && it.fileName != null && StickerStore.isInstalled(ctx, it.fileName)) packSheet = it.fileName
                            else if (it.type == "file" && MyStickers.isPackFile(it.fileName, it.mime) && it.localPath != null) packImport = it
                            else if (it.type == "location" || it.type == "live") nav.navigate("map/${it.id}")
                            else if (it.type == "file" && !it.fromMe && it.dl != 0 && it.dl != ua.dvoie.chat.data.Space.GONE && it.remotePath != null) { Haptic.tick(hv0); Repo.retryDownloads(it.id) }   // документ ще не тут: меню його не дістане
                            // ще завантажується — відкриється саме, щойно буде готове
                            else if (ua.dvoie.chat.media.PlaySoon.can(it)) { Haptic.tick(hv0); ua.dvoie.chat.media.PlaySoon.tap(it) }
                            // текст, голосове, кружечок — відкривати нічого: меню
                            else if (it.localPath == null || it.type !in OPENABLE) { Haptic.tick(hv0); menuFor = it }
                            else openMedia(ctx, nav, it)
                        }
                        if (m.type == "sys") SysLine(m.text ?: "") else if (album != null)
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides fastTaps) { AlbumBubble(
                            album, m.replyTo?.let { byId[it] }, who, tail, top,
                            onMenu = { menuFor = it }, onLong = { startSelect(it.id) },
                            onLongAll = { startSelect(album.last().id); selected.addAll(0, album.dropLast(1).map { it.id }) },
                            onOpen = open, onRetry = { Repo.retry(it) },
                            onSwipeReply = { endEdit(); replyTo = it }, onReplyClick = { r -> jumpTo(r) },
                            highlight = highlightId != null && album.any { it.id == highlightId },
                            selecting = selecting, selected = { it.id in selected }, onToggle = { toggle(it.id) },
                            onToggleAll = { val ids = album.map { it.id }; if (selected.containsAll(ids)) selected.removeAll(ids) else { selected.removeAll(ids); selected.addAll(ids) } },
                            onRange = { selectRange(it.id) },
                        ) } else
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides fastTaps) { Bubble(
                            m = m, reply = m.replyTo?.let { byId[it] },
                            peerName = who, tail = tail,
                            groupTop = top,
                            onMenu = { menuFor = m },
                            onLong = { startSelect(m.id) },
                            onOpen = open,
                            onRetry = { Repo.retry(it) },
                            // одноразове: змах закриває відкрите (і стирає вхідне)
                            onSwipeReply = { if (!it.once) { endEdit(); replyTo = it } else if (Once.isOpen(it.id)) Once.close(it.id) },
                            onReplyClick = { r -> jumpTo(r) },
                            highlight = highlightId == m.id,
                            selecting = selecting,
                            selected = m.id in selected,
                            onToggleSelect = { toggle(m.id) },
                            onSelectRange = { selectRange(m.id) },
                            onSwipeEdit = if (m.fromMe && m.type == "text" && m.status >= 1 && !m.once && m.openAt == 0L) ({ startEdit(it) }) else null,
                        ) }
                    }
                }
            }
          } }
            // Плаваюча дата
            if (rawMsgsOrNull != null && msgs.isEmpty() && ch != null && ua.dvoie.chat.data.Groups.canSendTo(ch)) {   // вийшли з групи чи пишуть лише адміни — «Помахати» нема кому
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp).glass(Rd.l, strong = true, depth = 16.dp).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // спокійний значок: яскраве коло виглядало кнопкою, а справжня внизу — дрібницею
                    Box(Modifier.size(52.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Lu.MessageCircle, null, tint = c.accent, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    // без імені: «із Марта» — неправильний відмінок, а ім'я й так у шапці
                    Text(L("Привітайтесь першими"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text)
                    Spacer(Modifier.height(4.dp))
                    Text(if (isGroup) L("Усе, що ви напишете, бачать лише учасники групи.") else L("Усе, що ви напишете, бачитимете лише ви й ваш співрозмовник."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                    // Перше слово найважче — один дотик, і розмова почалась
                    val wv = LocalView.current
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(c.brand)
                            .clickable { Haptic.confirm(wv); Repo.sendText(chatId, "👋", null) }
                            .heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("👋", fontSize = 21.sp)
                        Spacer(Modifier.width(9.dp))
                        Text(L("Помахати"), color = c.onBrand, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
            }
            // Швидка навігація датами й передзавантаження медіа навколо видимої частини
            DateScrubber(listState, feed.items, if (peerBusy != null) 1 else 0, topPad, bottomPx, speed)
            PrefetchMedia(listState, feed, ctx)
            SpeedLines(speed)
            ScrollWhen(listState, speed, topPad) { i -> feed.items.getOrNull(i - typingOffset)?.ts }
        }
        }

        val edge = Aurora.base(c)
        androidx.compose.runtime.CompositionLocalProvider(LocalHaze provides (if (c.horizon || Aurora.noHaze) null else hz)) {
        OwnIn {
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { topH = it.height }
                // м'яке згасання стрічки під шапкою
                .background(Brush.verticalGradient(0f to edge, 0.52f to edge, 0.66f to edge.copy(alpha = 0.95f), 0.84f to edge.copy(alpha = 0.6f), 1f to edge.copy(alpha = 0f)))
        ) {
        // ---- Верхня панель ----
        OwnIn {
        if (selecting) {
            val view = LocalView.current
            Row(
                Modifier.fillMaxWidth().background(c.header).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ selected.clear() }) { Icon(Lu.X, L("Скасувати"), tint = c.onHeader) }
                Text("${selected.size}", color = c.onHeader, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                // лише фото чи файли — «Копіювати» нічого б не зробило
                if (picks.any { it.type == "text" && !it.once && !it.text.isNullOrEmpty() }) BarButton({
                    val picked = picks.reversed().filter { !it.text.isNullOrEmpty() && it.type == "text" && !it.once }
                    // Обидві сторони розмови — підписуємо, хто й коли, інакше вставлене не розібрати
                    val both = picked.any { it.fromMe } && picked.any { !it.fromMe }
                    val text = picked.joinToString("\n\n") { pm ->
                        val body = RichText.plain(pm.text!!, hideSpoilers = false)
                        if (!both) body else "${if (pm.fromMe) L("Я") else (if (ch?.isGroup == true) memberName(ua.dvoie.chat.data.Groups.members(ch!!).firstOrNull { it.uid == pm.sender }) else ch?.peerName) ?: L("Співрозмовник")}, ${timeOf(pm.ts)}:\n$body"
                    }
                    if (text.isNotEmpty()) {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", text))
                        Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
                    }
                    Haptic.confirm(view); selected.clear()
                }) { Icon(Lu.Copy, L("Копіювати"), tint = c.onHeader) }
                val savable = picks.filter { ua.dvoie.chat.media.SaveToPhone.canSave(it) || ua.dvoie.chat.media.SaveToPhone.canFetch(it) }
                if (savable.isNotEmpty()) BarButton({ saver(savable); Haptic.confirm(view); selected.clear() }) {
                    Icon(Lu.Download, L("Зберегти на телефон"), tint = c.onHeader)
                }
                val packable = picks.filter { it.type != "sys" && ua.dvoie.chat.media.ChatExport.canExport(it) }
                if (packable.isNotEmpty()) BarButton({ exportMsgs = packable.reversed() }) { Icon(Lu.Folder, L("Зберегти в папку"), tint = c.onHeader) }
                val fwdable = picks.filter { Repo.canForward(it) }
                if (fwdable.isNotEmpty()) BarButton({ forwardMsgs = fwdable }) { Icon(Lu.Forward, L("Переслати"), tint = c.onHeader) }
                val sharable = picks.filter { ua.dvoie.chat.media.ShareOut.canShare(it) }
                if (sharable.isNotEmpty()) BarButton({ Haptic.tick(view); shareOut(sharable.reversed()) }) { Icon(Lu.ShareTwo, L("Поділитися"), tint = c.onHeader) }
                // Вибрано одне — усе меню поруч: фото й файли дотиком відкриваються, тож до їхнього меню найкоротше звідси
                picks.singleOrNull()?.let { one ->
                    BarButton({ Haptic.tick(view); selected.clear(); menuFor = one }) { Icon(Lu.EllipsisVertical, L("Меню повідомлення"), tint = c.onHeader) }
                }
                BarButton({ deleteSelected = true }) { Icon(Lu.TrashTwo, L("Видалити"), tint = Color(0xFFFF4D67)) }
            }
        } else if (searching) {
            // Пошук у чаті: ↑↓ між збігами, кожен підсвічується.
            Row(
                Modifier.fillMaxWidth().background(c.header).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton({ searching = false; searchQ = "" }) { Icon(Lu.ChevronLeft, L("Закрити пошук"), tint = c.onHeader) }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                BasicTextField(
                    searchQ, { searchQ = it; matchIdx = 0; matchId = "" }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Onest), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner -> if (searchQ.isEmpty()) Hint(L("Пошук у чаті"), 17f, c.secondary); inner() }
                )
                if (searchQ.trim().length >= 2 && matchesOf == searchQ.trim()) Text(if (matches.isEmpty()) "0" else "${matchIdx.coerceAtMost(matches.size - 1) + 1}/${matches.size}", color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.graphicsLayer { rotationZ = -7f * matchLean.value; translationY = -3.dp.toPx() * matchLean.value })
                val sv = LocalView.current
                fun hit(d: Int) {
                    if (matches.isEmpty()) return
                    val next = matchIdx + d; matchIdx = (next + matches.size) % matches.size; matchId = matches[matchIdx]; jumpTo(matchId)
                    // дійшли до краю й почали з іншого боку — це видно й чути пальцем
                    if (next !in matches.indices && matches.size > 1) { Haptic.threshold(sv); scope.launch { matchLean.animateTo(d.toFloat(), tween(78)); matchLean.animateTo(0f, spring(0.55f, 800f)) } }
                }
                IconButton({ hit(1) }) {
                    Icon(Lu.ChevronUp, L("Раніше"), tint = c.onHeader)
                }
                IconButton({ hit(-1) }) {
                    Icon(Lu.ChevronDown, L("Пізніше"), tint = c.onHeader)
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
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = BROW_TOP), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(.95f).height(BROW).then(if (Prefs.simple.value) Modifier else Modifier.panelDrag(pull) { l -> expanded = l > 0; deep = l > 1 })) {
                BrowShadow(pull, Modifier.matchParentSize())
                Spacer(Modifier.matchParentSize().glass(RoundedCornerShape(27.dp)))
                Spacer(Modifier.matchParentSize().browPlate(pull, seam))   // шторку тягнуть — скло стає одним тілом із нею ([SeamInk])
                Row(Modifier.fillMaxSize().clip(RoundedCornerShape(27.dp)), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).clickable { nav.back() }, contentAlignment = Alignment.Center) {
                        Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(21.dp))
                    }
                    Row(
                        Modifier.weight(1f).fillMaxHeight()
                            .pointerInput(chatId) { detectTapGestures(onTap = {
                                if (Prefs.simple.value) nav.navigate(if (isGroup) "group/$chatId" else "peer/$chatId") else if (isGroup) { Haptic.tick(hv); expanded = !expanded } else bscope.launch { tapper.tap() }
                            }) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            Box(Modifier.size(32.dp).clip(CircleShape)
                                .border(2.dp, if (online) c.online else Color.Transparent, CircleShape).padding(2.5.dp)) {
                                Avatar(ch?.peerName ?: "", ch?.peerPhoto, if (isGroup) chatId else ch?.peerUid ?: "", 27.dp)
                            }
                            BuzzHearts(hearts)
                        }
                        Spacer(Modifier.width(9.dp))
                        // ім'я — своїм рядком: в одному рядку зі статусом від нього лишались дві літери (вузький екран, великий шрифт)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ch?.peerName ?: "", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = spUpTo(15.5f, 1.3f), lineHeight = spUpTo(19f, 1.3f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // значки безпеки чату: автовидалення й заборона скріншотів
                        val ttlMs = ChatSafety.ttlOf(chatId)
                        if (ttlMs > 0) Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lu.Timer, L("Автовидалення"), tint = c.accent, modifier = Modifier.size(13.dp))
                            Text(ChatSafety.short(ttlMs), color = c.accent, fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp))
                        }
                        if (ChatSafety.isSecure(chatId)) Icon(Lu.EyeOff, L("Скріншоти заборонено"), tint = c.accent,
                            modifier = Modifier.padding(start = 6.dp).size(13.dp))
                        if (Prefs.isMuted(chatId)) Icon(Lu.BellOff, L("Без звуку"), tint = c.secondary, modifier = Modifier.padding(start = 6.dp).size(13.dp))
                        }
                        val stKey = when { showFloat && fd != null && !speed.held && !speed.plate && !speed.scrub -> "d:" + fd; peerBusy != null -> "b:" + peerBusy; isGroup -> "g"; pr != null -> if (online) "s:1" else "s:0"; else -> "" }
                        if (stKey.isNotEmpty()) androidx.compose.animation.AnimatedContent(
                            stKey,
                            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "st",
                        ) { k -> val small = spUpTo(12.5f, 1.3f)
                            when {
                                k.startsWith("d:") -> Text(dayLower(k.drop(2)), color = c.text.copy(alpha = 0.8f), fontSize = small, lineHeight = small * 1.2f, maxLines = 1)
                                k.startsWith("b:") -> TypingDots(if (c.look == null && c.dark) Color(0xFF5FF3EC) else c.accent,
                                    (if (isGroup) memberName(gMembers.firstOrNull { it.uid == typingWho[chatId] }) + " " else "") + activityLabel(k.drop(2)), small)
                                k == "g" -> Text(L("учасників: {0}", gMembers.size), color = c.secondary, fontSize = small, lineHeight = small * 1.2f, maxLines = 1)
                                pr != null -> Text(lastSeenText(k == "s:1", pr.lastSeen),   // те, що згасає, лишається старим: слово не міняється посеред згасання
                                    color = if (k == "s:1") c.online else c.secondary, fontSize = small, lineHeight = small * 1.2f, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                else -> Spacer(Modifier.width(1.dp))
                            }
                        }
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!expanded && !isGroup && ch != null && !ua.dvoie.chat.data.Blocks.isBlocked(ch?.peerUid)) {
                            IconButton({ startCall(false) }, Modifier.size(44.dp)) {
                                Icon(Lu.Phone, L("Дзвінок"), tint = c.accent, modifier = Modifier.size(20.dp))
                            }
                        }
                        // у простому вигляді замість шторки — друга зрозуміла кнопка
                        if (Prefs.simple.value) { if (!isGroup && ch != null && !ua.dvoie.chat.data.Blocks.isBlocked(ch?.peerUid)) IconButton({ startCall(true) }, Modifier.padding(end = 6.dp).size(46.dp)) { Icon(Lu.Video, L("Відеодзвінок"), tint = c.accent, modifier = Modifier.size(21.dp)) } }
                        // тонкий індикатор «розгорнути» — всередині смужки, щоб не зіштовхувався зі стрічкою
                        else Box(Modifier.padding(end = 9.dp).size(34.dp).clip(CircleShape).background(c.text.copy(alpha = 0.09f)), contentAlignment = Alignment.Center) {   // підкладка: за цією стрілкою всі дії чату, а сама вона губилась
                            val fold = if (expanded) L("Згорнути") else L("Розгорнути")
                            // палець ловить увесь рядок імені; а для озвучення екрана дія має бути на самій стрілці — інакше шторку не розгорнути
                            Spacer(Modifier.size(21.dp).foldArrow(pull, c.text.copy(alpha = 0.95f))
                                .semantics { contentDescription = fold; role = androidx.compose.ui.semantics.Role.Button; onClick { expanded = !expanded; true } })
                        }
                    }
                }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        }
        // Заблокований співрозмовник — плашка з «Розблокувати»
        if (ua.dvoie.chat.data.Blocks.isBlocked(ch?.peerUid)) Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp)
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Цю людину заблоковано. Її повідомлення й дзвінки не надходять"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
            TextButton({ ch?.peerUid?.let { ua.dvoie.chat.data.Blocks.set(it, false) } }) { Text(L("Розблокувати")) }
        }
        // Немає інтернету — тонка плашка: писати можна, усе надішлеться само, щойно з'явиться зв'язок
        val netOn by ua.dvoie.chat.data.Net.online.collectAsState()
        androidx.compose.animation.AnimatedVisibility(!netOn,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.WifiOff, null, tint = c.secondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(L("Немає з'єднання. Повідомлення буде надіслано автоматично, щойно воно з'явиться"), color = c.secondary, fontSize = 13.sp, lineHeight = 16.sp)
            }
        }
        // Є ненадіслані («!») — одна плашка на весь чат: видно, навіть якщо вони вже прокрутились угору.
        // Без мережі не показуємо: там уже плашка «Немає мережі», а повтор усе одно не пройде.
        val failed = view.failed
        // одне й видно на екрані — під ним уже є «Повторити», плашка лише дублювала б
        val failedVisible by remember(failed) {
            androidx.compose.runtime.derivedStateOf {
                failed.size == 1 && listState.layoutInfo.visibleItemsInfo.any { it.key == feed.rowId(failed[0].id) }
            }
        }
        androidx.compose.animation.AnimatedVisibility(failed.isNotEmpty() && !failedVisible && netOn && !selecting,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            val fv = LocalView.current
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp)
                    .clickable { failed.firstOrNull()?.let { jumpTo(it.id) } }
                    .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.CircleAlert, null, tint = Color(0xFFE53935), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (failed.size == 1) L("Одне повідомлення не надіслано") else L("Не надіслано: {0}", failed.size),
                    color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton({ Haptic.tick(fv); Repo.retryAll(chatId) }) {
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
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(Rd.m, depth = 8.dp)
                    .clip(Rd.m)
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
                        val on = animateFloatAsState(if (k == cur) 1f else 0.25f, tween(200), label = "seg")
                        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(2.dp)).drawBehind { drawRect(c.accent.copy(alpha = on.value)) })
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
                Modifier.fillMaxWidth().padding(8.dp).clip(Rd.s).background(Color(0xFFFFF1CC))
                    .clickable { nav.navigate("peer/$chatId") }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.TriangleAlert, null, tint = Color(0xFF9A6B00))
                Spacer(Modifier.width(10.dp))
                Text(L("Ключ безпеки співрозмовника змінився. Натисніть, щоб звірити код і підтвердити."),
                    color = Color(0xFF5C4300), fontSize = 13.sp, lineHeight = 18.sp)
            }
        }

        }
        }
        VideoNoteOverlay(vc, reply = replyTo != null, onSend = {
            // хвилина спливла, а палець саме на «Відпустіть — скасувати»: слухаємо палець, а не таймер
            val send = vc.locked || vc.cancelDrag >= -REC_CANCEL.value * dens.density
            if (!send) SoundFx.trash()
            val once = Repo.onceFor(chatId)
            vc.finish(send) { f, dur -> if (f == null && send) Toast.makeText(ctx, L("Запис не вдався. Спробуйте ще раз"), Toast.LENGTH_LONG).show(); if (f != null) { SoundFx.recStop(); Repo.sendRound(chatId, f.nameWithoutExtension, f, dur, replyTo?.id, sendAt = takeArmed(), once = once); replyTo = null } }
        })
        OwnIn {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { botH = it.height }
                .background(Brush.verticalGradient(listOf(edge.copy(alpha = 0f), edge.copy(alpha = 0.6f), edge.copy(alpha = 0.92f))))
        ) {
        // ---- Картка посилання перед відправкою ----
        val card = linkCard; val was = oldLink?.takeIf { !selecting && byId.containsKey(it.id) }
        val wasText = was?.let { (if (it.fromMe) L("Ви вже надсилали це посилання") else L("Це посилання вже було в чаті")) + ": " + dayLower(dayLabel(it.ts)) }
        if (card != null && editing == null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp)
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Link, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.site, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(card.title, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (wasText != null) Text(wasText, color = c.secondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2)
                }
                if (was != null) TextButton({ jumpTo(was.id) }) { Text(L("Показати")) }
                IconButton({ dismissedUrl = card.url; linkCard = null }) { Icon(Lu.X, L("Без картки"), tint = c.secondary) }
            }
        }

        else if (was != null) SmartBand(wasText!!, L("Показати"), Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { jumpTo(was.id) }

        // ---- Одноразовий режим: усе, що надсилаю, відкривається один раз і стирається в обох ----
        androidx.compose.animation.AnimatedVisibility(onceMode && !selecting,
            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp)
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("Одноразовий режим"), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(L("Надіслане можна відкрити один раз, після чого його буде видалено в обох"), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2)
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
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp)
                    .clickable { laterOpen = true }   // тап — змінити час
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.Clock, null, tint = c.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        L("Наступне буде надіслано ") + if (shownAt == -1L) L("коли {0} буде в мережі", ch?.peerName ?: L("співрозмовник"))
                            else L("{0} о {1}", dayLower(dayLabel(shownAt)), timeOf(shownAt)),
                        color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(L("Текст, голосове, кружечок, фото чи файл"), color = c.secondary, fontSize = 12.sp, maxLines = 1)
                }
                IconButton({ armedAt = 0L }) { Icon(Lu.X, L("Скасувати «пізніше»"), tint = c.secondary) }
            }
        }
        val laterView = LocalView.current
        if (laterOpen) LaterSheet(ch?.peerName ?: "", onDismiss = { laterOpen = false }) { at ->
            laterOpen = false
            Haptic.confirm(laterView)
            armedAt = at
        }

        // ---- Поле вводу ----
        if (!selecting && ch != null) RadioInvite(ch)
        if (isGroup) ch?.let { GroupBanners(nav, it) }
        if (ch != null && ua.dvoie.chat.call.Radio.on(chatId) && ua.dvoie.chat.call.Radio.folded && !selecting) RadioFolded(ch)
        // Згадки: набрали «@…» у кінці — підказки з учасників
        if (isGroup && ch != null && ua.dvoie.chat.data.Groups.active(ch)) {
            val q = remember(input) { Mentions.query(input) }
            if (q != null) MentionBar(remember(q, ch.members) { Mentions.candidates(ua.dvoie.chat.data.Groups.members(ch), Repo.uid, q) }) { p ->
                input = Mentions.insert(input, p.username)
            }
        }
        if (isGroup && ch != null && !ua.dvoie.chat.data.Groups.active(ch)) GroupClosedBar(ch) else
        if (isGroup && ch != null && !ua.dvoie.chat.data.Groups.canWrite(ch, Repo.uid)) GroupReadOnlyBar() else
        if (ch != null && ua.dvoie.chat.call.Radio.on(chatId) && !ua.dvoie.chat.call.Radio.folded) RadioBar(ch) else
        InputBar(
            chatId = chatId,
            text = input,
            onText = { input = it; if (it.isNotEmpty()) Repo.typing(chatId) },
            context = editing ?: quoted ?: replyTo,
            changed = quoteChanged && editing == null,
            editing = editing != null,
            peerName = ch?.peerName ?: "",
            onCloseContext = { endEdit(); replyTo = null },
            onSend = { sendCurrent(false, 0L) },
            onSendWith = { silent, at, openAt -> sendCurrent(silent, at, openAt) },
            onSendUrgent = { sendCurrent(false, 0L, urgent = true) },
            // одноразове — лише якщо всі вже вміють (стара версія показала б його як звичайне)
            onSendOnce = { sec ->
                // перевірка на слабкому зв'язку триває до 15 с, а поле лишається живим: надсилаємо лише те, на що натиснули
                val said = input; val to = replyTo?.id
                onceCheck?.cancel(); onceCheck = scope.launch {
                    val slow = launch { delay(500); Toast.makeText(ctx, L("Перевіряю, чи можна надіслати одноразово…"), Toast.LENGTH_SHORT).show() }
                    val old = Repo.onceBlockers(chatId); slow.cancel()
                    when {
                        input != said || replyTo?.id != to || editing != null -> Toast.makeText(ctx, L("Текст змінився — одноразове не надіслано"), Toast.LENGTH_LONG).show()
                        old == null -> Toast.makeText(ctx, L("Немає зв'язку — спробуйте ще раз"), Toast.LENGTH_SHORT).show()
                        old.isEmpty() -> sendCurrent(false, 0L, once = true, onceSec = sec)
                        else -> Toast.makeText(ctx, L("{0}: застаріла версія Dvoie без підтримки одноразових повідомлень. Потрібне оновлення", old.joinToString(", ")), Toast.LENGTH_LONG).show()
                    }
                }
            },
            canCaption = editing == null && !onceMode,
            onPickMedia = { uris ->
                // знімок із камери приходить раніше, ніж після перестворення екрана повернулись відповідь і правка: пішов би без цитати, а текст правки — підписом
                fun ready(f: () -> Unit) { if (restored) f() else scope.launch { androidx.compose.runtime.snapshotFlow { restored }.first { it }; f() } }
                val kb = uris.singleOrNull()?.takeIf { it.scheme == "file" && it.lastPathSegment?.startsWith("kb_") == true }
                // стікер із клавіатури — стікером, а не фото на білому тлі; розбираємо його у фоні
                if (kb != null) ready { scope.launch {
                    val cut = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ua.dvoie.chat.media.Media.cutout(File(kb.path!!)) }
                    if (cut != null) { val re = replyTo?.id; val at = takeArmed(); replyTo = null; Repo.sendGif(chatId, cut.first.path, cut.second, cut.third, true, re, sendAt = at) }
                    else toSend = uris.map { it.toString() } }   // клавіатура пропонує й свіжий знімок екрана — він не має полетіти з першого дотику
                } else if (uris.isNotEmpty()) toSend = uris.map { it.toString() }   // спершу показуємо, що саме піде ([SendPreview])
            },
            onPickFile = { uris ->
                // кілька файлів разом — усі в один час (як фото); забагато за раз — лише перші MAX_FILES
                val at = takeArmed()
                uris.take(MAX_FILES).forEach { u -> Repo.sendMedia(chatId, u, "file", replyTo?.id, sendAt = at) }
                if (uris.size > MAX_FILES) Toast.makeText(ctx, L("Надіслано перші {0} файлів — більше за раз не можна", MAX_FILES), Toast.LENGTH_LONG).show()
                replyTo = null
            },
            onVoice = { id, f, dur, wf, once -> Repo.sendVoice(chatId, id, f, dur, wf, replyTo?.id, sendAt = takeArmed(), once = once); replyTo = null },
            vc = vc,
            onRound = { f, dur, once -> Repo.sendRound(chatId, f.nameWithoutExtension, f, dur, replyTo?.id, sendAt = takeArmed(), once = once); replyTo = null },
            onGif = { g, sticker -> Repo.sendGif(chatId, g.url, g.w, g.h, sticker, replyTo?.id, g.pack, sendAt = takeArmed()); replyTo = null },
            onLater = { laterOpen = true }, onPlan = if (onceMode) null else ({ planOpen = true })   /* план лишається в чаті — одноразовому режиму це суперечить */,
            topH = topH, busy = recBusy,
            onActivity = { Repo.activity(chatId, it) },
            onLocation = { locSheet = true },
            onContact = { Repo.sendText(chatId, it, replyTo?.id, sendAt = takeArmed()); ua.dvoie.chat.data.Metrics.count("contact"); replyTo = null },
        )
        }
        }
        // поверх поля вводу: жолоб маніпулятора заходить на нього
        if (!selecting) OwnIn { ScrollStick(listState, speed, showDown, newWhileAway, bottomPx) }
        if (thatDay > 0L) SameDay(thatDay, System.currentTimeMillis(), { thatDay = 0L }, Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
        else if (backToday && !selecting) BackToToday({
            backToday = false; Haptic.tick(todayView)
            scope.launch { listState.flyDown(speed, listDensity, scope) { Haptic.tick(todayView) } }
        }, Modifier.align(Alignment.BottomCenter).padBottom(bottomPx, 14.dp))
        }
    }

    // ---- Розгорнута шапка — поверх усього чату: м'яка тінь під шапкою ([panelShade]), шторка виходить із самої шапки, стик — шов ([SeamInk]) ----
    OwnIn {
        val hv = LocalView.current
        val online = pr?.online == true
        if (pull.open) Box(
            // смужка лишається над затемненням: тап по ній — закрити, 3+ тапи — «дотик»
            Modifier.fillMaxSize().statusBarsPadding().padding(top = BROW_TOP + BROW).panelShade(c, pull)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); expanded = false } }
        )
        if (pull.open) Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = BROW_TOP), contentAlignment = Alignment.TopCenter) { SeamShadow(pull) }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = BROW_TOP).padding(top = BROW), horizontalAlignment = Alignment.CenterHorizontally) {   // два відступи, а не сума: так само округлюється й шапка, тож стик — піксель у піксель
                if (pull.open) {
                    val head: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(Rd.m).clickable { expanded = false; nav.navigate(if (isGroup) "group/$chatId" else "peer/$chatId") }) {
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
                            if (deep) IconButton({ expanded = false; nav.navigate("settings/panel") }) {
                                Icon(Lu.Pencil, L("Налаштувати панель"), tint = c.secondary, modifier = Modifier.size(19.dp))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    run {
                        val unheardN = view.unheard
                        val muted = Prefs.isMuted(chatId); val ttl = ChatSafety.ttlOf(chatId)
                        fun go(act: () -> Unit): () -> Unit = { expanded = false; act() }
                        PullPanel(pull, buildList {
                            if (!isGroup) {
                                add(PanelButton(PanelFn.CALL, go { startCall(false) }, on = true))
                                add(PanelButton(PanelFn.VIDEO, go { startCall(true) }))
                            }
                            if (!isGroup || (ch != null && ua.dvoie.chat.data.Groups.active(ch) && ua.dvoie.chat.data.Groups.canWrite(ch, Repo.uid)))
                                add(PanelButton(PanelFn.RADIO, go { if (ua.dvoie.chat.call.Radio.on(chatId)) ua.dvoie.chat.call.Radio.set(chatId, false) else joinRadio() }, on = ua.dvoie.chat.call.Radio.on(chatId)))
                            add(PanelButton(PanelFn.UNHEARD, go { nav.navigate("unheard/$chatId") }, count = unheardN))
                            add(PanelButton(PanelFn.SEARCH, go { searching = true }))
                            // значок — поточний стан (дзвоник / перекреслений і підсвічений), підпис — дія (аудит 07.12)
                            add(PanelButton(PanelFn.MUTE, { if (muted) Prefs.setMute(chatId, 0) else muteMenu = true }, if (muted) Lu.BellOff else Lu.Bell,
                                if (muted) L("Увімкнути сповіщення") else L("Вимкнути сповіщення"), if (muted) L("Увімкнути") else L("Тихо"), muted))
                            if (!isGroup || (ch != null && ua.dvoie.chat.data.Groups.active(ch))) add(PanelButton(PanelFn.NOTES, go { nav.navigate("notes/$chatId") }))
                            if (isGroup) add(PanelButton(PanelFn.INFO, go { nav.navigate("group/$chatId") }, Lu.Users, L("Про групу"), L("Учасники")))
                            else add(PanelButton(PanelFn.INFO, go { nav.navigate("peer/$chatId") }))
                            add(PanelButton(PanelFn.DATE, go { datePick = true }))
                            add(PanelButton(PanelFn.SOUNDS, go { soundsDlg = true }, title = L("Звуки: {0}", ch?.peerName ?: L("чату"))))
                            add(PanelButton(PanelFn.HOME, go { scope.launch { Shortcuts.pin(ctx, chatId) } }))
                            add(PanelButton(PanelFn.CLEAR, go { clearAsk = true }))
                            add(PanelButton(PanelFn.WALL, go { wallOpen = true }))
                            if (!onceMode && ch != null && ua.dvoie.chat.data.Groups.canSendTo(ch!!)) add(PanelButton(PanelFn.ASK, go { askOpen = true }))
                            if (!isGroup) {
                                add(PanelButton(PanelFn.DUO, go { duoOpen = true }))
                                add(PanelButton(PanelFn.WISHES, go { nav.navigate("wishes/$chatId") }))
                                add(PanelButton(PanelFn.TTL, go { ttlDlg = true }, title = PanelFn.TTL.title + if (ttl > 0) ": " + ChatSafety.label(ttl) else "",
                                    short = if (ttl > 0) ChatSafety.short(ttl) else PanelFn.TTL.short, on = ttl > 0))
                                add(PanelButton(PanelFn.SECURE, go {
                                    Repo.setChatSecure(chatId, !secureChat)
                                    Toast.makeText(ctx, if (secureChat) L("Скріншоти в чаті дозволено") else L("Скріншоти в чаті заборонено для обох"), Toast.LENGTH_SHORT).show()
                                }, title = if (secureChat) L("Дозволити скріншоти") else L("Заборонити скріншоти"), on = secureChat))
                                if (ua.dvoie.chat.music.Music.peerSharing[chatId] != true) add(PanelButton(PanelFn.MUSIC, go {
                                    ua.dvoie.chat.music.Music.requestFromPeer(chatId)
                                    Toast.makeText(ctx, L("Запит надіслано"), Toast.LENGTH_SHORT).show()
                                }))
                            }
                        }, deep, { deep = it; Haptic.tick(hv) }, Modifier.padding(bottom = 6.dp).fillMaxWidth(.95f)
                            .panelDrag(pull) { l -> expanded = l > 0; deep = l > 1 }.shadePlate(pull, seam), head)
                    }
                }
        }
    }

    EffectOverlay(effect) { effect = null }
    EmojiFlights()
    }

    Own {
    if (locSheet) ua.dvoie.chat.geo.LocationSheet(chatId) { locSheet = false }
    packImport?.let { m ->
        GlassDialog(
            onDismissRequest = { packImport = null },
            containerColor = c.card,
            title = { Text(L("Набір стікерів")) },
            text = { Text(L("Додати «{0}» у свої стікери?", m.fileName?.removeSuffix("." + MyStickers.EXT) ?: ""), color = c.secondary) },
            confirmButton = {
                TextButton({
                    packImport = null
                    scope.launch {
                        runCatching { MyStickers.import(ctx, java.io.File(m.localPath!!)) }
                            .onSuccess { Toast.makeText(ctx, L("Набір «{0}» додано: смайлик → «Стікери»", it), Toast.LENGTH_LONG).show() }
                            .onFailure { Toast.makeText(ctx, ua.dvoie.chat.data.human(it, "pack-import"), Toast.LENGTH_LONG).show() }
                    }
                }) { Text(L("Додати")) }
            },
            dismissButton = { TextButton({ packImport = null }) { Text(L("Скасувати")) } }
        )
    }
    toMyPack?.let { m ->
        val own = remember { MyStickers.own(ctx) }
        fun addTo(name: String, title: String) {
            toMyPack = null
            scope.launch {
                val ok = MyStickers.addFile(ctx, name, java.io.File(m.localPath!!))
                Toast.makeText(ctx, if (ok) L("Додано в «{0}»", title) else L("Не вдалося додати"), Toast.LENGTH_SHORT).show()
            }
        }
        if (own.isEmpty()) LaunchedEffect(m.id) { addTo(MyStickers.create(ctx, L("Мої стікери")), L("Мої стікери")) }
        else GlassSheet(onDismissRequest = { toMyPack = null }, containerColor = c.card, scroll = true) {
            SheetTitle(L("Додати в набір"), Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            own.forEach { p -> MenuItem(Lu.Smile, p.title) { addTo(p.name, p.title) } }
            MenuItem(Lu.Plus, L("Новий набір")) { val t = L("Мої стікери"); addTo(MyStickers.create(ctx, t), t) }
            Spacer(Modifier.height(28.dp))
        }
    }
    routeTo?.let { pt -> ua.dvoie.chat.geo.RouteSheet(pt, null) { routeTo = null } }
    packSheet?.let { name ->
        PackSheet(name, onDismiss = { packSheet = null }) { g -> Repo.sendGif(chatId, g.url, g.w, g.h, true, replyTo?.id, g.pack, sendAt = takeArmed()); replyTo = null }
    }
    if (muteMenu) MuteDialog(chatId) { muteMenu = false }
    if (clearAsk) ClearDialog(chatId, ch?.peerName) { clearAsk = false }
    forwardMsgs?.let { list ->
        ForwardDialog(chatId, list.size, onDismiss = { forwardMsgs = null }) { to ->
            Repo.forward(list, to, done = if (to.size > 1) L("Переслано в чати: {0}", to.size) else if (to[0] == chatId) L("Переслано") else null)
            forwardMsgs = null; selected.clear()
            if (to.size == 1 && to[0] != chatId) nav.navigate("chat/${to[0]}") { popUpTo("chats"); launchSingleTop = true }
        }
    }
    exportMsgs?.let { list ->
        ExportSheet(ch, list, byId) { done -> exportMsgs = null; if (done) selected.clear() }
    }
    if (deleteSelected) {
        var both by remember { mutableStateOf(selected.mapNotNull { byId[it] }.all { it.fromMe }) }
        // У групі «для всіх» — лише свої (адмін — будь-які): чуже від звичайного учасника інші телефони однаково не стирають,
        // а людина думала б, що стерла для всіх (як і в діалозі для одного повідомлення).
        val group = ch?.isGroup == true
        val admin = ch?.role == "owner" || ch?.role == "admin"
        val canAll: (Msg) -> Boolean = { !group || it.fromMe || admin }
        val anyAll = picks.any { canAll(it) }
        GlassDialog(
            onDismissRequest = { deleteSelected = false },
            containerColor = c.card,
            title = { Text(L("Видалити {0} повідомл.?", selected.size)) },
            text = {
                if (anyAll) Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it })
                    Text(if (group) L("Також видалити для всіх") else L("Також видалити у співрозмовника"))
                }
            },
            confirmButton = {
                TextButton({
                    picks.forEach { Repo.delete(it, both && canAll(it)) }
                    selected.clear(); deleteSelected = false
                }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleteSelected = false }) { Text(L("Скасувати")) } }
        )
    }

    menuFor?.let { m ->
        val menuSheet = androidx.compose.material3.rememberModalBottomSheetState()
        GlassSheet(onDismissRequest = { menuFor = null }, sheetState = menuSheet, containerColor = c.card) {
            var allEmoji by remember { mutableStateOf(false) }
            if (m.fromMe && m.status >= 1 && !allEmoji) {
                val readLine = if (m.status == 3 && m.readAt > 0) L("✓✓  Прочитано ") + (if (sameDay(m.readAt, System.currentTimeMillis())) L("о ") + timeOf(m.readAt) else dayLower(dayLabel(m.readAt)) + L(" о ") + timeOf(m.readAt))
                    else if (m.status == 3) L("✓✓  Прочитано") else if (m.status == 2) L("✓✓  Доставлено, ще не прочитано") else L("✓  Надіслано о ") + timeOf(m.ts)
                Text(readLine, color = if (m.status == 3) c.accent else c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp))
            }
            // Реакції: смужка найуживаніших, ➕ — суцільний список усіх смайликів на місці меню
            val rctx = LocalContext.current
            LaunchedEffect(allEmoji) { if (allEmoji) menuSheet.expand() }
            val pickView = LocalView.current
            fun pick(e: String) {
                Haptic.tick(pickView)
                if (m.reactionMine != e) QuickReactions.used(rctx, e)   // зняття реакції — не застосування
                Repo.react(m, e); menuFor = null
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(30.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Своя печатка — першою: один дотик ставить (або знімає) її на повідомлення
                val sealView = LocalView.current
                val sealImg = remember(Seal.version.intValue) { Seal.preview(rctx) }
                if (sealImg != null) androidx.compose.foundation.Image(sealImg, L("Поставити печатку"),
                    Modifier.padding(end = 2.dp).size(42.dp).clip(CircleShape)
                        .background(if (m.sealMine != null) c.accent.copy(alpha = 0.25f) else Color.Transparent)
                        .clickable { Haptic.long(sealView); Repo.seal(m); menuFor = null }.padding(4.dp))
                QuickReactionRow(m.reactionMine, { pick(it) }) { e ->
                    Haptic.long(sealView); Prefs.setDoubleTap(e)
                    Toast.makeText(ctx, L("Подвійний дотик тепер ставить {0}", e), Toast.LENGTH_SHORT).show()
                }
                Box(Modifier.size(40.dp).glass(CircleShape, strong = true, depth = 8.dp).clickable { allEmoji = !allEmoji }, contentAlignment = Alignment.Center) {
                    Icon(if (allEmoji) Lu.X else Lu.Plus, L("Усі емодзі"), tint = c.accent)
                }
            }
            if (allEmoji) {
                EmojiGrid((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.62f).dp, Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) { pick(it) }
                return@GlassSheet
            }
            // пунктів буває з півтора десятка: на малому екрані чи з великим шрифтом нижні, зокрема «Видалити», було не дістати
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(10.dp))
            if (m.fromMe && m.status == 0 && m.sendAt != 0L) {
                Text(
                    if (m.sendAt == -1L) L("⏰  Буде надіслано, коли {0} з'явиться в мережі", ch?.peerName ?: L("співрозмовник"))
                    else L("⏰  Заплановано на {0} о {1}", dayLower(dayLabel(m.sendAt)), timeOf(m.sendAt)),
                    color = c.accent, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 10.dp)
                )
                MenuItem(Lu.SendHorizontal, L("Надіслати зараз")) { Repo.sendNow(m); menuFor = null }
                MenuItem(Lu.TrashTwo, L("Скасувати відправку"), danger = true) { Repo.cancelScheduled(m); menuFor = null }
                Spacer(Modifier.height(28.dp))
                return@Column
            }
            // Одноразове: ні копіювати, ні пересилати, ні зберігати — лише відкрити (дотиком) або видалити
            if (m.once) {
                if (m.fromMe && m.status == -1) MenuItem(Lu.RefreshCw, L("Надіслати ще раз")) { Repo.retry(m); menuFor = null }
                MenuItem(Lu.TrashTwo, L("Видалити"), danger = true) { deleteFor = m; menuFor = null }
                Spacer(Modifier.height(28.dp))
                return@Column
            }
            // Не надіслалось («!»): тап по кружечку/відео керує плеєром, тож повтор має бути й тут
            if (m.fromMe && m.status == -1) MenuItem(Lu.RefreshCw, L("Надіслати ще раз")) { Repo.retry(m); menuFor = null }
            if (m.type == "call" && !isGroup) MenuItem(Lu.Phone, L("Передзвонити")) { menuFor = null; startCall(m.text?.startsWith("v") == true) }
            MenuItem(Lu.Reply, L("Відповісти")) { endEdit(); replyTo = m; menuFor = null }
            // панель відкривається до половини: те, що роблять щодня, — серед перших
            if (!m.text.isNullOrEmpty() && m.type != "call") MenuItem(Lu.Copy, L("Копіювати")) {
                // без службових ** __ || — вставиться чистий текст (спойлер розкриваємо: копіюю ж я)
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("text", RichText.plain(m.text!!, hideSpoilers = false)))
                // Android 13+ сам показує вставлене; на старіших — інакше не видно, що спрацювало
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
                menuFor = null
            }
            if (m.fromMe && m.type == "text" && m.status >= 1 && Ask.of(m) == null && !Simple.of(m)) MenuItem(Lu.Pencil, L("Редагувати")) { startEdit(m); menuFor = null }
            if (Repo.canForward(m)) MenuItem(Lu.Forward, L("Переслати")) { forwardMsgs = listOf(m); menuFor = null }
            // альбом зберігається цілим: інакше довелося б заходити в меню кожного фото
            val album = feed.albumOf(m.id)?.filter { ua.dvoie.chat.media.SaveToPhone.canSave(it) || ua.dvoie.chat.media.SaveToPhone.canFetch(it) }?.takeIf { it.size > 1 }
            if (album != null) MenuItem(Lu.Download, L("Зберегти весь альбом · {0}", album.size)) { saver(album); menuFor = null }
            MenuItem(Lu.TrashTwo, L("Видалити"), danger = true) { deleteFor = m; menuFor = null }
            MenuItem(Lu.ListChecks, L("Виділити кілька")) { startSelect(m.id) }
            if (ua.dvoie.chat.media.ShareOut.canShare(m)) MenuItem(Lu.ShareTwo, L("Поділитися")) { shareOut(listOf(m)); menuFor = null }
            if (isGroup && m.fromMe && m.status >= 1) MenuItem(Lu.CheckCheck, L("Хто прочитав")) { readInfo = m; menuFor = null }
            if (m.type == "location") m.text?.split(",")?.let { p -> p.getOrNull(0)?.toDoubleOrNull()?.let { la -> p.getOrNull(1)?.toDoubleOrNull()?.let { lo -> la to lo } } }
                ?.let { pt -> MenuItem(Lu.Navigation, L("Маршрут")) { routeTo = pt; menuFor = null } }
            if (m.id in Prefs.pinList(chatId)) MenuItem(Lu.Pin, L("Відкріпити")) { Repo.pin(chatId, m.id, false); menuFor = null }
            else if (m.type != "call") MenuItem(Lu.Pin, L("Закріпити")) { Repo.pin(chatId, m.id); menuFor = null; Toast.makeText(ctx, L("Повідомлення закріплено"), Toast.LENGTH_SHORT).show() }
            if (!m.text.isNullOrEmpty() && m.type != "call" && m.type != "location" && m.type != "live" && m.openAt <= System.currentTimeMillis()) MenuItem(Lu.Type, L("Виділити частину")) { cutFrom = m; menuFor = null }
            // сховане під спойлером не витягуємо: plain(…, true) лишає замість нього крапки
            val digits = remember(m.id, m.text) { if (m.type == "text" && m.openAt <= System.currentTimeMillis()) Smart.numbers(RichText.plain(m.text ?: "", true)) else emptyList() }
            if (m.type == "text" && m.openAt <= System.currentTimeMillis() && (m.text?.length ?: 0) >= 240) MenuItem(Lu.BookOpen, L("Читати")) { reading = m; menuFor = null }
            if (digits.isNotEmpty()) MenuItem(Lu.Hash, L("Показати цифри")) { digitsOf = digits; menuFor = null }
            if (m.type != "call" && m.openAt <= System.currentTimeMillis()) MenuItem(Lu.AlarmClock, L("Нагадати")) { remindFor = m; menuFor = null }
            if (m.type == "image" && m.localPath != null && m.dl == 0) MenuItem(Lu.Pencil, L("Редагувати й надіслати")) {
                editImage = java.io.File(m.localPath); menuFor = null
            }
            if (ua.dvoie.chat.media.SaveToPhone.canSave(m)) MenuItem(Lu.Download, if (album != null) L("Зберегти лише це") else when (m.type) {
                "image", "video", "round" -> L("Зберегти в галерею")
                "file" -> L("Зберегти в «Завантаження»")
                else -> L("Зберегти на телефон")
            }) { saver(listOf(m)); menuFor = null }
            // свій стікер — за файлом на телефоні; KLIPY — за посиланням
            val favUrl = if (m.type == "sticker" && m.localPath != null) m.localPath.takeIf { m.dl == 0 } else m.remotePath
            if ((m.type == "gif" || m.type == "sticker") && favUrl != null) {
                val kind = if (m.type == "gif") "gifs" else "stickers"
                val item = Klipy.Item(favUrl, favUrl, favUrl, m.width, m.height)
                val isFav = remember(m.id) { StickerStore.isFav(ctx, kind, item.id) }
                MenuItem(Lu.Star, if (isFav) L("Прибрати з обраних") else L("В обрані")) {
                    val now = StickerStore.toggleFav(ctx, kind, item)
                    Toast.makeText(ctx, if (now) L("Додано в обрані") else L("Прибрано з обраних"), Toast.LENGTH_SHORT).show()
                    menuFor = null
                }
            }
            // У свій набір: отриманий (чи свій) стікер-файл або фото. Чужі пакети Telegram не додаються (docs/LEGAL.md).
            if ((m.type == "sticker" || m.type == "image") && !m.once && m.localPath != null && m.dl == 0 && java.io.File(m.localPath).exists()) {
                MenuItem(Lu.ImagePlus, L("Додати в мій набір стікерів")) { toMyPack = m; menuFor = null }
            }
            if (m.type == "file" && MyStickers.isPackFile(m.fileName, m.mime) && m.localPath != null && m.dl == 0) {
                MenuItem(Lu.Smile, L("Додати набір стікерів")) { packImport = m; menuFor = null }
            }
            Spacer(Modifier.height(28.dp))
            }
        }
    }

    onceView?.let { m ->
        val why = Once.blocked(m)
        if (why != null) { LaunchedEffect(m.id) { Toast.makeText(ctx, why, Toast.LENGTH_SHORT).show(); onceView = null } }
        else OnceViewer(m) { onceView = null }
    }
    deleteFor?.let { m ->
        var both by remember { mutableStateOf(m.fromMe) }   // чуже типово зникає лише в мене: автор не чекає, що його слова зітре хтось інший
        // У групі для всіх — своє, а чуже — лише адмін (інші телефони приймають «del» тільки від автора чи адміна)
        val group = ch?.isGroup == true
        val canAll = !group || m.fromMe || ch?.role == "owner" || ch?.role == "admin"
        GlassDialog(
            onDismissRequest = { deleteFor = null },
            containerColor = c.card,
            title = { Text(L("Видалити повідомлення?")) },
            text = {
                if (canAll) Row(Modifier.clickable { both = !both }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(both, { both = it })
                    Text(if (group) L("Також видалити для всіх") else L("Також видалити у співрозмовника"))
                }
            },
            confirmButton = {
                TextButton({ Repo.delete(m, both && canAll); deleteFor = null }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleteFor = null }) { Text(L("Скасувати")) } }
        )
    }
    }
}

@Composable
private fun MenuItem(icon: ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (danger) color else LocalChat.current.accent)
        Spacer(Modifier.width(20.dp))
        Text(text, color = color, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

/** Кнопка панелі виділення: вужча за звичайну (44 замість 48 dp) — усі дії вміщаються й на вузькому телефоні. */
@Composable
private fun BarButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(width = 44.dp, height = 48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

/** Тонкий роздільник груп у меню «Ще». */
@Composable
private fun MenuGap() {
    val c = LocalChat.current
    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(0.8.dp).background(c.secondary.copy(alpha = 0.18f)))
}

@Composable
private fun EncryptionNotice() {
    val c = LocalChat.current
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Row(
            (if (LocalOnPhoto.current) Modifier.clip(Rd.m).background(c.bg.copy(alpha = .78f)) else Modifier.glass(Rd.m)).padding(horizontal = 14.dp, vertical = 8.dp),   // над краєвидом чи фото скла замало: крізь нього не прочитати
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Lu.Lock, null, tint = c.accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(L("Наскрізне шифрування. Ключі лише на ваших телефонах."), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}


/** Що відкривається дотиком ([openMedia]); дотик по решті показує меню повідомлення. */
private val OPENABLE = setOf("image", "video", "file")

internal fun openMedia(ctx: Context, nav: NavController, m: Msg) {
    // великий файл чекає на дотик ([Repo.autoLimit]) — дотик будь-де по ньому, а не лише по значку
    val path = m.localPath ?: run { if (m.dl == 1 && m.fileSize > Repo.autoLimit()) Repo.downloadNow(m.id)
        if (m.dl == ua.dvoie.chat.data.Space.GONE) Toast.makeText(ctx, L("Цей файл прибрали з телефона, щоб звільнити місце"), Toast.LENGTH_SHORT).show(); return }
    when (m.type) {
        "image", "video" -> nav.navigate("view/${m.id}")
        "file" -> {
            // файл могли стерти з пам'яті (очищення, перенесення) — підказка замість падіння
            val f = File(path)
            val uri = if (f.exists()) runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f) }.getOrNull() else null
            if (uri == null) { Toast.makeText(ctx, L("Файлу вже немає на цьому телефоні"), Toast.LENGTH_SHORT).show(); return }
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, m.mime ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { ctx.startActivity(Intent.createChooser(i, m.fileName ?: L("Відкрити"))) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun InputBar(
    chatId: String,
    text: String,
    onText: (String) -> Unit,
    context: Msg?,
    changed: Boolean = false,
    editing: Boolean,
    peerName: String,
    onCloseContext: () -> Unit,
    onSend: () -> Unit,
    onSendWith: (silent: Boolean, sendAt: Long, openAt: Long) -> Unit = { _, _, _ -> },
    onSendUrgent: () -> Unit = {},
    onSendOnce: (Int) -> Unit = {},
    /** Набраний текст може піти підписом до фото. */
    canCaption: Boolean = false,
    onPickMedia: (List<android.net.Uri>) -> Unit,
    onPickFile: (List<android.net.Uri>) -> Unit,
    onVoice: (String, File, Long, String?, Boolean) -> Unit,   // останнє — одноразове: режим у мить, коли відпустили
    vc: VideoNoteController,
    onRound: (File, Long, Boolean) -> Unit,
    onGif: (Klipy.Item, Boolean) -> Unit,
    onActivity: (String) -> Unit = {},
    onLocation: () -> Unit = {},
    onLater: () -> Unit = {},
    onPlan: (() -> Unit)? = null,
    onContact: (String) -> Unit = {},
    topH: Int = 0,
    busy: androidx.compose.runtime.MutableState<Boolean> = remember { mutableStateOf(false) },
) {
    val ctx = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val gscope = rememberCoroutineScope()
    // Пам'ятаємо, що використовували останнім: мікрофон чи кружечок (і після перезапуску).
    val uiPrefs = remember { ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    var videoMode by remember { mutableStateOf(uiPrefs.getBoolean("videoMode", false)) }
    var hint by remember { mutableStateOf(false) }; var hintSays by remember { mutableStateOf("") }   // порожньо — як записати
    val roundNow = L("Готово. Утримуйте кнопку — і кружечок пишеться")
    val camPerm = rememberAsk(L("Щоб записати кружечок, потрібен доступ до камери й мікрофона")) { hintSays = roundNow; hint = true }   // той самий дотик уже минув — кажемо, що далі
    // Кнопка «камера» у полі вводу: фото одразу, без шторки вкладень. Saveable: поки відкрита камера, система могла вивантажити застосунок
    var shotUri by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val shot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = shotUri; if (ok && u != null) onPickMedia(listOf(u)) }
    val shotPerm = rememberAsk(L("Щоб зняти фото, потрібен доступ до камери")) { shotUri?.let { shot.launch(it) } }
    fun shootPhoto() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(dir, "photo_${System.currentTimeMillis()}.jpg"))
        shotUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shot.launch(u)
        else shotPerm(listOf(Manifest.permission.CAMERA))
    }
    val c = LocalChat.current
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var attachSheet by rememberSaveable { mutableStateOf(false) }   // камеру відкривають звідси: без панелі після повороту знімок нікому прийняти
    val panel = rememberPanelPull(chatId, topH)
    val emojiOpen = panel.level > 0
    val imeNow = WindowInsets.ime; val imeGoal = WindowInsets.imeAnimationTarget; val imeDens = androidx.compose.ui.platform.LocalDensity.current
    var fieldFocus by remember { mutableStateOf(false) }
    // клавіатура для повідомлення змінює панель; для пошуку в самій панелі — ні
    val imeUp = WindowInsets.isImeVisible
    LaunchedEffect(imeUp, fieldFocus) { if (imeUp && fieldFocus && panel.level > 0) panel.giveToKeyboard({ imeGoal.getBottom(imeDens) }, { imeNow.getBottom(imeDens) }) }
    val fieldScroll = androidx.compose.foundation.rememberScrollState()
    val fieldAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val fieldText = remember { arrayOfNulls<() -> androidx.compose.ui.text.TextLayoutResult?>(1) }
    // «Чернетка-гармошка»: складена в рядок двома пальцями; змінили текст (дописали, надіслали, почали правку) — розгортається сама
    var folded by rememberSaveable { mutableStateOf(false) }; var foldLines by remember { mutableIntStateOf(0) }
    var foldText by remember { mutableStateOf<String?>(null) }
    val recording = remember { mutableStateOf(false) }
    val locked = remember { mutableStateOf(false) }
    var recStart by remember { mutableLongStateOf(0L) }
    var recNow by remember { mutableLongStateOf(0L) }
    val recCancel = with(androidx.compose.ui.platform.LocalDensity.current) { REC_CANCEL.toPx() }; val recLock = with(androidx.compose.ui.platform.LocalDensity.current) { REC_LOCK.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var amp by remember { mutableFloatStateOf(0f) }
    val samples = remember { mutableListOf<Float>() }
    val recorder = remember { VoiceRecorder(ctx) }
    val recId = remember { mutableStateOf("") }
    val hasText = text.isNotBlank() || editing
    val emptyEdit = L("Порожнє не зберегти. Напишіть щось або видаліть повідомлення")
    var sendMenu by remember { mutableStateOf(false) }
    var oncePick by remember { mutableStateOf(false) }
    var schedule by remember { mutableStateOf(false) }
    var capsule by remember { mutableStateOf(false) }
    // Стан поля вводу синхронізується з батьківським текстом (чернетка, редагування, очищення після відправки).
    val field = rememberTextFieldState(text)
    LaunchedEffect(folded, field.text.toString()) { val t = field.text.toString(); if (!folded) foldText = null else if (foldText == null) foldText = t else if (foldText != t) folded = false }
    DisposableEffect(field) {
        val at = { val p = fieldAt[0]; val l = fieldText[0]?.invoke()
            if (p == null || l == null || !p.isAttached) null
            else l.getCursorRect(field.selection.min.coerceIn(0, l.layoutInput.text.length)).let { r -> p.localToWindow(androidx.compose.ui.geometry.Offset((r.left - r.height * 0.4f).coerceAtLeast(0f), r.center.y - fieldScroll.value)) } }
        EmojiFly.target = at
        onDispose { if (EmojiFly.target === at) EmojiFly.target = null }
    }
    // Меню виділення з форматуванням (замість окремої панелі, яку перекривало системне меню).
    val formatToolbar = remember(view) {
        FormatToolbar(view) { k ->
            val sel = field.selection
            val (nt, ns, ne) = RichText.toggle(field.text.toString(), sel.min, sel.max, k)
            field.edit { replace(0, length, nt); selection = androidx.compose.ui.text.TextRange(ns, ne) }
        }
    }
    val link = remember(field) { FieldLink(text) }
    val foreign = remember(text) { link.foreign(text) }   // саме під час побудови: далі людина могла вже дописати літеру
    LaunchedEffect(text) { if (foreign) { link.set(text); if (field.text.toString() != text) field.setTextAndPlaceCursorAtEnd(text) } }
    val latestOnText by rememberUpdatedState(onText)
    val flush = remember(field) { { field.text.toString().let { if (link.typed(it)) latestOnText(it) } } }
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect { flush() } }
    // згортання (тут зберігається стан для повороту) і вихід із чату (чернетка) — не чекаючи корутини
    val lifeNow = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(field, lifeNow) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) flush() }
        lifeNow.lifecycle.addObserver(o); onDispose { lifeNow.lifecycle.removeObserver(o); flush() }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) onPickMedia(it)
    }
    // кілька файлів одразу (довгий тап у системному виборі — позначити ще)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) onPickFile(it) }
    val micPerm = rememberAsk(L("Щоб записати голосове, потрібен доступ до мікрофона")) { hintSays = ""; hint = true }

    data class VoicePreview(val id: String, val file: File, val dur: Long, val wf: String?, val quiet: Boolean = false)
    // поворот екрана не губить записаного; кинуте назавжди прибере Repo.sweepPreviews
    var preview by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<VoicePreview?, ArrayList<String>>(
        save = { p -> if (p == null) arrayListOf() else arrayListOf(p.id, p.file.path, p.dur.toString(), p.wf.orEmpty(), if (p.quiet) "1" else "") },
        restore = { l -> if (l.size < 5) null else VoicePreview(l[0], File(l[1]), l[2].toLongOrNull() ?: 0, l[3].ifEmpty { null }, l[4] == "1").takeIf { it.file.exists() } },
    )) { mutableStateOf<VoicePreview?>(null) }
    var recPaused by remember { mutableStateOf(false) }
    androidx.compose.runtime.SideEffect { busy.value = recording.value || preview != null || vc.active }
    DisposableEffect(preview?.file) { Repo.openPreview = preview?.file?.path; onDispose { Repo.openPreview = null } }

    /** Зупинити запис і показати прослуховування перед відправкою. */
    /** Запису немає, а людина його чекала: надто короткий — підказуємо, як записати; не вдався ([dur] −1) — кажемо прямо. */
    fun notRecorded(dur: Long) {
        Haptic.reject(view)
        if (dur < 0) Toast.makeText(ctx, L("Запис не вдався. Спробуйте ще раз"), Toast.LENGTH_LONG).show() else { hintSays = ""; hint = true }
    }

    fun stopToPreview() {
        val wf = encodeWaveform(samples.toList())
        recording.value = false; locked.value = false; recPaused = false
        val id = recId.value
        recorder.finish { dur, f ->
            if (dur > MIN_REC && f != null) { preview = VoicePreview(id, f, dur, wf); Repo.keepPreview(f, true); SoundFx.recStop() }
            else { f?.delete(); notRecorded(dur) }
        }
    }

    fun sendPreview() {
        val p = preview ?: return
        if (AudioPlayer.state.value.id == "pv_" + p.id) AudioPlayer.stop()
        preview = null; Repo.keepPreview(p.file, false)
        if (!p.file.exists()) { Toast.makeText(ctx, L("Запису вже немає. Запишіть ще раз"), Toast.LENGTH_SHORT).show(); return }
        Haptic.confirm(view)
        onVoice(p.id, p.file, p.dur, p.wf, Repo.onceFor(chatId))
    }

    fun dropPreview() {
        val p = preview ?: return
        if (AudioPlayer.state.value.id == "pv_" + p.id) AudioPlayer.stop()
        p.file.delete(); preview = null; Repo.keepPreview(p.file, false)
        Haptic.tick(view); SoundFx.trash()
    }

    fun finishRecording(send: Boolean) {
        if (!recording.value) { dragX = 0f; dragY = 0f; return }   // мікрофон так і не ввімкнувся або запис уже зупинено
        recPaused = false
        recording.value = false
        locked.value = false
        val elapsed = recorder.elapsed()   // без пауз
        if (!send) { recorder.drop(); Haptic.tick(view); SoundFx.trash() }
        else if (elapsed < MIN_REC) { recorder.drop(); notRecorded(elapsed) }
        else {
            val quiet = Smart.tooQuiet(samples.toList(), elapsed)
            val id = recId.value; val wf = encodeWaveform(samples.toList()); val once = Repo.onceFor(chatId)
            recorder.finish { dur, f ->
                if (dur > 0 && f != null && quiet) { preview = VoicePreview(id, f, dur, wf, true); Repo.keepPreview(f, true); Haptic.reject(view) }   // мікрофон майже нічого не почув — спершу послухати
                else if (dur > 0 && f != null) {
                    Haptic.confirm(view)
                    SoundFx.recStop()
                    onVoice(id, f, dur, wf, once)
                }
                else { f?.delete(); notRecorded(-1) }
            }
        }
        dragX = 0f; dragY = 0f
    }

    // Вийшли з чату чи згорнули застосунок посеред запису — мікрофон не має лишатися ввімкненим.
    // Запис «із замком» стає прослуховуванням (як у Telegram), утримуваний — скасовується.
    val recLife = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(recLife) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && recording.value) {
                if (locked.value) stopToPreview() else finishRecording(send = false)
            }
        }
        recLife.lifecycle.addObserver(obs)
        onDispose { recLife.lifecycle.removeObserver(obs); if (recording.value) { recording.value = false; locked.value = false; recorder.drop() } }
    }

    LaunchedEffect(recording.value) {
        if (recording.value) samples.clear()
        while (recording.value) {
            recNow = recStart + recorder.elapsed()
            if (!recorder.paused) {
                val raw = if (Aurora.debugSilent) 0f else (recorder.level() / 12000f).coerceIn(0f, 1f)
                amp = max(raw, amp * 0.82f)
                samples.add(raw)
                onActivity("voice")
            } else amp = 0f
            delay(80)
        }
        amp = 0f
    }
    LaunchedEffect(hint, hintSays) { if (hint) { delay(if (hintSays.isEmpty()) 2200L else 3400L); hint = false; delay(300); hintSays = "" } }
    // Запис кружечка — та сама стрічка внизу, що й для голосового
    val videoRec = vc.active
    DisposableEffect(recording.value || videoRec) { Awake.recording.value = recording.value || videoRec; onDispose { Awake.recording.value = false } }
    KeepScreen(recording.value || videoRec)   // запис «із замком»: екран гаснув сам, застосунок ставав фоновим — і запис обривався посеред слова
    LaunchedEffect(videoRec) { while (vc.active) { recNow = System.currentTimeMillis(); delay(100) } }
    val btnScale = animateFloatAsState(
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

    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 4.dp)) {
            AnimatedVisibility(hint) {
                Text(
                    hintSays.ifEmpty { L("Утримуйте мікрофон, щоб записати. Потягніть угору — запис без рук.") },
                    color = Color.White, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(bottom = 6.dp).clip(Rd.s)
                        .background(Color(0xCC1F1A3A)).padding(horizontal = 12.dp, vertical = 8.dp)
                )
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
                    Modifier.padding(bottom = 6.dp).glass(Rd.m, strong = true, depth = 8.dp),
                    contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(suggestions.size) { i ->
                        val s = suggestions[i]
                        StickerImage(s.url, Modifier.size(64.dp).clip(Rd.s).clickable {
                            Haptic.confirm(view)
                            StickerStore.addRecent(ctx, "stickers", s)
                            onGif(s, true)
                            field.edit { replace(0, length, "") }
                        })
                    }
                }
            }
            // стрічка запису розтягується щокадру: ширину читає лише розкладка, прозорість — лише малювання
            val recOpen = animateFloatAsState(if (recording.value || videoRec) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 320f), label = "recOpen")
            val recLocked = if (videoRec) vc.locked else locked.value
            val recLevel = if (videoRec) vc.level else amp
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fullW = maxWidth
                // Пігулка з полем вводу: під час запису згасає, поки кнопка розтягується поверх неї. Відповідаєте — згасає лише рядок поля:
                // смужка «Відповідь: …» лишається, саме тоді й хочеться глянути, на що (25.12.2026)
                val fade = { (1f - recOpen.value * 2.2f).coerceIn(0f, 1f) }
                Column(
                    Modifier.align(Alignment.BottomStart).padding(end = 66.dp).fillMaxWidth()
                        .graphicsLayer { alpha = if (context != null) 1f else fade() }
                        .glass(if (c.horizon) RoundedCornerShape(28.dp) else Rd.l, strong = !c.dark, depth = 12.dp)
                        // потягнули поле вгору — смайли, GIF і стікери; довгий текст у полі гортається сам
                        // звели два пальці — довга чернетка складається в рядок, і видно, на що відповідаєш
                        .pinches({ folded || (fieldText[0]?.invoke()?.lineCount ?: 0) >= 3 }) { f -> if (f != folded) { Haptic.threshold(view); folded = f; if (!f) focus.requestFocus() } }
                        .pullsPanel(panel, { !recording.value && preview == null && fieldScroll.maxValue == 0 }) { keyboard?.hide() }
                        .animateContentSize(spring(dampingRatio = 0.72f, stiffness = 340f))
                ) {
                    if (context != null) {
                        val rise = rememberQuoteRise(context.id + if (changed) context.text else "")
                        Row(Modifier.padding(start = 14.dp, top = 8.dp, end = 4.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {   // знизу — щоб стрічка запису (вона вища за поле) не зачіпала напису
                            QuoteBar(rise, c.brand)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f).graphicsLayer { alpha = rise.ink.value }) {
                                Text(
                                    if (editing) L("Редагування") else if (changed) L("Повідомлення змінилося") else if (context.fromMe) L("Відповідь собі") else L("Відповідь: {0}", peerName),
                                    color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                                )
                                Text(Notifier.preview(context), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = c.text)
                            }
                            IconButton(onCloseContext, Modifier.size(36.dp)) { Icon(Lu.X, L("Скасувати"), tint = c.secondary) }
                        }
                    }
                    if (preview?.quiet == true && !recording.value) Text(L("Схоже, запис дуже тихий. Прослухайте його або запишіть ще раз"), color = c.accent, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp))
                    Row(Modifier.heightIn(min = 52.dp).graphicsLayer { alpha = if (context != null) fade() else 1f }, verticalAlignment = Alignment.CenterVertically) {
                        val pv = preview
                        if (pv != null && !recording.value) {
                            val pnow by AudioPlayer.now.collectAsState()
                            val mine = pnow.id == "pv_" + pv.id
                            val pst = if (mine) AudioPlayer.state.collectAsState() else null
                            IconButton({ dropPreview() }) { Icon(Lu.TrashTwo, L("Видалити запис"), tint = Color(0xFFFF4D67), modifier = Modifier.size(21.dp)) }
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(c.accent)
                                    .clickable { Haptic.tick(view); AudioPlayer.toggle("pv_" + pv.id, pv.file.path, L("Ваш запис"), null) },
                                contentAlignment = Alignment.Center
                            ) { Icon(if (mine && pnow.playing) Lu.PauseFill else Lu.PlayFill, null, tint = c.onAccent, modifier = Modifier.size(22.dp)) }
                            Spacer(Modifier.width(10.dp))
                            LinearProgressIndicator(
                                progress = { pst?.value?.progress ?: 0f }, color = c.accent, trackColor = c.accent.copy(alpha = 0.25f),
                                modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            val at by remember(pst, pv.dur) { derivedStateOf { durText(pst?.value?.posMs?.takeIf { it > 0 } ?: pv.dur) } }
                            Text(at, color = c.secondary, fontSize = 14.sp)
                            Spacer(Modifier.width(14.dp))
                        } else {
                            IconButton({
                                Haptic.tick(view)
                                if (emojiOpen) { focus.requestFocus(); keyboard?.show() }
                                else { panel.open(imeNow.getBottom(imeDens)); keyboard?.hide() }
                            }) {
                                SwapIcon(emojiOpen, Lu.Smile, Lu.Keyboard, L("Смайли"), if (emojiOpen) c.accent else c.secondary)
                            }
                            val rowScope = this
                            if (folded) Row(Modifier.weight(1f).clickable(onClickLabel = L("Розгорнути чернетку")) { folded = false; Haptic.tick(view); focus.requestFocus(); keyboard?.show() }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(field.text.toString().trim().replace('\n', ' '), color = c.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Text(L("рядків: {0}", foldLines), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                            }
                            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalTextToolbar provides formatToolbar) { with(rowScope) {
                            BasicTextField(
                                state = field,
                                textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Onest),
                                cursorBrush = SolidColor(c.accent),
                                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6), scrollState = fieldScroll,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                modifier = (if (folded) Modifier.size(0.dp) else Modifier.weight(1f).padding(vertical = 14.dp)).focusRequester(focus)   // складене поле живе далі: текст, курсор і виділення на місці
                                    .onFocusChanged { fieldFocus = it.isFocused }
                                    .contentReceiver(receiver).onPlaced { fieldAt[0] = it },
                                onTextLayout = { fieldText[0] = it; if (!folded) it()?.lineCount?.let { n -> if (n != foldLines) foldLines = n } },
                                decorator = { inner ->
                                    if (field.text.isEmpty()) Text(L("Повідомлення@@одне"),
                                        color = c.secondary, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    inner()
                                }
                            )
                            } }
                            IconButton({ attachSheet = true }, Modifier.size(40.dp)) { Icon(Lu.Paperclip, L("Прикріпити"), tint = c.secondary, modifier = Modifier.size(21.dp)) }
                            if (!hasText) IconButton({ shootPhoto() }, Modifier.size(40.dp)) { Icon(Lu.Camera, L("Камера"), tint = c.secondary, modifier = Modifier.size(21.dp)) }
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                // ---- Запис: кнопка мікрофона розтягується вліво на всю ширину, всередині — світні хвилі ----
                val recSeen by remember { androidx.compose.runtime.derivedStateOf { recOpen.value > 0.01f } }
                if (recSeen) {
                    val wide = { recOpen.value.coerceIn(0f, 1f) }
                    val rv = remember { androidx.compose.animation.core.Animatable(0f) }
                    LaunchedEffect(recording.value || videoRec) {
                        if (recording.value || videoRec) { rv.snapTo(0f); delay(120); rv.animateTo(1f, tween(700, easing = androidx.compose.animation.core.CubicBezierEasing(0.16f, 0.9f, 0.25f, 1f))) }
                        else rv.animateTo(0f, tween(260))
                    }
                    val tr = rememberInfiniteTransition(label = "rec")
                    val blink = tr.animateFloat(1f, 0.25f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "a")
                    val spin = tr.animateFloat(0f, 360f, infiniteRepeatable(tween(3600, easing = androidx.compose.animation.core.LinearEasing)), label = "spin")
                    val neonLvl = animateFloatAsState(if ((recording.value && !recPaused) || videoRec) kotlin.math.sqrt(recLevel) else 0f, spring(dampingRatio = 0.8f, stiffness = 200f), label = "neon")
                    Box(
                        Modifier.align(Alignment.BottomEnd).layout { m, _ ->
                            val w = (56.dp + (fullW - 56.dp) * wide()).roundToPx(); val h = 56.dp.roundToPx()
                            val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(w, h)); layout(w, h) { p.place(0, 0) }
                        }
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
                                    val o = wide()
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
                            .softShadow(Rd.l, 10.dp, Aurora.glow(c, 0.45f))
                            .clip(Rd.l).background(c.brand)
                            .clickable(interactionSource = null, indication = null) {}
                    ) {
                        // кнопка «темніє» зсередини, щоб сяйво було видно
                        Box(Modifier.matchParentSize().drawBehind { drawRect(Color(0xFF110C2A), alpha = 0.62f * wide()) })
                        Row(Modifier.fillMaxSize().graphicsLayer { alpha = ((wide() - 0.45f) * 2.2f).coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
                            if (recLocked) {
                                IconButton({ if (videoRec) { Haptic.tick(view); SoundFx.trash(); vc.finish(false) { _, _ -> } } else finishRecording(false) }, Modifier.size(44.dp)) {
                                    Icon(Lu.TrashTwo, L("Скасувати"), tint = Color(0xFFFF7A8C), modifier = Modifier.size(21.dp)) }
                            } else Spacer(Modifier.width(16.dp))
                            Box(Modifier.size(8.dp).clip(CircleShape).drawBehind { drawRect(Color(0xFFFF4D67), alpha = if (recPaused) 0.4f else blink.value) })
                            Spacer(Modifier.width(7.dp))
                            // цифри однакової ширини в рамці фіксованої ширини: таймер не «штовхає» хвилі щосекунди
                            Text(durText(max(0L, recNow - (if (videoRec) vc.startedAt else recStart))), fontSize = 15.sp, color = Color.White,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.widthIn(min = 44.dp),
                                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                            Box(Modifier.weight(1f).fillMaxHeight().then(if (videoRec) Modifier.clipToBounds() else Modifier), contentAlignment = Alignment.CenterStart) {
                                if (videoRec) {
                                    // Кружечок: картинка вже є вгорі, тож тут лише підказка
                                    val cancelling = !vc.locked && vc.cancelDrag < -recCancel
                                    Text(
                                        when { vc.locked -> L("Запис кружечка"); cancelling -> L("Відпустіть — скасувати"); else -> L("‹  Проведіть, щоб скасувати") },
                                        color = if (cancelling) Color(0xFFFF7A8C) else Color.White.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 1,
                                        modifier = Modifier.padding(start = 12.dp)
                                            .offset { IntOffset(if (vc.locked) 0 else (vc.cancelDrag.coerceIn(-recCancel, 0f) * 0.35f).toInt(), 0) }
                                    )
                                } else GlowWaves(if (recPaused || !recording.value) 0f else kotlin.math.sqrt(amp), rv.value,
                                    Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp), gain = 0.47f)
                                // Потягнули вліво за межу — червоний кошик: відпустіть, і запис скасується
                                if (!videoRec && !locked.value && dragX < -recCancel) Icon(Lu.TrashTwo, L("Скасувати"), tint = Color(0xFFFF7A8C),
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
                Box(Modifier.align(Alignment.BottomEnd), contentAlignment = Alignment.Center) {
                    val recNow = recording.value || videoRec
                    var shut by remember { mutableStateOf(false) }   // замок зачинився й уже зник
                    LaunchedEffect(recNow) { if (!recNow) shut = false }
                    // мікрофон іде за пальцем угору до замка; відпустили чи замкнули — пружиною назад
                    val rise = { if (!recNow || recLocked) 0f else (if (videoRec) vc.lockDrag else dragY).coerceIn(-recLock, 0f) }
                    val back = remember { Animatable(0f) }
                    LaunchedEffect(recNow, recLocked) {
                        if (recNow && !recLocked) androidx.compose.runtime.snapshotFlow(rise).collect { back.snapTo(it) }
                        else if (back.value != 0f) back.animateTo(0f, spring(0.6f, 500f))
                    }
                    if (recNow && !shut) RecLock({ -rise() / recLock }, recLocked, { shut = true }, Modifier.offset(y = (-124).dp))
                    fun sendRound() {
                        val once = Repo.onceFor(chatId)
                        vc.finish(true) { f, dur -> if (f != null) { SoundFx.recStop(); Haptic.confirm(view); onRound(f, dur, once) } else notRecorded(dur) }
                    }
                    fun recGesture(): Modifier = Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(); val finger = down.id; val from = down.position   // межі «скасувати» й «замок» — від того, де торкнулись, а не від середини кнопки
                            // записане із замком іде, коли палець відпустили на кнопці: торкнулись і передумали — відведіть убік
                            if (vc.active && vc.locked) { if (releasedOn(finger)) sendRound(); return@awaitEachGesture }
                            if (locked.value) { if (releasedOn(finger)) finishRecording(true); return@awaitEachGesture }
                            // Короткий тап — перемкнути голосове / кружечок (як у Telegram).
                            var taken = false; var aside = false
                            val quickUp = withTimeoutOrNull(220) {
                                while (true) { val p = awaitPointerEvent().changes.firstOrNull { it.id == finger }
                                    if (lost(p)) { taken = true; break }
                                    if (!p!!.pressed) { aside = p.position.x !in 0f..size.width.toFloat() || p.position.y !in 0f..size.height.toFloat(); break } }
                            }
                            if (taken || quickUp != null && aside) return@awaitEachGesture
                            if (quickUp != null) {
                                Haptic.tick(view)
                                // найперший дотик лише пояснює: мікрофон мовчки ставав камерою, і людина, гадаючи, що говорить, надсилала відео з собою
                                if (!uiPrefs.getBoolean("mic_known", false)) { uiPrefs.edit().putBoolean("mic_known", true).apply(); hintSays = L("Утримуйте, щоб говорити. Короткий дотик перемикає на кружечок — відео з вами."); hint = true; return@awaitEachGesture }
                                videoMode = !videoMode
                                uiPrefs.edit().putBoolean("videoMode", videoMode).apply()
                                hintSays = if (videoMode) L("Тепер кружечок: відео з вами. Торкніться ще раз — повернеться голосове.") else L("Тепер голосове: утримуйте, щоб говорити."); hint = true
                                return@awaitEachGesture
                            }
                            if (videoMode) {
                                val need = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
                                if (need.isNotEmpty()) { camPerm(need); return@awaitEachGesture }
                                val rid = Repo.uuid()
                                Haptic.tick(view)
                                AudioPlayer.stop()
                                gscope.launch {
                                    try { vc.start(lifecycle, rid) { Haptic.start(view); SoundFx.recStart() } } catch (e: Exception) {
                                        Repo.logError("camera", e)
                                        Toast.makeText(ctx, L("Не вдалося увімкнути камеру"), Toast.LENGTH_SHORT).show()
                                    }
                                }
                                var crossed = false
                                while (true) {
                                    val p = awaitPointerEvent().changes.firstOrNull { it.id == finger }
                                    if (p == null || lost(p)) { taken = true; break }
                                    val dx = p.position.x - from.x
                                    val dy = p.position.y - from.y
                                    vc.cancelDrag = dx; vc.lockDrag = dy
                                    if (!crossed && dx < -recCancel) { crossed = true; Haptic.threshold(view) }
                                    if (crossed && dx >= -recCancel) crossed = false
                                    if (dy < -recLock && dx > -recCancel) { vc.locked = true; Haptic.threshold(view); SoundFx.lock(); return@awaitEachGesture }
                                    if (!p.pressed) break
                                }
                                if (!taken && vc.cancelDrag >= -recCancel) sendRound() else { Haptic.tick(view); SoundFx.trash(); vc.finish(false) { _, _ -> } }
                                return@awaitEachGesture
                            }
                            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                micPerm(listOf(Manifest.permission.RECORD_AUDIO))
                                return@awaitEachGesture
                            }
                            val id = Repo.uuid()
                            recId.value = id
                            AudioPlayer.stop()
                            recorder.begin(id) { e ->
                                val on = recording.value && recId.value == id
                                if (e != null) {
                                    Repo.logError("recorder", e)
                                    Toast.makeText(ctx, L("Не вдалося увімкнути мікрофон"), Toast.LENGTH_SHORT).show()
                                    if (on) { recording.value = false; locked.value = false }
                                } else if (on) { recStart = System.currentTimeMillis(); Haptic.start(view); SoundFx.recStart() }   // «говоріть» — лише коли справді пише
                            }
                            recording.value = true; recStart = System.currentTimeMillis(); dragX = 0f; dragY = 0f
                            var crossedCancel = false
                            while (true) {
                                val p = awaitPointerEvent().changes.firstOrNull { it.id == finger }
                                if (p == null || lost(p)) { taken = true; break }
                                dragX = p.position.x - from.x
                                dragY = p.position.y - from.y
                                if (!crossedCancel && dragX < -recCancel) { crossedCancel = true; Haptic.threshold(view) }
                                if (crossedCancel && dragX >= -recCancel) crossedCancel = false
                                if (dragY < -recLock && dragX > -recCancel) {
                                    locked.value = true
                                    Haptic.threshold(view)
                                    SoundFx.lock()
                                    dragX = 0f; dragY = 0f
                                    return@awaitEachGesture
                                }
                                if (!p.pressed) break
                            }
                            // сказане не губимо й не надсилаємо без людини: чекає на «послухати й надіслати»
                            if (taken && recording.value && dragX >= -recCancel) { dragX = 0f; dragY = 0f; stopToPreview() } else finishRecording(send = !taken && dragX >= -recCancel)
                        }
                    }
                    // жест — на нерухомій основі: якби рухалась вона сама, палець «відставав» би від власної кнопки
                    Box(Modifier.size(56.dp).then(if (preview != null && !hasText || hasText) Modifier else recGesture()), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(56.dp).graphicsLayer { scaleX = btnScale.value; scaleY = scaleX; translationY = back.value }
                            .drawBehind { if (recOpen.value < 0.05f) drawCircle(c.accent.copy(alpha = if (c.dark) 0.16f else 0.08f), radius = size.minDimension / 2 + 6.dp.toPx()) }
                            .softShadow(CircleShape, 10.dp, Aurora.glow(c, 0.35f))
                            .clip(CircleShape).background(c.brand)
                            .then(
                                if (preview != null && !hasText) Modifier.clickable { sendPreview() }
                                else if (hasText) Modifier.combinedClickable(
                                    onClick = {
                                        flush()   // з останньою літерою, хоч би як швидко натиснули
                                        if (editing && text.isBlank()) { Haptic.reject(view); hintSays = emptyEdit; hint = true } else { Haptic.confirm(view); onSend() }
                                    },
                                    onLongClick = { if (!editing) { Haptic.long(view); flush(); sendMenu = true } },
                                )
                                else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = when { editing && hasText -> 2; hasText || locked.value || preview != null || (videoRec && vc.locked) -> 1; videoMode -> 3; else -> 0 },
                            transitionSpec = { (scaleIn(spring(0.6f, 500f)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
                            label = "btn"
                        ) { s ->
                            when (s) {
                                2 -> Icon(Lu.Check, L("Зберегти"), tint = c.onBrand)
                                1 -> Icon(Lu.SendHorizontal, L("Надіслати"), tint = c.onBrand, modifier = Modifier.size(24.dp).offset(x = 1.dp))
                                else -> Icon(if (videoMode) Lu.Video else Lu.Mic, if (videoMode) L("Кружечок") else L("Голосове"), tint = c.onBrand, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                    }
                }
            }
        }
        PanelHost(panel) {
            MediaPanel(
                panel,
                onEmoji = { e -> field.edit { replace(selection.min, selection.max, e) } },
                onBackspace = {
                    field.edit {
                        if (!selection.collapsed) replace(selection.min, selection.max, "")
                        else if (selection.min > 0) {
                            // смайл — це кілька знаків: стираємо цілим
                            val s = asCharSequence().toString()
                            val cut = android.icu.text.BreakIterator.getCharacterInstance().run { setText(s); preceding(selection.min) }
                            replace(cut.coerceAtLeast(0), selection.min, "")
                        }
                    }
                },
                // панель лишається відкритою — можна надіслати кілька стікерів чи GIF поспіль
                onGif = { item, sticker -> onGif(item, sticker) },
                // свій набір стікерів — файлом .dvstk у цей чат (наскрізно зашифровано, як будь-який файл)
                onSharePack = { f, title -> Repo.sendFile(chatId, f, "$title.${MyStickers.EXT}", MyStickers.MIME) },
            )
        }
    }

    if (sendMenu) {
        GlassSheet(onDismissRequest = { sendMenu = false }, containerColor = c.card, scroll = true) {
            SendOption(Lu.Siren, L("Терміново"), L("Зі звуком навіть у тихому режимі та беззвучному чаті")) { sendMenu = false; onSendUrgent() }
            SendOption(Lu.BellOff, L("Надіслати без звуку"), L("Сповіщення прийде тихо")) { sendMenu = false; onSendWith(true, 0L, 0L) }
            SendOption(Lu.Flame, L("Одноразове"), L("Розмите; відкривається один раз, після чого видаляється в обох")) { sendMenu = false; oncePick = true }
            SendOption(Lu.Clock, L("Відкласти"), L("Надіслати пізніше в обраний час")) { sendMenu = false; schedule = true }
            if (LocalGroup.current == null) SendOption(Lu.Radio, L("Надіслати, коли {0} буде в мережі", peerName.ifBlank { L("співрозмовник") }), L("Повідомлення буде надіслано, коли {0} з'явиться в мережі", peerName.ifBlank { L("співрозмовник") })) { sendMenu = false; onSendWith(false, -1L, 0L) }
            SendOption(Lu.Gift, L("Капсула часу"), L("Відкриється у вибрану дату")) { sendMenu = false; capsule = true }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (oncePick) OncePicker(onDismiss = { oncePick = false }) { sec -> oncePick = false; onSendOnce(sec) }
    if (schedule) ScheduleDialog(onDismiss = { schedule = false }) { at -> schedule = false; onSendWith(false, at, 0L) }
    if (capsule) CapsuleDialog(onDismiss = { capsule = false }) { at -> capsule = false; onSendWith(false, 0L, at) }


    if (attachSheet) AttachSheet(onPlan = onPlan,
        onDismiss = { attachSheet = false },
        onContact = if (canCaption) onContact else null,
        onMedia = onPickMedia,
        onFile = { filePicker.launch(arrayOf("*/*")) },
        onLocation = onLocation,
        onLater = onLater,
    )
}

/** «Пізніше»: у свій час або коли співрозмовник буде в мережі — для будь-якого повідомлення, не лише тексту. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaterSheet(peerName: String, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val c = LocalChat.current
    var schedule by remember { mutableStateOf(false) }
    val who = peerName.ifBlank { L("співрозмовник") }
    if (!schedule) GlassSheet(onDismissRequest = onDismiss, containerColor = c.card, scroll = true) {
        SendOption(Lu.Clock, L("У свій час"), L("Сьогодні ввечері, завтра вранці або у вибраний час")) { schedule = true }
        // у групі «в мережі» — хто? Такі повідомлення чекали б вічно
        if (LocalGroup.current == null) SendOption(Lu.Radio, L("Коли {0} буде в мережі", who), L("Буде надіслано, щойно {0} з'явиться в мережі", who)) { onPick(-1L) }
        Spacer(Modifier.height(28.dp))
    }
    else ScheduleDialog(onDismiss = onDismiss) { at -> onPick(at) }
}

@Composable
private fun SendOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).glass(CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** Одноразове: скільки воно житиме після відкриття. 0 — доки співрозмовник не вийде з чату чи не змахне. */
@Composable
private fun OncePicker(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = LocalChat.current
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        icon = { Icon(Lu.Flame, null, tint = Color(0xFFFF8A4C)) },
        title = { Text(L("Одноразове")) },
        text = {
            Column {
                Text(L("Надходить розмитим, відкривається дотиком. Скріншоти й копіювання заборонено; після перегляду видаляється в обох"),
                    color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 8.dp))
                listOf(0 to L("Доки не закриють"), 5 to L("5 секунд після відкриття"), 15 to L("15 секунд"),
                    30 to L("30 секунд"), 60 to L("1 хвилина")).forEach { (sec, label) ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { onPick(sec) }.padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (sec == 0) Lu.EyeOff else Lu.Clock, null, tint = c.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(label, color = c.text, fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
    )
}

/** Вибір часу для відкладеного повідомлення: швидкі варіанти + свій час. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDialog(onDismiss: () -> Unit, title: String = L("Коли надіслати?"), confirm: String = L("Запланувати"), extra: (@Composable () -> Unit)? = null, onPick: (Long) -> Unit) {
    val c = LocalChat.current
    var custom by remember { mutableStateOf(false) }
    val now = java.util.Calendar.getInstance()
    fun at(dayOffset: Int, h: Int, m: Int): Long = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, dayOffset); set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    if (!custom) {
        GlassDialog(
            onDismissRequest = onDismiss, containerColor = c.card,
            title = { Text(title) },
            text = {
                Column {
                    val opts = buildList {
                        add(L("Через 1 годину") to System.currentTimeMillis() + 3600_000L)
                        if (now.get(java.util.Calendar.HOUR_OF_DAY) < 21) add(L("Сьогодні о 21:00") to at(0, 21, 0))
                        add(L("Завтра о 9:00") to at(1, 9, 0))
                        add(L("Завтра о 20:00") to at(1, 20, 0))
                        add(L("Через тиждень") to at(7, 9, 0))
                    }
                    extra?.invoke()
                    opts.forEach { (label, ts) ->
                        Text(label, color = c.text, fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().clip(Rd.s).clickable { onPick(ts) }.padding(vertical = 12.dp, horizontal = 4.dp))
                    }
                    Text(L("Інший день і час…"), color = c.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clip(Rd.s).clickable { custom = true }.padding(vertical = 12.dp, horizontal = 4.dp))
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
        )
    } else {
        // будь-який день, а не лише сьогодні й завтра: «на день народження», «у п'ятницю»
        var pick by remember { mutableLongStateOf(nextHour()) }
        val left = pick - System.currentTimeMillis()
        GlassDialog(
            onDismissRequest = onDismiss, containerColor = c.card,
            title = {
                Column {
                    Text(whenLabel(pick))
                    Text(if (left > 0) inLabel(left) else L("цей час уже минув"), color = if (left > 0) c.secondary else MaterialTheme.colorScheme.error, fontSize = 14.sp)
                }
            },
            text = { Column { DateTimeWheels(pick) { pick = it }; extra?.invoke() } },
            confirmButton = { TextButton({ if (pick > System.currentTimeMillis()) onPick(pick) }, enabled = left > 0) { Text(confirm) } },
            dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
        )
    }
}

/** Список усіх закріплених: прогорнути, вибрати, відкріпити (з підтвердженням — відкріплення діє в обох). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PinnedSheet(items: List<Msg>, onDismiss: () -> Unit, onOpen: (String) -> Unit, onUnpin: (String) -> Unit, onUnpinAll: () -> Unit) {
    val c = LocalChat.current
    var ask by remember { mutableStateOf<String?>(null) } // id або "*" — усі
    GlassSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lu.Pin, null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            SheetTitle(L("Закріплені · {0}", items.size), Modifier.weight(1f))
            if (items.size > 1) TextButton({ ask = "*" }) { Text(L("Відкріпити всі"), color = c.secondary, fontSize = 14.sp) }
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp),
            contentPadding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items.size, key = { items[it].id }) { k ->
                val m = items[k]
                Row(Modifier.animateItem().fillMaxWidth().clip(Rd.s).background(c.text.copy(alpha = 0.05f))
                    .clickable { onOpen(m.id) }.padding(start = 12.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(32.dp).clip(RoundedCornerShape(2.dp)).background(c.accent.copy(alpha = 0.6f)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Notifier.preview(m), color = c.text, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(dayLabel(m.ts) + " · " + timeOf(m.ts), color = c.secondary, fontSize = 12.sp)
                    }
                    IconButton({ ask = m.id }) { Icon(Lu.PinOff, L("Відкріпити"), tint = c.secondary, modifier = Modifier.size(20.dp)) }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
    ask?.let { id ->
        GlassDialog(
            onDismissRequest = { ask = null }, containerColor = c.card,
            title = { Text(if (id == "*") L("Відкріпити всі ({0})?", items.size) else L("Відкріпити повідомлення?")) },
            text = { Text(L("Його буде відкріплено і в співрозмовника."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp) },
            confirmButton = {
                TextButton({ ask = null; if (id == "*") onUnpinAll() else onUnpin(id) }) {
                    Text(L("Відкріпити"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ ask = null }) { Text(L("Скасувати")) } },
        )
    }
}


/** Плаваюча дата під час гортання — у власній області перемальовування, щоб не чіпати весь чат. */
@Composable
private fun FloatingDate(day: () -> String?, show: () -> Boolean, modifier: Modifier) {
    val c = LocalChat.current
    val d = day()
    val fa = animateFloatAsState(if (show() && d != null) 1f else 0f, tween(220), label = "fd")
    val seen by remember { androidx.compose.runtime.derivedStateOf { fa.value > 0.01f } }
    if (seen && d != null) {
        Text(
            d, color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = modifier.padding(top = 8.dp).graphicsLayer { alpha = fa.value }
                .glass(Rd.s, strong = true, depth = 8.dp)
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

/**
 * Показати рядок посередині екрана. Уже видно весь — не рухаємось; поруч — плавно; далеко — миттєво: анімація повз десятки кружечків
 * і відео тривала секунди. Висота рядків уточнюється після появи (кадри, відео), тож доводимо до середини ще двічі.
 */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.showRow(index: Int) {
    if (index < 0) return
    fun row() = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    fun off(): Float? = row()?.let { r ->
        val l = layoutInfo
        val from = l.viewportStartOffset + l.beforeContentPadding; val to = l.viewportEndOffset - l.afterContentPadding
        if (r.size >= to - from) (r.offset - from).toFloat() else r.offset + r.size / 2f - (from + to) / 2f
    }
    row()?.let { r -> val l = layoutInfo; if (r.offset >= l.viewportStartOffset + l.beforeContentPadding && r.offset + r.size <= l.viewportEndOffset - l.afterContentPadding) return }
    val near = row() != null
    if (!near) scrollToItem(index)
    off()?.let { d -> if (near) animateScrollBy(d) else scrollBy(d) }
    if (!near) repeat(2) {
        delay(120)
        if (isScrollInProgress) return   // людина вже гортає сама
        off()?.let { d -> if (kotlin.math.abs(d) > 2f) scrollBy(d) }
    }
}

/** Їхати до нових: людина стояла внизу ([at] — її рядок тепер, [added] — скільки нових під ним), і всі нові вміщаються на екрані ([fits]) — нічого непрочитаного не проскочимо. */
internal fun staysDown(at: Int, added: Int, fits: Int): Boolean { val n = added.coerceAtLeast(0); return at < 3 || at - n < 3 && n <= fits }
