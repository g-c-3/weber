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
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.cos
import kotlin.math.sin

// The files Ardour has saved (DECISIONS.md 323), opened from the menu. Everything is read from the system when the screen opens and
// again every second while a download runs; Ardour keeps no list of its own. Tap a finished file to open it; the icons share, cancel,
// retry or delete.
class DownloadsActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = ConfirmSheet(this) {}
    private lateinit var holder: LinearLayout
    private var shown = ""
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
        column.addView(PageHeader(this, "Downloads") { finish() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)))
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
        setContentView(scroll)
        Ui.styleWindow(window)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    override fun onResume() {
        super.onResume()
        shown = ""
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
            if (sheet.showing) sheet.dismiss() else finish()
        })
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (sheet.showing) sheet.dismiss() else super.onBackPressed()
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
            card.addView(row(item))
        }
        holder.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun row(item: Downloads.Item): View {
        val ctx = this
        val failed = item.state == Downloads.State.FAILED
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
            if (item.state == Downloads.State.DONE) {
                isClickable = true
                setOnClickListener { openFile(item) }
            }
            addView(Badge(ctx, item.extension), LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = item.name
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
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
                if (item.state == Downloads.State.RUNNING && item.total > 0L) {
                    addView(Bar(ctx, item.bytes.toFloat() / item.total.toFloat()), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 3)).apply {
                        topMargin = Ui.dp(ctx, 6)
                    })
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 12)
                marginEnd = Ui.dp(ctx, 2)
            })
            when (item.state) {
                Downloads.State.DONE -> {
                    addView(icon(Glyph.SHARE, "Share ${item.name}") { shareFile(item) })
                    addView(icon(Glyph.TRASH, "Delete ${item.name}") { askRemove(item) })
                }
                Downloads.State.FAILED -> {
                    if (item.system && item.url != null) addView(icon(Glyph.RETRY, "Try ${item.name} again") { retry(item) })
                    addView(icon(Glyph.TRASH, "Remove ${item.name}") { askRemove(item) })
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
            item.total > 0L -> "Downloading · ${Downloads.sizeText(item.bytes)} of ${Downloads.sizeText(item.total)}"
            else -> "Downloading · ${Downloads.sizeText(item.bytes)}"
        }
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
        val running = item.state == Downloads.State.RUNNING || item.state == Downloads.State.WAITING
        val failed = item.state == Downloads.State.FAILED
        sheet.show(
            title = if (running) "Cancel download?" else if (failed) "Remove from the list?" else "Delete file?",
            body = when {
                running -> "${item.name} stops, and what was saved of it is removed."
                failed -> "The failed download of ${item.name} is removed."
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

    private fun retry(item: Downloads.Item) {
        val access = EngineAdapter.retryAccess(this, item.url ?: "")
        if (!Downloads.retry(this, item, access.first, access.second)) sheet.showInfo("Not started", "${item.name} could not be started again.")
        refresh()
    }

    private companion object {
        val FAILED_COLOR = 0xFFE5736D.toInt()
    }
}

private enum class Glyph { SHARE, TRASH, CLOSE, RETRY }

// A small drawn icon button: 40 dp tap target, a 20 dp glyph in the muted ink (retry in the accent).
private class GlyphButton(context: Context, private val glyph: Glyph) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val box = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val size = Ui.dp(context, 20f)
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        fun x(f: Float) = left + f * size
        fun y(f: Float) = top + f * size
        paint.color = if (glyph == Glyph.RETRY) Ui.EMBER else Ui.MUTED
        paint.strokeWidth = Ui.dp(context, 1.8f)
        paint.style = Paint.Style.STROKE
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
        }
    }
}

// The file type in a small rounded tile, in the accent.
private class Badge(context: Context, private val label: String) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    override fun onDraw(canvas: Canvas) {
        fill.color = Ui.accentA(0x2E)
        val radius = Ui.dp(context, 10f)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, fill)
        text.color = Ui.EMBER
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
