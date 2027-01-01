package ua.dvoie.chat.geo

import coil3.request.crossfade
import coil3.network.httpHeaders
import ua.dvoie.chat.ui.Rd

import ua.dvoie.chat.L

import ua.dvoie.chat.ui.glass
import ua.dvoie.chat.ui.back
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clipToBounds
import android.Manifest
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.Repo
import ua.dvoie.chat.ui.Haptic
import ua.dvoie.chat.ui.LocalChat
import ua.dvoie.chat.ui.durText
import ua.dvoie.chat.ui.timeOf

/** Панель «Геолокація»: моя позиція на мапі, надіслати разово або увімкнути маячок наживо. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSheet(chatId: String, /** «Потрібна допомога»: знайшли свіже місце — надсилаємо самі, без другого дотику. */ auto: Boolean = false, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    var granted by remember { mutableStateOf(Geo.hasPermission(ctx)) }
    var loc by remember { mutableStateOf<Location?>(null) }
    // «Обрати місце на мапі»: шпилька в центрі, людина пересуває мапу під неї (місце зустрічі, адреса)
    var picking by remember { mutableStateOf(false) }
    var pickAt by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var moving by remember { mutableStateOf(false) }; var byHand by remember { mutableStateOf(false) }   // мапа ще їде під шпилькою (і чи це палець)
    // Чому ще немає місця: null — шукаємо; "off" — геопозицію на телефоні вимкнено; "none" — не знайшли; "denied" — не дозволили
    var why by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val asks = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = Geo.hasPermission(ctx); why = if (granted) null else "denied"; attempt++ }
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { attempt++ }
    LaunchedEffect(attempt) {
        if (!granted) { if (why == null) perm.launch(asks); return@LaunchedEffect }
        if (!Geo.enabled(ctx)) { why = "off"; return@LaunchedEffect }
        why = null
        loc = Geo.current(ctx).also { if (it == null) why = "none" }
    }
    if (auto) LaunchedEffect(loc) { val l = loc ?: return@LaunchedEffect; if (Geo.age(l) <= Geo.STALE) { Repo.sendLocation(chatId, l.latitude, l.longitude, l.accuracy, once = false); onDismiss() } }
    // повернулись із налаштувань телефона — пробуємо ще
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && why != null) { granted = Geo.hasPermission(ctx); if (granted) attempt++ } }
        life.lifecycle.addObserver(o); onDispose { life.lifecycle.removeObserver(o) }
    }
    fun fix() {
        Haptic.tick(view)
        when (why) {
            // вікно Google «Увімкнути геопозицію?» просто тут; немає його — налаштування телефона
            "off" -> com.google.android.gms.location.LocationServices.getSettingsClient(ctx).checkLocationSettings(com.google.android.gms.location.LocationSettingsRequest.Builder().setAlwaysShow(true)
                .addLocationRequest(com.google.android.gms.location.LocationRequest.Builder(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, 10_000).build()).build())
                .addOnSuccessListener { attempt++ }
                .addOnFailureListener { e ->
                    val ask = (e as? com.google.android.gms.common.api.ResolvableApiException)?.let { runCatching { turnOn.launch(androidx.activity.result.IntentSenderRequest.Builder(it.resolution).build()) }.isSuccess } == true
                    if (!ask) runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                }
            "denied" -> if ((ctx as? android.app.Activity)?.let { a -> asks.any { androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(a, it) } } == true) perm.launch(asks)
                else runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null))) }
            else -> attempt++
        }
    }
    ua.dvoie.chat.ui.GlassSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.card, scroll = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 12.dp).clip(Rd.m).background(c.list)) {
                val l = loc
                if (l != null || picking) {
                    // без доступу до геопозиції вибір починається з Києва
                    val start = l?.let { it.latitude to it.longitude } ?: pickAt ?: (50.4501 to 30.5234)
                    GeoMap(start, listOfNotNull(l?.let { MapPt(it.latitude, it.longitude, c.accent.toArgb()) }), Modifier.fillMaxSize(),
                        onMoving = { hand -> moving = true; byHand = hand },
                        onCenter = if (picking) ({ pickAt = it; if (moving && byHand) Haptic.tick(view); moving = false }) else null)
                    if (picking) {
                        // кінчик шпильки — рівно в центрі мапи
                        Icon(ua.dvoie.chat.ui.Lu.MapPin, null, tint = c.accent,
                            modifier = Modifier.align(Alignment.Center).offset(y = (-18).dp).size(38.dp))
                        Box(Modifier.align(Alignment.Center).size(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)))
                    }
                } else Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (why == null) CircularProgressIndicator(color = c.accent)
                    else {
                        Text(when (why) { "off" -> L("Геопозицію на телефоні вимкнено"); "denied" -> L("Dvoie не має доступу до геопозиції"); else -> L("Не вдалося визначити місце. У приміщенні сигнал слабкий: підійдіть до вікна") },
                            color = c.text, fontSize = 15.sp, lineHeight = 21.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(when (why) { "off" -> L("Увімкнути"); "denied" -> L("Дозволити"); else -> L("Спробувати ще") }, color = c.onAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 12.dp).clip(Rd.s).background(c.accent).clickable { fix() }.padding(horizontal = 18.dp, vertical = 10.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (picking) {
                val p = pickAt
                // поки мапа їде, під шпилькою вже інше місце, а в нас ще попереднє: кнопка надіслала б його
                val sub = if (moving) L("Вибираємо місце…") else p?.let { pt -> loc?.let { Geo.fromYou(it.latitude to it.longitude, pt) } ?: Geo.coords(pt.first, pt.second) }
                    ?: L("Пересуньте мапу під шпильку")
                LocOption(ua.dvoie.chat.ui.Lu.MapPin, L("Надіслати це місце"), sub, enabled = p != null && !moving) {
                    val pt = p ?: return@LocOption
                    Haptic.confirm(view); Repo.sendPlace(chatId, pt.first, pt.second); onDismiss()
                }
                LocOption(ua.dvoie.chat.ui.Lu.LocateFixed, L("Моя геопозиція"), L("Повернутися до того, де ви зараз"), enabled = true) {
                    picking = false
                }
            } else {
            // свіжого немає, а телефон пам'ятає давнє — кажемо прямо, наскільки: інакше близький поїхав би туди, де вас уже немає
            val old = loc?.let { Geo.age(it) }?.takeIf { it > Geo.STALE }
            LocOption(ua.dvoie.chat.ui.Lu.MapPin, if (old != null) L("Надіслати останнє відоме місце") else L("Надіслати мою геопозицію"), loc?.let { if (old != null) L("Виміряно {0} тому. Нового телефон поки не знайшов", ua.dvoie.chat.ui.pauseText(old)) else L("Точність ~{0} м", it.accuracy.toInt()) }
                ?: if (why == null) L("Визначаю…") else L("Недоступна"), enabled = loc != null) {
                val l = loc ?: return@LocOption
                Haptic.confirm(view); Repo.sendLocation(chatId, l.latitude, l.longitude, l.accuracy); onDismiss()
            }
            LocOption(ua.dvoie.chat.ui.Lu.Navigation, L("Обрати місце на мапі"), L("Місце зустрічі чи адреса — не там, де ви"), enabled = true) {
                Haptic.tick(view); picking = true
            }
            }
            // Наживо в групі — етап 2 (docs/GROUPS.md): поки лише разова геопозиція
            if (!picking && !ua.dvoie.chat.data.Groups.isGroupId(chatId)) {
            Text(L("Транслювати наживо"), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            Text(L("Співрозмовник бачитиме, як ви рухаєтесь. Можна зупинити будь-коли."), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15 to L("15 хв"), 60 to L("1 год"), 480 to L("8 год")).forEach { (min, label) ->
                    Text(label, color = c.onBrand, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        modifier = Modifier.weight(1f).clip(Rd.s).background(c.brand).clickable {
                            if (!granted || !Geo.enabled(ctx)) { why = if (!granted) "denied" else "off"; fix(); return@clickable }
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
        Box(Modifier.size(42.dp).clip(CircleShape).background(c.brand), contentAlignment = Alignment.Center) { Icon(icon, null, tint = c.onBrand) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp)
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
    val isLive = m.type == "live"
    // щосекундний годинник потрібен лише живому маячку (раніше тікав і на кожній разовій точці)
    LaunchedEffect(isLive) { if (isLive) while (true) { delay(1000); now = System.currentTimeMillis() } }
    val until = if (isLive) m.text?.toLongOrNull() ?: 0L else 0L
    val active = isLive && until > now && (if (out) (myLive[m.chatId] ?: 0) > now else liveMap[m.chatId] != null)
    val point: Pair<Double, Double>? = when {
        !isLive -> m.text?.split(",")?.let { p -> p.getOrNull(0)?.toDoubleOrNull()?.let { a -> p.getOrNull(1)?.toDoubleOrNull()?.let { b -> a to b } } }
        !out -> liveMap[m.chatId]?.let { it.lat to it.lng }
        else -> null
    }
    var mine by remember { mutableStateOf<Location?>(null) }
    val ctx = LocalContext.current
    // своя жива — лише поки триває (для давно завершеної показувати теперішнє місце неправильно), і спершу без GPS:
    // бульбашка з'являється при кожному гортанні, точний вимір щоразу садив би батарею
    LaunchedEffect(isLive, out, active) { if (isLive && out && active && Geo.hasPermission(ctx)) mine = Geo.last(ctx) ?: Geo.current(ctx) }
    val pt = point ?: mine?.let { it.latitude to it.longitude }
    Column(Modifier.width(260.dp)) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(Rd.s).background(c.list).clickable(onClick = onOpen)) {
            if (pt != null) {
                StaticMap(pt.first, pt.second, if (isLive) Color(0xFF2ECC71) else c.accent, Modifier.fillMaxSize())
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(ua.dvoie.chat.ui.Lu.LocateFixed, null, tint = c.secondary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // 4-те поле «p» — точку обрали на мапі (місце зустрічі), а не «де я»
                val place = !isLive && m.text?.split(",")?.getOrNull(3) == "p"
                Text(if (isLive) L("Геопозиція наживо") else if (place) L("Місце на мапі") else L("Геопозиція"), color = if (out) Color.White else c.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    when {
                        !isLive -> L("Торкніться, щоб відкрити мапу")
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
        val pts = listOfNotNull(
            target?.let { MapPt(it.first, it.second, if (msg.type == "location") accent else 0xFF2ECC71.toInt()) },
            me?.let { MapPt(it.latitude, it.longitude, 0xFF3A8DFF.toInt()) },
        )
        var routeOpen by remember { mutableStateOf(false) }
        GeoMap(target ?: me?.let { l -> l.latitude to l.longitude }, pts, Modifier.fillMaxSize(), texture = false,
            bottomInset = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            onPointClick = { pt -> if (target != null && pt.lat == target.first && pt.lng == target.second) routeOpen = true })
        if (routeOpen && target != null) RouteSheet(target, me?.let { it.latitude to it.longitude }) { routeOpen = false }
        // підписи мапи — над системною смугою, у кутах (кнопка «Маршрут» — по центру)
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.glass(CircleShape, strong = true, depth = 8.dp)) {
                IconButton({ nav.back() }) { Icon(ua.dvoie.chat.ui.Lu.ChevronLeft, L("Назад"), tint = c.text) }
            }
        }
        if (target != null) Row(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp).clip(Rd.m).background(c.brand)
                .clickable { routeOpen = true }.padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(ua.dvoie.chat.ui.Lu.Navigation, null, tint = c.onBrand)
            Spacer(Modifier.width(8.dp))
            Text(L("Маршрут"), color = c.onBrand, fontWeight = FontWeight.SemiBold)
            // відстань від вас — щоб одразу знати, пішки чи їхати
            me?.let { l -> l.latitude to l.longitude }?.takeIf { Geo.meters(it, target) >= 50 }?.let { here ->
                Text("  ·  " + Geo.distance(here, target), color = c.onBrand.copy(alpha = 0.85f))
            }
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
    val dark = LocalChat.current.dark
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds().background(if (dark) Color(0xFF1E2126) else Color(0xFFF2EFE9))) {
        val t = 128.dp
        val w = maxWidth; val h = maxHeight
        val x0 = kotlin.math.floor(tx - (w / t) / 2).toInt(); val x1 = kotlin.math.floor(tx + (w / t) / 2).toInt()
        val y0 = kotlin.math.floor(ty - (h / t) / 2).toInt(); val y1 = kotlin.math.floor(ty + (h / t) / 2).toInt()
        for (x in x0..x1) for (y in y0..y1) {
            if (y < 0 || y >= n) continue
            val xx = ((x % n) + n) % n
            coil3.compose.AsyncImage(
                model = coil3.request.ImageRequest.Builder(ctx)
                    .data(Geo.tile(zoom, xx, y, dark))
                    .httpHeaders(coil3.network.NetworkHeaders.Builder().set("User-Agent", "Dvoie/" + ua.dvoie.chat.BuildConfig.VERSION_NAME + " (Android; ua.dvoie.chat)").build())
                    .crossfade(true).build(),
                contentDescription = null,
                modifier = Modifier.offset(x = w / 2 + t * (x - tx).toFloat(), y = h / 2 + t * (y - ty).toFloat()).size(t),
            )
        }
        // Пін у центрі
        Box(Modifier.align(Alignment.Center).size(24.dp).clip(CircleShape).background(Color.White).padding(4.dp).clip(CircleShape).background(pin))
        GeoAttribution(small = true)
    }
}

/** Точка на мапі: кружок кольору [color] з білою облямівкою. */
data class MapPt(val lat: Double, val lng: Double, val color: Int)

/**
 * Обов'язкові підписи на кожній мапі (умови MapTiler Free і ліцензія ODbL OpenStreetMap):
 * ліворуч унизу — логотип MapTiler з посиланням, праворуч — «© MapTiler © учасники OpenStreetMap» (дотик — сторінка прав OSM).
 */
@Composable
fun androidx.compose.foundation.layout.BoxScope.GeoAttribution(small: Boolean = false, bottom: androidx.compose.ui.unit.Dp = 0.dp) {
    val ctx = LocalContext.current
    fun open(url: String) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    if (Geo.maptiler) androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(ua.dvoie.chat.R.drawable.maptiler_logo), "MapTiler",
        Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = bottom + 4.dp).height(if (small) 13.dp else 18.dp)
            .then(if (small) Modifier else Modifier.clickable { open("https://www.maptiler.com/") })
    )
    Text(if (Geo.maptiler) L("© MapTiler © учасники OpenStreetMap") else L("© учасники OpenStreetMap"),
        color = Color(0xFF333333), fontSize = if (small) 7.sp else 10.sp, lineHeight = if (small) 8.sp else 12.sp,
        modifier = Modifier.align(Alignment.BottomEnd)
            .padding(end = if (small) 0.dp else 8.dp, bottom = bottom + if (small) 0.dp else 6.dp)
            .background(Color(0xB3FFFFFF), if (small) RoundedCornerShape(topStart = 4.dp) else RoundedCornerShape(4.dp))
            .then(if (small) Modifier else Modifier.clickable { open("https://www.openstreetmap.org/copyright") })
            .padding(horizontal = 4.dp, vertical = 1.dp))
}

/**
 * Векторна мапа MapLibre (стиль MapTiler, темний у темних темах). MapView — у режимі TextureView, щоб заокруглені кути
 * й переходи екранів її обрізали; життєвий цикл — від екрана. Перша камера — на [center], далі користувач рухає сам.
 */
@Composable
fun GeoMap(center: Pair<Double, Double>?, points: List<MapPt>, modifier: Modifier = Modifier, bottomInset: androidx.compose.ui.unit.Dp = 0.dp, texture: Boolean = true,
           onPointClick: ((MapPt) -> Unit)? = null, onMoving: (byHand: Boolean) -> Unit = {}, onCenter: ((Pair<Double, Double>) -> Unit)? = null) {
    val ctx = LocalContext.current
    val dark = LocalChat.current.dark
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val view = remember {
        Geo.mapInit(ctx.applicationContext)
        org.maplibre.android.maps.MapView(ctx, org.maplibre.android.maps.MapLibreMapOptions.createFromAttributes(ctx)
            .textureMode(texture).logoEnabled(false).attributionEnabled(false).compassEnabled(false)
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false)).also { it.onCreate(null) }
    }
    var map by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    var style by remember { mutableStateOf<org.maplibre.android.maps.Style?>(null) }
    DisposableEffect(owner) {
        var started = false; var resumed = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> { view.onStart(); started = true }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> { view.onResume(); resumed = true }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> { view.onPause(); resumed = false }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> { view.onStop(); started = false }
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            if (resumed) view.onPause()
            if (started) view.onStop()
            view.onDestroy()
        }
    }
    LaunchedEffect(Unit) { view.getMapAsync { m -> map = m } }
    // тап по крапці: найближча в межах ~28 dp (сама крапка — 9 dp, палець ширший)
    val curPoints = androidx.compose.runtime.rememberUpdatedState(points)
    val curClick = androidx.compose.runtime.rememberUpdatedState(onPointClick)
    DisposableEffect(map) {
        val m = map ?: return@DisposableEffect onDispose { }
        val slop = 28 * ctx.resources.displayMetrics.density
        val l = org.maplibre.android.maps.MapLibreMap.OnMapClickListener { ll ->
            val cb = curClick.value ?: return@OnMapClickListener false
            val at = m.projection.toScreenLocation(ll)
            val hit = curPoints.value.minByOrNull { p ->
                val s = m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(p.lat, p.lng))
                kotlin.math.hypot((s.x - at.x).toDouble(), (s.y - at.y).toDouble())
            }?.takeIf { p ->
                val s = m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(p.lat, p.lng))
                kotlin.math.hypot((s.x - at.x).toDouble(), (s.y - at.y).toDouble()) <= slop
            }
            if (hit != null) { cb(hit); true } else false
        }
        m.addOnMapClickListener(l)
        onDispose { m.removeOnMapClickListener(l) }
    }
    // вибір місця: щоразу, як мапа зупинилась, повідомляємо координати центру
    val curCenter = androidx.compose.runtime.rememberUpdatedState(onCenter); val curMoving = androidx.compose.runtime.rememberUpdatedState(onMoving)
    DisposableEffect(map) {
        val m = map ?: return@DisposableEffect onDispose { }
        val l = org.maplibre.android.maps.MapLibreMap.OnCameraIdleListener {
            m.cameraPosition.target?.let { t -> curCenter.value?.invoke(t.latitude to t.longitude) }
        }
        val go = org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener { why -> curMoving.value(why == org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) }
        m.addOnCameraIdleListener(l); m.addOnCameraMoveStartedListener(go)
        onDispose { m.removeOnCameraIdleListener(l); m.removeOnCameraMoveStartedListener(go) }
    }
    LaunchedEffect(map, onCenter != null) {
        val m = map ?: return@LaunchedEffect
        if (onCenter != null) m.cameraPosition.target?.let { t -> onCenter(t.latitude to t.longitude) }
    }
    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Geo.style(dark)) { s ->
            s.addSource(org.maplibre.android.style.sources.GeoJsonSource("pts"))
            s.addLayer(org.maplibre.android.style.layers.CircleLayer("pts", "pts").withProperties(
                org.maplibre.android.style.layers.PropertyFactory.circleRadius(9f),
                org.maplibre.android.style.layers.PropertyFactory.circleColor(
                    org.maplibre.android.style.expressions.Expression.toColor(org.maplibre.android.style.expressions.Expression.get("c"))),
                org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth(3f),
            ))
            style = s
        }
    }
    var centered by remember { mutableStateOf(false) }
    LaunchedEffect(map, center) {
        val m = map ?: return@LaunchedEffect
        val p = center ?: return@LaunchedEffect
        if (centered) return@LaunchedEffect
        centered = true
        m.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
            .target(org.maplibre.android.geometry.LatLng(p.first, p.second)).zoom(15.5).build()
    }
    LaunchedEffect(style, points) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>("pts")?.setGeoJson(
            org.maplibre.geojson.FeatureCollection.fromFeatures(points.map { pt ->
                org.maplibre.geojson.Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(pt.lng, pt.lat)).also {
                    it.addStringProperty("c", String.format(java.util.Locale.ROOT, "#%06X", 0xFFFFFF and pt.color))
                }
            })
        )
    }
    Box(modifier) {
        AndroidView({ view }, Modifier.fillMaxSize())
        GeoAttribution(bottom = bottomInset)
    }
}

