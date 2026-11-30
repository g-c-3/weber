package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

class Accent(val key: String, val label: String, val color: Int)

// The twelve accent colours of the colour menu (DECISIONS.md 197): Black, White and Ember, then nine neons. Ember is the
// default. The colour in force can differ a little from the one shown here: Ui moves one that is too faint against the card
// toward the other pole until it reads.
object Accents {
    const val DEFAULT = "ember"

    val ALL = listOf(
        Accent("black", "Black", 0xFF000000.toInt()),
        Accent("white", "White", 0xFFFFFFFF.toInt()),
        Accent("ember", "Ember", 0xFFE8451D.toInt()),
        Accent("orange", "Orange", 0xFFFF8A00.toInt()),
        Accent("yellow", "Yellow", 0xFFFFE600.toInt()),
        Accent("lime", "Lime", 0xFFB2FF00.toInt()),
        Accent("green", "Green", 0xFF00E676.toInt()),
        Accent("aqua", "Aqua", 0xFF00F0C8.toInt()),
        Accent("cyan", "Cyan", 0xFF00D9FF.toInt()),
        Accent("blue", "Blue", 0xFF3D7BFF.toInt()),
        Accent("violet", "Violet", 0xFF9B5CFF.toInt()),
        Accent("pink", "Pink", 0xFFFF2DAA.toInt()),
    )

    fun find(key: String): Accent = ALL.firstOrNull { it.key == key } ?: ALL.first { it.key == DEFAULT }
}

// The colour menu: a long press on the three-dot button opens it. Three swatches to a row; a tap picks one, the card
// closes, and the screen is built again in the new colour.
object AccentPicker {
    fun show(activity: Activity, sheet: PickerSheet, current: String, onPick: (String) -> Unit) {
        if (sheet.showing) return
        val swatches = Accents.ALL.map { Swatch(activity, it, it.key == current) }
        var done = false
        val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        swatches.chunked(3).forEachIndexed { r, row ->
            val line = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (swatch in row) {
                swatch.setOnClickListener {
                    if (done) return@setOnClickListener
                    done = true
                    swatches.forEach { it.select(it === swatch) }
                    grid.postDelayed({
                        sheet.dismiss { if (swatch.accent.key != current) onPick(swatch.accent.key) }
                    }, 170)
                }
                line.addView(swatch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(
                line,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (r > 0) topMargin = Ui.dp(activity, 6)
                },
            )
        }
        sheet.present("Colour", "The colour of buttons, lines and highlights.", grid)
    }
}

// One swatch: a round colour with its name under it. The chosen one has a ring around it and a bold name.
private class Swatch(context: Context, val accent: Accent, selected: Boolean) : LinearLayout(context) {
    private val dot = SwatchDot(context, accent.color, selected)
    private val name = TextView(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 8))
        contentDescription = accent.label
        addView(dot, LayoutParams(Ui.dp(context, 56), Ui.dp(context, 56)))
        name.apply {
            text = accent.label
            textSize = 13f
            gravity = Gravity.CENTER
        }
        addView(name, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(context, 4) })
        look(selected)
        Ui.springPress(this)
    }

    fun select(on: Boolean) {
        look(on)
        dot.set(on)
    }

    private fun look(on: Boolean) {
        name.setTextColor(if (on) Ui.INK else Ui.MUTED)
        name.typeface = Typeface.create("sans-serif-medium", if (on) Typeface.BOLD else Typeface.NORMAL)
    }
}

// The colour as a disc with a fine rim, so Black on a dark card and White on a light one still show; the chosen one is
// circled by a ring that grows in.
private class SwatchDot(context: Context, private val color: Int, start: Boolean) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 1.5f)
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2.5f)
    }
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
        val outer = c - ring.strokeWidth / 2f
        val disc = c - Ui.dp(context, 9f)
        fill.color = color
        canvas.drawCircle(c, c, disc, fill)
        rim.color = Ui.LINE
        canvas.drawCircle(c, c, disc, rim)
        if (progress > 0f) {
            ring.color = Ui.INK
            ring.alpha = (255 * progress).toInt()
            canvas.drawCircle(c, c, disc + (outer - disc) * progress, ring)
        }
    }
}
