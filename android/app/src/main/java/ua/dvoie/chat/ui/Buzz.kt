package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import ua.dvoie.chat.R
import kotlin.random.Random

/**
 * «Дотик»: швидко тапаєте по аватарці співрозмовника — його телефон вібрує тим самим ритмом
 * (як Digital Touch на Apple Watch). Працює і коли застосунок закритий.
 */
object Buzz {
    /** Отримані «дотики» по чатах: час — щоб у шапці спалахнули сердечка. */
    val incoming = mutableStateMapOf<String, Long>()
    private const val CH = "buzz"

    /** Вібрація ритмом: кожен тап — короткий імпульс, паузи як у відправника. */
    fun play(ctx: Context, gaps: List<Long>) {
        val v = vibrator(ctx)
        if (!v.hasVibrator()) return
        val timings = ArrayList<Long>(); val amps = ArrayList<Int>()
        timings += 0L; amps += 0
        gaps.take(40).forEachIndexed { i, g ->
            if (i > 0) { timings += g.coerceIn(60L, 1200L) - 45L; amps += 0 }
            timings += 45L; amps += 255
        }
        runCatching {
            if (v.hasAmplitudeControl()) v.vibrate(VibrationEffect.createWaveform(timings.toLongArray(), amps.toIntArray(), -1))
            else v.vibrate(VibrationEffect.createWaveform(timings.toLongArray(), -1))
        }
    }

    internal fun vibrator(ctx: Context): Vibrator = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)

    /** Прийшов «дотик» від співрозмовника. */
    fun onReceived(ctx: Context, chatId: String, name: String, gaps: List<Long>, foreground: Boolean) {
        if (Prefs.isMuted(chatId)) return
        if (!Quiet.active()) play(ctx, gaps)
        incoming[chatId] = System.currentTimeMillis()
        if (foreground) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, L("Дотики"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false); description = L("Коли співрозмовник надсилає вам дотик")
        })
        val open = PendingIntent.getActivity(ctx, 79, Intent(ctx, ua.dvoie.chat.MainActivity::class.java).putExtra("chatId", chatId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFFE06BC8.toInt())
            .setContentTitle(L("💓 {0} надсилає вам дотик", Prefs.shown(name))).setContentText(L("Відкрийте чат і торкніться аватара, щоб відповісти"))
            .addAction(0, L("Відповісти дотиком"), PendingIntent.getBroadcast(ctx, ("buzz$chatId").hashCode(), Intent(ctx, ua.dvoie.chat.push.NotifActionReceiver::class.java).setAction(ua.dvoie.chat.push.Notifier.ACTION_BUZZ).putExtra("chatId", chatId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setSilent(true).setAutoCancel(true).setTimeoutAfter(60_000).setContentIntent(open).build()
        try { NotificationManagerCompat.from(ctx).notify(("buzz$chatId").hashCode(), n) } catch (_: SecurityException) {}
    }
}

/** Сердечка, що злітають з аватарки. [burst] — лічильник: кожне збільшення додає сердечко. */
@Composable
fun BuzzHearts(burst: Int) {
    val hearts = remember { mutableStateListOf<Int>() }
    LaunchedEffect(burst) { if (burst > 0) { hearts += burst; if (hearts.size > 14) hearts.removeAt(0) } }
    Box {
        hearts.forEach { k ->
            key(k) {
                val a = remember { Animatable(0f) }
                val dx = remember { Random.nextInt(-16, 17) }
                val sym = remember { listOf("💜", "💗", "❤️", "💞").random() }
                LaunchedEffect(Unit) { a.animateTo(1f, tween(900)); hearts.remove(k) }
                Text(sym, fontSize = 18.sp, modifier = Modifier
                    .graphicsLayer { translationX = (8 + dx * a.value).dp.toPx(); translationY = (-46 * a.value).dp.toPx(); alpha = 1f - a.value; val s = 0.7f + 0.6f * a.value; scaleX = s; scaleY = s })
            }
        }
    }
}

/** Лічильник тапів по аватарці: 1–2 тапи — відкрити профіль, 3+ — «дотик». */
/**
 * [instant]: перший тап спрацьовує одразу (без очікування серії); якщо далі настукали «дотик» (3+ тапи),
 * дію першого тапу повертаємо назад.
 */
class BuzzTapper(private val onOpen: () -> Unit, private val onSend: (List<Long>) -> Unit, private val onFeel: () -> Unit,
                 private val instant: Boolean = false) {
    private val taps = ArrayList<Long>()
    private var gen = 0
    suspend fun tap() {
        val now = System.currentTimeMillis()
        taps += now
        val my = ++gen
        if (instant && taps.size == 1) onOpen()
        if (instant && taps.size == 3) onOpen()
        if (taps.size >= 3) onFeel()
        delay(if (taps.size >= 3) 750 else 330)
        if (my != gen) return
        if (taps.size >= 3) {
            val gaps = taps.mapIndexed { i, t -> if (i == 0) 0L else t - taps[i - 1] }
            onSend(gaps)
        } else if (!instant) onOpen()
        taps.clear()
    }
}
