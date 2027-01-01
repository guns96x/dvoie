package ua.dvoie.chat.journeys

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import ua.dvoie.chat.data.Shared
import ua.dvoie.chat.ui.DvoieTheme
import ua.dvoie.chat.ui.NoteCard
import ua.dvoie.chat.ui.NoteDraft
import ua.dvoie.chat.ui.NoteEditor
import android.view.WindowManager
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.flow.first
import org.junit.runner.RunWith
import ua.dvoie.chat.L
import ua.dvoie.chat.MainActivity
import ua.dvoie.chat.ui.Once
import ua.dvoie.chat.journeys.J.hasDesc
import ua.dvoie.chat.journeys.J.t
import ua.dvoie.chat.journeys.J.tapStill
import ua.dvoie.chat.journeys.J.waitDesc
import ua.dvoie.chat.journeys.J.openOksana
import ua.dvoie.chat.journeys.J.waitText
import ua.dvoie.chat.journeys.J.whileMoving
import ua.dvoie.chat.ui.Skins

/**
 * Журні-тести: головні шляхи людини в застосунку, як руками. Без фанатизму — лише те, що ламати найдорожче.
 * Нова помітна функція → новий журні тут (docs/TESTING.md → «QA»). Запуск: `bash tools/qa.sh` (або `--ui`).
 */
@RunWith(AndroidJUnit4::class)
class Journeys {
    @get:Rule val rule = createEmptyComposeRule()

