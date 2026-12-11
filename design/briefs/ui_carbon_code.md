You are a world-class Android product designer AND senior Jetpack Compose engineer.
Design and IMPLEMENT (real, compiling Kotlin code) a completely new interface style for **Dvoie** — a private, end-to-end encrypted
Android messenger "for two": couples, family, the closest people. I will plug your code into the real app, so it must compile
against the APIs below with zero invented dependencies.

## Owner's taste
REJECTED (never do): Telegram/WhatsApp lookalike; glassmorphism + neon glow ("old"); bento grids / square tiles on home ("garbage");
empty decorative cards; full-bleed photos dimmed into mud.
ALSO REJECTED AS "BANAL" (another model already produced exactly this — do NOT repeat it): a big "your person" hero card with a
"Відповісти" pill + video + call buttons on top of an ordinary avatar/name/preview list, true-black background + ONE neon accent
(yellow/coral/blue), a floating pill dock with search + 3 icons. Re-colouring the standard list is not a new interface.
The ONLY thing to keep: video + voice call buttons reachable on every 1:1 chat (not groups) right from the home screen.
GOAL: a genuinely new interaction & visual concept for a private messenger for the closest people — think what nobody has shipped:
new spatial layout, new way to show "who wrote / who is waiting for me", new typography system, motion, rhythm, materials.
Bold but usable every day with one hand and real data (long names, photos, groups, 30+ chats, 0 chats).
Start your answer with the concept name and 3 sentences why it is not banal, then the code.
All UI text is Ukrainian and MUST go through `L("…")` (Ukrainian string is the key; placeholders `L("Чат з {0}", name)`).

## Deliverable — exactly two ```kotlin code blocks
### Block 1: complete file `ui/GeminiUi.kt` (package `ua.dvoie.chat.ui`) with:
1. `@Composable internal fun GeminiHome(nav: NavController, rows: List<ChatRow>, isTyping: (String) -> Boolean, isOnline: (String) -> Boolean, onMe: () -> Unit, onAi: () -> Unit, call: (chatId: String, video: Boolean) -> Unit)`
   — the whole home screen (replaces the chat list): header, the "your person" highlight, the chat list, bottom navigation
   (chats are here; calls tab: `Home.tab.intValue = 1`; notes: `nav.navigate("notes")`; me/profile: `onMe()`; search / new chat:
   `nav.navigate("search")`; AI: `onAi()`; open chat: `nav.navigate("chat/${chatId}")`). Must handle 0 chats, 1 chat, groups
   (`r.chat.isGroup` — no call buttons for groups), long names, unread counts, typing state, edge-to-edge (statusBarsPadding/navigationBarsPadding).
2. `@Composable internal fun GeminiChatHead(name: String, photo: String?, seed: String, isGroup: Boolean, status: @Composable () -> Unit, onBack: () -> Unit, onCall: (video: Boolean) -> Unit, onMore: () -> Unit, onTitleTap: () -> Unit)`
   — the top bar of a conversation screen (it sits on top of the message list; include statusBarsPadding and an opaque/fading background).
3. Any private helpers you need. Use ONLY: Compose foundation/material3/ui, coil `AsyncImage` (already used), and the project APIs below.
### Block 2: a `private val gemini = ChatColors(...)` definition for `Skins.kt` (same shape as the `people` example below, with
`layout = Layout.GEMINI`), plus ONE line `Skin("gemini", L("…name…"), L("…short description…"), gemini, { null }, "LauncherAurora", false, listOf(<2 swatch colors>), { SkinFonts.X })`
choosing the display font from: SkinFonts.Geologica, SkinFonts.Unbounded, SkinFonts.Manrope (or `Onest`, the default body font).
The chosen display font is available inside composables as `LocalDisplayFont.current`.

## Project APIs you may use (exact signatures)
- Colors: `val c = LocalChat.current` → ChatColors fields: dark, header, onHeader, bg, wallpaper, bubbleOut, outGradient, bubbleIn, text, textOut, metaOut,
  metaIn, accent, accent2, accentOut, secondary, divider, list, card, inputBar, chip, online, look; `c.outBrush` (Brush).
