package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import ua.dvoie.chat.data.Repo
import java.io.File

/**
 * Шапка профілю як у Telegram: спершу акуратна кругла аватарка з ім'ям,
 * тап — розгортається на всю ширину в карусель фото (гортання, смужки-індикатори).
 * У власному профілі — додати фото з камери чи галереї, прибрати поточне.
 */
@Composable
fun ProfileHeader(
    name: String, sub: String, photos: List<String>, seed: String,
    editable: Boolean,
    /** 0..1 — наскільки сторінку прокручено: аватарка з підписами зменшується, значок фото зникає. */
    progress: () -> Float = { 0f },
    /** false — стрілку «назад» малює закріплена смужка над сторінкою (вона не їде разом зі скролом). */
    showBack: Boolean = true,
    onBack: () -> Unit,
) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var camUri by remember { mutableStateOf<Uri?>(null) }
    val pager = rememberPagerState { photos.size.coerceAtLeast(1) }

    fun upload(u: Uri) {
        busy = true
        scope.launch {
            val ok = Repo.setAvatar(u)
            busy = false
            if (!ok) android.widget.Toast.makeText(ctx, L("Не вдалося оновити фото"), android.widget.Toast.LENGTH_SHORT).show()
            else pager.scrollToPage(0)
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::upload) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) camUri?.let(::upload) }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) camUri?.let { camera.launch(it) } }
    fun shoot() {
        val f = File(File(ctx.cacheDir, "camera").apply { mkdirs() }, "avatar_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        camUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(u)
        else camPerm.launch(Manifest.permission.CAMERA)
    }

    val canExpand = photos.isNotEmpty()
    val photoMenu: @Composable () -> Unit = {
        DropdownMenu(menu, { menu = false }, containerColor = c.card) {
            DropdownMenuItem(text = { Text(L("Зробити фото")) }, leadingIcon = { Icon(Lu.Camera, null, tint = c.accent) },
                onClick = { menu = false; shoot() })
            DropdownMenuItem(text = { Text(L("Вибрати з галереї")) }, leadingIcon = { Icon(Lu.Images, null, tint = c.accent) },
                onClick = { menu = false; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
            if (photos.isNotEmpty()) DropdownMenuItem(
                text = { Text(if (expanded) L("Прибрати це фото") else L("Прибрати поточне фото"), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Lu.TrashTwo, null, tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    menu = false
                    val url = photos.getOrNull(if (expanded) pager.currentPage else 0) ?: return@DropdownMenuItem
                    scope.launch { Repo.removeAvatar(url) }
                })
        }
    }
    Box(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))) {
        if (expanded && canExpand) {
            // Розгорнута карусель фото
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
                    AsyncImage(photos[i], null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clickable { expanded = false })
                }
                Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(130.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))))
                if (photos.size > 1) Row(
                    Modifier.statusBarsPadding().padding(top = 6.dp, start = 10.dp, end = 10.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    repeat(photos.size) { i ->
                        Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (i == pager.currentPage) Color.White else Color.White.copy(alpha = 0.4f)))
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                    Text(name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, fontFamily = LocalDisplayFont.current)
                    if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
                }
            }
        } else if (c.layout != Layout.CLASSIC) {
            // Нові розкладки: ім'я велике й ліворуч, як заголовок; «Люди» — сяйво кольору людини, «Моменти» — плитка кольору стилю
            val lay = c.layout
            val tile = lay == Layout.MOMENTS
            val g = avatarGradient(seed)
            Column(
                Modifier.fillMaxWidth()
                    .then(if (lay == Layout.PEOPLE) Modifier.drawBehind {
                        drawRect(Brush.radialGradient(listOf(g.last().copy(alpha = 0.4f), g.first().copy(alpha = 0.12f), Color.Transparent),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.85f, 0f), radius = size.width))
                    } else Modifier)
                    .statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 62.dp, bottom = 12.dp)
                    .graphicsLayer { alpha = 1f - ((progress() - 0.4f) / 0.5f).coerceIn(0f, 1f) }
                    .then(if (tile) Modifier.clip(RoundedCornerShape(30.dp)).background(c.accent).padding(18.dp) else Modifier.padding(horizontal = 6.dp))
            ) {
                Box {
                    Box(Modifier.clip(CircleShape).clickable { if (canExpand) { expanded = true; Haptic.tick(view) } else if (editable) menu = true }) {
                        Avatar(name, photos.firstOrNull(), seed, 84.dp)
                        if (busy) Box(Modifier.size(84.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        }
                    }
                    if (editable) Box(Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 2.dp)) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(if (tile) c.textOut else c.accent).clickable { menu = true }, contentAlignment = Alignment.Center) {
                            Icon(Lu.Camera, L("Фото профілю"), tint = if (tile) c.accent else c.textOut, modifier = Modifier.size(16.dp))
                        }
                        photoMenu()
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(name, color = if (tile) c.textOut else c.text, fontFamily = LocalDisplayFont.current, fontWeight = FontWeight.Bold,
                    fontSize = if (lay == Layout.THUMB) 28.sp else 34.sp, lineHeight = if (lay == Layout.THUMB) 34.sp else 38.sp, letterSpacing = (-0.8).sp, maxLines = 2)
                if (sub.isNotBlank()) Text(sub, color = if (tile) c.textOut.copy(alpha = 0.7f) else c.secondary, fontSize = 14.5.sp, modifier = Modifier.padding(top = 4.dp))
            }
        } else {
            // Компактно: кругла аватарка з ім'ям
            Column(
                Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp, bottom = 18.dp)
                    .graphicsLayer {
                        // зменшується разом із підписами, «прилипаючи» до низу; наприкінці м'яко згасає
                        val p = progress().coerceIn(0f, 1f)
                        val s = 1f - 0.45f * p
                        scaleX = s; scaleY = s
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        alpha = 1f - ((p - 0.6f) / 0.4f).coerceIn(0f, 1f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    Box(Modifier.clip(CircleShape).clickable { if (canExpand) { expanded = true; Haptic.tick(view) } else if (editable) menu = true }) {
                        Avatar(name, photos.firstOrNull(), seed, 104.dp)
                        if (busy) Box(Modifier.size(104.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        }
                    }
                    // «Додати фото» — збоку на аватарці; під час прокрутки швидко зникає
                    if (editable) Box(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 2.dp)
                        .graphicsLayer { alpha = (1f - progress() * 3f).coerceIn(0f, 1f) }) {
                        Box(Modifier.size(34.dp).glass(CircleShape, strong = true, depth = 8.dp).clickable { menu = true },
                            contentAlignment = Alignment.Center) {
                            Icon(Lu.Camera, L("Фото профілю"), tint = c.accent, modifier = Modifier.size(17.dp))
                        }
                        photoMenu()
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(name, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = LocalDisplayFont.current)
                if (sub.isNotBlank()) Text(sub, color = c.secondary, fontSize = 14.sp)
            }
        }
        // Назад (якщо стрілку не закріплено над сторінкою)
        if (showBack && c.layout == Layout.THUMB) ThumbDockRegister(onBack) {}
        else if (showBack) Box(Modifier.statusBarsPadding().padding(6.dp).clip(CircleShape).background(if (expanded) Color(0x55000000) else Color.Transparent)) {
            IconButton(onBack) { Icon(Lu.ChevronLeft, L("Назад"), tint = if (expanded) Color.White else c.text) }
        }
        // У розгорнутій каруселі — керування фото вгорі праворуч
        if (editable && expanded && canExpand) Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(6.dp)) {
            Box(Modifier.clip(CircleShape).background(Color(0x55000000))) {
                IconButton({ menu = true }) { Icon(Lu.ImagePlus, L("Фото профілю"), tint = Color.White) }
            }
            photoMenu()
        }
    }
}

