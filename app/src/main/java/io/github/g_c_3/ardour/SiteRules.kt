package io.github.g_c_3.ardour

import android.content.Context

// What a site may do and what Ardour blocks on it (DECISIONS.md 189). Each of the five permissions is Ask, Allow or Block;
// ad blocking and tracker blocking are On or Off. The defaults live in Prefs (Settings > Site settings); a site may hold its
// own choice, kept by host in the app's private storage. A Shield tab never writes one; its choices live in memory (191).
object SiteRules {
    const val CAMERA = "camera"
    const val MICROPHONE = "microphone"
    const val LOCATION = "location"
    const val MEDIA_ID = "protected_media"
    const val POPUPS = "popups"
    const val ADS = "ads"
    const val TRACKERS = "trackers"
    const val ADS_LEVEL = "ads_level"
    const val TRACKERS_LEVEL = "trackers_level"

    const val LITE = "lite"
    const val STRONG = "strong"
    const val EXTREME = "extreme"

    const val ASK = "ask"
    const val ALLOW = "allow"
    const val BLOCK = "block"
    const val ON = "on"
    const val OFF = "off"

    val PERMISSIONS = listOf(CAMERA, MICROPHONE, LOCATION, MEDIA_ID, POPUPS)
    val BLOCKERS = listOf(ADS, TRACKERS)
    val LEVELS = listOf(ADS_LEVEL, TRACKERS_LEVEL)
    val LEVEL_VALUES = listOf(LITE, STRONG, EXTREME)

    fun levelLabel(level: String) = level.replaceFirstChar { it.uppercase() }

    // What a blocking level does, for the list under the switch (DECISIONS.md 190).
    fun levelNote(blocker: String, level: String): String = when (level) {
        LITE -> "Stops only a few of the biggest " + (if (blocker == ADS) "ad networks" else "trackers") + ". Sites that ask you to turn off your blocker mostly leave you alone."
        STRONG -> "Stops every known " + (if (blocker == ADS) "ad" else "tracking") + " server. The default."
        else -> "Strong, plus every " + (if (blocker == ADS) "tracker" else "ad") + " server and any address that looks like " + (if (blocker == ADS) "an ad" else "tracking") + ". Some pages may break."
    }

    fun label(name: String) = when (name) {
        CAMERA -> "Camera"
        MICROPHONE -> "Microphone"
        LOCATION -> "Location"
        MEDIA_ID -> "Protected media"
        POPUPS -> "Pop-ups"
        ADS -> "Ad blocking"
        ADS_LEVEL -> "Ad blocking level"
        TRACKERS_LEVEL -> "Tracker blocking level"
        else -> "Tracker blocking"
    }

    fun note(name: String) = when (name) {
        CAMERA -> "Whether a site may use the camera. Ask: a card asks each time. Allow: the site uses it without asking. Block: the site is refused. Android's own permission for Ardour is asked once on first use."
        MICROPHONE -> "Whether a site may use the microphone, for calls and voice recording. Ask: a card asks each time. Allow: no question. Block: refused."
        LOCATION -> "Whether a site may know where the phone is. Ask: a card asks each time. Allow: no question. Block: refused."
        MEDIA_ID -> "Lets a site play protected video such as paid streaming. Ask: a card asks each time. Allow: no question. Block: refused; protected video may not play."
        POPUPS -> "A window a page opens without a tap. Ask: it is blocked and a notice says so. Allow: it opens as a tab. Block: it is blocked silently. Windows from your own taps always open."
        ADS -> "Stops requests to known ad servers. The arrow beside the switch picks the level: Lite, Strong or Extreme. The page itself is never stopped. Applies when a page loads."
        ADS_LEVEL, TRACKERS_LEVEL -> "Lite stops only a few of the biggest names, so sites that object to blockers mostly leave you alone. Strong stops every known server. Extreme adds the other list and any address that looks like an ad or a tracker; some pages may break."
        else -> "Stops requests to known tracking servers. Only content from other sites is stopped, never the page itself. Applies when a page loads."
    }

    private fun defaultChoice(name: String) = when (name) {
        POPUPS -> BLOCK
        ADS_LEVEL, TRACKERS_LEVEL -> STRONG
        else -> ASK
    }

    // Choices made in Shield Mode (DECISIONS.md 191): in memory only, never written, gone when the last Shield tab ends or the
    // app closes. An empty value means "follow the default" and hides a saved choice for the session.
    private val sessionChoices = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun clearSession() = sessionChoices.clear()

    private fun sites(context: Context) = context.getSharedPreferences("ardour_sites", Context.MODE_PRIVATE)

    // The key a site is kept under: lower case, no leading www.
    fun key(host: String) = host.lowercase().removePrefix("www.")

    fun globalChoice(context: Context, name: String): String =
        if (name in BLOCKERS) {
            if (Prefs.get(context, "site_$name", true)) ON else OFF
        } else {
            Prefs.getString(context, "site_$name", defaultChoice(name))
        }

    fun setGlobal(context: Context, name: String, value: String) {
        if (name in BLOCKERS) Prefs.set(context, "site_$name", value == ON) else Prefs.setString(context, "site_$name", value)
    }

    // The site's own choice, or null when it follows the default.
    fun siteChoice(context: Context, host: String, name: String): String? {
        val k = key(host) + "|" + name
        sessionChoices[k]?.let { return it.ifEmpty { null } }
        return sites(context).getString(k, null)
    }

    // `sessionOnly`: kept in memory for this Shield session instead of in storage.
    fun setSite(context: Context, host: String, name: String, value: String?, sessionOnly: Boolean = false) {
        if (sessionOnly) {
            sessionChoices[key(host) + "|" + name] = value ?: ""
            return
        }
        val edit = sites(context).edit()
        if (value == null) edit.remove(key(host) + "|" + name) else edit.putString(key(host) + "|" + name, value)
        edit.apply()
    }

    // What applies on `host` now: the site's own choice, else the default.
    fun effective(context: Context, host: String?, name: String): String =
        (host?.let { siteChoice(context, it, name) }) ?: globalChoice(context, name)

    // Every site that holds a choice of its own, sorted.
    fun sitesWithRules(context: Context): List<String> =
        sites(context).all.keys.mapNotNull { it.substringBefore('|', "").ifEmpty { null } }.distinct().sorted()

    fun clearSite(context: Context, host: String, sessionOnly: Boolean = false) {
        if (sessionOnly) {
            for (name in PERMISSIONS + BLOCKERS + LEVELS) sessionChoices[key(host) + "|" + name] = ""
            return
        }
        val edit = sites(context).edit()
        for (name in PERMISSIONS + BLOCKERS + LEVELS) edit.remove(key(host) + "|" + name)
        edit.apply()
    }

    // The blocking switches for a page on `host`, read once when the page's main request starts.
    fun pageFor(context: Context, host: String): PageRules = PageRules(
        key(host),
        effective(context, host, ADS) == ON,
        effective(context, host, TRACKERS) == ON,
        effective(context, host, ADS_LEVEL),
        effective(context, host, TRACKERS_LEVEL),
    )
}
