package ua.dvoie.chat.journeys

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.Media
import ua.dvoie.chat.ui.Prefs
import ua.dvoie.chat.ui.Window
import ua.dvoie.chat.ui.WindowWidget
import java.io.File

/** «Вікно» — віджет із близькою людиною: показує рівно те, що людина дозволила бачити на екрані, і нічого — під кодом під примусом. */
@RunWith(AndroidJUnit4::class)
class WindowTest {
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = inst.targetContext; private val now = System.currentTimeMillis()
    private fun pic(id: String, color: Int) = File(Media.dir(ctx), "$id.jpg").apply { outputStream().use { Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    private fun img(id: String, ts: Long, f: File?) = Msg(id, "w_a", false, "image", null, ts, 3, localPath = f?.path, mime = "image/jpeg", dl = 0)

    @Before fun fill(): Unit = runBlocking {
        Window.testing = true; inst.runOnMainSync { Prefs.setNotifContent(0) }; val d = Repo.dao; d.upsertChat(Chat("w_a", "wa", "Оленка", "olenka", null, "AAAA"))
        d.insert(img("W1", now - 60_000, pic("W1", 0xFFE08040.toInt())).copy(text = "На **морі**", seen = true)); d.insert(img("W0", now - 90_000, pic("W0", 0xFF40A0E0.toInt())))
        d.insert(img("W2", now - 50_000, pic("W2", 0xFF101010.toInt())).copy(once = true)); d.insert(img("W3", now - 40_000, pic("W3", 0xFF101010.toInt())).copy(openAt = now + 9_000_000)); d.insert(img("W4", now - 30_000, pic("W4", 0xFF101010.toInt())).copy(fromMe = true))
    }
    @After fun back(): Unit = runBlocking { if (Repo.inDecoy) Repo.leaveDecoy(); Window.testing = false; inst.runOnMainSync { Prefs.setNotifContent(-1) }; for (i in 0..4) { Repo.dao.forget("W$i"); File(Media.dir(ctx), "W$i.jpg").delete() }; Repo.dao.deleteChat("w_a") }

    @Test fun showsOnlyWhatIsAllowed() = runBlocking {
        val all = Window.scene("w_a"); assertEquals("Оленка", all.name); assertEquals("одноразове, капсула й своє — не для віджета", "W1.jpg", File(all.photo!!).name); assertTrue(all.sub, all.sub.startsWith("На морі")); assertTrue(all.heart); assertEquals(3, all.unread)
        inst.runOnMainSync { Prefs.setNotifContent(1) }; Window.scene("w_a").let { assertNull("лише хто", it.photo); assertTrue(it.face); assertEquals("Оленка", it.name); assertFalse(it.sub.contains("морі")) }
        inst.runOnMainSync { Prefs.setNotifContent(2) }; Window.scene("w_a").let { assertEquals("Dvoie", it.name); assertNull(it.photo); assertNull(it.chatId); assertFalse(it.face || it.heart); assertEquals(3, it.unread) }
        inst.runOnMainSync { Prefs.setNotifContent(0) }; assertTrue("ще не вибрали", Window.scene(null).hint); assertEquals("чату вже немає", Window.Scene("Dvoie"), Window.scene("nobody"))
        Repo.enterDecoy(); assertEquals(Window.Scene("Dvoie"), Window.scene("w_a")); Repo.leaveDecoy(); assertNotNull(Window.scene("w_a").photo)
        inst.runOnMainSync { ua.dvoie.chat.ui.ChatSafety.applySecure("w_a", true) }
        try { Window.scene("w_a").let { assertNull("у чаті заборонено знімки екрана", it.photo); assertTrue(it.face); assertFalse(it.sub.contains("морі")) } } finally { inst.runOnMainSync { ua.dvoie.chat.ui.ChatSafety.applySecure("w_a", false) } }
    }

    @Test fun pictureFitsAndIsRound() {
        val p = Window.picture(File(Media.dir(ctx), "W1.jpg").path, null, 400, 300, 60f)!!
        assertEquals(400 to 300, p.width to p.height); assertEquals("куток прозорий", 0, p.getPixel(1, 1) ushr 24); assertEquals(255, p.getPixel(200, 40) ushr 24)
        fun light(y: Int): Int { val c = p.getPixel(200, y); return (c shr 16 and 255) + (c shr 8 and 255) + (c and 255) }
        assertTrue("під іменем темніше", light(290) * 10 < light(40) * 6)
        assertNull("файла немає", Window.picture("/nema", null, 100, 100, 9f))
    }

    /** Справжній віджет у справжній системі: з'являється фото й ім'я, а код під примусом прибирає їх сам і одразу. */
    @Test fun livesOnHomeScreen() {
        J.sh("appwidget grantbind --package ${ctx.packageName} --user 0")
        val host = AppWidgetHost(ctx, 77); val m = AppWidgetManager.getInstance(ctx); val id = host.allocateAppWidgetId(); lateinit var v: AppWidgetHostView
        try {
            assertTrue("система не дала поставити віджет", m.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, WindowWidget::class.java)))
            J.launchFake().use { s ->
                val end = System.currentTimeMillis() + 15_000; while (runBlocking { Repo.dao.lastIn("a_b", 1) }.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(200)   // приклад починає з чистої бази
                Thread.sleep(1_200); runBlocking { fill() }
                s.onActivity { a -> host.startListening(); v = host.createView(a, id, m.getAppWidgetInfo(id)); a.addContentView(v, ViewGroup.LayoutParams(620, 620).let { android.widget.FrameLayout.LayoutParams(620, 620, android.view.Gravity.CENTER) }) }
                fun name(): String { var t = ""; inst.runOnMainSync { t = v.findViewById<TextView>(R.id.window_name)?.text?.toString().orEmpty() }; return t }
                fun photo(): Boolean { var t = false; inst.runOnMainSync { t = (v.findViewById<ImageView>(R.id.window_photo)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap != null }; return t }
                fun until(what: String, sec: Int = 8, f: () -> Boolean) { val end = System.currentTimeMillis() + sec * 1000; while (!f()) { assertTrue("$what (зараз «${name()}»)", System.currentTimeMillis() < end); Thread.sleep(100) } }
                until("підказка, кого вибрати") { name() == ua.dvoie.chat.L("Вікно") }
                Window.set(ctx, id, "w_a"); until("ім'я й фото") { name() == "Оленка" && photo() }; J.shot("window")
                runBlocking { Repo.dao.insert(img("W5", now, pic("W4", 0xFF30A060.toInt()))) }; Thread.sleep(1_500); J.shot("window_new")
                Repo.enterDecoy(); until("порожньо під примусом", 3) { name() == "Dvoie" && !photo() }; Repo.leaveDecoy(); until("повернулось") { name() == "Оленка" && photo() }
                runBlocking { Repo.dao.forget("W5") }
            }
        } finally { host.deleteAppWidgetId(id); Thread.sleep(300); assertFalse("вибір прибрано разом із віджетом", ctx.getSharedPreferences("window", 0).contains("c$id")) }
    }
}
