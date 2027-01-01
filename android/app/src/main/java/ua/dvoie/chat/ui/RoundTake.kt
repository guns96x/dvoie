package ua.dvoie.chat.ui

import java.io.File

/** Один запис CameraX. Усі події приходять на головному потоці. */
internal class RoundTake(val file: File) {
    private var send = false
    private var callback: ((File?, Long) -> Unit)? = null
    /** [done]: файл і тривалість; без файла тривалість −1 — запис не вдався, інакше — надто короткий чи скасований. */
    val stopped get() = callback != null

    fun stop(send: Boolean, done: (File?, Long) -> Unit) {
        this.send = send
        callback = done
    }

    fun complete(ok: Boolean, duration: Long) {
        val done = callback
        callback = null
        if (send && ok && duration > 700) done?.invoke(file, duration)
        else {
            file.delete()
            done?.invoke(null, if (ok) duration else -1)
        }
    }
}
