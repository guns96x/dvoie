package ua.dvoie.chat.signal

import ua.dvoie.chat.L

import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Протокол Signal для Dvoie (офіційна libsignal): PQXDH (X25519 + Kyber-1024) для першого контакту
 * і Double Ratchet — ключ змінюється з кожним повідомленням (пряма й зворотна секретність).
 * Цей файл не залежить від Android — його перевіряють звичайні тести на комп'ютері.
 */

/** Усе, що телефон зберігає для Signal: свій ключ, підписані ключі, сесії, ключі співрозмовників. */
class StoreData(
    var identity: ByteArray,
    var regId: Int,
    val preKeys: MutableMap<Int, ByteArray> = LinkedHashMap(),
    val signed: MutableMap<Int, ByteArray> = LinkedHashMap(),
    val kyber: MutableMap<Int, ByteArray> = LinkedHashMap(),
    val sessions: MutableMap<String, ByteArray> = LinkedHashMap(),
    val identities: MutableMap<String, ByteArray> = LinkedHashMap(),
    var curSigned: Int = 0,
    var curKyber: Int = 0,
    var rotatedAt: Long = 0,
) {
    fun encode(): String {
        val b = Base64.getEncoder()
        val sb = StringBuilder()
        sb.append("I|").append(b.encodeToString(identity)).append('|').append(regId).append('\n')
        sb.append("C|").append(curSigned).append('|').append(curKyber).append('|').append(rotatedAt).append('\n')
        preKeys.forEach { (k, v) -> sb.append("P|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        signed.forEach { (k, v) -> sb.append("S|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        kyber.forEach { (k, v) -> sb.append("K|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        sessions.forEach { (k, v) -> sb.append("X|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        identities.forEach { (k, v) -> sb.append("D|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        return sb.toString()
    }

    companion object {
        fun decode(s: String): StoreData {
            val d = Base64.getDecoder()
            var out: StoreData? = null
            val lines = s.lines().filter { it.isNotBlank() }
            for (l in lines) {
                val p = l.split('|')
                if (p[0] == "I") out = StoreData(d.decode(p[1]), p[2].toInt())
            }
            val r = out ?: error(L("Сховище Signal пошкоджене"))
            for (l in lines) {
                val p = l.split('|')
                when (p[0]) {
                    "C" -> { r.curSigned = p[1].toInt(); r.curKyber = p[2].toInt(); r.rotatedAt = p[3].toLong() }
                    "P" -> r.preKeys[p[1].toInt()] = d.decode(p[2])
                    "S" -> r.signed[p[1].toInt()] = d.decode(p[2])
                    "K" -> r.kyber[p[1].toInt()] = d.decode(p[2])
                    "X" -> r.sessions[p[1]] = d.decode(p[2])
                    "D" -> r.identities[p[1]] = d.decode(p[2])
                }
            }
            return r
        }

        /** Новий «телефон»: свій ключ особи + перший набір підписаних ключів. */
        fun create(now: Long = System.currentTimeMillis()): StoreData {
            val id = IdentityKeyPair.generate()
            return StoreData(id.serialize(), KeyHelper.generateRegistrationId(false)).also { it.rotate(now) }
        }
    }

    private val rnd = SecureRandom()
    private fun newId() = rnd.nextInt(0x7FFFFF) + 1

    /** Нові підписані ключі (класичний і постквантовий). Старі лишаються на випадок запізнілих повідомлень. */
    fun rotate(now: Long = System.currentTimeMillis()) {
        val id = IdentityKeyPair(identity)
        val spkId = newId()
        val kp = ECKeyPair.generate()
        signed[spkId] = SignedPreKeyRecord(spkId, now, kp, id.privateKey.calculateSignature(kp.publicKey.serialize())).serialize()
        val kId = newId()
        val kkp = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        kyber[kId] = KyberPreKeyRecord(kId, now, kkp, id.privateKey.calculateSignature(kkp.publicKey.serialize())).serialize()
        // Один «багаторазовий» одноразовий ключ — для повного X3DH (його не видаляємо після використання).
        if (preKeys.isEmpty()) { val pid = newId(); preKeys[pid] = PreKeyRecord(pid, ECKeyPair.generate()).serialize() }
        curSigned = spkId; curKyber = kId; rotatedAt = now
        while (signed.size > 3) signed.remove(signed.keys.first())
        while (kyber.size > 3) kyber.remove(kyber.keys.first())
    }
}

/** Публічний набір ключів (його бачить співрозмовник через сервер). */
class Bundle(
    val reg: Int, val identity: ByteArray,
    val preKeyId: Int, val preKey: ByteArray,
    val spkId: Int, val spk: ByteArray, val spkSig: ByteArray,
    val kId: Int, val k: ByteArray, val kSig: ByteArray,
) {
    fun toPreKeyBundle() = PreKeyBundle(
        reg, 1, preKeyId, ECPublicKey(preKey),
        spkId, ECPublicKey(spk), spkSig, IdentityKey(identity),
        kId, KEMPublicKey(k), kSig,
    )

    fun toMap(): Map<String, Any> {
        val b = Base64.getEncoder()
        return mapOf(
            "v" to 1, "reg" to reg, "id" to b.encodeToString(identity),
            "pkId" to preKeyId, "pk" to b.encodeToString(preKey),
            "spkId" to spkId, "spk" to b.encodeToString(spk), "spkSig" to b.encodeToString(spkSig),
            "kId" to kId, "k" to b.encodeToString(k), "kSig" to b.encodeToString(kSig),
        )
    }

    companion object {
        fun fromMap(m: Map<*, *>?): Bundle? = runCatching {
            m ?: return null
            val d = Base64.getDecoder()
            fun i(k: String) = (m[k] as Number).toInt()
            fun s(k: String) = d.decode(m[k] as String)
            Bundle(i("reg"), s("id"), i("pkId"), s("pk"), i("spkId"), s("spk"), s("spkSig"), i("kId"), s("k"), s("kSig"))
        }.getOrNull()
    }
}

/** Сховище для libsignal поверх [StoreData]; [onChange] — зберегти на диск. */
class Store(val d: StoreData, private val onChange: () -> Unit) : SignalProtocolStore {
    private fun key(a: SignalProtocolAddress) = "${a.name}.${a.deviceId}"
    private val senderKeys = HashMap<String, ByteArray>()

    override fun getIdentityKeyPair() = IdentityKeyPair(d.identity)
    override fun getLocalRegistrationId() = d.regId
    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val old = d.identities[key(address)]
        val new = identityKey.serialize()
        d.identities[key(address)] = new; onChange()
        return if (old != null && !old.contentEquals(new)) IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        else IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
    }
    // Довіряємо з першого разу (як Signal); зміну ключа застосунок показує попередженням і кодом безпеки.
    override fun isTrustedIdentity(address: SignalProtocolAddress, identityKey: IdentityKey, direction: IdentityKeyStore.Direction) = true
    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? = d.identities[key(address)]?.let { IdentityKey(it) }

    override fun loadPreKey(preKeyId: Int) = PreKeyRecord(d.preKeys[preKeyId] ?: throw InvalidKeyIdException(L("Немає ключа {0}", preKeyId)))
    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) { d.preKeys[preKeyId] = record.serialize(); onChange() }
    override fun containsPreKey(preKeyId: Int) = d.preKeys.containsKey(preKeyId)
    override fun removePreKey(preKeyId: Int) { /* багаторазовий — не видаляємо */ }

    override fun loadSession(address: SignalProtocolAddress) = d.sessions[key(address)]?.let { SessionRecord(it) } ?: SessionRecord()
    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { a -> d.sessions[key(a)]?.let { SessionRecord(it) } ?: throw NoSessionException(L("Немає сесії з {0}", a.name)) }
    override fun getSubDeviceSessions(name: String): List<Int> = emptyList()
    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) { d.sessions[key(address)] = record.serialize(); onChange() }
    override fun containsSession(address: SignalProtocolAddress) = d.sessions.containsKey(key(address))
    override fun deleteSession(address: SignalProtocolAddress) { d.sessions.remove(key(address)); onChange() }
    override fun deleteAllSessions(name: String) { d.sessions.keys.filter { it.startsWith("$name.") }.forEach { d.sessions.remove(it) }; onChange() }

    override fun loadSignedPreKey(signedPreKeyId: Int) = SignedPreKeyRecord(d.signed[signedPreKeyId] ?: throw InvalidKeyIdException(L("Немає підписаного ключа")))
    override fun loadSignedPreKeys() = d.signed.values.map { SignedPreKeyRecord(it) }
    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) { d.signed[signedPreKeyId] = record.serialize(); onChange() }
    override fun containsSignedPreKey(signedPreKeyId: Int) = d.signed.containsKey(signedPreKeyId)
    override fun removeSignedPreKey(signedPreKeyId: Int) { d.signed.remove(signedPreKeyId); onChange() }

    override fun loadKyberPreKey(kyberPreKeyId: Int) = KyberPreKeyRecord(d.kyber[kyberPreKeyId] ?: throw InvalidKeyIdException(L("Немає Kyber-ключа")))
    override fun loadKyberPreKeys() = d.kyber.values.map { KyberPreKeyRecord(it) }
    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) { d.kyber[kyberPreKeyId] = record.serialize(); onChange() }
    override fun containsKyberPreKey(kyberPreKeyId: Int) = d.kyber.containsKey(kyberPreKeyId)
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) { /* «останній резерв» — багаторазовий */ }

    override fun storeSenderKey(sender: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) { senderKeys["${key(sender)}/$distributionId"] = record.serialize() }
    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        senderKeys["${key(sender)}/$distributionId"]?.let { SenderKeyRecord(it) }
}

