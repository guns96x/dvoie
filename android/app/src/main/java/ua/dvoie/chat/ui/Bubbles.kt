package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.drawBehind
import ua.dvoie.chat.L


import androidx.compose.ui.zIndex
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.withLink
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.AudioPlayer
import ua.dvoie.chat.push.Notifier
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

internal val TAIL = 6.dp

/** Бульбашка з хвостиком, як у Telegram. Місце під хвостик резервується завжди, щоб бульбашки були рівні. */
/** [top] — перше повідомлення серії: усередині серії кути з боку відправника менші (повідомлення «зливаються»). */
// data — щоб однакові форми були рівні: інакше кожна перебудова бульбашки заново рахувала контур для тіні, обрізання й рамки
data class BubbleShape(private val out: Boolean, private val tail: Boolean, private val top: Boolean = true, internal val radius: Float = 17f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val r = radius.dp.toPx()
        val small = minOf(5.dp.toPx(), r)
        val inner = minOf(7.dp.toPx(), r)
        val t = TAIL.toPx()
        val w = size.width
        val h = size.height
        val l = if (out) 0f else t
        val rg = if (out) w - t else w
        val body = Path().apply {
            addRoundRect(
                RoundRect(
                    left = l, top = 0f, right = rg, bottom = h,
                    topLeftCornerRadius = CornerRadius(if (!out && !top) inner else r),
                    topRightCornerRadius = CornerRadius(if (out && !top) inner else r),
                    bottomRightCornerRadius = CornerRadius(if (out) (if (tail) small else inner) else r),
                    bottomLeftCornerRadius = CornerRadius(if (!out) (if (tail) small else inner) else r),
                )
            )
        }
        if (!tail) return Outline.Generic(body)
        // Хвіст плавно виростає з краю бульбашки (без «гачка»: край не йде прямо вниз і не відгинається вбік в останню мить),
        // кінчик ледь заокруглений
        val th = minOf(16.dp.toPx(), h * 0.6f)
        val tl = Path().apply {
            if (out) {
                moveTo(rg - 10.dp.toPx(), h - th)
                lineTo(rg, h - th)
                cubicTo(rg, h - th * 0.35f, rg + t * 0.45f, h - 1.dp.toPx(), w - 0.6.dp.toPx(), h - 0.4.dp.toPx())
                quadraticTo(w + 0.4.dp.toPx(), h, w - 2.dp.toPx(), h)
                lineTo(rg - 10.dp.toPx(), h)
                close()
            } else {
                moveTo(l + 10.dp.toPx(), h - th)
                lineTo(l, h - th)
                cubicTo(l, h - th * 0.35f, l - t * 0.45f, h - 1.dp.toPx(), 0.6.dp.toPx(), h - 0.4.dp.toPx())
                quadraticTo(-0.4.dp.toPx(), h, 2.dp.toPx(), h)
                lineTo(l + 10.dp.toPx(), h)
                close()
            }
        }
        Outline.Generic(Path.combine(PathOperation.Union, body, tl))
    }
}

fun isEmojiOnly(t: String?): Boolean {
    if (t.isNullOrBlank()) return false
    val s = t.trim()
    if (s.any { it.isLetterOrDigit() || it.isWhitespace() || it in ".,!?:;-()\"'/" }) return false
    return s.codePointCount(0, s.length) <= 10
}

/** Текст + час: час стає в кінець останнього рядка, якщо влазить (як у Telegram). */
@Composable
fun TextWithMeta(text: AnnotatedString, color: Color, spoilers: List<IntRange> = emptyList(), meta: @Composable () -> Unit) {
    val holder = remember { arrayOfNulls<TextLayoutResult>(1) }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    var revealed by remember(text) { mutableStateOf(false) }
    val reveal = if (spoilers.isEmpty()) 1f else androidx.compose.animation.core.animateFloatAsState(if (revealed) 1f else 0f, androidx.compose.animation.core.tween(500), label = "sp").value
    val shown = remember(text, reveal) {
        if (spoilers.isEmpty() || reveal >= 1f) text else androidx.compose.ui.text.AnnotatedString.Builder(text).apply {
            spoilers.forEach { r -> addStyle(androidx.compose.ui.text.SpanStyle(color = color.copy(alpha = reveal)), r.first, r.last + 1) }
        }.toAnnotatedString()
    }
    // «Пил» спойлера анімується лише там, де спойлер є: нескінченна анімація в кожній бульбашці тримала б кадри 60/с і батарею.
    val tickState: androidx.compose.runtime.State<Float> = if (spoilers.isEmpty() || !Awake.on.value || Awake.save.value) remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        else androidx.compose.animation.core.rememberInfiniteTransition(label = "dust")
            .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600)), label = "t")
    Layout(content = {
        Text(shown, color = color, fontSize = 16.sp, lineHeight = 21.sp, onTextLayout = { holder[0] = it },
            modifier = if (spoilers.isEmpty()) Modifier else Modifier
                // лише сам прихований шматок: дотик по решті тексту йде бульбашці (меню, подвійний дотик)
                .pointerInput(spoilers) { awaitEachGesture {
                    val d = awaitFirstDown()
                    val off = holder[0]?.getOffsetForPosition(d.position) ?: return@awaitEachGesture
                    if (spoilers.none { off in it }) return@awaitEachGesture
                    d.consume(); waitForUpOrCancellation()?.let { it.consume(); revealed = !revealed }
                } }
                .drawWithContent {
                    drawContent()
                    val l = holder[0] ?: return@drawWithContent
                    if (reveal >= 1f) return@drawWithContent
                    val rnd = java.util.Random(7)
                    spoilers.forEach { r ->
                        val path = l.getPathForRange(r.first, r.last + 1)
                        val b = path.getBounds()
                        clipPath(path) {
                            val n = ((b.width * b.height) / 28f).toInt().coerceIn(20, 1600)
                            repeat(n) {
                                val bx = rnd.nextFloat(); val by = rnd.nextFloat(); val ph = rnd.nextFloat(); val sp = 0.4f + rnd.nextFloat()
                                val tt = (tickState.value * sp + ph) % 1f
                                val x = b.left + ((bx + 0.08f * kotlin.math.sin((tt * 6.283f).toDouble()).toFloat()) % 1f) * b.width
                                val y = b.top + ((by + 0.12f * kotlin.math.cos((tt * 6.283f).toDouble()).toFloat() + 1f) % 1f) * b.height
                                val a = (0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((tt * 3.14f).toDouble())).toFloat()) * (1f - reveal)
                                drawCircle(color.copy(alpha = a), radius = 1.1.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, y))
                            }
                        }
                    }
                })
        meta()
    }) { ms, cs ->
        val tp = ms[0].measure(cs.copy(minWidth = 0))
        val mp = ms[1].measure(Constraints())
        val tl = holder[0]
        val maxW = cs.maxWidth
        val lastW = tl?.let { (it.getLineRight(it.lineCount - 1) - it.getLineLeft(it.lineCount - 1)).roundToInt() } ?: tp.width
        val (w, h) = when {
            lastW + gap + mp.width <= tp.width -> tp.width to tp.height
            lastW + gap + mp.width <= maxW -> max(tp.width, lastW + gap + mp.width) to tp.height
            else -> max(tp.width, mp.width) to tp.height + mp.height
        }
        layout(w, h) {
            tp.place(0, 0)
            mp.place(w - mp.width, h - mp.height + 4)
        }
    }
}

