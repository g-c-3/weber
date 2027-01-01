package io.github.g_c_3.ardour

import android.content.Context
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

// The normal tabs the person closed (DECISIONS.md 394): the last ten, in memory only. Nothing is written to the phone, a Shield
// or Stealth tab is never listed, and the list goes when Ardour closes or History is cleared.
object RecentlyClosed {
    class Page(val url: String, val title: String)

    private const val MOST = 10
    private val list = ArrayList<Page>()

    val pages: List<Page>
        @Synchronized get() = list.toList()

    val empty: Boolean
        @Synchronized get() = list.isEmpty()

    @Synchronized
    fun add(url: String?, title: String?) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return
        list.removeAll { it.url == url }
        list.add(0, Page(url, title?.trim().orEmpty()))
        while (list.size > MOST) list.removeAt(list.lastIndex)
    }

    @Synchronized
    fun remove(page: Page) {
        list.remove(page)
    }

    // Pages deleted from History leave this list too; `urls` are as History keeps them.
    @Synchronized
    fun forget(urls: Set<String>) {
        list.removeAll { History.clean(it.url) in urls }
    }

    @Synchronized
    fun clear() = list.clear()
}

// The card's own content: the title over one row for each closed page, the newest first.
fun recentlyClosedList(context: Context, pages: List<RecentlyClosed.Page>, onPick: (RecentlyClosed.Page) -> Unit): View {
    val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    for (page in pages) {
        val host = Uri.parse(page.url).host.orEmpty().removePrefix("www.")
        // The logo History keeps for the site, else the site's letter.
        val picture = HistoryIcons.load(context, History.site(page.url))
            ?: HomeShortcut.preview(HomeShortcut.art(page.url, Blocker.site(host), null, false))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 8))
            isClickable = true
            isFocusable = true
            setOnClickListener { onPick(page) }
        }
        row.addView(ImageView(context).apply { setImageBitmap(picture) }, LinearLayout.LayoutParams(Ui.dp(context, 36), Ui.dp(context, 36)))
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(context).apply {
            text = page.title.ifEmpty { host }
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(Ui.INK)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        })
        words.addView(Ui.body(context, host).apply {
            textSize = 12f
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(context, 14) })
        Ui.springPress(row)
        rows.addView(row)
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(Ui.title(context, "Recently closed").apply {
            textSize = 20f
            setPadding(0, 0, 0, Ui.dp(context, 10))
        })
        val cap = context.resources.displayMetrics.heightPixels * 9 / 20
        addView(CappedScroll(context, cap).apply { addView(rows) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setPadding(0, 0, 0, Ui.dp(context, 14))
    }
}
