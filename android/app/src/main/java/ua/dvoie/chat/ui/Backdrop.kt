package ua.dvoie.chat.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.data.withFallback
import java.io.File
import java.security.MessageDigest
import kotlin.math.max

/**
 * Своє фото на фоні чату (24.12.2026): для однієї розмови або для всіх. Лежить уже готовим — зменшене до екрана й, якщо просили, розмите, тож малювати його не дорожче,
 * ніж будь-яку картинку. Під кодом під примусом — жодного: фото теж каже, чий це телефон. Вийшли з акаунта чи стерли листування — стирається.
 */
object Backdrop {
    const val ALL = "*"
    /** Що показати: готовий файл, затемнення й коли зроблено (ключ для кешу). */
    class Look(val key: String, val file: File, val blur: Int, val dim: Float, val at: Long)
    private val rev = mutableIntStateOf(0)
    @Volatile private var hot: Pair<String, ImageBitmap>? = null
    // «порожній» застосунок має свої, теж порожні: справжнє фото видно було в самій панелі вибору, а «Прибрати» там стирало його насправді
    private fun place(decoy: Boolean = Repo.inDecoy) = if (decoy) "walls0" else "walls"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(place(), Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, place()).apply { mkdirs() }
    private fun name(key: String) = if (key == ALL) "all" else MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    internal fun raw(ctx: Context, key: String) = File(dir(ctx), name(key) + ".src.jpg")

    internal fun own(ctx: Context, key: String): Look? = sp(ctx).getString(key, null)?.split('|')?.takeIf { it.size == 3 }?.let { (b, d, at) -> Look(key, File(dir(ctx), name(key) + ".jpg"), b.toInt(), d.toFloat(), at.toLong()) }?.takeIf { it.file.isFile }
    /** Фото цього чату, а немає — спільне; null — звичайний фон стилю. */
    fun of(ctx: Context, chat: String): Look? { rev.intValue; return own(ctx, chat) ?: own(ctx, ALL) }

