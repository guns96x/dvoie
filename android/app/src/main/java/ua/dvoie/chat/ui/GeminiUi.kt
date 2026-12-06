package ua.dvoie.chat.ui

import ua.dvoie.chat.L
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Repo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController

@Composable
internal fun GeminiHome(
    nav: NavController,
    rows: List<ChatRow>,
    isTyping: (String) -> Boolean,
    isOnline: (String) -> Boolean,
    onMe: () -> Unit,
    onAi: () -> Unit,
    call: (chatId: String, video: Boolean) -> Unit,
) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current

    // 0 = Усі ниті, 1 = Чекають відповіді, 2 = Поруч (онлайн / особисті)
    var filterMode by remember { mutableIntStateOf(0) }
    var pinnedId by remember { mutableStateOf<String?>(null) }

    val waitingCount = remember(rows, isTyping) {
        rows.count { it.unread > 0 || isTyping(it.chat.chatId) }
    }
    val onlinePeers = remember(rows, isOnline) {
        rows.filter { !it.chat.isGroup && (isOnline(it.chat.peerUid) || isTyping(it.chat.chatId)) }
    }

    val closestPerson = remember(rows, pinnedId) {
        rows.firstOrNull { it.chat.chatId == pinnedId }
            ?: rows.firstOrNull { !it.chat.isGroup }
    }

    val filteredRows = remember(rows, filterMode, isTyping, isOnline) {
        when (filterMode) {
            1 -> rows.filter { it.unread > 0 || isTyping(it.chat.chatId) }
            2 -> rows.filter { !it.chat.isGroup && (isOnline(it.chat.peerUid) || isTyping(it.chat.chatId)) }
            else -> rows
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "spinePulse")
    val livePulse by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseAlpha"
    )

    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .drawBehind {
                // Subtle warm paper horizontal ruling lines in the background
                val step = 36.dp.toPx()
                val ruleColor = c.divider.copy(alpha = 0.32f)
                var y = step * 2f
                while (y < size.height) {
                    drawLine(
                        color = ruleColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                    y += step
                }
            }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                top = 12.dp,
                bottom = 112.dp + navBottomPad
            )
        ) {
            item(key = "ledger_masthead") {
                LedgerMasthead(
                    c = c,
                    display = display,
                    totalUnread = rows.sumOf { it.unread },
                    typingRow = rows.firstOrNull { isTyping(it.chat.chatId) },
                    onSearch = { nav.navigate("search") },
                    onAi = onAi,
                    onMe = onMe
                )
            }

            if (closestPerson != null && filterMode == 0) {
                item(key = "duet_ribbon_" + closestPerson.chat.chatId) {
                    IntimateTetherRibbon(
                        row = closestPerson,
                        typing = isTyping(closestPerson.chat.chatId),
                        online = isOnline(closestPerson.chat.peerUid),
                        pulse = livePulse,
                        c = c,
                        display = display,
                        onOpen = { nav.navigate("chat/${closestPerson.chat.chatId}") },
                        onCall = { video -> call(closestPerson.chat.chatId, video) }
                    )
                }
            }

            if (rows.isNotEmpty()) {
                item(key = "filter_strip") {
                    LedgerFilterStrip(
                        c = c,
                        display = display,
                        mode = filterMode,
                        allCount = rows.size,
                        waitingCount = waitingCount,
                        onlineCount = onlinePeers.size,
                        onlinePeers = onlinePeers,
                        isTyping = isTyping,
                        onSelectMode = { filterMode = it },
                        onPeerTap = { nav.navigate("chat/${it.chat.chatId}") },
                        onNewChat = { nav.navigate("search") }
                    )
                }
            }

            if (rows.isEmpty()) {
                item(key = "empty_ledger") {
                    LedgerEmptyState(
                        c = c,
                        display = display,
                        onStart = { nav.navigate("search") }
                    )
                }
            } else if (filteredRows.isEmpty()) {
                item(key = "empty_filter") {
                    FilteredCalmState(
                        c = c,
                        display = display,
                        mode = filterMode,
                        onReset = { filterMode = 0 }
                    )
                }
            } else {
                itemsIndexed(
                    items = filteredRows,
                    key = { _, r -> "thread_" + r.chat.chatId }
                ) { index, row ->
                    val typing = isTyping(row.chat.chatId)
                    val online = !row.chat.isGroup && isOnline(row.chat.peerUid)
                    val isFirst = index == 0
                    val isLast = index == filteredRows.lastIndex
                    val isClosest = closestPerson?.chat?.chatId == row.chat.chatId

                    SpineThreadEntry(
                        row = row,
                        typing = typing,
                        online = online,
                        isClosest = isClosest,
                        isFirst = isFirst,
                        isLast = isLast,
                        pulse = livePulse,
                        c = c,
                        display = display,
                        onOpen = { nav.navigate("chat/${row.chat.chatId}") },
                        onPinClosest = {
                            if (!row.chat.isGroup) {
                                pinnedId = if (pinnedId == row.chat.chatId) null else row.chat.chatId
                            }
                        },
                        onCall = { video -> call(row.chat.chatId, video) }
                    )
                }
            }
        }

        // Architectural Ledger Index Bar anchored cleanly to bottom
        LedgerBottomDesk(
            modifier = Modifier.align(Alignment.BottomCenter),
            c = c,
            display = display,
            unreadTotal = rows.sumOf { it.unread },
            onCalls = { Home.tab.intValue = 1 },
            onNotes = { nav.navigate("notes") },
            onSearch = { nav.navigate("search") },
            onMe = onMe
        )
    }
}

