package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Backup
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.Media
import ua.dvoie.chat.ui.AppLock
import java.io.File

/** Найдорожче: копія, що справді повертає все, і коди, що пускають лише кого слід. До 23.12.2026 цього не перевіряв жоден автоматичний тест (покриття 3 і 8 %). */
@RunWith(AndroidJUnit4::class)
class SafeTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val lock = ctx.getSharedPreferences("lock", 0)
    private fun msg(id: String, chat: String = "S_a", type: String = "text", text: String? = null) = Msg(id, chat, id.endsWith("1"), type, text, 1_700_000_000_000L + id.hashCode() % 1000, 3, seen = true)
    private fun wipe() = runBlocking { Repo.dao.clearMessages(); listOf("S_a", "g" + "1".repeat(32), "S_new").forEach { Repo.dao.deleteChat(it) } }

    @Before fun clean() { AppLock.disable(); lock.edit().clear().commit(); wipe() }
    @After fun back() { if (Repo.inDecoy) Repo.leaveDecoy(); AppLock.disable(); lock.edit().clear().commit(); wipe(); Backup.clearState() }

    @Test fun backupBringsEverythingBack() = runBlocking {
        val d = Repo.dao; val gid = "g" + "1".repeat(32); val bytes = kotlin.random.Random(5).nextBytes(300_000)
        d.upsertChat(Chat("S_a", "ua", "Оленка", "olenka", null, "AAAA")); d.upsertChat(Chat(gid, "", "Родина", "", null, "", kind = 1, members = "[]", role = "admin"))
        val f = File(Media.dir(ctx), "S3.jpg").apply { writeBytes(bytes) }; val gone = File(Media.dir(ctx), "S4.jpg").apply { writeBytes(bytes) }
        d.insert(msg("S1", text = "Привіт, це 😀 «лапки» і\nдва рядки")); d.insert(msg("S2", gid, text = "Групове").copy(sender = "ub", rx = """{"ub":"❤️"}"""))
        d.insert(msg("S3", type = "image").copy(localPath = f.path, mime = "image/jpeg", fileSize = bytes.size.toLong(), fileHash = "h".repeat(44), dl = 0))
        d.insert(msg("S4", type = "image").copy(localPath = gone.path, mime = "image/jpeg", dl = 0)); d.insert(msg("S5", text = "Таємне одноразове").copy(once = true))
        val soon = System.currentTimeMillis() + 86_400_000L
        d.insert(msg("P1", text = "Завтра").copy(fromMe = true, status = 0, sendAt = soon)); d.insert(msg("P2", text = "Не пішло").copy(fromMe = true, status = -1)); d.insert(msg("P3", text = "Минуле").copy(fromMe = true, status = 0, sendAt = 1_700_000_000_000L))
        d.insert(msg("P4", type = "image").copy(fromMe = false, lite = true, hq = """{"p":"x"}"""))
        repeat(2500) { d.insert(msg("Sx$it", text = "Рядок $it")) }   // більше за сторінку в 1000
        val out = File(ctx.cacheDir, "safe.dvb"); gone.delete()   // файл зник, поки збирали, — копія має вийти
        Backup.exportFile(ctx, out, "пароль 1234", media = true)
        assertFalse("листування видно у файлі", String(out.readBytes(), Charsets.UTF_8).contains("Групове"))
        wipe(); f.delete()
        assertNotNull(runCatching { out.inputStream().use { Backup.restore(ctx, it, "не той") } }.exceptionOrNull()); assertEquals("чужий пароль нічого не вніс", 0, d.countAll())
        val cut = File(ctx.cacheDir, "cut.dvb").apply { writeBytes(out.readBytes().copyOf((out.length() - 40).toInt())) }
        assertNotNull("обрізаний файл — помилка, а не «готово»", runCatching { cut.inputStream().use { Backup.restore(ctx, it, "пароль 1234") } }.exceptionOrNull())
        repeat(2) { round ->   // удруге — нічого не подвоює
            out.inputStream().use { Backup.restore(ctx, it, "пароль 1234") }
            assertEquals("раунд $round", 2508, d.countAll())
        }
        assertEquals("Привіт, це 😀 «лапки» і\nдва рядки", d.msg("S1")!!.text); assertEquals("""{"ub":"❤️"}""", d.msg("S2")!!.rx); assertEquals("ub", d.msg("S2")!!.sender)
        val m = d.msg("S3")!!; assertArrayEquals("фото байт у байт", bytes, File(m.localPath!!).readBytes()); assertEquals(0, m.dl); assertEquals("h".repeat(44), m.fileHash)
        assertEquals("заплановане піде у свій час", 0 to soon, d.msg("P1")!!.let { it.status to it.sendAt }); for (i in listOf("P2", "P3")) assertEquals("не надіслане — не з галочкою", -1 to 0L, d.msg(i)!!.let { it.status to it.sendAt })
        assertTrue("само не йде", ctx.getSharedPreferences("hopeless", 0).let { it.contains("P2") && it.contains("P3") }); ctx.getSharedPreferences("hopeless", 0).edit().clear().commit()
        assertTrue("чекає чіткого", d.msg("P4")!!.lite)
        assertNull("одноразове в копію не йде", d.msg("S5")); assertNull(d.msg("S4")!!.localPath)
        assertEquals("Оленка", d.chat("S_a")!!.peerName); assertEquals("admin", d.chat(gid)!!.role)
        listOf(out, cut).forEach { it.delete() }; File(m.localPath!!).delete(); Unit
    }

    /** Вихід з акаунта посеред відновлення: старі чати не дописуються вже новій людині. */
    @Test fun leavingStopsRestore() = runBlocking {
        val d = Repo.dao; d.upsertChat(Chat("S_a", "ua", "Оленка", "olenka", null, "AAAA")); repeat(4000) { d.insert(msg("L$it", text = "Рядок $it")) }
        val out = File(ctx.cacheDir, "leave.dvb"); Backup.exportFile(ctx, out, "пароль 1234", media = false); wipe()
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { out.inputStream().use { Backup.restore(ctx, it, "пароль 1234") } } }
        while (d.countAll() < 50) kotlinx.coroutines.delay(5)
        Backup.leave(ctx, null); d.clearMessages(); d.clearChats(); job.join(); kotlinx.coroutines.delay(300)
        assertEquals("після виходу нічого не дописано", 0, d.countAll()); out.delete(); Unit
    }

    /** Під кодом під примусом вийшли з акаунта: доки ніхто не ввійшов — чекаємо; увійшла інша людина — чужого не бачить. */
    @Test fun hiddenChatsBelongToOwner() = runBlocking {
        val app = ctx.getSharedPreferences("app", 0)
        Repo.dao.upsertChat(Chat("S_a", "ua", "Оленка", "olenka", null, "AAAA")); Repo.dao.insert(msg("S1", text = "Справжнє"))
        AppLock.setPin("1234"); AppLock.setDuress("5678"); AppLock.locked.value = true; assertTrue(AppLock.check("5678")); app.edit().putString("decoy_of", "owner").commit()
        AppLock.locked.value = true; assertTrue("код відмикає", AppLock.check("1234")); assertTrue("але переписка чекає на власника", Repo.inDecoy); assertNull(Repo.dao.msg("S1"))
        Repo.leaveDecoy("owner"); assertEquals("Справжнє", Repo.dao.msg("S1")!!.text)
        AppLock.locked.value = true; assertTrue(AppLock.check("5678")); app.edit().putString("decoy_of", "owner").commit()
        Repo.leaveDecoy("stranger"); assertFalse(Repo.inDecoy); assertNull("чужа переписка", Repo.dao.msg("S1")); assertTrue(Repo.dao.chats().none { it.chatId == "S_a" })
    }

    /** П'ять невдалих — пауза, і навіть правильний код чекає; перезапуск застосунку паузи не скидає. */
    @Test fun wrongCodesMakeYouWait() {
        AppLock.setPin("1234"); AppLock.locked.value = true
        repeat(4) { assertFalse(AppLock.check("0000")) }; assertEquals(0L, AppLock.waitLeftMs())
        assertFalse(AppLock.check("9999")); assertTrue(AppLock.waitLeftMs() in 25_000L..30_000L)
        assertFalse("під час паузи — ні", AppLock.check("1234")); AppLock.init(ctx); assertTrue(AppLock.locked.value); assertTrue("перезапуск", AppLock.waitLeftMs() > 0)
        lock.edit().putLong("failAt", android.os.SystemClock.elapsedRealtime() - 31_000).commit()
        assertTrue(AppLock.check("1234")); assertFalse(AppLock.locked.value); assertEquals(0, lock.getInt("fails", -1))
    }

    /** Код під примусом: порожньо, а основний код повертає все разом із тим, що прийшло за цей час. */
    @Test fun duressHidesAndGivesBack() = runBlocking {
        Repo.dao.upsertChat(Chat("S_a", "ua", "Оленка", "olenka", null, "AAAA")); Repo.dao.insert(msg("S1", text = "Справжнє"))
        AppLock.setPin("1234"); AppLock.setDuress("5678"); AppLock.setWipe("4321"); AppLock.locked.value = true
        assertTrue(AppLock.isTaken("1234") && AppLock.isTaken("5678") && AppLock.isTaken("4321")); assertFalse(AppLock.isTaken("1111"))
        assertTrue(AppLock.check("5678")); assertTrue(Repo.inDecoy); assertFalse(AppLock.locked.value)
        assertTrue("видно справжні чати", Repo.dao.chats().isEmpty()); assertNull(Repo.dao.msg("S1"))
        Repo.dao.upsertChat(Chat("S_new", "un", "Нова", "new", null, "AAAA")); Repo.dao.insert(msg("S9", "S_new", text = "Прийшло тим часом"))
        AppLock.locked.value = true; assertFalse(AppLock.check("0000")); assertTrue(Repo.inDecoy)
        assertTrue("удруге код під примусом нічого не стирає", AppLock.check("5678")); assertNotNull(Repo.dao.msg("S9"))
        AppLock.locked.value = true; assertTrue(AppLock.check("1234")); assertFalse(Repo.inDecoy)
        assertEquals("Справжнє", Repo.dao.msg("S1")!!.text); assertEquals("Прийшло тим часом", Repo.dao.msg("S9")!!.text); assertEquals("Нова", Repo.dao.chat("S_new")!!.peerName)
    }

    /** «Екстрене стирання» в «порожньому» застосунку: стирає лише порожнє. Справжні фото й нагадування — на місці, коли власник повернеться. */
    @Test fun decoyWipeSparesHidden() = runBlocking {
        val f = File(Media.dir(ctx), "S9.jpg").apply { writeBytes(ByteArray(9) { 7 }) }; Repo.dao.upsertChat(Chat("S_a", "ua", "Оленка", "olenka", null, "AAAA")); Repo.dao.insert(msg("S9", type = "image").copy(localPath = f.path, dl = 0))
        ua.dvoie.chat.data.Reminders.remindMsg(ctx, "S_a", "S9", System.currentTimeMillis() + 86_400_000L, "справжнє")
        Repo.enterDecoy(); val g = File(Media.dir(ctx), "D1.jpg").apply { writeBytes(ByteArray(9)) }; Repo.dao.insert(msg("D1", type = "image").copy(localPath = g.path, dl = 0))
        Repo.wipeLocal(); assertEquals(0, Repo.dao.countAll()); assertFalse("файл порожнього режиму", g.exists()); Repo.leaveDecoy()
        assertTrue("справжнє фото стерто з порожнього режиму", f.exists()); assertNotNull(ua.dvoie.chat.data.Reminders.saved(ctx, "m_S9")); ua.dvoie.chat.data.Reminders.clear(ctx); f.delete(); Unit
    }

    /** Хто знає код під примусом, не має з його допомогою підбирати основний без пауз: чотири спроби, «свій» код, ще чотири… */
    @Test fun duressDoesNotResetGuessing() {
        AppLock.setPin("1111"); AppLock.setDuress("2222"); AppLock.locked.value = true
        repeat(4) { assertFalse(AppLock.check("900$it")) }; assertTrue(AppLock.check("2222")); assertTrue(Repo.inDecoy)
        assertFalse(AppLock.check("9009")); assertTrue("п'ята помилка — пауза, хоч між ними й був код під примусом", AppLock.waitLeftMs() > 0)
    }

    /** Те саме через налаштування «порожнього» застосунку: «Змінити код» повертає листування, якщо вгадати основний, — тож і там спроби рахуються. Свій код і палець рахунку не скидають. */
    @Test fun decoySettingsAreNoOracle() {
        AppLock.setPin("1111"); AppLock.setDuress("2222"); AppLock.locked.value = true; assertTrue(AppLock.check("2222"))
        assertNull(AppLock.choose("3001")); AppLock.locked.value = true; assertTrue("свій код діє", AppLock.check("3001")); AppLock.locked.value = true; AppLock.unlock()
        repeat(3) { assertNull(AppLock.choose("300${it + 2}")) }; assertEquals(0L, AppLock.waitLeftMs()); assertNull(AppLock.pretend("d", "3005"))
        assertTrue("п'ята спроба — пауза", AppLock.waitLeftMs() > 0); assertNotNull("під час паузи й основний не діє", AppLock.choose("1111")); assertNotNull(AppLock.pretend("w", "1111")); assertTrue(Repo.inDecoy)
        lock.edit().putLong("failAt", android.os.SystemClock.elapsedRealtime() - 40_000).commit(); assertNull("минула — власник повертається", AppLock.choose("1111")); assertFalse(Repo.inDecoy)
    }

    /** Пауза, що вже минула, не оживає після перезавантаження: годинник телефона починається з нуля, і замок до години не приймав нічого. */
    @Test fun oldPauseDoesNotComeBack() {
        AppLock.setPin("1234"); AppLock.locked.value = true; repeat(5) { assertFalse(AppLock.check("0000")) }
        lock.edit().putLong("failAt", android.os.SystemClock.elapsedRealtime() - 31_000).commit(); assertTrue(AppLock.check("1234"))
        if (lock.contains("failAt")) lock.edit().putLong("failAt", android.os.SystemClock.elapsedRealtime() + 5_000_000).commit()   // так запис виглядає після перезавантаження
        assertEquals(0L, AppLock.waitLeftMs()); assertEquals("«Забули код?» зникло", 0, AppLock.fails)
    }

    /** Коди, «задані» в порожньому застосунку, лишаються заданими й діють — інакше видно, що він не справжній; зі справжнім кодом зникають. */
    @Test fun codesSetInDecoyLookReal() {
        AppLock.setPin("1111"); AppLock.setDuress("2222"); AppLock.locked.value = true; repeat(3) { AppLock.check("900$it") }; assertEquals(3, AppLock.fails)
        assertTrue(AppLock.check("2222")); assertEquals("після входу «Забули код?» зникає, як завжди", 0, AppLock.fails); assertFalse(AppLock.fakeDuress.value)
        assertNull(AppLock.pretend("d", "7777")); AppLock.init(ctx); assertTrue("і після перезапуску", AppLock.fakeDuress.value); assertNotNull("такий самий для стирання — ні", AppLock.pretend("w", "7777"))
        AppLock.locked.value = true; assertTrue(AppLock.check("7777")); assertTrue(Repo.inDecoy); assertTrue("справжній на місці", AppLock.isTaken("1111") && AppLock.isTaken("2222"))
        AppLock.locked.value = true; assertTrue(AppLock.check("1111")); assertFalse(Repo.inDecoy); assertFalse(AppLock.fakeDuress.value); AppLock.locked.value = true; assertFalse(AppLock.check("7777"))
    }

    /** Екран копій у порожньому застосунку не каже, що справжня копія є, і нічого в ній не міняє. */
    @Test fun decoyKnowsNoBackup() {
        val real = ctx.getSharedPreferences("backup", 0); val was = real.all.toMap()
        try {
            Backup.setFolder(ctx, "content://x/tree/y", "Папка"); Backup.setDest(ctx, Backup.Dest.FOLDER); real.edit().putLong("last", System.currentTimeMillis()).putLong("lastSize", 1_400_000_000L).commit()
            Repo.enterDecoy(); assertEquals(Backup.Dest.NONE, Backup.dest(ctx)); assertEquals(0L, Backup.lastOk(ctx)); assertEquals(0L, Backup.lastSize(ctx)); assertFalse(Backup.summary().contains("Папка"))
            Backup.setOptions(ctx, schedule = 2, keep = 3); Backup.setDest(ctx, Backup.Dest.NONE); assertEquals("але тут запам'ятовується", 3, Backup.keep(ctx)); Repo.leaveDecoy()
            assertEquals(Backup.Dest.FOLDER, Backup.dest(ctx)); assertEquals(1, Backup.schedule(ctx)); assertEquals(5, Backup.keep(ctx))
        } finally { real.edit().clear().commit(); was.forEach { (k, v) -> real.edit().apply { when (v) { is String -> putString(k, v); is Int -> putInt(k, v); is Long -> putLong(k, v); is Boolean -> putBoolean(k, v) } }.commit() }; Backup.reschedule(ctx) }
    }

    /** Голосове на паузі: ім'я контакту зі смужкою плеєра не лишається над порожнім списком. */
    @Test fun playerForgetsInDecoy() {
        val f = File(ctx.cacheDir, "p.wav").apply { outputStream().use { o -> val n = 16_000; val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2); o.write(h.array()); o.write(ByteArray(n * 2)) } }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { ua.dvoie.chat.media.AudioPlayer.toggle("S1", f.path, "Оленка", "S_a") }
        assertEquals("S1", ua.dvoie.chat.media.AudioPlayer.state.value.id); Repo.enterDecoy(); InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertNull(ua.dvoie.chat.media.AudioPlayer.state.value.id); f.delete()
    }
}
