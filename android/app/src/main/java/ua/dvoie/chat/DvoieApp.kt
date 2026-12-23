package ua.dvoie.chat

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import com.google.firebase.auth.auth
import com.google.firebase.firestore.firestore
import com.google.firebase.storage.storage
import kotlinx.coroutines.launch
import coil3.video.VideoFrameDecoder
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.push.Notifier

class DvoieApp : Application(), SingletonImageLoader.Factory {
    companion object {
        /** Застосунок працює з локальним сервером (лише debug). */
        var emu = false; private set
        /** Порт локальної бази: число у files/emu або 8080. */
        var emuDb = 8080; private set
    }

    override fun onCreate() {
        super.onCreate()
        // Debug-збірка з файлом files/emu — працює з локальним сервером (Firebase Emulator Suite), а не з продакшном.
        // Увімкнути: adb shell run-as ua.dvoie.chat touch files/emu (див. docs/TESTING.md)
        if (BuildConfig.DEBUG && java.io.File(filesDir, "emu").exists()) runCatching {
            val host = "10.0.2.2"
            emuDb = java.io.File(filesDir, "emu").readText().trim().toIntOrNull() ?: 8080
            com.google.firebase.Firebase.auth.useEmulator(host, 9099)
            com.google.firebase.Firebase.firestore.useEmulator(host, emuDb)
            com.google.firebase.Firebase.storage.useEmulator(host, 9199)
            emu = true
        }
        I18n.init(this)   // першим: решта ініціалізації вже може брати рядки мовою людини
        ua.dvoie.chat.data.CrashLog.install(this)
        ua.dvoie.chat.ui.Prefs.init(this)
        ua.dvoie.chat.ui.FastScreen.watch(this)
        ua.dvoie.chat.ui.PanelPrefs.init(this)
        ua.dvoie.chat.ui.Quiet.init(this)
        ua.dvoie.chat.data.Metrics.init(this)
        ua.dvoie.chat.ui.Agreement.init(this)
        ua.dvoie.chat.data.Blocks.init(this)
        ua.dvoie.chat.ui.Looks.init(this)
        ua.dvoie.chat.ui.Skins.init(this)
        runCatching { ua.dvoie.chat.signal.Sig.init(this) }
        ua.dvoie.chat.ui.StickerCache.init(this)
        ua.dvoie.chat.ui.AppLock.init(this)
        ua.dvoie.chat.ui.SoundFx.init(this)
        ua.dvoie.chat.media.AudioPlayer.init(this)
        ua.dvoie.chat.media.MediaFocus.init(this)
        ua.dvoie.chat.geo.Geo.init(this)
        ua.dvoie.chat.data.Reminders.channel(this)
        ua.dvoie.chat.music.Music.init(this)
        Crypto.init(this)
        Notifier.createChannels(this)
        ua.dvoie.chat.call.IncomingUi.createChannel(this)
        ua.dvoie.chat.call.CallManager.init(this)
        Repo.init(this)
        ua.dvoie.chat.call.Radio.init()
        ua.dvoie.chat.data.Net.init(this)
        // помічника ШІ прибрано (21.12.2026): ключ Gemini й згоди, що лишились від старих версій, стираємо з телефона
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { deleteSharedPreferences("transcribe"); deleteSharedPreferences("ai") } }
        // падіння з минулого запуску — у журнал помилок (коли буде вхід і мережа)
        Repo.scope.launch { kotlinx.coroutines.delay(8_000); ua.dvoie.chat.data.CrashLog.flush(this@DvoieApp) }
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.delay(30_000); runCatching { tidyCache() } }
        ua.dvoie.chat.ui.Capsules.schedule(this)
        ua.dvoie.chat.ui.Memories.init(this)
        ua.dvoie.chat.ui.Unheard.init(this)
        ua.dvoie.chat.data.BackOnline.init(this)
        ua.dvoie.chat.data.mesh.Mesh.init(this)
    }

    /**
     * Тимчасове, що пережило свою справу: знімки з камери й редактора (надіслане вже скопійовано в папку чатів), недокачане,
     * перші кадри кружечків, яких давно не бачили. Раніше лежало, доки Android сам не почистить кеш.
     */
    private fun tidyCache(now: Long = System.currentTimeMillis()) {
        val day = 86_400_000L
        fun old(f: java.io.File, days: Int) = f.isFile && now - f.lastModified() > days * day
        for ((dir, days) in listOf("camera" to 3, "edited" to 3, "backup" to 3, "rframes" to 30))
            cacheDir.resolve(dir).listFiles()?.forEach { if (old(it, days)) it.delete() }
        cacheDir.listFiles()?.forEach { f ->
            if ((f.name.startsWith("pack_") || f.name.startsWith("kb_") || f.name.endsWith(".enc") || f.name.endsWith(".dl")) && old(f, 3)) f.delete()
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // GIF KLIPY — лише з мережі й у пам'яті, не на диск (умови KLIPY); решта картинок — у кеші
                add(coil3.intercept.Interceptor { chain ->
                    val r = chain.request
                    if (!ua.dvoie.chat.data.Trust.mayLoad(r.data)) return@Interceptor coil3.request.ErrorResult(null, r, java.io.IOException("blocked image host"))
                    if (ua.dvoie.chat.ui.Klipy.media(r.data.toString()))
                        chain.withRequest(r.newBuilder().diskCachePolicy(coil3.request.CachePolicy.DISABLED).build()).proceed()
                    else chain.proceed()
                })
                add(VideoFrameDecoder.Factory())
                if (android.os.Build.VERSION.SDK_INT >= 28) add(coil3.gif.AnimatedImageDecoder.Factory()) else add(coil3.gif.GifDecoder.Factory())
            }
            .crossfade(true)
            .diskCache { coil3.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache").toOkioPath()).maxSizeBytes(150L * 1024 * 1024).build() }
            .build()
}
