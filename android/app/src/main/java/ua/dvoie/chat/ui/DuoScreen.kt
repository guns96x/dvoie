package ua.dvoie.chat.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.L
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import java.io.File
import kotlin.math.hypot

/** Вибір гри: шторка чату → «Удвох». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuoSheet(chatId: String, onDismiss: () -> Unit) {
    val c = LocalChat.current; val view = LocalView.current
    var kind by rememberSaveable { mutableStateOf<String?>(null) }; var theme by rememberSaveable { mutableStateOf("") }
    val photos by produceState(emptyList<Msg>(), chatId) { value = Repo.dao.mediaOf(chatId).filter { it.type == "image" && !it.once && it.openAt <= System.currentTimeMillis() }.sortedByDescending { it.ts }.take(60) }
    fun go(k: Duo.Kind, d: JSONObject = JSONObject()) { Haptic.confirm(view); onDismiss(); Duo.start(chatId, k, d) }
    GlassSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), scroll = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).navigationBarsPadding().imePadding().padding(bottom = 12.dp)) {
            SheetTitle(Duo.Kind.entries.firstOrNull { it.id == kind }?.title ?: L("Удвох"), Modifier.padding(bottom = 10.dp))
            when (kind) {
                null -> {
                    for (k in Duo.Kind.entries) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(Rd.m).background(c.text.copy(alpha = .06f))
                        .clickable { Haptic.tick(view); if (k == Duo.Kind.LOOK || k == Duo.Kind.WAVE) kind = k.id else go(k) }.padding(horizontal = 14.dp, vertical = 11.dp)) {
                        Text(k.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(k.about, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                    // випадок, однаковий в обох: «хто миє посуд?» — грати можна й коли людина не в мережі
                    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {   // однакова висота, хоч підпис і на два рядки
                        for ((e, l) in listOf("🎲" to L("Кинути кубик"), "🪙" to L("Підкинути монетку"))) Column(Modifier.weight(1f).fillMaxHeight().clip(Rd.m).background(c.text.copy(alpha = .06f))
                            .clickable { Haptic.confirm(view); onDismiss(); Repo.sendText(chatId, e, null) }.padding(vertical = 12.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(e, fontSize = 26.sp); Text(l, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    Text(L("Грати можна, коли обоє в чаті й в обох Dvoie 2.23.2 або новіша. У листуванні нічого не лишається."), color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
                }
                Duo.Kind.LOOK.id -> if (photos.isEmpty()) Text(L("У чаті ще немає фото"), color = c.secondary, fontSize = 15.sp) else {
                    Text(L("Виберіть фото"), color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
                    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().heightIn(max = 420.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(photos, key = { it.id }) { m -> AsyncImage(File(m.localPath!!), L("Фото"), contentScale = ContentScale.Crop, modifier = Modifier.aspectRatio(1f).clip(Rd.s).clickable { go(Duo.Kind.LOOK, JSONObject().put("m", m.id)) }) }
                    }
                }
                else -> {
                    WordField(theme, L("Тема: наприклад, наше літо"), 40) { theme = it }
                    Spacer(Modifier.height(12.dp)); Big(L("Запросити"), theme.isNotBlank()) { go(Duo.Kind.WAVE, JSONObject().put("w", theme.trim())) }
                }
            }
        }
    }
}

@Composable private fun Big(text: String, on: Boolean = true, onClick: () -> Unit) {
    val c = LocalChat.current
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = on, colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text(text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold) }
}
@Composable private fun WordField(value: String, hint: String, max: Int, onChange: (String) -> Unit) {
    val c = LocalChat.current
    BasicTextField(value, { onChange(it.replace("\n", " ").take(max)) }, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 17.sp), cursorBrush = SolidColor(c.accent),
        decorationBox = { f -> Box(Modifier.fillMaxWidth().clip(Rd.m).background(c.text.copy(alpha = .07f)).padding(horizontal = 14.dp, vertical = 14.dp)) { if (value.isEmpty()) Text(hint, color = c.secondary, fontSize = 17.sp); f() } })
}

/** Запрошення і сама гра — поки відкрито цей чат. Вийшли з чату — гру завершено. */
@Composable
fun DuoHost(chatId: String, peer: String) {
    val c = LocalChat.current; val view = LocalView.current
    DisposableEffect(chatId) { onDispose { if (Duo.game.value?.chatId == chatId && (view.context as? android.app.Activity)?.isChangingConfigurations != true) Duo.close() } }
    val inv = Duo.invite.value?.takeIf { it.chatId == chatId }
    if (inv != null && !AppLock.covered) {
        LaunchedEffect(inv.id) { delay((inv.born + Duo.LIVES - System.currentTimeMillis()).coerceAtLeast(0)); if (Duo.invite.value === inv) Duo.invite.value = null }
        GlassDialog(onDismissRequest = { Duo.decline() }, title = { Text(inv.kind.title) }, text = { Text(L("{0} кличе зіграти.", peer) + "\n" + inv.kind.about) },
            confirmButton = { TextButton({ Haptic.confirm(view); Duo.accept() }) { Text(L("Зіграти")) } }, dismissButton = { TextButton({ Duo.decline() }) { Text(L("Не зараз")) } })
    }
    val g = Duo.game.value?.takeIf { it.chatId == chatId } ?: return
    LaunchedEffect(g.id, g.on) { if (!g.on) { delay(Duo.LIVES); if (!g.on && g.over == null) g.over = L("Відповіді немає. Можливо, чат зараз закрито або там давніша версія Dvoie") } }
    Dialog({ Duo.close() }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        HideWhenLocked()
        Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding().imePadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(g.kind.title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton({ Duo.close() }) { Icon(Lu.X, L("Закрити"), tint = c.text) }
            }
            when {
                !g.on && g.over == null -> Note(L("Чекаємо, поки {0} погодиться…", peer))
                !g.on -> Note(g.over!!)
                else -> {
                    g.over?.let { Text(it, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp) }
                    when (g.kind) { Duo.Kind.DRAW -> Draw(g, peer); Duo.Kind.LOOK -> Look(g, peer); Duo.Kind.DUET -> Duet(g, peer); Duo.Kind.WAVE -> Wave(g, peer) }
                }
            }
        }
    }
}
@Composable private fun ColumnScope.Note(t: String) { val c = LocalChat.current; Spacer(Modifier.weight(1f)); Text(t, color = c.secondary, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp)); Spacer(Modifier.weight(1.4f)) }

