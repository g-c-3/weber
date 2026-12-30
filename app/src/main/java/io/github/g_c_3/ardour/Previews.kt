package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors

// The previews of the Downloads rows (DECISIONS.md 390): made off the screen's thread, one at a time, and kept in memory only.
// Everything but the making runs on the screen's thread.
internal class Previews(context: Context) {
    private val context = context.applicationContext
    private val side = Ui.dp(context, 40)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val kept = object : LruCache<String, Bitmap>(ROOM) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val none = HashSet<String>() // the files the phone made nothing of: not tried again on every redraw
    private val waiting = HashMap<String, (Bitmap) -> Unit>() // the newest row that wants each picture being made

    // Hands `take` the picture of a finished picture or video, now or when it is made; nothing for any other row.
    fun show(item: Downloads.Item, take: (Bitmap) -> Unit) {
        if (item.state != Downloads.State.DONE) return
        val kind = FileKind.of(item.name)
        if (kind != FileKind.PICTURE && kind != FileKind.VIDEO) return
        val key = "${item.key}:${item.total}:${item.whenMs}"
        val ready = kept.get(key)
        if (ready != null) {
            take(ready)
            return
        }
        if (key in none || waiting.put(key, take) != null) return
        worker.execute {
            val made = Downloads.preview(context, item, side)?.let { square(it) }
            main.post {
                val wanting = waiting.remove(key)
                if (made == null) {
                    none.add(key)
                } else {
                    kept.put(key, made)
                    wanting?.invoke(made)
                }
            }
        }
    }

    fun close() {
        worker.shutdownNow()
        waiting.clear()
        kept.evictAll()
    }

    // The middle of the picture, at the tile's own size.
    private fun square(picture: Bitmap): Bitmap? = try {
        val source = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
        val cut = minOf(source.width, source.height)
        val from = Rect((source.width - cut) / 2, (source.height - cut) / 2, (source.width + cut) / 2, (source.height + cut) / 2)
        val made = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(made).drawBitmap(source, from, Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        made
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "preview not cut ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val ROOM = 8 * 1024 * 1024
    }
}
