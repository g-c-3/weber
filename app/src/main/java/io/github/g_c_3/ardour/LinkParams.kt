package io.github.g_c_3.ardour

import android.content.Context

// Removes known tracking parameters from the address of a tapped link (DECISIONS.md 250). The list is the asset
// `link_params.txt`, read once. Only the query is changed; the path, the other parameters and the fragment stay as they were.
object LinkParams {
    class Result(val url: String, val removed: Int)

    private var names: Set<String>? = null
    private var prefixes: List<String> = emptyList()

    @Synchronized
    private fun load(context: Context) {
        if (names != null) return
        val exact = HashSet<String>()
        val start = ArrayList<String>()
        try {
            context.applicationContext.assets.open("link_params.txt").bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim().lowercase()
                    if (line.isEmpty() || line.startsWith("#")) continue
                    if (line.endsWith("*")) start.add(line.dropLast(1)) else exact.add(line)
                }
            }
        } catch (e: Exception) {
            Trace.log("ENGINE", "link parameter list not read")
        }
        prefixes = start
        names = exact
    }

    private fun listed(name: String): Boolean {
        val n = name.lowercase()
        return names!!.contains(n) || prefixes.any { n.startsWith(it) }
    }

    // The address without the listed parameters, or null when nothing was removed.
    fun clean(context: Context, url: String): Result? {
        val q = url.indexOf('?')
        if (q < 0) return null
        val hash = url.indexOf('#')
        if (hash in 0..q) return null
        load(context)
        val end = if (hash < 0) url.length else hash
        val kept = ArrayList<String>()
        var removed = 0
        for (part in url.substring(q + 1, end).split('&')) {
            if (part.isEmpty()) continue
            if (listed(part.substringBefore('='))) removed++ else kept.add(part)
        }
        if (removed == 0) return null
        val base = url.substring(0, q)
        val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        return Result(base + query + url.substring(end), removed)
    }
}
