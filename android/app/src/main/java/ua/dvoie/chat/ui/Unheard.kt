package ua.dvoie.chat.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.navigation.NavController
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.Flow
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.AudioPlayer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * «Непрослухані й непереглянуті» (власник, 21.12): голосові, кружечки й відео, до яких руки не дійшли, — навіть якщо саме листування вже прочитане.
 * Список одного чату (зі шторки) чи всіх; нагадування раз на кілька годин — частоту вибирає людина. Усе — з бази на телефоні.
 */
object Unheard {
    private const val CH = "unheard_v1"
    private const val WORK = "unheard"
    private const val NOTIF = 7302
    /** Про давніше не нагадуємо: у списку воно лишається. */
    private const val FRESH = 7 * 86_400_000L
    val hours = listOf(0, 2, 4, 8, 24)
    /** Раз на скільки годин нагадувати; 0 — не нагадувати. */
    val every = mutableIntStateOf(4)
    /** Відео до 2.22 не мали позначки «переглянуто» — рахуємо лише отримані після оновлення. */
    var videoSince = 0L; private set

    private fun sp(ctx: Context) = ctx.getSharedPreferences("unheard", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        val p = sp(ctx)
        every.intValue = p.getInt("every", 4)
        videoSince = p.getLong("videoSince", 0L)
        if (videoSince == 0L) { videoSince = System.currentTimeMillis(); p.edit().putLong("videoSince", videoSince).apply() }
        schedule(ctx, ExistingPeriodicWorkPolicy.KEEP)
    }

    fun set(ctx: Context, h: Int) {
        every.intValue = h; sp(ctx).edit().putInt("every", h).apply()
        schedule(ctx, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    private fun schedule(ctx: Context, p: ExistingPeriodicWorkPolicy) {
        val h = every.intValue.toLong()
        if (h == 0L) { WorkManager.getInstance(ctx).cancelUniqueWork(WORK); return }
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, p,
            PeriodicWorkRequestBuilder<UnheardWorker>(h, TimeUnit.HOURS).setInitialDelay(h, TimeUnit.HOURS).build())
    }

    fun flow(chatId: String?): Flow<List<Msg>> = if (chatId == null) Repo.dao.unheard(videoSince) else Repo.dao.unheardIn(chatId, videoSince)

    /** Запечатана капсула ще не для слухання. */
    fun ready(l: List<Msg>, now: Long = System.currentTimeMillis()) = l.filter { it.openAt <= now }

    /** Про що нагадати: свіже, не з беззвучних чатів і не те, про що просили більше не нагадувати. */
    internal fun due(l: List<Msg>, now: Long, quietBefore: Long, muted: (String) -> Boolean) =
        ready(l, now).filter { it.ts > now - FRESH && it.ts > quietBefore && !muted(it.chatId) }

    fun text(l: List<Msg>): String {
        val v = l.count { it.type == "voice" }; val r = l.count { it.type == "round" }; val f = l.count { it.type == "video" }
        return listOfNotNull(if (v > 0) L("голосових: {0}", v) else null, if (r > 0) L("кружечків: {0}", r) else null, if (f > 0) L("відео: {0}", f) else null).joinToString(", ")
    }

    suspend fun remind(ctx: Context, force: Boolean = false) {
        if (every.intValue == 0 && !force || Repo.inDecoy || Repo.foreground && !force) return
        // вночі в тихому режимі не чіпаємо: наступне нагадування — за розкладом
        if (Quiet.active() && !force) return
        val now = System.currentTimeMillis()
        val l = due(Repo.dao.unheardList(videoSince), now, sp(ctx).getLong("hush", 0L)) { Prefs.isMuted(it) }
        val nm = NotificationManagerCompat.from(ctx)
        if (l.isEmpty()) { nm.cancel(NOTIF); return }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, L("Непрослухані повідомлення"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = L("Нагадування про голосові, кружечки й відео, які ще не відкривали")
            })
        val chats = l.map { it.chatId }.distinct()
        val who = if (Prefs.notifLevel() > 1) "" else chats.take(3).mapNotNull { Repo.dao.chat(it)?.peerName }.joinToString(", ") + if (chats.size > 3) "…" else ""
        val open = PendingIntent.getActivity(ctx, NOTIF,
            Intent(ctx, MainActivity::class.java).putExtra("unheard", chats.singleOrNull() ?: "*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val hush = PendingIntent.getBroadcast(ctx, NOTIF, Intent(ctx, UnheardHush::class.java).putExtra("ts", l.maxOf { it.ts }),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (who.isEmpty()) L("Є непрослухані повідомлення") else L("Ще не прослухано: {0}", who))
            .setContentText(text(l)).setNumber(l.size)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(false).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, L("Переглянути"), open).addAction(0, L("Не нагадувати про ці"), hush)
            .build()
        try { nm.notify(NOTIF, n) } catch (_: SecurityException) {}
    }

    /** Про вже отримане більше не нагадувати; про нове — так. */
    fun hush(ctx: Context, ts: Long) { sp(ctx).edit().putLong("hush", ts).apply(); NotificationManagerCompat.from(ctx).cancel(NOTIF) }
    fun cancel(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(NOTIF)
}

class UnheardWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Unheard.remind(applicationContext) }.onFailure { Repo.logError("unheard", it) }
        return Result.success()
    }
}

