package io.github.g_c_3.ardour

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// One piece of the article. kind: '1' '2' '3' headings, 'p' paragraph, 'q' quote, 'l' list item, 'c' code.
class ReaderBlock(val kind: Char, val text: String, val marker: String)

class Article(val title: String, val byline: String, val date: String, val site: String, val blocks: List<ReaderBlock>) {
    // Too little running text means the page is not an article (a search page, an app, a front page of headlines).
    val readable: Boolean get() = blocks.filter { it.kind == 'p' || it.kind == 'q' }.sumOf { it.text.length } >= 300

    companion object {
        private const val MAX_BLOCKS = 600
        private const val MAX_TEXT = 5000

        // `raw` is what the engine returned: a JSON string literal holding the article JSON, or "null".
        // Everything is read as plain text; a page cannot put markup or views into the reader.
        fun parse(raw: String?): Article? {
            if (raw == null || raw == "null") return null
            return try {
                val inner = JSONTokener(raw).nextValue() as? String ?: return null
                val json = JSONObject(inner)
                val array = json.optJSONArray("b") ?: return null
                val blocks = ArrayList<ReaderBlock>()
                for (i in 0 until min(array.length(), MAX_BLOCKS)) {
                    val e = array.optJSONArray(i) ?: continue
                    val kind = e.optString(0).firstOrNull() ?: continue
                    if (kind !in "123pqlc") continue
                    val text = e.optString(1).take(MAX_TEXT)
                    if (text.isEmpty()) continue
                    blocks.add(ReaderBlock(kind, text, e.optString(2).take(6)))
                }
                Article(json.optString("t").take(300), json.optString("a").take(80), json.optString("d").take(40), json.optString("s").take(80), blocks)
            } catch (_: JSONException) {
                null
            }
        }
    }
}

// Colours of one reading theme. Twilight is the default: a warm dusk with cream text and an amber accent.
private class Look(
    val bg: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val chip: Int,
    val edge: Int,
    val light: Boolean,
)

private val TWILIGHT = Look(
    bg = 0xFF1C1B26.toInt(),
    text = 0xFFE8DFD0.toInt(),
    muted = 0xFF9C95A0.toInt(),
    accent = 0xFFF2A65A.toInt(),
    chip = 0xFF2A2937.toInt(),
    edge = 0xFF3A394A.toInt(),
    light = false,
)

// A getter: the colours follow the theme and the accent, which can change while the app runs (DECISIONS.md 197).
private val PAPER: Look
    get() = Look(
        bg = Ui.PAPER,
        text = Ui.INK,
        muted = Ui.MUTED,
        accent = Ui.EMBER,
        chip = Ui.CARD,
        edge = Ui.LINE,
        light = true,
    )

// Body text size in sp: pinch sets any value in the range; the A button returns to the original (DECISIONS.md 72).
private const val DEFAULT_SIZE = 18f
private const val MIN_SIZE = 12f
private const val MAX_SIZE = 34f

// Round control in the reader's top bar, drawn by hand: close, smaller text, bigger text, theme.
private class ReaderButton(context: Context, private val kind: Kind) : View(context) {
    enum class Kind { CLOSE, SIZE, THEME, JUSTIFY }

    var look: Look = TWILIGHT
        set(value) {
            field = value
            invalidate()
        }

    // JUSTIFY button: true draws even lines, false draws a ragged right edge.
    var justified = true
        set(value) {
            field = value
            invalidate()
        }

