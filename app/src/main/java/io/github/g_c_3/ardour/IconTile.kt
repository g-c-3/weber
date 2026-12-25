package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.OvershootInterpolator

// One square of the icon choice on the Add to home screen card (DECISIONS.md 352): empty with a plus until it has a picture,
// ringed and ticked while it is the chosen one.
class IconTile(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val art = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val tick = Path()
    private val place = Matrix()
    private var shader: BitmapShader? = null
    private var picture: Bitmap? = null

    var chosen = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
            if (value) {
                scaleX = 0.9f
                scaleY = 0.9f
                animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(2.4f)).start()
            }
        }

    fun setPicture(value: Bitmap) {
        picture = value
        shader = BitmapShader(value, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val unit = width / 64f
        // The tile is 52 of the 64 units; the rest holds the ring and the tick.
        box.set(6 * unit, 6 * unit, 58 * unit, 58 * unit)
        val corner = 15 * unit
        val bitmap = picture
        val paint = shader
        if (bitmap != null && paint != null) {
            place.setScale(box.width() / bitmap.width, box.height() / bitmap.height)
            place.postTranslate(box.left, box.top)
            paint.setLocalMatrix(place)
            art.shader = paint
            art.alpha = if (chosen) 255 else 150
            canvas.drawRoundRect(box, corner, corner, art)
        } else {
            fill.color = Ui.PAPER
            canvas.drawRoundRect(box, corner, corner, fill)
            line.color = Ui.MUTED
            line.strokeWidth = 1.2f * unit
            line.pathEffect = DashPathEffect(floatArrayOf(4 * unit, 4 * unit), 0f)
            canvas.drawRoundRect(box, corner, corner, line)
            line.pathEffect = null
            line.strokeWidth = 2 * unit
            canvas.drawLine(32 * unit, 25 * unit, 32 * unit, 39 * unit, line)
            canvas.drawLine(25 * unit, 32 * unit, 39 * unit, 32 * unit, line)
        }
        if (!chosen) return
        box.inset(-3.5f * unit, -3.5f * unit)
        line.color = Ui.EMBER
        line.strokeWidth = 2 * unit
        canvas.drawRoundRect(box, corner + 3.5f * unit, corner + 3.5f * unit, line)
        fill.color = Ui.EMBER
        canvas.drawCircle(54 * unit, 54 * unit, 9 * unit, fill)
        tick.reset()
        tick.moveTo(50 * unit, 54 * unit)
        tick.lineTo(53 * unit, 57 * unit)
        tick.lineTo(58.5f * unit, 51 * unit)
        line.color = Ui.ON_ACCENT
        canvas.drawPath(tick, line)
    }
}
