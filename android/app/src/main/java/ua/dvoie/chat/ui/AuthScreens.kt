package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Repo

@Composable
fun SignInScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var nextPath by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }   // після невдачі — іншим шляхом
    var choosing by remember { mutableStateOf(false) }   // чекаємо на вікно Google
    var unseen by remember { mutableStateOf(false) }     // …і вже довго: можливо, воно невидиме
    LaunchedEffect(choosing) { unseen = false; if (choosing) { kotlinx.coroutines.delay(15_000); unseen = true } }
    val c = LocalChat.current

    // Вікна Сервісів Google Play (запасні шляхи входу, GoogleLogin): відповідь приходить сюди
    val waiting = remember { arrayOfNulls<CompletableDeferred<ActivityResult>>(1) }
    suspend fun enter(token: String) {
        val ok = withTimeoutOrNull(30_000) { Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await() }
        if (ok == null) error = L("Сервер не відповідає. Перевірте інтернет і спробуйте ще раз.")
        else { GoogleLogin.report(ctx); onDone() }
    }
    fun got(r: ActivityResult) {
        val w = waiting[0]
        if (w != null) { w.complete(r); return }
        val t = ctx.findActivity()?.let { GoogleLogin.tokenFrom(it, r.data) } ?: return
        busy = true
        scope.launch { try { enter(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = L("Не вдалося увійти: {0}", e.message) } finally { busy = false } }
    }
    val bySender = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { got(it) }
    val byIntent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { got(it) }

    fun signIn() {
        val activity = ctx.findActivity() ?: return
        busy = true; error = null
        scope.launch {
            try {
                val login = GoogleLogin(activity, ctx.getString(R.string.default_web_client_id),
                    openSender = { q -> CompletableDeferred<ActivityResult>().also { waiting[0] = it; bySender.launch(q) }.await() },
                    openIntent = { q -> CompletableDeferred<ActivityResult>().also { waiting[0] = it; byIntent.launch(q) }.await() })
                choosing = true
                val step = try { login.token(nextPath) } finally { choosing = false }
                nextPath = login.nextPath
                when (step) {
                    is GoogleLogin.Step.Token -> enter(step.value)
                    GoogleLogin.Step.Cancelled -> error = L("Вхід не завершено. Натисніть ще раз — спробуємо іншим способом.")
                    is GoogleLogin.Step.Failed -> error =
                        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) != ConnectionResult.SUCCESS)
                            L("Для входу потрібні Сервіси Google Play. Оновіть або ввімкніть їх і спробуйте ще раз.")
                        else if (GoogleLogin.offline(step.why)) L("Сервер не відповідає. Перевірте інтернет і спробуйте ще раз.")
                        else L("Не вдалося увійти: {0}", step.why.message)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = L("Не вдалося увійти: {0}", e.message)
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().nightBackdrop().systemBarsPadding().padding(32.dp)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(120.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.logo_shield), null, Modifier.size(150.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text("Dvoie", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                L("Приватний месенджер для близьких.\nУсі дані шифруються на вашому телефоні."),
                color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center
            )
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            // фокус має бути не в нас: інакше «Назад» закрив би сам застосунок
            val away = !androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
            (error ?: if (unseen && away) L("Не бачите вікна Google? Натисніть «Назад» — і спробуємо іншим способом.") else null)
                ?.let { Text(it, color = Color(0xFFFFD2D2), textAlign = TextAlign.Center); Spacer(Modifier.height(12.dp)) }
            Button(
                onClick = { signIn() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = Rd.s,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F)),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Text(L("Увійти через Google"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun BootScreen(nav: NavController) {
    val c = LocalChat.current
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        val got = withTimeoutOrNull(20_000) { runCatching { Repo.myProfile() } } ?: Result.failure(IllegalStateException("profile: timeout"))
        // runCatching ковтає й скасування: екран уже пішов (перестворення, інший перехід) — не навігуємо з «мертвої»
        // корутини, інакше Navigation падає «State must be at least CREATED» (ревю 07.12, OnePlus 8 Pro)
        ensureActive()
        // Немає зв'язку — це не «немає профілю»: інакше людині з готовим профілем пропонували б створити новий
        if (got.isFailure) { Repo.logError("boot-profile", got.exceptionOrNull()!!); failed = true; return@LaunchedEffect }
        val p = got.getOrNull()
        if (p != null && p.username.isNotEmpty()) {
            Repo.comeBack(p)
            Repo.profileReady = true
            Repo.startSync()
            nav.navigate("chats") { popUpTo(0) }
        } else nav.navigate("setup") { popUpTo(0) }
    }
    Box(Modifier.fillMaxSize().nightBackdrop().padding(32.dp), contentAlignment = Alignment.Center) {
        if (!failed) CircularProgressIndicator(color = Color.White)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(L("Сервер не відповідає. Перевірте інтернет і спробуйте ще раз."), color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Button({ attempt++ }, shape = Rd.s, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F))) {
                Text(L("Повторити"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun SetupScreen(first: Boolean, onDone: () -> Unit) {
    val user = Firebase.auth.currentUser
    var name by remember { mutableStateOf(user?.displayName ?: "") }
    var username by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        runCatching { Repo.myProfile() }.getOrNull()?.let {
            if (it.name.isNotEmpty()) name = it.name
            username = it.username
        }
    }

    fun save() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            val e = Repo.saveProfile(name, username)
            busy = false
            if (e == null) onDone() else error = e
        }
    }

    // Гортається: на малому екрані, з великим шрифтом чи з клавіатурою «Продовжити» інакше не видно, і почати неможливо
    Column(
        Modifier.fillMaxSize().auroraStatic(LocalChat.current).systemBarsPadding().imePadding()
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        val meP by Repo.me.collectAsState()
        Avatar(name.ifEmpty { "?" }, meP?.photo, user?.uid ?: "", 96.dp)
        Text(L("Фото можна поставити в налаштуваннях"), color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        Text(if (first) L("Ваш профіль") else L("Редагувати профіль"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            L("За нікнеймом вас зможуть знайти. Пошук також працює за поштою Google."),
            color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center
        )
        OutlinedTextField(name, { name = it }, label = { Text(L("Ім'я")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next))
        OutlinedTextField(
            username, { username = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(24) },
            label = { Text(L("Нікнейм")) }, prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() })
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { save() },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = Rd.s,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
            else Text(if (first) L("Продовжити") else L("Зберегти"), fontSize = 16.sp)
        }
    }
}

/** Справжня Activity під обгорткою контексту (мова, тема) — `ctx as Activity` падав би з ClassCastException. */
private tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
