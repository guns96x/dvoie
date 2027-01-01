package ua.dvoie.chat.ui

import androidx.compose.foundation.lazy.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Політ до найновішого — один рух від дотику до посадки (власник, відео 31.12.2026: «гортається і… зупинилось на секундочку. І знову пішло і дернулось в кінець.
 * А воно має красивенько так стать, фух. Відпружинить»).
 *
 * Готова анімація списку рахує відстань за середньою висотою видимих рядків. Під довгими повідомленнями, фото й кружечками вона завжди помилялась: рух сходив на нуль
 * завчасно, стояв, а тоді рушав удруге. Тут швидкість щокадру береться від того, скільки ще справді лишилось: висоти рядків, повз які вже гортали, відомі ([ScrollSpeed.rows]),
 * а доки низу не видно, стрічка ніколи не стає. На землю вона сідає не мертво, а з невеликою швидкістю, і її забирають пружини рядків ([ScrollSpeed.lift]).
 */
private const val RISE = 38_000f       // розгін, dp/с²
private const val AGAIN = 7_000f       // уже гальмуємо, а низ виявився далі (висоти рядків ще ніхто не бачив): додаємо газу ледь-ледь, щоб рух не смикався
private const val EASE = 0.17f         // гальмування: за стільки секунд швидкість меншає втричі
private const val TOUCH = 520f         // швидкість, з якою торкаються землі, dp/с: більша — пружніша посадка
private const val AIR = 0.36f          // стільки секунд летимо насправді; далі під розмиттям перескакуємо середину
private const val RUNWAY = 2_300f      // смуга для гальмування, dp

/** Пружини рядків: нижній сидить жорсткіше, вищі — м'якше й довше, тож проміжки на мить розходяться й сходяться, наче видих. */
private const val STIFF = 24f; private const val SOFT = 14f; private const val DAMP = 0.6f
private const val CALM = 0.7f          // за стільки секунд пружини завмирають зовсім

/** Наскільки рядок №[i] від низу зараз віднесло посадкою, px (угору — від'ємне). Читати лише в малюванні. */
internal fun ScrollSpeed.lift(i: Int): Float {
    val t = landed; if (t < 0f) return 0f
    val w = SOFT + (STIFF - SOFT) * exp(-i.coerceAtLeast(0) / 3f); val wd = w * sqrt(1 - DAMP * DAMP)
    return -hit / wd * exp(-DAMP * w * t) * sin(wd * t)
}

internal fun Modifier.lands(s: ScrollSpeed, i: Int): Modifier = graphicsLayer { translationY = s.lift(i) }

/** Скільки ще до найновішого, px. */
internal fun ScrollSpeed.left(list: LazyListState): Float {
    val first = list.firstVisibleItemIndex; var sum = list.firstVisibleItemScrollOffset.toFloat(); if (first == 0) return sum
    val seen = list.layoutInfo.visibleItemsInfo; val usual = if (seen.isEmpty()) 0f else seen.sumOf { it.size }.toFloat() / seen.size
    for (i in 0 until min(first, 90)) sum += keyAt(i)?.let { rows[it] }?.toFloat() ?: usual
    return sum + max(0, first - 90) * usual
}

/** До найновішого (рядка №0). [touch] — швидкість дотику: пружини рядків ([lands]) є лише в чаті; [scope] доводить їх, навіть якщо людина вже гортає сама; [onLand] — торкнулись землі після довгого польоту. */
internal suspend fun LazyListState.flyDown(s: ScrollSpeed, density: Float, scope: CoroutineScope, touch: Float = TOUCH, onLand: () -> Unit = {}) {
    if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) { scrollToItem(0); return }   // «Прибрати анімації»
    val far = s.left(this) / density; if (far < .5f) return
    val low = touch * (far / 420f).coerceIn(.22f, 1f)   // зблизька й сідаємо тихіше
    try {
        scroll {
            val go = LazyLayoutScrollScope(this@flyDown, this)
            var v = 0f; var t0 = withFrameNanos { it }; val start = t0; var jumped = false; var braking = false
            while (true) {
                val t = withFrameNanos { it }; val dt = ((t - t0) / 1e9f).coerceIn(0f, .05f); t0 = t
                var left = s.left(this@flyDown) / density
                if (!jumped && (t - start) / 1e9f > AIR && left > RUNWAY * 1.5f) {
                    // середину ніхто не роздивиться: стаємо на смугу так, щоб до низу лишилось рівно на гальмування
                    jumped = true; var k = 0; var sum = 0f
                    while (sum < RUNWAY && k < firstVisibleItemIndex - 1) { sum += (s.keyAt(k)?.let { s.rows[it] }?.toFloat() ?: s.usual(this@flyDown)) / density; k++ }
                    go.snapToItem(k); left = s.left(this@flyDown) / density
                }
                val want = (low + left / EASE).coerceAtMost(TOP_SPEED)
                if (want < v) braking = true
                v = if (want > v) min(want, v + (if (braking) AGAIN else RISE) * dt) else want
                s.asked = v
                val step = v * dt; if (step <= 0f) continue
                val got = abs(scrollBy(-step * density)) / density
                if (got < step - .4f || firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) {
                    // решту кадру вже летять пружини — на стику руху не видно
                    s.asked = 0f; val spare = ((step - got).coerceAtLeast(0f) / v).coerceAtMost(dt)
                    if (far > 700f) onLand()
                    scope.launch { s.settle(v * density, spare, t) }.join(); break
                }
            }
        }
    } finally { s.asked = 0f }
}

private fun ScrollSpeed.usual(list: LazyListState): Float = list.layoutInfo.visibleItemsInfo.let { v -> if (v.isEmpty()) 0f else v.sumOf { it.size }.toFloat() / v.size }

/** Посадка: [v] — швидкість дотику, px/с, [at] — час кадру, у якому торкнулись, [spare] — скільки його секунд уже минуло після дотику. */
private suspend fun ScrollSpeed.settle(v: Float, spare: Float, at: Long) {
    hit = v; landed = spare
    try { var t0 = at; while (landed < CALM) { val t = withFrameNanos { it }; landed += ((t - t0) / 1e9f).coerceIn(0f, .05f); t0 = t } } finally { landed = -1f }
}
