package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.media.Media
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Calendar
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Зашифрована резервна копія переписки (чати, повідомлення, за бажанням — медіафайли).
 *
 * Куди: [BackupDest] — папка (телефон або будь-який хмарний застосунок через системний вибір папки),
 * Google Диск (власний акаунт користувача, доступ лише до файлів, створених Dvoie) або Dropbox (папка застосунку).
 * Кожен користувач підключає СВОЄ сховище — сервер Dvoie копій не бачить.
 *
 * Шифрування: пароль копії → PBKDF2-SHA256 (310 000 ітерацій, сіль у заголовку файлу) → AES-256-GCM
 * шматками по 1 МБ (у кожного шматка свій nonce, номер і позначка «останній» — у AAD, тож обрізаний
 * чи переставлений файл не відкриється). Щоб копії за розкладом робились без пароля, виведений ключ
 * зберігається обгорнутим ключем з Android Keystore (не виходить за межі телефона).
 *
 * Формат файлу .dvb: "DVOIEBK1" | сіль 16 | ітерації int | шматки [last 1][len 4][nonce 12][шифротекст].
 * Усередині — ZIP: meta.json, chats.json, messages.jsonl (по одному повідомленню в рядку), media/<файл>.
 *
 * Розклад — [BackupWorker] через WorkManager (щодня/щотижня, о вибраній годині, за бажанням лише Wi-Fi).
 */
object Backup {
    private const val MAGIC = "DVOIEBK1"
    private const val ITER = 310_000
    private const val CHUNK = 1 shl 20
    private const val KS_ALIAS = "dvoie_backup_wrap"

    enum class Dest(val id: String, val title: String) {
        NONE("", L("Не вибрано")), FOLDER("folder", L("Папка")), GDRIVE("gdrive", L("Google Диск")), DROPBOX("dropbox", "Dropbox");
        companion object { fun of(id: String?) = entries.firstOrNull { it.id == id && it != NONE } ?: NONE }
    }

    sealed interface State {
        data object Idle : State
        data class Working(val step: String, val progress: Float? = null) : State
        data class Done(val message: String) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state = _state.asStateFlow()

    /** Під кодом під примусом — свої, порожні: справжні показували, що копію на 1,4 ГБ зроблено вчора, а зміни там псували б справжній розклад. */
    internal fun sp(ctx: Context): android.content.SharedPreferences = ctx.applicationContext.getSharedPreferences(if (Repo.inDecoy) "backup0" else "backup", Context.MODE_PRIVATE)

    // ---------- налаштування ----------
    val prefsVersion = androidx.compose.runtime.mutableIntStateOf(0)   // щоб екран перемальовувався після змін
    private fun bump() { prefsVersion.intValue++ }

    /** Копії налаштував інший акаунт (на телефоні тепер увійшла інша людина): її сховище й пароль — не наші. */
    private fun foreign(ctx: Context): Boolean { val o = sp(ctx).getString("owner", null); val me = Repo.uid; return o != null && me != null && o != me }
    fun dest(ctx: Context) = if (foreign(ctx)) Dest.NONE else Dest.of(sp(ctx).getString("dest", null))
    /** Перед будь-яким записом: лишилося від іншої людини — стираємо все разом. Стирати вже після запису означало загубити й щойно вибране (папку, вхід у Dropbox). */
    internal fun own(ctx: Context) { if (foreign(ctx)) sp(ctx).edit().clear().commit(); Repo.uid?.let { sp(ctx).edit().putString("owner", it).commit() } }
    fun setDest(ctx: Context, d: Dest) {
        own(ctx); val was = dest(ctx)
        sp(ctx).edit().putString("dest", d.id).apply {
            Repo.uid?.let { putString("owner", it) }
            // Під'єднали вперше — робимо щодня (Wi‑Fi, без медіа): людина певна, що копії вже йдуть, а розклад мовчки лишався «вручну»
            if (d != Dest.NONE && !sp(ctx).contains("schedule")) putInt("schedule", 1)
            if (d.id != sp(ctx).getString("dest", null)) dropPending(ctx)
            // інше сховище — його невдачі ще не було, а остання копія лишилась у попередньому (див. [lastPlace])
            if (d != was) { remove("lastErr"); putLong("linked", System.currentTimeMillis()); if (was != Dest.NONE && !sp(ctx).contains("lastDest")) putString("lastDest", was.id) }
        }.apply(); bump(); reschedule(ctx)
    }

    /**
     * Щойно під'єднали — одразу питаємо сховище, чи воно нас пускає. Інакше стояло б «Підключено», а про відмову людина дізналась би хіба з екрана копій,
     * якщо колись туди зазирне: копії робляться вночі (25.12.2026, Google Диск).
     */
    fun connected(ctx: Context, d: Dest) {
        setDest(ctx, d); val app = ctx.applicationContext
        Repo.scope.launch {
            val e = runCatching { BackupDest.of(app)?.list() }.exceptionOrNull()
            // немає зв'язку — ще не відмова; перемкнули далі, поки питали, — вже не про нього
            if (dest(app) != d || e == null || e is Busy || e !is Said && kindOf("${e.javaClass.simpleName} ${e.message}") == "net") return@launch
            sp(app).edit().putString("lastErr", human(e, "backup-link")).apply(); bump()
        }
    }