    private val chip = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 1).toFloat()
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2).toFloat()
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("serif", Typeface.BOLD)
    }
    private val moon = Path()
    private val cut = Path()

    init {
        isClickable = true
        isFocusable = true
        Ui.springPress(this)
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - Ui.dp(context, 3)
        chip.color = look.chip
        edge.color = look.edge
        canvas.drawCircle(cx, cy, r, chip)
        canvas.drawCircle(cx, cy, r, edge)
        line.color = look.text
        fill.color = look.text
        when (kind) {
            Kind.CLOSE -> {
                val s = r * 0.34f
                canvas.drawLine(cx - s, cy - s, cx + s, cy + s, line)
                canvas.drawLine(cx - s, cy + s, cx + s, cy - s, line)
            }
            Kind.SIZE -> {
                // Ember while the size differs from the original (the button is then live), plain when it is not.
                letter.color = if (isEnabled) Ui.EMBER else look.text
                letter.textSize = sp(19f)
                canvas.drawText("A", cx, cy - (letter.descent() + letter.ascent()) / 2f, letter)
            }
            Kind.JUSTIFY -> {
                val s = r * 0.4f
                for (i in 0 until 4) {
                    val y = cy - s * 0.75f + i * s * 0.5f
                    val end = if (!justified && i == 3) cx else cx + s
                    canvas.drawLine(cx - s, y, end, y, line)
                }
            }
            Kind.THEME -> if (look.light) drawSun(canvas, cx, cy, r) else drawMoon(canvas, cx, cy, r)
        }
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        canvas.drawCircle(cx, cy, r * 0.24f, fill)
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            canvas.drawLine(cx + c * r * 0.42f, cy + s * r * 0.42f, cx + c * r * 0.58f, cy + s * r * 0.58f, line)
        }
    }

    private fun drawMoon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val m = r * 0.36f
        moon.reset()
        moon.addCircle(cx, cy, m, Path.Direction.CW)
        cut.reset()
        cut.addCircle(cx + m * 0.55f, cy - m * 0.45f, m * 0.85f, Path.Direction.CW)
        moon.op(cut, Path.Op.DIFFERENCE)
        canvas.drawPath(moon, fill)
    }
}

// Thin reading-progress line under the top bar: ember to amber, like the page progress bar.
private class ReadLine(context: Context) : View(context) {
    var look: Look = TWILIGHT
        set(value) {
            field = value
            invalidate()
        }
    var fraction = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }
    private val track = Paint()
    private val bar = Paint()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bar.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, Ui.EMBER, Ui.AMBER, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        track.color = look.edge
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), track)
        canvas.drawRect(0f, 0f, width * fraction, height.toFloat(), bar)
    }
}

