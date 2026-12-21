package ua.dvoie.chat.ui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import ua.dvoie.chat.data.Repeat
import ua.dvoie.chat.data.Shared
import java.time.LocalDateTime
import java.time.ZoneId

/** Нотатки: розкладання за розділами, розпізнавання списку, перетворення «нотатка ↔ нагадування». */
class NotesTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private fun ms(day: Int, h: Int) = LocalDateTime.of(2026, 10, day, h, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = ms(5, 12)
    private fun item(id: String, kind: String, json: String = "{}") = Shared.Item(id, "me", kind, 1, JSONObject(json), true)

    @Test fun sections() {
        val got = noteSections(listOf(
            item("note", "note"), item("list", "list"), item("pin", "note", """{"pin":true}"""),
            item("late", "reminder", """{"at":${ms(5, 18)}}"""), item("early", "reminder", """{"at":${ms(5, 9)}}"""),
            item("tomorrow", "reminder", """{"at":${ms(6, 9)}}"""), item("later", "reminder", """{"at":${ms(20, 9)}}"""),
            item("old", "reminder", """{"at":${ms(1, 9)}}"""), item("done", "reminder", """{"at":${ms(6, 9)},"done":true}"""),
            item("daily", "reminder", """{"at":${ms(1, 9)},"rep":"d"}"""), item("shop", "list", """{"at":${ms(5, 9)}}"""),
        ), now, zone).associate { (s, l) -> s to l.map { it.id } }
        assertEquals(listOf("pin"), got[NoteSection.PINNED])
        assertEquals("пропущене сьогодні лишається на видноті", listOf("early", "late"), got[NoteSection.TODAY])
        assertEquals("щоденне — на наступний раз", setOf("tomorrow", "daily"), got[NoteSection.TOMORROW]!!.toSet())
        assertEquals(listOf("later"), got[NoteSection.LATER])
        assertEquals("список після свого часу — усе ще список", setOf("list", "shop"), got[NoteSection.LISTS]!!.toSet())
        assertEquals(listOf("note"), got[NoteSection.NOTES])
        assertEquals(setOf("old", "done"), got[NoteSection.PAST]!!.toSet())
    }

    @Test fun lists() {
        assertEquals(listOf("Молоко", "Хліб", "Яйця"), listRows("купити молоко, хліб, яйця"))
        assertEquals(listOf("Milk", "Bread", "Eggs"), listRows("Milk, bread, eggs"))
        assertNull("дві частини — ще речення", listRows("Молоко, хліб"))
        assertNull(listRows("Сказати Олені, що завтра зранку ми приїдемо, бо потяг скасували, а квитки вже є"))
    }

    /** Час додали — нагадування, прибрали — знову нотатка; текст і закріплення не губляться. */
    @Test fun noteAndBack() {
        val (k, d) = textNote("Квитки\nвагон 5", 1000, Repeat.WEEKLY, pin = true)
        assertEquals("reminder", k); assertEquals("w", d.getString("rep"))
        val full = item("a", k, d.toString()).full()
        val (k2, d2) = textNote(full, 0, Repeat.NONE, d.optBoolean("pin"))
        assertEquals("note", k2); assertEquals("Квитки", d2.getString("title")); assertEquals("вагон 5", d2.getString("text"))
        assertEquals(true, d2.getBoolean("pin")); assertFalse(d2.has("at") || d2.has("rep"))
        assertEquals("Квитки\nвагон 5", item("a", k2, d2.toString()).full())
    }
}
