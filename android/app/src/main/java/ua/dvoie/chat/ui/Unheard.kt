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
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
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
import ua.dvoie.chat.media.ListenQueue
import ua.dvoie.chat.media.NotifPlayer
import ua.dvoie.chat.media.RoundPlayer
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
    }
    fun plan(ctx: Context) = schedule(ctx, ExistingPeriodicWorkPolicy.KEEP)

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

    val since get() = videoSince
    fun flow(chatId: String?): Flow<List<Msg>> = if (chatId == null) Repo.dao.unheard(videoSince) else Repo.dao.unheardIn(chatId, videoSince)

    /** Запечатана капсула ще не для слухання. */
    fun ready(l: List<Msg>, now: Long = System.currentTimeMillis()) = l.filter { it.openAt <= now }

    /** Про що нагадати: свіже, не з беззвучних чатів і не те, про що просили більше не нагадувати. */
    internal fun due(l: List<Msg>, now: Long, quietBefore: Long, muted: (String) -> Boolean) =
        ready(l, now).filter { it.ts > now - FRESH && it.ts > quietBefore && !muted(it.chatId) }

    /** Що й у якому порядку грати підряд: чат за чатом (спершу свіжіший), у чаті — від старішого до новішого, як говорили. Відео — лише дотиком. */
    fun queue(l: List<Msg>): List<Msg> = l.filter { it.type != "video" }.groupBy { it.chatId }.values.sortedByDescending { g -> g.maxOf { it.ts } }.flatMap { g -> g.sortedBy { it.ts } }

    fun text(l: List<Msg>): String {
        val v = l.count { it.type == "voice" }; val r = l.count { it.type == "round" }; val f = l.count { it.type == "video" }
        return listOfNotNull(if (v > 0) L("голосових: {0}", v) else null, if (r > 0) L("кружечків: {0}", r) else null, if (f > 0) L("відео: {0}", f) else null).joinToString(", ")
    }

    suspend fun remind(ctx: Context, force: Boolean = false) {
        if (every.intValue == 0 && !force || Repo.inDecoy || Repo.foreground && !force) return
        // вночі в тихому режимі не чіпаємо: наступне нагадування — за розкладом
        if (Quiet.active() && !force) return
        val now = System.currentTimeMillis()
        Repo.loadLost()
        // чого вже не дістати, про те й не нагадуємо
        val l = due(Repo.dao.unheardList(videoSince), now, sp(ctx).getLong("hush", 0L)) { Prefs.isMuted(it) }.filter { !ListenQueue.gone(it, Repo.lostMedia.value) }
        val nm = NotificationManagerCompat.from(ctx)
        if (l.isEmpty()) { nm.cancel(NOTIF); return }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, L("Непрослухані повідомлення"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = L("Нагадування про голосові, кружечки й відео, які ще не відкривали")
            })
        val chats = l.map { it.chatId }.distinct()
        val who = if (Prefs.notifLevel() > 1) "" else chats.take(3).mapNotNull { Repo.dao.chat(it)?.peerName }.joinToString(", ") + if (chats.size > 3) "…" else ""
        fun list(code: Int, listen: Boolean) = PendingIntent.getActivity(ctx, code,
            Wishes.own(ctx, Intent(ctx, MainActivity::class.java)).putExtra("unheard", chats.singleOrNull() ?: "*").putExtra("listen", listen).putExtra("clips", if (listen) queue(l).take(50).map { it.id }.toTypedArray() else null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = list(NOTIF, false)
        // «Слухати» — картка програвача просто в шторці; з кодом на застосунок — через сам застосунок
        val clips = queue(l).take(50)
        val listen = if (clips.isEmpty()) null else if (AppLock.enabled.value || Prefs.notifLevel() > 0) list(NOTIF + 1, true) else NotifPlayer.reminder(ctx, NOTIF + 1, clips)
        val hush = PendingIntent.getBroadcast(ctx, NOTIF, Intent(ctx, UnheardHush::class.java).putExtra("ts", l.maxOf { it.ts }),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(if (who.isEmpty()) L("Є непрослухані повідомлення") else L("Ще не прослухано: {0}", Prefs.shown(who)))
            .setContentText(text(l)).setNumber(l.size)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(false).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .apply { if (listen != null) addAction(0, L("Слухати"), listen) }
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
        runCatching { Unheard.remind(applicationContext) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Repo.logError("unheard", it) }
        return Result.success()
    }
}

class UnheardHush : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = Unheard.hush(ctx, i.getLongExtra("ts", 0L))
}

fun unheardEvery(h: Int) = if (h == 0) L("Не нагадувати") else if (h == 24) L("Раз на добу") else L("Раз на {0} год", h)

