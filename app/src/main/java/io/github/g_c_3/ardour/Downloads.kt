package io.github.g_c_3.ardour

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors

// Saving a file a page offers (DECISIONS.md 302, 303). The engine reports the offer (`DownloadListener`); the screen asks the owner.
// An https address goes to the system's own downloader (`DownloadManager`) with the user agent and the cookie the page's own profile
// holds for that one address. A `data:` address is decoded here. A `blob:` file exists only inside the page: the page-bridge script
// reads it and sends it here in pieces (WebBridge, 216). Files are written into the Downloads collection of the media store (an
// insert with a pending flag; needs no storage permission, target 29 and newer). Never sent anywhere by Ardour.
object Downloads {
    private const val MAX_BYTES = 100L * 1024L * 1024L

    // The file extension of each picture type a server names (322); another type keeps the name as it is.
    private val IMAGE_EXT = mapOf(
        "image/jpeg" to "jpg", "image/png" to "png", "image/gif" to "gif", "image/webp" to "webp", "image/avif" to "avif",
        "image/bmp" to "bmp", "image/svg+xml" to "svg", "image/heic" to "heic", "image/x-icon" to "ico", "image/vnd.microsoft.icon" to "ico",
    )

    class Offer(val url: String, val agent: String?, val suggested: String?, val mime: String?, val length: Long, val cookie: String?, val image: Boolean = false) {
        val scheme: String get() = url.substringBefore(':', "").lowercase()

        // Host name only, for the card and the trace: a blob address carries its page's host after the colon.
        val host: String get() = try { Uri.parse(if (scheme == "blob") url.removePrefix("blob:") else url).host.orEmpty() } catch (e: Exception) { "" }
        val name: String get() = fileName(this)

        // The same offer with the name and type the page told (a blob carries neither through the engine).
        fun named(newName: String?, newMime: String?): Offer = Offer(url, agent, newName ?: suggested, newMime ?: mime, length, cookie, image)
    }

    private class Sink(val uri: Uri, val out: OutputStream, val name: String, var bytes: Long = 0L, var next: Int = 0)

    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val probeIo = Executors.newSingleThreadExecutor()
    private var sink: Sink? = null
    private var token: String? = null
    private var expectHost: String? = null

    // Set by the browser screen: shows a result in words as a notice.
    var onResult: ((String) -> Unit)? = null

    // Why an offer is not saved, in words for the owner; null when it can be.
    fun refusal(o: Offer): String? = when {
        o.scheme == "https" && o.host.isNotEmpty() -> null
        o.scheme == "blob" && o.url.startsWith("blob:https://") && o.host.isNotEmpty() -> null
        o.scheme == "data" && o.url.contains(',') -> null
        o.scheme == "http" -> "Not saved: the link is not secure (http)."
        else -> "This kind of file link cannot be saved."
    }

    fun sizeText(length: Long): String = when {
        length <= 0L -> "size not told"
        length < 1024L * 1024L -> "${maxOf(1L, length / 1024L)} KB"
        else -> "%.1f MB".format(length / (1024.0 * 1024.0))
    }

    // What the server says about an https picture, asked before the card (DECISIONS.md 322): one headers-only request (HEAD; where the
    // server refuses it, a GET of the first byte) to the offer's own address, with the user agent and the cookie the save would send.
    // `done` runs on the main thread with the offer improved (name, type, size), or unchanged when nothing was learned.
    fun probe(o: Offer, done: (Offer) -> Unit) {
        if (o.scheme != "https" || o.host.isEmpty()) {
            done(o)
            return
        }
        probeIo.execute {
            val result = try {
                ask(o)
            } catch (e: Exception) {
                Trace.log("DOWNLOAD", "probe failed ${e.javaClass.simpleName}")
                o
            }
            main.post { done(result) }
        }
    }

