package ua.dvoie.chat.geo

import ua.dvoie.chat.L

import ua.dvoie.chat.ui.glass
import ua.dvoie.chat.ui.back
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clipToBounds
import android.Manifest
import android.location.Location
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.Haptic
import ua.dvoie.chat.ui.LocalChat
import ua.dvoie.chat.ui.durText
import ua.dvoie.chat.ui.timeOf

/** Панель «Геолокація»: моя позиція на мапі, надіслати разово або увімкнути маячок наживо. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSheet(chatId: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    var granted by remember { mutableStateOf(Geo.hasPermission(ctx)) }
    var loc by remember { mutableStateOf<Location?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = Geo.hasPermission(ctx) }
    LaunchedEffect(granted) {
        if (!granted) perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        else loc = Geo.current(ctx)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(18.dp)).background(c.list)) {
                val l = loc
                if (l != null) {
                    val accent = c.accent.toArgb()
                    AndroidView(
                        factory = { Geo.mapView(it, interactive = true).apply { controller.setCenter(GeoPoint(l.latitude, l.longitude)) } },
                        update = { m -> Geo.mark(m, "me", l.latitude, l.longitude, accent, L("Ви")) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (granted) CircularProgressIndicator(color = c.accent)
                    else Text(L("Потрібен доступ до геолокації"), color = c.secondary)
                }
            }
            Spacer(Modifier.height(10.dp))
            LocOption(ua.dvoie.chat.ui.Lu.MapPin, L("Надіслати мою геопозицію"), loc?.let { L("Точність ~{0} м", it.accuracy.toInt()) } ?: L("Визначаю…"), enabled = loc != null) {
                val l = loc ?: return@LocOption
                Haptic.confirm(view); Repo.sendLocation(chatId, l.latitude, l.longitude, l.accuracy); onDismiss()
            }
            // Наживо в групі — етап 2 (docs/GROUPS.md): поки лише разова геопозиція
            if (!ua.dvoie.chat.data.Groups.isGroupId(chatId)) {
            Text(L("Транслювати наживо"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            Text(L("Співрозмовник бачитиме, як ви рухаєтесь. Можна зупинити будь-коли."), color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15 to L("15 хв"), 60 to L("1 год"), 480 to L("8 год")).forEach { (min, label) ->
                    Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.brand).clickable(enabled = granted) {
                            Haptic.confirm(view); Repo.startLive(chatId, min); onDismiss()
                            Toast.makeText(ctx, L("Маячок увімкнено на {0}", label), Toast.LENGTH_SHORT).show()
                        }.padding(vertical = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            }
            // Нагадування про безпеку: координати точні, а пересланий знімок мапи живе далі
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(ua.dvoie.chat.ui.Lu.TriangleAlert, null, tint = c.secondary, modifier = Modifier.size(15.dp))
                Text(L("Геопозиція показує, де ви. Не надсилайте її з місць, які не можна розкривати."),
                    color = c.secondary, fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LocOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp)
        }
    }
}

/** Бульбашка з мапою: разова точка або живий маячок (з часом, що лишився, і «Зупинити»). */
@Composable
fun LocationBubble(m: Msg, out: Boolean, onOpen: () -> Unit) {
    val c = LocalChat.current
    val liveMap by Repo.live.collectAsState()
    val myLive by Repo.myLive.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val isLive = m.type == "live"
    val until = if (isLive) m.text?.toLongOrNull() ?: 0L else 0L
    val active = isLive && until > now && (if (out) (myLive[m.chatId] ?: 0) > now else liveMap[m.chatId] != null)
    val point: Pair<Double, Double>? = when {
        !isLive -> m.text?.split(",")?.let { p -> p.getOrNull(0)?.toDoubleOrNull()?.let { a -> p.getOrNull(1)?.toDoubleOrNull()?.let { b -> a to b } } }
        !out -> liveMap[m.chatId]?.let { it.lat to it.lng }
        else -> null
    }
    var mine by remember { mutableStateOf<Location?>(null) }
    val ctx = LocalContext.current
    LaunchedEffect(isLive, out) { if (isLive && out && Geo.hasPermission(ctx)) mine = Geo.current(ctx) }
    val pt = point ?: mine?.let { it.latitude to it.longitude }
    Column(Modifier.width(260.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)).background(c.list).clickable(onClick = onOpen)) {
            if (pt != null) {
                StaticMap(pt.first, pt.second, if (isLive) Color(0xFF2ECC71) else c.accent, Modifier.fillMaxSize())
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(ua.dvoie.chat.ui.Lu.LocateFixed, null, tint = c.secondary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (isLive) L("Геопозиція наживо") else L("Геопозиція"), color = if (out) Color.White else c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    when {
                        !isLive -> L("Тапніть, щоб відкрити мапу")
                        active -> L("Ще ") + durText(until - now) + (liveMap[m.chatId]?.let { if (!out) L(" · оновлено о ") + timeOf(it.ts) else "" } ?: "")
                        else -> L("Трансляцію завершено")
                    },
                    color = (if (out) Color.White else c.secondary).copy(alpha = 0.85f), fontSize = 12.sp
                )
            }
            if (out && active) IconButton({ Repo.stopLive(m.chatId) }) { Icon(ua.dvoie.chat.ui.Lu.Radio, L("Зупинити"), tint = Color.White) }
        }
    }
}

