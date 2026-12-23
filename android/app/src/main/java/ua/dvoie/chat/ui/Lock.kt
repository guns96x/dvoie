package ua.dvoie.chat.ui

import ua.dvoie.chat.L

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ua.dvoie.chat.crypto.Crypto
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.roundToInt

/** Код-пароль застосунку: PIN (PBKDF2), відбиток пальця/обличчя, автоблокування, захист від скріншотів. */
object AppLock {
    private lateinit var sp: android.content.SharedPreferences
    val locked = mutableStateOf(false)
    val enabled = mutableStateOf(false)
    val biometric = mutableStateOf(true)
    val timeoutMin = mutableIntStateOf(1)       // 0 — одразу, 1, 5, 60 хв
    val noScreenshots = mutableStateOf(false)
    /** Задано PIN під примусом: введений замість справжнього — тихо стирає переписку й відкриває «порожній» застосунок. */
    val duress = mutableStateOf(false)
    /** Задано код стирання: введений замість основного — стирає з телефона все, застосунок як щойно встановлений. */
    val wipe = mutableStateOf(false)
    private var lastBg = 0L
    /**
     * Невдалі спроби зберігаються: інакше досить «змахнути» застосунок — і лічильник починався б з нуля (4 цифри = 10 000 варіантів).
     * Пауза росте: 5 спроб — 30 с, 10 — 5 хв, 15 — 30 хв, далі по годині. Рахуємо від увімкнення телефона, тож зміна годинника не допоможе.
     */
    private var failed: Int
        get() = sp.getInt("fails", 0)
        set(v) { if (v != sp.getInt("fails", 0)) sp.edit().putInt("fails", v).commit() }
    private val waitGen = mutableIntStateOf(0)

