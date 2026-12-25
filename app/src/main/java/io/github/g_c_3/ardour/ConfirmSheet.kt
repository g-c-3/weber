package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

// One tickable choice on a confirmation card: a title, one line under it and its starting state.
class Choice(val label: String, val detail: String, val checked: Boolean)

// A confirmation card over the page, drawn by Ardour (DECISIONS.md 38): a dimmed backdrop, a card that rises in with a
// spring, optional tickable choices, a quiet Cancel (own label and action on request) and a glowing confirm button. A
// tap outside the card, or Back, cancels without running the quiet button's action. With choices, the confirm button dims while none is ticked and hands back the ticked states in order.
class ConfirmSheet(private val activity: Activity, private val onChange: () -> Unit) {
    private var backdrop: FrameLayout? = null
    private var card: LinearLayout? = null
    private var dismissHook: (() -> Unit)? = null

    val showing: Boolean get() = backdrop != null

    // The text typed in the card's field, when it has one (DECISIONS.md 243).
    var fieldText: String = ""
        private set
    private var fieldView: android.widget.EditText? = null

    // Builds the card and rises it in. Cancel, a tap outside and Back dismiss it; confirm hands back the ticked states.
    fun show(
        title: String,
        body: String,
        confirm: String,
        choices: List<Choice> = emptyList(),
        cancelLabel: String = "Cancel",
        onCancelTap: (() -> Unit)? = null,
        dangerConfirm: Boolean = false,
        infoOnly: Boolean = false,
        field: String? = null,
        fieldHint: String = "example.com",
        fieldNumeric: Boolean = false,
        fieldPlain: Boolean = false,
        choicesOptional: Boolean = false,
        onPickPicture: (() -> Unit)? = null, // the icon preview and "Upload Icon" row under the choices (DECISIONS.md 347, 351)
        onDismiss: (() -> Unit)? = null, // runs when the card closes by any way, before a button's own action (DECISIONS.md 308)
        onConfirm: (List<Boolean>) -> Unit,
    ) {
        if (backdrop != null) return
        dismissHook = onDismiss
        fieldText = field ?: ""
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
            setPadding(Ui.dp(activity, 24), Ui.dp(activity, 24), Ui.dp(activity, 24), Ui.dp(activity, 16))
            isClickable = true
        }
        box.addView(Ui.title(activity, title).apply { textSize = 20f })
        box.addView(
            Ui.body(activity, body).apply {
                if (infoOnly) justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
                textSize = 15f
                setPadding(0, Ui.dp(activity, 10), 0, Ui.dp(activity, if (choices.isEmpty()) 22 else 12))
            },
        )
        if (field != null) {
            val edit = android.widget.EditText(activity).apply {
                setText(field)
                setSelection(text.length)
                setSingleLine(true)
                textSize = 16f
                setTextColor(Ui.INK)
                setHintTextColor(Ui.MUTED)
                hint = fieldHint
                // A plain field is a name: capital letters, no address keyboard (DECISIONS.md 298).
                inputType = if (fieldNumeric) android.text.InputType.TYPE_CLASS_NUMBER
                else if (fieldPlain) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
                else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                background = GradientDrawable().apply {
                    setColor(Ui.PAPER)
                    cornerRadius = Ui.dp(activity, 16).toFloat()
                    setStroke(Ui.dp(activity, 1), Ui.accentA(0x66))
                }
                setPadding(Ui.dp(activity, 16), Ui.dp(activity, 12), Ui.dp(activity, 16), Ui.dp(activity, 12))
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(s: android.text.Editable?) {
                        fieldText = s?.toString() ?: ""
                        onFieldChanged?.invoke()
                    }
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                })
            }
            fieldView = edit
            box.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(activity, 18)
            })
        }
        val states = choices.map { it.checked }.toMutableList()
        var confirmButton: TextView? = null
        val refreshConfirm = { confirmButton?.let { Ui.setBusy(it, choices.isNotEmpty() && !choicesOptional && states.none { on -> on }) } }
        choices.forEachIndexed { i, choice ->
            box.addView(
                ChoiceRow(activity, choice) { on ->
                    states[i] = on
                    refreshConfirm()
                },
            )
        }
        if (onPickPicture != null) box.addView(pictureRow(onPickPicture))
        if (choices.isNotEmpty()) box.addView(View(activity), LinearLayout.LayoutParams(1, Ui.dp(activity, 10)))
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val quietCancel = TextView(activity).apply {
            text = cancelLabel
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.MUTED)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(activity, 20), Ui.dp(activity, 15), Ui.dp(activity, 20), Ui.dp(activity, 15))
            isClickable = true
            setOnClickListener {
                dismiss()
                onCancelTap?.invoke()
            }
        }
        Ui.springPress(quietCancel)
        // A destructive confirm sits faded in neon red and lights up when pressed; the other button becomes the glowing one.
        val cancel = if (dangerConfirm) {
            Ui.pillButton(activity, cancelLabel).apply {
                // Ember outline over the glow (DECISIONS.md 163).
                foreground = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Ui.dp(activity, 28).toFloat()
                    setColor(0)
                    setStroke(Ui.dp(activity, 2), Ui.EMBER)
                }
                setOnClickListener {
                    dismiss()
                    onCancelTap?.invoke()
                }
            }
        } else {
            quietCancel
        }
        val go = if (dangerConfirm) {
            dangerButton(confirm) { onConfirm(states.toList()) }
        } else {
            Ui.pillButton(activity, confirm).apply {
                setOnClickListener {
                    dismiss()
                    onConfirm(states.toList())
                }
            }
        }
        confirmButton = go
        fieldView?.setOnEditorActionListener { _, _, _ ->
            go.performClick()
            true
        }
        refreshConfirm()
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val first = if (dangerConfirm) go else cancel
        val second = if (dangerConfirm) cancel else go
        if (infoOnly) {
            row.addView(go, LinearLayout.LayoutParams(wrap, wrap))
        } else {
            row.addView(first, LinearLayout.LayoutParams(wrap, wrap))
            row.addView(second, LinearLayout.LayoutParams(wrap, wrap).apply { if (dangerConfirm) marginStart = Ui.dp(activity, 12) })
        }
        box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val margin = Ui.dp(activity, 16)
        dim.addView(
            box,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, if (field != null) Gravity.TOP else Gravity.BOTTOM).apply {
                // A card with a field sits near the top, so the keyboard never covers it.
                setMargins(margin, if (field != null) Ui.dp(activity, 96) else margin, margin, Ui.dp(activity, 28))
            },
        )
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        backdrop = dim
        card = box
        box.translationY = Ui.dp(activity, if (field != null) -48 else 48).toFloat()
        dim.animate().alpha(1f).setDuration(220).start()
        box.animate().translationY(0f).setDuration(460).setInterpolator(SpringInterpolator()).start()
        fieldView?.let { edit ->
            edit.requestFocus()
            edit.postDelayed({
                (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(edit, 0)
            }, 300)
        }
        onChange()
    }

    private var picturePreview: android.widget.ImageView? = null
    private var pictureLabel: TextView? = null
    private var pictureStatus: TextView? = null
    private var pictureWait: android.animation.ObjectAnimator? = null

    // Runs on every change of the card's text field; cleared when the card closes.
    var onFieldChanged: (() -> Unit)? = null

    // A square that shows the icon the pin will get, beside the words that open the phone's picker (DECISIONS.md 351).
    private fun pictureRow(pick: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(activity, 8), 0, Ui.dp(activity, 8))
        isClickable = true
        isFocusable = true
        val side = Ui.dp(activity, 56)
        val preview = android.widget.ImageView(activity).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply {
                setColor(Ui.PAPER)
                cornerRadius = side * 0.28f
                setStroke(Ui.dp(activity, 1), Ui.accentA(0x66))
            }
            clipToOutline = true
        }
        picturePreview = preview
        addView(preview, LinearLayout.LayoutParams(side, side).apply { marginEnd = Ui.dp(activity, 14) })
        val words = TextView(activity).apply {
            text = "Upload Icon"
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.INK)
        }
        pictureLabel = words
        val status = Ui.body(activity, "Finding the icon…").apply {
            textSize = 13f
            visibility = View.GONE
        }
        pictureStatus = status
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(words)
            addView(status)
        })
        Ui.springPress(this)
        setOnClickListener { pick() }
    }

    // While the site's icon is looked for, the empty square pulses.
    fun showFinding(finding: Boolean) {
        val preview = picturePreview ?: return
        pictureWait?.cancel()
        pictureWait = null
        preview.alpha = 1f
        pictureStatus?.visibility = if (finding) View.VISIBLE else View.GONE
        if (!finding) return
        pictureWait = android.animation.ObjectAnimator.ofFloat(preview, View.ALPHA, 1f, 0.35f).apply {
            duration = 700
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    fun showIcon(icon: android.graphics.Bitmap, uploaded: Boolean) {
        picturePreview?.setImageBitmap(icon)
        pictureLabel?.text = if (uploaded) "Change Icon" else "Upload Icon"
    }

    // An explanation card with one glowing button (the Settings info buttons, DECISIONS.md 140).
    fun showInfo(title: String, body: String) = show(title, body, "Got it", infoOnly = true) { }

    // Neon red, faded at rest; a press or tap lights it fully, and the action runs a moment later.
    private fun dangerButton(label: String, action: () -> Unit): TextView {
        val neon = 0xFFFF2D55.toInt()
        val view = TextView(activity).apply {
            text = label
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(activity, 22), Ui.dp(activity, 15), Ui.dp(activity, 22), Ui.dp(activity, 15))
            isClickable = true
            isFocusable = true
        }
        var fired = false
        fun paint(hot: Boolean) {
            view.setTextColor(if (hot) 0xFFFFFFFF.toInt() else 0x99FF2D55.toInt())
            view.background = GradientDrawable().apply {
                cornerRadius = Ui.dp(activity, 28).toFloat()
                if (hot) setColor(neon) else {
                    setColor(0x14FF2D55)
                    setStroke(Ui.dp(activity, 1), 0x59FF2D55)
                }
            }
            view.elevation = if (hot) Ui.dp(activity, 8).toFloat() else 0f
            view.outlineSpotShadowColor = neon
        }
        paint(false)
        Ui.springPress(view) { down -> if (down) paint(true) else if (!fired) paint(false) }
        view.setOnClickListener {
            if (fired) return@setOnClickListener
            fired = true
            paint(true)
            view.postDelayed({
                dismiss()
                action()
            }, 240)
        }
        return view
    }

    fun dismiss() {
        val dim = backdrop ?: return
        val box = card
        backdrop = null
        card = null
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(dim.windowToken, 0)
        val topCard = fieldView != null
        fieldView = null
        pictureWait?.cancel()
        pictureWait = null
        picturePreview = null
        pictureLabel = null
        pictureStatus = null
        onFieldChanged = null
        box?.animate()?.translationY(Ui.dp(activity, if (topCard) -48 else 48).toFloat())?.setDuration(220)?.start()
        dim.animate().alpha(0f).setDuration(220).withEndAction {
            (dim.parent as? ViewGroup)?.removeView(dim)
        }.start()
        onChange()
        dismissHook?.let {
            dismissHook = null
            it()
        }
    }
}

