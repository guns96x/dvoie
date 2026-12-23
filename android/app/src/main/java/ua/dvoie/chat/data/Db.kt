package ua.dvoie.chat.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Повідомлення зберігаються лише тут, на телефоні. */
// (chatId, ts): стрічка чату й «останнє повідомлення» в списку чатів — без сортування всього чату (окремий індекс chatId зайвий)
@Entity(tableName = "messages", indices = [Index(value = ["chatId", "ts"]), Index("ts"), Index(value = ["chatId", "seen", "fromMe", "deleted"])])
data class Msg(
    @PrimaryKey val id: String,
    val chatId: String,
    val fromMe: Boolean,
    val type: String,               // text | image | video | voice | file
    val text: String? = null,
    val ts: Long,
    val status: Int = 0,            // -1 помилка, 0 надсилається, 1 надіслано, 3 прочитано
    val replyTo: String? = null,
    val localPath: String? = null,
    val mime: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val fileName: String? = null,
    val fileSize: Long = 0,
    val thumb: String? = null,
    val remotePath: String? = null,
    val mediaKey: String? = null,
    val dl: Int = 0,                // 0 є локально, 1 чекає, 2 завантажується, 3 помилка
    val reactionMine: String? = null,
    val reactionPeer: String? = null,
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val seen: Boolean = false,
    val waveform: String? = null,   // хвиля голосового: 48 значень 0..35
    @ColumnInfo(defaultValue = "0") val played: Boolean = false,
    @ColumnInfo(defaultValue = "0") val readAt: Long = 0,   // коли співрозмовник прочитав моє повідомлення
    val preview: String? = null,   // картка посилання (JSON)
    @ColumnInfo(defaultValue = "0") val sendAt: Long = 0,   // відкладене: час відправки; -1 = коли співрозмовник буде в мережі
    @ColumnInfo(defaultValue = "0") val silent: Boolean = false,
    /** Капсула часу: >0 — запечатана до цього моменту; <0 — уже відкрилась (−час, коли запечатали); 0 — звичайне повідомлення. */
    @ColumnInfo(defaultValue = "0") val openAt: Long = 0,
    /** Розшифровка голосового в текст (лише на цьому телефоні, не надсилається). */
    val transcript: String? = null,
    /** Переклад від колишнього помічника ШІ (до 2.20). Не показується; колонку лишено, щоб не міняти схему. */
    val translation: String? = null,
    /** «Терміново»: у співрозмовника пробиває тихий режим і беззвучний чат. */
    @ColumnInfo(defaultValue = "0") val urgent: Boolean = false,
    /** Печатки на повідомленні (хеш картинки в files/seals): моя й співрозмовника. */
    val sealMine: String? = null,
    val sealPeer: String? = null,
    /** Група: uid автора вхідного повідомлення (у 1:1 і для моїх — null). */
    val sender: String? = null,
    /** Група: реакції інших учасників, JSON {uid: емодзі}. */
    val rx: String? = null,
    /**
     * Одноразове: вміст закритий, відкривається один раз; після перегляду стирається в обох
     * (у вхідного played = переглянуто, у вихідного played = співрозмовник переглянув).
     */
    @ColumnInfo(defaultValue = "0") val once: Boolean = false,
    /** Одноразове: за скільки секунд після відкриття зникне само (0 — коли закриють: вийдуть із чату, гортнуть, змахнуть). */
    @ColumnInfo(defaultValue = "0") val onceSec: Int = 0,
    /** Переслане з іншого чату (позначка «Переслано», без імені автора — його не передаємо). */
    @ColumnInfo(defaultValue = "0") val fwd: Boolean = false,
)

/** Особиста нотатка, список чи нагадування — лише на цьому телефоні ([data] — той самий JSON, що й у спільних, `Shared.Item`). */
@Entity(tableName = "notes")
data class Note(@PrimaryKey val id: String, val kind: String, val ts: Long, val data: String,
    /** Чия нотатка (uid): на одному телефоні можуть входити різні люди. Порожньо — ще зі старої версії ([MsgDao.adoptNotes]). */
    @ColumnInfo(defaultValue = "") val owner: String = "")

