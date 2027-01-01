package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Groups
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo

/**
 * Питання, на яке відповідають одним дотиком — і просто зі сповіщення, не відкриваючи застосунок: «Усі цілі?», «Уже вдома?», «Зручно говорити?» чи своє «Купити хліба?» (24.12.2026).
 * Їде звичайним текстом, а вид — у `lp` ({"ask":"ok"}), як у «Коли зустрінемось?». Відповідь — звичайна реакція. Тож стара версія бачить зрозуміле повідомлення («поставте ✅»),
 * відповідає на нього так само, і нічого нового на сервері не треба. Хто ще мовчить, картка каже за складом групи.
 */
enum class Ask(val id: String, val icon: String, val emoji: List<String>) {
    OK("ok", "🫶", listOf("✅", "🆘")), HOME("home", "🏠", listOf("🏠", "🚗", "⏰")), TALK("talk", "📞", listOf("👍", "⏰", "🙏")), YES("yn", "❓", listOf("👍", "👎"));

    fun title(group: Boolean) = when (this) { OK -> if (group) L("Усі цілі?") else L("Усе гаразд?"); HOME -> L("Уже вдома?"); TALK -> L("Зручно говорити?"); YES -> L("Своє питання") }
    /** Що означає відповідь. */
    fun says(e: String) = when (this) {
        OK -> if (e == SOS) L("Потрібна допомога") else L("Усе гаразд")
        HOME -> when (e) { "🏠" -> L("Уже вдома"); "🚗" -> L("У дорозі"); else -> L("Ще не скоро") }
        TALK -> when (e) { "👍" -> L("Так, чекаю дзвінка"); "⏰" -> L("Трохи згодом"); else -> L("Зараз ні") }
        YES -> if (e == "👍") L("Так") else L("Ні")
    }
    /** Те саме — для вузької кнопки в сповіщенні. */
    fun brief(e: String) = when (this) { OK -> if (e == SOS) L("Допомога") else L("Гаразд"); HOME -> when (e) { "🏠" -> L("Вдома"); "🚗" -> L("Їду"); else -> L("Не скоро") }; TALK -> when (e) { "👍" -> L("Так"); "⏰" -> L("Згодом"); else -> L("Ні") }; YES -> says(e) }
    private fun hint() = when (this) {
        OK -> L("Поставте ✅, якщо все добре, або 🆘, якщо потрібна допомога."); HOME -> L("Поставте 🏠 — вдома, 🚗 — у дорозі, ⏰ — ще не скоро.")
        TALK -> L("Поставте 👍 — подзвоню, ⏰ — трохи згодом, 🙏 — зараз ні."); YES -> L("Поставте 👍 — так, 👎 — ні.")
    }
    /** Повідомлення: перший рядок — питання, останній — підказка для старих версій (у новій замість неї кнопки). */
    fun text(group: Boolean, own: String = "") = (if (this == YES) own.trim() else "$icon ${title(group)}") + "\n" + hint()
    val json get() = JSONObject().put("ask", id).toString()

    companion object {
        const val SOS = "🆘"
        fun parse(preview: String?): Ask? = if (preview == null || "\"ask\"" !in preview) null else runCatching { JSONObject(preview).optString("ask").let { k -> entries.firstOrNull { it.id == k } } }.getOrNull()
        fun of(m: Msg): Ask? = if (m.type == "text") parse(m.preview) else null
        /** Саме питання, без підказки для старих версій. */
        fun question(m: Msg, a: Ask, group: Boolean) = if (a != YES) "${a.icon} ${a.title(group)}" else m.text.orEmpty().let { if ('\n' in it) it.substringBeforeLast('\n') else it }
        /** Відповіді: людина → емодзі (лише ті, що є відповідями). У парі: моя під "me", співрозмовника — під "peer". */
        fun answers(m: Msg, a: Ask, group: Boolean): Map<String, String> = (if (group) Groups.reactions(m.rx) else m.reactionPeer?.let { mapOf("peer" to it) }.orEmpty())
            .plus(m.reactionMine?.let { mapOf("me" to it) }.orEmpty()).filterValues { it in a.emoji }
        /** Хто ще не відповів: без мене, без того, хто питає, без заблокованих (їм питання не йде) і без тих, хто відповів словами ([wrote]). */
        fun silent(m: Msg, a: Ask, people: List<Groups.Member>, wrote: Collection<String> = emptyList()): List<Groups.Member> { val said = answers(m, a, true).keys
            return people.filter { it.uid != (Repo.uid ?: "me") && it.uid != m.sender && it.uid !in said && it.uid !in wrote && it.role != "left" && !ua.dvoie.chat.data.Blocks.isBlocked(it.uid) } }
    }
}

