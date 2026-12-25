package ua.dvoie.chat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs
import kotlin.math.max

/**
 * QR-код без бібліотек: байтовий режим, версії 1–10 (до 150 знаків), запас відновлення Q — чверть модулів може бути закрита, тож посередині стоїть сердечко.
 * Перевірка — QrTest: відбитки кодів, які прочитав справжній зчитувач.
 */
internal class Qr private constructor(val size: Int, private val m: Array<BooleanArray>, val version: Int, val mask: Int) {
    fun dark(x: Int, y: Int) = m[y][x]

    companion object {
        private val ECC = intArrayOf(0, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24)   // байтів відновлення на блок
        private val BLOCKS = intArrayOf(0, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8)

        /** Скільки всього байтів уміщає версія. */
        private fun raw(v: Int): Int {
            var r = (16 * v + 128) * v + 64
            if (v >= 2) { val n = v / 7 + 2; r -= (25 * n - 10) * n - 55; if (v >= 7) r -= 36 }
            return r / 8
        }
        private fun room(v: Int) = raw(v) - ECC[v] * BLOCKS[v]

        /** Множення в полі GF(256) за правилом QR. */
        private fun mul(x: Int, y: Int): Int { var z = 0; for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor (((y ushr i) and 1) * x) }; return z }

        private fun repair(data: IntArray, deg: Int): IntArray {
            val d = IntArray(deg).also { it[deg - 1] = 1 }; var root = 1
            repeat(deg) { for (j in 0 until deg) { d[j] = mul(d[j], root); if (j + 1 < deg) d[j] = d[j] xor d[j + 1] }; root = mul(root, 2) }
            val r = IntArray(deg)
            for (b in data) { val f = b xor r[0]; System.arraycopy(r, 1, r, 0, deg - 1); r[deg - 1] = 0; for (i in 0 until deg) r[i] = r[i] xor mul(d[i], f) }
            return r
        }

        /** null — задовгий текст. */
        fun of(text: String): Qr? {
            val b = text.toByteArray()
            val v = (1..10).firstOrNull { room(it) * 8 >= 4 + (if (it < 10) 8 else 16) + b.size * 8 } ?: return null
            // ---- дані ----
            val cap = room(v); val data = IntArray(cap); var bit = 0
            fun put(x: Int, n: Int) { for (i in n - 1 downTo 0) { if ((x ushr i) and 1 == 1) data[bit shr 3] = data[bit shr 3] or (0x80 ushr (bit and 7)); bit++ } }
            put(4, 4); put(b.size, if (v < 10) 8 else 16); b.forEach { put(it.toInt() and 255, 8) }
            bit = minOf(bit + 4, cap * 8); bit = (bit + 7) / 8 * 8
            var k = 0; while (bit < cap * 8) put(if (k++ % 2 == 0) 0xEC else 0x11, 8)
            // ---- блоки з відновленням, упереміш ----
            val nb = BLOCKS[v]; val ne = ECC[v]; val all = raw(v); val short = nb - all % nb; var p = 0
            val parts = List(nb) { i -> val n = all / nb - ne + (if (i < short) 0 else 1); data.copyOfRange(p, p + n).also { p += n } }
            val fix = parts.map { repair(it, ne) }; val out = IntArray(all); var o = 0
            for (i in 0 until parts.maxOf { it.size }) for (x in parts) if (i < x.size) out[o++] = x[i]
            for (i in 0 until ne) for (x in fix) out[o++] = x[i]
            // ---- сталі частини ----
            val s = v * 4 + 17; val m = Array(s) { BooleanArray(s) }; val fixed = Array(s) { BooleanArray(s) }
            fun f(x: Int, y: Int, on: Boolean) { m[y][x] = on; fixed[y][x] = true }
            for (i in 0 until s) { f(6, i, i % 2 == 0); f(i, 6, i % 2 == 0) }
            for ((cx, cy) in listOf(3 to 3, s - 4 to 3, 3 to s - 4)) for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx; val y = cy + dy; if (x in 0 until s && y in 0 until s) max(abs(dx), abs(dy)).let { f(x, y, it != 2 && it != 4) }
            }
            if (v > 1) {
                val n = v / 7 + 2; val step = (v * 8 + n * 3 + 5) / (n * 4 - 4) * 2
                val at = IntArray(n) { if (it == 0) 6 else v * 4 + 10 - step * (n - 1 - it) }
                for (a in 0 until n) for (c in 0 until n) if (!(a == 0 && c == 0 || a == 0 && c == n - 1 || a == n - 1 && c == 0))
                    for (dy in -2..2) for (dx in -2..2) f(at[a] + dx, at[c] + dy, max(abs(dx), abs(dy)) != 1)
            }
            fun format(mask: Int) {
                val d = (3 shl 3) or mask; var r = d; repeat(10) { r = (r shl 1) xor ((r ushr 9) * 0x537) }
                val z = ((d shl 10) or r) xor 0x5412; fun g(i: Int) = (z ushr i) and 1 == 1
                for (i in 0..5) f(8, i, g(i)); f(8, 7, g(6)); f(8, 8, g(7)); f(7, 8, g(8)); for (i in 9..14) f(14 - i, 8, g(i))
                for (i in 0..7) f(s - 1 - i, 8, g(i)); for (i in 8..14) f(8, s - 15 + i, g(i)); f(8, s - 8, true)
            }
            format(0)
            if (v >= 7) {
                var r = v; repeat(12) { r = (r shl 1) xor ((r ushr 11) * 0x1F25) }; val z = (v shl 12) or r
                for (i in 0 until 18) { val on = (z ushr i) and 1 == 1; val a = s - 11 + i % 3; val c = i / 3; f(a, c, on); f(c, a, on) }
            }
            // ---- дані змійкою знизу вгору ----
            var i = 0; var right = s - 1
            while (right >= 1) {
                if (right == 6) right = 5
                for (vert in 0 until s) for (j in 0..1) {
                    val x = right - j; val y = if ((right + 1) and 2 == 0) s - 1 - vert else vert
                    if (!fixed[y][x] && i < all * 8) { m[y][x] = (out[i shr 3] ushr (7 - (i and 7))) and 1 == 1; i++ }
                }
                right -= 2
            }
            fun flip(k: Int) { for (y in 0 until s) for (x in 0 until s) if (!fixed[y][x] && 0 == when (k) {
                0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2; 5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2 }) m[y][x] = !m[y][x] }
            val best = (0..7).minByOrNull { k -> flip(k); format(k); penalty(m).also { flip(k) } }!!
            flip(best); format(best)
            return Qr(s, m, v, best)
        }

        /** Чим менше — тим легше прочитати: без довгих смуг, суцільних квадратів і хибних «кутків». */
        private fun penalty(m: Array<BooleanArray>): Int {
            val s = m.size; var t = 0
            fun line(at: (Int) -> Boolean) {
                var run = 1
                for (a in 1..s) if (a < s && at(a) == at(a - 1)) run++ else { if (run >= 5) t += run - 2; run = 1 }
                fun q(a: Int) = a in 0 until s && at(a)
                for (a in -4 until s - 6) {
                    if (q(a) && !q(a + 1) && q(a + 2) && q(a + 3) && q(a + 4) && !q(a + 5) && q(a + 6) && !q(a + 7) && !q(a + 8) && !q(a + 9) && !q(a + 10)) t += 40
                    if (!q(a) && !q(a + 1) && !q(a + 2) && !q(a + 3) && q(a + 4) && !q(a + 5) && q(a + 6) && q(a + 7) && q(a + 8) && !q(a + 9) && q(a + 10)) t += 40
                }
            }
            for (y in 0 until s) line { m[y][it] }; for (x in 0 until s) line { m[it][x] }
            for (y in 0 until s - 1) for (x in 0 until s - 1) if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) t += 3
            val dark = m.sumOf { r -> r.count { it } }
            return t + ((abs(dark * 20 - s * s * 10) + s * s - 1) / (s * s) - 1) * 10
        }
    }
}

