package io.github.g_c_3.ardour

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.security.SecureRandom

// View, Copy and Share of a held picture (DECISIONS.md 391). One picture at a time is kept for other apps to read: from a normal
// tab as a file in the app's cache, replaced by the next; from a Shield or Stealth tab in memory only, never written, and no
// longer readable once that tab is closed or has left the mode.
object PictureShare {
    private class Private(val path: String, val bytes: ByteArray, val type: String, val alive: () -> Boolean)

    @Volatile private var hidden: Private? = null

    private fun folder(context: Context) = File(context.cacheDir, "picture")

    private fun say(words: String) {
        Downloads.onResult?.invoke(words)
    }

    // Whether the tab the picture was held in is a Shield or Stealth one, as a check that stays true only while it is.
    private fun privacy(): (() -> Boolean)? {
        val tab = EngineAdapter.activeTab() ?: return null
        if (!tab.shield && !tab.stealth) return null
        return { (tab.shield || tab.stealth) && EngineAdapter.tabs.any { it === tab } }
    }

    private fun keep(context: Context, name: String, bytes: ByteArray, type: String, alive: (() -> Boolean)?): Uri? = try {
        val random = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        folder(context).deleteRecursively()
        hidden = null
        if (alive != null) hidden = Private("$random/$name", bytes, type, alive)
        else File(folder(context), random).apply { mkdirs() }.let { File(it, name).writeBytes(bytes) }
        Uri.Builder().scheme("content").authority(context.packageName + ".pictures").appendPath(random).appendPath(name).build()
    } catch (e: Exception) {
        Trace.log("PICTURE", "keep failed ${e.javaClass.simpleName}")
        null
    }

    // The bytes of a private picture for this address, or null; a picture whose tab is gone is dropped here.
    internal fun privateBytes(uri: Uri): Pair<ByteArray, String>? {
        val p = hidden ?: return null
        if (p.path != uri.pathSegments.joinToString("/")) return null
        if (!try { p.alive() } catch (e: Exception) { false }) {
            hidden = null
            Trace.log("PICTURE", "private picture dropped, its tab is gone")
            return null
        }
        return p.bytes to p.type
    }

    internal fun file(context: Context, uri: Uri): File? {
        val parts = uri.pathSegments
        if (parts.size != 2) return null
        val found = File(File(folder(context), parts[0]), parts[1])
        return found.takeIf { it.isFile && it.canonicalPath.startsWith(folder(context).canonicalPath + File.separator) }
    }

    private fun fetch(activity: Activity, picture: Downloads.Offer, done: (ByteArray, String) -> Unit) {
        Downloads.fetchPicture(picture) { bytes, type ->
            if (activity.isDestroyed) return@fetchPicture
            if (bytes == null) say("Couldn't get the picture") else done(bytes, type)
        }
    }

    fun copy(activity: Activity, picture: Downloads.Offer) {
        val alive = privacy()
        fetch(activity, picture) { bytes, type -> copyBytes(activity, picture.name, bytes, type, alive) }
    }

    fun share(activity: Activity, picture: Downloads.Offer) {
        val alive = privacy()
        fetch(activity, picture) { bytes, type -> shareBytes(activity, picture.name, bytes, type, alive) }
    }

