package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// Toolbar icon drawn by hand; dimmed when disabled.
class IconButton(context: Context, kind: Kind) : View(context) {
    enum class Kind { BACK, FORWARD, RELOAD, STOP, HOME, TABS, PRIVATE, MENU, UP, DOWN }

    // The number inside the TABS icon (DECISIONS.md 127).
    var count = 1
        set(v) {
            field = v
            invalidate()
        }

    var kind: Kind = kind
        set(v) {
            field = v
            invalidate()
        }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2) * 0.9f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Ui.INK
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.INK }
    private val shieldLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2) * 0.9f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val shieldFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.AMBER }
    private val keyhole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.INK
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val path = Path()
    private val arc = RectF()

    // Touch response: the icon turns ember at once and eases back to ink a moment after the finger lifts.
    private var warmth = 0f
    private var warmAnim: ValueAnimator? = null
    private val blend = ArgbEvaluator()

    private fun warm(on: Boolean) {
        warmAnim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            applyWarmth(if (on) 1f else 0f)
            return
        }
        warmAnim = ValueAnimator.ofFloat(warmth, if (on) 1f else 0f).apply {
            duration = if (on) 90L else 460L
            startDelay = if (on) 0L else 130L
            addUpdateListener { applyWarmth(it.animatedValue as Float) }
            start()
        }
    }

    // The PRIVATE icon: filled amber when on (the shield fills from its centre); animated, never jumps.
    private var fill = 0f
    private var fillAnim: ValueAnimator? = null
    private var ink = Ui.INK

    fun setOn(on: Boolean) {
        fillAnim?.cancel()
        val to = if (on) 1f else 0f
        if (!ValueAnimator.areAnimatorsEnabled()) {
            fill = to
            invalidate()
            return
        }
        fillAnim = ValueAnimator.ofFloat(fill, to).apply {
            duration = if (on) 340L else 220L
            interpolator = android.view.animation.DecelerateInterpolator(1.8f)
            addUpdateListener {
                fill = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    // Two rings that widen from the icon and fade: the Shield button's quick clean is done (DECISIONS.md 151).
    private var ripple = 0f
    private var rippleAnim: ValueAnimator? = null
    private val rippleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2).toFloat()
        color = Ui.EMBER
    }

    fun pulseRing() {
        rippleAnim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        rippleAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700L
            interpolator = android.view.animation.DecelerateInterpolator(1.5f)
            addUpdateListener {
                ripple = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    ripple = 0f
                    invalidate()
                }
            })
            start()
        }
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (ripple <= 0f) return
        val room = min(width, height) / 2f - rippleRing.strokeWidth
        for (lag in floatArrayOf(0f, 0.22f)) {
            val t = ((ripple - lag) / (1f - lag)).coerceIn(0f, 1f)
            if (t <= 0f) continue
            rippleRing.alpha = (255 * 0.85f * (1f - t)).toInt()
            canvas.drawCircle(width / 2f, height / 2f, room * (0.25f + 0.75f * t), rippleRing)
        }
    }

    private fun applyWarmth(w: Float) {
        warmth = w
        val c = blend.evaluate(w, Ui.INK, Ui.EMBER) as Int
        ink = c
        stroke.color = c
        dot.color = c
        digit.color = c
        invalidate()
    }

    init {
        isClickable = true
        isFocusable = true
        // The menu dots turn ember while touched and back to ink once the finger lifts or the menu opens; they never squeeze,
        // follow a swipe or turn (DECISIONS.md 169, 170).
        if (kind != Kind.MENU) Ui.springPress(this) { warm(it) }
        else setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> warm(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> warm(false)
            }
            false
        }
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.3f
        if (!enabled) {
            // Android gives a disabled view no touch-listener events, so a press cut short by this (a swipe that used
            // up the history) would never ease back: end the warmth and the press scale here (NOTES 13).
            warmAnim?.cancel()
            applyWarmth(0f)
            animate().scaleX(1f).scaleY(1f).setDuration(200)
            if (translationY != 0f) settle()
        }
    }

    // Back to rest after a swipe, also when the swipe itself disabled the button (no more history).
    private fun settle() {
        animate().translationY(0f).setDuration(420).setInterpolator(SpringInterpolator()).start()
    }

    // A swipe down that starts on the button runs the same action as a tap (DECISIONS.md 104). The icon follows the
    // finger a little, a tick confirms the swipe, and the icon springs back on release. A swipe never also taps.
    var onSwipeDown: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private var swiped = false
    private val swipeDistance = Ui.dp(context, 26).toFloat()
    private val followLimit = Ui.dp(context, 9).toFloat()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = onSwipeDown
        if (action == null) return super.onTouchEvent(event)
        if (!isEnabled) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) settle()
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                swiped = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downY
                val dx = event.rawX - downX
                if (!swiped) {
                    if (kind != Kind.MENU && dy > 0f && dy > abs(dx)) translationY = min(dy * 0.35f, followLimit)
                    if (dy >= swipeDistance && dy > abs(dx) * 1.2f) {
                        swiped = true
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        if (kind == Kind.MENU) warm(false)
                        action()
                    }
                }
                if (swiped) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = swiped
                swiped = false
                settle()
                if (was) return true
            }
        }
        return super.onTouchEvent(event)
    }

    // Draws the icon of the current kind: arrows, stop cross, reload arc, house, tab square with its number, menu dots,
    // up and down chevrons.
    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = Ui.dp(context, 8).toFloat()
        when (kind) {
            Kind.BACK, Kind.FORWARD -> {
                val s = if (kind == Kind.BACK) 1f else -1f
                path.reset()
                path.moveTo(cx + s * r, cy)
                path.lineTo(cx - s * r, cy)
                path.moveTo(cx - s * r * 0.2f, cy - r * 0.75f)
                path.lineTo(cx - s * r, cy)
                path.lineTo(cx - s * r * 0.2f, cy + r * 0.75f)
                canvas.drawPath(path, stroke)
            }
            Kind.RELOAD -> {
                // A little smaller than the other icons (DECISIONS.md 127).
                val q = r * 0.86f
                arc.set(cx - q, cy - q, cx + q, cy + q)
                canvas.drawArc(arc, 60f, 250f, false, stroke)
                val end = Math.toRadians(-50.0)
                val ex = cx + q * cos(end).toFloat()
                val ey = cy + q * sin(end).toFloat()
                // Radial and tangent (clockwise) unit vectors at the arc end; the head points along the tangent.
                val ux = cos(end).toFloat()
                val uy = sin(end).toFloat()
                val tx = -uy
                val ty = ux
                val h = q * 0.75f
                path.reset()
                path.moveTo(ex + ux * h, ey + uy * h)
                path.lineTo(ex - ux * h, ey - uy * h)
                path.lineTo(ex + tx * q * 1.15f, ey + ty * q * 1.15f)
                path.close()
                canvas.drawPath(path, dot)
            }
            Kind.STOP -> {
                val h = r * 0.8f
                canvas.drawLine(cx - h, cy - h, cx + h, cy + h, stroke)
                canvas.drawLine(cx - h, cy + h, cx + h, cy - h, stroke)
            }
            Kind.UP, Kind.DOWN -> {
                val s = if (kind == Kind.UP) 1f else -1f
                path.reset()
                path.moveTo(cx - r * 0.75f, cy + s * r * 0.35f)
                path.lineTo(cx, cy - s * r * 0.35f)
                path.lineTo(cx + r * 0.75f, cy + s * r * 0.35f)
                canvas.drawPath(path, stroke)
            }
            Kind.HOME -> {
                path.reset()
                path.moveTo(cx - r * 1.05f, cy - r * 0.05f)
                path.lineTo(cx, cy - r * 0.95f)
                path.lineTo(cx + r * 1.05f, cy - r * 0.05f)
                path.moveTo(cx - r * 0.72f, cy - r * 0.2f)
                path.lineTo(cx - r * 0.72f, cy + r * 0.85f)
                path.lineTo(cx + r * 0.72f, cy + r * 0.85f)
                path.lineTo(cx + r * 0.72f, cy - r * 0.2f)
                canvas.drawPath(path, stroke)
            }
            Kind.TABS -> {
                arc.set(cx - r * 0.95f, cy - r * 0.95f, cx + r * 0.95f, cy + r * 0.95f)
                canvas.drawRoundRect(arc, r * 0.38f, r * 0.38f, stroke)
                digit.textSize = r * (if (count > 9) 0.95f else 1.2f)
                val m = digit.fontMetrics
                canvas.drawText(if (count > 99) "99" else count.toString(), cx, cy - (m.ascent + m.descent) / 2f, digit)
            }
            Kind.PRIVATE -> {
                // Shield with a keyhole (DECISIONS.md 129): hollow at rest; when private is on the body fills amber from
                // the centre and the keyhole turns paper-white.
                path.reset()
                path.moveTo(cx, cy - r * 1.08f)
                path.lineTo(cx + r * 0.92f, cy - r * 0.72f)
                path.lineTo(cx + r * 0.92f, cy + r * 0.08f)
                path.quadTo(cx + r * 0.92f, cy + r * 0.78f, cx, cy + r * 1.1f)
                path.quadTo(cx - r * 0.92f, cy + r * 0.78f, cx - r * 0.92f, cy + r * 0.08f)
                path.lineTo(cx - r * 0.92f, cy - r * 0.72f)
                path.close()
                if (fill > 0f) {
                    canvas.save()
                    canvas.scale(fill, fill, cx, cy)
                    canvas.drawPath(path, shieldFill)
                    canvas.restore()
                }
                shieldLine.color = blend.evaluate(fill, ink, Ui.AMBER) as Int
                canvas.drawPath(path, shieldLine)
                keyhole.color = blend.evaluate(fill, ink, Ui.CARD) as Int
                canvas.drawCircle(cx, cy - r * 0.22f, r * 0.27f, keyhole)
                path.reset()
                path.moveTo(cx - r * 0.12f, cy - r * 0.05f)
                path.lineTo(cx + r * 0.12f, cy - r * 0.05f)
                path.lineTo(cx + r * 0.22f, cy + r * 0.55f)
                path.lineTo(cx - r * 0.22f, cy + r * 0.55f)
                path.close()
                canvas.drawPath(path, keyhole)
            }
            Kind.MENU -> {
                // Smaller dots, close together (DECISIONS.md 169).
                val dotR = Ui.dp(context, 1.5f)
                val gap = dotR * 3.6f
                for (i in -1..1) canvas.drawCircle(cx, cy + i * gap, dotR, dot)
            }
        }
    }
}

