package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Склад групи й реакції зберігаються в Room як JSON — формат не має ламатися. */
class GroupsJsonTest {
    @Test fun membersRoundTrip() {
        val ms = listOf(
            Groups.Member("u1", "Оксана", "oksana", "https://x/p.jpg", "owner", "мама"),
            Groups.Member("u2", "Іван", "ivan", null, "admin", null),
            Groups.Member("u3"),
        )
        assertEquals(ms, Groups.parse(Groups.toJson(ms)))
        assertTrue(ms[0].isAdmin && ms[1].isAdmin && !ms[2].isAdmin)
    }

    @Test fun parseIsTolerant() {
        assertEquals(emptyList<Groups.Member>(), Groups.parse(null))
        assertEquals(emptyList<Groups.Member>(), Groups.parse("не json"))
        assertEquals(emptyList<Groups.Member>(), Groups.parse("[{\"n\":\"без uid\"}]"))
        // старий запис без ролі — звичайний учасник
        assertEquals("member", Groups.parse("[{\"u\":\"x\"}]").single().role)
    }

    @Test fun reactionsPerMember() {
        var rx = Groups.withReaction(null, "a", "❤️")
        rx = Groups.withReaction(rx, "b", "👍")
        assertEquals(mapOf("a" to "❤️", "b" to "👍"), Groups.reactions(rx))
        rx = Groups.withReaction(rx, "a", "😂") // заміна своєї
        assertEquals("😂", Groups.reactions(rx)["a"])
        rx = Groups.withReaction(rx, "a", null)
        rx = Groups.withReaction(rx, "b", null)
        assertNull(rx) // порожні — null, а не "{}"
        assertEquals(emptyMap<String, String>(), Groups.reactions("зіпсоване"))
        assertEquals(mapOf("a" to "x"), Groups.reactions(Groups.withReaction("зіпсоване", "a", "x")))
    }

    @Test fun groupIds() {
        assertTrue(Groups.isGroupId("g0b1c2"))
        assertFalse(Groups.isGroupId("a_b"))       // особистий чат
        assertFalse(Groups.isGroupId("gabc_def"))  // особистий з uid на «g»
        assertFalse(Groups.isGroupId(null))
        assertTrue("gstate" in Groups.CONTROL && "gop" in Groups.CONTROL && "gmeta" in Groups.CONTROL)
    }
}
