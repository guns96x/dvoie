package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.R
import ua.dvoie.chat.crypto.Crypto
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * Спільний простір чату: нотатки, списки покупок, нагадування, список бажань (бажання — лише в особистих чатах).
 * Особистий чат: кожен запис шифрується двічі — для автора й для партнера. Група: окремо для кожного учасника.
 * Сервер бачить лише шифротекст.
 */
object Shared {
    data class Item(val id: String, val author: String, val kind: String, val ts: Long, val data: JSONObject, val mine: Boolean,
                    /** Чат, з яким ділюся; null — лише моє, на цьому телефоні ([Notes]). */ val space: String? = null) {
        val at: Long get() = data.optLong("at")
        val repeat: Repeat get() = Repeat.of(data.optString("rep"))
        val done: Boolean get() = data.optBoolean("done")
        /** Найближчий раз; для разового — сам час. */
        fun nextAt(now: Long = System.currentTimeMillis()): Long = if (at > 0) PhraseTime.next(at, repeat, now) else 0L
    }
    data class Wish(val id: String, val owner: String, val ts: Long, val data: JSONObject, val mine: Boolean, val reservedByMe: Boolean)

    private val fs get() = Firebase.firestore

    private fun aad(chatId: String, coll: String, id: String) = "$chatId|$coll|$id".toByteArray()
    private fun env(s: Crypto.Sealed) = mapOf("eph" to s.eph, "iv" to s.iv, "ct" to s.ct)
    /** Особистий чат — `chats/…`, група — `groups/…`. */
    private fun col(chatId: String, coll: String) = Repo.chatRef(chatId).collection(coll)

    // Група: запис шифрується окремо для кожного учасника (поле k: uid → конверт). Ключі — з профілів, кешуємо.
    private val keys = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private suspend fun keyOf(uid: String, fresh: Boolean = false): ByteArray? {
        if (uid == Repo.uid) return Crypto.publicKey()
        if (!fresh) keys[uid]?.let { return it }
        val p = Repo.fetchProfile(uid) ?: return keys[uid]
        // відомий ключ — з особистого чату, якщо він є: підмінений у профілі не приймаємо
        val known = keys[uid]?.let { Crypto.b64e(it) } ?: Repo.dao.chat(Repo.chatIdWith(uid))?.peerKey
        val k = Trust.check(p, known).first?.takeIf { it.isNotEmpty() } ?: return null
        return Crypto.b64d(k).also { keys[uid] = it }
    }
    internal fun forgetKey(uid: String) { keys.remove(uid) }

    /** Ключі отримувачів: особистий чат — я й співрозмовник; група — я й чинні учасники (без вийшлих і заблокованих). */
    private suspend fun recipientKeys(chatId: String): Map<String, ByteArray> {
        val me = Repo.uid ?: error("not signed in")
        val chat = Repo.dao.chat(chatId) ?: error(L("Чат не знайдено"))
        if (!chat.isGroup && Trust.blocked(chat.peerUid)) error(L("Спершу підтвердьте новий ключ безпеки співрозмовника"))
        if (!chat.isGroup) return mapOf(me to Crypto.publicKey(), chat.peerUid to Crypto.b64d(chat.peerKey))
        if (!Groups.active(chat)) error(L("Ви не в цій групі"))
        val out = linkedMapOf(me to Crypto.publicKey())
        Groups.recipients(chat).filterNot { Trust.blocked(it) }.forEach { u -> keyOf(u)?.let { out[u] = it } }
        return out
    }

    /** Поля шифротексту: пара — `p` (співрозмовнику) і `m` (собі), група — `k` {uid: конверт}. */
    private fun sealFor(chatId: String, bytes: ByteArray, ad: ByteArray, to: Map<String, ByteArray>): Map<String, Any> {
        val me = Repo.uid ?: error("not signed in")
        if (!Groups.isGroupId(chatId)) {
            val peer = to.entries.first { it.key != me }.value
            return mapOf("p" to env(Crypto.seal(bytes, peer, ad)), "m" to env(Crypto.seal(bytes, Crypto.publicKey(), ad)))
        }
        return mapOf("k" to to.mapValues { (_, pub) -> env(Crypto.seal(bytes, pub, ad)) })
    }

