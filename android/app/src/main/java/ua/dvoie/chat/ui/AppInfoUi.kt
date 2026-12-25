package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Feedback

const val SITE = "https://dvoie-chat-1611.web.app"
/** Вихідний код Dvoie. AGPL-3.0 вимагає код саме тієї версії, яку людина має: мітки vX.Y.Z — тут, архів — на сайті (/source.html). */
const val SOURCE_URL = "https://github.com/guns96x/dvoie"

/**
 * Запрошення системним «Поділитися». Посилання — особисте (data/Invite.kt): одним дотиком відкриває чат із вами, а в кого Dvoie немає — веде в Google Play
 * і відкриває чат після встановлення. [username] ще не знаємо (немає зв'язку) — просто сайт.
 */
fun inviteToDvoie(ctx: android.content.Context, username: String?) {
    val text = if (username.isNullOrEmpty()) L("Запрошую до Dvoie — приватного месенджера для близьких: наскрізне шифрування, без реклами.") + "\n" + SITE
        else L("Пишіть мені в Dvoie — приватному месенджері для близьких. Натисніть, і чат відкриється:") + "\n" + ua.dvoie.chat.data.Invite.link(username)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching {
        ctx.startActivity(Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, ua.dvoie.chat.MainActivity::class.java))))
    }.onFailure { ua.dvoie.chat.data.Repo.logError("invite", it) }
}

/** «Оцінити в Google Play»: сторінка застосунку в магазині. Без спливних прохань — лише коли людина сама натисне. */
fun rateInPlay(ctx: android.content.Context) {
    val id = ctx.packageName
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")).setPackage("com.android.vending")) }
        .recoverCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$id"))) }
        .onFailure { ua.dvoie.chat.data.Repo.logError("rate", it) }
}

