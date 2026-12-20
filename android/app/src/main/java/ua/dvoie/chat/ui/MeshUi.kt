package ua.dvoie.chat.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import ua.dvoie.chat.L
import ua.dvoie.chat.data.mesh.Mesh
import ua.dvoie.chat.data.mesh.MeshPerms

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
        val sub = when {
            denied -> L("Потрібен дозвіл на пристрої поруч")
            !on -> L("Повідомлення дійде через телефони з Dvoie поруч, навіть коли немає зв'язку")
            else -> buildList {
                if (Mesh.waiting.intValue > 0) add(L("ваших у дорозі: {0}", Mesh.waiting.intValue))
                if (Mesh.carrying.intValue > 0) add(L("несу чужих: {0}", Mesh.carrying.intValue))
                if (Mesh.helped.intValue > 0) add(L("допоміг доставити: {0}", Mesh.helped.intValue))
            }.joinToString(" · ").ifEmpty { L("Увімкнено: телефон допомагає доставляти й сам знайде шлях") }
        }
        ToggleItem(Lu.RadioTower, L("Мережа Dvoie"), sub, on, Color(0xFF2BB673)) { v ->
            Haptic.tick(view)
            if (!v) Mesh.setOn(ctx, false) else explain = true
        }
    }
    if (explain) GlassDialog(
        onDismissRequest = { explain = false },
        containerColor = c.card,
        title = { Text(L("Мережа Dvoie")) },
        text = {
            Text(L("Немає інтернету — повідомлення піде на телефони з Dvoie поруч (Bluetooth, Wi‑Fi). Хто першим вийде на зв'язок, той і доставить. А ваш телефон так само допомагатиме іншим.") + "\n\n" +
                L("Прочитати повідомлення може лише отримувач: телефони по дорозі не бачать ні тексту, ні кому воно.") + "\n\n" +
                L("Чесно: увімкнений телефон подає радіосигнал, і поруч його можна засікти. Там, де це небезпечно, вимикайте мережу — у сповіщенні є кнопка «Вимкнути»."))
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
