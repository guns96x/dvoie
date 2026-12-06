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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import ua.dvoie.chat.data.Repo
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
        val pendingUpdate = mutableStateOf(false)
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

        val start = when {
            Firebase.auth.currentUser == null -> "signin"
            Repo.profileReady -> "chats"
            else -> "boot"
        }
        setContent {
            DvoieTheme {
                androidx.compose.runtime.LaunchedEffect(ua.dvoie.chat.ui.Skins.current.value) { ua.dvoie.chat.ui.Splash.apply(this@MainActivity) }
                androidx.compose.runtime.LaunchedEffect(ua.dvoie.chat.ui.AppLock.enabled.value, ua.dvoie.chat.ui.AppLock.noScreenshots.value) { ua.dvoie.chat.ui.AppLock.applyWindow(this@MainActivity) }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                val nav = rememberNavController()
                // Короткі надійні переходи (без «прогнозованого» жесту назад, який інколи застрягав посередині
                // й лишав фіолетовий фон чату над списком; зсув на зворотному переході сіпався).
                NavHost(nav, startDestination = start,
                    // «Під пальцем»: керування другорядних екранів — у пульті внизу, екран над ним
                    modifier = androidx.compose.ui.Modifier.padding(bottom = ua.dvoie.chat.ui.ThumbDock.pad.value),
                    enterTransition = { ua.dvoie.chat.ui.NavFx.enter },
                    exitTransition = { ua.dvoie.chat.ui.NavFx.exit },
                    popEnterTransition = { ua.dvoie.chat.ui.NavFx.popEnter },
                    popExitTransition = { ua.dvoie.chat.ui.NavFx.popExit },
                ) {
                    composable("signin") {
                        SignInScreen { nav.navigate("boot") { popUpTo(0) } }
                    }
                    composable("boot") { BootScreen(nav) }
                    composable("setup") {
                        SetupScreen(first = true) { nav.navigate("chats") { popUpTo(0) } }
                    }
                    composable("chats") { ChatListScreen(nav) }
                    composable("search") { SearchScreen(nav) }
                    composable("settings") { SettingsScreen(nav) }
                    composable("settings/{sec}") { SettingsScreen(nav, it.arguments?.getString("sec")) }
                    composable("chat/{id}") { ChatScreen(nav, it.arguments!!.getString("id")!!) }
                    composable("newgroup") { ua.dvoie.chat.ui.NewGroupScreen(nav) }
                    composable("group/{id}") { ua.dvoie.chat.ui.GroupInfoScreen(nav, it.arguments!!.getString("id")!!) }
                    composable("peer/{id}") { PeerScreen(nav, it.arguments!!.getString("id")!!) }
                    composable("view/{id}") { MediaViewer(nav, it.arguments!!.getString("id")!!) }
                    composable("security") { ua.dvoie.chat.ui.SecurityScreen(nav) }
                    composable("notes") { ua.dvoie.chat.ui.NotesScreen(nav) }
                    composable("appearance") { ua.dvoie.chat.ui.AppearanceScreen(nav) }
                    composable("seal") { ua.dvoie.chat.ui.SealScreen(nav) }
                    composable("wishes") { ua.dvoie.chat.ui.WishesScreen(nav) }
                    composable("map/{id}") { ua.dvoie.chat.geo.MapScreen(nav, it.arguments!!.getString("id")!!) }
                }
                ua.dvoie.chat.ui.ThumbDockBar(androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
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
                    nav.navigate(if (id == "@notes") "notes" else "chat/$id") { popUpTo("chats"); launchSingleTop = true }
                }
                if (!ua.dvoie.chat.ui.AppLock.locked.value) ua.dvoie.chat.ui.ShareDialog(nav)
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
        if (!isChangingConfigurations) ua.dvoie.chat.ui.AppIcon.sync(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        i?.getStringExtra("jump")?.let { ua.dvoie.chat.ui.AiJump.pending = it }
        i?.getStringExtra("chatId")?.let { pendingChat.value = it }
        if (i?.getBooleanExtra("notes", false) == true) pendingChat.value = "@notes"
        if (i?.getBooleanExtra("update", false) == true) pendingUpdate.value = true
        ua.dvoie.chat.ui.Shortcuts.parse(i)?.let { pendingShare.value = it }
    }
}