/** Картка питання в бульбашці: відповіді кнопками, а в групі — хто що сказав і хто ще мовчить. */
@Composable
internal fun AskCard(m: Msg, a: Ask, out: Boolean, group: List<Groups.Member>?) {
    val c = LocalChat.current; val view = LocalView.current; val ink = if (out) c.textOut else c.text; val sub = if (out) c.subOut else c.metaIn
    val said = remember(m.rx, m.reactionMine, m.reactionPeer, a) { Ask.answers(m, a, group != null) }; val mine = said["me"]; val wrote by remember(m.id) { Repo.dao.repliers(m.chatId, m.id) }.collectAsState(initial = emptyList())
    // діалог — на рівні екрана, а не рядка стрічки: рядок зникає, щойно чат прокрутиться до нового повідомлення
    fun say(e: String) { if (e == Ask.SOS) CallSoon.sos = m.chatId to m.id else { Haptic.confirm(view); Repo.answer(m.id, e) } }
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp).width(264.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (!out) a.emoji.forEach { e -> val on = mine == e
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Rd.m).background(if (on) c.accent.copy(alpha = .22f) else ink.copy(alpha = .07f)).then(if (on) Modifier.border(1.5.dp, c.accent, Rd.m) else Modifier)
                .clickable(role = Role.Button) { say(e) }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(e, fontSize = 20.sp); Spacer(Modifier.width(11.dp)); Text(a.says(e), color = ink, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium) } }
        if (group == null) { if (out) Text(said["peer"]?.let { "$it ${a.says(it)}" } ?: if (wrote.isEmpty()) L("Чекаємо на відповідь") else L("Відповіли повідомленням"), color = if (said["peer"] == null) sub else ink, fontSize = if (said["peer"] == null) 14.sp else 17.sp, fontWeight = FontWeight.SemiBold) }
        else {
            a.emoji.forEach { e -> val who = said.filter { it.value == e }.keys.map { u -> if (u == "me") L("Ви") else memberName(group.firstOrNull { it.uid == u }) }
                if (who.isNotEmpty()) Text("$e ${who.joinToString(", ")}", color = ink, fontSize = 15.sp, fontWeight = if (e == Ask.SOS) FontWeight.Bold else FontWeight.Medium, lineHeight = 20.sp) }
            val words = wrote.filter { it !in said }.mapNotNull { u -> group.firstOrNull { it.uid == u } }
            if (words.isNotEmpty()) Text("💬 ${words.joinToString(", ") { memberName(it) }}", color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
            val wait = remember(said, group, wrote) { Ask.silent(m, a, group, wrote) }
            if (wait.isEmpty()) Text(if (out || mine != null) L("Відповіли всі") else L("Чекають лише на вас"), color = sub, fontSize = 14.sp) else {
                Text(L("Ще не відповіли: {0}", wait.joinToString(", ") { memberName(it) }), color = sub, fontSize = 14.sp, lineHeight = 19.sp)
                // згадка («@нік») звучить і в чаті «без звуку» — саме те, що треба
                if (out && said.isNotEmpty()) Text(L("Гукнути тих, хто мовчить"), color = if (out) c.textOut else c.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(Rd.s)
                    .clickable(role = Role.Button) { Haptic.confirm(view); Repo.sendText(m.chatId, wait.joinToString(" ") { if (it.username.isNotEmpty()) "@" + it.username else it.name.ifEmpty { L("Учасник") } } + " " + Ask.question(m, a, true), m.id) }.padding(vertical = 8.dp))
            }
        }
    }
}

/**
 * «Потрібна допомога»: реакція на питання й термінове повідомлення, а за бажанням — одразу й місце (без другого «надіслати»). Живе на екрані чату ([CallSoon.sos]).
 * Немає інтернету — кажемо прямо й пропонуємо 112: чекати на мережу в такій справі не можна. Де пишуть лише адміни, лишається сама реакція — її сервер приймає.
 */
