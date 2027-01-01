package ua.dvoie.chat.push

import ua.dvoie.chat.L

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.Sounds
import kotlin.math.abs

/**
 * Пуш приходить порожнім (лише "є нове повідомлення в чаті X").
 * Телефон сам забирає шифротекст, розшифровує і показує сповіщення.
 */
class PushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Repo.scope.launch { runCatching { Repo.registerToken() } }
    }

    /** Google викинув частину пушів (телефон довго був вимкнений, їх назбиралось понад 100) — забираємо все самі. */
    override fun onDeletedMessages() { ua.dvoie.chat.data.InboxWorker.enqueue(applicationContext) }

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        runCatching { ua.dvoie.chat.data.BackOnline.onLink(applicationContext, sure = true) }   // пуш дійшов — зв'язок є
        Repo.diag("lastPush", mapOf("type" to (d["type"] ?: ""), "prio" to message.priority, "origPrio" to message.originalPriority))
        // Google знижує терміновість застосункам, що будять даремно, — тоді й дзвінок приходить запізно. Стежимо, чи не про нас це
        ua.dvoie.chat.data.Metrics.tally("push_" + (d["type"] ?: "none")); if (message.originalPriority == RemoteMessage.PRIORITY_HIGH && message.priority != RemoteMessage.PRIORITY_HIGH) ua.dvoie.chat.data.Metrics.tally("push_lowered")
        ua.dvoie.chat.data.Quality.push(d["type"], message.sentTime, d["msgId"] ?: d["sigId"])
        when (d["type"]) {
            "call", "hangup" -> runBlocking {
                val chatId = d["chatId"] ?: return@runBlocking
                val sigId = d["sigId"] ?: return@runBlocking
                if (Repo.inDecoy && Repo.dao.chat(chatId) == null) return@runBlocking   // код під примусом — справжні дзвінки не показуємо
                withTimeoutOrNull(9_000) { runCatching { ua.dvoie.chat.call.CallManager.fetchAndHandle(chatId, sigId) } }
            }
            "note" -> runBlocking {
                val chatId = d["chatId"] ?: return@runBlocking
                val noteId = d["noteId"] ?: return@runBlocking
                if (Repo.inDecoy) return@runBlocking
                withTimeoutOrNull(9_000) { runCatching { ua.dvoie.chat.data.Shared.onPushNote(this@PushService, chatId, noteId, d["action"] ?: "create") } }
            }
            "msg", "gmsg" -> {
                val chatId = d["chatId"] ?: return
                val msgId = d["msgId"] ?: return
                val done = runBlocking {
                    withTimeoutOrNull(9_000) {
                        // Тайм-аут і «client is offline» — не помилки: конверт лишається на сервері, його забере InboxWorker
                        try { Repo.fetchAndProcess(chatId, msgId); true }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) {
                            val offline = e is com.google.firebase.firestore.FirebaseFirestoreException &&
                                e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
                            if (!offline) Repo.logError("push", e)
                            false
                        }
                    }
                }
                // Не встигли чи немає зв'язку: живий слухач міг би забрати й сам, але система може приспати застосунок раніше
                if (done != true) ua.dvoie.chat.data.InboxWorker.enqueue(applicationContext)
                // Невеликі файли (голосові, фото) завантажуємо одразу, поки телефон «прокинувся» від пуша.
                runBlocking { withTimeoutOrNull(8_000) { runCatching { Repo.downloadPending(maxBytes = 2_000_000L) } } }
                if (runBlocking { runCatching { Repo.dao.wanted().isNotEmpty() }.getOrDefault(true) }) Repo.scheduleDownloads()
            }
        }
    }
}

