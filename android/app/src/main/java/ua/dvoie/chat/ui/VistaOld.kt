package ua.dvoie.chat.ui

import android.graphics.Matrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Android 8: відеокарта малює контур (`drawPath`) у його власному розмірі, а тоді розтягує готову картинку. Краєвид накреслено в одиницях і збільшено
 * під екран, тож зірка в одну точку ставала мутним квадратом, повітряна куля — плямою в рамці, ліс — розмитим (31.12.2026). Тут контур спершу
 * збільшуємо самі, а малюємо вже один до одного. З Android 9 система робить це сама.
 */
internal val OLD_PATHS = android.os.Build.VERSION.SDK_INT < 28

/** Те саме полотно, але контури чіткі й на Android 8. */
internal fun DrawScope.crisp(): DrawScope = if (OLD_PATHS) Crisp(this) else this

internal class Crisp(private val d: DrawScope) : DrawScope by d {
    private var sx = 1f; private var sy = 1f
    /** Збільшити контур так, як його збільшує полотно. Великі (хвилі, поле) — удвічі менше: їх складає процесор, щокадру, а різниці око не бачить. */
    private fun grow(p: Path, s: DrawStyle): Boolean {
        if ((s as? Stroke)?.pathEffect != null) return false
        @Suppress("DEPRECATION") d.drawContext.canvas.nativeCanvas.getMatrix(now); now.getValues(v)
        sx = hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]); sy = hypot(v[Matrix.MSKEW_X], v[Matrix.MSCALE_Y])
        if (max(sx, sy) < 1.05f || min(sx, sy) < .001f) return false
        val b = p.getBounds(); if (b.width * sx * b.height * sy > LARGE) { sx = max(1f, sx / 2); sy = max(1f, sy / 2) }
        up.setScale(sx, sy); p.asAndroidPath().transform(up, big.asAndroidPath()); return true
    }
    private fun wide(s: DrawStyle) = if (s is Stroke) Stroke(s.width * (sx + sy) / 2, s.miter, s.cap, s.join) else s
    override fun drawPath(path: Path, color: Color, alpha: Float, style: DrawStyle, colorFilter: ColorFilter?, blendMode: BlendMode) {
        if (!grow(path, style)) return d.drawPath(path, color, alpha, style, colorFilter, blendMode)
        val s = wide(style); d.scale(1 / sx, 1 / sy, Offset.Zero) { drawPath(big, color, alpha, s, colorFilter, blendMode) }
    }
    override fun drawPath(path: Path, brush: Brush, alpha: Float, style: DrawStyle, colorFilter: ColorFilter?, blendMode: BlendMode) {
        if (!grow(path, style)) return d.drawPath(path, brush, alpha, style, colorFilter, blendMode)
        val s = wide(style); val b = if (brush is ShaderBrush) Grown(brush, sx, sy) else brush; d.scale(1 / sx, 1 / sy, Offset.Zero) { drawPath(big, b, alpha, s, colorFilter, blendMode) }
    }
    /** Перелив росте разом із контуром. */
    private class Grown(val b: ShaderBrush, val sx: Float, val sy: Float) : ShaderBrush() { override fun createShader(size: Size) = b.createShader(size).apply { setLocalMatrix(Matrix().apply { setScale(sx, sy) }) } }
    private companion object { const val LARGE = 160_000f; val now = Matrix(); val up = Matrix(); val v = FloatArray(9); val big = Path() }   // малює лише головна нитка
}
