package io.github.g_c_3.ardour

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.view.MenuInflater
import android.view.ViewConfiguration
import android.print.PrintDocumentAdapter
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.ScaleGestureDetector
import android.view.View
import android.animation.ValueAnimator
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.WebStorage
import android.webkit.RenderProcessGoneDetail
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import android.graphics.Bitmap
import android.os.Handler
import android.os.Message
import android.os.Looper
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.URLUtil
import android.webkit.WebViewClient
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

enum class PageError { OFFLINE, NOT_FOUND, UNREACHABLE, SECURITY, UNAVAILABLE, NOT_SECURE, OTHER }

// What the browser screen needs to hear from the engine.
interface PageListener {
    fun onError(url: String?, kind: PageError)
    fun onPage(url: String?, canGoBack: Boolean, canGoForward: Boolean)
    fun onProgress(percent: Int)
    fun onLoading(loading: Boolean)
    fun onNavigate(url: String)
    fun onFind(active: Int, total: Int)

    // The new page is on screen: nothing left over from the previous page is drawn any more.
    fun onCommitVisible() {}

    // A normal tab went to an address, and that page's title once it is known, for History (DECISIONS.md 362).
    fun onVisit(url: String, tab: String) {}
    fun onVisitName(url: String, name: String) {}

    // The open page's icon arrived, possibly after the load ended.
    fun onPageIcon(url: String) {}

    // A tapped link that leaves the page: another app's address, or a Play Store page. True when it was handled.
    fun onExternal(url: String): Boolean = false

    // A held text link (DECISIONS.md 356): true when a card was shown for it.
    fun onHold(held: Held): Boolean = false

    // A tapped web link to another site: true when an app took it (DECISIONS.md 350).
    fun onWebLink(url: String): Boolean = false

    // A page opened a window after a tap: the new tab is already in the list, at `index`, and is to be shown (DECISIONS.md 161).
    fun onTabOpened(index: Int) {}

    // A tab a page opened turned out to be only a download: it is to be closed and the page that opened it shown again.
    fun onDownloadTabSpent(tab: Tab, opener: Tab) {}

    // A page closed a window it had opened (window.close).
    fun onTabCloseRequest(index: Int) {}

    // A tap asked for a new window while the tab limit is reached.
    fun onTabLimit() {}

    // "Search" in the text selection menu (DECISIONS.md 228): the selected text, to be searched in a new tab; `where` says in
    // which kind of tab. The text is empty when it could not be read.
    fun onSearchSelection(text: String, where: SelectionAction) {}

    // "Read aloud" in the text selection menu.
    fun onReadSelection(text: String) {}

    // The page's player goes full screen and back (DECISIONS.md 271).
    fun onFullscreenShow(view: View) {}
    fun onFullscreenHide() {}

    // A page's upload button: `picker` is the system file picker's intent; the screen starts it and gives the result code and
    // data back through `done`. False when the screen cannot (DECISIONS.md 187).
    fun onChooseFile(picker: android.content.Intent, done: (Int, android.content.Intent?) -> Unit): Boolean = false

    // A page asks to use the camera, microphone, location or protected media (DECISIONS.md 189): `done` gets the kinds allowed.
    fun onSiteAccess(host: String, kinds: List<String>, done: (Set<String>) -> Unit) = done(emptySet())

    // A page tried to open a window without a tap and the pop-up choice was Ask: it was blocked.
    fun onPopupBlocked(host: String?) {}

    // A page offers a file to save (DECISIONS.md 302). Ignored where nothing overrides it (an app window).
    fun onDownload(offer: Downloads.Offer) {}

}

// What the peek card hears from its page view (DECISIONS.md 392).
interface PeekListener {
    fun onAddress(url: String?, title: String?)
    fun onProgress(percent: Int)
    fun onFailed(why: String)
    fun onFileOffered()
    fun onGone()
}

private var nextId = 1

// One browser tab (DECISIONS.md 161). `engineView` is used only in this file: it exists while the tab has been opened in
// this screen's life; a tab never opened, or one whose screen was rebuilt, has none and gets one when selected.
class Tab {
    // Stays the same while the tab lives, wherever it sits in the list (the tab strip follows tabs by it).
    val id: Int = nextId++

    var engineView: WebView? = null

    // The history of a view ended for a rebuild (Darker pages, DECISIONS.md 205); the next view of the tab restores it.
    var savedState: Bundle? = null

    // The engine could not put the saved history back in a new view: the tab loads its address instead (DECISIONS.md 333).
    var restoreFailed = false
    var url: String? = null
    var title: String? = null

    // When the tab was last on screen, for Close old tabs (DECISIONS.md 254).
    var lastUsed: Long = System.currentTimeMillis()

    // Ardour put this tab to sleep in this run (333). A tab restored from last time and not opened yet has no view either, but
    // was never put to sleep, so it carries no moon.
    var slept = false

    // Never navigated: the start screen shows.
    var blank = true

    // The start screen is shown over the tab's page (Home, or Back past the first page), and whether Back brought it.
    var home = false
    var startBack = false

    // Marks this tab's visits in History, across restarts, so that Shield Mode takes out only its own (DECISIONS.md 384).
    var key: String = java.util.UUID.randomUUID().toString().take(8)

    // Set when the back list was cleared while a page was still loading: it is cleared once more when that page is done.
    var forgetBack = false

    // A small picture of the tab for the tab list (DECISIONS.md 162); memory only, gone with the app.
    var preview: Bitmap? = null

    // The page's small icon and the host it came from, memory only, for Pin to home (DECISIONS.md 267).
    var icon: Bitmap? = null
    var iconHost: String? = null

    // The host of the page last started or shown: an icon is taken only for it (DECISIONS.md 364).
    var startedHost: String? = null

    // Shield Mode for this tab, and the hosts it opened while shielded (DECISIONS.md 134, 163).
    var shield = false

    // A Stealth tab: its pages live in the separate Stealth profile (DECISIONS.md 208). Implies shield.
    var stealth = false

    // The tab whose page opened this one (DECISIONS.md 161).
    var openedFrom: Tab? = null
    val hosts = LinkedHashSet<String>()
}

// The only file that calls android.webkit or androidx.webkit (DECISIONS.md 26). An engine API change is fixed here.
object EngineAdapter {
    private val OFFLINE_CODES = setOf(
        WebViewClient.ERROR_HOST_LOOKUP,
        WebViewClient.ERROR_CONNECT,
        WebViewClient.ERROR_TIMEOUT,
        WebViewClient.ERROR_IO,
    )
    private const val ERROR_FAILED_SSL_HANDSHAKE = WebViewClient.ERROR_FAILED_SSL_HANDSHAKE

    // The name of the profile a Stealth session lives in (DECISIONS.md 208).
    private const val STEALTH_PROFILE = "stealth"
    // The active tab's page view; every call below that works on "the page" works on this one.
    private var webView: WebView? = null
    private val tabList = ArrayList<Tab>()
    private var activeTab: Tab? = null
    private var engineLost: () -> Unit = {}

    // App windows (DECISIONS.md 297): page views owned by an AppActivity, outside the tab list. Each reports to its own listener
    // and counts as a live view in the callbacks of makeView, so it loads, reports and asks for files like the open tab does.
    private val appViews: MutableSet<WebView> = java.util.Collections.newSetFromMap(java.util.WeakHashMap<WebView, Boolean>())
    private val appLost = java.util.WeakHashMap<WebView, () -> Unit>()

    private fun live(view: WebView): Boolean = view === webView || view in appViews

    // Peek views (DECISIONS.md 392): the value says it was opened from a Shield or Stealth tab; the request thread reads it.
    private val peekViews: MutableMap<WebView, Boolean> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val peekSeen = java.util.WeakHashMap<WebView, LinkedHashSet<String>>()
    // The most tabs open at once; the Settings value, read by the activity (DECISIONS.md 181).
    var maxTabs = 12
    // The engine's own words for the last page error (such as net::ERR_INVALID_RESPONSE), shown small on the error screen.
    var lastErrorDetail = ""
    private var defaultAgent: String? = null
    private var defaultMetadata: UserAgentMetadata? = null
    private var bypassCache = false
    private var lastCommitUrl: String? = null
    private var httpErrorsLogged = 0
    private var resourcesLogged = 0
    private var userNavAt = 0L
    // One per page view: a single shared handle removed the script from one tab when another was set (NOTES 114).
    private val desktopScripts = java.util.WeakHashMap<WebView, ScriptHandler>()
    // An app window's own Desktop switch (DECISIONS.md 338); other views follow `desktopSite`.
    private val appDesktop = java.util.WeakHashMap<WebView, Boolean>()

    private fun desktopFor(view: WebView): Boolean = appDesktop[view] ?: desktopSite

    // The element hiding script of each live view (DECISIONS.md 199), kept so it can be replaced when a site choice changes.
    private val hidingScripts = java.util.WeakHashMap<WebView, List<ScriptHandler>>()

    init {
        SiteRules.onChanged = {
            refreshHiding()
            syncAutoCookies()
        }
    }

    // Every live view gets the script built again; it takes effect from the next page load (the engine's rule for scripts).
    fun refreshHiding() {
        for (tab in tabList) tab.engineView?.let { applyHiding(it) }
    }

    private fun applyHiding(view: WebView) {
        hidingScripts.remove(view)?.forEach { it.remove() }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val handlers = ArrayList<ScriptHandler>()
        val began = SystemClock.uptimeMillis()
        ElementHiding.script(view.context)?.let { js ->
            try {
                handlers.add(WebViewCompat.addDocumentStartJavaScript(view, js, setOf("*")))
            } catch (_: IllegalArgumentException) {
                // The origin rule was refused; pages show their ad slots.
                Trace.log("ENGINE", "element hiding script refused")
            }
        }
        ElementHiding.siteScript(view.context)?.let { site ->
            try {
                handlers.add(WebViewCompat.addDocumentStartJavaScript(view, site.js, site.origins))
            } catch (_: IllegalArgumentException) {
                Trace.log("ENGINE", "element hiding site script refused")
            }
        }
        if (!Prefs.get(view.context, Prefs.DIAG_NO_VIDEO_ADS)) try {
            handlers.add(WebViewCompat.addDocumentStartJavaScript(view, VideoAds.script(view.context), VideoAds.ORIGINS))
        } catch (_: IllegalArgumentException) {
            // The origin rule was refused; YouTube shows its video ads.
            Trace.log("ENGINE", "video ads script refused")
        }
        hidingScripts[view] = handlers
        Trace.log("ENGINE", "element hiding scripts ${handlers.size} set in ${SystemClock.uptimeMillis() - began} ms")
    }

    private var forceZoomScript: ScriptHandler? = null
    private var forceZoomOn = false
    private var textScale = 100f

    // The page text size chosen in Settings, in percent (DECISIONS.md 235). The pinch size of the wrap mode starts from it.
    private var baseText = 100

    private fun baseTextOf(context: Context): Int = Prefs.getString(context, Prefs.TEXT_SIZE, "100").toIntOrNull()?.coerceIn(50, 300) ?: 100

    // Called when the browser comes back to the screen: a new choice applies to every open page at once.
    fun applyTextSize(context: Context) {
        val base = baseTextOf(context)
        if (base == baseText) return
        baseText = base
        textScale = base.toFloat()
        for (tab in tabList) tab.engineView?.settings?.textZoom = base
    }

    // Viewport rewrite for "Force zoom": drops user-scalable=no and any maximum-scale, now and when the page changes it.
    // Desktop site: pages are laid out 1024 px wide, as other browsers do, so the whole page fits the screen at first.
    // The engine always obeys a page's own viewport tags (the last one wins), so every one is rewritten as it appears and
    // kept that way; a page without one already gets a wide layout, so none is added (DECISIONS.md 76, 79).
    // After 20 rewrites the script stops: a page that sets its tag back each time would otherwise freeze it (DECISIONS.md 89).
    // The layout width in css px; the script below uses the same number.
    private const val DESKTOP_WIDTH = 1024

    private const val DESKTOP_VIEWPORT_JS = """
(function () {
  // Phone agents say Mobile; a script left over from the desktop switch then does nothing (DECISIONS.md 90).
  if (/Mobile/i.test(navigator.userAgent)) return;
  var W = 'width=1024';
  var obs;
  var n = 0;
  var done = false;
  function fix() {
    if (done) return;
    var list = document.querySelectorAll('meta[name="viewport" i]');
    for (var i = 0; i < list.length; i++) {
      var m = list[i];
      if (m.getAttribute('content') !== W) {
        if (++n > 20) { done = true; obs.disconnect(); return; }
        m.setAttribute('content', W);
      }
      obs.observe(m, { attributes: true, attributeFilter: ['content'] });
    }
  }
  obs = new MutationObserver(function () {
    fix();
    if (!done && document.head) obs.observe(document.head, { childList: true });
  });
  function setup() {
    if (!document.documentElement) return false;
    obs.observe(document.documentElement, { childList: true });
    if (document.head) obs.observe(document.head, { childList: true });
    fix();
    return true;
  }
  if (!setup()) {
    new MutationObserver(function (muts, o) { if (setup()) o.disconnect(); }).observe(document, { childList: true });
  }
})();
"""

    private const val FORCE_ZOOM_JS = """
        (function () {
          if (window.__ardourZoomFix) { window.__ardourZoomFix(); return; }
          function fix() {
            var m = document.querySelector('meta[name=viewport]');
            if (!m) return;
            var c = m.getAttribute('content') || '';
            var n = c.replace(/user-scalable\s*=\s*[^,;\s]+/gi, 'user-scalable=yes')
                     .replace(/maximum-scale\s*=\s*[^,;\s]+/gi, 'maximum-scale=10');
            if (n.indexOf('user-scalable') < 0) n += (n ? ', ' : '') + 'user-scalable=yes';
            if (n !== c) m.setAttribute('content', n);
          }
          Object.defineProperty(window, '__ardourZoomFix', { value: fix });
          fix();
          document.addEventListener('DOMContentLoaded', fix);
          new MutationObserver(fix).observe(document, {childList: true, subtree: true, attributes: true, attributeFilter: ['content']});
        })();
    """

