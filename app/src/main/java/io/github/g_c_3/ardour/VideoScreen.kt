package io.github.g_c_3.ardour

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.RemoteAction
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
    private var holder: ViewGroup? = null // the view that holds the layer: the window's top layer or the screen layout (DECISIONS.md 318)
    private var oldFlags = 0
    private var ratio = Rational(16, 9) // the video's own shape once the page has told it
    private var actions: List<RemoteAction> = emptyList() // the play and pause button while the window is small (DECISIONS.md 273)
    private val controls = PipControls(activity) { list ->
        actions = list
        pipParams(auto = layer != null)
    }

    // The small window opened or closed: its play and pause button comes and goes with it.
    fun pipStart() = controls.start()
    fun pipStop() = controls.stop()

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
        // DECISIONS.md 318: on the window's top layer the video reaches the screen's edge, past the content area that the system fits
        // around the camera cutout. `getDecorView()` is documented to return a View, so the cast is guarded and the screen layout is the fallback.
        val top = if (Prefs.get(activity, Prefs.DIAG_VIDEO_TOP_LAYER, true)) activity.window.decorView as? ViewGroup else null
        val parent = top ?: host
        parent.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        holder = parent
        Trace.log("VIDEO", "layer on ${if (top != null) "window top layer" else "screen layout"}")
        layer = frame
        frame.postDelayed({ traceLayer(frame, view) }, 600)
        EngineAdapter.holdVisible = true
        frame.animate().alpha(1f).setDuration(180).start()
        bars(hidden = true)
        ratio = Rational(16, 9)
        pipParams(auto = true)
        EngineAdapter.videoShape { w, h ->
            if (layer != null && w > 0 && h > 0) {
                // The system accepts shapes from 1:2.39 to 2.39:1 only.
                val shape = w.toDouble() / h
                ratio = if (shape > 2.39) Rational(239, 100) else if (shape < 1 / 2.39) Rational(100, 239) else Rational(w, h)
                pipParams(auto = true)
                Trace.log("PIP", "shape ${w}x$h")
            }
        }
        EngineAdapter.syncFullScreen()
    }

    // DECISIONS.md 319: where the layer and the player view really sit on the screen, read once 0.6 s after the layer opens (numbers only).
    private fun traceLayer(frame: FrameLayout, inner: View) {
        if (layer !== frame) return
        val t0 = System.nanoTime()
        val a = IntArray(2)
        frame.getLocationOnScreen(a)
        val b = IntArray(2)
        inner.getLocationOnScreen(b)
        val decor = activity.window.decorView
        val dm = activity.resources.displayMetrics
        Trace.log(
            "VIDEO",
            "layer mode=${activity.window.attributes.layoutInDisplayCutoutMode} orient=${activity.resources.configuration.orientation} at ${a[0]},${a[1]} ${frame.width}x${frame.height} inner ${b[0]},${b[1]} ${inner.width}x${inner.height} " +
                "pad l=${inner.paddingLeft} t=${inner.paddingTop} r=${inner.paddingRight} b=${inner.paddingBottom} " +
                "decor ${decor.width}x${decor.height} pad l=${decor.paddingLeft} t=${decor.paddingTop} r=${decor.paddingRight} b=${decor.paddingBottom} " +
                "screen=${dm.widthPixels}x${dm.heightPixels} parent=${frame.parent?.javaClass?.simpleName} ms=${(System.nanoTime() - t0) / 1_000_000}"
        )
    }

    // Removes the layer at once; idempotent. The player view goes with it.
    fun hide() {
        val frame = layer ?: return
        layer = null
        frame.animate().cancel()
        (holder ?: host).removeView(frame)
        holder = null
        frame.removeAllViews()
        EngineAdapter.holdVisible = activity.isInPictureInPictureMode // the small window keeps the page counting as visible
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
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (actions.isNotEmpty()) builder.setActions(actions)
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
