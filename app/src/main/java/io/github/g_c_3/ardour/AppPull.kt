package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

// The pull-down of an app window (DECISIONS.md 327, 328): a slow, long pull from the top of the page shows a hint, a longer
// one a bar with this app's Theme and Darker pages, Reload and Close. Touches are only watched, never taken from the page.
class AppPullLayout(
    context: Context,
    private val canPull: () -> Boolean,
    private val actions: Actions,
) : FrameLayout(context) {
    interface Actions {
        fun themeNow(): String
        fun darkerNow(): Boolean
        fun theme(key: String)
        fun darker(on: Boolean)
        fun desktopNow(): Boolean
        fun desktop(on: Boolean)
        fun reload()
        fun introClosed()
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    // Finger travel: the bar's, at most half the window's height (a phone on its side), and the hint's below it.
    private val trigger: Float get() = minOf(Ui.dp(context, 300).toFloat(), height * 0.5f)
    private val hintAt: Float get() = trigger * 0.45f
    private var startX = 0f
    private var startY = 0f
    private var armed = false
    private var pull = 0f
    private var hint: TextView? = null
    private var bar: FrameLayout? = null

    val barOpen: Boolean get() = bar != null

    // How much the shade over the page darkens it now, 0 to 1: the bar colour is read through it.
    val dim: Float get() = (bar?.alpha ?: 0f) * SHADE / 255f

    // The bar shown unasked on an app's first opening also says how to find it again (DECISIONS.md 336).
    private var intro = false

    // Reload shows it ran (DECISIONS.md 331): the button's arrow turns and a thin line runs along the top of the page, for
    // at least half a second and until the page has loaded (or 20 s at most).
    private var reloading = false
    private var reloadStarted = 0L
    private var reloadToken = 0
    private var reloadButton: PullButton? = null
    private val line = View(context).apply {
        visibility = View.GONE
        pivotX = 0f
    }

    init {
        addView(line, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 3), Gravity.TOP))
    }

    fun reloadStart() {
        reloading = true
        reloadStarted = System.currentTimeMillis()
        val token = ++reloadToken
        line.animate().cancel()
        line.setBackgroundColor(Ui.EMBER)
        line.alpha = 1f
        line.scaleX = 0.08f
        line.visibility = View.VISIBLE
        paintReload()
        postDelayed({ if (token == reloadToken) reloadEnd(true) }, 20000)
    }

    fun reloadProgress(percent: Int) {
        if (reloading) line.animate().scaleX(percent.coerceIn(8, 100) / 100f).setDuration(200).start()
    }

    fun reloadEnd(now: Boolean = false) {
        if (!reloading) return
        val token = reloadToken
        val wait = if (now) 0L else (600L - (System.currentTimeMillis() - reloadStarted)).coerceAtLeast(0L)
        postDelayed({
            if (token != reloadToken || !reloading) return@postDelayed
            reloading = false
            paintReload()
            line.animate().scaleX(1f).setDuration(150).withEndAction {
                line.animate().alpha(0f).setDuration(250).withEndAction { line.visibility = View.GONE }.start()
            }.start()
        }, wait)
    }

    private fun paintReload() {
        reloadButton?.spinning = reloading
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (bar == null) watch(e)
        return super.dispatchTouchEvent(e)
    }

    private fun watch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.x
                startY = e.y
                pull = 0f
                armed = canPull()
            }
            MotionEvent.ACTION_POINTER_DOWN -> cancelPull()
            MotionEvent.ACTION_MOVE -> if (armed) {
                val dy = e.y - startY
                // A sideways drag, or one that first went up, is a scroll, not a pull.
                if (hint == null && (dy < -slop || (abs(e.x - startX) > slop && abs(e.x - startX) > dy))) {
                    armed = false
                } else if (dy >= hintAt && e.eventTime - e.downTime >= HOLD_MS) {
                    pull = dy
                    showHint()
                } else if (hint != null) {
                    pull = 0f
                    hideHint()
                }
            }
            MotionEvent.ACTION_UP -> {
                val far = armed && hint != null && pull >= trigger
                cancelPull()
                if (far) openBar()
            }
            MotionEvent.ACTION_CANCEL -> cancelPull()
        }
    }

    private fun cancelPull() {
        armed = false
        pull = 0f
        hideHint()
    }

    private fun showHint() {
        val chip = hint ?: TextView(context).apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 16), Ui.dp(context, 8))
            elevation = Ui.dp(context, 4).toFloat()
        }.also {
            hint = it
            addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        val ready = pull >= trigger
        chip.text = if (ready) "Release for options" else "Pull more"
        chip.background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 18).toFloat()
            setStroke(Ui.dp(context, if (ready) 2 else 1), if (ready) Ui.EMBER else Ui.accentA(0x80))
        }
        val p = ((pull - hintAt) / (trigger - hintAt)).coerceIn(0f, 1f)
        chip.alpha = 0.35f + 0.65f * p
        chip.translationY = Ui.dp(context, 4) + Ui.dp(context, 14) * p
    }

    private fun hideHint() {
        val chip = hint ?: return
        hint = null
        chip.animate().alpha(0f).setDuration(220).withEndAction { removeView(chip) }.start()
    }

    // The bar over a light shade; a tap on the shade closes it.
    fun openBar(first: Boolean = false) {
        if (bar != null) return
        intro = first
        Trace.log("APP", "pull bar open first=$first")
        val shade = FrameLayout(context).apply {
            setBackgroundColor(SHADE shl 24)
            isClickable = true
            setOnClickListener { dismiss() }
        }
        addCard(shade)
        addView(shade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shade.alpha = 0f
        shade.animate().alpha(1f).setDuration(260).start()
        bar = shade
    }

    private fun addCard(shade: FrameLayout) {
        val margin = Ui.dp(context, 12)
        val width = minOf(resources.displayMetrics.widthPixels - 2 * margin, Ui.dp(context, 420))
        // Scrolls where the window is too short for the whole card (a phone on its side).
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(margin, margin, margin, margin)
            addView(card())
        }
        shade.addView(scroll, LayoutParams(width + 2 * margin, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    // Draws an open bar again: its chosen theme and its colours are read when it is built.
    fun refresh() {
        val shade = bar ?: return
        shade.removeAllViews()
        addCard(shade)
    }

    fun dismiss() {
        val shade = bar ?: return
        bar = null
        if (intro) {
            intro = false
            actions.introClosed()
        }
        shade.setOnClickListener(null)
        shade.animate().alpha(0f).setDuration(200).withEndAction { removeView(shade) }.start()
    }

    private fun card(): View = Ui.card(context).apply {
        isClickable = true
        elevation = Ui.dp(context, 8).toFloat()
        setPadding(Ui.dp(context, 14), Ui.dp(context, 14), Ui.dp(context, 14), Ui.dp(context, 14))
        if (intro) addIntro(this)
        addView(TextView(context).apply {
            text = "For this app only"
            textSize = 12f
            setTextColor(Ui.MUTED)
            setPadding(Ui.dp(context, 4), 0, 0, Ui.dp(context, 10))
        })
        addView(themeRow())
        addView(switchRow())
    }

    private fun addIntro(card: LinearLayout) {
        card.addView(TextView(context).apply {
            text = "Your app controls"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
            setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), Ui.dp(context, 4))
        })
        card.addView(TextView(context).apply {
            text = "They stay out of sight. To bring them back, start at the top of the page, pull down slowly about a third of the screen, then let go."
            textSize = 13f
            setTextColor(Ui.INK)
            setPadding(Ui.dp(context, 4), 0, Ui.dp(context, 4), Ui.dp(context, 12))
        })
    }

    private fun themeRow(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        val now = actions.themeNow()
        val choices = listOf(Prefs.THEME_SYSTEM to "System", Prefs.THEME_LIGHT to "Light", Prefs.THEME_DARK to "Dark")
        choices.forEachIndexed { i, (key, name) ->
            val button = TextView(context).apply {
                text = name
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 10))
                Ui.choiceLook(context, this, key == now)
                Ui.springPress(this)
                setOnClickListener {
                    if (key != now) {
                        actions.theme(key)
                        refresh()
                    }
                }
            }
            addView(button, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = Ui.dp(context, 8) })
        }
    }

    // One line: the Darker pages and Desktop switches, then Reload and Close as symbols (DECISIONS.md 338). Close shuts the bar,
    // not the app (329).
    private fun switchRow(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(context, 14), 0, 0)
        addView(namedSwitch("Darker pages", actions.darkerNow()) { actions.darker(it) }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(namedSwitch("Desktop", actions.desktopNow()) { actions.desktop(it) }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val reload = PullButton(context, PullButton.Mark.RELOAD) { if (!reloading) actions.reload() }
        reloadButton = reload
        paintReload()
        val side = Ui.dp(context, 44)
        addView(reload, LinearLayout.LayoutParams(side, side))
        addView(PullButton(context, PullButton.Mark.CLOSE) { dismiss() }, LinearLayout.LayoutParams(side, side).apply { marginStart = Ui.dp(context, 8) })
    }

    // The name over its switch; a tap on either turns it.
    private fun namedSwitch(name: String, on: Boolean, turned: (Boolean) -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val switch = ToggleSwitch(context, on)
        addView(TextView(context).apply {
            text = name
            textSize = 13f
            maxLines = 1
            setTextColor(Ui.INK)
        })
        addView(switch, LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 22)).apply { topMargin = Ui.dp(context, 6) })
        contentDescription = name
        isClickable = true
        isFocusable = true
        setOnClickListener {
            switch.on = !switch.on
            turned(switch.on)
        }
    }

    private companion object {
        // A quick flick is a scroll: the pull counts only after the finger has been down this long.
        const val HOLD_MS = 250L
        const val SHADE = 0x40
    }
}
