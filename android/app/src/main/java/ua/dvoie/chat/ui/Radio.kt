package ua.dvoie.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ua.dvoie.chat.L
import ua.dvoie.chat.call.AudioRoutes
import ua.dvoie.chat.call.Radio
import ua.dvoie.chat.call.RadioKeys
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.media.AudioPlayer

// Екран рації (саму рацію — запити, з'єднання, звук — див. call/Radio.kt): картка запиту, панель з великою кнопкою замість поля вводу
// і та сама панель, згорнута в рядок, щоб можна було писати.

private val LiveGreen = Color(0xFF2BB673)

/** Увімкнути рацію чи приєднатися: спершу дозвіл на мікрофон (без нього Android не дасть і службу запустити). */
@Composable
fun rememberRadioJoin(chatId: String): () -> Unit {
    val ctx = LocalContext.current
    val perm = rememberAsk(L("Щоб говорити в рацію, потрібен доступ до мікрофона")) { Radio.set(chatId, true) }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) Radio.set(chatId, true)
        else perm(listOf(Manifest.permission.RECORD_AUDIO))
    }
}

/** Імена учасників рації: uid → ім'я. */
@Composable
private fun names(ch: Chat): Map<String, String> = remember(ch.members, ch.peerName) {
    if (ch.isGroup) Groups.members(ch).associate { it.uid to it.name.ifEmpty { it.username } } else mapOf(ch.peerUid to ch.peerName)
}

@Composable
private fun Charge(level: Int, low: Boolean) {
    val c = LocalChat.current
    val tint = if (low) MaterialTheme.colorScheme.error else c.secondary
    val say = L("Заряд телефона: {0} %.", level)
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = say }, verticalAlignment = Alignment.CenterVertically) {
        Icon(Lu.Battery, null, tint = tint, modifier = Modifier.size(14.dp))
        Text(" $level%", color = tint, fontSize = 12.sp, maxLines = 1)
    }
}

/** Вибір, куди йде звук. Можна зробити ще до приєднання. */
@Composable
private fun RoutePicker() {
    val c = LocalChat.current
    val v = LocalView.current
    DisposableEffect(Unit) { AudioRoutes.acquire(); onDispose { AudioRoutes.release() } }
    fun icon(k: AudioRoutes.Kind) = when (k) {
        AudioRoutes.Kind.SPEAKER -> Lu.VolumeTwo; AudioRoutes.Kind.BLUETOOTH -> Lu.Bluetooth
        AudioRoutes.Kind.WIRED -> Lu.Headphones; AudioRoutes.Kind.EAR -> Lu.Ear
    }
    var open by remember { mutableStateOf(false) }
    val now = AudioRoutes.pick ?: return
    val what = L("Куди йде звук: {0}", now.name)
    Box {
        Row(
            Modifier.clip(Rd.s).clickable { Haptic.tick(v); open = true }.semantics { contentDescription = what }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon(now.kind), null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(now.name, color = c.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 2.dp))
            Icon(Lu.ChevronDown, null, tint = c.secondary, modifier = Modifier.size(14.dp))
        }
        GlassMenu(open, { open = false }) {
            AudioRoutes.list.forEach { r ->
                DropdownMenuItem({ Text(r.name, color = if (r == now) c.accent else c.text) }, { Haptic.tick(v); AudioRoutes.choose(r); open = false },
                    leadingIcon = { Icon(icon(r.kind), null, tint = if (r == now) c.accent else c.secondary, modifier = Modifier.size(20.dp)) })
            }
        }
    }
}

@Composable
private fun JoinButton(onClick: () -> Unit) {
    val c = LocalChat.current
    val v = LocalView.current
    Text(L("Приєднатися"), color = c.onAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.clip(Rd.s).background(c.accent).clickable { Haptic.confirm(v); onClick() }.padding(horizontal = 14.dp, vertical = 9.dp))
}

