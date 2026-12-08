package io.github.g_c_3.ardour

import android.app.Activity
import android.app.PictureInPictureParams
import android.graphics.Color
import android.os.Build
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout

// Full-screen video (DECISIONS.md 271): the page hands over its player view and it fills the window on black, system bars
// hidden. While it shows, Home or a swipe up leaves into picture-in-picture: from Android 12 by auto-enter, before that by an
// explicit call in `MainActivity.onUserLeaveHint`. The page is told to leave full screen through `EngineAdapter.exitFullscreen`,
// never from here. The window is 16:9 in picture-in-picture: the engine does not give the video's own shape.
class VideoScreen(private val activity: Activity, private val host: FrameLayout) {
    private var layer: FrameLayout? = null
    private var oldFlags = 0
    private var heldW = 0
    private var heldH = 0

    // The page view behind keeps the size it had in full screen while the window turns small: in the trace of 3.2.2 the engine
    // ended full screen as that view shrank (271x117) with the page still in full screen (DECISIONS.md 271). A guess until the next
    // trace; the trace line `VIDEO hold` gives the size held. A growth or a turn (rotation, back to full size) is followed; a shrink to under half the area is not.
    private val follow = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
        val w = right - left
        val h = bottom - top
        if (layer != null && w.toLong() * h * 2 > heldW.toLong() * heldH) hold(w, h)
    }

    private fun hold(w: Int, h: Int) {
        val page = host.getChildAt(0) ?: return
        if (w <= 0 || h <= 0 || (w == heldW && h == heldH)) return
        heldW = w
        heldH = h
        page.layoutParams = FrameLayout.LayoutParams(w, h)
        Trace.log("VIDEO", "hold ${w}x$h")
    }

    val showing: Boolean get() = layer != null

    fun show(view: View) {
        hide()
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            alpha = 0f
        }
        (view.parent as? ViewGroup)?.removeView(view)
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        host.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        layer = frame
        hold(host.width, host.height)
        host.addOnLayoutChangeListener(follow)
        frame.animate().alpha(1f).setDuration(180).start()
        bars(hidden = true)
        pipParams(auto = true)
    }

    // Removes the layer at once; idempotent. The player view goes with it.
    fun hide() {
        val frame = layer ?: return
        layer = null
        frame.animate().cancel()
        host.removeView(frame)
        frame.removeAllViews()
        host.removeOnLayoutChangeListener(follow)
        heldW = 0
        heldH = 0
        host.getChildAt(0)?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        bars(hidden = false)
        pipParams(auto = false)
    }

    // Asked on every Android version when the user leaves: the auto-enter of Android 12 did not start it on a phone with Android 15
    // (trace of 3.2.0, DECISIONS.md 271).
    fun enterPip() {
        if (layer == null || activity.isInPictureInPictureMode) return
        try {
            activity.enterPictureInPictureMode(params(false))
            Trace.log("PIP", "enter")
        } catch (e: Exception) {
            Trace.log("PIP", "enter failed ${e.javaClass.simpleName}")
        }
    }

    private fun params(auto: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto)
        return builder.build()
    }

    private fun pipParams(auto: Boolean) {
        try {
            activity.setPictureInPictureParams(params(auto))
        } catch (e: Exception) {
            Trace.log("PIP", "params failed ${e.javaClass.simpleName}")
        }
    }

    @Suppress("DEPRECATION")
    private fun bars(hidden: Boolean) {
        val window = activity.window
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            if (hidden) {
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else {
                controller.show(WindowInsets.Type.systemBars())
            }
        } else {
            val decor = window.decorView
            if (hidden) {
                oldFlags = decor.systemUiVisibility
                decor.systemUiVisibility = oldFlags or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else {
                decor.systemUiVisibility = oldFlags
            }
        }
    }
}