    // Reader mode: finds the main text of the open page and returns it as JSON text (title, byline, site, blocks).
    // It only reads the page; the result is shown as plain text, never as markup (DECISIONS.md 55).
    private const val READER_JS = """
(function () {
  try {
    var SKIP = /^(NAV|ASIDE|FOOTER|HEADER|FORM|SCRIPT|STYLE|NOSCRIPT|IFRAME|SVG|BUTTON|SELECT|TEXTAREA|FIGURE|TABLE|INS|AMP-AD|VIDEO|AUDIO|CANVAS|OBJECT|EMBED)$/;
    var JUNK = /comment|share|social|related|promo|advert|sidebar|cookie|subscribe|newsletter|popup|modal|breadcrumb|recommend|outbrain|taboola|menu|footer|adsbygoogle|doubleclick|(^|[\s_-])ads?($|[\s_-])/i;
    // Only these stay inside the running paragraph; any other element (including unknown ones) starts a new paragraph.
    var INLINE = /^(A|ABBR|B|BDI|BDO|CITE|CODE|DATA|DFN|EM|FONT|I|IMG|KBD|LABEL|MARK|Q|S|SAMP|SMALL|SPAN|STRONG|SUB|SUP|TIME|U|VAR|WBR)$/;
    var BLOCKISH = 'p,div,ul,ol,li,h1,h2,h3,h4,h5,h6,blockquote,section,article,pre,table';
    // Lines that end the article: what follows is comments, widgets and recommendations.
    var STOP = /^(end of article|related (stories|articles|news|posts)|recommended for you|you may (also )?like|read next|more from .{1,30}|sponsored (links|content)|what readers are saying|join (the )?conversation|all comments.*|comments( \(\d+\))?)$/i;
    function clean(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
    function textOf(el) { return clean(el.innerText || el.textContent); }
    function ownText(el) {
      var t = '';
      for (var n = el.firstChild; n; n = n.nextSibling) if (n.nodeType === 3) t += n.nodeValue;
      return clean(t);
    }
    function meta(sel) { var m = document.querySelector(sel); return m ? clean(m.getAttribute('content')) : ''; }
    // Author and date from the page's structured data when it has any.
    function structured() {
      var out = {}, nodes = document.querySelectorAll('script[type="application/ld+json"]');
      function walkLd(o) {
        if (!o || typeof o !== 'object') return;
        if (Array.isArray(o)) { o.forEach(walkLd); return; }
        if (o['@graph']) walkLd(o['@graph']);
        var t = o['@type'];
        t = Array.isArray(t) ? t.join(' ') : String(t || '');
        if (/Article|BlogPosting|Report/.test(t)) {
          if (!out.author && o.author) {
            var list = Array.isArray(o.author) ? o.author : [o.author];
            out.author = list.map(function (x) { return typeof x === 'string' ? x : (x && x.name) || ''; }).filter(Boolean).slice(0, 3).join(', ');
          }
          if (!out.date) out.date = o.datePublished || o.dateCreated || '';
        }
      }
      for (var k = 0; k < nodes.length; k++) { try { walkLd(JSON.parse(nodes[k].textContent)); } catch (e) {} }
      return out;
    }
    function fmt(v) {
      var d = new Date(v);
      if (isNaN(d.getTime())) return '';
      try { return d.toLocaleDateString(undefined, { year: 'numeric', month: 'long', day: 'numeric' }); } catch (e) { return d.toDateString(); }
    }
    // One element that never belongs to the article: page furniture, hidden, or (unless lenient) named like an advert or widget.
    var lenient = false;
    var trusted = false; // true for text Readability already cleaned: no page styles to consult
    function bad(n) {
      if (SKIP.test(n.tagName.toUpperCase()) || n.hidden || n.getAttribute('aria-hidden') === 'true') return true;
      var cls = typeof n.className === 'string' ? n.className : '';
      if (trusted) return false;
      if (!lenient && JUNK.test((n.id || '') + ' ' + cls)) return true;
      var st = getComputedStyle(n);
      return st.display === 'none' || st.visibility === 'hidden';
    }
    function skipped(el, root) {
      for (var n = el; n && n !== root; n = n.parentNode) if (n.nodeType === 1 && bad(n)) return true;
      return false;
    }
    // Short description of an element and its ancestors (tag, id, first classes) for the diagnostic report.
    function short(n) {
      var c = typeof n.className === 'string' ? n.className.trim().split(/\s+/).slice(0, 3).join('.') : '';
      return n.tagName.toLowerCase() + (n.id ? '#' + n.id.slice(0, 20) : '') + (c ? '.' + c.slice(0, 40) : '');
    }
    function path(el) {
      var p = [];
      for (var n = el, i = 0; n && n.nodeType === 1 && i < 6; n = n.parentNode, i++) p.push(short(n));
      return p.reverse().join(' > ');
    }
    function chars(list) {
      var c = 0;
      for (var i = 0; i < list.length; i++) if (list[i][0] === 'p' || list[i][0] === 'q') c += list[i][1].length;
      return c;
    }

    // Turns a container into blocks in reading order. Text sitting loose between elements becomes paragraphs too
    // (a double line break starts a new one), so pages that skip paragraph tags still read properly.
    function collect(root, title) {
    var out = [], total = 0, last = '', stopped = false;
    function push(kind, text, marker) {
      if (stopped || out.length >= 600 || total >= 300000) return;
      var t = kind === 'c' ? String(text || '').replace(/\s+$/, '').slice(0, 4000) : clean(text);
      if (!t) return;
      if (t.length <= 40 && STOP.test(t)) { stopped = true; return; }
      if (kind === 'p' && (t.length < 20 || /^advertisement$/i.test(t))) return;
      if (kind === 'q' && t.length < 10) return;
      if ((kind === '1' || kind === '2' || kind === '3') && (t.length < 2 || t.length > 200 || t === title)) return;
      if (kind === 'l' && t.length < 2) return;
      if (t === last) return;
      last = t;
      out.push([kind, t, marker || '']);
      total += t.length;
    }
    function walk(el) {
      var buf = '';
      function flush() {
        if (!buf) return;
        var parts = buf.split(/\u0001\s*\u0001/);
        for (var k = 0; k < parts.length; k++) push('p', parts[k].replace(/\u0001/g, ' '));
        buf = '';
      }
      for (var n = el.firstChild; n && !stopped; n = n.nextSibling) {
        if (n.nodeType === 3) { buf += n.nodeValue; continue; }
        if (n.nodeType !== 1) continue;
        var tag = n.tagName.toUpperCase();
        if (tag === 'BR') { buf += '\u0001'; continue; }
        if (bad(n)) { flush(); continue; }
        if (INLINE.test(tag) && !n.querySelector(BLOCKISH)) { buf += (n.innerText || n.textContent || ''); continue; }
        flush();
        block(n, tag);
      }
      flush();
    }
    function block(n, tag) {
      if (/^H[1-6]$/.test(tag)) push(tag === 'H1' ? '1' : tag === 'H2' ? '2' : '3', textOf(n));
      else if (tag === 'P') push('p', textOf(n));
      else if (tag === 'BLOCKQUOTE') push('q', textOf(n));
      else if (tag === 'PRE') push('c', n.textContent);
      else if (tag === 'UL' || tag === 'OL') {
        var idx = 0;
        for (var li = n.firstElementChild; li; li = li.nextElementSibling) {
          if (li.tagName !== 'LI' || bad(li)) continue;
          idx++;
          if (li.querySelector('li')) walk(li);
          else push('l', textOf(li), tag === 'OL' ? idx + '.' : '\u2022');
        }
      } else if (tag === 'LI') push('l', textOf(n), '\u2022');
      else walk(n);
    }
      walk(root);
      return out;
    }

    function attempt() {
      // Find the container that holds most running text. Text in paragraphs counts for the paragraph's parents;
      // text sitting directly in other elements (pages that do not use paragraph tags) counts for that element.
      var W = [1, 0.7, 0.5], scores = new Map(), best = null, bestScore = 0;
      var cands = document.body.querySelectorAll('p, div, section, article, main');
      for (var i = 0; i < cands.length; i++) {
        var c = cands[i], isP = c.tagName === 'P';
        var t0 = isP ? textOf(c) : ownText(c);
        if (t0.length < 40 || skipped(c, document.body)) continue;
        var s = 1 + Math.min(10, Math.floor(t0.length / 100)) + Math.min(3, t0.split(',').length - 1);
        var n = isP ? c.parentNode : c;
        for (var d = 0; d < 3 && n && n !== document.documentElement; d++, n = n.parentNode) {
          scores.set(n, (scores.get(n) || 0) + s * W[d]);
        }
      }
      var ranked = [];
      scores.forEach(function (v, el) { ranked.push([v, el]); if (v > bestScore) { bestScore = v; best = el; } });
      ranked.sort(function (x, y) { return y[0] - x[0]; });
      var top = ranked.slice(0, 4).map(function (x) { return Math.round(x[0]) + ' ' + path(x[1]); });
      var root = best || document.body;
      var art = root.closest('article, [itemprop=articleBody]');
      if (art) root = art;
      var h1 = root.querySelector('h1') || document.querySelector('h1');
      var title = h1 ? textOf(h1) : '';
      if (!title || title.length > 200) title = meta('meta[property="og:title"]') || clean(document.title);

      var out = collect(root, title);
      return { title: title, out: out, root: path(root), top: top };
    }

    // Diagnostic report (long press on the reader's title): page structure and slow requests, no page text.
    function report(strict, loose, rdInfo) {
      var lines = ['Ardour reader report', 'host ' + location.hostname, 'readability ' + rdInfo + ', used ' + strict.root,
        'strict chars ' + chars(strict.out) + ' root ' + strict.root, 'lenient chars ' + chars(loose.out) + ' root ' + loose.root];
      strict.top.forEach(function (t) { lines.push(' strict top ' + t); });
      loose.top.forEach(function (t) { lines.push(' lenient top ' + t); });
      var big = [], els = document.body.querySelectorAll('p, div, section, article, main');
      for (var i = 0; i < els.length; i++) {
        var t = els[i].tagName === 'P' ? textOf(els[i]) : ownText(els[i]);
        if (t.length >= 150) big.push([t.length, els[i]]);
      }
      big.sort(function (x, y) { return y[0] - x[0]; });
      big.slice(0, 6).forEach(function (b) {
        var why = '';
        for (var n = b[1]; n && n !== document.body; n = n.parentNode) {
          if (n.nodeType === 1 && bad(n)) { why = ' skipped-by ' + short(n); break; }
        }
        lines.push(' text ' + b[0] + ' ' + path(b[1]) + why);
      });
      try {
        var es = performance.getEntriesByType('resource');
        var slow = es.filter(function (e) { return e.duration > 3000; }).sort(function (x, y) { return y.duration - x.duration; });
        lines.push('resources ' + es.length + ', slower than 3 s: ' + slow.length);
        slow.slice(0, 8).forEach(function (e) {
          var h = '';
          try { var u = new URL(e.name); h = u.hostname + u.pathname.slice(0, 30); } catch (x) { h = e.name.slice(0, 40); }
          lines.push(' slow ' + Math.round(e.duration) + ' ms ' + e.initiatorType + ' ' + h);
        });
      } catch (e) { lines.push('resource timing unavailable'); }
      lines.push('page height ' + document.documentElement.scrollHeight + ' screen ' + window.innerHeight);
      return lines.join('\n');
    }

    var info = structured();
    var by = clean(info.author) || meta('meta[name="author"]');
    if (!by) { var a = document.querySelector('[rel=author], [itemprop=author]'); by = a ? textOf(a) : ''; }
    var tm = document.querySelector('time[datetime]');
    var date = fmt(info.date || meta('meta[property="article:published_time"]') || (tm ? tm.getAttribute('datetime') : ''));
    var site = meta('meta[property="og:site_name"]') || location.hostname.replace(/^www\./, '');

    // Both passes always run. The lenient one ignores names like "ad" or "menu" on containers; it is used only when it
    // finds clearly more text (a page whose article sits inside such a container).
    var r = attempt();
    lenient = true;
    var r2 = attempt();
    lenient = false;
    if (chars(r2.out) > chars(r.out) * 1.6 + 100) r = r2;
    // Mozilla Readability, when loaded, reads a copy of the page; its cleaned article is turned into blocks by the same
    // code and wins when it finds a real article. It is skipped while the page is scrolled in steps, because it needs
    // the whole page at once.
    var rdMeta = null, rdInfo = 'absent';
    if (window.__ardourRd && !window.__ardourMerge) {
      rdInfo = 'no article';
      try {
        var art = new window.__ardourRd(document.cloneNode(true)).parse();
        if (art && art.content) {
          var doc = new DOMParser().parseFromString(art.content, 'text/html');
          trusted = true;
          var rdOut = collect(doc.body, clean(art.title));
          trusted = false;
          rdInfo = 'chars ' + chars(rdOut);
          if (chars(rdOut) >= 300 && chars(rdOut) >= chars(r.out) * 0.5) {
            r = { title: clean(art.title) || r.title, out: rdOut, root: 'readability', top: [] };
            rdMeta = art;
          }
        }
      } catch (e) { trusted = false; rdInfo = 'failed'; }
    }
    if (rdMeta) {
      if (!by) by = clean(rdMeta.byline || '');
      if (!date && rdMeta.publishedTime) date = fmt(rdMeta.publishedTime);
    }
    if (window.__ardourReport) return report(r, r2, rdInfo);
    var out = r.out;
    // While the page is being scrolled in steps (pages that only keep the text near the screen), results of every
    // step are gathered here, new blocks added in the order they were first seen.
    if (window.__ardourMerge) {
      var acc = window.__ardourAcc || (window.__ardourAcc = []);
      var seen = window.__ardourSeen || (window.__ardourSeen = {});
      for (var q = 0; q < out.length && acc.length < 600; q++) {
        if (!seen[out[q][1]]) { seen[out[q][1]] = 1; acc.push(out[q]); }
      }
      out = acc;
    }
    return JSON.stringify({ t: r.title, a: by.slice(0, 80), d: date, s: site, e: rdMeta ? 'rd' : 'own', c: chars(out), k: document.documentElement.scrollHeight > 3 * window.innerHeight ? 1 : 0, b: out });
  } catch (e) {
    return null;
  }
})()
    """

    // Before reading, the page is scrolled to its end (up to three short rounds, while it keeps growing by more than 8%) so text
    // it loads on scroll is present. If that still gives too little text, the page is scrolled down in screen-sized steps
    // and what is on screen at each step is gathered (pages that keep only the text near the screen). Afterwards the page
    // is put back where it was. This causes only the page's own loads.
    private const val PRELOAD_JS = """(function () { if (window.__ardourY === undefined) window.__ardourY = window.scrollY; window.scrollTo(0, document.documentElement.scrollHeight); return document.documentElement.scrollHeight; })()"""
    private const val RESTORE_JS = """(function () { if (window.__ardourY !== undefined) { window.scrollTo(0, window.__ardourY); delete window.__ardourY; } delete window.__ardourMerge; delete window.__ardourAcc; delete window.__ardourSeen; delete window.__ardourRd; })();"""
    private const val STEP_START_JS = """(function () { window.__ardourMerge = true; delete window.__ardourAcc; delete window.__ardourSeen; if (window.__ardourY === undefined) window.__ardourY = window.scrollY; window.scrollTo(0, 0); })();"""
    private const val STEP_JS = """(function () { window.scrollBy(0, Math.max(200, window.innerHeight * 0.9)); return Math.round(window.scrollY) + '|' + document.documentElement.scrollHeight + '|' + window.innerHeight; })()"""
    private const val PRELOAD_ROUNDS = 3
    private const val PRELOAD_WAIT_MS = 300L
    private const val STEP_WAIT_MS = 160L
    private const val STEP_MAX = 24
    private const val MIN_CHARS = 600

    // Desktop site (user switch): a desktop user-agent string. Kept across a view rebuild.
    var desktopSite = false
        private set

    // Launch gate (DECISIONS.md 28): null when the engine meets the app's needs, else the text to show.
    // No WebView version number is claimed; the check is the package and the profile feature at run time.
    fun launchGateMessage(context: Context): String? {
        val pkg = WebViewCompat.getCurrentWebViewPackage(context)
        val ok = pkg != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        return if (ok) null else
            "Ardour needs a newer Android System WebView.\n\nOpen it in the Play Store, tap Update, then open Ardour again.\n\nNo Play Store? Update WebView through your phone maker's app store or system update."
    }

    // For Settings: the WebView package and version in use, or null when none is found.
    fun webViewVersion(context: Context): String? =
        WebViewCompat.getCurrentWebViewPackage(context)?.let { "${it.versionName} (${it.packageName})" }

