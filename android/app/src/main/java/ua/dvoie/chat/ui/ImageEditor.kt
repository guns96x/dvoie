package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Редактор зображення перед надсиланням (як у Telegram): пензель, «приховати» (мозаїка поверх
 * облич, номерів, документів), текст, обрізання, поворот, скасування кроку.
 * Координати правок зберігаються відносно картинки (0..1) — тож підсумок малюється в повній якості.
 */
object ImageEdit {
    sealed interface Op
    class Stroke(at: Offset, val color: Int, val width: Float, val mosaic: Boolean) : Op {
        /** Шлях у частках картинки (0..1). Нова точка лише дописується: раніше на кожен рух пальця всі штрихи збирались наново, і довгий малюнок гальмував. */
        val path = android.graphics.Path().apply { moveTo(at.x, at.y); lineTo(at.x + 1e-4f, at.y) }
        fun to(o: Offset) { path.lineTo(o.x, o.y) }
    }
    class Label(var text: String, val color: Int, var x: Float, var y: Float, val size: Float) : Op

    private const val MAX_SIDE = 2048
    /** Скільки кроків «назад» тримаємо цілими картинками (кожна — до 16 МБ). */
    const val HISTORY = 6

    /** Робоча копія: не більше 2048 px по довшій стороні, з урахуванням повороту з EXIF. */
    fun load(ctx: android.content.Context, src: Any, side: Int = MAX_SIDE): Bitmap? = runCatching {
        val open = { when (src) { is File -> src.inputStream(); is Uri -> ctx.contentResolver.openInputStream(src)!!; else -> error("src") } }
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, b) }
        var sample = 1
        while (max(b.outWidth, b.outHeight) / (sample * 2) >= side) sample *= 2
        var bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample; inMutable = true }) }!!
        val rot = runCatching { open().use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        // степінь двійки зменшує грубо: 4000 px лишались 4000 (46 МБ на кожен поворот) — доводимо до межі точно
        val k = side.toFloat() / max(bmp.width, bmp.height)
        if (k < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
        if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
        bmp = ua.dvoie.chat.media.Media.onWhite(bmp)   // результат — JPEG без прозорості: логотип чи знімок екрана ставав чорним
        if (!bmp.isMutable) bmp = bmp.copy(Bitmap.Config.ARGB_8888, true)
        bmp
    }.getOrNull()

    /** Мозаїчна версія картинки — для пензля «приховати» (обличчя й деталі нечитабельні). */
    fun mosaicOf(b: Bitmap): Bitmap {
        val cell = max(14, max(b.width, b.height) / 22)
        val small = Bitmap.createScaledBitmap(b, max(1, b.width / cell), max(1, b.height / cell), true)
        return Bitmap.createScaledBitmap(small, b.width, b.height, false)
    }

    /** Намалювати правки в прямокутник [dst] (екран або сама картинка). */
    fun draw(cv: android.graphics.Canvas, dst: RectF, base: Bitmap, mosaic: Bitmap?, ops: List<Op>) {
        cv.drawBitmap(base, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        val scale = dst.width()
        // правки — лише в межах картинки (широкий пензель біля краю не вилазить на чорне поле)
        val save = cv.save(); cv.clipRect(dst)
        ops.forEach { op ->
            when (op) {
                is Stroke -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                        strokeWidth = op.width * scale
                        if (op.mosaic && mosaic != null) {
                            shader = BitmapShader(mosaic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                                setLocalMatrix(Matrix().apply { setRectToRect(RectF(0f, 0f, mosaic.width.toFloat(), mosaic.height.toFloat()), dst, Matrix.ScaleToFit.FILL) })
                            }
                        } else color = op.color
                    }
                    val path = android.graphics.Path()
                    op.path.transform(Matrix().apply { setRectToRect(RectF(0f, 0f, 1f, 1f), dst, Matrix.ScaleToFit.FILL) }, path)
                    cv.drawPath(path, p)
                }
                is Label -> {
                    var size = op.size * scale
                    val x = dst.left + op.x * dst.width(); val y = dst.top + op.y * dst.height()
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = size; typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
                    }
                    // кілька рядків — кількома рядками, а довгий — дрібніше: раніше виходив за край картинки й обрізався
                    val lines = op.text.lines(); val wide = lines.maxOf { tp.measureText(it) }
                    if (wide > dst.width() * 0.94f) { size *= dst.width() * 0.94f / wide; tp.textSize = size }
                    fun put() = lines.forEachIndexed { i, s -> cv.drawText(s, x, y + size * 0.35f + (i - (lines.size - 1) / 2f) * size * 1.15f, tp) }
                    // обведення — щоб текст читався на будь-якому фоні
                    val dark = android.graphics.Color.luminance(op.color) > 0.5f
                    tp.style = Paint.Style.STROKE; tp.strokeWidth = size * 0.14f; tp.strokeJoin = Paint.Join.ROUND
                    tp.color = if (dark) 0xCC000000.toInt() else 0xE6FFFFFF.toInt()
                    put()
                    tp.style = Paint.Style.FILL; tp.color = op.color
                    put()
                }
            }
        }
        cv.restoreToCount(save)
    }

    /** Зберегти результат у тимчасовий JPEG. */
    fun export(ctx: android.content.Context, base: Bitmap, ops: List<Op>): File {
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        draw(android.graphics.Canvas(out), RectF(0f, 0f, base.width.toFloat(), base.height.toFloat()), base,
            if (ops.any { it is Stroke && it.mosaic }) mosaicOf(base) else null, ops)
        val f = File(File(ctx.cacheDir, "edited").apply { mkdirs() }, "edit_${System.currentTimeMillis()}.jpg")
        f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return f
    }
}

