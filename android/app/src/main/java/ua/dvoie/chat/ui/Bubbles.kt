package ua.dvoie.chat.ui

import ua.dvoie.chat.L


import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.layout
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.withLink
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.AudioPlayer
import ua.dvoie.chat.push.Notifier
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private val TAIL = 6.dp

/** Бульбашка з хвостиком, як у Telegram. Місце під хвостик резервується завжди, щоб бульбашки були рівні. */
/** [top] — перше повідомлення серії: усередині серії кути з боку відправника менші (повідомлення «зливаються»). */
class BubbleShape(private val out: Boolean, private val tail: Boolean, private val top: Boolean = true, private val radius: Float = 17f) : Shape {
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
        val tl = Path().apply {
            if (out) {
                moveTo(rg - 10.dp.toPx(), h)
                lineTo(w, h)
                quadraticTo(rg + 1.dp.toPx(), h - 2.dp.toPx(), rg, h - 13.dp.toPx())
                lineTo(rg - 10.dp.toPx(), h - 13.dp.toPx())
                close()
            } else {
                moveTo(l + 10.dp.toPx(), h)
                lineTo(0f, h)
                quadraticTo(l - 1.dp.toPx(), h - 2.dp.toPx(), l, h - 13.dp.toPx())
                lineTo(l + 10.dp.toPx(), h - 13.dp.toPx())
                close()
            }
        }
        Outline.Generic(Path.combine(PathOperation.Union, body, tl))
    }
}

private val urlRegex = Regex("""(https?://\S+|www\.\S+)""")

