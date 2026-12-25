package ua.dvoie.chat.signal

import ua.dvoie.chat.L

import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.UntrustedIdentityException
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
    /** Новий ключ особи, який хтось (сервер або сама людина) показав замість відомого: чекає рішення людини, сам не приймається. */
    val pending: MutableMap<String, ByteArray> = LinkedHashMap(),
    /** Уже використані перші повідомлення («kyber|spk|ключ») — щоб те саме не прийнялось удруге після скидання сесії. */
    val usedBase: MutableSet<String> = LinkedHashSet(),
    /** Чий ключ для дзвінків, геопозиції й нотаток підтверджено підписом особи Signal: без підпису від них уже не приймаємо. */
    val boxSigned: MutableSet<String> = LinkedHashSet(),
    /** З ким розмова розійшлась: наступне повідомлення почне нову сесію. На диску — інакше процес, убитий до нього, лишав розмову на зламаній сесії. */
    val stale: MutableSet<String> = LinkedHashSet(),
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
        pending.forEach { (k, v) -> sb.append("N|").append(k).append('|').append(b.encodeToString(v)).append('\n') }
        usedBase.forEach { sb.append("U|").append(it).append('\n') }
        boxSigned.forEach { sb.append("B|").append(it).append('\n') }
        stale.forEach { sb.append("R|").append(it).append('\n') }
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
                    "N" -> r.pending[p[1]] = d.decode(p[2])
                    "U" -> r.usedBase += l.substringAfter('|')
                    "B" -> r.boxSigned += p[1]
                    "R" -> r.stale += p[1]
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
    private val KEEP get() = 6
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
        // «Одноразовий» ключ для повного X3DH у нас спільний для всіх (сервер не вміє видавати по одному), тож міняємо його разом з іншими:
        // раніше він був один назавжди.
        val pid = newId(); preKeys[pid] = PreKeyRecord(pid, ECKeyPair.generate()).serialize()
        curSigned = spkId; curKyber = kId; rotatedAt = now
        // Зміна раз на 7 днів, зберігаємо 6: конверт може чекати на сервері 30 днів. Далі старі перші повідомлення не відкрити навіть із цього телефона.
        for (m in listOf(signed, kyber, preKeys)) while (m.size > KEEP) m.remove(m.keys.first())
        usedBase.removeAll { it.substringBefore('|').toIntOrNull() !in kyber }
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
    fun changed() = onChange()
    private fun key(a: SignalProtocolAddress) = "${a.name}.${a.deviceId}"
    private val senderKeys = HashMap<String, ByteArray>()

    override fun getIdentityKeyPair() = IdentityKeyPair(d.identity)
    override fun getLocalRegistrationId() = d.regId
    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val old = d.identities[key(address)]
        val new = identityKey.serialize()
        // той самий ключ — нічого писати: libsignal кличе це на кожне повідомлення, і файл сховища переписувався двічі
        if (old == null || !old.contentEquals(new)) { d.identities[key(address)] = new; onChange() }
        return if (old != null && !old.contentEquals(new)) IdentityKeyStore.IdentityChange.REPLACED_EXISTING
        else IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
    }
    // Довіряємо з першого разу (як Signal). Інший ключ для вже відомої людини — ні: доки людина не підтвердить, ним не шифруємо й від нього не приймаємо.
    override fun isTrustedIdentity(address: SignalProtocolAddress, identityKey: IdentityKey, direction: IdentityKeyStore.Direction) =
        d.identities[key(address)]?.contentEquals(identityKey.serialize()) ?: true
    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? = d.identities[key(address)]?.let { IdentityKey(it) }

    override fun loadPreKey(preKeyId: Int) = PreKeyRecord(d.preKeys[preKeyId] ?: throw InvalidKeyIdException(L("Немає ключа {0}", preKeyId)))
    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) { d.preKeys[preKeyId] = record.serialize(); onChange() }
    override fun containsPreKey(preKeyId: Int) = d.preKeys.containsKey(preKeyId)
    override fun removePreKey(preKeyId: Int) { /* спільний для всіх — живе до зміни (rotate) */ }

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
    /** Ключ багаторазовий, але кожне перше повідомлення — ні: те саме вдруге (сервер повторив його після скидання сесії) відкидаємо. */
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val k = "$kyberPreKeyId|$signedPreKeyId|" + Base64.getEncoder().encodeToString(baseKey.serialize())
        if (!d.usedBase.add(k)) throw ReusedBaseKeyException("reused base key")
        onChange()
    }

    override fun storeSenderKey(sender: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) { senderKeys["${key(sender)}/$distributionId"] = record.serialize() }
    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        senderKeys["${key(sender)}/$distributionId"]?.let { SenderKeyRecord(it) }
}

/** Шифрування/розшифрування повідомлень між двома людьми. */
class SignalEngine(val store: Store, private val clock: () -> Long = System::currentTimeMillis) {
    private fun addr(uid: String) = SignalProtocolAddress(uid, 1)

    fun bundle(): Bundle {
        val d = store.d
        val id = IdentityKeyPair(d.identity)
        val spk = SignedPreKeyRecord(d.signed[d.curSigned]!!)
        val k = KyberPreKeyRecord(d.kyber[d.curKyber]!!)
        val (pkId, pkBytes) = d.preKeys.entries.last()
        return Bundle(d.regId, id.publicKey.serialize(), pkId, PreKeyRecord(pkBytes).keyPair.publicKey.serialize(),
            spk.id, spk.keyPair.publicKey.serialize(), spk.signature, k.id, k.keyPair.publicKey.serialize(), k.signature)
    }

