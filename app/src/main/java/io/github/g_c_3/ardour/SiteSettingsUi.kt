package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

// The rows of the site settings (DECISIONS.md 189, 190, 192), shared by Settings (the defaults) and the site screen (a site's
// own choices). Every row is a button that reads the choice in force and opens a dashboard of options.
object SiteSettingsUi {
    private fun defaultOption() = PickOption("", "Default", "Follows the choice in Settings > Site settings.")

    // One width for every button of both cards, so they line up.
    fun buttonWidth(ctx: Context) = PickerRow.width(ctx, listOf("Default", "Ask", "Allow", "Block", "Off", "Lite", "Strong", "Extreme", "Medium", "On"))

    private fun permissionOptions(name: String, site: Boolean): List<PickOption> {
        val list = ArrayList<PickOption>()
        if (site) list.add(defaultOption())
        for (v in listOf(SiteRules.ASK, SiteRules.ALLOW, SiteRules.BLOCK)) list.add(PickOption(v, SiteRules.levelLabel(v), SiteRules.optionNote(name, v)))
        return list
    }

    private fun blockerOptions(blocker: String, site: Boolean): List<PickOption> {
        val list = ArrayList<PickOption>()
        if (site) list.add(defaultOption())
        list.add(PickOption(SiteRules.OFF, "Off", SiteRules.levelNote(blocker, SiteRules.OFF)))
        for (v in SiteRules.LEVEL_VALUES) list.add(PickOption(v, SiteRules.levelLabel(v), SiteRules.levelNote(blocker, v)))
        return list
    }

    private fun saverOptions(name: String, site: Boolean): List<PickOption> {
        val list = ArrayList<PickOption>()
        if (site) list.add(defaultOption())
        val what = if (name == SiteRules.IMAGES) "Pictures load as the page asks." else "Pages download their own fonts."
        val stopped = if (name == SiteRules.IMAGES) "Pictures not yet stored on the phone are not loaded; pages show empty spaces." else "Font files not yet stored on the phone are not loaded; the phone's own fonts show."
        list.add(PickOption(SiteRules.OFF, "Off", what))
        list.add(PickOption(SiteRules.ON, "On", stopped))
        return list
    }

    // `host` null: the defaults of Settings. Otherwise that site's own choices, with Default as a first option; `session`
    // keeps them in memory only (DECISIONS.md 191).
    fun addPermissionRows(ctx: Context, sheet: PickerSheet, card: LinearLayout, host: String?, session: Boolean, showInfo: (String, String) -> Unit) {
        val width = buttonWidth(ctx)
        SiteRules.PERMISSIONS.forEachIndexed { i, name ->
            if (i > 0) card.addView(Ui.divider(ctx))
            val current = if (host == null) SiteRules.globalChoice(ctx, name) else SiteRules.siteChoice(ctx, host, name) ?: ""
            card.addView(
                PickerRow.build(
                    ctx, sheet, SiteRules.label(name), SiteRules.note(name), SiteRules.intro(name),
                    permissionOptions(name, host != null), current, showInfo, width,
                ) { value ->
                    if (host == null) SiteRules.setGlobal(ctx, name, value) else SiteRules.setSite(ctx, host, name, value.ifEmpty { null }, session)
                },
            )
        }
    }

    // Ad blocking and tracker blocking: one button each, Off or a level.
    fun addBlockerRows(ctx: Context, sheet: PickerSheet, card: LinearLayout, host: String?, session: Boolean, first: Boolean, showInfo: (String, String) -> Unit) {
        val width = buttonWidth(ctx)
        SiteRules.BLOCKERS.forEachIndexed { i, blocker ->
            if (i > 0 || first) card.addView(Ui.divider(ctx))
            val current = if (host == null) SiteRules.blockMode(ctx, null, blocker) else SiteRules.siteBlockMode(ctx, host, blocker)
            card.addView(
                PickerRow.build(
                    ctx, sheet, SiteRules.label(blocker), SiteRules.note(blocker), SiteRules.intro(blocker),
                    blockerOptions(blocker, host != null), current, showInfo, width,
                ) { value -> SiteRules.setBlockMode(ctx, host, blocker, value, session) },
            )
        }
    }

