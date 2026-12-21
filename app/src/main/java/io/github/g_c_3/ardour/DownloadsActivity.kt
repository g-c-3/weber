package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// The files Ardour has saved (DECISIONS.md 323), opened from the menu. Everything is read from the system when the screen opens and
// again every second while a download runs; Ardour keeps no list of its own. Tap a finished file to open it; the icons share, cancel,
// retry or delete.
class DownloadsActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = ConfirmSheet(this) {}
    private lateinit var holder: LinearLayout
    private lateinit var pageHeader: View
    private lateinit var selectBar: LinearLayout
    private lateinit var selectCount: TextView
    private lateinit var undoPill: TextView
    private var current: List<Downloads.Item> = emptyList()
    private val selected = LinkedHashSet<String>()
    private var selecting = false
    private var lastHidden: List<String> = emptyList()
    private val hideUndo = Runnable { undoPill.visibility = View.GONE }
    // What is drawn now; null forces a redraw (an empty list has an empty signature, so "" could not mean "unknown").
    private var shown: String? = null
    private val tick = Runnable { refresh() }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val pad = Ui.dp(this, 20)
        holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        pageHeader = PageHeader(this, "Downloads") { finish() }
        selectCount = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
        }
        selectBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(icon(Glyph.CLOSE, "Leave selection") { exitSelection() })
            addView(selectCount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@DownloadsActivity, 8) })
            addView(icon(Glyph.SELECT_ALL, "Select all") { selectAll() })
            addView(icon(Glyph.TRASH, "Delete selected") { askRemoveSelected() })
            addView(icon(Glyph.HIDE, "Hide selected") { hideSelected() })
        }
        val headers = FrameLayout(this).apply {
            addView(pageHeader, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(selectBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        column.addView(headers, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)))
        column.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@DownloadsActivity, 16)
        })
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Edge to edge at target SDK 36: keep content clear of the system bars.
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        undoPill = Ui.floatingPill(this, "Hidden. Undo").apply {
            visibility = View.GONE
            setOnClickListener {
                handler.removeCallbacks(hideUndo)
                visibility = View.GONE
                Downloads.unhide(this@DownloadsActivity, lastHidden)
                shown = null
                refresh()
            }
        }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(undoPill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Ui.dp(this@DownloadsActivity, 32)
            })
        }
        setContentView(root)
        Ui.styleWindow(window)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    override fun onResume() {
        super.onResume()
        shown = null
        refresh()
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    // Android 13+ with target SDK 36 no longer calls onBackPressed: a back callback must be registered.
    @TargetApi(33)
    private fun registerBack() {
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback {
            back()
        })
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (!back()) super.onBackPressed()
    }

    // One step back: close a card, else leave selection, else (false) let the system leave the screen.
    private fun back(): Boolean {
        if (sheet.showing) {
            sheet.dismiss()
            return true
        }
        if (selecting) {
            exitSelection()
            return true
        }
        if (Build.VERSION.SDK_INT >= 33) finish()
        return Build.VERSION.SDK_INT >= 33
    }

    private fun refresh() {
        handler.removeCallbacks(tick)
        val items = Downloads.list(this)
        val signature = items.joinToString("|") { "${it.key}:${it.state}:${it.bytes}:${it.total}:${it.name}:${it.note}" }
        if (signature != shown) {
            shown = signature
            build(items)
        }
        if (items.any { it.state == Downloads.State.RUNNING || it.state == Downloads.State.WAITING }) handler.postDelayed(tick, 1000L)
    }

    private fun build(items: List<Downloads.Item>) {
        current = items
        selected.retainAll(items.map { it.key }.toSet())
        if (selecting && selected.isEmpty()) selecting = false
        pageHeader.visibility = if (selecting) View.GONE else View.VISIBLE
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
        selectCount.text = "${selected.size} selected"
        holder.removeAllViews()
        if (items.isEmpty()) {
            holder.addView(Ui.body(this, "Nothing saved yet. A long press on a picture, or a file a page offers, saves here.").apply {
                setPadding(Ui.dp(this@DownloadsActivity, 4), Ui.dp(this@DownloadsActivity, 24), Ui.dp(this@DownloadsActivity, 4), 0)
            })
            return
        }
        val card = Ui.card(this).apply { setPadding(Ui.dp(this@DownloadsActivity, 14), Ui.dp(this@DownloadsActivity, 4), Ui.dp(this@DownloadsActivity, 6), Ui.dp(this@DownloadsActivity, 4)) }
        items.forEachIndexed { index, item ->
            if (index > 0) card.addView(Ui.divider(this))
            card.addView(swipeRow(item))
        }
        holder.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Left to right deletes, right to left hides (the file stays). Off while selecting.
    private fun swipeRow(item: Downloads.Item): View {
        val swipe = SwipeRow(this, row(item), { swipeDelete(item) }, { swipeHide(item) })
        swipe.swipeOn = !selecting
        return swipe
    }

    private fun swipeDelete(item: Downloads.Item) {
        if (item.state == Downloads.State.MOVED || item.state == Downloads.State.FAILED) {
            Downloads.remove(this, item)
            shown = null
            refresh()
        } else {
            askRemove(item)
        }
    }

    private fun swipeHide(item: Downloads.Item) {
        if (item.live) {
            shown = null
            refresh()
            return
        }
        hideNow(listOf(item))
    }

    private fun hideNow(items: List<Downloads.Item>) {
        Downloads.hide(this, items)
        lastHidden = items.map { it.key }
        undoPill.visibility = View.VISIBLE
        handler.removeCallbacks(hideUndo)
        handler.postDelayed(hideUndo, 5000L)
        shown = null
        refresh()
    }

    private fun startSelecting(item: Downloads.Item) {
        selecting = true
        selected.add(item.key)
        shown = null
        refresh()
    }

    private fun toggle(item: Downloads.Item) {
        if (!selected.add(item.key)) selected.remove(item.key)
        shown = null
        refresh()
    }

    private fun exitSelection() {
        selecting = false
        selected.clear()
        shown = null
        refresh()
    }

    private fun selectAll() {
        selected.addAll(current.map { it.key })
        shown = null
        refresh()
    }

    private fun hideSelected() {
        val items = current.filter { it.key in selected && !it.live }
        selecting = false
        selected.clear()
        if (items.isEmpty()) {
            shown = null
            refresh()
        } else {
            hideNow(items)
        }
    }

    private fun askRemoveSelected() {
        val items = current.filter { it.key in selected }
        if (items.isEmpty()) return
        sheet.show(
            title = "Delete ${items.size} ${if (items.size == 1) "entry" else "entries"}?",
            body = "Saved files are deleted from Downloads and running downloads are cancelled. Entries already moved or failed are only removed.",
            confirm = "Delete",
            dangerConfirm = true,
            onDismiss = { shown = null; refresh() },
        ) {
            var failedCount = 0
            for (item in items) if (!Downloads.remove(this, item)) failedCount++
            selecting = false
            selected.clear()
            if (failedCount > 0) sheet.showInfo("Not all removed", "$failedCount could not be removed by the system.")
            shown = null
            refresh()
        }
    }

    private fun row(item: Downloads.Item): View {
        val ctx = this
        val failed = item.state == Downloads.State.FAILED
        val moved = item.state == Downloads.State.MOVED
        val picked = item.key in selected
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(if (picked) Ui.accentA(0x26) else Ui.CARD)
            setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
            isClickable = true
            setOnClickListener {
                if (selecting) toggle(item) else if (item.state == Downloads.State.DONE) openFile(item)
            }
            setOnLongClickListener {
                if (!selecting) startSelecting(item) else toggle(item)
                true
            }
            addView(Badge(ctx, item.extension, picked, moved), LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = item.name
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(if (moved) Ui.MUTED else Ui.INK)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
                addView(TextView(ctx).apply {
                    text = meta(item)
                    textSize = 12f
                    setTextColor(if (failed) FAILED_COLOR else Ui.MUTED)
                    maxLines = 2
                    setPadding(0, Ui.dp(ctx, 2), 0, 0)
                })
                if ((item.state == Downloads.State.RUNNING || item.state == Downloads.State.PAUSED) && item.total > 0L) {
                    addView(Bar(ctx, item.bytes.toFloat() / item.total.toFloat()), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 3)).apply {
                        topMargin = Ui.dp(ctx, 6)
                    })
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 12)
                marginEnd = Ui.dp(ctx, 2)
            })
            if (selecting) return@apply
            when (item.state) {
                Downloads.State.MOVED -> {
                    if (item.again) addView(icon(Glyph.DOWNLOAD, "Download ${item.name} again") { retry(item) })
                    addView(icon(Glyph.TRASH, "Remove ${item.name} from the list") { askRemove(item) })
                }
                Downloads.State.DONE -> {
                    addView(icon(Glyph.SHARE, "Share ${item.name}") { shareFile(item) })
                    addView(icon(Glyph.TRASH, "Delete ${item.name}") { askRemove(item) })
                }
                Downloads.State.FAILED -> {
                    if ((item.system || item.transfer) && item.url != null) addView(icon(Glyph.RETRY, "Try ${item.name} again") { retry(item) })
                    addView(icon(Glyph.TRASH, "Remove ${item.name}") { askRemove(item) })
                }
                Downloads.State.PAUSED -> {
                    addView(icon(Glyph.PLAY, "Resume ${item.name}") { resume(item) })
                    addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
                }
                Downloads.State.RUNNING -> {
                    if (item.transfer && item.canPause) addView(icon(Glyph.PAUSE, "Pause ${item.name}") { pause(item) })
                    addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
                }
                else -> addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
            }
        }
    }

    private fun icon(glyph: Glyph, description: String, onTap: () -> Unit): View = GlyphButton(this, glyph).apply {
        contentDescription = description
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(Ui.dp(this@DownloadsActivity, 40), Ui.dp(this@DownloadsActivity, 40))
    }

    private fun meta(item: Downloads.Item): String = when (item.state) {
        Downloads.State.DONE -> listOf(
            Downloads.sizeText(if (item.total > 0L) item.total else item.bytes),
            item.host.ifEmpty { "made by the page" },
            ago(item.whenMs),
        ).joinToString(" · ")
        Downloads.State.RUNNING -> when {
            item.bytes <= 0L -> "Starting"
            item.total > 0L -> "Downloading · ${Downloads.sizeText(item.bytes)} of ${Downloads.sizeText(item.total)}" + if (item.transfer && !item.canPause) " · cannot be paused" else ""
            else -> "Downloading · ${Downloads.sizeText(item.bytes)}" + if (item.transfer) " · cannot be paused" else ""
        }
        Downloads.State.PAUSED -> listOfNotNull(
            if (item.total > 0L) "Paused · ${Downloads.sizeText(item.bytes)} of ${Downloads.sizeText(item.total)}" else "Paused · ${Downloads.sizeText(item.bytes)}",
            item.note,
        ).joinToString(" · ")
        Downloads.State.MOVED -> listOf("Moved from Downloads", item.host.ifEmpty { "made by the page" }, ago(item.whenMs)).joinToString(" · ")
        else -> item.note ?: ""
    }

    private fun ago(whenMs: Long): String {
        val minutes = (System.currentTimeMillis() - whenMs) / 60000L
        return when {
            minutes < 1L -> "just now"
            minutes < 60L -> "$minutes min ago"
            minutes < 120L -> "1 hour ago"
            minutes < 1440L -> "${minutes / 60L} hours ago"
            minutes < 2880L -> "yesterday"
            else -> "${minutes / 1440L} days ago"
        }
    }

    private fun openFile(item: Downloads.Item) {
        if (!Downloads.open(this, item)) sheet.showInfo("Cannot open", "No app on this phone could open ${item.name}, or the file is gone.")
    }

    private fun shareFile(item: Downloads.Item) {
        if (!Downloads.share(this, item)) sheet.showInfo("Cannot share", "${item.name} could not be shared. The file may be gone.")
    }

    private fun askRemove(item: Downloads.Item) {
        val running = item.live
        val failed = item.state == Downloads.State.FAILED || item.state == Downloads.State.MOVED
        sheet.show(
            title = if (running) "Cancel download?" else if (failed) "Remove from the list?" else "Delete file?",
            onDismiss = { shown = null; refresh() },
            body = when {
                running -> "${item.name} stops, and what was saved of it is removed."
                failed -> "${item.name} is removed from the list."
                else -> "${item.name} is deleted from Downloads."
            },
            confirm = if (running) "Cancel download" else if (failed) "Remove" else "Delete",
            cancelLabel = if (running) "Keep" else "Cancel",
            dangerConfirm = true,
        ) {
            if (!Downloads.remove(this, item)) sheet.showInfo("Not removed", "The system did not remove ${item.name}.")
            refresh()
        }
    }

    private fun pause(item: Downloads.Item) {
        Downloads.pause(this, item)
        shown = null
        handler.postDelayed({ refresh() }, 400L)
    }

    // A transfer read back after Ardour was closed has no cookie: the one the main profile holds now is given.
    private fun resume(item: Downloads.Item) {
        val access = EngineAdapter.retryAccess(this, item.url ?: "")
        if (!Downloads.resume(this, item, access.first, access.second)) sheet.showInfo("Not resumed", "${item.name} could not be carried on.")
        shown = null
        refresh()
    }

    private fun retry(item: Downloads.Item) {
        val access = EngineAdapter.retryAccess(this, item.url ?: "")
        if (!Downloads.retry(this, item, access.first, access.second)) sheet.showInfo("Not started", "${item.name} could not be started again.")
        refresh()
    }

    private companion object {
        val FAILED_COLOR = 0xFFE5736D.toInt()
    }
}

