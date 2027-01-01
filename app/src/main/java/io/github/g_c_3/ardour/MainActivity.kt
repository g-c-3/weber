package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.SystemClock
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.PathInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.annotation.TargetApi

class MainActivity : Activity() {
    private lateinit var address: AddressField
    private val progress: PageProgress get() = address.progress
    private lateinit var startView: View
    private lateinit var searchBlock: StartSearch
    private lateinit var errorView: LinearLayout
    private lateinit var errorArt: ErrorArt
    private lateinit var errorDetail: TextView
    private var errorShownAt = 0L
    // The error screen stays up while a load started from it runs, so the engine's own plain page of the failed load is never seen
    // (DECISIONS.md 247). `errorSerial` counts shown errors; `coverHeldFor` is the one a running load waits behind.
    private var errorSerial = 0
    private var coverHeldFor = -1
    private var pendingFile: ((Int, Intent?) -> Unit)? = null
    private lateinit var errorTitle: TextView
    private lateinit var errorBody: TextView
    private lateinit var errorHost: TextView
    private lateinit var errorRetry: View
    private lateinit var errorSearch: View
    private var failedUrl: String? = null
    private var failedKind: PageError? = null
    private lateinit var buttonGroup: LinearLayout
    private lateinit var rowWave: RowWave
    private var builtDark = false
    private var builtAccent = 0
    private var builtTone = 0
    private val accentSheet = PickerSheet(this)
    // Shield Mode of the active tab (DECISIONS.md 134, 163); the Shield button shows it.
    private val privateOn: Boolean get() = EngineAdapter.activeTab()?.shield == true
    private lateinit var privateButton: IconButton
    private var startBack = false // the start screen was reached by Back through the page history (DECISIONS.md 138)
    private var lastExitBack = 0L
    private var homeOver = false // the start screen is shown over a page the user left with Home (DECISIONS.md 127)
    private lateinit var floatingBar: EditBar
    private lateinit var suggestList: SuggestionList
    private lateinit var suggest: Suggestions.Session
    private var expanded = false
    private var rowWidth = 0
    private lateinit var topRow: FrameLayout // the address row; the tab strip sits above it in the top bar
    private var idleWidth = 0
    private var widthAnim: ValueAnimator? = null
    private var loadId = 0
    private var cachedArticle: Article? = null
    private var cachedLoadId = -1
    private lateinit var topBar: View
    private lateinit var rootLayout: LinearLayout
    private val pipSaved = IntArray(3) // visibility of the bars before the small video window
    private var pipBarsHidden = false
    private var leftTheScreen = false // the app was stopped: the next resume looks at a YouTube video (DECISIONS.md 279)
    private var stoppedAfterPip = false // the app was stopped after the small window closed: the window was dismissed (DECISIONS.md 274)
    private var reader: ReaderView? = null
    private lateinit var findBar: FindBar
    private lateinit var pageArea: PullRefreshLayout
    private lateinit var twilight: TwilightOverlay
    private var finding = false
    private lateinit var backButton: IconButton
    private lateinit var tabsButton: IconButton
    private lateinit var tabSwitcher: TabSwitcher
    private lateinit var tabStrip: TabStrip
    private var pageView: View? = null // the active tab's page view in the page area (DECISIONS.md 161)
    private lateinit var forwardButton: IconButton
    private lateinit var reloadButton: IconButton
    private var loading = false
    private var hasPage = false
    private var backCallback: Any? = null
    private lateinit var video: VideoScreen // full-screen video layer over the screen (DECISIONS.md 271)

    // Ad-heavy pages show all their content long before the engine reports the load finished, because ads and
    // tracking frames keep it loading. At 90% or more the page's document state is checked until it is parsed; no timer
    // decides it (DECISIONS.md 66). Whatever still loads carries on quietly.
    private var readyPollId = -1
    private var lastPercent = 0
    private var committedId = -1

    // Only once the new page is on screen (never the page being left, whose document is long complete), the engine
    // is at 90% or more, and this load has not been polled yet.
    private fun maybePollDocument() {
        if (loading && lastPercent >= 90 && committedId == loadId && readyPollId != loadId) pollDocument(loadId)
    }

    // Trace only (DECISIONS.md 84): a line every 2 s while a page loads, at most 90 per load.
    private var beats = 0
    private val heartbeat = object : Runnable {
        override fun run() {
            if (!loading) return
            Trace.log("HEARTBEAT", "load=$loadId ${EngineAdapter.heartbeat()}")
            val beat = beats
            var answered = false
            EngineAdapter.probe { state ->
                answered = true
                Trace.log("PROBE", "load=$loadId beat=$beat state=$state")
            }
            progress.postDelayed({ if (!answered) Trace.log("PROBE", "load=$loadId beat=$beat no answer after 1.5 s") }, 1500L)
            if (++beats < 90) progress.postDelayed(this, 2000L)
        }
    }

    private fun pollDocument(id: Int) {
        readyPollId = id
        EngineAdapter.documentParsed { parsed ->
            Trace.log("POLL", "load=$id parsed=$parsed current=${loadId == id && loading}")
            if (!loading || loadId != id) return@documentParsed
            if (parsed) listener.onLoading(false) else progress.postDelayed({ if (loading && loadId == id) pollDocument(id) }, 300L)
        }
    }

    private val siteAccess by lazy { SiteAccess(this) }

    private val listener: PageListener = object : PageListener {
        override fun onPage(url: String?, canGoBack: Boolean, canGoForward: Boolean) {
            applyEffects()
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                // A page that is still reporting after Home was pressed must not bring the page back over the start screen
                // (DECISIONS.md 157); only a new load of the owner's does (beginNavigation).
                if (!homeOver) {
                    address.showUrl(url)
                    revealPage()
                }
            }
            backButton.isEnabled = if (homeOver) !startBack else canGoBack || hasPage
            forwardButton.isEnabled = canGoForward || (homeOver && startBack)
            reloadButton.isEnabled = hasPage
            refreshBack()
            refreshStrip()
        }

        override fun onError(url: String?, kind: PageError) {
            if (url != null) History.undoFresh(this@MainActivity, url)
            showError(url, kind)
        }

        override fun onVisit(url: String, tab: String) = History.add(this@MainActivity, url, tab)

        override fun onVisitName(url: String, name: String) = History.rename(this@MainActivity, url, name)

        override fun onPageIcon(url: String) = historyIconArrived(url)

        // The system file picker for a page's upload button (DECISIONS.md 187).
        @Suppress("DEPRECATION")
        override fun onChooseFile(picker: Intent, done: (Int, Intent?) -> Unit): Boolean {
            // An earlier request still open is answered as cancelled, so its page does not wait for ever.
            pendingFile?.invoke(RESULT_CANCELED, null)
            pendingFile = done
            return try {
                startActivityForResult(picker, REQUEST_FILE)
                true
            } catch (e: android.content.ActivityNotFoundException) {
                pendingFile = null
                false
            }
        }

        override fun onNavigate(url: String) = beginNavigation(url)

        override fun onFind(active: Int, total: Int) {
            if (finding) findBar.showCount(active, total)
        }

        override fun onProgress(percent: Int) {
            // The bar shows the engine's own progress. It leaves when the engine reports the load finished, or earlier
            // when the engine is at 90% or more and the page's document is parsed (DECISIONS.md 66).
            lastPercent = percent
            if (percent >= 40) releaseErrorCover()
            progress.update(percent / 100f)
            maybePollDocument()
        }

        // Open links in apps (DECISIONS.md 242): Always does what it did before; Ask shows a card first; Never keeps the link in Ardour.
        override fun onExternal(url: String): Boolean {
            val storePage = ExternalLinks.isStorePage(android.net.Uri.parse(url))
            when (Prefs.getString(this@MainActivity, Prefs.APP_LINKS, Prefs.APPS_ALWAYS)) {
                Prefs.APPS_NEVER -> {
                    if (storePage) return false
                    pageArea.post { showNotice("Link to another app not opened") }
                    return true
                }
                Prefs.APPS_ASK -> {
                    val scheme = android.net.Uri.parse(url).scheme ?: "this"
                    pageArea.post {
                        sheet.show(
                            title = "Open in another app?",
                            body = "The page asks to open a \"$scheme\" link in another app.",
                            confirm = "Open",
                        ) { openExternalNow(url) }
                    }
                    return true
                }
            }
            return openExternalNow(url)
        }

        // Web links go to their app only with "Always", and never from a Shield or Stealth tab (DECISIONS.md 350).
        override fun onWebLink(url: String): Boolean =
            EngineAdapter.activeTab()?.shield != true &&
                Prefs.getString(this@MainActivity, Prefs.APP_LINKS, Prefs.APPS_ALWAYS) == Prefs.APPS_ALWAYS &&
                ExternalLinks.openClaimed(this@MainActivity, url)

        private fun openExternalNow(url: String): Boolean {
            val uri = android.net.Uri.parse(url)
            if (ExternalLinks.isStorePage(uri)) return ExternalLinks.openInStore(this@MainActivity, url)
            val outcome = ExternalLinks.open(this@MainActivity, url)
            if (!outcome.opened) {
                val next = outcome.loadInstead
                if (next != null) pageArea.post { submit(next) } else pageArea.post { showNotice("No app can open this link") }
            }
            return outcome.opened
        }

        override fun onTabOpened(index: Int) {
            saveTabState()
            activate(index)
        }

        // A page that closes its own window gets no Undo and is not listed (DECISIONS.md 394).
        override fun onTabCloseRequest(index: Int) = closeTab(index, false)

        // No Shield question: the tab showed nothing, and the save card stays over the page that asked for the file.
        override fun onDownloadTabSpent(tab: Tab, opener: Tab) {
            if (EngineAdapter.activeTab() === tab) {
                saveTabState()
                activate(EngineAdapter.tabs.indexOf(opener))
            }
            removeTab(tab)
        }

        override fun onFullscreenShow(view: View) {
            if (::video.isInitialized) video.show(view)
        }

        override fun onFullscreenHide() {
            if (::video.isInitialized) video.hide()
        }

        override fun onTabLimit() = showNotice("Tab limit reached (${EngineAdapter.maxTabs})")

        override fun onHold(held: Held): Boolean {
            if (sheet.showing || linkCard.showing || peekCard.showing) return true
            showHeld(held) { onDownload(it) }
            return true
        }

        // Search from the text selection menu (DECISIONS.md 228): a new tab, a Shield tab when this one is, searching the text.
        override fun onSearchSelection(text: String, where: SelectionAction) {
            val query = text.trim().replace(Regex("\\s+"), " ").take(300)
            if (query.isEmpty()) {
                showNotice("Couldn't read the highlighted text")
                return
            }
            if (EngineAdapter.tabs.size >= EngineAdapter.maxTabs) {
                showNotice("Tab limit reached (${EngineAdapter.maxTabs})")
                return
            }
            val from = EngineAdapter.activeTab()
            // Plain Search keeps the kind of tab: what was highlighted in a Stealth tab never goes to the normal profile.
            val stealth = where == SelectionAction.SEARCH && from?.stealth == true
            openNewTabBare(where == SelectionAction.SHIELD || (where == SelectionAction.SEARCH && from?.shield == true), stealth)
            val target = UrlInput.searchUrl(query)
            EngineAdapter.load(target)
            leaveAddress()
            beginNavigation(target)
        }

        override fun onReadSelection(text: String) = readSelection(text)

        override fun onSiteAccess(host: String, kinds: List<String>, done: (Set<String>) -> Unit) = siteAccess.request(host, kinds, EngineAdapter.activeStealth(), done)

        override fun onPopupBlocked(host: String?) = showNotice("Pop-up blocked" + (host?.let { " on $it" } ?: ""))

        // A page offers a file (DECISIONS.md 302): refuse what cannot be saved with a notice, else ask first.
        override fun onDownload(offer: Downloads.Offer) {
            if (!Prefs.get(this@MainActivity, Prefs.DOWNLOADS, true)) {
                Trace.log("DOWNLOAD", "switch off")
                showNotice("Saving files is off in Settings")
                return
            }
            val why = Downloads.refusal(offer)
            if (why != null) {
                Trace.log("DOWNLOAD", "refused scheme=${offer.scheme}")
                showNotice(why)
                return
            }
            Downloads.onResult = { showNotice(it) }
            // A page-made file: the page keeps it ready now, because many pages drop the address a moment after the tap, and
            // tells its name and type (the engine passes neither for a blob), then the card is shown (DECISIONS.md 304).
            if (offer.scheme == "blob") {
                EngineAdapter.blobHold(offer.url)
                EngineAdapter.blobInfo(offer) { named -> askSave(named) }
                return
            }
            askSave(offer)
        }

        private fun askSave(given: Downloads.Offer) {
            val tab = EngineAdapter.activeTab()
            val isPrivate = tab?.shield == true || tab?.stealth == true
            val offer = if (isPrivate) given.asPrivate() else given
            // A page can offer several files at once ("download all"): each gets its own card, one after another (DECISIONS.md 302).
            if (saveCard != null) {
                if (saveQueue.size < SAVE_QUEUE_MOST) saveQueue.addLast(offer to isPrivate)
                Trace.log("DOWNLOAD", "card waiting=${saveQueue.size}")
                return
            }
            // Another kind of card is up: the offer is not shown, as before.
            if (sheet.showing) {
                Trace.log("DOWNLOAD", "offer met another card")
                return
            }
            showSaveCard(offer, isPrivate)
        }

        private fun nextSaveCard() {
            if (saveCard != null || sheet.showing) return
            val (offer, isPrivate) = saveQueue.removeFirstOrNull() ?: return
            showSaveCard(offer, isPrivate)
        }

        private fun showSaveCard(offer: Downloads.Offer, isPrivate: Boolean) {
            val card = SaveCard(this@MainActivity, offer, isPrivate) { pickSaveFolder() }
            saveCard = card
            sheet.show(
                title = "",
                body = "",
                confirm = "Save",
                strongConfirm = true,
                content = card.view,
                // Posted: the Save button's own action runs after the card has closed.
                onDismiss = {
                    saveCard = null
                    pageArea.post { nextSaveCard() }
                },
                onConfirm = {
                    askNotifications()
                    val chosen = offer.named(card.name, null)
                    chosen.folder = card.folder
                    card.remember()
                    Trace.log("DOWNLOAD", "card numbered=${card.name != offer.name} folder=${card.folder != null}")
                    val started = when (chosen.scheme) {
                        "blob" -> Downloads.startBlob(this@MainActivity, chosen)?.let { EngineAdapter.blobSend(it, chosen.url); true } ?: false
                        "data" -> Downloads.saveData(this@MainActivity, chosen)
                        else -> Downloads.start(this@MainActivity, chosen)
                    }
                    showNotice(if (started) "Saving ${chosen.name}" else "Could not start the download")
                },
            )
            card.onReady = { sheet.setReady(it) }
        }