    private var pageListener: PageListener? = null
    private val blankPoster: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) } // fully transparent
    // True while a video is full screen: the page views then keep counting as visible when the window is not (DECISIONS.md 271).
    @Volatile var holdVisible = false
    private var customCallback: WebChromeClient.CustomViewCallback? = null // the page's way back out of full screen

    // The small video window (DECISIONS.md 271): the page shows only its playing video while the window is small.
    fun pipEnter() {
        webView?.evaluateJavascript(PipScript.ENTER) { Trace.log("PIP", "script enter=${it?.take(40)}") }
    }

    // The small window's play and pause button (DECISIONS.md 273): the answer is "playing", "paused" or "none".
    fun pipToggle(onState: (String?) -> Unit) {
        webView?.evaluateJavascript(PipScript.TOGGLE) { onState(it?.trim('"')) }
    }

    fun pipPlayState(onState: (String?) -> Unit) {
        webView?.evaluateJavascript(PipScript.PLAYING) { onState(it?.trim('"')) }
    }

    // Temporary (DECISIONS.md 274, 278): the page video's state a few times after the small window closes or full screen opens.
    private val probeHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun probeAt(tag: String, ms: Long) {
        probeHandler.postDelayed({ webView?.evaluateJavascript(PipScript.PROBE) { Trace.log("VIDEO", "probe $tag ${it?.trim('"')}") } }, ms)
    }

    private fun syncAt(tag: String, ms: Long, stage: Int) {
        probeHandler.postDelayed({ webView?.evaluateJavascript(PipScript.sync(stage)) { Trace.log("VIDEO", "sync $tag ${it?.trim('"')}") } }, ms)
    }

    // The full-screen layer came up: the page player's state is brought in line with the video (DECISIONS.md 275).
    fun syncFullScreen() {
        syncAt("fs+600ms", 600, 1)
        syncAt("fs+2000ms", 2000, 2)
        probeAt("fs+1500ms", 1500)
        probeAt("fs+3000ms", 3000)
    }

    // The app came back to the screen (DECISIONS.md 279): on a YouTube video the page video's state is written down and the player's
    // state is brought in line with the video, as after the small window. Owner report: a long loading circle after the app was away.
    fun resumeProbe() {
        if (!isWatch(webView?.url)) return
        for (s in longArrayOf(1, 3, 6, 10)) probeAt("resume+${s}s", s * 1000)
        syncAt("resume+1500ms", 1500, 1)
        syncAt("resume+4000ms", 4000, 2)
    }

    private fun isWatch(url: String?): Boolean {
        val u = try { android.net.Uri.parse(url ?: return false) } catch (e: Exception) { return false }
        val host = u.host ?: return false
        return (host == "youtube.com" || host.endsWith(".youtube.com")) && u.path?.startsWith("/watch") == true
    }

    // DECISIONS.md 283: the two requests a YouTube page makes to Google's ad hosts that the player may wait on (trace of 3.4.3: a
    // 403 for the status script at every load, a cross-origin failure for the id request, retried every 7 to 15 s).
    private fun isYtAdCheck(rules: PageRules, request: WebResourceRequest): Boolean {
        if (!(rules.host == "youtube.com" || rules.host.endsWith(".youtube.com"))) return false
        val h = request.url.host?.lowercase() ?: return false
        val p = request.url.path ?: return false
        return (h == "static.doubleclick.net" && p == "/instream/ad_status.js") || (h == "googleads.g.doubleclick.net" && p.startsWith("/pagead/id"))
    }

    // An empty answer the page may read: status 200 (204 to a preflight), no body, and the page's own origin allowed, so a script that
    // asks for it gets a finished request and not a cross-origin failure.
    private fun readableEmpty(request: WebResourceRequest): WebResourceResponse {
        val h = HashMap<String, String>()
        request.requestHeaders["Origin"]?.let { origin ->
            h["Access-Control-Allow-Origin"] = origin
            h["Access-Control-Allow-Credentials"] = "true"
            h["Vary"] = "Origin"
            request.requestHeaders["Access-Control-Request-Headers"]?.let { h["Access-Control-Allow-Headers"] = it }
            if (request.method == "OPTIONS") h["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS"
        }
        val empty = java.io.ByteArrayInputStream(ByteArray(0))
        if (request.method == "OPTIONS") return WebResourceResponse("text/plain", "utf-8", 204, "No Content", h, empty)
        val script = request.url.path?.endsWith(".js") == true
        return WebResourceResponse(if (script) "application/javascript" else "text/plain", "utf-8", 200, "OK", h, empty)
    }

    // DECISIONS.md 283: while a YouTube video sits at the start, its state is written down every 2 s for 30 s. A new video (a changed
    // `v` value) starts the series again; a page start resets it so a reload does too. Read-only.
    private val watchHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var watchId: String? = null
    // DECISIONS.md 284: the newest video request start (page ms) already written; the page keeps its timing entries across videos.
    private var timingSeen = 0L

    // `view` is the page view the video is in: a tab's, or an app window's (DECISIONS.md 343).
    private fun watchNav(view: WebView, url: String?) {
        val short = shortId(url)
        if (url == null || (short == null && !isWatch(url))) {
            watchHandler.removeCallbacksAndMessages(null)
            watchId = null
            return
        }
        val id = short ?: try { android.net.Uri.parse(url).getQueryParameter("v") } catch (e: Exception) { null } ?: return
        if (id == watchId) return
        watchId = id
        watchHandler.removeCallbacksAndMessages(null)
        var unmuteDone = false
        for (s in 2..30 step 2) {
            watchHandler.postDelayed({
                // DECISIONS.md 295: unmute once, only with the Diagnostics switch "YouTube sound on start" on; the result is traced.
                // Not a tab that is no longer in front, nor an app window that has closed.
                val wv = view.takeIf { live(it) } ?: return@postDelayed
                if (s <= 8 && !unmuteDone && Prefs.ytSound(wv.context)) {
                    wv.evaluateJavascript(PipScript.UNMUTE) { raw ->
                        val um = raw?.trim('"') ?: ""
                        if (um != "novideo" && um != "") {
                            Trace.log("VIDEO", "unmute+${s}s $um")
                            if (um.startsWith("via=") || s >= 4) unmuteDone = true
                        }
                    }
                }
                wv.evaluateJavascript(PipScript.WATCH) { Trace.log("VIDEO", "watch+${s}s ${it?.trim('"')}") }
                wv.evaluateJavascript(PipScript.timing(timingSeen)) { raw ->
                    val parts = raw?.trim('"')?.split("|") ?: return@evaluateJavascript
                    if (parts.size != 3) return@evaluateJavascript
                    val entries = parts[2]
                    if (entries.isNotEmpty()) {
                        val newest = entries.split(";").mapNotNull { e -> e.split(",").firstOrNull()?.toLongOrNull() }.maxOrNull()
                        if (newest != null && newest > timingSeen) timingSeen = newest
                        Trace.log("VIDEO", "timing+${s}s now=${parts[0]} n=${parts[1]} start,ms,bytes,proto,host $entries")
                    } else if (s == 30) {
                        Trace.log("VIDEO", "timing+${s}s now=${parts[0]} n=${parts[1]} none new")
                    }
                }
            }, s * 1000L)
        }
    }

    // The video's id on a Shorts page (DECISIONS.md 346), else null.
    private fun shortId(url: String?): String? {
        val u = android.net.Uri.parse(url ?: return null)
        val path = u.path ?: return null
        if (!isYoutubeHost(u.host?.lowercase()) || !path.startsWith("/shorts/")) return null
        return path.removePrefix("/shorts/").substringBefore('/').ifEmpty { null }
    }

    private fun probeNav(url: String?) {
        probeHandler.removeCallbacksAndMessages(null)
        if (!isWatch(url)) return
        // A video opened inside the page is no new page load: the request lines of the trace count again from here.
        resourcesLogged = 0
        httpErrorsLogged = 0
    }

    // A touch on the page's video away from its middle, so the player shows its controls (DECISIONS.md 276).
    fun revealControls(done: () -> Unit) {
        val view = webView ?: return done()
        view.evaluateJavascript(PipScript.VIDEO_POINT) { raw ->
            val m = Regex("^(-?\\d+),(-?\\d+) ").find(raw?.trim('"') ?: "")
            val x = m?.groupValues?.get(1)?.toFloatOrNull()
            val y = m?.groupValues?.get(2)?.toFloatOrNull()
            if (x != null && y != null && x >= 0 && y >= 0 && x <= view.width && y <= view.height) {
                Trace.log("FS", "reveal $x,$y")
                touch(view, x, y)
            } else Trace.log("FS", "reveal none")
            done()
        }
    }

    // The small window closed by the expand tap (DECISIONS.md 274): the page's own full-screen button is found and touched with a
    // real touch event, since a page allows full screen only after a touch. The answer is "none" if there is no button to touch.
    fun pipFullscreen(onResult: (String) -> Unit) {
        val view = webView ?: return onResult("no view")
        view.evaluateJavascript(PipScript.FS_BUTTON) { raw ->
            val s = raw?.trim('"') ?: ""
            val m = Regex("^(-?\\d+),(-?\\d+) ").find(s)
            val x = m?.groupValues?.get(1)?.toFloatOrNull()
            val y = m?.groupValues?.get(2)?.toFloatOrNull()
            if (x == null || y == null || x < 0 || y < 0 || x > view.width || y > view.height) {
                Trace.log("FS", "button ${s.take(80)} view=${view.width}x${view.height}")
                onResult("none")
            } else {
                Trace.log("FS", "tap $s view=${view.width}x${view.height}")
                touch(view, x, y)
                onResult("tap")
            }
        }
    }

    private fun touch(view: WebView, x: Float, y: Float) {
        val down = android.os.SystemClock.uptimeMillis()
        val d = android.view.MotionEvent.obtain(down, down, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        d.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        view.dispatchTouchEvent(d)
        d.recycle()
        view.postDelayed({
            val up = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, x, y, 0)
            up.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            view.dispatchTouchEvent(up)
            up.recycle()
        }, 60)
    }

    fun pipExit() {
        for (ms in longArrayOf(300, 1500, 4000)) probeAt("exit+${ms}ms", ms)
        syncAt("exit+450ms", 450, 1)
        syncAt("exit+1700ms", 1700, 2)
        syncAt("exit+3700ms", 3700, 2)
        webView?.evaluateJavascript(PipScript.EXIT) { Trace.log("PIP", "script exit=${it?.take(40)}") }
    }

    // The playing video's picture size, to give the small window its shape; 0 and 0 when there is none.
    fun videoShape(onResult: (Int, Int) -> Unit) {
        webView?.evaluateJavascript(PipScript.SHAPE) { raw ->
            val parts = raw?.trim('"')?.split('x')
            onResult(parts?.getOrNull(0)?.toIntOrNull() ?: 0, parts?.getOrNull(1)?.toIntOrNull() ?: 0)
        }
    }

    // Asks the page to leave full screen and clears the screen at once (DECISIONS.md 271); nothing happens without one.
    fun exitFullscreen() {
        val callback = customCallback ?: return
        customCallback = null
        try { callback.onCustomViewHidden() } catch (e: Exception) { /* the page is already gone */ }
        pageListener?.onFullscreenHide()
    }

    // Host of the main-frame address last requested or started; tells the page's own certificate error from another site's.
    private var mainFrameHost: String? = null

    // The blocking switches of each view's current page, set when its main request starts and read on the engine's request
    // thread, so the map is synchronised and holds its views weakly (DECISIONS.md 189).
    // After a reload tap the old page keeps running: its scripts go on asking for ads and trackers, and those requests queue
    // with the one for the new page, which then starts seconds late (trace 2.5.4: 1 to 22 s between the request and the start).
    // Until the new page's own request reaches the engine, the old page's requests are answered empty. The new page asks for its
    // styles and scripts only after that request, and the start callback comes later still (trace 2.5.7: its first 19 files
    // were answered empty and the page came up unstyled), so the hold ends at that request, not at the start.
    // Released at that request, on the start, on Stop, or after 20 s (DECISIONS.md 200, 204).
    private class Hold(val since: Long) {
        @Volatile var blocked = 0
    }

    // Whether each view was built for Darker pages on or off.
    private val madeDark = java.util.WeakHashMap<WebView, Boolean>()

    // True when a tab's view was built for the other Darker pages choice (DECISIONS.md 205).
    fun darkPagesStale(context: Context): Boolean {
        val want = Prefs.get(context, Prefs.DARK_PAGES, false)
        return tabList.any { tab -> tab.engineView?.let { madeDark[it] != want } == true }
    }

    // Ends the views built for the other choice and keeps each one's history in its tab; a new view is built when the tab
    // is selected and restores it.
    fun dropStaleViews(context: Context) {
        val want = Prefs.get(context, Prefs.DARK_PAGES, false)
        for (tab in tabList) {
            val view = tab.engineView ?: continue
            if (madeDark[view] == want) continue
            val state = Bundle()
            view.saveState(state)
            tab.savedState = state
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            tab.engineView = null
            if (webView === view) webView = null
        }
    }

    private val holdOld: MutableMap<WebView, Hold> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())

    private fun releaseHold(view: WebView, why: String) {
        val hold = holdOld.remove(view) ?: return
        Trace.log("ACTION", "hold released ($why) after ${SystemClock.uptimeMillis() - hold.since} ms, ${hold.blocked} requests answered empty")
    }

    private val pageRules: MutableMap<WebView, PageRules> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())

    // The ad and tracker switches of the page a main-frame address opens (DECISIONS.md 224). Set when the engine asks for the
    // address and again when it reports the navigation, so a redirect to another host (a link through the search page, then
    // the site's own address) is judged by the host it lands on. The request callback does not run for a redirect target.
    // YouTube video changes (DECISIONS.md 294; two Diagnostics switches, both off by default).
    // Fresh load per video: a change of the watch address inside a YouTube page (it has no page start of its own) is loaded again
    // as a page of its own, after the callback returns, once per video id. Sound on start: for YouTube pages only, the engine's
    // rule that media needs a tap to play is lifted (WebSettings.setMediaPlaybackRequiresUserGesture, default true) at page start.
    private var ytLastId: String? = null
    private var ytFreshId: String? = null
    private var ytOnPage = false

    private fun isYoutubeHost(host: String?) = host == "m.youtube.com" || host == "www.youtube.com" || host == "youtube.com"

    private fun ytVideoId(url: String?): String? {
        if (url == null) return null
        val u = android.net.Uri.parse(url)
        if (!isYoutubeHost(u.host?.lowercase()) || u.path != "/watch") return null
        return u.getQueryParameter("v")
    }

    private fun applyAutoplay(view: WebView, url: String?) {
        val yt = isYoutubeHost(try { android.net.Uri.parse(url).host?.lowercase() } catch (_: Exception) { null })
        view.settings.mediaPlaybackRequiresUserGesture = !(yt && Prefs.ytSound(view.context))
    }

    private fun noteYtVideo(view: WebView, url: String?, started: Boolean) {
        val id = ytVideoId(url)
        if (started) {
            ytOnPage = isYoutubeHost(try { android.net.Uri.parse(url).host?.lowercase() } catch (_: Exception) { null })
            ytLastId = id
            return
        }
        if (!ytOnPage || id == null || id == ytLastId) return
        ytLastId = id
        if (ytFreshId == id || !Prefs.ytFresh(view.context)) return
        ytFreshId = id
        Trace.log("YTFRESH", "load again ${Trace.safe(url)}")
        view.post { view.loadUrl(url!!) }
    }

    private fun applyPageRules(view: WebView, host: String) {
        val r = SiteRules.pageFor(view.context, host)
        pageRules[view] = r
        val c = view.context
        Trace.log("RULES", "$host ads=${SiteRules.effective(c, host, SiteRules.ADS)} level=${SiteRules.effective(c, host, SiteRules.ADS_LEVEL)} videoAds=${ElementHiding.mode(c, host)} ytHiding=${Prefs.get(c, Prefs.DIAG_YT_HIDING)} ytScriptOff=${Prefs.get(c, Prefs.DIAG_NO_VIDEO_ADS)} adChecks=${Prefs.getInt(c, Prefs.DIAG_YT_AD_CHECKS, Prefs.YT_AD_CHECKS_DEFAULT)} ytTimers=${Prefs.ytTimerMode(c)} timerA=${Prefs.ytTimerA(c)} timerB=${Prefs.ytTimerB(c)} ytFresh=${Prefs.ytFresh(c)} ytSound=${Prefs.ytSound(c)}")
    }

    // Data saver (DECISIONS.md 256): Block images is a view setting, so it is set here on the main thread at each page start, for the
    // host the page landed on. It applies to what the page asks for next; a change in Settings acts when a page loads.
    private fun applySaver(view: WebView, url: String?) {
        val host = url?.let { Uri.parse(it).host?.lowercase() }
        val on = host != null && SiteRules.effective(view.context, host, SiteRules.IMAGES) == SiteRules.ON
        if (view.settings.blockNetworkImage == on) return
        view.settings.blockNetworkImage = on
        Trace.log("SAVER", "images " + if (on) "blocked" else "allowed")
    }

    // The privacy report (DECISIONS.md 263) counts only what a normal tab stopped: a Shield or Stealth tab is left out. Called from
    // the engine's request thread, so a read of the tab list that fails counts as not countable.
    private fun countable(view: WebView): Boolean = try {
        peekViews[view] != true && tabList.none { it.engineView === view && it.shield }
    } catch (e: RuntimeException) {
        false
    }

    // What was stopped on the open page so far: ads and trackers.
    fun stoppedOnPage(): Pair<Int, Int> {
        val rules = webView?.let { pageRules[it] } ?: return 0 to 0
        return rules.adsStopped.get() to rules.trackersStopped.get()
    }

    // Site info (DECISIONS.md 259): read from the phone for the open page, nothing sent. Font files Block web fonts stopped so far.
    fun fontsStoppedOnPage(): Int = webView?.let { pageRules[it]?.fontsStopped?.get() } ?: 0

    // Cookies the engine would send for the open address (a Stealth tab asks its own session). Only the count is read, never a value.
    fun cookieCountOnPage(): Int {
        val url = webView?.url ?: return 0
        return try {
            val manager = if (activeTab?.stealth == true) ProfileStore.getInstance().getProfile(STEALTH_PROFILE)?.cookieManager else CookieManager.getInstance()
            manager?.getCookie(url)?.split(';')?.count { it.isNotBlank() } ?: 0
        } catch (e: Exception) {
            0
        }
    }

    // True while the open tab is a Shield tab.
    fun activeShield(): Boolean = activeTab?.shield == true

    fun activeStealth(): Boolean = activeTab?.stealth == true

    // Private mode (DECISIONS.md 134): while on, each site first opened remembers the cookie names it had then (host to
    // names). Deleting removes only the names added since; a site that had none also loses its saved site data.
    private var privateSites: LinkedHashMap<String, Set<String>>? = null
    private val privateSchemes = HashMap<String, String>()

    // Sites opened in this app run, Shield Mode on or off (DECISIONS.md 151): host to the cookie names it had at the first
    // page start, so the shield's quick clean can remove what the site added since. Memory only, no values, never written
    // to disk or sent; gone when the app closes.
    private val openedSites = LinkedHashMap<String, Set<String>>()

    // A main-frame navigation was requested and the engine has not reported its start yet.
    private var navPending = false

    // When the engine last reported a page start.
    private var startedAt = 0L

    val tabs: List<Tab> get() = tabList

    fun activeTab(): Tab? = activeTab

    fun activeIndex(): Int = tabList.indexOf(activeTab)

    // Builds the active tab's page view for a new browser screen: the first tab on a fresh start, or the one that was
    // active before the screen was rebuilt. The other tabs wake when selected.
    fun createView(context: Context, listener: PageListener, onEngineLost: () -> Unit): View {
        pageListener = listener
        appContext = context.applicationContext
        cleanStealthAtStart()
        engineLost = onEngineLost
        if (tabList.isEmpty()) tabList.add(Tab())
        return select(maxOf(activeIndex(), 0), context)
    }

    // Makes the tab at `index` the active one and returns its page view, built now if it has none.
    fun select(index: Int, context: Context): View {
        val tab = tabList[index.coerceIn(0, tabList.lastIndex)]
        val view = tab.engineView ?: makeView(context, pageListener!!, tab.stealth).also { made ->
            tab.engineView = made
            tab.savedState?.let { if (made.restoreState(it) == null) tab.restoreFailed = true }
            Trace.log("SLEEP", "wake restored=${tab.savedState != null && !tab.restoreFailed}")
            tab.savedState = null
        }
        WebBridge.stopSpeakingExcept(view)
        Listen.pauseUnless(tab)
        val now = System.currentTimeMillis()
        activeTab?.lastUsed = now
        tab.lastUsed = now
        activeTab = tab
        webView = view
        return view
    }

    // A new empty tab at the end; returns its index. Its page view is built when it is selected.
    // A tab moved to another place in the list (the tab strip's long press and drag); the open tab stays the open tab.
    fun moveTab(from: Int, to: Int) {
        if (from !in tabList.indices || to !in tabList.indices || from == to) return
        tabList.add(to, tabList.removeAt(from))
    }

    // Tabs put back on a fresh start (DECISIONS.md 185): they wake when selected, the open one when the screen is built.
    fun restoreTabs(tabs: List<Tab>, active: Int) {
        if (tabList.isNotEmpty() || tabs.isEmpty()) return
        tabList.addAll(tabs)
        activeTab = tabList[active.coerceIn(0, tabList.lastIndex)]
    }

    fun newTab(): Int {
        tabList.add(Tab())
        return tabList.lastIndex
    }

    // Removes the tab and ends its page view. When it was the active one there is no active tab until `select`.
    fun closeTab(index: Int) {
        if (index !in tabList.indices) return
        val tab = tabList.removeAt(index)
        Listen.tabClosed(tab)
        syncAutoCookies()
        tab.engineView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        tab.engineView = null
        if (activeTab === tab) {
            activeTab = null
            webView = null
        }
    }

    // A closed tab waiting out its Undo (DECISIONS.md 394): out of the list, its page view kept as it is.
    private var heldTab: Tab? = null

    // Takes the tab out of the list without ending its view: its video and sound are paused and the view is set aside.
    // `returnTab` puts it back; `dropTab` ends it.
    fun holdTab(index: Int) {
        if (index !in tabList.indices) return
        val tab = tabList.removeAt(index)
        heldTab = tab
        Listen.tabClosed(tab)
        tab.engineView?.let { view ->
            view.evaluateJavascript(PipScript.leave(true), null)
            view.onPause()
            (view.parent as? ViewGroup)?.removeView(view)
        }
        if (activeTab === tab) {
            activeTab = null
            webView = null
        }
        syncAutoCookies()
        Trace.log("ACTION", "tab held for undo")
    }

    fun returnTab(tab: Tab, index: Int) {
        if (heldTab !== tab) return
        heldTab = null
        tabList.add(index.coerceIn(0, tabList.size), tab)
        tab.engineView?.let {
            it.onResume()
            record(it)
        }
        syncAutoCookies()
        Trace.log("ACTION", "tab undo view=${tab.engineView != null}")
    }

    fun dropTab(tab: Tab) {
        if (heldTab === tab) heldTab = null
        tab.engineView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        tab.engineView = null
        syncAutoCookies()
    }

    // With no title of its own the engine gives the address, which is not a name.
    private fun visitName(url: String, title: String?): String {
        val words = title.orEmpty().trim()
        return if (words.isEmpty() || url.substringAfter("://").startsWith(words.substringAfter("://"))) "" else words
    }

    private fun tabOf(view: WebView): Tab? = tabList.firstOrNull { it.engineView === view }

    // A page-opened tab whose only load became a download has nothing to show (DECISIONS.md 161, 302): it is closed once the
    // callback has returned. One that has shown a page stays, and so does a page-made file's (its view still holds the data).
    private fun closeSpentTab(view: WebView, scheme: String, listener: PageListener) {
        val tab = tabOf(view) ?: return
        val opener = tab.openedFrom ?: return
        val shown = view.copyBackForwardList().currentItem?.url
        val spent = (scheme == "https" || scheme == "http") && (shown == null || shown == "about:blank")
        Trace.log("DOWNLOAD", "page-opened tab history=${view.copyBackForwardList().size} close=$spent")
        if (!spent) return
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (tab !in tabList || opener !in tabList) return@post
            // What a Shield tab noted for the download's site is cleaned with the opener's.
            opener.hosts.addAll(tab.hosts)
            listener.onDownloadTabSpent(tab, opener)
        }
    }

    // Keeps the tab's address and title as the page reports them, for the tab list and for a rebuilt screen.
    private fun record(view: WebView) {
        val tab = tabOf(view) ?: return
        view.url?.let { tab.url = it }
        tab.title = view.title
        syncAutoCookies()
    }

    // True when the tab was opened before, but its page view ended with an earlier screen: it must load its address again.
    // Tab sleep (DECISIONS.md 333): puts the tabs the plan names to sleep; returns how many.
    fun sleepTabs(context: Context, background: Boolean): Int {
        val plan = TabSleep.plan(context, tabList, activeTab, background, System.currentTimeMillis()) {
            Listen.ownedBy(it) || (it.engineView?.progress ?: 100) < 100
        }
        for (tab in plan) sleepTab(tab)
        return plan.size
    }

    // The view ends and its back list is kept in the tab; a new view is built when the tab is selected and restores it. A page
    // that has no history yet is woken by its address.
    private fun sleepTab(tab: Tab) {
        val view = tab.engineView ?: return
        val state = Bundle()
        val list = view.saveState(state)
        tab.savedState = if (list != null && list.size > 0) state else null
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
        tab.engineView = null
        tab.slept = true
        if (webView === view) webView = null
        Trace.log("SLEEP", "tab asleep history=${list?.size ?: 0}")
    }

    fun hasSavedState(index: Int): Boolean = tabList.getOrNull(index)?.savedState != null

    // The address to load when the engine could not restore the history of the tab just woken (once).
    fun takeRestoreFailure(): String? {
        val tab = activeTab ?: return null
        if (!tab.restoreFailed) return null
        tab.restoreFailed = false
        return tab.url
    }

    // A woken tab whose view shows no address after a while: the restore did not load it.
    fun blankAfterWake(): Boolean = webView?.let { it.url == null } == true

    // The type the phone's own table gives a file extension, or null. The media store reads the same table.
    fun typeOfExtension(ext: String): String? = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)

    fun sleeping(index: Int): Boolean = tabList.getOrNull(index)?.let { it.engineView == null && !it.blank && it.url != null } == true

    fun markedAsleep(index: Int): Boolean = tabList.getOrNull(index)?.slept == true && sleeping(index)

    // The app theme changed under the open page views: they read it again, so pages that follow the colour scheme can
    // change without being loaded again (DECISIONS.md 164).
    fun themeChanged() {
        for (tab in tabList) {
            tab.engineView?.let {
                it.setBackgroundColor(Ui.PAPER)
                it.dispatchConfigurationChanged(it.resources.configuration)
            }
        }
    }

    fun canGoForward(): Boolean = webView?.canGoForward() == true

    // The active page's load progress, 100 when it is not loading or there is none.
    fun activeProgress(): Int = webView?.progress ?: 100

    // Ad and tracker blocking for one request of one page view, on the engine's request thread.
    private fun interceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val host = request.url.host?.lowercase() ?: return null
        if (request.isForMainFrame) {
            applyPageRules(view, host)
            releaseHold(view, "main request")
            return null
        }
        holdOld[view]?.let { hold ->
            hold.blocked++
            return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
        }
        val rules = pageRules[view] ?: return null
        // A font file of a page with Block web fonts on is answered empty (DECISIONS.md 256).
        val isFont = Blocker.isFont(request.url.path)
        if (isFont) rules.fontsSeen.incrementAndGet()
        val font = rules.fonts && isFont
        val hit = if (font) {
            rules.fontsStopped.incrementAndGet()
            PrivacyReport.FONTS
        } else (Blocker.check(rules, host, request.url.toString()) ?: return null)
        if (!font && isYtAdCheck(rules, request)) {
            val mode = Prefs.getInt(view.context, Prefs.DIAG_YT_AD_CHECKS, Prefs.YT_AD_CHECKS_DEFAULT)
            if (mode != 0 && rules.ytAdLogged.incrementAndGet() <= 12) {
                Trace.log("YTADS", "mode=$mode ${if (mode == 1) "answered empty" else "let through"} ${Trace.safe(request.url.toString())}")
            }
            if (mode == 2) return null
            if (mode == 1) return readableEmpty(request)
        }
        if (countable(view)) PrivacyReport.stopped(hit, host)
        return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    private fun makeView(context: Context, listener: PageListener, stealth: Boolean = false, profile: String? = null, app: Boolean = false, darker: Boolean? = null, peek: Boolean? = null): WebView {
        // Darker pages (DECISIONS.md 205): the engine darkens a page only under a dark app theme, which it takes from the context
        // the view is built with, so the view is built under the dark theme whatever Ardour's own theme is. An app window passes
        // its own choice (DECISIONS.md 328).
        val dark = darker ?: Prefs.get(context, Prefs.DARK_PAGES, false)
        val view = SelectionWebView(if (dark) ContextThemeWrapper(context, R.style.Theme_Ardour_Dark) else context, app, listener)
        madeDark[view] = dark
        // Marked before anything is set on it: a peek gets no page bridge (DECISIONS.md 392).
        if (peek != null) peekViews[view] = peek
        baseText = baseTextOf(context)
        if (textScale.toInt() == 100 || textScale.toInt() == baseText) textScale = baseText.toFloat()
        view.settings.textZoom = textScale.toInt()
        // Profile first: no other call on the view before it (ROADMAP 2). Named Space profiles arrive in Phase 12.
        // The Stealth profile (DECISIONS.md 208) is only asked for when the engine supports profiles (checked when the tab became one).
        val profileName = profile ?: if (stealth) STEALTH_PROFILE else Profile.DEFAULT_PROFILE_NAME
        if (profileName != Profile.DEFAULT_PROFILE_NAME) ProfileStore.getInstance().getOrCreateProfile(profileName)
        WebViewCompat.setProfile(view, profileName)
        val darkening = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)
        if (darkening) WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, dark)
        Trace.log("ENGINE", "darker pages on=$dark darkening supported=$darkening")
        view.settings.apply {
            javaScriptEnabled = true
            // Off by default in WebView; most sites need it to run (DECISIONS.md 45).
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Layout like a full browser (Chromium's WebView layout guide, "Configuring WebView like a browser"): pages
            // without a mobile viewport get a 980 px layout shown fitted to the screen, pages with one keep it, and
            // text is auto-sized. With the engine defaults every page is laid out at the screen width, so pages
            // built for desktop were cut off (DECISIONS.md 64).
            useWideViewPort = true
            loadWithOverviewMode = true
            layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            // A tapped link or script that asks for a new window gets one, as a tab (DECISIONS.md 161).
            // An app window opens no windows: a tapped link that asks for one loads in the window or leaves the app (DECISIONS.md 297).
            setSupportMultipleWindows(!app)
        }
        applyHiding(view)
        defaultAgent = view.settings.userAgentString
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            defaultMetadata = WebSettingsCompat.getUserAgentMetadata(view.settings)
        }
        applyDesktop(view)
        // The fit scale follows the view's width (first layout, rotation); it applies to the next page loaded.
        view.addOnLayoutChangeListener { v, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (v is WebView && desktopFor(v) && right - left != oldRight - oldLeft) v.setInitialScale(desktopFitPercent(v))
        }
        view.setBackgroundColor(Ui.PAPER)
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (!live(view)) return
                Trace.progress(newProgress)
                listener.onProgress(newProgress)
            }

            // The page's small icon, kept for Pin to home (DECISIONS.md 267); a Shield or Stealth tab keeps none. The trace line
            // records its size only.
            override fun onReceivedTitle(view: WebView, title: String?) {
                val tab = tabOf(view) ?: return
                val url = view.url ?: return
                if (!tab.shield && !tab.stealth) listener.onVisitName(url, visitName(url, title))
            }

            override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
                val tab = tabOf(view) ?: return
                if (tab.shield) return
                val address = view.url ?: return
                val host = Uri.parse(address).host?.lowercase()
                // As a load starts the engine sends the old page's icon again, with the new address already in place (364).
                if (host != tab.startedHost) return
                // A page may send several sizes: the largest is kept.
                if (host != tab.iconHost || (icon?.width ?: 0) >= (tab.icon?.width ?: 0)) {
                    tab.icon = icon
                    tab.iconHost = host
                }
                if (live(view)) {
                    Trace.log("ICON", "${icon?.width}x${icon?.height}")
                    listener.onPageIcon(address)
                }
            }

            // An upload button: the system file picker opens (createIntent), and what it returns, which is untrusted, is cut down to
            // content addresses before the page gets it (DECISIONS.md 187).
            override fun onShowFileChooser(view: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: WebChromeClient.FileChooserParams): Boolean {
                if (!live(view)) return false
                val picker = try {
                    fileChooserParams.createIntent()
                } catch (e: Exception) {
                    return false
                }
                val many = fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
                if (many) picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                val started = listener.onChooseFile(picker) { code, data ->
                    // Several files come back as clip data, which the engine's own parser does not read (DECISIONS.md 365).
                    val clip = if (many && code == android.app.Activity.RESULT_OK) data?.clipData else null
                    val picked = if (clip != null) {
                        (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                    } else {
                        WebChromeClient.FileChooserParams.parseResult(code, data)?.toList().orEmpty()
                    }
                    val chosen = picked.filter { it.scheme == "content" }
                    Trace.log("UPLOAD", "chosen=${chosen.size} clip=${clip?.itemCount ?: 0}")
                    filePathCallback.onReceiveValue(chosen.takeIf { it.isNotEmpty() }?.toTypedArray())
                }
                Trace.log("UPLOAD", "chooser started=$started mode=${fileChooserParams.mode}")
                return started
            }

            // A new window asked for after a tap opens as a tab in front, next to the active one; one a script asks for
            // without a tap is refused (DECISIONS.md 161).
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                if (!live(view)) return false
                // A window without a tap follows the pop-up choice of the site: only Allow opens it (DECISIONS.md 189).
                if (!isUserGesture) {
                    val choice = SiteRules.effective(view.context, mainFrameHost, SiteRules.POPUPS)
                    if (choice != SiteRules.ALLOW) {
                        if (choice == SiteRules.ASK) listener.onPopupBlocked(mainFrameHost)
                        return false
                    }
                }
                if (tabList.size >= maxTabs) {
                    listener.onTabLimit()
                    return false
                }
                val tab = Tab()
                tab.blank = false
                tab.openedFrom = tabOf(view)
                // A window a Shield tab opens is a Shield tab too (DECISIONS.md 163).
                tab.shield = activeTab?.shield == true
                tab.stealth = activeTab?.stealth == true
                val fresh = makeView(view.context, listener, tab.stealth)
                tab.engineView = fresh
                tabList.add((tabList.indexOf(activeTab) + 1).coerceIn(0, tabList.size), tab)
                transport.webView = fresh
                resultMsg.sendToTarget()
                listener.onTabOpened(tabList.indexOf(tab))
                return true
            }

            // Camera, microphone and protected media (DECISIONS.md 189). The answer must name every resource asked for, so one
            // refused kind, or one this app does not offer (such as MIDI), refuses the whole request. grant and deny run on this thread.
            override fun onPermissionRequest(request: PermissionRequest) {
                val host = request.origin?.host?.lowercase()
                val kinds = LinkedHashMap<String, String>()
                for (resource in request.resources) {
                    when (resource) {
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> kinds[SiteRules.CAMERA] = resource
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> kinds[SiteRules.MICROPHONE] = resource
                        PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> kinds[SiteRules.MEDIA_ID] = resource
                    }
                }
                val refuse = { try { request.deny() } catch (e: Exception) { /* the page already ended the request */ } }
                if (host == null || kinds.isEmpty() || kinds.size != request.resources.size) {
                    refuse()
                    return
                }
                listener.onSiteAccess(host, kinds.keys.toList()) { allowed ->
                    if (allowed.size == kinds.size) {
                        try { request.grant(kinds.values.toTypedArray()) } catch (e: Exception) { /* the page already ended the request */ }
                    } else {
                        refuse()
                    }
                }
            }

            // Location (DECISIONS.md 189): the answer is not kept by the engine (retain false); the site's choice decides each time.
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val host = Uri.parse(origin).host?.lowercase()
                if (host == null) {
                    callback.invoke(origin, false, false)
                    return
                }
                listener.onSiteAccess(host, listOf(SiteRules.LOCATION)) { allowed ->
                    try { callback.invoke(origin, SiteRules.LOCATION in allowed, false) } catch (e: Exception) { /* the page already ended the request */ }
                }
            }

            // A page without a poster would get the engine's own big black play symbol; this blank one shows the video instead
            // (DECISIONS.md 271).
            override fun getDefaultVideoPoster(): Bitmap = blankPoster

            // Full-screen video (DECISIONS.md 271): only the open tab may show one; any other is sent back at once.
            override fun onShowCustomView(custom: View, callback: WebChromeClient.CustomViewCallback) {
                if (!live(view)) {
                    callback.onCustomViewHidden()
                    return
                }
                customCallback?.let { try { it.onCustomViewHidden() } catch (e: Exception) { /* already ended */ } }
                customCallback = callback
                Trace.log("VIDEO", "show")
                listener.onFullscreenShow(custom)
            }

            override fun onHideCustomView() {
                customCallback = null
                Trace.log("VIDEO", "hide")
                listener.onFullscreenHide()
            }

            override fun onCloseWindow(window: WebView) {
                val index = tabList.indexOfFirst { it.engineView === window }
                if (index >= 0) listener.onTabCloseRequest(index)
            }

            // Page script errors go to the trace only (addresses reduced); the engine's own handling is kept.
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Trace.log("CONSOLE", Trace.scrub(message.message()))
                return super.onConsoleMessage(message)
            }
        }
        // A file the page offers (DECISIONS.md 302): the cookie comes from this view's own profile, for that one address only.
        view.setDownloadListener { url, agent, disposition, mime, length ->
            if (!live(view)) return@setDownloadListener
            val address = url ?: return@setDownloadListener
            val cookie = cookieFor(profileName, address)
            val guess = try { URLUtil.guessFileName(address, disposition, mime) } catch (e: Exception) { null }
            val suggested = FileNames.fromHeader(disposition)?.let { FileNames.withExtension(it, guess) } ?: guess
            val offer = Downloads.Offer(address, agent, suggested, FileNames.typeFor(suggested, mime), length, cookie)
            Trace.log("DOWNLOAD", "offered scheme=${offer.scheme} host=${offer.host} mime=${mime ?: "-"} length=$length cookie=${cookie != null} disposition=${FileNames.shape(disposition)}")
            listener.onDownload(offer)
            closeSpentTab(view, offer.scheme, listener)
        }
        // A long press on a picture offers to save it (DECISIONS.md 321). Not in an app window: it saves nothing (302).
        if (!app) view.setOnLongClickListener { pictureHold(view, listener, profileName) }
        // Find in page results: active match is 0-based, total is the match count.
        view.setFindListener { active, total, _ -> if (live(view)) listener.onFind(active, total) }
        view.webViewClient = object : WebViewClient() {
            // Only web addresses load in the view; other schemes are dropped until Ardour handles them itself.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme
                val web = scheme == "http" || scheme == "https"
                // A tab in the background loads on its own; the screen hears only from the active one (DECISIONS.md 161).
                if (web && request.isForMainFrame) request.url.host?.lowercase()?.let { applyPageRules(view, it) }
                if (!live(view)) return !web
                val now = SystemClock.uptimeMillis()
                if (web && request.isForMainFrame) mainFrameHost = request.url.host?.lowercase()
                Trace.log("NAV", "main=${request.isForMainFrame} redirect=${request.isRedirect} gesture=${request.hasGesture()} ${request.method} ${Trace.safe(request.url.toString())}")
                if (web && request.isForMainFrame && request.hasGesture()) userNavAt = now
                // A tap, or a redirect within a few seconds of one (a link that goes through the site's own address
                // before it reaches the app), may open another app. Anything else never does.
                val tapped = request.isForMainFrame && (request.hasGesture() || (request.isRedirect && now - userNavAt < 8000L))
                // A Play Store page opens in the Play Store app when there is one.
                if (web && tapped && ExternalLinks.isStorePage(request.url) && listener.onExternal(request.url.toString())) return true
                // A tapped link to another site may belong to an installed app (DECISIONS.md 350). It gets the cleaned address.
                if (web && tapped && request.method == "GET") {
                    val from = view.url?.let { Uri.parse(it).host?.lowercase() }
                    val to = request.url.host?.lowercase()
                    if (from != null && to != null && Blocker.site(from) != Blocker.site(to)) {
                        val cleaned = if (Prefs.get(view.context, Prefs.CLEAN_LINKS, true)) LinkParams.clean(view.context, request.url.toString())?.url else null
                        val taken = listener.onWebLink(cleaned ?: request.url.toString())
                        Trace.log("LINK", "other site host=$to app=$taken")
                        if (taken) {
                            listener.onPage(view.url, view.canGoBack(), view.canGoForward())
                            listener.onLoading(false)
                            return true
                        }
                    }
                }
                // A tapped GET link with listed tracking parameters loads without them (DECISIONS.md 250). The cleaned load
                // is not a tap and carries none, so it is not cleaned again.
                if (web && request.isForMainFrame && !request.isRedirect && request.hasGesture() && request.method == "GET" &&
                    Prefs.get(view.context, Prefs.CLEAN_LINKS, true)) {
                    LinkParams.clean(view.context, request.url.toString())?.let { cleaned ->
                        Trace.log("LINK", "removed ${cleaned.removed} tracking parameters, host ${request.url.host}")
                        if (countable(view)) PrivacyReport.linkCleaned()
                        listener.onNavigate(cleaned.url)
                        navPending = true
                        // Posted, not nested: two native crashes (a trap in the engine) came from this load inside the callback.
                        view.post { view.loadUrl(cleaned.url) }
                        return true
                    }
                }
                // A tapped link: the app shows where it goes before the engine reports the page started.
                if (web && request.isForMainFrame && !request.isRedirect) listener.onNavigate(request.url.toString())
                if (!web && request.isForMainFrame) {
                    // Another app may take it (DECISIONS.md 73). The view never loads it, so the cancelled navigation must
                    // not leave its address or the loading bar behind.
                    if (tapped) listener.onExternal(request.url.toString())
                    listener.onPage(view.url, view.canGoBack(), view.canGoForward())
                    listener.onLoading(false)
                }
                if (web && request.isForMainFrame) navPending = true
                return !web
            }

            // Ad and tracker blocking (DECISIONS.md 189), on the engine's request thread. A main-frame request sets the page's
            // switches; a request for another site's host on the lists gets an empty refusal. The page itself is never stopped.
            // Trace only: a request the app took 30 ms or more to answer is written down, so a slow page can be told from the app.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val t = System.nanoTime()
                val r = interceptRequest(view, request)
                val ms = (System.nanoTime() - t) / 1_000_000
                if (ms >= 30) Trace.log("SLOW", "intercept ${ms}ms ${request.url.host}")
                return r
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                tabOf(view)?.startedHost = url?.let { Uri.parse(it).host?.lowercase() }
                applySaver(view, url)
                applyAutoplay(view, url)
                releaseHold(view, "started")
                if (live(view)) { watchId = null; timingSeen = 0L }
                WebBridge.stopSpeaking(view)
                if (live(view)) Listen.stop()
                // Only web pages count as loading; an address handed to another app must not leave the bar running.
                val scheme = url?.substringBefore(':', "")
                if (!live(view)) {
                    if (scheme == "http" || scheme == "https") {
                        noteOpenedSite(url)
                        noteShieldPage(view, url)
                        tabOf(view)?.url = url
                    }
                    return
                }
                Trace.log("STARTED", "${Trace.safe(url)} back=${view.canGoBack()}")
                noteYtVideo(view, url, true)
                navPending = false
                startedAt = SystemClock.uptimeMillis()
                httpErrorsLogged = 0
                resourcesLogged = 0
                if (scheme == "http" || scheme == "https") mainFrameHost = Uri.parse(url).host?.lowercase()
                if (scheme == "http" || scheme == "https") {
                    noteOpenedSite(url)
                    noteShieldPage(view, url)
                }
                if (scheme != null && scheme != "http" && scheme != "https" && scheme != "about") return
                listener.onLoading(true)
                listener.onPage(url, view.canGoBack(), view.canGoForward())
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                tabOf(view)?.startedHost = url?.let { Uri.parse(it).host?.lowercase() }
                if (!live(view)) return
                Trace.log("COMMIT", Trace.safe(url))
                // A page with another address than the last one fades in; a reload of the same page does not.
                val fresh = url != lastCommitUrl
                lastCommitUrl = url
                if (fresh) fadeIn(view)
                listener.onCommitVisible()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                record(view)
                PrivacyReport.flush(view.context)
                tabOf(view)?.let {
                    if (it.forgetBack) {
                        it.forgetBack = false
                        view.clearHistory()
                    }
                }
                if (!live(view)) return
                Trace.log("FINISHED", "${Trace.safe(url)} progress=${view.progress} bypassCache=$bypassCache")
                pageRules[view]?.let { if (it.adsStopped.get() + it.trackersStopped.get() > 0) Trace.log("BLOCK", "ads=${it.adsStopped.get()} trackers=${it.trackersStopped.get()}") }
                // Font requests the engine reported, and how many were stopped (DECISIONS.md 260).
                pageRules[view]?.let { if (it.fontsSeen.get() > 0) Trace.log("SAVER", "fonts switch=${if (it.fonts) "on" else "off"} seen=${it.fontsSeen.get()} stopped=${it.fontsStopped.get()}") }
                // A tap or a Desktop switch makes the engine end the replaced page (progress under 100), before or just after the new page starts: not the new load, so the bar and the no-cache mode stay (DECISIONS.md 97).
                if ((bypassCache || navPending || SystemClock.uptimeMillis() - startedAt < 400L) && view.progress < 100) return
                if (bypassCache) {
                    bypassCache = false
                    view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                }
                if (forceZoomOn) view.evaluateJavascript(FORCE_ZOOM_JS, null)
                listener.onLoading(false)
                listener.onPage(url, view.canGoBack(), view.canGoForward())
            }

            // Main-frame failures only; the screen shows its own page instead of the engine's (DECISIONS.md 46).
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                Trace.log("ERROR", "main=${request.isForMainFrame} code=${error.errorCode} ${error.description} ${Trace.safe(request.url.toString())}")
                if (!request.isForMainFrame || !live(view)) return
                val text = error.description?.toString().orEmpty()
                val kind = when {
                    "CLEARTEXT" in text -> PageError.NOT_SECURE
                    "NAME_NOT_RESOLVED" in text -> PageError.NOT_FOUND
                    "INTERNET_DISCONNECTED" in text -> PageError.OFFLINE
                    error.errorCode in OFFLINE_CODES -> PageError.UNREACHABLE
                    // A handshake failure is a certificate problem only when the engine names one; else it is the engine's own "not available" (DECISIONS.md 188).
                    error.errorCode == ERROR_FAILED_SSL_HANDSHAKE -> if ("ERR_CERT" in text) PageError.SECURITY else PageError.UNAVAILABLE
                    else -> PageError.OTHER
                }
                lastErrorDetail = text.removePrefix("net::")
                listener.onError(request.url.toString(), kind)
            }

            // Certificate problems are never bypassed: the load is cancelled. Only the page itself gets the error page;
            // a frame or file of another site (an ad, say) is refused silently and the page stays (DECISIONS.md 96).
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                val host = Uri.parse(error.url).host?.lowercase()
                val pageHosts = listOf(mainFrameHost, Uri.parse(view.url ?: "").host?.lowercase(), Uri.parse(view.originalUrl ?: "").host?.lowercase())
                val main = host == null || host in pageHosts
                Trace.log("SSLERR", "main=$main primary=${error.primaryError} ${Trace.safe(error.url)}")
                handler.cancel()
                lastErrorDetail = "Certificate error: " + when (error.primaryError) {
                    SslError.SSL_UNTRUSTED -> "issuer not trusted"
                    SslError.SSL_IDMISMATCH -> "name does not match"
                    SslError.SSL_EXPIRED -> "expired"
                    SslError.SSL_NOTYETVALID -> "not yet valid"
                    SslError.SSL_DATE_INVALID -> "date invalid"
                    else -> "invalid"
                }
                if (main && live(view)) listener.onError(error.url, PageError.SECURITY)
            }

            // Trace only: the resources a page asks for, up to 80 per page; the last ones before a stall show what it waits on.
            override fun onLoadResource(view: WebView, url: String?) {
                if (resourcesLogged < 80) {
                    resourcesLogged++
                    Trace.log("RES", Trace.safe(url))
                }
            }

            // Reported for every resource that fails with an HTTP status of 400 or more; the trace keeps a few per page.
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame || httpErrorsLogged < 30) {
                    if (!request.isForMainFrame) httpErrorsLogged++
                    Trace.log("HTTPERR", "main=${request.isForMainFrame} status=${errorResponse.statusCode} ${Trace.safe(request.url.toString())}")
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                Trace.log("HISTORY", "${Trace.safe(url)} reload=$isReload back=${view.canGoBack()} forward=${view.canGoForward()}")
                record(view)
                val visitor = tabOf(view)
                if (!isReload && url != null && visitor != null && !visitor.shield && !visitor.stealth) {
                    listener.onVisit(url, visitor.key)
                    // A page that changes its address without loading reports no new title of its own.
                    view.postDelayed({
                        if (tabOf(view) != null && view.url == url) listener.onVisitName(url, visitName(url, view.title))
                    }, 1500L)
                }
                if (!live(view)) return
                probeNav(url)
                watchNav(view, url)
                listener.onPage(url, view.canGoBack(), view.canGoForward())
                noteYtVideo(view, url, false)
            }

            // Renderer ended: drop the view and let the app build a new one; returning false would end the app.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Trace.log("RENDERER", "ended, crashed=${detail.didCrash()}")
                val tab = tabOf(view)
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                tab?.engineView = null
                heldTab?.takeIf { it.engineView === view }?.let { it.engineView = null }
                if (view in appViews) {
                    appViews.remove(view)
                    appLost.remove(view)?.invoke()
                    return true
                }
                if (webView === view) {
                    // The active tab starts empty again, so a page that ends the renderer is not loaded in a loop.
                    webView = null
                    tab?.let {
                        it.blank = true
                        it.home = false
                        it.url = null
                    }
                    engineLost()
                }
                return true
            }
        }
        return view
    }

    // Peek (DECISIONS.md 392): the held link in a view of its own, in the open tab's kind of session. It is in no tab list, so
    // nothing reaches History, and it has its own clients, so nothing it does touches the open tab's load state. It saves no
    // file, asks for no permission, opens no window and no other app.
    fun createPeek(context: Context, address: String, events: PeekListener): View {
        val tab = activeTab
        val stealth = tab?.stealth == true
        val view = makeView(context, pageListener!!, stealth, null, true, null, tab?.shield == true || stealth)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, Prefs.get(context, Prefs.THIRD_PARTY, false))
        view.setDownloadListener { _, _, _, _, _ -> events.onFileOffered() }
        view.webChromeClient = peekChrome(events)
        view.webViewClient = peekClient(tab, events)
        Trace.log("PEEK", "open shield=${tab?.shield == true} stealth=$stealth ${Trace.safe(address)}")
        Uri.parse(address).host?.lowercase()?.let { applyPageRules(view, it) }
        peekNote(view, tab, address)
        startLoad(view, address)
        return view
    }

    // A Shield tab counts the peeked site as its own, so leaving Shield Mode removes what the peek added (DECISIONS.md 134).
    private fun peekNote(view: WebView, tab: Tab?, url: String?) {
        if (tab?.stealth == true || url == null) return
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        noteOpenedSite(url)
        if (tab?.shield == true) noteShieldHost(tab, url)
        peekSeen.getOrPut(view) { LinkedHashSet() }.add(url)
    }

    private fun peekClient(tab: Tab?, events: PeekListener) = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme
            if (scheme != "http" && scheme != "https") return true
            if (!request.isForMainFrame) return false
            request.url.host?.lowercase()?.let { applyPageRules(view, it) }
            if (!request.isRedirect && request.hasGesture() && request.method == "GET" && Prefs.get(view.context, Prefs.CLEAN_LINKS, true)) {
                LinkParams.clean(view.context, request.url.toString())?.let { cleaned ->
                    view.post { startLoad(view, cleaned.url) }
                    return true
                }
            }
            return false
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = interceptRequest(view, request)

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            applySaver(view, url)
            applyAutoplay(view, url)
            peekNote(view, tab, url)
            events.onAddress(url, null)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            PrivacyReport.flush(view.context)
            events.onAddress(url, view.title)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            Trace.log("PEEK", "error code=${error.errorCode} ${error.description}")
            events.onFailed("This page didn't load.")
        }

        // Never bypassed here; "Open" shows the full error page.
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            val host = Uri.parse(error.url).host?.lowercase()
            if (host == null || host == pageRules[view]?.host) events.onFailed("The site's certificate could not be trusted, so it was not loaded.")
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Trace.log("PEEK", "renderer ended, crashed=${detail.didCrash()}")
            events.onGone()
            return true
        }
    }

    // Permissions, full screen and page dialogs are refused: a peek only shows.
    private fun peekChrome(events: PeekListener) = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = events.onProgress(newProgress)

        override fun onReceivedTitle(view: WebView, title: String?) = events.onAddress(view.url, title)

        override fun onPermissionRequest(request: PermissionRequest) {
            try { request.deny() } catch (e: Exception) { /* the page already ended the request */ }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)

        override fun onShowCustomView(custom: View, callback: WebChromeClient.CustomViewCallback) = callback.onCustomViewHidden()

        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            result.cancel()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            result.cancel()
            return true
        }

        override fun onJsPrompt(view: WebView, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean {
            result.cancel()
            return true
        }

        // A link followed inside the card is not held back by the page asking whether to leave.
        override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            result.confirm()
            return true
        }

        override fun getDefaultVideoPoster(): Bitmap = blankPoster
    }

    fun peekAddress(view: View): String? = (view as? WebView)?.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    // The view ends. A site set to delete its cookies on leaving loses them as it would after a tab left it (DECISIONS.md 264).
    fun closePeek(view: View) {
        val v = view as? WebView ?: return
        val context = v.context.applicationContext
        for (url in peekSeen.remove(v).orEmpty()) {
            val host = Uri.parse(url).host?.lowercase() ?: continue
            if (SiteRules.effective(context, host, SiteRules.AUTO_COOKIES) != SiteRules.ON) continue
            autoSeen.getOrPut(SiteRules.key(host)) { LinkedHashSet() }.add(url)
        }
        desktopScripts.remove(v)
        hidingScripts.remove(v)
        (v.parent as? ViewGroup)?.removeView(v)
        v.stopLoading()
        v.destroy()
        peekViews.remove(v)
        syncAutoCookies()
        Trace.log("PEEK", "closed")
    }

    // App windows (DECISIONS.md 297). The view is built for an AppActivity: not in the tab list, nothing recorded by the app, in the
    // profile `profile` when given (a separate cookie jar), else in the browser's own. `home` is the app's address; `lost` runs when
    // the renderer ends. The other app calls take the view this returns.
    fun createAppView(context: Context, listener: PageListener, home: String, profile: String?, darker: Boolean? = null, desktop: Boolean = false, lost: () -> Unit): View {
        appContext = context.applicationContext
        val view = makeView(context, listener, false, profile, true, darker)
        appViews.add(view)
        appDesktop[view] = desktop
        applyDesktop(view)
        appLost[view] = lost
        Trace.log("APP", "view built profile=${profile ?: "browser"}")
        return view
    }

    fun appLoad(view: View, address: String) {
        (view as? WebView)?.let { startLoad(it, if (desktopFor(it)) desktopAddress(address) else address) }
    }

    // The app window's Desktop switch (DECISIONS.md 338): the open page is loaded again for the other kind of device, the same
    // way as the browser's switch.
    fun appSetDesktop(view: View, on: Boolean) {
        val v = view as? WebView ?: return
        appDesktop[v] = on
        v.stopLoading()
        applyDesktop(v)
        val address = v.url?.let { fetchAgain(it, if (on) desktopAddress(it) else it) }
        v.setInitialScale(if (on) desktopFitPercent(v) else 0)
        v.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        bypassCache = true
        Trace.log("APP", "desktop=$on load")
        if (address != null) startLoad(v, address) else v.reload()
    }

    // The back list of an app view about to be built again (DECISIONS.md 327).
    fun appSave(view: View): Bundle = Bundle().also { (view as? WebView)?.saveState(it) }

    // Puts that list into a view that has loaded nothing yet; false when the engine could not, so the caller loads the address.
    fun appRestore(view: View, state: Bundle): Boolean = (view as? WebView)?.restoreState(state) != null

    // DECISIONS.md 312: the built-in test page of Diagnostics, from text, no request.
    fun appLoadHtml(view: View, html: String) {
        (view as? WebView)?.loadDataWithBaseURL(SafeAreaTest.BASE, html, "text/html", "UTF-8", null)
    }

    // True when the page went back one step. False at the app's opening page, so that Back closes the app there and never
    // goes to what was seen before it (DECISIONS.md 344): the first page of the list, or the pinned address opened again.
    fun appBack(view: View, home: String): Boolean {
        val v = view as? WebView ?: return false
        if (!v.canGoBack()) return false
        fun plain(address: String?) = address?.removeSuffix("#")?.removeSuffix("/")
        val at = plain(v.url)
        if (at == plain(home) || at == plain(v.copyBackForwardList().takeIf { it.size > 0 }?.getItemAtIndex(0)?.url)) return false
        Trace.log("APP", "back")
        v.goBack()
        return true
    }

    fun appReload(view: View) {
        Trace.log("APP", "reload")
        (view as? WebView)?.reload()
    }

    fun appPause(view: View) {
        (view as? WebView)?.onPause()
    }

    fun appResume(view: View) {
        (view as? WebView)?.onResume()
    }

    fun appDestroy(view: View) {
        val v = view as? WebView ?: return
        appViews.remove(v)
        appLost.remove(v)
        appDesktop.remove(v)
        desktopScripts.remove(v)
        (v.parent as? ViewGroup)?.removeView(v)
        v.destroy()
    }

    // The page in an app window was asked to leave full screen (Back).
    fun appExitFullscreen() {
        val callback = customCallback ?: return
        customCallback = null
        try { callback.onCustomViewHidden() } catch (e: Exception) { /* the page is already gone */ }
    }

    // One read of the page's theme colour for the bars of an app window (DECISIONS.md 297): the first `theme-color` tag that fits
    // the colour scheme, resolved by the engine to one colour; nothing else of the page is read. Main thread; the callback comes on
    // it. Null when the page has none, or one that is not a plain opaque colour.
    private val THEME_COLOR_JS = """(function(){try{var m=document.querySelectorAll('meta[name="theme-color"]');var p=null;
for(var i=0;i<m.length;i++){var q=m[i].getAttribute('media');if(!q){if(!p)p=m[i];continue;}
try{if(window.matchMedia(q).matches){p=m[i];break;}}catch(e){}}
if(!p)return '';var c=p.getAttribute('content');if(!c)return '';
var x=document.createElement('canvas').getContext('2d');x.fillStyle='#010203';x.fillStyle=c;var a=x.fillStyle;
x.fillStyle='#040506';x.fillStyle=c;return a===x.fillStyle?a:'';}catch(e){return '';}})()"""

    fun appThemeColor(view: View, done: (Int?) -> Unit) {
        val v = view as? WebView
        if (v == null) {
            done(null)
            return
        }
        try {
            v.evaluateJavascript(THEME_COLOR_JS) { raw -> done(parseCssColor(raw)) }
        } catch (_: Exception) {
            done(null)
        }
    }

    // The canvas answers an opaque colour as #rrggbb and one with see-through as rgba(...): only the first is used.
    private fun parseCssColor(raw: String?): Int? {
        val text = raw?.trim()?.removeSurrounding("\"")?.trim() ?: return null
        if (text.length != 7 || !text.startsWith("#")) return null
        return try {
            android.graphics.Color.parseColor(text)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    // An app that shares the browser's cookies keeps its site's data from the automatic deletions (DECISIONS.md 299).
    private fun appProtected(host: String): Boolean {
        val context = webView?.context ?: autoContext ?: return false
        return WebApps.protects(context, host)
    }

    // The own-cookies choice (DECISIONS.md 299): the page's cookies, name and value, copied once from the browser's jar into the
    // profile `profile`. The engine gives no expiry, path or flags, so each is set for the page's host, path "/", secure on https,
    // for 30 days. Only the count is traced. Returns how many were copied.
    fun copyCookiesToProfile(url: String, profile: String): Int {
        val uri = Uri.parse(url)
        val host = uri.host ?: return 0
        return try {
            val target = ProfileStore.getInstance().getOrCreateProfile(profile).cookieManager
            val root = "${uri.scheme}://$host/"
            val pairs = CookieManager.getInstance().getCookie(url)?.split(';')?.map { it.trim() }?.filter { it.contains('=') && !it.startsWith("=") }.orEmpty()
            for (pair in pairs) target.setCookie(root, pair + "; Path=/; Max-Age=2592000" + if (uri.scheme == "https") "; Secure" else "")
            target.flush()
            Trace.log("APP", "cookies copied ${pairs.size}")
            pairs.size
        } catch (e: Exception) {
            Trace.log("APP", "cookie copy failed ${e.javaClass.simpleName}")
            0
        }
    }

    // False when the profile is in use or the engine refuses; the caller tries again at the next start.
    fun deleteAppProfile(name: String): Boolean = try {
        ProfileStore.getInstance().deleteProfile(name)
        true
    } catch (e: Exception) {
        false
    }

    // The reduced agent Chrome itself sends (DECISIONS.md 214): the phone's model and firmware build become "Android 10; K",
    // the WebView markers (`wv`, `Version/4.0`) go, and the engine version keeps only its major number.
    private fun reducedAgent(full: String): String =
        full.replace(Regex("\\(Linux; Android[^)]*\\)"), "(Linux; Android 10; K)")
            .replace(" Version/4.0", "")
            .replace(Regex("Chrome/(\\d+)\\.[\\d.]+"), "Chrome/\$1.0.0.0")

    // The matching client hints: no model, and no "Android WebView" brand. The brand list keeps Chromium and the filler brand.
    private fun reducedMetadata(o: UserAgentMetadata): UserAgentMetadata =
        UserAgentMetadata.Builder(o)
            .setBrandVersionList(o.brandVersionList.filter { it.brand != "Android WebView" })
            .setModel("")
            .build()

    // The reduced or full identity that was last applied; a change in Settings is applied to every open tab (DECISIONS.md 214).
    private var identityReduced: Boolean? = null
    private var languagesTrimmed: Boolean? = null
    private val languageScripts = java.util.WeakHashMap<WebView, ScriptHandler>()
    private val signalScripts = java.util.WeakHashMap<WebView, ScriptHandler>()
    private var signalOn: Boolean? = null

    private val bridgeListening = java.util.WeakHashMap<WebView, Boolean>()
    private val bridgeScripts = java.util.WeakHashMap<WebView, ScriptHandler>()

    // A page-made file offered for saving (DECISIONS.md 303): the page bridge's script holds it at the offer and sends it in pieces
    // after Save. They run in the open tab's page; without the bridge script they do nothing and the notice says so.
    // The cookie this view's own profile holds for one address, or null (DECISIONS.md 302).
    private fun cookieFor(profileName: String, address: String): String? = try {
        val manager = if (profileName == Profile.DEFAULT_PROFILE_NAME) CookieManager.getInstance() else ProfileStore.getInstance().getProfile(profileName)?.cookieManager
        manager?.getCookie(address)
    } catch (e: Exception) {
        null
    }

    // For a retry from the Downloads screen (DECISIONS.md 323): the phone's own user agent and the cookie the main profile holds for the address.
    fun retryAccess(context: Context, address: String): Pair<String?, String?> {
        val agent = try { WebSettings.getDefaultUserAgent(context) } catch (e: Exception) { null }
        val cookie = try { CookieManager.getInstance().getCookie(address) } catch (e: Exception) { null }
        return Pair(agent, cookie)
    }

    // A long press on a link or a picture (DECISIONS.md 321, 374). The hit test says what was held; for a link the engine is
    // asked for its words and, for a picture inside one, both addresses (requestFocusNodeHref: the keys url, title and src,
    // answered later on the main thread). False leaves every other long press to the engine.
    private fun pictureHold(view: WebView, listener: PageListener, profileName: String): Boolean {
        if (!live(view)) return false
        val hit = try { view.hitTestResult } catch (e: Exception) { return false }
        if (hit.type == WebView.HitTestResult.IMAGE_TYPE) return holdPicture(view, listener, profileName, null, "", hit.extra)
        val textLink = hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE
        if (!textLink && hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return false
        val held = if (textLink) webAddress(hit.extra) ?: return false else null
        var done = false
        fun answer(data: Bundle?) {
            if (done || !live(view)) return
            done = true
            // The url key holds the link as written on the page, so a relative one is completed from the page's address.
            val link = held ?: webAddress(absolute(view.url, data?.getString("url")))
            val words = data?.getString("title").orEmpty().trim().replace(Regex("\\s+"), " ").take(200)
            val src = if (textLink) null else data?.getString("src") ?: hit.extra
            Trace.log("LINK", "held host=${link?.let { Uri.parse(it).host }} answered=${data != null} words=${words.isNotEmpty()} picture=${!textLink}")
            if (textLink) listener.onHold(Held(link, words, null, saveLink(view, listener, profileName, link)))
            else holdPicture(view, listener, profileName, link, words, src)
        }
        val reply = Handler(Looper.getMainLooper()) { msg ->
            answer(msg.data)
            true
        }
        view.requestFocusNodeHref(reply.obtainMessage())
        // Without an answer the sheet still comes, with what the hit test gave.
        reply.postDelayed({ answer(null) }, 500L)
        return true
    }

    private fun webAddress(address: String?): String? = address?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    private fun absolute(page: String?, address: String?): String? =
        if (address.isNullOrBlank()) null else try { java.net.URL(java.net.URL(page), address).toString() } catch (e: java.net.MalformedURLException) { address }

    private fun saveLink(view: WebView, listener: PageListener, profileName: String, link: String?): (() -> Unit)? =
        link?.let { target -> { offerFor(view, profileName, target, false) { offer -> listener.onDownload(offer) } } }

    // A picture gets the sheet when it has a web address or sits in a link (DECISIONS.md 375). A page-made or inline one with no
    // link goes straight to the save card, because a page may drop its address moments later.
    private fun holdPicture(view: WebView, listener: PageListener, profileName: String, link: String?, words: String, address: String?): Boolean {
        val save = saveLink(view, listener, profileName, link)
        if (address.isNullOrBlank()) {
            Trace.log("PICTURE", "no address")
            if (link != null) listener.onHold(Held(link, words, null, save))
            return link != null
        }
        offerFor(view, profileName, address, true) { offer ->
            if (link == null && offer.scheme != "https" && offer.scheme != "http") listener.onDownload(offer)
            else listener.onHold(Held(link, words, offer, save))
        }
        return true
    }

    // An address as a download offer. With Save files on, the server is first asked for its type and size (DECISIONS.md 322), so
    // the card shows a real name; with it off nothing is asked.
    private fun offerFor(view: WebView, profileName: String, address: String, image: Boolean, then: (Downloads.Offer) -> Unit) {
        val agent = view.settings.userAgentString
        val offer = if (address.startsWith("data:")) inlinePicture(address, agent) else {
            val guess = try { URLUtil.guessFileName(address, null, null) } catch (e: Exception) { null }
            Downloads.Offer(address, agent, guess, null, -1L, cookieFor(profileName, address), image)
        }
        Trace.log("PICTURE", "offered scheme=${offer.scheme} host=${offer.host} image=$image")
        if (!Prefs.get(view.context, Prefs.DOWNLOADS, true)) then(offer)
        else Downloads.probe(offer) { if (live(view)) then(it) }
    }

    // An inline picture's address is its own content, so a name guessed from it is noise: the name comes from the type, and the
    // size from the length of the content (DECISIONS.md 375).
    private fun inlinePicture(address: String, agent: String?): Downloads.Offer {
        val meta = address.substring(5).substringBefore(',')
        val type = meta.substringBefore(';').lowercase()
        val ending = when (type) {
            "image/jpeg" -> "jpg"
            "image/svg+xml" -> "svg"
            "image/x-icon", "image/vnd.microsoft.icon" -> "ico"
            "image/png", "image/gif", "image/webp", "image/avif", "image/bmp" -> type.substringAfter('/')
            else -> "bin"
        }
        val content = (address.length - address.indexOf(',') - 1).toLong()
        val length = if (meta.endsWith(";base64")) content * 3 / 4 else content
        return Downloads.Offer(address, agent, "picture.$ending", type.ifEmpty { null }, length, null, true)
    }

    fun blobHold(url: String) {
        webView?.evaluateJavascript(WebBridge.saveCall("h", "", url), null)
    }

    // The name the page gave (`a.download`) and the type of its blob, read from what the script noted; the card shows them.
    fun blobInfo(offer: Downloads.Offer, done: (Downloads.Offer) -> Unit) {
        val view = webView
        if (view == null) {
            done(offer)
            return
        }
        view.evaluateJavascript(WebBridge.saveCall("i", "", offer.url)) { raw ->
            var name: String? = null
            var type: String? = null
            try {
                val o = JSONObject(raw ?: "")
                name = o.optString("n").ifBlank { null }
                type = o.optString("y").ifBlank { null }
            } catch (e: JSONException) {
                // Nothing noted: the engine's own guess stays.
            }
            val guess = if (name != null) name else try { URLUtil.guessFileName(offer.url, null, type) } catch (e: Exception) { null }
            Trace.log("DOWNLOAD", "blob info name=${name != null} type=${type ?: "-"}")
            done(offer.named(guess, type))
        }
    }

    fun blobSend(token: String, url: String) {
        webView?.evaluateJavascript(WebBridge.saveCall("s", token, url), null)
    }

    // Web Share and speech reading for pages (DECISIONS.md 216): one message listener and the script that makes the two APIs.
    // The logic is in WebBridge; the engine calls are here.
    private fun applyBridge(view: WebView) {
        if (view in peekViews) return
        val context = view.context
        WebBridge.markApplied(context)
        val share = Prefs.get(context, Prefs.WEB_SHARE, true)
        val speech = Prefs.get(context, Prefs.WEB_SPEECH, true)
        val install = Prefs.get(context, Prefs.INSTALL_PROMPT, false)
        val save = Prefs.get(context, Prefs.DOWNLOADS, true)
        bridgeScripts.remove(view)?.remove()
        if (!share && !speech && !install && !save) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        try {
            if (bridgeListening.put(view, true) == null) {
                // "*" is the only rule that reaches every https site; each message is checked in WebBridge.
                WebViewCompat.addWebMessageListener(view, WebBridge.name, setOf("*")) { v, message, origin, _, reply ->
                    WebBridge.handle(v.context, message.data, origin, v) { text ->
                        try {
                            reply.postMessage(text)
                        } catch (_: IllegalStateException) {
                            // The frame is gone.
                        }
                    }
                }
            }
            bridgeScripts[view] = WebViewCompat.addDocumentStartJavaScript(view, WebBridge.script(share, speech, install, save), setOf("*"))
        } catch (_: IllegalArgumentException) {
            // A rule or name was refused; pages keep working without these two features.
            bridgeListening.remove(view)
            Trace.log("ENGINE", "web bridge refused")
        }
    }

    // The language list a page reads (DECISIONS.md 215): `navigator.languages` holds only the page's main language. A script
    // can change what the page's own script reads, not the Accept-Language header the engine sends. Best effort; off by default.
    private const val TRIM_LANGUAGES_JS = "(function(){try{var l=navigator.language;if(!l)return;var a=Object.freeze([l]);" +
        "Object.defineProperty(Navigator.prototype,'languages',{get:function(){return a;},configurable:true,enumerable:true});}catch(e){return;}})();"

    private fun applyLanguages(view: WebView) {
        val on = Prefs.get(view.context, Prefs.TRIM_LANGUAGES)
        languagesTrimmed = on
        languageScripts.remove(view)?.remove()
        if (!on || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            languageScripts[view] = WebViewCompat.addDocumentStartJavaScript(view, TRIM_LANGUAGES_JS, setOf("*"))
        } catch (_: IllegalArgumentException) {
            // The origin rule was refused; pages keep their full list.
            Trace.log("ENGINE", "language script refused")
        }
    }

    // Do Not Track and Global Privacy Control (DECISIONS.md 246): the flags a page's own script reads. The header goes only with
    // loads Ardour starts (`signalHeaders`); a link tapped inside a page carries none. Sites may ignore both. Off by default.
    private const val SIGNAL_JS = "(function(){try{var d=Object.defineProperty;" +
        "d(Navigator.prototype,'globalPrivacyControl',{get:function(){return true;},configurable:true,enumerable:true});" +
        "d(Navigator.prototype,'doNotTrack',{get:function(){return '1';},configurable:true,enumerable:true});}catch(e){return;}})();"

    private fun applyPrivacySignal(view: WebView) {
        val on = Prefs.get(view.context, Prefs.PRIVACY_SIGNAL)
        signalOn = on
        signalScripts.remove(view)?.remove()
        if (!on || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            signalScripts[view] = WebViewCompat.addDocumentStartJavaScript(view, SIGNAL_JS, setOf("*"))
        } catch (_: IllegalArgumentException) {
            // The origin rule was refused; pages read no flag.
            Trace.log("ENGINE", "privacy signal script refused")
        }
    }

    private fun signalHeaders(view: WebView): Map<String, String> =
        if (Prefs.get(view.context, Prefs.PRIVACY_SIGNAL)) mutableMapOf("Sec-GPC" to "1", "DNT" to "1") else emptyMap()

    private fun startLoad(view: WebView, address: String) {
        val headers = signalHeaders(view)
        Trace.log("ACTION", "start load signal-headers=${headers.isNotEmpty()}")
        if (headers.isEmpty()) view.loadUrl(address) else view.loadUrl(address, headers)
    }

    // A change of either switch in Settings is applied to every open tab when the browser comes back to the screen.
    fun refreshIdentity(context: Context) {
        val reduced = Prefs.get(context, Prefs.HIDE_DEVICE, true)
        val trimmed = Prefs.get(context, Prefs.TRIM_LANGUAGES)
        val signal = Prefs.get(context, Prefs.PRIVACY_SIGNAL)
        if ((identityReduced == null || identityReduced == reduced) && (languagesTrimmed == null || languagesTrimmed == trimmed) && (signalOn == null || signalOn == signal) && !WebBridge.changed(context)) return
        for (tab in tabList) tab.engineView?.let { applyDesktop(it) }
    }

    // Desktop agent: the phone's own string with the Android token and "Mobile" removed; the engine version is kept.
    private fun desktopAgent(mobile: String): String =
        mobile.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "")

    // The user-agent string and the client hints sent with every request (mobile or not, platform) must agree: many
    // sites decide on the hints, not the string (DECISIONS.md 74).
    private fun applyDesktop(view: WebView) {
        val reduce = Prefs.get(view.context, Prefs.HIDE_DEVICE, true)
        identityReduced = reduce
        applyLanguages(view)
        applyPrivacySignal(view)
        applyBridge(view)
        val base = defaultAgent?.let { if (reduce) reducedAgent(it) else it }
        val desktop = desktopFor(view)
        view.settings.apply {
            userAgentString = if (desktop && base != null) desktopAgent(base) else base
        }
        desktopScripts.remove(view)?.remove()
        if (desktop && !Prefs.get(view.context, Prefs.DIAG_NO_DESKTOP_SCRIPT) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                desktopScripts[view] = WebViewCompat.addDocumentStartJavaScript(view, DESKTOP_VIEWPORT_JS, setOf("*"))
            } catch (_: IllegalArgumentException) {
                // The origin rule was refused; pages keep their own viewport.
                Trace.log("ENGINE", "desktop viewport script refused")
            }
        }
        Trace.log("ENGINE", "applied desktop=$desktop script=${desktopScripts[view] != null} agent=${view.settings.userAgentString}")
        val original = defaultMetadata ?: return
        try {
            val shown = if (reduce) reducedMetadata(original) else original
            WebSettingsCompat.setUserAgentMetadata(view.settings, if (desktop) desktopMetadata(shown) else shown)
        } catch (e: Exception) {
            // Hints stay as they were; the user-agent string still changed.
            Trace.log("ENGINE", "client hints not changed: ${e.javaClass.simpleName}")
        }
    }

    // The explicit initial scale ignores the screen density, so fitting a page DESKTOP_WIDTH css px wide into the view is
    // the view's pixel width over that width (720 px wide: 70%). Without it the engine's own choice left desktop pages
    // zoomed in and cut off (DECISIONS.md 80).
    private fun desktopFitPercent(view: WebView): Int =
        if (view.width <= 0) 0 else (view.width * 100 / DESKTOP_WIDTH).coerceAtLeast(10)

    // A page's mobile address (m.example.com, en.m.example.org, mobile.example.com) becomes its normal address when the
    // desktop switch goes on, so the site is not asked for its phone version by name (DECISIONS.md 76).
    private fun desktopAddress(url: String): String {
        val uri = Uri.parse(url)
        val host = uri.host ?: return url
        val plain = when {
            host.startsWith("m.") -> host.removePrefix("m.")
            host.startsWith("mobile.") -> host.removePrefix("mobile.")
            host.contains(".m.") -> host.replaceFirst(".m.", ".")
            else -> return url
        }
        if (!plain.contains('.')) return url
        val authority = if (uri.port != -1) plain + ":" + uri.port else plain
        return uri.buildUpon().authority(authority).build().toString()
    }

    private fun desktopMetadata(o: UserAgentMetadata): UserAgentMetadata {
        val b = UserAgentMetadata.Builder()
            .setBrandVersionList(o.brandVersionList)
            .setPlatform("Linux")
            .setPlatformVersion("6.8.0")
            .setArchitecture("x86")
            .setBitness(64)
            .setModel("")
            .setMobile(false)
            .setWow64(false)
        o.fullVersion?.let { b.setFullVersion(it) }
        return b.build()
    }

    // Loading the open address again, fragment included, is a same-document navigation: the page stays as it is (a page
    // such as Gmail, whose address ends in #inbox, then ignored the desktop switch and Clear site data). Without the
    // fragment the load is a new document. DECISIONS.md 83.
    private fun fetchAgain(current: String, next: String): String =
        if (next == current && '#' in next) next.substringBefore('#') else next

    fun setDesktopSite(on: Boolean, reloadPage: Boolean) {
        desktopSite = on
        val view = webView ?: return
        Trace.log("ACTION", "desktop site ${if (on) "on" else "off"} reload=$reloadPage open=${Trace.safe(view.url)} progress=${view.progress}")
        Trace.log("COOKIES", cookieNames(view.url))
        view.stopLoading()
        applyDesktop(view)
        // The other open tabs get the same agent; they keep their page until it is loaded again.
        for (tab in tabList) tab.engineView?.let { if (it !== view) applyDesktop(it) }
        if (!reloadPage) return
        // A reload keeps the page's old zoom; a fresh load of the same address lets overview mode fit the width. The
        // cache is skipped for this one load: a cached copy would be the page made for the other kind of device.
        val address = view.url?.let { fetchAgain(it, if (on) desktopAddress(it) else it) }
        view.setInitialScale(if (on) desktopFitPercent(view) else 0)
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        bypassCache = true
        Trace.progressReset()
        Trace.log("ACTION", "load for switch: ${if (address != null) Trace.safe(address) else "reload of open page"} cache=no-cache scale=${if (on) desktopFitPercent(view) else 0}")
        // The engine reports the start only when the server answers, which can take seconds; the bar starts now.
        pageListener?.onLoading(true)
        if (address != null) startLoad(view, address) else view.reload()
    }

    // True once the open page's document is parsed ("interactive" or "complete"); images, ads and frames may still load
    // (DECISIONS.md 66). False when there is no view.
    fun documentParsed(onResult: (Boolean) -> Unit) {
        val view = webView
        if (view == null) {
            onResult(false)
            return
        }
        view.evaluateJavascript("document.readyState") { raw -> onResult(raw == "\"interactive\"" || raw == "\"complete\"") }
    }

    // Reader mode: loads the rest of the page's text, then runs the extraction script. The callback (UI thread) gets the
    // JSON string literal the engine returns, "null", or null when there is no view.
    // The language tag the page declares for itself, or empty text (Listen reads in it when the phone can).
    fun pageLanguage(onResult: (String) -> Unit) {
        val view = webView
        if (view == null) {
            onResult("")
            return
        }
        view.evaluateJavascript("(document.documentElement.lang||'')") { raw -> onResult(raw?.trim('"')?.take(35) ?: "") }
    }

    fun extractArticle(onResult: (String?) -> Unit) {
        val view = webView
        if (view == null) {
            onResult(null)
            return
        }
        readabilityScript()?.let { view.evaluateJavascript(it, null) }
        val handler = Handler(Looper.getMainLooper())
        var rounds = 0
        var lastHeight = -1
        var steps = 0

        fun done(raw: String?) {
            view.evaluateJavascript(RESTORE_JS, null)
            onResult(raw)
        }

        fun stepwise() {
            view.evaluateJavascript(STEP_START_JS, null)
            fun next() {
                view.evaluateJavascript(STEP_JS) { position ->
                    steps++
                    val parts = position?.trim('"')?.split('|')
                    val atEnd = parts != null && parts.size == 3 &&
                        (parts[0].toDoubleOrNull() ?: 0.0) + (parts[2].toDoubleOrNull() ?: 0.0) >= (parts[1].toDoubleOrNull() ?: 0.0) - 2
                    handler.postDelayed({
                        view.evaluateJavascript(READER_JS) { raw ->
                            if (atEnd || steps >= STEP_MAX) done(raw) else next()
                        }
                    }, STEP_WAIT_MS)
                }
            }
            next()
        }

        fun finish() {
            view.evaluateJavascript(READER_JS) { raw ->
                val peek = peek(raw)
                // Little text on a tall page: the text may be kept only near the screen, so scroll in steps.
                if (peek[0] < MIN_CHARS && peek[1] == 1) stepwise() else done(raw)
            }
        }

        fun step() {
            view.evaluateJavascript(PRELOAD_JS) { value ->
                val height = value?.toIntOrNull() ?: -1
                rounds++
                if ((lastHeight >= 0 && height <= lastHeight + lastHeight / 12) || rounds >= PRELOAD_ROUNDS) {
                    finish()
                } else {
                    lastHeight = height
                    handler.postDelayed({ step() }, PRELOAD_WAIT_MS)
                }
            }
        }
        step()
    }

    private var appContext: Context? = null
    private var readabilityLoader: String? = null

    // Mozilla Readability (Apache-2.0, DECISIONS.md 62) is kept as an app asset and handed to the page view only for
    // reading; it is removed again afterwards. Null when the asset cannot be read; the built-in finder then runs alone.
    private fun readabilityScript(): String? {
        readabilityLoader?.let { return it }
        val context = appContext ?: return null
        return try {
            val source = context.assets.open("Readability.min.js").bufferedReader().use { it.readText() }
            val script = "if (!window.__ardourRd) { (function () {\n" + source + "\n;window.__ardourRd = Readability; })(); }"
            readabilityLoader = script
            script
        } catch (_: java.io.IOException) {
            null
        }
    }

    // From an extraction result: characters of running text (paragraphs and quotes) and whether the page is tall.
    private fun peek(raw: String?): IntArray {
        if (raw == null || raw == "null") return intArrayOf(0, 0)
        return try {
            val json = JSONObject(JSONTokener(raw).nextValue() as? String ?: return intArrayOf(0, 0))
            intArrayOf(json.optInt("c"), json.optInt("k"))
        } catch (_: JSONException) {
            intArrayOf(0, 0)
        }
    }

    // Diagnostic report on the open page for the reader's long press: page structure and requests slower than 3 s.
    // No page text and no network use; the text goes to the clipboard only when the user asks (DECISIONS.md 58).
    fun pageReport(onResult: (String?) -> Unit) {
        val view = webView
        if (view == null) {
            onResult(null)
            return
        }
        readabilityScript()?.let { view.evaluateJavascript(it, null) }
        view.evaluateJavascript("window.__ardourReport = true;\n" + READER_JS) { raw ->
            view.evaluateJavascript("delete window.__ardourReport; delete window.__ardourRd;", null)
            val text = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: JSONException) {
                null
            }
            onResult(text)
        }
    }

    // Third-party cookies (embedded ads, sign-in frames) are refused unless the user allows them (DECISIONS.md 57).
    fun setThirdPartyCookies(allow: Boolean) {
        val view = webView ?: return
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, allow)
    }

    // Clears what the user ticked (DECISIONS.md 81, 82). Login details: the site's cookies, including those it shares
    // with its parent domains (a sign-in kept on google.com for mail.google.com). Saved site data: local storage and
    // databases for the host, and its saved location permission. Cache: the engine's whole cache, since it cannot clear
    // one site's (it is per application). History and bookmarks are not touched.
    fun clearSiteData(url: String, logins: Boolean, siteData: Boolean, cache: Boolean) {
        val view = webView ?: return
        val uri = Uri.parse(url)
        val host = uri.host
        Trace.log("ACTION", "clear site data logins=$logins siteData=$siteData cache=$cache ${Trace.safe(url)}")
        if (host != null && logins) clearCookies(url, uri, host)
        if (host != null && siteData) {
            val port = if (uri.port != -1) ":" + uri.port else ""
            val storage = WebStorage.getInstance()
            val locations = GeolocationPermissions.getInstance()
            for (scheme in listOf("https", "http")) {
                val origin = "$scheme://$host$port"
                storage.deleteOrigin(origin)
                locations.clear(origin)
            }
        }
        if (cache) view.clearCache(true)
    }

    // Cookies are found by name for this address and expired for the host, each parent domain and each path of the
    // address; cookies of other hosts, and of paths this address does not reach, stay.
    private fun clearCookies(url: String, uri: Uri, host: String, only: Set<String>? = null) {
        val secure = uri.scheme == "https"
        val manager = CookieManager.getInstance()
        val labels = host.split('.')
        val domains = (0..(labels.size - 2).coerceAtLeast(0)).map { labels.drop(it).joinToString(".") }
        val segments = (uri.path ?: "/").split('/').filter { it.isNotEmpty() }
        val paths = listOf("/") + (1..segments.size).map { "/" + segments.take(it).joinToString("/") }
        val names = manager.getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() && (only == null || it in only) }?.distinct().orEmpty()
        val expired = "=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT" + if (secure) "; Secure" else ""
        for (name in names) {
            for (path in paths) {
                manager.setCookie(url, "$name$expired; Path=$path")
                for (domain in domains) manager.setCookie(url, "$name$expired; Domain=$domain; Path=$path")
            }
        }
        manager.flush()
    }

    private fun cookieNameSet(url: String): Set<String> =
        CookieManager.getInstance().getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    // Shield Mode is per tab (DECISIONS.md 134, 163). One record (host, cookie names at the first visit) serves every Shield
    // tab; each Shield tab lists the hosts it opened. Turning a tab's shield on starts the record when it is the first.
    // Returns true when the tab's view was ended for a Stealth session and must be built again with `select` (DECISIONS.md 208).
    // A new, still empty tab that is Stealth whatever the setting says: the person asked for it (DECISIONS.md 208).
    fun startStealth(tab: Tab) {
        tab.shield = true
        tab.stealth = true
        Trace.log("ACTION", "stealth on")
    }

    // Back and Forward start again from the page that is open (WebView.clearHistory).
    fun clearBack(tab: Tab) {
        tab.startBack = false
        tab.savedState = null
        tab.engineView?.let {
            it.clearHistory()
            tab.forgetBack = it.progress < 100
        }
    }

    fun startShield(tab: Tab): Boolean {
        tab.shield = true
        val mode = stealthMode()
        // New Tab: only a fresh start page. Enforced: any tab, which loses its page and starts again as a fresh start page (DECISIONS.md 211).
        if (!tab.stealth && (mode == Prefs.STEALTH_ENFORCED || (mode == Prefs.STEALTH_NEW && tab.blank))) {
            tab.stealth = true
            var rebuild = false
            if (!tab.blank) {
                rebuild = true
                tab.hosts.clear()
                tab.blank = true
                tab.url = null
                tab.title = null
                tab.home = false
                tab.startBack = false
                tab.savedState = null
            }
            tab.engineView?.let { view ->
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                if (webView === view) webView = null
                tab.engineView = null
                rebuild = true
            }
            Trace.log("ACTION", "stealth on")
            return rebuild
        }
        if (privateSites == null) {
            privateSites = LinkedHashMap()
            privateSchemes.clear()
        }
        Trace.log("ACTION", "shield on")
        // The page already open counts as the first visit to its host.
        tab.engineView?.url?.let { noteShieldHost(tab, it) }
        persistPrivate()
        return false
    }

    // The Stealth setting, Off when the engine cannot keep separate profiles.
    private fun stealthMode(): String {
        val context = appContext ?: return Prefs.STEALTH_OFF
        return if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) Prefs.stealthMode(context) else Prefs.STEALTH_OFF
    }

    // A profile left over from an earlier run is deleted before any view exists, when the engine has not loaded it (DECISIONS.md 208).
    private var stealthCleaned = false

    private fun cleanStealthAtStart() {
        if (stealthCleaned) return
        stealthCleaned = true
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            ProfileStore.getInstance().deleteProfile(STEALTH_PROFILE)
        } catch (e: Exception) {
            Trace.log("ACTION", "stealth start clean failed ${e.javaClass.simpleName}")
        }
    }

    // Empties the Stealth session's cookies, saved site data and cache; the profile stays.
    private fun emptyStealth(view: WebView?) {
        view?.clearCache(true)
        try {
            val profile = ProfileStore.getInstance().getProfile(STEALTH_PROFILE) ?: return
            profile.cookieManager.removeAllCookies(null)
            profile.cookieManager.flush()
            profile.webStorage.deleteAllData()
        } catch (e: Exception) {
            Trace.log("ACTION", "stealth empty failed ${e.javaClass.simpleName}")
        }
    }

    // Once no Stealth tab is left the session is emptied and its profile deleted. The engine may still hold the profile while the
    // last view is being ended, so the delete is tried again shortly; the next start deletes it for good.
    private fun wipeStealth(tries: Int = 0) {
        if (tabList.any { it.stealth }) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            if (tries == 0) emptyStealth(null)
            ProfileStore.getInstance().deleteProfile(STEALTH_PROFILE)
            Trace.log("ACTION", "stealth profile deleted")
        } catch (e: IllegalStateException) {
            if (tries < 8) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ wipeStealth(tries + 1) }, 500L)
            } else {
                Trace.log("ACTION", "stealth profile kept until the next start")
            }
        } catch (e: Exception) {
            Trace.log("ACTION", "stealth delete failed ${e.javaClass.simpleName}")
        }
    }

    // A Stealth tab leaves its session: its page is gone and the tab starts again as an empty normal tab. Returns true when a
    // view was ended and the tab needs a new one.
    private fun endStealth(tab: Tab): Boolean {
        val view = tab.engineView
        if (view != null) {
            emptyStealth(view)
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            if (webView === view) webView = null
        }
        tab.engineView = null
        tab.stealth = false
        tab.shield = false
        tab.hosts.clear()
        tab.blank = true
        tab.url = null
        tab.title = null
        tab.home = false
        tab.startBack = false
        tab.savedState = null
        if (tabList.none { it.shield }) {
            privateSites = null
            SiteRules.clearSession()
        }
        Trace.log("ACTION", "stealth off")
        wipeStealth()
        return view != null
    }

    // Turning a tab's shield off, or closing it. `delete` removes what the tab added on the hosts no other Shield tab has
    // open; the record keeps those hosts only while a Shield tab still lists them.
    fun endShield(tab: Tab, delete: Boolean): Boolean {
        if (tab.stealth) return endStealth(tab)
        val mine = tab.hosts.filter { host -> tabList.none { it !== tab && it.shield && host in it.hosts } }
        val sites = privateSites
        if (sites != null) {
            if (delete) {
                val subset = LinkedHashMap<String, Set<String>>()
                for (host in mine) sites[host]?.let { subset[host] = it }
                val removed = removeAdditions(subset, privateSchemes)
                webView?.clearCache(true)
                Trace.log("ACTION", "shield delete $removed cookies, ${subset.size} sites, cache")
            }
            for (host in mine) {
                sites.remove(host)
                privateSchemes.remove(host)
            }
        }
        tab.shield = false
        tab.hosts.clear()
        if (tabList.none { it.shield }) {
            privateSites = null
            SiteRules.clearSession()
        }
        Trace.log("ACTION", "shield off delete=$delete")
        persistPrivate()
        return false
    }

    private fun noteShieldPage(view: WebView, url: String?) {
        val tab = tabOf(view) ?: return
        if (tab.shield && !tab.stealth) noteShieldHost(tab, url)
    }

    private fun noteShieldHost(tab: Tab, url: String?) {
        notePrivateSite(url)
        Uri.parse(url ?: return).host?.lowercase()?.let { tab.hosts.add(it) }
    }

    val privateActive: Boolean get() = tabList.any { it.shield }

    // Delete cookies on leaving (DECISIONS.md 264): a site whose choice is On loses its cookies 20 seconds after no tab shows it
    // (a tab went to another site, or closed). A tab that shows it again within that time cancels the delete. Stealth tabs are not
    // followed: their cookies live in their own session. Main thread only.
    private const val LEAVE_GRACE_MS = 20_000L
    private val autoSeen = HashMap<String, LinkedHashSet<String>>() // site key -> addresses shown while its choice was On
    private val autoPending = HashMap<String, Runnable>()
    private val autoHandler = Handler(Looper.getMainLooper())
    private var autoContext: Context? = null
    private var autoSwept = false

    private fun syncAutoCookies() {
        val context = (webView?.context ?: tabList.firstNotNullOfOrNull { it.engineView?.context })?.applicationContext ?: autoContext ?: return
        autoContext = context
        val shown = HashMap<String, MutableList<String>>()
        for (tab in tabList) {
            if (tab.stealth) continue
            val url = tab.url ?: continue
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: continue
            if (uri.scheme != "http" && uri.scheme != "https") continue
            shown.getOrPut(SiteRules.key(host)) { ArrayList() }.add(url)
        }
        for ((key, urls) in shown) {
            autoPending.remove(key)?.let { autoHandler.removeCallbacks(it) }
            for (url in urls) {
                val host = Uri.parse(url).host ?: continue
                if (SiteRules.effective(context, host, SiteRules.AUTO_COOKIES) != SiteRules.ON) continue
                val seen = autoSeen.getOrPut(key) { LinkedHashSet() }
                if (seen.size < 20) seen.add(url)
            }
        }
        for (key in autoSeen.keys.toList()) {
            if (key in shown || key in autoPending) continue
            val task = Runnable {
                autoPending.remove(key)
                autoSeen.remove(key)?.let { deleteSiteCookies(context, it) }
            }
            autoPending[key] = task
            autoHandler.postDelayed(task, LEAVE_GRACE_MS)
        }
    }

    // Each address's cookies, and the site root's; a site whose choice was turned Off meanwhile keeps its cookies.
    private fun deleteSiteCookies(context: Context, addresses: Collection<String>) {
        val roots = LinkedHashSet<String>()
        var sites = 0
        for (url in addresses) {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase() ?: continue
            if (SiteRules.effective(context, host, SiteRules.AUTO_COOKIES) != SiteRules.ON) continue
            if (WebApps.protects(context, host)) continue
            clearCookies(url, uri, host)
            roots.add("${uri.scheme}://$host/")
            sites++
        }
        for (root in roots) {
            val uri = Uri.parse(root)
            clearCookies(root, uri, uri.host ?: continue)
        }
        if (sites > 0) Trace.log("ACTION", "auto cookie delete $sites addresses")
    }

    // The first start of the app run: the sites with the choice On lose their cookies, for a close Android did not announce.
    fun sweepAutoCookies(context: Context) {
        if (autoSwept) return
        autoSwept = true
        val hosts = SiteRules.sitesWithRules(context).filter { SiteRules.siteChoice(context, it, SiteRules.AUTO_COOKIES) == SiteRules.ON }
        if (hosts.isEmpty()) return
        for (host in hosts) {
            if (WebApps.protects(context, host)) continue
            for (h in listOf(host, "www.$host")) {
                val root = "https://$h/"
                clearCookies(root, Uri.parse(root), h)
            }
        }
        Trace.log("ACTION", "auto cookie sweep at start ${hosts.size} sites")
    }

    // Delete on exit (DECISIONS.md 252): the chosen level is deleted for every site. Called only by the Home button's long
    // press; a close any other way, or one Android makes in the background, deletes nothing.
    fun deleteOnExit(context: Context) {
        val level = Prefs.getString(context, Prefs.EXIT_DELETE, Prefs.EXIT_OFF)
        if (level == Prefs.EXIT_OFF) return
        webView?.clearCache(true)
        if (level == Prefs.EXIT_DATA || level == Prefs.EXIT_ALL) WebStorage.getInstance().deleteAllData()
        if (level == Prefs.EXIT_ALL) {
            History.clear(context) // written before this returns (DECISIONS.md 362)
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        Trace.log("ACTION", "exit delete level=$level")
    }

    // With the close option on (DECISIONS.md 137) the record (host, scheme, cookie names; no values) is kept in the app's
    // private storage, so a close Android does not announce can still be cleaned at the next launch.
    private fun persistPrivate() {
        val context = webView?.context ?: return
        val sites = privateSites
        if (sites == null || !Prefs.get(context, Prefs.PRIVATE_CLOSE)) {
            Prefs.setString(context, Prefs.PRIVATE_RECORD, "")
            return
        }
        val out = JSONObject()
        for ((host, names) in sites) {
            out.put(host, JSONObject().put("s", privateSchemes[host] ?: "https").put("n", JSONArray(names.toList())))
        }
        Prefs.setString(context, Prefs.PRIVATE_RECORD, out.toString())
    }

    // At launch: a record left by a private session that ended without leaving (the app was closed or killed) is deleted
    // when the close option is on, and dropped when it is off. A session live in this process is left alone.
    fun cleanLeftover(context: Context) {
        if (privateSites != null) return
        val raw = Prefs.getString(context, Prefs.PRIVATE_RECORD, "")
        if (raw.isEmpty()) return
        Prefs.setString(context, Prefs.PRIVATE_RECORD, "")
        if (!Prefs.get(context, Prefs.PRIVATE_CLOSE)) return
        try {
            val record = JSONObject(raw)
            val sites = LinkedHashMap<String, Set<String>>()
            val schemes = HashMap<String, String>()
            for (host in record.keys()) {
                val entry = record.getJSONObject(host)
                schemes[host] = entry.getString("s")
                val names = entry.getJSONArray("n")
                sites[host] = (0 until names.length()).map { names.getString(it) }.toSet()
            }
            val removed = removeAdditions(sites, schemes)
            webView?.clearCache(true)
            Trace.log("ACTION", "private leftover delete $removed cookies, ${sites.size} sites, cache")
        } catch (_: JSONException) {
            // An unreadable record is dropped.
        }
    }

    // A page starts while private: the first visit to a host takes its baseline, before the page's own cookies arrive.
    // A cookie a redirect sets earlier counts as baseline and so stays: the error keeps a sign-in, never removes one.
    private fun notePrivateSite(url: String?) {
        val sites = privateSites ?: return
        val host = Uri.parse(url ?: return).host?.lowercase() ?: return
        if (host in sites) return
        val scheme = Uri.parse(url).scheme ?: "https"
        sites[host] = cookieNameSet("$scheme://$host/")
        privateSchemes[host] = scheme
        Trace.log("ACTION", "private baseline ${sites[host]?.size ?: 0} cookies for $host")
        persistPrivate()
    }

    // The first page start of a host in this app run takes its baseline (DECISIONS.md 151).
    private fun noteOpenedSite(url: String?) {
        val host = Uri.parse(url ?: return).host?.lowercase() ?: return
        if (host in openedSites) return
        if (openedSites.size >= 300) openedSites.remove(openedSites.keys.first())
        val scheme = Uri.parse(url).scheme ?: "https"
        openedSites[host] = cookieNameSet("$scheme://$host/")
    }

    // Quick clean (DECISIONS.md 151), the shield's long press: the open page's site. Settings switch off: the cookies it
    // added since its baseline (Shield Mode's own baseline while on, else the first page start in this app run), saved site
    // data only when the baseline was empty, and the engine's cache. Switch on: every cookie and all saved data of the
    // site. A site with no baseline keeps its cookies. False when no web page is open.
    fun quickClean(): Boolean {
        val view = webView ?: return false
        // In a Stealth tab the sweep empties the whole session (DECISIONS.md 208).
        if (activeTab?.stealth == true) {
            emptyStealth(view)
            return true
        }
        val uri = Uri.parse(view.url ?: return false)
        val host = uri.host?.lowercase() ?: return false
        val scheme = uri.scheme ?: return false
        if (scheme != "http" && scheme != "https") return false
        val root = "$scheme://$host/"
        val everything = Prefs.get(view.context, Prefs.QUICK_CLEAN_SIGNINS)
        val baseline = privateSites?.get(host) ?: openedSites[host]
        val now = cookieNameSet(root)
        val doomed = if (everything) now else if (baseline != null) now - baseline else emptySet()
        if (doomed.isNotEmpty()) clearCookies(root, Uri.parse(root), host, doomed)
        if (everything || (baseline != null && baseline.isEmpty())) {
            val storage = WebStorage.getInstance()
            val locations = GeolocationPermissions.getInstance()
            for (s in listOf("https", "http")) {
                storage.deleteOrigin("$s://$host")
                locations.clear("$s://$host")
            }
        }
        view.clearCache(true)
        Trace.log("ACTION", "quick clean everything=$everything ${doomed.size} cookies for $host")
        return true
    }

    // Removes what the private session added (DECISIONS.md 134): per host, the cookie names that were not there at the
    // first visit; saved site data only for hosts that had no cookies then; and the engine's cache. Cookies are matched
    // at the site's root address, so a cookie kept for a deeper path stays.
    fun deletePrivateAdditions() {
        val view = webView ?: return
        val sites = privateSites ?: return
        val removed = removeAdditions(sites, privateSchemes)
        view.clearCache(true)
        Trace.log("ACTION", "private delete $removed cookies, ${sites.size} sites, cache")
    }

    private fun removeAdditions(sites: Map<String, Set<String>>, schemes: Map<String, String>): Int {
        var removed = 0
        val everything = webView?.context?.let { Prefs.get(it, Prefs.DELETE_ALL_SIGNINS) } ?: false
        for ((host, baseline) in sites) {
            if (appProtected(host)) continue
            val root = "${schemes[host] ?: "https"}://$host/"
            // With the Settings switch on (DECISIONS.md 151) every cookie of the site goes, earlier sign-ins included.
            val added = if (everything) cookieNameSet(root) else cookieNameSet(root) - baseline
            if (added.isNotEmpty()) {
                clearCookies(root, Uri.parse(root), host, added)
                removed += added.size
            }
            if (everything || baseline.isEmpty()) {
                val storage = WebStorage.getInstance()
                val locations = GeolocationPermissions.getInstance()
                for (s in listOf("https", "http")) {
                    storage.deleteOrigin("$s://$host")
                    locations.clear("$s://$host")
                }
            }
        }
        return removed
    }

    // New page content is ready (DECISIONS.md 148): the view fades in over 180 ms. The extra drawing layer exists only
    // while the fade runs. Off with the Settings switch or when the phone's animations are off.
    private fun fadeIn(view: WebView) {
        view.animate().cancel()
        view.alpha = 1f
        view.setLayerType(View.LAYER_TYPE_NONE, null)
        if (!Prefs.get(view.context, Prefs.FADE_PAGES, true) || !ValueAnimator.areAnimatorsEnabled()) return
        view.alpha = 0f
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        view.animate().alpha(1f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction { view.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
    }

    // Loads the open page again from the network, skipping the cache for this one load.
    fun reloadFresh() {
        val view = webView ?: return
        val address = view.url?.let { fetchAgain(it, it) } ?: return
        view.stopLoading()
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        bypassCache = true
        Trace.progressReset()
        Trace.log("ACTION", "fresh load ${Trace.safe(address)} cache=no-cache")
        startLoad(view, address)
    }

    fun currentUrl(): String? = webView?.url

    // True when `view` is the open tab's page view.
    fun isActiveView(view: Any): Boolean = view === webView

    // One read of the open page's icon links for Pin to home (DECISIONS.md 268): the manifest address and each icon link, no page
    // content. Must run on the main thread; the callback comes on it. The result is a quoted JSON string, or null.
    private val ICON_LINKS_JS = """(function(){var o={m:'',i:[]};try{var m=document.querySelector('link[rel="manifest"]');
if(m&&m.href)o.m=m.href;var l=document.querySelectorAll('link[rel]');for(var k=0;k<l.length;k++){
var r=(l[k].getAttribute('rel')||'').toLowerCase();if(/(^|\s)(icon|apple-touch-icon|apple-touch-icon-precomposed)(\s|${'$'})/.test(r)&&l[k].href)
o.i.push({h:l[k].href,s:l[k].getAttribute('sizes')||'',t:l[k].getAttribute('type')||'',r:r});}}catch(e){}return JSON.stringify(o);})()"""

    fun readIconLinks(done: (String?) -> Unit) {
        val view = webView
        if (view == null) {
            done(null)
            return
        }
        try {
            view.evaluateJavascript(ICON_LINKS_JS) { done(it) }
        } catch (_: Exception) {
            done(null)
        }
    }

    // Pin to home when the open page names no large icon (DECISIONS.md 341): the site's desktop front page is loaded once in a
    // view that is never shown, with the browser's cookies, and its icon links are read. Only the page document is loaded:
    // every other request it makes is answered empty. `done` gets the same text as readIconLinks, or null, once.
    fun readDesktopIconLinks(context: Context, url: String, done: (String?) -> Unit) {
        val asked = Uri.parse(url).host?.lowercase()
        val front = Uri.parse(desktopAddress(url)).host
        if (asked == null || front == null) {
            done(null)
            return
        }
        val view = try {
            WebView(context.applicationContext)
        } catch (_: Exception) {
            done(null)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        val began = SystemClock.elapsedRealtime()
        var over = false
        fun finish(links: String?) {
            if (over) return
            over = true
            handler.removeCallbacksAndMessages(null)
            languageScripts.remove(view)?.remove()
            signalScripts.remove(view)?.remove()
            view.stopLoading()
            view.destroy()
            Trace.log("ICON", "desktop page done found=${links != null} ms=${SystemClock.elapsedRealtime() - began}")
            done(links)
        }
        fun read() {
            if (over) return
            // A page that ended on another host (a sign-in page) would give that host's icon.
            val at = view.url?.let { Uri.parse(it).host?.lowercase() }
            val same = at != null && siteName(at) == siteName(asked)
            Trace.log("ICON", "desktop page read host=$at same=$same")
            if (!same) finish(null) else view.evaluateJavascript(ICON_LINKS_JS) { finish(it) }
        }
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        val reduce = Prefs.get(context, Prefs.HIDE_DEVICE, true)
        val full = defaultAgent ?: view.settings.userAgentString
        view.settings.userAgentString = desktopAgent(if (reduce) reducedAgent(full) else full)
        val original = defaultMetadata
        if (original != null) {
            try {
                WebSettingsCompat.setUserAgentMetadata(view.settings, desktopMetadata(if (reduce) reducedMetadata(original) else original))
            } catch (e: Exception) {
                Trace.log("ICON", "desktop page hints not changed: ${e.javaClass.simpleName}")
            }
        }
        applyLanguages(view)
        applyPrivacySignal(view)
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.isForMainFrame) null
                else WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme != "https"

            override fun onPageFinished(view: WebView, url: String) {
                handler.postDelayed({ read() }, 500)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                finish(null)
                return true
            }
        }
        handler.postDelayed({ read() }, 9000)
        Trace.log("ICON", "desktop page asked host=$front")
        view.loadUrl("https://$front/")
    }

    // A host without the prefixes that tell a phone page from a desktop one.
    private fun siteName(host: String): String = host.removePrefix("www.").removePrefix("m.").removePrefix("mobile.")

    // The open page goes behind the start screen (`pause`) or the tab view (DECISIONS.md 345). Losing focus also takes away
    // the highlight handles, which are drawn above everything else.
    fun leavePage(pause: Boolean) {
        val view = webView ?: return
        view.clearFocus()
        view.evaluateJavascript(PipScript.leave(pause)) { Trace.log("ACTION", "page left pause=$pause paused=$it") }
    }

    // The open tab's page icon, only while it belongs to the host the page shows now (DECISIONS.md 267).
    fun pageIcon(): Bitmap? {
        val tab = activeTab ?: return null
        val host = webView?.url?.let { Uri.parse(it).host?.lowercase() } ?: return null
        return if (tab.iconHost == host) tab.icon else null
    }

    fun pageTitle(): String? = webView?.title

    // Print adapter for the open page; the system print screen offers Save as PDF.
    fun printAdapter(jobName: String): PrintDocumentAdapter? = webView?.createPrintDocumentAdapter(jobName)

    fun textSizeChanged(): Boolean = textScale.toInt() != baseText

    fun resetTextSize() {
        textScale = baseText.toFloat()
        webView?.settings?.textZoom = baseText
    }

    // True when the page is scrolled to its top (pull to refresh may start).
    fun atTop(): Boolean = webView?.canScrollVertically(-1) == false

    // Pinch zoom is on by default. `force` ignores a site's zoom block for pages opened next. `wrap` replaces page
    // scaling with text size changes, so the text re-wraps to the screen width; it needs no viewport rewrite.
    @SuppressLint("ClickableViewAccessibility")
    fun setZoomMode(force: Boolean, wrap: Boolean) {
        val view = webView ?: return
        view.settings.apply {
            setSupportZoom(true)
            builtInZoomControls = !wrap
            displayZoomControls = false
        }
        forceZoomScript?.remove()
        forceZoomScript = null
        forceZoomOn = force && !wrap
        // Also run it on the page already open and after every page load, in case the start-of-page script is not used.
        if (forceZoomOn) view.evaluateJavascript(FORCE_ZOOM_JS, null)
        if (force && !wrap && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                forceZoomScript = WebViewCompat.addDocumentStartJavaScript(view, FORCE_ZOOM_JS, setOf("*"))
            } catch (_: IllegalArgumentException) {
                // The origin rule was refused; force zoom stays off.
            }
        }
        if (wrap) {
            val detector = ScaleGestureDetector(view.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: ScaleGestureDetector): Boolean {
                    textScale = (textScale * d.scaleFactor).coerceIn(50f, 300f)
                    view.settings.textZoom = textScale.toInt()
                    return true
                }
            })
            view.setOnTouchListener { _, e ->
                detector.onTouchEvent(e)
                detector.isInProgress
            }
        } else {
            view.setOnTouchListener(null)
            textScale = baseText.toFloat()
            view.settings.textZoom = baseText
        }
    }

    // Find in page: an empty query clears the highlights.
    fun findAll(query: String) {
        val view = webView ?: return
        if (query.isEmpty()) view.clearMatches() else view.findAllAsync(query)
    }

    fun findNext(forward: Boolean) = webView?.findNext(forward)

    fun clearFind() = webView?.clearMatches()

    fun load(url: String) {
        Trace.progressReset()
        Trace.log("ACTION", "load typed ${Trace.safe(url)}")
        webView?.let { startLoad(it, url) }
    }

    // Stops whatever still loads in the background first, so a reload tap always restarts the page at once.
    fun reload() {
        val view = webView ?: return
        Trace.progressReset()
        Trace.log("ACTION", "reload ${Trace.safe(view.url)}")
        view.stopLoading()
        holdOld[view] = Hold(SystemClock.uptimeMillis())
        view.postDelayed({ releaseHold(view, "timeout") }, 20_000L)
        view.reload()
    }

    fun stop() {
        Trace.log("ACTION", "stop ${Trace.safe(webView?.url)} progress=${webView?.progress}")
        webView?.let { releaseHold(it, "stop") }
        webView?.stopLoading()
    }

    fun goBack() {
        Trace.log("ACTION", "back from ${Trace.safe(webView?.url)}")
        webView?.goBack()
    }

    fun goForward() {
        Trace.log("ACTION", "forward from ${Trace.safe(webView?.url)}")
        webView?.goForward()
    }

    // One line for the trace while a page loads: what the engine reports and what it was first asked for.
    // Trace only: the page's document state, or the engine's answer text; no answer means the page's own thread is busy.
    fun probe(onResult: (String) -> Unit) {
        val view = webView
        if (view == null) {
            onResult("no view")
            return
        }
        view.evaluateJavascript("document.readyState") { raw -> onResult(raw ?: "null") }
    }

    fun heartbeat(): String {
        val view = webView ?: return "no view"
        return "progress=${view.progress} url=${Trace.safe(view.url)} asked=${Trace.safe(view.originalUrl)}"
    }

    // Cookie names (never values) the engine would send for this address.
    private fun cookieNames(url: String?): String {
        if (url == null) return "-"
        val names = CookieManager.getInstance().getCookie(url)?.split(';')?.map { it.substringBefore('=').trim() }?.filter { it.isNotEmpty() }.orEmpty()
        return "${names.size} for ${Trace.safe(url)}: ${names.joinToString(", ")}"
    }

    // The engine's state for the top of a saved trace.
    fun traceState(): String {
        val view = webView ?: return "No page view exists."
        val b = StringBuilder()
        b.append("url=${Trace.safe(view.url)}\n")
        b.append("asked=${Trace.safe(view.originalUrl)}\n")
        b.append("progress=${view.progress} back=${view.canGoBack()} forward=${view.canGoForward()}\n")
        b.append("desktopSite=$desktopSite bypassCache=$bypassCache cacheMode=${view.settings.cacheMode} (-1 default, 1 cache else network, 2 no cache, 3 cache only)\n")
        b.append("view size ${view.width} x ${view.height} px\n")
        b.append("default agent=$defaultAgent\n")
        b.append("agent now=${view.settings.userAgentString}\n")
        b.append("cookies ${cookieNames(view.url)}\n")
        val list = view.copyBackForwardList()
        b.append("history (${list.size} entries, > marks the current one):\n")
        for (i in 0 until list.size) {
            val item = list.getItemAtIndex(i)
            b.append(if (i == list.currentIndex) "> " else "  ").append(i).append(' ').append(Trace.safe(item.url)).append('\n')
        }
        return b.toString()
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true

    // Ends every page view with the screen. The tabs stay (address, title, state) when the screen is only rebuilt, and
    // go when the app closes.
    fun destroy(keepTabs: Boolean) {
        for (tab in tabList) {
            tab.engineView?.let {
                record(it)
                (it.parent as? ViewGroup)?.removeView(it)
                it.destroy()
            }
            tab.engineView = null
        }
        webView = null
        if (!keepTabs) {
            tabList.clear()
            activeTab = null
            privateSites = null
            privateSchemes.clear()
        }
    }
}