    private fun copyBytes(activity: Activity, name: String, bytes: ByteArray, type: String, alive: (() -> Boolean)?) {
        val uri = keep(activity, name, bytes, type, alive)
        try {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newUri(activity.contentResolver, name, uri!!))
            Trace.log("PICTURE", "copied private=${alive != null}")
            // Android 13 and newer shows its own confirmation.
            if (Build.VERSION.SDK_INT < 33) say("Picture copied")
        } catch (e: Exception) {
            Trace.log("PICTURE", "copy failed ${e.javaClass.simpleName}")
            say("Couldn't copy the picture")
        }
    }

    private fun shareBytes(activity: Activity, name: String, bytes: ByteArray, type: String, alive: (() -> Boolean)?) {
        val uri = keep(activity, name, bytes, type, alive)
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                this.type = type
                putExtra(Intent.EXTRA_STREAM, uri!!)
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, null))
            Trace.log("PICTURE", "shared private=${alive != null}")
        } catch (e: Exception) {
            Trace.log("PICTURE", "share failed ${e.javaClass.simpleName}")
            say("Couldn't share the picture")
        }
    }

    // The picture on its own dark screen: pinch to zoom, drag, double tap to fit; Back closes.
    fun view(activity: Activity, picture: Downloads.Offer, save: () -> Unit) {
        val alive = privacy()
        fun dp(n: Int) = Ui.dp(activity, n)
        fun words(value: String, size: Float, color: Int) = TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        fun pill(value: String, fill: Int, ink: Int, tap: () -> Unit) = words(value, 15f, ink).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(28).toFloat() }
            setOnClickListener { tap() }
        }
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar)
        val zoom = ZoomView(activity)
        val state = words("Loading\u2026", 14f, Color.LTGRAY).apply { gravity = Gravity.CENTER }
        val buttons = LinearLayout(activity).apply { setPadding(dp(16), dp(10), dp(16), dp(16)) }
        val top = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(16), dp(8))
            addView(words("\u2715", 20f, Color.WHITE).apply {
                gravity = Gravity.CENTER
                contentDescription = "Close"
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(words(picture.name, 16f, Color.WHITE))
                addView(words(picture.host, 12f, Color.GRAY))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            addView(top)
            addView(state, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(zoom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons)
        }
        dialog.setContentView(root)
        dialog.window?.let {
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            // A Shield tab's screenshot block covers this window too.
            if (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) it.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.show()
        fetch(activity, picture) { bytes, type ->
            if (!dialog.isShowing) return@fetch
            fun add(view: TextView) {
                buttons.addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (buttons.childCount == 0) 0 else dp(10) })
            }
            add(pill("Save", Ui.EMBER, Ui.ON_ACCENT) { dialog.dismiss(); save() })
            add(pill("Copy", 0xFF2C2D34.toInt(), Color.WHITE) { copyBytes(activity, picture.name, bytes, type, alive) })
            add(pill("Share", 0xFF2C2D34.toInt(), Color.WHITE) { shareBytes(activity, picture.name, bytes, type, alive) })
            Thread {
                val drawn = try {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                        val longest = maxOf(info.size.width, info.size.height)
                        if (longest > 4096) decoder.setTargetSampleSize((longest + 4095) / 4096)
                    }
                } catch (e: Throwable) {
                    null
                }
                Trace.log("PICTURE", "view decoded=${drawn != null}")
                zoom.post {
                    if (drawn == null) state.text = "This picture can't be shown here"
                    else {
                        state.visibility = View.GONE
                        zoom.picture = drawn
                    }
                }
            }.start()
        }
    }

    private class ZoomView(context: Context) : View(context) {
        var picture: Drawable? = null
            set(value) {
                field = value
                value?.callback = this
                (value as? Animatable)?.start()
                invalidate()
            }
        private var scale = 1f
        private var moveX = 0f
        private var moveY = 0f
        private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val next = (scale * detector.scaleFactor).coerceIn(1f, 8f)
                val grown = next / scale
                val fromX = detector.focusX - width / 2f
                val fromY = detector.focusY - height / 2f
                moveX = fromX - (fromX - moveX) * grown
                moveY = fromY - (fromY - moveY) * grown
                scale = next
                settle()
                return true
            }
        })
        private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                moveX -= distanceX
                moveY -= distanceY
                settle()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                scale = if (scale > 1f) 1f else 2.5f
                moveX = 0f
                moveY = 0f
                invalidate()
                return true
            }
        })

        // The size that fits the whole picture in the view.
        private fun fitted(): Pair<Float, Float> {
            val d = picture ?: return 0f to 0f
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            val fit = minOf(width.toFloat() / w, height.toFloat() / h)
            return w * fit to h * fit
        }

        private fun settle() {
            val (w, h) = fitted()
            val spareX = maxOf(0f, (w * scale - width) / 2f)
            val spareY = maxOf(0f, (h * scale - height) / 2f)
            moveX = moveX.coerceIn(-spareX, spareX)
            moveY = moveY.coerceIn(-spareY, spareY)
            invalidate()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            pinch.onTouchEvent(event)
            taps.onTouchEvent(event)
            return true
        }

        override fun verifyDrawable(who: Drawable) = who === picture || super.verifyDrawable(who)

        override fun onDraw(canvas: Canvas) {
            val d = picture ?: return
            val (w, h) = fitted()
            val left = (width - w * scale) / 2f + moveX
            val top = (height - h * scale) / 2f + moveY
            d.setBounds(left.toInt(), top.toInt(), (left + w * scale).toInt(), (top + h * scale).toInt())
            d.draw(canvas)
        }
    }
}

