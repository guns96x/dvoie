package ua.dvoie.chat.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Metrics

/**
 * «Що нового» (25.12.2026): одна картка над чатами після оновлення — і більше ніколи; далі — Налаштування → Застосунок. Новій людині не показуємо: для неї нове все.
 * Нова версія з помітними функціями → підняти [VC], переписати [items], а найважливіше зі старого лишити в [earlier]. Кожен рядок веде просто до речі, а не лише розповідає.
 */
internal object News {
    /** Версія, про яку розповідаємо. */
    const val VC = 84
    /** Показати картку. */
    val fresh = mutableStateOf(false)
    enum class Go { THEMES, CHAT, ASK, CARE, SIMPLE, LINK, WALL, SPACE, NONE }
    data class Item(val icon: ImageVector, val color: Color, val title: String, val text: String, val go: Go)

    fun init(ctx: Context) {
        val sp = ctx.getSharedPreferences("app", Context.MODE_PRIVATE); if (sp.getInt("news", 0) >= VC) return
        val updated = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { it.lastUpdateTime - it.firstInstallTime > 60_000 } }.getOrDefault(false)
        if (updated) fresh.value = true else seen(ctx)
    }
    fun seen(ctx: Context) { fresh.value = false; ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putInt("news", VC).apply() }

    fun items() = listOf(
        Item(Lu.Sun, Color(0xFF2F8FA8), L("Живий краєвид за чатом"), L("Озеро, північне сяйво, дощ за вікном: вісім тем рухаються самі, без звуку. Своє фото на тлі лишається як було."), Go.CHAT),
        Item(Lu.Palette, Color(0xFF7C5CFF), L("Теми на весь екран"), L("Торкніться плитки — тема розкриється. Утримайте — заграє."), Go.THEMES),
        Item(Lu.Image, Color(0xFFE5508C), L("Фон чату — один на двох"), L("Поставте фото, і його побачить і співрозмовник. У чаті потягніть шапку вниз → «Фон»."), Go.CHAT),
        Item(Lu.ScreenShare, Color(0xFF3A8DFF), L("Показ екрана під час дзвінка"), L("Кнопка «Показати екран» — просто в розмові."), Go.NONE),
        Item(Lu.BellOff, Color(0xFFF2B33D), L("Тиша від людини чи групи"), L("Сповіщення чату можна вимкнути зовсім: дійдуть лише дзвінки й «Потрібна допомога»."), Go.NONE),
        Item(Lu.Headphones, Color(0xFF2BB673), L("Рація з навушника"), L("Телефон у кишені: стисніть навушник і говоріть. У чаті потягніть шапку вниз → «Рація»."), Go.CHAT),
        Item(Lu.Sparkles, Color(0xFF6C5CE7), L("І ще"), L("Обірване фото, відео чи файл продовжується з того ж місця. «Онлайн», «друкує» й галочки надходять швидше."), Go.NONE),
    )
    /** Про що розповідали раніше: хто перестрибнув кілька версій, цього ще не бачив. */
    fun earlier() = listOf(
        Item(Lu.Speech, Color(0xFF7C5CFF), L("«Усі цілі?» — один дотик"), L("Спитайте групу чи людину: відповідають просто зі сповіщення, і видно, хто ще мовчить. У чаті потягніть шапку вниз → «Спитати»."), Go.ASK),
        Item(Lu.CircleCheck, Color(0xFF2BB673), L("«Мамо, ліки о 9:00»"), L("Спільне нагадування з підтвердженням: дізнаєтесь, якщо за пів години не зроблено."), Go.CARE),
        Item(Lu.Smile, Color(0xFFF2B33D), L("Простий вигляд"), L("Великі картки людей і кнопки дзвінка — для мами чи дідуся. Можна порадити просто в чаті."), Go.SIMPLE),
        Item(Lu.QrCode, Color(0xFF3A8DFF), L("Запрошення посиланням"), L("Надішліть посилання чи покажіть QR-код — чат відкриється сам."), Go.LINK),
        Item(Lu.Image, Color(0xFFE5508C), L("Своє фото на фоні"), L("Для однієї розмови або для всіх."), Go.WALL),
        Item(Lu.HardDrive, Color(0xFF3AA6B9), L("Місце на телефоні"), L("Що скільки займає — і одна кнопка, щоб звільнити."), Go.SPACE),
    )
}

@Composable
internal fun NewsCard(onOpen: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current; val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    AnimatedVisibility(News.fresh.value, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass(Rd.l, strong = true, depth = 10.dp).clickable(role = Role.Button) { Haptic.tick(view); Metrics.count("news_open"); News.seen(ctx); onOpen() }
            .padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.brand), contentAlignment = Alignment.Center) { Icon(Lu.Sparkles, null, tint = c.onBrand, modifier = Modifier.size(19.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(L("Dvoie оновився"), color = c.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold); Text(L("Живий краєвид за чатом, спільний фон і ще кілька речей"), color = c.secondary, fontSize = 13.5.sp, lineHeight = 18.sp) }
            IconButton({ Haptic.tick(view); News.seen(ctx) }) { Icon(Lu.X, L("Сховати"), tint = c.secondary, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Аркуш новинок разом із тим, куди він веде: до самої речі, а де її вмикають у чаті — до першої розмови. */
@Composable
internal fun NewsHost(nav: NavController, open: Boolean, onClose: () -> Unit) {
    var simple by rememberSaveable { mutableStateOf(false) }; var link by rememberSaveable { mutableStateOf(false) }
    if (simple) SimpleSheet { simple = false }
    if (link) MyLinkSheet { link = false }
    if (open) NewsSheet(onClose) { go -> when (go) {
        News.Go.ASK, News.Go.CHAT -> LastRows.get(ua.dvoie.chat.data.Repo.dao)?.firstOrNull { !it.chat.isGroup || ua.dvoie.chat.data.Groups.active(it.chat) }?.let { nav.navigate("chat/${it.chat.chatId}") }
        News.Go.CARE -> nav.navigate("notes"); News.Go.WALL, News.Go.THEMES -> nav.navigate("appearance"); News.Go.SPACE -> nav.navigate("space"); News.Go.SIMPLE -> simple = true; News.Go.LINK -> link = true; News.Go.NONE -> {} } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsSheet(onDismiss: () -> Unit, onGo: (News.Go) -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SheetTitle(L("Що нового"), Modifier.padding(start = 8.dp, bottom = 6.dp))
            val row = @Composable { i: News.Item -> val go = i.go != News.Go.NONE
                Row(Modifier.fillMaxWidth().clip(Rd.m).then(if (go) Modifier.clickable(role = Role.Button) { Haptic.tick(view); Metrics.count("news_" + i.go.name.lowercase()); onDismiss(); onGo(i.go) } else Modifier).heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(i.color), contentAlignment = Alignment.Center) { Icon(i.icon, null, tint = Color.White, modifier = Modifier.size(21.dp)) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { Text(i.title, color = c.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold); Text(i.text, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp) }
                    if (go) { Spacer(Modifier.width(6.dp)); More() }
                } }
            News.items().forEach { row(it) }
            Text(L("Раніше"), color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 2.dp).semantics { heading() })
            News.earlier().forEach { row(it) }
        }
    }
}