        // Android 13 and newer: the notification of a running download needs this permission, asked once at the first save. A no
        // changes nothing but the notification.
        private fun askNotifications() {
            if (Build.VERSION.SDK_INT < 33) return
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            if (Prefs.get(this@MainActivity, Prefs.ASKED_NOTIFY, false)) return
            Prefs.set(this@MainActivity, Prefs.ASKED_NOTIFY, true)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 9101)
        }

        override fun onCommitVisible() {
            committedId = loadId
            Trace.log("UI", "commit load=$loadId")
            maybePollDocument()
        }

        override fun onLoading(loading: Boolean) {
            this@MainActivity.loading = loading
            BackgroundService.loading = loading
            if (loading) {
                loadId++
                lastPercent = 0
            }
            Trace.log("UI", "loading=$loading load=$loadId")
            progress.removeCallbacks(heartbeat)
            if (loading) {
                beats = 0
                progress.postDelayed(heartbeat, 2000L)
            }
            // A load that starts more than 1.5 s after the error is the person's retry; the engine's own error page loads right
            // after the error and must not count. The screen goes when the new page is really loading or the load ends without a new error.
            if (loading && errorView.visibility == View.VISIBLE && SystemClock.uptimeMillis() - errorShownAt > 1500L) coverHeldFor = errorSerial
            if (!loading) releaseErrorCover()
            if (loading && finding) closeFind()
            if (!loading) pageArea.finish()
            if (!loading) refreshStrip()
            if (!loading) bookmarkPageLoaded()
            if (!loading) historyPageLoaded()
            reloadButton.kind = if (loading) IconButton.Kind.STOP else IconButton.Kind.RELOAD
            // Until the engine reports its first progress the bar sweeps, so a slow connection looks alive.
            address.setLoading(loading)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.applyTheme(this)
        setTheme(Ui.windowTheme(this))
        super.onCreate(savedInstanceState)
        BackgroundService.watch(this)
        Ui.cutoutIntoWindow(this, window)
        builtDark = Ui.dark
        builtAccent = Ui.EMBER
        builtTone = Ui.tone
        CrashLog.install(this)
        EngineAdapter.sweepAutoCookies(this)
        WebApps.prune(this)
        // The ad and tracker host lists load once, off the main thread (DECISIONS.md 189).
        Thread { Blocker.load(applicationContext) }.start()
        // History is read once, off the main thread, so the first visit does not wait for it.
        Thread { History.all(applicationContext) }.start()
        SearchEngines.load(this)
        Screens.settingsOpen = false
        WebBridge.installHandler = { view -> installFromPage(view) }
        // Tabs kept for one restart after an icon change come back before the screen is built (DECISIONS.md 185); the saved
        // session comes back by the Restore tabs choice (DECISIONS.md 253).
        if (TabStore.pendingRestore) {
            TabStore.pendingRestore = false
            EngineAdapter.destroy(keepTabs = false)
            TabStore.restoreSession(this)
        } else if (savedInstanceState == null) {
            TabStore.restore(this)
            val restoreChoice = Prefs.getString(this, Prefs.RESTORE_TABS, Prefs.RESTORE_ALWAYS)
            if (EngineAdapter.tabs.isEmpty() && restoreChoice == Prefs.RESTORE_ALWAYS) TabStore.restoreSession(this)
            askRestore = EngineAdapter.tabs.isEmpty() && restoreChoice == Prefs.RESTORE_ASK && TabStore.sessionCount(this) > 0
        }
        TabStore.flush = { saveTabState() }
        val gateMessage = buildScreen()
        if (gateMessage == null) restoreTabState()
        if (gateMessage == null && askRestore) {
            askRestore = false
            askOpen = true
            val count = TabStore.sessionCount(this)
            window.decorView.post {
                sheet.show(
                    "Restore your tabs?", if (count == 1) "1 tab from last time." else "$count tabs from last time.", "Restore",
                    cancelLabel = "Start fresh", onCancelTap = { askOpen = false },
                ) {
                    askOpen = false
                    TabStore.pendingRestore = true
                    recreate()
                }
            }
        }
        if (gateMessage == null && savedInstanceState == null) handleLink(intent)
    }

    // The whole browser screen: the gate message when the engine is too old, else the browser with the tab list beside it.
    // Built at launch and again, in place, when the theme changes (DECISIONS.md 164).
    @Suppress("DEPRECATION")
    private fun buildScreen(): String? {
        EngineAdapter.exitFullscreen()
        pipBarsHidden = false // new bars are built
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.PAPER)
            isFocusableInTouchMode = true
        }
        val match = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val gateMessage = EngineAdapter.launchGateMessage(this)
        if (gateMessage != null) {
            // Gate unmet: message and Play Store button only, nothing is loaded (DECISIONS.md 28, 34).
            root.addView(gateView(gateMessage), match)
        } else {
            buildBrowser(root)
        }
        // Target SDK 36 draws edge to edge; keep the page clear of the system bars and the keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                spaceTopBar()
            } else {
                v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom,
                )
                spaceTopBar()
            }
            insets
        }
        // The tab list covers the whole screen, so it sits beside the browser, not inside it (DECISIONS.md 162).
        val screen = FrameLayout(this)
        screen.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (gateMessage == null) screen.addView(tabSwitcher, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(screen)
        video = VideoScreen(this, screen)
        Ui.styleWindow(window)
        applySecure()
        root.requestFocus()
        return gateMessage
    }

    // The screen was built with the other theme (Settings choice, or the phone's setting while the choice is System), the other
    // accent colour (the colour menu, DECISIONS.md 197) or the other tone (DECISIONS.md 219).
    private fun restyleIfNeeded(): Boolean {
        Ui.applyTheme(this)
        val darkStale = ::pageArea.isInitialized && EngineAdapter.darkPagesStale(this)
        if ((Ui.dark == builtDark && Ui.EMBER == builtAccent && Ui.tone == builtTone && !darkStale) || !::pageArea.isInitialized) return false
        // Built again in place: the page views are taken out of the old screen and put into the new one, so every tab
        // keeps its page, history and scroll (DECISIONS.md 164).
        finishClose()
        saveTabState()
        if (finding) closeFind()
        if (reader != null) closeReader()
        Listen.stop()
        hideListenBar()
        saveQueue.clear()
        sheet.dismiss()
        cropScreen.dismiss()
        linkCard.dismiss()
        peekCard.drop()
        widthAnim?.cancel()
        endBubble()
        noticeToken++
        topNoticeView = null
        noticeLive = false
        noticeExiting = false
        noticePending = null
        // Sizes measured for the old top bar: the new one is sized again when its row width is known (DECISIONS.md 165).
        rowWidth = 0
        idleWidth = 0
        expanded = false
        pageView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        pageView = null
        // Views built for the other Darker pages choice are ended here, their history kept (DECISIONS.md 205).
        if (darkStale) EngineAdapter.dropStaleViews(this)
        setTheme(Ui.windowTheme(this))
        builtDark = Ui.dark
        builtAccent = Ui.EMBER
        builtTone = Ui.tone
        if (buildScreen() == null) {
            showTabState()
            refreshShield()
            EngineAdapter.themeChanged()
        }
        return true
    }

    // singleTask: a link from another app arrives here while Ardour is already open.
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_BOOKMARKS && resultCode == RESULT_OK) {
            data?.getStringExtra(BookmarksActivity.URL)?.let { openBookmark(it) }
        }
        if (requestCode == REQUEST_HISTORY && resultCode == RESULT_OK) {
            data?.getStringExtra(HistoryActivity.URL)?.let { openVisit(it) }
        }
        if (requestCode == REQUEST_PIN_PICTURE) {
            data?.data?.takeIf { resultCode == RESULT_OK }?.let { readPinPicture(it) }
        }
        if (requestCode == REQUEST_SAVE_FOLDER) {
            val tree = data?.data
            if (resultCode == RESULT_OK && tree != null && SaveFolder.keep(this, tree)) saveCard?.setFolder(tree)
        }
        if (requestCode == REQUEST_FILE) {
            val done = pendingFile
            pendingFile = null
            if (resultCode == RESULT_OK) BackgroundService.filesChosen()
            done?.invoke(resultCode, data)
        }
    }

    override fun onNewIntent(intent: Intent) {
        // Opened again from the icon while Settings was the open screen: Settings comes back (DECISIONS.md 186).
        if (intent.action == Intent.ACTION_MAIN && Screens.settingsOpen) startActivity(Intent(this, SettingsActivity::class.java))
        super.onNewIntent(intent)
        setIntent(intent)
        if (::pageArea.isInitialized) handleLink(intent)
    }

    // Links from other apps: only http and https with a host are opened (DECISIONS.md 54).
    private fun handleLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        val uri = intent.data ?: return
        val scheme = uri.scheme?.lowercase() ?: return
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrEmpty()) return
        if (finding) closeFind()
        if (reader != null) closeReader()
        if (tabSwitcher.showing) tabSwitcher.hide()
        peekCard.drop()
        EngineAdapter.load(uri.toString())
        beginNavigation(uri.toString())
        leaveAddress()
    }

    private fun px(n: Int) = Ui.dp(this, n)

    // The top row sits 1 dp above the top of the page area, between the old lift of 7 dp and the gap of 5 dp (DECISIONS.md 105, 171, 172).
    private fun spaceTopBar() {
        if (!::topBar.isInitialized) return
        (topBar.layoutParams as? LinearLayout.LayoutParams)?.let {
            if (it.topMargin != -px(1)) {
                it.topMargin = -px(1)
                topBar.layoutParams = it
            }
        }
    }

    // Builds the browser screen: top row of address and buttons, page area, start and error views, find bar; wires the engine.
    private fun buildBrowser(root: LinearLayout) {
        rootLayout = root
        backButton = IconButton(this, IconButton.Kind.BACK).apply {
            contentDescription = "Back"
            isEnabled = false
            setOnClickListener { stepBack() }
            onSwipeDown = { stepBack() }
        }
        forwardButton = IconButton(this, IconButton.Kind.FORWARD).apply {
            contentDescription = "Forward"
            isEnabled = false
            setOnClickListener { stepForward() }
            onSwipeDown = { stepForward() }
        }
        reloadButton = IconButton(this, IconButton.Kind.RELOAD).apply {
            contentDescription = "Reload"
            isEnabled = false
            setOnClickListener { if (loading) EngineAdapter.stop() else EngineAdapter.reload() }
            onSwipeDown = { if (loading) EngineAdapter.stop() else EngineAdapter.reload() }
        }
        val homeButton = IconButton(this, IconButton.Kind.HOME).apply {
            contentDescription = "Home"
            setOnClickListener { goHome() }
            onSwipeDown = { goHome() }
            // A long press is the exit button (DECISIONS.md 252): the chosen Delete on exit level runs, then the app closes.
            setOnLongClickListener {
                finishClose()
                EngineAdapter.deleteOnExit(this@MainActivity)
                this@MainActivity.finishAndRemoveTask()
                true
            }
        }
        tabsButton = IconButton(this, IconButton.Kind.TABS).apply {
            contentDescription = "Tabs"
            setOnClickListener { openTabs() }
            onSwipeDown = { openTabs() }
            // A long press opens a new tab (DECISIONS.md 165).
            setOnLongClickListener {
                newTabFromBar()
                true
            }
        }
        privateButton = IconButton(this, IconButton.Kind.PRIVATE).apply {
            contentDescription = if (privateOn) "Shield Mode, on" else "Shield Mode, off"
            if (privateOn) setOn(true)
            setOnClickListener { togglePrivate(this) }
            setOnLongClickListener {
                quickClean(this)
                true
            }
            onSwipeDown = { togglePrivate(this) }
        }
        val menuButton = IconButton(this, IconButton.Kind.MENU).apply {
            contentDescription = "Menu"
            setOnClickListener { showMenu(this) }
            onSwipeDown = { showMenu(this) }
            // A long press opens the colour menu (DECISIONS.md 197).
            setOnLongClickListener {
                showAccentMenu()
                true
            }
        }
        // One top row: the address pill at the left, seven equal buttons at the right edge. Editing the address
        // widens the pill over the buttons (setExpanded).
        buttonGroup = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (b in listOf(backButton, forwardButton, reloadButton, homeButton, tabsButton, privateButton, menuButton)) {
                // The menu button is narrower; the other six share its room (DECISIONS.md 169).
                addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, if (b === menuButton) 0.7f else 1f))
            }
        }
        address = AddressField(this, ::submit, ::onAddressFocus).also { bar ->
            // A page open: its site settings (not in a Shield tab). The start page: Settings, where the defaults are.
            // Swipe left copies the address, swipe right shares it, a long press pastes the clipboard and goes (DECISIONS.md 195).
            bar.onSwipeLeft = { bar.shownUrl?.let { copyText(it, if (bar.hasAddress) "Address copied" else "Copied") } }
            bar.onSwipeRight = { bar.shownUrl?.let { shareText(it) } }
            bar.onHold = { pasteAndGo(false) }
            bar.onSwipeUp = {
                if (EngineAdapter.currentUrl() != null && siteHost() != null) {
                    openSiteSettings()
                } else {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            }
        }
        rowWave = RowWave(this, { buttonGroup }) { maxOf(buttonGroup.left, address.right).toFloat() }
        val bar = FrameLayout(this).apply {
            clipChildren = false
            addView(buttonGroup, FrameLayout.LayoutParams(px(150), Ui.sdp(this@MainActivity, ROW_HEIGHT), Gravity.END or Gravity.TOP))
            addView(address, FrameLayout.LayoutParams(px(150), Ui.sdp(this@MainActivity, ROW_HEIGHT), Gravity.START or Gravity.TOP))
            addView(rowWave, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> sizeTopRow(r - l) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(px(10), 0, px(10), 0)
        }
        topRow = bar
        // The loading line lives inside the pill, so the row is only as tall as the pill plus room for its glow.
        top.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.sdp(this, ROW_HEIGHT) + px(2)))
        // The tab strip above the row, when the Settings switch is on (DECISIONS.md 173).
        tabStrip = TabStrip(this, ::switchTo, ::closeTabAt, ::moveTab)
        tabStrip.visibility = if (Prefs.get(this, Prefs.TOP_TABS)) View.VISIBLE else View.GONE
        top.addView(tabStrip, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TabSizes.height(this)).apply { bottomMargin = px(4) })
        topBar = top
        root.clipToPadding = false
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val content = PullRefreshLayout(
            this,
            { hasPage && errorView.visibility != View.VISIBLE && !(::tabSwitcher.isInitialized && tabSwitcher.showing) && EngineAdapter.atTop() },
            { EngineAdapter.reload() },
        )
        pageArea = content
        val fill = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val first = EngineAdapter.createView(this, listener) { root.post { recreate() } }
        pageView = first
        content.addView(first, fill)
        // Above every page view (a page view is always added at index 0), below the bars (DECISIONS.md 207).
        twilight = TwilightOverlay(this)
        content.addView(twilight, fill)
        EngineAdapter.cleanLeftover(this)
        startView = startScreen()
        content.addView(startView, fill)
        errorView = errorScreen().apply { visibility = View.GONE }
        content.addView(errorView, fill)
        content.attachIndicator()
        floatingBar = newFloatingBar()
        address.input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                floatingBar.refresh(!s.isNullOrEmpty(), clipboardHasText())
                if (address.input.hasFocus() && !address.filling) {
                    suggestList.showPages(History.matches(this@MainActivity, s?.toString().orEmpty()))
                    suggest.query(s?.toString().orEmpty())
                } else {
                    closeSuggestions()
                }
            }
        })
        content.addView(floatingBar, floatingBarParams())
        suggestList = SuggestionList(this) { pick ->
            closeSuggestions()
            submit(pick)
        }
        suggest = Suggestions.Session { suggestList.showItems(it) }
        content.addView(
            suggestList,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                marginStart = px(10)
                marginEnd = px(10)
                topMargin = px(8) + Ui.sdp(this@MainActivity, 36) + px(10) + px(8)
            },
        )
        tabSwitcher = TabSwitcher(this, ::switchTo, ::closeTabAt, ::openNewTab, ::showRecent) {
            applySecure()
            // The sheet is closing: the top bar comes back (DECISIONS.md 232).
            topBar.animate().cancel()
            topBar.animate().alpha(1f).setDuration(220).start()
        }.also { sheet ->
            // The four buttons sit exactly where the address row is, and the top bar is hidden while the sheet is up, so the
            // translucent sheet shows only the page behind it (DECISIONS.md 232).
            sheet.rowBounds = {
                val row = address.parent as? View
                if (row == null || row.width == 0) {
                    null
                } else {
                    val at = IntArray(2)
                    address.getLocationOnScreen(at)
                    val rowAt = IntArray(2)
                    row.getLocationOnScreen(rowAt)
                    android.graphics.Rect(rowAt[0], at[1], rowAt[0] + row.width, at[1] + address.height)
                }
            }
            sheet.barEdge = {
                val at = IntArray(2)
                topBar.getLocationOnScreen(at)
                if (topBar.height == 0) null else at[1] + topBar.height
            }
            sheet.onOpening = {
                topBar.animate().cancel()
                topBar.animate().alpha(0f).setDuration(160).start()
            }
        }
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        findBar = FindBar(this, { EngineAdapter.findAll(it) }, { EngineAdapter.findNext(it) }, ::closeFind).apply { visibility = View.GONE }
        root.addView(findBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        Ui.enter(listOf(top, startView))
        refreshTabCount()
        refreshBack()
    }

    private fun newFloatingBar() = EditBar(
        this,
        onCopy = { copyAddress() },
        onPaste = { pasteIntoAddress() },
        onClear = { address.input.setText("") },
        onGo = { submit(address.input.text.toString()) },
    )

    private fun floatingBarParams() =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = px(8) }

    // The system font size changed: the top row and the edit bar follow it in place; the page and its history stay
    // (DECISIONS.md 112).
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::floatingBar.isInitialized) return
        if (restyleIfNeeded()) return
        val row = Ui.sdp(this, ROW_HEIGHT)
        buttonGroup.layoutParams.height = row
        address.layoutParams.height = row
        // The row is held by name: the tab strip is the top bar's first child.
        topRow.layoutParams.height = row + px(2)
        tabStrip.layoutParams.height = TabSizes.height(this)
        tabStrip.requestLayout()
        address.applyScale()
        val old = floatingBar
        floatingBar = newFloatingBar().also {
            it.visibility = old.visibility
            it.alpha = old.alpha
            it.translationY = old.translationY
        }
        pageArea.removeView(old)
        pageArea.addView(floatingBar, floatingBarParams())
        floatingBar.refresh(address.input.text.isNotEmpty(), clipboardHasText())
        val width = rowWidth
        rowWidth = 0
        sizeTopRow(width)
        buttonGroup.requestLayout()
        address.requestLayout()
        topRow.requestLayout()
    }

    // Row width known: the pill takes half of it as before, seven equal buttons share the other half; on a narrow
    // screen the buttons keep 30 dp and the pill gives way (DECISIONS.md 127, 128).
    private fun sizeTopRow(w: Int) {
        if (w <= 0 || w == rowWidth) return
        rowWidth = w
        val gap = px(8)
        val each = maxOf((w - gap - (w - gap) / 2) / 7, px(30))
        idleWidth = w - gap - each * 7
        val buttons = buttonGroup.layoutParams as FrameLayout.LayoutParams
        buttons.width = each * 7
        buttonGroup.layoutParams = buttons
        val pill = address.layoutParams as FrameLayout.LayoutParams
        pill.width = if (expanded) w else idleWidth
        address.layoutParams = pill
    }

    // Copy action of the floating bar over the page while the address is edited.
    private fun copyAddress() = Clipboard.copy(this, address.input.text.toString())

    private var topNoticeView: TextView? = null
    private var bubbleDrop = 0f
    private var bubbleGrow = 0f
    private var bubbleFold = 0f
    private var bubbleAnims = ArrayList<ValueAnimator>()

    // One notice at a time (DECISIONS.md 227, 232). `noticeLive` while one is on screen or on its way in or out; a new one that
    // arrives meanwhile waits in `noticePending` while the old one fades out quickly from wherever it is.
    private var noticeLive = false
    private var noticeBubble = false
    private var noticeExiting = false
    private var noticePending: Pair<String, Boolean>? = null
    private var noticeToken = 0

    // A notice fades in and out in one place, below the address bar. Only the New Tab notice (`bubble`) drops in as a circle,
    // bubbles out into a pill, folds back and fades out where it is. Semi-transparent, a thin accent rim.
    private fun showNotice(text: String, bubble: Boolean = false) {
        val v = noticeTextView()
        if (!noticeLive) {
            playNotice(v, text, bubble)
            return
        }
        noticePending = text to bubble
        if (noticeExiting) return
        noticeExiting = true
        noticeToken++
        endBubble()
        v.removeCallbacks(hideTopNotice)
        v.animate().cancel()
        val ms = (130f * v.alpha).toLong().coerceAtLeast(40L)
        v.animate().alpha(0f).setDuration(ms).withEndAction {
            noticeExiting = false
            noticeLive = false
            val next = noticePending
            noticePending = null
            if (next != null) playNotice(v, next.first, next.second)
        }.start()
    }

    private fun noticeTextView(): TextView = topNoticeView ?: TextView(this).apply {
        textSize = 14f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(Ui.INK)
        gravity = Gravity.CENTER
        maxWidth = resources.displayMetrics.widthPixels - px(56)
        setPadding(px(18), px(9), px(18), px(9))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Ui.cardAlpha(0xF7))
            cornerRadius = px(22).toFloat()
            setStroke(px(2), Ui.accentA(0xB0))
        }
        elevation = px(6).toFloat()
        outlineSpotShadowColor = Ui.accentA(0x50)
        visibility = View.INVISIBLE
        pageArea.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(12) })
    }.also { topNoticeView = it }

    private fun playNotice(v: TextView, text: String, bubble: Boolean) {
        noticeLive = true
        noticeBubble = bubble
        val token = ++noticeToken
        v.text = text
        endBubble()
        v.removeCallbacks(hideTopNotice)
        v.animate().cancel()
        val hold = 1300L + minOf(text.length, 80) * 25L
        v.alpha = 0f
        v.visibility = View.INVISIBLE
        // Messages sit low on the page, above the thumb (DECISIONS.md 365); only the New Tab bubble drops from the top.
        v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = (if (bubble) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
            topMargin = if (bubble) px(12) else 0
            bottomMargin = if (bubble) 0 else px(96)
        }
        v.textSize = if (bubble) 14f else 15f
        if (!bubble) {
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationY = 0f
            v.setTextColor(Ui.INK)
            v.visibility = View.VISIBLE
            v.animate().alpha(1f).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator()).withEndAction {
                if (token == noticeToken) v.postDelayed(hideTopNotice, hold)
            }.start()
            return
        }
        bubbleDrop = 0f
        bubbleGrow = 0f
        bubbleFold = 0f
        // Started once the pill has its size: the circle it starts from is worked out from it.
        v.post {
            if (token != noticeToken) return@post
            applyBubble()
            v.visibility = View.VISIBLE
            val drop = bubbleAnimator(0f, 1f, 460L, 0L, SpringInterpolator()) { bubbleDrop = it }
            val grow = bubbleAnimator(0f, 1f, 520L, 260L, SpringInterpolator()) { bubbleGrow = it }
            grow.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (token == noticeToken && bubbleAnims.contains(grow) && bubbleGrow >= 1f) v.postDelayed(hideTopNotice, hold)
                }
            })
            bubbleAnims.addAll(listOf(drop, grow))
            drop.start()
            grow.start()
        }
    }

    private fun bubbleAnimator(from: Float, to: Float, ms: Long, delay: Long, ease: android.animation.TimeInterpolator, set: (Float) -> Unit) =
        ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            startDelay = delay
            interpolator = ease
            addUpdateListener {
                set(it.animatedValue as Float)
                applyBubble()
            }
        }

    private fun endBubble() {
        val running = ArrayList(bubbleAnims)
        bubbleAnims.clear()
        for (a in running) a.cancel()
    }

    // The three stages decide everything the bubble shows: dropping in (position, fade), growing from a circle into the
    // pill (size, then the text), folding back (the same in reverse), then fading out where it stopped.
    private fun applyBubble() {
        val v = topNoticeView ?: return
        if (v.width == 0 || v.height == 0) return
        val round = px(26).toFloat()
        val smallX = (round / v.width).coerceAtMost(1f)
        val smallY = (round / v.height).coerceAtMost(1f)
        val foldT = (bubbleFold / 0.65f).coerceIn(0f, 1f)
        val fold = foldT * foldT * (3f - 2f * foldT)
        val open = bubbleGrow * (1f - fold)
        v.scaleX = smallX + (1f - smallX) * open
        v.scaleY = smallY + (1f - smallY) * open
        // Starts above its place and comes to rest 90 dp lower (2.5 times the first drop of 36 dp); never moves again.
        v.translationY = -px(36) + px(90) * bubbleDrop
        v.alpha = minOf(bubbleDrop * 3f, 1f) * (1f - ((bubbleFold - 0.6f) / 0.4f).coerceIn(0f, 1f))
        val ink = (255 * ((open - 0.5f) / 0.4f).coerceIn(0f, 1f)).toInt()
        v.setTextColor((Ui.INK and 0x00FFFFFF) or (ink shl 24))
    }

    // The end of a notice: the bubble folds and fades away where it is; any other notice just fades out.
    private val hideTopNotice = Runnable {
        val v = topNoticeView ?: return@Runnable
        if (!noticeBubble) {
            v.animate().alpha(0f).setDuration(320).withEndAction {
                if (!noticeExiting) {
                    v.visibility = View.INVISIBLE
                    noticeLive = false
                }
            }.start()
            return@Runnable
        }
        val fold = bubbleAnimator(0f, 1f, 780L, 0L, android.view.animation.AccelerateDecelerateInterpolator()) { bubbleFold = it }
        fold.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (bubbleFold >= 1f && !noticeExiting) {
                    v.visibility = View.INVISIBLE
                    noticeLive = false
                }
            }
        })
        bubbleAnims.add(fold)
        fold.start()
    }

    // Whether the clipboard holds text; the content is read once per copied clip (DECISIONS.md 124).
    private fun clipboardHasText(): Boolean = Clipboard.hasText(this)

    private fun pasteIntoAddress() {
        val text = Clipboard.text(this)
        if (text.isEmpty()) {
            floatingBar.refresh(address.input.text.isNotEmpty(), clipboardHasText())
            return
        }
        val field = address.input
        val a = field.selectionStart.coerceAtLeast(0)
        val b = field.selectionEnd.coerceAtLeast(0)
        field.text.replace(minOf(a, b), maxOf(a, b), text)
        floatingBar.refresh(field.text.isNotEmpty(), clipboardHasText())
    }

    // The pill widens from half the row to the full row, left to right, over the buttons; they fade away.
    private fun setExpanded(on: Boolean) {
        if (expanded == on) return
        expanded = on
        widthAnim?.cancel()
        if (rowWidth > 0) {
            val from = (address.layoutParams as FrameLayout.LayoutParams).width
            widthAnim = ValueAnimator.ofInt(from, if (on) rowWidth else idleWidth).apply {
                duration = 340
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener {
                    val pill = address.layoutParams as FrameLayout.LayoutParams
                    pill.width = it.animatedValue as Int
                    address.layoutParams = pill
                }
                start()
            }
        }
        buttonGroup.animate().cancel()
        buttonGroup.animate().alpha(if (on) 0f else 1f).translationX(if (on) px(24).toFloat() else 0f)
            .setDuration(if (on) 200L else 280L).start()
        floatingBar.animate().cancel()
        if (on) {
            floatingBar.refresh(address.input.text.isNotEmpty(), clipboardHasText())
            floatingBar.visibility = View.VISIBLE
            floatingBar.playIn()
            floatingBar.translationY = -px(10).toFloat()
            floatingBar.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(380)
                .setInterpolator(SpringInterpolator()).start()
        } else {
            floatingBar.animate().alpha(0f).translationY(-px(6).toFloat()).setStartDelay(0).setDuration(160)
                .setInterpolator(android.view.animation.LinearInterpolator())
                .withEndAction { if (!expanded) floatingBar.visibility = View.GONE }.start()
        }
    }

    // Wordmark in the ember gradient over a quiet hint; shown until the first page starts.
    // Fresh page: the search block (box, voice language, mic, search engine) above the name (DECISIONS.md 117).
    private fun startScreen(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Ui.PAPER)
        clipChildren = false
        searchBlock = StartSearch(this@MainActivity) { submit(it) }.also {
            it.onEngineChanged = { address.refreshHint() }
            it.onCopyTyped = { text -> copyText(text, "Copied") }
            it.onShareTyped = { text -> shareText(text) }
            it.onPasteAndGo = { pasteAndGo(true) }
            it.onBoxFocus = { focused -> fadeField(address, !focused, -1f) }
        }
        addView(searchBlock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = px(24)
            marginEnd = px(24)
        })
        val mark = TextView(context).apply {
            text = "Ardour"
            textSize = 44f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            letterSpacing = -0.03f
            setTextColor(Ui.EMBER)
            paint.shader = LinearGradient(0f, 0f, paint.measureText("Ardour"), 0f, Ui.EMBER, Ui.AMBER, Shader.TileMode.CLAMP)
            setPadding(0, Ui.dp(context, 28), 0, Ui.dp(context, 96))
        }
        addView(mark, centered())
        // A short page area (landscape, or the keyboard up) has no room for the generous padding, which cut the name off.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            val tight = bottom - top < Ui.dp(context, 520)
            mark.setPadding(0, Ui.dp(context, if (tight) 10 else 28), 0, Ui.dp(context, if (tight) 10 else 96))
        }
    }

    private fun centered() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { gravity = Gravity.CENTER_HORIZONTAL }

    // Shown over the engine's own error page: ring, plain words, one action.
    private fun errorScreen(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(Ui.PAPER)
        isClickable = true
        val pad = Ui.dp(context, 32)
        setPadding(pad, pad, pad, Ui.dp(context, 64))
        errorArt = ErrorArt(context)
        // A short page area (a phone on its side) drops the drawing and most of the padding, so that Try again stays on screen.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            val tight = bottom - top < Ui.dp(context, 440)
            post {
                errorArt.visibility = if (tight) View.GONE else View.VISIBLE
                errorTitle.setPadding(0, Ui.dp(context, if (tight) 0 else 28), 0, Ui.dp(context, 8))
                setPadding(pad, if (tight) Ui.dp(context, 8) else pad, pad, Ui.dp(context, if (tight) 8 else 64))
            }
        }
        addView(errorArt, LinearLayout.LayoutParams(Ui.dp(context, 150), Ui.dp(context, 150)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        errorTitle = Ui.title(context, "").apply {
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 28), 0, Ui.dp(context, 8))
        }
        addView(errorTitle)
        errorBody = Ui.body(context, "").apply {
            textSize = 16f
            gravity = Gravity.CENTER
        }
        addView(errorBody)
        errorHost = Ui.body(context, "").apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 12), 0, Ui.dp(context, 6))
        }
        addView(errorHost)
        errorDetail = Ui.body(context, "").apply {
            gravity = Gravity.CENTER
            textSize = 12f
            alpha = 0.7f
            setPadding(0, 0, 0, Ui.dp(context, 24))
        }
        addView(errorDetail)
        errorRetry = Ui.pillButton(context, "Try again").apply {
            setOnClickListener {
                // On the unencrypted-address page the button opens the https version of the address (DECISIONS.md 246).
                val target = if (failedKind == PageError.NOT_SECURE) failedUrl?.replaceFirst("http://", "https://", ignoreCase = true) else failedUrl
                target?.let { EngineAdapter.load(it); beginNavigation(it) }
            }
        }
        addView(errorRetry, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        errorSearch = TextView(context).apply {
            text = "Search instead"
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.INK)
            gravity = Gravity.CENTER
            setPadding(Ui.dp(context, 24), Ui.dp(context, 13), Ui.dp(context, 24), Ui.dp(context, 13))
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                cornerRadius = Ui.dp(context, 28).toFloat()
                setStroke(Ui.dp(context, 1), Ui.LINE)
            }
            isClickable = true
            isFocusable = true
            Ui.springPress(this)
            setOnClickListener {
                failedUrl?.let {
                    val search = UrlInput.searchUrl(UrlInput.display(it))
                    EngineAdapter.load(search)
                    beginNavigation(search)
                }
            }
        }
        addView(errorSearch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = Ui.dp(context, 12)
        })
    }

    // True when the phone has a network that reaches the internet (a validated one). Reads local state only.
    private fun isOnline(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun releaseErrorCover() {
        if (coverHeldFor == errorSerial && errorView.visibility == View.VISIBLE) errorView.visibility = View.GONE
        coverHeldFor = -1
    }

    private fun showError(url: String?, found: PageError) {
        failedUrl = url
        failedKind = found
        // A lookup or connection failure with no working network is "offline", whatever the engine says.
        val kind = if ((found == PageError.NOT_FOUND || found == PageError.UNREACHABLE) && !isOnline()) PageError.OFFLINE else found
        val (title, body) = when (kind) {
            PageError.OFFLINE -> "You're offline" to "Ardour can't reach the internet. Check your connection, then try again."
            PageError.NOT_FOUND -> "We couldn't find that site" to "Check the address for typing mistakes, or search for it instead."
            PageError.UNREACHABLE -> "That page isn't answering" to "The site may be down, or your connection may be weak."
            PageError.SECURITY, PageError.UNAVAILABLE -> "Web page not available" to "The web page could not be loaded because:"
            PageError.NOT_SECURE -> "Ardour won't open this page" to "The address uses an unencrypted connection (http). Ardour opens only encrypted pages."
            PageError.OTHER -> "This page didn't load" to "The site sent back something Ardour couldn't use. Try again in a moment."
        }
        errorArt.kind = kind
        errorDetail.text = if (kind == PageError.OTHER || kind == PageError.UNREACHABLE || kind == PageError.SECURITY || kind == PageError.UNAVAILABLE) EngineAdapter.lastErrorDetail else ""
        errorDetail.visibility = if (errorDetail.text.isEmpty()) View.GONE else View.VISIBLE
        errorShownAt = SystemClock.uptimeMillis()
        errorSerial++
        errorTitle.text = title
        errorBody.text = body
        errorHost.text = url?.let { UrlInput.display(it) } ?: ""
        (errorRetry as? TextView)?.text = if (kind == PageError.NOT_SECURE) "Open the https version" else "Try again"
        errorRetry.visibility = if (url == null) View.GONE else View.VISIBLE
        errorSearch.visibility = if (kind == PageError.NOT_FOUND && url != null) View.VISIBLE else View.GONE
        // The screen itself is opaque at once, so the engine's own plain page never shows through; only its content fades in
        // (DECISIONS.md 248). A screen already up (a retry that failed) keeps its background and swaps its content the same way.
        errorView.animate().cancel()
        errorView.alpha = 1f
        errorView.visibility = View.VISIBLE
        for (i in 0 until errorView.childCount) {
            val child = errorView.getChildAt(i)
            val full = if (child === errorDetail) 0.7f else 1f
            child.animate().cancel()
            child.alpha = 0f
            child.animate().alpha(full).setDuration(220).start()
        }
    }

    // Android hides the clipboard from an app without window focus, so Paste is read again when focus returns.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshClipboardButtons()
    }

    override fun onResume() {
        super.onResume()
        sleepSweep(false)
        if (leftTheScreen) {
            leftTheScreen = false
            EngineAdapter.resumeProbe()
        }
        if (restyleIfNeeded()) return
        applySecure()
        Clipboard.watch(this, clipListener)
        refreshClipboardButtons()
        if (!::pageArea.isInitialized) return
        pageArea.enabledPull = Prefs.get(this, Prefs.PULL)
        EngineAdapter.refreshIdentity(this)
        applyEffects()
        EngineAdapter.applyTextSize(this)
        // The Settings choice of screen direction (DECISIONS.md 235).
        val turn = when (Prefs.getString(this, Prefs.ROTATION, Prefs.ROTATION_SYSTEM)) {
            Prefs.ROTATION_PORTRAIT -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            Prefs.ROTATION_LANDSCAPE -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != turn) requestedOrientation = turn
        EngineAdapter.maxTabs = Prefs.getInt(this, Prefs.TAB_MAX, 12).coerceIn(1, 26)
        if (::tabStrip.isInitialized) {
            tabStrip.visibility = if (Prefs.get(this, Prefs.TOP_TABS)) View.VISIBLE else View.GONE
            (tabStrip.layoutParams as? LinearLayout.LayoutParams)?.let {
                if (it.height != TabSizes.height(this)) {
                    it.height = TabSizes.height(this)
                    tabStrip.layoutParams = it
                }
            }
            tabStrip.applySize()
            refreshStrip()
        }
        if (::address.isInitialized) address.refreshAddressText()
        if (::address.isInitialized) address.refreshHint()
        if (::searchBlock.isInitialized) searchBlock.refreshEngine()
        applyEnginePrefs()
        syncListenDock()
    }

    // The Settings choices that live on the page view; applied to the active tab each time the screen resumes or the
    // active tab changes.
    private fun applyEnginePrefs() {
        EngineAdapter.setZoomMode(Prefs.get(this, Prefs.FORCE_ZOOM), Prefs.get(this, Prefs.WRAP))
        EngineAdapter.setThirdPartyCookies(Prefs.get(this, Prefs.THIRD_PARTY, false))
    }

    // Tabs (DECISIONS.md 161). Each tab keeps its own page, history and start-screen state; the screen shows one.
    // The Shield button and the secure window follow the active tab.
    private fun refreshShield() {
        privateButton.setOn(privateOn)
        privateButton.contentDescription = if (privateOn) "Shield Mode, on" else "Shield Mode, off"
        applySecure()
    }

    private fun refreshTabCount() {
        tabsButton.count = EngineAdapter.tabs.size
        refreshStrip()
    }

    // A tab dragged to another place in the strip (DECISIONS.md 176).
    private fun moveTab(from: Int, to: Int) {
        EngineAdapter.moveTab(from, to)
        refreshTabCount()
        if (::tabSwitcher.isInitialized) tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
    }

    // The tab strip follows the tabs, their titles and the open tab.
    private fun refreshStrip() {
        if (!::tabStrip.isInitialized || tabStrip.visibility != View.VISIBLE) return
        tabStrip.set(tabItems(), EngineAdapter.activeIndex())
    }

    // The active tab's start-screen state is held by the screen while it is shown; copied to its tab before the screen
    // leaves it (a switch, or the screen ending).
    private fun saveTabState() {
        val tab = EngineAdapter.activeTab() ?: return
        tab.blank = !hasPage && !homeOver
        tab.home = homeOver
        tab.startBack = startBack
    }

    // A tab that was never navigated shows the start screen; one with a page shows it.
    // Twilight and Night mode for the page showing: the site's own value, else the default; none over the start screen
    // (DECISIONS.md 207, 209, 210). Twilight lies over the page; Night mode lies over the whole window, bars included, and is
    // made on first use.
    private fun applyEffects() {
        if (!::twilight.isInitialized) return
        val url = EngineAdapter.currentUrl()
        val web = !homeOver && url != null && (url.startsWith("http://") || url.startsWith("https://"))
        val host = if (web) android.net.Uri.parse(url).host else null
        twilight.setPercent(if (web) SiteRules.effectPct(this, host, SiteRules.TWILIGHT) else 0)
        val night = if (web) SiteRules.effectPct(this, host, SiteRules.NIGHT) else 0
        if (night > 0 || nightLayer != null) nightLayer().setPercent(night)
    }

    private var nightLayer: TwilightOverlay? = null

    private fun nightLayer(): TwilightOverlay {
        nightLayer?.let { if (it.parent != null) return it }
        val layer = TwilightOverlay.night(this)
        (window.decorView as ViewGroup).addView(layer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        nightLayer = layer
        return layer
    }

    private fun showTabState() {
        val tab = EngineAdapter.activeTab() ?: return
        if (reader != null) closeReader()
        if (finding) closeFind()
        if (address.input.hasFocus()) leaveAddress()
        closeSuggestions()
        errorView.visibility = View.GONE
        homeOver = tab.home
        startBack = tab.startBack
        hasPage = !tab.blank && !tab.home
        val start = tab.blank || tab.home
        searchBlock.reset()
        startView.animate().cancel()
        // A cancelled slide-in leaves the view part way: put it in place (DECISIONS.md 168, NOTES 23).
        startView.alpha = 1f
        startView.translationY = 0f
        startView.visibility = if (start) View.VISIBLE else View.GONE
        address.showUrl(if (start) "" else tab.url.orEmpty())
        listener.onLoading(hasPage && EngineAdapter.activeProgress() < 100)
        backButton.isEnabled = if (homeOver) !startBack else EngineAdapter.canGoBack() || hasPage
        forwardButton.isEnabled = EngineAdapter.canGoForward() || (homeOver && startBack)
        reloadButton.isEnabled = hasPage
        refreshBack()
    }

    // Puts the tab at `index` on screen: its page view replaces the current one. A tab whose view was ended with an
    // earlier screen loads its last address now.
    private fun activate(index: Int) {
        EngineAdapter.exitFullscreen()
        // A tab asleep with a saved back list gets it back with its view (and the engine loads the page); one without is loaded
        // by its address (DECISIONS.md 333).
        val asleep = EngineAdapter.sleeping(index)
        val restored = asleep && EngineAdapter.hasSavedState(index)
        val wakeUrl = if (asleep && !restored) EngineAdapter.tabs[index].url else null
        pageView?.let { pageArea.removeView(it) }
        val view = EngineAdapter.select(index, this)
        pageArea.addView(view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pageView = view
        applyEnginePrefs()
        syncListenDock()
        showTabState()
        refreshShield()
        val again = wakeUrl ?: EngineAdapter.takeRestoreFailure()
        if (again != null) {
            EngineAdapter.load(again)
            if (hasPage) beginNavigation(again)
        } else if (restored) {
            val woken = EngineAdapter.activeTab()
            pageArea.postDelayed({
                val url = woken?.url
                if (url != null && EngineAdapter.activeTab() === woken && EngineAdapter.blankAfterWake()) {
                    Trace.log("SLEEP", "wake kick")
                    EngineAdapter.load(url)
                    if (hasPage) beginNavigation(url)
                }
            }, 2500L)
        }
        refreshTabCount()
        sleepSweep(false)
    }

    // Tab sleep (DECISIONS.md 333): puts the tabs the choice in Settings names to sleep, and shows it.
    private fun sleepSweep(background: Boolean) {
        if (!::tabStrip.isInitialized) return
        if (EngineAdapter.sleepTabs(this, background) == 0) return
        refreshTabCount()
        if (::tabSwitcher.isInitialized) tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
    }

    // 40 and above: Android has put the app on its list of background apps (BACKGROUND). Since Android 14 only this level and
    // "UI hidden" (every time the app is left) still arrive, so only this one is used.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= 40) sleepSweep(true)
    }

    private fun tabItems(): List<TabSwitcher.Item> {
        val active = EngineAdapter.activeIndex()
        val pictureForShield = Prefs.get(this, Prefs.SHIELD_PREVIEW)
        return EngineAdapter.tabs.mapIndexed { i, tab ->
            // A tab whose start screen is up is listed as the start page, whatever page lies under it.
            val start = if (i == active) !hasPage else tab.blank || tab.home
            val url = tab.url
            val host = url?.let { android.net.Uri.parse(it).host }?.removePrefix("www.").orEmpty()
            val title = tab.title?.trim().orEmpty().ifEmpty { host }.ifEmpty { "New tab" }
            TabSwitcher.Item(
                if (start) "Start page" else title,
                if (start) "Ardour" else host,
                start,
                tab.shield,
                if (!tab.shield || pictureForShield) tab.preview else null,
                tab.id,
                i != active && EngineAdapter.markedAsleep(i),
            )
        }
    }

    // A small picture of what the active tab shows, for its card. Taken only when it will be shown: not for a Shield tab
    // unless Settings allows its preview. Memory only (DECISIONS.md 162).
    private fun capturePreview() {
        val tab = EngineAdapter.activeTab() ?: return
        if (tab.shield && !Prefs.get(this, Prefs.SHIELD_PREVIEW)) {
            tab.preview = null
            return
        }
        val source: View = (if (!hasPage) startView else pageView) ?: return
        if (source.width <= 0 || source.height <= 0) return
        try {
            val scale = 360f / source.width
            val bmp = android.graphics.Bitmap.createBitmap(360, (source.height * scale).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            canvas.scale(scale, scale)
            canvas.drawColor(Ui.PAPER)
            source.draw(canvas)
            tab.preview = bmp
        } catch (e: Exception) {
            tab.preview = null
        }
    }

    private fun openTabs() {
        if (tabSwitcher.showing) {
            tabSwitcher.hide()
            return
        }
        if (finding) closeFind()
        if (address.input.hasFocus()) leaveAddress()
        closeSuggestions()
        saveTabState()
        capturePreview()
        EngineAdapter.leavePage(false)
        tabSwitcher.show(tabItems(), EngineAdapter.activeIndex())
        applySecure()
    }

    private fun switchTo(index: Int) {
        tabSwitcher.hide()
        if (index == EngineAdapter.activeIndex()) return
        saveTabState()
        activate(index)
    }

    // The Tabs button's long press: a new tab, shown at once.
    private fun newTabFromBar() {
        if (EngineAdapter.tabs.size >= EngineAdapter.maxTabs) {
            showNotice("Tab limit reached (${EngineAdapter.maxTabs})")
            return
        }
        tabsButton.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        saveTabState()
        activate(EngineAdapter.newTab())
        loadHomepage()
        showNotice("New Tab", bubble = true)
    }

    // A tap on + opens a normal tab, a long press a Shield tab (DECISIONS.md 163).
    // The + of the tab list: a normal tab opens the homepage when one is set (DECISIONS.md 243).
    private fun openNewTab(shield: Boolean) {
        if (openNewTabBare(shield) && !shield) loadHomepage()
    }

    private fun openNewTabBare(shield: Boolean, stealth: Boolean = false): Boolean {
        if (EngineAdapter.tabs.size >= EngineAdapter.maxTabs) {
            tabSwitcher.limitNote()
            return false
        }
        saveTabState()
        tabSwitcher.hide()
        val index = EngineAdapter.newTab()
        if (stealth) {
            EngineAdapter.startStealth(EngineAdapter.tabs[index])
        } else if (shield) {
            EngineAdapter.startShield(EngineAdapter.tabs[index])
        }
        activate(index)
        return true
    }

    // Menu: the open page becomes the homepage (DECISIONS.md 243).
    private fun setHomepageFromPage() {
        val url = EngineAdapter.currentUrl() ?: return
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        Prefs.setString(this, Prefs.HOME_URL, url)
        Prefs.setString(this, Prefs.HOME_OWN, url)
        showNotice("Homepage set")
    }

    // Pin to home (DECISIONS.md 267): offered only when the launcher can pin; not in a Shield or Stealth tab, whose address would
    // stay on the home screen.
    private fun pinItems(): Array<MenuItem> {
        if (!HomeShortcut.supported(this)) return emptyArray()
        return arrayOf(
            MenuItem("Pin to home", enabled = hasPage && siteHost() != null && EngineAdapter.activeTab()?.shield != true) { askPin() },
        )
    }

    // Pin to home asks how the page opens (DECISIONS.md 298): a shortcut opens it in Ardour, an app opens it full screen in a window
    // of its own. The name is the page's title, changeable. The switch gives the app its own cookies; it matters only for an app.
    private fun askPin() {
        if (sheet.showing) return
        val title = HomeShortcut.shortName(EngineAdapter.pageTitle()?.trim().orEmpty(), siteHost().orEmpty())
            .ifEmpty { siteHost()?.removePrefix("www.").orEmpty() }
        val url = EngineAdapter.currentUrl() ?: return
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        if (pinThen != null) {
            showNotice("Looking for a sharper icon")
            return
        }
        pinUrl = url
        chosenPicture = null
        sheet.show(
            title = "Add to home screen",
            body = "A shortcut opens the page in Ardour. An app opens it full screen, with no address bar or tabs, in a window of its own.",
            confirm = "App",
            choices = listOf(Choice("Keep separate from browser", "Its own cookies, not shared with the browser. Your sign-in is copied once; you may need to sign in again.", true)),
            cancelLabel = "Shortcut",
            onCancelTap = { pinPage(PIN_SHORTCUT, sheet.fieldText) },
            field = title.take(40),
            fieldHint = "Name",
            fieldPlain = true,
            choicesOptional = true,
            onPickPicture = { pickPinPicture() },
        ) { states -> pinPage(if (states.firstOrNull() == true) PIN_APP_OWN else PIN_APP, sheet.fieldText) }
        // A letter icon takes its letter from the name.
        sheet.onFieldChanged = { if (pinLetter) showPinPreview() }
        lookForPinIcon(url)
    }

    // The picture the person chose for this pin, in place of the site's icon (DECISIONS.md 347).
    private var chosenPicture: Bitmap? = null

    private fun pickPinPicture() {
        val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(pick, REQUEST_PIN_PICTURE)
        } catch (_: android.content.ActivityNotFoundException) {
            showNotice("No app can choose a picture")
        }
    }

    // Read off the main thread and scaled down: a camera photo is far larger than an icon.
    private fun readPinPicture(uri: android.net.Uri) {
        Thread {
            val picture = try {
                val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, size) }
                val options = android.graphics.BitmapFactory.Options().apply {
                    var step = 1
                    while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= CROP_SOURCE) step *= 2
                    inSampleSize = step
                }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
            } catch (e: Throwable) {
                Trace.log("ICON", "chosen picture failed ${e.javaClass.simpleName}")
                null
            }
            runOnUiThread {
                Trace.log("ICON", "chosen picture ${picture?.width ?: 0}x${picture?.height ?: 0}")
                if (picture == null) {
                    showNotice("Could not read that picture")
                } else if (sheet.showing) {
                    frameChosen(picture)
                }
            }
        }.start()
    }

    // The person frames the picture in a square before it is taken (DECISIONS.md 353).
    private fun frameChosen(picture: Bitmap) {
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        cropScreen.show(picture) { square ->
            if (!sheet.showing) return@show
            chosenPicture = square
            sheet.showUploaded(HomeShortcut.preview(HomeShortcut.art(pinUrl, sheet.fieldText, square, true)))
        }
    }

    private val cropScreen by lazy { CropScreen(this) }
    private val linkCard by lazy { LinkCard(this) }
    private val peekCard by lazy { PeekCard(this) }

    // The long-press sheet (DECISIONS.md 374): the link is shown and used without the listed tracking parameters, when "clean
    // links" is on (250). Every tab it opens stays at least as private as this one; a picture's Save opens the save card.
    private fun showHeld(held: Held, save: (Downloads.Offer) -> Unit) {
        val cleaned = held.link?.let { if (Prefs.get(this, Prefs.CLEAN_LINKS, true)) LinkParams.clean(this, it) else null }
        val target = cleaned?.url ?: held.link
        val from = EngineAdapter.activeTab()
        val shield = from?.shield == true
        val stealth = from?.stealth == true
        linkCard.show(
            held,
            LinkCard.Actions(
                link = target,
                removed = cleaned?.removed ?: 0,
                saved = target != null && Bookmarks.has(this, target),
                stealthTab = stealth,
                open = { target?.let { openHeld(it) } },
                peek = { target?.let { peekCard.show(it, { seen -> goTo(seen) }, { seen -> openIn(seen, shield, stealth) }) } },
                newTab = { openIn(it, shield, stealth) },
                behind = { target?.let { openBehind(it) } },
                shield = { target?.let { openIn(it, true, false) } },
                stealth = { target?.let { openIn(it, true, true) } },
                copy = { text, said -> copyText(text, said) },
                share = { target?.let { shareText(it) } },
                bookmark = { target?.let { bookmarkHeld(it, held.linkText) } },
                savePicture = { held.picture?.let(save) },
            ),
        )
    }

    // As a tapped link would (350): another site's app may take it, never from a Shield or Stealth tab.
    private fun openHeld(target: String) {
        val here = EngineAdapter.currentUrl()?.let { android.net.Uri.parse(it).host?.lowercase() }
        val there = android.net.Uri.parse(target).host?.lowercase()
        val toApp = EngineAdapter.activeTab()?.shield != true && here != null && there != null &&
            Blocker.site(here) != Blocker.site(there) &&
            Prefs.getString(this, Prefs.APP_LINKS, Prefs.APPS_ALWAYS) == Prefs.APPS_ALWAYS &&
            ExternalLinks.openClaimed(this, target)
        if (!toApp) goTo(target)
    }

    private fun tabsFull(): Boolean {
        val full = EngineAdapter.tabs.size >= EngineAdapter.maxTabs
        if (full) showNotice("Tab limit reached (${EngineAdapter.maxTabs})")
        return full
    }

    private fun openIn(target: String, shield: Boolean, stealth: Boolean) {
        if (tabsFull()) return
        openNewTabBare(shield, stealth)
        goTo(target)
    }

    // A tab behind this one, of the same kind: it has its address and no page view, so it loads when it is first opened.
    private fun openBehind(target: String) {
        if (tabsFull()) return
        val from = EngineAdapter.activeTab()
        val tab = EngineAdapter.tabs[EngineAdapter.newTab()]
        tab.url = target
        tab.blank = false
        tab.shield = from?.shield == true
        tab.stealth = from?.stealth == true
        Trace.log("LINK", "opened behind shield=${tab.shield} stealth=${tab.stealth}")
        refreshTabCount()
        showNotice("Opened in the background")
    }

    // A link kept without opening it: nothing is fetched for it here (its icon is looked for when it is first opened, 360).
    private fun bookmarkHeld(target: String, words: String) {
        if (Bookmarks.has(this, target)) {
            showNotice(if (Bookmarks.remove(this, target)) "Removed from bookmarks" else "Could not remove it")
            return
        }
        val tab = EngineAdapter.activeTab()
        val hidden = tab?.shield == true || tab?.stealth == true
        val done = Bookmarks.add(this, target, words.ifEmpty { android.net.Uri.parse(target).host.orEmpty() })
        if (done && hidden) BookmarkIcons.keep(this, target, null, null, false)
        showNotice(
            when {
                !done -> "Could not save the bookmark"
                hidden -> "Saved. The bookmark stays after this tab closes."
                else -> "Bookmarked"
            },
        )
    }

    private fun goTo(address: String) {
        EngineAdapter.load(address)
        leaveAddress()
        beginNavigation(address)
    }
    private var pinUrl = ""
    private var pinToken = 0
    private var pinSearching = false
    private var pinIcon: Bitmap? = null // the site's icon for the open card, large or not
    private var pinLetter = false
    private var pinThen: (() -> Unit)? = null // a Shortcut or App tap made before the search ended

    // The icon is looked for as soon as the card opens, so that it can be shown (DECISIONS.md 351): the page's own icon when
    // large enough, else the one the page names (268), else the desktop page's (341); any miss, or 8 or 20 seconds, keeps
    // what is at hand.
    private fun lookForPinIcon(url: String) {
        val mine = ++pinToken
        val small = EngineAdapter.pageIcon()
        val enough = small != null && small.width >= HomeShortcut.MIN_ICON && small.height >= HomeShortcut.MIN_ICON
        Trace.log("ICON", "card page icon=${small?.width ?: 0}px enough=$enough")
        pinIcon = small
        pinSearching = false
        pinLetter = false
        if (enough || !url.startsWith("https://")) {
            showPinPreview()
            return
        }
        pinSearching = true
        sheet.showFinding(true)
        val desktopToo = Prefs.get(this, Prefs.PIN_DESKTOP, true)
        val finish = { picture: Bitmap? ->
            if (pinSearching && mine == pinToken) {
                pinSearching = false
                Trace.log("ICON", "card larger icon=${picture?.width ?: 0}px waiting=${pinThen != null}")
                pinIcon = picture ?: small
                sheet.showFinding(false)
                showPinPreview()
                val then = pinThen
                pinThen = null
                then?.invoke()
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ finish(null) }, if (desktopToo) 20000L else 8000L)
        // In turn until one gives a large icon: what the page names, the site's standard address (355), the desktop page (341).
        val tryDesktop = {
            if (desktopToo && pinSearching && mine == pinToken) {
                EngineAdapter.readDesktopIconLinks(this, url) { desk -> IconFetch.find(desk) { large -> finish(large) } }
            } else {
                finish(null)
            }
        }
        EngineAdapter.readIconLinks { json ->
            IconFetch.find(json) { named ->
                if (named != null || !pinSearching || mine != pinToken) {
                    finish(named)
                } else {
                    IconFetch.standard(url) { found -> if (found != null) finish(found) else tryDesktop() }
                }
            }
        }
    }

    // The left side of the card's icon row: the site's icon, or its letter.
    private fun showPinPreview() {
        if (!sheet.showing || pinSearching) return
        val art = HomeShortcut.art(pinUrl, sheet.fieldText, pinIcon, false)
        pinLetter = art.letter
        sheet.showProposed(HomeShortcut.preview(art))
    }

    // Shortcut or App on the card, with the side chosen there. A tap made while the icon is still looked for pins when the
    // search ends.
    private fun pinPage(kind: Int, name: String?) {
        val url = pinUrl
        val title = name?.trim()?.takeIf { it.isNotEmpty() } ?: EngineAdapter.pageTitle()
        chosenPicture?.takeIf { sheet.useUploaded }?.let {
            pinNow(url, title, it, kind, true)
            return
        }
        if (!pinSearching) {
            pinNow(url, title, pinIcon, kind)
            return
        }
        showNotice("Looking for a sharper icon")
        pinThen = { pinNow(url, title, pinIcon, kind) }
    }

    // A page's install request (DECISIONS.md 269): the same Pin to home as the menu row, for the page in front only.
    private fun installFromPage(view: Any): Boolean {
        if (!EngineAdapter.isActiveView(view) || !hasPage || siteHost() == null) return false
        if (EngineAdapter.activeTab()?.shield == true) {
            showNotice("Pin is not offered in Shield Mode")
            return false
        }
        if (!HomeShortcut.supported(this)) {
            showNotice("Your launcher cannot pin")
            return false
        }
        askPin()
        return true
    }

    private fun pinNow(url: String, title: String?, picture: Bitmap?, kind: Int = PIN_SHORTCUT, chosen: Boolean = false) {
        val own = kind == PIN_APP_OWN
        // An app with its own cookies starts with a copy of this page's cookies (DECISIONS.md 299).
        if (own) EngineAdapter.copyCookiesToProfile(url, AppActivity.PROFILE_PREFIX + HomeShortcut.appId(url))
        // The same picture for the home screen and the app's launch screen: the chosen or large one, else a letter (347).
        val art = HomeShortcut.art(url, title, picture, chosen)
        if (art.letter) Trace.log("ICON", "no icon of ${HomeShortcut.MIN_ICON} px, letter icon")
        val done = if (kind == PIN_SHORTCUT) HomeShortcut.pin(this, url, title, art) else HomeShortcut.pinApp(this, url, title, art, own)
        if (done && kind != PIN_SHORTCUT) {
            val id = HomeShortcut.appId(url)
            android.net.Uri.parse(url).host?.let { WebApps.add(this, id, it, own) }
            WebApps.saveIcon(this, id, art.picture)
        }
        if (!done) showNotice("Could not pin")
    }

    // The homepage address of Settings or the menu, or null for the start page.
    private fun homepage(): String? = Prefs.getString(this, Prefs.HOME_URL, "").takeIf { it.isNotEmpty() }

    // Loads the homepage in the active tab, as a typed address would load.
    private fun loadHomepage(): Boolean {
        val url = homepage() ?: return false
        EngineAdapter.load(url)
        beginNavigation(url)
        return true
    }

    // Home button (DECISIONS.md 243): the homepage when one is set, otherwise the start screen. A Shield tab always shows the start screen.
    private fun goHome() {
        if (EngineAdapter.activeTab()?.shield != true && homepage() != null) {
            if (finding) closeFind()
            if (address.input.hasFocus()) leaveAddress()
            loadHomepage()
        } else {
            showHome()
        }
    }

    // Closes a tab the person closed: it can be undone for a few seconds.
    private fun closeTabAt(index: Int) = closeTab(index, true)

    // A Shield tab first follows the Settings choice for leaving Shield Mode: delete what it added, keep, or ask. With Undo the
    // chosen deletion waits until the tab is gone for good (DECISIONS.md 394).
    private fun closeTab(index: Int, undoable: Boolean) {
        val tab = EngineAdapter.tabs.getOrNull(index) ?: return
        if (!tab.shield) {
            removeTab(tab, undoable)
            return
        }
        when (Prefs.getString(this, Prefs.PRIVATE_LEAVE, Prefs.LEAVE_KEEP)) {
            Prefs.LEAVE_DELETE -> removeTab(tab, undoable) { EngineAdapter.endShield(tab, true) }
            Prefs.LEAVE_KEEP -> removeTab(tab, undoable) { EngineAdapter.endShield(tab, false) }
            else -> sheet.show(
                title = "Close Shield tab?",
                body = "Delete all removes the cookies, site data and cache this tab's Shield Mode session added. Sign-ins you already had stay.",
                confirm = "Delete all",
                cancelLabel = "Continue as is",
                onCancelTap = { removeTab(tab, undoable) { EngineAdapter.endShield(tab, false) } },
                dangerConfirm = true,
            ) { removeTab(tab, undoable) { EngineAdapter.endShield(tab, true) } }
        }
    }

    // The next tab (or, for the last, a new empty one) takes its place when the closed one was the active one. `end` is what
    // closing does to the tab's data; it runs at once, or with Undo when the tab is gone for good.
    private fun removeTab(tab: Tab, undoable: Boolean = false, end: () -> Unit = {}) {
        if (EngineAdapter.tabs.indexOf(tab) < 0) return
        saveTabState()
        // Nothing to bring back from a tab that never went anywhere.
        val hold = undoable && (!tab.blank || tab.url != null)
        // One Undo at a time: the tab closed before this one goes for good.
        if (hold) finishClose()
        val index = EngineAdapter.tabs.indexOf(tab)
        val wasActive = index == EngineAdapter.activeIndex()
        if (wasActive) {
            pageView?.let { pageArea.removeView(it) }
            pageView = null
        }
        if (hold) {
            EngineAdapter.holdTab(index)
        } else {
            end()
            EngineAdapter.closeTab(index)
        }
        var filler: Tab? = null
        if (EngineAdapter.tabs.isEmpty()) filler = EngineAdapter.tabs.getOrNull(EngineAdapter.newTab())
        if (wasActive) activate(minOf(index, EngineAdapter.tabs.lastIndex)) else refreshTabCount()
        tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
        applySecure()
        if (hold) {
            closing = Closing(tab, index, wasActive, filler, end)
            showUndo()
        }
    }

    // A closed tab during its Undo (DECISIONS.md 394). `filler` is the empty tab made because it was the last one.
    private class Closing(val tab: Tab, val index: Int, val wasActive: Boolean, val filler: Tab?, val end: () -> Unit)

    private var closing: Closing? = null
    private var undoPill: View? = null
    private val endUndo = Runnable { finishClose() }

    // The tab is gone for good: a normal tab joins Recently closed, then its data is dealt with and its view ends.
    private fun finishClose() {
        val gone = closing ?: return
        closing = null
        hideUndo()
        val tab = gone.tab
        // Read before leaving Shield Mode clears the marks.
        if (!tab.shield && !tab.stealth && !tab.blank) RecentlyClosed.add(tab.url, tab.title)
        gone.end()
        EngineAdapter.dropTab(tab)
        tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
        applySecure()
    }

    private fun undoClose() {
        val back = closing ?: return
        saveTabState()
        // The empty tab made in its place goes again, if it was not used.
        val filler = back.filler?.takeIf { it in EngineAdapter.tabs && it.blank && it.url == null && !it.shield }
        if (filler == null && EngineAdapter.tabs.size >= EngineAdapter.maxTabs) {
            finishClose()
            showNotice("Tab limit reached (${EngineAdapter.maxTabs})")
            return
        }
        closing = null
        hideUndo()
        if (filler != null) {
            if (EngineAdapter.activeTab() === filler) {
                pageView?.let { pageArea.removeView(it) }
                pageView = null
            }
            EngineAdapter.closeTab(EngineAdapter.tabs.indexOf(filler))
        }
        EngineAdapter.returnTab(back.tab, back.index)
        if (back.wasActive || EngineAdapter.activeTab() == null) activate(EngineAdapter.tabs.indexOf(back.tab)) else refreshTabCount()
        tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
        applySecure()
    }

    // A plain button low on the screen, over the page or the tab list, for three seconds.
    private fun showUndo() {
        val pill = TextView(this).apply {
            text = "Undo"
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.INK)
            gravity = Gravity.CENTER
            setPadding(px(28), px(11), px(28), px(11))
            background = GradientDrawable().apply {
                setColor(Ui.cardAlpha(0xF7))
                cornerRadius = px(22).toFloat()
                setStroke(px(1), Ui.LINE)
            }
            elevation = px(6).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { undoClose() }
        }
        Ui.springPress(pill)
        val place = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        place.bottomMargin = rootLayout.paddingBottom + px(84)
        findViewById<ViewGroup>(android.R.id.content).addView(pill, place)
        pill.alpha = 0f
        pill.animate().alpha(1f).setDuration(160L).start()
        undoPill = pill
        window.decorView.postDelayed(endUndo, UNDO_MS)
    }

    private fun hideUndo() {
        window.decorView.removeCallbacks(endUndo)
        val pill = undoPill ?: return
        undoPill = null
        pill.isClickable = false
        pill.animate().alpha(0f).setDuration(220L).withEndAction { (pill.parent as? ViewGroup)?.removeView(pill) }.start()
    }

    // Recently closed (DECISIONS.md 394), from the button at the bottom of the tab list.
    private fun showRecent() {
        val pages = RecentlyClosed.pages
        if (pages.isEmpty() || sheet.showing) return
        sheet.show(
            title = "",
            body = "",
            confirm = "Close",
            cancelLabel = "Clear list",
            dangerCancel = true,
            onCancelTap = {
                RecentlyClosed.clear()
                tabSwitcher.update(tabItems(), EngineAdapter.activeIndex())
            },
            content = recentlyClosedList(this, pages) { page ->
                sheet.dismiss()
                openClosed(page)
            },
        ) { }
    }

    private fun openClosed(page: RecentlyClosed.Page) {
        if (!openNewTabBare(false)) return
        RecentlyClosed.remove(page)
        goTo(page.url)
    }

    // A screen built again (theme change, ended renderer) shows the active tab's page again.
    private fun restoreTabState() {
        val tab = EngineAdapter.activeTab() ?: return
        val url = tab.url ?: return
        if (tab.blank) return
        EngineAdapter.load(url)
        beginNavigation(url)
    }

    private fun showMenu(anchor: View) {
        MenuPopup.show(
            anchor,
            listOf(
                MenuItem("Share", enabled = hasPage) { share() },
                saveItem(),
                MenuItem("Find", enabled = hasPage) { openFind() },
                MenuItem("Read", enabled = hasPage && errorView.visibility != View.VISIBLE) { openReader() },
                MenuItem(
                    if (EngineAdapter.activeTab()?.let { Listen.isOwner(it) } == true) "Stop listening" else "Listen",
                    enabled = hasPage && errorView.visibility != View.VISIBLE,
                ) { toggleListen() },
                MenuItem("Print", enabled = hasPage) { printPage() },
                MenuItem("Desktop", toggle = EngineAdapter.desktopSite, dividerBefore = true) {
                    EngineAdapter.setDesktopSite(!EngineAdapter.desktopSite, hasPage)
                },
                *resetItems(),
                MenuItem("Data", enabled = hasPage && siteHost() != null, dividerBefore = true) { confirmClearSite() },
                MenuItem("Site", enabled = hasPage && siteHost() != null) { openSiteSettings() },
                MenuItem("Fix page", enabled = hasPage && siteHost() != null && errorView.visibility != View.VISIBLE) { startFix() },
                MenuItem("Set home", enabled = hasPage && siteHost() != null && EngineAdapter.activeTab()?.shield != true) { setHomepageFromPage() },
                *pinItems(),
                MenuItem("Bookmarks", dividerBefore = true) { openBookmarks() },
                MenuItem("History") { openHistory() },
                MenuItem("Downloads") { startActivity(Intent(this, DownloadsActivity::class.java)) },
                MenuItem("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) },
            ),
        )
    }

    // Save page keeps the open address in Bookmarks; on a saved page the row reads Saved and takes it out (DECISIONS.md 359).
    private fun saveItem(): MenuItem {
        val url = EngineAdapter.currentUrl()?.takeIf { hasPage && siteHost() != null && errorView.visibility != View.VISIBLE }
        val saved = url != null && Bookmarks.has(this, url)
        return MenuItem(if (saved) "Saved" else "Save page", enabled = url != null) {
            if (url != null) toggleBookmark(url, saved)
        }
    }

    private fun toggleBookmark(url: String, saved: Boolean) {
        if (saved) {
            showNotice(if (Bookmarks.remove(this, url)) "Removed from bookmarks" else "Could not remove it")
            return
        }
        val name = EngineAdapter.pageTitle()?.trim().orEmpty().take(200).ifEmpty { siteHost().orEmpty() }
        val done = Bookmarks.add(this, url, name)
        val tab = EngineAdapter.activeTab()
        if (done) {
            when {
                // Nothing is asked for from a private tab: the site's letter, for good.
                tab?.shield == true || tab?.stealth == true -> BookmarkIcons.keep(this, url, null, null, false)
                !loading -> fetchBookmarkIcon(url)
                else -> {
                    iconWanted = url
                    iconAfter = loadId - 1
                }
            }
        }
        showNotice(
            when {
                !done -> "Could not save the bookmark"
                tab?.shield == true || tab?.stealth == true -> "Saved. The bookmark stays after this tab closes."
                else -> "Page saved"
            },
        )
    }

    @Suppress("DEPRECATION")
    private fun openBookmarks() = startActivityForResult(Intent(this, BookmarksActivity::class.java), REQUEST_BOOKMARKS)

    @Suppress("DEPRECATION")
    private fun openHistory() = startActivityForResult(Intent(this, HistoryActivity::class.java), REQUEST_HISTORY)

    private val historyLooking = HashSet<String>() // sites whose logo is being looked up

    // A site's logo for History, once per site (DECISIONS.md 362): the page's own large icon, else the ones it names, else the
    // site's standard address. Never the desktop page. Nothing for a private tab or while History is not recording.
    private fun historyPageLoaded() {
        val tab = EngineAdapter.activeTab() ?: return
        if (tab.shield || tab.stealth || errorView.visibility == View.VISIBLE || !History.recording(this)) return
        val url = History.clean(EngineAdapter.currentUrl()) ?: return
        val app = applicationContext
        val site = History.site(url)
        if (!History.hasSite(app, site) || !HistoryIcons.wanted(app, site)) return
        if (Bookmarks.all(app).any { History.site(it.url) == site && BookmarkIcons.isLogo(app, it.url) }) {
            Trace.log("ICON", "history logo from a bookmark")
            return
        }
        if (!historyLooking.add(site)) return
        val small = EngineAdapter.pageIcon()
        val keep = { picture: Bitmap? ->
            historyLooking.remove(site)
            Trace.log("ICON", "history logo found=${picture?.width ?: 0}px")
            // The page's own icon may have arrived while the site was being asked.
            val late = if (History.site(EngineAdapter.currentUrl().orEmpty()) == site) EngineAdapter.pageIcon() else null
            val own = if ((late?.width ?: 0) > (small?.width ?: 0)) late else small
            HistoryIcons.keep(app, url, picture ?: own)
        }
        val large = small != null && small.width >= HomeShortcut.MIN_ICON && small.height >= HomeShortcut.MIN_ICON
        if (large || !url.startsWith("https://")) {
            keep(small)
            return
        }
        EngineAdapter.readIconLinks { json ->
            IconFetch.find(json) { named ->
                if (named != null) keep(named) else IconFetch.standard(url) { keep(it) }
            }
        }
    }

    // An icon that comes after the site was looked up replaces a letter or a smaller one (DECISIONS.md 364).
    private fun historyIconArrived(address: String) {
        val tab = EngineAdapter.activeTab() ?: return
        if (tab.shield || tab.stealth || !History.recording(this)) return
        val url = History.clean(address) ?: return
        val icon = EngineAdapter.pageIcon() ?: return
        HistoryIcons.upgrade(applicationContext, url, icon)
    }

    // A bookmark opens in the open tab, as a typed address does.
    private fun openBookmark(url: String) {
        if (!::pageArea.isInitialized) return
        if (finding) closeFind()
        if (reader != null) closeReader()
        if (tabSwitcher.showing) tabSwitcher.hide()
        if (Bookmarks.has(this, url) && BookmarkIcons.wanted(this, url)) {
            iconWanted = url
            iconAfter = loadId
        }
        goTo(url)
    }

    // A page tapped on the History screen (DECISIONS.md 393): the normal tab already showing it comes to the front; otherwise it
    // opens in a new tab, so that no open page is replaced. An empty normal tab is used as it is.
    private fun openVisit(url: String) {
        if (!::pageArea.isInitialized) return
        if (finding) closeFind()
        if (reader != null) closeReader()
        if (tabSwitcher.showing) tabSwitcher.hide()
        saveTabState()
        val tabs = EngineAdapter.tabs
        fun shows(index: Int): Boolean {
            val tab = tabs.getOrNull(index) ?: return false
            return !tab.shield && !tab.stealth && !tab.blank && !tab.home && History.clean(tab.url) == url
        }
        val active = EngineAdapter.activeIndex()
        val at = if (shows(active)) active else tabs.indices.firstOrNull { shows(it) }
        if (at != null) {
            Trace.log("ACTION", "history page is open, tab shown")
            switchTo(at)
            return
        }
        val here = EngineAdapter.activeTab()
        val empty = here != null && here.blank && !here.shield && !here.stealth
        if (!empty && (tabsFull() || !openNewTabBare(false))) return
        Trace.log("ACTION", "history page opened newTab=${!empty}")
        openBookmark(url)
    }

    private var iconWanted: String? = null // a bookmark waiting for its page to load, to look up its icon
    private var iconAfter = 0 // only a load later than this one is that page

    // A load ended: the waiting bookmark's icon is looked up when the page shown is of its site, in a tab that is not private.
    private fun bookmarkPageLoaded() {
        val url = iconWanted ?: return
        if (loadId <= iconAfter || committedId != loadId) return
        iconWanted = null
        val tab = EngineAdapter.activeTab()
        if (tab?.shield == true || tab?.stealth == true || errorView.visibility == View.VISIBLE) return
        val site = { address: String? -> Blocker.site(Uri.parse(address.orEmpty()).host.orEmpty()) }
        if (site(EngineAdapter.currentUrl()) != site(url)) return
        fetchBookmarkIcon(url)
    }

    // As Pin to home finds an icon (DECISIONS.md 360): the page's own large one, the ones it names, the site's standard address,
    // then the desktop page under its switch.
    private fun fetchBookmarkIcon(url: String) {
        val app = applicationContext
        val small = EngineAdapter.pageIcon()
        val large = small != null && small.width >= HomeShortcut.MIN_ICON && small.height >= HomeShortcut.MIN_ICON
        Trace.log("ICON", "bookmark page icon=${small?.width ?: 0}px")
        if (large || !url.startsWith("https://")) {
            BookmarkIcons.keep(app, url, small, small, false)
            return
        }
        var over = false
        val finish = { picture: Bitmap? ->
            if (!over) {
                over = true
                BookmarkIcons.keep(app, url, picture, small, picture == null)
            }
        }
        val tryDesktop = {
            if (Prefs.get(this, Prefs.PIN_DESKTOP, true) && !isDestroyed) {
                EngineAdapter.readDesktopIconLinks(this, url) { desk -> IconFetch.find(desk) { found -> finish(found) } }
            } else {
                finish(null)
            }
        }
        EngineAdapter.readIconLinks { json ->
            IconFetch.find(json) { named ->
                if (named != null) {
                    finish(named)
                } else {
                    IconFetch.standard(url) { found -> if (found != null) finish(found) else tryDesktop() }
                }
            }
        }
    }

    private val sheet = ConfirmSheet(this) { refreshBack() }
    private var saveCard: SaveCard? = null // the save card on screen, for the folder picker's answer
    private val saveQueue = ArrayDeque<Pair<Downloads.Offer, Boolean>>() // offers behind it, with whether each is private

    private fun pickSaveFolder() {
        try {
            startActivityForResult(SaveFolder.pickIntent(), REQUEST_SAVE_FOLDER)
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "folder picker failed ${e.javaClass.simpleName}")
            showNotice("This phone offers no folder picker")
        }
    }
    private var askRestore = false
    private var askOpen = false

    // The open page's host when it is a web address, else null.
    // The open site's own choices for permissions and blocking (DECISIONS.md 189); in a Shield tab they stay in memory (191).
    private fun openSiteSettings() {
        val host = siteHost() ?: return
        val (ads, trackers) = EngineAdapter.stoppedOnPage()
        startActivity(
            Intent(this, SiteSettingsActivity::class.java)
                .putExtra(SiteSettingsActivity.HOST, host)
                .putExtra(SiteSettingsActivity.SHIELD, EngineAdapter.activeShield())
                .putExtra(SiteSettingsActivity.ADS_STOPPED, ads)
                .putExtra(SiteSettingsActivity.TRACKERS_STOPPED, trackers)
                .putExtra(SiteSettingsActivity.FONTS_STOPPED, EngineAdapter.fontsStoppedOnPage())
                .putExtra(SiteSettingsActivity.COOKIES, EngineAdapter.cookieCountOnPage())
                .putExtra(SiteSettingsActivity.SECURE, EngineAdapter.currentUrl()?.startsWith("https://") == true),
        )
    }

    private fun siteHost(): String? {
        val uri = android.net.Uri.parse(EngineAdapter.currentUrl() ?: return null)
        return if (uri.scheme == "http" || uri.scheme == "https") uri.host else null
    }

    // Fix this page (DECISIONS.md 308): one protection off at a time for this site, a reload after each tap, and a question.
    private var fix: FixPage? = null
    private var fixAnswered = false

    private fun startFix() {
        val host = siteHost() ?: return
        val f = FixPage(this, host, EngineAdapter.activeShield())
        if (f.count == 0) {
            sheet.showInfo("Nothing to turn off", "No protection that Ardour can switch off is on for $host. If the page still looks wrong, try Desktop in the menu.")
            return
        }
        fix = f
        sheet.show(
            "Fix $host?",
            "Ardour turns off one protection for this site at a time (${f.titles.joinToString(", ").lowercase()}), reloads the page and asks if it works. Nothing stays changed unless you say it is fixed.",
            "Start",
        ) { fixStep() }
    }

    private fun fixStep() {
        val f = fix ?: return
        val step = f.next()
        if (step == null) {
            fix = null
            showNotice("Nothing fixed it. Your settings for ${f.host} are unchanged")
            return
        }
        Trace.log("ACTION", "fix page: ${step.title} off")
        fixAnswered = false
        EngineAdapter.reload()
        window.decorView.postDelayed({ fixWaitLoaded(f, step, 0) }, 700)
    }

    // The question comes when the page has loaded, so the page can be judged without the card over it.
    private fun fixWaitLoaded(f: FixPage, step: FixPage.Step, tries: Int) {
        if (fix !== f) return
        if (siteHost() != f.host) {
            fixAbandon("The page changed")
            return
        }
        if (loading && tries < 40) {
            window.decorView.postDelayed({ fixWaitLoaded(f, step, tries + 1) }, 400)
            return
        }
        sheet.show(
            "Is the page fixed?",
            "${step.title} is off for ${f.host} and the page was reloaded. Look at the page, then answer.",
            "Yes, fixed",
            cancelLabel = "No, next",
            onCancelTap = {
                fixAnswered = true
                Trace.log("ACTION", "fix page: ${step.title} back on")
                f.restoreCurrent()
                window.decorView.postDelayed({ fixStep() }, 260)
            },
            onDismiss = { window.decorView.post { if (!fixAnswered && fix === f) fixAbandon("Stopped") } },
        ) {
            fixAnswered = true
            Trace.log("ACTION", "fix page: ${step.title} kept off")
            f.keepCurrent()
            fix = null
            showNotice("${step.title} stays off for ${f.host}. Change it in Menu > Site")
        }
    }

    private fun fixAbandon(text: String) {
        val f = fix ?: return
        f.restoreCurrent()
        fix = null
        showNotice("$text. Your settings for ${f.host} are unchanged")
    }

    // Asks first, with three choices (DECISIONS.md 81, 82). Login details and saved site data start ticked, cache not.
    private fun confirmClearSite() {
        val url = EngineAdapter.currentUrl() ?: return
        val host = siteHost() ?: return
        sheet.show(
            "Clear data for $host?",
            "Choose what to remove. The page reloads afterwards. History and bookmarks stay.",
            "Clear",
            listOf(
                Choice("Login details", "Cookies. You are signed out; sites sharing its sign-in, such as other Google services, too.", true),
                Choice("Saved site data", "Local storage, databases and the saved location permission.", true),
                Choice("Cache", "Saved page files. Applies to all sites, not only this one.", false),
            ),
        ) { ticked ->
            val (logins, siteData, cache) = ticked
            EngineAdapter.clearSiteData(url, logins, siteData, cache)
            EngineAdapter.reloadFresh()
            val site = listOfNotNull("login details".takeIf { logins }, "saved site data".takeIf { siteData }).joinToString(" and ")
            showNotice(
                when {
                    site.isEmpty() -> "Cleared the cache"
                    cache -> "Cleared $site for $host, and the cache"
                    else -> "Cleared $site for $host"
                },
            )
        }
    }

    // "Reset text size" appears only when Wrap text is on and the text size was changed by pinching.
    private fun resetItems(): Array<MenuItem> =
        if (Prefs.get(this, Prefs.WRAP) && EngineAdapter.textSizeChanged()) {
            arrayOf(MenuItem("Reset text size") { EngineAdapter.resetTextSize() })
        } else {
            emptyArray()
        }

    // Reader mode: the reader covers the whole window at once, the engine gathers the page's main text behind it,
    // and Ardour draws that text itself (DECISIONS.md 55).
    private fun openReader() {
        if (reader != null) return
        val view = ReaderView(this, ::closeReader, ::onReaderStyle, ::reportPage)
        reader = view
        view.setPadding(rootLayout.paddingLeft, rootLayout.paddingTop, rootLayout.paddingRight, rootLayout.paddingBottom)
        findViewById<ViewGroup>(android.R.id.content).addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        view.start()
        refreshBack()
        // The same page, not loaded again since: its text is already known, so no preparing screen.
        val known = cachedArticle?.takeIf { cachedLoadId == loadId }
        if (known != null) {
            view.setArticle(known)
            return
        }
        EngineAdapter.extractArticle { raw ->
            if (reader === view && !isDestroyed && !isFinishing) {
                val article = Article.parse(raw)
                if (article != null && article.readable && !loading) {
                    cachedArticle = article
                    cachedLoadId = loadId
                }
                view.setArticle(article)
            }
        }
    }

    // Listen (DECISIONS.md 221, 222): the page's main text, found the way Reader mode finds it, read aloud with a player over the page.
    // The player and its speed card live in one dock at the bottom; the list view is the Reader's screen with the text marked.
    private var listenDock: LinearLayout? = null
    private var listenBar: ListenBar? = null
    private var speedPanel: SpeedPanel? = null
    private var listenList: ReaderView? = null

    private fun toggleListen() {
        val tab = EngineAdapter.activeTab() ?: return
        if (Listen.isOwner(tab)) {
            Listen.stop()
            return
        }
        if (listenDock != null && Listen.phase == Listen.Phase.IDLE) return // still preparing
        val known = cachedArticle?.takeIf { cachedLoadId == loadId }
        showListenBar()
        if (known != null) {
            beginListen(known, tab)
            return
        }
        EngineAdapter.extractArticle { raw ->
            if (isDestroyed || isFinishing || listenDock == null) return@extractArticle
            val article = Article.parse(raw)
            if (article != null && article.readable) {
                if (!loading) {
                    cachedArticle = article
                    cachedLoadId = loadId
                }
                beginListen(article, tab)
            } else {
                hideListenBar()
                showNotice("Nothing to listen to on this page")
            }
        }
    }

    // "Read aloud" over highlighted text: the same reader and bar as for a whole page.
    private fun readSelection(text: String) {
        val tab = EngineAdapter.activeTab() ?: return
        if (text.isBlank()) {
            showNotice("Couldn't read the highlighted text")
            return
        }
        if (Listen.phase != Listen.Phase.IDLE) Listen.stop()
        showListenBar()
        beginListen(Article("", "", "", "", listOf(ReaderBlock('p', text.trim().take(5000), ""))), tab)
    }

    private fun beginListen(article: Article, tab: Any) {
        EngineAdapter.pageLanguage { lang ->
            if (isDestroyed || isFinishing || listenDock == null || EngineAdapter.activeTab() !== tab) {
                hideListenBar()
                return@pageLanguage
            }
            Listen.start(this, article, lang, tab, if (privateOn) 1f else ListenSpeeds.get(this, siteHost()))
            if (Listen.phase == Listen.Phase.IDLE) {
                hideListenBar()
                showNotice("Nothing to listen to on this page")
            }
        }
    }

    // The dock shows at once, "preparing" while the text is gathered; it goes when Listen ends, however it ends. While another
    // tab is open the dock is hidden and Listen is paused; it comes back with its tab.
    private fun showListenBar() {
        if (listenDock != null) return
        val width = minOf(resources.displayMetrics.widthPixels - Ui.dp(this, 32), Ui.dp(this, 340))
        val dock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = ListenBar(this, onList = ::toggleListenList, onSpeed = ::toggleSpeedPanel, onClose = {
            if (Listen.phase == Listen.Phase.IDLE) hideListenBar() else Listen.stop()
        })
        dock.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        listenDock = dock
        listenBar = bar
        Listen.onChange = ::onListenChanged
        val lp = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lp.bottomMargin = rootLayout.paddingBottom + Ui.dp(this, 20)
        findViewById<ViewGroup>(android.R.id.content).addView(dock, lp)
        dock.alpha = 0f
        dock.translationY = Ui.dp(this, 40).toFloat()
        dock.animate().alpha(1f).translationY(0f).setDuration(260L).start()
    }

    private fun hideListenBar() {
        val dock = listenDock ?: return
        listenDock = null
        listenBar = null
        speedPanel = null
        dock.animate().alpha(0f).translationY(Ui.dp(this, 40).toFloat()).setDuration(200L)
            .withEndAction { (dock.parent as? ViewGroup)?.removeView(dock) }.start()
    }

    private fun onListenChanged() {
        if (Listen.phase == Listen.Phase.IDLE) {
            if (listenList != null) closeReader()
            hideListenBar()
        } else {
            listenBar?.refresh()
        }
    }

    // After a tab change: the dock is shown for the tab Listen belongs to, and hidden (reading paused) for any other.
    private fun syncListenDock() {
        if (Listen.phase == Listen.Phase.IDLE) return
        val tab = EngineAdapter.activeTab()
        val mine = tab != null && Listen.isOwner(tab)
        if (mine && listenDock == null) showListenBar()
        if (!mine && listenDock != null) {
            if (listenList != null) closeReader()
            hideListenBar()
        }
    }

    private fun toggleSpeedPanel() {
        val dock = listenDock ?: return
        val open = speedPanel
        if (open != null) {
            speedPanel = null
            open.animate().alpha(0f).setDuration(140L).withEndAction { dock.removeView(open) }.start()
            return
        }
        val panel = SpeedPanel(this, Listen.speed) { speed ->
            Listen.setSpeed(speed)
            if (!privateOn) ListenSpeeds.put(this, siteHost(), speed)
            listenBar?.refresh()
        }
        speedPanel = panel
        dock.addView(
            panel, 0,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = Ui.dp(this@MainActivity, 8) },
        )
        panel.alpha = 0f
        panel.translationY = Ui.dp(this, 16).toFloat()
        panel.animate().alpha(1f).translationY(0f).setDuration(200L).start()
    }

    // The list: the article as the Reader shows it, the word being read marked, a tap on a word reading on from there.
    private fun toggleListenList() {
        if (listenList != null) {
            closeReader()
            return
        }
        val article = Listen.article ?: return
        if (reader != null) closeReader()
        val view = ReaderView(this, ::closeReader, ::onReaderStyle, ::reportPage)
        view.listenTap = { block, offset -> Listen.seek(this, block, offset) }
        reader = view
        listenList = view
        view.setPadding(rootLayout.paddingLeft, rootLayout.paddingTop, rootLayout.paddingRight, rootLayout.paddingBottom)
        findViewById<ViewGroup>(android.R.id.content).addView(
            view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        view.start()
        view.setArticle(article)
        view.makeRoomForPlayer()
        Listen.onMark = { block, start, end -> view.listenMark(block, start, end) }
        view.listenMark(Listen.currentBlock, Listen.charPos, Listen.charPos)
        listenDock?.bringToFront()
        refreshBack()
    }

    // Long press on the reader's title: copies a report about the page's structure and slow requests (no page text).
    private fun reportPage() {
        EngineAdapter.pageReport { text ->
            if (text.isNullOrEmpty()) {
                reader?.notice("No report")
            } else {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Ardour report", text))
                reader?.notice("Report copied")
            }
        }
    }

    private fun closeReader() {
        val view = reader ?: return
        reader = null
        if (view === listenList) {
            listenList = null
            Listen.onMark = null
        }
        (view.parent as? ViewGroup)?.removeView(view)
        onReaderStyle(!Ui.dark)
        refreshBack()
    }

    // Whether the system bar icons are dark (on a light background) while the reader is shown.
    @Suppress("DEPRECATION")
    private fun onReaderStyle(lightBackground: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (lightBackground) mask else 0, mask)
        } else {
            val mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (lightBackground) flags or mask else flags and mask.inv()
        }
    }

    // The system print screen: printers, or Save as PDF. Ardour sends nothing itself.
    private fun printPage() {
        val name = EngineAdapter.pageTitle()?.takeIf { it.isNotBlank() } ?: "Page"
        val adapter = EngineAdapter.printAdapter(name) ?: return
        val manager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(name, adapter, PrintAttributes.Builder().build())
    }

    // The system share sheet; Ardour sends nothing itself.
    private fun share() {
        shareText(EngineAdapter.currentUrl() ?: return)
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            startActivity(Intent.createChooser(send, null))
        } catch (_: ActivityNotFoundException) {
            // No app can take the text.
        }
    }

    private fun copyText(text: String, said: String) {
        Clipboard.copy(this, text)
        showNotice(said)
    }

    // The colour is stored, then the screen is built again in place, so every tab keeps its page (DECISIONS.md 164, 197).
    private fun showAccentMenu() {
        AccentPicker.show(this, accentSheet, Prefs.getString(this, Prefs.ACCENT, Accents.DEFAULT)) { key ->
            Prefs.setString(this, Prefs.ACCENT, key)
            restyleIfNeeded()
        }
    }

    // A long press on a bar (DECISIONS.md 195): the clipboard text is read once, here, on that press, and opened as an
    // address or searched, as if typed and sent. Nothing is stored. An empty clipboard says so in the notice at the top.
    private fun pasteAndGo(fromStartBox: Boolean) {
        val text = Clipboard.text(this).trim()
        if (text.isEmpty()) {
            showNotice("No content to paste")
            return
        }
        // The bar that was pressed blinks its rim in the accent colour (DECISIONS.md 230).
        if (fromStartBox) {
            searchBlock.blinkBox()
        } else {
            address.blink()
            rowWave.start()
        }
        Trace.log("ACTION", "paste and go ${text.length} characters")
        submit(text)
    }

    private fun submit(text: String) {
        val target = UrlInput.resolve(text) ?: return
        Trace.log("ACTION", "submit ${text.length} characters typed")
        EngineAdapter.load(target)
        leaveAddress()
        beginNavigation(target)
    }

    // A navigation the user started (Go, a tapped link, a link from another app): the address shows where it goes and
    // the bar sweeps at once, instead of staying blank until the engine reports the page started, which can take
    // seconds on a slow connection.
    private fun beginNavigation(url: String) {
        address.showUrl(url)
        revealPage()
        reloadButton.isEnabled = true
        listener.onLoading(true)
    }

    private fun revealPage() {
        if (hasPage) return
        hasPage = true
        homeOver = false
        startBack = false
        searchBlock.reset()
        startView.animate().alpha(0f).setDuration(220).withEndAction { startView.visibility = View.GONE }.start()
    }

    // The Shield Mode button (DECISIONS.md 134, 136, 139): on keeps every sign-in and starts recording what this session adds;
    // off asks, or follows the Settings choice, whether to delete those additions. History is not recorded while on
    // (the history list is not built yet).
    // Screenshots in Shield Mode (DECISIONS.md 156): while it is on the window is secure, so screenshots, screen recordings
    // and casting show nothing, unless the Settings switch allows them. Shield Mode off: never secure.
    private fun applySecure() {
        // Secure while the active tab is shielded, and while the tab list is up and any tab is.
        val listUp = ::tabSwitcher.isInitialized && tabSwitcher.showing && EngineAdapter.privateActive
        val secure = (privateOn || listUp) && !Prefs.get(this, Prefs.SHIELD_SHOTS)
        if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun togglePrivate(button: IconButton) {
        finishClose()
        if (!privateOn) {
            // The tab's start-screen state is held by the screen until copied; New Tab asks whether the tab is still blank (DECISIONS.md 279).
            saveTabState()
            EngineAdapter.activeTab()?.let { tab ->
                // Turning Shield on erases what this tab has been through: its own visits in History (384), and Back and Forward (382).
                History.forget(this, tab.key)
                if (EngineAdapter.startShield(tab)) activate(EngineAdapter.activeIndex()) else if (!tab.blank) forgetBack(tab)
                Unit
            }
            applySecure()
            button.setOn(true)
            button.contentDescription = "Shield Mode, on"
            showNotice(if (EngineAdapter.activeTab()?.stealth == true) "Stealth mode activated. A separate session with no sign-ins." else "Shield Mode on. This tab's history is erased; sign-ins stay.")
            return
        }
        when (Prefs.getString(this, Prefs.PRIVATE_LEAVE, Prefs.LEAVE_KEEP)) {
            Prefs.LEAVE_DELETE -> leavePrivate(button, true)
            Prefs.LEAVE_KEEP -> leavePrivate(button, false)
            else -> sheet.show(
                title = "Leave Shield Mode?",
                body = "Delete all removes the cookies, site data and cache this tab's Shield Mode session added. Sign-ins you already had stay.",
                confirm = "Delete all",
                cancelLabel = "Continue as is",
                onCancelTap = { leavePrivate(button, false) },
                dangerConfirm = true,
            ) { leavePrivate(button, true) }
        }
    }

    // A picture of what the page area shows, for the shredder; null when animations are off or it cannot be drawn.
    private fun shredPicture(): Bitmap? {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return null
        val source: View = (if (!hasPage) startView else pageView) ?: return null
        if (source.width <= 0 || source.height <= 0) return null
        return try {
            Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also {
                val canvas = android.graphics.Canvas(it)
                canvas.drawColor(Ui.PAPER)
                // A view drawn directly starts at the top of its content; the part on screen is wanted.
                canvas.translate(-source.scrollX.toFloat(), -source.scrollY.toFloat())
                source.draw(canvas)
            }
        } catch (e: Throwable) {
            // A page too large to draw, or out of memory: the clean runs without the animation.
            Trace.log("ACTION", "shred picture failed ${e.javaClass.simpleName}")
            null
        }
    }

    // The shredder animation over the page area, started by the quick clean (DECISIONS.md 157, 339).
    private fun shred(picture: Bitmap) {
        val at = IntArray(2)
        pageArea.getLocationInWindow(at)
        val content = findViewById<ViewGroup>(android.R.id.content)
        // Both places in the window: the content area starts below the status bar strip (DECISIONS.md 314, 336).
        val origin = IntArray(2)
        content.getLocationInWindow(origin)
        val left = at[0] - origin[0]
        val top = at[1] - origin[1]
        val area = android.graphics.Rect(left, top, left + pageArea.width, top + pageArea.height)
        content.addView(ShredView(this, picture, area) { content.removeView(it) }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // Long press on the shield (DECISIONS.md 151): cleans the open page's site at once, Shield Mode on or off, with no
    // question and no notice; the rings on the shield show it is done. Nothing happens in a tab that never held a web page.
    private fun quickClean(button: IconButton) {
        // Any tab that was used: also one now showing the start page over its page (DECISIONS.md 180). A tab never used has no
        // web page and nothing to clean.
        // Pictured before the clean, which may empty the page (a Stealth tab).
        finishClose()
        val picture = shredPicture()
        if (EngineAdapter.quickClean()) {
            button.pulseRing()
            picture?.let { shred(it) }
        }
    }

    private fun forgetBack(tab: Tab) {
        EngineAdapter.clearBack(tab)
        startBack = false
        backButton.isEnabled = if (homeOver) true else hasPage
        forwardButton.isEnabled = false
        refreshBack()
    }

    // Leaving Shield Mode: recording starts at the open page, which is the first one in History and in Back (382).
    private fun recordFromHere(tab: Tab) {
        if (tab.blank) return
        forgetBack(tab)
        val url = EngineAdapter.currentUrl() ?: return
        if (!url.startsWith("http://") && !url.startsWith("https://") || !History.recording(this)) return
        History.add(this, url, tab.key)
        tab.title?.let { History.rename(this, url, it) }
    }

    private fun leavePrivate(button: IconButton, delete: Boolean) {
        val rebuilt = EngineAdapter.activeTab()?.let { EngineAdapter.endShield(it, delete) } == true
        if (rebuilt) activate(EngineAdapter.activeIndex()) else EngineAdapter.activeTab()?.let { recordFromHere(it) }
        applySecure()
        button.setOn(false)
        button.contentDescription = "Shield Mode, off"
        showNotice(if (delete) "Shield Mode off. This session's additions are deleted." else "Shield Mode off. Nothing deleted.")
    }

    // Home: the start screen over the page; the page and its history stay. Back, or any new load, brings the page back.
    // Reached by Back with the page history used up (`fromBack`, DECISIONS.md 138), it is the first step of the history:
    // Back there does not bring the page back, it asks to be pressed again to exit.
    private fun showHome(fromBack: Boolean = false) {
        if (finding) closeFind()
        if (address.input.hasFocus()) leaveAddress()
        if (!hasPage || homeOver) {
            // A page asked for from the start screen is still loading: Home cancels that load and the start screen stays.
            if (loading) {
                EngineAdapter.stop()
                address.showUrl("")
            }
            return
        }
        EngineAdapter.stop()
        homeOver = true
        startBack = fromBack
        hasPage = false
        errorView.visibility = View.GONE
        address.showUrl("")
        reloadButton.isEnabled = false
        backButton.isEnabled = !fromBack
        // The page is kept under the start screen reached by Back, so Forward returns to it.
        forwardButton.isEnabled = fromBack
        startView.animate().cancel()
        startView.alpha = 0f
        startView.visibility = View.VISIBLE
        startView.animate().alpha(1f).setDuration(220).start()
        // What played behind the start screen is paused; the page's own play button carries on (DECISIONS.md 345).
        EngineAdapter.leavePage(true)
        refreshBack()
    }

    private fun closeHome() {
        if (!homeOver) return
        homeOver = false
        startBack = false
        hasPage = true
        searchBlock.reset()
        startView.animate().cancel()
        startView.animate().alpha(0f).setDuration(220).withEndAction { startView.visibility = View.GONE }.start()
        EngineAdapter.currentUrl()?.let { address.showUrl(it) }
        reloadButton.isEnabled = true
        backButton.isEnabled = true
        forwardButton.isEnabled = EngineAdapter.canGoForward()
        refreshBack()
    }

    // Forward from the start screen that Back brought returns to the kept page; otherwise the page's own history.
    private fun stepForward() {
        if (homeOver && startBack) closeHome() else EngineAdapter.goForward()
    }

    // The Back button: leaves the Home screen first, walks the page history, then returns to the start screen.
    private fun stepBack() {
        when {
            homeOver && !startBack -> closeHome()
            homeOver -> Unit
            EngineAdapter.canGoBack() -> EngineAdapter.goBack()
            hasPage -> showHome(fromBack = true)
        }
    }

    // On the start screen a single Back only warns; a second one within two seconds exits (DECISIONS.md 138).
    private fun exitOnSecondBack(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastExitBack <= 2000L) {
            finish()
            return true
        }
        lastExitBack = now
        showNotice("Press again to exit")
        return true
    }

    private fun openFind() {
        if (finding) return
        finding = true
        findBar.visibility = View.VISIBLE
        findBar.open()
        refreshBack()
    }

    private fun closeFind() {
        if (!finding) return
        finding = false
        EngineAdapter.clearFind()
        findBar.close()
        findBar.visibility = View.GONE
        refreshBack()
    }

    private fun closeSuggestions() {
        if (!::suggest.isInitialized) return
        suggest.stop()
        suggestList.hideList()
    }

    private fun onAddressFocus(focused: Boolean) {
        if (focused && finding) closeFind()
        if (!focused) closeSuggestions()
        if (::searchBlock.isInitialized) fadeField(searchBlock, !focused)
        setExpanded(focused)
        refreshBack()
    }

    // On the start page only one of the two search fields shows while the other is in use: the top address bar and the box
    // in the middle do the same thing (DECISIONS.md 175). The faded one keeps its place, so nothing moves.
    private fun fadeField(v: View, show: Boolean, lift: Float = 1f) {
        v.animate().cancel()
        val shift = Ui.dp(this, 5) * lift
        if (show) {
            v.visibility = View.VISIBLE
            if (v.alpha == 0f) v.translationY = shift
            v.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        } else {
            v.animate().alpha(0f).translationY(shift).setDuration(220).setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
                .withEndAction { v.visibility = View.INVISIBLE }.start()
        }
    }

    private fun leaveAddress() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.input.windowToken, 0)
        address.input.clearFocus()
        address.rootView.requestFocus()
    }

    // True when back was used: closes the editor first, then walks the page history.
    private fun handleBack(): Boolean {
        if (::video.isInitialized && video.showing) {
            EngineAdapter.exitFullscreen()
            return true
        }
        if (accentSheet.showing) {
            accentSheet.dismiss()
            return true
        }
        // A card over the tab list closes first.
        if (tabSwitcher.showing && sheet.showing) {
            sheet.dismiss()
            return true
        }
        if (tabSwitcher.showing) {
            tabSwitcher.hide()
            return true
        }
        if (peekCard.showing) {
            peekCard.dismiss()
            return true
        }
        if (linkCard.showing) {
            linkCard.dismiss()
            return true
        }
        if (cropScreen.showing) {
            cropScreen.dismiss()
            return true
        }
        if (sheet.showing) {
            sheet.dismiss()
            return true
        }
        if (reader != null) {
            closeReader()
            return true
        }
        if (finding) {
            closeFind()
            return true
        }
        if (address.input.hasFocus()) {
            leaveAddress()
            return true
        }
        if (::searchBlock.isInitialized && searchBlock.boxFocused()) {
            searchBlock.leaveBox()
            return true
        }
        if (homeOver && !startBack) {
            closeHome()
            return true
        }
        if (!homeOver && EngineAdapter.canGoBack()) {
            EngineAdapter.goBack()
            return true
        }
        if (hasPage && !homeOver) {
            showHome(fromBack = true)
            return true
        }
        // With other tabs open, Back from the start screen closes this tab; the last one asks to be pressed twice to exit.
        if (EngineAdapter.tabs.size > 1) {
            closeTabAt(EngineAdapter.activeIndex())
            return true
        }
        return exitOnSecondBack()
    }

    // Android 13+ with target SDK 36 no longer calls onBackPressed: a back callback must be registered.
    private fun refreshBack() {
        if (Build.VERSION.SDK_INT < 33) return
        // Back always has a step now (start screen, then the exit warning), so the callback stays registered.
        if (backCallback == null) registerBack()
    }

    @TargetApi(33)
    private fun registerBack() {
        val callback = OnBackInvokedCallback { handleBack() }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        backCallback = callback
    }

    @Suppress("DEPRECATION")
    @Deprecated("Used below API 33; newer versions use the back callback above.")
    override fun onBackPressed() {
        if (!handleBack()) super.onBackPressed()
    }

    private fun gateView(message: String): View {
        val pad = Ui.dp(this, 32)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.PAPER)
            setPadding(pad, pad, pad, pad)
        }
        column.addView(Ui.title(this, "Update WebView").apply { textSize = 28f })
        column.addView(Ui.body(this, message).apply {
            textSize = 16f
            setPadding(0, Ui.dp(this@MainActivity, 16), 0, Ui.dp(this@MainActivity, 28))
        })
        column.addView(Ui.pillButton(this, "Open Play Store").apply { setOnClickListener { openWebViewPage() } })
        return column
    }

    // Hands off to the Play Store or browser on the user's tap; Ardour sends nothing itself (DECISIONS.md 34).
    private fun openWebViewPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEBVIEW_PAGE)))
        } catch (_: ActivityNotFoundException) {
            // No app can open the link; the message above still tells the user what to do.
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (siteAccess.onResult(requestCode)) return
        if (requestCode == VoiceInput.REQUEST && ::searchBlock.isInitialized) {
            searchBlock.onPermissionResult(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
        }
    }

    // The clipboard can change while the app is away or while a bar is open: Paste follows it.
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        refreshClipboardButtons()
    }

    private fun refreshClipboardButtons() {
        if (::floatingBar.isInitialized && floatingBar.visibility == View.VISIBLE) {
            floatingBar.refresh(address.input.text.isNotEmpty(), clipboardHasText())
        }
        if (::searchBlock.isInitialized) searchBlock.refreshClipboard()
    }

    // The mic never keeps listening once the app leaves the screen.
    // The open tabs are kept whenever the app leaves the screen (DECISIONS.md 253), except while the Ask card still waits for an
    // answer: the saved session is what it offers back.
    // Leaving while a video is full screen: picture-in-picture (DECISIONS.md 271).
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (::video.isInitialized) video.enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        Trace.log("PIP", "mode=$isInPictureInPictureMode")
        pipBars(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            EngineAdapter.pipEnter()
            if (::video.isInitialized) video.pipStart()
        } else {
            EngineAdapter.holdVisible = false
            if (::video.isInitialized) video.pipStop()
            EngineAdapter.pipExit()
            stoppedAfterPip = false
            window.decorView.postDelayed({ expandToFull(0) }, 700)
        }
    }

    // The small window closed. If the app is on screen again the user touched the window or its full-screen button: the page's own
    // full-screen button is touched, as a tap on it in the page would be (DECISIONS.md 274). If the window was dismissed instead,
    // the app is stopped and nothing is done. An answer that does not show full screen leaves the page as it is.
    private fun expandToFull(attempt: Int) {
        if (isFinishing || isInPictureInPictureMode) return
        if (stoppedAfterPip) {
            Trace.log("FS", "skipped stopped")
            return
        }
        if (!hasWindowFocus()) {
            // The trace of 3.3.5: a dismissed window had no focus and a view of the window's own size; nothing is touched then.
            if (attempt < 3) window.decorView.postDelayed({ expandToFull(attempt + 1) }, 400) else Trace.log("FS", "skipped no focus")
            return
        }
        Trace.log("FS", "expand focus=${hasWindowFocus()}")
        fullScreenTry(0)
    }

    // Up to three tries (DECISIONS.md 276): the page's full-screen button is not drawn while its controls are hidden, and a touch
    // on a hidden control does nothing. After no button, or a touch without full screen, the controls are shown by a touch on the
    // video's upper left and the button is touched again.
    private fun fullScreenTry(n: Int) {
        if (isFinishing || isInPictureInPictureMode || stoppedAfterPip) return
        EngineAdapter.pipFullscreen { r ->
            if (r == "tap") {
                window.decorView.postDelayed({
                    val shown = ::video.isInitialized && video.showing
                    Trace.log("FS", "result try=$n shown=$shown")
                    if (!shown && n < 2) revealThenTry(n + 1)
                }, 1500)
            } else if (n < 2) revealThenTry(n + 1) else Trace.log("FS", "gave up")
        }
    }

    private fun revealThenTry(n: Int) {
        EngineAdapter.revealControls { window.decorView.postDelayed({ fullScreenTry(n) }, 500) }
    }

    // The small video window shows the page only: the address bar, find bar and floating bar are hidden and put back as they were.
    private fun pipBars(small: Boolean) {
        if (!::topBar.isInitialized || !::findBar.isInitialized || !::floatingBar.isInitialized) return
        if (small == pipBarsHidden) return
        val bars = arrayOf<View>(topBar, findBar, floatingBar)
        bars.forEachIndexed { i, bar ->
            if (small) {
                pipSaved[i] = bar.visibility
                bar.visibility = View.GONE
            } else {
                bar.visibility = pipSaved[i]
            }
        }
        pipBarsHidden = small
    }

    override fun onStop() {
        stoppedAfterPip = true
        leftTheScreen = true
        // Leaving Ardour ends an Undo (DECISIONS.md 394).
        finishClose()
        if (!TabStore.pendingRestore && !(askOpen && sheet.showing)) TabStore.saveSession(this)
        PrivacyReport.flush(this)
        // A peek is a passing look: it ends when Ardour leaves the screen, and whatever played in it stops.
        peekCard.drop()
        super.onStop()
    }

    override fun onPause() {
        Clipboard.unwatch(this, clipListener)
        if (::searchBlock.isInitialized) searchBlock.stopVoice()
        WebBridge.release()
        Listen.suspend(true)
        super.onPause()
    }

    override fun onDestroy() {
        BackgroundService.loading = false
        if (::video.isInitialized) video.pipStop()
        finishClose()
        if (isFinishing) RecentlyClosed.clear()
        if (isFinishing && EngineAdapter.privateActive && Prefs.get(this, Prefs.PRIVATE_CLOSE)) EngineAdapter.deletePrivateAdditions()
        peekCard.drop()
        saveTabState()
        TabStore.flush = null
        WebBridge.installHandler = null
        EngineAdapter.destroy(keepTabs = !isFinishing)
        if (isFinishing) AppIcon.applyPending(this)
        super.onDestroy()
    }

    private companion object {
        private const val REQUEST_FILE = 41
        private const val REQUEST_BOOKMARKS = 43
        private const val REQUEST_HISTORY = 45
        private const val REQUEST_PIN_PICTURE = 47
        private const val REQUEST_SAVE_FOLDER = 49
        private const val UNDO_MS = 3000L
        private const val SAVE_QUEUE_MOST = 20 // a page offering more than this at once has the rest dropped
        private const val CROP_SOURCE = 1440 // the longest side an uploaded picture is read at, about
        private const val PIN_SHORTCUT = 0
        private const val PIN_APP = 1
        private const val PIN_APP_OWN = 2
        const val ROW_HEIGHT = 34
        const val WEBVIEW_PAGE = "https://play.google.com/store/apps/details?id=com.google.android.webview"
    }
}
