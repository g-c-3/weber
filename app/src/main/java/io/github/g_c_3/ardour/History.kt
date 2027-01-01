package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

// The pages visited in normal tabs (DECISIONS.md 362): address, name and time in one file in the app's private storage. It never
// leaves the phone. Shield tabs, Stealth tabs and app windows are never recorded.
object History {
    // `by` holds, for each tab that visited, its last time (DECISIONS.md 384); "" stands for a visit whose tab is not known.
    // `time` says how much of the time is kept and `siteOnly` that only the site's front address is (DECISIONS.md 386).
    data class Visit(val url: String, val name: String, val whenMs: Long, val by: Map<String, Long> = emptyMap(), val time: Int = TIMED, val siteOnly: Boolean = false)

    const val TIMED = 0
    const val DATE = 1 // the day only: the time is its midnight
    const val NONE = 2 // no date: the time is 0, and the line's place in the list is all that is left

    const val MAX = 5000
    private const val MARKS = 50
    private const val FILE = "history.json"
    private const val DAY_MS = 86_400_000L
    private const val REWRITE_MS = 10_000L
    private var visits: MutableList<Visit>? = null // oldest first
    private var unreadable = false // nothing is written over a file that could not be read
    private var fresh: String? = null // the address the last visit added to the list, not one it moved
    private var freshAt = 0L
    private val writer = Executors.newSingleThreadExecutor()
    private val fileLock = Any()

    @Volatile
    private var serial = 0

    // How long a visit is kept; 0 is Off.
    fun days(context: Context): Int = Prefs.getString(context, Prefs.HISTORY_KEEP, "90").toIntOrNull() ?: 90

    fun recording(context: Context): Boolean = !Prefs.get(context, Prefs.HISTORY_PAUSED) && days(context) > 0

    // What new visits keep (DECISIONS.md 386).
    private fun savesSite(context: Context): Boolean = Prefs.getString(context, Prefs.HISTORY_SAVES, "full") == "site"

    private fun timeMode(context: Context): Int = Prefs.getString(context, Prefs.HISTORY_TIMES, "0").toIntOrNull() ?: TIMED

    // The address as the list keeps it.
    private fun stored(context: Context, url: String): String =
        if (savesSite(context)) Uri.parse(url).run { "$scheme://$encodedAuthority/" } else url

    private fun kept(mode: Int, now: Long): Long = when (mode) {
        DATE -> dayStart(now)
        NONE -> 0L
        else -> now
    }

    // A web address without any user name or password in it, else null.
    fun clean(url: String?): String? {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return null
        val authority = Uri.parse(url).encodedAuthority ?: return null
        return if (authority.contains('@')) url.replaceFirst(authority, authority.substringAfterLast('@')) else url
    }

    fun site(url: String): String = Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.")

    fun dayStart(whenMs: Long): Long = java.util.Calendar.getInstance().run {
        timeInMillis = whenMs
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
        timeInMillis
    }

    @Synchronized
    private fun ready(context: Context): MutableList<Visit> {
        visits?.let { return it }
        val list = ArrayList<Visit>()
        unreadable = false
        try {
            val file = File(context.filesDir, FILE)
            if (file.exists()) {
                val a = JSONArray(file.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val by = LinkedHashMap<String, Long>()
                    o.optJSONObject("b")?.let { marks -> for (tab in marks.keys()) by[tab] = marks.getLong(tab) }
                    list.add(Visit(o.getString("u"), o.optString("n"), o.getLong("t"), by, o.optInt("d", TIMED), o.optBoolean("s")))
                }
            }
        } catch (e: Exception) {
            Trace.log("ACTION", "history unreadable ${e.javaClass.simpleName}")
            unreadable = true
            list.clear()
            return list
        }
        visits = list
        if (onePerPage(list)) save(context)
        return list
    }

    // A page has one dated line, at its last dated visit, and may have one more with no date (DECISIONS.md 385, 388).
    private fun onePerPage(list: MutableList<Visit>): Boolean {
        val pages = LinkedHashMap<Pair<String, Boolean>, Visit>()
        for (line in list.sortedBy { it.whenMs }) {
            val key = line.url to (line.time == NONE)
            val old = pages.remove(key)
            pages[key] = if (old == null) line else {
                val marks = LinkedHashMap(marksOf(old))
                for ((tab, at) in marksOf(line)) marks[tab] = maxOf(at, marks[tab] ?: at)
                line.copy(name = line.name.ifEmpty { old.name }, by = marks)
            }
        }
        if (pages.size == list.size) return false
        list.clear()
        list.addAll(pages.values)
        return true
    }

