package ua.dvoie.chat.journeys

import android.Manifest
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.webrtc.IceCandidate
import org.webrtc.VideoSink
import ua.dvoie.chat.L
import ua.dvoie.chat.call.CallActivity
import ua.dvoie.chat.call.CallManager
import ua.dvoie.chat.call.CallSession
import ua.dvoie.chat.ui.Prefs
import java.util.concurrent.atomic.AtomicInteger

/** Голосовий дзвінок → відео посеред розмови: два справжні WebRTC-з'єднання одне з одним, камера емулятора, без сервера. */
class VideoSwitchTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext.applicationContext
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var a: CallSession   // дзвонить
    private lateinit var b: CallSession   // відповідає
    private val early = mutableListOf<IceCandidate>()
    private var bReady = false
    private var oldPeer = false           // «стара версія»: сигналів про відео не знає
    private var late: MutableList<JSONObject>? = null   // відповіді на пропозиції, які «ще в дорозі»

    private fun ice(j: JSONObject) = IceCandidate(j.optString("mid"), j.optInt("idx"), j.getString("c"))

    private fun toB(kind: String, j: JSONObject) = main.launch {
        when (kind) {
            "offer" -> { b.acceptIncoming(j.getString("sdp"), early.toList()); bReady = true }
            "ice" -> if (bReady) b.onIce(ice(j)) else early.add(ice(j))
            "hangup" -> b.hangup("remote")
            else -> if (!oldPeer) runCatching { b.onVideoSignal(kind, j) }   // у застосунку збій сигналу йде в журнал, а не валить розмову
        }
    }
    private fun toA(kind: String, j: JSONObject) = main.launch {
        if (kind == "reanswer") late?.let { it += j; return@launch }
        when (kind) {
            "answer" -> a.onAnswer(j.getString("sdp"))
            "ice" -> a.onIce(ice(j))
            "hangup" -> a.hangup("remote")
            else -> runCatching { a.onVideoSignal(kind, j) }
        }
    }

    private suspend fun until(what: String, sec: Int = 25, f: () -> Boolean) =
        assertTrue(what, withTimeoutOrNull(sec * 1000L) { while (!f()) delay(100); true } ?: false)

    /** Скільки кадрів прийде за [ms] (камера емулятора дає близько одного кадру за секунду). */
    private suspend fun frames(s: CallSession, ms: Long, enough: Int = Int.MAX_VALUE): Int {
        val n = AtomicInteger(); val sink = VideoSink { n.incrementAndGet() }
        val t = s.remoteVideo.value ?: return 0
        t.addSink(sink); withTimeoutOrNull(ms) { while (n.get() < enough) delay(100) }; t.removeSink(sink)
        return n.get()
    }
    private suspend fun seen(what: String, s: CallSession) = assertTrue(what, frames(s, 15_000, enough = 3) >= 3)

    private fun talk(body: suspend () -> Unit) = runBlocking {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach { inst.uiAutomation.grantRuntimePermission(ctx.packageName, it) }
        a = CallSession(ctx, "test", "bob", "vs", video = false, outgoing = true, wire = { k, j -> toB(k, j) })
        b = CallSession(ctx, "test", "alice", "vs", video = false, outgoing = false, wire = { k, j -> toA(k, j) })
        // екран дзвінка показує того, хто дзвонить
        val f = CallManager::class.java.getDeclaredField("_session").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(CallManager) as MutableStateFlow<CallSession?>).value = a
        ActivityScenario.launch<CallActivity>(Intent(ctx, CallActivity::class.java)).use {
            try {
                withContext(Dispatchers.Main) { a.startOutgoing() }
                until("голос з'єднався") { a.phase.value == CallSession.Phase.Active && b.phase.value == CallSession.Phase.Active }
                assertFalse(a.cameraOn.value || a.remoteCamera.value || b.cameraOn.value || b.remoteCamera.value)
                body()
            } finally { withContext(Dispatchers.Main) { a.hangup("hangup"); b.hangup("remote") } }
        }
    }

    private suspend fun cam(s: CallSession, on: Boolean) = withContext(Dispatchers.Main) { s.setCamera(on) }

    /** Вмикає той, хто дзвонив; потім вимикає, і показує вже другий — без нових переговорів. */
    @Test fun callerFirst() = talk {
        cam(a, true)
        until("другий бачить відео") { b.remoteCamera.value && b.remoteVideo.value != null }
        seen("кадри дійшли", b)
        assertFalse("чужа камера сама не ввімкнулась", b.cameraOn.value)
        delay(HOLD)
        cam(a, false)
        until("другий знає, що відео вимкнено") { !b.remoteCamera.value }
        delay(1500); assertEquals("камера справді мовчить", 0, frames(b, 4000))
        cam(b, true)
        until("тепер видно другого") { a.remoteCamera.value && a.remoteVideo.value != null }
        seen("кадри дійшли назад", a)
        delay(HOLD)
        cam(b, false); until("вимкнув") { !a.remoteCamera.value }
        cam(a, true); until("знову ввімкнув") { b.remoteCamera.value }
        seen("і знову кадри", b)
    }

    /** Першим вмикає той, хто відповідав: просить того, хто дзвонив, додати канал. */
    @Test fun calleeFirst() = talk {
        cam(b, true)
        until("той, хто дзвонив, бачить відео") { a.remoteCamera.value && a.remoteVideo.value != null }
        seen("кадри дійшли", a)
        assertFalse(a.cameraOn.value)
        assertEquals("розмова триває", CallSession.Phase.Active, a.phase.value)
    }

    /** Стара версія в співрозмовника: камера вимикається, розмова голосом триває, людина бачить чому. */
    @Test fun oldVersion() { oldPeer = true; talk {
        cam(a, true)
        until("повернулись до голосу", 25) { !a.cameraOn.value && a.notice.value != null }
        assertEquals(CallSession.Phase.Active, a.phase.value)
    } }

    /**
     * Обрив у голосовій розмові: обоє просять новий шлях майже водночас, а відповідь на першу пропозицію ще в дорозі. Раніше друга виходила з іншим номером відеодоріжки,
     * співрозмовник її відхиляв — і так до «З'єднання втрачено». Після відновлення в розмові все працює, зокрема відео.
     */
    @Test fun twoOffersInARow() = talk {
        val held = mutableListOf<JSONObject>().also { late = it }; val again = JSONObject().put("n", 0)
        withContext(Dispatchers.Main) { a.onVideoSignal("vagain", again) }; until("перша відповідь у дорозі") { held.size == 1 }
        withContext(Dispatchers.Main) { a.onVideoSignal("vagain", again) }; until("і на другу теж відповіли", 10) { held.size == 2 }
        late = null; held.forEach { toA("reanswer", it).join() }
        assertEquals(CallSession.Phase.Active, a.phase.value); cam(b, true)
        until("той, хто дзвонив, бачить відео") { a.remoteCamera.value && a.remoteVideo.value != null }; seen("кадри дійшли", a)
    }

    private fun sh(cmd: String) = inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    private fun all(n: android.view.accessibility.AccessibilityNodeInfo): List<android.view.accessibility.AccessibilityNodeInfo> = listOf(n) + (0 until n.childCount).mapNotNull { n.getChild(it) }.flatMap { all(it) }
    private fun press(text: String): Boolean = inst.uiAutomation.windows.mapNotNull { it.root }.flatMap { all(it) }.filter { it.text?.toString() == text }.any { n ->   // Compose пошуку за текстом не вміє — обходимо самі
        generateSequence(n) { it.parent }.firstOrNull { it.isClickable }?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true }
    private suspend fun shape(s: CallSession): Pair<Int, Int> {   // розмір кадру, який справді дійшов
        var r = 0 to 0; val sink = VideoSink { r = it.rotatedWidth to it.rotatedHeight }; val t = s.remoteVideo.value ?: return r
        t.addSink(sink); withTimeoutOrNull(5000) { while (r.first == 0) delay(50) }; t.removeSink(sink); return r
    }
    private suspend fun share() { until("кнопка показу", 10) { press(L("Показати екран")) }; until("показ пішов", 20) { a.sharing.value } }

    /** Показ екрана: справжня кнопка, справжнє захоплення; поворот, зупинка зі сповіщення, удруге, перехід на камеру. Згоду системи дає appops — її вікно перевіряється руками. */
    @Test fun screen() = talk {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        sh("appops set ${ctx.packageName} PROJECT_MEDIA allow"); val names = Prefs.notifLevel()
        try {
            share()
            until("другий знає, що це екран") { b.remoteCamera.value && b.remoteScreen.value && b.remoteVideo.value != null }
            seen("кадри дійшли, хоч екран стоїть", b); assertFalse("камера не ввімкнулась", a.cameraOn.value || b.cameraOn.value)
            assertEquals("чужі імена в сповіщеннях сховано", 2, Prefs.notifLevel())
            shape(b).let { (w, h) -> assertTrue("сторч: $w×$h", h > w) }
            inst.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90)
            withTimeoutOrNull(15_000) { while (shape(b).let { (w, h) -> w <= h }) delay(300) }
            shape(b).let { (w, h) -> assertTrue("набік після повороту: $w×$h", w > h) }
            inst.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_FREEZE_0)
            ctx.sendBroadcast(Intent(ctx, ua.dvoie.chat.call.CallActionReceiver::class.java).setAction("unshare"))
            until("другий знає, що показ скінчився") { !b.remoteCamera.value && !b.remoteScreen.value }
            delay(1500); assertEquals("екран більше не йде", 0, frames(b, 3000)); assertEquals(names, Prefs.notifLevel())
            assertEquals("розмова триває", CallSession.Phase.Active, a.phase.value)
            share(); until("удруге теж") { b.remoteScreen.value }; seen("кадри вдруге", b)
            cam(a, true); until("камера замість екрана") { b.remoteCamera.value && !b.remoteScreen.value }; assertFalse(a.sharing.value); seen("кадри камери", b)
            share(); until("екран замість камери") { b.remoteScreen.value }; assertFalse(a.cameraOn.value)
            withContext(Dispatchers.Main) { a.stopScreen() }; until("камера повернулась сама") { a.cameraOn.value && b.remoteCamera.value && !b.remoteScreen.value }; seen("і йде", b)
        } finally { inst.uiAutomation.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE); sh("appops set ${ctx.packageName} PROJECT_MEDIA default") }
    }

    /** Дивимось чужий екран: кнопки самі ховаються, дотик їх повертає, подвійний — збільшує; показ скінчився — усе як було. */
    @Test fun watching() = talk {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        // serviceInfo = … скидає збережений системою список вузлів: інакше читали б вчорашній екран
        fun seen(text: String) = inst.uiAutomation.run { serviceInfo = serviceInfo; windows }.mapNotNull { it.root }.flatMap { all(it) }.any { it.text?.toString() == text }
        suspend fun scr(on: Boolean, n: Int) = withContext(Dispatchers.Main) { a.onVideoSignal("cam", JSONObject().put("cam", true).put("scr", on).put("n", n)) }
        cam(b, true); until("видно другого") { a.remoteCamera.value && a.remoteVideo.value != null }; scr(true, 1000)
        until("видно, що це екран", 5) { seen(L("Показує свій екран")) }; until("кнопки сховались", 10) { !seen(L("Завершити")) }
        val m = ctx.resources.displayMetrics; val x = m.widthPixels / 2; val y = m.heightPixels / 2
        sh("input tap $x $y"); until("дотик повернув кнопки", 5) { seen(L("Завершити")) }
        val z = ua.dvoie.chat.ui.Zoom.last?.get()!!; assertFalse(z.on)
        repeat(3) { if (!z.on) { doubleTap(x.toFloat(), y.toFloat()); delay(800) } }; assertTrue("подвійний дотик збільшив: ${z.scale}", z.on)
        scr(false, 1001); until("камера — кнопки вже не ховаються", 5) { seen(L("Завершити")) }; delay(6000); assertTrue(seen(L("Завершити")))
    }
    private fun doubleTap(x: Float, y: Float) = repeat(2) {
        val t = android.os.SystemClock.uptimeMillis()
        for (act in intArrayOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) inst.uiAutomation.injectInputEvent(
            android.view.MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), act, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }, true)
        Thread.sleep(80)
    }

    private suspend fun offerOf(id: String): String {   // справжня пропозиція від «іншого телефона»
        var sdp = ""; val x = CallSession(ctx, "test", "me", id, video = false, outgoing = true, wire = { k, j -> if (k == "offer") sdp = j.getString("sdp") })
        withContext(Dispatchers.Main) { x.startOutgoing() }; withContext(Dispatchers.Main) { x.hangup("remote") }; return sdp
    }
    private suspend fun sig(kind: String, id: String, j: JSONObject = JSONObject()) = withContext(Dispatchers.Main) { CallManager.dispatch("test", "bob", kind, id, false, System.currentTimeMillis(), j) }

    /** Дзвонять одне одному водночас. Стара версія на наш дзвінок відповідає «зайнято», а сама дзвонить нам: приймаємо її дзвінок, а не показуємо обом «Зайнято». */
    @Test fun callingEachOther() = runBlocking {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach { inst.uiAutomation.grantRuntimePermission(ctx.packageName, it) }
        val his = offerOf("his"); val f = CallManager::class.java.getDeclaredField("_session").apply { isAccessible = true }
        a = CallSession(ctx, "test", "bob", "mine", video = false, outgoing = true, wire = { _, _ -> })
        @Suppress("UNCHECKED_CAST") (f.get(CallManager) as MutableStateFlow<CallSession?>).value = a
        try {
            withContext(Dispatchers.Main) { a.startOutgoing() }; sig("offer", "his", JSONObject().put("sdp", his))
            assertEquals("наш дзвінок ще триває", "mine", CallManager.session.value?.callId); assertEquals(null, CallManager.incoming.value)
            sig("busy", "mine"); until("прийняли його дзвінок", 5) { CallManager.session.value?.callId == "his" }
            assertEquals(CallSession.Phase.Ended, a.phase.value); until("з'єднуємось", 5) { CallManager.session.value?.phase?.value == CallSession.Phase.Connecting }
        } finally { withContext(Dispatchers.Main) { CallManager.session.value?.hangup("remote"); a.hangup("remote") } }
    }

    /** У співрозмовника застосунок упав, і він набирає знову, поки ми рятуємо стару розмову: дзвонить, а не «Зайнято». */
    @Test fun redialReplacesDeadCall() = talk {
        sig("offer", "again", JSONObject().put("sdp", "x")); assertEquals(CallSession.Phase.Ended, a.phase.value); assertEquals("again", CallManager.incoming.value?.callId)
        sig("hangup", "again"); assertEquals(null, CallManager.incoming.value)
    }

    private companion object { val HOLD = (InstrumentationRegistry.getArguments().getString("hold") ?: "0").toLong() }
}
