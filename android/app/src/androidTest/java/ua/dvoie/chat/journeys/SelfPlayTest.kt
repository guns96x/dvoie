package ua.dvoie.chat.journeys

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.ui.Skins
import java.io.File
import kotlin.math.abs

/**
 * Тло чату живе саме й мовчить (власник, 30.12.2026: «без звуків в чаті… циклічне періодичне програвання теми на фоні»).
 * Без правила Compose: воно спиняє нескінченний рух, а перевіряємо саме його. Кадри — shots/play_*: подивитись очима.
 */
@RunWith(AndroidJUnit4::class)
class SelfPlayTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val m = inst.targetContext.resources.displayMetrics
    /** Нижні дві третини екрана, вчетверо дрібніше: сцена теми в чаті — там. */
    private fun frame(): IntArray { val b = inst.uiAutomation.takeScreenshot(); val w = b.width / 4; val h = b.height / 4; val s = Bitmap.createScaledBitmap(b.copy(Bitmap.Config.ARGB_8888, false), w, h, true); return IntArray(w * (h * 6 / 10)).also { s.getPixels(it, 0, w, 0, h * 3 / 10, w, h * 6 / 10) } }
    private fun diff(a: IntArray, b: IntArray) = a.indices.count { i -> maxOf(abs(Color.red(a[i]) - Color.red(b[i])), abs(Color.green(a[i]) - Color.green(b[i])), abs(Color.blue(a[i]) - Color.blue(b[i]))) > 3 }

    /** Скільки точок змінилось у кожній із шести смуг між шапкою й полем вводу. */
    private fun bands(a: Bitmap, b: Bitmap): List<Int> { val w = a.width; val from = a.height * 15 / 100; val to = a.height * 88 / 100; val h = (to - from) / 6; val x = IntArray(w * h); val y = IntArray(w * h)
        return (0 until 6).map { i -> a.getPixels(x, 0, w, 0, from + i * h, w, h); b.getPixels(y, 0, w, 0, from + i * h, w, h); diff(x, y) } }
    /** На телефонах Firebase Test Lab анімації вимкнено («Прибрати анімації»), і краєвид там законно стоїть: вмикаємо. Назад не повертаємо: [J.moving] вмикає їх раз на запуск,
     *  і після «вимкнено, як було» наступний тест на цьому телефоні йшов без плавного переходу теми (хмара, 01.01.2027: tapBloomsAndApplies). */
    private fun sh(c: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(c)).use { it.readBytes().decodeToString().trim() }
    @org.junit.Before fun moving() { android.util.Log.i("VISTA", "анімації телефона: ${sh("settings get global animator_duration_scale")}"); sh("settings put global animator_duration_scale 1") }

    private fun small(): Bitmap { val b = inst.uiAutomation.takeScreenshot(); return Bitmap.createScaledBitmap(b.copy(Bitmap.Config.ARGB_8888, false), b.width / 3, b.height / 3, true) }

    /**
     * Краєвид живе весь і постійно (власник, 31.12.2026: «теми… одне і те саме, статичне, некрасиве, один раз летять птички… треба весь»): у кожній темі
     * за дві секунди щось змінюється в кожній смузі екрана від шапки до поля вводу — і так само за десять секунд по тому. Без звуку.
     * Поріг — 60 точок із 35 тисяч: з 12 «живими» вважались пагорби «Аврори» й небо «Нічного» та «Неону», де оком руху не було (31.12).
     */
    private fun lives(vararg skins: String) {
        val before = Skins.current.value.id; val theme = ua.dvoie.chat.ui.Prefs.theme.intValue; val sfx = File(inst.targetContext.cacheDir, "sfx"); val bad = StringBuilder()
        try { for (skin in skins) { sfx.listFiles()?.filter { it.name.startsWith("life_") }?.forEach { it.delete() }; val id = skin.removeSuffix("+")
            val open = { J.launchFake("skin" to id, "theme" to if (skin.endsWith("+")) 1 else 2, "failtest" to true, "start" to "chat/c_empty") }; var slow = 0f
            open().use {
                Thread.sleep(2_500); val built = ua.dvoie.chat.ui.VistaDay.built; val scene = ua.dvoie.chat.ui.VistaDay.scene.name; assertEquals("$skin: не той краєвид", SCENES[skin], scene)
                for (round in 0..1) { val a = small(); Thread.sleep(2_000); var n = bands(a, small())
                    // промінь маяка дві секунди може дивитись просто на нас, і смуга над водою тиха: стоїть — це коли нерухома чотири секунди (31.12.2026)
                    if (n.any { it < 60 }) { android.util.Log.i("VISTA", "$skin/$round: тихо $n, дивимось далі"); val b = small(); Thread.sleep(2_000); n = bands(b, small()).zip(n) { x, y -> maxOf(x, y) } }
                    android.util.Log.i("VISTA", "$skin/$round: смуги $n, складено за $built мс"); if (n.any { it < 60 }) bad.append("$skin, коло $round: по смугах $n\n"); if (round == 0) Thread.sleep(4_000) }
                J.shot("vista_$id${if (skin.endsWith("+")) "_light" else ""}"); slow = built
                if (sfx.listFiles().orEmpty().any { it.name.startsWith("life_") }) bad.append("$skin: тло готувало звук\n")
            }
            // Складання й перший кадр додаються до відкриття чату. Повільно з першого разу — ще не готовий код чи зайнятий ПК; важкий краєвид лишиться повільним і вдруге (ранкове «Сяйво» 31.12: 46 мс)
            // Справжні S24 і Pixel 9 вдруге — 9 мс, A35 з першого разу — 36; віртуальний на зайнятому сервері — до 61 (31.12.2026)
            val limit = if (android.os.Build.HARDWARE.let { "ranchu" in it || "cutf" in it }) 90f else 40f
            if (slow > limit + 20f) { var again = Float.MAX_VALUE; var n = 0   // телефон у хмарі ділить процесор із сусідами: дивимось, на що здатен сам краєвид, — найкраще з трьох (31.12.2026: 49,99 мс)
                while (again > limit && n++ < 3) open().use { Thread.sleep(2_000); again = minOf(again, ua.dvoie.chat.ui.VistaDay.built) }
                android.util.Log.i("VISTA", "$skin: складено за $slow, вдруге за $again мс, спроб $n"); if (again > limit) bad.append("$skin: краєвид складався $slow мс, вдруге — $again\n") }
        } } finally { inst.runOnMainSync { Skins.set(before); ua.dvoie.chat.ui.Prefs.theme.intValue = theme } }
        assertTrue("краєвид стоїть:\n$bad", bad.isEmpty())
    }
    private val SCENES = mapOf("horizon" to "LAKE", "paper" to "INK", "aurora" to "LIGHTS", "aurora+" to "DAWN", "bourbon" to "BAR", "iron" to "MILL", "tactical" to "MAP", "night" to "WATCH", "neon" to "SYNTH")
    @Test fun livesLakePaperLights() = lives("horizon", "paper", "aurora")
    @Test fun livesMorningBarMill() = lives("aurora+", "bourbon", "iron")
    @Test fun livesMapWatchNeon() = lives("tactical", "night", "neon")

    /** Телефон боком: краєвид не сплющується (видно його середину) і живе так само. */
    @Test fun livesSideways() {
        val before = Skins.current.value.id; val theme = ua.dvoie.chat.ui.Prefs.theme.intValue; val day = ua.dvoie.chat.ui.VistaDay
        try { for (skin in listOf("aurora", "horizon", "neon")) J.launchFake("skin" to skin, "theme" to 2, "failtest" to true, "start" to "chat/a_b").use { sc ->
            Thread.sleep(1_500); assertTrue("$skin сторч: висота ${day.tall}", day.tall > 700f); sc.onActivity { it.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }; Thread.sleep(3_500)
            val a = small(); assertTrue("екран не повернувся", a.width > a.height); Thread.sleep(2_000); val n = bands(a, small()); J.shot("side_$skin")
            assertTrue("$skin боком сплющено: висота ${day.tall} на ширину 400", day.tall >= 620f); assertTrue("$skin боком стоїть: $n", n.sum() > 300)
        } } finally { inst.runOnMainSync { Skins.set(before); ua.dvoie.chat.ui.Prefs.theme.intValue = theme } }
    }

    /** Енергозбереження, «Простий вигляд», запис голосового — краєвид плавно спиняється; минуло — рушає знову. */
    @Test fun restsWhenAsked() {
        val before = Skins.current.value.id; val aw = ua.dvoie.chat.ui.Awake; val simple = ua.dvoie.chat.ui.Prefs.simple
        try { J.launchFake("skin" to "horizon", "theme" to 2, "failtest" to true, "start" to "chat/c_empty").use {
            Thread.sleep(2_500)
            for ((name, set) in listOf<Pair<String, (Boolean) -> Unit>>("енергозбереження" to { aw.save.value = it }, "запис" to { aw.recording.value = it }, "простий вигляд" to { simple.value = it })) {
                inst.runOnMainSync { set(true) }; Thread.sleep(3_200); val a = small(); Thread.sleep(1_200); val still = bands(a, small()); inst.runOnMainSync { set(false) }; Thread.sleep(2_600); val b = small(); Thread.sleep(1_500); val again = bands(b, small())
                android.util.Log.i("VISTA", "$name: стоїть $still, потім $again"); assertTrue("$name: краєвид не спинився: $still", still.sum() < 60); assertTrue("$name минуло, а краєвид стоїть: $again", again.sum() > 200)
            }
        } } finally { inst.runOnMainSync { aw.save.value = false; aw.recording.value = false; simple.value = false; Skins.set(before) } }
    }

    private fun tap(x: Float, y: Float) { val t = android.os.SystemClock.uptimeMillis(); val b = inst.uiAutomation.takeScreenshot(); val px = b.width * x; val py = b.height * y
        for ((a, dt) in listOf(android.view.MotionEvent.ACTION_DOWN to 0L, android.view.MotionEvent.ACTION_UP to 70L)) { if (dt > 0) Thread.sleep(dt); val e = android.view.MotionEvent.obtain(t, t + dt, a, px, py, 0); e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; inst.uiAutomation.injectInputEvent(e, true); e.recycle() } }

    /** Дотик по вільному тлу чату нічого не запускає й не звучить (власник, 30.12: «випадкові натиски хрен зна як спрацьовують»). Енергозбереження тут спиняє все, що рухається само, — лишається тільки те, що запустив би дотик. */
    @Test fun tapStartsNothing() {
        val before = Skins.current.value.id; val sfx = File(inst.targetContext.cacheDir, "sfx"); val save = ua.dvoie.chat.ui.Awake.save; val was = save.value
        try { for (skin in listOf("neon", "paper")) { sfx.listFiles()?.filter { it.name.startsWith("life_") }?.forEach { it.delete() }
            // порожній чат: поруч із повідомленням дотик відкриває його меню, а тут унизу лише тло
            J.launchFake("skin" to skin, "failtest" to true, "start" to "chat/c_empty").use {
                inst.runOnMainSync { save.value = true }; Thread.sleep(2_200); var calm = frame(); var same = 0; val end = System.currentTimeMillis() + 12_000   // чат відкрився й тло спинилось: три однакові знімки поспіль
                while (same < 3 && System.currentTimeMillis() < end) { Thread.sleep(300); val now = frame(); if (diff(calm, now) < 20) same++ else same = 0; calm = now }
                val log = StringBuilder(); var worst = 0
                for ((x, y) in listOf(.2f to .8f, .7f to .7f)) { tap(x, y); repeat(3) { Thread.sleep(150); val n = diff(calm, frame()); worst = maxOf(worst, n); log.append(n).append(' ') } }
                J.shot("tap_$skin"); assertTrue("$skin: дотик по тлу щось запустив: $log", worst < 60)
                assertFalse("$skin: дотик по тлу готував звук", sfx.listFiles().orEmpty().any { it.name.startsWith("life_") })
            } }
        } finally { inst.runOnMainSync { save.value = was; Skins.set(before) } }
    }
}
