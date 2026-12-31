package io.github.g_c_3.ardour

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

// Peek (DECISIONS.md 392): a held link's page in a card over the page, with Open and New tab. The page view comes from
// `EngineAdapter.createPeek` and ends with the card. The header always shows the host of the page in the card.
class PeekCard(private val activity: Activity) {
    private var cover: View? = null
    private var card: View? = null
    private var page: View? = null

    val showing: Boolean get() = cover != null

    fun show(address: String, open: (String) -> Unit, newTab: (String) -> Unit) {
        drop()
        val dim = FrameLayout(activity).apply {
            background = ColorDrawable(0x66101018)
            isClickable = true
            setOnClickListener { dismiss() }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Ui.LINE)
            }
            elevation = dp(14).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
        }
        val name = line(17f, Ui.INK, true, TextUtils.TruncateAt.END)
        // A long host keeps its end, which is the part that tells whose it is.
        val host = line(13f, Ui.MUTED, false, TextUtils.TruncateAt.START)
        val words = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), 0, dp(10), 0)
            addView(name)
            addView(host)
        }
        box.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(CloseMark(activity).apply {
                contentDescription = "Close"
                background = round(soft(), 20)
                press(this) { dismiss() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
        })
        val bar = View(activity).apply {
            setBackgroundColor(Ui.EMBER)
            pivotX = 0f
            scaleX = 0.05f
        }
        box.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).apply { topMargin = dp(10) })
        val notice = line(14f, Ui.INK, false, TextUtils.TruncateAt.END).apply {
            maxLines = 3
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = round(Ui.cardAlpha(0xF7), 18)
            visibility = View.GONE
        }
        fun label(url: String?, title: String?) {
            val at = url?.let { Uri.parse(it).host }.orEmpty()
            if (at.isEmpty()) return
            host.text = at
            name.text = title?.trim().orEmpty().ifEmpty { at.removePrefix("www.") }
        }
        label(address, null)
        val events = object : PeekListener {
            override fun onAddress(url: String?, title: String?) = label(url, title)

            override fun onProgress(percent: Int) {
                bar.scaleX = percent.coerceIn(5, 100) / 100f
                bar.visibility = if (percent >= 100) View.INVISIBLE else View.VISIBLE
            }

            override fun onFailed(why: String) {
                notice.text = why
                (notice.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER
                notice.visibility = View.VISIBLE
                notice.requestLayout()
            }

            override fun onFileOffered() {
                notice.text = "Open the page to save files."
                (notice.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                notice.visibility = View.VISIBLE
                notice.requestLayout()
                notice.postDelayed({ notice.visibility = View.GONE }, 2500L)
            }

            override fun onGone() = drop()
        }
        val view = EngineAdapter.createPeek(activity, address, events)
        val area = FrameLayout(activity).apply {
            background = round(Ui.PAPER, 16)
            clipToOutline = true
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(notice, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(12), dp(12), dp(12), dp(12))
            })
        }
        box.addView(area, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(activity)
        buttons.addView(button("New tab", false) {
            val seen = EngineAdapter.peekAddress(view) ?: address
            dismiss()
            newTab(seen)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(button("Open", true) {
            val seen = EngineAdapter.peekAddress(view) ?: address
            dismiss()
            open(seen)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        box.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        dim.addView(box, FrameLayout.LayoutParams(CardMotion.width(activity), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER).apply {
            setMargins(0, dp(24), 0, dp(24))
        })
        // The phone turned: the card takes the new room's width.
        dim.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (oldRight - oldLeft > 0 && right - left != oldRight - oldLeft) {
                box.post {
                    box.layoutParams.width = minOf(right - left - dp(32), dp(448))
                    box.requestLayout()
                }
            }
        }
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover = dim
        card = box
        page = view
        CardMotion.enter(box, dim)
    }

    // Closes with the card's motion; the page view ends once the card has gone.
    fun dismiss() {
        val dim = cover ?: return
        val box = card
        val view = page
        cover = null
        card = null
        page = null
        CardMotion.exit(box, dim) { end(dim, view) }
    }

    // Closes at once, for a screen that is leaving or being rebuilt.
    fun drop() {
        val dim = cover ?: return
        val view = page
        cover = null
        card = null
        page = null
        end(dim, view)
    }

    private fun end(dim: View, view: View?) {
        (dim.parent as? ViewGroup)?.removeView(dim)
        view?.let { EngineAdapter.closePeek(it) }
    }

    private fun button(words: String, filled: Boolean, tap: () -> Unit) = line(16f, if (filled) Ui.ON_ACCENT else Ui.EMBER, true, TextUtils.TruncateAt.END).apply {
        text = words
        gravity = Gravity.CENTER
        setPadding(0, dp(14), 0, dp(14))
        background = GradientDrawable().apply {
            setColor(if (filled) Ui.EMBER else Ui.CARD)
            cornerRadius = dp(28).toFloat()
            if (!filled) setStroke(dp(2), Ui.EMBER)
        }
        press(this, tap)
    }

    private fun press(view: View, tap: () -> Unit) {
        view.isClickable = true
        view.isFocusable = true
        Ui.springPress(view)
        view.setOnClickListener { tap() }
    }

    private fun line(size: Float, color: Int, strong: Boolean, cut: TextUtils.TruncateAt) = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(activity, size))
        setTextColor(color)
        maxLines = 1
        ellipsize = cut
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun soft(): Int = (Ui.LINE and 0x00FFFFFF) or 0x55000000

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(n: Int): Int = Ui.dp(activity, n)
}

// The cross of the close button, drawn in the middle of its disc.
private class CloseMark(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = Ui.dp(context, 2).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        stroke.color = Ui.INK
        val half = width * 0.16f
        val x = width / 2f
        val y = height / 2f
        canvas.drawLine(x - half, y - half, x + half, y + half, stroke)
        canvas.drawLine(x + half, y - half, x - half, y + half, stroke)
    }
}