    private fun marksOf(line: Visit): Map<String, Long> = line.by.ifEmpty { mapOf("" to line.whenMs) }

    private fun write(context: Context, list: List<Visit>, number: Int) {
        synchronized(fileLock) {
            if (number != serial) return // a newer list is on its way
            try {
                val a = JSONArray()
                for (v in list) {
                    val o = JSONObject().put("u", v.url).put("n", v.name).put("t", v.whenMs)
                    if (v.time != TIMED) o.put("d", v.time)
                    if (v.siteOnly) o.put("s", true)
                    if (v.by.isNotEmpty()) o.put("b", JSONObject().also { marks -> for ((tab, at) in v.by) marks.put(tab, at) })
                    a.put(o)
                }
                val target = File(context.filesDir, FILE)
                val temp = File(context.filesDir, "$FILE.tmp")
                temp.writeText(a.toString())
                if (!temp.renameTo(target)) {
                    target.writeText(a.toString())
                    temp.delete()
                }
            } catch (e: Exception) {
                Trace.log("ACTION", "history save failed ${e.javaClass.simpleName}")
            }
        }
    }

    // `now` writes before returning, for a deletion that must not be lost when the app closes.
    private fun save(context: Context, now: Boolean = false) {
        if (unreadable) return
        val app = context.applicationContext
        val copy = ArrayList(visits ?: return)
        val number = ++serial
        if (now) write(app, copy, number) else writer.execute { write(app, copy, number) }
    }

    // Drops what is older than the keep time. A line with no date goes with the next dated line saved after it. True when
    // something went.
    private fun expire(context: Context, list: MutableList<Visit>): Boolean {
        val days = days(context)
        if (days <= 0) return false
        val limit = System.currentTimeMillis() - days * DAY_MS
        var later: Long? = null
        var gone = false
        for (i in list.indices.reversed()) {
            val line = list[i]
            if (line.time != NONE) later = if (line.time == DATE) line.whenMs + DAY_MS - 1 else line.whenMs
            if (later != null && later < limit) {
                list.removeAt(i)
                gone = true
            }
        }
        return gone
    }

    private fun sweep(context: Context) = HistoryIcons.sweep(context, ready(context).mapTo(HashSet()) { site(it.url) })

    class Match(val url: String, val name: String, val bookmark: Boolean)

    private const val MATCHES = 3

    // Pages for what is typed in an address field (DECISIONS.md 365): bookmarks first, then history, sites that start with it
    // ahead. Read on the phone only; nothing from a Stealth tab's address field.
    fun matches(context: Context, typed: String): List<Match> {
        val words = typed.trim()
        if (words.isEmpty() || EngineAdapter.activeTab()?.stealth == true) return emptyList()
        val fits = { url: String, name: String -> url.substringAfter("://").contains(words, true) || name.contains(words, true) }
        val saved = Bookmarks.all(context).filter { fits(it.url, it.name) }.map { Match(it.url, it.name, true) }
        val seen = all(context).asSequence().filter { fits(it.url, it.name) }.map { Match(it.url, it.name, false) }.take(50)
        return (saved.asSequence() + seen).distinctBy { it.url }.sortedBy { if (site(it.url).startsWith(words, true)) 0 else 1 }.take(MATCHES).toList()
    }

    // Newest first.
    @Synchronized
    fun all(context: Context): List<Visit> {
        val list = ready(context)
        if (expire(context, list)) {
            save(context)
            sweep(context)
        }
        return list.asReversed().toList()
    }

