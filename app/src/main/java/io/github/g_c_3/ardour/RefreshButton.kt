package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

// The round arrow at the end of a site's slider (DECISIONS.md 210): dim while the site follows the app's default, lit once the
// slider has been moved, and a tap then returns the site to the default. A tap while dim does nothing.
class RefreshButton(context: Context) : android.view.View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = RectF()
    private val tip = Path()

    // True when the site holds its own value.
    var armed = false
        set(value) {
            if (field == value) return
            field = value
            isClickable = value
            invalidate()
        }

    init {
        isClickable = false
        contentDescription = "Use the app default"
        Ui.springPress(this)
    }

    override fun onDraw(canvas: Canvas) {
        val u = Ui.dp(context, 1).toFloat()
        val color = if (armed) Ui.EMBER else Ui.MUTED
        val alpha = if (armed) 255 else 90
        line.color = color
        line.alpha = alpha
        line.strokeWidth = u * 2f
        head.color = color
        head.alpha = alpha
        val cx = width / 2f
        val cy = height / 2f
        val r = u * 7f
        arc.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arc, 40f, 280f, false, line)
        // The arrow head at the end of the arc, pointing along it.
        val a = Math.toRadians(320.0)
        val ex = cx + r * cos(a).toFloat()
        val ey = cy + r * sin(a).toFloat()
        val tx = -sin(a).toFloat()
        val ty = cos(a).toFloat()
        val nx = cos(a).toFloat()
        val ny = sin(a).toFloat()
        tip.reset()
        tip.moveTo(ex + tx * u * 5f, ey + ty * u * 5f)
        tip.lineTo(ex + nx * u * 4f, ey + ny * u * 4f)
        tip.lineTo(ex - nx * u * 4f, ey - ny * u * 4f)
        tip.close()
        canvas.drawPath(tip, head)
    }
}
