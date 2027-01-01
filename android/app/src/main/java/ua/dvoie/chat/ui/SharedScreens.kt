package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import ua.dvoie.chat.L

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import org.json.JSONObject
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.Shared

/**
 * Чати зі спільним простором — свій у кожного чату, не один на всіх. Нотатки — особисті чати й групи, де я учасник;
 * список бажань — лише особисті.
 */
@Composable
internal fun rememberSharedChats(groups: Boolean): List<Chat>? {
    val v by produceState<List<Chat>?>(null) { value = Repo.dao.chats().filter { !it.isGroup || (groups && Groups.active(it)) } }
    return v
}

internal fun Chat.seed() = if (isGroup) chatId else peerUid

/** Огляд «Списку бажань», коли особистих чатів кілька: картка на кожну людину, тап — її список. */
@Composable
private fun WishesHub(nav: NavController, chats: List<Chat>) {
    val c = LocalChat.current
    val view = LocalView.current
    val wl = remember { mutableStateMapOf<String, List<Shared.Wish>>() }
    DisposableEffect(chats) {
        val regs = chats.map { ch -> Shared.listenWishes(ch.chatId) { wl[ch.chatId] = it } }
        onDispose { regs.forEach { it.remove() } }
    }
    // Угорі — чий список оновлювався останнім
    val sorted = chats.sortedByDescending { ch -> wl[ch.chatId]?.maxOfOrNull { it.ts } ?: 0L }
    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        if (c.scenic) Spacer(Modifier.fillMaxWidth().height(210.dp).then(rememberScene(c, .68f)))
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Список бажань")) { nav.back() }
            Text(L("З кожною людиною — свій список бажань."), color = if (c.scenic) c.text else c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp))
            LazyColumn(Modifier.fillMaxSize().fadeBottom(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 62.dp),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sorted, key = { it.chatId }) { ch ->
                    val sub = wl[ch.chatId]?.let { w -> L("Мої: {0} · {1}: {2}", w.count { it.mine }, ch.peerName, w.count { !it.mine }) }   // ще вантажиться — нікнейм, а не «…»: п'ять трикрапок виглядали недоробкою
                    Row(Modifier.animateItem().fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp)
                        .clickable { Haptic.tick(view); nav.navigate("wishes/${ch.chatId}") }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Avatar(ch.peerName, ch.peerPhoto, ch.seed(), 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ch.peerName, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (sub != null) Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            else if (ch.peerUsername.isNotBlank()) Text("@${ch.peerUsername}", color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Lu.ChevronRight, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedTopBar(title: String, onBack: () -> Unit) {
    val c = LocalChat.current
    ScreenHeader(title, onBack)
}


@Composable
internal fun AddRow(icon: ImageVector, title: String, sub: String, g: List<Color>, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, color = c.text, fontSize = 16.sp); Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

// =====================================================================
//  Список бажань
// =====================================================================

/** «Список бажань»: свій із кожною людиною. Без [chatArg]: один особистий чат — одразу його список, кілька — огляд. */
@Composable
fun WishesScreen(nav: NavController, chatArg: String? = null) {
    val chats = rememberSharedChats(groups = false)
    when {
        chatArg != null -> WishesSpace(nav, chatArg, chats?.firstOrNull { it.chatId == chatArg }?.peerName)
        chats == null -> Box(Modifier.fillMaxSize().auroraStatic(LocalChat.current))
        chats.size <= 1 -> WishesSpace(nav, chats.firstOrNull()?.chatId, chats.firstOrNull()?.peerName)
        else -> WishesHub(nav, chats)
    }
}

@Composable
private fun WishesSpace(nav: NavController, chatId: String?, peerName: String?) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<List<Shared.Wish>?>(null) }   // null — відповіді ще немає: «список порожній» було б неправдою
    val wishes = loaded.orEmpty()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var edit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }   // "" — нове бажання, інакше його id: поворот екрана недописаної форми не закриває
    val name = peerName ?: ""
    DisposableEffect(chatId) {
        val reg = chatId?.let { id -> Shared.listenWishes(id) { loaded = it } }
        onDispose { reg?.remove() }
    }
    val shown = wishes.filter { if (tab == 0) it.mine else !it.mine }
    // не в межах екрана: вийшли одразу після «Зберегти» — запис однаково збережеться; а не вийшло — людина про це дізнається
    fun act(err: String, f: suspend () -> Unit) {
        val app = ctx.applicationContext
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) { runCatching { f() }.onFailure { Toast.makeText(app, err, Toast.LENGTH_SHORT).show() } }
    }

    Box(Modifier.fillMaxSize().auroraStatic(c)) {
        Column(Modifier.fillMaxSize()) {
            SharedTopBar(L("Список бажань") + (peerName?.let { " · $it" } ?: "")) { nav.back() }
            if (chatId == null) { Text(L("Спершу почніть чат."), color = c.secondary, modifier = Modifier.padding(24.dp)); return@Column }
            Row(Modifier.padding(12.dp).glass(Rd.m, strong = true, depth = 8.dp).padding(3.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                listOf(L("Мої бажання"), L("Бажання: {0}", name)).forEachIndexed { i, l ->
                    val sel = tab == i
                    Text(l, color = if (sel) c.onBrand else c.secondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp,
                        modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(13.dp)).background(if (sel) c.brand else SolidColor(Color.Transparent))
                            .clickable { Haptic.tick(view); tab = i }.padding(horizontal = 6.dp, vertical = 9.dp).wrapContentHeight(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)   // вибрана вкладка — на всю висоту, хоч сусідня й у два рядки
                }
            }
            Text(
                if (tab == 0) L("Запишіть, що хотіли б отримати в подарунок. {0} бачить цей список.", name)
                else L("Натисніть «Я подарую», щоб забронювати бажання. {0} цього не побачить.", name),
                color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 16.dp)
            )
            LazyColumn(Modifier.fillMaxSize().fadeNav(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loaded == null) item { Text(L("Завантаження…"), color = c.secondary, modifier = Modifier.padding(12.dp)) }
                else if (shown.isEmpty()) item { Text(if (tab == 0) L("Ваш список порожній. Натисніть ＋.") else L("Тут поки порожньо."), color = c.secondary, modifier = Modifier.padding(20.dp)) }
                items(shown, key = { it.id }) { w ->
                    val d = w.data
                    Column(Modifier.animateItem().fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp).clickable(enabled = w.mine) { edit = w.id }.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background((if (d.optBoolean("star")) Color(0xFFFF5C9C) else c.accent).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                Icon(if (d.optBoolean("star")) Lu.Heart else Lu.Gift, null, tint = if (d.optBoolean("star")) Color(0xFFFF5C9C) else c.accent, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(d.optString("t"), color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f))
                            if (d.optString("pr").isNotBlank()) Text(d.optString("pr"), color = c.accent, fontWeight = FontWeight.SemiBold)
                        }
                        if (d.optString("n").isNotBlank()) Text(d.optString("n"), color = c.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
                        if (d.optString("l").isNotBlank()) Text(L("Відкрити посилання"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp).clickable { runCatching { uri.openUri(d.optString("l").let { if (it.startsWith("http")) it else "https://$it" }) } })
                        if (!w.mine) {
                            Spacer(Modifier.height(8.dp))
                            Text(if (w.reservedByMe) L("✓ Ви подаруєте (таємно)") else L("Я подарую"),
                                color = if (w.reservedByMe) c.online else c.onBrand, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                modifier = Modifier.clip(Rd.s).background(if (w.reservedByMe) SolidColor(c.list) else c.brand)
                                    .clickable { Haptic.confirm(view); scope.launch { runCatching { Shared.reserve(chatId, w.id, !w.reservedByMe) }.onFailure { android.widget.Toast.makeText(ctx, L("Не вдалося позначити"), android.widget.Toast.LENGTH_SHORT).show() } } }
                                    .padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        if (tab == 0 && chatId != null) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp).size(60.dp).clip(Rd.m).background(c.addBrush)
                .clickable { edit = "" }, contentAlignment = Alignment.Center
        ) { Icon(Lu.Plus, L("Додати бажання"), tint = c.onAdd) }
    }

    edit?.let { id ->
        val w = wishes.firstOrNull { it.id == id }; if (id.isNotEmpty() && w == null) return@let   // після повороту список ще вантажиться
        val d = w?.data
        var t by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(d?.optString("t") ?: "") }
        var n by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(d?.optString("n") ?: "") }
        var l by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(d?.optString("l") ?: "") }
        var pr by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(d?.optString("pr") ?: "") }
        var star by androidx.compose.runtime.saveable.rememberSaveable(id) { mutableStateOf(d?.optBoolean("star") ?: false) }
        GlassDialog(
            onDismissRequest = { edit = null }, containerColor = c.card, scroll = false,
            title = { Text(if (w == null) L("Нове бажання") else L("Бажання")) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(t, { t = it }, placeholder = { Text(L("Що хочеться")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(n, { n = it }, placeholder = { Text(L("Деталі: колір, розмір…")) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(l, { l = it }, placeholder = { Text(L("Посилання")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(pr, { pr = it }, placeholder = { Text(L("Орієнтовна ціна")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.clickable { star = !star }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lu.Heart, null, tint = if (star) Color(0xFFFF5C9C) else c.secondary, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(8.dp)); Text(L("Дуже хочу"), color = c.text)
                    }
                }
            },
            confirmButton = {
                TextButton({
                    if (t.isNotBlank() && chatId != null) {
                        val j = JSONObject().put("t", t.trim()).put("n", n.trim()).put("l", l.trim()).put("pr", pr.trim()).put("star", star)
                        act(L("Не вдалося зберегти")) { Shared.saveWish(chatId, j, w?.id) }
                    }
                    edit = null
                }) { Text(L("Зберегти")) }
            },
            dismissButton = {
                Row {
                    if (w != null && chatId != null) TextButton({ act(L("Не вдалося видалити")) { Shared.deleteWish(chatId, w.id) }; edit = null }) { Text(L("Видалити"), color = MaterialTheme.colorScheme.error) }
                    TextButton({ edit = null }) { Text(L("Скасувати")) }
                }
            }
        )
    }
}
