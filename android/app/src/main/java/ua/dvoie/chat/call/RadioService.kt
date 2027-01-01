package ua.dvoie.chat.call

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.Prefs
import ua.dvoie.chat.ui.Quiet

/** Рація ввімкнена: співрозмовника чути й зі згорнутим застосунком чи вимкненим екраном. */
class RadioService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onDestroy() { started = false; super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching { ServiceCompat.startForeground(this, NID, RadioNotif.ongoing(this, title), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
            .onFailure { Repo.logError("radio-fgs", it); stopSelf() }
        started = true
        if (Radio.chat == null) stopSelf()   // вимкнули раніше, ніж служба встигла запуститись
        return START_NOT_STICKY
    }

    companion object {
        const val NID = 4243
        @Volatile private var title = ""
        @Volatile private var started = false

        fun start(ctx: Context) {
            title = ""; ua.dvoie.chat.ui.SoundFx.warm(ctx)
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, RadioService::class.java)) }.onFailure { Repo.logError("radio-fgs", it) }
        }
        /** Ще не запустилась — зупинити не можна: Android звалить застосунок («did not then call startForeground»); вона зупиниться сама. */
        fun stop(ctx: Context) { if (started) ctx.stopService(Intent(ctx, RadioService::class.java)) }

        /** Стан змінився (приєднався, вийшов) — оновлюємо постійне сповіщення. */
        fun refresh() {
            val id = Radio.chat ?: return
            Repo.scope.launch(Dispatchers.Main) {
                if (title.isEmpty()) title = Repo.dao.chat(id)?.peerName ?: ""
                if (Radio.chat == id) RadioNotif.post(Repo.app, NID, RadioNotif.ongoing(Repo.app, title))
            }
        }
    }
}

/** Кнопки сповіщень рації. */
class RadioActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            "off" -> Radio.stop()
            "later" -> intent.getStringExtra("chatId")?.let { Radio.later(it) }
        }
    }
}

object RadioNotif {
    private const val CH_CALL = "radio_v1"
    private const val CH_ON = "radio_on_v1"
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_CALL, L("Рація: запит приєднатися"), NotificationManager.IMPORTANCE_HIGH).apply {
            // R.raw.radio_call; у посиланні — назва, а не номер: номери ресурсів між версіями змінюються
            setSound(Uri.parse("android.resource://${ctx.packageName}/raw/radio_call"),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); vibrationPattern = longArrayOf(0, 90, 70, 90, 260, 90, 70, 90)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ON, L("Рація ввімкнена"), NotificationManager.IMPORTANCE_LOW))
    }

    fun post(ctx: Context, id: Int, n: Notification) { try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {} }

    private fun open(ctx: Context, chatId: String, code: Int, join: Boolean) = PendingIntent.getActivity(ctx, code,
        ua.dvoie.chat.ui.Wishes.own(ctx, Intent(ctx, MainActivity::class.java)).setAction(if (join) "radio.join" else "radio.open").putExtra("chatId", chatId).putExtra("radio", join)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS)

    fun ongoing(ctx: Context, name: String): Notification {
        channels(ctx)
        val id = Radio.chat ?: ""
        val shown = if (Prefs.notifLevel() == 2) "" else name
        val live = Radio.peers.values.count { it.net == Radio.Net.Live }
        return NotificationCompat.Builder(ctx, CH_ON).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (shown.isEmpty()) L("Рація ввімкнена") else L("Рація · {0}", shown))
            .setContentText(when {
                live == 0 -> L("Ще ніхто не приєднався")
                Radio.peers.size > 1 -> L("На зв'язку: {0}", live)
                else -> L("На зв'язку")
            })
            .setContentIntent(open(ctx, id, 7100, false))
            .addAction(0, L("Вимкнути"), PendingIntent.getBroadcast(ctx, 7101, Intent(ctx, RadioActionReceiver::class.java).setAction("off"), FLAGS))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    /** Кличуть у рацію. Сповіщення лишається, доки не приєднаються чи той, хто кликав, не вимкне рацію. */
    suspend fun invite(ctx: Context, chatId: String, alert: Boolean) {
        val inv = Radio.invites[chatId] ?: return
        if (Prefs.isOff(chatId)) return
        val chat = Repo.dao.chat(chatId) ?: return
        channels(ctx)
        val hidden = Prefs.notifLevel() == 2
        val quiet = Quiet.active() || Prefs.isMuted(chatId)
        val code = chatId.hashCode()
        val low = if (!hidden && inv.battery in 0..Radio.LOW) " " + L("Заряд телефона: {0} %.", inv.battery) else ""
        val text = L("Приєднайтеся, щоб чути наживо. Доти сказане надходить голосовими повідомленнями.") + low
        val n = NotificationCompat.Builder(ctx, if (quiet) Quiet.channel(ctx) else CH_CALL).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (hidden) L("Вас кличуть на рацію") else L("{0} кличе на рацію", Prefs.shown(chat.peerName)))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(ctx, chatId, code + 11, false))
            .addAction(0, L("Приєднатися"), open(ctx, chatId, code + 12, true))
            .apply { if (!inv.later) addAction(0, L("Не зараз"), PendingIntent.getBroadcast(ctx, code + 13,
                Intent(ctx, RadioActionReceiver::class.java).setAction("later").putExtra("chatId", chatId), FLAGS)) }
            .setOngoing(true).setAutoCancel(false).setTimeoutAfter(2 * 3600_000L)
            .setWhen(inv.ts).setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setSilent(!alert || quiet).build()
        if (chatId in Radio.invites) post(ctx, nid(chatId), n)
    }

    fun cancel(ctx: Context, chatId: String) = NotificationManagerCompat.from(ctx).cancel(nid(chatId))
    private fun nid(chatId: String) = chatId.hashCode() xor 0x7ad10
}
