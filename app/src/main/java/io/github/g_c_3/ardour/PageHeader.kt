package io.github.g_c_3.ardour

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

// Top row of Settings and Diagnostics (DECISIONS.md 149): round back button, the page title beside it, and on Settings the
// search button at the right end. The title fades as the search field unfolds over it.
class PageHeader(context: Context, titleText: String, onBack: () -> Unit) : FrameLayout(context) {
    private val title = Ui.title(context, titleText).apply { textSize = 28f }
    private val titleBox = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    init {
        addView(BackButton(context).apply {
            contentDescription = "Back"
            setOnClickListener { onBack() }
        }, LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44), Gravity.START or Gravity.CENTER_VERTICAL))
        titleBox.addView(title)
        addView(titleBox, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = Ui.dp(context, 56)
        })
    }

    // A small "i" right after the title (DECISIONS.md 193), centred on the middle of the title's last letter: its height is
    // read from the title's own font, so the mark follows the font and the size.
    fun addInfo(onTap: () -> Unit) {
        val info = InfoButton(context).apply {
            contentDescription = "About " + title.text
            setOnClickListener { onTap() }
        }
        titleBox.addView(info, LinearLayout.LayoutParams(Ui.dp(context, 30), Ui.dp(context, 30)).apply { marginStart = Ui.dp(context, 4) })
        titleBox.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val last = title.text.takeLast(1).toString()
            val box = android.graphics.Rect()
            title.paint.getTextBounds(last, 0, last.length, box)
            val letterMiddle = title.top + title.baseline + (box.top + box.bottom) / 2f
            // The drawn "i" sits a little above the middle of its view.
            val markMiddle = info.top + info.height / 2f - Ui.dp(context, 0.375f)
            val shift = letterMiddle - markMiddle
            if (Math.abs(info.translationY - shift) > 0.5f) info.translationY = shift
        }
    }

    fun attach(field: SearchField) {
        addView(field, LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44), Gravity.END or Gravity.CENTER_VERTICAL))
    }

    // 0 = search folded (title shown), 1 = unfolded (title gone).
    fun foldTitle(unfolded: Float) {
        titleBox.alpha = 1f - (unfolded / 0.5f).coerceIn(0f, 1f)
    }
}
