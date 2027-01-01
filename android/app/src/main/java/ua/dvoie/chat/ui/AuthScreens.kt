package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
    var fails by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var tech by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }   // клас і код останньої невдачі — для листа розробнику
    val notIn = L("Не вдалося увійти. Натисніть ще раз — спробуємо іншим способом.")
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
        scope.launch { try { enter(t) } catch (e: CancellationException) { throw e } catch (e: Exception) { tech = GoogleLogin.brief(e); error = notIn } finally { busy = false } }
    }
    val bySender = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { got(it) }
    val byIntent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { got(it) }

    LaunchedEffect(Unit) { Frames.ready("_in"); ua.dvoie.chat.data.Metrics.first("signin") }
    fun signIn() {
        val activity = ctx.findActivity() ?: return
        busy = true; error = null
        val from = android.os.SystemClock.elapsedRealtime()
        /** Не вийшло: у статистику (піде після входу) і одразу — розробникові, бо ввійти людина може й не змогти. */
        fun missed(why: String) { fails++; ua.dvoie.chat.data.Metrics.tally("login_fail"); ua.dvoie.chat.data.Diag.trouble(why, fails) }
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
                        else { tech = GoogleLogin.brief(step.why); notIn }
                }
                when (step) {
                    is GoogleLogin.Step.Token -> ua.dvoie.chat.data.Metrics.time("login", android.os.SystemClock.elapsedRealtime() - from)
                    GoogleLogin.Step.Cancelled -> missed("cancelled")
                    is GoogleLogin.Step.Failed -> missed(GoogleLogin.brief(step.why))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tech = GoogleLogin.brief(e); error = notIn; missed(tech)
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
            val from = ua.dvoie.chat.data.Invite.asked.value
            Text(
                if (from != null) L("Вас запрошує @{0}.\nУвійдіть — і чат відкриється.", from) else L("Приватний месенджер для близьких.\nУсі дані шифруються на вашому телефоні."),
                color = Color.White.copy(alpha = if (from != null) 1f else 0.85f), textAlign = TextAlign.Center, fontSize = if (from != null) 18.sp else 16.sp, lineHeight = 24.sp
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
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = Rd.s,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F)),
            ) {
                if (busy) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp); Text(if (choosing) L("Виберіть акаунт Google") else L("Входимо…"), fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp)) }
                else Text(L("Увійти через Google"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
            // хто не може ввійти, той не може й поскаржитись із застосунку: після двох невдач — лист розробнику
            if (fails >= 2 && !busy) Text(L("Не виходить увійти? Напишіть розробнику"), color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 10.dp).clip(Rd.s).clickable { writeToDeveloper(ctx, L("Не вдається увійти в Dvoie"), tech) }.padding(horizontal = 14.dp, vertical = 12.dp))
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
            Repo.offerRestore(runCatching { Repo.dao.countAll() }.getOrDefault(1) == 0)
            Repo.profileReady = true
            Repo.startSync()
            nav.navigate("chats") { popUpTo(0) }
        } else { Repo.offerRestore(false); nav.navigate("setup") { popUpTo(0) } }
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
    // null — людина ще не чіпала поле: лише тоді його можна заповнити самим. Раніше профіль, що дочитався пізніше, стирав уже набране; поворот — теж
    var typedName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var typedNick by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<Repo.Profile?>(null) }
    var hint by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }   // нікнейм, який пропонуємо
    val name = typedName ?: saved?.name?.ifEmpty { null } ?: user?.displayName ?: ""
    val username = typedNick ?: saved?.username?.ifEmpty { null } ?: hint
    var free by remember { mutableStateOf<Boolean?>(null) }; var asking by remember { mutableStateOf(false) }     // вільний / зайнятий / не знаємо; саме питаємо
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        saved = runCatching { Repo.myProfile() }.getOrNull()
        // Новачкові нікнейм вигадувати не треба: з імені, латиницею й одразу вільний
        if (saved?.username.isNullOrEmpty() && hint.isEmpty()) hint = Nick.suggest(name) { Repo.nickFree(it) }
    }
    LaunchedEffect(username) {
        free = null
        asking = false
        if (username.length < 3 || username == saved?.username) return@LaunchedEffect
        kotlinx.coroutines.delay(450)
        asking = true
        free = Repo.nickFree(username); asking = false
    }

    fun save() {
        if (busy || free == false) return   // «Готово» на клавіатурі — ті самі умови, що й кнопка
        busy = true; error = null
        scope.launch {
            // раз почали — до кінця: поворот посеред збереження лишав зайнятий нікнейм без профілю
            val e = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { Repo.saveProfile(name, username) }
            busy = false
            if (e == null) { ua.dvoie.chat.data.Metrics.first("profile"); onDone() } else { ua.dvoie.chat.data.Metrics.tally("profile_fail"); error = e }
        }
    }

    // Гортається: на малому екрані, з великим шрифтом чи з клавіатурою «Продовжити» інакше не видно, і почати неможливо
    Column(
        Modifier.fillMaxSize().auroraStatic(LocalChat.current).systemBarsPadding().imePadding()
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // заголовок і поля — першими: з великим шрифтом до поля з іменем доводилось гортати, а на початку стояв «?»
        Spacer(Modifier.height(8.dp))
        val meP by Repo.me.collectAsState()
        Text(if (first) L("Ваш профіль") else L("Редагувати профіль"), fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
        Avatar(name, meP?.photo, user?.uid ?: "", 72.dp)
        Text(
            L("За нікнеймом вас зможуть знайти. Пошук також працює за поштою Google."),
            color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center
        )
        OutlinedTextField(name, { typedName = it.take(60) }, label = { Text(L("Ім'я")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next))
        // Одна кирилична літера стає двома латинськими — курсор ставимо самі: інакше він лишався між ними, і «Саша», набране по літері, ставало «Sasah» (24.12.2026)
        var nickField by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue()) }
        OutlinedTextField(
            if (nickField.text == username) nickField else androidx.compose.ui.text.input.TextFieldValue(username, androidx.compose.ui.text.TextRange(username.length)),
            { v -> nickField = Nick.typed(v); if (nickField.text != username) typedNick = nickField.text },
            label = { Text(L("Нікнейм")) }, prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth(), isError = free == false,
            supportingText = { Text(when {
                username.isNotEmpty() && username.length < 3 -> L("Щонайменше 3 символи")
                free == false -> L("Цей нікнейм уже зайнятий")
                free == true -> L("Вільний")
                asking -> L("Перевіряю нікнейм…")
                else -> L("Латиниця, цифри або _")
            }) },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() })
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(L("Фото можна поставити в налаштуваннях"), color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        Button(
            onClick = { save() },
            enabled = !busy && free != false,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            shape = Rd.l,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text(if (first) L("Продовжити") else L("Зберегти"), fontSize = 16.sp)
        }
    }
}

