package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Альбоми: хто з ким групується, індекси стрічки й розкладка сітки. */
class AlbumsTest {
    private val t0 = 1_700_000_000_000
    private fun p(id: String, sec: Int, me: Boolean = true, type: String = "image") = Msg(id, "c", me, type, null, t0 + sec * 1000L, 1)
    private fun ids(l: List<Msg>, at: String? = null) = Albums.group(l, at).map { g -> g.joinToString("") { it.id } }

    @Test fun groupsNeighbours() {
        assertEquals(listOf("ab", "c", "d", "ef"), ids(listOf(p("a", 0), p("b", 3, type = "video"), p("c", 4, me = false), p("d", 5, type = "file"), p("e", 6), p("f", 60))))
        assertEquals(listOf("a", "b"), ids(listOf(p("a", 0), p("b", 61))))
    }

    @Test fun specialPhotosStaySeparate() {
        val a = p("a", 0)
        listOf(p("b", 1).copy(once = true), p("b", 1).copy(openAt = 5), p("b", 1).copy(replyTo = "x"),
            p("b", 1).copy(sender = "u2"), p("b", 1).copy(sealMine = "h"), p("b", 1).copy(sendAt = -1)).forEach { assertEquals(2, Albums.group(listOf(a, it)).size) }
    }

    /** Підпис — під останнім фото набору й закриває його: наступне фото вже про інше. */
    @Test fun captionEndsAlbum() {
        val said = p("c", 2).copy(text = "Наша відпустка")
        assertEquals(listOf("abc", "d"), ids(listOf(p("a", 0), p("b", 1), said, p("d", 3))))
        assertEquals("фото з підписом саме", listOf("c", "de"), ids(listOf(said, p("d", 3), p("e", 4))))
    }

    @Test fun splitsByTenAndUnread() {
        val l = (0 until 13).map { p("$it,", it) }
        assertEquals(listOf(10, 3), Albums.group(l).map { it.size })
        assertEquals(listOf(4, 9), Albums.group(l, "4,").map { it.size })
    }

    @Test fun feedIndexes() {
        val old = listOf(p("x", 0, type = "text"), p("a", 1), p("b", 2), p("c", 3), p("y", 4, type = "text"))
        val f = Albums.Feed(old.reversed())
        assertEquals(listOf("y", "a", "x"), f.items.map { it.id })
        assertEquals(1, f.indexOf("c")); assertEquals(1, f.indexOf("a")); assertEquals(2, f.indexOf("x")); assertEquals(-1, f.indexOf("?"))
        assertEquals("abc", f.album(f.items[1])!!.joinToString("") { it.id }); assertNull(f.album(f.items[0]))
        // меню відкривають на будь-якому фото, а не лише на першому
        listOf("a", "b", "c").forEach { assertEquals("abc", f.albumOf(it)!!.joinToString("") { m -> m.id }) }; assertNull(f.albumOf("x")); assertNull(f.albumOf("?"))
        assertEquals(5, f.members(0, 3).size)
    }

    @Test fun layoutCoversAll() = (2..Albums.MAX).forEach { n ->
        val l = Albums.layout(List(n) { if (it % 2 == 0) 1.5f else 0.7f })
        assertEquals((0 until n).toList(), l.flatMap { it.idx })
        assertTrue(l.all { it.height in 0.3f..0.75f })
    }
}
