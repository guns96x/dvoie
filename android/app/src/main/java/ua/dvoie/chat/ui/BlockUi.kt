package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Blocks

/** Рядки в профілі співрозмовника: «Заблокувати / Розблокувати» і «Поскаржитися». */
@Composable
fun BlockReportRows(chatId: String, peerUid: String, peerName: String) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    var askBlock by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    val isBlocked = Blocks.isBlocked(peerUid)
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().glass(Rd.m, strong = true, depth = 10.dp)) {
        Text(if (isBlocked) L("Розблокувати") else L("Заблокувати"), color = if (isBlocked) c.accent else c.danger, fontSize = 16.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clickable {
                if (isBlocked) { Blocks.set(peerUid, false); Toast.makeText(ctx, L("{0} розблоковано", peerName), Toast.LENGTH_SHORT).show() } else askBlock = true
            }.padding(vertical = 13.dp))
        RowDivider()
        Text(L("Поскаржитися"), color = c.danger, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable { report = true }.padding(vertical = 13.dp))
    }
    if (askBlock) BlockAskDialog(peerUid, peerName) { askBlock = false }
    if (report) ReportDialog(chatId, peerUid, peerName) { report = false }
}

/** «Заблокувати X?» — з профілю співрозмовника й з меню учасника групи. */
@Composable
fun BlockAskDialog(peerUid: String, peerName: String, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    GlassDialog(onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(L("Заблокувати: {0}?", peerName)) },
        text = { Text(L("Повідомлення й дзвінки від цієї людини не надходитимуть. Вона не отримає сповіщення про блокування. Розблокувати можна тут само."), color = c.secondary) },
        confirmButton = { TextButton({ onDismiss(); Blocks.set(peerUid, true); Toast.makeText(ctx, L("{0} заблоковано", peerName), Toast.LENGTH_SHORT).show() }) {
            Text(L("Заблокувати"), color = c.danger, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } })
}

/** Скарга (вимога Google Play для спілкування людей): з профілю співрозмовника й з меню учасника групи. */
@Composable
fun ReportDialog(chatId: String, peerUid: String, peerName: String, onDismiss: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf(Blocks.Reason.SPAM) }
    var comment by remember { mutableStateOf("") }
    var evidence by remember { mutableStateOf(false) }
    var alsoBlock by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    GlassDialog(onDismissRequest = { if (!busy) onDismiss() }, containerColor = c.card,
        title = { Text(L("Скарга: {0}", peerName)) },
        text = {
            Column {
                Blocks.Reason.entries.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { reason = r }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(reason == r, { reason = r }, colors = RadioButtonDefaults.colors(selectedColor = c.accent))
                        Text(r.title, color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                BasicTextField(comment, { comment = it }, Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(Rd.s).background(c.list)
                    .padding(10.dp), textStyle = TextStyle(color = c.text, fontSize = 15.sp), cursorBrush = SolidColor(c.accent),
                    decorationBox = { inner -> if (comment.isEmpty()) Text(L("Що сталося (необов'язково)"), color = c.secondary, fontSize = 15.sp); inner() })
                Row(Modifier.fillMaxWidth().clickable { evidence = !evidence }, verticalAlignment = Alignment.Top) {   // прапорець — навпроти першого рядка, а не посеред абзацу
                    Checkbox(evidence, { evidence = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                    Text(L("Додати останні повідомлення від цієї людини як доказ"), color = c.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                }
                Row(Modifier.fillMaxWidth().clickable { alsoBlock = !alsoBlock }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(alsoBlock, { alsoBlock = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                    Text(L("Також заблокувати"), color = c.text, fontSize = 14.sp, lineHeight = 19.sp)
                }
                if (reason == Blocks.Reason.CHILD) Text(L("Якщо дитина в небезпеці — одразу телефонуйте 102 або пишіть у кіберполіцію (cyberpolice.gov.ua)."),
                    color = c.danger, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            TextButton({
                busy = true
                scope.launch {
                    runCatching { Blocks.report(chatId, peerUid, reason, comment, evidence) }
                        .onSuccess { got -> if (alsoBlock) Blocks.set(peerUid, true); Toast.makeText(ctx, if (got) L("Скаргу надіслано. Дякуємо") else L("Збережено. Надішлемо, щойно з'явиться інтернет"), Toast.LENGTH_LONG).show(); onDismiss() }
                        .onFailure { Toast.makeText(ctx, ua.dvoie.chat.data.human(it, "report-user"), Toast.LENGTH_LONG).show() }
                    busy = false
                }
            }, enabled = !busy) { Text(L("Надіслати"), color = c.danger, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(L("Скасувати")) } })
}