    private suspend fun sealBoth(chatId: String, coll: String, id: String, json: JSONObject): Map<String, Any> =
        sealFor(chatId, json.toString().toByteArray(), aad(chatId, coll, id), recipientKeys(chatId))

    /** Мій конверт у документі: пара — `m`, якщо автор я, інакше `p`; група — `k[я]`. */
    private fun myPart(chatId: String, d: Map<String, Any?>, author: String, me: String): Map<*, *>? =
        if (Groups.isGroupId(chatId)) (d["k"] as? Map<*, *>)?.get(me) as? Map<*, *>
        else (if (author == me) d["m"] else d["p"]) as? Map<*, *>

    private fun openPart(part: Map<*, *>, senderPub: ByteArray, ad: ByteArray) =
        Crypto.open(part["eph"] as String, part["iv"] as String, part["ct"] as String, senderPub, ad)

    private suspend fun senderKey(chatId: String, author: String, fresh: Boolean = false): ByteArray? {
        if (author == Repo.uid) return Crypto.publicKey()
        if (Groups.isGroupId(chatId)) return keyOf(author, fresh)
        return Repo.dao.chat(chatId)?.peerKey?.let { Crypto.b64d(it) }
    }

    private suspend fun openDoc(chatId: String, coll: String, d: DocumentSnapshot, authorField: String = "author"): JSONObject? {
        val me = Repo.uid ?: return null
        val author = d.getString(authorField) ?: return null
        Repo.dao.chat(chatId) ?: return null
        val part = myPart(chatId, d.data ?: return null, author, me) ?: return null   // група: доданий пізніше запису — копії для нього немає
        val ad = aad(chatId, coll, d.id)
        val pub = senderKey(chatId, author) ?: return null
        return runCatching { JSONObject(String(openPart(part, pub, ad))) }.getOrNull()
            // автор у групі міг змінити ключ (новий телефон) — беремо свіжий із профілю
            ?: if (Groups.isGroupId(chatId) && author != me) senderKey(chatId, author, fresh = true)?.let { k ->
                runCatching { JSONObject(String(openPart(part, k, ad))) }.getOrNull() } else null
    }

    // ---------------- Нотатки, списки, нагадування ----------------

    fun listenNotes(chatId: String, onChange: (List<Item>) -> Unit): ListenerRegistration =
        col(chatId, "notes").orderBy("ts", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, err ->
                if (err != null) android.util.Log.w("Shared", "listen", err)
                snap ?: return@addSnapshotListener
                Repo.scope.launch {
                    val me = Repo.uid
                    val list = snap.documents.mapNotNull { d ->
                        val j = openDoc(chatId, "notes", d) ?: return@mapNotNull null
                        Item(d.id, d.getString("author") ?: "", d.getString("kind") ?: "note", d.getLong("ts") ?: 0, j, d.getString("author") == me, chatId)
                    }
                    list.forEach { Reminders.schedule(Repo.app, it) }
                    // повна відповідь сервера: видалене іншими більше не має дзвонити (повторюване дзвонило б вічно)
                    if (!snap.metadata.isFromCache && list.size == snap.size()) Reminders.prune(Repo.app, chatId, list.mapTo(HashSet()) { it.id })
                    withContext(Dispatchers.Main) { onChange(list) }
                }
            }

    suspend fun saveNote(chatId: String, kind: String, data: JSONObject, id: String? = null, ts: Long? = null) {
        val me = Repo.uid ?: return
        val ref = if (id != null) col(chatId, "notes").document(id)
        else col(chatId, "notes").document()
        val body = sealBoth(chatId, "notes", ref.id, data) + mapOf(
            "author" to me, "kind" to kind, "ts" to (ts ?: System.currentTimeMillis()), "upd" to System.currentTimeMillis(),
        )
        ref.set(body).await()
    }

