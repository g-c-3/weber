package io.github.g_c_3.ardour

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment

// Saving a file a page offers (DECISIONS.md 302). The engine reports the offer (`DownloadListener`); the screen asks the owner
// and the system's own downloader (`DownloadManager`) fetches an https address into the public Downloads folder, with the user
// agent and the cookie the page's own profile holds for that one address. Needs no storage permission (target 29 and newer).
// Files a page makes itself (`blob:`, `data:`) and http addresses are not saved yet: the owner gets a notice and the trace a line.
object Downloads {
    // `suggested` is the engine adapter's guess at the file name (from the address, the page's content disposition and the type).
    class Offer(val url: String, val agent: String?, val suggested: String?, val mime: String?, val length: Long, val cookie: String?) {
        val scheme: String get() = url.substringBefore(':', "").lowercase()

        // Host name only, for the card and the trace: a blob address carries its page's host after the colon.
        val host: String get() = try { Uri.parse(if (scheme == "blob") url.removePrefix("blob:") else url).host.orEmpty() } catch (e: Exception) { "" }
        val name: String get() = fileName(this)
    }

    // Why an offer is not saved, in words for the owner; null when it can be.
    fun refusal(o: Offer): String? = when {
        o.scheme == "https" && o.host.isNotEmpty() -> null
        o.scheme == "blob" || o.scheme == "data" -> "This page makes the file itself. Ardour cannot save that kind yet."
        o.scheme == "http" -> "Not saved: the link is not secure (http)."
        else -> "This kind of file link cannot be saved."
    }

    fun sizeText(length: Long): String = when {
        length <= 0L -> "size not told"
        length < 1024L * 1024L -> "${maxOf(1L, length / 1024L)} KB"
        else -> "%.1f MB".format(length / (1024.0 * 1024.0))
    }

    private fun fileName(o: Offer): String {
        val clean = (o.suggested ?: "").substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f<>:\"|?*]"), "_").trim().trimStart('.')
        return clean.ifEmpty { "download" }.take(120)
    }

    // Hands the file to the system downloader; its own notification shows progress and the end. True when it accepted the request.
    fun start(context: Context, o: Offer): Boolean = try {
        val request = DownloadManager.Request(Uri.parse(o.url))
            .setTitle(o.name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, o.name)
        o.mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }?.let { request.setMimeType(it) }
        o.agent?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("User-Agent", it) }
        o.cookie?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("Cookie", it) }
        val id = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        Trace.log("DOWNLOAD", "enqueued id=$id")
        true
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "enqueue failed ${e.javaClass.simpleName}")
        false
    }
}
