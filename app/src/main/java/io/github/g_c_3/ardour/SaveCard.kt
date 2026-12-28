package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

// What the save card shows above its two buttons (DECISIONS.md 371): the file's tile, its size and site, and its name, which can
// be changed. The ending is locked. A name already in Downloads is offered with the next free number, and `name` is what the save
// asks for. `onReady` says whether there is a name to save under.
class SaveCard(private val activity: Activity, private val offer: Downloads.Offer, private val isPrivate: Boolean) {
    private val ending: String = offer.name.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8 || it.length == offer.name.length - 1) "" else ".$it" }
    private val first: String = Downloads.freeName(activity, offer.name)

    var name: String = first
        private set
    var onReady: ((Boolean) -> Unit)? = null

    val view: View = build()

    private fun build(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        fun dp(value: Int) = Ui.dp(activity, value)
        val wide = ViewGroup.LayoutParams.MATCH_PARENT
        val tall = ViewGroup.LayoutParams.WRAP_CONTENT

        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(FileTile(activity, FileKind.of(offer.name)), LinearLayout.LayoutParams(dp(60), dp(60)).apply { marginEnd = dp(14) })
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.title(activity, if (offer.image) "Save this image?" else "Save this file?").apply { textSize = 20f })
                val from = if (offer.host.isEmpty()) "made by the page" else "from ${offer.host}"
                addView(Ui.body(activity, if (offer.length > 0) "${Downloads.sizeText(offer.length)} · $from" else from).apply { textSize = 13f })
            }, LinearLayout.LayoutParams(0, tall, 1f))
        }
        addView(head, LinearLayout.LayoutParams(wide, tall))

        val start = first.removeSuffix(ending)
        val shown = SpannableString(start)
        // The number Ardour added stands out in the accent.
        if (first != offer.name) {
            val number = start.lastIndexOf(" (")
            if (number >= 0) shown.setSpan(ForegroundColorSpan(Ui.EMBER), number, start.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val hint = Ui.body(activity, if (first != offer.name) "“${offer.name}” is already in Downloads, so a number was added." else "Saves to Downloads.").apply {
            textSize = 12f
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        val edit = EditText(activity).apply {
            setText(shown)
            setSingleLine(true)
            textSize = 16f
            setTextColor(Ui.INK)
            background = null
            setPadding(0, dp(2), dp(8), dp(2))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val typed = s?.toString()?.trim().orEmpty()
                    if (typed.isEmpty()) {
                        hint.text = "Type a name."
                        onReady?.invoke(false)
                        return
                    }
                    // `named` cleans the name of the characters a file cannot carry.
                    val wanted = offer.named(typed + ending, null).name
                    name = Downloads.freeName(activity, wanted)
                    hint.text = if (name == typed + ending) "Saves to Downloads."
                    else if (name != wanted) "“$wanted” is already in Downloads. It saves as “$name”."
                    else "It saves as “$name”."
                    onReady?.invoke(true)
                }

                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        val field = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.PAPER)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Ui.EMBER)
            }
            setPadding(dp(14), dp(8), dp(10), dp(8))
            addView(TextView(activity).apply {
                text = "Name"
                textSize = 11f
                setTextColor(Ui.EMBER)
            })
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(edit, LinearLayout.LayoutParams(0, tall, 1f))
                if (ending.isNotEmpty()) addView(TextView(activity).apply {
                    text = ending
                    textSize = 13f
                    setTextColor(Ui.MUTED)
                    background = GradientDrawable().apply {
                        setColor(Ui.CARD)
                        cornerRadius = dp(8).toFloat()
                    }
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                }, LinearLayout.LayoutParams(tall, tall))
            }, LinearLayout.LayoutParams(wide, tall))
            setOnClickListener { edit.requestFocus() }
        }
        addView(field, LinearLayout.LayoutParams(wide, tall).apply { topMargin = dp(18) })
        addView(hint, LinearLayout.LayoutParams(wide, tall))
        if (isPrivate) addView(Ui.body(activity, "A saved file stays in Downloads: Shield and Stealth do not delete it.").apply {
            textSize = 12f
            setPadding(dp(4), dp(8), dp(4), 0)
        })
        setPadding(0, 0, 0, dp(18))
    }
}
