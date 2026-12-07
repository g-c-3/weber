package io.github.g_c_3.ardour

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// Local privacy report (DECISIONS.md 263): totals of what was stopped, kept on the phone as numbers. Counted from the engine's
// request thread, so every counter is atomic. Stored in the private file `ardour_report`: four totals and at most 100 site
// names with a count each. No page address, time or tab is kept, and nothing is sent anywhere.
object PrivacyReport {
    const val FONTS = "fonts"

    private const val FILE = "ardour_report"
    private const val KEEP_HOSTS = 100
    private const val MAX_HOSTS = 300

    private val ads = AtomicInteger()
    private val trackers = AtomicInteger()
    private val fonts = AtomicInteger()
    private val links = AtomicInteger()
    private val sites = ConcurrentHashMap<String, AtomicInteger>()
    @Volatile private var loaded = false
    @Volatile private var dirty = false

    class Totals(val ads: Int, val trackers: Int, val fonts: Int, val links: Int, val top: List<Pair<String, Int>>)

    // Adds the stored numbers to what was counted before the first read; safe to call more than once.
    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        val store = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        ads.addAndGet(store.getInt("ads", 0))
        trackers.addAndGet(store.getInt("trackers", 0))
        fonts.addAndGet(store.getInt("fonts", 0))
        links.addAndGet(store.getInt("links", 0))
        for (line in (store.getString("sites", "") ?: "").lines()) {
            val tab = line.indexOf('\t')
            val count = if (tab > 0) line.substring(tab + 1).toIntOrNull() else null
            if (count != null) sites.getOrPut(line.substring(0, tab)) { AtomicInteger() }.addAndGet(count)
        }
        loaded = true
    }

    // One request stopped: `kind` is SiteRules.ADS, SiteRules.TRACKERS or FONTS; `host` is the host that was stopped.
    fun stopped(kind: String, host: String) {
        when (kind) {
            SiteRules.ADS -> ads.incrementAndGet()
            SiteRules.TRACKERS -> trackers.incrementAndGet()
            FONTS -> fonts.incrementAndGet()
            else -> return
        }
        dirty = true
        if (kind == FONTS) return
        val name = Blocker.site(host)
        val counter = sites[name] ?: if (sites.size >= MAX_HOSTS) return else sites.getOrPut(name) { AtomicInteger() }
        counter.incrementAndGet()
    }

    fun linkCleaned() {
        links.incrementAndGet()
        dirty = true
    }

    fun totals(context: Context): Totals {
        load(context)
        val top = sites.entries.map { it.key to it.value.get() }.sortedByDescending { it.second }.take(5)
        return Totals(ads.get(), trackers.get(), fonts.get(), links.get(), top)
    }

    // What the Settings row shows: ads, trackers and font files stopped.
    fun stoppedTotal(context: Context): Int {
        load(context)
        return ads.get() + trackers.get() + fonts.get()
    }

    // Writes the numbers when something changed since the last write. Called when a page finishes and when the app leaves the screen.
    fun flush(context: Context) {
        if (!dirty) return
        load(context)
        dirty = false
        val keep = sites.entries.map { it.key to it.value.get() }.sortedByDescending { it.second }.take(KEEP_HOSTS)
        // Sites beyond the kept ones are dropped from memory too, which frees room for new ones.
        val names = keep.map { it.first }.toSet()
        sites.keys.filter { it !in names }.forEach { sites.remove(it) }
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt("ads", ads.get())
            .putInt("trackers", trackers.get())
            .putInt("fonts", fonts.get())
            .putInt("links", links.get())
            .putString("sites", keep.joinToString("\n") { it.first + "\t" + it.second })
            .apply()
    }

    fun clear(context: Context) {
        loaded = true
        dirty = false
        ads.set(0)
        trackers.set(0)
        fonts.set(0)
        links.set(0)
        sites.clear()
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
