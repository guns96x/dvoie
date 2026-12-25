package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Held
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.signal.Sig
import ua.dvoie.chat.ui.AppLock
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Ядро, 24.12.2026 (читання всього коду): те, що губилось лише за збігу обставин, — паралельні зміни, порушений порядок, файли старої версії. */
@RunWith(AndroidJUnit4::class)
class CoreTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val lock = ctx.getSharedPreferences("lock", 0)
    private val chat = "C_core"
    private fun msg(id: String, text: String? = "т", ts: Long = System.currentTimeMillis(), mine: Boolean = false) = Msg(id, chat, mine, "text", text, ts, 1, seen = true)
    @Before fun clean(): Unit = runBlocking { AppLock.disable(); lock.edit().clear().commit(); Repo.dao.clearMessages(); Repo.dao.clearHeld(); Repo.dao.deleteChat(chat); Repo.dao.upsertChat(Chat(chat, "peer", "Оленка", "olenka", null, "AAAA")) }
    @After fun back(): Unit = runBlocking { if (Repo.inDecoy) Repo.leaveDecoy(); AppLock.disable(); lock.edit().clear().commit(); Repo.dao.clearMessages(); Repo.dao.clearHeld(); Repo.dao.deleteChat(chat) }

    /** Чернетка, ім'я, ключ і склад міняються з різних корутин: жодна зміна не затирає іншої. */
    @Test fun chatChangesDoNotClobber() = runBlocking {
        val d = Repo.dao
        repeat(25) { n ->
            listOf(async(Dispatchers.IO) { d.editChat(chat) { it.copy(draft = "ч$n") } }, async(Dispatchers.IO) { d.editChat(chat) { it.copy(realName = "Ім'я $n") } },
                async(Dispatchers.IO) { d.editChat(chat) { it.copy(peerKey = "K$n") } }, async(Dispatchers.IO) { d.editChat(chat) { it.copy(members = "[$n]") } }).awaitAll()
            val c = d.chat(chat)!!; assertEquals(listOf("ч$n", "Ім'я $n", "K$n", "[$n]"), listOf(c.draft, c.peerName, c.peerKey, c.members))
        }
        assertNull("зміна неіснуючого чату нічого не створює", d.editChat("C_немає") { it.copy(draft = "x") }.let { d.chat("C_немає") })
    }

    private suspend fun come(id: String, j: JSONObject) = Repo.applyHeld(chat, id, j, "peer")
    /** Правка й реакція обігнали саме повідомлення (різні конверти, різні шляхи): діють, щойно воно прийде. Чужа правка — ні. */
    @Test fun earlyEditAndReactionWait() = runBlocking {
        val id = "a".repeat(32)
        come("e1", JSONObject().put("k", "edit").put("target", id).put("x", "Виправлене")); come("r1", JSONObject().put("k", "react").put("target", id).put("e", "❤️"))
        assertNull(Repo.dao.msg(id))
        Repo.applyHeld(chat, "e2", JSONObject().put("k", "edit").put("target", id).put("x", "Підмінене"), "stranger")
        come(id, JSONObject().put("k", "msg").put("t", "text").put("x", "Перше").put("ts", System.currentTimeMillis()))
        val m = Repo.dao.msg(id)!!; assertEquals("Виправлене", m.text); assertTrue(m.edited); assertEquals("❤️", m.reactionPeer)
        assertTrue("журнал прибрано", Repo.dao.held(Held.AHEAD).none { it.id.startsWith("ahead:$id") && it.sender == "peer" })
    }

    /** «Очистити історію» в обох: лише те, що було до неї; нове й ще не надіслане лишаються. */
    @Test fun clearingKeepsNewer() = runBlocking {
        val t = System.currentTimeMillis() - 100_000; for (i in 1..5) Repo.dao.insert(msg("c$i", ts = t + i * 1_000))
        Repo.dao.clearUpTo(chat, t + 3_000); assertEquals(listOf("c5", "c4"), Repo.dao.lastIn(chat, 20).map { it.id })
    }

    /** Годинник телефона відстає від співрозмовникового: моя відповідь однаково стоїть після його повідомлення. */
    @Test fun answerStandsAfterQuestion() = runBlocking {
        val ahead = System.currentTimeMillis() + 90_000; Repo.dao.insert(msg("q", ts = ahead)); assertEquals(ahead + 1, Repo.stamp(chat))
        Repo.dao.insert(msg("q2", ts = System.currentTimeMillis() + 3 * 86_400_000L)); assertTrue("збитий на дні годинник свого часу не нав'язує", Repo.stamp(chat) < System.currentTimeMillis() + 1_000)
    }

    // ---------- файли й ключі попередньої версії ----------
    private fun nonce(i: Long) = ByteBuffer.allocate(12).putInt(0).putLong(i).array()
    /** Як шифрували файли до 2.23.1 включно: незалежний запис того самого формату. */
    private fun old(data: ByteArray, key: ByteArray, mode: Int): ByteArray {
        val size = if (mode == Cipher.ENCRYPT_MODE) 65_536 else 65_552; val parts = if (data.isEmpty()) listOf(ByteArray(0)) else data.toList().chunked(size) { it.toByteArray() }
        val out = ByteArrayOutputStream()
        parts.forEachIndexed { i, p -> val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(i.toLong()))); c.updateAAD(byteArrayOf(if (i == parts.lastIndex) 1 else 0)); out.write(c.doFinal(p)) }
        return out.toByteArray()
    }
    @Test fun filesOpenBothWays() {
        val key = Crypto.random(32)
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 200_001)) {
            val data = kotlin.random.Random(n).nextBytes(n); val sealed = ByteArrayOutputStream(); val h1 = Crypto.encryptFile(ByteArrayInputStream(data), sealed, key)
            assertArrayEquals("$n: стара версія читає нове", data, old(sealed.toByteArray(), key, Cipher.DECRYPT_MODE))
            val plain = ByteArrayOutputStream(); val h2 = Crypto.decryptFile(ByteArrayInputStream(old(data, key, Cipher.ENCRYPT_MODE)), plain, key)
            assertArrayEquals("$n: нова читає старе", data, plain.toByteArray()); assertEquals("$n: відбиток", h1, h2)
            if (n > 0) { val bad = sealed.toByteArray().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }; assertNotNull("$n: підміна", runCatching { Crypto.decryptFile(ByteArrayInputStream(bad), ByteArrayOutputStream(), key) }.exceptionOrNull()) }
            if (n > 65_536) assertNotNull("$n: обрізаний файл — не «готово»", runCatching { Crypto.decryptFile(ByteArrayInputStream(sealed.toByteArray().copyOf(65_552)), ByteArrayOutputStream(), key) }.exceptionOrNull())
        }
    }
    /** Ключі Signal старої версії (цілий файл під Keystore) відкриваються, нові — теж; зіпсований файл — помилка, а не порожні ключі. */
    @Test fun oldKeyFileOpens() {
        val data = Crypto.random(50_000); val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, Sig.ksKey()); val was = c.iv + c.doFinal(data)
        assertArrayEquals(data, Sig.unwrap(was)); val now = Sig.wrap(data); assertEquals("DVS2", String(now.copyOf(4))); assertArrayEquals(data, Sig.unwrap(now))
        val bad = now.also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() }; assertNotNull(runCatching { Sig.unwrap(bad) }.exceptionOrNull())
    }

    // ---------- замок ----------
    /** Незамкнений телефон у чужих руках: без чинного коду захист не зняти, а вгадування має ту саму паузу, що й на замку. */
    @Test fun lockChangesOnlyWithCode() {
        AppLock.setPin("1234"); assertFalse(AppLock.verify("0000")); assertTrue(AppLock.verify("1234"))
        repeat(5) { AppLock.verify("999$it") }; assertTrue(AppLock.waitLeftMs() > 0); assertFalse("пауза діє й тут", AppLock.verify("1234"))
    }
    /** Посилання набрали без зв'язку: картки немає, але «немає» не запам'ятовуємо — інакше її не було б, доки застосунок не перезапустять. */
    @Test fun linkCardIsAskedAgainAfterOffline() = runBlocking {
        val url = "https://127.0.0.1:9/page"   // тут ніхто не відповідає — як і без мережі
        assertNull(ua.dvoie.chat.data.LinkPreview.fetch(url)); assertFalse(ua.dvoie.chat.data.LinkPreview.remembers(url))
    }
    /** Ключі відкриваються окремим потоком: хто прийшов одразу після [Sig.open], має дочекатись, а не побачити «не готово». */
    @Test fun keysAreReadyRightAfterOpen() {
        val f = Sig::class.java.getDeclaredField("ready").apply { isAccessible = true }
        repeat(20) { f.setBoolean(Sig, false); Sig.open(ctx); assertNotNull("ключі ще не відкрито", Sig.myIdentity()) }
    }
    /** Під примусом «вимкнули» й «змінили» код: власник однаково повертає листування своїм, і саме він знову чинний. */
    @Test fun decoyCannotLoseRealCode() = runBlocking {
        Repo.dao.insert(msg("real", "Справжнє")); AppLock.setPin("1234"); AppLock.setDuress("5678"); AppLock.setWipe("4321"); AppLock.locked.value = true; assertTrue(AppLock.check("5678"))
        assertTrue("чинний тут — код під примусом", AppLock.verify("5678")); AppLock.disable(); assertFalse(AppLock.enabled.value); AppLock.init(ctx); assertFalse("і після перезапуску", AppLock.enabled.value || AppLock.locked.value)
        assertNull("новий код приймає", AppLock.choose("8888")); assertTrue(AppLock.enabled.value); AppLock.locked.value = true; assertTrue(AppLock.check("8888")); assertTrue(Repo.inDecoy); assertNull(Repo.dao.msg("real"))
        assertNull("основний код у налаштуваннях повертає все", AppLock.choose("1234")); assertFalse(Repo.inDecoy); assertEquals("Справжнє", Repo.dao.msg("real")!!.text)
        AppLock.locked.value = true; assertFalse("код, заданий під примусом, більше не діє", AppLock.check("8888")); assertTrue(AppLock.check("1234"))
        assertTrue("справжні коди на місці", AppLock.isTaken("5678") && AppLock.isTaken("4321"))
    }
}