fun linkify(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (m in urlRegex.findAll(text)) {
        append(text.substring(last, m.range.first))
        val url = m.value.trimEnd('.', ',', ')', '!', '?')
        val href = if (url.startsWith("http")) url else "https://$url"
        withLink(LinkAnnotation.Url(href, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) {
            append(url)
        }
        last = m.range.first + url.length
    }
    append(text.substring(last))
}

fun isEmojiOnly(t: String?): Boolean {
    if (t.isNullOrBlank()) return false
    val s = t.trim()
    if (s.any { it.isLetterOrDigit() || it.isWhitespace() || it in ".,!?:;-()\"'/" }) return false
    return s.codePointCount(0, s.length) <= 10
}

/** Текст + час: час стає в кінець останнього рядка, якщо влазить (як у Telegram). */
@Composable
fun TextWithMeta(text: AnnotatedString, color: Color, spoilers: List<IntRange> = emptyList(), style: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp), meta: @Composable () -> Unit) {
    val holder = remember { arrayOfNulls<TextLayoutResult>(1) }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    var revealed by remember(text) { mutableStateOf(false) }
    val reveal by androidx.compose.animation.core.animateFloatAsState(if (revealed) 1f else 0f, androidx.compose.animation.core.tween(500), label = "sp")
    val shown = remember(text, reveal) {
        if (spoilers.isEmpty() || reveal >= 1f) text else androidx.compose.ui.text.AnnotatedString.Builder(text).apply {
            spoilers.forEach { r -> addStyle(androidx.compose.ui.text.SpanStyle(color = color.copy(alpha = reveal)), r.first, r.last + 1) }
        }.toAnnotatedString()
    }
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "dust")
    val tick by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600)), label = "t")
    Layout(content = {
        Text(shown, color = color, style = androidx.compose.material3.LocalTextStyle.current.merge(style), onTextLayout = { holder[0] = it },
            modifier = if (spoilers.isEmpty()) Modifier else Modifier
                .pointerInput(spoilers) { detectTapGestures { o -> val l = holder[0] ?: return@detectTapGestures; val off = l.getOffsetForPosition(o); if (spoilers.any { off in it }) revealed = !revealed } }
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
                                val tt = (tick * sp + ph) % 1f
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
fun MetaRow(m: Msg, color: Color, readColor: Color? = null) {
    val netOn by ua.dvoie.chat.data.Net.online.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (m.fromMe && m.status == 0 && m.sendAt != 0L) {
            Icon(Lu.Clock, null, tint = color, modifier = Modifier.padding(end = 3.dp).size(11.dp))
            Text(if (m.sendAt == -1L) L("коли в мережі") else timeOf(m.sendAt), color = color, fontSize = 12.sp)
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
        Text(timeOf(m.ts), color = color, fontSize = 12.sp)
        if (m.fromMe) {
            Spacer(Modifier.width(3.dp))
            // ✓ — надіслано, ✓✓ — доставлено на телефон, ✓✓ бірюзові — прочитано.
            Ticks(m.status, if (m.status == 3) (readColor ?: if (LocalChat.current.look != null) color.copy(alpha = 1f) else Color(0xFF5FF3EC)) else color.copy(alpha = color.alpha * 0.85f), 17)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
    m: Msg, reply: Msg?, peerName: String, tail: Boolean, groupTop: Boolean = true,
    /** «Сяйво»: час під бульбашкою лише на кінці «розмови» (далі пауза чи кінець), решта — по тапу. */
    stamp: Boolean = true,
    onLong: () -> Unit, onOpen: (Msg) -> Unit, onRetry: (Msg) -> Unit, onSwipeReply: (Msg) -> Unit,
    onReplyClick: (String) -> Unit = {}, highlight: Boolean = false,
    selecting: Boolean = false, selected: Boolean = false, onToggleSelect: () -> Unit = {},
) {
    val c = LocalChat.current
    val out = m.fromMe
    val haptic = LocalHapticFeedback.current
    val swipeView = LocalView.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val density = LocalDensity.current
    val limit = with(density) { 72.dp.toPx() }
    val trigger = with(density) { 56.dp.toPx() }
    val meta = if (out) c.metaOut else c.metaIn
    val isMedia = !m.once && (m.type == "image" || m.type == "video" || m.type == "gif")
    val bigEmoji = !m.once && m.type == "text" && reply == null && isEmojiOnly(m.text)
    val group = LocalGroup.current
    // у групі реакції інших — мапа uid → емодзі (rx); у особистому — одна від співрозмовника
    val reactions = listOfNotNull(m.reactionPeer, m.reactionMine) + (if (group != null) ua.dvoie.chat.data.Groups.reactions(m.rx).values else emptyList())
    val accent = if (out) c.accentOut else c.accent
    val hl by androidx.compose.animation.core.animateFloatAsState(if (highlight) 1f else 0f, androidx.compose.animation.core.tween(350), label = "hl")
    // Щойно надіслане вилітає з поля вводу: знизу, трохи менше, з пружинкою.
    val fresh = remember(m.id) { out && System.currentTimeMillis() - m.ts < 1200 }
    val fly = remember(m.id) { Animatable(if (fresh) 1f else 0f) }
    // Подвійний тап: велике ❤️ вистрибує над повідомленням (як у Telegram/Instagram)
    val pop = remember(m.id) { Animatable(0f) }
    var popKey by remember(m.id) { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(popKey) { if (popKey > 0) { pop.snapTo(0f); pop.animateTo(1f, androidx.compose.animation.core.tween(750)); pop.snapTo(0f) } }
    fun like() { if (m.reactionMine != "❤️") Repo.react(m, "❤️"); popKey++ }
    LaunchedEffect(m.id) { if (fresh) fly.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 420f)) }

    Box(
        Modifier.fillMaxWidth()
            .background(c.accent.copy(alpha = 0.16f * hl + if (selected) 0.14f else 0f))
            .graphicsLayer {
                translationY = fly.value * 90.dp.toPx()
                val s = 1f - 0.12f * fly.value
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
            }
            // Як у Telegram: уся смуга повідомлення чутлива — зажати збоку від бульбашки = меню з реакціями,
            // подвійний тап = ❤️. Тапи по самій бульбашці обробляє вона (відкрити фото тощо).
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = { if (selecting) { Haptic.tick(swipeView); onToggleSelect() } },
                onDoubleClick = if (selecting) null else ({ Haptic.tick(swipeView); like() }),
                onLongClick = { if (selecting) { Haptic.tick(swipeView); onToggleSelect() } else { Haptic.long(swipeView); onLong() } },
            )
            .pointerInput(m.id, selecting) {
                if (selecting) return@pointerInput
                var fired = false
                detectHorizontalDragGestures(
                    onDragStart = { fired = false },
                    onDragEnd = {
                        if (drag.value <= -trigger) onSwipeReply(m)
                        scope.launch { drag.animateTo(0f) }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                    onHorizontalDrag = { ch, dx ->
                        ch.consume()
                        val v = (drag.value + dx).coerceIn(-limit, 0f)
                        if (!fired && v <= -trigger) { fired = true; Haptic.threshold(swipeView) }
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
        if (pop.value > 0f) {
            val v = pop.value
            val sc = if (v < 0.35f) 0.3f + 0.95f * (v / 0.35f) else 1.25f - 0.25f * ((v - 0.35f) / 0.65f)
            val al = if (v < 0.7f) 1f else 1f - (v - 0.7f) / 0.3f
            Text("❤️", fontSize = 54.sp, modifier = Modifier.align(if (out) Alignment.CenterEnd else Alignment.CenterStart)
                .zIndex(2f).padding(horizontal = 70.dp).graphicsLayer { scaleX = sc; scaleY = sc; alpha = al })
        }
        // Іконка "відповісти" під час свайпу
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(32.dp)
                .alpha((-drag.value / trigger).coerceIn(0f, 1f)).clip(CircleShape).background(c.chip),
            contentAlignment = Alignment.Center
        ) { Icon(Lu.Reply, null, tint = Color.White, modifier = Modifier.size(18.dp)) }

        Column(
            Modifier.fillMaxWidth().padding(start = if (selecting && !out) 40.dp else 0.dp).offset { IntOffset(drag.value.roundToInt(), 0) }
                .dust(Dust.dying.containsKey(m.id))
                .padding(top = if (groupTop) 5.dp else 1.dp, bottom = if (tail) 3.dp else 1.dp),
            horizontalAlignment = if (out) Alignment.End else Alignment.Start
        ) {
            if (group != null && !out && groupTop) SenderName(m.sender)
            val aura = c.look?.aura == true
            // нові розкладки («Люди», «Під пальцем», «Моменти») — пласкі пігулки без тіней і бліків
            val lay = c.layout
            val flat = lay != Layout.CLASSIC
            // у стилях «Сяйва» й нових розкладках — без хвостика, круглі пігулки, як у концепті B
            val shape = BubbleShape(out, tail && !aura && !flat, groupTop, c.bubbleCorner)
            // «Сяйво»: у текстових час і галочки не в кожній бульбашці, а під останньою в групі (і там, де є що сказати)
            val timeBelow = (aura || flat) && (m.type == "text" || (m.type == "voice" && m.text == null)) && !m.once && !bigEmoji && m.openAt <= System.currentTimeMillis()
            // «Люди» й «Моменти»: вхідний текст — без бульбашки, просто слова людини (у «Людях» — крупно, шрифтом стилю)
            val plainIn = !out && (lay == Layout.PEOPLE || lay == Layout.MOMENTS) && m.type == "text" && !m.once && m.openAt <= System.currentTimeMillis()
            val neon = c.neonOut && !flat
            val glassIn = !out && (neon || aura) && !flat   // вхідні — рідке скло з тонким обідком
            if (plainIn && lay == Layout.PEOPLE && groupTop && group == null)
                Text(peerName.substringBefore(' ') + " · " + timeOf(m.ts), color = c.secondary, fontSize = 11.5.sp, modifier = Modifier.padding(start = 16.dp, bottom = 3.dp))
            var peek by remember(m.id) { mutableStateOf(false) }
            var bubbleW by remember(m.id) { androidx.compose.runtime.mutableIntStateOf(0) }   // для місця печатки
            val view = LocalView.current
            val click = if (selecting) Modifier.combinedClickable(onClick = { Haptic.tick(view); onToggleSelect() }, onLongClick = { Haptic.tick(view); onToggleSelect() })
            else Modifier.combinedClickable(
                onClick = { if (m.status == -1) onRetry(m) else { if (timeBelow && !(tail && stamp)) peek = !peek; onOpen(m) } },
                // Подвійний тап лише на тексті: інакше фото/відео/голосові відкривались би із затримкою
                onDoubleClick = if (m.type == "text") ({ Haptic.tick(view); like() }) else null,
                onLongClick = { Haptic.long(view); onLong() },
            )
            // Хвиля голосового й розшифровка самі ловлять дотик — їм передаємо те саме довге натискання, щоб меню відкривалось звідусіль
            val longPress: () -> Unit = if (selecting) ({ Haptic.tick(view); onToggleSelect() }) else ({ Haptic.long(view); onLong() })
            if (reply != null && !m.once) ReplyGhost(reply, out, if (reply.fromMe) L("Ви") else if (group != null) memberName(group.firstOrNull { it.uid == reply.sender }) else peerName) { onReplyClick(reply.id) }
            if (!m.once && (bigEmoji || m.type == "sticker" || m.type == "round")) {
                Column(click.padding(horizontal = 8.dp), horizontalAlignment = Alignment.End) {
                    ForwardedLabel(m, androidx.compose.ui.graphics.Color.White, onScrim = true)
                    // Файл кружечка зник із телефона (почистили пам'ять, збій запису) — замість порожнього чи чорного кола
                    val roundGone = remember(m.localPath, m.dl) {
                        m.type == "round" && m.dl == 0 && m.localPath != null && !java.io.File(m.localPath).exists()
                    }
                    when (m.type) {
                        "sticker" -> StickerImage(m.remotePath, Modifier.size(160.dp))
                        "round" -> if (roundGone) RoundGone(m.fromMe) else {
                            val th = remember(m.thumb) {
                                m.thumb?.let { runCatching { Crypto.b64d(it) }.getOrNull() }
                                    ?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                            }
                            Box(contentAlignment = Alignment.Center) {
                                RoundVideo(m.id, m.chatId, if (m.fromMe) L("Ви") else peerName.ifBlank { L("Кружечок") },
                                    if (m.dl == 0) m.localPath else null, 230.dp, c.accent, th,
                                    pending = { if (m.dl == 3) DownloadRetry(m.id) else LoadRing(m.id, Color.White, 44.dp) }) { if (!m.fromMe) Repo.markPlayed(m.id) }
                                // відкладене ще не вивантажується — кільце лише в момент надсилання
                                if (m.fromMe && m.status == 0 && m.sendAt == 0L) RoundUploadRing(m.id, 230.dp, c.accent)
                            }
                        }
                        else -> Text(m.text!!, fontSize = 44.sp, lineHeight = 52.sp)
                    }
                    if (m.type == "round" && m.transcript != null) Box(Modifier.padding(top = 4.dp).widthIn(max = 260.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (out) c.outBrush else androidx.compose.ui.graphics.SolidColor(c.bubbleIn)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        TranscriptText(m, if (out) c.textOut else c.text, onLong = longPress)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                    if (m.type == "round" && !roundGone && canTranscribe(m)) { TranscribeButton(m, Color.White, c.scrim, 32.dp); Spacer(Modifier.width(6.dp)) }
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(c.scrim).padding(horizontal = 6.dp, vertical = 1.dp),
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
            } else Box(
                Modifier.onSizeChanged { bubbleW = it.width }.widthIn(max = 318.dp).then(
                    // Бульбашки «висять» над фоном: вихідні — з кольоровою тінню, вхідні — з м'якою
                    if (plainIn || flat) Modifier
                    else if (out && neon) Modifier.softShadow(shape, 12.dp, c.outGradient.first().copy(alpha = 0.5f))
                    // залиті вихідні в стилях «Сяйва» (Бурбон, Тактичний) — світяться сильніше, як у концепті B
                    else if (out && aura) Modifier.softShadow(shape, 18.dp, c.outGradient.first().copy(alpha = 0.38f)).softShadow(shape, 22.dp, c.outGradient.last().copy(alpha = 0.24f))
                    else if (out) Modifier.softShadow(shape, 8.dp, c.accent.copy(alpha = 0.32f))
                    else if (c.dark) Modifier.softShadow(shape, 6.dp, Aurora.shadow(c))
                    else Modifier.softShadow(shape, 4.dp, Aurora.shadow(c))).clip(shape)
                    .then(if (plainIn) Modifier
                    else if (out && neon) Modifier.neonSurface(shape, c.outGradient, 0.dp, 1.6.dp)
                    // вхідні в «Сяйві» — рідке скло: світліший блик згори й тонкий обідок по всьому краю
                    else if (glassIn) Modifier.background(c.bubbleIn).background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.55f to Color.Transparent))
                        .border(1.dp, Brush.verticalGradient(0f to Color.White.copy(alpha = 0.26f), 1f to Color.White.copy(alpha = 0.06f)), shape)
                    else if (out) Modifier.background(c.outBrush) else Modifier.background(c.bubbleIn))
                    // світло згори: легкий відблиск і тонкий блик по верхньому краю — бульбашка об'ємна, а не пласка
                    .then(if (neon || glassIn || flat) Modifier else Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = if (out) 0.13f else if (c.dark) 0.05f else 0f), 0.6f to Color.Transparent)))
                    .then(if (!neon && !glassIn && !flat && (out || c.dark)) Modifier.border(0.8.dp, Brush.verticalGradient(0f to Color.White.copy(alpha = if (out) 0.28f else 0.16f), 0.45f to Color.Transparent), shape) else Modifier)
                    .then(click)
                    .padding(start = if (out) 0.dp else TAIL, end = if (out) TAIL else 0.dp)
            ) {
                Column(Modifier.padding(if (isMedia && m.text == null) 2.dp else 0.dp)) {
                    // одноразове — лише обкладинка; вміст відкривається у вікні без скріншотів (OnceViewer)
                    if (m.once) OnceContent(m, out, accent, if (out) c.textOut else c.text, meta) else Column {
                    CapsuleOpenedLabel(m, accent)
                    ForwardedLabel(m, accent)
                    when (m.type) {
                        "image", "video", "gif" -> {
                            MediaContent(m)
                            if (m.type == "video") TranscriptText(m, if (out) c.textOut else c.text, Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp), longPress)
                        }
                        "voice" -> VoiceContent(m, out, if (m.fromMe) L("Ви") else peerName, longPress)
                        "file" -> FileContent(m, out)
                        "call" -> CallLogContent(m, out)
                        "location", "live" -> ua.dvoie.chat.geo.LocationBubble(m, out) { onOpen(m) }
                    }
                    when {
                        m.openAt > System.currentTimeMillis() -> CapsuleContent(m, out, meta) { MetaRow(m, meta) }
                        m.text != null && m.type !in setOf("call", "location", "live") -> Box(if (plainIn) Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            else if ((aura || flat) && m.type == "text") Modifier.padding(horizontal = if (flat) 15.dp else 14.dp, vertical = if (flat) 10.5.dp else 9.5.dp) else Modifier.padding(start = 10.dp, end = 9.dp, top = 6.dp, bottom = 6.dp)) {
                            Column {
                                // ✨ є переклад — показуємо його на місці тексту (перемикач «оригінал» — нижче)
                                val shown = if (m.translation != null && ua.dvoie.chat.ai.Gemini.showOriginal[m.id] != true) m.translation else m.text
                                val rich = remember(shown, out) { RichText.render(shown, accent, (if (out) c.textOut else c.accent).copy(alpha = 0.14f)) }
                                if (plainIn) TextWithMeta(rich.text, c.text, rich.spoilers,
                                    if (lay == Layout.PEOPLE) TextStyle(fontFamily = LocalDisplayFont.current, fontSize = 19.sp, lineHeight = 25.sp)
                                    else TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)) { Spacer(Modifier.size(0.dp)) }
                                else TextWithMeta(rich.text, if (out) c.textOut else c.text, rich.spoilers) { if (timeBelow) Spacer(Modifier.size(0.dp)) else MetaRow(m, meta) }
                                AiTranslateRow(m, out, meta)
                                ua.dvoie.chat.data.LinkPreview.parse(m.preview)?.let { LinkCard(it, out) }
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
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(10.dp))
                            .background(LocalChat.current.scrim).padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { MetaRow(m, Color.White) }
                }
                // У режимі виділення дотик по будь-якому місцю бульбашки лише виділяє (кнопки всередині не спрацьовують)
                if (selecting) Box(Modifier.matchParentSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null
                ) { Haptic.tick(view); onToggleSelect() })
            }
            // Не надіслалось — явна кнопка під бульбашкою (тап по кружечку/відео керує плеєром, тож «тап = повтор» там не працює)
            if (out && m.status == -1 && !selecting) {
                // файлу вже немає — повтор марний, тож і кнопки не показуємо
                val fileGone = remember(m.localPath, m.remotePath) {
                    m.remotePath == null && m.localPath != null && m.type in setOf("image", "video", "voice", "file", "round") &&
                        !java.io.File(m.localPath).exists()
                }
                FailedRow(fileGone) { Haptic.tick(view); onRetry(m) }
            }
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
                if (nm != null && nm != prevMine.value) burst = nm to System.nanoTime()
                else if (np != null && np != prevPeer.value) burst = np to System.nanoTime()
                prevMine.value = nm; prevPeer.value = np
            }
            burst?.let { (e, k) -> Box(Modifier.height(0.dp)) { ReactionBurst(e, k, Modifier.offset(y = (-60).dp)) } }
            if (reactions.isNotEmpty()) {
                // «Сяйво»: реакції — маленька світна пігулка на куточку бульбашки (до центру екрана), а не рядок під нею
                val auraR = c.look?.aura == true && bubbleW > 0
                Row((if (auraR) Modifier.layout { mm, cs ->
                    val p = mm.measure(cs)
                    val up = 11.dp.roundToPx(); val edge = 8.dp.roundToPx()
                    val shift = (bubbleW - p.width + edge).coerceAtLeast(0)
                    layout(p.width, (p.height - up).coerceAtLeast(0)) { p.place(if (out) -shift else shift, -up) }
                }.zIndex(2f) else Modifier).padding(top = 2.dp, start = 8.dp, end = 8.dp)) {
                    reactions.distinct().forEach { e ->
                        val count = reactions.count { it == e }
                        val mine = m.reactionMine == e
                        Text(
                            if (count > 1) "$e $count" else e, fontSize = if (auraR) 13.sp else 15.sp,
                            color = if (mine && !auraR) Color.White else c.text,
                            modifier = Modifier.padding(end = 4.dp)
                                .then(if (auraR) Modifier.softShadow(RoundedCornerShape(14.dp), 8.dp, c.accent2.copy(alpha = 0.55f))
                                    .clip(RoundedCornerShape(14.dp)).background(Color(0xFF1A1724))
                                    .border(1.dp, c.accent2.copy(alpha = if (mine) 0.8f else 0.45f), RoundedCornerShape(14.dp))
                                else Modifier.clip(RoundedCornerShape(14.dp)).background(if (mine) c.accent else c.card))
                                .clickable { Haptic.tick(swipeView); Repo.react(m, e) }
                                .padding(horizontal = if (auraR) 7.dp else 9.dp, vertical = if (auraR) 1.dp else 3.dp)
                        )
                    }
                }
            }
            // після реакцій: пігулка реакції лягає на куточок бульбашки, а час — нижче; ненадіслане вже має рядок «Не надіслано»
            if (timeBelow && m.status != -1 && ((tail && stamp) || peek || (m.fromMe && m.status == 0) || m.edited || m.urgent || (m.silent && m.fromMe)))
                Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 3.dp)) { MetaRow(m, c.metaIn, readColor = c.accent) }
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
        Modifier.width(270.dp).aspectRatio(ratio).clip(RoundedCornerShape(14.dp)).background(Color(0x22000000)),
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
            m.dl == 1 || m.dl == 2 -> LoadRing(m.id, Color.White, 44.dp)
            m.dl == 3 -> DownloadRetry(m.id)
            m.fromMe && m.status == 0 && m.sendAt == 0L -> LoadRing(m.id, Color.White, 44.dp)
            m.type == "video" -> Box(Modifier.size(54.dp).clip(CircleShape).background(LocalChat.current.scrim), contentAlignment = Alignment.Center) {
                Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
        if (m.type == "video" && canTranscribe(m)) Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
            TranscribeButton(m, Color.White, LocalChat.current.scrim, 36.dp)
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
private fun VoiceContent(m: Msg, out: Boolean, title: String = "", onLong: () -> Unit = {}) {
    val c = LocalChat.current
    val st by AudioPlayer.state.collectAsState()
    val mine = st.id == m.id
    // «Сяйво»: біла кнопка зі світінням, прослухана частина хвилі — блакитна
    val aura = c.look?.aura == true
    val accent = if (aura) Color.White else if (out) c.textOut else c.accent
    val ready = m.localPath != null && m.dl == 0
    val onAcc = if (aura) c.bg else if (out) c.accent else Color.White
    // «Сяйво» (макет B): компактна пігулка в один рядок — кнопка, хвиля, тривалість; час — під бульбашкою
    if (aura) Column {
        val view = LocalView.current
        Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).softShadow(CircleShape, 10.dp, c.accent.copy(alpha = 0.7f)).clip(CircleShape).background(Color.White)
                    .clickable(enabled = ready || m.dl == 3) { if (ready) AudioPlayer.toggle(m.id, m.localPath!!, title, m.chatId) else Repo.retryDownloads() },
                contentAlignment = Alignment.Center
            ) {
                when {
                    m.dl == 3 -> Icon(Lu.RefreshCw, null, tint = onAcc, modifier = Modifier.size(18.dp))
                    !ready || (m.fromMe && m.status == 0 && m.sendAt == 0L) -> LoadRing(m.id, onAcc, 20.dp)
                    else -> Icon(if (mine && st.playing) Lu.PauseFill else Lu.PlayFill, null, tint = onAcc, modifier = Modifier.size(15.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.widthIn(max = 150.dp)) {
                Waveform(m.waveform, m.id, if (mine) st.progress else 0f, if (out) Color.White else c.accent,
                    Color.White.copy(alpha = if (out) 0.4f else 0.28f), m.durationMs,
                    onSeek = { f -> if (ready) AudioPlayer.seek(m.id, m.localPath!!, f, title, m.chatId) }, onLong = onLong)
            }
            Spacer(Modifier.width(10.dp))
            Text(durText(if (mine && st.posMs > 0) st.posMs else m.durationMs), color = if (out) c.metaOut else c.metaIn, fontSize = 11.5.sp)
            if (!m.played) { Spacer(Modifier.width(5.dp)); Box(Modifier.size(6.dp).clip(CircleShape).background(if (out) c.textOut else c.accent)) }
            if (mine) {
                val speed by AudioPlayer.speed.collectAsState()
                Spacer(Modifier.width(6.dp))
                Text(if (speed == 1f) "1×" else if (speed == 1.5f) "1,5×" else "2×", color = c.bg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White).clickable { Haptic.tick(view); AudioPlayer.cycleSpeed() }
                        .padding(horizontal = 6.dp, vertical = 1.dp))
            }
            if (canTranscribe(m)) { Spacer(Modifier.width(6.dp)); TranscribeButton(m, Color.White, Color.White.copy(alpha = 0.12f)) }
        }
        TranscriptText(m, if (out) c.textOut else c.text, Modifier.padding(start = 10.dp, end = 10.dp, bottom = 6.dp), onLong)
        return
    }
    Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).then(if (aura) Modifier.softShadow(CircleShape, 10.dp, c.accent.copy(alpha = 0.7f)) else Modifier).clip(CircleShape).background(accent)
                .clickable(enabled = ready || m.dl == 3) {
                    if (ready) AudioPlayer.toggle(m.id, m.localPath!!, title, m.chatId) else Repo.retryDownloads()
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                m.dl == 3 -> Icon(Lu.RefreshCw, null, tint = onAcc)
                !ready || (m.fromMe && m.status == 0 && m.sendAt == 0L) ->
                    LoadRing(m.id, onAcc, 24.dp)
                else -> Icon(if (mine && st.playing) Lu.PauseFill else Lu.PlayFill, null,
                    tint = onAcc, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
            val view = LocalView.current
            Waveform(
                m.waveform, m.id, if (mine) st.progress else 0f, if (aura) c.accent else accent, if (aura) Color.White.copy(alpha = 0.28f) else accent.copy(alpha = 0.35f), m.durationMs,
                onSeek = { f -> if (ready) AudioPlayer.seek(m.id, m.localPath!!, f, title, m.chatId) },
                onLong = onLong,
            )
            Spacer(Modifier.height(1.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(durText(if (mine && st.posMs > 0) st.posMs else m.durationMs), color = if (out) c.metaOut else c.metaIn, fontSize = 11.5.sp, lineHeight = 13.sp)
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
                            .clickable { Haptic.tick(view); AudioPlayer.cycleSpeed() }
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
                if (m.text == null) MetaRow(m, if (out) c.metaOut else c.metaIn)
            }
            TranscriptText(m, if (out) c.textOut else c.text, Modifier.padding(top = 4.dp), onLong)
        }
        // «в текст» — велика кругла кнопка праворуч, легко влучити
        if (canTranscribe(m)) {
            Spacer(Modifier.width(8.dp))
            TranscribeButton(m, accent, accent.copy(alpha = 0.16f))
        }
    }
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

@Composable
private fun Waveform(code: String?, seed: String, progress: Float, active: Color, inactive: Color, durationMs: Long, onSeek: (Float) -> Unit, onLong: () -> Unit = {}) {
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
    val shown = dragFrac ?: progress
    Row(
        Modifier.height(20.dp).onSizeChanged { widthPx = max(1, it.width) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { onLong() },
                    onTap = { o -> Haptic.tick(view); onSeek((o.x / widthPx).coerceIn(0f, 1f)) },
                )
            }
            .pointerInput(bars.size) {
                var lastBar = -1
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragFrac = (o.x / widthPx).coerceIn(0f, 1f); lastBar = -1 },
                    onDragEnd = { dragFrac?.let(onSeek); dragFrac = null },
                    onDragCancel = { dragFrac = null },
                    onHorizontalDrag = { ch, dx ->
                        ch.consume()
                        val f = ((dragFrac ?: 0f) + dx / widthPx).coerceIn(0f, 1f)
                        dragFrac = f
                        val bar = (f * bars.size).toInt()
                        if (bar != lastBar) { lastBar = bar; Haptic.tick(view) }
                    }
                )
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        bars.forEachIndexed { i, h ->
            Box(
                Modifier.padding(horizontal = 0.75.dp).width(2.5.dp).height((20 * h).dp).clip(RoundedCornerShape(2.dp))
                    .background(if (i / bars.size.toFloat() < shown) active else inactive)
            )
        }
    }
}

@Composable
private fun FileContent(m: Msg, out: Boolean) {
    val c = LocalChat.current
    val accent = if (out) c.textOut else c.accent
    val onAcc = if (out) c.accent else Color.White
    Row(Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            if (m.dl != 0 && m.dl != 3) LoadRing(m.id, onAcc, 30.dp)
            else Icon(Lu.File, null, tint = onAcc)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 200.dp)) {
            Text(m.fileName ?: L("Файл"), color = if (out) c.textOut else c.text, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sizeText(m.fileSize), color = if (out) c.metaOut else c.metaIn, fontSize = 13.sp)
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
            if (answered) Text(durText(secs * 1000), color = if (out) c.metaOut else c.metaIn, fontSize = 13.sp)
        }
    }
}
/** Картка посилання під текстом (як у Telegram): смужка, сайт, заголовок, опис, картинка. */
@Composable
fun LinkCard(card: ua.dvoie.chat.data.LinkPreview.Card, out: Boolean) {
    val c = LocalChat.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val accent = if (out) c.textOut else c.accent
    val img = remember(card.image) {
        card.image?.let { runCatching { Crypto.b64d(it) }.getOrNull() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    Row(
        Modifier.padding(top = 6.dp).widthIn(max = 290.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = if (out) 0.16f else 0.08f)).clickable { runCatching { uri.openUri(card.url) } }
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(8.dp)) {
            Text(card.site, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.title, color = if (out) c.textOut else c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.desc.isNotBlank()) Text(card.desc, color = (if (out) c.textOut else c.text).copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (img != null) {
                Spacer(Modifier.height(6.dp))
                Image(img, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio((img.width.toFloat() / img.height.coerceAtLeast(1)).coerceIn(1.2f, 2.2f)).clip(RoundedCornerShape(6.dp)))
            }
        }
    }
}

private val IntrinsicSizeHeight = 1.dp
/** Кільце прогресу з відсотками (стиснення / відправка / завантаження), або «крутилка», поки відсотків немає. */
/**
 * Кільце відправки навколо кружечка — як кільце перегляду, але живе: кольорова хвиля переливається по колу,
 * довжина дуги = прогрес (поки чекаємо мережу — хвиля просто біжить по колу).
 */
@Composable
private fun RoundUploadRing(id: String, size: androidx.compose.ui.unit.Dp, accent: Color) {
    val c = LocalChat.current
    val pr by Repo.progress.collectAsState()
    val p = pr[id]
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
            fontSize = 13.sp, lineHeight = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** «Не надіслано · Повторити» під вихідним повідомленням зі статусом -1. Уся плашка — одна велика ціль для пальця. */
@Composable
private fun FailedRow(fileGone: Boolean, onRetry: () -> Unit) {
    val c = LocalChat.current
    val red = Color(0xFFE53935)
    Row(
        Modifier.padding(top = 4.dp, end = 4.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(50))
            .background(c.card).clickable(enabled = !fileGone, onClick = onRetry).padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lu.CircleAlert, null, tint = red, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (fileGone) L("Не надіслано — файлу вже немає") else L("Не надіслано"), color = c.secondary, fontSize = 13.sp)
        if (fileGone) return@Row
        Spacer(Modifier.width(10.dp))
        Icon(Lu.RefreshCw, null, tint = c.accent, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(L("Повторити"), color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Завантаження не вдалося: кнопка, що повторює його одразу, а не за розкладом фонової черги. */
@Composable
private fun DownloadRetry(id: String) {
    val lost by Repo.lostMedia.collectAsState()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(50.dp).clip(CircleShape).background(LocalChat.current.scrim).clickable { Repo.retryDownloads() },
            contentAlignment = Alignment.Center
        ) { Icon(Lu.RefreshCw, L("Повторити"), tint = Color.White) }
        if (id in lost) Text(
            L("Файл пошкоджено.\nПопросіть надіслати ще раз"), color = Color.White, fontSize = 12.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(LocalChat.current.scrim)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun LoadRing(id: String, color: Color, size: androidx.compose.ui.unit.Dp) {
    val pr by Repo.progress.collectAsState()
    val p = pr[id]
    Box(contentAlignment = Alignment.Center) {
        if (p != null) {
            val anim by androidx.compose.animation.core.animateFloatAsState(p, label = "lr")
            CircularProgressIndicator(progress = { anim }, color = color, strokeWidth = 2.5.dp, trackColor = color.copy(alpha = 0.25f), modifier = Modifier.size(size))
            if (size >= 40.dp) Text("${(p * 100).toInt()}%", color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        } else CircularProgressIndicator(color = color, strokeWidth = 2.5.dp, modifier = Modifier.size(size))
    }
}

/**
 * Цитата відповіді — не квадрат усередині бульбашки, а легка «тінь» над нею: пігулка з автором і початком
 * повідомлення та тонка світла нитка до бульбашки. Тап — перейти до оригіналу.
 */
@Composable
private fun ReplyGhost(reply: Msg, out: Boolean, author: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Column(horizontalAlignment = if (out) Alignment.End else Alignment.Start, modifier = Modifier.padding(horizontal = 14.dp)) {
        Row(
            Modifier.widthIn(max = 270.dp).clip(RoundedCornerShape(50)).background(if (c.dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.05f))
                .clickable(onClick = onClick).padding(start = 8.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Lu.Reply, null, tint = c.secondary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text(author, color = c.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(5.dp))
            Text(Notifier.preview(reply), color = c.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(horizontal = 18.dp).width(1.5.dp).height(7.dp)
            .background(Brush.verticalGradient(listOf(c.secondary.copy(alpha = 0.5f), c.accent))))
    }
}
