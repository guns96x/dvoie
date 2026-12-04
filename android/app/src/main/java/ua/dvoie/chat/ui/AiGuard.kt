package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.ai.Gemini

/** Що саме піде в Google — для чесного попередження. */
enum class AiUse(val id: String, val title: String, val what: String) {
    VOICE("voice", L("Перетворити на текст"), L("звук цього повідомлення")),
    TEXT("text", L("Перекласти"), L("текст цього повідомлення")),
    PHOTO("photo", L("Текст із фото"), L("це фото")),
    SUMMARY("summary", L("Коротко про непрочитане"), L("тексти непрочитаних повідомлень цього чату")),
    DRAFT("draft", L("Обробити ваш текст"), L("ваш текст із поля вводу")),
    REPLY("reply", L("Підказати відповідь"), L("останні повідомлення цього чату")),
    MESSAGE("message", L("ШІ для повідомлення"), L("це повідомлення (текст, фото чи звук) і ваше прохання")),
    ASSIST("assist", L("Помічник"), L("ваше запитання, а також ті повідомлення й фото цього чату, які помічник сам вибере для відповіді")),
}

/**
 * Вартовий ШІ: КОЖНА дія з Gemini проходить тут. Порядок перевірок:
 *  1) захищений чат або заборона співрозмовника ([ChatSafety.aiBlocked]) — відмова;
 *  2) немає ключа — вікно підключення [GeminiKeyDialog];
 *  3) попередження: що саме піде в Google, що це БЕЗ наскрізного шифрування (лише HTTPS) і що на безкоштовному тарифі
 *     Google може зберігати й використовувати запит. Галочка «більше не питати» — окремо для кожного виду дії,
 *     скидається в Налаштування → «Помічник ШІ».
 * Повертає функцію `(вид, чи стосується повідомлень співрозмовника, дія)`.
 */
@Composable
fun rememberAiGuard(chatId: String?): (AiUse, Boolean, () -> Unit) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Pair<AiUse, () -> Unit>?>(null) }
    var needKey by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }

    fun proceed() {
        val (use, action) = pending ?: return
        if (!Gemini.hasKey(ctx)) { needKey = true; return }
        if (!AiPrefs.skip(ctx, use)) { ask = true; return }
        pending = null
        ua.dvoie.chat.data.Metrics.count("ai_" + use.id)
        action()
    }

    if (needKey) GeminiKeyDialog(onDismiss = { needKey = false; pending = null }) { needKey = false; proceed() }
    pending?.let { (use, _) ->
        if (ask) AiConsentDialog(use, onDismiss = { ask = false; pending = null }) {
            ask = false
            AiPrefs.setSkip(ctx, use, true)   // попередили один раз — далі без вікна (у смужці напис «через Google» видно завжди)
            val a = pending?.second; pending = null; a?.invoke()
        }
    }

    return remember(chatId) {
        { use, fromPeer, action ->
            val why = chatId?.let { ChatSafety.aiBlocked(it, fromPeer) }
            if (why != null) Toast.makeText(ctx, why, Toast.LENGTH_LONG).show()
            else { pending = use to action; proceed() }
        }
    }
}

@Composable
private fun AiConsentDialog(use: AiUse, onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = LocalChat.current
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text("✨ ${use.title}") },
        text = {
            Column {
                Text(L("Для цього {0} піде в Google Gemini.", use.what), color = c.text, fontSize = 15.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(10.dp))
                Bullet(L("Без наскрізного шифрування — лише захищене з'єднання з Google."))
                Bullet(L("На безкоштовному тарифі Google може зберігати запит і навчатися на ньому."))
                Bullet(L("Решта переписки лишається тільки на ваших телефонах."))
                Spacer(Modifier.height(6.dp))
                Text(L("Це попередження — один раз для цієї дії. Повернути: Налаштування → Помічник ШІ."), color = c.secondary, fontSize = 12.5.sp)
            }
        },
        confirmButton = { TextButton(onOk) { Text(L("Зрозуміло, далі"), fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } },
    )
}

@Composable
private fun Bullet(t: String) {
    val c = LocalChat.current
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("•  ", color = c.accent, fontSize = 14.sp)
        Text(t, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** «Більше не питати» для кожного виду дії. */
object AiPrefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("ai", Context.MODE_PRIVATE)
    fun skip(ctx: Context, use: AiUse) = sp(ctx).getBoolean("skip_${use.id}", false)
    fun setSkip(ctx: Context, use: AiUse, on: Boolean) = sp(ctx).edit().putBoolean("skip_${use.id}", on).apply()
    fun anySkipped(ctx: Context) = AiUse.entries.any { skip(ctx, it) }
    fun resetSkips(ctx: Context) = sp(ctx).edit().clear().apply()
}

/** Позначка під результатом ШІ: видно, що це зробив Gemini, а не людина. */
@Composable
fun AiLabel(text: String, color: Color) {
    Text("✨ $text · Gemini", color = color, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
}

/**
 * «Поскаржитися» на згенероване ШІ — вимога Google Play для застосунків із генеративним ШІ.
 * Розробнику йде лише цей фрагмент (без листування), див. Blocks.reportAi.
 */
@Composable
fun AiReportLink(kind: String, excerpt: String, color: Color) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = LocalChat.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var ask by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Text(L("Поскаржитися на відповідь ШІ"), color = color, fontSize = 12.sp,
        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable { ask = true }
            .padding(horizontal = 2.dp, vertical = 4.dp))
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false }, containerColor = c.card,
        title = { Text(L("Поскаржитися на відповідь ШІ?")) },
        text = { Text(L("Якщо відповідь образлива, небезпечна чи недоречна — повідомте нас. Надішлемо лише цей фрагмент, без вашого листування."), color = c.secondary) },
        confirmButton = {
            androidx.compose.material3.TextButton({
                ask = false
                scope.launch {
                    runCatching { ua.dvoie.chat.data.Blocks.reportAi(kind, excerpt) }
                        .onSuccess { android.widget.Toast.makeText(ctx, L("Дякуємо, скаргу надіслано"), android.widget.Toast.LENGTH_SHORT).show() }
                        .onFailure { android.widget.Toast.makeText(ctx, it.message ?: L("Не вдалося надіслати"), android.widget.Toast.LENGTH_SHORT).show() }
                }
            }) { Text(L("Надіслати")) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text(L("Скасувати")) } },
    )
}


/**
 * Власний значок помічника Dvoie: дві іскри — велика й маленька («двоє»), градієнт кольорів поточного стилю.
 * Свідомо НЕ логотип Google/Gemini.
 */
@Composable
fun AiSpark(modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.accent, c.accent2))
    androidx.compose.foundation.Canvas(modifier) {
        fun spark(cx: Float, cy: Float, r: Float) = androidx.compose.ui.graphics.Path().apply {
            // чотири промені з м'якою «талією» — іскра, а не зірка з логотипа
            val k = r * 0.22f
            moveTo(cx, cy - r)
            cubicTo(cx + k * 0.4f, cy - k, cx + k, cy - k * 0.4f, cx + r, cy)
            cubicTo(cx + k, cy + k * 0.4f, cx + k * 0.4f, cy + k, cx, cy + r)
            cubicTo(cx - k * 0.4f, cy + k, cx - k, cy + k * 0.4f, cx - r, cy)
            cubicTo(cx - k, cy - k * 0.4f, cx - k * 0.4f, cy - k, cx, cy - r)
            close()
        }
        val w = size.width
        drawPath(spark(w * 0.42f, w * 0.58f, w * 0.40f), brush)
        drawPath(spark(w * 0.80f, w * 0.20f, w * 0.18f), brush)
    }
}
