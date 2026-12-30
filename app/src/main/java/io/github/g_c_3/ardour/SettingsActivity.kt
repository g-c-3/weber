package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class SettingsActivity : Activity() {
    private companion object {
        const val REQUEST_DEFAULT_BROWSER = 71
    }

    private var awaitingDefaults = false
    private val preview by lazy { EffectPreview(this) }
    private val infoSheet = ConfirmSheet(this) { refreshBack() }
    private val picker = PickerSheet(this)
    private var backCallback: Any? = null
    private var searchField: SearchField? = null

    // Leaving Settings by Back or the header clears the flag; the system ending it (the icon of Ardour opened again) does not.
    override fun finish() {
        Screens.settingsOpen = false
        super.finish()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Screens.settingsOpen = true
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val pad = Ui.dp(this, 20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        val header = PageHeader(this, "Settings") { finish() }
        var filter: SettingsFilter? = null
        val field = SearchField(this, { filter?.update(it) }, { header.foldTitle(it) }, { refreshBack() })
        searchField = field
        header.attach(field)
        column.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)).apply {
            bottomMargin = Ui.dp(this@SettingsActivity, 4)
        })
        val firstGroup = column.childCount
        column.addView(Ui.sectionLabel(this, "About"))
        // Version row with the update button beside it (sideload build only); the line under it becomes the download bar.
        // Padding gives the button's glow room inside the slot.
        val updateSlot = FrameLayout(this).apply {
            clipChildren = false
            setPadding(Ui.dp(this@SettingsActivity, 6), Ui.dp(this@SettingsActivity, 6), Ui.dp(this@SettingsActivity, 6), Ui.dp(this@SettingsActivity, 6))
        }
        val divider = ProgressDivider(this)
        val versionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(versionRow("Ardour version", appVersion(), null), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(updateSlot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = Ui.dp(this@SettingsActivity, 12)
            })
        }
        val about = Ui.card(this).apply {
            addView(versionRow)
            addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this@SettingsActivity, 8)))
            addView(webViewRow())
        }
        UpdateFeature.attach(this, updateSlot, divider, appVersion())
        column.addView(about, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(Ui.sectionLabel(this, "Browsing"))
        val browsing = Ui.card(this).apply {
            addView(searchEngineRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(homepageRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(appLinksRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Pull to refresh", "Pull a page down from its top to reload it.", Prefs.PULL))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Show full address", "Shows the whole web address in the bar instead of only the site name.", Prefs.FULL_URL))
            addView(Ui.divider(this@SettingsActivity))
            addView(addressModeRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Fade pages in", "A new page fades in when it first appears. Follows the phone's animation setting.", Prefs.FADE_PAGES, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Save files", "When a page offers a file, a card asks first, then the phone's own downloader saves it to the Downloads folder with Ardour's sign-in for that page. A file saved from a Shield or Stealth tab stays in Downloads: Ardour does not delete it. A file the page makes itself is read from the page and saved too.", Prefs.DOWNLOADS, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(clearDownloadsRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(keepWorkingRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(backgroundNoteRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Darker pages", "Darkens pages that have no dark look of their own, whatever Ardour's theme is. Open pages reload when you change it. Some pages may look odd.", Prefs.DARK_PAGES))
            addView(Ui.divider(this@SettingsActivity))
            addView(effectRow("Twilight", "A warm orange tint over pages, easier on the eyes at night. Slide to set how strong it is: 0% is off, 100% is the deepest tint. The screen shows a preview while you slide. A site can have its own value in its site settings.", Prefs.TWILIGHT_PCT))
            addView(Ui.divider(this@SettingsActivity))
            addView(effectRow("Night mode", "Dims the whole screen while a page shows, so it is gentler in the dark. Slide to set how dark: 0% is off, 100% is almost black. The screen shows a preview while you slide. A site can have its own value in its site settings.", Prefs.NIGHT_PCT))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Force zoom", "Pinch to zoom on sites that block it. Applies to pages you open next.", Prefs.FORCE_ZOOM))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Wrap text when zoomed", "Pinch changes the text size and fits it to the screen width instead of scaling the page. Replaces force zoom.", Prefs.WRAP))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Third-party cookies", "Lets content embedded in a page, such as ads and sign-in frames, set cookies. This also lets those sites recognise you across the pages that embed them. Off by default; some sites need them to work. Applies to pages you open next.", Prefs.THIRD_PARTY))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Privacy signals", "Tells sites not to track or sell your data: Do Not Track and Global Privacy Control. Every page can read the flags; pages Ardour itself opens (typed, Home, search, reload) also carry them as a header. A link you tap inside a page carries no header. Sites may ignore the signals. Open pages read it after you reload them.", Prefs.PRIVACY_SIGNAL))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Clean tapped links", "A link you tap loses known tracking parameters, such as utm_source or fbclid, before the page loads. Only tapped links change; typed addresses, redirects and forms do not. A site that needs one of them may look different. On by default.", Prefs.CLEAN_LINKS, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Icon from the desktop page", "When you open Add to home screen on a page that offers no large icon, Ardour loads that site’s desktop front page once, out of sight and with your sign-in, only to find its icon. Bookmark icons use it too. Nothing else on that page is loaded. On by default.", Prefs.PIN_DESKTOP, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(restoreTabsRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(closeOldRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(tabSleepRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(historyKeepRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(historySavesRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(historyTimesRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(exitDeleteRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Hide phone details", "Sites see a plain Android 10 with the letter K and a Chrome-style agent, not your phone's model, its firmware build or the WebView marker. Some sites that ask for your exact model may look different. Open pages change when they load again. On by default.", Prefs.HIDE_DEVICE, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Trim language list", "Pages that read your list of languages see only the main one, so the list does not single you out. A page's own script is changed; the language header the engine sends with every request is not. Open pages change when they load again. Off by default.", Prefs.TRIM_LANGUAGES))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Share from pages", "Lets a page open your phone's share sheet when you tap its share button. The page only asks: you pick where it goes, and nothing is sent until you do. Sites that offer a share button then use it instead of a copy link. Open pages change when they load again. On by default.", Prefs.WEB_SHARE, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Read aloud for pages", "Lets a page read text aloud through your phone's speech service, after you have tapped the page. Reading stops when the page changes or the app leaves the screen. Ardour sends nothing itself; the phone's speech service does the speaking and may use the network for some voices, which Ardour does not control. Pages see one voice named Default. Open pages change when they load again. On by default.", Prefs.WEB_SPEECH, true))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Install prompt for web apps", "Pages that offer to be installed as an app show their install button, which Ardour answers by pinning the page to your home screen (Menu > Pin to home does the same). Ardour only tells a page that it can be pinned and reads nothing from it; Android asks you to confirm each pin. Not in Shield Mode. Open pages change when they load again. Off by default.", Prefs.INSTALL_PROMPT, false))
        }
        column.addView(browsing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(Ui.sectionLabel(this, "Site settings"))
        column.addView(SiteSettingsUi.globalCard(this, picker) { title, info -> infoSheet.showInfo(title, info) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(Ui.sectionLabel(this, "Tabs"))
        val widthRow = sizeRow("Tab header width", "How wide the tabs of the top bar tab header are: XS, S, M or L. S is the default. On a landscape screen the tabs are wider still. Works while the top bar tab header is on.", Prefs.TAB_WIDTH)
        val heightRow = sizeRow("Tab header height", "How tall the tabs of the top bar tab header are: XS, S, M or L. S is the default. A taller header leaves less of the page. Works while the top bar tab header is on.", Prefs.TAB_HEIGHT)
        // The two size rows only work while the top bar tab header is on.
        fun gateSizes(on: Boolean) {
            for (r in listOf(widthRow, heightRow)) {
                r.alpha = if (on) 1f else 0.4f
                (r.tag as? StepSlider)?.isEnabled = on
            }
        }
        column.addView(Ui.card(this).apply {
            addView(maxTabsRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Top bar tab header", "Shows your open tabs in a header above the address bar. Swipe it sideways and tap a tab to switch. After 3 seconds without a pick it glides back to the open tab. It takes some of the page height. Off by default.", Prefs.TOP_TABS) { gateSizes(it) })
            addView(Ui.divider(this@SettingsActivity))
            addView(widthRow)
            addView(Ui.divider(this@SettingsActivity))
            addView(heightRow)
            addView(Ui.divider(this@SettingsActivity))
            addView(tabPullRow())
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gateSizes(Prefs.get(this, Prefs.TOP_TABS, false))
        column.addView(Ui.sectionLabel(this, "Shield Mode"))
        column.addView(Ui.card(this).apply {
            addView(leaveChoiceRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Delete when the app closes", "While Shield Mode is on, closing the app deletes what the Shield Mode session added, as Delete all does. If Android ends the app without telling it, the deletion runs the next time Ardour opens. While this switch and Shield Mode are both on, the list of sites opened in Shield Mode (addresses of sites and cookie names, no passwords or page content) is kept in the app's private storage until the deletion has run. Off by default.", Prefs.PRIVATE_CLOSE))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Delete all also removes earlier sign-ins", "Delete all, when leaving Shield Mode or closing the app, then removes every cookie and all saved data of the sites opened in the session, sign-ins you already had included. You are signed out of those sites on this phone.", Prefs.DELETE_ALL_SIGNINS))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Quick Sweep also removes earlier sign-ins", "A long press on the shield sweeps the open page's site at once, Shield Mode on or off. Off: it removes only what the site added since you first opened it in this app run. On: every cookie and all saved data of the site, sign-ins included.", Prefs.QUICK_CLEAN_SIGNINS))
            addView(Ui.divider(this@SettingsActivity))
            addView(stealthRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Allow screenshots in Shield Mode", "While Shield Mode is on, screenshots, screen recordings and casting show nothing. Turn this on to allow them. Off by default; Shield Mode off is never blocked.", Prefs.SHIELD_SHOTS))
            addView(Ui.divider(this@SettingsActivity))
            addView(switchRow("Shield tab preview", "Show the page picture of Shield tabs in the tab list. Off: they show no picture, and none is taken while Shield Mode is on. Pictures stay in memory only and are gone when the app closes. Off by default.", Prefs.SHIELD_PREVIEW))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(Ui.sectionLabel(this, "Appearance"))
        column.addView(Ui.card(this).apply {
            addView(themeChoiceRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(toneChoiceRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(iconRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(textSizeRow())
            addView(Ui.divider(this@SettingsActivity))
            addView(rotationRow())
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(bottomRow(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 20)
        })

        val nothingFound = Ui.body(this, "Nothing found.").apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, Ui.dp(this@SettingsActivity, 32), 0, Ui.dp(this@SettingsActivity, 8))
        }
        filter = SettingsFilter(column, firstGroup, column.childCount, nothingFound)
        column.addView(nothingFound)
        // Keep the search field from taking focus when the page opens.
        column.isFocusableInTouchMode = true

        val scroll = ScrollView(this).apply {
            // A fixed id lets the system keep the scroll position when the page is built again for a theme change.
            id = 0x00A4D001
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Edge to edge at target SDK 36: keep content clear of the system bars.
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom,
                )
                insets
            }
        }
        // The preview of Twilight and Night mode lies over the scrolling page (DECISIONS.md 210).
        val frame = FrameLayout(this).apply {
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(frame)
        Ui.styleWindow(window)
        if (savedInstanceState == null) Ui.enter((0 until column.childCount).map { column.getChildAt(it) })
    }

    // One line of three buttons (DECISIONS.md 179): Default App (not shown once Ardour holds the role), Ardour (the help page)
    // and Diagnostics, whose info button explains what it holds.
    private fun bottomRow(): View {
        val ctx = this
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
        }
        fun add(v: View) = row.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (row.childCount > 0) marginStart = Ui.dp(ctx, 8)
        })
        defaultBrowserButton()?.let { add(it) }
        add(rowButton("Ardour") { startActivity(Intent(ctx, HelpActivity::class.java)) })
        add(diagnosticsButton())
        return row
    }

    private fun rowButton(text: String, onTap: () -> Unit): View = Ui.secondaryButton(this, text).apply {
        textSize = 13f
        gravity = Gravity.CENTER
        // As high as the segments of "When leaving Shield Mode" (36 dp).
        minHeight = Ui.dp(this@SettingsActivity, 36)
        setPadding(Ui.dp(this@SettingsActivity, 6), 0, Ui.dp(this@SettingsActivity, 6), 0)
        setOnClickListener { onTap() }
    }

    // The title centred in the button, no chevron and no info mark (DECISIONS.md 180, 193, 194).
    private fun diagnosticsButton(): View {
        val ctx = this
        val group = TextView(ctx).apply {
            text = "Diagnostics"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
            includeFontPadding = false
        }
        return FrameLayout(ctx).apply {
            minimumHeight = Ui.dp(ctx, 36)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(ctx, 28).toFloat()
                setStroke(Ui.dp(ctx, 1), Ui.LINE)
            }
            isClickable = true
            isFocusable = true
            contentDescription = "Diagnostics"
            setOnClickListener { startActivity(Intent(ctx, DiagnosticsActivity::class.java)) }
            Ui.springPress(this)
            addView(group, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
    }

    // Default browser: the system role dialog where Android shows it, otherwise the phone's Default apps screen.
    // Ardour changes nothing itself (DECISIONS.md 54). Only the button is shown, and not once Ardour already holds the role.
    private fun defaultBrowserButton(): View? {
        val roles = getSystemService(RoleManager::class.java)
        val available = roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)
        if (available && roles.isRoleHeld(RoleManager.ROLE_BROWSER)) return null
        return rowButton("Default App") { if (available) requestRole(roles) else openDefaultApps() }
    }

    @Suppress("DEPRECATION")
    private fun requestRole(roles: RoleManager) {
        try {
            startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), REQUEST_DEFAULT_BROWSER)
        } catch (_: ActivityNotFoundException) {
            openDefaultApps()
        }
    }

    private fun openDefaultApps() {
        awaitingDefaults = true
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                awaitingDefaults = false
            }
        }
    }

    // Back from the phone's settings: redraw so the card shows the current state.
    override fun onResume() {
        super.onResume()
        SiteSettingsUi.refreshReport(this)
        backgroundNoteButton?.text = backgroundNoteLabel()
        if (awaitingDefaults) {
            awaitingDefaults = false
            recreate()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_DEFAULT_BROWSER) recreate()
    }

    // Keep working when minimised (DECISIONS.md 370): how long after leaving.
    private fun keepWorkingRow(): View = PickerRow.build(
        this, picker, "Keep working when minimised",
        "When you leave Ardour while a page is loading, or soon after choosing files to upload, it keeps running so the load or upload can finish, for at most this long. A load that ends sooner stops it sooner. A page cannot say when an upload ends, so after choosing files it runs for the whole time.",
        "After you leave Ardour.",
        listOf(
            PickOption("5", "5 min", "Enough for most loads and small uploads."),
            PickOption("10", "10 min", "For larger uploads."),
            PickOption("15", "15 min", "For large uploads."),
            PickOption("30", "30 min", "For very large uploads."),
            PickOption("0", "Off", "Android may pause Ardour soon after you leave."),
        ),
        Prefs.keepFor(this),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("5 min", "10 min", "15 min", "30 min", "Off")),
    ) { Prefs.setString(this, Prefs.KEEP_FOR, it) }

    private var backgroundNoteButton: TextView? = null

    private fun backgroundNoteLabel() = if (BackgroundService.notificationShown(this)) "Shown" else "Hidden"

    // The notification of the row above: only the phone's own settings can hide it (DECISIONS.md 370).
    private fun backgroundNoteRow(): View = LinearLayout(this).apply {
        val ctx = this@SettingsActivity
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
        val button = TextView(ctx).apply {
            text = backgroundNoteLabel()
            textSize = 14f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            minWidth = PickerRow.width(ctx, listOf("Shown", "Hidden"))
            isClickable = true
            isFocusable = true
        }
        Ui.choiceLook(ctx, button, true)
        button.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        Ui.springPress(button)
        button.setOnClickListener { BackgroundService.openNotificationSettings(ctx) }
        backgroundNoteButton = button
        addView(
            PickerRow.titleLine(ctx, "Background notification", "Android shows a notification whenever an app keeps working in the background, and an app cannot remove it. You can: tap the button and turn off Finishing in the background. Ardour keeps working, and download notifications stay. The phone may still list Ardour among its running apps.", ::showInfo),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // Search engine (DECISIONS.md 241): the default for every search, typed or spoken. The start page picker sets the same value.
    private fun clearDownloadsRow(): View = LinearLayout(this).apply {
        val ctx = this@SettingsActivity
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
        val button = TextView(ctx).apply {
            text = "Clear"
            textSize = 14f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER
            minWidth = PickerRow.width(ctx, listOf("Clear"))
            isClickable = true
            isFocusable = true
        }
        Ui.choiceLook(ctx, button, true)
        button.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        Ui.springPress(button)
        button.setOnClickListener {
            infoSheet.show("Clear the download list?", "Downloads then lists only what the phone's own downloader still holds. The files stay where they are.", "Clear", dangerConfirm = true) {
                DownloadLog.clearAll(ctx)
            }
        }
        addView(
            PickerRow.titleLine(ctx, "Clear download list", "Forgets which files Ardour saved and which rows you hid in Downloads. The files themselves stay; those saved to another folder leave the list.", ::showInfo),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun searchEngineRow(): View = PickerRow.build(
        this, picker, "Search engine",
        "The engine every search from the address bar and the start page goes to. Suggestions for Google, Brave Search and Ecosia come from DuckDuckGo. The start page's engine button changes the same choice.",
        "Where your searches go.",
        SearchEngines.all.map { PickOption(it.id, it.name, "Searches open on " + it.base.removePrefix("https://").substringBefore("/") + ".", it.name.removeSuffix(" Search")) },
        SearchEngines.default(this).id,
        ::showInfo,
        buttonWidth = PickerRow.width(this, SearchEngines.all.map { it.name.removeSuffix(" Search") }),
    ) { id ->
        SearchEngines.all.firstOrNull { it.id == id }?.let {
            SearchEngines.makeDefault(this, it)
            SearchEngines.use(it)
        }
    }

    // Homepage (DECISIONS.md 243): the start page, or an address typed in a card. Pick Own address again to change it.
    private fun homepageRow(): View {
        val now = Prefs.getString(this, Prefs.HOME_URL, "")
        // Read when the card opens, so it shows the address saved a moment ago.
        val where = {
            val saved = Prefs.getString(this, Prefs.HOME_URL, "")
            val kept = Prefs.getString(this, Prefs.HOME_OWN, "")
            if (saved.isNotEmpty()) "Now: " + UrlInput.display(saved) + "."
            else if (kept.isNotEmpty()) "The Ardour start page. Your address " + UrlInput.display(kept) + " is kept."
            else "The Ardour start page."
        }
        return PickerRow.build(
            this, picker, "Homepage",
            "What the Home button and a new tab open. Start page is Ardour's own start screen. Own address opens the web address you type. Shield tabs always open the start page. Pick Own address again to change the address.",
            where(),
            listOf(
                PickOption("start", "Start page", "Ardour's own start screen.", "Start page"),
                PickOption("own", "Own address", "Opens the address you type.", "Own address"),
            ),
            if (now.isEmpty()) "start" else "own",
            ::showInfo,
            buttonWidth = PickerRow.width(this, listOf("Start page", "Own address")),
            repick = true,
            introNow = where,
            gate = { value, commit ->
                val active = Prefs.getString(this, Prefs.HOME_URL, "")
                val kept = Prefs.getString(this, Prefs.HOME_OWN, "")
                if (value == "own" && active.isEmpty() && kept.isNotEmpty()) {
                    // Back from the start page: the address kept earlier is used again. Pick Own address once more to change it.
                    Prefs.setString(this, Prefs.HOME_URL, kept)
                    commit()
                } else if (value == "own") {
                    infoSheet.show("Homepage", "Type the address of the page to open.", "Save", field = active.ifEmpty { kept }) {
                        val address = UrlInput.resolve(infoSheet.fieldText)
                        if (address != null) {
                            Prefs.setString(this, Prefs.HOME_URL, address)
                            Prefs.setString(this, Prefs.HOME_OWN, address)
                            commit()
                        }
                    }
                } else {
                    // The start page: the address stays saved for the next time.
                    if (active.isNotEmpty()) Prefs.setString(this, Prefs.HOME_OWN, active)
                    Prefs.setString(this, Prefs.HOME_URL, "")
                    commit()
                }
            },
        ) { }
    }

    // Restore tabs (DECISIONS.md 253): whether the open tabs come back at the next start. Shield and Stealth tabs are never kept.
    private fun restoreTabsRow(): View = PickerRow.build(
        this, picker, "Restore tabs",
        "Whether the tabs you had open come back when Ardour starts again, also after Android closed it in the background. Always brings them back by itself. Ask shows a card first. Never keeps nothing. Only addresses and titles are kept, on this phone; Shield Mode and Stealth tabs are never kept.",
        "Tabs that come back at start.",
        listOf(
            PickOption(Prefs.RESTORE_ALWAYS, "Always", "Tabs come back by themselves."),
            PickOption(Prefs.RESTORE_ASK, "Ask", "Shows a card first."),
            PickOption(Prefs.RESTORE_NEVER, "Never", "Starts fresh. Nothing is kept."),
        ),
        Prefs.getString(this, Prefs.RESTORE_TABS, Prefs.RESTORE_ALWAYS),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Always", "Ask", "Never")),
    ) {
        Prefs.setString(this, Prefs.RESTORE_TABS, it)
        if (it == Prefs.RESTORE_NEVER) TabStore.clearSession(this)
    }

    // Sleep unused tabs (DECISIONS.md 333): a tab asleep has no page view, which frees memory; it loads again when opened.
    private fun tabSleepRow(): View = PickerRow.build(
        this, picker, "Sleep unused tabs",
        "Frees memory by ending the page of tabs you are not using. A sleeping tab stays in the list, dimmed with a moon, and its page loads again when you open it: text you typed and a video's position can be lost, you stay signed in. The open tab, a tab still loading, a tab being read aloud, and Shield Mode and Stealth tabs never sleep. Auto keeps a few tabs awake, as many as your phone's memory suits, and puts the rest to sleep, also when Android moves Ardour to its background apps, and after three hours unused. Off never puts a tab to sleep.",
        "Tabs put to sleep to save memory.",
        listOf(
            PickOption(Prefs.SLEEP_AUTO, "Auto", "A few tabs stay awake, as many as the phone's memory suits."),
            PickOption(Prefs.SLEEP_OFF, "Off", "No tab is put to sleep."),
            PickOption(Prefs.SLEEP_30M, "After 30 minutes", "A tab unused for half an hour sleeps."),
            PickOption(Prefs.SLEEP_KEEP3, "Keep 3 awake", "Only the 3 newest tabs stay awake."),
        ),
        Prefs.getString(this, Prefs.TAB_SLEEP, Prefs.SLEEP_AUTO),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Auto", "Off", "After 30 minutes", "Keep 3 awake")),
    ) { Prefs.setString(this, Prefs.TAB_SLEEP, it) }

    // Close old tabs (DECISIONS.md 254): a tab not opened for the chosen time is closed when the tabs come back at a start.
    private fun closeOldRow(): View = PickerRow.build(
        this, picker, "Close old tabs",
        "Closes tabs you have not opened for a while when Ardour starts and brings your tabs back. The tab you were last on is never closed, and Shield Mode and Stealth tabs are not affected. A closed tab is gone. It works with Restore tabs on Always or Ask.",
        "Tabs unused for a while.",
        listOf(
            PickOption("0", "Never", "No tab is closed for you."),
            PickOption("1", "1 day", "Closed after a day unused."),
            PickOption("3", "3 days", "Closed after three days unused."),
            PickOption("7", "1 week", "Closed after a week unused."),
            PickOption("14", "2 weeks", "Closed after two weeks unused."),
            PickOption("30", "1 month", "Closed after a month unused."),
        ),
        Prefs.getString(this, Prefs.CLOSE_OLD, "0"),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Never", "1 day", "3 days", "1 week", "2 weeks", "1 month")),
    ) { Prefs.setString(this, Prefs.CLOSE_OLD, it) }

    // Browsing history (DECISIONS.md 362): how long the list keeps a page.
    private fun historyKeepRow(): View = PickerRow.build(
        this, picker, "Keep history for",
        "Pages you visit in normal tabs are listed under History in the menu, only on your phone, up to 5,000. Older pages are deleted. Off saves nothing new; what is listed stays until you clear it. Shield Mode, Stealth and pinned apps are never listed.",
        "How long visited pages stay listed.",
        listOf(
            PickOption("90", "3 months", "Pages older than three months are deleted."),
            PickOption("30", "1 month", "Pages older than a month are deleted."),
            PickOption("7", "1 week", "Pages older than a week are deleted."),
            PickOption("0", "Off", "Nothing new is saved."),
        ),
        Prefs.getString(this, Prefs.HISTORY_KEEP, "90"),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("3 months", "1 month", "1 week", "Off")),
    ) {
        Prefs.setString(this, Prefs.HISTORY_KEEP, it)
        History.expireNow(applicationContext)
    }

    // What a new line of History holds (DECISIONS.md 386).
    private fun historySavesRow(): View = PickerRow.build(
        this, picker, "What History saves",
        "Full address keeps the page's address and title. Site only keeps just the site, so a tap on the line opens its front page. It changes new visits only; lines already listed stay as they are. The site's logo is kept either way.",
        "What a new line of History holds.",
        listOf(
            PickOption("full", "Full address", "The page and its title."),
            PickOption("site", "Site only", "Only the site name. No page, no title."),
        ),
        Prefs.getString(this, Prefs.HISTORY_SAVES, "full"),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Full address", "Site only")),
    ) {
        Prefs.setString(this, Prefs.HISTORY_SAVES, it)
        Trace.log("ACTION", "history saves=$it")
    }

    private fun historyTimesRow(): View = PickerRow.build(
        this, picker, "Times in History",
        "Date only keeps the day of a visit and no clock time. No date or time keeps neither: such pages sit in a No date group, between the days they were visited. Keep history for deletes them with the next dated day after them; until there is one, they stay until you clear them. It changes new visits only. A page you already have with a date keeps that line and gets a second one under No date. Under Date only, a page you visit again loses its earlier clock time for good.",
        "How much of the time of a visit is saved.",
        listOf(
            PickOption("0", "Date and time", "The day and the clock time."),
            PickOption("1", "Date only", "Under its day, no clock time."),
            PickOption("2", "No date or time", "Nothing about when is saved."),
        ),
        Prefs.getString(this, Prefs.HISTORY_TIMES, "0"),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Date and time", "Date only", "No date or time")),
    ) {
        Prefs.setString(this, Prefs.HISTORY_TIMES, it)
        Trace.log("ACTION", "history times=$it")
    }

    // Delete on exit (DECISIONS.md 252): what the app deletes for every site when it closes, normal tabs only.
    private fun exitDeleteRow(): View = PickerRow.build(
        this, picker, "Delete on exit",
        "What Ardour deletes for every site when you exit with a long press on the Home button, which closes the app. Cache: saved copies of pages and images; you stay signed in. Cache and data: also what sites store in the browser, so some sites forget their settings. Everything: also every cookie, so you are signed out of every site on this phone, and your history list. Closing the app any other way, or Android ending it in the background, deletes nothing: your tabs come back as they were. Shield Mode and Stealth keep their own rules.",
        "Deleted when you exit with a long press on Home.",
        listOf(
            PickOption(Prefs.EXIT_OFF, "Off", "Nothing is deleted."),
            PickOption(Prefs.EXIT_CACHE, "Cache", "Saved copies of pages and images. You stay signed in."),
            PickOption(Prefs.EXIT_DATA, "Cache and data", "Also what sites store in the browser. Some sites forget settings."),
            PickOption(Prefs.EXIT_ALL, "Everything", "Also every cookie and your history. You are signed out of every site."),
        ),
        Prefs.getString(this, Prefs.EXIT_DELETE, Prefs.EXIT_OFF),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Off", "Cache", "Cache and data", "Everything")),
    ) { Prefs.setString(this, Prefs.EXIT_DELETE, it) }

    // Open links in apps (DECISIONS.md 242): links that leave the page for another app, such as a store or an app's own scheme.
    private fun appLinksRow(): View = PickerRow.build(
        this, picker, "Open links in apps",
        "What happens when a link asks to open another app, such as an app's own link or a Play Store page. Always opens it. Ask shows a card first. Never keeps the link in Ardour and opens nothing. With Always, a tapped web link to another site also opens that site’s app when the phone is set to open such links in it (Android 11 and newer); YouTube and Shield Mode links stay in Ardour. With Ask or Never, web links load in Ardour.",
        "Links that open other apps.",
        listOf(
            PickOption(Prefs.APPS_ALWAYS, "Always", "Opens the other app at once."),
            PickOption(Prefs.APPS_ASK, "Ask", "Shows a card first."),
            PickOption(Prefs.APPS_NEVER, "Never", "Opens nothing."),
        ),
        Prefs.getString(this, Prefs.APP_LINKS, Prefs.APPS_ALWAYS),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("Always", "Ask", "Never")),
    ) { Prefs.setString(this, Prefs.APP_LINKS, it) }

    // Address bar behaviour (DECISIONS.md 194): what a tap on the bar does. The button is as wide as the site settings buttons.
    private fun addressModeRow(): View = PickerRow.build(
        this, picker, "Address bar behaviour",
        "Select: a tap shows the whole address from its start with all of it selected, so what you type replaces it. Edit: a tap puts the cursor after the site name.",
        "What a tap on the address bar does.",
        listOf(
            PickOption(Prefs.ADDRESS_SELECT, "Select", "Shows the whole address from its start, all selected. Type to replace it, or copy it."),
            PickOption(Prefs.ADDRESS_EDIT, "Edit", "Puts the cursor after the site name, ready to change the address."),
        ),
        Prefs.getString(this, Prefs.ADDRESS_MODE, Prefs.ADDRESS_DEFAULT),
        ::showInfo,
        buttonWidth = SiteSettingsUi.buttonWidth(this),
    ) { Prefs.setString(this, Prefs.ADDRESS_MODE, it) }

    // Tab list pull (DECISIONS.md 229): which end of the list a pull closes it from.
    private fun tabPullRow(): View = PickerRow.build(
        this, picker, "Tab preview pull",
        "Which end of the tab preview a pull closes it from. Top only: pull down from the top. Bottom only: pull up from the very end of the tabs. Both ends: either. Off: only Back and the buttons close it. A pull that starts on a button does nothing.",
        "Where a pull closes the tab preview.",
        listOf(
            PickOption(Prefs.TAB_PULL_OFF, "Off", "A pull does not close the tab preview."),
            PickOption(Prefs.TAB_PULL_TOP, "Top only", "Pull down while the list is at its top."),
            PickOption(Prefs.TAB_PULL_BOTTOM, "Bottom only", "Pull up while the list is at its very end."),
            PickOption(Prefs.TAB_PULL_BOTH, "Both ends", "Pull down at the top or up at the end."),
        ),
        Prefs.getString(this, Prefs.TAB_PULL, Prefs.TAB_PULL_BOTH),
        ::showInfo,
        buttonWidth = SiteSettingsUi.buttonWidth(this),
    ) { Prefs.setString(this, Prefs.TAB_PULL, it) }

    // Stealth (DECISIONS.md 208, 211): when Shield Mode runs in a separate session with no sign-ins.
    private fun stealthRow(): View = PickerRow.build(
        this, picker, "Stealth",
        "A Stealth session is like pure incognito: it starts with no cookies and no sign-ins, never reads or deletes your normal ones, and links opened from it stay in that session. It is deleted when its tab leaves Shield Mode or closes. Off: Shield Mode works as before. New Tab: only a Shield Mode started on a fresh start page. Enforced: Shield Mode started on any tab closes its page and opens a fresh start page in a Stealth session. Needs a recent WebView; without one, Shield Mode works as before.",
        "When Shield Mode runs as a separate session with no sign-ins.",
        listOf(
            PickOption(Prefs.STEALTH_OFF, "Off", "Shield Mode works as before: your sign-ins stay."),
            PickOption(Prefs.STEALTH_NEW, "New Tab", "Only when Shield Mode starts on a fresh start page. On a page, Shield Mode works as before."),
            PickOption(Prefs.STEALTH_ENFORCED, "Enforced", "On any tab: its page is closed and a fresh start page opens as a Stealth session."),
        ),
        Prefs.stealthMode(this),
        ::showInfo,
        buttonWidth = SiteSettingsUi.buttonWidth(this),
    ) { Prefs.setString(this, Prefs.STEALTH_MODE, it) }

    private fun showInfo(title: String, info: String) = infoSheet.showInfo(title, info)

    // The Theme and App icon buttons share one width, the width of "System" (DECISIONS.md 193).
    private fun themeButtonWidth() = PickerRow.width(this, listOf("System", "Light", "Dark"))

    // Appearance (DECISIONS.md 153, 192): the button reads the theme; the dashboard offers System, Light and Dark. System follows
    // the phone; Light and Dark are fixed. The screen is built again at once.
    private fun themeChoiceRow(): View = PickerRow.build(
        this, picker, "Theme",
        "System follows the phone's light or dark setting. Light and Dark stay as chosen. Pages that offer a dark version follow it; other pages are not recoloured. Changing it loads the open page again.",
        "How Ardour looks. Changing it loads the open page again.",
        listOf(
            PickOption(Prefs.THEME_SYSTEM, "System", "Follows the phone's light or dark setting."),
            PickOption(Prefs.THEME_LIGHT, "Light", "Always light."),
            PickOption(Prefs.THEME_DARK, "Dark", "Always dark."),
        ),
        Prefs.getString(this, Prefs.THEME, Prefs.THEME_SYSTEM),
        ::showInfo,
        buttonWidth = themeButtonWidth(),
    ) { key ->
        Prefs.setString(this, Prefs.THEME, key)
        recreate()
    }

    // Page text size (DECISIONS.md 235): applies to every open page at once and is the size Reset text size returns to.
    private fun textSizeRow(): View = PickerRow.build(
        this, picker, "Text size",
        "How large text is on pages. It applies to every open page and is the size the pinch text mode returns to. Some pages set their own text size and ignore it.",
        "The size of text on pages.",
        listOf("80", "90", "100", "110", "125", "150", "175", "200").map {
            PickOption(it, "$it%", if (it == "100") "The page's own size." else "Text at $it% of the page's own size.")
        },
        Prefs.getString(this, Prefs.TEXT_SIZE, "100"),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("100%", "200%")),
    ) { Prefs.setString(this, Prefs.TEXT_SIZE, it) }

    // Screen rotation (DECISIONS.md 235): the phone's own setting, or one fixed direction.
    private fun rotationRow(): View = PickerRow.build(
        this, picker, "Screen rotation",
        "System follows the phone's auto-rotate. Portrait and Landscape keep the screen in that direction whatever the phone's setting is.",
        "Which way the screen may turn.",
        listOf(
            PickOption(Prefs.ROTATION_SYSTEM, "System", "Follows the phone's auto-rotate."),
            PickOption(Prefs.ROTATION_PORTRAIT, "Portrait", "Always upright."),
            PickOption(Prefs.ROTATION_LANDSCAPE, "Landscape", "Always sideways."),
        ),
        Prefs.getString(this, Prefs.ROTATION, Prefs.ROTATION_SYSTEM),
        ::showInfo,
        buttonWidth = PickerRow.width(this, listOf("System", "Portrait", "Landscape")),
    ) { Prefs.setString(this, Prefs.ROTATION, it) }

    // Tone (DECISIONS.md 219): how soft the whole app is, from the phone's clock to the bottom edge. Pure is white in the light theme and
    // black in the dark one; the other three are softer and greyer, in both themes. The screen is built again at once.
    private fun toneChoiceRow(): View = PickerRow.build(
        this, picker, "Tone",
        "Softens the white or the black of the whole app, the start page and the bars from the clock at the top to the bottom edge, in both themes. Pure is white in the light theme and black in the dark one. Soft, Muted and Ash grow softer and greyer. Web pages keep their own colours.",
        "How soft the app's white or black is.",
        listOf(
            PickOption(Prefs.TONE_PURE, "Pure", "White in the light theme, black in the dark one."),
            PickOption(Prefs.TONE_SOFT, "Soft", "A little softer and greyer."),
            PickOption(Prefs.TONE_MUTED, "Muted", "Softer and greyer again."),
            PickOption(Prefs.TONE_ASH, "Ash", "The softest, greyest tone."),
        ),
        Prefs.getString(this, Prefs.TONE, Prefs.TONE_PURE),
        ::showInfo,
        buttonWidth = themeButtonWidth(),
    ) { key ->
        Prefs.setString(this, Prefs.TONE, key)
        recreate()
    }

    // What leaving Shield Mode does (DECISIONS.md 134, 136, 139, 192).
    private fun leaveChoiceRow(): View {
        val notes = listOf(
            Triple(Prefs.LEAVE_ASK, "Ask every time", "Switching Shield Mode off asks whether to delete what the Shield Mode session added."),
            Triple(Prefs.LEAVE_DELETE, "Delete always", "Switching Shield Mode off deletes the cookies, site data and cache the Shield Mode session added. Sign-ins you already had stay."),
            Triple(Prefs.LEAVE_KEEP, "Keep always", "Switching Shield Mode off keeps everything the Shield Mode session added."),
        )
        return PickerRow.build(
            this, picker, "When leaving Shield Mode",
            notes.joinToString("\n\n") { (_, name, note) -> "$name: $note" },
            "What happens to what a Shield Mode session added.",
            notes.map { (key, name, note) -> PickOption(key, name, note) },
            Prefs.getString(this, Prefs.PRIVATE_LEAVE, Prefs.LEAVE_KEEP),
            ::showInfo,
            buttonWidth = PickerRow.width(this, notes.map { it.second }),
        ) { Prefs.setString(this, Prefs.PRIVATE_LEAVE, it) }
    }

    // The app icon (DECISIONS.md 152, 192): the button reads Dark or Light. Android closes Ardour when its icon changes, so
    // a pick asks first and the tabs are saved on Proceed (DECISIONS.md 185); the notice and the result follow (DECISIONS.md 186).
    private fun iconRow(): View = PickerRow.build(
        this, picker, "App icon",
        "Dark: the dark icon. Light: the light (white) icon. You are asked first, and Ardour closes once to change it; your open tabs come back when you open it again. The launcher may take a moment, and may drop an icon you placed on the home screen: add it again from the app list.",
        "The icon on your home screen and in the app list.",
        listOf(
            PickOption("dark", "Dark", "The dark icon."),
            PickOption("light", "Light", "The light (white) icon."),
        ),
        if (Prefs.get(this, Prefs.ICON_DARK, true)) "dark" else "light",
        ::showInfo,
        buttonWidth = themeButtonWidth(),
        gate = { _, proceed ->
            infoSheet.show(
                "Change the app icon?",
                "To change its icon, Android has to close Ardour once. Your open tabs are saved first. Open Ardour again from its new icon and they are back, with their pages loading again. Shield tabs are not saved.",
                "Proceed",
            ) {
                TabStore.save(this@SettingsActivity)
                proceed()
            }
        },
    ) { value ->
        val toDark = value == "dark"
        Prefs.set(this, Prefs.ICON_DARK, toDark)
        val say = IconToast.show(this, toDark)
        val done = AppIcon.applyPending(this)
        say(if (done) "The icon is changed. Ardour closes once; your launcher may take a moment to show it." else "The phone did not accept the change. Try again.")
    }

    // A heading with its value centred under it; the optional info button sits beside the heading, as in the other rows.
    private fun versionRow(label: String, value: String, info: String?): View {
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply {
                    text = label
                    textSize = 16f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
                })
                addView(TextView(ctx).apply {
                    text = value
                    textSize = 14f
                    setTextColor(Ui.MUTED)
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, Ui.dp(ctx, 1), 0, 0)
                })
            })
            if (info != null) {
                addView(InfoButton(ctx).apply {
                    contentDescription = "About $label"
                    setOnClickListener { infoSheet.showInfo(label, info) }
                }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)).apply { topMargin = -Ui.dp(ctx, 4) })
            }
        }
    }

    // The WebView row shows the version; its info card names the package and what the component is.
    private fun webViewRow(): View {
        val full = EngineAdapter.webViewVersion(this) ?: "not found"
        val version = full.substringBefore(" (")
        val pack = full.substringAfter("(", "").removeSuffix(")")
        val info = (if (pack.isEmpty()) "" else "Package: $pack.\n\n") +
            "Ardour draws web pages with the Android System WebView installed on your phone; it has no engine of its own. Updating that component through the Play Store updates the engine."
        return versionRow("WebView version", version, info)
    }

    // A title with the info button beside it; the button opens the full explanation on a card.
    private fun titleLine(label: String, info: String, bottomDp: Int = 0): View {
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, Ui.dp(ctx, bottomDp))
            addView(TextView(ctx).apply {
                text = label
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Ui.INK)
            })
            addView(InfoButton(ctx).apply {
                contentDescription = "About $label"
                setOnClickListener { infoSheet.showInfo(label, info) }
            }, LinearLayout.LayoutParams(Ui.dp(ctx, 30), Ui.dp(ctx, 30)))
        }
    }

    // Maximum tabs (DECISIONS.md 181): a wheel from 1 to 26, 12 by default.
    private fun maxTabsRow(): View {
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
            addView(titleLine("Maximum tabs", "The most tabs that can be open at once, from 1 to 26. Slide the wheel sideways to choose. A new tab past the limit is refused with a notice; tabs already open stay open. 12 by default."), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(NumberWheel(ctx, 1, 26, Prefs.getInt(ctx, Prefs.TAB_MAX, 12)) { Prefs.setInt(ctx, Prefs.TAB_MAX, it) })
        }
    }

    // One line: the title with its info button, a four-stop slider (XS, S, M, L) and its value at the end. Stored as the stop's number.
    private fun sizeRow(label: String, info: String, key: String): View {
        val ctx = this
        val start = Prefs.getInt(ctx, key, 1).coerceIn(0, 3)
        val titleWidth = TextView(ctx).run {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.measureText("Tab header height").toInt() + Ui.dp(ctx, 30)
        }
        val value = TextView(ctx).apply {
            text = TabSizes.labels[start]
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.EMBER)
            gravity = Gravity.CENTER
            minWidth = Ui.dp(ctx, 28)
        }
        val slider = StepSlider(ctx, TabSizes.labels, start, compact = true, onMove = { value.text = TabSizes.labels[it] }) {
            value.text = TabSizes.labels[it]
            Prefs.setInt(ctx, key, it)
        }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
            tag = slider
            // Both rows give their title the width of the longer one, so the sliders start and end at the same places.
            addView(titleLine(label, info), LinearLayout.LayoutParams(titleWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 4) })
            addView(value)
        }
    }

    // Twilight or Night mode on one line: the title with its info button, a slider from 0% to 100% that moves smoothly to any
    // percent, and the value at the end (DECISIONS.md 209, 210). 0% is off. While it moves, the screen previews both effects.
    private fun effectRow(label: String, info: String, key: String): View {
        val ctx = this
        val start = Prefs.getInt(ctx, key, 0).coerceIn(0, 100)
        val titleWidth = TextView(ctx).run {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.measureText("Night mode").toInt() + Ui.dp(ctx, 30)
        }
        val value = TextView(ctx).apply {
            text = "$start%"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.EMBER)
            gravity = Gravity.CENTER
            minWidth = Ui.dp(ctx, 40)
        }
        val slider = PercentSlider(
            ctx, start,
            onMove = {
                value.text = "$it%"
                if (key == Prefs.TWILIGHT_PCT) preview.moveTwilight(it) else preview.moveNight(it)
            },
            onTouch = { down ->
                if (down) preview.begin(Prefs.getInt(ctx, Prefs.TWILIGHT_PCT, 0), Prefs.getInt(ctx, Prefs.NIGHT_PCT, 0)) else preview.end()
            },
        ) { Prefs.setInt(ctx, key, it) }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
            addView(titleLine(label, info), LinearLayout.LayoutParams(titleWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 4) })
            addView(value)
        }
    }

    // One option: title and info button on the left, a switch on the right; a tap anywhere else on the row flips it.
    // `gate`, when given, decides whether the switch flips: it gets the new value and a function that does the flip.
    private fun switchRow(label: String, note: String, key: String, default: Boolean = false, gate: ((Boolean, () -> Unit) -> Unit)? = null, onChange: ((Boolean) -> Unit)? = null): View {
        val ctx = this
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3))
            isClickable = true
            isFocusable = true
        }
        val switch = ToggleSwitch(ctx, Prefs.get(ctx, key, default))
        row.addView(titleLine(label, note), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(switch, LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 22)).apply { marginStart = Ui.dp(ctx, 12) })
        val flip: () -> Unit = {
            switch.on = !switch.on
            Prefs.set(ctx, key, switch.on)
            onChange?.invoke(switch.on)
        }
        row.setOnClickListener { if (gate != null) gate(!switch.on, flip) else flip() }
        return row
    }

    // Back closes an open explanation card first, then an unfolded search; Android 13 and newer need a registered callback for that.
    private fun refreshBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val needed = infoSheet.showing || searchField?.isOpen == true
        if (needed && backCallback == null) registerBack() else if (!needed && backCallback != null) unregisterBack()
    }

    private fun handleBack(): Boolean {
        if (picker.showing) {
            picker.dismiss()
            return true
        }
        if (infoSheet.showing) {
            infoSheet.dismiss()
            return true
        }
        if (searchField?.isOpen == true) {
            searchField?.fold()
            return true
        }
        return false
    }

    @TargetApi(33)
    private fun registerBack() {
        val callback = OnBackInvokedCallback { handleBack() }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        backCallback = callback
    }

    @TargetApi(33)
    private fun unregisterBack() {
        (backCallback as? OnBackInvokedCallback)?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        backCallback = null
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (!handleBack()) super.onBackPressed()
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
}
