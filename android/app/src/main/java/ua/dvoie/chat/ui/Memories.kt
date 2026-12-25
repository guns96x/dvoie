package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateOf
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
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * «Спогади»: раз на день (о 10:00) шукаємо в переписці на телефоні, що було цього дня рік, два… тому
 * (а поки історія коротка — пів року тому) і показуємо одне тепле сповіщення: фото чи повідомлення того дня.
 * Тап відкриває чат саме на ньому. Нічого не йде в мережу — усе з локальної бази.
 * Не чіпаємо захищені чати й чати із самознищенням; із код-паролем — без вмісту в шторці.
 */
object Memories {
    private const val CH = "memories"
    private const val WORK = "memories"
    val on = mutableStateOf(true)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("memories", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        on.value = sp(ctx).getBoolean("on", true)
    }
    fun plan(ctx: Context) = schedule(ctx, fresh = false)

    fun set(ctx: Context, v: Boolean) {
        on.value = v
        sp(ctx).edit().putBoolean("on", v).apply()
        if (v) schedule(ctx) else WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** [fresh] — переставити час. На старті — ні: процес запускає й кожен пуш, і завдання щоразу переписувалось. */
    fun schedule(ctx: Context, fresh: Boolean = true) {
        if (!on.value) return
        val now = System.currentTimeMillis()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 10); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now + 60_000) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, if (fresh) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MemoriesWorker>().setInitialDelay(next - now, TimeUnit.MILLISECONDS).build())
    }

    data class Memory(val m: Msg, val label: String, val peer: String, val count: Int)

    /** Межі доби [from, to), що була [years] років і [months] місяців тому. */
    private fun day(now: Long, years: Int, months: Int): Pair<Long, Long> {
        val c = Calendar.getInstance().apply {
            timeInMillis = now; add(Calendar.YEAR, -years); add(Calendar.MONTH, -months)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val from = c.timeInMillis
        c.add(Calendar.DAY_OF_YEAR, 1)
        return from to c.timeInMillis
    }

    private fun yearsLabel(n: Int): String = when {
        n == 1 -> L("Рік тому")
        n % 10 in 2..4 && n % 100 !in 12..14 -> L("{0} роки тому", n)
        else -> L("{0} років тому", n)
    }

    /** Найкращий спогад на сьогодні: спершу роки (від ближчого), фото важливіше за текст. */
    suspend fun find(ctx: Context, now: Long = System.currentTimeMillis()): Memory? {
        val tries = (1..10).map { Triple(it, 0, yearsLabel(it)) } + Triple(0, 6, L("Пів року тому"))
        for ((y, mo, label) in tries) {
            val (from, to) = day(now, y, mo)
            val list = Repo.dao.memories(from, to).filter {
                !it.once && it.openAt <= now && ChatSafety.secure[it.chatId] != true && (ChatSafety.ttl[it.chatId] ?: 0L) == 0L
            }
            if (list.isEmpty()) continue
            // «пів року тому» — не частіше ніж раз на тиждень, щоб не стало щоденною розсилкою
            if (y == 0 && now - sp(ctx).getLong("halfAt", 0L) < 7 * 86_400_000L) continue
            val pick = list.firstOrNull { it.type == "image" && it.localPath?.let { p -> File(p).exists() } == true }
                ?: list.filter { it.type == "text" && (it.text?.length ?: 0) >= 12 }.maxByOrNull { (it.text?.length ?: 0).coerceAtMost(160) }
                ?: list.firstOrNull { it.type != "text" }
                ?: continue
            val peer = Repo.dao.chat(pick.chatId)?.peerName ?: continue
            return Memory(pick, label, peer, list.count { it.chatId == pick.chatId })
        }
        return null
    }

    suspend fun show(ctx: Context, force: Boolean = false) {
        if (!on.value && !force) return
        val today = Calendar.getInstance().let { "${it.get(Calendar.YEAR)}-${it.get(Calendar.DAY_OF_YEAR)}" }
        if (!force && sp(ctx).getString("day", null) == today) return
        val mem = find(ctx) ?: return
        sp(ctx).edit().putString("day", today).apply {
            if (mem.label == L("Пів року тому")) putLong("halfAt", System.currentTimeMillis())
        }.apply()

        val m = mem.m
        val locked = AppLock.enabled.value || Prefs.notifLevel() > 0   // «лише ім'я» чи «нічого» — ні тексту, ні фото
        val what = when (m.type) {
            "image" -> L("Фото з того дня")
            "voice" -> L("Голосове з того дня")
            "round", "video" -> L("Відео з того дня")
            else -> "«${m.text.orEmpty().take(160)}»"
        }
        val who = if (m.fromMe) L("Ви") else mem.peer
        val text = if (locked) L("Відкрийте, щоб згадати") else if (m.type == "text") "$who: $what" else what +
            if (mem.count > 1) L(" · ще {0} у листуванні", mem.count - 1) else ""

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, L("Спогади"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = L("Що було цього дня рік тому — раз на день, лише з листування на телефоні")
        })
        val open = PendingIntent.getActivity(ctx, 7301,
            Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", m.chatId).putExtra("jump", m.id).putExtra("memory", m.ts)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val quiet = Quiet.active()
        val b = NotificationCompat.Builder(ctx, if (quiet) Quiet.channel(ctx) else CH)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFFE0A84A.toInt())
            .setContentTitle("📅 ${mem.label}" + if (Prefs.notifLevel() > 1) "" else " · " + Prefs.shown(mem.peer))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        if (!locked && m.type == "image") m.localPath?.let { p ->
            runCatching {
                val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(p, o)
            }.getOrNull()?.let { bmp -> b.setLargeIcon(bmp).setStyle(NotificationCompat.BigPictureStyle().bigPicture(bmp).setSummaryText(text)) }
        }
        try { NotificationManagerCompat.from(ctx).notify(7301, b.build()) } catch (_: SecurityException) {}
    }
}

class MemoriesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Memories.show(applicationContext) }
        Memories.schedule(applicationContext)
        return Result.success()
    }
}