/**
 * Повідомлення групи від того, кого адмін ще не додав наскрізно: чекає на зміну складу (Groups.holdIfStranger). Конверта на сервері вже немає.
 * Тут же дві короткі черги, що мають пережити смерть процесу ([chatId] — не чат, а назва черги): [IN] — розшифроване, але ще не записане
 * (ключ Signal уже зсунуто, вдруге не розшифрувати); [OUT] — правка, реакція, видалення, які в себе вже зроблено, а співрозмовникові ще не пішли
 * ([sender] — чат). Знайдено «хаосом» 22.12.2026 (tools/e2e/chaos.sh).
 */
@Entity(tableName = "held")
data class Held(@PrimaryKey val id: String, val chatId: String, val sender: String, val ts: Long, val data: String) {
    companion object { const val IN = "#in"; const val OUT = "#out" }
}

@Entity(tableName = "chats")
data class Chat(
    @PrimaryKey val chatId: String,
    val peerUid: String,
    val peerName: String,
    val peerUsername: String,
    val peerPhoto: String?,
    val peerKey: String,
    val verified: Boolean = false,
    val keyChanged: Boolean = false,
    val draft: String? = null,
    /** 0 — особистий чат, 1 — група (docs/GROUPS.md). Для групи peerName — назва, peerUid/peerKey — порожні. */
    @ColumnInfo(defaultValue = "0") val kind: Int = 0,
    /** Група: перевірений склад (JSON, див. data/Groups.kt) — лише зі зашифрованих службових повідомлень. */
    val members: String? = null,
    /** Група: моя роль — owner | admin | member | left | removed. */
    val role: String? = null,
    /** Група: хто мене додав (uid). Якщо з ним немає особистого чату — показуємо «Вас додали до групи» з вибором. */
    val addedBy: String? = null,
    /** Група: «писати можуть лише адміни» — правило від адмінів (gmeta/gstate, поле ao). */
    @ColumnInfo(defaultValue = "0") val adminsOnly: Boolean = false,
) {
    val isGroup get() = kind == 1
}

data class ChatRow(
    @Embedded val chat: Chat,
    val lastText: String?,
    val lastType: String?,
    val lastTs: Long?,
    val lastFromMe: Boolean?,
    val lastStatus: Int?,
    val lastFile: String?,
    val lastOpenAt: Long?,
    val lastSender: String?,
    val unread: Int,
)

@Dao
interface MsgDao {
    // ---- особисті нотатки ----
    @Query("SELECT * FROM notes WHERE owner = :owner ORDER BY ts DESC") fun notesFlow(owner: String): Flow<List<Note>>
    @Query("SELECT * FROM notes WHERE owner = :owner") suspend fun notes(owner: String): List<Note>
    @Query("SELECT * FROM notes") suspend fun allNotes(): List<Note>
    @Query("UPDATE notes SET owner = :owner WHERE owner = ''") suspend fun adoptNotes(owner: String)
    @Query("DELETE FROM notes WHERE owner = :owner") suspend fun deleteNotesOf(owner: String)
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun note(id: String): Note?
    @androidx.room.Upsert suspend fun saveNote(n: Note)
    @Query("DELETE FROM notes WHERE id = :id") suspend fun deleteNote(id: String)

    // ---- утримані повідомлення груп ----
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun hold(h: Held): Long
    /** Без корутини: пишеться під замком Signal, до запису зсунутих ключів. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun journal(h: Held)
    @Query("SELECT * FROM held WHERE id = :id AND chatId = '#in'") suspend fun journaled(id: String): Held?
    @Query("SELECT DISTINCT sender FROM held WHERE chatId = '#out'") suspend fun outChats(): List<String>
    @Query("SELECT * FROM held WHERE chatId = '#out' AND sender = :chat ORDER BY rowid") suspend fun outOf(chat: String): List<Held>
    @Query("DELETE FROM held WHERE chatId = '#out' AND sender = :chat") suspend fun dropOut(chat: String)
    @Query("SELECT * FROM held WHERE chatId = :chatId ORDER BY ts, rowid") suspend fun held(chatId: String): List<Held>
    @Query("SELECT COUNT(*) FROM held WHERE chatId = :chatId") suspend fun heldCount(chatId: String): Int
    @Query("SELECT DISTINCT chatId FROM held WHERE chatId NOT LIKE '#%'") suspend fun heldChats(): List<String>
    @Query("DELETE FROM held WHERE id = :id") suspend fun dropHeld(id: String)
    @Query("DELETE FROM held") suspend fun clearHeld()
    @Query("DELETE FROM held WHERE ts < :before") suspend fun dropHeldBefore(before: Long)

    /** «Надгробок»: «видалити для обох» прийшло раніше за саме повідомлення (Repo.TOMB). */
    @Query("DELETE FROM messages WHERE id = :id AND type = 'tomb'") suspend fun dropTomb(id: String)