- `@Composable fun Avatar(name: String, photo: String?, seed: String, size: Dp, modifier: Modifier = Modifier, online: Boolean = false)`
- `internal fun avatarGradient(seed: String): List<Color>` (2 colours per person); `fun initials(name: String): String`
- `internal fun rowPreview(r: ChatRow, typing: Boolean): String` (last message preview, already localized)
- `fun listTime(ts: Long): String`, `fun timeOf(ts: Long): String`, `fun lastSeenText(online: Boolean, lastSeen: Long): String`
- `fun Modifier.dvClickable(enabled: Boolean = true, pressed: Float = 0.97f, haptic: Boolean = true, onClick: () -> Unit): Modifier` (springy press + haptic)
- `@Composable fun AiSpark(modifier: Modifier)` (the AI sparkle icon)
- Icons: `Lu.<Name>` (ImageVector), available: PlayFill PauseFill AlarmClock ArrowLeft AtSign BellOff BellRing Bell Bookmark Brush Bug Calculator CalendarSearch Calendar Camera CheckCheck Check ChevronDown ChevronLeft ChevronRight ChevronUp CircleAlert CircleCheck Clock Copy Crop Delete Download EllipsisVertical Ellipsis Eraser EyeOff File Fingerprint Flame Forward GamepadTwo Gift Grid3x3 LayoutGrid HardDrive Heart History HousePlus ImagePlus Image Images Info KeyRound Keyboard Link ListChecks LocateFixed Lock LogOut MapPin Menu MessageCircle MicOff Mic Moon MusicTwo Navigation NotebookPen Palette Paperclip Pause Pencil PhoneCall PhoneIncoming PhoneMissed PhoneOff PhoneOutgoing Phone Pin Users UserPlus UserMinus Crown Tag PinOff Plus RadioTower Radio RefreshCw Reply RotateCw Search SendHorizontal Settings ShieldCheck ShoppingCart SignalLow Siren Smartphone Smile SquareCheck SquarePen Square Star StickyNote Sun SwitchCamera Timer TrashTwo TriangleAlert Type UndoTwo User Vibrate VideoOff Video VolumeTwo VolumeX WifiOff X ZapOff Zap
- `object Home { val tab: MutableIntState }`; `fun L(key: String, vararg args: Any?): String`; `LocalDisplayFont.current: FontFamily`; `Onest: FontFamily`
- Data: `data class ChatRow(chat: Chat, lastText: String?, lastType: String?, lastTs: Long?, lastFromMe: Boolean?, lastStatus: Int?, lastFile: String?, lastOpenAt: Long?, lastSender: String?, unread: Int)`;
  `Chat(chatId, peerUid, peerName, peerUsername, peerPhoto: String?, …)` with `val isGroup: Boolean`; seed for Avatar = `if (r.chat.isGroup) r.chat.chatId else r.chat.peerUid`.
- `ua.dvoie.chat.data.Repo.me.value` → my profile (`name`, `photo`), `ua.dvoie.chat.data.Repo.uid`.