/** Налаштування → «Ідеї та помилки»: людина пише, що покращити, що зламалось або чого бракує. */
@Composable
fun FeedbackSettings() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Feedback.open ?: Feedback.Kind.IDEA) }
    LaunchedEffect(Unit) { Feedback.open = null }
    var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }   // поворот екрана стирав написане
    var tech by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }

    Text(L("Опишіть, що варто покращити, чого бракує або що не працює. Ми читаємо всі звернення та враховуємо їх у планах."),
        color = c.secondary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 30.dp, end = 30.dp, top = 12.dp))
    SettingsGroup(null) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Feedback.Kind.entries.forEach { k ->
                Text(k.title, color = if (kind == k) Color.White else c.text, fontSize = 14.sp, textAlign = TextAlign.Center,
                    fontWeight = if (kind == k) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f).clip(Rd.s).background(if (kind == k) c.brand else SolidColor(c.list))
                        .clickable { kind = k; sent = false }.padding(vertical = 9.dp))
            }
        }
        BasicTextField(text, { text = it; sent = false }, Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            textStyle = TextStyle(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accent),
            decorationBox = { inner ->
                if (text.isEmpty()) Text(when (kind) {
                    Feedback.Kind.IDEA -> L("Яку функцію додати або що покращити?")
                    Feedback.Kind.BUG -> L("Що сталося, коли та які дії цьому передували?")
                    Feedback.Kind.OTHER -> L("Ваша думка")
                }, color = c.secondary, fontSize = 16.sp)
                inner()
            })
        RowDivider()
        ToggleItem(Lu.Wrench, L("Додати технічні дані"), L("Модель телефону, версія, остання помилка — без листування"),
            tech, Color(0xFF8E8BA6)) { tech = it }
    }
    SettingsGroup(null) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !busy && text.isNotBlank()) {
            busy = true
            scope.launch {
                runCatching { Feedback.send(kind, text, tech) }
                    .onSuccess { got -> sent = true; text = ""
                        Toast.makeText(ctx, if (got) L("Дякуємо! Повідомлення отримано") else L("Збережено. Надішлемо, щойно з'явиться інтернет"), Toast.LENGTH_LONG).show() }
                    .onFailure { ua.dvoie.chat.data.Repo.logError("feedback", it); Toast.makeText(ctx, L("Не вдалося надіслати. Спробуйте ще раз трохи згодом"), Toast.LENGTH_LONG).show() }
                busy = false
            }
        }.padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(if (sent) L("✓ Надіслано — дякуємо!") else L("Надіслати"), color = if (text.isNotBlank() || sent) c.accent else c.secondary,
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Компоненти з відкритим кодом і їхні ліцензії (вимога Apache 2.0, SIL OFL, ISC, AGPL). */
private val licenses = listOf(
    L("libsignal (протокол Signal)") to "AGPL-3.0 · Signal Messenger, LLC",
    "WebRTC (stream-webrtc-android)" to "BSD-3-Clause / Apache-2.0",
    "Firebase Android SDK" to "Apache-2.0 · Google",
    "AndroidX, Jetpack Compose, CameraX, Media3, Room, WorkManager" to "Apache-2.0 · Google",
    "Google Tink" to "Apache-2.0", "Guava" to "Apache-2.0",
    "Kotlin, kotlinx, gRPC, Gson, Dagger" to "Apache-2.0", "Protocol Buffers, RE2/J" to "BSD-3-Clause · Google",
    "Coil" to "Apache-2.0", "Lottie" to "Apache-2.0 · Airbnb", "Haze" to "Apache-2.0 · Chris Banes",
    "SQLCipher" to "BSD-3-Clause · © ZETETIC LLC",
    "MapLibre Native" to "BSD-2-Clause · MapLibre contributors", "OkHttp, Okio" to "Apache-2.0 · Square",
    L("Мапи — MapTiler") to L("© MapTiler · дані карт © учасники OpenStreetMap (ODbL)"),
    "Lucide Icons" to "ISC", "Material Symbols" to "Apache-2.0 · Google",
    L("Шрифти Onest, Lora, Playfair Display, Oswald, Exo 2, IBM Plex Mono") to "SIL Open Font License 1.1",
    "Emoji2, EmojiPicker" to "Apache-2.0", "Emojibase" to "MIT · Miles Johnson; Unicode CLDR",
    L("GIF і стікери — KLIPY") to L("за умовами KLIPY API"),
    L("Каталог стікерів — Noto Emoji Animation") to L("CC BY 4.0 · Google; змінено: стиснуто JSON"),
)

@Composable
fun LicensesSettings() {
    val c = LocalChat.current
    val ctx = LocalContext.current
    SettingsGroup(null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(L("Dvoie — відкритий код (GNU AGPL-3.0)"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(if (SOURCE_URL.isNotEmpty()) SOURCE_URL else L("Посилання на код з'явиться тут після публікації репозиторію"),
                color = c.secondary, fontSize = 13.sp, modifier = if (SOURCE_URL.isNotEmpty()) Modifier.clickable {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) } } else Modifier)
        }
    }
    SettingsGroup(null) {
        licenses.forEachIndexed { i, (name, lic) ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp)) {
                Text(name, color = c.text, fontSize = 15.sp)
                Text(lic, color = c.secondary, fontSize = 13.sp)
            }
            if (i < licenses.size - 1) RowDivider()
        }
    }
    SettingsGroup(null) {
        SettingsItem(Lu.ExternalLink, L("Повні тексти ліцензій"), "$SITE/licenses.html", Color(0xFF3A8DFF)) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$SITE/licenses.html"))) }
        }
        SettingsItem(Lu.ExternalLink, L("Код цієї версії"), "$SITE/source.html", Color(0xFF2BB673), divider = false) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$SITE/source.html"))) }
        }
    }
    Spacer(Modifier.size(8.dp))
}

/** Видалення акаунта (вимога Google Play): запит на сервер + стирання на телефоні + вихід. */
@Composable
fun DeleteAccountDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val c = LocalChat.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    GlassDialog(onDismissRequest = { if (!busy) onDismiss() }, containerColor = c.card,
        title = { Text(L("Видалити акаунт?")) },
        text = {
            Text(L("Листування на цьому телефоні буде видалено одразу, а профіль, нікнейм і службові дані на сервері — протягом 30 днів. ") +
                L("Співрозмовники збережуть те, що вже отримали. Скасувати буде неможливо."), color = c.secondary)
        },
        confirmButton = {
            TextButton({
                busy = true
                scope.launch {
                    val r = runCatching { ua.dvoie.chat.data.Repo.requestAccountDeletion() }
                    busy = false
                    if (r.isSuccess) onDone()
                    else android.widget.Toast.makeText(ctx, L("Не вдалося зв'язатися із сервером, дані не видалено. Перевірте інтернет і спробуйте ще раз."), android.widget.Toast.LENGTH_LONG).show()
                }
            }, enabled = !busy) { Text(L("Видалити"), color = Color(0xFFE5484D), fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text(L("Скасувати")) } })
}
