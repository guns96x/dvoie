package ua.dvoie.chat.journeys

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Keepsake
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.SharedWall
import ua.dvoie.chat.ui.Backdrop

/** Знахідки Astra 30.12.2026 (tools/audit/out/astra-review-251.md): файли через Cloudflare, спільний фон, вихід з акаунта. */
class AstraTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val cloud get() = ctx.getSharedPreferences("cloud", 0)
    @After fun after() { Backdrop.forget(ctx); Keepsake.away(ctx, "ownerA", forever = true); cloud.edit().clear().commit() }

    /** Чужий зашифрований стікер ще не завантажено: переслати нічого — співрозмовник отримав би порожнє. */
    @Test fun stickerWithoutFileIsNotForwarded() {
        val m = Msg("ST1", "a_b", false, "sticker", null, 1, 1)
        assertFalse(Repo.canForward(m.copy(remotePath = "cf/30/" + "a".repeat(22) + "/" + "b".repeat(22), mediaKey = "k")))
        assertFalse(Repo.canForward(m.copy(remotePath = "media/a_b/x", mediaKey = "k")))
        assertTrue("стікер за посиланням — можна", Repo.canForward(m.copy(remotePath = "https://media.klipy.com/x.webp")))
    }

    /** Вийшли з акаунта: наступній людині — нічого про попередню, а сама адреса сервера лишається; повернувся — недостерте достираємо. */
    @Test fun cloudForgetsAccount() {
        val path = "cf/30/" + "a".repeat(22) + "/" + "b".repeat(22)
        cloud.edit().putString("url", "https://x").putBoolean("files", true).putBoolean("ok", true).putString("told", "ownerA:true").putString("pass", "s").putLong("at", 5).putLong("w_m1", 5).putLong("a_m2", 5).putStringSet("rm", setOf(path)).commit()
        Keepsake.away(ctx, "ownerA"); assertEquals(setOf("url", "files"), cloud.all.keys)
        Keepsake.back(ctx, "ownerB"); assertFalse("чуже недостерте — іншій людині", cloud.contains("rm"))
        Keepsake.back(ctx, "ownerA"); assertEquals(setOf(path), cloud.getStringSet("rm", null))
    }

    /** Спільний фон збираємо до надсилання, а людина тієї ж миті ставить «лише в мене»: особисте фото в конверт не потрапляє ніколи. */
    @Test fun personalWallNeverLeaks() = runBlocking {
        fun pic(c: Int) = Bitmap.createBitmap(300, 650, Bitmap.Config.ARGB_8888).also { it.eraseColor(c) }
        val red = pic(0xFFFF0000.toInt()); val green = pic(0xFF00FF00.toInt()); Backdrop.stamp(ctx, "a_b", 5, "a")
        val swap = launch(Dispatchers.IO) { while (isActive) { Backdrop.set(ctx, "a_b", red, 0, 0f, shared = true); Backdrop.set(ctx, "a_b", green, 0, 0f) } }
        var seen = 0; var leaked = 0
        try { val end = System.currentTimeMillis() + 12_000; while (System.currentTimeMillis() < end) {
            val p = SharedWall.state("a_b")?.optString("p").orEmpty(); if (p.isEmpty()) continue
            seen++; val b = Crypto.b64d(p).let { BitmapFactory.decodeByteArray(it, 0, it.size) }; if (b.getPixel(b.width / 2, b.height / 2) and 0xFF00 > 0x8000) leaked++
        } } finally { swap.cancel() }
        assertTrue("спільного так і не побачили", seen > 0); assertEquals("особисте фото пішло іншим, разів із $seen", 0, leaked)
    }
}
