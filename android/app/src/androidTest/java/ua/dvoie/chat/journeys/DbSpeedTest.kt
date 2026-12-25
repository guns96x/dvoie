package ua.dvoie.chat.journeys

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.ALL_MIGRATIONS
import ua.dvoie.chat.data.AppDb
import ua.dvoie.chat.data.DbCrypt
import ua.dvoie.chat.data.Msg

/** Скільки коштують запити на великій історії (30 тисяч повідомлень, зашифрована база). Лише вручну: -e speed 1; числа — у logcat, мітка DBSPEED. */
@RunWith(AndroidJUnit4::class)
class DbSpeedTest {
    @Test fun bigHistory() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("speed") != null)
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext; val name = "speed.db"; ctx.deleteDatabase(name)
        val db = Room.databaseBuilder(ctx, AppDb::class.java, name).openHelperFactory(DbCrypt.factory(ctx, name)).addMigrations(*ALL_MIGRATIONS).build(); val d = db.dao()
        fun say(s: String) = android.util.Log.i("DBSPEED", s)
        try { runBlocking {
            val thumb = "x".repeat(4000); val now = System.currentTimeMillis()
            db.openHelper.writableDatabase.run { beginTransaction(); try {
                for (i in 0 until 30_000) { val media = i % 5 == 0
                    execSQL("INSERT INTO messages (id,chatId,fromMe,type,text,ts,status,width,height,durationMs,fileSize,dl,edited,deleted,seen,thumb) VALUES (?,?,?,?,?,?,?,0,0,0,0,0,0,0,1,?)",
                        arrayOf<Any?>("m%05d".format(i), "c${if (i % 3 == 0) 0 else i % 20}", i % 2, if (media) "image" else "text", "Повідомлення номер $i, звичайної довжини, щоб було схоже", now - (30_000 - i) * 60_000L, 3, if (media) thumb else null)) }
                setTransactionSuccessful() } finally { endTransaction() } }
            suspend fun t(what: String, n: Int = 7, f: suspend () -> Any?) { f(); val l = List(n) { val s = System.nanoTime(); f(); (System.nanoTime() - s) / 1e6 }.sorted(); say("%-26s %.1f мс".format(what, l[n / 2])) }
            suspend fun all(tag: String) { say("== $tag")
                t("ненадіслані") { d.unsent() }; t("чекають завантаження") { d.wanted() }; t("винні чітке") { d.owedClear() }; t("чекають чіткого") { d.waitingClear() }
                t("відкладені") { d.dueScheduled(now) }; t("коли в мережі") { d.awaitingOnline() }; t("капсули") { d.dueCapsules(now) }; t("наступна капсула") { d.nextCapsule(now) }; t("непрослухане") { d.unheardList(now - 86_400_000L) }
                t("дзвінки") { d.calls().first() }; t("увесь чат (10 тис.)") { d.messages("c0").first().size }; t("перші 400 чату") { d.lastIn("c0", 400).size }; t("останні 50") { d.lastIn("c0", 50) }; t("фото чату") { d.mediaOf("c0").size }
                t("список чатів") { d.chats() }; t("запис одного") { d.setStatus("m00300", 3) } }
            all("з покажчиками"); val idx = ArrayList<String>(); db.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'messages' AND name LIKE 'index_%'").use { c -> while (c.moveToNext()) idx += c.getString(0) }
            for (n in idx.filter { it.endsWith("_deleted") && "fromMe_status" in it || it.endsWith("_dl") || it.endsWith("_openAt") || it.endsWith("type_ts") || it.endsWith("_lite") }) db.openHelper.writableDatabase.execSQL("DROP INDEX `$n`")
            all("без них"); assertTrue(d.unsent().isEmpty())
        } } finally { db.close(); ctx.deleteDatabase(name) }
    }
}
