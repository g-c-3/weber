package io.github.g_c_3.ardour

import android.content.Context

// User options kept on the device, in the app's private storage (DECISIONS.md 51). Switches default to off.
object Prefs {
    const val PULL = "pull_to_refresh"
    const val FULL_URL = "show_full_url"
    const val ACCENT = "accent" // key of the chosen accent colour, see Accents (DECISIONS.md 197)
    const val ADDRESS_MODE = "address_mode" // what a tap on the address bar does: ADDRESS_SELECT (default) or ADDRESS_EDIT (DECISIONS.md 194, 196)
    const val ADDRESS_EDIT = "edit"
    const val ADDRESS_SELECT = "select"
    const val ADDRESS_DEFAULT = ADDRESS_SELECT // DECISIONS.md 196
    const val TEXT_SIZE = "text_size" // page text size in percent, as text: "80" to "200" (DECISIONS.md 235)
    const val ROTATION = "rotation" // ROTATION_SYSTEM, _PORTRAIT or _LANDSCAPE (DECISIONS.md 235)
    const val ROTATION_SYSTEM = "system"
    const val ROTATION_PORTRAIT = "portrait"
    const val ROTATION_LANDSCAPE = "landscape"
    const val HOME_URL = "home_url" // address the Home button and new tabs open; empty means the start page (DECISIONS.md 243)
    const val HOME_OWN = "home_own_url" // the last own address, kept while the start page is chosen (DECISIONS.md 245)
    const val PRIVACY_SIGNAL = "privacy_signal" // Do Not Track and Global Privacy Control sent to sites; off by default (DECISIONS.md 246)
    const val EXIT_DELETE = "exit_delete" // browsing data deleted when the owner exits with the Home button's long press: EXIT_OFF (default), _CACHE, _DATA or _ALL (DECISIONS.md 252)
    const val RESTORE_TABS = "restore_tabs" // open tabs that come back at a fresh start: RESTORE_ALWAYS (default), _ASK or _NEVER (DECISIONS.md 253)
    const val RESTORE_ALWAYS = "always"
    const val RESTORE_ASK = "ask"
    const val RESTORE_NEVER = "never"
    const val CLOSE_OLD = "close_old_tabs" // days a restored tab may sit unused before it is closed; "0" never, the default (DECISIONS.md 254)
    const val EXIT_OFF = "off"
    const val EXIT_CACHE = "cache"
    const val EXIT_DATA = "data"
    const val EXIT_ALL = "all"
    const val CLEAN_LINKS = "clean_links" // a tapped link loses known tracking parameters; on by default (DECISIONS.md 250)
    const val PIN_SHARP = "pin_sharp" // Pin to home may fetch the page's large icon; off by default (DECISIONS.md 268)
    const val APP_LINKS = "open_links_in_apps" // links that leave for another app: APPS_ALWAYS (default), _ASK or _NEVER (DECISIONS.md 242)
    const val APPS_ALWAYS = "always"
    const val APPS_ASK = "ask"
    const val APPS_NEVER = "never"
    const val TAB_PULL = "tab_pull" // which end of the tab list a pull closes it from: TAB_PULL_OFF, _TOP, _BOTTOM or _BOTH (DECISIONS.md 229)
    const val TAB_PULL_OFF = "off"
    const val TAB_PULL_TOP = "top"
    const val TAB_PULL_BOTTOM = "bottom"
    const val TAB_PULL_BOTH = "both"
    const val FADE_PAGES = "fade_pages"
    const val TWILIGHT_PCT = "twilight_pct" // warm tint over pages, 0 (off, the default) to 100 percent (DECISIONS.md 207, 209)
    const val NIGHT_PCT = "night_pct" // dimming of the screen, 0 (off, the default) to 100 percent (DECISIONS.md 210)
    const val HIDE_DEVICE = "hide_device_details" // sites see a reduced agent and client hints, not the phone model and build; on by default (DECISIONS.md 214)
    const val TRIM_LANGUAGES = "trim_languages" // pages read one language, not the whole list, through a script; off by default (DECISIONS.md 215)
    const val WEB_SHARE = "web_share" // navigator.share and canShare for pages, on by default (DECISIONS.md 216)
    const val INSTALL_PROMPT = "install_prompt" // pages are told they can be installed; the install request pins them to the home screen, off by default (DECISIONS.md 269)
    const val WEB_SPEECH = "web_speech" // speechSynthesis for pages through the phone's speech service, on by default (DECISIONS.md 216)
    const val STEALTH_MODE = "stealth_mode" // when Shield Mode runs in its own session: STEALTH_OFF (default), STEALTH_NEW or STEALTH_ENFORCED (DECISIONS.md 208, 211)
    const val STEALTH_OFF = "off"
    const val STEALTH_NEW = "newtab"
    const val STEALTH_ENFORCED = "enforced"
    const val DARK_PAGES = "dark_pages" // pages darkened by the engine; off by default (DECISIONS.md 205)
    const val DOWNLOADS = "downloads" // a page's file offer is saved after a tap on Save; on by default (DECISIONS.md 302)
    const val ICON_DARK = "icon_dark"
    const val TAB_MAX = "tab_max" // the most tabs open at once, 1 to 26 (DECISIONS.md 181)
    const val TAB_WIDTH = "tab_width" // 0 XS, 1 S, 2 M, 3 L: the tabs of the top bar tab strip
    const val TAB_HEIGHT = "tab_height"
    const val TOP_TABS = "top_bar_tabs" // the tab strip above the address bar (DECISIONS.md 173)
    const val TAB_LIST = "tab_list_view" // the tab list as rows instead of cards (DECISIONS.md 167)
    const val ICON_APPLIED = "icon_applied" // the launcher entry that is enabled now (DECISIONS.md 166)
    const val THEME = "theme"
    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val TONE = "tone" // how soft the whole app's white or black is: TONE_PURE (default) to TONE_ASH (DECISIONS.md 219)
    const val TONE_PURE = "pure"
    const val TONE_SOFT = "soft"
    const val TONE_MUTED = "muted"
    const val TONE_ASH = "ash"
    const val FORCE_ZOOM = "force_zoom"
    const val WRAP = "wrap_on_zoom"
    const val THIRD_PARTY = "third_party_cookies"
    const val READER_PAPER = "reader_paper"
    const val READER_TEXT = "reader_text_tenths"
    const val READER_LEFT = "reader_left_aligned"

