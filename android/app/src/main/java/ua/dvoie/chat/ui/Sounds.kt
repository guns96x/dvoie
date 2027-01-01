package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.call.IncomingUi
import ua.dvoie.chat.push.Notifier

/**
 * Свої звуки: загальні (на весь застосунок) і окремо для кожного співрозмовника — для повідомлень і дзвінків.
 * В Android 8+ звук «живе» в каналі сповіщень і змінити його не можна, тож під кожен вибраний звук — свій канал.
 */
object Sounds {
    const val MSG = "msg"
    const val CALL = "call"
    internal const val SILENT = "silent"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("sounds", Context.MODE_PRIVATE)
    private fun key(kind: String, chatId: String?) = if (chatId == null) kind else "${kind}_$chatId"

    /** null — «як за замовчуванням», "silent" — без звуку, інакше URI мелодії. */
    fun get(ctx: Context, kind: String, chatId: String?): String? = sp(ctx).getString(key(kind, chatId), null)

    fun set(ctx: Context, kind: String, chatId: String?, value: String?) {
        sp(ctx).edit().apply { if (value == null) remove(key(kind, chatId)) else putString(key(kind, chatId), value) }.apply()
    }

    /** Що реально звучить для цього чату (свій → загальний → стандартний). */
    internal fun effective(ctx: Context, kind: String, chatId: String?): String? =
        chatId?.let { get(ctx, kind, it) } ?: get(ctx, kind, null)

    fun title(ctx: Context, kind: String, chatId: String?): String {
        val v = get(ctx, kind, chatId)
        return when {
            v == null && chatId != null -> L("Як у загальних налаштуваннях")
            v == null -> L("Стандартний")
            v == SILENT -> L("Без звуку")
            else -> runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(v))?.getTitle(ctx) }.getOrNull() ?: L("Свій звук")
        }
    }

    /** Канал сповіщень під потрібний звук. Без своїх налаштувань — звичайний канал (зберігає налаштування користувача). */
    fun channel(ctx: Context, kind: String, chatId: String?): String {
        val base = if (kind == CALL) IncomingUi.CH_CALLS else Notifier.CH_MSG
        val v = effective(ctx, kind, chatId); val rhythm = if (kind == MSG) Rhythm.get(ctx, chatId) else emptyList()   // «Свій ритм» людини
        if (v == null && rhythm.isEmpty() || Build.VERSION.SDK_INT < 26) return base
        val owner = if (chatId != null && (rhythm.isNotEmpty() || get(ctx, kind, chatId) != null)) chatId else "all"
        val id = "${kind}_${owner}_${Integer.toHexString(if (rhythm.isEmpty()) v.hashCode() else "$v|$rhythm".hashCode())}"
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) == null) {
            // прибираємо старі канали цього ж власника (попередній звук)
            nm.notificationChannels.filter { it.id.startsWith("${kind}_${owner}_") && it.id != id }.forEach { nm.deleteNotificationChannel(it.id) }
            val name = (if (kind == CALL) L("Дзвінки") else L("Повідомлення")) + if (owner == "all") L(" · свій звук") else " · ${chatName(ctx, chatId)}"
            val usage = if (kind == CALL) AudioAttributes.USAGE_NOTIFICATION_RINGTONE else AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT
            nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = if (kind == CALL) longArrayOf(0, 800, 600, 800, 600) else if (rhythm.isEmpty()) longArrayOf(0, 120, 80, 120) else Rhythm.pattern(rhythm)
                enableLights(true); lightColor = 0xFF7C5CFF.toInt()
                if (kind == CALL) lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                if (v == SILENT) setSound(null, null)
                else setSound(v?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            })
        }
        return id
    }

    /** Канали зі своїм звуком названо іменами контактів — прибрати їх із налаштувань системи. Потрібний створиться знову з тим самим id, і система поверне його налаштування. */
    fun forgetChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val personal = Regex("($MSG|$CALL)_.{16,}_[0-9a-f]{1,8}")   // «msg_<чат>_<звук>»; спільні (msg_all_…, call_ongoing) лишаються
        nm.notificationChannels.filter { personal.matches(it.id) }.forEach { runCatching { nm.deleteNotificationChannel(it.id) } }
    }

    private fun chatName(ctx: Context, chatId: String?): String =
        chatId?.let { id -> ctx.getSharedPreferences("sounds", Context.MODE_PRIVATE).getString("name_$id", null) } ?: L("чат")

    fun rememberName(ctx: Context, chatId: String, name: String) {
        sp(ctx).edit().putString("name_$chatId", name).apply()
    }

    fun pickerIntent(ctx: Context, kind: String, chatId: String?): Intent =
        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, if (kind == CALL) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, if (kind == CALL) L("Мелодія дзвінка") else L("Звук повідомлень"))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, get(ctx, kind, chatId)?.takeIf { it != SILENT }?.let { Uri.parse(it) }
                ?: RingtoneManager.getDefaultUri(if (kind == CALL) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION))

    /** Результат системного вибору мелодії. */
    fun onPicked(ctx: Context, kind: String, chatId: String?, data: Intent?) {
        if (data == null) return
        @Suppress("DEPRECATION")
        val u = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        val def = RingtoneManager.getDefaultUri(if (kind == CALL) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION)
        set(ctx, kind, chatId, when {
            u == null -> SILENT
            u == def || u.toString().startsWith("content://settings/system/") -> null
            else -> u.toString()
        })
    }
}

/** Рядок вибору звуку (для налаштувань і для чату). */
@Composable
fun SoundPickRow(kind: String, chatId: String?, title: String, tint: Color) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    var tick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) { Sounds.onPicked(ctx, kind, chatId, r.data); tick++ }
    }
    val sub = remember(tick) { Sounds.title(ctx, kind, chatId) }
    Row(Modifier.fillMaxWidth().clickable {
        // на деяких прошивках немає системного вибору мелодій — замість падіння коротко пояснюємо
        runCatching { launcher.launch(Sounds.pickerIntent(ctx, kind, chatId)) }
            .onFailure { android.widget.Toast.makeText(ctx, L("На цьому телефоні немає вибору мелодій"), android.widget.Toast.LENGTH_SHORT).show() }
    }.padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconTile(if (kind == Sounds.CALL) Lu.PhoneCall else Lu.BellRing, tint)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (chatId != null && Sounds.get(ctx, kind, chatId) != null) TextButton({ Sounds.set(ctx, kind, chatId, null); tick++ }) { Text(L("Скинути")) }
    }
}

/** Діалог «Звуки для …» з меню чату. */
@Composable
fun ChatSoundsDialog(chatId: String, peerName: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    remember(chatId) { Sounds.rememberName(ctx, chatId, peerName); 0 }
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(L("Звуки: {0}", peerName)) },
        text = {
            Column {
                SoundPickRow(Sounds.MSG, chatId, L("Повідомлення"), Color(0xFFF2B33D))
                SoundPickRow(Sounds.CALL, chatId, L("Дзвінки"), Color(0xFF2BB673))
                RhythmRow(chatId, peerName)
                Text(L("Свій звук для цієї людини замінює загальний."), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(L("Готово")) } }
    )
}
