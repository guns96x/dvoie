package ua.dvoie.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.call.CallManager
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.media.AudioPlayer
import ua.dvoie.chat.media.VoiceRecorder
import kotlin.math.abs
import kotlin.math.max

/**
 * Рація (PTT): кнопка в шторці чату → замість поля вводу велика «тримай і говори». Відпустили — голос іде звичайним голосовим
 * із позначкою `ra`; в іншого, якщо в нього в цьому чаті теж увімкнено рацію і чат відкритий, воно звучить одразу. Рація вимкнена —
 * сама не звучить (телефон не заговорить уголос там, де не чекали): звичайне голосове й пропозиція ввімкнути. Стара версія
 * застосунку позначки не знає — теж просто голосове.
 */
object Radio {
    /** Довше за раз не говоримо: палець заснув на кнопці чи телефон у кишені. */
    const val MAX_MS = 60_000L
    /** Старіше — це вже не розмова (не було мережі): лишається голосовим, саме не звучить. */
    private const val FRESH_MS = 120_000L

    private val scope = ua.dvoie.chat.data.safeScope("radio", Dispatchers.Main)

    /** Чат, у якому ввімкнено рацію. */
    var chat by mutableStateOf<String?>(null)
        private set
    /** Нам говорять по рації, а в нас вона вимкнена — у цьому чаті пропонуємо ввімкнути. */
    val calling = mutableStateMapOf<String, Boolean>()
    /** Я зараз говорю — чуже чекає, доки відпущу. */
    var talking by mutableStateOf(false)
        internal set

    private val queue = ArrayDeque<String>()
    private var job: Job? = null
    private val mine = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun on(chatId: String) = chat == chatId

    fun set(chatId: String, on: Boolean) {
        // рація надсилає звичайні голосові — одноразовий режим вимикаємо явно (його плашка зникає), а не мовчки обходимо
        if (!on && chat != chatId) return
        queue.clear(); job?.cancel(); job = null   // черга іншого чату теж більше не потрібна
        chat = if (on) chatId else null
        if (on) { calling.remove(chatId); Repo.setOnce(chatId, false) }
    }

    /** Повідомлення [id] надіслано рацією — позначити в пейлоаді (Repo.payload). */
    fun sent(id: String) { mine += id }
    fun isMine(id: String) = id in mine

    /** Чат відкрито перед очима, не заблоковано кодом і немає дзвінка. */
    private fun canPlay(chatId: String) = Repo.foreground && Repo.activeChat == chatId && !AppLock.locked.value && !CallManager.busy

    /** Прийшло голосове з рації. */
    fun arrived(chatId: String, id: String, ts: Long) {
        if (abs(System.currentTimeMillis() - ts) > FRESH_MS) return
        scope.launch {
            if (chat != chatId) { calling[chatId] = true; return@launch }
            if (!canPlay(chatId)) return@launch
            queue.addLast(id)
            if (job?.isActive != true) job = scope.launch { while (true) say(chatId, queue.removeFirstOrNull() ?: break) }
        }
    }

    /** Програти одне й дочекатися кінця. Почав говорити я — пауза, потім далі з того ж місця. */
    private suspend fun say(chatId: String, id: String) {
        while (talking) delay(50)
        // файл більший за вбудований ще завантажується
        var m = Repo.dao.msg(id)
        var tries = 0
        while (m != null && m.localPath == null && !m.deleted && tries++ < 100) { delay(200); m = Repo.dao.msg(id) }
        while (talking) delay(50)
        val path = m?.takeIf { !it.deleted && !it.played }?.localPath ?: return
        if (!canPlay(chatId)) return
        val c = Repo.dao.chat(chatId)
        val who = (if (c?.isGroup == true) Groups.members(c).firstOrNull { it.uid == m.sender }?.name else c?.peerName) ?: L("Співрозмовник")
        if (AudioPlayer.state.value.id != id) AudioPlayer.toggle(id, path, who, chatId)
        while (true) {
            val s = AudioPlayer.state.value
            if (s.id != id) return                       // дограло чи ввімкнули інше
            if (!s.playing) {
                if (!talking) return                      // людина сама поставила на паузу
                while (talking) delay(50)
                delay(150)                                // мікрофон відпускає звук
                if (AudioPlayer.state.value.id != id) return
                AudioPlayer.resume()
            }
            delay(60)
        }
    }
}

/** Нам говорять по рації, а вона вимкнена. */
@Composable
fun RadioInvite(chatId: String, name: String) {
    val c = LocalChat.current
    val v = LocalView.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp).padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Lu.Radio, null, tint = c.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(L("{0} на рації", name), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(L("Увімкніть, щоб голосові звучали одразу"), color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(L("Увімкнути"), color = c.onAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            modifier = Modifier.clip(Rd.s).background(c.accent).clickable { Haptic.confirm(v); Radio.set(chatId, true) }.padding(horizontal = 14.dp, vertical = 8.dp))
        IconButton({ Radio.calling.remove(chatId) }) { Icon(Lu.X, L("Не зараз"), tint = c.secondary) }
    }
}