@Composable
private fun LedgerMasthead(
    c: ChatColors,
    display: FontFamily,
    totalUnread: Int,
    typingRow: ChatRow?,
    onSearch: () -> Unit,
    onAi: () -> Unit,
    onMe: () -> Unit,
) {
    val me = Repo.me.value
    val dateLabel = remember { ledgerDateLabel() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        // Top folio metadata bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Lu.Lock,
                    contentDescription = L("Зашифровано"),
                    tint = c.accent,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = dateLabel.uppercase(),
                    fontFamily = Onest,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    letterSpacing = 1.4.sp,
                    color = c.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Tactile utility stamps: Search, AI Spark, My Profile
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StampIconButton(
                    icon = Lu.Search,
                    contentDescription = L("Пошук"),
                    bg = c.card,
                    border = c.divider,
                    tint = c.text,
                    onClick = onSearch
                )
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.card)
                        .border(1.dp, c.divider, RoundedCornerShape(12.dp))
                        .dvClickable(pressed = 0.92f, onClick = onAi),
                    contentAlignment = Alignment.Center
                ) {
                    AiSpark(Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, c.accent.copy(alpha = 0.55f), CircleShape)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .dvClickable(pressed = 0.92f, onClick = onMe),
                    contentAlignment = Alignment.Center
                ) {
                    Avatar(
                        name = me?.name ?: L("Я"),
                        photo = me?.photo,
                        seed = Repo.uid ?: "me",
                        size = 32.dp
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Expressive editorial headline reflecting real-time human state
        val headlineText = when {
            typingRow != null -> L("{0} пише зараз…", shortName(typingRow))
            totalUnread > 0 -> L("Листів чекають: {0}", totalUnread)
            else -> L("Близькі на зв’язку")
        }
        Text(
            text = headlineText,
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = 27.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.6).sp,
            color = c.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(10.dp))
        // Double copper hair-rule like fine stationery
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
        ) {
            drawLine(
                color = c.accent.copy(alpha = 0.45f),
                start = Offset(0f, 0f),
                end = Offset(size.width, 0f),
                strokeWidth = 1.5f
            )
            drawLine(
                color = c.divider,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1f
            )
        }
    }
}

/**
 * Not a hero card: an architectural horizontal "Tether Ribbon" linking My Avatar and My Closest Person's Avatar
 * with a live tension wire, status whisper, and instant voice/video triggers. Compact (~84dp), scannable, intimate.
 */
