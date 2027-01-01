package ua.dvoie.chat.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.MediaConstraints
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Blocks
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.AudioPlayer
import ua.dvoie.chat.media.Media
import ua.dvoie.chat.media.MediaFocus
import ua.dvoie.chat.media.VoiceRecorder
import ua.dvoie.chat.ui.SoundFx
import ua.dvoie.chat.ui.encodeWaveform
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Рація. Увімкнув — співрозмовнику приходить запит приєднатися ([Invite]: сповіщення й картка в чаті). Приєднався — з'єднання
 * напряму ([RadioLink]), і поки тримають кнопку, чути наживо. Не приєднався чи немає зв'язку — сказане їде голосовим
 * повідомленням із позначкою `ra`, а запит лишається: приєднатися можна будь-коли. У групі — те саме з кожним окремо.
 *
 * Сигнали — звичайні зашифровані службові повідомлення чату `{"k":"radio","op":…}`; стара версія застосунку їх не знає
 * й отримує просто голосові. op: hi — я в рації; ring — запит дійшов; here — я теж тут, з'єднуй; later — зараз не можу;
 * bye — вимкнув; off — мене в рації немає; offer/answer/ice — з'єднання. Пропонує з'єднання той, чий uid менший.
 * Усе — в головному потоці.
 */
object Radio {
    // guard-file:race-map усе тут — лише в головному потоці (scope — Dispatchers.Main)
    /** Довше за раз не говоримо: палець заснув на кнопці чи телефон у кишені. */
    const val MAX_MS = 60_000L
    /** Старіше — це вже не розмова (не було мережі): лишається голосовим, саме не звучить. */
    private const val FRESH_MS = 120_000L
    private const val INVITE_MS = 2 * 3600_000L
    /** Ніхто нічого не каже — рація вимикається сама, щоб не садити батарею. */
    private const val IDLE_MS = 3600_000L
    private const val MAX_LINKS = 8
    const val LOW = 20

    enum class Net { Waiting, Connecting, Live }

    /** Учасник рації, яким його видно мені. [battery] — % заряду, -1 — невідомо. */
    data class Peer(
        val net: Net = Net.Waiting, val rung: Boolean = false, val later: Boolean = false, val talking: Boolean = false,
        val battery: Int = -1, val charging: Boolean = false,
    ) { val low: Boolean get() = battery in 0..LOW && !charging }

    /** Мене кличуть. [later] — «не зараз»: картка згортається в рядок, але приєднатися можна й далі. */
    data class Invite(val from: Set<String>, val ts: Long, val battery: Int = -1, val later: Boolean = false)

    private val scope = ua.dvoie.chat.data.safeScope("radio", Dispatchers.Main)
    private val app: Context get() = Repo.app
    private val prefs get() = app.getSharedPreferences("radio", Context.MODE_PRIVATE)

    /** Чат, у якому ввімкнено рацію. */
    var chat by mutableStateOf<String?>(null)
        private set
    val peers = mutableStateMapOf<String, Peer>()
    val invites = mutableStateMapOf<String, Invite>()
    /** Панель згорнуто в рядок: рація працює, а писати теж можна. */
    var folded by mutableStateOf(false)
    /** Натиснули «Приєднатися» в сповіщенні: чат приєднається, щойно відкриється. */
    var joinAsked by ua.dvoie.chat.ui.Soon<String>()
    /** Я зараз говорю. [liveTalk] — мене чують наживо (хоч хтось), інакше запис голосового. */
    var talking by mutableStateOf(false)
        private set
    var liveTalk by mutableStateOf(false)
        private set
    var amp by mutableFloatStateOf(0f)
        private set
    var ms by mutableLongStateOf(0L)
        private set
    var myBattery by mutableStateOf(-1 to false)
        private set

    val live: Boolean get() = peers.values.any { it.net == Net.Live }
    fun on(chatId: String) = chat == chatId

    private val links = HashMap<String, RadioLink>()
    private val tries = HashMap<String, Int>()
    private val retry = HashMap<String, Job>()
    private val waits = HashMap<String, Job>()
    /** Коли співрозмовник вимкнув рацію (за його годинником): голосове, сказане раніше, запит не воскресить. */
    private val byes = HashMap<String, Long>()
    private var mic: AudioTrack? = null
    private var idle: Job? = null
    private var lastHi = 0L
    @Volatile private var lastTalk = 0L

