package ua.dvoie.chat.journeys

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.*
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.*

/** Те, що ламається не на рівній дорозі (docs/CHECK.md): одночасно, двічі, посередині, після перебудови екрана. */
@RunWith(AndroidJUnit4::class)
class SturdyTest {
    @get:Rule val rule = createComposeRule()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @After fun back() = runBlocking { Repo.dao.deleteNote("many"); Repo.dao.deleteNote("mine1"); Repo.dao.deleteChat("st_u1"); MyStickers.delete(ctx, "my:cat-проба") }

    /** Екран не гасне, поки є хоч одна причина: запис скінчився, а кружечок ще грає. */
    @Test fun screenStaysOnForEveryReason() {
        val rec = androidx.compose.runtime.mutableStateOf(true); val play = androidx.compose.runtime.mutableStateOf(true); var v: android.view.View? = null
        rule.setContent { v = androidx.compose.ui.platform.LocalView.current; ua.dvoie.chat.ui.KeepScreen(rec.value); ua.dvoie.chat.ui.KeepScreen(play.value) }
        rule.waitForIdle(); assertTrue(v!!.keepScreenOn); rec.value = false; rule.waitForIdle(); assertTrue("погас, хоч відео грає", v!!.keepScreenOn); play.value = false; rule.waitForIdle(); assertFalse(v!!.keepScreenOn)
    }

    /** Відсотки завмерли — під кільцем видно чому; рушили, файл ще стискається чи шматки великі — напису немає. */
    @Test fun ringSaysWhyItWaits() {
        val p = androidx.compose.runtime.mutableStateOf<Float?>(.3f); val smooth = androidx.compose.runtime.mutableStateOf<Boolean?>(true); val weak = t("Слабкий зв'язок"); val off = t("Чекаємо на інтернет")
        fun has(s: String) = rule.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
        fun pass(ms: Long) = rule.mainClock.advanceTimeBy(ms)
        try {
            ua.dvoie.chat.data.Net.testOnline(true)
            rule.setContent { DvoieTheme { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { WaitWhy(p.value, smooth.value, 44.dp) } } }
            pass(4_000); assertFalse("рано", has(weak)); pass(1_500); assertTrue("відсотки стоять, а чому — не сказано", has(weak)); J.shot("wait_why")
            Thread.sleep(1_600); p.value = .31f; pass(400); assertTrue("один крок за довгий час — зв'язок і далі слабкий", has(weak))
            p.value = .33f; pass(400); assertFalse("відсотки знову йдуть", has(weak))
            smooth.value = false; pass(9_000); assertFalse("великі шматки: зупинка нічого не означає", has(weak))
            smooth.value = null; pass(9_000); assertFalse("ще стискається", has(weak))
            smooth.value = false; ua.dvoie.chat.data.Net.testOnline(false); pass(2_400); assertTrue("інтернету немає", has(off)); assertFalse(has(weak))
            ua.dvoie.chat.data.Net.testOnline(true); pass(400); assertFalse("інтернет повернувся", has(off))
        } finally { ua.dvoie.chat.data.Net.testOnline(true) }
    }