    @Synchronized
    fun add(context: Context, address: String, tab: String) {
        if (!recording(context)) return
        val url = stored(context, clean(address) ?: return)
        val list = ready(context)
        if (unreadable) return
        val now = System.currentTimeMillis()
        val mode = timeMode(context)
        val stamp = kept(mode, now)
        // A search page that adds to or trims its own address just after loading is one visit: the later address replaces it.
        // Another tab's line is never taken for this one's rewrite.
        val last = list.lastOrNull()?.takeIf { now - freshAt < REWRITE_MS && rewritten(it.url, url) && it.url == fresh && it.by.keys.all { key -> key == tab } }
        if (last != null) list.removeAt(list.lastIndex)
        // Only a line of the same kind is replaced: a visit with no date leaves the dated line alone (DECISIONS.md 388).
        val same = { line: Visit -> line.url == url && (line.time == NONE) == (mode == NONE) }
        val old = list.indexOfLast(same)
        // Under Site only, no title is copied over from the other line.
        val from = list.lastOrNull(same) ?: if (savesSite(context)) null else list.lastOrNull { it.url == url }
        val name = from?.name ?: last?.name.orEmpty()
        val marks = LinkedHashMap<String, Long>()
        if (old >= 0) {
            val line = list.removeAt(old)
            // A line from before tabs were noted keeps its time as an unknown tab's.
            if (line.by.isEmpty()) marks[""] = line.whenMs else marks.putAll(line.by)
        }
        // A page saved again without its time or date keeps no earlier one, of any tab.
        if (mode != TIMED) for (key in marks.keys.toList()) marks[key] = stamp
        marks[tab] = stamp
        if (marks.size > MARKS) {
            // The oldest tab's mark turns unknown, so that the line is never lost to another tab's Shield Mode.
            val first = marks.keys.first { it.isNotEmpty() && it != tab }
            val at = marks.remove(first) ?: stamp
            marks[""] = maxOf(at, marks[""] ?: at)
        }
        fresh = if (old < 0) url else null
        freshAt = now
        list.add(Visit(url, name, stamp, marks, mode, savesSite(context)))
        val expired = expire(context, list)
        while (list.size > MAX) list.removeAt(0)
        save(context)
        if (expired) sweep(context)
    }

