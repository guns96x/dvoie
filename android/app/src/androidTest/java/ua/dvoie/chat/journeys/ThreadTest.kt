package ua.dvoie.chat.journeys

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Repo
import java.util.concurrent.ConcurrentHashMap

private val old get() = InstrumentationRegistry.getArguments().getString("rule") == "v1"

/** У якому потоці йде відкладена робота екрана. На телефоні — завжди головний; у тестах зі старим правилом — чий завгодно (30.12.2026). */
@RunWith(AndroidJUnit4::class)
class ThreadTest {
    @get:Rule val rule = if (old) androidx.compose.ui.test.junit4.createComposeRule() else androidx.compose.ui.test.junit4.v2.createComposeRule()   // guard:test-thread -e rule v1 — показати, що було

    @Test fun effectsStayOnMain() {
        val seen = ConcurrentHashMap<String, String>(); val n = mutableIntStateOf(0); fun note(k: String) { val t = Thread.currentThread(); if (t !== android.os.Looper.getMainLooper().thread) seen[k] = t.name }
        rule.setContent {
            val ls = rememberLazyListState()
            LazyColumn(Modifier.height(300.dp), ls) { items(200) { Text("рядок $it") } }
            LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Thread.sleep(40) }; note("після IO"); ls.scrollToItem(50); note("після гортання") }
            LaunchedEffect(Unit) { delay(300); note("після паузи") }
            LaunchedEffect(Unit) { snapshotFlow { n.intValue }.collect { if (it > 0) note("після зміни стану") } }
            val c by Repo.dao.chatRows().collectAsState(emptyList()); LaunchedEffect(c.size) { note("після бази") }
        }
        rule.waitForIdle(); n.intValue = 1; Thread.sleep(200); rule.mainClock.advanceTimeBy(600); rule.waitForIdle(); Thread.sleep(200); rule.waitForIdle()
        assertEquals("робота екрана пішла не в головному потоці", emptyMap<String, String>(), seen.toMap())
    }

    /** Рядки міняються, поки список гортають після роботи з диском. За старим правилом гортає фоновий потік, і таблиця рядків псується: «pending composition», `SlotTable`, `moveSlotGapTo`. */
    @Test fun rowsChangeWhileScrolling() {
        val rows = androidx.compose.runtime.mutableStateOf(List(120) { it }); val steps = mutableIntStateOf(0); val rnd = java.util.Random(3)
        rule.setContent {
            val ls = rememberLazyListState()
            LazyColumn(Modifier.height(400.dp), ls) { items(rows.value.size, key = { rows.value[it] }) { i -> androidx.compose.foundation.layout.Column { Text("рядок ${rows.value.getOrNull(i)}"); if (i % 3 == 0) Text("ще") ; if (rows.value.size % 2 == 0) Text("парне") } } }
            LaunchedEffect(Unit) { repeat(300) { withContext(Dispatchers.IO) { Thread.sleep(2) }; ls.scrollToItem(steps.intValue * 7 % 100); steps.intValue++ } }
        }
        rule.mainClock.autoAdvance = false
        for (i in 0 until 4000) { rows.value = List(100 + rnd.nextInt(30)) { it }.shuffled(rnd); rule.mainClock.advanceTimeByFrame(); if (steps.intValue >= 300) break }
        rule.mainClock.autoAdvance = true; rule.waitForIdle(); assertEquals(300, steps.intValue)
    }
}
