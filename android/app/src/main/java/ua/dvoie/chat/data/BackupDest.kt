package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** Одна копія в сховищі. */
data class RemoteCopy(val id: String, val name: String, val size: Long, val time: Long)

/**
 * Сховище для резервних копій ([Backup]). Три варіанти — кожен користувач підключає своє:
 *  - [Folder]  — будь-яка папка через системний вибір (телефон, SD-карта, а також хмарні застосунки,
 *                що вміють віддавати папки: Nextcloud, OneDrive тощо). Жодних ключів не треба.
 *  - [Drive]   — Google Диск того акаунта, який людина вибере; доступ «drive.file» — лише до файлів, створених Dvoie.
 *                Потрібен увімкнений Drive API у проєкті Google Cloud (див. docs/GUIDE.md).
 *  - [Dropbox] — папка застосунку «Apps/Dvoie» в Dropbox людини; вхід через браузер (OAuth PKCE).
 *                Потрібен ключ застосунку DROPBOX_KEY у keys.properties (див. docs/GUIDE.md).
 */
interface BackupDest {
    /** [mark] — де зупинились: Android дає фоновій роботі 10 хвилин, і велика копія з фото вантажиться кількома заходами. */
    suspend fun upload(file: File, name: String, mark: Mark, progress: (Float) -> Unit)
    suspend fun list(): List<RemoteCopy>
    suspend fun open(c: RemoteCopy): InputStream
    suspend fun delete(c: RemoteCopy)

    /** Пам'ять вивантаження між запусками: адреса чи номер сеансу в хмарі. */
    interface Mark { var value: String? }

    companion object {
        fun of(ctx: Context): BackupDest? = when (Backup.dest(ctx)) {
            Backup.Dest.FOLDER -> Backup.folderUri(ctx)?.let { Folder(ctx, Uri.parse(it)) }
            Backup.Dest.GDRIVE -> Drive(ctx)
            Backup.Dest.DROPBOX -> Dropbox(ctx)
            Backup.Dest.NONE -> null
        }
    }

    // ---------------- Папка (Storage Access Framework) ----------------
    class Folder(private val ctx: Context, private val tree: Uri) : BackupDest {
        private val cr get() = ctx.contentResolver
        private val docId get() = DocumentsContract.getTreeDocumentId(tree)

        override suspend fun upload(file: File, name: String, mark: Mark, progress: (Float) -> Unit) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            val doc = DocumentsContract.createDocument(cr, parent, "application/octet-stream", name) ?: say(L("Папка не дозволяє створити файл"))
            // обірвалось посередині — обрізаний файл прибираємо: він найновіший за ім'ям, і кілька таких витіснили б справжні копії (24.12.2026)
            val alive = kotlinx.coroutines.currentCoroutineContext()
            try { cr.openOutputStream(doc)?.use { out -> copyWithProgress(file, out, alive, progress) } ?: say(L("Не вдалося записати у папку")) }
            catch (e: Throwable) { runCatching { DocumentsContract.deleteDocument(cr, doc) }; throw e }
        }