    fun init() {
        runCatching {
            val j = JSONObject(prefs.getString("invites", "{}")!!)
            j.keys().forEach { id ->
                val o = j.getJSONObject(id); val a = o.getJSONArray("f")
                if (System.currentTimeMillis() - o.getLong("ts") < INVITE_MS)
                    invites[id] = Invite((0 until a.length()).map { a.getString(it) }.toSet(), o.getLong("ts"), o.optInt("b", -1), o.optBoolean("l"))
            }
        }
    }
    private fun saveInvites() {
        val j = JSONObject()
        invites.forEach { (id, v) -> j.put(id, JSONObject().put("f", JSONArray(v.from)).put("ts", v.ts).put("b", v.battery).put("l", v.later)) }
        prefs.edit().putString("invites", j.toString()).apply()   // guard:prefs-text лише номери чатів і час; прибирає Keepsake
    }

    // ---------------- Увімкнути / вимкнути ----------------

    fun set(chatId: String, on: Boolean) { if (on) start(chatId) else if (chat == chatId) stop() }

    /** Дозвіл на мікрофон уже є (екран просить його до виклику). */
    private fun start(chatId: String) {
        if (chat == chatId) return
        if (CallManager.busy) { Toast.makeText(app, L("Рація недоступна під час дзвінка"), Toast.LENGTH_SHORT).show(); return }
        stop()
        chat = chatId; folded = false; lastTalk = SystemClock.elapsedRealtime()
        clearInvite(chatId)
        Repo.setOnce(chatId, false)   // одноразовий режим вимикаємо явно: рація надсилає звичайні голосові
        AudioRoutes.acquire(); battery(true)
        RadioService.start(app)
        SoundFx.radioOn(); RadioKeys.start()
        Metrics.count("radio_on")
        scope.launch(Dispatchers.IO) { runCatching { Rtc.iceServers() } }   // щоб з'єднання не чекало на список
        scope.launch {
            val c = Repo.dao.chat(chatId) ?: return@launch
            val who = if (c.isGroup) Groups.members(c).map { it.uid }.filter { it != Repo.uid } else listOf(c.peerUid)
            if (chat != chatId) return@launch
            who.forEach { if (it !in peers) peers[it] = Peer() }
            RadioService.refresh()
            hi()
        }
        idle = scope.launch {
            while (true) {
                delay(60_000)
                if (!talking && SystemClock.elapsedRealtime() - lastTalk > IDLE_MS) {
                    stop(); Toast.makeText(app, L("Рацію вимкнено: годину ніхто не говорив"), Toast.LENGTH_LONG).show(); return@launch
                }
            }
        }
    }

    fun stop() {
        val id = chat ?: return
        opening?.cancel(); opening = null; keyBusy = false; hushReplay()
        if (talking) release(false)
        signal(id, "bye")
        chat = null; lastHeard = null; lastVoice = null
        idle?.cancel(); idle = null
        queue.clear(); job?.cancel(); job = null
        retry.values.forEach { it.cancel() }; retry.clear(); waits.values.forEach { it.cancel() }; waits.clear(); tries.clear()
        links.values.toList().forEach { it.close() }; links.clear()
        peers.clear()
        duck(false)
        mic?.let { runCatching { it.dispose() } }; mic = null
        AudioRoutes.off(); RadioKeys.stop(); AudioRoutes.release(); battery(false)
        RadioService.stop(app)
        SoundFx.radioOff()
    }

    /** Скільки ще чекати, щоб покликати знову (кличемо не частіше, ніж раз на 10 с); 0 — уже можна. */
    fun ringWait(): Long = (lastHi + 10_000 - SystemClock.elapsedRealtime()).coerceAtLeast(0)
    /** Покликати ще раз тих, хто не приєднався. */
    fun ringAgain(): Boolean {
        val id = chat ?: return false
        if (ringWait() > 0) return false
        peers.filter { it.value.net == Net.Waiting }.keys.forEach { u -> upd(u) { it.copy(rung = false, later = false) }; signal(id, "hi", u) }
        lastHi = SystemClock.elapsedRealtime()
        return true
    }
    private fun hi() { lastHi = SystemClock.elapsedRealtime(); chat?.let { signal(it, "hi") } }