/** Кличуть на рацію: картка з вибором звуку; після «Не зараз» — рядок, з якого можна приєднатися будь-коли. */
@Composable
fun RadioInvite(ch: Chat) {
    val inv = Radio.invites[ch.chatId]
    val join = rememberRadioJoin(ch.chatId)
    // «Приєднатися» в сповіщенні: чат відкрився і код (якщо є) уже введено
    LaunchedEffect(Radio.joinAsked, AppLock.covered) {
        if (Radio.joinAsked == ch.chatId && !AppLock.covered) { Radio.joinAsked = null; join() }
    }
    if (inv == null || Radio.on(ch.chatId)) return
    val c = LocalChat.current
    val v = LocalView.current
    val all = names(ch)
    val who = inv.from.mapNotNull { all[it] }.joinToString(", ").ifEmpty { ch.peerName }
    val low = inv.battery in 0..Radio.LOW
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lu.Radio, null, tint = c.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (inv.later) L("{0} на рації", who) else L("{0} кличе на рацію", who), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!inv.later) Text(L("Приєднайтеся, щоб чути наживо"), color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (inv.battery >= 0 && (low || !inv.later)) { Charge(inv.battery, low); Spacer(Modifier.width(8.dp)) }
            if (inv.later) JoinButton(join)
        }
        if (!inv.later) Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RoutePicker() }
            Text(L("Не зараз"), color = c.secondary, fontSize = 14.sp, maxLines = 1,
                modifier = Modifier.clip(Rd.s).clickable { Haptic.tick(v); Radio.later(ch.chatId) }.padding(horizontal = 12.dp, vertical = 9.dp))
            JoinButton(join)
        }
    }
}

/** Рядок стану: хто на зв'язку. */
@Composable
private fun state(ch: Chat): String {
    val all = Radio.peers.values
    val live = all.count { it.net == Radio.Net.Live }
    if (ch.isGroup) return if (live > 0) L("На зв'язку: {0}", live) else L("Ще ніхто не приєднався")
    val p = all.firstOrNull() ?: Radio.Peer()
    return when {
        p.net == Radio.Net.Live -> L("{0} на зв'язку", ch.peerName)
        p.net == Radio.Net.Connecting -> L("З'єднання…")
        p.later -> L("{0} приєднається пізніше", ch.peerName)
        p.rung -> L("Запит доставлено, очікуємо")
        else -> L("Запит надіслано")
    }
}

/** Хто говорить зараз (наживо чи голосовим), інакше null. */
@Composable
private fun speaker(ch: Chat): String? {
    val player by AudioPlayer.now.collectAsState()
    val all = names(ch)
    Radio.peers.entries.firstOrNull { it.value.talking }?.let { return all[it.key] ?: ch.peerName }
    return if (player.playing && player.chatId == ch.chatId) player.title.ifEmpty { ch.peerName } else null
}