    /** Розмова розійшлась: наступне наше повідомлення почне нову сесію, а стара лишається — нею ще читаємо те, що в дорозі. */
    private val stale get() = store.d.stale
    fun hasSession(peer: String) = peer !in stale && store.containsSession(addr(peer))
    fun refresh(peer: String) { if (stale.add(peer)) store.changed() }

    // ---- Довіра до ключа особи ----
    fun pending(peer: String): ByteArray? = store.d.pending["$peer.1"]
    /** Показали ключ [id]: true — той самий (або перший, і його запам'ятали), false — інший, чекає рішення людини. */
    fun see(peer: String, id: ByteArray): Boolean {
        val k = "$peer.1"
        val known = store.d.identities[k]
        if (known == null) { store.d.identities[k] = id; store.changed(); return true }
        val same = known.contentEquals(id)
        if (!same && isRetired(peer, id)) return false
        if (same) { if (store.d.pending.remove(k) != null) store.changed() }
        else if (store.d.pending[k]?.contentEquals(id) != true) { store.d.pending[k] = id; store.changed() }
        return same
    }
    /**
     * Попередній ключ людини одразу після підтвердження нового: запізнілий старий профіль — не «ще одна зміна ключа».
     * Лише 10 хвилин: якщо людина справді повернулась на старий телефон, далі про це спитаємо, як про будь-яку зміну.
     */
    internal val retired = HashMap<String, Pair<ByteArray, Long>>()
    fun isRetired(peer: String, id: ByteArray) = retired["$peer.1"]?.let { (k, at) -> clock() - at < 600_000 && k.contentEquals(id) } == true
    /** Людина підтвердила новий ключ [id] — саме той, який бачила на екрані. */
    fun accept(peer: String, id: ByteArray): Boolean {
        val k = "$peer.1"
        if (store.d.pending[k]?.contentEquals(id) != true) return false
        store.d.identities[k]?.let { retired[k] = it to clock() }
        store.d.identities[k] = id; store.d.pending.remove(k); store.d.boxSigned.remove(peer); stale.remove(peer)
        store.deleteSession(addr(peer))
        return true
    }

    // ---- Підпис ключа X25519 (дзвінки, геопозиція, нотатки): без нього код безпеки його не охоплював ----
    private fun boxMsg(uid: String, box: ByteArray) = "dvoie/box-key/v1|$uid|".toByteArray() + box
    fun signBox(me: String, box: ByteArray): ByteArray = IdentityKeyPair(store.d.identity).privateKey.calculateSignature(boxMsg(me, box))
    /** Чи ключ [box] справді підписала відома нам особа. */
    fun checkBox(peer: String, box: ByteArray, sig: ByteArray): Boolean {
        val id = store.d.identities["$peer.1"] ?: return false
        val good = runCatching { IdentityKey(id).publicKey.verifySignature(boxMsg(peer, box), sig) }.getOrDefault(false)
        if (good && store.d.boxSigned.add(peer)) store.changed()
        return good
    }
    fun boxSigned(peer: String) = peer in store.d.boxSigned
    fun peerIdentity(peer: String): ByteArray? = store.d.identities["$peer.1"]
    fun myIdentity(): ByteArray = IdentityKeyPair(store.d.identity).publicKey.serialize()

    /** Повертає (тип, байти). Якщо сесії ще немає — будує її з набору ключів співрозмовника. */
    fun encrypt(peer: String, plain: ByteArray, bundle: Bundle?): Pair<Int, ByteArray> {
        val a = addr(peer)
        pending(peer)?.let { throw UntrustedIdentityException(peer, IdentityKey(it)) }   // тут, а не лише до виклику: ключ міг змінитися щойно
        if (!hasSession(peer)) {
            val b = bundle ?: throw NoSessionException(L("Немає ключів співрозмовника"))
            if (!see(peer, b.identity)) throw UntrustedIdentityException(peer, IdentityKey(b.identity))
            SessionBuilder(store, a).process(b.toPreKeyBundle())
            stale -= peer
        }
        val m = SessionCipher(store, a).encrypt(plain)
        return m.type to m.serialize()
    }

    fun decrypt(peer: String, type: Int, bytes: ByteArray): ByteArray {
        val c = SessionCipher(store, addr(peer))
        if (type != CiphertextMessage.PREKEY_TYPE) return c.decrypt(SignalMessage(bytes))
        val m = PreKeySignalMessage(bytes)
        // незнайомий ключ від знайомої людини: не розшифровуємо й не приймаємо, доки людина не вирішить
        if (peerIdentity(peer)?.contentEquals(m.identityKey.serialize()) == false && !see(peer, m.identityKey.serialize())) throw UntrustedIdentityException(peer, m.identityKey)
        return c.decrypt(m)
    }

    /** Номер безпеки Signal (60 цифр) — однаковий на обох телефонах. Коли ключ змінився — для нового, саме його й звіряють. */
    fun safetyNumber(me: String, peer: String): String? {
        val pid = pending(peer) ?: peerIdentity(peer) ?: return null
        return NumericFingerprintGenerator(5200).createFor(1, me.toByteArray(), IdentityKey(myIdentity()), peer.toByteArray(), IdentityKey(pid))
            .displayableFingerprint.displayText
    }
}
