package ua.dvoie.chat.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.SaveToPhone
import ua.dvoie.chat.media.ShareOut

/** Вибір кількох повідомлень поза чатом (медіа в профілі, «Непрослухані»): довгий дотик — вибрати, далі звичайний додає й знімає. */
class MsgPick {
    val ids = mutableStateListOf<String>()
    val on get() = ids.isNotEmpty()
    fun has(m: Msg) = m.id in ids
    fun toggle(m: Msg) { if (!ids.remove(m.id)) ids.add(m.id) }
    fun clear() = ids.clear()
}

/** Відкрити чат саме на цьому повідомленні: повертаємось у вже відкритий чат, а не кладемо поверх ще один. */
fun openInChat(nav: NavController, m: Msg, reply: Boolean = false) {
    ChatJump.reply = reply; ChatJump.pending = m.id
    val open = runCatching { nav.getBackStackEntry("chat/{id}") }.getOrNull()?.arguments?.getString("id")
    if (open == m.chatId) nav.popBackStack("chat/{id}", false)
    else nav.navigate("chat/${m.chatId}") { popUpTo("chats"); launchSingleTop = true }
}

/** Кружечок-галочка вибраного на плитці чи в рядку. */
@Composable
fun PickMark(on: Boolean, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    Box(modifier.size(22.dp).clip(CircleShape).background(if (on) c.accent else Color(0x55000000)).border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
        if (on) Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp))
    }
}

/** Дії з вибраним: перейти в чат (одне), переслати, зберегти, поділитися. [all] — звідки вибирали; [extra] — ще дії екрана. */
@Composable
fun PickBar(pick: MsgPick, all: List<Msg>, chat: Chat?, nav: NavController, modifier: Modifier = Modifier, extra: @Composable (List<Msg>) -> Unit = {}) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    val scope = rememberCoroutineScope()
    val saver = ua.dvoie.chat.media.rememberSaver()
    var forward by remember { mutableStateOf<List<Msg>?>(null) }
    var compare by remember { mutableStateOf<List<Msg>?>(null) }
    compare?.let { (a, b) -> CompareScreen(a, b, ChatSafety.isSecure(a.chatId)) { compare = null } }
    BackHandler(pick.on) { pick.clear() }
    // від старого до нового — у такому порядку перешлеться й поділиться
    val list = all.filter { it.id in pick.ids }.distinctBy { it.id }.sortedBy { it.ts }
    AnimatedVisibility(pick.on, modifier, enter = slideInVertically(spring(0.8f, 400f)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        Row(Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().glass(Rd.l, strong = true, depth = 18.dp, opaque = true).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Act(Lu.X, L("Скасувати")) { pick.clear() }
            Box(Modifier.weight(1f)) { RollingCount(pick.ids.size, c.text, 18.sp) }
            extra(list)
            if (list.size == 2 && list.all { it.type == "image" && !it.once && it.localPath?.let { p -> java.io.File(p).exists() } == true }) Act(Lu.Columns, L("Порівняти")) { Haptic.tick(v); compare = list }
            list.singleOrNull()?.let { m -> Act(Lu.MessageCircle, L("Показати в чаті")) { Haptic.tick(v); pick.clear(); openInChat(nav, m) } }
            val fwd = list.filter { Repo.canForward(it) }
            if (fwd.isNotEmpty()) Act(Lu.Forward, L("Переслати")) { Haptic.tick(v); forward = fwd }
            val save = list.filter { SaveToPhone.canSave(it) }
            if (save.isNotEmpty()) Act(Lu.Download, L("Зберегти на телефон")) { Haptic.confirm(v); saver(save); pick.clear() }
            val share = list.filter { ShareOut.canShare(it) }
            if (share.isNotEmpty()) Act(Lu.ShareTwo, L("Поділитися")) { Haptic.tick(v); scope.launch { if (ShareOut.share(ctx, chat ?: Repo.dao.chat(share[0].chatId), share)) pick.clear() } }
        }
    }
    forward?.let { l ->
        ForwardDialog(chat?.chatId ?: "", l.size, onDismiss = { forward = null }) { to ->
            Repo.forward(l, to); forward = null; pick.clear()
            Toast.makeText(ctx, if (to.size > 1) L("Переслано в чати: {0}", to.size) else L("Переслано"), Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun Act(icon: ImageVector, title: String, tint: Color = LocalChat.current.text, onClick: () -> Unit) =
    IconButton(onClick) { Icon(icon, title, tint = tint, modifier = Modifier.size(22.dp)) }