/** QR-код у стилі застосунку: темні крапки на світлому (навпаки зчитувачі плутаються), кутки заокруглені, посередині — сердечко. */
@Composable
internal fun QrPicture(text: String, say: String, modifier: Modifier = Modifier, ink: Color = Color(0xFF1D1836), heart: Color = Color(0xFFE0568F)) {
    val qr = remember(text) { Qr.of(text) } ?: return
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = say }) {
        val u = size.width / qr.size; val hole = max(2, qr.size / 10); val c = qr.size / 2
        fun corner(x: Int, y: Int) = x < 7 && y < 7 || x >= qr.size - 7 && y < 7 || x < 7 && y >= qr.size - 7
        for (y in 0 until qr.size) for (x in 0 until qr.size) {
            if (!qr.dark(x, y) || corner(x, y) || abs(x - c) <= hole && abs(y - c) <= hole) continue
            // сусідні крапки зливаються в риску: так рівніше читається і не рябить
            val right = x + 1 < qr.size && qr.dark(x + 1, y) && !corner(x + 1, y) && !(abs(x + 1 - c) <= hole && abs(y - c) <= hole)
            drawCircle(ink, u * 0.46f, Offset((x + 0.5f) * u, (y + 0.5f) * u))
            if (right) drawRect(ink, Offset((x + 0.5f) * u, (y + 0.04f) * u), Size(u, u * 0.92f))
        }
        for ((x, y) in listOf(0 to 0, qr.size - 7 to 0, 0 to qr.size - 7)) eye(x * u, y * u, u, ink)
        drawHeart(Offset((c + 0.5f) * u, (c + 0.5f) * u), (hole * 2 + 0.4f) * u, heart)
    }
}
private fun DrawScope.eye(x: Float, y: Float, u: Float, ink: Color) {
    drawRoundRect(ink, Offset(x + u / 2, y + u / 2), Size(6 * u, 6 * u), CornerRadius(1.8f * u), style = androidx.compose.ui.graphics.drawscope.Stroke(u))
    drawRoundRect(ink, Offset(x + 2 * u, y + 2 * u), Size(3 * u, 3 * u), CornerRadius(0.9f * u))
}
private fun DrawScope.drawHeart(at: Offset, w: Float, color: Color) {
    val h = w * 0.9f; val x = at.x; val y = at.y - h * 0.46f
    drawPath(androidx.compose.ui.graphics.Path().apply {
        moveTo(x, y + h); cubicTo(x - w * 0.95f, y + h * 0.45f, x - w * 0.42f, y - h * 0.28f, x, y + h * 0.24f)
        cubicTo(x + w * 0.42f, y - h * 0.28f, x + w * 0.95f, y + h * 0.45f, x, y + h); close()
    }, color)
}
