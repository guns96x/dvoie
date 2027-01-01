package ua.dvoie.chat.journeys

import android.app.Activity
import android.app.Instrumentation
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.tapStill
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.ui.Names
import ua.dvoie.chat.ui.Prefs
import ua.dvoie.chat.ui.toProfile

/** Своє ім'я для людини, «Видалити чат», медіа групи, перегляд фото перед надсиланням (24.12.2026). */
@RunWith(AndroidJUnit4::class)
class PeopleTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext
    private fun until(what: String, ms: Long = 8_000, ok: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(30) } }
    private suspend fun drop(id: String) { Repo.dao.msg(id)?.let { Repo.dao.update(it.copy(deleted = true)) } }
    private fun chat(id: String) = runBlocking { Repo.dao.chat(id) }

    /** «Мама» лишається мамою, хай як вона назвалась у профілі, — і нікому, крім мене, цього не видно. */
    @Test fun ownName() {
        val was = chat("a_b")
        try {
            J.launchFake("start" to "peer/a_b").use {
                rule.waitText(t("Записати по-своєму: «Мама», «Оля з роботи»…")).performClick()
                val f = rule.onAllNodes(hasSetTextAction())[0]; f.performTextClearance(); f.performTextInput("Мама"); rule.waitText(t("Зберегти")).performClick()
                until("записано") { chat("a_b")?.alias == "Мама" }
                rule.waitText(t("У профілі: {0}").substringBefore("{"))
            }
            val c = chat("a_b")!!; assertEquals("Мама", c.peerName); assertEquals("Оксана", c.realName); assertEquals("групі — лише справжнє ім'я", "Оксана", c.toProfile().name)
            until("і в групах") { Names.of(c.peerUid) == "Мама" }; assertEquals("переживе вихід з акаунта", "Мама", Prefs.aliasOf("a_b"))
            assertFalse("в експорті — справжнє", "Мама" in ua.dvoie.chat.media.ChatExport.defaultName(c)); assertFalse("і на диску не відкрито", ctx.getSharedPreferences("feel", 0).getString("aliases", "")!!.contains("Мама"))
            runBlocking { Repo.dao.editChat("a_b") { it.copy(realName = "Natalia K.") } }; assertEquals("Мама", chat("a_b")!!.peerName)   // змінила ім'я в профілі
            runBlocking { Repo.rename("a_b", "Natalia K.").join() }; assertNull("те саме, що в профілі, — не своє ім'я", chat("a_b")!!.alias)
            runBlocking { Repo.rename("a_b", "Мамуся").join(); Repo.rename("a_b", " ").join() }; assertEquals("Natalia K.", chat("a_b")!!.peerName)
        } finally { runBlocking { was?.let { Repo.dao.upsertChat(it) } } }
    }

    /** Видалений чат зникає зі списку й сам вертається, щойно напишуть. */
    @Test fun removedChatComesBack() {
        val id = "gone_1"; val now = System.currentTimeMillis()
        try {
            J.launchFake().use {
                runBlocking { Repo.dao.upsertChat(Chat(id, "ug", "Тимчасова Людина", "temp", null, "AAAA")); Repo.dao.insert(Msg("G1", id, false, "text", "привіт", now, 1)) }
                rule.waitText("Тимчасова Людина").performTouchInput { longClick() }
                rule.waitText(t("Видалити чат")).performClick(); rule.waitText(t("Видалити чат?")); rule.onAllNodesWithText(t("Видалити"))[0].performClick()
                rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("Тимчасова Людина", substring = true).fetchSemanticsNodes().isEmpty() }
                until("історії немає") { runBlocking { Repo.dao.allIn(id) }.isEmpty() }; assertTrue(id in Prefs.gone)
                runBlocking { Repo.dao.insert(Msg("G2", id, false, "text", "а я знову", System.currentTimeMillis(), 1)) }
                rule.waitText("Тимчасова Людина"); until("чат знову звичайний") { id !in Prefs.gone }
            }
        } finally { runBlocking { Repo.dao.deleteChat(id); listOf("G1", "G2").forEach { drop(it) } }; ins.runOnMainSync { Prefs.setGone(id, false) } }
    }

    private class Picker(private val uris: List<Uri>) : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(i: Intent): Instrumentation.ActivityResult? {
            if (i.action !in setOf("android.provider.action.PICK_IMAGES", Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, "androidx.activity.result.contract.action.PICK_IMAGES", "com.google.android.gms.provider.action.PICK_IMAGES")) return null
            val d = Intent().apply { data = uris[0]; clipData = ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            return Instrumentation.ActivityResult(Activity.RESULT_OK, d)
        }
    }
    private fun pic(n: String, color: Int): Uri { val f = java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }.resolve("$n.jpg")
        f.outputStream().use { android.graphics.Bitmap.createBitmap(800, 600, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        return androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f) }

    /** Вибрали три фото: спершу видно, що піде; зайве прибираємо, недописане стає підписом — і лише тоді надсилаємо. */
    @Test fun previewBeforeSending() {
        val began = System.currentTimeMillis()
        val m = Picker(listOf(pic("p1", 0xFFAA3333.toInt()), pic("p2", 0xFF33AA33.toInt()), pic("p3", 0xFF3333AA.toInt()))); ins.addMonitor(m)
        fun new() = sentSince(began)
        try {
            J.launchFake("start" to "chat/a_b").use {
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                rule.onAllNodes(hasSetTextAction())[0].performTextInput("Наш вечір")
                rule.tapStill(t("Прикріпити")); rule.waitText(t("Галерея")).performClick()
                rule.waitText(ua.dvoie.chat.L("{0} з {1}", 1, 3)); assertTrue("ще нічого не пішло", new().isEmpty()); J.shot("send_preview")
                rule.waitDesc(t("Не надсилати це")).performClick(); rule.waitText(ua.dvoie.chat.L("{0} з {1}", 1, 2))
                rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("Наш вечір").fetchSemanticsNodes().isNotEmpty() }
                rule.onAllNodesWithContentDescription(t("Надіслати")).let { all -> all[all.fetchSemanticsNodes().lastIndex] }.performClick()
                until("дві фотографії в чаті", 20_000) { new().size == 2 }
                assertEquals("підпис — під одним", listOf("Наш вечір"), new().mapNotNull { it.text }); assertTrue(new().all { it.type == "image" })
                rule.waitUntil(J.WAIT) { rule.onAllNodesWithContentDescription(t("Не надсилати це")).fetchSemanticsNodes().isEmpty() }
            }
        } finally { ins.removeMonitor(m); runBlocking { new().forEach { drop(it.id) } } }
    }

    /** Своє, надіслане під час тесту. Не «чого раніше не було»: у першому тесті на порожній базі так рахувались і повідомлення-приклади (25.12.2026). */
    private fun sentSince(began: Long) = runBlocking { Repo.dao.allIn("a_b") }.filter { it.fromMe && it.ts >= began }

    /** Передумали: нічого не надсилається, а набране лишається в полі. */
    @Test fun previewCancelled() {
        val began = System.currentTimeMillis(); val m = Picker(listOf(pic("p4", 0xFF884400.toInt()))); ins.addMonitor(m)
        try {
            J.launchFake("start" to "chat/a_b").use {
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                rule.onAllNodes(hasSetTextAction())[0].performTextInput("чернетка"); rule.tapStill(t("Прикріпити")); rule.waitText(t("Галерея")).performClick()
                rule.waitText(t("Додати підпис…").let { "чернетка" }); rule.waitDesc(t("Скасувати")).performClick(); Thread.sleep(800)
                assertEquals("щось надіслалось", emptyList<String>(), sentSince(began).map { it.type }); rule.waitText("чернетка")
            }
        } finally { ins.removeMonitor(m) }
    }

    /** Фото групи — у її профілі, як у профілі людини. */
    /** «Вимкнути сповіщення» з профілю людини й зі сторінки групи: те саме вікно, і назад — одним дотиком. */
    @Test fun turnOffFromProfile() {
        val g = "gofftest"; val ins = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        try {
            J.launchFake("start" to "peer/a_b").use {
                rule.waitText(t("Звук")).performClick(); rule.waitText(t("Назавжди")).performClick(); until("людину вимкнено") { Prefs.isOff("a_b") }
                rule.waitText(t("Вимкнено")).performClick(); until("увімкнено знову") { !Prefs.isMuted("a_b") }
            }
            J.launchFake("start" to "chats").use { runBlocking { Repo.dao.upsertChat(Chat(g, "", "Родина", "", null, "", kind = 1, members = """[{"u":"me","r":"owner","n":"Я"},{"u":"p1","r":"member","n":"Леся"}]""", role = "owner")) } }
            J.launchFake("start" to "group/$g").use {
                rule.waitText(t("Зовсім чи лише без звуку")).performScrollTo().performClick(); rule.waitText(t("Назавжди")).performClick(); until("групу вимкнено") { Prefs.isOff(g) }
                rule.waitText(t("Не показуються зовсім")).performClick(); until("групу ввімкнено") { !Prefs.isMuted(g) }
            }
        } finally { ins.runOnMainSync { Prefs.setMute("a_b", 0); Prefs.setMute(g, 0) }; runBlocking { Repo.dao.deleteChat(g) } }
    }

    @Test fun groupMedia() {
        val g = "gmediatest"; val now = System.currentTimeMillis()
        val people = """[{"u":"me","r":"owner","n":"Я"},{"u":"p1","r":"member","n":"Леся"}]"""
        try {
            J.launchFake("start" to "chats").use {
                runBlocking { Repo.dao.upsertChat(Chat(g, "", "Родина", "", null, "", kind = 1, members = people, role = "owner"))
                    repeat(3) { i -> Repo.dao.insert(Msg("GM$i", g, false, "image", null, now + i, 1, sender = "p1", localPath = java.io.File(ctx.cacheDir, "camera/p$i.jpg").also { f -> f.parentFile?.mkdirs(); if (!f.exists()) pic("p$i", 0xFF446688.toInt()) }.path)) } }
            }
            J.launchFake("start" to "group/$g").use {
                rule.waitText("Родина"); rule.waitText(t("Файли")).performScrollTo(); J.shot("group_media")
                assertFalse(rule.onAllNodesWithText("3").fetchSemanticsNodes().isEmpty())
            }
        } finally { runBlocking { Repo.dao.deleteChat(g); repeat(3) { drop("GM$it") } } }
    }
}