    @Query(
        """
        SELECT c.*, CASE WHEN m.once = 1 THEN NULL ELSE m.text END AS lastText,
               CASE WHEN m.once = 1 THEN 'once' ELSE m.type END AS lastType, m.ts AS lastTs, m.fromMe AS lastFromMe,
               m.status AS lastStatus, CASE WHEN m.once = 1 THEN NULL ELSE m.fileName END AS lastFile, m.openAt AS lastOpenAt, m.sender AS lastSender,
               (SELECT COUNT(*) FROM messages u WHERE u.chatId = c.chatId AND u.fromMe = 0
                    AND u.seen = 0 AND u.deleted = 0) AS unread
        FROM chats c
        LEFT JOIN messages m ON m.id = (SELECT id FROM messages WHERE chatId = c.chatId AND deleted = 0
                                        ORDER BY ts DESC LIMIT 1)
        ORDER BY COALESCE(m.ts, 0) DESC
        """
    )
    fun chatRows(): Flow<List<ChatRow>>

    @Query("SELECT * FROM chats WHERE chatId = :id")
    fun chatFlow(id: String): Flow<Chat?>

    @Query("SELECT * FROM chats WHERE chatId = :id")
    suspend fun chat(id: String): Chat?

    @Query("SELECT * FROM chats")
    suspend fun chats(): List<Chat>

    @Upsert
    suspend fun upsertChat(c: Chat)

    /** Заготовка чату: лише якщо його ще немає. Перевірити й записати двома кроками не можна — між ними інший потік міг записати справжній (22.12). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChat(c: Chat): Long

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND deleted = 0 ORDER BY ts DESC, id DESC")
    fun messages(chatId: String): Flow<List<Msg>>

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun msg(id: String): Msg?

    @Query("SELECT * FROM messages WHERE id = :id")
    fun msgFlow(id: String): Flow<Msg?>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: Msg): Long

    @Update
    suspend fun update(m: Msg)

    @Query("UPDATE messages SET status = :s WHERE id = :id")
    suspend fun setStatus(id: String, s: Int)

    @Query("UPDATE messages SET status = 3, readAt = :at WHERE chatId = :chatId AND fromMe = 1 AND status >= 1 AND status < 3 AND ts <= :upTo")
    suspend fun markPeerRead(chatId: String, upTo: Long, at: Long)

    @Query("UPDATE messages SET status = 2 WHERE chatId = :chatId AND fromMe = 1 AND status = 1 AND ts <= :upTo")
    suspend fun markPeerDelivered(chatId: String, upTo: Long)

    /** Найстаріше непрочитане вхідне — щоб відкрити чат саме на ньому. */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND fromMe = 0 AND seen = 0 AND deleted = 0 ORDER BY ts ASC LIMIT 1")
    suspend fun firstUnseen(chatId: String): Msg?

    @Query("UPDATE messages SET seen = 1 WHERE chatId = :chatId AND fromMe = 0 AND seen = 0")
    suspend fun markSeen(chatId: String)

    @Query("SELECT MAX(ts) FROM messages WHERE chatId = :chatId AND fromMe = 0")
    suspend fun lastIncomingTs(chatId: String): Long?

    @Query("SELECT MAX(ts) FROM messages WHERE chatId = :chatId AND deleted = 0")
    suspend fun lastTs(chatId: String): Long?