    /** Картка й редактор на локальному наборі даних, без запису в хмару. */
    @Test fun noteDrafts() {
        val source = Shared.Item("demo", "a", "list", 1L,
            JSONObject("""{"title":"Вечеря","at":1000,"items":[{"t":"Хліб","d":true},{"t":"Сир","d":false}]}"""), true, "a_b")
        val draft = mutableStateOf<NoteDraft?>(null)
        J.launchFake().use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    DvoieTheme {
                        NoteCard(source, System.currentTimeMillis(), author = "Оксана", onEdit = {}, onNew = { draft.value = it }, onToggle = { _, _ -> }, onDone = {}, onPin = {}, onDelete = {})
                        draft.value?.let { NoteEditor(it, onDismiss = { draft.value = null }) { _, _, _ -> } }
                    }
                }
            }
            rule.waitText(t("Лише решта")).performClick()
            rule.waitText(t("Показати все"))
            assertTrue(rule.onAllNodesWithText("Хліб").fetchSemanticsNodes().isEmpty())
            rule.waitDesc(t("Дії")).performClick()
            rule.waitText(t("Повторити список")).performClick()
            rule.waitText(t("Додати пункт"))
            rule.runOnIdle {
                val copy = draft.value!!
                assertTrue(copy.original == null && !copy.data!!.has("at") && copy.space == "a_b")
                assertFalse(copy.data!!.getJSONArray("items").getJSONObject(0).getBoolean("d"))
                assertTrue(source.data.getJSONArray("items").getJSONObject(0).getBoolean("d"))
            }
        }
    }

    /** Своя нотатка від початку до кінця: фраза з часом → «Завтра», будильник стоїть, «Виконано» його знімає; видалити. Мережа не потрібна. */
    @Test fun ownNote() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = ua.dvoie.chat.data.Repo.dao
        fun notes() = kotlinx.coroutines.runBlocking { dao.allNotes() }
        fun wipe() = notes().forEach { n -> ua.dvoie.chat.data.Reminders.cancel(ctx, n.id); kotlinx.coroutines.runBlocking { dao.deleteNote(n.id) } }
        wipe()
        try {
            J.launchFake("start" to "notes").use {
                rule.waitText(t("Завтра о 9 купити квіти")).performClick()
                rule.waitText("09:00")
                rule.waitDesc(t("Зберегти")).performClick()
                rule.waitUntil(J.WAIT) { notes().size == 1 }
                val n = notes().single()
                assertEquals("reminder", n.kind)
                assertTrue(n.data, JSONObject(n.data).getLong("at") > System.currentTimeMillis())
                rule.waitUntil(J.WAIT) { ua.dvoie.chat.data.Reminders.saved(ctx, n.id) != null }
                rule.waitDesc(t("Виконано")).performClick()
                rule.waitText(t("Виконані й минулі"))
                rule.waitUntil(J.WAIT) { ua.dvoie.chat.data.Reminders.saved(ctx, n.id) == null }
                assertTrue(JSONObject(notes().single().data).getBoolean("done"))
            }
        } finally { wipe() }
    }

    /** Звичайний запуск застосунку не падає (як падіння при першому вході в 2.14.0): за 6 с активність жива. */
    @Test fun appStarts() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use { s ->
            Thread.sleep(6_000)
            // STARTED, а не RESUMED: поверх може бути системний запит дозволу (сповіщення) — це не падіння
            assertTrue("MainActivity закрилась або впала", s.state.isAtLeast(Lifecycle.State.STARTED))
        }
    }

    /** Список чатів → чат → написати → повідомлення в стрічці. */
    @Test fun openChatAndSend() {
        J.launchFake().use {
            rule.openOksana()
            // чат відкрито — поле вводу (не конкретна репліка: тестові дані накопичуються і давні репліки виїжджають з екрана)
            rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            val msg = "Журні ${System.currentTimeMillis() % 100000}"
            rule.onNode(hasSetTextAction()).performTextInput(msg)
            rule.waitDesc(t("Надіслати")).performClick()
            rule.waitText(msg)
            fun left() = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().mapNotNull { n -> n.config.getOrNull(SemanticsProperties.EditableText)?.text?.ifEmpty { null } }
            // 24.12.2026 раз упав, і було не видно чому: дотик не влучив чи поле не очистилось. Тепер скаже сам
            runCatching { rule.waitUntil(J.WAIT) { left().isEmpty() } }.onFailure {
                J.shot("open_send"); val sent = kotlinx.coroutines.runBlocking { ua.dvoie.chat.data.Repo.dao.lastIn("a_b", 20) }.count { it.text == msg }
                throw AssertionError("у полі лишилось ${left()}, у чаті таких повідомлень: $sent", it)
            }
        }
    }

    /** «Налаштування» з нижньої панелі: вкладка без «Назад», звідти — «Теми й кольори». */
    @Test fun settingsTab() {
        J.launchFake().use {
            rule.waitDesc(t("Налаштування")).performClick()
            val themes = rule.waitText(t("Теми й кольори"))
            assertFalse("у вкладці «Налаштування» не має бути «Назад»", rule.hasDesc(t("Назад")))
            themes.performClick()
            rule.waitText(t("Проста"))
            assertTrue("з «Тем і кольорів» має бути «Назад»", rule.hasDesc(t("Назад")))
        }
    }

    /** Вибір стилю «Проста» справді вмикає його (і повертаємо як було). */
    @Test fun pickSimpleStyle() {
        val before = Skins.current.value.id
        try {
            J.launchFake("start" to "appearance").use {
                rule.waitText(t("Проста")).performClick()
                rule.waitUntil(J.WAIT) { Skins.current.value.id == "simple" }
                assertEquals("simple", Skins.current.value.id)
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(before) }
        }
    }

    /** Усі фільтри доступні навіть без груп, зміна вкладки не ховає першу розмову. */
    @Test fun horizonChat() {
        val before = Skins.current.value.id
        try {
            J.launchFake("skin" to "horizon").use {
                rule.waitText(t("Непрочитані")).performClick()
                rule.waitText(t("Групи")).performClick()
                rule.waitText(t("Усі")).performClick()
                rule.waitDesc(t("Пошук")).performClick()
                rule.onAllNodes(hasSetTextAction())[0].performTextInput("@OKSA")
                rule.waitText("Оксана")
                assertTrue(rule.onAllNodesWithText("Мама").fetchSemanticsNodes().isEmpty())
                // нічого не знайдено — напис видно, а введене переходить у пошук людей
                rule.onAllNodes(hasSetTextAction())[0].performTextInput("zz")
                rule.waitText(t("Нічого не знайдено")).assertIsDisplayed()
                rule.waitText(t("Нова людина — за нікнеймом або поштою")).assertIsDisplayed()
                rule.waitDesc(t("Закрити")).performClick()
                rule.openOksana()
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                assertEquals("horizon", Skins.current.value.id)
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(before) }
        }
    }

    /** Шторка чату: перший рівень — 5 кнопок, другий — решта; олівець → налаштування, прибрана кнопка з панелі зникає. */
    @Test fun chatPanel() {
        val inst = InstrumentationRegistry.getInstrumentation()
        fun reset() = inst.runOnMainSync { ua.dvoie.chat.ui.PanelPrefs.reset() }
        fun has(s: String) = rule.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
        J.launchFake().use {
            reset()
            try {
                rule.openOksana()
                rule.waitDesc(t("Розгорнути")).performClick()
                rule.waitText(t("Нотатки"))
                assertTrue("другий рівень видно одразу", !has(t("Ярлик")))
                rule.waitDesc(t("Усі функції чату")).performClick()
                rule.waitText(t("Ярлик"))
                rule.waitDesc(t("Налаштувати панель")).performClick()
                rule.waitDesc(t("Прибрати") + ": " + t("Додати на робочий стіл")).performScrollTo().performClick()
                inst.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                rule.waitDesc(t("Розгорнути")).performClick()
                rule.waitDesc(t("Усі функції чату")).performClick()
                rule.waitText(t("Очистити"))
                assertTrue("прибрана кнопка лишилась", !has(t("Ярлик")))
            } finally { reset() }
        }
    }

    /** Рація: кличуть — картка з вибором звуку; «Не зараз» — рядок, з якого приєднуємось; тримаємо кнопку й відпускаємо — без живого
     *  зв'язку пішло голосове; чуже звучить саме; панель згортається в рядок; вимкнена сама не говорить. */
    @Test fun radio() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val radio = ua.dvoie.chat.call.Radio; val repo = ua.dvoie.chat.data.Repo
        J.grant(android.Manifest.permission.RECORD_AUDIO)
        val run = "RA" + System.currentTimeMillis()   // повторний запуск — нові id
        fun mine() = kotlinx.coroutines.runBlocking { repo.dao.lastIn("a_b", 30).filter { it.fromMe && it.type == "voice" && it.id != "v2" } }
        // справжній звук, 2 с: WAV із тишею
        val pcm = ByteArray(32_000)
        val head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size).array()
        fun hear(id: String, ago: Long = 0) = kotlinx.coroutines.runBlocking {
            repo.applyHeld("a_b", run + id, org.json.JSONObject().put("k", "msg").put("t", "voice").put("ts", System.currentTimeMillis() - ago).put("ra", true)
                .put("m", org.json.JSONObject().put("mime", "audio/wav").put("d", 2000).put("inl", ua.dvoie.chat.crypto.Crypto.b64e(head + pcm))), "b")
        }
        fun plays(id: String) = ua.dvoie.chat.media.AudioPlayer.state.value.let { it.id == run + id && it.playing }
        J.launchFake().use {
            try {
                rule.openOksana()
                rule.waitDesc(t("Розгорнути"))
                kotlinx.coroutines.runBlocking { repo.applyHeld("a_b", run + "_hi", org.json.JSONObject().put("k", "radio").put("op", "hi").put("ts", System.currentTimeMillis()).put("b", 15), "b") }
                rule.waitText(t("Приєднайтеся, щоб чути наживо"))
                J.shot("radio_invite")
                hear("_0"); Thread.sleep(800)
                assertTrue("вимкнена рація заговорила сама", !plays("_0"))
                rule.waitText(t("Не зараз")).performClick()
                rule.waitUntil("картка не згорнулась у рядок", J.WAIT) { rule.onAllNodes(hasText(t("Не зараз"))).fetchSemanticsNodes().isEmpty() }
                rule.waitText(t("Приєднатися")).performClick()
                val before = mine().size
                // панель щойно замінила поле вводу: тиснемо, коли кнопка вже стала на місце
                fun place() = rule.waitDesc(t("Утримуйте, щоб говорити")).fetchSemanticsNode().boundsInWindow
                rule.waitUntil("панель не стала на місце", J.WAIT) { val a = place(); Thread.sleep(250); a == place() }
                rule.whileMoving {
                rule.waitDesc(t("Утримуйте, щоб говорити")).performTouchInput { down(center) }
                rule.waitText(t("Говоріть…"))
                J.shot("radio_talk")
                hear("_1")   // говорить і він — почекає, доки відпущу
                Thread.sleep(1200); assertTrue("перебило мене", !plays("_1"))
                rule.waitDesc(t("Надіслати")).performTouchInput { up() }
                }
                rule.waitUntil("голосове не пішло", J.WAIT) { mine().size == before + 1 && radio.isMine(mine().maxBy { it.ts }.id) }
                rule.waitUntil("чуже не зазвучало саме", J.WAIT) { plays("_1") }
                hear("_2")   // друге поспіль — після першого
                rule.waitUntil("друге не зазвучало", J.WAIT) { plays("_2") }
                J.shot("radio_hear")
                hear("_3", ago = 600_000); rule.waitUntil("не дограло", J.WAIT) { !plays("_2") }
                Thread.sleep(500); assertTrue("старе заговорило саме", !plays("_3"))
                rule.onNodeWithContentDescription(t("Згорнути рацію")).performClick()
                rule.waitUntil("згорнута рація не дає писати", J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                assertTrue("згорнута рація вимкнулась", radio.on("a_b"))
                J.shot("radio_folded")
                rule.waitDesc(t("Розгорнути рацію")).performClick()
                rule.waitDesc(t("Вимкнути рацію")).performClick()
                rule.waitUntil("поле вводу не повернулось", J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            } finally {
                inst.runOnMainSync { radio.set("a_b", false); radio.forget(); ua.dvoie.chat.media.AudioPlayer.stop() }
                kotlinx.coroutines.runBlocking { repo.dao.lastIn("a_b", 30).filter { it.id.startsWith("RA") || it.fromMe && it.type == "voice" && it.id != "v2" }.forEach { repo.dao.update(it.copy(deleted = true)) } }
            }
        }
    }

    /** Рація з навушника: екран вимкнено, жести приходять кнопками програвача — говорити, закінчити, замовкнути саме, перевірка. */
    @Test fun radioKeys() {
        val inst = InstrumentationRegistry.getInstrumentation(); val ctx = inst.targetContext
        val radio = ua.dvoie.chat.call.Radio; val keys = ua.dvoie.chat.call.RadioKeys; val repo = ua.dvoie.chat.data.Repo
        J.grant(android.Manifest.permission.RECORD_AUDIO)
        fun sh(c: String) { android.os.ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(c)).use { it.readBytes() } }
        // Той самий шлях, що й від Bluetooth: просто в систему, повз екран блокування. На Android 12 ця команда віддає лише натиск і обривається
        // помилкою, тож там ті самі дві події подає AudioManager. Не «input keyevent»: з вимкненим екраном він 5 с шукає вікно, і система вбиває процес (31.12.2026)
        fun press(k: String) {
            if (android.os.Build.VERSION.SDK_INT !in 31..32) { sh("cmd media_session dispatch $k"); return }
            val code = when (k) { "pause" -> 127; "play" -> 126; "next" -> 87; else -> error(k) }; val at = android.os.SystemClock.uptimeMillis()
            for (a in 0..1) ctx.getSystemService(android.media.AudioManager::class.java).dispatchMediaKeyEvent(android.view.KeyEvent(at, at + a * 40, a, code, 0))
        }
        fun until(what: String, ms: Long = 8_000, ok: () -> Boolean) { val t = System.currentTimeMillis(); while (!ok()) { assertTrue(what, System.currentTimeMillis() - t < ms); Thread.sleep(50) } }
        fun mine() = kotlinx.coroutines.runBlocking { repo.dao.lastIn("a_b", 30).filter { it.fromMe && it.type == "voice" && it.id != "v2" && !it.deleted } }
        J.launchFake().use {
            try {
                sh("input keyevent 224"); sh("wm dismiss-keyguard")
                rule.openOksana(); rule.waitDesc(t("Розгорнути"))
                inst.runOnMainSync { keys.enabled = true; keys.autoEnd = true; radio.set("a_b", true) }
                rule.waitDesc(t("Утримуйте, щоб говорити"))
                val before = mine().size
                Thread.sleep(1000)
                sh("input keyevent 223"); Thread.sleep(1000)          // екран вимкнено
                press("pause"); until("навушник не ввімкнув розмову") { radio.talking }
                Thread.sleep(1500); assertTrue("розмова обірвалась із вимкненим екраном", radio.talking)
                press("play"); until("друге стискання не закінчило") { !radio.talking && !radio.keyBusy }
                until("сказане не пішло") { mine().size == before + 1 }
                Thread.sleep(700)   // ближче — той самий жест, захист від подвійного
                press("pause"); until("удруге не ввімкнулось") { radio.talking }
                until("тиша не закінчила розмову", 12_000) { !radio.talking && !radio.keyBusy }
                inst.runOnMainSync { keys.testing = true }
                press("next"); until("два дотики не розпізнано") { keys.heard?.second == ua.dvoie.chat.call.RadioKeys.Press.REPEAT }
                inst.runOnMainSync { keys.testing = false; keys.enabled = false }
                press("pause"); Thread.sleep(1200); assertTrue("вимкнена кнопка говорить", !radio.talking)
            } finally {
                sh("input keyevent 224"); sh("wm dismiss-keyguard")
                inst.runOnMainSync { keys.testing = false; keys.enabled = true; radio.set("a_b", false); radio.forget() }
                kotlinx.coroutines.runBlocking { mine().forEach { repo.dao.update(it.copy(deleted = true)) } }
            }
        }
    }

    /** Маніпулятор гортання: потягнули вгору — стрічка їде до старіших сама; торкнулись — знову найновіше. */
    @Test fun scrollStick() { J.launchFake("long" to true).use {
        val last = "Найновіше повідомлення"
        kotlinx.coroutines.runBlocking { ua.dvoie.chat.data.Repo.dao.run {
            val m = ua.dvoie.chat.data.Msg("STICK", "a_b", false, "text", last, System.currentTimeMillis(), 1, seen = true)
            if (insert(m) == -1L) update(m)
        } }
        rule.openOksana()
        rule.waitText(last)
        repeat(4) { rule.onRoot().performTouchInput { swipeDown(startY = height * .35f, endY = height * .75f) } }
        rule.waitDesc(L("Вниз"))
        // поки кнопку тримають, стрічка їде кадр за кадром і «спокою» не буває — годинник ведемо самі
        rule.mainClock.autoAdvance = false
        val stick = rule.onNodeWithContentDescription(L("Вниз"))
        stick.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, -40.dp.toPx())); moveBy(androidx.compose.ui.geometry.Offset(0f, -70.dp.toPx())) }
        rule.mainClock.advanceTimeBy(3_000)
        stick.performTouchInput { up() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onAllNodesWithText(last).assertCountEquals(0)   // найновіше далеко внизу
        rule.waitDesc(L("Вниз")).performTouchInput { click() }
        rule.waitText(last).assertIsDisplayed()
    } }

    /** Кожен стиль малює свою сцену й ту саму розкладку: заголовок, фільтри, розмова з дзвінком у шапці. */
    @Test fun everyStyle() {
        val before = Skins.current.value.id
        try {
            J.launchFake().use {
                Skins.all.forEach { s ->
                    InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(s.id) }
                    rule.waitText(t("Непрочитані")).assertIsDisplayed()
                    rule.waitText("Оксана").assertIsDisplayed()
                }
                rule.openOksana()
                rule.waitDesc(t("Дзвінок")).assertIsDisplayed()
                Skins.all.forEach { s ->
                    InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(s.id) }
                    rule.waitDesc(t("Дзвінок")).assertIsDisplayed()
                }
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(before) }
        }
    }

    /** Стиль «Чорна» (AMOLED): справді чорна основа (і повертаємо як було). */
    @Test fun pickBlackStyle() {
        val before = Skins.current.value.id
        try {
            J.launchFake("start" to "appearance").use {
                rule.waitText(t("Чорна")).performClick()
                rule.waitUntil(J.WAIT) { Skins.current.value.id == "black" }
                assertEquals(0xFF000000.toInt(), Skins.current.value.colors!!.look!!.base.toArgb())
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Skins.set(before) }
        }
    }

    /** «Оксана слухає»: смужка під шапкою → картка пісні з «Слухати повністю» (без уривків: умови iTunes, docs/LEGAL.md). */
    @Test fun nowPlayingSheet() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val track = ua.dvoie.chat.music.Music.Track("Журні-пісня", "Журні-гурт", "com.spotify.music", "Spotify", null, System.currentTimeMillis())
        try {
            J.launchFake().use {
                rule.openOksana()
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                ins.runOnMainSync { ua.dvoie.chat.music.Music.peerTrack["a_b"] = track }
                rule.waitDesc(t("Слухати повністю"))
                rule.waitText("Журні-пісня").performClick()
                rule.waitText(t("Слухати повністю"))
                J.shot("music")
            }
        } finally {
            ins.runOnMainSync { ua.dvoie.chat.music.Music.peerTrack.remove("a_b") }
        }
    }

    /** Свій набір стікерів: є у вкладці «Стікери» з кнопками «Додати стікери» й «Надіслати набір»; ＋ відкриває створення нового. */
    @Test fun stickerPackFlow() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val title = "Журні ${System.currentTimeMillis() % 100000}"
        val png = java.io.File(ctx.cacheDir, "journey_st.png")
        android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888).also {
            android.graphics.Canvas(it).drawCircle(150f, 150f, 120f, android.graphics.Paint().apply { color = 0xFF2F80ED.toInt() })
            png.outputStream().use { o -> it.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) }
        }
        val name = ua.dvoie.chat.ui.MyStickers.create(ctx, title)
        try {
            assertTrue("стікер додано", kotlinx.coroutines.runBlocking { ua.dvoie.chat.ui.MyStickers.addFile(ctx, name, png) })
            ua.dvoie.chat.ui.StickerStore.move(ctx, name, true)   // першим — відкриється одразу, якщо немає обраних і недавніх
            J.launchFake().use {
                rule.openOksana()
                rule.waitDesc(t("Смайли")).performClick()
                rule.waitText(t("Стікери")).performClick()
                // вкладка могла відкритися на обраних чи недавніх — тиснемо значок свого набору (у нього підпис = назва)
                if (rule.onAllNodesWithText(title).fetchSemanticsNodes().isEmpty()) rule.waitDesc(title).performClick()
                rule.waitText(title)
                assertTrue("є «Додати стікери»", rule.hasDesc(t("Додати стікери")))
                assertTrue("є «Надіслати набір у цей чат»", rule.hasDesc(t("Надіслати набір у цей чат")))
                rule.waitDesc(t("Новий набір стікерів")).performClick()
                rule.waitText(t("Вибрати картинки"))
            }
        } finally {
            ua.dvoie.chat.ui.MyStickers.delete(ctx, name)
        }
    }

    /** Поле вводу тягнуть угору — панель смайлів; пошук знаходить, дотик вставляє, «Стерти» прибирає цілим; униз — закрити. */
    @Test fun pullEmojiPanel() {
        J.launchFake().use {
            rule.openOksana()
            rule.waitDesc(t("Смайли"))
            val field = { rule.onAllNodes(hasSetTextAction()).onFirst() }
            fun pull(dy: Float) = field().performTouchInput { down(center); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, dy / 12)); advanceEventTime(16) }; up() }
            pull(-700f)
            rule.waitText("GIF"); rule.waitText(t("Стікери"))
            if (!rule.hasDesc(t("Знайти смайл"))) rule.waitText(t("Смайли")).performClick()
            rule.waitDesc(t("Знайти смайл")).performClick()
            rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 2 }
            rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("кіт")
            rule.waitText("🐈").performClick()
            rule.waitUntil(J.WAIT) { field().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == "🐈" }
            rule.waitDesc(t("Закрити пошук")).performClick()
            rule.waitDesc(t("Стерти")).performClick()
            rule.waitUntil(J.WAIT) { field().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text.isEmpty() }
            repeat(2) { pull(900f); rule.waitForIdle() }
            rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("GIF").fetchSemanticsNodes().isEmpty() }
        }
    }

    /** «Вміст сповіщень»: вибір «Лише хто написав» справді змінює налаштування (і повертаємо як було). */
    @Test fun notifContentSetting() {
        val before = ua.dvoie.chat.ui.Prefs.notifContent.intValue
        try {
            J.launchFake("start" to "settings/notif").use {
                rule.waitText(t("Вміст сповіщень")).performClick()
                rule.waitText(t("Лише хто написав")).performClick()
                rule.waitUntil(J.WAIT) { ua.dvoie.chat.ui.Prefs.notifLevel() == 1 }
                rule.waitText(t("Лише хто написав"))   // підпис пункту в налаштуваннях
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { ua.dvoie.chat.ui.Prefs.setNotifContent(before) }
        }
    }

    /** Геопозиція → «Обрати місце на мапі»: з'являються шпилька й «Надіслати це місце», «Моя геопозиція» повертає назад. */
    @Test fun pickPlaceOnMap() {
        val ins = InstrumentationRegistry.getInstrumentation()
        // без системного запиту дозволу поверх екрана
        runCatching { J.grant(android.Manifest.permission.ACCESS_FINE_LOCATION) }
        J.launchFake().use {
            rule.openOksana()
            // «Геопозиція» — і підпис бульбашок у стрічці (тестові дані); пункт меню вкладень з'являється у спливному вікні — останнім
            val geo = { rule.onAllNodesWithText(t("Геопозиція")).fetchSemanticsNodes().size }
            val before = geo()
            rule.waitDesc(t("Прикріпити")).performClick()
            rule.waitUntil(J.WAIT) { geo() > before }
            rule.onAllNodesWithText(t("Геопозиція")).onLast().performClick()
            rule.waitText(t("Обрати місце на мапі")).performClick()
            rule.waitText(t("Надіслати це місце"))
            rule.waitText(t("Моя геопозиція")).performClick()
            rule.waitText(t("Надіслати мою геопозицію"))
        }
    }

    /**
     * Каталог стікерів (без мережі: підкладаємо каталог у кеш застосунку): вкладка показує набори, пошук звужує список,
     * дотик — перегляд набору з «Додати».
     */
    @Test fun stickerCatalog() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = java.io.File(ctx.filesDir, "sticker_catalog.json")
        val saved = cache.takeIf { it.isFile }?.readBytes()
        cache.writeText("""{"version":1,"packs":[
            {"id":"j-love","title":{"uk":"Журні любов","en":"Журні любов"},"tags":["любов"],"cover":"2764_fe0f","bytes":1,
             "stickers":[{"cp":"2764_fe0f","e":"❤️","kw":["серце","кохаю"]}]},
            {"id":"j-cats","title":{"uk":"Журні коти","en":"Журні коти"},"tags":["тварини"],"cover":"1f63a","bytes":1,
             "stickers":[{"cp":"1f63a","e":"😺","kw":["кіт","котик"]}]}]}""")
        try {
            J.launchFake().use {
                rule.openOksana()
                rule.waitDesc(t("Смайли")).performClick()
                rule.waitText(t("Стікери")).performClick()
                rule.waitDesc(t("Каталог стікерів")).performClick()
                rule.waitText("Журні любов"); rule.waitText("Журні коти")
                // два поля: введення повідомлення й пошук каталогу (нижче, останнє)
                rule.onAllNodes(hasSetTextAction()).onLast().performTextInput("кіт")
                rule.waitUntil(J.WAIT) { rule.onAllNodesWithText("Журні любов").fetchSemanticsNodes().isEmpty() }
                rule.waitText("Журні коти").performClick()
                // перегляд набору: поле пошуку зникає, лишається тільки поле повідомлення
                rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
                assertTrue("у перегляді є «Додати»", rule.onAllNodesWithText(t("Додати")).fetchSemanticsNodes().isNotEmpty())
            }
        } finally {
            if (saved != null) cache.writeBytes(saved) else cache.delete()
        }
    }

    /** Пошук у чаті (шапка → «Пошук») знаходить повідомлення: лічильник «1/1». Пошук зі списку чатів — це люди на сервері. */
    @Test fun searchInChat() {
        J.launchFake().use {
            rule.openOksana()
            rule.waitDesc(t("Розгорнути")).performClick()
            rule.waitText(t("Пошук")).performClick()
            rule.waitUntil(J.WAIT) { rule.onAllNodes(hasSetTextAction() and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction() and isFocused()).performTextInput("хліба")
            rule.waitText("1/1")
        }
    }

    /** Одноразове: прийшло розмитим (тексту не прочитати), дотик — видно й вікно без скріншотів; змах — стерто в обох. */
    @Test fun onceMessage() {
        J.launchFake("oncetest" to "1").use { s ->
            rule.openOksana()
            val desc = L("Одноразове: {0}", L("Текст").lowercase()) + ". " + L("Торкніться, щоб відкрити")
            val cover = rule.waitDesc(desc)
            assertTrue("розмите не має читатися", rule.onAllNodesWithText("Секрет лише", substring = true).fetchSemanticsNodes().isEmpty())
            cover.performClick()
            val shown = rule.waitText("Секрет лише для тебе")
            var secure = false
            s.onActivity { secure = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
            assertTrue("поки відкрито — FLAG_SECURE", secure)
            shown.performTouchInput { swipeLeft() }
            rule.waitText(L("Переглянуто · стерто"))
            assertTrue("після змаху тексту не лишилось", rule.onAllNodesWithText("Секрет лише", substring = true).fetchSemanticsNodes().isEmpty())
            assertTrue(Once.open.isEmpty())
        }
    }

    /** Виділити кілька різних (фото, файл, кружечок, текст) проміжком → «Зберегти в папку» → у ZIP сторінка чату й папки. */
    @Test fun selectAndExport() {
        J.launchFake("exporttest" to "1").use {
            rule.openOksana()
            rule.waitText("Усе отримав").performTouchInput { longClick() }   // довге натискання одразу виділяє
            rule.waitDesc(L("Поділитися"))
            rule.waitDesc(L("Зберегти в папку"))
            // перше з п'яти — під шапкою: підтягуємо стрічку, тоді довге натискання вибирає все між ними
            rule.waitText("Усе отримав").performTouchInput { swipeDown(startY = 0f, endY = 500f, durationMillis = 400) }
            rule.waitForIdle()
            rule.waitText("Оце вам документи").performTouchInput { longClick() }
            rule.waitDesc(L("Зберегти в папку")).performClick()
            // «Завантаження/Dvoie/<назва>»: назву можна змінити, удруге з тією ж — «(2)»; зверху підказка «Відкрити»
            val name = "Журні ${System.currentTimeMillis()}"
            rule.onNode(hasSetTextAction() and hasText(ua.dvoie.chat.media.ChatExport.defaultName(null).takeLast(10), substring = true)).performTextReplacement(name)
            rule.tapStill { rule.waitText(L("Чат і файли")) }   // аркуш ще їде вгору за клавіатурою
            rule.waitText(L("Відкрити чат"))
            rule.waitText(L("Відкрити папку"))
            @Suppress("DEPRECATION")
            val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "Dvoie/$name")
            try {
                val html = java.io.File(dir, L("Чат") + ".html").readText()
                assertTrue(html.contains("Оце вам документи") && html.contains("Усе отримав"))
                val names = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.toList()
                assertEquals(names.toString(), 4, names.size)
                assertTrue(names.toString(), names.any { it.startsWith(L("Фото") + "/") } && names.any { it == L("Файли") + "/Договір.pdf" } && names.any { it.startsWith(L("Кружечки") + "/") })
                assertEquals("$name (2)", ua.dvoie.chat.media.FolderSink(InstrumentationRegistry.getInstrumentation().targetContext, name).name)
            } finally { dir.deleteRecursively(); ua.dvoie.chat.ui.SavedHint.state.value = null }   // картка «Збережено» накрила б фото в наступному тесті
        }
    }

    /** Фото поспіль — один альбом; у виділенні кожне вибирається окремо, кружечок збоку — увесь альбом. */
    @Test fun photoAlbum() {
        J.launchFake("albumtest" to "1").use {
            rule.openOksana()
            rule.waitDesc(L("Фото {0} з {1}", 1, 5))
            // подвійний дотик — вибрана реакція саме на це фото, і воно не відкривається
            val love = ua.dvoie.chat.ui.Prefs.doubleTap.value
            assertTrue(rule.onAllNodesWithText(love).fetchSemanticsNodes().isEmpty())
            rule.waitDesc(L("Фото {0} з {1}", 2, 3)).performTouchInput { doubleClick() }
            rule.waitText(love)
            rule.waitForIdle()
            rule.waitDesc(L("Фото {0} з {1}", 2, 3)).performTouchInput { longClick() }
            rule.waitText("1")
            rule.waitDesc(L("Фото {0} з {1}", 1, 3)).performClick()
            rule.waitText("2")
            // довге натискання на альбомі вище — усе між ними
            rule.waitDesc(L("Фото {0} з {1}", 4, 5)).performTouchInput { longClick() }
            rule.waitText("4")
        }
    }

    /** Меню альбому зберігає всі фото, а не одне (власник, 31.12); з меню одного фото можна й лише його. */
    @Test fun albumSavesWhole() {
        val cr = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val col = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        fun mine(): Set<Long> = cr.query(col, arrayOf("_id"), "_display_name LIKE 'Dvoie_%'", null, null)!!.use { q -> buildSet { while (q.moveToNext()) add(q.getLong(0)) } }
        val before = mine()
        try {
            J.launchFake("albumtest" to "1").use {
                rule.openOksana()
                rule.waitDesc(L("Фото {0} з {1}", 1, 5))
                fun menu() = rule.onNode(androidx.compose.ui.test.hasTestTag("msg:ALB0")).performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 12f, height / 2f)) }
                menu(); rule.waitText(L("Зберегти весь альбом · {0}", 5)); J.shot("album_menu")
                rule.waitText(L("Зберегти весь альбом · {0}", 5)).performClick()
                rule.waitUntil("збережено не всі п'ять: ${mine().size - before.size}", 15_000) { (mine() - before).size == 5 }
                menu(); rule.waitText(L("Зберегти лише це")).performScrollTo().performClick()
                rule.waitUntil("одне фото не збереглося", 15_000) { (mine() - before).size == 6 }
            }
        } finally { (mine() - before).forEach { cr.delete(android.content.ContentUris.withAppendedId(col, it), null, null) } }
    }

    private fun put(vararg m: ua.dvoie.chat.data.Msg) = kotlinx.coroutines.runBlocking { m.forEach { if (ua.dvoie.chat.data.Repo.dao.insert(it) == -1L) ua.dvoie.chat.data.Repo.dao.update(it) } }

    /** Довгий дотик по чату в списку: підглядання (нічого не позначає прочитаним) і меню; закріпити й відкріпити. */
    @Test fun chatPeek() {
        val dao = ua.dvoie.chat.data.Repo.dao
        put(ua.dvoie.chat.data.Msg("PEEK1", "a_b", false, "text", "Підглянь мене", System.currentTimeMillis(), 1))
        try {
            J.launchFake().use {
                rule.waitText("Оксана").performTouchInput { longClick() }
                rule.waitText(t("Перегляд без позначки «прочитано»"))
                J.shot("chat_peek")
                assertTrue("підглядання позначило прочитаним", !kotlinx.coroutines.runBlocking { dao.msg("PEEK1")!!.seen })
                rule.waitText(t("Закріпити чат")).performClick()
                rule.waitDesc(t("Закріплений чат"))
                assertTrue("a_b" in ua.dvoie.chat.ui.Prefs.chatPins)
                rule.waitText("Оксана").performTouchInput { longClick() }
                rule.waitText(t("Відкріпити чат")).performClick()
                rule.waitUntil(J.WAIT) { "a_b" !in ua.dvoie.chat.ui.Prefs.chatPins }
            }
        } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { ua.dvoie.chat.ui.Prefs.setChatPin("a_b", false) }; kotlinx.coroutines.runBlocking { dao.update(dao.msg("PEEK1")!!.copy(deleted = true)) } }
    }

    /** «Непрослухані»: у шторці — кнопка з числом; список; вибір і «Показати в чаті»; «Позначити всі» спорожнює. */
    @Test fun unheard() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis()
        val wave = ua.dvoie.chat.ui.encodeWaveform(List(48) { 0.4f })
        kotlinx.coroutines.runBlocking { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { dao.markPlayed(it.id) } }
        put(ua.dvoie.chat.data.Msg("UNH1", "a_b", false, "voice", null, now - 2_000, 1, seen = true, durationMs = 4_000, waveform = wave),
            ua.dvoie.chat.data.Msg("UNH2", "a_b", false, "voice", null, now - 1_000, 1, seen = true, durationMs = 7_000, waveform = wave))
        try {
            J.launchFake().use {
                rule.openOksana()
                rule.waitDesc(t("Розгорнути")).performClick()
                rule.waitDesc(t("Усі функції чату")).performClick()
                rule.waitText(t("Не слухали"))
                J.shot("panel_unheard")
                rule.waitText(t("Не слухали")).performClick()
                rule.waitText("0:07").performTouchInput { longClick() }
                rule.waitDesc(t("Показати в чаті"))
                J.shot("unheard")
                rule.waitDesc(t("Скасувати")).performClick()
                rule.waitDesc(t("Позначити всі прослуханими")).performClick()
                rule.waitUntil(J.WAIT) { kotlinx.coroutines.runBlocking { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).isEmpty() } }
            }
        } finally { kotlinx.coroutines.runBlocking { listOf("UNH1", "UNH2").forEach { dao.update(dao.msg(it)!!.copy(deleted = true, ts = 1)) } } }
    }

    /** Нагадування: «Слухати» грає просто в шторці підряд — і з різних чатів; саме нагадування зникає. */
    @Test fun unheardReminder() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        val ap = ua.dvoie.chat.media.AudioPlayer
        kotlinx.coroutines.runBlocking { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { dao.markPlayed(it.id) } }
        try {
            J.launchFake().use {
                rule.waitText("Оксана")
                val other = kotlinx.coroutines.runBlocking { dao.chatRows().first().map { it.chat }.first { it.chatId != "a_b" && !it.isGroup } }
                put(ua.dvoie.chat.data.Msg("UR1", "a_b", false, "voice", null, now - 1_000, 1, seen = true, durationMs = 1_500, localPath = wav("ur1.wav", 1_500)),
                    ua.dvoie.chat.data.Msg("UR2", other.chatId, false, "voice", null, now - 9_000, 1, seen = true, durationMs = 20_000, localPath = wav("ur2.wav", 20_000)))
                kotlinx.coroutines.runBlocking { ua.dvoie.chat.ui.Unheard.remind(ctx, force = true) }
                fun remind() = nm.activeNotifications.firstOrNull { it.notification.channelId == "unheard_v1" }
                rule.waitUntil("немає нагадування", J.WAIT) { remind() != null }
                remind()!!.notification.actions.first { it.title == t("Слухати") }.actionIntent.send()
                rule.waitUntil("не грає", J.WAIT) { ap.state.value.let { s -> s.id == "UR1" && s.playing } }
                rule.waitUntil("другий чат не грає", J.WAIT) { ap.state.value.let { s -> s.id == "UR2" && s.playing && s.title == other.peerName } }
                assertTrue("нагадування лишилось", remind() == null)
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { ap.stop() }
            kotlinx.coroutines.runBlocking { listOf("UR1", "UR2").forEach { id -> dao.msg(id)?.let { dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }

    /** Ще не завантажене в «Непрослуханих»: дотик чекає на файл і вмикає сам, у чат не перекидає; рядок бачить, що файл уже є. */
    @Test fun unheardWaits() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis(); val ap = ua.dvoie.chat.media.AudioPlayer; val q = ua.dvoie.chat.media.ListenQueue
        fun net(on: Boolean) = listOf("wifi", "data").forEach { J.sh("svc $it ${if (on) "enable" else "disable"}") }
        kotlinx.coroutines.runBlocking { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { dao.markPlayed(it.id) } }
        net(false)   // без мережі завантаження чекає, а не падає одразу
        try {
            J.launchFake("start" to "unheard").use {
                put(ua.dvoie.chat.data.Msg("UW1", "a_b", false, "voice", null, now - 1_000, 1, seen = true, durationMs = 8_000, dl = 1, remotePath = "none/x", mediaKey = "AAAA"))
                rule.waitText("0:08").performClick()
                rule.waitUntil("не чекає", J.WAIT) { q.waiting == "UW1" }; J.shot("unheard_wait")
                put(kotlinx.coroutines.runBlocking { dao.msg("UW1")!! }.copy(localPath = wav("uw1.wav", 8_000), dl = 0))
                rule.waitUntil("не ввімкнулось саме", J.WAIT) { ap.state.value.let { s -> s.id == "UW1" && s.playing } }
                rule.waitText(t("Пауза")).performClick()
                rule.waitUntil("пауза", J.WAIT) { ap.state.value.let { s -> s.id == "UW1" && !s.playing } }
            }
        } finally {
            net(true)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { ap.stop() }
            kotlinx.coroutines.runBlocking { dao.msg("UW1")?.let { dao.update(it.copy(deleted = true, ts = 1)) } }
        }
    }

    /** Справжній звук потрібної довжини. */
    private fun wav(name: String, ms: Int) = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, name).apply {
        val n = 8 * ms * 2; val b = java.nio.ByteBuffer.allocate(44 + n).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n)
        repeat(n / 2) { b.putShort((kotlin.math.sin(it * 0.3) * 6000).toInt().toShort()) }
        writeBytes(b.array())
    }.path

    /** Справді слухаємо зі списку: «Слухати все» грає голосове, минає недоступне, далі сам вмикає кружечок; пауза; дотик по рядку — саме він; «Відповісти» веде в чат. */
    @Test fun unheardPlays() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis()
        val ap = ua.dvoie.chat.media.AudioPlayer; val rp = ua.dvoie.chat.media.RoundPlayer
        fun played(id: String) = kotlinx.coroutines.runBlocking { dao.msg(id)!!.played }
        val wave = ua.dvoie.chat.ui.encodeWaveform(List(48) { 0.2f + (it % 7) / 9f })
        kotlinx.coroutines.runBlocking { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { dao.markPlayed(it.id) } }
        try {
            J.launchFake("roundtest" to true, "start" to "unheard/a_b").use {
                rule.waitUntil("немає тестового кружечка", 30_000) { kotlinx.coroutines.runBlocking { dao.msg("RT1") != null && dao.msg("RT2") != null } }
                val clip = kotlinx.coroutines.runBlocking { dao.markPlayed("RT1"); dao.markPlayed("RT2"); dao.msg("RT1")!! }
                put(ua.dvoie.chat.data.Msg("UP1", "a_b", false, "voice", null, now - 5_000, 1, seen = true, durationMs = 2_500, waveform = wave, localPath = wav("up1.wav", 2_500)),
                    ua.dvoie.chat.data.Msg("UP2", "a_b", false, "voice", null, now - 4_000, 1, seen = true, durationMs = 9_000, waveform = wave),
                    // пів хвилини, а не 6 с: натиск у тесті чекає, доки екран затихне, і на забитому комп'ютері короткий кружечок встигав дограти раніше (25.12.2026)
                    clip.copy(id = "UP3", ts = now - 3_000, played = false, durationMs = 30_000, localPath = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "up3.mp4").also { f -> InstrumentationRegistry.getInstrumentation().targetContext.assets.open("round_long.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } }.path),
                    ua.dvoie.chat.data.Msg("UP4", "a_b", false, "voice", null, now - 2_000, 1, seen = true, durationMs = 65_000, waveform = wave, localPath = wav("up4.wav", 65_000)))
                rule.waitText(t("Слухати все")); J.shot("unheard_list")
                rule.waitText(t("Слухати все")).performClick()
                rule.waitUntil("голосове не грає", J.WAIT) { ap.state.value.let { s -> s.id == "UP1" && s.playing && s.posMs > 0 } }
                J.shot("unheard_voice")
                rule.waitUntil("кружечок не ввімкнувся сам", J.WAIT) { rp.state.value.let { s -> s.id == "UP3" && s.posMs > 300 } }
                rule.whileMoving { rule.waitText(t("Пауза")).performClick() }   // одразу: кружечок — 6 с, а знімок і база на забитому комп'ютері з'їдали їх усі (25.12.2026)
                rule.waitUntil("пауза", J.WAIT) { rp.state.value.let { s -> s.id == "UP3" && !s.playing } }
                assertTrue(played("UP1") && !played("UP2")); J.shot("unheard_round")
                rule.waitText("1:05 · ").performClick()   // саме рядок: у підсумку на великій кнопці теж буває «1:05», коли вже відомо, що файла UP2 немає (29.12.2026)
                rule.waitUntil("дотик по рядку не грає", J.WAIT) { ap.state.value.let { s -> s.id == "UP4" && s.playing } && rp.state.value.id == null }
                rule.waitUntil("не прослухано", J.WAIT) { played("UP4") }
                J.shot("unheard_tap")
                rule.waitDesc(t("Відповісти")).performClick()
                rule.waitDesc(t("Розгорнути")); J.shot("unheard_reply")
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { ap.stop(); rp.stop() }
            kotlinx.coroutines.runBlocking { listOf("UP1", "UP2", "UP3", "UP4").forEach { id -> dao.msg(id)?.let { dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }

    /** «Показати в чаті» з «Непрослуханих»: далеке повідомлення в чаті з непрочитаним — одразу на екрані, з сусідами; реакція зі списку. */
    @Test fun unheardJump() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis(); val k = "UJ$now"; val rp = ua.dvoie.chat.media.RoundPlayer
        fun <T> db(f: suspend () -> T): T = kotlinx.coroutines.runBlocking { f() }
        db { dao.unheardList(ua.dvoie.chat.ui.Unheard.videoSince).forEach { dao.markPlayed(it.id) } }
        val texts = (0 until 160).map { ua.dvoie.chat.data.Msg("$k-$it", "a_b", it % 3 == 0, "text", "Рядок №$it.", now - (200 - it) * 600_000L, if (it % 3 == 0) 3 else 1, seen = it < 154) }
        try {
            J.launchFake("roundtest" to true, "start" to "unheard/a_b").use {
                rule.waitUntil("немає тестового кружечка", 30_000) { db { dao.msg("RT1") != null && dao.msg("RT2") != null } }
                val clip = db { dao.markPlayed("RT1"); dao.markPlayed("RT2"); dao.msg("RT1")!! }
                put(*texts.toTypedArray())
                // цільовий кружечок і ще один далі: сам він тепер не вмикається й екрана за собою не тягне
                put(clip.copy(id = "$k-R", fromMe = false, ts = texts[60].ts + 60_000, played = false, seen = true), clip.copy(id = "$k-N", fromMe = false, ts = texts[90].ts + 60_000, played = true, seen = true))
                rule.waitDesc(t("Дивитися")).performClick()
                rule.waitUntil("не грає", J.WAIT) { rp.state.value.id == "$k-R" }
                InstrumentationRegistry.getInstrumentation().runOnMainSync { rp.pause() }   // поки грає, Compose не «спочиває», і на телефоні в хмарі тест бачив рядок уже після кінця кружечка (31.12.2026)
                rule.waitText("👍").performClick()
                rule.waitUntil("реакція", J.WAIT) { db { dao.msg("$k-R")!!.reactionMine } == "👍" }
                J.shot("unheard_react"); InstrumentationRegistry.getInstrumentation().runOnMainSync { if (!rp.state.value.playing) rp.toggle() }
                rule.waitDesc(t("Показати в чаті")).performClick()
                val t0 = System.currentTimeMillis()
                while (ua.dvoie.chat.ui.ChatJump.id("a_b") != null && System.currentTimeMillis() - t0 < J.WAIT) Thread.sleep(20)
                val ms = System.currentTimeMillis() - t0
                fun seen(s: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(s, substring = true)).fetchSemanticsNodes().any { n -> n.boundsInWindow.let { it.height > 0 && it.top >= 0 } }
                rule.waitUntil("не там", J.WAIT) { seen("№60.") && seen("№61.") }
                android.util.Log.i("DvoieJump", "перехід $ms мс"); J.shot("unheard_jump")
                rule.waitUntil("кружечок не дограв", 30_000) { rp.state.value.id != "$k-R" }
                Thread.sleep(1_500)
                assertTrue("увімкнувся наступний", rp.state.value.id == null)
                assertTrue("поїхало далі", seen("№60.") && seen("№61.")); J.shot("unheard_jump2")
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { rp.stop() }
            db { (listOf("$k-R", "$k-N") + texts.map { it.id }).forEach { id -> dao.msg(id)?.let { dao.update(it.copy(deleted = true, ts = 1)) } } }
        }
    }

    /** Медіа в профілі: довгий дотик вибирає, наступний додає, «Показати в чаті» веде до повідомлення. */
    @Test fun profilePick() {
        J.launchFake("albumtest" to "1", "start" to "peer/a_b").use {
            rule.waitUntil("немає медіа", J.WAIT) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("media")).fetchSemanticsNodes().size >= 2 }
            val pics = rule.onAllNodes(androidx.compose.ui.test.hasTestTag("media"))
            pics[0].performScrollTo().performTouchInput { longClick() }
            rule.waitDesc(t("Показати в чаті"))
            pics[1].performClick()
            rule.waitUntil(J.WAIT) { !rule.hasDesc(t("Показати в чаті")) }   // кілька — перейти нема куди
            rule.waitDesc(t("Переслати")); J.shot("profile_pick")
            pics[1].performClick()
            rule.waitDesc(t("Показати в чаті")).performClick()
            rule.waitDesc(t("Розгорнути"))
        }
    }

    /** Кружечок і голосове, які ще завантажуються: дотик не відкриває меню, а вмикає, щойно файл готовий (власник, 21.12). */
    @Test fun tapWhileLoading() {
        val dao = ua.dvoie.chat.data.Repo.dao; val soon = ua.dvoie.chat.media.PlaySoon; val round = ua.dvoie.chat.media.RoundPlayer
        J.launchFake("long" to true, "roundtest" to true).use {
            try {
                fun msg(id: String) = kotlinx.coroutines.runBlocking { dao.msg(id) }
                rule.waitUntil("немає тестових кружечків", 20_000) { msg("RT1")?.localPath != null }
                val src = msg("RT1")!!
                put(src.copy(id = "SOON1", ts = System.currentTimeMillis() + 5, localPath = null, dl = 2, remotePath = "none/x", mediaKey = "AAAA", played = false))
                rule.openOksana()
                rule.waitUntil("кружечка немає на екрані", J.WAIT) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag("msg:SOON1")).fetchSemanticsNodes().isNotEmpty() }
                rule.onNode(androidx.compose.ui.test.hasContentDescription(t("Кружечок")) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("msg:SOON1"))).performClick()
                // завантаження з неіснуючої адреси може встигнути впасти — дивимось на намір, а не на підпис
                rule.waitUntil("дотик не запам'ятався", J.WAIT) { soon.wanted == "SOON1" }; J.shot("round_soon")
                assertTrue("відкрилось меню", rule.onAllNodesWithText(t("Відповісти")).fetchSemanticsNodes().isEmpty())
                put(msg("SOON1")!!.copy(localPath = src.localPath, dl = 0))
                rule.waitUntil("не ввімкнулось саме", J.WAIT) { round.state.value.let { it.id == "SOON1" && it.playing } }
                rule.waitUntil("не позначено переглянутим", J.WAIT) { msg("SOON1")!!.played }
            } finally {
                InstrumentationRegistry.getInstrumentation().runOnMainSync { round.stop() }
                kotlinx.coroutines.runBlocking { dao.msg("SOON1")?.let { dao.update(it.copy(deleted = true)) } }
            }
        }
    }

    /** Кубик показує те саме, що задає номер повідомлення; галочки кажуть справжній стан. */
    @Test fun diceAndTicks() {
        val dao = ua.dvoie.chat.data.Repo.dao; val now = System.currentTimeMillis()
        fun own(s: Int) = ua.dvoie.chat.data.Msg("TICK1", "a_b", true, "text", "Галочки", now + 2, s)
        put(ua.dvoie.chat.data.Msg("DICE1", "a_b", false, "text", "🎲", now, 1, seen = true), ua.dvoie.chat.data.Msg("COIN1", "a_b", false, "text", "🪙", now + 1, 1, seen = true), own(1))
        try {
            J.launchFake().use {
                rule.openOksana()
                val say = L("Кубик: {0}", ua.dvoie.chat.ui.chance("DICE1", 6) + 1)
                rule.waitDesc(say).performClick(); Thread.sleep(1300); rule.waitDesc(say)
                J.shot("dice")
                rule.waitDesc(t("Надіслано")); put(own(2)); rule.waitDesc(t("Доставлено")); put(own(3)); rule.waitDesc(t("Уже прочитано"))
            }
        } finally { kotlinx.coroutines.runBlocking { listOf("DICE1", "COIN1", "TICK1").forEach { dao.update(dao.msg(it)!!.copy(deleted = true)) } } }
    }

    /** Дотик — меню; ➕ — суцільний список смайликів, значок типу йде за гортанням і переносить до свого типу; вибране стає в кінець смужки. */
    @Test fun tapMenuAndReactions() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).edit().remove("quickReactions").remove("recentReactions").commit()
        J.launchFake("exporttest" to "1").use {
            rule.openOksana()
            rule.waitText("Усе отримав").performClick()
            rule.waitText(L("Відповісти"))
            rule.waitDesc(L("Усі емодзі")).performClick()
            rule.waitDesc(L("Прапори"))
            assertTrue("решту меню сховано", rule.onAllNodesWithText(L("Відповісти")).fetchSemanticsNodes().isEmpty())
            rule.waitText("😀")
            rule.waitDesc(L("Їжа й напої")).performClick()
            rule.waitText("🍇")
            assertTrue(selectedTab(L("Їжа й напої")))
            rule.onNode(androidx.compose.ui.test.hasScrollToIndexAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("🍇"))).performTouchInput { swipeDown() }
            rule.waitForIdle()
            assertTrue("гортання перемкнуло тип", !selectedTab(L("Їжа й напої")))
            rule.waitDesc(L("Їжа й напої")).performClick()
            rule.waitText("🍇").performClick()
            rule.waitText("🍇")   // реакція на бульбашці
            assertEquals("🍇", ua.dvoie.chat.ui.QuickReactions.load(ctx).order.last())
            // подвійний дотик — вибрана реакція
            ctx.mainExecutor.execute { ua.dvoie.chat.ui.Prefs.setDoubleTap("🔥") }
            rule.waitForIdle()
            rule.waitText("Усе отримав").performTouchInput { doubleClick() }
            rule.waitText("🔥")
            ctx.mainExecutor.execute { ua.dvoie.chat.ui.Prefs.setDoubleTap("❤️") }
        }
    }

    private fun selectedTab(name: String) = rule.onAllNodes(androidx.compose.ui.test.isSelected() and androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasContentDescription(name)), useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    /** Нуль байтів не є записом. Звичайні порожні документи можна передавати. */
    @Test fun emptyVoiceAttachment() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = java.io.File.createTempFile("empty-voice", ".m4a", ctx.cacheDir)
        try {
            val voice = ua.dvoie.chat.data.Msg("test", "a_b", true, "voice", null, 1L, 3, localPath = file.path)
            assertFalse(ua.dvoie.chat.media.ShareOut.canShare(voice))
            assertTrue(ua.dvoie.chat.media.ShareOut.collect(ctx, null, listOf(voice)).isEmpty())
            assertTrue(ua.dvoie.chat.media.ShareOut.canShare(voice.copy(type = "file")))
            file.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(ua.dvoie.chat.media.ShareOut.canShare(voice))
        } finally {
            file.delete()
        }
    }

    /** «Поділитися»: файли — як є, тексти всіх вибраних — одним .txt; усе читається ззовні за виданим посиланням. */
    @Test fun shareOut() = kotlinx.coroutines.runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        J.launchFake("exporttest" to "1").use {
            rule.openOksana()
            rule.waitText("Усе отримав")
            val id = ua.dvoie.chat.data.Repo.dao.chats().first { it.peerName.startsWith("Оксана") }.chatId
            val msgs = ua.dvoie.chat.data.Repo.dao.messages(id).first().filter { ua.dvoie.chat.media.ShareOut.canShare(it) }.sortedBy { it.ts }
            val items = ua.dvoie.chat.media.ShareOut.collect(ctx, null, msgs)
            assertEquals(1, items.count { it.mime == "text/plain" && it.name.endsWith(".txt") })
            assertTrue(items.map { it.name }.toString(), items.any { it.name == "Договір.pdf" } && items.any { it.mime.startsWith("image/") })
            items.forEach { i ->
                assertTrue(i.name, ctx.contentResolver.openInputStream(i.uri)!!.use { it.read() } >= 0)
                val shown = ctx.contentResolver.query(i.uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)!!.use { it.moveToFirst(); it.getString(0) }
                assertEquals(i.name, shown)
            }
            val txt = ctx.contentResolver.openInputStream(items.last().uri)!!.use { it.readBytes().decodeToString() }
            assertTrue(txt, txt.contains("Усе отримав") && txt.contains("Оце вам документи"))
        }
    }
}
