package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.max
import kotlin.math.pow

// The paste and go wave of the top row (DECISIONS.md 233): it leaves the address pill's right edge, runs over the buttons to the
// right end of the row, strong at its start and gone by its end. Each button turns the accent colour as the wave passes and eases
// back, with the same fade. Drawn over the row; it takes no touches.
class RowWave(context: Context, private val group: () -> android.view.ViewGroup?, private val clipLeft: () -> Float) : View(context) {
    private var progress = 0f
    private var anim: ValueAnimator? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rampMatrix = android.graphics.Matrix()
    private var rampRgb = -1
    private var rampShader: LinearGradient? = null
    private val ramp: LinearGradient get() = rampShader!!

    // The ramp is built again only when the accent colour changes.
    private fun ramp(rgb: Int): LinearGradient {
        if (rampShader == null || rampRgb != rgb) {
            rampRgb = rgb
            rampShader = LinearGradient(0f, 0f, 1f, 0f, rgb, (255 shl 24) or rgb, Shader.TileMode.CLAMP)
        }
        return rampShader!!
    }

    fun start() {
        anim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || width == 0) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                lightButtons()
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    progress = 0f
                    clearButtons()
                    invalidate()
                }
            })
            start()
        }
    }

    // The wave's strength at a point of its run: full at the start, nothing at the end.
    private fun fade(p: Float) = (1f - p).coerceIn(0f, 1f).pow(1.3f)

    private fun startX() = group()?.left?.toFloat() ?: (width * 0.6f)

    private fun frontX(p: Float): Float {
        val from = startX()
        return from + (width - from) * (1f - (1f - p.coerceIn(0f, 1f)).pow(1.5f))
    }

    // Each button's colour: it rises as the front comes up to it and eases back over the stretch behind the front.
    private fun lightButtons() {
        val g = group() ?: return
        val front = frontX(progress)
        val strength = fade(progress)
        val ahead = Ui.dp(context, 14).toFloat()
        val behind = Ui.dp(context, 110).toFloat()
        for (i in 0 until g.childCount) {
            val b = g.getChildAt(i) as? IconButton ?: continue
            val d = front - (g.left + b.left + b.width / 2f)
            val pulse = if (d < -ahead) {
                0f
            } else if (d < 0f) {
                val x = (d + ahead) / ahead
                x * x * (3f - 2f * x)
            } else {
                (1f - d / behind).coerceIn(0f, 1f).pow(2f)
            }
            b.setWave(strength * pulse)
        }
    }

    private fun clearButtons() {
        val g = group() ?: return
        for (i in 0 until g.childCount) (g.getChildAt(i) as? IconButton)?.setWave(0f)
    }

    override fun onDraw(canvas: Canvas) {
        if (progress <= 0f || progress >= 1f) return
        val left = max(clipLeft(), 0f)
        canvas.save()
        canvas.clipRect(left, 0f, width.toFloat(), height.toFloat())
        val rgb = Ui.EMBER and 0x00FFFFFF
        val top = Ui.dp(context, 3).toFloat()
        val bottom = height - Ui.dp(context, 3).toFloat()
        val centre = height / 2f
        val trail = Ui.dp(context, 76).toFloat()
        for (k in 0..1) {
            val lag = 0.1f * k
            val p = ((progress - lag) / (1f - lag)).coerceIn(0f, 1f)
            if (p <= 0f || p >= 1f) continue
            val x = frontX(p)
            val strength = fade(p) * (if (k == 0) 1f else 0.55f)
            // The glow behind the front.
            // One unit-long ramp, moved and stretched to the stretch behind the front; the paint's alpha sets its strength.
            ramp(rgb)
            ramp.setLocalMatrix(rampMatrix.apply { setScale(trail, 1f); postTranslate(x - trail, 0f) })
            glow.shader = ramp
            glow.alpha = (255 * 0.26f * strength).toInt().coerceIn(0, 255)
            canvas.drawRect(x - trail, top, x, bottom, glow)
            // The front itself: a curved line bulging forwards.
            line.color = ((255 * 0.95f * strength).toInt().coerceIn(0, 255) shl 24) or rgb
            line.strokeWidth = Ui.dp(context, 2).toFloat() * (0.55f + 0.45f * strength)
            path.reset()
            path.moveTo(x - Ui.dp(context, 7), top)
            path.quadTo(x + Ui.dp(context, 11), centre, x - Ui.dp(context, 7), bottom)
            canvas.drawPath(path, line)
        }
        glow.shader = null
        canvas.restore()
    }
}
