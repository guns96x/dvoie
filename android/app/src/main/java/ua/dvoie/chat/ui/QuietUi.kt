package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import androidx.compose.material.icons.rounded.*
import android.content.ComponentName
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Налаштування → «Тихий режим» (логіка — [Quiet]). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QuietSettings() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    var pick by remember { mutableStateOf<Int?>(null) }   // 0 — початок, 1 — кінець
    val on = Quiet.active()

    SettingsGroup(null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(androidx.compose.material.icons.Icons.Rounded.Bedtime, if (on) Color(0xFF6C5CE7) else Color(0xFF8E8BA6))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (on) L("Тиша") else L("Звичайний режим"), fontSize = 16.sp, color = c.text, fontWeight = FontWeight.SemiBold)
                Text(Quiet.label(), color = c.secondary, fontSize = 13.sp)
            }
        }
        RowDivider()
        Text(L("Без звуку, вібрації й підсвічування — сповіщення тихо лягають у шторку."),
            color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val now = System.currentTimeMillis()
            listOf(L("1 год") to now + 3_600_000L, L("8 год") to now + 8 * 3_600_000L, L("Доки не вимкну") to Long.MAX_VALUE).forEach { (l, until) ->
                Chip(l, Quiet.manualUntil.longValue == until, Modifier.weight(if (until == Long.MAX_VALUE) 1.6f else 1f)) { Haptic.tick(view); Quiet.setManual(ctx, until) }
            }
            if (on) Chip(L("Вимкнути"), false, Modifier.weight(1.2f), danger = true) { Quiet.toggle(ctx); Haptic.tick(view) }
        }
    }

    SettingsGroup(L("За розкладом")) {
        ToggleItem(androidx.compose.material.icons.Icons.Rounded.Schedule, L("Вмикати за розкладом"), L("Напр. вночі чи на чергуванні"), Quiet.scheduleOn.value, Color(0xFF3A8DFF)) {
            Quiet.setSchedule(ctx, on = it); Haptic.tick(view)
        }
        if (Quiet.scheduleOn.value) {
            RowDivider()
            SettingsItem(androidx.compose.material.icons.Icons.Rounded.Bedtime, L("Початок"), Quiet.hm(Quiet.from.intValue), Color(0xFF6C5CE7)) { pick = 0 }
            SettingsItem(androidx.compose.material.icons.Icons.Rounded.WbSunny, L("Кінець"), Quiet.hm(Quiet.to.intValue) + if (Quiet.to.intValue <= Quiet.from.intValue) L(" (наступного дня)") else "", Color(0xFFF2B33D)) { pick = 1 }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(L("Пн"), L("Вт"), L("Ср"), L("Чт"), L("Пт"), L("Сб"), L("Нд")).forEachIndexed { i, d ->
                    val sel = Quiet.days.intValue and (1 shl i) != 0
                    Chip(d, sel, Modifier.weight(1f)) {
                        val nd = Quiet.days.intValue xor (1 shl i)
                        if (nd != 0) { Quiet.setSchedule(ctx, d = nd); Haptic.tick(view) }
                    }
                }
            }
        }
    }

    SettingsGroup(L("Додатково")) {
        ToggleItem(androidx.compose.material.icons.Icons.Rounded.Call, L("Дзвінки дзвонять"), if (Quiet.callsRing.value) L("У тиші дзвінок усе одно задзвонить") else L("У тиші — лише тихе сповіщення в шторці"),
            Quiet.callsRing.value, Color(0xFF2BB673)) { Quiet.setCallsRing(ctx, it); Haptic.tick(view) }
        RowDivider()
        ToggleItem(androidx.compose.material.icons.Icons.Rounded.NotificationImportant, L("«Терміново» пробиває тишу"), if (Quiet.urgentPass.value) L("Позначене співрозмовником «Терміново» — гучно") else L("Навіть «Терміново» — тихо"),
            Quiet.urgentPass.value, Color(0xFFFF5A5F)) { Quiet.setUrgentPass(ctx, it); Haptic.tick(view) }
        RowDivider()
        val canAsk = Build.VERSION.SDK_INT >= 33
        SettingsItem(androidx.compose.material.icons.Icons.Rounded.AddCircle, L("Плитка в шторці"), if (canAsk) L("Додати перемикач «Тихий режим» у швидкі налаштування")
            else L("Потягніть шторку → олівець → перетягніть «Тихий режим»"), Color(0xFF14B8A6), chevron = canAsk, divider = false) {
            if (canAsk) runCatching {
                val sbm = ctx.getSystemService(android.app.StatusBarManager::class.java)
                sbm.requestAddTileService(ComponentName(ctx, QuietTile::class.java), L("Тихий режим"),
                    android.graphics.drawable.Icon.createWithResource(ctx, ua.dvoie.chat.R.drawable.ic_quiet_tile), ctx.mainExecutor) { }
            }
        }
    }

    pick?.let { which ->
        val init = if (which == 0) Quiet.from.intValue else Quiet.to.intValue
        val tp = androidx.compose.material3.rememberTimePickerState(init / 60, init % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pick = null }, containerColor = c.card,
            title = { Text(if (which == 0) L("Початок тиші") else L("Кінець тиші")) },
            text = { androidx.compose.material3.TimePicker(tp) },
            confirmButton = {
                TextButton({
                    val m = tp.hour * 60 + tp.minute
                    if (which == 0) Quiet.setSchedule(ctx, f = m) else Quiet.setSchedule(ctx, t = m)
                    pick = null
                }) { Text(L("Готово")) }
            },
            dismissButton = { TextButton({ pick = null }) { Text(L("Скасувати")) } }
        )
    }
}

@Composable
private fun Chip(label: String, sel: Boolean, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    Text(
        label, color = when { sel -> Color.White; danger -> Color(0xFFE5484D); else -> c.text }, fontSize = 13.sp,
        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) c.brand else SolidColor(c.list))
            .clickable(onClick = onClick).padding(vertical = 9.dp)
    )
}
