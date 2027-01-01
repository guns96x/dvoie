package ua.dvoie.chat.journeys

import android.graphics.Bitmap
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.SharedWall
import ua.dvoie.chat.ui.Backdrop

/** Спільний фон чату (29.12.2026): приходить від іншого, діє останній, чуже сміття не шкодить. Дорога між телефонами — tools/e2e/89_wall_*. */
class SharedWallTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun clean() = Backdrop.forget(ctx)
    @After fun after() = Backdrop.forget(ctx)

    private fun pic(color: Int, w: Int = 600, h: Int = 1300) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }
    private fun noise(w: Int, h: Int): Bitmap { val r = java.util.Random(7); return Bitmap.createBitmap(IntArray(w * h) { 0xFF000000.toInt() or r.nextInt(0x1000000) }, w, h, Bitmap.Config.ARGB_8888) }
    private fun wire(b: Bitmap?, at: Long, d: Double = .3) = JSONObject().put("at", at).apply { if (b != null) put("p", Crypto.b64e(SharedWall.pack(b))).put("d", d) }
    private fun come(w: JSONObject, from: String = "b") = runBlocking { SharedWall.on("a_b", from, "Оксана", w) }

    @Test fun lastOneWins() {
        come(wire(pic(0xFFFF0000.toInt()), 100)); val one = Backdrop.own(ctx, "a_b")!!
        assertTrue(one.shared); assertEquals(.3f, one.dim, .001f); assertNull("в іншому чаті нічого", Backdrop.of(ctx, "c_d"))
        come(wire(pic(0xFF0000FF.toInt()), 90, .1)); assertEquals("запізніле старе не вертається", .3f, Backdrop.own(ctx, "a_b")!!.dim, .001f)
        come(wire(pic(0xFF0000FF.toInt()), 100, .1), from = "a"); assertEquals("водночас — однаково в обох", .3f, Backdrop.own(ctx, "a_b")!!.dim, .001f)
        come(wire(pic(0xFF0000FF.toInt()), 100, .5), from = "z"); assertEquals(.5f, Backdrop.own(ctx, "a_b")!!.dim, .001f)
        come(wire(null, 101)); assertNull("прибрали в усіх", Backdrop.own(ctx, "a_b"))
    }

    @Test fun removingKeepsMine() = runBlocking {
        come(wire(pic(0xFFFF0000.toInt()), 100)); Backdrop.set(ctx, "a_b", pic(0xFF00FF00.toInt()), 0, .6f)   // «лише в мене» поверх спільного
        assertNull("своє іншим не віддаємо", SharedWall.state("a_b"))
        come(wire(null, 200)); assertEquals("своє лишилось", .6f, Backdrop.own(ctx, "a_b")!!.dim, .001f)
        come(wire(pic(0xFF0000FF.toInt()), 300)); assertTrue("новий спільний діє в обох", Backdrop.own(ctx, "a_b")!!.shared)
        val s = SharedWall.state("a_b")!!; assertEquals(300L, s.getLong("at")); assertEquals("b", s.getString("by")); assertNotNull(SharedWall.read(s.getString("p")))
    }

    @Test fun rubbishDoesNothing() {
        for (w in listOf(JSONObject(), JSONObject().put("at", -5).put("p", "x"), JSONObject().put("at", 5).put("p", "не картинка"), JSONObject().put("at", Long.MAX_VALUE).put("p", "AAAA"),
            JSONObject().put("at", 5).put("p", "A".repeat(2_000_000)), wire(pic(-1, 5000, 8), 5).put("p", bytes(pic(-1, 5000, 8))))) { come(w); assertNull(w.toString().take(60), Backdrop.own(ctx, "a_b")) }
        come(wire(pic(-1), 6).put("d", "NaN")); assertEquals(0f, Backdrop.own(ctx, "a_b")!!.dim, 0f)
    }
    private fun bytes(b: Bitmap) = Crypto.b64e(java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())

    @Test fun fitsOneMessage() {
        val a = SharedWall.pack(noise(1200, 2400)); assertTrue("найгірше фото: ${a.size}", a.size <= 160_000); assertNotNull(SharedWall.read(Crypto.b64e(a)))
        assertNotNull("маленьке", SharedWall.read(Crypto.b64e(SharedWall.pack(pic(-1, 20, 40)))))
    }

    /** Під кодом під примусом спільного фону справжнього чату не видно. */
    @Test fun hiddenUnderDuress() { come(wire(pic(-1), 9)); try { Repo.enterDecoy(); assertNull(Backdrop.of(ctx, "a_b")) } finally { Repo.leaveDecoy() }; assertNotNull(Backdrop.of(ctx, "a_b")) }

    /** Панель: в особистому чаті одразу стоїть «У нас обох»; прибрати можна в обох або лише в себе. */
    @Test fun sheetOffersBoth() {
        come(wire(pic(0xFF3366AA.toInt()), 100))
        J.launchFake().use { sc ->
            sc.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { ua.dvoie.chat.ui.DvoieTheme { ua.dvoie.chat.ui.BackdropSheet("a_b") {} } } }) }
            rule.waitUntil(8_000) { rule.onAllNodes(hasText(J.t("У нас обох"))).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText(J.t("У нас обох")).and(androidx.compose.ui.test.isSelected())).assertExists("типово — в обох")
            rule.onNodeWithText(J.t("Прибрати в нас обох")).performScrollTo().assertExists(); Thread.sleep(500); J.shot("wall_shared_sheet")
            rule.onNodeWithText(J.t("Прибрати лише в мене")).performScrollTo().performClick()
            rule.waitUntil(5_000) { Backdrop.own(ctx, "a_b") == null }
        }
        assertFalse(Backdrop.gone(ctx, "a_b"))
    }
}
