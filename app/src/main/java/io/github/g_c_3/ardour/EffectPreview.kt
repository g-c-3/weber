package io.github.g_c_3.ardour

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout

// The preview over a settings screen while a Twilight or Night mode slider is being moved (DECISIONS.md 210): both effects are
// laid over the whole screen at their strengths, the moved one following the finger, so the strength can be judged on the
// screen itself. It fades away shortly after the finger lifts. Touches go through it.
class EffectPreview(context: Context) : FrameLayout(context) {
    private val twilight = TwilightOverlay(context)
    private val night = TwilightOverlay.night(context)
    private val fade = Runnable {
        twilight.setPercent(0)
        night.setPercent(0)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val fill = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addView(twilight, fill)
        addView(night, fill)
    }

    fun begin(twilightPercent: Int, nightPercent: Int) {
        removeCallbacks(fade)
        twilight.setPercent(twilightPercent)
        night.setPercent(nightPercent)
    }

    fun moveTwilight(percent: Int) = twilight.setPercent(percent, true)

    fun moveNight(percent: Int) = night.setPercent(percent, true)

    fun end() {
        removeCallbacks(fade)
        postDelayed(fade, 900L)
    }

    // A short look at both effects as they are: after a site returns to the default.
    fun flash(twilightPercent: Int, nightPercent: Int) {
        begin(twilightPercent, nightPercent)
        end()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(fade)
        super.onDetachedFromWindow()
    }
}
