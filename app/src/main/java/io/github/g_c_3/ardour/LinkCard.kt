package io.github.g_c_3.ardour

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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

// What a long press held (DECISIONS.md 374): a link, a picture or both. `linkText` is empty when the engine gave none;
// `saveLink` and `picture` offer the save card of 302.
class Held(val link: String?, val linkText: String, val picture: Downloads.Offer?, val saveLink: (() -> Unit)?)

// The long-press sheet (DECISIONS.md 374, replaces the Link check card of 356): everything shown comes from the address and the
// words written on the link, so where a redirect ends is not known.
class LinkCard(private val activity: Activity) {
    // What the buttons do; the browser screen owns tabs, clipboard and bookmarks. `link` is already cleaned.
    class Actions(
        val link: String?,
        val removed: Int,
        val saved: Boolean,
        val stealthTab: Boolean,
        val open: () -> Unit,
        val peek: () -> Unit,
        val newTab: (String) -> Unit,
        val behind: () -> Unit,
        val shield: () -> Unit,
        val stealth: () -> Unit,
        val copy: (String, String) -> Unit,
        val share: () -> Unit,
        val bookmark: () -> Unit,
        val savePicture: () -> Unit,
    )

    private var cover: View? = null
    private var card: View? = null

    val showing: Boolean get() = cover != null