    private fun upd(uid: String, f: (Peer) -> Peer) { peers[uid]?.let { peers[uid] = f(it) } }

    private fun signal(chatId: String, op: String, to: String? = null, more: JSONObject = JSONObject()) {
        val j = more.put("k", "radio").put("op", op).put("ts", System.currentTimeMillis())
        if (op in setOf("hi", "here", "offer", "answer")) readBattery().let { (b, ch) -> if (b >= 0) j.put("b", b).put("c", ch) }
        Repo.radioSignal(chatId, j, to)
    }

    // ---------------- Запит приєднатися ----------------

    /** Службове повідомлення рації від [from] (Repo.apply). */
    fun onSignal(chatId: String, from: String, j: JSONObject) { scope.launch { handle(chatId, from, j) } }

    private suspend fun handle(chatId: String, from: String, j: JSONObject) {
        if (Repo.inDecoy || Blocks.isBlocked(from)) return
        val op = j.optString("op"); val ts = j.optLong("ts")
        val age = System.currentTimeMillis() - ts
        val here = chat == chatId
        if (here && from !in peers) peers[from] = Peer()
        if (here && j.has("b")) heardBattery(from, j.optInt("b", -1), j.optBoolean("c"))
        when (op) {
            "hi" -> when {
                !here && !canSpeak(chatId) -> {}   // група, де пишуть лише адміни: кликати немає до чого
                here -> { upd(from) { it.copy(later = false) }; found(from) }
                age < INVITE_MS -> { invite(chatId, from, ts, j.optInt("b", -1)); signal(chatId, "ring", from) }
            }
            "ring" -> if (here) upd(from) { it.copy(rung = true) }
            "later" -> if (here) upd(from) { it.copy(later = true) }
            "here" -> if (here && links[from]?.let { SystemClock.elapsedRealtime() - it.born < 15_000 } != true) offer(from)
            "bye", "off" -> {
                if (op == "bye") byes["$chatId|$from"] = ts
                if (here) { close(from); tries.remove(from); upd(from) { it.copy(net = Net.Waiting, talking = false, rung = op == "off" && it.rung) }; RadioService.refresh() }
                else if (op == "bye") invites[chatId]?.let { i -> if ((i.from - from).isEmpty()) clearInvite(chatId) else { invites[chatId] = i.copy(from = i.from - from); saveInvites() } }
            }
            "offer" -> if (age < 5 * 60_000) { if (here) accept(from, j) else signal(chatId, "off", from) }
            "answer" -> links[from]?.takeIf { here && it.cid == j.optString("cid") }?.let { l ->
                runCatching { l.accept(j.getString("sdp")) }.onFailure { e -> Repo.logError("radio-answer", e); drop(from, l) }
            }
            "ice" -> links[from]?.takeIf { here && it.cid == j.optString("cid") }?.ice(j)
        }
    }

    private suspend fun canSpeak(chatId: String): Boolean {
        if (!Groups.isGroupId(chatId)) return true
        val c = Repo.dao.chat(chatId) ?: return false
        return Groups.active(c) && Groups.canWrite(c, Repo.uid)
    }

    /** Екстрене стирання, код під примусом, вихід з акаунта: ні розмови, ні слідів, хто кликав. */
    fun forget() {
        prefs.edit().remove("invites").remove("mine").apply()
        scope.launch { stop(); invites.keys.toList().forEach { clearInvite(it) }; mine.clear(); waiting.clear(); byes.clear() }
    }

    private suspend fun invite(chatId: String, from: String, ts: Long, battery: Int, alert: Boolean = true) {
        if ((byes["$chatId|$from"] ?: 0L) >= ts) return
        val old = invites[chatId]
        invites[chatId] = Invite((old?.from ?: emptySet()) + from, ts, battery, later = !alert && old?.later == true)
        saveInvites()
        if (Repo.foreground && Repo.activeChat == chatId) { if (alert) SoundFx.radioCall() } else RadioNotif.invite(app, chatId, alert)
    }