/** Повна мапа: точка з повідомлення, жива позиція співрозмовника і ваша; кнопка «Маршрут». */
@Composable
fun MapScreen(nav: NavController, msgId: String) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    var m by remember { mutableStateOf<Msg?>(null) }
    LaunchedEffect(msgId) { m = Repo.dao.msg(msgId) }
    val liveMap by Repo.live.collectAsState()
    var me by remember { mutableStateOf<Location?>(null) }
    LaunchedEffect(Unit) { if (Geo.hasPermission(ctx)) me = Geo.current(ctx) }
    val msg = m ?: return
    val peerLive = liveMap[msg.chatId]
    val target: Pair<Double, Double>? = when (msg.type) {
        "location" -> msg.text?.split(",")?.let { p -> p.getOrNull(0)?.toDoubleOrNull()?.let { a -> p.getOrNull(1)?.toDoubleOrNull()?.let { b -> a to b } } }
        else -> peerLive?.let { it.lat to it.lng }
    }
    val accent = c.accent.toArgb()
    Box(Modifier.fillMaxSize().background(c.list)) {
        val holder = remember { arrayOfNulls<MapView>(1) }
        AndroidView(
            factory = { Geo.mapView(it, interactive = true).also { mv -> holder[0] = mv; (target ?: me?.let { l -> l.latitude to l.longitude })?.let { p -> mv.controller.setCenter(GeoPoint(p.first, p.second)) } } },
            update = { mv ->
                target?.let { Geo.mark(mv, "target", it.first, it.second, if (msg.type == "location") accent else 0xFF2ECC71.toInt(), null) }
                me?.let { Geo.mark(mv, "me", it.latitude, it.longitude, 0xFF3A8DFF.toInt(), L("Ви")) }
            },
            modifier = Modifier.fillMaxSize()
        )
        DisposableEffect(Unit) { onDispose { holder[0]?.onDetach() } }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.glass(CircleShape, strong = true, depth = 8.dp)) {
                IconButton({ nav.back() }) { Icon(ua.dvoie.chat.ui.Lu.ChevronLeft, L("Назад"), tint = c.text) }
            }
        }
        if (target != null) Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp).clip(RoundedCornerShape(18.dp)).background(c.brand)
                .clickable { Geo.route(ctx, target.first, target.second) }.padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(ua.dvoie.chat.ui.Lu.Navigation, null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(L("Маршрут"), color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}


/**
 * Статична мапа для бульбашки: складаємо потрібні тайли OSM навколо точки.
 * Жива MapView у списку повідомлень інколи центрувалась у (0,0) — «блакитний океан».
 */
@Composable
fun StaticMap(lat: Double, lng: Double, pin: Color, modifier: Modifier = Modifier, zoom: Int = 16) {
    val ctx = LocalContext.current
    val n = 1 shl zoom
    val tx = (lng + 180.0) / 360.0 * n
    val latR = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    val ty = (1.0 - kotlin.math.ln(kotlin.math.tan(latR) + 1.0 / kotlin.math.cos(latR)) / Math.PI) / 2.0 * n
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds().background(Color(0xFFF2EFE9))) {
        val t = 128.dp
        val w = maxWidth; val h = maxHeight
        val x0 = kotlin.math.floor(tx - (w / t) / 2).toInt(); val x1 = kotlin.math.floor(tx + (w / t) / 2).toInt()
        val y0 = kotlin.math.floor(ty - (h / t) / 2).toInt(); val y1 = kotlin.math.floor(ty + (h / t) / 2).toInt()
        for (x in x0..x1) for (y in y0..y1) {
            if (y < 0 || y >= n) continue
            val xx = ((x % n) + n) % n
            coil.compose.AsyncImage(
                model = coil.request.ImageRequest.Builder(ctx)
                    .data("https://tile.openstreetmap.org/$zoom/$xx/$y.png")
                    .addHeader("User-Agent", "Dvoie/" + ua.dvoie.chat.BuildConfig.VERSION_NAME + " (Android; ua.dvoie.chat)")
                    .crossfade(true).build(),
                contentDescription = null,
                modifier = Modifier.offset(x = w / 2 + t * (x - tx).toFloat(), y = h / 2 + t * (y - ty).toFloat()).size(t),
            )
        }
        // Пін у центрі
        Box(Modifier.align(Alignment.Center).size(24.dp).clip(CircleShape).background(Color.White).padding(4.dp).clip(CircleShape).background(pin))
        Text("© OpenStreetMap", color = Color(0xFF555555), fontSize = 8.sp,
            modifier = Modifier.align(Alignment.BottomEnd).background(Color(0xB3FFFFFF)).padding(horizontal = 3.dp))
    }
}
