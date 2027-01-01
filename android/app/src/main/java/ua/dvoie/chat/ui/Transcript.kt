package ua.dvoie.chat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg

/** Стрибок до повідомлення в чаті (зі сповіщення чи «Медіа»): чат, відкрившись, гортає до [pending]. */
/**
 * Де людина зупинилась, гортаючи старе: вийшла глянути щось інше й повернулась — чат на тому самому місці, а не знову внизу. Лише в пам'яті, дві години,
 * і лише якщо в чаті нічого не додалось: переслала сюди фото чи відповіла зі сповіщення — хоче бачити саме це, тож тоді — унизу.
 */
internal object Spots {
    private class Spot(val id: String, val off: Int, val newest: String?, val at: Long)
    private val all = java.util.concurrent.ConcurrentHashMap<String, Spot>()
    fun keep(chat: String, id: String?, off: Int, newest: String?) { if (id == null) all.remove(chat) else all[chat] = Spot(id, off, newest, android.os.SystemClock.elapsedRealtime()) }
    fun of(chat: String, newest: String?): Pair<String, Int>? = all[chat]?.takeIf { it.newest == newest && android.os.SystemClock.elapsedRealtime() - it.at < 2 * 3_600_000L }?.let { it.id to it.off }
    fun clear() = all.clear()
}

/** Подзвонити, щойно відкриється чат: «Передзвонити» в сповіщенні, «Дзвінок» у профілі людини. Дозволи й екран — уже там. */
internal object CallSoon { var wanted by Soon<Pair<String, Boolean>>()
    /** «Потрібна допомога» зі сповіщення: чат і питання, на яке відповідаємо. */
    var sos by Soon<Pair<String, String>>() }

object ChatJump {
    private class Jump(val chat: String?, val id: String, val reply: Boolean, val memory: Long)
    /** Строк — як у решти прохань: повідомлення вже видалили, а прохання лишалось — і кожен наступний чат відкривався довше. */
    private var wish by Soon<Jump>()
    /** Показати повідомлення [id]; [reply] — одразу й відповідати на нього; [memory] — відкрили зі «Спогадів»: коли це було. */
    fun to(chat: String?, id: String, reply: Boolean = false, memory: Long = 0L) { wish = Jump(chat, id, reply, memory) }
    private fun of(chat: String) = wish?.takeIf { it.chat == null || it.chat == chat }
    fun id(chat: String) = of(chat)?.id
    fun reply(chat: String) = of(chat)?.reply == true
    fun memory(chat: String) = of(chat)?.memory ?: 0L
    fun done() { wish = null }
    /** Куди щойно прийшли. Якщо воно вже грало — дограє й зупиниться: наступне в чаті потягло б екран за собою, геть від показаного. */
    @Volatile var landed: String? = null
    fun stopsAfter(id: String) = (landed == id).also { if (it) landed = null }
}

/** Текст голосового, розшифрований ще до 2.20 (помічника ШІ прибрано, а збережене лишається); тап — згорнути/розгорнути. */
@Composable
fun TranscriptText(m: Msg, color: Color, modifier: Modifier = Modifier) {
    val t = m.transcript ?: return
    var open by remember(m.id) { mutableStateOf(true) }
    // довге натискання ловить уся смуга повідомлення (Bubble)
    Column(modifier.widthIn(max = 260.dp).clickable { open = !open }.padding(vertical = 2.dp)) {
        Text(L("Розшифровка"), color = color.copy(alpha = 0.6f), fontSize = 12.sp)
        Text(if (open || t.length <= 70) t else t.take(70) + "…", color = color, fontSize = 14.sp, lineHeight = 18.sp)
    }
}