// Read-only, not exported: another app reads only the address it was handed with a grant.
class PictureProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? {
        PictureShare.privateBytes(uri)?.let { return it.second }
        val name = uri.lastPathSegment.orEmpty().substringAfterLast('.').lowercase()
        val found = context?.let { PictureShare.file(it, uri) } ?: return null
        val head = found.inputStream().use { input -> ByteArray(16).also { input.read(it) } }
        return when {
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "image/jpeg"
            head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() -> "image/png"
            head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() -> "image/gif"
            head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() -> "image/webp"
            name == "svg" -> "image/svg+xml"
            name == "avif" -> "image/avif"
            else -> "image/*"
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val size = PictureShare.privateBytes(uri)?.first?.size?.toLong() ?: context?.let { PictureShare.file(it, uri) }?.length() ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = Array<Any?>(columns.size) { i ->
            when (columns[i]) {
                OpenableColumns.DISPLAY_NAME -> uri.lastPathSegment
                OpenableColumns.SIZE -> size
                else -> null
            }
        }
        return MatrixCursor(columns).apply { addRow(row) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("read only")
        PictureShare.privateBytes(uri)?.let { (bytes, type) -> return fromMemory(uri, bytes, type) }
        val found = context?.let { PictureShare.file(it, uri) }
        Trace.log("PICTURE", if (found != null) "read file" else "read refused, picture gone")
        if (found == null) throw FileNotFoundException("gone")
        return ParcelFileDescriptor.open(found, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private val reader by lazy { Handler(HandlerThread("picture").apply { start() }.looper) }

    // A Shield or Stealth picture is handed over as a file that exists only in memory: it has a size and can be read from any
    // place, which some apps need and a pipe cannot give. A pipe stays as the fallback.
    private fun fromMemory(uri: Uri, bytes: ByteArray, type: String): ParcelFileDescriptor = try {
        val storage = context!!.getSystemService(StorageManager::class.java)
        val handed = storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, object : ProxyFileDescriptorCallback() {
            override fun onGetSize() = bytes.size.toLong()

            override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
                val count = minOf(size.toLong(), bytes.size - offset).toInt().coerceAtLeast(0)
                if (count > 0) System.arraycopy(bytes, offset.toInt(), data, 0, count)
                return count
            }

            override fun onRelease() {}
        }, reader)
        Trace.log("PICTURE", "read private as memory file bytes=${bytes.size}")
        handed
    } catch (e: Exception) {
        Trace.log("PICTURE", "memory file failed ${e.javaClass.simpleName}, pipe")
        openPipeHelper(uri, type, null, bytes) { out, _, _, _, data ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(out).use { it.write(data!!) }
            } catch (stopped: java.io.IOException) {
                Trace.log("PICTURE", "reader stopped")
            }
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
