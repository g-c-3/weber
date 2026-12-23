package io.github.g_c_3.ardour

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

// What a selection menu entry asks for. SEARCH stays in the kind of tab the text was highlighted in.
enum class SelectionAction { SEARCH, COPY, SHARE, ALL, READ, SHIELD, STEALTH }

// Ardour's own menu over highlighted page text (DECISIONS.md 228): one row (Search, Copy, Share, three dots), the dots opening
// Select all, Read aloud, Search in Shield Mode and Search in Stealth Mode. It never takes the focus, so the highlight stays.
class SelectionBar(private val anchor: View, private val onAction: (SelectionAction) -> Unit) {
    private val context: Context = anchor.context
    private val card = LinearLayout(context)
    private val frame = FrameLayout(context)
    private val popup = PopupWindow(frame, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
    private val area = Rect()

    init {
        card.background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 24).toFloat()
            setStroke(Ui.dp(context, 1), Ui.LINE)
        }
        card.elevation = Ui.dp(context, 6).toFloat()
        card.clipToOutline = true
        val edge = Ui.dp(context, 8)
        frame.setPadding(edge, edge, edge, edge)
        frame.clipToPadding = false
        frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        row()
    }

    // `rect` is the highlighted text, in the page view's own coordinates. False when the menu cannot be shown.
    fun show(rect: Rect): Boolean {
        area.set(rect)
        if (anchor.windowToken == null || !anchor.isShown) return true
        return try {
            frame.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val width = frame.measuredWidth
            val height = frame.measuredHeight
            val at = IntArray(2)
            anchor.getLocationInWindow(at)
            val x = (at[0] + area.centerX() - width / 2).coerceIn(0, maxOf(0, anchor.rootView.width - width))
            // Above the highlight; below its handles when there is no room above.
            var y = at[1] + area.top - height
            if (y < at[1]) y = at[1] + area.bottom + Ui.dp(context, 28)
            y = y.coerceIn(at[1], maxOf(at[1], at[1] + anchor.height - height))
            if (popup.isShowing) {
                popup.update(x, y, width, height)
            } else {
                popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
                card.alpha = 0f
                card.scaleX = 0.92f
                card.scaleY = 0.92f
                card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).start()
            }
            true
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not shown ${e.javaClass.simpleName}")
            false
        }
    }

    // Out of sight until the next `show`.
    fun hide() {
        try {
            if (popup.isShowing) popup.dismiss()
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not closed ${e.javaClass.simpleName}")
        }
    }

    private fun row() {
        card.removeAllViews()
        card.orientation = LinearLayout.HORIZONTAL
        card.addView(entry(Icon.SEARCH, "Search", Ui.EMBER) { onAction(SelectionAction.SEARCH) })
        card.addView(entry(null, "Copy", Ui.INK) { onAction(SelectionAction.COPY) })
        card.addView(entry(null, "Share", Ui.INK) { onAction(SelectionAction.SHARE) })
        card.addView(entry(Icon.DOTS, null, Ui.INK) { swap(::more) }.apply { contentDescription = "More" })
    }

    private fun more() {
        card.removeAllViews()
        card.orientation = LinearLayout.VERTICAL
        card.addView(wide(entry(null, "Select all", Ui.INK) {
            onAction(SelectionAction.ALL)
            swap(::row)
        }))
        card.addView(wide(entry(null, "Read aloud", Ui.INK) { onAction(SelectionAction.READ) }))
        card.addView(wide(entry(null, "Search in Shield Mode", Ui.INK) { onAction(SelectionAction.SHIELD) }))
        card.addView(wide(entry(null, "Search in Stealth Mode", Ui.INK) { onAction(SelectionAction.STEALTH) }))
        card.addView(View(context).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 1)))
        card.addView(wide(entry(Icon.BACK, null, Ui.INK) { swap(::row) }.apply { contentDescription = "Back" }))
    }

    private fun swap(page: () -> Unit) {
        page()
        show(Rect(area))
    }

    private fun wide(view: View) = view.apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun entry(icon: Icon?, label: String?, color: Int, tap: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Ui.dp(context, 48)
        minimumWidth = Ui.dp(context, 48)
        val side = Ui.dp(context, 14)
        setPadding(side, 0, side, 0)
        background = RippleDrawable(ColorStateList.valueOf(Ui.accentA(48)), null, ColorDrawable(-1))
        isClickable = true
        isFocusable = true
        setOnClickListener { tap() }
        if (icon != null) {
            val size = Ui.dp(context, 20)
            addView(Sign(context, icon, color), LinearLayout.LayoutParams(size, size))
        }
        if (label != null) {
            addView(TextView(context).apply {
                text = label
                textSize = 15f
                setTextColor(color)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                if (icon != null) setPadding(Ui.dp(context, 8), 0, 0, 0)
            })
        }
    }

    private enum class Icon { SEARCH, DOTS, BACK }

    // `ink`, not `color`: inside the paint's block that name would be the paint's own colour.
    private class Sign(context: Context, private val icon: Icon, ink: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            strokeWidth = Ui.dp(context, 2f)
            strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            val s = width.toFloat()
            when (icon) {
                Icon.SEARCH -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawCircle(s * 0.42f, s * 0.42f, s * 0.28f, paint)
                    canvas.drawLine(s * 0.63f, s * 0.63f, s * 0.86f, s * 0.86f, paint)
                }
                Icon.DOTS -> {
                    paint.style = Paint.Style.FILL
                    for (y in floatArrayOf(0.2f, 0.5f, 0.8f)) canvas.drawCircle(s * 0.5f, s * y, s * 0.09f, paint)
                }
                Icon.BACK -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(s * 0.14f, s * 0.5f, s * 0.86f, s * 0.5f, paint)
                    canvas.drawLine(s * 0.14f, s * 0.5f, s * 0.44f, s * 0.2f, paint)
                    canvas.drawLine(s * 0.14f, s * 0.5f, s * 0.44f, s * 0.8f, paint)
                }
            }
        }
    }
}
