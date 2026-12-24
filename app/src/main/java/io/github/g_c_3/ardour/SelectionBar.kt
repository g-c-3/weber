package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

// What a selection menu entry asks for. SEARCH stays in the kind of tab the text was highlighted in.
enum class SelectionAction { SEARCH, COPY, SHARE, ALL, READ, SHIELD, STEALTH }

// Ardour's own menu over highlighted page text (DECISIONS.md 228): one row (Copy, Search, Share, three dots), the dots opening
// Select all, Read aloud, Search in Shield Mode and Search in Stealth Mode. It never takes the focus, so the highlight stays.
// The row and the list each have a window of their own: a shown window that is moved or resized is slid by the system, and a
// new one laid exactly over the old changes without a jerk or a blink.
class SelectionBar(private val anchor: View, private val onAction: (SelectionAction) -> Unit) {
    private val context: Context = anchor.context
    private val area = Rect()

    private class Pane(val card: LinearLayout, val frame: FrameLayout, val popup: PopupWindow, val listing: Boolean) {
        var place = Rect()

        // How far the list has grown from the row's size (0) to its own (1).
        var grown = 1f

        // In the list's window: where the row lies and where the open list lies, in the card's own coordinates. The card is large
        // enough for both, so the shape can be the whole row (it is wider than the list) at one end and the list at the other.
        val from = Rect()
        val to = Rect()

        // A copy of the row's words, lying where the row is, seen only while the list is folding or unfolding.
        var ghost: View? = null
        var down = false
    }

    private var pane: Pane? = null
    private val shown = ArrayList<Pane>()
    private var running: ValueAnimator? = null

    // Where the row is: the list grows out of it and shrinks back into it.
    private var listing = false
    private var below = false
    private var rowRight = 0
    private var rowTop = 0
    private var rowBottom = 0
    private var rowWidth = 0
    private var rowHeight = 0

    // `rect` is the highlighted text, in the page view's own coordinates. False when the menu cannot be shown.
    fun show(rect: Rect): Boolean {
        area.set(rect)
        if (anchor.windowToken == null || !anchor.isShown) return true
        return try {
            val old = pane
            val at = IntArray(2)
            anchor.getLocationInWindow(at)
            val fresh = if (listing) listPane(at) else rowPane(at)
            if (old != null && old.listing == fresh.listing && old.place == fresh.place) return true
            fresh.popup.showAtLocation(anchor, Gravity.NO_GRAVITY, fresh.place.left, fresh.place.top)
            shown.add(fresh)
            pane = fresh
            when {
                old == null -> appear(fresh)
                fresh.listing && !old.listing -> grow(fresh, 0f, 1f, 340L, null)
            }
            if (old != null) {
                // The new window has drawn before the old one under it goes; a moved highlight leaves no copy behind.
                if (old.listing != fresh.listing) anchor.postDelayed({ drop(old) }, 64L) else drop(old)
            }
            true
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not shown ${e.javaClass.simpleName}")
            false
        }
    }

    // Fades out; the next `show` starts from the row again.
    fun hide() {
        stop()
        listing = false
        pane = null
        for (old in shown.toList()) {
            old.card.animate().alpha(0f).setDuration(90L).start()
            anchor.postDelayed({ drop(old) }, 100L)
        }
    }

    // Gone at once, for a page view that is leaving its window.
    fun close() {
        stop()
        listing = false
        pane = null
        for (old in shown.toList()) drop(old)
    }

    private fun drop(old: Pane) {
        shown.remove(old)
        try {
            if (old.popup.isShowing) old.popup.dismiss()
        } catch (e: Exception) {
            Trace.log("ENGINE", "selection menu not closed ${e.javaClass.simpleName}")
        }
    }

    private fun stop() {
        running?.removeAllListeners()
        running?.cancel()
        running = null
    }

    private fun rowPane(at: IntArray): Pane {
        val pane = blank(false)
        row(pane.card)
        pane.frame.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val width = pane.frame.measuredWidth
        val height = pane.frame.measuredHeight
        val x = (at[0] + area.centerX() - width / 2).coerceIn(0, maxOf(0, anchor.rootView.width - width))
        // Above the highlight; below its handles when there is no room above.
        below = at[1] + area.top - height < at[1]
        val y = (if (below) at[1] + area.bottom + Ui.dp(context, 28) else at[1] + area.top - height)
            .coerceIn(at[1], maxOf(at[1], at[1] + anchor.height - height))
        rowRight = x + width
        rowTop = y
        rowBottom = y + height
        rowWidth = pane.card.measuredWidth
        rowHeight = pane.card.measuredHeight
        pane.place = Rect(x, y, x + width, y + height)
        fix(pane, width, height)
        return pane
    }

