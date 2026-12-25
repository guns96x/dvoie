package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Черга звітів про збої: нічого не губиться, однакове не множиться, буденне завершення процесу — не збій. */
class ReportsTest {
    private val now = 1_800_000_000_000L
    private fun item(where: String = "chat", msg: String = "java.lang.IllegalStateException: index 5", t: Long = now, kind: String = Reports.ERR,
                     stack: String = "java.lang.X\n\tat ua.dvoie.chat.A.b(A.kt:10)") = Reports.Item(t, kind, where, msg, stack, "ram=1")

    @Test fun sameCrashIsCounted() {
        var l = emptyList<Reports.Item>()
        for (i in 1..5) l = Reports.merged(l, item(msg = "java.lang.IllegalStateException: index $i", t = now + i))
        assertEquals(1, l.size); assertEquals(5, l[0].n); assertEquals(now + 5, l[0].t)
        l = Reports.merged(l, item(where = "call")); assertEquals(2, l.size)
        l = Reports.merged(l, item(stack = "java.lang.X\n\tat ua.dvoie.chat.Other.c(O.kt:1)")); assertEquals("інше місце в коді — інший збій", 3, l.size)
    }

    @Test fun nothingIsLostWhileOffline() {
        var l = emptyList<Reports.Item>()
        for (i in 'a'..'t') l = Reports.merged(l, item(where = "w$i"))
        assertEquals(20, Reports.due(l, now).size)
        assertEquals("після перезапуску — те саме", l, Reports.fromJson(Reports.toJson(l)))
    }

    @Test fun repeatsAreToldRarely() {
        val told = item().copy(n = 3, told = 3, toldAt = now)
        assertTrue(Reports.due(listOf(told), now + 99 * 3600_000L).isEmpty())
        val more = told.copy(n = 4)
        assertTrue(Reports.due(listOf(more), now + 3600_000L).isEmpty())
        assertEquals(1, Reports.due(listOf(more), now + 7 * 3600_000L).size)
    }

    @Test fun listIsBounded() {
        var l = emptyList<Reports.Item>()
        for (i in 0 until 300) l = Reports.merged(l, item(where = "w" + ('a' + i % 26) + ('a' + i / 26), t = now + i))
        assertEquals(60, l.size); assertEquals(now + 299, l.last().t)
        l = Reports.merged(l, item(where = "later", t = now + 40L * 86_400_000L)); assertEquals("старше місяця — геть", 1, l.size)
    }

    @Test fun brokenFileIsNotFatal() { assertEquals(0, Reports.fromJson("{oops").size); assertEquals(0, Reports.fromJson("").size) }

    @Test fun ordinaryExitIsNotACrash() {
        assertNull(Reports.kindOf(10, 100)); assertNull("змахнули з «Останніх»", Reports.kindOf(1, 400)); assertNull("пам'ять звільнили у фоні", Reports.kindOf(3, 400))
        assertEquals(Reports.LOWMEM, Reports.kindOf(3, 100)); assertEquals(Reports.ANR, Reports.kindOf(6, 100)); assertEquals(Reports.NATIVE, Reports.kindOf(5, 400))
    }

    @Test fun mainThreadFromAnrTrace() {
        val s = Reports.mainThread("DALVIK THREADS (40):\n\"Signal Catcher\" daemon prio=10\n  at x.y(Z)\n\n\"main\" prio=5 tid=1 Blocked\n  | group=\"main\"\n  at ua.dvoie.chat.data.Repo.x(Repo.kt:7)\n  - waiting to lock <0x1> held by thread 12\n  at android.os.Looper.loop(Looper.java:1)\n\n\"other\" prio=5\n  at a.b(C)")
        assertEquals(4, s.lines().size); assertTrue(s, "Repo.kt:7" in s); assertFalse(s, "a.b" in s)
    }

    @Test fun crashLoopNeedsQuickCrashes() {
        assertTrue(Reports.quickCrash("1800000000000 4242 1 3")); assertFalse(Reports.quickCrash("1800000000000 4242 1 300"))
        assertFalse("запис старої версії", Reports.quickCrash("1800000000000")); assertFalse(Reports.quickCrash(null))
    }

    @Test fun peopleNeverSeeRawErrors() {
        assertEquals("net", kindOf("FirebaseFirestoreException UNAVAILABLE: Unable to resolve host firestore.googleapis.com"))
        assertEquals("net", kindOf("UnknownHostException null")); assertEquals("denied", kindOf("StorageException User does not have permission to access this object."))
        assertEquals("space", kindOf("ErrnoException write failed: ENOSPC (No space left on device)")); assertEquals("limit", kindOf("IOException HTTP 429"))
        assertEquals("gone", kindOf("StorageException Object does not exist at location.")); assertNull(kindOf("NullPointerException null"))
    }

    /** Вимкнули під час надсилання — решта черги лишається на телефоні. */
    @Test fun switchStopsTheQueue() = kotlinx.coroutines.runBlocking {
        var on = true; val left = ArrayDeque((1..10).toList()); val sent = ArrayList<Int>()
        assertNull(Outbox<Int>({ if (on) left.firstOrNull() else null }, { sent += it; on = false; 204 }, { left.remove(it) }).run())
        assertEquals(listOf(1), sent); assertEquals(9, left.size)
    }
    /** Новий збій посеред надсилання піде одразу, навіть якщо його власний виклик застав чергу зайнятою; помилка зупиняє, а не губить. */
    @Test fun lateOneIsNotForgotten() = kotlinx.coroutines.runBlocking {
        val left = ArrayDeque(listOf("a")); val sent = ArrayList<String>(); lateinit var box: Outbox<String>
        box = Outbox({ left.firstOrNull().also { if (it == null && "b" !in sent) { left += "b"; assertNull("зайнято", box.run()) } } }, { sent += it; 200 }, { left.remove(it) })
        assertNull(box.run()); assertEquals(listOf("a", "b"), sent)
        val bad = Outbox<String>({ "x" }, { 503 }, { throw AssertionError("не дійшло, а позначено") }); assertEquals(503, bad.run()); assertEquals(503, bad.run())
    }
}
