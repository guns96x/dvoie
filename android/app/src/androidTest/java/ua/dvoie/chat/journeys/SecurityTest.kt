package ua.dvoie.chat.journeys

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.call.Radio
import ua.dvoie.chat.call.RadioNotif
import ua.dvoie.chat.data.*
import ua.dvoie.chat.music.Music
import ua.dvoie.chat.push.Notifier
import ua.dvoie.chat.ui.*
import java.io.File

/**
 * Безпека на телефоні (docs/CHECK.md). У листування, чернетки, нотатки, імена кладемо мітки й шукаємо їх там, де їх бути не повинно:
 * у файлах застосунку, системному журналі, сповіщеннях, ярликах. Шукаємо ВСЮДИ, а не в місцях, про які пам'ятаємо, — тому тест ловить і те, чого ще не придумали.
 */
@RunWith(AndroidJUnit4::class)
class SecurityTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation(); private val ctx = inst.targetContext
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val TEXT = "Zsecret7391"; private val NAME = "Yname7391"; private val UID = "peerUid7391abcdefghijk"
    private val chat = "meUid7391abcdefghijklm_$UID"; private val gid = "g" + "7391".repeat(8)

    @Before fun clean() { assumeTrue("лише емулятор: тест стирає дані", android.os.Build.HARDWARE.let { it == "ranchu" || it == "goldfish" }); wipe() }
    @After fun back() = wipe()
    private fun wipe() {
        if (Repo.inDecoy) Repo.leaveDecoy()
        Keepsake.away(ctx, null)   // беззвучний чи закритий чат минулого тесту глушив би сповіщення цього
        runBlocking { Repo.dao.run { clearMessages(); clearChats(); clearHeld() }; Repo.dao.deleteNote("n7391") }
        Reminders.clear(ctx); nm.cancelAll(); inst.runOnMainSync { Radio.invites.clear(); Prefs.setNotifContent(0) }; AppLock.disable()
        ShortcutManagerCompat.removeAllDynamicShortcuts(ctx)
        // сліди попередніх тестів у налаштуваннях не мають вдавати «витік» цього
        File(ctx.dataDir, "shared_prefs").listFiles().orEmpty().map { it.nameWithoutExtension }.forEach { n -> val p = ctx.getSharedPreferences(n, 0); val e = p.edit(); p.all.forEach { (k, v) -> if (listOf(TEXT, NAME, UID, gid).any { it in k || it in v.toString() }) e.remove(k) }; e.commit() }
        ctx.cacheDir.walk().filter { it.isFile && it.length() < 5_000_000 && it.extension != "ec" }.forEach { if (find(it, TEXT) || find(it, NAME)) it.delete() }
    }

    private val now get() = System.currentTimeMillis()
    private fun msg(id: String, type: String = "text", text: String? = "$TEXT $id", c: String = chat) = Msg(id, c, false, type, text, now - 1000, 1, seen = false, sender = if (c == gid) UID else null)
    private fun members() = Groups.toJson(listOf(Groups.Member("meUid", "Я", "me", role = "admin"), Groups.Member(UID, NAME, NAME)))
    private fun fill() = runBlocking {
        Repo.dao.upsertChat(Chat(chat, UID, NAME, NAME.lowercase(), null, "", draft = "$TEXT чернетка")); Repo.dao.upsertChat(Chat(gid, "", "$NAME група", "", null, "", kind = 1, members = members(), role = "admin"))
        Repo.dao.insert(msg("T1")); Repo.dao.insert(msg("T2", c = gid)); Repo.dao.insert(msg("T3", "file").copy(fileName = "$TEXT.pdf")); Repo.dao.insert(msg("T4", "location", "50.1,30.2,$TEXT"))
        Repo.dao.insert(msg("T5", "voice", null).copy(durationMs = 3000, localPath = File(ctx.filesDir, "media/none.ogg").path))
    }

    // ---------------- 1. У файлах ----------------
    private fun find(f: File, mark: String): Boolean = runCatching {
        val b = f.readBytes(); fun has(m: ByteArray): Boolean { outer@ for (i in 0..b.size - m.size) { for (j in m.indices) if (b[i + j] != m[j]) continue@outer; return true }; return false }
        has(mark.toByteArray()) || has(mark.toByteArray(Charsets.UTF_16LE))
    }.getOrDefault(false)
    /** Де саме на диску видно мітку: файл, а для налаштувань — ще й ключ. */
    private fun leaks(vararg marks: String): List<String> {
        Thread.sleep(700)   // налаштування пишуться на диск у фоні
        val roots = listOfNotNull(ctx.dataDir, ctx.getExternalFilesDir(null)); val out = ArrayList<String>()
        for (r in roots) r.walk().onEnter { it.name !in setOf("lib", "code_cache", "shots") }.filter { it.isFile && it.extension != "ec" }.forEach { f -> for (m in marks) if (find(f, m) || m in f.name) out += "${f.relativeTo(r)} ← $m" }
        return out
    }

    @Test fun nothingReadableInFiles() {
        fill()
        runBlocking {
            Notes.put(Note("n7391", "reminder", now, JSONObject().put("text", "$TEXT нотатка").put("at", now + 86_400_000).toString()))
            Reminders.remindMsg(ctx, chat, "T1", now + 86_400_000, "$TEXT нагадування"); Repo.saveDraft(chat, "$TEXT нова чернетка")
            runCatching { Repo.logError("перевірка", IllegalStateException("не вдалося: «$TEXT» для $NAME")) }
            Repo.dao.hold(Held("h1", gid, UID, now, """{"x":"$TEXT"}"""))
        }
        Trail.add("screen chat"); Notifier.run { runBlocking { showChat(ctx, chat) } }
        assertEquals("текст листування лежить відкрито", emptyList<String>(), leaks(TEXT))
    }

    @Test fun nothingInSystemLog() {
        J.sh("logcat -c"); fill()
        runBlocking { Notifier.showChat(ctx, chat); Repo.applyHeld(chat, "L1", JSONObject().put("k", "msg").put("x", TEXT).put("ts", now), UID); Repo.applyHeld(chat, "L2", JSONObject().put("k", "edit").put("target", "L1").put("x", "$TEXT інше"), UID)
            runCatching { Repo.logError("перевірка", IllegalStateException("«$TEXT»")) } }
        Thread.sleep(800)
        val log = android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand("logcat -d --pid=${android.os.Process.myPid()}")).bufferedReader().readText()
        // рядок IllegalStateException друкує сам Log.w(…, e) — це текст винятку; його й ловимо: у справжньому винятку може бути розшифроване
        assertEquals("листування в системному журналі", emptyList<String>(), log.lines().filter { TEXT in it }.map { it.take(160) })
    }

    // ---------------- 2. Сповіщення ----------------
    private fun person(v: Any?, out: MutableList<String>) { if (v is android.app.Person) { strings(v.name, out); strings(v.key, out); strings(v.uri, out) } }   // окремо: до Android 9 такого класу немає
    private fun strings(v: Any?, out: MutableList<String>, deep: Int = 0) { if (deep > 6) return; if (android.os.Build.VERSION.SDK_INT >= 28) person(v, out); when (v) {
        null -> {}; is CharSequence -> out += v.toString(); is Bundle -> { @Suppress("DEPRECATION") v.keySet().forEach { strings(v.get(it), out, deep + 1) } }
        is Array<*> -> v.forEach { strings(it, out, deep + 1) }; is Iterable<*> -> v.forEach { strings(it, out, deep + 1) }
        is Notification.Action -> strings(v.title, out); is Parcelable -> {} } }
    private fun said(n: Notification): List<String> = ArrayList<String>().also { o -> strings(n.extras, o); strings(n.tickerText, o); n.actions?.forEach { strings(it, o) }; n.publicVersion?.let { o += said(it) } }

    /** Кожен вид сповіщення, який знає застосунок. Новий вид — рядок сюди; забули — нагадає сторож `notif` (tools/check/guards.py). */
    private fun everyKind(): List<Pair<String, () -> Unit>> = listOf(
        "повідомлення" to { runBlocking { Notifier.showChat(ctx, chat) } }, "група" to { runBlocking { Notifier.showChat(ctx, gid) } },
        "не надіслано" to { Notifier.showSendFailed(ctx, chat, NAME) }, "меш" to { Notifier.showMeshGot(ctx, chat, NAME) },
        "знову на зв'язку" to { BackOnline.onReceived(ctx, chat, NAME, 86_400_000L, now) }, "дотик" to { Buzz.onReceived(ctx, chat, NAME, listOf(0L, 200L), false) },
        "музика" to { Music.sharing.value = false; Music.onRequest(ctx, chat, NAME) }, "спільний запис" to { Shared.showNew(ctx, chat, "n1", "note", JSONObject().put("title", TEXT), NAME, 0L) },
        "нагадування" to { ReminderReceiver().onReceive(ctx, Intent().putExtra("id", "r1").putExtra("text", TEXT)) },
        "капсула" to { runBlocking { Repo.dao.insert(msg("C1").copy(openAt = now - 5)); Capsules.release(ctx) } },
        "спогад" to { runBlocking { Repo.dao.insert(msg("M1").copy(text = "$TEXT рік тому гуляли", ts = java.util.Calendar.getInstance().apply { add(java.util.Calendar.YEAR, -1) }.timeInMillis)); Memories.show(ctx, force = true) } },
        "непрослухане" to { runBlocking { Repo.dao.insert(msg("V1", "voice", null).copy(durationMs = 2000, remotePath = "media/x", mediaKey = "k")); Unheard.remind(ctx, force = true) } },
        "рація кличе" to { inst.runOnMainSync { Radio.invites[chat] = Radio.Invite(setOf(UID), now) }; runBlocking { RadioNotif.invite(ctx, chat, true) } },
        "рація ввімкнена" to { RadioNotif.post(ctx, 1, RadioNotif.ongoing(ctx, NAME)) },
        "відповідь на питання" to { runBlocking { Repo.dao.insert(msg("AQ1").copy(fromMe = true, text = TEXT + "\n…", preview = ua.dvoie.chat.ui.Ask.YES.json)); Notifier.answered(ctx, "AQ1", null, "👍") } },
        "не підтверджено" to { runBlocking { ua.dvoie.chat.data.Care.check(ctx, "cr1", JSONObject().put("space", chat).put("text", TEXT).put("who", UID), now) } },
    )

    private fun shown(level: Int, bad: List<String>): List<String> {
        fill(); inst.runOnMainSync { Prefs.setNotifContent(level) }; val out = ArrayList<String>(); val silent = ArrayList<String>()
        for ((what, show) in everyKind()) {
            nm.cancelAll(); Thread.sleep(120); show(); var got = emptyList<Notification>()
            for (i in 0 until 160) { got = nm.activeNotifications.map { it.notification }; if (got.isNotEmpty()) break; Thread.sleep(50) }
            if (got.isEmpty()) silent += what
            got.flatMap(::said).filter { s -> bad.any { it.lowercase() in s.lowercase() } }.distinct().forEach { out += "$what: $it" }
        }
        assertEquals("ці сповіщення взагалі не з'явились — перевірка порожня", emptyList<String>(), silent); return out
    }
    @Test fun namelessMeansNameless() = assertEquals("«нічого не показувати», а видно", emptyList<String>(), shown(2, listOf(NAME, TEXT)))
    @Test fun onlyNameMeansNoText() = assertEquals("«лише ім'я», а видно вміст", emptyList<String>(), shown(1, listOf(TEXT)))

    /** Чат вимкнено зовсім — жоден вид сповіщень від нього не з'являється; своє (не надіслано, нагадування, спогад, ввімкнена рація) — так. */
    @Test fun offMeansOff() {
        fill(); val mine = setOf("не надіслано", "меш", "нагадування", "спогад", "рація ввімкнена", "не підтверджено"); val loud = ArrayList<String>(); val lost = ArrayList<String>()
        inst.runOnMainSync { Prefs.setMute(chat, Long.MAX_VALUE, true); Prefs.setMute(gid, Long.MAX_VALUE, true) }
        try {
            for ((what, show) in everyKind()) {
                nm.cancelAll(); Thread.sleep(120); show(); var got = false
                for (i in 0 until if (what in mine) 160 else 24) { got = nm.activeNotifications.isNotEmpty(); if (got) break; Thread.sleep(50) }
                if (what in mine) { if (!got) lost += what } else if (got) loud += what
            }
        } finally { inst.runOnMainSync { Prefs.setMute(chat, 0); Prefs.setMute(gid, 0) } }
        assertEquals("чат вимкнено, а сповіщення є", emptyList<String>(), loud); assertEquals("своє теж зникло", emptyList<String>(), lost)
    }

    // ---------------- 3. Код під примусом ----------------
    @Test fun decoyKnowsNothing() {
        fill(); runBlocking { Shortcuts.publish(ctx, listOf(Repo.dao.chat(chat)!!)) }; everyKind().forEach { runCatching { it.second() } }
        Repo.enterDecoy(); Thread.sleep(600)
        fun traces() = nm.activeNotifications.flatMap { said(it.notification) }.filter { NAME in it || TEXT in it || NAME.lowercase() in it } +
            ShortcutManagerCompat.getDynamicShortcuts(ctx).filter { NAME in it.shortLabel.toString() || NAME in it.longLabel.toString() }.map { "ярлик ${it.shortLabel}" }
        // прибирає сама система: на щойно ввімкненому емуляторі їй треба до секунди
        val till = System.currentTimeMillis() + 4_000; while (traces().isNotEmpty() && System.currentTimeMillis() < till) Thread.sleep(100)
        assertEquals("одразу після коду", emptyList<String>(), traces())
        // усе, що прокидається саме у фоні
        runBlocking { Capsules.release(ctx); Memories.show(ctx, force = true); Unheard.remind(ctx, force = true); Notifier.showChat(ctx, chat); Repo.sendDue(); Repo.purgeExpired(); runCatching { Repo.syncInbox() } }
        ReminderReceiver().onReceive(ctx, Intent().putExtra("id", "m_T1").putExtra("text", TEXT).putExtra("chat", chat).putExtra("msg", "T1"))
        inst.runOnMainSync { Radio.onSignal(chat, UID, JSONObject().put("op", "hi").put("ts", now)) }; Thread.sleep(500)
        assertEquals("фонова робота видала", emptyList<String>(), traces())
        val screens = listOf<Pair<String, @Composable (NavController) -> Unit>>("чати" to { ChatListScreen(it) }, "пошук" to { SearchScreen(it) }, "нотатки" to { NotesScreen(it) }, "бажання" to { WishesScreen(it) }, "непрослухане" to { UnheardScreen(it, null) },
            "налаштування" to { SettingsScreen(it) }, "нова група" to { NewGroupScreen(it) }, "чат за старим посиланням" to { ChatScreen(it, chat) }, "група за старим посиланням" to { GroupInfoScreen(it, gid) })
        val n = mutableStateOf(0); val bad = ArrayList<String>()
        J.launchFake("keep" to true).use { sc ->
            if (!Repo.inDecoy) Repo.enterDecoy()
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { key(n.value) { Box(Modifier.fillMaxSize()) { val nav = rememberNavController(); screens[n.value].second(nav) } } } } }) }
            val any = SemanticsMatcher("усе") { true }
            for (i in screens.indices) { inst.runOnMainSync { n.value = i }; Thread.sleep(900); rule.waitForIdle()
                val t = rule.onAllNodes(any, useUnmergedTree = true).fetchSemanticsNodes().flatMap { s -> s.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + s.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + listOfNotNull(s.config.getOrNull(SemanticsProperties.EditableText)?.text) }
                t.filter { NAME in it || TEXT in it || NAME.lowercase() in it }.forEach { bad += "${screens[i].first}: $it" } }
        }
        assertEquals("екран видав", emptyList<String>(), bad)
        Repo.leaveDecoy(); assertEquals("справжнє листування на місці", "$TEXT T1", runBlocking { Repo.dao.msg("T1")?.text })
    }

    /** Під кодом під примусом вийшли, увійшла інша людина й ввела основний код: від попередньої не лишається й файлів, а своє — на місці. */
    @Test fun strangerAfterDecoyFindsNoFiles() {
        fill(); val media = File(ctx.filesDir, "media").apply { mkdirs() }; val old = File(media, "T9.jpg"); val own = File(media, "N1.jpg"); old.writeText("фото $TEXT"); own.writeText("нове")
        val face = File(ctx.filesDir, "gphoto").apply { mkdirs() }.let { File(it, "${gid}_1.jpg") }; face.writeText("фото групи"); val seal = File(ctx.filesDir, "seals").apply { mkdirs() }.let { File(it, "00000000000073ab.webp") }; seal.writeText("печатка")
        runBlocking { Repo.dao.insert(msg("T9", "image", null).copy(localPath = old.path, sealPeer = "00000000000073ab")) }
        Repo.enterDecoy(); ctx.getSharedPreferences("app", 0).edit().putString("decoy_of", "ownerA").commit()
        runBlocking { Repo.dao.insert(Msg("N1", "x_y", true, "image", null, now, 1, localPath = own.path)) }
        Repo.leaveDecoy("ownerB"); Thread.sleep(300)
        assertNull(runBlocking { Repo.dao.msg("T9") }); assertEquals("файли попередньої людини лишились", emptyList<String>(), listOf(old, face, seal).filter { it.exists() }.map { it.name })
        assertTrue("стерто й своє", own.exists()); own.delete()
    }

    // ---------------- 4. Вихід і стирання ----------------
    @Test fun signOutLeavesNothing() {
        fill(); runBlocking {
            Reminders.remindMsg(ctx, chat, "T1", now + 86_400_000, "$TEXT нагадування"); Shortcuts.publish(ctx, listOf(Repo.dao.chat(chat)!!)); Sounds.rememberName(ctx, chat, NAME)
            inst.runOnMainSync { Prefs.setPinned(chat, "T1", true); Prefs.setMute(chat, Long.MAX_VALUE); Prefs.setChatPin(chat, true); ChatSafety.applyTtl(chat, 86_400_000L); ChatSafety.applySecure(chat, true) }
            everyKind().forEach { runCatching { it.second() } }; Trust.owe("T2", UID)
            File(ctx.filesDir, "gphoto").mkdirs(); File(ctx.filesDir, "gphoto/${gid}_1.jpg").writeText("фото групи")
            Repo.signOut()
        }
        Thread.sleep(500)
        assertEquals("сповіщення лишились", emptyList<String>(), nm.activeNotifications.flatMap { said(it.notification) }.filter { NAME in it || TEXT in it })
        assertEquals("ярлики з іменем і фото лишились", emptyList<String>(), ShortcutManagerCompat.getDynamicShortcuts(ctx).map { it.shortLabel.toString() })
        assertEquals("на диску лишилось", emptyList<String>(), leaks(TEXT, NAME, UID, gid))
    }

    @Test fun wipeReallyWipes() {
        fill(); runBlocking { Reminders.remindMsg(ctx, chat, "T1", now + 86_400_000, "$TEXT нагадування"); Repo.saveDraft(chat, "$TEXT чернетка"); Notifier.showChat(ctx, chat); Repo.wipeLocal() }
        Thread.sleep(500); assertNull("нагадування про стерте повідомлення задзвонить", Reminders.saved(ctx, "m_T1"))
        assertEquals(emptyList<String>(), nm.activeNotifications.flatMap { said(it.notification) }.filter { TEXT in it }); assertEquals(emptyList<String>(), leaks(TEXT))
        runBlocking { assertEquals(0, Repo.dao.countAll()); assertNull(Repo.dao.chat(chat)?.draft) }
    }

    // ---------------- 5. Ворожі повідомлення ----------------
    private val junk: List<Any> = listOf(JSONObject.NULL, "", "x".repeat(70_000), "../../shared_prefs/app", "/data/data/ua.dvoie.chat/databases/dvoie.db", "javascript:alert(1)", "%s%n{0}", "\u202E\u0000\uFFFF😀", -1, 0, Long.MAX_VALUE, Int.MIN_VALUE, 1e308, true, JSONArray("[1,[2,{}]]"), JSONObject("""{"a":{"b":[]}}"""))
    private fun hostile(): List<JSONObject> {
        val out = ArrayList<JSONObject>(); val r = kotlin.random.Random(7391)
        val kinds = listOf("msg", "edit", "del", "radio", "meshk", "clear", "buzz", "npreq", "pin", "played", "oview", "ttl", "secure", "noai", "back", "react", "play", "hq", "plan", "seal", "rst", "gop", "gwant", "gcan", "gsend", "ghave", "невідоме", "")
        val keys = listOf("t", "x", "r", "ts", "wf", "lp", "oa", "os", "o", "s", "u", "fw", "lq", "target", "e", "on", "ms", "at", "gap", "g", "op", "p", "key", "h", "img", "m", "id", "members", "by", "n", "cid", "sdp", "c", "mid", "idx", "b", "hs", "d")
        val types = listOf("text", "image", "video", "voice", "round", "file", "sticker", "gif", "location", "live", "call", "sys", "tomb", "none", "…")
        for (k in kinds) for (v in junk) { val j = JSONObject().put("k", k).put("target", if (r.nextBoolean()) "H0" else "T1"); repeat(6) { j.put(keys.random(r), junk.random(r)) }; j.put(keys.random(r), v); out += j }
        for (t in types) for (v in junk) out += JSONObject().put("k", "msg").put("t", t).put("x", if (r.nextBoolean()) "50.4,30.5" else junk.random(r)).put("ts", now).put("m", JSONObject().put("w", junk.random(r)).put("h", junk.random(r)).put("d", junk.random(r)).put("s", junk.random(r)).put("n", v).put("mime", junk.random(r)).put("p", junk.random(r)).put("k", junk.random(r)).put("th", junk.random(r)).put("hs", junk.random(r)).apply { if (r.nextInt(3) == 0) put("inl", junk.random(r)) })
        return out
    }
    private fun tree(): Set<String> = ctx.dataDir.walk().onEnter { it.name !in setOf("cache", "code_cache", "lib") }.filter { it.isFile }.map { it.relativeTo(ctx.dataDir).path }.toSet()

    @Test fun hostileMessages() {
        fill(); val mine = Msg("MINE", chat, true, "text", "моє", now - 500, 3, seen = true); val other = "u1_u2"
        runBlocking { Repo.dao.upsertChat(Chat(other, "u2", "Інший", "", null, "")); Repo.dao.insert(msg("OTHER", c = other)) }
        val before = tree(); val crash = ArrayList<String>()
        val all = hostile(); all.forEachIndexed { i, j -> for (c in listOf(chat, gid)) runCatching { runBlocking { Repo.applyHeld(c, "H$i", JSONObject(j.toString()), UID) } }.onFailure { e -> if (e !is org.json.JSONException && e !is IllegalArgumentException) crash += "$c $j".take(200) + " → $e" } }
        // «очистити для обох» і самознищення — право обох за задумом, тож моє повідомлення кладемо після них
        inst.runOnMainSync { ChatSafety.applyTtl(chat, 0); ChatSafety.applyTtl(gid, 0) }; runBlocking { Repo.dao.insert(mine) }
        // цілеспрямовано: чуже повідомлення в іншому чаті, моє — чужими руками, моє повідомлення під тим самим номером
        fun send(c: String, id: String, j: JSONObject) = runBlocking { runCatching { Repo.applyHeld(c, id, j, UID) } }
        for (c in listOf(chat, gid)) for (t in listOf("OTHER", if (c == gid) "MINE" else "OTHER")) for (k in listOf("del", "react", "seal", "plan", "played", "oview", "hq", "edit")) send(c, "X$k$t", JSONObject().put("k", k).put("target", t).put("x", "зламано").put("e", "👎").put("h", "0".repeat(64)))
        send(chat, "E1", JSONObject().put("k", "edit").put("target", "MINE").put("x", "зламано")); send(chat, "MINE", JSONObject().put("k", "msg").put("x", "підміна").put("ts", now)); send(chat, "OTHER", JSONObject().put("k", "msg").put("x", "підміна").put("ts", now))
        send(gid, "S1", JSONObject().put("k", "msg").put("t", "sys").put("x", "Вас вилучено")); Thread.sleep(ua.dvoie.chat.ui.Dust.DURATION + 1500L)   // стирання спершу показує «пил»: раніше тест дивився до нього й проґавив (іспит, 24.12)
        runBlocking {
            Repo.dao.msg("OTHER")!!.let { assertEquals("$TEXT OTHER", it.text); assertEquals(false, it.deleted); assertNull(it.reactionPeer) }; Repo.dao.msg("MINE")!!.let { assertEquals("моє", it.text); assertEquals(true, it.fromMe) }
            assertEquals("чуже повідомлення вдає службове", "text", Repo.dao.msg("S1")?.type ?: "text")
        }
        val made = (tree() - before).filterNot { it.startsWith("files/media/") || it.startsWith("shared_prefs/") || it.startsWith("databases/") || it.startsWith("files/seals") || it.startsWith("no_backup/") || it == "files/profileInstalled" || it.startsWith("files/usage") }   // usage — власна статистика ([Metrics]), пишеться раз на хвилину
        assertEquals("файли там, де їх не чекали", emptyList<String>(), made); assertEquals("упало", emptyList<String>(), crash)
        // …і чат із цим усім відкривається й гортається
        val scr = mutableStateOf(chat); J.launchFake("keep" to true).use { sc -> sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { key(scr.value) { val nav = rememberNavController(); ChatScreen(nav, scr.value) } } } }) }
            // 31.12.2026: час екрана тут веде rule. Доти тест лише спав, чат стояв на першому, порожньому кадрі, а пальці тягли вікно «хоче бачити, що ви слухаєте»
            fun seen(s: String) = rule.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()
            for (c in listOf(chat, gid)) { inst.runOnMainSync { scr.value = c }; rule.waitUntil("$c: у шапці немає імені", J.WAIT) { seen(NAME) }
                // запит музики — справжній, хоч і від ворога: питаємо словами, з іменем, і «Ні» його прибирає
                if (c == chat) { rule.waitUntil("не спитали дозволу на музику", J.WAIT) { seen(L("{0} хоче бачити, що ви слухаєте", NAME)) }; rule.onAllNodesWithText(L("Ні"))[0].performClick(); rule.waitUntil("«Ні» не прибрало запиту", J.WAIT) { Music.requests[chat] != true } }
                rule.waitForIdle(); Thread.sleep(400)
                fun texts() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString() + "@" + n.boundsInRoot.top.toInt() }.toSet()
                val first = texts(); repeat(25) { J.sh("input swipe 540 700 540 1900 60"); rule.waitForIdle() }; Thread.sleep(600); rule.waitForIdle()
                sc.onActivity { assertTrue("$c: гортали не чат: поверх нього інше вікно", it.hasWindowFocus()) }
                if (c == chat) assertTrue("чат не зрушив: нічого не гортали", texts() != first) }
            sc.onActivity { a -> a.setContentView(ComposeView(a).apply { setContent { DvoieTheme { ChatListScreen(rememberNavController()) } } }) }; rule.waitUntil("у списку чатів порожньо", J.WAIT) { seen(NAME) }; rule.waitForIdle() }
        runBlocking { Repo.dao.deleteChat(other) }
    }

    // ---------------- 6. Ворожі застосунки поруч ----------------
    @Test fun outsideIntents() {
        val ids = listOf("../../x", "a/b/c", "chat?x=1#y", "%2F%00", "", " ", "x".repeat(5000), "@notes:../a/b", "@unheard:a/b", "{id}", "\u202E", chat)
        for (id in ids) { val r = MainRoutes.of(id); if (r != null) assertTrue("небезпечний маршрут: $r", r.count { it == '/' } <= 1 && r.none { it in "?#%{} " }) }
        assertEquals("chat/$chat", MainRoutes.of(chat)); assertEquals("chat/$gid", MainRoutes.of(gid)); assertEquals("notes/$gid", MainRoutes.of("@notes:$gid")); assertNull(MainRoutes.of("a/b"))
        for (id in ids) { ctx.startActivity(Intent(ctx, ua.dvoie.chat.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("chatId", id).putExtra("jump", id).putExtra("play", id).putExtra("ask", true).putExtra("unheard", id).putExtra("notes", true).putExtra("notesChat", id).putExtra("radio", true).putExtra("listen", true)); Thread.sleep(150) }
        for (u in listOf("file:///data/data/ua.dvoie.chat/databases/dvoie.db", "content://${ctx.packageName}.files/media/x", "content://0@${ctx.packageName}.files/media/x"))
            assertNull("прийняв посилання на власні файли: $u", Shortcuts.parse(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, android.net.Uri.parse(u))))
        assertEquals("рація сама не вмикається", null, Radio.chat)
        // подзвонити, увімкнути вголос, «потрібна допомога» — лише з власного сповіщення: чужа програма позначки не знає (рев'ю Astra, 31.12.2026)
        val asks = Intent(ctx, ua.dvoie.chat.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("chatId", "nobody_here").putExtra("call", false).putExtra("sos", "x").putExtra("play", "x").putExtra("ask", true).putExtra("listen", true)
        ctx.startActivity(Intent(asks)); Thread.sleep(1_200)
        assertNull("чужа програма змусила дзвонити", ua.dvoie.chat.ui.CallSoon.wanted); assertNull(ua.dvoie.chat.ui.CallSoon.sos); assertNull(ua.dvoie.chat.media.PlaySoon.wanted); assertNull(ua.dvoie.chat.media.ListenQueue.wish)
        ctx.startActivity(Intent(asks).putExtra("own", "вгадали")); Thread.sleep(1_200); assertNull("повірив чужій позначці", ua.dvoie.chat.ui.CallSoon.wanted)
        ctx.startActivity(ua.dvoie.chat.ui.Wishes.own(ctx, Intent(asks))); val end = System.currentTimeMillis() + 5_000; while (ua.dvoie.chat.ui.CallSoon.wanted == null && System.currentTimeMillis() < end) Thread.sleep(50)
        assertEquals("власне сповіщення не дзвонить", "nobody_here" to false, ua.dvoie.chat.ui.CallSoon.wanted)
        ctx.startActivity(Intent(ctx, ua.dvoie.chat.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("chatId", "other_one")); Thread.sleep(1_200)
        assertNull("натиснули інше сповіщення, а попереднє прохання подзвонити лишилось", ua.dvoie.chat.ui.CallSoon.wanted)
        ua.dvoie.chat.ui.Wishes.forget(); ua.dvoie.chat.MainActivity.pendingChat.value = null   // прохання живуть у процесі: наступний тест слухав би замість цього
        // запрошення може надіслати будь-хто: чуже й зіпсоване — повз, справжнє — лише питає, чату саме не відкриває
        fun view(u: String) { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)).setClass(ctx, ua.dvoie.chat.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(500) }
        ua.dvoie.chat.data.Invite.done(ctx)
        for (u in listOf("dvoie://u/../../databases", "dvoie://u/%00", "dvoie://settings/backup", "https://dvoie-chat-1611.web.app.evil.com/u/oksana", "dvoie://u/" + "x".repeat(4000))) { view(u); assertNull("прийняв $u", ua.dvoie.chat.data.Invite.asked.value) }
        val chats = runBlocking { Repo.dao.chats() }.size
        view("dvoie://u/oksana_koval"); assertEquals("oksana_koval", ua.dvoie.chat.data.Invite.asked.value); assertEquals("чат відкрився без згоди", chats, runBlocking { Repo.dao.chats() }.size)
        ua.dvoie.chat.data.Invite.done(ctx)
    }
    private object MainRoutes { fun of(id: String) = ua.dvoie.chat.routeOf(id) }
}