    @Composable
    internal fun picture(chat: String): Pair<ImageBitmap, Float>? {
        val ctx = LocalContext.current.applicationContext; val look = of(ctx, chat) ?: return null; val id = "${look.file.name}|${look.at}"
        // key: інакше після зміни фото у відкритому чаті лишалось попереднє — produceState зі старим значенням нового не вантажив
        val b = androidx.compose.runtime.key(id) { produceState(hot?.takeIf { it.first == id }?.second, id) {
            if (value == null) value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(look.file.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE })?.asImageBitmap() }.getOrNull() }?.also { hot = id to it }
        }.value }
        return b?.let { it to look.dim }
    }

    /** Взяти фото собі: поворот враховано, більше за екран не тримаємо. */
    internal suspend fun take(ctx: Context, u: Uri): Bitmap? = withContext(Dispatchers.IO) { withFallback(null) {
        val f = File(ctx.cacheDir, "wall_in"); ctx.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o); val m = ctx.resources.displayMetrics; val side = max(m.widthPixels, m.heightPixels).coerceAtMost(2400)
        // міряємо за меншою стороною: горизонтальне фото на високому екрані інакше розтягувалось удвічі
        var n = 1; while (minOf(o.outWidth, o.outHeight) / (n * 2) >= side * 3 / 4 || max(o.outWidth, o.outHeight) / (n * 2) >= side * 3) n *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = n })
        val turn = when (androidx.exifinterface.media.ExifInterface(f.path).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
        f.delete(); val wide = turn % 180f != 0f; val w = if (wide) b.height else b.width; val h = if (wide) b.width else b.height
        val k = (side.toFloat() / h).coerceAtMost(1f); val need = (side * 0.8f / k).toInt().coerceAtMost(w); val cut = (w - need) / 2   // ширше за екран однаково не видно
        val part = if (wide) Bitmap.createBitmap(b, 0, cut, b.width, need) else Bitmap.createBitmap(b, cut, 0, need, b.height)
        val r = Bitmap.createBitmap(part, 0, 0, part.width, part.height, android.graphics.Matrix().apply { postScale(k, k); postRotate(turn) }, true)
        if (!r.hasAlpha()) r else Bitmap.createBitmap(r.width, r.height, Bitmap.Config.ARGB_8888).also { s -> android.graphics.Canvas(s).run { drawColor(android.graphics.Color.WHITE); drawBitmap(r, 0f, 0f, null) } }   // прозоре інакше ставало чорним
    } }

    /** Розмиття без бібліотек: зменшити в рази, пройти усередненням і розтягнути назад — око різниці не бачить, а часу це мілісекунди. */
    internal fun soften(b: Bitmap, level: Int): Bitmap {
        if (level <= 0) return b
        val k = 2 shl level; val w = max(6, b.width / k); val h = max(6, b.height / k); val s = Bitmap.createScaledBitmap(b, w, h, true); val a = IntArray(w * h); s.getPixels(a, 0, w, 0, 0, w, h); var from = a; var to = IntArray(w * h)
        repeat(2) { for (across in listOf(true, false)) {
            for (y in 0 until h) for (x in 0 until w) { var r = 0; var g = 0; var bl = 0
                for (d in -2..2) { val p = if (across) from[y * w + (x + d).coerceIn(0, w - 1)] else from[(y + d).coerceIn(0, h - 1) * w + x]; r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255 }
                to[y * w + x] = (255 shl 24) or (r / 5 shl 16) or (g / 5 shl 8) or (bl / 5) }
            val t = from; from = to; to = t } }
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(from, w, h, Bitmap.Config.ARGB_8888), max(1, b.width / 2), max(1, b.height / 2), true)
    }

    internal suspend fun set(ctx: Context, key: String, src: Bitmap, blur: Int, dim: Float) = withContext(Dispatchers.IO) {
        val f = File(dir(ctx), name(key) + ".jpg"); val t = File(f.path + ".new"); val r = raw(ctx, key)
        t.outputStream().use { soften(src, blur).compress(Bitmap.CompressFormat.JPEG, 86, it) }; if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
        val rt = File(r.path + ".new"); rt.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 88, it) }; if (!rt.renameTo(r)) { r.delete(); rt.renameTo(r) }   // щоб потім змінити розмиття, не вибираючи знову
        sp(ctx).edit().putString(key, "$blur|$dim|${System.currentTimeMillis()}").commit(); Metrics.count("wall_photo"); changed()
    }
    fun drop(ctx: Context, key: String) { sp(ctx).edit().remove(key).apply(); File(dir(ctx), name(key) + ".jpg").delete(); raw(ctx, key).delete(); changed() }
    fun forget(ctx: Context, decoy: Boolean = Repo.inDecoy) { hot = null; ctx.getSharedPreferences(place(decoy), Context.MODE_PRIVATE).edit().clear().commit(); File(ctx.filesDir, place(decoy)).deleteRecursively(); changed() }
    /** Базу перемкнули (код під примусом чи назад): з пам'яті — геть, показ — за новими правилами. */
    fun changed() { hot = null; rev.intValue++ }
}

/** Під стрічкою — своє фото, а не фон стилю: написи без бульбашки (дата, «непрочитані») беруть під себе плашку. */
internal val LocalOnPhoto = androidx.compose.runtime.staticCompositionLocalOf { false }
/** Напівпрозорі бульбашки над фото не прочитати: робимо їх щільними, а самі кольори стилю лишаємо. */
internal fun ChatColors.overPhoto(): ChatColors {
    fun solid(x: Color) = if (x.alpha > .9f) x else x.compositeOver(bg.copy(alpha = 1f)).copy(alpha = .94f)
    return copy(bubbleIn = solid(bubbleIn), chip = solid(chip))
}
@Composable
internal fun Modifier.plate(): Modifier = if (LocalOnPhoto.current) clip(Rd.s).background(LocalChat.current.bg.copy(alpha = .72f)).padding(vertical = 4.dp) else this

/** Фото на весь фон, без спотворень (зайве обрізається), зверху — світла чи темна плівка, щоб текст читався. */
internal fun Modifier.backdrop(p: ImageBitmap, dim: Float, dark: Boolean): Modifier = drawBehind {
    val k = max(size.width / p.width, size.height / p.height); val w = (size.width / k).toInt().coerceIn(1, p.width); val h = (size.height / k).toInt().coerceIn(1, p.height)
    drawImage(p, IntOffset((p.width - w) / 2, (p.height - h) / 2), IntSize(w, h), IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt()))
    if (dim > 0f) drawRect((if (dark) Color.Black else Color.White).copy(alpha = dim))
}