class UnheardHush : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = Unheard.hush(ctx, i.getLongExtra("ts", 0L))
}

fun unheardEvery(h: Int) = if (h == 0) L("Не нагадувати") else if (h == 24) L("Раз на добу") else L("Раз на {0} год", h)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UnheardScreen(nav: NavController, chatId: String?) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    val raw by remember(chatId) { Unheard.flow(chatId) }.collectAsState(initial = null)
    val list = raw?.let { Unheard.ready(it) }
    val rows by remember { Repo.dao.chatRows() }.collectAsState(initial = emptyList())
    val chats = remember(rows) { rows.associate { it.chat.chatId to it.chat } }
    val pick = remember { MsgPick() }
    var often by remember { mutableStateOf(false) }
    // Прослухане зникає зі списку лише після виходу: інакше рядок тікав би з-під пальця просто під час відтворення
    val kept = remember(chatId) { androidx.compose.runtime.mutableStateMapOf<String, Msg>() }
    list?.forEach { m -> if (m.id !in kept) kept[m.id] = m }
    val shown = kept.values.sortedByDescending { it.ts }
    val left = list?.map { it.id }?.toSet() ?: emptySet()
    val order by rememberUpdatedState(shown)
    DisposableEffect(Unit) {
        val start = AudioPlayer.onStart; val next = AudioPlayer.next
        val mineStart: (String) -> Unit = { id -> Repo.markPlayed(id) }
        // «підряд»: від старішого до новішого, як говорили
        val mineNext: suspend (String) -> Pair<String, String>? = { id ->
            val at = order.firstOrNull { it.id == id }
            order.filter { it.type == "voice" && at != null && it.chatId == at.chatId && it.ts > at.ts && it.localPath != null && it.dl == 0 }.minByOrNull { it.ts }?.let { it.id to it.localPath!! }
        }
        AudioPlayer.onStart = mineStart; AudioPlayer.next = mineNext
        // чат, у який повертаємось, міг уже поставити своє
        onDispose { if (AudioPlayer.onStart === mineStart) AudioPlayer.onStart = start; if (AudioPlayer.next === mineNext) AudioPlayer.next = next }
    }
    fun name(m: Msg): String {
        val ch = chats[m.chatId] ?: return ""
        val who = if (ch.isGroup) memberName(ua.dvoie.chat.data.Groups.members(ch).firstOrNull { it.uid == m.sender }) else ch.peerName
        return if (ch.isGroup && chatId == null) "$who · ${ch.peerName}" else who
    }
    AuroraBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(L("Непрослухані"), { nav.back() }) {
                Act(Lu.BellRing, L("Нагадування")) { Haptic.tick(v); often = true }
                if (left.isNotEmpty()) Act(Lu.CheckCheck, L("Позначити всі прослуханими")) { Haptic.confirm(v); list.orEmpty().forEach { Repo.markPlayed(it.id) } }
            }
            when {
                list == null -> {}
                shown.isEmpty() -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(Lu.Headphones, null, tint = c.onBrand, modifier = Modifier.size(38.dp)) }
                    Spacer(Modifier.height(18.dp))
                    Text(L("Усе прослухано"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(L("Нові голосові, кружечки й відео чекатимуть тут, доки ви їх не відкриєте."), color = c.secondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp,
                    bottom = 90.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.id }) { m ->
                        val st by AudioPlayer.state.collectAsState()
                        val now = st.id == m.id
                        val on = pick.has(m)
                        Row(Modifier.animateItem().fillMaxWidth().glass(Rd.m, strong = true, depth = 6.dp).clip(Rd.m).then(if (on) Modifier.background(c.accent.copy(alpha = 0.16f)) else Modifier)
                            .combinedClickable(onLongClickLabel = L("Вибрати"), onLongClick = { Haptic.long(v); pick.toggle(m) }) {
                                Haptic.tick(v)
                                when {
                                    pick.on -> pick.toggle(m)
                                    m.localPath == null || m.dl != 0 -> { Repo.retry(m); openInChat(nav, m) }
                                    m.type == "voice" -> AudioPlayer.toggle(m.id, m.localPath, name(m), m.chatId)
                                    m.type == "round" -> openInChat(nav, m)
                                    else -> openMedia(ctx, nav, m)
                                }
                            }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Lead(m, now && st.playing)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name(m), color = c.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((typeLabel(m.type, null, false, null) ?: "") + " · " + durText(if (now && st.durMs > 0) st.durMs - st.posMs else m.durationMs) + " · " + dayLower(dayLabel(m.ts)) + L(" о ") + timeOf(m.ts),
                                    color = c.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (now) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(c.secondary.copy(alpha = 0.25f))) {
                                    Box(Modifier.fillMaxWidth(st.progress.coerceIn(0f, 1f)).height(3.dp).background(c.accent))
                                }
                            }
                            if (pick.on) PickMark(on) else if (m.id in left) Box(Modifier.size(9.dp).clip(CircleShape).background(c.accent)) else Icon(Lu.Check, L("Прослухано"), tint = c.secondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        PickBar(pick, shown, chatId?.let { chats[it] }, nav, Modifier.align(Alignment.BottomCenter)) { l ->
            if (l.any { it.id in left }) Act(Lu.CheckCheck, L("Позначити прослуханим")) { Haptic.confirm(v); l.forEach { Repo.markPlayed(it.id) }; pick.clear() }
        }
    }
    if (often) UnheardDialog { often = false }
}

/** Як часто нагадувати — тут і в налаштуваннях сповіщень. */
@Composable
fun UnheardDialog(onDone: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    GlassDialog(onDone, confirmButton = { TextButton(onDone) { Text(L("Готово")) } }, title = { Text(L("Нагадувати про непрослухані")) }, text = {
        Column {
            Text(L("Голосові, кружечки й відео, які ви ще не відкривали, навіть якщо листування прочитане. У тихому режимі нагадувань немає."), color = c.secondary, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Unheard.hours.forEach { h ->
                val on = Unheard.every.intValue == h
                Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { Haptic.tick(v); Unheard.set(ctx, h) }.padding(horizontal = 6.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(unheardEvery(h), color = if (on) c.accent else c.text, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (on) Icon(Lu.Check, null, tint = c.accent, modifier = Modifier.size(18.dp))
                }
            }
        }
    })
}

@Composable
private fun Lead(m: Msg, playing: Boolean) {
    val c = LocalChat.current
    if (m.type == "voice") {
        Box(Modifier.size(46.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(if (playing) Lu.PauseFill else Lu.PlayFill, null, tint = c.onBrand) }
        return
    }
    val th = remember(m.thumb) { m.thumb?.let { runCatching { Crypto.b64d(it).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.asImageBitmap() }.getOrNull() } }
    Box(Modifier.size(46.dp).clip(if (m.type == "round") CircleShape else Rd.s).background(c.list), contentAlignment = Alignment.Center) {
        if (th != null) androidx.compose.foundation.Image(th, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (m.localPath != null && m.dl == 0) AsyncImage(File(m.localPath), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Icon(Lu.PlayFill, null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}