@Composable
private fun IntimateTetherRibbon(
    row: ChatRow,
    typing: Boolean,
    online: Boolean,
    pulse: Float,
    c: ChatColors,
    display: FontFamily,
    onOpen: () -> Unit,
    onCall: (Boolean) -> Unit,
) {
    val me = Repo.me.value
    val seed = seedOf(row)
    val peerColors = avatarGradient(seed)
    val wireColor = if (typing || online) c.online else c.accent

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        c.card,
                        lerp(c.card, peerColors.first(), 0.08f)
                    )
                )
            )
            .border(
                width = 1.dp,
                color = if (row.unread > 0 || typing) c.accent.copy(alpha = 0.55f) else c.divider,
                shape = RoundedCornerShape(20.dp)
            )
            .dvClickable(pressed = 0.98f, onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Two connected portraits bridged by a live stitched thread
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(
                    name = me?.name ?: L("Я"),
                    photo = me?.photo,
                    seed = Repo.uid ?: "me",
                    size = 34.dp
                )
                Canvas(
                    modifier = Modifier
                        .width(26.dp)
                        .height(16.dp)
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = wireColor.copy(alpha = if (typing || online) pulse else 0.55f),
                        start = Offset(2.dp.toPx(), midY),
                        end = Offset(size.width - 2.dp.toPx(), midY),
                        strokeWidth = 1.8.dp.toPx(),
                        pathEffect = if (online || typing) null else PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = wireColor,
                        radius = 2.8.dp.toPx(),
                        center = Offset(size.width / 2f, midY)
                    )
                }
                Box {
                    Avatar(
                        name = row.chat.peerName,
                        photo = row.chat.peerPhoto,
                        seed = seed,
                        size = 44.dp,
                        online = online
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            // Name & intimate status line
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = L("Своя людина"),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = c.accent
                    )
                    if (row.unread > 0) {
                        WaxSealBadge(count = row.unread, bg = c.accent, fg = c.textOut)
                    }
                }
                Text(
                    text = row.chat.peerName,
                    fontFamily = display,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.5.sp,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        typing -> L("пише вам прямо зараз…")
                        row.unread > 0 -> rowPreview(row, false)
                        online -> L("зараз у мережі · торкніться, щоб написати")
                        else -> rowPreview(row, false)
                    },
                    fontSize = 12.5.sp,
                    color = if (typing) c.accent else c.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!row.chat.isGroup) {
                Spacer(Modifier.width(8.dp))
                DirectCallPair(
                    c = c,
                    emphasized = online || row.unread > 0,
                    onVideo = { onCall(true) },
                    onVoice = { onCall(false) }
                )
            }
        }
    }
}

