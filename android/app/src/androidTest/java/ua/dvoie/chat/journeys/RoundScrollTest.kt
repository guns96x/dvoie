package ua.dvoie.chat.journeys

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.RoundPlayer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Кружечок грає, а чат гортають — навіть пальцем через сам кружечок: відтворення не відскакує назад; перемотка — лише за крапку.
 * Без правила Compose: воно веде кадри власним годинником, а тут екран має жити сам (дотики — системні).
 */
@RunWith(AndroidJUnit4::class)
class RoundScrollTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val dp = inst.targetContext.resources.displayMetrics.density
    private fun sh(cmd: String) { inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }
    private fun swipe(x: Int, y0: Int, y1: Int) = sh("input swipe $x $y0 $x $y1 150")
    private val st get() = RoundPlayer.state.value

    private fun until(what: String, ms: Long = 20_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { assertTrue("$what: $st", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    /** Елемент на екрані з таким підписом (чи описом) — найвищий із тих, що не під шапкою. Беремо із семантики Compose напряму: дерево доступності під живим відео зависає. */
    private fun find(label: String): Rect? {
        val out = ArrayList<Rect>()
        fun walk(n: SemanticsNode) {
            if (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true)
                n.boundsInWindow.let { b -> if (b.height > 1f && b.top > 150 * dp) out += Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()) }
            n.children.forEach(::walk)
        }
        fun views(v: View) {
            if (v is RootForTest) walk(v.semanticsOwner.unmergedRootSemanticsNode)
            if (v is ViewGroup) for (k in 0 until v.childCount) views(v.getChildAt(k))
        }
        inst.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).forEach { views(it.window.decorView) }
        }
        return out.minByOrNull { it.top }
    }
    private fun wait(label: String): Rect { var r: Rect? = null; until("немає «$label»") { r = find(label); r != null }; return r!! }

    /** Те саме, але вже стоїть на місці: рядок чату саме переїжджає вгору списку, і дотик на старе місце влучив би в сусідній. */
    private fun still(label: String): Rect { var r = wait(label); while (true) { Thread.sleep(250); val n = wait(label); if (n == r) return r; r = n } }

    /** Відкрити чат із кружечками й запустити верхній; повертає його місце. */
    private fun playing(body: (Rect) -> Unit) { J.launchFake("long" to true, "roundtest" to true).use {
        // кружечки — найновіші: інші тести лишають у чаті свої повідомлення, а «EX4» — узагалі не відео
        fun msg(id: String) = runBlocking { Repo.dao.msg(id) }
        until("немає тестових кружечків") { msg("RT1") != null && msg("RT2") != null }
        val now = System.currentTimeMillis()
        runBlocking { Repo.dao.update(msg("RT1")!!.copy(ts = now)); Repo.dao.update(msg("RT2")!!.copy(ts = now + 1)) }
        still("Оксана").let { sh("input tap ${it.centerX()} ${it.centerY()}") }
        wait(L("Кружечок")); Thread.sleep(1_500)
        val b = wait(L("Кружечок"))
        sh("input tap ${b.centerX()} ${b.centerY()}")
        until("не грає") { st.posMs > 200 }
        try { body(b) } finally { inst.runOnMainSync { RoundPlayer.stop() } }
    } }

    @Test fun keepsPlayingWhileScrolling() = playing { b ->
        val x = b.centerX(); val y = b.centerY()
        var id = st.id; var pos = 0L; var n = 0; var back: String? = null
        val run = AtomicBoolean(true)
        val watch = kotlin.concurrent.thread {
            while (run.get()) {
                val s = st
                if (s.id != null) { if (s.id == id && s.posMs < pos - 60) back = "$pos → ${s.posMs}"; id = s.id; pos = s.posMs; n++ }
                Thread.sleep(20)
            }
        }
        // пальцем через сам кружечок: він виїжджає з екрана й повертається
        swipe(x, y, y + (330 * dp).toInt()); swipe(x, y + (150 * dp).toInt(), y - (330 * dp).toInt())
        Thread.sleep(500)
        run.set(false); watch.join()
        assertTrue("мало замірів: $n", n > 10)
        assertTrue("відскочило назад: $back", back == null)
    }

    @Test fun seekByTheDot() = playing { b ->
        val x = b.centerX(); val y = b.centerY(); val r = b.width() / 2 - 4 * dp
        // пауза на чверті: крапка — праворуч; тягнемо її вниз, до половини
        inst.runOnMainSync { RoundPlayer.toggle(); RoundPlayer.seek(0.25f) }
        until("не став на чверть") { !st.playing && st.progress in 0.2f..0.3f }
        Thread.sleep(800)
        sh("input motionevent DOWN ${(x + r).toInt()} $y")
        for (k in 1..3) { val a = Math.toRadians(k * 30.0); sh("input motionevent MOVE ${(x + r * Math.cos(a)).toInt()} ${(y + r * Math.sin(a)).toInt()}") }
        sh("input motionevent UP $x ${(y + r).toInt()}")
        until("крапка не перемотала") { st.progress in 0.45f..0.55f }
    }

    /**
     * Список чатів не їде з-під пальця (25.12.2026): картка «є лише на цьому телефоні» рахувалась уже після показу списку й виїжджала над ним — щоразу, коли повертаєшся з чату, —
     * тож замість «Оксани» людина влучала в картку. Тепер вона або стоїть із першого кадру, або чекає наступного разу. Справжній годинник: тестовий Compose чекає, доки все вляжеться, і зсуву не бачить.
     */
    @Test fun listStaysUnderFinger() {
        val sp = inst.targetContext.getSharedPreferences("app", 0); sp.edit().remove("backup_card").remove("backup_due").commit(); val card = L("Листування є лише на цьому телефоні")
        val fresh = ua.dvoie.chat.ui.News.fresh.value; inst.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = false }
        fun still(what: String): Boolean {
            var y: Int? = null; val end = System.currentTimeMillis() + 20_000; while (y == null) { assertTrue("$what: списку немає", System.currentTimeMillis() < end); y = find("Оксана")?.top; if (y == null) Thread.sleep(8) }
            val was = find(card) != null; val went = java.util.TreeSet<Int>(); repeat(90) { find("Оксана")?.top?.let { if (Math.abs(it - y) > 3) went += it }; Thread.sleep(25) }
            assertTrue("$what: список поїхав з-під пальця, $y → $went", went.isEmpty()); return was
        }
        try {
            J.launchFake("long" to true).use { s -> still("перший запуск"); openChat(); s.onActivity { it.onBackPressedDispatcher.onBackPressed() }; until("не вийшли з чату") { find(L("Прикріпити")) == null }
                assertTrue("назад із чату — картки немає", still("назад із чату")) }
            J.launchFake("long" to true).use { assertTrue("другий запуск — картка не з першого кадру", still("другий запуск")); wait(L("Пізніше")).let { sh("input tap ${it.centerX()} ${it.centerY()}") }; until("картка не сховалась") { find(card) == null } }
            J.launchFake("long" to true).use { assertTrue("«Пізніше» забулось", !still("після «Пізніше»")) }
            // дві картки разом не показуємо: спершу «Що нового»
            sp.edit().remove("backup_card").commit(); inst.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = true }
            J.launchFake("long" to true).use { assertTrue("обидві картки разом", !still("з новинами") && find(L("Dvoie оновився")) != null) }
        } finally { sp.edit().remove("backup_due").putLong("backup_card", System.currentTimeMillis()).commit(); inst.runOnMainSync { ua.dvoie.chat.ui.News.fresh.value = fresh } }
    }

    /**
     * Відкритий чат, якого ніхто не торкається, не малює нічого — на кожному Android: інакше телефон грівся б, доки чат на екрані. Не чекаємо 20 с, поки [ua.dvoie.chat.ui.Awake] засне сам, — присипляємо.
     */
    @Test fun chatFallsAsleep() = J.launchFake("start" to "chat/a_b").use {
        fun frames(): Int = inst.uiAutomation.executeShellCommand("dumpsys gfxinfo " + inst.targetContext.packageName).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }.let { Regex("Total frames rendered: (\\d+)").find(it)!!.groupValues[1].toInt() }
        wait(L("Прикріпити")); Thread.sleep(3_000); inst.runOnMainSync { ua.dvoie.chat.ui.Awake.on.value = false }; Thread.sleep(4_500)   // плями тла спиняються плавно
        val was = frames(); Thread.sleep(3_000); val n = frames() - was; assertTrue("чат мав спати, а намалював за 3 с кадрів: $n", n in 0..12)
    }

    /** Згорнули застосунок — рухоме (плями тла, беззвучні кружечки) спить і не їсть батарею; повернулись — рухається. */
    @Test fun sleepsInBackground() = J.launchFake().use { s ->
        until("не прокинулось") { ua.dvoie.chat.ui.Awake.on.value }
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        until("не заснуло") { !ua.dvoie.chat.ui.Awake.on.value }
        s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        until("не прокинулось знову") { ua.dvoie.chat.ui.Awake.on.value }
    }

    /** Міні-плеєр потягли праворуч, а палець на мить завмер: бокове меню не має виїхати разом із ним (бачили на відео 23.12). Лише справжні дотики. */
    @Test fun menuStaysShut() {
        val f = java.io.File(inst.targetContext.cacheDir, "menu.wav"); ua.dvoie.chat.ui.SoundFx.writeWav(f, ShortArray(44_100 * 30)); val p = ua.dvoie.chat.media.AudioPlayer
        fun ev(t0: Long, a: Int, x: Float, y: Float) { val e = android.view.MotionEvent.obtain(t0, android.os.SystemClock.uptimeMillis(), a, x, y, 0); e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; inst.uiAutomation.injectInputEvent(e, true); e.recycle(); Thread.sleep(8) }
        try { J.launchFake().use {
            still("Оксана"); inst.runOnMainSync { p.seek("MNU", f.path, 0.3f, "Голосове від Оксани", "a_b") }; val r = still("Голосове від Оксани"); val x = 160 * dp; val y = r.exactCenterY(); val t0 = android.os.SystemClock.uptimeMillis()
            ev(t0, android.view.MotionEvent.ACTION_DOWN, x, y); for (i in 1..150) ev(t0, android.view.MotionEvent.ACTION_MOVE, x + i * dp, y); repeat(60) { ev(t0, android.view.MotionEvent.ACTION_MOVE, x + 150 * dp, y) }   // меню підхоплювало саме нерухомий палець
            val out = find(L("Ідеї подарунків, таємне бронювання")); ev(t0, android.view.MotionEvent.ACTION_UP, x + 150 * dp, y); assertTrue("виїхало меню: $out", out == null)
        } } finally { inst.runOnMainSync { p.stop() }; f.delete() }
    }

    /** Одразу після запуску дотик по чату інколи пропадає: не відкрилось — торкаємось ще раз. */
    private fun openChat() { for (n in 1..4) {
        still("Оксана").let { sh("input tap ${it.centerX()} ${it.centerY()}") }
        val end = System.currentTimeMillis() + 5_000; while (System.currentTimeMillis() < end) { if (find(L("Прикріпити")) != null) return; Thread.sleep(100) }
    } }
    /** Мікрофон справді пише, і екран про це вже знає: кнопка «записує» з натискання, а відлік запису йде від мікрофона. */
    private fun speaking() { until("запис не почався") { ua.dvoie.chat.ui.Awake.recording.value && ua.dvoie.chat.media.VoiceRecorder.live }; inst.runOnMainSync {} }   // не waitForIdleSync: екран запису рухається весь час, і вона чекала б 10 с

    /** Систему перебила дотик (дзвінок, шторка): голосове не надсилається саме, а чекає «послухати й надіслати». */
    @Test fun takenTouchDoesNotSend() {
        inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName, android.Manifest.permission.RECORD_AUDIO)
        inst.targetContext.getSharedPreferences("ui", 0).edit().putBoolean("videoMode", false).commit()
        val began = System.currentTimeMillis()
        fun mine() = runBlocking { Repo.dao.lastIn("a_b", 30) }.filter { it.fromMe && it.type == "voice" && it.ts >= began }
        J.launchFake().use {
            openChat()
            wait(L("Прикріпити")); Thread.sleep(1_500)
            val y = wait(L("Прикріпити")).centerY(); val x = (inst.targetContext.resources.displayMetrics.widthPixels - 37 * dp).toInt()
            val bar = answering()
            try {
                sh("input motionevent DOWN $x $y"); Thread.sleep(80); sh("input motionevent CANCEL $x $y"); Thread.sleep(1_200)
                assertTrue("запис почався без пальця", find(L("Видалити запис")) == null && mine().isEmpty())
                sh("input motionevent DOWN $x $y"); speaking(); Thread.sleep(1_200); val seen = find(bar)?.let(::seen); sh("input motionevent CANCEL $x $y"); assertTrue("під час запису не видно, на що відповідаєш", seen == true)   // разом із самою командою — до 3 с: довшу тишу застосунок і так не надсилає
                val bin = wait(L("Видалити запис")); assertTrue("надіслалось саме", mine().isEmpty()); assertTrue("це «тихий запис», а не перерваний", find(L("Схоже, запис дуже тихий. Прослухайте його або запишіть ще раз")) == null)
                sh("input tap ${bin.centerX()} ${bin.centerY()}"); until("не видалилось") { find(L("Видалити запис")) == null }; assertTrue(mine().isEmpty())
            } finally { runBlocking { mine().forEach { Repo.dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }

    /** Відповідаємо: на що саме — видно й під час запису (25.12.2026: смужка над полем зникала, щойно натиснеш мікрофон). Повертає її напис. */
    private fun answering(): String {
        val asked = runBlocking { Repo.dao.lastIn("a_b", 40) }.first { !it.fromMe && it.type == "text" && !it.deleted }
        inst.runOnMainSync { ua.dvoie.chat.ui.ChatJump.reply = true; ua.dvoie.chat.ui.ChatJump.pending = asked.id }; return L("Відповідь: {0}", "Оксана").also { wait(it) }
    }
    /** Видно очима, а не лише є в дереві екрана: прозоре дерево теж показує, і тест був зелений даремно. Напис помітно світліший чи темніший за тло. */
    private fun seen(r: Rect): Boolean {
        val b = inst.uiAutomation.takeScreenshot()?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return false; var lo = 255; var hi = 0
        for (y in r.top until r.bottom step 2) for (x in r.left until r.right step 2) { val p = b.getPixel(x, y); val l = (android.graphics.Color.red(p) * 3 + android.graphics.Color.green(p) * 6 + android.graphics.Color.blue(p)) / 10; lo = minOf(lo, l); hi = maxOf(hi, l) }
        return hi - lo > 60
    }

    /** Кружечок у відповідь: поки знімаєш, видно, на що, і смужка не лягає на кнопки камери. */
    @Test fun roundShowsWhatItAnswers() {
        listOf(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA).forEach { inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName, it) }
        val ui = inst.targetContext.getSharedPreferences("ui", 0); ui.edit().putBoolean("videoMode", true).commit()
        try { J.launchFake().use {
            openChat(); wait(L("Прикріпити")); Thread.sleep(1_500); val y = wait(L("Прикріпити")).centerY(); val x = (inst.targetContext.resources.displayMetrics.widthPixels - 37 * dp).toInt(); val bar = answering()
            sh("input motionevent DOWN $x $y")
            try { val flash = wait(L("Спалах")); Thread.sleep(1_200); val r = find(bar); assertTrue("під час зйомки не видно, на що відповідаєш", r != null && seen(r)); J.shot("reply_filming"); assertTrue("смужка лягла на кнопки камери: $flash, $r", flash.bottom <= r!!.top) }
            finally { sh("input motionevent CANCEL $x $y") }
            until("зйомка не спинилась") { find(L("Спалах")) == null }
        } } finally { ui.edit().putBoolean("videoMode", false).commit() }
    }

    /** Голосове утриманням: пішло те, що сказали; короткий дотик і рух убік — нічого; два записи поспіль — два різні файли. */
    @Test fun holdToRecord() {
        inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName, android.Manifest.permission.RECORD_AUDIO)
        inst.targetContext.getSharedPreferences("ui", 0).edit().putBoolean("videoMode", false).commit()   // кнопка пам'ятає режим
        val began = System.currentTimeMillis()
        fun mine() = runBlocking { Repo.dao.lastIn("a_b", 30) }.filter { it.fromMe && it.type == "voice" && it.ts >= began }
        J.launchFake().use {
            openChat()
            wait(L("Прикріпити")); Thread.sleep(1_500)
            val dm = inst.targetContext.resources.displayMetrics
            val y = wait(L("Прикріпити")).centerY(); val x = (dm.widthPixels - 37 * dp).toInt()
            val on = ua.dvoie.chat.ui.Awake.recording
            // відпускаємо не за годинником, а коли мікрофон справді пише (кнопка «записує» вже з натискання): на емуляторі мікрофон вмикається то за мить, то за кілька секунд — звідси й була ненадійність
            fun hold(talk: Long, dx: Int = 0) {
                val t0 = android.os.SystemClock.uptimeMillis()
                fun ev(a: Int, px: Float) = android.view.MotionEvent.obtain(t0, android.os.SystemClock.uptimeMillis(), a, px, y.toFloat(), 0).let { it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; inst.uiAutomation.injectInputEvent(it, true); it.recycle() }
                ev(android.view.MotionEvent.ACTION_DOWN, x.toFloat())
                try {
                    // коротке — відпускаємо, щойно кнопка перейшла в запис; за годинником не можна: пригальмує екран — і це вже тап, що перемикає голос на відео
                    if (talk > 0) { speaking(); Thread.sleep(talk) } else until("кнопка не відповіла") { on.value }
                    if (dx != 0) for (k in 1..12) { ev(android.view.MotionEvent.ACTION_MOVE, x + dx * k / 12f); Thread.sleep(16) }
                } finally { ev(android.view.MotionEvent.ACTION_UP, (x + dx).toFloat()) }   // і після провалу: «натиснутий» палець валив наступний тест
                until("запис не спинився") { !on.value && !ua.dvoie.chat.media.VoiceRecorder.live }; Thread.sleep(700)
            }
            try {
                hold(1_500); until("голосове не пішло") { mine().size == 1 }
                hold(1_500); until("друге голосове не пішло") { mine().size == 2 }
                // пригальмує екран — «короткий» дотик справді триває довше 0,7 с, і надіслати його правильно; коротшого бути не може
                hold(0); val all = mine(); assertTrue("надіслано випадковий дотик: ${all.map { it.durationMs }}", all.all { it.durationMs >= 700 })
                hold(1_500, -600); assertEquals("скасоване надіслано", all.size, mine().size)
                assertEquals("той самий файл двічі", all.size, all.mapNotNull { it.localPath }.toSet().size)
                all.forEach { m ->
                    assertTrue("файл порожній", java.io.File(m.localPath!!).length() > 500)
                    assertTrue("тривалість ${m.durationMs}", (m.durationMs ?: 0) in 700..4_100)
                }
            } finally { runBlocking { mine().forEach { Repo.dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }
}
