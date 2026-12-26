package io.github.g_c_3.ardour

import android.app.Activity
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView

// Every card that pops up opens in the middle of the screen and comes and goes the same way (DECISIONS.md 357): it grows in with
// a small spring, and leaves by shrinking and fading, after the pressed button has been seen to press.
object CardMotion {
    private const val PRESS_SEEN_MS = 100L
    private const val OUT_MS = 180L

    // `fade` are the views that fade (the dimmed backdrop, and the card when it is not inside it); `card` also grows.
    fun enter(card: View, vararg fade: View) {
        for (view in fade) {
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator()).start()
        }
        card.scaleX = 0.88f
        card.scaleY = 0.88f
        card.animate().scaleX(1f).scaleY(1f).setDuration(420L).setInterpolator(SpringInterpolator()).start()
    }

    // `wait` is false when the caller has already let the press be seen. `then` runs once the card has gone.
    fun exit(card: View?, vararg fade: View, wait: Boolean = true, then: () -> Unit) {
        val delay = if (wait) PRESS_SEEN_MS else 0L
        card?.animate()?.scaleX(0.9f)?.scaleY(0.9f)?.setStartDelay(delay)?.setDuration(OUT_MS)
            ?.setInterpolator(AccelerateInterpolator())?.start()
        fade.forEachIndexed { index, view ->
            val out = view.animate().alpha(0f).setStartDelay(delay).setDuration(OUT_MS).setInterpolator(AccelerateInterpolator())
            if (index == 0) out.withEndAction(then)
            out.start()
        }
    }

    // A card is never wider than a phone held upright: on its side it stays compact in the middle.
    fun width(activity: Activity): Int =
        minOf(activity.resources.displayMetrics.widthPixels - Ui.dp(activity, 32), Ui.dp(activity, 448))

    // Puts `card` in the middle of `backdrop`: it scrolls when taller than the room, stays above a keyboard, glides when the
    // room changes, and a tap beside it runs `outside`.
    fun centre(activity: Activity, backdrop: FrameLayout, card: View, outside: () -> Unit) {
        val margin = Ui.dp(activity, 16)
        val room = FrameLayout(activity).apply {
            isClickable = true
            setOnClickListener { outside() }
            clipChildren = false
            clipToPadding = false
            setPadding(margin, margin, margin, margin)
            addView(card, FrameLayout.LayoutParams(width(activity), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        card.addOnLayoutChangeListener { view, _, top, _, _, _, oldTop, _, oldBottom ->
            if (oldBottom > 0 && top != oldTop) {
                view.translationY = (oldTop - top).toFloat()
                view.animate().translationY(0f).setStartDelay(0L).setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
            }
        }
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(room, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // Where the window does not shrink for the keyboard by itself, the room does.
        if (Build.VERSION.SDK_INT >= 30) {
            backdrop.setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(0, 0, 0, insets.getInsets(WindowInsets.Type.ime()).bottom)
                insets
            }
        }
        backdrop.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        backdrop.requestApplyInsets()
    }
}
