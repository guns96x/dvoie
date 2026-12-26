package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ua.dvoie.chat.R
import java.util.concurrent.TimeUnit

/**
 * «Знову на зв'язку»: телефон довго (≥ 10 год) був без інтернету — щойно зв'язок повернувся (застосунок відкрили
 * чи він сам перевірив мережу у фоні),
 * близьким (чати з перепискою за останній місяць) летить службове зашифроване повідомлення `back`,
 * а в них — сповіщення «🟢 Павло знову на зв'язку · не було 2 дні». Сервер нічого нового не знає.
 *
 * Як міряємо «без зв'язку»: останній момент, коли точно був інтернет — серцебиття відкритого застосунку,
 * отриманий пуш, фонова перевірка раз на годину (WorkManager з умовою «є мережа»). Поріг 10 год — із запасом,
 * щоб «сон» телефона вночі (Doze відкладає фонові перевірки) не виглядав як зникнення зі зв'язку.
 */
object BackOnline {
    private const val GAP = 10 * 3_600_000L
    private const val CH = "back_v1"
    /** Казати близьким, що я знову на зв'язку. */
    val share = mutableStateOf(true)
    /** Сповіщати мене, коли близькі повертаються. */
    val notify = mutableStateOf(true)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("back", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        share.value = sp(ctx).getBoolean("share", true)
        notify.value = sp(ctx).getBoolean("notify", true)
    }
    fun plan(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("link", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LinkWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    fun setShare(ctx: Context, v: Boolean) { share.value = v; sp(ctx).edit().putBoolean("share", v).apply() }
    fun setNotify(ctx: Context, v: Boolean) { notify.value = v; sp(ctx).edit().putBoolean("notify", v).apply() }

    /**
     * Зв'язок точно є (серцебиття, пуш, фонова перевірка): запам'ятати час; якщо перед цим була довга перерва —
     * сказати близьким. [sure] — виклик уже гарантує мережу (WorkManager з умовою, щойно отриманий пуш).
     */
    @Synchronized
    fun onLink(ctx: Context, sure: Boolean = false) {
        if (sure) Net.proof()
        if (!sure && !Net.online.value) return
        val now = System.currentTimeMillis()
        val last = sp(ctx).getLong("last", 0L)
        sp(ctx).edit().putLong("last", now).apply()
        if (!share.value || last == 0L || now - last < GAP) return
        Repo.announceBack(now - last)
    }

    fun gapText(ms: Long): String {
        val h = ms / 3_600_000L
        if (h < 24) return L("{0} год", h)
        val d = h / 24
        val w = when { d % 10 == 1L && d % 100 != 11L -> L("день"); d % 10 in 2..4 && d % 100 !in 12..14 -> L("дні"); else -> L("днів") }
        return "$d $w"
    }

    /** Отримали `back` від співрозмовника. */
    fun onReceived(ctx: Context, chatId: String, name: String, gap: Long, at: Long) {
        if (!notify.value || ua.dvoie.chat.ui.Prefs.isOff(chatId)) return
        if (System.currentTimeMillis() - at > 30 * 60_000L) return       // запізніле — вже неактуально
        if (Repo.foreground && Repo.activeChat == chatId) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, L("Знову на зв'язку"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = L("Коли близька людина повертається після довгої перерви без зв'язку")
        })
        val open = PendingIntent.getActivity(ctx, ("back$chatId").hashCode(),
            Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", chatId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val quiet = ua.dvoie.chat.ui.Quiet.active()
        val n = NotificationCompat.Builder(ctx, if (quiet) ua.dvoie.chat.ui.Quiet.channel(ctx) else CH)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF2BB673.toInt())
            .setContentTitle(L("🟢 {0} знову на зв'язку", ua.dvoie.chat.ui.Prefs.shown(name)))
            .setContentText(L("Без зв'язку: {0}. Можна написати", gapText(gap)))
            .setContentIntent(open).setAutoCancel(true)
            .setTimeoutAfter(2 * 3_600_000L)
            .setSilent(quiet || ua.dvoie.chat.ui.Prefs.isMuted(chatId))
            .build()
        try { NotificationManagerCompat.from(ctx).notify(("back$chatId").hashCode(), n) } catch (_: SecurityException) {}
    }
}

class LinkWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        BackOnline.onLink(applicationContext, sure = true)
        // раз на годину — чи не лежить щось, про що пуш не дійшов (телефон «приспав» застосунок)
        if (!Repo.inboxQuiet()) runCatching { Repo.syncInbox() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        return Result.success()
    }
}
