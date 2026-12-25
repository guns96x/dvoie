package ua.dvoie.chat.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import kotlin.math.max

/**
 * «Свій ритм» (власник вибрав 22.12, design/proto/fx2.html): вібрація сповіщень від однієї людини — та, яку настукали пальцем.
 * Телефон у кишені, а ви вже знаєте, хто пише. Живе лише на цьому телефоні; співрозмовник про це не дізнається.
 * Ритм — тривалості по черзі: вібрація, пауза, вібрація… (мс). Сам канал сповіщень робить [Sounds.channel].
 */
object Rhythm {
    const val BEATS = 12
    private fun sp(ctx: Context) = ctx.getSharedPreferences("sounds", Context.MODE_PRIVATE)

    fun get(ctx: Context, chatId: String?): List<Long> = if (chatId == null) emptyList() else parse(sp(ctx).getString("rhythm_$chatId", null))
    fun set(ctx: Context, chatId: String, r: List<Long>) { sp(ctx).edit().apply { if (r.isEmpty()) remove("rhythm_$chatId") else putString("rhythm_$chatId", r.joinToString(",")) }.apply() }

    /** Зіпсований запис — як без ритму: сповіщення важливіше. */
    internal fun parse(s: String?): List<Long> = s?.split(',')?.map { it.toLongOrNull() ?: return emptyList() }
        ?.takeIf { it.size % 2 == 1 && it.size <= BEATS * 2 - 1 && it.all { v -> v in 1..5_000 } } ?: emptyList()

    /** Ще один удар: [gap] після попереднього, тримали [hold]. */
    internal fun add(r: List<Long>, gap: Long, hold: Long): List<Long> {
        if ((r.size + 1) / 2 >= BEATS) return r
        return (if (r.isEmpty()) r else r + gap.coerceIn(45, 1_600)) + hold.coerceIn(60, 1_000)
    }

    /** Для системи: спершу пауза, далі ритм. */
    fun pattern(r: List<Long>): LongArray = longArrayOf(0) + r

    internal fun vibrate(v: Vibrator, r: List<Long>) { runCatching { v.vibrate(VibrationEffect.createWaveform(pattern(r), -1)) } }
}

/** Рядок у «Звуках» чату. */
@Composable
fun RhythmRow(chatId: String, name: String) {
    val ctx = LocalContext.current; val c = LocalChat.current
    var tick by remember { mutableIntStateOf(0) }; var edit by remember { mutableStateOf(false) }
    val r = remember(tick) { Rhythm.get(ctx, chatId) }
    Row(Modifier.fillMaxWidth().clickable { edit = true }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Lu.Vibrate, Color(0xFF7C5CFF)); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(L("Свій ритм"), color = c.text, fontSize = 16.sp)
            Text(if (r.isEmpty()) L("Звичайна вібрація") else L("Вібрує так, як ви настукали"), color = c.secondary, fontSize = 13.sp)
        }
        if (r.isNotEmpty()) TextButton({ Rhythm.set(ctx, chatId, emptyList()); tick++ }) { Text(L("Скинути")) }
    }
    if (edit) RhythmDialog(chatId, name) { edit = false; tick++ }
}

@Composable
private fun RhythmDialog(chatId: String, name: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalChat.current; val scope = rememberCoroutineScope()
    val vib = remember { Buzz.vibrator(ctx) }
    var r by remember { mutableStateOf(Rhythm.get(ctx, chatId)) }
    var end by remember { mutableStateOf(0L) }                        // коли скінчився останній удар
    val press = remember { Animatable(1f) }; val head = remember { Animatable(-1f) }   // головка програвання, мс; −1 — стоїть
    var playing by remember { mutableStateOf<Job?>(null) }
    fun quiet() { playing?.cancel(); playing = null; runCatching { vib.cancel() }; scope.launch { head.snapTo(-1f) } }
    fun play() {
        quiet(); val beats = r; val total = beats.sum().toFloat()
        playing = scope.launch { Rhythm.vibrate(vib, beats); head.snapTo(0f); head.animateTo(total, tween(total.toInt(), easing = LinearEasing)); head.snapTo(-1f); playing = null }
    }
    DisposableEffect(Unit) { onDispose { runCatching { vib.cancel() } } }
    GlassDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text(L("Свій ритм")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(L("Настукайте, як вібруватиме телефон, коли пише {0}. Довший дотик — довша вібрація.", name), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
                Canvas(Modifier.fillMaxWidth().height(44.dp).clip(Rd.m).background(c.accent.copy(alpha = .10f)).semantics { contentDescription = L("Ударів: {0} із {1}", (r.size + 1) / 2, Rhythm.BEATS) }) {
                    val pad = 10.dp.toPx(); val k = (size.width - pad * 2) / max(900f, r.sum().toFloat()); var x = pad; val now = head.value
                    r.forEachIndexed { i, v -> val w = v * k
                        if (i % 2 == 0) { val at = (x - pad) / k; val lit = now >= at && now < at + v
                            drawRoundRect(c.accent.copy(alpha = if (lit || now < 0f) 1f else .45f), Offset(x, size.height * .28f), Size(max(w, 3.dp.toPx()), size.height * .44f), CornerRadius(5.dp.toPx())) }
                        x += w }
                    if (now >= 0f) drawLine(c.text, Offset(pad + now * k, 0f), Offset(pad + now * k, size.height), 1.5.dp.toPx())
                }
                val full = (r.size + 1) / 2 >= Rhythm.BEATS
                Box(Modifier.fillMaxWidth().height(120.dp).graphicsLayer { scaleX = press.value; scaleY = press.value }.clip(Rd.l).background(if (full) c.accent.copy(alpha = .35f) else c.accent)
                    .semantics { role = Role.Button; contentDescription = L("Стукайте тут"); onClick { quiet(); r = Rhythm.add(r, 200, 120); true } }   // TalkBack: рівні удари
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val d = awaitFirstDown(); d.consume(); quiet()
                            if ((r.size + 1) / 2 >= Rhythm.BEATS) return@awaitEachGesture
                            val from = SystemClock.uptimeMillis(); scope.launch { press.animateTo(.94f, spring(.6f, 900f)) }
                            runCatching { vib.vibrate(VibrationEffect.createOneShot(1_000, VibrationEffect.DEFAULT_AMPLITUDE)) }
                            var up = false
                            try {
                                // довше за секунду — удар закінчується сам, як і вібрація
                                withTimeoutOrNull(1_000) { while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; e.consume(); if (!e.pressed) { up = true; break } } } ?: run { up = true }
                            } finally {
                                val now = SystemClock.uptimeMillis(); runCatching { vib.cancel() }
                                if (up) { r = Rhythm.add(r, from - end, now - from); end = now }
                                scope.launch { press.animateTo(1f, spring(.5f, 500f)) }
                            }
                        }
                    }, contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Lu.Vibrate, null, tint = c.onAccent, modifier = Modifier.size(30.dp)); Spacer(Modifier.height(6.dp))
                        Text(if (full) L("Досить: {0} ударів", Rhythm.BEATS) else L("Стукайте тут"), color = c.onAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ play() }, enabled = r.isNotEmpty()) { Text(L("Програти")) }
                    TextButton({ quiet(); r = emptyList() }, enabled = r.isNotEmpty()) { Text(L("Стерти")) }
                }
                if (!vib.hasVibrator()) Text(L("На цьому пристрої немає вібрації."), color = c.secondary, fontSize = 13.sp)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Скасувати")) } },
        confirmButton = { TextButton({ Rhythm.set(ctx, chatId, r); onDismiss() }) { Text(L("Готово")) } },
    )
}