// ---------- Малюнок навпіл ----------

private fun DrawScope.ink(s: List<List<Pair<Int, Int>>>, top: Float, h: Float, color: Color, w: Float) = s.forEach { st ->
    val p = Path(); st.forEachIndexed { i, (x, y) -> val px = x / 999f * size.width; val py = top + y / 999f * h; if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
    drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
private val PAPER = Color(0xFFF7F3EA); private val INK = Color(0xFF22201C)

@Composable private fun ColumnScope.Draw(g: Duo.Game, peer: String) {
    val view = LocalView.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val c = LocalChat.current
    val strokes = g.ink; var cur by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    val sent = if (g.host) g.mine[0] != null else g.mine[0] != null
    val other = if (g.host) g.theirs[0]?.optString("s") else g.theirs[1]?.optString("s")
    // другий домалював — віддаємо свою половину цілою
    LaunchedEffect(g.theirs[0]) { if (g.host && g.theirs[0] != null && g.mine[1] == null) Duo.move(1, JSONObject().put("s", Duo.pack(strokes))) }
    val open = remember { Animatable(0f) }; LaunchedEffect(other != null && sent) { if (other != null && sent) { Haptic.confirm(view); open.animateTo(1f, spring(.8f, 180f)) } }
    val done = other != null && sent; val his = remember(other) { Duo.unpack(other) }; val hint = remember(g.theirs[0]) { if (g.host) emptyList() else Duo.unpack(g.theirs[0]?.optString("e")) }
    val myTurn = g.host || g.theirs[0] != null
    if (!myTurn) { Note(L("{0} малює верхню половину. Вам дістанеться краєчок ліній", peer)); return }
    Text(when { done -> L("Ось що вийшло"); sent -> L("Тепер {0} домальовує низ", peer); g.host -> L("Малюйте верхню половину й доведіть лінії до краю"); else -> L("Домалюйте нижню половину від цих ліній") }, color = c.secondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 10.dp))
    val pad = L("Полотно")
    Canvas(Modifier.fillMaxWidth().aspectRatio(if (done) 1f else 2f).clip(Rd.m).background(PAPER).clipToBounds().semantics { contentDescription = pad }.pointerInput(sent) {
        if (sent) return@pointerInput
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); fun p(o: Offset) = (o.x / size.width * 999).toInt().coerceIn(0, 999) to (o.y / size.height * 999).toInt().coerceIn(0, 999)
            cur = listOf(p(d.position))
            while (true) { val e = awaitPointerEvent(); val ch = e.changes.firstOrNull { it.id == d.id } ?: break; if (!ch.pressed) break; ch.consume(); cur = cur + p(ch.position) }
            if (cur.size > 1) strokes += cur; cur = emptyList()
        }
    }) {
        val w = 3.2.dp.toPx()
        if (done) { val h = size.height / 2; val mineTop = if (g.host) 0f else h; ink(strokes, mineTop, h, INK, w); ink(his, h - mineTop, h, INK.copy(alpha = open.value), w) }
        else { ink(strokes, 0f, size.height, INK, w); if (cur.size > 1) ink(listOf(cur), 0f, size.height, INK, w)
            // краєчок чужих ліній: останні міліметри його половини, на верхній межі моєї
            ink(hint.map { s -> s.map { (x, y) -> x to (y - 900).coerceIn(0, 99) } }, 0f, size.height, INK.copy(alpha = .45f), w) }
    }
    Spacer(Modifier.height(16.dp))
    if (!sent) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ strokes.removeLastOrNull(); Haptic.tick(view) }, enabled = strokes.isNotEmpty()) { Text(L("Крок назад")) }
        Box(Modifier.weight(1f)) { Big(L("Готово"), strokes.isNotEmpty()) { Haptic.confirm(view); Duo.move(0, if (g.host) JSONObject().put("e", Duo.pack(Duo.edge(strokes))) else JSONObject().put("s", Duo.pack(strokes))) } }
    }
    if (done) {
        var saved by remember { mutableStateOf(false) }
        Big(if (saved) L("Надіслано в чат") else L("Лишити в чаті"), !saved) { saved = true; Haptic.confirm(view); scope.launch(Dispatchers.IO) { val f = File(ctx.cacheDir, "duo_${g.id}.png"); picture(if (g.host) strokes.toList() else his, if (g.host) his else strokes.toList(), f); Repo.sendMedia(g.chatId, android.net.Uri.fromFile(f), "image", null) } }
        TextButton({ Duo.start(g.chatId, Duo.Kind.DRAW) }) { Text(L("Ще раз")) }
    }
}
private fun picture(top: List<List<Pair<Int, Int>>>, low: List<List<Pair<Int, Int>>>, f: File) {
    val n = 1080; val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(b); cv.drawColor(0xFFF7F3EA.toInt())
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22201C.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 9f; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND }
    for ((s, y0) in listOf(top to 0f, low to n / 2f)) for (st in s) { val q = android.graphics.Path(); st.forEachIndexed { i, (x, y) -> val a = x / 999f * n; val o = y0 + y / 999f * n / 2; if (i == 0) q.moveTo(a, o) else q.lineTo(a, o) }; cv.drawPath(q, p) }
    f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; b.recycle()
}

