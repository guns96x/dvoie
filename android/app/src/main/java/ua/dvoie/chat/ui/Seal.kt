package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * «Печатка» — власний знак людини (малюнок пальцем або фото), який одним дотиком
 * ставиться на повідомлення, як печатка на листі. Створюється й міняється в «Темах і кольорах» → «Печатка».
 * На повідомленні — невеликий відбиток на куточку бульбашки; співрозмовник отримує картинку разом із сигналом
 * (зашифровано, як і все), і зберігає її за хешем у files/seals.
 */
object Seal {
    /** Змінюється після збереження/видалення — щоб екрани перемалювались. */
    val version = mutableIntStateOf(0)
    // Більша роздільність: фото детальні, на 320/160 px дрібниці розпливались
    private const val SIDE = 512
    private const val SEND_SIDE = 224
    private const val MAX_BYTES = 120_000

    fun file(ctx: Context) = File(ctx.filesDir, "seal.png")
    fun has(ctx: Context) = file(ctx).exists()
    private fun dir(ctx: Context) = File(ctx.filesDir, "seals").apply { mkdirs() }
    fun validHash(h: String) = h.length == 16 && h.all { it in '0'..'9' || it in 'a'..'f' }
    fun cached(ctx: Context, hash: String): File? = if (validHash(hash)) File(dir(ctx), "$hash.webp") else null

    /** Зберегти нову печатку: вписуємо в квадрат із прозорим тлом. */
    fun save(ctx: Context, src: Bitmap) {
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val k = minOf(SIDE.toFloat() / src.width, SIDE.toFloat() / src.height)
        val w = (src.width * k).toInt().coerceAtLeast(1); val h = (src.height * k).toInt().coerceAtLeast(1)
        android.graphics.Canvas(out).drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), (SIDE - w) / 2f, (SIDE - h) / 2f,
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        file(ctx).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        version.intValue++
    }

    fun remove(ctx: Context) { file(ctx).delete(); version.intValue++ }

    fun preview(ctx: Context): ImageBitmap? = file(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }

    /** Що надіслати: зменшена копія (WebP) і її хеш. Свою копію теж кладемо в кеш, щоб відбиток малювався однаково. */
    fun packed(ctx: Context): Pair<String, ByteArray>? {
        val src = file(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } ?: return null
        val small = Bitmap.createScaledBitmap(src, SEND_SIDE, SEND_SIDE, true)
        @Suppress("DEPRECATION")
        val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val bytes = ByteArrayOutputStream().also { small.compress(fmt, 85, it) }.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        cached(ctx, hash)?.takeIf { !it.exists() }?.writeBytes(bytes)
        return hash to bytes
    }

    /** Печатка співрозмовника: перевіряємо, що це справді невелика картинка, і кладемо в кеш. */
    fun store(ctx: Context, hash: String, bytes: ByteArray) {
        val f = cached(ctx, hash) ?: return
        if (bytes.size > MAX_BYTES || f.exists()) return
        if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return
        f.writeBytes(bytes)
    }

    /** Кругла обрізка (для фото). */
    fun circle(src: Bitmap): Bitmap {
        val s = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.BitmapShader(src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-(src.width - s) / 2f, -(src.height - s) / 2f) })
            }
        }
        android.graphics.Canvas(out).drawCircle(s / 2f, s / 2f, s / 2f, p)
        return out
    }

    /** Фото з галереї — зменшене одразу під час читання й повернуте, як знімали; файла немає чи він зіпсований — null (раніше застосунок падав). */
    fun decode(ctx: Context, uri: Uri): Bitmap? = ImageEdit.load(ctx, uri, 1024)

    private val stamps = android.util.LruCache<String, ImageBitmap>(48)
    fun forget() = stamps.evictAll()
    /** Відбиток для бульбашки. З пам'яті: файл розпаковувався в потоці екрана щоразу, коли повідомлення в'їжджало на екран. */
    fun stamp(ctx: Context, hash: String): ImageBitmap? = stamps.get(hash) ?: cached(ctx, hash)?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }?.also { stamps.put(hash, it) }
}

/** Відбиток печатки на повідомленні: трохи навскіс, щойно поставлений — «притискається» з легкою пружиною. */
@Composable
fun SealStamp(hash: String, fresh: Boolean, size: Dp = 46.dp, tilt: Float = -12f) {
    val ctx = LocalContext.current
    val img = remember(hash) { Seal.stamp(ctx, hash) } ?: return
    val press = remember(hash) { Animatable(if (fresh) 1.9f else 1f) }
    val alpha = remember(hash) { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(hash) {
        if (fresh) {
            launch { alpha.animateTo(1f, androidx.compose.animation.core.tween(180)) }
            press.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f))
        }
    }
    // requiredSize: відбиток «висить» над бульбашкою в рядку нульової висоти — звичайний size його б сплющив
    Image(img, L("Печатка"), Modifier.requiredSize(size).graphicsLayer {
        scaleX = press.value; scaleY = press.value; rotationZ = tilt; this.alpha = alpha.value * 0.95f
    })
}

// =====================================================================
//  Екран «Печатка»
// =====================================================================

