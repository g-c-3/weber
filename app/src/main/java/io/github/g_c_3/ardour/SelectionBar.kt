package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

// What a selection menu entry asks for. SEARCH stays in the kind of tab the text was highlighted in.
enum class SelectionAction { SEARCH, COPY, SHARE, ALL, READ, SHIELD, STEALTH }

// Ardour's own menu over highlighted page text (DECISIONS.md 228): one row (Copy, Search, Share, three dots), the dots opening
// Select all, Read aloud, Search in Shield Mode and Search in Stealth Mode. It never takes the focus, so the highlight stays.
class SelectionBar(private val anchor: View, private val onAction: (SelectionAction) -> Unit) {
    private val context: Context = anchor.context
    private val card = LinearLayout(context)
    private val frame = FrameLayout(context)
    private val popup = PopupWindow(frame, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
    private val area = Rect()
    private var shownAt = Rect()

    // Whether the list is open, and where the row was that it came from.
    private var listing = false
    private var below = false
    private var rowRight = 0
    private var rowTop = 0
    private var rowBottom = 0

    // The growing of the list: from the row's size (0) to its own (1).
    private var grown = 1f
    private var growFromWidth = 0
    private var growFromHeight = 0
    private var running: ValueAnimator? = null

    init {
        card.background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 24).toFloat()
            setStroke(Ui.dp(context, 1), Ui.LINE)
        }
        card.elevation = Ui.dp(context, 6).toFloat()
        card.clipToOutline = true
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val fromWidth = minOf(growFromWidth, view.width)
                val fromHeight = minOf(growFromHeight, view.height)
                val width = if (grown >= 1f) view.width else fromWidth + ((view.width - fromWidth) * grown).toInt()
                val height = if (grown >= 1f) view.height else fromHeight + ((view.height - fromHeight) * grown).toInt()
                val top = if (below) 0 else view.height - height
                outline.setRoundRect(view.width - width, top, view.width, top + height, Ui.dp(context, 24).toFloat())
            }
        }
        val edge = Ui.dp(context, 8)
        frame.setPadding(edge, edge, edge, edge)
        frame.clipToPadding = false
        frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        popup.animationStyle = 0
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
            val right = maxOf(0, anchor.rootView.width - width)
            val floor = maxOf(at[1], at[1] + anchor.height - height)
            val x: Int
            val y: Int
            if (listing) {
                // The list grows out of the row it replaces: same right edge, same edge on the highlight's side.
                x = (rowRight - width).coerceIn(0, right)
                y = (if (below) rowTop else rowBottom - height).coerceIn(at[1], floor)
            } else {
                x = (at[0] + area.centerX() - width / 2).coerceIn(0, right)
                // Above the highlight; below its handles when there is no room above.
                below = at[1] + area.top - height < at[1]
                y = (if (below) at[1] + area.bottom + Ui.dp(context, 28) else at[1] + area.top - height).coerceIn(at[1], floor)
                rowRight = x + width
                rowTop = y
                rowBottom = y + height
            }
            val place = Rect(x, y, x + width, y + height)
            if (popup.isShowing) {
                if (place == shownAt) return true
                // A window that moves or resizes while shown is slid there by the system, which looks like a jerk.
                popup.dismiss()
            }
            popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
            shownAt = place
            appear()
            true
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not shown ${e.javaClass.simpleName}")
            false
        }
    }

    // Out of sight until the next `show`, which starts from the row again.
    fun hide() {
        dismiss()
        if (listing) row()
    }

    private fun dismiss() {
        try {
            if (popup.isShowing) popup.dismiss()
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not closed ${e.javaClass.simpleName}")
        }
    }

    // The list unrolls from the size of the row; the row itself only fades in.
    private fun appear() {
        running?.cancel()
        if (listing && growFromHeight > 0) {
            card.alpha = 1f
            grown = 0f
            running = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener {
                    grown = it.animatedValue as Float
                    card.invalidateOutline()
                }
                start()
            }
        } else {
            grown = 1f
            card.invalidateOutline()
            card.alpha = 0f
            card.animate().alpha(1f).setDuration(120L).start()
        }
    }

    private fun row() {
        listing = false
        growFromWidth = 0
        growFromHeight = 0
        card.removeAllViews()
        card.orientation = LinearLayout.HORIZONTAL
        card.addView(entry(null, "Copy", Ui.INK) { onAction(SelectionAction.COPY) })
        card.addView(entry(Icon.SEARCH, "Search", Ui.EMBER) { onAction(SelectionAction.SEARCH) })
        card.addView(entry(null, "Share", Ui.INK) { onAction(SelectionAction.SHARE) })
        card.addView(entry(Icon.DOTS, null, Ui.INK) { swap(::more) }.apply { contentDescription = "More" })
    }

    private fun more() {
        listing = true
        growFromWidth = card.width
        growFromHeight = card.height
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

    // Closed before its contents change, so the old window never shows the new list cut off.
    private fun swap(page: () -> Unit) {
        dismiss()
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
