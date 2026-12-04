package ua.dvoie.chat

import android.app.Application
import coil.ImageLoader
import kotlinx.coroutines.launch
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.push.Notifier

class DvoieApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        I18n.init(this)   // першим: решта ініціалізації вже може брати рядки мовою людини
        ua.dvoie.chat.data.CrashLog.install(this)
        ua.dvoie.chat.ui.Prefs.init(this)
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
        ua.dvoie.chat.data.Net.init(this)
        // падіння з минулого запуску — у журнал помилок (коли буде вхід і мережа)
        Repo.scope.launch { kotlinx.coroutines.delay(8_000); ua.dvoie.chat.data.CrashLog.flush(this@DvoieApp) }
        ua.dvoie.chat.ui.Capsules.schedule(this)
        ua.dvoie.chat.ui.Memories.init(this)
        ua.dvoie.chat.data.BackOnline.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
                if (android.os.Build.VERSION.SDK_INT >= 28) add(coil.decode.ImageDecoderDecoder.Factory()) else add(coil.decode.GifDecoder.Factory())
            }
            .crossfade(true)
            .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache")).maxSizeBytes(300L * 1024 * 1024).build() }
            .build()
}
