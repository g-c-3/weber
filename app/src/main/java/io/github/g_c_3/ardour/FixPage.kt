package io.github.g_c_3.ardour

import android.content.Context

// Fix this page (DECISIONS.md 308): for the open site only, one protection at a time is turned off. The site's own choices before a
// step are kept so the step can be undone; in a Shield tab the choices stay in memory (191). No connection, nothing new is stored.
class FixPage(private val context: Context, val host: String, private val sessionOnly: Boolean) {
    class Step(val title: String, val names: List<String>, val turnOff: () -> Unit)

    private val steps = ArrayDeque<Step>()
    private var before: Map<String, String?> = emptyMap()
    private var current: Step? = null

    init {
        val c = context
        if (SiteRules.blockMode(c, host, SiteRules.TRACKERS) != SiteRules.OFF) {
            steps.add(Step("Tracker blocking", listOf(SiteRules.TRACKERS, SiteRules.TRACKERS_LEVEL)) {
                SiteRules.setBlockMode(c, host, SiteRules.TRACKERS, SiteRules.OFF, sessionOnly)
            })
        }
        // Ad-space hiding follows the ad blocking choice (ElementHiding.hides), so it goes off with it.
        if (SiteRules.blockMode(c, host, SiteRules.ADS) != SiteRules.OFF) {
            steps.add(Step("Ad blocking and ad-space hiding", listOf(SiteRules.ADS, SiteRules.ADS_LEVEL)) {
                SiteRules.setBlockMode(c, host, SiteRules.ADS, SiteRules.OFF, sessionOnly)
            })
        }
        if (SiteRules.effective(c, host, SiteRules.IMAGES) == SiteRules.ON) {
            steps.add(Step("Blocked images", listOf(SiteRules.IMAGES)) {
                SiteRules.setSite(c, host, SiteRules.IMAGES, SiteRules.OFF, sessionOnly)
            })
        }
        if (SiteRules.effective(c, host, SiteRules.FONTS) == SiteRules.ON) {
            steps.add(Step("Blocked web fonts", listOf(SiteRules.FONTS)) {
                SiteRules.setSite(c, host, SiteRules.FONTS, SiteRules.OFF, sessionOnly)
            })
        }
        if (SiteRules.effective(c, host, SiteRules.POPUPS) != SiteRules.ALLOW) {
            steps.add(Step("Popup blocking", listOf(SiteRules.POPUPS)) {
                SiteRules.setSite(c, host, SiteRules.POPUPS, SiteRules.ALLOW, sessionOnly)
            })
        }
    }

    val count: Int get() = steps.size
    val titles: List<String> get() = steps.map { it.title }

    // Turns off the next protection and returns it; null when none is left.
    fun next(): Step? {
        val step = steps.removeFirstOrNull() ?: return null
        before = step.names.associateWith { SiteRules.siteChoice(context, host, it) }
        step.turnOff()
        current = step
        return step
    }

    // Puts the site's own choices back as they were before the current step.
    fun restoreCurrent() {
        if (current == null) return
        for ((name, previous) in before) SiteRules.setSite(context, host, name, previous, sessionOnly)
        current = null
    }

    fun keepCurrent() {
        current = null
    }
}
