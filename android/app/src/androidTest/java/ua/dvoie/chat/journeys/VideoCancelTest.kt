package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.media.Media
import java.io.File

/**
 * Скасування стиснення відео з фонового потоку не валить застосунок (diag 18–19.12, 2.18.1: `Transformer.cancel()`
 * з потоку робітника кидав виняток в `invokeOnCancellation`). Потрібне відео на емуляторі, інакше тест пропускається:
 *   ffmpeg -f lavfi -i testsrc2=size=1920x1080:rate=30 -t 20 -c:v libx264 -b:v 8M -pix_fmt yuv420p test1080.mp4
 *   adb push test1080.mp4 /sdcard/Android/data/ua.dvoie.chat/files/
 */
@RunWith(AndroidJUnit4::class)
class VideoCancelTest {
    @Test fun cancelCompressFromBackground(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val src = File(ctx.getExternalFilesDir(null), "test1080.mp4")
        assumeTrue("немає ${src.path}", src.exists())
        val out = File(ctx.cacheDir, "cancel_c.mp4")
        val job = launch(Dispatchers.Default) { Media.compressVideo(ctx, src, out, 1920, 1080, {}) }
        delay(1500)
        job.cancel()          // з потоку тесту, не з головного — як зупинка робітника
        job.join()
        delay(1500)           // скасування Transformer відкладено в головний потік — дати йому відпрацювати
        assertTrue(job.isCancelled)
        out.delete(); Unit
    }
}
