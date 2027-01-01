package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** Файли через Cloudflare: як поводиться телефон, коли щось іде не так. Сам сервер перевіряють cloud/test на рушії Cloudflare. */
class CloudDoorTest {
    private class Req(val how: String, val path: String, val head: Map<String, String>, val body: ByteArray)
    /** [cut] — стільки байтів віддати й обірвати; код 0 — обірвати замість відповіді. */
    private class Rep(val code: Int, val body: ByteArray = "{}".toByteArray(), val cut: Int = Int.MAX_VALUE) { constructor(code: Int, s: String) : this(code, s.toByteArray()) }
    private class Server(private val reply: (Req) -> Rep) : Closeable {
        private val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${ss.localPort}"; val seen: MutableList<Req> = Collections.synchronizedList(ArrayList())
        fun did() = seen.map { it.how + " " + it.path }
        init { thread(isDaemon = true) { while (true) { val s = try { ss.accept() } catch (_: IOException) { break }; thread(isDaemon = true) { runCatching { s.use(::serve) } } } } }
        private fun line(i: InputStream): String? { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0) return null; if (c == 10) return b.toString().trimEnd('\r'); b.append(c.toChar()) } }
        private fun serve(s: Socket) {
            val i = BufferedInputStream(s.getInputStream()); val o = s.getOutputStream()
            while (true) {
                val (how, path) = (line(i) ?: return).split(' '); val head = HashMap<String, String>()
                while (true) { val l = line(i) ?: return; if (l.isEmpty()) break; head[l.substringBefore(':').lowercase()] = l.substringAfter(':').trim() }
                val n = head["content-length"]?.toInt() ?: 0; val body = ByteArray(n); var got = 0
                while (got < n) { val k = i.read(body, got, n - got); if (k < 0) return; got += k }
                val q = Req(how, path, head, body); seen += q; val r = reply(q); if (r.code == 0) return
                o.write("HTTP/1.1 ${r.code} x\r\ncontent-length: ${r.body.size}\r\n\r\n".toByteArray()); o.write(r.body, 0, minOf(r.cut, r.body.size)); o.flush()
                if (r.cut < r.body.size) return
            }
        }
        override fun close() = ss.close()
    }

    private val open = ArrayList<Closeable>(); private val files = ArrayList<File>()
    @After fun tidy() { open.forEach { it.close() }; files.forEach { it.delete() } }
    private fun server(reply: (Req) -> Rep) = Server(reply).also { open += it }
    private fun file(n: Int) = File.createTempFile("cloud", ".enc").also { it.writeBytes(Random(n).nextBytes(n)); files += it }
    private val http = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).followRedirects(false).build()
    private var online = true; private val passes = ArrayList<Boolean>()
    private fun door(s: Server) = CloudDoor(s.url, http, { online }, whole = 1_000, pause = 1) { fresh -> passes += fresh; if (fresh) "new" else "old" }
    private inline fun <reified T : Throwable> fails(f: () -> Unit): T { try { f() } catch (e: Throwable) { if (e is T) return e; throw e }; fail("мало не вийти"); throw AssertionError() }

    @Test fun `не дістались — питаємо знову за 5 і 15 хвилин, далі щогодини`() { val m = 60_000L; assertEquals(listOf(720 * m, 5 * m, 15 * m, 60 * m, 60 * m), (0..4).map { Cloud.again(it) }) }

    @Test fun `дрібний файл — одним запитом, загублена відповідь — повтор`() = runBlocking {
        var n = 0; val s = server { if (++n == 1) Rep(0) else Rep(201) }; val f = file(900); var gone = 0L
        door(s).put("30/abc", "PROOF", f, { gone = it }, { fail("частин немає") })
        assertEquals(listOf("PUT /f/30/abc", "PUT /f/30/abc"), s.did()); assertEquals(900L, gone)
        assertArrayEquals(f.readBytes(), s.seen[1].body); assertEquals("PROOF", s.seen[1].head["x-del-hash"]); assertEquals("Bearer old", s.seen[1].head["authorization"])
    }

    @Test fun `немає місця — одразу відмова з причиною, без повторів`() = runBlocking {
        val s = server { Rep(507, """{"e":"day"}""") }
        val e = fails<CloudRefused> { door(s).put("14/abc", null, file(10), {}, {}) }
        assertEquals(507, e.code); assertEquals("day", e.why); assertEquals(1, s.seen.size); assertNull(s.seen[0].head["x-del-hash"])
    }

    @Test fun `перепустка не підійшла — беремо нову, і лише раз`() = runBlocking {
        val s = server { if (it.head["authorization"] == "Bearer new") Rep(201) else Rep(401) }
        door(s).put("30/abc", null, file(10), {}, {}); assertEquals(listOf(false, true), passes)
        val bad = server { Rep(401) }; assertEquals(401, fails<CloudRefused> { door(bad).put("30/abc", null, file(10), {}, {}) }.code); assertEquals(2, bad.seen.size)
    }

    @Test fun `великий файл обірвався — продовжуємо з тієї частини, що не доїхала`() = runBlocking {
        val f = file(3_500); val have = Collections.synchronizedSet(LinkedHashSet<Int>()); var broken = true
        val s = server { q -> when {
            q.how == "POST" && q.path.endsWith("/done") -> Rep(201)
            q.how == "POST" -> Rep(200, """{"part":1000,"done":[${have.joinToString(",")}]}""")
            q.path.endsWith("/3") && broken -> Rep(0)
            else -> { have += q.path.substringAfterLast('/').toInt(); Rep(201) }
        } }
        val kept = ArrayList<Int>(); val went = ArrayList<Long>()
        fails<IOException> { door(s).put("30/big", "P", f, { went += it }, { kept += it }) }
        assertEquals("місце за нами одразу, перші дві вже там", listOf(0, 1, 2), kept); assertTrue("третю пробували тричі й здались", s.did().count { it == "PUT /f/30/big/3" } in 3..4)   // четверта — сам OkHttp на старому з'єднанні
        broken = false; s.seen.clear(); went.clear()
        door(s).put("30/big", "P", f, { went += it }, { kept += it })
        assertEquals(listOf("POST /f/30/big", "PUT /f/30/big/3", "PUT /f/30/big/4", "POST /f/30/big/done"), s.did())
        assertEquals("не з нуля", 2_000L, went.first()); assertEquals(3_500L, went.last()); assertEquals("3500", s.seen[0].head["x-size"])
        assertArrayEquals(f.readBytes().copyOfRange(2_000, 3_000), s.seen[1].body); assertArrayEquals(f.readBytes().copyOfRange(3_000, 3_500), s.seen[2].body)
    }

    /** Astra, 30.12: другий обрив до першої нової частини — прийняте раніше теж рахується, інакше файл стирали й везли у Firebase з нуля. */
    @Test fun `обірвалось удруге — раніше прийняте не забуто`() = runBlocking {
        val s = server { q -> if (q.how == "POST") Rep(200, """{"part":1000,"done":[1,2]}""") else Rep(0) }
        val kept = ArrayList<Int>(); fails<IOException> { door(s).put("30/big", "P", file(3_500), {}, { kept += it }) }
        assertEquals(listOf(2), kept)
    }

    @Test fun `сервер не записав частину — дошлемо саме її`() = runBlocking {
        var round = 0; val s = server { q -> when {
            q.path.endsWith("/done") -> if (round == 1) Rep(409, """{"e":"missing"}""") else Rep(201)
            q.how == "POST" -> { round++; Rep(200, if (round == 1) """{"part":1000,"done":[]}""" else """{"part":1000,"done":[1]}""") }
            else -> Rep(201)
        } }
        door(s).put("30/big", null, file(1_500), {}, {}); assertEquals(listOf("PUT /f/30/big/1", "PUT /f/30/big/2", "PUT /f/30/big/2"), s.did().filter { it.startsWith("PUT") })
    }

    @Test fun `скачування уривками — докачуємо з місця, доки щось приходить`() = runBlocking {
        val all = Random(1).nextBytes(100_000); val s = server { q ->
            val from = q.head["range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            Rep(if (from > 0) 206 else 200, all.copyOfRange(from, all.size), cut = 9_000)   // щоразу лише 9 КБ — понад десять обривів поспіль
        }
        val to = file(0); var last = 0L to 0L; door(s).get("30/abc", to) { a, b -> last = a to b }
        assertArrayEquals(all, to.readBytes()); assertEquals(100_000L to 100_000L, last); assertTrue("обривів: ${s.seen.size}", s.seen.size > 10)
        val dead = server { Rep(0) }; fails<IOException> { door(dead).get("30/abc", file(0)) { _, _ -> } }; assertEquals("нічого не приходить — не до безкінечності", 4, dead.seen.size)
    }

    @Test fun `файла немає, інтернету немає, збій сервера`() = runBlocking {
        fails<CloudGone> { door(server { Rep(404) }).get("30/abc", file(0)) { _, _ -> } }
        door(server { Rep(404) }).delete("30/abc", "s")   // стирати нема чого — теж добре
        var n = 0; val once = server { if (++n == 1) Rep(500) else Rep(201) }; door(once).put("30/a", null, file(5), {}, {}); assertEquals(2, n)
        val s = server { Rep(0) }; online = false; fails<IOException> { door(s).put("30/a", null, file(5), {}, {}) }; assertEquals("без інтернету не довбемо", 1, s.seen.size)
    }

    @Test fun `двері — лише наші, а не сторінка входу чужого Wi-Fi`() = runBlocking {
        assertTrue(door(server { Rep(200, """{"ok":1,"v":1}""") }).open()); assertFalse(door(server { Rep(200, "<html>Увійдіть</html>") }).open()); assertFalse(door(server { Rep(302) }).open())
    }

    @Test fun `скасували — обриваємо одразу`() = runBlocking {
        val s = server { Thread.sleep(3_000); Rep(201) }; val t = System.currentTimeMillis()
        val j = async(Dispatchers.IO) { door(s).put("30/a", null, file(500), {}, {}) }; delay(300); j.cancelAndJoin()
        assertTrue(System.currentTimeMillis() - t < 1_500)
    }

    @Test fun `адреси — лише свого роду, таємниці в групі немає`() {
        val one = Cloud.fresh(false); val many = Cloud.fresh(true)
        assertTrue(Cloud.valid(one, false)); assertTrue(Cloud.valid(many, true)); assertFalse(Cloud.valid(one, true)); assertFalse(Cloud.valid(many, false)); assertNull(Cloud.proof(many))
        for (bad in listOf("cf/30/../x", "cf/30/" + "a".repeat(22), "$one/x", "cf/14/" + "a".repeat(22) + "?x", "media/x", "https://evil/cf/30")) { assertFalse(bad, Cloud.valid(bad, false)) }
        // той самий відбиток, що рахує сервер (cloud/src/index.js, sha): base64url(sha256("s"×22))
        assertEquals(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest("s".repeat(22).toByteArray())), Cloud.proof("cf/30/" + "a".repeat(22) + "/" + "s".repeat(22)))
    }
}