@Composable
private fun LedgerFilterStrip(
    c: ChatColors,
    display: FontFamily,
    mode: Int,
    allCount: Int,
    waitingCount: Int,
    onlineCount: Int,
    onlinePeers: List<ChatRow>,
    isTyping: (String) -> Boolean,
    onSelectMode: (Int) -> Unit,
    onPeerTap: (ChatRow) -> Unit,
    onNewChat: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LedgerTabChip(
                label = L("Усі ({0})", allCount),
                selected = mode == 0,
                c = c,
                display = display,
                onClick = { onSelectMode(0) }
            )
            LedgerTabChip(
                label = if (waitingCount > 0) L("Чекають ({0})", waitingCount) else L("Чекають"),
                selected = mode == 1,
                highlightDot = waitingCount > 0,
                c = c,
                display = display,
                onClick = { onSelectMode(1) }
            )
            LedgerTabChip(
                label = if (onlineCount > 0) L("Поруч ({0})", onlineCount) else L("Поруч"),
                selected = mode == 2,
                c = c,
                display = display,
                onClick = { onSelectMode(2) }
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .border(1.dp, c.accent.copy(alpha = 0.45f), CircleShape)
                    .dvClickable(pressed = 0.93f, onClick = onNewChat)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Lu.Plus, L("Новий чат"), tint = c.accent, modifier = Modifier.size(14.dp))
                    Text(
                        text = L("Новий"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent
                    )
                }
            }
        }

        // Subtle live presence strip if people are currently online or typing
        AnimatedVisibility(
            visible = onlinePeers.isNotEmpty() && mode == 0,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(onlinePeers, key = { _, r -> "pulse_" + r.chat.chatId }) { _, peer ->
                    val typing = isTyping(peer.chat.chatId)
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(c.card)
                            .border(
                                1.dp,
                                if (typing) c.accent else c.online.copy(alpha = 0.55f),
                                CircleShape
                            )
                            .dvClickable(pressed = 0.94f) { onPeerTap(peer) }
                            .padding(start = 5.dp, end = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Avatar(
                            name = peer.chat.peerName,
                            photo = peer.chat.peerPhoto,
                            seed = seedOf(peer),
                            size = 24.dp,
                            online = true
                        )
                        Text(
                            text = shortName(peer),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.text,
                            maxLines = 1
                        )
                        if (typing) {
                            Text(
                                text = "•••",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.accent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerTabChip(
    label: String,
    selected: Boolean,
    highlightDot: Boolean = false,
    c: ChatColors,
    display: FontFamily,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (selected) c.text else Color.Transparent, label = "chipBg")
    val fg by animateColorAsState(if (selected) c.bg else c.secondary, label = "chipFg")

    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .border(
                width = 1.dp,
                color = if (selected) c.text else c.divider,
                shape = CircleShape
            )
            .dvClickable(pressed = 0.94f, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (highlightDot && !selected) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(c.accent)
            )
        }
        Text(
            text = label,
            fontFamily = display,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * Core spatial innovation: Every conversation sits on a continuous vertical copper-and-ink Spine.
 * - Unread / Typing conversations unfold directly on the spine into a warm literary quote slip
 *   so you can read what your person wrote without opening the chat or seeing generic bubbles.
 * - Read conversations fold into calm, crisp ledger lines with a single-line summary.
 * - Every 1:1 row keeps tactile Voice + Video call buttons immediately reachable on the right.
 */
@Composable
private fun SpineThreadEntry(
    row: ChatRow,
    typing: Boolean,
    online: Boolean,
    isClosest: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    pulse: Float,
    c: ChatColors,
    display: FontFamily,
    onOpen: () -> Unit,
    onPinClosest: () -> Unit,
    onCall: (Boolean) -> Unit,
) {
    val hasAttention = row.unread > 0 || typing
    val seed = seedOf(row)
    val timeLabel = row.lastTs?.let { listTime(it) } ?: ""
    val preview = rowPreview(row, typing)
    val topPad by animateDpAsState(if (hasAttention) 6.dp else 2.dp, label = "entryPad")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(start = 16.dp, end = 16.dp)
    ) {
        // Left Timeline Spine Column: timestamp + continuous copper thread + presence node
        Box(
            modifier = Modifier
                .width(46.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.TopCenter
        ) {
            val lineColor = c.divider
            val activeColor = when {
                typing -> c.accent
                row.unread > 0 -> c.accent
                online -> c.online
                else -> c.secondary.copy(alpha = 0.45f)
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.72f
                val nodeY = 30.dp.toPx()

                if (!isFirst) {
                    drawLine(
                        color = lineColor,
                        start = Offset(cx, 0f),
                        end = Offset(cx, nodeY - 8.dp.toPx()),
                        strokeWidth = 1.4.dp.toPx()
                    )
                }
                if (!isLast) {
                    drawLine(
                        color = lineColor,
                        start = Offset(cx, nodeY + 8.dp.toPx()),
                        end = Offset(cx, size.height),
                        strokeWidth = 1.4.dp.toPx()
                    )
                }

                if (hasAttention) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.22f * pulse),
                        radius = 9.dp.toPx(),
                        center = Offset(cx, nodeY)
                    )
                    drawCircle(
                        color = activeColor,
                        radius = 4.5.dp.toPx(),
                        center = Offset(cx, nodeY)
                    )
                } else if (online) {
                    drawCircle(
                        color = c.online,
                        radius = 4.dp.toPx(),
                        center = Offset(cx, nodeY)
                    )
                } else {
                    drawCircle(
                        color = c.bg,
                        radius = 3.5.dp.toPx(),
                        center = Offset(cx, nodeY)
                    )
                    drawCircle(
                        color = activeColor,
                        radius = 3.5.dp.toPx(),
                        center = Offset(cx, nodeY),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4.dp.toPx())
                    )
                }
            }

            if (timeLabel.isNotEmpty()) {
                Text(
                    text = timeLabel,
                    fontSize = 10.sp,
                    fontWeight = if (hasAttention) FontWeight.Bold else FontWeight.Medium,
                    color = if (hasAttention) c.accent else c.secondary,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 42.dp)
                )
            }
        }

        // Right Conversation Slip
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = topPad, bottom = topPad)
                .clip(RoundedCornerShape(if (hasAttention) 20.dp else 16.dp))
                .background(
                    when {
                        hasAttention -> c.card
                        else -> c.card.copy(alpha = 0.45f)
                    }
                )
                .border(
                    width = if (hasAttention) 1.2.dp else 0.8.dp,
                    color = when {
                        typing -> c.accent
                        row.unread > 0 -> c.accent.copy(alpha = 0.45f)
                        else -> c.divider.copy(alpha = 0.7f)
                    },
                    shape = RoundedCornerShape(if (hasAttention) 20.dp else 16.dp)
                )
                .dvClickable(pressed = 0.98f, onClick = onOpen)
                .padding(horizontal = 12.dp, vertical = if (hasAttention) 12.dp else 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.dvClickable(
                        enabled = !row.chat.isGroup,
                        pressed = 0.9f,
                        onClick = onPinClosest
                    )
                ) {
                    Avatar(
                        name = row.chat.peerName,
                        photo = row.chat.peerPhoto,
                        seed = seed,
                        size = if (hasAttention) 44.dp else 38.dp,
                        online = online
                    )
                }

                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (row.chat.isGroup) {
                            Icon(
                                imageVector = Lu.Users,
                                contentDescription = L("Група"),
                                tint = c.secondary,
                                modifier = Modifier.size(13.dp)
                            )
                        } else if (isClosest) {
                            Icon(
                                imageVector = Lu.Heart,
                                contentDescription = L("Своя людина"),
                                tint = c.accent,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = row.chat.peerName,
                            fontFamily = display,
                            fontWeight = if (hasAttention) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = if (hasAttention) 16.sp else 15.sp,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (row.unread > 0) {
                            WaxSealBadge(count = row.unread, bg = c.accent, fg = c.textOut)
                        }
                    }

                    // If calm/read, show neat single-line ledger note right under the name
                    if (!hasAttention) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (row.lastFromMe == true) {
                                Icon(
                                    imageVector = if ((row.lastStatus ?: 0) >= 2) Lu.CheckCheck else Lu.Check,
                                    contentDescription = null,
                                    tint = if ((row.lastStatus ?: 0) >= 2) c.accent else c.secondary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = preview,
                                fontSize = 13.sp,
                                color = c.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = when {
                                typing -> L("друкує відповідь…")
                                online -> L("у мережі · чекає на вас")
                                row.chat.isGroup -> L("нові повідомлення у групі")
                                else -> L("написав(-ла) вам")
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (typing) c.accent else c.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Direct 1:1 call triggers on EVERY non-group conversation
                if (!row.chat.isGroup) {
                    Spacer(Modifier.width(6.dp))
                    DirectCallPair(
                        c = c,
                        emphasized = hasAttention,
                        onVideo = { onCall(true) },
                        onVoice = { onCall(false) }
                    )
                }
            }

            // Expanded literary quote block when someone wrote to you or is typing
            if (hasAttention) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg.copy(alpha = 0.72f))
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(28.dp)
                            .clip(CircleShape)
                            .background(if (typing) c.online else c.accent)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = preview,
                        fontFamily = display,
                        fontWeight = FontWeight.Medium,
                        fontStyle = if (typing) FontStyle.Italic else FontStyle.Normal,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = c.text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Lu.Reply,
                        contentDescription = L("Відповісти"),
                        tint = c.accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectCallPair(
    c: ChatColors,
    emphasized: Boolean,
    onVideo: () -> Unit,
    onVoice: () -> Unit,
) {
    val bg = if (emphasized) c.accent.copy(alpha = 0.13f) else c.bg.copy(alpha = 0.85f)
    val stroke = if (emphasized) c.accent.copy(alpha = 0.35f) else c.divider
    val tint = if (emphasized) c.accent else c.text.copy(alpha = 0.82f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, stroke, CircleShape)
                .dvClickable(pressed = 0.88f, onClick = onVideo),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Lu.Video,
                contentDescription = L("Відеодзвінок"),
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, stroke, CircleShape)
                .dvClickable(pressed = 0.88f, onClick = onVoice),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Lu.Phone,
                contentDescription = L("Дзвінок"),
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun WaxSealBadge(count: Int, bg: Color, fg: Color) {
    if (count <= 0) return
    Box(
        modifier = Modifier
            .height(19.dp)
            .widthIn(min = 19.dp)
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

@Composable
private fun StampIconButton(
    icon: ImageVector,
    contentDescription: String,
    bg: Color,
    border: Color,
    tint: Color,
    size: Dp = 38.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .dvClickable(pressed = 0.91f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun LedgerEmptyState(
    c: ChatColors,
    display: FontFamily,
    onStart: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(c.card)
            .border(1.dp, c.divider, RoundedCornerShape(24.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(c.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Lu.ShieldCheck,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = L("Перша сторінка для двох"),
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = 21.sp,
            color = c.text
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = L("Знайдіть найближчу людину за нікнеймом або поштою Google. Усі листи та дзвінки захищені наскрізним шифруванням."),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = c.secondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier
                .height(48.dp)
                .clip(CircleShape)
                .background(c.accent)
                .dvClickable(pressed = 0.95f, onClick = onStart)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Lu.UserPlus, null, tint = c.textOut, modifier = Modifier.size(18.dp))
            Text(
                text = L("Знайти свою людину"),
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp,
                color = c.textOut
            )
        }
    }
}

@Composable
private fun FilteredCalmState(
    c: ChatColors,
    display: FontFamily,
    mode: Int,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(c.card.copy(alpha = 0.65f))
            .border(1.dp, c.divider, RoundedCornerShape(20.dp))
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = if (mode == 1) Lu.CircleCheck else Lu.Sun,
            contentDescription = null,
            tint = c.accent,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (mode == 1) L("Ніхто не чекає відповіді") else L("Зараз тихо"),
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = c.text
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (mode == 1) L("Усі важливі листи прочитані.") else L("Поверніться до всіх розмов або напишіть першими."),
            fontSize = 13.sp,
            color = c.secondary
        )
        Spacer(Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .height(36.dp)
                .clip(CircleShape)
                .border(1.dp, c.accent, CircleShape)
                .dvClickable(pressed = 0.95f, onClick = onReset)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = L("Показати всі нитки"),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.accent
            )
        }
    }
}

/**
 * Grounded Architectural Index Desk at the bottom edge of the screen (NOT a floating pill dock).
 * Looks like bound index tabs at the foot of a physical notebook with a tactile brass compose stamp.
 */
@Composable
private fun LedgerBottomDesk(
    modifier: Modifier = Modifier,
    c: ChatColors,
    display: FontFamily,
    unreadTotal: Int,
    onCalls: () -> Unit,
    onNotes: () -> Unit,
    onSearch: () -> Unit,
    onMe: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Soft paper fade above the desk edge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(c.bg.copy(alpha = 0f), c.bg)
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.card)
                .drawBehind {
                    drawLine(
                        color = c.divider,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DeskLedgerTab(
                    modifier = Modifier.weight(1f),
                    icon = Lu.MessageCircle,
                    label = L("Нитки"),
                    active = true,
                    badge = unreadTotal,
                    c = c,
                    display = display,
                    onClick = {}
                )
                DeskLedgerTab(
                    modifier = Modifier.weight(1f),
                    icon = Lu.Phone,
                    label = L("Дзвінки"),
                    active = false,
                    badge = 0,
                    c = c,
                    display = display,
                    onClick = onCalls
                )
                // Center tactile terracotta wax-stamp button for writing / finding people
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.accent)
                        .dvClickable(pressed = 0.92f, onClick = onSearch)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Lu.SquarePen,
                            contentDescription = L("Написати"),
                            tint = c.textOut,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = L("Лист"),
                            fontFamily = display,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = c.textOut
                        )
                    }
                }
                DeskLedgerTab(
                    modifier = Modifier.weight(1f),
                    icon = Lu.NotebookPen,
                    label = L("Нотатки"),
                    active = false,
                    badge = 0,
                    c = c,
                    display = display,
                    onClick = onNotes
                )
                DeskLedgerTab(
                    modifier = Modifier.weight(1f),
                    icon = Lu.User,
                    label = L("Профіль"),
                    active = false,
                    badge = 0,
                    c = c,
                    display = display,
                    onClick = onMe
                )
            }
        }
    }
}

