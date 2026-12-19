package io.github.g_c_3.ardour

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout

// DECISIONS.md 312. A window for the built-in safe-area test page (SafeAreaTest.kt): the page view is built and hosted as in an app
// window (AppActivity): a shell that pads for the bars and the keyboard, then the page view. Opened only from Settings > Diagnostics.
class SafeAreaTestActivity : Activity() {
    private var page: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        // DECISIONS.md 313: with EXTRA_NO_EDGE the window opts out of edge to edge (works on Android 15 only).
        val noEdge = intent.getBooleanExtra(EXTRA_NO_EDGE, false)
        setTheme(
            when {
                noEdge && Ui.dark -> R.style.Theme_Ardour_Dark_NoEdge
                noEdge -> R.style.Theme_Ardour_NoEdge
                Ui.dark -> R.style.Theme_Ardour_Dark
                else -> R.style.Theme_Ardour
            }
        )
        super.onCreate(savedInstanceState)
        val cover = intent.getBooleanExtra(EXTRA_COVER, false)
        Trace.log("ENGINE", "safe-area test page opened coverAtLoad=$cover noEdge=$noEdge")
        val shell = FrameLayout(this).apply { setBackgroundColor(Ui.PAPER) }
        shell.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            Ui.insetsAfterPadding(v.context, "test", insets)
        }
        val view = EngineAdapter.createAppView(this, listener, SafeAreaTest.BASE, null) { }
        page = view
        shell.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        EngineAdapter.appLoadHtml(view, SafeAreaTest.html(cover))
        setContentView(shell)
        Ui.styleWindow(window)
    }

    private val listener = object : PageListener {
        override fun onError(url: String?, kind: PageError) {}
        override fun onPage(url: String?, canGoBack: Boolean, canGoForward: Boolean) {}
        override fun onProgress(percent: Int) {}
        override fun onLoading(loading: Boolean) {}
        override fun onNavigate(url: String) {}
        override fun onFind(active: Int, total: Int) {}
    }

    override fun onDestroy() {
        page?.let { EngineAdapter.appDestroy(it) }
        page = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_COVER = "cover_at_load"
        const val EXTRA_NO_EDGE = "no_edge"
    }
}