/** Рація, згорнута в рядок: працює далі, а писати теж можна. */
@Composable
fun RadioFolded(ch: Chat) {
    val c = LocalChat.current
    val v = LocalView.current
    val who = speaker(ch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(Rd.m, strong = true, depth = 8.dp)
            .clickable { Haptic.tick(v); Radio.folded = false }.padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (who != null) Lu.VolumeTwo else Lu.Radio, null, tint = if (Radio.live) LiveGreen else c.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(if (who != null) L("Говорить {0}", who) else L("Рація · {0}", state(ch)), color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        IconButton({ Haptic.tick(v); Radio.folded = false }) { Icon(Lu.ChevronUp, L("Розгорнути рацію"), tint = c.secondary) }
        IconButton({ Haptic.tick(v); Radio.set(ch.chatId, false) }) { Icon(Lu.X, L("Вимкнути рацію"), tint = c.secondary) }
    }
}

/** Рація замість поля вводу: хто на зв'язку, куди йде звук і одна велика кнопка. */
@Composable
fun RadioBar(ch: Chat) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val v = LocalView.current
    val perm = rememberAsk(L("Щоб говорити в рацію, потрібен доступ до мікрофона"))
    val who = speaker(ch)
    val talk = Radio.talking

    fun start(): Boolean {
        if (Radio.keyBusy) { Radio.keyStop(); return false }   // говорили з навушника — дотик закінчує
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perm(listOf(Manifest.permission.RECORD_AUDIO)); return false
        }
        return Radio.press().also { if (it) Haptic.start(v) }
    }
    // розмову, почату навушником, екран не обриває: телефон саме блокують і кладуть у кишеню
    fun finish(send: Boolean) { if (Radio.talking && !Radio.keyBusy) { if (Radio.release(send)) Haptic.confirm(v) else Haptic.reject(v) } }

    // Згорнули застосунок чи вийшли з чату посеред слова — мікрофон не лишається ввімкненим
    val life = LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) finish(false) }
        life.lifecycle.addObserver(o)
        onDispose { life.lifecycle.removeObserver(o); finish(false) }
    }
    // Рація лежить на столі — кнопка весь час під рукою; малий заряд — екран гасне як завжди (звук однаково йде)
    val awake = Radio.myBattery.let { it.second || it.first !in 0..Radio.LOW }
    KeepScreen(awake)
    BackHandler { Radio.folded = true }

    val press = animateFloatAsState(if (talk) 1.08f else 1f, spring(0.55f, 500f), label = "ptt")
    val latestStart by rememberUpdatedState({ start() })
    val latestFinish by rememberUpdatedState({ send: Boolean -> finish(send) })
    val say = L("Утримуйте, щоб говорити"); val stop = L("Надіслати")
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp, top = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { RoutePicker() }
            Radio.myBattery.let { (b, ch2) -> if (b in 0..Radio.LOW && !ch2) { Text(L("Ваш заряд:"), color = c.secondary, fontSize = 12.sp); Spacer(Modifier.width(4.dp)); Charge(b, true) } }
            IconButton({ Haptic.tick(v); Radio.folded = true }) { Icon(Lu.ChevronDown, L("Згорнути рацію"), tint = c.secondary) }
            IconButton({ Haptic.tick(v); Radio.set(ch.chatId, false) }) { Icon(Lu.X, L("Вимкнути рацію"), tint = c.secondary) }
        }
        Text(
            when { talk -> L("Говоріть…") + " " + "%d:%02d".format(Radio.ms / 60000, Radio.ms / 1000 % 60); who != null -> L("Говорить {0}", who); else -> say },
            color = if (talk || who != null) c.accent else c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(3.dp))
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (Radio.live) LiveGreen else c.secondary.copy(alpha = 0.5f)))
            Spacer(Modifier.width(7.dp))
            Text(when { talk && Radio.liveTalk -> L("Вас чути наживо"); talk || !Radio.live && Radio.peers.values.none { it.net == Radio.Net.Connecting } && !ch.isGroup && Radio.peers.values.any { it.later } ->
                    L("Сказане надійде голосовим повідомленням"); else -> state(ch) },
                color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (!ch.isGroup) Radio.peers.values.firstOrNull()?.takeIf { it.battery >= 0 }?.let { Spacer(Modifier.width(8.dp)); Charge(it.battery, it.low) }
        }
        if (ch.isGroup) Crew(ch)
        if (AudioRoutes.outside) KeyHint()
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.size(124.dp).graphicsLayer { scaleX = press.value; scaleY = scaleX }
                // кільце дихає з голосом
                .drawBehind { drawCircle((if (talk && Radio.liveTalk) LiveGreen else c.accent).copy(alpha = if (talk) 0.28f else 0.14f), radius = size.minDimension / 2 + (8 + 26 * Radio.amp).dp.toPx()) }
                .softShadow(CircleShape, if (c.dark) 18.dp else 12.dp, Aurora.glow(c, 0.6f))
                .clip(CircleShape).background(c.brand)
                // TalkBack утримувати не може — перемикає дотиком
                .semantics { contentDescription = if (talk) stop else say; role = Role.Button; onClick { if (Radio.talking && !Radio.keyBusy) latestFinish(true) else latestStart(); true } }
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
        ) { Icon(if (who != null && !talk) Lu.VolumeTwo else Lu.Mic, null, tint = c.onBrand, modifier = Modifier.size(50.dp)) }
        // Хтось не приєднався — можна покликати ще раз
        val waiting = Radio.peers.values.any { it.net == Radio.Net.Waiting }
        Box(Modifier.height(44.dp), contentAlignment = Alignment.BottomCenter) {
            // щойно кликали — показуємо, коли можна знову: раніше дотик просто «відмовляв»
            var left by remember { mutableStateOf(0L) }; var tap by remember { mutableStateOf(0) }
            LaunchedEffect(waiting, tap) { while (waiting) { left = (Radio.ringWait() + 999) / 1000; kotlinx.coroutines.delay(500) } }
            if (waiting && !talk) Text(if (left > 0) L("Покличемо ще раз за {0} с", left) else L("Покликати ще раз"), color = if (left > 0) c.secondary else c.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                modifier = Modifier.clip(Rd.s).clickable(enabled = left <= 0) { if (Radio.ringAgain()) Haptic.confirm(v) else Haptic.reject(v); tap++ }.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }
}

