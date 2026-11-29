package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

// The rows of the site settings (DECISIONS.md 189), shared by Settings (the defaults) and the site screen (a site's own choices).
object SiteSettingsUi {
    private fun titleLine(ctx: Context, label: String, info: String, showInfo: (String, String) -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, Ui.dp(ctx, 6))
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
            addView(titleLine(ctx, label, info, showInfo))
            addView(segments, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    // A heading with a switch on the right; a tap anywhere on the row flips it.
    fun switchLine(ctx: Context, label: String, info: String, initial: Boolean, showInfo: (String, String) -> Unit, onChange: (Boolean) -> Unit): View {
        val switch = ToggleSwitch(ctx, initial)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3))
            isClickable = true
            isFocusable = true
            addView(titleLine(ctx, label, info, showInfo).apply { setPadding(0, 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 22)).apply { marginStart = Ui.dp(ctx, 12) })
            setOnClickListener {
                switch.on = !switch.on
                onChange(switch.on)
            }
        }
    }

    // The defaults for every site: three choices for each permission, a switch for each kind of blocking, and a way into
    // the sites that hold choices of their own.
    fun globalCard(ctx: Context, showInfo: (String, String) -> Unit): View = Ui.card(ctx).apply {
        val options = listOf(SiteRules.ASK to "Ask", SiteRules.ALLOW to "Allow", SiteRules.BLOCK to "Block")
        for (name in SiteRules.PERMISSIONS) {
            addView(choiceRow(ctx, SiteRules.label(name), SiteRules.note(name), options, SiteRules.globalChoice(ctx, name), showInfo) { SiteRules.setGlobal(ctx, name, it) })
            addView(Ui.divider(ctx))
        }
        for (name in SiteRules.BLOCKERS) {
            addView(switchLine(ctx, SiteRules.label(name), SiteRules.note(name), SiteRules.globalChoice(ctx, name) == SiteRules.ON, showInfo) {
                SiteRules.setGlobal(ctx, name, if (it) SiteRules.ON else SiteRules.OFF)
            })
            addView(Ui.divider(ctx))
        }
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