    /** Де лежить остання вдала копія. null — невідомо (зроблена до 2.23.3). Без цього «Остання копія: сьогодні» стояло під щойно вибраним Диском, де ще жодної не було. */
    fun lastPlace(ctx: Context): Dest? = Dest.of(sp(ctx).getString("lastDest", null)).takeIf { it != Dest.NONE && !foreign(ctx) }

    /** Копії стоять: сховище й розклад є, а спроби не вдаються вже кілька днів. Повертає причину; null — усе гаразд. */
    fun stuck(ctx: Context, now: Long = System.currentTimeMillis()): String? {
        if (dest(ctx) == Dest.NONE || !hasPassword(ctx) || schedule(ctx) == 0) return null
        val err = lastError(ctx) ?: return null; val since = maxOf(lastOk(ctx), sp(ctx).getLong("linked", 0L))
        return err.takeIf { now - since > (if (schedule(ctx) == 2) 10 else 3) * 86_400_000L }
    }

    /** Те, що зараз збирає чи відновлює копію. */
    @Volatile private var job: kotlinx.coroutines.Job? = null
    /** Вихід з акаунта: розпочате зупиняємо, перш ніж чистити базу (інакше відновлення далі писало б старі чати вже новій людині), і запам'ятовуємо, чиї це налаштування. */
    internal suspend fun leave(ctx: Context, me: String?) {
        withFallback(Unit) { kotlinx.coroutines.withTimeoutOrNull(15_000) { job?.let { it.cancel(); it.join() } }; Unit }
        if (me != null && dest(ctx) != Dest.NONE && !foreign(ctx)) sp(ctx).edit().putString("owner", me).apply()
    }
    fun folderUri(ctx: Context) = sp(ctx).getString("folder", null)
    fun setFolder(ctx: Context, uri: String?, label: String?) { own(ctx); sp(ctx).edit().putString("folder", uri).putString("folderLabel", label).apply(); bump() }
    fun folderLabel(ctx: Context) = sp(ctx).getString("folderLabel", null)
    /** 0 — лише вручну, 1 — щодня, 2 — щотижня. */
    fun schedule(ctx: Context) = sp(ctx).getInt("schedule", 0)
    /** О котрій робити копію: хвилини від півночі. */
    fun time(ctx: Context) = sp(ctx).getInt("hour", 3) * 60 + sp(ctx).getInt("minute", 0)
    fun wifiOnly(ctx: Context) = sp(ctx).getBoolean("wifi", true)
    fun withMedia(ctx: Context) = sp(ctx).getBoolean("media", false)
    fun keep(ctx: Context) = sp(ctx).getInt("keep", 5)
    fun setOptions(ctx: Context, schedule: Int = schedule(ctx), time: Int = time(ctx), wifi: Boolean = wifiOnly(ctx),
                   media: Boolean = withMedia(ctx), keep: Int = keep(ctx)) {
        own(ctx); sp(ctx).edit().putInt("schedule", schedule).putInt("hour", time / 60).putInt("minute", time % 60).putBoolean("wifi", wifi)
            .putBoolean("media", media).putInt("keep", keep).apply()
        bump(); reschedule(ctx)
    }
    /** До якої миті листування в останній копії — коли її почали збирати, а не коли довезли: саме стільки повернеться після виходу з акаунта. */
    fun lastOk(ctx: Context) = if (foreign(ctx)) 0L else sp(ctx).getLong("last", 0L)
    fun lastSize(ctx: Context) = if (foreign(ctx)) 0L else sp(ctx).getLong("lastSize", 0L)
    fun lastError(ctx: Context) = if (foreign(ctx)) null else sp(ctx).getString("lastErr", null)

    /** Підпис у головних налаштуваннях. */
    fun summary(): String {
        val ctx = Repo.app
        val d = dest(ctx)
        if (d == Dest.NONE) return L("Вимкнено")
        if (!hasPassword(ctx)) return "${d.title} · " + L("потрібен пароль")   // сховище під'єднано, а копій немає: «щодня» тут було б неправдою
        val sched = when (schedule(ctx)) { 1 -> L("щодня"); 2 -> L("щотижня"); else -> L("вручну") }
        if (lastError(ctx) != null) return "${d.title} · " + L("остання спроба не вдалась")   // «остання сьогодні» заспокоювало б, хоч нові копії вже не йдуть
        val last = lastOk(ctx).takeIf { it > 0 && lastPlace(ctx).let { p -> p == null || p == d } }?.let { L(" · остання {0}", ua.dvoie.chat.ui.dayLower(ua.dvoie.chat.ui.dayLabel(it))) } ?: ""
        return "${d.title} · $sched$last"
    }

    // ---------- ключ ----------
    fun hasPassword(ctx: Context) = !foreign(ctx) && sp(ctx).getString("key", null) != null

    /** Задати (змінити) пароль копій. Нові копії шифруються ним; старі відкриваються своїм старим паролем. */
    suspend fun setPassword(ctx: Context, pw: String) = withContext(Dispatchers.Default) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val k = derive(pw, salt, ITER)
        own(ctx); sp(ctx).edit().putString("salt", Crypto.b64e(salt)).putString("key", Crypto.b64e(wrap(k.encoded))).apply()
        bump()
    }