    // Same page, and every part of one address's query is in the other's.
    private fun rewritten(before: String, after: String): Boolean {
        if (before == after) return false
        val a = before.substringBefore('#')
        val b = after.substringBefore('#')
        if (a.substringBefore('?') != b.substringBefore('?')) return false
        val parts = { address: String -> address.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.toSet() }
        val x = parts(a)
        val y = parts(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x))
    }

    // The page's title, once it is known; it never adds a line.
    @Synchronized
    fun rename(context: Context, address: String, name: String) {
        if (!recording(context) || savesSite(context)) return
        val url = clean(address) ?: return
        val words = name.trim().take(200)
        if (words.isEmpty()) return
        val list = ready(context)
        val i = list.indexOfLast { it.url == url }
        if (i < 0 || list[i].name == words) return
        list[i] = list[i].copy(name = words)
        save(context)
    }

    // A page that only showed an error is not a visit.
    @Synchronized
    fun undoFresh(context: Context, address: String) {
        val url = stored(context, clean(address) ?: return)
        if (url != fresh) return
        fresh = null
        val list = ready(context)
        val i = list.indexOfLast { it.url == url }
        if (i >= 0) {
            list.removeAt(i)
            save(context)
        }
    }

    @Synchronized
    fun hasSite(context: Context, host: String): Boolean = ready(context).any { site(it.url) == host }

    // Takes one tab's visits out (DECISIONS.md 384). A line another tab also visited stays, with that tab's time.
    @Synchronized
    fun forget(context: Context, tab: String) {
        val list = ready(context)
        if (unreadable) return
        var changed = false
        val moved = ArrayList<Visit>()
        val lines = list.listIterator()
        while (lines.hasNext()) {
            val line = lines.next()
            if (tab !in line.by) continue
            changed = true
            val rest = line.by - tab
            if (rest.isEmpty()) {
                lines.remove()
                continue
            }
            val top = rest.values.maxOf { it }
            when {
                line.time == NONE || top == line.whenMs -> lines.set(line.copy(by = rest))
                top == 0L -> lines.set(line.copy(whenMs = 0L, by = rest, time = NONE))
                else -> {
                    lines.remove()
                    moved.add(line.copy(whenMs = top, by = rest, time = if (top == dayStart(top)) DATE else TIMED))
                }
            }
        }
        if (!changed) return
        // A line that went back to an earlier time goes back to its place; lines with no date stay where they are.
        for (line in moved.sortedBy { it.whenMs }) list.add(list.indexOfLast { it.time != NONE && it.whenMs <= line.whenMs } + 1, line)
        fresh = null
        save(context, true)
        sweep(context)
    }

    // Takes the time, or the date and time, off the picked lines (DECISIONS.md 389): each keeps its place, and every tab's mark
    // loses the same, so that nothing comes back. False when the file could not be read.
    @Synchronized
    fun removeTime(context: Context, picked: List<Visit>, dateToo: Boolean): Boolean {
        val list = ready(context)
        if (unreadable) return false
        val keys = picked.mapTo(HashSet()) { it.url to it.whenMs }
        val undated = HashSet<String>()
        list.replaceAll { line ->
            when {
                line.time == NONE || (line.url to line.whenMs) !in keys -> line
                dateToo -> {
                    undated.add(line.url)
                    line.copy(whenMs = 0L, time = NONE, by = line.by.mapValues { 0L })
                }
                line.time == TIMED -> line.copy(whenMs = dayStart(line.whenMs), time = DATE, by = line.by.mapValues { (_, at) -> if (at == 0L) 0L else dayStart(at) })
                else -> line
            }
        }
        for (url in undated) joinUndated(list, url)
        fresh = null
        save(context, true)
        return true
    }

    // A page has one line with no date (DECISIONS.md 388): the one saved last stays, with every tab's mark.
    private fun joinUndated(list: MutableList<Visit>, url: String) {
        val same = list.indices.filter { list[it].url == url && list[it].time == NONE }
        if (same.size < 2) return
        val marks = LinkedHashMap<String, Long>()
        for (i in same) for (tab in marksOf(list[i]).keys) marks[tab] = 0L
        val name = same.map { list[it].name }.lastOrNull { it.isNotEmpty() }.orEmpty()
        list[same.last()] = list[same.last()].copy(name = name, by = marks)
        for (i in same.dropLast(1).asReversed()) list.removeAt(i)
    }

    @Synchronized
    fun remove(context: Context, gone: List<Visit>) {
        val keys = gone.mapTo(HashSet()) { it.url to it.whenMs }
        RecentlyClosed.forget(gone.mapTo(HashSet()) { it.url })
        if (ready(context).removeAll { (it.url to it.whenMs) in keys }) {
            save(context, true)
            sweep(context)
        }
    }

    // Removes what was visited before `limit`, or everything when it is null. Of the lines with no date, only those named in
    // `undated` go. False when the file could not be read.
    @Synchronized
    fun clear(context: Context, limit: Long? = null, undated: Set<String> = emptySet()): Boolean {
        RecentlyClosed.clear()
        val list = ready(context)
        if (limit == null) {
            // Everything goes, also a file that could not be read.
            list.clear()
            visits = list
            unreadable = false
        } else {
            if (unreadable) return false
            list.removeAll { if (it.time == NONE) it.url in undated else it.whenMs < limit }
            // A cleared time must not come back when a later tab's visit is taken out.
            list.replaceAll { line ->
                if (line.by.values.none { it != 0L && it < limit }) line else line.copy(by = line.by.filterValues { it == 0L || it >= limit })
            }
        }
        fresh = null
        save(context, true)
        sweep(context)
        return true
    }

    // Removes the lines the person ticked: days and groups with no date, or whole sites (DECISIONS.md 387, 388). `days` are the
    // ticked days, whose times must not come back from a line that stays. False when the file could not be read.
    @Synchronized
    fun clearChosen(context: Context, gone: List<Visit>, days: Set<Long>): Boolean {
        RecentlyClosed.clear()
        val list = ready(context)
        if (unreadable) return false
        val keys = gone.mapTo(HashSet()) { it.url to (it.time == NONE) }
        list.removeAll { (it.url to (it.time == NONE)) in keys }
        val cleared = { at: Long -> at != 0L && dayStart(at) in days }
        list.replaceAll { line ->
            if (line.by.values.none(cleared)) line else line.copy(by = line.by.filterValues { !cleared(it) })
        }
        fresh = null
        save(context, true)
        sweep(context)
        return true
    }

    // Applies a shorter keep time at once.
    fun expireNow(context: Context) {
        all(context)
    }
}

