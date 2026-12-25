package ua.dvoie.chat.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** Знімки бази приходять швидше, ніж обробляються: останній має перемогти, двоє на одному ключі — ніколи водночас, а чужий ключ не чекає. */
class LatestTest {
    @Test fun lastWinsAndNeverTogether() = runBlocking {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default); val l = Latest(s); val done = Collections.synchronizedList(ArrayList<Int>()); val now = AtomicInteger(); val most = AtomicInteger()
        for (i in 1..200) { l.post("a") { most.accumulateAndGet(now.incrementAndGet(), ::maxOf); delay(3); done += i; now.decrementAndGet() }; if (i % 20 == 0) delay(5) }
        withTimeout(10_000) { while (done.lastOrNull() != 200) delay(5) }
        assertEquals("по одному", 1, most.get()); assertEquals("порядок не порушено", done.sorted(), done.toList()); assertTrue("проміжні пропущено: ${done.size}", done.size < 200)
    }

    @Test fun keysDoNotWaitForEachOther() = runBlocking {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default); val l = Latest(s); val b = AtomicInteger()
        l.post("a") { delay(5_000) }; l.post("b") { b.set(1) }
        withTimeout(2_000) { while (b.get() == 0) delay(5) }
    }

    @Test fun failureDoesNotStopTheQueue() = runBlocking {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default); val bad = AtomicInteger(); val l = Latest(s) { bad.incrementAndGet() }; val ok = AtomicInteger()
        l.post("a") { error("збій") }; delay(50); l.post("a") { ok.set(1) }
        withTimeout(2_000) { while (ok.get() == 0) delay(5) }; assertEquals(1, bad.get())
    }
}
