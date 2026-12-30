package io.github.g_c_3.ardour

import android.animation.ValueAnimator
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlin.math.abs
import kotlin.math.cos
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.sin

// The files Ardour has saved (DECISIONS.md 323), opened from the menu. Everything is read from the system when the screen opens and
// again every second while a download runs; Ardour keeps no list of its own. A card shows what takes the room, by type, and filters
// by it; files are grouped by day, searched and sorted (DECISIONS.md 380). Tap a finished file to open it; a row's icons cancel,
// retry or delete. A long press selects, with Delete, Hide and Share at the top; sliding on from it, or down the file tiles,
// selects or deselects more (354).
class DownloadsActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = ConfirmSheet(this) {}
    private lateinit var previews: Previews
    private lateinit var holder: LinearLayout
    private lateinit var pageHeader: View
    private lateinit var selectBar: LinearLayout
    private lateinit var selectCount: TextView
    private lateinit var undoBar: UndoBar
    private var pendingDelete: List<Downloads.Item> = emptyList() // off the list, not yet deleted (DECISIONS.md 358)
    private var current: List<Downloads.Item> = emptyList() // the rows shown, in their order
    private var all: List<Downloads.Item> = emptyList()
    private var kind: FileKind? = null // the type the list is narrowed to
    private var order = Sort.NEWEST
    private var sortMenu: PopupWindow? = null
    private var query = ""
    private lateinit var searchField: SearchField
    private val selected = LinkedHashSet<String>()
    private var selecting = false
    private val rows = LinkedHashMap<String, RowRef>() // the rows on screen, in order
    private var headerSelecting = false
    private lateinit var scroll: DragScroll
    private lateinit var selectAllButton: GlyphButton
    private lateinit var deleteButton: GlyphButton
    private lateinit var hideButton: GlyphButton
    private lateinit var shareButton: GlyphButton
    private var dragBase: Set<String> = emptySet()
    private var dragAnchor = 0
    private var dragValue = true

    private class RowRef(val view: View, val swipe: SwipeRow, val badge: Badge, val actions: View, val highlight: GradientDrawable) {
        var picked = false
        var fade: ValueAnimator? = null
    }
    private var lastHidden: List<String> = emptyList()
    private val undoExpire = Runnable {
        undoBar.dismiss()
        commitDelete()
    }
    // What is drawn now; null forces a redraw (an empty list has an empty signature, so "" could not mean "unknown").
    private var shown: String? = null
    private val tick = Runnable { refresh() }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        previews = Previews(this)
        val pad = Ui.dp(this, 20)
        holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        kind = savedInstanceState?.getString("kind")?.let { saved -> FileKind.values().firstOrNull { it.name == saved } }
        order = Sort.values().firstOrNull { it.name == savedInstanceState?.getString("order") } ?: Sort.NEWEST
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        val header = PageHeader(this, "Downloads") { finish() }
        searchField = SearchField(this, { words ->
            query = words
            shown = null
            refresh()
        }, { header.foldTitle(it) }, {}, "Search files")
        header.attach(searchField)
        pageHeader = header
        selectCount = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
        }
        selectBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(icon(Glyph.CLOSE, "Leave selection") { exitSelection() })
            addView(selectCount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@DownloadsActivity, 8) })
            selectAllButton = icon(Glyph.SELECT_ALL, "Select all") { toggleAll() }
            deleteButton = icon(Glyph.TRASH, "Delete selected") { askRemoveSelected() }.apply { tint = DELETE_RED }
            hideButton = icon(Glyph.HIDE, "Hide selected") { hideSelected() }.apply { tint = HIDE_BLUE }
            shareButton = icon(Glyph.SHARE, "Share selected") { shareSelected() }.apply { tint = Ui.EMBER }
            addView(selectAllButton)
            addView(deleteButton)
            addView(hideButton)
            addView(shareButton)
        }
        val headers = FrameLayout(this).apply {
            addView(pageHeader, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(selectBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        column.addView(headers, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)))
        column.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@DownloadsActivity, 16)
        })
        scroll = DragScroll(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Edge to edge at target SDK 36: keep content clear of the system bars.
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        undoBar = UndoBar(this) { undo() }
        scroll.selecting = { selecting }
        scroll.indexAt = { y, nearest -> rowAt(y, nearest) }
        scroll.onBegin = { index -> beginDrag(index, rows.keys.elementAt(index) !in selected) }
        scroll.onMove = { index -> dragTo(index) }
        scroll.onEnd = { endDrag() }
        val root = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val wide = minOf(resources.displayMetrics.widthPixels - Ui.dp(this@DownloadsActivity, 32), Ui.dp(this@DownloadsActivity, 420))
            addView(undoBar, FrameLayout.LayoutParams(wide, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = Ui.dp(this@DownloadsActivity, 24)
            })
        }
        setContentView(root)
        Ui.styleWindow(window)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    override fun onResume() {
        super.onResume()
        shown = null
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("kind", kind?.name)
        outState.putString("order", order.name)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    // Leaving the screen ends the chance to undo.
    override fun onStop() {
        sortMenu?.dismiss()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        commitDelete()
        super.onStop()
    }

    override fun onDestroy() {
        previews.close()
        super.onDestroy()
    }

    // Android 13+ with target SDK 36 no longer calls onBackPressed: a back callback must be registered.
    @TargetApi(33)
    private fun registerBack() {
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, OnBackInvokedCallback {
            back()
        })
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (!back()) super.onBackPressed()
    }

    // One step back: close a card, else leave selection, else (false) let the system leave the screen.
    private fun back(): Boolean {
        if (sheet.showing) {
            sheet.dismiss()
            return true
        }
        if (selecting) {
            exitSelection()
            return true
        }
        if (searchField.isOpen) {
            searchField.fold()
            return true
        }
        if (Build.VERSION.SDK_INT >= 33) finish()
        return Build.VERSION.SDK_INT >= 33
    }

    private fun refresh() {
        handler.removeCallbacks(tick)
        // A redraw would pull the rows from under a sliding finger.
        // Nor from under the open sort menu.
        if (::scroll.isInitialized && scroll.busy || sortMenu != null) {
            handler.postDelayed(tick, 300L)
            return
        }
        val items = Downloads.list(this).filter { item -> pendingDelete.none { it.key == item.key } }
        val signature = items.joinToString("|") { "${it.key}:${it.state}:${it.bytes}:${it.total}:${it.name}:${it.note}" }
        if (signature != shown) {
            shown = signature
            build(items)
        }
        if (items.any { it.state == Downloads.State.RUNNING || it.state == Downloads.State.WAITING }) handler.postDelayed(tick, 1000L)
    }

    private fun build(items: List<Downloads.Item>) {
        all = items
        // With one type there is nothing to filter.
        if (kind != null && (items.none { FileKind.of(it.name) == kind } || items.map { FileKind.of(it.name) }.distinct().size < 2)) kind = null
        val words = query.trim()
        val found = if (words.isEmpty()) items.filter { kind == null || FileKind.of(it.name) == kind }
        else items.filter { it.name.contains(words, true) || it.host.contains(words, true) }
        // Running and paused downloads stay on top; the rest follow the chosen order.
        val running = found.filter { it.live }
        val rest = found.filter { !it.live }.let { list ->
            when (order) {
                Sort.NEWEST -> list.sortedByDescending { it.whenMs }
                Sort.OLDEST -> list.sortedBy { it.whenMs }
                Sort.LARGEST -> list.sortedByDescending { size(it) }
                Sort.NAME -> list.sortedBy { it.name.lowercase() }
            }
        }
        current = running + rest
        selected.retainAll(current.map { it.key }.toSet())
        if (current.isEmpty()) selecting = false
        // Rows that come or go do so with a fade, and the rest slide into place (357).
        if (holder.childCount > 0 && rows.keys != current.mapTo(LinkedHashSet()) { it.key }) {
            TransitionManager.beginDelayedTransition(holder, TransitionSet().addTransition(Fade()).addTransition(ChangeBounds()).setDuration(240L))
        }
        rows.clear()
        holder.removeAllViews()
        if (items.isEmpty()) {
            note("Nothing saved yet. A long press on a picture, or a file a page offers, saves here.")
            applySelection(false)
            return
        }
        if (words.isEmpty()) holder.addView(summary())
        if (current.isEmpty()) note("No file matches “$words”.")
        if (running.isNotEmpty()) group("In progress", running)
        if (order == Sort.NEWEST || order == Sort.OLDEST) {
            for ((label, list) in rest.groupBy { day(it.whenMs) }) group(label, list)
        } else if (rest.isNotEmpty()) {
            group(if (order == Sort.LARGEST) "Largest first" else "By name", rest)
        }
        applySelection(false)
    }

    private fun note(words: String) {
        holder.addView(Ui.body(this, words).apply {
            setPadding(Ui.dp(this@DownloadsActivity, 4), Ui.dp(this@DownloadsActivity, 24), Ui.dp(this@DownloadsActivity, 4), 0)
        })
    }

    private fun group(label: String, list: List<Downloads.Item>) {
        holder.addView(text(label.uppercase(), 12f, Ui.MUTED, true).apply {
            letterSpacing = 0.08f
            setPadding(Ui.dp(this@DownloadsActivity, 8), Ui.dp(this@DownloadsActivity, 18), 0, Ui.dp(this@DownloadsActivity, 8))
        })
        // The same small margin on all four sides, so a selected row's rounded fill sits evenly inside the card.
        val inset = Ui.dp(this, 6)
        val card = Ui.card(this).apply { setPadding(inset, inset, inset, inset) }
        list.forEachIndexed { index, item ->
            if (index > 0) card.addView(Ui.divider(this).apply {
                (layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = Ui.dp(this@DownloadsActivity, 8)
                    marginEnd = Ui.dp(this@DownloadsActivity, 8)
                }
            })
            card.addView(row(item))
        }
        holder.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // The room the files take, a bar split by type, a chip for each type present and the sort order (DECISIONS.md 380).
    private fun summary(): View {
        val card = Ui.card(this).apply { setPadding(Ui.dp(context, 16), Ui.dp(context, 16), Ui.dp(context, 16), Ui.dp(context, 16)) }
        val kinds = all.groupBy { FileKind.of(it.name) }.entries.sortedByDescending { entry -> entry.value.sumOf { size(it) } }
        val picked = all.filter { kind == null || FileKind.of(it.name) == kind }
        card.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            val room = picked.sumOf { size(it) }
            addView(text(if (room > 0L) Downloads.sizeText(room) else "0 KB", 22f, Ui.INK, true).apply { maxLines = 1 })
            val every = pill("All ${all.size} ${if (all.size == 1) "file" else "files"}", false, Ui.INK, null) { choose(null) }
            // Its border wears the colours of the types that are there.
            every.background = Rim(kinds.map { Ui.kindColor(it.key) }.toIntArray(), Ui.dp(context, if (kind == null) 2f else 1f), Ui.dp(context, 18f), if (kind == null) (Ui.INK and 0x00FFFFFF) or 0x1F000000 else 0)
            addView(every, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@DownloadsActivity, 10)
            })
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(pill(order.label + " \u25be", false, Ui.INK, null) {}.apply { setOnClickListener { showSorts(this) } })
        })
        val sized = kinds.filter { entry -> entry.value.sumOf { size(it) } > 0L }
        val total = all.sumOf { size(it) }
        if (total > 0L) {
            // One thin strip, each type's share in a darker shade of its colour; a tap on a share filters.
            val shares = sized.map { (type, list) ->
                val strength = if (kind == null || kind == type) 0.62f else 0.25f
                // A small share keeps a width a finger can find.
                maxOf(list.sumOf { size(it) }.toFloat() / total, 0.06f) to blend(Ui.kindColor(type), Ui.CARD, strength)
            }
            val strip = Strip(this, shares) { index -> if (kinds.size > 1) choose(sized[index].key) }
            strip.contentDescription = "Room taken by type"
            card.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 26)).apply { topMargin = Ui.dp(this@DownloadsActivity, 6) })
        }
        if (kinds.size > 1) {
            val chips = Flow(this, Ui.dp(this, 8))
            for ((type, list) in kinds) {
                chips.addView(pill("${plural(type)}  ${list.size}", kind == type, Ui.kindColor(type), sample(type)) { choose(type) })
            }
            card.addView(chips, spaced(8))
        }
        return card
    }

    // The sort orders drop down under their button; a tap picks one and closes (DECISIONS.md 381).
    private fun showSorts(anchor: View) {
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
        val menu = PopupWindow(list, Ui.dp(this, 172), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        for (sort in Sort.values()) {
            val on = sort == order
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = Ui.dp(context, 44)
                setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), 0)
                if (on) background = GradientDrawable().apply {
                    setColor(Ui.accentA(0x26))
                    cornerRadius = Ui.dp(context, 12f)
                }
                addView(text(sort.label, 15f, if (on) Ui.EMBER else Ui.INK, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (on) addView(text("\u2713", 15f, Ui.EMBER, true))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    order = sort
                    menu.dismiss()
                }
            })
        }
        menu.elevation = Ui.dp(this, 12f)
        menu.setOnDismissListener {
            sortMenu = null
            redraw()
        }
        sortMenu = menu
        menu.showAsDropDown(anchor, 0, Ui.dp(this, 6), Gravity.END)
    }

    private fun choose(type: FileKind?) {
        kind = if (kind == type) null else type
        redraw()
    }

    private fun redraw() {
        shown = null
        refresh()
    }

    private fun pill(words: String, on: Boolean, color: Int, icon: String?, tap: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            // A type's button has a soft tint of its colour, and a border only while it is chosen.
            val typed = icon != null
            setColor(if (on) (color and 0x00FFFFFF) or 0x33000000 else if (typed) (color and 0x00FFFFFF) or 0x14000000 else 0)
            cornerRadius = Ui.dp(context, 18f)
            if (on || !typed) setStroke(Ui.dp(context, if (on) 2 else 1), if (on) color else Ui.LINE)
        }
        setPadding(Ui.dp(context, 12), Ui.dp(context, 7), Ui.dp(context, 12), Ui.dp(context, 7))
        if (icon != null) addView(FileTile(context, icon), LinearLayout.LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)).apply { marginEnd = Ui.dp(context, 7) })
        addView(text(words, 13f, Ui.INK, true))
        isClickable = true
        isFocusable = true
        Ui.springPress(this)
        setOnClickListener { tap() }
    }

    private fun text(words: String, size: Float, color: Int, strong: Boolean) = TextView(this).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.textPx(context, size))
        setTextColor(color)
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun blend(color: Int, under: Int, strength: Float): Int {
        fun mix(shift: Int) = ((color shr shift and 0xFF) * strength + (under shr shift and 0xFF) * (1f - strength)).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private fun spaced(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = Ui.dp(this@DownloadsActivity, top)
    }

    // Only finished files take room.
    private fun size(item: Downloads.Item): Long =
        if (item.state == Downloads.State.DONE) maxOf(item.total, item.bytes, 0L) else 0L

    private fun plural(type: FileKind): String = when (type) {
        FileKind.DOC -> "Documents"
        FileKind.CODE -> "Code"
        FileKind.PICTURE -> "Pictures"
        FileKind.VIDEO -> "Videos"
        FileKind.AUDIO -> "Audio"
        FileKind.ARCHIVE -> "Archives"
        FileKind.APP -> "Apps"
        FileKind.OTHER -> "Other"
    }

    // A name whose tile stands for the whole type.
    private fun sample(type: FileKind): String = when (type) {
        FileKind.DOC -> "a.txt"
        FileKind.CODE -> "a.xml"
        FileKind.PICTURE -> "a.jpg"
        FileKind.VIDEO -> "a.mp4"
        FileKind.AUDIO -> "a.mp3"
        FileKind.ARCHIVE -> "a.zip"
        FileKind.APP -> "a.apk"
        FileKind.OTHER -> "a"
    }

    private fun day(whenMs: Long): String {
        val date = Calendar.getInstance().apply { timeInMillis = whenMs }
        val mark = Calendar.getInstance()
        fun same() = date.get(Calendar.YEAR) == mark.get(Calendar.YEAR) && date.get(Calendar.DAY_OF_YEAR) == mark.get(Calendar.DAY_OF_YEAR)
        if (same()) return "Today"
        mark.add(Calendar.DAY_OF_YEAR, -1)
        if (same()) return "Yesterday"
        mark.add(Calendar.DAY_OF_YEAR, 1)
        val pattern = if (date.get(Calendar.YEAR) == mark.get(Calendar.YEAR)) "d MMMM" else "d MMMM yyyy"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(whenMs))
    }

    private fun swipeDelete(item: Downloads.Item) = askRemove(item)

    // Saved files and dead entries go at once, with a few seconds to undo: they leave the list now and are deleted when the
    // bar has run out, another delete or hide starts, or the screen is left (DECISIONS.md 358).
    private fun deleteWithUndo(items: List<Downloads.Item>) {
        commitDelete()
        pendingDelete = items
        val one = items.singleOrNull()
        val listOnly = items.all { it.state == Downloads.State.MOVED || it.state == Downloads.State.FAILED }
        val words = when {
            one == null -> "${items.size} " + if (listOnly) "entries removed" else "files deleted"
            listOnly -> "Removed from the list"
            else -> "File deleted"
        }
        offerUndo(Glyph.TRASH, DELETE_RED, words, one?.name)
    }

    private fun offerUndo(glyph: Glyph, color: Int, words: String, name: String?) {
        handler.removeCallbacks(undoExpire)
        undoBar.show(glyph, color, words, name, UNDO_MS)
        handler.postDelayed(undoExpire, UNDO_MS)
        shown = null
        refresh()
    }

    private fun undo() {
        handler.removeCallbacks(undoExpire)
        undoBar.dismiss()
        if (pendingDelete.isNotEmpty()) pendingDelete = emptyList() else Downloads.unhide(this, lastHidden)
        shown = null
        refresh()
    }

    private fun commitDelete() {
        val items = pendingDelete
        if (items.isEmpty()) return
        pendingDelete = emptyList()
        var failed = 0
        for (item in items) if (!Downloads.remove(this, item)) failed++
        if (failed == 0 || isFinishing) return
        shown = null
        refresh()
        sheet.showInfo("Not all removed", "$failed could not be removed by the system.")
    }

    // A card about a swiped row has closed: a row that is still there slides back. Posted, so that a delete has already taken
    // its row away (357).
    private fun settleRows() {
        handler.post { rows.values.forEach { it.swipe.settle() } }
    }

    private fun swipeHide(item: Downloads.Item) {
        if (item.live) {
            shown = null
            refresh()
            return
        }
        hideNow(listOf(item))
    }

    private fun hideNow(items: List<Downloads.Item>) {
        commitDelete()
        Downloads.hide(this, items)
        lastHidden = items.map { it.key }
        val one = items.singleOrNull()
        offerUndo(Glyph.HIDE, HIDE_BLUE, if (one != null) "Hidden" else "${items.size} hidden", one?.name)
    }

    private fun startSelecting(item: Downloads.Item) {
        selecting = true
        selected.add(item.key)
        applySelection(true)
    }

    private fun toggle(item: Downloads.Item) {
        if (!selected.add(item.key)) selected.remove(item.key)
        if (selected.isEmpty()) selecting = false
        applySelection(true)
    }

    private fun exitSelection() {
        selecting = false
        selected.clear()
        applySelection(true)
    }

    // Everything selected: the same button clears the selection and stays, so that it can select all again.
    private fun toggleAll() {
        if (current.all { it.key in selected }) selected.clear() else selected.addAll(current.map { it.key })
        applySelection(true)
    }

    // The row at a screen height: with `nearest`, the closest one when the finger is above, below or between rows.
    private fun rowAt(y: Float, nearest: Boolean): Int? {
        val place = IntArray(2)
        var last: Int? = null
        rows.values.forEachIndexed { index, ref ->
            ref.view.getLocationOnScreen(place)
            if (y < place[1]) return if (nearest) last ?: index else null
            if (y < place[1] + ref.view.height) return index
            last = index
        }
        return if (nearest) last else null
    }

    // A slide gives every row from where it began to where it is one state; rows it has left again go back.
    private fun beginDrag(index: Int, value: Boolean) {
        dragBase = selected.toSet()
        dragAnchor = index
        dragValue = value
        dragTo(index)
    }

    private fun dragTo(index: Int) {
        val keys = rows.keys.toList()
        if (keys.isEmpty()) return
        val from = minOf(dragAnchor, index).coerceIn(0, keys.size - 1)
        val to = maxOf(dragAnchor, index).coerceIn(0, keys.size - 1)
        val next = LinkedHashSet(dragBase)
        for (i in from..to) if (dragValue) next.add(keys[i]) else next.remove(keys[i])
        if (next == selected) return
        selected.clear()
        selected.addAll(next)
        applySelection(true)
    }

    private fun endDrag() {
        if (selecting && selected.isEmpty()) {
            selecting = false
            applySelection(true)
        }
    }

    // Shows the selection on what is already drawn: header, buttons and rows, moving from one state to the other.
    private fun applySelection(animate: Boolean) {
        showHeader(selecting)
        selectCount.text = "${selected.size} selected"
        val chosen = current.filter { it.key in selected }
        selectAllButton.on = current.isNotEmpty() && chosen.size == current.size
        selectAllButton.contentDescription = if (selectAllButton.on) "Deselect all" else "Select all"
        deleteButton.usable(chosen.isNotEmpty())
        hideButton.usable(chosen.any { !it.live })
        shareButton.usable(chosen.any { it.state == Downloads.State.DONE })
        for ((key, ref) in rows) {
            val picked = key in selected
            ref.swipe.swipeOn = !selecting
            ref.badge.check(picked, animate)
            ref.view.isSelected = picked
            if (ref.picked != picked || !animate) {
                ref.picked = picked
                ref.fade?.cancel()
                val goal = if (picked) 255 else 0
                if (animate) {
                    ref.fade = ValueAnimator.ofInt(ref.highlight.alpha, goal).apply {
                        duration = MOVE_MS
                        addUpdateListener { ref.highlight.alpha = it.animatedValue as Int }
                        start()
                    }
                } else {
                    ref.highlight.alpha = goal
                }
            }
            showActions(ref.actions, !selecting, animate)
        }
    }

    // The row's own buttons fade away but keep their room, so the words beside them do not move.
    private fun showActions(actions: View, show: Boolean, animate: Boolean) {
        actions.animate().cancel()
        if (!animate) {
            actions.alpha = if (show) 1f else 0f
            actions.visibility = if (show) View.VISIBLE else View.INVISIBLE
            return
        }
        if (show) actions.visibility = View.VISIBLE
        actions.animate().alpha(if (show) 1f else 0f).setDuration(MOVE_MS)
            .withEndAction { if (!show) actions.visibility = View.INVISIBLE }.start()
    }

    private fun showHeader(selection: Boolean) {
        if (selection == headerSelecting) return
        headerSelecting = selection
        val coming: View = if (selection) selectBar else pageHeader
        val going: View = if (selection) pageHeader else selectBar
        val shift = Ui.dp(this, 10f)
        coming.animate().cancel()
        going.animate().cancel()
        coming.visibility = View.VISIBLE
        coming.alpha = 0f
        coming.translationY = shift
        coming.animate().alpha(1f).translationY(0f).setDuration(MOVE_MS).setInterpolator(DecelerateInterpolator()).start()
        going.animate().alpha(0f).translationY(-shift).setDuration(MOVE_MS).setInterpolator(DecelerateInterpolator())
            .withEndAction { going.visibility = View.GONE }.start()
    }

    private fun shareSelected() {
        val items = current.filter { it.key in selected && it.state == Downloads.State.DONE }
        if (items.isEmpty()) return
        if (!Downloads.shareMany(this, items)) sheet.showInfo("Cannot share", "The files could not be shared. They may be gone.")
    }

    private fun hideSelected() {
        val items = current.filter { it.key in selected && !it.live }
        selecting = false
        selected.clear()
        if (items.isEmpty()) {
            shown = null
            refresh()
        } else {
            hideNow(items)
        }
    }

    private fun askRemoveSelected() {
        val items = current.filter { it.key in selected }
        if (items.isEmpty()) return
        // Only a running download is asked about: cancelling it cannot be undone.
        if (items.none { it.live }) {
            selecting = false
            selected.clear()
            deleteWithUndo(items)
            return
        }
        sheet.show(
            title = "Delete ${items.size} ${if (items.size == 1) "entry" else "entries"}?",
            body = "Saved files are deleted from the phone and running downloads are cancelled. Entries already moved or failed are only removed.",
            confirm = "Delete",
            dangerConfirm = true,
            onDismiss = { settleRows() },
        ) {
            var failedCount = 0
            for (item in items) if (!Downloads.remove(this, item)) failedCount++
            selecting = false
            selected.clear()
            if (failedCount > 0) sheet.showInfo("Not all removed", "$failedCount could not be removed by the system.")
            shown = null
            refresh()
        }
    }

    private fun row(item: Downloads.Item): View {
        val ctx = this
        val failed = item.state == Downloads.State.FAILED
        val moved = item.state == Downloads.State.MOVED
        val highlight = GradientDrawable().apply {
            setColor(Ui.accentA(0x26))
            cornerRadius = Ui.dp(ctx, 14f)
            alpha = 0
        }
        // The fill under the row is opaque, so a swipe's colour does not show through it.
        val base = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(ctx, 14f)
        }
        val badge = Badge(ctx, item.name, moved)
        previews.show(item) { badge.picture = it }
        val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val line = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = LayerDrawable(arrayOf(base, highlight))
            setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8))
            isClickable = true
            setOnClickListener {
                if (selecting) toggle(item) else if (item.state == Downloads.State.DONE) openFile(item)
            }
            setOnLongClickListener {
                if (!selecting) {
                    startSelecting(item)
                } else {
                    if (!selected.add(item.key)) selected.remove(item.key)
                    applySelection(true)
                }
                // Sliding on without lifting gives the rows passed the same state.
                val index = rows.keys.indexOf(item.key)
                dragBase = selected.toSet()
                dragAnchor = index
                dragValue = item.key in selected
                scroll.arm()
                true
            }
            addView(badge, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = item.name
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(if (moved) Ui.MUTED else Ui.INK)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                })
                addView(TextView(ctx).apply {
                    text = meta(item)
                    textSize = 12f
                    setTextColor(if (failed) FAILED_COLOR else Ui.MUTED)
                    maxLines = 2
                    setPadding(0, Ui.dp(ctx, 2), 0, 0)
                })
                if ((item.state == Downloads.State.RUNNING || item.state == Downloads.State.PAUSED) && item.total > 0L) {
                    addView(Bar(ctx, item.bytes.toFloat() / item.total.toFloat()), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 3)).apply {
                        topMargin = Ui.dp(ctx, 6)
                    })
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(ctx, 12)
                marginEnd = Ui.dp(ctx, 2)
            })
            when (item.state) {
                Downloads.State.MOVED -> {
                    if (item.again) actions.addView(icon(Glyph.DOWNLOAD, "Download ${item.name} again") { retry(item) })
                    actions.addView(icon(Glyph.TRASH, "Remove ${item.name} from the list") { askRemove(item) })
                }
                // A saved file is shared or deleted by selecting it, and deleted by a swipe too (354, 380).
                Downloads.State.DONE -> Unit
                Downloads.State.FAILED -> {
                    if ((item.system || item.transfer) && item.url != null) actions.addView(icon(Glyph.RETRY, "Try ${item.name} again") { retry(item) })
                    actions.addView(icon(Glyph.TRASH, "Remove ${item.name}") { askRemove(item) })
                }
                Downloads.State.PAUSED -> {
                    actions.addView(icon(Glyph.PLAY, "Resume ${item.name}") { resume(item) })
                    actions.addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
                }
                Downloads.State.RUNNING -> {
                    if (item.transfer && item.canPause) actions.addView(icon(Glyph.PAUSE, "Pause ${item.name}") { pause(item) })
                    actions.addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
                }
                else -> actions.addView(icon(Glyph.CLOSE, "Cancel ${item.name}") { askRemove(item) })
            }
            addView(actions)
        }
        // Left to right deletes, right to left hides (the file stays). Off while selecting.
        val swipe = SwipeRow(ctx, line, { swipeDelete(item) }, { swipeHide(item) })
        rows[item.key] = RowRef(line, swipe, badge, actions, highlight)
        return swipe
    }

    private fun icon(glyph: Glyph, description: String, onTap: () -> Unit): GlyphButton = GlyphButton(this, glyph).apply {
        contentDescription = description
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(Ui.dp(this@DownloadsActivity, 40), Ui.dp(this@DownloadsActivity, 40))
    }

    private fun meta(item: Downloads.Item): String = when (item.state) {
        Downloads.State.DONE -> listOf(
            Downloads.sizeText(if (item.total > 0L) item.total else item.bytes),
            item.host.ifEmpty { null },
            ago(item.whenMs),
        ).filterNotNull().joinToString(" · ")
        Downloads.State.RUNNING -> when {
            item.bytes <= 0L -> "Starting"
            item.total > 0L -> "Downloading · ${Downloads.sizeText(item.bytes)} of ${Downloads.sizeText(item.total)}" + if (item.transfer && !item.canPause) " · cannot be paused" else ""
            else -> "Downloading · ${Downloads.sizeText(item.bytes)}" + if (item.transfer) " · cannot be paused" else ""
        }
        Downloads.State.PAUSED -> listOfNotNull(
            if (item.total > 0L) "Paused · ${Downloads.sizeText(item.bytes)} of ${Downloads.sizeText(item.total)}" else "Paused · ${Downloads.sizeText(item.bytes)}",
            item.note,
        ).joinToString(" · ")
        Downloads.State.MOVED -> listOfNotNull(item.note, item.host.ifEmpty { null }, ago(item.whenMs)).joinToString(" · ")
        else -> item.note ?: ""
    }

    private fun ago(whenMs: Long): String {
        val minutes = (System.currentTimeMillis() - whenMs) / 60000L
        return when {
            minutes < 1L -> "just now"
            minutes < 60L -> "$minutes min ago"
            minutes < 120L -> "1 hour ago"
            minutes < 1440L -> "${minutes / 60L} hours ago"
            minutes < 2880L -> "yesterday"
            else -> "${minutes / 1440L} days ago"
        }
    }

    private fun openFile(item: Downloads.Item) {
        if (!Downloads.open(this, item)) sheet.showInfo("Cannot open", "No app on this phone could open ${item.name}, or the file is gone.")
    }

    private fun askRemove(item: Downloads.Item) {
        if (!item.live) {
            deleteWithUndo(listOf(item))
            return
        }
        sheet.show(
            title = "Cancel download?",
            onDismiss = { settleRows() },
            body = "${item.name} stops, and what was saved of it is removed.",
            confirm = "Cancel download",
            cancelLabel = "Keep",
            dangerConfirm = true,
        ) {
            if (!Downloads.remove(this, item)) sheet.showInfo("Not removed", "The system did not remove ${item.name}.")
            refresh()
        }
    }

    private fun pause(item: Downloads.Item) {
        Downloads.pause(this, item)
        shown = null
        handler.postDelayed({ refresh() }, 400L)
    }

    // A transfer read back after Ardour was closed has no cookie: the one the main profile holds now is given.
    private fun resume(item: Downloads.Item) {
        val access = EngineAdapter.retryAccess(this, item.url ?: "")
        if (!Downloads.resume(this, item, access.first, access.second)) sheet.showInfo("Not resumed", "${item.name} could not be carried on.")
        shown = null
        refresh()
    }

    private fun retry(item: Downloads.Item) {
        val access = EngineAdapter.retryAccess(this, item.url ?: "")
        if (!Downloads.retry(this, item, access.first, access.second)) sheet.showInfo("Not started", "${item.name} could not be started again.")
        refresh()
    }

    private enum class Sort(val label: String) { NEWEST("Newest"), OLDEST("Oldest"), LARGEST("Largest"), NAME("Name") }

    private companion object {
        val FAILED_COLOR = 0xFFE5736D.toInt()
        const val MOVE_MS = 200L
        const val UNDO_MS = 5000L
    }
}

