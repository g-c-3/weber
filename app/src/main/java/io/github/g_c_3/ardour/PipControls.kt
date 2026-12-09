package io.github.g_c_3.ardour

import android.app.Activity
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper

// The play and pause button of the small video window (DECISIONS.md 273). One system-drawn button: a tap sends a broadcast that
// only this app receives, and the page's playing video is toggled by `PipScript`. The icon follows the video's play state, read
// once a second while the window is small (words only, nothing else is read). A failure leaves the window as it was without a
// button. The platform path cannot be tried here: its calls and failures are traced (NOTES.md 52).
class PipControls(private val activity: Activity, private val onActions: (List<RemoteAction>) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var playing = true
    private var receiver: BroadcastReceiver? = null

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            EngineAdapter.pipPlayState { word -> apply(word) }
            handler.postDelayed(this, 1000)
        }
    }

    fun start() {
        if (running) return
        running = true
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION) return
                Trace.log("PIP", "button tap")
                EngineAdapter.pipToggle { word ->
                    Trace.log("PIP", "toggle -> $word")
                    apply(word?.substringBefore(':'))
                }
            }
        }
        try {
            val filter = IntentFilter(ACTION)
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
            else activity.registerReceiver(r, filter)
            receiver = r
        } catch (e: Exception) {
            Trace.log("PIP", "receiver failed ${e.javaClass.simpleName}")
        }
        publish()
        handler.postDelayed(poll, 400)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(poll)
        try { receiver?.let { activity.unregisterReceiver(it) } } catch (e: Exception) { /* already gone */ }
        receiver = null
        onActions(emptyList())
    }

    // Takes the page's answer ("playing", "paused" or "none"); the button is rebuilt only when the state changed.
    private fun apply(word: String?) {
        if (!running) return
        val now = when (word) {
            "playing" -> true
            "paused" -> false
            else -> return
        }
        if (now == playing) return
        playing = now
        Trace.log("PIP", "button state playing=$now")
        publish()
    }

    private fun publish() {
        try {
            val title = if (playing) "Pause" else "Play"
            val intent = Intent(ACTION).setPackage(activity.packageName)
            val pending = PendingIntent.getBroadcast(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            onActions(listOf(RemoteAction(Icon.createWithBitmap(mark(playing)), title, title, pending)))
        } catch (e: Exception) {
            Trace.log("PIP", "button failed ${e.javaClass.simpleName}")
        }
    }

    companion object {
        const val ACTION = "io.github.g_c_3.ardour.PIP_TOGGLE"

        // White mark with softened corners, drawn at 96 px: two bars to pause, a triangle to play (nudged right to look centred).
        private fun mark(playing: Boolean): Bitmap {
            val size = 96
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            if (playing) {
                canvas.drawRoundRect(RectF(24f, 14f, 40f, 82f), 5f, 5f, paint)
                canvas.drawRoundRect(RectF(56f, 14f, 72f, 82f), 5f, 5f, paint)
            } else {
                paint.pathEffect = CornerPathEffect(8f)
                val path = Path().apply {
                    moveTo(27f, 14f)
                    lineTo(27f, 82f)
                    lineTo(79f, 48f)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            return bmp
        }
    }
}
