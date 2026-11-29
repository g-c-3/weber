package io.github.g_c_3.ardour

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Arrays
import java.util.concurrent.atomic.AtomicInteger

// The blocking switches of one page and what was stopped on it so far (read from the engine's request thread).
class PageRules(val host: String, val ads: Boolean, val trackers: Boolean) {
    val adsStopped = AtomicInteger()
    val trackersStopped = AtomicInteger()
}

// Request blocking by host (DECISIONS.md 189). The host lists in assets/blocklists come from EasyList and EasyPrivacy
// (tools/make_lists.py); each host is kept as a 64-bit hash in a sorted array, so the lists take under 1 MB of memory.
// A request is stopped only when it goes to a listed host (or a host under one) of another site than the page.
object Blocker {
    @Volatile private var adHosts: LongArray? = null
    @Volatile private var trackerHosts: LongArray? = null

    // Reads the two lists; safe to call more than once and from any thread.
    @Synchronized fun load(context: Context) {
        if (adHosts == null) adHosts = read(context, "blocklists/ads.txt")
        if (trackerHosts == null) trackerHosts = read(context, "blocklists/trackers.txt")
    }

    private fun read(context: Context, path: String): LongArray {
        var found = LongArray(1 shl 16)
        var count = 0
        try {
            BufferedReader(InputStreamReader(context.assets.open(path), Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == '#') continue
                    if (count == found.size) found = found.copyOf(count * 2)
                    found[count++] = hash(line, 0)
                }
            }
        } catch (e: Exception) {
            return LongArray(0)
        }
        val all = found.copyOf(count)
        all.sort()
        return all
    }

    // FNV-1a over the characters from `from` on.
    private fun hash(text: CharSequence, from: Int): Long {
        var h = -3750763034362895579L
        for (i in from until text.length) h = (h xor text[i].code.toLong()) * 1099511628211L
        return h
    }

    // True when `host`, or a parent of it with at least two labels, is in the list.
    private fun listed(list: LongArray?, host: String): Boolean {
        if (list == null || list.isEmpty()) return false
        var from = 0
        // One step per label of the host.
        for (step in 0..host.length) {
            if (Arrays.binarySearch(list, hash(host, from)) >= 0) return true
            val dot = host.indexOf('.', from)
            if (dot < 0 || host.indexOf('.', dot + 1) < 0) return false
            from = dot + 1
        }
        return false
    }

    private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "ac", "edu")

    // The part of a host that names the site: its last two labels, three after co, com, org and the like.
    private fun site(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val take = if (parts.last().length == 2 && parts[parts.size - 2] in SECOND_LEVEL) 3 else 2
        return parts.takeLast(take.coerceAtMost(parts.size)).joinToString(".")
    }

    // "ads", "trackers" or null for a request from a page to `requestHost`; counts what it stops.
    fun check(page: PageRules, requestHost: String): String? {
        if (!page.ads && !page.trackers) return null
        val host = requestHost.lowercase()
        if (site(host) == site(page.host)) return null
        if (page.ads && listed(adHosts, host)) {
            page.adsStopped.incrementAndGet()
            return SiteRules.ADS
        }
        if (page.trackers && listed(trackerHosts, host)) {
            page.trackersStopped.incrementAndGet()
            return SiteRules.TRACKERS
        }
        return null
    }
}