// The swipe colours: delete red, hide neon blue (the owner's choice, session 97).
internal val DELETE_RED = 0xFFE5484D.toInt()
private val HIDE_BLUE = 0xFF00A3FF.toInt()

internal enum class Glyph { SHARE, TRASH, CLOSE, RETRY, DOWNLOAD, HIDE, SELECT_ALL, PAUSE, PLAY, TIME_OFF }

// A small drawn icon button: 40 dp tap target, a 20 dp glyph in the muted ink (retry and download again in the accent).
internal class GlyphButton(context: Context, private val glyph: Glyph) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    // Filled with the accent while what it does is already done (select all with everything selected).
    var on = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    // A colour of its own, for the action bar.
    var tint: Int? = null

    fun usable(value: Boolean) {
        isEnabled = value
        alpha = if (value) 1f else 0.35f
    }

    override fun onDraw(canvas: Canvas) {
        val size = Ui.dp(context, 20f)
        paint.color = tint ?: if (glyph == Glyph.RETRY || glyph == Glyph.DOWNLOAD || glyph == Glyph.PLAY) Ui.EMBER else Ui.MUTED
        if (on) {
            paint.style = Paint.Style.FILL
            paint.color = Ui.accentA(0x33)
            canvas.drawCircle(width / 2f, height / 2f, Ui.dp(context, 18f), paint)
            paint.color = Ui.EMBER
        }
        drawGlyph(canvas, glyph, (width - size) / 2f, (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
    }
}

// Draws one glyph into a square of `size` pixels at (left, top), in the paint's colour.
private fun drawGlyph(canvas: Canvas, glyph: Glyph, left: Float, top: Float, size: Float, stroke: Float, paint: Paint, path: Path, box: RectF) {
    fun x(f: Float) = left + f * size
    fun y(f: Float) = top + f * size
    paint.strokeWidth = stroke
    paint.style = Paint.Style.STROKE
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    when (glyph) {
        Glyph.CLOSE -> {
            canvas.drawLine(x(0.2f), y(0.2f), x(0.8f), y(0.8f), paint)
            canvas.drawLine(x(0.8f), y(0.2f), x(0.2f), y(0.8f), paint)
        }
        Glyph.TRASH -> {
            canvas.drawLine(x(0.12f), y(0.28f), x(0.88f), y(0.28f), paint)
            path.reset()
            path.moveTo(x(0.38f), y(0.28f)); path.lineTo(x(0.38f), y(0.12f)); path.lineTo(x(0.62f), y(0.12f)); path.lineTo(x(0.62f), y(0.28f))
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(x(0.22f), y(0.28f)); path.lineTo(x(0.27f), y(0.9f)); path.lineTo(x(0.73f), y(0.9f)); path.lineTo(x(0.78f), y(0.28f))
            canvas.drawPath(path, paint)
        }
        Glyph.SHARE -> {
            // An arrow rising out of an open tray.
            path.reset()
            path.moveTo(x(0.32f), y(0.4f)); path.lineTo(x(0.27f), y(0.4f)); path.quadTo(x(0.16f), y(0.4f), x(0.16f), y(0.51f))
            path.lineTo(x(0.16f), y(0.8f)); path.quadTo(x(0.16f), y(0.92f), x(0.28f), y(0.92f))
            path.lineTo(x(0.72f), y(0.92f)); path.quadTo(x(0.84f), y(0.92f), x(0.84f), y(0.8f))
            path.lineTo(x(0.84f), y(0.51f)); path.quadTo(x(0.84f), y(0.4f), x(0.73f), y(0.4f)); path.lineTo(x(0.68f), y(0.4f))
            canvas.drawPath(path, paint)
            canvas.drawLine(x(0.5f), y(0.64f), x(0.5f), y(0.08f), paint)
            path.reset()
            path.moveTo(x(0.31f), y(0.26f)); path.lineTo(x(0.5f), y(0.07f)); path.lineTo(x(0.69f), y(0.26f))
            canvas.drawPath(path, paint)
        }
        Glyph.RETRY -> {
            box.set(x(0.15f), y(0.15f), x(0.85f), y(0.85f))
            canvas.drawArc(box, -45f, 270f, false, paint)
            // Arrow head at the arc's end (225 degrees, running clockwise).
            val centreX = box.centerX(); val centreY = box.centerY(); val radius = box.width() / 2f
            val a = Math.toRadians(225.0)
            val ex = centreX + radius * cos(a).toFloat(); val ey = centreY + radius * sin(a).toFloat()
            val dx = -sin(a).toFloat(); val dy = cos(a).toFloat()
            val px = -dy; val py = dx
            val s = size * 0.2f
            path.reset()
            path.moveTo(ex + dx * s, ey + dy * s)
            path.lineTo(ex + px * s, ey + py * s)
            path.lineTo(ex - px * s, ey - py * s)
            path.close()
            paint.style = Paint.Style.FILL
            canvas.drawPath(path, paint)
        }
        Glyph.DOWNLOAD -> {
            canvas.drawLine(x(0.5f), y(0.1f), x(0.5f), y(0.6f), paint)
            path.reset()
            path.moveTo(x(0.28f), y(0.4f)); path.lineTo(x(0.5f), y(0.62f)); path.lineTo(x(0.72f), y(0.4f))
            canvas.drawPath(path, paint)
            path.reset()
            path.moveTo(x(0.14f), y(0.72f)); path.lineTo(x(0.14f), y(0.9f)); path.lineTo(x(0.86f), y(0.9f)); path.lineTo(x(0.86f), y(0.72f))
            canvas.drawPath(path, paint)
        }
        Glyph.HIDE -> {
            // A closed eye: the lid and three lashes.
            path.reset()
            path.moveTo(x(0.08f), y(0.38f)); path.quadTo(x(0.5f), y(0.84f), x(0.92f), y(0.38f))
            canvas.drawPath(path, paint)
            canvas.drawLine(x(0.5f), y(0.61f), x(0.5f), y(0.8f), paint)
            canvas.drawLine(x(0.27f), y(0.54f), x(0.16f), y(0.7f), paint)
            canvas.drawLine(x(0.73f), y(0.54f), x(0.84f), y(0.7f), paint)
        }
        Glyph.TIME_OFF -> {
            // A clock struck through.
            canvas.drawCircle(x(0.5f), y(0.5f), size * 0.38f, paint)
            path.reset()
            path.moveTo(x(0.5f), y(0.28f)); path.lineTo(x(0.5f), y(0.5f)); path.lineTo(x(0.65f), y(0.6f))
            canvas.drawPath(path, paint)
            canvas.drawLine(x(0.08f), y(0.08f), x(0.92f), y(0.92f), paint)
        }
        Glyph.PAUSE -> {
            canvas.drawLine(x(0.34f), y(0.2f), x(0.34f), y(0.8f), paint)
            canvas.drawLine(x(0.66f), y(0.2f), x(0.66f), y(0.8f), paint)
        }
        Glyph.PLAY -> {
            path.reset()
            path.moveTo(x(0.3f), y(0.16f)); path.lineTo(x(0.82f), y(0.5f)); path.lineTo(x(0.3f), y(0.84f)); path.close()
            canvas.drawPath(path, paint)
        }
        Glyph.SELECT_ALL -> {
            box.set(x(0.1f), y(0.1f), x(0.9f), y(0.9f))
            canvas.drawRoundRect(box, size * 0.14f, size * 0.14f, paint)
            path.reset()
            path.moveTo(x(0.28f), y(0.52f)); path.lineTo(x(0.44f), y(0.68f)); path.lineTo(x(0.72f), y(0.34f))
            canvas.drawPath(path, paint)
        }
    }
}

// A thin bar with rounded ends, split in shares that touch; drawn slim, tapped on its full height.
private class Strip(context: Context, private val shares: List<Pair<Float, Int>>, private val onPick: (Int) -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val thick = Ui.dp(context, 6f)
        box.set(0f, (height - thick) / 2f, width.toFloat(), (height + thick) / 2f)
        path.reset()
        path.addRoundRect(box, thick / 2f, thick / 2f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        val whole = shares.sumOf { it.first.toDouble() }.toFloat()
        var from = 0f
        for ((share, color) in shares) {
            val to = from + width * share / whole
            paint.color = color
            canvas.drawRect(from, box.top, to, box.bottom, paint)
            from = to
        }
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val whole = shares.sumOf { it.first.toDouble() }.toFloat()
            var to = 0f
            for ((index, share) in shares.withIndex()) {
                to += width * share.first / whole
                if (event.x <= to) {
                    onPick(index)
                    break
                }
            }
        }
        return true
    }
}

