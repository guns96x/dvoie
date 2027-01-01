package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.L
import ua.dvoie.chat.data.mesh.Mesh
import ua.dvoie.chat.data.mesh.MeshPerms

/** Позначка «бета» поруч із назвою функції, яку ще випробовуємо. */
@Composable
internal fun BetaBadge() {
    val c = LocalChat.current
    Text(L("бета"), Modifier.padding(start = 7.dp).background(c.accent.copy(alpha = 0.16f), RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        color = c.accent, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** Налаштування → «Мережа Dvoie»: вимикач, дозволи радіо, чесне попередження, стан (docs/MESH.md). */
@Composable
internal fun MeshSettingsGroup() {
    val ctx = LocalContext.current
    val view = LocalView.current
    val c = LocalChat.current
    var explain by rememberSaveable { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val perms = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        if (MeshPerms.granted(ctx)) { Mesh.setOn(ctx, true); denied = false } else denied = true
    }
    SettingsGroup(L("Без інтернету")) {
        val on = Mesh.on.value
        val btOn = remember(Mesh.near.intValue, on, Mesh.trouble.value) { ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled != false }
        val sub = when {
            denied || on && Mesh.trouble.value == "perm" -> if (MeshPerms.needsPlace(ctx)) L("Потрібна точна геопозиція: на цій версії Android без неї телефони поруч не знайти") else L("Потрібен дозвіл «Пристрої поблизу»")
            on && !btOn -> L("Bluetooth вимкнено: без нього телефони не знайдуть одне одного")
            on && Mesh.trouble.value != null -> L("Радіо не запустилося. Вимкніть і ввімкніть Bluetooth")
            !on -> L("Доставляє повідомлення через пристрої з Dvoie поблизу, коли немає інтернету")
            else -> buildList {
                if (Mesh.near.intValue > 0) add(L("на зв'язку: {0}", Mesh.near.intValue))
                if (Mesh.waiting.intValue > 0) add(L("очікують доставки: {0}", Mesh.waiting.intValue))
                if (Mesh.carrying.intValue > 0) add(L("передається для інших: {0}", Mesh.carrying.intValue))
                if (Mesh.helped.intValue > 0) add(L("доставлено для інших: {0}", Mesh.helped.intValue))
            }.joinToString(" · ").ifEmpty { L("Увімкнено, триває пошук пристроїв поблизу") }
        }
        ToggleItem(Lu.RadioTower, L("Мережа Dvoie"), sub, on, Color(0xFF2BB673), beta = true) { v ->
            Haptic.tick(view)
            if (!v) Mesh.setOn(ctx, false) else explain = true
        }
    }
    if (explain) GlassDialog(
        onDismissRequest = { explain = false },
        containerColor = c.card,
        title = { Row(verticalAlignment = Alignment.CenterVertically) { Text(L("Мережа Dvoie"), Modifier.weight(1f, fill = false)); BetaBadge() } },
        text = {
            Text(L("Це бета-версія: ми ще випробовуємо цю функцію. Повідомлення може затриматися або не дійти, тому не покладайтеся лише на неї.") + "\n\n" +
                L("Якщо інтернету немає, повідомлення передається на пристрої з Dvoie поблизу через Bluetooth і Wi‑Fi. Перший пристрій, який підключиться до інтернету, доставить його отримувачу. Ваш пристрій так само передаватиме повідомлення інших користувачів.") + "\n\n" +
                L("Прочитати повідомлення може лише отримувач. Проміжні пристрої не мають доступу ні до тексту, ні до даних про адресата.") + "\n\n" +
                L("Зверніть увагу: коли мережу ввімкнено, пристрій випромінює радіосигнал, за яким його можна виявити поблизу. Якщо це становить ризик, вимкніть мережу в налаштуваннях або кнопкою «Вимкнути» в сповіщенні."))
        },
        confirmButton = {
            TextButton({
                explain = false
                if (MeshPerms.granted(ctx)) Mesh.setOn(ctx, true) else perms.launch(MeshPerms.list())
            }) { Text(L("Увімкнути")) }
        },
        dismissButton = { TextButton({ explain = false }) { Text(L("Не зараз")) } }
    )
}
