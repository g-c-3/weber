package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.net.Uri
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
// be changed. The ending is locked. A name already in the folder is offered with the next free number, and `name` is what the save
// asks for. `onReady` says whether there is a name to save under. The folder is Downloads or one the owner picks (`onPick`), and
// "Always save here" keeps a picked one for later cards (DECISIONS.md 372).
class SaveCard(private val activity: Activity, private val offer: Downloads.Offer, private val isPrivate: Boolean, private val onPick: () -> Unit) {
    private val ending: String = offer.name.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8 || it.length == offer.name.length - 1) "" else ".$it" }
    private val remembered: Uri? = Prefs.getString(activity, Prefs.SAVE_FOLDER, "").ifEmpty { null }?.let { Uri.parse(it) }

    // The chosen folder, its name and what it holds; all null for Downloads.
    var folder: Uri? = null
        private set
    private var label: String? = null
    private var held: Set<String>? = null
    private var always = false

    init {
        remembered?.let { take(it) }
        always = folder != null
    }

    var name: String = Downloads.freeName(activity, offer.name, held)
        private set
    var onReady: ((Boolean) -> Unit)? = null

    private var edit: EditText? = null
    private var hint: TextView? = null
    private var folderName: TextView? = null
    private var useDownloads: TextView? = null
    private var alwaysRow: View? = null
    private var alwaysNote: TextView? = null
    private var alwaysSwitch: ToggleSwitch? = null
    private var privateNote: TextView? = null

    val view: View = build()

    private fun take(tree: Uri): Boolean {
        val found = SaveFolder.label(activity, tree) ?: return false
        folder = tree
        label = found
        held = SaveFolder.names(activity, tree)
        return true
    }

    // A folder just picked, or null to go back to Downloads; this file only, unless "Always save here" is then turned on.
    fun setFolder(tree: Uri?) {
        if (tree == null) {
            folder = null
            label = null
            held = null
        } else if (!take(tree)) return
        always = folder != null && folder == remembered
        showFolder()
        check(edit?.text?.toString().orEmpty())
    }

    // Called on Save: keeps or forgets the folder for later cards.
    fun remember() {
        val chosen = folder ?: return
        if (always) Prefs.setString(activity, Prefs.SAVE_FOLDER, chosen.toString())
        else if (chosen == remembered) Prefs.setString(activity, Prefs.SAVE_FOLDER, "")
    }

    private fun showFolder() {
        folderName?.text = label ?: "Downloads"
        useDownloads?.visibility = if (folder == null) View.GONE else View.VISIBLE
        alwaysSwitch?.on = always
        alwaysRow?.isEnabled = folder != null
        alwaysRow?.alpha = if (folder != null) 1f else 0.4f
        alwaysNote?.text = when {
            folder == null -> "Pick another folder to use this."
            always -> "Turn off: later files go to Downloads."
            else -> "Later files would come here too."
        }
        privateNote?.text = if (folder == null) "A saved file stays on the phone: Shield and Stealth do not delete it."
        else "A saved file stays on the phone: Shield and Stealth do not delete it, and in another folder it is not in the Downloads list."
    }

    // What the typed name will be saved as, said under the field.
    private fun check(text: String) {
        val typed = text.trim()
        val where = label ?: "Downloads"
        if (typed.isEmpty()) {
            hint?.text = "Type a name."
            onReady?.invoke(false)
            return
        }
        // `named` cleans the name of the characters a file cannot carry.
        val wanted = offer.named(typed + ending, null).name
        name = Downloads.freeName(activity, wanted, held)
        hint?.text = if (name == typed + ending) "Saves to $where."
        else if (name != wanted) "“$wanted” is already in $where. It saves as “$name”."
        else "It saves as “$name”."
        onReady?.invoke(true)
    }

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

        val first = name
        val start = first.removeSuffix(ending)
        val shown = SpannableString(start)
        // The number Ardour added stands out in the accent.
        if (first != offer.name) {
            val number = start.lastIndexOf(" (")
            if (number >= 0) shown.setSpan(ForegroundColorSpan(Ui.EMBER), number, start.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val under = Ui.body(activity, if (first != offer.name) "“${offer.name}” is already in ${label ?: "Downloads"}, so a number was added." else "Saves to ${label ?: "Downloads"}.").apply {
            textSize = 12f
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        hint = under
        val input = EditText(activity).apply {
            setText(shown)
            setSingleLine(true)
            textSize = 16f
            setTextColor(Ui.INK)
            background = null
            setPadding(0, dp(2), dp(8), dp(2))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = check(s?.toString().orEmpty())
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        edit = input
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
                addView(input, LinearLayout.LayoutParams(0, tall, 1f))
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
            setOnClickListener { input.requestFocus() }
        }
        addView(field, LinearLayout.LayoutParams(wide, tall).apply { topMargin = dp(18) })
        addView(under, LinearLayout.LayoutParams(wide, tall))
        addView(folderPanel(), LinearLayout.LayoutParams(wide, tall).apply { topMargin = dp(12) })
        if (isPrivate) {
            val warning = Ui.body(activity, "").apply {
                textSize = 12f
                setPadding(dp(4), dp(8), dp(4), 0)
            }
            privateNote = warning
            addView(warning, LinearLayout.LayoutParams(wide, tall))
        }
        showFolder()
        setPadding(0, 0, 0, dp(18))
    }

    private fun folderPanel(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        fun dp(value: Int) = Ui.dp(activity, value)
        val wide = ViewGroup.LayoutParams.MATCH_PARENT
        val tall = ViewGroup.LayoutParams.WRAP_CONTENT
        background = GradientDrawable().apply {
            setColor(Ui.PAPER)
            cornerRadius = dp(16).toFloat()
        }
        setPadding(dp(14), dp(6), dp(10), dp(8))
        fun word(label: String, tap: () -> Unit) = TextView(activity).apply {
            text = label
            textSize = 13f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.EMBER)
            setPadding(dp(8), dp(10), dp(4), dp(10))
            isClickable = true
            isFocusable = true
            Ui.springPress(this)
            setOnClickListener { tap() }
        }
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val named = TextView(activity).apply {
                textSize = 15f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(Ui.INK)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            folderName = named
            addView(named, LinearLayout.LayoutParams(0, tall, 1f))
            val back = word("Use Downloads") { setFolder(null) }
            useDownloads = back
            addView(back, LinearLayout.LayoutParams(tall, tall))
            addView(word("Change") { onPick() }, LinearLayout.LayoutParams(tall, tall))
        }, LinearLayout.LayoutParams(wide, tall))
        addView(View(activity).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(wide, dp(1)))
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), dp(4), dp(2))
            isClickable = true
            isFocusable = true
        }
        val words = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply {
                text = "Always save here"
                textSize = 14f
                setTextColor(Ui.INK)
            })
            val note = Ui.body(activity, "").apply { textSize = 11.5f }
            alwaysNote = note
            addView(note)
        }
        row.addView(words, LinearLayout.LayoutParams(0, tall, 1f))
        val switch = ToggleSwitch(activity, always)
        alwaysSwitch = switch
        row.addView(switch, LinearLayout.LayoutParams(dp(40), dp(22)).apply { marginStart = dp(12) })
        row.setOnClickListener {
            always = !always
            showFolder()
        }
        alwaysRow = row
        addView(row, LinearLayout.LayoutParams(wide, tall))
    }
}
