package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.ai.Gemini
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.media.Transcribe

/**
 * «✨ ШІ…» з меню довгого тапу — що зробити саме з ЦИМ повідомленням.
 * Зверху цитата повідомлення, під нею — результат (варіанти відповіді картками або текст із кнопками «Відповісти цим»,
 * «Копіювати», «Ще раз»), нижче — плитки дій за типом повідомлення і поле «Своє прохання». У Google іде лише це
 * повідомлення й прохання (вартовий [rememberAiGuard]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiMessageSheet(m: Msg, peerName: String, onReply: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val guard = rememberAiGuard(m.chatId)
    var ask by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<List<String>?>(null) }
    var again by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun fail(e: Throwable) = Toast.makeText(ctx, e.message ?: L("Помилка ШІ"), Toast.LENGTH_LONG).show()

    /** Виконати прохання (текстом або голосом); результат — картка з «Відповісти цим», «Копіювати», «Ще раз». */
    fun run(prompt: String, audio: ByteArray? = null) {
        if (busy != null) return
        guard(AiUse.MESSAGE, !m.fromMe) {
            busy = L("Думаю…"); title = if (audio != null) L("Відповідь на голосове прохання") else "«" + prompt.take(60) + "»"; result = null; options = null
            again = { run(prompt, audio) }
            scope.launch {
                runCatching { Gemini.onMessage(ctx, m, prompt.ifBlank { L("Виконай моє прохання з голосового вкладення.") }, peerName, audio) }
                    .onSuccess { result = it.ifBlank { L("Немає відповіді") }; ask = "" }.onFailure { fail(it) }
                busy = null
            }
        }
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); runCatching { focus.requestFocus() } }
    fun replies() {
        if (busy != null) return
        guard(AiUse.MESSAGE, !m.fromMe) {
            busy = L("Пишу варіанти відповіді…"); title = L("Варіанти відповіді · тапніть, щоб вставити"); result = null; options = null
            again = { replies() }
            scope.launch {
                runCatching { Gemini.replyOptions(ctx, m, peerName) }.onSuccess { options = it.ifEmpty { null } }.onFailure { fail(it) }
                busy = null
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            // ---- шапка ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent.copy(alpha = 0.18f), c.accent2.copy(alpha = 0.18f)))),
                    contentAlignment = Alignment.Center) { AiSpark(Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(L("ШІ для повідомлення"), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text((if (m.fromMe) L("Ви") else peerName.ifBlank { L("Співрозмовник") }) + " · " + timeOf(m.ts), color = c.secondary, fontSize = 13.sp)
                }
            }
            // ---- цитата ----
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(c.list)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(c.brand))
                Text(m.text ?: m.transcript ?: when (m.type) { "image" -> L("📷 Фото"); "voice" -> L("🎤 Голосове"); "round" -> L("📹 Кружечок"); "video" -> L("🎬 Відео"); else -> L("Повідомлення@@одне") },
                    color = c.text.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
            }


            // ---- що зробити: одразу курсор; праворуч — мікрофон (затиснути й сказати) або «виконати» ----
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .border(1.dp, Brush.linearGradient(listOf(c.accent.copy(alpha = 0.6f), c.accent2.copy(alpha = 0.6f))), RoundedCornerShape(24.dp))
                .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(ask, { ask = it }, Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focus), maxLines = 4,
                    textStyle = TextStyle(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (ask.isNotBlank()) run(ask.trim()) }),
                    decorationBox = { inner -> if (ask.isEmpty()) Text(L("Скажіть або напишіть, що зробити"), color = c.secondary, fontSize = 16.sp); inner() })
                if (ask.isBlank()) AiMicButton(c.accent) { wav -> run("", wav) }
                else Box(Modifier.size(42.dp).clip(CircleShape).background(c.brand).clickable(enabled = busy == null) { Haptic.tick(view); run(ask.trim()) },
                    contentAlignment = Alignment.Center) { Icon(Lu.SendHorizontal, L("Виконати"), tint = Color.White, modifier = Modifier.size(19.dp)) }
            }

            // ---- результат ----
            AnimatedVisibility(busy != null || result != null || options != null, enter = fadeIn() + expandVertically()) {
                Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .border(1.dp, Brush.linearGradient(listOf(c.accent.copy(alpha = 0.5f), c.accent2.copy(alpha = 0.5f))), RoundedCornerShape(18.dp))
                    .padding(14.dp)) {
                    val b = busy
                    if (b != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AiSpark(Modifier.size(14.dp)); Spacer(Modifier.width(6.dp))
                            Text(b, color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(10.dp))
                        WritingLines()
                    } else {
                        Text(title, color = c.secondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        options?.let { list ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                list.forEach { o ->
                                    Text(o, color = c.text, fontSize = 15.sp, lineHeight = 20.sp,
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.list)
                                            .clickable { Haptic.confirm(view); onReply(o); onDismiss() }.padding(horizontal = 14.dp, vertical = 11.dp))
                                }
                            }
                        }
                        result?.let { r ->
                            SelectionContainer {
                                Column(Modifier.padding(bottom = 4.dp)) { Text(r, color = c.text, fontSize = 15.sp, lineHeight = 21.sp) }
                            }
                        }
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            result?.let { r ->
                                Pill(Icons.Rounded.Reply, L("Відповісти цим"), primary = true) { onReply(r); onDismiss() }
                                Pill(Icons.Rounded.ContentCopy, L("Копіювати")) {
                                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", r))
                                    Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
                                }
                            }
                            again?.let { a -> Pill(Icons.Rounded.Refresh, if (options != null) L("Інші") else L("Ще раз")) { a() } }
                        }
                    }
                }
            }

            Row(Modifier.padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = c.secondary, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(6.dp))
                Text(L("У Google іде лише це повідомлення й прохання — без наскрізного шифрування"), color = c.secondary, fontSize = 11.5.sp)
            }
        }
    }
}

/** Плитка дії: значок у кольоровому кружечку, назва, підпис. */
@Composable
private fun Tile(icon: ImageVector, title: String, sub: String, tint: Color, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(c.list).clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 11.dp).alpha(if (enabled) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if (primary) c.brand else SolidColor(c.list)).clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (primary) Color.White else c.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (primary) Color.White else c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** «Рядки, що пишуться» — поки Gemini думає. */
@Composable
internal fun WritingLines() {
    val c = LocalChat.current
    val t = rememberInfiniteTransition(label = "write")
    val a by t.animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        listOf(1f, 0.85f, 0.55f).forEach { w ->
            Box(Modifier.fillMaxWidth(w).height(11.dp).clip(RoundedCornerShape(6.dp)).background(c.secondary.copy(alpha = a * 0.5f)))
        }
    }
}
