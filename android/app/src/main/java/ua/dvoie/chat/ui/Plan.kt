package ua.dvoie.chat.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * «Коли можемо всі» (ідея Astra, власник вибрав 23.12). Повідомлення з проміжком часу; кожен веде пальцем по смужці, коли йому зручно,
 * і картка сама знаходить спільне. Проміжок їде в `lp` звичайного повідомлення ({"plan":{s, n}}): стара версія показує просто текст.
 * Відповідь — службове `plan` {target, m}: маска по 15 хвилин. Час абсолютний, тож у різних поясах усе сходиться.
 * Нічого не планує й не ставить нагадувань — лише показує.
 */
data class Plan(val start: Long, val n: Int, val ans: Map<String, BigInteger>) {
    fun at(i: Int) = start + i * STEP
    /** Проміжки, зручні всім, хто відповів: [від, до) у кроках. */
    fun common(): List<IntRange> {
        if (ans.isEmpty()) return emptyList()
        val all = ans.values.reduce { a, b -> a.and(b) }; val out = ArrayList<IntRange>(); var from = -1
        for (i in 0..n) { val on = i < n && all.testBit(i); if (on && from < 0) from = i; if (!on && from >= 0) { out += from until i; from = -1 } }
        return out
    }
    companion object {
        const val STEP = 15 * 60_000L
        private const val MAX = 96
        fun json(start: Long, n: Int): String = JSONObject().put("plan", JSONObject().put("s", start).put("n", n)).toString()
        fun parse(preview: String?): Plan? = if (preview == null || "\"plan\"" !in preview) null else runCatching {
            val j = JSONObject(preview).getJSONObject("plan"); val n = j.getInt("n"); val s = j.getLong("s"); if (n !in 2..MAX || s <= 0) return null
            val a = j.optJSONObject("a"); Plan(s, n, a?.keys()?.asSequence()?.associateWith { mask(a.getString(it), n) }.orEmpty())
        }.getOrNull()
        private fun mask(hex: String, n: Int): BigInteger = if (hex.length > MAX / 4 || !hex.matches(Regex("[0-9a-f]+"))) BigInteger.ZERO else BigInteger(hex, 16).and(BigInteger.ONE.shiftLeft(n) - BigInteger.ONE)
        /** Записати відповідь [uid] (порожня маска — «не можу», теж відповідь). */
        fun answered(preview: String?, uid: String, hex: String): String? {
            val p = parse(preview) ?: return null; val root = JSONObject(preview!!); val j = root.getJSONObject("plan")
            j.put("a", (j.optJSONObject("a") ?: JSONObject()).put(uid, mask(hex, p.n).toString(16))); return root.toString()
        }
        /** Для надсилання: сама пропозиція без чужих відповідей. */
        fun bare(preview: String?): String? = parse(preview)?.let { json(it.start, it.n) } ?: preview
    }
}

private fun span(p: Plan, r: IntRange) = timeOf(p.at(r.first)) + "–" + timeOf(p.at(r.last + 1))

