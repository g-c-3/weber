package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// The visited pages by day (DECISIONS.md 362), opened from the menu. The search also finds bookmarks, listed first and marked. A tap
// hands the address back to the browser; a swipe to the right deletes, with a few seconds to undo; Clear asks before it removes.
// Holding a row picks pages, to delete them or remove their time. Three buttons under the search choose the view, by day or by
// site, which pages show, and their order (DECISIONS.md 389).
class HistoryActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = ConfirmSheet(this) {}
    private val picker = PickerSheet(this)
    private lateinit var holder: LinearLayout
    private lateinit var search: EditText
    private lateinit var rest: View
    private lateinit var pause: TextView
    private lateinit var undoBar: UndoBar
    private var pending: List<History.Visit> = emptyList() // off the list, not yet deleted
    private val open = HashSet<String>() // the site lines that are unfolded, as "day|site"
    private var shown = PAGE
    private val selected = HashSet<Pair<String, Boolean>>() // the picked lines, by address and whether they have no date
    private var listed: List<History.Visit> = emptyList() // the history lines the list or the search holds
    private lateinit var selectBar: LinearLayout
    private lateinit var selectCount: TextView
    private var only = Only.ALL // which pages show; not remembered, so that a short list is not taken for lost history
    private lateinit var chips: View
    private lateinit var viewChip: HistoryChip
    private lateinit var onlyChip: HistoryChip
    private lateinit var sortChip: HistoryChip
    private var menu: PopupWindow? = null
    private var bookmarked: Map<String, Bookmarks.Mark> = emptyMap()
    private val logos = HashMap<String, Bitmap>()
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
            hint = "Search history and bookmarks"
            setSingleLine(true)
            textSize = 15f
            setTextColor(Ui.INK)
            setHintTextColor(Ui.MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(this@HistoryActivity, 24).toFloat()
                setStroke(Ui.dp(this@HistoryActivity, 1), Ui.LINE)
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
            override fun afterTextChanged(s: android.text.Editable?) {
                selected.clear() // a picked line that the search hides must not be deleted unseen
                shown = PAGE
                build()
            }
        })
        pause = headerButton("Pause") { togglePause() }
        val clear = headerButton("Clear") { chooseClear() }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pause, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(clear, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@HistoryActivity, 8)
            })
        }
        // The title and the two buttons share one line.
        val top = FrameLayout(this).apply {
            val header = PageHeader(context, "History") { finish() }
            addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(buttons, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        chips = makeChips()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 5) // room under the last row for the Undo bar
            addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 44)))
            addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 14)
            })
            addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 10)
            })
            addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(context, 6)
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
        selectBar = makeSelectBar(pad)
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(selectBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            val wide = minOf(resources.displayMetrics.widthPixels - Ui.dp(context, 32), Ui.dp(context, 420))
            addView(undoBar, FrameLayout.LayoutParams(wide, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Ui.dp(context, 24)
            })
        }
        // The screen itself takes the focus, which keeps the keyboard down. On the column, taller than the screen, the focus
        // scrolled the list a little as it opened.
        root.isFocusableInTouchMode = true
        rest = root
        setContentView(root)
        Ui.styleWindow(window)
        rest.requestFocus()
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SEARCH, search.text.toString())
    }

    override fun onStart() {
        super.onStart()
        HistoryIcons.onChange = {
            logos.clear()
            build()
        }
        build()
    }

    // Leaving the screen ends the chance to undo.
    override fun onStop() {
        HistoryIcons.onChange = null
        menu?.dismiss()
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        commitDelete()
        super.onStop()
    }

    // Android 13+ with target SDK 36 no longer calls onBackPressed: a back callback must be registered.
    @TargetApi(33)
    private fun registerBack() {
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback {
            when {
                sheet.showing -> sheet.dismiss()
                selected.isNotEmpty() -> endSelection()
                else -> finish()
            }
        })
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        when {
            picker.showing -> picker.dismiss()
            sheet.showing -> sheet.dismiss()
            selected.isNotEmpty() -> endSelection()
            else -> super.onBackPressed()
        }
    }

    // A smaller pill, so that two fit beside the title.
    private fun headerButton(words: String, tap: () -> Unit): TextView = Ui.secondaryButton(this, words).apply {
        textSize = 14f
        minWidth = Ui.dp(context, 76) // room to spare, so bold system text is not clipped
        setPadding(Ui.dp(context, 14), Ui.dp(context, 8), Ui.dp(context, 14), Ui.dp(context, 8))
        setOnClickListener { tap() }
    }

    // The three buttons; they scroll sideways where large text makes them wider than the screen.
    private fun makeChips(): View {
        viewChip = HistoryChip(this) { chooseView() }
        onlyChip = HistoryChip(this) { chooseOnly() }
        sortChip = HistoryChip(this) { chooseSort() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (chip in listOf(viewChip, onlyChip, sortChip)) {
                addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = Ui.dp(this@HistoryActivity, 8)
                })
            }
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun bySite(): Boolean = Prefs.get(this, Prefs.HISTORY_BY_SITE)

    private fun oldestDayFirst(): Boolean = Prefs.get(this, Prefs.HISTORY_DAYS_OLDEST)

    private fun siteOrder(): SiteOrder {
        val stored = Prefs.getString(this, Prefs.HISTORY_SITE_ORDER, SiteOrder.LATEST.name)
        return SiteOrder.values().firstOrNull { it.name == stored } ?: SiteOrder.LATEST
    }

    private fun showChips() {
        viewChip.show(if (bySite()) "By site" else "By day", false)
        onlyChip.show(only.label, only != Only.ALL)
        sortChip.show(if (bySite()) siteOrder().label else if (oldestDayFirst()) "Oldest" else "Newest", false)
    }

    private fun chooseView() = dropDown(viewChip, listOf("By day", "By site"), if (bySite()) 1 else 0) {
        Prefs.set(this, Prefs.HISTORY_BY_SITE, it == 1)
        changed()
    }

    private fun chooseOnly() = dropDown(onlyChip, Only.values().map { it.label }, only.ordinal) {
        only = Only.values()[it]
        changed()
    }

    private fun chooseSort() {
        if (bySite()) {
            dropDown(sortChip, SiteOrder.values().map { it.label }, siteOrder().ordinal) {
                Prefs.setString(this, Prefs.HISTORY_SITE_ORDER, SiteOrder.values()[it].name)
                changed()
            }
        } else {
            dropDown(sortChip, listOf("Newest", "Oldest"), if (oldestDayFirst()) 1 else 0) {
                Prefs.set(this, Prefs.HISTORY_DAYS_OLDEST, it == 1)
                changed()
            }
        }
    }

    private fun changed() {
        shown = PAGE
        build()
    }

    private fun dropDown(anchor: HistoryChip, words: List<String>, chosen: Int, pick: (Int) -> Unit) {
        hideKeyboard()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(context, 18f)
                setStroke(Ui.dp(context, 1), Ui.LINE)
            }
            val edge = Ui.dp(context, 6)
            setPadding(edge, edge, edge, edge)
        }
        val popup = PopupWindow(list, Ui.dp(this, 200), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        words.forEachIndexed { i, word ->
            val on = i == chosen
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.dp(context, 44)
                setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), 0)
                if (on) background = GradientDrawable().apply {
                    setColor(Ui.accentA(0x26))
                    cornerRadius = Ui.dp(context, 12f)
                }
                addView(menuText(word, if (on) Ui.EMBER else Ui.INK), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (on) addView(menuText("\u2713", Ui.EMBER))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    popup.dismiss()
                    pick(i)
                }
            })
        }
        popup.elevation = Ui.dp(this, 12f)
        popup.setOnDismissListener {
            menu = null
            anchor.open(false)
        }
        menu = popup
        anchor.open(true)
        popup.showAsDropDown(anchor, 0, Ui.dp(this, 6))
    }

    private fun menuText(words: String, color: Int) = TextView(this).apply {
        text = words
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(color)
    }

    // Lies over the title line while pages are picked, so that it stays in reach however far the list is scrolled.
    private fun makeSelectBar(pad: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Ui.PAPER)
        isClickable = true
        visibility = View.GONE
        setPadding(pad, pad, pad, Ui.dp(context, 8))
        setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(pad + insets.systemWindowInsetLeft, pad + insets.systemWindowInsetTop, pad + insets.systemWindowInsetRight, Ui.dp(v.context, 8))
            insets
        }
        val side = Ui.dp(context, 44)
        addView(barButton(Glyph.CLOSE, "Stop picking", Ui.INK) { endSelection() }, LinearLayout.LayoutParams(side, side))
        selectCount = Ui.title(context, "").apply {
            textSize = 20f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        addView(selectCount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 8) })
        addView(headerButton("All") { pickAll() }.apply { minWidth = Ui.dp(context, 60) })
        for (button in listOf(
            barButton(Glyph.TIME_OFF, "Remove time", Ui.kindColor(FileKind.ARCHIVE)) { askRemoveTime() },
            barButton(Glyph.TRASH, "Delete", DELETE_RED) { deletePicked() },
        )) {
            button.background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(context, 14f)
                setStroke(Ui.dp(context, 1), Ui.LINE)
            }
            addView(button, LinearLayout.LayoutParams(side, side).apply { marginStart = Ui.dp(context, 8) })
        }
    }

    private fun barButton(glyph: Glyph, description: String, color: Int, tap: () -> Unit) = GlyphButton(this, glyph).apply {
        tint = color
        contentDescription = description
        Ui.springPress(this)
        setOnClickListener { tap() }
    }

    private fun lineKey(visit: History.Visit): Pair<String, Boolean> = visit.url to (visit.time == History.NONE)

    private fun picked(): List<History.Visit> = visits().filter { lineKey(it) in selected }

    // Picks the lines, or lets them go when all of them are picked already.
    private fun pick(lines: List<History.Visit>) {
        if (selected.isEmpty()) {
            hideKeyboard()
            handler.removeCallbacks(undoExpire)
            undoBar.dismiss()
            commitDelete()
        }
        val keys = lines.map { lineKey(it) }
        if (selected.containsAll(keys)) selected.removeAll(keys.toSet()) else selected.addAll(keys)
        build()
    }

    private fun pickAll() = pick(listed)

    private fun endSelection() {
        selected.clear()
        build()
    }

    private fun deletePicked() {
        val lines = picked()
        if (lines.isEmpty()) return
        selected.clear()
        delete(lines)
    }

    // A card with one choice of two, then the removal, which has no undo (DECISIONS.md 389).
    private fun askRemoveTime() {
        val lines = picked()
        val timed = lines.filter { it.time == History.TIMED }
        val dated = lines.filter { it.time != History.NONE }
        if (lines.isEmpty()) return
        if (dated.isEmpty()) {
            sheet.showInfo("No time to remove", "The picked pages have no date or time.")
            return
        }
        val alone = History.all(this).filter { it.time == History.NONE }.mapTo(HashSet()) { it.url }
        val joins = if (dated.any { it.url in alone }) " With Date and time, a page that already has a No date entry keeps one of the two." else ""
        val choices = ArrayList<Choice>()
        if (timed.isNotEmpty()) choices.add(Choice("Time only", "The day stays. ${pages(timed.size)}.", true))
        choices.add(Choice("Date and time", "Shows ${if (dated.size == 1) "it" else "them"} as No date. ${pages(dated.size)}.", timed.isEmpty()))
        sheet.show(
            title = "Remove time from ${pages(dated.size)}?",
            body = "This cannot be undone.$joins",
            confirm = "Remove",
            dangerConfirm = true,
            choices = choices,
            oneOnly = true,
        ) { ticked ->
            val dateToo = ticked.last()
            val gone = if (dateToo) dated else timed
            val done = History.removeTime(this, gone, dateToo)
            Trace.log("ACTION", "history time removed date=$dateToo pages=${gone.size} ok=$done")
            selected.clear()
            build()
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun togglePause() {
        Prefs.set(this, Prefs.HISTORY_PAUSED, !Prefs.get(this, Prefs.HISTORY_PAUSED))
        Trace.log("ACTION", "history paused=${Prefs.get(this, Prefs.HISTORY_PAUSED)}")
        build()
    }

    private fun visits(): List<History.Visit> {
        val gone = pending.mapTo(HashSet()) { it.url to it.whenMs }
        return History.all(this).filter { gone.isEmpty() || (it.url to it.whenMs) !in gone }
    }

    private fun dayName(whenMs: Long): String {
        val today = History.dayStart(System.currentTimeMillis())
        val day = History.dayStart(whenMs)
        if (day == today) return "Today"
        val yesterday = Calendar.getInstance().run {
            timeInMillis = today
            add(Calendar.DAY_OF_MONTH, -1)
            timeInMillis
        }
        if (day == yesterday) return "Yesterday"
        val year = { ms: Long -> Calendar.getInstance().run { timeInMillis = ms; get(Calendar.YEAR) } }
        val shape = if (year(day) == year(today)) "d MMMM" else "d MMMM yyyy"
        return SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), shape), Locale.getDefault()).format(Date(day))
    }

    private fun clock(whenMs: Long): String = DateFormat.getTimeFormat(this).format(Date(whenMs))

    // The list's groups, newest first: a day, or lines with no date under the day of the next dated line saved after them
    // (DECISIONS.md 386). The key says whether the group has no date, and the day.
    private fun groups(all: List<History.Visit>): Map<Pair<Boolean, Long?>, List<History.Visit>> {
        val groups = LinkedHashMap<Pair<Boolean, Long?>, ArrayList<History.Visit>>()
        var day: Long? = null
        for (visit in all) {
            val undated = visit.time == History.NONE
            if (!undated) day = History.dayStart(visit.whenMs)
            groups.getOrPut(undated to day) { ArrayList() }.add(visit)
        }
        return groups
    }

    // The line under a search result: as much of the time as was kept.
    private fun whenOf(visit: History.Visit): String = when (visit.time) {
        History.NONE -> "No date"
        History.DATE -> dayName(visit.whenMs)
        else -> "${dayName(visit.whenMs)}, ${clock(visit.whenMs)}"
    }

    private fun heading(words: String) = TextView(this).apply {
        text = words
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Ui.EMBER)
        setPadding(Ui.dp(context, 8), Ui.dp(context, 14), 0, Ui.dp(context, 8))
    }

    private fun newCard(): LinearLayout {
        val inset = Ui.dp(this, 6)
        val card = Ui.card(this).apply { setPadding(inset, inset, inset, inset) }
        holder.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun addRow(card: LinearLayout, row: View) {
        if (card.childCount > 0) card.addView(Ui.divider(this).apply {
            (layoutParams as LinearLayout.LayoutParams).apply {
                marginStart = Ui.dp(context, 8)
                marginEnd = Ui.dp(context, 8)
            }
        })
        card.addView(row)
    }

    private fun note(words: String) = Ui.body(this, words).apply {
        setPadding(Ui.dp(context, 4), Ui.dp(context, 18), Ui.dp(context, 4), Ui.dp(context, 6))
    }

    private fun build() {
        val all = visits()
        selected.retainAll(all.mapTo(HashSet()) { lineKey(it) })
        listed = all
        selectBar.visibility = if (selected.isEmpty()) View.GONE else View.VISIBLE
        selectCount.text = "${selected.size} selected"
        val marks = Bookmarks.all(this)
        bookmarked = marks.associateBy { it.url }
        val words = search.text.toString().trim()
        val off = History.days(this) <= 0
        val paused = Prefs.get(this, Prefs.HISTORY_PAUSED)
        pause.text = if (paused) "Resume" else "Pause"
        pause.visibility = if (off) View.GONE else View.VISIBLE
        search.visibility = if (all.isEmpty() && marks.isEmpty()) View.GONE else View.VISIBLE
        // Not while searching, which looks through everything, and not while picking, so that no picked line leaves the list.
        chips.visibility = if (all.isEmpty() || words.isNotEmpty() || selected.isNotEmpty()) View.GONE else View.VISIBLE
        showChips()
        holder.removeAllViews()
        if (off) holder.addView(note("History is off in Settings. New pages are not saved."))
        else if (paused) holder.addView(note("Paused. New pages are not saved."))

        if (words.isNotEmpty()) {
            val saved = marks.filter { it.name.contains(words, true) || it.url.contains(words, true) }
            val savedUrls = saved.mapTo(HashSet()) { it.url }
            val found = all.filter { it.url !in savedUrls && (it.name.contains(words, true) || it.url.contains(words, true)) }
            listed = found
            if (saved.isEmpty() && found.isEmpty()) {
                holder.addView(note("Nothing matches."))
                return
            }
            holder.addView(View(this), LinearLayout.LayoutParams(1, Ui.dp(this, 10)))
            val card = newCard()
            saved.take(shown).forEach { addRow(card, row(it.url, it.name, null, null)) }
            found.take(shown).forEach { addRow(card, row(it.url, it.name, it, whenOf(it))) }
            if (found.size > shown) more()
            return
        }

        if (all.isEmpty()) {
            if (!off && !paused) holder.addView(note("No history yet. Pages you visit in normal tabs are listed here."))
            return
        }
        val kept = all.filter { passes(it) }
        listed = kept
        if (kept.isEmpty()) {
            holder.addView(note("No pages match this filter."))
            return
        }
        if (bySite()) listSites(kept) else listDays(kept)
        if (selected.isEmpty()) holder.addView(note("Press and hold a page to pick several.").apply { gravity = Gravity.CENTER })
    }

    private fun passes(visit: History.Visit): Boolean = when (only) {
        Only.ALL -> true
        Only.BOOKMARKED -> visit.url in bookmarked
        Only.TIMED -> visit.time == History.TIMED
        Only.DATE -> visit.time == History.DATE
        Only.UNDATED -> visit.time == History.NONE
    }

    // By day, and in a day by site: a site with several pages takes one line that unfolds (DECISIONS.md 365).
    private fun listDays(pages: List<History.Visit>) {
        val oldest = oldestDayFirst()
        val days = groups(pages).entries.toList()
        var lines = 0
        for ((group, visits) in if (oldest) days.asReversed() else days) {
            if (lines >= shown) break
            val (undated, at) = group
            holder.addView(heading(if (undated || at == null) "No date" else dayName(at)))
            val card = newCard()
            for ((site, ofSite) in (if (oldest) visits.asReversed() else visits).groupBy { History.site(it.url) }) {
                if (lines >= shown) break
                lines++
                if (ofSite.size == 1) {
                    addRow(card, row(ofSite[0].url, ofSite[0].name, ofSite[0], null))
                    continue
                }
                val key = "$undated|$at|$site"
                addRow(card, siteRow(key, site, ofSite))
                if (key in open) ofSite.forEach { addRow(card, row(it.url, it.name, it, null, true)) }
            }
        }
        if (lines >= shown) more()
    }

    // One line for each site, from every day; its pages say when they were visited.
    private fun listSites(pages: List<History.Visit>) {
        val latest = pages.groupBy { History.site(it.url) }.entries.toList()
        val order = siteOrder()
        val sites = when (order) {
            SiteOrder.LATEST -> latest
            SiteOrder.OLDEST -> latest.asReversed()
            SiteOrder.NAME -> latest.sortedBy { it.key.lowercase() }
            SiteOrder.MOST -> latest.sortedByDescending { it.value.size }
        }
        holder.addView(View(this), LinearLayout.LayoutParams(1, Ui.dp(this, 10)))
        val card = newCard()
        for ((site, ofSite) in sites.take(shown)) {
            val key = "site|$site"
            addRow(card, siteRow(key, site, ofSite, spanned = false))
            if (key in open) {
                val inside = if (order == SiteOrder.OLDEST) ofSite.asReversed() else ofSite
                inside.forEach { addRow(card, row(it.url, it.name, it, whenOf(it), true)) }
            }
        }
        if (sites.size > shown) more()
    }

    private fun more() {
        val button = Ui.secondaryButton(this, "Show more").apply {
            setOnClickListener {
                shown += PAGE
                build()
            }
        }
        holder.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@HistoryActivity, 14)
        })
    }

    private fun logo(url: String): Bitmap = logos.getOrPut(url) { HistoryIcons.best(this, url, bookmarked.keys) }

    private fun picture(url: String) = ImageView(this).apply {
        setImageBitmap(logo(url))
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, Ui.dp(context, 12f))
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    // The shared look of a line in the list. Opaque, so a swipe's colour does not show through it.
    private fun lineBox() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 14f)
        }
        setPadding(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8))
        isClickable = true
        isFocusable = true
    }

    private fun small(words: String) = TextView(this).apply {
        text = words
        textSize = 12f
        setTextColor(Ui.MUTED)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    // A site's line: how many pages and when; a tap unfolds them, a swipe deletes them all.
    private fun siteRow(key: String, site: String, pages: List<History.Visit>, spanned: Boolean = true): View {
        val unfold = {
            if (!open.remove(key)) open.add(key)
            build()
        }
        val picking = selected.isNotEmpty()
        val line = lineBox().apply {
            setOnClickListener { if (picking) pick(pages) else unfold() }
            setOnLongClickListener {
                pick(pages)
                true
            }
            if (picking) {
                val count = pages.count { lineKey(it) in selected }
                addView(tick(if (count == 0) Tick.OFF else if (count == pages.size) Tick.ON else Tick.PART), tickPlace())
            }
            addView(picture(pages[0].url), LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = site
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                val timed = if (spanned) pages.filter { it.time == History.TIMED }.map { it.whenMs } else emptyList()
                val span = if (timed.isEmpty()) "" else {
                    val from = clock(timed.minOf { it })
                    val to = clock(timed.maxOf { it })
                    "  •  " + if (from == to) to else "$from – $to"
                }
                addView(small(this@HistoryActivity.pages(pages.size) + span))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 12) })
            addView(TextView(context).apply {
                text = "›"
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(Ui.EMBER)
                rotation = if (key in open) -90f else 90f
                // While picking, a tap on the row picks the site's pages, so the arrow unfolds.
                if (picking) setOnClickListener { unfold() }
            }, LinearLayout.LayoutParams(Ui.dp(context, 28), Ui.dp(context, if (picking) 40 else 28)))
        }
        return SwipeRow(this, line, { delete(pages) }, null).apply { swipeOn = !picking }
    }

    // `visit` is null for a bookmark that the search found; `whenWords` is the line under the site in a search.
    private fun row(url: String, name: String, visit: History.Visit?, whenWords: String?, inSite: Boolean = false): View {
        val ctx: Context = this
        val address = Uri.parse(url)
        val site = History.site(url) + address.path.orEmpty().trimEnd('/')
        val picking = selected.isNotEmpty()
        val line = lineBox().apply {
            // A page inside an unfolded site sits to the right, with no logo of its own.
            if (inSite) setPadding(Ui.dp(ctx, if (picking) 40 else 60), Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6))
            setOnClickListener {
                if (picking) {
                    visit?.let { pick(listOf(it)) } // a bookmark is not picked here
                } else {
                    setResult(RESULT_OK, Intent().putExtra(URL, url))
                    finish()
                }
            }
            if (visit != null) setOnLongClickListener {
                pick(listOf(visit))
                true
            }
            if (picking && visit != null) addView(tick(if (lineKey(visit) in selected) Tick.ON else Tick.OFF), tickPlace())
            if (!inSite) addView(picture(url), LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = name.ifEmpty { History.site(url) }
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(TextView(ctx).apply {
                    text = if (visit?.siteOnly == true && name.isEmpty()) "Tap opens the front page" else site
                    textSize = 12f
                    setTextColor(Ui.MUTED)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, Ui.dp(ctx, 2), 0, 0)
                })
                if (url in bookmarked) addView(TextView(ctx).apply {
                    text = "Bookmark"
                    textSize = 11f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.EMBER)
                    background = GradientDrawable().apply {
                        setColor(Ui.accentA(0x24))
                        cornerRadius = Ui.dp(ctx, 10f)
                        setStroke(Ui.dp(ctx, 1), Ui.EMBER)
                    }
                    setPadding(Ui.dp(ctx, 9), Ui.dp(ctx, 2), Ui.dp(ctx, 9), Ui.dp(ctx, 2))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 4)
                })
                if (whenWords != null) addView(TextView(ctx).apply {
                    text = whenWords
                    textSize = 11f
                    setTextColor(Ui.MUTED)
                    setPadding(0, Ui.dp(ctx, 3), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = if (inSite) 0 else Ui.dp(ctx, 12) })
            if (visit != null && visit.time == History.TIMED && whenWords == null) addView(TextView(ctx).apply {
                text = clock(visit.whenMs)
                textSize = 12f
                setTextColor(Ui.MUTED)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(ctx, 8)
            })
        }
        // A bookmark is deleted on its own screen, not from here.
        return SwipeRow(ctx, line, { visit?.let { delete(listOf(it)) } }, null).apply { swipeOn = visit != null && !picking }
    }

    private fun tick(state: Int) = Tick(this, state)

    private fun tickPlace() = LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)).apply { marginEnd = Ui.dp(this@HistoryActivity, 12) }

    private fun delete(visits: List<History.Visit>) {
        commitDelete()
        pending = visits
        handler.removeCallbacks(undoExpire)
        val first = visits[0]
        val oneSite = visits.all { History.site(it.url) == History.site(first.url) }
        val what = when {
            visits.size == 1 -> first.name.ifEmpty { History.site(first.url) }
            oneSite -> "${visits.size} pages of ${History.site(first.url)}"
            else -> pages(visits.size)
        }
        undoBar.show(Glyph.TRASH, DELETE_RED, "Deleted", what, UNDO_MS)
        handler.postDelayed(undoExpire, UNDO_MS)
        build()
    }

    private fun undo() {
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        pending = emptyList()
        build()
    }

    private fun commitDelete() {
        if (pending.isEmpty()) return
        val gone = pending
        pending = emptyList()
        History.remove(this, gone)
    }

    // Two steps: what to remove, then a card that says how many pages go (DECISIONS.md 362).
    private fun chooseClear() {
        hideKeyboard()
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        commitDelete()
        val all = History.all(this)
        val dated = all.filter { it.time != History.NONE }
        val days = dated.map { History.dayStart(it.whenMs) }.distinct().sortedDescending()
        val options = listOf(
            PickOption(ALL, "All history", "Every page in the list."),
            PickOption(CHOOSE, "Choose days", "Tick exactly what goes."),
            PickOption(SITES, "Choose sites", "A site's pages, from every day."),
        ) +
            days.dropLast(1).map { day ->
                val label = dayName(day).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }
                PickOption(day.toString(), "Older than $label", "${pages(dated.count { it.whenMs < day })} from before that day.")
            }
        picker.show("Clear history", "Choose what to remove. Bookmarks stay.", options, "") {
            when (it) {
                CHOOSE -> chooseDays()
                SITES -> chooseSites()
                else -> confirmClear(it)
            }
        }
    }

    // Ticks for each day and each group with no date; only what is ticked goes (DECISIONS.md 387).
    private fun chooseDays() {
        val listed = groups(History.all(this)).entries.toList()
        if (listed.isEmpty()) return
        val choices = listed.mapIndexed { i, (key, visits) ->
            val (undated, at) = key
            if (!undated && at != null) {
                Choice(dayName(at), pages(visits.size), false)
            } else {
                // Between the day it is listed under and the next older day with pages.
                val older = listed.drop(i + 1).firstOrNull { !it.key.first }?.key?.second
                val where = when {
                    at != null && older != null -> "Between ${plainDay(at)} and ${plainDay(older)}"
                    at != null -> "Older than ${plainDay(at)}"
                    older != null -> "Newer than ${plainDay(older)}"
                    else -> "No dated pages"
                }
                Choice("No date", "$where  •  ${pages(visits.size)}", false, accent = true)
            }
        }
        val chosen = { ticked: List<Boolean> -> listed.filterIndexed { i, _ -> ticked.getOrNull(i) == true } }
        sheet.show(
            title = "Choose days",
            body = "Tick what to clear. Bookmarks are not removed. This cannot be undone.",
            confirm = "Clear",
            dangerConfirm = true,
            choices = choices,
            confirmFor = { ticked ->
                val n = chosen(ticked).sumOf { it.value.size }
                if (n == 0) "Clear" else "Clear ${pages(n)}"
            },
        ) { ticked ->
            val picked = chosen(ticked)
            val days = picked.filter { !it.key.first }.mapNotNullTo(HashSet()) { it.key.second }
            val done = History.clearChosen(this, picked.flatMap { it.value }, days)
            Trace.log("ACTION", "history cleared chosen days=${days.size} groups=${picked.size} ok=$done")
            logos.clear()
            shown = PAGE
            build()
        }
    }

    // A tick for each site, the one visited last first; every listed line of a ticked site goes (DECISIONS.md 388).
    private fun chooseSites() {
        val sites = History.all(this).groupBy { History.site(it.url) }.entries.toList()
        if (sites.isEmpty()) return
        val choices = sites.map { (site, visits) ->
            val undated = if (visits.any { it.time == History.NONE }) "  •  No date too" else ""
            Choice(site, pages(visits.size) + undated, false)
        }
        val chosen = { ticked: List<Boolean> -> sites.filterIndexed { i, _ -> ticked.getOrNull(i) == true }.flatMap { it.value } }
        sheet.show(
            title = "Choose sites",
            body = "Tick the sites to clear from every day. Bookmarks and sign-ins stay. This cannot be undone.",
            confirm = "Clear",
            dangerConfirm = true,
            choices = choices,
            confirmFor = { ticked ->
                val n = chosen(ticked).size
                if (n == 0) "Clear" else "Clear ${pages(n)}"
            },
        ) { ticked ->
            val gone = chosen(ticked)
            val done = History.clearChosen(this, gone, emptySet())
            Trace.log("ACTION", "history cleared sites=${ticked.count { it }} ok=$done")
            logos.clear()
            shown = PAGE
            build()
        }
    }

    // A day's name inside a sentence.
    private fun plainDay(day: Long): String = dayName(day).let { if (it == "Today" || it == "Yesterday") it.lowercase() else it }

    private fun pages(n: Int) = if (n == 1) "1 page" else "$n pages"

    private fun confirmClear(value: String) {
        val limit = value.toLongOrNull()
        val all = History.all(this)
        val count = all.count { limit == null || (it.time != History.NONE && it.whenMs < limit) }
        // Clearing by age leaves the pages with no date, unless the box is ticked, and then takes only the groups listed below
        // that day (DECISIONS.md 387).
        val below = if (limit == null) emptyList() else groups(all).filterKeys { (none, at) -> none && at != null && at <= limit }.values.flatten()
        val choices = if (limit == null || below.isEmpty()) emptyList()
        else listOf(Choice("Also remove pages with no date", "${pages(below.size)}, only those below ${plainDay(limit)}.", false))
        val what = if (limit == null) "All history: ${pages(count)}." else "${pages(count)} from before ${dayName(limit)}."
        sheet.show(
            title = "Clear history?",
            body = "$what Bookmarks are not removed. This cannot be undone.",
            confirm = "Clear",
            dangerConfirm = true,
            choices = choices,
            choicesOptional = true,
        ) { ticked ->
            val also = ticked.firstOrNull() == true
            val done = History.clear(this, limit, if (also) below.mapTo(HashSet()) { it.url } else emptySet())
            Trace.log("ACTION", "history cleared all=${limit == null} undated=$also ok=$done")
            logos.clear()
            shown = PAGE
            build()
        }
    }

    companion object {
        const val URL = "url"
        private const val SEARCH = "search"
        private const val ALL = "all"
        private const val CHOOSE = "choose"
        private const val SITES = "sites"
        private const val PAGE = 150
        private const val UNDO_MS = 5000L
    }

    private enum class Only(val label: String) {
        ALL("All pages"), BOOKMARKED("Bookmarked"), TIMED("With a time"), DATE("Date only"), UNDATED("No date")
    }

    private enum class SiteOrder(val label: String) { LATEST("Latest"), OLDEST("Oldest"), NAME("Name"), MOST("Most pages") }
}

