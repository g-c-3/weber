package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

// Link check (DECISIONS.md 356): a held text link shows where it goes before it is followed. Everything on the card comes from
// the address written on the link; nothing is asked of any server, so where a redirect ends is not known.
class LinkCard(private val activity: Activity) {
    private var cover: View? = null
    private var card: View? = null

    val showing: Boolean get() = cover != null

    fun show(address: String, removed: Int, onCopy: () -> Unit, onNewTab: () -> Unit, onOpen: () -> Unit) {
        dismiss()
        val pad = Ui.dp(activity, 24)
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
                setStroke(Ui.dp(activity, 1), Ui.accentA(0x40))
            }
            elevation = Ui.dp(activity, 14).toFloat()
            outlineSpotShadowColor = Ui.accentA(0x70)
            setPadding(pad, pad, pad, Ui.dp(activity, 16))
            isClickable = true
        }
        box.addView(Ui.body(activity, "Where this link goes").apply { textSize = 13f })
        // The site, large; a long name keeps its end, which is the part that tells whose it is.
        box.addView(TextView(activity).apply {
            text = Uri.parse(address).host.orEmpty()
            textSize = 24f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Ui.INK)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.START
            setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 10))
        })
        box.addView(TextView(activity).apply {
            text = address
            textSize = 13f
            setTextColor(Ui.MUTED)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                setColor(Ui.PAPER)
                cornerRadius = Ui.dp(activity, 14).toFloat()
            }
            setPadding(Ui.dp(activity, 14), Ui.dp(activity, 10), Ui.dp(activity, 14), Ui.dp(activity, 10))
        })
        if (removed > 0) {
            box.addView(Ui.body(activity, if (removed == 1) "1 tracking tag removed" else "$removed tracking tags removed").apply {
                textSize = 13f
                setTextColor(Ui.EMBER)
                setPadding(0, Ui.dp(activity, 10), 0, 0)
            })
        }
        fun quiet(words: String, tap: () -> Unit) = TextView(activity).apply {
            text = words
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.MUTED)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(activity, 16), Ui.dp(activity, 15), Ui.dp(activity, 16), Ui.dp(activity, 15))
            isClickable = true
            Ui.springPress(this)
            setOnClickListener {
                dismiss()
                tap()
            }
        }
        val open = Ui.pillButton(activity, "Open").apply {
            setOnClickListener {
                dismiss()
                onOpen()
            }
        }
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        box.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(0, Ui.dp(activity, 18), 0, 0)
            addView(quiet("Copy", onCopy), LinearLayout.LayoutParams(wrap, wrap))
            addView(quiet("New tab", onNewTab), LinearLayout.LayoutParams(wrap, wrap))
            addView(open, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = Ui.dp(activity, 8) })
        }, ViewGroup.LayoutParams.MATCH_PARENT, wrap)
        box.clipChildren = false
        box.clipToPadding = false
        val margin = Ui.dp(activity, 16)
        dim.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wrap, Gravity.BOTTOM).apply {
            setMargins(margin, margin, margin, Ui.dp(activity, 28))
        })
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover = dim
        card = box
        box.translationY = Ui.dp(activity, 48).toFloat()
        dim.animate().alpha(1f).setDuration(220).start()
        box.animate().translationY(0f).setDuration(460).setInterpolator(SpringInterpolator()).start()
    }

    fun dismiss() {
        val dim = cover ?: return
        cover = null
        card?.animate()?.translationY(Ui.dp(activity, 48).toFloat())?.setDuration(220)?.start()
        card = null
        dim.animate().alpha(0f).setDuration(220).withEndAction { (dim.parent as? ViewGroup)?.removeView(dim) }.start()
    }
}
