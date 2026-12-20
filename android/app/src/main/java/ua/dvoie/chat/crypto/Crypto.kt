package ua.dvoie.chat.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.crypto.tink.subtle.X25519
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Наскрізне шифрування.
 *
 * - У кожного телефона є довготривалий ключ X25519. Приватна частина ніколи не залишає пристрій:
 *   вона зберігається зашифрованою ключем з апаратного сховища Android Keystore.
 * - Кожне повідомлення шифрується власним одноразовим ключем:
 *   key = HKDF( X25519(ефемерний, отримувач) || X25519(відправник, отримувач) ),
 *   а сам текст — AES-256-GCM з прив'язкою до чату, відправника, отримувача і id повідомлення.
 * - Файли (фото, відео, голосові) шифруються випадковим ключем AES-256-GCM блоками по 64 КБ.
 *   Ключ файлу передається всередині зашифрованого повідомлення.
 * - Сервер (Google) бачить лише шифротекст.
 */
object Crypto {
    private const val KS_ALIAS = "dvoie_master"
    private const val CHUNK = 64 * 1024
    private val rnd = SecureRandom()
    private lateinit var prefs: SharedPreferences
    @Volatile private var priv: ByteArray? = null

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("keys", Context.MODE_PRIVATE)
    }

    fun b64e(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun b64d(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    fun b64url(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized
    fun privateKey(): ByteArray {
        priv?.let { return it }
        val stored = prefs.getString("id_priv", null)
        val key = if (stored != null) {
            val b = b64d(stored)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, b, 0, 12))
            c.doFinal(b, 12, b.size - 12)
        } else {
            val p = X25519.generatePrivateKey()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, masterKey())
            val ct = c.doFinal(p)
            prefs.edit().putString("id_priv", b64e(c.iv + ct)).apply()
            p
        }
        priv = key
        return key
    }

    /** Сховати секрет ключем Android Keystore (для prefs): iv ‖ шифротекст, base64. */
    fun ksSeal(plain: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        return b64e(c.iv + c.doFinal(plain))
    }
    fun ksOpen(s: String): ByteArray {
        val b = b64d(s)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, b, 0, 12))
        return c.doFinal(b, 12, b.size - 12)
    }

    fun publicKey(): ByteArray = X25519.publicFromPrivate(privateKey())
    fun publicKeyB64(): String = b64e(publicKey())

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, len: Int = 32): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < len) {
            mac.update(t); mac.update(info); mac.update(i.toByte())
            t = mac.doFinal(); out.write(t); i++
        }
        return out.toByteArray().copyOf(len)
    }

    class Sealed(val eph: String, val iv: String, val ct: String)

    fun seal(plain: ByteArray, peerPub: ByteArray, aad: ByteArray): Sealed {
        val ephPriv = X25519.generatePrivateKey()
        val ephPub = X25519.publicFromPrivate(ephPriv)
        val s1 = X25519.computeSharedSecret(ephPriv, peerPub)
        val s2 = X25519.computeSharedSecret(privateKey(), peerPub)
        val key = hkdf(s1 + s2, ephPub, "dvoie/msg/v1".toByteArray() + aad)
        val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return Sealed(b64e(ephPub), b64e(iv), b64e(c.doFinal(plain)))
    }

    fun open(eph: String, iv: String, ct: String, senderPub: ByteArray, aad: ByteArray): ByteArray {
        val ephPub = b64d(eph)
        val s1 = X25519.computeSharedSecret(privateKey(), ephPub)
        val s2 = X25519.computeSharedSecret(privateKey(), senderPub)
        val key = hkdf(s1 + s2, ephPub, "dvoie/msg/v1".toByteArray() + aad)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, b64d(iv)))
        c.updateAAD(aad)
        return c.doFinal(b64d(ct))
    }

    private fun chunkNonce(i: Long) = ByteBuffer.allocate(12).putInt(0).putLong(i).array()

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    /** Потокове шифрування файлу: блоки по 64 КБ, кожен з власним nonce і позначкою "останній". */
    fun encryptFile(input: InputStream, out: OutputStream, key: ByteArray) {
        input.use { inp ->
            out.use { o ->
                val k = SecretKeySpec(key, "AES")
                var cur = ByteArray(CHUNK)
                var next = ByteArray(CHUNK)
                var curN = readFully(inp, cur)
                var idx = 0L
                while (true) {
                    val nextN = if (curN == CHUNK) readFully(inp, next) else 0
                    val last = nextN == 0
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, chunkNonce(idx)))
                    c.updateAAD(byteArrayOf(if (last) 1 else 0))
                    o.write(c.doFinal(cur, 0, curN))
                    if (last) break
                    val t = cur; cur = next; next = t
                    curN = nextN; idx++
                }
            }
        }
    }

    fun decryptFile(input: InputStream, out: OutputStream, key: ByteArray) {
        input.use { inp ->
            out.use { o ->
                val k = SecretKeySpec(key, "AES")
                val size = CHUNK + 16
                var cur = ByteArray(size)
                var next = ByteArray(size)
                var curN = readFully(inp, cur)
                var idx = 0L
                while (true) {
                    val nextN = if (curN == size) readFully(inp, next) else 0
                    val last = nextN == 0
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, chunkNonce(idx)))
                    c.updateAAD(byteArrayOf(if (last) 1 else 0))
                    o.write(c.doFinal(cur, 0, curN))
                    if (last) break
                    val t = cur; cur = next; next = t
                    curN = nextN; idx++
                }
            }
        }
    }

    private val SAFETY_EMOJI = listOf(
        "🐶", "🐱", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔", "🐧", "🐦", "🦉",
        "🦄", "🐝", "🦋", "🐢", "🐙", "🐬", "🐳", "🦀", "🌵", "🌲", "🌻", "🌹", "🍀", "🍁", "🍄", "🌙",
        "⭐", "☀️", "🌈", "⚡", "❄️", "🔥", "💧", "🍎", "🍋", "🍉", "🍇", "🍓", "🍒", "🥑", "🥕", "🌽",
        "🍕", "🍩", "🎂", "☕", "⚽", "🏀", "🎸", "🎹", "🎈", "🎁", "🔑", "⚓", "🚀", "✈️", "🚲", "⛵",
    )

    /** Код безпеки з 4 емодзі (як у Telegram): легко звірити очима. Однаковий на обох телефонах. */
    fun safetyEmoji(a: ByteArray, b: ByteArray): List<String> {
        val (x, y) = if (b64e(a) < b64e(b)) a to b else b to a
        val h = MessageDigest.getInstance("SHA-256").digest("dvoie/safety-emoji/v1".toByteArray() + x + y)
        return (0 until 4).map { SAFETY_EMOJI[(h[it].toInt() and 0xff) % SAFETY_EMOJI.size] }
    }

    /** Код безпеки: однаковий на обох телефонах, якщо ключі справжні. 12 груп по 5 цифр. */
    fun safetyCode(a: ByteArray, b: ByteArray): List<String> {
        val (x, y) = if (b64e(a) < b64e(b)) a to b else b to a
        val h = MessageDigest.getInstance("SHA-256").digest("dvoie/safety/v1".toByteArray() + x + y)
        val h2 = MessageDigest.getInstance("SHA-256").digest(h)
        val all = h + h2
        return (0 until 12).map { i ->
            val v = ((all[i * 5].toLong() and 0xff) shl 32) or
                ((all[i * 5 + 1].toLong() and 0xff) shl 24) or
                ((all[i * 5 + 2].toLong() and 0xff) shl 16) or
                ((all[i * 5 + 3].toLong() and 0xff) shl 8) or
                (all[i * 5 + 4].toLong() and 0xff)
            (v % 100000).toString().padStart(5, '0')
        }
    }
}
