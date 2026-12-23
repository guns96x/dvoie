package ua.dvoie.chat.data

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.L
import java.util.concurrent.ConcurrentHashMap

/**
 * Групові чати (docs/GROUPS.md).
 *
 * Шифрування — те саме Signal, що в особистих чатах: кожне повідомлення шифрується окремо для кожного учасника
 * наявною попарною сесією (fan-out) і кладеться конвертом `groups/{gid}/messages/{msgId}.{uid}`.
 *
 * Склад групи на сервері (`members`, `admins`) потрібен лише правилам доступу й пушам. Телефон довіряє своєму
 * **перевіреному складу** (`Chat.members`), який змінюють тільки наскрізно зашифровані службові повідомлення від адмінів
 * (`gop`, `gstate`). Хтось є на сервері, але його не додавали — повідомлення йому не йдуть («привид», §6.3).
 */
object Groups {
    private const val TAG = "Groups"
    const val MAX = 50
    /** Службові повідомлення групи (склад, назва, мітки) — обробляє [onControl]. */
    val CONTROL = setOf("gstate", "gop", "gmeta")

    data class Member(val uid: String, val name: String = "", val username: String = "", val photo: String? = null,
                      val role: String = "member", val label: String? = null) {
        val isAdmin get() = role == "owner" || role == "admin"
    }

    /** Що каже сервер (документ групи): склад для правил і пушів. */
    data class Server(val members: List<String>, val admins: List<String>, val owner: String, val addAll: Boolean)

    private val server = ConcurrentHashMap<String, Server>()
    /** Слухачі вимкнено ([Repo.pauseSync]) — збережений склад застаріє: далі питаємо сервер. */
    internal fun forgetServer() = server.clear()
    /** Хто з учасників друкує (chatId → uid) — для «Оксана друкує…». */
    private val _typingWho = MutableStateFlow<Map<String, String>>(emptyMap())
    val typingWho = _typingWho.asStateFlow()
    /** Прочитання по учасниках: chatId → (uid → до якого часу прочитав). */
    private val _reads = MutableStateFlow<Map<String, Map<String, Long>>>(emptyMap())
    val reads = _reads.asStateFlow()
    /** «Привиди»: є на сервері, але не додані наскрізно (chatId → uid). */
    private val _ghosts = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val ghosts = _ghosts.asStateFlow()

    fun isGroupId(chatId: String?) = chatId != null && chatId.startsWith("g") && '_' !in chatId
    fun newId() = "g" + Repo.uuid()