    /**
     * Позначити пункт списку. Транзакція: читаємо найсвіжішу версію й міняємо лише один пункт,
     * щоб двоє одночасно в магазині не затирали галочки одне одного.
     */
    suspend fun toggleItem(chatId: String, noteId: String, index: Int, text: String, done: Boolean) {
        val me = Repo.uid ?: return
        val to = recipientKeys(chatId)
        val ad = aad(chatId, "notes", noteId)
        val ref = col(chatId, "notes").document(noteId)
        // Ключ автора — наперед (у транзакції не можна чекати мережу); автор, що вже вийшов із групи, — теж.
        val author0 = ref.get().await().getString("author") ?: return
        val authorPub = to[author0] ?: senderKey(chatId, author0) ?: return
        fs.runTransaction { tr ->
            val d = tr.get(ref)
            val author = d.getString("author") ?: return@runTransaction false
            val pub = to[author] ?: authorPub.takeIf { author == author0 } ?: throw IllegalStateException("author changed")
            val part = myPart(chatId, d.data ?: return@runTransaction false, author, me) ?: return@runTransaction false
            val j = JSONObject(String(openPart(part, pub, ad)))
            val arr = j.optJSONArray("items") ?: return@runTransaction false
            val i = if (arr.optJSONObject(index)?.optString("t") == text) index
                else (0 until arr.length()).firstOrNull { arr.optJSONObject(it)?.optString("t") == text } ?: return@runTransaction false
            arr.getJSONObject(i).put("d", done)
            val upd = sealFor(chatId, j.toString().toByteArray(), ad, to) + mapOf("author" to me, "upd" to System.currentTimeMillis())
            tr.update(ref, upd)
            true
        }.await()
    }

    /** «Готово» зі сповіщення: запис читаємо й пишемо цілим. */
    suspend fun done(chatId: String, id: String) {
        val d = col(chatId, "notes").document(id).get().await()
        val j = openDoc(chatId, "notes", d) ?: return
        saveNote(chatId, d.getString("kind") ?: "reminder", j.put("done", true), id, d.getLong("ts"))
    }

    suspend fun deleteNote(chatId: String, id: String) {
        Reminders.cancel(Repo.app, id)
        col(chatId, "notes").document(id).delete().await()
    }

    private fun listText(j: JSONObject) = j.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("t") } }.orEmpty().joinToString(", ").take(80)

    /**
     * Зміна в спільному з пуша: нове, змінене чи видалене.
     * Будильник нагадування перепланується/скасовується на цьому телефоні; сповіщення — лише про нове.
     */
    suspend fun onPushNote(ctx: Context, chatId: String, noteId: String, action: String = "create") {
        val d = col(chatId, "notes").document(noteId).get().await()
        if (!d.exists()) { Reminders.cancel(ctx, noteId); return }
        val j = openDoc(chatId, "notes", d) ?: return
        val kind = d.getString("kind") ?: "note"
        val item = Item(d.id, d.getString("author") ?: "", kind, d.getLong("ts") ?: 0, j, false, chatId)
        Reminders.schedule(ctx, item)
        if (action != "create") return
        val name = Repo.dao.chat(chatId)?.peerName ?: "Dvoie"
        val text = when (kind) {
            "reminder" -> "⏰ " + ua.dvoie.chat.ui.whenLabel(item.nextAt(), item.repeat) + ": " + j.optString("text")
            "list" -> L("🛒 Список: ") + j.optString("title").ifBlank { listText(j) }
            else -> "📝 " + j.optString("title").ifBlank { j.optString("text").take(60) }
        }
        Reminders.notify(ctx, noteId.hashCode(), L("{0} · спільне", name), text, notesChat = chatId)
    }

    // ---------------- Список бажань ----------------

    fun listenWishes(chatId: String, onChange: (List<Wish>) -> Unit): ListenerRegistration =
        col(chatId, "wishes").orderBy("ts", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, err ->
                if (err != null) android.util.Log.w("Shared", "listen", err)
                snap ?: return@addSnapshotListener
                Repo.scope.launch {
                    val me = Repo.uid ?: return@launch
                    val list = snap.documents.mapNotNull { d ->
                        val owner = d.getString("owner") ?: return@mapNotNull null
                        val j = openDoc(chatId, "wishes", d, "owner") ?: return@mapNotNull null
                        // Бронь бачить лише той, хто бронював (зашифровано його ж ключем).
                        val rsv = (d.get("rsv") as? Map<*, *>)?.let { r ->
                            runCatching {
                                String(Crypto.open(r["eph"] as String, r["iv"] as String, r["ct"] as String, Crypto.publicKey(), "$chatId|rsv|${d.id}".toByteArray())) == me
                            }.getOrDefault(false)
                        } ?: false
                        Wish(d.id, owner, d.getLong("ts") ?: 0, j, owner == me, rsv)
                    }
                    withContext(Dispatchers.Main) { onChange(list) }
                }
            }

    suspend fun saveWish(chatId: String, data: JSONObject, id: String? = null) {
        val me = Repo.uid ?: return
        val col = col(chatId, "wishes")
        val ref = if (id != null) col.document(id) else col.document()
        val body = sealBoth(chatId, "wishes", ref.id, data) + mapOf("owner" to me, "ts" to System.currentTimeMillis())
        if (id != null) ref.update(body).await() else ref.set(body).await()
    }

    suspend fun deleteWish(chatId: String, id: String) {
        col(chatId, "wishes").document(id).delete().await()
    }

    /** Таємно забронювати бажання партнера (він цього не побачить). */
    suspend fun reserve(chatId: String, id: String, on: Boolean) {
        val me = Repo.uid ?: return
        val ref = col(chatId, "wishes").document(id)
        if (!on) { ref.update("rsv", FieldValue.delete()).await(); return }
        val s = Crypto.seal(me.toByteArray(), Crypto.publicKey(), "$chatId|rsv|$id".toByteArray())
        ref.update("rsv", mapOf("eph" to s.eph, "iv" to s.iv, "ct" to s.ct)).await()
    }
}

