package ua.dvoie.chat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import ua.dvoie.chat.L
import java.io.File

/**
 * Меню скріпки: дві великі плитки (галерея з краєвидом стилю, камера) і три менші. Фото вибирають у системному виборі —
 * широкий доступ до галереї Google Play дає лише галереям, тож своєї сітки фото тут немає.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachSheet(onDismiss: () -> Unit, onMedia: (List<Uri>) -> Unit, onFile: () -> Unit, onLocation: () -> Unit = {},
                /** «Ім'я\\nномер» вибраного в телефонній книзі. */ onContact: ((String) -> Unit)? = null,
                onPlan: (() -> Unit)? = null, onLater: (() -> Unit)? = null) {                     // «Пізніше»: наступне повідомлення будь-якого типу — у свій час
    val ctx = LocalContext.current
    val c = LocalChat.current
    // rememberSaveable: поки відкрита камера, система могла вивантажити застосунок — без цього знімок губився
    var camUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) { onMedia(it); onDismiss() }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) { onMedia(listOf(u)); onDismiss() }
    }
    // Вибирає сама телефонна книга й дає нам лише цей один номер: дозволу на всі контакти не просимо
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.data?.let { u -> runCatching { ctx.contentResolver.query(u, arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
            ?.use { q -> if (q.moveToFirst()) contactText(q.getString(0), q.getString(1)) else null } }.getOrNull() }
        if (said != null) { onContact?.invoke(said); onDismiss() }
    }
    val camPerm = rememberAsk(L("Щоб зняти фото, потрібен доступ до камери")) { camUri?.let { camera.launch(it) } }
    fun openCamera() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        camUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(u)
        else camPerm(listOf(Manifest.permission.CAMERA))
    }

    val items = listOfNotNull(
        AttachItem(0, Lu.Images, L("Галерея"), L("Фото й відео")) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        AttachItem(0, Lu.Camera, L("Камера"), L("Зняти зараз")) { openCamera() },
        AttachItem(1, Lu.File, L("Файл")) { onDismiss(); onFile() }, AttachItem(1, Lu.MapPin, L("Геопозиція")) { onDismiss(); onLocation() },
        onLater?.let { AttachItem(1, Lu.Clock, L("Пізніше")) { onDismiss(); it() } },
        onPlan?.let { AttachItem(2, Lu.CalendarSearch, L("Коли зустрінемось?"), L("Кожен позначить, коли йому зручно")) { onDismiss(); it() } },
        onContact?.let { AttachItem(2, Lu.User, L("Контакт")) {
            runCatching { contact.launch(android.content.Intent(android.content.Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
                .onFailure { android.widget.Toast.makeText(ctx, L("На телефоні немає застосунку «Контакти»"), android.widget.Toast.LENGTH_SHORT).show() }
        } },
    )
    // Чи влазять слова в менші плитки (по три в рядок): міряємо самі підписи — мова, ширина екрана й розмір шрифту в кожного свої
    val room = with(LocalDensity.current) { ((minOf(LocalConfiguration.current.screenWidthDp, 640).dp - 48.dp) / 3 - 28.dp).toPx() }
    val ruler = rememberTextMeasurer(); val font = LocalTextStyle.current.merge(TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
    val tiles = items.all { it.row == 0 || it.sub != null || ruler.measure(it.label, font, maxLines = 1).size.width <= room }
    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // не влазять («Гео…», «Кон…») — звичайний список, де кожне слово видно цілком
            if (!tiles) items.forEachIndexed { n, x -> AttachPlate(n, x, Modifier.fillMaxWidth()) { AttachSide(x) } }
            else {
                // рядок — заввишки з найвищу плитку: висота була стала, і значок лягав на підпис («Коли зустрінемось?», 25.12.2026)
                for (r in 0..2) if (items.any { it.row == r }) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = if (r == 0) 132.dp else 92.dp), Arrangement.spacedBy(10.dp)) {
                    items.forEachIndexed { n, x -> if (x.row == r) { val side = r == 2 && x.sub != null
                        AttachPlate(n, x, Modifier.weight(if (n == 0) 1.62f else if (side) 2.1f else 1f).fillMaxHeight(), scenic = n == 0) { if (side) AttachSide(x) else AttachTall(x) } } }
                }
            }
        }
    }
}

