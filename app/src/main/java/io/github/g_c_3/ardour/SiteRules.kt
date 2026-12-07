package io.github.g_c_3.ardour

import android.content.Context

// What a site may do and what Ardour blocks on it (DECISIONS.md 189). Each of the five permissions is Ask, Allow or Block;
// ad blocking and tracker blocking are Off or a level, shown as one choice (DECISIONS.md 192) and stored as the On or Off
// switch plus the level. The defaults live in Prefs (Settings > Site settings); a site may hold its
// own choice, kept by host in the app's private storage. A Shield tab never writes one; its choices live in memory (191).
object SiteRules {
    const val CAMERA = "camera"
    const val MICROPHONE = "microphone"
    const val LOCATION = "location"
    const val MEDIA_ID = "protected_media"
    const val POPUPS = "popups"
    const val ADS = "ads"
    const val TRACKERS = "trackers"
    const val IMAGES = "block_images"
    const val FONTS = "block_fonts"
    const val ADS_LEVEL = "ads_level"
    const val TRACKERS_LEVEL = "trackers_level"
    const val TWILIGHT = Prefs.TWILIGHT_PCT
    const val NIGHT = Prefs.NIGHT_PCT

    const val AUTO_COOKIES = "auto_cookies" // Delete cookies on leaving: On or Off, Off by default, a choice of a site only (DECISIONS.md 264)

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
    val EFFECTS = listOf(TWILIGHT, NIGHT)

    // Data saver (DECISIONS.md 256): On or Off, Off by default.
    val SAVERS = listOf(IMAGES, FONTS)
    val AUTO = listOf(AUTO_COOKIES)

    fun levelLabel(level: String) = level.replaceFirstChar { it.uppercase() }

    // What a choice of a blocker does, for its dashboard (DECISIONS.md 190, 192).
    fun levelNote(blocker: String, level: String): String = when (level) {
        OFF -> "Nothing is stopped."
        LITE -> "Stops only a few of the biggest " + (if (blocker == ADS) "ad networks" else "trackers") + ". Sites that ask you to turn off your blocker mostly leave you alone."
        STRONG -> "Stops every known " + (if (blocker == ADS) "ad" else "tracking") + " server. The default."
        else -> "Strong, plus every " + (if (blocker == ADS) "tracker" else "ad") + " server and any address that looks like " + (if (blocker == ADS) "an ad" else "tracking") + ". Some pages may break."
    }

    // One line under a permission's or blocker's name on its dashboard.
    fun intro(name: String) = when (name) {
        CAMERA -> "Whether a site may use the camera."
        MICROPHONE -> "Whether a site may use the microphone, for calls and voice recording."
        LOCATION -> "Whether a site may know where the phone is."
        MEDIA_ID -> "Lets a site play protected video such as paid streaming."
        POPUPS -> "A window a page opens without a tap. Windows from your own taps always open."
        AUTO_COOKIES -> "The site's cookies are deleted a little after you leave it. You are signed out of it."
        IMAGES -> "Pages load without their pictures. Saves data. Pictures kept from an earlier visit still show: they cost no data. Applies when a page loads."
        FONTS -> "Pages use the phone's own fonts instead of downloading theirs. Saves data. Fonts kept from an earlier visit still show: they cost no data. Applies when a page loads."
        ADS -> "Stops requests to known ad servers. The page itself is never stopped. Applies when a page loads."
        else -> "Stops requests to known tracking servers. Only content from other sites is stopped. Applies when a page loads."
    }

    // What Ask, Allow or Block does for one permission.
    fun optionNote(name: String, value: String): String = when {
        name == POPUPS -> when (value) {
            ASK -> "Blocked, and a notice says so."
            ALLOW -> "Opens as a tab."
            else -> "Blocked silently."
        }
        value == ASK -> "A card asks each time a site wants it."
        value == ALLOW -> "The site uses it without asking."
        name == MEDIA_ID -> "Refused; protected video may not play."
        else -> "The site is refused."
    }

