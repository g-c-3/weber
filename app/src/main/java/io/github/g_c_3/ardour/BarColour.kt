package io.github.g_c_3.ardour

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.view.PixelCopy
import android.view.View
import android.view.Window

// The colour an app window's page shows along its top edge (DECISIONS.md 336): one row of the window's own pixels, reduced to
// the colour seen most. Only that colour is kept.
object BarColour {
    private const val SAMPLES = 64

    // `dim` is how much a shade over the page darkens it (0 to 1); it is taken out again.
    fun read(window: Window, page: View, handler: Handler, dim: Float, done: (Int) -> Unit) {
        if (page.width <= 0 || page.height <= 4) return
        val at = IntArray(2)
        page.getLocationInWindow(at)
        val row = Rect(at[0], at[1] + 2, at[0] + page.width, at[1] + 3)
        val pixels = Bitmap.createBitmap(SAMPLES, 1, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, row, pixels, { result ->
                if (result == PixelCopy.SUCCESS) done(mostSeen(pixels, dim)) else Trace.log("APP", "bar read failed code=$result")
                pixels.recycle()
            }, handler)
        } catch (e: IllegalArgumentException) {
            // A window that has no surface yet.
            Trace.log("APP", "bar read failed ${e.javaClass.simpleName}")
            pixels.recycle()
        }
    }

    private fun mostSeen(pixels: Bitmap, dim: Float): Int {
        val seen = IntArray(SAMPLES) { pixels.getPixel(it, 0) }
        val colour = seen.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: seen[0]
        val keep = (1f - dim).coerceIn(0.5f, 1f)
        fun lift(c: Int) = (c / keep + 0.5f).toInt().coerceAtMost(255)
        return Color.rgb(lift(Color.red(colour)), lift(Color.green(colour)), lift(Color.blue(colour)))
    }
}
