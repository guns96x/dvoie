package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.ai.Gemini
import ua.dvoie.chat.data.Msg

/** Повідомлення, схоже на іншомовне: переважно латиниця чи інша не-кирилична абетка (кирилицю не чіпаємо). */
fun looksForeign(t: String?): Boolean {
    if (t == null) return false
    val clean = t.replace(Regex("https?://\\S+|@\\w+"), "")
    var letters = 0; var latin = 0; var other = 0
    clean.forEach { ch ->
        if (!ch.isLetter()) return@forEach
        letters++
        when (Character.UnicodeBlock.of(ch)) {
            Character.UnicodeBlock.CYRILLIC, Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY -> {}
            Character.UnicodeBlock.BASIC_LATIN, Character.UnicodeBlock.LATIN_1_SUPPLEMENT, Character.UnicodeBlock.LATIN_EXTENDED_A,
            Character.UnicodeBlock.LATIN_EXTENDED_B -> latin++
            else -> other++
        }
    }
    return letters >= 10 && (latin + other) > letters * 0.6
}

/**
 * Рядок перекладу під текстом бульбашки: «Перекласти» (для іншомовних вхідних — одразу видно), а після перекладу —
 * перемикач «Оригінал / Переклад». Сам переклад зберігається в Msg.translation.
 */
@Composable
fun AiTranslateRow(m: Msg, out: Boolean, meta: Color) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val working = Gemini.translating[m.id] == true
    @Suppress("UNUSED_VARIABLE") val kv = Gemini.keyVersion.intValue
    val offer = m.translation == null && !m.fromMe && looksForeign(m.text) && Gemini.hasKey(ctx) &&
        ChatSafety.aiBlocked(m.chatId, true) == null
    if (!working && m.translation == null && !offer) return
    val guard = rememberAiGuard(m.chatId)
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            working -> {
                CircularProgressIndicator(Modifier.size(11.dp), color = meta, strokeWidth = 1.5.dp)
                Spacer(Modifier.width(6.dp)); Text(L("Перекладаю…"), color = meta, fontSize = 12.5.sp)
            }
            m.translation != null -> {
                val orig = Gemini.showOriginal[m.id] == true
                Text(if (orig) L("✨ Показати переклад") else L("✨ Переклад · оригінал"), color = meta, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { if (orig) Gemini.showOriginal.remove(m.id) else Gemini.showOriginal[m.id] = true }
                        .padding(vertical = 2.dp))
            }
            else -> Text(L("🌐 Перекласти"), color = if (out) meta else LocalChat.current.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                    guard(AiUse.TEXT, !m.fromMe) {
                        Gemini.translating[m.id] = true
                        scope.launch {
                            runCatching { Gemini.translateIncoming(ctx, m) }.onFailure { Toast.makeText(ctx, it.message ?: L("Помилка ШІ"), Toast.LENGTH_LONG).show() }
                            Gemini.translating.remove(m.id)
                        }
                    }
                }.padding(vertical = 2.dp))
        }
    }
}