// A rounded button's border in a run of colours, over an optional fill.
private class Rim(colors: IntArray, private val line: Float, private val radius: Float, private val under: Int) : Drawable() {
    // A run needs two colours; one type gives the same one twice.
    private val run = if (colors.size > 1) colors else IntArray(2) { colors.firstOrNull() ?: Ui.LINE }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    private var wash: Shader? = null

    override fun onBoundsChange(bounds: Rect) {
        box.set(bounds)
        box.inset(line / 2f, line / 2f)
        wash = LinearGradient(box.left, 0f, box.right, 0f, run, null, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = under
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line
        paint.color = 0xFF000000.toInt()
        paint.shader = wash
        canvas.drawRoundRect(box, radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Unused since API 29; the class must still give it.")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

// Children side by side, going on to a new line when one does not fit.
private class Flow(context: Context, private val gap: Int) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(wide, place(wide, false))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        place(r - l, true)
    }

    // Walks the children once, returning the height they need; with `put` it also places them.
    private fun place(wide: Int, put: Boolean): Int {
        var x = 0
        var y = 0
        var tall = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + child.measuredWidth > wide) {
                x = 0
                y += tall + gap
                tall = 0
            }
            if (put) child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + gap
            tall = maxOf(tall, child.measuredHeight)
        }
        return y + tall
    }
}

