package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

// The pages visited in normal tabs (DECISIONS.md 362): address, name and time in one file in the app's private storage. It never
// leaves the phone. Shield tabs, Stealth tabs and app windows are never recorded.
object History {
    class Visit(val url: String, val name: String, val whenMs: Long)

    const val MAX = 5000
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
                    list.add(Visit(o.getString("u"), o.optString("n"), o.getLong("t")))
                }
            }
        } catch (e: Exception) {
            Trace.log("ACTION", "history unreadable ${e.javaClass.simpleName}")
            unreadable = true
            list.clear()
            return list
        }
        visits = list
        return list
    }

    private fun write(context: Context, list: List<Visit>, number: Int) {
        synchronized(fileLock) {
            if (number != serial) return // a newer list is on its way
            try {
                val a = JSONArray()
                for (v in list) a.put(JSONObject().put("u", v.url).put("n", v.name).put("t", v.whenMs))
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
    fun add(context: Context, address: String) {
        if (!recording(context)) return
        val url = clean(address) ?: return
        val list = ready(context)
        if (unreadable) return
        val now = System.currentTimeMillis()
        val today = dayStart(now)
        // A search page that adds to or trims its own address just after loading is one visit: the later address replaces it.
        val last = list.lastOrNull()?.takeIf { now - it.whenMs < REWRITE_MS && rewritten(it.url, url) }
        if (last != null) list.removeAt(list.lastIndex)
        val old = list.indexOfLast { it.url == url && it.whenMs >= today }
        val name = list.lastOrNull { it.url == url }?.name ?: last?.name.orEmpty()
        if (old >= 0) list.removeAt(old)
        fresh = if (old < 0) url else null
        list.add(Visit(url, name, now))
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
        list[i] = Visit(url, words, list[i].whenMs)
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

    @Synchronized
    fun remove(context: Context, visit: Visit) {
        if (ready(context).removeAll { it.url == visit.url && it.whenMs == visit.whenMs }) {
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

// One logo per site in History (DECISIONS.md 362). No network here: the browser screen finds it and hands it over. A site's logo
// goes with its last line in the list.
object HistoryIcons {
    private const val DIR = "history_icons"
    private const val EDGE = 144

    // Set by the History screen while it shows, so a logo that arrives late appears.
    var onChange: (() -> Unit)? = null

    private fun name(host: String): String =
        MessageDigest.getInstance("SHA-256").digest(host.toByteArray()).take(16).joinToString("") { "%02x".format(it) } + ".png"

    private fun file(context: Context, host: String) = File(File(context.filesDir, DIR), name(host))

    fun wanted(context: Context, host: String): Boolean = !file(context, host).exists()

    fun load(context: Context, host: String): Bitmap? {
        val f = file(context, host)
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    // The site's letter on a tile, coloured after its small icon when there is one.
    fun tile(url: String, picture: Bitmap?): Bitmap {
        val art = HomeShortcut.art(url, Blocker.site(History.site(url)), picture, false)
        return Bitmap.createScaledBitmap(HomeShortcut.preview(art), EDGE, EDGE, true)
    }

    fun keep(context: Context, url: String, picture: Bitmap?) {
        val host = History.site(url)
        if (!History.hasSite(context, host)) return
        try {
            val image = tile(url, picture)
            File(context.filesDir, DIR).mkdirs()
            file(context, host).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            onChange?.invoke()
        } catch (e: Exception) {
            Trace.log("ICON", "history logo not kept ${e.javaClass.simpleName}")
        }
    }

    fun sweep(context: Context, hosts: Set<String>) {
        val keep = hosts.mapTo(HashSet()) { name(it) }
        File(context.filesDir, DIR).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }
}
