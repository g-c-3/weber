package io.github.g_c_3.ardour

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

// One choice in a dashboard: the value that is stored, its name, one line under it, and the shorter text for the button.
class PickOption(val value: String, val label: String, val detail: String, val short: String = label)

// The choice dashboard (DECISIONS.md 192): a card that rises over the page with one tile per option, the chosen one
// outlined in ember. A tap on a tile picks it and the card closes; a tap outside, or Back, closes it unchanged. Drawn by
// Ardour (DECISIONS.md 38). From Android 13 the sheet registers its own back callback; below that the screen's
// onBackPressed asks `showing` and `dismiss`.
class PickerSheet(private val activity: Activity) {
    private var backdrop: FrameLayout? = null
    private var card: LinearLayout? = null
    private var backCallback: Any? = null

    val showing: Boolean get() = backdrop != null

    fun show(title: String, intro: String, options: List<PickOption>, current: String, onPick: (String) -> Unit) {
        if (backdrop != null) return
        val dim = FrameLayout(activity).apply {
            background = ColorDrawable(0x66101018)
            isClickable = true
            alpha = 0f
            setOnClickListener { dismiss() }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(activity, 26).toFloat()
                setStroke(Ui.dp(activity, 1), 0x40E8451D)
            }
            elevation = Ui.dp(activity, 14).toFloat()
            outlineSpotShadowColor = 0x70E8451D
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
        val tiles = options.map { PickTile(activity, it, it.value == current) }
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        var done = false
        tiles.forEachIndexed { i, tile ->
            tile.setOnClickListener {
                if (done) return@setOnClickListener
                done = true
                tiles.forEach { it.select(it === tile) }
                // A moment to see the pick land before the card leaves.
                dim.postDelayed({
                    dismiss()
                    if (tile.option.value != current) onPick(tile.option.value)
                }, 170)
            }
            list.addView(
                tile,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = Ui.dp(activity, 8)
                },
            )
        }
        val scroll = CappedScroll(activity, (activity.resources.displayMetrics.heightPixels * 0.58f).toInt()).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        box.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val margin = Ui.dp(activity, 16)
        dim.addView(
            box,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(margin, margin, margin, Ui.dp(activity, 28))
            },
        )
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        backdrop = dim
        card = box
        if (Build.VERSION.SDK_INT >= 33) registerBack()
        box.translationY = Ui.dp(activity, 48).toFloat()
        dim.animate().alpha(1f).setDuration(220).start()
        box.animate().translationY(0f).setDuration(460).setInterpolator(SpringInterpolator()).start()
    }

    fun dismiss() {
        val dim = backdrop ?: return
        val box = card
        backdrop = null
        card = null
        if (Build.VERSION.SDK_INT >= 33) unregisterBack()
        box?.animate()?.translationY(Ui.dp(activity, 48).toFloat())?.setDuration(220)?.start()
        dim.animate().alpha(0f).setDuration(220).withEndAction {
            (dim.parent as? ViewGroup)?.removeView(dim)
        }.start()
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
private class CappedScroll(context: Context, private val cap: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
    }
}

// One option: a round marker, its name and one line under it. The chosen tile has an ember outline and a faint ember wash.
private class PickTile(context: Context, val option: PickOption, selected: Boolean) : LinearLayout(context) {
    private val marker = RadioMark(context, selected)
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
        addView(marker, LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)).apply { marginEnd = Ui.dp(context, 14) })
        addView(texts, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        look(selected)
        Ui.springPress(this)
    }

    fun select(on: Boolean) {
        look(on)
        marker.set(on)
    }

    // The background is set first and the padding after it (NOTES.md 17).
    private fun look(on: Boolean) {
        background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 18).toFloat()
            if (on) {
                setColor(0x14E8451D)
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

// A ring that fills with an ember dot when its tile is the chosen one.
private class RadioMark(context: Context, start: Boolean) : View(context) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2f)
    }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.EMBER }
    private var progress = if (start) 1f else 0f
    private var animator: ValueAnimator? = null

    fun set(on: Boolean) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, if (on) 1f else 0f).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = c - ring.strokeWidth / 2f
        ring.color = ArgbEvaluator().evaluate(progress, Ui.MUTED, Ui.EMBER) as Int
        canvas.drawCircle(c, c, r, ring)
        if (progress > 0f) canvas.drawCircle(c, c, (r - Ui.dp(context, 3.5f)) * progress, core)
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

    private fun titleLine(ctx: Context, label: String, info: String, showInfo: (String, String) -> Unit): View = LinearLayout(ctx).apply {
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
            sheet.show(label, intro, options, chosen) { value ->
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
