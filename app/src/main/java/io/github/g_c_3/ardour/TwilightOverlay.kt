package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.view.View

// A colour layer over the screen that lets every touch through and fades in and out (DECISIONS.md 207, 210). Twilight is the
// warm orange one over web pages; Night mode is the black one that dims the whole screen. `percent` is 0 (off) to 100: the layer's
// opacity grows in a line from nothing to `maxAlpha`.
class TwilightOverlay(context: Context, tint: Int = ORANGE, private val maxAlpha: Float = 0.135f) : View(context) {
    private var shown = 0

    init {
        setBackgroundColor(tint)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
        visibility = GONE
    }

    // `instant`: no fade, for a preview that follows a finger.
    fun setPercent(percent: Int, instant: Boolean = false) {
        val p = percent.coerceIn(0, 100)
        if (p == shown) return
        shown = p
        val target = maxAlpha * p / 100f
        animate().cancel()
        if (p > 0) visibility = VISIBLE
        if (instant || !ValueAnimator.areAnimatorsEnabled()) {
            alpha = target
            if (p == 0) visibility = GONE
            return
        }
        animate().alpha(target).setDuration(260L).withEndAction { if (shown == 0) visibility = GONE }.start()
    }

    companion object {
        // A fixed warm orange, not the accent: the tint must not change with the accent colour.
        val ORANGE: Int = Color.rgb(255, 138, 26)

        // Night mode: black. 100% is the strength the first scale showed at 88% (DECISIONS.md 213); Twilight's 100% is the one it showed at 30%.
        fun night(context: Context) = TwilightOverlay(context, Color.BLACK, 0.81f)
    }
}