    // What leaving private mode does (DECISIONS.md 134, 136).
    const val PRIVATE_LEAVE = "private_leave"
    const val LEAVE_ASK = "ask"
    const val LEAVE_DELETE = "delete"
    const val LEAVE_KEEP = "keep"

    // Closing the app while private is on (DECISIONS.md 137): off by default. The record is host and cookie names only.
    const val PRIVATE_CLOSE = "private_delete_on_close"
    const val DELETE_ALL_SIGNINS = "delete_all_signins"
    const val QUICK_CLEAN_SIGNINS = "quick_clean_signins"
    const val SHIELD_SHOTS = "shield_screenshots"
    const val SHIELD_PREVIEW = "shield_tab_preview"
    const val PRIVATE_RECORD = "private_record"

    // Diagnostics only (hidden card in Settings): the desktop viewport script stays off, to test the Gmail stall.
    const val DIAG_NO_DESKTOP_SCRIPT = "diag_no_desktop_script"

    // Diagnostics only (DECISIONS.md 277): which of the YouTube page changes at Strong and Extreme holds videos back. The ad data
    // script stays on unless switched off; element hiding stays off on YouTube unless switched on.
    const val DIAG_NO_VIDEO_ADS = "diag_no_video_ads"
    const val DIAG_NO_PAGE_SCRIPTS = "diag_no_page_scripts" // test: no element hiding and no page bridge script (DECISIONS.md 305); off by default
    const val DIAG_LAYOUT_PROBE = "diag_layout_probe" // test: after a tap, one read of the page's animation and layout numbers (DECISIONS.md 306); off by default
    const val DIAG_PAGE_INSETS = "diag_page_insets" // the page view gets no bar, keyboard or cutout insets, the screens pad for them (DECISIONS.md 307); a test, off by default (true = none); restart app
    const val DIAG_RAW_INSETS = "diag_raw_insets" // test: the page view's answer to a read of the window's raw insets is the cleared copy (DECISIONS.md 310); off by default; page loads after the change
    const val DIAG_PAD_INSETS = "diag_pad_insets" // test: the views that pad for the bars and the keyboard pass on zero bar, keyboard and cutout insets to the page below them (DECISIONS.md 311); off by default; restart app
    const val WINDOW_BELOW_BARS = "window_below_bars" // DECISIONS.md 314: the main and app windows opt out of edge to edge (Android 15 only); on unless switched off; restart app
    private const val TEST_PRESET = 3