/** Кнопки в сповіщенні: "Відповісти" і "Прочитано". */
class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val chatId = intent.getStringExtra("chatId") ?: return
        val pending = goAsync()
        ua.dvoie.chat.data.Metrics.count(when (intent.action) { Notifier.ACTION_REPLY -> "notif_reply"; Notifier.ACTION_BUZZ -> "notif_buzz"; Notifier.ACTION_ANSWER -> "notif_answer"; else -> "notif_read" })
        Repo.scope.launch {
            try {
                // goAsync дає приймачу лише кілька секунд: без мережі не чекаємо до ANR — повідомлення вже в базі
                // й піде само, щойно з'явиться зв'язок (чекаємо тут лише заради «Прочитано» й прибирання сповіщення)
                kotlinx.coroutines.withTimeoutOrNull(8_000) {
                    when (intent.action) {
                        Notifier.ACTION_REPLY -> {
                            val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()
                            if (!text.isNullOrBlank()) Repo.sendText(chatId, text, null).join()
                            Repo.markRead(chatId).join()
                        }
                        Notifier.ACTION_READ -> Repo.markRead(chatId).join()
                        Notifier.ACTION_ANSWER -> { val id = intent.getStringExtra("msg"); val e = intent.getStringExtra("e"); if (id != null && e != null) Repo.answer(id, e).join(); Repo.markRead(chatId).join() }
                        Notifier.ACTION_BUZZ -> { NotificationManagerCompat.from(ctx).cancel(("buzz$chatId").hashCode()); Repo.sendBuzz(chatId, listOf(0L, 180L, 620L, 180L)).join(); return@withTimeoutOrNull }
                    }
                }
                if (intent.action != Notifier.ACTION_BUZZ) Notifier.cancel(ctx, chatId)
            } finally {
                pending.finish()
            }
        }
    }
}

object Notifier {
    const val CH_MSG = "messages_v2"
    const val CH_URGENT = "urgent_v1"