    /** «Не зараз»: той, хто кличе, про це знає; сповіщення й рядок у чаті лишаються — приєднатися можна згодом. */
    fun later(chatId: String) {
        val i = invites[chatId] ?: return
        invites[chatId] = i.copy(later = true); saveInvites()
        i.from.forEach { signal(chatId, "later", it) }
        scope.launch { if (!(Repo.foreground && Repo.activeChat == chatId)) RadioNotif.invite(app, chatId, alert = false) }
    }

    private fun clearInvite(chatId: String) {
        if (joinAsked == chatId) joinAsked = null
        if (invites.remove(chatId) != null) saveInvites()
        RadioNotif.cancel(app, chatId)
    }

    // ---------------- З'єднання ----------------

    /** Співрозмовник теж у рації. Пропонує один із двох — інакше зустрічні пропозиції завадили б одна одній. */
    private fun found(uid: String) {
        close(uid)
        upd(uid) { it.copy(net = Net.Connecting, talking = false) }
        if ((Repo.uid ?: return) < uid) offer(uid) else { chat?.let { signal(it, "here", uid) }; watch(uid, null) }
    }

    private fun link(uid: String, cid: String): RadioLink? {
        close(uid)
        val id = chat ?: return null
        if (links.size >= MAX_LINKS) { upd(uid) { it.copy(net = Net.Waiting) }; return null }
        val f = Rtc.factory(app)
        val m = mic ?: f.createAudioTrack("r0", f.createAudioSource(MediaConstraints())).also { mic = it }
        lateinit var l: RadioLink
        l = RadioLink(app, cid, m,
            onIce = { j -> signal(id, "ice", uid, j.put("cid", cid)) },
            onUp = { scope.launch { if (links[uid] === l) up(uid) } },
            onDown = { scope.launch { drop(uid, l) } },
            onData = { j -> scope.launch { if (links[uid] === l) data(uid, j) } },
            onHeard = { p -> scope.launch { if (chat == id && p.ms > 300) { lastHeard = p; lastVoice = null } } })
        links[uid] = l
        upd(uid) { it.copy(net = Net.Connecting, talking = false) }
        watch(uid, l)
        return l
    }

    private fun offer(uid: String) {
        val id = chat ?: return
        val l = link(uid, Repo.uuid()) ?: return
        scope.launch {
            try { val sdp = l.offer(); if (links[uid] === l) signal(id, "offer", uid, JSONObject().put("cid", l.cid).put("sdp", sdp)) }
            catch (e: Exception) { if (links[uid] === l) { Repo.logError("radio-offer", e); drop(uid, l) } }
        }
    }

    private suspend fun accept(uid: String, j: JSONObject) {
        val id = chat ?: return
        val l = link(uid, j.optString("cid")) ?: return
        try { val sdp = l.answer(j.getString("sdp")); if (links[uid] === l) signal(id, "answer", uid, JSONObject().put("cid", l.cid).put("sdp", sdp)) }
        catch (e: Exception) { if (links[uid] === l) { Repo.logError("radio-accept", e); drop(uid, l) } }
    }

    /** 25 с без з'єднання — пробуємо знову. */
    private fun watch(uid: String, l: RadioLink?) {
        waits.remove(uid)?.cancel()
        waits[uid] = scope.launch { delay(25_000); if (peers[uid]?.net == Net.Connecting && links[uid] === l) { waits.remove(uid); drop(uid, l) } }
    }

    private fun up(uid: String) {
        waits.remove(uid)?.cancel(); retry.remove(uid)?.cancel(); tries.remove(uid)
        val was = peers[uid]?.net
        upd(uid) { it.copy(net = Net.Live, rung = true, later = false) }
        if (was == Net.Live) return
        AudioRoutes.on()
        SoundFx.radioJoin()
        Metrics.count("radio_live")
        lastTalk = SystemClock.elapsedRealtime()
        RadioService.refresh()
        // приєднався посеред мого «наживо» (у групі) — теж чує; голосове ж дописується, як почалось
        if (talking && liveTalk) { links[uid]?.talk(true); missed = true }
    }

