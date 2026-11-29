package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

// The rows of the site settings (DECISIONS.md 189, 190), shared by Settings (the defaults) and the site screen (a site's own choices).
object SiteSettingsUi {
    private fun titleLine(ctx: Context, label: String, info: String, showInfo: (String, String) -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            TextView(ctx).apply {
                text = label
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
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

    private fun measure(ctx: Context, size: Float, texts: List<String>): Int = TextView(ctx).run {
        textSize = size
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        texts.maxOf { paint.measureText(it) }.toInt()
    }

    // A heading and a line of buttons; the chosen one is filled ember. `options` are (value, text) pairs.
    fun choiceRow(
        ctx: Context,
        label: String,
        info: String,
        options: List<Pair<String, String>>,
        current: String,
        showInfo: (String, String) -> Unit,
        onPick: (String) -> Unit,
    ): View {
        var chosen = current
        val labels = ArrayList<TextView>()
        val segments = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        fun paint() = options.forEachIndexed { i, (value, _) -> Ui.choiceLook(ctx, labels[i], value == chosen) }
        options.forEachIndexed { i, (value, text) ->
            val button = TextView(ctx).apply {
                this.text = text
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 10), Ui.dp(ctx, 4), Ui.dp(ctx, 10))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (value == chosen) return@setOnClickListener
                    chosen = value
                    paint()
                    onPick(value)
                }
            }
            Ui.springPress(button)
            labels.add(button)
            segments.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = Ui.dp(ctx, 8)
            })
        }
        paint()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 12))
            addView(titleLine(ctx, label, info, showInfo).apply { setPadding(0, 0, 0, Ui.dp(ctx, 6)) })
            addView(segments, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    // A slider with one stop per choice, like the tab header sizes: the title, the slider, and the chosen choice at the end.
    // `titleWidth` and `valueWidth` are the same for every row of a card, so the sliders start and end at the same places.
    fun sliderRow(
        ctx: Context,
        label: String,
        info: String,
        values: List<String>,
        texts: List<String>,
        current: String,
        titleWidth: Int,
        valueWidth: Int,
        showInfo: (String, String) -> Unit,
        onPick: (String) -> Unit,
    ): View {
        val start = values.indexOf(current).coerceAtLeast(0)
        val value = TextView(ctx).apply {
            text = texts[start]
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.EMBER)
            gravity = Gravity.CENTER
        }
        val slider = StepSlider(ctx, texts, start, compact = true, onMove = { value.text = texts[it] }) {
            value.text = texts[it]
            onPick(values[it])
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
            addView(titleLine(ctx, label, info, showInfo), LinearLayout.LayoutParams(titleWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 4) })
            addView(value, LinearLayout.LayoutParams(valueWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    fun titleWidth(ctx: Context, labels: List<String>) = measure(ctx, 16f, labels) + Ui.dp(ctx, 30)

    fun valueWidth(ctx: Context, texts: List<String>) = measure(ctx, 14f, texts) + Ui.dp(ctx, 12)

    // The rows for a card of permissions, one slider each (values and texts as the sliders need them).
    fun permissionRows(
        ctx: Context,
        card: LinearLayout,
        names: List<String>,
        values: List<String>,
        texts: List<String>,
        current: (String) -> String,
        showInfo: (String, String) -> Unit,
        onPick: (String, String) -> Unit,
    ) {
        val titleWidth = titleWidth(ctx, names.map { SiteRules.label(it) })
        val valueWidth = valueWidth(ctx, texts)
        names.forEachIndexed { i, name ->
            if (i > 0) card.addView(Ui.divider(ctx))
            card.addView(sliderRow(ctx, SiteRules.label(name), SiteRules.note(name), values, texts, current(name), titleWidth, valueWidth, showInfo) { onPick(name, it) })
        }
    }

    // A small arrow that points down and turns up when the list under it is open.
    private class Chevron(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = Ui.dp(context, 2).toFloat()
        }

        override fun onDraw(canvas: Canvas) {
            paint.color = if (rotation > 90f) Ui.EMBER else Ui.MUTED
            val w = width / 2f
            val h = height / 2f
            val s = Ui.dp(context, 5).toFloat()
            canvas.drawLine(w - s, h - s / 2, w, h + s / 2, paint)
            canvas.drawLine(w, h + s / 2, w + s, h - s / 2, paint)
        }
    }

    // A blocker: its switch, and an arrow that opens the list of levels (Lite, Strong, Extreme) under the row.
    fun levelRow(ctx: Context, blocker: String, levelName: String, showInfo: (String, String) -> Unit): View {
        val switch = ToggleSwitch(ctx, SiteRules.globalChoice(ctx, blocker) == SiteRules.ON)
        var level = SiteRules.globalChoice(ctx, levelName)
        val summary = TextView(ctx).apply {
            text = SiteRules.levelLabel(level)
            textSize = 13f
            setTextColor(Ui.MUTED)
        }
        val chevron = Chevron(ctx)
        val options = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val names = ArrayList<TextView>()
        fun paint() = SiteRules.LEVEL_VALUES.forEachIndexed { i, v -> names[i].setTextColor(if (v == level) Ui.EMBER else Ui.INK) }
        val container = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun toggleList() {
            TransitionManager.beginDelayedTransition(container)
            val open = options.visibility != View.VISIBLE
            options.visibility = if (open) View.VISIBLE else View.GONE
            chevron.animate().rotation(if (open) 180f else 0f).setDuration(200).withStartAction { chevron.invalidate() }.withEndAction { chevron.invalidate() }.start()
        }
        for (v in SiteRules.LEVEL_VALUES) {
            val name = TextView(ctx).apply {
                text = SiteRules.levelLabel(v)
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            names.add(name)
            options.addView(
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
                    isClickable = true
                    isFocusable = true
                    addView(name)
                    addView(Ui.body(ctx, SiteRules.levelNote(blocker, v)).apply { textSize = 12.5f })
                    setOnClickListener {
                        level = v
                        SiteRules.setGlobal(ctx, levelName, v)
                        summary.text = SiteRules.levelLabel(v)
                        paint()
                        toggleList()
                    }
                },
            )
        }
        paint()
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3))
            isClickable = true
            isFocusable = true
            addView(titleLine(ctx, SiteRules.label(blocker), SiteRules.note(blocker), showInfo))
            addView(chevron, LinearLayout.LayoutParams(Ui.dp(ctx, 28), Ui.dp(ctx, 28)))
            addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
            addView(summary, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = Ui.dp(ctx, 10) })
            addView(switch, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 22)))
            setOnClickListener {
                switch.on = !switch.on
                SiteRules.setGlobal(ctx, blocker, if (switch.on) SiteRules.ON else SiteRules.OFF)
            }
        }
        chevron.isClickable = true
        chevron.setOnClickListener { toggleList() }
        summary.setOnClickListener { toggleList() }
        container.addView(header)
        container.addView(options)
        return container
    }

    // The defaults for every site: a slider for each permission (Ask, Allow, Block), a switch and a level list for each
    // kind of blocking, and a way into the sites that hold choices of their own.
    fun globalCard(ctx: Context, showInfo: (String, String) -> Unit): View = Ui.card(ctx).apply {
        permissionRows(
            ctx, this, SiteRules.PERMISSIONS,
            listOf(SiteRules.ASK, SiteRules.ALLOW, SiteRules.BLOCK), listOf("Ask", "Allow", "Block"),
            { SiteRules.globalChoice(ctx, it) }, showInfo,
        ) { name, value -> SiteRules.setGlobal(ctx, name, value) }
        addView(Ui.divider(ctx))
        addView(levelRow(ctx, SiteRules.ADS, SiteRules.ADS_LEVEL, showInfo))
        addView(Ui.divider(ctx))
        addView(levelRow(ctx, SiteRules.TRACKERS, SiteRules.TRACKERS_LEVEL, showInfo))
        addView(Ui.divider(ctx))
        val count = SiteRules.sitesWithRules(ctx).size
        addView(
            TextView(ctx).apply {
                text = if (count == 0) "Sites with their own choices" else "Sites with their own choices ($count)"
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Ui.EMBER)
                setPadding(0, Ui.dp(ctx, 12), 0, Ui.dp(ctx, 8))
                isClickable = true
                isFocusable = true
                setOnClickListener { ctx.startActivity(Intent(ctx, SiteSettingsActivity::class.java)) }
            },
        )
    }
}