// The swipe colours: delete red, hide neon blue (the owner's choice, session 97).
private val DELETE_RED = 0xFFE5484D.toInt()
private val HIDE_BLUE = 0xFF00A3FF.toInt()

private enum class Glyph { SHARE, TRASH, CLOSE, RETRY, DOWNLOAD, HIDE, SELECT_ALL, PAUSE, PLAY }

// A small drawn icon button: 40 dp tap target, a 20 dp glyph in the muted ink (retry and download again in the accent).
private class GlyphButton(context: Context, private val glyph: Glyph) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val size = Ui.dp(context, 20f)
        paint.color = if (glyph == Glyph.RETRY || glyph == Glyph.DOWNLOAD || glyph == Glyph.PLAY) Ui.EMBER else Ui.MUTED
        drawGlyph(canvas, glyph, (width - size) / 2f, (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
    }
}

// Draws one glyph into a square of `size` pixels at (left, top), in the paint's colour.
private fun drawGlyph(canvas: Canvas, glyph: Glyph, left: Float, top: Float, size: Float, stroke: Float, paint: Paint, path: Path, box: RectF) {
    fun x(f: Float) = left + f * size
    fun y(f: Float) = top + f * size
    paint.strokeWidth = stroke
    paint.style = Paint.Style.STROKE
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    when (glyph) {
        Glyph.CLOSE -> {
            canvas.drawLine(x(0.2f), y(0.2f), x(0.8f), y(0.8f), paint)
            canvas.drawLine(x(0.8f), y(0.2f), x(0.2f), y(0.8f), paint)
        }
        Glyph.TRASH -> {
            canvas.drawLine(x(0.12f), y(0.28f), x(0.88f), y(0.28f), paint)
            path.reset()
            path.moveTo(x(0.38f), y(0.28f)); path.lineTo(x(0.38f), y(0.12f)); path.lineTo(x(0.62f), y(0.12f)); path.lineTo(x(0.62f), y(0.28f))
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(x(0.22f), y(0.28f)); path.lineTo(x(0.27f), y(0.9f)); path.lineTo(x(0.73f), y(0.9f)); path.lineTo(x(0.78f), y(0.28f))
            canvas.drawPath(path, paint)
        }
        Glyph.SHARE -> {
            val r = size * 0.11f
            val ax = x(0.78f); val ay = y(0.2f)
            val bx = x(0.22f); val by = y(0.5f)
            val cx = x(0.78f); val cy = y(0.8f)
            canvas.drawLine(bx, by, ax, ay, paint)
            canvas.drawLine(bx, by, cx, cy, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(ax, ay, r, paint)
            canvas.drawCircle(bx, by, r, paint)
            canvas.drawCircle(cx, cy, r, paint)
        }
        Glyph.RETRY -> {
            box.set(x(0.15f), y(0.15f), x(0.85f), y(0.85f))
            canvas.drawArc(box, -45f, 270f, false, paint)
            // Arrow head at the arc's end (225 degrees, running clockwise).
            val centreX = box.centerX(); val centreY = box.centerY(); val radius = box.width() / 2f
            val a = Math.toRadians(225.0)
            val ex = centreX + radius * cos(a).toFloat(); val ey = centreY + radius * sin(a).toFloat()
            val dx = -sin(a).toFloat(); val dy = cos(a).toFloat()
            val px = -dy; val py = dx
            val s = size * 0.2f
            path.reset()
            path.moveTo(ex + dx * s, ey + dy * s)
            path.lineTo(ex + px * s, ey + py * s)
            path.lineTo(ex - px * s, ey - py * s)
            path.close()
            paint.style = Paint.Style.FILL
            canvas.drawPath(path, paint)
        }
        Glyph.DOWNLOAD -> {
            canvas.drawLine(x(0.5f), y(0.1f), x(0.5f), y(0.6f), paint)
            path.reset()
            path.moveTo(x(0.28f), y(0.4f)); path.lineTo(x(0.5f), y(0.62f)); path.lineTo(x(0.72f), y(0.4f))
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(x(0.14f), y(0.72f)); path.lineTo(x(0.14f), y(0.9f)); path.lineTo(x(0.86f), y(0.9f)); path.lineTo(x(0.86f), y(0.72f))
            canvas.drawPath(path, paint)
        }
        Glyph.HIDE -> {
            path.reset()
            path.moveTo(x(0.06f), y(0.5f)); path.quadTo(x(0.5f), y(0.12f), x(0.94f), y(0.5f)); path.quadTo(x(0.5f), y(0.88f), x(0.06f), y(0.5f))
            canvas.drawPath(path, paint)
            canvas.drawLine(x(0.2f), y(0.88f), x(0.8f), y(0.12f), paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x(0.5f), y(0.5f), size * 0.1f, paint)
        }
        Glyph.PAUSE -> {
            canvas.drawLine(x(0.34f), y(0.2f), x(0.34f), y(0.8f), paint)
            canvas.drawLine(x(0.66f), y(0.2f), x(0.66f), y(0.8f), paint)
        }
        Glyph.PLAY -> {
            path.reset()
            path.moveTo(x(0.3f), y(0.16f)); path.lineTo(x(0.82f), y(0.5f)); path.lineTo(x(0.3f), y(0.84f)); path.close()
            canvas.drawPath(path, paint)
        }
        Glyph.SELECT_ALL -> {
            box.set(x(0.1f), y(0.1f), x(0.9f), y(0.9f))
            canvas.drawRoundRect(box, size * 0.14f, size * 0.14f, paint)
            path.reset()
            path.moveTo(x(0.28f), y(0.52f)); path.lineTo(x(0.44f), y(0.68f)); path.lineTo(x(0.72f), y(0.34f))
            canvas.drawPath(path, paint)
        }
    }
}

// The file type in a small rounded tile, in the accent; a tick in a filled circle when the row is selected; faded when moved.
private class Badge(context: Context, private val label: String, private val checked: Boolean, private val faded: Boolean) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val path = Path()
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        if (checked) {
            fill.color = Ui.EMBER
            canvas.drawCircle(width / 2f, height / 2f, width / 2f, fill)
            fill.color = Ui.ON_ACCENT
            path.reset()
            val w = width.toFloat()
            path.moveTo(w * 0.3f, w * 0.52f); path.lineTo(w * 0.44f, w * 0.66f); path.lineTo(w * 0.7f, w * 0.36f)
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = Ui.dp(context, 2.2f)
            fill.strokeCap = Paint.Cap.ROUND
            fill.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(path, fill)
            fill.style = Paint.Style.FILL
            return
        }
        fill.style = Paint.Style.FILL
        fill.color = Ui.accentA(if (faded) 0x14 else 0x2E)
        val radius = Ui.dp(context, 10f)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
        text.color = if (faded) Ui.MUTED else Ui.EMBER
        text.textSize = Ui.dp(context, if (label.length > 3) 10f else 12f)
        canvas.drawText(label, width / 2f, height / 2f - (text.descent() + text.ascent()) / 2f, text)
    }
}

