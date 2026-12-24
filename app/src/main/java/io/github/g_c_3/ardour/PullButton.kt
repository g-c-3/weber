package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

// A round button of an app window's controls with a drawn mark (DECISIONS.md 338). Reload's arrow turns while the page loads.
class PullButton(context: Context, private val mark: Mark, tap: () -> Unit) : View(context) {
    enum class Mark { RELOAD, CLOSE }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = Ui.dp(context, 2).toFloat()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val arc = RectF()
    private var turn: ValueAnimator? = null
    private var angle = 0f

    var spinning = false
        set(value) {
            if (field == value) return
            field = value
            if (value) spin() else rest()
        }

    init {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Ui.CARD)
            setStroke(Ui.dp(context, 1), Ui.LINE)
        }
        contentDescription = if (mark == Mark.RELOAD) "Reload" else "Close"
        isClickable = true
        isFocusable = true
        Ui.springPress(this)
        setOnClickListener { tap() }
    }

    private fun spin() {
        turn?.cancel()
        turn = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 800
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                angle = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun rest() {
        turn?.cancel()
        turn = null
        angle = 0f
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (spinning) spin()
    }

    override fun onDetachedFromWindow() {
        turn?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = Ui.dp(context, 8).toFloat()
        line.color = if (spinning) Ui.EMBER else Ui.INK
        fill.color = line.color
        if (mark == Mark.CLOSE) {
            val q = r * 0.75f
            canvas.drawLine(cx - q, cy - q, cx + q, cy + q, line)
            canvas.drawLine(cx + q, cy - q, cx - q, cy + q, line)
            return
        }
        canvas.save()
        canvas.rotate(angle, cx, cy)
        arc.set(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(arc, 60f, 250f, false, line)
        // The head points along the circle at the arc's end.
        val end = Math.toRadians(-50.0)
        val ux = cos(end).toFloat()
        val uy = sin(end).toFloat()
        val ex = cx + r * ux
        val ey = cy + r * uy
        val h = r * 0.6f
        path.reset()
        path.moveTo(ex + ux * h, ey + uy * h)
        path.lineTo(ex - ux * h, ey - uy * h)
        path.lineTo(ex - uy * r * 0.9f, ey + ux * r * 0.9f)
        path.close()
        canvas.drawPath(path, fill)
        canvas.restore()
    }
}