@Composable
private fun DeskLedgerTab(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    active: Boolean,
    badge: Int,
    c: ChatColors,
    display: FontFamily,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .dvClickable(pressed = 0.92f, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top active bookmark bar
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(2.5.dp)
                .clip(CircleShape)
                .background(if (active) c.accent else Color.Transparent)
        )
        Spacer(Modifier.height(4.dp))
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) c.text else c.secondary,
                modifier = Modifier.size(19.dp)
            )
            if (badge > 0) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(c.accent)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontFamily = display,
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) c.text else c.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Conversation screen top bar matching the «Нить» Warm Ledger stationery aesthetic.
 * Opaque linen header with soft bottom gradient skirt, tactile back stamp, editorial title,
 * encrypted status line, and copper-ringed call triggers.
 */
@Composable
internal fun GeminiChatHead(
    name: String,
    photo: String?,
    seed: String,
    isGroup: Boolean,
    status: @Composable () -> Unit,
    onBack: () -> Unit,
    onCall: (video: Boolean) -> Unit,
    onMore: () -> Unit,
    onTitleTap: () -> Unit,
) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to c.header,
                    0.86f to c.header.copy(alpha = 0.97f),
                    1f to c.header.copy(alpha = 0f)
                )
            )
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .border(1.dp, c.divider, RoundedCornerShape(20.dp))
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StampIconButton(
                icon = Lu.ArrowLeft,
                contentDescription = L("Назад"),
                bg = c.bg,
                border = c.divider,
                tint = c.text,
                size = 38.dp,
                onClick = onBack
            )

            Spacer(Modifier.width(9.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .dvClickable(pressed = 0.97f, onClick = onTitleTap)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(
                    name = name,
                    photo = photo,
                    seed = seed,
                    size = 40.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        fontFamily = display,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = c.onHeader,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    CompositionLocalProvider(
                        LocalTextStyle provides LocalTextStyle.current.copy(
                            fontFamily = Onest,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.secondary
                        )
                    ) {
                        status()
                    }
                }
            }

            if (!isGroup) {
                Spacer(Modifier.width(6.dp))
                DirectCallPair(
                    c = c,
                    emphasized = true,
                    onVideo = { onCall(true) },
                    onVoice = { onCall(false) }
                )
            }

            Spacer(Modifier.width(4.dp))

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .dvClickable(pressed = 0.9f, onClick = onMore),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Lu.EllipsisVertical,
                    contentDescription = L("Ще"),
                    tint = c.secondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun seedOf(r: ChatRow): String = if (r.chat.isGroup) r.chat.chatId else r.chat.peerUid

private fun shortName(r: ChatRow): String =
    if (r.chat.isGroup) r.chat.peerName else r.chat.peerName.substringBefore(' ').ifBlank { r.chat.peerName }

private fun ledgerDateLabel(): String {
    val loc = java.util.Locale("uk", "UA")
    return java.text.SimpleDateFormat("EEEE · d MMMM", loc)
        .format(java.util.Date())
        .replaceFirstChar { it.titlecase(loc) }
}
