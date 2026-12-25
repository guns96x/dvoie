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

    /** Адмін-зловмисник і власник: сервер свідчить, хто власник. */
    @org.junit.Test fun adminCannotOustOwner() {
        val o = Groups.Member("o", role = "owner"); val a = Groups.Member("a", role = "admin"); val m = Groups.Member("m"); val cur = listOf(o, a, m); fun roles(l: List<Groups.Member>) = l.associate { it.uid to it.role }
        org.junit.Assert.assertEquals(listOf("m"), Groups.removable(cur, listOf("o", "m"), "a", "o")); org.junit.Assert.assertEquals("власник вийшов сам", listOf("o"), Groups.removable(cur, listOf("o"), "o", "o"))
        org.junit.Assert.assertEquals("власність уже передано — колишнього можна", listOf("o"), Groups.removable(cur, listOf("o"), "a", "m")); org.junit.Assert.assertEquals("сервера ще не чули — вилучити власника не даємо", emptyList<String>(), Groups.removable(cur, listOf("o"), "a", null))
        val coup = listOf(a.copy(role = "owner"), m); org.junit.Assert.assertEquals(mapOf("a" to "admin", "m" to "member", "o" to "owner"), roles(Groups.keepOwner(cur, coup, "admin", "o")))
        org.junit.Assert.assertEquals("у фоні складу з сервера немає — це не дозвіл", "owner", roles(Groups.keepOwner(cur, coup, "admin", null))["o"])
        org.junit.Assert.assertEquals("справжня передача: сервер уже знає нового", roles(coup), roles(Groups.keepOwner(cur, coup, "admin", "a"))); org.junit.Assert.assertEquals(roles(coup), roles(Groups.keepOwner(cur, coup, "owner", "o")))
    }
}
