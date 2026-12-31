package io.github.g_c_3.ardour

import android.app.DownloadManager
import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
import android.util.Size
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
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

    class Offer(val url: String, val agent: String?, val suggested: String?, val mime: String?, val length: Long, val cookie: String?, val image: Boolean = false, val priv: Boolean = false) {
        val scheme: String get() = url.substringBefore(':', "").lowercase()

        // Host name only, for the card and the trace: a blob address carries its page's host after the colon.
        val host: String get() = try { Uri.parse(if (scheme == "blob") url.removePrefix("blob:") else url).host.orEmpty() } catch (e: Exception) { "" }
        val name: String get() = fileName(this)

        // The folder chosen on the save card, or null for Downloads (DECISIONS.md 372); set on the offer that is saved.
        var folder: Uri? = null

        // The same offer with the name and type the page told (a blob carries neither through the engine).
        fun named(newName: String?, newMime: String?): Offer = Offer(url, agent, newName ?: suggested, newMime ?: mime, length, cookie, image, priv)

        // The same offer from a Shield or Stealth tab: the save is not written to the download list (DECISIONS.md 324).
        fun asPrivate(): Offer = Offer(url, agent, suggested, mime, length, cookie, image, true)
    }

    private class Sink(val uri: Uri, val out: OutputStream, val name: String, var bytes: Long = 0L, var next: Int = 0, var priv: Boolean = false, var folder: Uri? = null)

    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val probeIo = Executors.newSingleThreadExecutor()
    private val mover = Executors.newSingleThreadExecutor()
    private val pictureIo = Executors.newSingleThreadExecutor()
    private const val MAX_PICTURE = 25 * 1024 * 1024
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

    // The saved files, read from the system each time the Downloads screen opens (DECISIONS.md 323); Ardour keeps no list.
    enum class State { DONE, RUNNING, WAITING, PAUSED, FAILED, MOVED }

    class Item(
        val system: Boolean,
        val id: Long,
        val name: String,
        val state: State,
        val bytes: Long,
        val total: Long,
        val host: String,
        val whenMs: Long,
        val mime: String?,
        val url: String?,
        val note: String?,
        val again: Boolean = false,
        // A transfer of Ardour's own downloader (332): its key starts with "t"; `canPause` says the server can carry on a stopped file.
        val transfer: Boolean = false,
        val canPause: Boolean = false,
        val priv: Boolean = false,
        val doc: String? = null, // a file saved to another folder (DECISIONS.md 372)
    ) {
        val key: String get() = (if (doc != null) "f" else if (transfer) "t" else if (system) "s" else "m") + id

        fun from(source: String) = Item(system, id, name, state, bytes, total, source, whenMs, mime, url, note, again, transfer, canPause, priv, doc)

        // Not finished: running, waiting for the system or paused.
        val live: Boolean get() = state == State.RUNNING || state == State.WAITING || state == State.PAUSED
        val extension: String get() = name.substringAfterLast('.', "").uppercase().takeIf { it.length in 1..4 } ?: "FILE"
    }

    // Two sources: the system downloader's own records (https saves) and the media store rows Ardour owns (page-made and `data:` files).
    // A media store row that repeats a system record (same name and size) is left out.
    fun list(context: Context): List<Item> {
        val items = ArrayList<Item>()
        var system = 0
        var sourceFailed = false
        try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.query(DownloadManager.Query())?.use { c ->
                while (c.moveToNext()) {
                    fun text(column: String): String? = c.getColumnIndex(column).takeIf { it >= 0 }?.let { c.getString(it) }
                    fun number(column: String): Long = c.getColumnIndex(column).takeIf { it >= 0 }?.let { c.getLong(it) } ?: 0L
                    val status = number(DownloadManager.COLUMN_STATUS).toInt()
                    val reason = number(DownloadManager.COLUMN_REASON).toInt()
                    val url = text(DownloadManager.COLUMN_URI)
                    val state = when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> State.DONE
                        DownloadManager.STATUS_FAILED -> State.FAILED
                        DownloadManager.STATUS_PAUSED -> State.WAITING
                        else -> State.RUNNING
                    }
                    val note = when (state) {
                        State.FAILED -> "Failed: " + failureText(reason)
                        State.WAITING -> waitingText(reason)
                        else -> null
                    }
                    val host = try { Uri.parse(url ?: "").host.orEmpty() } catch (e: Exception) { "" }
                    items.add(Item(true, number(DownloadManager.COLUMN_ID), text(DownloadManager.COLUMN_TITLE)?.takeIf { it.isNotBlank() } ?: "download", state,
                        number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES), host,
                        number(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP), text(DownloadManager.COLUMN_MEDIA_TYPE), url, note))
                    system++
                }
            }
        } catch (e: Exception) {
            sourceFailed = true
            Trace.log("DOWNLOAD", "list system failed ${e.javaClass.simpleName}")
        }
        var own = 0
        var repeated = 0
        try {
            val columns = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.SIZE, MediaStore.Downloads.MIME_TYPE, MediaStore.Downloads.DATE_ADDED)
            context.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: "download"
                    val size = c.getLong(2)
                    if (items.any { it.system && it.state == State.DONE && it.name == name && it.bytes == size }) {
                        repeated++
                        continue
                    }
                    items.add(Item(false, c.getLong(0), name, State.DONE, size, size, "", c.getLong(4) * 1000L, c.getString(3), null, null))
                    own++
                }
            }
        } catch (e: Exception) {
            sourceFailed = true
            Trace.log("DOWNLOAD", "list own failed ${e.javaClass.simpleName}")
        }
        // Transfers of Ardour's own downloader (332): running, paused or failed; a finished one is a media store row above.
        var transfers = 0
        try {
            for (t in Transfers.snapshot(context)) {
                val state = when (t.phase) {
                    Transfers.Phase.RUNNING -> State.RUNNING
                    Transfers.Phase.PAUSED -> State.PAUSED
                    Transfers.Phase.FAILED -> State.FAILED
                }
                items.add(Item(false, t.id, t.name, state, t.bytes, t.total, t.host, t.startedMs, t.mime, t.url, t.note, false, true, t.canPause, t.priv))
                transfers++
            }
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "list transfers failed ${e.javaClass.simpleName}")
        }
        // The private list (324): a finished file whose file is gone, or whose record the system dropped, shows as moved.
        val recs = DownloadLog.all(context)
        val byKey = recs.associateBy { it.key }
        val merged = ArrayList<Item>()
        val live = HashSet<String>()
        var moved = 0
        for (found in items) {
            live.add(found.key)
            val rec = byKey[found.key]
            // The system's own file list holds no address: where a finished file came from is in the private list.
            val item = if (rec != null && found.host.isEmpty()) found.from(sourceOf(rec.url)) else found
            if (item.state == State.DONE) {
                if (!exists(context, item)) {
                    merged.add(movedItem(item.key, item.name, if (item.total > 0L) item.total else item.bytes, item.host, item.whenMs, item.mime, rec))
                    moved++
                    continue
                }
                if (rec != null && (!rec.finished || rec.size != item.bytes)) {
                    DownloadLog.put(context, DownloadLog.Rec(rec.key, item.name, item.bytes, item.mime ?: rec.mime, rec.url, rec.whenMs, true))
                }
            }
            merged.add(item)
        }
        // Files saved to another folder are in no system list: the private list is where they are known from (372).
        for (rec in recs) {
            val doc = rec.doc ?: continue
            val item = Item(false, rec.key.substring(1).toLongOrNull() ?: continue, rec.name, State.DONE, rec.size, rec.size, sourceOf(rec.url), rec.whenMs, rec.mime, rec.url, null, doc = doc)
            live.add(rec.key)
            if (exists(context, item)) merged.add(item)
            else {
                merged.add(movedItem(rec.key, rec.name, rec.size, item.host, rec.whenMs, rec.mime, rec))
                moved++
            }
        }
        for (rec in recs) {
            if (rec.finished && rec.key !in live) {
                merged.add(movedItem(rec.key, rec.name, rec.size, sourceOf(rec.url), rec.whenMs, rec.mime, rec))
                moved++
            }
        }
        val hidden = DownloadLog.hiddenKeys(context)
        if (hidden.isNotEmpty() && !sourceFailed) DownloadLog.purge(context, merged.mapTo(HashSet()) { it.key })
        val shown = merged.filter { it.key !in hidden }.sortedByDescending { it.whenMs }
        Trace.log("DOWNLOAD", "list system=$system own=$own transfers=$transfers repeated=$repeated moved=$moved hidden=${hidden.size}")
        return shown
    }

    // A recorded save without an address was made by the page itself (304). A file with no record says nothing about its origin.
    private fun sourceOf(url: String?): String = if (url == null) "made by the page" else try { Uri.parse(url).host.orEmpty() } catch (e: Exception) { "" }

    private fun movedItem(key: String, name: String, size: Long, host: String, whenMs: Long, mime: String?, rec: DownloadLog.Rec?): Item {
        val url = rec?.url
        return Item(key.startsWith("s"), key.substring(1).toLongOrNull() ?: -1L, name, State.MOVED, size, size, host, whenMs, mime, url,
            if (rec?.doc != null) "Moved or deleted" else "Moved from Downloads", url != null && url.startsWith("https:"), doc = rec?.doc)
    }

    // False only when the system says the file is not there; when it cannot say, the file counts as there.
    private fun exists(context: Context, item: Item): Boolean {
        val uri = uriOf(context, item) ?: return true
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (e: FileNotFoundException) {
            false
        } catch (e: Exception) {
            true
        }
    }

    private fun failureText(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "not enough space"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "no storage found"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "a file with this name already exists"
        DownloadManager.ERROR_FILE_ERROR -> "the file could not be written"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "the connection broke"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "too many redirects"
        DownloadManager.ERROR_CANNOT_RESUME -> "it could not continue"
        in 100..599 -> "the site answered $reason"
        else -> "the system gave no reason"
    }

    private fun waitingText(reason: Int): String = when (reason) {
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Waiting to retry"
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for the network"
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
        else -> "Paused by the system"
    }

    private fun uriOf(context: Context, item: Item): Uri? = try {
        if (item.doc != null) Uri.parse(item.doc)
        else if (item.system) (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(item.id)
        else ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, item.id)
    } catch (e: Exception) {
        null
    }

    // A small picture of a saved picture or video, for its row (DECISIONS.md 390); null where the phone makes none. Reads the
    // file on the calling thread, so never the screen's, and writes nothing.
    fun preview(context: Context, item: Item, side: Int): Bitmap? {
        val uri = uriOf(context, item) ?: return null
        return try {
            context.contentResolver.loadThumbnail(uri, Size(side * 2, side * 2), null)
        } catch (e: Exception) {
            // The system downloader's own address makes no picture of a video: a frame is read from the file instead.
            val frame = if (FileKind.of(item.name) == FileKind.VIDEO) videoFrame(context, uri, side * 2) else null
            if (frame == null) Trace.log("DOWNLOAD", "no preview system=${item.system} folder=${item.doc != null} ${e.javaClass.simpleName}")
            frame
        }
    }

    private fun videoFrame(context: Context, uri: Uri, side: Int): Bitmap? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, uri)
            reader.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
        } catch (e: Exception) {
            null
        } finally {
            try {
                reader.release()
            } catch (e: Exception) {
                Trace.log("DOWNLOAD", "preview reader not released ${e.javaClass.simpleName}")
            }
        }
    }

    // Opens a finished file in whichever app the system picks; false when there is none or the file is gone.
    fun open(context: Context, item: Item): Boolean {
        val uri = uriOf(context, item) ?: return false
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mime?.takeIf { it.isNotBlank() } ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "open failed ${e.javaClass.simpleName}")
            false
        }
    }

    fun share(context: Context, item: Item): Boolean {
        val uri = uriOf(context, item) ?: return false
        return try {
            val send = Intent(Intent.ACTION_SEND).setType(item.mime?.takeIf { it.isNotBlank() } ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("", uri)
            context.startActivity(Intent.createChooser(send, null))
            true
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "share failed ${e.javaClass.simpleName}")
            false
        }
    }

    // Several saved files in one share; one alone goes as a single file.
    fun shareMany(context: Context, items: List<Item>): Boolean {
        if (items.size == 1) return share(context, items[0])
        val uris = ArrayList<android.net.Uri>()
        for (item in items) uriOf(context, item)?.let { uris.add(it) }
        if (uris.isEmpty()) return false
        return try {
            val kinds = items.map { it.mime?.substringBefore('/')?.takeIf { kind -> kind.isNotBlank() } ?: "*" }.distinct()
            val type = if (kinds.size == 1 && kinds[0] != "*") "${kinds[0]}/*" else "*/*"
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            context.startActivity(Intent.createChooser(send, null))
            true
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "share of ${uris.size} failed ${e.javaClass.simpleName}")
            false
        }
    }

    // Cancels a running download or deletes a finished or failed one, with its file (the system downloader's remove cancels, drops the
    // record and, from memory of its documentation, deletes the file: the first trace line after a delete shows whether it is gone).
    fun remove(context: Context, item: Item): Boolean {
        if (!item.transfer) return removeFile(context, item)
        val gone = Transfers.cancel(context, item.id)
        DownloadLog.remove(context, item.key)
        return gone
    }

    private fun removeFile(context: Context, item: Item): Boolean = try {
        val moved = item.state == State.MOVED
        val done = if (moved && item.doc != null) false
        else if (item.doc != null) DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(item.doc))
        else if (item.system) (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(item.id) > 0
        else if (moved) false
        else context.contentResolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, item.id), null, null) > 0
        Trace.log("DOWNLOAD", "removed system=${item.system} moved=$moved done=$done")
        if (done || moved) DownloadLog.remove(context, item.key)
        done || moved
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "remove failed ${e.javaClass.simpleName}")
        false
    }

    // A failed https download again from the start, at the same address: the old record goes first (it could take the new file's name
    // with it), the cookie and user agent are read fresh by the caller (DECISIONS.md 323).
    fun retry(context: Context, item: Item, agent: String?, cookie: String?): Boolean {
        // A download the list never recorded came from a Shield or Stealth tab and stays unrecorded.
        val offer = Offer(item.url ?: return false, agent, item.name, item.mime, -1L, cookie, false, if (item.transfer) item.priv else DownloadLog.find(context, item.key) == null)
        if (offer.scheme != "https" || offer.host.isEmpty()) return false
        if (!remove(context, item) && item.state != State.MOVED) return false
        Trace.log("DOWNLOAD", "retry cookie=${!cookie.isNullOrBlank()}")
        return start(context, offer)
    }

    // Pause and resume a transfer of Ardour's own downloader (332).
    fun pause(context: Context, item: Item) = Transfers.pause(context, item.id)

    fun resume(context: Context, item: Item, agent: String?, cookie: String?): Boolean = Transfers.resume(context, item.id, agent, cookie)

    fun hide(context: Context, items: List<Item>) = DownloadLog.hide(context, items.map { it.key })

    fun unhide(context: Context, keys: List<String>) = DownloadLog.unhide(context, keys)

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

    // The picture itself, for View, Copy and Share on the long-press sheet (DECISIONS.md 391): the request a save would send, only
    // after a tap. https only, redirects included; `done` runs on the main thread with null when no picture came.
    fun fetchPicture(o: Offer, done: (ByteArray?, String) -> Unit) {
        pictureIo.execute {
            var bytes: ByteArray? = null
            var type = ""
            var code = -1
            try {
                var target = URL(o.url)
                for (hop in 0..4) {
                    if (target.protocol != "https") break
                    val c = target.openConnection() as HttpURLConnection
                    var next: URL? = null
                    try {
                        c.connectTimeout = 10000
                        c.readTimeout = 15000
                        c.instanceFollowRedirects = false
                        o.agent?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("User-Agent", it) }
                        if (target.host == Uri.parse(o.url).host) o.cookie?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Cookie", it) }
                        code = c.responseCode
                        if (code in 301..308 && code != 304 && code != 305 && code != 306) {
                            next = c.getHeaderField("Location")?.let { URL(target, it) }
                        } else if (code == 200) {
                            type = c.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                            if (type.startsWith("image/")) bytes = c.inputStream.use { input ->
                                val out = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(16 * 1024)
                                while (out.size() <= MAX_PICTURE) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                }
                                if (out.size() in 1..MAX_PICTURE) out.toByteArray() else null
                            }
                        }
                    } finally {
                        c.disconnect()
                    }
                    target = next ?: break
                }
            } catch (e: Exception) {
                bytes = null
                Trace.log("PICTURE", "fetch failed ${e.javaClass.simpleName}")
            }
            Trace.log("PICTURE", "fetch code=$code type=${type.ifEmpty { "none" }} bytes=${bytes?.size ?: -1}")
            main.post { done(bytes, type) }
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
        return Offer(o.url, o.agent, imageName(o, disposition, t), t, if (length > 0L) length else o.length, o.cookie, o.image, o.priv)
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
        val ext = clean.substringAfterLast('.', "").let { if (it.isEmpty() || it.length > 8) "" else ".$it" }
        return if (clean.length <= 120) clean.ifEmpty { "download" } else clean.take(120 - ext.length) + ext
    }

    // The type a file is entered under in the media store. When it disagrees with the name's extension the store keeps the
    // extension as part of the name and numbers a repeat after it ("a.zip (1)"), so the extension decides: "a (1).zip".
    fun storeType(name: String, told: String?): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = if (ext.isEmpty()) told?.takeIf { it.isNotBlank() } else EngineAdapter.typeOfExtension(ext)
        return type ?: "application/octet-stream"
    }

    private fun mimeOf(o: Offer): String = o.mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"

    // The name itself when Downloads holds no file of it, else the first free numbered one, as the media store numbers: "a (1).zip"
    // (DECISIONS.md 371). Asking whether a path exists needs no permission; whether it answers for another app's file is read from
    // published research, not tried. A download still running is counted too.
    @Suppress("DEPRECATION")
    fun freeName(context: Context, name: String, inFolder: Set<String>? = null): String {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val running = try {
            Transfers.snapshot(context).filter { it.phase != Transfers.Phase.FAILED }.mapTo(HashSet()) { it.name }
        } catch (e: Exception) {
            HashSet<String>()
        }
        fun taken(candidate: String) = candidate in running || (inFolder?.contains(candidate) ?: File(folder, candidate).exists())
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ending = if (dot > 0) name.substring(dot) else ""
        for (n in 1..999) {
            val candidate = "$stem ($n)$ending"
            if (!taken(candidate)) return candidate
        }
        return name
    }

    // Where a finished file ends up, and its line in the private list: in the chosen folder, or else where it is, in Downloads.
    // Gives the words for the notice. Runs off the main thread (DECISIONS.md 372).
    fun place(context: Context, media: Uri, asked: String, size: Long, mime: String?, url: String?, priv: Boolean, folder: Uri?): Pair<String, String> {
        val name = storedName(context, media, asked)
        if (folder != null) {
            val placed = SaveFolder.move(context, media, name, storeType(name, mime), folder)
            if (placed != null) {
                val now = System.currentTimeMillis()
                if (!priv) DownloadLog.put(context, DownloadLog.Rec("f$now", placed.name, size, mime, url, now, true, placed.doc.toString()))
                return placed.name to "Saved ${placed.name} to ${SaveFolder.label(context, folder) ?: "your folder"}"
            }
        }
        if (!priv) {
            try { DownloadLog.put(context, DownloadLog.Rec("m" + ContentUris.parseId(media), name, size, mime, url, System.currentTimeMillis(), true)) } catch (e: Exception) { Trace.log("DOWNLOAD", "log failed ${e.javaClass.simpleName}") }
        }
        return name to if (folder == null) "Saved $name to Downloads" else "Saved $name to Downloads: your folder could not be written"
    }

    // The name the media store really gave a finished file; `asked` when it cannot say.
    fun storedName(context: Context, uri: Uri, asked: String): String {
        val name = try {
            context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        Trace.log("DOWNLOAD", "stored name read=${name != null} changed=${name != null && name != asked}")
        return name?.takeIf { it.isNotBlank() } ?: asked
    }

    // An https file goes to Ardour's own downloader (332), which can pause; if that cannot take it, to the system's downloader.
    fun start(context: Context, o: Offer): Boolean = try {
        Transfers.start(context, o) || startSystem(context, o)
    } catch (e: Exception) {
        Trace.log("DOWNLOAD", "transfer start failed ${e.javaClass.simpleName}")
        startSystem(context, o)
    }

    // Hands an https file to the system downloader; its own notification shows progress and the end. True when it accepted the request.
    private fun startSystem(context: Context, o: Offer): Boolean = try {
        val request = DownloadManager.Request(Uri.parse(o.url))
            .setTitle(o.name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, o.name)
        o.mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }?.let { request.setMimeType(it) }
        o.agent?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("User-Agent", it) }
        o.cookie?.takeIf { it.isNotBlank() }?.let { request.addRequestHeader("Cookie", it) }
        val id = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        Trace.log("DOWNLOAD", "enqueued id=$id")
        if (!o.priv) DownloadLog.put(context, DownloadLog.Rec("s$id", o.name, -1L, o.mime, o.url, System.currentTimeMillis(), false))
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
        s.priv = o.priv
        s.folder = o.folder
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
                s.priv = o.priv
                s.folder = o.folder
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
            put(MediaStore.Downloads.MIME_TYPE, storeType(name, mime))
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
        // Off the writing thread's lock: a move to another folder copies the whole file.
        mover.execute {
            val said = place(context, s.uri, s.name, s.bytes, null, null, s.priv, s.folder).second
            main.post { onResult?.invoke(said) }
        }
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