@Composable
fun MetaRow(m: Msg, color: Color) {
    val netOn by ua.dvoie.chat.data.Net.online.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (m.fromMe && m.status == 0 && m.sendAt != 0L) {
            Icon(Lu.Clock, null, tint = color, modifier = Modifier.padding(end = 3.dp).size(11.dp))
            Text(if (m.sendAt == -1L) L("коли в мережі") else timeOf(m.sendAt), color = color, fontSize = 12.sp)
            return@Row
        }
        // Іде мережею Dvoie (телефони поруч понесуть до того, хто має зв'язок) — docs/MESH.md
        if (m.fromMe && m.status == 0 && ua.dvoie.chat.data.mesh.Mesh.waiting.intValue >= 0 && ua.dvoie.chat.data.mesh.Mesh.isOffered(m.id)) {
            Icon(Lu.RadioTower, null, tint = color, modifier = Modifier.padding(end = 3.dp).size(11.dp))
            // стан чесно: ще ніхто не взяв чи вже несуть
            val n = ua.dvoie.chat.data.mesh.Mesh.tick.intValue.let { ua.dvoie.chat.data.mesh.Mesh.took(m.id) }
            Text(if (n == 0) L("шукає телефони поруч") else L("у дорозі · взяли: {0}", n), color = color, fontSize = 12.sp)
            return@Row
        }
        // Немає інтернету — чесно пишемо, що повідомлення чекає мережі (надішлеться само)
        if (m.fromMe && m.status == 0 && !netOn) {
            Icon(Lu.WifiOff, null, tint = color, modifier = Modifier.padding(end = 3.dp).size(11.dp))
            Text(L("чекає мережі"), color = color, fontSize = 12.sp)
            return@Row
        }
        if (m.urgent) Icon(Lu.Siren, L("Терміново"), tint = Color(0xFFFF5A5F), modifier = Modifier.padding(end = 3.dp).size(11.dp))
        if (m.silent && m.fromMe) Icon(Lu.BellOff, L("Без звуку"), tint = color, modifier = Modifier.padding(end = 3.dp).size(11.dp))
        if (m.edited) Text(L("ред. "), color = color, fontSize = 12.sp)
        if (m.lite) Text(L("стиснуто · "), color = color, fontSize = 12.sp)   // чітке прийде саме, коли зв'язок покращиться
        Text(timeOf(m.ts), color = color, fontSize = 12.sp)
        if (m.fromMe) {
            Spacer(Modifier.width(3.dp))
            // ✓ — надіслано, ✓✓ — доставлено на телефон, ✓✓ яскраві — прочитано. Бірюзові на фіолетовій бульбашці
            // ледь читались (аудит 07.12): прочитане — повний колір підпису, решта — приглушено.
            // На самій бульбашці колір — за її фоном (Ink); поверх фото й кружечків підкладка темна, там вистачає прозорості.
            val c = LocalChat.current
            Ticks(m.status, if (color == c.metaOut) (if (m.status == 3) c.marks.read else c.marks.sent) else if (m.status == 3) color.copy(alpha = 1f) else color.copy(alpha = color.alpha * 0.7f), 17)
        }
    }
}

/**
 * Довге натискання будь-де на повідомленні. Ловимо першими (Initial), до внутрішніх кнопок: інакше кружечок, карта, ▶ голосового,
 * посилання чи прихований текст забирали дотик собі — замість виділення відкривалась карта або сайт. Спрацювало — решту дотику
 * гасимо, тож після відпускання нічого не відкриється.
 */
@Composable
private fun Modifier.onHold(label: String, skip: (androidx.compose.ui.geometry.Offset) -> Boolean = { false }, action: () -> Unit): Modifier {
    val act by rememberUpdatedState(action); val not by rememberUpdatedState(skip)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            if (not(down.position)) return@awaitEachGesture   // там своє «притримати» (реакції)
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val p = e.changes.singleOrNull()
                } while (p != null && p.pressed && !p.isConsumed && (p.position - down.position).getDistance() <= viewConfiguration.touchSlop)
            }
            if (ended != null) return@awaitEachGesture
            act()
            do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
        }
    }.semantics { onLongClick(label) { act(); true } }
}

