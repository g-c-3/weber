package io.github.g_c_3.ardour

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

// The player over the page while Listen reads (DECISIONS.md 221, 222), drawn by hand: back, play or pause, forward, the list, the
// speed and close, and a thin line of progress along its bottom edge. It reads Listen's state in `onDraw`; the owner calls `refresh` after a change.
@SuppressLint("ViewConstructor")
class ListenBar(
    context: Context,
    private val onList: () -> Unit,
    private val onSpeed: () -> Unit,
    private val onClose: () -> Unit,
) : View(context) {
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val box = RectF()
    private val path = Path()
    private var pressedSlot = -1

    private fun d(n: Int) = Ui.dp(context, n).toFloat()

    private fun d(n: Float) = n * context.resources.displayMetrics.density

    init {
        contentDescription = "Listen controls"
    }

    fun refresh() = invalidate()

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = minOf(MeasureSpec.getSize(widthSpec), Ui.dp(context, 340))
        setMeasuredDimension(w, Ui.dp(context, 60))
    }

    // Slots, left to right: back, play or pause, forward, the list, the speed, close.
    private fun slotWidth() = (width - 2 * d(8)) / 6f

    private fun cx(slot: Int) = d(8) + slotWidth() * (slot + 0.5f)

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val inset = d(4)
        box.set(inset, inset, width - inset, h - inset)
        body.color = Ui.CARD
        body.setShadowLayer(d(8), 0f, d(2), 0x44000000)
        canvas.drawRoundRect(box, d(26), d(26), body)
        body.clearShadowLayer()
        stroke.color = Ui.LINE
        stroke.strokeWidth = d(1)
        canvas.drawRoundRect(box, d(26), d(26), stroke)

        val cy = h / 2f - d(1)
        val playing = Listen.phase == Listen.Phase.PLAYING
        // The bar exists only while Listen runs or is being prepared, so "idle" here means preparing.
        val preparing = Listen.phase == Listen.Phase.PREPARING || Listen.phase == Listen.Phase.IDLE
        if (pressedSlot >= 0) {
            body.color = Ui.accentA(0x22)
            canvas.drawCircle(cx(pressedSlot), cy, d(21), body)
        }
        ink.color = Ui.INK
        stroke.color = Ui.INK
        stroke.strokeWidth = d(2)
        // Back and forward: a bar and a triangle.
        skipIcon(canvas, cx(0), cy, -1f)
        skipIcon(canvas, cx(2), cy, 1f)
        // Play or pause on an accent disc.
        body.color = Ui.EMBER
        canvas.drawCircle(cx(1), cy, d(20), body)
        ink.color = Ui.ON_ACCENT
        if (preparing) {
            label.color = Ui.ON_ACCENT
            label.textSize = Ui.textPx(context, 18f)
            canvas.drawText("…", cx(1), cy + d(6), label)
        } else if (playing) {
            canvas.drawRoundRect(cx(1) - d(7), cy - d(8), cx(1) - d(2.5f), cy + d(8), d(1.5f), d(1.5f), ink)
            canvas.drawRoundRect(cx(1) + d(2.5f), cy - d(8), cx(1) + d(7), cy + d(8), d(1.5f), d(1.5f), ink)
        } else {
            path.reset()
            path.moveTo(cx(1) - d(5), cy - d(9))
            path.lineTo(cx(1) + d(9), cy)
            path.lineTo(cx(1) - d(5), cy + d(9))
            path.close()
            canvas.drawPath(path, ink)
        }
        // The list: three lines with a dot before each.
        ink.color = Ui.INK
        stroke.color = Ui.INK
        stroke.strokeWidth = d(2)
        for (k in -1..1) {
            val ly = cy + k * d(6)
            canvas.drawCircle(cx(3) - d(8), ly, d(1.5f), ink)
            canvas.drawLine(cx(3) - d(3), ly, cx(3) + d(9), ly, stroke)
        }
        // Speed.
        label.color = Ui.EMBER
        label.textSize = Ui.textPx(context, 13f)
        canvas.drawText(speedText(Listen.speed), cx(4), cy + d(5), label)
        // Close.
        stroke.color = Ui.MUTED
        canvas.drawLine(cx(5) - d(6), cy - d(6), cx(5) + d(6), cy + d(6), stroke)
        canvas.drawLine(cx(5) - d(6), cy + d(6), cx(5) + d(6), cy - d(6), stroke)
        // Progress along the bottom edge.
        if (Listen.total > 0) {
            val left = d(26)
            val right = width - d(26)
            val y = h - d(9)
            stroke.strokeWidth = d(2)
            stroke.color = Ui.LINE
            canvas.drawLine(left, y, right, y, stroke)
            val done = (Listen.index + if (Listen.phase == Listen.Phase.IDLE) 0 else 1).toFloat() / Listen.total
            stroke.color = Ui.EMBER
            canvas.drawLine(left, y, left + (right - left) * done.coerceIn(0f, 1f), y, stroke)
        }
    }

    // dir -1: back, a bar on the left and a triangle pointing left; dir 1: forward, a triangle pointing right and a bar on the right.
    private fun skipIcon(canvas: Canvas, x: Float, y: Float, dir: Float) {
        path.reset()
        path.moveTo(x - dir * d(3), y - d(8))
        path.lineTo(x + dir * d(7), y)
        path.lineTo(x - dir * d(3), y + d(8))
        path.close()
        canvas.drawPath(path, ink)
        canvas.drawLine(x + dir * d(7) + dir * d(0.5f), y - d(8), x + dir * d(7) + dir * d(0.5f), y + d(8), stroke)
    }

    private fun slotAt(x: Float): Int = ((x - d(8)) / slotWidth()).toInt().coerceIn(0, 5)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedSlot = slotAt(e.x)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (pressedSlot >= 0 && slotAt(e.x) != pressedSlot) {
                pressedSlot = -1
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val slot = pressedSlot
                pressedSlot = -1
                invalidate()
                if (slot >= 0) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    when (slot) {
                        0 -> Listen.skip(-1)
                        1 -> if (Listen.phase == Listen.Phase.PLAYING) Listen.pause() else Listen.resume(context)
                        2 -> Listen.skip(1)
                        3 -> onList()
                        4 -> onSpeed()
                        5 -> onClose()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedSlot = -1
                invalidate()
            }
        }
        return true
    }

    companion object {
        // 1×, 1.25×, 0.93×: two decimals at most.
        fun speedText(speed: Float): String = String.format(java.util.Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.') + "×"
    }
}
