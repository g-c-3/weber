package io.github.g_c_3.ardour

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

// Saving an https file with Ardour's own downloader (DECISIONS.md 332): it can pause and carry on from where it stopped, which the
// system's downloader cannot. The file is written into the Downloads collection of the media store as a pending entry (hidden from
// other apps until it is whole). `DownloadService` keeps the app alive and shows the notification. A transfer from a normal tab is
// noted in a private file so it can be resumed after the app was closed; one from a Shield or Stealth tab lives in memory only.
object Transfers {
    enum class Phase { RUNNING, PAUSED, FAILED }

    class T(val id: Long, val url: String, val name: String, val mime: String?, var agent: String?, val priv: Boolean) {
        val host: String = try { Uri.parse(url).host.orEmpty() } catch (e: Exception) { "" }
        val startedMs: Long = System.currentTimeMillis()
        @Volatile var phase = Phase.RUNNING
        @Volatile var bytes = 0L
        @Volatile var total = -1L
        @Volatile var mediaId = -1L
        @Volatile var validator: String? = null
        @Volatile var canPause = false
        @Volatile var note: String? = null
        @Volatile var cookie: String? = null
        @Volatile var want = RUN
        @Volatile var conn: HttpURLConnection? = null
        @Volatile var done = false
        @Volatile var folder: Uri? = null // where the finished file is moved to, or null for Downloads (DECISIONS.md 372)
    }

    private const val RUN = 0
    private const val PAUSE = 1
    private const val CANCEL = 2
    private const val FILE = "transfers.json"
    private const val ORPHANS = "transfers_orphans"

