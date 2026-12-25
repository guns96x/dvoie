package ua.dvoie.chat.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.gms.auth.api.identity.GetSignInIntentRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ua.dvoie.chat.data.Repo

/**
 * Токен Google для входу — трьома шляхами, бо на частині телефонів перший не працює:
 *  1) Credential Manager (системна шторка вибору акаунта);
 *  2) вікно «Вхід через Google» від Сервісів Google Play;
 *  3) старий GoogleSignIn — теж вікно Сервісів Google Play.
 * Xiaomi з Android 17 (22.12.2026, 17T Pro): система не відкриває шторку й не відповідає взагалі — без помилки.
 * Тому стежимо, чи шторка з'явилась (наше вікно втратило фокус); ні — скасовуємо й переходимо до наступного шляху.
 * «Людина закрила вікно» й «вікно закрилось саме» система часто не розрізняє, тож після будь-якої невдачі
 * наступний дотик починає з наступного шляху ([nextPath]), а не ходить по колу тим самим.
 */
class GoogleLogin(
    private val activity: Activity,
    private val clientId: String,
    private val openSender: suspend (IntentSenderRequest) -> ActivityResult,
    private val openIntent: suspend (Intent) -> ActivityResult,
) {
    sealed interface Step {
        data class Token(val value: String) : Step
        /** Людина сама закрила вікно. */
        data object Cancelled : Step
        /** Шлях не спрацював — пробуємо наступний. */
        data class Failed(val why: Throwable) : Step
    }

    /** Наш власний опис невдачі (без чужих даних) — його можна в журнал дослівно. */
    internal class Miss(what: String) : Exception(what)

    /** З якого шляху почати наступного разу. */
    var nextPath = 0
        private set

    suspend fun token(start: Int = 0): Step {
        val paths = buildList<Pair<String, suspend () -> Step>> {
            if (!systemSheetBroken(Build.MANUFACTURER, Build.VERSION.SDK_INT)) add("sheet" to ::systemSheet)
            add("play" to ::playWindow)
            add("legacy" to ::legacyWindow)
        }
        val (step, next) = walk(paths, start) { name, s ->
            val why = if (s is Step.Failed) s.why else null
            ua.dvoie.chat.data.Log.w("DvoieLogin", "шлях входу $name: ${why ?: "закрито"}", why)
            keep(activity, "$name: ${why?.let(::brief) ?: "закрито"}")
        }
        nextPath = next
        return step
    }

    private suspend fun systemSheet(): Step = coroutineScope {
        val option = GetGoogleIdOption.Builder().setFilterByAuthorizedAccounts(false).setServerClientId(clientId).setAutoSelectEnabled(false).build()
        val req = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val job = async {
            try {
                if (simulateHang) kotlinx.coroutines.awaitCancellation()
                Result.success(CredentialManager.create(activity).getCredential(activity, req))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        }
        val watch = SheetWatch(SystemClock.elapsedRealtime())
        while (!job.isCompleted) {
            delay(200)
            if (watch.hung(SystemClock.elapsedRealtime(), activity.window.decorView.hasWindowFocus())) {
                job.cancel()
                return@coroutineScope Step.Failed(Miss("credential manager: немає відповіді, шторка ${if (watch.shown) "була" else "не з'явилась"}"))
            }
        }
        job.await().fold({ parse(it) }, { e ->
            // «Account reauth failed» приходить під виглядом скасування, але це збій
            if (e is GetCredentialCancellationException && watch.shown && e.message?.contains("reauth", true) != true) Step.Cancelled else Step.Failed(e)
        })
    }

    private fun parse(res: GetCredentialResponse): Step {
        val cred = res.credential
        return if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
            Step.Token(GoogleIdTokenCredential.createFrom(cred.data).idToken)
        else Step.Failed(Miss("credential type"))
    }

    /** Вікно Сервісів Google теж може не з'явитись і не відповісти. null — чекати нічого. З'явилось — чекаємо без межі: там додають акаунт і вводять пароль. */
    private suspend fun watched(open: suspend () -> ActivityResult): ActivityResult? = coroutineScope {
        val job = async { open() }
        val watch = SheetWatch(SystemClock.elapsedRealtime(), Long.MAX_VALUE)
        while (!job.isCompleted) {
            delay(200)
            if (watch.hung(SystemClock.elapsedRealtime(), activity.window.decorView.hasWindowFocus())) { job.cancel(); return@coroutineScope null }
        }
        job.await()
    }

    private suspend fun playWindow(): Step {
        val client = Identity.getSignInClient(activity)
        val pending = withTimeoutOrNull(10_000) {
            client.getSignInIntent(GetSignInIntentRequest.builder().setServerClientId(clientId).build()).await()
        } ?: return Step.Failed(Miss("play services: немає відповіді"))
        val t = SystemClock.elapsedRealtime()
        val res = watched { openSender(IntentSenderRequest.Builder(pending.intentSender).build()) } ?: return Step.Failed(Miss("play window: never shown"))
        if (res.resultCode != Activity.RESULT_OK) {
            // причина лежить у даних і за RESULT_CANCELED; без даних — просто закрилось
            val e = res.data?.let { d -> runCatching { client.getSignInCredentialFromIntent(d) }.exceptionOrNull() as? ApiException }
            return if (byHuman(e?.statusCode, SystemClock.elapsedRealtime() - t)) Step.Cancelled
                else Step.Failed(e ?: Miss("play window: closed at once"))
        }
        val token = client.getSignInCredentialFromIntent(res.data).googleIdToken
        return if (token != null) Step.Token(token) else Step.Failed(Miss("play window: no token"))
    }

    @Suppress("DEPRECATION")
    private suspend fun legacyWindow(): Step {
        val opts = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestIdToken(clientId).requestEmail().build()
        val t = SystemClock.elapsedRealtime()
        val res = watched { openIntent(GoogleSignIn.getClient(activity, opts).signInIntent) } ?: return Step.Failed(Miss("legacy: не з'явилось"))
        // тут код помилки лежить у даних навіть за RESULT_CANCELED: 12501 — закрила людина
        val token = try {
            GoogleSignIn.getSignedInAccountFromIntent(res.data).await().idToken
        } catch (e: ApiException) {
            return if (byHuman(e.statusCode, SystemClock.elapsedRealtime() - t)) Step.Cancelled else Step.Failed(e)
        }
        return if (token != null) Step.Token(token) else Step.Failed(Miss("legacy: no token"))
    }

    /**
     * Чи відповість ще системна шторка: з'явилась — чекаємо, поки людина обирає, не з'явилась чи зникла без відповіді — ні.
     * Межа є і тут ([SHEET_MAX]): фокус могло забрати прозоре вікно, яке нічого не показує.
     */
    class SheetWatch(private val start: Long, private val max: Long = SHEET_MAX) {
        var shown = false
            private set
        private var focusSince = start
        private var shownAt = 0L

        fun hung(now: Long, ourWindowFocused: Boolean): Boolean {
            if (!ourWindowFocused) {
                if (!shown) { shown = true; shownAt = now }
                focusSince = now
                return now - shownAt > max
            }
            return now - focusSince > if (shown) AFTER_CLOSE else NO_SHEET
        }
    }

    companion object {
        const val NO_SHEET = 6_000L
        const val AFTER_CLOSE = 4_000L
        const val SHEET_MAX = 180_000L
        private const val BLINK = 1_200L
        private const val SP = "login"

        /**
         * Чи схоже, що вікно закрила людина. Миттєве закриття (< 1,2 с) — збій; код помилки, крім «скасовано»
         * (16 — Identity, 12501 — GoogleSignIn), — теж збій, скільки б вікно не було відкрите.
         */
        internal fun byHuman(code: Int?, openMs: Long) = openMs > BLINK && (code == null || code == 16 || code == 12501)

        /** Пройти шляхи по колу від [start] до першої відповіді. Повертає її й те, з якого шляху почати наступного разу. */
        internal suspend fun walk(paths: List<Pair<String, suspend () -> Step>>, start: Int, miss: (String, Step) -> Unit): Pair<Step, Int> {
            var last: Step = Step.Failed(Miss("no path"))
            for (i in paths.indices) {
                val at = (start + i).mod(paths.size)
                last = try { paths[at].second() } catch (e: CancellationException) { throw e } catch (e: Exception) { Step.Failed(e) }
                if (last is Step.Token) return last to at
                miss(paths[at].first, last)
                if (last is Step.Cancelled) return last to (at + 1) % paths.size
            }
            return last to (start + 1).mod(paths.size)
        }

        /** Екран перестворили (поворот), поки людина обирала акаунт: чекати вже нікому, але токен у відповіді є. */
        @Suppress("DEPRECATION")
        fun tokenFrom(a: Activity, data: Intent?): String? = data?.let { d ->
            runCatching { Identity.getSignInClient(a).getSignInCredentialFromIntent(d).googleIdToken }.getOrNull()
                ?: runCatching { GoogleSignIn.getSignedInAccountFromIntent(d).getResult(ApiException::class.java)?.idToken }.getOrNull()
        }

        /** Немає інтернету — так і скажемо, а не «7:». */
        fun offline(e: Throwable) = e is ApiException && e.statusCode == com.google.android.gms.common.api.CommonStatusCodes.NETWORK_ERROR

        /** Лише клас і код — без тексту: у ньому може бути пошта. */
        internal fun brief(e: Throwable) = when (e) {
            is ApiException -> "ApiException ${e.statusCode}"
            is Miss -> e.message!!
            else -> e.javaClass.simpleName
        }

        // До входу надіслати нікуди (сервер приймає діагностику лише з токеном), тож пам'ятаємо невдачі на телефоні
        private fun keep(ctx: android.content.Context, what: String) {
            val sp = ctx.getSharedPreferences(SP, android.content.Context.MODE_PRIVATE)
            val old = sp.getString("miss", null)?.split('\n').orEmpty()
            sp.edit().putString("miss", (old + what).takeLast(8).joinToString("\n")).apply()
        }

        /** Увійшли: усі попередні невдачі — і з минулих запусків — одним записом у журнал. */
        fun report(ctx: android.content.Context) {
            val sp = ctx.getSharedPreferences(SP, android.content.Context.MODE_PRIVATE)
            val all = sp.getString("miss", null) ?: return
            sp.edit().remove("miss").apply()
            Repo.logError("login-path", ua.dvoie.chat.data.Tech(all.replace("\n", " → ")))
        }

        /** Лише для перевірки (DebugDrawerActivity --ez loginhang true): система «не відповідає». */
        @Volatile var simulateHang = false

        /** Прошивки, де шторка відомо не відкривається: одразу запасний шлях, без шести секунд очікування. */
        fun systemSheetBroken(maker: String, sdk: Int): Boolean =
            sdk >= 37 && maker.lowercase() in setOf("xiaomi", "redmi", "poco")
    }
}
