package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

// One choice in a dashboard: the value that is stored, its name, one line under it, and the shorter text for the button.
class PickOption(val value: String, val label: String, val detail: String, val short: String = label)

// The choice dashboard (DECISIONS.md 192, 193, 357): a card in the middle of the screen over the page with one tile per option, the chosen one
// outlined in ember. A tap on a tile picks it and the card closes; a tap outside, or Back, closes it unchanged. Drawn by
// Ardour (DECISIONS.md 38). From Android 13 the sheet registers its own back callback; below that the screen's
// onBackPressed asks `showing` and `dismiss`.
class PickerSheet(private val activity: Activity) {
    private var backdrop: FrameLayout? = null
    private var card: LinearLayout? = null
    private var scrim: View? = null
    private var backCallback: Any? = null

    val showing: Boolean get() = backdrop != null

    // `repick`: a tap on the value already chosen still runs `onPick` (the Homepage row opens its address card that way, DECISIONS.md 244).
    fun show(title: String, intro: String, options: List<PickOption>, current: String, repick: Boolean = false, onPick: (String) -> Unit) {
        if (backdrop != null) return
        val tiles = options.map { PickTile(activity, it, it.value == current) }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var done = false
        tiles.forEachIndexed { i, tile ->
            tile.setOnClickListener {
                if (done) return@setOnClickListener
                done = true
                tiles.forEach { it.select(it === tile) }
                // A moment to see the pick land; the pick is applied once the card has left.
                list.postDelayed({
                    dismiss { if (repick || tile.option.value != current) onPick(tile.option.value) }
                }, 170)
            }
            list.addView(
                tile,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = Ui.dp(activity, 8)
                },
            )
        }
        present(title, intro, list)
    }

    // The card itself: a title, one line under it and `content`, which scrolls when it is taller than the screen allows. The
    // colour menu (DECISIONS.md 197) puts its own content in the same card.
    fun present(title: String, intro: String, content: View) {
        if (backdrop != null) return
        // The scrim is its own view, so the card never fades with it: the card slides in and out solid (DECISIONS.md 194).
        val layer = FrameLayout(activity)
        val dim = View(activity).apply {
            setBackgroundColor(0x66101018)
            alpha = 0f
            setOnClickListener { dismiss() }
        }
        layer.addView(dim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(activity, 26).toFloat()
                setStroke(Ui.dp(activity, 1), Ui.accentA(0x40))
            }
            elevation = Ui.dp(activity, 14).toFloat()
            outlineSpotShadowColor = Ui.accentA(0x70)
            setPadding(Ui.dp(activity, 20), Ui.dp(activity, 22), Ui.dp(activity, 20), Ui.dp(activity, 16))
            isClickable = true
        }
        box.addView(Ui.title(activity, title).apply { textSize = 20f })
        box.addView(
            Ui.body(activity, intro).apply {
                textSize = 14f
                setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 16))
            },
        )
        val scroll = CappedScroll(activity, cap()).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        box.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val margin = Ui.dp(activity, 16)
        layer.addView(
            box,
            FrameLayout.LayoutParams(CardMotion.width(activity), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(margin, margin, margin, margin)
            },
        )
        activity.addContentView(layer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        backdrop = layer
        card = box
        scrim = dim
        if (Build.VERSION.SDK_INT >= 33) registerBack()
        box.alpha = 0f
        CardMotion.enter(box, dim, box)
    }

    // The card shrinks and fades with the scrim; `then` runs once it has gone (a pick is applied
    // then, so nothing on the screen changes under the leaving card, and a theme change does not cut the motion short).
    fun dismiss(then: (() -> Unit)? = null) {
        val layer = backdrop
        if (layer == null) {
            then?.invoke()
            return
        }
        val box = card
        val dim = scrim
        backdrop = null
        card = null
        scrim = null
        if (Build.VERSION.SDK_INT >= 33) unregisterBack()
        val gone = {
            (layer.parent as? ViewGroup)?.removeView(layer)
            then?.invoke()
            Unit
        }
        if (box != null && dim != null) CardMotion.exit(box, box, dim) { gone() } else gone()
    }

    // How tall the choices may be: most of the screen, less when the title and margins would no longer fit around them.
    private fun cap(): Int {
        val height = activity.resources.displayMetrics.heightPixels
        return minOf((height * 0.58f).toInt(), height - Ui.dp(activity, 210)).coerceAtLeast(Ui.dp(activity, 120))
    }

    @TargetApi(33)
    private fun registerBack() {
        val callback = OnBackInvokedCallback { dismiss() }
        activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        backCallback = callback
    }

    @TargetApi(33)
    private fun unregisterBack() {
        (backCallback as? OnBackInvokedCallback)?.let { activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        backCallback = null
    }
}