@Composable
fun SealScreen(nav: NavController) {
    val c = LocalChat.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val ver = Seal.version.intValue
    val current = remember(ver) { Seal.preview(ctx) }
    var drawing by remember { mutableStateOf(false) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Seal.decode(ctx, uri)?.let { Seal.save(ctx, Seal.circle(it)); true } ?: false }.getOrDefault(false) }
            if (!ok) Toast.makeText(ctx, L("Не вдалося відкрити фото"), Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().auroraStatic(c)) {
        ScreenHeader(L("Печатка"), { nav.back() })
        if (drawing) {
            SealDrawPad(onDone = { bmp ->
                drawing = false
                if (bmp != null) scope.launch {
                    if (!withContext(Dispatchers.IO) { runCatching { Seal.save(ctx, bmp) }.isSuccess }) Toast.makeText(ctx, L("Не вдалося зберегти печатку"), Toast.LENGTH_LONG).show()
                }
            })
            return@Column
        }
        Column(Modifier.fillMaxSize().fadeNav().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(12.dp))
            // печатки ще немає — коло менше: найбільшим на екрані було порожнє місце
            Box(Modifier.size(if (current != null) 180.dp else 112.dp).clip(CircleShape).glass(CircleShape, strong = true, depth = 10.dp), contentAlignment = Alignment.Center) {
                if (current != null) MetalSeal(current, Modifier.size(150.dp).graphicsLayer { rotationZ = -8f }.semantics { contentDescription = L("Ваша печатка") })
                // порожнє коло з самим текстом виглядало як незавантажена картинка — лінійний значок, як в інших порожніх станах
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Icon(Lu.Stamp, null, tint = c.secondary, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(5.dp))
                    FitText(L("Ще немає"), 13f, 10f, 1.2f, androidx.compose.material3.LocalTextStyle.current.copy(color = c.secondary))
                }
            }
            Text(
                L("Ваш особистий знак, який можна поставити на повідомлення одним дотиком. ") +
                    L("Торкніться повідомлення: печатка буде першою в рядку реакцій. Співрозмовник побачить її на бульбашці."),
                color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp)
            )
            Column(Modifier.fillMaxWidth().glass(Rd.m, strong = true, depth = 8.dp)) {
                SealRow(Lu.Pencil, L("Намалювати пальцем")) { Haptic.tick(view); drawing = true }
                SealRow(Lu.Image, L("Взяти з фото")) { Haptic.tick(view); pickPhoto.launch("image/*") }
                if (current != null) SealRow(Lu.TrashTwo, L("Прибрати печатку"), danger = true) { Haptic.tick(view); Seal.remove(ctx) }
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }
}

@Composable
private fun SealRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalChat.current
    val tint = if (danger) c.danger else c.accent
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(14.dp))
        Text(title, color = if (danger) tint else c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (!danger) More()
    }
}

/** Полотно для малювання печатки пальцем. Прозоре тло; зайві поля довкола малюнка обрізаються. */
@Composable
private fun SealDrawPad(onDone: (Bitmap?) -> Unit) {
    val c = LocalChat.current
    val view = LocalView.current
    val inks = listOf(c.accent, Color(0xFFB3261E), Color(0xFF1B1B1F), Color(0xFF2F80ED), Color(0xFFD4A017))
    var ink by remember { mutableStateOf(inks[0]) }
    val strokes = remember { mutableStateListOf<Pair<Color, List<Offset>>>() }
    var cur by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val widthDp = 7.dp

    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(320.dp).clip(Rd.l).background(Color.White.copy(alpha = if (c.dark) 0.92f else 1f))
            .border(1.dp, c.divider, Rd.l)) {
            Canvas(Modifier.fillMaxSize().onSizeChanged { area = it }.pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { cur = listOf(it) },
                    onDrag = { ch, _ -> cur = cur + ch.position },
                    onDragEnd = { if (cur.size > 1) strokes.add(ink to cur); cur = emptyList() },
                )
            }) {
                val w = widthDp.toPx()
                fun draw(pts: List<Offset>, col: Color) {
                    if (pts.size < 2) return
                    val p = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                    drawPath(p, col, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                strokes.forEach { (col, pts) -> draw(pts, col) }
                draw(cur, ink)
            }
            if (strokes.isEmpty() && cur.isEmpty()) Text(L("Малюйте тут"), color = Color(0xFF9A98B0), fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            inks.forEach { col ->
                Box(Modifier.size(34.dp).clip(CircleShape).background(col)
                    .border(if (col == ink) 3.dp else 0.dp, c.text, CircleShape).clickable { Haptic.tick(view); ink = col })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton({ onDone(null) }) { Text(L("Скасувати"), color = c.secondary) }
            TextButton({ strokes.removeLastOrNull() }, enabled = strokes.isNotEmpty()) { Text(L("Крок назад")) }
            TextButton({
                if (strokes.isEmpty() || area.width == 0) { onDone(null); return@TextButton }
                val w = with(androidx.compose.ui.unit.Density(view.context)) { widthDp.toPx() }
                val all = strokes.flatMap { it.second }
                val pad = w * 2
                val l = (all.minOf { it.x } - pad).coerceAtLeast(0f); val t = (all.minOf { it.y } - pad).coerceAtLeast(0f)
                val r = (all.maxOf { it.x } + pad).coerceAtMost(area.width.toFloat()); val b = (all.maxOf { it.y } + pad).coerceAtMost(area.height.toFloat())
                val bmp = Bitmap.createBitmap((r - l).toInt().coerceAtLeast(1), (b - t).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(bmp)
                strokes.forEach { (col, pts) ->
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = col.toArgb(); style = android.graphics.Paint.Style.STROKE; strokeWidth = w
                        strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                    }
                    val p = android.graphics.Path().apply { moveTo(pts[0].x - l, pts[0].y - t); pts.drop(1).forEach { lineTo(it.x - l, it.y - t) } }
                    cv.drawPath(p, paint)
                }
                Haptic.long(view)
                onDone(bmp)
            }, enabled = strokes.isNotEmpty()) { Text(L("Готово"), fontWeight = FontWeight.SemiBold) }
        }
    }
}
