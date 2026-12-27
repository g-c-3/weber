package io.github.g_c_3.ardour

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

// Settings > Diagnostics (DECISIONS.md 145): the page load trace (84) and the crash log (103), each written to
// Downloads only on a tap.
class DiagnosticsActivity : Activity() {
    private val sheet = ConfirmSheet(this) { }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Ui.PAPER))
        val pad = Ui.dp(this, 20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 2)
        }
        column.addView(PageHeader(this, "Diagnostics") { finish() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)))
        column.addView(Ui.body(this, "Files that show what happened when a page stalled or the app stopped. Nothing is sent anywhere.").apply {
            setPadding(Ui.dp(this@DiagnosticsActivity, 4), Ui.dp(this@DiagnosticsActivity, 16), Ui.dp(this@DiagnosticsActivity, 4), 0)
        })
        column.addView(traceCard(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@DiagnosticsActivity, 24)
        })
        column.addView(crashCard(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@DiagnosticsActivity, 12)
        })
        val scroll = ScrollView(this).apply {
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
        setContentView(scroll)
        Ui.styleWindow(window)
        if (savedInstanceState == null) Ui.enter((0 until column.childCount).map { column.getChildAt(it) })
    }

    // Page load trace (DECISIONS.md 84): kept in memory, written to Downloads only on Save.
    private fun traceCard(): View {
        val ctx = this
        val status = Ui.body(ctx, traceNote()).apply { setPadding(0, Ui.dp(ctx, 2), 0, 0) }
        val save = Ui.secondaryButton(ctx, "Save trace")
        val clear = Ui.secondaryButton(ctx, "Clear")
        save.setOnClickListener {
            val name = Trace.save(ctx)
            status.text = if (name != null) "Saved to Downloads: $name" else "Could not save the file."
        }
        clear.setOnClickListener {
            Trace.clear()
            status.text = traceNote()
        }
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(ctx, 6) })
            addView(clear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 6) })
        }
        fun scriptLabel() = if (Prefs.get(ctx, Prefs.DIAG_NO_DESKTOP_SCRIPT)) "Desktop viewport script: off" else "Desktop viewport script: on"
        val script = Ui.secondaryButton(ctx, scriptLabel())
        script.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_NO_DESKTOP_SCRIPT, !Prefs.get(ctx, Prefs.DIAG_NO_DESKTOP_SCRIPT))
            script.text = scriptLabel()
        }
        fun ytHidingLabel() = if (Prefs.get(ctx, Prefs.DIAG_YT_HIDING)) "Element hiding on YouTube: on" else "Element hiding on YouTube: off"
        val ytHiding = Ui.secondaryButton(ctx, ytHidingLabel())
        ytHiding.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_YT_HIDING, !Prefs.get(ctx, Prefs.DIAG_YT_HIDING))
            ytHiding.text = ytHidingLabel()
            EngineAdapter.refreshHiding()
        }
        fun ytAdsLabel() = if (Prefs.get(ctx, Prefs.DIAG_NO_VIDEO_ADS)) "YouTube ad data script: off" else "YouTube ad data script: on"
        val ytAds = Ui.secondaryButton(ctx, ytAdsLabel())
        ytAds.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_NO_VIDEO_ADS, !Prefs.get(ctx, Prefs.DIAG_NO_VIDEO_ADS))
            ytAds.text = ytAdsLabel()
            EngineAdapter.refreshHiding()
        }
        // DECISIONS.md 314: on by default; the main and app windows opt out of edge to edge (Android 15 only); restart the app.
        fun belowLabel() = if (Prefs.get(ctx, Prefs.WINDOW_BELOW_BARS, true)) "Window below the status bar: on (Android 15, restart app)" else "Window below the status bar: off (restart app)"
        val below = Ui.secondaryButton(ctx, belowLabel())
        below.setOnClickListener {
            Prefs.set(ctx, Prefs.WINDOW_BELOW_BARS, !Prefs.get(ctx, Prefs.WINDOW_BELOW_BARS, true))
            below.text = belowLabel()
        }
        // DECISIONS.md 366: a test, off by default.
        fun backgroundLabel() = if (Prefs.get(ctx, Prefs.DIAG_BACKGROUND)) "Keep working when minimised: on" else "Keep working when minimised: off"
        val background = Ui.secondaryButton(ctx, backgroundLabel())
        background.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_BACKGROUND, !Prefs.get(ctx, Prefs.DIAG_BACKGROUND))
            background.text = backgroundLabel()
        }
        // DECISIONS.md 320: the main window asks for the shortEdges cutout mode, so its frame is the whole screen in landscape.
        fun cutoutLabel() = if (Prefs.get(ctx, Prefs.DIAG_WINDOW_INTO_CUTOUT, true)) "Window into the camera cutout: on (restart app)" else "Window into the camera cutout: off (restart app)"
        val cutoutBtn = Ui.secondaryButton(ctx, cutoutLabel())
        cutoutBtn.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_WINDOW_INTO_CUTOUT, !Prefs.get(ctx, Prefs.DIAG_WINDOW_INTO_CUTOUT, true))
            cutoutBtn.text = cutoutLabel()
        }
        // DECISIONS.md 318: full-screen video on the window's top layer, so it reaches the screen's edge in landscape (next video).
        fun videoLayerLabel() = if (Prefs.get(ctx, Prefs.DIAG_VIDEO_TOP_LAYER, true)) "Full-screen video on the top layer: on" else "Full-screen video on the top layer: off"
        val videoLayer = Ui.secondaryButton(ctx, videoLayerLabel())
        videoLayer.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_VIDEO_TOP_LAYER, !Prefs.get(ctx, Prefs.DIAG_VIDEO_TOP_LAYER, true))
            videoLayer.text = videoLayerLabel()
        }
        // DECISIONS.md 312: the built-in safe-area test page, in its own window; the page's tag is changed by its buttons.
        val satNone = Ui.secondaryButton(ctx, "Safe-area test page (no viewport-fit at load)")
        satNone.setOnClickListener { ctx.startActivity(android.content.Intent(ctx, SafeAreaTestActivity::class.java).putExtra(SafeAreaTestActivity.EXTRA_COVER, false)) }
        val satCover = Ui.secondaryButton(ctx, "Safe-area test page (viewport-fit=cover at load)")
        satCover.setOnClickListener { ctx.startActivity(android.content.Intent(ctx, SafeAreaTestActivity::class.java).putExtra(SafeAreaTestActivity.EXTRA_COVER, true)) }
        // DECISIONS.md 313: the same page in a window that opts out of edge to edge (Android 15 only).
        val satNoEdge = Ui.secondaryButton(ctx, "Safe-area test page (window not edge to edge)")
        satNoEdge.setOnClickListener { ctx.startActivity(android.content.Intent(ctx, SafeAreaTestActivity::class.java).putExtra(SafeAreaTestActivity.EXTRA_NO_EDGE, true)) }
        // DECISIONS.md 316: the same window with a cutout mode asked for (landscape strip trial).
        val satCutout = Ui.secondaryButton(ctx, "Safe-area test page (cutout: short edges, turn to landscape)")
        satCutout.setOnClickListener { ctx.startActivity(android.content.Intent(ctx, SafeAreaTestActivity::class.java).putExtra(SafeAreaTestActivity.EXTRA_CUTOUT, true)) }
        fun adChecksLabel() = when (Prefs.getInt(ctx, Prefs.DIAG_YT_AD_CHECKS, Prefs.YT_AD_CHECKS_DEFAULT)) {
            1 -> "YouTube ad checks: answered empty"
            2 -> "YouTube ad checks: let through"
            else -> "YouTube ad checks: blocked"
        }
        val adChecks = Ui.secondaryButton(ctx, adChecksLabel())
        adChecks.setOnClickListener {
            Prefs.setInt(ctx, Prefs.DIAG_YT_AD_CHECKS, (Prefs.getInt(ctx, Prefs.DIAG_YT_AD_CHECKS, Prefs.YT_AD_CHECKS_DEFAULT) + 1) % 3)
            adChecks.text = adChecksLabel()
        }
        fun toggleLabel(name: String, on: Boolean) = if (on) "$name: on" else "$name: off"
        // DECISIONS.md 296: the shortener is off, the two YouTube timers (5000 and 17000 ms), or two timers whose delays are typed here.
        fun timerModeLabel() = when (Prefs.ytTimerMode(ctx)) {
            1 -> "YouTube delay shortener: 5000 and 17000 ms"
            2 -> "YouTube delay shortener: custom timers"
            else -> "YouTube delay shortener: off"
        }
        val ytTimers = Ui.secondaryButton(ctx, timerModeLabel())
        ytTimers.setOnClickListener {
            Prefs.setInt(ctx, Prefs.DIAG_YT_TIMER_MODE, (Prefs.ytTimerMode(ctx) + 1) % 3)
            ytTimers.text = timerModeLabel()
            EngineAdapter.refreshHiding()
        }
        fun customTimerButton(n: Int, key: String, read: () -> Int): View {
            fun label() = "Custom timer $n: ${read()} ms"
            val b = Ui.secondaryButton(ctx, label())
            b.setOnClickListener {
                sheet.show(
                    "Custom timer $n",
                    "Page timers of exactly this many milliseconds (1000 to 60000) run after 1 ms while the shortener is on custom. Any page timer with that delay runs early, not only YouTube's.",
                    "Save",
                    field = read().toString(),
                    fieldHint = "5000",
                    fieldNumeric = true,
                ) { _ ->
                    val v = sheet.fieldText.trim().toIntOrNull()
                    if (v != null) {
                        Prefs.setInt(ctx, key, v.coerceIn(1000, 60000))
                        b.text = label()
                        EngineAdapter.refreshHiding()
                    }
                }
            }
            return b
        }
        val timerA = customTimerButton(1, Prefs.DIAG_YT_TIMER_A) { Prefs.ytTimerA(ctx) }
        val timerB = customTimerButton(2, Prefs.DIAG_YT_TIMER_B) { Prefs.ytTimerB(ctx) }
        val ytFresh = Ui.secondaryButton(ctx, toggleLabel("YouTube fresh load per video", Prefs.ytFresh(ctx)))
        ytFresh.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_YT_FRESH, !Prefs.ytFresh(ctx))
            ytFresh.text = toggleLabel("YouTube fresh load per video", Prefs.ytFresh(ctx))
        }
        val ytSound = Ui.secondaryButton(ctx, toggleLabel("YouTube sound on start", Prefs.ytSound(ctx)))
        ytSound.setOnClickListener {
            Prefs.set(ctx, Prefs.DIAG_YT_SOUND, !Prefs.ytSound(ctx))
            ytSound.text = toggleLabel("YouTube sound on start", Prefs.ytSound(ctx))
        }
        return Ui.card(ctx).apply {
            addView(Ui.row(ctx, "Page load trace", "Addresses, progress, redirects and errors of the last page loads."))
            addView(status)
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 12)
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(background, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(script, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(below, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(videoLayer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(cutoutBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(satNone, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(satCover, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(satNoEdge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(satCutout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(ytHiding, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(ytAds, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            addView(adChecks, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = Ui.dp(ctx, 8)
            })
            for (b in listOf(ytTimers, timerA, timerB, ytFresh, ytSound)) {
                addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = Ui.dp(ctx, 8)
                })
            }
        }
    }

    // Crash log (DECISIONS.md 103): records stay in the app's private folder, written to Downloads only on Save.
    private fun crashCard(): View {
        val ctx = this
        val status = Ui.body(ctx, crashNote()).apply { setPadding(0, Ui.dp(ctx, 2), 0, 0) }
        val save = Ui.secondaryButton(ctx, "Save crash log")
        val clear = Ui.secondaryButton(ctx, "Clear")
        save.setOnClickListener {
            val name = CrashLog.save(ctx)
            status.text = if (name != null) "Saved to Downloads: $name" else "Could not save the file."
        }
        clear.setOnClickListener {
            CrashLog.clear(ctx)
            status.text = crashNote()
        }
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(ctx, 6) })
            addView(clear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(ctx, 6) })
        }
        return Ui.card(ctx).apply {
            addView(Ui.row(ctx, "Crash log", "Errors that ended the app, with the last page load events. The engine's own crashes are noted without a stack."))
            addView(status)
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Ui.dp(ctx, 12)
                bottomMargin = Ui.dp(ctx, 8)
            })
        }
    }

    private fun crashNote(): String = "${CrashLog.summary(this)} Kept on this phone; Save writes a text file. Nothing is sent anywhere."

    private fun traceNote(): String =
        "${Trace.size().let { if (it == 1) "1 event" else "$it events" }} in memory. Save writes a text file with addresses reduced to host and path. Nothing is sent anywhere."
}
