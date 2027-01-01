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
import kotlinx.coroutines.sync.withLock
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
        fun nextAt(now: Long = System.currentTimeMillis()): Long = if (at > 0) PhraseTime.next(at, repeat, now, zoneOf(data.optString("tz"))) else 0L
    }
    /** Пояс запису: «щодня о 9:00» має дзвонити в обох тієї самої миті, хоч би де вони жили ([Care]); немає — пояс телефона. */
    fun zoneOf(tz: String?): java.time.ZoneId = tz?.takeIf { it.isNotEmpty() }?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneId.systemDefault()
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
        val chat = Repo.dao.chat(chatId) ?: say(L("Чат не знайдено"))
        if (!chat.isGroup && Trust.blocked(chat.peerUid)) say(L("Спершу підтвердьте новий ключ безпеки співрозмовника"))
        if (!chat.isGroup) return mapOf(me to Crypto.publicKey(), chat.peerUid to Crypto.b64d(chat.peerKey))
        if (!Groups.active(chat)) say(L("Ви не в цій групі"))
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

    /** Знімки — по черзі й лише останній: інакше старіший міг лягти поверх новішого, і щойно поставлена галочка «відскакувала». */
    private val latest by lazy { Latest(Repo.scope) }

    // ---- Галочки без мережі ----
    // Списком користуються в магазині, часто в підвалі без зв'язку, а транзакція там не проходить: галочка не ставилась зовсім. Тепер вона стає одразу,
    // а намір лежить у базі ([Held.TICK]) і йде, щойно з'явиться мережа: міняємо один пункт свіжої версії, тож чужих позначок не затираємо.
    private class Tick(val chat: String, val note: String, val index: Int, val text: String, val done: Boolean, val ts: Long) { @Volatile var sentAt = 0L }
    private val ticks = java.util.concurrent.ConcurrentHashMap<String, Tick>()
    private suspend fun loadTicks() { for (h in Repo.dao.held(Held.TICK)) if (!ticks.containsKey(h.id)) runCatching { JSONObject(h.data) }.getOrNull()?.let { ticks[h.id] = Tick(h.sender, it.optString("n"), it.optInt("i"), it.optString("t"), it.optBoolean("d"), h.ts) } }

    /** Те, що показуємо: записи сервера з моїми позначками, які ще в дорозі. */
    private fun overlay(chat: String, list: List<Item>): List<Item> {
        val mine = ticks.entries.filter { it.value.chat == chat }; if (mine.isEmpty()) return list
        val now = System.currentTimeMillis()
        return list.map { i ->
            val own = mine.filter { it.value.note == i.id }; if (own.isEmpty()) return@map i
            val j = JSONObject(i.data.toString()); val a = j.optJSONArray("items") ?: return@map i
            for ((k, x) in own) {
                val o = a.optJSONObject(x.index)?.takeIf { it.optString("t") == x.text } ?: continue
                // сервер прийняв і вже показує те саме — далі віримо йому
                if (x.sentAt > 0 && (o.optBoolean("d") == x.done || now - x.sentAt > 15_000)) ticks.remove(k, x) else o.put("d", x.done)
            }
            i.copy(data = j)
        }
    }
    private class Live(val chat: String, val tell: (List<Item>) -> Unit) { @Volatile var last: List<Item>? = null }
    private val lives = java.util.concurrent.CopyOnWriteArrayList<Live>()
    private suspend fun show(chat: String) { for (l in lives) if (l.chat == chat) l.last?.let { r -> val v = overlay(chat, r); withContext(Dispatchers.Main) { l.tell(v) } } }

    fun listenNotes(chatId: String, onChange: (List<Item>) -> Unit): ListenerRegistration {
        val live = Live(chatId, onChange); lives += live
        val reg = col(chatId, "notes").orderBy("ts", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, err ->
                if (err != null) ua.dvoie.chat.data.Log.w("Shared", "listen", err)
                snap ?: return@addSnapshotListener
                latest.post("n$chatId${System.identityHashCode(live)}") {
                    val me = Repo.uid
                    loadTicks()
                    val list = snap.documents.mapNotNull { d ->
                        val j = openDoc(chatId, "notes", d) ?: return@mapNotNull null
                        Item(d.id, d.getString("author") ?: "", d.getString("kind") ?: "note", d.getLong("ts") ?: 0, j, d.getString("author") == me, chatId)
                    }
                    list.forEach { Reminders.schedule(Repo.app, it) }
                    // повна відповідь сервера: видалене іншими більше не має дзвонити (повторюване дзвонило б вічно)
                    if (!snap.metadata.isFromCache && list.size == snap.size()) Reminders.prune(Repo.app, chatId, list.mapTo(HashSet()) { it.id })
                    live.last = list
                    val shown = overlay(chatId, list)
                    withContext(Dispatchers.Main) { onChange(shown) }
                }
            }
        return ListenerRegistration { lives -= live; reg.remove() }
    }

    suspend fun saveNote(chatId: String, kind: String, data: JSONObject, id: String? = null, ts: Long? = null) {
        val me = Repo.uid ?: return
        val ref = if (id != null) col(chatId, "notes").document(id)
        else col(chatId, "notes").document()
        val body = sealBoth(chatId, "notes", ref.id, data) + mapOf(
            "author" to me, "kind" to kind, "ts" to (ts ?: System.currentTimeMillis()), "upd" to System.currentTimeMillis(),
            "al" to (data.optLong("at") > 0),   // є час, але не який: зміну такого запису сервер штовхає терміново, щоб будильник у другого телефона переставився
        )
        // без мережі — у черзі Firestore, на екрані запис уже є
        try { ref.set(body).orLater() } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            // правила сервера ще старі й поля «al» не знають — запис важливіший за терміновість пушу
            if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            ref.set(body - "al").orLater()
        }
    }

    /** Позначити пункт списку: на екрані — одразу, на сервер — зараз або коли з'явиться мережа. */
    suspend fun toggleItem(chatId: String, noteId: String, index: Int, text: String, done: Boolean) {
        val id = "tick:$noteId:$index"; val ts = System.currentTimeMillis()
        withContext(Dispatchers.IO) { Repo.dao.journal(Held(id, Held.TICK, chatId, ts, JSONObject().put("n", noteId).put("i", index).put("t", text).put("d", done).toString())) }
        ticks[id] = Tick(chatId, noteId, index, text, done, ts)
        show(chatId)
        Repo.scope.launch { sendTicks() }
    }

    private val tickGate = kotlinx.coroutines.sync.Mutex()
    /** Донести позначки, що чекають ([Repo.sendDue], поява мережі). */
    internal suspend fun sendTicks() = tickGate.withLock {
        if (Repo.uid == null) return@withLock
        for (h in Repo.dao.held(Held.TICK)) {
            val j = runCatching { JSONObject(h.data) }.getOrNull()
            val r = if (j == null) Result.success(true) else runCatching { kotlinx.coroutines.withTimeoutOrNull(15_000) { putTick(h.sender, j.optString("n"), j.optInt("i"), j.optString("t"), j.optBoolean("d")); true } }
            val e = r.exceptionOrNull()
            if (e is kotlinx.coroutines.CancellationException) throw e
            val away = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code in setOf(com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE, com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED, com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED) || e is java.io.IOException
            if (r.isSuccess && r.getOrNull() == null || away) return@withLock   // зв'язку немає — лишається в черзі
            Repo.dao.dropHeldAt(h.id, h.ts)   // за цей час могли натиснути ще раз — тоді там уже новіше
            if (e != null) { Repo.logError("tick", e); ticks.remove(h.id); show(h.sender) } else ticks[h.id]?.takeIf { it.ts == h.ts }?.sentAt = System.currentTimeMillis()
        }
    }

    /**
     * Транзакція: читаємо найсвіжішу версію й міняємо лише один пункт,
     * щоб двоє одночасно в магазині не затирали галочки одне одного.
     */
    private suspend fun putTick(chatId: String, noteId: String, index: Int, text: String, done: Boolean) {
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
        col(chatId, "notes").document(id).delete().orLater()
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
        showNew(ctx, chatId, noteId, kind, j, Repo.dao.chat(chatId)?.peerName ?: "Dvoie", item.nextAt(), item.repeat)
    }

    /** Сповіщення про новий спільний запис. */
    internal fun showNew(ctx: Context, chatId: String, noteId: String, kind: String, j: JSONObject, name: String, at: Long, repeat: Repeat = Repeat.NONE) {
        if (ua.dvoie.chat.ui.Prefs.isOff(chatId)) return
        val text = when (kind) {
            "reminder" -> "⏰ " + ua.dvoie.chat.ui.whenLabel(at, repeat) + ": " + j.optString("text")
            "list" -> L("🛒 Список: ") + j.optString("title").ifBlank { listText(j) }
            else -> "📝 " + j.optString("title").ifBlank { j.optString("text").take(60) }
        }
        val level = ua.dvoie.chat.ui.Prefs.notifLevel()
        Reminders.notify(ctx, noteId.hashCode(), L("{0} · спільне", ua.dvoie.chat.ui.Prefs.shown(name)), if (level > 0) L("Відкрийте Dvoie, щоб побачити") else text, notesChat = chatId)
    }

    // ---------------- Список бажань ----------------

    fun listenWishes(chatId: String, onChange: (List<Wish>) -> Unit): ListenerRegistration =
        col(chatId, "wishes").orderBy("ts", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, err ->
                if (err != null) ua.dvoie.chat.data.Log.w("Shared", "listen", err)
                snap ?: return@addSnapshotListener
                latest.post("w$chatId") {
                    val me = Repo.uid ?: return@post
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
        if (id != null) ref.update(body).orLater() else ref.set(body).orLater()
    }

    suspend fun deleteWish(chatId: String, id: String) {
        val ref = col(chatId, "wishes").document(id)
        val gone = suspend { !ref.get(com.google.firebase.firestore.Source.SERVER).await().exists() }
        try { ref.delete().orLater() } catch (e: Exception) { if (!e.butDone(gone)) throw e }
    }

    /** Таємно забронювати бажання партнера (він цього не побачить). */
    suspend fun reserve(chatId: String, id: String, on: Boolean) {
        val me = Repo.uid ?: return
        val ref = col(chatId, "wishes").document(id)
        if (!on) { ref.update("rsv", FieldValue.delete()).orLater(); return }
        val s = Crypto.seal(me.toByteArray(), Crypto.publicKey(), "$chatId|rsv|$id".toByteArray())
        ref.update("rsv", mapOf("eph" to s.eph, "iv" to s.iv, "ct" to s.ct)).orLater()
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
    /** Текст нагадування — це текст нотатки чи повідомлення: на диску лише зашифровано (до 24.12.2026 лежав відкрито, повз зашифровану базу). */
    private fun shut(j: JSONObject): String = runCatching { ua.dvoie.chat.crypto.Crypto.ksSeal(j.toString().toByteArray()) }
        .getOrElse { Repo.logError("reminder-seal", it); JSONObject(j.toString()).put("text", "").toString() }   // Keystore не відповів: нагадає без тексту, але не відкрито
    /** null — не прочитати зараз (Keystore на мить не відповів): це не «нагадування немає». */
    private fun open(v: Any?): JSONObject? = (v as? String)?.let { s -> runCatching { JSONObject(if (s.startsWith("{")) s else String(ua.dvoie.chat.crypto.Crypto.ksOpen(s))) }.getOrNull() }
    private fun put(ctx: Context, id: String, j: JSONObject) = store(ctx).edit().putString(id, shut(j)).apply()
    /** Екстрене стирання: нагадування про повідомлення й зі спільного з кимось. Свої нотатки лишаються — і нагадування про них теж. */
    fun wipeChats(ctx: Context) = store(ctx).all.keys.toList().forEach { id -> val j = saved(ctx, id); if (j == null || j.optString("chat").isNotEmpty() || j.optString("space").isNotEmpty()) drop(ctx, id) }

    fun schedule(ctx: Context, item: Shared.Item) {
        val role = Care.role(item); val wait = Care.delay(role)
        val at = item.nextAt(System.currentTimeMillis() - wait)   // хто наглядає, чекає ще пів години після самої години
        if (item.done || role == Care.OFF) { cancel(ctx, item.id); return }
        // час минув: сам будильник прибираємо, а відкладене («+10 хв») лишається
        if (at + wait <= System.currentTimeMillis()) { drop(ctx, item.id); return }
        val text = if (item.kind == "list") {
            val left = item.data.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("d") }.map { it.optString("t") } }.orEmpty()
            "🛒 " + item.data.optString("title").ifBlank { L("Час у магазин") } + (if (left.isNotEmpty()) ": " + left.joinToString(", ") else "")
        } else item.data.optString("text")
        // Записи перечитуються на кожну зміну списку, а кожне нагадування — це шифрування ключем телефона й системний будильник: те саме вдруге не ставимо
        val sig = listOf(at, text, item.repeat.code, item.space, role, Care.who(item.data)).toString()
        if (armed[item.id] == sig) return
        put(ctx, item.id, JSONObject().put("at", at).put("text", text).put("rep", item.repeat.code).put("from", item.data.optLong("at", at)).put("space", item.space ?: "").apply { if (role.isNotEmpty()) put("role", role).put("who", Care.who(item.data)).put("tz", item.data.optString("tz")).put("did", saved(ctx, item.id)?.optLong("did") ?: 0L) })
        arm(ctx, item.id, at + wait, text)
        armed[item.id] = sig
    }
    /** Що вже поставлено в цьому процесі: id → вигляд. */
    private val armed = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Збережене про нагадування (час, повтор, чий простір) — потрібне, коли воно спрацює. */
    fun saved(ctx: Context, id: String): JSONObject? = open(store(ctx).getString(id, null))

    /** Спрацювало: повторюване — одразу на наступний раз. */
    fun advance(ctx: Context, id: String) {
        val j = saved(ctx, id) ?: return
        val rep = Repeat.of(j.optString("rep"))
        if (rep == Repeat.NONE) { fired(ctx, id); return }
        // рахуємо від початкової дати: від попереднього разу «31-ше щомісяця» після лютого назавжди ставало б 28-м
        val at = PhraseTime.next(j.optLong("from", 0L).takeIf { it > 0 } ?: j.optLong("at"), rep, zone = Shared.zoneOf(j.optString("tz")))
        put(ctx, id, j.put("at", at)); armed.remove(id)
        arm(ctx, id, at + Care.delay(j.optString("role")), j.optString("text"))
    }

    /** «Нагадати про повідомлення»: лише на моєму телефоні; тап по сповіщенню відкриває чат на цьому повідомленні. */
    fun remindMsg(ctx: Context, chatId: String, msgId: String, at: Long, text: String) {
        val id = "m_$msgId"
        put(ctx, id, JSONObject().put("at", at).put("text", text).put("chat", chatId).put("msg", msgId))
        arm(ctx, id, at, text, chatId, msgId)
    }

    /** Коли нагадає про це повідомлення (0 — не ставили). */
    fun msgAt(ctx: Context, msgId: String): Long =
        open(store(ctx).getString("m_$msgId", null))?.optLong("at")?.takeIf { it > System.currentTimeMillis() } ?: 0L

    /** Чи може нагадування прийти хвилина в хвилину; ні — Android запізнює його аж до години. */
    fun exact(ctx: Context) = android.os.Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun arm(ctx: Context, id: String, at: Long, text: String, chat: String? = null, msg: String? = null) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, id, text, chat, msg)
        // дозвіл на точний час могли забрати якраз зараз, а будильників у телефона буває й забагато: краще неточний, ніж жодного чи падіння
        if (exact(ctx) && runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }.isSuccess) return
        runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }.onFailure { Repo.logError("alarm", it) }
    }

    private const val LATER = "~s"   // відкладене зі сповіщення — окремий будильник, щоб не збити повтор
    fun base(id: String) = id.removeSuffix(LATER)

    fun cancel(ctx: Context, id: String) { drop(ctx, id); drop(ctx, id + LATER) }

    private fun drop(ctx: Context, id: String) {
        armed.remove(id)
        if (!store(ctx).contains(id)) return   // нотатки без нагадування — їх більшість
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, id, ""))
        store(ctx).edit().remove(id).apply()
    }

    fun fired(ctx: Context, id: String) { armed.remove(id); store(ctx).edit().remove(id).apply() }

    /** Відкласти на [ms]: під час «коду під примусом» нагадування зі справжньої переписки не показуємо. */
    fun snooze(ctx: Context, id: String, text: String, chat: String?, msg: String?, ms: Long = 15 * 60_000L) {
        val at = System.currentTimeMillis() + ms; armed.remove(id)
        if (saved(ctx, id)?.optString("role") == Care.WATCH) { arm(ctx, id, at, text, chat, msg); return }   // година, за якою звіряємо, — та сама
        // повтор, початкова дата й простір — ті самі: інакше щоденне нагадування після коду під примусом ставало разовим
        put(ctx, id, (saved(ctx, id) ?: JSONObject()).put("at", at).put("text", text).apply { if (chat != null) put("chat", chat).put("msg", msg) })
        arm(ctx, id, at, text, chat, msg)
    }

    /** Прибрати будильники простору [space], яких немає серед [keep] (видалені записи, залишена група). */
    fun prune(ctx: Context, space: String, keep: Set<String> = emptySet()) =
        store(ctx).all.keys.filter { base(it) !in keep && saved(ctx, it)?.optString("space") == space }.forEach { drop(ctx, it) }

    /** Вихід з акаунта: жодне нагадування цієї людини більше не дзвонить (нотатки лишаються, [Notes.rearm] поверне). */
    fun clear(ctx: Context) = store(ctx).all.keys.toList().forEach { drop(ctx, it) }

    /** «+10 хв» / «+1 год» у сповіщенні. [again] — скільки разів уже нагадали про те, що треба підтвердити ([Care]); -1 — звичайне. */
    fun later(ctx: Context, id: String, text: String, chat: String?, msg: String?, space: String?, ms: Long, again: Int = -1) {
        val at = System.currentTimeMillis() + ms; val lid = base(id) + LATER
        put(ctx, lid, JSONObject().put("at", at).put("text", text).put("space", space ?: "").apply { if (chat != null) put("chat", chat).put("msg", msg); if (again >= 0) put("role", Care.DO).put("n", again) })
        arm(ctx, lid, at, text, chat, msg)
    }
    /** Немає зв'язку, і підтвердження могло просто не дійти: звіримось ще раз згодом ([Care.check]). */
    fun recheck(ctx: Context, id: String, j: JSONObject, due: Long, times: Int, ms: Long) { val at = System.currentTimeMillis() + ms; val lid = base(id) + LATER
        put(ctx, lid, JSONObject().put("at", at).put("text", j.optString("text")).put("space", j.optString("space")).put("role", Care.WATCH).put("who", j.optString("who")).put("due", due).put("n", times)); arm(ctx, lid, at, j.optString("text")) }
    fun dropLater(ctx: Context, id: String) = drop(ctx, base(id) + LATER)
    /** Коли підтвердили ([Care]). */
    fun did(ctx: Context, id: String, ts: Long) { val j = saved(ctx, id) ?: return; if (j.optString("role").isNotEmpty() && j.optLong("did") < ts) put(ctx, id, j.put("did", ts)) }

    /** Після перезавантаження чи оновлення застосунку — заново ставимо всі майбутні будильники. */
    fun restore(ctx: Context) {
        val now = System.currentTimeMillis()
        val ed = store(ctx).edit(); val missed = ArrayList<PendingIntent>()
        store(ctx).all.forEach { (id, v) ->
            val j = open(v)
            if (j == null) { if ((v as? String)?.startsWith("{") != false) ed.remove(id); return@forEach }   // не прочиталось зараз — не стираємо
            if ((v as String).startsWith("{")) ed.putString(id, shut(j))   // відкрите від старої версії — зашифрувати
            val was = j.optLong("at"); val wait = Care.delay(j.optString("role"))
            val chat = j.optString("chat").ifEmpty { null }; val msg = j.optString("msg").ifEmpty { null }
            // мало спрацювати, поки телефон був вимкнений чи Android зволікав, — нагадуємо зараз, а не губимо
            if (was + wait in (now - 86_400_000L)..now) {
                val p = pending(ctx, id, j.optString("text"), chat, msg)
                ctx.getSystemService(AlarmManager::class.java).cancel(p); missed += p
                return@forEach
            }
            val rep = Repeat.of(j.optString("rep"))
            val at = PhraseTime.next(j.optLong("from", 0L).takeIf { f -> f > 0 && rep != Repeat.NONE } ?: was, rep, now - wait, Shared.zoneOf(j.optString("tz")))
            // нова година — і в запис: за нею потім звіряємо, чи підтверджено саме цей раз
            if (at + wait > now) { arm(ctx, id, at + wait, j.optString("text"), chat, msg); if (at != was) ed.putString(id, shut(j.put("at", at))) } else ed.remove(id)
        }
        ed.apply()
        // лише після запису: приймач прибирає спрацьоване, і пізніший запис повернув би його — воно дзвонило б удруге
        missed.forEach { runCatching { it.send() } }
    }

    private fun pending(ctx: Context, id: String, text: String, chat: String? = null, msg: String? = null) = PendingIntent.getBroadcast(
        ctx, id.hashCode(), Intent(ctx, ReminderReceiver::class.java).putExtra("id", id).putExtra("text", text)
            .putExtra("chat", chat).putExtra("msg", msg),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** [notesChat] — тап відкриває «Спільне» саме з цим чатом (без нього — огляд). */
    fun notify(ctx: Context, nid: Int, title: String, text: String, chat: String? = null, msg: String? = null, notesChat: String? = null,
               /** id нагадування — додає «Готово», «+10 хв», «+1 год». */ actions: String? = null, body: String = text, /** Чекають підтвердження ([Care]). */ care: Boolean = false) {
        val target = Intent(ctx, ua.dvoie.chat.MainActivity::class.java)
            .apply { if (chat != null) putExtra("chatId", chat).putExtra("jump", msg) else putExtra("notes", true).putExtra("notesChat", notesChat) }
        val open = PendingIntent.getActivity(ctx, if (chat != null || notesChat != null) nid else 77, target
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // посилання в тексті — кнопкою: з шторки сповіщень текст не натиснеш. Текст сховано рівнем сповіщень — немає й кнопки. Кнопок система показує три, тож «+1 год» поступається
        val link = if (actions != null && text == body) LinkPreview.firstUrl(body) else null
        val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_notif).setColor(0xFF7C5CFF.toInt())
            .setContentTitle(title).setContentText(text)   // guard:notif ім'я й текст уже за рівнем: showNew і ReminderReceiver
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).apply {
                if (actions != null) listOfNotNull(if (care) "did" to L("Зроблено") else "done" to L("Готово"), "10" to L("+10 хв"), ("60" to L("+1 год")).takeIf { link == null }).forEach { (act, label) ->
                    addAction(0, label, PendingIntent.getBroadcast(ctx, "$act|$actions".hashCode(), Intent(ctx, ReminderReceiver::class.java)
                        .setAction("ua.dvoie.chat.REMINDER_$act").putExtra("act", act).putExtra("id", actions).putExtra("text", body)
                        .putExtra("chat", chat).putExtra("msg", msg).putExtra("space", notesChat).putExtra("care", care), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
                if (link != null) addAction(0, L("Відкрити посилання"), PendingIntent.getActivity(ctx, "link|$actions".hashCode(), Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link))
                    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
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
        val j = Reminders.saved(ctx, id); val space = j?.optString("space")?.ifEmpty { null }; val role = j?.optString("role").orEmpty()
        Reminders.advance(ctx, id)
        if (role == Care.WATCH) { val due = j!!.optLong("due").takeIf { it > 0 } ?: j.optLong("at"); val wait = goAsync()   // [advance] уже переставив запис на наступний раз, а тут — ще той, що минув
            Repo.scope.launch { try { runCatching { Care.check(ctx, Reminders.base(id), j, due) }.onFailure { Repo.logError("care", it) } } finally { wait.finish() } }; return }
        // просили підтвердити: доки не натиснуть «Зроблено», нагадуємо ще тричі; уже зроблено трохи раніше — не дзвонимо зовсім
        if (role == Care.DO) { val wait = goAsync(); Repo.scope.launch { try {
            if (space == null || !Care.doneFor(space, Reminders.base(id), j!!.optLong("at"), Reminders.saved(ctx, Reminders.base(id))?.optLong("did") ?: 0L)) {
                ring(ctx, id, body, intent, space, true)   // спершу дзвонимо: якби не вдалося поставити наступний будильник, мовчало б і це
                val n = j?.optInt("n") ?: 0; if (n < Care.TIMES) Reminders.later(ctx, id, body, null, null, space, Care.AGAIN, n + 1)
            } } finally { wait.finish() } }; return }
        ring(ctx, id, body, intent, space, false)
    }

    private fun ring(ctx: Context, id: String, body: String, intent: Intent, space: String?, care: Boolean) {
        // «Вміст сповіщень» — «лише ім'я» чи «нічого»: текст нагадування теж не світимо на заблокованому екрані
        val text = if (ua.dvoie.chat.ui.Prefs.notifLevel() == 0) intent.getStringExtra("text") ?: "" else L("Відкрийте Dvoie, щоб побачити")
        Reminders.notify(ctx, Reminders.base(id).hashCode(), L("⏰ Нагадування"), text,
            intent.getStringExtra("chat"), intent.getStringExtra("msg"), notesChat = space, actions = Reminders.base(id), body = body, care = care)
    }

    private fun onAction(ctx: Context, act: String, id: String, text: String, i: Intent) {
        NotificationManagerCompat.from(ctx).cancel(id.hashCode())
        val space = i.getStringExtra("space")
        if (act == "did") { if (space == null) return; val wait = goAsync()
            Repo.scope.launch { try { kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { Care.confirm(ctx, space, id, text); Notes.done(ctx, space, id) }.onFailure { Repo.logError("care", it) } } } finally { wait.finish() } }; return }
        if (act != "done") { Reminders.later(ctx, id, text, i.getStringExtra("chat"), i.getStringExtra("msg"), space, (act.toIntOrNull() ?: 10) * 60_000L, if (i.getBooleanExtra("care", false)) 0 else -1); return }
        if (i.getStringExtra("chat") != null) return   // нагадування про повідомлення: досить закрити
        val wait = goAsync()
        Repo.scope.launch {
            // без мережі Firestore надішле «готово» згодом; приймач стільки не чекає
            kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { Notes.done(ctx, space, id) }.onFailure { ua.dvoie.chat.data.Log.w("Reminders", "done", it) } }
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