// A scroll view that grows with its content up to `cap` pixels, so a long list never pushes the card off the screen.
internal class CappedScroll(context: Context, private val cap: Int) : ScrollView(context) {
    // Inside a card that can scroll as a whole, a drag on a list that has more to show stays with the list.
    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (canScrollVertically(1) || canScrollVertically(-1)) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onInterceptTouchEvent(ev)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}

// One option: a static chevron, its name and one line under it. The chosen tile has an ember outline and a faint ember wash;
// the chevron is the same on every tile.
private class PickTile(context: Context, val option: PickOption, selected: Boolean) : LinearLayout(context) {
    private val name = TextView(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        name.apply {
            text = option.label
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        texts.addView(name)
        if (option.detail.isNotEmpty()) {
            texts.addView(
                TextView(context).apply {
                    text = option.detail
                    textSize = 13f
                    setTextColor(Ui.MUTED)
                    setLineSpacing(0f, 1.2f)
                    setPadding(0, Ui.dp(context, 2), 0, 0)
                },
            )
        }
        addView(ChevronView(context), LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)).apply { marginEnd = Ui.dp(context, 14) })
        addView(texts, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        look(selected)
        Ui.springPress(this)
    }

    fun select(on: Boolean) = look(on)

    // The background is set first and the padding after it (NOTES.md 17).
    private fun look(on: Boolean) {
        background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 18).toFloat()
            if (on) {
                setColor(Ui.accentA(0x14))
                setStroke(Ui.dp(context, 2), Ui.EMBER)
            } else {
                setColor(0)
                setStroke(Ui.dp(context, 1), Ui.LINE)
            }
        }
        setPadding(Ui.dp(context, 16), Ui.dp(context, 13), Ui.dp(context, 16), Ui.dp(context, 13))
        name.setTextColor(if (on) Ui.EMBER else Ui.INK)
    }
}

// A setting row: its title and info button on the left, and on the right one button that reads the choice in force. A tap
// on the button, or on the row, opens the dashboard (DECISIONS.md 192).
object PickerRow {
    private fun medium() = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    // A button width that holds the widest of `labels`, so the buttons of one card line up.
    fun width(ctx: Context, labels: List<String>): Int = TextView(ctx).run {
        textSize = 14f
        typeface = medium()
        labels.maxOf { paint.measureText(it) }.toInt() + Ui.dp(ctx, 32)
    }

    fun titleLine(ctx: Context, label: String, info: String, showInfo: (String, String) -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            TextView(ctx).apply {
                text = label
                textSize = 16f
                typeface = medium()
                setTextColor(Ui.INK)
            },
        )
        addView(
            InfoButton(ctx).apply {
                contentDescription = "About $label"
                setOnClickListener { showInfo(label, info) }
            },
            LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)),
        )
    }

    // `gate`, when given, decides whether a pick is applied: it gets the picked value and a function that applies it.
    fun build(
        ctx: Context,
        sheet: PickerSheet,
        label: String,
        info: String,
        intro: String,
        options: List<PickOption>,
        current: String,
        showInfo: (String, String) -> Unit,
        buttonWidth: Int = 0,
        repick: Boolean = false,
        introNow: (() -> String)? = null,
        gate: ((String, () -> Unit) -> Unit)? = null,
        onPick: (String) -> Unit,
    ): View {
        var chosen = current
        fun shortOf(value: String) = options.firstOrNull { it.value == value }?.short ?: ""
        val button = TextView(ctx).apply {
            text = shortOf(chosen)
            textSize = 14f
            typeface = medium()
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = buttonWidth
            isClickable = true
            isFocusable = true
        }
        Ui.choiceLook(ctx, button, true)
        button.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        Ui.springPress(button)
        fun open() {
            sheet.show(label, introNow?.invoke() ?: intro, options, chosen, repick) { value ->
                val commit = {
                    chosen = value
                    button.text = shortOf(value)
                    onPick(value)
                }
                if (gate != null) gate(value, commit) else commit()
            }
        }
        button.setOnClickListener { open() }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
            isClickable = true
            isFocusable = true
            setOnClickListener { open() }
            addView(titleLine(ctx, label, info, showInfo), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(
                button,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = Ui.dp(ctx, 10)
                },
            )
        }
    }
}
