package ua.dvoie.chat.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Albums
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.push.Notifier
import kotlin.math.roundToInt

private val W = 284.dp
private val SP = 2.dp

/** Альбом: кілька фото й відео поспіль — однією сіткою ([Albums]). Кожне фото — окреме повідомлення: своє меню, реакція, вибір. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumBubble(
    list: List<Msg>, reply: Msg?, peerName: String, tail: Boolean, groupTop: Boolean,
    /** Дотик збоку — меню; довге натискання на фото — виділити його ([onLong]), збоку — весь альбом ([onLongAll]). */
    onMenu: (Msg) -> Unit, onLong: (Msg) -> Unit, onLongAll: () -> Unit, onOpen: (Msg) -> Unit, onRetry: (Msg) -> Unit, onSwipeReply: (Msg) -> Unit, onReplyClick: (String) -> Unit,
    highlight: Boolean, selecting: Boolean, selected: (Msg) -> Boolean, onToggle: (Msg) -> Unit, onToggleAll: () -> Unit, onRange: (Msg) -> Unit,
) {
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val first = list.first()
    val out = first.fromMe
    val group = LocalGroup.current
    val drag = remember { Animatable(0f) }
    val dens = LocalDensity.current
    val limit = with(dens) { 72.dp.toPx() }
    val trigger = with(dens) { 56.dp.toPx() }
    val allSel = selecting && list.all(selected)

    Box(
        Modifier.fillMaxWidth().testTag("msg:${first.id}")
            .background(c.accent.copy(alpha = if (highlight) 0.16f else if (allSel) 0.14f else 0f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = { Haptic.tick(view); if (selecting) onToggleAll() else onMenu(list.last()) },
                onLongClick = { Haptic.long(view); if (selecting) onRange(list.last()) else onLongAll() },
                onDoubleClick = if (selecting) null else ({ love(list.last(), view) }),
            )
            .pointerInput(first.id, selecting) {
                if (selecting) return@pointerInput
                var fired = false
                detectHorizontalDragGestures(
                    onDragStart = { fired = false },
                    onDragEnd = { if (fired) onSwipeReply(first); scope.launch { drag.animateTo(0f) } },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                ) { ch, dx ->
                    ch.consume()
                    val v = (drag.value + dx).coerceIn(-limit, 0f)
                    if (!fired && v <= -trigger) { fired = true; Haptic.threshold(view) } else if (fired && v > -trigger * 0.82f) fired = false
                    scope.launch { drag.snapTo(v) }
                }
            }
    ) {
        if (selecting) Box(
            Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(24.dp).clip(CircleShape)
                .background(if (allSel) c.accent else Color.Transparent)
                .border(2.dp, if (allSel) c.accent else c.secondary, CircleShape)
                .semantics { contentDescription = L("Виділити весь альбом") }
                .clickable { Haptic.tick(view); onToggleAll() },
            contentAlignment = Alignment.Center
        ) { if (allSel) Icon(Lu.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(32.dp)
                .graphicsLayer { alpha = (-drag.value / trigger).coerceIn(0f, 1f) }.clip(CircleShape).background(c.chip),
            contentAlignment = Alignment.Center
        ) { Icon(Lu.Reply, null, tint = Color.White, modifier = Modifier.size(18.dp)) }

        Column(
            Modifier.fillMaxWidth().padding(start = if (selecting && !out) 40.dp else 0.dp).offset { IntOffset(drag.value.roundToInt(), 0) }
                .padding(top = if (groupTop) 5.dp else 1.dp, bottom = if (tail) 3.dp else 1.dp),
            horizontalAlignment = if (out) Alignment.End else Alignment.Start
        ) {
            if (group != null && !out && groupTop) SenderName(first.sender)
            val shape = BubbleShape(out, tail, groupTop, c.look?.corner ?: 17f)
            val accent = if (out) c.accentOut else c.accent
            Column(
                Modifier.softShadow(shape, 5.dp, if (out) Aurora.glow(c, 0.32f) else Aurora.shadow(c)).clip(shape)
                    .then(if (out) Modifier.background(c.outBrush) else Modifier.background(c.bubbleIn))
                    .padding(start = if (out) 2.dp else TAIL + 2.dp, end = if (out) TAIL + 2.dp else 2.dp, top = 2.dp, bottom = 2.dp)
                    .width(W)
            ) {
                if (reply != null) Row(
                    Modifier.padding(4.dp).clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = if (out) 0.18f else 0.10f))
                        .clickable { onReplyClick(reply.id) }
                ) {
                    Box(Modifier.width(3.dp).height(40.dp).background(accent))
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
                        Text(if (reply.fromMe) L("Ви") else if (group != null) memberName(group.firstOrNull { it.uid == reply.sender }) else peerName,
                            color = accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                        Text(Notifier.preview(reply), color = if (out) c.textOut else c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                ForwardedLabel(first, accent)
                Box(Modifier.clip(Rd.s)) {
                    val ratios = list.map { Albums.ratio(it) }
                    Column(verticalArrangement = Arrangement.spacedBy(SP)) {
                        remember(ratios) { Albums.layout(ratios) }.forEach { line ->
                            Row(Modifier.fillMaxWidth().height(W * line.height), horizontalArrangement = Arrangement.spacedBy(SP)) {
                                line.idx.forEach { i ->
                                    val m = list[i]
                                    androidx.compose.runtime.key(m.id) {
                                        Cell(m, L("Фото {0} з {1}", i + 1, list.size), selecting, selected(m), Modifier.weight(ratios[i]).fillMaxHeight().combinedClickable(
                                            onClick = { if (selecting) { Haptic.tick(view); onToggle(m) } else if (m.status == -1) onRetry(m) else onOpen(m) },
                                            onLongClick = { Haptic.long(view); if (selecting) onRange(m) else onLong(m) },
                                            onDoubleClick = if (selecting || m.status == -1) null else ({ love(m, view) }),
                                        ))
                                    }
                                }
                            }
                        }
                    }
                    // час і галочки — одні на весь альбом, за найповільнішим фото
                    if (list.last().text.isNullOrEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(Rd.s).background(c.scrim).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        MetaRow(list.last().copy(status = list.minOf { it.status }), Color.White)
                    }
                }
                list.last().text?.ifEmpty { null }?.let { said ->
                    val rich = remember(said, out, accent) { RichText.render(said, accent, (if (out) c.textOut else c.accent).copy(alpha = 0.14f)) }
                    Box(Modifier.padding(start = 9.dp, end = 8.dp, top = 6.dp, bottom = 5.dp)) {
                        TextWithMeta(rich.text, if (out) c.textOut else c.text, rich.spoilers) { MetaRow(list.last().copy(status = list.minOf { it.status }), if (out) c.subOut else c.metaIn) }
                    }
                }
            }
        }
    }
}

/** Подвійний дотик по фото альбому — вибрана реакція саме на нього (як на звичайному повідомленні, [Bubble]). */
private fun love(m: Msg, view: android.view.View) {
    Haptic.tick(view)
    val e = Prefs.doubleTap.value
    if (m.reactionMine != e) Repo.react(m, e)
}

@Composable
private fun Cell(m: Msg, label: String, selecting: Boolean, selected: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val thumb = remember(m.id, m.thumb) { MediaPrefetch.thumb(m) }
    val req = remember(m.id, m.localPath, m.dl) { MediaPrefetch.request(ctx, m) }
    Box(modifier.dust(Dust.dying.containsKey(m.id)).background(Color(0x22000000)).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (req != null) AsyncImage(req, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        when {
            m.dl == ua.dvoie.chat.data.Space.GONE -> Icon(Lu.Archive, L("Прибрано з телефона"), tint = Color.White, modifier = Modifier.size(22.dp))
            m.dl == 1 || m.dl == 2 -> LoadOrAsk(m, Color.White, 34.dp)
            m.dl == 3 -> DownloadRetry(m.id)
            m.fromMe && m.status == 0 && m.sendAt == 0L -> LoadRing(m.id, Color.White, 34.dp)
            m.status == -1 -> Box(Modifier.size(40.dp).clip(CircleShape).background(c.scrim), contentAlignment = Alignment.Center) {
                Icon(Lu.RefreshCw, L("Повторити"), tint = Color.White, modifier = Modifier.size(22.dp))
            }
            m.type == "video" -> Box(Modifier.size(40.dp).clip(CircleShape).background(c.scrim), contentAlignment = Alignment.Center) {
                Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
        if (m.type == "video" && m.durationMs > 0) Text(
            durText(m.durationMs), color = Color.White, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(Rd.s).background(c.scrim).padding(horizontal = 5.dp, vertical = 1.dp)
        )
        val rx = (listOfNotNull(m.reactionPeer, m.reactionMine) + if (LocalGroup.current != null) Groups.reactions(m.rx).values else emptyList()).distinct()
        if (rx.isNotEmpty()) Text(rx.joinToString(""), fontSize = 14.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).clip(Rd.s).background(c.scrim)
                .clickable(enabled = !selecting) { Repo.react(m, m.reactionMine ?: rx.first()) }.padding(horizontal = 6.dp, vertical = 1.dp))
        if (selecting) {
            if (selected) Box(Modifier.fillMaxSize().background(c.accent.copy(alpha = 0.35f)))
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(if (selected) c.accent else Color(0x55000000))
                    .border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center
            ) { if (selected) Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp)) }
        }
    }
}
