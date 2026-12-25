package ua.dvoie.chat.data

import kotlinx.coroutines.launch
import ua.dvoie.chat.L
import ua.dvoie.chat.crypto.Crypto
import ua.dvoie.chat.signal.Sig

/** Ключ безпеки людини змінився, і ми ще не підтвердили новий: шифрувати нічим. */
class KeyChanged(val peer: String) : java.io.IOException("peer key changed")

/**
 * Довіра до ключів співрозмовників. Ключі роздає сервер, тож сервер — теж можливий нападник:
 * - перший ключ особи запам'ятовуємо; інший не приймаємо, доки людина не підтвердить (доти не надсилаємо й не показуємо нового);
 * - ключ X25519 (дзвінки, геопозиція, нотатки) має бути підписаний ключем особи — тоді код безпеки охоплює і його.
 */
object Trust {
    fun blocked(uid: String): Boolean = uid.isNotEmpty() && Sig.pending(uid) != null
    suspend fun blockedChat(chatId: String): Boolean = Repo.dao.chat(chatId)?.let { !it.isGroup && blocked(it.peerUid) } == true

    /** Що робити з ключем X25519 із профілю. Чиста функція — перевіряється юніт-тестом. */
    enum class Box { USE, KEEP, REJECT }
    internal fun decide(offered: String, known: String?, blocked: Boolean, hasSig: Boolean, sigGood: Boolean, wasSigned: Boolean): Box = when {
        offered.isEmpty() -> Box.KEEP
        blocked -> Box.REJECT
        hasSig -> if (sigGood) Box.USE else Box.REJECT
        wasSigned -> Box.REJECT                                      // підпис був і зник — так виглядає підміна
        known.isNullOrEmpty() || known == offered -> Box.USE         // стара версія: перший ключ запам'ятовуємо
        else -> Box.REJECT
    }

    /** Звірити ключі з профілю. Повертає ключ X25519, яким можна користуватись ([known], якщо нового приймати не можна), і чи все гаразд. */
    fun check(p: Repo.Profile, known: String?): Pair<String?, Boolean> {
        // сховище ключів ще не відкрилось — звіряти нічим; це не «ключ змінився» (інакше тривога в кожному чаті й знято «перевірено»)
        if (!Sig.ready) { runCatching { Sig.init(Repo.app) }; if (!Sig.ready) return known to true }
        val id = p.identity()
        if (id != null && Sig.isRetired(p.uid, id)) return known to true   // запізнілий старий профіль: нічого з нього не беремо
        val same = id?.let { Sig.see(p.uid, it) } ?: true
        val good = p.keySig != null && runCatching { Sig.checkBox(p.uid, Crypto.b64d(p.key), Crypto.b64d(p.keySig)) }.getOrDefault(false)
        return when (decide(p.key, known, blocked(p.uid), p.keySig != null, good, Sig.boxSigned(p.uid))) {
            Box.USE -> p.key to same
            Box.KEEP -> known to same
            Box.REJECT -> known to false
        }
    }

    private val sp get() = Repo.app.getSharedPreferences("trust", android.content.Context.MODE_PRIVATE)

    @Synchronized private fun fresh(chatId: String, uid: String, id: ByteArray): Boolean {
        val mark = Crypto.b64e(id)
        if (sp.getString("$chatId|$uid", null) == mark) return false
        sp.edit().putString("$chatId|$uid", mark).apply()
        return true
    }

    // Групове повідомлення, яке через непідтверджений ключ не отримала саме ця людина: решті воно пішло, їй — після підтвердження
    fun owe(docId: String, uid: String) = synchronized(this) {
        sp.edit().putStringSet("owe|$uid", sp.getStringSet("owe|$uid", null).orEmpty() + docId).apply()
    }
    internal suspend fun payOff(uid: String) {
        val ids = sp.getStringSet("owe|$uid", null)?.toSet() ?: return
        val d = Repo.dao
        for (id in ids) {
            val m = d.msg(id); if (d !== Repo.dao) return   // базу перемкнули кодом: «повідомлення немає» — неправда, борг лишається
            synchronized(this) {   // спершу знімаємо: якщо знову не вийде, розсилка поверне борг сама
                val left = sp.getStringSet("owe|$uid", null).orEmpty() - id
                sp.edit().apply { if (left.isEmpty()) remove("owe|$uid") else putStringSet("owe|$uid", left) }.commit()
            }
            if (m != null && !m.deleted && (!runCatching { Repo.redeliver(m, uid) }.getOrDefault(false) || d !== Repo.dao)) owe(id, uid)
        }
    }
    fun owesFor(docId: String) = sp.all.any { (k, v) -> k.startsWith("owe|") && (v as? Set<*>)?.contains(docId) == true }
    /** Усі, кому щось винні й кого вже підтверджено (повторюємо й після перезапуску, якщо мережа підвела). */
    // «порожній» застосунок (код під примусом) має іншу базу: там цих повідомлень немає, борг чіпати не можна
    internal suspend fun payOffAll() = if (Repo.inDecoy) Unit else sp.all.keys.filter { it.startsWith("owe|") }.map { it.removePrefix("owe|") }.filter { !blocked(it) }.forEach { payOff(it) }