/** Картка під текстом повідомлення. [all] — скільки людей у розмові. */
@Composable
fun PlanCard(m: Msg, plan: Plan, out: Boolean, all: Int) {
    val c = LocalChat.current; val view = LocalView.current; val me = Repo.uid ?: "me"
    val ink = if (out) c.textOut else c.text; val sub = if (out) c.subOut else c.metaIn; val fill = if (out) c.textOut else c.accent
    val saved = plan.ans[me]
    var draft by remember(m.id) { mutableStateOf<BigInteger?>(null) }       // поки палець веде — ще не надіслано
    val mine = draft ?: saved ?: BigInteger.ZERO; val now by rememberUpdatedState(mine)
    val seen = if (draft != null) plan.copy(ans = plan.ans + (me to mine)) else plan
    val fit = seen.common().maxByOrNull { it.last - it.first }
    fun send(v: BigInteger) { draft = null; Haptic.confirm(view); Repo.planAnswer(m, v.toString(16)) }
    val put by rememberUpdatedState(::send)
    val full = BigInteger.ONE.shiftLeft(plan.n) - BigInteger.ONE
    val a = animateFloatAsState((fit?.first ?: 0).toFloat(), spring(.8f, 420f), label = "from"); val b = animateFloatAsState((fit?.let { it.last + 1 } ?: plan.n).toFloat(), spring(.8f, 420f), label = "to")
    Column(Modifier.padding(top = 8.dp).width(264.dp)) {
        val yes = L("Зручно весь час"); val no = L("Не можу")
        Canvas(Modifier.fillMaxWidth().height(46.dp).semantics(mergeDescendants = true) {
            contentDescription = L("Проведіть по смужці, коли вам зручно"); customActions = listOf(CustomAccessibilityAction(yes) { send(full); true }, CustomAccessibilityAction(no) { send(BigInteger.ZERO); true })
        }.pointerInput(m.id, plan.n) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                fun slot(x: Float) = (x / size.width * plan.n).toInt().coerceIn(0, plan.n - 1)
                val from = slot(d.position.x); val was = now; val on = !was.testBit(from); var last = -1; var cur = was   // не зі стану: швидкий рух скінчиться раніше, ніж екран перемалюється
                fun paint(to: Int) { if (to == last) return; last = to; Haptic.tick(view)
                    var v = was; for (i in minOf(from, to)..maxOf(from, to)) v = if (on) v.setBit(i) else v.clearBit(i); cur = v; draft = v }
                // гортали чат, а палець стояв на смужці — це не відповідь: чекаємо, куди поведуть
                var up = false; var side = false; var x = d.position.x
                while (!side && !up) { val p = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: return@awaitEachGesture; val go = p.position - d.position
                    if (!p.pressed) { if (p.isConsumed) return@awaitEachGesture; p.consume(); up = true }
                    else if (p.isConsumed || kotlin.math.abs(go.y) > viewConfiguration.touchSlop && kotlin.math.abs(go.y) >= kotlin.math.abs(go.x)) return@awaitEachGesture
                    else if (kotlin.math.abs(go.x) > viewConfiguration.touchSlop) { p.consume(); side = true; x = p.position.x } }
                paint(from); paint(slot(x))
                while (!up) { val p = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!p.pressed) { up = !p.isConsumed; p.consume(); break }; p.consume(); paint(slot(p.position.x)) }
                if (up) put(cur) else draft = null   // дотик забрала система — нічого не змінюємо
            }
        }) {
            val w = size.width / plan.n; val h = size.height; val top = h * .56f; val r = CornerRadius(3.dp.toPx())
            drawRoundRect(fill.copy(alpha = .16f), size = Size(size.width, top), cornerRadius = CornerRadius(8.dp.toPx()))
            for (i in 0 until plan.n) if (mine.testBit(i)) drawRect(fill.copy(alpha = .88f), Offset(i * w, 0f), Size(w + .6f, top))
            // скільком зручно — чим більше, тим щільніше
            val people = seen.ans.values
            for (i in 0 until plan.n) { val k = people.count { it.testBit(i) }; drawRoundRect(fill.copy(alpha = if (k == 0) .10f else .22f + .7f * k / maxOf(all, people.size)), Offset(i * w + .5f, top + 4.dp.toPx()), Size(w - 1f, h - top - 4.dp.toPx()), r) }
            if (fit != null) drawRoundRect(ink, Offset(a.value * w, top + 2.dp.toPx()), Size((b.value - a.value) * w, h - top - 2.dp.toPx()), CornerRadius(4.dp.toPx()), style = Stroke(1.6.dp.toPx()))
            // година — риска
            for (i in 1 until plan.n) if ((plan.at(i) / 60_000) % 60 == 0L) drawLine(ink.copy(alpha = .22f), Offset(i * w, 0f), Offset(i * w, top), 1f)
        }
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) { for (i in intArrayOf(0, plan.n / 2, plan.n)) Text(timeOf(plan.at(i)), color = sub, fontSize = 11.sp) }
        val said = seen.ans.size
        Text(when {
            said == 0 -> L("Проведіть по смужці, коли вам зручно")
            fit == null -> L("Спільного часу поки немає")
            said >= all -> L("Усім зручно: {0}", span(plan, fit))
            else -> L("Поки сходиться: {0}", span(plan, fit))
        }, color = ink, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Відповіли: {0} з {1}", said, all), color = sub, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
            val t = if (mine == full) no else yes
            Text(t, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(Rd.s).clickable { send(if (mine == full) BigInteger.ZERO else full) }.padding(horizontal = 8.dp, vertical = 8.dp))
        }
    }
}