    // Redirects are followed by hand, to https only (at most four); the cookie goes only to the offer's own host.
    private fun ask(o: Offer): Offer {
        var code = -1
        var type: String? = null
        var disposition: String? = null
        var length = -1L
        for (method in arrayOf("HEAD", "GET")) {
            var target = URL(o.url)
            for (hop in 0..4) {
                val c = target.openConnection() as HttpURLConnection
                var next: URL? = null
                try {
                    c.requestMethod = method
                    c.connectTimeout = 6000
                    c.readTimeout = 6000
                    c.instanceFollowRedirects = false
                    o.agent?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("User-Agent", it) }
                    if (target.host == Uri.parse(o.url).host) o.cookie?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Cookie", it) }
                    if (method == "GET") c.setRequestProperty("Range", "bytes=0-0")
                    code = c.responseCode
                    if (code in 301..308 && code != 304 && code != 305 && code != 306) {
                        next = c.getHeaderField("Location")?.let { URL(target, it) }
                    } else if (code in 200..299) {
                        type = c.contentType?.substringBefore(';')?.trim()?.lowercase()
                        disposition = c.getHeaderField("Content-Disposition")
                        length = if (code == 206) c.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L else c.contentLengthLong
                    }
                } finally {
                    c.disconnect()
                }
                if (next != null && next.protocol == "https") target = next else break
            }
            if (code in 200..299) break
        }
        Trace.log("DOWNLOAD", "probe code=$code type=${type ?: "none"} length=$length")
        // A page or an error body instead of a picture: the engine's own guess stays.
        val t = type?.takeIf { code in 200..299 && it.startsWith("image/") } ?: return o
        return Offer(o.url, o.agent, imageName(o, disposition, t), t, if (length > 0L) length else o.length, o.cookie, o.image)
    }

    // The server's file name when it sent one, else the address's last part (or "image"), with the extension its type gives.
    private fun imageName(o: Offer, disposition: String?, type: String): String {
        val given = disposition?.let { Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }?.let { Uri.decode(it) }
        val last = try { Uri.parse(o.url).lastPathSegment } catch (e: Exception) { null }
        var name = (given ?: last)?.takeIf { it.length >= 3 } ?: "image"
        val ext = IMAGE_EXT[type]
        if (ext != null) {
            val own = name.substringAfterLast('.', "").lowercase()
            val same = own == ext || (ext == "jpg" && own == "jpeg")
            if (!same) name = "$name.$ext"
        }
        return name
    }

    private fun fileName(o: Offer): String {
        val clean = (o.suggested ?: "").substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f<>:\"|?*]"), "_").trim().trimStart('.')
        return clean.ifEmpty { "download" }.take(120)
    }

    private fun mimeOf(o: Offer): String = o.mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"

    // Hands an https file to the system downloader; its own notification shows progress and the end. True when it accepted the request.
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

    // A page-made file (blob): opens the target and returns a one-time token, or null. The screen then asks the page for the file
    // (EngineAdapter.blobSend) with this token; pieces come back through `chunk`.
    fun startBlob(context: Context, o: Offer): String? = synchronized(lock) {
        closeAndDelete(context)
        val s = open(context, o.name, mimeOf(o)) ?: return@synchronized null
        val t = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sink = s
        token = t
        expectHost = o.host
        Trace.log("DOWNLOAD", "blob started")
        t
    }

    // A piece from the page (message type "save"): accepted only with the token, from the offer's host and in order.
    fun chunk(context: Context, o: JSONObject, origin: Uri) {
        val data = o.optString("d")
        val k = o.optString("k")
        val err = o.optString("e")
        val last = o.optBoolean("l")
        val index = o.optInt("i", -1)
        val host = origin.host
        io.execute {
            synchronized(lock) {
                val s = sink ?: return@execute
                if (k.isEmpty() || k != token || host != expectHost) return@execute
                if (err.isNotEmpty()) {
                    fail(context, "the page could not hand over the file ($err)")
                    return@execute
                }
                if (index != s.next) {
                    fail(context, "the pieces arrived out of order")
                    return@execute
                }
                try {
                    val bytes = Base64.decode(data, Base64.DEFAULT)
                    s.bytes += bytes.size
                    if (s.bytes > MAX_BYTES) {
                        fail(context, "the file is over 100 MB")
                        return@execute
                    }
                    s.out.write(bytes)
                    s.next++
                    if (last) finish(context, s)
                } catch (e: Exception) {
                    fail(context, "writing failed")
                }
            }
        }
    }

    // A `data:` file: decoded and written here. True when the address could be read; the result comes as a notice.
    fun saveData(context: Context, o: Offer): Boolean {
        val comma = o.url.indexOf(',')
        if (comma < 0) return false
        val meta = o.url.substring(5, comma)
        val payload = o.url.substring(comma + 1)
        val base64 = meta.endsWith(";base64", ignoreCase = true)
        val mime = meta.substringBefore(';').ifBlank { "text/plain" }
        io.execute {
            synchronized(lock) {
                closeAndDelete(context)
                val s = open(context, o.name, mime)
                if (s == null) {
                    main.post { onResult?.invoke("Not saved: Downloads could not be opened") }
                    return@execute
                }
                sink = s
                try {
                    val bytes = if (base64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
                    if (bytes.size > MAX_BYTES) {
                        fail(context, "the file is over 100 MB")
                        return@execute
                    }
                    s.bytes = bytes.size.toLong()
                    s.out.write(bytes)
                    finish(context, s)
                } catch (e: Exception) {
                    fail(context, "the data could not be read")
                }
            }
        }
        return true
    }

    private fun open(context: Context, name: String, mime: String): Sink? = try {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        val out = uri?.let { resolver.openOutputStream(it) }
        if (uri != null && out != null) {
            Sink(uri, out, name)
        } else {
            if (uri != null) resolver.delete(uri, null, null)
            null
        }
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "open failed ${e.javaClass.simpleName}")
        null
    }

    private fun finish(context: Context, s: Sink) {
        s.out.flush()
        s.out.close()
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        context.contentResolver.update(s.uri, values, null, null)
        sink = null
        token = null
        expectHost = null
        Trace.log("DOWNLOAD", "done bytes=${s.bytes}")
        main.post { onResult?.invoke("Saved ${s.name} to Downloads") }
    }

    private fun fail(context: Context, why: String) {
        Trace.log("DOWNLOAD", "failed $why")
        closeAndDelete(context)
        main.post { onResult?.invoke("Not saved: $why") }
    }

    private fun closeAndDelete(context: Context) {
        val s = sink ?: return
        try { s.out.close() } catch (e: Exception) { /* already closed */ }
        try { context.contentResolver.delete(s.uri, null, null) } catch (e: Exception) { /* gone */ }
        sink = null
        token = null
        expectHost = null
    }
}