    // The window gets exactly the measured size. Left to itself it gives the divider line, and so the list, all the width there
    // is: empty space beside the entries, and a fold back to a place the row is not.
    private fun fix(pane: Pane, width: Int, height: Int) {
        pane.card.layoutParams = pane.card.layoutParams.apply { this.width = pane.card.measuredWidth }
        pane.popup.width = width
        pane.popup.height = height
    }

    // The back arrow sits where the row was: at the top of a list that opens downward, at the bottom of one that opens upward.
    private fun listPane(at: IntArray): Pane {
        var down = below
        var pane = blank(true)
        more(pane.card, down)
        pane.frame.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        if (!down && rowBottom - pane.frame.measuredHeight < at[1]) {
            down = true
            pane = blank(true)
            more(pane.card, down)
            pane.frame.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        }
        val listWide = pane.card.measuredWidth
        val listTall = pane.card.measuredHeight
        val edge = Ui.dp(context, 8)
        // Both in the app window's coordinates. Near a screen edge the list cannot share the row's right edge.
        val rowLeft = rowRight - edge - rowWidth
        val rowStart = rowTop + edge
        val left = (rowLeft + rowWidth - listWide).coerceIn(edge, maxOf(edge, anchor.rootView.width - edge - listWide))
        val top = (if (down) rowStart else rowStart + rowHeight - listTall).coerceIn(at[1] + edge, maxOf(at[1] + edge, at[1] + anchor.height - edge - listTall))
        val both = Rect(left, top, left + listWide, top + listTall).apply { union(rowLeft, rowStart, rowLeft + rowWidth, rowStart + rowHeight) }
        pane.from.set(rowLeft - both.left, rowStart - both.top, rowLeft - both.left + rowWidth, rowStart - both.top + rowHeight)
        pane.to.set(left - both.left, top - both.top, left - both.left + listWide, top - both.top + listTall)
        pane.down = down
        // The entries keep the list's own width and place inside the larger card.
        for (i in 0 until pane.card.childCount) {
            val child = pane.card.getChildAt(i)
            child.layoutParams = (child.layoutParams as LinearLayout.LayoutParams).apply {
                width = listWide
                leftMargin = pane.to.left
            }
        }
        pane.card.setPadding(0, pane.to.top + pane.card.paddingTop, 0, both.height() - pane.to.bottom + pane.card.paddingBottom)
        pane.card.layoutParams = pane.card.layoutParams.apply {
            width = both.width()
            height = both.height()
        }
        pane.popup.width = both.width() + 2 * edge
        pane.popup.height = both.height() + 2 * edge
        pane.place = Rect(both.left - edge, both.top - edge, both.right + edge, both.bottom + edge)
        val ghost = LinearLayout(context)
        row(ghost)
        ghost.visibility = View.GONE
        ghost.elevation = pane.card.elevation + 1f
        val lies = FrameLayout.LayoutParams(rowWidth, rowHeight)
        lies.leftMargin = pane.from.left
        lies.topMargin = pane.from.top
        pane.frame.addView(ghost, lies)
        pane.ghost = ghost
        return pane
    }