## Reference: an existing, compiling file in the same package (copy its import style and API usage; do NOT copy its look)
```kotlin
package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Shared

/**
 * Головна в стилях з власною будовою (06.12.2026, полотно «Dvoie — новий підхід до інтерфейсу»):
 * «Люди» — живі картки людей; «Під пальцем» — список і керування внизу; «Моменти» — плитки ваших стосунків.
 * Вкладка «Дзвінки» в усіх трьох — звична (ChatListScreen з tab = 1).
 */
@Composable
internal fun LayoutHome(
    nav: NavController, rows: List<ChatRow>,
    isTyping: (String) -> Boolean, isOnline: (String) -> Boolean,
    onMe: () -> Unit, onAi: () -> Unit,
) {
    val caller = rememberCaller(rows)
    when (LocalChat.current.layout) {
        Layout.PEOPLE -> PeopleHome(nav, rows, isTyping, isOnline, onMe, caller)
        Layout.THUMB -> ThumbHome(nav, rows, isTyping, isOnline, onAi, caller)
        Layout.MOMENTS -> MomentsHome(nav, rows, isTyping, isOnline, onMe, caller)
        Layout.CLASSIC -> {}
    }
}

/** Дзвінок з головної: дозволи — і одразу дзвонимо (як у вкладці «Дзвінки»). */
@Composable
private fun rememberCaller(rows: List<ChatRow>): (String, Boolean) -> Unit {
    val ctx = LocalContext.current
    val chats = remember(rows) { rows.associateBy { it.chat.chatId } }
    var pending by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val perms = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val p = pending
        if (p != null && res.values.all { it }) chats[p.first]?.let { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, p.first, it.chat.peerUid, p.second) }
    }
    return { chatId, video ->
        chats[chatId]?.chat?.peerUid?.let { peer ->
            val need = buildList { add(android.Manifest.permission.RECORD_AUDIO); if (video) add(android.Manifest.permission.CAMERA) }
                .filter { androidx.core.content.ContextCompat.checkSelfPermission(ctx, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
            pending = chatId to video
            if (need.isEmpty()) ua.dvoie.chat.call.CallManager.startOutgoing(ctx, chatId, peer, video) else perms.launch(need.toTypedArray())
        }
    }
}

private fun todayTitle(): String {
    val loc = java.util.Locale(ua.dvoie.chat.I18n.lang)
    return java.text.SimpleDateFormat("EEEE, d MMMM", loc).format(java.util.Date()).replaceFirstChar { it.titlecase(loc) }
}

/** Ім'я без прізвища — для заголовків карток. */
private fun firstName(r: ChatRow) = if (r.chat.isGroup) r.chat.peerName else r.chat.peerName.substringBefore(' ')

private fun seedOf(r: ChatRow) = if (r.chat.isGroup) r.chat.chatId else r.chat.peerUid

@Composable
private fun Badge(n: Int, bg: Color, fg: Color) {
    if (n <= 0) return
    Box(Modifier.height(22.dp).widthIn(min = 22.dp).clip(CircleShape).background(bg).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(if (n > 99) "99+" else n.toString(), color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Дзвінки просто з рядка чату — відео й голосовий (у групах — ні: там лічильник і час, як і було). */
@Composable
private fun RowTail(r: ChatRow, call: (String, Boolean) -> Unit, bg: Color, fg: Color, badgeBg: Color, badgeFg: Color, timeColor: Color) {
    if (r.chat.isGroup) {
        if (r.unread > 0) Badge(r.unread, badgeBg, badgeFg) else Text(listTimeLabel(r), fontSize = 12.sp, color = timeColor)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (r.unread > 0) Badge(r.unread, badgeBg, badgeFg)
        RoundIcon(Lu.Video, L("Відеодзвінок"), bg, fg, 38) { call(r.chat.chatId, true) }
        RoundIcon(Lu.Phone, L("Дзвінок"), bg, fg, 38) { call(r.chat.chatId, false) }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, bg: Color, tint: Color, size: Int = 48, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg).dvClickable(pressed = 0.9f, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size((size * 0.4f).dp))
    }
}

@Composable
private fun HomeEmpty(nav: NavController) {
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyArt(Lu.MessageCircle, L("Почнімо розмову"),
            L("Знайдіть людину за нікнеймом або поштою Google — і пишіть: ваші повідомлення прочитають лише ті, кому ви пишете."))
    }
}

// =====================================================================
//  «Люди»
// =====================================================================

@Composable
private fun PeopleHome(
    nav: NavController, rows: List<ChatRow>, isTyping: (String) -> Boolean, isOnline: (String) -> Boolean,
    onMe: () -> Unit, call: (String, Boolean) -> Unit,
) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    val hero = remember(rows) { rows.firstOrNull { !it.chat.isGroup } ?: rows.firstOrNull() }
    val rest = remember(rows, hero) { rows.filter { it !== hero } }
    var sections by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp,
                bottom = 110.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "head") {
                // без великого заголовка: перша — сама людина; згори лише дата й тихе «що зараз»
                val writer = rows.firstOrNull { isTyping(it.chat.chatId) }
                val fresh = rows.sumOf { it.unread }
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(todayTitle(), color = c.secondary, fontSize = 13.5.sp)
                    Text("  ·  ", color = c.secondary.copy(alpha = 0.5f), fontSize = 13.5.sp)
                    Text(when { writer != null -> L("{0} пише вам", firstName(writer)); fresh > 0 -> L("нових: {0}", fresh); else -> L("усе прочитано") },
                        color = if (writer != null || fresh > 0) c.accent else c.secondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    val me = ua.dvoie.chat.data.Repo.me.value
                    Box(Modifier.clip(CircleShape).clickable(onClick = onMe)) {
                        Avatar(me?.name ?: L("Я"), me?.photo, ua.dvoie.chat.data.Repo.uid ?: "me", 38.dp)
                    }
                }
            }
            if (rows.isEmpty()) item(key = "empty") { HomeEmpty(nav) }
            hero?.let { h -> item(key = "hero:" + h.chat.chatId) { PeopleHero(h, isTyping(h.chat.chatId), isOnline(h.chat.peerUid), nav, call) } }
            // решта людей — рядками-картками (квадратні плитки власнику не подобаються: великі й порожні)
            items(rest, key = { "row:" + it.chat.chatId }) { r ->
                PeopleRow(r, isTyping(r.chat.chatId), call) { nav.navigate("chat/${r.chat.chatId}") }
            }
            // людей мало — замість порожнечі запрошення додати ще когось
            if (rows.isNotEmpty() && rest.size < 5) item(key = "invite") {
                Row(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(24.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                    .dvClickable(pressed = 0.98f) { nav.navigate("search") }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Lu.Plus, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(L("Додати людину"), fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.text)
                        Text(L("За нікнеймом або поштою Google"), fontSize = 13.sp, color = c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // Нижній ряд: пошук, розділи, нова розмова — замість панелі вкладок; під ним картки згасають у фон
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(c.bg.copy(alpha = 0f), c.bg.copy(alpha = 0.92f), c.bg))))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.animation.AnimatedVisibility(sections) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    @Composable fun Sec(icon: androidx.compose.ui.graphics.vector.ImageVector, t: String, go: () -> Unit) {
                        Column(Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xF0202024))
                            .dvClickable(pressed = 0.94f) { sections = false; go() }, horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(5.dp))
                            Text(t, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Sec(Lu.Phone, L("Дзвінки")) { Home.tab.intValue = 1 }
                    Sec(Lu.NotebookPen, L("Нотатки")) { nav.navigate("notes") }
                    Sec(Lu.Settings, L("Налаштування")) { nav.navigate("settings") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).height(56.dp).clip(CircleShape).background(Color(0xEB18181B)).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                    .dvClickable(pressed = 0.97f) { nav.navigate("search") }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lu.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(L("Знайти людину чи слово"), color = c.secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(56.dp).clip(CircleShape).background(if (sections) c.text else Color(0xEB18181B)).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                    .dvClickable(pressed = 0.9f) { sections = !sections }, contentAlignment = Alignment.Center) {
                    Icon(if (sections) Lu.X else Lu.LayoutGrid, L("Розділи"), tint = if (sections) c.bg else c.text, modifier = Modifier.size(20.dp))
                }
                RoundIcon(Lu.Plus, L("Новий чат"), c.bubbleOut, c.textOut, 56) { nav.navigate("search") }
            }
        }
    }
}

@Composable
private fun PeopleHero(r: ChatRow, typing: Boolean, online: Boolean, nav: NavController, call: (String, Boolean) -> Unit) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    val g = avatarGradient(seedOf(r))
    val open = { nav.navigate("chat/${r.chat.chatId}") }
    val shape = RoundedCornerShape(32.dp)
    Box(Modifier.fillMaxWidth().height(318.dp).clip(shape)
        .background(Brush.radialGradient(
            0f to lerp(g.last(), Color.Black, 0.35f), 0.4f to lerp(g.first(), Color.Black, 0.72f), 1f to Color(0xFF120A0D),
            center = androidx.compose.ui.geometry.Offset(900f, 0f), radius = 1100f))
        .dvClickable(pressed = 0.98f, onClick = open)) {
        // тло — колір людини й велика літера ледь видно (фото на всю картку на справжніх знімках виходить брудною плямою)
        Text(initials(r.chat.peerName).take(1), fontFamily = display, fontWeight = FontWeight.Bold, fontSize = 260.sp, lineHeight = 260.sp,
            color = lerp(g.first(), Color.White, 0.6f).copy(alpha = 0.08f), modifier = Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = (-46).dp))
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(if (online) c.online else Color.White.copy(alpha = 0.12f)).padding(3.dp)
                    .clip(CircleShape).background(Color(0xFF120A0D)).padding(2.dp)) {
                    Avatar(r.chat.peerName, r.chat.peerPhoto, seedOf(r), 42.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.chat.peerName, fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (typing || online) Text(if (typing) L("друкує…") else L("у мережі"), fontSize = 12.5.sp, color = c.online)
                    else if (r.chat.isGroup) Text(L("Група"), fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.6f))
                }
                Badge(r.unread, c.bubbleOut, c.textOut)
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.lastTs?.let { Text(listTime(it) + if (r.unread > 0) " · " + L("нових: {0}", r.unread) else "", fontSize = 12.sp, color = Color.White.copy(alpha = 0.66f)) }
                    Text((if (r.lastFromMe == true) L("Ви: ") else "") + rowPreview(r, typing), fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 23.sp,
                        lineHeight = 29.sp, letterSpacing = (-0.3).sp, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(Color(0xFFF4F1EE)).dvClickable(pressed = 0.96f, onClick = open)
                        .padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                        Text(L("Відповісти"), color = Color(0xFF1A0B10), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    if (!r.chat.isGroup) {
                        RoundIcon(Lu.Video, L("Відеодзвінок"), Color.White.copy(alpha = 0.14f), Color.White) { call(r.chat.chatId, true) }
                        RoundIcon(Lu.Phone, L("Дзвінок"), Color.White.copy(alpha = 0.14f), Color.White) { call(r.chat.chatId, false) }
                    }
                }
            }
        }
    }
}

private fun listTimeLabel(r: ChatRow) = r.lastTs?.let { listTime(it) } ?: ""

@Composable
private fun PeopleRow(r: ChatRow, typing: Boolean, call: (String, Boolean) -> Unit, onClick: () -> Unit) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    Row(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(24.dp)).background(c.card).dvClickable(pressed = 0.97f, onClick = onClick)
        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(r.chat.peerName, r.chat.peerPhoto, seedOf(r), 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.chat.peerName, fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(rowPreview(r, typing), fontSize = 13.sp, color = if (typing) c.online else c.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        RowTail(r, call, Color.White.copy(alpha = 0.08f), c.text, c.bubbleOut, c.textOut, c.secondary)
    }
}

// =====================================================================
//  «Під пальцем»
// =====================================================================

@Composable
private fun ThumbHome(nav: NavController, rows: List<ChatRow>, isTyping: (String) -> Boolean, isOnline: (String) -> Boolean, onAi: () -> Unit, call: (String, Boolean) -> Unit) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    val writing = rows.firstOrNull { isTyping(it.chat.chatId) }
    val unread = rows.filter { it.unread > 0 }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // Верх — спокійний: що зараз відбувається, великим шрифтом; керувати тут нічим не треба
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("DVOIE", fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 2.sp, color = c.secondary)
            val head = androidx.compose.ui.text.buildAnnotatedString {
                when {
                    writing != null -> { append(L("{0} пише вам", firstName(writing)) + " "); pushStyle(androidx.compose.ui.text.SpanStyle(color = c.accent)); append(L("зараз")); pop() }
                    unread.isNotEmpty() -> { append(L("Нових повідомлень:") + " "); pushStyle(androidx.compose.ui.text.SpanStyle(color = c.accent)); append(unread.sumOf { it.unread }.toString()); pop() }
                    else -> { append(L("Усе прочитано.") + " "); pushStyle(androidx.compose.ui.text.SpanStyle(color = c.accent)); append(L("Тиша")); pop() }
                }
            }
            Text(head, fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-0.6).sp, color = c.text)
            if (unread.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                unread.take(2).forEach { r ->
                    Box(Modifier.height(32.dp).clip(CircleShape).border(1.dp, Color(0xFF2A2A28), CircleShape)
                        .dvClickable(pressed = 0.95f) { nav.navigate("chat/${r.chat.chatId}") }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(firstName(r) + " · " + L("нових: {0}", r.unread), fontSize = 13.sp, color = Color(0xFFBDBDB8), maxLines = 1)
                    }
                }
            }
        }
        // Список — внизу, ближче до пальця; найсвіжіші — найнижче
        LazyColumn(Modifier.weight(1f).fillMaxWidth()
            // верхні рядки м'яко згасають під заголовком, а не обрізаються
            .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
            .drawWithContent { drawContent(); drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn) },
            reverseLayout = true,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (rows.isEmpty()) item { HomeEmpty(nav) }
            items(rows, key = { it.chat.chatId }) { r ->
                val t = isTyping(r.chat.chatId)
                Row(Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(22.dp)).background(if (r.unread > 0 || t) Color(0xFF111110) else Color.Transparent)
                    .dvClickable(pressed = 0.97f) { nav.navigate("chat/${r.chat.chatId}") }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(r.chat.peerName, r.chat.peerPhoto, seedOf(r), 46.dp, online = isOnline(r.chat.peerUid))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.chat.peerName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(rowPreview(r, t), fontSize = 13.5.sp, color = if (t) c.accent else Color(0xFF8E8E89), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    RowTail(r, call, Color(0xFF1C1C1A), c.text, c.accent, Color.Black, Color(0xFF6F6F6A))
                }
            }
        }
        // Пульт: пошук, нова розмова, розділи — усе під великим пальцем
        Column(Modifier.fillMaxWidth().background(Color.Black).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(56.dp).clip(CircleShape).background(Color(0xFF161615)).dvClickable(pressed = 0.97f) { nav.navigate("search") }
                    .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lu.Search, null, tint = Color(0xFF8E8E89), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(L("Пошук"), color = Color(0xFF8E8E89), fontSize = 16.sp)
                }
                Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0xFF161615)).dvClickable(pressed = 0.9f, onClick = onAi), contentAlignment = Alignment.Center) {
                    AiSpark(Modifier.size(22.dp))
                }
                RoundIcon(Lu.Plus, L("Новий чат"), c.accent, Color.Black, 56) { nav.navigate("search") }
            }
            Row(Modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(Color(0xFF0E0E0D)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable fun Seg(t: String, on: Boolean, go: () -> Unit) {
                    Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (on) Color(0xFFF2F2F0) else Color.Transparent)
                        .dvClickable(pressed = 0.95f, onClick = go), contentAlignment = Alignment.Center) {
                        Text(t, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) Color.Black else Color(0xFF8E8E89))
                    }
                }
                Seg(L("Чати"), true) {}
                Seg(L("Дзвінки"), false) { Home.tab.intValue = 1 }
                Seg(L("Нотатки"), false) { nav.navigate("notes") }
                Seg(L("Я"), false) { nav.navigate("settings") }
            }
        }
    }
}

// =====================================================================
//  «Моменти»
// =====================================================================

private val Lavender = Color(0xFFC9BDFF)
private val Peach = Color(0xFFFFC9A8)
private val Mint = Color(0xFFA8EBCF)

@Composable
private fun MomentsHome(nav: NavController, rows: List<ChatRow>, isTyping: (String) -> Boolean, isOnline: (String) -> Boolean, onMe: () -> Unit, call: (String, Boolean) -> Unit) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    // власник: «просто список чатів» — без плиток, великої картки й смужок; усі розмови рядками
    val others = rows
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp,
            bottom = 100.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when (hour) { in 5..11 -> L("Доброго ранку"); in 12..17 -> L("Добрий день"); else -> L("Добрий вечір") },
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.secondary)
                        Text(L("Сьогодні"), fontFamily = display, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, letterSpacing = (-0.8).sp, color = c.text)
                    }
                    RoundIcon(Lu.Search, L("Пошук"), Color(0xFF1A1A21), c.text, 44) { nav.navigate("search") }
                }
            }
            if (rows.isEmpty()) item(key = "empty") { HomeEmpty(nav) }
            // розмови — рядками-картками, унизу — «Нова розмова»
            items(others, key = { "o" + it.chat.chatId }) { r ->
                val typing = isTyping(r.chat.chatId)
                Row(Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF16161C))
                    .dvClickable(pressed = 0.97f) { nav.navigate("chat/${r.chat.chatId}") }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(r.chat.peerName, r.chat.peerPhoto, seedOf(r), 44.dp, online = isOnline(r.chat.peerUid))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.chat.peerName, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(rowPreview(r, typing), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (typing) Mint else c.secondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    RowTail(r, call, Color(0xFF22222B), c.text, Peach, Color(0xFF2E1606), c.secondary)
                }
            }
            if (rows.isNotEmpty()) item(key = "new") {
                Row(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(22.dp)).border(1.5.dp, Color(0xFF2A2A34), RoundedCornerShape(22.dp))
                    .dvClickable(pressed = 0.97f) { nav.navigate("search") }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Lu.Plus, null, tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(L("Нова розмова"), fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = c.text)
                }
            }
        }
        // Плаваюча панель: Сьогодні · Дзвінки · Нотатки · Я; під нею список згасає у фон
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(c.bg.copy(alpha = 0f), c.bg.copy(alpha = 0.92f), c.bg))))
        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp).clip(RoundedCornerShape(30.dp))
            .background(Color(0xFF1A1A21)).border(1.dp, Color(0xFF262630), RoundedCornerShape(30.dp)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            @Composable fun Nav(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, go: () -> Unit) {
                Box(Modifier.width(56.dp).height(46.dp).clip(CircleShape).background(if (on) c.text else Color.Transparent).dvClickable(pressed = 0.92f, onClick = go),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, label, tint = if (on) c.bg else c.secondary, modifier = Modifier.size(20.dp))
                }
            }
            Nav(Lu.LayoutGrid, L("Сьогодні"), true) {}
            Nav(Lu.Phone, L("Дзвінки"), false) { Home.tab.intValue = 1 }
            Nav(Lu.NotebookPen, L("Нотатки"), false) { nav.navigate("notes") }
            Nav(Lu.User, L("Я"), false) { onMe() }
        }
    }
}

// ---------------- Шапки другорядних екранів у нових розкладках ----------------

/** Шапка екрана в «Людях» / «Моментах» (кругла «назад», дії праворуч, великий заголовок нижче)
 *  і в «Під пальцем» (лише великий заголовок згори; «назад» і дії — у пульті внизу, [ThumbDockBar]). */
@Composable
internal fun LayoutTopBar(lay: Layout, title: @Composable () -> Unit, onBack: (() -> Unit)?, actions: @Composable () -> Unit) {
    val c = LocalChat.current
    val display = LocalDisplayFont.current
    if (lay == Layout.THUMB) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 18.dp, top = 22.dp, bottom = 12.dp)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(
                fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, color = c.text, fontFamily = display)) { title() }
        }
        ThumbDockRegister(onBack, actions)
        return
    }
    val people = lay == Layout.PEOPLE
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) Box(Modifier.size(44.dp).clip(CircleShape).background(if (people) Color.White.copy(alpha = 0.08f) else c.inputBar)
                .dvClickable(pressed = 0.9f, onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Box(Modifier.padding(start = 4.dp, top = 6.dp, end = 8.dp)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(
                fontSize = if (people) 32.sp else 28.sp, lineHeight = if (people) 36.sp else 32.sp,
                fontWeight = if (people) FontWeight.Bold else FontWeight.ExtraBold, letterSpacing = (-0.8).sp, color = c.text, fontFamily = display)) { title() }
        }
    }
}

/** «Під пальцем»: що показати в нижньому пульті — «назад» і дії поточного (видимого) екрана. */
object ThumbDock {
    class Entry(val onBack: (() -> Unit)?, val actions: @Composable () -> Unit)
    val cur = mutableStateOf<Pair<Any, Entry>?>(null)
    /** Висота пульта — на стільки NavHost піднімається над ним. */
    val pad = mutableStateOf(0.dp)
}

@Composable
internal fun ThumbDockRegister(onBack: (() -> Unit)?, actions: @Composable () -> Unit) {
    val key = remember { Any() }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val st by owner.lifecycle.currentStateFlow.collectAsState()
    val resumed = st.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val entry = ThumbDock.Entry(onBack, actions)
    androidx.compose.runtime.SideEffect {
        if (resumed) ThumbDock.cur.value = key to entry
        else if (ThumbDock.cur.value?.first === key) ThumbDock.cur.value = null
    }
    androidx.compose.runtime.DisposableEffect(key) { onDispose { if (ThumbDock.cur.value?.first === key) ThumbDock.cur.value = null } }
}

/** Нижній пульт «Під пальцем» для другорядних екранів: велика «назад» кольору стилю, дії екрана праворуч. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ThumbDockBar(modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val e = ThumbDock.cur.value?.second
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val show = c.layout == Layout.THUMB && e != null && !WindowInsets.isImeVisible
    if (!show) { ThumbDock.pad.value = 0.dp; return }
    Box(modifier.fillMaxWidth().onSizeChanged { ThumbDock.pad.value = with(dens) { it.height.toDp() } }
        .background(c.bg).navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(34.dp)).background(c.card)
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(34.dp)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            e!!.onBack?.let { back ->
                Box(Modifier.size(52.dp).clip(CircleShape).background(c.accent).dvClickable(pressed = 0.9f, onClick = back), contentAlignment = Alignment.Center) {
                    Icon(Lu.ChevronLeft, L("Назад"), tint = c.textOut, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) { e.actions() }
            Spacer(Modifier.width(4.dp))
        }
    }
}

```

