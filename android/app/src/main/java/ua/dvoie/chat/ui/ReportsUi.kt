package ua.dvoie.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import ua.dvoie.chat.BuildConfig
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Feedback
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Net
import ua.dvoie.chat.data.Reports

/** Що сталося — словами людини, а не назвою з коду. */
internal fun reportTitle(i: Reports.Item): String = when (i.kind) {
    Reports.CRASH, Reports.NATIVE -> L("Застосунок неочікувано закрився")
    Reports.ANR -> L("Застосунок завис, і система його закрила")
    Reports.FREEZE -> L("Екран на кілька секунд завмер")
    Reports.LOWMEM -> L("Телефону забракло пам'яті")
    "kill" -> L("Система завершила роботу застосунку")
    else -> errTitle(i.where)
}

private fun errTitle(where: String): String {
    val w = where.removePrefix("unhandled:").substringBefore(':')
    return when {
        w.startsWith("deliver") -> L("Повідомлення або файл не надіслано з першої спроби")
        w.startsWith("download") || w == "media-fetch" -> L("Файл не завантажився")
        w.startsWith("call") || w == "ice" || w == "signals" || w.startsWith("signals-") || w == "signal" -> L("Дзвінок не з'єднався або перервався")
        w.startsWith("radio") -> L("Збій рації")
        w.startsWith("login") || w.startsWith("boot") -> L("Вхід виконано не з першої спроби")
        w.startsWith("push") || w.startsWith("inbox") -> L("Сповіщення надійшло із затримкою")
        w.startsWith("backup") || w.startsWith("restore") || w.startsWith("dropbox") || w.startsWith("drive") -> L("Збій резервної копії")
        w.startsWith("processIncoming") || w.startsWith("group-encrypt") || w.startsWith("sig") || w.startsWith("keys") -> L("Повідомлення не вдалося розшифрувати одразу")
        w.startsWith("export") || w.startsWith("import") || w.startsWith("prepare") || w.startsWith("compress") -> L("Файл не вдалося підготувати")
        w.startsWith("mesh") -> L("Збій мережі без інтернету")
        w.startsWith("geo") || w.startsWith("map") || w.startsWith("live") -> L("Збій геопозиції або карти")
        else -> L("Внутрішня помилка")
    }
}

