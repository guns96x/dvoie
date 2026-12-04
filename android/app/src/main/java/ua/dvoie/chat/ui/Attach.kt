package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Фото й відео з галереї телефона — найновіші зверху (як у панелі вкладень Telegram). */
object Gallery {
    data class Item(val uri: Uri, val video: Boolean, val durationMs: Long)

    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasAccess(ctx: Context): Boolean {
        // У Google Play — лише системний вибір фото (широкий доступ до галереї Play дає тільки галереям)
        if (ua.dvoie.chat.BuildConfig.PLAY) return false
        fun g(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 34 -> g(Manifest.permission.READ_MEDIA_IMAGES) || g(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            Build.VERSION.SDK_INT >= 33 -> g(Manifest.permission.READ_MEDIA_IMAGES)
            else -> g(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    suspend fun recent(ctx: Context, limit: Int = 120): List<Item> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Item>()
        val proj = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, "duration")
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?"
        val args = arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(), MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString())
        runCatching {
            ctx.contentResolver.query(MediaStore.Files.getContentUri("external"), proj, sel, args,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val id = c.getLong(0)
                    val video = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    out += Item(ContentUris.withAppendedId(base, id), video, if (video) c.getLong(2) else 0)
                }
            }
        }
        out
    }
}

/**
 * Панель вкладень: камера першою, далі недавні фото й відео сіткою з номерами вибору,
 * кнопки «Галерея» й «Файл», «Надіслати (N)».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachSheet(onDismiss: () -> Unit, onMedia: (List<Uri>) -> Unit, onFile: () -> Unit, onLocation: () -> Unit = {},
                onEdit: ((Uri) -> Unit)? = null,
                onLater: (() -> Unit)? = null,                       // «Пізніше»: наступне повідомлення будь-якого типу — у свій час
                onMediaLater: ((List<Uri>) -> Unit)? = null) {       // вибрані фото/відео — відкласти
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    var access by remember { mutableStateOf(Gallery.hasAccess(ctx)) }
    var items by remember { mutableStateOf<List<Gallery.Item>>(emptyList()) }
    val picked = remember { mutableStateListOf<Uri>() }
    var camUri by remember { mutableStateOf<Uri?>(null) }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = Gallery.hasAccess(ctx) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) { onMedia(it); onDismiss() }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) { onMedia(listOf(u)); onDismiss() }
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) camUri?.let { camera.launch(it) }
    }
    fun openCamera() {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        camUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(u)
        else camPerm.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(access) { if (access) items = Gallery.recent(ctx) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            // Android 14: дано доступ лише до вибраних фото — пропонуємо змінити.
            val partial = android.os.Build.VERSION.SDK_INT >= 34 && access &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED
            if (partial) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(c.list)
                    .clickable { perm.launch(Gallery.permissions()) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(L("Видно лише вибрані вами фото"), color = c.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(L("Змінити"), color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.heightIn(min = 140.dp, max = 470.dp)) {
                if (!access && ua.dvoie.chat.BuildConfig.PLAY) {
                    // Play: дві великі плитки — камера й системний вибір фото/відео
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(
                            Triple(Lu.Camera, L("Камера")) { openCamera() },
                            Triple(Lu.Images, L("Фото й відео")) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        ).forEach { (icon, label, go) ->
                            Column(
                                Modifier.weight(1f).height(120.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(c.accent, c.accent2)))
                                    .clickable { Haptic.tick(view); go() },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                            ) {
                                Icon(icon, null, tint = Color.White, modifier = Modifier.size(34.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else if (!access) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(L("Покажу ваші останні фото й відео тут, щоб надсилати в один тап"), color = c.secondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            L("Дозволити доступ до фото"), color = Color.White, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(c.brand).clickable { perm.launch(Gallery.permissions()) }
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                } else LazyVerticalGrid(
                    columns = GridCells.Fixed(3), contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    item {
                        Box(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(c.accent, c.accent2)))
                                .clickable { Haptic.tick(view); openCamera() },
                            contentAlignment = Alignment.Center
                        ) { Icon(Lu.Camera, L("Камера"), tint = Color.White, modifier = Modifier.size(36.dp)) }
                    }
                    items(items, key = { it.uri.toString() }) { g ->
                        val n = picked.indexOf(g.uri)
                        val sc by androidx.compose.animation.core.animateFloatAsState(if (n >= 0) 0.86f else 1f, label = "pk")
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(c.list)
                            .clickable {
                                Haptic.tick(view)
                                if (n >= 0) picked.remove(g.uri) else if (picked.size < 10) picked.add(g.uri)
                            }
                        ) {
                            AsyncImage(g.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().scale(sc).clip(RoundedCornerShape(8.dp)))
                            if (g.video) Text(durText(g.durationMs), color = Color.White, fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x99000000)).padding(horizontal = 4.dp, vertical = 1.dp))
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                                    .background(if (n >= 0) c.accent else Color(0x33000000))
                                    .border(2.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) { if (n >= 0) Text("${n + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
            }
            // Вибрали фото — замість ряду дій (де поруч «Геолокація») велика кнопка «Надіслати»:
            // так не промахнешся по сусідній кнопці.
            if (picked.isNotEmpty()) {
                val single = picked.singleOrNull()?.takeIf { u -> items.firstOrNull { it.uri == u }?.video != true }
                Row(
                    // висота як у ряду дій — вікно не «стрибає», коли з'являється кнопка
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 30.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(c.list).clickable { Haptic.tick(view); picked.clear() },
                        contentAlignment = Alignment.Center
                    ) { Icon(Lu.X, L("Скасувати вибір"), tint = c.secondary, modifier = Modifier.size(22.dp)) }
                    if (single != null && onEdit != null) Box(
                        Modifier.size(52.dp).clip(CircleShape).background(c.list).clickable { Haptic.tick(view); onDismiss(); onEdit(single) },
                        contentAlignment = Alignment.Center
                    ) { Icon(Lu.Pencil, L("Редагувати"), tint = c.accent, modifier = Modifier.size(22.dp)) }
                    if (onMediaLater != null) Box(
                        Modifier.size(52.dp).clip(CircleShape).background(c.list)
                            .clickable { Haptic.tick(view); onMediaLater(picked.toList()); onDismiss() },
                        contentAlignment = Alignment.Center
                    ) { Icon(Lu.Clock, L("Надіслати пізніше"), tint = c.accent, modifier = Modifier.size(22.dp)) }
                    Row(
                        Modifier.weight(1f).height(52.dp).softShadow(RoundedCornerShape(26.dp), 10.dp, c.accent.copy(alpha = 0.4f))
                            .clip(RoundedCornerShape(26.dp)).background(c.brand)
                            .clickable { Haptic.confirm(view); onMedia(picked.toList()); onDismiss() },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Lu.SendHorizontal, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(L("Надіслати · {0}", picked.size), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                AttachAction(Lu.Images, L("Галерея"), listOf(Color(0xFF7C5CFF), Color(0xFFB45BF2))) {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                AttachAction(Lu.File, L("Файл"), listOf(Color(0xFF3A8DFF), Color(0xFF6FD6FF))) { onDismiss(); onFile() }
                AttachAction(Lu.MapPin, L("Геолокація"), listOf(Color(0xFF2BB673), Color(0xFF6EE7A8))) { onDismiss(); onLocation() }
                if (onLater != null) AttachAction(Lu.Clock, L("Пізніше"), listOf(Color(0xFFFF8A3D), Color(0xFFFFC46B))) { onDismiss(); onLater() }
            }
        }
    }
}

@Composable
private fun AttachAction(icon: ImageVector, label: String, g: List<Color>, onClick: () -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable { Haptic.tick(view); onClick() }.padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(Brush.linearGradient(g)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = c.text, fontSize = 13.sp)
    }
}