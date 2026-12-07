package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.NumberFormat

// Settings > Site settings > Privacy report (DECISIONS.md 263): the totals of what Ardour stopped on this phone and the sites that
// stopped the most. The numbers are read once when the screen opens; nothing is sent anywhere.
class PrivacyReportActivity : Activity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val pad = Ui.dp(this, 20)
        val totals = PrivacyReport.totals(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        column.addView(PageHeader(this, "Privacy report") { finish() }, LinearLayout.LayoutParams(match, Ui.dp(this, 44)))
        column.addView(Ui.body(this, "What Ardour stopped for you, counted on this phone only.").apply {
            setPadding(Ui.dp(this@PrivacyReportActivity, 4), Ui.dp(this@PrivacyReportActivity, 16), Ui.dp(this@PrivacyReportActivity, 4), 0)
        })
        column.addView(pair(metric("Ads stopped", totals.ads), metric("Trackers stopped", totals.trackers)), LinearLayout.LayoutParams(match, wrap).apply {
            topMargin = Ui.dp(this@PrivacyReportActivity, 20)
        })
        column.addView(pair(metric("Font files stopped", totals.fonts), metric("Links cleaned", totals.links)), LinearLayout.LayoutParams(match, wrap).apply {
            topMargin = Ui.dp(this@PrivacyReportActivity, 12)
        })
        column.addView(topCard(totals.top), LinearLayout.LayoutParams(match, wrap).apply { topMargin = Ui.dp(this@PrivacyReportActivity, 12) })
        column.addView(Ui.body(this, "Kept as numbers and site names, never page addresses. Shield and Stealth tabs are not counted.").apply {
            setPadding(Ui.dp(this@PrivacyReportActivity, 4), Ui.dp(this@PrivacyReportActivity, 16), Ui.dp(this@PrivacyReportActivity, 4), 0)
        })
        val clear = Ui.secondaryButton(this, "Clear report")
        clear.setOnClickListener {
            PrivacyReport.clear(this)
            recreate()
        }
        column.addView(clear, LinearLayout.LayoutParams(match, wrap).apply { topMargin = Ui.dp(this@PrivacyReportActivity, 20) })
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(match, wrap))
            // Edge to edge at target SDK 36: keep content clear of the system bars.
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom,
                )
                insets
            }
        }
        setContentView(scroll)
        Ui.styleWindow(window)
        if (savedInstanceState == null) Ui.enter((0 until column.childCount).map { column.getChildAt(it) })
    }

    private fun format(n: Int): String = NumberFormat.getIntegerInstance().format(n)

    // Two cards side by side, equal width.
    private fun pair(a: View, b: View): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(this@PrivacyReportActivity, 6) })
        addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@PrivacyReportActivity, 6) })
    }

    // A total: the label small above, the number large in the accent's second colour.
    private fun metric(label: String, value: Int): View {
        val ctx = this
        return Ui.card(ctx).apply {
            setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14))
            addView(TextView(ctx).apply {
                text = label
                textSize = 13f
                setTextColor(Ui.MUTED)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(ctx).apply {
                text = format(value)
                textSize = 26f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Ui.AMBER)
                maxLines = 1
                setPadding(0, Ui.dp(ctx, 4), 0, 0)
            })
        }
    }

    // The sites that stopped the most requests, one row each; a line of its own when nothing was stopped yet.
    private fun topCard(rows: List<Pair<String, Int>>): View {
        val ctx = this
        return Ui.card(ctx).apply {
            setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 14), Ui.dp(ctx, 20), Ui.dp(ctx, 10))
            addView(TextView(ctx).apply {
                text = "Most stopped"
                textSize = 13f
                setTextColor(Ui.MUTED)
            })
            if (rows.isEmpty()) {
                addView(Ui.body(ctx, "Nothing yet. Counting starts with the next page you open.").apply { setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 4)) })
            }
            rows.forEachIndexed { i, (name, count) ->
                if (i > 0) addView(Ui.divider(ctx))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10))
                    addView(TextView(ctx).apply {
                        text = name
                        textSize = 15f
                        setTextColor(Ui.INK)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(TextView(ctx).apply {
                        text = format(count)
                        textSize = 14f
                        setTextColor(Ui.MUTED)
                    })
                })
            }
        }
    }
}
