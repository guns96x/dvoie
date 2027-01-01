package ua.dvoie.chat

import ua.dvoie.chat.ui.calmFont
import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import ua.dvoie.chat.ui.screen
import androidx.navigation.compose.rememberNavController
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import ua.dvoie.chat.data.Repo
import kotlinx.coroutines.launch
import ua.dvoie.chat.ui.BootScreen
import ua.dvoie.chat.ui.ChatListScreen
import ua.dvoie.chat.ui.ChatScreen
import ua.dvoie.chat.ui.DvoieTheme
import ua.dvoie.chat.ui.MediaViewer
import ua.dvoie.chat.ui.PeerScreen
import ua.dvoie.chat.ui.SearchScreen
import ua.dvoie.chat.ui.SettingsScreen
import ua.dvoie.chat.ui.SetupScreen
import ua.dvoie.chat.ui.SignInScreen

/** Куди вести зі сповіщення, ярлика чи чужого застосунку: [id] приходить ззовні. null — такого місця немає. */
internal fun routeOf(id: String): String? = when {
    id == "@notes" -> "notes"
    id == "@unheard" -> "unheard"
    id.startsWith("@unheard:") -> id.removePrefix("@unheard:").takeIf(CHAT_ID::matches)?.let { "unheard/$it" }
    id.startsWith("@notes:") -> id.removePrefix("@notes:").takeIf(CHAT_ID::matches)?.let { "notes/$it" }
    else -> id.takeIf(CHAT_ID::matches)?.let { "chat/$it" }
}
// коса риска чи «?» у номері — маршруту немає, і навігація валила застосунок: будь-яка програма на телефоні могла це зробити (24.12.2026)
private val CHAT_ID = Regex("[A-Za-z0-9_-]{1,300}")

class MainActivity : androidx.fragment.app.FragmentActivity() {
    override fun attachBaseContext(base: android.content.Context) { super.attachBaseContext(base); calmFont(base) }
    companion object {
        /** Чат, який треба відкрити після натискання на сповіщення. */
        val pendingChat = mutableStateOf<String?>(null)
        /** Про сповіщення вже спитали. На весь процес: поворот екрана інакше питав би вдруге, а друге «ні» Android запам'ятовує назавжди. */
        private var askedNotif = false
        /** Поділились з іншого застосунку — показати «Надіслати в…». */
        val pendingShare = mutableStateOf<ua.dvoie.chat.ui.ShareData?>(null)
    }

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onDestroy() { ua.dvoie.chat.ui.Frames.stop(this); super.onDestroy() }

