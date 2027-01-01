package ua.dvoie.chat.journeys

import android.graphics.Bitmap
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import java.io.File

/** Рев'ю 22.12.2026: редактор фото не падає, якщо повернути до завантаження, і не накопичує повнорозмірні картинки. */
@RunWith(AndroidJUnit4::class)
class EditorTest {
    @get:Rule val rule = createComposeRule()

    @Test fun rotateBeforeAndAfterLoad() {
        val f = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "editor.jpg")
        f.outputStream().use { Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        var out: File? = null
        rule.setContent { ua.dvoie.chat.ui.DvoieTheme { ua.dvoie.chat.ui.ImageEditor(f, {}) { out = it } } }
        repeat(3) { rule.waitText(t("Повернути")).performClick() }          // картинка ще вантажиться
        repeat(9) { rule.waitText(t("Повернути")).performClick(); rule.waitForIdle(); Thread.sleep(250) }
        rule.waitDesc(t("Скасувати крок")).performClick()
        rule.waitUntil(J.WAIT) { rule.waitDesc(t("Надіслати")).performClick(); out != null }
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(out!!.path, o)
        assertTrue("${o.outWidth}×${o.outHeight}", maxOf(o.outWidth, o.outHeight) in 1000..2048)
    }
}

/** Код під примусом вводять на очах: замок зникає лише тоді, коли справжнього списку на екрані вже немає, — кадр за кадром. */
@RunWith(AndroidJUnit4::class)
class TurnTest {
    @get:Rule val rule = createEmptyComposeRule()
    @Test fun realChatsNeverFlash() = never(0)
    /** Телефон підвис одразу після коду: час іде, а кадрів немає (30.12.2026, Android 14: замок відкривав годинник). */
    @Test fun realChatsNeverFlashOnSlowPhone() = never(2_200)

    private fun never(stuck: Long) {
        val lock = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("lock", 0); val L = ua.dvoie.chat.ui.AppLock
        J.launchFake().use {
            try {
                rule.waitText("Оксана"); L.setPin("1111"); L.setDuress("2222"); L.locked.value = true; rule.waitText(t("Введіть код")); rule.mainClock.autoAdvance = false
                for (code in listOf("2222", "1111")) {
                    L.locked.value = true; repeat(3) { rule.mainClock.advanceTimeByFrame() }
                    assertTrue(L.check(code)); val decoy = Repo.inDecoy; var open = 0; Thread.sleep(stuck)
                    for (i in 0 until 400) {
                        rule.mainClock.advanceTimeByFrame(); Thread.sleep(4)
                        val pad = rule.onAllNodesWithText(t("Введіть код")).fetchSemanticsNodes().isNotEmpty(); val real = rule.onAllNodesWithText("Оксана", substring = true).fetchSemanticsNodes().isNotEmpty()
                        assertTrue("кадр $i після коду $code: замка вже немає, а справжній чат видно", pad || !decoy || !real); if (!pad && ++open > 30) break
                    }
                    assertTrue("застосунок відкрився", open > 0)
                }
            } finally { rule.mainClock.autoAdvance = true; if (Repo.inDecoy) Repo.leaveDecoy(); L.disable(); lock.edit().clear().commit() }
        }
    }
}

/** Поворот екрана посеред правки: надсилання змінює те саме повідомлення, а не створює нове. */
@RunWith(AndroidJUnit4::class)
class RotateEditTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** Перед цим за той самий сеанс побували під кодом під примусом: поворот однаково лишає в чаті. Раніше викидав на список, і правка губилась. */
    @Test fun editSurvivesRecreateAfterDecoy() { Repo.enterDecoy(); Repo.leaveDecoy(); editSurvivesRecreate() }

    @Test fun editSurvivesRecreate() {
        val dao = Repo.dao; val n = System.currentTimeMillis() % 100_000
        val id = "rot$n"; val was = "Поворот $n"; val now = "Після повороту $n"
        fun mine() = runBlocking { dao.lastIn("a_b", 200) }.filter { it.fromMe && it.type == "text" }
        J.launchFake().use { s ->   // у чат — дотиком: «start» після повороту відкрив би його вдруге
            runBlocking { dao.insert(ua.dvoie.chat.data.Msg(id, "a_b", true, "text", was, System.currentTimeMillis(), 2, seen = true)) }   // своє: репліки з прикладу в довгому прогоні виїжджають з екрана
            rule.openOksana()
            rule.waitText(was).performClick()
            rule.waitText(t("Редагувати")).performClick()
            rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodes(hasSetTextAction())[0].performTextReplacement(now)
            val before = mine().size
            s.recreate()
            runCatching { rule.waitText(now) }.onFailure { J.shot("rotate_lost"); throw AssertionError("після повороту правки не видно (знімок rotate_lost)", it) }; Thread.sleep(800)
            rule.waitDesc(t("Зберегти")).performClick()   // саме «Зберегти»: режим правки пережив поворот
            runCatching { rule.waitUntil(J.WAIT) { runBlocking { dao.msg(id) }?.text == now } }
                .onFailure { J.shot("rotate_edit"); throw AssertionError("правка не дійшла: ${mine().take(3).map { it.id + "=" + it.text }}", it) }
            assertEquals("нового повідомлення немає", before, mine().size)
            runBlocking { dao.forget(id) }
        }
    }
}