    private fun derive(pw: String, salt: ByteArray, iter: Int): SecretKey {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val raw = f.generateSecret(PBEKeySpec(pw.toCharArray(), salt, iter, 256)).encoded
        return SecretKeySpec(raw, "AES")
    }

    private fun storedKey(ctx: Context): Pair<SecretKey, ByteArray>? {
        val k = sp(ctx).getString("key", null) ?: return null
        val salt = sp(ctx).getString("salt", null) ?: return null
        return runCatching { SecretKeySpec(unwrap(Crypto.b64d(k)), "AES") to Crypto.b64d(salt) }.getOrNull()
    }

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return gen.generateKey()
    }

    /** Обгортка ключем Keystore — і для ключа копій, і для токенів хмар ([BackupDest]). */
    fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, wrapKey())
        return c.iv + c.doFinal(plain)
    }
    fun unwrap(b: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, b, 0, 12))
        return c.doFinal(b, 12, b.size - 12)
    }

    // ---------- недовезена копія ----------
    // Android зупиняє фонову роботу через 10 хвилин. Копія з фото й відео вантажиться довше — і за розкладом не робилась НІКОЛИ, без жодного слова.
    // Тепер готовий (уже зашифрований) файл лишається, а наступний запуск везе решту.
    private fun box(ctx: Context) = File(ctx.cacheDir, "backup").apply { mkdirs() }
    // Живе довше за добу: інакше щоденна копія, що не встигла, щоразу починалась би з нуля й не довезлась би ніколи. Пароль змінили — стара вже не годиться:
    // найновіша копія відкривалась би паролем, який людина забула
    private fun pending(ctx: Context): File? = sp(ctx).getString("pend", null)?.let { File(box(ctx), it) }
        ?.takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() < 40 * 3_600_000L && sp(ctx).getBoolean("pend_media", false) == withMedia(ctx) && sp(ctx).getString("pend_salt", null) == sp(ctx).getString("salt", null) }
    private fun dropPending(ctx: Context) { sp(ctx).edit().remove("pend").remove("pend_mark").remove("pend_media").remove("pend_salt").remove("pend_at").commit() }
    private class Kept(private val ctx: Context) : BackupDest.Mark {
        override var value: String?
            get() = sp(ctx).getString("pend_mark", null)
            set(v) { sp(ctx).edit().putString("pend_mark", v).commit() }
    }
    /** Останню спробу варто повторити трохи згодом: зв'язок або сховище тимчасово підвели. */
    @Volatile internal var again = false
    /** Збирати й відновлювати водночас не можна: друге відновлення стирало тимчасову теку першого, і свої набори стікерів ставали порожніми назавжди. */
    private val gate = kotlinx.coroutines.sync.Mutex()

    // ---------- створення ----------
    /** Створити копію зараз і покласти в підключене сховище. Повертає текст помилки або null. */
    suspend fun runNow(ctx: Context, auto: Boolean = false): String? = withContext(Dispatchers.IO) {
        // Android спинив попередній захід і тут-таки почав новий, а той ще дописує останній шматок: чекаємо його, інакше «вже створюється» — і до завтра
        if (auto) job?.takeIf { it.isCancelled }?.let { old -> kotlinx.coroutines.withTimeoutOrNull(120_000) { old.join() } }
        if (!gate.tryLock()) { again = auto; return@withContext L("Копія вже створюється") }
        try { make(ctx, auto) } finally { gate.unlock() }
    }

    private suspend fun make(ctx: Context, auto: Boolean): String? {
        // Код під примусом: база зараз порожня. Копія з неї нічого не варта, а за кілька днів розклад витіснив би нею всі справжні (знайдено 23.12.2026; було й у 2.23.1)
        // Те саме після виходу з акаунта (знахідка Astra, 24.12.2026): розклад лишався, а база вже порожня.
        val none = Repo.dao.countAll() == 0 && (auto || Repo.dao.notes(Repo.uid.orEmpty()).isEmpty())   // самі лише нотатки — можна, але рукою, а не розкладом
        if (Repo.inDecoy || none) return L("Листування ще немає, зберігати нічого").also { _state.value = State.Failed(it) }
        job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]; again = false
        val err = runCatching {
            val dest = BackupDest.of(ctx) ?: say(L("Не вибрано, куди зберігати копію"))
            val (key, salt) = storedKey(ctx) ?: say(L("Спершу задайте пароль копії"))
            _state.value = State.Working(L("Збираю листування…"), 0f)
            // рукою — завжди свіжа копія: людина натиснула, щоб у ній було й останнє повідомлення
            val old = pending(ctx).takeIf { auto }
            box(ctx).listFiles()?.filter { it != old }?.forEach { it.delete() }   // недописані рештки (процес убили) займали гігабайти
            val tmp = old ?: box(ctx).resolve("dvoie-" + java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(java.util.Date()) + ".dvb")
            if (old == null) {
                dropPending(ctx); val at = System.currentTimeMillis(); val media = withMedia(ctx)
                try { build(ctx, tmp, key, salt, media) } catch (e: Throwable) { tmp.delete(); throw e }
                // спершу запам'ятати готове, а вже тоді зважати, що нас спиняють: інакше зібрані гігабайти стирались
                sp(ctx).edit().putString("pend", tmp.name).putBoolean("pend_media", media).putString("pend_salt", Crypto.b64e(salt)).putLong("pend_at", at).commit()
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
            }
            try {
                _state.value = State.Working(L("Надсилаю в {0}…", dest(ctx).title), null)
                dest.upload(tmp, tmp.name, Kept(ctx)) { p -> _state.value = State.Working(L("Надсилаю в {0}…", dest(ctx).title), p) }
                // лишаємо N найновіших
                runCatching {
                    extra(dest.list(), tmp.length(), keep(ctx)).forEach { dest.delete(it) }
                }
                sp(ctx).edit().putLong("last", sp(ctx).getLong("pend_at", 0L).takeIf { it > 0 } ?: tmp.lastModified()).putLong("lastSize", tmp.length()).putString("lastDest", dest(ctx).id).remove("lastErr").apply()
                dropPending(ctx); tmp.delete()
            } catch (e: Throwable) {
                again = e is Busy || e !is Said && kindOf(generateSequence(e) { it.cause }.take(6).joinToString(" ") { "${it.javaClass.simpleName} ${it.message}" }) == "net"
                // зв'язок обірвався чи роботу спинив телефон — файл готовий, довеземо наступного разу; решта помилок — спочатку
                // …і якщо є кому: без розкладу наступного разу не буде, а файл займав би гігабайти
                if (!again && e !is kotlinx.coroutines.CancellationException || schedule(ctx) == 0) { dropPending(ctx); tmp.delete() }
                throw e
            }
        }.exceptionOrNull()
        job = null
        if (err is kotlinx.coroutines.CancellationException) {
            if (auto) { sp(ctx).edit().putString("lastErr", L("Телефон зупинив копіювання, не дочекавшись кінця. Продовжимо за першої нагоди")).apply(); bump() }
            _state.value = State.Idle; throw err
        }
        val msg = err?.let { if (auto && it is Busy) L("Сховище зараз не відповідає. Спробуємо ще раз трохи згодом") else human(it, "backup") }
        Metrics.tally(if (err != null) "backup_fail" else if (auto) "backup_auto" else "backup_hand")
        if (err != null) {
            sp(ctx).edit().putString("lastErr", msg).apply()
            _state.value = State.Failed(msg!!)
        } else _state.value = State.Done(L("Копію збережено · {0}", human(lastSize(ctx))))
        bump()
        return msg
    }

    /**
     * Зайві копії: старші за [keep] найновіших. Найбільшу з них лишаємо, якщо нова ([size]) менша за половину її розміру: людина перевстановила
     * застосунок і не відновила переписку, а розклад щодня складав би майже порожні копії, доки не стер би останню повну.
     */
    internal fun extra(list: List<RemoteCopy>, size: Long, keep: Int): List<RemoteCopy> {
        val all = list.filter { it.name.startsWith("dvoie-") && it.name.endsWith(".dvb") }.sortedByDescending { it.name }
        // і найновішу з повних: найбільша могла бути давня, з фото й відео, а листування з осені до вчора — саме в малих щоденних, які нові порожні витісняли
        val save = setOfNotNull(all.maxByOrNull { it.size }, all.firstOrNull { size * 2 < it.size }).filter { size * 2 < it.size }
        return all.drop(keep.coerceAtLeast(1)).filter { x -> save.none { it === x } }
    }

    /** Для перевірки (debug-збірка): копія одразу у файл, без сховища. */
    internal suspend fun exportFile(ctx: Context, out: File, pw: String, media: Boolean) = withContext(Dispatchers.IO) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        build(ctx, out, derive(pw, salt, ITER), salt, media)
    }

    private suspend fun build(ctx: Context, out: File, key: SecretKey, salt: ByteArray, media: Boolean) {
        val dao = Repo.dao
        val total = dao.countAll().coerceAtLeast(1)
        out.outputStream().buffered().use { raw ->
            val header = MAGIC.toByteArray() + salt + ByteBuffer.allocate(4).putInt(ITER).array()
            raw.write(header)
            ZipOutputStream(ChunkOut(raw, key, header)).use { zip ->
                val chats = dao.chats()
                zip.putNextEntry(ZipEntry("meta.json"))
                zip.write(JSONObject().put("format", 1).put("created", System.currentTimeMillis())
                    .put("app", ua.dvoie.chat.BuildConfig.VERSION_NAME).put("uid", com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: "")
                    .put("chats", chats.size).put("messages", total).put("media", media).toString().toByteArray())
                zip.putNextEntry(ZipEntry("chats.json"))
                zip.write(JSONArray(chats.map { chatJson(it) }).toString().toByteArray())
                zip.putNextEntry(ZipEntry("messages.jsonl"))
                val files = ArrayList<File>()
                var off = 0; var last = Long.MIN_VALUE to ""
                while (true) {
                    val page = dao.pageAfter(last.first, last.second, 1000)
                    if (page.isEmpty()) break
                    last = page.last().let { it.ts to it.id }
                    // одноразові в копію не йдуть: їх мають побачити один раз, а не відновити з архіву
                    page.filter { !it.once }.forEach { m ->
                        zip.write(msgJson(m).toString().toByteArray()); zip.write('\n'.code)
                        if (media) m.localPath?.let { File(it) }?.takeIf { it.isFile }?.let { files += it }
                    }
                    off += page.size
                    _state.value = State.Working(L("Збираю листування…"), off.toFloat() / total * (if (media) 0.3f else 1f))
                }
                // Особисті нотатки: на сервері їх немає, тож копія — єдине місце, звідки їх можна повернути
                val notes = dao.notes(Repo.uid.orEmpty())
                if (notes.isNotEmpty()) {
                    zip.putNextEntry(ZipEntry("notes.json"))
                    zip.write(JSONArray(notes.map { JSONObject().put("id", it.id).put("kind", it.kind).put("ts", it.ts).put("data", it.data) }).toString().toByteArray())
                }
                // Свої набори стікерів — завжди (вони малі й зроблені людиною; чужі пакети не копіюємо)
                val packs = ua.dvoie.chat.ui.MyStickers.backupJson(ctx).first
                if (packs.length() > 0) {
                    zip.putNextEntry(ZipEntry("stickers/packs.json"))
                    zip.write(packs.toString().toByteArray())
                    ua.dvoie.chat.ui.MyStickers.own(ctx).forEach { p ->
                        p.stickers.map { File(it.url) }.filter { it.isFile }.forEach { f ->
                            zip.putNextEntry(ZipEntry(ua.dvoie.chat.ui.MyStickers.backupEntryName(p.name, f)))
                            f.inputStream().use { it.copyTo(zip) }
                        }
                    }
                }
                files.distinctBy { it.name }.forEachIndexed { i, f ->
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    // поки збирали, файл могли стерти (автовидалення, людина) — копія має вийти без нього, а не зірватись уся
                    val len = f.length(); val sum = runCatching { crcOf(f) }.getOrNull(); if (sum == null || len == 0L) return@forEachIndexed
                    zip.putNextEntry(ZipEntry("media/" + f.name).apply { method = ZipEntry.STORED; size = len; compressedSize = len; crc = sum })
                    f.inputStream().use { it.copyTo(zip) }
                    _state.value = State.Working(L("Додаю фото й відео… {0}/{1}", i + 1, files.size), 0.3f + 0.7f * (i + 1) / files.size)
                }
            }
        }
    }

    private fun crcOf(f: File): Long = java.util.zip.CRC32().also { c -> f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; c.update(b, 0, n) } } }.value

    // ---------- відновлення ----------
    /**
     * Відновити з копії: додаємо чати й повідомлення, яких на телефоні ще немає (наявне не чіпаємо).
     * Повертає підсумок для користувача.
     */
    suspend fun restore(ctx: Context, input: InputStream, pw: String): String {
        if (!gate.tryLock()) say(L("Зачекайте: попередня дія з копією ще триває"))
        return try { bring(ctx, input, pw) } finally { gate.unlock() }
    }
    /** Мітка цього запуску застосунку: «відновлюю» з минулого — вже неправда, хоч екран і пам'ятає. */
    internal val run = java.util.UUID.randomUUID().toString()
    /** Не дійшло навіть до читання файлу (немає зв'язку, доступу): екран має про це дізнатись. */
    internal fun failed(text: String) { if (_state.value !is State.Working) _state.value = State.Failed(text) }

    private suspend fun bring(ctx: Context, input: InputStream, pw: String): String = withContext(Dispatchers.IO) {
        _state.value = State.Working(L("Розшифровую…"), null)
        job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        try {
            val din = DataInputStream(input.buffered())
            val magic = ByteArray(8).also { din.readFully(it) }
            if (String(magic) == MAGIC) Unit else say(L("Це не файл резервної копії Dvoie"))
            val salt = ByteArray(16).also { din.readFully(it) }
            val iter = din.readInt()
            if (iter in 100_000..5_000_000) Unit else say(L("Це не файл резервної копії Dvoie"))
            val header = magic + salt + ByteBuffer.allocate(4).putInt(iter).array()
            val key = derive(pw, salt, iter)
            val dao = Repo.dao
            var chats = 0; var msgs = 0; var files = 0
            var stickerPacks: JSONArray? = null
            val stickers = File(ctx.cacheDir, "restore_stickers").apply { deleteRecursively(); mkdirs() }; var blobs = 0   // на диску: дві тисячі стікерів у пам'ять не влізли б
            val byFile = HashMap<String, MutableList<String>>()   // ім'я медіафайлу -> id повідомлень
            val plain = ChunkIn(din, key, header)
            ZipInputStream(plain).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    when {
                        e.name == "chats.json" -> {
                            val arr = JSONArray(zip.readBytes().decodeToString())
                            for (i in 0 until arr.length()) {
                                val c = chatFrom(arr.getJSONObject(i))
                                val now = dao.chat(c.chatId)
                                if (now == null) { dao.upsertChat(c); chats++ }
                                else if (c.alias != null && now.alias == null) { dao.editChat(c.chatId) { it.copy(alias = c.alias) }; if (!Repo.inDecoy) ua.dvoie.chat.ui.Prefs.setAlias(c.chatId, c.alias) }   // чат уже прийшов із сервера, а своє ім'я — лише в копії
                            }
                        }
                        e.name == "messages.jsonl" -> {
                            // читаємо рядками; ZipInputStream сам зупиняється на кінці запису
                            val r = java.io.BufferedReader(java.io.InputStreamReader(zip, Charsets.UTF_8))
                            // Пачками: окрема транзакція на кожне повідомлення — це хвилини на велику історію, і список чатів щоразу перечитувався
                            val part = ArrayList<Pair<Msg, String?>>(500)
                            suspend fun put() {
                                val got = dao.insertAll(part.map { it.first })
                                part.forEachIndexed { i, (m, fname) ->
                                    val new = got[i] != -1L
                                    if (new && m.fromMe && m.status <= 0) if (m.status == -1) Repo.hopeless(m.id, true) else Repo.scheduleSend(m.sendAt)
                                    if (new) msgs++
                                    // попереднє відновлення могли перервати до файлів: наявному повідомленню без файлу теж повертаємо його
                                    if (fname != null && (new || dao.msg(m.id)?.let { !it.deleted && !it.once && (it.localPath == null || !File(it.localPath).exists()) } == true)) byFile.getOrPut(fname) { mutableListOf() } += m.id
                                }
                                part.clear(); _state.value = State.Working(L("Відновлюю повідомлення… {0}", msgs), null)
                            }
                            while (true) {
                                val line = r.readLine() ?: break
                                if (line.isBlank()) continue
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                var m = msgFrom(JSONObject(line))
                                val fname = m.localPath?.let { File(it).name }
                                m = m.copy(
                                    localPath = null,
                                    // файл буде в копії — підставимо нижче; немає — спробуємо завантажити заново, якщо є звідки
                                    // …і те, що не встигло завантажитись до копії: інакше «файл», якого немає, і дістати його нічим
                                    dl = if (m.dl == Space.GONE && fname == null) Space.GONE else if (fname == null) (if (m.remotePath != null && m.mediaKey != null) 1 else m.dl) else if (m.remotePath != null) 1 else 3,
                                )
                                // Не надіслане: заплановане на майбутнє піде у свій час, решта — «!» без самостійного повтору: старе з копії не розсилаємо, але й галочки не малюємо
                                val waits = m.fromMe && m.status <= 0
                                if (waits) m = if (m.sendAt > System.currentTimeMillis()) m.copy(status = 0) else m.copy(status = -1, sendAt = 0)
                                part += m to fname
                                if (part.size == 500) put()
                            }
                            if (part.isNotEmpty()) put()
                        }
                        e.name == "notes.json" -> runCatching {
                            val arr = JSONArray(zip.readUpTo(20_000_000).decodeToString())
                            for (i in 0 until arr.length()) arr.getJSONObject(i).let { j ->
                                // змінене вже тут новіше за копію — не чіпаємо
                                if (dao.note(j.getString("id")) == null) Notes.put(Note(j.getString("id"), j.getString("kind"), j.getLong("ts"), j.getString("data")))
                            }
                        }
                        e.name == "stickers/packs.json" -> stickerPacks = runCatching { JSONArray(zip.readUpTo(4_000_000).decodeToString()) }.getOrNull()
                        e.name.startsWith("stickers/") -> {
                            val n = e.name.removePrefix("stickers/")
                            if (!n.contains('/') && !n.contains("..") && blobs++ < 2000) zip.readUpTo(1_000_001).takeIf { it.size <= 1_000_000 }?.let { File(stickers, n).writeBytes(it) }
                        }
                        e.name.startsWith("media/") -> {
                            val name = e.name.removePrefix("media/").substringAfterLast('/')
                            val ids = byFile[name]
                            if (!ids.isNullOrEmpty() && name.isNotBlank() && !name.contains("..")) {
                                val f = File(Media.dir(ctx), name)
                                // спершу поруч, потім перейменовуємо: обірване розпакування не має виглядати готовим файлом
                                if (!f.exists() || e.size > 0 && f.length() != e.size) {
                                    val part = File(f.path + ".part")   // guard:same-part відновлення йде одне на застосунок (gate)
                                    part.outputStream().use { zip.copyTo(it) }
                                    if (!part.renameTo(f)) { f.delete(); part.renameTo(f) }
                                }
                                ids.forEach { id -> dao.setLocal(id, f.path) }
                                files++
                                _state.value = State.Working(L("Відновлюю файли… {0}", files), null)
                            }
                        }
                    }
                }
            }
            // ZIP закінчується раніше за файл — дочитуємо до позначки «останній шматок», щоб помітити обрізаний файл
            stickerPacks?.let { runCatching { ua.dvoie.chat.ui.MyStickers.restore(ctx, it) { n -> File(stickers, n).takeIf { f -> f.isFile }?.readBytes() } } }
            if (!plain.finished) say(L("Файл копії обрізаний або пошкоджений (частину даних відновлено)"))
            val msg = L("Відновлено: {0}", plural(msgs, L("повідомлення"), L("повідомлення"), L("повідомлень"))) +
                (if (chats > 0) ", " + plural(chats, L("чат"), L("чати"), L("чатів")) else "") + (if (files > 0) L(", файлів: {0}", files) else "")
            _state.value = State.Done(msg); Metrics.count("restore_ok")
            Repo.afterRestore()
            msg
        } catch (e: javax.crypto.AEADBadTagException) {
            _state.value = State.Failed(L("Неправильний пароль або пошкоджений файл")); say(L("Неправильний пароль або пошкоджений файл"))
        } catch (e: kotlinx.coroutines.CancellationException) { _state.value = State.Idle; throw e }
        catch (e: Exception) {
            _state.value = State.Failed(human(e, "restore")); throw e
        } finally { job = null; File(ctx.cacheDir, "restore_stickers").deleteRecursively() }
    }

    fun clearState() { if (_state.value !is State.Working) _state.value = State.Idle }

    // ---------- розклад ----------
    fun reschedule(ctx: Context) {
        if (Repo.inDecoy) return   // «порожній» застосунок справжнього розкладу не чіпає
        val wm = WorkManager.getInstance(ctx)
        val s = schedule(ctx)
        if (s == 0 || dest(ctx) == Dest.NONE) { wm.cancelUniqueWork("backup"); return }
        val now = Calendar.getInstance(); val at = Calendar.getInstance().apply { timeInMillis = nextAt(now.timeInMillis, lastOk(ctx), time(ctx), s == 2) }
        val req = PeriodicWorkRequestBuilder<BackupWorker>(if (s == 2) 7L else 1L, TimeUnit.DAYS)
            .setInitialDelay(at.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            // initialDelay діє лише до першого разу: далі WorkManager рахує від попередньої копії, і «О котрій» уже нічого не міняло, а час щодня сповзав
            .setNextScheduleTimeOverride(at.timeInMillis)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly(ctx)) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
    /** Найближчий вибраний час ([time] — хвилини від півночі), але не раніше, ніж мине пів доби (для щотижневої — шість із половиною діб) від останньої копії. */
    internal fun nextAt(now: Long, last: Long, time: Int, weekly: Boolean): Long {
        val from = maxOf(now, if (last in 1..now) last + (if (weekly) 13 else 1) * 43_200_000L else 0L)
        val at = Calendar.getInstance().apply { timeInMillis = from; set(Calendar.HOUR_OF_DAY, time / 60); set(Calendar.MINUTE, time % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (at.timeInMillis <= from) at.add(Calendar.DAY_OF_YEAR, 1)
        return at.timeInMillis
    }

    // ---------- JSON ----------
    private fun chatJson(c: Chat) = JSONObject().put("chatId", c.chatId).put("peerUid", c.peerUid).put("peerName", c.realName)
        .put("peerUsername", c.peerUsername).put("peerPhoto", c.peerPhoto ?: JSONObject.NULL).put("peerKey", c.peerKey)
        .put("verified", c.verified).apply { c.alias?.let { put("alias", it) } }
        .apply { if (c.isGroup) { put("kind", c.kind); c.members?.let { put("members", it) }; c.role?.let { put("role", it) }; c.addedBy?.let { put("addedBy", it) }; if (c.adminsOnly) put("ao", true) } }

    private fun chatFrom(j: JSONObject) = Chat(j.getString("chatId"), j.getString("peerUid"), j.optString("peerName"),
        j.optString("peerUsername"), j.optString("peerPhoto").takeIf { it.isNotEmpty() && it != "null" }, j.optString("peerKey"),
        verified = false,   // звіряли ключ, якого на цьому телефоні ще немає, — звірити треба наново
        kind = j.optInt("kind", 0), members = j.s("members"), role = j.s("role"), addedBy = j.s("addedBy"), adminsOnly = j.optBoolean("ao"), alias = j.s("alias"))

    private fun msgJson(m: Msg): JSONObject = JSONObject().apply {
        put("id", m.id); put("chatId", m.chatId); put("fromMe", m.fromMe); put("type", m.type); put("ts", m.ts); put("status", m.status)
        m.text?.let { put("text", it) }; m.replyTo?.let { put("replyTo", it) }; m.localPath?.let { put("localPath", it) }
        m.mime?.let { put("mime", it) }; put("width", m.width); put("height", m.height); put("durationMs", m.durationMs)
        m.fileName?.let { put("fileName", it) }; put("fileSize", m.fileSize); m.thumb?.let { put("thumb", it) }
        m.remotePath?.let { put("remotePath", it) }; m.mediaKey?.let { put("mediaKey", it) }
        m.reactionMine?.let { put("reactionMine", it) }; m.reactionPeer?.let { put("reactionPeer", it) }
        put("edited", m.edited); put("seen", m.seen); m.waveform?.let { put("waveform", it) }; put("played", m.played)
        put("readAt", m.readAt); m.preview?.let { put("preview", it) }; put("silent", m.silent); put("openAt", m.openAt); if (m.urgent) put("urgent", true)
        m.transcript?.let { put("transcript", it) }; m.translation?.let { put("translation", it) }
        m.sealMine?.let { put("sealMine", it) }; m.sealPeer?.let { put("sealPeer", it) }
        m.sender?.let { put("sender", it) }; m.rx?.let { put("rx", it) }; if (m.fwd) put("fwd", true); m.fileHash?.let { put("fileHash", it) }
        if (m.sendAt != 0L) put("sendAt", m.sendAt); if (m.lite) put("lite", true); m.hq?.let { put("hq", it) }
    }

    private fun JSONObject.s(k: String) = optString(k).takeIf { has(k) && !isNull(k) }
    private fun msgFrom(j: JSONObject) = Msg(
        id = j.getString("id"), chatId = j.getString("chatId"), fromMe = j.optBoolean("fromMe"), type = j.optString("type", "text"),
        text = j.s("text"), ts = j.optLong("ts"), status = j.optInt("status", 1), replyTo = j.s("replyTo"), localPath = j.s("localPath"),
        mime = j.s("mime"), width = j.optInt("width"), height = j.optInt("height"), durationMs = j.optLong("durationMs"),
        fileName = j.s("fileName"), fileSize = j.optLong("fileSize"), thumb = j.s("thumb"), remotePath = j.s("remotePath"),
        mediaKey = j.s("mediaKey"), reactionMine = j.s("reactionMine"), reactionPeer = j.s("reactionPeer"), edited = j.optBoolean("edited"),
        seen = j.optBoolean("seen", true), waveform = j.s("waveform"), played = j.optBoolean("played"), readAt = j.optLong("readAt"),
        preview = j.s("preview"), silent = j.optBoolean("silent"), urgent = j.optBoolean("urgent"), openAt = j.optLong("openAt"), transcript = j.s("transcript"), translation = j.s("translation"),
        sealMine = j.s("sealMine"), sealPeer = j.s("sealPeer"), sender = j.s("sender"), rx = j.s("rx"), fwd = j.optBoolean("fwd"), fileHash = j.s("fileHash"),
        sendAt = j.optLong("sendAt"), lite = j.optBoolean("lite"), hq = j.s("hq"),
    )

    fun human(b: Long): String = when {
        b >= 1L shl 30 -> L("%.1f ГБ").format(b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> L("%.1f МБ").format(b / (1L shl 20).toDouble())
        else -> L("{0} КБ", (b / 1024).coerceAtLeast(1))
    }

    private fun plural(n: Int, one: String, few: String, many: String) = ua.dvoie.chat.ui.plural(n.toLong(), one, few, many)

    // ---------- шифровані потоки ----------
    /** Шифрує все, що пишуть, шматками по 1 МБ (AES-GCM, свій nonce у кожного). */
    private class ChunkOut(private val out: OutputStream, private val key: SecretKey, private val header: ByteArray) : FilterOutputStream(out) {
        private val buf = ByteArray(CHUNK); private var n = 0; private var index = 0L; private val rnd = SecureRandom()
        private val data = DataOutputStream(out)
        override fun write(b: Int) { if (n == CHUNK) flushChunk(false); buf[n++] = b.toByte() }
        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off; var l = len
            while (l > 0) { if (n == CHUNK) flushChunk(false); val k = minOf(l, CHUNK - n); System.arraycopy(b, o, buf, n, k); n += k; o += k; l -= k }
        }
        private fun flushChunk(last: Boolean) {
            val nonce = ByteArray(12).also { rnd.nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            c.updateAAD(aad(header, index, last))
            val ct = c.doFinal(buf, 0, n)
            data.writeByte(if (last) 1 else 0); data.writeInt(ct.size); data.write(nonce); data.write(ct)
            n = 0; index++
        }
        override fun flush() { data.flush() }
        override fun close() { flushChunk(true); data.flush(); out.close() }
    }

    /** Розшифровує потік [ChunkOut]. Обрізаний файл (без останнього шматка) — помилка, а не «тиха» неповна копія. */
    private class ChunkIn(private val din: DataInputStream, private val key: SecretKey, private val header: ByteArray) : InputStream() {
        private var buf = ByteArray(0); private var pos = 0; private var index = 0L; private var done = false
        /** Дочитати й перевірити решту шматків; true — файл цілий до останнього шматка. */
        val finished: Boolean get() = runCatching { while (next()) {}; done }.getOrDefault(false)
        private fun next(): Boolean {
            if (done) return false
            val last: Boolean; val nonce: ByteArray; val ct: ByteArray
            try {
                last = din.readByte().toInt() == 1
                val len = din.readInt()
                if (len in 16..(CHUNK + 16)) Unit else say(L("Пошкоджений файл копії"))
                nonce = ByteArray(12).also { din.readFully(it) }
                ct = ByteArray(len).also { din.readFully(it) }
            } catch (e: java.io.EOFException) { say(L("Файл копії обрізаний або пошкоджений")) }
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
            c.updateAAD(aad(header, index, last))
            buf = c.doFinal(ct); pos = 0; index++; done = last
            return true
        }
        override fun read(): Int { while (pos >= buf.size) if (!next()) return -1; return buf[pos++].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (pos >= buf.size) if (!next()) return -1
            val k = minOf(len, buf.size - pos); System.arraycopy(buf, pos, b, off, k); pos += k; return k
        }
    }

    private fun aad(header: ByteArray, index: Long, last: Boolean) =
        header + ByteBuffer.allocate(9).putLong(index).put(if (last) 1 else 0).array()
}

/** Копія за розкладом. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val err = Backup.runNow(applicationContext, auto = true)
        // мережа зникла чи сховище захлинулось — спробуємо ще, з того самого місця; інші помилки покаже екран налаштувань. Лічильник росте й тоді, коли нас
        // просто спинили через десять хвилин, тож межа — з запасом на велику копію
        if (err != null && runAttemptCount < 12 && Backup.again) return Result.retry()
        Backup.reschedule(applicationContext)   // наступна — знову о вибраній годині
        return Result.success()
    }
}
