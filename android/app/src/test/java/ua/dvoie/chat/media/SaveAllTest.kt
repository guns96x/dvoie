package ua.dvoie.chat.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Space
import java.io.File

/** Збереження альбому: наявне — одразу, відсутнє — докачавши; чого не дістати — чесно не рахуємо. */
class SaveAllTest {
    private val f = File.createTempFile("alb", ".jpg").apply { writeText("x"); deleteOnExit() }
    private fun here(id: String) = Msg(id, "c", false, "image", null, 1, 1, localPath = f.path)
    private fun far(id: String) = Msg(id, "c", false, "image", null, 1, 1, dl = 1, remotePath = "p", mediaKey = "k")

    private fun run(vararg l: Msg, get: suspend (Msg) -> Msg?): Pair<Int, List<String>> {
        val put = mutableListOf<String>()
        return runBlocking { SaveToPhone.saveAll(l.toList(), get) { put += it.id; true } } to put
    }

    @Test fun waitsForMissing() = assertEquals(3 to listOf("a", "c", "b"), run(here("a"), far("b"), here("c")) { here(it.id) })

    @Test fun failedDownloadIsNotCounted() = assertEquals(1 to listOf("a"), run(here("a"), far("b")) { null })

    /** Посеред збереження ввели код під примусом — решта справжніх фото в галерею не йде. */
    @Test fun stopsWhenBaseChanges() {
        val put = mutableListOf<String>()
        val n = runBlocking { SaveToPhone.saveAll(listOf(here("a"), here("b"), far("c")), { here(it.id) }, go = { put.isEmpty() }) { put += it.id; true } }
        assertEquals(1 to listOf("a"), n to put)
    }

    /** Одноразове не зберігається ніколи, прибране з телефона саме не качається. */
    @Test fun neverOnceNorGone() = assertEquals(1 to listOf("a"),
        run(here("a"), here("o").copy(once = true), far("q").copy(once = true), far("g").copy(dl = Space.GONE), far("d").copy(deleted = true)) { error("не мали качати ${it.id}") })
}