// One logo per site in History (DECISIONS.md 362, 364). No network here: the browser screen finds it and hands it over. A site's
// logo goes with its last line in the list. A ".px" file beside it holds the width it was made from, 0 for a letter.
object HistoryIcons {
    private const val DIR = "history_logos"
    private const val OLD_DIR = "history_icons" // could hold another site's logo: removed
    private const val EDGE = 144
    private const val INNER = 96
    private const val MIN_SMALL = 16

    // Set by the History screen while it shows, so a logo that arrives late appears.
    var onChange: (() -> Unit)? = null

    private fun key(host: String): String =
        MessageDigest.getInstance("SHA-256").digest(host.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun file(context: Context, host: String, end: String = ".png") = File(File(context.filesDir, DIR), key(host) + end)

    private fun width(context: Context, host: String): Int = try {
        file(context, host, ".px").readText().toInt()
    } catch (e: Exception) {
        0
    }

    fun wanted(context: Context, host: String): Boolean = !file(context, host).exists()

    // A bookmark's own logo first, then the site's, then the site's letter. `bookmarks` are the bookmarked addresses.
    fun best(context: Context, url: String, bookmarks: Collection<String>): Bitmap {
        val site = History.site(url)
        val own = (listOf(url) + bookmarks.filter { History.site(it) == site }).firstOrNull { BookmarkIcons.isLogo(context, it) }
        return own?.let { BookmarkIcons.load(context, it) }
            ?: logo(context, site)
            ?: BookmarkIcons.load(context, url)
            ?: load(context, site)
            ?: tile(url, null)
    }

    fun load(context: Context, host: String): Bitmap? {
        val f = file(context, host)
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    // The site's picture, not its letter.
    fun logo(context: Context, host: String): Bitmap? = if (width(context, host) > 0) load(context, host) else null

    // The site's letter on a tile, coloured after its small icon when there is one.
    fun tile(url: String, picture: Bitmap?): Bitmap {
        val art = HomeShortcut.art(url, Blocker.site(History.site(url)), picture, false)
        return Bitmap.createScaledBitmap(HomeShortcut.preview(art), EDGE, EDGE, true)
    }

    // A small icon, enlarged in the middle of a plain tile: dark under a pale icon, white under any other.
    private fun enlarged(small: Bitmap): Bitmap {
        var light = 0f
        var seen = 0
        for (x in 0 until small.width) for (y in 0 until small.height) {
            val c = small.getPixel(x, y)
            if (Color.alpha(c) > 128) {
                light += Color.luminance(c)
                seen++
            }
        }
        val pale = seen > 0 && light / seen > 0.8f
        val out = Bitmap.createBitmap(EDGE, EDGE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(if (pale) Color.DKGRAY else Color.WHITE)
        val edge = (EDGE - INNER) / 2
        canvas.drawBitmap(small, null, Rect(edge, edge, edge + INNER, edge + INNER), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun keep(context: Context, url: String, picture: Bitmap?) {
        val host = History.site(url)
        if (!History.hasSite(context, host)) return
        try {
            val usable = picture?.takeIf { it.width >= MIN_SMALL && it.height >= MIN_SMALL }
            val image = if (usable != null && usable.width < HomeShortcut.MIN_ICON) enlarged(usable) else tile(url, usable)
            File(context.filesDir, DIR).mkdirs()
            file(context, host).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            file(context, host, ".px").writeText((usable?.width ?: 0).toString())
            onChange?.invoke()
        } catch (e: Exception) {
            Trace.log("ICON", "history logo not kept ${e.javaClass.simpleName}")
        }
    }

    // Only after the site has been looked up, and only from a letter or a small icon to a larger one.
    fun upgrade(context: Context, url: String, icon: Bitmap) {
        val host = History.site(url)
        if (wanted(context, host)) return
        val now = width(context, host)
        if (now >= HomeShortcut.MIN_ICON || icon.width <= now || icon.width < MIN_SMALL) return
        Trace.log("ICON", "history logo upgraded to ${icon.width}px")
        keep(context, url, icon)
    }

    fun sweep(context: Context, hosts: Set<String>) {
        val keep = hosts.flatMapTo(HashSet()) { listOf(key(it) + ".png", key(it) + ".px") }
        File(context.filesDir, DIR).listFiles()?.forEach { if (it.name !in keep) it.delete() }
        File(context.filesDir, OLD_DIR).deleteRecursively()
    }
}