        override suspend fun list(): List<RemoteCopy> {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val out = ArrayList<RemoteCopy>()
            // папки вже немає (карту вийняли, хмарний застосунок видалили) — система мовчки дає null, і це читалось як «копій ще немає»
            val rows = runCatching { cr.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null) }.getOrNull() ?: say(L("Папка недоступна. Виберіть її ще раз"))
            rows.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1) ?: continue
                    if (n.endsWith(".dvb")) out += RemoteCopy(c.getString(0), n, c.getLong(2), c.getLong(3))
                }
            }
            return out.sortedByDescending { it.name }
        }

        override suspend fun open(c: RemoteCopy): InputStream =
            cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c.id)) ?: say(L("Файл недоступний"))

        override suspend fun delete(c: RemoteCopy) { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, c.id)) }
    }

    // ---------------- Google Диск ----------------
    class Drive(private val ctx: Context) : BackupDest {
        companion object {
            const val SCOPE = "https://www.googleapis.com/auth/drive.file"
            private const val FOLDER = "Dvoie — резервні копії"
            fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()
        }

        /** Токен без показу вікон (доступ уже надано під час підключення в налаштуваннях). */
        private suspend fun token(): String {
            val r = Identity.getAuthorizationClient(ctx).authorize(request()).await()
            if (r.hasResolution()) say(L("Потрібно знову підключити Google Диск у налаштуваннях копії"))
            return r.accessToken ?: say(L("Google не видав доступ до Диска"))
        }

        /** Токен живе до години, а копія на кілька гігабайтів їде довше: на кожне перепідключення — новий. */
        private fun fresh() = kotlinx.coroutines.runBlocking { token() }

        private suspend fun folderId(t: String): String {
            val q = URLEncoder.encode("name = '$FOLDER' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", "UTF-8")
            val found = Http.json("GET", "https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&spaces=drive", t)
            found.optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { return it }
            return Http.json("POST", "https://www.googleapis.com/drive/v3/files?fields=id", t,
                JSONObject().put("name", FOLDER).put("mimeType", "application/vnd.google-apps.folder")).getString("id")
        }

        /** Скільки байтів сеанс уже має; null — сеанс застарів (живе тиждень), −1 — файл уже цілий. */
        private fun have(session: String, size: Long): Long? {
            val c = (URL(session).openConnection() as HttpURLConnection).apply { requestMethod = "PUT"; connectTimeout = 30_000; readTimeout = 60_000; doOutput = true; setFixedLengthStreamingMode(0); setRequestProperty("Content-Range", "bytes */$size") }
            c.outputStream.close()
            return when (c.responseCode) { 200, 201 -> -1L; 308 -> c.getHeaderField("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0L; 404, 410 -> null; else -> { Http.check(c); null } }
        }

        override suspend fun upload(file: File, name: String, mark: Mark, progress: (Float) -> Unit) {
            val alive = kotlinx.coroutines.currentCoroutineContext(); val size = file.length()
            // відновлюване вивантаження: спершу адреса сеансу, потім файл потоком. Обірвалось — питаємо, скільки дійшло, і шлемо решту
            var from = mark.value?.let { have(it, size) }
            if (from == -1L) return
            if (from == null) {
                val t = token()
                val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(folderId(t)))
                val init = Http.open("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable", t).apply {
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
                    setRequestProperty("X-Upload-Content-Length", size.toString())
                    doOutput = true; outputStream.use { it.write(meta.toString().toByteArray()) }
                }
                Http.check(init)
                mark.value = init.getHeaderField("Location") ?: say(L("Google Диск не прийняв файл")); from = 0L
            }
            val session = mark.value!!; var fails = 0
            while (true) {
                val at = from!!
                try {
                    val put = (URL(session).openConnection() as HttpURLConnection).apply {
                        requestMethod = "PUT"; doOutput = true; setFixedLengthStreamingMode(size - at)
                        if (at > 0) setRequestProperty("Content-Range", "bytes $at-${size - 1}/$size")
                        setRequestProperty("Content-Type", "application/octet-stream"); connectTimeout = 30_000; readTimeout = 120_000
                    }
                    put.outputStream.use { copyWithProgress(file, it, alive, progress, at) }
                    Http.check(put); return
                } catch (e: java.io.IOException) {
                    // обрив зв'язку: кілька разів поспіль без поступу — тоді вже наступним запуском
                    kotlinx.coroutines.delay(2_000L shl fails.coerceAtMost(4))
                    val now = runCatching { have(session, size) }.getOrElse { if (it is java.io.IOException) at else throw it } ?: throw e
                    if (now == -1L) return
                    if (now > at) fails = 0 else if (++fails >= 4) throw e
                    from = now
                }
            }
        }

        override suspend fun list(): List<RemoteCopy> {
            val t = token()
            val q = URLEncoder.encode("'${folderId(t)}' in parents and trashed = false", "UTF-8")
            val j = Http.json("GET", "https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id,name,size,modifiedTime)&orderBy=name%20desc&pageSize=100", t)
            val arr = j.optJSONArray("files") ?: return emptyList()
            return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString("name").endsWith(".dvb") }.map {
                RemoteCopy(it.getString("id"), it.getString("name"), it.optString("size").toLongOrNull() ?: 0,
                    runCatching { java.time.Instant.parse(it.optString("modifiedTime")).toEpochMilli() }.getOrDefault(0L))
            }
        }

        override suspend fun open(c: RemoteCopy): InputStream {
            return Resuming { at -> Http.part(Http.open("GET", "https://www.googleapis.com/drive/v3/files/${c.id}?alt=media", fresh()), at) }
        }

        override suspend fun delete(c: RemoteCopy) { Http.check(Http.open("DELETE", "https://www.googleapis.com/drive/v3/files/${c.id}", token())) }
    }

    // ---------------- Dropbox ----------------
    class Dropbox(private val ctx: Context) : BackupDest {
        companion object {
            val key: String get() = ua.dvoie.chat.BuildConfig.DROPBOX_KEY
            val available get() = key.isNotEmpty()
            val redirect get() = "db-$key://1/connect"
            private fun sp(ctx: Context) = Backup.sp(ctx)

            /** Адреса входу в Dropbox (PKCE): відкриваємо в браузері, відповідь прийде в [ua.dvoie.chat.DropboxAuthActivity]. */
            fun authUrl(ctx: Context): String {
                val verifier = Crypto.b64url(ByteArray(48).also { SecureRandom().nextBytes(it) })
                Backup.own(ctx); sp(ctx).edit().putString("dbxVerifier", verifier).apply()
                val challenge = Crypto.b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                return "https://www.dropbox.com/oauth2/authorize?client_id=$key&response_type=code&token_access_type=offline" +
                    "&code_challenge=$challenge&code_challenge_method=S256&redirect_uri=" + URLEncoder.encode(redirect, "UTF-8")
            }

            /** Обміняти код з браузера на постійний (refresh) токен. */
            suspend fun finishAuth(ctx: Context, code: String) {
                val verifier = sp(ctx).getString("dbxVerifier", null) ?: say(L("Почніть підключення Dropbox заново"))
                val j = Http.form("https://api.dropboxapi.com/oauth2/token", mapOf("code" to code, "grant_type" to "authorization_code",
                    "client_id" to key, "code_verifier" to verifier, "redirect_uri" to redirect))
                val refresh = j.optString("refresh_token").ifEmpty { say(L("Dropbox не видав доступ")) }
                sp(ctx).edit().putString("dbxRefresh", Crypto.b64e(Backup.wrap(refresh.toByteArray()))).remove("dbxVerifier").apply()
                Backup.connected(ctx, Backup.Dest.DROPBOX)
            }

            fun connected(ctx: Context) = sp(ctx).getString("dbxRefresh", null) != null
            fun disconnect(ctx: Context) { sp(ctx).edit().remove("dbxRefresh").apply() }
        }

        private suspend fun token(): String {
            val enc = sp(ctx).getString("dbxRefresh", null) ?: say(L("Підключіть Dropbox у налаштуваннях копії"))
            val refresh = String(Backup.unwrap(Crypto.b64d(enc)))
            return Http.form("https://api.dropboxapi.com/oauth2/token", mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to key))
                .optString("access_token").ifEmpty { say(L("Dropbox відмовив — підключіть заново")) }
        }

        private fun content(url: String, t: String, arg: JSONObject) = Http.open("POST", url, t).apply {
            setRequestProperty("Dropbox-API-Arg", Http.asciiJson(arg)); setRequestProperty("Content-Type", "application/octet-stream")
        }

        override suspend fun upload(file: File, name: String, mark: Mark, progress: (Float) -> Unit) {
            val t = token(); val alive = kotlinx.coroutines.currentCoroutineContext()
            val size = file.length()
            val part = 48L shl 20   // Dropbox приймає до 150 МБ за раз; більші файли — сеансом, шматками, щоб обрив коштував один шматок, а не все
            if (size <= part) {
                val c = content("https://content.dropboxapi.com/2/files/upload", t, JSONObject().put("path", "/$name").put("mode", "overwrite").put("mute", true))
                c.doOutput = true; c.setFixedLengthStreamingMode(size)
                c.outputStream.use { copyWithProgress(file, it, alive, progress) }; Http.check(c); return
            }
            java.io.RandomAccessFile(file, "r").use { input ->
                val buf = ByteArray(1 shl 18)
                fun sendChunk(conn: HttpURLConnection, from: Long, len: Long) {
                    input.seek(from); conn.doOutput = true; conn.setFixedLengthStreamingMode(len)
                    conn.outputStream.use { o -> var left = len; while (left > 0) { alive.ensureActive(); val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; o.write(buf, 0, n); left -= n } }
                    Http.check(conn)
                }
                // «сеанс|скільки вже там» — з минулого заходу
                var session = mark.value?.substringBefore('|'); var off = mark.value?.substringAfter('|')?.toLongOrNull() ?: 0L
                if (session == null || off !in part..size) {
                    val start = content("https://content.dropboxapi.com/2/files/upload_session/start", t, JSONObject().put("close", false))
                    sendChunk(start, 0, part)
                    session = JSONObject(start.inputStream.bufferedReader().readText()).getString("session_id"); off = part; mark.value = "$session|$off"
                }
                progress(off.toFloat() / size)
                while (size - off > part) {
                    sendChunk(content("https://content.dropboxapi.com/2/files/upload_session/append_v2", t,
                        JSONObject().put("cursor", JSONObject().put("session_id", session).put("offset", off)).put("close", false)), off, part)
                    off += part; mark.value = "$session|$off"; progress(off.toFloat() / size)
                }
                sendChunk(content("https://content.dropboxapi.com/2/files/upload_session/finish", t, JSONObject()
                    .put("cursor", JSONObject().put("session_id", session).put("offset", off))
                    .put("commit", JSONObject().put("path", "/$name").put("mode", "overwrite").put("mute", true))), off, size - off)
                progress(1f)
            }
        }

        override suspend fun list(): List<RemoteCopy> {
            val j = Http.json("POST", "https://api.dropboxapi.com/2/files/list_folder", token(), JSONObject().put("path", ""))
            val arr = j.optJSONArray("entries") ?: return emptyList()
            return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optString(".tag") == "file" && it.optString("name").endsWith(".dvb") }.map {
                RemoteCopy(it.getString("id"), it.getString("name"), it.optLong("size"),
                    runCatching { java.time.Instant.parse(it.optString("server_modified")).toEpochMilli() }.getOrDefault(0L))
            }.sortedByDescending { it.name }
        }

        override suspend fun open(c: RemoteCopy): InputStream {
            // download — без тіла й без Content-Type, аргумент лише в заголовку
            return Resuming { at -> Http.part(Http.open("POST", "https://content.dropboxapi.com/2/files/download", kotlinx.coroutines.runBlocking { token() }).apply { setRequestProperty("Dropbox-API-Arg", Http.asciiJson(JSONObject().put("path", c.id))) }, at) }
        }

        override suspend fun delete(c: RemoteCopy) {
            Http.json("POST", "https://api.dropboxapi.com/2/files/delete_v2", token(), JSONObject().put("path", c.id))
        }
    }
}