/** «Фон чату»: вибрати фото, розмити, затемнити — і одразу бачити, як це буде. [chat] — розмова або [Backdrop.ALL]. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BackdropSheet(chat: String, onDismiss: () -> Unit) {
    val c = LocalChat.current; val ctx = LocalContext.current.applicationContext; val view = LocalView.current
    val had = remember { Backdrop.own(ctx, chat) ?: Backdrop.own(ctx, Backdrop.ALL) }
    var src by remember { mutableStateOf<Bitmap?>(null) }; var blur by rememberSaveable { mutableFloatStateOf((had?.blur ?: 0).toFloat()) }; var dim by rememberSaveable { mutableFloatStateOf(had?.dim ?: 0.2f) }
    var all by rememberSaveable { mutableStateOf(chat == Backdrop.ALL || had?.key == Backdrop.ALL) }; var bad by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val picked = rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) picked.value = u.toString() }
    LaunchedEffect(picked.value) {
        val u = picked.value
        val b = if (u != null) Backdrop.take(ctx, Uri.parse(u)) else had?.let { l -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(Backdrop.raw(ctx, l.key).path) }.getOrNull() } }
        bad = u != null && b == null; if (b != null) src = b else if (u == null) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val level = Math.round(blur); val s = src
    val shown by produceState<ImageBitmap?>(null, s, level) { value = s?.let { withContext(Dispatchers.Default) { Backdrop.soften(it, level).asImageBitmap() } } }
    fun finish() { Haptic.confirm(view); onDismiss() }
    GlassSheet(onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), scroll = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(L("Фон чату"), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp))
            Box(Modifier.width(190.dp).height(300.dp).clip(Rd.l).background(c.list).then(shown?.let { Modifier.backdrop(it, dim, c.dark) } ?: Modifier)
                .clickable(onClickLabel = L("Вибрати фото")) { Haptic.tick(view); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(12.dp)) {
                Text(L("Привіт!"), color = c.text, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterStart).padding(bottom = 60.dp).clip(Rd.m).background(c.bubbleIn).padding(horizontal = 12.dp, vertical = 7.dp))
                Text(L("Як ти?"), color = c.textOut, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterEnd).padding(top = 30.dp).clip(Rd.m).background(c.outBrush).padding(horizontal = 12.dp, vertical = 7.dp))
            }
            if (bad) Text(L("Не вдалося відкрити фото"), color = Color(0xFFE5484D), fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            @Composable fun Knob(name: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int, set: (Float) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = c.text, fontSize = 15.sp, modifier = Modifier.width(118.dp))
                Slider(v, set, Modifier.weight(1f).semantics { contentDescription = name }, valueRange = range, steps = steps, enabled = s != null, colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent, inactiveTrackColor = c.divider))
            }
            Spacer(Modifier.height(8.dp))
            Knob(L("Розмиття"), blur, 0f..4f, 3) { if (Math.round(it) != level) Haptic.tick(view); blur = it }
            Knob(if (c.dark) L("Затемнення") else L("Висвітлення"), dim, 0f..0.7f, 0) { dim = it }
            if (chat != Backdrop.ALL) Row(Modifier.fillMaxWidth().clip(Rd.s).clickable { Haptic.tick(view); all = !all }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(L("Для всіх чатів"), color = c.text, fontSize = 15.sp, modifier = Modifier.weight(1f)); Switch(all, null, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigAction(Lu.Check, L("Готово"), main = true, enabled = s != null && !busy) {
                    val b = s ?: return@BigAction; busy = true; val key = if (all) Backdrop.ALL else chat
                    // не в межах панелі: закрили одразу — фото однаково має зберегтись
                    Repo.scope.launch { withFallback(Unit) { if (all && chat != Backdrop.ALL) Backdrop.drop(ctx, chat); Backdrop.set(ctx, key, b, level, dim) } }; finish()
                }
                BigAction(Lu.Image, L("Вибрати інше фото"), main = false) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (had != null) BigAction(Lu.TrashTwo, L("Прибрати фото"), main = false) { Backdrop.drop(ctx, had.key); finish() }
            }
        }
    }
}