    // Data saver: Block images and Block web fonts, each On or Off (DECISIONS.md 256).
    // Delete cookies on leaving (DECISIONS.md 264): a choice of a site only, Off or On.
    fun addCookieRow(ctx: Context, sheet: PickerSheet, card: LinearLayout, host: String, session: Boolean, showInfo: (String, String) -> Unit) {
        val name = SiteRules.AUTO_COOKIES
        val options = listOf(
            PickOption(SiteRules.OFF, "Off", "Cookies stay until you delete them."),
            PickOption(SiteRules.ON, "On", "Cookies go 20 seconds after you leave the site, and when Ardour starts again."),
        )
        val current = if (SiteRules.siteChoice(ctx, host, name) == SiteRules.ON) SiteRules.ON else SiteRules.OFF
        card.addView(
            PickerRow.build(ctx, sheet, SiteRules.label(name), SiteRules.note(name), SiteRules.intro(name), options, current, showInfo, buttonWidth(ctx)) { value ->
                SiteRules.setSite(ctx, host, name, if (value == SiteRules.ON) SiteRules.ON else null, session)
            },
        )
    }

    fun addSaverRows(ctx: Context, sheet: PickerSheet, card: LinearLayout, host: String?, session: Boolean, first: Boolean, showInfo: (String, String) -> Unit) {
        val width = buttonWidth(ctx)
        SiteRules.SAVERS.forEachIndexed { i, name ->
            if (i > 0 || first) card.addView(Ui.divider(ctx))
            val current = if (host == null) SiteRules.globalChoice(ctx, name) else SiteRules.siteChoice(ctx, host, name) ?: ""
            card.addView(
                PickerRow.build(
                    ctx, sheet, SiteRules.label(name), SiteRules.note(name), SiteRules.intro(name),
                    saverOptions(name, host != null), current, showInfo, width,
                ) { value ->
                    if (host == null) SiteRules.setGlobal(ctx, name, value) else SiteRules.setSite(ctx, host, name, value.ifEmpty { null }, session)
                },
            )
        }
    }