/** Завантаження копії, яке переживає обриви: продовжує з того самого місця. Без цього відновлення гігабайтної копії на слабкому Wi‑Fi щоразу починалось спочатку. */
private class Resuming(private val from: (Long) -> InputStream) : InputStream() {
    private var s = from(0L); private var at = 0L; private var fails = 0
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (true) try {
            return s.read(b, off, len).also { if (it > 0) { at += it; fails = 0 } }
        } catch (e: java.io.IOException) {
            if (++fails > 6) throw e
            runCatching { s.close() }; Thread.sleep(1_000L shl fails.coerceAtMost(5))
            // «зачекайте» від сховища (429, 5xx) — такий самий обрив: одна відповідь не має губити гігабайти вже відновленого
            try { s = from(at) } catch (x: Exception) { if (fails >= 6 || x !is java.io.IOException && x !is Busy) throw x }
        }
    }
    override fun close() = s.close()
}

/** [alive] — роботу спинили: кидаємо файл одразу, а не дотягуємо гігабайти, яких уже ніхто не чекає. */
private fun copyWithProgress(file: File, out: java.io.OutputStream, alive: kotlin.coroutines.CoroutineContext, progress: (Float) -> Unit, from: Long = 0L) {
    val total = file.length().coerceAtLeast(1); var done = from; val buf = ByteArray(1 shl 16); var lastP = 0f
    file.inputStream().use { input ->
        input.channel.position(from)
        while (true) {
            alive.ensureActive()
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); done += n
            val p = done.toFloat() / total
            if (p - lastP > 0.01f) { progress(p); lastP = p }
        }
    }
    progress(1f)
}