    internal fun <T> promise(f: suspend () -> T): kotlinx.coroutines.Deferred<T> = kotlinx.coroutines.CompletableDeferred<T>().also { d -> scope.launch { runCatching { f() }.fold(d::complete, d::completeExceptionally) } }

    /** Лише для тестів: скільки пакетів звуку надійшло від [uid]. */
    suspend fun received(uid: String): Long = links[uid]?.received() ?: 0

    private fun close(uid: String) {
        waits.remove(uid)?.cancel(); retry.remove(uid)?.cancel()
        val l = links.remove(uid); val was = l?.live == true
        l?.close()
        upd(uid) { it.copy(net = Net.Waiting, talking = false) }
        // нікого наживо не лишилось, а я говорю: мікрофон з'єднання замовк — сказане йде голосовим, далі натиснути ще раз
        if (was && talking && liveTalk && links.values.none { it.live }) {
            release(true)
            Toast.makeText(app, L("Зв'язок обірвався. Сказане надійде голосовим повідомленням"), Toast.LENGTH_LONG).show()
        }
        if (links.isEmpty()) { AudioRoutes.off(); duck(false) }
    }

    /** З'єднання зникло чи не вдалося. Рації обидві ввімкнені — пробуємо ще: 2, 5, 10, 20, 30 с… */
    private fun drop(uid: String, l: RadioLink?) {
        if (chat == null || links[uid] !== l) return
        val wasLive = peers[uid]?.net == Net.Live
        close(uid)
        val n = tries.merge(uid, 1, Int::plus) ?: 1
        if (n == 1) Metrics.count(if (wasLive) "radio_lost" else "radio_fail")
        if (wasLive) SoundFx.radioOff()
        upd(uid) { it.copy(net = if (n <= RETRY.size) Net.Connecting else Net.Waiting) }
        RadioService.refresh()
        if (n <= RETRY.size) retry[uid] = scope.launch { delay(RETRY[n - 1] * 1000L); retry.remove(uid); if (chat != null) found(uid) }
    }
    private val RETRY = intArrayOf(2, 5, 10, 20, 30, 30, 60)

    /** Канал даних: «говорю» / «замовк», заряд. */
    private fun data(uid: String, j: JSONObject) {
        if (j.has("b")) heardBattery(uid, j.optInt("b", -1), j.optBoolean("c"))
        if (j.has("a")) { acks.getOrPut(j.optString("a")) { mutableSetOf() } += uid; if (acks.size > 20) acks.clear(); return }
        // «почув» — лише коли звук справді дійшов: канал команд живе й тоді, коли голос губиться, і сказане пропадало мовчки (рев'ю Astra, 31.12.2026)
        if (j.has("n")) links[uid]?.let { l -> scope.launch { if (l.reached()) l.send(JSONObject().put("a", j.optString("n"))) } }
        if (!j.has("t")) return
        val t = j.optInt("t") == 1
        if (peers[uid]?.talking == t) return
        upd(uid) { it.copy(talking = t) }
        links[uid]?.hear(t)
        if (t) hushReplay()
        lastTalk = SystemClock.elapsedRealtime()
        if (t) { AudioPlayer.pause(); SoundFx.radioOpen() } else SoundFx.radioOver()
        duck(peers.values.any { it.talking })
    }

