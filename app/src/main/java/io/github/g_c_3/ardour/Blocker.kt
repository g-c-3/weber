package io.github.g_c_3.ardour

import android.content.Context
import android.os.SystemClock
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Arrays
import java.util.concurrent.atomic.AtomicInteger

// The blocking switches of one page and what was stopped on it so far (read from the engine's request thread).
class PageRules(
    val host: String, val ads: Boolean, val trackers: Boolean, val adsLevel: String, val trackersLevel: String,
    val fonts: Boolean = false,
) {
    val fontsStopped = AtomicInteger()
    val fontsSeen = AtomicInteger()
    val adsStopped = AtomicInteger()
    val trackersStopped = AtomicInteger()
    val ytAdLogged = AtomicInteger()
}

// Request blocking by host (DECISIONS.md 189). The host lists in assets/blocklists come from EasyList and EasyPrivacy
// (tools/make_lists.py); each host is kept as a 64-bit hash in a sorted array, so the lists take under 1 MB of memory.
// A request is stopped only when it goes to a listed host (or a host under one) of another site than the page.
object Blocker {
    @Volatile private var adHosts: LongArray? = null
    @Volatile private var trackerHosts: LongArray? = null

    // Reads the two lists; safe to call more than once and from any thread.
    // The trace line says how long the reading took and when it ended after the app's process started, so the start-up cost can be measured.
    @Synchronized fun load(context: Context) {
        if (adHosts != null && trackerHosts != null) return
        val began = SystemClock.elapsedRealtime()
        if (adHosts == null) adHosts = read(context, "blocklists/ads.txt")
        if (trackerHosts == null) trackerHosts = read(context, "blocklists/trackers.txt")
        val ended = SystemClock.elapsedRealtime()
        Trace.log("ENGINE", "block lists read: ads ${adHosts?.size} trackers ${trackerHosts?.size} hosts in ${ended - began} ms, done ${ended - android.os.Process.getStartElapsedRealtime()} ms after the process started")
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

    // Lite (DECISIONS.md 190): a few of the biggest names only, chosen by hand; a site that checks whether its ads load
    // is least likely to notice, because most of its ad servers still answer.
    private val LITE_ADS = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adnxs.com", "taboola.com", "outbrain.com",
        "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "adsrvr.org", "amazon-adsystem.com",
        "smartadserver.com", "casalemedia.com", "advertising.com", "moatads.com", "media.net", "revcontent.com", "mgid.com",
    )
    private val LITE_TRACKERS = setOf(
        "scorecardresearch.com", "quantserve.com", "hotjar.com", "mixpanel.com", "segment.io", "amplitude.com", "chartbeat.com",
        "newrelic.com", "nr-data.net", "crazyegg.com", "mouseflow.com", "fullstory.com", "bluekai.com", "demdex.net",
    )

    // Extreme: addresses that look like an ad or a tracker, whoever serves them.
    private val AD_PATTERNS = listOf("/ads/", "/adserver", "/advert", "adsbygoogle", "/pagead/", "/doubleclick", "googleadservices", "/adframe", "/adsense", "prebid", "/adx/")
    private val TRACKER_PATTERNS = listOf("/analytics", "/collect?", "/beacon", "/pixel?", "/pixel.gif", "/track?", "/tracking", "/telemetry")

    private fun inSet(set: Set<String>, host: String): Boolean {
        var from = 0
        for (step in 0..host.length) {
            if (host.substring(from) in set) return true
            val dot = host.indexOf('.', from)
            if (dot < 0) return false
            from = dot + 1
        }
        return false
    }

    private fun looksLike(url: String, patterns: List<String>): Boolean = patterns.any { url.contains(it) }

    // Data saver (DECISIONS.md 256): a font file is told by its file ending only, so a font served under another ending still loads.
    private val FONT_ENDINGS = listOf(".woff2", ".woff", ".ttf", ".otf", ".eot")

    fun isFont(path: String?): Boolean {
        val p = path?.lowercase() ?: return false
        return FONT_ENDINGS.any { p.endsWith(it) }
    }

    private val SECOND_LEVEL = setOf("co", "com", "org", "net", "gov", "ac", "edu")

    // The part of a host that names the site: its last two labels, three after co, com, org and the like.
    fun site(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val take = if (parts.last().length == 2 && parts[parts.size - 2] in SECOND_LEVEL) 3 else 2
        return parts.takeLast(take.coerceAtMost(parts.size)).joinToString(".")
    }

    // "ads", "trackers" or null for a request from a page to `requestHost` (`url`, the whole address); counts what it stops.
    // Hosts count only when they belong to another site than the page; the address patterns of Extreme count for any host.
    fun check(page: PageRules, requestHost: String, url: String): String? {
        if (!page.ads && !page.trackers) return null
        val host = requestHost.lowercase()
        val other = site(host) != site(page.host)
        val lower = if (page.adsLevel == SiteRules.EXTREME || page.trackersLevel == SiteRules.EXTREME) url.lowercase() else ""
        if (page.ads) {
            val hit = when (page.adsLevel) {
                SiteRules.LITE -> other && inSet(LITE_ADS, host)
                SiteRules.STRONG -> other && listed(adHosts, host)
                else -> (other && (listed(adHosts, host) || listed(trackerHosts, host))) || looksLike(lower, AD_PATTERNS)
            }
            if (hit) {
                page.adsStopped.incrementAndGet()
                return SiteRules.ADS
            }
        }
        if (page.trackers) {
            val hit = when (page.trackersLevel) {
                SiteRules.LITE -> other && inSet(LITE_TRACKERS, host)
                SiteRules.STRONG -> other && listed(trackerHosts, host)
                else -> (other && (listed(trackerHosts, host) || listed(adHosts, host))) || looksLike(lower, TRACKER_PATTERNS)
            }
            if (hit) {
                page.trackersStopped.incrementAndGet()
                return SiteRules.TRACKERS
            }
        }
        return null
    }
}
