package ua.dvoie.chat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Онлайн» пишемо лише тоді, коли є кому дивитись, — і той, хто дивиться, завжди бачить правду. */
class BeatTest {
    /** Спільний сервер і телефони: відкрити, згорнути, ідуть секунди. Годинник у кожного свій ([skew]). */
    private class World {
        class Doc(var online: Boolean = false, var mark: Long = 0)
        inner class Phone(val id: String, val skew: Long = 0, val old: Boolean = false) {
            val beat = Beat { t + skew }; var open = false; var writes = 0; var ticks = 0
            fun write(on: Boolean) { val d = docs.getValue(id); d.online = on; d.mark = wall + skew; writes++; phones.filter { it !== this && it.open }.forEach { it.hear(this) } }
            fun hear(p: Phone) { val d = docs.getValue(p.id); beat.heard(p.id, d.online, d.mark); if (!old) step() }
            fun start() { open = true; ticks = 0; beat.opened(); if (old) write(true) else step(); phones.filter { it !== this }.forEach { hear(it) } }
            fun stop() { open = false; write(false); beat.forget() }
            fun crash() { open = false; beat.forget() }
            fun step() { if (open && beat.due(phones.filter { it !== this }.map { it.id }.toSet())) write(true) }
            fun tick() { if (!open) return; if (old) { if (++ticks % 12 == 0) write(true) } else step() }
            /** Чи побачив би [who], відкривши чат саме зараз (Repo.listenPeer: свіжі 150 с). */
            fun sees(who: Phone) = docs.getValue(who.id).let { it.online && wall + skew - it.mark < 150_000 }
        }
        var t = 1_000_000L; val wall get() = 1_800_000_000_000L + t
        val phones = mutableListOf<Phone>(); val docs = HashMap<String, Doc>()
        fun phone(id: String, skew: Long = 0, old: Boolean = false) = Phone(id, skew, old).also { phones += it; docs[id] = Doc() }
        fun run(minutes: Int, each: () -> Unit = {}) = repeat(minutes * 6) { t += 10_000; phones.toList().forEach { it.tick() }; each() }
    }

    @Test fun aloneIsQuiet() {
        val w = World(); val a = w.phone("a"); w.phone("b")
        a.start(); w.run(60)
        assertTrue("за годину наодинці: ${a.writes}", a.writes <= 5)   // раніше — 31
        a.stop(); assertFalse(w.docs.getValue("a").online)
    }

    @Test fun bothAlwaysSeeEachOther() {
        for (skew in listOf(0L, 40_000L, -40_000L)) for (oldPeer in listOf(false, true)) {
            val w = World(); val a = w.phone("a"); val b = w.phone("b", skew / 2, oldPeer)
            a.start(); w.run(47); assertFalse(b.open)
            b.start()
            assertTrue("щойно відкрив — видно одразу (різниця $skew, стара $oldPeer)", b.sees(a))
            w.run(60) { if (skew == 0L) { assertTrue(b.sees(a)); assertTrue(a.sees(b)) } }
            assertTrue("без пінг-понгу: ${a.writes}", a.writes <= 4 + 31 + 1)
            b.stop(); val was = a.writes; w.run(30)
            assertTrue("пішов — знову тихо: ${a.writes - was}", a.writes - was <= 3)
        }
    }

    @Test fun quickReopen() {   // згорнув і повернувся, поки моя позначка ще не стара
        val w = World(); val a = w.phone("a"); val b = w.phone("b")
        a.start(); b.start()
        repeat(40) { i -> b.stop(); w.run(1); b.start(); w.run(1 + i % 3) { assertTrue("$i", b.sees(a)) } }
    }

    @Test fun crashedPeerDoesNotKeepUsWriting() {
        val w = World(); val a = w.phone("a"); val b = w.phone("b")
        a.start(); b.start(); w.run(10); b.crash()
        w.run(6); val was = a.writes; w.run(60)
        assertTrue("той, хто впав: ${a.writes - was}", a.writes - was <= 5)
        a.stop(); val reopened = a.writes; a.start(); w.run(60)   // «онлайн» від нього так і лежить на сервері
        assertTrue("після повернення: ${a.writes - reopened}", a.writes - reopened <= 9)
    }

