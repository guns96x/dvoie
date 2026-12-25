package ua.dvoie.chat.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Шифрування бази на телефоні (SQLCipher — так само, як у Signal; 11.12.2026, docs/DECISIONS.md).
 *
 * Переписка після розшифровки лежить у Room/SQLite; без цього файл бази читається будь-ким, хто дістане дані застосунку
 * (вилучений телефон, криміналістичне копіювання). Тепер файл — AES-256: ключ бази (32 випадкові байти) зашифровано
 * ключем зі сховища Android Keystore (не виймається з телефона), лежить у налаштуваннях «dbkey».
 * «Код стирання» видаляє ключі Keystore — і база стає нечитабельною миттєво, навіть якщо файл фізично лишився.
 *
 * Стара (відкрита) база переводиться в зашифровану один раз, при першому запуску нової версії — [encryptIfPlain].
 */
object DbCrypt {
    private const val TAG = "DbCrypt"
    private const val ALIAS = "dvoie_db"
    private const val PREFS = "dbkey"
    private const val HEADER = "SQLite format 3\u0000"
    private val OURS = listOf("dvoie.db", "dvoie_decoy.db")   // Repo.MAIN_DB / DECOY_DB

    @Volatile private var loaded = false
    @Volatile private var key: String? = null

    private fun load() {
        if (!loaded) synchronized(this) { if (!loaded) { System.loadLibrary("sqlcipher"); loaded = true } }
    }

    /**
     * Фабрика для Room: база [name] зашифрована (стару відкриту спершу переведено).
     * Не вдалося перевести — відкриваємо як є (звичайною SQLite) і спробуємо наступного запуску: ключем відкриту базу не прочитати.
     */
    fun factory(ctx: Context, name: String): SupportSQLiteOpenHelper.Factory {
        load()
        val k = key(ctx)
        val f = ctx.getDatabasePath(name)
        runCatching { encryptIfPlain(f, k) }.onFailure { Log.e(TAG, "encrypt $name", it); Repo.logError("db-encrypt", it) }
        if (isPlain(f)) return FrameworkSQLiteOpenHelperFactory()
        return SupportOpenHelperFactory(k.toByteArray(Charsets.US_ASCII))
    }

    /** Чи файл — звичайна (незашифрована) SQLite: у зашифрованої заголовок випадковий. */
    fun isPlain(f: File): Boolean {
        if (!f.exists() || f.length() < 16) return false
        val b = ByteArray(16)
        f.inputStream().use { if (it.read(b) != 16) return false }
        return String(b, Charsets.ISO_8859_1) == HEADER
    }

    /**
     * Перевести відкриту базу в зашифровану: копія через sqlcipher_export у тимчасовий файл, потім заміна.
     * Безпечно при обриві: доки не перейменовано, лишається повна стара база (тимчасову приберемо наступного разу).
     */
    fun encryptIfPlain(f: File, k: String) {
        val tmp = File(f.parentFile, f.name + ".enc")
        tmp.delete()
        if (!isPlain(f)) return
        load()
        val t0 = System.currentTimeMillis()
        val db = SQLiteDatabase.openDatabase(f.path, ByteArray(0), null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null)   // CREATE — інакше ATTACH не створить новий файл
        try {
            // усе з журналу WAL — у сам файл, щоб нічого не лишилось поза копією
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            val ver = db.version
            db.execSQL("ATTACH DATABASE ? AS enc KEY ?", arrayOf<Any>(tmp.path, k))
            db.rawQuery("SELECT sqlcipher_export('enc')", null).use { it.moveToFirst() }
            db.execSQL("PRAGMA enc.user_version = $ver")
            db.execSQL("DETACH DATABASE enc")
        } finally { db.close() }
        // стару базу закрито й злито повністю — її журнали порожні; прибираємо, щоб SQLite не застосував їх до нового файла
        for (s in listOf("-wal", "-shm", "-journal")) File(f.path + s).delete()
        if (!tmp.renameTo(f)) { tmp.delete(); error("rename failed") }
        Log.i(TAG, "encrypted ${f.name}: ${f.length() / 1024} КБ за ${System.currentTimeMillis() - t0} мс")
        Repo.diag("db_encrypted", mapOf("kb" to f.length() / 1024, "ms" to System.currentTimeMillis() - t0))
    }

    /**
     * Ключ бази у форматі сирого ключа SQLCipher `x'…'` (64 hex): без повільного виведення ключа з пароля
     * при кожному відкритті (важливо для пушів у фоні).
     */
    /** Наперед, окремим потоком: бібліотека на 2 МБ і ключ з апаратного сховища — десятки мілісекунд, які раніше чекав головний потік до першого кадру. */
    fun warm(ctx: Context) { load(); key(ctx) }

    @Synchronized
    fun key(ctx: Context): String {
        key?.let { return it }
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString("k", null)
        val raw = if (stored != null) {
            unwrap(stored) ?: run {
                // Ключа Keystore немає зовсім (стерли) — стару базу вже не відкрити: починаємо з чистої.
                // Якщо ж ключ є, а розшифрувати не вдалось (збій Keystore) — падаємо, а не затираємо: база ціла, спробуємо ще.
                if (hasMaster()) error("db key unwrap failed")
                Log.w(TAG, "keystore key gone — fresh database")
                Repo.diag("db_key_lost", emptyMap())
                dropEncrypted(ctx)
                newKey(prefs)
            }
        } else {
            // ключа ще не було: зашифрованих баз теж бути не може (окрім залишків після стертого ключа — прибираємо)
            dropEncrypted(ctx)
            newKey(prefs)
        }
        val hex = raw.joinToString("") { "%02X".format(it) }
        raw.fill(0)
        return "x'$hex'".also { key = it }
    }

    /** Наші бази, які вже не розшифрувати (ключ втрачено), — прибрати, щоб Room створив чисті. Чужі бази (Firebase тощо) не чіпаємо. */
    private fun dropEncrypted(ctx: Context) {
        for (n in OURS) if (ctx.getDatabasePath(n).exists() && !isPlain(ctx.getDatabasePath(n))) ctx.deleteDatabase(n)
    }

    private fun newKey(prefs: android.content.SharedPreferences): ByteArray {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, master())
        val wrapped = c.iv + c.doFinal(raw)
        // commit: ключ має лягти на диск раніше, ніж ним зашифрують базу
        check(prefs.edit().putString("k", Base64.encodeToString(wrapped, Base64.NO_WRAP)).commit()) { "db key not saved" }
        return raw
    }

    private fun unwrap(s: String): ByteArray? {
        if (!hasMaster()) return null
        val b = Base64.decode(s, Base64.NO_WRAP)
        var last: Exception? = null
        repeat(3) { i ->
            try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, master(), GCMParameterSpec(128, b, 0, 12))
                return c.doFinal(b, 12, b.size - 12)
            } catch (e: Exception) { last = e; Thread.sleep(200L * (i + 1)) }
        }
        Log.e(TAG, "unwrap", last)
        return null
    }

    private fun ks() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun hasMaster() = runCatching { ks().containsAlias(ALIAS) }.getOrDefault(true)   // не знаємо — вважаємо, що є (не стирати)

    private fun master(): SecretKey {
        (ks().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}
