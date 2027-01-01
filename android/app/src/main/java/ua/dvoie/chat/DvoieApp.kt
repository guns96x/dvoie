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

class DvoieApp : Application(), SingletonImageLoader.Factory, androidx.work.Configuration.Provider {
    companion object {
        /** Застосунок працює з локальним сервером (лише debug). */
        var emu = false; private set
        /** Порт локальної бази: число у files/emu або 8080. */
        var emuDb = 8080; private set
        /** Хмарні функції: перевірка на локальному сервері не має стукати у справжній (28.12: 431 із 459 запитів iceServers за тиждень — відмови 401). */
        val functions get() = if (emu) "http://10.0.2.2:5001/dvoie-chat-1611/europe-central2" else "https://europe-central2-dvoie-chat-1611.cloudfunctions.net"
        /** Локальна база для щойно створеного з'єднання (після виходу з акаунта воно нове); у справжній збірці — нічого. */
        fun pointToEmu() { if (emu) com.google.firebase.Firebase.firestore.useEmulator("10.0.2.2", emuDb) }
    }

    override fun onCreate() {
        super.onCreate()
        // екран відновлення живе в окремому процесі: там — лише мова й збережені звіти
        if (processName(this).endsWith(":recovery")) { I18n.init(this); ua.dvoie.chat.data.Reports.peek(this); return }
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
        // Телефон щойно ввімкнули, код екрана ще не введено: налаштування, база й ключі зашифровані, і саме звернення до них валить застосунок (Android 17, 24.12.2026).
        // Нічого не чіпаємо; розблокували — цей порожній процес закінчуємо, далі система запустить справжній
        if (!getSystemService(android.os.UserManager::class.java).isUserUnlocked) {
            registerReceiver(object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: android.content.Intent) { Runtime.getRuntime().exit(0) } }, android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED))
            return
        }
        I18n.init(this)   // першим: решта ініціалізації вже може брати рядки мовою людини
        ua.dvoie.chat.data.CrashLog.install(this)
        ua.dvoie.chat.data.Reports.init(this)
        // Падає щоразу на старті: MainActivity покаже RecoveryActivity. Решту все одно підіймаємо, наскільки вийде: процес могло розбудити
        // сповіщення чи нагадування, і без цього воно впало б само — і так знову й знову, доки людина не відкриє застосунок.
        if (ua.dvoie.chat.data.Reports.looping) runCatching { up() }.onFailure { ua.dvoie.chat.data.Reports.add(ua.dvoie.chat.data.Reports.CRASH, "start", it.toString(), it.stackTraceToString()) }
        else up()
    }

    private fun up() {
        kotlin.concurrent.thread(name = "dbkey") { runCatching { ua.dvoie.chat.data.DbCrypt.warm(this) } }   // хто прийде раніше — дочекається на тому ж замку
        ua.dvoie.chat.ui.Prefs.init(this)
        ua.dvoie.chat.ui.FastScreen.watch(this)
        ua.dvoie.chat.ui.PanelPrefs.init(this)
        ua.dvoie.chat.ui.Quiet.init(this)
        ua.dvoie.chat.data.Metrics.init(this)
        ua.dvoie.chat.ui.Agreement.init(this)
        ua.dvoie.chat.data.Blocks.init(this)
        ua.dvoie.chat.ui.Looks.init(this)
        ua.dvoie.chat.ui.Skins.init(this)
        // ключі Signal відкриває апаратне сховище (десятки мілісекунд) — не в потоці екрана; кому потрібні раніше, дочекається на тому ж замку
        ua.dvoie.chat.signal.Sig.open(this)
        ua.dvoie.chat.ui.StickerCache.init(this)
        ua.dvoie.chat.ui.AppLock.init(this)
        ua.dvoie.chat.media.AudioPlayer.init(this)
        ua.dvoie.chat.media.MediaFocus.init(this)
        ua.dvoie.chat.data.Reminders.channel(this)
        ua.dvoie.chat.music.Music.init(this)
        Crypto.init(this)
        Notifier.createChannels(this)
        ua.dvoie.chat.call.IncomingUi.createChannel(this)
        ua.dvoie.chat.call.CallManager.init(this)
        Repo.init(this)
        ua.dvoie.chat.ui.Names.watch()
        ua.dvoie.chat.call.Radio.init()
        ua.dvoie.chat.data.Net.init(this)
        ua.dvoie.chat.data.Invite.init(this)
        ua.dvoie.chat.ui.Window.watch(this); ua.dvoie.chat.ui.News.init(this)
        // помічника ШІ прибрано (21.12.2026): ключ Gemini й згоди, що лишились від старих версій, стираємо з телефона
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { deleteSharedPreferences("transcribe"); deleteSharedPreferences("ai") } }
        // падіння, зависання й нестача пам'яті з минулого запуску — у звіти (підуть, щойно є вхід і мережа)
        Repo.scope.launch { kotlinx.coroutines.delay(3_000); ua.dvoie.chat.data.Reports.collect() }
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.delay(30_000); runCatching { tidyCache() }; runCatching { ua.dvoie.chat.data.Space.auto(this@DvoieApp) } }
        // самі вибори людини — тут і одразу: пуш, що розбудив застосунок, уже питає, чи можна казати «знову на зв'язку»
        ua.dvoie.chat.ui.Memories.init(this); ua.dvoie.chat.ui.Unheard.init(this); ua.dvoie.chat.data.BackOnline.init(this)
        // розкладам WorkManager головний потік ні до чого: перше звернення до нього — десятки мілісекунд
        kotlin.concurrent.thread(name = "works", priority = Thread.MIN_PRIORITY) {
            runCatching { ua.dvoie.chat.ui.Capsules.schedule(this) }; runCatching { ua.dvoie.chat.ui.Memories.plan(this) }
            runCatching { ua.dvoie.chat.ui.Unheard.plan(this) }; runCatching { ua.dvoie.chat.data.BackOnline.plan(this) }
        }
        ua.dvoie.chat.data.mesh.Mesh.init(this)
    }

    private fun processName(ctx: android.content.Context): String =
        if (android.os.Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000') }.getOrDefault(ctx.packageName)

    /**
     * Тимчасове, що пережило свою справу: знімки з камери й редактора (надіслане вже скопійовано в папку чатів), недокачане,
     * перші кадри кружечків, яких давно не бачили. Раніше лежало, доки Android сам не почистить кеш.
     */
    private fun tidyCache(now: Long = System.currentTimeMillis()) {
        val day = 86_400_000L
        fun old(f: java.io.File, days: Int) = f.isFile && now - f.lastModified() > days * day
        for ((dir, days) in listOf("camera" to 3, "edited" to 3, "backup" to 3, "rframes" to 30))
            cacheDir.resolve(dir).listFiles()?.forEach { if (old(it, days)) it.delete() }
        cacheDir.resolve("shared").listFiles()?.forEach { if (now - it.lastModified() > 3 * day) it.deleteRecursively() }   // поділене з кількома чатами
        ua.dvoie.chat.data.Halves.tidy(this)
        cacheDir.listFiles()?.forEach { f ->
            if ((f.name.startsWith("pack_") || f.name.startsWith("kb_") || f.name.endsWith(".enc") || f.name.endsWith(".dl")) && old(f, 3)) f.delete()
        }
    }

    override val workManagerConfiguration: androidx.work.Configuration get() = androidx.work.Configuration.Builder().build()

    /** Застосунок у фоні, а системі бракує пам'яті: віддаємо кеші картинок самі, інакше вона вб'є процес цілком. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) runCatching { ua.dvoie.chat.ui.MediaPrefetch.clear(); ua.dvoie.chat.ui.RoundFrames.clear() }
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