    fun waitLeftMs(): Long {
        waitGen.intValue
        val wait = sp.getLong("failWait", 0L)
        if (wait == 0L) return 0L
        val at = sp.getLong("failAt", 0L); val now = android.os.SystemClock.elapsedRealtime()
        // телефон перезавантажили — відлік від увімкнення
        return (if (now >= at) wait - (now - at) else wait - now).coerceAtLeast(0L)
    }
    internal fun pauseFor(fails: Int): Long = if (fails % 5 != 0 || fails == 0) 0L else when (fails / 5) { 1 -> 30_000L; 2 -> 300_000L; 3 -> 1_800_000L; else -> 3_600_000L }
    private fun onFail() {
        val n = failed + 1
        val p = pauseFor(n)
        sp.edit().putInt("fails", n).putLong("failWait", p).putLong("failAt", android.os.SystemClock.elapsedRealtime()).commit()
        waitGen.intValue++
    }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("lock", Context.MODE_PRIVATE)
        enabled.value = sp.getString("hash", null) != null
        biometric.value = sp.getBoolean("bio", true)
        timeoutMin.intValue = sp.getInt("timeout", 1)
        noScreenshots.value = sp.getBoolean("noshot", false)
        duress.value = sp.getString("dhash", null) != null
        wipe.value = sp.getString("whash", null) != null
        locked.value = enabled.value
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return Crypto.b64e(f.generateSecret(PBEKeySpec(pin.toCharArray(), salt, 40_000, 256)).encoded)
    }

    fun setPin(pin: String) {
        val salt = Crypto.random(16)
        sp.edit().putString("salt", Crypto.b64e(salt)).putString("hash", hash(pin, salt)).apply()
        enabled.value = true
    }

    fun setDuress(pin: String) {
        val salt = Crypto.random(16)
        sp.edit().putString("dsalt", Crypto.b64e(salt)).putString("dhash", hash(pin, salt)).apply()
        duress.value = true
    }

    fun clearDuress() { sp.edit().remove("dhash").remove("dsalt").apply(); duress.value = false }

    fun setWipe(pin: String) {
        val salt = Crypto.random(16)
        sp.edit().putString("wsalt", Crypto.b64e(salt)).putString("whash", hash(pin, salt)).apply()
        wipe.value = true
    }

    fun clearWipe() { sp.edit().remove("whash").remove("wsalt").apply(); wipe.value = false }

    /** Новий основний код не може збігатися з кодом під примусом чи кодом стирання. */
    fun isOtherCode(pin: String) = isDuress(pin) || isWipe(pin)

    /** Чи збігається з одним із уже заданих кодів (усі три мають бути різні). */
    fun isTaken(pin: String) = isMainPin(pin) || isDuress(pin) || isWipe(pin)

    private fun isWipe(pin: String): Boolean {
        val salt = Crypto.b64d(sp.getString("wsalt", null) ?: return false)
        return hash(pin, salt) == sp.getString("whash", null)
    }

    /** Основний код на момент входу в «порожній» режим: лише він повертає переписку (новий код, заданий там, — ні). */
    private fun isRestorePin(pin: String): Boolean {
        val salt = Crypto.b64d(sp.getString("rsalt", null) ?: sp.getString("salt", null) ?: return false)
        return hash(pin, salt) == (sp.getString("rhash", null) ?: sp.getString("hash", null))
    }

    /** Чи це той самий код, що й основний (PIN під примусом не може його повторювати). */
    fun isMainPin(pin: String): Boolean {
        val salt = Crypto.b64d(sp.getString("salt", null) ?: return false)
        return hash(pin, salt) == sp.getString("hash", null)
    }

    internal fun isDuress(pin: String): Boolean {
        val salt = Crypto.b64d(sp.getString("dsalt", null) ?: return false)
        return hash(pin, salt) == sp.getString("dhash", null)
    }

    /** Перевірити код. Викликається не з головного потоку (PBKDF2 і стирання займають час). */
    fun check(pin: String): Boolean {
        if (waitLeftMs() > 0) return false
        if (isWipe(pin)) {
            // Код стирання: стерти на телефоні все (переписку, контакти, ключі, вхід) — застосунок перезапускається як щойно встановлений
            ua.dvoie.chat.data.Repo.factoryReset()
        }
        if (isDuress(pin)) {
            // Тихо відкриваємо «порожній» застосунок; основний код потім усе поверне
            if (!ua.dvoie.chat.data.Repo.inDecoy)
                sp.edit().putString("rsalt", sp.getString("salt", null)).putString("rhash", sp.getString("hash", null)).commit()
            if (runCatching { ua.dvoie.chat.data.Repo.enterDecoy() }.isFailure) return false
            failed = 0; locked.value = false
            return true
        }
        if (ua.dvoie.chat.data.Repo.inDecoy && isRestorePin(pin)) {
            if (runCatching { ua.dvoie.chat.data.Repo.leaveDecoy() }.isFailure) return false
            sp.edit().remove("rsalt").remove("rhash").apply()
            failed = 0; locked.value = false
            return true
        }
        val salt = Crypto.b64d(sp.getString("salt", null) ?: return false)
        val ok = hash(pin, salt) == sp.getString("hash", null)
        if (ok) { failed = 0; locked.value = false } else onFail()
        return ok
    }

    fun unlock() { failed = 0; locked.value = false }

    fun disable() {
        sp.edit().remove("hash").remove("salt").remove("dhash").remove("dsalt").remove("whash").remove("wsalt").apply()
        duress.value = false; wipe.value = false
        enabled.value = false; locked.value = false
    }

    fun setBio(v: Boolean) { biometric.value = v; sp.edit().putBoolean("bio", v).apply() }
    fun setTimeout(v: Int) { timeoutMin.intValue = v; sp.edit().putInt("timeout", v).apply() }
    fun setNoScreenshots(v: Boolean) { noScreenshots.value = v; sp.edit().putBoolean("noshot", v).apply() }

    // Монотонний годинник: переведений назад системний час не продовжує «відімкнений» стан
    fun onBackground() {
        lastBg = android.os.SystemClock.elapsedRealtime()
        // «Одразу» — замикаємо вже при згортанні: при поверненні на мить не видно переписки до екрана коду
        if (enabled.value && timeoutMin.intValue == 0) locked.value = true
    }
    fun onForeground() {
        if (enabled.value && lastBg > 0 && android.os.SystemClock.elapsedRealtime() - lastBg >= timeoutMin.intValue * 60_000L) locked.value = true
    }

    fun bioAvailable(ctx: Context) = BiometricManager.from(ctx)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    fun promptBio(activity: FragmentActivity, onOk: () -> Unit) {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Dvoie").setSubtitle(L("Розблокуйте, щоб відкрити чати"))
                .setNegativeButtonText(L("Ввести код")).setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()
        )
    }

    /** Захист вікна: без скріншотів (за бажанням) і без прев'ю в «Недавніх», якщо стоїть код. */
    fun applyWindow(activity: Activity) {
        if (noScreenshots.value) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) activity.setRecentsScreenshotEnabled(!enabled.value)
        else if (enabled.value && !noScreenshots.value) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/** Екран блокування: 4 крапки, цифрова клавіатура, відбиток пальця, тремтіння «ні-ні-ні» на помилку. */