// Pill-shaped address field: host while idle, full address while editing (cursor after the site name), ember rim when focused.
// Idle: a short host is centred; a long one starts at the left and runs to the pill's curve, cut mid-letter.
// Editing: an address starts at the left; typed text and the empty hint are centred until they fill the width
// (DECISIONS.md 111, 112, 114, 120).
class AddressField(context: Context, private val onSubmit: (String) -> Unit, private val onFocus: (Boolean) -> Unit) :
    FrameLayout(context) {
    val input = EditText(context)

    // Set by the screen: what a swipe up on the idle bar does.
    var onSwipeUp: (() -> Unit)? = null

    // Set by the screen (DECISIONS.md 195): a swipe left, a swipe right and a long press on the idle bar.
    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null
    var onHold: (() -> Unit)? = null

    // Text typed on a fresh page and not sent stays in the bar, as it does in the middle box, until an address replaces it
    // (DECISIONS.md 196).
    private var draft = ""

    // What the bar holds: the address, or on a fresh page the text typed in it; null when it holds nothing.
    val shownUrl: String? get() = url?.takeIf { it.isNotEmpty() } ?: draft.takeIf { it.isNotEmpty() }

    // True when the bar holds an address, not only typed text.
    val hasAddress: Boolean get() = !url.isNullOrEmpty()

    // Three small dots at the top edge of the pill: the grip for the swipe up; they fade out while the bar is edited.
    private val grip = GripDots(context)
    private val align = TypedAlign(input)
    private val label = HostLabel(context)
    private val sidePad = Ui.dp(context, 12)

    // Page loading line, inside the pill along its bottom straight edge; it widens with the pill (DECISIONS.md 70).
    val progress = PageProgress(context)
    private var url: String? = null
    private val rim = GradientDrawable().apply {
        setColor(Ui.CARD)
        cornerRadius = Ui.dp(context, 26).toFloat()
        setStroke(Ui.dp(context, 1), Ui.LINE)
    }
    // The ember rim is a second outline faded in over the grey one: a stroke width in whole pixels would step at the end.
    private val emberRim = GradientDrawable().apply {
        cornerRadius = Ui.dp(context, 26).toFloat()
        setStroke(Ui.dp(context, 2), Ui.EMBER)
    }
    private var focusedNow = false
    private var loadingNow = false

    // True while the app itself fills the field (address on focus, host on blur); only the user's edits are typed text.
    var filling = false
        private set
    private var rimAmount = 0f
    private var rimAnim: ValueAnimator? = null
    private var blinkAnim: ValueAnimator? = null
    private var blinkAmount = 0f
    private var blinkT = 0f

    // Travelling highlight on the ember rim while the bar is open for typing (DECISIONS.md 150): a short lighter-ember
    // stretch, brightest at its head and fading to nothing behind it, one lap in 4.2 s. Runs only while the rim is lit.
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2).toFloat()
    }
    private val trailPath = Path()
    private val replaceMode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)
    private val trailPiece = Path()
    private val trailMeasure = PathMeasure()
    private var trailLength = 0f
    private var trailW = 0
    private var trailH = 0
    private var trailPos = 0f
    private var trailAnim: ValueAnimator? = null

    init {
        background = rim
        foreground = emberRim
        clipChildren = false
        applyRim(0f)
        label.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(context, 15.5f))
            setPadding(sidePad, 0, sidePad, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        refreshLabel()
        input.apply {
            alpha = 0f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = null
            hint = SearchEngines.searchHint
            setHintTextColor(0xFF9A9CA6.toInt())
            setTextColor(Ui.INK)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(context, 15.5f))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            highlightColor = Ui.accentA(0x40)
            setPadding(sidePad, 0, sidePad, 0)
            ellipsize = TextUtils.TruncateAt.END
            setOnEditorActionListener { _, _, _ ->
                onSubmit(text.toString())
                true
            }
            setOnFocusChangeListener { _, focused ->
                focusedNow = focused
                updateRim()
                align.reset()
                filling = true
                if (focused) {
                    setText(if (url.isNullOrEmpty()) draft else url)
                    placeCursor()
                } else {
                    if (url.isNullOrEmpty()) draft = text.toString()
                    setText(url?.takeIf { it.isNotEmpty() }?.let { UrlInput.display(it) } ?: draft)
                    refreshLabel()
                }
                filling = false
                glide(focused)
                refreshGrip()
                onFocus(focused)
            }
        }
        addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // A swipe down on the bar opens it for typing, as a tap does (DECISIONS.md 180); a swipe up opens the site's settings
        // while the bar is idle (DECISIONS.md 189).
        // While the bar is idle it takes every touch itself (onInterceptTouchEvent), so the gesture sits on the bar, not on the field.
        Gestures.onSwipeDown(
            this,
            { if (!input.hasFocus()) onSwipeUp?.invoke() },
            BarGestures(
                onLeft = { onSwipeLeft?.invoke() },
                onRight = { onSwipeRight?.invoke() },
                onHold = { onHold?.invoke() },
                enabled = { !input.hasFocus() },
            ),
        ) { openForTyping() }
        addView(grip, LayoutParams(Ui.dp(context, 12), Ui.dp(context, 2), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = Ui.dp(context, 3) })
        refreshGrip()
        progress.visibility = View.INVISIBLE
        addView(
            progress,
            LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 6), Gravity.BOTTOM).apply {
                marginStart = Ui.dp(context, 16)
                marginEnd = Ui.dp(context, 16)
                bottomMargin = Ui.dp(context, 3)
            },
        )
        isClickable = true
    }

    // The bar opens for typing with the keyboard, as after a tap.
    fun openForTyping() {
        if (input.hasFocus()) return
        input.requestFocus()
        context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    // The Settings switch for the full address changed.
    fun refreshAddressText() = refreshLabel()

    // Host, or the full address when the Settings switch is on (or the hint), shown while idle.
    private fun refreshLabel() {
        val full = Prefs.get(context, Prefs.FULL_URL)
        val shown = url?.takeIf { it.isNotEmpty() }?.let { if (full) UrlInput.displayFull(it) else UrlInput.display(it) } ?: draft
        if (shown.isEmpty()) {
            label.text = SearchEngines.searchHint
            label.setTextColor(0xFF9A9CA6.toInt())
        } else {
            label.text = shown
            label.setTextColor(Ui.INK)
        }
    }

    // Distance from the left start of the text to its centred place; none for an empty bar, whose hint stays centred
    // while it is edited (DECISIONS.md 120).
    private fun centreShift(): Float {
        if (url.isNullOrEmpty()) return 0f
        val room = (width - 2 * sidePad).coerceAtLeast(0)
        val text = label.paint.measureText(label.text.toString()).coerceAtMost(room.toFloat())
        return (room - text) / 2f
    }

    // Editing starts: the centred host glides left and gives way to the editor. Editing ends: the host glides back to
    // the centre.
    private fun glide(editing: Boolean) {
        label.animate().cancel()
        input.animate().cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            label.alpha = if (editing) 0f else 1f
            label.translationX = 0f
            input.alpha = if (editing) 1f else 0f
            return
        }
        if (editing) {
            label.animate().translationX(-centreShift()).alpha(0f).setDuration(220).setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
            input.animate().alpha(1f).setDuration(180).start()
        } else {
            label.translationX = -centreShift()
            label.alpha = 0f
            label.animate().translationX(0f).alpha(1f).setDuration(380).setInterpolator(SpringInterpolator()).start()
            input.animate().alpha(0f).setDuration(140).start()
        }
    }

    // The system font size changed: text sizes follow in place (the row height is set by the activity).
    fun applyScale() {
        val size = Ui.textPx(context, 15.5f)
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        align.refresh()
    }

    // The ember rim and the loading line never show together: while a page loads, the editor has the plain rim and
    // the line; when the load ends the ember rim fades in over the plain one (DECISIONS.md 70).
    // Order: a load starts, the rim leaves and the line appears; the load ends, the line fills and fades away
    // completely, and only then does the ember rim fade in, slowly.
    private var loadGen = 0

    fun setLoading(on: Boolean) {
        if (on) {
            loadGen++
            loadingNow = true
            progress.start()
            updateRim(0L, 240L)
        } else {
            val gen = loadGen
            progress.finish {
                if (gen == loadGen) {
                    loadingNow = false
                    updateRim(140L, 760L)
                }
            }
        }
    }

    private fun startTrail() {
        if (trailAnim != null || !ValueAnimator.areAnimatorsEnabled()) return
        trailAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                trailPos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopTrail() {
        trailAnim?.cancel()
        trailAnim = null
    }

    override fun onDetachedFromWindow() {
        stopTrail()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) stopTrail() else if (rimAmount > 0f) startTrail()
    }

    // The rim's centre line: the ember stroke is 2 dp wide, so the path sits 1 dp inside the pill's edge.
    private fun buildTrailPath() {
        trailW = width
        trailH = height
        val inset = Ui.dp(context, 1).toFloat()
        val radius = min(Ui.dp(context, 26).toFloat(), height / 2f) - inset
        trailPath.rewind()
        trailPath.addRoundRect(RectF(inset, inset, width - inset, height - inset), radius, radius, Path.Direction.CW)
        trailMeasure.setPath(trailPath, true)
        trailLength = trailMeasure.length
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (blinkT in 0.001f..0.999f) {
            RimRipple.draw(canvas, context, width, height, min(Ui.dp(context, 26).toFloat(), height / 2f), blinkT)
        }
        if (trailAnim == null || rimAmount <= 0f || width == 0) return
        if (trailW != width || trailH != height) buildTrailPath()
        if (trailLength <= 0f) return
        // A soft halo first, then the bright core on it (DECISIONS.md 232).
        drawComet(canvas, Ui.dp(context, 6).toFloat(), 0.16f)
        drawComet(canvas, Ui.dp(context, 2).toFloat(), 0.95f)
    }

    // One pass of the comet: a solid, round-ended rear and a front that melts away into the rim (the front leads, the rear
    // follows it). Small pieces drawn in one layer with each replacing what is under it, so no seam shows where two meet.
    private fun drawComet(canvas: Canvas, strokeW: Float, strength: Float) {
        val layer = canvas.saveLayer(-strokeW, -strokeW, width + strokeW, height + strokeW, null)
        trailPaint.strokeWidth = strokeW
        trailPaint.strokeCap = Paint.Cap.ROUND
        trailPaint.xfermode = replaceMode
        val span = trailLength * 0.30f
        val head = trailPos * trailLength
        val rgb = trailRgb()
        val pieces = 96
        for (i in 0 until pieces) {
            // u runs from the soft front (0) to the solid rear (1).
            val u = (i + 1f) / pieces
            val eased = u * u * (3f - 2f * u)
            val alpha = (255 * strength * eased * rimAmount).toInt().coerceIn(0, 255)
            trailPaint.color = (alpha shl 24) or rgb
            val from = head - span * u
            drawTrailPiece(canvas, from, from + span / pieces + 1f)
        }
        trailPaint.xfermode = null
        trailPaint.strokeCap = Paint.Cap.BUTT
        canvas.restoreToCount(layer)
    }

    // The comet that runs round the rim while the bar is open: the rim's own colour in its other version, so it stands out from
    // the rim whatever the accent is (DECISIONS.md 230, 232). A dark rim colour gets a much lighter version, a light one a darker
    // version; the hue stays the rim's own.
    private fun trailRgb(): Int {
        val accent = Ui.EMBER
        val r = (accent shr 16) and 255
        val g = (accent shr 8) and 255
        val b = accent and 255
        fun lin(c: Int): Float {
            val x = c / 255f
            return if (x <= 0.03928f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)
        }
        val luminance = 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
        val lighter = luminance < 0.4f
        val pole = if (lighter) 255 else 0
        val amount = if (lighter) 0.62f else 0.5f
        fun channel(c: Int) = (c + (pole - c) * amount).toInt().coerceIn(0, 255)
        return (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    private fun drawTrailPiece(canvas: Canvas, from: Float, to: Float) {
        var start = from % trailLength
        if (start < 0f) start += trailLength
        val end = start + (to - from)
        trailPiece.rewind()
        if (end <= trailLength) {
            trailMeasure.getSegment(start, end, trailPiece, true)
        } else {
            trailMeasure.getSegment(start, trailLength, trailPiece, true)
            trailMeasure.getSegment(0f, end - trailLength, trailPiece, true)
        }
        canvas.drawPath(trailPiece, trailPaint)
    }

    private fun updateRim(delayMs: Long = 0L, fadeInMs: Long = 520L) {
        val target = if (focusedNow && !loadingNow) 1f else 0f
        rimAnim?.cancel()
        rimAnim = null
        if (target == rimAmount) return
        if (!ValueAnimator.areAnimatorsEnabled()) {
            applyRim(target)
            return
        }
        rimAnim = ValueAnimator.ofFloat(rimAmount, target).apply {
            duration = if (target > rimAmount) fadeInMs else 240L
            startDelay = if (target > rimAmount) delayMs else 0L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { applyRim(it.animatedValue as Float) }
            start()
        }
    }

    // A bright blink of the whole rim in the accent colour, with two rings leaving it outwards, for a paste and go
    // (DECISIONS.md 230, 232): the rim lights fast and fades out while the rings widen and thin away.
    fun blink() {
        blinkAnim?.cancel()
        blinkAnim = null
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val pad = Ui.dp(context, RimRipple.REACH_DP)
        blinkAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 760L
            addUpdateListener {
                blinkT = it.animatedValue as Float
                blinkAmount = if (blinkT < 0.14f) blinkT / 0.14f else 1f - (blinkT - 0.14f) / 0.86f
                applyRim(rimAmount)
                invalidate(-pad, -pad, width + pad, height + pad)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    blinkT = 0f
                    blinkAmount = 0f
                    applyRim(rimAmount)
                    invalidate(-pad, -pad, width + pad, height + pad)
                }
            })
            start()
        }
    }

    // amount 0: plain rim, quiet glow. 1: ember rim, 2 dp, stronger glow.
    private fun applyRim(amount: Float) {
        rimAmount = amount
        val shown = maxOf(amount, blinkAmount)
        emberRim.alpha = (255 * shown).toInt()
        if (amount > 0f) startTrail() else stopTrail()
        elevation = Ui.dp(context, 4) + Ui.dp(context, 3) * shown + Ui.dp(context, 4) * blinkAmount
        val alpha = (0x59 + (0xCC - 0x59) * shown).toInt()
        outlineSpotShadowColor = (alpha shl 24) or (Ui.EMBER and 0x00FFFFFF)
        outlineAmbientShadowColor = 0x22000000
    }

    // While idle the whole pill is one button (DECISIONS.md 69): the field takes no touch of its own, so a tap never
    // drops the cursor under the finger. A tap opens the editor with the cursor already after the site name. Once the
    // editor is open, touches reach the text as usual.
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean = !input.hasFocus()

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (input.hasFocus()) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.985f).scaleY(0.985f).setDuration(90).start()
            MotionEvent.ACTION_UP -> {
                release()
                if (e.x >= 0f && e.x <= width && e.y >= 0f && e.y <= height) performClick()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun release() {
        animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(SpringInterpolator()).start()
    }

    override fun performClick(): Boolean {
        if (!input.hasFocus()) {
            input.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
        }
        return super.performClick()
    }

    // Set when the editor opens; no touch of the text follows it. Select (the default): the whole address is selected, so typing
    // replaces it. Edit: the cursor goes after the site name (DECISIONS.md 194, 196). The text starts at the left either way
    // (the scroll is reset after the cursor is placed: moving the cursor only scrolls far enough to show it, DECISIONS.md 188).
    private fun placeCursor() {
        val select = Prefs.getString(context, Prefs.ADDRESS_MODE, Prefs.ADDRESS_DEFAULT) == Prefs.ADDRESS_SELECT
        val at = {
            if (select) {
                // Anchor at the end, moving end at the start: the field scrolls to show the moving end, so the text stays at its start.
                input.setSelection(input.text.length, 0)
            } else {
                input.setSelection(UrlInput.nameEnd(input.text.toString()).coerceIn(0, input.text.length))
            }
            input.scrollTo(0, 0)
        }
        at()
        input.post { at() }
    }

    // The engine in use changed: the hint follows it.
    fun refreshHint() {
        input.hint = SearchEngines.searchHint
        align.refresh()
        refreshLabel()
    }

    // The dots show while the bar is idle and a page is open (not on the start page, not while editing).
    private fun refreshGrip() {
        grip.animate().alpha(if (focusedNow || url.isNullOrEmpty()) 0f else 1f).setDuration(180).start()
    }

    fun showUrl(value: String) {
        if (value != url) draft = ""
        url = value
        refreshGrip()
        if (!input.hasFocus()) {
            input.setText(if (value.isEmpty()) draft else UrlInput.display(value))
            refreshLabel()
        }
    }
}