/** Навушники під'єднано: говорити можна дотиком до них, із заблокованим телефоном. */
@Composable
private fun KeyHint() {
    val c = LocalChat.current
    val v = LocalView.current
    var open by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 6.dp).clip(Rd.s).clickable { Haptic.tick(v); open = true }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lu.Headphones, null, tint = c.accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        Text(when {
            Radio.keyBusy && !Radio.talking -> L("Вмикається мікрофон навушника…")
            RadioKeys.enabled -> L("Стисніть навушник, щоб говорити")
            else -> L("Кнопка навушника")
        }, color = c.text, fontSize = 13.sp, maxLines = 2)
    }
    if (open) KeyDialog { open = false }
}

@Composable
internal fun KeyDialog(onClose: () -> Unit) {
    val c = LocalChat.current
    val v = LocalView.current
    DisposableEffect(Unit) { Radio.keyStop(); RadioKeys.testing = true; onDispose { RadioKeys.testing = false } }
    GlassDialog(onClose, { TextButton(onClose) { Text(L("Готово")) } }, title = { Text(L("Кнопка навушника")) }, text = {
        Column {
            ToggleItem(Lu.Headphones, L("Говорити дотиком до навушника"), L("Поки рація ввімкнена, кнопка керує нею, а не музикою. Телефон може бути заблокований."), RadioKeys.enabled, c.accent) { Haptic.tick(v); RadioKeys.enabled = it }
            ToggleItem(Lu.Mic, L("Закінчувати після паузи"), L("Три секунди тиші — і мікрофон вимикається сам"), RadioKeys.autoEnd, c.accent) { Haptic.tick(v); RadioKeys.autoEnd = it }
            if (RadioKeys.enabled) {
                Text(L("Один дотик — говорити або закінчити. Два — повторити останнє почуте. Три — покликати ще раз."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                val h = RadioKeys.heard
                Text(when (h?.second) {
                    null -> L("Перевірка: натисніть кнопку навушника зараз")
                    RadioKeys.Press.TALK -> L("Отримано: один дотик")
                    RadioKeys.Press.REPEAT -> L("Отримано: два дотики")
                    RadioKeys.Press.CALL -> L("Отримано: три дотики")
                } + (h?.let { " · ${it.first}" } ?: ""), color = if (h == null) c.text else LiveGreen, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
    })
}

/** Група: хто на зв'язку, хто говорить, у кого сідає телефон. */
@Composable
private fun Crew(ch: Chat) {
    val c = LocalChat.current
    val all = names(ch)
    val list = Radio.peers.entries.sortedWith(compareBy({ -it.value.net.ordinal }, { all[it.key] ?: "" }))
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        list.forEach { (uid, p) ->
            val dot = when (p.net) { Radio.Net.Live -> LiveGreen; Radio.Net.Connecting -> Color(0xFFE0A030); Radio.Net.Waiting -> c.secondary.copy(alpha = 0.4f) }
            val say = when { p.net == Radio.Net.Live -> L("На зв'язку"); p.net == Radio.Net.Connecting -> L("З'єднання…"); else -> L("Не приєднався(-лась)") }
            val name = all[uid] ?: L("Учасник")
            Row(Modifier.clip(Rd.s).background(if (p.talking) c.accent.copy(alpha = 0.22f) else c.secondary.copy(alpha = 0.10f))
                .semantics(mergeDescendants = true) { contentDescription = "$name: $say" }.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(6.dp))
                Text(name, color = c.text, fontSize = 13.sp, maxLines = 1)
                if (p.low) { Spacer(Modifier.width(6.dp)); Charge(p.battery, true) }
            }
        }
    }
}
