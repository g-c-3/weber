package io.github.g_c_3.ardour

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Ardour's private list of files saved from normal tabs, and the rows the owner hid (DECISIONS.md 324). It lives in one file in the
// app's private storage and never leaves the phone. It lets the Downloads screen tell that a finished file has moved or been deleted
// and offer the download again. Shield and Stealth saves are never recorded (only a hidden mark can name them, by number).
object DownloadLog {
    // `key` is "s" plus the system downloader's id, or "m" plus the media store id of a file Ardour wrote itself.
    class Rec(val key: String, val name: String, val size: Long, val mime: String?, val url: String?, val whenMs: Long, val finished: Boolean,
        // The document of a file saved to another folder (DECISIONS.md 372); its `key` is "f" plus a number of Ardour's own.
        val doc: String? = null)

    private const val FILE = "downloads.json"
    private const val MAX = 500
    private var recs: MutableList<Rec>? = null
    private val hidden = LinkedHashSet<String>()

    @Synchronized
    private fun ready(context: Context): MutableList<Rec> {
        recs?.let { return it }
        val list = ArrayList<Rec>()
        try {
            val file = File(context.filesDir, FILE)
            if (file.exists()) {
                val root = JSONObject(file.readText())
                val a = root.optJSONArray("recs") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    list.add(Rec(o.getString("k"), o.getString("n"), o.optLong("s", -1L), o.optString("m").ifEmpty { null }, o.optString("u").ifEmpty { null }, o.optLong("t"), o.optBoolean("f"), o.optString("d").ifEmpty { null }))
                }
                val h = root.optJSONArray("hidden") ?: JSONArray()
                for (i in 0 until h.length()) hidden.add(h.getString(i))
            }
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "log unreadable ${e.javaClass.simpleName}")
            list.clear()
            hidden.clear()
        }
        recs = list
        return list
    }

    private fun save(context: Context) {
        try {
            val a = JSONArray()
            for (r in recs ?: return) {
                a.put(JSONObject().put("k", r.key).put("n", r.name).put("s", r.size).put("m", r.mime ?: "").put("u", r.url ?: "").put("t", r.whenMs).put("f", r.finished).put("d", r.doc ?: ""))
            }
            val text = JSONObject().put("recs", a).put("hidden", JSONArray(hidden.toList())).toString()
            val target = File(context.filesDir, FILE)
            val temp = File(context.filesDir, "$FILE.tmp")
            temp.writeText(text)
            if (!temp.renameTo(target)) {
                target.writeText(text)
                temp.delete()
            }
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "log save failed ${e.javaClass.simpleName}")
        }
    }

    @Synchronized
    fun all(context: Context): List<Rec> = ArrayList(ready(context))

    @Synchronized
    fun find(context: Context, key: String): Rec? = ready(context).firstOrNull { it.key == key }

    @Synchronized
    fun put(context: Context, rec: Rec) {
        val list = ready(context)
        list.removeAll { it.key == rec.key }
        list.add(rec)
        if (list.size > MAX) {
            list.sortBy { it.whenMs }
            while (list.size > MAX) list.removeAt(0)
        }
        save(context)
    }

    // Forgets one entry and its hidden mark.
    @Synchronized
    fun remove(context: Context, key: String) {
        val a = ready(context).removeAll { it.key == key }
        val b = hidden.remove(key)
        if (a || b) save(context)
    }

    @Synchronized
    fun hide(context: Context, keys: Collection<String>) {
        ready(context)
        hidden.addAll(keys)
        save(context)
    }

    @Synchronized
    fun unhide(context: Context, keys: Collection<String>) {
        ready(context)
        if (hidden.removeAll(keys.toSet())) save(context)
    }

    @Synchronized
    fun hiddenKeys(context: Context): Set<String> {
        ready(context)
        return HashSet(hidden)
    }

    // Drops hidden marks whose download no longer exists anywhere.
    @Synchronized
    fun purge(context: Context, keep: Set<String>) {
        ready(context)
        if (hidden.retainAll(keep)) save(context)
    }

    @Synchronized
    fun clearAll(context: Context) {
        recs = ArrayList()
        hidden.clear()
        try { File(context.filesDir, FILE).delete() } catch (e: Exception) { Trace.log("DOWNLOAD", "log clear failed ${e.javaClass.simpleName}") }
        Trace.log("DOWNLOAD", "log cleared")
    }
}
