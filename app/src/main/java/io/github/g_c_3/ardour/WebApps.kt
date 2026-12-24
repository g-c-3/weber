package io.github.g_c_3.ardour

import android.content.Context
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

// The app windows made with Pin as app (DECISIONS.md 299): per app its id, whether it has its own cookies, the site's key and when
// it was made. Private storage; no address, no cookie, no page content.
object WebApps {
    private const val FILE = "webapps"
    // A shortcut the launcher is still asking the user about is not yet pinned.
    private const val GRACE_MS = 10 * 60 * 1000L

    private fun store(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // A record is "own|site key|made|colour"; the colour (the page's theme colour of the last run, a number) may be empty.
    private fun parts(context: Context, id: String): List<String>? =
        store(context).getString(id, null)?.split('|')?.takeIf { it.size >= 3 }

    fun add(context: Context, id: String, host: String, own: Boolean) {
        val colour = parts(context, id)?.getOrNull(3).orEmpty()
        store(context).edit().putString(id, "${if (own) 1 else 0}|${SiteRules.key(host)}|${System.currentTimeMillis()}|$colour").apply()
    }

    // The launch screen of an app window (DECISIONS.md 300): the page's colour remembered from the last run, and its large icon.
    fun colour(context: Context, id: String): Int? = parts(context, id)?.getOrNull(3)?.toIntOrNull()

    fun setColour(context: Context, id: String, colour: Int) {
        val part = parts(context, id) ?: return
        store(context).edit().putString(id, "${part[0]}|${part[1]}|${part[2]}|$colour").apply()
    }

    // An app's own Theme and Darker pages (DECISIONS.md 328, 336), kept apart from the records: Light and off until changed in
    // its bar.
    private fun looks(context: Context) = context.applicationContext.getSharedPreferences("webapps_look", Context.MODE_PRIVATE)

    fun theme(context: Context, id: String): String =
        looks(context).getString("$id.theme", null) ?: Prefs.THEME_LIGHT

    fun setTheme(context: Context, id: String, key: String) = looks(context).edit().putString("$id.theme", key).apply()

    fun darker(context: Context, id: String): Boolean = looks(context).getBoolean("$id.darker", false)

    fun setDarker(context: Context, id: String, on: Boolean) = looks(context).edit().putBoolean("$id.darker", on).apply()

    fun desktop(context: Context, id: String): Boolean = looks(context).getBoolean("$id.desktop", false)

    fun setDesktop(context: Context, id: String, on: Boolean) = looks(context).edit().putBoolean("$id.desktop", on).apply()

    // Whether the app's controls were shown and closed once (DECISIONS.md 336).
    fun introduced(context: Context, id: String): Boolean = looks(context).getBoolean("$id.intro", false)

    fun setIntroduced(context: Context, id: String) = looks(context).edit().putBoolean("$id.intro", true).apply()

    private fun iconFile(context: Context, id: String) = File(File(context.filesDir, "apps"), "$id.png")

    // Only an icon of 96 px or more is kept, at most 192 px wide: a small one would look blurred on the launch screen.
    fun saveIcon(context: Context, id: String, icon: Bitmap) {
        if (icon.width < 96 || icon.height < 96) return
        try {
            iconFile(context, id).parentFile?.mkdirs()
            val kept = if (icon.width > 192) Bitmap.createScaledBitmap(icon, 192, 192 * icon.height / icon.width, true) else icon
            iconFile(context, id).outputStream().use { kept.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) {
            Trace.log("APP", "icon not kept ${e.javaClass.simpleName}")
        }
    }

    fun icon(context: Context, id: String): Bitmap? = try {
        iconFile(context, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    } catch (e: Exception) {
        null
    }

    // True when `host` is the site of an app that shares the browser's cookies: the automatic deletions leave it alone.
    fun protects(context: Context, host: String): Boolean {
        val key = SiteRules.key(host)
        return store(context).all.values.any { value ->
            val part = (value as? String)?.split('|')
            part != null && part.size >= 3 && part[0] == "0" && part[1] == key
        }
    }

    // At the start of the app: an app whose shortcut is no longer pinned is forgotten, and its own cookie profile is deleted
    // (Android reports no removed shortcut, so the pinned list is compared, NOTES 71). Nothing is done when the list cannot be read.
    fun prune(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val pinned = try {
            manager.pinnedShortcuts.map { it.id }.toSet()
        } catch (e: Exception) {
            Trace.log("APP", "prune skipped, pinned list unreadable")
            return
        }
        val prefs = store(context)
        val now = System.currentTimeMillis()
        var forgotten = 0
        for ((id, value) in prefs.all) {
            val part = (value as? String)?.split('|') ?: continue
            if (part.size < 3 || "app-$id" in pinned) continue
            if (now - (part[2].toLongOrNull() ?: 0L) < GRACE_MS) continue
            if (part[0] == "1" && !EngineAdapter.deleteAppProfile(AppActivity.PROFILE_PREFIX + id)) continue
            prefs.edit().remove(id).apply()
            looks(context).edit().remove("$id.theme").remove("$id.darker").remove("$id.intro").remove("$id.desktop").apply()
            iconFile(context, id).delete()
            forgotten++
        }
        Trace.log("APP", "prune pinned=${pinned.size} forgotten=$forgotten")
    }
}
