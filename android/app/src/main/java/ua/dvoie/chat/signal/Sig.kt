package ua.dvoie.chat.signal

import ua.dvoie.chat.L

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Signal на телефоні: сховище ключів і сесій лежить у файлі, зашифрованому апаратним ключем Android Keystore
 * (дістати його з телефона й прочитати не вийде). Усі операції — по черзі (synchronized).
 */
object Sig {
    private const val ALIAS = "dvoie_signal"
    private const val ROTATE_MS = 7L * 24 * 3600_000
    private lateinit var file: File
    private lateinit var data: StoreData
    private lateinit var engine: SignalEngine
    private lateinit var sp: android.content.SharedPreferences
    /** Росте з кожною зміною сховища — екран із кодом безпеки перечитує ключі. */
    val rev = androidx.compose.runtime.mutableIntStateOf(0)
    @Volatile var ready = false
        private set

    /**
     * Відкрити ключі в окремому потоці: апаратне сховище відповідає десятки мілісекунд, і потік екрана на нього не чекає. Повертаємось, щойно замок уже
     * взято: інакше той, хто прийшов у цю мить, побачив би «не готово» й вирішив, що нового ключа співрозмовника чи сесії немає.
     */
    fun open(ctx: Context) {
        val held = java.util.concurrent.CountDownLatch(1)
        kotlin.concurrent.thread(name = "keys") { synchronized(this) { held.countDown(); runCatching { init(ctx) } } }
        held.await()
    }

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        file = File(ctx.filesDir, "signal.store")
        sp = ctx.getSharedPreferences("signal", Context.MODE_PRIVATE)
        data = load() ?: StoreData.create().also { save(it) }
        engine = SignalEngine(Store(data) { persist(); rev.intValue++ })
        ready = true
    }

    /**
     * Прочитати сховище ключів. Сховище ключів Android інколи на мить недоступне (одразу після оновлення системи,
     * ранній старт) — пробуємо кілька разів. Якщо так і не вийшло — НЕ затираємо старий файл мовчки: відкладаємо його
     * поруч (signal.store.broken-<час>) і повідомляємо розробнику; нові ключі створюються, переписка перебудує сесії сама.
     */
    private fun load(): StoreData? {
        if (!file.exists()) return null
        var last: Throwable? = null
        repeat(3) { i ->
            try { return StoreData.decode(String(unwrap(file.readBytes()))).also { if (sp.contains("broken_since")) sp.edit().remove("broken_since").apply() } }
            catch (e: Throwable) { last = e; if (i < 2) Thread.sleep(300L * (i + 1)) }
        }
        // Ключ сховища на місці, а відкрити не вдалося через збій самого Keystore — не створюємо нової особи: усі мали б підтверджувати нас наново.
        // Лишаємось «не готові», спробуємо ще (Repo.processInbound, signalBody).
        val e0 = last
        if (e0 !is javax.crypto.AEADBadTagException && e0 !is android.security.keystore.KeyPermanentlyInvalidatedException &&
            (e0 is java.security.ProviderException || e0 is java.security.GeneralSecurityException || e0 is java.io.IOException) &&
            runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(ALIAS) }.getOrDefault(true)) {
            // …але не вічно: якщо Keystore не віддає ключ понад добу, людина не отримує нічого й не знає чому. Тоді — нові ключі, і кажемо про це.
            val since = sp.getLong("broken_since", 0L); val now = System.currentTimeMillis()
            if (since == 0L) sp.edit().putLong("broken_since", now).apply()
            if (since == 0L || now - since < 86_400_000L) throw e0
            sp.edit().remove("broken_since").putBoolean("reset", true).apply()
        }
        runCatching { file.copyTo(File(file.parentFile, "signal.store.broken-" + System.currentTimeMillis()), overwrite = true) }
        runCatching { ua.dvoie.chat.data.Repo.logError("signal_store", last ?: IllegalStateException("signal.store")) }
        return null
    }

    internal fun ksKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }

    // Файл шифрує звичайний ключ AES, а сам він загорнутий ключем Keystore (як у DbCrypt). Раніше Keystore шифрував увесь файл на КОЖНЕ повідомлення:
    // апаратний ключ повільний на великих даних, і сотні повідомлень після дня без мережі розбирались десятками секунд.
    // Вигляд: «DVS2» · довжина · загорнутий ключ · iv · шифротекст. Старий файл (iv · шифротекст прямо під Keystore) читаємо, як і раніше.
    private val MAGIC = "DVS2".toByteArray()
    private var fileKey: SecretKey? = null
    private var sealedKey = ByteArray(0)
    private fun gcm(mode: Int, key: SecretKey, iv: GCMParameterSpec? = null) = Cipher.getInstance("AES/GCM/NoPadding").apply { if (iv == null) init(mode, key) else init(mode, key, iv) }

    internal fun wrap(b: ByteArray): ByteArray {
        val k = fileKey ?: javax.crypto.spec.SecretKeySpec(ua.dvoie.chat.crypto.Crypto.random(32), "AES").also { n ->
            val c = gcm(Cipher.ENCRYPT_MODE, ksKey()); sealedKey = c.iv + c.doFinal(n.encoded); fileKey = n
        }
        val c = gcm(Cipher.ENCRYPT_MODE, k)
        return MAGIC + byteArrayOf(sealedKey.size.toByte()) + sealedKey + c.iv + c.doFinal(b)
    }

    internal fun unwrap(b: ByteArray): ByteArray {
        if (b.size > 5 && b.copyOf(4).contentEquals(MAGIC)) {
            val at = 5 + b[4].toInt(); val sealed = b.copyOfRange(5, at)
            val k = javax.crypto.spec.SecretKeySpec(gcm(Cipher.DECRYPT_MODE, ksKey(), GCMParameterSpec(128, sealed, 0, 12)).doFinal(sealed, 12, sealed.size - 12), "AES")
            return gcm(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, b, at, 12)).doFinal(b, at + 12, b.size - at - 12).also { fileKey = k; sealedKey = sealed }
        }
        return gcm(Cipher.DECRYPT_MODE, ksKey(), GCMParameterSpec(128, b, 0, 12)).doFinal(b, 12, b.size - 12)
    }

    /** Чи довелось створити ключі наново після довгого збою (раз, для повідомлення людині). */
    fun takeReset(ctx: Context): Boolean = ctx.getSharedPreferences("signal", Context.MODE_PRIVATE).let { p -> p.getBoolean("reset", false).also { if (it) p.edit().remove("reset").apply() } }

    // Keystore на мить не відповів, коли повідомлення вже розшифровано: воно ціле, тож показуємо його, а запис сховища повторимо.
    // Для надсилання так не можна: без запису той самий ключ повідомлення використали б двічі.
    private var reading = false
    private var unsaved = false

    // Під час розшифрування зсунуті ключі пишемо не одразу, а після того, як сам текст ліг у журнал: процес, убитий між ними,
    // інакше лишав повідомлення без ключа — воно мовчки зникало.
    private var hold = false
    private var dirty = false

    private fun persist() {
        if (hold) { dirty = true; return }
        var last: Exception? = null
        repeat(3) { i -> try { save(data); unsaved = false; return } catch (e: Exception) { last = e; if (i < 2) Thread.sleep(60L * (i + 1)) } }
        if (!reading) throw last!!
        unsaved = true
        runCatching { ua.dvoie.chat.data.Repo.logError("signal_save", last!!) }
    }

    @Synchronized
    private fun save(d: StoreData) {
        val tmp = File(file.parentFile, "signal.store.tmp")
        // на диск — до перейменування: після раптового вимкнення файл інакше бував порожнім, а це нова особа й тривога в усіх контактів
        java.io.FileOutputStream(tmp).use { it.write(wrap(d.encode().toByteArray())); it.fd.sync() }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Набір ключів для публікації в профілі. Раз на 7 днів — нові підписані ключі. */
    @Synchronized
    fun bundleMap(): Map<String, Any> {
        check(ready) { L("Signal не готовий") }
        if (System.currentTimeMillis() - data.rotatedAt > ROTATE_MS) { data.rotate(); unsaved = true }
        if (unsaved) persist()   // ключі, яких немає на диску, не публікуємо: після смерті процесу перші повідомлення до нас було б нічим відкрити
        return engine.bundle().toMap()
    }

    // Якщо сховище не завантажилось — застосунок і далі працює старим способом шифрування.
    @Synchronized fun hasSession(peer: String) = ready && engine.hasSession(peer)
    @Synchronized fun refresh(peer: String) { if (ready) engine.refresh(peer) }
    /** Новий ключ особи чекає рішення людини: доти нічого не шифруємо й не приймаємо. */
    @Synchronized fun pending(peer: String): ByteArray? = if (ready) engine.pending(peer) else null
    @Synchronized fun see(peer: String, id: ByteArray): Boolean = !ready || engine.see(peer, id)
    @Synchronized fun isRetired(peer: String, id: ByteArray): Boolean = ready && engine.isRetired(peer, id)
    @Synchronized fun accept(peer: String, id: ByteArray): Boolean = ready && engine.accept(peer, id)
    @Synchronized fun signBox(me: String, box: ByteArray): ByteArray? = if (ready) engine.signBox(me, box) else null
    @Synchronized fun checkBox(peer: String, box: ByteArray, sig: ByteArray): Boolean = ready && engine.checkBox(peer, box, sig)
    @Synchronized fun boxSigned(peer: String): Boolean = ready && engine.boxSigned(peer)
    @Synchronized fun peerIdentity(peer: String): ByteArray? = if (ready) engine.peerIdentity(peer) else null
    @Synchronized fun myIdentity(): ByteArray? = if (ready) engine.myIdentity() else null
    @Synchronized fun encrypt(peer: String, plain: ByteArray, bundle: Bundle?): Pair<Int, ByteArray> {
        check(ready) { L("Signal не готовий") }; if (unsaved) persist(); return engine.encrypt(peer, plain, bundle)
    }
    /**
     * Те саме повідомлення кільком людям (група): ключі зсуваються в усіх, а на диск — один раз, перед надсиланням.
     * [each] — що робити з готовим; виняток одного (немає ключів, ключ змінився) решті не заважає — його повертаємо за людиною.
     */
    @Synchronized fun <T> batch(work: () -> T): T {
        check(ready) { L("Signal не готовий") }; if (unsaved) persist()
        if (hold) return work()
        hold = true; dirty = false
        try { return work() } finally { hold = false; if (dirty) persist() }
    }
    /** [journal] — зберегти розшифроване ДО того, як ключі зсунуться на диску. Не вдалося (немає місця) — ключі лишаються старими, спробуємо пізніше. */
    @Synchronized fun decrypt(peer: String, type: Int, bytes: ByteArray, journal: (ByteArray) -> Unit = {}): ByteArray {
        check(ready) { L("Signal не готовий") }
        // минулий зсув ключів ще не на диску: якби не зберігся й цей текст, відкотитись було б нікуди, і повідомлення мовчки зникло б
        if (unsaved) try { persist() } catch (e: Exception) { throw NotSaved(e) }
        hold = true; dirty = false
        try {
            val plain = try { engine.decrypt(peer, type, bytes) } finally { hold = false }
            try { journal(plain) } catch (e: Exception) {
                if (!unsaved) { dirty = false; val was = engine; data = StoreData.decode(String(unwrap(file.readBytes()))); engine = SignalEngine(Store(data) { persist(); rev.intValue++ }).also { it.retired += was.retired } }
                throw NotSaved(e)
            }
            return plain
        } finally { if (dirty) { reading = true; try { persist() } finally { reading = false } } }
    }
    /** Розшифрували, а зберегти нікуди: конверт має лишитись на сервері. */
    class NotSaved(cause: Throwable) : java.io.IOException("not saved", cause)
    @Synchronized fun safetyNumber(me: String, peer: String): String? = if (ready) engine.safetyNumber(me, peer) else null
}