// The engine's view with Ardour's own menu over highlighted page text (DECISIONS.md 228). The engine still builds its menu and
// keeps the highlight; its callback is wrapped, Android's toolbar is kept out of sight and `SelectionBar` is drawn instead. In a
// text box and in app windows Android's menu stays. Highlighted text is read from the page once per tap; nothing is stored.
private class SelectionWebView(context: Context, private val appWindow: Boolean, private val listener: PageListener) : WebView(context) {
    // The menu over the current highlight, when it is Ardour's own.
    private var bar: SelectionBar? = null

    // The engine ended full screen and paused the video as the app left the screen (traces of 3.2.1 to 3.2.4, DECISIONS.md 271).
    // While a video is full screen the page keeps counting as visible (DECISIONS.md 271).
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (EngineAdapter.holdVisible && visibility != View.VISIBLE) View.VISIBLE else visibility)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) bar?.hide()
    }

    override fun onDetachedFromWindow() {
        bar?.close()
        super.onDetachedFromWindow()
    }

    // The floating menu over highlighted text is Ardour's own (`SelectionBar`). Android's stays in text boxes (it has Cut and
    // Paste) and in app windows.
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (callback == null || appWindow) return super.startActionMode(callback, type)
        val entry = SearchEntry(callback, type == ActionMode.TYPE_FLOATING)
        val mode = super.startActionMode(entry, type) ?: return null
        return if (type == ActionMode.TYPE_FLOATING) HeldMode(mode, entry) else mode
    }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? =
        if (callback == null || appWindow) super.startActionMode(callback) else super.startActionMode(SearchEntry(callback, false))

    // The engine hides the menu while the page scrolls or a handle is dragged through the mode it was given: this passes every
    // call on to the real one and does the same to Ardour's menu.
    private inner class HeldMode(private val real: ActionMode, private val entry: SearchEntry) : ActionMode() {
        private val again = Runnable {
            entry.held = false
            entry.present(real)
        }

        override fun hide(duration: Long) {
            val wait = if (duration == ActionMode.DEFAULT_HIDE_DURATION.toLong()) ViewConfiguration.getDefaultActionModeHideDuration() else duration
            removeCallbacks(again)
            if (wait <= 0L) {
                again.run()
            } else {
                entry.held = true
                bar?.hide()
                postDelayed(again, minOf(wait, 3000L))
            }
            real.hide(duration)
        }

        override fun finish() {
            removeCallbacks(again)
            real.finish()
        }

        override fun invalidate() = real.invalidate()
        override fun invalidateContentRect() = real.invalidateContentRect()
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) = real.onWindowFocusChanged(hasWindowFocus)
        override fun getType(): Int = real.type
        override fun setType(type: Int) {
            real.type = type
        }
        override fun setTitle(title: CharSequence?) {
            real.title = title
        }
        override fun setTitle(resId: Int) = real.setTitle(resId)
        override fun setSubtitle(subtitle: CharSequence?) {
            real.subtitle = subtitle
        }
        override fun setSubtitle(resId: Int) = real.setSubtitle(resId)
        override fun setCustomView(view: View?) {
            real.customView = view
        }
        override fun getMenu(): Menu = real.menu
        override fun getTitle(): CharSequence? = real.title
        override fun getSubtitle(): CharSequence? = real.subtitle
        override fun getCustomView(): View? = real.customView
        override fun getMenuInflater(): MenuInflater = real.menuInflater
    }

    private inner class SearchEntry(private val wrapped: ActionMode.Callback, private val floating: Boolean) : ActionMode.Callback2() {
        var own = false
        var held = false
        private var finished = false
        private val rect = Rect()

        private fun named(menu: Menu, id: Int): MenuItem? {
            val name = context.getString(id)
            return (0 until menu.size()).map { menu.getItem(it) }.firstOrNull { it.title?.toString().equals(name, ignoreCase = true) }
        }

        // Whose menu it is, from what the engine has put in it. The engine may fill it only when it is prepared, not when it is
        // created, so this is asked both times. An empty menu says nothing yet.
        private fun decide(menu: Menu) {
            if (!floating || menu.size() == 0) return
            val copy = named(menu, android.R.string.copy) != null
            val textBox = named(menu, android.R.string.cut) != null || named(menu, android.R.string.paste) != null
            val mine = copy && !textBox
            if (mine != own) Trace.log("ENGINE", "selection menu own=$mine items=${menu.size()} copy=$copy textbox=$textBox")
            own = mine
            if (!own) bar?.hide()
        }

        // True when the entry was added now, so the toolbar knows the menu changed.
        private fun addEntry(menu: Menu): Boolean {
            if (own || menu.findItem(SEARCH_ID) != null) return false
            menu.add(Menu.NONE, SEARCH_ID, Menu.CATEGORY_SECONDARY + 1000, "Search")
            return true
        }

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val ok = wrapped.onCreateActionMode(mode, menu)
            if (ok) {
                Trace.log("ENGINE", "selection menu created items=${menu.size()}")
                decide(menu)
                addEntry(menu)
            }
            return ok
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val changed = wrapped.onPrepareActionMode(mode, menu)
            decide(menu)
            return addEntry(menu) || changed
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId != SEARCH_ID) return wrapped.onActionItemClicked(mode, item)
            read(mode) { listener.onSearchSelection(it, SelectionAction.SEARCH) }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            finished = true
            bar?.hide()
            bar = null
            wrapped.onDestroyActionMode(mode)
        }

        // For Ardour's own menu the system is told the highlight is far off the screen, so it hides its toolbar.
        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (wrapped is ActionMode.Callback2) wrapped.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
            if (!own) return
            rect.set(outRect)
            outRect.set(OFF, OFF, OFF + 1, OFF + 1)
            post { present(mode) }
        }

        fun present(mode: ActionMode) {
            if (!own || held || finished) return
            val menu = bar ?: SelectionBar(this@SelectionWebView) { act(mode, it) }.also { bar = it }
            if (!menu.show(rect)) {
                // The system's menu takes over.
                own = false
                bar = null
                mode.invalidate()
                mode.invalidateContentRect()
            }
        }

        private fun act(mode: ActionMode, action: SelectionAction) {
            when (action) {
                // The engine's own Copy, so the clipboard gets exactly what it would have got.
                SelectionAction.COPY -> named(mode.menu, android.R.string.copy)?.let { wrapped.onActionItemClicked(mode, it) }
                // The engine's own again: it widens the highlight and fills the menu anew.
                SelectionAction.ALL -> named(mode.menu, android.R.string.selectAll)?.let { wrapped.onActionItemClicked(mode, it) }
                SelectionAction.SHARE -> read(mode) { share(it) }
                SelectionAction.READ -> read(mode) { listener.onReadSelection(it) }
                else -> read(mode) { listener.onSearchSelection(it, action) }
            }
        }

        // Read first, close the menu after: ending the selection menu clears the selection the script reads.
        private fun read(mode: ActionMode, then: (String) -> Unit) {
            evaluateJavascript(SELECTED_TEXT_JS) { raw ->
                val text = raw?.let { runCatching { org.json.JSONArray("[$it]").getString(0) }.getOrNull() }.orEmpty()
                Trace.log("ENGINE", "selection read chars=${text.length}")
                mode.finish()
                then(if (raw == "null") "" else text)
            }
        }

        private fun share(text: String) {
            if (text.isBlank()) return
            try {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, null))
            } catch (e: Exception) {
                Trace.log("ENGINE", "selection share failed ${e.javaClass.simpleName}")
            }
        }
    }

    private companion object {
        const val SEARCH_ID = 0x41524453 // not one of the engine's own item ids
        const val OFF = -20000
        const val SELECTED_TEXT_JS = "(function(){var a=document.activeElement;if(a&&typeof a.selectionStart==='number'&&a.selectionEnd>a.selectionStart&&a.type!=='password'){return a.value.substring(a.selectionStart,a.selectionEnd);}var s=window.getSelection();return s?s.toString():'';})()"
    }
}
