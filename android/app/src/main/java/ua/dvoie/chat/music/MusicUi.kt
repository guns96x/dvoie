package ua.dvoie.chat.music

import ua.dvoie.chat.L

import ua.dvoie.chat.ui.glass
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.ui.Haptic
import ua.dvoie.chat.ui.LocalChat

private const val TRACK_FRESH = 30 * 60_000L
private const val GAME_FRESH = 3 * 3600_000L

@Composable
private fun Cover(t: Music.Track, size: Dp, game: Boolean = false) {
    val c = LocalChat.current
    val bmp = t.artBitmap
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 5)).background(Brush.linearGradient(
        if (game) listOf(Color(0xFF2BB673), Color(0xFF14B8A6)) else listOf(c.accent, c.accent2))), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        else Icon(if (game) ua.dvoie.chat.ui.Lu.GamepadTwo else ua.dvoie.chat.ui.Lu.MusicTwo, null, tint = Color.White, modifier = Modifier.size(size / 2))
    }
}

/** Смужка під шапкою чату: що слухає / в що грає партнер. */
@Composable
fun ActivityBar(chatId: String, peerName: String) {
    val c = LocalChat.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val track = Music.peerTrack[chatId]?.takeIf { now - it.ts < TRACK_FRESH }
    val game = Music.peerGame[chatId]?.takeIf { now - it.ts < GAME_FRESH }
    var openTrack by remember { mutableStateOf<Music.Track?>(null) }
    var openGame by remember { mutableStateOf<Music.Track?>(null) }
    if (track == null && game == null) return
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().glass(androidx.compose.foundation.shape.RoundedCornerShape(18.dp), depth = 8.dp)) {
        track?.let { t ->
            val playing = Music.previewPlaying.value == Music.key(t)
            Row(Modifier.fillMaxWidth().clickable { openTrack = t }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(t, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("{0} слухає", peerName), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" — "), color = c.text, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable {
                    Haptic.tick(view); scope.launch { if (!Music.togglePreview(t)) Music.listen(view.context, t) }
                }, contentAlignment = Alignment.Center) {
                    if (Music.previewLoading.value) CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    else Icon(if (playing) ua.dvoie.chat.ui.Lu.PauseFill else ua.dvoie.chat.ui.Lu.PlayFill, if (playing) L("Пауза") else L("Прослухати"), tint = c.accent)
                }
            }
        }
        game?.let { g ->
            Row(Modifier.fillMaxWidth().clickable { openGame = g }.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(g, 36.dp, game = true)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("{0} грає", peerName), color = Color(0xFF2BB673), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(g.title, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    openTrack?.let { TrackSheet(it, peerName) { openTrack = null } }
    openGame?.let { GameSheet(it, peerName) { openGame = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackSheet(t: Music.Track, peerName: String, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var noPreview by remember { mutableStateOf(false) }
    val playing = Music.previewPlaying.value == Music.key(t)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cover(t, 200.dp)
            Spacer(Modifier.height(18.dp))
            Text(t.title, color = c.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            if (t.artist.isNotBlank()) Text(t.artist, color = c.secondary, fontSize = 16.sp, textAlign = TextAlign.Center)
            Text(L("{0} слухає в {1}", peerName, t.appName), color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetButton(if (playing) ua.dvoie.chat.ui.Lu.PauseFill else ua.dvoie.chat.ui.Lu.PlayFill,
                    if (Music.previewLoading.value) L("Шукаю…") else if (playing) L("Пауза") else L("Уривок 30 с"), filled = false, modifier = Modifier.weight(1f)) {
                    scope.launch { noPreview = !Music.togglePreview(t) }
                }
                SheetButton(ua.dvoie.chat.ui.Lu.MusicTwo, L("Слухати повністю"), filled = true, modifier = Modifier.weight(1f)) {
                    Music.stopPreview(); Music.listen(ctx, t)
                }
            }
            if (noPreview) Text(L("Уривка не знайшлося — відкрийте повністю"), color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(20.dp))
        }
    }
    DisposableEffect(Unit) { onDispose { Music.stopPreview() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameSheet(g: Music.Track, peerName: String, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val installed = remember(g.pkg) { ctx.packageManager.getLaunchIntentForPackage(g.pkg) != null }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cover(g, 120.dp, game = true)
            Spacer(Modifier.height(16.dp))
            Text(g.title, color = c.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(L("{0} грає зараз", peerName), color = c.secondary, fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            SheetButton(ua.dvoie.chat.ui.Lu.GamepadTwo, if (installed) L("Відкрити гру") else L("Встановити й пограти разом"), filled = true, modifier = Modifier.fillMaxWidth()) {
                Music.openGame(ctx, g); onDismiss()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SheetButton(icon: ImageVector, label: String, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(if (filled) c.brand else Brush.linearGradient(listOf(c.list, c.list)))
            .clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (filled) Color.White else c.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (filled) Color.White else c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
    }
}

/** Партнер попросив ділитися музикою. */
@Composable
fun MusicRequestDialog(chatId: String, peerName: String) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    if (Music.requests[chatId] != true || Music.sharing.value) return
    AlertDialog(
        onDismissRequest = { Music.dismissRequest(chatId) }, containerColor = c.card,
        title = { Text(L("{0} хоче бачити, що ви слухаєте", peerName)) },
        text = {
            Text(L("Якщо дозволите, у чаті з'являтиметься трек, який зараз грає у вас (YouTube Music, Spotify тощо). ") +
                L("Назва шифрується — бачить лише {0}. Вимкнути можна будь-коли в налаштуваннях.", peerName))
        },
        confirmButton = {
            TextButton({
                Music.setSharing(true)
                if (!Music.hasAccess(ctx)) Music.openAccess(ctx)
            }) { Text(L("Дозволити")) }
        },
        dismissButton = { TextButton({ Music.dismissRequest(chatId) }) { Text(L("Ні")) } }
    )
}

/** Рядки для налаштувань: музика та ігри, з підказками про системні доступи. */
@Composable
fun MusicSettingsRows() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs) }
    }
    val notifAccess = remember(tick) { Music.hasAccess(ctx) }
    val usageAccess = remember(tick) { Music.hasUsageAccess(ctx) }
    // Помітне пояснення ПЕРЕД системним дозволом (вимога магазинів для доступу до сповіщень і використання)
    var disclose by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val askNotif = { disclose = (L("Dvoie потрібен системний «Доступ до сповіщень», щоб бачити, що зараз грає в плеєрі (Spotify, YouTube Music тощо). ") +
        L("Беремо лише назву треку й виконавця — вміст ваших сповіщень не читаємо, не зберігаємо й нікуди не надсилаємо. ") +
        L("Співрозмовник бачить тільки трек. Вимкнути можна будь-коли тут або в налаштуваннях Android.")) to { Music.openAccess(ctx) } }
    val askUsage = { disclose = (L("Щоб показувати, в яку гру ви граєте, Dvoie потрібен системний «Доступ до використання». ") +
        L("Беремо лише назву гри, що зараз на екрані, — історію застосунків не зберігаємо й нікуди не надсилаємо. ") +
        L("Вимкнути можна будь-коли тут або в налаштуваннях Android.")) to { Music.openUsageAccess(ctx) } }
    disclose?.let { (text, go) ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { disclose = null }, containerColor = c.card,
            title = { Text(L("Потрібен дозвіл")) }, text = { Text(text, color = c.secondary) },
            confirmButton = { androidx.compose.material3.TextButton({ disclose = null; go() }) { Text(L("Відкрити налаштування")) } },
            dismissButton = { androidx.compose.material3.TextButton({ disclose = null }) { Text(L("Не зараз")) } })
    }

    ToggleRow(ua.dvoie.chat.ui.Lu.MusicTwo, Color(0xFFE5508C), L("Ділитися музикою"),
        when {
            !Music.sharing.value -> L("Ваші співрозмовники бачитимуть трек, який у вас грає")
            !notifAccess -> L("Потрібен доступ до сповіщень — натисніть")
            else -> L("Увімкнено")
        }, Music.sharing.value) { on ->
        Haptic.tick(view); Music.setSharing(on)
        if (on && !notifAccess) askNotif()
    }
    if (Music.sharing.value && !notifAccess) AccessHint(L("Дати доступ до сповіщень")) { askNotif() }
    if (!ua.dvoie.chat.BuildConfig.PLAY) {   // у Google Play «Ділитися іграми» немає: потрібен доступ до використання
    Box(Modifier.padding(start = 60.dp).fillMaxWidth().height(0.6.dp).background(c.divider))
    ToggleRow(ua.dvoie.chat.ui.Lu.GamepadTwo, Color(0xFF2BB673), L("Ділитися іграми"),
        when {
            !Music.sharingGames.value -> L("Ваші співрозмовники бачитимуть, в яку гру ви граєте")
            !usageAccess -> L("Потрібен «Доступ до використання» — натисніть")
            !notifAccess -> L("Потрібен також доступ до сповіщень")
            else -> L("Увімкнено")
        }, Music.sharingGames.value) { on ->
        Haptic.tick(view); Music.setSharingGames(on)
        if (on && !usageAccess) askUsage() else if (on && !notifAccess) askNotif()
    }
    if (Music.sharingGames.value && !usageAccess) AccessHint(L("Дати доступ до використання")) { askUsage() }
    if (Music.sharingGames.value && usageAccess && !notifAccess) AccessHint(L("Дати доступ до сповіщень")) { askNotif() }
    }
    // Підказка про «обмежені налаштування» — лише для встановлення не з Play
    if (!ua.dvoie.chat.BuildConfig.PLAY && (Music.sharing.value || Music.sharingGames.value) && (!notifAccess || (Music.sharingGames.value && !usageAccess))) {
        Text(
            L("Перемикач у системі сірий і не вмикається? Це захист Android 13+ для застосунків не з Play Маркету: ") +
                L("відкрийте «Про застосунок» → ⋮ угорі → «Дозволити обмежені налаштування», потім поверніться сюди."),
            color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(start = 60.dp, end = 14.dp, bottom = 6.dp)
        )
        AccessHint(L("Відкрити «Про застосунок»")) { Music.openAppInfo(ctx) }
    }
    // Де відкривати пісні, коли натискаєте «Слухати повністю»
    var pickOpen by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 60.dp).fillMaxWidth().height(0.6.dp).background(c.divider))
    Row(Modifier.fillMaxWidth().clickable { pickOpen = true }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF3A8DFF)), contentAlignment = Alignment.Center) {
            Icon(ua.dvoie.chat.ui.Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(L("Відкривати пісні в"), fontSize = 16.sp, color = c.text)
            Text(Music.openOptions.firstOrNull { it.first == Music.openIn.value }?.second ?: L("Автоматично"), color = c.secondary, fontSize = 13.sp)
        }
    }
    if (pickOpen) AlertDialog(
        onDismissRequest = { pickOpen = false }, containerColor = c.card,
        title = { Text(L("Відкривати пісні в")) },
        text = {
            Column {
                Music.openOptions.forEach { (k, l) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { Haptic.tick(view); Music.setOpenIn(k); pickOpen = false }
                        .padding(vertical = 10.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(Music.openIn.value == k, { Music.setOpenIn(k); pickOpen = false },
                            colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = c.accent))
                        Column {
                            Text(l, color = c.text, fontSize = 15.sp)
                            if (k == "auto") Text(L("Той самий сервіс, що в співрозмовника, якщо він є у вас; інакше YouTube Music"), color = c.secondary, fontSize = 12.sp)
                            if (k == "ask") Text(L("Сторінка з кнопками всіх сервісів (song.link)"), color = c.secondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ pickOpen = false }) { Text(L("Готово")) } }
    )
}

@Composable
private fun AccessHint(label: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Text(label, color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.padding(start = 60.dp, bottom = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp))
}

@Composable
private fun ToggleRow(icon: ImageVector, tint: Color, title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = c.text)
            Text(sub, color = c.secondary, fontSize = 13.sp)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = c.accent, checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = c.secondary.copy(alpha = 0.32f), uncheckedBorderColor = c.secondary.copy(alpha = 0.5f)))
    }
}
