package ua.dvoie.chat.ui

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.ChatExport
import ua.dvoie.chat.media.ChatHtml
import ua.dvoie.chat.media.SaveToPhone

private fun css(c: Color): String =
    "rgba(${(c.red * 255).toInt()},${(c.green * 255).toInt()},${(c.blue * 255).toInt()},${"%.2f".format(java.util.Locale.US, c.alpha)})"

// бульбашки й шапка в темі напівпрозорі — змішуємо з фоном, щоб на сторінці вийшов той самий відтінок
private fun ChatColors.htmlTheme() = ChatHtml.Theme(dark, wallpaper.map(::css), css(header.compositeOver(bg.copy(alpha = 1f))), css(onHeader), outGradient.map(::css), css(textOut),
    css(metaOut), css(bubbleIn.compositeOver(bg.copy(alpha = 1f))), css(text), css(metaIn), css(accent), css(accentOut), css(Color.Black.copy(alpha = if (dark) 0.45f else 0.38f)))

/** «Зберегти архівом»: вибір вигляду → пакування з поступом → зберегти на телефон або поділитися. [msgs] — від старого до нового. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(chat: Chat?, msgs: List<Msg>, all: Map<String, Msg>, onClose: (done: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<ChatExport.Result?>(null) }
    var shared by remember { mutableStateOf(false) }

    fun close(done: Boolean) {
        job?.cancel()
        // поділились — файл ще читає інший застосунок: приберемо пізніше (Repo.startSync)
        if (!shared) Repo.scope.launch { ChatExport.cleanup(ctx.applicationContext) }
        onClose(done)
    }
    fun pack(html: Boolean) {
        if (ChatExport.noSpace(ctx, msgs)) { Toast.makeText(ctx, L("Замало вільного місця на телефоні"), Toast.LENGTH_LONG).show(); return }
        progress = 0f
        job = scope.launch {
            try { result = ChatExport.build(ctx.applicationContext, chat, msgs, all, c.htmlTheme(), html) { progress = it } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Repo.logError("export", e); Toast.makeText(ctx, L("Не вдалося створити архів"), Toast.LENGTH_LONG).show() }
            job = null
        }
    }
    fun save(r: ChatExport.Result) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { SaveToPhone.saveDoc(ctx, r.file, "application/zip") }
            Toast.makeText(ctx, if (ok) L("Збережено в «{0}» → Dvoie", L("Завантаження")) else L("Не вдалося зберегти"), Toast.LENGTH_LONG).show()
            if (ok) close(true)
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) result?.let { save(it) } else Toast.makeText(ctx, L("Без дозволу не вийде зберегти"), Toast.LENGTH_SHORT).show()
    }

    GlassSheet(onDismissRequest = { close(result != null) }, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Text(L("Зберегти архівом"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            val r = result
            Text(
                if (r != null) L("Готово: {0}, файлів: {1}", sizeText(r.file.length()), r.files) + (if (r.skipped > 0) ". " + L("Немає на телефоні: {0}", r.skipped) else "")
                else L("Повідомлень: {0}", msgs.size),
                color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        }
        val r = result
        when {
            job != null -> Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator({ progress }, Modifier.weight(1f), color = c.accent)
                TextButton({ job?.cancel(); job = null }) { Text(L("Скасувати")) }
            }
            r != null -> {
                SettingsItem(Lu.Download, L("Зберегти на телефон"), L("Завантаження") + " → Dvoie", c.accent) {
                    if (SaveToPhone.needsPermission(ctx)) perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else save(r)
                }
                SettingsItem(Lu.Forward, L("Поділитися"), L("Пошта, хмара, інший застосунок"), Color(0xFF2BB673), divider = false) {
                    val uri = ChatExport.shareUri(ctx, r.file)
                    val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = ClipData.newRawUri("", uri)
                    runCatching { ctx.startActivity(Intent.createChooser(send, null)); shared = true }
                }
            }
            else -> {
                SettingsItem(Lu.MessageCircle, L("Чат і файли"), L("Сторінка HTML — як у Dvoie, і папки"), c.accent) { pack(true) }
                SettingsItem(Lu.Folder, L("Лише файли"), L("Фото, відео, документи по папках"), Color(0xFFF2B33D), divider = false) { pack(false) }
            }
        }
        Text(L("Архів не зашифрований: його прочитає кожен, хто матиме файл. Сторінку чату відкривайте після розпакування."),
            color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp).padding(top = 10.dp))
        Spacer(Modifier.height(28.dp))
    }
}
