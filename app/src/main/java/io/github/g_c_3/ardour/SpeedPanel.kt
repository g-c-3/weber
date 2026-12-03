package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

// The card above the player that sets Listen's speed (DECISIONS.md 222): a smooth slider from 0.75× to 2×, any value in between,
// with the usual speeds marked along it. The value shows while the finger moves; the speed changes when it lifts.
class SpeedPanel(context: Context, start: Float, onChange: (Float) -> Unit) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        val pad = Ui.dp(context, 16)
        setPadding(pad, Ui.dp(context, 12), pad, Ui.dp(context, 6))
        background = GradientDrawable().apply {
            setColor(Ui.CARD)
            setStroke(Ui.dp(context, 1), Ui.LINE)
            cornerRadius = Ui.dp(context, 22).toFloat()
        }
        elevation = Ui.dp(context, 6).toFloat()
        val value = TextView(context).apply {
            text = ListenBar.speedText(start)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.EMBER)
        }
        val title = TextView(context).apply {
            text = "Speed"
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
        }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }
        addView(row)
        val slider = PercentSlider(
            context, percentOf(start),
            onMove = { value.text = ListenBar.speedText(speedOf(it)) },
            onTouch = { },
            tickLabels = listOf("0.75", "1", "1.25", "1.5", "1.75", "2"),
        ) { onChange(speedOf(it)) }
        addView(slider, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun speedOf(percent: Int) = Listen.SLOWEST + percent / 100f * (Listen.FASTEST - Listen.SLOWEST)

    private fun percentOf(speed: Float) = ((speed - Listen.SLOWEST) / (Listen.FASTEST - Listen.SLOWEST) * 100f).roundToInt().coerceIn(0, 100)
}