// The progress line of a running download.
private class Bar(context: Context, private val fraction: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = Ui.LINE
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        paint.color = Ui.EMBER
        canvas.drawRoundRect(0f, 0f, width * fraction.coerceIn(0.02f, 1f), height.toFloat(), radius, radius, paint)
    }
}

// A row that slides with the finger: right deletes (red, a trash can), left hides (the accent, a crossed eye). Past a third of the
// width the action runs; before that the row springs back. Taps and long presses reach the row; only a mostly horizontal drag is taken.
private class SwipeRow(
    context: Context,
    private val content: View,
    private val onDelete: () -> Unit,
    private val onHide: () -> Unit,
) : FrameLayout(context) {
    var swipeOn = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    init {
        setWillNotDraw(false)
        addView(content, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val dx = content.translationX
        if (dx != 0f) {
            val size = Ui.dp(context, 22f)
            paint.style = Paint.Style.FILL
            if (dx > 0f) {
                paint.color = DELETE_RED
                canvas.drawRect(0f, 0f, dx, height.toFloat(), paint)
                paint.color = 0xFFFFFFFF.toInt()
                drawGlyph(canvas, Glyph.TRASH, Ui.dp(context, 16f), (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
            } else {
                paint.color = HIDE_BLUE
                canvas.drawRect(width + dx, 0f, width.toFloat(), height.toFloat(), paint)
                paint.color = 0xFFFFFFFF.toInt()
                drawGlyph(canvas, Glyph.HIDE, width - Ui.dp(context, 16f) - size, (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
            }
        }
        super.dispatchDraw(canvas)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!swipeOn) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                content.translationX = (e.x - downX).coerceIn(-width.toFloat(), width.toFloat())
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = e.x - downX
                dragging = false
                val limit = width / 3f
                if (e.actionMasked == MotionEvent.ACTION_UP && dx > limit) fling(width.toFloat(), onDelete)
                else if (e.actionMasked == MotionEvent.ACTION_UP && dx < -limit) fling(-width.toFloat(), onHide)
                else fling(0f, null)
            }
        }
        return true
    }

    private fun fling(target: Float, then: (() -> Unit)?) {
        content.animate().translationX(target).setDuration(160L).setUpdateListener { invalidate() }.withEndAction {
            if (then != null) then()
        }.start()
    }
}
