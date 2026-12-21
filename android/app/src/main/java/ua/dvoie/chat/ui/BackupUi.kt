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

    // --- підключення сховищ ---
    val folderPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            val label = runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { L("Корінь сховища") } }.getOrDefault(L("Папка"))
            Backup.setFolder(ctx, uri.toString(), label); Backup.setDest(ctx, Backup.Dest.FOLDER)
        }
    }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val ok = res.resultCode == Activity.RESULT_OK && runCatching {
            Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data).accessToken != null
        }.getOrDefault(false)
        if (ok) { ctx.getSharedPreferences("backup", 0).edit().putBoolean("gdrive", true).apply(); Backup.setDest(ctx, Backup.Dest.GDRIVE) }
        else toast(L("Google Диск не підключено"))
    }
    fun connectDrive() = scope.launch {
        runCatching { Identity.getAuthorizationClient(ctx).authorize(BackupDest.Drive.request()).await() }
            .onSuccess { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) driveConsent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                else { ctx.getSharedPreferences("backup", 0).edit().putBoolean("gdrive", true).apply(); Backup.setDest(ctx, Backup.Dest.GDRIVE) }
            }
            .onFailure { toast(L("Google Диск: {0}", it.message)) }
    }
    val filePick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) restoreFrom = { ctx.contentResolver.openInputStream(uri) ?: error(L("Файл недоступний")) }
    }

    // короткий пояснювальний рядок — без окремої картки
    Text(L("Резервна копія зберігається у вашому сховищі та захищена вашим паролем. Dvoie і хмарний сервіс не можуть її прочитати."),
        color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 12.dp))

    SettingsGroup(L("Куди зберігати")) {
        DestRow(Lu.HardDriveUpload, L("Google Диск"), if (dest == Backup.Dest.GDRIVE) L("Підключено · папка «Dvoie — резервні копії»") else L("Ваш акаунт Google"), Color(0xFF2BB673),
            dest == Backup.Dest.GDRIVE) { connectDrive() }
        // Dropbox — лише якщо в збірці є ключ застосунку (інакше раніше висів неробочий пункт «Ще не налаштовано»)
        val dbx = BackupDest.Dropbox.available
        if (dbx || dest == Backup.Dest.DROPBOX) {
        RowDivider()
        DestRow(Lu.Cloud, "Dropbox", when {
            !dbx -> L("Ще не налаштовано в цій версії")
            dest == Backup.Dest.DROPBOX -> L("Підключено · Apps/Dvoie")
            else -> L("Ваш акаунт Dropbox")
        }, Color(0xFF3A8DFF), dest == Backup.Dest.DROPBOX, enabled = dbx) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BackupDest.Dropbox.authUrl(ctx)))) }
                .onFailure { toast(L("Немає браузера для входу в Dropbox")) }
        }
        }
        RowDivider()
        DestRow(Lu.Folder, L("Папка"), if (dest == Backup.Dest.FOLDER) (Backup.folderLabel(ctx) ?: L("Вибрано")) else L("На телефоні, SD-карті чи в іншому хмарному застосунку"),
            Color(0xFFF2B33D), dest == Backup.Dest.FOLDER) { folderPick.launch(null) }
        if (dest != Backup.Dest.NONE) {
            RowDivider()
            Text(L("Вимкнути резервні копії"), color = Color(0xFFE5484D), fontSize = 15.sp, textAlign = TextAlign.Center,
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
            SettingsItem(Lu.Clock, L("О котрій"), L("%02d:00 — коли телефон зазвичай на зарядці").format(Backup.hour(ctx)), Color(0xFF6C5CE7)) { hourDialog = true }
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
    }

    SettingsGroup(null) {
        val working = st as? Backup.State.Working
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            val ready = dest != Backup.Dest.NONE && Backup.hasPassword(ctx)
            Box(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp))
                    .background(if (ready && working == null) c.brand else SolidColor(c.list))
                    .clickable(enabled = ready && working == null) {
                        Haptic.confirm(view)
                        scope.launch { Backup.runNow(ctx.applicationContext)?.let { toast(it) } }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (working != null) L("Створюю копію…") else L("Створити копію зараз"), color = if (ready && working == null) Color.White else c.secondary,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!ready) Text(if (dest == Backup.Dest.NONE) L("Спершу виберіть, куди зберігати") else L("Спершу задайте пароль копії"),
                color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            if (working != null) {
                Spacer(Modifier.height(10.dp))
                Text(working.step, color = c.secondary, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                working.progress?.let { p -> LinearProgressIndicator({ p }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider) }
                    ?: LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.divider)
            } else {
                val last = Backup.lastOk(ctx)
                val err = Backup.lastError(ctx)
                Spacer(Modifier.height(8.dp))
                if (st is Backup.State.Done) Text((st as Backup.State.Done).message, color = Color(0xFF2BB673), fontSize = 13.sp)
                else if (err != null) Text(L("Остання спроба не вдалась: {0}", err), color = Color(0xFFE5484D), fontSize = 13.sp)
                if (last > 0) Text(L("Остання копія: {0} о {1} · {2}", dayLower(dayLabel(last)), timeOf(last), Backup.human(Backup.lastSize(ctx))), color = c.secondary, fontSize = 13.sp)
            }
        }
    }

    SettingsGroup(L("Відновлення")) {
        SettingsItem(Lu.History, L("Відновити з копії"), if (dest == Backup.Dest.NONE) L("Спершу підключіть сховище з копіями") else L("Вибрати копію в «{0}»", dest.title),
            Color(0xFF2BB673)) {
            val d = BackupDest.of(ctx) ?: return@SettingsItem
            loadingCopies = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { d.list() } }
                    .onSuccess { copies = it; if (it.isEmpty()) toast(L("Копій у сховищі ще немає")) }
                    .onFailure { toast(it.message ?: L("Не вдалося отримати список копій")) }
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
        scope.launch { Backup.setPassword(ctx, pw); toast(L("Пароль копії збережено")) }
    }
    if (hourDialog) {
        val tp = androidx.compose.material3.rememberTimePickerState(Backup.hour(ctx), 0, is24Hour = true)
        GlassDialog(onDismissRequest = { hourDialog = false }, containerColor = c.card,
            title = { Text(L("О котрій робити копію")) },
            text = { androidx.compose.material3.TimePicker(tp) },
            confirmButton = { TextButton({ Backup.setOptions(ctx, hour = tp.hour); hourDialog = false }) { Text(L("Готово")) } },
            dismissButton = { TextButton({ hourDialog = false }) { Text(L("Скасувати")) } })
    }
    copies?.takeIf { it.isNotEmpty() }?.let { list ->
        GlassDialog(onDismissRequest = { copies = null }, containerColor = c.card,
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
            // Відновлення — у фоні застосунку, а не екрана: вийшли з налаштувань посеред відновлення — воно однаково
            // доходить до кінця (раніше обривалося, і переписка лишалася відновленою наполовину).
            val app = ctx.applicationContext
            Toast.makeText(app, L("Відновлюю копію… Можна закрити цей екран"), Toast.LENGTH_SHORT).show()
            ua.dvoie.chat.data.Repo.scope.launch {
                val r = runCatching { withContext(Dispatchers.IO) { open().use { Backup.restore(app, it, pw) } } }
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, r.getOrElse { it.message ?: L("Не вдалося відновити") }, Toast.LENGTH_LONG).show()
                }
            }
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
            Text(sub, color = c.secondary, fontSize = 13.sp)
        }
        if (selected) Box(Modifier.size(24.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
            Icon(Lu.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun Pill(label: String, sel: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalChat.current
    Text(label, color = if (sel) Color.White else c.text, fontSize = 14.sp, textAlign = TextAlign.Center,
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
                if (confirm) Text(L("Щонайменше 6 символів. Без пароля відновити копію неможливо."), color = c.secondary, fontSize = 13.sp,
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