/** На що це відповідь: чиє й що там було; дотик веде до самого повідомлення. Одна для бульбашок, кружечків і стікерів. */
@Composable
private fun Quote(r: Msg, who: String, accent: Color, ink: Color, back: Color, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min).clip(RoundedCornerShape(6.dp)).background(back).clickable(onClickLabel = L("Показати в чаті"), onClick = onClick)) {
    Box(Modifier.width(3.dp).fillMaxHeight().background(accent))   // риска — на всю цитату: з великим шрифтом вона була коротша за текст
    Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(who, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(Notifier.preview(r), color = ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Прозора накривка в режимі виділення: дотик — вибрати/зняти (довге натискання — проміжок — ловить уся смуга, [onHold]). */
@Composable
private fun SelectOverlay(modifier: Modifier, onToggle: () -> Unit) {
    val view = LocalView.current
    Box(modifier.clickable(
        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
        onClick = { Haptic.tick(view); onToggle() }))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
    m: Msg, reply: Msg?, peerName: String, tail: Boolean, groupTop: Boolean = true,
    /** Короткий дотик збоку від бульбашки — меню повідомлення; [onLong] — довге натискання: виділити. */
    onMenu: () -> Unit, onLong: () -> Unit, onOpen: (Msg) -> Unit, onRetry: (Msg) -> Unit, onSwipeReply: (Msg) -> Unit,
    onReplyClick: (String) -> Unit = {}, highlight: Boolean = false,
    selecting: Boolean = false, selected: Boolean = false, onToggleSelect: () -> Unit = {},
    /** Довге натискання в режимі виділення: вибрати все від попереднього вибраного до цього. */
    onSelectRange: () -> Unit = onToggleSelect,
    /** Своє текстове: потягнути вправо — правити. null — правити не можна, вправо бульбашка не йде. */
    onSwipeEdit: ((Msg) -> Unit)? = null,
) {
    val c = LocalChat.current
    val out = m.fromMe
    val fix by rememberUpdatedState(onSwipeEdit); val fresher by rememberUpdatedState(m)   // жест живе довше за одну перебудову
    val haptic = LocalHapticFeedback.current
    val swipeView = LocalView.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val density = LocalDensity.current
    val limit = with(density) { 72.dp.toPx() }
    // одноразове змахом закривається (і стирається), а не цитується: межа далі, і значок — хрестик, а не стрілка (Astra, 30.12)
    val trigger = with(density) { (if (m.once) 72.dp else 56.dp).toPx() }
    val meta = if (out) c.metaOut else c.metaIn
    val isMedia = !m.once && (m.type == "image" || m.type == "video" || m.type == "gif")
    val bigEmoji = !m.once && m.type == "text" && reply == null && isEmojiOnly(m.text)
    val group = LocalGroup.current
    fun asked(r: Msg) = if (r.fromMe) L("Ви") else if (group != null) memberName(group.firstOrNull { it.uid == r.sender }) else peerName
    // у групі реакції інших — мапа uid → емодзі (rx); у особистому — одна від співрозмовника
    // відповіді на питання вже в самій картці — ще й унизу їх не повторюємо
    val reactions = remember(m.reactionPeer, m.reactionMine, m.rx, group != null, m.preview) { val a = Ask.of(m)?.emoji.orEmpty(); (listOfNotNull(m.reactionPeer, m.reactionMine) + (if (group != null) ua.dvoie.chat.data.Groups.reactions(m.rx).values else emptyList())).filter { it !in a } }
    val accent = if (out) c.accentOut else c.accent
    val hl = androidx.compose.animation.core.animateFloatAsState(if (highlight) 1f else 0f, androidx.compose.animation.core.tween(350), label = "hl")
    // Щойно надіслане вилітає з поля вводу: знизу, трохи менше, з пружинкою.
    val fresh = remember(m.id) { out && System.currentTimeMillis() - m.ts < 1200 }
    val fly = remember(m.id) { Animatable(if (fresh) 1f else 0f) }
    // Подвійний тап: вибрана в налаштуваннях реакція (спершу ❤️) вистрибує над повідомленням (як у Telegram/Instagram)
    val pop = remember(m.id) { Animatable(0f) }
    var popKey by remember(m.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(popKey) { if (popKey > 0) { pop.snapTo(0f); pop.animateTo(1f, androidx.compose.animation.core.tween(750)); pop.snapTo(0f) } }
    val loved = Prefs.doubleTap.value
    val popped = remember(m.id) { booleanArrayOf(false) }
    fun like() { if (Ask.of(m) != null) return   // відповідь на питання — теж реакція: подвійний дотик стер би її
        if (m.reactionMine != loved) { popped[0] = true; Repo.react(m, loved) }; popKey++ }
    // Перейшли до цього повідомлення (цитата, закріплене, пошук) — воно саме підстрибує назустріч
    val jump = remember(m.id) { Animatable(0f) }
    LaunchedEffect(highlight) { if (highlight) { kotlinx.coroutines.delay(90); jump.hop(); jump.hop(0.45f) } }
    // Свайп-відповідь: до порога йде за пальцем, далі тягнеться, як гумка; значок «вистрілює», коли вже можна відпускати
    val pull = remember { floatArrayOf(0f) }
    val rootAt = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(2) }   // бульбашка й рядок її реакцій
    val who = remember(m.id) { WhoHold() }
    val ready = remember { Animatable(0f) }
    LaunchedEffect(m.id) { if (fresh) fly.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 420f)) }

    Box(
        Modifier.fillMaxWidth().testTag("msg:${m.id}")
            .drawBehind { val a = 0.16f * hl.value + if (selected) 0.14f else 0f; if (a > 0f) drawRect(c.accent.copy(alpha = a)) }
            .graphicsLayer {
                val j = jump.value
                translationY = fly.value * 90.dp.toPx() - j.coerceAtLeast(0f) * 13.dp.toPx()
                val s = 1f - 0.12f * fly.value
                scaleX = s; scaleY = s * (1f + 0.12f * j.coerceAtMost(0f))
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
            }
            // Як у Telegram: уся смуга повідомлення чутлива — дотик збоку від бульбашки = меню з реакціями,
            // подвійний = реакція, довге натискання = виділити. Тапи по самій бульбашці обробляє вона (відкрити фото тощо).
            .onPlaced { rootAt[0] = it }
            .onHold(L("Виділити кілька"), { o -> if (group == null || selecting) false else runCatching { rootAt[0]!!.localBoundingBoxOf(rootAt[1]!!).contains(o) }.getOrDefault(false) }) { Haptic.long(swipeView); if (selecting) onSelectRange() else onLong() }
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = { Haptic.tick(swipeView); if (selecting) onToggleSelect() else onMenu() },
                onDoubleClick = if (selecting) null else ({ Haptic.tick(swipeView); like() }),
            )
            .pointerInput(m.id, selecting) {
                if (selecting) return@pointerInput
                var fired = false; var stiff = false   // закрите одноразове змах не бере: стирати ще нічого
                detectHorizontalDragGestures(
                    onDragStart = { fired = false; pull[0] = drag.value; stiff = m.once && !Once.isOpen(m.id) },
                    onDragEnd = {
                        if (fired) { if (drag.value < 0f) onSwipeReply(m) else fix?.invoke(fresher) }
                        scope.launch { ready.animateTo(0f) }
                        scope.launch { drag.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f)) }
                    },
                    onDragCancel = { scope.launch { ready.animateTo(0f) }; scope.launch { drag.animateTo(0f) } },
                    onHorizontalDrag = { ch, dx ->
                        ch.consume()
                        if (stiff) return@detectHorizontalDragGestures
                        pull[0] = (pull[0] + dx).let { if (fix == null) it.coerceAtMost(0f) else it }
                        val far = kotlin.math.abs(pull[0]); val over = (far - trigger).coerceAtLeast(0f)
                        val v = kotlin.math.sign(pull[0]) * if (over == 0f) far else trigger + (limit * 1.5f - trigger) * (1f - 1f / (1f + over / (limit * 1.6f)))
                        if (!fired && kotlin.math.abs(v) >= trigger) { fired = true; Haptic.threshold(swipeView); scope.launch { ready.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.35f, stiffness = 600f)) } }
                        else if (fired && kotlin.math.abs(v) < trigger * 0.82f) { fired = false; scope.launch { ready.animateTo(0f) } }
                        scope.launch { drag.snapTo(v) }
                    }
                )
            }
    ) {
        if (selecting) {
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(24.dp).clip(CircleShape)
                    .background(if (selected) c.accent else Color.Transparent)
                    .border(2.dp, if (selected) c.accent else c.secondary, CircleShape)
                    .clickable { onToggleSelect() },
                contentAlignment = Alignment.Center
            ) { if (selected) Icon(Lu.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        // «вистрибує» щокадру — в окремій межі, щоб не перебудовувати всю бульбашку
        OwnIn {
        if (pop.value > 0f) {
            val v = pop.value
            val sc = if (v < 0.35f) 0.3f + 0.95f * (v / 0.35f) else 1.25f - 0.25f * ((v - 0.35f) / 0.65f)
            val al = if (v < 0.7f) 1f else 1f - (v - 0.7f) / 0.3f
            Text(loved, fontSize = 54.sp, modifier = Modifier.align(if (out) Alignment.CenterEnd else Alignment.CenterStart)
                .zIndex(2f).padding(horizontal = 70.dp).graphicsLayer { scaleX = sc; scaleY = sc; alpha = al })
        }
        // Іконка "відповісти" під час свайпу (доки не тягнуть, значків немає зовсім: у кожній бульбашці це десяток зайвих вузлів)
        val pulling by remember { androidx.compose.runtime.derivedStateOf { drag.value != 0f } }
        if (pulling) Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(32.dp)
                .graphicsLayer {
                    val k = (-drag.value / trigger).coerceIn(0f, 1f); alpha = k
                    val s = 0.5f + 0.4f * k + 0.25f * ready.value; scaleX = s; scaleY = s; rotationZ = (1f - k) * 60f
                }.clip(CircleShape).background(androidx.compose.ui.graphics.lerp(c.chip.copy(alpha = 1f), c.accent, ready.value.coerceIn(0f, 1f))),
            contentAlignment = Alignment.Center
        ) { Icon(if (m.once) Lu.X else Lu.Reply, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
        if (pulling && onSwipeEdit != null) Box(
            Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(32.dp)
                .graphicsLayer {
                    val k = (drag.value / trigger).coerceIn(0f, 1f); alpha = k
                    val s = 0.5f + 0.4f * k + 0.25f * ready.value; scaleX = s; scaleY = s; rotationZ = (1f - k) * -60f
                }.clip(CircleShape).background(androidx.compose.ui.graphics.lerp(c.chip.copy(alpha = 1f), c.accent, ready.value.coerceIn(0f, 1f))),
            contentAlignment = Alignment.Center
        ) { Icon(Lu.Pencil, null, tint = Color.White, modifier = Modifier.size(17.dp)) }
        }

        Column(
            Modifier.fillMaxWidth().padding(start = if (selecting && !out) 40.dp else 0.dp).offset { IntOffset(drag.value.roundToInt(), 0) }
                .dust(Dust.dying.containsKey(m.id))
                .padding(top = if (groupTop) 5.dp else 1.dp, bottom = if (tail) 3.dp else 1.dp),
            horizontalAlignment = if (out) Alignment.End else Alignment.Start
        ) {
            if (group != null && !out && groupTop) SenderName(m.sender)
            val shape = if (c.horizon) {
                val start = if (groupTop) 21.dp else 7.dp
                val end = if (tail) 17.dp else 7.dp
                if (out) RoundedCornerShape(21.dp, start, end, 21.dp)
                else RoundedCornerShape(start, 21.dp, 21.dp, end)
            } else BubbleShape(out, tail, groupTop, c.look?.corner ?: 17f)
            var bubbleW by remember(m.id) { androidx.compose.runtime.mutableIntStateOf(0) }   // для місця печатки
            val view = LocalView.current
            // для тих, хто слухає екран: чиє це й що це. Фото, кружечок чи файл раніше озвучувались лише годиною
            val whose = if (out) L("Ви") else peerName
            // лише стан, а не опис: опис заступив би все, що в бульбашці, — годину, «прочитано» й відкритий одноразовий текст
            val said = remember(m.type, m.text, m.once, m.fileName, whose) { if (m.type == "text" && !m.once && m.openAt == 0L) whose else whose + ": " + ua.dvoie.chat.push.Notifier.preview(m) }
            val voiced = Modifier.semantics { stateDescription = said }
            val click = if (selecting) voiced.clickable { Haptic.tick(view); onToggleSelect() }
            else voiced.combinedClickable(
                onClick = { if (m.status == -1) onRetry(m) else onOpen(m) },
                // Подвійний тап лише на тексті: інакше фото/відео/голосові відкривались би із затримкою
                onDoubleClick = if (m.type == "text" && !m.once) ({ Haptic.tick(view); like() }) else null,
            )
            if (!m.once && (bigEmoji || m.type == "sticker" || m.type == "round")) OwnIn { Box {
                Column(click.padding(horizontal = 8.dp), horizontalAlignment = Alignment.End) {
                    ForwardedLabel(m, androidx.compose.ui.graphics.Color.White, onScrim = true)
                    // кружечок і стікер у відповідь мовчали, на що вони: цитата була лише в бульбашках (25.12.2026, власник: «якби не видно, що я на нього відповідаю»)
                    if (reply != null) Quote(reply, asked(reply), Color.White, Color.White.copy(alpha = .88f), c.scrim, Modifier.widthIn(max = 230.dp).padding(bottom = 5.dp)) { if (selecting) onToggleSelect() else onReplyClick(reply.id) }
                    // Файл кружечка зник із телефона (почистили пам'ять, збій запису) — замість порожнього чи чорного кола
                    val roundGone = remember(m.localPath, m.dl) {
                        m.type == "round" && m.dl == 0 && m.localPath != null && !java.io.File(m.localPath).exists()
                    }
                    when (m.type) {
                        "sticker" -> StickerImage(m.stickerSrc(), Modifier.size(160.dp))
                        "round" -> if (roundGone) RoundGone(m.fromMe) else {
                            val th = remember(m.id, m.thumb) { MediaPrefetch.thumb(m) }
                            Box(contentAlignment = Alignment.Center) {
                                RoundVideo(m.id, m.chatId, if (m.fromMe) L("Ви") else peerName.ifBlank { L("Кружечок") },
                                    if (m.dl == 0) m.localPath else null, 230.dp, c.accent, th,
                                    pending = { if (m.dl == ua.dvoie.chat.data.Space.GONE) GoneMark() else if (m.dl == 3) DownloadRetry(m.id) else WaitRing(m.id) }, onWant = { onOpen(m) }) { if (!m.fromMe) Repo.markPlayed(m.id) }
                                // відкладене ще не вивантажується — кільце лише в момент надсилання
                                if (m.fromMe && m.status == 0 && m.sendAt == 0L) RoundUploadRing(m.id, 230.dp, c.accent)
                            }
                        }
                        else -> BigEmoji(m.id, m.text!!, remember(m.id) { System.currentTimeMillis() - m.ts < 8_000 }, !selecting, { like() }) {
                            if (m.status == -1) onRetry(m) else if (Effects.kindFor(m.text) != null) onOpen(m)
                        }
                    }
                    if (m.type == "round" && m.transcript != null) Box(Modifier.padding(top = 4.dp).widthIn(max = 260.dp).clip(Rd.s)
                        .background(if (out) c.outBrush else androidx.compose.ui.graphics.SolidColor(c.bubbleIn)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        TranscriptText(m, if (out) c.textOut else c.text)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clip(Rd.s).background(c.scrim).padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        // Кружечок ще не переглянуто: у вхідного — мною, у вихідного — співрозмовником.
                        if (m.type == "round" && !m.played) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (m.fromMe) Color.White else androidx.compose.ui.graphics.lerp(c.accent, Color.White, 0.5f)))
                            Spacer(Modifier.width(5.dp))
                        }
                        MetaRow(m, Color.White)
                    }
                    }
                }
                // Кружечок сам ловить дотик (відтворення, перемотування) — у режимі виділення накриваємо його, інакше не вибрати
                if (selecting) SelectOverlay(Modifier.matchParentSize(), onToggleSelect)
            } } else OwnIn { Box(
                Modifier.onSizeChanged { bubbleW = it.width }.widthIn(max = 318.dp).then(
                    // Бульбашки «висять» над фоном: вихідні — з кольоровою тінню, вхідні — з м'якою
                    if (out) Modifier.softShadow(shape, if (c.dark) 8.dp else 5.dp, Aurora.glow(c, 0.32f))
                    else if (c.dark) Modifier.softShadow(shape, 6.dp, Aurora.shadow(c))
                    else Modifier.softShadow(shape, 4.dp, Aurora.shadow(c))).clip(shape)
                    .then(if (out) Modifier.background(c.outBrush) else Modifier.background(c.bubbleIn))
                    // світло згори: легкий відблиск і тонкий блик по верхньому краю — бульбашка об'ємна, а не пласка
                    .then(if (c.horizon) Modifier else Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = if (out) 0.13f else if (c.dark) 0.05f else 0f), 0.6f to Color.Transparent)))
                    .then(if (!c.horizon && (out || c.dark)) Modifier.rim(shape, 0.8.dp, remember(out) { Brush.verticalGradient(0f to Color.White.copy(alpha = if (out) 0.28f else 0.16f), 0.45f to Color.Transparent) }) else Modifier)
                    .then(click)
                    .then(if (c.horizon) Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        else Modifier.padding(start = if (out) 0.dp else TAIL, end = if (out) TAIL else 0.dp))
            ) {
                Column(Modifier.padding(if (isMedia && m.text == null && reply == null) 2.dp else 0.dp)) {
                    // одноразове — лише обкладинка; вміст відкривається у вікні без скріншотів (OnceViewer)
                    if (m.once) OnceContent(m, out, accent, if (out) c.textOut else c.text, meta) else Column {
                    if (reply != null) Quote(reply, asked(reply), accent, if (out) c.textOut else c.text, if (out) c.quoteOut else accent.copy(alpha = 0.10f), Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp)) { onReplyClick(reply.id) }
                    CapsuleOpenedLabel(m, accent)
                    ForwardedLabel(m, accent)
                    when (m.type) {
                        "image", "video", "gif" -> {
                            MediaContent(m)
                            if (m.type == "video") TranscriptText(m, if (out) c.textOut else c.text, Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp))
                        }
                        "voice" -> VoiceContent(m, out, if (m.fromMe) L("Ви") else peerName)
                        "file" -> FileContent(m, out)
                        "call" -> CallLogContent(m, out)
                        "location", "live" -> ua.dvoie.chat.geo.LocationBubble(m, out) { onOpen(m) }
                    }
                    when {
                        m.openAt > System.currentTimeMillis() -> CapsuleContent(m, out, meta) { MetaRow(m, meta) }
                        m.text != null && m.type !in setOf("call", "location", "live") -> Box(Modifier.padding(start = 10.dp, end = 9.dp, top = 6.dp, bottom = 6.dp)) {
                            Column {
                                val ask = remember(m.preview, m.type) { Ask.of(m) }; val words = if (ask == null) m.text else Ask.question(m, ask, group != null)
                                val rich = remember(words, out, accent) { RichText.render(words, accent, (if (out) c.textOut else c.accent).copy(alpha = 0.14f)) }
                                TextWithMeta(rich.text, if (out) c.textOut else c.text, rich.spoilers) { MetaRow(m, meta) }
                                val plan = if (ask != null) null else remember(m.preview) { Plan.parse(m.preview) }
                                val link = remember(m.preview) { if (plan == null) ua.dvoie.chat.data.LinkPreview.parse(m.preview) else null }   // у картці — ціла картинка: не розбирати на кожну перебудову
                                if (ask == null && Simple.of(m)) SimpleCard(out)
                                if (ask != null) AskCard(m, ask, out, group)
                                else if (plan != null) PlanCard(m, plan, out, all = group?.size ?: 2)
                                else link?.let { LinkCard(it, out) }
                            }
                        }
                        // голосове без підпису: час і галочки вже в рядку з тривалістю
                        m.type == "voice" -> Spacer(Modifier.height(5.dp))
                        !isMedia -> Box(Modifier.align(Alignment.End).padding(end = 9.dp, bottom = 5.dp)) { MetaRow(m, meta) }
                    }
                    }
                }
                if (isMedia && m.text == null) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(Rd.s)
                            .background(LocalChat.current.scrim).padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { MetaRow(m, Color.White) }
                }
                // У режимі виділення дотик по будь-якому місцю бульбашки лише виділяє (кнопки всередині не спрацьовують)
                if (selecting) SelectOverlay(Modifier.matchParentSize(), onToggleSelect)
            } }
            // Не надіслалось. Текст — як у Telegram: лише червоний «!» біля часу, тап по бульбашці = повтор (і плашка над чатом).
            // Медіа — тихий підпис під бульбашкою (тап по кружечку/відео/голосовому керує плеєром, тож «тап = повтор» там не працює)
            if (out && m.status == -1 && !selecting) {
                // файлу вже немає — повтор марний, тож і кнопки не показуємо
                val fileGone = remember(m.localPath, m.remotePath) {
                    m.remotePath == null && m.localPath != null && m.type in setOf("image", "video", "voice", "file", "round") &&
                        !java.io.File(m.localPath).exists()
                }
                if (m.type != "text" || fileGone) FailedRow(fileGone) { Haptic.tick(view); onRetry(m) }
            }
            OwnIn {
            // Печатки — відбиток на зовнішньому нижньому куточку бульбашки (не на тексті й не на часі);
            // щойно поставлена «притискається»
            val seals = listOfNotNull(m.sealPeer, m.sealMine).distinct()
            val shownSeals = remember(m.id) { seals.toSet() }
            if (seals.isNotEmpty()) Box(Modifier.height(0.dp).zIndex(3f)) {
                seals.forEachIndexed { i, h ->
                    Box(Modifier.offset {
                        val inside = 10.dp.roundToPx(); val step = 26.dp.roundToPx() * i
                        // вхідна — праворуч від бульбашки; вихідна (притиснута вправо) — ліворуч
                        val x = if (out) inside - bubbleW - step else bubbleW - inside + step
                        IntOffset(x, (-34).dp.roundToPx())
                    }) {
                        SealStamp(h, fresh = h !in shownSeals, tilt = if (i == 0) -12f else 9f)
                    }
                }
            }
            // Нова реакція — «вибух» над рядком реакцій.
            val prevMine = remember(m.id) { mutableStateOf(m.reactionMine) }
            val prevPeer = remember(m.id) { mutableStateOf(m.reactionPeer) }
            var burst by remember(m.id) { mutableStateOf<Pair<String, Long>?>(null) }
            LaunchedEffect(m.reactionMine, m.reactionPeer) {
                val nm = m.reactionMine; val np = m.reactionPeer
                if (nm != null && nm != prevMine.value) { if (popped[0]) popped[0] = false else burst = nm to System.nanoTime() }
                else if (np != null && np != prevPeer.value) burst = np to System.nanoTime()
                prevMine.value = nm; prevPeer.value = np
            }
            burst?.let { (e, k) -> Box(Modifier.height(0.dp)) { ReactionBurst(e, k, Modifier.offset(y = (-60).dp)) } }
            val born = remember(m.id) { reactions.toSet() }
            if (reactions.isEmpty()) rootAt[1] = null
            if (reactions.isNotEmpty()) {
                Row(Modifier.padding(top = 2.dp, start = 8.dp, end = 8.dp).onPlaced { rootAt[1] = it }.whoHold(who, group != null && !selecting, swipeView)) {
                    who.emoji?.let { e -> if (group != null && e in reactions) WhoReacted(m, e, group) }
                    reactions.distinct().forEach { e -> androidx.compose.runtime.key(e) {
                        val count = reactions.count { it == e }
                        val mine = m.reactionMine == e
                        val grow = remember { Animatable(if (e in born) 1f else 0.2f) }
                        LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 420f)) }
                        Text(
                            if (count > 1) "$e $count" else e, fontSize = 15.sp,
                            color = c.text,
                            modifier = Modifier.padding(end = 4.dp).onPlaced { who.at[e] = it.boundsInParent() }
                                .then(if (group == null) Modifier else Modifier.semantics { contentDescription = whoReacted(m, e).let { (k, _) -> (listOf("$e $count") + k.map { u -> if (u == Repo.uid) L("Ви") else memberName(group.firstOrNull { it.uid == u }) }).joinToString(", ") } })
                                .graphicsLayer { scaleX = grow.value; scaleY = grow.value }.hopOnMore(count, 6.dp).clip(Rd.s)
                                .background(if (mine) androidx.compose.ui.graphics.lerp(c.card.copy(alpha = 1f), c.accent, if (c.dark) .28f else .14f) else c.card)
                                .then(if (mine) Modifier.border(1.dp, c.accent.copy(alpha = .8f), Rd.s) else Modifier)   // моя — обідком: суцільний акцент ховав червоне серце
                                .clickable { Haptic.tick(swipeView); Repo.react(m, e) }
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    } }
                }
            }
            }
        }
    }
}