/**
 * Відмова хмари: що сказати людині й що повідомити нам. Людині — саме [Said], а не «щось пішло не так»: «закінчилось місце» чи «підключіть заново» вона виправить сама.
 * А нашої вади не виправить і не розкаже: 25.12.2026 виявилось, що Google Drive API в проєкті не ввімкнено, копія на Диск не йшла ні в кого, — і жодного звіту.
 */
internal fun refusal(code: Int, body: String): Pair<Said, String?> {
    val why = Regex("\"(?:reason|error_summary|\\.tag)\"\\s*:\\s*\"([A-Za-z_/.]{3,60})").find(body)?.groupValues?.get(1) ?: "без причини"   // лише кодове слово хмари
    return when {
        body.contains("storageQuotaExceeded") || body.contains("insufficient_space") || code == 507 || code == 413 -> Said(L("У сховищі закінчилось місце")) to null
        code == 401 || body.contains("invalid_grant") || body.contains("expired_access_token") -> Said(L("Доступ до сховища закінчився — підключіть заново")) to null
        code == 429 || code >= 500 || body.contains("rateLimitExceeded") || body.contains("RateLimitExceeded") -> Busy(L("Сховище зараз не відповідає. Спробуйте за кілька хвилин")) to null
        body.contains("accessNotConfigured") || body.contains("SERVICE_DISABLED") || body.contains("has not been used") ->
            Said(L("Google Диск поки не приймає копій від Dvoie. Виправити це маємо ми, а не ви. Тим часом виберіть сховище «Папка»")) to "службу Google у проєкті вимкнено: HTTP $code $why"
        code == 403 -> Said(L("Сховище відмовило в доступі")) to "HTTP 403 $why"
        else -> Said(L("Помилка сховища {0}", code)) to "HTTP $code $why"
    }
}

