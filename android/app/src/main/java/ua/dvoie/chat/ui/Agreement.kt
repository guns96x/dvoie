package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Угода користувача й політика конфіденційності: показуються при першому вході (і знову, якщо [VERSION] зросла).
 * Повні тексти — на сайті: terms.html, privacy.html (hosting/). Тут — коротко головне + згода.
 */
object Agreement {
    const val VERSION = 1
    val accepted = mutableIntStateOf(0)
    fun init(ctx: Context) { accepted.intValue = ctx.getSharedPreferences("agreement", Context.MODE_PRIVATE).getInt("v", 0) }
    fun ok() = accepted.intValue >= VERSION
    fun accept(ctx: Context) {
        ctx.getSharedPreferences("agreement", Context.MODE_PRIVATE).edit().putInt("v", VERSION).putLong("at", System.currentTimeMillis()).apply()
        accepted.intValue = VERSION
    }
}

@Composable
fun AgreementScreen() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    var agree by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var stats by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(ua.dvoie.chat.data.Metrics.enabled.value) }
    fun open(page: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$SITE/$page"))) }

    Box(Modifier.fillMaxSize().background(c.card)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(36.dp))
            Text(L("Ласкаво просимо до Dvoie"), color = c.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, fontFamily = LocalDisplayFont.current)
            Spacer(Modifier.height(8.dp))
            Text(L("Перед початком — коротко про правила й ваші дані."), color = c.secondary, fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(20.dp))
            listOf(
                "🔒" to L("Повідомлення, дзвінки й файли захищено наскрізним шифруванням. Сервер Dvoie не може їх прочитати, а листування зберігається лише на ваших телефонах."),
                "👤" to L("Для входу використовується акаунт Google: ім'я, пошта, фото профілю. Нікнейм і фото бачать ті, з ким ви листуєтесь."),
                "📊" to L("Анонімна статистика: використання функцій і швидкодія. Без вмісту повідомлень і контактів. Її можна вимкнути нижче або в налаштуваннях."),
                "⚖️" to L("Заборонено: незаконний вміст, насильство, експлуатація дітей, шахрайство, переслідування, спам. Не передавайте через Dvoie державну таємницю й службову інформацію з обмеженим доступом."),
            ).forEach { (e, t) ->
                Row(Modifier.padding(bottom = 14.dp)) {
                    Text(e, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                    Text(t, color = c.text, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Link(L("Угода користувача")) { open("terms.html") }
                Link(L("Політика конфіденційності")) { open("privacy.html") }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { stats = !stats }.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Checkbox(stats, { stats = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                Text(L("Допомагати покращувати Dvoie анонімною статистикою"), color = c.text, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 13.dp))
            }
            Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { agree = !agree }.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Checkbox(agree, { agree = it }, colors = CheckboxDefaults.colors(checkedColor = c.accent))
                Text(L("Мені є 16 років, я прочитав(ла) і приймаю Угоду користувача та Політику конфіденційності"), color = c.text, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 13.dp))
            }
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(Rd.l).background(if (agree) c.brand else SolidColor(c.list))
                .clickable(enabled = agree) { ua.dvoie.chat.data.Metrics.setEnabled(stats); Agreement.accept(ctx) }.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(L("Приймаю й продовжую"), color = if (agree) c.onBrand else c.secondary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun Link(t: String, onClick: () -> Unit) {
    val c = LocalChat.current
    Text(t, color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(Rd.s).background(c.list).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp))
}