    /** «Спогади»: повідомлення однієї доби в минулому. */
    @Query("SELECT * FROM messages WHERE ts >= :from AND ts < :to AND deleted = 0 AND type IN ('image','text','voice','round','video') ORDER BY ts LIMIT 300")
    suspend fun memories(from: Long, to: Long): List<Msg>

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND fromMe = 0 AND seen = 0 AND deleted = 0 ORDER BY ts DESC LIMIT 7")
    suspend fun unseen(chatId: String): List<Msg>

    /** Непрочитані поза переліком [ids]. */
    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND fromMe = 0 AND seen = 0 AND deleted = 0 AND id NOT IN (:ids)")
    suspend fun unseenExcept(chatId: String, ids: List<String>): Int
    @Query("UPDATE messages SET seen = 1 WHERE chatId = :chatId AND fromMe = 0 AND seen = 0 AND ts <= :upTo")
    suspend fun markSeenUpTo(chatId: String, upTo: Long)

    /** Скільки всього непрочитаних (у сповіщенні показуємо лише останні 7). */
    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND fromMe = 0 AND seen = 0 AND deleted = 0")
    suspend fun unseenCount(chatId: String): Int

    @Query("SELECT * FROM messages WHERE dl IN (1, 2, 3) AND deleted = 0")
    suspend fun pendingDownloads(): List<Msg>

    @Query("SELECT * FROM messages WHERE fromMe = 1 AND status IN (-1, 0) AND deleted = 0 AND sendAt = 0")
    suspend fun unsent(): List<Msg>

    /** Відкладені повідомлення, які вже час надіслати. */
    @Query("SELECT * FROM messages WHERE fromMe = 1 AND status = 0 AND deleted = 0 AND sendAt > 0 AND sendAt <= :now ORDER BY ts")
    suspend fun dueScheduled(now: Long): List<Msg>

    /** Повідомлення «надіслати, коли буде в мережі». */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND fromMe = 1 AND status = 0 AND deleted = 0 AND sendAt = -1 ORDER BY ts")
    suspend fun whenOnline(chatId: String): List<Msg>

    /** Чати, де щось чекає, поки співрозмовник з'явиться в мережі. */
    @Query("SELECT DISTINCT chatId FROM messages WHERE fromMe = 1 AND status = 0 AND deleted = 0 AND sendAt = -1")
    suspend fun awaitingOnline(): List<String>

    /** Журнал дзвінків для вкладки «Дзвінки». */
    @Query("SELECT * FROM messages WHERE type = 'call' AND deleted = 0 ORDER BY ts DESC LIMIT 300")
    fun calls(): Flow<List<Msg>>

    @Query("UPDATE messages SET played = 1 WHERE id = :id")
    suspend fun markPlayed(id: String)

    /** «Непрослухані»: вхідні голосові, кружечки й відео, яких не відкривали (одноразові — ні: їх відкривають лише в чаті). */
    @Query("SELECT * FROM messages WHERE fromMe = 0 AND deleted = 0 AND once = 0 AND played = 0 AND (type IN ('voice','round') OR type = 'video' AND ts > :since) ORDER BY ts DESC LIMIT 500")
    fun unheard(since: Long): Flow<List<Msg>>
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND fromMe = 0 AND deleted = 0 AND once = 0 AND played = 0 AND (type IN ('voice','round') OR type = 'video' AND ts > :since) ORDER BY ts DESC LIMIT 500")
    fun unheardIn(chatId: String, since: Long): Flow<List<Msg>>
    @Query("SELECT * FROM messages WHERE fromMe = 0 AND deleted = 0 AND once = 0 AND played = 0 AND (type IN ('voice','round') OR type = 'video' AND ts > :since) ORDER BY ts DESC LIMIT 500")
    suspend fun unheardList(since: Long): List<Msg>