// The file type in a small rounded tile, in the accent; it turns into a tick in a filled circle when selected; faded when moved.
private class Badge(context: Context, name: String, private val faded: Boolean) : View(context) {
    private val tile = FileTile(context, name)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var checked = false
    private var progress = 0f // 0 the tile, 1 the tick
    private var turn: ValueAnimator? = null
    var picture: Bitmap? = null // the file's own preview, once made (DECISIONS.md 390)
        set(value) {
            field = value
            invalidate()
        }

    fun check(value: Boolean, animate: Boolean) {
        if (value == checked && animate) return
        checked = value
        turn?.cancel()
        val goal = if (value) 1f else 0f
        if (!animate) {
            progress = goal
            invalidate()
            return
        }
        turn = ValueAnimator.ofFloat(progress, goal).apply {
            duration = 220L
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        if (progress < 1f) {
            // A file that has moved away is drawn faint.
            val alpha = ((if (faded) 110 else 255) * (1f - progress)).toInt()
            val layer = canvas.saveLayerAlpha(0f, 0f, w, height.toFloat(), alpha)
            val own = picture
            if (own == null) tile.paintTile(canvas, w, height.toFloat()) else tile.paintPicture(canvas, w, height.toFloat(), own)
            canvas.restoreToCount(layer)
        }
        if (progress <= 0f) return
        canvas.save()
        canvas.scale(progress, progress, w / 2f, height / 2f)
        fill.style = Paint.Style.FILL
        fill.color = Ui.EMBER
        // The disc is smaller than the tile, so the tick sits lightly in the row.
        canvas.drawCircle(w / 2f, height / 2f, w * 0.3f, fill)
        fill.color = Ui.ON_ACCENT
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = Ui.dp(context, 2f)
        fill.strokeCap = Paint.Cap.ROUND
        fill.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(w * 0.38f, w * 0.51f); path.lineTo(w * 0.46f, w * 0.59f); path.lineTo(w * 0.62f, w * 0.42f)
        canvas.drawPath(path, fill)
        canvas.restore()
    }
}

// The list's scroller, which also reads a sliding selection: a finger that stays down after a long press, or one that slides
// up or down from the file tiles while selecting. Anywhere else the list scrolls as usual. Near the top or bottom it scrolls
// along under the finger.
private class DragScroll(context: Context) : ScrollView(context) {
    var selecting: () -> Boolean = { false }
    var indexAt: (Float, Boolean) -> Int? = { _, _ -> null }
    var onBegin: (Int) -> Unit = {}
    var onMove: (Int) -> Unit = {}
    var onEnd: () -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var armed = false
    private var dragging = false
    private var onTile = false