@Composable
private fun MediaContent(m: Msg) {
    val ratio = if (m.width > 0 && m.height > 0) (m.width.toFloat() / m.height).coerceIn(0.6f, 1.8f) else 1f
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val thumb = remember(m.id, m.thumb) { MediaPrefetch.thumb(m) }
    val req = remember(m.id, m.localPath, m.dl) { MediaPrefetch.request(ctx, m) }
    Box(
        Modifier.width(270.dp).aspectRatio(ratio).clip(Rd.s).background(Color(0x22000000)),
        contentAlignment = Alignment.Center
    ) {
        // Мініатюра — завжди одразу (з кешу), а повне фото/кадр відео проявляється поверх неї
        if (thumb != null && m.type != "gif") Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (m.type == "gif") {
            AsyncImage(m.remotePath, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (req != null) {
            AsyncImage(req, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        when {
            m.dl == ua.dvoie.chat.data.Space.GONE -> GoneMark()
            m.dl == 1 || m.dl == 2 -> LoadOrAsk(m, Color.White, 44.dp)
            m.dl == 3 -> DownloadRetry(m.id)
            m.fromMe && m.status == 0 && m.sendAt == 0L -> LoadRing(m.id, Color.White, 44.dp)
            m.type == "video" -> Box(Modifier.size(54.dp).clip(CircleShape).background(LocalChat.current.scrim), contentAlignment = Alignment.Center) {
                Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
        if (m.type == "video" && m.durationMs > 0) {
            Text(
                durText(m.durationMs), color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(8.dp))
                    .background(LocalChat.current.scrim).padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun VoiceContent(m: Msg, out: Boolean, title: String = "") {
    val c = LocalChat.current
    // Лише «чи граю я»: позицію читає тільки те голосове, що грає. Раніше 12 разів на секунду перебудовувались усі голосові на екрані
    val now by AudioPlayer.now.collectAsState()
    val mine = now.id == m.id
    val st = if (mine) AudioPlayer.state.collectAsState() else null
    val accent = if (out) c.textOut else c.accent
    val ready = m.localPath != null && m.dl == 0
    val onAcc = if (out) c.outGradient.last() else c.onAccent   // значок на кружку: читається в кожному стилі
    Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(accent).semantics { contentDescription = if (mine && now.playing) L("Пауза") else L("Слухати") }
                .clickable(enabled = ready || m.dl == 3 || ua.dvoie.chat.media.PlaySoon.can(m)) {
                    if (ready) AudioPlayer.toggle(m.id, m.localPath!!, title, m.chatId)
                    else if (ua.dvoie.chat.media.PlaySoon.can(m)) ua.dvoie.chat.media.PlaySoon.tap(m) else Repo.retryDownloads(m.id)
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                m.dl == ua.dvoie.chat.data.Space.GONE -> Icon(Lu.Archive, L("Прибрано з телефона"), tint = onAcc, modifier = Modifier.size(19.dp))
                m.dl == 3 -> Icon(Lu.RefreshCw, null, tint = onAcc)
                !ready || (m.fromMe && m.status == 0 && m.sendAt == 0L) ->
                    LoadRing(m.id, onAcc, 24.dp)
                else -> Icon(if (mine && now.playing) Lu.PauseFill else Lu.PlayFill, null,
                    tint = onAcc, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
            val view = LocalView.current
            Waveform(
                m.waveform, m.id, { st?.value?.takeIf { it.id == m.id }?.progress ?: 0f }, accent, accent.copy(alpha = 0.5f), m.durationMs,
                onSeek = { f -> if (ready) AudioPlayer.seek(m.id, m.localPath!!, f, title, m.chatId) },
            )
            Spacer(Modifier.height(1.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                VoiceTime(m, st, if (out) c.subOut else c.metaIn)
                // Не прослухано: вхідне — мною, вихідне — співрозмовником.
                if (!m.played) {
                    Spacer(Modifier.width(5.dp))
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (out) c.textOut else c.accent))
                }
                if (mine) {
                    val speed by AudioPlayer.speed.collectAsState()
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (speed == 1f) "1×" else if (speed == 1.5f) "1,5×" else "2×",
                        color = onAcc, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(accent)
                            .clickable(onClickLabel = L("Швидкість")) { Haptic.tick(view); AudioPlayer.cycleSpeed() }
                            .padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
                if (m.text == null) MetaRow(m, if (out) c.metaOut else c.metaIn)
            }
            TranscriptText(m, if (out) c.textOut else c.text, Modifier.padding(top = 4.dp))
        }
    }
}

/** Тривалість, а поки грає — де зараз. Окремо, щоб раз на секунду мінявся лише цей напис. */
@Composable
private fun VoiceTime(m: Msg, st: androidx.compose.runtime.State<AudioPlayer.State>?, color: Color) {
    val t by remember(st, m.id, m.durationMs) { androidx.compose.runtime.derivedStateOf { durText(st?.value?.takeIf { it.id == m.id && it.posMs > 0 }?.posMs ?: m.durationMs) } }
    Text(t, color = color, fontSize = 11.5.sp, lineHeight = 13.sp)
}

private const val WF = "0123456789abcdefghijklmnopqrstuvwxyz"

/** Кодування хвилі голосу: 48 значень 0..35 у рядок. */
fun encodeWaveform(samples: List<Float>): String? {
    if (samples.isEmpty()) return null
    val n = 48
    val peak = samples.maxOrNull()?.coerceAtLeast(0.05f) ?: return null
    return (0 until n).joinToString("") { i ->
        val from = i * samples.size / n
        val to = max(from + 1, (i + 1) * samples.size / n).coerceAtMost(samples.size)
        val v = samples.subList(from.coerceAtMost(samples.size - 1), to).maxOrNull() ?: 0f
        WF[((v / peak) * 35).roundToInt().coerceIn(0, 35)].toString()
    }
}

/** Підпис над пальцем, що веде по хвилі: не виходить за край екрана. */
private class OverFinger : androidx.compose.ui.window.PopupPositionProvider {
    var x by mutableIntStateOf(0)
    override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize) =
        androidx.compose.ui.unit.IntOffset((anchorBounds.left + x - popupContentSize.width / 2).coerceIn(0, max(0, windowSize.width - popupContentSize.width)), max(0, anchorBounds.top - popupContentSize.height * 3 / 2))
}

/** [progress] — лямбдою: поки голосове грає, хвиля лише перемальовується, без перебудови й розкладки. */
@Composable
internal fun Waveform(code: String?, seed: String, progress: () -> Float, active: Color, inactive: Color, durationMs: Long, onSeek: (Float) -> Unit) {
    val bars = remember(code, seed, durationMs) {
        val full = if (code != null && code.length >= 8) code.map { (WF.indexOf(it).coerceAtLeast(0) / 35f).coerceIn(0.12f, 1f) }
        else {
            val r = java.util.Random(seed.hashCode().toLong())
            var prev = 0.5f
            List(40) { prev = (prev + (r.nextFloat() - 0.5f) * 0.7f).coerceIn(0.15f, 1f); prev }
        }
        full
    }
    var widthPx by remember { mutableIntStateOf(1) }
    // Ведення пальцем по хвилі: прогрес іде за пальцем, на кожному стовпчику — мікровібрація («шестерня»).
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    val view = LocalView.current
    // Палець ведуть і трохи нижче хвилі — там теж перемотування, а не «відповісти». Видима висота та сама: 20 dp, зона — 42.
    var felt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val send by rememberUpdatedState(onSeek)   // жест живе довше за одну перебудову: із застарілою дією перемотував би, як до завантаження файла
    Box(
        Modifier.layout { me, cs -> val up = 4.dp.roundToPx(); val full = 42.dp.roundToPx(); val p = me.measure(cs.copy(minHeight = full, maxHeight = full)); layout(p.width, 20.dp.roundToPx()) { p.place(0, -up) } }
            .pointerInput(bars.size) {
                var lastBar = -1; var ten = -1L
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragFrac = (o.x / widthPx).coerceIn(0f, 1f); lastBar = -1; ten = (dragFrac!! * durationMs / 10_000).toLong() },
                    onDragEnd = { dragFrac?.let(send); dragFrac = null },
                    onDragCancel = { dragFrac = null },
                    onHorizontalDrag = { ch, dx ->
                        ch.consume()
                        val f = ((dragFrac ?: 0f) + dx / widthPx).coerceIn(0f, 1f)
                        dragFrac = f
                        val bar = (f * bars.size).toInt()
                        val now = android.os.SystemClock.uptimeMillis()
                        val t = (f * durationMs / 10_000).toLong()
                        if (t != ten) { ten = t; lastBar = bar; felt = now; Haptic.threshold(view) }   // кожні 10 секунд — чіткіший відгук
                        else if (bar != lastBar && now - felt > 48) { lastBar = bar; felt = now; Haptic.tick(view) }   // швидкий рух — «шестерня», а не дзижчання
                    }
                )
            }) {
    // де саме відпустимо: час унизу бульбашки палець закриває, тож показуємо над ним
    dragFrac?.let { f -> if (durationMs > 0) androidx.compose.ui.window.Popup(popupPositionProvider = remember { OverFinger() }.also { it.x = (f * widthPx).toInt() }, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        val c = LocalChat.current
        Text(durText((f * durationMs).toLong()) + " / " + durText(durationMs), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.clip(Rd.s).background(c.card).border(1.dp, c.divider, Rd.s).padding(horizontal = 10.dp, vertical = 5.dp))
    } }
    // одне полотно, а не 48 окремих елементів на кожне голосове: чат із голосовими гортався важко
    androidx.compose.foundation.Canvas(
        Modifier.padding(top = 4.dp).width(4.dp * bars.size).height(20.dp).onSizeChanged { widthPx = max(1, it.width) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { o -> Haptic.tick(view); send((o.x / widthPx).coerceIn(0f, 1f)) },
                )
            }
    ) {
        val step = size.width / bars.size; val w = 2.5.dp.toPx().coerceAtMost(step); val round = CornerRadius(w / 2f)
        val shown = dragFrac ?: progress()
        bars.forEachIndexed { i, h ->
            val bh = h * size.height
            drawRoundRect(if (i / bars.size.toFloat() < shown) active else inactive, androidx.compose.ui.geometry.Offset(i * step + (step - w) / 2f, (size.height - bh) / 2f), Size(w, bh), round)
        }
    }
    }
}

@Composable
private fun FileContent(m: Msg, out: Boolean) {
    val c = LocalChat.current
    val accent = if (out) c.textOut else c.accent
    val onAcc = if (out) c.outGradient.last() else c.onAccent   // значок на кружку: читається в кожному стилі
    Row(Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            if (m.dl == ua.dvoie.chat.data.Space.GONE) Icon(Lu.Archive, L("Прибрано з телефона"), tint = onAcc) else if (m.dl != 0 && m.dl != 3) LoadOrAsk(m, onAcc, 30.dp)
            else if (m.dl == 3) Icon(Lu.RefreshCw, L("Повторити"), tint = onAcc) else Icon(Lu.File, null, tint = onAcc)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 200.dp)) {
            Text(m.fileName ?: L("Файл"), color = if (out) c.textOut else c.text, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sizeText(m.fileSize), color = if (out) c.subOut else c.metaIn, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CallLogContent(m: Msg, out: Boolean) {
    val c = LocalChat.current
    val p = (m.text ?: "").split("|")
    val video = p.getOrNull(0) == "v"
    val secs = p.getOrNull(1)?.toLongOrNull() ?: 0L
    val answered = p.getOrNull(2) == "1"
    val missed = !answered && !m.fromMe
    val title = when {
        answered -> (if (m.fromMe) L("Вихідний ") else L("Вхідний ")) + (if (video) L("відеодзвінок") else L("дзвінок"))
        m.fromMe -> L("Скасований ") + (if (video) L("відеодзвінок") else L("дзвінок"))
        else -> L("Пропущений ") + (if (video) L("відеодзвінок") else L("дзвінок"))
    }
    Row(Modifier.padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (out) c.textOut.copy(alpha = 0.2f) else c.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (video) Lu.Video else Lu.Phone, null,
                tint = if (missed) Color(0xFFFF4D67) else if (out) c.textOut else c.accent, modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = if (missed) Color(0xFFFF4D67) else if (out) c.textOut else c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (answered) Text(durText(secs * 1000), color = if (out) c.subOut else c.metaIn, fontSize = 13.sp)
        }
    }
}
/** Картка посилання під текстом (як у Telegram): смужка, сайт, заголовок, опис, картинка. */
@Composable
fun LinkCard(card: ua.dvoie.chat.data.LinkPreview.Card, out: Boolean) {
    val c = LocalChat.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val accent = if (out) c.textOut else c.accent
    // розміри — одразу (стрічка не стрибає), сама картинка — у фоні й лише раз
    val shape = remember(card.image) { card.image?.let { CardPics.ratio(it) } }
    val img by androidx.compose.runtime.produceState(card.image?.let { CardPics.get(it) }, card.image) {
        val s = card.image; value = if (s == null) null else CardPics.get(s) ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { CardPics.load(s) }
    }
    Row(
        Modifier.padding(top = 6.dp).widthIn(max = 290.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = if (out) 0.16f else 0.08f)).clickable { runCatching { uri.openUri(card.url) } }
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(8.dp)) {
            Text(card.site, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.title, color = if (out) c.textOut else c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.desc.isNotBlank()) Text(card.desc, color = (if (out) c.textOut else c.text).copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (shape != null) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().aspectRatio(shape.coerceIn(1.2f, 2.2f)).clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.08f))) {
                    img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

/** Картинки карток посилань: вони лежать у самому повідомленні (base64), і розпаковувати їх на кожен показ — кілька мілісекунд посеред гортання. */
internal object CardPics {
    private val cache = android.util.LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(24)
    fun clear() = cache.evictAll()
    fun get(s: String) = cache.get(s)
    fun ratio(s: String): Float? {
        val b = runCatching { Crypto.b64d(s) }.getOrNull() ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
    }
    fun load(s: String) = runCatching { Crypto.b64d(s) }.getOrNull()?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }?.also { cache.put(s, it) }
}
/** Кільце прогресу з відсотками (стиснення / відправка / завантаження), або «крутилка», поки відсотків немає. */
/**
 * Кільце відправки навколо кружечка — як кільце перегляду, але живе: кольорова хвиля переливається по колу,
 * довжина дуги = прогрес (поки чекаємо мережу — хвиля просто біжить по колу).
 */
@Composable
private fun RoundUploadRing(id: String, size: androidx.compose.ui.unit.Dp, accent: Color) {
    val c = LocalChat.current
    val p = Repo.progress.at(id)
    val anim by androidx.compose.animation.core.animateFloatAsState(p ?: 0f, label = "rr")
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing)), label = "ph")
    val spin by t.animateFloat(0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)), label = "sp")
    androidx.compose.foundation.Canvas(Modifier.size(size + 14.dp)) {
        val r = (size.toPx() + 7.dp.toPx()) / 2f
        val cx = this.size.width / 2f; val cy = this.size.height / 2f
        val base = 3.5.dp.toPx(); val amp = 2.dp.toPx()
        val known = p != null
        val sweep = if (known) 360f * anim.coerceIn(0.02f, 1f) else 110f
        val start = if (known) -90f else spin - 90f
        val n = 72
        for (i in 0 until n) {
            val f0 = i / n.toFloat(); val f1 = (i + 1) / n.toFloat()
            if (f0 * 360f > sweep) break
            val segSweep = (minOf(f1 * 360f, sweep) - f0 * 360f)
            val w = base + amp * (0.5f + 0.5f * kotlin.math.sin(phase + f0 * 12f))
            val col = androidx.compose.ui.graphics.lerp(c.accent, c.accent2, 0.5f + 0.5f * kotlin.math.sin(phase * 0.5f + f0 * 6f))
            drawArc(col, start + f0 * 360f, segSweep + 0.6f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(cx - r, cy - r),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = w, cap = androidx.compose.ui.graphics.StrokeCap.Butt))
        }
    }
}