    /** Черговий шматок непрослуханого до миті [upTo] (усі чати — chatId = null). */
    @Query("SELECT * FROM messages WHERE (:chatId IS NULL OR chatId = :chatId) AND fromMe = 0 AND deleted = 0 AND once = 0 AND played = 0 AND ts <= :upTo AND (type IN ('voice','round') OR type = 'video' AND ts > :since) ORDER BY ts DESC LIMIT 500")
    suspend fun unheardPage(chatId: String?, since: Long, upTo: Long): List<Msg>
    @Query("UPDATE messages SET played = 1 WHERE id IN (:ids)") suspend fun markPlayedAll(ids: List<String>)

    @Query("SELECT * FROM messages WHERE id IN (:ids) AND deleted = 0 ORDER BY ts DESC")
    fun msgsFlow(ids: List<String>): Flow<List<Msg>>

    /** Наступне голосове після вказаного (для автовідтворення). */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = 'voice' AND deleted = 0 AND once = 0 AND ts > :after AND localPath IS NOT NULL AND dl = 0 ORDER BY ts ASC LIMIT 1")
    suspend fun nextVoice(chatId: String, after: Long): Msg?

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND deleted = 0 ORDER BY ts DESC, id DESC LIMIT :limit")
    suspend fun lastIn(chatId: String, limit: Int): List<Msg>

    /** Пошук по всіх чатах без одноразових (ним наскрізний сценарій перевіряє, що одноразове не знайти). */
    @Query("SELECT * FROM messages WHERE deleted = 0 AND once = 0 AND (text LIKE :q OR transcript LIKE :q OR fileName LIKE :q) ORDER BY ts DESC LIMIT :limit")
    suspend fun searchAll(q: String, limit: Int): List<Msg>

    /** Наступний кружечок після вказаного (автовідтворення підряд, як голосові). */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = 'round' AND deleted = 0 AND once = 0 AND ts > :after AND localPath IS NOT NULL AND dl = 0 ORDER BY ts ASC LIMIT 1")
    suspend fun nextRound(chatId: String, after: Long): Msg?

    /** Усі фото й відео чату (для гортання в переглядачі). Одноразові — ні: їх відкривають лише з бульбашки, один раз. */
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type IN ('image', 'video') AND deleted = 0 AND once = 0 AND localPath IS NOT NULL AND dl = 0 ORDER BY ts ASC")
    suspend fun mediaOf(chatId: String): List<Msg>

    /** «Очистити історію»: разом із вмістом (файли — [pathsOf], Repo.clearHistory). */
    @Query("UPDATE messages SET deleted = 1, text = NULL, localPath = NULL, thumb = NULL, waveform = NULL, preview = NULL, fileName = NULL, remotePath = NULL, mediaKey = NULL, transcript = NULL, translation = NULL WHERE chatId = :chatId")
    suspend fun clearChat(chatId: String)

    /** «Очистити для обох» від співрозмовника: лише те, що було на ту мить. Написане пізніше й моє ще не надіслане лишається — воно до нього дійде. */
    @Query("SELECT id FROM messages WHERE chatId = :chatId AND ts <= :upTo AND NOT (fromMe = 1 AND status < 1)") suspend fun idsUpTo(chatId: String, upTo: Long): List<String>
    @Query("SELECT MAX(ts) FROM messages WHERE chatId = :chatId") suspend fun newestTs(chatId: String): Long?

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    // Автовидалення не чіпає того, що ще не пішло (відкладене, «коли буде в мережі», офлайн, «!»), і запечатаних капсул:
    // інакше повідомлення зникало, а співрозмовник його так і не отримував (рев'ю 22.12.2026).
    /** Файли повідомлень, що мають зникнути (автовидалення). */
    @Query("SELECT localPath FROM messages WHERE chatId = :chatId AND ts < :before AND deleted = 0 AND localPath IS NOT NULL AND openAt <= 0 AND NOT (fromMe = 1 AND status IN (-1, 0))")
    suspend fun expiringPaths(chatId: String, before: Long): List<String>

    /** Автовидалення: вміст стираємо, а «надгробок» з id лишаємо — щоб повторна доставка не повернула повідомлення. */
    @Query("UPDATE messages SET deleted = 1, text = NULL, localPath = NULL, thumb = NULL, waveform = NULL, preview = NULL, fileName = NULL, remotePath = NULL, mediaKey = NULL, transcript = NULL, translation = NULL WHERE chatId = :chatId AND ts < :before AND deleted = 0 AND openAt <= 0 AND NOT (fromMe = 1 AND status IN (-1, 0))")
    suspend fun expire(chatId: String, before: Long): Int

