package io.github.g_c_3.ardour

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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

    // How much larger than the launcher's visible window the picture is drawn in a pinned icon (DECISIONS.md 301).
    private const val FILL = 1.15f

    fun supported(context: Context): Boolean = try {
        context.getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true
    } catch (_: Exception) {
        false
    }

    // True when the request was handed to the launcher; false when it could not be (no launcher support, an error).
    fun pin(context: Context, url: String, title: String?, favicon: Bitmap?): Boolean = try {
        val manager = context.getSystemService(ShortcutManager::class.java)
        val uri = Uri.parse(url)
        val host = uri.host
        if (manager == null || host == null) {
            false
        } else {
            val label = (title?.trim()?.takeIf { it.isNotEmpty() } ?: host.removePrefix("www.")).take(40)
            val open = Intent(Intent.ACTION_VIEW, uri).setClass(context, MainActivity::class.java)
            val icon = iconFor(context, favicon)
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

    // The app made for this address: the id of its shortcut, its record and its own cookie profile (DECISIONS.md 299).
    fun appId(url: String): String = Integer.toHexString(url.hashCode())

    private fun iconFor(context: Context, favicon: Bitmap?): Icon =
        if (favicon != null && favicon.width >= MIN_ICON && favicon.height >= MIN_ICON) {
            Icon.createWithAdaptiveBitmap(tile(favicon))
        } else {
            val dark = Prefs.get(context, Prefs.ICON_APPLIED, true)
            Icon.createWithResource(context, if (dark) R.mipmap.ic_launcher else R.mipmap.ic_launcher_light)
        }

    // Pin as app (DECISIONS.md 297): a shortcut that opens the address in an app window (AppActivity) instead of the browser. `own`
    // is the choice of a separate cookie jar. True when the request was handed to the launcher.
    fun pinApp(context: Context, url: String, title: String?, favicon: Bitmap?, own: Boolean): Boolean = try {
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
                .setIcon(iconFor(context, favicon))
                .setIntent(open)
                .build()
            manager.requestPinShortcut(info, null)
        }
    } catch (_: Exception) {
        false
    }

    // The launcher shows the middle 72 of the 108 units and its mask may cut the corners. An icon with a flat background fills that
    // window and the background colour fills the rest; one with a see-through background sits smaller on white. Both are drawn
    // FILL times larger (DECISIONS.md 301): measured on a home screen, the same pages pinned from Chrome showed 1.13 to 1.18 times
    // the picture size of Ardour's, so the picture's outer margin may be cut by the launcher's mask.
    private fun tile(icon: Bitmap): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val flat = flatColor(icon)
        canvas.drawColor(flat ?: Color.WHITE)
        val window = size * 72f / 108f * FILL
        val side = if (flat != null) window else window * 0.75f
        val scale = side / max(icon.width, icon.height)
        val w = icon.width * scale
        val h = icon.height * scale
        val left = (size - w) / 2f
        val top = (size - h) / 2f
        canvas.drawBitmap(icon, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    // The colour of the four corners when all are opaque and nearly equal, else null.
    private fun flatColor(icon: Bitmap): Int? {
        val x = icon.width - 1
        val y = icon.height - 1
        val px = intArrayOf(icon.getPixel(0, 0), icon.getPixel(x, 0), icon.getPixel(0, y), icon.getPixel(x, y))
        if (px.any { Color.alpha(it) < 255 }) return null
        val base = px[0]
        for (p in px) {
            val d = abs(Color.red(p) - Color.red(base)) + abs(Color.green(p) - Color.green(base)) + abs(Color.blue(p) - Color.blue(base))
            if (d > 48) return null
        }
        return base
    }
}
