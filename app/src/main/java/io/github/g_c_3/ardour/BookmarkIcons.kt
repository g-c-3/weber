package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.security.MessageDigest

// One small picture per bookmark in the app's private storage (DECISIONS.md 360). No network here: the browser screen finds the
// icon the way Pin to home does and hands it over. A ".retry" file beside a picture says it is only a letter, to be looked up
// again the next time the bookmark is opened.
object BookmarkIcons {
    private const val DIR = "bookmark_icons"
    private const val EDGE = 144

    // Set by the Bookmarks screen while it shows, so an icon that arrives late appears.
    var onChange: (() -> Unit)? = null

    private fun file(context: Context, url: String, end: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, DIR), key + end)
    }

    fun load(context: Context, url: String): Bitmap? {
        val f = file(context, url, ".png")
        return if (f.exists()) BitmapFactory.decodeFile(f.path) else null
    }

    // True when the picture kept is the site's own, not a letter waiting for another look.
    fun isLogo(context: Context, url: String): Boolean = file(context, url, ".png").exists() && file(context, url, ".logo").exists()

    fun wanted(context: Context, url: String): Boolean = !file(context, url, ".png").exists() || file(context, url, ".retry").exists()

    // `picture` is the large icon found, if any; `small` the page's own small one, whose colour a letter tile takes.
    fun keep(context: Context, url: String, picture: Bitmap?, small: Bitmap?, retry: Boolean) {
        if (!Bookmarks.has(context, url)) return
        try {
            val host = Uri.parse(url).host.orEmpty().removePrefix("www.")
            // The letter is the site's, never the page title's.
            val art = HomeShortcut.art(url, Blocker.site(host), picture ?: small, false)
            val tile = Bitmap.createScaledBitmap(HomeShortcut.preview(art), EDGE, EDGE, true)
            File(context.filesDir, DIR).mkdirs()
            file(context, url, ".png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val mark = file(context, url, ".retry")
            if (retry) mark.createNewFile() else mark.delete()
            // Marks a picture that is the site's own, not a letter (DECISIONS.md 364).
            val logo = file(context, url, ".logo")
            if (art.letter) logo.delete() else logo.createNewFile()
            Trace.log("ICON", "bookmark icon kept letter=${art.letter} retry=$retry")
            onChange?.invoke()
        } catch (e: Exception) {
            Trace.log("ICON", "bookmark icon not kept ${e.javaClass.simpleName}")
        }
    }

    fun drop(context: Context, url: String) {
        file(context, url, ".png").delete()
        file(context, url, ".retry").delete()
        file(context, url, ".logo").delete()
    }
}
