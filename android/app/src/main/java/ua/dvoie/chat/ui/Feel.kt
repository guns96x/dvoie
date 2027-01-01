package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.navigationBars
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.navigation.compose.composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Найвища частота екрана (90/120 Гц), поки застосунок відкритий. Сама система часто лишає 60 — «Адаптивна» частота в налаштуваннях телефона
 * піднімає її не для всіх і не для анімацій без дотику. В енергозбереженні не втручаємось.
 */
object FastScreen {
    /** Для кожного вікна застосунку — чат, дзвінок, спливна відповідь. */
    fun watch(app: android.app.Application) = app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: android.app.Activity) = on(a)   // щоразу: енергозбереження могли ввімкнути, поки нас не було
        override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
        override fun onActivityStarted(a: android.app.Activity) = Awake.shown(1)
        override fun onActivityPaused(a: android.app.Activity) {}
        override fun onActivityStopped(a: android.app.Activity) = Awake.shown(-1)
        override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
        override fun onActivityDestroyed(a: android.app.Activity) {}
    })

    fun on(a: android.app.Activity) = runCatching {
        val save = a.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode
        Awake.save.value = save
        @Suppress("DEPRECATION") val d = (if (Build.VERSION.SDK_INT >= 30) a.display else a.windowManager.defaultDisplay) ?: return@runCatching
        val now = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }
        val want = if (save || best == null || best.refreshRate <= 61f) 0 else best.modeId
        if (a.window.attributes.preferredDisplayModeId != want) a.window.attributes = a.window.attributes.apply { preferredDisplayModeId = want }
        // Android 15+: не опускати частоту анімацій заради батареї
        if (Build.VERSION.SDK_INT >= 35) a.window.isFrameRatePowerSavingsBalanced = save
    }.let { }
}

/**
 * Чи є кому дивитися: застосунок на екрані й людина торкалася його щойно. Те, що рухається саме (плями тла, беззвучні кружечки),
 * працює лише тоді, — інакше воно марно їсть батарею: раніше кружечки декодувалися навіть у згорнутому застосунку.
 */
object Awake {
    private const val FOR = 20_000L
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private val sleep = Runnable { on.value = false }
    private var windows = 0
    val on = mutableStateOf(false)
    /** Енергозбереження: саме нічого не рухається. */
    val save = mutableStateOf(false)
    /** Пишемо голосове чи кружечок: камері й мікрофону — усі сили. */
    val recording = mutableStateOf(false)

    internal var last = 0L   // тест переводить назад, щоб не чекати трьох хвилин
    /** Скільки мілісекунд до екрана не торкались. */
    val idle get() = android.os.SystemClock.uptimeMillis() - last

    fun touch() {
        if (windows <= 0) return
        on.value = true; last = android.os.SystemClock.uptimeMillis()
        h.removeCallbacks(sleep); h.postDelayed(sleep, FOR)
    }

    fun shown(d: Int) {
        windows = (windows + d).coerceAtLeast(0)
        if (windows > 0) touch() else { h.removeCallbacks(sleep); on.value = false }
    }
}

/** Дотики будь-де на екрані не дають тому, що рухається саме, заснути ([Awake]); самі дотики йдуть далі. */
fun Modifier.wakes(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press || e.type == androidx.compose.ui.input.pointer.PointerEventType.Release) Awake.touch()
        }
    }
}

