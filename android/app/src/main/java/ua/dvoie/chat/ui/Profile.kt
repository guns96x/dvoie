package ua.dvoie.chat.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.material3.CircularProgressIndicator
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
import coil3.compose.AsyncImage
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
    // rememberSaveable: поки відкрита камера, система могла вивантажити застосунок — без цього знімок губився
    var camUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Uri?>(null) }
    val pager = rememberPagerState { photos.size.coerceAtLeast(1) }

    val app = ctx.applicationContext
    fun upload(u: Uri) {
        busy = true
        // не в межах екрана: вийшли з профілю, поки вантажиться, — і фото мовчки не змінювалось
        Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val ok = runCatching { Repo.setAvatar(u) }.getOrDefault(false)
            busy = false
            if (!ok) android.widget.Toast.makeText(app, L("Не вдалося оновити фото"), android.widget.Toast.LENGTH_LONG).show()
            else scope.launch { pager.scrollToPage(0) }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::upload) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) camUri?.let(::upload) }
    val camPerm = rememberAsk(L("Щоб зняти фото, потрібен доступ до камери")) { camUri?.let { camera.launch(it) } }
    fun shoot() {
        val f = File(File(ctx.cacheDir, "camera").apply { mkdirs() }, "avatar_${System.currentTimeMillis()}.jpg")
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        camUri = u
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(u)
        else camPerm(listOf(Manifest.permission.CAMERA))
    }

    val canExpand = photos.isNotEmpty()
    val photoMenu: @Composable () -> Unit = {
        GlassMenu(menu, { menu = false }, containerColor = c.card) {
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
                    Repo.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
                        if (!runCatching { Repo.removeAvatar(url) }.getOrDefault(false)) android.widget.Toast.makeText(app, L("Не вдалося прибрати фото: немає зв'язку"), android.widget.Toast.LENGTH_LONG).show()
                    }
                })
        }
    }
    Box(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.85f, stiffness = 380f))) {
        if (c.scenic && !expanded) Spacer(Modifier.matchParentSize().then(rememberScene(c, if (c.horizon) .12f else .20f, .90f)))
        if (expanded && canExpand) {
            // Розгорнута карусель фото
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                var trying by remember { mutableStateOf(false) }   // притримали — приміряємо аватарку
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !trying) { i ->
                    AsyncImage(photos[i], null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); try { do { val e = awaitPointerEvent(PointerEventPass.Initial) } while (e.changes.any { it.pressed }) } finally { trying = false } } }
                            .combinedClickable(onLongClickLabel = L("Приміряти аватарку"), onLongClick = { trying = true; Haptic.long(view) }, onClick = { expanded = false }))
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
                    if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, lineHeight = 19.sp)
                }
                TryAvatar(trying, name, photos.getOrNull(pager.currentPage), seed)
            }
        } else {
            // Компактно: кругла аватарка з ім'ям
            Column(
                Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp, bottom = 18.dp)
                    .graphicsLayer {
                        // зменшується разом із підписами, «прилипаючи» до низу; згасає, лише коли ім'я вже видно в смужці вгорі ([PinnedBackBar]):
                        // раніше воно тьмяніло з 60 %, а вгорі з'являлось із 80 % — між ними людини на екрані не було
                        val p = progress().coerceIn(0f, 1f)
                        val s = 1f - 0.35f * p
                        scaleX = s; scaleY = s
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        alpha = 1f - ((p - 0.78f) / 0.22f).coerceIn(0f, 1f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    val face = if (bigFont(1.5f)) 84.dp else 104.dp   // великий шрифт: місце потрібніше написам
                    Box(Modifier.clip(CircleShape).clickable(enabled = canExpand || editable) { if (canExpand) { expanded = true; Haptic.tick(view) } else if (editable) menu = true }) {
                        Avatar(name, photos.firstOrNull(), seed, face)
                        if (busy) Box(Modifier.size(face).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        }
                    }
                    // «Додати фото» — збоку на аватарці; під час прокрутки швидко зникає
                    val seen by remember { androidx.compose.runtime.derivedStateOf { progress() < 0.33f } }   // прозора кнопка не має ловити дотики
                    if (editable && (seen || menu)) Box(Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 2.dp)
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
                if (sub.isNotBlank()) Text(sub, color = c.secondary, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
        // Назад (якщо стрілку не закріплено над сторінкою)
        if (showBack) Box(Modifier.statusBarsPadding().padding(6.dp).clip(CircleShape).background(if (expanded) Color(0x55000000) else Color.Transparent)) {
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
fun PinnedBackBar(title: String, progress: () -> Float, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = LocalChat.current
    val base = Aurora.base(c)
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = ((progress() - 0.5f) / 0.2f).coerceIn(0f, 1f) }
            .background(Brush.verticalGradient(0f to base, 0.88f to base, 1f to base.copy(alpha = 0f))))
        Row(Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            // null — екран-вкладка нижньої панелі (Налаштування): «Назад» там зайве (аудит 07.12)
            if (onBack != null) {
                Box(Modifier.size(40.dp).glass(CircleShape, depth = 8.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Icon(Lu.ChevronLeft, L("Назад"), tint = c.text, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
            } else Box(Modifier.height(40.dp).padding(start = 8.dp))
            Text(title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, fontFamily = LocalDisplayFont.current,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = ((progress() - 0.58f) / 0.2f).coerceIn(0f, 1f) })
        }
    }
}