/** Рація замість поля вводу: одна велика кнопка. */
@Composable
fun RadioBar(chatId: String, peerName: String) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    val rec = remember { VoiceRecorder(ctx) }
    val samples = remember { mutableListOf<Float>() }
    var id by remember { mutableStateOf("") }
    var amp by remember { mutableFloatStateOf(0f) }
    var ms by remember { mutableLongStateOf(0L) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val player by AudioPlayer.state.collectAsState()
    val hearing = player.playing && player.chatId == chatId

    fun start(): Boolean {
        if (Radio.talking || CallManager.busy) return false
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perm.launch(Manifest.permission.RECORD_AUDIO); return false
        }
        id = Repo.uuid()
        Radio.talking = true   // до запуску мікрофона: він ставить на паузу те, що звучить
        try { rec.start(id) } catch (e: Exception) {
            Radio.talking = false
            Repo.logError("radio", e)
            Toast.makeText(ctx, L("Не вдалося увімкнути мікрофон"), Toast.LENGTH_SHORT).show()
            return false
        }
        samples.clear(); ms = 0
        Haptic.start(v)
        return true
    }

    fun finish(send: Boolean) {
        if (!Radio.talking) return
        val dur = if (send) rec.stop() else { rec.cancel(); -1L }
        Radio.talking = false
        val f = rec.file
        if (send && dur >= 400 && f != null) {
            Haptic.confirm(v); SoundFx.recStop()
            Repo.sendVoice(chatId, id, f, dur, encodeWaveform(samples.toList()), null, radio = true)
        } else { f?.delete(); Haptic.reject(v) }
    }

    LaunchedEffect(Radio.talking) {
        while (Radio.talking) {
            val raw = (rec.amplitude() / 12000f).coerceIn(0f, 1f)
            amp = max(raw, amp * 0.82f); samples.add(raw); ms = rec.elapsed()
            Repo.activity(chatId, "voice")
            if (ms >= Radio.MAX_MS) finish(true)
            delay(80)
        }
        amp = 0f
    }
    // Згорнули чи вийшли з чату посеред слова — мікрофон не лишається ввімкненим
    val life = LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) finish(false) }
        life.lifecycle.addObserver(o)
        onDispose { life.lifecycle.removeObserver(o); finish(false) }
    }
    // Рація лежить на столі: екран не гасне, інакше голос перестане звучати одразу
    DisposableEffect(Unit) { val was = v.keepScreenOn; v.keepScreenOn = true; onDispose { v.keepScreenOn = was } }
    BackHandler { Radio.set(chatId, false) }

    val talk = Radio.talking
    val press by animateFloatAsState(if (talk) 1.08f else 1f, spring(0.55f, 500f), label = "ptt")
    val latestStart by rememberUpdatedState({ start() })
    val latestFinish by rememberUpdatedState({ send: Boolean -> finish(send) })
    val say = L("Утримуйте, щоб говорити"); val stop = L("Надіслати")
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp, top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(48.dp))
            Text(
                when { talk -> L("Говоріть…") + " " + "%d:%02d".format(ms / 60000, ms / 1000 % 60); hearing -> L("Говорить {0}", player.title.ifEmpty { peerName }); else -> say },
                color = if (talk || hearing) c.accent else c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
            IconButton({ Haptic.tick(v); Radio.set(chatId, false) }) { Icon(Lu.X, L("Вимкнути рацію"), tint = c.secondary) }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.size(124.dp).scale(press)
                // кільце дихає з голосом
                .drawBehind { drawCircle(c.accent.copy(alpha = if (talk) 0.28f else 0.14f), radius = size.minDimension / 2 + (8 + 26 * amp).dp.toPx()) }
                .softShadow(CircleShape, if (c.dark) 18.dp else 12.dp, Aurora.glow(c, 0.6f))
                .clip(CircleShape).background(c.brand)
                // TalkBack утримувати не може — перемикає дотиком
                .semantics { contentDescription = if (talk) stop else say; role = Role.Button; onClick { if (Radio.talking) latestFinish(true) else latestStart(); true } }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val d = awaitFirstDown(); d.consume()
                        if (!latestStart()) return@awaitEachGesture
                        var up = false
                        // палець може з'їхати з кнопки — говоримо, доки не відпустить
                        try {
                            while (!up) {
                                val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id }
                                e?.consume()
                                up = e == null || !e.pressed
                            }
                        } finally { latestFinish(up) }
                    }
                },
            contentAlignment = Alignment.Center
        ) { Icon(if (hearing && !talk) Lu.VolumeTwo else Lu.Mic, null, tint = c.onBrand, modifier = Modifier.size(50.dp)) }
        Spacer(Modifier.height(16.dp))
    }
}
