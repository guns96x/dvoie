package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ua.dvoie.chat.data.Backup
import ua.dvoie.chat.data.BackupDest
import ua.dvoie.chat.data.RemoteCopy

/** Під'єднати сховище копій. Спільне для налаштувань і «З поверненням!» ([RestoreSheet]). */
internal class BackupLinks(val drive: () -> Unit, val dropbox: () -> Unit, val folder: () -> Unit)
@Composable
internal fun rememberBackupLinks(): BackupLinks {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    val folderPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val label = runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { L("Корінь сховища") } }.getOrDefault(L("Папка"))
            Backup.setFolder(ctx, uri.toString(), label); Backup.connected(ctx, Backup.Dest.FOLDER)
        }
    }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val ok = res.resultCode == Activity.RESULT_OK && runCatching {
            Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data).accessToken != null
        }.getOrDefault(false)
        if (ok) Backup.connected(ctx, Backup.Dest.GDRIVE)
        else toast(L("Google Диск не підключено"))
    }
    fun connectDrive() = scope.launch {
        runCatching { Identity.getAuthorizationClient(ctx).authorize(BackupDest.Drive.request()).await() }
            .onSuccess { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) driveConsent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                else Backup.connected(ctx, Backup.Dest.GDRIVE)
            }
            .onFailure { toast(L("Google Диск: {0}", ua.dvoie.chat.data.human(it, "drive"))) }
    }
    return BackupLinks({ connectDrive() }, {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BackupDest.Dropbox.authUrl(ctx)))) }
            .onFailure { toast(L("Немає браузера для входу в Dropbox")) }
    }, { folderPick.launch(null) })
}

