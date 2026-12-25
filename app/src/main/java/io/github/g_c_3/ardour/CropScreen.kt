package io.github.g_c_3.ardour

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

// Framing an uploaded icon (DECISIONS.md 353): the picture moves and zooms under a fixed square, and what is in the square is
// the icon. Full screen, over the card; nothing is sent or kept but the square handed back.
class CropScreen(private val activity: Activity) {
    private var cover: View? = null

    val showing: Boolean get() = cover != null

    @Suppress("DEPRECATION")
    fun show(picture: Bitmap, onDone: (Bitmap) -> Unit) {
        dismiss()
        val pad = Ui.dp(activity, 20)
        val crop = CropView(activity, picture)
        val title = TextView(activity).apply {
            text = "Move and zoom"
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad / 2)
        }
        val cancel = TextView(activity).apply {
            text = "Cancel"
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.MUTED)
            gravity = Gravity.CENTER
            setPadding(pad, Ui.dp(activity, 15), pad, Ui.dp(activity, 15))
            isClickable = true
            Ui.springPress(this)
            setOnClickListener { dismiss() }
        }
        val use = Ui.pillButton(activity, "Use picture").apply {
            setTextColor(Ui.ON_ACCENT)
            setOnClickListener {
                val square = crop.square(SIDE)
                dismiss()
                onDone(square)
            }
        }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            clipChildren = false
            clipToPadding = false
            setPadding(pad, pad / 2, pad, pad)
            addView(cancel)
            addView(use, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = pad / 2 })
        }
        val screen = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAPER)
            isClickable = true // nothing under it is touched
            addView(title, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(crop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
            alpha = 0f
        }
        cover = screen
        activity.addContentView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        screen.requestApplyInsets()
        screen.animate().alpha(1f).setDuration(180).start()
    }

    fun dismiss() {
        val screen = cover ?: return
        cover = null
        screen.animate().alpha(0f).setDuration(160).withEndAction { (screen.parent as? ViewGroup)?.removeView(screen) }.start()
    }

    private companion object {
        const val SIDE = 432
    }
}

private class CropView(context: Context, private val picture: Bitmap) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val frame = RectF()
    private val shade = Path()
    private val matrix2 = Matrix()
    private var scale = 1f
    private var left2 = 0f
    private var top2 = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var touching = false

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val cover = frame.width() / minOf(picture.width, picture.height)
            // Below "cover" the whole picture fits inside the square, with white round it: a logo can be given room.
            val least = frame.width() / maxOf(picture.width, picture.height) * 0.6f
            val next = (scale * detector.scaleFactor).coerceIn(least, cover * 6f)
            val grown = next / scale
            left2 = detector.focusX - (detector.focusX - left2) * grown
            top2 = detector.focusY - (detector.focusY - top2) * grown
            scale = next
            hold()
            return true
        }
    })

    // A picture larger than the square always fills it; a smaller one stays inside it.
    private fun hold() {
        fun held(at: Float, from: Float, to: Float, size: Float) = at.coerceIn(minOf(from, to - size), maxOf(from, to - size))
        left2 = held(left2, frame.left, frame.right, picture.width * scale)
        top2 = held(top2, frame.top, frame.bottom, picture.height * scale)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val side = (minOf(w, h) - Ui.dp(context, 48f)).coerceAtLeast(1f)
        frame.set((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f)
        scale = side / minOf(picture.width, picture.height)
        left2 = frame.centerX() - picture.width * scale / 2f
        top2 = frame.centerY() - picture.height * scale / 2f
        hold()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        // The middle of the fingers that stay down, so lifting one of two does not jump the picture.
        val up = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        var x = 0f
        var y = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == up) continue
            x += event.getX(i)
            y += event.getY(i)
            count++
        }
        if (count == 0) return true
        x /= count
        y /= count
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            left2 += x - lastX
            top2 += y - lastY
            hold()
        }
        lastX = x
        lastY = y
        touching = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        invalidate()
        return true
    }

    private fun drawPicture(canvas: Canvas) {
        matrix2.setScale(scale, scale)
        matrix2.postTranslate(left2, top2)
        canvas.drawBitmap(picture, matrix2, paint)
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = Color.WHITE
        canvas.drawRect(frame, paint)
        drawPicture(canvas)
        // Outside the square the picture is dimmed.
        shade.reset()
        shade.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        shade.addRect(frame, Path.Direction.CCW)
        line.style = Paint.Style.FILL
        line.color = (Ui.PAPER and 0x00FFFFFF) or (0xC4 shl 24)
        canvas.drawPath(shade, line)
        line.style = Paint.Style.STROKE
        if (touching) {
            line.color = 0x66808080
            line.strokeWidth = Ui.dp(context, 1f)
            for (i in 1..2) {
                val x = frame.left + frame.width() * i / 3f
                val y = frame.top + frame.height() * i / 3f
                canvas.drawLine(x, frame.top, x, frame.bottom, line)
                canvas.drawLine(frame.left, y, frame.right, y, line)
            }
        }
        line.color = Ui.INK
        line.strokeWidth = Ui.dp(context, 1f)
        canvas.drawRect(frame, line)
        // Heavier corner marks.
        line.color = Ui.EMBER
        line.strokeWidth = Ui.dp(context, 3f)
        val arm = Ui.dp(context, 22f)
        for ((x, dx) in listOf(frame.left to arm, frame.right to -arm)) {
            for ((y, dy) in listOf(frame.top to arm, frame.bottom to -arm)) {
                canvas.drawLine(x, y, x + dx, y, line)
                canvas.drawLine(x, y, x, y + dy, line)
            }
        }
    }

    // What the square holds, on white, at side x side pixels.
    fun square(side: Int): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.scale(side / frame.width(), side / frame.width())
        canvas.translate(-frame.left, -frame.top)
        drawPicture(canvas)
        return out
    }
}
