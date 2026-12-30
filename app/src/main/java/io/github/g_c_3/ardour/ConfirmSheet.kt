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
class Choice(val label: String, val detail: String, val checked: Boolean, val accent: Boolean = false)

// A confirmation card over the page, drawn by Ardour (DECISIONS.md 38): a dimmed backdrop, a card that rises in with a
// spring, optional tickable choices, a quiet Cancel (own label and action on request) and a glowing confirm button. A
// tap outside the card, or Back, cancels without running the quiet button's action. With choices, the confirm button dims while none is ticked and hands back the ticked states in order.
class ConfirmSheet(private val activity: Activity, private val onChange: () -> Unit) {
    private companion object {
        const val LONG_LIST = 5
    }

    private var backdrop: FrameLayout? = null
    private var card: LinearLayout? = null
    private var dismissHook: (() -> Unit)? = null

    val showing: Boolean get() = backdrop != null

    // The text typed in the card's field, when it has one (DECISIONS.md 243).
    var fieldText: String = ""
        private set
    private var fieldView: android.widget.EditText? = null
    private var goView: TextView? = null

    // Dims the confirm button and stops its tap while the card's content has nothing to confirm.
    fun setReady(ready: Boolean) {
        goView?.let { Ui.setBusy(it, !ready) }
    }

    // Builds the card and opens it in the middle of the screen (DECISIONS.md 357). Cancel, a tap outside and Back dismiss it; confirm hands back the ticked states.
    fun show(
        title: String,
        body: String,
        confirm: String,
        choices: List<Choice> = emptyList(),
        cancelLabel: String = "Cancel",
        onCancelTap: (() -> Unit)? = null,
        dangerConfirm: Boolean = false,
        dangerCancel: Boolean = false, // the other button deletes: it takes the red look (the bookmark card)
        strongConfirm: Boolean = false, // the confirm pill gets a heavy ring in the accent (the save cards)
        infoOnly: Boolean = false,
        field: String? = null,
        fieldHint: String = "example.com",
        fieldNumeric: Boolean = false,
        fieldPlain: Boolean = false,
        choicesOptional: Boolean = false,
        oneOnly: Boolean = false, // the choices are one of several, drawn as round marks (DECISIONS.md 389)
        confirmFor: ((List<Boolean>) -> String)? = null, // the confirm button's words, from what is ticked
        content: View? = null, // drawn in place of the title and body (the save card, DECISIONS.md 371)
        onPickPicture: (() -> Unit)? = null, // the icon choice row under the choices (DECISIONS.md 347, 352)
        onDismiss: (() -> Unit)? = null, // runs when the card closes by any way, before a button's own action (DECISIONS.md 308)
        onConfirm: (List<Boolean>) -> Unit,
    ) {
        if (backdrop != null) return
        dismissHook = onDismiss
        fieldText = field ?: ""
        useUploaded = false
        hasUpload = false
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
        if (content != null) box.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (content == null) box.addView(Ui.title(activity, title).apply { textSize = 20f })
        if (content == null) box.addView(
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
        val refreshConfirm = {
            confirmButton?.let {
                if (confirmFor != null) it.text = confirmFor(states)
                Ui.setBusy(it, choices.isNotEmpty() && !choicesOptional && states.none { on -> on })
            }
        }
        // A long list of choices scrolls by itself, so the buttons stay in view.
        val ticks = if (choices.size <= LONG_LIST) box else LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val choiceRows = ArrayList<ChoiceRow>()
        choices.forEachIndexed { i, choice ->
            val choiceRow = ChoiceRow(activity, choice, oneOnly) { on ->
                if (oneOnly) {
                    choiceRows.forEachIndexed { at, other ->
                        states[at] = at == i
                        other.mark(at == i)
                    }
                } else {
                    states[i] = on
                }
                refreshConfirm()
            }
            choiceRows.add(choiceRow)
            ticks.addView(
                choiceRow,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (oneOnly) bottomMargin = Ui.dp(activity, 8)
                },
            )
        }
        if (ticks !== box) {
            val cap = activity.resources.displayMetrics.heightPixels * 9 / 20
            box.addView(
                CappedScroll(activity, cap).apply { addView(ticks) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        if (onPickPicture != null) {
            box.clipToPadding = false // the outer tiles' rings reach into the card's padding
            // The tiles keep 6 of their 64 dp for the ring, so the row is that much wider each side to line up with the text.
            val out = Ui.dp(activity, 6)
            box.addView(pictureRow(onPickPicture), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = -out
                marginEnd = -out
            })
        }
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
        } else if (dangerCancel) {
            dangerButton(cancelLabel) { onCancelTap?.invoke() }
        } else {
            quietCancel
        }
        val go = if (dangerConfirm) {
            dangerButton(confirm) { onConfirm(states.toList()) }
        } else {
            Ui.pillButton(activity, confirm).apply {
                if (strongConfirm) {
                    foreground = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = Ui.dp(activity, 28).toFloat()
                        setColor(0)
                        setStroke(Ui.dp(activity, 2), Ui.EMBER)
                    }
                }
                setOnClickListener {
                    dismiss()
                    onConfirm(states.toList())
                }
            }
        }
        confirmButton = go
        goView = go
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
            row.addView(second, LinearLayout.LayoutParams(wrap, wrap).apply { if (dangerConfirm || dangerCancel) marginStart = Ui.dp(activity, 12) })
        }
        box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        CardMotion.centre(activity, dim, box) { dismiss() }
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        backdrop = dim
        card = box
        CardMotion.enter(box, dim)
        fieldView?.let { edit ->
            edit.requestFocus()
            edit.postDelayed({
                (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(edit, 0)
            }, 300)
        }
        onChange()
    }