    val busy: Boolean get() = armed || dragging

    fun arm() {
        armed = true
    }

    private val creep = object : Runnable {
        override fun run() {
            if (!dragging) return
            val place = IntArray(2)
            getLocationOnScreen(place)
            val edge = Ui.dp(context, 90f)
            val step = Ui.dp(context, 7)
            val by = if (lastY < place[1] + edge) -step else if (lastY > place[1] + height - edge) step else 0
            if (by != 0 && canScrollVertically(by)) {
                scrollBy(0, by)
                indexAt(lastY, true)?.let(onMove)
            }
            postOnAnimation(this)
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finish()
                downX = e.rawX
                downY = e.rawY
                onTile = selecting() && e.x < Ui.dp(context, 84f) && indexAt(e.rawY, false) != null
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.rawX - downX)
                val dy = abs(e.rawY - downY)
                if (armed && (dy > slop || dx > slop)) {
                    start(e.rawY)
                    return true
                }
                if (onTile && dy > slop && dy > dx) {
                    indexAt(downY, false)?.let(onBegin)
                    start(e.rawY)
                    return true
                }
                if (armed || (onTile && dx <= dy)) return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
        }
        return super.onInterceptTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                lastY = e.rawY
                indexAt(lastY, true)?.let(onMove)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
        }
        return true
    }

    private fun start(y: Float) {
        dragging = true
        lastY = y
        indexAt(y, true)?.let(onMove)
        removeCallbacks(creep)
        postOnAnimation(creep)
    }

    private fun finish() {
        val was = busy
        armed = false
        dragging = false
        removeCallbacks(creep)
        if (was) onEnd()
    }
}

