package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg

// Розумні дрібниці 2.23.2 (власник вибрав 22.12, design/proto/fx2.html): застосунок знає достатньо, щоб урятувати від маленької неприємності.
// Усе рахується на телефоні й лише підказує: нічого не змінює, не копіює й не надсилає саме.
object Smart {
    /**
     * Запис майже без звуку: мікрофон закрито, вимкнено чи зайнято. [samples] — гучність 0..1 (раз на 80 мс), [ms] — тривалість.
     * Шепіт — звичайне повідомлення, тому поріг низький і дивимось на найгучніші 5 %, а не на середнє.
     */
    fun tooQuiet(samples: List<Float>, ms: Long): Boolean {
        if (ms < 3_000 || samples.size < 20) return false
        val s = samples.drop(3).sorted()   // перші чверть секунди — клацання кнопки
        return s[(s.size * 0.95f).toInt().coerceAtMost(s.size - 1)] < QUIET && s.last() < QUIET * 3
    }
    const val QUIET = 0.012f   // гучність 1 = 12000 із 32767, тож це ≈ 150: закритий чи вимкнений мікрофон; тиха кімната — вже більше

    private val ads = Regex("^(utm_.*|fbclid|gclid|dclid|yclid|igsh|igshid|mc_cid|mc_eid|_ga|ref_src|feature)$", RegexOption.IGNORE_CASE)
    private val share = Regex("^(si|pp)$")   // «поділився» в YouTube і Spotify; на інших сайтах може щось значити

    /** Адреса без рекламних хвостів — щоб упізнати те саме посилання. Значущі параметри (товар, відео, час) лишаються. */
    fun linkKey(url: String): String {
        val u = url.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").removePrefix("www.").removePrefix("m.")
        val noHash = u.substringBefore('#').let { if (u.contains("#/") || u.contains("#!")) u else it }
        val path = noHash.substringBefore('?'); val q = noHash.substringAfter('?', "")
        val host = path.substringBefore('/').lowercase()
        val keep = q.split('&').filter { it.isNotEmpty() }.filterNot { p -> p.substringBefore('=').let { ads.matches(it) || (host.endsWith("youtube.com") || host == "youtu.be" || host.endsWith("spotify.com")) && share.matches(it) } }.sorted()
        return host + path.drop(host.length).trimEnd('/') + if (keep.isEmpty()) "" else "?" + keep.joinToString("&")
    }

    /** Останнє повідомлення цього чату з тим самим посиланням. Одноразове, капсули й відкладене не виказуємо. */
    fun sameLink(msgs: List<Msg>, url: String): Msg? {
        val k = linkKey(url)
        if (!k.contains('/')) return null   // лише головна сторінка сайту — це не «те саме посилання»
        return msgs.firstOrNull { m -> m.type == "text" && !m.once && !m.deleted && m.openAt == 0L && m.status > 0 && m.text?.contains(k.substringBefore('/'), true) == true &&
            Regex("""(https?://\S+|www\.\S+)""").findAll(m.text).any { linkKey(it.value.trimEnd('.', ',', ')', '!', '?')) == k } }
    }

    private fun digit(c: Char) = c in '0'..'9'

    /**
     * Номери з тексту (посилка, код, телефон) без часу, дат, цін із комами й посилань. Нулі на початку лишаються.
     * Число або ціле, або його немає: «15000грн» і «AB123-4567» — не номери, а не «1500» чи «4567». Один прохід, тож довжина тексту не важить.
     */
    fun numbers(text: String): List<String> {
        val s = text.replace(Regex("""(https?://|www\.)\S+"""), " "); val out = LinkedHashSet<String>(); val run = StringBuilder(); var i = 0; var spoiled = false
        fun flush() {
            var v = run.toString(); run.clear(); if (spoiled) { spoiled = false; return }
            if ('(' !in v) v = v.trimEnd(')') else if (')' !in v) v = v.replace("(", "") else if (v.first() == '(' && v.indexOf(')') == v.length - 1) v = v.substring(1, v.length - 1)
            if (v.count(::digit) in 4..32 && !year.matches(v)) out += v
        }
        while (i < s.length && out.size < 8) {
            if (!digit(s[i]) && !(s[i] == '(' && i + 1 < s.length && digit(s[i + 1]))) { flush(); i++; continue }
            var e = i; while (e < s.length && (digit(s[e]) || s[e] == '(' || s[e] == ')')) e++
            val before = s.getOrNull(i - 1); val after = s.getOrNull(e)
            val part = before != null && (before.isLetter() || before in ".,:/" && s.getOrNull(i - 2)?.let(::digit) == true) ||   // хвіст часу, дати, ціни чи артикулу
                after != null && (after.isLetter() || after in ".,:/" && s.getOrNull(e + 1)?.let(::digit) == true)                 // …або їхній початок
            // шматок із літерою впритул («…-78А», «AB123-…») псує весь код, до якого він прилип; коротке через пробіл («0671234567 5а») — окреме слово
            val letter = before?.isLetter() == true || after?.isLetter() == true
            if (letter && (e - i >= 4 || before == '-' && run.isNotEmpty() || after == '-')) spoiled = true
            if (part) { if (!spoiled) flush() } else {
                if (run.isEmpty()) { if (before == '+') run.append('+') } else run.append(before)
                run.append(s, i, e)
            }
            // далі — той самий номер, лише якщо між частинами рівно один пробіл чи дефіс
            i = e
            if (after != null && after in " \u00A0-" && s.getOrNull(e + 1)?.let { digit(it) || it == '(' } == true) i++ else flush()
        }
        flush()
        return out.take(8)
    }
    private val year = Regex("""(19|20)\d\d(-\d\d?){0,2}""")