## Reference: an existing style definition in Skins.kt
```kotlin
    private val people = ChatColors(
        dark = true,
        header = Color(0xFF050506), onHeader = Color(0xFFF4F1EE),
        bg = Color(0xFF050506), wallpaper = listOf(Color(0xFF050506), Color(0xFF050506), Color(0xFF050506)),
        bubbleOut = Color(0xFFFF7A5C), outGradient = listOf(Color(0xFFFF7A5C), Color(0xFFFF7A5C)),
        bubbleIn = Color(0xFF141416),
        text = Color(0xFFF4F1EE), textOut = Color(0xFF1A0B06),
        metaOut = Color(0xB31A0B06), metaIn = Color(0xFFA39C97),
        accent = Color(0xFFFF8A70), accent2 = Color(0xFFFFB199), accentOut = Color(0xFF1A0B06),
        secondary = Color(0xFFA39C97), divider = Color(0xFF1C1C1F),
        list = Color(0xFF050506), card = Color(0xFF121214), inputBar = Color(0xFF18181B),
        chip = Color(0x14FFFFFF), online = Color(0xFF7FE3B0),
        look = Look(
            base = Color(0xFF050506), glassFill = Color(0x12FFFFFF), glassStrong = Color(0xF2141416),
            glassLine = Color(0x14FFFFFF), shadow = Color(0xCC000000),
            blobs = listOf(Color(0xFF7A3A4A), Color(0xFF3A1822), Color(0xFFFF7A5C)), blobAlpha = 0f,
            texture = Texture.NONE, animated = false, corner = 22f, layout = Layout.PEOPLE,
        ),
    )

```
Write the best, most beautiful, production-quality code you can. No TODOs, no placeholders, everything compiles.
