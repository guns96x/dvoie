package ua.dvoie.chat

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Місток до локального Сховища: угору пропускає близько 8 КБ/с. Так зв'язок псується посеред надсилання (сценарій 345), а не «відомо повільний» іще до нього (34). */
internal object Crawl {
    @Volatile private var door: ServerSocket? = null
    fun close() { runCatching { door?.close() }; door = null }
    fun open(host: String, port: Int): Int {
        val d = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); door = d
        thread(isDaemon = true, name = "crawl") { runCatching { while (true) { val c = d.accept(); val s = Socket(host, port); pipe(c, s, 1024, 125); pipe(s, c, 16_384, 0) } } }
        return d.localPort
    }
    private fun pipe(from: Socket, to: Socket, size: Int, rest: Long) = thread(isDaemon = true) {
        runCatching { val b = ByteArray(size); val i = from.getInputStream(); val o = to.getOutputStream()
            while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); o.flush(); if (rest > 0) Thread.sleep(rest) } }
        runCatching { from.close() }; runCatching { to.close() }
    }
}