private enum class Tool { NONE, BRUSH, HIDE, CROP }

private val penColors = listOf(
    0xFFFFFFFF, 0xFF111111, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFBF5AF2,
).map { it.toInt() }

/** Повноекранний редактор. [src] — File або Uri. [onDone] отримує готовий файл. */
@Composable
fun ImageEditor(src: Any, onCancel: () -> Unit, /** false — правимо перед переглядом: кнопка каже «Готово», а не «Надіслати». */ send: Boolean = true, onDone: (File) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf<Bitmap?>(null) }
    var mosaic by remember { mutableStateOf<Bitmap?>(null) }
    val ops = remember { mutableStateListOf<ImageEdit.Op>() }
    // історія «важких» кроків (обрізання, поворот): попередня картинка з її правками
    val history = remember { mutableStateListOf<Pair<Bitmap, List<ImageEdit.Op>>>() }
    var tool by remember { mutableStateOf(Tool.BRUSH) }
    var color by remember { mutableIntStateOf(penColors[2]) }
    var width by remember { mutableStateOf(0.012f) }
    var redraw by remember { mutableIntStateOf(0) }
    var textAsk by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf(RectF(0f, 0f, 1f, 1f)) }
    var dst by remember { mutableStateOf(RectF()) }
    // Є правки — перед закриттям питаємо (щоб випадковий жест «назад» не стер роботу)
    var discardAsk by remember { mutableStateOf(false) }
    val close = { if (ops.isNotEmpty() || history.isNotEmpty()) discardAsk = true else onCancel() }

    LaunchedEffect(src) {
        base = withContext(Dispatchers.IO) { ImageEdit.load(ctx, src) }
        if (base == null) { android.widget.Toast.makeText(ctx, L("Не вдалося відкрити зображення"), android.widget.Toast.LENGTH_SHORT).show(); onCancel() }
    }
    LaunchedEffect(base) { base?.let { b -> mosaic = withContext(Dispatchers.Default) { ImageEdit.mosaicOf(b) } } }

    /** Поворот чи обрізання: малюємо у фоні; поки картинка не готова чи йде інша дія — нічого (раніше тут падало). */
    fun heavy(onOk: () -> Unit = {}, make: (Bitmap) -> Bitmap) {
        val b = base ?: return
        if (busy) return
        busy = true
        val list = ops.toList(); val mos = mosaic
        scope.launch {
            val next = runCatching {
                withContext(Dispatchers.Default) {
                    val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
                    ImageEdit.draw(android.graphics.Canvas(out), RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), b, mos, list)
                    make(out)
                }
            }
            next.onSuccess {
                history.add(b to list); if (history.size > ImageEdit.HISTORY) history.removeAt(0)
                ops.clear(); base = it; crop = RectF(0f, 0f, 1f, 1f); onOk()
            }.onFailure { Haptic.reject(view); android.widget.Toast.makeText(ctx, ua.dvoie.chat.data.human(it, "image-edit"), android.widget.Toast.LENGTH_LONG).show() }   // великому фото забракло пам'яті: раніше — мовчки, та ще й із «готово» під пальцем
            busy = false
        }
    }
    val pencil = remember { PencilSound() }   // шурхіт олівця під пальцем
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { pencil.stop() } }
    fun undo() {
        if (busy) return
        Haptic.tick(view)
        if (ops.isNotEmpty()) { ops.removeAt(ops.lastIndex); redraw++ }
        else if (history.isNotEmpty()) { val (b, o) = history.removeAt(history.lastIndex); base = b; ops.clear(); ops.addAll(o) }
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        HideWhenLocked()
        NightBars()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val b = base
            if (b == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            else Canvas(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 28.dp, end = 28.dp, top = 64.dp, bottom = 140.dp)
                    .pointerInput(tool, b, busy) {
                        if (busy) return@pointerInput   // саме зберігаємо чи обрізаємо у фоні — той самий малюнок не чіпаємо
                        fun norm(o: Offset) = Offset(((o.x - dst.left) / dst.width()).coerceIn(0f, 1f), ((o.y - dst.top) / dst.height()).coerceIn(0f, 1f))
                        when (tool) {
                            Tool.BRUSH, Tool.HIDE -> detectDragGestures(
                                onDragStart = { o ->
                                    ops.add(ImageEdit.Stroke(norm(o), color,
                                        if (tool == Tool.HIDE) width * 5.5f else width, tool == Tool.HIDE)); redraw++
                                    if (tool == Tool.BRUSH) pencil.start(o.x, o.y)
                                },
                                onDragEnd = { pencil.stop() }, onDragCancel = { pencil.stop() },
                            ) { ch, _ -> ch.consume(); pencil.move(ch.position.x, ch.position.y, density); (ops.lastOrNull() as? ImageEdit.Stroke)?.to(norm(ch.position)); redraw++ }
                            Tool.CROP -> {
                                var corner = -1
                                detectDragGestures(onDragStart = { o ->
                                    val n = norm(o)
                                    val cs = listOf(Offset(crop.left, crop.top), Offset(crop.right, crop.top), Offset(crop.left, crop.bottom), Offset(crop.right, crop.bottom))
                                    corner = cs.indices.minByOrNull { (cs[it] - n).getDistance() }?.takeIf { (cs[it] - n).getDistance() < 0.15f } ?: 4
                                }) { ch, d ->
                                    ch.consume()
                                    val dx = d.x / dst.width(); val dy = d.y / dst.height()
                                    val r = RectF(crop); val m = 0.08f
                                    when (corner) {
                                        0 -> { r.left = (r.left + dx).coerceIn(0f, r.right - m); r.top = (r.top + dy).coerceIn(0f, r.bottom - m) }
                                        1 -> { r.right = (r.right + dx).coerceIn(r.left + m, 1f); r.top = (r.top + dy).coerceIn(0f, r.bottom - m) }
                                        2 -> { r.left = (r.left + dx).coerceIn(0f, r.right - m); r.bottom = (r.bottom + dy).coerceIn(r.top + m, 1f) }
                                        3 -> { r.right = (r.right + dx).coerceIn(r.left + m, 1f); r.bottom = (r.bottom + dy).coerceIn(r.top + m, 1f) }
                                        else -> { // зсув усієї рамки
                                            val sx = dx.coerceIn(-r.left, 1f - r.right); val sy = dy.coerceIn(-r.top, 1f - r.bottom); r.offset(sx, sy)
                                        }
                                    }
                                    crop = r
                                }
                            }
                            Tool.NONE -> {
                                // перетягування тексту
                                var drag: ImageEdit.Label? = null
                                detectDragGestures(onDragStart = { o ->
                                    val n = norm(o)
                                    drag = ops.filterIsInstance<ImageEdit.Label>().lastOrNull { abs(it.x - n.x) < 0.25f && abs(it.y - n.y) < it.size * 1.4f }
                                }) { ch, d ->
                                    val l = drag ?: return@detectDragGestures
                                    ch.consume(); l.x = (l.x + d.x / dst.width()).coerceIn(0f, 1f); l.y = (l.y + d.y / dst.height()).coerceIn(0f, 1f); redraw++
                                }
                            }
                        }
                    }
            ) {
                redraw.let { }
                val k = min(size.width / b.width, size.height / b.height)
                val w = b.width * k; val h = b.height * k
                val r = RectF((size.width - w) / 2, (size.height - h) / 2, (size.width + w) / 2, (size.height + h) / 2)
                dst = r
                drawIntoCanvas { ImageEdit.draw(it.nativeCanvas, r, b, mosaic, ops) }
                if (tool == Tool.CROP) {
                    val c = RectF(r.left + crop.left * w, r.top + crop.top * h, r.left + crop.right * w, r.top + crop.bottom * h)
                    val shade = Color.Black.copy(alpha = 0.55f)
                    drawRect(shade, Offset(r.left, r.top), androidx.compose.ui.geometry.Size(w, c.top - r.top))
                    drawRect(shade, Offset(r.left, c.bottom), androidx.compose.ui.geometry.Size(w, r.bottom - c.bottom))
                    drawRect(shade, Offset(r.left, c.top), androidx.compose.ui.geometry.Size(c.left - r.left, c.height()))
                    drawRect(shade, Offset(c.right, c.top), androidx.compose.ui.geometry.Size(r.right - c.right, c.height()))
                    drawRect(Color.White, Offset(c.left, c.top), androidx.compose.ui.geometry.Size(c.width(), c.height()), style = Stroke(2.dp.toPx()))
                    // третини
                    for (i in 1..2) {
                        drawLine(Color.White.copy(alpha = 0.4f), Offset(c.left + c.width() * i / 3, c.top), Offset(c.left + c.width() * i / 3, c.bottom), 1f)
                        drawLine(Color.White.copy(alpha = 0.4f), Offset(c.left, c.top + c.height() * i / 3), Offset(c.right, c.top + c.height() * i / 3), 1f)
                    }
                    listOf(Offset(c.left, c.top), Offset(c.right, c.top), Offset(c.left, c.bottom), Offset(c.right, c.bottom)).forEach {
                        drawCircle(Color.White, 9.dp.toPx(), it)
                    }
                }
            }

            // ---- Верхня панель: закрити, скасувати крок, надіслати ----
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) { Icon(Lu.X, L("Закрити"), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                IconButton({ undo() }, enabled = ops.isNotEmpty() || history.isNotEmpty()) {
                    Icon(Lu.UndoTwo, L("Скасувати крок"), tint = if (ops.isNotEmpty() || history.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.35f))
                }
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF3D8BFF)).clickable(enabled = base != null && !busy) {
                    busy = true; Haptic.tick(view)
                    scope.launch {
                        // немає місця чи пам'яті — кажемо, а правки лишаються: раніше застосунок тут падав разом із ними
                        val f = withContext(Dispatchers.Default) { runCatching { ImageEdit.export(ctx, base!!, ops.toList()) } }
                        busy = false
                        f.onSuccess { Haptic.confirm(view); onDone(it) }.onFailure { Haptic.reject(view); android.widget.Toast.makeText(ctx, ua.dvoie.chat.data.human(it, "image-export"), android.widget.Toast.LENGTH_LONG).show() }
                    }
                }, contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(if (send) Lu.SendHorizontal else Lu.Check, if (send) L("Надіслати") else L("Готово"), tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }

            // ---- Нижня панель ----
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
                when (tool) {
                    Tool.BRUSH -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        penColors.forEach { col ->
                            Box(Modifier.size(if (color == col) 32.dp else 26.dp).clip(CircleShape).background(Color(col))
                                .border(2.dp, if (color == col) Color.White else Color.White.copy(alpha = 0.3f), CircleShape)
                                .clickable { Haptic.tick(view); color = col })
                        }
                        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable {
                            Haptic.tick(view); width = when (width) { 0.006f -> 0.012f; 0.012f -> 0.022f; else -> 0.006f }
                        }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(when (width) { 0.006f -> 5.dp; 0.012f -> 9.dp; else -> 14.dp }).clip(CircleShape).background(Color.White))
                        }
                    }
                    Tool.HIDE -> Text(L("Проведіть по обличчях, номерах або документах, щоб приховати їх"),
                        color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                    Tool.CROP -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ crop = RectF(0f, 0f, 1f, 1f); tool = Tool.NONE }) { Text(L("Скасувати"), color = Color.White) }
                        Spacer(Modifier.weight(1f))
                        TextButton({
                            val r = RectF(crop)
                            heavy({ tool = Tool.NONE; Haptic.confirm(view) }) { full ->
                                val x = (r.left * full.width).toInt().coerceAtMost(full.width - 1); val y = (r.top * full.height).toInt().coerceAtMost(full.height - 1)
                                val cw = ((r.right - r.left) * full.width).toInt().coerceAtLeast(1); val ch = ((r.bottom - r.top) * full.height).toInt().coerceAtLeast(1)
                                Bitmap.createBitmap(full, x, y, min(cw, full.width - x), min(ch, full.height - y))
                            }
                        }, enabled = !busy) { Text(L("Обрізати"), color = Color(0xFF3D8BFF), fontWeight = FontWeight.SemiBold) }
                    }
                    Tool.NONE -> Text(L("Текст можна перетягувати пальцем"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    EditTool(Lu.Brush, L("Пензель"), tool == Tool.BRUSH) { tool = Tool.BRUSH }
                    EditTool(Lu.EyeOff, L("Приховати"), tool == Tool.HIDE) { tool = Tool.HIDE }
                    EditTool(Lu.Type, L("Текст"), false) { textAsk = true }
                    EditTool(Lu.Crop, L("Обрізати"), tool == Tool.CROP) { tool = if (tool == Tool.CROP) Tool.NONE else Tool.CROP }
                    EditTool(Lu.RotateCw, L("Повернути"), false) {
                        Haptic.tick(view); heavy { full -> Bitmap.createBitmap(full, 0, 0, full.width, full.height, Matrix().apply { postRotate(90f) }, true) }
                    }
                }
            }
        }

        if (discardAsk) GlassDialog(
            onDismissRequest = { discardAsk = false },
            title = { Text(L("Скасувати зміни?")) },
            text = { Text(L("Правки на зображенні не збережуться.")) },
            confirmButton = { TextButton({ discardAsk = false; onCancel() }) { Text(L("Скасувати зміни")) } },
            dismissButton = { TextButton({ discardAsk = false }) { Text(L("Редагувати далі")) } },
        )
        if (textAsk) {
            var t by remember { mutableStateOf("") }
            GlassDialog(
                onDismissRequest = { textAsk = false },
                title = { Text(L("Текст на зображенні")) },
                text = { OutlinedTextField(t, { t = it }, singleLine = false, maxLines = 3, placeholder = { Text(L("Наприклад: тут")) }) },
                confirmButton = {
                    TextButton({
                        textAsk = false
                        if (t.isNotBlank()) { ops.add(ImageEdit.Label(t.trim(), color, 0.5f, 0.45f, 0.075f)); tool = Tool.NONE; redraw++ }
                    }) { Text(L("Додати")) }
                },
                dismissButton = { TextButton({ textAsk = false }) { Text(L("Скасувати")) } },
            )
        }
    }
}

@Composable
private fun EditTool(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    Column(Modifier.clip(Rd.s).clickable { Haptic.tick(view); onClick() }.padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (on) Color(0xFF3D8BFF) else Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(21.dp)) }
        Text(label, color = Color.White, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
