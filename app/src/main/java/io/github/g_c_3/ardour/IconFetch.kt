package io.github.g_c_3.ardour

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

// The large page icon for Pin to home and bookmarks (DECISIONS.md 268, 360). Runs when the Add to home screen card opens with no icon of 96 px or
// more at hand (351). Reads the icon links the open page names, then asks the address the page names: the manifest (at most
// one) and one icon. HTTPS only, no cookie, no referrer, no identifier; nothing is kept.
object IconFetch {
    private const val TIMEOUT_MS = 2500
    private const val MAX_ICON = 1_000_000
    private const val STANDARD = "/apple-touch-icon.png"
    private const val MAX_MANIFEST = 200_000
    private val main = Handler(Looper.getMainLooper())

    private class Cand(val url: String, val size: Int)

    // `linksJson` is the raw result of the page script (a quoted JSON string). `done` runs on the main thread with the picture,
    // or null when none was found, so the caller falls back.
    fun find(linksJson: String?, done: (Bitmap?) -> Unit) {
        val parsed = try {
            val text = JSONTokener(linksJson ?: "").nextValue() as? String
            if (text == null) null else JSONObject(text)
        } catch (_: Exception) {
            null
        }
        if (parsed == null) {
            done(null)
            return
        }
        Thread({
            val bitmap = try {
                search(parsed)
            } catch (_: Exception) {
                null
            }
            main.post { done(bitmap) }
        }, "pinicon").apply { isDaemon = true }.start()
    }

    // A page that names no large icon may still have one at the site's standard address, which iPhones try (DECISIONS.md 355):
    // one GET like the others. `done` gets null when it is missing, not a picture, or under 96 px.
    fun standard(pageUrl: String, done: (Bitmap?) -> Unit) {
        Thread({
            val bitmap = try {
                val page = URL(pageUrl)
                val data = get(URL("https", page.host, page.port, STANDARD).toString(), MAX_ICON)
                data?.let { decode(it) }?.takeIf { it.width >= HomeShortcut.MIN_ICON && it.height >= HomeShortcut.MIN_ICON }
            } catch (_: Exception) {
                null
            }
            Trace.log("ICON", "standard address found=${bitmap?.width ?: 0}px")
            main.post { done(bitmap) }
        }, "pinicon").apply { isDaemon = true }.start()
    }

    private fun search(page: JSONObject): Bitmap? {
        val links = ArrayList<Cand>()
        val maskable = ArrayList<Cand>()
        val tags = page.optJSONArray("i") ?: JSONArray()
        for (k in 0 until tags.length()) {
            val o = tags.optJSONObject(k) ?: continue
            val rel = o.optString("r")
            val size = sizeOf(o.optString("s")).let { if (it == 0 && rel.contains("apple-touch-icon")) 180 else it }
            links.add(Cand(o.optString("h"), size).takeIf { usable(it, o.optString("t")) } ?: continue)
        }
        val manifest = page.optString("m", "")
        // What the page names, without addresses: it says why none was large enough (DECISIONS.md 339).
        val named = (0 until minOf(tags.length(), 8)).mapNotNull { tags.optJSONObject(it) }
            .joinToString(";") { "${it.optString("r").take(30)}/${it.optString("s").take(20)}/${it.optString("t").take(20)}" }
        Trace.log("ICON", "named count=${tags.length()} manifest=${manifest.isNotEmpty()} $named")
        var manifestUsed = false
        if (manifest.startsWith("https://")) {
            val body = get(manifest, MAX_MANIFEST)
            if (body != null) {
                manifestUsed = true
                try {
                    val icons = JSONObject(String(body, Charsets.UTF_8)).optJSONArray("icons") ?: JSONArray()
                    for (k in 0 until icons.length()) {
                        val o = icons.optJSONObject(k) ?: continue
                        val abs = try { URL(URL(manifest), o.optString("src")).toString() } catch (_: Exception) { continue }
                        val c = Cand(abs, sizeOf(o.optString("sizes")))
                        if (!usable(c, o.optString("type"))) continue
                        if (o.optString("purpose").contains("maskable")) maskable.add(c) else links.add(c)
                    }
                } catch (_: Exception) {
                    // A manifest that does not parse adds nothing; the icon links still count.
                }
            }
        }
        val best = pick(maskable) ?: pick(links)
        Trace.log("ICON", "links=${links.size} maskable=${maskable.size} manifest=$manifestUsed pick=${best?.size ?: 0}px ${Trace.safe(best?.url)}")
        val data = get(best?.url ?: return null, MAX_ICON) ?: return null
        return decode(data)
    }

    private fun usable(c: Cand, type: String): Boolean =
        c.url.startsWith("https://") && c.size >= HomeShortcut.MIN_ICON && !type.contains("svg") && !c.url.substringBefore('?').endsWith(".svg")

    // "192x192 512x512" gives the larger side's smaller edge; "any" or nothing gives 0 (not trusted, skipped).
    private fun sizeOf(sizes: String): Int {
        var best = 0
        for (part in sizes.lowercase().split(' ', '\t')) {
            val xy = part.split('x')
            if (xy.size != 2) continue
            val w = xy[0].toIntOrNull() ?: continue
            val h = xy[1].toIntOrNull() ?: continue
            best = maxOf(best, minOf(w, h))
        }
        return best
    }

    // The smallest icon of 144 to 512 px; else the smallest above 512; else the largest of 96 to 143.
    private fun pick(list: List<Cand>): Cand? =
        list.filter { it.size in 144..512 }.minByOrNull { it.size }
            ?: list.filter { it.size > 512 }.minByOrNull { it.size }
            ?: list.maxByOrNull { it.size }

    // One GET: no cookie, no referrer, HTTPS only, at most two redirects and only to HTTPS, body capped. Null on any failure.
    private fun get(address: String, cap: Int): ByteArray? {
        var target = address
        repeat(3) {
            var conn: HttpsURLConnection? = null
            try {
                conn = URL(target).openConnection() as? HttpsURLConnection ?: return null
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                val code = conn.responseCode
                if (code in 301..308 && code != 304) {
                    val next = conn.getHeaderField("Location") ?: return null
                    target = URL(URL(target), next).toString()
                    if (!target.startsWith("https://")) return null
                    return@repeat
                }
                if (code != 200) return null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                conn.inputStream.use { s ->
                    while (true) {
                        val n = s.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > cap) return null
                    }
                }
                return out.toByteArray()
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun decode(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
        return if (bitmap != null && bitmap.width >= HomeShortcut.MIN_ICON / 2) bitmap else null
    }
}