    // DECISIONS.md 310: once per preset number the test switches are set for the trace test of the menu bug (the probe on; the other tests off), so the owner only loads the page, opens the menu and saves the trace.
    fun applyTestPreset(context: Context) {
        if (getInt(context, "test_preset", 0) >= TEST_PRESET) return
        store(context).edit()
            .putBoolean(DIAG_NO_PAGE_SCRIPTS, false)
            .putBoolean(DIAG_PLAIN_LAYOUT, false)
            .putBoolean(DIAG_ONE_WINDOW, false)
            .putBoolean(DIAG_LAYOUT_PROBE, true)
            .putBoolean(DIAG_PAGE_INSETS, false)
            .putBoolean(DIAG_RAW_INSETS, false)
            .putBoolean(DIAG_PAD_INSETS, false)
            .putInt("test_preset", TEST_PRESET)
            .apply()
    }
    const val DIAG_PLAIN_LAYOUT = "diag_plain_layout" // test: page views keep the engine's own layout settings (no wide viewport, overview or text auto-sizing); off by default; new views only
    const val DIAG_ONE_WINDOW = "diag_one_window" // test: page views do not support extra windows; off by default; new views only
    const val DIAG_YT_HIDING = "diag_youtube_hiding"
    // DECISIONS.md 283, 285: how two Google ad-check requests of a YouTube page are answered: 0 blocked (403), 1 answered empty and readable,
    // 2 let through (the default since 3.4.6). The key changed with the default, so a value stored by the test builds is not read.
    const val DIAG_YT_AD_CHECKS = "diag_yt_ad_checks_2"
    const val DIAG_YT_TIMERS = "diag_yt_timers"
    // DECISIONS.md 296: the delay shortener has three states: 0 off (default), 1 the two timers 5000 and 17000 ms with callback text
    // matched (the old switch, so a stored "on" reads as 1), 2 custom: two delays typed by the owner, matched by delay alone.
    const val DIAG_YT_TIMER_MODE = "diag_yt_timer_mode"
    const val DIAG_YT_TIMER_A = "diag_yt_timer_a"
    const val DIAG_YT_TIMER_B = "diag_yt_timer_b"
    const val YT_TIMER_A_DEFAULT = 5000
    const val YT_TIMER_B_DEFAULT = 17000
    const val DIAG_YT_FRESH = "diag_yt_fresh"
    const val DIAG_YT_SOUND = "diag_yt_sound"
    const val YT_AD_CHECKS_DEFAULT = 2

    private fun store(context: Context) = context.getSharedPreferences("ardour_options", Context.MODE_PRIVATE)

    // `default` applies until the user flips the switch; most switches start off.
    fun get(context: Context, key: String, default: Boolean = false): Boolean = store(context).getBoolean(key, default)

    fun set(context: Context, key: String, value: Boolean) = store(context).edit().putBoolean(key, value).apply()

    fun getInt(context: Context, key: String, default: Int): Int = store(context).getInt(key, default)

    fun setInt(context: Context, key: String, value: Int) = store(context).edit().putInt(key, value).apply()

    // DECISIONS.md 296: the YouTube start switches. Sound on start and fresh load per video are on until the owner switches them off.
    fun ytSound(context: Context): Boolean = get(context, DIAG_YT_SOUND, true)
    fun ytFresh(context: Context): Boolean = get(context, DIAG_YT_FRESH, true)
    fun ytTimerMode(context: Context): Int = getInt(context, DIAG_YT_TIMER_MODE, if (get(context, DIAG_YT_TIMERS)) 1 else 0).coerceIn(0, 2)
    fun ytTimerA(context: Context): Int = getInt(context, DIAG_YT_TIMER_A, YT_TIMER_A_DEFAULT).coerceIn(1000, 60000)
    fun ytTimerB(context: Context): Int = getInt(context, DIAG_YT_TIMER_B, YT_TIMER_B_DEFAULT).coerceIn(1000, 60000)

    fun stealthMode(context: Context): String =
        // The first design (208) was a switch kept under "stealth": left on, it counts as New Tab until a choice is made.
        store(context).getString(STEALTH_MODE, null) ?: if (store(context).getBoolean("stealth", false)) STEALTH_NEW else STEALTH_OFF

    fun getString(context: Context, key: String, default: String): String = store(context).getString(key, default) ?: default

    fun setString(context: Context, key: String, value: String) = store(context).edit().putString(key, value).apply()
}