/** Шифрування/розшифрування повідомлень між двома людьми. */
class SignalEngine(val store: Store) {
    private fun addr(uid: String) = SignalProtocolAddress(uid, 1)

    fun bundle(): Bundle {
        val d = store.d
        val id = IdentityKeyPair(d.identity)
        val spk = SignedPreKeyRecord(d.signed[d.curSigned]!!)
        val k = KyberPreKeyRecord(d.kyber[d.curKyber]!!)
        val (pkId, pkBytes) = d.preKeys.entries.first()
        return Bundle(d.regId, id.publicKey.serialize(), pkId, PreKeyRecord(pkBytes).keyPair.publicKey.serialize(),
            spk.id, spk.keyPair.publicKey.serialize(), spk.signature, k.id, k.keyPair.publicKey.serialize(), k.signature)
    }

    fun hasSession(peer: String) = store.containsSession(addr(peer))
    fun reset(peer: String) = store.deleteSession(addr(peer))
    fun peerIdentity(peer: String): ByteArray? = store.d.identities["$peer.1"]
    fun myIdentity(): ByteArray = IdentityKeyPair(store.d.identity).publicKey.serialize()

    /** Повертає (тип, байти). Якщо сесії ще немає — будує її з набору ключів співрозмовника. */
    fun encrypt(peer: String, plain: ByteArray, bundle: Bundle?): Pair<Int, ByteArray> {
        val a = addr(peer)
        if (!store.containsSession(a)) {
            val b = bundle ?: throw NoSessionException(L("Немає ключів співрозмовника"))
            SessionBuilder(store, a).process(b.toPreKeyBundle())
        }
        val m = SessionCipher(store, a).encrypt(plain)
        return m.type to m.serialize()
    }

    fun decrypt(peer: String, type: Int, bytes: ByteArray): ByteArray {
        val c = SessionCipher(store, addr(peer))
        return if (type == CiphertextMessage.PREKEY_TYPE) c.decrypt(PreKeySignalMessage(bytes)) else c.decrypt(SignalMessage(bytes))
    }

    /** Номер безпеки Signal (60 цифр) — однаковий на обох телефонах. */
    fun safetyNumber(me: String, peer: String): String? {
        val pid = peerIdentity(peer) ?: return null
        return NumericFingerprintGenerator(5200).createFor(1, me.toByteArray(), IdentityKey(myIdentity()), peer.toByteArray(), IdentityKey(pid))
            .displayableFingerprint.displayText
    }
}
