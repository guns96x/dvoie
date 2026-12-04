package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.util.Calendar
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Капсула часу: повідомлення, запечатане до певної дати (поле Msg.openAt, у пейлоаді — "oa").
 * До цього часу в співрозмовника видно лише конверт із датою відкриття: текст ховається в ChatScreen
 * (див. sealedView), у сповіщенні, у списку чатів і в цитатах. Коли час настав — сповіщення «Капсула відкрилась»
 * ([CapsuleWorker]). Вміст при цьому вже лежить на телефоні (зашифрований при пересиланні, як і все) —
 * це «конверт», а не сейф від власника телефону.
 */
object Capsules {
    private const val CH = "capsule"

    fun sealed(m: Msg, now: Long = System.currentTimeMillis()) = m.openAt > now

    /** Для вхідних запечатаних — копія без вмісту (щоб текст не просочився в цитати, копіювання, пошук). */
    fun sealedView(m: Msg, now: Long): Msg =
        if (!m.fromMe && m.openAt > now) m.copy(text = null, preview = null) else m

    private val months = listOf(L("січня"), L("лютого"), L("березня"), L("квітня"), L("травня"), L("червня"), L("липня"), L("серпня"), L("вересня"), L("жовтня"), L("листопада"), L("грудня"))

    fun dateLabel(ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        val y = c.get(Calendar.YEAR)
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        return "${c.get(Calendar.DAY_OF_MONTH)} ${months[c.get(Calendar.MONTH)]}" + (if (y != thisYear) " $y" else "") + L(" о {0}", timeOf(ts))
    }

    fun leftLabel(ts: Long, now: Long = System.currentTimeMillis()): String {
        val d = ts - now
        val days = d / 86_400_000L
        val hours = d / 3_600_000L
        return when {
            days >= 2 -> L("ще {0}", plural(days, L("день"), L("дні"), L("днів")))
            hours >= 1 -> L("ще {0}", plural(hours, L("година"), L("години"), L("годин")))
            else -> L("ще {0}", plural((d / 60_000L).coerceAtLeast(1), L("хвилина"), L("хвилини"), L("хвилин")))
        }
    }

    private fun plural(n: Long, one: String, few: String, many: String): String {
        val m10 = n % 10; val m100 = n % 100
        return "$n " + when { m10 == 1L && m100 != 11L -> one; m10 in 2..4 && m100 !in 12..14 -> few; else -> many }
    }

    /** Запланувати перевірку на момент найближчого відкриття (після отримання капсули і при старті). */
    fun schedule(ctx: Context) {
        Repo.scope.launch {
            runCatching { release(ctx) }   // те, що вже мало відкритися, поки телефон був вимкнений
            val now = System.currentTimeMillis()
            val next = runCatching { Repo.dao.nextCapsule(now) }.getOrNull() ?: return@launch
            WorkManager.getInstance(ctx).enqueueUniqueWork("capsule", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CapsuleWorker>().setInitialDelay((next - now).coerceAtLeast(1000), TimeUnit.MILLISECONDS).build())
        }
    }

    /**
     * Час настав: капсула «приходить» у кінець чату як нове повідомлення (у співрозмовника — непрочитане)
     * з підписом «запечатано …», і для вхідних — сповіщення. Викликається [CapsuleWorker] і відкритим чатом.
     */
    suspend fun release(ctx: Context) {
        val now = System.currentTimeMillis()
        val due = Repo.dao.dueCapsules(now)
        if (due.isEmpty()) return
        due.forEach { Repo.dao.releaseCapsule(it.id) }
        val opened = due.filter { !it.fromMe }
        if (opened.isEmpty() || Repo.foreground) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, L("Капсули часу"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = L("Коли відкривається запечатане повідомлення")
        })
        opened.groupBy { it.chatId }.forEach { (chatId, list) ->
            val name = Repo.dao.chat(chatId)?.peerName ?: "Dvoie"
            val open = PendingIntent.getActivity(ctx, ("cap$chatId").hashCode(),
                Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", chatId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(ctx, if (Quiet.active()) Quiet.channel(ctx) else CH)
                .setSmallIcon(R.drawable.ic_notif).setColor(0xFFE0A84A.toInt())
                .setContentTitle(L("📦 Капсула часу відкрилась"))
                .setContentText(if (list.size > 1) L("{0}: {1} капсули — відкрийте чат", name, list.size) else L("Від {0} — відкрийте чат", name))
                .setAutoCancel(true).setContentIntent(open).setSilent(Quiet.active()).build()
            try { NotificationManagerCompat.from(ctx).notify(("cap$chatId").hashCode(), n) } catch (_: SecurityException) {}
        }
    }
}

class CapsuleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Capsules.release(applicationContext) }
        Capsules.schedule(applicationContext)
        return Result.success()
    }
}

/** Підпис над відкритою капсулою: «📦 Капсула часу · запечатано 18 листопада». */
@Composable
fun CapsuleOpenedLabel(m: Msg, color: Color) {
    if (m.openAt >= 0) return
    Text(L("📦 Капсула часу · запечатано {0}", Capsules.dateLabel(-m.openAt).substringBefore(L(" о "))), color = color, fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 7.dp))
}

