package ua.dvoie.chat.data

import ua.dvoie.chat.L

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.Room
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.asDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.media.Lite
import ua.dvoie.chat.media.Media
import ua.dvoie.chat.push.Notifier
import java.io.File
import java.util.Collections
import java.util.UUID

object Repo {
    private const val TAG = "Dvoie"
    lateinit var app: Application
    @Volatile lateinit var db: AppDb   // код під примусом міняє базу на іншу — інші потоки мають побачити це одразу
    val dao get() = db.dao()
    val scope = safeScope("repo", Dispatchers.IO)
    private val auth get() = Firebase.auth
    internal val fs get() = Firebase.firestore
    private val st get() = Firebase.storage

    val uid: String? get() = auth.currentUser?.uid

    @Volatile var foreground = false
    @Volatile var activeChat: String? = null
    /** Чат, який людина зараз реально бачить: на екрані, без блокування кодом, прогорнутий донизу. */
    @Volatile var viewing: String? = null

    /** [away] — людина сама вийшла із застосунку (а не «давно не відмічалась»): показувати їй «друкує…» нікому. */
    data class Presence(val online: Boolean, val lastSeen: Long, val away: Boolean = false)

    /** chatId -> мітка часу, коли співрозмовник востаннє друкував. */
    internal val _typing = MutableStateFlow<Map<String, Long>>(emptyMap())
    val typing = _typing.asStateFlow()
    /** msgId -> прогрес 0..1 (стиснення, відправка, завантаження) — для відсотків на бульбашці. */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress = _progress.asStateFlow()
    /** Що з цього саме зараз іде мережею, а не стискається: true — відсотки йдуть плавно, false — великими шматками (Firebase, вивантаження). */
    private val _wire = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val wire = _wire.asStateFlow()
    private fun setProgress(id: String, p: Float?, wire: Boolean? = null) {
        _progress.update { if (p == null) it - id else it + (id to p) }
        _wire.update { if (p == null || wire == null) it - id else if (it[id] == wire) it else it + (id to wire) }
    }

    /** chatId -> (вид дії, час): voice | round | photo | file. */
    internal val _activity = MutableStateFlow<Map<String, Pair<String, Long>>>(emptyMap())
    val activity = _activity.asStateFlow()
    private val _presence = MutableStateFlow<Map<String, Presence>>(emptyMap())
    val presence = _presence.asStateFlow()

    private var groupsListener: ListenerRegistration? = null
    @Volatile private var chatsListener: ListenerRegistration? = null
    internal val syncing get() = chatsListener != null
    private val msgListeners = mutableMapOf<String, ListenerRegistration>()   // guard:race-map лише під synchronized(msgListeners)
    private val peerListeners = mutableMapOf<String, ListenerRegistration>()   // guard:race-map лише під synchronized(msgListeners)
    private val processing = Collections.synchronizedSet(mutableSetOf<String>())
    /** Знімки документів (чат, група, профіль): по кожному — строго по черзі й лише найновіший. */
    private val latest = Latest(scope)
    private var heartbeat: Job? = null
    private val beat = Beat { android.os.SystemClock.elapsedRealtime() }
    private val dlMutex = Mutex()

