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
import ua.dvoie.chat.media.ExportSink
import ua.dvoie.chat.media.FolderSink
import ua.dvoie.chat.media.ZipSink
import ua.dvoie.chat.media.SaveToPhone

private fun css(c: Color): String =
    "rgba(${(c.red * 255).toInt()},${(c.green * 255).toInt()},${(c.blue * 255).toInt()},${"%.2f".format(java.util.Locale.US, c.alpha)})"

// бульбашки й шапка в темі напівпрозорі — змішуємо з фоном, щоб на сторінці вийшов той самий відтінок
private fun ChatColors.htmlTheme() = ChatHtml.Theme(dark, wallpaper.map(::css), css(header.compositeOver(bg.copy(alpha = 1f))), css(onHeader), outGradient.map(::css), css(textOut),
    css(metaOut), css(bubbleIn.compositeOver(bg.copy(alpha = 1f))), css(text), css(metaIn), css(accent), css(accentOut), css(Color.Black.copy(alpha = if (dark) 0.45f else 0.38f)))

/**
 * «Зберегти» виділене: назва папки → «Чат і файли» або «Лише файли» → Завантаження/Dvoie/<назва>, і зверху [SavedHint] «Відкрити».
 * Одним файлом (ZIP) — лише щоб поділитися. [msgs] — від старого до нового.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(chat: Chat?, msgs: List<Msg>, all: Map<String, Msg>, onClose: (done: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    val auto = remember { ChatExport.defaultName(chat) }
    var name by remember { mutableStateOf(auto) }

    fun close(done: Boolean) { job?.cancel(); onClose(done) }
    /** [sink] створюємо не на головному потоці: перевіряє, чи така папка вже є. */
    fun <S : ExportSink> run(html: Boolean, sink: () -> S, after: (S, ChatExport.Result) -> Unit) {
        if (job != null) return
        if (ChatExport.noSpace(ctx, msgs)) { Toast.makeText(ctx, L("Замало вільного місця на телефоні"), Toast.LENGTH_LONG).show(); return }
        progress = 0f
        val theme = c.htmlTheme()
        job = scope.launch {
            try {
                val s = withContext(Dispatchers.IO) { sink() }
                val r = ChatExport.build(ctx.applicationContext, s, chat, msgs, all, theme, html) { progress = it }
                job = null
                after(s, r)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { job = null; Repo.logError("export", e); Toast.makeText(ctx, L("Не вдалося зберегти"), Toast.LENGTH_LONG).show() }
        }
    }
    fun save(html: Boolean) = run(html, { FolderSink(ctx.applicationContext, ChatExport.safeName(name).ifBlank { auto }) }) { s, r ->
        SavedHint.state.value = SavedHint.Saved(s.name, r.files, r.skipped, r.page?.let { s.lastUri(it) })
        onClose(true)
    }
    fun share() {
        val f = ChatExport.zipFile(ctx, name)
        run(true, { ZipSink(f) }) { _, _ ->
            val uri = ChatExport.shareUri(ctx, f)
            val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("", uri)
            // файл ще читатиме інший застосунок — приберемо пізніше (Repo.startSync)
            runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
            onClose(true)
        }
    }
    var wanted by remember { mutableStateOf(true) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) save(wanted) else Toast.makeText(ctx, L("Без дозволу не вийде зберегти"), Toast.LENGTH_SHORT).show()
    }
    fun ask(html: Boolean) {
        if (SaveToPhone.needsPermission(ctx)) { wanted = html; perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) } else save(html)
    }

    GlassSheet(onDismissRequest = { close(false) }, containerColor = c.card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Text(L("Зберегти на телефон"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(L("Повідомлень: {0}", msgs.size) + remember(msgs) { ChatExport.sizeOf(msgs) }.let { if (it > 0) " · " + sizeText(it) else "" }, color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            androidx.compose.material3.OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), enabled = job == null, singleLine = true,
                label = { Text(L("Назва папки")) }, supportingText = { Text(L("Завантаження") + " / Dvoie") },
                trailingIcon = { if (name.isNotEmpty() && job == null) androidx.compose.material3.IconButton({ name = "" }) { androidx.compose.material3.Icon(Lu.X, L("Стерти назву"), tint = c.secondary) } })
        }
        if (job != null) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator({ progress }, Modifier.weight(1f), color = c.accent)
            TextButton({ job?.cancel(); job = null }) { Text(L("Скасувати")) }
        } else {
            SettingsItem(Lu.MessageCircle, L("Чат і файли"), L("Сторінка HTML — як у Dvoie, і папки"), c.accent) { ask(true) }
            SettingsItem(Lu.Folder, L("Лише файли"), L("Фото, відео, документи по папках"), Color(0xFFF2B33D)) { ask(false) }
            SettingsItem(Lu.Forward, L("Поділитися одним файлом"), L("ZIP — пошта, хмара, інший застосунок"), Color(0xFF2BB673), divider = false) { share() }
        }
        Text(L("Збережені файли не зашифровано: вони доступні кожному, хто має доступ до файлів телефона."),
            color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp).padding(top = 10.dp))
        Spacer(Modifier.height(28.dp))
    }
}