    /** Сказати про новий ключ — раз на кожен новий ключ і чат. */
    suspend fun alert(chatId: String, uid: String) {
        val id = Sig.pending(uid) ?: return
        if (Groups.isGroupId(chatId)) {
            if (Groups.membersOf(chatId).none { it.uid == uid }) {   // складу ще немає (щойно додали) — підтвердити можна лише в особистому чаті
                Repo.ensureChat(Repo.chatIdWith(uid), uid)?.let { alert(it.chatId, uid) }
            } else if (fresh(chatId, uid, id)) Groups.onKeyChanged(chatId, uid)
            return
        }
        if (Repo.dao.chat(chatId) == null || !fresh(chatId, uid, id)) return
        Repo.dao.editChat(chatId) { it.copy(keyChanged = true, verified = false) }
        Repo.dao.insert(Msg(Repo.uuid(), chatId, false, "sys",
            L("Ключ безпеки змінився. Доки ви не підтвердите новий, повідомлення не надсилаються й нові не показуються."),
            System.currentTimeMillis(), 1))
        if (!(Repo.foreground && Repo.activeChat == chatId)) runCatching { ua.dvoie.chat.push.Notifier.showChat(Repo.app, chatId) }
    }

    /** Людина підтвердила ключ [shown] (той, що був на екрані). Те, що чекало, — надсилаємо й забираємо. */
    suspend fun accept(uid: String, shown: ByteArray?): Boolean {
        // свіжий профіль — із сервера, не з кешу: немає зв'язку — підтвердимо пізніше
        val p = runCatching { Repo.fetchProfile(uid, server = true) }.getOrNull() ?: return false
        if (shown != null && (p.identity()?.contentEquals(shown) != true || !Sig.accept(uid, shown))) {   // поки дивились, ключ змінився ще раз
            val was = blocked(uid); check(p, null)
            if (was && !blocked(uid)) Repo.afterTrust()   // на сервері знову відомий ключ — те, що чекало, може йти
            return false
        }
        if (blocked(uid)) return false
        val chatId = Repo.chatIdWith(uid)
        val (box, good) = check(p, null)
        // особу підтверджено — листування йде; ключ дзвінків без правильного підпису не приймаємо, попередження лишається
        Repo.dao.editChat(chatId) { it.copy(keyChanged = !good, verified = false, peerKey = box ?: it.peerKey) }
        Shared.forgetKey(uid)
        ua.dvoie.chat.data.mesh.Mesh.onPeerReinstalled(chatId)
        // склад спільних груп — перед повідомленнями з них; екран цього не чекає. Раніше тут лише записувався борг, і до наступного запуску людина бачила «Групу» без складу
        runCatching { Groups.resendState(uid) }.onFailure { Repo.logError("group-state", it) }
        Repo.scope.launch { withFallback(Unit) { kotlinx.coroutines.withTimeoutOrNull(8_000) { Groups.payStateNow() } }; Repo.afterTrust() }
        return good
    }

    /**
     * Картинка за адресою від іншої людини (GIF, стікер, фото профілю): лише KLIPY, наше сховище й фото Google. Інакше досить
     * прислати «GIF» зі свого сервера — і видно IP-адресу та мить, коли його відкрили.
     */
    fun safeImage(url: String?, bucket: String): String? = url?.takeIf {
        runCatching {
            val u = java.net.URI(it)
            val h = u.host?.lowercase() ?: return@runCatching false
            u.scheme == "https" && u.rawUserInfo == null && u.port == -1 && (
                // googleusercontent — лише сервери фото: інші піддомени роздають і чужим машинам у Google Cloud
                h.matches(PHOTOS) || listOf("klipy.com", "klipy.co").any { d -> h == d || h.endsWith(".$d") } ||
                    h == "dvoie-chat-1611.web.app" || (h == "firebasestorage.googleapis.com" && u.rawPath.startsWith("/v0/b/$bucket/o/")))
        }.getOrDefault(false)
    }
    private val PHOTOS = Regex("lh[3-6]\\.googleusercontent\\.com")
    /** Для завантажувача картинок: адреси, збережені старими версіями чи відновлені з копії, теж перевіряємо. */
    fun mayLoad(data: Any): Boolean = data.toString().let { !it.startsWith("http", true) || ua.dvoie.chat.DvoieApp.emu || TILES.any { t -> it.startsWith(t) } || safeImage(it, Repo.bucket) != null }
    private val TILES = listOf("https://api.maptiler.com/", "https://tile.openstreetmap.org/")   // клаптики мапи: адресу складає сам застосунок
}
