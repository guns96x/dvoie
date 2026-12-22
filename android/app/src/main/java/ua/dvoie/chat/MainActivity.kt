package ua.dvoie.chat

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
import androidx.compose.foundation.layout.fillMaxSize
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

class MainActivity : androidx.fragment.app.FragmentActivity() {
    companion object {
        /** Чат, який треба відкрити після натискання на сповіщення. */
        val pendingChat = mutableStateOf<String?>(null)
        /** Відкрито зі сповіщення про оновлення — одразу почати завантаження. */
        /** Поділились з іншого застосунку — показати «Надіслати в…». */
        val pendingShare = mutableStateOf<ua.dvoie.chat.ui.ShareData?>(null)
    }

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Після перестворення (тема, поворот) чи з «Останніх» той самий інтент приходить ще раз —
        // не відкриваємо чат зі сповіщення повторно, інакше «Назад» повертає в нього знову.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) handleIntent(intent)
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        // «Зупинити» в налаштуваннях телефона стирає будильники — ставимо знову й нагадуємо пропущене
        if (savedInstanceState == null) Repo.scope.launch { runCatching { ua.dvoie.chat.data.Reminders.restore(applicationContext) } }

        val start = when {
            Firebase.auth.currentUser == null -> "signin"
            Repo.profileReady -> "chats"
            else -> "boot"
        }
        setContent {
            DvoieTheme {
                androidx.compose.runtime.LaunchedEffect(ua.dvoie.chat.ui.AppLock.enabled.value, ua.dvoie.chat.ui.AppLock.noScreenshots.value) { ua.dvoie.chat.ui.AppLock.applyWindow(this@MainActivity) }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                val nav = rememberNavController()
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
                    screen("seal") { ua.dvoie.chat.ui.SealScreen(nav) }
                    screen("wishes") { ua.dvoie.chat.ui.WishesScreen(nav) }
                    screen("wishes/{chat}") { ua.dvoie.chat.ui.WishesScreen(nav, it.arguments?.getString("chat")) }
                    screen("map/{id}") { ua.dvoie.chat.geo.MapScreen(nav, it.arguments!!.getString("id")!!) }
                }
                // Код під примусом / основний код перемкнули базу — заново відкриваємо список, щоб усе перечиталось з неї
                val gen by Repo.dbGen.collectAsState()
                androidx.compose.runtime.LaunchedEffect(gen) { if (gen > 0) runCatching { nav.navigate("chats") { popUpTo(0) } } }
                // Відкрити чат зі сповіщення / ярлика — тут, а не в списку чатів: інакше, якщо чат уже був відкритий,
                // перехід спрацьовував пізніше, коли людина натискала «Назад», і чат відкривався знову.
                val pc = pendingChat.value
                val cur by nav.currentBackStackEntryAsState()
                val route = cur?.destination?.route
                androidx.compose.runtime.LaunchedEffect(pc, route) {
                    val id = pc ?: return@LaunchedEffect
                    if (route == null || route in setOf("signin", "boot", "setup")) return@LaunchedEffect   // дочекаємось входу
                    pendingChat.value = null
                    if (route == "chat/{id}" && cur?.arguments?.getString("id") == id) return@LaunchedEffect   // уже тут
                    // над списком чатів рівно один екран: «Назад» одразу повертає до списку
                    nav.navigate(when {
                        id == "@notes" -> "notes"
                        id == "@unheard" -> "unheard"
                        id.startsWith("@unheard:") -> "unheard/" + id.removePrefix("@unheard:")
                        id.startsWith("@notes:") -> "notes/" + id.removePrefix("@notes:")
                        else -> "chat/$id"
                    }) { popUpTo("chats"); launchSingleTop = true }
                }
                if (!ua.dvoie.chat.ui.AppLock.locked.value) { ua.dvoie.chat.ui.ShareDialog(nav); with(ua.dvoie.chat.ui.SavedHint) { Overlay() } }
                if (ua.dvoie.chat.ui.AppLock.locked.value) ua.dvoie.chat.ui.LockScreen()
                // угода користувача — при першому вході (і при новій версії угоди)
                if (!ua.dvoie.chat.ui.Agreement.ok()) ua.dvoie.chat.ui.AgreementScreen()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Іконку стилю міняємо, коли застосунок іде у фон — лаунчер не закриє його посеред вибору
        if (!isChangingConfigurations && reallyLeft()) ua.dvoie.chat.ui.AppIcon.sync(this)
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
        i?.getStringExtra("jump")?.let { ua.dvoie.chat.ui.ChatJump.pending = it }
        i?.getStringExtra("play")?.let { ua.dvoie.chat.media.PlaySoon.fromNotification(it, i.getBooleanExtra("ask", false)) }
        i?.getStringExtra("chatId")?.let { id ->
            pendingChat.value = id
            // «Приєднатися» в сповіщенні рації — лише якщо справді кликали
            if (i.getBooleanExtra("radio", false) && id in ua.dvoie.chat.call.Radio.invites) ua.dvoie.chat.call.Radio.joinAsked = id
        }
        if (i?.getBooleanExtra("listen", false) == true) ua.dvoie.chat.media.ListenQueue.asked = true
        i?.getStringExtra("unheard")?.let { pendingChat.value = if (it == "*") "@unheard" else "@unheard:$it" }
        if (i?.getBooleanExtra("notes", false) == true) pendingChat.value = i.getStringExtra("notesChat")?.let { "@notes:$it" } ?: "@notes"
        ua.dvoie.chat.ui.Shortcuts.parse(i)?.let { pendingShare.value = it }
    }
}