    private var proposedTile: IconTile? = null
    private var uploadTile: IconTile? = null
    private var proposedWords: TextView? = null
    private var uploadWords: TextView? = null
    private var uploadHint: TextView? = null
    private var pictureStatus: TextView? = null
    private var pictureWait: android.animation.ObjectAnimator? = null
    private var hasUpload = false

    // True while the uploaded icon is the chosen one. It outlives the card, as fieldText does: the pin reads it afterwards.
    var useUploaded = false
        private set

    // Runs on every change of the card's text field; cleared when the card closes.
    var onFieldChanged: (() -> Unit)? = null

    // Two icons side by side (DECISIONS.md 352): the site's own, chosen at first, and one from the phone. A tap on a side
    // chooses it; a tap on the empty square, or on the uploaded one while chosen, opens the phone's picker.
    private fun pictureRow(pick: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6))
        val side = Ui.dp(activity, 64)
        val gap = Ui.dp(activity, 8)

        fun words(text: String, end: Boolean) = TextView(activity).apply {
            this.text = text
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = if (end) Gravity.END else Gravity.START
        }
        fun note(text: String, end: Boolean) = Ui.body(activity, text).apply {
            textSize = 12f
            gravity = if (end) Gravity.END else Gravity.START
            visibility = View.GONE
        }
        fun column(title: TextView, under: TextView) = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(under, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        fun half(tap: () -> Unit) = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            Ui.springPress(this)
            setOnClickListener { tap() }
        }

        val proposed = IconTile(activity)
        proposedTile = proposed
        val proposedTitle = words("Proposed Icon", false)
        proposedWords = proposedTitle
        val status = note("Finding the icon…", false)
        pictureStatus = status
        val left = half { choose(false) }.apply {
            addView(proposed, LinearLayout.LayoutParams(side, side))
            addView(column(proposedTitle, status), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })
        }

        val upload = IconTile(activity)
        uploadTile = upload
        val uploadTitle = words("Upload Icon", true)
        uploadWords = uploadTitle
        val hint = note("Tap to change", true)
        uploadHint = hint
        val right = half { if (!hasUpload || useUploaded) pick() else choose(true) }.apply {
            addView(column(uploadTitle, hint), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = gap })
            addView(upload, LinearLayout.LayoutParams(side, side))
        }

        addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(View(activity).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(Ui.dp(activity, 1), Ui.dp(activity, 36)).apply {
            marginStart = Ui.dp(activity, 10)
            marginEnd = Ui.dp(activity, 10)
        })
        addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        clipChildren = false
        choose(false)
    }

    private fun choose(uploaded: Boolean) {
        useUploaded = uploaded
        proposedTile?.chosen = !uploaded
        uploadTile?.chosen = uploaded
        proposedWords?.setTextColor(if (uploaded) Ui.MUTED else Ui.INK)
        uploadWords?.setTextColor(if (uploaded || !hasUpload) Ui.INK else Ui.MUTED)
        uploadHint?.visibility = if (uploaded) View.VISIBLE else View.GONE
        (proposedTile?.parent as? View)?.isSelected = !uploaded
        (uploadTile?.parent as? View)?.isSelected = uploaded
    }

    // While the site's icon is looked for, its square pulses.
    fun showFinding(finding: Boolean) {
        val tile = proposedTile ?: return
        pictureWait?.cancel()
        pictureWait = null
        tile.alpha = 1f
        pictureStatus?.visibility = if (finding) View.VISIBLE else View.GONE
        if (!finding) return
        pictureWait = android.animation.ObjectAnimator.ofFloat(tile, View.ALPHA, 1f, 0.35f).apply {
            duration = 700
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    fun showProposed(icon: android.graphics.Bitmap) {
        proposedTile?.setPicture(icon)
    }

    // A picture just picked is chosen at once.
    fun showUploaded(icon: android.graphics.Bitmap) {
        val tile = uploadTile ?: return
        tile.setPicture(icon)
        hasUpload = true
        choose(true)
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
        Ui.springPress(view) { down -> if (down && view.isEnabled) paint(true) else if (!fired) paint(false) }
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
        fieldView = null
        goView = null
        pictureWait?.cancel()
        pictureWait = null
        proposedTile = null
        uploadTile = null
        proposedWords = null
        uploadWords = null
        uploadHint = null
        pictureStatus = null
        onFieldChanged = null
        CardMotion.exit(box, dim) { (dim.parent as? ViewGroup)?.removeView(dim) }
        onChange()
        dismissHook?.let {
            dismissHook = null
            it()
        }
    }
}

// A tickable row: a hand-drawn box that fills ember with a check, then the label and one line of detail.
private class ChoiceRow(context: Context, choice: Choice, private val radio: Boolean, private val onToggle: (Boolean) -> Unit) : LinearLayout(context) {
    private val box = CheckBox(context, choice.checked, radio)
    private var on = choice.checked

    fun mark(value: Boolean) {
        if (value != on) {
            on = value
            box.set(value)
        }
        frame()
    }

    // One of several: each sits in its own frame, in the accent while chosen.
    private fun frame() {
        if (!radio) return
        background = GradientDrawable().apply {
            cornerRadius = Ui.dp(context, 16f)
            setStroke(Ui.dp(context, 1), if (on) Ui.EMBER else Ui.LINE)
        }
    }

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
            setTextColor(if (choice.accent) Ui.EMBER else Ui.INK)
        })
        texts.addView(TextView(context).apply {
            text = choice.detail
            textSize = 13f
            setTextColor(Ui.MUTED)
            setLineSpacing(0f, 1.2f)
            setPadding(0, Ui.dp(context, 2), 0, 0)
        })
        addView(texts, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (radio) {
            val inset = Ui.dp(context, 14)
            frame()
            setPadding(inset, Ui.dp(context, 11), inset, Ui.dp(context, 11)) // after the background
        }
        Ui.springPress(this)
        setOnClickListener {
            on = radio || !on
            box.set(on)
            frame()
            onToggle(on)
        }
    }
}

private class CheckBox(context: Context, start: Boolean, private val round: Boolean) : View(context) {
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

    // The round mark: a ring, and a dot that grows in it.
    private fun drawRound(canvas: Canvas) {
        val middle = width / 2f
        val radius = middle - edge.strokeWidth / 2f
        edge.color = if (progress > 0.5f) Ui.EMBER else Ui.MUTED
        canvas.drawCircle(middle, height / 2f, radius, edge)
        fill.alpha = 255
        if (progress > 0f) canvas.drawCircle(middle, height / 2f, radius * 0.55f * progress, fill)
    }

    override fun onDraw(canvas: Canvas) {
        if (round) {
            drawRound(canvas)
            return
        }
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
