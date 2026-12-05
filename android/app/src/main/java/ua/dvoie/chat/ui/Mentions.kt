package ua.dvoie.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.dvoie.chat.data.Groups

/**
 * Згадки в групі: «@нікнейм» (нікнейм унікальний і без пробілів). Окремого поля в повідомленні немає —
 * старі й нові версії бачать той самий текст; підсвічування й «згадали вас» — за текстом.
 */
object Mentions {
    /** @ не після літери/цифри (щоб пошта name@mail.com не була згадкою). */
    val regex = Regex("""(?<![\p{L}\p{N}_.@])@([A-Za-z0-9_.]{2,32})""")

    /** Чи згадано [username] у тексті. */
    fun mentions(text: String?, username: String?): Boolean {
        if (text.isNullOrEmpty() || username.isNullOrEmpty()) return false
        return regex.findAll(text).any { it.groupValues[1].trimEnd('.').equals(username, ignoreCase = true) }
    }

    /** Що набирають після «@» у кінці поля (null — згадку зараз не набирають). */
    fun query(text: String): String? {
        val m = Regex("""(?<![\p{L}\p{N}_.@])@([A-Za-z0-9_.]{0,32})$""").find(text) ?: return null
        return m.groupValues[1]
    }

    /** Замінити набране «@…» в кінці на «@нікнейм ». */
    fun insert(text: String, username: String): String {
        val q = query(text) ?: return text
        return text.dropLast(q.length + 1) + "@" + username + " "
    }

    fun candidates(members: List<Groups.Member>, me: String?, q: String): List<Groups.Member> =
        members.filter { it.uid != me && it.username.isNotEmpty() }
            .filter { q.isEmpty() || it.username.contains(q, true) || it.name.contains(q, true) }
            .take(8)
}

/** Рядок підказок над полем: тап — вставити згадку. */
@Composable
fun MentionBar(people: List<Groups.Member>, onPick: (Groups.Member) -> Unit) {
    if (people.isEmpty()) return
    val c = LocalChat.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        people.forEach { p ->
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(c.card).clickable { onPick(p) }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(p.name.ifEmpty { p.username }, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("  @" + p.username, color = c.secondary, fontSize = 13.sp)
            }
        }
    }
}