    private fun blank(list: Boolean): Pane {
        val card = LinearLayout(context)
        val frame = FrameLayout(context)
        val popup = PopupWindow(frame, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false)
        val pane = Pane(card, frame, popup, list)
        val radius = Ui.dp(context, 24).toFloat()
        card.background = Shape(pane, radius)
        card.elevation = Ui.dp(context, 6).toFloat()
        card.clipToOutline = true
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(shape(pane, view.width, view.height), radius)
            }
        }
        val edge = Ui.dp(context, 8)
        frame.setPadding(edge, edge, edge, edge)
        frame.clipToPadding = false
        frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        popup.animationStyle = 0
        return pane
    }

    // The first showing: the row fades in and settles to its size.
    private fun appear(pane: Pane) {
        pane.card.alpha = 0f
        pane.card.scaleX = 0.92f
        pane.card.scaleY = 0.92f
        pane.card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(ease()).start()
    }

    // The part of the card in use: from the row's place (0) to the list's (1). The row's own card is used whole.
    private fun shape(pane: Pane, fullWidth: Int, fullHeight: Int): Rect {
        if (!pane.listing || pane.to.isEmpty) return Rect(0, 0, fullWidth, fullHeight)
        fun between(start: Int, end: Int) = start + ((end - start) * pane.grown).toInt()
        val a = pane.from
        val b = pane.to
        return Rect(between(a.left, b.left), between(a.top, b.top), between(a.right, b.right), between(a.bottom, b.bottom))
    }

    private inner class Shape(private val pane: Pane, private val radius: Float) : Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG)
        private val at = RectF()

        override fun draw(canvas: Canvas) {
            fill.color = Ui.CARD
            line.color = Ui.LINE
            line.style = Paint.Style.STROKE
            line.strokeWidth = Ui.dp(context, 1).toFloat()
            at.set(shape(pane, bounds.width(), bounds.height()))
            canvas.drawRoundRect(at, radius, radius, fill)
            at.inset(line.strokeWidth / 2f, line.strokeWidth / 2f)
            canvas.drawRoundRect(at, radius, radius, line)
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    // The list unrolls from the row, or rolls back into it, its entries fading with it.
    private fun grow(pane: Pane, from: Float, to: Float, time: Long, after: (() -> Unit)?) {
        stop()
        // The row's words and the list's cross over while the shape changes, so it is never empty.
        fun step(value: Float) {
            pane.grown = value
            pane.card.invalidateOutline()
            pane.card.background.invalidateSelf()
            val entries = ((value - 0.25f) / 0.65f).coerceIn(0f, 1f)
            val drift = (1f - value) * Ui.dp(context, 8) * (if (pane.down) -1f else 1f)
            for (i in 0 until pane.card.childCount) {
                pane.card.getChildAt(i).alpha = entries
                pane.card.getChildAt(i).translationY = drift
            }
            val row = (1f - value / 0.45f).coerceIn(0f, 1f)
            pane.ghost?.alpha = row
            pane.ghost?.visibility = if (row > 0f) View.VISIBLE else View.GONE
        }
        step(from)
        running = ValueAnimator.ofFloat(from, to).apply {
            duration = time
            // The first frames of a new window are lost while it is drawn: nothing moves until then.
            startDelay = 32L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { step(it.animatedValue as Float) }
            if (after != null) {
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = after()
                })
            }
            start()
        }
    }

    // Fast to leave, long to settle.
    private fun ease() = PathInterpolator(0.2f, 0f, 0f, 1f)

    private fun row(card: LinearLayout) {
        card.orientation = LinearLayout.HORIZONTAL
        val end = Ui.dp(context, 6)
        card.setPadding(end, 0, end, 0)
        card.addView(entry(null, "Copy", Ui.INK) { onAction(SelectionAction.COPY) })
        card.addView(entry(Icon.SEARCH, "Search", Ui.EMBER) { onAction(SelectionAction.SEARCH) })
        card.addView(entry(null, "Share", Ui.INK) { onAction(SelectionAction.SHARE) })
        card.addView(entry(Icon.DOTS, null, Ui.INK) { open() }.apply {
            contentDescription = "More"
            minimumWidth = 0
            setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 14), 0)
        })
    }

    private fun more(card: LinearLayout, down: Boolean) {
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 4))
        val arrow = wide(entry(Icon.BACK, null, Ui.INK) { back() }.apply { contentDescription = "Back" })
        val line = View(context).apply { setBackgroundColor(Ui.LINE) }
        val thin = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 1))
        if (down) {
            card.addView(arrow)
            card.addView(line, thin)
        }
        card.addView(wide(entry(null, "Select all", Ui.INK) {
            onAction(SelectionAction.ALL)
            back()
        }))
        card.addView(wide(entry(null, "Read aloud", Ui.INK) { onAction(SelectionAction.READ) }))
        card.addView(wide(entry(null, "Search in Shield Mode", Ui.INK) { onAction(SelectionAction.SHIELD) }))
        card.addView(wide(entry(null, "Search in Stealth Mode", Ui.INK) { onAction(SelectionAction.STEALTH) }))
        if (!down) {
            card.addView(line, thin)
            card.addView(arrow)
        }
    }

    private fun open() {
        if (running?.isStarted == true) return
        listing = true
        show(Rect(area))
    }

    private fun back() {
        val list = pane ?: return
        if (!list.listing || running?.isStarted == true) return
        grow(list, 1f, 0f, 300L) {
            listing = false
            show(Rect(area))
        }
    }

    private fun wide(view: View) = view.apply {
        setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 24), 0)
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
            // The dots are a thin column: a square box would leave a hole on both sides of them.
            addView(Sign(context, icon, color), LinearLayout.LayoutParams(if (icon == Icon.DOTS) Ui.dp(context, 6) else size, size))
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
            val s = height.toFloat()
            when (icon) {
                Icon.SEARCH -> {
                    paint.style = Paint.Style.STROKE
                    canvas.drawCircle(s * 0.42f, s * 0.42f, s * 0.28f, paint)
                    canvas.drawLine(s * 0.63f, s * 0.63f, s * 0.86f, s * 0.86f, paint)
                }
                Icon.DOTS -> {
                    paint.style = Paint.Style.FILL
                    for (y in floatArrayOf(0.2f, 0.5f, 0.8f)) canvas.drawCircle(width * 0.5f, s * y, s * 0.09f, paint)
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