@Composable
fun UnheardScreen(nav: NavController, chatId: String?) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    val raw by remember(chatId) { Unheard.flow(chatId) }.collectAsState(initial = null)
    val rows by remember { Repo.dao.chatRows() }.collectAsState(initial = emptyList())
    val chats = remember(rows) { rows.associate { it.chat.chatId to it.chat } }
    val lost by Repo.lostMedia.collectAsState()
    val pick = remember { MsgPick() }
    var often by remember { mutableStateOf(false) }
    // Прослухане зникає зі списку лише після виходу: інакше рядок тікав би з-під пальця просто під час відтворення.
    // Тримаємо самі номери, а вміст — завжди свіжий із бази: файл докачався, поставили реакцію
    val kept = remember(chatId) { mutableStateListOf<String>() }
    LaunchedEffect(raw) { raw?.let { l -> Repo.loadLost(); val had = kept.toSet(); kept.addAll(Unheard.ready(l).map { it.id }.filter { it !in had }) } }
    val shown by remember(chatId, kept.size) { Repo.dao.msgsFlow(kept.takeLast(900)) }.collectAsState(initial = emptyList())
    val left = remember(raw) { raw?.let { l -> Unheard.ready(l).map { it.id }.toSet() } }
    val queue = remember(shown) { Unheard.queue(shown) }

    val voice = AudioPlayer.state.collectAsState()
    val round = RoundPlayer.state.collectAsState()
    val cur by remember { derivedStateOf { voice.value.id ?: round.value.id } }
    val playing by remember { derivedStateOf { if (voice.value.id != null) voice.value.playing else round.value.playing } }
    val waiting = ListenQueue.waiting

    fun play(m: Msg) = ListenQueue.start(queue.filter { it.chatId == m.chatId }.map { it.id }, m.id)
    /** Усе непрослухане підряд. */
    fun playAll() { queue.filter { it.id in left.orEmpty() && !ListenQueue.gone(it, lost) }.map { it.id }.let { l -> l.firstOrNull()?.let { ListenQueue.start(l, it) } } }

    // Відео відкривається на весь екран; ще качається — щойно буде готове
    var wantVideo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(wantVideo, shown) { shown.firstOrNull { it.id == wantVideo && ListenQueue.ready(it) }?.let { wantVideo = null; openMedia(ctx, nav, it) } }
    fun tap(m: Msg) {
        Haptic.tick(v)
        when {
            m.id == waiting -> ListenQueue.cancelWait()
            m.id == cur -> ListenQueue.pauseOrResume()
            m.type != "video" -> play(m)
            ListenQueue.ready(m) -> openMedia(ctx, nav, m)
            wantVideo == m.id -> wantVideo = null
            ListenQueue.gone(m, lost) && (m.dl == ua.dvoie.chat.data.Space.GONE || m.remotePath == null || m.mediaKey == null) -> android.widget.Toast.makeText(ctx, L("Файл уже недоступний"), android.widget.Toast.LENGTH_SHORT).show()
            else -> { wantVideo = m.id; Repo.downloadNow(m.id) }
        }
    }
    // «Слухати» в нагадуванні, а застосунок був під кодом
    // саме те, про що нагадували: старі й «не нагадувати» самі не грають
    val wish = ListenQueue.wish?.takeIf { it.chat == chatId }
    LaunchedEffect(wish, queue, left, AppLock.covered) {
        if (wish == null || AppLock.covered || left == null || queue.none { it.id in left }) return@LaunchedEffect
        ListenQueue.wish = null
        val l = wish.of(queue.map { it.id }.filter { it in left }); l.firstOrNull()?.let { ListenQueue.start(l, it) }
    }
    LaunchedEffect(Unit) { Unheard.cancel(ctx) }
    DisposableEffect(Unit) { onDispose { ListenQueue.cancelWait() } }

    val ls = rememberLazyListState()
    // черга перейшла до наступного — рядок сам виїжджає на екран
    LaunchedEffect(cur) {
        val i = shown.indexOfFirst { it.id == cur }
        val info = ls.layoutInfo
        if (i >= 0 && info.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size < info.viewportEndOffset - info.afterContentPadding }) ls.animateScrollToItem(i)
    }

    AuroraBackground(Modifier.fillMaxSize(), rest = { ls.isScrollInProgress }) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(L("Непрослухані"), { nav.back() }) {
                Act(Lu.BellRing, L("Нагадування")) { Haptic.tick(v); often = true }
                if (!left.isNullOrEmpty()) Act(Lu.CheckCheck, L("Позначити всі прослуханими")) { Haptic.confirm(v); Repo.markAllPlayed(chatId, Unheard.since) }
            }
            // грає щось не з цього списку — керування ним, як у списку чатів
            if (cur != null && shown.none { it.id == cur }) MiniPlayer { nav.navigate("chat/$it") }
            when {
                left == null || shown.isEmpty() && (kept.isNotEmpty() || left.isNotEmpty()) -> {}
                shown.isEmpty() -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(Lu.Headphones, null, tint = c.onBrand, modifier = Modifier.size(38.dp)) }
                    Spacer(Modifier.height(18.dp))
                    Text(L("Усе прослухано"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(L("Нові голосові, кружечки й відео чекатимуть тут, доки ви їх не відкриєте."), color = c.secondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
                else -> {
                    val rest = queue.filter { it.id in left && it.id != cur && !ListenQueue.gone(it, lost) }
                    val mine = queue.any { it.id == cur || it.id == waiting }
                    if (rest.isNotEmpty() || mine) ListenAll(rest, mine, mine && (playing || waiting != null), { Haptic.tick(v); if (waiting != null) ListenQueue.cancelWait() else if (mine) ListenQueue.pauseOrResume() else playAll() })
                    LazyColumn(Modifier.fillMaxSize(), ls, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp,
                        bottom = 90.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shown, key = { it.id }) { m ->
                            UnheardRow(m, ListenQueue.title(m, chats[m.chatId]).let { t -> if (chatId != null) t.substringBefore(" · ") else t }, active = m.id == cur, playing = m.id == cur && playing,
                                waiting = m.id == waiting || m.id == wantVideo, gone = ListenQueue.gone(m, lost), heard = m.id !in left, pick = pick, nav = nav, onPlay = { tap(m) }, modifier = Modifier.animateItem(placementSpec = null))   // рядки зсуває сама зміна висоти — друга анімація їх накладала
                        }
                    }
                }
            }
        }
        PickBar(pick, shown, chatId?.let { chats[it] }, nav, Modifier.align(Alignment.BottomCenter)) { l ->
            if (l.any { it.id in left.orEmpty() }) Act(Lu.CheckCheck, L("Позначити прослуханим")) { Haptic.confirm(v); l.forEach { Repo.markPlayed(it.id) }; pick.clear() }
        }
    }
    if (often) UnheardDialog { often = false }
}