    fun show(held: Held, actions: Actions) {
        dismiss()
        val pad = dp(20)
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
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Ui.LINE)
            }
            elevation = dp(14).toFloat()
            setPadding(pad, pad, pad, pad)
            isClickable = true
        }
        // An inline picture inside a link is mostly a small mark beside its words, so the link side comes first (375).
        val web = held.picture?.scheme == "https" || held.picture?.scheme == "http"
        fill(box, held, actions, held.picture != null && (web || actions.link == null))
        CardMotion.centre(activity, dim, box) { dismiss() }
        activity.addContentView(dim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover = dim
        card = box
        CardMotion.enter(box, dim)
    }

    fun dismiss() {
        val dim = cover ?: return
        cover = null
        val box = card
        card = null
        CardMotion.exit(box, dim) { (dim.parent as? ViewGroup)?.removeView(dim) }
    }

    // The card's content for one side; a picture that is a link has a switch between the two.
    private fun fill(box: LinearLayout, held: Held, actions: Actions, pictureSide: Boolean) {
        box.removeAllViews()
        val picture = held.picture
        if (pictureSide && picture != null) pictureHeader(box, picture) else linkHeader(box, actions.link.orEmpty(), held.linkText)
        if (picture != null && actions.link != null) sideSwitch(box, held, actions, pictureSide)
        if (pictureSide && picture != null) pictureBody(box, picture, actions) else linkBody(box, held, actions)
    }

    private fun linkHeader(box: LinearLayout, address: String, words: String) {
        val uri = Uri.parse(address)
        val host = uri.host.orEmpty()
        val tile = TextView(activity).apply {
            text = host.removePrefix("www.").take(1).uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(activity, 24f))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.EMBER)
            gravity = Gravity.CENTER
            background = round(Ui.accentA(0x26), 16)
        }
        val lines = column()
        if (words.isNotEmpty()) lines.addView(line(words, 17f, Ui.INK, 2, TextUtils.TruncateAt.END, true))
        // A long host keeps its end, which is the part that tells whose it is.
        lines.addView(line(host, if (words.isEmpty()) 18f else 14f, if (words.isEmpty()) Ui.INK else Ui.MUTED, 1, TextUtils.TruncateAt.START, words.isEmpty()))
        val rest = address.substringAfter("://").removePrefix(uri.encodedAuthority.orEmpty())
        if (rest.length > 1) lines.addView(line(rest, 13f, Ui.MUTED, 1, TextUtils.TruncateAt.END, false))
        header(box, tile, lines)
    }

    private fun pictureHeader(box: LinearLayout, picture: Downloads.Offer) {
        val lines = column()
        lines.addView(line(picture.name, 17f, Ui.INK, 2, TextUtils.TruncateAt.MIDDLE, true))
        val from = if (picture.host.isEmpty()) "made by the page" else "from ${picture.host}"
        val size = if (picture.length > 0) Downloads.sizeText(picture.length) + " · " else ""
        lines.addView(line(size + from, 13f, Ui.MUTED, 2, TextUtils.TruncateAt.END, false))
        // A held picture whose name has no picture ending still gets a picture's tile.
        val tile = if (FileKind.of(picture.name) == FileKind.PICTURE) picture.name else "picture.jpg"
        header(box, FileTile(activity, tile), lines)
    }

    private fun header(box: LinearLayout, tile: View, lines: View) {
        box.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(tile, LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(lines, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        })
    }

    private fun sideSwitch(box: LinearLayout, held: Held, actions: Actions, pictureSide: Boolean) {
        val row = LinearLayout(activity).apply {
            background = round(soft(), 24)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        for (side in listOf(true, false)) {
            row.addView(line(if (side) "Picture" else "Link", 15f, if (side == pictureSide) Ui.EMBER else Ui.MUTED, 1, TextUtils.TruncateAt.END, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                if (side == pictureSide) background = round(Ui.LINE, 20)
                setOnClickListener { if (side != pictureSide) fill(box, held, actions, side) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(row, wide(14))
    }

    private fun pictureBody(box: LinearLayout, picture: Downloads.Offer, actions: Actions) {
        box.addView(line("Save", 16f, Ui.ON_ACCENT, 1, TextUtils.TruncateAt.END, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(15), 0, dp(15))
            background = round(Ui.EMBER, 28)
            press(this) { actions.savePicture() }
        }, wide(14))
        // View, Copy and Share fetch the picture (DECISIONS.md 391), so they follow the Save files switch.
        if (picture.scheme == "https" && Prefs.get(activity, Prefs.DOWNLOADS, true)) {
            val row = LinearLayout(activity)
            tile(row, "view", "View") { PictureShare.view(activity, picture, actions.savePicture) }
            tile(row, "copy", "Copy") { PictureShare.copy(activity, picture) }
            tile(row, "share", "Share") { PictureShare.share(activity, picture) }
            box.addView(row, wide(10))
        }
        // A page-made or inline picture has no address worth opening or copying.
        if (picture.scheme != "https" && picture.scheme != "http") return
        val menu = list()
        entry(menu, "new", "Open in new tab", "") { actions.newTab(picture.url) }
        entry(menu, "link", "Copy address", "") { actions.copy(picture.url, "Address copied") }
        box.addView(menu, wide(10))
    }

    private fun linkBody(box: LinearLayout, held: Held, actions: Actions) {
        val address = actions.link ?: return
        val tiles = LinearLayout(activity)
        tile(tiles, "new", "New tab") { actions.newTab(address) }
        tile(tiles, "behind", "Background") { actions.behind() }
        // From a Stealth tab a Shield tab would share the normal sign-ins, so it is not offered.
        if (!actions.stealthTab) tile(tiles, "shield", "Shield") { actions.shield() }
        tile(tiles, "stealth", "Stealth") { actions.stealth() }
        box.addView(tiles, wide(14))
        val menu = list()
        entry(menu, "open", "Open", "") { actions.open() }
        entry(menu, "view", "Peek", "") { actions.peek() }
        val tags = actions.removed
        entry(menu, "link", if (tags > 0) "Copy clean link" else "Copy link", if (tags > 0) "$tags removed" else "") {
            actions.copy(address, "Link copied")
        }
        if (held.linkText.isNotEmpty()) entry(menu, "text", "Copy link text", "") { actions.copy(held.linkText, "Text copied") }
        held.saveLink?.let { save -> entry(menu, "save", "Save link", "") { save() } }
        entry(menu, "share", "Share", "") { actions.share() }
        entry(menu, "mark", if (actions.saved) "Remove bookmark" else "Bookmark", "") { actions.bookmark() }
        box.addView(menu, wide(10))
    }

    private fun tile(row: LinearLayout, icon: String, words: String, tap: () -> Unit) {
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = round(soft(), 18)
            setPadding(dp(2), dp(12), dp(2), dp(10))
            addView(SheetIcon(activity, icon), LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(TextView(activity).apply {
                text = words
                setTextColor(Ui.INK)
                gravity = Gravity.CENTER
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18)).apply { topMargin = dp(6) })
            press(this, tap)
        }
        row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = if (row.childCount == 0) 0 else dp(8)
        })
    }

    private fun list() = column().apply { background = round(soft(), 20) }

    private fun entry(list: LinearLayout, icon: String, words: String, note: String, tap: () -> Unit) {
        if (list.childCount > 0) {
            list.addView(View(activity).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = dp(52)
                marginEnd = dp(14)
            })
        }
        list.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(16), dp(6), dp(14), dp(6))
            addView(SheetIcon(activity, icon), LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(line(words, 16f, Ui.INK, 2, TextUtils.TruncateAt.END, false), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
            if (note.isNotEmpty()) {
                addView(line(note, 12f, Ui.MUTED, 1, TextUtils.TruncateAt.END, false).apply {
                    background = round(Ui.LINE, 12)
                    setPadding(dp(10), dp(3), dp(10), dp(3))
                })
            }
            press(this, tap)
        })
    }

    private fun press(view: View, tap: () -> Unit) {
        view.isClickable = true
        view.isFocusable = true
        Ui.springPress(view)
        view.setOnClickListener {
            dismiss()
            tap()
        }
    }

    private fun line(words: String, size: Float, color: Int, lines: Int, cut: TextUtils.TruncateAt, strong: Boolean) = TextView(activity).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(activity, size))
        setTextColor(color)
        maxLines = lines
        ellipsize = cut
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private fun wide(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun soft(): Int = (Ui.LINE and 0x00FFFFFF) or 0x55000000

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(n: Int): Int = Ui.dp(activity, n)
}