    @Test fun unknownMeansAsBefore() {
        var t = 0L; val b = Beat { t }
        b.opened(); assertTrue("щойно відкрили — завжди", b.due(emptySet())); fun hour(watch: Set<String>?) = (1..360).count { t += 10_000; b.due(watch) }
        assertEquals("під примусом чи без слухачів", 30, hour(null))
        assertEquals("ще не чули про людину", 30, hour(setOf("x")))
        b.heard("x", false, 0); assertEquals(4, hour(setOf("x")))
        b.lost("x"); assertEquals("слухач обірвався", 30, hour(emptySet()))
        b.heard("x", false, 0); b.forget(); assertEquals(30, hour(setOf("x")))
    }

    /** Те саме з Cloudflare: [can] — уміє туди дістатись, [up] — зараз з'єднаний. Застосунок сам повторює Repo.beatNow. */
    private class Sky {
        inner class Phone(val id: String, val can: Boolean = true, var up: Boolean = can) {
            val beat = Beat { t }; var open = false; var writes = 0; var online = false; var mark = 0L
            private fun others() = phones.filter { it !== this }
            fun on(p: Phone) = open && p.open && up && p.up
            fun write(on: Boolean) { online = on; mark = t; writes++; others().filter { it.open }.forEach { it.beat.heard(id, on, mark); it.step() } }
            fun start() { open = true; beat.opened(); step(); others().forEach { beat.heard(it.id, it.online, it.mark) }; step() }
            fun stop() { open = false; if (online) write(false); beat.forget() }
            fun step() { if (open && beat.due(others().map { it.id }.toSet(), if (up) Beat.Hub({ u -> on(phone(u)) }) { phone(it).can } else null, loud = can && !up && others().any { it.can })) write(true) }
            fun drop() { up = false; beat.opened(); step() }
            fun sees(p: Phone) = on(p) || p.online && t - p.mark < 150_000
        }
        var t = 1_000_000L; val phones = mutableListOf<Phone>(); fun phone(id: String) = phones.first { it.id == id }
        fun add(id: String, can: Boolean = true, up: Boolean = can) = Phone(id, can, up).also { phones += it }
        fun run(minutes: Int, each: () -> Unit = {}) = repeat(minutes * 6) { t += 10_000; phones.toList().forEach { it.step() }; each() }
    }

    @Test fun cloudAlmostNoWrites() {
        val w = Sky(); val a = w.add("a"); val b = w.add("b"); a.start(); b.start()
        w.run(120) { assertTrue(a.sees(b)); assertTrue(b.sees(a)) }; assertTrue("за дві години: ${a.writes}", a.writes <= 5)   // без Cloudflare — 61
        val was = a.writes; repeat(20) { a.stop(); w.run(1); a.start(); w.run(1); assertTrue(b.sees(a)) }
        assertTrue("двадцять разів відкрили за 40 хв: ${a.writes - was}", a.writes - was <= 5)   // без Cloudflare — 40
    }

    @Test fun cloudWithSomeoneWhoCannotReachIt() {
        for (blocked in listOf(false, true)) {   // стара версія чи закрита адреса; або вміє, але саме зараз не з'єднується
            val w = Sky(); val a = w.add("a"); val c = w.add("c", can = blocked, up = false); w.add("d")
            a.start(); w.run(10); c.start(); w.run(60) { assertTrue("вона його ($blocked)", a.sees(c)); assertTrue("він її ($blocked)", c.sees(a)) }
            c.stop(); w.run(6); val was = a.writes; w.run(60); assertTrue("пішов — знову тихо: ${a.writes - was}", a.writes - was <= 4)
        }
    }

    @Test fun cloudLostInTheMiddle() {
        val w = Sky(); val a = w.add("a"); val b = w.add("b"); a.start(); b.start(); w.run(25)
        a.drop(); w.run(1); w.run(60) { assertTrue(a.sees(b)); assertTrue(b.sees(a)) }
        a.up = true; w.run(10); val was = a.writes + b.writes; w.run(60) { assertTrue(a.sees(b)); assertTrue(b.sees(a)) }; assertTrue("${a.writes + b.writes - was}", a.writes + b.writes - was <= 5)
    }
}