/** Нікнейм — лише латиниця, цифри й «_»: так його перевіряє сервер. Кирилицю перекладаємо на льоту, а не відмовляємо після «Продовжити». */
internal object Nick {
    private val cyr = ("а:a б:b в:v г:h ґ:g д:d е:e є:ye ж:zh з:z и:y і:i ї:yi й:y к:k л:l м:m н:n о:o п:p р:r с:s т:t у:u ф:f х:kh ц:ts ч:ch ш:sh щ:shch ь: ю:yu я:ya " +
        "ы:y э:e ё:yo ъ: ў:u ł:l ø:o đ:d ß:ss æ:ae œ:oe ı:i").split(' ').associate { it[0] to it.drop(2) }

    fun clean(s: String): String = buildString {
        for (ch in s.trimStart()) {
            val low = ch.lowercaseChar(); val t = cyr[low]
            when {
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' -> append(ch)
                t != null -> append(if (ch != low) t.replaceFirstChar { it.uppercase() } else t)
                ch == ' ' || ch == '-' || ch == '.' -> append('_')
                else -> java.text.Normalizer.normalize(ch.toString(), java.text.Normalizer.Form.NFD).filter { it in 'a'..'z' || it in 'A'..'Z' }.let { append(it) }   // ł, é, ü — без значка
            }
        }
    }.take(24)

    /** Набране в полі: латиницею, а курсор — там само, де він був серед набраного. */
    fun typed(v: androidx.compose.ui.text.input.TextFieldValue): androidx.compose.ui.text.input.TextFieldValue {
        val t = clean(v.text); if (t == v.text) return v
        return androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(clean(v.text.take(v.selection.end)).length.coerceAtMost(t.length)))
    }

    /** Нікнейм з імені: «Оксана Коваль» → oksana_koval; зайнятий — з двома цифрами. Порожнє — імені замало. */
    suspend fun suggest(name: String, free: suspend (String) -> Boolean?): String {
        val base = clean(name.trim().split(Regex("\\s+")).take(2).joinToString("_")).lowercase().trim('_').replace(Regex("_+"), "_")
        if (base.length < 3) return ""
        for (c in listOf(base) + List(4) { base.take(21).trim('_') + "_" + (10..99).random() }) if (free(c) != false) return c
        return ""
    }
}

/** Справжня Activity під обгорткою контексту (мова, тема) — `ctx as Activity` падав би з ClassCastException. */
internal tailrec fun android.content.Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