// The sheet's own line drawings, on a 24 by 24 grid.
private class SheetIcon(context: Context, private val kind: String) : View(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f
    }
    private val path = Path()
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        line.color = Ui.EMBER
        canvas.save()
        canvas.scale(width / 24f, height / 24f)
        path.reset()
        when (kind) {
            "new" -> { rounded(canvas, 3f, 3f, 21f, 21f, 5f); stroke(8f, 12f, 16f, 12f); stroke(12f, 8f, 12f, 16f) }
            "behind" -> { rounded(canvas, 8f, 3f, 21f, 16f, 4f); stroke(4f, 8f, 4f, 20f, 16f, 20f) }
            "shield" -> stroke(12f, 3f, 20f, 6f, 19f, 15f, 12f, 21f, 5f, 15f, 4f, 6f, 12f, 3f)
            "stealth" -> {
                canvas.drawCircle(7f, 16f, 3.5f, line)
                canvas.drawCircle(17f, 16f, 3.5f, line)
                stroke(10.5f, 15f, 13.5f, 15f)
                stroke(3f, 12f, 6f, 5f, 18f, 5f, 21f, 12f)
            }
            "open" -> { stroke(6f, 18f, 18f, 6f); stroke(8f, 6f, 18f, 6f, 18f, 16f) }
            "link" -> { rounded(canvas, 2f, 8f, 14f, 16f, 4f); rounded(canvas, 10f, 8f, 22f, 16f, 4f) }
            "view" -> {
                box.set(2f, 6f, 22f, 18f)
                canvas.drawOval(box, line)
                canvas.drawCircle(12f, 12f, 3f, line)
            }
            "copy" -> { rounded(canvas, 8f, 8f, 21f, 21f, 4f); stroke(4f, 16f, 4f, 4f, 16f, 4f) }
            "text" -> { stroke(4f, 6f, 20f, 6f); stroke(4f, 12f, 20f, 12f); stroke(4f, 18f, 14f, 18f) }
            "save" -> { stroke(12f, 3f, 12f, 15f); stroke(7f, 10f, 12f, 15f, 17f, 10f); stroke(5f, 20f, 19f, 20f) }
            "share" -> {
                canvas.drawCircle(6f, 12f, 2.6f, line)
                canvas.drawCircle(17f, 5.5f, 2.6f, line)
                canvas.drawCircle(17f, 18.5f, 2.6f, line)
                stroke(8.3f, 10.7f, 14.7f, 6.8f)
                stroke(8.3f, 13.3f, 14.7f, 17.2f)
            }
            else -> stroke(6f, 4f, 18f, 4f, 18f, 21f, 12f, 16f, 6f, 21f, 6f, 4f)
        }
        canvas.drawPath(path, line)
        canvas.restore()
    }

    // A run of joined lines through pairs of x and y.
    private fun stroke(vararg points: Float) {
        path.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
    }

    private fun rounded(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
        box.set(left, top, right, bottom)
        canvas.drawRoundRect(box, radius, radius, line)
    }
}
