package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

// The saved pages (DECISIONS.md 359), opened from the menu. A tap hands the address back to the browser, which opens it in the
// open tab. A long press renames or deletes; a swipe to the right deletes, with a few seconds to undo.
class BookmarksActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = ConfirmSheet(this) {}
    private lateinit var holder: LinearLayout
    private lateinit var search: EditText
    private lateinit var undoBar: UndoBar
    private var pending: String? = null // off the list, not yet deleted
    private val undoExpire = Runnable {
        undoBar.dismiss()
        commitDelete()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val pad = Ui.dp(this, 20)
        holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        search = EditText(this).apply {
            hint = "Search"
            setSingleLine(true)
            textSize = 15f
            setTextColor(Ui.INK)
            setHintTextColor(Ui.MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(this@BookmarksActivity, 24).toFloat()
                setStroke(Ui.dp(this@BookmarksActivity, 1), Ui.LINE)
            }
            setPadding(Ui.dp(context, 18), Ui.dp(context, 11), Ui.dp(context, 18), Ui.dp(context, 11))
            setOnEditorActionListener { _, _, _ ->
                hideKeyboard()
                true
            }
        }
        search.setText(savedInstanceState?.getString(SEARCH).orEmpty())
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = build(false)
        })
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 5) // room under the last row for the Undo bar
            isFocusableInTouchMode = true // keeps the keyboard down until the search field is tapped
            addView(PageHeader(context, "Bookmarks") { finish() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44)))
            addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 16)
            })
            addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 14)
            })
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Edge to edge at target SDK 36: keep content clear of the system bars.
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        undoBar = UndoBar(this) { undo() }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val wide = minOf(resources.displayMetrics.widthPixels - Ui.dp(context, 32), Ui.dp(context, 420))
            addView(undoBar, FrameLayout.LayoutParams(wide, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Ui.dp(context, 24)
            })
        }
        setContentView(root)
        Ui.styleWindow(window)
        column.requestFocus()
        build(false)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SEARCH, search.text.toString())
    }

    override fun onStart() {
        super.onStart()
        BookmarkIcons.onChange = { build(false) }
        build(false)
    }

    // Leaving the screen ends the chance to undo.
    override fun onStop() {
        BookmarkIcons.onChange = null
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        commitDelete()
        super.onStop()
    }

    // Android 13+ with target SDK 36 no longer calls onBackPressed: a back callback must be registered.
    @TargetApi(33)
    private fun registerBack() {
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback {
            if (sheet.showing) sheet.dismiss() else finish()
        })
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (sheet.showing) sheet.dismiss() else super.onBackPressed()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun build(animate: Boolean) {
        val all = Bookmarks.all(this).filter { it.url != pending }
        val words = search.text.toString().trim()
        val marks = if (words.isEmpty()) all else all.filter { it.name.contains(words, true) || it.url.contains(words, true) }
        if (animate && holder.childCount > 0) {
            TransitionManager.beginDelayedTransition(holder, TransitionSet().addTransition(Fade()).addTransition(ChangeBounds()).setDuration(240L))
        }
        holder.removeAllViews()
        search.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        if (marks.isEmpty()) {
            val text = if (all.isEmpty()) "No bookmarks yet. Open a page, then choose Save page in the menu." else "Nothing matches."
            holder.addView(Ui.body(this, text).apply {
                setPadding(Ui.dp(context, 4), Ui.dp(context, 24), Ui.dp(context, 4), 0)
            })
            return
        }
        val inset = Ui.dp(this, 6)
        val card = Ui.card(this).apply { setPadding(inset, inset, inset, inset) }
        marks.forEachIndexed { index, mark ->
            if (index > 0) card.addView(Ui.divider(this).apply {
                (layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = Ui.dp(context, 8)
                    marginEnd = Ui.dp(context, 8)
                }
            })
            card.addView(row(mark))
        }
        holder.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun host(url: String): String = android.net.Uri.parse(url).host.orEmpty().removePrefix("www.")

    private fun row(mark: Bookmarks.Mark): View {
        val ctx: Context = this
        val line = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Opaque, so a swipe's colour does not show through it.
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(ctx, 14f)
            }
            setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 8), Ui.dp(ctx, 8), Ui.dp(ctx, 8))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setResult(RESULT_OK, Intent().putExtra(URL, mark.url))
                finish()
            }
            setOnLongClickListener {
                edit(mark)
                true
            }
            addView(ImageView(ctx).apply {
                val picture = BookmarkIcons.load(ctx, mark.url)
                // Ardour's own icon holds the place until the site's arrives.
                if (picture != null) setImageBitmap(picture) else setImageResource(R.mipmap.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, Ui.dp(ctx, 12f))
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = mark.name
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    text = host(mark.url)
                    textSize = 12f
                    setTextColor(Ui.MUTED)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, Ui.dp(ctx, 2), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 12) })
        }
        return SwipeRow(ctx, line, { delete(mark) }, null)
    }

    private fun edit(mark: Bookmarks.Mark) {
        hideKeyboard()
        sheet.show(
            title = "Bookmark",
            body = host(mark.url),
            confirm = "Save",
            cancelLabel = "Delete",
            onCancelTap = { delete(mark) },
            dangerCancel = true,
            strongConfirm = true,
            field = mark.name,
            fieldHint = "Name",
            fieldPlain = true,
        ) {
            val name = sheet.fieldText.trim()
            if (name.isNotEmpty() && name != mark.name) {
                if (!Bookmarks.rename(this, mark.url, name)) sheet.showInfo("Not saved", "The new name could not be written.")
                build(false)
            }
        }
    }

    private fun delete(mark: Bookmarks.Mark) {
        commitDelete()
        pending = mark.url
        handler.removeCallbacks(undoExpire)
        undoBar.show(Glyph.TRASH, DELETE_RED, "Deleted", mark.name, UNDO_MS)
        handler.postDelayed(undoExpire, UNDO_MS)
        build(true)
    }

    private fun undo() {
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        pending = null
        build(true)
    }

    private fun commitDelete() {
        val url = pending ?: return
        pending = null
        if (Bookmarks.remove(this, url) || isFinishing) return
        build(false)
        sheet.showInfo("Not deleted", "The bookmark could not be removed.")
    }

    companion object {
        const val URL = "url"
        private const val SEARCH = "search"
        private const val UNDO_MS = 5000L
    }
}