/** Нагадування: локальний будильник на обох телефонах. */
object Reminders {
    const val CH = "reminders"

    fun channel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, L("Нагадування й нотатки"), NotificationManager.IMPORTANCE_HIGH)
        )
    }

    // Заплановані нагадування пам'ятаємо локально — Android стирає будильники після перезавантаження.
    private fun store(ctx: Context) = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun schedule(ctx: Context, item: Shared.Item) {
        val at = item.nextAt()
        if (item.done) { cancel(ctx, item.id); return }
        // час минув: сам будильник прибираємо, а відкладене («+10 хв») лишається
        if (at <= System.currentTimeMillis()) { drop(ctx, item.id); return }
        val text = if (item.kind == "list") {
            val left = item.data.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("d") }.map { it.optString("t") } }.orEmpty()
            "🛒 " + item.data.optString("title").ifBlank { L("Час у магазин") } + (if (left.isNotEmpty()) ": " + left.joinToString(", ") else "")
        } else item.data.optString("text")
        store(ctx).edit().putString(item.id, JSONObject().put("at", at).put("text", text).put("rep", item.repeat.code).put("from", item.data.optLong("at", at)).put("space", item.space ?: "").toString()).apply()
        arm(ctx, item.id, at, text)
    }

    /** Збережене про нагадування (час, повтор, чий простір) — потрібне, коли воно спрацює. */
    fun saved(ctx: Context, id: String): JSONObject? = store(ctx).getString(id, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** Спрацювало: повторюване — одразу на наступний раз. */
    fun advance(ctx: Context, id: String) {
        val j = saved(ctx, id) ?: return
        val rep = Repeat.of(j.optString("rep"))
        if (rep == Repeat.NONE) { fired(ctx, id); return }
        // рахуємо від початкової дати: від попереднього разу «31-ше щомісяця» після лютого назавжди ставало б 28-м
        val at = PhraseTime.next(j.optLong("from", 0L).takeIf { it > 0 } ?: j.optLong("at"), rep)
        store(ctx).edit().putString(id, j.put("at", at).toString()).apply()
        arm(ctx, id, at, j.optString("text"))
    }

    /** «Нагадати про повідомлення»: лише на моєму телефоні; тап по сповіщенню відкриває чат на цьому повідомленні. */
    fun remindMsg(ctx: Context, chatId: String, msgId: String, at: Long, text: String) {
        val id = "m_$msgId"
        store(ctx).edit().putString(id, JSONObject().put("at", at).put("text", text).put("chat", chatId).put("msg", msgId).toString()).apply()
        arm(ctx, id, at, text, chatId, msgId)
    }

    /** Коли нагадає про це повідомлення (0 — не ставили). */
    fun msgAt(ctx: Context, msgId: String): Long =
        store(ctx).getString("m_$msgId", null)?.let { runCatching { JSONObject(it).optLong("at") }.getOrNull() }?.takeIf { it > System.currentTimeMillis() } ?: 0L

    /** Чи може нагадування прийти хвилина в хвилину; ні — Android запізнює його аж до години. */
    fun exact(ctx: Context) = android.os.Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun arm(ctx: Context, id: String, at: Long, text: String, chat: String? = null, msg: String? = null) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, id, text, chat, msg)
        if (exact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private const val LATER = "~s"   // відкладене зі сповіщення — окремий будильник, щоб не збити повтор
    fun base(id: String) = id.removeSuffix(LATER)

    fun cancel(ctx: Context, id: String) { drop(ctx, id); drop(ctx, id + LATER) }

    private fun drop(ctx: Context, id: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, id, ""))
        store(ctx).edit().remove(id).apply()
    }

    fun fired(ctx: Context, id: String) = store(ctx).edit().remove(id).apply()

    /** Відкласти на [ms]: під час «коду під примусом» нагадування зі справжньої переписки не показуємо. */
    fun snooze(ctx: Context, id: String, text: String, chat: String?, msg: String?, ms: Long = 15 * 60_000L) {
        val at = System.currentTimeMillis() + ms
        store(ctx).edit().putString(id, JSONObject().put("at", at).put("text", text).apply { if (chat != null) put("chat", chat).put("msg", msg) }.toString()).apply()
        arm(ctx, id, at, text, chat, msg)
    }

    /** Прибрати будильники простору [space], яких немає серед [keep] (видалені записи, залишена група). */
    fun prune(ctx: Context, space: String, keep: Set<String> = emptySet()) =
        store(ctx).all.keys.filter { base(it) !in keep && saved(ctx, it)?.optString("space") == space }.forEach { drop(ctx, it) }

    /** Вихід з акаунта: жодне нагадування цієї людини більше не дзвонить (нотатки лишаються, [Notes.rearm] поверне). */
    fun clear(ctx: Context) = store(ctx).all.keys.toList().forEach { drop(ctx, it) }

    /** «+10 хв» / «+1 год» у сповіщенні. */
    fun later(ctx: Context, id: String, text: String, chat: String?, msg: String?, space: String?, ms: Long) {
        val at = System.currentTimeMillis() + ms; val lid = base(id) + LATER
        store(ctx).edit().putString(lid, JSONObject().put("at", at).put("text", text).put("space", space ?: "").apply { if (chat != null) put("chat", chat).put("msg", msg) }.toString()).apply()
        arm(ctx, lid, at, text, chat, msg)
    }

    /** Після перезавантаження чи оновлення застосунку — заново ставимо всі майбутні будильники. */
    fun restore(ctx: Context) {
        val now = System.currentTimeMillis()
        val ed = store(ctx).edit()
        store(ctx).all.forEach { (id, v) ->
            val j = runCatching { JSONObject(v as String) }.getOrNull()
            val was = j?.optLong("at") ?: 0L
            val chat = j?.optString("chat")?.ifEmpty { null }; val msg = j?.optString("msg")?.ifEmpty { null }
            // мало спрацювати, поки телефон був вимкнений чи Android зволікав, — нагадуємо зараз, а не губимо
            if (was in (now - 86_400_000L)..now) {
                val p = pending(ctx, id, j!!.optString("text"), chat, msg)
                ctx.getSystemService(AlarmManager::class.java).cancel(p); runCatching { p.send() }
                return@forEach
            }
            val at = j?.let { PhraseTime.next(it.optLong("from", 0L).takeIf { f -> f > 0 && Repeat.of(j.optString("rep")) != Repeat.NONE } ?: was, Repeat.of(it.optString("rep")), now) } ?: 0L
            if (at > now) arm(ctx, id, at, j!!.optString("text"), chat, msg) else ed.remove(id)
        }
        ed.apply()
    }

    private fun pending(ctx: Context, id: String, text: String, chat: String? = null, msg: String? = null) = PendingIntent.getBroadcast(
        ctx, id.hashCode(), Intent(ctx, ReminderReceiver::class.java).putExtra("id", id).putExtra("text", text)
            .putExtra("chat", chat).putExtra("msg", msg),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** [notesChat] — тап відкриває «Спільне» саме з цим чатом (без нього — огляд). */
    fun notify(ctx: Context, nid: Int, title: String, text: String, chat: String? = null, msg: String? = null, notesChat: String? = null,
               /** id нагадування — додає «Готово», «+10 хв», «+1 год». */ actions: String? = null, body: String = text) {
        val target = Intent(ctx, ua.dvoie.chat.MainActivity::class.java)
            .apply { if (chat != null) putExtra("chatId", chat).putExtra("jump", msg) else putExtra("notes", true).putExtra("notesChat", notesChat) }
        val open = PendingIntent.getActivity(ctx, if (chat != null || notesChat != null) nid else 77, target
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).apply {
                if (actions != null) listOf("done" to L("Готово"), "10" to L("+10 хв"), "60" to L("+1 год")).forEach { (act, label) ->
                    addAction(0, label, PendingIntent.getBroadcast(ctx, "$act|$actions".hashCode(), Intent(ctx, ReminderReceiver::class.java)
                        .setAction("ua.dvoie.chat.REMINDER_$act").putExtra("act", act).putExtra("id", actions).putExtra("text", body)
                        .putExtra("chat", chat).putExtra("msg", msg).putExtra("space", notesChat), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
            }.build()
        try { NotificationManagerCompat.from(ctx).notify(nid, n) } catch (_: SecurityException) {}
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: "r"
        if (ua.dvoie.chat.data.Repo.inDecoy) {
            Reminders.snooze(ctx, id, intent.getStringExtra("text") ?: "", intent.getStringExtra("chat"), intent.getStringExtra("msg")); return
        }
        val body = intent.getStringExtra("text") ?: ""
        intent.getStringExtra("act")?.let { act -> onAction(ctx, act, id, body, intent); return }
        val space = Reminders.saved(ctx, id)?.optString("space")?.ifEmpty { null }
        Reminders.advance(ctx, id)
        // «Вміст сповіщень» — «лише ім'я» чи «нічого»: текст нагадування теж не світимо на заблокованому екрані
        val text = if (ua.dvoie.chat.ui.Prefs.notifLevel() == 0) intent.getStringExtra("text") ?: "" else L("Відкрийте Dvoie, щоб побачити")
        Reminders.notify(ctx, Reminders.base(id).hashCode(), L("⏰ Нагадування"), text,
            intent.getStringExtra("chat"), intent.getStringExtra("msg"), notesChat = space, actions = Reminders.base(id), body = body)
    }

    private fun onAction(ctx: Context, act: String, id: String, text: String, i: Intent) {
        NotificationManagerCompat.from(ctx).cancel(id.hashCode())
        val space = i.getStringExtra("space")
        if (act != "done") { Reminders.later(ctx, id, text, i.getStringExtra("chat"), i.getStringExtra("msg"), space, (act.toIntOrNull() ?: 10) * 60_000L); return }
        if (i.getStringExtra("chat") != null) return   // нагадування про повідомлення: досить закрити
        val wait = goAsync()
        Repo.scope.launch {
            // без мережі Firestore надішле «готово» згодом; приймач стільки не чекає
            kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { Notes.done(ctx, space, id) }.onFailure { android.util.Log.w("Reminders", "done", it) } }
            wait.finish()
        }
    }
}

/** Перезавантаження телефона / оновлення застосунку → відновити будильники нагадувань. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON", AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> runCatching { Reminders.restore(ctx) }
        }
    }
}
