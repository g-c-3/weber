package io.github.g_c_3.ardour

import android.app.ActivityManager
import android.content.Context

// Which tabs go to sleep (DECISIONS.md 333). A sleeping tab has no page view: its address, title, back list and picture stay, the
// page loads again when the tab is opened. The open tab, a tab still loading, a tab being read aloud and every Shield or Stealth
// tab never sleep. An empty tab (only the start screen) holds no page: it is not counted and not put to sleep. The choice is in
// Settings > Browsing.
object TabSleep {
    private const val HALF_HOUR = 30L * 60L * 1000L
    private const val THREE_HOURS = 3L * 60L * 60L * 1000L

    // Auto: how many tabs may be awake at once on this phone. The memory the system reports is a little under the advertised
    // size, so the limits sit between the common sizes (a "4 GB" phone reports under 4 GB). These numbers are first guesses.
    fun autoKeep(context: Context): Int {
        val manager = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        val mb = info.totalMem / (1024L * 1024L)
        val keep = when {
            manager.isLowRamDevice -> 2
            mb < 3200L -> 3
            mb < 5000L -> 5
            else -> 8
        }
        Trace.log("SLEEP", "auto keep=$keep memoryMb=$mb")
        return keep
    }

    // The tabs to put to sleep now, oldest use first. `loading` says a tab must stay awake for now.
    fun plan(context: Context, tabs: List<Tab>, active: Tab?, background: Boolean, now: Long, loading: (Tab) -> Boolean): List<Tab> {
        val mode = Prefs.getString(context, Prefs.TAB_SLEEP, Prefs.SLEEP_AUTO)
        if (mode == Prefs.SLEEP_OFF) return emptyList()
        val candidates = tabs.filter { it !== active && it.engineView != null && !it.blank && !it.shield && !loading(it) }.sortedBy { it.lastUsed }
        // The open tab's blank mark is written only when it is left, so its address says whether it has a page.
        val awake = tabs.count { it.engineView != null && if (it === active) it.url != null else !it.blank }
        val out = LinkedHashSet<Tab>()
        fun over(keep: Int) = candidates.take((awake - keep).coerceAtLeast(0))
        when (mode) {
            Prefs.SLEEP_30M -> out.addAll(candidates.filter { now - it.lastUsed > HALF_HOUR })
            Prefs.SLEEP_KEEP3 -> out.addAll(over(3))
            else -> if (background) {
                out.addAll(candidates)
            } else {
                out.addAll(over(autoKeep(context)))
                out.addAll(candidates.filter { now - it.lastUsed > THREE_HOURS })
            }
        }
        Trace.log("SLEEP", "plan mode=$mode tabs=${tabs.size} awake=$awake background=$background sleep=${out.size}")
        return out.toList()
    }
}