    // ---- точкові зміни: запис цілого рядка, прочитаного раніше, повертав назад чужу правку, видалення чи шлях до файлу ----
    /** Стерти повідомлення: вміст геть, id лишається. */
    @Query("UPDATE messages SET deleted = 1, text = NULL, localPath = NULL, thumb = NULL, waveform = NULL, preview = NULL, fileName = NULL, remotePath = NULL, mediaKey = NULL, transcript = NULL, translation = NULL WHERE id = :id") suspend fun forget(id: String)
    @Query("SELECT localPath FROM messages WHERE chatId = :chatId AND localPath IS NOT NULL") suspend fun pathsOf(chatId: String): List<String>
    @Query("SELECT id FROM messages WHERE deleted = 0") suspend fun liveIds(): List<String>
    @Query("SELECT localPath FROM messages WHERE deleted = 0 AND localPath IS NOT NULL") suspend fun livePaths(): List<String>
    @Query("UPDATE messages SET text = :text, edited = 1 WHERE id = :id AND deleted = 0") suspend fun setText(id: String, text: String)
    @Query("UPDATE messages SET reactionMine = :e WHERE id = :id AND deleted = 0") suspend fun setReactionMine(id: String, e: String?)
    @Query("UPDATE messages SET reactionPeer = :e WHERE id = :id AND deleted = 0") suspend fun setReactionPeer(id: String, e: String?)
    @Query("UPDATE messages SET rx = :rx WHERE id = :id AND deleted = 0") suspend fun setRx(id: String, rx: String?)
    @Query("UPDATE messages SET sealMine = :h WHERE id = :id AND deleted = 0") suspend fun setSealMine(id: String, h: String?)
    @Query("UPDATE messages SET sealPeer = :h WHERE id = :id AND deleted = 0") suspend fun setSealPeer(id: String, h: String?)
    @Query("UPDATE messages SET dl = :dl WHERE id = :id AND deleted = 0") suspend fun setDl(id: String, dl: Int)
    /** Файл завантажено чи відновлено; 0 — повідомлення тим часом видалили, файл не потрібен. */
    @Query("UPDATE messages SET localPath = :path, dl = 0 WHERE id = :id AND deleted = 0") suspend fun setLocal(id: String, path: String): Int
    /** Файл вивантажено; 0 — повідомлення тим часом видалили. */
    @Query("UPDATE messages SET remotePath = :path, mediaKey = :key WHERE id = :id AND deleted = 0") suspend fun setRemote(id: String, path: String, key: String): Int
    /** Відео стиснуто; 0 — повідомлення тим часом видалили. */
    @Query("UPDATE messages SET localPath = :path, mime = :mime, fileSize = :size, width = :w, height = :h WHERE id = :id AND deleted = 0")
    suspend fun setFile(id: String, path: String, mime: String, size: Long, w: Int, h: Int): Int
    @Query("UPDATE messages SET ts = :ts WHERE id = :id AND deleted = 0 AND status IN (-1, 0)") suspend fun setTs(id: String, ts: Long): Int
    /** Відкладене [was] → надсилаємо зараз. 0 — його скасували чи вже надіслали. */
    @Query("UPDATE messages SET ts = :ts, sendAt = 0 WHERE id = :id AND deleted = 0 AND status = 0 AND sendAt = :was") suspend fun release(id: String, ts: Long, was: Long): Int
    /** Скасувати відкладене; 0 — уже пішло. */
    @Query("UPDATE messages SET deleted = 1 WHERE id = :id AND deleted = 0 AND status <= 0") suspend fun cancelHeld(id: String): Int
    /** Одноразове переглянуто: вміст геть. */
    @Query("UPDATE messages SET text = NULL, localPath = NULL, thumb = NULL, waveform = NULL, preview = NULL, fileName = NULL, remotePath = NULL, mediaKey = NULL, transcript = NULL, translation = NULL, played = 1, dl = 0 WHERE id = :id") suspend fun wipeOnce(id: String)

