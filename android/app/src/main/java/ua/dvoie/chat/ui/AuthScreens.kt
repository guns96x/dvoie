package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.navigation.NavController
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import ua.dvoie.chat.R
import ua.dvoie.chat.data.Repo

@Composable
fun SignInScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val c = LocalChat.current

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
            error?.let { Text(it, color = Color(0xFFFFD2D2), textAlign = TextAlign.Center); Spacer(Modifier.height(12.dp)) }
            Button(
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val option = GetGoogleIdOption.Builder()
                                .setFilterByAuthorizedAccounts(false)
                                .setServerClientId(ctx.getString(R.string.default_web_client_id))
                                .setAutoSelectEnabled(false)
                                .build()
                            val req = GetCredentialRequest.Builder().addCredentialOption(option).build()
                            val res = CredentialManager.create(ctx).getCredential(ctx.findActivity() ?: ctx, req)
                            val cred = res.credential
                            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                val g = GoogleIdTokenCredential.createFrom(cred.data)
                                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(g.idToken, null)).await()
                                onDone()
                            } else error = L("Непідтримуваний тип входу")
                        } catch (e: GetCredentialCancellationException) {
                        } catch (e: Exception) {
                            error = L("Не вдалося увійти: {0}", e.message)
                        } finally {
                            busy = false
                        }
                    }
                },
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
    LaunchedEffect(Unit) {
        val p = runCatching { Repo.myProfile() }.getOrNull()
        // runCatching ковтає й скасування: екран уже пішов (перестворення, інший перехід) — не навігуємо з «мертвої»
        // корутини, інакше Navigation падає «State must be at least CREATED» (ревю 07.12, OnePlus 8 Pro)
        ensureActive()
        if (p != null && p.username.isNotEmpty()) {
            Repo.comeBack(p)
            Repo.profileReady = true
            Repo.startSync()
            nav.navigate("chats") { popUpTo(0) }
        } else nav.navigate("setup") { popUpTo(0) }
    }
    Box(Modifier.fillMaxSize().nightBackdrop(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White)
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

    Column(
        Modifier.fillMaxSize().auroraStatic(LocalChat.current).systemBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        val meP by Repo.me.collectAsState()
        Avatar(name.ifEmpty { "?" }, meP?.photo, user?.uid ?: "", 96.dp)
        Text(L("Фото можна поставити в налаштуваннях"), color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp)
        Text(if (first) L("Ваш профіль") else L("Редагувати профіль"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            L("За нікнеймом вас зможуть знайти. Пошук також працює за поштою Google."),
            color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center
        )
        OutlinedTextField(name, { name = it }, label = { Text(L("Ім'я")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            username, { username = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(24) },
            label = { Text(L("Нікнейм")) }, prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.weight(1f))
        Button(
            onClick = {
                busy = true; error = null
                scope.launch {
                    val e = Repo.saveProfile(name, username)
                    busy = false
                    if (e == null) onDone() else error = e
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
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