/** Налаштування відчуттів: звуки, вібрація, тема. */
object Prefs {
    private lateinit var sp: android.content.SharedPreferences
    val sounds = mutableStateOf(true)
    val haptics = mutableStateOf(true)
    val theme = mutableIntStateOf(0) // 0 як у системі, 1 світла, 2 темна
    /** Економія трафіку (слабкий зв'язок): менші фото, сильніше стиснення відео й голосу, без карток посилань. */
    val lowData = mutableStateOf(false)
    /** Мобільний інтернет: більші за стільки мегабайтів файли чекають на дотик чи Wi‑Fi; 0 — качати все. */
    val bigLimit = mutableIntStateOf(20)
    /** Розмір тексту повідомлень: множник до шрифту телефона. Мамі — більший у чаті, не міняючи всього телефона. */
    val chatScale = androidx.compose.runtime.mutableFloatStateOf(1f)
    fun setChatScale(k: Float) { chatScale.floatValue = k.coerceIn(CHAT_SCALE); sp.edit().putFloat("chatScale", chatScale.floatValue).apply() }
    val CHAT_SCALE = 0.85f..1.6f
    /** Старі відео прибирати само ([ua.dvoie.chat.data.Space.auto]): старші за стільки днів; 0 — ніколи. */
    val autoClean = mutableIntStateOf(0)
    fun setAutoClean(days: Int) { autoClean.intValue = days; sp.edit().putInt("autoClean", days).apply() }
    /** «Простий вигляд» ([Simple]): великі картки людей замість списку. */
    val simple = mutableStateOf(false)
    fun setSimple(on: Boolean) { simple.value = on; val e = sp.edit().putBoolean("simple", on)
        if (on) { e.putFloat("scale_before", chatScale.floatValue).apply(); if (chatScale.floatValue < Simple.TEXT_SCALE) setChatScale(Simple.TEXT_SCALE) }
        else { e.apply(); if (chatScale.floatValue == Simple.TEXT_SCALE) setChatScale(sp.getFloat("scale_before", 1f)) } }   // розмір, який потім вибрали самі, не чіпаємо
    fun setBigLimit(mb: Int) { bigLimit.intValue = mb; sp.edit().putInt("bigLimit", mb).apply() }
    /**
     * Що видно в сповіщенні про повідомлення: 0 — ім'я й текст, 1 — лише хто написав, 2 — нічого («Нове повідомлення»).
     * -1 — людина не вибирала: з кодом на застосунок — лише ім'я (текст не світиться на екрані блокування), без коду — усе.
     */
    val notifContent = mutableIntStateOf(-1)
    fun notifLevel(): Int = if (ua.dvoie.chat.call.CallManager.sharing) 2 else notifChoice()   // показуємо екран співрозмовникові — чужі імена й листи на ньому ні до чого
    /** Те саме, але лише вибір людини — для налаштувань. */
    fun notifChoice(): Int = notifContent.intValue.takeIf { it >= 0 } ?: if (AppLock.enabled.value) 1 else 0
    /** Ім'я для сповіщення: вибрали «нічого не показувати» — без імені. Усі сповіщення беруть ім'я лише звідси (сторож `notif`). */
    fun shown(name: String): String = if (notifLevel() > 1) ua.dvoie.chat.L("Хтось із близьких") else name