    /** Номер блоками, щоб диктувати й переписувати: як розбив автор, а суцільний — по 3–4. */
    fun blocks(n: String): List<String> {
        val own = n.split(' ', '\u00A0', '-').filter { it.isNotEmpty() }
        if (own.size > 1) return own
        val v = own.firstOrNull() ?: return emptyList()
        if (v.length <= 5) return listOf(v)
        if (v.startsWith("+380") && v.length == 13) return listOf("+380", v.substring(4, 6), v.substring(6, 9), v.substring(9, 11), v.substring(11))
        if (v.length == 10 && v[0] == '0') return listOf(v.take(3), v.substring(3, 6), v.substring(6, 8), v.substring(8))
        return v.chunked(if (v.length % 4 == 0 || v.length > 9) 4 else 3)
    }

    /** Назва покупки для порівняння: регістр, зайві пробіли й різні апострофи не рахуються, а «1 л» і «2 л» — різне. */
    fun thing(s: String) = s.trim().lowercase().replace(Regex("[’ʼ‘`´]"), "'").replace(Regex("\\s+"), " ").trimEnd('.', ',')

    /** Де в списку вже є [name]: спершу серед некуплених. −1 — немає. */
    fun already(list: List<Pair<String, Boolean>>, name: String): Int {
        val k = thing(name); if (k.length < 2) return -1
        val open = list.indexOfFirst { !it.second && thing(it.first) == k }
        return if (open >= 0) open else list.indexOfFirst { thing(it.first) == k }
    }
}

/** Рядок-підказка під полем: слова й одна дія. */
@Composable
fun SmartBand(text: String, action: String, modifier: Modifier = Modifier, onAction: () -> Unit) {
    val c = LocalChat.current
    Row(modifier.fillMaxWidth().clip(Rd.s).background(c.accent.copy(alpha = 0.12f)).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = c.text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 9.dp))
        Text(action, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(Rd.s).clickable(onClick = onAction).padding(horizontal = 12.dp, vertical = 9.dp))
    }
}

/** «Показати цифри»: лише номер, на весь екран, великими цифрами. Решти листування не видно — телефон можна показати на пошті. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DigitsScreen(numbers: List<String>, secure: Boolean, onClose: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    var pick by remember { mutableStateOf(numbers.singleOrNull()) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = if (secure) androidx.compose.ui.window.SecureFlagPolicy.SecureOn else androidx.compose.ui.window.SecureFlagPolicy.Inherit)) {
        HideWhenLocked()
        Box(Modifier.fillMaxSize().background(c.bg).systemBarsPadding()) {
            Column(Modifier.align(Alignment.Center).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val n = pick
                if (n == null) {
                    Text(L("Який номер показати?"), color = c.secondary, fontSize = 16.sp); Spacer(Modifier.size(12.dp))
                    numbers.forEach { v -> Text(v, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(Rd.m).background(c.accent.copy(alpha = 0.12f)).clickable { Haptic.tick(view); pick = v }.padding(14.dp)) }
                } else {
                    var on by remember(n) { mutableIntStateOf(-1) }
                    val b = remember(n) { Smart.blocks(n) }
                    val size = when { b.maxOf { it.length } <= 5 -> 62.sp; else -> 44.sp }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics { contentDescription = n }) {
                        b.forEachIndexed { i, v -> Text(v, color = if (on == i) c.onAccent else c.text, fontSize = size, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, maxLines = 1,
                            modifier = Modifier.clip(Rd.m).background(if (on == i) c.accent else androidx.compose.ui.graphics.Color.Transparent).clickable { Haptic.tick(view); on = if (on == i) -1 else i }.padding(horizontal = 8.dp, vertical = 2.dp)) }
                    }
                    if (b.size > 1) Text(L("Торкніться частини номера, щоб виділити її"), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 18.dp))
                }
            }
            IconButton({ if (pick != null && numbers.size > 1) pick = null else onClose() }, Modifier.align(Alignment.TopStart).padding(8.dp)) { Icon(Lu.X, L("Закрити"), tint = c.text) }
        }
    }
}