// Idle host label: centred when it fits; when longer it starts at the left and is cut mid-letter along a clearly curved
// edge that is the side padding away from the pill's end at mid-height; no fade, no ellipsis (DECISIONS.md 114 to 116).
private class HostLabel(context: Context) : TextView(context) {
    private val clip = Path()

    init {
        isSingleLine = true
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }

    override fun onDraw(canvas: Canvas) {
        val room = (width - paddingLeft - paddingRight).toFloat()
        val text = paint.measureText(this.text.toString())
        if (text <= room) {
            canvas.save()
            canvas.translate((room - text) / 2f, 0f)
            super.onDraw(canvas)
            canvas.restore()
            return
        }
        val right = (width - paddingRight).toFloat()
        val reach = height * 1.4f
        clip.rewind()
        clip.addRect(-width.toFloat(), 0f, right - reach, height.toFloat(), Path.Direction.CW)
        clip.addOval(right - 2f * reach, 0f, right, height.toFloat(), Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        paint.color = currentTextColor
        canvas.drawText(this.text.toString(), paddingLeft.toFloat(), baseline.toFloat(), paint)
        canvas.restore()
    }
}

// Three tiny round dots in a row, drawn in ember (read at each draw, so a theme change shows at once).
class GripDots(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        paint.color = Ui.EMBER
        val radius = height / 2f
        val gap = (width - 6 * radius) / 2f
        val cy = height / 2f
        for (i in 0..2) canvas.drawCircle(radius + i * (2 * radius + gap), cy, radius, paint)
    }
}
