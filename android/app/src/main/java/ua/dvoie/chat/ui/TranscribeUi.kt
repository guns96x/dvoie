package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.ai.Gemini
import ua.dvoie.chat.media.Transcribe

/** Чи можна розшифрувати це повідомлення: голосове, кружечок чи відео, вже на телефоні, ще без тексту. */
fun canTranscribe(m: Msg) = !m.once && m.type in setOf("voice", "round", "video") && m.localPath != null && m.dl == 0 && m.transcript == null &&
    !(m.fromMe && m.status == 0)

/** Кругла кнопка «в текст». Немає ключа — спершу вікно підключення [GeminiKeyDialog]. Логіка — media/Transcribe.kt. */
@Composable
fun TranscribeButton(m: Msg, tint: Color, bg: Color, size: Dp = 34.dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val guard = rememberAiGuard(m.chatId)
    val working = Transcribe.busy.containsKey(m.id)
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(enabled = !working) {
        Haptic.tick(view)
        guard(AiUse.VOICE, !m.fromMe) { Transcribe.run(ctx, m) { err -> Toast.makeText(ctx, err, Toast.LENGTH_LONG).show() } }
    }, contentAlignment = Alignment.Center) {
        if (working) CircularProgressIndicator(Modifier.size(size * 0.5f), color = tint, strokeWidth = 2.dp)
        else Icon(Lu.Type, L("Перетворити на текст"), tint = tint, modifier = Modifier.size(size * 0.52f))
    }
}

/** Текст розшифровки під повідомленням; тап — згорнути/розгорнути. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun TranscriptText(m: Msg, color: Color, modifier: Modifier = Modifier, onLong: () -> Unit = {}) {
    val t = m.transcript ?: return
    var open by remember(m.id) { mutableStateOf(true) }
    // Тап згортає/розгортає, довге натискання — меню повідомлення (як по всій бульбашці)
    Column(modifier.widthIn(max = 260.dp).combinedClickable(onClick = { open = !open }, onLongClick = onLong).padding(vertical = 2.dp)) {
        AiLabel(L("Розшифровка"), color.copy(alpha = 0.6f))
        Text(if (open || t.length <= 70) t else t.take(70) + "…", color = color, fontSize = 14.sp, lineHeight = 18.sp)
    }
}

/**
 * Підключення власного безкоштовного ключа Gemini: відкрити Google AI Studio → увійти своїм Google-акаунтом →
 * «Create API key» → скопіювати → повернутись (ключ підхоплюється з буфера) → перевіряємо й зберігаємо.
 */
@Composable
fun GeminiKeyDialog(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var manual by remember { mutableStateOf(false) }
    fun save(k: String) {
        busy = true; err = null
        scope.launch {
            val e = Gemini.saveKey(ctx, k)
            busy = false
            if (e == null) { Toast.makeText(ctx, L("Готово — Gemini підключено"), Toast.LENGTH_SHORT).show(); onSaved() } else { err = e; manual = true; key = k }
        }
    }
    fun clip(): String? = runCatching {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
    }.getOrNull()?.takeIf { it.startsWith("AIza") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = c.card,
        title = { Text(L("✨ Помічник ШІ")) },
        text = {
            Column {
                Text(L("Безкоштовно, через Gemini від Google — ліміти ваші особисті. Один раз:"), color = c.secondary, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Text(L("1. Натисніть кнопку нижче\n2. На сторінці Google — «Create API key», потім «Copy»\n3. Поверніться в Dvoie — решту зробимо самі"),
                    color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
                Spacer(Modifier.height(10.dp))
                Text(if (busy) L("Перевіряю ключ…") else L("Отримати ключ у Google"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.brand)
                        .clickable { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Gemini.KEY_PAGE))) } }
                        .padding(vertical = 12.dp))
                Spacer(Modifier.height(10.dp))
                // поле — запасний шлях, якщо буфер не спрацював
                if (manual) OutlinedTextField(key, { key = it; err = null }, singleLine = true, label = { Text(L("Ключ (AIza…)")) },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { TextButton({ clip()?.let { key = it; err = null } }) { Text(L("Вставити")) } })
                else Text(L("Вставити ключ вручну"), color = c.accent, fontSize = 13.sp, modifier = Modifier.clickable { manual = true }.padding(vertical = 4.dp))
                err?.let { Text(it, color = Color(0xFFE5484D), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(8.dp))
                Text(L("Помічник уміє: голос у текст, переклад, текст із фото, пошук і підрахунки в чаті. Перед кожною дією Dvoie скаже, ") +
                    L("що саме піде в Google — без наскрізного шифрування. Решта переписки, як і раніше, шифрується наскрізно."),
                    color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        },
        confirmButton = {
            if (manual) TextButton({ save(key) }, enabled = !busy && key.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(L("Зберегти"))
            }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(L("Скасувати")) } },
    )
    // повернулись із браузера з ключем у буфері — підставляємо самі
    androidx.compose.runtime.DisposableEffect(Unit) {
        val owner = (ctx as? androidx.lifecycle.LifecycleOwner)
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !busy) clip()?.takeIf { it != key || err == null }?.let { save(it) }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }
}