    fun parse(json: String?): List<Member> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Member(o.getString("u"), o.optString("n"), o.optString("un"), o.optString("p").ifEmpty { null },
                o.optString("r", "member"), o.optString("l").ifEmpty { null })
        }
    }.getOrDefault(emptyList())

    fun toJson(list: List<Member>): String = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().put("u", m.uid).put("n", m.name).put("un", m.username).put("p", m.photo ?: "")
                .put("r", m.role).apply { m.label?.let { put("l", it) } })
        }
    }.toString()

    fun members(c: Chat?): List<Member> = parse(c?.members)
    suspend fun membersOf(chatId: String): List<Member> = members(Repo.dao.chat(chatId))
    suspend fun isAdmin(chatId: String, uid: String) = membersOf(chatId).any { it.uid == uid && it.isAdmin }
    /** Чи може [uid] писати в групі: усім — коли немає правила «лише адміни», інакше лише адміни. */
    fun canWrite(c: Chat?, uid: String?) = c == null || !c.adminsOnly || members(c).any { it.uid == uid && it.isAdmin }
    fun active(c: Chat?) = c != null && c.isGroup && c.role != "left" && c.role != "removed"
    /** Чи можна мені сюди надіслати (переслати, поділитися): особистий чат — так; група — якщо я в ній і маю право писати. */
    fun canSendTo(c: Chat) = !c.isGroup || (active(c) && canWrite(c, Repo.uid))

    /** Реакції в групі: JSON {uid: емодзі}; null — зняти. */
    fun withReaction(rx: String?, uid: String, e: String?): String? {
        val o = runCatching { JSONObject(rx ?: "{}") }.getOrDefault(JSONObject())
        if (e == null) o.remove(uid) else o.put(uid, e)
        return if (o.length() == 0) null else o.toString()
    }

    fun reactions(rx: String?): Map<String, String> = runCatching {
        val o = JSONObject(rx ?: return emptyMap()); o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    /** Сповіщати? Ні — поки людина не погодилась бути в групі від незнайомого. */
    suspend fun shouldNotify(chatId: String): Boolean {
        if (!isGroupId(chatId)) return true
        val c = Repo.dao.chat(chatId) ?: return false
        return c.addedBy == null && active(c)
    }

    // ---------------- Зміни запису групи — по черзі ----------------
    // Службові події однієї групи надходять кількома шляхами разом (слухач, пуш, скринька). Без черги дві читали той самий
    // склад, і друга стирала зміну першої: «ви власник» губилось, коли власник тут же виходив (22.12.2026).
    private val locks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private suspend fun <T> inTurn(gid: String, f: suspend () -> T): T {
        val m = locks.getOrPut(gid) { kotlinx.coroutines.sync.Mutex() }
        m.lock(); try { return f() } finally { m.unlock() }
    }
    /** Змінити СВІЖИЙ запис групи (не той, що прочитали до запиту в мережу). Не кликати зсередини [inTurn]. */
    private suspend fun edit(gid: String, f: (Chat) -> Chat): Chat? =
        inTurn(gid) { Repo.dao.chat(gid)?.let(f)?.also { Repo.dao.upsertChat(it) } }

    // ---------------- Склад і стан із сервера ----------------

    /** Локальний запис групи; якщо ще не знаємо — заготовка, поки не прийде `gstate` від того, хто додав. */
    suspend fun ensureLocal(gid: String, from: String?): Chat? {
        Repo.dao.chat(gid)?.let { return it }
        val c = Chat(gid, "", L("Група"), "", null, "", kind = 1, role = "member")
        // лише якщо запису досі немає: слухач сервера бачить групу раніше, ніж її творець записав назву, і заготовка затирала її (22.12)
        Repo.dao.insertChat(c)
        return Repo.dao.chat(gid)
    }

    suspend fun onDoc(d: DocumentSnapshot) {
        val me = Repo.uid ?: return
        val gid = d.id
        @Suppress("UNCHECKED_CAST") val members = d.get("members") as? List<String> ?: return
        @Suppress("UNCHECKED_CAST") val admins = d.get("admins") as? List<String> ?: emptyList()
        val sv = Server(members, admins, d.getString("owner") ?: "", d.getBoolean("addAll") ?: true)
        server[gid] = sv
        if (Repo.inDecoy && Repo.dao.chat(gid) == null) return   // «порожній» застосунок (код під примусом)
        val c = ensureLocal(gid, null) ?: return
        // Повернули на сервері, а наскрізно ми ще в складі (вилучення бачили лише з сервера, onGone) — знову учасник.
        // Після наскрізного вилучення/видалення (gop) мене в локальному складі немає: роль повертає лише gstate від адміна,
        // а не будь-який снапшот документа між розсилкою й оновленням сервера (ревю 05.12)
        if (me in members && c.role == "removed" && members(c).any { it.uid == me })
            edit(gid) { if (it.role == "removed" && members(it).any { m -> m.uid == me }) it.copy(role = "member") else it }
        val known = members(c).map { it.uid }.toSet()
        val others = members(c).map { it.uid }.filter { it != me }
        // Привиди: є на сервері, але ніхто з адмінів їх наскрізно не додавав (поки склад порожній — ще не знаємо)
        val ghosts = if (known.isEmpty()) emptyList() else members.filter { it != me && it !in known }
        _ghosts.value = if (ghosts.isEmpty()) _ghosts.value - gid else _ghosts.value + (gid to ghosts)
        if (ghosts.isNotEmpty()) Repo.diag("group_ghost", mapOf("n" to ghosts.size))
        // Статуси: ✓✓ — доставлено всім, прочитано — коли прочитали всі
        val dlv = d.get("dlv") as? Map<*, *>
        val read = d.get("read") as? Map<*, *>
        if (others.isNotEmpty()) {
            Repo.peerMarks(gid, others.minOf { (dlv?.get(it) as? Number)?.toLong() ?: 0L }, others.minOf { (read?.get(it) as? Number)?.toLong() ?: 0L }, System.currentTimeMillis())
        }
        _reads.value = _reads.value + (gid to others.associateWith { (read?.get(it) as? Number)?.toLong() ?: 0L })
        // Хто друкує / що робить
        val typing = (d.get("typing") as? Map<*, *>)?.entries
            ?.filter { it.key != me && it.key in known }?.maxByOrNull { (it.value as? Number)?.toLong() ?: 0L }
        if (typing != null) {
            Repo._typing.value = Repo._typing.value + (gid to ((typing.value as? Number)?.toLong() ?: 0L))
            _typingWho.value = _typingWho.value + (gid to typing.key as String)
        }
        (d.get("act") as? Map<*, *>)?.entries?.filter { it.key != me && it.key in known }
            ?.mapNotNull { e -> (e.value as? Map<*, *>)?.let { m -> Triple(e.key as String, m["k"] as? String, (m["t"] as? Number)?.toLong()) } }
            ?.filter { it.second != null && it.third != null }?.maxByOrNull { it.third!! }
            ?.let { (u, k, t) ->
                Repo._activity.value = Repo._activity.value + (gid to (k!! to t!!))
                _typingWho.value = _typingWho.value + (gid to u)
            }
    }

    /** Мене вилучили або групу видалили: документ зник із моєї вибірки. */
    suspend fun onGone(gid: String) {
        val c = Repo.dao.chat(gid) ?: return
        server.remove(gid)
        if (c.role != "left" && c.role != "removed") {
            edit(gid) { it.copy(role = "removed") }
            ua.dvoie.chat.push.Notifier.cancel(Repo.app, gid)   // групи вже немає — і кликати в неї нема куди
            sys(gid, L("Вас вилучили з групи"))
        }
    }

    suspend fun onKeyChanged(gid: String, uid: String) {
        val m = membersOf(gid).firstOrNull { it.uid == uid } ?: return
        sys(gid, L("Змінився ключ безпеки: {0}. Доки ви не підтвердите новий (учасники → ця людина), ви не бачите повідомлень одне одного.", m.name.ifEmpty { m.username }))
    }

    /** Кому шифрувати: перевірений склад ∩ склад на сервері (без мене). */
    internal suspend fun recipients(c: Chat): List<String> {
        val me = Repo.uid ?: return emptyList()
        val verified = members(c).map { it.uid }
        val sv = server[c.chatId]?.members ?: runCatching {
            @Suppress("UNCHECKED_CAST")
            (Repo.chatRef(c.chatId).get().await().get("members") as? List<String>)
        }.getOrNull()
        val base = when {
            verified.isEmpty() -> sv ?: emptyList()   // ще не отримали стан групи — довіряємо серверу (лише той, хто додав)
            sv == null -> verified
            else -> verified.filter { it in sv }
        }
        return base.filter { it != me && !Blocks.isBlocked(it) }
    }

    /** Надіслати груповий пейлоад: окремий конверт кожному учаснику (або лише [only]). */
    suspend fun fanout(gid: String, docId: String, j: JSONObject, only: Collection<String>? = null) {
        val me = Repo.uid ?: throw Repo.permanent("not signed in")
        val c = Repo.dao.chat(gid) ?: throw Repo.permanent("group $gid missing")
        val k = j.optString("k", "msg")
        if (!active(c) && !(k == "gop" && j.optString("op") in setOf("leave", "delete"))) throw Repo.permanent("not a member")
        j.put("_id", docId).put("_g", gid)
        val plain = j.toString().toByteArray()
        val targets = (only?.toList() ?: recipients(c)).filter { it != me }.distinct()
        val coll = Repo.chatRef(gid).collection("messages")
        // Учасник без ключів — пропускаємо (повторювати марно). А коли ключі не завантажились через зв'язок — решті надсилаємо,
        // а наприкінці кидаємо помилку, щоб спроба повторилась: інакше він мовчки лишився б без повідомлення назавжди.
        var lost: Exception? = null
        suspend fun bodyFor(t: String): Map<String, Any>? = try { Repo.signalBody(t, plain) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: com.google.firebase.firestore.FirebaseFirestoreException) { lost = e; null }
            catch (e: KeyChanged) { if (k == "msg") Trust.owe(docId, t); Trust.alert(gid, t); null }
            catch (e: Exception) { if (k == "msg") Trust.owe(docId, t); Repo.logError("group-encrypt", e); null }
        // Правила читають документ групи на кожен запис — пачками по 10, щоб не впертися в ліміт
        for (part in targets.chunked(10)) {
            val batch = Repo.fs.batch()
            var n = 0; val docs = ArrayList<com.google.firebase.firestore.DocumentReference>()
            for (t in part) {
                val body = bodyFor(t) ?: continue
                docs += coll.document("$docId.$t")
                batch.set(coll.document("$docId.$t"), mapOf("from" to me, "to" to t, "ts" to FieldValue.serverTimestamp()) + body)
                n++
            }
            if (n == 0) continue
            try { Repo.ackOf("${docs[0].path}#$n", docs) { batch.commit() } }
            catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                // Повтор після часткового збою: конверт комусь уже лежить (set на нього — update, правила забороняють).
                // Пишемо поштучно, пропускаючи наявні; справжня заборона (не учасник) — як і раніше, помилкою.
                for (t in part) {
                    val ref = coll.document("$docId.$t")
                    if (ref.get(com.google.firebase.firestore.Source.SERVER).await().exists()) continue
                    val body = bodyFor(t) ?: continue
                    try { ref.set(mapOf("from" to me, "to" to t, "ts" to FieldValue.serverTimestamp()) + body).await() }
                    catch (x: com.google.firebase.firestore.FirebaseFirestoreException) {
                        // Ця людина щойно вийшла, а до нас ще не дійшло: решті має піти все одно (раніше — «!» і мовчання для тих, хто після неї)
                        if (x.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw x
                        @Suppress("UNCHECKED_CAST") val now = Repo.chatRef(gid).get(com.google.firebase.firestore.Source.SERVER).await().get("members") as? List<String> ?: throw x
                        if (me !in now || t in now) throw x
                    }
                }
            }
        }
        lost?.let { throw java.io.IOException("group keys: ${it.message}", it) }
    }

    // ---------------- Дії ----------------

    private fun memberOf(p: Repo.Profile, role: String = "member") = Member(p.uid, p.name, p.username, p.photo, role)

    /** Групи з'явились у 2.13.0 (58): старші версії групових конвертів не читають — отримають усе після оновлення. */
    private const val MIN_VC = 58

    /** Хто з доданих ще на старій версії — кажемо прямо, а не «мовчить і все». */
    private suspend fun warnOld(gid: String, people: List<Repo.Profile>) {
        val old = people.filter { it.vc < MIN_VC }
        if (old.isNotEmpty()) sys(gid, L("{0}: застаріла версія Dvoie, група з'явиться після оновлення", old.joinToString { it.name.ifEmpty { it.username } }))
    }

    private suspend fun sys(gid: String, text: String) {
        Repo.dao.insert(Msg(Repo.uuid(), gid, false, "sys", text, System.currentTimeMillis(), 1, seen = true))
    }

    /** Людина з новим ключем (перевстановила застосунок або була непідтверджена) складу груп не має — надсилаємо їй чинний, якщо я там адмін. */
    internal suspend fun resendState(uid: String) {
        val me = Repo.uid ?: return
        Repo.dao.chats().filter { it.isGroup && active(it) }.forEach { c ->
            val ms = members(c)
            if (ms.any { it.uid == uid } && ms.any { it.uid == me && it.isAdmin }) fanout(c.chatId, Repo.uuid(), stateJson(c), listOf(uid))
        }
    }

    private suspend fun stateJson(c: Chat) = JSONObject().put("k", "gstate").put("title", c.peerName).put("ts", System.currentTimeMillis())
        .put("addAll", server[c.chatId]?.addAll ?: true)
        .put("ao", c.adminsOnly).put("ttl", ua.dvoie.chat.ui.ChatSafety.ttlOf(c.chatId))
        .apply { photoB64(c)?.let { put("photo", it) } }
        .put("m", JSONArray().apply { members(c).forEach { put(JSONObject().put("u", it.uid).put("r", it.role).apply { it.label?.let { l -> put("l", l) } }) } })

    /** Створити групу. Повертає id. */
    suspend fun create(title: String, people: List<Repo.Profile>): String {
        val me = Repo.uid ?: error("not signed in")
        val myP = Repo.me.value ?: Repo.fetchProfile(me)
        val gid = newId()
        val list = listOf(Member(me, myP?.name ?: "", myP?.username ?: "", myP?.photo, "owner")) + people.distinctBy { it.uid }.filter { it.uid != me }.take(MAX - 1).map { memberOf(it) }
        Repo.fs.collection("groups").document(gid).set(mapOf(
            "members" to list.map { it.uid }, "admins" to listOf(me), "owner" to me, "addAll" to true,
            "ts" to FieldValue.serverTimestamp(),
        )).await()
        server[gid] = Server(list.map { it.uid }, listOf(me), me, true)
        val c = Chat(gid, "", title.trim().take(60), "", null, "", kind = 1, members = toJson(list), role = "owner")
        Repo.dao.upsertChat(c)
        sys(gid, L("Ви створили групу «{0}»", c.peerName))
        warnOld(gid, people.filter { it.uid != me })
        runCatching { fanout(gid, Repo.uuid(), stateJson(c)) }.onFailure { Repo.logError("group-create", it) }
        Repo.startSync()
        Metrics.count("group_create")
        return gid
    }

    suspend fun add(gid: String, people: List<Repo.Profile>) {
        val me = Repo.uid ?: return
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val fresh = people.distinctBy { it.uid }.filter { p -> cur.none { it.uid == p.uid } }.take(MAX - cur.size)
        if (fresh.isEmpty()) return
        val ids = fresh.map { it.uid }
        Repo.chatRef(gid).update("members", FieldValue.arrayUnion(*ids.toTypedArray())).await()
        val next = edit(gid) { now -> members(now).let { ms -> now.copy(members = toJson(ms + fresh.filter { p -> ms.none { it.uid == p.uid } }.map { memberOf(it) })) } } ?: return
        server[gid]?.let { server[gid] = it.copy(members = (it.members + ids).distinct()) }
        sys(gid, L("Ви додали: {0}", fresh.joinToString { it.name }))
        warnOld(gid, fresh)
        val op = JSONObject().put("k", "gop").put("op", "add").put("uids", JSONArray(ids))
        runCatching { fanout(gid, Repo.uuid(), op, cur.map { it.uid }.filter { it != me }) }
        runCatching { fanout(gid, Repo.uuid(), stateJson(next), ids) }
        releaseHeld(gid)   // додав я сам — те, що від цієї людини чекало на «додано», показуємо одразу
    }

    suspend fun remove(gid: String, uid: String) {
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val who = cur.firstOrNull { it.uid == uid } ?: return
        // Спершу повідомляємо (і вилученому — поки він ще в складі й правила дозволяють), потім прибираємо на сервері
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "remove").put("uids", JSONArray(listOf(uid)))) }
        Repo.chatRef(gid).update(mapOf("members" to FieldValue.arrayRemove(uid), "admins" to FieldValue.arrayRemove(uid))).await()
        edit(gid) { now -> now.copy(members = toJson(members(now).filter { it.uid != uid })) }
        sys(gid, L("Ви вилучили: {0}", who.name))
    }

    suspend fun setAdmin(gid: String, uid: String, on: Boolean) {
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val who = cur.firstOrNull { it.uid == uid } ?: return
        if (who.role == "owner") return
        Repo.chatRef(gid).update("admins", if (on) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)).await()
        edit(gid) { now -> now.copy(members = toJson(members(now).map { if (it.uid == uid && it.role != "owner") it.copy(role = if (on) "admin" else "member") else it })) }
        sys(gid, if (on) L("{0} тепер адмін", who.name) else L("{0} більше не адмін", who.name))
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", if (on) "admin" else "unadmin").put("uids", JSONArray(listOf(uid)))) }
    }

    suspend fun rename(gid: String, title: String) {
        val t = title.trim().take(60).ifEmpty { return }
        edit(gid) { it.copy(peerName = t) } ?: return
        sys(gid, L("Ви змінили назву на «{0}»", t))
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gmeta").put("title", t)) }
    }

    // ---------------- Фото групи ----------------
    // Квадрат 256 px JPEG (~20–30 КБ) їде всередині наскрізно зашифрованого `gmeta`/`gstate` — без сховища й нових правил.

    private fun photoFile(gid: String, ts: Long) = java.io.File(Repo.app.filesDir, "gphoto/${gid}_$ts.jpg")

    private fun savePhoto(gid: String, bytes: ByteArray?): String? {
        val dir = java.io.File(Repo.app.filesDir, "gphoto").apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith(gid + "_") }?.forEach { it.delete() }
        if (bytes == null) return null
        // нове ім'я на кожну зміну — інакше картинка лишиться з кешу
        val f = photoFile(gid, System.currentTimeMillis())
        f.writeBytes(bytes)
        return f.absolutePath
    }

    private fun photoB64(c: Chat): String? = c.peerPhoto?.let { java.io.File(it) }?.takeIf { it.exists() && it.length() < 200_000 }
        ?.let { android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP) }

    private fun squareJpeg(uri: android.net.Uri, side: Int = 256): ByteArray {
        val cr = Repo.app.contentResolver
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (minOf(o.outWidth, o.outHeight) / (s * 2) >= side) s *= 2
        var b = cr.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }) }!!
        val rot = runCatching { cr.openInputStream(uri)!!.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        if (rot != 0) b = android.graphics.Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true)
        val sq = minOf(b.width, b.height)
        b = android.graphics.Bitmap.createBitmap(b, (b.width - sq) / 2, (b.height - sq) / 2, sq, sq)
        if (sq > side) b = android.graphics.Bitmap.createScaledBitmap(b, side, side, true)
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
    }

    /** Поставити (або прибрати, uri = null) фото групи — лише адмін. */
    suspend fun setPhoto(gid: String, uri: android.net.Uri?) {
        Repo.dao.chat(gid) ?: return
        val bytes = uri?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { squareJpeg(it) } }
        val path = savePhoto(gid, bytes)
        edit(gid) { it.copy(peerPhoto = path) }
        sys(gid, if (bytes == null) L("Ви прибрали фото групи") else L("Ви змінили фото групи"))
        fanout(gid, Repo.uuid(), JSONObject().put("k", "gmeta").put("photo",
            bytes?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) } ?: ""))
    }

    /** «Писати можуть лише адміни» — ставить адмін; усі телефони самі не показують чужі повідомлення від не-адмінів.
     *  Сервер правило не бачить (конверти не мають типу — реакції й службове теж ішли б через ту саму колекцію), тож лише клієнти. */
    suspend fun setAdminsOnly(gid: String, on: Boolean) {
        val c = Repo.dao.chat(gid) ?: return
        if (!active(c) || !isAdmin(gid, Repo.uid ?: return) || c.adminsOnly == on) return
        edit(gid) { it.copy(adminsOnly = on) }
        sys(gid, if (on) L("Ви дозволили писати лише адмінам") else L("Ви дозволили писати всім"))
        fanout(gid, Repo.uuid(), JSONObject().put("k", "gmeta").put("ao", on))
    }

    /** Автовидалення в групі (ті самі варіанти, що й в особистому чаті): повідомлення зникають у всіх через [ms] після надсилання. */
    suspend fun setTtl(gid: String, ms: Long) {
        val c = Repo.dao.chat(gid) ?: return
        if (!active(c) || !isAdmin(gid, Repo.uid ?: return) || ua.dvoie.chat.ui.ChatSafety.ttlOf(gid) == ms) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(gid, ms) }
        runCatching { Repo.purgeExpired() }
        sys(gid, ttlLine("", ms, true))
        fanout(gid, Repo.uuid(), JSONObject().put("k", "gmeta").put("ttl", ms))
    }

    private fun ttlLine(who: String, ms: Long, me: Boolean = false) =
        if (ms > 0) (if (me) L("Ви увімкнули автовидалення: {0}", ua.dvoie.chat.ui.ChatSafety.label(ms)) else L("{0} увімкнув(-ла) автовидалення: {1}", who, ua.dvoie.chat.ui.ChatSafety.label(ms)))
        else if (me) L("Ви вимкнули автовидалення") else L("{0} вимкнув(-ла) автовидалення", who)

    private fun decodePhoto(b64: String): ByteArray? = runCatching { android.util.Base64.decode(b64, android.util.Base64.NO_WRAP) }
        .getOrNull()?.takeIf { it.size in 100..300_000 && android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) != null }

    /** Моя мітка в цій групі («Мама», «Тато Ані»). */
    suspend fun setLabel(gid: String, label: String?) {
        val me = Repo.uid ?: return
        val l = label?.trim()?.take(30)?.ifEmpty { null }
        edit(gid) { now -> now.copy(members = toJson(members(now).map { if (it.uid == me) it.copy(label = l) else it })) } ?: return
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "label").put("l", l ?: "")) }
    }

    suspend fun setAddAll(gid: String, on: Boolean) {
        Repo.chatRef(gid).update("addAll", on).await()
        server[gid]?.let { server[gid] = it.copy(addAll = on) }
    }

    fun addAll(gid: String) = server[gid]?.addAll ?: true

    suspend fun leave(gid: String) {
        val me = Repo.uid ?: return
        // Спершу — те, що я вже зробив тут (правка, видалення): після «вийшов» від мене його вже не приймуть
        runCatching { kotlinx.coroutines.withTimeoutOrNull(5_000) { Repo.flushOut(gid) } }
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val mine = cur.firstOrNull { it.uid == me }
        val rest = cur.filter { it.uid != me }
        // Спадкоємець — лише з тих, хто ще є на сервері (локальний склад міг не встигнути: людина щойно вийшла)
        val sv = server[gid]?.members ?: runCatching {
            @Suppress("UNCHECKED_CAST") (Repo.chatRef(gid).get().await().get("members") as? List<String>)
        }.getOrNull()
        val heirs = if (sv == null) rest else rest.filter { it.uid in sv }
        // Власник іде — передаємо групу найстаршому адміну, а якщо немає — першому учаснику
        if (mine?.role == "owner" && heirs.isNotEmpty()) {
            val heir = heirs.firstOrNull { it.isAdmin } ?: heirs.first()
            runCatching {
                Repo.chatRef(gid).update(mapOf("owner" to heir.uid, "admins" to FieldValue.arrayUnion(heir.uid))).await()
                fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "owner").put("uids", JSONArray(listOf(heir.uid))))
            }
        }
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "leave")) }
        // роль — до зміни на сервері: інакше слухач побачить, що нас немає, і напише «Вас вилучили»
        edit(gid) { it.copy(role = "left", addedBy = null) }
        Reminders.prune(Repo.app, gid)   // спільні нагадування групи більше не для нас
        if (rest.isEmpty()) runCatching { Repo.chatRef(gid).delete().await() }
        else try { Repo.chatRef(gid).update(mapOf("members" to FieldValue.arrayRemove(me), "admins" to FieldValue.arrayRemove(me))).await() }
        catch (e: Exception) {
            // групи вже немає або нас там уже немає — вийти локально однаково можна
            val gone = e is com.google.firebase.firestore.FirebaseFirestoreException &&
                e.code in setOf(com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
            if (!gone) { edit(gid) { it.copy(role = c.role, addedBy = c.addedBy) }; throw e }
        }
        sys(gid, L("Ви вийшли з групи"))
    }

    /** Видалити групу для всіх (лише власник). */
    suspend fun deleteForAll(gid: String) {
        val c = Repo.dao.chat(gid) ?: return
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "delete")) }
        edit(gid) { it.copy(role = "left") }
        try { Repo.chatRef(gid).delete().await() } catch (e: Exception) { edit(gid) { it.copy(role = c.role) }; throw e }
        sys(gid, L("Групу видалено"))
    }

    /** «Залишитися» в групі, куди додав незнайомий. */
    suspend fun accept(gid: String) { edit(gid) { it.copy(addedBy = null) } }

    // ---------------- Повідомлення від тих, кого ще не додали наскрізно ----------------
    // Привид (є лише на сервері) не має з'являтися в чаті як учасник (§6.3). Але й справжній новий учасник може написати
    // раніше, ніж до нас дійде «gop add» від адміна, — тому не відкидаємо, а тримаємо до зміни складу. Тримаємо в базі, а не в пам'яті:
    // якщо новий ключ адміна ще не підтверджено, між ними можуть минути дні, а конверт із сервера вже прибрано (рев'ю 22.12.2026).

    suspend fun holdIfStranger(gid: String, docId: String, j: JSONObject, from: String): Boolean {
        val cur = members(Repo.dao.chat(gid) ?: return false)
        if (cur.isEmpty() || cur.any { it.uid == from }) return false   // склад ще невідомий — як раніше, приймаємо
        // рація — лише «зараз»: через день вона кликала б у порожнечу
        // Межа — лише від зловмисного сервера, що підселив «учасника»: конверт уже розшифровано, вдруге його не взяти, тож чесне не відкидаємо
        if (j.optString("k") != "radio") if (Repo.dao.heldCount(gid) >= 5_000) Repo.logError("held-full", IllegalStateException("held")) else Repo.dao.hold(ua.dvoie.chat.data.Held(docId, gid, from, System.currentTimeMillis(), j.toString()))
        Log.d(TAG, "held ${j.optString("k", "msg")} from stranger in $gid")
        return true
    }

    /** Склад уже змінився, а показати утримане не встигли (процес убили). */
    internal suspend fun releaseAllHeld() = Repo.dao.heldChats().forEach { releaseHeld(it) }

    private suspend fun releaseHeld(gid: String) {
        val list = Repo.dao.held(gid).ifEmpty { return }
        val known = membersOf(gid).map { it.uid }.toSet()
        // спершу показати, потім забути: процес можуть убити посередині, а повторний показ відсіє id
        list.filter { it.sender in known }.forEach { h ->
            runCatching { Repo.applyHeld(gid, h.id, JSONObject(h.data), h.sender) }.onFailure { Repo.logError("held", it) }
            Repo.dao.dropHeld(h.id)
        }
    }

    // ---------------- Службові повідомлення від інших ----------------

    private val pending = java.util.concurrent.ConcurrentHashMap<String, MutableList<Triple<String, String, JSONObject>>>()

    // Власник, який щойно вийшов: його «передаю власність» могло надійти після «вийшов»
    private val goneOwner = ConcurrentHashMap<String, String>()

    suspend fun onControl(gid: String, from: String, k: String, j: JSONObject) {
        inTurn(gid) { control(gid, from, k, j) }
        releaseHeld(gid)   // поза чергою: відкладене саме може бути службовим
    }

    private suspend fun control(gid: String, from: String, k: String, j: JSONObject) {
        val me = Repo.uid ?: return
        val c = Repo.dao.chat(gid) ?: ensureLocal(gid, from) ?: return
        val cur = members(c)
        val sender = cur.firstOrNull { it.uid == from }
        val byAdmin = sender?.isAdmin == true
        fun nameOf(u: String) = cur.firstOrNull { it.uid == u }?.name?.ifEmpty { null } ?: L("Учасник")
        // Службове обігнало повний стан (мітка, адмін…) — відкладаємо до стану, інакше воно загубиться
        if (k != "gstate" && cur.isEmpty()) { pending.getOrPut(gid) { mutableListOf() }.add(Triple(from, k, j)); return }
        when (k) {
            "gstate" -> {
                // Повний стан приймаємо від адміна, а якщо ми щойно в групі (стану ще немає) — від того, хто додав
                val bootstrap = cur.isEmpty() || cur.none { it.uid == me }
                if (!byAdmin && !bootstrap) return
                if (bootstrap && server[gid]?.members?.contains(from) == false) return
                val arr = j.optJSONArray("m") ?: return
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val u = o.optString("u").ifEmpty { return@mapNotNull null }
                    val old = cur.firstOrNull { it.uid == u }
                    val p = if (old?.name.isNullOrEmpty()) runCatching { Repo.fetchProfile(u) }.getOrNull() else null
                    Member(u, p?.name ?: old?.name ?: "", p?.username ?: old?.username ?: "", p?.photo ?: old?.photo,
                        o.optString("r", "member"), o.optString("l").ifEmpty { null })
                }.take(MAX)
                if (list.none { it.uid == me }) return
                val myRole = list.first { it.uid == me }.role
                // Додав незнайомий (немає особистого чату) — показуємо вибір «Залишитися / Вийти»
                // чат, створений лише щоб підтвердити ключ (самі службові рядки), — ще не знайомство
                val stranger = bootstrap && Repo.chatIdWith(from).let { id -> Repo.dao.chat(id) == null || Repo.dao.lastIn(id, 5).let { ms -> ms.isNotEmpty() && ms.all { it.type == "sys" } } }
                val photo = j.optString("photo").takeIf { it.isNotEmpty() }?.let { decodePhoto(it) }?.let { savePhoto(gid, it) }
                Repo.dao.upsertChat(c.copy(peerName = j.optString("title").ifEmpty { c.peerName }.take(60), members = toJson(list),
                    role = myRole, addedBy = if (stranger) from else c.addedBy, peerPhoto = photo ?: c.peerPhoto,
                    adminsOnly = if (j.has("ao")) j.optBoolean("ao") else c.adminsOnly))
                if (j.has("ttl")) {
                    val ms = j.optLong("ttl", 0L).coerceAtLeast(0L)
                    if (ua.dvoie.chat.ui.ChatSafety.ttlOf(gid) != ms) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(gid, ms) }
                        runCatching { Repo.purgeExpired() }
                    }
                }
                if (bootstrap) {
                    val by = list.firstOrNull { it.uid == from }?.name ?: L("Учасник")
                    // звичайне повідомлення (не seen), щоб з'явилось сповіщення й непрочитане в списку
                    // рядок — на початку переписки, навіть якщо перше повідомлення обігнало службове
                    val first = Repo.dao.lastIn(gid, 500).minOfOrNull { it.ts }
                    val sent = j.optLong("ts", 0L).takeIf { it > 0 } ?: System.currentTimeMillis()
                    val ts = minOf(System.currentTimeMillis(), sent, (first ?: Long.MAX_VALUE) - 1)
                    Repo.dao.insert(Msg(Repo.uuid(), gid, false, "sys", L("{0} додав(-ла) вас до групи", by), ts, 1, seen = stranger))
                    if (!stranger) ua.dvoie.chat.push.Notifier.showChat(Repo.app, gid)
                }
                pending.remove(gid)?.forEach { (f, kk, jj) -> runCatching { control(gid, f, kk, jj) } }
            }
            "gmeta" -> {
                if (sender == null) return
                val t = j.optString("title").trim().take(60)
                if (byAdmin && t.isNotEmpty() && t != c.peerName) {   // назву, як і фото, міняє адмін
                    Repo.dao.upsertChat(c.copy(peerName = t))
                    sys(gid, L("{0} змінив(-ла) назву на «{1}»", nameOf(from), t))
                }
                if (j.has("photo") && byAdmin) {
                    val raw = j.optString("photo")
                    val bytes = if (raw.isEmpty()) null else decodePhoto(raw) ?: return
                    val path = savePhoto(gid, bytes)
                    Repo.dao.upsertChat((Repo.dao.chat(gid) ?: c).copy(peerPhoto = path))
                    sys(gid, if (bytes == null) L("{0} прибрав(-ла) фото групи", nameOf(from)) else L("{0} змінив(-ла) фото групи", nameOf(from)))
                }
                if (j.has("ao") && byAdmin) {
                    val on = j.optBoolean("ao")
                    val cc = Repo.dao.chat(gid) ?: c
                    if (cc.adminsOnly != on) {
                        Repo.dao.upsertChat(cc.copy(adminsOnly = on))
                        sys(gid, if (on) L("{0} дозволив(-ла) писати лише адмінам", nameOf(from)) else L("{0} дозволив(-ла) писати всім", nameOf(from)))
                    }
                }
                if (j.has("ttl") && byAdmin) {
                    val ms = j.optLong("ttl", 0L).coerceAtLeast(0L)
                    if (ua.dvoie.chat.ui.ChatSafety.ttlOf(gid) != ms) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(gid, ms) }
                        runCatching { Repo.purgeExpired() }
                        sys(gid, ttlLine(nameOf(from), ms))
                    }
                }
            }
            "gop" -> {
                val op = j.optString("op")
                val uids = j.optJSONArray("uids")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                when (op) {
                    "add" -> {
                        if (!byAdmin && !(sender != null && addAll(gid))) return
                        val fresh = uids.filter { u -> cur.none { it.uid == u } }.take(MAX - cur.size)
                        if (fresh.isEmpty()) return
                        val added = fresh.map { u -> runCatching { Repo.fetchProfile(u) }.getOrNull()?.let { memberOf(it) } ?: Member(u) }
                        Repo.dao.upsertChat(c.copy(members = toJson(cur + added)))
                        _ghosts.value = _ghosts.value - gid
                        sys(gid, L("{0} додав(-ла): {1}", nameOf(from), added.joinToString { it.name.ifEmpty { it.username } }))
                    }
                    "remove" -> {
                        if (!byAdmin) return
                        if (me in uids) {
                            Repo.dao.upsertChat(c.copy(role = "removed", members = toJson(cur.filter { it.uid != me })))
                            ua.dvoie.chat.push.Notifier.cancel(Repo.app, gid)
                            sys(gid, L("{0} вилучив(-ла) вас із групи", nameOf(from)))
                        } else {
                            Repo.dao.upsertChat(c.copy(members = toJson(cur.filter { it.uid !in uids })))
                            sys(gid, L("{0} вилучив(-ла): {1}", nameOf(from), uids.joinToString { nameOf(it) }))
                        }
                    }
                    "leave" -> if (sender != null) {
                        if (sender.role == "owner") goneOwner[gid] = from
                        Repo.dao.upsertChat(c.copy(members = toJson(cur.filter { it.uid != from })))
                        sys(gid, L("{0} вийшов(-ла) з групи", nameOf(from)))
                    }
                    "admin", "unadmin", "owner" -> {
                        // власність передає лише власник — чинний або той, що вийшов мить тому, поки нового немає
                        val heirless = op == "owner" && goneOwner[gid] == from && cur.none { it.role == "owner" }
                        if (!byAdmin && !heirless) return
                        if (op == "owner" && sender?.role != "owner" && !heirless) return
                        if (op == "owner") goneOwner.remove(gid)
                        val role = when (op) { "admin" -> "admin"; "owner" -> "owner"; else -> "member" }
                        val next = cur.map {
                            when {
                                it.uid in uids && it.role != "owner" -> it.copy(role = role)
                                op == "owner" && it.uid == from -> it.copy(role = "admin")
                                else -> it
                            }
                        }
                        val mine = next.firstOrNull { it.uid == me }?.role
                        Repo.dao.upsertChat(c.copy(members = toJson(next), role = if (c.role in setOf("left", "removed")) c.role else mine ?: c.role))
                        uids.forEach { u ->
                            sys(gid, if (u == me) when (op) {
                                "admin" -> L("Ви тепер адмін")
                                "owner" -> L("Ви тепер власник групи")
                                else -> L("Ви більше не адмін")
                            } else when (op) {
                                "admin" -> L("{0} тепер адмін", nameOf(u))
                                "owner" -> L("{0} тепер власник групи", nameOf(u))
                                else -> L("{0} більше не адмін", nameOf(u))
                            })
                        }
                    }
                    "label" -> if (sender != null) {
                        val l = j.optString("l").trim().take(30).ifEmpty { null }
                        Repo.dao.upsertChat(c.copy(members = toJson(cur.map { if (it.uid == from) it.copy(label = l) else it })))
                    }
                    "delete" -> if (sender?.role == "owner") {
                        Repo.dao.upsertChat(c.copy(role = "removed", members = toJson(cur.filter { it.uid != me })))
                        ua.dvoie.chat.push.Notifier.cancel(Repo.app, gid)
                        sys(gid, L("{0} видалив(-ла) групу", nameOf(from)))
                    }
                }
            }
        }
        Log.d(TAG, "control $k in $gid")
    }
}