    /** «Виконано» й одразу геть з екрана: позначка записується. Раніше запис чекав третину секунди в корутині самої картки й губився разом із нею. */
    @Test fun tickSurvivesLeaving() {
        val here = androidx.compose.runtime.mutableStateOf(true); val got = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)
        val n = Shared.Item("tick", "a", "reminder", 1L, JSONObject().put("text", "Ліки").put("at", System.currentTimeMillis() + 3_600_000), true, "a_b")
        rule.setContent { DvoieTheme { if (here.value) NoteCard(n, System.currentTimeMillis(), author = "Оксана", onEdit = {}, onNew = {}, onToggle = { _, _ -> }, onDone = { got.set(it) }, onPin = {}, onDelete = {}) } }
        rule.waitDesc(t("Виконано")).performClick(); here.value = false; rule.waitForIdle()
        rule.waitUntil("позначка не записалась", 5_000) { got.get() == true }
    }

    /** Швидкі позначки в списку покупок: кожна має лишитись. */
    @Test fun quickTicksAllStay() = runBlocking {
        val items = org.json.JSONArray().apply { repeat(24) { put(JSONObject().put("t", "п$it").put("d", false)) } }
        val n = Note("many", "list", 1, JSONObject().put("title", "Базар").put("items", items).toString(), Repo.uid.orEmpty()); Repo.dao.saveNote(n)
        val i = Shared.Item("many", "", "list", 1, JSONObject(n.data), true, null)
        (0 until 24).map { k -> async(kotlinx.coroutines.Dispatchers.IO) { Notes.toggle(i, k, true) } }.awaitAll()
        val a = JSONObject(Repo.dao.note("many")!!.data).getJSONArray("items"); assertEquals(24, (0 until 24).count { a.getJSONObject(it).getBoolean("d") })
    }

    /** «Лише мої» → екран перебудувався (поворот, повернення за годину) → є чим повернутись до «Усі». */
    @Test fun notesFilterSurvivesRebuild() {
        runBlocking { Repo.dao.saveNote(Note("mine1", "note", 1, JSONObject().put("title", "Моя нотатка 7391").toString(), Repo.uid.orEmpty())); Repo.dao.upsertChat(Chat("st_u1", "u1", "Оленка", "", null, "")) }
        val st = StateRestorationTester(rule); val shared = androidx.compose.runtime.mutableStateOf(true)
        st.setContent { DvoieTheme { NotesScreen(rememberNavController(), test = if (shared.value) mapOf("st_u1" to listOf(Shared.Item("s1", "u1", "note", 2, JSONObject().put("title", "Спільна 7391"), false, "st_u1"))) else emptyMap()) } }
        rule.waitText("Спільна 7391"); rule.onNodeWithText(t("Лише мої")).performClick(); rule.waitText("Моя нотатка 7391")
        shared.value = false; st.emulateSavedInstanceStateRestore(); rule.waitText("Моя нотатка 7391")
        rule.onNodeWithText(t("Усі")).assertIsDisplayed().performClick()
    }

    /** Набір стікерів: обірвали посередині — це не «Додано», а друга спроба докачує лише решту. */
    @Test fun brokenStickerPackContinues() = runBlocking {
        val items = List(6) { StickerCatalog.Item("c$it", "😀", emptyList()) }; val p = StickerCatalog.Pack("проба", "Проба", "Test", emptyList(), "c0", 0, items)
        val ok = """{"w":10,"h":10,"layers":[]}""".toByteArray(); var asked = 0
        StickerCatalog.install(ctx, p, get = { asked++; if (asked > 3) throw java.io.IOException("немає зв'язку") else ok }) {}
        assertFalse("неповний набір каже «Додано»", StickerCatalog.installed(ctx, p))
        asked = 0; StickerCatalog.install(ctx, p, get = { asked++; ok }) {}
        assertTrue(StickerCatalog.installed(ctx, p)); assertEquals("качав уже наявне", 3, asked)
        assertEquals(items.map { it.cp }.toSet(), StickerStore.packs(ctx).first { it.name == p.packName }.stickers.map { it.id }.toSet())
    }

    /** Вихід і повернення того самого: блокування, самознищення, беззвучні чати — на місці; для іншої людини — чисто. */
    @Test fun settingsReturnOnlyToOwner() {
        val chat = "aaa_bbb"; val ins = InstrumentationRegistry.getInstrumentation()
        ins.runOnMainSync { Blocks.set("bbb", true); ChatSafety.applyTtl(chat, 3_600_000L); ChatSafety.applySecure(chat, true); Prefs.setMute(chat, Long.MAX_VALUE); Prefs.setPinned(chat, "m1", true); Prefs.setChatPin(chat, true) }
        Keepsake.away(ctx, "owner1")
        fun state() = listOf(Blocks.isBlocked("bbb"), ChatSafety.ttlOf(chat) > 0, ChatSafety.isSecure(chat), Prefs.isMuted(chat), Prefs.pinList(chat).isNotEmpty(), chat in Prefs.chatPins)
        assertEquals("лишилось наступному", List(6) { false }, state()); Keepsake.back(ctx, "other"); assertEquals("дісталось чужому", List(6) { false }, state())
        Keepsake.back(ctx, "owner1"); assertEquals("не повернулось власникові", List(6) { true }, state()); Keepsake.away(ctx, null)
    }

    /** Keystore на мить не відповів при виході чи вході: заблоковані лишаються заблокованими, а додані між тим — теж. */
    @Test fun blocksSurviveKeystoreHiccup() {
        val ins = InstrumentationRegistry.getInstrumentation(); fun block(u: String) = ins.runOnMainSync { Blocks.set(u, true) }
        try {
            block("k1"); Keepsake.testMiss = 2; Keepsake.away(ctx, "owner2"); assertFalse(Blocks.isBlocked("k1")); Keepsake.back(ctx, "owner2"); assertTrue("заблокований знову пише", Blocks.isBlocked("k1"))
            Keepsake.away(ctx, "owner2"); Keepsake.testMiss = 4; Keepsake.back(ctx, "owner2"); assertFalse(Blocks.isBlocked("k1"))   // цього разу ключ так і не відповів
            block("k2"); Keepsake.away(ctx, "owner2"); Keepsake.back(ctx, "owner2"); assertTrue("старий пакунок затерто", Blocks.isBlocked("k1") && Blocks.isBlocked("k2"))
            Keepsake.away(ctx, "owner2"); Keepsake.testMiss = 4; Keepsake.back(ctx, "owner2"); block("k3"); Keepsake.back(ctx, "owner2"); assertTrue("старі не додались до нових", listOf("k1", "k2", "k3").all { Blocks.isBlocked(it) })
        } finally { Keepsake.testMiss = 0; Keepsake.away(ctx, "owner2", forever = true) }
    }

    /** Оновлення з 2.23.1: нагадування лежали відкрито. Усі лишаються, стають зашифрованими, а пропущене дзвонить рівно раз. */
    @Test fun oldRemindersMoveOnce() {
        val sp = ctx.getSharedPreferences("reminders", 0); val now = System.currentTimeMillis(); Reminders.clear(ctx)
        fun plain(at: Long, x: String) = JSONObject().put("at", at).put("text", x).put("rep", "").put("from", at).put("space", "").toString()
        sp.edit().apply { putString("old_missed", plain(now - 60_000, "пропущене")); repeat(40) { putString("old_$it", plain(now + 86_400_000L + it, "відкрите $it")) } }.commit()
        try {
            Reminders.restore(ctx); Thread.sleep(2_500)
            assertFalse("пропущене подзвонить удруге", sp.contains("old_missed"))
            repeat(40) { assertFalse("лежить відкрито", sp.getString("old_$it", "")!!.contains("відкрите")); assertEquals("відкрите $it", Reminders.saved(ctx, "old_$it")?.optString("text")) }
        } finally { Reminders.clear(ctx) }
    }

    /** Щоденне нагадування спрацювало під кодом під примусом: після основного коду воно й далі щоденне і зі свого простору. */
    @Test fun repeatSurvivesDecoy() {
        val at = System.currentTimeMillis() + 3_600_000L
        Reminders.schedule(ctx, Shared.Item("rep1", "u1", "reminder", 1, JSONObject().put("text", "ліки").put("at", at).put("rep", "d"), false, "st_u1"))
        try {
            Repo.enterDecoy(); ReminderReceiver().onReceive(ctx, android.content.Intent().putExtra("id", "rep1").putExtra("text", "ліки")); Repo.leaveDecoy()
            val j = Reminders.saved(ctx, "rep1")!!; assertEquals("d", j.optString("rep")); assertEquals("st_u1", j.optString("space")); assertEquals(at, j.optLong("from"))
        } finally { if (Repo.inDecoy) Repo.leaveDecoy(); Reminders.clear(ctx) }
    }

    /** «Вийти» — і телефон повернули: екран перебудувався, а вихід має дійти до кінця. */
    @Test fun signOutOutlivesScreen() = runBlocking {
        Repo.dao.upsertChat(Chat("st_u1", "u1", "Оленка", "", null, "")); Repo.dao.insert(Msg("so1", "st_u1", false, "text", "таємне", 1, 1)); Repo.profileReady = true
        val j = launch(kotlinx.coroutines.Dispatchers.Default) { Repo.signOut() }; kotlinx.coroutines.delay(30); j.cancel(); j.join()
        assertEquals("листування лишилось", 0, Repo.dao.countAll()); assertFalse("наче й не виходили", Repo.profileReady)
    }
}
