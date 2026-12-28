package ua.dvoie.chat.call

import android.app.Activity
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoTrack

/**
 * Екран телефона як відеодоріжка дзвінка. Своє, а не ScreenCapturerAndroid із WebRTC: та на поворот екрана створює другий віртуальний екран із того самого дозволу,
 * а Android 14+ за це кидає SecurityException. Тут екран один і лише міняє розмір.
 *
 * Створювати, коли служба дзвінка вже працює з типом mediaProjection ([CallService]): раніше Android не дасть.
 * [onStop] — показ спинила система чи людина з рядка стану; приходить не в головному потоці.
 */
internal class ScreenCapture(private val ctx: Context, f: PeerConnectionFactory, consent: Intent, private val onStop: () -> Unit) {
    private val helper = SurfaceTextureHelper.create("DvoieScreen", Rtc.egl.eglBaseContext)
    // isScreencast: на слабкому зв'язку падає частота кадрів, а не різкість — текст лишається читабельним
    private val source = f.createVideoSource(true)
    val track: VideoTrack = f.createVideoTrack("s1", source)
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var surface: Surface? = null
    private var size = 0 to 0
    @Volatile private var closed = false
    private var lastAt = 0L

    private val ear = object : MediaProjection.Callback() {
        override fun onStop() { if (!closed) this@ScreenCapture.onStop() }
        // Android 14+: повернули екран або ділимось одним застосунком, і його вікно інше
        override fun onCapturedContentResize(width: Int, height: Int) = resize(width, height)
    }
    private val turned = object : ComponentCallbacks {   // до Android 14 про поворот каже лише система
        override fun onConfigurationChanged(c: Configuration) { val (w, h) = real(); helper.handler.post { resize(w, h) } }
        @Deprecated("Deprecated in Java") override fun onLowMemory() {}
    }
    /** Екран не міняється — кадрів немає, і той, хто щойно під'єднався чи втратив пакети, дивився б у чорне. Раз на секунду повторюємо останній. */
    private val again = object : Runnable {
        override fun run() { if (closed) return; if (lastAt > 0 && SystemClock.elapsedRealtime() - lastAt > 900) helper.forceFrame(); helper.handler.postDelayed(this, 1000) }
    }

    init {
        try {
            val p = ctx.getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent) ?: error("MediaProjection: null")
            projection = p; p.registerCallback(ear, helper.handler)
            size = real().let { (w, h) -> fit(w, h) }
            helper.setTextureSize(size.first, size.second)
            source.adaptOutputFormat(org.webrtc.VideoSource.AspectRatio.UNDEFINED, null, org.webrtc.VideoSource.AspectRatio.UNDEFINED, null, 30)   // екрани на 120 Гц: співрозмовникові стільки кадрів не треба
            source.capturerObserver.onCapturerStarted(true)
            helper.startListening { fr ->
                lastAt = SystemClock.elapsedRealtime()
                source.capturerObserver.onFrameCaptured(VideoFrame(fr.buffer, fr.rotation, System.nanoTime()))   // час свій: повторений кадр зі старим часом кодер відкинув би
            }
            surface = Surface(helper.surfaceTexture)
            display = p.createVirtualDisplay("Dvoie", size.first, size.second, dpi(), DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null)
            if (Build.VERSION.SDK_INT < 34) ctx.registerComponentCallbacks(turned)
            helper.handler.postDelayed(again, 1000)
        } catch (e: Throwable) { close(); throw e }
    }

    @Suppress("DEPRECATION")
    private fun real(): Pair<Int, Int> { val p = android.graphics.Point(); ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p); return p.x to p.y }
    private fun dpi() = ctx.resources.displayMetrics.densityDpi

    private fun resize(w: Int, h: Int) {
        val to = fit(w, h); if (closed || to == size || w <= 0 || h <= 0) return
        size = to
        runCatching { helper.setTextureSize(to.first, to.second); display?.resize(to.first, to.second, dpi()) }.onFailure { ua.dvoie.chat.data.Repo.logError("screen-turn", it) }
    }

    /** Після того, як доріжку зняли з передавача (або закрили з'єднання). */
    fun close() {
        if (closed) return
        closed = true
        runCatching { ctx.unregisterComponentCallbacks(turned) }
        runCatching { helper.stopListening() }
        runCatching { display?.release() }; runCatching { projection?.unregisterCallback(ear) }; runCatching { projection?.stop() }; runCatching { surface?.release() }
        runCatching { source.capturerObserver.onCapturerStopped() }
        runCatching { track.dispose() }; runCatching { source.dispose() }; runCatching { helper.dispose() }
    }

    companion object {
        /** Довгий бік — до 1920, обидва кратні 16 (апаратні кодери інших не беруть). */
        internal fun fit(w: Int, h: Int, max: Int = 1920): Pair<Int, Int> {
            val k = minOf(1f, max / maxOf(w, h, 1).toFloat())
            fun r(v: Int) = ((v * k / 16).toInt() * 16).coerceAtLeast(16)
            return r(w) to r(h)
        }
    }
}