/** Конверт капсули в бульбашці. */
@Composable
fun CapsuleContent(m: Msg, out: Boolean, meta: Color, metaRow: @Composable () -> Unit) {
    val c = LocalChat.current
    val gold = listOf(Color(0xFFF0C36A), Color(0xFFD08A3C))
    Column(Modifier.widthIn(min = 220.dp).padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(gold)), contentAlignment = Alignment.Center) {
                Icon(Lu.Gift, null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(L("Капсула часу"), color = if (out) c.textOut else c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                Text(L("Відкриється {0}", Capsules.dateLabel(m.openAt)), color = meta, fontSize = 13.sp, lineHeight = 16.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(Capsules.leftLabel(m.openAt), color = if (out) c.textOut.copy(alpha = 0.85f) else c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        // Відправник бачить, що саме запечатав
        if (out && !m.text.isNullOrBlank()) Text("«${RichText.plain(m.text)}»", color = meta, fontSize = 13.sp, fontStyle = FontStyle.Italic,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Box(Modifier.align(Alignment.End).padding(top = 2.dp)) { metaRow() }
    }
}

/** Коли відкрити капсулу: тиждень, місяць, пів року, рік або своя дата (о 9:00). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CapsuleDialog(onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val c = LocalChat.current
    // Крок 0 — коли (готові варіанти), 1 — свій день у календарі, 2 — точний час
    var step by remember { mutableStateOf(0) }
    var day by remember { mutableStateOf<Triple<Int, Int, Int>?>(null) }   // рік, місяць, день
    fun dayAfter(field: Int, n: Int) = Calendar.getInstance().apply { add(field, n) }.let {
        Triple(it.get(Calendar.YEAR), it.get(Calendar.MONTH), it.get(Calendar.DAY_OF_MONTH))
    }
    when (step) {
        0 -> AlertDialog(
            onDismissRequest = onDismiss, containerColor = c.card,
            title = { Text(L("Коли відкрити капсулу?")) },
            text = {
                Column {
                    Text(L("До цього часу співрозмовник бачитиме лише конверт із датою."), color = c.secondary, fontSize = 14.sp,
                        modifier = Modifier.padding(bottom = 8.dp))
                    listOf(
                        L("Сьогодні") to dayAfter(Calendar.DAY_OF_YEAR, 0),
                        L("Завтра") to dayAfter(Calendar.DAY_OF_YEAR, 1),
                        L("Через тиждень") to dayAfter(Calendar.DAY_OF_YEAR, 7),
                        L("Через місяць") to dayAfter(Calendar.MONTH, 1),
                        L("Через рік") to dayAfter(Calendar.YEAR, 1),
                    ).forEach { (l, d) ->
                        Text(l, color = c.text, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { day = d; step = 2 }.padding(vertical = 11.dp, horizontal = 4.dp))
                    }
                    Text(L("Обрати дату…"), color = c.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { step = 1 }.padding(vertical = 11.dp, horizontal = 4.dp))
                }
            },
            confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
        )
        1 -> {
            val todayUtc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                val l = Calendar.getInstance(); set(l.get(Calendar.YEAR), l.get(Calendar.MONTH), l.get(Calendar.DAY_OF_MONTH), 0, 0, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val st = rememberDatePickerState(initialSelectedDateMillis = todayUtc + 86_400_000L,
                selectableDates = object : androidx.compose.material3.SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= todayUtc
                })
            DatePickerDialog(
                onDismissRequest = onDismiss,
                confirmButton = {
                    TextButton({
                        val sel = st.selectedDateMillis ?: return@TextButton
                        // DatePicker повертає північ UTC обраного дня
                        val u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                        day = Triple(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH)); step = 2
                    }) { Text(L("Далі")) }
                },
                dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } }
            ) { DatePicker(st) }
        }
        else -> {
            val d = day ?: return
            val now = Calendar.getInstance()
            val isToday = d.first == now.get(Calendar.YEAR) && d.second == now.get(Calendar.MONTH) && d.third == now.get(Calendar.DAY_OF_MONTH)
            // сьогодні — за замовчуванням через годину, інакше 9:00
            val tp = androidx.compose.material3.rememberTimePickerState(if (isToday) (now.get(Calendar.HOUR_OF_DAY) + 1) % 24 else 9, if (isToday) now.get(Calendar.MINUTE) else 0, is24Hour = true)
            fun ts() = Calendar.getInstance().apply { set(d.first, d.second, d.third, tp.hour, tp.minute, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            val past = ts() <= System.currentTimeMillis()
            AlertDialog(
                onDismissRequest = onDismiss, containerColor = c.card,
                title = { Text(L("О котрій відкрити?")) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(Capsules.dateLabel(ts()).substringBefore(L(" о ")), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
                        androidx.compose.material3.TimePicker(tp)
                        if (past) Text(L("Цей час уже минув — оберіть пізніший"), color = Color(0xFFE5484D), fontSize = 13.sp)
                    }
                },
                confirmButton = { TextButton({ onPick(ts()) }, enabled = !past) { Text(L("Запечатати")) } },
                dismissButton = { TextButton({ step = 0 }) { Text(L("Назад")) } }
            )
        }
    }
}
