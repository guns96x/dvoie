package ua.dvoie.chat.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/*
 * Плитки стилів, що оживають самі (власник, 29.12: «хай самі плитки тем будуть анімовані» — замість великої картинки над ними).
 * Рух той самий, що від пальця в чаті ([Lives]), лише веде його невидима рука: без звуку й вібрації, по черзі, не більше [TileShow.AT_ONCE] плиток разом
 * і тільки ті, що на екрані. «Прибрати анімації» в телефоні — плитки стоять.
 */

/** Рух руки: деталь [n] зі списку [Lives.of], початок і шлях у частках сцени; [back] — туди й назад стільки разів. */
internal class Stroke(val n: Int, val x: Float, val y: Float, val dx: Float, val dy: Float = 0f, val sec: Float = 1.2f, val back: Int = 0)

/** Рука одна ([Stage] пам'ятає одну зайняту деталь), тож рухи — по черзі; разом вони торкаються КОЖНОЇ деталі сцени. Числа перевірила Astra, 30.12. */
internal fun strokes(c: ChatColors): List<Stroke> = when (c.scene) {
    Scene.LIGHTS -> listOf(
        Stroke(1, .18f, .48f, .64f, -.13f, .38f), // Curtain
        Stroke(0, .17329f, .38244f, .64f, 0f, .36f) // Constellation
    )
    Scene.DAWN -> listOf(
        Stroke(1, .12f, .70f, .76f, .03f, .35f), // FogHand
        Stroke(0, .60f, .57f, -.43f, 0f, .40f) // SunHand
    )
    Scene.BAR -> listOf(
        Stroke(1, .47f, .60f, .055f, 0f, .20f), // LampChain
        Stroke(0, .78f, .73f, .075f, 0f, .47f, 1) // Ice
    )
    Scene.MILL -> listOf(
        Stroke(0, .16f, .74f, .65f, 0f, .42f), // HotSteel
        Stroke(1, .78f, .47f, -.35f, -.06f, .27f) // Sparks
    )
    Scene.MAP -> listOf(
        Stroke(0, .60f, .52f, -.32f, -.16f, .31f), // лінійка
        Stroke(0, .23f, .36f, .49f, .22f, .40f) // горизонталь
    )
    Scene.WATCH -> listOf(
        Stroke(0, .72f, .77f, 0f, 0f, .10f), // Signals
        Stroke(1, .13f, .32f, .69f, -.10f, .62f) // Beam
    )
    Scene.SYNTH -> listOf(
        Stroke(0, .50f, .86f, 0f, 0f, .13f), // GridWave
        Stroke(1, .07f, .52f, .86f, -.08f, .56f) // City
    )
    Scene.INK -> listOf(
        Stroke(1, .24f, .39f, .23f, .065f, .26f), // InkDrop
        Stroke(0, .66f, .72f, 0f, 0f, .16f) // Birds
    )
    Scene.LAKE -> listOf(
        Stroke(0, .72f, .81f, 0f, 0f, .14f),
        Stroke(0, .62f, .84f, -.30f, .025f, .46f)
    )
    Scene.NONE -> if (c.bg == Color.Black) listOf(
        Stroke(0, .38f, .42f, .16f, 0f, .21f), // струна
        Stroke(0, .55f, .45f, 0f, .09f, .52f) // рій
    ) else listOf(
        Stroke(0, .08f, .47f, .62f, 0f, .48f), // ColorDrop
        Stroke(1, .60f, .48f, -.16f, .07f, .25f) // SoftSpot
    )
}

/** Провести невидимою рукою; false — у цій сцені нема чого торкнутися. */
internal suspend fun Stage.play(s: Stroke, /** У меню — повільніше, ніж посеред розкриття. */ slow: Float = 1f, /** Сцена завмерла — рука теж. */ rest: () -> Boolean = { false }): Boolean {
    val from = poke(s.n, s.x, s.y) ?: return false
    try {
        var was = 0L; var t = 0f
        while (t < 1f) {
            // завмерли — чекаємо мовчки: лічити кадри, доки відкрита шторка, означало б не давати телефонові спати (рев'ю Gemini, 31.12.2026)
            if (rest()) { was = 0L; androidx.compose.runtime.snapshotFlow { rest() }.first { !it } }
            withInfiniteAnimationFrameNanos { now -> if (was != 0L) t += (now - was) / 1e9f / (s.sec * slow); was = now }
            val e = if (s.back > 0) sin(t.coerceAtMost(1f) * 2 * PI.toFloat() * s.back) else soft(t) * soft(t * 3f)   // перша третина — м'який розгін
            if (s.dx != 0f || s.dy != 0f) drag(from.x + 400f * s.dx * e, from.y + tall * s.dy * e)
        }
    } finally { up() }
    return true
}