private class AttachItem(/** Рядок плиток: 0 — великі, 1 — менші, 2 — нижній. */ val row: Int, val icon: ImageVector, val label: String, val sub: String? = null, val onClick: () -> Unit)

/** Контакт — звичайним текстом: номер у ньому натискається в усіх версіях, і його видно в пошуку. null — номера немає. */
internal fun contactText(name: String?, number: String?): String? {
    val n = number?.replace(Regex("[^+\\d() -]"), "")?.trim()?.ifEmpty { null } ?: return null
    return "👤 " + (name?.replace(Regex("[*_~`|\\n]"), " ")?.trim()?.take(80)?.ifEmpty { null }?.let { "$it\n" } ?: "") + n
}

/** Плитка меню: рівна поверхня під пальцем. З'являються одна за одною й пружно, під пальцем трохи втискаються. */
@Composable
private fun AttachPlate(order: Int, x: AttachItem, modifier: Modifier, scenic: Boolean = false, content: @Composable () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, spring(0.45f, 600f), label = "tile")
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(40L * order); rise.animateTo(1f, spring(0.62f, 420f)) }
    Box(
        modifier
            .graphicsLayer {
                val r = rise.value
                scaleX = press * (0.9f + 0.1f * r); scaleY = scaleX
                translationY = (1f - r) * 28.dp.toPx(); alpha = r.coerceIn(0f, 1f)
            }
            .clip(RoundedCornerShape(24.dp)).background(c.text.copy(alpha = 0.06f))
            .then(if (scenic && c.scenic) rememberScene(c, 0.1f) else Modifier)
            // під підписом краєвид гасне в колір панелі — текст читається в будь-якому стилі
            .then(if (scenic && c.scenic) Modifier.background(Brush.verticalGradient(0.3f to Color.Transparent, 0.95f to c.card.copy(alpha = 0.92f))) else Modifier)
            .clickable(src, androidx.compose.material3.ripple(), onClick = { Haptic.tick(view); x.onClick() })
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) { androidx.compose.runtime.CompositionLocalProvider(LocalScenic provides (scenic && c.scenic), content = content) }
}
private val LocalScenic = androidx.compose.runtime.compositionLocalOf { false }

/** Значок угорі, підпис унизу; між ними завжди є місце. */
@Composable
private fun AttachTall(x: AttachItem) = Column(Modifier.fillMaxHeight(), Arrangement.SpaceBetween) { AttachIcon(x, if (x.sub != null) 42 else 36); AttachText(x, if (x.sub != null) 16 else 14, Modifier.padding(top = 8.dp), 1) }

/** Значок збоку: широка плитка й рядок списку. */
@Composable
private fun AttachSide(x: AttachItem) = Row(Modifier.fillMaxHeight(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { AttachIcon(x, 40); AttachText(x, 15, Modifier.weight(1f, false), 2) }

@Composable
private fun AttachIcon(x: AttachItem, size: Int) { val c = LocalChat.current
    Box(Modifier.size(size.dp).clip(CircleShape).background(if (LocalScenic.current) c.card.copy(alpha = 0.82f) else c.accent.copy(alpha = if (c.dark) 0.20f else 0.12f)), contentAlignment = Alignment.Center) {
        Icon(x.icon, null, tint = c.accent, modifier = Modifier.size(if (size > 36) 22.dp else 19.dp)) }
}

@Composable
private fun AttachText(x: AttachItem, size: Int, modifier: Modifier, lines: Int) = Column(modifier) { val c = LocalChat.current
    Text(x.label, color = c.text, fontSize = size.sp, fontWeight = FontWeight.SemiBold, maxLines = lines, overflow = TextOverflow.Ellipsis)
    if (x.sub != null) Text(x.sub, color = c.secondary, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
}
