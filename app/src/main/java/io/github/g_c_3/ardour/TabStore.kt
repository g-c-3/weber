package io.github.g_c_3.ardour

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Open tabs kept in the app's private folder; the address, title and start-screen state of each tab that is not a Shield
// tab, never sent anywhere. `tabs-restart.json` is kept for one restart when the Dark app icon switch makes Android close
// Ardour (DECISIONS.md 185); it is read once and removed. `tabs-session.json` is written whenever the app leaves the screen
// and read at a fresh start by the Restore tabs choice (DECISIONS.md 253); it stays until the next write.
object TabStore {
    private const val RESTART = "tabs-restart.json"
    private const val SESSION = "tabs-session.json"

    // Set by the browser screen: brings the open tab's start-screen state into its tab before it is saved.
    var flush: (() -> Unit)? = null

    // The Ask card was accepted: the next screen start brings the saved session back.
    var pendingRestore = false

    fun save(context: Context) = write(context, RESTART, false)

    fun saveSession(context: Context) {
        if (Prefs.getString(context, Prefs.RESTORE_TABS, Prefs.RESTORE_ALWAYS) == Prefs.RESTORE_NEVER) return
        write(context, SESSION, true)
    }

    fun clearSession(context: Context) {
        context.getFileStreamPath(SESSION).delete()
    }

    // Puts the tabs kept for the icon change back on a fresh start, then removes the file. Does nothing when tabs exist.
    fun restore(context: Context) = read(context, RESTART, true)

    fun restoreSession(context: Context) = read(context, SESSION, false)

    fun sessionCount(context: Context): Int {
        val text = readText(context.getFileStreamPath(SESSION)) ?: return 0
        return try {
            JSONObject(text).getJSONArray("tabs").length()
        } catch (e: Exception) {
            0
        }
    }

    private fun write(context: Context, name: String, skipWhenNoTabs: Boolean) {
        if (skipWhenNoTabs && EngineAdapter.tabs.isEmpty()) return
        flush?.invoke()
        val list = JSONArray()
        var active = 0
        val open = EngineAdapter.activeTab()
        for (tab in EngineAdapter.tabs) {
            if (tab.shield) continue
            if (tab === open) {
                tab.lastUsed = System.currentTimeMillis()
                active = list.length()
            }
            list.put(
                JSONObject()
                    .put("url", tab.url ?: "")
                    .put("title", tab.title ?: "")
                    .put("blank", tab.blank)
                    .put("home", tab.home)
                    .put("startBack", tab.startBack)
                    .put("seen", JSONArray(tab.seen.toList()))
                    .put("used", tab.lastUsed),
            )
        }
        val file = context.getFileStreamPath(name)
        if (list.length() == 0) {
            file.delete()
            return
        }
        context.openFileOutput(name, Context.MODE_PRIVATE).use {
            it.write(JSONObject().put("active", active).put("tabs", list).toString().toByteArray())
        }
    }

    private fun readText(file: File): String? {
        if (!file.exists()) return null
        return try {
            file.readText()
        } catch (e: Exception) {
            null
        }
    }

    private fun read(context: Context, name: String, remove: Boolean) {
        val file = context.getFileStreamPath(name)
        val text = readText(file)
        if (remove) file.delete()
        if (text == null || EngineAdapter.tabs.isNotEmpty()) return
        try {
            val root = JSONObject(text)
            val arr = root.getJSONArray("tabs")
            val now = System.currentTimeMillis()
            val all = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Tab().apply {
                    url = o.optString("url").ifEmpty { null }
                    title = o.optString("title").ifEmpty { null }
                    blank = o.optBoolean("blank", true)
                    home = o.optBoolean("home", false)
                    startBack = o.optBoolean("startBack", false)
                    o.optJSONArray("seen")?.let { list -> for (i in 0 until list.length()) seen.add(list.getString(i)) }
                    lastUsed = o.optLong("used", now)
                }
            }
            // Close old tabs (DECISIONS.md 254): a tab unused for longer than the chosen time is left out; the open one stays.
            val days = Prefs.getString(context, Prefs.CLOSE_OLD, "0").toLongOrNull() ?: 0L
            if (all.isEmpty()) return
            val open = root.optInt("active", 0).coerceIn(0, all.lastIndex)
            val tabs = ArrayList<Tab>()
            var active = 0
            all.forEachIndexed { i, tab ->
                if (i == open || days == 0L || now - tab.lastUsed <= days * 86_400_000L) {
                    if (i == open) active = tabs.size
                    tabs.add(tab)
                }
            }
            if (tabs.size < all.size) Trace.log("TABS", "closed ${all.size - tabs.size} old tabs")
            EngineAdapter.restoreTabs(tabs, active)
        } catch (e: Exception) {
            Trace.log("TABS", "restore failed: ${e.javaClass.simpleName}")
        }
    }
}
