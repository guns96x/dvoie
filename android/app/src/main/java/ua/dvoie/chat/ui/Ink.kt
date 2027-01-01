package ua.dvoie.chat.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * Колір дрібних позначок (час, галочки) — за фактичним фоном, а не наперед для стилю: свій колір акценту міняв бульбашку,
 * а позначки лишались білими, і на світлому кінці градієнта (саме там вони й стоять) контраст падав до 1,4:1.
 */
object Ink {
    /** Контраст [fg] на найгіршому з фонів (WCAG). */
    fun contrast(fg: Color, bgs: List<Color>): Float = bgs.minOf { b ->
        val x = fg.compositeOver(b).luminance(); val y = b.luminance()
        (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    /** [time] — час і підписи, [sent] — надіслано й доставлено, [read] — прочитано (ще й товстіше). */
    class Marks(val time: Color, val sent: Color, val read: Color)

    const val TIME = 4.5f
    /** Своєї полярності (біле на темному чи навпаки) тримаємось, поки вона дає хоч стільки; нижче — інша читається краще. */
    const val KEEP = 3.5f
    const val TICK = 3.1f

    fun marks(base: Color, bgs0: List<Color>): Marks {
        val bgs = bgs0.map { it.compositeOver(Color.White) }
        val same = if (base.luminance() > 0.5f) Color.White else Color.Black
        val pole = if (contrast(same, bgs) >= KEEP) same else maxOf(Color.White, Color.Black, compareBy { contrast(it, bgs) })
        // відтінок стилю зберігаємо, якщо він читається; ні — підсилюємо рівно настільки, скільки треба
        val from = if (pole == same) base.copy(alpha = 1f) else lerp(pole, bgs.first(), 0.12f)
        fun strong(min: Float, start: Color): Color = (0..10).map { lerp(start, pole, it / 10f) }.firstOrNull { contrast(it, bgs) >= min } ?: pole
        val time = if (pole == same && contrast(base, bgs) >= TIME) base else strong(TIME, from)
        // доставлено — тихіше за прочитане, але не нижче межі
        val read = strong(TIME + 1.5f, time.copy(alpha = 1f))
        val want = maxOf(TICK, contrast(read, bgs) * 0.5f)
        val sent = (0..10).map { lerp(bgs.last(), read, 0.5f + 0.05f * it) }.firstOrNull { contrast(it, bgs) >= want } ?: read
        return Marks(time, sent, read)
    }

    /** Куди відсувати тло від літер кольору [fg]: від світлих — у темне, від темних — у світле. */
    fun away(fg: Color): Color = if (contrast(fg, listOf(Color.Black)) >= contrast(fg, listOf(Color.White))) Color.Black else Color.White

    /** Тло, на якому [fg] читається щонайменше на [min]: читалось і так — [bg] без змін, ні — відсунуте рівно настільки, скільки треба. */
    fun under(bg: Color, fg: Color, min: Float = TIME): Color {
        if (contrast(fg, listOf(bg)) >= min) return bg
        val pole = away(fg)
        return (1..25).map { lerp(bg, pole, it / 25f) }.firstOrNull { contrast(fg, listOf(it)) >= min } ?: pole
    }

    /** Позначка [tint] на звичайному фоні екрана (список чатів). */
    fun on(tint: Color, bgs: List<Color>, min: Float = TICK): Color {
        val solid = bgs.map { it.compositeOver(Color.White) }
        if (contrast(tint, solid) >= min) return tint
        val pole = maxOf(Color.White, Color.Black, compareBy { contrast(it, solid) })
        return (1..10).map { lerp(tint.copy(alpha = 1f), pole, it / 10f) }.firstOrNull { contrast(it, solid) >= min } ?: pole
    }
}
