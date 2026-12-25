package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import kotlin.math.abs
import kotlin.math.max

// Pin to home (DECISIONS.md 267): asks the launcher for a home screen shortcut to the open page. Android shows its own
// confirmation; nothing is placed without a tap. The launcher keeps the address, the title and the picture. A tap on the
// shortcut opens the address like a link from another app (MainActivity.handleLink).
object HomeShortcut {
    // A page icon smaller than this would show blurred on a home screen: Ardour's own icon is used instead (measured: a 32 px
    // icon looked soft, session 82).
    const val MIN_ICON = 96

    // A logo's longest side against the launcher's visible window (DECISIONS.md 337; measured on a home screen: an icon the
    // owner judged right had 0.53, the pinned ones judged zoomed 0.66 to 0.96; 0.6 was then judged a little small).
    private const val ART = 0.68f
    private val LETTER_COLOURS = intArrayOf(
        0xFF3F51B5.toInt(), 0xFF00796B.toInt(), 0xFF6A1B9A.toInt(), 0xFFC62828.toInt(), 0xFF2E7D32.toInt(), 0xFF455A64.toInt(),
    )

    fun supported(context: Context): Boolean = try {
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true
    } catch (_: Exception) {
        false
    }

    // True when the request was handed to the launcher; false when it could not be (no launcher support, an error).
    fun pin(context: Context, url: String, title: String?, art: Art): Boolean = try {
        val manager = context.getSystemService(ShortcutManager::class.java)
        val uri = Uri.parse(url)
        val host = uri.host
        if (manager == null || host == null) {
            false
        } else {
            val label = (title?.trim()?.takeIf { it.isNotEmpty() } ?: host.removePrefix("www.")).take(40)
            val open = Intent(Intent.ACTION_VIEW, uri).setClass(context, MainActivity::class.java)
            val icon = iconFor(art)
            val info = ShortcutInfo.Builder(context, "page-" + Integer.toHexString(url.hashCode()))
                .setShortLabel(label.take(24))
                .setLongLabel(label)
                .setIcon(icon)
                .setIntent(open)
                .build()
            manager.requestPinShortcut(info, null)
        }
    } catch (_: Exception) {
        false
    }

    // The name offered for a pin (DECISIONS.md 339): of a title in parts ("Inbox - address - Site"), the last part that
    // names the site; else, when a part holds an e-mail address, the last part without one; else the title as it is.
    fun shortName(title: String, host: String): String {
        val parts = title.split(Regex("\\s+[-–—|·•]\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return title
        val names = host.lowercase().removePrefix("www.").split('.').dropLast(1).filter { it.length >= 3 }
        val site = parts.lastOrNull { part ->
            val key = part.lowercase().filter { it.isLetterOrDigit() }
            '@' !in part && key.length >= 3 && names.any { key.contains(it) || it.contains(key) }
        }
        if (site != null) return site
        if (parts.none { '@' in it }) return title
        return parts.lastOrNull { '@' !in it } ?: title
    }

    // The app made for this address: the id of its shortcut, its record and its own cookie profile (DECISIONS.md 299).
    fun appId(url: String): String = Integer.toHexString(url.hashCode())

    // What a pin shows: a picture to be measured and drawn as a logo, or a letter tile that is ready as it is.
    class Art(val picture: Bitmap, val letter: Boolean, val framed: Boolean = false)

    // A chosen picture whatever its size, else the site's icon when large enough, else the name's first letter on the colour
    // of the site's small icon (DECISIONS.md 347).
    fun art(url: String, title: String?, icon: Bitmap?, chosen: Boolean): Art {
        if (icon != null && chosen) return Art(icon, false, true)
        if (icon != null && icon.width >= MIN_ICON && icon.height >= MIN_ICON) return Art(icon, false)
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: Uri.parse(url).host.orEmpty().removePrefix("www.")
        return Art(letterTile(name, icon), true)
    }

    // The icon as a launcher shows it: the middle 72 of the 108 units, for the preview on the card (DECISIONS.md 351).
    fun preview(art: Art): Bitmap {
        val full = composed(art)
        val edge = full.width * 18 / 108
        return Bitmap.createBitmap(full, edge, edge, full.width - 2 * edge, full.height - 2 * edge)
    }

    private fun iconFor(art: Art): Icon = Icon.createWithAdaptiveBitmap(composed(art))

    // The 108-unit picture the launcher is given: a letter as made, the person's framed square filling the window exactly
    // (DECISIONS.md 353), a site's picture measured and placed by tile().
    private fun composed(art: Art): Bitmap = when {
        art.letter -> art.picture
        art.framed -> framed(art.picture)
        else -> tile(art.picture)
    }

    // The square sits in the middle 72 units; its edge pixels run on outwards, which only a moving launcher shows.
    private fun framed(square: Bitmap): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val edge = size * 18 / 108f
        val shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setScale((size - 2 * edge) / square.width, (size - 2 * edge) / square.height)
            postTranslate(edge, edge)
        })
        Canvas(out).drawPaint(Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        return out
    }

