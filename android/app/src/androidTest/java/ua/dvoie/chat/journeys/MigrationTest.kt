package ua.dvoie.chat.journeys

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.ALL_MIGRATIONS
import ua.dvoie.chat.data.AppDb
import ua.dvoie.chat.data.Chat
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.data.MsgDao
import ua.dvoie.chat.data.mergeTemporaryChats

/**
 * Оновлення бази не губить листування (воно є лише на телефоні — найдорожча поломка).
 * Схеми версій — android/app/schemas (Room вивантажує їх при збірці; комітити). Схема 12 відтворена з 13 без `onceSec`.
 * Нова версія бази → додайте тут перевірку переходу з попередньої (як migrate12to13).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val db = "migration-test"
    // стовпчики без значення за замовчуванням — усі явно
    private val MSG = "INSERT INTO messages (id, chatId, fromMe, type, text, ts, status, width, height, durationMs, fileSize, dl, edited, deleted, seen) " +
        "VALUES ('m1', 'c1', %s, 'text', '%s', 1, 1, 0, 0, 0, 0, 0, 0, 0, 1)"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDb::class.java)

    /** Збій запису й повторне перенесення. Обидві бази існують лише в пам’яті цього тесту. */
    @Test fun temporaryMergeAfterFailure() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        fun emptyDb() = Room.inMemoryDatabaseBuilder(ctx, AppDb::class.java).build()
        val source = emptyDb()
        val target = emptyDb()
        try {
            val a = source.dao()
            val b = target.dao()
            a.upsertChat(Chat("c", "u", "Тест", "u", null, ""))
            val first = Msg("1", "c", false, "text", "Запис", 1L)
            a.insert(first)
            a.insert(first.copy(id = "2", ts = 2L))
            val failing = object : MsgDao by b {
                override suspend fun insert(m: Msg): Long {
                    if (m.id == "2") throw java.io.IOException("test")
                    return b.insert(m)
                }
            }
            assertTrue(runCatching { mergeTemporaryChats(a, failing) }.exceptionOrNull() is java.io.IOException)
            assertEquals(2, a.page(10, 0).size)
            assertEquals(1, b.page(10, 0).size)
            mergeTemporaryChats(a, b)
            assertEquals(listOf("1", "2"), b.page(10, 0).map { it.id })
        } finally {
            source.close()
            target.close()
        }
    }

    /** 12 → 13: повідомлення лишається, нове поле onceSec = 0, схема точно як у свіжої бази. */
    @Test fun migrate12to13() {
        helper.createDatabase(db, 12).use { d ->
            d.execSQL(MSG.format("0", "Привіт"))
        }
        helper.runMigrationsAndValidate(db, 13, true, *ALL_MIGRATIONS).use { d ->
            d.query("SELECT text, onceSec FROM messages WHERE id = 'm1'").use { c ->
                c.moveToFirst()
                assertEquals("Привіт", c.getString(0))
                assertEquals(0, c.getInt(1))
            }
        }
    }

    /** 13 → 14: складений індекс (chatId, ts) замість окремого chatId; дані на місці, схема як у свіжої бази. */
    @Test fun migrate13to14() {
        helper.createDatabase(db, 13).use { d ->
            d.execSQL(MSG.format("0", "Індекс"))
        }
        helper.runMigrationsAndValidate(db, 14, true, *ALL_MIGRATIONS).use { d ->
            d.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'messages'").use { c ->
                val names = buildList { while (c.moveToNext()) add(c.getString(0)) }
                assertTrue("є index_messages_chatId_ts: $names", "index_messages_chatId_ts" in names)
                assertTrue("немає старого index_messages_chatId: $names", "index_messages_chatId" !in names)
            }
            d.query("SELECT text FROM messages WHERE chatId = 'c1' ORDER BY ts DESC").use { c ->
                c.moveToFirst(); assertEquals("Індекс", c.getString(0))
            }
        }
    }

    /** 14 → 15: таблиця особистих нотаток; листування на місці. */
    @Test fun migrate14to15() {
        helper.createDatabase(db, 14).use { d -> d.execSQL(MSG.format("0", "Нотатки")) }
        helper.runMigrationsAndValidate(db, 15, true, *ALL_MIGRATIONS).use { d ->
            d.execSQL("INSERT INTO notes (id, kind, ts, data) VALUES ('n1', 'note', 1, '{}')")
            d.query("SELECT COUNT(*) FROM notes").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
            d.query("SELECT text FROM messages").use { c -> c.moveToFirst(); assertEquals("Нотатки", c.getString(0)) }
        }
    }

    /** 15 → 16: утримані повідомлення груп (Groups.holdIfStranger); листування й нотатки на місці. */
    @Test fun migrate15to16() {
        helper.createDatabase(db, 15).use { d ->
            d.execSQL(MSG.format("0", "Лишаюсь"))
            d.execSQL("INSERT INTO notes (id, kind, ts, data) VALUES ('n1', 'note', 1, '{}')")
        }
        helper.runMigrationsAndValidate(db, 16, true, *ALL_MIGRATIONS).use { d ->
            d.execSQL("INSERT INTO held (id, chatId, sender, ts, data) VALUES ('h1', 'g', 'u', 1, '{}')")
            d.query("SELECT owner FROM notes").use { c -> c.moveToFirst(); assertEquals("", c.getString(0)) }   // власника допише перший вхід (adoptNotes)
            d.query("SELECT (SELECT COUNT(*) FROM held), (SELECT COUNT(*) FROM notes), (SELECT text FROM messages)").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0)); assertEquals(1, c.getInt(1)); assertEquals("Лишаюсь", c.getString(2))
            }
        }
    }

    /** 16 → 17: стиснута копія, чітке на сервері, відбиток файла. */
    @Test fun migrate16to17() {
        helper.createDatabase(db, 16).use { d -> d.execSQL(MSG.format("1", "Лишаюсь")) }
        helper.runMigrationsAndValidate(db, 17, true, *ALL_MIGRATIONS).use { d ->
            d.query("SELECT text, lite, hq, fileHash FROM messages").use { c -> c.moveToFirst(); assertEquals("Лишаюсь", c.getString(0)); assertEquals(0, c.getInt(1)); assertTrue(c.isNull(2) && c.isNull(3)) }
        }
    }

    /** 17 → 18: своє ім'я для людини, лічильник змін у давньому. */
    @Test fun migrate17to18() {
        helper.createDatabase(db, 17).use { d -> d.execSQL(MSG.format("1", "Лишаюсь")) }
        helper.runMigrationsAndValidate(db, 18, true, *ALL_MIGRATIONS).use { d ->
            d.query("SELECT text FROM messages").use { c -> c.moveToFirst(); assertEquals("Лишаюсь", c.getString(0)) }
            d.query("SELECT alias FROM chats").use { c -> assertTrue(c.count == 0) }; d.query("SELECT chatId, floor, n FROM deep").use { c -> assertEquals(0, c.count) }
        }
    }

    /** Після всіх міграцій застосунок відкриває базу своїм кодом і читає повідомлення. */
    @Test fun appOpensMigratedDb() {
        helper.createDatabase(db, 12).use { d ->
            d.execSQL(MSG.format("1", "Як справи?"))
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(ctx, AppDb::class.java, db).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val m = runBlocking { room.dao().msg("m1") }
            assertNotNull(m); assertEquals("Як справи?", m!!.text)
        } finally { room.close() }
    }

    /** Стара відкрита база при першому запуску нової версії стає зашифрованою (SQLCipher) і читається тим самим кодом. */
    @Test fun encryptsOldDb() {
        val name = "migration-test-enc"
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.deleteDatabase(name)
        helper.createDatabase(name, 13).use { d -> d.execSQL(MSG.format("1", "Таємниця")) }
        val f = ctx.getDatabasePath(name)
        assertTrue("до: звичайна SQLite", ua.dvoie.chat.data.DbCrypt.isPlain(f))
        repeat(2) { round ->   // другий раз — уже зашифрована, відкривається без повторного перетворення
            val room = Room.databaseBuilder(ctx, AppDb::class.java, name)
                .openHelperFactory(ua.dvoie.chat.data.DbCrypt.factory(ctx, name)).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val m = runBlocking { room.dao().msg("m1") }
                assertNotNull("раунд $round", m); assertEquals("Таємниця", m!!.text)
            } finally { room.close() }
            assertTrue("після: файл зашифровано", !ua.dvoie.chat.data.DbCrypt.isPlain(f) && f.length() > 0)
            assertTrue("текст не видно у файлі", !String(f.readBytes(), Charsets.UTF_8).contains("Таємниця"))
        }
        ctx.deleteDatabase(name)
    }
}
