package ua.dvoie.chat.journeys

import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import ua.dvoie.chat.DebugDrawerActivity
import ua.dvoie.chat.L

/**
 * Спільне для журні-тестів (docs/TESTING.md → «QA»). Тексти шукаємо через L(), тож тести не залежать від мови емулятора.
 * Дані — тестові (`fake`, як для знімків): чат «Оксана» з кількома повідомленнями, у справжніх екранах застосунку (`real`).
 */
object J {
    const val WAIT = 10_000L

    /**
     * Головний потік завмер на 10 с — у журнал (мітка HANG; phone.sh показує) його стек тричі, стани Compose, що міняються найчастіше, і хто їх пише.
     * Під тестом система за 60 с убиває застосунок і сама нічого не записує: 30.12.2026 так обірвався прогін на PeopleTest#previewCancelled, і шукати було ніде.
     */
    private val hangs by lazy {
        val main = android.os.Looper.getMainLooper(); val h = android.os.Handler(main); val beat = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.uptimeMillis())
        val busy = java.util.concurrent.ConcurrentHashMap<Int, Pair<java.lang.ref.WeakReference<Any>, java.util.concurrent.atomic.AtomicInteger>>(); val who = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val looking = java.util.concurrent.atomic.AtomicBoolean()
        androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { ch, _ -> if (looking.get()) ch.forEach { x -> busy.getOrPut(System.identityHashCode(x)) { java.lang.ref.WeakReference(x) to java.util.concurrent.atomic.AtomicInteger() }.second.incrementAndGet() } }
        androidx.compose.runtime.snapshots.Snapshot.registerGlobalWriteObserver { if (looking.get()) who.merge(Throwable().stackTrace.filter { e -> e.className.startsWith("ua.dvoie") && ".journeys." !in e.className || e.className.startsWith("androidx.compose.") && ".runtime." !in e.className }.take(5).joinToString(" < ") { e -> "${e.className.substringAfterLast('.')}.${e.methodName}:${e.lineNumber}" }, 1, Int::plus) }
        kotlin.concurrent.thread(isDaemon = true, name = "hang-watch") {
            var told = 0L; fun say(x: String) = android.util.Log.e("HANG", x.take(900))
            // Головний потік здебільшого чекає на той, що малює. Рахує той (R, час процесора росте) чи жде відеокарту емулятора (виклик 16 = ioctl до /dev/goldfish_pipe), знає лише ядро
            fun drawing() = java.io.File("/proc/self/task").listFiles().orEmpty().forEach { t -> runCatching {
                fun f(n: String) = runCatching { java.io.File(t, n).readText().trim() }.getOrDefault("?")
                val name = f("comm"); if (name != "RenderThread" && !name.startsWith("hwuiTask")) return@forEach
                val s = f("stat").substringAfterLast(") ").split(' '); val call = f("syscall").split(' '); val fd = call.getOrNull(1)?.removePrefix("0x")?.toIntOrNull(16)
                say("стан потоку $name: ${s[0]}, процесор ${(s[11].toLong() + s[12].toLong()) * 10} мс, у ядрі ${f("wchan")}, виклик ${call[0]} ${if (call[0] in setOf("0", "1", "16")) runCatching { android.system.Os.readlink("/proc/self/fd/$fd") }.getOrDefault("$fd") else ""}")
            } }
            while (true) {
                h.post { beat.set(android.os.SystemClock.uptimeMillis()) }; Thread.sleep(2_000)
                val last = beat.get(); val stuck = android.os.SystemClock.uptimeMillis() - last; if (stuck <= 10_000 || last == told) continue
                told = last; busy.clear(); who.clear(); looking.set(true)
                repeat(3) { n -> say("завмер $stuck мс, зріз ${n + 1}"); main.thread.stackTrace.take(70).forEach { say("  $it") }; drawing(); Thread.sleep(700) }
                looking.set(false)
                busy.values.sortedByDescending { it.second.get() }.take(12).forEach { (r, n) -> r.get()?.let { x -> say("стан ${n.get()}× ${x.javaClass.simpleName}@${System.identityHashCode(x)} = ${runCatching { (x as? androidx.compose.runtime.State<*>)?.value?.toString() }.getOrNull()?.replace('\n', ' ')?.take(200)}") } }
                who.entries.sortedByDescending { it.value }.take(12).forEach { say("запис ${it.value}× ${it.key}") }
            }
        }
    }

    /** На телефонах Firebase Test Lab анімації вимкнено, і перевірка була б неповною: вмикаємо, раз на прогін. */
    private val moving by lazy { for (k in listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale"))
        android.os.ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("settings put global $k 1")).use { it.readBytes() } }
    fun launchFake(vararg extra: Pair<String, Any>): ActivityScenario<DebugDrawerActivity> {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext; hangs; moving
        // у тестах Compose відкладене в LaunchedEffect інколи виконує потік тесту, а не головний, — і Toast там падав би («Can't toast on a thread…», 25.12.2026)
        if (android.os.Looper.myLooper() == null) android.os.Looper.prepare()
        val i = Intent(ctx, DebugDrawerActivity::class.java)
            .putExtra("fake", true).putExtra("real", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // «Миттєві сповіщення» вискакує за півтори секунди після найпершого запуску й накриває те, у що тест цілить (25.12.2026). Хто перевіряє саме вікно, каже "askbattery"
        ctx.getSharedPreferences("app", 0).edit().apply { if (extra.any { it.first == "askbattery" }) remove("battery_at").remove("battery_times").remove("battery_asked") else putLong("battery_at", System.currentTimeMillis()) }.commit()
        // кружечки попереднього тесту грають у чаті без упину, і час Compose ледве йде: дотик не встигав стати дотиком (відео з хмари, 31.12.2026; справжній палець — RoundScrollTest)
        if (extra.none { it.first == "roundtest" }) runCatching { ua.dvoie.chat.data.Repo.db.openHelper.writableDatabase.execSQL("DELETE FROM messages WHERE id IN ('RT1','RT2')") }
        // набране попереднім тестом чекало б у полі: екран, закриваючись, записує чернетку (01.01.2027)
        runCatching { ua.dvoie.chat.data.Repo.db.openHelper.writableDatabase.execSQL("UPDATE chats SET draft = NULL") }
        // число — числом: "2" рядком екран не читав, і «світла тема» в тестах була темою емулятора (31.12.2026)
        extra.forEach { (k, v) -> when (v) { is Boolean -> i.putExtra(k, v); is Int -> i.putExtra(k, v); else -> i.putExtra(k, v.toString()) } }
        clean()
        return ActivityScenario.launch(i)
    }

    /**
     * Прибрати шторку системи й свої сповіщення: вони забирають дотики на себе. 31.12.2026 «ворожі повідомлення» потягли сповіщення, що вискочило, — розгорнулась шторка,
     * і три наступні тести торкались її плиток замість чату, а сам тест гортав шторку, а не чат.
     */
    fun clean() { InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.app.NotificationManager::class.java)?.cancelAll(); sh("cmd statusbar collapse") }

    /** Команда оболонки, і саме до кінця: з `.close()` тест ішов далі, а система її ще не виконала (25.12.2026: дозвіл на віджет прийшов через 0,9 с). */
    /** Дозвіл застосунку: `grantRuntimePermission` є лише з Android 9, тож на Android 8 — командою. */
    fun grant(vararg what: String) { val i = InstrumentationRegistry.getInstrumentation(); val p = i.targetContext.packageName; what.forEach { if (android.os.Build.VERSION.SDK_INT >= 28) i.uiAutomation.grantRuntimePermission(p, it) else sh("pm grant $p $it") } }

    /**
     * Палець на екрані: DOWN, MOVE, UP і CANCEL («систему забрала дотик»). Команди `input motionevent` в Android 8 немає, а CANCEL у ній — лише з Android 11,
     * тож на старших шлемо подію самі. Доти на Android 8 тест перемотування падав, а запис голосового там і на Android 10 не перевірявся зовсім (31.12.2026).
     */
    fun finger(what: String, x: Int, y: Int) {
        if (android.os.Build.VERSION.SDK_INT >= 30) { sh("input motionevent $what $x $y"); return }
        val now = android.os.SystemClock.uptimeMillis(); if (what == "DOWN") pressed = now
        val act = when (what) { "DOWN" -> android.view.MotionEvent.ACTION_DOWN; "MOVE" -> android.view.MotionEvent.ACTION_MOVE; "UP" -> android.view.MotionEvent.ACTION_UP; else -> android.view.MotionEvent.ACTION_CANCEL }
        val e = android.view.MotionEvent.obtain(pressed, now, act, x.toFloat(), y.toFloat(), 0); e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(e, true); e.recycle()
    }
    private var pressed = 0L

    fun sh(cmd: String) { InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }

    /** Шрифт і щільність усього телефона, як у його налаштуваннях: нижні панелі й діалоги живуть в окремих вікнах, і LocalDensity тесту до них не доходить —
     *  «великим шрифтом» їх не відкривав жоден тест (25.12.2026). Ставити до запуску екрана, наприкінці — без нічого. */
    fun screen(font: Float = 1f, dpi: Int = 0) { sh("settings put system font_scale $font"); sh(if (dpi == 0) "wm density reset" else "wm density $dpi"); Thread.sleep(700) }

    /** Мова застосунку на час тесту: емулятор англійський, а люди здебільшого читають українською, і слова там довші. "" — як у системі. */
    fun lang(code: String) { val c = InstrumentationRegistry.getInstrumentation().targetContext; c.getSharedPreferences("i18n", 0).edit().putString("lang", code).commit(); ua.dvoie.chat.I18n.init(c) }

    /** Поки на екрані щось рухається без кінця (кільце рації дихає, грає кружечок), «спокою» немає: тест стояв до хвилини, рація тим часом сама
     *  закінчувала розмову, а кліп догравав (хмара, 31.12.2026: два тести). Тут час екрана веде сам тест — по кадру в waitText і waitDesc. */
    fun <R> ComposeTestRule.whileMoving(f: () -> R): R { mainClock.autoAdvance = false; try { return f() } finally { mainClock.autoAdvance = true } }
    private fun ComposeTestRule.step() { if (!mainClock.autoAdvance) mainClock.advanceTimeByFrame() }

    /** Дочекатися тексту (підрядок) на екрані й повернути перший такий вузол. */
    fun ComposeTestRule.waitText(s: String, timeout: Long = WAIT): SemanticsNodeInteraction {
        waitUntil(timeout) { step(); onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodesWithText(s, substring = true)[0]
    }

    /** Дочекатися значка/кнопки з підписом (contentDescription). */
    fun ComposeTestRule.waitDesc(s: String, timeout: Long = WAIT): SemanticsNodeInteraction {
        waitUntil(timeout) { step(); onAllNodesWithContentDescription(s).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodesWithContentDescription(s)[0]
    }

    fun ComposeTestRule.hasDesc(s: String) = onAllNodesWithContentDescription(s).fetchSemanticsNodes().isNotEmpty()

    fun t(uk: String) = L(uk)

    /** Відкрити чат «Оксана» й дочекатися, доки список зник: у його рядку той самий текст, що в останньому повідомленні, і на швидкому
     *  телефоні дотик діставався рядкові (хмара, 31.12.2026: три тести). guard:test-list */
    fun ComposeTestRule.openOksana() {
        waitText("Оксана").performClick()
        waitUntil(WAIT) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() && onAllNodesWithText("Я спекла пиріг", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    /** Натиснути, коли вже стоїть на місці: після набору клавіатура підкидає поле (на Android 8 — стрибком), і дотик влучав туди, де кнопка щойно була (25.12.2026). */
    fun ComposeTestRule.tapStill(desc: String) = tapStill { waitDesc(desc) }
    fun ComposeTestRule.tapStill(node: () -> SemanticsNodeInteraction) { still(node); node().performClick() }
    /** Дочекатися, доки стане на місце (клавіатура доїхала), — перед жестом, що не є простим дотиком. */
    fun ComposeTestRule.still(node: () -> SemanticsNodeInteraction) {
        fun at() = node().fetchSemanticsNode().boundsInRoot
        Thread.sleep(700); var was = at(); for (i in 1..20) { Thread.sleep(250); waitForIdle(); val now = at(); if (now == was) break; was = now }
    }

    /** Знімок екрана, щоб глянути очима: /sdcard/Android/data/ua.dvoie.chat/files/shots/<name>.png. */
    fun shot(name: String) {
        val ins = InstrumentationRegistry.getInstrumentation()
        Thread.sleep(600)   // анімація панелі
        runCatching {
            val f = java.io.File(ins.targetContext.getExternalFilesDir("shots"), "$name.png")
            f.outputStream().use { ins.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