    override fun onCreate(savedInstanceState: Bundle?) {
        ua.dvoie.chat.ui.Frames.opening(savedInstanceState != null)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ua.dvoie.chat.ui.Frames.watch(this)
        if (ua.dvoie.chat.data.Reports.looping) { startActivity(Intent(this, ua.dvoie.chat.ui.RecoveryActivity::class.java)); finish(); return }
        // Після перестворення (тема, поворот) чи з «Останніх» той самий інтент приходить ще раз —
        // не відкриваємо чат зі сповіщення повторно, інакше «Назад» повертає в нього знову.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) handleIntent(intent)
        // «Зупинити» в налаштуваннях телефона стирає будильники — ставимо знову й нагадуємо пропущене
        if (savedInstanceState == null) Repo.scope.launch { runCatching { ua.dvoie.chat.data.Reminders.restore(applicationContext) } }

        val start = when {
            Firebase.auth.currentUser == null -> "signin"
            Repo.profileReady -> "chats"
            else -> "boot"
        }
        setContent {
            DvoieTheme {
                // статистику ввімкнули чи вимкнули — кадри рахуються чи ні одразу, а не після перезапуску
                androidx.compose.runtime.LaunchedEffect(ua.dvoie.chat.data.Metrics.enabled.value) { if (ua.dvoie.chat.data.Metrics.enabled.value) ua.dvoie.chat.ui.Frames.watch(this@MainActivity) else ua.dvoie.chat.ui.Frames.stop(this@MainActivity) }
                androidx.compose.runtime.LaunchedEffect(ua.dvoie.chat.ui.AppLock.enabled.value, ua.dvoie.chat.ui.AppLock.noScreenshots.value) { ua.dvoie.chat.ui.AppLock.applyWindow(this@MainActivity) }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                val nav = rememberNavController(); ua.dvoie.chat.ui.NavFx.Ground()
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                // Розмова триває, а екран інший — смужка вгорі; відступ під рядок стану тоді вже її, а не екрана
                val talking = ua.dvoie.chat.call.CallStrip()
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).then(if (talking) androidx.compose.ui.Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.statusBars) else androidx.compose.ui.Modifier)) {
                // Переходи — коротке згасання (NavFx у Feel.kt); «перелітання» аватара прибрано 08.12 на прохання власника.
                // Прогнозований «назад» вимкнено (10.12, власник): анімація повернення до списку заважала; «назад» — те саме згасання.
                NavHost(nav, startDestination = start,
                    enterTransition = { ua.dvoie.chat.ui.NavFx.enterOf(this) },
                    exitTransition = { ua.dvoie.chat.ui.NavFx.exit },
                    popEnterTransition = { ua.dvoie.chat.ui.NavFx.popEnter },
                    popExitTransition = { ua.dvoie.chat.ui.NavFx.popExit },
                ) {
                    screen("signin") {
                        SignInScreen { nav.navigate("boot") { popUpTo(0) } }
                    }
                    screen("boot") { BootScreen(nav) }
                    screen("setup") {
                        SetupScreen(first = true) { nav.navigate("chats") { popUpTo(0) } }
                    }
                    screen("chats") { ChatListScreen(nav) }
                    screen("search") { SearchScreen(nav) }
                    screen("settings") { SettingsScreen(nav) }
                    screen("settings/{sec}") { SettingsScreen(nav, it.arguments?.getString("sec")) }
                    screen("chat/{id}") { ChatScreen(nav, it.arguments!!.getString("id")!!) }
                    screen("newgroup") { ua.dvoie.chat.ui.NewGroupScreen(nav) }
                    screen("group/{id}") { ua.dvoie.chat.ui.GroupInfoScreen(nav, it.arguments!!.getString("id")!!) }
                    screen("peer/{id}") { PeerScreen(nav, it.arguments!!.getString("id")!!) }
                    screen("view/{id}") { MediaViewer(nav, it.arguments!!.getString("id")!!) }
                    screen("security") { ua.dvoie.chat.ui.SecurityScreen(nav) }
                    screen("unheard") { ua.dvoie.chat.ui.UnheardScreen(nav, null) }
                    screen("unheard/{chat}") { ua.dvoie.chat.ui.UnheardScreen(nav, it.arguments?.getString("chat")) }
                    screen("notes") { ua.dvoie.chat.ui.NotesScreen(nav) }
                    screen("notes/{chat}") { ua.dvoie.chat.ui.NotesScreen(nav, it.arguments?.getString("chat")) }
                    screen("appearance") { ua.dvoie.chat.ui.AppearanceScreen(nav) }
                    screen("space") { ua.dvoie.chat.ui.SpaceScreen(nav) }
                    screen("seal") { ua.dvoie.chat.ui.SealScreen(nav) }
                    screen("wishes") { ua.dvoie.chat.ui.WishesScreen(nav) }
                    screen("wishes/{chat}") { ua.dvoie.chat.ui.WishesScreen(nav, it.arguments?.getString("chat")) }
                    screen("map/{id}") { ua.dvoie.chat.geo.MapScreen(nav, it.arguments!!.getString("id")!!) }
                }
                } }
                // Код під примусом / основний код перемкнули базу — заново відкриваємо список, щоб усе перечиталось з неї
                ua.dvoie.chat.ui.FollowBase(nav)
                // Вийшли, а екран тим часом перебудувався (поворот) — сам він до входу вже не поведе
                val outs by Repo.outs.collectAsState()
                androidx.compose.runtime.LaunchedEffect(outs) { if (outs > 0 && Firebase.auth.currentUser == null && nav.currentDestination?.route != "signin") runCatching { nav.navigate("signin") { popUpTo(0) } } }
                // Відкрити чат зі сповіщення / ярлика — тут, а не в списку чатів: інакше, якщо чат уже був відкритий,
                // перехід спрацьовував пізніше, коли людина натискала «Назад», і чат відкривався знову.
                val pc = pendingChat.value
                val cur by nav.currentBackStackEntryAsState()
                val route = cur?.destination?.route
                androidx.compose.runtime.LaunchedEffect(route) { if (route != null) { ua.dvoie.chat.data.Trail.add("screen $route"); ua.dvoie.chat.ui.Frames.at(route) } }
                // Дозвіл на сповіщення — коли людина вже ввійшла й бачить чати: раніше вікно вискакувало поверх угоди, ще до знайомства, і «ні» лишалось назавжди
                val invited = ua.dvoie.chat.data.Invite.asked.value != null   // спершу «Почати чат?», тоді системне вікно: разом вони накладались, і «ні» натискали не читаючи
                androidx.compose.runtime.LaunchedEffect(route == "chats", ua.dvoie.chat.ui.AppLock.locked.value, invited) {
                    if (route != "chats" || invited || ua.dvoie.chat.ui.AppLock.locked.value || Build.VERSION.SDK_INT < 33 || askedNotif) return@LaunchedEffect
                    kotlinx.coroutines.delay(900); askedNotif = true
                    if (androidx.core.content.ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                androidx.compose.runtime.LaunchedEffect(pc, route) {
                    val id = pc ?: return@LaunchedEffect
                    if (route == null || route in setOf("signin", "boot", "setup")) return@LaunchedEffect   // дочекаємось входу
                    pendingChat.value = null
                    if (route == "chat/{id}" && cur?.arguments?.getString("id") == id) return@LaunchedEffect   // уже тут
                    // той самий список «Непрослуханих»: новий екран поверх старого зупинив би те, що старий щойно ввімкнув
                    if (route.startsWith("unheard") && id == cur?.arguments?.getString("chat").let { if (it == null) "@unheard" else "@unheard:$it" }) return@LaunchedEffect
                    // над списком чатів рівно один екран: «Назад» одразу повертає до списку
                    nav.navigate(routeOf(id) ?: return@LaunchedEffect) { popUpTo("chats"); launchSingleTop = true }
                }
                if (!ua.dvoie.chat.ui.AppLock.covered) { ua.dvoie.chat.ui.ShareDialog(nav); ua.dvoie.chat.ui.InviteDialog(nav, route); with(ua.dvoie.chat.ui.SavedHint) { Overlay() } }
                if (ua.dvoie.chat.ui.AppLock.covered) ua.dvoie.chat.ui.LockScreen()
                // угода користувача — при першому вході (і при новій версії угоди)
                if (!ua.dvoie.chat.ui.Agreement.ok()) ua.dvoie.chat.ui.AgreementScreen()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Іконку стилю міняємо, коли застосунок іде у фон — лаунчер не закриє його посеред вибору
        // у фоні: система переносить ярлики людей до кількох секунд, а це потік екрана
        if (!isChangingConfigurations && reallyLeft()) Repo.scope.launch(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.delay(1_000); if (!Repo.foreground) ua.dvoie.chat.ui.AppIcon.sync(applicationContext) }
        ua.dvoie.chat.ui.Window.refresh()
    }

    /**
     * Людина справді вийшла, а не вибирає папку, фото, знімає камерою чи ділиться (чуже вікно тоді лежить у нашому ж завданні) і не просто погасила екран.
     * Зміна значка вимикає компонент, з якого запущено застосунок, — Android прибирає все завдання разом із тим вікном: «вилетіло» (власник, 21.12).
     */
    private fun reallyLeft(): Boolean = runCatching {
        getSystemService(android.os.PowerManager::class.java).isInteractive &&
            getSystemService(android.app.ActivityManager::class.java).appTasks.all { (it.taskInfo?.numActivities ?: 2) <= 1 }
    }.getOrDefault(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) ua.dvoie.chat.data.Invite.nickOf(i.dataString)?.let { ua.dvoie.chat.data.Invite.keep(applicationContext, it) }
        val own = i != null && ua.dvoie.chat.ui.Wishes.isOwn(this, i)
        // нове натискання скасовує попереднє: інакше «Передзвонити» Ользі, натиснуте під замком, спрацювало б після сповіщення від Марка
        if (i != null && listOf("chatId", "unheard", "notes").any(i::hasExtra)) ua.dvoie.chat.ui.Wishes.forget()
        i?.getStringExtra("jump")?.let { ua.dvoie.chat.ui.ChatJump.to(i.getStringExtra("chatId"), it, memory = i.getLongExtra("memory", 0L)) }
        i?.getStringExtra("play")?.let { ua.dvoie.chat.media.PlaySoon.fromNotification(i.getStringExtra("chatId"), it, own && i.getBooleanExtra("ask", false)) }
        i?.getStringExtra("chatId")?.let { id ->
            pendingChat.value = id
            if (own && i.hasExtra("call")) ua.dvoie.chat.ui.CallSoon.wanted = id to i.getBooleanExtra("call", false)
            if (own) i.getStringExtra("sos")?.let { ua.dvoie.chat.ui.CallSoon.sos = id to it }   // саме нічого не надсилає — лише питає
            // «Приєднатися» в сповіщенні рації — лише якщо справді кликали
            if (own && i.getBooleanExtra("radio", false) && id in ua.dvoie.chat.call.Radio.invites) ua.dvoie.chat.call.Radio.joinAsked = id
        }
        i?.getStringExtra("unheard")?.let { u ->
            val id = if (u == "*") "@unheard" else "@unheard:$u"; pendingChat.value = id
            // такого списку немає — нічого й не вмикати: інакше заграло б, коли «Непрослухані» відкриють самі
            if (own && routeOf(id) != null && i.getBooleanExtra("listen", false)) ua.dvoie.chat.media.ListenQueue.wish = ua.dvoie.chat.media.ListenQueue.Wish(u.takeIf { it != "*" }, i.getStringArrayExtra("clips")?.toList().orEmpty())
        }
        if (i?.getBooleanExtra("notes", false) == true) pendingChat.value = i.getStringExtra("notesChat")?.let { "@notes:$it" } ?: "@notes"
        ua.dvoie.chat.ui.Shortcuts.parse(i)?.let { pendingShare.value = it }
    }
}