// ---------- Куди ти дивишся ----------

@Composable private fun ColumnScope.Look(g: Duo.Game, peer: String) {
    val c = LocalChat.current; val view = LocalView.current
    val m by produceState<Msg?>(null, g.id) { value = Repo.dao.msg(g.start.optString("m"))?.takeIf { it.chatId == g.chatId && it.type == "image" && !it.deleted && !it.once && it.openAt <= System.currentTimeMillis() && it.localPath?.let { p -> File(p).exists() } == true } ?: Msg("", "", false, "none", null, 0L) }
    val msg = m ?: return; if (msg.type == "none") { Note(L("Цього фото на вашому телефоні немає")); return }
    fun at(j: JSONObject?) = j?.let { Offset(it.optDouble("x", .5).toFloat().coerceIn(0f, 1f), it.optDouble("y", .5).toFloat().coerceIn(0f, 1f)) }
    val a = at(g.mine[0]); val b = at(g.theirs[0]); val both = a != null && b != null
    val k = remember { Animatable(0f) }; LaunchedEffect(both) { if (both) { Haptic.confirm(view); k.animateTo(1f, tween(900)) } }
    val near = both && hypot(a!!.x - b!!.x, a.y - b.y) < .16f
    Text(when { near -> L("Ви помітили те саме"); both -> L("Ось куди подивились обоє"); a != null -> L("Чекаємо, що вибере {0}", peer); else -> L("Торкніться місця, яке помітили першим") }, color = c.secondary, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 10.dp))
    var ratio by remember { mutableFloatStateOf(if (msg.width > 0 && msg.height > 0) msg.width / msg.height.toFloat() else 1f) }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val w = minOf(maxWidth, maxHeight * ratio)
        Box(Modifier.width(w).aspectRatio(ratio).clip(Rd.s).pointerInput(a == null) { if (a == null) detectTapGestures { o -> Haptic.threshold(view); Duo.move(0, JSONObject().put("x", (o.x / size.width).toDouble()).put("y", (o.y / size.height).toDouble())) } }) {
            AsyncImage(File(msg.localPath!!), L("Фото"), contentScale = ContentScale.FillBounds, onSuccess = { s -> val z = s.painter.intrinsicSize; if (z.width > 0 && z.height > 0) ratio = (z.width / z.height).coerceIn(.2f, 5f) }, modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                fun spot(o: Offset, col: Color, r: Float, s: Float) { val p = Offset(o.x * size.width, o.y * size.height); drawCircle(Brush.radialGradient(listOf(col.copy(alpha = .85f * s), col.copy(alpha = .3f * s), Color.Transparent), p, r), r, p); drawCircle(Color.White.copy(alpha = .9f * s), r * .16f, p, style = Stroke(2.dp.toPx())) }
                val r = size.minDimension * .17f
                if (both) { drawRect(Color.Black.copy(alpha = .28f * k.value))
                    if (near) { val mid = Offset((a!!.x + b!!.x) / 2, (a.y + b.y) / 2); val t = k.value; val go = { o: Offset -> Offset(o.x + (mid.x - o.x) * t, o.y + (mid.y - o.y) * t) }; spot(go(a), c.accent, r * (1 + .35f * t), 1f - .5f * t); spot(go(b), Color(0xFFFFC46B), r * (1 + .35f * t), .4f + .6f * t) }
                    else { spot(a!!, c.accent, r, 1f); spot(b!!, Color(0xFFFFC46B), r, k.value) } }
                else if (a != null) spot(a, c.accent, r, 1f)
            }
        }
    }
    if (both) Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((col, t) in listOf(c.accent to L("Ви"), Color(0xFFFFC46B) to peer)) { Box(Modifier.size(12.dp).clip(Rd.s).background(col)); Text(t, color = c.text, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, end = 18.dp)) }
    } else Spacer(Modifier.height(20.dp))
}