    private val prefs by lazy { app.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var profileReady: Boolean
        get() = prefs.getBoolean("profile_ready", false)
        set(v) { prefs.edit().putBoolean("profile_ready", v).apply() }

    fun init(a: Application) {
        app = a
        db = buildDb(if (inDecoy) DECOY_DB else MAIN_DB)
        // список чатів читаємо, поки екран ще будується: він буде вже в першому кадрі
        scope.launch { runCatching { val d = dao; val r = d.chatRows().first(); if (ua.dvoie.chat.ui.LastRows.get(d) == null) ua.dvoie.chat.ui.LastRows.keep(d, r) } }
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> {
                    foreground = true; ua.dvoie.chat.ui.SoundFx.warm(app, 1_500); Reports.watchMain(true); Reports.flushSoon(); ua.dvoie.chat.ui.AppLock.onForeground(); startHeartbeat(); Live.start(); Quality.opened()
                    // мережа Dvoie: з фону Android 12+ службу не запускає — піднімаємо, щойно застосунок відкрили
                    if (ua.dvoie.chat.data.mesh.Mesh.on.value) ua.dvoie.chat.data.mesh.MeshService.start(app)
                    pauseJob?.cancel()
                    if (uid != null && profileReady) scope.launch { startSync() }   // Firestore піднімається довго — не перед першим кадром
                    // Людина повернулась у застосунок — не чекаємо паузи фонової черги
                    if (uid != null) scope.launch { downloadPending() }
                    // …і не надіслане (зокрема «!» після слабкого інтернету) пробуємо ще раз саме, без кнопки
                    if (uid != null && Net.online.value && ::db.isInitialized) scope.launch { runCatching { resendUnsent() } }
                }
                Lifecycle.Event.ON_STOP -> { foreground = false; Reports.watchMain(false); scope.launch { Quality.closed(); Metrics.flush() }; ua.dvoie.chat.ui.AppLock.onBackground(); goQuiet(); pauseSyncLater() }
                else -> {}
            }
        })
        auth.addAuthStateListener { if (it.currentUser != null && profileReady) { if (foreground) startSync() else startBackground() } }
        // з'явився Wi‑Fi — великі файли, що чекали на нього ([autoLimit]), йдуть одразу
        scope.launch { Net.metered.collect { m -> if (!m && foreground && uid != null) runCatching { downloadPending() } } }
        ua.dvoie.chat.ui.ChatSafety.init(a)
        // Автовидалення: перевіряємо щохвилини, поки процес живий (і одразу після запуску)
        scope.launch { while (true) { runCatching { purgeExpired() }; delay(60_000) } }
        scope.launch { dlMutex.withLock { withFallback(Unit) { dao.stopLoading() } } }
    }

    // ---------------- Код під примусом: «порожній» застосунок ----------------
    // Код під примусом перемикає застосунок на окрему порожню базу (dvoie_decoy.db): переписки не видно ніде —
    // ні в списку, ні в пошуку, ні в помічнику, ні в сповіщеннях. Справжня база лишається на місці; основний код
    // повертає її і переносить туди те, що прийшло за цей час. (Раніше код під примусом стирав усе назавжди —
    // тепер для цього є окремий третій код — «код стирання», AppLock.wipe.)
    private const val MAIN_DB = "dvoie.db"
    private const val DECOY_DB = "dvoie_decoy.db"
    // база зашифрована SQLCipher (DbCrypt): відкрита стара переводиться при першому запуску
    private fun buildDb(name: String) = Room.databaseBuilder(app, AppDb::class.java, name)
        .openHelperFactory(DbCrypt.factory(app, name)).addMigrations(*ALL_MIGRATIONS)
        .addCallback(object : androidx.room.RoomDatabase.Callback() { override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) { DEEP.forEach(db::execSQL) } }).build()
    private var mainDb: AppDb? = null
    // До наступного відкриття цієї ж бази треба закрити попередній екземпляр.
    private var retiringDecoy: AppDb? = null

    @Synchronized
    private fun closeRetired(decoy: AppDb) {
        if (retiringDecoy !== decoy) return
        decoy.close()
        retiringDecoy = null
        app.deleteDatabase(DECOY_DB)
    }
    /** Номер бази: змінюється при вході/виході з режиму під примусом — інтерфейс перепідписується. */
    private val _dbGen = MutableStateFlow(0)
    val dbGen = _dbGen.asStateFlow()
    val inDecoy: Boolean get() = prefs.getBoolean("decoy", false)
    private val session = uuid()
    /** Для якої бази побудовано екрани — щоб пам'ятати разом із ними (поворот, повернення з «Останніх»). Порівнювати — [sameBase]. */
    fun base(): String = "$session|${_dbGen.value}|$inDecoy"
    /** Чи та сама це база. Процес інший (номери почались спочатку) — досить того самого режиму. */
    fun sameBase(was: String): Boolean = was.split('|').let { (s, gen, decoy) -> if (s == session) gen == _dbGen.value.toString() else decoy == inDecoy.toString() }

    @Synchronized
    fun enterDecoy() {
        if (inDecoy) return
        ua.dvoie.chat.call.Radio.forget(); runCatching { ua.dvoie.chat.call.CallManager.hide() }
        retiringDecoy?.let { closeRetired(it) }
        mainDb = db
        app.deleteDatabase(DECOY_DB)
        db = buildDb(DECOY_DB)
        app.getSharedPreferences("backup0", Context.MODE_PRIVATE).edit().clear().commit(); ua.dvoie.chat.ui.Backdrop.forget(app, decoy = true)
        prefs.edit().putBoolean("decoy", true).putString("decoy_of", uid.orEmpty()).commit()
        if (chatsListener != null) { stopSync(); startSync() }
        hideTraces()
        _dbGen.update { it + 1 }
    }

    /** Чия переписка захована під кодом під примусом; порожньо — тоді ще не ввійшли. */
    private val hiddenOwner get() = prefs.getString("decoy_of", "").orEmpty()
    /** Поки код діяв, з акаунта вийшли, і ніхто ще не ввійшов: повертати переписку нікому — чекаємо на власника. */
    val hiddenWaits get() = inDecoy && hiddenOwner.isNotEmpty() && uid == null

    @Synchronized
    fun leaveDecoy(me: String? = uid) {
        if (!inDecoy) return
        val decoy = db
        val main = mainDb ?: buildDb(MAIN_DB).also { mainDb = it }
        // тим часом увійшла інша людина: чужу переписку їй не показуємо — стираємо, як і при звичайному виході з акаунта (знахідка Astra, 24.12.2026)
        if (hiddenOwner.isNotEmpty() && hiddenOwner != me) kotlinx.coroutines.runBlocking { dropHidden(main.dao(), decoy.dao()) }
        // За помилки зберігаємо обидві бази й режим до наступного введення основного коду.
        runCatching {
            kotlinx.coroutines.runBlocking { mergeTemporaryChats(decoy.dao(), main.dao()) }
        }.onFailure { logError("db-merge", it) }.getOrThrow()   // назва йде у звіт: про «порожній» застосунок вона казати не має
        db = main; mainDb = null
        prefs.edit().putBoolean("decoy", false).commit()
        _dbGen.update { it + 1 }
        // заново підписуємось: слухачі віддадуть усе, що чекало на сервері
        if (chatsListener != null) { stopSync(); startSync() }
        retiringDecoy = decoy
        scope.launch { delay(3_000); closeRetired(decoy) }
    }

    /** Захована переписка попередньої людини — разом із файлами: фото й відео, фото груп, печатки. Те, на що вже спирається [now], лишаємо. */
    private suspend fun dropHidden(old: MsgDao, now: MsgDao) {
        val files = old.livePaths() - now.livePaths().toSet(); val seals = old.sealsUsed() - now.sealsUsed().toSet(); val groups = old.chats().map { it.chatId } - now.chats().map { it.chatId }.toSet()
        old.clearMessages(); old.clearChats(); old.clearHeld()
        files.forEach { runCatching { File(it).delete() } }
        seals.forEach { h -> ua.dvoie.chat.ui.Seal.cached(app, h)?.delete() }; ua.dvoie.chat.ui.Backdrop.forget(app, decoy = false)
        File(app.filesDir, "gphoto").listFiles()?.filter { it.name.substringBeforeLast('_') in groups }?.forEach { it.delete() }
        runCatching { coil3.SingletonImageLoader.get(app).diskCache?.clear() }
    }

    /**
     * Код стирання: застосунок як щойно встановлений — без переписки, контактів, ключів, налаштувань і входу.
     * Стирає всі дані застосунку на телефоні й перезапускає його на екран входу. Не повертається.
     */
    fun factoryReset(): Nothing {
        // пуш-токен — з акаунта, щоб сповіщення більше не приходили сюди (не довше 1,5 с)
        runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(1_500) {
                    val me = uid ?: return@withTimeoutOrNull
                    val token = FirebaseMessaging.getInstance().token.await()
                    fs.collection("users").document(me).collection("private").document("fcm")
                        .update("tokens", FieldValue.arrayRemove(token)).await(); prefs.edit().remove("fcm_sent").apply()
                }
            }
        }
        runCatching { stopSync() }
        runCatching { auth.signOut() }
        runCatching { ua.dvoie.chat.media.AudioPlayer.pause() }
        runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }
        runCatching { ua.dvoie.chat.ui.Shortcuts.forget(app, pinned = true) }   // ярлики й канали тримає система, а не папка застосунку
        runCatching { ua.dvoie.chat.ui.Sounds.forgetChannels(app) }
        runCatching { androidx.work.WorkManager.getInstance(app).cancelAllWork() }
        runCatching { db.close() }; runCatching { mainDb?.close() }
        runCatching {
            val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            ks.aliases().toList().forEach { runCatching { ks.deleteEntry(it) } }
        }
        val keep = setOf("lib", "code_cache")
        app.dataDir.listFiles()?.filter { it.name !in keep }?.forEach { runCatching { it.deleteRecursively() } }
        runCatching { app.getExternalFilesDir(null)?.parentFile?.deleteRecursively() }
        runCatching {
            app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                app.startActivity(it)
            }
        }
        Runtime.getRuntime().exit(0)
        throw IllegalStateException()
    }

    /** Прибрати з екрана те, що лишилось від справжньої переписки: сповіщення, кеш картинок у пам'яті, плеєр. */
    private fun hideTraces() {
        // імена й текст у шторці — найперше й одразу: на завантаженому телефоні решта триває, а дивляться саме зараз
        runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }
        ua.dvoie.chat.ui.Window.cover(app)
        runCatching { ua.dvoie.chat.media.AudioPlayer.pause() }
        chatSeen.clear(); ua.dvoie.chat.ui.MediaPrefetch.clear(); ua.dvoie.chat.ui.Spots.clear(); draftsNow.clear(); ua.dvoie.chat.ui.Backdrop.changed()
        // імена й обличчя контактів у системі: ярлики (довгий дотик по значку, «Поділитися») і канали зі своїм звуком. Повернуться самі з основним кодом
        runCatching { ua.dvoie.chat.ui.Shortcuts.forget(app, pinned = false) }
        runCatching { ua.dvoie.chat.ui.Sounds.forgetChannels(app) }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            stopPlaying()
            runCatching { coil3.SingletonImageLoader.get(app).memoryCache?.clear() }
            runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }   // і те, що встигло з'явитись дорогою
        }
    }
    /** Не пауза, а геть: смужка плеєра над списком чатів показує, чиє це голосове, і грає його далі. Лише в головному потоці. */
    private fun stopPlaying() { runCatching { ua.dvoie.chat.media.AudioPlayer.stop() }; runCatching { ua.dvoie.chat.media.RoundPlayer.stop() } }

    /** Стерти повідомлення, у яких минув час автовидалення (у кожному чаті — свій). */
    suspend fun purgeExpired() {
        val now = System.currentTimeMillis()
        ua.dvoie.chat.ui.ChatSafety.ttl.toMap().forEach { (chatId, ms) ->
            if (ms <= 0) return@forEach
            val before = now - ms
            dao.expiringPaths(chatId, before).forEach { runCatching { File(it).delete() } }
            dao.expire(chatId, before)
        }
        if (!inDecoy) Halves.ids(app).forEach { if (dao.msg(it)?.deleted != false) Halves.erase(app, it) }
    }

    /** Автовидалення в чаті — для обох. */
    fun setChatTtl(chatId: String, ms: Long) = scope.launch {
        Metrics.count("ttl")
        withContext(Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(chatId, ms) }
        runCatching { purgeExpired() }
        sendControl(chatId, JSONObject().put("k", "ttl").put("ms", ms))
    }

    /** Заборона скріншотів у чаті — для обох. */
    /** «Знову на зв'язку»: сказати близьким (чати з перепискою за останні 30 днів), що я повернувся після [gap] мс без зв'язку. */
    fun announceBack(gap: Long) = scope.launch {
        if (uid == null || !::db.isInitialized) return@launch
        val since = System.currentTimeMillis() - 30 * 86_400_000L
        dao.chats().filter { !it.isGroup && (dao.lastTs(it.chatId) ?: 0L) > since }.forEach { ch ->
            sendControl(ch.chatId, JSONObject().put("k", "back").put("gap", gap).put("at", System.currentTimeMillis()))
        }
        Metrics.count("back_online")
    }

    fun setChatSecure(chatId: String, on: Boolean) = scope.launch {
        Metrics.count("no_shots")
        withContext(Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applySecure(chatId, on) }
        sendControl(chatId, JSONObject().put("k", "secure").put("on", on))
    }

    /**
     * Екстрене стирання на цьому телефоні: уся переписка, медіа, кеші картинок, чернетки й сповіщення.
     * Акаунт і ключі шифрування лишаються — нові повідомлення прийматимуться як звичайно.
     */
    suspend fun wipeLocal() {
        runCatching { ua.dvoie.chat.media.AudioPlayer.pause() }
        // Під кодом під примусом файли, нагадування й конверти в цих самих теках — справжні, заховані: тут стираємо лише своє (24.12.2026)
        val decoy = inDecoy
        if (decoy) dao.livePaths().forEach { runCatching { File(it).delete() } }
        dao.clearMessages()
        dao.clearHeld()
        dao.clearDrafts()
        ua.dvoie.chat.call.Radio.forget()
        if (!decoy) {
            Reminders.wipeChats(app)   // «нагадати про повідомлення» показало б стертий текст (24.12.2026)
            ua.dvoie.chat.data.mesh.Mesh.forgetOwn(); ua.dvoie.chat.ui.Backdrop.forget(app)
            Media.dir(app).deleteRecursively()
        }
        // кеш картинок чистимо через сам завантажувач (він тримає папку відкритою), решту кешу — повністю
        runCatching { coil3.SingletonImageLoader.get(app).diskCache?.clear() }
        dropCaches()
    }

    private suspend fun dropCaches() {
        app.cacheDir.listFiles()?.filter { it.name != "image_cache" }?.forEach { runCatching { it.deleteRecursively() } }
        ua.dvoie.chat.ui.MediaPrefetch.clear()
        // і те, що екрани тримають у пам'яті «для першого кадру»: інакше після стирання чи виходу на мить видно колишні чати
        chatSeen.clear(); ua.dvoie.chat.ui.LastRows.clear(); ua.dvoie.chat.ui.CardPics.clear(); ua.dvoie.chat.ui.Seal.forget(); ua.dvoie.chat.ui.Spots.clear(); draftsNow.clear()
        withContext(Dispatchers.Main) {
            stopPlaying()
            runCatching { coil3.SingletonImageLoader.get(app).memoryCache?.clear() }
            runCatching { androidx.core.app.NotificationManagerCompat.from(app).cancelAll() }
        }
    }

    /** Помилка, після якої застосунок працює далі: звіт розробнику й копія в приватному розділі акаунта (users/{uid}/private/err_*). */
    private val lastLogged = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun logError(where: String, e: Throwable) {
        Log.w(TAG, where, e)
        if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) return   // роботу скасовано навмисно (закрили екран, система спинила фонове) — це не помилка
        val key = where + "|" + e.toString().take(120)
        val now = System.currentTimeMillis()
        val prev = lastLogged[key]
        if (prev != null && now - prev < 10 * 60_000L) return
        lastLogged[key] = now
        // розробнику — без імені й акаунта; немає мережі чи входу — зачекає на телефоні (Reports)
        Reports.add(Reports.ERR, where, e.toString(), e.stackTraceToString(), own = e is Tech)
        val me = uid ?: return
        if (!Reports.enabled.value) return
        runCatching {
            fs.collection("users").document(me).collection("private").document("err_" + System.currentTimeMillis())
                .set(
                    mapOf(
                        // теж очищене: текст винятку може нести розшифроване, а цей розділ лежить на сервері
                        "where" to where, "msg" to Diag.scrub(e.toString(), e is Tech),
                        "stack" to Diag.scrub(e.stackTraceToString(), e is Tech).take(4000),
                        "ts" to System.currentTimeMillis(),
                        "device" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                        "sdk" to android.os.Build.VERSION.SDK_INT,
                    )
                )
        }
    }

    /** До 2.23.1 текст помилок у приватному розділі не очищався й міг містити уривок повідомлення: старі записи один раз стираємо. */
    private suspend fun wipeOldErrors(me: String) {
        if (prefs.getBoolean("trace_wiped", false)) return
        runCatching {
            val docs = fs.collection("users").document(me).collection("private").get(com.google.firebase.firestore.Source.SERVER).await()
                .documents.filter { it.id.startsWith("err_") || it.id.startsWith("stats_") }   // stats_<день> старих версій: серед лічильників був і день, коли вводили код під примусом
            for (part in docs.chunked(400)) fs.batch().also { b -> part.forEach { b.delete(it.reference) } }.commit().await()
            prefs.edit().putBoolean("trace_wiped", true).remove("err_wiped").apply()
        }
    }

    /** Діагностика доставки (users/{uid}/private/diag), щоб бачити, чи доходять пуші. */
    fun diag(field: String, extra: Map<String, Any?> = emptyMap()) {
        val me = uid ?: return
        // те саме (напр. «lastPush» на кожен пуш, «health» на кожен старт процесу) — не частіше разу на 6 годин
        val sig = extra.toString().hashCode()
        val now = System.currentTimeMillis()
        if (prefs.getInt("diag_h_$field", 0) == sig && now - prefs.getLong("diag_t_$field", 0L) < 6 * 3_600_000L) return
        prefs.edit().putInt("diag_h_$field", sig).putLong("diag_t_$field", now).apply()
        runCatching {
            fs.collection("users").document(me).collection("private").document("diag").set(
                mapOf(field to (extra + mapOf("ts" to System.currentTimeMillis(),
                    "device" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}", "sdk" to android.os.Build.VERSION.SDK_INT))),
                SetOptions.merge()
            )
        }
    }

    fun uuid() = UUID.randomUUID().toString().replace("-", "")
    /** Документ чату: особистий — chats/{id}, група — groups/{id}. */
    internal fun chatRef(chatId: String) = fs.collection(if (Groups.isGroupId(chatId)) "groups" else "chats").document(chatId)
    private fun aad(chatId: String, from: String, to: String, id: String) = "$chatId|$from|$to|$id".toByteArray()

    // ---------------- Геолокація ----------------

    /** chatId -> жива позиція співрозмовника. */
    private val _live = MutableStateFlow<Map<String, ua.dvoie.chat.geo.Geo.Live>>(emptyMap())
    val live = _live.asStateFlow()
    /** chatId -> до якого часу Я транслюю свою позицію. */
    private val _myLive = MutableStateFlow<Map<String, Long>>(emptyMap())
    val myLive = _myLive.asStateFlow()

    private fun liveAad(chatId: String, from: String) = "$chatId|live|$from".toByteArray()

    /** Разова геопозиція: звичайне зашифроване повідомлення. */
    fun sendLocation(chatId: String, lat: Double, lng: Double, acc: Float, once: Boolean = onceFor(chatId)) = scope.launch {
        Metrics.count("geo_here")
        val m = Msg(uuid(), chatId, true, "location", "$lat,$lng,$acc", stamp(chatId), 0, once = once)
        dao.insert(m)
        deliver(m)
    }

    /** Обране на мапі місце (не «де я»): «lat,lng,0,p» — старі версії читають перші два числа як звичайну точку. */
    fun sendPlace(chatId: String, lat: Double, lng: Double, once: Boolean = onceFor(chatId)) = scope.launch {
        Metrics.count("geo_place")
        val m = Msg(uuid(), chatId, true, "location", "$lat,$lng,0,p", stamp(chatId), 0, once = once)
        dao.insert(m)
        deliver(m)
    }

    /** Почати «маячок» на N хвилин: повідомлення в чаті + фоновий сервіс. */
    fun startLive(chatId: String, minutes: Int) = scope.launch {
        Metrics.count("geo_live")
        val until = System.currentTimeMillis() + minutes * 60_000L
        _myLive.update { it + (chatId to until) }
        // Служба — першою, поки застосунок ще на екрані: натиснули й одразу відкрили навігатор — з фону Android її вже не дозволить,
        // і співрозмовник бачив би застиглу точку. Один сервіс на всі чати; у сповіщенні — найпізніший кінець
        ua.dvoie.chat.geo.LiveLocationService.start(app, _myLive.value.values.max())
        ua.dvoie.chat.geo.Geo.current(app)?.takeIf { ua.dvoie.chat.geo.Geo.age(it) < ua.dvoie.chat.geo.Geo.STALE }?.let { pushLive(chatId, it.latitude, it.longitude, it.accuracy, until) }   // давнє «останнє відоме» — не «наживо»
        if (_myLive.value[chatId] != until) return@launch   // поки шукали місце (до 15 с), натиснули «Зупинити»
        val m = Msg(uuid(), chatId, true, "live", until.toString(), stamp(chatId), 0)
        dao.insert(m)
        deliver(m)
    }

    /** Оновити живу позицію (шифротекст у документі чату — Google координат не бачить). */
    suspend fun pushLive(chatId: String, lat: Double, lng: Double, acc: Float, until: Long) {
        val me = uid ?: return
        val chat = dao.chat(chatId) ?: return
        if (Trust.blocked(chat.peerUid)) return
        val plain = JSONObject().put("lat", lat).put("lng", lng).put("acc", acc.toDouble()).put("ts", System.currentTimeMillis()).put("until", until)
        val s = Crypto.seal(plain.toString().toByteArray(), Crypto.b64d(chat.peerKey), liveAad(chatId, me))
        if (_myLive.value[chatId] != until) return   // щойно зупинили: точка після «прибрати» лишила б у співрозмовника застигле «наживо»
        runCatching {
            // без мережі запис чекає в черзі Firestore — нам його чекати не можна
            kotlinx.coroutines.withTimeoutOrNull(5_000) { fs.collection("chats").document(chatId).update("live.$me", mapOf("eph" to s.eph, "iv" to s.iv, "ct" to s.ct)).await() }
        }
    }

    fun stopLive(chatId: String) = scope.launch {
        val me = uid ?: return@launch
        _myLive.update { it - chatId }
        // зупиняємо лише цей чат: сервіс вимикається, коли не лишилось жодного активного
        val now = System.currentTimeMillis()
        val rest = _myLive.value.values.filter { it > now }
        if (rest.isEmpty()) ua.dvoie.chat.geo.LiveLocationService.stop(app) else ua.dvoie.chat.geo.LiveLocationService.start(app, rest.max())
        runCatching { fs.collection("chats").document(chatId).update("live.$me", FieldValue.delete()).await() }
    }

    fun isSharingLive(chatId: String) = (_myLive.value[chatId] ?: 0L) > System.currentTimeMillis()

    // ---------- «Зараз грає»: музика (np) та гра (gm) — шифровано для партнера ----------
    private fun actAad(chatId: String, field: String, from: String) = "$chatId|$field|$from".toByteArray()

    suspend fun pushActivity(chatId: String, field: String, j: JSONObject?) {
        val me = uid ?: return
        if (Groups.isGroupId(chatId)) return   // «Зараз грає» — лише в особистих чатах
        val ref = fs.collection("chats").document(chatId)
        if (j == null) { ref.update("$field.$me", FieldValue.delete()).orLater(); return }
        val chat = dao.chat(chatId) ?: return
        if (Trust.blocked(chat.peerUid) || Blocks.isBlocked(chat.peerUid)) return
        val s = Crypto.seal(j.toString().toByteArray(), Crypto.b64d(chat.peerKey), actAad(chatId, field, me))
        ref.update("$field.$me", mapOf("eph" to s.eph, "iv" to s.iv, "ct" to s.ct)).orLater()
    }

    suspend fun setActivityFlag(chatId: String, field: String, on: Boolean) {
        val me = uid ?: return
        if (Groups.isGroupId(chatId)) return
        fs.collection("chats").document(chatId).update("$field.$me", on).orLater()
    }

    suspend fun requestMusic(chatId: String) = sendControl(chatId, JSONObject().put("k", "npreq"))

    /** «Дотик»: ритм тапів (паузи між ними, мс) — у співрозмовника завібрує так само. true — пішло (чи чекає в черзі Firestore). */
    fun sendBuzz(chatId: String, gaps: List<Long>): kotlinx.coroutines.Deferred<Boolean> = scope.async {
        Metrics.count("buzz")
        sendControl(chatId, JSONObject().put("k", "buzz").put("g", gaps.take(40).joinToString(",")))
    }

    private suspend fun onActivityFields(chatId: String, peer: String, d: DocumentSnapshot) {
        val chat = dao.chat(chatId) ?: return
        fun read(field: String): ua.dvoie.chat.music.Music.Track? {
            val raw = (d.get(field) as? Map<*, *>)?.get(peer) as? Map<*, *> ?: return null
            return runCatching {
                ua.dvoie.chat.music.Music.Track.from(JSONObject(String(Crypto.open(raw["eph"] as String, raw["iv"] as String, raw["ct"] as String,
                    Crypto.b64d(chat.peerKey), actAad(chatId, field, peer)))))
            }.getOrNull()
        }
        val np = read("np"); val gm = read("gm")
        val on = ((d.get("npOn") as? Map<*, *>)?.get(peer) as? Boolean) == true
        withContext(Dispatchers.Main) {
            val M = ua.dvoie.chat.music.Music
            if (np != null) M.peerTrack[chatId] = np else M.peerTrack.remove(chatId)
            if (gm != null) M.peerGame[chatId] = gm else M.peerGame.remove(chatId)
            M.peerSharing[chatId] = on
        }
    }

    private suspend fun onLiveField(chatId: String, peer: String, d: DocumentSnapshot) {
        val raw = (d.get("live") as? Map<*, *>)?.get(peer) as? Map<*, *>
        if (raw == null) { _live.update { it - chatId }; return }
        val chat = dao.chat(chatId) ?: return
        runCatching {
            val j = JSONObject(String(Crypto.open(raw["eph"] as String, raw["iv"] as String, raw["ct"] as String,
                Crypto.b64d(chat.peerKey), liveAad(chatId, peer))))
            val l = ua.dvoie.chat.geo.Geo.Live(j.getDouble("lat"), j.getDouble("lng"), j.optDouble("acc", 0.0).toFloat(), j.getLong("ts"), j.getLong("until"))
            _live.update { it + (chatId to l) }
        }
    }

    // ---------------- Мій профіль і аватарка ----------------

    private val _me = MutableStateFlow<Profile?>(null)
    val me = _me.asStateFlow()

    suspend fun refreshMe() { runCatching { myProfile()?.let { _me.value = it } } }

    /** Своя аватарка: квадрат 512 px, JPEG — у сховище avatars/{uid}.jpg. Фото з Google більше не використовується. */
    suspend fun setAvatar(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val u = uid ?: return@withContext false
        runCatching {
            val cr = app.contentResolver
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (minOf(o.outWidth, o.outHeight) / (s * 2) >= 512) s *= 2
            var b = cr.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = s }) }!!
            val rot = runCatching { cr.openInputStream(uri)!!.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } }.getOrDefault(0)
            if (rot != 0) b = android.graphics.Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(rot.toFloat()) }, true)
            val side = minOf(b.width, b.height)
            b = android.graphics.Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
            if (side > 512) b = android.graphics.Bitmap.createScaledBitmap(b, 512, 512, true)
            val bytes = java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
            val ref = st.reference.child("avatars/${u}_${System.currentTimeMillis()}.jpg")
            ref.putBytes(bytes, com.google.firebase.storage.StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
            val url = ref.downloadUrl.await().toString()
            val old = fetchProfile(u)?.photos.orEmpty()   // не прочитали — краще помилка, ніж мовчки стерти попередні фото
            val list = (listOf(url) + old).distinct().take(8)
            fs.collection("users").document(u).update(mapOf("photo" to url, "photos" to list)).await()
            refreshMe()
            true
        }.getOrElse { logError("avatar", it); false }
    }

    /** Прибрати одне фото з каруселі (або всі старого формату). false — не вийшло (немає зв'язку), нічого не змінено. */
    suspend fun removeAvatar(url: String? = null): Boolean {
        val u = uid ?: return false
        // Профілю не прочитали — не пишемо нічого: порожній перелік стер би ВСІ фото, щойно з'явиться мережа
        val cur = (runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000) { fetchProfile(u) } }.getOrNull() ?: return false).photos
        val target = url ?: cur.firstOrNull() ?: return true
        val rest = cur.filter { it != target }
        runCatching { fs.collection("users").document(u).update(mapOf("photo" to rest.firstOrNull(), "photos" to rest)).orLater() }.onFailure { logError("avatar", it); return false }
        runCatching { com.google.firebase.Firebase.storage.getReferenceFromUrl(target).delete().orLater() }   // після профілю: інакше в ньому лишалась би адреса файла, якого вже немає
        refreshMe()
        return true
    }

    // ---------------- Чат: очищення історії ----------------

    /** Закріпити (або відкріпити, msgId = null) повідомлення в обох. */
    /** Закріпити / відкріпити (msgId = null — відкріпити все). Синхронізується з співрозмовником. */
    fun pin(chatId: String, msgId: String?, on: Boolean = true) = scope.launch {
        if (on) Metrics.count("pin")
        withContext(Dispatchers.Main) { if (msgId == null) ua.dvoie.chat.ui.Prefs.setPin(chatId, null) else ua.dvoie.chat.ui.Prefs.setPinned(chatId, msgId, on) }
        sendControl(chatId, JSONObject().put("k", "pin").put("target", msgId ?: "").apply { if (msgId != null) put("on", on) })
    }

    /** [erased] — щойно на цьому телефоні стерто, до мережі: лише тоді чат можна ховати зі списку (раніше за стирання — і будь-яка зміна списку вертала його). */
    fun clearHistory(chatId: String, forBoth: Boolean, erased: suspend () -> Unit = {}) = scope.launch {
        if (forBoth && waitsTrust(chatId)) return@launch
        val at = maxOf(System.currentTimeMillis(), dao.newestTs(chatId) ?: 0L)   // годинники різні: усе, що я тут бачив, має зникнути й там
        eraseHistory(chatId); erased()
        if (forBoth) sendControl(chatId, JSONObject().put("k", "clear").put("at", at))
    }

    // ---------------- Профіль ----------------

    data class Profile(val uid: String, val name: String, val username: String, val photo: String?, val key: String, val photos: List<String> = emptyList(),
                       val sig: Map<*, *>? = null, val vc: Int = 0, val keySig: String? = null, val cloud: Boolean = false) {
        /** Ключ особи Signal, який показує сервер. */
        fun identity(): ByteArray? = (sig?.get("id") as? String)?.let { runCatching { Crypto.b64d(it) }.getOrNull() }
    }

    /** Адреса картинки від іншої людини — лише з довірених місць ([Trust.safeImage]); локальний сервер — для перевірок. */
    private fun image(url: String?): String? = if (ua.dvoie.chat.DvoieApp.emu) url else Trust.safeImage(url, bucket)
    internal val bucket: String by lazy { st.reference.bucket }

    private fun DocumentSnapshot.toProfile() = Profile(
        id, getString("name") ?: "", getString("username") ?: "", image(getString("photo")), getString("key") ?: "",
        (get("photos") as? List<*>)?.filterIsInstance<String>()?.mapNotNull { image(it) }?.takeIf { it.isNotEmpty() } ?: listOfNotNull(image(getString("photo"))),
        get("sig") as? Map<*, *>,
        (getLong("vc") ?: 0L).toInt(),
        getString("keySig"),
        getBoolean("cf") == true,
    )

    suspend fun fetchProfile(u: String, server: Boolean = false): Profile? {
        val d = fs.collection("users").document(u).get(if (server) com.google.firebase.firestore.Source.SERVER else com.google.firebase.firestore.Source.DEFAULT).await()
        return if (d.exists()) d.toProfile() else null
    }

    suspend fun myProfile(): Profile? = uid?.let { fetchProfile(it) }

    /** Чи вільний нікнейм (або вже мій); null — не дізналися (немає мережі). Одне читання. */
    suspend fun nickFree(name: String): Boolean? {
        val me = uid ?: return null; val low = name.trim().removePrefix("@").lowercase()
        if (!Regex("^[a-z0-9_]{3,24}$").matches(low)) return false
        return kotlinx.coroutines.withTimeoutOrNull(5_000) {
            try { fs.collection("usernames").document(low).get(com.google.firebase.firestore.Source.SERVER).await().let { !it.exists() || it.getString("uid") == me } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        }
    }

    /**
     * Вхід з уже наявним профілем. Якщо перед тим просили видалити акаунт, а сервер ще не стер (раз на добу), — людина повернулась:
     * знімаємо запит (інакше вночі зник би вже живий акаунт) і повертаємо собі нікнейм, який видалення одразу звільнило.
     */
    suspend fun comeBack(p: Profile) {
        val u = uid ?: return
        runCatching {
            val req = fs.collection("users").document(u).collection("private").document("delete_request")
            if (!req.get().await().exists()) return
            req.delete().await()
            val name = fs.collection("usernames").document(p.username.lowercase())
            if (!name.get().await().exists()) claim(name, u)
        }.onFailure { logError("come-back", it) }
    }

    /**
     * Закріпити вільний нікнейм за собою; false — його щойно зайняв інший. Відповідь сервера губиться дорогою — бібліотека пише вдруге, а змінювати готове ім'я правила
     * не дають нікому: людина бачила «Сервер відхилив запит», хоча ім'я вже було її. Тож відмову перевіряємо, як у [butDone]: чиє воно.
     */
    private suspend fun claim(ref: com.google.firebase.firestore.DocumentReference, me: String): Boolean = try { ref.set(mapOf("uid" to me)).await(); true }
    catch (e: Exception) { if (!denied(e)) throw e; (ref.get(com.google.firebase.firestore.Source.SERVER).await().getString("uid") ?: throw e) == me }

    /** Повертає текст помилки або null, якщо все добре. */
    suspend fun saveProfile(name: String, username: String): String? {
        val u = uid ?: return L("Ви не увійшли")
        val clean = username.trim().removePrefix("@")
        val lower = clean.lowercase()
        if (name.isBlank()) return L("Вкажіть ім'я")
        if (!Regex("^[a-z0-9_]{3,24}$").matches(lower)) return L("Нікнейм: 3–24 символи, латиниця, цифри або _")
        return try { kotlinx.coroutines.withTimeoutOrNull(30_000) {
            val ref = fs.collection("usernames").document(lower)
            val existing = ref.get().await()
            if (existing.exists() && existing.getString("uid") != u) return@withTimeoutOrNull L("Цей нікнейм уже зайнятий")
            val old = fs.collection("users").document(u).get().await().getString("usernameLower")
            if (!existing.exists() && !claim(ref, u)) return@withTimeoutOrNull L("Цей нікнейм уже зайнятий")
            fs.collection("users").document(u).set(
                mapOf(
                    "name" to name.trim(),
                    "username" to clean,
                    "usernameLower" to lower,
                    "online" to true,
                    "lastSeen" to System.currentTimeMillis(),
                ) + myKeys(u),
                SetOptions.merge()
            ).await()
            // старий звільняємо аж тепер: обірвалось би раніше — у профілі лишився б нікнейм, який уже може зайняти інший
            if (old != null && old != lower) runCatching { fs.collection("usernames").document(old).delete().orLater() }
            profileReady = true
            runCatching { publishEmail(u) }
            refreshMe()
            startSync()
            ""
        }.let { if (it == null) L("Сервер не відповідає. Перевірте інтернет і спробуйте ще раз.") else it.ifEmpty { null } }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            Log.w(TAG, "saveProfile", e)
            human(e, "profile")
        }
    }

    /** Пошта в пошуку — лише відбитком SHA-256: знайти людину може той, хто вже знає її адресу, а зібрати адреси з профілів — ніхто. */
    private fun emailId(email: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(email.trim().lowercase(java.util.Locale.ROOT).toByteArray()).joinToString("") { "%02x".format(it) }

    /** Записати відбиток своєї пошти й прибрати саму адресу з профілю (старі версії клали її туди відкрито). */
    private suspend fun publishEmail(me: String) {
        val email = auth.currentUser?.email ?: return
        val id = emailId(email)
        if (prefs.getString("email_pub", null) == "$me|$id") return
        fs.collection("emails").document(id).set(mapOf("uid" to me)).await()
        fs.collection("users").document(me).update("emailLower", FieldValue.delete()).await()
        prefs.edit().putString("email_pub", "$me|$id").apply()
    }

    /** Лише із сервера: кеш без зв'язку повертав порожньо, і людині пропонували «запросити» того, хто вже тут. Немає відповіді — помилка. */
    suspend fun search(q: String): List<Profile> = kotlinx.coroutines.withTimeoutOrNull(12_000) {
        // Застосунок щойно з фону: з'єднання Firestore ще піднімається й перші секунди відмовляє одразу. Мережа є — пробуємо ще, а не «немає зв'язку»
        while (true) try { return@withTimeoutOrNull find(q) } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE || !Net.online.value) throw e
            delay(700)
        }
        @Suppress("UNREACHABLE_CODE") emptyList<Profile>()
    } ?: throw java.io.IOException("search timeout")

    private suspend fun find(q: String): List<Profile> {
        val server = com.google.firebase.firestore.Source.SERVER
        val me = uid ?: return emptyList()
        // «оля_к» — те саме, що «olya_k»: нікнейми лише латиницею, а розкладку забувають перемкнути
        val s = q.trim().lowercase().removePrefix("@").let { if ('@' in it) it else ua.dvoie.chat.ui.Nick.clean(it).lowercase() }
        if (s.length < 3) return emptyList()
        val users = fs.collection("users")
        val out = LinkedHashMap<String, Profile>()
        if ('@' in s) {
            fs.collection("emails").document(emailId(s)).get(server).await().getString("uid")?.let { u -> fetchProfile(u)?.let { out[u] = it } }
            // хто ще на старій версії — пошта поки в профілі
            if (out.isEmpty()) users.whereEqualTo("emailLower", s).limit(5).get(server).await().documents.forEach { out[it.id] = it.toProfile() }
        }
        users.whereGreaterThanOrEqualTo("usernameLower", s).whereLessThan("usernameLower", s + "")
            .limit(10).get(server).await().documents.forEach { out[it.id] = it.toProfile() }
        return out.values.filter { it.uid != me }
    }

    // ---------------- Чати ----------------

    /** Людина за точним нікнеймом (посилання, QR); null — такої немає. Без зв'язку — виняток. */
    suspend fun byNick(nick: String): Profile? = kotlinx.coroutines.withTimeoutOrNull(12_000) {
        // щойно з фону Firestore перші секунди відмовляє одразу — саме так і відкривають посилання (як і в [search])
        while (true) try {
            val d = fs.collection("usernames").document(nick.lowercase()).get(com.google.firebase.firestore.Source.SERVER).await()
            return@withTimeoutOrNull listOf(d.getString("uid")?.let { fetchProfile(it, server = true) })
        } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE || !Net.online.value) throw e
            delay(700)
        }
        @Suppress("UNREACHABLE_CODE") emptyList<Profile?>()
    }.let { (it ?: throw java.io.IOException("invite timeout"))[0] }

    /** Запропонувати відновлення з копії: акаунт не новий, а листування на телефоні немає. Знімають «Копії немає» або саме відновлення. */
    val restoreOffer by lazy { androidx.compose.runtime.mutableStateOf(prefs.getBoolean("restore_offer", false)) }
    fun offerRestore(on: Boolean) { if (restoreOffer.value != on) { prefs.edit().putBoolean("restore_offer", on).apply(); restoreOffer.value = on } }

    fun chatIdWith(peer: String): String {
        val a = listOf(uid!!, peer).sorted()
        return a[0] + "_" + a[1]
    }

    suspend fun openChatWith(p: Profile): String {
        val id = chatIdWith(p.uid); withContext(Dispatchers.Main) { ua.dvoie.chat.ui.Prefs.setGone(id, false) }   // чат колись прибрали зі списку, а тепер відкрили знову
        val members = listOf(uid!!, p.uid).sorted()
        // без мережі запис чекає в черзі Firestore — людину не тримаємо: чат відкриється, повідомлення підуть, коли буде зв'язок
        kotlinx.coroutines.withTimeoutOrNull(4_000) { fs.collection("chats").document(id).set(mapOf("members" to members), SetOptions.merge()).await() }
        // чат уже є — лише оновити профіль: перезапис мовчки прийняв би й підмінений ключ
        if (dao.chat(id) != null) onPeerProfile(id, p)
        else Trust.check(p, null).let { (box, good) -> dao.upsertChat(Chat(id, p.uid, p.name, p.username, p.photo, box ?: "", keyChanged = !good, alias = ownName(id))) }
        startSync()
        return id
    }

    internal suspend fun ensureChat(chatId: String, peer: String): Chat? {
        dao.chat(chatId)?.let { return it }
        val p = fetchProfile(peer) ?: return null
        val (box, good) = Trust.check(p, null)
        dao.insertChat(Chat(chatId, p.uid, p.name, p.username, p.photo, box ?: "", keyChanged = !good, alias = ownName(chatId)))
        return dao.chat(chatId)
    }

    /** Перевіряємо, чи не змінився ключ співрозмовника (захист від підміни). */
    internal suspend fun onPeerProfile(chatId: String, p: Profile) {
        val c = dao.chat(chatId) ?: return
        val was = Trust.blocked(p.uid)
        val (box, good) = Trust.check(p, c.peerKey)
        // без змін не пишемо: профіль приходить на кожне «я онлайн» (раз на 2 хв від кожного), і список чатів щоразу перераховувався
        dao.editChat(chatId) { it.copy(realName = p.name, peerUsername = p.username, peerPhoto = p.photo,
            peerKey = box ?: it.peerKey, keyChanged = it.keyChanged || !good, verified = it.verified && good) }
        if (Trust.blocked(p.uid)) Trust.alert(chatId, p.uid)
        else if (was) scope.launch { afterTrust() }   // у профілі знову відомий ключ — те, що чекало, може йти
    }

    /** Як я записав цю людину раніше: чат міг зникнути разом з виходом з акаунта. Під кодом під примусом — не кажемо. */
    private fun ownName(chatId: String) = if (inDecoy) null else ua.dvoie.chat.ui.Prefs.aliasOf(chatId)

    /** Своє ім'я для людини: «Мама», а не «Natalia K.» з її профілю. null чи порожнє — знову як у профілі. Лише на цьому телефоні (і в копії). */
    fun rename(chatId: String, name: String?) = scope.launch {
        val n = name?.trim()?.take(60)?.ifEmpty { null }
        dao.editChat(chatId) { it.copy(alias = n?.takeIf { x -> x != it.realName }) }; Metrics.count("rename")
        if (!inDecoy) ua.dvoie.chat.ui.Prefs.setAlias(chatId, dao.chat(chatId)?.alias)
    }

    /** Коди збіглися. [shown] — новий ключ, який людина звіряла (null — ключ не змінювався). */
    suspend fun setVerified(chatId: String, shown: ByteArray? = null): Boolean {
        val c = dao.chat(chatId) ?: return false
        if ((shown != null || c.keyChanged) && !Trust.accept(c.peerUid, shown)) return false
        dao.editChat(chatId) { it.copy(verified = true, keyChanged = false) }
        return true
    }

    /** Новий ключ підтверджено: надіслати те, що чекало, і забрати те, що чекало на сервері. */
    internal fun afterTrust() {
        InboxWorker.enqueue(app)   // і якщо зв'язок зникне або застосунок закриють — конверти, що чекали, заберемо
        scope.launch { syncInbox() }
        scope.launch { resendUnsent() }
    }

    /** Групове повідомлення — лише тій людині, якій воно ще не пішло. */
    private val onlyTo = java.util.concurrent.ConcurrentHashMap<String, String>()
    internal suspend fun redeliver(m: Msg, uid: String): Boolean {
        if (m.status < 1 || !Groups.isGroupId(m.chatId)) return m.status != 0   // ще не пішло нікому — піде звичайною дорогою
        if (Groups.membersOf(m.chatId).none { it.uid == uid }) return true
        if (!claimSend(m.id)) return false
        onlyTo[m.id] = uid
        // файл групи сервер прибирає через 14 днів — пізньому отримувачеві вивантажуємо наново
        val again = if (m.remotePath != null && System.currentTimeMillis() - m.ts > 12 * 86_400_000L && m.localPath?.let { File(it).exists() } == true) m.copy(remotePath = null, mediaKey = null) else m
        return try { deliverOnce(again).also { dao.setStatus(m.id, m.status) } && !Trust.blocked(uid) } finally { onlyTo.remove(m.id); releaseSend(m.id) }
    }

    /** Чернетка, яку ще пишуть у базу: повернулися в чат за мить — вона вже тут (01.01.2027: поле було порожнє, а наступний вихід стирав і запис). */
    private val draftsNow = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun keepDraft(chatId: String, text: String) { draftsNow[chatId] = text; scope.launch { try { saveDraft(chatId, draftsNow[chatId] ?: text) } finally { draftsNow.remove(chatId, text) } } }
    suspend fun draftOf(chatId: String): String? = draftsNow[chatId] ?: dao.chat(chatId)?.draft
    suspend fun saveDraft(chatId: String, text: String) {
        dao.chat(chatId)?.let { if (it.draft.orEmpty() != text) dao.setDraft(chatId, text.ifEmpty { null }) }
    }

    // ---------------- Синхронізація ----------------

    // Живі слухачі Firestore — лише поки застосунок на екрані (і ще [SYNC_GRACE] після згортання). Кожне ввімкнення —
    // це 20–30 платних читань, а процес у фоні будить кожен пуш; до того ж згорнутий застосунок Android «заморожує»,
    // тож слухачі там однаково мовчать. У фоні повідомлення приносить пуш ([fetchAndProcess]), страхують InboxWorker і LinkWorker.
    private const val SYNC_GRACE = 3 * 60_000L
    private var pauseJob: Job? = null
    /** Слухачі ввімкнено. */
    val synced: Boolean get() = chatsListener != null

    private fun pauseSyncLater() {
        pauseJob?.cancel()
        pauseJob = scope.launch {
            delay(SYNC_GRACE)
            while (ua.dvoie.chat.call.CallManager.busy || ua.dvoie.chat.call.Radio.chat != null) delay(15_000)   // під час дзвінка й рації слухачі потрібні
            pauseSync()
        }
    }

    /** Застосунок згорнуто: слухачів вимикаємо (на екран повернувся, поки чекали, — ні). */
    @Synchronized
    internal fun pauseSync() {
        if (foreground || chatsListener == null) return
        Log.d(TAG, "слухачі: вимкнено, застосунок згорнуто")
        stopSync()
        Groups.forgetServer()   // склад груп із сервера далі не оновлюється — надсилання у фоні спитає свіжий
        scope.launch { listenAwaited() }
    }

    // ---- Акаунт відкрили на іншому телефоні ----
    // Ключі в профілі одні: чинний той телефон, де Dvoie відкривали останнім. Старий телефон у фоні мовчить: не переписує ключі назад
    // і не чіпає чужих конвертів — інакше контакти бачили б «ключ змінився» й довірились би не тому телефону (рев'ю 22.12.2026).
    private val displaced get() = prefs.getBoolean("displaced", false)

    /** У профілі вже інша особа Signal, а моя — та сама, яку я публікував (а не щойно створена заново на цьому телефоні). */
    private fun isDisplaced(p: Profile): Boolean {
        val mine = ua.dvoie.chat.signal.Sig.myIdentity() ?: return false
        val there = p.identity() ?: return false
        return !there.contentEquals(mine) && (prefs.getString("pub_id", null) ?: Crypto.b64e(mine)) == Crypto.b64e(mine)
    }

    /** Поступитись: пуші сюди більше не потрібні. Відкриють Dvoie тут — [startSync] поверне все. */
    private suspend fun standDown() {
        Log.d(TAG, "акаунт відкрито на іншому телефоні — у фоні мовчимо")
        prefs.edit().putBoolean("displaced", true).remove("fcm_sent").commit()
        stopSync(); Groups.forgetServer()
        val me = uid ?: return
        runCatching {
            kotlinx.coroutines.withTimeoutOrNull(10_000) {
                val token = FirebaseMessaging.getInstance().token.await()
                fs.collection("users").document(me).collection("private").document("fcm").update("tokens", FieldValue.arrayRemove(token)).await()
            }
        }
    }

    /** Слухачі щойно ввімкнено, і свої ключі ще публікуємо: до того профіль законно показує інший телефон. */
    @Volatile private var keysOut = false

    /** Не розшифрувалось: може, конверт просто для іншого мого телефона (зокрема коли його саме налаштовують поруч, а цей іще слухає). */
    private suspend fun displacedNow(): Boolean {
        if (displaced) return true
        if (synced && kotlinx.coroutines.withTimeoutOrNull(10_000) { while (!keysOut) delay(200); true } == null) return false
        val p = uid?.let { runCatching { fetchProfile(it, server = true) }.getOrNull() } ?: return false
        return isDisplaced(p).also { if (it) standDown() }
    }

    /** Процес підняли у фоні (пуш, робітник): усе, що треба, — без живих слухачів. */
    internal fun startBackground() {
        uid ?: return
        if (synced) return
        Log.d(TAG, "слухачі: не вмикаємо, процес у фоні")
        scope.launch {
            // ключі й версія в профілі — раз на добу: на кожен пуш читати свій профіль ні до чого
            val day = System.currentTimeMillis() / 86_400_000L
            if (!displaced && prefs.getLong("keys_day", 0L) != day && runCatching { fetchProfile(uid!!, server = true) }.getOrNull()?.let(::isDisplaced) == true) standDown()
            if (displaced) return@launch
            if (prefs.getLong("keys_day", 0L) != day && runCatching { ensureKeyPublished() }.isSuccess) prefs.edit().putLong("keys_day", day).apply()
            runCatching { registerToken() }
            runCatching { finishErasing() }
            step("resend") { resendUnsent() }
            step("downloads") { downloadPending() }
            step("awaited") { listenAwaited() }
        }
    }

    /** Крок запуску: його збій — у звіт, а решта кроків ідуть далі. */
    private suspend fun step(name: String, work: suspend () -> Unit) { try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { logError("start_$name", e) } }

    /** «Надіслати, коли буде в мережі» чекає й у фоні: слухаємо лише тих, на кого справді щось чекає. */
    private suspend fun listenAwaited() {
        val chats = dao.awaitingOnline().mapNotNull { dao.chat(it) }.filter { !it.isGroup }
        synchronized(msgListeners) {
            if (!synced) chats.forEach { c -> if (c.peerUid !in peerListeners) peerListeners[c.peerUid] = listenPeer(c.chatId, c.peerUid) }
        }
    }

    @Synchronized
    fun startSync() {
        Reports.flushSoon()   // щойно ввійшли — підуть і збої, що сталися до входу
        val me = uid ?: return
        if (chatsListener != null || goingOut) return
        runCatching { Keepsake.back(app, me) }.onFailure { logError("keepsake", it) }
        Log.d(TAG, "слухачі: увімкнено")
        scope.launch {
            runCatching {
                dao.adoptNotes(me)
                if (prefs.getString("notes_of", null) != me) { Notes.rearm(app); prefs.edit().putString("notes_of", me).apply() }
            }.onFailure { logError("notes-owner", it) }
            runCatching { finishErasing() }; runCatching { Groups.releaseAllHeld() }; runCatching { healLost() }; runCatching { Groups.finishLeaving() }; runCatching { Groups.payState() }; runCatching { sweepPreviews() }; runCatching { sweepOrphans() }
            if (ua.dvoie.chat.signal.Sig.takeReset(app)) withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(app, L("Ключі безпеки створено наново: старі телефон не віддав. Співрозмовники побачать, що ваш ключ змінився."), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        if (displaced) prefs.edit().remove("displaced").commit()   // Dvoie відкрили тут — чинний знову цей телефон
        keysOut = false
        scope.launch {
            runCatching { ensureKeyPublished() }.onSuccess { keysOut = true }
            if (profileReady) runCatching { publishEmail(me) }
            runCatching { registerToken() }
            runCatching { val h = Notifier.health(app); diag("health", mapOf("perm" to h.permission, "channel" to h.channel, "battery" to h.battery)) }
            step("resend") { resendUnsent() }
            runCatching { dao.dropHeldBefore(System.currentTimeMillis() - 60 * 86_400_000L) }
            // готові архіви чатів (media/ChatExport) — незашифровані: старші за годину прибираємо
            runCatching { ua.dvoie.chat.media.ChatExport.cleanup(app, 3_600_000L) }
            step("downloads") { downloadPending() }
        }
        chatsListener = fs.collection("chats").whereArrayContains("members", me)
            .addSnapshotListener { snap, err ->
                if (err != null) { Log.w(TAG, "chats", err); relisten("chats") { if (chatsListener != null) { stopSync(); startSync() } }; return@addSnapshotListener }
                if (snap?.metadata?.isFromCache == false) listenFails.remove("chats")
                snap ?: return@addSnapshotListener
                // лише змінені чати: «друкує…» в одному не змушує переписувати в базі всі
                for (ch in snap.documentChanges) {
                    if (ch.type == DocumentChange.Type.REMOVED) continue
                    val d = ch.document
                    @Suppress("UNCHECKED_CAST")
                    val members = d.get("members") as? List<String> ?: continue
                    val peer = members.firstOrNull { it != me } ?: continue
                    val chatId = d.id
                    val listen = {
                        synchronized(msgListeners) {
                            if (chatId !in msgListeners) { msgListeners[chatId] = listenMessages(chatId, me); ua.dvoie.chat.call.CallManager.listen(chatId) }
                            if (peer !in peerListeners) peerListeners[peer] = listenPeer(chatId, peer)
                        }
                    }
                    // «Порожній» режим (код під примусом): справжні чати не слухаємо — ні повідомлень, ні дзвінків;
                    // конверти чекають на сервері, поки не введуть основний код
                    if (inDecoy) { latest.post(chatId) { if (dao.chat(chatId) != null) { onChatDoc(chatId, peer, d); listen() } }; continue }
                    latest.post(chatId) { onChatDoc(chatId, peer, d) }
                    listen()
                }
                if (!inDecoy) { Live.watch(synchronized(msgListeners) { peerListeners.keys.toSet() }); Live.start() }
            }
        // Групи — окрема колекція (старі версії застосунку їх не бачать), docs/GROUPS.md
        groupsListener = fs.collection("groups").whereArrayContains("members", me)
            .addSnapshotListener { snap, err ->
                if (err != null) { Log.w(TAG, "groups", err); relisten("groups") { if (chatsListener != null) { stopSync(); startSync() } }; return@addSnapshotListener }
                if (snap?.metadata?.isFromCache == false) listenFails.remove("groups")
                snap ?: return@addSnapshotListener
                for (ch in snap.documentChanges) {
                    val gid = ch.document.id
                    if (ch.type == DocumentChange.Type.REMOVED) {
                        if (!ch.document.metadata.hasPendingWrites()) latest.post(gid) { Groups.onGone(gid) }
                        continue
                    }
                    latest.post(gid) {
                        Groups.onDoc(ch.document)
                        if (inDecoy && dao.chat(gid) == null) return@post
                        synchronized(msgListeners) { if (gid !in msgListeners) msgListeners[gid] = listenMessages(gid, me) }
                    }
                }
            }
    }

    @Synchronized
    fun stopSync() {
        chatsListener?.remove(); chatsListener = null
        Live.stop(forget = true); fsSeen.clear(); heard.clear(); heardAll = false
        Late.stop(); busySeen.clear()   // інакше, повернувшись за годину, бачили «друкує…» від того, хто писав без нас
        groupsListener?.remove(); groupsListener = null
        ua.dvoie.chat.call.CallManager.stopListening()
        synchronized(msgListeners) {
            msgListeners.values.forEach { it.remove() }; msgListeners.clear()
            peerListeners.values.forEach { it.remove() }; peerListeners.clear()
            beat.forget()
        }
    }

    /** Докуди співрозмовник отримав і прочитав. Пам'ятаємо: на слабкому зв'язку він читає раніше, ніж до нас дійде «сервер прийняв», і тоді
     *  позначку приміряємо ще раз ([deliverOnce]) — документ чату вдруге не зміниться, і повідомлення лишалося з однією галочкою назавжди. */
    private class Marks(val dlv: Long, val read: Long, val readAt: Long)
    private val marks = java.util.concurrent.ConcurrentHashMap<String, Marks>()
    internal suspend fun peerMarks(chatId: String, dlv: Long, read: Long, readAt: Long, by: Map<String, Late.Peer>) { Late.marks(chatId, by); marks[chatId] = Marks(dlv, read, readAt); applyMarks(chatId) }
    private val heard = java.util.concurrent.ConcurrentHashMap<String, Heard>()
    @Volatile private var heardAll = false
    private val heardGate = Mutex()
    /** Те, що йшло через Cloudflare, у Firestore не лежить: пам'ятаємо в журналі, інакше після перезапуску галочки відстали б, а ми писали б своє ще раз. */
    private suspend fun recall() {
        if (heardAll) return
        for (h in dao.held(Live.KEY)) { val j = JSONObject(h.data); val was = Heard(j.optLong("d"), j.optLong("r"), j.optLong("a"))
            if (h.id.startsWith("live_p_")) heard[h.sender] = was else { acked.merge(h.sender, was.dlv) { a, b -> maxOf(a, b) }; readSent.merge(h.sender, was.read) { a, b -> maxOf(a, b) } } }
        heardAll = true
    }
    private suspend fun remember(who: String, chatId: String, h: Heard) = dao.journal(Held("live_${who}_$chatId", Live.KEY, chatId, System.currentTimeMillis(), JSONObject().put("d", h.dlv).put("r", h.read).put("a", h.at).toString()))
    /** Співрозмовник каже, докуди отримав і прочитав, — однією з двох доріг. */
    private suspend fun peerSays(chatId: String, peer: String, dlv: Long, read: Long, at: Long, keep: Boolean) = heardGate.withLock {
        recall(); val was = heard[chatId]; val n = (was ?: Heard()).plus(dlv, read, at)
        if (keep && n != was) remember("p", chatId, n)
        heard[chatId] = n; peerMarks(chatId, n.dlv, n.read, if (n.at > 0) n.at else System.currentTimeMillis(), mapOf(peer to Late.Peer(n.read, n.at)))
    }
    /** Позначка від живого зв'язку. true — записали, відправникові можна не класти її у Firestore. */
    internal suspend fun marksFrom(peer: String, dlv: Long, read: Long, at: Long): Boolean = withFallback(false) {
        val chatId = chatIdWith(peer); val far = System.currentTimeMillis() + 86_400_000L
        if (inDecoy || !synced || maxOf(dlv, read, at) > far || dao.chat(chatId) == null) false else { peerSays(chatId, peer, dlv, read, at, keep = true); true }
    }
    internal fun busyFrom(peer: String, kind: String?) { if (!inDecoy && uid != null) showBusy(chatIdWith(peer), kind, System.currentTimeMillis(), who = "~") }   // окрема пам'ять: інакше стара позначка з Firestore здавалась би новою
    /** Сказати співрозмовникові, докуди я отримав і прочитав: він зараз тут — напряму, ні — у Firestore. */
    private suspend fun tellMarks(chatId: String, upd: Map<String, Any>) {
        val peer = peerOf(chatId); val dlv = acked[chatId] ?: 0L; val read = readSent[chatId] ?: 0L
        if (peer != null && Live.mark(peer, dlv, read, upd["readAt.$uid"] as? Long ?: 0L)) { remember("m", chatId, Heard(dlv, read)); return }
        chatRef(chatId).update(upd).await()
    }
    private fun peerOf(chatId: String) = if (Groups.isGroupId(chatId)) null else chatId.split('_').firstOrNull { it != uid }
    private suspend fun applyMarks(chatId: String) {
        marks[chatId]?.let { m ->
            if (m.dlv > 0) dao.markPeerDelivered(chatId, m.dlv)
            if (m.read > 0) dao.markPeerRead(chatId, m.read, m.readAt)
        }
        Late.settle(chatId)
    }

    private suspend fun onChatDoc(chatId: String, peer: String, d: DocumentSnapshot) {
        if (inDecoy && dao.chat(chatId) == null) return
        ensureChat(chatId, peer) ?: return
        val read = (d.get("read") as? Map<*, *>)?.get(peer) as? Number
        val at = ((d.get("readAt") as? Map<*, *>)?.get(peer) as? Number)?.toLong()
        peerSays(chatId, peer, ((d.get("dlv") as? Map<*, *>)?.get(peer) as? Number)?.toLong() ?: 0L, read?.toLong() ?: 0L, at ?: 0L, keep = false)
        onLiveField(chatId, peer, d)
        runCatching { onActivityFields(chatId, peer, d) }
        // Що саме робить співрозмовник: друкує / записує голосове / відео / надсилає фото.
        (d.get("act") as? Map<*, *>)?.get(peer)?.let { a ->
            val m = a as? Map<*, *>
            val k = m?.get("k") as? String
            val t = (m?.get("t") as? Number)?.toLong()
            if (k != null && t != null) showBusy(chatId, k, t)
        }
        showBusy(chatId, null, ((d.get("typing") as? Map<*, *>)?.get(peer) as? Number)?.toLong() ?: 0L)
        mineMarks(chatId, d)
    }

    /** «Друкує…» ([kind] = null) чи «записує голосове»: показуємо 6 с від позначки й гасимо самі — далі документ може вже не змінитись, і напис у списку чатів лишався б назавжди. */
    internal fun showBusy(chatId: String, kind: String?, at: Long, who: String = ""): Boolean {
        val was = busySeen.put("$chatId|$who|${kind != null}", at); val now = System.currentTimeMillis()
        // Годинники в людей різні: позначка змінилась на очах — отже, це саме зараз. Перша після ввімкнення слухача могла лежати з учора — тут віримо її часу
        if (at <= 0L || was == at || was == null && kotlin.math.abs(now - at) > BUSY) return false
        if (kind == null) _typing.update { it + (chatId to now) } else _activity.update { it + (chatId to (kind to now)) }
        scope.launch {
            delay(BUSY)
            if (kind == null) _typing.update { if (it[chatId] == now) it - chatId else it } else _activity.update { if (it[chatId]?.second == now) it - chatId else it }
        }
        return true
    }
    private const val BUSY = 6_000L
    private val busySeen = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Що я вже позначив прочитаним і доставленим — записано в самому документі: після перезапуску не платимо за той самий запис удруге. */
    internal fun mineMarks(chatId: String, d: DocumentSnapshot) {
        val me = uid ?: return
        fun of(field: String) = ((d.get(field) as? Map<*, *>)?.get(me) as? Number)?.toLong() ?: 0L
        of("read").let { if (it > 0) readSent.merge(chatId, it) { a, b -> maxOf(a, b) } }; of("dlv").let { if (it > 0) acked.merge(chatId, it) { a, b -> maxOf(a, b) } }
    }

    private fun listenMessages(chatId: String, me: String): ListenerRegistration =
        chatRef(chatId).collection("messages")
            .whereEqualTo("to", me)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "messages", err)
                    synchronized(msgListeners) { msgListeners.remove(chatId) }
                    relisten(chatId) {
                        scope.launch {
                            val c = dao.chat(chatId) ?: return@launch   // чату вже немає (або режим під примусом) — слухати нічого
                            if (c.isGroup && !Groups.active(c)) return@launch
                            synchronized(msgListeners) { if (chatsListener != null && chatId !in msgListeners) msgListeners[chatId] = listenMessages(chatId, me) }
                        }
                    }
                    return@addSnapshotListener
                }
                if (snap?.metadata?.isFromCache == false) listenFails.remove(chatId)
                if (snap != null && !snap.metadata.isFromCache) Net.proof()
                // По черзі й за часом: правка, реакція чи видалення не мають випереджати саме повідомлення (знімок упорядковано за id, тобто випадково)
                val fresh = snap?.documentChanges.orEmpty().filter { it.type == DocumentChange.Type.ADDED && !it.document.metadata.hasPendingWrites() }
                    .map { it.document }.sortedBy { it.getTimestamp("ts") }
                if (fresh.isNotEmpty()) inTurn(chatId) { fresh.forEach { processInbound(chatId, Inbound.of(it), settle = false, how = "live") } }
            }
    private val turns = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    /** Обробити у фоні строго в порядку викликів: місце в черзі займаємо ще тут, у потоці слухача. Інакше два знімки поспіль бралися б за замок як випаде. */
    private fun inTurn(chatId: String, work: suspend () -> Unit) = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        turns.getOrPut(chatId) { Mutex() }.withLock { kotlinx.coroutines.yield(); work() }   // yield — перехід у фоновий потік
    }

    private fun listenPeer(chatId: String, peer: String): ListenerRegistration =
        fs.collection("users").document(peer).addSnapshotListener { d, err ->
            if (err != null) {
                Log.w(TAG, "peer", err); beat.lost(peer)
                synchronized(msgListeners) { peerListeners.remove(peer) }
                relisten("p$peer") { synchronized(msgListeners) { if (chatsListener != null && peer !in peerListeners) peerListeners[peer] = listenPeer(chatId, peer) } }
                return@addSnapshotListener
            }
            if (d?.metadata?.isFromCache == false) listenFails.remove("p$peer")
            if (d == null || !d.exists()) { if (d != null) beat.heard(peer, false, 0L); return@addSnapshotListener }   // акаунт видалено — не дивиться
            val online = d.getBoolean("online") ?: false
            val last = d.getLong("lastSeen") ?: 0L
            val fresh = online && System.currentTimeMillis() - last < 150_000
            if (d.getBoolean("cf") == true) cloudy += peer else cloudy -= peer
            fsSeen[peer] = Presence(fresh, last, away = !online) to System.currentTimeMillis(); showPresence(peer)
            beat.heard(peer, online, last); beatNow()   // щойно відкрив Dvoie — хай одразу бачить, що я тут
            if (fresh) scope.launch { flushWhenOnline(chatId) }
            latest.post("p$peer") { onPeerProfile(chatId, d.toProfile()) }
        }

    /** Хто дістається до Cloudflare: не з'єднаний — отже, не в застосунку. */
    private val cloudy: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Що каже про людину її профіль і коли ми це почули. */
    private val fsSeen = java.util.concurrent.ConcurrentHashMap<String, Pair<Presence, Long>>()
    /** Стан людини — з двох джерел: живий зв'язок і профіль. Чиє слово новіше, те й на екрані. */
    internal fun showPresence(peer: String) {
        val f = fsSeen[peer]; val p = f?.first?.let { if (it.online && !freshMark(it.lastSeen)) it.copy(online = false) else it }; val l = Live.left(peer)
        val now = when {
            Live.seen(peer) -> Presence(true, System.currentTimeMillis())
            l == null -> p ?: return
            p?.online == true && (p.lastSeen > l.at || f.second > l.heard) -> p
            else -> Presence(false, maxOf(l.at, p?.lastSeen ?: 0L), away = p?.away ?: true)
        }
        _presence.update { it + (peer to now) }
    }
    /** Позначка «я тут» діє 150 с: далі це вже не «онлайн», навіть якщо новішого знімка немає. */
    internal fun freshMark(at: Long, now: Long = System.currentTimeMillis()) = now - at < 150_000
    /** Чи людина в мережі саме зараз — для «надіслати, коли буде в мережі». */
    private fun hereNow(peer: String?) = peer != null && (Live.on(peer) || fsSeen[peer]?.first?.let { it.online && freshMark(it.lastSeen) } == true)
    internal fun cameOnline(peer: String) { if (uid != null) scope.launch { flushWhenOnline(chatIdWith(peer)) } }

    /** Викликається і з живого слухача, і з пуша. Повертає true, якщо з'явилось нове повідомлення. */
    private val lastResync = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun requestResync(chatId: String, peer: String) {
        val now = System.currentTimeMillis()
        if (now - (lastResync[peer] ?: 0L) < 60_000) return
        lastResync[peer] = now
        ua.dvoie.chat.signal.Sig.refresh(peer)   // стара сесія лишається для читання: чужий зіпсований конверт її не зітре
        scope.launch {
            if (Groups.isGroupId(chatId)) runCatching { Groups.fanout(chatId, uuid(), JSONObject().put("k", "rst"), listOf(peer)) }
            else sendControl(chatId, JSONObject().put("k", "rst"))
        }
    }

    suspend fun processIncoming(chatId: String, d: DocumentSnapshot, how: String = "check"): Boolean = processInbound(chatId, Inbound.of(d), how = how)

    /** Вхідний конверт: з Firestore або напряму з мережі Dvoie (docs/MESH.md) — далі однаково. */
    internal class Inbound(val id: String, private val data: Map<String, Any?>, val tsMs: Long?,
                           private val ref: com.google.firebase.firestore.DocumentReference?) {
        fun getString(k: String) = data[k] as? String
        fun getLong(k: String) = (data[k] as? Number)?.toLong()
        /** Прибрати конверт із сервера (з мережі — нічого прибирати). */
        fun delete(): com.google.android.gms.tasks.Task<Void> = ref?.delete() ?: com.google.android.gms.tasks.Tasks.forResult(null)
        companion object {
            fun of(d: DocumentSnapshot) = Inbound(d.id, d.data ?: emptyMap(), d.getTimestamp("ts")?.toDate()?.time, d.reference)
        }
    }

    /** Тип рядка, що пам'ятає «видалити для обох», яке прийшло раніше за повідомлення. У чаті його не видно (deleted). */
    private const val TOMB = "tomb"
    /** Позначка (у вільному для тексту полі `mime`), що це не повідомлення, а «не вдалося розшифрувати»: за перекладом рядка не впізнати — мову міняють. */
    private const val UNREAD = "x-dvoie/unread"

    /** Чи є вже таке повідомлення. «Надгробок» рахується, лише якщо видалити мав право той, хто його поставив, — інакше чужі повідомлення можна було б глушити наперед. */
    private suspend fun alreadyHere(chatId: String, id: String, from: String): Boolean {
        val old = dao.msg(id) ?: return false
        if (old.type != TOMB) return true
        val by = old.sender
        val honest = old.chatId == chatId && (!Groups.isGroupId(chatId) || by == from || by != null && Groups.isAdmin(chatId, by))
        if (!honest) dao.dropTomb(id)
        return honest
    }

    /** [settle] — дочекатись, поки сервер прибере конверт (пуш: телефон от-от засне). Живому слухачу це лише гальмо. */
    internal suspend fun processInbound(chatId: String, d: Inbound, settle: Boolean = true, /** Звідки взявся — для статистики сповіщень; null — від телефона поруч. */ how: String? = null): Boolean {
        val me = uid ?: return false
        val group = Groups.isGroupId(chatId)
        // у групі конверт на кожного учасника: id документа = «<id повідомлення>.<uid отримувача>»
        val msgId = if (group) d.id.substringBefore('.') else d.id
        if (inDecoy && dao.chat(chatId) == null) return false   // справжній чат під час коду під примусом — лишаємо на сервері
        // Сховище ключів ще не відкрилось (збій Keystore на старті): не чіпаємо конверт — інакше він пропав би як «не вдалося розшифрувати»
        if (!ua.dvoie.chat.signal.Sig.ready) {
            runCatching { ua.dvoie.chat.signal.Sig.init(app) }
            if (!ua.dvoie.chat.signal.Sig.ready) { InboxWorker.enqueue(app, 15); return false }
        }
        if (!processing.add(d.id)) return false
        var decrypting = false; var opened = false
        try {
            val from = d.getString("from") ?: return false
            if (alreadyHere(chatId, msgId, from)) { runCatching { d.delete() }; return false }
            if (group && d.getString("to") != me) return false
            // заблокований — конверт прибираємо, нічого не показуємо
            if (Blocks.isBlocked(from)) { runCatching { d.delete().await() }; return false }
            (if (group) Groups.ensureLocal(chatId, from) else ensureChat(chatId, from)) ?: return false
            // Від розшифрування до запису в базу — без переривань: Signal уже зрушив ключі, і перерване посередині
            // (тайм-аут пуша — 9 с) повідомлення вдруге не розшифрувалось би й пропало б.
            decrypting = true
            val isNew = withContext(NonCancellable) {
            val plain = if ((d.getLong("v") ?: 0L) == 2L) {
                try {
                    ua.dvoie.chat.signal.Sig.decrypt(from, (d.getLong("st") ?: 2L).toInt(), Crypto.b64d(d.getString("ct")!!)) {
                        dao.journal(Held(d.id, Held.IN, from, System.currentTimeMillis(), String(it)))
                    }
                } catch (e: org.signal.libsignal.protocol.DuplicateMessageException) {
                    // Повтор уже показаного — або процес убили між розшифруванням і записом: тоді текст лежить у журналі
                    dao.journaled(d.id)?.takeIf { it.sender == from }?.data?.toByteArray() ?: run { runCatching { d.delete().await() }; return@withContext false }
                } catch (e: org.signal.libsignal.protocol.UntrustedIdentityException) {
                    // Новий ключ — перевстановлення або підміна. Конверт лишається на сервері (30 днів) і відкриється, коли людина підтвердить ключ.
                    // показ попередження — окремо: його збій не має видалити конверт
                    runCatching { Trust.alert(chatId, from) }.onFailure { logError("key-alert", it) }; return@withContext false
                } catch (e: ua.dvoie.chat.signal.Sig.NotSaved) { throw e
                } catch (e: Exception) {
                    if (displacedNow()) return@withContext false   // конверт лишається на сервері — його забере чинний телефон
                    // Сесія розійшлась (перевстановлення, втрачене повідомлення) — скидаємо й будуємо нову:
                    // наше наступне повідомлення піде з новими ключами, і співрозмовник прийме його.
                    requestResync(chatId, from)
                    throw e
                }
            } else error("not signal")   // старий формат без Signal: усі версії з Play вміють Signal, тож це лише шлях до слабшого захисту
            opened = true; val pj = JSONObject(String(plain))
            if (pj.has("_id") && pj.optString("_id") != msgId) error(L("Повідомлення підмінено (інший id)"))
            // група: конверт прив'язаний до групи — сервер не перекладе його в іншу
            if (group && pj.optString("_g") != chatId) error("group mismatch")
            if (!group && pj.has("_g")) error("group mismatch")
            val fresh = apply(chatId, msgId, pj, from)
            dao.dropHeld(d.id)
            // Конверт прибираємо, але підтвердження сервера до сповіщення НЕ чекаємо: на слабкому зв'язку воно не приходить
            // хвилинами, тайм-аут пуша (9 с) спливав — і повідомлення лежало в чаті без сповіщення (відгук 12.12.2026).
            val gone = d.delete()
            // Сповіщення — теж тут, без переривань: повідомлення вже в базі, вдруге про нього ніхто не нагадає
            if (fresh) {
                val open = foreground && activeChat == chatId
                // Відкритий чат — тихий звук і «прочитано»; інакше сповіщення (якщо можна). Група від незнайомого,
                // поки людина не натиснула «Залишитися», — нічого: ні сповіщення, ні звуку (ревю 05.12)
                runCatching {
                    if (how != null && foreground) Quality.found(d.tsMs)
                    if (open) { if (viewing == chatId) markRead(chatId); ua.dvoie.chat.ui.SoundFx.receiveInChat() }
                    else if (Groups.shouldNotify(chatId)) { val app0 = foreground; if (Notifier.showChat(app, chatId) && how != null && !app0) Quality.shown(d.tsMs, how) }
                }.onFailure { logError("notify", it) }
            }
            // поки телефон не спить — даємо видаленню дійти; не встигло — піде з черги Firestore, повтор відсіє dao.msg
            if (settle) kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { gone.await() } }
            fresh
            }
            return isNew
        } catch (e: CancellationException) {
            // Перервали до розшифрування (тайм-аут пуша, вихід) — конверт лишається на сервері, його візьме слухач чату.
            // Раніше це вважалось помилкою: замість повідомлення — «Не вдалося розшифрувати», а конверт видалявся.
            throw e
        } catch (e: Exception) {
            // До розшифрування (немає мережі, профіль не завантажився) — це не зіпсоване повідомлення:
            // конверт лишаємо, наступна спроба (слухач, пуш) його візьме
            // (слухач про цей самий конверт удруге не скаже — тому явно плануємо перевірку скриньки)
            if (!decrypting) { logError("processIncoming_pre", e); InboxWorker.enqueue(app, 10); return false }
            // Немає місця чи база не пише — це не зіпсоване повідомлення: конверт лишається, спробуємо пізніше
            if (e is ua.dvoie.chat.signal.Sig.NotSaved || e is android.database.SQLException || e is java.io.IOException) {
                runCatching { logError("processIncoming_disk", e) }; InboxWorker.enqueue(app, 60); return false
            }
            logError("processIncoming", e); Metrics.tally(if (opened) "apply_fail" else "dec_fail")
            dao.insert(Msg(msgId, chatId, false, "text", L("🔒 Не вдалося розшифрувати повідомлення"),
                d.tsMs ?: System.currentTimeMillis(), 1, mime = UNREAD,
                sender = if (group) d.getString("from") else null))
            runCatching { d.delete() }
            return false
        } finally {
            processing.remove(d.id)
        }
    }

    suspend fun fetchAndProcess(chatId: String, msgId: String): Boolean {
        val me = uid ?: return false
        if (displaced) return false
        val col = chatRef(chatId).collection("messages")
        val server = com.google.firebase.firestore.Source.SERVER
        // Не лише названий конверт, а й те в цьому чаті, про що пуш загубився: у фоні слухачів немає. Коштує так само —
        // платимо за кожен знайдений документ. Межа — щоб довга черга не перечитувалась на кожен із її пушів.
        // Порядок сервера — за id, тобто випадковий: якщо накопичилось понад десять, частина — це не «найстаріші», і правка чи видалення
        // могли прийти без свого повідомлення. Тоді беремо все (заплатили б однаково, лише пізніше).
        var docs = col.whereEqualTo("to", me).limit(10).get(server).await().documents
        if (docs.size >= 10) docs = col.whereEqualTo("to", me).limit(500).get(server).await().documents
        var r = false
        turns.getOrPut(chatId) { Mutex() }.withLock { docs.sortedBy { it.getTimestamp("ts") }.forEach { if (processIncoming(chatId, it, "push")) r = true } }
        // Це саме повідомлення вже обробляє живий слухач чату: дочекаємось його, інакше onMessageReceived завершиться,
        // і телефон приспить застосунок раніше, ніж з'явиться сповіщення
        while (msgId in processing || docs.any { it.id in processing }) kotlinx.coroutines.delay(50)
        return r
    }

    /**
     * Перевірити скриньку: забрати з сервера всі конверти для мене — коли пуш не впорався (слабкий зв'язок, тайм-аут),
     * Google викинув частину пушів або слухач замовк. Один запит на всі чати й групи (collection group `messages`, індекс
     * `to` — firestore.indexes.json): порожня скринька коштує одне читання, а не по одному-два на кожен чат.
     * false — щось не забрали (немає мережі): робітник повторить.
     */
    /** Щогодинну перевірку можна пропустити: у скриньці лише те, що чекає згоди на новий ключ. */
    fun inboxQuiet() = System.currentTimeMillis() < prefs.getLong("inbox_quiet", 0L)

    suspend fun syncInbox(): Boolean {
        val me = uid ?: return true
        if (displaced) return true
        val docs = try {
            fs.collectionGroup("messages").whereEqualTo("to", me).get(com.google.firebase.firestore.Source.SERVER).await().documents
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            val offline = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
            if (!offline) logError("inbox", e)   // правила чи індекс: страховка не працює — це має бути видно в звіті
            return false
        }
        docs.sortedBy { it.getTimestamp("ts") }.forEach { d ->
            val chatId = d.reference.parent.parent?.id ?: return@forEach
            // група, з якої вийшли чи вилучили: запізнілі конверти не показуємо — їх прибере сервер
            val c = dao.chat(chatId)
            if (c != null && c.isGroup && !Groups.active(c)) return@forEach
            turns.getOrPut(chatId) { Mutex() }.withLock { processIncoming(chatId, d) }
        }
        while (docs.any { it.id in processing }) delay(50)
        // Лишились самі конверти від людей, чий новий ключ не підтверджено (до 30 днів): тягнути їх щогодини — сотні мегабайтів на добу.
        // Підтвердять — [afterTrust] забере одразу.
        val waiting = docs.isNotEmpty() && docs.all { d -> d.getString("from")?.let { Trust.blocked(it) } == true }
        prefs.edit().putLong("inbox_quiet", if (waiting) System.currentTimeMillis() + 12 * 3_600_000L else 0L).apply()
        return true
    }

    /**
     * Firestore після помилки (квота, права під час оновлення входу, збій сервера) назавжди вимикає слухача — чат мовчав би
     * до перезапуску застосунку. Піднімаємо його знову: 5 с, 10 с, 20 с … до 10 хв.
     */
    private val listenFails = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private fun relisten(key: String, again: () -> Unit) {
        val n = listenFails.merge(key, 1) { a, b -> a + b } ?: 1
        scope.launch { delay((5_000L shl (n - 1).coerceAtMost(7)).coerceAtMost(600_000L)); if (uid != null) again() }
    }

    /** Утримане від «ще не учасника» — коли його наскрізно додали (Groups.releaseHeld). */
    internal suspend fun applyHeld(chatId: String, docId: String, j: JSONObject, from: String) {
        if (apply(chatId, docId, j, from) && !(foreground && activeChat == chatId) && Groups.shouldNotify(chatId)) Notifier.showChat(app, chatId)
    }

    /** Види повідомлень, які надсилає Dvoie. */
    private val TYPES = setOf("text", "image", "video", "voice", "file", "round", "sticker", "gif", "location", "live", "call")

    /** Правка чи реакція прийшла раніше за саме повідомлення (воно йде мережею Dvoie, чи його конверт затримався): тримаємо, доки з'явиться. Нова того ж виду — замість старої. */
    private fun keepAhead(chatId: String, from: String, k: String, j: JSONObject) {
        val t = j.optString("target"); if (t.length !in 8..80 || ':' in t) return
        dao.journal(Held("ahead:$t:$k:$from", Held.AHEAD, from, System.currentTimeMillis(), j.put("chat_", chatId).toString()))
    }

    private suspend fun apply(chatId: String, docId: String, j: JSONObject, from: String): Boolean {
        val group = Groups.isGroupId(chatId)
        val k = j.optString("k", "msg")
        // у групі — лише те, що має сенс для кількох людей; службове про склад — у Groups
        if (group && k in Groups.CONTROL) { Groups.onControl(chatId, from, k, j); return false }
        // «oview» у групі не стирає копію автора: її ще не бачили інші учасники
        if (group && k == "meshk") { ua.dvoie.chat.data.mesh.Mesh.onPeerKey(ua.dvoie.chat.data.mesh.Mesh.pair(uid ?: return false, from), j.optString("key"), chatId, from); return false }
        if (group && k in setOf("clear", "buzz", "npreq", "ttl", "secure", "noai", "back", "oview", "meshk", "wall")) return false
        // від того, кого наскрізно не додавали («привид» або «gop add» ще в дорозі), — тримаємо, а не показуємо (ревю 05.12)
        if (group && Groups.holdIfStranger(chatId, docId, j, from)) return false
        // «писати можуть лише адміни»: звичайне повідомлення від не-адміна не показуємо (як від не-учасника)
        if (group && k == "msg" && !Groups.canWrite(dao.chat(chatId), from)) return false
        when (k) {
            "msg" -> {
                if (alreadyHere(chatId, docId, from)) return false
                val media = j.optJSONObject("m")
                var m = Msg(
                    id = docId, chatId = chatId, fromMe = false,
                    // лише те, що справді надсилають: службовий рядок і «надгробок» створює сам телефон — чужим повідомленням їх не вдати
                    type = j.optString("t", "text").let { if (it in TYPES) it else "text" },
                    text = j.optString("x").ifEmpty { null },
                    ts = j.optLong("ts", System.currentTimeMillis()),
                    status = 1,
                    replyTo = j.optString("r").ifEmpty { null },
                    mime = media?.optString("mime")?.ifEmpty { null },
                    width = media?.optInt("w") ?: 0,
                    height = media?.optInt("h") ?: 0,
                    durationMs = media?.optLong("d") ?: 0,
                    fileName = media?.optString("n")?.ifEmpty { null },
                    fileSize = media?.optLong("s") ?: 0,
                    thumb = media?.optString("th")?.ifEmpty { null },
                    // файл — лише з теки цього чату; GIF і стікер за посиланням — лише з довірених місць
                    remotePath = media?.optString("p")?.ifEmpty { null }?.let { p ->
                        if (media.optString("k").isEmpty()) image(p) else p.takeIf { fileAt(it, chatId, group) }
                    },
                    mediaKey = media?.optString("k")?.ifEmpty { null },
                    // свій стікер (з набору людини) — зашифрований файл, як фото; KLIPY — лише посилання, без ключа
                    dl = if (media != null && (j.optString("t") !in setOf("gif", "sticker") || media.optString("k").isNotEmpty())) 1 else 0,
                    waveform = j.optString("wf").ifEmpty { null },
                    preview = if (j.optBoolean("o", false)) null else ua.dvoie.chat.ui.Plan.bare(j.optJSONObject("lp")?.toString()),   // відповіді за інших у чужому повідомленні не приймаємо
                    silent = j.optBoolean("s", false),
                    urgent = j.optBoolean("u", false),
                    openAt = j.optLong("oa", 0L),
                    sender = if (group) from else null,
                    once = j.optBoolean("o", false),
                    onceSec = j.optInt("os", 0).coerceIn(0, 3600),
                    fwd = j.optBoolean("fw", false),
                    lite = j.optInt("lq") == 1 && !j.optBoolean("o", false),
                    fileHash = media?.optString("hs")?.takeIf { it.length in 40..50 },
                    edited = j.optBoolean("ed", false),
                )
                // Дрібний файл прийшов прямо в повідомленні — одразу на диск, без окремого завантаження.
                media?.optString("inl")?.takeIf { it.isNotEmpty() }?.let { b64 ->
                    if (dao.msg(docId) == null) {
                        val out = File(Media.dir(app), "$docId.${Media.ext(m.mime, m.type)}")
                        out.writeBytes(Crypto.b64d(b64))
                        m = m.copy(localPath = out.path, dl = 0, remotePath = null)
                    }
                }
                val inserted = dao.insert(m) != -1L
                if (inserted) { _typing.update { it - chatId }; _activity.update { it - chatId } }   // дописав — «друкує…» вже ні до чого
                if (inserted) Care.arrived(app, m.preview, m.ts)
                // правка чи реакція випередила саме повідомлення
                if (inserted) dao.ahead(docId).forEach { h -> dao.dropHeld(h.id); val a = JSONObject(h.data); if (a.optString("chat_") == chatId && (group || h.sender == from)) apply(chatId, h.id, a, h.sender) }
                if (inserted && m.openAt > 0) ua.dvoie.chat.ui.Capsules.schedule(app)
                if (inserted && m.dl == 1) { scheduleDownloads(); scope.launch { downloadPending() } }
                if (inserted) ackDelivered(chatId, m.ts)
                if (inserted && m.type == "voice" && !m.once && j.optBoolean("ra")) ua.dvoie.chat.call.Radio.arrived(chatId, docId, m.ts, from, j)
                return inserted
            }
            "edit" -> if (dao.msg(j.optString("target")) == null) keepAhead(chatId, from, k, j) else dao.msg(j.optString("target"))?.let {
                if (!it.fromMe && it.chatId == chatId && (!group || it.sender == from)) dao.setText(it.id, j.optString("x"))
            }
            "del" -> if (dao.msg(j.optString("target")) == null) {
                // самого повідомлення ще немає (воно в дорозі або довго вивантажувалось) — запам'ятовуємо, щоб воно вже не з'явилось
                j.optString("target").takeIf { it.length in 8..80 }?.let {
                    dao.insert(Msg(it, chatId, false, TOMB, null, System.currentTimeMillis(), 1, deleted = true, seen = true, sender = if (group) from else null))
                }
            } else dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId && (!group || it.sender == from || Groups.isAdmin(chatId, from)) }?.let { victim ->
                erase(victim.id)
            }
            "radio" -> ua.dvoie.chat.call.Radio.onSignal(chatId, from, j)
            "meshk" -> ua.dvoie.chat.data.mesh.Mesh.onPeerKey(chatId, j.optString("key"))
            "clear" -> if (j.optLong("at") <= 0L) eraseHistory(chatId) else {
                val files = dao.pathsUpTo(chatId, j.optLong("at")); dao.clearUpTo(chatId, j.optLong("at"))
                files.forEach { p -> runCatching { File(p).delete() } }
            }
            "buzz" -> {
                val gaps = j.optString("g").split(",").mapNotNull { it.trim().toLongOrNull() }
                val name = dao.chat(chatId)?.peerName ?: L("Співрозмовник")
                val fg = foreground
                withContext(Dispatchers.Main) { ua.dvoie.chat.ui.Buzz.onReceived(app, chatId, name, gaps, fg) }
            }
            "npreq" -> {
                val name = dao.chat(chatId)?.peerName ?: L("Співрозмовник")
                withContext(Dispatchers.Main) { ua.dvoie.chat.music.Music.onRequest(app, chatId, name) }
            }
            "pin" -> withContext(Dispatchers.Main) {
                val t = j.optString("target").ifEmpty { null }
                if (j.has("on") && t != null) ua.dvoie.chat.ui.Prefs.setPinned(chatId, t, j.optBoolean("on"))
                else ua.dvoie.chat.ui.Prefs.setPin(chatId, t)
            }
            "played" -> dao.msg(j.optString("target"))?.let { if (it.fromMe && it.chatId == chatId) dao.markPlayed(it.id) }
            // співрозмовник відкрив моє одноразове — стираю й свою копію
            "oview" -> dao.msg(j.optString("target"))?.takeIf { it.fromMe && it.once && it.chatId == chatId }?.let { wipeOnce(it) }
            "ttl" -> {
                val ms = j.optLong("ms", 0L)
                withContext(Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applyTtl(chatId, ms) }
                runCatching { purgeExpired() }
            }
            "wall" -> j.optJSONObject("w")?.let { SharedWall.on(chatId, from, dao.chat(chatId)?.peerName ?: L("Співрозмовник"), it) }
            "secure" -> withContext(Dispatchers.Main) { ua.dvoie.chat.ui.ChatSafety.applySecure(chatId, j.optBoolean("on")) }
            "noai" -> {}   // заборона ШІ від версій до 2.20: помічника вже немає
            "back" -> BackOnline.onReceived(app, chatId, dao.chat(chatId)?.peerName ?: L("Співрозмовник"), j.optLong("gap"), j.optLong("at"))
            "react" -> if (dao.msg(j.optString("target")) == null) keepAhead(chatId, from, k, j) else dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId }?.let { t ->
                val e = j.optString("e").ifEmpty { null }; val was = if (group) Groups.reactions(t.rx)[from] else t.reactionPeer
                if (group) dao.setRx(t.id, Groups.withReaction(t.rx, from, e, named = j.optInt("n") == 1)) else dao.setReactionPeer(t.id, e)
                if (e != null && e != was && t.fromMe) scope.launch { runCatching { Notifier.answered(app, t.id, if (group) from else null, e) }.onFailure { x -> logError("ask-notify", x) } }
            }
            // чітка копія того, що дійшло стиснутим
            "play" -> if (!group) withContext(Dispatchers.Main) { ua.dvoie.chat.ui.Duo.on(chatId, j) }
            "gwant", "gcan", "gsend", "ghave" -> if (group) scope.launch { Passing.on(chatId, from, k, j) }
            "hq" -> dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId && !it.fromMe && it.lite && (!group || it.sender == from) }?.let {
                val p = j.optString("p")
                if (fileAt(p, chatId, group)) { dao.setHq(it.id, j.toString()); scheduleDownloads(); scope.launch { takeClear() } }
            }
            // інтернет є, а до Cloudflare співрозмовник не дістався: просить покласти файл у Firebase — і забирає звідти ([Cloud.lost])
            "want" -> if (!group) dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId && it.fromMe && !it.deleted }?.let {
                // стиснуте в нього вже є, не дійшла саме чітка копія: винні її знову, тепер через Firebase
                if (j.optInt("hq") == 1) { if (Cloud.clearAgain(it)) { dao.setLite(it.id, true); scope.launch { sendClear(); wakeToSend("clear", 15 * 60_000) } } } else scope.launch { Cloud.again(it) }
            }
            "have" -> if (!group) dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId && !it.fromMe && !it.deleted && it.localPath == null }?.let {
                val p = j.optString("p"); val key = j.optString("key")
                if (fileAt(p, chatId, false) && key.isNotEmpty() && (it.fileHash == null || it.fileHash == j.optString("hs"))) scope.launch { found(it, p, key) }
            }
            // «Коли можемо всі»: відповідь — лише за себе
            "plan" -> dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId }?.let { answerPlan(it.id, from, j.optString("m")) }
            "seal" -> dao.msg(j.optString("target"))?.takeIf { it.chatId == chatId }?.let {
                val h = j.optString("h").takeIf { s -> ua.dvoie.chat.ui.Seal.validHash(s) }
                if (h != null) j.optString("img").takeIf { s -> s.isNotEmpty() }?.let { b ->
                    runCatching { ua.dvoie.chat.ui.Seal.store(app, h, Crypto.b64d(b)) }
                }
                dao.setSealPeer(it.id, h)
            }
        }
        return false
    }

    // ---------------- Відправка ----------------

    /**
     * Час нового мого повідомлення: зараз, але не раніше за останнє в чаті. Годинник співрозмовника може поспішати — тоді моя відповідь ставала
     * вище за те, на що відповідаю, в обох. Більш ніж на 10 хвилин уперед не заглядаємо: там уже зламаний годинник, а не похибка.
     */
    internal suspend fun stamp(chatId: String): Long {
        val now = System.currentTimeMillis(); val last = dao.newestTs(chatId) ?: 0L
        return if (last >= now && last - now < 600_000L) last + 1 else now
    }

    private fun Msg.payload(): JSONObject {
        val j = JSONObject().put("k", "msg").put("t", type).put("ts", ts)
        text?.let { j.put("x", it) }
        replyTo?.let { j.put("r", it) }
        waveform?.let { j.put("wf", it) }
        ua.dvoie.chat.ui.Plan.bare(preview)?.let { runCatching { j.put("lp", JSONObject(it)) } }
        if (silent) j.put("s", true)
        if (urgent) j.put("u", true)
        if (openAt > 0) j.put("oa", openAt)
        if (once) j.put("o", true)
        if (once && onceSec > 0) j.put("os", onceSec)
        if (fwd) j.put("fw", true)
        if (edited) j.put("ed", true)   // виправили ще до того, як пішло
        if (type == "voice" && ua.dvoie.chat.call.Radio.isMine(id)) ua.dvoie.chat.call.Radio.mark(id, j)   // з рації: в іншого звучить одразу
        if (remotePath != null) {
            j.put("m", JSONObject()
                .put("p", remotePath).put("k", mediaKey).put("mime", mime)
                .put("w", width).put("h", height).put("d", durationMs)
                .put("n", fileName ?: "").put("s", fileSize).put("th", thumb ?: "").put("hs", fileHash ?: ""))
        }
        return j
    }

    /** Відправка, яку повторювати марно: сервер відмовив за правилами, чату вже немає, файлу немає. */
    private class PermanentSendError(msg: String) : Exception(msg)

    private fun isPermanent(e: Throwable): Boolean = e is PermanentSendError || e is java.io.FileNotFoundException ||
        // сховище відмовило за правилами (не учасник групи, файл понад 200 МБ) — повтор не допоможе: «!», людина повторить сама
        (e is com.google.firebase.storage.StorageException && e.errorCode == com.google.firebase.storage.StorageException.ERROR_NOT_AUTHORIZED) ||
        (e is com.google.firebase.firestore.FirebaseFirestoreException && e.code in setOf(
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.INVALID_ARGUMENT,
            com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND))

    /** Шифротекст Signal для одного отримувача. Немає ключів чи вони змінились — помилка, а не слабший спосіб. */
    internal suspend fun signalBody(peer: String, plain: ByteArray): Map<String, Any> {
        if (displaced) {   // пишуть саме звідси — цей телефон знову чинний; у фоні — чекаємо, поки відкриють
            if (!foreground) throw java.io.IOException("account is on another phone")
            startSync(); ensureKeyPublished()
        }
        if (!ua.dvoie.chat.signal.Sig.ready) runCatching { ua.dvoie.chat.signal.Sig.init(app) }   // збій Keystore на старті — пробуємо ще
        if (Trust.blocked(peer)) throw KeyChanged(peer)
        val bundle = if (ua.dvoie.chat.signal.Sig.hasSession(peer)) null
            else fetchProfile(peer)?.sig?.let { ua.dvoie.chat.signal.Bundle.fromMap(it) }
        if (!ua.dvoie.chat.signal.Sig.hasSession(peer) && bundle == null) throw java.io.IOException("signal keys missing")
        if (bundle != null && ua.dvoie.chat.signal.Sig.isRetired(peer, bundle.identity)) throw java.io.IOException("stale profile")   // старий профіль із кешу — повторимо
        val (t, b) = try { ua.dvoie.chat.signal.Sig.encrypt(peer, plain, bundle) }
            catch (e: org.signal.libsignal.protocol.UntrustedIdentityException) { throw KeyChanged(peer) }
        return mapOf("v" to 2, "st" to t, "ct" to Crypto.b64e(b))
    }

    /**
     * Те саме повідомлення кільком людям групи, з якими розмову вже налагоджено: зсунуті ключі пишемо на диск раз на пачку, а не раз на людину
     * (у групі на 30 людей це 30 записів на кожне «привіт»). Кого тут немає — звичайною дорогою ([signalBody]): там і ключі, і причини відмови.
     */
    internal fun signalBodies(to: List<String>, plain: ByteArray): Map<String, Map<String, Any>> {
        val sig = ua.dvoie.chat.signal.Sig
        if (displaced || !sig.ready) return emptyMap()
        return sig.batch { to.mapNotNull { p ->
            if (Trust.blocked(p) || !sig.hasSession(p)) null
            else runCatching { sig.encrypt(p, plain, null) }.getOrNull()?.let { (t, b) -> p to mapOf("v" to 2, "st" to t, "ct" to Crypto.b64e(b)) }
        }.toMap() }
    }

    internal fun permanent(msg: String): Exception = PermanentSendError(msg)

    internal suspend fun sendPayload(chatId: String, docId: String, j: JSONObject) {
        if (j.optString("k", "msg") == "msg") Late.sending(chatId, docId)   // саме тут, а не до вивантаження: поки відео вантажилось, могли прочитати пізніший текст
        if (Groups.isGroupId(chatId)) { Groups.fanout(chatId, docId, j, onlyTo[docId]?.let { listOf(it) }); return }
        val me = uid ?: throw PermanentSendError("not signed in")
        val chat = dao.chat(chatId) ?: throw PermanentSendError("chat $chatId missing")
        val peer = chat.peerUid
        j.put("_id", docId) // прив'язка до id документа: сервер не зможе «пересадити» шифротекст в інше повідомлення
        val plain = j.toString().toByteArray()
        // Протокол Signal (Double Ratchet + PQXDH). Не вдалося (немає мережі, ключів, збій) — помилка й повтор, а не слабший спосіб.
        // Уже пішло мережею Dvoie — той самий шифротекст (інакше ключі Signal зрушились би вдруге, а отримувач — два варіанти)
        val body: Map<String, Any> = ua.dvoie.chat.data.mesh.Mesh.bodyFor(docId) ?: signalBody(peer, plain)
        // Немає інтернету — одразу й у мережу Dvoie (телефони поруч понесуть); ледь живий (немає відповіді) — теж
        val mesh = ua.dvoie.chat.data.mesh.Mesh
        val forMesh = mesh.on.value && j.optString("k", "msg") == "msg"   // лише самі повідомлення, не службове
        if (forMesh && (!Net.online.value || mesh.testNoServer)) mesh.offerOwn(chatId, docId, me, peer, body)
        if (mesh.testNoServer && j.optString("k", "msg") == "msg") throw java.net.SocketTimeoutException("test: no server")
        try {
            putEnvelope(fs.collection("chats").document(chatId).collection("messages").document(docId),
                mapOf("from" to me, "to" to peer, "ts" to FieldValue.serverTimestamp()) + body)
        } catch (e: java.net.SocketTimeoutException) {
            if (forMesh) mesh.offerOwn(chatId, docId, me, peer, body)
            throw e
        }
        mesh.ownSent(docId)
        if (forMesh) mesh.shareKeyIfNeeded(chatId)
    }

    /** Передати співрозмовникові мій ключ пари мережі Dvoie (через Signal). true — сервер прийняв. */
    internal suspend fun sendMeshKey(chatId: String, key: String, group: String? = null, to: String? = null): Boolean = runCatching {
        val j = JSONObject().put("k", "meshk").put("key", key)
        // окремого чату з людиною може не бути — тоді через спільну групу, але лише їй
        if (group != null && to != null && dao.chat(chatId) == null) Groups.fanout(group, uuid(), j, listOf(to)).isEmpty() else { sendPayload(chatId, uuid(), j); true }
    }.getOrDefault(false)

    /** Мережа Dvoie повернула підтвердження мого повідомлення: [got] — отримав сам адресат (✓✓), інакше воно дійшло до сервера через чийсь інтернет (✓). */
    internal suspend fun meshState(id0: String, got: Boolean) {
        val id = id0.substringBefore('_')
        // група: дійшло ще не всім — «надіслано» не ставимо, інакше решті звичайною дорогою вже не піде
        if (id != id0 && (ua.dvoie.chat.data.mesh.Mesh.left(id) || !ua.dvoie.chat.data.mesh.Mesh.isWhole(id))) return
        val m = dao.msg(id)?.takeIf { it.fromMe && !it.deleted } ?: return
        if (m.status >= if (got) 2 else 1) return
        Late.sent(m, if (got) emptyList() else if (id != id0) Groups.membersOf(m.chatId).map { it.uid }.filter { it != uid } else listOfNotNull(m.chatId.split('_').firstOrNull { it != uid }))
        if (dao.raiseStatus(id, if (got) 2 else 1) == 0) return
        Late.settle(m.chatId)
        Trail.add(if (got) "mesh got" else "mesh relayed")
        if (got && !foreground && !ua.dvoie.chat.ui.Prefs.isMuted(m.chatId)) dao.chat(m.chatId)?.let { Notifier.showMeshGot(app, m.chatId, it.peerName) }
    }

    /** Конверт мережі Dvoie, розгорнутий ключем пари: мій, від співрозмовника цього чату — показати як звичайний. */
    internal suspend fun receiveMesh(chatId: String, id: String, h: JSONObject): Boolean {
        val me = uid ?: return false
        if (Groups.isGroupId(h.optString("chat"))) return receiveMeshGroup(chatId, id, h, me)
        val chat = dao.chat(chatId) ?: return false
        if (chat.isGroup || h.optString("chat") != chatId || h.optString("to") != me || h.optString("from") != chat.peerUid) return false
        // «не вдалося розшифрувати» — не отримано: ✓✓ за таке не даємо, конверт піде далі до сервера
        suspend fun here() = dao.msg(id)?.let { it.mime != UNREAD } == true
        if (dao.msg(id)?.let { it.type != TOMB } == true) return here()   // «надгробок» розбере звичайна обробка
        val data = mapOf<String, Any?>("from" to h.optString("from"), "to" to me, "v" to h.optLong("v"),
            "st" to h.optLong("st"), "ct" to h.optString("ct"))
        return processInbound(chatId, Inbound(id, data, System.currentTimeMillis(), null)) || here()
    }

    /** Те саме для групи: [pair] — ключ пари, яким розгорнули конверт, тож автор — саме та людина. */
    private suspend fun receiveMeshGroup(pair: String, id: String, h: JSONObject, me: String): Boolean {
        val gid = h.optString("chat"); val from = h.optString("from"); val msg = id.substringBefore('_')
        if (h.optString("to") != me || id != ua.dvoie.chat.data.mesh.Mesh.groupId(msg, me) || pair != ua.dvoie.chat.data.mesh.Mesh.pair(me, from)) return false
        val g = dao.chat(gid) ?: return false
        if (!Groups.active(g) || Groups.members(g).none { it.uid == from }) return false
        suspend fun here() = dao.msg(msg)?.let { it.mime != UNREAD } == true
        if (dao.msg(msg)?.let { it.type != TOMB } == true) return here()
        val data = mapOf<String, Any?>("from" to from, "to" to me, "v" to h.optLong("v"), "st" to h.optLong("st"), "ct" to h.optString("ct"))
        return processInbound(gid, Inbound("$msg.$me", data, System.currentTimeMillis(), null)) || here()
    }

    /**
     * Записати конверт і дочекатись сервера.
     * - Відповіді немає [WRITE_WAIT] — вважаємо спробу невдалою (фоновий робітник повторить), а не чекаємо вічно з «годинником».
     *   Сам запис лишається в черзі Firestore й може дійти пізніше.
     * - Тому повтор може застати свій же конверт на сервері (попередня спроба дійшла, а відповідь загубилась). Правила
     *   забороняють його перезаписувати — це PERMISSION_DENIED, але повідомлення ДОСТАВЛЕНО: раніше людина бачила «!».
     */
    private suspend fun putEnvelope(ref: com.google.firebase.firestore.DocumentReference, data: Map<String, Any>, again: Int = 2) {
        try {
            ackOf(ref.path, listOf(ref)) { ref.set(data) }
        } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (e.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw e
            // Не змогли спитати (зв'язок) — це не відмова: повторимо пізніше, а не «!»
            val there = kotlinx.coroutines.withTimeoutOrNull(10_000) { ref.get(com.google.firebase.firestore.Source.SERVER).await() } ?: throw java.net.SocketTimeoutException("no server answer")
            if (there.getString("from") == uid) return
            // Конверт лежав, а поки питали, отримувач його забрав: кладемо ще раз (зайвий він відсіє за id). Справжня відмова повториться
            if (there.exists() || again == 0) throw e
            putEnvelope(ref, data, again - 1)
        }
    }
    internal const val WRITE_WAIT = 45_000L

    // Записи, на які ще немає відповіді. Firestore сам тримає їх у черзі (і після перезапуску), тож повтор не кладе ще одну копію, а чекає на ту саму:
    // інакше на поганій мережі кожні 45 с додавався такий самий конверт (фото — разом із вмістом), і черга росла швидше, ніж спорожнялась («хаос» 22.12.2026).
    private val writes = java.util.concurrent.ConcurrentHashMap<String, com.google.android.gms.tasks.Task<Void>>()

    /** Дочекатись сервера; немає відповіді [WRITE_WAIT] — SocketTimeoutException, запис лишається в черзі. */
    internal suspend fun ackOf(key: String, docs: List<com.google.firebase.firestore.DocumentReference>, write: () -> com.google.android.gms.tasks.Task<Void>) {
        fun late(): Nothing = throw java.net.SocketTimeoutException("no server ack")
        val t = writes[key] ?: run {
            // Лишилось у черзі від попереднього процесу — чекаємо на неї. Хоч один конверт пачки на сервері — прийнято всю (вона неподільна).
            // Немає жодного: удвох — його вже забрали (відмовити могли лише як повторові або якщо я не в чаті); у групі пачку могли відхилити
            // через того, хто щойно вийшов, — тоді надсилаємо ще раз (зайве отримувачі відсіють за id)
            if (docs.all { d -> runCatching { d.get(com.google.firebase.firestore.Source.CACHE).await().metadata.hasPendingWrites() }.getOrDefault(false) }) {
                kotlinx.coroutines.withTimeoutOrNull(WRITE_WAIT) { fs.waitForPendingWrites().await(); true } ?: late()
                val chat = docs[0].parent.parent!!
                val server = com.google.firebase.firestore.Source.SERVER
                if (kotlinx.coroutines.withTimeoutOrNull(15_000) {
                    docs.any { it.get(server).await().exists() } || !Groups.isGroupId(chat.id) && runCatching { chat.get(server).await().exists() }.getOrDefault(false)
                } ?: late()) return
            }
            write().also { writes[key] = it }
        }
        val ok = try { kotlinx.coroutines.withTimeoutOrNull(WRITE_WAIT) { t.await(); true } } catch (e: CancellationException) { throw e } catch (e: Exception) { writes.remove(key, t); throw e }
        if (ok == null) {
            // дійде пізніше — одразу поставити галочку, а не чекати наступного повтору
            val id = docs[0].id.substringBefore('.')
            t.addOnSuccessListener { scope.launch { delay(200); dao.msg(id)?.takeIf { it.fromMe && it.status == 0 && !it.deleted }?.let { deliver(it) } } }
            late()
        }
        writes.remove(key, t)
    }

    /**
     * Одна спроба одразу; не вдалося через мережу — не «!», а тихий повтор у фоні (SendWorker, до 15 спроб).
     * Безнадійні випадки deliverOnce сам позначає -1. Раніше одна невдача на слабкому інтернеті лишала «!» назавжди:
     * повтор був лише при зміні мережі чи перезапуску.
     */
    private suspend fun deliver(m0: Msg) {
        // Повтори тепер ідуть і з повернення в застосунок — та сама спроба не має йти двічі паралельно
        if (!inFlight.add(m0.id)) return
        try {
            // список міг застаріти: поки чекали, повідомлення вже пішло (робітник) або його видалили
            val cur = dao.msg(m0.id)
            if (cur == null || cur.status >= 1 || cur.deleted) return
            // Страховка ще ДО відповіді сервера: закрили застосунок, поки немає мережі, — повідомлення піде з фону саме,
            // а не чекатиме, доки його відкриють знову. Зазвичай відповідь приходить за частки секунди й задача не створюється.
            val guard = scope.launch {
                if (Net.online.value) delay(3_000)
                enqueueSend(m0.id, delaySec = 15)
            }
            val sent = try { deliverOnce(cur) } finally { guard.cancel() }
            if (sent) return
            if (dao.msg(m0.id)?.status == 0) enqueueSend(m0.id, delaySec = 10)
        } finally { inFlight.remove(m0.id) }
    }

    /** Типи з власним файлом. «sticker» — лише свій (з набору, `localPath`); стікер KLIPY має тільки посилання й файлу не має. */
    private val MEDIA_TYPES = setOf("image", "video", "voice", "file", "round", "sticker")
    /** Межа сховища на один файл (storage.rules: < 200 МБ), із запасом на шифрування. */
    private const val MAX_UPLOAD = 199L * 1024 * 1024
    /** До цього розміру файл їде прямо в зашифрованому повідомленні (голосові до ~1,5 хв, дрібні фото). */
    private const val INLINE_MAX = 350_000L
    /** Рація в групі: голос × учасників, що ще їде прямо в повідомленнях (10 с для ~13 людей); більше — через сховище. */
    private const val RADIO_GROUP_MAX = 400_000L

    /**
     * Одна спроба доставки; false — не вдалося (мережа тощо), статус не чіпаємо — фоновий робітник повторить.
     * Дрібні голосові/фото — одним записом (без окремого завантаження файлу): удвічі швидше і в автобусі.
     */
    /** Інтернету немає, а мережа Dvoie ввімкнена: повідомлення понесуть телефони поруч. */
    private fun byMesh(m: Msg): Boolean { val x = ua.dvoie.chat.data.mesh.Mesh; return x.on.value && (!Net.online.value || x.testNoServer) }

    /** Надіслати стиснуту копію просто в повідомленні. false — легшої не вийшло, хай іде звичайною дорогою. */
    private suspend fun sendLite(m: Msg): Boolean {
        val people = if (Groups.isGroupId(m.chatId)) Groups.membersOf(m.chatId).size.coerceAtLeast(1) else 1
        val c = Lite.make(app, m, if (byMesh(m)) Lite.MESH else Lite.SLOW / people) ?: return false
        // винні чітке — записуємо до надсилання: застосунок можуть убити між ними
        if (!m.once) dao.setLite(m.id, true)
        Metrics.count("send_lite"); Trail.add("lite ${m.type} ${c.file.length() / 1000}k")
        sendPayload(m.chatId, m.id, m.payload().put("lq", 1).put("m", JSONObject()
            .put("inl", Crypto.b64e(c.file.readBytes())).put("mime", c.mime).put("w", c.w).put("h", c.h).put("d", m.durationMs)
            .put("n", m.fileName ?: "").put("s", c.file.length()).put("th", if (byMesh(m)) "" else m.thumb ?: "")))
        c.file.delete(); if (!m.once) wakeToSend("clear", 120_000)
        return true
    }

    private val clearGate = Mutex()
    /** Чітке замість стиснутого: зв'язок покращився — вивантажуємо й кажемо, де взяти. Ще повільно — чекаємо далі. */
    internal suspend fun sendClear() {
        if (inDecoy || !clearGate.tryLock()) return
        val d = dao
        try {
            for (m in d.owedClear()) {
                if (d !== dao) return   // базу перемкнули посеред заходу: «повідомлення немає» — неправда, доробимо потім
                val f = m.localPath?.let { File(it) }
                if (f?.exists() != true || System.currentTimeMillis() - m.ts > 30 * 86_400_000L) { dao.setLite(m.id, false); continue }
                if (!Net.online.value) { wakeToSend("clear", 15 * 60_000); return }
                // чекає лише цей файл: чужий непідтверджений ключ чи одне велике відео не мають тримати решту
                if (Net.poor(f.length()) || Trust.blockedChat(m.chatId)) { wakeToSend("clear", 15 * 60_000); continue }
                if (!claimSend(m.id)) continue
                try {
                    val u = upload(m, watch = true)
                    if (d !== dao || isGone(m.id, d)) { wipe(u.path); continue }
                    dao.setHash(m.id, u.hash)
                    // спершу сигнал у надійну чергу, а тоді «не винні»: навпаки — вбили посередині, і чітке не дійшло б ніколи
                    sendControl(m.chatId, JSONObject().put("k", "hq").put("target", m.id).put("p", u.path).put("key", Crypto.b64e(u.key)).put("mime", m.mime ?: "").put("s", f.length()).put("w", m.width).put("h", m.height).put("hs", u.hash))
                    dao.setLite(m.id, false)
                } catch (e: CancellationException) { throw e }
                catch (e: PermanentSendError) { dao.setLite(m.id, false) }   // сервер такого не прийме ніколи — лишається стиснуте
                catch (e: Exception) { if (e !is TooSlow) logError("clear", e); wakeToSend("clear", 15 * 60_000); return }
                finally { setProgress(m.id, null); releaseSend(m.id) }
            }
        } finally { clearGate.unlock() }
    }

    /** Чітке чекає на сервері — міняємо ним стиснуте. Поки файл звучить чи показується, не чіпаємо. */
    private suspend fun takeClear(): Boolean {   // false — зв'язок підвів: робітник спробує ще
        var ok = true
        val d = dao   // одна база на весь захід — див. [downloadPending]
        for (m in d.waitingClear()) {
            if (d !== dao) return ok
            if (ua.dvoie.chat.media.AudioPlayer.state.value.id == m.id || ua.dvoie.chat.media.RoundPlayer.isActive(m.id) || !claim(m.id)) continue
            val j = runCatching { JSONObject(m.hq!!) }.getOrNull(); val path = j?.optString("p").orEmpty()
            if ((j?.optLong("s") ?: 0L) > autoLimit()) { synchronized(claimed) { claimed.remove(m.id) }; continue }   // стиснуте вже є — чітке почекає Wi‑Fi
            val enc = File(app.cacheDir, "${m.id}.${System.nanoTime()}.dl")
            try {
                val mime = j!!.optString("mime").ifEmpty { m.mime }; val out = File(Media.dir(app), "${m.id}.hq.${Media.ext(mime, m.type)}"); val part = File(out.path + ".part")   // guard:same-part один файл качає лише хтось один — claim()
                if (Cloud.mine(path)) Cloud.get(path, enc) else st.reference.child(path).getFile(enc).await()
                val sum = Crypto.decryptFile(enc.inputStream(), part.outputStream(), Crypto.b64d(j.getString("key")))
                if (j.optString("hs").isNotEmpty() && sum != j.optString("hs") || !part.renameTo(out)) { part.delete(); d.setHq(m.id, null); continue }
                val gone = isGone(m.id, d)
                val saved = !gone && into(d) { it.setClear(m.id, out.path, mime, out.length(), j.optInt("w", m.width), j.optInt("h", m.height), j.optString("hs").ifEmpty { null }) } > 0
                // стару копію — трохи згодом: фото може бути саме відкрите на весь екран
                if (saved) m.localPath?.takeIf { it != out.path }?.let { old -> scope.launch { delay(120_000); File(old).delete() } } else out.delete()
                if ((saved || gone) && !shared(path)) wipe(path)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (e is CloudGone || (e as? com.google.firebase.storage.StorageException)?.errorCode == com.google.firebase.storage.StorageException.ERROR_OBJECT_NOT_FOUND || j == null) into(d) { it.setHq(m.id, null); 1 } else { ok = false; logError("clear_get", e); if (Cloud.mine(path)) withFallback(Unit) { Cloud.lost(m, clear = true) } } }
            finally { enc.delete(); synchronized(claimed) { claimed.remove(m.id) } }
        }
        return ok
    }

    private class Up(val path: String, val key: ByteArray, val hash: String)
    /** Передачі, які ми зупинили, але останній шматок ще в дорозі: повідомлення → задача. */
    private val stopping = java.util.concurrent.ConcurrentHashMap<String, com.google.firebase.storage.StorageTask<com.google.firebase.storage.UploadTask.TaskSnapshot>>()
    /** Зв'язок такий, що файл ітиме хвилинами: краще спершу стиснута копія. */
    internal class TooSlow : java.io.IOException("too slow")

    /**
     * Дочекатися вивантаження: скільки байтів прийняв сервер. [slow] — видно, що йде надто повільно: кидаємо [TooSlow] негайно, а не коли SDK Сховища нарешті «скасується».
     * Він дотягує поточний шматок (на «E» — ще десятки секунд), а тоді каже про скасування своїм StorageException, а не CancellationException: замість легкої копії
     * виходила «помилка», і кружечок чекав повтору (звіти з 2.23.2, 25.12.2026).
     */
    internal suspend fun uploaded(task: com.google.firebase.storage.StorageTask<com.google.firebase.storage.UploadTask.TaskSnapshot>, slow: kotlinx.coroutines.Deferred<Unit>): Long? {
        val done = task.asDeferred()
        return try { kotlinx.coroutines.selects.select { slow.onAwait { throw TooSlow() }; done.onAwait { it.metadata?.sizeBytes } } }
        catch (e: com.google.firebase.storage.StorageException) { throw if (slow.isCompleted) TooSlow() else e }
    }

    /** Адреса файла з чужого повідомлення: лише з теки цього чату або випадкова на Cloudflare. */
    internal fun fileAt(p: String, chatId: String, group: Boolean) = Cloud.valid(p, group) || p.startsWith((if (group) "gmedia/" else "media/") + "$chatId/") && ".." !in p
    /** Один файл на всю групу: отримувач його не стирає. */
    private fun shared(path: String) = path.startsWith("gmedia/") || path.startsWith("cf/14/")
    /** Файл у сховищі більше не потрібен. */
    private suspend fun wipe(path: String) { if (Cloud.mine(path)) Cloud.drop(path) else withFallback(Unit) { st.reference.child(path).delete().orLater(5_000); Unit } }   // не довше: зв'язок зник — черга не має стояти за цим

    /** За 12 с видно, що зв'язок поганий; заразом запам'ятовуємо його швидкість. */
    private fun crawls(gone: Long, all: Long) = (Net.online.value && Net.crawling(gone, all, 12_000)).also { if (it) Net.sent(maxOf(gone, 20_001), maxOf(12_000L, 12_000L * 20_001 / gone.coerceAtLeast(4_000))) }

    /** Зашифрований файл — через Cloudflare; false — не взяв, кладемо у Firebase. */
    private suspend fun viaCloud(m: Msg, path: String, enc: File, watch: Boolean, resumed: Boolean, kept: () -> Unit): Boolean = kotlinx.coroutines.coroutineScope {
        val all = enc.length(); val gone = java.util.concurrent.atomic.AtomicLong(); val t = System.currentTimeMillis()
        val eye = if (!watch || all < 60_000) null else launch {
            delay(12_000); if (crawls(gone.get(), all)) throw TooSlow()
            // усе «віддано», а відповіді немає: байти ще в черзі самого телефона, тож справжньої швидкості звідси не видно
            if (gone.get() >= all) { delay(6_000); if (crawls(all / 4, all)) throw TooSlow() }
        }
        val took = Cloud.put(path, enc, { gone.set(it); setProgress(m.id, it / all.toFloat(), wire = true) }, kept)
        eye?.cancel(); if (took) { if (resumed) Metrics.tally("upload_resumed") else Net.sent(all, System.currentTimeMillis() - t) }   // продовжене — не весь файл: швидкість вийшла б вигаданою
        took
    }

    /** Зашифрувати файл повідомлення й вивантажити. [watch] — кинути [TooSlow], якщо за 12 с видно, що це надовго. [google] — лише у Firebase. */
    private suspend fun upload(m: Msg, watch: Boolean, google: Boolean = false): Up {
        // Попередню спробу зупинено, але шматок (до 32 МБ), який вона саме слала, ще в дорозі. Продовжити поряд із ним — і в хмарі
        // той шматок опинився б двічі (сценарій 41, 24.12.2026). Він однаково корисний: чекаємо, доки доїде чи обірветься сам
        stopping[m.id]?.let { old -> while (old.isInProgress) delay(50); stopping.remove(m.id, old) }
        val src = File(m.localPath!!)
        val half = Halves.get(app, m.id, src)   // почали раніше й обірвались — продовжуємо той самий файл, а не вантажимо все наново
        val key = half?.key ?: Crypto.random(32)
        // Окремий файл на кожну спробу: інакше нова спроба перезапише його іншим ключем,
        // поки попередня ще вивантажує, і в хмару піде суміш, яку не розшифрувати
        val enc = half?.enc ?: File(app.cacheDir, "${m.id}.${System.nanoTime()}.enc")
        // група: окрема тека (правила сховища читають склад з документа групи); файл один на всіх.
        // Своя адреса на кожну спробу: перервана чи «завислá» попередня (систему зупинила задачу, слабкий
        // інтернет) не допише й не перезапише файл нової — отримувач не отримає суміш, яку не розшифрувати
        val name = "${m.id}_${System.currentTimeMillis().toString(36)}"
        val group = Groups.isGroupId(m.chatId); val inGoogle = if (group) "gmedia/${m.chatId}/$name" else "media/${m.chatId}/$name"
        // Почате продовжуємо там, де почали; нове — на Cloudflare, якщо туди дістаються всі, кому воно призначене
        val cloud = !google && if (half != null) Cloud.mine(half.path) else Cloud.takes(m.chatId)
        val session = half?.session?.takeIf { !Cloud.mine(half.path) }
        var path = half?.path?.takeIf { Cloud.mine(it) == cloud } ?: if (cloud) Cloud.fresh(group) else inGoogle
        val hash: String; val slow = kotlinx.coroutines.CompletableDeferred<Unit>(); var eye: Job? = null
        var kept = half != null    // почате записано: обірвемось — є з чого продовжити
        var later = false          // …і саме так і сталося: зашифрований файл не чіпаємо
        try {
            val t0 = System.currentTimeMillis()
            hash = half?.hash ?: Crypto.encryptFile(src.inputStream(), enc.outputStream(), key)
            val tEnc = System.currentTimeMillis() - t0
            // Сховище приймає до 200 МБ і відмовляє лише НАПРИКІНЦІ передачі (403 «terminated the upload session»):
            // так телефон годинами ганяв сотні МБ по колу (diag 05.12; найімовірніше — нестиснуте 4K-відео). Не починаємо.
            if (enc.length() >= MAX_UPLOAD) {
                if (foreground) withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(app, L("Файл завеликий: можна до 200 МБ"), android.widget.Toast.LENGTH_LONG).show()
                }
                throw PermanentSendError("too large: ${enc.length() / 1_048_576} МБ")
            }
            currentCoroutineContext().ensureActive()
            val expected = enc.length()
            if (cloud) {
                val took = try {
                    viaCloud(m, path, enc, watch && half == null, resumed = half != null) { if (!kept && expected > Halves.WORTH) kept = runCatching { Halves.keep(app, m.id, Halves.Half(path, key, hash, enc, Uri.EMPTY), src) }.isSuccess }
                } catch (e: TooSlow) { Cloud.drop(path); throw e }
                catch (e: CancellationException) { later = kept; throw e }
                catch (e: java.io.IOException) { later = kept; throw e }   // частину вже прийнято, а зв'язок зник: продовжимо звідти ж
                if (took) { Metrics.timing("upload_${m.type}", System.currentTimeMillis() - t0, mapOf("bytes" to expected, "encMs" to tEnc)); return Up(path, key, hash) }
                kept = false; path = inGoogle
            }
            val ref = st.reference.child(path)
            var gone = 0L; val tUp = System.currentTimeMillis()
            val task = (if (session != null) ref.putFile(Uri.fromFile(enc), com.google.firebase.storage.StorageMetadata.Builder().build(), session) else ref.putFile(Uri.fromFile(enc)))
                .addOnProgressListener { s ->
                    gone = s.bytesTransferred; if (s.totalByteCount > 0) setProgress(m.id, s.bytesTransferred / s.totalByteCount.toFloat(), wire = false)
                    if (!kept && expected > Halves.WORTH) s.uploadSessionUri?.let { kept = true; runCatching { Halves.keep(app, m.id, Halves.Half(path, key, hash, enc, it), src) }.onFailure { kept = false } }
                }
            // Загубилась лише остання відповідь («terminated the upload session»): файл уже в хмарі цілий, а повтор завершення
            // правила відхиляють (перезапис заборонено). Питаємо сервер, а не вантажимо все наново — так було з кружечками (diag 12.12)
            // Продовжуємо почате — не стежимо: після перерви SDK мовчить, доки не піде перший шматок, і «нуль за 12 с» скасував би сеанс разом з усім, що вже в хмарі
            eye = if (!watch || session != null || expected < 60_000) null else scope.launch { delay(12_000); if (crawls(gone, expected)) { slow.complete(Unit); task.cancel() } }
            val reported = try { uploaded(task, slow) }
            catch (e: CancellationException) {
                // pause, а не cancel: скасування стирає почате й на сервері. «Надто повільно» — саме скасували, продовжувати там нічого
                if (kept && !slow.isCompleted) { later = true; stopping[m.id] = task; task.pause() } else task.cancel()
                throw e
            }
            catch (e: com.google.firebase.storage.StorageException) {
                // Після помилки завершення довіряємо лише підтвердженню зі сховища.
                withFallback<Long?>(null) {
                    kotlinx.coroutines.withTimeoutOrNull(10_000) { ref.metadata.await().sizeBytes }
                } ?: run { later = kept && e.errorCode == com.google.firebase.storage.StorageException.ERROR_RETRY_LIMIT_EXCEEDED; throw e }   // мережі немає — продовжимо; сеанс зіпсовано — наступного разу наново
            }
            // Навіть успішна задача може не містити метаданих. Не віддаємо неперевірене посилання.
            val got = reported ?: kotlinx.coroutines.withTimeoutOrNull(10_000) { ref.metadata.await().sizeBytes }
                ?: throw java.io.IOException("upload metadata timeout")
            if (got != expected) {
                withFallback(Unit) { ref.delete().await(); Unit }
                throw java.io.IOException(L("upload truncated: {0} із {1} Б", got, expected))
            }
            if (session == null) Net.sent(expected, System.currentTimeMillis() - tUp) else Metrics.tally("upload_resumed")   // після продовження час не про весь файл: швидкість вийшла б вигаданою
            // шифрування й вивантаження окремо — видно, що саме гальмує (і з якою швидкістю мережі)
            Metrics.timing("upload_${m.type}", System.currentTimeMillis() - t0, mapOf("bytes" to enc.length(), "encMs" to tEnc))
        } finally {
            eye?.cancel()   // і після збою: інакше за 12 с він записав би «зв'язок повільний», і далі все йшло б стиснутим
            if (later) Metrics.tally("upload_later") else { Halves.drop(app, m.id); enc.delete() }
        }
        return Up(path, key, hash)
    }

    internal suspend fun deliverOnce(m0: Msg): Boolean {
        var m = m0
        // Ключ людини змінився й не підтверджений: повідомлення чекає з «годинником», після підтвердження піде само ([afterTrust])
        if (Trust.blockedChat(m0.chatId)) { dao.chat(m0.chatId)?.let { Trust.alert(it.chatId, it.peerUid) }; return true }
        // «Писати можуть лише адміни», а я не адмін: інакше в мене ✓, а в інших повідомлення мовчки відкидається
        // (відповідь зі сповіщення, пряме «Поділитися», відкладене до зміни правила) — одразу «!» (ревю 07.12)
        if (Groups.isGroupId(m0.chatId) && !Groups.canWrite(dao.chat(m0.chatId), uid)) {
            if (foreground) withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(app, L("Писати можуть лише адміни"), android.widget.Toast.LENGTH_LONG).show()
            }
            runCatching { dao.setStatus(m0.id, -1) }
            return false
        }
        // Автовидалення рахує від надсилання: повідомлення, що довго чекало мережі, інакше зникло б в отримувача одразу
        val ttl = ua.dvoie.chat.ui.ChatSafety.ttlOf(m0.chatId); val nowMs = System.currentTimeMillis()
        if (ttl > 0 && m0.openAt == 0L && nowMs - m0.ts > 60_000 && dao.setTs(m0.id, nowMs) == 1) m = m.copy(ts = nowMs)
        if (isGone(m0.id)) return true
        return try {
            val f = m.localPath?.let { File(it) }
            val needsFile = f != null && m.remotePath == null && m.type in MEDIA_TYPES
            // у групі файл один на всіх у сховищі; рація ж має звучати одразу — короткий голос кладемо кожному в його конверт
            val inline = needsFile && f!!.length() > 0 && if (Groups.isGroupId(m.chatId))
                ua.dvoie.chat.call.Radio.isMine(m.id) && f.length() * Groups.membersOf(m.chatId).size <= RADIO_GROUP_MAX
            else m.type in setOf("voice", "image", "sticker") && f.length() <= INLINE_MAX
            // Зв'язок дуже повільний (чи інтернету немає й понесуть телефони поруч) — спершу найлегша копія; чітке досилаємо, коли покращиться
            val slow = needsFile && !ua.dvoie.chat.call.Radio.isMine(m.id) && Lite.can(m.type) && (m.lite || byMesh(m) || Net.poor(f!!.length()))
            if (slow && sendLite(m)) {
            } else if (inline) {
                val j = m.payload().put("m", JSONObject()
                    .put("inl", Crypto.b64e(f!!.readBytes())).put("mime", m.mime ?: "")
                    .put("w", m.width).put("h", m.height).put("d", m.durationMs)
                    .put("n", m.fileName ?: "").put("s", f.length()).put("th", m.thumb ?: "").put("hs", Crypto.sha256(f).also { dao.setHash(m.id, it) }))
                sendPayload(m.chatId, m.id, j)
            } else {
                /** false — поки вивантажувалось, повідомлення видалили: не воскрешаємо й не надсилаємо. */
                suspend fun whole(watch: Boolean): Boolean {
                    if (needsFile) {
                        val u = upload(m, watch)
                        setProgress(m.id, null)
                        if (isGone(m.id) || dao.setRemote(m.id, u.path, Crypto.b64e(u.key)) == 0) { wipe(u.path); return false }
                        dao.setHash(m.id, u.hash)
                        m = m.copy(remotePath = u.path, mediaKey = Crypto.b64e(u.key), fileHash = u.hash)
                    }
                    sendPayload(m.chatId, m.id, m.payload()); return true
                }
                // легкої копії не вийшло (довге відео) — тоді хай повільно, але до кінця: інакше кожна спроба обривалась на 12-й секунді, і відео не йшло ніколи
                val ok = try { whole(watch = Lite.can(m.type) && !m.lite && !slow) }
                catch (e: TooSlow) { setProgress(m.id, null); sendLite(m) || whole(watch = false) }
                if (!ok) return true
            }
            // спершу запис «обігнали», тоді галочка: позначка «прочитано», що прийде між ними, інакше взяла б і це повідомлення
            onlyTo[m.id]?.let { Late.again(m.id, it) } ?: Late.sent(m, if (Groups.isGroupId(m.chatId)) Groups.membersOf(m.chatId).map { it.uid }.filter { it != uid } else listOfNotNull(m.chatId.split('_').firstOrNull { it != uid }))
            dao.raiseStatus(m.id, 1)
            Metrics.tally("out_${m.type}"); Metrics.first("send"); if (m.replyTo != null) Metrics.tally("use_reply"); if (m.once) Metrics.tally("use_once")
            // від «Надіслати» до галочки; те, що чекало мережі чи свого часу, — не про швидкість
            (System.currentTimeMillis() - m.ts).let { if (it < 600_000 && m.sendAt == 0L) Metrics.time("ack_${m.type}", it) }
            ua.dvoie.chat.call.Radio.delivered(m.id)
            applyMarks(m.chatId)
            scope.launch { flushOut(m.chatId) }
            // поки розсилали решті, людину могли підтвердити — її черга; не з redeliver, щоб не ходити по колу
            if (Groups.isGroupId(m.chatId) && !onlyTo.containsKey(m.id) && Trust.owesFor(m.id)) scope.launch { delay(1500); Trust.payOffAll() }
            Net.proof()
            if (foreground && m.ts > System.currentTimeMillis() - 60_000) ua.dvoie.chat.ui.SoundFx.send()
            true
        } catch (e: CancellationException) {
            // Робітника зупинила система (зникла мережа, ліміт часу) — WorkManager сам перезапустить; це не помилка
            setProgress(m0.id, null)
            throw e
        } catch (e: KeyChanged) {
            setProgress(m0.id, null)
            Trust.alert(m0.chatId, e.peer)
            true
        } catch (e: Exception) {
            // тип і група — щоб у звіті розробника було видно, що саме не йде (без вмісту й адрес)
            val mb = m0.localPath?.let { File(it).length() / 1_048_576 }?.takeIf { m0.type in MEDIA_TYPES }
            if (e !is java.net.SocketTimeoutException)   // просто немає відповіді — не помилка, повторимо
            logError("deliver:${m0.type}" + (if (Groups.isGroupId(m0.chatId)) "/g" else "") + (mb?.let { ":${it}МБ" } ?: ""), e)
            setProgress(m0.id, null)
            // безнадійні випадки одразу позначаємо «не надіслано» (людина побачить і зможе повторити),
            // замість 15 повторів у фоні
            Metrics.tally("fail_${m0.type}")
            if (isPermanent(e)) runCatching { hopeless(m0.id, true); dao.setStatus(m0.id, -1) }
            false
        }
    }

    /** Надіслати медіа через WorkManager: доїде навіть якщо застосунок закрили, повторить, коли з'явиться мережа. */
    fun enqueueSend(id: String, delaySec: Long = 0) {
        val b = androidx.work.OneTimeWorkRequestBuilder<SendWorker>()
            .setInputData(androidx.work.workDataOf("id" to id))
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 10, java.util.concurrent.TimeUnit.SECONDS)
        // Відкладену (страхувальну) задачу не можна робити «терміновою» — це обмеження Android.
        if (delaySec > 0) b.setInitialDelay(delaySec, java.util.concurrent.TimeUnit.SECONDS)
        else b.setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(app).enqueueUniqueWork("send_$id", ExistingWorkPolicy.KEEP, b.build())
    }

    /** Повідомлення, які зараз відправляються з самого застосунку (щоб страховка не дублювала). */
    private val inFlight = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    /** Одне повідомлення надсилає лише одна спроба: і застосунок, і фоновий робітник мають це взяти. */
    internal fun claimSend(id: String) = inFlight.add(id)
    internal fun releaseSend(id: String) { inFlight.remove(id) }

    /**
     * Відправити медіа одразу, з застосунку (швидко, як раніше), а фонову задачу — лише як страховку через 20 с:
     * на OnePlus/Xiaomi енергозбереження може відкладати фонові задачі надовго, тож покладатись лише на них не можна.
     */
    fun sendNow(id: String) = scope.launch {
        enqueueSend(id, delaySec = 20)
        if (!inFlight.add(id)) return@launch
        try {
            val m = dao.msg(id) ?: return@launch
            if (m.status >= 1 || m.deleted) return@launch
            if (m.type == "video") withFallback(m) { prepareVideo(m) }
            val ready = dao.msg(id) ?: return@launch
            if (!ready.deleted && ready.status == 0) deliverOnce(ready)
        } finally { inFlight.remove(id) }
    }

    /** Важке відео стискаємо до 720p (як Telegram) — у робітнику, тож переживе закриття застосунку. */
    internal suspend fun prepareVideo(m0: Msg): Msg = try {
        prepareVideoFile(m0)
    } finally {
        setProgress(m0.id, null)
    }

    private suspend fun prepareVideoFile(m0: Msg): Msg {
        var m = m0
        if (m.localPath == null || m.remotePath != null) return m
        if (m.localPath!!.endsWith("_c.mp4")) {
            // Уже стиснене. Повтор після перерваного другого проходу (систему зупинила задачу) — доганяємо з того, що є,
            // інакше лишиться «Файл завеликий» (ревю 07.12). Результат другого проходу (_f_c.mp4) не чіпаємо.
            val p = m.localPath!!
            if (m.type != "video" || p.endsWith("_f_c.mp4")) return m
            // Оригінал ($id.<розширення>) лишається, коли перше стиснення дало завелике: другий прохід — з нього (якісніше),
            // а потім прибираємо в будь-якому разі, щоб не лишився сиротою на сотні МБ
            val orig = Media.dir(app).listFiles { f -> f.name.startsWith("${m.id}.") }?.firstOrNull()
            val om = orig?.let { runCatching { Media.videoMeta(it) }.getOrNull() }
            val r = if (orig != null && om != null) fitVideo(m, orig.path, om.w, om.h) else fitVideo(m, p, m.width, m.height)
            if (r.localPath != p) File(p).delete()
            if (orig != null && r.localPath != orig.path) orig.delete()
            return r
        }
            // Відео стискаємо до 720p, якщо воно важке (як Telegram): у 5–20 разів менше трафіку й очікування.
        if (m.type == "video") {
            val bitrate = if (m.durationMs > 0) m.fileSize * 8_000L / m.durationMs else Long.MAX_VALUE
            // Економія трафіку: 480p і ~0,7 Мбіт/с (приблизно вдвічі легше за звичайне стиснення)
            val low = ua.dvoie.chat.ui.Prefs.lowData.value
            val side = if (low) 480 else 720
            if (minOf(m.width, m.height) > side || bitrate > (if (low) 900_000L else 1_800_000L)) {
                setProgress(m.id, 0f)
                val out = File(Media.dir(app), "${m.id}_c.mp4")
                val tc = System.currentTimeMillis()
                val ok = withFallback(false) { Media.compressVideo(app, File(m.localPath!!), out, m.width, m.height, { p -> setProgress(m.id, p * 0.5f) }, side, if (low) 700_000 else 1_500_000) }
                Metrics.timing("compress_video", System.currentTimeMillis() - tc, mapOf("ok" to ok, "in" to m.fileSize, "out" to out.length(),
                    "dur" to m.durationMs, "w" to m.width, "h" to m.height, "inKbps" to bitrate / 1000))
                if (ok && out.length() in 1 until m.fileSize) {
                    // Видаляємо джерело лише після запису нового шляху в Room.
                    val meta = runCatching { Media.videoMeta(out) }.getOrNull()
                    val next = m.copy(localPath = out.path, mime = "video/mp4", fileSize = out.length(),
                        width = meta?.w ?: m.width, height = meta?.h ?: m.height)
                    if (dao.setFile(m.id, out.path, "video/mp4", next.fileSize, next.width, next.height) == 0) { out.delete(); return m }   // видалили посередині
                    m = next
                } else out.delete()
                setProgress(m.id, null)
            } else {
                val out = File(Media.dir(app), "${m.id}_c.mp4")
                if (Media.stripVideo(File(m.localPath!!), out)) {
                    if (dao.setFile(m.id, out.path, "video/mp4", out.length(), m.width, m.height) == 0) { out.delete(); return m }
                    m = m.copy(localPath = out.path, mime = "video/mp4", fileSize = out.length())
                } else out.delete()
            }
            m = fitVideo(m, m0.localPath!!, m0.width, m0.height)
            // Оригінал більше не потрібен, якщо замість нього є стиснений файл
            if (m.localPath != m0.localPath) File(m0.localPath!!).delete()
        }
        return m
    }

    /**
     * Другий прохід: відео все ще ≥ MAX_UPLOAD (довге чи 4K/HDR, а перше стиснення не вдалося або замало) —
     * стискаємо з бітрейтом, розрахованим під ~190 МБ. Джерело — оригінал, якщо він ще є.
     * Не вийшло вкластися — лишаємо як є, deliverOnce покаже «Файл завеликий».
     */
    private suspend fun fitVideo(m0: Msg, origPath: String, origW: Int, origH: Int): Msg {
        var m = m0
        val cur = File(m.localPath ?: return m)
        val orig = File(origPath)
        if (m.fileSize < MAX_UPLOAD && cur.length() < MAX_UPLOAD) return m
        val durS = m.durationMs / 1000.0
        if (durS <= 0) return m
        // 190 МіБ (запас ~5% на накладні контейнера/шифрування й похибку кодека) мінус звук ~128 кбіт/с
        val kbps = (190.0 * 1024 * 1024 * 8 / durS / 1000 - 128).toLong()
        if (kbps < 250) return m // надто довге: навіть мінімальна якість не вкладається
        val side = if (kbps < 500) 360 else 480
        val src = if (orig.exists()) orig else cur
        // розміри джерела: compressVideo рахує з них масштаб
        val (sw, sh) = if (src == orig) origW to origH else m.width to m.height
        val out = File(Media.dir(app), "${m.id}_f_c.mp4")
        setProgress(m.id, 0.5f)
        val t = System.currentTimeMillis()
        val ok = withFallback(false) {
            Media.compressVideo(app, src, out, sw, sh, { p -> setProgress(m.id, 0.5f + p * 0.5f) }, side, (kbps * 1000).toInt())
        }
        val fits = ok && out.length() in 1 until MAX_UPLOAD
        Metrics.timing("compress_video_fit", System.currentTimeMillis() - t, mapOf("ok" to fits, "in" to src.length(), "out" to out.length(),
            "dur" to m.durationMs, "kbps" to kbps, "side" to side))
        if (fits) {
            val meta = runCatching { Media.videoMeta(out) }.getOrNull()
            val next = m.copy(localPath = out.path, mime = "video/mp4", fileSize = out.length(),
                width = meta?.w ?: m.width, height = meta?.h ?: m.height)
            if (dao.setFile(m.id, out.path, "video/mp4", next.fileSize, next.width, next.height) == 0) { out.delete(); return m }
            m = next
            if (cur != orig) cur.delete()
        } else out.delete()
        setProgress(m.id, null)
        return m
    }

    // Остаточна відмова («файл завеликий»): сама не повторюється — інакше кожне відкриття наново стискало б сотні мегабайтів. «Повторити» знімає.
    private val hopelessPrefs by lazy { app.getSharedPreferences("hopeless", Context.MODE_PRIVATE) }
    internal fun hopeless(id: String, on: Boolean) = hopelessPrefs.edit().apply { if (on) putBoolean(id, true) else remove(id) }.apply()

    private fun isUpload(m: Msg) = m.localPath != null && m.remotePath == null && m.type in MEDIA_TYPES

    /**
     * sendAt: 0 — одразу; >0 — відкласти до цього часу; -1 — коли співрозмовник буде в мережі.
     * silent — у співрозмовника сповіщення прийде без звуку; urgent — навпаки, пробʼє його тихий режим.
     */
    fun sendText(
        chatId: String, text: String, replyTo: String?,
        preview: String? = null, silent: Boolean = false, sendAt: Long = 0, openAt: Long = 0, urgent: Boolean = false,
        once: Boolean = false,   // одне це повідомлення — одноразове (довгий дотик на «Надіслати»)
        onceSec: Int = 0,        // …і зникне за стільки секунд після відкриття (0 — коли закриють)
        mode: Boolean = onceFor(chatId),   // режим чату саме зараз: поки корутина чекає черги, його могли вимкнути
        onLost: () -> Unit = {},           // база не прийняла (скінчилось місце): поле вже порожнє — повернути текст людині
        fromField: Boolean = false,        // саме набране в полі чату: воно й було чернеткою. Решта (відповідь зі сповіщення, кнопки, «Поділитися») недописаного не чіпає
    ) = scope.launch {
        Metrics.count(if (urgent) "send_urgent" else if (openAt > 0) "send_capsule" else if (sendAt != 0L) "send_scheduled" else "send_text")
        val isOnce = once || mode
        val m = Msg(uuid(), chatId, true, "text", text.trim(), stamp(chatId), 0, replyTo,
            preview = if (openAt > 0 || isOnce) null else preview, silent = silent, sendAt = sendAt, openAt = openAt, urgent = urgent && !silent,
            once = isOnce, onceSec = if (isOnce) onceSec else 0)
        try { dao.insert(m) } catch (e: android.database.SQLException) {
            withContext(Dispatchers.Main) { onLost(); android.widget.Toast.makeText(app, L("Замало вільного місця на телефоні"), android.widget.Toast.LENGTH_LONG).show() }
            throw e
        }
        if (fromField) saveDraft(chatId, "")
        ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
        if (sendAt > 0) { scheduleSend(sendAt); return@launch }
        if (sendAt == -1L && Groups.isGroupId(chatId)) { sendOrHold(m); return@launch }
        if (sendAt == -1L) { if (hereNow(dao.chat(chatId)?.peerUid)) flushWhenOnline(chatId); return@launch }
        deliver(m)
    }

    /**
     * Щойно створене повідомлення будь-якого типу: одразу, у свій час (sendAt > 0) чи коли співрозмовник
     * буде в мережі (-1). Відкладене медіа лежить на телефоні й вивантажується лише в момент надсилання.
     */
    private suspend fun sendOrHold(m: Msg) {
        when {
            m.sendAt > 0 -> { Metrics.count("send_scheduled_${m.type}"); scheduleSend(m.sendAt) }
            // «коли буде в мережі» — лише для однієї людини; у групі це чекало б вічно
            m.sendAt == -1L && Groups.isGroupId(m.chatId) -> if (dao.release(m.id, stamp(m.chatId), -1L) == 1) dao.msg(m.id)?.let { dispatchHeld(it) }
            m.sendAt == -1L -> if (hereNow(dao.chat(m.chatId)?.peerUid)) flushWhenOnline(m.chatId)
            isUpload(m) -> sendNow(m.id)
            else -> deliver(m)
        }
    }

    /** Відкладене, якому настав час: медіа — через вивантаження (з фоновою страховкою), решта — одразу. */
    private suspend fun dispatchHeld(m: Msg) { if (isUpload(m)) sendNow(m.id) else deliver(m) }

    // Одноразовий режим фіксуємо в мить натискання (значення за замовчуванням рахується ще до корутини): підготовка великого відео триває
    // десятки секунд, і вимкнений тим часом режим робив його звичайним, а альбом — наполовину одноразовим (рев'ю 22.12.2026).
    fun sendMedia(chatId: String, uri: Uri, type: String, replyTo: String?, sendAt: Long = 0, once: Boolean = onceFor(chatId)) = scope.launch {
        val m = prepareMedia(chatId, uri, type, replyTo, sendAt, once)?.copy(ts = stamp(chatId)) ?: return@launch
        dao.insert(m)
        sendOrHold(m)
    }

    /**
     * Кілька фото й відео за раз: готуємо по троє водночас, а в чат ставимо в тому порядку, як вибрали, —
     * тоді в обох це один альбом ([Albums]). Не підготувалось одне — решта все одно піде.
     * [caption] — підпис: їде в останньому фото й стоїть під альбомом (показують його всі версії, а писати можна з 2.23.2). Те фото не підготувалось — піде окремим повідомленням.
     */
    fun sendAlbum(chatId: String, uris: List<Uri>, replyTo: String?, sendAt: Long = 0, once: Boolean = onceFor(chatId), caption: String? = null) = scope.launch {
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        val ready = uris.map { u ->
            async {
                gate.acquire()
                try {
                    val video = Media.mimeOf(app, u).orEmpty().startsWith("video/")
                    prepareMedia(chatId, u, if (video) "video" else "image", replyTo, sendAt, once)
                } finally { gate.release() }
            }
        }
        var ts = 0L; var said = caption.isNullOrBlank()
        ready.forEachIndexed { i, r ->
            val m0 = r.await() ?: return@forEachIndexed
            ts = maxOf(stamp(chatId), ts + 1)
            val m = m0.copy(ts = ts, text = if (i == ready.lastIndex && !said) caption!!.trim().also { said = true; Metrics.count("caption") } else m0.text)
            dao.insert(m)
            sendOrHold(m)
        }
        if (!said) sendText(chatId, caption!!, replyTo, sendAt = sendAt).join()
        if (caption != null && dao.chat(chatId)?.draft?.trim() == caption.trim()) saveDraft(chatId, "")   // поки готували фото, могли написати нове — його не чіпаємо
    }

    private suspend fun prepareMedia(chatId: String, uri: Uri, type: String, replyTo: String?, sendAt: Long, once: Boolean): Msg? {
        val id = uuid()
        activity(chatId, if (type == "image") "photo" else type)
        ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
        try {
            // скільки йде підготовка (для відео — стиснення): розмір до й після, тривалість
            val t0 = System.currentTimeMillis()
            val srcSize = runCatching { app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
            val i = Media.import(app, uri, id, type)
            Metrics.timing("prepare_$type", System.currentTimeMillis() - t0, mapOf("in" to srcSize, "out" to i.size, "dur" to i.dur,
                "lowData" to ua.dvoie.chat.ui.Prefs.lowData.value))
            // сховище приймає до 200 МБ (storage.rules) — більший файл ніколи не пішов би, лише висів би «надсилається»
            if (type == "file" && i.size >= MAX_UPLOAD) {
                File(i.path).delete()
                withContext(Dispatchers.Main) { android.widget.Toast.makeText(app, L("Файл завеликий: можна до 200 МБ"), android.widget.Toast.LENGTH_LONG).show() }
                return null
            }
            return Msg(id, chatId, true, type, null, System.currentTimeMillis(), 0, replyTo,
                localPath = i.path, mime = i.mime, width = i.w, height = i.h, durationMs = i.dur,
                fileName = i.name, fileSize = i.size, thumb = i.thumb, sendAt = sendAt, once = once)
        } catch (e: CancellationException) { throw e
        } catch (e: Throwable) {   // і OutOfMemoryError на величезному фото
            logError("sendMedia", e)
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(app, if (Media.dir(app).usableSpace < 5_000_000L) L("Замало вільного місця на телефоні") else if (type == "image") L("Не вдалося відкрити фото") else L("Не вдалося підготувати файл"), android.widget.Toast.LENGTH_LONG).show()
            }
            return null
        }
    }

    fun sendVoice(chatId: String, id: String, file: File, durationMs: Long, waveform: String?, replyTo: String?, sendAt: Long = 0, radio: Boolean = false, once: Boolean = !radio && onceFor(chatId)) = scope.launch {
        Metrics.count(if (radio) "send_radio" else "send_voice")
        if (radio) ua.dvoie.chat.call.Radio.sent(id)
        ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
        val m = Msg(id, chatId, true, "voice", null, stamp(chatId), 0, replyTo,
            localPath = file.path, mime = if (file.extension == "ogg") "audio/ogg" else "audio/mp4", durationMs = durationMs, fileSize = file.length(), waveform = waveform, played = false,
            sendAt = sendAt, once = once)
        dao.insert(m)
        sendOrHold(m)
    }

    /** GIF або стікер KLIPY: у зашифрованому повідомленні лише посилання (так вимагають умови KLIPY). */
    fun sendGif(chatId: String, url: String, w: Int, h: Int, sticker: Boolean, replyTo: String?, pack: String? = null, sendAt: Long = 0, once: Boolean = onceFor(chatId)) = scope.launch {
        // Свій стікер (з набору людини, `url` — шлях до файлу на телефоні): копія в теку медіа й далі — як фото, наскрізно
        // зашифровано (дрібний файл їде прямо в повідомленні). Копія — щоб видалення набору не зачепило вже надіслане.
        if (sticker && url.startsWith("/")) {
            val id = uuid()
            // анімований стікер із каталогу — Lottie (.json), решта — WebP
            val lottie = url.endsWith(".json")
            val f = runCatching { File(url).copyTo(File(Media.dir(app), "$id." + if (lottie) "json" else "webp"), overwrite = true) }
                .onFailure { logError("sendSticker", it) }.getOrNull() ?: return@launch
            ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
            Metrics.count("send_own_sticker")
            val m = Msg(id, chatId, true, "sticker", null, stamp(chatId), 0, replyTo,
                localPath = f.path, mime = if (lottie) "application/json" else "image/webp", width = w, height = h, fileSize = f.length(), sendAt = sendAt, once = once)
            dao.insert(m)
            sendOrHold(m)
            return@launch
        }
        val m = Msg(uuid(), chatId, true, if (sticker) "sticker" else "gif", null, stamp(chatId), 0, replyTo,
            remotePath = url, width = w, height = h, mime = "image/webp", fileName = pack, sendAt = sendAt, once = once)
        dao.insert(m)
        sendOrHold(m)
    }

    /** Готовий файл з телефона (напр. набір стікерів `.dvstk`) — як звичайний файл, наскрізно зашифровано. */
    fun sendFile(chatId: String, file: File, name: String, mime: String, once: Boolean = onceFor(chatId)) = scope.launch {
        val id = uuid()
        val f = runCatching { file.copyTo(File(Media.dir(app), "$id.${file.extension.ifEmpty { "bin" }}"), overwrite = true) }
            .onFailure { logError("sendFile", it) }.getOrNull() ?: return@launch
        ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
        val m = Msg(id, chatId, true, "file", null, stamp(chatId), 0, null,
            localPath = f.path, mime = mime, fileName = name, fileSize = f.length(), once = once)
        dao.insert(m)
        sendOrHold(m)
    }

    /** Відеокружечок: шифрується і передається як звичайне медіа. */
    fun sendRound(chatId: String, id: String, file: File, durationMs: Long, replyTo: String?, sendAt: Long = 0, once: Boolean = onceFor(chatId)) = scope.launch {
        Metrics.count("send_round")
        ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
        val i = runCatching { Media.videoMeta(file) }.getOrNull()
        val m = Msg(id, chatId, true, "round", null, stamp(chatId), 0, replyTo,
            localPath = file.path, mime = "video/mp4", width = i?.w ?: 1, height = i?.h ?: 1,
            durationMs = durationMs, fileSize = file.length(), thumb = i?.thumb, played = false, sendAt = sendAt, once = once)
        dao.insert(m)
        sendOrHold(m)
    }

    /**
     * Чи можна переслати: не одноразове, не запечатана капсула, не дзвінок/маячок; медіа — лише вже на телефоні
     * (файл з хмари іншому чату не віддати: у кожного чату своя тека й свій ключ).
     */
    fun canForward(m: Msg): Boolean {
        if (m.once || m.deleted || m.openAt > System.currentTimeMillis() || (m.fromMe && m.status == 0 && m.sendAt != 0L)) return false
        return when (m.type) {
            "text", "location" -> !m.text.isNullOrEmpty()
            "gif" -> m.remotePath != null
            "sticker" -> if (m.localPath != null) m.dl == 0 && File(m.localPath).exists() else m.remotePath?.startsWith("https://") == true && m.mediaKey == null   // свій стікер ще не завантажено — пересилати нічого
            in MEDIA_TYPES -> m.localPath != null && m.dl == 0 && File(m.localPath).exists()
            else -> false
        }
    }

    /**
     * Переслати в інші чати: кожне — нове повідомлення з позначкою «Переслано» (хто автор — не передаємо).
     * Медіа — копія файлу, яка шифрується наново своїм ключем і вивантажується в теку того чату.
     * [done] — що сказати, коли все справді додано; чогось не вдалося скопіювати (скінчилось місце) — кажемо саме це, а не «Переслано».
     */
    fun forward(src: List<Msg>, chatIds: List<String>, onceIn: Set<String> = chatIds.filter(::onceFor).toSet(), done: String? = null) = scope.launch {
        var lost = 0
        val list = src.filter { canForward(it) }.sortedBy { it.ts }
        Metrics.count("forward")
        for (chatId in chatIds) {
            val base = stamp(chatId)
            ua.dvoie.chat.ui.Shortcuts.used(app, chatId)
            list.forEachIndexed { i, s ->
                val id = uuid()
                // відео вже стиснуте відправником — «_c» не дає стискати вдруге
                val out = if (s.type !in MEDIA_TYPES || (s.type == "sticker" && s.localPath == null)) null
                    else File(Media.dir(app), if (s.type == "video") "${id}_c.mp4" else "$id.${File(s.localPath!!).extension.ifEmpty { "bin" }}")
                val path = if (out == null) null else runCatching { File(s.localPath!!).copyTo(out, overwrite = true).path }
                    .onFailure { logError("forward", it); out.delete() }.getOrNull() ?: run { lost++; return@forEachIndexed }   // недокопійоване прибираємо: воно й з'їло б останнє місце
                val once = chatId in onceIn
                val m = Msg(id, chatId, true, s.type, s.text, base + i, 0,
                    localPath = path, mime = s.mime, width = s.width, height = s.height, durationMs = s.durationMs,
                    fileName = s.fileName, fileSize = path?.let { File(it).length() } ?: s.fileSize, thumb = s.thumb,
                    remotePath = if ((s.type == "sticker" && s.localPath == null) || s.type == "gif") s.remotePath else null,
                    waveform = s.waveform, preview = if (once || ua.dvoie.chat.ui.Plan.parse(s.preview) != null || ua.dvoie.chat.ui.Ask.of(s) != null || ua.dvoie.chat.ui.Simple.of(s)) null else s.preview, once = once, fwd = true)
                dao.insert(m)
                sendOrHold(m)
            }
        }
        val say = if (lost > 0) L("Не вдалося переслати файлів: {0}", lost) else done
        if (say != null) withContext(Dispatchers.Main) { android.widget.Toast.makeText(app, say, if (lost > 0) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show() }
    }

    /** Запис про дзвінок у чаті: "v|секунди|1" (відео/голос, тривалість, чи відповіли). */
    fun sendCallLog(chatId: String, video: Boolean, durationMs: Long, answered: Boolean) = scope.launch {
        val m = Msg(uuid(), chatId, true, "call", (if (video) "v" else "a") + "|" + (durationMs / 1000) + "|" + (if (answered) 1 else 0),
            stamp(chatId), 0, durationMs = durationMs)
        dao.insert(m)
        deliver(m)
    }

    // ---------------- Одноразові ----------------

    /** Чати, де ввімкнено «одноразовий режим»: усе, що надсилаю звідти, — одноразове. Лише до виходу із застосунку. */
    /** Останній відомий вигляд чату зі списку — для першого кадру екрана чату (спільний перехід аватара). */
    val chatSeen = java.util.concurrent.ConcurrentHashMap<String, Chat>()
    private val _onceOn = MutableStateFlow<Set<String>>(emptySet())
    val onceOn = _onceOn.asStateFlow()
    fun setOnce(chatId: String, on: Boolean) = _onceOn.update { if (on) it + chatId else it - chatId }
    fun onceFor(chatId: String) = chatId in _onceOn.value

    /** Перша версія, що вміє одноразові (2.13.0). Старші показали б їх як звичайні — і їх можна було б зберегти. */
    const val ONCE_MIN_VC = 58

    /**
     * Хто в чаті ще на старій версії (одноразових не розуміє): імена; порожньо — можна вмикати.
     * null — не вдалося перевірити (немає мережі).
     */
    suspend fun onceBlockers(chatId: String): List<String>? = runCatching {
        val me = uid
        val c = dao.chat(chatId) ?: return@runCatching emptyList()
        val people = if (Groups.isGroupId(chatId)) Groups.members(c).filter { it.uid != me && it.role != "left" }.map { it.uid to it.name.ifEmpty { it.username } }
            else listOf(c.peerUid to c.peerName)
        // водночас: у групі на пів сотні людей по одному це тривало б секундами
        kotlinx.coroutines.withTimeout(15_000) { people.map { (u, n) -> async { n.takeIf { (fetchProfile(u)?.vc ?: 0) < ONCE_MIN_VC } } }.mapNotNull { it.await() } }
    }.getOrNull()

    /** Чи досить свіжа версія в людини, щоб підтверджувати нагадування ([Care]). null — не вдалося дізнатись. */
    suspend fun canConfirm(u: String): Boolean? = if (u == uid) true else runCatching { kotlinx.coroutines.withTimeout(10_000) { fetchProfile(u)?.vc?.let { it >= Care.MIN_VC } } }.getOrNull()

    /** Вміст одноразового: файл, текст, мініатюра — геть; лишається «переглянуто» (played). */
    private suspend fun wipeOnce(m: Msg) {
        m.localPath?.let { runCatching { File(it).delete() } }
        dao.wipeOnce(m.id)
    }

    /** Я закрив вхідне одноразове: стираю його й кажу відправникові (у нього теж зітреться). */
    fun closedOnce(id: String) = scope.launch {
        val m = dao.msg(id) ?: return@launch
        if (m.fromMe || !m.once || m.played) return@launch
        wipeOnce(m)
        runCatching { sendControl(m.chatId, JSONObject().put("k", "oview").put("target", id)) }
    }

    /** Я прослухав / переглянув вхідне голосове чи кружечок: позначаємо й повідомляємо відправника. Відео — лише в себе: там позначки в бульбашці немає. */
    fun markPlayed(id: String) = scope.launch {
        val m = dao.msg(id) ?: return@launch
        if (m.fromMe || m.played) return@launch
        dao.markPlayed(id)
        if (m.type != "video") tellPlayed(m)
    }

    /** Кажемо лише авторові: у групі решті 49 учасникам це ні до чого, а кожен сигнал — платний запис. */
    private suspend fun tellPlayed(m: Msg) {
        val j = JSONObject().put("k", "played").put("target", m.id)
        if (Groups.isGroupId(m.chatId)) runCatching { m.sender?.let { Groups.fanout(m.chatId, uuid(), j, listOf(it)) } } else runCatching { sendControl(m.chatId, j) }
    }

    /** «Позначити всі прослуханими» — справді всі, а не лише перші 500; порціями й по одному сигналу за раз. */
    fun markAllPlayed(chatId: String?, since: Long) = scope.launch {
        val upTo = System.currentTimeMillis()
        while (true) {
            val part = dao.unheardPage(chatId, since, upTo).ifEmpty { return@launch }
            dao.markPlayedAll(part.map { it.id })
            part.filter { it.type != "video" }.forEach { tellPlayed(it) }
        }
    }

    /** «Повторити» для «!»: стан беремо свіжий; файлу вже немає — кажемо прямо, а не крутимо годинник. */
    fun retry(m: Msg) = scope.launch {
        val cur = dao.msg(m.id) ?: return@launch
        if (cur.status != -1 || cur.deleted) return@launch
        if (isUpload(cur) && !File(cur.localPath!!).exists()) {
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(app, L("Файлу вже немає на телефоні — надішліть його заново"), android.widget.Toast.LENGTH_LONG).show()
            }
            return@launch
        }
        hopeless(cur.id, false)
        dao.setStatus(cur.id, 0)
        if (isUpload(cur)) sendNow(cur.id) else deliver(cur.copy(status = 0))
    }

    /** Плашка в чаті «Не надіслано: N» → повторити всі (від старших; порядок у співрозмовника — за часом написання). */
    fun retryAll(chatId: String) = scope.launch {
        // ті, чиїх файлів уже немає, пропускаємо мовчки: під ними й так написано «файлу вже немає»
        dao.unsent().filter { it.chatId == chatId && it.status == -1 && !(isUpload(it) && !File(it.localPath!!).exists()) }
            .sortedBy { it.ts }.forEach { retry(it) }
    }

    /** Мережа щойно повернулась ([Net]) — дошлемо все, що чекало. */
    fun onNetworkBack() { if (::db.isInitialized) scope.launch { runCatching { Groups.payState() }; runCatching { resendUnsent() }; runCatching { Cloud.check() }; runCatching { Cloud.payAgain() }; Live.nudge() } }

    private suspend fun resendUnsent() {
        step("owed") { Trust.payOffAll() }
        dao.unsent().forEach {
            when {
                // файлу вже немає — повтор марний; лишаємо «!», людина вирішить сама
                isUpload(it) && !File(it.localPath!!).exists() -> {}
                it.status == -1 && hopelessPrefs.contains(it.id) -> {}
                isUpload(it) -> sendNow(it.id)
                else -> deliver(it)
            }
        }
        scope.launch { sendClear() }
        sendDue()
    }

    /** Після відновлення з копії: заплановане — у розклад, чітке замість стиснутого — забрати. */
    internal fun afterRestore() { scope.launch { runCatching { sendDue() }; runCatching { takeClear() } } }

    /** Надіслати відкладені, яким уже час (з робітника або під час запуску). */
    suspend fun sendDue() {
        scope.launch { sendClear(); Passing.remind(); Passing.sweep() }
        scope.launch { Shared.sendTicks() }
        val now = System.currentTimeMillis()
        // [stamp] щоразу пізніший — порядок лишається, як надсилали. Беремо лише те, що вдалося перевести саме зараз: поки йшло попереднє, це могли скасувати
        dao.dueScheduled(now).forEach { m -> if (dao.release(m.id, stamp(m.chatId), m.sendAt) == 1) dao.msg(m.id)?.let { dispatchHeld(it) } }
        // «коли буде в мережі» у групі не має сенсу (у мережі — хто?): старі версії таке дозволяли, і воно висіло вічно
        dao.awaitingOnline().filter { Groups.isGroupId(it) }.forEach { flushWhenOnline(it) }
        flushOutAll()
    }

    fun scheduleSend(at: Long) {
        wakeToSend("scheduled_$at", (at - System.currentTimeMillis()).coerceAtLeast(0))
    }

    private fun wakeToSend(name: String, delay: Long) {
        val req = OneTimeWorkRequestBuilder<ScheduledWorker>()
            .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    /** Співрозмовник з'явився в мережі — надсилаємо те, що чекало на нього. */
    private suspend fun flushWhenOnline(chatId: String) {
        dao.whenOnline(chatId).forEach { m -> if (dao.release(m.id, stamp(chatId), m.sendAt) == 1) dao.msg(m.id)?.let { dispatchHeld(it) } }
    }

    /** Скасувати відкладене (просто видаляємо локально — воно ще нікуди не пішло); файл медіа — теж, це наша копія. */
    fun cancelScheduled(m: Msg) = scope.launch {
        if (dao.cancelHeld(m.id) == 1) { m.localPath?.let { File(it).delete() }; dao.forget(m.id) }   // 0 — уже пішло, скасовувати нічого
    }

    fun sendNow(m: Msg) = scope.launch {
        val cur = dao.msg(m.id) ?: return@launch
        if (dao.release(cur.id, stamp(cur.chatId), cur.sendAt) == 1) dao.msg(cur.id)?.let { dispatchHeld(it) }
    }

    /** Сигнал рації: співрозмовнику, усій групі чи одному її учаснику [to]. */
    /** Хід гри «Удвох»: миттєве й неважливе — не дійшло, то й нехай. */
    fun playSignal(chatId: String, j: JSONObject) = scope.launch { if (!Groups.isGroupId(chatId) && uid != null) sendControl(chatId, j) }
    fun radioSignal(chatId: String, j: JSONObject, to: String?) = scope.launch {
        if (to != null && Groups.isGroupId(chatId)) runCatching { Groups.fanout(chatId, uuid(), j, listOf(to)) }.onFailure { logError("radio-signal", it) }
        else sendControl(chatId, j)
    }

    /** Те, що змінює стан в обох: у себе вже зроблено, тож має дійти, навіть якщо процес уб'ють цієї миті чи мережі немає. Решта («бзз», рація) — лише зараз. */
    private val LASTING = setOf("react", "plan", "hq", "want", "have", "seal", "edit", "del", "clear", "pin", "ttl", "secure", "oview", "played", "wall")
    private val outTurns = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    /** Черга [Held.OUT] одного чату — строго по порядку: друга правка не має випередити першу. */
    internal suspend fun flushOut(chatId: String) = outTurns.getOrPut(chatId) { Mutex() }.withLock {
        // Моє повідомлення ще не пішло — реакція чи правка на нього чекає (в іншого їй ні до чого пристати); піде одразу після нього ([deliverOnce])
        suspend fun early(j: JSONObject) = j.optString("k") != "del" && dao.msg(j.optString("target"))?.let { it.fromMe && it.status < 1 && !it.deleted } == true
        while (true) {
            val now = System.currentTimeMillis()
            val (h, j) = dao.outOf(chatId).firstNotNullOfOrNull { h -> JSONObject(h.data).takeIf { !early(it) && (lateAt[h.id] ?: 0L) <= now }?.let { h to it } } ?: break
            // [TO] — у групі всі вже отримали, лишились ці (профіль не завантажився, новий ключ чекає згоди)
            val to = j.optJSONArray(TO)?.let { a -> List(a.length()) { a.optString(it) } }; j.remove(TO)
            val again = j.optBoolean(AGAIN); j.remove(AGAIN)
            if (again && !stillTrue(chatId, j)) { lateAt.remove(h.id); lateN.remove(h.id); dao.dropHeld(h.id); continue }
            try {
                val missed = if (Groups.isGroupId(chatId)) Groups.fanout(chatId, h.id, j, to) else { sendPayload(chatId, h.id, j); emptySet() }
                val what = about(j)
                // пішло новіше про те саме — старе недоотримане вже не шлемо: воно перекрило б нове
                if (to == null) dao.outOf(chatId).forEach { o -> if (o.id != h.id && o.ts <= h.ts) JSONObject(o.data).let { if (it.has(TO) && about(it) == what) dao.dropHeld(o.id) } }
                if (missed.isNotEmpty() && now - h.ts < 14 * 86_400_000L) {
                    val n = lateN.merge(h.id, 1, Int::plus)!!; val wait = (20_000L shl (n - 1).coerceAtMost(8)).coerceAtMost(3_600_000L)
                    lateAt[h.id] = now + wait; dao.journal(h.copy(data = j.put(TO, org.json.JSONArray(missed.toList())).put(AGAIN, true).toString()))
                    if (!displaced) wakeToSend("control_late", wait)
                    outFails.remove(chatId); continue   // решта черги через них не стоїть
                }
                lateAt.remove(h.id); lateN.remove(h.id)
            }
            catch (e: CancellationException) { throw e }
            catch (_: java.net.SocketTimeoutException) {
                // Запис у черзі Firestore — дійде сам. Але в групі там могла бути лише частина: перша пачка з кількох або, коли пишемо по одному, перші люди.
                // Решта про «видалити для всіх» не дізналася б ніколи, тож повторюємо; хто вже має — той пропуститься
                if (Groups.isGroupId(chatId)) {
                    val n = outFails.merge(chatId, 1, Int::plus)!!
                    if (!displaced) wakeToSend("control_out", (20_000L shl (n - 1).coerceAtMost(8)).coerceAtMost(3_600_000L))
                    break
                }
            }
            catch (e: KeyChanged) { Trust.alert(chatId, e.peer); break }   // піде після підтвердження ключа (afterTrust)
            catch (e: Exception) {
                if (isPermanent(e)) logError("control", e)
                else {
                    // 20 с, 40 с … година; у журнал — лише перший збій. Телефон, витіснений іншим, не повторює: чекає, доки Dvoie відкриють тут
                    val n = outFails.merge(chatId, 1, Int::plus)!!
                    if (n == 1) logError("control", e)
                    if (!displaced) wakeToSend("control_out", (20_000L shl (n - 1).coerceAtMost(8)).coerceAtMost(3_600_000L))
                    break
                }
            }
            outFails.remove(chatId)
            dao.dropHeld(h.id)
        }
    }
    /**
     * Повтор «додали» чи «вилучили» через хвилини чи дні: склад тим часом міг змінитись ще раз. Старе «вилучено» прибрало б у людини групу, куди
     * її вже повернули, — і назавжди. Лишаємо в сигналі тільки тих, про кого це досі правда; false — таких немає.
     */
    private suspend fun stillTrue(chatId: String, j: JSONObject): Boolean {
        val op = j.optString("op"); val all = j.optJSONArray("uids") ?: return true
        if (j.optString("k") != "gop" || op != "add" && op != "remove") return true
        val now = Groups.membersOf(chatId).mapTo(HashSet()) { it.uid }
        val keep = List(all.length()) { all.optString(it) }.filter { (it in now) == (op == "add") }
        j.put("uids", org.json.JSONArray(keep)); return keep.isNotEmpty()
    }
    private suspend fun flushOutAll() = dao.outChats().forEach { flushOut(it) }
    /** Про що сигнал: два про те саме — діє новіший. У службових групи немає target, тож дивимось, що саме міняють: назву, фото, роль, склад. */
    internal fun about(j: JSONObject): String {
        val k = j.optString("k")
        return "$k|" + when (k) {
            "gmeta" -> listOf("title", "photo", "ao", "ttl", "wall").filter { j.has(it) }.joinToString(",")
            "gop" -> when (val op = j.optString("op")) { "admin", "unadmin", "owner" -> "role"; "add", "remove" -> "member"; else -> op } + "|" + j.optJSONArray("uids")
            else -> j.optString("target")
        }
    }
    /**
     * Зміна, що має дійти до всіх, навіть якщо процес уб'ють чи мережі немає: спершу в чергу на диску, тоді — надсилання; кому не склалось
     * (профіль не завантажився, новий ключ чекає згоди) — повторимо самі. [to] — саме цим людям, інакше всім. [wait] — скільки чекати, поки піде.
     */
    internal suspend fun lasting(chatId: String, j: JSONObject, to: List<String>? = null, wait: Long = 0L) {
        if (to != null) j.put(TO, org.json.JSONArray(to))
        withContext(Dispatchers.IO) { dao.journal(Held(uuid(), Held.OUT, chatId, System.currentTimeMillis(), j.toString())) }
        val job = scope.launch { flushOut(chatId) }
        if (wait > 0) kotlinx.coroutines.withTimeoutOrNull(wait) { job.join() }
    }
    private val outFails = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private const val TO = "_to"
    /** Цей запис комусь уже пробували надіслати: повторюючи, звіряємо зі складом ([stillTrue]). */
    private const val AGAIN = "_again"
    private val lateAt = java.util.concurrent.ConcurrentHashMap<String, Long>(); private val lateN = java.util.concurrent.ConcurrentHashMap<String, Int>()

    internal suspend fun control(chatId: String, j: JSONObject) = sendControl(chatId, j)
    /** true — пішло або чекає в черзі Firestore; false — не вийшло (причина вже в журналі). */
    private suspend fun sendControl(chatId: String, j: JSONObject): Boolean {
        if (j.optString("k") in LASTING) {
            dao.journal(Held(uuid(), Held.OUT, chatId, System.currentTimeMillis(), j.toString()))
            flushOut(chatId); return true
        }
        try { sendPayload(chatId, uuid(), j) } catch (_: java.net.SocketTimeoutException) { /* запис у черзі Firestore — дійде сам */ }
        catch (e: KeyChanged) { Trust.alert(chatId, e.peer); return false }
        catch (e: Exception) { logError("control", e); return false }
        return true
    }

    fun react(m: Msg, emoji: String?) = scope.launch {
        Metrics.count("react")
        val e = if ((dao.msg(m.id) ?: return@launch).reactionMine == emoji) null else emoji
        dao.setReactionMine(m.id, e)
        // у групі автора реакції видно — кажемо про це раз, у мить першої
        if (e != null && Groups.isGroupId(m.chatId) && !prefs.getBoolean("named_told", false)) {
            prefs.edit().putBoolean("named_told", true).apply()
            withContext(Dispatchers.Main) { android.widget.Toast.makeText(app, L("У групі видно, хто поставив реакцію: притримайте її"), android.widget.Toast.LENGTH_LONG).show() }
        }
        sendControl(m.chatId, JSONObject().put("k", "react").put("target", m.id).put("e", e ?: "").put("n", 1))
    }

    /** Відповідь на питання з кнопками ([ua.dvoie.chat.ui.Ask]): та сама реакція, але повторний дотик її не знімає, а зі сповіщення вона йде й без відкритого чату. */
    fun answer(id: String, emoji: String) = scope.launch {
        val m = dao.msg(id)?.takeIf { !it.deleted && it.reactionMine != emoji } ?: return@launch
        dao.setReactionMine(id, emoji); Metrics.count("ask_answer")
        sendControl(m.chatId, JSONObject().put("k", "react").put("target", id).put("e", emoji).put("n", 1))
    }

    /** Коли мені зручно ([ua.dvoie.chat.ui.Plan]): маска по 15 хвилин. */
    fun planAnswer(m: Msg, mask: String) = scope.launch {
        val me = uid ?: if (ua.dvoie.chat.BuildConfig.DEBUG) "me" else return@launch   // тести інтерфейсу — без входу
        if (answerPlan(m.id, me, mask)) sendControl(m.chatId, JSONObject().put("k", "plan").put("target", m.id).put("m", mask))
    }
    /** Своя відповідь і чужа можуть збігтися в часі, а запис один на всіх — по одній. */
    private suspend fun answerPlan(id: String, who: String, mask: String): Boolean = planGate.withLock {
        val next = ua.dvoie.chat.ui.Plan.answered(dao.msg(id)?.preview, who, mask) ?: return@withLock false
        dao.setPreview(id, next); true
    }
    private val planGate = Mutex()

    /** Поставити свою печатку на повідомлення (вдруге — зняти). Картинка їде разом із сигналом, зашифровано. */
    fun seal(m: Msg) = scope.launch {
        Metrics.count("seal")
        val (h, bytes) = ua.dvoie.chat.ui.Seal.packed(app) ?: return@launch
        val cur = dao.msg(m.id) ?: return@launch
        val nh = if (cur.sealMine == h) null else h
        dao.setSealMine(cur.id, nh)
        sendControl(m.chatId, JSONObject().put("k", "seal").put("target", m.id).put("h", nh ?: "")
            .apply { if (nh != null) put("img", Crypto.b64e(bytes)) })
    }

    /** Зміна в обох, поки новий ключ не підтверджено, до людини не дійде — не робимо її лише в себе. */
    private suspend fun waitsTrust(chatId: String): Boolean = Trust.blockedChat(chatId).also {
        if (it) withContext(Dispatchers.Main) { android.widget.Toast.makeText(app, L("Спершу підтвердьте новий ключ безпеки співрозмовника"), android.widget.Toast.LENGTH_LONG).show() }
    }

    fun edit(m: Msg, text: String) = scope.launch {
        Metrics.count("edit")
        if (waitsTrust(m.chatId)) return@launch
        dao.setText(m.id, text.trim())
        sendControl(m.chatId, JSONObject().put("k", "edit").put("target", m.id).put("x", text.trim()))
    }

    fun delete(m: Msg, forBoth: Boolean) = scope.launch {
        Metrics.count(if (forBoth) "delete_all" else "delete_me")
        if (forBoth && m.status >= 1 && waitsTrust(m.chatId)) return@launch
        // Спершу — сигнал співрозмовнику, щоб пил розсипався в обох майже одночасно.
        if (forBoth) scope.launch { sendControl(m.chatId, JSONObject().put("k", "del").put("target", m.id)) }
        erase(m.id).join()
    }

    // ---- Стирання повідомлення ----
    // Пил розсипається секунду, і рядок на цей час лишається. Щоб за цю секунду нічого не загубилось (процес убили, а команду
    // видалення із сервера вже прибрано) й не воскресло (вивантаження йде далі), рішення записуємо одразу, а вміст стираємо після.
    private val dying = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val dyingPrefs by lazy { app.getSharedPreferences("dying", Context.MODE_PRIVATE) }

    /** Видалене або саме видаляється: ні надсилати, ні вивантажувати. */
    private suspend fun isGone(id: String, d: MsgDao = dao) = id in dying || d.msg(id)?.deleted != false

    private suspend fun erase(id: String): Job {
        dying += id
        if (!inDecoy) dyingPrefs.edit().putBoolean(id, true).commit()
        withContext(Dispatchers.Main) { ua.dvoie.chat.ui.Dust.start(id) }
        return scope.launch {
            delay(ua.dvoie.chat.ui.Dust.DURATION + 100L)
            eraseNow(id)
            withContext(Dispatchers.Main) { ua.dvoie.chat.ui.Dust.done(id) }
        }
    }

    private suspend fun eraseNow(id: String) {
        dao.msg(id)?.localPath?.let { File(it).delete() }
        dao.forget(id); Halves.erase(app, id)
        dying -= id; dyingPrefs.edit().remove(id).apply()
    }

    /** Процес убили посеред «пилу» — доводимо почате до кінця. */
    internal suspend fun finishErasing() { if (!inDecoy) dyingPrefs.all.keys.toList().forEach { eraseNow(it) } }

    /** Уся історія чату: і рядки, і файли — діалог це й обіцяє. */
    suspend fun eraseHistory(chatId: String) {
        val files = dao.pathsOf(chatId)
        dao.clearChat(chatId)
        files.forEach { runCatching { File(it).delete() } }
    }

    /** Голосове, яке слухають перед надсиланням: людина може піти й не повернутись. Через добу такий файл прибираємо ([sweepPreviews]). */
    @Synchronized fun keepPreview(f: File, on: Boolean) { val s = prefs.getStringSet("voice_previews", null).orEmpty(); prefs.edit().putStringSet("voice_previews", if (on) s + f.path else s - f.path).apply() }
    /** Прослуховування, відкрите зараз на екрані: його не прибираємо, скільки б воно не чекало. */
    @Volatile var openPreview: String? = null
    private suspend fun sweepPreviews() {
        val all = prefs.getStringSet("voice_previews", null).orEmpty(); if (inDecoy || all.isEmpty()) return
        val live = dao.livePaths().toHashSet(); val old = System.currentTimeMillis() - 86_400_000L
        for (p in all) { val f = File(p); if (p == openPreview) continue; if (p in live || !f.exists()) keepPreview(f, false) else if (f.lastModified() < old && f.delete()) keepPreview(f, false) }
    }

    /**
     * Раз на тиждень: файли, про які не знає жодне повідомлення, — від очищених історій і від роботи, яку обірвала смерть процесу (недокачане, проміжне стиснення).
     * Свіжі (< 2 діб) не чіпаємо — може, їх саме готують. Лише в справжній базі: «порожня» (код під примусом) не знає жодного, і зникло б усе.
     */
    private suspend fun sweepOrphans() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("orphans_at", 0L) < 7 * 86_400_000L) return
        val base = db; if (inDecoy || base.openHelper.databaseName != MAIN_DB) return
        val d = base.dao(); val keep = d.livePaths().mapTo(HashSet()) { File(it).name }; val ids = d.liveIds().toHashSet()
        val asked = prefs.getStringSet("voice_previews", null).orEmpty().mapTo(HashSet()) { File(it).name }
        val old = now - 2 * 86_400_000L
        var n = 0
        Media.dir(app).listFiles()?.filter { it.isFile && it.lastModified() < old && it.name !in keep && it.name !in asked &&
            (it.name.endsWith(".part") || it.name.substringBefore('.').removeSuffix("_c").removeSuffix("_f") !in ids) }
            ?.forEach { if (it.delete()) n++ }
        prefs.edit().putLong("orphans_at", now).remove("orphans_231").apply()
        if (n > 0) Log.d(TAG, "прибрано файлів без повідомлень: $n")
    }

    // ---------------- Медіа: завантаження ----------------

    fun scheduleDownloads() {
        val wm = WorkManager.getInstance(app)
        // Стара черга з APPEND могла застрягти за файлом, який не вдається отримати. Раз: далі це був би зайвий запис на кожне вхідне фото
        if (!prefs.getBoolean("old_downloads", false)) { wm.cancelUniqueWork("downloads"); prefs.edit().putBoolean("old_downloads", true).apply() }
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork("media_downloads", ExistingWorkPolicy.KEEP, req)
    }

    /** Кнопка «Повторити»: пробуємо одразу, зокрема й файли, яких раніше не знайшли в хмарі. */
    /** [id] — натиснули саме на цьому: качаємо його за будь-якого інтернету, адже черга великих на мобільному не бере ([autoLimit]). */
    fun retryDownloads(id: String? = null) {
        changeLost { if (id == null) emptySet() else it - id }   // лише той, на якому натиснули
        scheduleDownloads()
        if (id != null) downloadNow(id)
        scope.launch { downloadPending() }
    }

    /**
     * Файла немає в хмарі або він пошкоджений: автоматично не перекачуємо, лишається кнопка «Повторити».
     * Список зберігається між запусками — інакше кожен старт знову тягнув би ті самі биті мегабайти.
     */
    private val _lostMedia = MutableStateFlow<Set<String>>(emptySet())
    val lostMedia = _lostMedia.asStateFlow()
    private val lostPrefs by lazy { app.getSharedPreferences("lost_media", Context.MODE_PRIVATE) }
    private val lostGate = Any()
    private var lostLoaded = false
    fun loadLost() = synchronized(lostGate) {
        if (!lostLoaded) { val saved = lostPrefs.getStringSet("ids", null).orEmpty().toSet(); _lostMedia.update { it + saved }; lostLoaded = true }
    }
    /** Лише так: кілька завантажень водночас інакше стирали б позначки одне одного. */
    private fun changeLost(change: (Set<String>) -> Set<String>) = synchronized(lostGate) {
        loadLost()
        val next = change(_lostMedia.value); if (next == _lostMedia.value) return@synchronized
        _lostMedia.update { next }
        lostPrefs.edit().putStringSet("ids", HashSet(next)).apply()
    }

    /**
     * Більше за це саме не качається: на мобільному інтернеті за чуже відео на 150 МБ людина дізнавалась із рахунку. Дотик качає ([downloadNow]), Wi‑Fi — усе.
     * У тарифі без ліміту межу знімають: Налаштування → «Автозавантаження».
     */
    fun autoLimit(metered: Boolean = Net.metered.value): Long = ua.dvoie.chat.ui.Prefs.bigLimit.intValue.let { if (metered && it > 0) it * 1_048_576L else Long.MAX_VALUE }

    /**
     * Завантажує зашифровані файли (свіжі першими), розшифровує на телефоні й видаляє з хмари.
     * [maxBytes] — для короткого вікна після пуша: великі файли лишаються фоновій черзі.
     */
    suspend fun downloadPending(maxBytes: Long = Long.MAX_VALUE): Boolean = dlMutex.withLock {
        // Не 10 хвилин (типово у Firebase) на один файл, інакше він тримає всю чергу
        st.maxDownloadRetryTimeMillis = 60_000L
        loadLost()
        var ok = true
        val tried = HashSet<String>()
        // Код під примусом перемикає базу будь-якої миті, а файл качається хвилинами. Увесь захід — із тією базою, з якої почали: раніше готовий
        // файл шукав своє повідомлення в порожній, не знаходив — і стирався з телефона, а потім і з хмари, тобто назавжди (24.12.2026)
        val d = dao
        while (d === dao) {
            // Список читаємо щоразу: поки качався файл, могли прийти новіші
            val id = d.wanted().firstOrNull { it.id !in tried && it.id !in _lostMedia.value && it.fileSize <= minOf(maxBytes, autoLimit()) }?.id ?: break
            tried += id
            val m = d.msg(id) ?: continue
            if (m.remotePath == null || m.mediaKey == null || !claim(id)) continue   // саме його вже качає [downloadNow]
            if (!downloadClaimed(m, m.remotePath, m.mediaKey, d)) ok = false
        }
        if (!takeClear()) ok = false
        // Великі, що чекають на Wi‑Fi: розбудить сама система, навіть якщо застосунок закрито
        if (autoLimit() != Long.MAX_VALUE && dao.wanted().any { it.fileSize > autoLimit() && it.id !in _lostMedia.value }) WorkManager.getInstance(app).enqueueUniqueWork("media_wifi", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build())
        ok
    }

    /** Один файл качає лише хтось один: спільна черга або [downloadNow]. */
    private val claimed = HashSet<String>()   // guard:race-map лише під synchronized(claimed)
    private fun claim(id: String) = synchronized(claimed) { claimed.add(id) }
    private suspend fun downloadClaimed(m: Msg, path: String, key: String, d: MsgDao) = try { downloadOne(m, path, key, d) } finally { synchronized(claimed) { claimed.remove(m.id) } }
    /** Записати в базу, з якої почали. Її вже закрили (вийшли з «порожнього» застосунку) — повідомлення тепер у чинній. */
    private suspend fun into(d: MsgDao, f: suspend (MsgDao) -> Int): Int {
        val n = withFallback(0) { f(d) }
        return if (n == 0 && d !== dao) withFallback(0) { f(dao) } else n
    }

    /** Файл лежить на телефоні, а повідомлення про це не знає (запис перезаписали старим) — повертаємо. Під цим ім'ям він буває лише цілим. */
    private suspend fun heal(m: Msg, d: MsgDao = dao): Boolean {
        val f = File(Media.dir(app), "${m.id}.${Media.ext(m.mime, m.type)}")
        if (!f.isFile || f.length() == 0L || d.setLocal(m.id, f.path) == 0) return false
        changeLost { it - m.id }
        return true
    }

    /** Те саме для вже позначених недоступними старими версіями. */
    /** Файл групи знайшовся в учасника: беремо звідти звичайним завантаженням. */
    internal suspend fun found(m: Msg, path: String, key: String) {
        if (dao.setRemote(m.id, path, key) == 0) return
        changeLost { it - m.id }; dao.setDl(m.id, 1); scheduleDownloads(); downloadPending()
    }
    /** Вивантажити свій примірник файла для іншого учасника: адреса, ключ, відбиток. Саме повідомлення не чіпаємо. */
    internal suspend fun reupload(m: Msg, google: Boolean = false): Triple<String, String, String>? = try {
        val u = upload(m, watch = false, google = google)
        if (m.fileHash != null && u.hash != m.fileHash) { wipe(u.path); null } else Triple(u.path, Crypto.b64e(u.key), u.hash)
    } catch (e: CancellationException) { throw e } catch (e: Exception) { logError("passing", e); null } finally { setProgress(m.id, null) }
    /** «Спробувати ще раз» на файлі, якого на сервері вже немає: питаємо в групі. */
    fun askFile(id: String) = scope.launch { dao.msg(id)?.let { Passing.ask(it, again = true) } }

    /** Повернулись у групу: файли, до яких без членства не пускав сервер, пробуємо ще раз — і зі списку недоступних теж, бо черга їх обходить. */
    internal suspend fun revive(gid: String, since: Long) {
        val ids = dao.missingIn(gid, since); if (ids.isEmpty()) return
        changeLost { it - ids.toSet() }; dao.reviveMissing(gid, since); scheduleDownloads()
    }
    internal fun markLost(id: String) = changeLost { it + id }

    private suspend fun healLost() { loadLost(); _lostMedia.value.toList().forEach { id -> dao.msg(id)?.takeIf { !it.deleted && !it.fromMe && !it.once }?.let { heal(it) } } }

    /** Людина чекає саме на цей файл: качаємо одразу, поруч із чергою, а не після неї. */
    fun downloadNow(id: String) = scope.launch {
        val d = dao; val m = d.msg(id) ?: return@launch
        if (m.localPath?.let { File(it).exists() } == true && m.dl == 0 || !claim(id)) return@launch
        val path = m.remotePath; val key = m.mediaKey
        if (path == null || key == null) { synchronized(claimed) { claimed.remove(id) }; return@launch }
        changeLost { it - id }
        st.maxDownloadRetryTimeMillis = 60_000L
        val since = android.os.SystemClock.elapsedRealtime()
        // чекали помітно довго — легкий відгук, що вже є; кілька поспіль — один раз
        if (downloadClaimed(m, path, key, d)) android.os.SystemClock.elapsedRealtime().let { now ->
            if (now - since > 2_500 && now - lastReady > 800 && foreground && dao.msg(id)?.localPath != null) { lastReady = now; ua.dvoie.chat.ui.Haptic.quick(app, soft = true) }
        }
    }
    @Volatile private var lastReady = 0L

    private suspend fun downloadOne(m: Msg, path: String, key: String, d: MsgDao): Boolean {
        // Поки ми бралися за файл, його міг докачати інший шлях (дотик, пуш, черга) — із сервера він уже стертий, і повтор позначив би
        // справний файл втраченим (download_missing 22.12.2026). Тож дивимось на свіжий стан і на сам файл.
        val now = d.msg(m.id) ?: return true
        if (now.deleted || now.dl == 0 && now.localPath?.let { File(it).exists() } == true) return true
        if (heal(now, d)) return true
        app.cacheDir.listFiles { f -> f.name.startsWith("${m.id}.") && f.name.endsWith(".dl") }?.forEach { it.delete() }
        // Окреме ім'я на кожну спробу: перервана передача не допише в файл наступної
        val enc = File(app.cacheDir, "${m.id}.${System.nanoTime()}.dl")
        val out = File(Media.dir(app), "${m.id}.${Media.ext(m.mime, m.type)}")
        val part = File(out.path + ".part")   // guard:same-part один файл качає лише хтось один — claim()
        return try {
            d.setDl(m.id, 2); val began = android.os.SystemClock.elapsedRealtime()
            if (Cloud.mine(path)) Cloud.get(path, enc) { got, all -> if (all > 0) setProgress(m.id, got / all.toFloat(), wire = true) }
            else {
                val ref = st.reference.child(path)
                val task = ref.getFile(enc)
                    .addOnProgressListener { s -> if (s.totalByteCount > 0) setProgress(m.id, s.bytesTransferred / s.totalByteCount.toFloat(), wire = true) }
                try { task.await() } catch (e: CancellationException) { task.cancel(); throw e }
                catch (e: com.google.firebase.storage.StorageException) {
                    // «немає прав» на свій же чат — найчастіше застарілий вхід: оновлюємо токен і пробуємо ще раз
                    if (e.errorCode != com.google.firebase.storage.StorageException.ERROR_NOT_AUTHORIZED && e.errorCode != com.google.firebase.storage.StorageException.ERROR_NOT_AUTHENTICATED) throw e
                    kotlinx.coroutines.withTimeoutOrNull(10_000) { auth.currentUser?.getIdToken(true)?.await() }
                    ref.getFile(enc).await()
                }
            }
            setProgress(m.id, null)
            part.parentFile?.mkdirs()   // теку медіа могли стерти, поки файл качався
            val sum = Crypto.decryptFile(enc.inputStream(), part.outputStream(), Crypto.b64d(key))
            // відбиток із повідомлення: файл групи міг віддати не автор, а хтось з учасників
            if (m.fileHash != null && sum != m.fileHash) throw javax.crypto.AEADBadTagException("hash")
            if (!part.renameTo(out)) throw java.io.IOException("rename failed")
            Passing.done(m.id)
            val gone = withFallback(false) { isGone(m.id, d) }   // тим часом видалили
            val saved = !gone && into(d) { it.setLocal(m.id, out.path) } > 0
            if (saved) { Metrics.tally("got_${m.type}"); Metrics.time("down_${m.type}", android.os.SystemClock.elapsedRealtime() - began) } else out.delete()
            // у групі файл потрібен іншим учасникам — його прибере щоденне прибирання на сервері
            // …а своє (відновили з копії) ще може чекати адресат: стирає лише той, кому надіслано. І лише коли файл уже тут або нікому не потрібен
            if ((saved || gone) && !m.fromMe && !shared(path)) wipe(path)
            true
        } catch (e: CancellationException) {
            withContext(NonCancellable) { setProgress(m.id, null); into(d) { it.setDl(m.id, 1); 1 } }
            throw e
        } catch (e: Exception) {
            setProgress(m.id, null)
            val code = (e as? com.google.firebase.storage.StorageException)?.errorCode
            // із групи вийшли чи вилучили — її файлів уже не віддадуть ніколи: це «недоступно», а не «спробуємо ще»
            val gone = e is CloudGone || code == com.google.firebase.storage.StorageException.ERROR_OBJECT_NOT_FOUND ||
                code == com.google.firebase.storage.StorageException.ERROR_NOT_AUTHORIZED && Groups.isGroupId(m.chatId) && !Groups.active(withFallback<Chat?>(null) { d.chat(m.chatId) })
            // Кожна спроба качає у власний файл, тож поганий тег означає, що зіпсована копія в хмарі
            val broken = e is javax.crypto.AEADBadTagException
            Metrics.tally(if (gone) "down_gone" else if (broken) "down_broken" else "down_fail")
            when {
                gone -> logError("download_missing", e)
                broken -> logError("download_corrupt", java.io.IOException(L("{0}: {1} із {2} Б", m.type, enc.length(), m.fileSize), e))
                else -> logError("download", e)
            }
            if (gone || broken) { changeLost { it + m.id }; scope.launch { Passing.ask(m) } }
            else if (Cloud.mine(path)) scope.launch { Cloud.lost(m) }
            into(d) { it.setDl(m.id, 3); 1 }
            gone || broken   // такий файл не є причиною повторювати всю чергу
        } finally {
            enc.delete()
            part.delete()
        }
    }

    // ---------------- Статуси ----------------

    /** «Доставлено» (✓✓): повідомлення вже на цьому телефоні — тихо підтверджуємо відправнику. */
    // Економія записів (кожен запис у документ чату — ще й читання в обох): пачка повідомлень, що прийшла разом
    // (після офлайну), підтверджується одним записом через 1,5 с; якщо чат відкритий — «прочитано» несе й «доставлено».
    private val acked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val ackJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private fun ackDelivered(chatId: String, ts: Long) {
        val me = uid ?: return
        if ((acked[chatId] ?: 0L) >= ts) return
        if (foreground && viewing == chatId) return   // markRead одразу запише і dlv
        ackJobs[chatId]?.cancel()
        ackJobs[chatId] = scope.launch {
            delay(1500)
            if (Groups.isGroupId(chatId) && !Groups.active(dao.chat(chatId))) return@launch   // вийшли / вилучили / групи немає
            val up = dao.lastIncomingTs(chatId)?.coerceAtLeast(ts) ?: ts
            if ((acked[chatId] ?: 0L) >= up) return@launch
            acked[chatId] = up
            runCatching { tellMarks(chatId, mapOf("dlv.$me" to up)) }
        }
    }

    private val readSent = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun markRead(chatId: String, upTo: Long = Long.MAX_VALUE) = scope.launch {
        val me = uid ?: return@launch
        val news = if (upTo == Long.MAX_VALUE) dao.markSeen(chatId) else dao.markSeenUpTo(chatId, upTo)
        Notifier.cancel(app, chatId)
        val ts = minOf(dao.lastIncomingTs(chatId) ?: return@launch, upTo)
        // уже повідомили — не пишемо повторно на кожне відкриття; хіба що прочитано те, що прийшло пізніше за новіше ([Late])
        if ((readSent[chatId] ?: 0L) >= ts && news == 0) return@launch
        if (Groups.isGroupId(chatId) && !Groups.active(dao.chat(chatId))) return@launch   // сервер однаково відмовить
        readSent[chatId] = ts
        val upd = mutableMapOf<String, Any>("read.$me" to ts, "readAt.$me" to System.currentTimeMillis())
        if ((acked[chatId] ?: 0L) < ts) { upd["dlv.$me"] = ts; acked[chatId] = ts }
        runCatching { tellMarks(chatId, upd) }.onFailure { readSent.remove(chatId) }
    }

    /** Співрозмовник точно не в застосунку: «друкує…» ніхто не побачить, а кожна позначка — платний запис і читання. Група — не знаємо. */
    private fun peerAway(chatId: String): Boolean {
        if (Groups.isGroupId(chatId)) return false
        val peer = chatId.split('_').firstOrNull { it != uid } ?: return false
        return _presence.value[peer]?.away == true
    }

    private var lastTypingSent = 0L
    fun typing(chatId: String) {
        val me = uid ?: return
        val now = System.currentTimeMillis()
        if (peerAway(chatId)) return
        if (now - lastTypingSent < 4000) return   // показ у співрозмовника — 6 с після позначки
        lastTypingSent = now
        peerOf(chatId)?.let { if (Live.on(it) && Live.act(it, null)) return }
        chatRef(chatId).update("typing.$me", now)
    }

    private var lastActSent = 0L
    /** Повідомити співрозмовнику, що я записую голосове / відео / надсилаю фото (не частіше ніж раз на 3 с). */
    fun activity(chatId: String, kind: String) {
        val me = uid ?: return
        val now = System.currentTimeMillis()
        if (peerAway(chatId)) return
        if (now - lastActSent < 4000) return
        lastActSent = now
        peerOf(chatId)?.let { if (Live.on(it) && Live.act(it, kind)) return }
        chatRef(chatId).update("act.$me", mapOf("k" to kind, "t" to now))
    }

    /** У профілі зараз написано «онлайн» (після перезапуску не знаємо — вважаємо, що так). */
    @Volatile private var shown = true
    internal var presenceWrites = 0   // для наскрізних перевірок
    private fun setPresence(online: Boolean) {
        val me = uid ?: return
        if (!profileReady) return
        shown = online; if (ua.dvoie.chat.BuildConfig.DEBUG) presenceWrites++
        fs.collection("users").document(me)
            .update(mapOf("online" to online, "lastSeen" to System.currentTimeMillis()))
            .addOnSuccessListener { Net.proof() }   // сервер прийняв — зв'язок точно є (для плашки «Немає мережі»)
    }

    /** З екрана пішли: тим, хто дивиться, кажемо одразу. */
    internal fun goQuiet() { heartbeat?.cancel(); Live.stop(); if (shown) setPresence(false) }

    internal fun startHeartbeat() {
        heartbeat?.cancel()
        beat.opened()
        heartbeat = scope.launch {
            var n = 0
            while (isActive) {
                beatNow()
                if (n++ % 12 == 0) BackOnline.onLink(app)   // раз на 2 хв
                delay(10_000)
            }
        }
    }

    /** «Онлайн» — лише коли є кому дивитись ([Beat]). Під примусом чи без слухачів не знаємо, хто дивиться, — тоді щодві хвилини, як раніше. */
    internal fun beatNow() {
        if (!foreground || uid == null || !profileReady || Live.soon) return   // ще не ввійшли — перший запис піде, щойно профіль буде готовий
        val watch = if (inDecoy || !synced) null else synchronized(msgListeners) { peerListeners.keys.toSet() }
        if (beat.due(watch, if (Live.up) Beat.Hub(Live::on) { it in cloudy } else null, loud = !Live.up && Cloud.live && watch?.any { it in cloudy } == true)) setPresence(true)
    }
    /** Живий зв'язок зник надовго: хто нас там бачив, має побачити в профілі — і навпаки. */
    internal fun beatAgain() { beat.opened(); beatNow() }

    internal suspend fun ensureKeyPublished() {
        val me = uid ?: return
        val p = fetchProfile(me) ?: return
        _me.value = p
        if (p.photo?.contains("googleusercontent") == true) runCatching { fs.collection("users").document(me).update("photo", null).await(); refreshMe() }
        // Усі ключі — одним записом: інакше після перевстановлення інші бачили б новий ключ зі старим підписом і хибну тривогу
        val k = myKeys(me)
        fun num(x: Any?) = (x as? Number)?.toInt()
        val b = k["sig"] as? Map<*, *>
        val same = p.key == k["key"] && p.keySig == k["keySig"] && (b == null || (p.sig?.get("id") == b["id"] && num(p.sig?.get("spkId")) == b["spkId"] && num(p.sig?.get("kId")) == b["kId"]))
        if (!same) fs.collection("users").document(me).update(k).await()
        ua.dvoie.chat.signal.Sig.myIdentity()?.let { prefs.edit().putString("pub_id", Crypto.b64e(it)).apply() }
        wipeOldErrors(me)
        // Версія застосунку — щоб співрозмовники знали, що мені можна надсилати (одноразові тощо). До 2.13.0 її не було.
        if (p.vc != ua.dvoie.chat.BuildConfig.VERSION_CODE) runCatching {
            fs.collection("users").document(me).update("vc", ua.dvoie.chat.BuildConfig.VERSION_CODE).await()
        }
        scope.launch { Cloud.check(); runCatching { Cloud.payAgain() } }
    }
    /** Чи дістаюсь я до файлів на Cloudflare: від цього залежить, куди мені їх кладуть ([Cloud]). */
    internal suspend fun tellCloud(ok: Boolean): Boolean { val me = uid ?: return false; return withFallback(false) { fs.collection("users").document(me).update("cf", ok).orLater(8_000) } }

    /**
     * Мої публічні ключі для профілю: X25519 (дзвінки, геопозиція, нотатки), його підпис ключем особи Signal (без підпису сервер міг би
     * підмінити ключ, а код безпеки цього не показав би) і набір Signal (міняється раз на 7 днів). Підпис щоразу інший, тож зберігаємо.
     */
    private fun myKeys(me: String): Map<String, Any> {
        val mine = Crypto.publicKeyB64()
        val bundle = ua.dvoie.chat.signal.Sig.bundleMap()   // не готове — помилка: частину ключів без решти не публікуємо
        val sigFor = "$me|$mine|${bundle["id"]}|"
        val saved = prefs.getString("keysig", null)?.takeIf { it.startsWith(sigFor) }?.removePrefix(sigFor)
        val s = saved ?: Crypto.b64e(ua.dvoie.chat.signal.Sig.signBox(me, Crypto.b64d(mine))!!).also { prefs.edit().putString("keysig", sigFor + it).apply() }
        return mapOf("key" to mine, "keySig" to s, "sig" to bundle)
    }

    private val tokenGate = Mutex()
    suspend fun registerToken() = tokenGate.withLock {
        val me = uid ?: return@withLock
        var token = FirebaseMessaging.getInstance().token.await()
        // токен записуємо лише коли він новий (раніше — на кожен старт процесу, а процес будить кожен пуш)
        fun mark() = "$me|$token|${System.currentTimeMillis() / 604_800_000}".hashCode()   // + раз на тиждень про всяк випадок
        if (prefs.getInt("fcm_sent", 0) == mark()) {
            // Google інколи визнає адресу мертвою; сервер її прибирає, а телефон про це не знає — і сповіщень немає до тижня (спіймано сценарієм 97, 23.12).
            // Тому, коли застосунок відкрили, раз на 6 годин звіряємось: немає на сервері — беремо нову.
            if (!foreground || System.currentTimeMillis() - prefs.getLong("fcm_seen", 0L) < 6 * 3600_000L) return@withLock
            val known = fs.collection("users").document(me).collection("private").document("fcm").get(com.google.firebase.firestore.Source.SERVER).await().get("tokens") as? List<*>
            // «звірено» — лише коли адреса на місці чи нову вже записано: обірвалося посередині — спробуємо з наступним відкриттям
            if (known != null && token in known) { prefs.edit().putLong("fcm_seen", System.currentTimeMillis()).apply(); return@withLock }
            FirebaseMessaging.getInstance().deleteToken().await(); token = FirebaseMessaging.getInstance().token.await()
            Trail.add("push address renewed")
        }
        val sent = mark()
        runCatching { FirebaseMessaging.getInstance().unsubscribeFromTopic("updates").await() }   // колишні пуші про нову версію з сайту
        fs.collection("users").document(me).collection("private").document("fcm")
            .set(mapOf("tokens" to FieldValue.arrayUnion(token)), SetOptions.merge()).await()
        prefs.edit().putInt("fcm_sent", sent).putLong("fcm_seen", System.currentTimeMillis()).apply()
    }

    /**
     * Видалення акаунта (вимога Google Play): запит у приватний розділ (сервер стирає профіль, нікнейм і службові дані
     * протягом 30 днів), локальне стирання й вихід.
     */
    /**
     * Запит на видалення акаунта. Спершу — запит на сервер (до 20 с); не дійшов (немає зв'язку) — кидає помилку
     * й нічого не стирає: інакше людина думала б, що акаунт видалено, а профіль лишився б на сервері.
     */
    suspend fun requestAccountDeletion() = withContext(NonCancellable) {   // екран можуть закрити чи повернути посередині
        val me = uid
        if (me != null) {
            val req = fs.collection("users").document(me).collection("private").document("delete_request")
            if (!req.set(mapOf("ts" to System.currentTimeMillis(), "app" to ua.dvoie.chat.BuildConfig.VERSION_NAME, "deleteRequested" to true)).orLater(20_000)) {
                // Запит лишився в черзі Firestore й пішов би, щойно з'явиться мережа: людині сказано «не вдалося», вона користується далі — а вночі акаунт зник би.
                // Тому слідом у ту саму чергу — скасування.
                req.delete()
                throw java.net.SocketTimeoutException("delete request")
            }
            // із груп виходимо самі: учасники побачать «вийшов», власник передасться (сервер теж прибере — cleanupDeleted,
            // але без розсилки, тож у наскрізному складі інших людина лишилась би)
            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                dao.chats().filter { ua.dvoie.chat.data.Groups.active(it) }.forEach { g ->
                    runCatching { ua.dvoie.chat.data.Groups.leave(g.chatId) }.onFailure { logError("delete-leave", it) }
                }
            }
            // що можемо прибрати самі — одразу: нікнейм (звільняється для інших) і токени сповіщень
            runCatching {
                val prof = fs.collection("users").document(me).get().await()
                prof.getString("usernameLower")?.let { fs.collection("usernames").document(it).delete().await() }
            }
            runCatching { fs.collection("users").document(me).collection("private").document("fcm").delete().await() }; prefs.edit().remove("fcm_sent").apply()
        }
        runCatching { wipeLocal() }
        if (me != null) runCatching { dao.deleteNotesOf(me) }   // акаунта більше не буде — нотатки повертати нікому
        signOut(forever = true)   // сам обліковий запис входу стирає сервер (functions/account.js)
    }

    /** Саме виходимо: поворот чи повернення в застосунок не має знову ввімкнути слухачів і розкласти щойно сховані налаштування. */
    @Volatile private var goingOut = false
    /** Скільки разів вийшли: екран, перебудований посеред виходу, за цим повертається до входу (MainActivity). */
    private val _outs = MutableStateFlow(0)
    val outs = _outs.asStateFlow()

    /** [forever] — акаунт видалено: його налаштувань не бережемо. Почате доводимо до кінця, навіть якщо екран, з якого вийшли, уже закрито. */
    suspend fun signOut(forever: Boolean = false) = withContext(NonCancellable) {
        goingOut = true
        try { goOut(forever) } finally { goingOut = false }
        _outs.update { it + 1 }
    }

    private suspend fun goOut(forever: Boolean) {
        val me = uid
        prefs.edit().remove("fcm_sent").apply()   // до запису: він може чекати мережі, а токен із сервера таки прибере
        runCatching {
            kotlinx.coroutines.withTimeoutOrNull(3_000) {   // без зв'язку «Вийти» зависало б
                val token = FirebaseMessaging.getInstance().token.await()
                if (me != null) {
                    setPresence(false)
                    fs.collection("users").document(me).collection("private").document("fcm").update("tokens", FieldValue.arrayRemove(token)).await()
                }
            }
        }
        stopSync()
        ua.dvoie.chat.data.Backup.leave(app, me); Metrics.leave()
        // Особисті нотатки — єдина копія, тож лишаються, але тільки для свого власника; дзвонити чужій людині не мають
        if (me != null) dao.adoptNotes(me)
        Reminders.clear(app)
        prefs.edit().remove("notes_of").remove("pub_id").remove("displaced").apply()
        dao.clearMessages(); dao.clearChats(); dao.clearHeld()
        ua.dvoie.chat.data.mesh.Mesh.forgetAccount(); Groups.forgetAccount()
        ua.dvoie.chat.call.Radio.forget()
        if (!inDecoy) Media.dir(app).deleteRecursively()   // під кодом під примусом там файли захованої переписки: власник ще повернеться
        // спільні групи: наступний на цьому телефоні ще нічого не читав
        marks.clear(); acked.clear(); readSent.clear(); Late.clear()
        ua.dvoie.chat.ui.Backdrop.forget(app)
        if (!inDecoy) listOf("gphoto", "seals").forEach { File(app.filesDir, it).deleteRecursively() }   // фото груп і печатки контактів
        // система теж пам'ятає, з ким людина спілкувалась: сповіщення, ярлики з обличчями, канали з іменами; і налаштування чатів (SecurityTest, 24.12.2026)
        Keepsake.away(app, me, forever)
        ua.dvoie.chat.ui.Window.cover(app)
        runCatching { ua.dvoie.chat.ui.Shortcuts.forget(app, pinned = true) }; runCatching { ua.dvoie.chat.ui.Sounds.forgetChannels(app) }
        runCatching { coil3.SingletonImageLoader.get(app).diskCache?.clear() }; dropCaches()
        profileReady = false
        _me.value = null
        auth.signOut()
        // кеш бази Google тримає профілі контактів (ім'я, нікнейм, адреса фото) відкрито. Наступне звернення відкриє нову, порожню
        runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000) { val old = fs; old.terminate().await(); old.clearPersistence().await() } }.onFailure { Log.w(TAG, "cache", it) }
        ua.dvoie.chat.DvoieApp.pointToEmu()
    }
}

class ScheduledWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withFallback(Result.retry()) { Repo.sendDue(); Result.success() }
}

/** Перевірка скриньки у фоні — страховка для пушів ([Repo.syncInbox]): щойно є мережа, навіть якщо застосунок закритий. */
class InboxWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        if (Repo.syncInbox()) Result.success() else if (runAttemptCount < 8) Result.retry() else Result.success()

    companion object {
        fun enqueue(ctx: Context, delaySec: Long = 0) {
            val b = OneTimeWorkRequestBuilder<InboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 15, java.util.concurrent.TimeUnit.SECONDS)
            if (delaySec > 0) b.setInitialDelay(delaySec, java.util.concurrent.TimeUnit.SECONDS)
            // «терміново» до Android 12 вимагає показувати сповіщення служби — там досить і звичайної задачі
            else if (android.os.Build.VERSION.SDK_INT >= 31) b.setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            WorkManager.getInstance(ctx).enqueueUniqueWork("inbox", ExistingWorkPolicy.KEEP, b.build())
        }
    }
}

class DownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        if (Repo.downloadPending()) Result.success() else Result.retry()
}


/** Фонова відправка медіа: переживає закриття застосунку, сам повторює при поганій мережі. */
class SendWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.success()
        if (!Repo.claimSend(id)) return Result.retry()   // застосунок саме відправляє — не дублюємо
        try {
            var m = Repo.dao.msg(id) ?: return Result.success()
            if (m.status >= 1 || m.deleted) return Result.success()
            if (m.type == "video") {
                withFallback(m) { Repo.prepareVideo(m) }
                m = Repo.dao.msg(id) ?: return Result.success()
                if (m.status >= 1 || m.deleted) return Result.success()
            }
            currentCoroutineContext().ensureActive()
            if (Repo.deliverOnce(m)) return Result.success()
            if ((Repo.dao.msg(id)?.status ?: -1) == -1) return Result.success()   // безнадійно — не повторюємо
            if (runAttemptCount < 20) return Result.retry()
            Repo.dao.setStatus(id, -1)
            if (!Repo.foreground) ua.dvoie.chat.push.Notifier.showSendFailed(applicationContext, m.chatId,
                Repo.dao.chat(m.chatId)?.peerName?.ifBlank { null } ?: L("співрозмовника"))
            return Result.success()
        } finally {
            Repo.releaseSend(id)
        }
    }

    override suspend fun getForegroundInfo(): androidx.work.ForegroundInfo {
        val nm = applicationContext.getSystemService(android.app.NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("sending", L("Надсилання"), android.app.NotificationManager.IMPORTANCE_LOW))
        val n = androidx.core.app.NotificationCompat.Builder(applicationContext, "sending")
            .setSmallIcon(ua.dvoie.chat.R.drawable.ic_notif).setContentTitle(L("Надсилання…")).setOngoing(true).setSilent(true).build()
        return androidx.work.ForegroundInfo(4711, n)
    }
}

/** Після переривання переносимо з початку. Вставка IGNORE зберігає наявну версію повідомлення. */
internal suspend fun mergeTemporaryChats(source: MsgDao, destination: MsgDao) {
    source.chats().forEach { chat ->
        if (destination.chat(chat.chatId) == null) destination.upsertChat(chat)
    }
    var offset = 0
    while (true) {
        val page = source.page(500, offset)
        if (page.isEmpty()) break
        page.forEach { destination.insert(it) }
        offset += page.size
    }
    source.allNotes().forEach { destination.saveNote(it) }
    source.heldOf(listOf(Held.OUT, Held.TICK)).forEach { destination.journal(it) }   // зроблене тут і ще не надіслане: правки, видалення, галочки
}