/** Налаштування → «Резервна копія» (логіка — data/Backup.kt, сховища — data/BackupDest.kt). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BackupSettings() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val v = Backup.prefsVersion.intValue   // перемальовувати після змін
    val st by Backup.state.collectAsState()
    val dest = Backup.dest(ctx)
    var pwDialog by remember { mutableStateOf(false) }
    var hourDialog by remember { mutableStateOf(false) }
    var copies by remember { mutableStateOf<List<RemoteCopy>?>(null) }
    var loadingCopies by remember { mutableStateOf(false) }
    var restoreFrom by remember { mutableStateOf<(suspend () -> java.io.InputStream)?>(null) }
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    val links = rememberBackupLinks()
    // Під'єднали сховище — одразу й пароль: без нього жодна копія не зробиться, а видно це було лише внизу екрана
    var pwAsked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(dest, v) { if (dest != Backup.Dest.NONE && !Backup.hasPassword(ctx) && !pwAsked) { pwAsked = true; pwDialog = true } }
    val filePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) restoreFrom = { ctx.contentResolver.openInputStream(uri) ?: ua.dvoie.chat.data.say(L("Файл недоступний")) }
    }

    // короткий пояснювальний рядок — без окремої картки
    Text(L("Резервна копія зберігається у вашому сховищі та захищена вашим паролем. Dvoie і хмарний сервіс не можуть її прочитати."),
        color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 12.dp))

    SettingsGroup(L("Куди зберігати")) {
        DestRow(Lu.HardDriveUpload, L("Google Диск"), if (dest == Backup.Dest.GDRIVE) L("Підключено · папка «Dvoie — резервні копії»") else L("Ваш акаунт Google"), Color(0xFF2BB673),
            dest == Backup.Dest.GDRIVE) { links.drive() }
        // Dropbox — лише якщо в збірці є ключ застосунку (інакше раніше висів неробочий пункт «Ще не налаштовано»)
        val dbx = BackupDest.Dropbox.available
        if (dbx || dest == Backup.Dest.DROPBOX) {
        RowDivider()
        DestRow(Lu.Cloud, "Dropbox", when {
            !dbx -> L("Ще не налаштовано в цій версії")
            dest == Backup.Dest.DROPBOX -> L("Підключено · Apps/Dvoie")
            else -> L("Ваш акаунт Dropbox")
        }, Color(0xFF3A8DFF), dest == Backup.Dest.DROPBOX, enabled = dbx) { links.dropbox() }
        }
        RowDivider()
        DestRow(Lu.Folder, L("Папка"), if (dest == Backup.Dest.FOLDER) (Backup.folderLabel(ctx) ?: L("Вибрано")) else L("На телефоні, SD-карті чи в іншому хмарному застосунку"),
            Color(0xFFF2B33D), dest == Backup.Dest.FOLDER) { links.folder() }
        if (dest != Backup.Dest.NONE) {
            RowDivider()
            Text(L("Вимкнути резервні копії"), color = c.danger, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable {
                    if (dest == Backup.Dest.DROPBOX) BackupDest.Dropbox.disconnect(ctx)
                    Backup.setDest(ctx, Backup.Dest.NONE)
                }.padding(vertical = 12.dp))
        }
    }

    SettingsGroup(L("Параметри")) {
        SettingsItem(Lu.KeyRound, if (Backup.hasPassword(ctx)) L("Змінити пароль") else L("Задати пароль"),
            if (Backup.hasPassword(ctx)) L("Нові копії шифруються цим паролем, попередні відкриваються старим") else L("Без нього копію неможливо відкрити. Збережіть пароль у надійному місці"),
            Color(0xFF7C5CFF)) { pwDialog = true }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(L("Вручну"), L("Щодня"), L("Щотижня")).forEachIndexed { i, l ->
                Pill(l, Backup.schedule(ctx) == i, Modifier.weight(1f)) { Backup.setOptions(ctx, schedule = i); Haptic.tick(view) }
            }
        }
        if (Backup.schedule(ctx) > 0) {
            RowDivider()
            SettingsItem(Lu.Clock, L("О котрій"), L("{0} — коли телефон зазвичай на зарядці", Backup.time(ctx).let { "%02d:%02d".format(it / 60, it % 60) }), Color(0xFF6C5CE7)) { hourDialog = true }
            ToggleItem(Lu.Wifi, L("Лише через Wi-Fi"), L("Не витрачати мобільний інтернет"), Backup.wifiOnly(ctx), Color(0xFF14B8A6)) {
                Backup.setOptions(ctx, wifi = it); Haptic.tick(view)
            }
            RowDivider()
        }
        ToggleItem(Lu.Images, L("З фото й відео"), L("Копія буде значно більшою"), Backup.withMedia(ctx), Color(0xFFE5508C)) {
            Backup.setOptions(ctx, media = it); Haptic.tick(view)
        }
        RowDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Зберігати останні"), color = c.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            listOf(3, 5, 10).forEach { n ->
                Pill("$n", Backup.keep(ctx) == n, Modifier.padding(start = 6.dp).width(46.dp)) { Backup.setOptions(ctx, keep = n); Haptic.tick(view) }
            }
        }
        // десять копій із фото — це вже гігабайти, а безкоштовний Диск має 15 на все разом із поштою
        (Backup.lastSize(ctx) * Backup.keep(ctx)).takeIf { it > 1_000_000_000L }?.let { all -> Text(L("Разом займуть близько {0}", Backup.human(all)), color = c.secondary, fontSize = 13.sp,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) }
    }

    SettingsGroup(null) {
        val working = st as? Backup.State.Working
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            val ready = dest != Backup.Dest.NONE && Backup.hasPassword(ctx)
            Box(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp))
                    .background(if (ready && working == null) c.brand else SolidColor(c.list))
                    .clickable(enabled = ready && working == null) {
                        Haptic.confirm(view)
                        // у фоні застосунку, а не екрана: вийшли з налаштувань — копія мовчки обривалась
                        val app = ctx.applicationContext
                        ua.dvoie.chat.data.Repo.scope.launch { Backup.runNow(app)?.let { withContext(Dispatchers.Main) { Toast.makeText(app, it, Toast.LENGTH_LONG).show() } } }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (working != null) L("Працюю…") else L("Створити копію зараз"), color = if (ready && working == null) c.onBrand else c.secondary,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!ready) Text(if (dest == Backup.Dest.NONE) L("Спершу виберіть, куди зберігати") else L("Спершу задайте пароль копії"),
                color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            if (working != null) {
                Spacer(Modifier.height(10.dp))
                Text(working.step + " · " + L("можна закрити цей екран"), color = c.secondary, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                working.progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider) }
                    ?: LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider)
            } else {
                val last = Backup.lastOk(ctx)
                val err = Backup.lastError(ctx)
                Spacer(Modifier.height(8.dp))
                if (st is Backup.State.Done) Text((st as Backup.State.Done).message, color = Color(0xFF2BB673), fontSize = 13.sp, lineHeight = 18.sp)
                else if (err != null) Text(L("Остання спроба не вдалась: {0}", err), color = c.danger, fontSize = 13.sp)
                if (last > 0) Text(L("Остання копія: {0} о {1} · {2}", dayLower(dayLabel(last)), timeOf(last), Backup.human(Backup.lastSize(ctx))) + (Backup.lastPlace(ctx)?.let { " · " + L("«{0}»", it.title) } ?: ""), color = c.secondary, fontSize = 13.sp)
            }
        }
    }

    SettingsGroup(L("Відновлення")) {
        SettingsItem(Lu.History, L("Відновити з копії"), if (dest == Backup.Dest.NONE) L("Спершу підключіть сховище з копіями") else L("Вибрати копію в «{0}»", dest.title),
            Color(0xFF2BB673)) {
            if (st is Backup.State.Working) { toast(L("Зачекайте: попередня дія з копією ще триває")); return@SettingsItem }
            val d = BackupDest.of(ctx) ?: run { toast(L("Угорі виберіть, де лежить копія, або вкажіть файл копії нижче")); return@SettingsItem }   // раніше дотик просто нічого не робив
            loadingCopies = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { d.list() } }
                    .onSuccess { copies = it; if (it.isEmpty()) toast(L("Копій у сховищі ще немає")) }
                    .onFailure { toast(ua.dvoie.chat.data.human(it, "backup-list")) }
                loadingCopies = false
            }
        }
        SettingsItem(Lu.FolderOpen, L("Вибрати файл копії…"), L("Файл .dvb з будь-якого місця"), Color(0xFF8E8BA6), divider = false) {
            filePick.launch(arrayOf("*/*"))
        }
        if (loadingCopies) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
    }
    Spacer(Modifier.height(12.dp))

    // --- діалоги ---
    if (pwDialog) PasswordDialog(confirm = true, title = if (Backup.hasPassword(ctx)) L("Новий пароль копії") else L("Пароль копії"),
        onDismiss = { pwDialog = false }) { pw ->
        pwDialog = false
        val app = ctx.applicationContext
        ua.dvoie.chat.data.Repo.scope.launch {
            val r = runCatching { Backup.setPassword(app, pw) }
            withContext(Dispatchers.Main) { Toast.makeText(app, r.exceptionOrNull()?.let { ua.dvoie.chat.data.human(it, "backup-pass") } ?: L("Пароль копії збережено"), Toast.LENGTH_LONG).show() }
        }
    }
    if (hourDialog) {
        val tp = Backup.time(ctx).let { androidx.compose.material3.rememberTimePickerState(it / 60, it % 60, is24Hour = true) }
        GlassDialog(onDismissRequest = { hourDialog = false }, containerColor = c.card,
            title = { Text(L("О котрій робити копію")) },
            text = { androidx.compose.material3.TimePicker(tp) },
            confirmButton = { TextButton({ Backup.setOptions(ctx, time = tp.hour * 60 + tp.minute); hourDialog = false }) { Text(L("Готово")) } },
            dismissButton = { TextButton({ hourDialog = false }) { Text(L("Скасувати")) } })
    }
    copies?.takeIf { it.isNotEmpty() }?.let { list ->
        GlassDialog(onDismissRequest = { copies = null }, containerColor = c.card, scroll = false,
            title = { Text(L("Яку копію відновити?")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list, key = { it.id }) { r ->
                        Column(Modifier.fillMaxWidth().clip(Rd.s).clickable {
                            copies = null
                            val d = BackupDest.of(ctx) ?: return@clickable
                            restoreFrom = { d.open(r) }
                        }.padding(vertical = 10.dp, horizontal = 4.dp)) {
                            Text(prettyName(r.name), color = c.text, fontSize = 15.sp)
                            if (r.size > 0) Text(Backup.human(r.size), color = c.secondary, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {}, dismissButton = { TextButton({ copies = null }) { Text(L("Скасувати")) } })
    }
    restoreFrom?.let { open ->
        PasswordDialog(confirm = false, title = L("Пароль цієї копії"), onDismiss = { restoreFrom = null }) { pw ->
            restoreFrom = null
            Toast.makeText(ctx.applicationContext, L("Відновлюю копію… Можна закрити цей екран"), Toast.LENGTH_SHORT).show()
            startRestore(ctx, open, pw) { ok, text -> if (ok) ua.dvoie.chat.data.Repo.offerRestore(false); Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show() }
        }
    }
}

/**
 * Відновлення — у фоні застосунку, а не екрана: вийшли посеред — воно однаково доходить до кінця (раніше обривалося, і переписка лишалася
 * відновленою наполовину). [done] — у потоці екрана.
 */
private fun startRestore(ctx: android.content.Context, open: suspend () -> java.io.InputStream, pw: String, done: (Boolean, String) -> Unit) {
    val app = ctx.applicationContext
    ua.dvoie.chat.data.Repo.scope.launch {
        val r = runCatching { withContext(Dispatchers.IO) { open().use { Backup.restore(app, it, pw) } } }
        val text = r.getOrElse { ua.dvoie.chat.data.human(it) }; if (r.isFailure) Backup.failed(text)
        withContext(Dispatchers.Main) { done(r.isSuccess, text) }
    }
}

/**
 * «З поверненням!»: де лежить копія → остання з неї → пароль → готово, усе в одній панелі. Після відновлення з хмари копії робляться далі туди ж і з тим самим
 * паролем: на новому телефоні про них інакше забули б.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RestoreSheet(onDismiss: () -> Unit) {
    val c = LocalChat.current; val ctx = LocalContext.current; val view = LocalView.current
    val links = rememberBackupLinks(); val v = Backup.prefsVersion.intValue; val dest = Backup.dest(ctx); val st by Backup.state.collectAsState()
    var copies by remember { mutableStateOf<List<RemoteCopy>?>(null) }; var pick by remember { mutableStateOf<RemoteCopy?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }; var err by remember { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf(false) }
    // стан — у самому відновленні, а не в екрані: після повороту панель і далі показує, скільки зроблено, а не пропонує почати вдруге
    var startedIn by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; val started = startedIn == Backup.run
    androidx.compose.runtime.LaunchedEffect(Unit) { if (startedIn.isNotEmpty() && !started) { startedIn = ""; Toast.makeText(ctx.applicationContext, L("Відновлення перервалось. Почніть ще раз — уже відновлене не подвоїться."), Toast.LENGTH_LONG).show() } }
    val busy = started && (st is Backup.State.Working || st is Backup.State.Idle); val result = if (started) (st as? Backup.State.Done)?.message else null
    var attempt by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val filePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> if (u != null) { file = u; ask = true } }
    androidx.compose.runtime.LaunchedEffect(dest, v, attempt) {
        copies = null; pick = null; err = null
        val d = BackupDest.of(ctx) ?: run { if (dest != Backup.Dest.NONE) err = L("Виберіть місце ще раз"); return@LaunchedEffect }
        try { copies = withContext(Dispatchers.IO) { d.list() }.sortedByDescending { it.name }.also { pick = it.firstOrNull() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = ua.dvoie.chat.data.human(e, "restore-list") }
    }
    androidx.compose.runtime.LaunchedEffect(st, started) { (st as? Backup.State.Failed)?.takeIf { started }?.let { startedIn = ""; err = it.message } }
    // поки відновлюємо, панель не ховається: інакше від неї лишалось невидиме вікно, що не пускало до застосунку
    val stay by androidx.compose.runtime.rememberUpdatedState(busy)
    GlassSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !stay || it != androidx.compose.material3.SheetValue.Hidden }), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            SheetTitle(L("Повернути листування"))
            val done = result
            if (done != null) {
                Text(done, color = c.text, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 10.dp, bottom = 18.dp))
                BigAction(Lu.Check, L("Готово"), main = true) { onDismiss() }
            } else if (busy) {
                val w = st as? Backup.State.Working
                Text(w?.step ?: L("Відновлюю копію…"), color = c.text, fontSize = 16.sp, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
                w?.progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider) } ?: LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider)
                Text(L("Не закривайте Dvoie: велика копія — це кілька хвилин."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 12.dp))
            } else {
                Text(L("Де лежить ваша копія?"), color = c.secondary, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                DestRow(Lu.HardDriveUpload, L("Google Диск"), L("Ваш акаунт Google"), Color(0xFF2BB673), dest == Backup.Dest.GDRIVE) { links.drive() }
                if (BackupDest.Dropbox.available) DestRow(Lu.Cloud, "Dropbox", L("Ваш акаунт Dropbox"), Color(0xFF3A8DFF), dest == Backup.Dest.DROPBOX) { links.dropbox() }
                DestRow(Lu.Folder, L("Папка"), L("На телефоні, SD-карті чи в іншому хмарному застосунку"), Color(0xFFF2B33D), dest == Backup.Dest.FOLDER) { links.folder() }
                DestRow(Lu.FolderOpen, L("Файл копії"), L("Файл .dvb з будь-якого місця"), Color(0xFF8E8BA6), false) { filePick.launch(arrayOf("*/*")) }
                val list = copies
                if (dest != Backup.Dest.NONE) when {
                    err != null -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(err!!, color = c.danger, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f)); TextButton({ attempt++ }) { Text(L("Ще раз")) }
                    }
                    list == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), color = c.accent) }
                    list.isEmpty() -> Text(L("Тут копій Dvoie немає. Спробуйте інше місце: можливо, їх робили в інший акаунт."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 12.dp))
                    else -> {
                        Text(L("Яку копію відновити?"), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        list.take(5).forEach { r ->
                            Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { Haptic.tick(view); pick = r }.padding(vertical = 9.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.RadioButton(pick == r, null, colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = c.accent, unselectedColor = c.secondary))
                                Text(prettyName(r.name) + if (r == list.first()) " · " + L("остання") else "", color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
                                if (r.size > 0) Text(Backup.human(r.size), color = c.secondary, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        BigAction(Lu.History, L("Відновити"), main = true, enabled = pick != null) { file = null; ask = true }
                    }
                }
            }
        }
    }
    if (ask) PasswordDialog(confirm = false, title = L("Пароль цієї копії"), onDismiss = { ask = false }) { pw ->
        ask = false; val u = file; val r = pick; val d = BackupDest.of(ctx)
        val open: suspend () -> java.io.InputStream = if (u != null) ({ ctx.contentResolver.openInputStream(u) ?: ua.dvoie.chat.data.say(L("Файл недоступний")) }) else if (r != null && d != null) ({ d.open(r) }) else return@PasswordDialog
        err = null; Backup.clearState(); startedIn = Backup.run
        startRestore(ctx, open, pw) { ok, text ->
            if (ok) {
                Haptic.confirm(view); ua.dvoie.chat.data.Repo.offerRestore(false)
                // копії й далі — туди ж і з тим самим паролем
                val app = ctx.applicationContext
                if (u == null && !Backup.hasPassword(app)) ua.dvoie.chat.data.Repo.scope.launch(Dispatchers.IO) { runCatching { Backup.setPassword(app, pw) } }
            } else { if (u != null || dest == Backup.Dest.NONE) Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).show() }
        }
    }
}