    private val all = LinkedHashMap<Long, T>()
    private val pool = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())
    private var loaded = false
    private var nextId = System.currentTimeMillis()

    // The transfers on show: running, paused and failed ones (a finished one has become a file in Downloads).
    @Synchronized
    fun snapshot(context: Context): List<T> {
        ready(context.applicationContext)
        return all.values.filter { !it.done }
    }

    @Synchronized
    fun running(): Int = all.values.count { !it.done && it.phase == Phase.RUNNING }

    // True when the transfer was set going; false hands the file back to the system's downloader.
    @Synchronized
    fun start(context: Context, o: Downloads.Offer): Boolean {
        if (o.scheme != "https" || o.host.isEmpty()) return false
        val app = context.applicationContext
        ready(app)
        val t = T(++nextId, o.url, o.name, o.mime?.takeIf { it.isNotBlank() }, o.agent, o.priv)
        t.cookie = o.cookie
        t.folder = o.folder
        if (o.length > 0L) t.total = o.length
        all[t.id] = t
        Trace.log("DOWNLOAD", "transfer start priv=${o.priv} cookie=${!o.cookie.isNullOrBlank()}")
        launch(app, t)
        return true
    }

    @Synchronized
    fun pause(context: Context, id: Long) {
        val t = all[id] ?: return
        if (t.phase == Phase.RUNNING && t.canPause && !t.done) {
            t.want = PAUSE
            interrupt(t)
        }
    }

    @Synchronized
    fun pauseAll(context: Context) {
        for (t in all.values) if (!t.done && t.phase == Phase.RUNNING && t.canPause) {
            t.want = PAUSE
            interrupt(t)
        }
    }

    // A paused transfer carries on from the bytes it holds. A normal tab's transfer read back after the app was closed has no
    // cookie: the caller gives the one the main profile holds now. A private transfer never takes it.
    @Synchronized
    fun resume(context: Context, id: Long, agent: String?, cookie: String?): Boolean {
        val app = context.applicationContext
        ready(app)
        val t = all[id] ?: return false
        if (t.done || t.phase != Phase.PAUSED) return false
        if (t.agent == null) t.agent = agent
        if (t.cookie == null && !t.priv) t.cookie = cookie
        Trace.log("DOWNLOAD", "transfer resume bytes=${t.bytes}")
        launch(app, t)
        return true
    }

    // Stops a running transfer, or forgets a paused or failed one, and removes what was saved of it.
    @Synchronized
    fun cancel(context: Context, id: Long): Boolean {
        val app = context.applicationContext
        ready(app)
        val t = all[id] ?: return false
        if (t.phase == Phase.RUNNING && !t.done) {
            t.want = CANCEL
            interrupt(t)
        } else {
            drop(app, t)
        }
        return true
    }

    // Closes the connection from another thread so a blocked read ends at once.
    private fun interrupt(t: T) {
        pool.execute { try { t.conn?.disconnect() } catch (e: Exception) { /* already closed */ } }
    }

    private fun launch(app: Context, t: T) {
        t.want = RUN
        t.phase = Phase.RUNNING
        t.note = null
        DownloadService.ensure(app)
        DownloadService.showPaused(app)
        pool.execute {
            try {
                transfer(app, t)
            } catch (e: Exception) {
                fail(app, t, "something went wrong (${e.javaClass.simpleName})")
            }
        }
    }

    private fun transfer(app: Context, t: T) {
        val resolver = app.contentResolver
        if (t.mediaId < 0L) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, t.name)
                put(MediaStore.Downloads.MIME_TYPE, Downloads.storeType(t.name, t.mime))
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val made = try { resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) } catch (e: Exception) { null }
            if (made == null) {
                fail(app, t, "Downloads could not be opened")
                return
            }
            t.mediaId = ContentUris.parseId(made)
            if (t.priv) orphan(app, t.mediaId, true)
        }
        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, t.mediaId)
        // The file's own size is the truth about where to carry on.
        if (t.bytes > 0L) t.bytes = fileSize(app, uri).coerceAtLeast(0L)
        persist(app)
        var offset = t.bytes
        for (attempt in 0..1) {
            val c = try {
                connect(t, offset)
            } catch (e: IOException) {
                stopped(app, t, "the connection broke")
                return
            }
            t.conn = c
            try {
                val code = c.responseCode
                var start = offset
                var again = false
                if (offset > 0L && code == 206) {
                    val range = c.getHeaderField("Content-Range").orEmpty()
                    val from = range.substringAfter("bytes ", "").substringBefore('-').trim().toLongOrNull()
                    if (from != offset) {
                        again = true
                    } else {
                        t.total = range.substringAfterLast('/').toLongOrNull()?.takeIf { it > 0L } ?: t.total
                    }
                } else if (offset > 0L && code == 416) {
                    if (t.total in 1L..offset) {
                        complete(app, t, uri)
                        return
                    }
                    again = true
                } else if (code == 200) {
                    if (offset > 0L) Trace.log("DOWNLOAD", "transfer range ignored")
                    start = 0L
                    t.total = c.contentLengthLong
                    val tag = c.getHeaderField("ETag")?.takeIf { !it.startsWith("W/") }
                    t.validator = tag ?: c.getHeaderField("Last-Modified")
                    t.canPause = c.getHeaderField("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true && t.total > 0L
                } else {
                    fail(app, t, "the site answered $code")
                    return
                }
                if (again) {
                    offset = 0L
                    t.bytes = 0L
                    continue
                }
                Trace.log("DOWNLOAD", "transfer answer code=$code start=$start total=${t.total} pause=${t.canPause} disposition=${FileNames.shape(c.getHeaderField("Content-Disposition"))}")
                copy(app, t, c, uri, start)
                return
            } catch (e: IOException) {
                stopped(app, t, "the connection broke")
                return
            } finally {
                t.conn = null
                try { c.disconnect() } catch (e: Exception) { /* already closed */ }
            }
        }
        fail(app, t, "the server did not continue the file")
    }

    // Redirects are followed by hand, to https only (at most four); the cookie goes only to the offer's own host. Ask for the file
    // as it is (no gzip), so the bytes counted are the bytes written.
    private fun connect(t: T, offset: Long): HttpURLConnection {
        var target = URL(t.url)
        val home = target.host
        for (hop in 0..4) {
            val c = target.openConnection() as HttpURLConnection
            t.conn = c
            c.requestMethod = "GET"
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept-Encoding", "identity")
            t.agent?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("User-Agent", it) }
            if (target.host == home) t.cookie?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Cookie", it) }
            if (offset > 0L) {
                c.setRequestProperty("Range", "bytes=$offset-")
                t.validator?.let { c.setRequestProperty("If-Range", it) }
            }
            val code = c.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val next = c.getHeaderField("Location")?.let { URL(target, it) }
                c.disconnect()
                if (next == null || next.protocol != "https") throw IOException("redirect")
                target = next
                continue
            }
            return c
        }
        throw IOException("too many redirects")
    }

    private fun copy(app: Context, t: T, c: HttpURLConnection, uri: Uri, start: Long) {
        var failure: Exception? = null
        var diskFailed = false
        var ended = false
        try {
            val pfd = app.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("Downloads could not be opened")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                val channel = out.channel
                if (start == 0L) channel.truncate(0L)
                channel.position(start)
                t.bytes = start
                val input = c.inputStream
                val buffer = ByteArray(32 * 1024)
                var saved = SystemClock.elapsedRealtime()
                while (t.want == RUN) {
                    val n = input.read(buffer)
                    if (n < 0) {
                        ended = true
                        break
                    }
                    try {
                        out.write(buffer, 0, n)
                    } catch (e: IOException) {
                        diskFailed = true
                        throw e
                    }
                    t.bytes += n
                    val now = SystemClock.elapsedRealtime()
                    if (now - saved > 2000L) {
                        saved = now
                        persist(app)
                    }
                }
                out.flush()
            }
        } catch (e: Exception) {
            failure = e
        }
        when {
            t.want == CANCEL -> drop(app, t)
            t.want == PAUSE -> paused(app, t, null)
            diskFailed -> fail(app, t, "the file could not be written (is there space?)")
            failure != null -> stopped(app, t, "the connection broke")
            ended && t.total > 0L && t.bytes != t.total -> stopped(app, t, "the file ended early")
            ended -> complete(app, t, uri)
            else -> fail(app, t, "the download stopped")
        }
    }

    // The connection ended without the owner asking: a transfer that can carry on waits for a tap on Resume, else it failed.
    private fun stopped(app: Context, t: T, why: String) {
        when {
            t.want == CANCEL -> drop(app, t)
            t.want == PAUSE -> paused(app, t, null)
            t.canPause && t.bytes > 0L -> paused(app, t, "Stopped: $why. Tap Resume.")
            else -> fail(app, t, why)
        }
    }

    private fun paused(app: Context, t: T, note: String?) {
        t.note = note
        t.phase = Phase.PAUSED
        Trace.log("DOWNLOAD", "transfer paused bytes=${t.bytes} total=${t.total}")
        persist(app)
        DownloadService.showPaused(app)
    }

    private fun complete(app: Context, t: T, uri: Uri) {
        try {
            app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            fail(app, t, "the file could not be finished")
            return
        }
        if (t.priv) orphan(app, t.mediaId, false)
        val (name, said) = Downloads.place(app, uri, t.name, t.bytes, t.mime, t.url, t.priv, t.folder)
        t.done = true
        synchronized(this) { all.remove(t.id) }
        persist(app)
        Trace.log("DOWNLOAD", "transfer done bytes=${t.bytes}")
        DownloadService.finished(app, name, t.priv, true)
        tell(said)
    }

    private fun fail(app: Context, t: T, why: String) {
        Trace.log("DOWNLOAD", "transfer failed $why")
        deleteRow(app, t)
        t.phase = Phase.FAILED
        t.note = "Failed: $why"
        t.canPause = false
        persist(app)
        DownloadService.finished(app, t.name, t.priv, false)
        tell("Not saved: $why")
    }

    // The owner cancelled, or removed a paused or failed one: the entry and what was saved of it go.
    private fun drop(app: Context, t: T) {
        deleteRow(app, t)
        t.done = true
        synchronized(this) { all.remove(t.id) }
        DownloadLog.remove(app, "t${t.id}")
        persist(app)
        DownloadService.showPaused(app)
        Trace.log("DOWNLOAD", "transfer cancelled")
    }

    private fun deleteRow(app: Context, t: T) {
        if (t.mediaId < 0L) return
        try { app.contentResolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, t.mediaId), null, null) } catch (e: Exception) { /* gone */ }
        if (t.priv) orphan(app, t.mediaId, false)
        t.mediaId = -1L
    }

    private fun tell(text: String) = main.post { Downloads.onResult?.invoke(text) }

    private fun fileSize(app: Context, uri: Uri): Long = try {
        app.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
    } catch (e: Exception) {
        -1L
    }

    // A private transfer is never written to the private file; if the app dies, its half file would stay as a hidden entry. The
    // numbers of such entries (no names, no addresses) are kept so the next run can delete them.
    private fun orphan(app: Context, id: Long, add: Boolean) {
        val prefs = app.getSharedPreferences(ORPHANS, Context.MODE_PRIVATE)
        val set = HashSet(prefs.getStringSet("ids", emptySet()) ?: emptySet())
        if (if (add) set.add(id.toString()) else set.remove(id.toString())) prefs.edit().putStringSet("ids", set).apply()
    }

    // On first use in an app run: deletes the half files of private transfers the last run left, then reads back the transfers noted
    // in the private file as paused ones.
    private fun ready(app: Context) {
        if (loaded) return
        loaded = true
        try {
            val prefs = app.getSharedPreferences(ORPHANS, Context.MODE_PRIVATE)
            for (id in prefs.getStringSet("ids", emptySet()) ?: emptySet()) {
                val n = id.toLongOrNull() ?: continue
                try { app.contentResolver.delete(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, n), null, null) } catch (e: Exception) { /* gone */ }
            }
            prefs.edit().clear().apply()
            val file = File(app.filesDir, FILE)
            if (!file.exists()) return
            val list = JSONArray(file.readText())
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val media = o.getLong("m")
                val size = fileSize(app, ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, media))
                if (size <= 0L) continue
                val t = T(o.getLong("i"), o.getString("u"), o.getString("n"), o.optString("t").ifEmpty { null }, null, false)
                t.mediaId = media
                t.folder = o.optString("d").ifEmpty { null }?.let { Uri.parse(it) }
                t.bytes = size
                t.total = o.optLong("s", -1L)
                t.validator = o.optString("v").ifEmpty { null }
                t.canPause = true
                t.phase = Phase.PAUSED
                t.note = "Stopped when Ardour closed. Tap Resume."
                all[t.id] = t
                if (t.id > nextId) nextId = t.id
            }
            Trace.log("DOWNLOAD", "transfers read back=${all.size}")
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "transfers unreadable ${e.javaClass.simpleName}")
        }
    }

    // The private file: only transfers from normal tabs that can carry on (address, name, type, size, tag, media number).
    @Synchronized
    private fun persist(app: Context) {
        try {
            val a = JSONArray()
            for (t in all.values) {
                if (t.priv || t.done || t.phase == Phase.FAILED || !t.canPause || t.mediaId < 0L || t.bytes <= 0L) continue
                a.put(JSONObject().put("i", t.id).put("u", t.url).put("n", t.name).put("t", t.mime ?: "").put("s", t.total).put("v", t.validator ?: "").put("m", t.mediaId).put("d", t.folder?.toString() ?: ""))
            }
            val target = File(app.filesDir, FILE)
            if (a.length() == 0) {
                if (target.exists()) target.delete()
                return
            }
            val temp = File(app.filesDir, "$FILE.tmp")
            temp.writeText(a.toString())
            if (!temp.renameTo(target)) {
                target.writeText(a.toString())
                temp.delete()
            }
        } catch (e: Exception) {
            Trace.log("DOWNLOAD", "transfers save failed ${e.javaClass.simpleName}")
        }
    }
}