    /** Яку реакцію ставить подвійний дотик по повідомленню. */
    val doubleTap = mutableStateOf("❤️")
    fun setDoubleTap(e: String) { doubleTap.value = e; sp.edit().putString("doubleTap", e).apply() }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("feel", Context.MODE_PRIVATE)
        sounds.value = sp.getBoolean("sounds", true)
        haptics.value = sp.getBoolean("haptics", true)
        theme.intValue = sp.getInt("theme", 0)
        lowData.value = sp.getBoolean("lowData", false); bigLimit.intValue = sp.getInt("bigLimit", 20); chatScale.floatValue = sp.getFloat("chatScale", 1f).coerceIn(CHAT_SCALE); simple.value = sp.getBoolean("simple", false); autoClean.intValue = sp.getInt("autoClean", 0)
        doubleTap.value = sp.getString("doubleTap", null) ?: "❤️"
        notifContent.intValue = sp.getInt("notifContent", -1)
        loadChats()
    }

    /** Беззвучні й закріплені чати — з диска наново (змінився акаунт). */
    internal fun loadChats() {
        mutes.clear(); pins.clear(); offs.clear(); offs.addAll(sp.getString("offs", "")!!.split(",").filter { it.isNotBlank() })
        sp.getString("mutes", "")!!.split(";").mapNotNull { e -> e.split("=").takeIf { it.size == 2 } }
            .forEach { (k, v) -> v.toLongOrNull()?.let { mutes[k] = it } }
        chatPins.clear(); chatPins.addAll(sp.getString("chatPins", "")!!.split(",").filter { it.isNotBlank() })
        gone.clear(); gone.addAll(sp.getString("gone", "")!!.split(",").filter { it.isNotBlank() })
        sp.getString("pins", "")!!.split(";").mapNotNull { e -> e.split("=").takeIf { it.size == 2 } }.forEach { (k, v) -> pins[k] = v }
    }

    /** Вимкнені сповіщення чатів: chatId -> до якого часу (Long.MAX_VALUE — назавжди). */
    val mutes = androidx.compose.runtime.mutableStateMapOf<String, Long>()

    fun isMuted(chatId: String) = (mutes[chatId] ?: 0L) > System.currentTimeMillis()

    /** Вимкнені чати, про які не сповіщаємо зовсім (решта вимкнених — лише без звуку). Діє, доки діє [mutes]. */
    private val offs = androidx.compose.runtime.mutableStateListOf<String>()

    /** Нічого не показувати від цього чату: ні повідомлень, ні запрошень у рацію, ні «знову на зв'язку». Дзвінки й «Потрібна допомога» доходять. */
    fun isOff(chatId: String) = chatId in offs && isMuted(chatId)

    fun setMute(chatId: String, until: Long, off: Boolean = false) {
        if (until <= 0) mutes.remove(chatId) else mutes[chatId] = until
        offs.remove(chatId); if (off && until > 0) offs.add(chatId)
        sp.edit().putString("offs", offs.joinToString(",")).apply()
        if (off && until > 0) ua.dvoie.chat.push.Notifier.hush(ua.dvoie.chat.data.Repo.app, chatId)   // те, що вже висить у шторці, теж прибираємо
        sp.edit().putString("mutes", mutes.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    /** Чати, закріплені вгорі списку (лише на цьому телефоні). */
    val chatPins = androidx.compose.runtime.mutableStateListOf<String>()
    /** Свої імена людей ([ua.dvoie.chat.data.Chat.alias]) — зашифровано: чат, який зникне разом з акаунтом, після входу знову матиме своє. */
    private fun names(): org.json.JSONObject = sp.getString("aliases", null)?.let { s -> runCatching { org.json.JSONObject(String(ua.dvoie.chat.crypto.Crypto.ksOpen(s))) }.getOrNull() } ?: org.json.JSONObject()
    fun aliasOf(chatId: String): String? = if (sp.contains("aliases")) names().optString(chatId).ifEmpty { null } else null
    fun setAlias(chatId: String, name: String?) { val j = names(); if (name == null) { if (!j.has(chatId)) return; j.remove(chatId) } else j.put(chatId, name)
        runCatching { sp.edit().putString("aliases", ua.dvoie.chat.crypto.Crypto.ksSeal(j.toString().toByteArray())).apply() } }
    /** Прибрані зі списку чати («Видалити чат»): порожній такий не показуємо, а щойно людина напише — він знову на місці. Сам запис лишається, тож нічого не загубиться. */
    val gone = androidx.compose.runtime.mutableStateListOf<String>()
    fun setGone(chatId: String, on: Boolean) { if ((chatId in gone) == on) return; if (on) gone.add(chatId) else gone.remove(chatId); sp.edit().putString("gone", gone.joinToString(",")).apply() }
    fun shown(r: ua.dvoie.chat.data.ChatRow) = r.lastTs != null || !r.chat.draft.isNullOrEmpty() || r.chat.chatId !in gone
    fun setChatPin(chatId: String, on: Boolean) {
        chatPins.remove(chatId); if (on) chatPins.add(chatId)
        sp.edit().putString("chatPins", chatPins.joinToString(",")).apply()
    }

    /** Закріплені повідомлення: chatId -> msgId. */
    val pins = androidx.compose.runtime.mutableStateMapOf<String, String>()
    /** Закріплені в чаті: кілька, від найстаршого до найновішого (як у Telegram). */
    fun pinList(chatId: String): List<String> = pins[chatId]?.split(",")?.filter { it.isNotBlank() }.orEmpty()
    fun setPinned(chatId: String, msgId: String, on: Boolean) {
        val l = pinList(chatId).filter { it != msgId } + (if (on) listOf(msgId) else emptyList())
        savePins(chatId, l)
    }
    /** Старий формат (одне закріплене): null — відкріпити все. */
    fun setPin(chatId: String, msgId: String?) = savePins(chatId, listOfNotNull(msgId))
    private fun savePins(chatId: String, l: List<String>) {
        if (l.isEmpty()) pins.remove(chatId) else pins[chatId] = l.joinToString(",")
        sp.edit().putString("pins", pins.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
    }

    fun setSounds(v: Boolean) { sounds.value = v; sp.edit().putBoolean("sounds", v).apply() }
    fun setHaptics(v: Boolean) { haptics.value = v; sp.edit().putBoolean("haptics", v).apply() }
    fun setTheme(v: Int) { theme.intValue = v; sp.edit().putInt("theme", v).apply() }
    fun setLowData(v: Boolean) { lowData.value = v; sp.edit().putBoolean("lowData", v).apply() }
    fun setNotifContent(v: Int) { notifContent.intValue = v; sp.edit().putInt("notifContent", v).apply() }
}

/**
 * Поділки на повзунку без прилипання: тік — коли дійшли до поділки чи перескочили її; на тій самій вдруге — лише відійшовши далі за [gap],
 * інакше тремтіння пальця біля неї дзижчало б.
 */
internal class Notches(private val gap: Float, private vararg val marks: Float) {
    private var at = Float.NaN; private var held: Float? = null
    /** Повзунок тепер на [v]: true — час для тіку. Перший виклик — лише початкове місце. */
    fun move(v: Float): Boolean {
        val from = at; at = v
        if (from.isNaN()) { held = marks.firstOrNull { kotlin.math.abs(it - v) <= gap }; return false }
        val hit = marks.firstOrNull { it != held && it != from && it in minOf(from, v)..maxOf(from, v) }
        if (hit != null) { held = hit.takeIf { kotlin.math.abs(it - v) <= gap }; return true }   // проскочили далеко — поділка вже вільна
        if (held?.let { kotlin.math.abs(it - v) > gap } == true) held = null
        return false
    }
}

/**
 * Тактильні відгуки. Використовуємо смислові константи Android:
 * система сама підбирає чітку коротку вібрацію під конкретний телефон і поважає налаштування користувача.
 */
object Haptic {
    private fun play(v: View, c: Int) {
        if (Prefs.haptics.value && !Quiet.active()) v.performHapticFeedback(c)
    }

    /** Легкий тік: реакція, перемикач, тап по хвилі. */
    fun tick(v: View) = play(v, HapticFeedbackConstants.CLOCK_TICK)

    /** Досягнуто порогу жесту (свайп-відповідь, фіксація запису). */
    fun threshold(v: View) = play(
        v, if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CONTEXT_CLICK
    )

    /** Успіх: надіслано. */
    fun confirm(v: View) = play(
        v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
    )

    /** Помилка або скасування. */
    fun reject(v: View) = play(
        v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
    )

    /** Дотик до віджета: екрана застосунку немає, вібруємо самі. [soft] — ледь чутно: файл, якого довго чекали, уже тут. */
    fun quick(ctx: Context, soft: Boolean = false) { if (Prefs.haptics.value && !Quiet.active()) runCatching { Buzz.vibrator(ctx).vibrate(android.os.VibrationEffect.createOneShot(if (soft) 12 else 24, if (soft) 70 else 150)) } }

    /** Довгий тап: відкрилось меню. */
    fun long(v: View) = play(v, HapticFeedbackConstants.LONG_PRESS)

    /** Початок жесту (запис голосового). */
    fun start(v: View) = play(
        v, if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.VIRTUAL_KEY
    )
}

/**
 * М'які звуки інтерфейсу. Синтезуються на льоту (без сторонніх файлів):
 * короткі, тихі, без різкої атаки, щоб не втомлювали.
 */
object SoundFx {
    @Volatile private var pool: SoundPool? = null
    private val warming = java.util.concurrent.atomic.AtomicBoolean()
    /** Тринадцять звуків розпаковує кодек — десята частина всієї роботи запуску. Тож трохи згодом, коли екран уже намальовано; пуш у фоні їх не потребує зовсім. */
    fun warm(ctx: Context, after: Long = 0L) { if (warming.compareAndSet(false, true)) ua.dvoie.chat.data.Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(after); runCatching { init(ctx.applicationContext) }.onFailure { warming.set(false); ua.dvoie.chat.data.Repo.logError("sfx", it) } } }
    private var sendId = 0
    private var recvId = 0
    private var recStartId = 0
    private var recStopId = 0
    private var lockId = 0
    private var trashId = 0
    private lateinit var am: AudioManager

    private fun init(ctx: Context) {
        am = ctx.getSystemService(AudioManager::class.java)
        val p = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        val dir = File(ctx.cacheDir, "sfx").apply { mkdirs() }
        val send = File(dir, "send_v1.wav")
        val recv = File(dir, "recv_v1.wav")
        if (!send.exists()) writeWav(send, synthSend())
        if (!recv.exists()) writeWav(recv, synthRecv())
        sendId = p.load(send.path, 1)
        recvId = p.load(recv.path, 1)
        fun gen(name: String, s: () -> ShortArray): Int { val f = File(dir, name); if (!f.exists()) writeWav(f, s()); return p.load(f.path, 1) }
        recStartId = gen("rec_start_v1.wav") { tone(660.0, 990.0, 0.07) }
        recStopId = gen("rec_stop_v1.wav") { tone(990.0, 660.0, 0.07) }
        lockId = gen("lock_v1.wav") { click() }
        trashId = gen("trash_v1.wav") { swoosh() }
        radioOnId = gen("radio_on_v1.wav") { chirp(880.0, 1320.0) }
        radioOffId = gen("radio_off_v1.wav") { chirp(1320.0, 740.0) }
        radioJoinId = gen("radio_join_v1.wav") { chirp(1047.0, 1397.0, 1760.0) }
        radioOpenId = gen("radio_open_v1.wav") { squelch(0.07, null) }
        radioOverId = gen("radio_over_v1.wav") { squelch(0.16, 1250.0) }
        radioLowId = gen("radio_low_v1.wav") { chirp(620.0, 620.0, 440.0) }
        radioCallId = p.load(ctx, ua.dvoie.chat.R.raw.radio_call, 1)
        pool = p
    }

    // ---- рація: клац «в ефірі», «прийом» наприкінці, приєднався / вийшов, малий заряд ----
    private var radioOnId = 0; private var radioOffId = 0; private var radioJoinId = 0; private var radioOpenId = 0
    private var radioOverId = 0; private var radioLowId = 0; private var radioCallId = 0
    private fun radio(id: Int, v: Float) { if (allowed()) pool?.play(id, v, v, 2, 0, 1f) }
    fun radioOn() = radio(radioOnId, 0.5f)
    fun radioOff() = radio(radioOffId, 0.5f)
    fun radioJoin() = radio(radioJoinId, 0.6f)
    fun radioOpen() = radio(radioOpenId, 0.5f)
    fun radioOver() = radio(radioOverId, 0.5f)
    fun radioLow() = radio(radioLowId, 0.6f)
    fun radioCall() = radio(radioCallId, 0.8f)

    /** Короткі тони один за одним. */
    internal fun chirp(vararg f: Double): ShortArray = f.map { tone(it, it, 0.075) }.reduce { a, b -> a + b }

    /** Шумок ефіру; [beep] — тон «прийом» після нього. */
    private fun squelch(dur: Double, beep: Double?): ShortArray {
        val r = java.util.Random(11); var lp = 0.0; val n = (RATE * 0.07).toInt()
        val hiss = ShortArray(n) { i -> lp += 0.5 * ((r.nextDouble() * 2 - 1) - lp); (lp * 0.45 * min(1.0, i / 150.0) * (1 - i / n.toDouble()) * Short.MAX_VALUE).toInt().toShort() }
        return if (beep == null) hiss else tone(beep, beep, dur - 0.07) + hiss
    }

    internal fun allowed() = Prefs.sounds.value && !Quiet.active() && ::am.isInitialized && am.ringerMode == AudioManager.RINGER_MODE_NORMAL

    private val sentBurst = Burst(0.55f, 0.24f)
    /** Альбом чи серія своїх — перший звук звичайний, далі тихіше й рідше. */
    fun send() { if (allowed()) sentBurst.next(android.os.SystemClock.uptimeMillis())?.let { pool?.play(sendId, it, it, 1, 0, 1f) } }
    fun receive() = arrived(0.6f)
    private fun arrived(v: Float) { if (allowed()) pool?.play(recvId, v, v, 1, 0, 1f) }
    private val burst = Burst()
    /** Повідомлення у відкритому чаті: серія звучить раз, а не п'ять разів поспіль (Astra, 30.12). */
    fun receiveInChat() { burst.next(android.os.SystemClock.uptimeMillis())?.let(::arrived) }
    /** Гучність наступного звуку або null — мовчимо: перше — звичайне; частіше за 0,45 с — ні; серія триває — тихше; 1,2 с тиші — знову як перше. */
    internal class Burst(private val full: Float = 0.6f, private val soft: Float = 0.32f) {
        private var came = -10_000L; private var played = -10_000L
        @Synchronized fun next(now: Long): Float? {
            val series = now - came < 1_200; came = now
            if (series && now - played < 450) return null
            played = now; return if (series) soft else full
        }
    }
    fun recStart() { if (allowed()) pool?.play(recStartId, 0.45f, 0.45f, 1, 0, 1f) }
    fun recStop() { if (allowed()) pool?.play(recStopId, 0.45f, 0.45f, 1, 0, 1f) }
    fun lock() { if (allowed()) pool?.play(lockId, 0.5f, 0.5f, 1, 0, 1f) }
    fun trash() { if (allowed()) pool?.play(trashId, 0.5f, 0.5f, 1, 0, 1f) }

    /** Короткий тон із плавною зміною частоти. */
    private fun tone(f0: Double, f1: Double, dur: Double): ShortArray {
        val n = (RATE * dur).toInt(); var ph = 0.0
        return ShortArray(n) { i ->
            val k = i / n.toDouble(); val t = i / RATE.toDouble()
            ph += 2 * PI * (f0 + (f1 - f0) * k) / RATE
            val env = min(1.0, t / 0.004) * min(1.0, (dur - t) / 0.02)
            (sin(ph) * env * 0.28 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** Подвійний клац замка. */
    private fun click(): ShortArray {
        val n = (RATE * 0.09).toInt()
        fun hit(t: Double) = if (t < 0) 0.0 else sin(2 * PI * 1800 * t) * exp(-t / 0.006)
        return ShortArray(n) { i -> val t = i / RATE.toDouble(); ((hit(t) + 0.8 * hit(t - 0.045)) * 0.3 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() }
    }

    /** М'яке «викидання»: шум, що згасає донизу. */
    private fun swoosh(): ShortArray {
        val n = (RATE * 0.22).toInt(); val r = java.util.Random(7); var lp = 0.0
        return ShortArray(n) { i ->
            val k = i / n.toDouble()
            val a = 0.35 - 0.3 * k   // фільтр стає темнішим
            lp += a * ((r.nextDouble() * 2 - 1) - lp)
            val env = min(1.0, k / 0.08) * (1 - k)
            (lp * env * 0.9 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    internal const val RATE = 44100

    /** "Свуш" угору: висхідний тон 520→1040 Гц, 110 мс. */
    private fun synthSend(): ShortArray {
        val n = (RATE * 0.11).toInt()
        var phase = 0.0
        return ShortArray(n) { i ->
            val t = i / RATE.toDouble()
            val k = i / n.toDouble()
            val f = 520 + 520 * k * k
            phase += 2 * PI * f / RATE
            val env = min(1.0, t / 0.006) * exp(-t / 0.045)
            (sin(phase) * env * 0.32 * Short.MAX_VALUE).toInt().toShort()
        }
    }

    /** М'який "поп" із двох нот (як дерев'яна маримба): 784 Гц, потім 1175 Гц. */
    private fun synthRecv(): ShortArray {
        val n = (RATE * 0.26).toInt()
        fun note(t: Double, f: Double): Double {
            if (t < 0) return 0.0
            val env = min(1.0, t / 0.004) * exp(-t / 0.055)
            return (sin(2 * PI * f * t) + 0.25 * sin(2 * PI * f * 2 * t)) * env
        }
        return ShortArray(n) { i ->
            val t = i / RATE.toDouble()
            val v = note(t, 784.0) * 0.6 + note(t - 0.07, 1175.0) * 0.5
            (v * 0.33 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    internal fun writeWav(f: File, s: ShortArray) {
        val data = s.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        s.forEach { b.putShort(it) }
        // спершу поруч: обірваний на півдорозі файл лишався б у кеші, і звук мовчав би назавжди
        val t = File(f.parentFile, f.name + "." + System.nanoTime() + ".tmp"); FileOutputStream(t).use { it.write(b.array()) }; t.renameTo(f)
    }
}

/**
 * Натискання з «пружиною»: рядок ледь стискається під пальцем (98%) і м'яко повертається — відчуття дорогого інтерфейсу.
 * Замінює `.clickable(onClick)`; ripple лишається.
 */
fun androidx.compose.ui.Modifier.springClick(shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape, scale: Float = 0.975f, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): androidx.compose.ui.Modifier =
    this.then(composed {
        val src = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val s by androidx.compose.animation.core.animateFloatAsState(if (pressed) scale else 1f,
            androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
        androidx.compose.ui.Modifier
            .graphicsLayer { scaleX = s; scaleY = s }
            .clip(shape)
            .combinedClickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onLongClick = onLongClick, onClick = onClick)
    })

/**
 * Довгий важкий екран — частинами: спершу те, що видно, далі щокадру ще одна. Усе разом — і дотик «залипає»: «Теми й кольори» вперше відкривались 0,8 с на емуляторі (30.12.2026).
 * Нове лише дописується знизу, тож нічого на екрані не стрибає. [atOnce] — усе відразу (повернулись до місця, де гортали).
 */
@androidx.compose.runtime.Composable
internal fun rememberParts(n: Int, atOnce: Boolean = false): Int {
    val k = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(if (atOnce) n else 1) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (k.intValue < n) { androidx.compose.runtime.withFrameNanos { }; k.intValue++ } }
    return k.intValue
}

/** Переходи між екранами: коротке проявлення (зсув назад на слабких телефонах сіпався — прибрали). */
object NavFx {
    // Лише коротке згасання в обидва боки (08.12, власник: виїзди й «перельоти» нервують і забирають час).
    // Довше 120 мс не робити — екран має з'являтися майже одразу.
    val enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120))
    val exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90))
    val popEnter = enter
    val popExit = exit
    /** Тло вікна — кольору теми. Поки один екран згасає, а другий проявляється, крізь обидва видно вікно, а воно було темно-фіолетове, як заставка:
     *  у світлих темах вихід із чату блимав темним (відео 31.12.2026). */
    @androidx.compose.runtime.Composable fun Ground() {
        val ctx = androidx.compose.ui.platform.LocalContext.current; val c = LocalChat.current.list
        androidx.compose.runtime.LaunchedEffect(c) { (ctx as? android.app.Activity)?.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.rgb(c.red, c.green, c.blue))) }
    }
    private val tabs = setOf("chats", "notes", "settings")
    /** Для NavHost: перемикання вкладок нижньої панелі — без зсуву. */
    fun enterOf(s: androidx.compose.animation.AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>) =
        if (s.initialState.destination.route in tabs && s.targetState.destination.route in tabs) popEnter else enter
}

/**
 * Вміст згасає донизу — під плаваючою нижньою панеллю нічого не просвічує крізь скло (аудит 07.12, docs/UI.md).
 * [clear] — висота знизу, де вмісту вже не видно (панель + системна смуга), [fade] — довжина переходу над нею.
 * Застосовувати до самого списку, без фону: фон на ньому теж згас би.
 */
fun androidx.compose.ui.Modifier.fadeBottom(clear: androidx.compose.ui.unit.Dp, fade: androidx.compose.ui.unit.Dp = 36.dp): androidx.compose.ui.Modifier =
    fadeBottom(fade) { clear.toPx() }

/** Екран без нижньої панелі: написи тануть перед рискою навігації телефона, а не проходять крізь неї. Останньому рядку лишити знизу системний відступ + 24 dp. */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.fadeNav(): androidx.compose.ui.Modifier {
    val bar = androidx.compose.foundation.layout.WindowInsets.navigationBars   // читаємо під час малювання
    return fadeBottom(20.dp) { bar.getBottom(this).toFloat() }
}

/** Те саме, але висоту знизу читаємо лише під час малювання: клавіатура їде щокадру, а екран не перебудовується. */
fun androidx.compose.ui.Modifier.fadeBottom(fade: androidx.compose.ui.unit.Dp, clear: androidx.compose.ui.unit.Density.() -> Float): androidx.compose.ui.Modifier =
    this.drawWithContent {
            val end = size.height - clear()
            val start = end - fade.toPx()
            // вище переходу — звичайне малювання; окрема картинка потрібна лише смужці в 36 dp, а не всьому екрану на кожному кадрі
            clipRect(bottom = start) { this@drawWithContent.drawContent() }
            drawIntoCanvas { cv ->
                cv.saveLayer(androidx.compose.ui.geometry.Rect(0f, start, size.width, end), androidx.compose.ui.graphics.Paint())
                clipRect(top = start, bottom = end) { this@drawWithContent.drawContent() }
                drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to androidx.compose.ui.graphics.Color.Black, 1f to androidx.compose.ui.graphics.Color.Transparent,
                    startY = start, endY = end), topLeft = androidx.compose.ui.geometry.Offset(0f, start), size = androidx.compose.ui.geometry.Size(size.width, end - start), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                cv.restore()
            }
        }

/**
 * Нове повідомлення ледь помітно «підпливає» знизу (10 dp, пружно) — разом зі згасанням від animateItem.
 * [on] — лише для щойно надісланого/отриманого (старі під час гортання не анімуються).
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.riseIn(on: Boolean): androidx.compose.ui.Modifier {
    if (!on) return this
    val a = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        a.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 420f))
    }
    return this.graphicsLayer { translationY = (1f - a.value) * 10.dp.toPx() }
}

/**
 * Шкала заокруглень від стилю (`Look.corner`, типово 17): у «Тактичному» й «Залізі» — гостріше, в «Аврорі» — м'якше.
 * s — дрібне (чіпи, плитки, поля), m — картки, рядки, медіа, l — панелі, діалоги, великі блоки.
 * Замість 12+ випадкових радіусів (аудит docs/UI.md, розділ 3) — три; ними ж налаштовані Material-компоненти (DvoieTheme).
 */
object Rd {
    private class Set3(val s: androidx.compose.foundation.shape.RoundedCornerShape, val m: androidx.compose.foundation.shape.RoundedCornerShape,
                       val l: androidx.compose.foundation.shape.RoundedCornerShape)
    private val sets = java.util.concurrent.ConcurrentHashMap<Float, Set3>()
    private fun cur(): Set3 {
        val k = Skins.current.value.colors?.look?.corner ?: 17f
        return sets.getOrPut(k) {
            Set3(androidx.compose.foundation.shape.RoundedCornerShape((k * 0.7f).coerceIn(4f, 12f).dp),
                androidx.compose.foundation.shape.RoundedCornerShape(k.coerceIn(6f, 17f).dp),
                androidx.compose.foundation.shape.RoundedCornerShape((k * 1.35f).coerceIn(8f, 24f).dp))
        }
    }
    val s get() = cur().s
    val m get() = cur().m
    val l get() = cur().l
}

/**
 * Маршрут навігації. Спільні переходи (аватар «перелітав» зі списку в шапку чату) прибрано 08.12 — власнику вони
 * заважали й забирали час (docs/DECISIONS.md); не повертати.
 */
fun androidx.navigation.NavGraphBuilder.screen(route: String, content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit) =
    composable(route) { e -> content(e) }

/**
 * Невидима межа: частина екрана, що перебудовується окремо. Місця не займає й нічого не малює, але стан, прочитаний усередині,
 * зачіпає лише її: набір тексту не чіпає шапку, шторка — список. Заодно вміст стає окремою функцією, і великий екран
 * не впирається в межу, після якої Android функцію не компілює (`tools/perf/huge.py`).
 */
@androidx.compose.runtime.Composable
fun Own(content: @androidx.compose.runtime.Composable () -> Unit) = content()

/** Те саме всередині Box чи Column: [content] бачить їхні `align`, `weight`. */
@androidx.compose.runtime.Composable
fun <S> S.OwnIn(content: @androidx.compose.runtime.Composable S.() -> Unit) = content()
