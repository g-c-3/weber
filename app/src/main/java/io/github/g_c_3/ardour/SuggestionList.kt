package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

// Small magnifier drawn by hand, in front of each suggestion.
private class SuggestIcon(context: Context) : View(context) {
    private val u = Ui.dp(context, 1).toFloat() * Ui.geoScale(context)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = u * 1.6f
        strokeCap = Paint.Cap.ROUND
        color = 0xFF9A9CA6.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawCircle(cx - 1.5f * u, cy - 1.5f * u, 4.6f * u, line)
        canvas.drawLine(cx + 1.8f * u, cy + 1.8f * u, cx + 6f * u, cy + 6f * u, line)
    }
}

// The suggestions under a search field or the address bar (DECISIONS.md 119, 125). Rows never take focus, so the
// keyboard and the cursor stay in the field; a tap on a row searches it.
class SuggestionList(context: Context, private val onPick: (String) -> Unit) : LinearLayout(context) {
    private var listed = false
    private val rowHeight = Ui.sdp(context, 44)
    private val inset = Ui.dp(context, 4)

    init {
        orientation = VERTICAL
        visibility = GONE
        alpha = 0f
        setPadding(0, inset, 0, inset)
        background = GradientDrawable().apply {
            setColor(Ui.cardAlpha(0xF7))
            cornerRadius = Ui.sdp(context, 22).toFloat()
            setStroke(Ui.dp(context, 1), Ui.accentA(0x40))
        }
        elevation = Ui.dp(context, 8).toFloat()
        outlineSpotShadowColor = Ui.accentA(0x70)
        outlineAmbientShadowColor = 0x22000000
    }

    private var words: List<String> = emptyList()
    private var pages: List<History.Match> = emptyList()

    // The search engine's words, which arrive late.
    fun showItems(items: List<String>) {
        words = items
        render()
    }

    // Pages from history and bookmarks, shown above the words (DECISIONS.md 365).
    fun showPages(matches: List<History.Match>) {
        pages = matches
        render()
    }

    private fun render() {
        if (words.isEmpty() && pages.isEmpty()) {
            fadeOut()
            return
        }
        removeAllViews()
        val bookmarks = pages.filter { it.bookmark }.map { it.url }
        for (page in pages) add(pageRow(page, bookmarks))
        for (item in words.take(MOST - pages.size)) add(row(item))
        if (!listed) {
            listed = true
            animate().cancel()
            visibility = VISIBLE
            alpha = 0f
            translationY = -Ui.dp(context, 6).toFloat()
            animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(SpringInterpolator()).start()
        }
    }

    fun hideList() {
        words = emptyList()
        pages = emptyList()
        fadeOut()
    }

    private fun add(view: View) = addView(view, LayoutParams(LayoutParams.MATCH_PARENT, rowHeight).apply {
        marginStart = inset
        marginEnd = inset
    })

    private fun fadeOut() {
        if (!listed) return
        listed = false
        animate().cancel()
        animate().alpha(0f).setDuration(120).withEndAction {
            if (!listed) {
                visibility = GONE
                removeAllViews()
            }
        }.start()
    }

    private fun line(words: String, size: Float, colour: Int) = TextView(context).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(context, size))
        setTextColor(colour)
        includeFontPadding = false
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    // Logo, name over site, and where it comes from.
    private fun pageRow(page: History.Match, bookmarks: List<String>): LinearLayout = shell(page.name.ifEmpty { page.url }, page.url).apply {
        addView(ImageView(context).apply { setImageBitmap(HistoryIcons.best(context, page.url, bookmarks)) }, LayoutParams(Ui.sdp(context, 22), Ui.sdp(context, 22)))
        addView(
            LinearLayout(context).apply {
                orientation = VERTICAL
                addView(line(page.name.ifEmpty { History.site(page.url) }, 14.5f, Ui.INK))
                addView(line(History.site(page.url), 11.5f, Ui.MUTED))
            },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 10) },
        )
        addView(line(if (page.bookmark) "Bookmark" else "History", 11f, if (page.bookmark) Ui.EMBER else Ui.MUTED))
    }

    private fun row(item: String): LinearLayout = shell(item, item).apply {
        addView(SuggestIcon(context), LayoutParams(Ui.sdp(context, 18), Ui.sdp(context, 18)))
        addView(line(item, 15.5f, Ui.INK), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 10) })
    }

    // A tappable row; `pick` is what a tap hands back.
    private fun shell(label: String, pick: String): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 10), 0, Ui.dp(context, 10), 0)
        contentDescription = label
        background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                GradientDrawable().apply {
                    cornerRadius = Ui.sdp(context, 16).toFloat()
                    setColor(Ui.accentA(0x1F))
                },
            )
        }
        isClickable = true
        isFocusable = false
        Ui.springPress(this)
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onPick(pick)
        }
    }

    private companion object {
        const val MOST = 7
    }
}