/** Велика кнопка вгорі: слухати все підряд; коли вже грає — пауза й «далі». */
@Composable
private fun ListenAll(rest: List<Msg>, mine: Boolean, on: Boolean, onClick: () -> Unit) {
    val c = LocalChat.current
    val v = LocalView.current
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(Rd.m).background(c.brand).clickable(onClick = onClick).padding(start = 16.dp, end = 6.dp).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) Lu.PauseFill else Lu.PlayFill, null, tint = c.onBrand, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(if (on) L("Пауза") else if (mine) L("Продовжити") else L("Слухати все"), color = c.onBrand, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
            if (rest.isNotEmpty()) Text((if (mine) L("Ще") + " " else "") + Unheard.text(rest) + " · " + durText(rest.sumOf { it.durationMs }), color = c.onBrand.copy(alpha = 0.85f), fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (mine && ListenQueue.hasNext(ListenQueue.waiting ?: ListenQueue.playing())) Act(Lu.SkipForward, L("Далі"), c.onBrand) { Haptic.tick(v); ListenQueue.skip() }
    }
}

/** Рядок «Непрослуханих»: грає просто тут. Поки грає — хвиля чи сам кружечок, швидкість, реакція, відповідь. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun UnheardRow(m: Msg, who: String, active: Boolean, playing: Boolean, waiting: Boolean, gone: Boolean, heard: Boolean, pick: MsgPick, nav: NavController, onPlay: () -> Unit, modifier: Modifier) {
    val c = LocalChat.current
    val v = LocalView.current
    val ctx = LocalContext.current
    val on = pick.has(m)
    Column(modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 6.dp).clip(Rd.m).then(if (on || active) Modifier.background(c.accent.copy(alpha = if (on) 0.16f else 0.08f)) else Modifier)
        .combinedClickable(onLongClickLabel = L("Вибрати"), onLongClick = { Haptic.long(v); pick.toggle(m) }) { if (pick.on) { Haptic.tick(v); pick.toggle(m) } else onPlay() }
        .animateContentSize(spring(0.85f, 420f)).padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Lead(m, playing, waiting, gone) { if (pick.on) pick.toggle(m) else onPlay() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!heard) { Box(Modifier.size(8.dp).clip(CircleShape).background(c.accent)); Spacer(Modifier.width(6.dp)) }
                    Text(who, color = c.text, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(when {
                    waiting -> L("Зараз увімкнеться")
                    gone -> (typeLabel(m.type, null, false, null) ?: "") + " · " + durText(m.durationMs) + " · " + L("файл уже недоступний")
                    else -> (typeLabel(m.type, null, false, null) ?: "") + " · " + durText(m.durationMs) + " · " + dayLower(dayLabel(m.ts)) + L(" о ") + timeOf(m.ts)
                }, color = c.secondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)   // час надсилання — в кінці рядка: одним рядком він зникав першим
            }
            if (pick.on) PickMark(on, Modifier.padding(horizontal = 13.dp))
            else {
                if (heard && !active) Icon(Lu.Check, L("Прослухано"), tint = c.secondary, modifier = Modifier.size(16.dp))
                Act(Lu.MessageCircle, L("Показати в чаті"), c.secondary) { Haptic.tick(v); openInChat(nav, m) }
            }
        }
        if (active) {
            if (m.type == "round") Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) { RoundVideo(m.id, m.chatId, who, m.localPath, 232.dp, c.accent, null) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (m.type == "voice") {
                    val st = AudioPlayer.state.collectAsState()
                    val at by remember { androidx.compose.runtime.derivedStateOf { durText(st.value.posMs) + " / " + durText(st.value.durMs) } }
                    val speed by AudioPlayer.speed.collectAsState()
                    Column(Modifier.padding(start = 4.dp)) {
                        Waveform(m.waveform, m.id, { st.value.progress }, c.accent, c.accent.copy(alpha = 0.5f), m.durationMs) { f -> m.localPath?.let { AudioPlayer.seek(m.id, it, f, st.value.title, m.chatId) } }
                        Text(at, color = c.secondary, fontSize = 11.5.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(if (speed == 1f) "1×" else if (speed == 1.5f) "1,5×" else "2×", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(Rd.s).clickable(onClickLabel = L("Швидкість")) { Haptic.tick(v); AudioPlayer.cycleSpeed() }.padding(horizontal = 10.dp, vertical = 12.dp))
                } else Spacer(Modifier.weight(1f))
                Act(Lu.Reply, L("Відповісти"), c.accent) { Haptic.tick(v); openInChat(nav, m, reply = true) }
            }
            // ті самі швидкі реакції, що й у меню повідомлення; ➕ — усі смайлики
            var all by remember(m.id) { mutableStateOf(false) }
            fun put(e: String) { Haptic.tick(v); if (m.reactionMine != e) QuickReactions.used(ctx, e); Repo.react(m, e); all = false }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickReactionRow(m.reactionMine, ::put) { e -> Haptic.long(v); Prefs.setDoubleTap(e); android.widget.Toast.makeText(ctx, L("Подвійний дотик тепер ставить {0}", e), android.widget.Toast.LENGTH_SHORT).show() }
                Act(Lu.Plus, L("Усі емодзі"), c.accent) { Haptic.tick(v); all = true }
            }
            if (all) GlassSheet(onDismissRequest = { all = false }) { EmojiGrid(380.dp, Modifier.padding(horizontal = 8.dp)) { put(it) } }
        }
    }
}

/** Як часто нагадувати — тут і в налаштуваннях сповіщень. */
@Composable
fun UnheardDialog(onDone: () -> Unit) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    GlassDialog(onDone, confirmButton = { TextButton(onDone) { Text(L("Готово")) } }, title = { Text(L("Нагадувати про непрослухані")) }, text = {
        Column {
            Text(L("Голосові, кружечки й відео, які ви ще не відкривали, навіть якщо листування прочитане. У тихому режимі нагадувань немає."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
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

/** Кнопка рядка: грати, пауза, завантаження чи «спробувати ще раз»; у кружечка й відео — на його кадрі. */
@Composable
private fun Lead(m: Msg, playing: Boolean, waiting: Boolean, gone: Boolean, onClick: () -> Unit) {
    val c = LocalChat.current
    val pic = m.type != "voice"
    val th = remember(m.thumb) { m.thumb?.let { runCatching { Crypto.b64d(it).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) }?.asImageBitmap() }.getOrNull() } }
    val what = if (playing) L("Пауза") else if (m.type == "voice") L("Слухати") else L("Дивитися")
    Box(Modifier.size(50.dp).clip(if (m.type == "video") Rd.s else CircleShape).then(if (pic) Modifier.background(c.list) else if (gone) Modifier.background(c.secondary.copy(alpha = 0.3f)) else Modifier.background(c.brand))
        .clickable(onClickLabel = what, onClick = onClick), contentAlignment = Alignment.Center) {
        if (pic && th != null) androidx.compose.foundation.Image(th, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (pic && m.localPath != null && m.dl == 0) AsyncImage(File(m.localPath), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (pic) Box(Modifier.fillMaxSize().background(c.scrim))
        val tint = if (pic) Color.White else c.onBrand
        if (waiting) LoadRing(m.id, tint, 26.dp)
        else Icon(if (gone) Lu.RefreshCw else if (playing) Lu.PauseFill else Lu.PlayFill, what, tint = tint, modifier = Modifier.size(24.dp))
    }
}
