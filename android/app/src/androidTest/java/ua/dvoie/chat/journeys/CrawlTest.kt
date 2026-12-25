package ua.dvoie.chat.journeys

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Repo
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Файл іде надто повільно — спиняємо й одразу шлемо легку копію. Про скасування SDK Сховища каже своїм винятком, а не CancellationException:
 * і то не одразу, а коли дотягне поточний шматок. Замість легкої копії надсилання вважалось невдалим, і кружечок чекав повтору (звіти з 2.23.2 від двох людей, 25.12.2026). Сценарій 34 вмикає «повільно» ще до
 * надсилання, тож цього не бачив. Тут — справжнє вивантаження на сервер, який приймає з'єднання й мовчить.
 */
@RunWith(AndroidJUnit4::class)
class CrawlTest {
    @Test fun stoppedForSlownessIsNotAFailure() {
        val deaf = ServerSocket(0); val open = ArrayList<java.net.Socket>()
        thread(isDaemon = true) { runCatching { while (true) synchronized(open) { open }.add(deaf.accept()) } }
        val f = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "crawl.bin").apply { writeBytes(ByteArray(300_000)) }
        try {
            // окреме сховище: адреса сервера — лише для нього, справжнього не чіпаємо
            val task = FirebaseStorage.getInstance("gs://dvoie-crawl-test").apply { useEmulator("127.0.0.1", deaf.localPort) }.reference.child("x").putFile(Uri.fromFile(f)); val slow = CompletableDeferred<Unit>(); var at = 0L
            val e = runBlocking { launch { delay(2_000); at = System.currentTimeMillis(); slow.complete(Unit); task.cancel() }
                runCatching { withTimeout(20_000) { Repo.uploaded(task, slow) } }.exceptionOrNull() }
            assertTrue("скасоване через повільність має вести до легкої копії, а маємо $e", e is Repo.TooSlow); assertTrue("і то негайно", System.currentTimeMillis() - at < 3_000)
        } finally { runCatching { deaf.close() }; open.forEach { runCatching { it.close() } }; f.delete() }
    }
}