/** «dvoie-2026-11-18-0300.dvb» → «18.11.2026, 03:00». */
private fun prettyName(n: String): String {
    val m = Regex("dvoie-(\\d{4})-(\\d{2})-(\\d{2})-(\\d{2})(\\d{2})").find(n) ?: return n
    val (y, mo, d, h, mi) = m.destructured
    return "$d.$mo.$y, $h:$mi"
}

@Composable
private fun DestRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, tint: Color, selected: Boolean,
                    enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, if (enabled) tint else c.secondary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = if (enabled) c.text else c.secondary)
            Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (selected) Box(Modifier.size(24.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
            Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun Pill(label: String, sel: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalChat.current
    Text(label, color = if (sel) c.onBrand else c.text, fontSize = 14.sp, textAlign = TextAlign.Center,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
        modifier = modifier.clip(Rd.s).background(if (sel) c.brand else SolidColor(c.list)).clickable(onClick = onClick).padding(vertical = 9.dp))
}

@Composable
private fun PasswordDialog(confirm: Boolean, title: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    val c = LocalChat.current
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 6 && (!confirm || a == b)
    GlassDialog(onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(title) },
        text = {
            Column {
                if (confirm) Text(L("Щонайменше 6 символів. Без пароля відновити копію неможливо."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(bottom = 10.dp))
                OutlinedTextField(a, { a = it }, singleLine = true, label = { Text(L("Пароль")) },
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (confirm) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(b, { b = it }, singleLine = true, label = { Text(L("Ще раз")) }, isError = b.isNotEmpty() && a != b,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            }
        },
        confirmButton = { TextButton({ onOk(a) }, enabled = ok) { Text(L("Готово")) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } })
}