// ---------- На одній хвилі ----------

@Composable private fun ColumnScope.Wave(g: Duo.Game, peer: String) {
    val c = LocalChat.current; val view = LocalView.current; val n = g.turn
    var word by rememberSaveable(g.id, n) { mutableStateOf("") }
    val a = g.mine[n]?.optString("w"); val b = g.theirs[n]?.optString("w")?.take(40); val both = a != null && b != null; val hit = both && Duo.same(a!!, b!!)
    LaunchedEffect(both) { if (both) if (hit) Haptic.long(view) else Haptic.tick(view) }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(g.start.optString("w").take(40), color = c.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
        for (i in 0 until n) Text((g.mine[i]?.optString("w") ?: "—") + "  ·  " + (g.theirs[i]?.optString("w")?.take(40) ?: "—"), color = c.secondary, fontSize = 16.sp, modifier = Modifier.padding(bottom = 6.dp))
        Spacer(Modifier.height(18.dp))
        if (both) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for ((t, who) in listOf(a!! to L("Ви"), b!! to peer)) Column(Modifier.weight(1f).clip(Rd.m).background(if (hit) c.accent.copy(alpha = .22f) else c.text.copy(alpha = .07f)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(t, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center); Text(who, color = c.secondary, fontSize = 13.sp) } }
            Spacer(Modifier.height(18.dp)); Text(if (hit) L("На одній хвилі!") else L("А яке слово їх єднає?"), color = c.text, fontSize = 17.sp, textAlign = TextAlign.Center) }
        else if (a != null) Text(L("Ваше слово: {0}", a) + "\n" + L("Чекаємо, що напише {0}", peer), color = c.secondary, fontSize = 16.sp, textAlign = TextAlign.Center)
        else Text(if (n == 0) L("Напишіть перше слово, що спадає на думку") else L("Слово, яке єднає попередні"), color = c.secondary, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        if (a == null) { WordField(word, L("Одне слово"), 30) { word = it }; Spacer(Modifier.height(10.dp)); Big(L("Готово"), word.any { it.isLetterOrDigit() }) { Haptic.confirm(view); Duo.move(n, JSONObject().put("w", word.trim())) } }
        else if (both && !hit) Big(L("Далі")) { g.turn = n + 1 }
    }
}

