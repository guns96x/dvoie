package ua.dvoie.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.File
import ua.dvoie.chat.L

/**
 * Наскрізні сценарії для локального сервера (docs/TESTING.md). Лише debug.
 * Сценарій — files/e2e.txt (рядок = команда), результат — files/e2e.out і logcat «E2E».
 * Ціль: ім'я користувача (особистий чат) або g:<назва групи>.
 */
object E2E {
    private val out = StringBuilder()
    private var fails = 0

    private var outFile: File? = null
    private fun log(s: String) { Log.i("E2E", s); out.append(s).append('\n'); outFile?.writeText(out.toString()) }
    private fun ok(cond: Boolean, what: String) { if (!cond) fails++; log((if (cond) "OK   " else "FAIL ") + what) }

    suspend fun run(ctx: Context) {
        began = System.currentTimeMillis()
        out.clear(); fails = 0
        outFile = File(ctx.filesDir, "e2e.out")
        val f = File(ctx.filesDir, "e2e.txt")
        val lines = f.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        Repo.startSync()   // служба працює без екрана, а живі слухачі сам застосунок вмикає лише на екрані
        Repo.refreshMe()
        log("== @${Repo.me.value?.username ?: Repo.uid} : ${lines.size} команд")
        for (l in lines) {
            // «!команда» — має не вдатися (правила сервера мають відмовити)
            if (l.startsWith("!")) {
                val r = runCatching { step(ctx, l.drop(1)) }
                ok(r.isFailure, "відмовлено: ${l.drop(1)}" + (r.exceptionOrNull()?.let { " (${it.javaClass.simpleName})" } ?: " — а мало б!"))
                continue
            }
            val r = runCatching { step(ctx, l) }
            r.exceptionOrNull()?.let { fails++; log("FAIL $l → $it") }
        }
        log("== кінець, помилок: $fails")
        File(ctx.filesDir, "e2e.out").writeText(out.toString())
    }