// A tickable row: a hand-drawn box that fills ember with a check, then the label and one line of detail.
private class ChoiceRow(context: Context, choice: Choice, private val onToggle: (Boolean) -> Unit) : LinearLayout(context) {
    private val box = CheckBox(context, choice.checked)
    private var on = choice.checked

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(context, 9), 0, Ui.dp(context, 9))
        isClickable = true
        isFocusable = true
        val side = Ui.dp(context, 24)
        addView(box, LayoutParams(side, side).apply { rightMargin = Ui.dp(context, 14) })
        val texts = LinearLayout(context).apply { orientation = VERTICAL }
        texts.addView(TextView(context).apply {
            text = choice.label
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.INK)
        })
        texts.addView(TextView(context).apply {
            text = choice.detail
            textSize = 13f
            setTextColor(Ui.MUTED)
            setLineSpacing(0f, 1.2f)
            setPadding(0, Ui.dp(context, 2), 0, 0)
        })
        addView(texts, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        Ui.springPress(this)
        setOnClickListener {
            on = !on
            box.set(on)
            onToggle(on)
        }
    }
}

private class CheckBox(context: Context, start: Boolean) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.EMBER }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC9C6C0.toInt()
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2).toFloat()
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.ON_ACCENT
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 2.4f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private var progress = if (start) 1f else 0f
    private var animator: ValueAnimator? = null

    fun set(on: Boolean) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(progress, if (on) 1f else 0f).apply {
            duration = 200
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
        val inset = edge.strokeWidth / 2f
        rect.set(inset, inset, width - inset, height - inset)
        val r = Ui.dp(context, 7).toFloat()
        edge.alpha = (255 * (1f - progress)).toInt()
        canvas.drawRoundRect(rect, r, r, edge)
        fill.alpha = (255 * progress).toInt()
        canvas.drawRoundRect(rect, r, r, fill)
        if (progress > 0f) {
            val w = width.toFloat()
            val h = height.toFloat()
            path.reset()
            path.moveTo(w * 0.27f, h * 0.52f)
            path.lineTo(w * 0.44f, h * 0.68f)
            path.lineTo(w * 0.74f, h * 0.34f)
            tick.alpha = (255 * progress).toInt()
            canvas.save()
            canvas.scale(0.6f + 0.4f * progress, 0.6f + 0.4f * progress, w / 2f, h / 2f)
            canvas.drawPath(path, tick)
            canvas.restore()
        }
    }
}