// ---------- Дует ----------

@Composable private fun ColumnScope.Duet(g: Duo.Game, peer: String) {
    val c = LocalChat.current; val view = LocalView.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val hz = if (g.host) Duo.LOW else Duo.HIGH
    val pool = remember { SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build() }
    val ids by produceState<List<Int>>(emptyList()) { if (Duo.testSlow > 0) kotlinx.coroutines.delay(Duo.testSlow); value = withContext(Dispatchers.IO) { hz.map { f -> val w = File(ctx.cacheDir, "string_${f.toInt()}.wav"); if (!w.exists()) File(ctx.cacheDir, w.name + ".tmp").let { t -> t.writeBytes(wav(Duo.pluck(f))); t.renameTo(w) }; pool.load(w.path, 1) } } }   // guard:same-part грає один екран, файли готує по черзі
    var track by remember { mutableStateOf<AudioTrack?>(null) }
    DisposableEffect(Unit) { onDispose { pool.release(); track?.release() } }
    var start by remember { mutableLongStateOf(0L) }; var rec by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }; var ended by remember { mutableStateOf(false) }
    val shake = remember { List(4) { Animatable(0f) } }; val bar = remember { Animatable(0f) }
    val sent = g.mine[0] != null; val his = g.theirs[0]?.optString("s"); val both = sent && his != null
    fun hit(n: Int) { if (sent || ended) return; val now = android.os.SystemClock.elapsedRealtime()
        if (start == 0L) { start = now; scope.launch { bar.animateTo(1f, tween(Duo.LONG, easing = androidx.compose.animation.core.LinearEasing)); ended = true } }
        ids.getOrNull(n)?.let { pool.play(it, .8f, .8f, 1, 0, 1f) }; Haptic.tick(view); rec = rec + (n to (now - start).toInt().coerceIn(0, Duo.LONG))
        scope.launch { shake[n].snapTo(1f); shake[n].animateTo(0f, spring(.12f, 900f)) } }
    Text(when { both -> L("Готово. Послухайте, як ви звучите разом"); sent -> L("Чекаємо партію, яку зіграє {0}", peer); ended -> L("Подобається? Надсилайте або зіграйте ще раз"); start > 0 -> L("Грайте…"); else -> L("Проведіть пальцем по струнах: запис почнеться з першого звуку") },
        color = c.secondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 10.dp))
    val label = L("Струни")
    Canvas(Modifier.fillMaxWidth().weight(1f).clip(Rd.m).background(c.text.copy(alpha = .05f)).semantics { contentDescription = label }.pointerInput(sent, ended) {   // без ids: звуки довантажувались посеред жесту, він обривався, і решта струн губилась
        awaitEachGesture {
            fun x(i: Int) = size.width * (i + 1) / 5f
            val d = awaitFirstDown(); d.consume(); var last = d.position.x; (0..3).minByOrNull { kotlin.math.abs(x(it) - last) }?.takeIf { kotlin.math.abs(x(it) - last) < 26.dp.toPx() }?.let { hit(it) }
            while (true) { val p = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!p.pressed) break; p.consume(); val nx = p.position.x
                val passed = (0..3).filter { val s = x(it); s > minOf(last, nx) && s <= maxOf(last, nx) }; (if (nx > last) passed else passed.reversed()).forEach { hit(it) }; last = nx }
        }
    }) {
        for (i in 0..3) { val x = size.width * (i + 1) / 5f; val b = shake[i].value * 16.dp.toPx(); val p = Path().apply { moveTo(x, 0f); quadraticTo(x + b, size.height / 2, x, size.height) }
            drawPath(p, (if (g.host) c.accent else Color(0xFFFFC46B)).copy(alpha = .55f + .45f * kotlin.math.abs(shake[i].value).coerceAtMost(1f)), style = Stroke((4.5f - i * .7f).dp.toPx())) }
        drawRect(c.accent, Offset(0f, size.height - 3.dp.toPx()), Size(size.width * bar.value, 3.dp.toPx()))
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (both) Big(L("Послухати разом")) {
            Haptic.confirm(view); scope.launch { val mine = Duo.notes(g.mine[0]?.optString("s")); val other = Duo.notes(his)
                val pcm = withContext(Dispatchers.Default) { if (g.host) Duo.mix(mine, other) else Duo.mix(other, mine) }; track?.release(); track = play(pcm) } }
        else if (!sent && ended) { Big(L("Надіслати")) { Haptic.confirm(view); Duo.move(0, JSONObject().put("s", rec.take(80).joinToString(" ") { "${it.first}:${it.second}" })) }
            TextButton({ rec = emptyList(); start = 0L; ended = false; scope.launch { bar.snapTo(0f) } }) { Text(L("Зіграти ще раз")) } }
    }
}
private fun play(pcm: ShortArray): AudioTrack = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
    .setAudioFormat(AudioFormat.Builder().setSampleRate(Duo.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build().apply { write(pcm, 0, pcm.size); play() }
private fun wav(s: FloatArray): ByteArray = java.nio.ByteBuffer.allocate(44 + s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
    put("RIFF".toByteArray()); putInt(36 + s.size * 2); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(Duo.RATE); putInt(Duo.RATE * 2); putShort(2); putShort(16); put("data".toByteArray()); putInt(s.size * 2)
    s.forEach { putShort((it.coerceIn(-1f, 1f) * 30_000).toInt().toShort()) } }.array()
