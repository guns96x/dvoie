package ua.dvoie.chat.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.media.Media

private const val MAX = 10

/**
 * Перегляд перед надсиланням (24.12.2026): що саме піде, підпис, прибрати зайве, намалювати чи обрізати. Раніше фото летіло з першого дотику в галереї чи одразу з камери,
 * і виправити щось можна було вже після того, як його побачили. [caption] — недописане в полі чату: стає підписом, а не губиться. [note] — як саме піде: одноразово, о певній годині.
 */
@Composable
internal fun SendPreview(first: List<Uri>, caption: String, canCaption: Boolean, to: String, note: String?, /** Повертає недописаний підпис: він іде назад у поле. */ onCancel: (String) -> Unit, onSend: (List<Uri>, String) -> Unit) {
    var leave by rememberSaveable { mutableStateOf(0) }   // «Назад»: 1 — натиснули
    androidx.compose.ui.window.Dialog({ leave = 1 }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    HideWhenLocked()
    val ctx = LocalContext.current; val view = LocalView.current; val c = LocalChat.current; val scope = rememberCoroutineScope()
    // правки й прибране переживають поворот
    var list by rememberSaveable(first.firstOrNull()?.toString()) { mutableStateOf(first.map { it.toString() }) }
    var text by rememberSaveable(first.firstOrNull()?.toString()) { mutableStateOf(caption) }
    var edit by remember { mutableStateOf<Int?>(null) }; var sent by remember { mutableStateOf(false) }; var drawn by rememberSaveable(first.firstOrNull()?.toString()) { mutableStateOf(false) }
    // намальоване чи обрізане шкода втратити одним дотиком «назад»; решту вибрати знову — мить
    if (leave == 1 && !drawn) { androidx.compose.runtime.LaunchedEffect(Unit) { onCancel(text.trim()) } }
    else if (leave == 1) GlassDialog(onDismissRequest = { leave = 0 }, title = { Text(L("Викинути зміни?")) }, text = { Text(L("Намальоване й обрізане зникне.")) },
        confirmButton = { androidx.compose.material3.TextButton({ onCancel(text.trim()) }) { Text(L("Викинути")) } }, dismissButton = { androidx.compose.material3.TextButton({ leave = 0 }) { Text(L("Лишитись")) } })
    val pager = rememberPagerState { list.size }
    // систему могла вивантажити застосунок, поки вибирали: доступ до вибраного тоді вже зник — кажемо одразу, а не порожнім кадром
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { list.filter { u -> runCatching { ctx.contentResolver.openInputStream(Uri.parse(u))!!.close() }.isSuccess } }
        if (ok.size < list.size) { android.widget.Toast.makeText(ctx, L("Не вдалося відкрити — виберіть ще раз"), android.widget.Toast.LENGTH_LONG).show(); list = ok }
    }
    if (list.isEmpty()) { androidx.compose.runtime.LaunchedEffect(Unit) { onCancel(text.trim()) }; return@Dialog }
    val more = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(MAX)) { l -> list = (list + l.map { it.toString() }).distinct().take(MAX) }
    val at = pager.currentPage.coerceIn(0, list.lastIndex); val video = remember(list[at]) { Media.mimeOf(ctx, Uri.parse(list[at])).orEmpty().startsWith("video/") }
    edit?.let { i -> ImageEditor(Uri.parse(list[i]), onCancel = { edit = null }, onDone = { f -> list = list.toMutableList().also { it[i] = Uri.fromFile(f).toString() }; edit = null; drawn = true }, send = false); return@Dialog }
    NightBars()
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0A12)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ Haptic.tick(view); leave = 1 }) { Icon(Lu.X, L("Скасувати"), tint = Color.White) }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(to, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                val sub = listOfNotNull(if (list.size > 1) L("{0} з {1}", at + 1, list.size) else null, note).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Color.White.copy(alpha = .7f), fontSize = 13.sp, maxLines = 1)
            }
            if (!video) IconButton({ Haptic.tick(view); edit = at }) { Icon(Lu.Pencil, L("Обрізати й намалювати"), tint = Color.White) }
            if (list.size > 1) IconButton({ Haptic.tick(view); list = list.toMutableList().also { it.removeAt(at) } }) { Icon(Lu.TrashTwo, L("Не надсилати це"), tint = Color.White) }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { list.getOrNull(it) ?: it }) { i ->
            val u = list.getOrNull(i) ?: return@HorizontalPager
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val z = rememberZoom(u); androidx.compose.runtime.LaunchedEffect(pager.currentPage) { if (pager.currentPage != i) z.reset() }
                ZoomPhoto(Uri.parse(u), z, L("Фото"))
                if (remember(u) { Media.mimeOf(ctx, Uri.parse(u)).orEmpty().startsWith("video/") }) Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0x99000000)).clickable(onClickLabel = L("Дивитися")) { Haptic.tick(view)
                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(Uri.parse(u), "video/*").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }, contentAlignment = Alignment.Center) { Icon(Lu.PlayFill, L("Відео"), tint = Color.White, modifier = Modifier.size(28.dp)) }
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
            itemsIndexed(list, key = { _, u -> u }) { i, u -> AsyncImage(Uri.parse(u), null, contentScale = ContentScale.Crop, modifier = Modifier.animateItem().size(52.dp).clip(Rd.s)
                .then(if (i == at) Modifier.border(2.dp, c.accent, Rd.s) else Modifier).semantics { contentDescription = L("Фото {0}", i + 1) }.clickable { Haptic.tick(view); scope.launch { pager.animateScrollToPage(i) } }) }
            if (list.size < MAX) item(key = "+") { Box(Modifier.animateItem().size(52.dp).clip(Rd.s).background(Color.White.copy(alpha = .12f)).clickable { Haptic.tick(view)
                more.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, contentAlignment = Alignment.Center) { Icon(Lu.Plus, L("Додати ще"), tint = Color.White, modifier = Modifier.size(22.dp)) } }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            if (!canCaption) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).heightIn(min = 50.dp, max = 150.dp).clip(Rd.l).background(Color.White.copy(alpha = .12f)).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                BasicTextField(text, { text = it }, Modifier.fillMaxWidth().semantics { contentDescription = L("Підпис") }, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    decorationBox = { inner -> if (text.isEmpty()) Hint(L("Додати підпис…"), 16f, Color.White.copy(alpha = .55f)); inner() })
            }
            Spacer(Modifier.size(10.dp))
            // двічі натиснути не можна: перший дотик уже все забрав
            Box(Modifier.size(50.dp).clip(CircleShape).background(c.brand).clickable(enabled = !sent, onClickLabel = L("Надіслати")) { sent = true; Haptic.confirm(view); onSend(list.map { Uri.parse(it) }, text.trim()) }, contentAlignment = Alignment.Center) {
                Icon(Lu.SendHorizontal, L("Надіслати"), tint = c.onBrand, modifier = Modifier.size(22.dp))
            }
        }
    }
}
}
