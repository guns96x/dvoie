package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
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
    suspend fun upload(file: File, name: String, progress: (Float) -> Unit)
    suspend fun list(): List<RemoteCopy>
    suspend fun open(c: RemoteCopy): InputStream
    suspend fun delete(c: RemoteCopy)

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

        override suspend fun upload(file: File, name: String, progress: (Float) -> Unit) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            val doc = DocumentsContract.createDocument(cr, parent, "application/octet-stream", name) ?: error(L("Папка не дозволяє створити файл"))
            cr.openOutputStream(doc)?.use { out -> copyWithProgress(file, out, progress) } ?: error(L("Не вдалося записати у папку"))
        }

        override suspend fun list(): List<RemoteCopy> {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val out = ArrayList<RemoteCopy>()
            cr.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1) ?: continue
                    if (n.endsWith(".dvb")) out += RemoteCopy(c.getString(0), n, c.getLong(2), c.getLong(3))
                }
            }
            return out.sortedByDescending { it.name }
        }

        override suspend fun open(c: RemoteCopy): InputStream =
            cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c.id)) ?: error(L("Файл недоступний"))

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
            if (r.hasResolution()) error(L("Потрібно знову підключити Google Диск у налаштуваннях копії"))
            return r.accessToken ?: error(L("Google не видав доступ до Диска"))
        }

        private suspend fun folderId(t: String): String {
            val q = URLEncoder.encode("name = '$FOLDER' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", "UTF-8")
            val found = Http.json("GET", "https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&spaces=drive", t)
            found.optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { return it }
            return Http.json("POST", "https://www.googleapis.com/drive/v3/files?fields=id", t,
                JSONObject().put("name", FOLDER).put("mimeType", "application/vnd.google-apps.folder")).getString("id")
        }

        override suspend fun upload(file: File, name: String, progress: (Float) -> Unit) {
            val t = token()
            val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(folderId(t)))
            // відновлюване вивантаження: спершу отримуємо адресу сесії, потім шлемо файл потоком
            val init = Http.open("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable", t).apply {
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("X-Upload-Content-Type", "application/octet-stream")
                setRequestProperty("X-Upload-Content-Length", file.length().toString())
                doOutput = true; outputStream.use { it.write(meta.toString().toByteArray()) }
            }
            Http.check(init)
            val loc = init.getHeaderField("Location") ?: error(L("Google Диск не прийняв файл"))
            val put = (URL(loc).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"; doOutput = true; setFixedLengthStreamingMode(file.length())
                setRequestProperty("Content-Type", "application/octet-stream"); connectTimeout = 30_000; readTimeout = 120_000
            }
            put.outputStream.use { copyWithProgress(file, it, progress) }
            Http.check(put)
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
            val conn = Http.open("GET", "https://www.googleapis.com/drive/v3/files/${c.id}?alt=media", token())
            Http.check(conn); return conn.inputStream
        }

        override suspend fun delete(c: RemoteCopy) { Http.check(Http.open("DELETE", "https://www.googleapis.com/drive/v3/files/${c.id}", token())) }
    }

    // ---------------- Dropbox ----------------
    class Dropbox(private val ctx: Context) : BackupDest {
        companion object {
            val key: String get() = ua.dvoie.chat.BuildConfig.DROPBOX_KEY
            val available get() = key.isNotEmpty()
            val redirect get() = "db-$key://1/connect"
            private fun sp(ctx: Context) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)

            /** Адреса входу в Dropbox (PKCE): відкриваємо в браузері, відповідь прийде в [ua.dvoie.chat.DropboxAuthActivity]. */
            fun authUrl(ctx: Context): String {
                val verifier = Crypto.b64url(ByteArray(48).also { SecureRandom().nextBytes(it) })
                sp(ctx).edit().putString("dbxVerifier", verifier).apply()
                val challenge = Crypto.b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                return "https://www.dropbox.com/oauth2/authorize?client_id=$key&response_type=code&token_access_type=offline" +
                    "&code_challenge=$challenge&code_challenge_method=S256&redirect_uri=" + URLEncoder.encode(redirect, "UTF-8")
            }

            /** Обміняти код з браузера на постійний (refresh) токен. */
            suspend fun finishAuth(ctx: Context, code: String) {
                val verifier = sp(ctx).getString("dbxVerifier", null) ?: error(L("Почніть підключення Dropbox заново"))
                val j = Http.form("https://api.dropboxapi.com/oauth2/token", mapOf("code" to code, "grant_type" to "authorization_code",
                    "client_id" to key, "code_verifier" to verifier, "redirect_uri" to redirect))
                val refresh = j.optString("refresh_token").ifEmpty { error(L("Dropbox не видав доступ")) }
                sp(ctx).edit().putString("dbxRefresh", Crypto.b64e(Backup.wrap(refresh.toByteArray()))).remove("dbxVerifier").apply()
                Backup.setDest(ctx, Backup.Dest.DROPBOX)
            }

            fun connected(ctx: Context) = sp(ctx).getString("dbxRefresh", null) != null
            fun disconnect(ctx: Context) { sp(ctx).edit().remove("dbxRefresh").apply() }
        }

        private suspend fun token(): String {
            val enc = sp(ctx).getString("dbxRefresh", null) ?: error(L("Підключіть Dropbox у налаштуваннях копії"))
            val refresh = String(Backup.unwrap(Crypto.b64d(enc)))
            return Http.form("https://api.dropboxapi.com/oauth2/token", mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to key))
                .optString("access_token").ifEmpty { error(L("Dropbox відмовив — підключіть заново")) }
        }

        private fun content(url: String, t: String, arg: JSONObject) = Http.open("POST", url, t).apply {
            setRequestProperty("Dropbox-API-Arg", Http.asciiJson(arg)); setRequestProperty("Content-Type", "application/octet-stream")
        }

        override suspend fun upload(file: File, name: String, progress: (Float) -> Unit) {
            val t = token()
            val size = file.length()
            val part = 120L shl 20   // Dropbox приймає до 150 МБ за раз — більші файли шлемо сесією шматками
            if (size <= part) {
                val c = content("https://content.dropboxapi.com/2/files/upload", t, JSONObject().put("path", "/$name").put("mode", "overwrite").put("mute", true))
                c.doOutput = true; c.setFixedLengthStreamingMode(size)
                c.outputStream.use { copyWithProgress(file, it, progress) }; Http.check(c); return
            }
            file.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                fun sendChunk(conn: HttpURLConnection, len: Long) {
                    conn.doOutput = true; conn.setFixedLengthStreamingMode(len)
                    conn.outputStream.use { o -> var left = len; while (left > 0) { val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; o.write(buf, 0, n); left -= n } }
                    Http.check(conn)
                }
                val start = content("https://content.dropboxapi.com/2/files/upload_session/start", t, JSONObject().put("close", false))
                sendChunk(start, part)
                val session = JSONObject(start.inputStream.bufferedReader().readText()).getString("session_id")
                var off = part
                while (size - off > part) {
                    sendChunk(content("https://content.dropboxapi.com/2/files/upload_session/append_v2", t,
                        JSONObject().put("cursor", JSONObject().put("session_id", session).put("offset", off)).put("close", false)), part)
                    off += part; progress(off.toFloat() / size)
                }
                sendChunk(content("https://content.dropboxapi.com/2/files/upload_session/finish", t, JSONObject()
                    .put("cursor", JSONObject().put("session_id", session).put("offset", off))
                    .put("commit", JSONObject().put("path", "/$name").put("mode", "overwrite").put("mute", true))), size - off)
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
            val conn = Http.open("POST", "https://content.dropboxapi.com/2/files/download", token())
            conn.setRequestProperty("Dropbox-API-Arg", Http.asciiJson(JSONObject().put("path", c.id)))
            Http.check(conn); return conn.inputStream
        }

        override suspend fun delete(c: RemoteCopy) {
            Http.json("POST", "https://api.dropboxapi.com/2/files/delete_v2", token(), JSONObject().put("path", c.id))
        }
    }
}

private fun copyWithProgress(file: File, out: java.io.OutputStream, progress: (Float) -> Unit) {
    val total = file.length().coerceAtLeast(1); var done = 0L; val buf = ByteArray(1 shl 16); var lastP = 0f
    file.inputStream().use { input ->
        while (true) {
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n); done += n
            val p = done.toFloat() / total
            if (p - lastP > 0.01f) { progress(p); lastP = p }
        }
    }
    progress(1f)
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
            val body = runCatching { c.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty().take(300)
            error(when (code) {
                401 -> L("Доступ до сховища закінчився — підключіть заново")
                403 -> if (body.contains("accessNotConfigured") || body.contains("has not been used")) L("Google Drive API не ввімкнено в проєкті (див. посібник)") else L("Сховище відмовило в доступі")
                507, 413 -> L("У сховищі закінчилось місце")
                else -> L("Помилка сховища {0} {1}", code, body.take(120))
            })
        }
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
