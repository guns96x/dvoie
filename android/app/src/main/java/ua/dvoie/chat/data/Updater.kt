package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Оновлення без Play Market: застосунок читає version.json із нашого сайту,
 * завантажує новий APK, звіряє SHA-256 і відкриває системне встановлення.
 * Android сам перевіряє, що APK підписаний тим самим ключем, тож підмінити оновлення не вийде.
 */
object Updater {
    private const val BASE = "https://dvoie-chat-1611.web.app"

    data class Info(val code: Int, val name: String, val url: String, val sha256: String, val notes: String)

    sealed class State {
        data object Idle : State()
        data object Checking : State()
        data object UpToDate : State()
        data class Available(val info: Info) : State()
        data class Downloading(val info: Info, val progress: Float) : State()
        data class Ready(val info: Info, val file: File) : State()
        data class Failed(val info: Info?, val message: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state = _state.asStateFlow()

    val currentName: String get() = BuildConfig.VERSION_NAME

    /** Сторінка Dvoie в Google Play (поле «play» у version.json): сайтова версія пропонує перейти туди. */
    val playUrl = MutableStateFlow<String?>(null)

    suspend fun check(): Info? = withContext(Dispatchers.IO) {
        if (ua.dvoie.chat.BuildConfig.PLAY) return@withContext null   // у Google Play оновлює сам Play
        val busy = _state.value
        if (busy is State.Downloading || busy is State.Ready) return@withContext (busy as? State.Ready)?.info
        _state.value = State.Checking
        try {
            val c = URL("$BASE/version.json?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000; c.useCaches = false
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            playUrl.value = j.optString("play").takeIf { it.startsWith("https://play.google.com/") }
            val info = Info(
                j.getInt("versionCode"), j.getString("versionName"),
                j.getString("url").let { if (it.startsWith("http")) it else "$BASE/$it" },
                j.getString("sha256").lowercase(), j.optString("notes")
            )
            if (info.code > BuildConfig.VERSION_CODE) { _state.value = State.Available(info); info }
            else { _state.value = State.UpToDate; null }
        } catch (e: Exception) {
            _state.value = State.Idle
            null
        }
    }

    suspend fun download(ctx: Context, info: Info) = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (!it.name.contains("-${info.code}.")) it.delete() }
        val f = File(dir, "Dvoie-${info.code}.apk")
        try {
            _state.value = State.Downloading(info, 0f)
            val c = URL(info.url).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 20000; c.useCaches = false
            val total = c.contentLengthLong.takeIf { it > 0 } ?: -1L
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var lastReport = 0L
            c.inputStream.use { inp ->
                f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total > 0 && done - lastReport > 256 * 1024) {
                            lastReport = done
                            _state.value = State.Downloading(info, done / total.toFloat())
                        }
                    }
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (sha != info.sha256) {
                f.delete()
                _state.value = State.Failed(info, L("Файл пошкоджено під час завантаження. Спробуйте ще раз."))
                return@withContext
            }
            _state.value = State.Ready(info, f)
        } catch (e: Exception) {
            f.delete()
            _state.value = State.Failed(info, L("Не вдалося завантажити: {0}", e.message))
        }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    /** Дозвіл "Встановлювати невідомі застосунки" саме для Dvoie (потрібен один раз). */
    fun openInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        @Suppress("DEPRECATION")
        val i = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        ctx.startActivity(i)
    }

    fun reset() { _state.value = State.Idle }
}