    // Музика інших застосунків стишується, поки хтось говорить
    private var focus: android.media.AudioFocusRequest? = null
    private fun duck(on: Boolean) {
        val am = app.getSystemService(android.media.AudioManager::class.java)
        if (on && focus == null) focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build()).build().also { runCatching { am.requestAudioFocus(it) } }
        else if (!on) { focus?.let { f -> runCatching { am.abandonAudioFocusRequest(f) } }; focus = null }
    }

    // ---------------- Заряд ----------------

    private val batteryRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val b = parse(i)
            if (b == myBattery) return
            val was = myBattery; myBattery = b
            links.values.forEach { it.send(JSONObject().put("b", b.first).put("c", b.second)) }
            if (crossed(was.first, b.first) && !b.second) SoundFx.radioLow()
        }
    }
    private var batteryOn = false
    private fun parse(i: Intent?): Pair<Int, Boolean> {
        val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1; val s = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return (if (l < 0 || s <= 0) -1 else l * 100 / s) to ((i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
    }
    private fun readBattery() = runCatching { parse(app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))) }.getOrDefault(-1 to false)
    private fun battery(on: Boolean) {
        if (on == batteryOn) return
        batteryOn = on
        if (on) { myBattery = readBattery(); app.registerReceiver(batteryRx, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
        else runCatching { app.unregisterReceiver(batteryRx) }
    }

    /** Заряд упав нижче 20, 10 чи 5 % — короткий сигнал, як у справжньої рації. */
    internal fun crossed(was: Int, now: Int) = now >= 0 && intArrayOf(LOW, 10, 5).any { now <= it && (was > it || was < 0) }

    private fun heardBattery(uid: String, b: Int, charging: Boolean) {
        val was = peers[uid]?.battery ?: -1
        upd(uid) { it.copy(battery = b, charging = charging) }
        if (!charging && crossed(was, b)) SoundFx.radioLow()
    }

    // ---------------- Говорю ----------------

    private val rec by lazy { VoiceRecorder(app) }
    private val samples = mutableListOf<Float>()
    private var take: PcmTake? = null
    private var recId = ""
    /** Хтось не чув цього наживо повністю — він отримає голосове. */
    private var missed = false
    private var heardBy = emptyMap<String, Int>()
    /** Підтвердження «почув до кінця» за номером сказаного. */
    private val acks = HashMap<String, MutableSet<String>>()
    private var meter: Job? = null

    /** Натиснули кнопку. false — не вийшло (дзвінок, мікрофон зайнятий). */
    fun press(): Boolean {
        val id = chat ?: return false
        if (talking || CallManager.busy) return false
        recId = Repo.uuid(); samples.clear(); ms = 0; amp = 0f
        val now = links.filter { it.value.live && peers[it.key]?.net == Net.Live }.mapValues { it.value.glitches }
        liveTalk = now.isNotEmpty()
        if (liveTalk) {
            missed = peers.keys.any { it !in now }; heardBy = now
            val t = PcmTake(); take = t
            AudioPlayer.pause()
            Rtc.onSamples = { t.add(it) }
            now.keys.forEach { links[it]?.talk(true) }
        } else try { rec.start(recId) } catch (e: Exception) {
            Repo.logError("radio", e)
            Toast.makeText(app, L("Не вдалося увімкнути мікрофон"), Toast.LENGTH_SHORT).show()
            return false
        }
        talking = true
        lastTalk = SystemClock.elapsedRealtime()
        val began = SystemClock.elapsedRealtime(); var moved = began; var last = 0L
        meter = scope.launch {
            while (talking) {
                val raw = ((take?.level?.times(3.5f) ?: rec.amplitude().toFloat()) / 12000f).coerceIn(0f, 1f)
                amp = max(raw, amp * 0.82f); samples.add(raw); ms = take?.ms ?: rec.elapsed()
                val now = SystemClock.elapsedRealtime(); if (ms != last) { last = ms; moved = now }
                if (!liveTalk) Repo.activity(id, "voice")
                if (max(ms, now - began) >= MAX_MS || keyBusy && ms > 0 && hush?.add(raw, ms) == true) release(true)
                // мікрофон тримає інший застосунок: не вдаємо, що вас чути
                else if (liveTalk && now - moved > 2_500) {   // і посеред фрази: звук від мікрофона завмер, а «говорю» горіло б без кінця
                    release(ms > 0)
                    Toast.makeText(app, L("Не вдалося увімкнути мікрофон"), Toast.LENGTH_SHORT).show()
                }
                delay(80)
            }
            amp = 0f
        }
        return true
    }

    // ---------------- Говорю з навушника ----------------

    /** Кнопкою навушника говоримо чи саме відкриваємо його мікрофон. */
    var keyBusy by mutableStateOf(false)
        private set
    private var opening: Job? = null
    private var hush: Hush? = null

    /** Стиснули навушник: відкрити його мікрофон, сигнал «говоріть» — і в ефір. */
    fun keyStart() {
        if (chat == null || talking || keyBusy) return
        if (CallManager.busy) return
        keyBusy = true; hushReplay()
        opening = scope.launch {
            val ok = AudioRoutes.openMic()
            if (ok) { RadioKeys.tone(RadioKeys.Tone.GO); delay(190) }   // сигнал не має потрапити в ефір
            opening = null
            hush = if (RadioKeys.autoEnd) Hush() else null
            if (!ok || !press()) { keyBusy = false; AudioRoutes.closeMic(); RadioKeys.tone(RadioKeys.Tone.NO) }
        }
    }

    fun keyStop() {
        if (!keyBusy) return
        val o = opening
        if (o != null) { o.cancel(); opening = null; keyBusy = false; AudioRoutes.closeMic(); RadioKeys.tone(RadioKeys.Tone.OVER) }
        else if (talking) release(true) else keyBusy = false
    }
    private fun keyEnd(ok: Boolean) {
        if (!keyBusy) return
        // спершу запис зупиниться, тоді навушники повертаються в режим музики
        scope.launch { if (talking) return@launch; keyBusy = false; hush = null; AudioRoutes.closeMic(); if (chat != null) RadioKeys.tone(if (ok) RadioKeys.Tone.OVER else RadioKeys.Tone.NO) }
    }

    // ---------------- Повторити почуте ----------------

    /** Остання чужа фраза, лише в пам'яті: два стискання — почути ще раз. */
    private var lastHeard: Heard? = null
    private var lastVoice: Triple<String, String, String>? = null
    private var again: android.media.AudioTrack? = null
    private fun hushReplay() { again?.let { runCatching { it.pause() } }; again = null }

    fun replay(): Boolean {
        if (talking || keyBusy || peers.values.any { it.talking }) return false
        lastTalk = SystemClock.elapsedRealtime()
        lastVoice?.let { (id, path, who) -> val c = chat ?: return false; AudioPlayer.stop(); AudioPlayer.toggle(id, path, who, c); return true }
        val h = lastHeard ?: run { RadioKeys.tone(RadioKeys.Tone.NO); return false }
        hushReplay()
        again = RadioKeys.play(h.pcm, h.rate, 1f)
        return again != null
    }

    /** Відпустили. Повертає true, якщо сказане пішло (наживо чи голосовим). */
    fun release(send: Boolean): Boolean {
        if (!talking) return false
        val id = chat ?: return false
        talking = false; keyEnd(send)
        lastTalk = SystemClock.elapsedRealtime()
        val wave = encodeWaveform(samples.toList()); val mid = recId
        if (liveTalk) {
            links.values.forEach { it.talk(false, mid) }
            Rtc.onSamples = null
            val t = take ?: return false; take = null
            val dur = t.ms; val by = heardBy; val skipped = missed
            // згорнули чи вийшли посеред фрази: почуте наживо не відкличеш, але й запису не досилаємо
            if (!send) { acks.remove(mid); return dur > 0 }
            if (dur < 400) return dur > 0
            scope.launch {
                // чи дійшло до кінця: співрозмовник підтверджує каналом даних; мовчить — отримає голосовим
                fun heard() = by.keys.filter { u -> acks[mid]?.contains(u) == true && links[u]?.glitches == by[u] }
                val until = SystemClock.elapsedRealtime() + 2_000
                while (heard().size < by.size && SystemClock.elapsedRealtime() < until) delay(50)
                val ok = heard(); acks.remove(mid)
                if (!skipped && ok.size == by.size) return@launch
                val f = File(Media.dir(app), "$mid.m4a")
                if (runCatching { t.save(f) }.onFailure { Repo.logError("radio-save", it) }.getOrDefault(false)) { sent(mid, ok); Repo.sendVoice(id, mid, f, dur, wave, null, radio = true) }
                else f.delete()
            }
            return true
        }
        val dur = if (send) rec.stop() else { rec.cancel(); -1L }
        val f = rec.file
        if (send && dur >= 400 && f != null) { sent(mid); Repo.sendVoice(id, mid, f, dur, wave, null, radio = true); return true }
        f?.delete()
        return false
    }

    // ---------------- Голосові з рації ----------------

    /** Живе й після перезапуску: голосове могло чекати мережі, а без позначки в іншого воно не зазвучало б саме. */
    private val mine by lazy { java.util.concurrent.ConcurrentHashMap<String, List<String>>().apply {
        runCatching { val j = JSONObject(prefs.getString("mine", null) ?: return@apply); j.keys().forEach { k -> j.getJSONArray(k).let { a -> put(k, (0 until a.length()).map(a::getString)) } } }
    } }
    private val waiting: MutableSet<String> by lazy { java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { addAll(mine.keys) } }
    private fun saveMine() { val j = JSONObject(); waiting.take(200).forEach { k -> mine[k]?.let { j.put(k, JSONArray(it)) } }; prefs.edit().putString("mine", j.toString()).apply() }   // guard:prefs-text лише номери повідомлень і людей; прибирає Keepsake
    /** Дійшло до сервера — позначка вже в конверті, берегти її на диску нічого. */
    fun delivered(id: String) { if (waiting.remove(id)) saveMine() }
    /** Повідомлення [id] надіслано рацією; [heard] — хто вже чув це наживо. */
    fun sent(id: String, heard: List<String> = emptyList()) { waiting.size; if (mine.putIfAbsent(id, heard) == null) { waiting += id; saveMine() } }
    fun isMine(id: String) = mine.containsKey(id)

    /** Дописати позначку рації в пейлоад голосового (Repo.payload). */
    fun mark(id: String, j: JSONObject) {
        j.put("ra", true)
        mine[id]?.takeIf { it.isNotEmpty() }?.let { j.put("rl", JSONArray(it)) }
        readBattery().first.let { if (it >= 0) j.put("rb", it) }
    }

    private val queue = ArrayDeque<String>()
    private var job: Job? = null

    /** Прийшло голосове з рації. */
    fun arrived(chatId: String, id: String, ts: Long, from: String, j: JSONObject) {
        val heard = j.optJSONArray("rl")?.let { a -> (0 until a.length()).any { a.optString(it) == Repo.uid } } == true
        if (heard) { Repo.markPlayed(id); return }
        if (abs(System.currentTimeMillis() - ts) > FRESH_MS) return
        scope.launch {
            if (Repo.inDecoy) return@launch
            if (chat != chatId) { if (canSpeak(chatId)) invite(chatId, from, ts, j.optInt("rb", -1), alert = false); return@launch }
            lastTalk = SystemClock.elapsedRealtime()
            // він не знає, що я вже в рації (сигнал загубився), — кажемо ще раз
            if (peers[from]?.net == Net.Waiting && from !in retry) signal(chatId, "hi", from)
            if (CallManager.busy) return@launch
            queue.addLast(id)
            if (job?.isActive != true) job = scope.launch { while (true) say(chatId, queue.removeFirstOrNull() ?: break) }
        }
    }

    /** Програти одне й дочекатися кінця. Почав говорити я — пауза, потім далі з того ж місця. */
    private suspend fun say(chatId: String, id: String) {
        fun wait() = talking || peers.values.any { it.talking }
        while (wait()) delay(50)
        // файл більший за вбудований ще завантажується
        var m = Repo.dao.msg(id)
        var tries = 0
        while (m != null && m.localPath == null && !m.deleted && tries++ < 100) { delay(200); m = Repo.dao.msg(id) }
        while (wait()) delay(50)
        val path = m?.takeIf { !it.deleted && !it.played }?.localPath ?: return
        if (chat != chatId || CallManager.busy) return
        val c = Repo.dao.chat(chatId)
        val who = if (c?.isGroup == true) ua.dvoie.chat.ui.memberName(Groups.members(c).firstOrNull { it.uid == m.sender }) else c?.peerName ?: L("Співрозмовник")
        lastVoice = Triple(id, path, who); lastHeard = null
        if (AudioPlayer.state.value.id != id) AudioPlayer.toggle(id, path, who, chatId)
        Repo.markPlayed(id)   // чат може бути згорнутий — позначку ставить не лише він
        while (true) {
            val s = AudioPlayer.state.value
            if (s.id != id) return                       // дограло чи ввімкнули інше
            if (!s.playing) {
                if (!wait()) return                      // людина сама поставила на паузу
                while (wait()) delay(50)
                delay(150)                                // мікрофон відпускає звук
                if (AudioPlayer.state.value.id != id) return
                AudioPlayer.resume()
            }
            delay(60)
        }
    }
}