    fun label(name: String) = when (name) {
        CAMERA -> "Camera"
        MICROPHONE -> "Microphone"
        LOCATION -> "Location"
        MEDIA_ID -> "Protected media"
        POPUPS -> "Pop-ups"
        ADS -> "Ad blocking"
        IMAGES -> "Block images"
        FONTS -> "Block web fonts"
        AUTO_COOKIES -> "Delete cookies on leaving"
        ADS_LEVEL -> "Ad blocking level"
        TRACKERS_LEVEL -> "Tracker blocking level"
        else -> "Tracker blocking"
    }

    fun note(name: String) = when (name) {
        CAMERA -> "Whether a site may use the camera. Ask: a card asks each time. Allow: the site uses it without asking. Block: the site is refused. Android's own permission for Ardour is asked once on first use."
        MICROPHONE -> "Whether a site may use the microphone, for calls and voice recording. Ask: a card asks each time. Allow: no question. Block: refused."
        LOCATION -> "Whether a site may know where the phone is. Ask: a card asks each time. Allow: no question. Block: refused."
        MEDIA_ID -> "Lets a site play protected video such as paid streaming. Ask: a card asks each time. Allow: no question; the default, as in Chrome. Block: refused; protected video may not play."
        POPUPS -> "A window a page opens without a tap. Ask: it is blocked and a notice says so. Allow: it opens as a tab. Block: it is blocked silently. Windows from your own taps always open."
        AUTO_COOKIES -> "Deletes this site's cookies 20 seconds after you leave it: when no tab shows it any more, and when Ardour starts again. You are signed out of the site each time. Coming back within 20 seconds cancels it, so a sign-in that passes through another site still works. Saved site data and the cache stay."
        IMAGES -> "Pages load without their pictures, which saves data. Pictures the phone already stored on an earlier visit still show, because they cost no data; so do images that a page draws itself or keeps inside its own code. Applies when a page loads."
        FONTS -> "Stops the font files a page downloads, so it uses the phone's own fonts. A file is recognised by its ending (woff2, woff, ttf, otf, eot), so a font served under another ending still loads. Fonts the phone already stored on an earlier visit still show, because they cost no data. Icons that a site draws with a font may show as empty boxes. Applies when a page loads."
        ADS -> "Stops requests to known ad servers. Off, or a level: Lite, Strong or Extreme. The page itself is never stopped. Applies when a page loads."
        ADS_LEVEL, TRACKERS_LEVEL -> "Lite stops only a few of the biggest names, so sites that object to blockers mostly leave you alone. Strong stops every known server. Extreme adds the other list, any address that looks like an ad or a tracker, and hides boxes that look like adverts, sponsored content or deals; some pages may break."
        else -> "Stops requests to known tracking servers. Off, or a level: Lite, Strong or Extreme. Only content from other sites is stopped, never the page itself. Applies when a page loads."
    }

    private fun defaultChoice(name: String) = when (name) {
        POPUPS -> BLOCK
        MEDIA_ID -> ALLOW // DECISIONS.md 261
        IMAGES, FONTS, AUTO_COOKIES -> OFF
        ADS_LEVEL, TRACKERS_LEVEL -> STRONG
        else -> ASK
    }

    // Choices made in Shield Mode (DECISIONS.md 191): in memory only, never written, gone when the last Shield tab ends or the
    // app closes. An empty value means "follow the default" and hides a saved choice for the session.
    private val sessionChoices = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun clearSession() {
        sessionChoices.clear()
        changed()
    }

    // Set by the engine adapter: the element hiding script holds the site choices, so it is built again when one changes
    // (DECISIONS.md 199). Called on the main thread.
    @Volatile var onChanged: (() -> Unit)? = null

