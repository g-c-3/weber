package io.github.g_c_3.ardour

import android.os.SystemClock
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.annotation.TargetApi
import android.app.ActivityManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

// An app window (DECISIONS.md 297): one web page full screen, no address bar, no tabs. It is its own entry in Recents. Nothing is
// written to history; cookies work as in the browser, in the browser's own jar or, when the app was made with its own cookies, in
// a separate one. The bars above and below take the page's theme colour. The page view comes from EngineAdapter.
class AppActivity : Activity() {
    private lateinit var shell: FrameLayout
    private var page: View? = null
    private var message: TextView? = null
    private var fullscreen: View? = null
    private var pendingFile: ((Int, Intent?) -> Unit)? = null
    private val siteAccess by lazy { SiteAccess(this) }
    private var backCallback: OnBackInvokedCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private var barColor = 0
    private var label = ""
    private var appId = ""
    private var address = ""
    private var ownProfile: String? = null
    private var builtDark = false
    private var builtAccent = 0
    private var builtTone = 0
    private var builtDarker = false
    private var pull: AppPullLayout? = null
    private var splash: FrameLayout? = null
    private var splashText: TextView? = null
    private val sheet by lazy { ConfirmSheet(this) {} }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        appId = idOf(intent)
        Ui.applyTheme(this, WebApps.theme(this, appId))
        setTheme(Ui.windowTheme(this))
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        BackgroundService.watch(this)
        val uri = intent.data
        if (uri == null || (uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrEmpty()) {
            finish()
            return
        }
        address = uri.toString()
        label = (intent.getStringExtra(EXTRA_NAME)?.trim()?.takeIf { it.isNotEmpty() } ?: uri.host.orEmpty().removePrefix("www.")).take(40)
        // The colour of the last run (DECISIONS.md 300), until this run's page says its own.
        barColor = WebApps.colour(this, appId) ?: Ui.PAPER
        shell = FrameLayout(this).apply { setBackgroundColor(barColor) }
        // Target SDK 36 draws edge to edge; the page keeps clear of the system bars and the keyboard, and the bars show the shell's colour.
        shell.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        rememberLook()
        val gate = EngineAdapter.launchGateMessage(this)
        if (gate != null) {
            showMessage(gate, null)
        } else {
            val own = intent.getBooleanExtra(EXTRA_OWN, false)
            ownProfile = if (own) PROFILE_PREFIX + appId else null
            Trace.log("APP", "open host=${uri.host} own=$own")
            val layout = AppPullLayout(this, { page?.canScrollVertically(-1) == false }, pullActions)
            pull = layout
            shell.addView(layout, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // Always loaded, a restored activity included: its new view is empty.
            buildPage(null)
            showSplash()
        }
        setContentView(shell)
        Ui.styleWindow(window)
        applyBarColor(barColor)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    // The app's id from its shortcut, else one made from the address.
    private fun idOf(from: Intent): String =
        from.getStringExtra(EXTRA_ID)?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } ?: Integer.toHexString(from.data.toString().hashCode())

    // The page view, under the pull layer's hint and bar; `history` is the back list of the view it replaces.
    private fun buildPage(history: Bundle?) {
        val layout = pull ?: return
        val view = EngineAdapter.createAppView(this, listener, address, ownProfile, WebApps.darker(this, appId), WebApps.desktop(this, appId)) { engineLost() }
        page = view
        layout.addView(view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (history == null || !EngineAdapter.appRestore(view, history)) EngineAdapter.appLoad(view, address)
    }

    private fun rememberLook() {
        builtDark = Ui.dark
        builtAccent = Ui.EMBER
        builtTone = Ui.tone
        builtDarker = WebApps.darker(this, appId)
    }

    // Theme and Darker pages are the app's own once changed in its bar, else Ardour's settings (DECISIONS.md 328). The colours
    // in `Ui` are shared, so they are read again for this app on every return.
    // A page view is built under its theme, so a change of dark or of Darker pages builds it again with its history.
    private fun restyleIfNeeded() {
        Ui.applyTheme(this, WebApps.theme(this, appId))
        val darker = WebApps.darker(this, appId)
        val pageStale = Ui.dark != builtDark || darker != builtDarker
        val coloursStale = Ui.dark != builtDark || Ui.EMBER != builtAccent || Ui.tone != builtTone
        if (!pageStale && !coloursStale) return
        rememberLook()
        setTheme(Ui.windowTheme(this))
        // An open bar stays open (DECISIONS.md 330).
        if (coloursStale) pull?.refresh()
        barColor = WebApps.colour(this, appId) ?: Ui.PAPER
        Ui.styleWindow(window)
        applyBarColor(barColor)
        val old = page ?: return
        if (!pageStale) return
        Trace.log("APP", "rebuild dark=${Ui.dark} darker=$darker")
        hideFullscreen()
        clearMessage()
        val history = EngineAdapter.appSave(old)
        EngineAdapter.appDestroy(old)
        page = null
        buildPage(history)
    }

    private val pullActions = object : AppPullLayout.Actions {
        override fun themeNow() = WebApps.theme(this@AppActivity, appId)

        override fun darkerNow() = WebApps.darker(this@AppActivity, appId)

        override fun theme(key: String) {
            Trace.log("APP", "pull theme=$key")
            WebApps.setTheme(this@AppActivity, appId, key)
            restyleIfNeeded()
        }

        override fun darker(on: Boolean) {
            Trace.log("APP", "pull darker=$on")
            WebApps.setDarker(this@AppActivity, appId, on)
            restyleIfNeeded()
        }

        override fun desktopNow() = WebApps.desktop(this@AppActivity, appId)

        override fun desktop(on: Boolean) {
            val view = page ?: return
            Trace.log("APP", "pull desktop=$on")
            WebApps.setDesktop(this@AppActivity, appId, on)
            pull?.reloadStart()
            EngineAdapter.appSetDesktop(view, on)
        }

        override fun reload() {
            val view = page ?: return
            pull?.reloadStart()
            EngineAdapter.appReload(view)
        }

        override fun introClosed() {
            WebApps.setIntroduced(this@AppActivity, appId)
            // The page is bare again once the shade has faded: its top is read for the bars.
            handler.postDelayed({ readColour() }, 300)
        }
    }

    // On an app's first opening the controls show once by themselves (DECISIONS.md 336).
    private fun introduce() {
        if (WebApps.introduced(this, appId)) return
        handler.postDelayed({
            if (message == null && fullscreen == null && !WebApps.introduced(this, appId)) pull?.openBar(true)
        }, 700)
    }

    private val listener = object : PageListener {
        override fun onError(url: String?, kind: PageError) {
            endSplash()
            pull?.reloadEnd()
            showMessage("This page could not be opened.\n\nCheck the connection, then tap here to try again.") { page?.let { EngineAdapter.appReload(it) } }
        }

        override fun onPage(url: String?, canGoBack: Boolean, canGoForward: Boolean) {}

        override fun onProgress(percent: Int) {
            pull?.reloadProgress(percent)
        }

        override fun onLoading(loading: Boolean) {
            BackgroundService.appLoading(this@AppActivity, loading)
            if (loading) {
                clearMessage()
            } else {
                pull?.reloadEnd()
                endSplash()
                readColour()
                introduce()
                // A page that sets its colour after it loaded (a single-page site) is read again once.
                handler.postDelayed({ readColour() }, 1200)
            }
        }

        override fun onNavigate(url: String) {}

        override fun onFind(active: Int, total: Int) {}

        // A link for another app, with the browser's "Open links in apps" choice (DECISIONS.md 242). Web links stay in the
        // window; a Play Store page opens in the store.
        override fun onExternal(url: String): Boolean {
            val storePage = ExternalLinks.isStorePage(android.net.Uri.parse(url))
            when (Prefs.getString(this@AppActivity, Prefs.APP_LINKS, Prefs.APPS_ALWAYS)) {
                Prefs.APPS_NEVER -> {
                    if (storePage) return false
                    shell.post { showNote("Link to another app not opened") }
                    return true
                }
                Prefs.APPS_ASK -> {
                    val scheme = android.net.Uri.parse(url).scheme ?: "this"
                    shell.post {
                        sheet.show(
                            title = "Open in another app?",
                            body = "The page asks to open a \"$scheme\" link in another app.",
                            confirm = "Open",
                        ) { openExternal(url) }
                    }
                    return true
                }
            }
            return openExternal(url)
        }

        override fun onWebLink(url: String): Boolean =
            Prefs.getString(this@AppActivity, Prefs.APP_LINKS, Prefs.APPS_ALWAYS) == Prefs.APPS_ALWAYS &&
                ExternalLinks.openClaimed(this@AppActivity, url)

        override fun onCommitVisible() {
            endSplash()
            readColour()
            introduce()
        }

        override fun onChooseFile(picker: Intent, done: (Int, Intent?) -> Unit): Boolean {
            pendingFile?.invoke(RESULT_CANCELED, null)
            pendingFile = done
            return try {
                startActivityForResult(picker, REQUEST_FILE)
                true
            } catch (e: ActivityNotFoundException) {
                pendingFile = null
                false
            }
        }

        override fun onSiteAccess(host: String, kinds: List<String>, done: (Set<String>) -> Unit) = siteAccess.request(host, kinds, false, done)

        override fun onFullscreenShow(view: View) {
            pull?.dismiss()
            fullscreen = view
            view.setBackgroundColor(Color.BLACK)
            shell.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        }

        override fun onFullscreenHide() = hideFullscreen()
    }

    // Hands the link to the app that takes it; with none, the link's own web address is loaded when it names one.
    private fun openExternal(url: String): Boolean {
        if (ExternalLinks.isStorePage(android.net.Uri.parse(url))) return ExternalLinks.openInStore(this, url)
        val outcome = ExternalLinks.open(this, url)
        Trace.log("APP", "external scheme=${android.net.Uri.parse(url).scheme} opened=${outcome.opened} fallback=${outcome.loadInstead != null}")
        if (!outcome.opened) {
            val next = outcome.loadInstead
            // Posted: this may run inside the engine's own callback.
            shell.post {
                val view = page
                if (next == null) showNote("No app can open this link") else if (view != null) EngineAdapter.appLoad(view, next)
            }
        }
        return outcome.opened
    }

    // The launch screen (DECISIONS.md 300): the app's colour with its icon and name, over the page until the page first draws, fails,
    // or 8 s have passed.
    private fun showSplash() {
        val cover = FrameLayout(this).apply {
            setBackgroundColor(barColor)
            isClickable = true
        }
        val column = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        WebApps.icon(this, appId)?.let { bitmap ->
            column.addView(android.widget.ImageView(this).apply { setImageBitmap(bitmap) }, android.widget.LinearLayout.LayoutParams(Ui.dp(this@AppActivity, 84), Ui.dp(this@AppActivity, 84)))
        }
        val name = TextView(this).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(if (Color.luminance(barColor) > 0.5f) Color.BLACK else Color.WHITE)
            setPadding(Ui.dp(this@AppActivity, 32), Ui.dp(this@AppActivity, 16), Ui.dp(this@AppActivity, 32), 0)
        }
        column.addView(name)
        cover.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        shell.addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        splash = cover
        splashText = name
        handler.postDelayed({ endSplash() }, 8000)
    }

    private fun endSplash() {
        val cover = splash ?: return
        splash = null
        splashText = null
        cover.animate().alpha(0f).setDuration(220).withEndAction { (cover.parent as? ViewGroup)?.removeView(cover) }.start()
    }

    private fun hideFullscreen() {
        val shown = fullscreen ?: return
        (shown.parent as? ViewGroup)?.removeView(shown)
        fullscreen = null
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(WindowInsets.Type.systemBars())
    }

    // The renderer ended: the page is gone; a tap builds the window again.
    private fun engineLost() {
        page = null
        pull = null
        shell.removeAllViews()
        showMessage("This page stopped working.\n\nTap here to open it again.") { recreate() }
    }

    private fun showMessage(text: String, onTap: (() -> Unit)?) {
        clearMessage()
        val view = TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(if (Color.luminance(barColor) > 0.5f) Color.BLACK else Color.WHITE)
            setPadding(Ui.dp(this@AppActivity, 32), Ui.dp(this@AppActivity, 32), Ui.dp(this@AppActivity, 32), Ui.dp(this@AppActivity, 32))
            if (onTap != null) setOnClickListener { onTap() }
        }
        message = view
        shell.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun clearMessage() {
        message?.let { (it.parent as? ViewGroup)?.removeView(it) }
        message = null
    }

    // The bars take the page's own theme colour (DECISIONS.md 297). Darker pages changes what is drawn but not that colour, and
    // some pages name none: then the top of the page is read from the screen (DECISIONS.md 336).
    private fun readColour() {
        val view = page ?: return
        if (builtDarker) {
            readFromScreen()
            return
        }
        EngineAdapter.appThemeColor(view) { found ->
            if (found != null) takeColour(found or (0xFF shl 24), "page") else readFromScreen()
        }
    }

    // After a short wait, so that the launch screen has faded and the page is drawn.
    private fun readFromScreen() {
        handler.postDelayed({
            val view = page
            if (view != null && splash == null && message == null && fullscreen == null && !view.canScrollVertically(-1)) {
                BarColour.read(window, view, handler, pull?.dim ?: 0f) { takeColour(it, "screen") }
            }
        }, 400)
    }

    private fun takeColour(colour: Int, from: String) {
        if (colour != barColor) {
            Trace.log("APP", "bar colour from $from, light=${Color.luminance(colour) > 0.5f}")
            applyBarColor(colour)
        }
        if (WebApps.colour(this, appId) != colour) WebApps.setColour(this, appId, colour)
    }

    @Suppress("DEPRECATION")
    private fun applyBarColor(colour: Int) {
        barColor = colour
        shell.setBackgroundColor(colour)
        splash?.setBackgroundColor(colour)
        splashText?.setTextColor(if (Color.luminance(colour) > 0.5f) Color.BLACK else Color.WHITE)
        window.setBackgroundDrawable(ColorDrawable(colour))
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (Color.luminance(colour) > 0.5f) mask else 0, mask)
        }
        setTaskDescription(ActivityManager.TaskDescription(label, null, colour))
    }

    // Back goes back in the app; at its opening page the app closes (DECISIONS.md 344).
    private fun handleBack() {
        if (sheet.showing) {
            sheet.dismiss()
            return
        }
        if (fullscreen != null) {
            EngineAdapter.appExitFullscreen()
            hideFullscreen()
            return
        }
        if (pull?.barOpen == true) {
            pull?.dismiss()
            return
        }
        val view = page
        if (view != null && EngineAdapter.appBack(view, address)) {
            lastExitBack = 0L
            return
        }
        // As in the browser (DECISIONS.md 138, 348): the first Back at the end warns, a second within two seconds closes.
        val now = SystemClock.uptimeMillis()
        if (now - lastExitBack <= EXIT_MS) {
            finish()
            return
        }
        lastExitBack = now
        showNote("Press again to exit")
    }

    private var lastExitBack = 0L
    private var noteView: TextView? = null
    private val hideNote = Runnable {
        noteView?.animate()?.alpha(0f)?.setDuration(180)?.withEndAction {
            noteView?.let { shell.removeView(it) }
            noteView = null
        }?.start()
    }

    // The browser's notice pill, in this window.
    private fun showNote(words: String) {
        handler.removeCallbacks(hideNote)
        noteView?.let {
            it.animate().cancel()
            shell.removeView(it)
        }
        val note = TextView(this).apply {
            text = words
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.INK)
            setPadding(Ui.dp(context, 18), Ui.dp(context, 9), Ui.dp(context, 18), Ui.dp(context, 9))
            background = GradientDrawable().apply {
                setColor(Ui.cardAlpha(0xBF))
                cornerRadius = Ui.dp(context, 22).toFloat()
                setStroke(Ui.dp(context, 1), Ui.accentA(0x66))
            }
            elevation = Ui.dp(context, 6).toFloat()
            alpha = 0f
        }
        noteView = note
        shell.addView(note, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = Ui.dp(this@AppActivity, 12)
        })
        note.animate().alpha(1f).setDuration(180).start()
        handler.postDelayed(hideNote, EXIT_MS)
    }

    @TargetApi(33)
    private fun registerBack() {
        val callback = OnBackInvokedCallback { handleBack() }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        backCallback = callback
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() = handleBack()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_FILE) {
            val done = pendingFile
            pendingFile = null
            if (resultCode == RESULT_OK) BackgroundService.filesChosen()
            done?.invoke(resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        siteAccess.onResult(requestCode)
    }

    override fun onResume() {
        super.onResume()
        restyleIfNeeded()
        page?.let { EngineAdapter.appResume(it) }
    }

    override fun onPause() {
        page?.let { EngineAdapter.appPause(it) }
        super.onPause()
    }

    override fun onDestroy() {
        BackgroundService.appLoading(this, false)
        handler.removeCallbacksAndMessages(null)
        page?.let { EngineAdapter.appDestroy(it) }
        page = null
        if (Build.VERSION.SDK_INT >= 33) backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_NAME = "app_name"
        const val EXTRA_ID = "app_id"
        const val EXTRA_OWN = "app_own"
        const val PROFILE_PREFIX = "app_"
        private const val REQUEST_FILE = 51
        private const val EXIT_MS = 2000L
    }
}
