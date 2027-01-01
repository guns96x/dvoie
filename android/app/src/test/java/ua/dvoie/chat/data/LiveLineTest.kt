package ua.dvoie.chat.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Живе з'єднання: обриви, мовчанка, чужий телефон на тому самому акаунті. Сервер по-справжньому перевіряють cloud/test. */
class LiveLineTest {
    /** Маленький сервер WebSocket: [each] — що робити з n-м з'єднанням. */
    private class Server(private val each: Server.(Int, Link) -> Unit) {
        val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); val url = "http://127.0.0.1:${ss.localPort}"
        val count = AtomicInteger(); val heads: MutableList<String> = Collections.synchronizedList(ArrayList()); val got: MutableList<String> = Collections.synchronizedList(ArrayList())
        init { thread(isDaemon = true) { while (true) { val s = runCatching { ss.accept() }.getOrNull() ?: break; thread(isDaemon = true) { runCatching { s.use { serve(it) } } } } } }
        private fun line(i: InputStream): String { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0 || c == 10) return b.toString().trimEnd('\r'); b.append(c.toChar()) } }
        private fun serve(s: Socket) {
            val i = s.getInputStream(); line(i); var key = ""
            while (true) { val l = line(i); if (l.isEmpty()) break; if (l.startsWith("Sec-WebSocket-Key", true)) key = l.substringAfter(':').trim(); if (l.startsWith("Authorization", true)) heads += l.substringAfter("Bearer ") }
            each(count.incrementAndGet(), Link(s, key))
        }
    }
    private class Link(val s: Socket, val key: String) {
        val i: InputStream = s.getInputStream(); val o = s.getOutputStream()
        fun refuse(code: Int) { o.write("HTTP/1.1 $code no\r\ncontent-length: 0\r\n\r\n".toByteArray()) }
        fun accept() = apply { val a = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
            o.write("HTTP/1.1 101 ok\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $a\r\n\r\n".toByteArray()) }
        fun say(t: String) { val b = t.toByteArray(); o.write(byteArrayOf(0x81.toByte(), b.size.toByte()) + b) }
        fun close(code: Int) { o.write(byteArrayOf(0x88.toByte(), 2, (code shr 8).toByte(), code.toByte())); runCatching { while (read() != null) Unit } }
        /** Наступне повідомлення; null — попрощались чи обірвалось. */
        fun read(): String? {
            val op = i.read(); if (op < 0 || op and 15 == 8) return null
            var n = i.read() and 127; if (n == 126) n = i.read() * 256 + i.read()
            val m = ByteArray(4) { i.read().toByte() }; return String(ByteArray(n) { k -> (i.read() xor m[k % 4].toInt()).toByte() })
        }
    }

    private val servers = ArrayList<Server>()
    @After fun tidy() = servers.forEach { it.ss.close() }
    private fun server(each: Server.(Int, Link) -> Unit) = Server(each).also { servers += it }
    private val people = MutableStateFlow(setOf("bob")); private val downs = AtomicInteger(); private val heard: MutableList<JSONObject> = Collections.synchronizedList(ArrayList())
    @Volatile private var online = true
    private fun line(s: Server, beat: Long = 40_000, answer: Long = 300) = LiveLine(s.url, OkHttpClient(), { online }, beat, answer, pause = 20, pass = { if (it) "new" else "old" }, down = { downs.incrementAndGet() }, hear = { heard += it })
    private fun till(what: String, ms: Long = 4_000, f: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!f()) { assertTrue("не дочекались: $what", System.currentTimeMillis() < end); Thread.sleep(10) } }
    private fun with(l: LiveLine, work: () -> Unit) = runBlocking { val j = launch(Dispatchers.IO) { l.run(people) }; try { work() } finally { j.cancel() } }

    @Test fun `називає близьких, і новий список — тим самим з'єднанням`() {
        val s = server { _, l -> l.accept(); while (true) got += l.read() ?: break; got += "bye" }; val l = line(s)
        assertFalse("з'єднання ще немає", l.say(JSONObject()))
        with(l) {
            till("список") { s.got.size == 1 }; assertEquals("""["bob"]""", JSONObject(s.got[0]).getJSONArray("l").toString())
            people.value = setOf("bob", "cat"); till("новий список") { s.got.size == 2 }; assertTrue(l.say(JSONObject().put("t", "a"))); till("друкує") { s.got.size == 3 }
        }
        till("згорнули — попрощались одразу") { s.got.last() == "bye" }; assertEquals(1, s.count.get()); assertFalse(l.say(JSONObject()))
    }

    @Test fun `обірвалось чи сервер лежить — з'єднуємось знову`() {
        val s = server { n, l -> when (n) { 1 -> l.refuse(500); 2 -> l.accept(); else -> { l.accept(); l.say("""{"t":"on","u":"bob"}"""); while (l.read() != null) Unit } } }
        with(line(s)) { till("третя спроба") { heard.isNotEmpty() }; assertEquals("on", heard[0].getString("t")); assertEquals(3, s.count.get()) }
    }

    @Test fun `з'єднання мовчить — помічаємо й відкриваємо нове`() {
        val s = server { n, l -> l.accept(); while (true) { val t = l.read() ?: break; if (t == "p") { got += "p$n"; if (n > 1) l.say("q") } } }
        with(line(s, beat = 200)) { till("друге") { "p2" in s.got }; till("і воно тримається") { s.got.count { it == "p2" } >= 3 }; assertEquals(2, s.count.get()) }
    }

    @Test fun `мережа змінилась — перевіряємо одразу, а не за сорок секунд`() {
        val s = server { _, l -> l.accept(); while (true) { val t = l.read() ?: break; got += t; if (t == "p") l.say("q") } }; val l = line(s)
        with(l) { till("з'єднались") { s.got.size == 1 }; l.nudge(); till("питаємо") { "p" in s.got }; Thread.sleep(400); assertEquals("відповіло — лишаємось", 1, s.count.get()) }
    }

    @Test fun `без інтернету не довбемо, повернувся — пробуємо зараз`() {
        online = false; val s = server { _, l -> l.accept(); while (l.read() != null) Unit }; val l = line(s)
        with(l) { Thread.sleep(300); assertEquals(0, s.count.get()); online = true; l.nudge(); till("з'єднались") { s.count.get() == 1 } }
    }

    @Test fun `той самий акаунт на іншому телефоні — не відбираємо одне в одного`() {
        val s = server { _, l -> l.accept(); l.read(); l.close(4001) }
        with(line(s)) { till("перше") { downs.get() == 1 }; Thread.sleep(1_000); assertEquals(1, s.count.get()) }
    }

    @Test fun `перепустка скінчилась — беремо нову один раз`() {
        val s = server { n, l -> if (n == 1) { l.accept(); l.read(); l.close(4003) } else l.refuse(401) }
        with(line(s)) { till("друга") { s.count.get() == 2 }; Thread.sleep(500); assertEquals(listOf("old", "new"), s.heads.toList()) }
    }

    @Test fun `галочки двома дорогами — назад не йдуть`() {
        val hub = Heard().plus(120, 120, 5_000)
        assertEquals("старий запис із Firestore", hub, hub.plus(100, 90, 4_000)); assertEquals("те саме прочитане, старіший час", hub, hub.plus(120, 120, 4_000))
        assertEquals(Heard(130, 120, 5_000), hub.plus(130, 0, 0)); assertEquals("прочитав далі, а годинник перевів назад", Heard(140, 140, 3_000), hub.plus(140, 140, 3_000))
        assertEquals("відмітив те саме ще раз", Heard(120, 120, 6_000), hub.plus(0, 120, 6_000))
    }
}