    private fun changed() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { onChanged?.invoke() }
    }

    // Every host that holds a choice of its own, saved or kept for a Shield session.
    fun knownHosts(context: Context): Set<String> =
        sitesWithRules(context).toSet() + sessionChoices.keys.mapNotNull { it.substringBefore('|', "").ifEmpty { null } }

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
        changed()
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
            changed()
            return
        }
        val edit = sites(context).edit()
        if (value == null) edit.remove(key(host) + "|" + name) else edit.putString(key(host) + "|" + name, value)
        edit.apply()
        changed()
    }

    // What applies on `host` now: the site's own choice, else the default.
    fun effective(context: Context, host: String?, name: String): String =
        (host?.let { siteChoice(context, it, name) }) ?: globalChoice(context, name)

    // The strength of an effect (TWILIGHT or NIGHT) on `host`, 0 to 100 percent: the site's own value, else the default
    // (DECISIONS.md 209, 210). A site holds a percent as text.
    fun effectPct(context: Context, host: String?, name: String): Int {
        val own = host?.let { siteChoice(context, it, name) }?.toIntOrNull()
        return (own ?: Prefs.getInt(context, name, 0)).coerceIn(0, 100)
    }

    fun levelOf(blocker: String) = if (blocker == ADS) ADS_LEVEL else TRACKERS_LEVEL

    // What a blocker's button reads on `host` (null: the default): Off, or the level in force.
    fun blockMode(context: Context, host: String?, blocker: String): String =
        if (effective(context, host, blocker) == OFF) OFF else effective(context, host, levelOf(blocker))

    // The same for a site's screen; empty when the site holds no choice of its own and follows the default.
    fun siteBlockMode(context: Context, host: String, blocker: String): String =
        if (siteChoice(context, host, blocker) == null && siteChoice(context, host, levelOf(blocker)) == null) "" else blockMode(context, host, blocker)

    // Stores one pick (empty: follow the default, sites only) as the switch and the level. Off keeps the default's level.
    fun setBlockMode(context: Context, host: String?, blocker: String, mode: String, sessionOnly: Boolean = false) {
        val level = levelOf(blocker)
        if (host == null) {
            if (mode == OFF) {
                setGlobal(context, blocker, OFF)
            } else {
                setGlobal(context, blocker, ON)
                setGlobal(context, level, mode)
            }
            return
        }
        when (mode) {
            "" -> {
                setSite(context, host, blocker, null, sessionOnly)
                setSite(context, host, level, null, sessionOnly)
            }
            OFF -> {
                setSite(context, host, blocker, OFF, sessionOnly)
                setSite(context, host, level, null, sessionOnly)
            }
            else -> {
                setSite(context, host, blocker, ON, sessionOnly)
                setSite(context, host, level, mode, sessionOnly)
            }
        }
    }

    // Every site that holds a choice of its own, sorted. The first Twilight design (207) kept strengths under the name
    // "twilight"; those are no longer read and do not count.
    fun sitesWithRules(context: Context): List<String> =
        sites(context).all.keys.filter { it.substringAfter('|', "") != "twilight" }
            .mapNotNull { it.substringBefore('|', "").ifEmpty { null } }.distinct().sorted()

    fun clearSite(context: Context, host: String, sessionOnly: Boolean = false) {
        if (sessionOnly) {
            for (name in PERMISSIONS + BLOCKERS + LEVELS + EFFECTS + SAVERS + AUTO) sessionChoices[key(host) + "|" + name] = ""
            changed()
            return
        }
        val edit = sites(context).edit()
        for (name in PERMISSIONS + BLOCKERS + LEVELS + EFFECTS + SAVERS + AUTO) edit.remove(key(host) + "|" + name)
        edit.apply()
        changed()
    }

    // The blocking switches for a page on `host`, read once when the page's main request starts.
    fun pageFor(context: Context, host: String): PageRules = PageRules(
        key(host),
        effective(context, host, ADS) == ON,
        effective(context, host, TRACKERS) == ON,
        effective(context, host, ADS_LEVEL),
        effective(context, host, TRACKERS_LEVEL),
        effective(context, host, FONTS) == ON,
    )
}
