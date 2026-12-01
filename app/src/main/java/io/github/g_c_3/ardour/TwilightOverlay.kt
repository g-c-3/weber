package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.view.View

// The Twilight tint: a warm orange layer over the page, from faint (strength 1) to strong (10), that fades in and out and lets
// every touch through (DECISIONS.md 207). It is shown over web pages only.
class TwilightOverlay(context: Context) : View(context) {
    private var shown = 0

    init {
        setBackgroundColor(TINT)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
        visibility = GONE
    }

    fun setStrength(strength: Int) {
        val s = strength.coerceIn(0, 10)
        if (s == shown) return
        shown = s
        val target = if (s == 0) 0f else 0.08f + 0.37f * (s / 10f)
        animate().cancel()
        if (s > 0) visibility = VISIBLE
        val ms = if (ValueAnimator.areAnimatorsEnabled()) 260L else 0L
        animate().alpha(target).setDuration(ms).withEndAction { if (shown == 0) visibility = GONE }.start()
    }

    private companion object {
        // A fixed warm orange, not the accent: the tint must not change with the accent colour.
        val TINT: Int = Color.rgb(255, 138, 26)
    }
}
