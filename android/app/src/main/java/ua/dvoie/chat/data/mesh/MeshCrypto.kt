package ua.dvoie.chat.data.mesh

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Конверт мережі Dvoie (docs/MESH.md). Без Android — перевіряється юніт-тестами (`MeshCryptoTest`), формат збігається з
 * `functions/mesh.js`: AES-256-GCM, nonce(12) ‖ шифротекст ‖ тег(16), base64.
 *
 * Відкрите в конверті: `i` id, `e` строк, `h` стрибки, `k` kid, `t` денна мітка для адресата. Решта — під ключем вмісту CK,
 * який загорнуто ключем відправника для сервера (`ws`) і ключем пари для адресата (`wp`).
 */
object MeshCrypto {
    const val DAY = 86_400_000L
    /** Конверт і так не ходить колами (кожен бере його раз), тож межа — лише від зіпсованих. До 2.23.2 було 16: такі телефони довшого ланцюжка не приймуть. */
    const val MAX_HOPS = 200
    private val rnd = SecureRandom()
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }
    fun enc(b: ByteArray): String = b64e.encodeToString(b)
    fun dec(s: String): ByteArray = b64d.decode(s)

    fun seal(key: ByteArray, plain: ByteArray, aad: String): String {
        val n = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, n))
        c.updateAAD(aad.toByteArray())
        return enc(n + c.doFinal(plain))
    }

    fun open(key: ByteArray, blob: String, aad: String): ByteArray {
        val b = dec(blob)
        require(b.size >= 28) { "short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, b, 0, 12))
        c.updateAAD(aad.toByteArray())
        return c.doFinal(b, 12, b.size - 12)
    }

    /** Денна мітка, за якою адресат упізнає своє (8 байт HMAC — сторонні не зв'яжуть конверти різних днів). */
    fun tag(pairKey: ByteArray, day: Long): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(pairKey, "HmacSHA256"))
        return enc(m.doFinal("dvoie-mesh-tag|$day".toByteArray()).copyOf(8))
    }

    /** Токен «нести далі не треба»: знають лише сервер і адресат (ті, хто розгорнув CK). */
    fun ackToken(ck: ByteArray): String = token(ck, "dvoie-mesh-ack")
    /** Токен «адресат отримав» (з 2.23.2): сервер його не видає, тож ✓✓ не з'явиться від того, що конверт лише дійшов до інтернету. */
    fun gotToken(ck: ByteArray): String = token(ck, "dvoie-mesh-got")
    private fun token(ck: ByteArray, what: String): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(ck, "HmacSHA256"))
        return enc(m.doFinal(what.toByteArray()).copyOf(16))
    }

    /** «Зобов'язання» в конверті: носій перевіряє ним підтвердження, але сам підробити його не може. */
    fun commit(token: String): String = enc(java.security.MessageDigest.getInstance("SHA-256").digest(dec(token)).copyOf(16))

    /** Чи справжнє підтвердження [token] для конверта з зобов'язанням [a]. */
    fun ackValid(a: String, token: String): Boolean = runCatching { commit(token) == a }.getOrDefault(false)

    /**
     * Скласти конверт. [header] — `{chat, to, from, v, st, ct}` (той самий шифротекст Signal, що пішов би у Firestore).
     * [pairKey] — мій ключ для цього чату, який співрозмовник уже отримав (`meshk`); null — лише через сервер.
     */
    fun build(id: String, exp: Long, kid: String, relayKey: ByteArray, pairKey: ByteArray?, header: JSONObject, now: Long): JSONObject {
        val ck = random(32)
        return JSONObject().put("i", id).put("e", exp).put("h", 0).put("k", kid).put("a", commit(ackToken(ck))).put("g", commit(gotToken(ck)))
            .put("ws", seal(relayKey, ck, "dvoie-mesh-ws|$id"))
            .put("c", seal(ck, header.toString().toByteArray(), "dvoie-mesh-c|$id"))
            .apply {
                if (pairKey != null) {
                    put("t", tag(pairKey, now / DAY))
                    put("wp", seal(pairKey, ck, "dvoie-mesh-wp|$id"))
                }
            }
    }

    class Opened(val header: JSONObject, val ack: String, val got: String)

    /** Розгорнути конверт ключем пари (я — адресат). Не мій або зіпсований — null. */
    fun openDirect(env: JSONObject, pairKey: ByteArray): Opened? = runCatching {
        val id = env.getString("i")
        val ck = open(pairKey, env.getString("wp"), "dvoie-mesh-wp|$id")
        Opened(JSONObject(String(open(ck, env.getString("c"), "dvoie-mesh-c|$id"))), ackToken(ck), gotToken(ck))
    }.getOrNull()

    /** Мітки цього ключа за весь можливий строк життя конверта (сьогодні й 8 днів назад). */
    fun tagsFor(pairKey: ByteArray, now: Long): List<String> = (0..8).map { tag(pairKey, now / DAY - it) }

    /** Чи придатний конверт до зберігання й передачі далі (розмір, строк, стрибки, поля). */
    fun sane(env: JSONObject, now: Long, maxBytes: Int = 24_576): Boolean = runCatching {
        val id = env.getString("i")
        val e = env.getLong("e")
        id.matches(Regex("[A-Za-z0-9_-]{8,64}")) && e > now && e < now + 8 * DAY &&
            env.optInt("h", 0) in 0..MAX_HOPS && env.getString("k").length in 8..32 &&
            env.getString("ws").isNotEmpty() && env.getString("c").isNotEmpty() && env.getString("a").length in 16..32 &&
            env.toString().length <= maxBytes
    }.getOrDefault(false)
}
