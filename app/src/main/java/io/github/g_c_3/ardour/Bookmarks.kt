package io.github.g_c_3.ardour

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// The pages the person saved (DECISIONS.md 359): name, address and time in one file in the app's private storage. It never leaves
// the phone, and clearing browsing data does not touch it. A page saved from a Shield or Stealth tab is kept like any other,
// since saving is the person's own action.
object Bookmarks {
    class Mark(val url: String, val name: String, val whenMs: Long)

    const val MAX = 1000
    private const val FILE = "bookmarks.json"
    private var marks: MutableList<Mark>? = null

    // The file could not be read: nothing is written over it until it can be.
    private var unreadable = false

    @Synchronized
    private fun ready(context: Context): MutableList<Mark> {
        marks?.let { return it }
        val list = ArrayList<Mark>()
        unreadable = false
        try {
            val file = File(context.filesDir, FILE)
            if (file.exists()) {
                val a = JSONArray(file.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    list.add(Mark(o.getString("u"), o.getString("n"), o.optLong("t")))
                }
            }
        } catch (e: Exception) {
            Trace.log("ACTION", "bookmarks unreadable ${e.javaClass.simpleName}")
            unreadable = true
            list.clear()
            return list
        }
        marks = list
        return list
    }

    private fun save(context: Context, list: List<Mark>): Boolean {
        return try {
            val a = JSONArray()
            for (m in list) a.put(JSONObject().put("u", m.url).put("n", m.name).put("t", m.whenMs))
            val target = File(context.filesDir, FILE)
            val temp = File(context.filesDir, "$FILE.tmp")
            temp.writeText(a.toString())
            if (!temp.renameTo(target)) {
                target.writeText(a.toString())
                temp.delete()
            }
            true
        } catch (e: Exception) {
            Trace.log("ACTION", "bookmarks save failed ${e.javaClass.simpleName}")
            false
        }
    }

    // Writes the changed list and keeps it only when the write worked.
    private fun change(context: Context, edit: (MutableList<Mark>) -> Unit): Boolean {
        val now = ready(context)
        if (unreadable) return false
        val next = ArrayList(now)
        edit(next)
        if (!save(context, next)) return false
        marks = next
        return true
    }

    // Newest first.
    @Synchronized
    fun all(context: Context): List<Mark> = ready(context).asReversed().toList()

    @Synchronized
    fun has(context: Context, url: String): Boolean = ready(context).any { it.url == url }

    // False when the list is full or could not be written.
    @Synchronized
    fun add(context: Context, url: String, name: String): Boolean {
        if (has(context, url)) return true
        if (ready(context).size >= MAX) return false
        return change(context) { it.add(Mark(url, name, System.currentTimeMillis())) }
    }

    // What came of adding a file's bookmarks: added, already in the list, and left out because the list is full.
    class Added(val added: Int, val here: Int, val over: Int)

    // Adds what is not in the list yet (DECISIONS.md 395). Null when the list could not be written.
    @Synchronized
    fun addAll(context: Context, found: List<Mark>): Added? {
        val now = ready(context)
        if (unreadable) return null
        val have = now.mapTo(HashSet()) { it.url }
        val fresh = found.filter { have.add(it.url) }
        val fit = fresh.take((MAX - now.size).coerceAtLeast(0))
        // Kept oldest first: of two with one date, the one higher in the file stays higher.
        if (fit.isNotEmpty() && !change(context) { list ->
                list.addAll(fit.asReversed())
                list.sortBy { it.whenMs }
            }
        ) return null
        return Added(fit.size, found.size - fresh.size, fresh.size - fit.size)
    }

    @Synchronized
    fun remove(context: Context, url: String): Boolean {
        val done = change(context) { list -> list.removeAll { it.url == url } }
        if (done) BookmarkIcons.drop(context, url)
        return done
    }

    @Synchronized
    fun rename(context: Context, url: String, name: String): Boolean = change(context) { list ->
        val i = list.indexOfFirst { it.url == url }
        if (i >= 0) list[i] = Mark(url, name, list[i].whenMs)
    }
}