/**
 * «Маршрут»: усі встановлені мапи й навігатори (Google Карти й Waze — одразу з маршрутом), копіювати координати,
 * поділитися посиланням на точку. Відкривається кнопкою «Маршрут», тапом по крапці на мапі й з меню повідомлення.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSheet(target: Pair<Double, Double>, me: Pair<Double, Double>?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val apps = remember(target) { Geo.routeApps(ctx, target.first, target.second) }
    var mine by remember { mutableStateOf(me) }
    LaunchedEffect(Unit) { if (mine == null && Geo.hasPermission(ctx)) Geo.current(ctx)?.let { mine = it.latitude to it.longitude } }
    ua.dvoie.chat.ui.GlassSheet(onDismissRequest = onDismiss, scroll = true) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
            ua.dvoie.chat.ui.SheetTitle(L("Маршрут"))
            Text(listOfNotNull(mine?.let { Geo.fromYou(it, target) }, Geo.coords(target.first, target.second).replace(",", ", "))
                .joinToString("  ·  "), fontSize = 13.sp, color = c.secondary)
        }
        apps.forEach { a ->
            RouteRow(a.icon, null, a.label, if (a.route) L("Прокласти маршрут") else L("Відкрити точку")) {
                onDismiss(); Geo.open(ctx, a, target.first, target.second)
            }
        }
        if (apps.isEmpty()) RouteRow(null, ua.dvoie.chat.ui.Lu.ExternalLink, L("Відкрити в браузері"), L("Немає застосунку мап — відкриється сайт")) {
            onDismiss(); Geo.open(ctx, null, target.first, target.second)
        }
        RouteRow(null, ua.dvoie.chat.ui.Lu.Copy, L("Копіювати координати"), null) {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(L("Координати"), Geo.coords(target.first, target.second).replace(",", ", ")))
            if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, L("Скопійовано"), Toast.LENGTH_SHORT).show()
            onDismiss()
        }
        RouteRow(null, ua.dvoie.chat.ui.Lu.Forward, L("Поділитися місцем"), L("Посилання відкриється в мапах на будь-якому телефоні")) {
            onDismiss()
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, "📍 " + Geo.webLink(target.first, target.second))
            runCatching { ctx.startActivity(android.content.Intent.createChooser(send, L("Поділитися місцем")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RouteRow(icon: android.graphics.drawable.Drawable?, vector: androidx.compose.ui.graphics.vector.ImageVector?, title: String, sub: String?, onClick: () -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (icon != null) {
                val bmp = remember(icon) { runCatching { icon.toBitmap(96, 96).asImageBitmap() }.getOrNull() }
                if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(36.dp))
            } else if (vector != null) Box(Modifier.size(36.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(vector, null, tint = c.accent, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 16.sp)
            if (sub != null) Text(sub, color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}