    // Site info rows (DECISIONS.md 259): a title with its info button, the value at the end. Read-only.
    fun addInfoRows(ctx: Context, card: LinearLayout, data: Intent, showInfo: (String, String) -> Unit) {
        val secure = data.getBooleanExtra(SiteSettingsActivity.SECURE, false)
        val rows = listOf(
            Triple("Connection", "Secure: the page came over https and its certificate passed the phone's check. Not secure: a plain http page, which others on the network can read or change.", if (secure) "Secure" else "Not secure"),
            Triple("Cookies stored", "Cookies kept on the phone for this address, as the page would send them. Only the count is read; the values are never looked at.", data.getIntExtra(SiteSettingsActivity.COOKIES, 0).toString()),
            Triple("Ads stopped", "Requests to known ad servers that Ardour stopped on this page.", data.getIntExtra(SiteSettingsActivity.ADS_STOPPED, 0).toString()),
            Triple("Trackers stopped", "Requests to known tracking servers that Ardour stopped on this page.", data.getIntExtra(SiteSettingsActivity.TRACKERS_STOPPED, 0).toString()),
            Triple("Font files stopped", "Font files that Block web fonts stopped on this page. Fonts stored from an earlier visit are not asked for again, so they are not counted; a font asked for after you opened this screen is not counted yet.", data.getIntExtra(SiteSettingsActivity.FONTS_STOPPED, 0).toString()),
        )
        rows.forEachIndexed { i, (label, info, value) ->
            if (i > 0) card.addView(Ui.divider(ctx))
            card.addView(
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10))
                    addView(PickerRow.titleLine(ctx, label, info, showInfo), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(
                        TextView(ctx).apply {
                            text = value
                            textSize = 14f
                            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                            setTextColor(if (value == "Not secure") Ui.AMBER else Ui.MUTED)
                        },
                    )
                },
            )
        }
    }

    // A site's own Twilight or Night mode (DECISIONS.md 209, 210): the same slider as in Settings, with a round arrow at the end.
    // The arrow is dim while the site follows the default and lit once the slider has been moved; a tap returns the site to the
    // default. The screen previews both effects while the slider moves.
    fun addEffectRow(
        ctx: Context, card: LinearLayout, host: String, session: Boolean, name: String, label: String, info: String,
        preview: EffectPreview, showInfo: (String, String) -> Unit,
    ) {
        val start = SiteRules.effectPct(ctx, host, name)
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
            minWidth = Ui.dp(ctx, 38)
        }
        val refresh = RefreshButton(ctx)
        refresh.armed = SiteRules.siteChoice(ctx, host, name) != null
        val slider = PercentSlider(
            ctx, start,
            onMove = {
                value.text = "$it%"
                if (name == SiteRules.TWILIGHT) preview.moveTwilight(it) else preview.moveNight(it)
            },
            onTouch = { down ->
                if (down) preview.begin(SiteRules.effectPct(ctx, host, SiteRules.TWILIGHT), SiteRules.effectPct(ctx, host, SiteRules.NIGHT)) else preview.end()
            },
        ) {
            SiteRules.setSite(ctx, host, name, it.toString(), session)
            refresh.armed = true
        }
        refresh.setOnClickListener {
            if (!refresh.armed) return@setOnClickListener
            SiteRules.setSite(ctx, host, name, null, session)
            val back = SiteRules.effectPct(ctx, host, name)
            slider.setValue(back, true)
            value.text = "$back%"
            refresh.armed = false
            preview.flash(SiteRules.effectPct(ctx, host, SiteRules.TWILIGHT), SiteRules.effectPct(ctx, host, SiteRules.NIGHT))
        }
        card.addView(
            LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4))
                addView(PickerRow.titleLine(ctx, label, info, showInfo), LinearLayout.LayoutParams(titleWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(slider, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 4) })
                addView(value)
                addView(refresh, LinearLayout.LayoutParams(Ui.dp(ctx, 32), Ui.dp(ctx, 32)))
            },
        )
    }

    // "Sites with their own choices" as a row like the others: title, info button and, at the end, the count in a box that is
    // as wide as the buttons above it, the digits centred in it. The box and the row open the list (DECISIONS.md 193).
    private fun sitesRow(ctx: Context, showInfo: (String, String) -> Unit): View {
        val box = TextView(ctx).apply {
            text = SiteRules.sitesWithRules(ctx).size.toString()
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = buttonWidth(ctx)
            isClickable = true
            isFocusable = true
        }
        Ui.choiceLook(ctx, box, true)
        box.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        Ui.springPress(box)
        val open = { ctx.startActivity(Intent(ctx, SiteSettingsActivity::class.java)) }
        box.setOnClickListener { open() }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
            isClickable = true
            isFocusable = true
            setOnClickListener { open() }
            addView(
                PickerRow.titleLine(ctx, "Sites with their own choices", "Sites where you chose a permission or a kind of blocking of their own. Tap the number to see them.", showInfo),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(ctx, 10) })
        }
    }

    private var reportBox: java.lang.ref.WeakReference<TextView>? = null

    private fun reportTotal(ctx: Context): String = java.text.NumberFormat.getIntegerInstance().format(PrivacyReport.stoppedTotal(ctx))

    // Back from the report screen: its Clear report may have emptied the numbers the row shows.
    fun refreshReport(ctx: Context) {
        reportBox?.get()?.text = reportTotal(ctx)
    }

    // "Privacy report" (DECISIONS.md 263): title, info button and, at the end, the number of ads, trackers and font files stopped
    // so far in a box like the one of the sites row. The box and the row open the report.
    private fun reportRow(ctx: Context, showInfo: (String, String) -> Unit): View {
        val box = TextView(ctx).apply {
            text = reportTotal(ctx)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = buttonWidth(ctx)
            isClickable = true
            isFocusable = true
        }
        Ui.choiceLook(ctx, box, true)
        box.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8))
        Ui.springPress(box)
        reportBox = java.lang.ref.WeakReference(box)
        val open = { ctx.startActivity(Intent(ctx, PrivacyReportActivity::class.java)) }
        box.setOnClickListener { open() }
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 6))
            isClickable = true
            isFocusable = true
            setOnClickListener { open() }
            addView(
                PickerRow.titleLine(ctx, "Privacy report", "Totals of the ads, trackers and font files Ardour stopped, the links it cleaned and the sites that stopped the most, counted on this phone only. Shield and Stealth tabs are not counted. Tap the number to open it.", showInfo),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(ctx, 10) })
        }
    }

    // The defaults for every site: a button for each permission and each kind of blocking, and the row into the sites that
    // hold choices of their own.
    fun globalCard(ctx: Context, sheet: PickerSheet, showInfo: (String, String) -> Unit): View = Ui.card(ctx).apply {
        addPermissionRows(ctx, sheet, this, null, false, showInfo)
        addBlockerRows(ctx, sheet, this, null, false, true, showInfo)
        addSaverRows(ctx, sheet, this, null, false, true, showInfo)
        addView(Ui.divider(ctx))
        addView(sitesRow(ctx, showInfo))
        addView(Ui.divider(ctx))
        addView(reportRow(ctx, showInfo))
    }
}
