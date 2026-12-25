package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Blocks
import ua.dvoie.chat.data.ChatRow
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo

/**
 * «Простий вигляд» (25.12.2026): для мами чи дідуся. Головний екран — великі картки людей із двома кнопками «Подзвонити» й «Відео», більший текст у чаті, нічого зайвого внизу й у шапці.
 * Порадити його можна просто в чаті: повідомлення з карткою «Увімкнути» — натискає сама людина, здалеку нічого не міняється. Їде текстом із позначкою в `lp` ({"set":"simple"}),
 * тож стара версія бачить зрозуміле пояснення.
 */
internal object Simple {
    const val TEXT_SCALE = 1.3f
    val json: String get() = JSONObject().put("set", "simple").toString()
    fun of(m: Msg) = m.type == "text" && m.preview?.contains("\"set\"") == true && runCatching { JSONObject(m.preview).optString("set") == "simple" }.getOrDefault(false)
    fun text() = "🪄 " + L("Спробуйте простий вигляд: великі картки людей, великі кнопки й більший текст.") + "\n" + L("Увімкнути: Налаштування → «Простий вигляд».")
    /** Текст у чаті більшає разом із виглядом і вертається, яким був. */
    fun set(on: Boolean) { if (Prefs.simple.value == on) return; Metrics.count(if (on) "simple_on" else "simple_off"); Prefs.setSimple(on) }
}

@Composable
internal fun SimpleHome(nav: NavController, rows: List<ChatRow>, loaded: Boolean, onInvite: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    AuroraBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Мої люди"), color = c.text, fontFamily = LocalDisplayFont.current, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.size(54.dp).clip(CircleShape).clickable(role = Role.Button) { Haptic.tick(view); nav.navigate("settings") }, contentAlignment = Alignment.Center) { Icon(Lu.Settings, L("Налаштування"), tint = c.text, modifier = Modifier.size(26.dp)) }
            }
            MiniPlayer { nav.navigate("chat/$it") }
            if (rows.isNotEmpty()) NotifOffCard()
            if (loaded) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(rows, key = { it.chat.chatId }) { r -> PersonCard(r, Modifier.animateItem(), onOpen = { nav.navigate("chat/${r.chat.chatId}") }) { video -> Haptic.confirm(view); CallSoon.wanted = r.chat.chatId to video; nav.navigate("chat/${r.chat.chatId}") } }
                item { Spacer(Modifier.height(4.dp)); BigAction(Lu.UserPlus, L("Додати людину"), main = rows.isEmpty()) { onInvite() }; Spacer(Modifier.navigationBarsPadding()) }
            }
        }
    }
}

@Composable
private fun PersonCard(r: ChatRow, modifier: Modifier, onOpen: () -> Unit, onCall: (Boolean) -> Unit) {
    val c = LocalChat.current; val ch = r.chat; val group = ch.isGroup
    val last = when {
        r.unread > 0 -> plural(r.unread.toLong(), L("нове повідомлення"), L("нові повідомлення"), L("нових повідомлень"))
        (r.lastOpenAt ?: 0L) > System.currentTimeMillis() -> L("📦 Капсула часу")
        else -> typeLabel(r.lastType, r.lastText, r.lastFromMe == true, r.lastFile) ?: r.lastText?.let { RichText.plain(it).replace('\n', ' ') } ?: L("Натисніть, щоб написати")
    }
    Column(modifier.fillMaxWidth().glass(Rd.l, strong = true, depth = 10.dp).springClick(Rd.l) { onOpen() }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(ch.peerName, ch.peerPhoto, if (group) ch.chatId else ch.peerUid, 78.dp, online = !group && Repo.presence.at(ch.peerUid)?.online == true)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.peerName, color = c.text, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                if (r.unread > 0) Text(last, color = c.onAccent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(c.accent).padding(horizontal = 13.dp, vertical = 5.dp))
                else Text(last, color = c.secondary, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!group && !Blocks.isBlocked(ch.peerUid)) Row(Modifier.fillMaxWidth().padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Big(Lu.Phone, L("Подзвонити"), L("Подзвонити: {0}", ch.peerName), true, Modifier.weight(1.35f)) { onCall(false) }
            Big(Lu.Video, L("Відео"), L("Відеодзвінок: {0}", ch.peerName), false, Modifier.weight(1f)) { onCall(true) }
        }
    }
}

@Composable
private fun Big(icon: ImageVector, text: String, say: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(modifier.clip(Rd.m).then(if (main) Modifier.background(c.brand) else Modifier.background(c.text.copy(alpha = .09f))).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = say }.heightIn(min = 58.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        val ink = if (main) androidx.compose.ui.graphics.Color.White else c.text
        Icon(icon, null, tint = ink, modifier = Modifier.size(23.dp)); Spacer(Modifier.width(9.dp)); FitText(text, 18f, 13f, 1.25f, androidx.compose.material3.LocalTextStyle.current.copy(color = ink, fontWeight = FontWeight.SemiBold))
    }
}

/** Налаштування → «Простий вигляд»: увімкнути собі або порадити близькій людині. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SimpleSheet(onDismiss: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; val on = Prefs.simple.value; var who by rememberSaveable { mutableStateOf(false) }
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(L("Простий вигляд"), color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(L("Для мами, тата чи дідуся: замість списку — великі картки людей із кнопками «Подзвонити» й «Відео», більший текст, нічого зайвого."), color = c.secondary, fontSize = 15.sp, lineHeight = 21.sp)
            BigAction(if (on) Lu.LayoutGrid else Lu.Smile, if (on) L("Повернути звичайний вигляд") else L("Увімкнути на цьому телефоні"), main = !on) { Haptic.confirm(view); Simple.set(!on); onDismiss() }
            BigAction(Lu.SendHorizontal, L("Порадити близькій людині"), main = false) { who = true }
            Text(L("Людина отримає повідомлення з кнопкою «Увімкнути». Без її дотику нічого не зміниться."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
    if (who) ChatsDialog(L("Кому порадити?"), "", onDismiss = { who = false }) { ids -> who = false; ids.forEach { Repo.sendText(it, Simple.text(), null, preview = Simple.json, mode = false) }; Metrics.count("simple_advice"); Haptic.confirm(view); onDismiss() }
}

/** Порада в чаті: кнопка вмикає простий вигляд на цьому телефоні. */
@Composable
internal fun SimpleCard(out: Boolean) {
    if (out) return; val c = LocalChat.current; val view = LocalView.current; var ask by remember { mutableStateOf(false) }; val on = Prefs.simple.value
    Box(Modifier.padding(top = 9.dp, bottom = 4.dp).width(264.dp)) { BigAction(Lu.Smile, if (on) L("Простий вигляд увімкнено") else L("Увімкнути"), main = !on, enabled = !on) { ask = true } }
    if (ask) GlassDialog(onDismissRequest = { ask = false }, title = { Text(L("Увімкнути простий вигляд?")) }, text = { Text(L("Головний екран стане простішим: великі картки людей і кнопки дзвінка. Повернути як було — у налаштуваннях."), color = c.secondary) },
        confirmButton = { TextButton({ ask = false; Haptic.confirm(view); Simple.set(true) }) { Text(L("Увімкнути")) } }, dismissButton = { TextButton({ ask = false }) { Text(L("Не зараз")) } })
}