// The progress line of a running download.
private class Bar(context: Context, private val fraction: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = Ui.LINE
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        paint.color = Ui.EMBER
        canvas.drawRoundRect(0f, 0f, width * fraction.coerceIn(0.02f, 1f), height.toFloat(), radius, radius, paint)
    }
}

// A row that slides with the finger: right deletes (red, a trash can), left hides (the accent, a crossed eye). Past a third of the
// width the action runs; before that the row springs back. Taps and long presses reach the row; only a mostly horizontal drag is taken.
internal class SwipeRow(
    context: Context,
    private val content: View,
    private val onDelete: () -> Unit,
    private val onHide: (() -> Unit)?, // null: the row only slides to the right (Bookmarks, DECISIONS.md 359)
) : FrameLayout(context) {
    var swipeOn = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    // The same corner as the selected row's fill; it sits evenly inside the card's own rounded corner.
    private val corner = Ui.dp(context, 14f)

    init {
        setWillNotDraw(false)
        // The colours and the sliding row are cut to the row's rounded shape.
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, corner)
        }
        clipToOutline = true
        addView(content, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val dx = content.translationX
        if (dx != 0f) {
            val size = Ui.dp(context, 22f)
            paint.style = Paint.Style.FILL
            if (dx > 0f) {
                paint.color = DELETE_RED
                canvas.drawRect(0f, 0f, dx + corner, height.toFloat(), paint)
                paint.color = 0xFFFFFFFF.toInt()
                drawGlyph(canvas, Glyph.TRASH, Ui.dp(context, 16f), (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
            } else {
                paint.color = HIDE_BLUE
                canvas.drawRect(width + dx - corner, 0f, width.toFloat(), height.toFloat(), paint)
                paint.color = 0xFFFFFFFF.toInt()
                drawGlyph(canvas, Glyph.HIDE, width - Ui.dp(context, 16f) - size, (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
            }
        }
        super.dispatchDraw(canvas)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!swipeOn) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f && (dx > 0f || onHide != null)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                content.translationX = (e.x - downX).coerceIn(if (onHide != null) -width.toFloat() else 0f, width.toFloat())
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = e.x - downX
                dragging = false
                val limit = width / 3f
                if (e.actionMasked == MotionEvent.ACTION_UP && dx > limit) fling(width.toFloat(), onDelete)
                else if (e.actionMasked == MotionEvent.ACTION_UP && dx < -limit && onHide != null) fling(-width.toFloat(), onHide)
                else fling(0f, null)
            }
        }
        return true
    }

    fun settle() {
        if (content.translationX != 0f) fling(0f, null)
    }

    private fun fling(target: Float, then: (() -> Unit)?) {
        content.animate().translationX(target).setDuration(160L).setUpdateListener { invalidate() }.withEndAction {
            if (then != null) then()
        }.start()
    }
}

