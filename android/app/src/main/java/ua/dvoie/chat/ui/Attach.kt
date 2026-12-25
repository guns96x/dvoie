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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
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

    GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AttachTile(0, 1.62f, 132, Lu.Images, L("Галерея"), L("Фото й відео"), scenic = true) {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                AttachTile(1, 1f, 132, Lu.Camera, L("Камера"), L("Зняти зараз")) { openCamera() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AttachTile(2, 1f, 92, Lu.File, L("Файл")) { onDismiss(); onFile() }
                AttachTile(3, 1f, 92, Lu.MapPin, L("Геопозиція")) { onDismiss(); onLocation() }
                if (onLater != null) AttachTile(4, 1f, 92, Lu.Clock, L("Пізніше")) { onDismiss(); onLater() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onPlan != null) AttachTile(5, 2.1f, 76, Lu.CalendarSearch, L("Коли зустрінемось?"), L("Кожен позначить, коли йому зручно")) { onDismiss(); onPlan() }
                if (onContact != null) AttachTile(6, 1f, 76, Lu.User, L("Контакт")) {
                    runCatching { contact.launch(android.content.Intent(android.content.Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
                        .onFailure { android.widget.Toast.makeText(ctx, L("На телефоні немає застосунку «Контакти»"), android.widget.Toast.LENGTH_SHORT).show() }
                }
            }
        }
    }
}

/** Контакт — звичайним текстом: номер у ньому натискається в усіх версіях, і його видно в пошуку. null — номера немає. */
internal fun contactText(name: String?, number: String?): String? {
    val n = number?.replace(Regex("[^+\\d() -]"), "")?.trim()?.ifEmpty { null } ?: return null
    return "👤 " + (name?.replace(Regex("[*_~`|\\n]"), " ")?.trim()?.take(80)?.ifEmpty { null }?.let { "$it\n" } ?: "") + n
}

/** Плитка меню: рівна поверхня, значок у кружку, підпис. З'являються одна за одною й пружно, під пальцем трохи втискаються. */
@Composable
private fun RowScope.AttachTile(order: Int, weight: Float, height: Int, icon: ImageVector, label: String, sub: String? = null,
                                scenic: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, spring(0.45f, 600f), label = "tile")
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(40L * order); rise.animateTo(1f, spring(0.62f, 420f)) }
    val surface = c.text.copy(alpha = 0.06f)
    Box(
        Modifier.weight(weight).height(height.dp)
            .graphicsLayer {
                val r = rise.value
                scaleX = press * (0.9f + 0.1f * r); scaleY = scaleX
                translationY = (1f - r) * 28.dp.toPx(); alpha = r.coerceIn(0f, 1f)
            }
            .clip(RoundedCornerShape(24.dp)).background(surface)
            .then(if (scenic && c.scenic) rememberScene(c, 0.1f) else Modifier)
            // під підписом краєвид гасне в колір панелі — текст читається в будь-якому стилі
            .then(if (scenic && c.scenic) Modifier.background(Brush.verticalGradient(0.3f to Color.Transparent, 0.95f to c.card.copy(alpha = 0.92f))) else Modifier)
            .clickable(src, androidx.compose.material3.ripple(), onClick = { Haptic.tick(view); onClick() })
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Box(Modifier.size(if (sub != null) 42.dp else 36.dp).clip(CircleShape)
            .background(if (scenic && c.scenic) c.card.copy(alpha = 0.82f) else c.accent.copy(alpha = if (c.dark) 0.20f else 0.12f)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(if (sub != null) 22.dp else 19.dp))
        }
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(label, color = c.text, fontSize = if (sub != null) 16.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = c.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