// A button under the search: what is chosen and a small arrow. Its border takes the accent while its menu is open, and while
// it holds back part of the list.
private class HistoryChip(context: Context, tap: () -> Unit) : LinearLayout(context) {
    private val words = TextView(context).apply {
        textSize = 13f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Ui.INK)
        maxLines = 1
    }
    private var marked = false
    private var opened = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(words)
        addView(TextView(context).apply {
            text = "›"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Ui.EMBER)
            rotation = 90f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(Ui.dp(context, 18), Ui.dp(context, 18)).apply { marginStart = Ui.dp(context, 6) })
        isClickable = true
        isFocusable = true
        paint()
        setPadding(Ui.dp(context, 14), Ui.dp(context, 8), Ui.dp(context, 10), Ui.dp(context, 8)) // after the background
        Ui.springPress(this)
        setOnClickListener { tap() }
    }

    fun show(label: String, part: Boolean) {
        words.text = label
        marked = part
        paint()
    }

    fun open(value: Boolean) {
        opened = value
        paint()
    }

    private fun paint() {
        background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 18f)
            setStroke(Ui.dp(context, 1), if (marked || opened) Ui.EMBER else Ui.LINE)
        }
    }
}

// The round mark in front of a row while pages are picked: empty, ticked, or a dash for a site with only some pages picked.
private class Tick(context: Context, private val state: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        contentDescription = when (state) {
            ON -> "Picked"
            PART -> "Partly picked"
            else -> "Not picked"
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val stroke = Ui.dp(context, 2f)
        paint.style = if (state == OFF) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = stroke
        paint.color = if (state == OFF) Ui.MUTED else Ui.EMBER
        canvas.drawCircle(w / 2f, w / 2f, w / 2f - stroke / 2f, paint)
        if (state == OFF) return
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Ui.ON_ACCENT
        path.reset()
        if (state == ON) {
            path.moveTo(w * 0.28f, w * 0.52f)
            path.lineTo(w * 0.44f, w * 0.67f)
            path.lineTo(w * 0.72f, w * 0.35f)
        } else {
            path.moveTo(w * 0.3f, w * 0.5f)
            path.lineTo(w * 0.7f, w * 0.5f)
        }
        canvas.drawPath(path, paint)
    }

    companion object {
        const val OFF = 0
        const val ON = 1
        const val PART = 2
    }
}