// What has just left the list, with the time left to bring it back: a ring round the action's picture runs down, and Undo
// takes it back (DECISIONS.md 358).
internal class UndoBar(context: Context, private val onUndo: () -> Unit) : LinearLayout(context) {
    private val ring = CountRing(context)
    private val words = TextView(context).apply {
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Ui.INK)
        setSingleLine(true)
    }
    private val name = TextView(context).apply {
        textSize = 12f
        setTextColor(Ui.MUTED)
        setSingleLine(true)
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
    }
    private val button = TextView(context).apply {
        text = "Undo"
        textSize = 15f
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(Ui.dp(context, 20), Ui.dp(context, 11), Ui.dp(context, 20), Ui.dp(context, 11))
        isClickable = true
        isFocusable = true
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        isClickable = true
        elevation = Ui.dp(context, 12f)
        setPadding(Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12))
        addView(ring, LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44)))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(words)
            addView(name)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(context, 14)
            marginEnd = Ui.dp(context, 12)
        })
        addView(button)
        Ui.springPress(button)
        button.setOnClickListener { onUndo() }
    }

    fun show(glyph: Glyph, color: Int, what: String, file: String?, millis: Long) {
        val soft = (color and 0x00FFFFFF) or (0x2E shl 24)
        background = GradientDrawable().apply {
            setColor(Ui.CARD)
            cornerRadius = Ui.dp(context, 24f)
            setStroke(Ui.dp(context, 1), (color and 0x00FFFFFF) or (0x66 shl 24))
        }
        outlineSpotShadowColor = color
        words.text = what
        name.text = file.orEmpty()
        name.visibility = if (file == null) View.GONE else View.VISIBLE
        button.setTextColor(color)
        button.background = GradientDrawable().apply {
            setColor(soft)
            cornerRadius = Ui.dp(context, 22f)
        }
        ring.start(glyph, color, millis)
        val arriving = visibility != View.VISIBLE
        animate().cancel()
        visibility = View.VISIBLE
        if (arriving) {
            alpha = 0f
            translationY = Ui.dp(context, 72f)
        }
        animate().alpha(1f).translationY(0f).setDuration(460L).setInterpolator(SpringInterpolator()).start()
    }

    fun dismiss() {
        if (visibility != View.VISIBLE) return
        animate().cancel()
        animate().alpha(0f).translationY(Ui.dp(context, 48f)).setDuration(200L)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { visibility = View.GONE }.start()
    }
}

private class CountRing(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private val round = RectF()
    private var glyph = Glyph.TRASH
    private var color = 0
    private var rest = 1f
    private var ticking: ValueAnimator? = null

    fun start(what: Glyph, tint: Int, millis: Long) {
        glyph = what
        color = tint
        ticking?.cancel()
        ticking = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = millis
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                rest = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = Ui.dp(context, 2.5f)
        round.set(stroke, stroke, width - stroke, height - stroke)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = (color and 0x00FFFFFF) or (0x33 shl 24)
        canvas.drawOval(round, paint)
        paint.color = color
        canvas.drawArc(round, -90f, 360f * rest, false, paint)
        val size = Ui.dp(context, 19f)
        drawGlyph(canvas, glyph, (width - size) / 2f, (height - size) / 2f, size, Ui.dp(context, 1.8f), paint, path, box)
    }
}