@Composable
internal fun SosDialog(ch: ua.dvoie.chat.data.Chat, askId: String?, onDone: () -> Unit) {
    var where by rememberSaveable { mutableStateOf(false) }; val view = LocalView.current; val c = LocalChat.current; val ctx = androidx.compose.ui.platform.LocalContext.current
    if (where) { ua.dvoie.chat.geo.LocationSheet(ch.chatId, auto = true, onDismiss = onDone); return }
    val net by ua.dvoie.chat.data.Net.online.collectAsState(); val write = Groups.canSendTo(ch)
    fun call(place: Boolean) { Haptic.confirm(view); askId?.let { Repo.answer(it, Ask.SOS) }; if (write) Repo.sendText(ch.chatId, Ask.SOS + " " + L("Мені потрібна допомога"), askId, urgent = true, mode = false); if (place) where = true else onDone() }
    @Composable fun big(text: String, main: Boolean, onClick: () -> Unit) = Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(Rd.m).background(if (main) Color(0xFFE5383B) else c.text.copy(alpha = .09f)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) { Text(text, color = if (main) Color.White else c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    GlassDialog(onDismissRequest = onDone, title = { Text(L("Покликати на допомогу?")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (!net) L("Зараз немає інтернету: повідомлення піде, щойно з'явиться зв'язок. Не чекайте — дзвоніть.") else if (write) L("Піде в чат «{0}» терміновим — зі звуком навіть у тихому режимі, якщо там цього не вимкнули.", ch.peerName) else L("Писати тут можуть лише адміністратори, тож «🆘» побачать у картці питання."), color = c.secondary, fontSize = 15.sp, lineHeight = 20.sp)
        if (!net) big(L("Набрати 112"), true) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:112")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        if (write) big(L("Покликати й показати, де я"), net) { call(true) }; big(L("Лише покликати"), !write && net) { call(false) }
    } }, confirmButton = {}, dismissButton = { TextButton(onDone) { Text(L("Скасувати")) } })
}

/** «Спитати»: готові питання з відповіддю в один дотик і своє «так чи ні». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskSheet(group: Boolean, draft: String, onDismiss: () -> Unit, onSend: (text: String, preview: String) -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; var own by rememberSaveable { mutableStateOf(draft.take(300)) }
    fun send(a: Ask) { Haptic.confirm(view); ua.dvoie.chat.data.Metrics.count("ask_" + a.id); onSend(a.text(group, own), a.json); onDismiss() }
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SheetTitle(L("Спитати"))
            Text(if (group) L("Кожен відповість одним дотиком — просто зі сповіщення. Хто мовчить, буде видно.") else L("Відповідь — один дотик, просто зі сповіщення."), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 3.dp))
            for (a in listOfNotNull(Ask.OK, Ask.HOME, if (group) null else Ask.TALK)) Row(Modifier.fillMaxWidth().clip(Rd.m).background(c.text.copy(alpha = .06f)).clickable(role = Role.Button) { send(a) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(a.icon, fontSize = 25.sp); Spacer(Modifier.width(14.dp))
                Column { Text(a.title(group), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Text(a.emoji.joinToString(" · ") { a.says(it) }, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp) }
            }
            // своє питання — це поле: обведене й світліше за готові відповіді; великим шрифтом кнопка стає під ним, а підказка видна цілою
            val big = bigFont()
            val ask = @Composable { TextButton({ send(Ask.YES) }, enabled = own.isNotBlank()) { Text(L("👍 чи 👎"), fontSize = 16.sp) } }
            Column(Modifier.fillMaxWidth().clip(Rd.m).border(1.dp, c.accent.copy(alpha = .4f), Rd.m).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp)) { Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min = 44.dp).padding(vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(own, { own = it.take(300) }, Modifier.fillMaxWidth().semantics { contentDescription = L("Своє питання") }, textStyle = TextStyle(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accent), maxLines = 4,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                        decorationBox = { f -> if (own.isEmpty()) Hint(L("Своє: «Купити хліба?»"), 16f, c.secondary, if (big) 2 else 1); f() })
                }
                if (!big) ask()
            }; if (big) Box(Modifier.align(Alignment.End)) { ask() } }
        }
    }
}
