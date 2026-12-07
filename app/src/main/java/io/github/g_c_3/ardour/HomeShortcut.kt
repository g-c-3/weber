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
import kotlin.math.max

// Pin to home (DECISIONS.md 267): asks the launcher for a home screen shortcut to the open page. Android shows its own
// confirmation; nothing is placed without a tap. The launcher keeps the address, the title and the picture. A tap on the
// shortcut opens the address like a link from another app (MainActivity.handleLink).
object HomeShortcut {
    // A page icon smaller than this would show blurred on a home screen: Ardour's own icon is used instead.
    private const val MIN_ICON = 32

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
            val icon = if (favicon != null && favicon.width >= MIN_ICON && favicon.height >= MIN_ICON) {
                Icon.createWithAdaptiveBitmap(tile(favicon))
            } else {
                val dark = Prefs.get(context, Prefs.ICON_APPLIED, true)
                Icon.createWithResource(context, if (dark) R.mipmap.ic_launcher else R.mipmap.ic_launcher_light)
            }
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

    // The page icon centred on a white square. An adaptive icon is 108 units wide and the launcher shows the middle 66, so the
    // icon takes 44 units, well inside every mask shape.
    private fun tile(icon: Bitmap): Bitmap {
        val size = 432
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val side = size * 44f / 108f
        val scale = side / max(icon.width, icon.height)
        val w = icon.width * scale
        val h = icon.height * scale
        val left = (size - w) / 2f
        val top = (size - h) / 2f
        canvas.drawBitmap(icon, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
}
