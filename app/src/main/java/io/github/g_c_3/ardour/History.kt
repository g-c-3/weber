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
    class Visit(val url: String, val name: String, val whenMs: Long, val by: Map<String, Long> = emptyMap())

    const val MAX = 5000
    private const val MARKS = 50
    private const val FILE = "history.json"
    private const val DAY_MS = 86_400_000L
    private const val REWRITE_MS = 10_000L
    private var visits: MutableList<Visit>? = null // oldest first
    private var unreadable = false // nothing is written over a file that could not be read
    private var fresh: String? = null // the address the last visit added to the list, not one it moved
    private val writer = Executors.newSingleThreadExecutor()
    private val fileLock = Any()

    @Volatile
    private var serial = 0

    // How long a visit is kept; 0 is Off.
    fun days(context: Context): Int = Prefs.getString(context, Prefs.HISTORY_KEEP, "90").toIntOrNull() ?: 90

    fun recording(context: Context): Boolean = !Prefs.get(context, Prefs.HISTORY_PAUSED) && days(context) > 0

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
                    list.add(Visit(o.getString("u"), o.optString("n"), o.getLong("t"), by))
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

    // A page is listed once, at its last visit (DECISIONS.md 385): older lines for it are folded into that one.
    private fun onePerPage(list: MutableList<Visit>): Boolean {
        val pages = LinkedHashMap<String, Visit>()
        for (line in list.sortedBy { it.whenMs }) {
            val old = pages.remove(line.url)
            pages[line.url] = if (old == null) line else {
                val marks = LinkedHashMap(marksOf(old))
                for ((tab, at) in marksOf(line)) marks[tab] = maxOf(at, marks[tab] ?: at)
                Visit(line.url, line.name.ifEmpty { old.name }, line.whenMs, marks)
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

    // Drops what is older than the keep time. True when something went.
    private fun expire(context: Context, list: MutableList<Visit>): Boolean {
        val days = days(context)
        if (days <= 0) return false
        val limit = System.currentTimeMillis() - days * DAY_MS
        return list.removeAll { it.whenMs < limit }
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
        val url = clean(address) ?: return
        val list = ready(context)
        if (unreadable) return
        val now = System.currentTimeMillis()
        // A search page that adds to or trims its own address just after loading is one visit: the later address replaces it.
        // Another tab's line is never taken for this one's rewrite.
        val last = list.lastOrNull()?.takeIf { now - it.whenMs < REWRITE_MS && rewritten(it.url, url) && it.url == fresh && it.by.keys.all { key -> key == tab } }
        if (last != null) list.removeAt(list.lastIndex)
        val old = list.indexOfLast { it.url == url }
        val name = list.lastOrNull { it.url == url }?.name ?: last?.name.orEmpty()
        val marks = LinkedHashMap<String, Long>()
        if (old >= 0) {
            val line = list.removeAt(old)
            // A line from before tabs were noted keeps its time as an unknown tab's.
            if (line.by.isEmpty()) marks[""] = line.whenMs else marks.putAll(line.by)
        }
        marks[tab] = now
        if (marks.size > MARKS) {
            // The oldest tab's mark turns unknown, so that the line is never lost to another tab's Shield Mode.
            val first = marks.keys.first { it.isNotEmpty() && it != tab }
            val at = marks.remove(first) ?: now
            marks[""] = maxOf(at, marks[""] ?: at)
        }
        fresh = if (old < 0) url else null
        list.add(Visit(url, name, now, marks))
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
        if (!recording(context)) return
        val url = clean(address) ?: return
        val words = name.trim().take(200)
        if (words.isEmpty()) return
        val list = ready(context)
        val i = list.indexOfLast { it.url == url }
        if (i < 0 || list[i].name == words) return
        list[i] = Visit(url, words, list[i].whenMs, list[i].by)
        save(context)
    }

    // A page that only showed an error is not a visit.
    @Synchronized
    fun undoFresh(context: Context, address: String) {
        val url = clean(address) ?: return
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
        val lines = list.listIterator()
        while (lines.hasNext()) {
            val line = lines.next()
            if (tab !in line.by) continue
            changed = true
            val rest = line.by - tab
            if (rest.isEmpty()) lines.remove() else lines.set(Visit(line.url, line.name, rest.values.maxOf { it }, rest))
        }
        if (!changed) return
        list.sortBy { it.whenMs }
        fresh = null
        save(context, true)
        sweep(context)
    }

    @Synchronized
    fun remove(context: Context, gone: List<Visit>) {
        val keys = gone.mapTo(HashSet()) { it.url to it.whenMs }
        if (ready(context).removeAll { (it.url to it.whenMs) in keys }) {
            save(context, true)
            sweep(context)
        }
    }

    // Removes what was visited before `limit`, or everything when it is null. False when the file could not be read.
    @Synchronized
    fun clear(context: Context, limit: Long? = null): Boolean {
        val list = ready(context)
        if (limit == null) {
            // Everything goes, also a file that could not be read.
            list.clear()
            visits = list
            unreadable = false
        } else {
            if (unreadable) return false
            list.removeAll { it.whenMs < limit }
            // A cleared time must not come back when a later tab's visit is taken out.
            list.replaceAll { line ->
                if (line.by.values.none { it < limit }) line else Visit(line.url, line.name, line.whenMs, line.by.filterValues { it >= limit })
            }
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
