package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Site settings (DECISIONS.md 189). With a host: that site's own choice for each permission and each kind of blocking, or
// Default. Without: the list of sites that hold choices of their own. The defaults themselves are in Settings.
class SiteSettingsActivity : Activity() {
    companion object {
        const val HOST = "host"
        const val ADS_STOPPED = "ads_stopped"
        const val TRACKERS_STOPPED = "trackers_stopped"
        const val SHIELD = "shield"
    }

    private val infoSheet = ConfirmSheet(this) { }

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
        column.addView(
            PageHeader(this, host ?: "Site settings") { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)).apply { bottomMargin = Ui.dp(this@SiteSettingsActivity, 4) },
        )
        if (host != null) siteBody(column, host) else listBody(column)
        column.addView(
            Ui.body(this, "Ad and tracker lists: EasyList and EasyPrivacy by The EasyList authors, CC BY-SA 3.0.").apply {
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(this@SiteSettingsActivity, 24), 0, 0)
            },
        )
        val scroll = ScrollView(this).apply {
            id = 0x00A4D002
            isVerticalScrollBarEnabled = false
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(scroll)
        Ui.styleWindow(window)
        if (savedInstanceState == null) Ui.enter((0 until column.childCount).map { column.getChildAt(it) })
    }

    // Coming back from a site's screen, the list shows its choices as they are now.
    override fun onRestart() {
        super.onRestart()
        if (intent.getStringExtra(HOST) == null) recreate()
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
        val levelOptions = listOf("" to "Default") + SiteRules.LEVEL_VALUES.map { it to SiteRules.levelLabel(it) }
        val blockOptions = listOf("" to "Default", SiteRules.ON to "On", SiteRules.OFF to "Off")
        column.addView(Ui.sectionLabel(this, "Permissions"))
        column.addView(
            Ui.card(this).apply {
                SiteSettingsUi.permissionRows(
                    this@SiteSettingsActivity, this, SiteRules.PERMISSIONS,
                    listOf("", SiteRules.ASK, SiteRules.ALLOW, SiteRules.BLOCK), listOf("Default", "Ask", "Allow", "Block"),
                    { SiteRules.siteChoice(this@SiteSettingsActivity, host, it) ?: "" }, show,
                ) { name, value -> SiteRules.setSite(this@SiteSettingsActivity, host, name, value.ifEmpty { null }, session) }
            },
            wide,
        )
        column.addView(Ui.sectionLabel(this, "Blocking"))
        column.addView(
            Ui.card(this).apply {
                listOf(SiteRules.ADS, SiteRules.ADS_LEVEL, SiteRules.TRACKERS, SiteRules.TRACKERS_LEVEL).forEachIndexed { i, name ->
                    if (i > 0) addView(Ui.divider(this@SiteSettingsActivity))
                    addView(
                        SiteSettingsUi.choiceRow(
                            this@SiteSettingsActivity,
                            SiteRules.label(name),
                            SiteRules.note(name),
                            if (name in SiteRules.LEVELS) levelOptions else blockOptions,
                            SiteRules.siteChoice(this@SiteSettingsActivity, host, name) ?: "",
                            show,
                        ) { SiteRules.setSite(this@SiteSettingsActivity, host, name, it.ifEmpty { null }, session) },
                    )
                }
            },
            wide,
        )
        val ads = intent.getIntExtra(ADS_STOPPED, -1)
        if (ads >= 0) {
            val trackers = intent.getIntExtra(TRACKERS_STOPPED, 0)
            column.addView(
                Ui.body(this, "Stopped on this page so far: $ads from ad servers, $trackers from trackers. Changes apply when the page loads again.").apply {
                    setPadding(Ui.dp(this@SiteSettingsActivity, 4), Ui.dp(this@SiteSettingsActivity, 14), Ui.dp(this@SiteSettingsActivity, 4), 0)
                },
            )
        }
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
        val hosts = SiteRules.sitesWithRules(this)
        column.addView(Ui.sectionLabel(this, "Sites with their own choices"))
        if (hosts.isEmpty()) {
            column.addView(
                Ui.body(this, "No site has its own choices yet. Open a page and choose Site settings in the menu, or swipe up on the address bar.").apply {
                    setPadding(Ui.dp(this@SiteSettingsActivity, 4), Ui.dp(this@SiteSettingsActivity, 8), Ui.dp(this@SiteSettingsActivity, 4), 0)
                },
            )
            return
        }
        column.addView(
            Ui.card(this).apply {
                hosts.forEachIndexed { i, h ->
                    if (i > 0) addView(Ui.divider(this@SiteSettingsActivity))
                    addView(
                        TextView(this@SiteSettingsActivity).apply {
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
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
}