/** Запропонувати час: день, проміжок, за бажанням — що робимо. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanSheet(onDismiss: () -> Unit, onSend: (text: String, preview: String) -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; val zone = ZoneId.systemDefault(); val today = LocalDate.now(zone)
    var day by rememberSaveable { mutableIntStateOf(0) }; var what by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableIntStateOf(24) }; var to by rememberSaveable { mutableIntStateOf(44) }      // пів години: 12:00–22:00
    fun ms(half: Int) = today.plusDays(day.toLong()).atStartOfDay(zone).plusMinutes(half * 30L).toInstant().toEpochMilli()
    fun hm(half: Int) = "%02d:%02d".format(java.util.Locale.ROOT, half / 2 % 24, half % 2 * 30)
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            SheetTitle(L("Коли зустрінемось?"))
            Box(Modifier.fillMaxWidth().clip(Rd.m).background(c.accent.copy(alpha = .10f)).padding(horizontal = 14.dp, vertical = 13.dp)) {
                BasicTextField(what, { what = it.take(80) }, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = Onest), cursorBrush = SolidColor(c.accent), modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner -> if (what.isEmpty()) Text(L("Що робимо? (можна не писати)"), color = c.secondary, fontSize = 16.sp); inner() })
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (d in 0..13) { val on = d == day; val date = today.plusDays(d.toLong())
                    val t = when (d) { 0 -> L("Сьогодні"); 1 -> L("Завтра"); else -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.forLanguageTag(ua.dvoie.chat.I18n.lang)) + " " + date.dayOfMonth }
                    Text(t, color = if (on) c.onAccent else c.text, fontSize = 14.sp, modifier = Modifier.clip(CircleShape).background(if (on) c.accent else c.accent.copy(alpha = .10f)).clickable { Haptic.tick(view); day = d }.padding(horizontal = 14.dp, vertical = 9.dp)) }
            }
            Column {
                Text(hm(from) + " – " + if (to == 48) "24:00" else hm(to), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                // круглі повзунки: стандартні рисочки губились, і не видно було, за що тягнути
                val knob = @Composable { Box(Modifier.size(26.dp).background(c.accent, CircleShape).border(3.dp, c.card, CircleShape)) }
                val span = remember { androidx.compose.material3.RangeSliderState(from.toFloat(), to.toFloat(), steps = 47, trackRange = 0f..48f) }
                RangeSlider(span, { r ->
                    val a = Math.round(r.start); val b = Math.round(r.endInclusive)
                    if (b - a >= 2 && (a != from || b != to)) { from = a; to = b; span.startValue = a.toFloat(); span.endValue = b.toFloat(); Haptic.tick(view) }
                }, colors = SliderDefaults.colors(activeTrackColor = c.accent, inactiveTrackColor = c.accent.copy(alpha = .2f), activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                    startThumb = { knob() }, endThumb = { knob() }, modifier = Modifier.semantics { contentDescription = L("Проміжок часу") })
                Text(L("Кожен позначить, коли йому зручно. Відповіді бачать усі в цій розмові."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Button({
                val s = ms(from); val n = ((ms(to) - s) / Plan.STEP).toInt()
                val line = L("Коли можемо? {0}, {1}–{2}", dayLower(dayLabelAhead(s)), hm(from), if (to == 48) "24:00" else hm(to))
                Haptic.confirm(view); onSend(if (what.isBlank()) line else what.trim() + "\n" + line, Plan.json(s, n)); onDismiss()
            }, enabled = ms(to) > System.currentTimeMillis(), colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(L("Запитати"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/** День уперед: «сьогодні», «завтра», «сб, 26 грудня». */
internal fun dayLabelAhead(ts: Long): String {
    val z = ZoneId.systemDefault(); val d = Instant.ofEpochMilli(ts).atZone(z).toLocalDate(); val now = LocalDate.now(z)
    return when (d) { now -> L("Сьогодні"); now.plusDays(1) -> L("Завтра"); else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMMM", java.util.Locale.forLanguageTag(ua.dvoie.chat.I18n.lang))) }
}