internal class TileShow {
    class Tile(val stage: Stage, val moves: List<Stroke>) { var seen = false; var turn = 0; var last = 0L; var busy = false; var job: kotlinx.coroutines.Job? = null }
    val tiles = LinkedHashMap<String, Tile>()

    /** Плитка у виставі: її видно на екрані — може ожити. */
    fun tile(id: String, c: ChatColors, stage: Stage): Modifier {
        val t = tiles[id]?.takeIf { it.stage === stage } ?: Tile(stage, strokes(c)).also { tiles[id] = it }
        return Modifier.onGloballyPositioned { t.seen = it.boundsInWindow().height > it.size.height * .5f; if (!t.seen) t.job?.cancel() }   // відгорнули — не грає й місця не займає
    }
    /** Хто наступний: з видимих і вільних — той, що стояв найдовше. */
    fun next(): Tile? = if (tiles.values.count { it.busy || it.stage.running } >= AT_ONCE) null else tiles.values.filter { it.seen && !it.busy && !it.stage.running }.minByOrNull { it.last }

    companion object { const val AT_ONCE = 3 }
}

@Composable
internal fun rememberTileShow(rest: Boolean = false, /** Екран гортають: нових не починаємо, початі дограють. */ moving: () -> Boolean = { false }): TileShow {
    val resting by androidx.compose.runtime.rememberUpdatedState(rest); val scrolling by androidx.compose.runtime.rememberUpdatedState(moving)
    val show = remember { TileShow() }
    LaunchedEffect(show, rest) { if (rest) show.tiles.values.forEach { it.job?.cancel() } }   // під розкриттям плитки не грають
    val life = LocalLifecycleOwner.current
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(show, life) {
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withInfiniteAnimationFrameNanos {}   // у тестах інтерфейсу нескінченний рух вимкнено — тут і спиняємось
            delay(900)
            while (true) {
                val t = if (resting || scrolling() || Stage.still(view)) null else show.next()
                if (t == null) { delay(300); continue }
                t.busy = true; t.last = System.nanoTime()
                t.job = launch { try { t.stage.play(t.moves[t.turn++ % t.moves.size], slow = 1.8f) } finally { t.busy = false } }
                delay(650)
            }
        }
    }
    return show
}

/**
 * Тема на тлі чату й списку грає сама: рух, спокій, наступний рух — по колу, без звуку й вібрації. Дотик її не запускає (власник, 30.12.2026: «щоб тема спрацьовувала
 * не натиском випадковим і без звуків в чаті… постав циклічне періодичне програвання теми на фоні»). Стоїть, коли [rest] (гортають, відкрита шторка), пишуть голос,
 * увімкнено енергозбереження чи «Прибрати анімації» або до екрана довго не торкались.
 */
@Composable
internal fun SelfPlay(stage: Stage, c: ChatColors, on: Boolean, rest: () -> Boolean) {
    val resting by androidx.compose.runtime.rememberUpdatedState(rest)
    val life = LocalLifecycleOwner.current; val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(stage, life, on) {
        if (!on) return@LaunchedEffect
        val moves = strokes(c); var n = 0
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withInfiniteAnimationFrameNanos {}   // у тестах інтерфейсу нескінченний рух вимкнено — тут і спиняємось
            delay(PLAY_FIRST)
            while (true) {
                if (resting() || Awake.save.value || Awake.recording.value || Awake.idle > PLAY_LULL || Stage.still(view)) { delay(if (resting()) 400 else 1_500); continue }
                stage.play(moves[n++ % moves.size], slow = 1.8f, rest = resting)
                androidx.compose.runtime.snapshotFlow { stage.running }.first { !it }
                delay(PLAY_CALM)
            }
        }
    }
}
private const val PLAY_FIRST = 2_500L   // екран щойно відкрився — спершу він сам
private const val PLAY_CALM = 7_000L    // спокій між рухами
private const val PLAY_LULL = 180_000L  // три хвилини без дотику: на екран, мабуть, ніхто не дивиться