    private suspend fun chatOf(t: String): String {
        if (t.startsWith("g:")) {
            val title = t.removePrefix("g:")
            var id: String? = null
            waitFor { id = Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == title }?.chatId; id != null }
            return id ?: error("немає групи $title")
        }
        // чат уже є на телефоні — без пошуку на сервері: так сценарій працює й без мережі
        Repo.dao.chats().firstOrNull { !it.isGroup && it.peerName.equals(t, true) }?.let { return it.chatId }
        val p = Repo.search(t).firstOrNull { it.username.equals(t, true) } ?: error("немає користувача $t")
        return Repo.openChatWith(p)
    }

    private val sentOnce = HashMap<String, String>()
    private val boxes = HashMap<String, String>()
    private fun evil(uid: String, field: String, v: org.json.JSONObject) {
        val r = radioReq("PATCH", "http://10.0.2.2:${DvoieApp.emuDb}/v1/projects/dvoie-chat-1611/databases/(default)/documents/users/$uid?updateMask.fieldPaths=$field",
            org.json.JSONObject().put("fields", org.json.JSONObject().put(field, v)).toString())
        check("\"error\"" !in r) { r.take(200) }
    }

    private suspend fun profile(u: String) = Repo.search(u).firstOrNull { it.username.equals(u, true) } ?: error("немає користувача $u")

    private suspend fun find(chatId: String, text: String, mine: Boolean? = null): Msg? =
        Repo.dao.lastIn(chatId, 200).firstOrNull { it.text == text && (mine == null || it.fromMe == mine) }

    /** Чекати, поки умова стане true (за замовчуванням до 60 с). */
    /** Поточні нотатки чату (один знімок слухача). */
    private suspend fun notesOf(c: String): List<ua.dvoie.chat.data.Shared.Item> {
        val d = kotlinx.coroutines.CompletableDeferred<Unit>(); var last = emptyList<ua.dvoie.chat.data.Shared.Item>()
        val reg = ua.dvoie.chat.data.Shared.listenNotes(c) { last = it; d.complete(Unit) }
        // перший знімок буває з кешу (порожній, якщо спитали раніше, ніж записали) — даємо серверу відповісти, як в екрані, де слухач живе
        return try { withTimeoutOrNull(15_000) { d.await(); delay(800) }; last } finally { reg.remove() }
    }
    private suspend fun wishesOf(c: String): List<ua.dvoie.chat.data.Shared.Wish> {
        val d = kotlinx.coroutines.CompletableDeferred<Unit>(); var last = emptyList<ua.dvoie.chat.data.Shared.Wish>()
        val reg = ua.dvoie.chat.data.Shared.listenWishes(c) { last = it; d.complete(Unit) }
        // перший знімок буває з кешу (порожній, якщо спитали раніше, ніж записали) — даємо серверу відповісти, як в екрані, де слухач живе
        return try { withTimeoutOrNull(15_000) { d.await(); delay(800) }; last } finally { reg.remove() }
    }
    /** Запис має бути відхилений правилами сервера (PERMISSION_DENIED). */
    private suspend fun denied(what: String, f: suspend () -> Unit) {
        val e = runCatching { withTimeoutOrNull(20_000) { f() } ?: error("таймаут") }.exceptionOrNull()
        ok((e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
            "сервер відхилив: $what (${e?.let { it.javaClass.simpleName + " " + it.message?.take(60) } ?: "записалось!"})")
    }

    // ---- «ефір» мережі Dvoie для перевірок: документи _radio на локальному Firestore, REST «Bearer owner» (обходить правила, лише емулятор) ----
    private val radio = "http://10.0.2.2:${DvoieApp.emuDb}/v1/projects/dvoie-chat-1611/databases/(default)/documents/_radio"
    private fun radioReq(method: String, url: String, body: String? = null): String = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.requestMethod = method; c.setRequestProperty("Authorization", "Bearer owner")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
    }
    private fun radioPut(id: String, j: String) {
        radioReq("PATCH", "$radio/${java.net.URLEncoder.encode(id, "UTF-8")}",
            org.json.JSONObject().put("fields", org.json.JSONObject().put("j", org.json.JSONObject().put("stringValue", j))).toString())
    }
    private fun radioClear() {
        val docs = org.json.JSONObject(radioReq("GET", "$radio?pageSize=500").ifEmpty { "{}" }).optJSONArray("documents") ?: return
        for (n in 0 until docs.length()) radioReq("DELETE", "http://10.0.2.2:${DvoieApp.emuDb}/v1/" + docs.getJSONObject(n).getString("name"))
    }
    private suspend fun radioPull() {
        val docs = org.json.JSONObject(radioReq("GET", "$radio?pageSize=500").ifEmpty { "{}" }).optJSONArray("documents") ?: return
        for (n in 0 until docs.length()) {
            val j = org.json.JSONObject(docs.getJSONObject(n).getJSONObject("fields").getJSONObject("j").getString("stringValue"))
            if (j.has("acks")) ua.dvoie.chat.data.mesh.Mesh.onAcks(j.getJSONArray("acks"))
            else ua.dvoie.chat.data.mesh.Mesh.receive(j)
        }
    }

    /** Початок прогону: чат той самий, а повідомлення попередніх прогонів рахувати не треба. */
    @Volatile private var began = 0L

    private suspend fun waitFor(sec: Int = 60, f: suspend () -> Boolean): Boolean =
        withTimeoutOrNull(sec * 1000L) { while (!f()) delay(500); true } ?: false

    private fun msgLine(m: Msg) = buildString {
        append(if (m.fromMe) "  → " else "  ← ")
        append("[${m.type}] ").append(m.text ?: "")
        append(" st=").append(m.status)
        m.sender?.let { append(" from=").append(it.take(6)) }
        if (m.edited) append(" (ред.)")
        if (m.deleted) append(" (вид.)")
        if (m.fwd) append(" (перес.)")
        m.reactionMine?.let { append(" мояР=").append(it) }
        m.reactionPeer?.let { append(" їхР=").append(it) }
        m.rx?.let { append(" rx=").append(it) }
        m.replyTo?.let { append(" reply=").append(it.take(6)) }
        if (m.localPath != null) append(" файл=").append(File(m.localPath!!).let { if (it.exists()) it.length() else -1 })
    }

    /** Команди про ключі; окремо від [step] — той уже на межі розміру методу JVM. false — команда не звідси. */
    /** Окремо від [step] з тієї ж причини, що й [keyStep]: порядок і цілість груп, «надгробки», утримане, другий телефон. */
    private suspend fun stateStep(l: String): Boolean {
        val a = l.split(' ')
        val rest = { i: Int -> a.drop(i).joinToString(" ") }
        when (a[0]) {
            "bgstart" -> { Repo.app.getSharedPreferences("app", 0).edit().remove("keys_day").commit(); Repo.pauseSync(); Repo.stopSync(); Repo.startBackground(); delay(8000); log("     процес у фоні") }
            "expectdisplaced" -> ok(Repo.app.getSharedPreferences("app", 0).getBoolean("displaced", false) == (a[1] == "on"), "акаунт на іншому телефоні: ${a[1]}")
            "tombtest" -> {   // «видалити для обох» раніше за повідомлення: особисто, у групі, і чуже видалення не глушить
                val g = ua.dvoie.chat.data.Groups; val me = Repo.uid!!; val gid = "gtomb${System.nanoTime()}"
                Repo.dao.upsertChat(ua.dvoie.chat.data.Chat(gid, "", "Надгробок", "", null, "", kind = 1, role = "member",
                    members = g.toJson(listOf(ua.dvoie.chat.data.Groups.Member(me), ua.dvoie.chat.data.Groups.Member("ax"), ua.dvoie.chat.data.Groups.Member("bx")))))
                val c = chatOf(a[1]); val peer = Repo.dao.chat(c)!!.peerUid
                fun m(t: String) = org.json.JSONObject().put("k", "msg").put("t", "text").put("x", t).put("ts", System.currentTimeMillis())
                fun d(id: String) = org.json.JSONObject().put("k", "del").put("target", id)
                val i = List(3) { Repo.uuid() }
                Repo.applyHeld(c, Repo.uuid(), d(i[0]), peer); Repo.applyHeld(c, i[0], m("Особисте"), peer)
                ok(Repo.dao.msg(i[0])?.deleted == true && find(c, "Особисте", false) == null, "особисте не з'явилось")
                Repo.applyHeld(gid, Repo.uuid(), d(i[1]), "ax"); Repo.applyHeld(gid, i[1], m("Своє"), "ax")
                ok(Repo.dao.msg(i[1])?.deleted == true, "групове не з'явилось")
                Repo.applyHeld(gid, Repo.uuid(), d(i[2]), "bx"); Repo.applyHeld(gid, i[2], m("Чуже"), "ax")
                ok(Repo.dao.msg(i[2])?.let { !it.deleted && it.text == "Чуже" } == true, "чуже видалення не глушить")
                Repo.dao.deleteChat(gid)
            }
            "heldput" -> {   // новачок пише в групу раніше, ніж до нас дійшло «додано»; далі застосунок убивають
                val g = ua.dvoie.chat.data.Groups; val me = Repo.uid!!; val gid = "gheld" + a[1]
                Repo.dao.upsertChat(ua.dvoie.chat.data.Chat(gid, "", "Утримане", "", null, "", kind = 1, role = "member",
                    members = g.toJson(listOf(ua.dvoie.chat.data.Groups.Member(me), ua.dvoie.chat.data.Groups.Member("ax", role = "owner")))))
                Repo.applyHeld(gid, "held1_" + a[1], org.json.JSONObject().put("k", "msg").put("t", "text").put("x", "Від новачка").put("ts", System.currentTimeMillis()), "newbie")
                ok(Repo.dao.heldCount(gid) == 1 && find(gid, "Від новачка", false) == null, "утримано й не показано")
            }
            "heldget" -> {
                val gid = "gheld" + a[1]
                ok(Repo.dao.heldCount(gid) == 1, "утримане пережило перезапуск")
                ua.dvoie.chat.data.Groups.onControl(gid, "ax", "gop", org.json.JSONObject().put("k", "gop").put("op", "add").put("uids", org.json.JSONArray(listOf("newbie"))))
                ok(Repo.dao.msg("held1_" + a[1])?.let { it.text == "Від новачка" && it.sender == "newbie" && !it.deleted } == true && Repo.dao.heldCount(gid) == 0, "після «додано» показано раз і забуто")
                Repo.dao.deleteChat(gid)
            }
            "oncecap" -> {   // режим вимкнули, поки фото готується: усе має лишитись одноразовим
                val c = chatOf(a[1]); val u = android.net.Uri.fromFile(File(Repo.app.cacheDir, "cap.jpg").also { f ->
                    f.outputStream().use { android.graphics.Bitmap.createBitmap(2400, 1800, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } })
                val t0 = System.currentTimeMillis()
                Repo.setOnce(c, true); val job = Repo.sendAlbum(c, listOf(u, u, u), null); Repo.setOnce(c, false); job.join()
                val sent = Repo.dao.lastIn(c, 30).filter { it.fromMe && it.ts >= t0 && it.type == "image" }
                ok(sent.size == 3 && sent.all { it.once }, "альбом одноразовий увесь (${sent.count { it.once }} із ${sent.size})")
            }
            "delcrash" -> {   // «видалити» прийшло, конверт прибрано, а процес убили посеред «пилу»
                val c = chatOf(a[1]); val peer = Repo.dao.chat(c)!!.peerUid; val id = Repo.uuid(); Repo.app.getSharedPreferences("e2e", 0).edit().putString("crash", id).commit()
                Repo.dao.insert(ua.dvoie.chat.data.Msg(id, c, false, "text", "Має зникнути", System.currentTimeMillis(), 1))
                Repo.applyHeld(c, Repo.uuid(), org.json.JSONObject().put("k", "del").put("target", id), peer)
                ok(Repo.dao.msg(id)?.deleted == false, "пил ще сиплеться"); log("== кінець, помилок: 0"); delay(150)
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            "decryptcrash" -> {   // вбивство рівно між розшифруванням (ключ Signal зсунуто) і записом повідомлення в базу
                val c = chatOf(a[1]); val me = Repo.uid!!; var d: com.google.firebase.firestore.DocumentSnapshot? = null
                ok(waitFor { d = Repo.chatRef(c).collection("messages").whereEqualTo("to", me).get(com.google.firebase.firestore.Source.SERVER).await().documents.firstOrNull(); d != null }, "конверт на сервері")
                val e = d!!; val from = e.getString("from")!!
                ua.dvoie.chat.signal.Sig.decrypt(from, e.getLong("st")!!.toInt(), ua.dvoie.chat.crypto.Crypto.b64d(e.getString("ct")!!)) {
                    Repo.dao.journal(ua.dvoie.chat.data.Held(e.id, ua.dvoie.chat.data.Held.IN, from, System.currentTimeMillis(), String(it))) }
                log("== кінець, помилок: $fails"); delay(150); android.os.Process.killProcess(android.os.Process.myPid())
            }
            "expectcrashed" -> ok(waitFor(15) { Repo.dao.msg(Repo.app.getSharedPreferences("e2e", 0).getString("crash", "")!!)?.let { it.deleted && it.text == null } == true }, "видалення пережило смерть процесу")
            "healtest" -> {   // файл на телефоні, а запис про це загублено; на сервері його вже немає
                val c = chatOf(a[1]); val id = Repo.uuid(); val f = File(ua.dvoie.chat.media.Media.dir(Repo.app), "$id.jpg").apply { writeBytes(ByteArray(2000) { 7 }) }
                Repo.dao.insert(ua.dvoie.chat.data.Msg(id, c, false, "image", null, System.currentTimeMillis(), 1, mime = "image/jpeg", remotePath = "media/$c/nema_$id", mediaKey = ua.dvoie.chat.crypto.Crypto.b64e(ByteArray(32)), dl = 1, fileSize = 2000))
                Repo.downloadPending()
                ok(Repo.dao.msg(id)?.let { it.localPath == f.path && it.dl == 0 } == true && id !in Repo.lostMedia.value, "наявний файл повернуто, а не «втрачено»"); Repo.dao.forget(id); f.delete()
            }
            "chaos" -> Chaos.run(Repo.app, a, chatOf(a[3]), ::log)
            "sharelive" -> { Repo.startLive(chatOf(a[1]), a[2].toInt()); log("     наживо ${a[2]} хв") }
            "expectsharing" -> ok(waitFor(a.getOrNull(2)?.toInt() ?: 10) { Repo.myLive.value.values.any { it > 0 } == (a[1] == "on") }, "ділюся наживо: ${a[1]}")
            "expectnocall" -> { var rang = false; repeat(20) { if (ua.dvoie.chat.call.CallManager.incoming.value != null) rang = true; delay(300) }; ok(!rang, "скасований дзвінок не дзвонив") }
            "ghostcall" -> {   // «поклав слухавку» обробилось раніше за сам дзвінок
                val cm = ua.dvoie.chat.call.CallManager; val c = chatOf(a[1]); val peer = Repo.dao.chat(c)!!.peerUid
                val m = cm.javaClass.declaredMethods.first { it.name.startsWith("dispatch") }.apply { isAccessible = true }
                suspend fun d(k: String) = withContext(Dispatchers.Main) { kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn<Any?> { co -> m.invoke(cm, c, peer, k, "ghost1", false, System.currentTimeMillis(), org.json.JSONObject().put("sdp", "x"), co) } }
                d("hangup"); d("offer")
                ok(cm.incoming.value == null, "скасований дзвінок не дзвонить")
            }
            "losekey" -> {   // дані перенесли кабелем: файли є, ключа Keystore немає
                java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("dvoie_master"); log("     ключ стерто"); log("== кінець, помилок: 0"); delay(150)
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            "expectkeyok" -> { val r = runCatching { Repo.ensureKeyPublished() }; delay(1500)
                ok(r.isSuccess && Repo.fetchProfile(Repo.uid!!, server = true)?.key == ua.dvoie.chat.crypto.Crypto.publicKeyB64(), "новий ключ створено й опубліковано (${r.exceptionOrNull()?.javaClass?.simpleName})") }
            "backuptwice" -> {   // відновлення обірвалось до файлів: повторне повертає вкладення
                val c = chatOf(a[1]); val id = Repo.uuid(); val f = File(ua.dvoie.chat.media.Media.dir(Repo.app), "$id.jpg").apply { writeBytes(ByteArray(5000) { 3 }) }
                Repo.dao.insert(ua.dvoie.chat.data.Msg(id, c, false, "image", null, System.currentTimeMillis(), 1, mime = "image/jpeg", localPath = f.path, fileSize = 5000))
                val b = File(Repo.app.cacheDir, "e2e.dvb"); ua.dvoie.chat.data.Backup.exportFile(Repo.app, b, "пароль-1234", true)
                f.writeBytes(ByteArray(100)); Repo.dao.update(Repo.dao.msg(id)!!.copy(localPath = null, dl = 3))   // «розпаковано» лише початок
                ua.dvoie.chat.data.Backup.restore(Repo.app, b.inputStream(), "пароль-1234")
                val partial = f.length() == 5000L
                f.delete(); Repo.dao.setDl(id, 3); ua.dvoie.chat.data.Backup.restore(Repo.app, b.inputStream(), "пароль-1234")
                ok(partial && f.length() == 5000L && Repo.dao.msg(id)?.let { it.dl == 0 && it.localPath == f.path } == true, "вкладення повернуто (обірване: $partial, відсутнє: ${f.length()})"); Repo.dao.forget(id); f.delete(); b.delete()
            }
            "mynote" -> { ua.dvoie.chat.data.Notes.save(null, "reminder", org.json.JSONObject().put("text", rest(1)).put("at", System.currentTimeMillis() + 3_600_000)); log("     mynote") }
            "expectnotes" -> { delay(1500); val n = Repo.dao.notes(Repo.uid!!).size; val r = Repo.app.getSharedPreferences("reminders", 0).all.size; ok(n == a[1].toInt() && r == n, "моїх нотаток і нагадувань ${a[1]} (є $n і $r)") }
            "signout" -> { Repo.signOut(); log("     вийшли") }
            "opstorm" -> {   // opstorm <n> — n груп: «ви власник», «власниця вийшла» й чужа мітка надходять разом, а далі — у зворотному порядку
                val g = ua.dvoie.chat.data.Groups; val me = Repo.uid!!; val n = a[1].toInt()
                fun op(o: String, f: org.json.JSONObject.() -> Unit = {}) = org.json.JSONObject().put("k", "gop").put("op", o).apply(f)
                var bad = 0
                for (i in 0 until 2 * n) {
                    val gid = "gstorm${System.nanoTime()}"
                    Repo.dao.upsertChat(ua.dvoie.chat.data.Chat(gid, "", "Шторм", "", null, "", kind = 1, role = "admin",
                        members = g.toJson(listOf(ua.dvoie.chat.data.Groups.Member(me, "Я", role = "admin"), ua.dvoie.chat.data.Groups.Member("x_owner", "Власниця", role = "owner"), ua.dvoie.chat.data.Groups.Member("y", "Третій")))))
                    val ops = listOf<suspend () -> Unit>(
                        { g.onControl(gid, "x_owner", "gop", op("owner") { put("uids", org.json.JSONArray(listOf(me))) }) },
                        { g.onControl(gid, "x_owner", "gop", op("leave")) },
                        { g.onControl(gid, "y", "gop", op("label") { put("l", "Мітка") }) })
                    if (i < n) kotlinx.coroutines.coroutineScope { ops.forEach { o -> this.launch(Dispatchers.IO) { o() } } } else ops.reversed().forEach { it() }
                    val c = Repo.dao.chat(gid)!!; val ms = g.members(c)
                    if (c.role != "owner" || ms.size != 2 || ms.first { it.uid == me }.role != "owner" || ms.first { it.uid == "y" }.label != "Мітка") bad++
                    Repo.dao.deleteChat(gid)
                }
                ok(bad == 0, "склад груп після одночасних змін цілий (зіпсовано $bad із ${2 * n})")
            }
            else -> return false
        }
        return true
    }

    private suspend fun keyStep(l: String): Boolean {
        val a = l.split(' ')
        val rest = { i: Int -> a.drop(i).joinToString(" ") }
        when (a[0]) {
            // ---- зловмисний сервер: міняє чужий профіль у базі напряму (обходить правила, лише емулятор) ----
            "evilid" -> {   // evilid <user> — підсунути інший ключ особи Signal
                val p = profile(a[1])
                val b = ua.dvoie.chat.signal.SignalEngine(ua.dvoie.chat.signal.Store(ua.dvoie.chat.signal.StoreData.create()) {}).bundle().toMap()
                val f = org.json.JSONObject(); b.forEach { (k, v) -> f.put(k, if (v is Number) org.json.JSONObject().put("integerValue", v.toString()) else org.json.JSONObject().put("stringValue", v)) }
                evil(p.uid, "sig", org.json.JSONObject().put("mapValue", org.json.JSONObject().put("fields", f))); log("     evilid ${a[1]}")
            }
            "evilbox" -> {   // evilbox <user> — підмінити ключ дзвінків і геопозиції
                evil(profile(a[1]).uid, "key", org.json.JSONObject().put("stringValue", ua.dvoie.chat.crypto.Crypto.b64e(ua.dvoie.chat.crypto.Crypto.random(32)))); log("     evilbox ${a[1]}")
            }
            "expectkeychanged" -> { val c = chatOf(a[1]); ok(waitFor { Repo.dao.chat(c)?.let { it.keyChanged && !it.verified } == true }, "зміну ключа ${a[1]} помічено, «перевірено» знято") }
            "expectblocked" -> { val u = profile(a[1]).uid; ok(waitFor { ua.dvoie.chat.data.Trust.blocked(u) } == (a[2] == "on"), "надсилання до ${a[1]} зупинено: ${a[2]}") }
            "expectunblocked" -> { val u = profile(a[1]).uid; ok(waitFor { !ua.dvoie.chat.data.Trust.blocked(u) }, "до ${a[1]} знову можна надсилати") }
            "expectstuck" -> { val c = chatOf(a[1]); val t = rest(2); delay(8000); ok(find(c, t, true)?.status == 0, "не пішло до ${a[1]}: $t (є ${find(c, t, true)?.status})") }
            "expectcovered" -> { val u = profile(a[1]).uid; ok(waitFor { ua.dvoie.chat.signal.Sig.boxSigned(u) }, "ключ дзвінків ${a[1]} підписано") }
            "keepkey" -> { boxes[a[1]] = Repo.dao.chat(chatOf(a[1]))!!.peerKey; log("     keepkey") }
            "expectsamekey" -> { delay(3000); ok(Repo.dao.chat(chatOf(a[1]))!!.peerKey == boxes[a[1]], "ключ дзвінків ${a[1]} не підмінено") }
            "verify" -> { ok(Repo.setVerified(chatOf(a[1])), "звірено ${a[1]}") }
            "accept" -> {   // accept <user> — людина натиснула «довіряю новому ключу»
                val u = profile(a[1]).uid; ok(waitFor { ua.dvoie.chat.data.Trust.blocked(u) }, "новий ключ ${a[1]} чекає рішення")
                ok(ua.dvoie.chat.data.Trust.accept(u, ua.dvoie.chat.signal.Sig.pending(u)), "ключ ${a[1]} підтверджено")
            }
            "expectonly" -> { val c = chatOf(a[1]); delay(3000); val n = Repo.dao.lastIn(c, 200).count { it.text == rest(2) && !it.fromMe }; ok(n == 1, "рівно одне «${rest(2)}» у ${a[1]} (є $n)") }
            "expectlast" -> { val c = chatOf(a[1]); val since = System.currentTimeMillis() - 180_000   // рівно одне нове, що так починається
                suspend fun n() = Repo.dao.lastIn(c, 50).count { !it.fromMe && it.ts > since && it.text?.startsWith(rest(2)) == true }
                waitFor(40) { n() > 0 }; delay(2000); ok(n() == 1, "рівно одне «${rest(2)}…» (є ${n()})") }
            "republish" -> { Repo.ensureKeyPublished(); log("     republish") }
            else -> return false
        }
        return true
    }

    private suspend fun step(ctx: Context, l: String) {
        if (keyStep(l) || stateStep(l)) return
        val a = l.split(' ')
        val rest = { i: Int -> a.drop(i).joinToString(" ") }
        when (a[0]) {
            "sleep" -> delay(a[1].toLong() * 1000)
            // «оглухнути» — живих слухачів немає, як коли система приспала застосунок, а пуш не дійшов; inbox — страховка (InboxWorker)
            "deaf" -> {   // і токен прибрати: локальний сервер шле справжні пуші Google
                Repo.fs.collection("users").document(Repo.uid!!).collection("private").document("fcm").update("tokens", emptyList<String>()).await()
                Repo.stopSync(); log("     слухачі й пуші вимкнено")
            }
            // згорнутий застосунок: слухачі вимкнено, повідомлення приносить лише пуш (справжній, через Google)
            "background" -> { Repo.pauseSync(); ok(!Repo.synced, "у фоні: слухачі вимкнено") }
            // дзвінок без WebRTC: лише сигнали — подзвонити, покласти слухавку, чи дзвонить мені
            "ring", "unring" -> {
                val c = chatOf(a[1]); val peer = Repo.dao.chat(c)!!.peerUid
                ua.dvoie.chat.call.CallManager.send(c, peer, if (a[0] == "ring") "offer" else "hangup", "e2e" + a[2], false, org.json.JSONObject().put("sdp", "x"))
                log("     ${a[0]} ${a[1]}")
            }
            "callout" -> { val c = chatOf(a[1]); val peer = Repo.dao.chat(c)!!.peerUid
                withContext(Dispatchers.Main) { runCatching { ua.dvoie.chat.call.CallManager.startOutgoing(ctx, c, peer, false) } }; log("     дзвоню ${a[1]}") }
            "callaccept" -> { withContext(Dispatchers.Main) { ua.dvoie.chat.call.CallManager.accept(ctx) }; log("     прийнято") }
            "callend" -> { withContext(Dispatchers.Main) { ua.dvoie.chat.call.CallManager.session.value?.hangup("local") }; log("     поклав слухавку") }
            "expectactive" -> {   // розмова триває, рацію вимкнено, мікрофон пише
                ok(waitFor(40) { ua.dvoie.chat.call.CallManager.session.value?.phase?.value == ua.dvoie.chat.call.CallSession.Phase.Active }, "розмова триває")
                ok(ua.dvoie.chat.call.Radio.chat == null, "рацію на час дзвінка вимкнено")
                val n = java.util.concurrent.atomic.AtomicInteger(); ua.dvoie.chat.call.Rtc.onSamples = { n.incrementAndGet() }
                delay(2000); ua.dvoie.chat.call.Rtc.onSamples = null
                if (a.getOrNull(2) != "nomic") ok(n.get() > 50, "мікрофон у дзвінку працює: ${n.get()} порцій за 2 с")   // nomic: мікрофон на емуляторі один, дістається тому, хто приймає
            }
            "expectended" -> ok(waitFor(30) { !ua.dvoie.chat.call.CallManager.busy || ua.dvoie.chat.call.CallManager.session.value?.phase?.value == ua.dvoie.chat.call.CallSession.Phase.Ended }, "дзвінок завершено")
            "expectcall" -> { val on = a[1] == "on"; ok(waitFor(30) { (ua.dvoie.chat.call.CallManager.incoming.value != null) == on }, if (on) "дзвонить" else "дзвінок прибрано") }
            "inbox" -> { ua.dvoie.chat.data.InboxWorker.enqueue(ctx); log("     перевірка скриньки") }
            "missing" -> { val c = chatOf(a[1]); ok(find(c, rest(2), false) == null, "ще не отримано: ${rest(2)}") }
            "listen" -> { ctx.getSharedPreferences("app", 0).edit().remove("fcm_sent").apply(); Repo.startSync(); log("     слухачі й пуші ввімкнено") }
            "send" -> {
                val c = chatOf(a[1]); Repo.sendText(c, rest(2), null).join(); log("     send ${a[1]}: ${rest(2)}")
                find(c, rest(2), true)?.takeIf { it.once }?.let { sentOnce[rest(2)] = it.id }
            }
            // ---- одноразові ----
            "once" -> {
                val c = chatOf(a[1])
                if (a[2] == "on") ok(waitFor(30) { Repo.onceBlockers(c)?.isEmpty() == true }, "співрозмовник уміє одноразові (версія в профілі)")
                Repo.setOnce(c, a[2] == "on"); log("     once ${a[2]}")
            }
            "expectonce" -> {   // expectonce <ціль> <текст> — вхідне одноразове: прийшло, у списку чатів і сповіщенні вмісту не видно, у пошуку немає
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { find(c, t, false)?.once == true }, "одноразове отримано в ${a[1]}: $t")
                val m = find(c, t, false)
                ok(m != null && ua.dvoie.chat.push.Notifier.preview(m) == L("🔥 Одноразове повідомлення") && m.preview == null, "сповіщення без вмісту: $t")
                val row = Repo.dao.chatRows().first().firstOrNull { it.chat.chatId == c }
                // наступне (звичайне) повідомлення могло вже прийти й стати останнім — головне, що тексту одноразового у списку немає
                ok(row != null && (row.lastType != "once" || row.lastText == null) && row.lastText?.contains(t) != true, "у списку чатів без вмісту (${row?.lastType}/${row?.lastText})")
                ok(Repo.dao.searchAll("%$t%", 10).isEmpty(), "у пошуку немає: $t")
            }
            "openonce" -> {   // openonce <ціль> <текст> — переглянути й закрити: у мене стерто
                val c = chatOf(a[1]); val m = find(c, rest(2), false) ?: error("немає одноразового «${rest(2)}»")
                Repo.closedOnce(m.id).join()
                val w = Repo.dao.msg(m.id)
                ok(w != null && w.played && w.text == null && w.localPath == null, "одноразове стерто після перегляду: ${rest(2)}")
            }
            "expectonceviewed" -> {   // expectonceviewed <ціль> <текст> — моє одноразове переглянули: у мене теж стерто
                val id = sentOnce[rest(2)] ?: error("не надсилали одноразове «${rest(2)}»")
                ok(waitFor { Repo.dao.msg(id)?.let { it.played && it.text == null } == true }, "моє одноразове переглянуто й стерто: ${rest(2)}")
            }
            "expectoncetype" -> {   // expectoncetype <ціль> <тип> — вхідне одноразове медіа завантажилось
                val c = chatOf(a[1])
                ok(waitFor(90) { Repo.downloadPending(); Repo.dao.lastIn(c, 50).any { !it.fromMe && it.once && it.type == a[2] && (it.type == "location" || it.dl == 0 && it.localPath?.let { p -> File(p).exists() } == true) } },
                    "одноразове ${a[2]} завантажено в ${a[1]}")
            }
            "openoncetype" -> {   // openoncetype <ціль> <тип> — переглянути медіа: файл стерто
                val c = chatOf(a[1])
                val m = Repo.dao.lastIn(c, 50).firstOrNull { !it.fromMe && it.once && it.type == a[2] && !it.played } ?: error("немає одноразового ${a[2]}")
                val f = m.localPath
                Repo.closedOnce(m.id).join()
                val w = Repo.dao.msg(m.id)
                ok(w?.played == true && w.text == null && (m.type == "location" || f != null && !File(f).exists()), "одноразове ${a[2]} стерто")
            }
            "expectonceviewedtype" -> {   // expectonceviewedtype <ціль> <тип> — моє одноразове медіа переглянули: файл стерто й у мене
                val c = chatOf(a[1])
                ok(waitFor { Repo.dao.lastIn(c, 50).any { it.fromMe && it.once && it.type == a[2] && it.played && it.localPath == null } }, "моє одноразове ${a[2]} стерто після перегляду")
            }
            "expectonceblocked" -> {   // expectonceblocked <ціль> — співрозмовник на старій версії: одноразові не вмикаються
                val c = chatOf(a[1]); val b = Repo.onceBlockers(c)
                ok(b != null && b.isNotEmpty(), "одноразові заблоковано: стара версія в ${a[1]} ($b)")
            }
            "expectnotonce" -> {   // expectnotonce <ціль> <текст> — звичайне (режим вимкнено)
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { find(c, t, false)?.let { !it.once } == true }, "звичайне (не одноразове): $t")
            }
            "reply" -> {   // reply <ціль> <на текст>=><текст>
                val c = chatOf(a[1]); val (to, t) = rest(2).split("=>")
                val m = find(c, to) ?: error("немає «$to»")
                Repo.sendText(c, t, m.id).join(); log("     reply ${a[1]}: $t")
            }
            // ---- пересилання ----
            "fwd" -> {   // fwd <звідки> <куди> <текст> — переслати повідомлення з таким текстом
                val from = chatOf(a[1]); val to = chatOf(a[2]); val m = find(from, rest(3)) ?: error("немає «${rest(3)}»")
                Repo.forward(listOf(m), listOf(to)).join(); log("     fwd ${a[1]} → ${a[2]}: ${rest(3)}")
            }
            "fwdtype" -> {   // fwdtype <звідки> <куди> <тип> — переслати останнє вхідне такого типу (уже завантажене)
                val from = chatOf(a[1]); val to = chatOf(a[2])
                var m: Msg? = null
                ok(waitFor(90) { Repo.downloadPending(); m = Repo.dao.lastIn(from, 50).firstOrNull { !it.fromMe && it.type == a[3] && Repo.canForward(it) }; m != null }, "є що пересилати: ${a[3]}")
                Repo.forward(listOfNotNull(m), listOf(to)).join(); log("     fwdtype ${a[1]} → ${a[2]}: ${a[3]}")
            }
            "expectfwd" -> {   // expectfwd <ціль> <текст> — вхідне переслане (з позначкою)
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { find(c, t, false)?.fwd == true }, "переслане отримано в ${a[1]}: $t")
            }
            "expectfwdtype" -> {   // expectfwdtype <ціль> <тип> — переслане медіа завантажилось і розшифрувалось цілим
                val c = chatOf(a[1])
                ok(waitFor(90) { Repo.downloadPending(); Repo.dao.lastIn(c, 50).any { !it.fromMe && it.fwd && it.type == a[2] && it.dl == 0 &&
                    it.localPath?.let { p -> File(p).length().let { n -> n > 0 && (it.fileSize == 0L || n == it.fileSize) } } == true } }, "переслане ${a[2]} завантажено в ${a[1]}")
            }
            "expect" -> {   // expect <ціль> <текст> — вхідне з'явилось
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { find(c, t, false) != null }, "отримано в ${a[1]}: $t")
            }
            "expectnot" -> {
                val c = runCatching { chatOf(a[1]) }.getOrNull(); val t = rest(2)
                delay(6000)
                ok(c == null || find(c, t, false) == null, "не отримано в ${a[1]}: $t")
            }
            "status" -> {   // status <ціль> <мін. статус> <текст> — моє повідомлення дійшло (1) / прочитане (3)
                val c = chatOf(a[1]); val s = a[2].toInt(); val t = rest(3)
                ok(waitFor { (find(c, t, true)?.status ?: -9) >= s }, "статус ≥$s у ${a[1]}: $t (є ${find(c, t, true)?.status})")
            }
            "read" -> { Repo.markRead(chatOf(a[1])).join(); log("     read ${a[1]}") }
            "react" -> {   // react <ціль> <емодзі> <текст>
                val c = chatOf(a[1]); val m = find(c, rest(3)) ?: error("немає «${rest(3)}»")
                Repo.react(m, a[2]).join(); log("     react ${a[2]} → ${rest(3)}")
            }
            "expectreact" -> {   // expectreact <ціль> <емодзі> <текст> — чужа реакція на моє
                val c = chatOf(a[1]); val e = a[2]; val t = rest(3)
                ok(waitFor { find(c, t)?.let { it.reactionPeer == e || Groups.reactions(it.rx).values.contains(e) } == true }, "реакція $e на «$t» у ${a[1]}")
            }
            "edit" -> {   // edit <ціль> <старий>=><новий>
                val c = chatOf(a[1]); val (o, n) = rest(2).split("=>")
                Repo.edit(find(c, o, true) ?: error("немає «$o»"), n).join(); log("     edit → $n")
            }
            "expectedit" -> {
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { find(c, t, false)?.edited == true }, "змінене в ${a[1]}: $t")
            }
            "del" -> {   // del <ціль> <текст> — для обох
                val c = chatOf(a[1]); Repo.delete(find(c, rest(2), true) ?: error("немає «${rest(2)}»"), true).join(); log("     del ${rest(2)}")
            }
            "diagtest" -> {   // diagtest — помилка й відгук у журнал діагностики (tools/diag/report.py --emu …)
                Repo.logError("e2e-diag", IllegalStateException("перевірка діагностики ${rest(1)}"))
                ua.dvoie.chat.data.Feedback.send(ua.dvoie.chat.data.Feedback.Kind.entries.first(), "Відгук з тесту ${rest(1)}", true)
                log("     diagtest")
            }
            "delother" -> {   // delother <ціль> <текст> — чуже повідомлення для всіх (адмін групи)
                val c = chatOf(a[1]); Repo.delete(find(c, rest(2), false) ?: error("немає чужого «${rest(2)}»"), true).join(); log("     delother ${rest(2)}")
            }
            "expectgoneall" -> {   // і своє, і чуже
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { Repo.dao.lastIn(c, 200).none { it.text == t } }, "видалене (будь-чиє) зникло в ${a[1]}: $t")
            }
            "gphoto" -> {   // gphoto <назва> — згенероване фото групи
                val c = chatOf("g:" + a[1])
                val f = File(ctx.cacheDir, "e2e_g_${System.currentTimeMillis()}.jpg")
                val bmp = android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(bmp).drawColor(0xFF2E7D32.toInt())
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                Groups.setPhoto(c, Uri.fromFile(f)); log("     gphoto ${a[1]}")
            }
            "expectgphoto" -> {
                val c = chatOf("g:" + a[1])
                ok(waitFor { Repo.dao.chat(c)?.peerPhoto?.let { File(it).length() > 100 } == true }, "фото групи ${a[1]}")
            }
            "expectgone" -> {
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { Repo.dao.lastIn(c, 200).none { it.text == t && !it.fromMe } }, "видалене зникло в ${a[1]}: $t")
            }
            "pin" -> { val c = chatOf(a[1]); Repo.pin(c, (find(c, rest(2)) ?: error("немає")).id, true).join(); log("     pin ${rest(2)}") }
            "expectpin" -> {
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { val m = find(c, t); m != null && ua.dvoie.chat.ui.Prefs.pinList(c).contains(m.id) }, "закріплено в ${a[1]}: $t")
            }
            "image" -> {   // image <ціль> — згенероване фото
                val c = chatOf(a[1])
                val f = File(ctx.cacheDir, "e2e_${System.currentTimeMillis()}.jpg")
                val bmp = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(bmp).apply { drawColor(0xFF6A3DE8.toInt()); drawCircle(320f, 240f, 150f, android.graphics.Paint().apply { color = 0xFFFFC107.toInt() }) }
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                Repo.sendMedia(c, Uri.fromFile(f), "image", null).join(); log("     image ${a[1]}")
            }
            "reupload" -> {   // reupload <ціль> — повторне вивантаження вже надісланого файлу (файл попередньої спроби лишився в хмарі)
                val c = chatOf(a[1])
                var m: Msg? = null
                ok(waitFor { m = Repo.dao.lastIn(c, 50).firstOrNull { it.fromMe && it.type == "file" && it.remotePath != null && it.status >= 1 }; m != null }, "є вивантажений файл")
                // двічі поспіль: після першого повтору його файл точно лежить у хмарі (дубль отримувач не качає й не видаляє)
                repeat(2) { n ->
                    val before = Repo.dao.msg(m!!.id)!!
                    val exists = runCatching { com.google.firebase.storage.FirebaseStorage.getInstance().reference.child(before.remotePath!!).metadata.await().sizeBytes }
                    log("     повтор ${n + 1}: попередній файл у хмарі — ${exists.getOrNull() ?: exists.exceptionOrNull()?.javaClass?.simpleName}")
                    val again = before.copy(remotePath = null, mediaKey = null, status = 0)
                    Repo.dao.update(again)
                    ok(Repo.deliverOnce(again) && Repo.dao.msg(again.id)?.remotePath?.let { it != before.remotePath } == true,
                        "повтор ${n + 1}: нова адреса, сховище не відмовило")
                }
            }
            "expectimage" -> {
                val c = chatOf(a[1])
                ok(waitFor(60) { Repo.downloadPending(); Repo.dao.lastIn(c, 50).any { !it.fromMe && it.type == "image" && it.localPath?.let { p -> File(p).length() > 1000 } == true } }, "фото завантажено в ${a[1]}")
            }
            "voice" -> {   // voice <ціль> — коротке «голосове» (випадкові байти; вбудовується прямо в повідомлення)
                val c = chatOf(a[1]); val id = java.util.UUID.randomUUID().toString().replace("-", "")
                val f = File(ua.dvoie.chat.media.Media.dir(ctx), "$id.m4a").apply { writeBytes(kotlin.random.Random.nextBytes(20_000)) }
                Repo.sendVoice(c, id, f, 3000, null, null).join(); log("     voice ${a[1]}")
            }
            "radio" -> { val c = chatOf(a[1]); withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.set(c, a[2] == "on") }; log("     рація ${a[1]}: ${a[2]}") }
            "radiosay" -> {   // radiosay <ціль> — голосове з рації
                val c = chatOf(a[1]); val id = Repo.uuid()
                val f = File(ua.dvoie.chat.media.Media.dir(ctx), "$id.m4a").apply { writeBytes(kotlin.random.Random.nextBytes(20_000)) }
                Repo.sendVoice(c, id, f, 3000, null, null, radio = true).join(); log("     radiosay ${a[1]}")
            }
            "radioflap" -> {   // radioflap <ціль> <разів> — вмикаємо й вимикаємо посеред з'єднання, у різні моменти: не має впасти
                val c = chatOf(a[1])
                repeat(a[2].toInt()) { i ->
                    withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.set(c, true) }; delay(150L + i * 170L % 2600)
                    withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.set(c, false) }; delay(120)
                }
                ok(ua.dvoie.chat.call.Radio.chat == null, "рацію вимкнено після ${a[2]} перемикань")
            }
            "expectnoradio" -> { val c = chatOf(a[1]); ok(waitFor(8) { c !in ua.dvoie.chat.call.Radio.invites }, "рація мовчить: ${a[1]}") }
            "expectring" -> { val c = chatOf(a[1]); ok(waitFor { c in ua.dvoie.chat.call.Radio.invites }, "кличуть на рацію: ${a[1]}") }
            "radiolater" -> { val c = chatOf(a[1]); withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.later(c) }; log("     не зараз ${a[1]}") }
            "expectlater" -> { ok(waitFor { ua.dvoie.chat.call.Radio.peers.values.any { it.later } }, "знаю, що приєднається пізніше: ${a[1]}") }
            "expectlive" -> {   // expectlive <ціль> [скільки людей] — живе з'єднання
                val n = a.getOrNull(2)?.toIntOrNull() ?: 1
                ok(waitFor(60) { ua.dvoie.chat.call.Radio.peers.values.count { it.net == ua.dvoie.chat.call.Radio.Net.Live } >= n }, "рація наживо: ${a[1]} ($n)")
                ok(ua.dvoie.chat.call.Radio.peers.values.any { it.battery >= 0 }, "заряд співрозмовника відомий")
            }
            "radiotalk" -> {   // radiotalk <ціль> <с> [voice] — тримаємо кнопку; voice — ще ніхто не приєднався
                val ok = withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.press() }
                ok(ok && ua.dvoie.chat.call.Radio.liveTalk == (a.getOrNull(3) != "voice"), if (a.getOrNull(3) == "voice") "записую голосове: ${a[1]}" else "говорю наживо: ${a[1]}")
                val t0 = System.currentTimeMillis(); val marks = StringBuilder()
                while (System.currentTimeMillis() - t0 < a[2].toLong() * 1000) { delay(500); marks.append(ua.dvoie.chat.call.Radio.ms).append(' ') }
                log("     записано кожні 0,5 с: $marks")
                val ms = ua.dvoie.chat.call.Radio.ms
                withContext(Dispatchers.Main) { ua.dvoie.chat.call.Radio.release(true) }
                ok(ms > a[2].toLong() * 800, "мікрофон записав $ms мс")
            }
            "expecttalk" -> {   // хтось говорить наживо, звук надходить; потім замовк
                val R = ua.dvoie.chat.call.Radio
                var u: String? = null
                ok(waitFor(60) { u = R.peers.entries.firstOrNull { it.value.talking }?.key; u != null }, "чую, що говорять: ${a[1]}")
                val t0 = System.currentTimeMillis(); val was = R.received(u ?: "")
                ok(waitFor { R.peers.values.none { it.talking } }, "замовк")
                delay(300); val got = (R.received(u ?: "") - was) * 20; val sec = System.currentTimeMillis() - t0
                ok(got > 1500, "звук іде наживо: $got мс звуку за $sec мс")   // пакет Opus — 20 мс
            }
            "voices" -> {   // voices <ціль> <n> — скільки голосових від співрозмовника (рація наживо їх не лишає)
                val c = chatOf(a[1]); delay(3000)
                val n = Repo.dao.lastIn(c, 50).count { !it.fromMe && it.type == "voice" && it.ts > began }; ok(n == a[2].toInt(), "голосових від ${a[1]}: $n, чекали ${a[2]}")
            }
            "expectradio" -> { val c = chatOf(a[1]); ok(waitFor { c in ua.dvoie.chat.call.Radio.invites }, "рація кличе: ${a[1]}")
                var v: Msg? = null   // запит приходить раніше за саме голосове
                waitFor(20) { v = Repo.dao.lastIn(c, 20).firstOrNull { !it.fromMe && it.type == "voice" && it.ts > began }; v?.localPath != null }
                ok(v.let { it?.localPath != null && it.remotePath == null }, "голос прямо в повідомленні") }   // у нас вимкнена
            "video" -> { Repo.sendMedia(chatOf(a[1]), Uri.fromFile(File(ctx.filesDir, a[2])), "video", null).join(); log("     video ${a[1]}") }   // video <ціль> <файл у files/>
            "round" -> { val id = Repo.uuid(); val f = File(ua.dvoie.chat.media.Media.dir(ctx), "$id.mp4"); File(ctx.filesDir, a[2]).copyTo(f); Repo.sendRound(chatOf(a[1]), id, f, 6000, null).join(); log("     round ${a[1]}") }
            "voicefile" -> { val id = Repo.uuid(); val f = File(ua.dvoie.chat.media.Media.dir(ctx), "$id.m4a"); File(ctx.filesDir, a[2]).copyTo(f); Repo.sendVoice(chatOf(a[1]), id, f, a[3].toLong() * 1000, ua.dvoie.chat.ui.encodeWaveform(List(48) { i -> (0.3f + 0.6f * kotlin.math.abs(kotlin.math.sin(i * 0.5f))) }), null).join(); log("     voicefile ${a[1]}") }   // voicefile <ціль> <файл у files/> <с>
            "bigfile" -> {   // bigfile <ціль> <КБ> — файл через хмарне сховище (більший за вбудовування)
                val c = chatOf(a[1])
                val f = File(ctx.cacheDir, "e2e_${System.currentTimeMillis()}.bin").apply { writeBytes(kotlin.random.Random.nextBytes(a[2].toInt() * 1024)) }
                Repo.sendMedia(c, Uri.fromFile(f), "file", null).join(); log("     bigfile ${a[1]} ${a[2]} КБ")
            }
            // ---- свої стікери ----
            "mysticker" -> {   // mysticker <ціль> — свій набір із згенерованої картинки (прозорий фон) і стікер із нього в чат
                val c = chatOf(a[1])
                val f = File(ctx.cacheDir, "e2e_st_${System.currentTimeMillis()}.png")
                val bmp = android.graphics.Bitmap.createBitmap(700, 600, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(bmp).drawCircle(350f, 300f, 260f, android.graphics.Paint().apply { color = 0xFFE64980.toInt(); isAntiAlias = true })
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                val pack = ua.dvoie.chat.ui.MyStickers.own(ctx).firstOrNull()?.name ?: ua.dvoie.chat.ui.MyStickers.create(ctx, "E2E")
                ok(ua.dvoie.chat.ui.MyStickers.addFile(ctx, pack, f), "стікер додано в свій набір")
                val s = ua.dvoie.chat.ui.StickerStore.packs(ctx).first { it.name == pack }.stickers.last()
                ok(s.w <= ua.dvoie.chat.ui.MyStickers.SIDE && s.h <= ua.dvoie.chat.ui.MyStickers.SIDE, "стікер зменшено до 512 (${s.w}×${s.h})")
                Repo.sendGif(c, s.url, s.w, s.h, true, null).join(); log("     mysticker ${a[1]}")
            }
            "expectmysticker" -> {   // expectmysticker <ціль> — вхідний свій стікер розшифровано, і його можна додати собі в набір
                val c = chatOf(a[1])
                var m: Msg? = null
                ok(waitFor(90) { Repo.downloadPending(); m = Repo.dao.lastIn(c, 50).firstOrNull { !it.fromMe && it.type == "sticker" && it.dl == 0 &&
                    it.localPath?.let { p -> File(p).length() > 100 } == true }; m != null }, "свій стікер отримано в ${a[1]}")
                val pack = ua.dvoie.chat.ui.MyStickers.own(ctx).firstOrNull()?.name ?: ua.dvoie.chat.ui.MyStickers.create(ctx, "E2E")
                val before = ua.dvoie.chat.ui.StickerStore.packs(ctx).first { it.name == pack }.stickers.size
                ok(ua.dvoie.chat.ui.MyStickers.addFile(ctx, pack, File(m!!.localPath!!)) &&
                    ua.dvoie.chat.ui.StickerStore.packs(ctx).first { it.name == pack }.stickers.size == before + 1, "отриманий стікер додано собі в набір")
            }
            "lottiesticker" -> {   // lottiesticker <ціль> — векторний стікер Lottie (як із каталогу) у свій набір і в чат
                val c = chatOf(a[1])
                val json = """{"v":"5.7.4","fr":30,"ip":0,"op":30,"w":100,"h":100,"ddd":0,"assets":[],"layers":[{"ddd":0,"ind":1,"ty":4,"sr":1,
                    "ks":{"o":{"a":0,"k":100},"r":{"a":0,"k":0},"p":{"a":0,"k":[50,50,0]},"a":{"a":0,"k":[0,0,0]},"s":{"a":0,"k":[100,100,100]}},"ao":0,
                    "shapes":[{"ty":"el","p":{"a":0,"k":[0,0]},"s":{"a":0,"k":[60,60]}},{"ty":"fl","c":{"a":0,"k":[1,0.3,0.5,1]},"o":{"a":0,"k":100}}],
                    "ip":0,"op":30,"st":0,"bm":0}]}"""
                val pack = ua.dvoie.chat.ui.MyStickers.create(ctx, "E2E Lottie", "my:cat-e2e")
                ok(ua.dvoie.chat.ui.MyStickers.addLottie(ctx, pack, json.toByteArray(), "😀", "e2e"), "Lottie додано в набір")
                val s = ua.dvoie.chat.ui.StickerStore.packs(ctx).first { it.name == pack }.stickers.last()
                ok(s.url.endsWith(".json"), "Lottie-стікер — файл .json")
                Repo.sendGif(c, s.url, s.w, s.h, true, null).join(); log("     lottiesticker ${a[1]}")
            }
            "expectlottie" -> {   // expectlottie <ціль> — вхідний Lottie-стікер розшифровано як .json і його можна додати собі
                val c = chatOf(a[1])
                var m: Msg? = null
                ok(waitFor(90) { Repo.downloadPending(); m = Repo.dao.lastIn(c, 50).firstOrNull { !it.fromMe && it.type == "sticker" && it.dl == 0 &&
                    it.localPath?.endsWith(".json") == true && File(it.localPath!!).length() > 100 }; m != null }, "Lottie-стікер отримано в ${a[1]}")
                ok(runCatching { org.json.JSONObject(File(m!!.localPath!!).readText()).has("layers") }.getOrDefault(false), "отриманий Lottie читається")
                val pack = ua.dvoie.chat.ui.MyStickers.own(ctx).firstOrNull()?.name ?: ua.dvoie.chat.ui.MyStickers.create(ctx, "E2E")
                ok(ua.dvoie.chat.ui.MyStickers.addFile(ctx, pack, File(m!!.localPath!!)), "отриманий Lottie додано собі в набір")
            }
            "sharepack" -> {   // sharepack <ціль> — свій набір файлом .dvstk
                val c = chatOf(a[1])
                val p = ua.dvoie.chat.ui.MyStickers.own(ctx).first()
                val f = ua.dvoie.chat.ui.MyStickers.export(ctx, p.name) ?: error("порожній набір")
                Repo.sendFile(c, f, "${p.title}.${ua.dvoie.chat.ui.MyStickers.EXT}", ua.dvoie.chat.ui.MyStickers.MIME).join(); log("     sharepack ${a[1]}: ${p.title}")
            }
            // ---- спільне (нотатки, списки, бажання) і межі розміру в правилах сервера ----
            "note" -> {   // note <ціль> <текст> — нотатка звичайним шляхом застосунку
                val c = chatOf(a[1])
                ok(runCatching { ua.dvoie.chat.data.Shared.saveNote(c, "note", org.json.JSONObject().put("title", "E2E").put("text", rest(2))) }.isSuccess, "нотатку збережено")
            }
            "list" -> {   // list <ціль> <пункт> — список покупок з одним пунктом
                val c = chatOf(a[1])
                val j = org.json.JSONObject().put("title", "E2E").put("items", org.json.JSONArray().put(org.json.JSONObject().put("t", rest(2)).put("d", false)))
                ok(runCatching { ua.dvoie.chat.data.Shared.saveNote(c, "list", j) }.isSuccess, "список збережено")
            }
            "shared" -> {   // shared <ціль> <note|list> <json> — довільна спільна нотатка чи список (знімки для Play)
                val c = chatOf(a[1])
                ok(runCatching { ua.dvoie.chat.data.Shared.saveNote(c, a[2], org.json.JSONObject(rest(3))) }.isSuccess, "спільне збережено")
            }
            "ownnote" -> {   // ownnote <ціль> <текст> — своя нотатка → поділитися → забрати назад → знову поділитися
                val c = chatOf(a[1]); val dao = Repo.dao; val N = ua.dvoie.chat.data.Notes
                val own: suspend () -> ua.dvoie.chat.data.Note? = { dao.notes(Repo.uid ?: "?").firstOrNull { rest(2) in it.data } }
                val shared: suspend () -> ua.dvoie.chat.data.Shared.Item? = { notesOf(c).firstOrNull { it.data.optString("text") == rest(2) } }
                val data = org.json.JSONObject().put("text", rest(2)).put("at", System.currentTimeMillis() + 3_600_000).put("rep", "d")
                N.save(null, "reminder", data)
                ok(own() != null && shared() == null, "своя нотатка лише на телефоні")
                fun item(n: ua.dvoie.chat.data.Note) = ua.dvoie.chat.data.Shared.Item(n.id, Repo.uid ?: "", n.kind, n.ts, org.json.JSONObject(n.data), true)
                N.save(c, "reminder", data, item(own()!!))
                ok(own() == null && shared()?.data?.optString("rep") == "d", "поділено: у спільному є, на телефоні копії немає")
                N.save(null, "reminder", data, shared()!!)
                ok(own() != null && shared() == null, "забрано назад: у спільному немає")
                N.save(c, "reminder", data, item(own()!!))
                ok(own() == null && shared() != null, "знову поділено")
            }
            "expectnote" -> {   // expectnote <ціль> <текст> — нотатку співрозмовника розшифровано
                val c = chatOf(a[1])
                ok(waitFor(60) { notesOf(c).any { !it.mine && it.data.optString("text") == rest(2) } }, "нотатку отримано: ${rest(2)}")
            }
            "toggle" -> {   // toggle <ціль> <пункт> — позначити пункт чужого списку (транзакція), і він позначений
                val c = chatOf(a[1])
                var it0: ua.dvoie.chat.data.Shared.Item? = null
                ok(waitFor(60) { it0 = notesOf(c).firstOrNull { n -> n.kind == "list" && n.data.optJSONArray("items")?.optJSONObject(0)?.optString("t") == rest(2) }; it0 != null }, "список отримано")
                ok(runCatching { ua.dvoie.chat.data.Shared.toggleItem(c, it0!!.id, 0, rest(2), true) }.isSuccess, "пункт позначено (правила дозволили)")
                ok(waitFor(30) { notesOf(c).firstOrNull { n -> n.id == it0!!.id }?.data?.optJSONArray("items")?.optJSONObject(0)?.optBoolean("d") == true }, "позначка збереглась")
            }
            "expectdone" -> {   // expectdone <ціль> <пункт> — пункт списку позначено (ким завгодно) і це розшифровується
                val c = chatOf(a[1])
                ok(waitFor(60) { notesOf(c).any { n -> n.kind == "list" && n.data.optJSONArray("items")?.optJSONObject(0)?.let { it.optString("t") == rest(2) && it.optBoolean("d") } == true } },
                    "пункт позначено: ${rest(2)}")
            }
            "wish" -> {   // wish <ціль> <що> — своє бажання
                val c = chatOf(a[1])
                ok(runCatching { ua.dvoie.chat.data.Shared.saveWish(c, org.json.JSONObject().put("t", rest(2)).put("n", "").put("l", "").put("pr", "").put("star", true)) }.isSuccess, "бажання збережено")
            }
            "expectwish" -> {   // expectwish <ціль> <що> — бажання співрозмовника видно, і його можна таємно забронювати
                val c = chatOf(a[1])
                var w: ua.dvoie.chat.data.Shared.Wish? = null
                ok(waitFor(60) { w = wishesOf(c).firstOrNull { !it.mine && it.data.optString("t") == rest(2) }; w != null }, "бажання отримано: ${rest(2)}")
                ok(runCatching { ua.dvoie.chat.data.Shared.reserve(c, w!!.id, true) }.isSuccess, "бажання заброньовано (правила дозволили)")
                ok(waitFor(30) { wishesOf(c).firstOrNull { it.id == w!!.id }?.reservedByMe == true }, "бронь видно собі")
            }
            "rulesdeny" -> {   // rulesdeny <ціль> — сервер відхиляє роздуті й чужорідні документи
                val c = chatOf(a[1])
                val me = Repo.uid!!
                val col = { n: String -> com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("chats").document(c).collection(n) }
                val env = { n: Int -> mapOf("eph" to "e".repeat(44), "iv" to "i".repeat(16), "ct" to "c".repeat(n)) }
                val note = { n: Int -> mapOf("p" to env(n), "m" to env(n), "author" to me, "kind" to "note", "ts" to 1L, "upd" to 1L) }
                denied("нотатка 300 тис. знаків") { col("notes").document().set(note(300_000)).await() }
                denied("нотатка з чужим полем") { col("notes").document().set(note(100) + ("junk" to "x")).await() }
                denied("бажання 60 тис. знаків") { col("wishes").document().set(mapOf("p" to env(60_000), "m" to env(60_000), "owner" to me, "ts" to 1L)).await() }
                val peer = Repo.dao.chat(c)!!.peerUid
                val sig = { n: Int -> mapOf("from" to me, "to" to peer, "kind" to "e2e", "callId" to "e2e", "video" to false, "ts" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                    "eph" to "e".repeat(44), "iv" to "i".repeat(16), "ct" to "c".repeat(n)) }
                denied("сигнал 250 тис. знаків") { col("signals").document().set(sig(250_000)).await() }
                denied("сигнал з чужим полем") { col("signals").document().set(sig(100) + ("junk" to "x")).await() }
                val ref = col("signals").document()
                ok(runCatching { withTimeoutOrNull(20_000) { ref.set(sig(5_000)).await(); true } == true }.getOrDefault(false), "звичайний сигнал (5 тис.) дозволено")
                runCatching { ref.delete().await() }
            }
            "expectpack" -> {   // expectpack <ціль> — отриманий набір додано собі
                val c = chatOf(a[1])
                var m: Msg? = null
                ok(waitFor(90) { Repo.downloadPending(); m = Repo.dao.lastIn(c, 50).firstOrNull { !it.fromMe && it.type == "file" &&
                    ua.dvoie.chat.ui.MyStickers.isPackFile(it.fileName, it.mime) && it.dl == 0 && it.localPath != null }; m != null }, "набір стікерів отримано в ${a[1]}")
                val n = ua.dvoie.chat.ui.MyStickers.own(ctx).size
                val title = ua.dvoie.chat.ui.MyStickers.import(ctx, File(m!!.localPath!!))
                val got = ua.dvoie.chat.ui.MyStickers.own(ctx)
                ok(got.size == n + 1 && got.last().stickers.isNotEmpty(), "набір «$title» додано (${got.last().stickers.size} стікерів)")
            }
            "location" -> { val c = chatOf(a[1]); Repo.sendLocation(c, 50.4501, 30.5234, 10f).join(); log("     location ${a[1]}") }
            "expecttype" -> {   // expecttype <ціль> <тип>
                val c = chatOf(a[1])
                ok(waitFor { Repo.dao.lastIn(c, 50).any { !it.fromMe && it.type == a[2] } }, "отримано тип ${a[2]} у ${a[1]}")
            }
            "group" -> {   // group <назва> <u1,u2>
                val ps = a[2].split(',').map { profile(it) }
                val gid = Groups.create(a[1], ps); log("     group ${a[1]} = $gid")
            }
            "groupstress" -> {   // groupstress <u> <скільки> — щойно створена група не губить назву й роль (гонитва зі слухачем сервера, 22.12)
                val p = profile(a[1]); val n = a[2].toInt()
                val ids = (1..n).map { Groups.create("Гонитва-$it", listOf(p)) to "Гонитва-$it" }
                delay(2_000)
                val bad = ids.count { (id, name) -> Repo.dao.chat(id).let { it?.peerName != name || it.role != "owner" } }
                ok(bad == 0, "груп із назвою й власником: ${n - bad} з $n")
                ids.forEach { runCatching { Groups.deleteForAll(it.first) } }
            }
            "expectgroup" -> {   // expectgroup <назва> <к-сть учасників>
                ok(waitFor { Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == a[1] }?.let { Groups.members(it).size == a[2].toInt() } == true },
                    "група ${a[1]} з ${a[2]} учасниками (є ${Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == a[1] }?.let { Groups.members(it).size }})")
            }
            "gadd" -> { Groups.add(chatOf("g:" + a[1]), listOf(profile(a[2]))); log("     gadd ${a[2]}") }
            "gremove" -> { Groups.remove(chatOf("g:" + a[1]), profile(a[2]).uid); log("     gremove ${a[2]}") }
            "gadmin" -> { Groups.setAdmin(chatOf("g:" + a[1]), profile(a[2]).uid, true); log("     gadmin ${a[2]}") }
            "grename" -> { Groups.rename(chatOf("g:" + a[1]), a[2]); log("     grename → ${a[2]}") }
            "glabel" -> { Groups.setLabel(chatOf("g:" + a[1]), rest(2)); log("     glabel ${rest(2)}") }
            "gaddall" -> { Groups.setAddAll(chatOf("g:" + a[1]), a[2] == "on"); log("     gaddall ${a[2]}") }
            "gadminsonly" -> { Groups.setAdminsOnly(chatOf("g:" + a[1]), a[2] == "on"); log("     gadminsonly ${a[2]}") }   // gadminsonly <група> on|off
            "expectadminsonly" -> {   // expectadminsonly <група> on|off — правило дійшло
                val on = a[2] == "on"
                ok(waitFor { Repo.dao.chat(chatOf("g:" + a[1]))?.adminsOnly == on }, "лише адміни в ${a[1]} = ${a[2]}")
            }
            "gttl" -> { Groups.setTtl(chatOf("g:" + a[1]), a[2].toLong() * 1000); log("     gttl ${a[2]} с") }   // gttl <група> <секунд>
            "purge" -> { Repo.purgeExpired(); log("     purge") }   // стерти прострочене зараз (інакше — раз на хвилину)
            "gleave" -> { Groups.leave(chatOf("g:" + a[1])); log("     gleave") }
            "gdelete" -> { Groups.deleteForAll(chatOf("g:" + a[1])); log("     gdelete") }
            "decoy" -> { if (a[1] == "on") Repo.enterDecoy() else Repo.leaveDecoy(); log("     decoy ${a[1]}") }
            "expectnochat" -> {   // expectnochat <user> — у списку немає чату з ним (не створює чат, на відміну від інших команд)
                val u = profile(a[1]).uid
                ok(Repo.dao.chats().none { it.peerUid == u }, "немає чату з ${a[1]}")
            }
            "expectnogroup" -> ok(Repo.dao.chats().none { it.isGroup && it.peerName == a[1] }, "немає групи ${a[1]}")
            "block" -> {
                val u = profile(a[1]).uid
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { ua.dvoie.chat.data.Blocks.set(u, a[2] == "on") }
                log("     block ${a[1]} ${a[2]}")
            }
            "mute" -> {   // mute <ціль> on|off — «Без звуку» для чату
                val c = chatOf(a[1]); ua.dvoie.chat.ui.Prefs.setMute(c, if (a[2] == "on") Long.MAX_VALUE else 0L); log("     mute ${a[1]} ${a[2]}")
            }
            "expectnotif" -> {   // expectnotif <ціль> <loud|silent> <текст> — сповіщення чату з цим останнім повідомленням: зі звуком чи беззвучне
                val c = chatOf(a[1]); val want = rest(3)
                var n: android.app.Notification? = null
                var last: String? = null
                waitFor(30) {
                    n = ctx.getSystemService(android.app.NotificationManager::class.java).activeNotifications.firstOrNull { it.id == c.hashCode() }?.notification
                    last = n?.let { androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }?.messages?.lastOrNull()?.text?.toString()
                    last == want
                }
                // NotificationCompat.setSilent(true) ставить GROUP_ALERT_SUMMARY: окреме сповіщення не дзвенить і не вібрує
                val silent = n?.groupAlertBehavior == android.app.Notification.GROUP_ALERT_SUMMARY
                ok(last == want && silent == (a[2] == "silent"),
                    "сповіщення ${a[2]}: $want (є: ${if (n == null) "немає" else (if (silent) "silent" else "loud") + " «$last»"})")
            }
            "ttl" -> { val c = chatOf(a[1]); Repo.setChatTtl(c, a[2].toLong() * 1000).join(); log("     ttl ${a[2]} с") }
            "expectttl" -> {
                val c = chatOf(a[1]); val ms = a[2].toLong() * 1000
                ok(waitFor { (ua.dvoie.chat.ui.ChatSafety.ttl[c] ?: 0L) == ms }, "автовидалення в ${a[1]} = ${a[2]} с (є ${ua.dvoie.chat.ui.ChatSafety.ttl[c]})")
            }
            "clear" -> { Repo.clearHistory(chatOf(a[1]), true).join(); log("     clear ${a[1]}") }
            "expectempty" -> {
                val c = chatOf(a[1])
                ok(waitFor { Repo.dao.lastIn(c, 20).none { it.type != "sys" } }, "історія порожня в ${a[1]}")
            }
            "typing" -> { Repo.typing(chatOf(a[1])); log("     typing ${a[1]}") }
            "expecttyping" -> {
                val c = chatOf(a[1])
                ok(waitFor(20) { System.currentTimeMillis() - (Repo.typing.value[c] ?: 0L) < 15_000 }, "друкує в ${a[1]}")
            }
            "sendat" -> {   // sendat <ціль> <через с> <текст>
                val c = chatOf(a[1])
                Repo.sendText(c, rest(3), null, sendAt = System.currentTimeMillis() + a[2].toLong() * 1000).join(); log("     sendat +${a[2]}с ${rest(3)}")
            }
            "ghostadd" -> {   // ghostadd <назва> <uid> — додати на сервері в обхід зашифрованого складу (як зламаний клієнт)
                Repo.chatRef(chatOf("g:" + a[1])).update("members", com.google.firebase.firestore.FieldValue.arrayUnion(a[2])).await()
                log("     ghostadd ${a[2]}")
            }
            "expectghost" -> {   // expectghost <назва> <к-сть>
                val g = chatOf("g:" + a[1])
                ok(waitFor { (Groups.ghosts.value[g]?.size ?: 0) == a[2].toInt() }, "привидів у ${a[1]}: ${a[2]} (є ${Groups.ghosts.value[g]?.size ?: 0})")
            }
            "expectrole" -> {   // expectrole <назва> <роль>
                ok(waitFor { Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == a[1] }?.role == a[2] },
                    "моя роль у ${a[1]} = ${a[2]} (є ${Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == a[1] }?.role})")
            }
            "expectmember" -> {   // expectmember <назва> <user> <роль|label=…|none>
                val u = profile(a[2]).uid
                ok(waitFor {
                    val ms = Repo.dao.chats().firstOrNull { it.isGroup && it.peerName == a[1] }?.let { Groups.members(it) } ?: return@waitFor false
                    val m = ms.firstOrNull { it.uid == u }
                    when {
                        a[3] == "none" -> m == null
                        a[3].startsWith("label=") -> m?.label == a[3].removePrefix("label=")
                        else -> m?.role == a[3]
                    }
                }, "учасник ${a[2]} у ${a[1]}: ${a[3]}")
            }
            "expectsys" -> {   // expectsys <ціль> <підрядок> — системний рядок у групі
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor { Repo.dao.lastIn(c, 100).any { it.type == "sys" && it.text?.contains(t) == true } }, "системне в ${a[1]}: …$t…")
            }
            "expectfirst" -> {   // expectfirst <ціль> <підрядок> — найперший рядок у чаті
                val c = chatOf(a[1]); val t = rest(2)
                val first = Repo.dao.lastIn(c, 500).minByOrNull { it.ts }
                ok(first?.text?.contains(t) == true, "першим у ${a[1]}: …$t… (є «${first?.text}»)")
            }
            // ---- мережа Dvoie (docs/MESH.md) без радіо: «ефір» — колекція _radio на локальному Firestore (REST з правами власника) ----
            "meshon" -> { ua.dvoie.chat.data.mesh.Mesh.on.value = true; log("     мережа ввімкнена (без радіо)") }
            "meshonly" -> { ua.dvoie.chat.data.mesh.Mesh.testNoServer = a[1] == "on"; log("     лише мережа: ${a[1]}") }
            "meshclear" -> { radioClear(); log("     ефір очищено") }
            "meshair" -> {   // віддати в «ефір» усе, що маю (свої й чужі конверти) і підтвердження
                val envs = ua.dvoie.chat.data.mesh.Mesh.toSend(emptySet())
                envs.forEach { radioPut(it.getString("i"), it.toString()) }
                radioPut("acks_" + Repo.uid, org.json.JSONObject().put("acks", ua.dvoie.chat.data.mesh.Mesh.ackList()).toString())
                log("     в ефір: конвертів ${envs.size}")
            }
            "meshlisten" -> {   // meshlisten <n> — почути з ефіру щонайменше n нових конвертів (понести чи отримати напряму)
                val m = ua.dvoie.chat.data.mesh.Mesh
                val before = m.carrying.intValue + m.direct
                ok(waitFor(90) { radioPull(); m.carrying.intValue + m.direct - before >= a[1].toInt() }, "з ефіру: ${a[1]} (несу ${m.carrying.intValue}, напряму ${m.direct})")
            }
            "meshflush" -> {   // віддати чуже серверу (я — шлюз)
                val m = ua.dvoie.chat.data.mesh.Mesh
                ok(waitFor(60) { m.flush(); m.carrying.intValue == 0 }, "шлюз віддав усе (несу ${m.carrying.intValue}, допоміг ${m.helped.intValue})")
            }
            "meshwait" -> {   // meshwait <n> — своїх конвертів у дорозі стало n (підтвердження з ефіру прибирають доставлені)
                val m = ua.dvoie.chat.data.mesh.Mesh
                ok(waitFor(90) { radioPull(); m.waiting.intValue == a[1].toInt() }, "своїх у мережі: ${m.waiting.intValue} (чекали ${a[1]})")
            }
            "meshdirect" -> ok(waitFor(60) { radioPull(); ua.dvoie.chat.data.mesh.Mesh.direct >= a[1].toInt() }, "отримано напряму: ${ua.dvoie.chat.data.mesh.Mesh.direct}")
            "meshlabel" -> {   // meshlabel <ціль> <текст> — моє повідомлення позначене «у мережі Dvoie»
                val c = chatOf(a[1]); val t = rest(2)
                ok(waitFor(30) { find(c, t, true)?.let { ua.dvoie.chat.data.mesh.Mesh.isOffered(it.id) } == true }, "у мережі Dvoie: $t")
            }
            "dump" -> {
                val cs = Repo.dao.chats().filter { a.size < 2 || it.chatId == chatOf(a[1]) }
                for (c in cs) {
                    log("  чат ${c.chatId.take(12)} «${c.peerName}» kind=${c.kind} role=${c.role} addedBy=${c.addedBy?.take(6)} members=${Groups.members(c).joinToString { it.name + ":" + it.role + (it.label?.let { l -> "/$l" } ?: "") }}")
                    Repo.dao.lastIn(c.chatId, 12).reversed().forEach { log(msgLine(it)) }
                }
            }
            else -> error("невідома команда")
        }
    }
}

/** Запуск сценарію для будь-якого користувача Android (і фонового): adb shell am start-foreground-service --user N -n ua.dvoie.chat/.E2EService */
class E2EService : android.app.Service() {
    companion object { private val busy = java.util.concurrent.atomic.AtomicBoolean() }
    override fun onBind(i: android.content.Intent?) = null
    override fun onStartCommand(i: android.content.Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("e2e", "E2E", android.app.NotificationManager.IMPORTANCE_LOW))
        val n = android.app.Notification.Builder(this, "e2e").setContentTitle("E2E").setSmallIcon(android.R.drawable.ic_popup_sync).build()
        startForeground(77, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!busy.compareAndSet(false, true)) return START_NOT_STICKY   // chaos.sh будить службу щокілька секунд: раптом процес убито
        Thread {
            kotlinx.coroutines.runBlocking { runCatching { E2E.run(this@E2EService) }.onFailure { Log.e("E2E", "збій", it) } }
            busy.set(false)
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }.start()
        return START_NOT_STICKY
    }
}
