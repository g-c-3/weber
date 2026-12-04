package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

// Two rings that leave a pill's rim and widen outwards while they fade, for a paste and go (DECISIONS.md 232). Drawn by the pill
// itself outside its own bounds, so every parent up to the screen must not clip its children.
object RimRipple {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()

    // How far the widest ring reaches, in dp: the pill invalidates this much around itself while the ripple runs.
    const val REACH_DP = 22

    // t: 0 to 1 over the whole effect. `corner` is the pill's corner radius in pixels.
    fun draw(canvas: Canvas, context: Context, width: Int, height: Int, corner: Float, t: Float) {
        if (t <= 0f || t >= 1f) return
        val reach = Ui.dp(context, REACH_DP).toFloat()
        for (k in 0..1) {
            val p = ((t - 0.16f * k) / (1f - 0.16f * k)).coerceIn(0f, 1f)
            if (p <= 0f || p >= 1f) continue
            val eased = 1f - (1f - p) * (1f - p) * (1f - p)
            val grow = reach * (0.6f + 0.4f * k) * eased
            val fade = 1f - p
            val alpha = (255 * 0.85f * fade * fade).toInt().coerceIn(0, 255)
            paint.color = (alpha shl 24) or (Ui.EMBER and 0x00FFFFFF)
            paint.strokeWidth = Ui.dp(context, 2).toFloat() * (1f - 0.55f * p)
            box.set(-grow, -grow, width + grow, height + grow)
            canvas.drawRoundRect(box, corner + grow, corner + grow, paint)
        }
    }
}
