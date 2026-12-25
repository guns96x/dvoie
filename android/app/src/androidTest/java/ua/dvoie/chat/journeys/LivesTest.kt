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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.ui.DarkChat
import ua.dvoie.chat.ui.LifeFx
import ua.dvoie.chat.ui.LightChat
import ua.dvoie.chat.ui.Lives
import ua.dvoie.chat.ui.Skins
import ua.dvoie.chat.ui.Space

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
                var touched = 0; var worst = 0L; var sum = 0L; var steps = 0
                fun step(dt: Float): Boolean { val t = System.nanoTime(); val go = life.step(dt); val d = System.nanoTime() - t; worst = maxOf(worst, d); sum += d; steps++; return go }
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
                    val avg = sum / steps / 1000
                    if (avg > 3000) bad += "$name: крок $avg мкс — не встигне за кадр"
                    report.append("$name: спокій за %.1f с, крок %d мкс (найдовший %d)\n".format(t, avg, worst / 1000))
                } catch (e: Throwable) { bad += "$name: $e ${e.stackTrace.firstOrNull { "Lives" in it.fileName.orEmpty() || "Life" in it.fileName.orEmpty() }}" }
            }
        }
        android.util.Log.i("LIVES", report.toString()); report.lines().forEach { android.util.Log.i("LIVES", it) }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
