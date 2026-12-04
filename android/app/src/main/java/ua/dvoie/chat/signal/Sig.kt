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
    private const val ROTATE_MS = 30L * 24 * 3600_000
    private lateinit var file: File
    private lateinit var data: StoreData
    private lateinit var engine: SignalEngine
    @Volatile var ready = false
        private set

    @Synchronized
    fun init(ctx: Context) {
        if (ready) return
        file = File(ctx.filesDir, "signal.store")
        data = runCatching { if (file.exists()) StoreData.decode(String(unwrap(file.readBytes()))) else null }.getOrNull()
            ?: StoreData.create().also { save(it) }
        engine = SignalEngine(Store(data) { save(data) })
        ready = true
    }

    private fun ksKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return g.generateKey()
    }

    private fun wrap(b: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, ksKey())
        return c.iv + c.doFinal(b)
    }

    private fun unwrap(b: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, ksKey(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        return c.doFinal(b.copyOfRange(12, b.size))
    }

    @Synchronized
    private fun save(d: StoreData) {
        val tmp = File(file.parentFile, "signal.store.tmp")
        tmp.writeBytes(wrap(d.encode().toByteArray()))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Набір ключів для публікації в профілі. Раз на 30 днів — нові підписані ключі. */
    @Synchronized
    fun bundleMap(): Map<String, Any> {
        check(ready) { L("Signal не готовий") }
        if (System.currentTimeMillis() - data.rotatedAt > ROTATE_MS) { data.rotate(); save(data) }
        return engine.bundle().toMap()
    }

    // Якщо сховище не завантажилось — застосунок і далі працює старим способом шифрування.
    @Synchronized fun hasSession(peer: String) = ready && engine.hasSession(peer)
    @Synchronized fun reset(peer: String) { if (ready) engine.reset(peer) }
    @Synchronized fun peerIdentity(peer: String): ByteArray? = if (ready) engine.peerIdentity(peer) else null
    @Synchronized fun myIdentity(): ByteArray? = if (ready) engine.myIdentity() else null
    @Synchronized fun encrypt(peer: String, plain: ByteArray, bundle: Bundle?): Pair<Int, ByteArray> {
        check(ready) { L("Signal не готовий") }; return engine.encrypt(peer, plain, bundle)
    }
    @Synchronized fun decrypt(peer: String, type: Int, bytes: ByteArray): ByteArray {
        check(ready) { L("Signal не готовий") }; return engine.decrypt(peer, type, bytes)
    }
    @Synchronized fun safetyNumber(me: String, peer: String): String? = if (ready) engine.safetyNumber(me, peer) else null
}