// Full-screen reader: the article as plain text in a serif face. No images, links or page scripts.
// It opens at once with a quiet "preparing" screen; setArticle fills it (or shows "no article" when the text is too
// short). Theme, size and alignment are remembered (Prefs).
class ReaderView(
    context: Context,
    private val onClose: () -> Unit,
    private val onStyle: (lightBackground: Boolean) -> Unit,
    private val onReport: () -> Unit,
) : FrameLayout(context) {
    private var paper = Prefs.get(context, Prefs.READER_PAPER)
    private var leftAligned = Prefs.get(context, Prefs.READER_LEFT)
    private var bodySize = (Prefs.getInt(context, Prefs.READER_TEXT, (DEFAULT_SIZE * 10).toInt()) / 10f).coerceIn(MIN_SIZE, MAX_SIZE)
    private val look: Look get() = if (paper) PAPER else TWILIGHT
    private val body: Float get() = bodySize
    private var sizeAnim: ValueAnimator? = null
    private var pendingFraction: Float? = null
    private var pinching = false
    private var pinchSent = false
    private val hideBadge = Runnable {
        notice.animate().alpha(0f).setDuration(240).withEndAction { notice.visibility = GONE }.start()
    }
    private val pinch = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                sizeAnim?.cancel()
                pinching = true
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                setSize(bodySize * detector.scaleFactor)
                showBadge()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                pinching = false
                saveSize()
            }
        },
    )
    private val restyle = ArrayList<() -> Unit>()
    private val serif = Typeface.create("serif", Typeface.NORMAL)
    private val serifBold = Typeface.create("serif", Typeface.BOLD)

    // Listen's list view (DECISIONS.md 222): the blocks Listen reads can be tapped, and the one being read is marked.
    var listenTap: ((block: Int, offset: Int) -> Unit)? = null
    private val blockViews = HashMap<Int, TextView>()
    private val blockTexts = HashMap<Int, String>()
    private var titleView: TextView? = null
    private var marked = -2
    private var tapX = 0f
    private var tapY = 0f

    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val bar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 10), Ui.dp(context, 6), Ui.dp(context, 10), Ui.dp(context, 6))
    }
    private val readLine = ReadLine(context)
    private val closeButton = ReaderButton(context, ReaderButton.Kind.CLOSE)
    private val sizeButton = ReaderButton(context, ReaderButton.Kind.SIZE)
    private val themeButton = ReaderButton(context, ReaderButton.Kind.THEME)
    private val justifyButton = ReaderButton(context, ReaderButton.Kind.JUSTIFY)
    private var readable = false
    private val notice = TextView(context).apply {
        visibility = GONE
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding(Ui.dp(context, 18), Ui.dp(context, 10), Ui.dp(context, 18), Ui.dp(context, 10))
    }
    private var pulse: ObjectAnimator? = null
    private val emptyBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(Ui.dp(context, 36), 0, Ui.dp(context, 36), Ui.dp(context, 72))
    }
    private val content: View get() = if (readable) scroll else emptyBox
    private val holder = FrameLayout(context)

    init {
        isClickable = true
        closeButton.contentDescription = "Close reader"
        sizeButton.contentDescription = "Reset text size"
        sizeButton.isEnabled = false
        sizeButton.alpha = 0.35f
        themeButton.contentDescription = "Switch theme"
        justifyButton.contentDescription = "Justify text"
        closeButton.setOnClickListener { onClose() }
        sizeButton.setOnClickListener { resetSize() }
        themeButton.setOnClickListener { toggleTheme() }
        justifyButton.setOnClickListener { toggleJustify() }
        val size = Ui.dp(context, 44)
        val gap = Ui.dp(context, 4)
        bar.addView(closeButton, LinearLayout.LayoutParams(size, size))
        bar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(justifyButton, LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
        bar.addView(sizeButton, LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
        for (b in listOf(justifyButton, sizeButton)) b.visibility = GONE
        bar.addView(themeButton, LinearLayout.LayoutParams(size, size))

        scroll.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // After a size change the text reflows; the reading position is put back by its fraction of the article.
        column.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            pendingFraction?.let { f ->
                pendingFraction = null
                scroll.scrollTo(0, (f * max(0, column.height - scroll.height)).toInt())
            }
        }
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val range = column.height - scroll.height
            readLine.fraction = if (range > 0) y.toFloat() / range else 0f
        }
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(readLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 2)))
            addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(notice, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(context, 48) })
        // Side padding is set before any text is built: text laid out first and padded later kept its old line breaks
        // and was clipped at the right edge. Wide screens get a comfortable line length.
        val side = max(Ui.dp(context, 22), (resources.displayMetrics.widthPixels - Ui.dp(context, 680)) / 2)
        column.setPadding(side, Ui.dp(context, 18), side, Ui.dp(context, 72))
        holder.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        holder.addView(emptyBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scroll.visibility = GONE
        buildLoading()
    }

    // Replaces the "preparing" screen with the article, or with the "no article" screen.
    fun setArticle(a: Article?) {
        pulse?.cancel()
        pulse = null
        restyle.clear()
        blockViews.clear()
        blockTexts.clear()
        titleView = null
        marked = -2
        column.removeAllViews()
        emptyBox.removeAllViews()
        readable = a != null && a.readable
        for (b in listOf(justifyButton, sizeButton)) b.visibility = if (readable) VISIBLE else GONE
        scroll.visibility = if (readable) VISIBLE else GONE
        emptyBox.visibility = if (readable) GONE else VISIBLE
        scroll.scrollTo(0, 0)
        readLine.fraction = 0f
        if (readable) buildArticle(a!!) else buildEmpty()
        applyLook()
        Ui.enter(listOf(content))
    }

    // A short pill at the bottom of the reader, for example "Report copied".
    fun notice(text: String) {
        notice.text = text
        notice.animate().cancel()
        notice.visibility = VISIBLE
        notice.alpha = 0f
        notice.animate().alpha(1f).setDuration(160).withEndAction {
            notice.postDelayed({
                notice.animate().alpha(0f).setDuration(240).withEndAction { notice.visibility = GONE }.start()
            }, 1600)
        }.start()
    }

    override fun onDetachedFromWindow() {
        pulse?.cancel()
        sizeAnim?.cancel()
        super.onDetachedFromWindow()
    }

    // Called once the view is in place: applies the theme to the screen around it and plays the entrance.
    fun start() {
        applyLook()
        Ui.enter(listOf(bar, content))
    }

    // Pinch gestures drive the text size directly; the page below never sees them.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!readable) return super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) pinchSent = false
        pinch.onTouchEvent(ev)
        if (pinching) {
            if (!pinchSent) {
                pinchSent = true
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    // Sets the body size and reflows the article in place, keeping the reading position.
    private fun setSize(value: Float) {
        val next = value.coerceIn(MIN_SIZE, MAX_SIZE)
        if (next == bodySize) return
        val range = column.height - scroll.height
        pendingFraction = if (range > 0) scroll.scrollY.toFloat() / range else 0f
        bodySize = next
        for (r in restyle) r()
        val changed = abs(bodySize - DEFAULT_SIZE) > 0.05f
        if (sizeButton.isEnabled != changed) {
            sizeButton.isEnabled = changed
            sizeButton.animate().alpha(if (changed) 1f else 0.35f).setDuration(200).start()
            sizeButton.invalidate()
        }
    }

    private fun saveSize() = Prefs.setInt(context, Prefs.READER_TEXT, (bodySize * 10).toInt())

    // The percentage pill shows while the size moves and fades shortly after.
    private fun showBadge() {
        notice.text = "${(bodySize / DEFAULT_SIZE * 100).toInt()}%"
        notice.animate().cancel()
        notice.removeCallbacks(hideBadge)
        notice.visibility = VISIBLE
        notice.alpha = 1f
        notice.postDelayed(hideBadge, 800)
    }

    // Back to the original size: the text glides there, shrinking from a large size or growing from a small one.
    private fun resetSize() {
        if (!sizeButton.isEnabled) return
        sizeButton.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        sizeAnim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            setSize(DEFAULT_SIZE)
            saveSize()
            showBadge()
            return
        }
        val distance = abs(bodySize - DEFAULT_SIZE) / (MAX_SIZE - MIN_SIZE)
        sizeAnim = ValueAnimator.ofFloat(bodySize, DEFAULT_SIZE).apply {
            duration = (380 + 420 * distance).toLong()
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                setSize(it.animatedValue as Float)
                showBadge()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    saveSize()
                }
            })
            start()
        }
    }

    private fun toggleJustify() {
        leftAligned = !leftAligned
        Prefs.set(context, Prefs.READER_LEFT, leftAligned)
        applyLook()
    }

    // Justified text with automatic hyphenation, so lines on a narrow screen do not open wide gaps.
    private fun TextView.flow() {
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NORMAL
        breakStrategy = Layout.BREAK_STRATEGY_HIGH_QUALITY
        justificationMode = if (leftAligned) Layout.JUSTIFICATION_MODE_NONE else Layout.JUSTIFICATION_MODE_INTER_WORD
    }

    private fun toggleTheme() {
        paper = !paper
        Prefs.set(context, Prefs.READER_PAPER, paper)
        applyLook()
    }

    private fun applyLook() {
        val l = look
        setBackgroundColor(l.bg)
        readLine.look = l
        for (b in listOf(closeButton, sizeButton, themeButton, justifyButton)) b.look = l
        justifyButton.justified = !leftAligned
        notice.setTextColor(l.text)
        notice.background = GradientDrawable().apply {
            setColor(l.chip)
            cornerRadius = Ui.dp(context, 22).toFloat()
            setStroke(Ui.dp(context, 1), l.edge)
        }
        for (r in restyle) r()
        onStyle(l.light)
    }

    private fun reg(block: () -> Unit) {
        restyle.add(block)
        block()
    }

    private fun params(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, top)
            bottomMargin = Ui.dp(context, bottom)
        }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = Ui.dp(context, radiusDp).toFloat()
    }

    private fun buildArticle(a: Article) {
        if (a.site.isNotEmpty()) {
            column.addView(TextView(context).apply {
                text = a.site.uppercase()
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                letterSpacing = 0.1f
                reg { textSize = 12f; setTextColor(look.accent) }
            }, params(bottom = 10))
        }
        val titleTv = TextView(context).apply {
            text = a.title
            typeface = serifBold
            setLineSpacing(0f, 1.12f)
            letterSpacing = -0.01f
            setOnLongClickListener {
                onReport()
                true
            }
            reg { textSize = body * 1.55f; setTextColor(look.text) }
        }
        column.addView(titleTv, params(bottom = 10))
        titleView = titleTv
        blockTexts[-1] = a.title
        wireTap(titleTv, -1)
        val credit = listOf(a.byline, a.date).filter { it.isNotEmpty() }.joinToString("  \u00B7  ")
        if (credit.isNotEmpty()) {
            column.addView(TextView(context).apply {
                text = credit
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                reg { textSize = 14f; setTextColor(look.muted) }
            }, params(bottom = 4))
        }
        val rule = View(context)
        reg { rule.background = rounded(look.accent, 2) }
        column.addView(rule, LinearLayout.LayoutParams(Ui.dp(context, 44), Ui.dp(context, 3)).apply {
            topMargin = Ui.dp(context, 14)
            bottomMargin = Ui.dp(context, 22)
        })
        a.blocks.forEachIndexed { i, b ->
            val before = column.childCount
            addBlock(b)
            registerListenBlock(i, b, before)
        }
    }

    private fun registerListenBlock(i: Int, b: ReaderBlock, before: Int) {
        if (b.kind !in "123pql" || column.childCount <= before) return
        val added = column.getChildAt(before)
        val tv = added as? TextView
            ?: (added as? LinearLayout)?.let { row -> (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().lastOrNull() }
            ?: return
        blockViews[i] = tv
        blockTexts[i] = b.text
        wireTap(tv, i)
    }

    // A tap on a word of a block reads on from that word; the touch itself is left alone, so scrolling and pinching still work.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun wireTap(tv: TextView, block: Int) {
        if (listenTap == null) return
        tv.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                tapX = e.x
                tapY = e.y
            }
            false
        }
        tv.setOnClickListener {
            val text = blockTexts[block] ?: tv.text.toString()
            var at = tv.getOffsetForPosition(tapX, tapY).coerceIn(0, text.length)
            while (at > 0 && !text[at - 1].isWhitespace()) at--
            listenTap?.invoke(block, at)
        }
    }

    // Marks the word being read (or the whole block when only the block is known) and keeps it in view.
    fun listenMark(block: Int, start: Int, end: Int) {
        val tv = (if (block < 0) titleView else blockViews[block]) ?: return
        if (marked != block) {
            val old = if (marked < 0) titleView else blockViews[marked]
            val oldText = blockTexts[marked]
            if (old != null && oldText != null) old.text = oldText
            marked = block
            keepInView(tv)
        }
        val full = blockTexts[block] ?: return
        val text = android.text.SpannableString(full)
        if (start in 0 until end && end <= full.length) {
            text.setSpan(android.text.style.BackgroundColorSpan(Ui.accentA(0x66)), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else {
            text.setSpan(android.text.style.BackgroundColorSpan(Ui.accentA(0x22)), 0, full.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tv.text = text
    }

    private fun keepInView(tv: View) {
        tv.post {
            val r = android.graphics.Rect(0, 0, tv.width, tv.height)
            scroll.offsetDescendantRectToMyCoords(tv, r)
            val top = scroll.scrollY + Ui.dp(context, 90)
            val bottom = scroll.scrollY + scroll.height - Ui.dp(context, 190)
            if (r.top < top || r.top > bottom) scroll.smoothScrollTo(0, (r.top - Ui.dp(context, 120)).coerceAtLeast(0))
        }
    }

    // Space under the text for Listen's player.
    fun makeRoomForPlayer() {
        column.setPadding(column.paddingLeft, column.paddingTop, column.paddingRight, column.paddingBottom + Ui.dp(context, 130))
    }

    // Adds one article block (heading, quote or text) to the column in the current look.
    private fun addBlock(b: ReaderBlock) {
        when (b.kind) {
            '1', '2', '3' -> {
                val scale = when (b.kind) {
                    '1' -> 1.4f
                    '2' -> 1.25f
                    else -> 1.12f
                }
                column.addView(TextView(context).apply {
                    text = b.text
                    typeface = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 700, false)
                    setLineSpacing(0f, 1.15f)
                    reg { textSize = body * scale; setTextColor(look.text) }
                }, params(top = 26, bottom = 8))
            }
            'q' -> {
                val barView = View(context)
                reg { barView.background = rounded(look.accent, 2) }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(barView, LinearLayout.LayoutParams(Ui.dp(context, 3), ViewGroup.LayoutParams.MATCH_PARENT))
                    addView(TextView(context).apply {
                        text = b.text
                        typeface = Typeface.create("serif", Typeface.ITALIC)
                        setLineSpacing(0f, 1.45f)
                        reg { textSize = body; setTextColor(look.text); flow() }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 14) })
                }
                column.addView(row, params(top = 6, bottom = 18))
            }
            'l' -> {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(TextView(context).apply {
                        text = b.marker
                        typeface = serifBold
                        minWidth = Ui.dp(context, 26)
                        reg { textSize = body; setTextColor(look.accent) }
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    addView(TextView(context).apply {
                        text = b.text
                        typeface = serif
                        setLineSpacing(0f, 1.45f)
                        reg { textSize = body; setTextColor(look.text); flow() }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                column.addView(row, params(bottom = 8))
            }
            'c' -> column.addView(TextView(context).apply {
                text = b.text
                typeface = Typeface.MONOSPACE
                val pad = Ui.dp(context, 14)
                setPadding(pad, pad, pad, pad)
                reg {
                    textSize = body * 0.8f
                    setTextColor(look.text)
                    background = rounded(look.chip, 12)
                }
            }, params(top = 4, bottom = 18))
            else -> column.addView(TextView(context).apply {
                text = b.text
                typeface = serif
                setLineSpacing(0f, 1.5f)
                reg { textSize = body; setTextColor(look.text); flow() }
            }, params(bottom = 18))
        }
    }

    // Shown while the page's text is being gathered: a softly pulsing ember dot and a short line.
    private fun buildLoading() {
        val dot = View(context)
        reg { dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(look.accent) } }
        emptyBox.addView(dot, LinearLayout.LayoutParams(Ui.dp(context, 12), Ui.dp(context, 12)).apply { bottomMargin = Ui.dp(context, 18) })
        emptyBox.addView(TextView(context).apply {
            text = "Preparing the page"
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER
            reg { textSize = 16f; setTextColor(look.muted) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pulse = ObjectAnimator.ofFloat(dot, View.ALPHA, 0.25f, 1f).apply {
            duration = 750
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    // Shown when the page has no article text.
    private fun buildEmpty() {
        emptyBox.addView(TextView(context).apply {
            text = "No article here"
            typeface = serifBold
            gravity = Gravity.CENTER
            setOnLongClickListener {
                onReport()
                true
            }
            reg { textSize = 26f; setTextColor(look.text) }
        }, params(bottom = 12))
        emptyBox.addView(TextView(context).apply {
            text = "Reader mode works on news, blogs and other long text. This page has too little to read."
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.3f)
            reg { textSize = 16f; setTextColor(look.muted) }
        }, params(bottom = 28))
        emptyBox.addView(TextView(context).apply {
            text = "Back to the page"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            val h = Ui.dp(context, 26)
            val v = Ui.dp(context, 13)
            setPadding(h, v, h, v)
            reg {
                textSize = 15f
                setTextColor(look.text)
                background = GradientDrawable().apply {
                    setColor(look.chip)
                    cornerRadius = Ui.dp(context, 28).toFloat()
                    setStroke(Ui.dp(context, 1), look.edge)
                }
            }
            isClickable = true
            isFocusable = true
            Ui.springPress(this)
            setOnClickListener { onClose() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