/** Налаштування → «Помічник ШІ»: ключ Gemini, що вміє, безпека. */
@Composable
fun VoiceTextSettings() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val v = Gemini.keyVersion.intValue
    var dialog by remember { mutableStateOf(false) }
    var skipTick by remember { mutableStateOf(0) }
    val has = Gemini.hasKey(ctx)
    Text(L("Помічник працює на Gemini від Google — безкоштовно, у межах ваших власних лімітів (ключ у кожного свій). ") +
        L("Нічого не відбувається саме: лише коли ви натиснули."), color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp,
        modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 12.dp))
    SettingsGroup(L("Ключ Gemini")) {
        SettingsItem(if (has) Icons.Rounded.Key else Icons.Rounded.RecordVoiceOver, if (has) L("Підключено") else L("Підключити безкоштовно"),
            if (has) L("Ключ {0} · натисніть, щоб замінити", Gemini.keyHint(ctx)) else L("Хвилина в Google AI Studio — і готово"),
            Color(0xFF2BB673)) { dialog = true }
        SettingsItem(Icons.Rounded.OpenInNew, L("Мої ключі в Google AI Studio"), L("Переглянути ліміти чи видалити ключ"), Color(0xFF3A8DFF), divider = has) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Gemini.KEY_PAGE))) }
        }
        if (has) SettingsItem(Icons.Rounded.Delete, L("Прибрати ключ з телефона"), L("Помічник вимкнеться"), Color(0xFFE5484D), chevron = false, divider = false) {
            Gemini.removeKey(ctx)
        }
    }
    SettingsGroup(L("Що вміє")) {
        listOf(
            L("Переклад") to L("під іншомовними повідомленнями — «Перекласти» в один тап; переклад стає на місце тексту"),
            L("Підказати відповідь") to L("іскра в полі вводу → три варіанти у вашій манері"),
            L("Допомогти написати") to L("іскра з текстом у полі: виправити, перекласти, тепліше, ввічливіше, коротше, написати за описом"),
            L("Розумний пошук") to L("пошук у чаті → ✨: «скільки я витратив за чеками», «де адреса»; або іскра в списку чатів"),
            L("Голос у текст") to L("кнопка «Т» біля голосових, кружечків і відео"),
            L("Текст із фото") to L("довгий тап по фото → «Текст із фото»"),
        ).forEach { (t, d) ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("✨ $t", color = c.text, fontSize = 15.sp)
                Text(d, color = c.secondary, fontSize = 13.sp)
            }
        }
    }
    SettingsGroup(L("Безпека")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(L("Перед першим використанням кожної дії Dvoie попереджає, що саме піде в Google. Це єдиний випадок, коли вміст залишає телефон: ") +
                L("без наскрізного шифрування, лише захищене з'єднання. На безкоштовному тарифі Google може зберігати запити й навчатися на них."),
                color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(L("У захищеному чаті (без скріншотів) ШІ вимкнено для обох. Співрозмовник може заборонити ШІ для своїх повідомлень: ") +
                L("меню чату → «Заборонити ШІ для моїх повідомлень»."), color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
        @Suppress("UNUSED_EXPRESSION") skipTick
        if (AiPrefs.anySkipped(ctx)) {
            RowDivider()
            SettingsItem(Icons.Rounded.Key, L("Показати попередження знову"), L("Перед наступним використанням кожної дії"), Color(0xFFF2B33D),
                chevron = false, divider = false) { AiPrefs.resetSkips(ctx); skipTick++ }
        }
    }
    if (dialog) GeminiKeyDialog(onDismiss = { dialog = false }) { dialog = false }
}

/** ✨ Текст із фото: розпізнаємо через Gemini (згоду вже дав вартовий) і даємо скопіювати. */
@Composable
fun OcrDialog(m: Msg, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    var res by remember(m.id) { mutableStateOf<String?>(null) }
    var err by remember(m.id) { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(m.id) {
        runCatching { ua.dvoie.chat.ai.Gemini.ocr(ctx, m.localPath!!) }.onSuccess { res = it }.onFailure { err = it.message ?: L("Не вдалося") }
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(L("✨ Текст із фото")) },
        text = {
            when {
                err != null -> Text(err!!, color = Color(0xFFE5484D))
                res == null -> androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.size(10.dp)); Text(L("Читаю фото…"), color = c.secondary)
                }
                else -> androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) { Text(res!!, color = c.text, fontSize = 15.sp, lineHeight = 21.sp) }
                }
            }
        },
        confirmButton = {
            if (res != null) TextButton({
                (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("text", res))
                Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show(); onDismiss()
            }) { Text(L("Копіювати")) }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Закрити")) } },
    )
}

