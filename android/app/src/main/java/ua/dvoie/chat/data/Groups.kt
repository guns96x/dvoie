package ua.dvoie.chat.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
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

    /**
     * Реакції в групі: JSON {uid: емодзі}; null — зняти. [NAMED] — хто ставив уже з 2.23.2, де видно автора: лише їх і називаємо
     * (рішення власника 23.12). Хто реагував раніше чи зі старої версії, про імена не знав.
     */
    fun withReaction(rx: String?, uid: String, e: String?, named: Boolean = false): String? {
        val o = runCatching { JSONObject(rx ?: "{}") }.getOrDefault(JSONObject())
        val who = named(rx).toMutableSet(); if (e != null && named) who += uid else who -= uid
        if (e == null) o.remove(uid) else o.put(uid, e)
        if (who.isEmpty()) o.remove(NAMED) else o.put(NAMED, who.joinToString(","))
        return if (o.length() == 0) null else o.toString()
    }
    private const val NAMED = "_n"
    fun named(rx: String?): Set<String> = if (rx == null || NAMED !in rx) emptySet() else runCatching { JSONObject(rx).optString(NAMED).split(',').filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())

    fun reactions(rx: String?): Map<String, String> = runCatching {
        val o = JSONObject(rx ?: return emptyMap()); o.keys().asSequence().filter { it != NAMED }.associateWith { o.getString(it) }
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
    private suspend fun edit(gid: String, f: (Chat) -> Chat): Chat? = inTurn(gid) { Repo.dao.editChat(gid, f) }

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
        if (me in members && c.role == "removed" && members(c).any { it.uid == me }) {
            edit(gid) { if (it.role == "removed" && members(it).any { m -> m.uid == me }) it.copy(role = "member") else it }
            revive(gid)
        }
        // Сервер каже «ти учасник», а в мене «вийшов» (повернули) чи й складу ще немає (додали), і стан групи так і не прийшов: у того, хто додавав,
        // обірвався зв'язок. Роль з одного слова сервера не міняємо — просимо стан в адмінів («хаос» 212250592, 23.12)
        if (me in members && !d.metadata.isFromCache && !d.metadata.hasPendingWrites() && (c.role == "left" && !leavingPrefs.contains(gid) || members(c).isEmpty()))
            askState(gid, (admins + sv.owner).distinct().filter { it.isNotEmpty() && it != me })
        val ms = members(c)
        val known = ms.map { it.uid }.toSet()
        // …і лише ті, хто справді ще на сервері: чиєсь «вийшов» могло загубитись, і ✓✓ та «прочитано» чекали б на нього вічно
        val others = ms.map { it.uid }.filter { it != me && it in members }
        // Привиди: є на сервері, але ніхто з адмінів їх наскрізно не додавав (поки склад порожній — ще не знаємо)
        val ghosts = if (known.isEmpty()) emptyList() else members.filter { it != me && it !in known }
        _ghosts.update { if (ghosts.isEmpty()) it - gid else it + (gid to ghosts) }
        if (ghosts.isNotEmpty() && ghostSaid.put(gid, ghosts.toSet()) != ghosts.toSet()) Repo.diag("group_ghost", mapOf("n" to ghosts.size))
        // Статуси: ✓✓ — доставлено всім, прочитано — коли прочитали всі
        val dlv = d.get("dlv") as? Map<*, *>
        val read = d.get("read") as? Map<*, *>
        if (others.isNotEmpty()) {
            Repo.peerMarks(gid, others.minOf { (dlv?.get(it) as? Number)?.toLong() ?: 0L }, others.minOf { (read?.get(it) as? Number)?.toLong() ?: 0L }, System.currentTimeMillis(),
                (d.get("readAt") as? Map<*, *>).let { at -> others.associateWith { Late.Peer((read?.get(it) as? Number)?.toLong() ?: 0L, (at?.get(it) as? Number)?.toLong() ?: 0L) } })
        }
        _reads.update { it + (gid to others.associateWith { u -> (read?.get(u) as? Number)?.toLong() ?: 0L }) }
        // Хто друкує / що робить: чия позначка щойно змінилась (годинники різні, тож «найпізніша» — це ще не «зараз»)
        for ((u, v) in (d.get("typing") as? Map<*, *>).orEmpty()) if (u != me && u is String && u in known && Repo.showBusy(gid, null, (v as? Number)?.toLong() ?: 0L, u)) _typingWho.update { it + (gid to u) }
        for ((u, v) in (d.get("act") as? Map<*, *>).orEmpty()) if (u != me && u is String && u in known && v is Map<*, *>) {
            val k = v["k"] as? String ?: continue
            if (Repo.showBusy(gid, k, (v["t"] as? Number)?.toLong() ?: 0L, u)) _typingWho.update { it + (gid to u) }
        }
        Repo.mineMarks(gid, d)
    }
    private val ghostSaid = ConcurrentHashMap<String, Set<String>>()
    /** Чи є людина в складі на сервері; невідомо — вважаємо, що є. */
    fun present(gid: String, uid: String) = server[gid]?.members?.contains(uid) != false

    /** Вихід з акаунта: незавершене з його груп наступному власникові телефона ні до чого. */
    fun forgetAccount() { leavingPrefs.edit().clear().commit(); owedPrefs.edit().clear().commit() }

    private val asked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun askState(gid: String, whom: List<String>) {
        val now = System.currentTimeMillis()
        if (whom.isEmpty() || now - (asked[gid] ?: 0L) < 60_000L) return
        asked[gid] = now
        Repo.scope.launch {
            kotlinx.coroutines.delay(8_000)   // звичайний стан групи, мабуть, уже в дорозі
            val c = Repo.dao.chat(gid) ?: return@launch
            if (c.role == "left" || members(c).isEmpty()) runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "ask"), whom) }
        }
    }

    /** Кому ще винен стан групи: «gid|uid». Без нього доданий бачить порожню «Групу», а повернутий — що він і досі вийшов. */
    private val owedPrefs get() = Repo.app.getSharedPreferences("gstate_owed", android.content.Context.MODE_PRIVATE)
    private fun owe(gid: String, ids: List<String>) { owedPrefs.edit().apply { ids.forEach { putBoolean("$gid|$it", true) } }.commit() }
    private suspend fun giveState(gid: String, ids: List<String>) {
        owe(gid, ids)
        paying.withLock { payAll() }   // саме зараз комусь уже надсилають — дочекатись: той захід цієї людини не бачив, і вона чекала б до наступного запуску
    }
    private val paying = kotlinx.coroutines.sync.Mutex()
    internal suspend fun payStateNow() = paying.withLock { payAll() }
    /** Надіслати стан тим, кому не вдалося одразу: після появи мережі й на старті. */
    suspend fun payState() {
        if (!paying.tryLock()) return
        try { payAll() } finally { paying.unlock() }
    }
    private suspend fun payAll() {
        if (Repo.inDecoy) return
            val d = Repo.dao
            for ((gid, ks) in owedPrefs.all.keys.groupBy { it.substringBefore('|') }) {
                val c = d.chat(gid); val ids = ks.map { it.substringAfter('|') }
                if (d !== Repo.dao) return   // код під примусом посеред заходу: у порожній базі групи немає, і борг списався б
                val live = if (active(c)) ids.filter { u -> members(c!!).any { it.uid == u } } else emptyList()
                // кому конверт не склався (профіль не завантажився, ключ чекає згоди) — лишаються винні: раніше борг списувався всім
                val missed = if (live.isEmpty()) emptySet() else runCatching { fanout(gid, Repo.uuid(), stateJson(c!!), live) }.getOrNull() ?: continue
                owedPrefs.edit().apply { ks.forEach { if (it.substringAfter('|') !in missed) remove(it) } }.commit()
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
    /** Зміна, що має піти одним записом з останньою пачкою конвертів; [done] — справді пішла. */
    class Along(val put: (com.google.firebase.firestore.WriteBatch) -> Unit) { var done = false }

    /** Лише для наскрізних перевірок: цьому учасникові конверт «не складається». */
    @Volatile internal var testMiss: String? = null

    /** Вертає тих, кому конверт не склався: решта отримала. */
    suspend fun fanout(gid: String, docId: String, j: JSONObject, only: Collection<String>? = null, along: Along? = null): Set<String> {
        val me = Repo.uid ?: throw Repo.permanent("not signed in")
        val c = Repo.dao.chat(gid) ?: throw Repo.permanent("group $gid missing")
        val k = j.optString("k", "msg")
        if (!active(c) && !(k == "gop" && j.optString("op") in setOf("leave", "delete", "ask"))) throw Repo.permanent("not a member")
        j.put("_id", docId).put("_g", gid)
        val plain = j.toString().toByteArray()
        val targets = (only?.toList() ?: recipients(c)).filter { it != me }.distinct()
        val coll = Repo.chatRef(gid).collection("messages")
        // Учасник без ключів — пропускаємо (повторювати марно). А коли ключі не завантажились через зв'язок — решті надсилаємо,
        // а наприкінці кидаємо помилку, щоб спроба повторилась: інакше він мовчки лишився б без повідомлення назавжди.
        var lost: Exception? = null; val missed = HashSet<String>()
        // Мережа Dvoie: кожному учасникові свій конверт. Великі групи — ні: на кожного окрема копія, ефір не гумовий
        val mesh = ua.dvoie.chat.data.mesh.Mesh; val forMesh = mesh.on.value && k == "msg" && along == null && targets.size <= 30
        suspend fun offer(t: String, body: Map<String, Any>) = mesh.offerOwn(gid, mesh.groupId(docId, t), me, t, body, mesh.pair(me, t))
        suspend fun bodyFor(t: String): Map<String, Any>? = try { if (t == testMiss) throw java.io.IOException("test: no profile"); mesh.bodyFor(mesh.groupId(docId, t)) ?: Repo.signalBody(t, plain) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: com.google.firebase.firestore.FirebaseFirestoreException) { lost = e; null }
            catch (e: KeyChanged) { if (k == "msg") Trust.owe(docId, t); Trust.alert(gid, t); missed += t; null }
            catch (e: Exception) { if (k == "msg") Trust.owe(docId, t); Repo.logError("group-encrypt", e); missed += t; null }
        suspend fun offerAll(to: List<String>, ready: Map<String, Map<String, Any>> = emptyMap()) {
            var all = true
            for (t in to) { val b = ready[t] ?: bodyFor(t); if (b == null) { if (t !in missed) all = false } else if (!offer(t, b)) all = false }
            if (all && lost == null) mesh.whole(docId)
        }
        if (forMesh && (!Net.online.value || mesh.testNoServer)) offerAll(targets)
        if (mesh.testNoServer && k == "msg") throw java.net.SocketTimeoutException("test: no server")
        // Правила читають документ групи на кожен запис — пачками по 10, щоб не впертися в ліміт
        // ті, хто може повернути людину, дізнаються про «вийшов» разом із вилученням, а не раніше (склад понад 11 — кілька пачок)
        val boss = if (along == null) emptySet() else members(c).filter { it.isAdmin }.mapTo(HashSet()) { it.uid }
        val parts = targets.sortedBy { it in boss }.chunked(10)
        for ((nth, part) in parts.withIndex()) {
            val batch = Repo.fs.batch()
            var n = 0; val docs = ArrayList<com.google.firebase.firestore.DocumentReference>(); val bodies = HashMap<String, Map<String, Any>>()
            // мережа Dvoie могла вже понести конверт — тоді має піти той самий шифротекст, тож там лише по одному
            val quick = if (mesh.on.value || part.size < 2) emptyMap() else Repo.signalBodies(part.filter { it != testMiss }, plain)
            for (t in part) {
                val body = quick[t] ?: bodyFor(t) ?: continue
                docs += coll.document("$docId.$t"); bodies[t] = body
                batch.set(coll.document("$docId.$t"), mapOf("from" to me, "to" to t, "ts" to FieldValue.serverTimestamp()) + body)
                n++
            }
            if (n == 0) continue
            if (nth == parts.lastIndex) along?.put?.invoke(batch)
            try { Repo.ackOf("${docs[0].path}#$n", docs) { batch.commit() }; if (nth == parts.lastIndex) along?.done = true }
            catch (e: java.net.SocketTimeoutException) { if (forMesh) offerAll(parts.drop(nth).flatten(), bodies); throw e }   // і тим, до чиєї пачки черга не дійшла
            catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
                // Повтор після часткового збою: конверт комусь уже лежить (set на нього — update, правила забороняють).
                // Пишемо поштучно, пропускаючи наявні; справжня заборона (не учасник) — як і раніше, помилкою.
                for (t in part) {
                    val ref = coll.document("$docId.$t")
                    if (ref.get(com.google.firebase.firestore.Source.SERVER).await().exists()) continue
                    val body = bodyFor(t) ?: continue
                    try { kotlinx.coroutines.withTimeoutOrNull(20_000) { ref.set(mapOf("from" to me, "to" to t, "ts" to FieldValue.serverTimestamp()) + body).await(); true } ?: throw java.net.SocketTimeoutException("envelope") }   // мережа зникла саме тут — повторимо, а не висимо
                    catch (x: com.google.firebase.firestore.FirebaseFirestoreException) {
                        // Ця людина щойно вийшла, а до нас ще не дійшло: решті має піти все одно (раніше — «!» і мовчання для тих, хто після неї)
                        if (x.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw x
                        @Suppress("UNCHECKED_CAST") val now = Repo.chatRef(gid).get(com.google.firebase.firestore.Source.SERVER).await().get("members") as? List<String> ?: throw x
                        if (me !in now || t in now) throw x
                    }
                }
            }
        }
        if (mesh.on.value && k == "msg") targets.forEach { if (it !in missed) mesh.ownSent(mesh.groupId(docId, it)) }
        lost?.let { throw java.io.IOException("group keys: ${it.message}", it) }
        return missed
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

    internal suspend fun sys(gid: String, text: String) {
        Repo.dao.insert(Msg(Repo.uuid(), gid, false, "sys", text, Repo.stamp(gid), 1, seen = true))
    }

    /** Людина з новим ключем (перевстановила застосунок або була непідтверджена) складу груп не має — надсилаємо їй чинний, якщо я там адмін. */
    internal suspend fun resendState(uid: String) {
        val me = Repo.uid ?: return
        Repo.dao.chats().filter { it.isGroup && active(it) }.forEach { c ->
            val ms = members(c)
            if (ms.any { it.uid == uid } && ms.any { it.uid == me && it.isAdmin }) owe(c.chatId, listOf(uid))   // через борг: збій в одній групі не лишає без стану решти
        }
    }

    private suspend fun stateJson(c: Chat) = JSONObject().put("k", "gstate").put("title", c.peerName).put("ts", System.currentTimeMillis())
        .put("addAll", server[c.chatId]?.addAll ?: true)
        .put("ao", c.adminsOnly).put("ttl", ua.dvoie.chat.ui.ChatSafety.ttlOf(c.chatId))
        .apply { photoB64(c)?.let { put("photo", it) } }
        .apply { withFallback<JSONObject?>(null) { SharedWall.state(c.chatId) }?.let { put("wall", it) } }
        .put("m", JSONArray().apply { members(c).forEach { put(JSONObject().put("u", it.uid).put("r", it.role).apply { it.label?.let { l -> put("l", l) } }) } })

    /** Створити групу. Повертає id. */
    suspend fun create(title: String, people: List<Repo.Profile>): String {
        val me = Repo.uid ?: error("not signed in")
        val myP = Repo.me.value ?: Repo.fetchProfile(me)
        val gid = newId()
        val list = listOf(Member(me, myP?.name ?: "", myP?.username ?: "", myP?.photo, "owner")) + people.distinctBy { it.uid }.filter { it.uid != me }.take(MAX - 1).map { memberOf(it) }
        // Спершу — тут, і стан групи вже за нами в боргу. Навпаки було так: зв'язок обірвався після запису на сервер — у всіх з'являлась безіменна
        // «Група», а в того, хто її створив, не було нічого
        val others = list.map { it.uid }.filter { it != me }
        server[gid] = Server(list.map { it.uid }, listOf(me), me, true)
        val c = Chat(gid, "", title.trim().take(60), "", null, "", kind = 1, members = toJson(list), role = "owner")
        Repo.dao.upsertChat(c); owe(gid, others)
        try {
            Repo.fs.collection("groups").document(gid).set(mapOf(
                "members" to list.map { it.uid }, "admins" to listOf(me), "owner" to me, "addAll" to true,
                "ts" to FieldValue.serverTimestamp(),
            )).orLater(10_000)
        } catch (e: Exception) {   // сервер відмовив — групи немає ніде; загубилась лише відповідь — вона вже там, з усіма людьми
            if (!e.butDone { Repo.chatRef(gid).get(com.google.firebase.firestore.Source.SERVER).await().getString("owner") == me }) { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { server.remove(gid); Repo.dao.deleteChat(gid); owedPrefs.edit().apply { others.forEach { remove("$gid|$it") } }.commit() }
            throw e }
        }
        sys(gid, L("Ви створили групу «{0}»", c.peerName))
        warnOld(gid, people.filter { it.uid != me })
        Repo.scope.launch { payStateNow() }   // не чекаємо: без зв'язку це до хвилини, а група вже є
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
        Repo.chatRef(gid).update("members", FieldValue.arrayUnion(*ids.toTypedArray())).orLater()
        val next = edit(gid) { now -> members(now).let { ms -> now.copy(members = toJson(ms + fresh.filter { p -> ms.none { it.uid == p.uid } }.map { memberOf(it) })) } } ?: return
        server[gid]?.let { server[gid] = it.copy(members = (it.members + ids).distinct()) }
        sys(gid, L("Ви додали: {0}", fresh.joinToString { it.name }))
        warnOld(gid, fresh)
        cur.map { it.uid }.filter { it != me }.let { if (it.isNotEmpty()) Repo.lasting(gid, JSONObject().put("k", "gop").put("op", "add").put("uids", JSONArray(ids)), it) }
        owe(gid, ids); Repo.scope.launch { payStateNow() }
        releaseHeld(gid)   // додав я сам — те, що від цієї людини чекало на «додано», показуємо одразу
    }

    suspend fun remove(gid: String, uid: String) {
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val who = cur.firstOrNull { it.uid == uid } ?: return
        // Спершу повідомляємо (і вилученому — поки він ще в складі й правила дозволяють), потім прибираємо на сервері
        Repo.lasting(gid, JSONObject().put("k", "gop").put("op", "remove").put("uids", JSONArray(listOf(uid))), cur.map { it.uid }.filter { it != Repo.uid }, wait = 6_000)
        Repo.chatRef(gid).update(mapOf("members" to FieldValue.arrayRemove(uid), "admins" to FieldValue.arrayRemove(uid))).orLater()
        edit(gid) { now -> now.copy(members = toJson(members(now).filter { it.uid != uid })) }
        sys(gid, L("Ви вилучили: {0}", who.name))
    }

    suspend fun setAdmin(gid: String, uid: String, on: Boolean) {
        val c = Repo.dao.chat(gid) ?: return
        val cur = members(c)
        val who = cur.firstOrNull { it.uid == uid } ?: return
        if (who.role == "owner") return
        Repo.chatRef(gid).update("admins", if (on) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)).orLater()
        edit(gid) { now -> now.copy(members = toJson(members(now).map { if (it.uid == uid && it.role != "owner") it.copy(role = if (on) "admin" else "member") else it })) }
        sys(gid, if (on) L("{0} тепер адмін", who.name) else L("{0} більше не адмін", who.name))
        Repo.lasting(gid, JSONObject().put("k", "gop").put("op", if (on) "admin" else "unadmin").put("uids", JSONArray(listOf(uid))))
    }

    suspend fun rename(gid: String, title: String) {
        val t = title.trim().take(60).ifEmpty { return }
        edit(gid) { it.copy(realName = t) } ?: return
        sys(gid, L("Ви змінили назву на «{0}»", t))
        Repo.lasting(gid, JSONObject().put("k", "gmeta").put("title", t))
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
        Repo.lasting(gid, JSONObject().put("k", "gmeta").put("photo",
            bytes?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) } ?: ""))
    }

    /** «Писати можуть лише адміни» — ставить адмін; усі телефони самі не показують чужі повідомлення від не-адмінів.
     *  Сервер правило не бачить (конверти не мають типу — реакції й службове теж ішли б через ту саму колекцію), тож лише клієнти. */
    suspend fun setAdminsOnly(gid: String, on: Boolean) {
        val c = Repo.dao.chat(gid) ?: return
        if (!active(c) || !isAdmin(gid, Repo.uid ?: return) || c.adminsOnly == on) return
        edit(gid) { it.copy(adminsOnly = on) }
        sys(gid, if (on) L("Ви дозволили писати лише адмінам") else L("Ви дозволили писати всім"))
        Repo.lasting(gid, JSONObject().put("k", "gmeta").put("ao", on))
    }

    /** Автовидалення в групі (ті самі варіанти, що й в особистому чаті): повідомлення зникають у всіх через [ms] після надсилання. */
    suspend fun setTtl(gid: String, ms: Long) {
        val c = Repo.dao.chat(gid) ?: return
        if (!active(c) || !isAdmin(gid, Repo.uid ?: return) || ua.dvoie.chat.ui.ChatSafety.ttlOf(gid) == ms) return
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(gid, ms) }
        runCatching { Repo.purgeExpired() }
        sys(gid, ttlLine("", ms, true))
        Repo.lasting(gid, JSONObject().put("k", "gmeta").put("ttl", ms))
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
        Repo.lasting(gid, JSONObject().put("k", "gop").put("op", "label").put("l", l ?: ""))
    }

    suspend fun setAddAll(gid: String, on: Boolean) {
        Repo.chatRef(gid).update("addAll", on).orLater()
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
            @Suppress("UNCHECKED_CAST") kotlinx.coroutines.withTimeoutOrNull(6_000) { Repo.chatRef(gid).get().await().get("members") as? List<String> }
        }.getOrNull()
        val heirs = if (sv == null) rest else rest.filter { it.uid in sv }
        // Власник іде — передаємо групу найстаршому адміну, а якщо немає — першому учаснику
        if (mine?.role == "owner" && heirs.isNotEmpty()) {
            val heir = heirs.firstOrNull { it.isAdmin } ?: heirs.first()
            runCatching {
                Repo.chatRef(gid).update(mapOf("owner" to heir.uid, "admins" to FieldValue.arrayUnion(heir.uid))).orLater()
                fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "owner").put("uids", JSONArray(listOf(heir.uid))))
            }
        }
        // роль — до зміни на сервері: інакше слухач побачить, що нас немає, і напише «Вас вилучили». Процес уб'ють посередині — доведе [finishLeaving]
        leaving(gid, true)
        edit(gid) { it.copy(role = "left", addedBy = null) }
        // «Вийшов» і зміна складу — одним записом. Окремо було так: власник отримував «вийшов», одразу повертав людину, а тоді доходило
        // запізніле вилучення — у всіх вона в групі, а сама в себе — ні (знайшов «хаос», зерно 212250592)
        Reminders.prune(Repo.app, gid)   // спільні нагадування групи більше не для нас
        var sure = true
        try { sure = goOut(gid, me, alone = rest.isEmpty()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }   // обірвали — позначка «виходжу» лишається, доведе [finishLeaving]
        catch (e: Exception) {
            // групи вже немає або нас там уже немає — вийти локально однаково можна
            val gone = e is com.google.firebase.firestore.FirebaseFirestoreException &&
                e.code in setOf(com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
            if (!gone) { leaving(gid, false); edit(gid) { it.copy(role = c.role, addedBy = c.addedBy) }; throw e }
        }
        if (sure) leaving(gid, false)
        sys(gid, L("Ви вийшли з групи"))
    }

    /** true — сервер підтвердив; false — зв'язку немає, запис у черзі Firestore: піде сам, а [finishLeaving] перевірить. */
    private suspend fun goOut(gid: String, me: String, alone: Boolean): Boolean {
        val ref = Repo.chatRef(gid); val off = mapOf("members" to FieldValue.arrayRemove(me), "admins" to FieldValue.arrayRemove(me))
        if (alone) return runCatching { ref.delete().orLater() }.getOrDefault(true)
        val both = Along { it.update(ref, off) }
        runCatching { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "leave"), along = both) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        return both.done || ref.update(off).orLater()
    }

    private val leavingPrefs get() = Repo.app.getSharedPreferences("leaving", android.content.Context.MODE_PRIVATE)
    private fun leaving(gid: String, on: Boolean) { leavingPrefs.edit().apply { if (on) putBoolean(gid, true) else remove(gid) }.commit() }
    /** Застосунок закрили посеред виходу: тут людина вже вийшла, а на сервері ще в складі — і кнопки «Вийти» вже немає. Доводимо самі. */
    suspend fun finishLeaving() {
        val me = Repo.uid ?: return; if (Repo.inDecoy) return
        val d = Repo.dao
        for (gid in leavingPrefs.all.keys.toList()) {
            val c = d.chat(gid); if (d !== Repo.dao) return
            if (c?.role == "left") try { if (!goOut(gid, me, alone = members(c).none { it.uid != me })) continue } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND && e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) continue }
            leaving(gid, false)
        }
    }
    /** Повернулись у групу: файли, до яких без членства не пускав сервер, пробуємо завантажити знову. */
    private suspend fun revive(gid: String) = Repo.revive(gid, System.currentTimeMillis() - 14 * 86_400_000L)

    /** Видалити групу для всіх (лише власник). */
    suspend fun deleteForAll(gid: String) {
        val c = Repo.dao.chat(gid) ?: return
        runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000) { fanout(gid, Repo.uuid(), JSONObject().put("k", "gop").put("op", "delete")) } }
        edit(gid) { it.copy(role = "left") }
        try { Repo.chatRef(gid).delete().orLater() } catch (e: Exception) {
            // групи, якої вже немає, правила не показують нікому, навіть власникові: відмова на читання — теж «немає»
            val gone = e.butDone { try { !Repo.chatRef(gid).get(com.google.firebase.firestore.Source.SERVER).await().exists() } catch (x: Exception) { denied(x) || throw x } }
            if (!gone) { edit(gid) { it.copy(role = c.role) }; throw e }
        }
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
            val r = runCatching { Repo.applyHeld(gid, h.id, JSONObject(h.data), h.sender) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Repo.logError("held", it) }
            // не вийшло (скінчилось місце) — це останній примірник: лишаємо й пробуємо з наступним запуском чи зміною складу
            if (r.isSuccess || System.currentTimeMillis() - h.ts > 30 * 86_400_000L) Repo.dao.dropHeld(h.id)
        }
    }

    // ---------------- Службові повідомлення від інших ----------------

    /**
     * Власника не вилучає ніхто, крім нього самого, — як і в правилах сервера. Доти телефони вірили будь-якому адмінові: він «вилучав» власника, і в решти
     * повідомлення власника мовчки переставали з'являтись (24.12.2026). Свідок — сервер ([owner]): власність там передає лише сам власник.
     */
    internal fun removable(cur: List<Member>, uids: List<String>, from: String, owner: String?): List<String> =
        uids.filter { u -> u == from || cur.none { it.uid == u && it.role == "owner" } || owner != null && owner != u }
    /** Повний стан від адміна не змінює власника, якщо сервер каже, що той самий, або нічого не каже ([owner] == null): передачу принесе ще й сам власник. */
    internal fun keepOwner(cur: List<Member>, next: List<Member>, by: String?, owner: String?): List<Member> {
        val o = cur.firstOrNull { it.role == "owner" } ?: return next
        if (by == "owner" || owner != null && owner != o.uid) return next
        return (if (next.any { it.uid == o.uid }) next else next + o).map { if (it.uid == o.uid) it.copy(role = "owner") else if (it.role == "owner") it.copy(role = "admin") else it }
    }

    /** Хто власник за сервером. У фоні слухачів немає й склад стерто ([forgetServer]) — питаємо: інакше захист діяв би лише при відкритому застосунку. */
    private suspend fun ownerNow(gid: String): String? = server[gid]?.owner ?: runCatching {
        kotlinx.coroutines.withTimeoutOrNull(5_000) { Repo.chatRef(gid).get(com.google.firebase.firestore.Source.SERVER).await().getString("owner") }
    }.getOrNull()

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
        // Учасник не отримав стану групи (обірвався зв'язок у того, хто додавав) — адмін дає ще раз. Лише тому, хто справді в перевіреному складі
        if (k == "gop" && j.optString("op") == "ask") {
            if (sender != null && active(c) && cur.firstOrNull { it.uid == me }?.isAdmin == true) Repo.scope.launch { giveState(gid, listOf(from)) }
            return
        }
        if (k != "gstate" && cur.isEmpty()) { pending.getOrPut(gid) { mutableListOf() }.add(Triple(from, k, j)); return }
        when (k) {
            "gstate" -> {
                // Повний стан приймаємо від адміна, а якщо ми щойно в групі (стану ще немає) — від того, хто додав
                val bootstrap = cur.isEmpty() || cur.none { it.uid == me }
                if (!byAdmin && !bootstrap) return
                if (bootstrap && server[gid]?.members?.contains(from) == false) return
                val arr = j.optJSONArray("m") ?: return
                // профілі — водночас: по одному в групі на пів сотні людей назва й склад з'являлись через пів хвилини
                val need = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("u")?.ifEmpty { null } }.filter { u -> cur.firstOrNull { it.uid == u }?.name.isNullOrEmpty() }.distinct().take(MAX)
                val seen = kotlinx.coroutines.coroutineScope { need.map { u -> async { u to runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000) { Repo.fetchProfile(u) } }.getOrNull() } }.associate { it.await() } }
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val u = o.optString("u").ifEmpty { return@mapNotNull null }
                    val old = cur.firstOrNull { it.uid == u }
                    val p = seen[u]
                    Member(u, p?.name ?: old?.name ?: "", p?.username ?: old?.username ?: "", p?.photo ?: old?.photo,
                        o.optString("r", "member"), o.optString("l").ifEmpty { null })
                }.take(MAX).let { l ->
                    val was = cur.firstOrNull { it.role == "owner" }?.uid
                    if (bootstrap || was == null || sender?.role == "owner" || l.filter { it.role == "owner" }.map { it.uid } == listOf(was)) l else keepOwner(cur, l, sender?.role, ownerNow(gid))
                }
                if (list.none { it.uid == me }) return
                val myRole = list.first { it.uid == me }.role
                // Додав незнайомий (немає особистого чату) — показуємо вибір «Залишитися / Вийти»
                // чат, створений лише щоб підтвердити ключ (самі службові рядки), — ще не знайомство
                val stranger = bootstrap && Repo.chatIdWith(from).let { id -> Repo.dao.chat(id) == null || Repo.dao.lastIn(id, 5).let { ms -> ms.isNotEmpty() && ms.all { it.type == "sys" } } }
                val photo = j.optString("photo").takeIf { it.isNotEmpty() }?.let { decodePhoto(it) }?.let { savePhoto(gid, it) }
                Repo.dao.editChat(gid) { it.copy(realName = j.optString("title").ifEmpty { it.peerName }.take(60), members = toJson(list),
                    role = myRole, addedBy = if (stranger) from else it.addedBy, peerPhoto = photo ?: it.peerPhoto,
                    adminsOnly = if (j.has("ao")) j.optBoolean("ao") else it.adminsOnly) }
                if (!active(c)) { leaving(gid, false); revive(gid) }
                if (j.has("ttl")) {
                    val ms = j.optLong("ttl", 0L).coerceAtLeast(0L)
                    if (ua.dvoie.chat.ui.ChatSafety.ttlOf(gid) != ms) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(gid, ms) }
                        runCatching { Repo.purgeExpired() }
                    }
                }
                j.optJSONObject("wall")?.let { SharedWall.on(gid, from, "", it, quiet = true) }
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
                    Repo.dao.editChat(gid) { it.copy(realName = t) }
                    sys(gid, L("{0} змінив(-ла) назву на «{1}»", nameOf(from), t))
                }
                if (j.has("photo") && byAdmin) {
                    val raw = j.optString("photo")
                    val bytes = if (raw.isEmpty()) null else decodePhoto(raw) ?: return
                    val path = savePhoto(gid, bytes)
                    Repo.dao.editChat(gid) { it.copy(peerPhoto = path) }
                    sys(gid, if (bytes == null) L("{0} прибрав(-ла) фото групи", nameOf(from)) else L("{0} змінив(-ла) фото групи", nameOf(from)))
                }
                if (j.has("ao") && byAdmin) {
                    val on = j.optBoolean("ao")
                    val cc = Repo.dao.chat(gid) ?: c
                    if (cc.adminsOnly != on) {
                        Repo.dao.editChat(gid) { it.copy(adminsOnly = on) }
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
                if (byAdmin) j.optJSONObject("wall")?.let { SharedWall.on(gid, from, nameOf(from), it) }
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
                        Repo.dao.editChat(gid) { it.copy(members = toJson(cur + added)) }
                        _ghosts.update { it - gid }
                        sys(gid, L("{0} додав(-ла): {1}", nameOf(from), added.joinToString { it.name.ifEmpty { it.username } }))
                    }
                    "remove" -> {
                        if (!byAdmin) return
                        val risky = cur.any { it.role == "owner" && it.uid != from && it.uid in uids }
                        val out = removable(cur, uids, from, if (risky) ownerNow(gid) else null); if (out.isEmpty()) return
                        if (me in out) {
                            Repo.dao.editChat(gid) { x -> x.copy(role = "removed", members = toJson(cur.filter { it.uid != me })) }
                            ua.dvoie.chat.push.Notifier.cancel(Repo.app, gid)
                            sys(gid, L("{0} вилучив(-ла) вас із групи", nameOf(from)))
                        } else {
                            Repo.dao.editChat(gid) { x -> x.copy(members = toJson(cur.filter { it.uid !in out })) }
                            sys(gid, L("{0} вилучив(-ла): {1}", nameOf(from), out.joinToString { nameOf(it) }))
                        }
                    }
                    "leave" -> if (sender != null) {
                        if (sender.role == "owner") goneOwner[gid] = from
                        Repo.dao.editChat(gid) { x -> x.copy(members = toJson(cur.filter { it.uid != from })) }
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
                        Repo.dao.editChat(gid) { it.copy(members = toJson(next), role = if (it.role in setOf("left", "removed")) it.role else mine ?: it.role) }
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
                        Repo.dao.editChat(gid) { x -> x.copy(members = toJson(cur.map { if (it.uid == from) it.copy(label = l) else it })) }
                    }
                    "delete" -> if (sender?.role == "owner") {
                        Repo.dao.editChat(gid) { x -> x.copy(role = "removed", members = toJson(cur.filter { it.uid != me })) }
                        ua.dvoie.chat.push.Notifier.cancel(Repo.app, gid)
                        sys(gid, L("{0} видалив(-ла) групу", nameOf(from)))
                    }
                }
            }
        }
        Log.d(TAG, "control $k in $gid")
    }
}
