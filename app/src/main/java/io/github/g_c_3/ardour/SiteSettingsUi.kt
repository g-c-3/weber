package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

// The rows of the site settings (DECISIONS.md 189, 190, 192), shared by Settings (the defaults) and the site screen (a site's
// own choices). Every row is a button that reads the choice in force and opens a dashboard of options.
object SiteSettingsUi {
    private fun defaultOption() = PickOption("", "Default", "Follows the choice in Settings > Site settings.")

    // One width for every button of both cards, so they line up.
    private fun buttonWidth(ctx: Context) = PickerRow.width(ctx, listOf("Default", "Ask", "Allow", "Block", "Off", "Lite", "Strong", "Extreme"))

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

    // The defaults for every site: a button for each permission and each kind of blocking, and a way into the sites that
    // hold choices of their own.
    fun globalCard(ctx: Context, sheet: PickerSheet, showInfo: (String, String) -> Unit): View = Ui.card(ctx).apply {
        addPermissionRows(ctx, sheet, this, null, false, showInfo)
        addBlockerRows(ctx, sheet, this, null, false, true, showInfo)
        addView(Ui.divider(ctx))
        val count = SiteRules.sitesWithRules(ctx).size
        // A white-text pill that fits its words, centred in the card (DECISIONS.md 192).
        addView(
            Ui.pillButton(ctx, if (count == 0) "Sites with their own choices" else "Sites with their own choices ($count)").apply {
                textSize = 15f
                setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 11), Ui.dp(ctx, 22), Ui.dp(ctx, 11))
                setOnClickListener { ctx.startActivity(Intent(ctx, SiteSettingsActivity::class.java)) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.dp(ctx, 14)
                bottomMargin = Ui.dp(ctx, 10)
            },
        )
    }
}
