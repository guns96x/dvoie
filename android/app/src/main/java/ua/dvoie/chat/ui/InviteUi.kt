package ua.dvoie.chat.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Invite
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Repo

/** «Моє посилання»: QR для того, хто поруч, і посилання для того, хто далеко. Замість диктувати нікнейм по літерах. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyLinkSheet(onDismiss: () -> Unit) {
    val c = LocalChat.current; val ctx = LocalContext.current; val view = LocalView.current
    var nick by remember { mutableStateOf<String?>(null) }; var failed by remember { mutableStateOf(false) }; var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        nick = try { kotlinx.coroutines.withTimeoutOrNull(12_000) { Repo.myProfile() }?.username?.ifEmpty { null } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        failed = nick == null
    }
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(L("Моє посилання"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(L("Поруч — хай наведе камеру телефона. Далеко — надішліть посилання. Чат відкриється сам, навіть якщо Dvoie ще не встановлено."),
                color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            Column(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(28.dp)).background(Color.White).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val n = nick
                if (n != null) {
                    QrPicture(Invite.link(n), L("QR-код вашого посилання"), Modifier.fillMaxWidth())
                    Text("@$n", color = Color(0xFF1D1836), fontSize = spUpTo(18f, 1.3f), lineHeight = spUpTo(24f, 1.3f), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 12.dp))
                } else Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                    if (!failed) CircularProgressIndicator(color = Color(0xFF7C5CFF))
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(L("Немає зв'язку"), color = Color(0xFF1D1836), fontSize = 16.sp)
                        TextButton({ attempt++ }) { Text(L("Спробувати ще"), color = Color(0xFF7C5CFF)) }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            BigAction(Lu.ShareTwo, L("Надіслати посилання"), main = true, enabled = nick != null) { Haptic.tick(view); Metrics.count("invite_share"); inviteToDvoie(ctx, nick) }
            Spacer(Modifier.height(10.dp))
            BigAction(Lu.Copy, L("Скопіювати"), main = false, enabled = nick != null) {
                Haptic.confirm(view); Metrics.count("invite_copy")
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dvoie", Invite.link(nick.orEmpty())))
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, L("Посилання скопійовано"), Toast.LENGTH_SHORT).show()   // з Android 13 це показує сама система
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Велика кнопка на всю ширину: головна дія чи друга за важливістю. */
@Composable
internal fun BigAction(icon: ImageVector, text: String, main: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(modifier.widthIn(max = 420.dp).fillMaxWidth().clip(Rd.l).then(if (main && enabled) Modifier.background(c.brand) else Modifier.background(c.text.copy(alpha = 0.08f)))
        .clickable(enabled = enabled, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        val ink = if (!enabled) c.secondary else if (main) c.onBrand else c.text
        Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp))
        Text(text, color = ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Відкрили запрошення: хто це і чи починати чат. [route] — де людина зараз: до входу й профілю чекаємо. */
@Composable
fun InviteDialog(nav: NavController, route: String?) {
    val nick = Invite.asked.value ?: return
    if (route == null || route in setOf("signin", "boot", "setup") || !Agreement.ok()) return
    val c = LocalChat.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var who by remember(nick) { mutableStateOf<Repo.Profile?>(null) }
    var why by remember(nick) { mutableStateOf("") }   // "" — шукаємо; "me" — власне; "none" — такого немає; "net" — без зв'язку
    var attempt by remember(nick) { mutableIntStateOf(0) }; var busy by remember(nick) { mutableStateOf(false) }
    fun open(p: Repo.Profile) {
        if (busy) return; busy = true
        scope.launch {
            try {
                val id = Repo.openChatWith(p); Invite.done(ctx); Metrics.count("invite_chat")
                nav.navigate("chat/$id") { popUpTo("chats"); launchSingleTop = true }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Repo.logError("invite-open", e); why = "net" } finally { busy = false }
        }
    }
    LaunchedEffect(nick, attempt) {
        why = ""; who = null
        try {
            val p = Repo.byNick(nick)
            when {
                p == null -> why = "none"
                p.uid == Repo.uid -> why = "me"
                Repo.dao.chat(Repo.chatIdWith(p.uid)) != null -> open(p)   // уже листуємось — питати нема про що
                else -> who = p
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { why = "net" }
    }
    val p = who
    GlassDialog(
        onDismissRequest = { if (why == "net") Invite.later() else Invite.done(ctx) },
        title = { Text(if (p != null) L("Почати чат?") else L("Запрошення")) },
        text = {
            if (p != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.name, p.photo, p.uid, 56.dp); Spacer(Modifier.width(14.dp))
                Column {
                    Text(p.name.ifEmpty { "@" + p.username }, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("@${p.username}", color = c.accent, fontSize = 15.sp)
                }
            } else if (why.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = c.accent, strokeWidth = 2.5.dp); Spacer(Modifier.width(14.dp)); Text(L("Шукаємо @{0}…", nick))
            } else Text(when (why) {
                "me" -> L("Це ваше власне посилання. Надішліть його тому, з ким хочете листуватись.")
                "none" -> L("Людини з нікнеймом @{0} немає. Можливо, його змінено — попросіть нове посилання.", nick)
                else -> L("Немає зв'язку. Запрошення не пропаде — спробуйте, коли з'явиться інтернет.")
            })
        },
        confirmButton = {
            if (p != null) TextButton({ open(p) }, enabled = !busy) { Text(L("Почати чат")) }
            else if (why == "net") TextButton({ attempt++ }) { Text(L("Спробувати ще")) }
            else if (why.isNotEmpty()) TextButton({ Invite.done(ctx) }) { Text(L("Зрозуміло")) }
        },
        dismissButton = { if (p != null || why.isEmpty()) TextButton({ Invite.done(ctx) }) { Text(L("Не зараз")) } },
    )
}
