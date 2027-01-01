package ua.dvoie.chat.journeys

import android.view.View
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.ui.scene
import ua.dvoie.chat.ui.DarkChat
import ua.dvoie.chat.ui.LifeFx
import ua.dvoie.chat.ui.LightChat
import ua.dvoie.chat.ui.Lives
import ua.dvoie.chat.ui.Skins
import ua.dvoie.chat.ui.Space
import ua.dvoie.chat.ui.play

/**
 * Живі деталі стилів (ui/Lives.kt) без екрана: на кожну сцену — «безладний палець» (дотики, протяги, різкі кидки, відпускання будь-де).
 * Що перевіряємо: не падає, малюється, заспокоюється саме (інакше екран перемальовувався б вічно й садив батарею), крок встигає за кадр 120 Гц.
 */
@RunWith(AndroidJUnit4::class)
class LivesTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun everyLifeComesToRest() {
        val looks = listOf("aurora-dark" to DarkChat, "aurora-light" to LightChat) + Skins.all.filter { it.colors != null }.map { it.id to it.colors!! }
        val report = StringBuilder(); val bad = ArrayList<String>(); val view = View(ctx)
        for ((id, c) in looks) for (h in floatArrayOf(196f, 344f)) {
            val sp = Space(400f, h, minOf(h, 220f), c, LifeFx(view)); val img = ImageBitmap(400, h.toInt()); val cv = Canvas(img); val ds = CanvasDrawScope()
            Lives.of(c).forEachIndexed { n, make ->
                val life = make(sp); val name = "$id/${life.javaClass.simpleName}/${h.toInt()}"; val r = java.util.Random(n * 31L + h.toLong())
                fun frame() = ds.draw(Density(1f), LayoutDirection.Ltr, cv, Size(400f, h)) { with(life) { draw() } }
                var touched = 0; val took = ArrayList<Long>()
                fun step(dt: Float): Boolean { val t = System.nanoTime(); val go = life.step(dt); took += System.nanoTime() - t; return go }
                try {
                    var tries = 0
                    while (touched < 6 && tries++ < 4000) {
                        var x = r.nextFloat() * 400; var y = r.nextFloat() * h
                        if (!life.wants(x, y)) continue
                        touched++; life.down(x, y)
                        repeat(2 + r.nextInt(40)) { if (r.nextInt(4) > 0) { x = (x + (r.nextFloat() - .5f) * 90).coerceIn(0f, 400f); y = (y + (r.nextFloat() - .5f) * 60).coerceIn(0f, h); life.move(x, y) }; step(if (it % 7 == 0) .034f else 1 / 120f) }
                        frame(); life.up(); repeat(r.nextInt(30)) { step(1 / 120f) }; frame()
                    }
                    if (touched == 0) { bad += "$name: нема куди торкнутись"; return@forEachIndexed }
                    var t = 0f; while (step(1 / 60f) && t < 25f) t += 1 / 60f
                    frame(); if (t >= 25f) bad += "$name: не заспокоюється"
                    // середній за величиною, а не середнє: кілька кроків, коли ПК зайнятий іншим, псували все (Android 10, 31.12: 3058 і 3140 мкс замість 3000)
                    took.sort(); val step = took[took.size / 2] / 1000
                    if (step > 3000) bad += "$name: крок $step мкс — не встигне за кадр"
                    report.append("$name: спокій за %.1f с, крок %d мкс (найдовший %d)\n".format(t, step, took.last() / 1000))
                } catch (e: Throwable) { bad += "$name: $e ${e.stackTrace.firstOrNull { "Lives" in it.fileName.orEmpty() || "Life" in it.fileName.orEmpty() }}" }
            }
        }
        android.util.Log.i("LIVES", report.toString()); report.lines().forEach { android.util.Log.i("LIVES", it) }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Рух скінчився — картинка та сама, що й до нього: нерухому частину замінює жива й навпаки без блимання (30.12: у «Неоні» після кожної хвилі одним кадром гасла смуга ліворуч). */
    @Test fun restsAsItWas() {
        val view = View(ctx); val bad = ArrayList<String>()
        for (c in listOf(DarkChat, LightChat) + Skins.all.mapNotNull { it.colors }) for (h in floatArrayOf(196f, 344f)) {
            val k = 2f; val w = 400 * k; val all = ua.dvoie.chat.ui.parts(c, w, h * k, k); if (all.isEmpty()) continue
            fun shot(life: ua.dvoie.chat.ui.Life?): IntArray { val img = ImageBitmap(w.toInt(), (h * k).toInt()); CanvasDrawScope().draw(Density(k), LayoutDirection.Ltr, Canvas(img), Size(w, h * k)) {
                fun one() = drawContext.canvas.run { save(); scale(k, k); with(life!!) { draw() }; restore() }
                all.forEach { if (life?.instead == it.id) one() else it.draw(this); if (life?.over == it.id) one() }; if (life != null && life.instead == null && life.over == null) one() }
                return IntArray(img.width * img.height).also { img.readPixels(it) } }
            val still = shot(null); val sp = Space(400f, h, minOf(h, 220f), c, LifeFx(view, true))
            for (s in ua.dvoie.chat.ui.strokes(c)) { val life = Lives.of(c)[s.n](sp); val name = "${c.scene}/${life.javaClass.simpleName}/${h.toInt()}"
                val at = (0 until 1600).map { 400f * (it % 40 + .5f) / 40 to h * (it / 40 + .5f) / 40 }.plus(400 * s.x to h * s.y).last { life.wants(it.first, it.second) }
                life.down(at.first, at.second); for (i in 1..60) { if (s.dx != 0f || s.dy != 0f) life.move((at.first + 400 * s.dx * i / 60).coerceIn(0f, 400f), (at.second + h * s.dy * i / 60).coerceIn(0f, h)); life.step(1 / 60f) }
                life.up(); var n = 0; while (life.step(1 / 60f) && n < 1500) n++
                if (life.changed) continue
                val now = shot(life); var far = 0; var most = 0; var where = 0
                for (i in now.indices) { val a = now[i]; val b = still[i]; var d = 0; for (q in intArrayOf(0, 8, 16)) d = maxOf(d, kotlin.math.abs((a shr q and 255) - (b shr q and 255))); if (d > 5) far++; if (d > most) { most = d; where = i } }
                android.util.Log.i("LIVES", "$name: спокій проти нерухомого — $far точок, найбільше $most у ${where % w.toInt()}×${where / w.toInt()}")
                // дрібну різницю (сяйво малюють двома способами) ховає пів секунди переходу, більшу видно й крізь нього
                if (most > 32 && far > 200) bad += "$name: $far точок не збігаються, найбільше на $most (${where % w.toInt()}×${where / w.toInt()})" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Посеред руху відкрили шторку чи гортають: невидима рука чекає мовчки, а не лічить кадри, доки шторка відкрита (рев'ю Gemini, 31.12.2026). */
    @Test fun restingHandSleeps() {
        val inst = InstrumentationRegistry.getInstrumentation(); val asked = java.util.concurrent.atomic.AtomicInteger(); lateinit var job: kotlinx.coroutines.Job
        inst.runOnMainSync {
            val c = Skins.all.first { it.id == "neon" }.colors!!; val st = ua.dvoie.chat.ui.Stage(quiet = true)
            st.place(Space(400f, 302f, 220f, c, LifeFx(View(ctx), st.quiet)), 1f, 0f, Lives.of(c))
            job = kotlinx.coroutines.CoroutineScope(androidx.compose.ui.platform.AndroidUiDispatcher.Main).launch { with(ua.dvoie.chat.ui.strokes(c).first()) { st.play(this, rest = { asked.incrementAndGet(); true }) } }
        }
        Thread.sleep(1_200); job.cancel(); assertTrue("рука не рушила", asked.get() > 0); assertTrue("рука лічить кадри: ${asked.get()} за секунду", asked.get() < 8)
    }

    /** Плитки стилів ворушаться самі: кожному стилю є чого торкнутися невидимій руці, і все врешті стає на місце — інакше плитка завмерла б або рухалась вічно. */
    @Test fun everyTileCanMove() {
        val view = View(ctx); val bad = ArrayList<String>()
        for (c in listOf(DarkChat, LightChat) + Skins.all.mapNotNull { it.colors }) { val idle = Lives.of(c).indices - ua.dvoie.chat.ui.strokes(c).map { it.n }.toSet(); if (idle.isNotEmpty()) bad += "${c.scene}: деталі $idle ніколи не грають" }
        // плитка стилю; а на тлі, де тема тепер теж грає сама (30.12): шапка списку, вона ж у низькому вікні, низ чату, увесь екран
        for (c in listOf(DarkChat, LightChat) + Skins.all.mapNotNull { it.colors }) for (h in floatArrayOf(302f, 210f, 97f, 344f) + if (c.scene == ua.dvoie.chat.ui.Scene.NONE) floatArrayOf(890f) else floatArrayOf()) for (s in ua.dvoie.chat.ui.strokes(c)) {
            val st = ua.dvoie.chat.ui.Stage(quiet = true); val name = "${c.scene}/${s.n}/${h.toInt()}"
            st.place(Space(400f, h, minOf(h, 220f), c, LifeFx(view, st.quiet)), 1f, 0f, Lives.of(c))
            val at = st.poke(s.n, s.x, s.y); if (at == null) { bad += "$name: нема куди торкнутись"; continue }
            for (i in 1..60) { if (s.dx != 0f || s.dy != 0f) st.drag(at.x + 400f * s.dx * i / 60, at.y + h * s.dy * i / 60); st.step(1 / 60f) }
            st.up(); var t = 0f; var seen = 1f; while (st.running && t < 14f) { if (st.shown.isNotEmpty()) seen = st.intro; st.step(1 / 60f); t += 1 / 60f }
            if (st.shown.isEmpty() && seen > .1f) bad += "$name: зникла одним кадром, а не розчинилась ($seen)"
            if (st.running) bad += "$name: не заспокоюється за 14 с"
            if (st.shown.any { !it.changed }) bad += "$name: лишилась на екрані"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