/** Мінімальний HTTP для хмар (без зайвих бібліотек). */
private object Http {
    fun open(method: String, url: String, token: String?): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method; connectTimeout = 30_000; readTimeout = 120_000
        token?.let { setRequestProperty("Authorization", "Bearer $it") }
    }

    fun check(c: HttpURLConnection) {
        val code = c.responseCode
        if (code !in 200..299) {
            val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty().take(600)
            val (e, tell) = refusal(code, body); tell?.let { Repo.logError("backup-http", Tech(it)) }; throw e
        }
    }
    /** Вміст від [at]-го байта; сервер не вміє — пропускаємо початок самі. */
    fun part(c: HttpURLConnection, at: Long): InputStream {
        if (at > 0) c.setRequestProperty("Range", "bytes=$at-")
        check(c); val s = c.inputStream
        if (at > 0 && c.responseCode != 206) { var left = at; while (left > 0) { val n = s.skip(left); if (n <= 0) { if (s.read() < 0) throw java.io.EOFException(); left-- } else left -= n } }
        return s
    }

    fun json(method: String, url: String, token: String?, body: JSONObject? = null): JSONObject {
        val c = open(method, url, token)
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
        check(c)
        val text = c.inputStream.bufferedReader().readText()
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    fun form(url: String, params: Map<String, String>): JSONObject {
        val c = open("POST", url, null)
        c.doOutput = true; c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(params.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }.toByteArray()) }
        check(c)
        return JSONObject(c.inputStream.bufferedReader().readText())
    }

    /** Заголовок Dropbox-API-Arg має бути ASCII: не-латинські символи — як \\uXXXX. */
    fun asciiJson(j: JSONObject): String = buildString { j.toString().forEach { ch -> if (ch.code < 128) append(ch) else append("\\u%04x".format(ch.code)) } }
}