/** Налаштування → «Звіти про збої»: що надсилається, чого там немає, перемикач і кожен звіт дослівно. */
@Composable
fun ReportsSettings(nav: NavController) {
    val c = LocalChat.current
    val view = LocalView.current
    val items by Reports.items.collectAsState()
    val online by Net.online.collectAsState()
    val on = Reports.enabled.value
    var opened by remember { mutableStateOf<Long?>(null) }

    Text(L("Якщо Dvoie закриється чи щось не спрацює, розробник одразу отримає технічний опис збою. Писати про це не обов'язково."),
        color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 12.dp))
    SettingsGroup(null) {
        ToggleItem(Lu.Bug, L("Надсилати автоматично"), if (on) L("Без імені, пошти й листування") else L("Збої лишаються тільки на цьому телефоні"), on, Color(0xFF14B8A6)) {
            Haptic.tick(view); Reports.setEnabled(it)
        }
        RowDivider()
        Fact(Lu.Check, Color(0xFF2ECC71), L("Що є у звіті"), L("Модель телефона, версії Android і Dvoie, місце збою в коді, стан мережі й пам'яті, назви останніх екранів і дій."))
        RowDivider()
        Fact(Lu.X, Color(0xFFE5484D), L("Чого там немає"), L("Повідомлень, фото, голосових, імен, номерів, геопозиції та назв чатів."))
    }
    SettingsGroup(L("Збої на цьому телефоні")) {
        if (items.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 22.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Lu.ShieldCheck, null, tint = c.online, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(8.dp))
            Text(L("Збоїв не було"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(L("Якщо щось піде не так, запис з'явиться тут."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        items.take(30).forEachIndexed { n, i ->
            if (n > 0) RowDivider()
            val open = opened == i.t
            Column(Modifier.fillMaxWidth().clickable { Haptic.tick(view); opened = if (open) null else i.t }.animateContentSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(if (i.fatal) Lu.CircleAlert else Lu.Wrench, if (i.fatal) Color(0xFFE5484D) else Color(0xFF8E8BA6))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(reportTitle(i), color = c.text, fontSize = 15.sp, lineHeight = 19.sp)
                        Text(dayLabel(i.t) + " · " + timeOf(i.t) + (if (i.n > 1) " · " + L("разів: {0}", i.n) else "") + " · " + when {
                            i.sent -> L("надіслано")
                            !on -> L("не надсилається")
                            !online -> L("чекає на інтернет")
                            else -> L("надсилається")
                        }, color = c.secondary, fontSize = 12.5.sp)
                    }
                    Icon(if (open) Lu.ChevronUp else Lu.ChevronDown, if (open) L("Згорнути") else L("Показати звіт"), tint = c.secondary, modifier = Modifier.size(18.dp))
                }
                if (open) FullReport(i)
            }
        }
    }
    SettingsGroup(null) {
        SettingsItem(Lu.Bug, L("Розповісти про помилку"), L("Кілька слів допоможуть знайти причину швидше"), Color(0xFF7C5CFF), divider = items.isNotEmpty()) {
            Feedback.open = Feedback.Kind.BUG; nav.navigate("settings/feedback")
        }
        if (items.isNotEmpty()) SettingsItem(Lu.TrashTwo, L("Очистити список"), L("Надіслані звіти це не відкликає"), Color(0xFF8E8BA6), chevron = false, divider = false) { Haptic.confirm(view); Reports.clear() }
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, text: String) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        IconTile(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
            Text(text, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** Звіт дослівно — саме те, що бачить розробник. */
@Composable
private fun FullReport(i: Reports.Item) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val text = remember(i) {
        listOf("Dvoie ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            "${i.kind} · ${i.where}", i.msg, i.stack, i.env).filter { it.isNotBlank() }.joinToString("\n\n")
    }
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(Rd.s).background(c.list)) {
        Box(Modifier.heightIn(max = 260.dp).horizontalScroll(rememberScrollState())) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(text, color = c.text, fontSize = 11.sp, lineHeight = 15.sp, fontFamily = FontFamily.Monospace, softWrap = false,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp))
            }
        }
        Text(L("Скопіювати"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(Rd.s).clickable {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dvoie", text))
            Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
        }.padding(horizontal = 14.dp, vertical = 11.dp))
    }
}

/** Після падіння чи зависання — одна спокійна картка над списком чатів. Не діалог: людина відкрила застосунок, щоб писати. */
@Composable
fun CrashCard(nav: NavController) {
    val c = LocalChat.current
    val view = LocalView.current
    val i = Reports.ask.value
    var last by remember { mutableStateOf(i) }
    if (i != null) last = i
    LaunchedEffect(i) { if (i != null) Metrics.count("crash_card") }
    AnimatedVisibility(i != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val x = last ?: return@AnimatedVisibility
        val on = Reports.enabled.value
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass(Rd.l, strong = true, depth = 10.dp).padding(16.dp)) {
            Text(if (x.kind == Reports.ANR) L("Минулого разу Dvoie завис") else L("Минулого разу Dvoie закрився сам"), color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(if (on) L("Технічний опис отримає розробник — без листування й імен. Якщо пам'ятаєте, що робили перед цим, напишіть кілька слів: так виправлять швидше.")
                else L("Звіти про збої вимкнено, тож розробник про це не знає. Повідомлення й файли на місці."),
                color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (on) L("Розповісти") else L("Увімкнути й надіслати"), color = c.onAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(Rd.s).background(c.accent).clickable {
                        Haptic.confirm(view); Reports.ask.value = null
                        if (on) { Feedback.open = Feedback.Kind.BUG; nav.navigate("settings/feedback") } else Reports.setEnabled(true)
                    }.padding(horizontal = 16.dp, vertical = 11.dp))
                Text(L("Закрити"), color = c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(Rd.s).clickable { Haptic.tick(view); Reports.ask.value = null }.padding(horizontal = 14.dp, vertical = 11.dp))
            }
        }
    }
}
