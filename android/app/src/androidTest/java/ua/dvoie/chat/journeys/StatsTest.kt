package ua.dvoie.chat.journeys

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ua.dvoie.chat.data.Metrics
import ua.dvoie.chat.data.Quality

/**
 * Статистика якості від заміру до готового листа (31.12.2026). Нічого не надсилає. Лист іде в журнал
 * (мітка DvoieUse) таким, яким його пише сервер: ним перевіряють і читача — `py -X utf8 -I tools/diag/usage.py --emu <файл журналу>`.
 */
@RunWith(AndroidJUnit4::class)
class StatsTest {
    private fun now() = runBlocking { Metrics.look() }.map { JSONObject(it) }
    private fun List<JSONObject>.count(k: String) = sumOf { it.optJSONObject("c")?.optLong(k) ?: 0L }
    private fun List<JSONObject>.times(k: String) = sumOf { it.optJSONObject("t")?.optJSONArray(k)?.optLong(0) ?: 0L }

    @Test fun latenessReachesTheLetter() {
        assertTrue("статистику вимкнено", Metrics.enabled.value)
        val was = now(); val t = System.currentTimeMillis()
        Quality.clock(t, t)                              // годинники збігаються
        Quality.push("msg", t - 3_000); Quality.push("msg", t - 90_000); Quality.push("call", t - 2_000); Quality.push("typing", t - 5_000)
        Quality.push("msg", t - 3_000, "st-$t"); Quality.push("msg", t - 3_000, "st-$t")   // той самий пуш двічі — одна затримка
        Quality.shown(t - 4_000, "push"); Quality.shown(t - 700_000, "check"); Quality.shown(null, "push")
        val got = now()
        assertEquals("пуші повідомлень", 3, got.times("push_lag") - was.times("push_lag")); assertEquals("запізнились на хвилину", 1, got.count("push_lag_1m") - was.count("push_lag_1m"))
        assertEquals("дзвінок окремо", 1, got.times("ring_lag") - was.times("ring_lag"))
        assertEquals("показані", 2, got.times("note_lag") - was.times("note_lag")); assertEquals("на 10 хвилин", 1, got.count("note_lag_10m") - was.count("note_lag_10m"))
        assertEquals(1, got.count("note_push") - was.count("note_push")); assertEquals(1, got.count("note_check") - was.count("note_check"))
        val e = got.first().getJSONObject("e"); assertTrue("умови: $e", e.has("bkt") || android.os.Build.VERSION.SDK_INT < 28)
        assertTrue("зайве в листі: $got", got.all { j -> j.keys().asSequence().all { it in setOf("c", "t", "f", "e", "v") } })
        runBlocking { Metrics.look() }.forEach { android.util.Log.i("DvoieUse", JSONObject().put("diag", "use").put("who", "test").put("t", System.currentTimeMillis())
            .put("app", ua.dvoie.chat.BuildConfig.VERSION_NAME).put("device", android.os.Build.MODEL).put("stack", it).toString()) }
    }
}
