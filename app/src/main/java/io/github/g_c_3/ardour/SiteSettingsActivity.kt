package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.Activity
import android.os.Build
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

// Site settings (DECISIONS.md 189). With a host: that site's own choice for each permission and each kind of blocking, or
// Default. Without: the list of sites that hold choices of their own, with a search button and an info button for the filter
// lists' credit in the header (DECISIONS.md 193). The defaults themselves are in Settings.
class SiteSettingsActivity : Activity() {
    companion object {
        const val HOST = "host"
        const val ADS_STOPPED = "ads_stopped"
        const val TRACKERS_STOPPED = "trackers_stopped"
        const val FONTS_STOPPED = "fonts_stopped"
        const val COOKIES = "cookies"
        const val SECURE = "secure"
        const val SHIELD = "shield"
    }

    private val infoSheet = ConfirmSheet(this) { refreshBack() }
    private val picker = PickerSheet(this)
    private val preview by lazy { EffectPreview(this) }
    private var backCallback: Any? = null
    private var searchField: SearchField? = null
    private var siteCard: LinearLayout? = null
    private var nothingFound: TextView? = null
    private var allHosts: List<String> = emptyList()

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val host = intent.getStringExtra(HOST)
        val pad = Ui.dp(this, 20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        val header = PageHeader(this, host ?: "Site settings") { finish() }
        if (host == null) {
            header.addInfo {
                infoSheet.showInfo("Ad and tracker lists", "EasyList and EasyPrivacy by The EasyList authors, CC BY-SA 3.0.")
            }
            val field = SearchField(this, { renderSites(it) }, { header.foldTitle(it) }, { refreshBack() }, "Search sites")
            searchField = field
            header.attach(field)
        }
        column.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)).apply { bottomMargin = Ui.dp(this@SiteSettingsActivity, 4) },
        )
        if (host != null) siteBody(column, host) else listBody(column)
        val scroll = ScrollView(this).apply {
            id = 0x00A4D002
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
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

    // Coming back from a site's screen, the list shows its choices as they are now.
    override fun onRestart() {
        super.onRestart()
        if (intent.getStringExtra(HOST) == null) recreate()
    }

    // Back closes an open dashboard first (its own callback from Android 13), then an explanation card, then an unfolded search.
    // From Android 13 a registered callback is needed for the last two (DECISIONS.md 193).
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

    private fun siteBody(column: LinearLayout, host: String) {
        val show = { title: String, info: String -> infoSheet.showInfo(title, info) }
        // In a Shield tab every change stays in memory for the Shield session (DECISIONS.md 191).
        val session = intent.getBooleanExtra(SHIELD, false)
        if (session) {
            column.addView(
                Ui.body(this, "Shield Mode: changes here last only while Shield Mode lasts. Nothing is saved.").apply {
                    setTextColor(Ui.EMBER)
                    setPadding(Ui.dp(this@SiteSettingsActivity, 4), 0, Ui.dp(this@SiteSettingsActivity, 4), Ui.dp(this@SiteSettingsActivity, 8))
                },
            )
        }
        val wide = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Site info (DECISIONS.md 259): only when the screen is opened from a page, so there are counts to show.
        if (intent.getIntExtra(ADS_STOPPED, -1) >= 0) {
            column.addView(Ui.sectionLabel(this, "Site info"))
            column.addView(Ui.card(this).apply { SiteSettingsUi.addInfoRows(this@SiteSettingsActivity, this, intent, show) }, wide)
            column.addView(
                Ui.body(this, "Counts are for this page so far. Changes below apply when the page loads again.").apply {
                    setPadding(Ui.dp(this@SiteSettingsActivity, 4), Ui.dp(this@SiteSettingsActivity, 10), Ui.dp(this@SiteSettingsActivity, 4), 0)
                },
            )
        }
        column.addView(Ui.sectionLabel(this, "Permissions"))
        column.addView(
            Ui.card(this).apply { SiteSettingsUi.addPermissionRows(this@SiteSettingsActivity, picker, this, host, session, show) },
            wide,
        )
        column.addView(Ui.sectionLabel(this, "Blocking"))
        column.addView(
            Ui.card(this).apply { SiteSettingsUi.addBlockerRows(this@SiteSettingsActivity, picker, this, host, session, false, show) },
            wide,
        )
        column.addView(Ui.sectionLabel(this, "Data saver"))
        column.addView(
            Ui.card(this).apply { SiteSettingsUi.addSaverRows(this@SiteSettingsActivity, picker, this, host, session, false, show) },
            wide,
        )
        column.addView(Ui.sectionLabel(this, "Cookies"))
        column.addView(
            Ui.card(this).apply { SiteSettingsUi.addCookieRow(this@SiteSettingsActivity, picker, this, host, session, show) },
            wide,
        )
        column.addView(Ui.sectionLabel(this, "Display"))
        column.addView(
            Ui.card(this).apply {
                SiteSettingsUi.addEffectRow(
                    this@SiteSettingsActivity, this, host, session, SiteRules.TWILIGHT, "Twilight",
                    "A warm orange tint over this site's pages. Slide to set how strong it is: 0% is off. The arrow at the end is dim while the site follows the app's value; it lights when you move the slider, and a tap returns the site to the app's value.",
                    preview, show,
                )
                addView(Ui.divider(this@SiteSettingsActivity))
                SiteSettingsUi.addEffectRow(
                    this@SiteSettingsActivity, this, host, session, SiteRules.NIGHT, "Night mode",
                    "Dims the whole screen while this site shows. Slide to set how dark: 0% is off. The arrow at the end is dim while the site follows the app's value; it lights when you move the slider, and a tap returns the site to the app's value.",
                    preview, show,
                )
            },
            wide,
        )
        column.addView(
            Ui.pillButton(this, "Use defaults for this site").apply {
                setOnClickListener {
                    SiteRules.clearSite(this@SiteSettingsActivity, host, session)
                    recreate()
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(this@SiteSettingsActivity, 18)
                gravity = Gravity.CENTER_HORIZONTAL
            },
        )
    }

    private fun listBody(column: LinearLayout) {
        allHosts = SiteRules.sitesWithRules(this)
        column.addView(Ui.sectionLabel(this, "Sites with their own choices"))
        if (allHosts.isEmpty()) {
            column.addView(
                Ui.body(this, "No site has its own choices yet. Open a page and choose Site settings in the menu, or swipe up on the address bar.").apply {
                    setPadding(Ui.dp(this@SiteSettingsActivity, 4), Ui.dp(this@SiteSettingsActivity, 8), Ui.dp(this@SiteSettingsActivity, 4), 0)
                },
            )
            return
        }
        val card = Ui.card(this)
        siteCard = card
        column.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        nothingFound = Ui.body(this, "Nothing found.").apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, Ui.dp(this@SiteSettingsActivity, 24), 0, 0)
        }
        column.addView(nothingFound, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        renderSites("")
    }

    // The sites whose name holds every word typed; all of them when the search is empty.
    private fun renderSites(raw: String) {
        val card = siteCard ?: return
        val words = raw.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val shown = allHosts.filter { h -> words.all { it in h.lowercase() } }
        card.removeAllViews()
        shown.forEachIndexed { i, h ->
            if (i > 0) card.addView(Ui.divider(this))
            card.addView(
                TextView(this).apply {
                    text = h
                    textSize = 16f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(Ui.INK)
                    setPadding(0, Ui.dp(this@SiteSettingsActivity, 12), 0, Ui.dp(this@SiteSettingsActivity, 12))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { startActivity(android.content.Intent(this@SiteSettingsActivity, SiteSettingsActivity::class.java).putExtra(HOST, h)) }
                },
            )
        }
        card.visibility = if (shown.isEmpty()) View.GONE else View.VISIBLE
        nothingFound?.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }
}