    /** Для резервної копії: повідомлення сторінками (щоб не тримати всю історію в пам'яті). */
    @Query("SELECT * FROM messages WHERE deleted = 0 ORDER BY ts ASC LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<Msg>

    /** Те саме для копії, але «далі від останнього», а не зі зсувом: видалення посеред копіювання зсувало рядки, і повідомлення пропускались. */
    @Query("SELECT * FROM messages WHERE deleted = 0 AND (ts > :ts OR ts = :ts AND id > :id) ORDER BY ts, id LIMIT :limit")
    suspend fun pageAfter(ts: Long, id: String, limit: Int): List<Msg>

    @Query("SELECT COUNT(*) FROM messages WHERE deleted = 0")
    suspend fun countAll(): Int

    /** Капсули, час яких настав, але які ще не «доставлені» в кінець чату ([ua.dvoie.chat.ui.Capsules.release]). */
    @Query("SELECT * FROM messages WHERE openAt > 0 AND openAt <= :now AND deleted = 0")
    suspend fun dueCapsules(now: Long): List<Msg>

    /** Відкрилась: переносимо в кінець чату (ts = час відкриття), openAt = −(коли запечатали) — для підпису. */
    @Query("UPDATE messages SET ts = openAt, openAt = -ts, seen = CASE WHEN fromMe = 1 THEN 1 ELSE 0 END WHERE id = :id AND openAt > 0")
    suspend fun releaseCapsule(id: String)

    @Query("SELECT MIN(openAt) FROM messages WHERE openAt > :now AND deleted = 0")
    suspend fun nextCapsule(now: Long): Long?

    // лише одне поле: запис цілим стер би склад групи, що змінився тим часом
    @Query("UPDATE chats SET draft = :text WHERE chatId = :id")
    suspend fun setDraft(id: String, text: String?)

    @Query("UPDATE chats SET draft = NULL")
    suspend fun clearDrafts()

    @Query("DELETE FROM chats")
    suspend fun clearChats()

    @Query("DELETE FROM chats WHERE chatId = :id")
    suspend fun deleteChat(id: String)
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN waveform TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN played INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN readAt INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN preview TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN sendAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE messages ADD COLUMN silent INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN openAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE messages ADD COLUMN transcript TEXT")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN translation TEXT")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN urgent INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN sealMine TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN sealPeer TEXT")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN sender TEXT")
        db.execSQL("ALTER TABLE messages ADD COLUMN rx TEXT")
        db.execSQL("ALTER TABLE chats ADD COLUMN kind INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chats ADD COLUMN members TEXT")
        db.execSQL("ALTER TABLE chats ADD COLUMN role TEXT")
        db.execSQL("ALTER TABLE chats ADD COLUMN addedBy TEXT")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN once INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN fwd INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE chats ADD COLUMN adminsOnly INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE messages ADD COLUMN onceSec INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_chatId_ts` ON `messages` (`chatId`, `ts`)")
        db.execSQL("DROP INDEX IF EXISTS `index_messages_chatId`")
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `ts` INTEGER NOT NULL, `data` TEXT NOT NULL, PRIMARY KEY(`id`))")
    }
}

val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `held` (`id` TEXT NOT NULL, `chatId` TEXT NOT NULL, `sender` TEXT NOT NULL, `ts` INTEGER NOT NULL, `data` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("ALTER TABLE notes ADD COLUMN owner TEXT NOT NULL DEFAULT ''")
        // лічильник непрочитаних у списку чатів перебирав усі повідомлення кожного чату
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_chatId_seen_fromMe_deleted` ON `messages` (`chatId`, `seen`, `fromMe`, `deleted`)")
    }
}

/** Усі міграції по порядку (Repo.buildDb і тест міграцій MigrationTest). Нова версія бази → сюди ж. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
    MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)

// Схема кожної версії — у android/app/schemas (комітити!): за нею тест перевіряє, що міграція дає точно ту саму базу.
@Database(entities = [Msg::class, Chat::class, Note::class, Held::class], version = 16, exportSchema = true)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): MsgDao
}