    private fun letterTile(name: String, small: Bitmap?): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val colour = small?.let { mainColour(it) } ?: LETTER_COLOURS[(name.hashCode() and 0x7FFFFFFF) % LETTER_COLOURS.size]
        canvas.drawColor(colour)
        val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (Color.luminance(colour) > 0.45f) 0xFF17181D.toInt() else Color.WHITE
            textSize = size * 0.4f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val bounds = Rect()
        paint.getTextBounds(letter, 0, letter.length, bounds)
        canvas.drawText(letter, size / 2f, size / 2f - bounds.exactCenterY(), paint)
        return out
    }

    // The most common strong colour of a small icon (greys, black and white left out), else null.
    private fun mainColour(icon: Bitmap): Int? {
        val px = IntArray(icon.width * icon.height)
        icon.getPixels(px, 0, icon.width, 0, 0, icon.width, icon.height)
        val hsv = FloatArray(3)
        val strong = px.filter {
            Color.colorToHSV(it, hsv)
            Color.alpha(it) > 200 && hsv[1] > 0.35f && hsv[2] > 0.25f
        }
        if (strong.size < px.size / 20) return null
        val common = strong.groupBy { (Color.red(it) shr 5 shl 6) or (Color.green(it) shr 5 shl 3) or (Color.blue(it) shr 5) }
            .maxByOrNull { it.value.size }?.value ?: return null
        return Color.rgb(common.sumOf { Color.red(it) } / common.size, common.sumOf { Color.green(it) } / common.size,
            common.sumOf { Color.blue(it) } / common.size)
    }

    // Pin as app (DECISIONS.md 297): a shortcut that opens the address in an app window (AppActivity) instead of the browser. `own`
    // is the choice of a separate cookie jar. True when the request was handed to the launcher.
    fun pinApp(context: Context, url: String, title: String?, art: Art, own: Boolean): Boolean = try {
        val manager = context.getSystemService(ShortcutManager::class.java)
        val uri = Uri.parse(url)
        val host = uri.host
        if (manager == null || host == null) {
            false
        } else {
            val label = (title?.trim()?.takeIf { it.isNotEmpty() } ?: host.removePrefix("www.")).take(40)
            val id = appId(url)
            val open = Intent(Intent.ACTION_VIEW, uri).setClass(context, AppActivity::class.java)
                .putExtra(AppActivity.EXTRA_NAME, label)
                .putExtra(AppActivity.EXTRA_ID, id)
                .putExtra(AppActivity.EXTRA_OWN, own)
            val info = ShortcutInfo.Builder(context, "app-$id")
                .setShortLabel(label.take(24))
                .setLongLabel(label)
                .setIcon(iconFor(art))
                .setIntent(open)
                .build()
            manager.requestPinShortcut(info, null)
        }
    } catch (_: Exception) {
        false
    }

    // The launcher shows the middle 72 of the 108 units and its mask may cut the corners. Pictures come with very different
    // margins, so the logo itself is measured and drawn ART of that window on its longest side (DECISIONS.md 337). The logo is
    // what differs from a flat background; a picture without one sits on white. A square plate whose colour changes too much to
    // be told from its logo fills the window as it is.
    private fun tile(icon: Bitmap): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val w = icon.width
        val h = icon.height
        val px = IntArray(w * h)
        icon.getPixels(px, 0, w, 0, 0, w, h)
        var opaque = 0
        val solid = bounds(px, w) { p -> (Color.alpha(p) > 32).also { if (it) opaque++ } } ?: Rect(0, 0, w, h)
        val square = solid.width() * 10 >= solid.height() * 9 && solid.height() * 10 >= solid.width() * 9
        val plate = square && opaque >= 0.86f * solid.width() * solid.height()
        val flat = flatColor(icon) ?: if (plate) edgeColor(px, w, solid) else null
        var art = solid
        var share = if (plate) 1f else ART
        if (flat != null) {
            val logo = bounds(px, w) { Color.alpha(it) > 32 && differs(it, flat) }
            art = logo ?: solid
            share = if (logo != null) ART else 1f
        }
        canvas.drawColor(flat ?: if (plate) px[(solid.top + solid.height() / 16) * w + solid.centerX()] or (0xFF shl 24) else Color.WHITE)
        val scale = size * 72f / 108f * share / max(art.width(), art.height())
        val left = size / 2f - art.exactCenterX() * scale
        val top = size / 2f - art.exactCenterY() * scale
        canvas.drawBitmap(icon, null, RectF(left, top, left + w * scale, top + h * scale), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        Trace.log("ICON", "tile plate=$plate flat=${flat != null} logo=${art.width()}x${art.height()} of ${w}x$h")
        return out
    }

    // The smallest box round the pixels `wanted` accepts, or null when it accepts none.
    private fun bounds(px: IntArray, w: Int, wanted: (Int) -> Boolean): Rect? {
        var left = w
        var top = px.size / w
        var right = -1
        var bottom = -1
        for (i in px.indices) {
            if (!wanted(px[i])) continue
            val x = i % w
            val y = i / w
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = maxOf(bottom, y)
        }
        return if (right < 0) null else Rect(left, top, right + 1, bottom + 1)
    }

    // The colour just inside the middle of the plate's four sides when all four are opaque and nearly equal, else null.
    private fun edgeColor(px: IntArray, w: Int, box: Rect): Int? {
        val x = box.width() / 16
        val y = box.height() / 16
        val at = intArrayOf(
            (box.top + y) * w + box.centerX(), (box.bottom - 1 - y) * w + box.centerX(),
            box.centerY() * w + box.left + x, box.centerY() * w + box.right - 1 - x,
        )
        val base = px[at[0]]
        return if (at.all { Color.alpha(px[it]) == 255 && !differs(px[it], base) }) base else null
    }

    private fun differs(a: Int, b: Int): Boolean =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) > 48

    // The colour of the four corners when all are opaque and nearly equal, else null.
    private fun flatColor(icon: Bitmap): Int? {
        val x = icon.width - 1
        val y = icon.height - 1
        val px = intArrayOf(icon.getPixel(0, 0), icon.getPixel(x, 0), icon.getPixel(0, y), icon.getPixel(x, y))
        if (px.any { Color.alpha(it) < 255 }) return null
        val base = px[0]
        return if (px.any { differs(it, base) }) null else base
    }
}
