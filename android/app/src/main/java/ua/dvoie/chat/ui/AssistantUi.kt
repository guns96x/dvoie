package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.ai.Assistant
import ua.dvoie.chat.media.Transcribe
import ua.dvoie.chat.media.VoiceRecorder

/**
 * ✨ Розумний пошук по всіх чатах (зі списку чатів): питання своїми словами — текстом або голосом → коротка відповідь
 * і знайдені повідомлення (з ким, коли, уривок). Тап — відкрити чат саме на цьому повідомленні. Не «чат з ботом».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantSheet(chatId: String?, peerName: String, onJump: (String) -> Unit, @Suppress("UNUSED_PARAMETER") onInsert: ((String) -> Unit)?, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var step by remember { mutableStateOf<String?>(null) }
    var answer by remember { mutableStateOf<Assistant.Turn?>(null) }
    var found by remember { mutableStateOf<List<ua.dvoie.chat.data.Msg>>(emptyList()) }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val guard = rememberAiGuard(chatId)
    LaunchedEffect(Unit) { names = ua.dvoie.chat.data.Repo.dao.chats().associate { it.chatId to it.peerName } }

    fun ask(question: String?, wav: ByteArray?) {
        if (step != null) return
        guard(AiUse.ASSIST, true) {
            step = L("Шукаю…"); answer = null; found = emptyList()
            scope.launch {
                val r = runCatching { Assistant.ask(ctx.applicationContext, chatId, peerName, emptyList(), question, wav) { s -> step = s } }
                step = null
                r.onSuccess { t -> answer = t; found = t.refs.mapNotNull { ua.dvoie.chat.data.Repo.dao.msg(it) } }
                    .onFailure { answer = Assistant.Turn(false, "⚠️ " + (it.message ?: L("Не вдалося"))) }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AiSpark(Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(L("Розумний пошук"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Text(L("По всіх чатах · через Google, без наскрізного шифрування"), color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text(L("Що знайти чи підрахувати?")) },
                    singleLine = true, shape = RoundedCornerShape(22.dp),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (input.isNotBlank()) ask(input.trim(), null) }))
                Spacer(Modifier.width(6.dp))
                if (input.isNotBlank()) Box(Modifier.size(48.dp).clip(CircleShape).background(c.brand).clickable { Haptic.tick(view); ask(input.trim(), null) },
                    contentAlignment = Alignment.Center) { Icon(Lu.Search, L("Шукати"), tint = Color.White, modifier = Modifier.size(22.dp)) }
                else AiMicButton(c.accent) { wav -> ask(null, wav) }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 460.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                if (step == null && answer == null) item {
                    Column {
                        listOf(L("Хто й коли надсилав мені адресу?"), L("Що мені писали про роботу цього тижня?"), L("Знайди номер накладної"),
                            L("Що я пообіцяв зробити і кому?")).forEach { ex ->
                            Text(ex, color = c.accent, fontSize = 14.sp, modifier = Modifier.padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
                                .background(c.list).clickable { input = ex; ask(ex, null) }.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
                step?.let { st -> item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = c.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp)); Text(st, color = c.secondary, fontSize = 14.sp)
                    }
                } }
                answer?.let { a -> item {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        AiLabel(L("Відповідь"), c.secondary)
                        Text(a.text, color = c.text, fontSize = 15.sp, lineHeight = 20.sp)
                        AiReportLink("search", a.text, c.secondary)
                    }
                } }
                items(found, key = { it.id }) { m ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(c.list)
                        .clickable { onDismiss(); onJump(m.id) }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text((if (m.fromMe) L("Ви → ") else "") + (names[m.chatId] ?: L("Чат")) + " · " + dayLabel(m.ts).lowercase() + " " + timeOf(m.ts),
                            color = c.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        Text((m.text ?: m.transcript ?: m.fileName ?: if (m.type == "image") L("📷 Фото") else m.type).take(160), color = c.text, fontSize = 14.sp, maxLines = 2)
                    }
                }
            }
            Spacer(Modifier.heightIn(min = 8.dp))
        }
    }
}

/** Куди перейти після відкриття чату (помічник у списку чатів → «Перейти»). */
/** Відкрити чат саме на цьому повідомленні (розумний пошук, нагадування). Стан Compose — спрацьовує й у вже відкритому чаті. */
object AiJump { var pending by androidx.compose.runtime.mutableStateOf<String?>(null) }

/** Кнопка «затисніть і питайте голосом» — записує запитання й віддає WAV 16 кГц (для розумного пошуку). */
@Composable
fun AiMicButton(tint: Color, onAudio: (ByteArray) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val rec = remember { VoiceRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (recording) Color(0xFFE5484D) else Color.Transparent)
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    micPerm.launch(Manifest.permission.RECORD_AUDIO); return@detectTapGestures
                }
                Haptic.long(view)
                if (runCatching { rec.start("ai_" + System.currentTimeMillis()) }.isFailure) return@detectTapGestures
                recording = true
                val released = tryAwaitRelease()
                recording = false
                val dur = rec.stop(); val f = rec.file
                if (!released || f == null || dur < 700) { f?.delete(); if (released) Toast.makeText(ctx, L("Затисніть і говоріть"), Toast.LENGTH_SHORT).show(); return@detectTapGestures }
                scope.launch {
                    val wav = runCatching { withContext(Dispatchers.IO) { Transcribe.wav16k(f.path) } }.getOrNull()
                    f.delete()
                    if (wav != null) onAudio(wav) else Toast.makeText(ctx, L("Не вдалося записати"), Toast.LENGTH_SHORT).show()
                }
            })
        }, contentAlignment = Alignment.Center) {
        Icon(Lu.Mic, L("Затисніть і питайте голосом"), tint = if (recording) Color.White else tint, modifier = Modifier.size(21.dp))
    }
}