@Composable
fun LockScreen() {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val activity = ctx as? FragmentActivity
    val canBio = AppLock.biometric.value && AppLock.bioAvailable(ctx) && activity != null
    LaunchedEffect(Unit) { if (canBio) AppLock.promptBio(activity!!) { Haptic.confirm(view); AppLock.unlock() } }
    // (у «порожньому» режимі відбиток лише відмикає — переписку повертає тільки основний код)
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    val waitMs = remember(now) { AppLock.waitLeftMs() }

    fun press(d: String) {
        if (AppLock.waitLeftMs() > 0 || pin.length >= 4) return
        Haptic.tick(view)
        pin += d
        if (pin.length == 4) {
            val attempt = pin
            scope.launch {
                delay(120)
                if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { AppLock.check(attempt) }) { Haptic.confirm(view) }
                else {
                    // «Ні-ні-ні»: три різкі відгуки + тремтіння крапок.
                    scope.launch { repeat(3) { Haptic.reject(view); delay(90) } }
                    shake.animateTo(0f, keyframes { durationMillis = 420; -24f at 50; 22f at 110; -18f at 170; 14f at 230; -8f at 300; 0f at 420 })
                    pin = ""
                }
            }
        }
    }

    Box(
        Modifier.fillMaxSize().nightBackdrop()
            .clickable(enabled = false) {}.statusBarsPadding().navigationBarsPadding()
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Лежачи (висота ~360 dp) нижні ряди стискались до нуля: там без замка й з меншими клавішами
        val low = maxHeight < 620.dp; val key = padKey(maxHeight)
        Column(Modifier.fillMaxSize().padding(top = if (low) 14.dp else 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!low) Box(Modifier.size(72.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(Lu.Lock, null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
            if (!low) Spacer(Modifier.height(18.dp))
            Text(if (waitMs > 0) L("Забагато спроб. Зачекайте {0}", durText(waitMs + 999)) else L("Введіть код"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(if (low) 8.dp else 22.dp))
            Row(Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(4) { i ->
                    Box(
                        Modifier.size(16.dp).clip(CircleShape).background(if (i < pin.length) Color.White else Color.Transparent)
                            .border(2.dp, Color.White, CircleShape)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("bio", "0", "del"))
            rows.forEach { row ->
                Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 40.dp, vertical = if (low) 3.dp else 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { k ->
                        Box(
                            Modifier.size(key).clip(CircleShape)
                                .background(if (k.length == 1) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable(enabled = k != "bio" || canBio) {
                                    when (k) {
                                        "del" -> { if (pin.isNotEmpty()) { Haptic.tick(view); pin = pin.dropLast(1) } }
                                        "bio" -> AppLock.promptBio(activity!!) { Haptic.confirm(view); AppLock.unlock() }
                                        else -> press(k)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when (k) {
                                "del" -> Icon(Lu.Delete, L("Стерти"), tint = Color.White)
                                "bio" -> if (canBio) Icon(Lu.Fingerprint, L("Відбиток"), tint = Color.White, modifier = Modifier.size(34.dp))
                                else -> Text(k, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (low) 8.dp else 30.dp))
        }
        }
    }
}

/** Клавіша коду: чотири ряди мають уміститися в будь-яку висоту. */
private fun padKey(h: androidx.compose.ui.unit.Dp) = ((h - 110.dp) / 4 - 6.dp).coerceIn(40.dp, 76.dp)

/** Налаштування безпеки: код-пароль, відбиток, автоблокування, скріншоти. */
@Composable
fun SecurityScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = LocalChat.current
    val view = LocalView.current
    var setting by remember { mutableStateOf(false) }
    var settingDuress by remember { mutableStateOf(false) }
    var settingWipe by remember { mutableStateOf(false) }
    var shownDuress by remember { mutableStateOf(false) }   // у «порожньому» застосунку: лише видимість перемикачів
    var shownWipe by remember { mutableStateOf(false) }
    // Там само: код приймаємо, але справжні не чіпаємо й не підказуємо, що вони є; відмова — лише для щойно введеного, він там «основний»
    fun pretend(p: String, done: () -> Unit): Boolean { if (AppLock.isDuress(p)) return false; done(); return true }
    var wipeAsk by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (setting) {
        PinSetup(onDone = { setting = false; (ctx as? Activity)?.let { AppLock.applyWindow(it) } }, onCancel = { setting = false })
        return
    }
    if (settingDuress) {
        PinSetup(
            title = L("Код під примусом"),
            onPin = { p ->
                if (ua.dvoie.chat.data.Repo.inDecoy) pretend(p) { shownDuress = true }
                else if (AppLock.isTaken(p)) { android.widget.Toast.makeText(ctx, L("Має відрізнятися від інших кодів"), android.widget.Toast.LENGTH_LONG).show(); false }
                else { AppLock.setDuress(p); true }
            },
            onDone = { settingDuress = false }, onCancel = { settingDuress = false })
        return
    }
    if (settingWipe) {
        PinSetup(
            title = L("Код стирання"),
            onPin = { p ->
                if (ua.dvoie.chat.data.Repo.inDecoy) pretend(p) { shownWipe = true }
                else if (AppLock.isTaken(p)) { android.widget.Toast.makeText(ctx, L("Має відрізнятися від інших кодів"), android.widget.Toast.LENGTH_LONG).show(); false }
                else { AppLock.setWipe(p); true }
            },
            onDone = { settingWipe = false }, onCancel = { settingWipe = false })
        return
    }
    if (wipeAsk) GlassDialog(
        onDismissRequest = { wipeAsk = false },
        title = { Text(L("Стерти все листування?")) },
        text = { Text(L("З цього телефона буде видалено всі повідомлення, фото, відео, голосові та чернетки без можливості відновлення. Акаунт і контакти залишаться.")) },
        confirmButton = {
            androidx.compose.material3.TextButton({
                wipeAsk = false
                scope.launch { ua.dvoie.chat.data.Repo.wipeLocal(); android.widget.Toast.makeText(ctx, L("Листування стерто"), android.widget.Toast.LENGTH_SHORT).show() }
            }) { Text(L("Стерти"), color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ wipeAsk = false }) { Text(L("Скасувати")) } },
        containerColor = c.card,
    )
    Column(Modifier.fillMaxSize().auroraStatic(c).then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))) {
        ScreenHeader(L("Код-пароль і безпека"), { nav.back() })
        Text(
            L("Код захищає листування, якщо телефоном скористається інша особа. Без коду його не можна відкрити або побачити в «Недавніх»."),
            color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        SecRow(L("Код-пароль"), if (AppLock.enabled.value) L("Увімкнено") else L("Вимкнено"), AppLock.enabled.value) { on ->
            if (on) setting = true else { AppLock.disable(); (ctx as? Activity)?.let { AppLock.applyWindow(it) } }
        }
        if (AppLock.enabled.value) {
            if (AppLock.bioAvailable(ctx)) SecRow(L("Розблокування відбитком / обличчям"), L("Швидко, без введення коду"), AppLock.biometric.value) {
                Haptic.tick(view); AppLock.setBio(it)
            }
            Text(L("Автоблокування"), color = c.text, fontSize = 16.sp, modifier = Modifier.padding(start = 20.dp, top = 14.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                listOf(0 to L("Одразу"), 1 to L("1 хв"), 5 to L("5 хв"), 60 to L("1 год")).forEach { (v, l) ->
                    val sel = AppLock.timeoutMin.intValue == v
                    Text(l, color = if (sel) Color.White else c.text, fontSize = 14.sp,
                        modifier = Modifier.padding(4.dp).clip(Rd.s)
                            .background(if (sel) c.brand else androidx.compose.ui.graphics.SolidColor(c.card))
                            .clickable { Haptic.tick(view); AppLock.setTimeout(v) }.padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
            Text(L("Змінити код"), color = c.accent, fontSize = 16.sp, modifier = Modifier.clickable { setting = true }.padding(20.dp))
            // У «порожньому» застосунку обидва коди виглядають незаданими, а заданий тут — лише видимість: справжні не змінюються
            val decoy = ua.dvoie.chat.data.Repo.inDecoy
            val duress = if (decoy) shownDuress else AppLock.duress.value
            val wipe = if (decoy) shownWipe else AppLock.wipe.value
            SecRow(L("Код під примусом"), if (duress) L("Задано. Якщо ввести його замість основного, застосунок відкриється без листування; основний код відновлює доступ")
                else L("Для розблокування під примусом: цей код відкриває застосунок без листування"), duress) { on ->
                Haptic.tick(view); if (on) settingDuress = true else if (decoy) shownDuress = false else AppLock.clearDuress()
            }
            SecRow(L("Код стирання"), if (wipe) L("Задано. Якщо ввести його замість основного, з телефона буде стерто листування, контакти та дані входу. Застосунок повернеться до початкового стану")
                else L("Третій код: стерти всі дані без попередження й можливості відновлення"), wipe) { on ->
                Haptic.tick(view); if (on) settingWipe = true else if (decoy) shownWipe = false else AppLock.clearWipe()
            }
        }
        SecRow(L("Заборонити скріншоти"), L("Скріншоти й запис екрана Dvoie буде заблоковано"), AppLock.noScreenshots.value) {
            Haptic.tick(view); AppLock.setNoScreenshots(it); (ctx as? Activity)?.let { a -> AppLock.applyWindow(a) }
        }
        Text(L("Екстрене стирання"), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().clickable { wipeAsk = true }.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp))
        Text(L("Негайно стерти все листування й медіа на цьому телефоні"), color = c.secondary, fontSize = 13.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp))
    }
}

@Composable
private fun SecRow(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalChat.current
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 16.sp)
            Text(sub, color = c.secondary, fontSize = 13.sp)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = c.accent))
    }
}

/** Встановлення коду: ввести двічі. */
@Composable
private fun PinSetup(
    onDone: () -> Unit, onCancel: () -> Unit,
    title: String = L("Придумайте код з 4 цифр"),
    /** Зберегти код; false — не приймати (почати знову). */
    onPin: (String) -> Boolean = { if (AppLock.isOtherCode(it)) false else { AppLock.setPin(it); true } },
) {
    val view = LocalView.current
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().nightBackdrop().statusBarsPadding().navigationBarsPadding()) {
        IconButton(onCancel, Modifier.padding(4.dp)) { Icon(Lu.ChevronLeft, L("Назад"), tint = Color.White) }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val low = maxHeight < 620.dp; val key = padKey(maxHeight)
        Column(Modifier.fillMaxSize().padding(top = if (low) 14.dp else 90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (first == null) title else L("Повторіть код"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (err) Text(L("Коди не збігаються, ще раз"), color = Color(0xFFFFD2D2), fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.offset { IntOffset(shake.value.roundToInt(), 0) }, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(4) { i -> Box(Modifier.size(16.dp).clip(CircleShape).background(if (i < pin.length) Color.White else Color.Transparent).border(2.dp, Color.White, CircleShape)) }
            }
            Spacer(Modifier.weight(1f))
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "del")).forEach { row ->
                Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 40.dp, vertical = if (low) 3.dp else 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { k ->
                        Box(
                            Modifier.size(key).clip(CircleShape).background(if (k.length == 1) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable(enabled = k.isNotEmpty()) {
                                    if (k == "del") { if (pin.isNotEmpty()) pin = pin.dropLast(1); return@clickable }
                                    if (pin.length >= 4) return@clickable
                                    Haptic.tick(view); pin += k
                                    if (pin.length == 4) {
                                        val f = first
                                        if (f == null) { first = pin; pin = ""; err = false }
                                        else if (f == pin) { if (onPin(pin)) { Haptic.confirm(view); onDone() } else { first = null; pin = "" } }
                                        else {
                                            err = true; first = null
                                            scope.launch { repeat(3) { Haptic.reject(view); delay(90) } }
                                            scope.launch { shake.animateTo(0f, keyframes { durationMillis = 420; -24f at 50; 22f at 110; -18f at 170; 14f at 230; 0f at 420 }); pin = "" }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (k == "del") Icon(Lu.Delete, L("Стерти"), tint = Color.White)
                            else Text(k, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Light)
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (low) 8.dp else 30.dp))
        }
        }
    }
}