    /** Канал «Терміново»: гучний звук тривоги, довга вібрація; просить пропуск крізь «Не турбувати» (дає лише користувач). */
    fun urgentChannel(ctx: Context): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_URGENT) == null) {
            nm.createNotificationChannel(NotificationChannel(CH_URGENT, L("Терміново"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = L("Повідомлення, позначені співрозмовником як «Терміново», надходять зі звуком навіть у тихому режимі Dvoie")
                enableVibration(true); vibrationPattern = longArrayOf(0, 500, 200, 500, 200, 900)
                enableLights(true); lightColor = 0xFFFF4D4F.toInt()
                setBypassDnd(true)
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            })
        }
        return CH_URGENT
    }
    const val ACTION_REPLY = "ua.dvoie.chat.REPLY"
    const val ACTION_READ = "ua.dvoie.chat.READ"
    const val ACTION_BUZZ = "ua.dvoie.chat.BUZZ"
    const val ACTION_ANSWER = "ua.dvoie.chat.ANSWER"
    const val KEY_REPLY = "reply"
    private val avatarColors = intArrayOf(
        0xFFE17076.toInt(), 0xFFFAA774.toInt(), 0xFFA695E7.toInt(), 0xFF7BC862.toInt(),
        0xFF6EC9CB.toInt(), 0xFF65AADD.toInt(), 0xFFEE7AAE.toInt()
    )

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("messages")
        nm.deleteNotificationChannel("updates")   // сайтова версія з самооновленням прибрана 21.12.2026 — оновлює Google Play
        nm.createNotificationChannel(
            NotificationChannel(CH_MSG, L("Повідомлення"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = L("Нові повідомлення")
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 120, 80, 120)
                enableLights(true)
                lightColor = 0xFF7C5CFF.toInt()
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT).build()
                )
            }
        )
    }

    fun preview(m: Msg): String = if (m.once) L("🔥 Одноразове повідомлення") else if (m.openAt > System.currentTimeMillis()) L("📦 Капсула часу · відкриється {0}", ua.dvoie.chat.ui.Capsules.dateLabel(m.openAt)) else when (m.type) {
        "image" -> if (m.text.isNullOrEmpty()) L("📷 Фото") else "📷 " + ua.dvoie.chat.ui.RichText.plain(m.text)
        "video" -> if (m.text.isNullOrEmpty()) L("🎬 Відео") else "🎬 " + ua.dvoie.chat.ui.RichText.plain(m.text)
        "voice" -> L("🎤 Голосове повідомлення")
        "round" -> L("📹 Відеоповідомлення")
        "gif" -> "GIF"
        "sticker" -> L("Стікер")
        "call" -> callText(m)
        "location" -> L("📍 Геопозиція")
        "live" -> L("📡 Геопозиція наживо")
        "file" -> "📎 " + (m.fileName ?: L("Файл"))
        else -> ua.dvoie.chat.ui.Ask.of(m)?.let { ua.dvoie.chat.ui.RichText.plain(ua.dvoie.chat.ui.Ask.question(m, it, ua.dvoie.chat.data.Groups.isGroupId(m.chatId))) } ?: m.text?.let { ua.dvoie.chat.ui.RichText.plain(it) } ?: ""
    }

    fun callText(m: Msg): String {
        val p = (m.text ?: "").split("|")
        val video = p.getOrNull(0) == "v"
        val answered = p.getOrNull(2) == "1"
        val kind = if (video) L("відеодзвінок") else L("дзвінок")
        return when {
            answered -> (if (video) "🎥 " else "📞 ") + (if (m.fromMe) L("Вихідний ") else L("Вхідний ")) + kind
            m.fromMe -> L("📞 Скасований ") + kind
            else -> L("📞 Пропущений ") + kind
        }
    }

    /** Звук усередині застосунку, коли чат не відкритий (як у Telegram). */
    private fun inAppSound(ctx: Context) {
        if (ua.dvoie.chat.ui.Quiet.active()) return
        runCatching {
            RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
        }
    }

    internal suspend fun avatar(ctx: Context, chat: Chat): Bitmap {
        val size = 128
        chat.peerPhoto?.let { url ->
            // не довше 1,5 с: без фото в кеші й на слабкому зв'язку сповіщення важливіше за аватар (буде з літерами)
            val bmp = runCatching {
                withTimeoutOrNull(1_500) {
                    ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(size).allowHardware(false).build())
                        .image?.toBitmap(size, size)
                }
            }.getOrNull()
            if (bmp != null) return circle(bmp)
        }
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = avatarColors[Math.floorMod((if (chat.isGroup) chat.chatId else chat.peerUid).hashCode(), avatarColors.size)]
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = size * 0.4f
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        val init = chat.peerName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
            .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
        c.drawText(init, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
        return b
    }

    private fun circle(src: Bitmap): Bitmap {
        val s = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val path = Path().apply { addCircle(s / 2f, s / 2f, s / 2f, Path.Direction.CW) }
        c.clipPath(path)
        c.drawBitmap(src, 0f, 0f, null)
        return out
    }

    /** Коли й про що востаннє сповіщали в чаті: час, чи було це фото/відео, від кого. */
    private val lastAlert = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, Boolean, String?>>()

    /** true — сповіщення справді віддано системі (лише такі йдуть у статистику затримок). */
    suspend fun showChat(ctx: Context, chatId: String): Boolean {
        // Відкритий саме цей чат — повідомлення й так перед очима. В інших випадках (список чатів, інший чат,
        // налаштування) — звичайне сповіщення зі спливанням, як коли застосунок закритий.
        if (Repo.foreground && Repo.activeChat == chatId) return false
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
            Repo.diag("notifBlocked", mapOf("reason" to "notifications disabled for app"))
            return false
        }
        val chat = Repo.dao.chat(chatId) ?: return false
        val msgs = Repo.dao.unseen(chatId).reversed()
        if (msgs.isEmpty()) { cancel(ctx, chatId, answers = false); return false }   // відповідь на моє питання приходить саме так — без нових повідомлень

        val total = Repo.dao.unseenCount(chatId)
        val ava = avatar(ctx, chat)
        if (Repo.dao.chat(chatId) == null) return false   // поки вантажилось фото, ввели код під примусом: шторку вже прибрано, і повертати туди ім'я не можна
        val me = Person.Builder().setName(L("Ви")).build()
        val peer = Person.Builder().setName(chat.peerName).setKey(chat.peerUid)
            .setIcon(IconCompat.createWithBitmap(ava)).build()
        val style = NotificationCompat.MessagingStyle(me)
        if (chat.isGroup) {
            // Група: назва — заголовок розмови, кожне повідомлення — від свого автора
            val people = ua.dvoie.chat.data.Groups.members(chat).associateBy { it.uid }
            style.setConversationTitle(chat.peerName).setGroupConversation(true)
            msgs.forEach { m ->
                val who = m.sender?.let { people[it] }
                val person = if (m.type == "sys" || who == null) null
                    else Person.Builder().setName(ua.dvoie.chat.ui.memberName(who)).setKey(who.uid).build()
                style.addMessage((if (m.urgent) "🚨 " else "") + preview(m), m.ts, person)
            }
        } else msgs.forEach { style.addMessage((if (it.urgent) "🚨 " else "") + preview(it), it.ts, peer) }

        // «Вміст сповіщень» (Налаштування → Сповіщення): 0 — усе, 1 — лише хто, 2 — нічого
        val level = ua.dvoie.chat.ui.Prefs.notifLevel()
        val count = if (total == 1) L("Нове повідомлення") else L("Нових повідомлень: {0}", total)
        // з кодом на застосунок «Відповісти» не даємо: інакше з чужих рук можна писати від мого імені, не знаючи коду
        val canReply = level == 0 && !ua.dvoie.chat.ui.AppLock.enabled.value && ua.dvoie.chat.data.Groups.canWrite(chat, Repo.uid)

        val code = chatId.hashCode()
        // Останнє — кружечки чи голосові: дотик по сповіщенню веде до першого з них (сам не вмикає — власник, 21.12),
        // кнопка «Дивитися» / «Слухати» грає одразу, у системній картці програвача в шторці ([NotifPlayer])
        val clips = msgs.takeLastWhile { (it.type == "round" || it.type == "voice") && !it.once && it.openAt <= System.currentTimeMillis() }
        val clip = clips.firstOrNull()
        val open = PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).putExtra("chatId", chatId).putExtra("play", clip?.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val playPi = clip?.let { ua.dvoie.chat.media.NotifPlayer.action(ctx, code + 3, chatId, clips) }
        val replyPi = PendingIntent.getBroadcast(
            ctx, code + 1,
            Intent(ctx, NotifActionReceiver::class.java).setAction(ACTION_REPLY).putExtra("chatId", chatId),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT   // guard:mutable-pi сюди система кладе набрану відповідь; адресат — лише наш приймач
        )
        val readPi = PendingIntent.getBroadcast(
            ctx, code + 2,
            Intent(ctx, NotifActionReceiver::class.java).setAction(ACTION_READ).putExtra("chatId", chatId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val replyAction = NotificationCompat.Action.Builder(0, L("Відповісти"), replyPi)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel(L("Повідомлення@@одне")).build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(true)
            .build()
        val readAction = NotificationCompat.Action.Builder(0, L("Прочитано"), readPi)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        // Тихий режим — окремий канал з низькою важливістю: без звуку, вібрації, спливання й підсвічування екрана
        // «Терміново» (останнє повідомлення, свіже, отримувач не вимкнув пропуск) — гучно попри тишу й беззвучний чат
        val last = msgs.last()
        // питання без моєї відповіді — хай після нього вже щось написали («Гукнути» саме так і робить); відповідь — реакція, тож дозволена й там, де пишуть лише адміни
        val asked = msgs.lastOrNull { !it.fromMe && it.reactionMine == null && ua.dvoie.chat.ui.Ask.of(it) != null }; val ask = asked?.let { ua.dvoie.chat.ui.Ask.of(it) }
        val canAnswer = level == 0 && !ua.dvoie.chat.ui.AppLock.enabled.value && (!chat.isGroup || ua.dvoie.chat.data.Groups.active(chat))
        // «потрібна допомога» лишається терміновою довше: могло дійти аж тоді, коли з'явився зв'язок
        val sos = last.text?.startsWith(ua.dvoie.chat.ui.Ask.SOS) == true
        val urgent = last.urgent && ua.dvoie.chat.ui.Quiet.urgentPass.value && System.currentTimeMillis() - last.ts < (if (sos) 12 * 60 else 30) * 60_000L
        // сповіщення чату вимкнено зовсім: доходить лише «потрібна допомога»
        if (ua.dvoie.chat.ui.Prefs.isOff(chatId) && !(urgent && sos)) return false
        val quiet = ua.dvoie.chat.ui.Quiet.active() && !urgent
        // Мене згадали в групі («@мійнікнейм») — звук попри «Без звуку» для групи (але не попри тихий режим)
        val mentioned = chat.isGroup && ua.dvoie.chat.ui.Mentions.mentions(last.text,
            Repo.me.value?.username ?: ua.dvoie.chat.data.Groups.members(chat).firstOrNull { it.uid == Repo.uid }?.username)
        // Альбом: фото йдуть одне за одним — звук і вібрація один раз, далі сповіщення лише оновлюється
        val now = android.os.SystemClock.elapsedRealtime()
        val prevAlert = lastAlert.put(chatId, Triple(now, last.type == "image" || last.type == "video", last.sender))
        val burst = prevAlert != null && prevAlert.second && (last.type == "image" || last.type == "video") &&
            prevAlert.third == last.sender && now - prevAlert.first < 10_000 && !urgent
        if (level < 2) ua.dvoie.chat.ui.Shortcuts.ensure(ctx, chat, ava)
        val n = NotificationCompat.Builder(ctx, when {
                urgent -> urgentChannel(ctx)
                quiet -> ua.dvoie.chat.ui.Quiet.channel(ctx)
                else -> ua.dvoie.chat.ui.Sounds.channel(ctx, ua.dvoie.chat.ui.Sounds.MSG, chatId)
            })
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7C5CFF.toInt())
            .apply {
                when (level) {
                    0 -> setLargeIcon(ava).setStyle(style)
                    1 -> setLargeIcon(ava).setContentTitle(chat.peerName).setContentText(count)   // guard:notif рівень 1 — саме «лише ім'я»
                    else -> setContentTitle("Dvoie").setContentText(count)
                }
            }
            .setContentIntent(open)
            .apply { if (level < 2) setShortcutId(ua.dvoie.chat.ui.Shortcuts.id(chatId)) }
            // «Писати можуть лише адміни», а я ні — без «Відповісти» (відповідь однаково не пішла б)
            // питання з готовими відповідями — кнопками просто тут; «потрібна допомога» відкриває застосунок: там одразу й місце
            .apply { if (canAnswer) ask?.emoji?.forEach { e -> addAction(0, "$e ${ask.brief(e)}", if (e == ua.dvoie.chat.ui.Ask.SOS) PendingIntent.getActivity(ctx, code + 6,
                ua.dvoie.chat.ui.Wishes.own(ctx, Intent(ctx, MainActivity::class.java)).putExtra("chatId", chatId).putExtra("sos", asked!!.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                else PendingIntent.getBroadcast(ctx, (asked!!.id + e).hashCode(), Intent(ctx, NotifActionReceiver::class.java).setAction(ACTION_ANSWER).putExtra("chatId", chatId).putExtra("msg", asked.id).putExtra("e", e), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) } }
            .apply { if (canReply && (ask == null || !canAnswer || ask.emoji.size < 3)) addAction(replyAction) }
            // без setAuthenticationRequired: воно згортає шторку, а картка має грати в ній. На заблокованому екрані з прихованим вмістом Android ховає й кнопки
            .apply { if (playPi != null) addAction(0, if (clip.type == "round") L("Дивитися") else L("Слухати"), playPi) }
            .apply { if (last.type == "call" && !last.fromMe && !chat.isGroup) addAction(0, L("Передзвонити"), PendingIntent.getActivity(ctx, code + 5,
                ua.dvoie.chat.ui.Wishes.own(ctx, Intent(ctx, MainActivity::class.java)).putExtra("chatId", chatId).putExtra("call", last.text?.startsWith("v") == true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
            .apply { if (ask == null || !canAnswer) addAction(readAction) }
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setNumber(total)
            .setOnlyAlertOnce(burst)
            .setWhen(msgs.last().ts)
            .setShowWhen(true)
            .setSilent(!urgent && (quiet || last.silent || (ua.dvoie.chat.ui.Prefs.isMuted(chatId) && !mentioned)))
            .build()
        if (Repo.dao.chat(chatId) == null) return false
        return try { NotificationManagerCompat.from(ctx).notify(code, n); true } catch (_: SecurityException) { false }
    }

    /** Людина вибрала «без імен» — жодне сповіщення, і службове теж, не каже, з ким вона листується. */
    private fun nameless() = ua.dvoie.chat.ui.Prefs.notifLevel() > 1

    /** Немає інтернету, а повідомлення таки отримали: тихий рядок у шторці, без тексту повідомлення. */
    fun showMeshGot(ctx: Context, chatId: String, peerName: String) {
        ctx.getSystemService(android.app.NotificationManager::class.java)?.createNotificationChannel(
            android.app.NotificationChannel("mesh_got", L("Доставлено без інтернету"), android.app.NotificationManager.IMPORTANCE_LOW))
        val code = ("meshgot$chatId").hashCode()
        val pi = PendingIntent.getActivity(ctx, code, Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("chatId", chatId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, "mesh_got").setSmallIcon(R.drawable.ic_notif).setColor(0xFF2BB673.toInt())
            .setContentTitle(L("Доставлено без інтернету")).setContentText(if (nameless()) L("Повідомлення дійшло через мережу Dvoie") else L("{0}: повідомлення дійшло через мережу Dvoie", ua.dvoie.chat.ui.Prefs.shown(peerName))).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pi).setAutoCancel(true).setSilent(true).build()
        try { NotificationManagerCompat.from(ctx).notify(code, n) } catch (_: SecurityException) {}
    }

    /** Фонова відправка здалася (вичерпано спроби), а застосунок закритий — інакше «!» ніхто не побачить. Тап — у чат. */
    fun showSendFailed(ctx: Context, chatId: String, peerName: String) {
        ctx.getSystemService(android.app.NotificationManager::class.java)?.createNotificationChannel(
            android.app.NotificationChannel("send_failed", L("Не надіслано"), android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val code = ("fail" + chatId).hashCode()
        val pi = PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("chatId", chatId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, "send_failed")
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7C5CFF.toInt())
            .setContentTitle(L("Не вдалося надіслати"))
            .setContentText(if (nameless()) L("Відкрийте чат і натисніть «Повторити»") else L("{0}: відкрийте чат і натисніть «Повторити»", ua.dvoie.chat.ui.Prefs.shown(peerName)))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(code, n) } catch (_: SecurityException) {}
    }

    /** Стан, від якого залежать сповіщення: для екрана перевірки. [blocked] — вимкнений чи притишений канал повідомлень. */
    data class Health(val permission: Boolean, val channel: Boolean, val battery: Boolean, val blocked: String = CH_MSG,
        /** Дзвінки: канал не притишено ([callsId] — який саме) і їх дозволено показувати на весь екран (Android 14+ — окремий дозвіл). */
        val calls: Boolean = true, val callsId: String = "", val full: Boolean = true,
        /** Нагадування приходять хвилина в хвилину. */ val exact: Boolean = true)

    fun health(ctx: Context): Health {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // Зі своїм звуком повідомлення йдуть іншим каналом (Sounds.channel) — перевіряємо ті, що справді працюють
        val used = Sounds.channel(ctx, Sounds.MSG, null)
        val ch = nm.notificationChannels.filter { it.id == used || (it.id.startsWith("msg_") && !it.id.startsWith("msg_all_")) }
            .firstOrNull { it.importance < NotificationManager.IMPORTANCE_DEFAULT }
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        val ring = Sounds.channel(ctx, Sounds.CALL, null)
        val dull = nm.notificationChannels.filter { it.id == ring || (it.id.startsWith("call_") && !it.id.startsWith("call_all_") && it.id != ua.dvoie.chat.call.CallService.CH_ONGOING) }.firstOrNull { it.importance < NotificationManager.IMPORTANCE_HIGH }
        return Health(
            calls = dull == null, callsId = dull?.id ?: ring,
            full = android.os.Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent(), exact = ua.dvoie.chat.data.Reminders.exact(ctx),
            permission = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
            channel = ch == null,
            battery = pm.isIgnoringBatteryOptimizations(ctx.packageName),
            blocked = ch?.id ?: used,
        )
    }

    /** Тестове сповіщення: показує, що телефон узагалі вміє їх показувати. */
    fun test(ctx: Context) {
        // тим самим каналом, що й справжні повідомлення, — інакше перевірка нічого не доводить
        val n = NotificationCompat.Builder(ctx, if (ua.dvoie.chat.ui.Quiet.active()) ua.dvoie.chat.ui.Quiet.channel(ctx) else Sounds.channel(ctx, Sounds.MSG, null))
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFF7C5CFF.toInt())
            .setContentTitle("Dvoie")
            .setContentText(L("Сповіщення працюють 💜"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(42, n) } catch (_: SecurityException) {}
    }

    /** Сповіщення чату вимкнули зовсім: прибираємо те, що вже показано («потрібна допомога» лишається). */
    fun hush(ctx: Context, chatId: String) {
        cancel(ctx, chatId, answers = false); val nm = NotificationManagerCompat.from(ctx)
        nm.cancel("ask", chatId.hashCode()); listOf("back", "cap", "buzz", "np").forEach { nm.cancel((it + chatId).hashCode()) }
        ua.dvoie.chat.call.RadioNotif.cancel(ctx, chatId)
    }

    fun cancel(ctx: Context, chatId: String, answers: Boolean = true) {
        val nm = NotificationManagerCompat.from(ctx); val code = chatId.hashCode(); nm.cancel(code)
        if (answers) { nm.cancel("ask", code); runCatching { nm.activeNotifications.filter { it.id == code && it.tag?.startsWith("sos:") == true }.forEach { nm.cancel(it.tag, code) } } }
    }

    /** На моє питання відповіли ([ua.dvoie.chat.ui.Ask]): хто й що — одразу, одним сповіщенням на чат, яке лише оновлюється. 🆘 — окремим від кожного: чуже «усе гаразд» його не закриє. */
    suspend fun answered(ctx: Context, msgId: String, from: String?, e: String) {
        val m = Repo.dao.msg(msgId) ?: return; val a = ua.dvoie.chat.ui.Ask.of(m) ?: return; val chatId = m.chatId
        if (!m.fromMe || e !in a.emoji || Repo.foreground && Repo.activeChat == chatId || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val chat = Repo.dao.chat(chatId) ?: return; val code = chatId.hashCode(); val level = ua.dvoie.chat.ui.Prefs.notifLevel(); val sos = e == ua.dvoie.chat.ui.Ask.SOS
        val people = ua.dvoie.chat.data.Groups.members(chat); val wait = if (chat.isGroup) ua.dvoie.chat.ui.Ask.silent(m, a, people).size else 0
        val who = if (from == null) "" else ua.dvoie.chat.ui.memberName(people.firstOrNull { it.uid == from }) + ": "
        val open = Intent(ctx, MainActivity::class.java).putExtra("chatId", chatId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP); val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val loud = sos && ua.dvoie.chat.ui.Quiet.urgentPass.value; val quiet = ua.dvoie.chat.ui.Quiet.active() && !loud
        if (ua.dvoie.chat.ui.Prefs.isOff(chatId) && !loud) return
        val n = NotificationCompat.Builder(ctx, if (loud) urgentChannel(ctx) else if (quiet) ua.dvoie.chat.ui.Quiet.channel(ctx) else ua.dvoie.chat.ui.Sounds.channel(ctx, ua.dvoie.chat.ui.Sounds.MSG, chatId))
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt()).setContentTitle(if (level < 2) chat.peerName else "Dvoie")   // guard:notif рівень 2 — без імені
            .setContentText(if (level > 0) L("Відповідь на ваше питання") else "$e $who${a.says(e)}" + if (wait > 0) " · " + L("ще не відповіли: {0}", wait) else "")
            .apply { if (level < 2) setLargeIcon(avatar(ctx, chat)) }
            .setContentIntent(PendingIntent.getActivity(ctx, code + 7, open, flags)).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(if (quiet) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(chat.isGroup && !sos).setSilent(!loud && ua.dvoie.chat.ui.Prefs.isMuted(chatId))
            .apply { if (a == ua.dvoie.chat.ui.Ask.TALK && e == "👍" && level == 0) addAction(0, L("Подзвонити"), PendingIntent.getActivity(ctx, code + 8, ua.dvoie.chat.ui.Wishes.own(ctx, Intent(open)).putExtra("call", false), flags)) }
            .build()
        if (Repo.dao.msg(msgId) == null) return   // тим часом ввели код під примусом
        try { NotificationManagerCompat.from(ctx).notify(if (sos) "sos:" + from.orEmpty() else "ask", code, n) } catch (_: SecurityException) {}
    }
}