/** Плавне згортання шапки профілю під час прокрутки: 0 — розгорнуто, 1 — згорнуто. */
fun collapseOf(scrolledPx: Int, rangePx: Float): Float = (scrolledPx / rangePx).coerceIn(0f, 1f)

/**
 * Закріплена над сторінкою смужка: стрілка «назад» завжди на місці; коли шапку згорнуто —
 * з'являється м'який фон та ім'я поруч зі стрілкою.
 */
@Composable
fun PinnedBackBar(title: String, progress: () -> Float, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val base = Aurora.base(c)
    // «Під пальцем»: «назад» — у пульті внизу; згори лише ім'я, коли шапку згорнуто
    if (c.layout == Layout.THUMB) ThumbDockRegister(onBack) {}
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = ((progress() - 0.7f) / 0.3f).coerceIn(0f, 1f) }
            .background(Brush.verticalGradient(listOf(base, base.copy(alpha = 0.92f), base.copy(alpha = 0f)))))
        Row(Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (c.layout != Layout.THUMB) {
                Box(Modifier.size(if (c.layout != Layout.CLASSIC) 44.dp else 40.dp).then(if (c.layout != Layout.CLASSIC) Modifier.clip(CircleShape)
                    .background(if (c.layout == Layout.MOMENTS) c.inputBar else Color.White.copy(alpha = 0.08f)) else Modifier.glass(CircleShape, depth = 8.dp))
                    .clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
            }
            Text(title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, fontFamily = LocalDisplayFont.current,
                modifier = Modifier.graphicsLayer { alpha = ((progress() - 0.8f) / 0.2f).coerceIn(0f, 1f) })
        }
    }
}
