package ua.dvoie.chat.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.dvoie.chat.data.Msg
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.runBlocking

/** Дрібне, з чого складається кожен екран: доба, тривалість, літери імені, нікнейм, пошук. */
class CommonTest {
    private val was = TimeZone.getDefault()
    @After fun back() { TimeZone.setDefault(was) }
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun daysAreLocal() {
        for (z in listOf("Europe/Kyiv", "America/Los_Angeles", "Asia/Kolkata", "Pacific/Kiritimati", "UTC")) {
            TimeZone.setDefault(TimeZone.getTimeZone(z))
            assertTrue(z, sameDay(at(2026, 12, 24, 0, 1), at(2026, 12, 24, 23, 59))); assertFalse(z, sameDay(at(2026, 12, 24, 23, 59), at(2026, 12, 25, 0, 0)))
            // те саме, що казав календар, — на кожній годині року, зокрема в дні переведення годинника
            val c = Calendar.getInstance(); var t = at(2026, 1, 1, 0); var day = -1L; var no = -1L
            repeat(366 * 24) {
                c.timeInMillis = t; val d = c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR); val n = dayNo(t)
                if (day >= 0) assertEquals("$z $t", d != day, n != no)
                day = d; no = n; t += 3_600_000L
            }
        }
    }

    @Test fun durations() { assertEquals("0:05", durText(5_400)); assertEquals("12:00", durText(720_000)); assertEquals("59:59", durText(3_599_000)); assertEquals("1:15:03", durText(4_503_000)) }

    /** «Перший знак» емодзі — пів значка: на аватарці був квадратик. */
    @Test fun initialsOfAnyName() {
        assertEquals("ОК", initials("оксана коваль петрівна")); assertEquals("О", initials("🌸 Оксана")); assertEquals("🌸", initials("🌸")); assertEquals("?", initials("  ")); assertEquals("ОЛ", initials("Оксана 💙 Лис"))
    }

    @Test fun nickname() = runBlocking {
        assertEquals("Oksana_Koval", Nick.clean("Оксана Коваль")); assertEquals("yizhachok", Nick.clean("їжачок")); assertEquals("shchuka", Nick.clean("щука")); assertEquals("Lukasz_Ue", Nick.clean("Łukasz-Üé"))
        assertTrue(Nick.clean("д".repeat(99)).length == 24); assertTrue(Nick.clean("👋!@# ").all { it == '_' })
        assertEquals("oksana_koval", Nick.suggest("Оксана  Коваль") { true })
        val second = Nick.suggest("Оксана") { it != "oksana" }; assertTrue(second, Regex("oksana_\\d\\d").matches(second))
        assertEquals("немає мережі — все одно пропонуємо", "oksana", Nick.suggest("Оксана") { null }); assertEquals("", Nick.suggest("Я") { true }); assertEquals("", Nick.suggest("Оксана") { false })
        for (n in listOf("Ян Го", "Марія-Антуанетта Довгопрізвищенко", "J. R. R.", "Ґалаґан Ґ.")) Nick.suggest(n) { true }.let { if (it.isNotEmpty()) assertTrue("$n → $it", Regex("^[a-z0-9_]{3,24}$").matches(it)) }
    }

    /** Набирають по літері, як на клавіатурі: одна кирилична стає двома латинськими, і курсор не має лишатись між ними («Саша» ставало «Sasah»). */
    @Test fun nicknameTypedByLetter() {
        fun type(s: String, from: androidx.compose.ui.text.input.TextFieldValue = androidx.compose.ui.text.input.TextFieldValue("")) = s.fold(from) { v, ch ->
            val at = v.selection.end; Nick.typed(androidx.compose.ui.text.input.TextFieldValue(v.text.take(at) + ch + v.text.drop(at), androidx.compose.ui.text.TextRange(at + 1))) }
        for (n in listOf("Саша", "Юля", "Женя", "Їжачок", "Щука", "olena", "Я ї")) assertEquals(n, Nick.clean(n), type(n).text)
        val mid = type("ш", androidx.compose.ui.text.input.TextFieldValue("saa", androidx.compose.ui.text.TextRange(2))); assertEquals("sasha", mid.text); assertEquals("курсор після вставленого", 4, mid.selection.end)
        assertEquals("довше за межу", 24, type("щ".repeat(30)).text.length)
    }

    private fun m(id: String, type: String = "text", text: String? = null, once: Boolean = false, openAt: Long = 0, tr: String? = null, file: String? = null) =
        Msg(id, "c", false, type, text, 1, 1, once = once, openAt = openAt, transcript = tr, fileName = file)

    @Test fun searchInChat() {
        val far = System.currentTimeMillis() + 9_999_999
        val l = listOf(m("a", text = "Купи **Молоко**"), m("b", "image", "молоко на фото"), m("c", "voice", tr = "нагадай про молоко"), m("d", "file", file = "Молоко.pdf"),
            m("once", text = "молоко", once = true), m("cap", text = "молоко", openAt = far), m("geo", "location", "50.45,30.52,молоко"), m("sys", "sys", "молоко"), m("x", text = "хліб"))
        assertEquals(listOf("a", "b", "c", "d"), findIn(l, "молоко")); assertEquals(listOf("a"), findIn(l, "купи молоко")); assertEquals(emptyList<String>(), findIn(l, "сир"))
    }

    @Test fun whoIsBusy() {
        assertNull(busyIn("c", emptyMap(), emptyMap())); assertEquals("text", busyIn("c", mapOf("c" to 1L), emptyMap()))
        assertEquals("voice", busyIn("c", mapOf("c" to 1L), mapOf("c" to ("voice" to 1L)))); assertNull(busyIn("c", mapOf("d" to 1L), mapOf("d" to ("voice" to 1L))))
    }

    /** Стрічка рахується у фоні одним об'єктом: капсула без вмісту, місце непрочитаного, ненадіслані. */
    @Test fun chatView() {
        val now = System.currentTimeMillis(); val cap = m("cap", text = "таємниця", openAt = now + 60_000)
        val bad = Msg("bad", "c", true, "text", "не пішло", 5, -1); val v = ChatView(listOf(bad, cap, m("a", text = "б")), "cap", now)
        assertNull(v.msgs[1].text); assertEquals("таємниця", v.raw[1].text); assertNull(v.byId["cap"]!!.text); assertEquals(1, v.feed.indexOf("cap")); assertEquals(listOf("bad"), v.failed.map { it.id }); assertEquals(now + 60_000, v.nextOpen)
        val open = ChatView(v.raw, "cap", now + 60_001); assertEquals("таємниця", open.msgs[1].text); assertNull(open.nextOpen)
    }

    /** Пошук людей: почали нове слово — знахідка попереднього вже не під пальцем; допис того самого слова її лишає. */
    @Test fun foundFitsNewWord() {
        val p = ua.dvoie.chat.data.Repo.Profile("u", "Олена Кравчук", "olena_k", null, "")
        for (q in listOf("Оле", "олена", " Олена К", "@olena", "olena_k", "кравч", "олена_к")) assertTrue(q, fits(p, q))
        for (q in listOf("Олег", "oleg", "", "  ", "@")) org.junit.Assert.assertFalse("«$q»", fits(p, q))
    }

    /** Чернетка дочитується, коли чат уже відкрито: ні стертись від «глянув і вийшов», ні вернутись після надсилання вона не має. */
    @Test fun draftGate() {
        DraftGate().let { assertNull("ще не прочитали, нічого не писали — не чіпати", it.leave("")); assertEquals("написане — зберегти", "а", it.leave("а")) }
        DraftGate().let { assertEquals("стара", it.read("стара", "")); assertEquals("стерли самі — стерто", "", it.leave("")) }
        DraftGate().let { assertNull("уже пишуть своє", it.read("стара", "нове")) }
        DraftGate().let { it.sent(); assertNull("надіслали раніше, ніж дочиталась", it.read("стара", "")); assertEquals("", it.leave("")) }
        assertNull(DraftGate().read(null, ""))
    }

    /** Поле й чат: луна набраного не повертається в поле, власна зміна чату — доходить, те саме двічі не кажемо. */
    @Test fun fieldLink() {
        val l = FieldLink("")
        assertTrue(l.typed("а")); assertFalse("чат перебудувався з нашим же текстом", l.foreign("а"))
        assertTrue("дописали, поки він перебудовувався", l.typed("аб")); assertFalse("і корутина слідом — уже знає", l.typed("аб")); assertFalse(l.foreign("аб"))
        assertTrue("надіслали: чат очистив", l.foreign("")); l.set(""); assertFalse("поле очистилось — не новина", l.typed("")); assertFalse(l.foreign(""))
        assertTrue("правка: чат поклав старий текст", l.foreign("старе")); l.set("старе"); assertTrue(l.typed("старе!"))
        assertTrue("після повороту в полі новіше, ніж у чаті", FieldLink("було").typed("стало"))
    }
}
