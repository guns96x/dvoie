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
internal object CallSoon { var wanted by mutableStateOf<Pair<String, Boolean>?>(null)
    /** «Потрібна допомога» зі сповіщення: чат і питання, на яке відповідаємо. */
    var sos by mutableStateOf<Pair<String, String>?>(null) }

object ChatJump {
    var pending by mutableStateOf<String?>(null)
    /** Куди щойно прийшли. Якщо воно вже грало — дограє й зупиниться: наступне в чаті потягло б екран за собою, геть від показаного. */
    @Volatile var landed: String? = null
    fun stopsAfter(id: String) = (landed == id).also { if (it) landed = null }
    /** Відкрили зі «Спогадів»: коли це було. Чат покаже «той самий день» і кнопку назад. */
    var memory = 0L
    /** Не лише показати [pending], а й одразу відповідати на нього. */
    var reply = false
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
