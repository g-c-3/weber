package io.github.g_c_3.ardour

import android.annotation.TargetApi
import android.app.ActivityManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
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

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(if (Ui.dark) R.style.Theme_Ardour_Dark else R.style.Theme_Ardour)
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val uri = intent.data
        if (uri == null || (uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrEmpty()) {
            finish()
            return
        }
        val address = uri.toString()
        label = (intent.getStringExtra(EXTRA_NAME)?.trim()?.takeIf { it.isNotEmpty() } ?: uri.host.orEmpty().removePrefix("www.")).take(40)
        barColor = Ui.PAPER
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
        val gate = EngineAdapter.launchGateMessage(this)
        if (gate != null) {
            showMessage(gate, null)
        } else {
            val own = intent.getBooleanExtra(EXTRA_OWN, false)
            val id = intent.getStringExtra(EXTRA_ID)?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } ?: Integer.toHexString(address.hashCode())
            val profile = if (own) PROFILE_PREFIX + id else null
            Trace.log("APP", "open host=${uri.host} own=$own")
            val view = EngineAdapter.createAppView(this, listener, address, profile) { engineLost() }
            page = view
            shell.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (savedInstanceState == null) EngineAdapter.appLoad(view, address)
        }
        setContentView(shell)
        Ui.styleWindow(window)
        applyBarColor(barColor)
        if (Build.VERSION.SDK_INT >= 33) registerBack()
    }

    private val listener = object : PageListener {
        override fun onError(url: String?, kind: PageError) {
            showMessage("This page could not be opened.\n\nCheck the connection, then tap here to try again.") { page?.let { EngineAdapter.appReload(it) } }
        }

        override fun onPage(url: String?, canGoBack: Boolean, canGoForward: Boolean) {}

        override fun onProgress(percent: Int) {}

        override fun onLoading(loading: Boolean) {
            if (loading) {
                clearMessage()
            } else {
                readColour()
                // A page that sets its colour after it loaded (a single-page site) is read again once.
                handler.postDelayed({ readColour() }, 1200)
            }
        }

        override fun onNavigate(url: String) {}

        override fun onFind(active: Int, total: Int) {}

        override fun onCommitVisible() = readColour()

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

        // A tapped link to another site opens in the browser, in a tab of its own.
        override fun onLeaveApp(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this@AppActivity, MainActivity::class.java).putExtra(EXTRA_NEW_TAB, true))
            } catch (e: ActivityNotFoundException) {
                /* the browser is this app: it is always there */
            }
        }

        override fun onFullscreenShow(view: View) {
            fullscreen = view
            view.setBackgroundColor(Color.BLACK)
            shell.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        }

        override fun onFullscreenHide() = hideFullscreen()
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

    private var coloured = false

    // The bars take the page's own theme colour; a page without one keeps the app's colour (DECISIONS.md 297).
    private fun readColour() {
        val view = page ?: return
        EngineAdapter.appThemeColor(view) { found ->
            if (found != null) {
                val colour = found or (0xFF shl 24)
                if (colour != barColor) {
                    Trace.log("APP", "bar colour from page, light=${Color.luminance(colour) > 0.5f}")
                    applyBarColor(colour)
                }
                coloured = true
            } else if (!coloured) {
                coloured = true
                Trace.log("APP", "page has no theme colour")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyBarColor(colour: Int) {
        barColor = colour
        shell.setBackgroundColor(colour)
        window.setBackgroundDrawable(ColorDrawable(colour))
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (Color.luminance(colour) > 0.5f) mask else 0, mask)
        }
        setTaskDescription(ActivityManager.TaskDescription(label, null, colour))
    }

    // Back goes back in the page; at the first page the app closes.
    private fun handleBack() {
        if (fullscreen != null) {
            EngineAdapter.appExitFullscreen()
            hideFullscreen()
            return
        }
        val view = page
        if (view != null && EngineAdapter.appBack(view)) return
        finish()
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
            done?.invoke(resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        siteAccess.onResult(requestCode)
    }

    override fun onResume() {
        super.onResume()
        page?.let { EngineAdapter.appResume(it) }
    }

    override fun onPause() {
        page?.let { EngineAdapter.appPause(it) }
        super.onPause()
    }

    override fun onDestroy() {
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
        const val EXTRA_NEW_TAB = "new_tab"
        const val PROFILE_PREFIX = "app_"
        private const val REQUEST_FILE = 51
    }
}