/** Кружечок, файлу якого вже немає на телефоні: видно, що він був, і чому не грає. */
@Composable
private fun RoundGone(mine: Boolean) {
    val c = LocalChat.current
    Column(
        Modifier.size(230.dp).clip(CircleShape).background(c.scrim).padding(36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
    ) {
        Icon(Lu.VideoOff, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(10.dp))
        Text(if (mine) L("Відео вже немає на телефоні") else L("Відео видалено з телефона"), color = Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp, lineHeight = 18.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Тихий підпис «Не надіслано · Повторити» під вихідним медіа зі статусом -1 (без плашки — не важчий за саму бульбашку). */
@Composable
private fun FailedRow(fileGone: Boolean, onRetry: () -> Unit) {
    val c = LocalChat.current
    Row(
        Modifier.padding(top = 1.dp, end = 6.dp).heightIn(min = 28.dp).clip(Rd.s).then(if (LocalOnPhoto.current) Modifier.background(c.bg.copy(alpha = .72f)) else Modifier)
            .clickable(enabled = !fileGone, onClick = onRetry).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (fileGone) L("Не надіслано — файлу вже немає") else L("Не надіслано"), color = c.secondary, fontSize = 12.sp)
        if (fileGone) return@Row
        Text(" · ", color = c.secondary, fontSize = 12.sp)
        Text(L("Повторити"), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Завантаження не вдалося: кнопка, що повторює його одразу, а не за розкладом фонової черги. */
@Composable
internal fun DownloadRetry(id: String) {
    val lost by Repo.lostMedia.collectAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(50.dp).clip(CircleShape).background(LocalChat.current.scrim).clickable { if (id in lost) Repo.askFile(id); Repo.retryDownloads(id) },
            contentAlignment = Alignment.Center
        ) { Icon(Lu.RefreshCw, L("Повторити"), tint = Color.White) }
        if (id in lost) Text(
            if (ua.dvoie.chat.data.Passing.asking(id)) L("Питаємо в учасників групи.\nЗ'явиться, щойно хтось віддасть") else L("Файл недоступний.\nПопросіть надіслати ще раз"), color = Color.White, fontSize = 12.sp, lineHeight = 16.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp).clip(Rd.s).background(LocalChat.current.scrim)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * Відсотки стоять на місці: інтернету немає чи зв'язок слабкий — кажемо про це під кільцем, щоб завмерле кільце не здавалось поломкою (порада Astra, 30.12.2026).
 * [smooth] — [Repo.wire]: null — файл ще стискається, мережа ні до чого; false — відсотки йдуть великими шматками, тож зупинка нічого не означає.
 * Напис лежить поверх і місця не займає: кільце не стрибає.
 */
@Composable
internal fun WaitWhy(p: Float?, smooth: Boolean?, ring: androidx.compose.ui.unit.Dp) {
    val online by ua.dvoie.chat.data.Net.online.collectAsState()
    var say by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }; var last by remember { androidx.compose.runtime.mutableStateOf("") }; val moved = remember { LongArray(1) }
    androidx.compose.runtime.LaunchedEffect(p, smooth, online) {
        val text = when { p == null || smooth == null || p >= 1f -> null; !online -> L("Чекаємо на інтернет"); smooth -> L("Слабкий зв'язок"); else -> null }
        val now = android.os.SystemClock.elapsedRealtime(); val flows = now - moved[0] < 1_500; moved[0] = now
        if (text == null || flows || say != text) say = null   // відсотки знову йдуть; одинокий крок на поганому зв'язку напису не гасить — інакше блимав би
        if (text != null) { kotlinx.coroutines.delay(if (online) 5_000 else 1_800); last = text; say = text }
    }
    androidx.compose.animation.AnimatedVisibility(say != null, Modifier.wrapContentSize(unbounded = true).offset(y = ring / 2 + 18.dp),
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))) {
        Text(last, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            modifier = Modifier.clip(Rd.s).background(LocalChat.current.scrim).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

/** Кільце завантаження; коли людина вже торкнулась — ще й видно, що чекати недовго й натискати знову не треба. */
@Composable
internal fun WaitRing(id: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    LoadRing(id, Color.White, 44.dp, why = ua.dvoie.chat.media.PlaySoon.wanted != id)
    if (ua.dvoie.chat.media.PlaySoon.wanted == id) Text(L("Зараз увімкнеться"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp).clip(Rd.s).background(LocalChat.current.scrim).padding(horizontal = 9.dp, vertical = 3.dp))
}

/** Чекає на дотик чи Wi‑Fi: великий файл на мобільному інтернеті ([Repo.autoLimit]). */
@Composable
internal fun onHold(m: Msg): Boolean {
    if (m.dl != 1 || m.fromMe || m.fileSize < 1_048_576L) return false
    val metered by ua.dvoie.chat.data.Net.metered.collectAsState()
    return m.fileSize > Repo.autoLimit(metered) && Repo.progress.at(m.id) == null
}

/** Кільце завантаження, а для великого файла на мобільному інтернеті — «завантажити?» з розміром: інакше кільце крутилось би без пояснення. */
@Composable
internal fun LoadOrAsk(m: Msg, color: Color, size: androidx.compose.ui.unit.Dp) {
    if (!onHold(m)) { LoadRing(m.id, color, size); return }
    val view = LocalView.current; var asked by remember(m.id) { androidx.compose.runtime.mutableStateOf(false) }
    if (asked) { LoadRing(m.id, color, size); return }
    fun get() { Haptic.tick(view); asked = true; ua.dvoie.chat.data.Metrics.tally("big_asked"); Repo.downloadNow(m.id) }
    val say = L("Завантажити, {0}", sizeText(m.fileSize))
    if (m.type == "file") Icon(Lu.Download, say, tint = color, modifier = Modifier.size(size * 0.8f).clickable { get() })
    else Column(Modifier.clip(Rd.m).background(LocalChat.current.scrim).clickable { get() }.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Lu.Download, say, tint = Color.White, modifier = Modifier.size(size * 0.6f))
        Text(sizeText(m.fileSize), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun LoadRing(id: String, color: Color, size: androidx.compose.ui.unit.Dp, /** Під кільцем пояснювати, чого чекаємо. */ why: Boolean = true) {
    val p = Repo.progress.at(id)
    Box(contentAlignment = Alignment.Center) {
        if (why && size >= 34.dp) WaitWhy(p, Repo.wire.at(id), size)
        if (p != null) {
            val anim by androidx.compose.animation.core.animateFloatAsState(p, label = "lr")
            CircularProgressIndicator(progress = { anim }, color = color, strokeWidth = 2.5.dp, trackColor = color.copy(alpha = 0.25f), modifier = Modifier.size(size))
            if (size >= 40.dp) Text("${(p * 100).toInt()}%", color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        } else CircularProgressIndicator(color = color, strokeWidth = 2.5.dp, modifier = Modifier.size(size))
    }
}